package com.noel.notes;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.core.NativeCore;
import com.noel.notes.ui.ActivityTab;
import com.noel.notes.ui.AuroraBackgroundView;
import com.noel.notes.ui.BoardScreen;
import com.noel.notes.ui.CalendarTab;
import com.noel.notes.ui.EditorScreen;
import com.noel.notes.ui.FabView;
import com.noel.notes.ui.GlassBottomNav;
import com.noel.notes.ui.GradientButton;
import com.noel.notes.ui.NotesTab;
import com.noel.notes.ui.Sheets;
import com.noel.notes.ui.SideDrawer;
import com.noel.notes.ui.Snack;
import com.noel.notes.ui.TabPager;
import com.noel.notes.ui.TaskSheet;
import com.noel.notes.ui.TasksTab;
import com.noel.notes.ui.ThemeScreen;
import com.noel.notes.ui.Ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Atividade única do Noel Notes.
 * Casca fina: aurora de fundo, quatro abas, navegação inferior, FAB, editor em tela cheia e folhas.
 * Toda a lógica (dados, busca, calendário, estatísticas, backup) vive no núcleo Rust via NativeCore.
 */
public class MainActivity extends Activity implements EditorScreen.Host, SideDrawer.Host, BoardScreen.Host, ThemeScreen.Host {

    private static final int REQ_EXPORT = 4101;
    private static final int REQ_IMPORT = 4102;
    private static final long MAX_BACKUP_BYTES = 64L * 1024L * 1024L;

    private FrameLayout root;
    private TabPager pager;
    private FrameLayout snackHost;
    private AuroraBackgroundView aurora;
    private GlassBottomNav nav;
    private FabView fab;

    private NotesTab notesTab;
    private TasksTab tasksTab;
    private CalendarTab calendarTab;
    private ActivityTab activityTab;

    private EditorScreen editor;
    private SideDrawer drawer;
    private BoardScreen boardScreen;
    private ThemeScreen themeScreen;
    private View fatalView;

    private SharedPreferences prefs;
    private int currentTab = 0;
    private boolean discreet = false;

    private int insetTop = 0;
    private int insetNav = 0;
    private int insetIme = 0;
    private boolean insetApplied = false;

    private String pendingExportJson;

    // ------------------------------------------------------------ ciclo de vida

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Ui.loadTheme(this);
        prefs = getSharedPreferences("noel_notes", MODE_PRIVATE);
        discreet = prefs.getBoolean("discreet", false);

        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
            w.setStatusBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT < 30) {
            w.setStatusBarColor(Ui.BG);
            w.setNavigationBarColor(Ui.BG);
        }
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        bootstrap();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (aurora != null) {
            aurora.setActive(true);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (editor != null) {
            editor.flush();
        }
        if (aurora != null) {
            aurora.setActive(false);
        }
    }

    @Override
    public void onBackPressed() {
        if (fatalView != null) {
            super.onBackPressed();
            return;
        }
        if (editor != null) {
            editor.close();
            return;
        }
        if (themeScreen != null && themeScreen.getVisibility() == View.VISIBLE) {
            themeScreen.handleBack();
            return;
        }
        if (boardScreen != null && boardScreen.getVisibility() == View.VISIBLE) {
            if (boardScreen.handleBack()) {
                return;
            }
            closeBoard(boardScreen);
            return;
        }
        if (drawer != null && drawer.handleBack()) {
            return;
        }
        if (currentTab != 0) {
            selectTab(0, true);
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ inicialização

    private void bootstrap() {
        try {
            NativeCore.init(this);
        } catch (NativeCore.CoreError e) {
            showFatal(e.getMessage());
            return;
        }
        buildUi();

        JSONObject info = call("app.info", null);
        if (info.optBoolean("ok", false)) {
            if (info.optBoolean("recovered", false)) {
                snack("O arquivo principal estava corrompido; os dados foram recuperados do backup automático.", null, null);
            } else if (!info.isNull("load_note")) {
                String note = info.optString("load_note", "");
                if (!note.isEmpty()) {
                    snack("Aviso ao carregar: " + note, null, null);
                }
            }
        }
    }

    private void buildUi() {
        fatalView = null;
        editor = null;
        drawer = null;
        boardScreen = null;
        themeScreen = null;
        insetApplied = false;
        root.removeAllViews();

        aurora = new AuroraBackgroundView(this);
        root.addView(aurora, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        pager = new TabPager(this);
        notesTab = new NotesTab(this);
        tasksTab = new TasksTab(this);
        calendarTab = new CalendarTab(this);
        activityTab = new ActivityTab(this);
        View[] pages = {notesTab, tasksTab, calendarTab, activityTab};
        for (View page : pages) {
            pager.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        pager.setListener(new TabPager.Listener() {
            @Override
            public void onSwipeSelected(int index) {
                applyTabState(index);
            }

            @Override
            public void onEdgePull(float pull) {
                if (drawer != null) {
                    drawer.onEdgePull(pull);
                }
            }

            @Override
            public void onEdgeRelease(boolean openWanted) {
                if (drawer != null) {
                    drawer.onEdgeRelease(openWanted);
                }
            }
        });
        root.addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // navegação inferior em vidro
        nav = new GlassBottomNav(this);
        GradientDrawable navBg = new GradientDrawable();
        navBg.setShape(GradientDrawable.RECTANGLE);
        float nr = Ui.dp(26f);
        navBg.setCornerRadii(new float[]{nr, nr, nr, nr, 0, 0, 0, 0});
        navBg.setColor(0xF20A0E1A);
        navBg.setStroke(Math.max(1, Ui.dpi(1)), 0x24FFFFFF);
        nav.setBackground(navBg);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(GlassBottomNav.HEIGHT_DP));
        navLp.gravity = Gravity.BOTTOM;
        root.addView(nav, navLp);
        nav.setListener(new GlassBottomNav.Listener() {
            @Override
            public void onTab(int index) {
                if (index != currentTab) {
                    selectTab(index, true);
                }
            }
        });

        fab = new FabView(this, R.drawable.ic_edit);
        fab.setContentDescription("Nova nota");
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = Ui.dpi(18f);
        fabLp.bottomMargin = Ui.dpi(GlassBottomNav.HEIGHT_DP + 16f);
        root.addView(fab, fabLp);
        Ui.bindClick(fab, new Runnable() {
            @Override
            public void run() {
                onFab();
            }
        });

        // gaveta de extras (overlay acima do FAB/nav; o editor e as folhas ficam acima dela)
        drawer = new SideDrawer(this, this);
        root.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // quadro (canvas) em tela cheia, acima da gaveta e abaixo do snack
        boardScreen = new BoardScreen(this, this);
        boardScreen.setVisibility(View.GONE);
        root.addView(boardScreen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // cores do app em tela cheia, acima do quadro e abaixo do snack
        themeScreen = new ThemeScreen(this, this);
        themeScreen.setVisibility(View.GONE);
        root.addView(themeScreen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        snackHost = new FrameLayout(this);
        snackHost.setClickable(false);
        snackHost.setFocusable(false);
        root.addView(snackHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        applyInsets(0, 0, 0);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int top = insets.getInsets(WindowInsets.Type.statusBars()
                            | WindowInsets.Type.displayCutout()).top;
                    int navB = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
                    int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                    applyInsets(top, navB, ime);
                    return insets;
                }
            });
            root.requestApplyInsets();
        }

        int last = prefs.getInt("lastTab", 0);
        if (last < 0 || last > 3) {
            last = 0;
        }
        selectTab(last, false);
        // todas as páginas já ficam montadas: as vizinhas entram com conteúdo no arrasto
        refreshAll();
    }

    private void showFatal(String msg) {
        if (fatalView != null) {
            root.removeView(fatalView);
            fatalView = null;
        }
        editor = null;
        final FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(Ui.BG);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dpi(22), Ui.dpi(22), Ui.dpi(22), Ui.dpi(22));
        col.setBackground(Ui.roundRect(22f, 0xFF10141F, 0x26FFFFFF, 1f));

        TextView title = new TextView(this);
        title.setText("Não foi possível abrir o Noel Notes");
        Ui.tf(title, 20f, Ui.INK, Ui.BOLD);
        col.addView(title);

        TextView m = new TextView(this);
        m.setText(msg == null || msg.isEmpty() ? "Falha desconhecida no núcleo." : msg);
        Ui.tf(m, 14.5f, Ui.INK2, Ui.REGULAR);
        m.setLineSpacing(Ui.dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(10);
        mlp.bottomMargin = Ui.dpi(18);
        col.addView(m, mlp);

        GradientButton retry = new GradientButton(this, "Tentar novamente");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (fatalView == wrap) {
                    root.removeView(wrap);
                    fatalView = null;
                }
                bootstrap();
            }
        });
        col.addView(retry, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(50)));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        clp.leftMargin = Ui.dpi(20);
        clp.rightMargin = Ui.dpi(20);
        wrap.addView(col, clp);

        root.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fatalView = wrap;
    }

    // ------------------------------------------------------------ insets e abas

    private void applyInsets(int top, int navB, int ime) {
        if (insetApplied && top == insetTop && navB == insetNav && ime == insetIme) {
            return;
        }
        insetApplied = true;
        insetTop = top;
        insetNav = navB;
        insetIme = ime;

        if (pager != null) {
            pager.setPadding(0, top, 0, navB + Ui.dpi(GlassBottomNav.HEIGHT_DP));
        }
        if (nav != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) nav.getLayoutParams();
            lp.height = Ui.dpi(GlassBottomNav.HEIGHT_DP) + navB;
            lp.bottomMargin = 0;
            nav.setLayoutParams(lp);
            if (nav.getPaddingBottom() != navB) {
                nav.setPadding(0, 0, 0, navB);
            }
        }
        if (fab != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fab.getLayoutParams();
            lp.bottomMargin = navB + Ui.dpi(GlassBottomNav.HEIGHT_DP + 16f);
            lp.rightMargin = Ui.dpi(18f);
            fab.setLayoutParams(lp);
        }
        if (editor != null) {
            editor.applyInsets(top, navB, ime);
        }
        if (drawer != null) {
            drawer.applyInsets(top, navB, ime);
        }
        if (boardScreen != null) {
            boardScreen.applyInsets(top, navB, ime);
        }
        if (themeScreen != null) {
            themeScreen.applyInsets(top, navB);
        }
    }

    private void selectTab(int index, boolean animate) {
        if (pager == null || index < 0 || index > 3) {
            return;
        }
        pager.setCurrent(index, animate && index != currentTab);
        applyTabState(index);
    }

    /** Efeitos de estar na aba index (nav, FAB, dados, prefs); quem move a página é o chamador. */
    private void applyTabState(int index) {
        if (nav == null || index < 0 || index > 3) {
            return;
        }
        boolean changed = currentTab != index;
        currentTab = index;
        nav.setSelectedTab(index);
        if (drawer != null) {
            drawer.setEdgeEnabled(index == 0);
        }
        switch (index) {
            case 0:
                fab.setIcon(R.drawable.ic_edit);
                fab.setContentDescription("Nova nota");
                notesTab.onShown();
                break;
            case 1:
                fab.setIcon(R.drawable.ic_plus);
                fab.setContentDescription("Nova tarefa");
                tasksTab.onShown();
                break;
            case 2:
                fab.setIcon(R.drawable.ic_clock);
                fab.setContentDescription("Ir para hoje");
                calendarTab.onShown();
                break;
            case 3:
                fab.setIcon(R.drawable.ic_edit);
                fab.setContentDescription("Nova nota");
                activityTab.onShown();
                break;
            default:
                break;
        }
        if (changed) {
            fab.pulse();
        }
        prefs.edit().putInt("lastTab", index).apply();
    }

    private void onFab() {
        switch (currentTab) {
            case 1:
                openTaskSheet(null);
                break;
            case 2:
                calendarTab.goToday();
                snack("De volta para hoje.", null, null);
                break;
            case 0:
            case 3:
            default:
                openEditor(0);
                break;
        }
    }

    // ------------------------------------------------------------ EditorScreen.Host

    @Override
    public JSONObject call(String method, JSONObject args) {
        return NativeCore.call(method, args);
    }

    @Override
    public int topInset() {
        return insetTop;
    }

    @Override
    public int bottomInset() {
        return insetNav;
    }

    @Override
    public int imeInset() {
        return insetIme;
    }

    @Override
    public void closeEditor(EditorScreen ed) {
        if (editor == ed) {
            editor = null;
            root.removeView(ed);
        }
        refreshAll();
    }

    @Override
    public void refreshAll() {
        if (notesTab != null) {
            notesTab.refresh();
        }
        if (tasksTab != null) {
            tasksTab.refresh();
        }
        if (calendarTab != null) {
            calendarTab.refresh();
        }
        if (activityTab != null) {
            activityTab.refresh();
        }
    }

    @Override
    public void snack(String msg, String action, Runnable r) {
        if (snackHost == null || msg == null) {
            return;
        }
        float margin = Ui.dpi(GlassBottomNav.HEIGHT_DP + 14f) + insetNav;
        if (editor != null) {
            margin = Ui.dpi(56f) + Math.max(insetNav, insetIme);
        }
        Snack.show(snackHost, msg, action, r, margin);
    }

    @Override
    public void shareText(String title, String body) {
        String t = title == null ? "" : title.trim();
        String b = body == null ? "" : body.trim();
        String text = t.isEmpty() ? b : (b.isEmpty() ? t : t + "\n\n" + b);
        if (text.isEmpty()) {
            snack("Nada para compartilhar.", null, null);
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        if (!t.isEmpty()) {
            i.putExtra(Intent.EXTRA_SUBJECT, t);
        }
        i.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(i, "Compartilhar nota"));
        } catch (ActivityNotFoundException e) {
            snack("Nenhum aplicativo disponível para compartilhar.", null, null);
        }
    }

    @Override
    public void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            snack("Área de transferência indisponível.", null, null);
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText(label == null ? "Noel Notes" : label, text == null ? "" : text));
        snack("Texto copiado para a área de transferência.", null, null);
    }

    public boolean discreet() {
        return discreet;
    }

    // ------------------------------------------------------------ notas

    public void openEditor(final long id) {
        if (editor != null) {
            return;
        }
        if (drawer != null && drawer.isOpen()) {
            drawer.closeInstant();
        }
        JSONObject note = null;
        if (id > 0) {
            JSONObject r = call("notes.get", NativeCore.obj("id", id));
            if (!r.optBoolean("ok", false)) {
                snack("Não foi possível abrir a nota: " + r.optString("error", "erro"), null, null);
                refreshAll();
                return;
            }
            note = r.optJSONObject("note");
            if (note == null) {
                snack("Nota não encontrada.", null, null);
                refreshAll();
                return;
            }
        }
        final EditorScreen ed = new EditorScreen(this, note);
        ed.setAlpha(0f);
        ed.setTranslationY(Ui.dp(20f));
        editor = ed;
        int idx = root.indexOfChild(snackHost);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(ed, idx < 0 ? root.getChildCount() : idx, lp);
        ed.applyInsets(insetTop, insetNav, insetIme);
        ed.animate().alpha(1f).translationY(0f).setDuration(190)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    public void noteMenu(final JSONObject card) {
        if (card == null) {
            return;
        }
        final long id = card.optLong("id", 0L);
        final boolean pinned = card.optBoolean("pinned", false);
        final boolean blur = card.optBoolean("blur", false);
        String title = card.optString("display_title", "Nota");

        Sheets.Act pinAct = Sheets.act(pinned ? "Desafixar" : "Fixar no topo", R.drawable.ic_pin, Ui.CYAN,
                new Runnable() {
                    @Override
                    public void run() {
                        setNoteFlag("notes.set_pin", "pinned", id, !pinned);
                    }
                });
        Sheets.Act blurAct = Sheets.act(blur ? "Remover desfoque" : "Proteger com desfoque",
                R.drawable.ic_eye_off, Ui.PINK, new Runnable() {
                    @Override
                    public void run() {
                        setNoteFlag("notes.set_blur", "blur", id, !blur);
                    }
                });
        Sheets.Act dupAct = Sheets.act("Duplicar nota", R.drawable.ic_copy, Ui.VIOLET, new Runnable() {
            @Override
            public void run() {
                duplicateNote(id);
            }
        });
        Sheets.Act shareAct = Sheets.act("Compartilhar", R.drawable.ic_share, Ui.CYAN, new Runnable() {
            @Override
            public void run() {
                shareNote(id);
            }
        });
        Sheets.Act delAct = Sheets.danger("Excluir nota", R.drawable.ic_trash, new Runnable() {
            @Override
            public void run() {
                deleteNote(id);
            }
        });
        Sheets.actions(this, title, "NOTA", pinAct, blurAct, dupAct, shareAct, delAct);
    }

    private void setNoteFlag(String method, String key, long id, boolean value) {
        JSONObject r = call(method, NativeCore.obj("id", id, key, value));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível alterar: " + r.optString("error", "erro"), null, null);
            return;
        }
        refreshAll();
        if ("pinned".equals(key)) {
            snack(value ? "Nota fixada no topo." : "Nota desafixada.", null, null);
        } else {
            snack(value ? "Nota protegida: o conteúdo fica desfocado na lista." : "Desfoque removido.", null, null);
        }
    }

    private void duplicateNote(long id) {
        JSONObject r = call("notes.duplicate", NativeCore.obj(
                "id", id, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível duplicar: " + r.optString("error", "erro"), null, null);
            return;
        }
        refreshAll();
        snack("Nota duplicada.", null, null);
    }

    private void shareNote(long id) {
        JSONObject r = call("notes.get", NativeCore.obj("id", id));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível abrir a nota: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONObject n = r.optJSONObject("note");
        if (n == null) {
            snack("Nota não encontrada.", null, null);
            return;
        }
        shareText(n.optString("title", ""), n.optString("body", ""));
    }

    private void deleteNote(final long id) {
        JSONObject r = call("notes.delete", NativeCore.obj(
                "id", id, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
            return;
        }
        final JSONObject snapshot = r.optJSONObject("note");
        refreshAll();
        snack("Nota excluída.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                if (snapshot == null) {
                    return;
                }
                JSONObject rr = call("notes.restore", NativeCore.obj("note", snapshot,
                        "now", System.currentTimeMillis(), "today", Ui.today()));
                if (rr.optBoolean("ok", false)) {
                    refreshAll();
                    snack("Nota restaurada.", null, null);
                } else {
                    refreshAll();
                    snack("Não foi possível restaurar: " + rr.optString("error", "erro"), null, null);
                }
            }
        });
    }

    // ------------------------------------------------------------ tarefas

    public void openTaskSheet(JSONObject task) {
        TaskSheet.open(this, task);
    }

    public void deleteTask(final long id) {
        JSONObject r = call("tasks.delete", NativeCore.obj(
                "id", id, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
            return;
        }
        final JSONObject snapshot = r.optJSONObject("task");
        refreshAll();
        snack("Tarefa excluída.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                if (snapshot == null) {
                    return;
                }
                JSONObject rr = call("tasks.restore", NativeCore.obj("task", snapshot,
                        "now", System.currentTimeMillis(), "today", Ui.today()));
                if (rr.optBoolean("ok", false)) {
                    refreshAll();
                    snack("Tarefa restaurada.", null, null);
                } else {
                    refreshAll();
                    snack("Não foi possível restaurar: " + rr.optString("error", "erro"), null, null);
                }
            }
        });
    }

    // ------------------------------------------------------------ SideDrawer.Host / BoardScreen.Host

    /** Salva uma nota criada por uma ferramenta (DNS, scanner) e oferece abrir no editor. */
    @Override
    public long saveNote(String title, String body, JSONArray tags) {
        long now = System.currentTimeMillis();
        JSONObject r = call("notes.save", NativeCore.obj(
                "title", title == null ? "" : title,
                "body", body == null ? "" : body,
                "tags", tags == null ? new JSONArray() : tags,
                "now", now,
                "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível salvar a nota: " + r.optString("error", "erro"), null, null);
            return 0;
        }
        final long id = r.optLong("id", 0);
        refreshAll();
        snack("Nota salva em Notas.", "ABRIR", new Runnable() {
            @Override
            public void run() {
                openEditor(id);
            }
        });
        return id;
    }

    @Override
    public void openBoard(final long id) {
        if (boardScreen == null) {
            return;
        }
        if (!boardScreen.open(id)) {
            String err = boardScreen.lastError == null || boardScreen.lastError.isEmpty()
                    ? "erro" : boardScreen.lastError;
            snack("Não foi possível abrir o quadro: " + err, null, null);
            return;
        }
        if (drawer != null) {
            drawer.closeInstant();
        }
        boardScreen.setVisibility(View.VISIBLE);
        boardScreen.setAlpha(0f);
        boardScreen.setTranslationY(Ui.dp(16f));
        boardScreen.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        boardScreen.applyInsets(insetTop, insetNav, insetIme);
    }

    @Override
    public void closeBoard(BoardScreen screen) {
        if (screen == null || screen != boardScreen) {
            return;
        }
        screen.setVisibility(View.GONE);
        screen.animate().cancel();
        refreshAll();
    }

    // ------------------------------------------------------------ cores do app

    /** Abre a tela de cores (ponto 2): paletas prontas + quatro acentos ajustáveis. */
    @Override
    public void openTheme() {
        if (themeScreen == null) {
            return;
        }
        if (drawer != null) {
            drawer.closeInstant();
        }
        if (editor != null) {
            editor.flush();
        }
        themeScreen.open();
        themeScreen.setVisibility(View.VISIBLE);
        themeScreen.setAlpha(0f);
        themeScreen.setTranslationY(Ui.dp(14f));
        themeScreen.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        themeScreen.applyInsets(insetTop, insetNav);
    }

    @Override
    public void closeTheme(ThemeScreen screen, boolean changed) {
        if (screen == null || screen != themeScreen) {
            return;
        }
        screen.animate().cancel();
        screen.setVisibility(View.GONE);
        if (changed) {
            // recria a Activity: abas, gaveta, aurora, navegação e folhas nascem com a paleta nova
            recreate();
        }
    }

    // ------------------------------------------------------------ ajustes

    public void showSettings() {
        Sheets.Act export = Sheets.act("Exportar backup", R.drawable.ic_upload, Ui.CYAN, new Runnable() {
            @Override
            public void run() {
                startExport();
            }
        });
        Sheets.Act imp = Sheets.act("Importar backup", R.drawable.ic_download, Ui.VIOLET, new Runnable() {
            @Override
            public void run() {
                startImport();
            }
        });
        Sheets.Act colors = Sheets.act("Cores do app", R.drawable.ic_palette, Ui.PINK, new Runnable() {
            @Override
            public void run() {
                openTheme();
            }
        });
        Sheets.Act disc = Sheets.act(discreet ? "Modo discreto: ligado" : "Modo discreto: desligado",
                R.drawable.ic_eye_off, discreet ? Ui.PINK : Ui.INK2, new Runnable() {
                    @Override
                    public void run() {
                        toggleDiscreet();
                    }
                });
        Sheets.Act about = Sheets.act("Sobre o Noel Notes", R.drawable.ic_note, Ui.AMBER, new Runnable() {
            @Override
            public void run() {
                showAbout();
            }
        });
        Sheets.settings(this, discreet, export, imp, colors, disc, about);
    }

    private void toggleDiscreet() {
        discreet = !discreet;
        prefs.edit().putBoolean("discreet", discreet).apply();
        refreshAll();
        snack(discreet
                ? "Modo discreto ligado: todas as notas aparecem protegidas."
                : "Modo discreto desligado.", null, null);
    }

    private void showAbout() {
        JSONObject info = call("app.info", null);
        if (!info.optBoolean("ok", false)) {
            snack("Não foi possível ler as informações do app.", null, null);
            return;
        }
        int notes = info.optInt("notes", 0);
        int tasks = info.optInt("tasks", 0);
        int days = info.optInt("activity_days", 0);
        String ver = info.optString("version", "1.0.0");
        int schema = info.optInt("schema", 1);

        String msg = "Notas e tarefas em um só lugar, com calendário e mapa de atividades.\n\n"
                + notes + (notes == 1 ? " nota" : " notas") + " · "
                + tasks + (tasks == 1 ? " tarefa" : " tarefas") + " · "
                + days + (days == 1 ? " dia com atividade" : " dias com atividade")
                + "\n\nArmazenamento, busca, calendário, estatísticas e backup rodam no núcleo Rust. Os dados ficam apenas neste aparelho, em gravação atômica com backup automático.";
        String meta = "VERSÃO " + ver + " · FORMATO " + schema + " · NÚCLEO RUST libnoel_core.so";
        Sheets.info(this, "Noel Notes", msg, meta, "Fechar");
    }

    // ------------------------------------------------------------ backup (SAF)

    private void startExport() {
        JSONObject r = call("export.json", NativeCore.obj(
                "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            snack("Não foi possível gerar o backup: " + r.optString("error", "erro"), null, null);
            return;
        }
        pendingExportJson = r.optString("json", "");
        String name = r.optString("filename", "noel-notes-backup.json");
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(i, REQ_EXPORT);
        } catch (ActivityNotFoundException e) {
            pendingExportJson = null;
            snack("Nenhum gerenciador de arquivos disponível para salvar o backup.", null, null);
        }
    }

    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/json", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (ActivityNotFoundException e) {
            snack("Nenhum gerenciador de arquivos disponível para abrir o backup.", null, null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_EXPORT) {
            final String json = pendingExportJson;
            pendingExportJson = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                return; // cancelado pelo usuário
            }
            if (json == null) {
                snack("O backup expirou. Tente exportar novamente.", null, null);
                return;
            }
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String err = writeBackup(uri, json);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (err == null) {
                                snack("Backup exportado.", null, null);
                            } else {
                                snack("Falha ao exportar: " + err, null, null);
                            }
                        }
                    });
                }
            }, "noel-export").start();
            return;
        }

        if (requestCode == REQ_IMPORT) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                return; // cancelado pelo usuário
            }
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String[] err = new String[1];
                    final String text = readBackup(uri, err);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (text == null) {
                                snack("Não foi possível ler o arquivo: "
                                        + (err[0] == null ? "erro desconhecido" : err[0]), null, null);
                                return;
                            }
                            Sheets.confirm(MainActivity.this, "Importar backup?",
                                    "O conteúdo do arquivo substitui as notas, tarefas e o histórico de atividades atuais. Antes da troca, uma cópia do estado atual é guardada automaticamente.",
                                    "Importar", false, new Runnable() {
                                        @Override
                                        public void run() {
                                            doImport(text);
                                        }
                                    });
                        }
                    });
                }
            }, "noel-import-read").start();
        }
    }

    private String writeBackup(Uri uri, String json) {
        OutputStream os = null;
        try {
            os = getContentResolver().openOutputStream(uri, "wt");
            if (os == null) {
                return "não foi possível abrir o destino";
            }
            os.write(json.getBytes(StandardCharsets.UTF_8));
            os.flush();
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** Lê o arquivo escolhido com limite de 64 MiB bytes; devolve null e preenche err em falha. */
    private String readBackup(Uri uri, String[] err) {
        InputStream is = null;
        try {
            is = getContentResolver().openInputStream(uri);
            if (is == null) {
                err[0] = "arquivo indisponível";
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > MAX_BACKUP_BYTES) {
                    err[0] = "arquivo maior que 64 MB";
                    return null;
                }
                out.write(buf, 0, n);
            }
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            return text;
        } catch (Exception e) {
            err[0] = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return null;
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void doImport(String text) {
        JSONObject r = call("import.json", NativeCore.obj(
                "json", text, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            Sheets.info(this, "Importação não concluída", r.optString("error", "erro"), null, "Entendi");
            return;
        }
        refreshAll();
        int notes = r.optInt("notes", 0);
        int tasks = r.optInt("tasks", 0);
        snack("Backup importado: " + notes + (notes == 1 ? " nota, " : " notas, ")
                + tasks + (tasks == 1 ? " tarefa." : " tarefas."), null, null);
    }
}
