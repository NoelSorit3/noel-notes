package com.noel.notes.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Gaveta lateral escondida, aberta pela esquerda na aba Notas.
 *
 * Abre de três jeitos: arrastando a página 0 para a direita (overdrag do TabPager), arrastando a
 * alça de vidro na borda esquerda, ou tocando a alça. A gaveta é um overlay acima do FAB e abaixo
 * do editor/folhas; quando fechada só a alça (se habilitada) recebe toque.
 */
public final class SideDrawer extends FrameLayout {

    public interface Host {
        JSONObject call(String method, JSONObject args);

        void snack(String msg, String action, Runnable r);

        void refreshAll();

        /** Cria uma nota com o título/corpo/etiquetas e devolve o id (0 em falha, já avisando). */
        long saveNote(String title, String body, JSONArray tags);

        void openBoard(long id);

        /** Abre a tela de cores do app (Configurações > Cores do app). */
        void openTheme();

        int topInset();

        int bottomInset();

        int imeInset();
    }

    private static final float SCRIM_MAX = 0.62f;
    private static final float EDGE_COMMIT = 0.28f;

    private final Host host;
    private final View scrim;
    private final LinearLayout panel;
    private final GlassButton backBtn;
    private final GlassButton closeBtn;
    private final TextView headerTitle;
    private final TextView headerSub;
    private final FrameLayout panelHost;
    private final ScrollView homeScroll;
    private final Fx3D.Roll homeRoll;
    private final EdgeGrip grip;
    private final List<GlassCardView> homeCards = new ArrayList<>();

    private final TextView badgeStudy;
    private final TextView badgeHistory;
    private final TextView badgeBoards;

    private ExtrasPanel currentPanel;
    private int currentWhich = -1;
    private int homeAnim = 0;

    private boolean edgeEnabled = false;
    private boolean open = false;
    private boolean animating = false;
    private float pull = 0f;
    private int panelW = 0;
    private ValueAnimator anim;

    public SideDrawer(Context c, Host host) {
        super(c);
        this.host = host;
        setClipChildren(false);
        setClipToPadding(false);

        scrim = new View(c);
        scrim.setBackgroundColor(0xFF000000);
        scrim.setAlpha(0f);
        scrim.setVisibility(GONE);
        scrim.setClickable(true);
        Ui.bindClick(scrim, new Runnable() {
            @Override
            public void run() {
                closeDrawer();
            }
        });
        addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setVisibility(GONE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0A0E18);
        float r = Ui.dp(28f);
        // painel à esquerda: cantos retos na borda da tela, arredondados do lado de dentro
        bg.setCornerRadii(new float[]{0f, 0f, r, r, r, r, 0f, 0f});
        bg.setStroke(Math.max(1, Ui.dpi(1f)), 0x30FFFFFF);
        panel.setBackground(bg);
        panel.setElevation(Ui.dp(18f));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                Ui.dpi(360f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        addView(panel, plp);

        // cabeçalho: voltar (sub-painel) · título/subtítulo · fechar
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dpi(14), Ui.dpi(14), Ui.dpi(14), Ui.dpi(10));

        backBtn = new GlassButton(c, R.drawable.ic_chevron_left, Ui.INK, 38f);
        backBtn.setContentDescription("Voltar");
        backBtn.setVisibility(INVISIBLE);
        Ui.bindClick(backBtn, new Runnable() {
            @Override
            public void run() {
                goHome();
            }
        });
        header.addView(backBtn);

        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(10);
        tlp.rightMargin = Ui.dpi(8);
        headerTitle = ExtrasKit.title(c, "Extras", 20f);
        headerTitle.setSingleLine(true);
        headerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(headerTitle);
        headerSub = new TextView(c);
        headerSub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(11f));
        headerSub.setTextColor(Ui.INK3);
        headerSub.setTypeface(Ui.font(Ui.MONO));
        headerSub.setSingleLine(true);
        headerSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headerSub.setLetterSpacing(0.02f);
        LinearLayout.LayoutParams hslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hslp.topMargin = Ui.dpi(4);
        titles.addView(headerSub, hslp);
        header.addView(titles, tlp);

        closeBtn = new GlassButton(c, R.drawable.ic_close, Ui.INK, 38f);
        closeBtn.setContentDescription("Fechar gaveta");
        Ui.bindClick(closeBtn, new Runnable() {
            @Override
            public void run() {
                closeDrawer();
            }
        });
        header.addView(closeBtn);
        panel.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        panelHost = new FrameLayout(c);
        panel.addView(panelHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ------------------------------------------------------------ home
        homeScroll = new ScrollView(c);
        homeScroll.setFillViewport(true);
        homeScroll.setVerticalScrollBarEnabled(false);
        homeScroll.setClipToPadding(false);
        homeRoll = Fx3D.Roll.onScroll(homeScroll);

        LinearLayout homeCol = ExtrasKit.column(c);
        homeCol.setClipChildren(false);
        homeCol.setClipToPadding(false);
        homeCol.setPadding(Ui.dpi(16), Ui.dpi(4), Ui.dpi(16), Ui.dpi(24));

        TextView intro = ExtrasKit.subtitle(c,
                "Ferramentas e estudos que ficam fora das quatro abas. Tudo aqui também entra no histórico.");
        homeCol.addView(intro);

        badgeStudy = badge(c);
        badgeHistory = badge(c);
        badgeBoards = badge(c);

        homeCol.addView(homeItem(c, R.drawable.ic_dns, Ui.CYAN, "Resolvedor DNS",
                "A, AAAA, MX, TXT, CNAME, NS, PTR, SOA e SRV. Salva o resultado como nota.", null,
                new Runnable() {
                    @Override
                    public void run() {
                        openWhich(0);
                    }
                }), itemLp(14));

        homeCol.addView(homeItem(c, R.drawable.ic_ports, Ui.VIOLET, "Scanner de portas",
                "TCP connect em um host ou nos aparelhos da sua rede local.", null,
                new Runnable() {
                    @Override
                    public void run() {
                        openWhich(1);
                    }
                }), itemLp(10));

        homeCol.addView(homeItem(c, R.drawable.ic_study, Ui.PINK, "Estudos",
                "Flashcards com repetição espaçada (errei, difícil, bom, fácil).", badgeStudy,
                new Runnable() {
                    @Override
                    public void run() {
                        openWhich(2);
                    }
                }), itemLp(10));

        homeCol.addView(homeItem(c, R.drawable.ic_history, Ui.AMBER, "Histórico",
                "Notas, tarefas, estudos, consultas e quadros, agrupados por dia.", badgeHistory,
                new Runnable() {
                    @Override
                    public void run() {
                        openWhich(3);
                    }
                }), itemLp(10));

        homeCol.addView(homeItem(c, R.drawable.ic_canvas, Ui.CYAN, "Quadros",
                "Blocos de texto ligados entre si, com cor e zoom — estilo Obsidian.", badgeBoards,
                new Runnable() {
                    @Override
                    public void run() {
                        openWhich(4);
                    }
                }), itemLp(10));

        homeCol.addView(homeItem(c, R.drawable.ic_palette, Ui.PINK, "Cores do app",
                "Paletas prontas e quatro acentos ajustáveis para o app inteiro.", null,
                new Runnable() {
                    @Override
                    public void run() {
                        host.openTheme();
                    }
                }), itemLp(10));

        TextView tip = new TextView(c);
        tip.setText("Dica: arraste a tela para a direita na aba Notas, ou puxe a alça na borda esquerda.");
        tip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12f));
        tip.setTextColor(Ui.INK3);
        tip.setTypeface(Ui.font(Ui.REGULAR));
        tip.setLineSpacing(Ui.dp(2), 1f);
        tip.setPadding(Ui.dpi(6), Ui.dpi(14), Ui.dpi(6), 0);
        homeCol.addView(tip);

        homeScroll.addView(homeCol, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panelHost.addView(homeScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ------------------------------------------------------------ alça
        grip = new EdgeGrip(c, this);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                Ui.dpi(32f), Ui.dpi(96f), Gravity.START | Gravity.CENTER_VERTICAL);
        addView(grip, glp);
        grip.setVisibility(GONE);

        headerTitle.setText("Extras");
        headerSub.setText("ferramentas · estudos · cores");
    }

    // ------------------------------------------------------------------ construção da home

    private TextView badge(Context c) {
        TextView tv = new TextView(c);
        Ui.tf(tv, 11.5f, Ui.INK3, Ui.MONO);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return tv;
    }

    private static LinearLayout.LayoutParams itemLp(float topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(topDp);
        return lp;
    }

    private View homeItem(Context c, int iconRes, int tint, String title, String sub, TextView badge,
                          final Runnable run) {
        // cartão de vidro com tilt 3D (ponto 5): o brilho acompanha o dedo e volta com mola
        GlassCardView card = new GlassCardView(c);
        card.setRadiusDp(20f);
        card.setAccent(tint);
        card.setGlowStrength(0.15f);
        card.setTilt(true);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription(title);
        android.graphics.drawable.Drawable fg = Ui.selectable(c);
        if (fg != null) {
            card.setForeground(fg);
            card.setClipToOutline(true);
        }

        LinearLayout item = new LinearLayout(c);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(Ui.dpi(13), Ui.dpi(13), Ui.dpi(11), Ui.dpi(13));

        item.addView(ExtrasKit.iconBox(c, iconRes, tint, 46f));

        LinearLayout texts = ExtrasKit.column(c);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(12);
        tlp.rightMargin = Ui.dpi(8);
        TextView t = ExtrasKit.title(c, title, 15.8f);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t);
        TextView s = new TextView(c);
        s.setText(sub);
        s.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.4f));
        s.setTextColor(Ui.INK2);
        s.setTypeface(Ui.font(Ui.REGULAR));
        s.setLineSpacing(Ui.dp(2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(4);
        texts.addView(s, slp);
        if (badge != null) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dpi(6);
            texts.addView(badge, blp);
        }
        item.addView(texts, tlp);

        ImageView chev = new ImageView(c);
        chev.setImageDrawable(Ui.icon(c, R.drawable.ic_chevron_right, Ui.INK3));
        int cs = Ui.dpi(18f);
        chev.setLayoutParams(new LinearLayout.LayoutParams(cs, cs));
        item.addView(chev);

        card.addView(item, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.bindClick(card, run);
        homeCards.add(card);
        // slot neutro: a escada de rolagem mexe no slot; tilt e entrada continuam no cartão
        FrameLayout slot = Fx3D.wrapSlot(c, card);
        homeRoll.add(slot);
        return slot;
    }

    /** Reanima os cartões da home em cascata (a cada abertura da gaveta ou volta ao início). */
    private void animateHome() {
        homeAnim++;
        Integer key = Integer.valueOf(homeAnim);
        for (int i = 0; i < homeCards.size(); i++) {
            Fx3D.enter(homeCards.get(i), key, i);
        }
        homeRoll.request();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0) {
            return;
        }
        int target = Math.min(Math.round(w * 0.88f), Ui.dpi(430f));
        if (target == panelW) {
            return;
        }
        panelW = target;
        ViewGroup.LayoutParams raw = panel.getLayoutParams();
        if (raw != null) {
            raw.width = panelW;
            panel.setLayoutParams(raw);
        }
        if (!open && !animating) {
            panel.setTranslationX(-panelW);
        } else if (open && !animating) {
            panel.setTranslationX(0f);
        }
    }

    // ------------------------------------------------------------------ API para a Activity

    public void applyInsets(int top, int bottom, int ime) {
        ViewGroup.LayoutParams raw = panel.getLayoutParams();
        // o cabeçalho respeita a status bar
        View header = panel.getChildAt(0);
        if (header != null) {
            header.setPadding(Ui.dpi(14), top + Ui.dpi(10), Ui.dpi(14), Ui.dpi(8));
        }
        int padBottom = Math.max(bottom, ime);
        panelHost.setPadding(0, 0, 0, padBottom);
        // a alça não deve ficar sob a barra de navegação/teclado
        FrameLayout.LayoutParams glp = (FrameLayout.LayoutParams) grip.getLayoutParams();
        glp.bottomMargin = Math.max(bottom, ime) / 2;
        grip.setLayoutParams(glp);
        if (raw != null) {
            panel.setLayoutParams(raw);
        }
    }

    public boolean isOpen() {
        return open;
    }

    /** Habilita a alça e o overdrag (somente aba Notas). Desligar fecha a gaveta se estiver aberta. */
    public void setEdgeEnabled(boolean on) {
        if (edgeEnabled == on) {
            return;
        }
        edgeEnabled = on;
        if (!on) {
            if (open || animating || pull > 0f) {
                closeDrawer();
            } else {
                updateGrip();
            }
        } else {
            updateGrip();
        }
    }

    public void openDrawer() {
        if (open && !animating) {
            return;
        }
        if (panelW <= 0) {
            panelW = Math.min(Math.round(getWidth() * 0.88f), Ui.dpi(430f));
        }
        open = true;
        animating = true;
        cancelAnim();
        pull = Math.max(pull, 0.0001f);
        showOverlay();
        refreshHome();
        animateHome();
        updateGrip();
        final float fromX = panel.getTranslationX();
        final float fromScrim = scrim.getAlpha();
        final float toScrim = SCRIM_MAX;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(250);
        anim.setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                panel.setTranslationX(fromX * (1f - t));
                scrim.setAlpha(fromScrim + (toScrim - fromScrim) * t);
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator a) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator a) {
                animating = false;
                if (!cancelled && open) {
                    pull = 1f;
                    panel.setTranslationX(0f);
                    scrim.setAlpha(SCRIM_MAX);
                }
                updateGrip();
            }
        });
        anim.start();
    }

    public void closeDrawer() {
        if (!open && !animating && panel.getVisibility() != VISIBLE) {
            updateGrip();
            return;
        }
        leavePanel();
        open = false;
        cancelAnim();
        if (panelW <= 0) {
            hideOverlayNow();
            return;
        }
        animating = true;
        updateGrip();
        final float fromX = panel.getTranslationX();
        final float fromScrim = scrim.getAlpha();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(210);
        anim.setInterpolator(new PathInterpolator(0.3f, 0f, 0.2f, 1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                panel.setTranslationX(fromX + (-panelW - fromX) * t);
                scrim.setAlpha(fromScrim * (1f - t));
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator a) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator a) {
                animating = false;
                if (!cancelled && !open) {
                    hideOverlayNow();
                }
                updateGrip();
            }
        });
        anim.start();
    }

    /** Fecha sem animação (antes de abrir editor/quadro por cima). */
    public void closeInstant() {
        leavePanel();
        open = false;
        cancelAnim();
        animating = false;
        hideOverlayNow();
        updateGrip();
    }

    /** Back físico: consome se a gaveta está aberta. */
    public boolean handleBack() {
        if (!open && !animating && pull <= 0f) {
            return false;
        }
        if (currentPanel != null && currentPanel.onBack()) {
            return true;
        }
        closeDrawer();
        return true;
    }

    /** Overdrag da página 0 vindo do TabPager. */
    public void onEdgePull(float p) {
        if (open || animating) {
            return;
        }
        if (panelW <= 0) {
            return;
        }
        pull = Math.max(0f, Math.min(1f, p));
        if (pull <= 0.001f) {
            scrim.setVisibility(GONE);
            panel.setVisibility(GONE);
            scrim.setAlpha(0f);
            panel.setTranslationX(-panelW);
            updateGrip();
            return;
        }
        if (panel.getVisibility() != VISIBLE) {
            showOverlay();
        }
        grip.setVisibility(GONE);
        scrim.setAlpha(SCRIM_MAX * pull);
        panel.setTranslationX(-panelW * (1f - pull));
    }

    public void onEdgeRelease(boolean openWanted) {
        if (openWanted) {
            openDrawer();
        } else {
            closeDrawer();
        }
    }

    private void showOverlay() {
        scrim.setVisibility(VISIBLE);
        panel.setVisibility(VISIBLE);
    }

    private void hideOverlayNow() {
        scrim.setVisibility(GONE);
        panel.setVisibility(GONE);
        scrim.setAlpha(0f);
        pull = 0f;
        if (panelW > 0) {
            panel.setTranslationX(-panelW);
        }
    }

    private void cancelAnim() {
        if (anim != null) {
            ValueAnimator a = anim;
            anim = null;
            a.cancel();
        }
    }

    private void updateGrip() {
        boolean show = edgeEnabled && !open && !animating && panel.getVisibility() != VISIBLE;
        grip.setVisibility(show ? VISIBLE : GONE);
    }

    // ------------------------------------------------------------------ painéis

    private void leavePanel() {
        if (currentPanel != null) {
            ExtrasPanel p = currentPanel;
            currentPanel = null;
            currentWhich = -1;
            p.onHide();
        }
        resetHeaderHome();
        showHome();
    }

    private void resetHeaderHome() {
        headerTitle.setText("Extras");
        headerSub.setText("ferramentas · estudos · cores");
        backBtn.setVisibility(INVISIBLE);
    }

    private void showHome() {
        panelHost.removeAllViews();
        if (homeScroll.getParent() != null) {
            ((ViewGroup) homeScroll.getParent()).removeView(homeScroll);
        }
        panelHost.addView(homeScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        homeRoll.request();
    }

    private void goHome() {
        if (currentPanel == null) {
            return;
        }
        ExtrasPanel p = currentPanel;
        currentPanel = null;
        currentWhich = -1;
        p.onHide();
        resetHeaderHome();
        showHome();
        refreshHome();
        animateHome();
    }

    private void openWhich(int which) {
        if (currentPanel != null && currentWhich == which) {
            return;
        }
        if (currentPanel != null) {
            ExtrasPanel old = currentPanel;
            currentPanel = null;
            old.onHide();
        }
        ExtrasPanel p;
        String title;
        String sub;
        switch (which) {
            case 0:
                title = "Resolvedor DNS";
                sub = "consulta direta · UDP/TCP 53";
                p = new DnsPanel(getContext(), host);
                break;
            case 1:
                title = "Scanner de portas";
                sub = "TCP connect · host ou rede";
                p = new ScannerPanel(getContext(), host);
                break;
            case 2:
                title = "Estudos";
                sub = "flashcards · repetição espaçada";
                p = new StudyPanel(getContext(), host);
                break;
            case 3:
                title = "Histórico";
                sub = "o que passou por aqui, por dia";
                p = new HistoryPanel(getContext(), host);
                break;
            case 4:
                title = "Quadros";
                sub = "blocos ligados · Obsidian";
                p = new BoardListPanel(getContext(), host);
                break;
            default:
                return;
        }
        currentPanel = p;
        currentWhich = which;
        headerTitle.setText(title);
        headerSub.setText(sub);
        backBtn.setVisibility(VISIBLE);
        panelHost.removeAllViews();
        View v = p.view();
        ViewGroup parent = (ViewGroup) v.getParent();
        if (parent != null) {
            parent.removeView(v);
        }
        panelHost.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        p.onShow();
    }

    /** Badges da home: vencidos para hoje, total do histórico e total de quadros. */
    private void refreshHome() {
        try {
            int today = Ui.today();
            JSONObject st = host.call("study.list", NativeCore.obj("today", today));
            if (st.optBoolean("ok", false)) {
                JSONObject sum = st.optJSONObject("summary");
                int due = sum == null ? 0 : sum.optInt("due", 0);
                badgeStudy.setText(due > 0 ? due + " para revisar hoje" : "em dia · nada vencido");
                badgeStudy.setTextColor(due > 0 ? Ui.PINK : Ui.INK3);
            } else {
                badgeStudy.setText("");
            }
            JSONObject h = host.call("history.list", NativeCore.obj("today", today, "limit", 1));
            if (h.optBoolean("ok", false)) {
                JSONObject counts = h.optJSONObject("counts");
                int all = counts == null ? 0 : counts.optInt("all", 0);
                badgeHistory.setText(all == 0 ? "nenhum evento ainda"
                        : all + (all == 1 ? " evento registrado" : " eventos registrados"));
                badgeHistory.setTextColor(all > 0 ? Ui.AMBER : Ui.INK3);
            } else {
                badgeHistory.setText("");
            }
            JSONObject cv = host.call("canvas.list", NativeCore.obj());
            if (cv.optBoolean("ok", false)) {
                JSONArray boards = cv.optJSONArray("boards");
                int n = boards == null ? 0 : boards.length();
                badgeBoards.setText(n == 0 ? "nenhum quadro ainda"
                        : n + (n == 1 ? " quadro salvo" : " quadros salvos"));
                badgeBoards.setTextColor(n > 0 ? Ui.CYAN : Ui.INK3);
            } else {
                badgeBoards.setText("");
            }
        } catch (Throwable ignored) {
            // a home continua utilizável sem os badges
        }
    }

    // ------------------------------------------------------------------ alça

    /** Alça de vidro na borda esquerda: toque abre; arrastar para a direita puxa a gaveta. */
    private static final class EdgeGrip extends View {

        private final SideDrawer drawer;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint chev = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pill = new RectF();
        private final Path arrow = new Path();
        private final int slop;
        private final float minFling;

        private float downX;
        private boolean dragging;
        private float pull;
        private VelocityTracker vt;

        EdgeGrip(Context c, SideDrawer drawer) {
            super(c);
            this.drawer = drawer;
            fill.setColor(0xEE111726);
            stroke.setColor(0x45FFFFFF);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, Ui.dp(1f)));
            chev.setColor(Ui.INK);
            chev.setStyle(Paint.Style.STROKE);
            chev.setStrokeWidth(Ui.dp(2.1f));
            chev.setStrokeCap(Paint.Cap.ROUND);
            chev.setStrokeJoin(Paint.Join.ROUND);
            ViewConfiguration vc = ViewConfiguration.get(c);
            slop = vc.getScaledTouchSlop();
            minFling = Math.round(360f * c.getResources().getDisplayMetrics().density);
            setClickable(true);
            setContentDescription("Abrir extras");
            // a alça vive na borda esquerda, onde o sistema escuta o gesto de voltar: isola a área
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                setSystemGestureExclusionRects(java.util.Collections.singletonList(
                        new android.graphics.Rect(0, 0, Ui.dpi(32f), Ui.dpi(96f))));
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float h = getHeight();
            float pw = Ui.dp(18f);
            float ph = Ui.dp(66f);
            float left = Ui.dp(1f);
            float right = left + pw;
            float top = (h - ph) / 2f;
            pill.set(left, top, right, top + ph);
            canvas.drawRoundRect(pill, pw / 2f, pw / 2f, fill);
            canvas.drawRoundRect(pill, pw / 2f, pw / 2f, stroke);
            float cx = left + pw * 0.52f;
            float cy = top + ph / 2f;
            float a = Ui.dp(5f);
            arrow.reset();
            arrow.moveTo(cx - a * 0.55f, cy - a);
            arrow.lineTo(cx + a * 0.55f, cy);
            arrow.lineTo(cx - a * 0.55f, cy + a);
            canvas.drawPath(arrow, chev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    dragging = false;
                    pull = 0f;
                    if (vt != null) {
                        vt.recycle();
                    }
                    vt = VelocityTracker.obtain();
                    vt.addMovement(e);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (vt != null) {
                        vt.addMovement(e);
                    }
                    float dx = e.getX() - downX;
                    if (!dragging && dx > slop) {
                        dragging = true;
                    }
                    if (dragging) {
                        int pw = drawer.panelW > 0 ? drawer.panelW : Math.max(1, getWidth());
                        pull = Math.max(0f, Math.min(1f, dx / pw));
                        drawer.onEdgePull(pull);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    float vx = 0f;
                    if (vt != null) {
                        vt.addMovement(e);
                        vt.computeCurrentVelocity(1000);
                        vx = vt.getXVelocity();
                        vt.recycle();
                        vt = null;
                    }
                    boolean was = dragging;
                    dragging = false;
                    if (!was) {
                        pull = 0f;
                        drawer.openDrawer();
                    } else {
                        boolean openWanted = pull >= EDGE_COMMIT || vx >= minFling;
                        pull = 0f;
                        drawer.onEdgeRelease(openWanted);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (vt != null) {
                        vt.recycle();
                        vt = null;
                    }
                    if (dragging) {
                        dragging = false;
                        pull = 0f;
                        drawer.onEdgeRelease(false);
                    }
                    return true;
                }
                default:
                    return true;
            }
        }
    }
}
