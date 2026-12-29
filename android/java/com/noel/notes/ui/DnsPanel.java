package com.noel.notes.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;
import com.noel.notes.net.NetTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.IDN;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Resolvedor de DNS: o Rust monta a consulta e interpreta a resposta; esta tela só transporta
 * os bytes (UDP/TCP 53) e mostra o resultado, com "Salvar como nota" e registro no histórico.
 */
public final class DnsPanel implements ExtrasPanel {

    private static final String[] TYPES = {"A", "AAAA", "CNAME", "MX", "TXT", "NS", "PTR", "SOA", "SRV"};
    private static final int TIMEOUT_MS = 1600;
    private static final SimpleDateFormat WHEN = new SimpleDateFormat("dd/MM HH:mm", new Locale("pt", "BR"));

    private final Context ctx;
    private final SideDrawer.Host host;
    private final ScrollView root;
    private final EditText hostEt;
    private final EditText serverEt;
    private final GradientButton goBtn;
    private final LinearLayout resultBox;
    private final Fx3D.Roll roll;
    private final TextView[] chips = new TextView[TYPES.length];

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private String type = "A";
    private boolean busy = false;
    private int seq = 0;
    private JSONObject lastParsed;

    public DnsPanel(Context ctx, SideDrawer.Host host) {
        this.ctx = ctx;
        this.host = host;

        root = new ScrollView(ctx);
        root.setFillViewport(true);
        root.setVerticalScrollBarEnabled(false);
        root.setClipToPadding(false);

        LinearLayout col = ExtrasKit.column(ctx);
        col.setPadding(Ui.dpi(16), Ui.dpi(4), Ui.dpi(16), Ui.dpi(26));

        col.addView(ExtrasKit.label(ctx, "Nome ou endereço IP"));
        hostEt = ExtrasKit.field(ctx, "exemplo.com ou 1.1.1.1");
        hostEt.setImeOptions(EditorInfo.IME_ACTION_GO);
        hostEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    submit();
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dpi(6);
        col.addView(hostEt, hlp);

        TextView tl = ExtrasKit.label(ctx, "Tipo de registro");
        ExtrasKit.margins(tl, 0, 14, 0, 0);
        col.addView(tl);

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        LinearLayout chipRow = ExtrasKit.row(ctx);
        for (int i = 0; i < TYPES.length; i++) {
            final String t = TYPES[i];
            TextView ch = Ui.chip(ctx, t, t.equals(type), Ui.CYAN);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectType(t);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                clp.leftMargin = Ui.dpi(6);
            }
            chipRow.addView(ch, clp);
            chips[i] = ch;
        }
        hsv.addView(chipRow);
        LinearLayout.LayoutParams hsvlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hsvlp.topMargin = Ui.dpi(7);
        col.addView(hsv, hsvlp);

        TextView sl = ExtrasKit.label(ctx, "Servidor DNS (opcional)");
        ExtrasKit.margins(sl, 0, 14, 0, 0);
        col.addView(sl);
        serverEt = ExtrasKit.field(ctx, "vazio = automático");
        serverEt.setImeOptions(EditorInfo.IME_ACTION_GO);
        serverEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    submit();
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        svlp.topMargin = Ui.dpi(6);
        col.addView(serverEt, svlp);

        goBtn = new GradientButton(ctx, "Consultar");
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        glp.topMargin = Ui.dpi(16);
        goBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit();
            }
        });
        col.addView(goBtn, glp);

        resultBox = ExtrasKit.column(ctx);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dpi(18);
        col.addView(resultBox, rlp);

        showIdle();

        root.addView(col, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        // formulário participa da escada; a caixa de resultado fica parada para leitura
        roll = Fx3D.Roll.onScroll(root);
        roll.auto(col, resultBox);
    }

    @Override
    public View view() {
        return root;
    }

    @Override
    public void onShow() {
        // sem carga automática: a tela espera o endereço
    }

    @Override
    public void onHide() {
        seq++;
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
    }

    @Override
    public boolean onBack() {
        return false;
    }

    // ------------------------------------------------------------------ tipo

    private void selectType(String t) {
        if (busy || t.equals(type)) {
            return;
        }
        type = t;
        for (int i = 0; i < TYPES.length; i++) {
            boolean sel = TYPES[i].equals(type);
            chips[i].setBackground(Ui.chipBg(sel, Ui.CYAN));
            chips[i].setTextColor(sel ? Ui.DARK_TEXT : Ui.INK2);
        }
    }

    // ------------------------------------------------------------------ consulta

    private void submit() {
        if (busy) {
            return;
        }
        String raw = hostEt.getText().toString().trim();
        if (raw.isEmpty()) {
            hostEt.requestFocus();
            showError("Digite um domínio ou endereço IP para consultar.", false);
            return;
        }
        hideKeyboard();
        String ascii = toAsciiHost(raw);
        String server = serverEt.getText().toString().trim();
        JSONObject built = host.call("dns.build", NativeCore.obj("host", ascii, "type", type));
        if (!built.optBoolean("ok", false)) {
            showError(built.optString("error", "consulta inválida"), false);
            return;
        }
        final int id = built.optInt("id", 0);
        final String qname = built.optString("qname", "");
        final String normHost = built.optString("host", ascii);
        final String effType = built.optString("type", type);
        final boolean autoPtr = built.optBoolean("auto_ptr", false);
        final byte[] query;
        try {
            query = NetTools.unhex(built.optString("query_hex", ""));
        } catch (Exception e) {
            showError("Consulta inválida.", false);
            return;
        }
        if (query.length < 12 || id <= 0) {
            showError("Consulta inválida.", false);
            return;
        }

        final int my = ++seq;
        setBusy(true);
        showLoading(normHost, effType);
        io.execute(new Runnable() {
            @Override
            public void run() {
                NetTools.DnsReply reply = null;
                String err = null;
                try {
                    reply = NetTools.dnsQuery(ctx, query, id, server, TIMEOUT_MS);
                } catch (IOException e) {
                    err = e.getMessage();
                } catch (Throwable t) {
                    err = "falha inesperada: " + t.getMessage();
                }
                if (my != seq) {
                    return;
                }
                final NetTools.DnsReply out = reply;
                final String fail = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (my != seq) {
                            return;
                        }
                        if (out == null) {
                            setBusy(false);
                            showError(fail == null ? "Nenhum servidor respondeu." : fail, true);
                            return;
                        }
                        finishQuery(id, normHost, effType, qname, autoPtr, out);
                    }
                });
            }
        });
    }

    private void finishQuery(int id, String normHost, String effType, String qname, boolean autoPtr,
                             NetTools.DnsReply reply) {
        long now = System.currentTimeMillis();
        int today = Ui.today();
        String when = WHEN.format(new Date(now));
        JSONObject parsed = host.call("dns.parse", NativeCore.obj(
                "id", id,
                "host", normHost,
                "type", effType,
                "server", reply.server,
                "response_hex", NetTools.hex(reply.data),
                "elapsed_ms", reply.elapsedMs,
                "auto_ptr", autoPtr,
                "qname", qname,
                "when", when,
                "now", now,
                "today", today));
        setBusy(false);
        if (!parsed.optBoolean("ok", false)) {
            lastParsed = null;
            showError(parsed.optString("error", "resposta inválida do servidor"), true);
            return;
        }
        lastParsed = parsed;
        renderResult(parsed, reply.tcp);
        host.refreshAll();
    }

    private void setBusy(boolean b) {
        busy = b;
        goBtn.setEnabledState(!b);
        goBtn.setLabel(b ? "Consultando…" : "Consultar");
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(hostEt.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ estados visuais

    private void showIdle() {
        resultBox.removeAllViews();
        TextView hint = ExtrasKit.subtitle(ctx,
                "A resposta aparece aqui com status, TTL e servidor. Um IP literal vira consulta PTR "
                        + "reversa automaticamente. Toque em “Salvar como nota” para guardar o resultado.");
        hint.setPadding(Ui.dpi(4), 0, Ui.dpi(4), 0);
        resultBox.addView(hint);
    }

    private void showLoading(String normHost, String effType) {
        resultBox.removeAllViews();
        LinearLayout box = ExtrasKit.card(ctx);
        LinearLayout row = ExtrasKit.row(ctx);
        ProgressBar pb = new ProgressBar(ctx);
        pb.setIndeterminate(true);
        pb.setIndeterminateTintList(ColorStateList.valueOf(Ui.CYAN));
        int size = Ui.dpi(26);
        row.addView(pb, new LinearLayout.LayoutParams(size, size));
        TextView tv = ExtrasKit.mono(ctx, "Consultando " + normHost + " (" + effType + ")…", 13f, Ui.INK2);
        tv.setTextIsSelectable(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dpi(10);
        row.addView(tv, tlp);
        box.addView(row);
        resultBox.addView(box);
    }

    private void showError(String msg, boolean retry) {
        resultBox.removeAllViews();
        LinearLayout box = ExtrasKit.card(ctx);
        box.setBackground(Ui.roundRect(18f, 0x12FF5C7A, 0x3AFF5C7A, 1f));
        TextView t = ExtrasKit.title(ctx, "Sem resposta", 15.5f);
        box.addView(t);
        TextView d = ExtrasKit.subtitle(ctx, msg == null || msg.isEmpty() ? "falha desconhecida" : msg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dpi(5);
        box.addView(d, dlp);
        if (retry) {
            LinearLayout row = ExtrasKit.row(ctx);
            TextView again = ExtrasKit.pill(ctx, "Tentar de novo", Ui.CYAN, true, new Runnable() {
                @Override
                public void run() {
                    submit();
                }
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            alp.topMargin = Ui.dpi(12);
            row.addView(again, alp);
            box.addView(row);
        }
        resultBox.addView(box);
    }

    private void renderResult(final JSONObject r, boolean tcp) {
        resultBox.removeAllViews();
        LinearLayout card = ExtrasKit.card(ctx);
        int rcode = r.optInt("rcode", 0);
        String status = r.optString("status", "");
        long ms = r.optLong("elapsed_ms", 0);
        String server = r.optString("server", "");
        JSONArray answers = r.optJSONArray("answers");
        int n = answers == null ? 0 : answers.length();

        LinearLayout top = ExtrasKit.row(ctx);
        TextView st = ExtrasKit.mono(ctx, status, 14f, rcode == 0 ? Ui.CYAN : Ui.AMBER);
        st.setTextIsSelectable(false);
        st.setTypeface(Ui.font(Ui.BOLD));
        top.addView(st);
        TextView meta = ExtrasKit.mono(ctx,
                (tcp ? "TCP" : "UDP") + " · " + ms + " ms · " + server, 11.5f, Ui.INK3);
        meta.setTextIsSelectable(false);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = Ui.dpi(8);
        top.addView(meta, mlp);
        card.addView(top);

        TextView q = ExtrasKit.mono(ctx,
                r.optString("host", "") + "  " + r.optString("type", "")
                        + (r.optBoolean("auto_ptr", false) ? "  ·  PTR automático" : ""),
                12f, Ui.INK2);
        q.setTextIsSelectable(false);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = Ui.dpi(5);
        card.addView(q, qlp);

        if (n == 0) {
            String msg;
            if (rcode == 0) {
                msg = "Nenhum registro " + r.optString("type", "") + " encontrado para este nome.";
            } else {
                String txt = r.optString("status_text", "");
                msg = txt.isEmpty() ? status : status + " — " + txt;
            }
            TextView empty = ExtrasKit.subtitle(ctx, msg);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dpi(10);
            card.addView(empty, elp);
        } else {
            for (int i = 0; i < n; i++) {
                JSONObject a = answers.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                LinearLayout item = ExtrasKit.column(ctx);
                item.setBackground(Ui.roundRect(13f, 0x10FFFFFF, 0x1CFFFFFF, 1f));
                int p = Ui.dpi(12);
                item.setPadding(p, p, p, p);

                LinearLayout head = ExtrasKit.row(ctx);
                TextView name = ExtrasKit.mono(ctx, a.optString("name", ""), 11.5f, Ui.INK3);
                name.setTextIsSelectable(false);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                head.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                TextView typ = ExtrasKit.mono(ctx, a.optString("type", ""), 12f, Ui.CYAN);
                typ.setTextIsSelectable(false);
                typ.setTypeface(Ui.font(Ui.BOLD));
                LinearLayout.LayoutParams typlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                typlp.leftMargin = Ui.dpi(8);
                head.addView(typ, typlp);
                TextView ttl = ExtrasKit.mono(ctx, "TTL " + a.optLong("ttl", 0) + " s", 11f, Ui.INK3);
                ttl.setTextIsSelectable(false);
                LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ttlp.leftMargin = Ui.dpi(8);
                head.addView(ttl, ttlp);
                item.addView(head);

                TextView val = ExtrasKit.paragraph(ctx, a.optString("value", ""), 14.8f, Ui.INK, Ui.MEDIUM);
                val.setTypeface(Ui.font(Ui.REGULAR));
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                vlp.topMargin = Ui.dpi(5);
                item.addView(val, vlp);

                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ilp.topMargin = i == 0 ? Ui.dpi(12) : Ui.dpi(8);
                card.addView(item, ilp);
            }
        }

        // ações: copiar + salvar como nota
        LinearLayout actions = ExtrasKit.row(ctx);
        TextView copy = ExtrasKit.pill(ctx, "Copiar", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                ExtrasKit.copy(ctx, "DNS", plainText(r));
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Ui.dpi(8);
        actions.addView(copy, clp);
        final JSONObject saved = r;
        TextView note = ExtrasKit.pill(ctx, "Salvar como nota", Ui.CYAN, true, new Runnable() {
            @Override
            public void run() {
                host.saveNote(saved.optString("note_title", "DNS"),
                        saved.optString("note_body", ""),
                        saved.optJSONArray("note_tags"));
            }
        });
        actions.addView(note, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dpi(14);
        card.addView(actions, alp);

        resultBox.addView(card);
    }

    private static String plainText(JSONObject r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.optString("host", "")).append(" (").append(r.optString("type", "")).append(")\n");
        sb.append(r.optString("status", "")).append(" · ").append(r.optLong("elapsed_ms", 0))
                .append(" ms · ").append(r.optString("server", "")).append("\n");
        JSONArray answers = r.optJSONArray("answers");
        if (answers != null) {
            for (int i = 0; i < answers.length(); i++) {
                JSONObject a = answers.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                sb.append(a.optString("name", "")).append("  ").append(a.optString("type", ""))
                        .append("  TTL ").append(a.optLong("ttl", 0)).append(" s  ")
                        .append(a.optString("value", "")).append("\n");
            }
        } else {
            sb.append(r.optString("status_text", ""));
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ IDN

    /** Converte domínio com acentos para punycode antes de entregar ao núcleo (que só fala ASCII). */
    static String toAsciiHost(String raw) {
        String s = raw == null ? "" : raw.trim();
        boolean nonAscii = false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                nonAscii = true;
                break;
            }
        }
        if (!nonAscii) {
            return s;
        }
        try {
            String t = s;
            int scheme = t.indexOf("://");
            if (scheme >= 0) {
                t = t.substring(scheme + 3);
            }
            int cut = t.length();
            int slash = t.indexOf('/');
            if (slash >= 0) {
                cut = Math.min(cut, slash);
            }
            int query = t.indexOf('?');
            if (query >= 0) {
                cut = Math.min(cut, query);
            }
            int hash = t.indexOf('#');
            if (hash >= 0) {
                cut = Math.min(cut, hash);
            }
            t = t.substring(0, cut);
            if (t.startsWith("[")) {
                return s;
            }
            String port = "";
            int colon = t.lastIndexOf(':');
            if (colon >= 0 && t.indexOf(':') == colon) {
                port = t.substring(colon);
                t = t.substring(0, colon);
            }
            boolean dot = t.endsWith(".");
            if (dot) {
                t = t.substring(0, t.length() - 1);
            }
            if (t.isEmpty()) {
                return s;
            }
            return IDN.toASCII(t) + (dot ? "." : "") + port;
        } catch (Throwable e) {
            return s;
        }
    }
}
