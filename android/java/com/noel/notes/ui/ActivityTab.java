package com.noel.notes.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.MainActivity;
import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Aba Atividade: sequência, totais, mapa de contribuições (verde só aqui) e detalhamento. */
public class ActivityTab extends ScrollView implements HeatmapView.Listener {

    private final MainActivity act;
    private final TextView subtitle;
    private final TextView streakValue;
    private final TextView streakWord;
    private final TextView streakBest;
    private final TextView todayValue;
    private final TextView totalValue;
    private final TextView totalSub;
    private final TextView activeValue;
    private final TextView activeSub;
    private final TextView bestValue;
    private final TextView bestSub;
    private final TextView last7Value;
    private final TextView last7Sub;
    private final HeatmapView heatmap;
    private final HorizontalScrollView heatScroll;
    private final TextView infoMain;
    private final TextView infoSub;
    private final TextView[] breakdownValues = new TextView[4];
    private final GlassCardView hero;
    private final GlassCardView heatCard;
    private final GlassCardView breakCard;
    private final GlassCardView[] miniCards = new GlassCardView[4];
    private final Fx3D.Roll roll;
    private int enterSeq = 0;

    private int selectedDay = Ui.today();
    private boolean heatScrolled = false;

    public ActivityTab(MainActivity act) {
        super(act);
        this.act = act;
        Context c = act;
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(View.OVER_SCROLL_NEVER);
        setFillViewport(true);

        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setPadding(Ui.dpi(18), Ui.dpi(14), Ui.dpi(18), Ui.dpi(112));
        addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        roll = Fx3D.Roll.onScroll(this);

        // ---------------------------------------------------------- título
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView h = new TextView(c);
        h.setText("Atividade");
        Ui.tf(h, 31f, Ui.INK, Ui.BOLD);
        titles.addView(h);
        subtitle = new TextView(c);
        subtitle.setText("NOTAS E TAREFAS · ÚLTIMAS 53 SEMANAS");
        Ui.tf(subtitle, 10.5f, Ui.INK3, Ui.MONO);
        subtitle.setLetterSpacing(0.09f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(4);
        titles.addView(subtitle, slp);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        GlassButton settingsBtn = new GlassButton(c, R.drawable.ic_sliders, Ui.INK2, 42f);
        settingsBtn.setContentDescription("Ajustes");
        Ui.bindClick(settingsBtn, new Runnable() {
            @Override
            public void run() {
                act.showSettings();
            }
        });
        top.addView(settingsBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- destaque: sequência + hoje
        hero = new GlassCardView(c);
        hero.setRadiusDp(24f);
        hero.setAccent(Ui.VIOLET);
        hero.setGlowStrength(0.17f);
        hero.setTilt(true);
        hero.setPadding(Ui.dpi(18), Ui.dpi(17), Ui.dpi(18), Ui.dpi(17));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dpi(16);
        View heroSlot = Fx3D.wrapSlot(c, hero);
        content.addView(heroSlot, hlp);
        roll.add(heroSlot);

        LinearLayout heroRow = new LinearLayout(c);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout heroL = new LinearLayout(c);
        heroL.setOrientation(LinearLayout.VERTICAL);
        heroL.addView(label(c, "SEQUÊNCIA ATUAL"));
        LinearLayout streakRow = new LinearLayout(c);
        streakRow.setOrientation(LinearLayout.HORIZONTAL);
        streakRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView flame = new ImageView(c);
        flame.setImageDrawable(Ui.icon(c, R.drawable.ic_flame, Ui.PINK));
        streakRow.addView(flame, new LinearLayout.LayoutParams(Ui.dpi(22), Ui.dpi(22)));
        streakValue = new TextView(c);
        Ui.tf(streakValue, 38f, Ui.INK, Ui.BOLD);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svlp.leftMargin = Ui.dpi(8);
        streakRow.addView(streakValue, svlp);
        streakWord = new TextView(c);
        Ui.tf(streakWord, 15f, Ui.INK2, Ui.MEDIUM);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swlp.leftMargin = Ui.dpi(6);
        streakRow.addView(streakWord, swlp);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srp.topMargin = Ui.dpi(4);
        heroL.addView(streakRow, srp);
        streakBest = new TextView(c);
        Ui.tf(streakBest, 10f, Ui.INK3, Ui.MONO);
        streakBest.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = Ui.dpi(6);
        heroL.addView(streakBest, sblp);
        heroRow.addView(heroL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout heroR = new LinearLayout(c);
        heroR.setOrientation(LinearLayout.VERTICAL);
        heroR.setGravity(Gravity.END);
        TextView todayLabel = label(c, "HOJE");
        heroR.addView(todayLabel);
        todayValue = new TextView(c);
        Ui.tf(todayValue, 30f, Ui.CYAN, Ui.BOLD);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvlp.topMargin = Ui.dpi(4);
        heroR.addView(todayValue, tvlp);
        TextView todayWord = new TextView(c);
        todayWord.setText("CONTRIBUIÇÕES");
        Ui.tf(todayWord, 9f, Ui.INK3, Ui.MONO);
        todayWord.setLetterSpacing(0.1f);
        heroR.addView(todayWord);
        heroRow.addView(heroR, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hero.addView(heroRow, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- grade de números
        totalValue = value(c);
        totalSub = sub(c);
        activeValue = value(c);
        activeSub = sub(c);
        bestValue = value(c);
        bestSub = sub(c);
        last7Value = value(c);
        last7Sub = sub(c);

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.dpi(12);
        content.addView(grid, glp);

        LinearLayout rowA = new LinearLayout(c);
        rowA.setOrientation(LinearLayout.HORIZONTAL);
        rowA.setClipChildren(false);
        miniCards[0] = miniCard(c, "TOTAL DE CONTRIBUIÇÕES", totalValue, totalSub, Ui.CYAN);
        View slotA0 = Fx3D.wrapSlot(c, miniCards[0],
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rowA.addView(slotA0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        roll.add(slotA0);
        LinearLayout.LayoutParams am = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        am.leftMargin = Ui.dpi(10);
        miniCards[1] = miniCard(c, "DIAS ATIVOS", activeValue, activeSub, Ui.VIOLET);
        View slotA1 = Fx3D.wrapSlot(c, miniCards[1],
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rowA.addView(slotA1, am);
        roll.add(slotA1);
        grid.addView(rowA, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout rowB = new LinearLayout(c);
        rowB.setOrientation(LinearLayout.HORIZONTAL);
        rowB.setClipChildren(false);
        LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbp.topMargin = Ui.dpi(10);
        miniCards[2] = miniCard(c, "MELHOR DIA", bestValue, bestSub, Ui.PINK);
        View slotB0 = Fx3D.wrapSlot(c, miniCards[2],
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rowB.addView(slotB0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        roll.add(slotB0);
        LinearLayout.LayoutParams bm = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        bm.leftMargin = Ui.dpi(10);
        miniCards[3] = miniCard(c, "ÚLTIMOS 7 DIAS", last7Value, last7Sub, Ui.AMBER);
        View slotB1 = Fx3D.wrapSlot(c, miniCards[3],
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rowB.addView(slotB1, bm);
        roll.add(slotB1);
        grid.addView(rowB, rbp);

        // ---------------------------------------------------------- mapa de contribuições
        heatCard = new GlassCardView(c);
        heatCard.setRadiusDp(22f);
        heatCard.setAccent(Ui.CYAN);
        heatCard.setGlowStrength(0.12f);
        heatCard.setTilt(true);
        heatCard.setPadding(Ui.dpi(16), Ui.dpi(16), Ui.dpi(16), Ui.dpi(14));
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hclp.topMargin = Ui.dpi(14);
        View heatSlot = Fx3D.wrapSlot(c, heatCard);
        content.addView(heatSlot, hclp);
        roll.add(heatSlot);

        LinearLayout heatCol = new LinearLayout(c);
        heatCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout heatTitleRow = new LinearLayout(c);
        heatTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        heatTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView heatTitle = new TextView(c);
        heatTitle.setText("Mapa de contribuições");
        Ui.tf(heatTitle, 16.5f, Ui.INK, Ui.MEDIUM);
        heatTitleRow.addView(heatTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView heatMeta = new TextView(c);
        heatMeta.setText("53 SEMANAS");
        Ui.tf(heatMeta, 9f, Ui.INK3, Ui.MONO);
        heatMeta.setLetterSpacing(0.12f);
        heatTitleRow.addView(heatMeta);
        heatCol.addView(heatTitleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView heatDesc = new TextView(c);
        heatDesc.setText("Cada quadrado é um dia. Quanto mais forte o verde, mais notas e tarefas naquele dia.");
        Ui.tf(heatDesc, 12.5f, Ui.INK3, Ui.REGULAR);
        heatDesc.setLineSpacing(Ui.dp(2), 1f);
        LinearLayout.LayoutParams hdlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdlp.topMargin = Ui.dpi(4);
        heatCol.addView(heatDesc, hdlp);

        heatScroll = new HorizontalScrollView(c);
        heatScroll.setHorizontalScrollBarEnabled(false);
        heatScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams hslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hslp.topMargin = Ui.dpi(10);
        heatCol.addView(heatScroll, hslp);

        heatmap = new HeatmapView(c);
        heatmap.setListener(this);
        heatScroll.addView(heatmap, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // legenda
        LinearLayout legend = new LinearLayout(c);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        legend.setGravity(Gravity.CENTER_VERTICAL);
        TextView less = new TextView(c);
        less.setText("MENOS");
        Ui.tf(less, 9f, Ui.INK3, Ui.MONO);
        less.setLetterSpacing(0.1f);
        legend.addView(less);
        int[] idx = {0, 1, 3, 4, 5};
        for (int i = 0; i < idx.length; i++) {
            View sq = new View(c);
            sq.setBackground(Ui.roundRect(3f, HeatmapView.LEVEL_COLORS[idx[i]], 0, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dpi(11), Ui.dpi(11));
            lp.leftMargin = Ui.dpi(4);
            legend.addView(sq, lp);
        }
        TextView more = new TextView(c);
        more.setText("MAIS");
        Ui.tf(more, 9f, Ui.INK3, Ui.MONO);
        more.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dpi(6);
        legend.addView(more, mlp);
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lglp.topMargin = Ui.dpi(10);
        heatCol.addView(legend, lglp);

        // detalhe do dia selecionado
        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(Ui.roundRect(14f, 0x0FFFFFFF, 0x1FFFFFFF, 1f));
        info.setPadding(Ui.dpi(12), Ui.dpi(10), Ui.dpi(12), Ui.dpi(10));
        infoMain = new TextView(c);
        Ui.tf(infoMain, 14f, Ui.INK, Ui.MEDIUM);
        info.addView(infoMain);
        infoSub = new TextView(c);
        Ui.tf(infoSub, 10.5f, Ui.INK2, Ui.MONO);
        infoSub.setLetterSpacing(0.03f);
        infoSub.setLineSpacing(Ui.dp(3), 1f);
        LinearLayout.LayoutParams islp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        islp.topMargin = Ui.dpi(4);
        info.addView(infoSub, islp);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dpi(12);
        heatCol.addView(info, ilp);

        heatCard.addView(heatCol, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- detalhamento
        breakCard = new GlassCardView(c);
        breakCard.setRadiusDp(22f);
        breakCard.setAccent(Ui.VIOLET);
        breakCard.setGlowStrength(0.11f);
        breakCard.setTilt(true);
        breakCard.setPadding(Ui.dpi(16), Ui.dpi(14), Ui.dpi(16), Ui.dpi(12));
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bclp.topMargin = Ui.dpi(14);
        View breakSlot = Fx3D.wrapSlot(c, breakCard);
        content.addView(breakSlot, bclp);
        roll.add(breakSlot);

        LinearLayout breakCol = new LinearLayout(c);
        breakCol.setOrientation(LinearLayout.VERTICAL);
        breakCol.addView(label(c, "O QUE CONTOU"));
        String[] labels = {"Notas criadas", "Notas editadas", "Tarefas criadas", "Tarefas concluídas"};
        int[] colors = {Ui.CYAN, Ui.VIOLET, Ui.PINK, Ui.AMBER};
        for (int i = 0; i < 4; i++) {
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            View dot = new View(c);
            dot.setBackground(Ui.roundRect(100f, colors[i], 0, 0));
            r.addView(dot, new LinearLayout.LayoutParams(Ui.dpi(8), Ui.dpi(8)));
            TextView l = new TextView(c);
            l.setText(labels[i]);
            Ui.tf(l, 14.5f, Ui.INK2, Ui.REGULAR);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            llp.leftMargin = Ui.dpi(10);
            r.addView(l, llp);
            TextView v = new TextView(c);
            Ui.tf(v, 15f, Ui.INK, Ui.BOLD);
            r.addView(v);
            breakdownValues[i] = v;
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = i == 0 ? Ui.dpi(12) : Ui.dpi(11);
            breakCol.addView(r, rlp);
        }
        breakCard.addView(breakCol, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = new TextView(c);
        foot.setText("Uma nota criada, a primeira edição de uma nota no dia, uma tarefa criada ou uma tarefa concluída valem 1 contribuição cada. Excluir notas ou tarefas não apaga o histórico.");
        Ui.tf(foot, 12f, Ui.INK3, Ui.REGULAR);
        foot.setLineSpacing(Ui.dp(3), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dpi(14);
        flp.leftMargin = Ui.dpi(4);
        flp.rightMargin = Ui.dpi(4);
        content.addView(foot, flp);
    }

    private static TextView label(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 9.5f, Ui.INK3, Ui.MONO);
        tv.setLetterSpacing(0.12f);
        return tv;
    }

    private static TextView value(Context c) {
        TextView tv = new TextView(c);
        Ui.tf(tv, 23f, Ui.INK, Ui.BOLD);
        return tv;
    }

    private static TextView sub(Context c) {
        TextView tv = new TextView(c);
        Ui.tf(tv, 12f, Ui.INK2, Ui.REGULAR);
        tv.setMaxLines(2);
        tv.setMinLines(2);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return tv;
    }

    private static GlassCardView miniCard(Context c, String title, TextView valueTv, TextView subTv, int accent) {
        GlassCardView card = new GlassCardView(c);
        card.setRadiusDp(18f);
        card.setAccent(accent);
        card.setGlowStrength(0.13f);
        card.setTilt(true);
        card.setPadding(Ui.dpi(14), Ui.dpi(13), Ui.dpi(14), Ui.dpi(13));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(label(c, title));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dpi(6);
        col.addView(valueTv, vlp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(3);
        col.addView(subTv, slp);
        card.addView(col, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    public void onShown() {
        refresh();
        int key = ++enterSeq;
        Fx3D.enter(hero, "act-hero-" + key, 0);
        for (int i = 0; i < miniCards.length; i++) {
            if (miniCards[i] != null) {
                Fx3D.enter(miniCards[i], "act-mini-" + i + "-" + key, i + 1);
            }
        }
        Fx3D.enter(heatCard, "act-heat-" + key, 5);
        Fx3D.enter(breakCard, "act-break-" + key, 6);
    }

    public void refresh() {
        JSONObject r = act.call("activity.heatmap", NativeCore.obj("today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            subtitle.setText(("ERRO · " + r.optString("error", "falha ao calcular")).toUpperCase(new Locale("pt", "BR")));
            return;
        }
        JSONArray weeks = r.optJSONArray("weeks");
        JSONObject s = r.optJSONObject("summary");
        if (s == null) {
            s = new JSONObject();
        }
        int t = Ui.today();
        if (selectedDay > t || selectedDay < t - 53 * 7) {
            selectedDay = t;
        }

        int streak = s.optInt("streak", 0);
        streakValue.setText(String.valueOf(streak));
        streakWord.setText(streak == 1 ? "dia" : "dias");
        streakBest.setText(("MELHOR SEQUÊNCIA · " + s.optInt("best_streak", 0) + " DIAS").toUpperCase(new Locale("pt", "BR")));

        JSONObject todayObj = s.optJSONObject("today");
        todayValue.setText(String.valueOf(todayObj == null ? 0 : todayObj.optInt("total", 0)));

        int nc = s.optInt("notes_created", 0);
        int ne = s.optInt("notes_edited", 0);
        int tc = s.optInt("tasks_created", 0);
        int tk = s.optInt("tasks_completed", 0);

        totalValue.setText(String.valueOf(s.optLong("total", 0L)));
        totalSub.setText("notas " + (nc + ne) + " · tarefas " + (tc + tk));
        activeValue.setText(String.valueOf(s.optLong("active_days", 0L)));
        activeSub.setText("com pelo menos 1 contribuição");

        JSONObject best = s.optJSONObject("best_day");
        if (best != null) {
            bestValue.setText(String.valueOf(best.optInt("count", 0)));
            bestSub.setText("em " + Ui.formatDayMedium(best.optInt("day", t)));
        } else {
            bestValue.setText("—");
            bestSub.setText("sem registros ainda");
        }

        last7Value.setText(String.valueOf(s.optLong("last7", 0L)));
        last7Sub.setText("esta semana: " + s.optLong("week_total", 0L));

        breakdownValues[0].setText(String.valueOf(nc));
        breakdownValues[1].setText(String.valueOf(ne));
        breakdownValues[2].setText(String.valueOf(tc));
        breakdownValues[3].setText(String.valueOf(tk));

        heatmap.setData(weeks, t, selectedDay);
        JSONObject cell = findCell(weeks, selectedDay);
        if (cell != null) {
            showCell(cell);
        } else {
            infoMain.setText(Ui.formatDayMedium(selectedDay));
            infoSub.setText("Sem atividade neste dia.");
        }

        if (!heatScrolled) {
            heatScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (heatScrolled) {
                        return;
                    }
                    if (heatmap.getWidth() <= 0) {
                        heatScroll.postDelayed(this, 60);
                        return;
                    }
                    heatScrolled = true;
                    heatScroll.scrollTo(heatmap.getWidth(), 0);
                }
            });
        }
        roll.request();
    }

    private static JSONObject findCell(JSONArray weeks, int day) {
        if (weeks == null) {
            return null;
        }
        for (int w = 0; w < weeks.length(); w++) {
            JSONObject week = weeks.optJSONObject(w);
            if (week == null) {
                continue;
            }
            JSONArray days = week.optJSONArray("days");
            if (days == null) {
                continue;
            }
            for (int r = 0; r < days.length(); r++) {
                JSONObject d = days.optJSONObject(r);
                if (d != null && d.optInt("day", Integer.MIN_VALUE) == day) {
                    return d;
                }
            }
        }
        return null;
    }

    @Override
    public void onSelect(int day, JSONObject cell) {
        if (cell == null) {
            return;
        }
        if (cell.optBoolean("future", false)) {
            selectedDay = day;
            heatmap.setSelectedDay(day);
            infoMain.setText("Ainda por vir");
            infoSub.setText(Ui.formatFullDate(day) + " · sem contribuições");
            return;
        }
        selectedDay = day;
        heatmap.setSelectedDay(day);
        showCell(cell);
    }

    private void showCell(JSONObject cell) {
        int day = cell.optInt("day", selectedDay);
        int count = cell.optInt("count", 0);
        String when = day == Ui.today() ? "Hoje" : Ui.formatDayMedium(day);
        infoMain.setText(when + " · " + count + (count == 1 ? " contribuição" : " contribuições"));

        int nc = cell.optInt("nc", 0);
        int ne = cell.optInt("ne", 0);
        int tc = cell.optInt("tc", 0);
        int tk = cell.optInt("tk", 0);
        List<String> parts = new ArrayList<>();
        if (nc > 0) {
            parts.add(nc + (nc == 1 ? " nota criada" : " notas criadas"));
        }
        if (ne > 0) {
            parts.add(ne + (ne == 1 ? " edição" : " edições"));
        }
        if (tc > 0) {
            parts.add(tc + (tc == 1 ? " tarefa criada" : " tarefas criadas"));
        }
        if (tk > 0) {
            parts.add(tk + (tk == 1 ? " concluída" : " concluídas"));
        }
        if (parts.isEmpty()) {
            infoSub.setText("Sem atividade neste dia.");
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    sb.append(" · ");
                }
                sb.append(parts.get(i));
            }
            infoSub.setText(sb.toString());
        }
    }
}
