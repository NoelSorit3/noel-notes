package com.noel.notes.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.core.NativeCore;
import com.noel.notes.net.NetTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Scanner TCP básico: um host (IP ou domínio) com presets/portas livres, ou a própria rede local
 * (/24 ou menor). O Rust define presets, nomes de serviço, resumo e a nota; aqui ficam os sockets,
 * o pool de threads, o progresso e o cancelamento.
 */
public final class ScannerPanel implements ExtrasPanel {

    private static final int TIMEOUT_HOST_MS = 700;
    private static final int TIMEOUT_LAN_MS = 250;
    private static final String[] CUSTOM_PRESET = {"custom", "Personalizado", "", "0"};
    private static final SimpleDateFormat WHEN = new SimpleDateFormat("dd/MM HH:mm", new Locale("pt", "BR"));

    private final Context ctx;
    private final SideDrawer.Host host;
    private final ScrollView root;
    private final LinearLayout col;
    private final Fx3D.Roll roll;

    private final TextView modeHostChip;
    private final TextView modeLanChip;
    private final LinearLayout hostBox;
    private final EditText targetEt;
    private final LinearLayout portsBox;
    private final LinearLayout presetRow;
    private final EditText specEt;
    private final TextView portsInfo;
    private final LinearLayout lanBox;
    private final TextView lanInfoTv;
    private final TextView lanDetailTv;
    private final LinearLayout goRow;
    private final GradientButton goBtn;
    private final TextView cancelBtn;
    private final LinearLayout progressBox;
    private final ProgressBar progressBar;
    private final TextView progressTv;
    private final LinearLayout resultBox;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private int mode = 0; // 0 = host, 1 = rede local
    private boolean running = false;
    private int runSeq = 0;
    private AtomicBoolean cancelFlag;
    private int[] ports = new int[0];
    private final Map<Integer, String> services = new HashMap<Integer, String>();
    private String currentSpec = "";
    private String presetId = "common";
    private String lastPresetSpec = "";
    private boolean custom = false;
    private boolean portsValid = true;
    private final List<String> presetIds = new ArrayList<String>();
    private final List<TextView> presetChips = new ArrayList<TextView>();
    private NetTools.LanInfo lan;
    private JSONObject lastRecord;

    public ScannerPanel(Context ctx, SideDrawer.Host host) {
        this.ctx = ctx;
        this.host = host;

        root = new ScrollView(ctx);
        root.setFillViewport(true);
        root.setVerticalScrollBarEnabled(false);
        root.setClipToPadding(false);
        col = ExtrasKit.column(ctx);
        col.setPadding(Ui.dpi(16), Ui.dpi(4), Ui.dpi(16), Ui.dpi(26));

        // ------------------------------------------------------------ modo
        LinearLayout modeRow = ExtrasKit.row(ctx);
        modeHostChip = Ui.chip(ctx, "Host", true, Ui.VIOLET);
        modeLanChip = Ui.chip(ctx, "Minha rede", false, Ui.VIOLET);
        Ui.bindClick(modeHostChip, new Runnable() {
            @Override
            public void run() {
                setMode(0);
            }
        });
        Ui.bindClick(modeLanChip, new Runnable() {
            @Override
            public void run() {
                setMode(1);
            }
        });
        modeRow.addView(modeHostChip);
        LinearLayout.LayoutParams lmlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lmlp.leftMargin = Ui.dpi(6);
        modeRow.addView(modeLanChip, lmlp);
        col.addView(modeRow);

        // ------------------------------------------------------------ host
        hostBox = ExtrasKit.column(ctx);
        TextView hl = ExtrasKit.label(ctx, "Host ou IP de destino");
        ExtrasKit.margins(hl, 0, 14, 0, 0);
        hostBox.addView(hl);
        targetEt = ExtrasKit.field(ctx, "exemplo.com ou 192.168.0.10");
        targetEt.setImeOptions(EditorInfo.IME_ACTION_GO);
        targetEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    startScan();
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dpi(6);
        hostBox.addView(targetEt, tlp);

        portsBox = ExtrasKit.column(ctx);
        TextView pl = ExtrasKit.label(ctx, "Portas");
        ExtrasKit.margins(pl, 0, 14, 0, 0);
        portsBox.addView(pl);

        HorizontalScrollView phsv = new HorizontalScrollView(ctx);
        phsv.setHorizontalScrollBarEnabled(false);
        phsv.setClipToPadding(false);
        presetRow = ExtrasKit.row(ctx);
        phsv.addView(presetRow);
        LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        phlp.topMargin = Ui.dpi(7);
        portsBox.addView(phsv, phlp);

        specEt = ExtrasKit.field(ctx, "22,80,443 ou 1-1024");
        specEt.setVisibility(View.GONE);
        specEt.setImeOptions(EditorInfo.IME_ACTION_DONE);
        specEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (custom && !running && !portsBusy) {
                    applyPorts(host.call("scan.ports", NativeCore.obj("spec", s.toString())));
                }
            }
        });
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        splp.topMargin = Ui.dpi(8);
        portsBox.addView(specEt, splp);

        portsInfo = ExtrasKit.mono(ctx, "", 12f, Ui.INK3);
        portsInfo.setTextIsSelectable(false);
        portsInfo.setLineSpacing(Ui.dp(2), 1f);
        LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pilp.topMargin = Ui.dpi(8);
        portsBox.addView(portsInfo, pilp);
        hostBox.addView(portsBox);
        col.addView(hostBox);

        // ------------------------------------------------------------ rede local
        lanBox = ExtrasKit.column(ctx);
        lanBox.setVisibility(View.GONE);
        lanInfoTv = ExtrasKit.title(ctx, "", 15.5f);
        LinearLayout.LayoutParams lilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lilp.topMargin = Ui.dpi(14);
        lanBox.addView(lanInfoTv, lilp);
        lanDetailTv = ExtrasKit.subtitle(ctx, "");
        LinearLayout.LayoutParams ldlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ldlp.topMargin = Ui.dpi(6);
        lanBox.addView(lanDetailTv, ldlp);
        TextView lanNote = ExtrasKit.mono(ctx,
                "TCP connect nas portas do preset Rede local (22, 53, 80, 139, 443, 445, 554, 631, "
                        + "1883, 3389, 5000, 5357, 5555, 8008, 8080, 8443, 9100).",
                11.8f, Ui.INK3);
        lanNote.setTextIsSelectable(false);
        LinearLayout.LayoutParams lnlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lnlp.topMargin = Ui.dpi(10);
        lanBox.addView(lanNote, lnlp);
        col.addView(lanBox);

        // ------------------------------------------------------------ ação
        goRow = ExtrasKit.row(ctx);
        goBtn = new GradientButton(ctx, "Escanear");
        goBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan();
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0, Ui.dpi(50), 1f);
        goRow.addView(goBtn, glp);
        cancelBtn = ExtrasKit.dangerPill(ctx, "Cancelar", new Runnable() {
            @Override
            public void run() {
                if (cancelFlag != null && running) {
                    cancelFlag.set(true);
                    cancelBtn.setEnabled(false);
                    cancelBtn.setAlpha(0.45f);
                    cancelBtn.setText("Parando…");
                }
            }
        });
        cancelBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cblp.leftMargin = Ui.dpi(8);
        goRow.addView(cancelBtn, cblp);
        LinearLayout.LayoutParams grlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        grlp.topMargin = Ui.dpi(16);
        col.addView(goRow, grlp);

        progressBox = ExtrasKit.column(ctx);
        progressBox.setVisibility(View.GONE);
        progressBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setIndeterminate(false);
        progressBar.setProgressTintList(ColorStateList.valueOf(Ui.VIOLET));
        progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x24FFFFFF));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(6));
        pblp.topMargin = Ui.dpi(14);
        progressBox.addView(progressBar, pblp);
        progressTv = ExtrasKit.mono(ctx, "", 12f, Ui.INK2);
        progressTv.setTextIsSelectable(false);
        LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ptlp.topMargin = Ui.dpi(7);
        progressBox.addView(progressTv, ptlp);
        col.addView(progressBox);

        resultBox = ExtrasKit.column(ctx);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dpi(16);
        col.addView(resultBox, rlp);

        root.addView(col, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        // formulário participa da escada; a caixa de resultado fica parada para leitura
        roll = Fx3D.Roll.onScroll(root);
        roll.auto(col, resultBox);

        loadPresets();
        showIdle();
    }

    @Override
    public View view() {
        return root;
    }

    @Override
    public void onShow() {
        if (mode == 1) {
            refreshLanInfo();
        }
    }

    @Override
    public void onHide() {
        runSeq++;
        if (cancelFlag != null) {
            cancelFlag.set(true);
        }
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public boolean onBack() {
        return false;
    }

    // ------------------------------------------------------------------ presets

    private boolean portsBusy = false;

    private void loadPresets() {
        JSONObject r = host.call("scan.ports", NativeCore.obj("preset", "common"));
        if (!r.optBoolean("ok", false)) {
            portsInfo.setText("Não foi possível carregar os presets: " + r.optString("error", "erro"));
            portsInfo.setTextColor(Ui.DANGER);
            portsValid = false;
            return;
        }
        JSONArray arr = r.optJSONArray("presets");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) {
                    continue;
                }
                presetIds.add(p.optString("id", ""));
            }
        }
        presetIds.add(CUSTOM_PRESET[0]);
        for (int i = 0; i < presetIds.size(); i++) {
            final String id = presetIds.get(i);
            String label = id;
            if (id.equals(CUSTOM_PRESET[0])) {
                label = CUSTOM_PRESET[1];
            } else if (arr != null) {
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject p = arr.optJSONObject(j);
                    if (p != null && id.equals(p.optString("id", ""))) {
                        label = p.optString("label", id);
                        break;
                    }
                }
            }
            TextView ch = Ui.chip(ctx, label, id.equals(presetId), Ui.VIOLET);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectPreset(id);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                clp.leftMargin = Ui.dpi(6);
            }
            presetRow.addView(ch, clp);
            presetChips.add(ch);
        }
        applyPorts(r);
        lastPresetSpec = currentSpec;
    }

    private void selectPreset(String id) {
        if (running || id.equals(presetId)) {
            return;
        }
        if (!id.equals("custom")) {
            lastPresetSpec = currentSpec;
        }
        presetId = id;
        custom = "custom".equals(id);
        updatePresetChips();
        if (custom) {
            specEt.setVisibility(View.VISIBLE);
            String seed = specEt.getText().toString().trim();
            if (seed.isEmpty() && !lastPresetSpec.isEmpty()) {
                seed = lastPresetSpec;
                portsBusy = true;
                specEt.setText(seed);
                specEt.setSelection(seed.length());
                portsBusy = false;
            }
            applyPorts(host.call("scan.ports", NativeCore.obj("spec", specEt.getText().toString())));
        } else {
            specEt.setVisibility(View.GONE);
            applyPorts(host.call("scan.ports", NativeCore.obj("preset", id)));
        }
    }

    private void updatePresetChips() {
        for (int i = 0; i < presetIds.size(); i++) {
            String id = presetIds.get(i);
            boolean sel = id.equals(presetId);
            TextView ch = presetChips.get(i);
            ch.setBackground(Ui.chipBg(sel, Ui.VIOLET));
            ch.setTextColor(sel ? Ui.DARK_TEXT : Ui.INK2);
        }
    }

    private void applyPorts(JSONObject r) {
        if (!r.optBoolean("ok", false)) {
            portsValid = false;
            ports = new int[0];
            services.clear();
            portsInfo.setText(r.optString("error", "portas inválidas"));
            portsInfo.setTextColor(Ui.DANGER);
            goBtn.setEnabledState(false);
            return;
        }
        JSONArray arr = r.optJSONArray("ports");
        if (arr == null) {
            arr = new JSONArray();
        }
        int n = arr.length();
        int[] next = new int[n];
        services.clear();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            JSONObject p = arr.optJSONObject(i);
            int port = p == null ? 0 : p.optInt("port", 0);
            String svc = p == null ? "" : p.optString("service", "");
            next[i] = port;
            services.put(port, svc);
            if (i < 9) {
                if (sb.length() > 0) {
                    sb.append("  ");
                }
                sb.append(port);
                if (!svc.isEmpty()) {
                    sb.append(' ').append(svc);
                }
            }
        }
        ports = next;
        currentSpec = r.optString("spec", currentSpec);
        portsValid = n > 0;
        String head = n + (n == 1 ? " porta" : " portas");
        String list = sb.toString();
        if (n > 9) {
            list += "  …";
        }
        portsInfo.setText(head + (list.isEmpty() ? "" : "\n" + list));
        portsInfo.setTextColor(portsValid ? Ui.INK3 : Ui.DANGER);
        goBtn.setEnabledState(portsValid && !running);
    }

    private void setMode(int m) {
        if (running || m == mode) {
            return;
        }
        mode = m;
        boolean isHost = m == 0;
        hostBox.setVisibility(isHost ? View.VISIBLE : View.GONE);
        lanBox.setVisibility(isHost ? View.GONE : View.VISIBLE);
        modeHostChip.setBackground(Ui.chipBg(isHost, Ui.VIOLET));
        modeHostChip.setTextColor(isHost ? Ui.DARK_TEXT : Ui.INK2);
        modeLanChip.setBackground(Ui.chipBg(!isHost, Ui.VIOLET));
        modeLanChip.setTextColor(!isHost ? Ui.DARK_TEXT : Ui.INK2);
        goBtn.setLabel(isHost ? "Escanear" : "Escanear rede");
        if (isHost) {
            goBtn.setEnabledState(portsValid && !running);
        } else {
            refreshLanInfo();
        }
        resultBox.removeAllViews();
        showIdle();
    }

    private void refreshLanInfo() {
        lan = NetTools.lanInfo();
        if (lan == null) {
            lanInfoTv.setText("Sem rede local IPv4");
            lanDetailTv.setText("Conecte-se a uma rede Wi-Fi ou Ethernet. O scanner usa o endereço "
                    + "IPv4 deste aparelho para listar os vizinhos da mesma rede.");
            goBtn.setEnabledState(false);
            return;
        }
        lanInfoTv.setText("Sua rede: " + lan.cidr);
        lanDetailTv.setText((lan.hosts.size() + 1) + " endereços · este aparelho é "
                + lan.localIp + " (" + lan.iface + ") · " + lan.hosts.size() + " alvos serão testados.");
        goBtn.setEnabledState(!running);
    }

    // ------------------------------------------------------------------ execução

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && targetEt.getWindowToken() != null) {
                imm.hideSoftInputFromWindow(targetEt.getWindowToken(), 0);
                imm.hideSoftInputFromWindow(specEt.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    private void startScan() {
        if (running) {
            return;
        }
        if (mode == 0) {
            String raw = targetEt.getText().toString().trim();
            if (raw.isEmpty()) {
                targetEt.requestFocus();
                showError("Informe um host ou endereço IP.");
                return;
            }
            if (!portsValid || ports.length == 0) {
                showError("As portas informadas não são válidas.");
                return;
            }
            final String target = cleanTarget(raw);
            if (target.isEmpty()) {
                showError("Host inválido.");
                return;
            }
            hideKeyboard();
            final int[] portArr = ports;
            final int my = ++runSeq;
            final AtomicBoolean cancel = new AtomicBoolean(false);
            cancelFlag = cancel;
            final long t0 = System.currentTimeMillis();
            beginRun();
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    InetAddress addr = null;
                    ScanOutcome out = null;
                    String err = null;
                    try {
                        addr = InetAddress.getByName(target);
                        out = scanHost(addr, portArr, TIMEOUT_HOST_MS, cancel, my);
                    } catch (UnknownHostException e) {
                        err = "Não foi possível resolver \"" + target + "\". Verifique o nome ou a conexão.";
                    } catch (Throwable t) {
                        err = "Falha na varredura: " + t.getMessage();
                    }
                    final InetAddress faddr = addr;
                    final ScanOutcome fout = out;
                    final String ferr = err;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (my != runSeq) {
                                return;
                            }
                            finishHost(target, portArr, t0, faddr, fout, ferr, cancel.get());
                        }
                    });
                }
            }, "noel-scan-host");
            th.setDaemon(true);
            th.start();
        } else {
            final NetTools.LanInfo info = NetTools.lanInfo();
            if (info == null) {
                refreshLanInfo();
                showError("Sem rede local IPv4 disponível.");
                return;
            }
            JSONObject pr = host.call("scan.ports", NativeCore.obj("preset", "lan"));
            if (!pr.optBoolean("ok", false)) {
                showError(pr.optString("error", "preset de rede local indisponível"));
                return;
            }
            JSONArray arr = pr.optJSONArray("ports");
            int n = arr == null ? 0 : arr.length();
            final int[] portArr = new int[n];
            services.clear();
            for (int i = 0; i < n; i++) {
                JSONObject p = arr.optJSONObject(i);
                portArr[i] = p == null ? 0 : p.optInt("port", 0);
                if (p != null) {
                    services.put(portArr[i], p.optString("service", ""));
                }
            }
            if (portArr.length == 0) {
                showError("Preset de rede local sem portas.");
                return;
            }
            final int my = ++runSeq;
            final AtomicBoolean cancel = new AtomicBoolean(false);
            cancelFlag = cancel;
            final long t0 = System.currentTimeMillis();
            beginRun();
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    LanOutcome out = null;
                    String err = null;
                    try {
                        out = scanLan(info, portArr, TIMEOUT_LAN_MS, cancel, my);
                    } catch (Throwable t) {
                        err = "Falha na varredura: " + t.getMessage();
                    }
                    final LanOutcome fout = out;
                    final String ferr = err;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (my != runSeq) {
                                return;
                            }
                            finishLan(info, portArr, t0, fout, ferr, cancel.get());
                        }
                    });
                }
            }, "noel-scan-lan");
            th.setDaemon(true);
            th.start();
        }
    }

    private void beginRun() {
        running = true;
        resultBox.removeAllViews();
        progressBox.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressTv.setText("Preparando…");
        goBtn.setEnabledState(false);
        goBtn.setLabel("Varrendo…");
        cancelBtn.setVisibility(View.VISIBLE);
        cancelBtn.setEnabled(true);
        cancelBtn.setAlpha(1f);
        cancelBtn.setText("Cancelar");
    }

    private void endRun() {
        running = false;
        cancelFlag = null;
        progressBox.setVisibility(View.GONE);
        cancelBtn.setVisibility(View.GONE);
        goBtn.setLabel(mode == 0 ? "Escanear" : "Escanear rede");
        goBtn.setEnabledState(mode == 0 ? portsValid : lan != null || NetTools.lanInfo() != null);
    }

    private void postProgress(final int seq, final int done, final int total, final int open,
                              final int hostsFound, final boolean lanMode) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (seq != runSeq || !running) {
                    return;
                }
                int p = total <= 0 ? 0 : (int) Math.min(1000L, 1000L * done / total);
                progressBar.setProgress(p);
                if (lanMode) {
                    progressTv.setText("Testando rede… " + done + "/" + total
                            + (hostsFound > 0 ? " · " + hostsFound
                            + (hostsFound == 1 ? " aparelho encontrado" : " aparelhos encontrados") : ""));
                } else {
                    progressTv.setText("Testando portas… " + done + "/" + total
                            + (open > 0 ? " · " + open + (open == 1 ? " aberta" : " abertas") : ""));
                }
            }
        });
    }

    // ------------------------------------------------------------------ host

    private static final class ScanOutcome {
        final List<int[]> open;
        final int tested;
        final boolean cancelled;

        ScanOutcome(List<int[]> open, int tested, boolean cancelled) {
            this.open = open;
            this.tested = tested;
            this.cancelled = cancelled;
        }
    }

    private ScanOutcome scanHost(final InetAddress addr, final int[] portArr, final int timeoutMs,
                                 final AtomicBoolean cancel, final int seq) throws InterruptedException {
        int threads = Math.min(64, Math.max(4, portArr.length));
        ExecutorService pool = Executors.newFixedThreadPool(threads, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "noel-probe");
                t.setDaemon(true);
                return t;
            }
        });
        CompletionService<long[]> ecs = new ExecutorCompletionService<long[]>(pool);
        for (int port : portArr) {
            final int p = port;
            ecs.submit(new java.util.concurrent.Callable<long[]>() {
                @Override
                public long[] call() {
                    return new long[]{p, NetTools.probeTcp(addr, p, timeoutMs)};
                }
            });
        }
        List<int[]> open = new ArrayList<int[]>();
        int done = 0;
        int lastPosted = 0;
        long lastPostAt = 0L;
        try {
            while (done < portArr.length) {
                if (cancel.get()) {
                    break;
                }
                Future<long[]> f = ecs.poll(60, TimeUnit.MILLISECONDS);
                if (f == null) {
                    continue;
                }
                try {
                    long[] r = f.get();
                    if (r[1] >= 0) {
                        open.add(new int[]{(int) r[0], (int) r[1]});
                    }
                } catch (ExecutionException e) {
                    // tarefa falhou: conta como testada e segue
                }
                done++;
                long now = System.currentTimeMillis();
                if (done - lastPosted >= 4 || done == portArr.length || now - lastPostAt >= 140) {
                    lastPosted = done;
                    lastPostAt = now;
                    postProgress(seq, done, portArr.length, open.size(), 0, false);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        Collections.sort(open, new java.util.Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0);
            }
        });
        return new ScanOutcome(open, done, cancel.get());
    }

    private void finishHost(String target, int[] portArr, long t0, InetAddress addr, ScanOutcome out,
                            String err, boolean cancelled) {
        long elapsed = System.currentTimeMillis() - t0;
        endRun();
        if (err != null || out == null) {
            showError(err == null ? "Varredura sem resultado." : err);
            return;
        }
        JSONArray open = new JSONArray();
        for (int[] o : out.open) {
            open.put(NativeCore.obj("port", o[0], "ms", o[1]));
        }
        long now = System.currentTimeMillis();
        JSONObject rec = host.call("scan.record", NativeCore.obj(
                "mode", "host",
                "target", target,
                "when", WHEN.format(new Date(now)),
                "now", now,
                "today", Ui.today(),
                "elapsed_ms", elapsed,
                "total", out.tested,
                "open", open));
        if (!rec.optBoolean("ok", false)) {
            showError("Não foi possível registrar a varredura: " + rec.optString("error", "erro"));
            return;
        }
        lastRecord = rec;
        renderHost(rec, out, portArr.length, cancelled);
        host.refreshAll();
    }

    private void renderHost(JSONObject rec, ScanOutcome out, int planned, boolean cancelled) {
        resultBox.removeAllViews();
        LinearLayout card = ExtrasKit.card(ctx);
        TextView sum = ExtrasKit.paragraph(ctx, rec.optString("summary", ""), 14.5f, Ui.INK, Ui.MEDIUM);
        card.addView(sum);
        if (cancelled || out.tested < planned) {
            TextView warn = ExtrasKit.mono(ctx,
                    "Interrompida: " + out.tested + " de " + planned + " portas testadas.", 11.8f, Ui.AMBER);
            warn.setTextIsSelectable(false);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.dpi(5);
            card.addView(warn, wlp);
        }
        if (out.open.isEmpty()) {
            TextView none = ExtrasKit.subtitle(ctx, "Nenhuma porta aberta entre as " + out.tested + " testadas.");
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dpi(10);
            card.addView(none, nlp);
        } else {
            for (int i = 0; i < out.open.size(); i++) {
                int port = out.open.get(i)[0];
                int ms = out.open.get(i)[1];
                String svc = services.get(port);
                if (svc == null) {
                    svc = "";
                }
                LinearLayout row = ExtrasKit.row(ctx);
                row.setBackground(Ui.roundRect(13f, 0x10FFFFFF, 0x1CFFFFFF, 1f));
                row.setPadding(Ui.dpi(12), Ui.dpi(10), Ui.dpi(12), Ui.dpi(10));
                TextView pv = ExtrasKit.mono(ctx, String.valueOf(port), 16f, Ui.VIOLET);
                pv.setTextIsSelectable(false);
                pv.setTypeface(Ui.font(Ui.BOLD));
                row.addView(pv);
                TextView sv = ExtrasKit.mono(ctx, svc.isEmpty() ? "tcp" : svc, 12.5f, Ui.INK2);
                sv.setTextIsSelectable(false);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                slp.leftMargin = Ui.dpi(10);
                row.addView(sv, slp);
                TextView mv = ExtrasKit.mono(ctx, ms + " ms", 11.5f, Ui.INK3);
                mv.setTextIsSelectable(false);
                row.addView(mv);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = i == 0 ? Ui.dpi(12) : Ui.dpi(7);
                card.addView(row, rlp);
            }
        }
        addResultActions(card, rec);
        resultBox.addView(card);
    }

    // ------------------------------------------------------------------ rede local

    private static final class LanOutcome {
        final TreeMap<String, List<int[]>> hosts;
        final int testedHosts;
        final int testedTasks;
        final boolean cancelled;

        LanOutcome(TreeMap<String, List<int[]>> hosts, int testedHosts, int testedTasks, boolean cancelled) {
            this.hosts = hosts;
            this.testedHosts = testedHosts;
            this.testedTasks = testedTasks;
            this.cancelled = cancelled;
        }
    }

    private LanOutcome scanLan(final NetTools.LanInfo info, final int[] portArr, final int timeoutMs,
                               final AtomicBoolean cancel, final int seq) throws InterruptedException {
        final int nPorts = portArr.length;
        final List<String> targets = info.hosts;
        final int nHosts = targets.size();
        final int total = nHosts * nPorts;
        ExecutorService pool = Executors.newFixedThreadPool(64, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "noel-lan-probe");
                t.setDaemon(true);
                return t;
            }
        });
        CompletionService<long[]> ecs = new ExecutorCompletionService<long[]>(pool);
        int submitted = 0;
        for (int hi = 0; hi < nHosts; hi++) {
            final int hIdx = hi;
            final InetAddress addr = ipv4(targets.get(hi));
            if (addr == null) {
                continue;
            }
            for (int port : portArr) {
                final int p = port;
                ecs.submit(new java.util.concurrent.Callable<long[]>() {
                    @Override
                    public long[] call() {
                        return new long[]{hIdx, p, NetTools.probeTcp(addr, p, timeoutMs)};
                    }
                });
                submitted++;
            }
        }
        TreeMap<String, List<int[]>> found = new TreeMap<String, List<int[]>>();
        int[] perHostDone = new int[nHosts];
        int done = 0;
        int testedHosts = 0;
        int openCount = 0;
        int lastPosted = 0;
        long lastPostAt = 0L;
        try {
            while (done < submitted) {
                if (cancel.get()) {
                    break;
                }
                Future<long[]> f = ecs.poll(60, TimeUnit.MILLISECONDS);
                if (f == null) {
                    continue;
                }
                try {
                    long[] r = f.get();
                    int hIdx = (int) r[0];
                    if (r[2] >= 0) {
                        String ip = targets.get(hIdx);
                        List<int[]> list = found.get(ip);
                        if (list == null) {
                            list = new ArrayList<int[]>();
                            found.put(ip, list);
                        }
                        list.add(new int[]{(int) r[1], (int) r[2]});
                        openCount++;
                    }
                    perHostDone[hIdx]++;
                    if (perHostDone[hIdx] == nPorts) {
                        testedHosts++;
                    }
                } catch (ExecutionException e) {
                    // tarefa falhou: conta como testada
                }
                done++;
                long now = System.currentTimeMillis();
                if (done - lastPosted >= 24 || done == submitted || now - lastPostAt >= 160) {
                    lastPosted = done;
                    lastPostAt = now;
                    postProgress(seq, done, submitted, openCount, found.size(), true);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        for (List<int[]> list : found.values()) {
            Collections.sort(list, new java.util.Comparator<int[]>() {
                @Override
                public int compare(int[] a, int[] b) {
                    return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0);
                }
            });
        }
        return new LanOutcome(found, testedHosts, done, cancel.get());
    }

    private static InetAddress ipv4(String ip) {
        try {
            String[] parts = ip.split("\\.");
            if (parts.length != 4) {
                return null;
            }
            byte[] b = new byte[4];
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) {
                    return null;
                }
                b[i] = (byte) v;
            }
            return InetAddress.getByAddress(b);
        } catch (Throwable t) {
            return null;
        }
    }

    private void finishLan(NetTools.LanInfo info, int[] portArr, long t0, LanOutcome out,
                           String err, boolean cancelled) {
        long elapsed = System.currentTimeMillis() - t0;
        endRun();
        if (err != null || out == null) {
            showError(err == null ? "Varredura sem resultado." : err);
            return;
        }
        JSONArray hostsJson = new JSONArray();
        for (Map.Entry<String, List<int[]>> e : out.hosts.entrySet()) {
            JSONArray open = new JSONArray();
            for (int[] o : e.getValue()) {
                open.put(NativeCore.obj("port", o[0], "ms", o[1]));
            }
            hostsJson.put(NativeCore.obj("ip", e.getKey(), "open", open));
        }
        int tested = cancelled ? out.testedHosts : info.hosts.size();
        if (tested <= 0) {
            tested = info.hosts.size();
        }
        long now = System.currentTimeMillis();
        JSONObject rec = host.call("scan.record", NativeCore.obj(
                "mode", "lan",
                "target", info.cidr,
                "when", WHEN.format(new Date(now)),
                "now", now,
                "today", Ui.today(),
                "elapsed_ms", elapsed,
                "total", tested,
                "hosts", hostsJson));
        if (!rec.optBoolean("ok", false)) {
            showError("Não foi possível registrar a varredura: " + rec.optString("error", "erro"));
            return;
        }
        lastRecord = rec;
        renderLan(rec, out, info, cancelled);
        host.refreshAll();
    }

    private void renderLan(JSONObject rec, LanOutcome out, NetTools.LanInfo info, boolean cancelled) {
        resultBox.removeAllViews();
        LinearLayout card = ExtrasKit.card(ctx);
        card.addView(ExtrasKit.paragraph(ctx, rec.optString("summary", ""), 14.5f, Ui.INK, Ui.MEDIUM));
        if (cancelled) {
            TextView warn = ExtrasKit.mono(ctx,
                    "Interrompida: " + out.testedHosts + " de " + info.hosts.size() + " endereços completos.",
                    11.8f, Ui.AMBER);
            warn.setTextIsSelectable(false);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.dpi(5);
            card.addView(warn, wlp);
        }
        if (out.hosts.isEmpty()) {
            TextView none = ExtrasKit.subtitle(ctx,
                    "Nenhum aparelho da rede local respondeu nas portas testadas. Aparelhos com firewall "
                            + "que descartam conexões podem não aparecer.");
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dpi(10);
            card.addView(none, nlp);
        } else {
            int idx = 0;
            for (Map.Entry<String, List<int[]>> e : out.hosts.entrySet()) {
                LinearLayout item = ExtrasKit.column(ctx);
                item.setBackground(Ui.roundRect(13f, 0x10FFFFFF, 0x1CFFFFFF, 1f));
                int p = Ui.dpi(12);
                item.setPadding(p, Ui.dpi(10), p, Ui.dpi(10));
                TextView ip = ExtrasKit.mono(ctx, e.getKey(), 14.5f, Ui.INK);
                ip.setTextIsSelectable(false);
                ip.setTypeface(Ui.font(Ui.BOLD));
                item.addView(ip);
                StringBuilder sb = new StringBuilder();
                for (int[] o : e.getValue()) {
                    if (sb.length() > 0) {
                        sb.append("  ·  ");
                    }
                    String svc = services.get(o[0]);
                    sb.append(o[0]);
                    if (svc != null && !svc.isEmpty()) {
                        sb.append(' ').append(svc);
                    }
                }
                TextView portsTv = ExtrasKit.mono(ctx, sb.toString(), 12.5f, Ui.INK2);
                portsTv.setTextIsSelectable(false);
                LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ptlp.topMargin = Ui.dpi(5);
                item.addView(portsTv, ptlp);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ilp.topMargin = idx == 0 ? Ui.dpi(12) : Ui.dpi(7);
                card.addView(item, ilp);
                idx++;
            }
        }
        addResultActions(card, rec);
        resultBox.addView(card);
    }

    // ------------------------------------------------------------------ resultado comum

    private void addResultActions(LinearLayout card, final JSONObject rec) {
        LinearLayout actions = ExtrasKit.row(ctx);
        TextView copy = ExtrasKit.pill(ctx, "Copiar", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                ExtrasKit.copy(ctx, "Varredura", rec.optString("note_body", rec.optString("summary", "")));
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Ui.dpi(8);
        actions.addView(copy, clp);
        TextView note = ExtrasKit.pill(ctx, "Salvar como nota", Ui.VIOLET, true, new Runnable() {
            @Override
            public void run() {
                host.saveNote(rec.optString("note_title", "Varredura"),
                        rec.optString("note_body", ""),
                        rec.optJSONArray("note_tags"));
            }
        });
        actions.addView(note, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dpi(14);
        card.addView(actions, alp);
    }

    // ------------------------------------------------------------------ estados

    private void showIdle() {
        resultBox.removeAllViews();
        TextView hint = ExtrasKit.subtitle(ctx,
                "A varredura usa TCP connect com timeout curto. Portas fechadas ou filtradas não aparecem; "
                        + "resultado e nota ficam no histórico.");
        hint.setPadding(Ui.dpi(4), 0, Ui.dpi(4), 0);
        resultBox.addView(hint);
    }

    private void showError(String msg) {
        resultBox.removeAllViews();
        LinearLayout box = ExtrasKit.card(ctx);
        box.setBackground(Ui.roundRect(18f, 0x12FF5C7A, 0x3AFF5C7A, 1f));
        box.addView(ExtrasKit.title(ctx, "Varredura não concluída", 15.5f));
        TextView d = ExtrasKit.subtitle(ctx, msg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dpi(5);
        box.addView(d, dlp);
        TextView again = ExtrasKit.pill(ctx, "Tentar de novo", Ui.VIOLET, true, new Runnable() {
            @Override
            public void run() {
                startScan();
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dpi(12);
        box.addView(again, alp);
        resultBox.addView(box);
    }

    /** Tira esquema/caminho/porta e converte IDN; aceita IPv6 entre colchetes. */
    static String cleanTarget(String raw) {
        String s = DnsPanel.toAsciiHost(raw == null ? "" : raw.trim());
        if (s.startsWith("[") && s.endsWith("]") && s.length() > 2) {
            s = s.substring(1, s.length() - 1);
        }
        return s.trim();
    }
}
