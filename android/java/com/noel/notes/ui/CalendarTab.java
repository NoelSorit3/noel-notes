package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.MainActivity;
import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.Locale;

/** Aba Calendário: grade mensal com intensidade de atividade e detalhe do dia selecionado. */
public class CalendarTab extends LinearLayout implements MonthGridView.Listener {

    private final MainActivity act;
    private final GlassCardView monthCard;
    private final GlassCardView dayCard;
    private final FrameLayout monthSlot;
    private final FrameLayout daySlot;
    private final Fx3D.Roll roll;
    private final TextView subtitle;
    private final TextView monthLabel;
    private final TextView monthSummary;
    private final MonthGridView grid;
    private final TextView dayTitle;
    private final TextView daySub;
    private final TextView notesHeader;
    private final LinearLayout notesBox;
    private final TextView dueHeader;
    private final LinearLayout dueBox;
    private final TextView doneHeader;
    private final LinearLayout doneBox;
    private final TextView emptyHint;

    private int year;
    private int month;
    private int selectedDay;
    private int enterSeq = 0;
    private JSONArray cells = new JSONArray();

    public CalendarTab(MainActivity act) {
        super(act);
        this.act = act;
        Context c = act;
        setOrientation(VERTICAL);
        setBackgroundColor(0x00000000);

        int t = Ui.today();
        LocalDate now = LocalDate.ofEpochDay(t);
        year = now.getYear();
        month = now.getMonthValue();
        selectedDay = t;

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFillViewport(true);

        LinearLayout content = new LinearLayout(c);
        content.setOrientation(VERTICAL);
        content.setClipChildren(false);
        content.setPadding(Ui.dpi(18), Ui.dpi(14), Ui.dpi(18), Ui.dpi(112));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        roll = Fx3D.Roll.onScroll(scroll);

        // ---------------------------------------------------------- título
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(VERTICAL);
        TextView h = new TextView(c);
        h.setText("Calendário");
        Ui.tf(h, 31f, Ui.INK, Ui.BOLD);
        titles.addView(h);
        subtitle = new TextView(c);
        subtitle.setText("NOTAS, TAREFAS E PRAZOS POR DIA");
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

        // ---------------------------------------------------------- cartão do mês
        monthCard = new GlassCardView(c);
        monthCard.setRadiusDp(24f);
        monthCard.setAccent(Ui.CYAN);
        monthCard.setGlowStrength(0.13f);
        monthCard.setTilt(true);
        monthCard.setPadding(Ui.dpi(10), Ui.dpi(10), Ui.dpi(10), Ui.dpi(12));
        LinearLayout.LayoutParams mclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mclp.topMargin = Ui.dpi(16);
        monthSlot = Fx3D.wrapSlot(c, monthCard);
        content.addView(monthSlot, mclp);
        roll.add(monthSlot);

        LinearLayout monthCol = new LinearLayout(c);
        monthCol.setOrientation(VERTICAL);

        LinearLayout nav = new LinearLayout(c);
        nav.setOrientation(HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(Ui.dpi(2), 0, Ui.dpi(2), 0);

        GlassButton prev = new GlassButton(c, R.drawable.ic_chevron_left, Ui.INK, 38f);
        prev.setContentDescription("Mês anterior");
        Ui.bindClick(prev, new Runnable() {
            @Override
            public void run() {
                stepMonth(-1);
            }
        });
        nav.addView(prev, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        monthLabel = new TextView(c);
        Ui.tf(monthLabel, 17f, Ui.INK, Ui.MEDIUM);
        monthLabel.setGravity(Gravity.CENTER);
        nav.addView(monthLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView todayChip = Ui.chip(c, "Hoje", false, Ui.CYAN);
        todayChip.setContentDescription("Ir para hoje");
        Ui.bindClick(todayChip, new Runnable() {
            @Override
            public void run() {
                goToday();
            }
        });
        nav.addView(todayChip);

        GlassButton next = new GlassButton(c, R.drawable.ic_chevron_right, Ui.INK, 38f);
        next.setContentDescription("Próximo mês");
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = Ui.dpi(6);
        nav.addView(next, nlp);
        Ui.bindClick(next, new Runnable() {
            @Override
            public void run() {
                stepMonth(1);
            }
        });
        monthCol.addView(nav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // dias da semana (começa no domingo, como o mapa de atividades)
        LinearLayout weekRow = new LinearLayout(c);
        weekRow.setOrientation(HORIZONTAL);
        weekRow.setPadding(Ui.dpi(2), 0, Ui.dpi(2), 0);
        String[] wd = {"D", "S", "T", "Q", "Q", "S", "S"};
        LinearLayout.LayoutParams wrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrlp.topMargin = Ui.dpi(10);
        for (int i = 0; i < 7; i++) {
            TextView tv = new TextView(c);
            tv.setText(wd[i]);
            Ui.tf(tv, 9.5f, i == 0 ? Ui.PINK : Ui.INK3, Ui.MONO);
            tv.setGravity(Gravity.CENTER);
            weekRow.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        monthCol.addView(weekRow, wrlp);

        grid = new MonthGridView(c);
        grid.setListener(this);
        monthCol.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // rodapé do cartão: resumo + legenda do ponto âmbar
        LinearLayout foot = new LinearLayout(c);
        foot.setOrientation(HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(Ui.dpi(8), Ui.dpi(2), Ui.dpi(8), 0);
        monthSummary = new TextView(c);
        Ui.tf(monthSummary, 9.5f, Ui.INK3, Ui.MONO);
        monthSummary.setLetterSpacing(0.04f);
        foot.addView(monthSummary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View dot = new View(c);
        dot.setBackground(Ui.roundRect(100f, Ui.AMBER, 0, 0));
        foot.addView(dot, new LinearLayout.LayoutParams(Ui.dpi(6), Ui.dpi(6)));
        TextView legend = new TextView(c);
        legend.setText("PRAZO");
        Ui.tf(legend, 8.5f, Ui.INK3, Ui.MONO);
        legend.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = Ui.dpi(5);
        foot.addView(legend, llp);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dpi(6);
        monthCol.addView(foot, flp);

        monthCard.addView(monthCol, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- cartão do dia
        dayCard = new GlassCardView(c);
        dayCard.setRadiusDp(24f);
        dayCard.setAccent(Ui.VIOLET);
        dayCard.setGlowStrength(0.12f);
        dayCard.setTilt(true);
        dayCard.setPadding(Ui.dpi(17), Ui.dpi(16), Ui.dpi(17), Ui.dpi(16));
        LinearLayout.LayoutParams dclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dclp.topMargin = Ui.dpi(14);
        daySlot = Fx3D.wrapSlot(c, dayCard);
        content.addView(daySlot, dclp);
        roll.add(daySlot);

        LinearLayout dayCol = new LinearLayout(c);
        dayCol.setOrientation(VERTICAL);
        dayCol.setClipChildren(false);

        dayTitle = new TextView(c);
        Ui.tf(dayTitle, 18.5f, Ui.INK, Ui.MEDIUM);
        dayTitle.setLineSpacing(Ui.dp(2), 1f);
        dayCol.addView(dayTitle);

        daySub = new TextView(c);
        Ui.tf(daySub, 10f, Ui.INK3, Ui.MONO);
        daySub.setLetterSpacing(0.06f);
        daySub.setLineSpacing(Ui.dp(3), 1f);
        LinearLayout.LayoutParams dslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dslp.topMargin = Ui.dpi(6);
        dayCol.addView(daySub, dslp);

        notesHeader = sectionHeader(c, "NOTAS DO DIA");
        dayCol.addView(notesHeader);
        notesBox = new LinearLayout(c);
        notesBox.setClipChildren(false);
        notesBox.setOrientation(VERTICAL);
        dayCol.addView(notesBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dueHeader = sectionHeader(c, "TAREFAS PARA O DIA");
        dayCol.addView(dueHeader);
        dueBox = new LinearLayout(c);
        dueBox.setClipChildren(false);
        dueBox.setOrientation(VERTICAL);
        dayCol.addView(dueBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        doneHeader = sectionHeader(c, "TAREFAS CONCLUÍDAS");
        dayCol.addView(doneHeader);
        doneBox = new LinearLayout(c);
        doneBox.setClipChildren(false);
        doneBox.setOrientation(VERTICAL);
        dayCol.addView(doneBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyHint = new TextView(c);
        emptyHint.setText("Nenhuma nota ou tarefa registrada neste dia.\nUma nota criada, a primeira edição do dia, uma tarefa criada ou concluída aparecem aqui.");
        Ui.tf(emptyHint, 14f, Ui.INK2, Ui.REGULAR);
        emptyHint.setLineSpacing(Ui.dp(4), 1f);
        LinearLayout.LayoutParams ehlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ehlp.topMargin = Ui.dpi(14);
        dayCol.addView(emptyHint, ehlp);

        dayCard.addView(dayCol, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private static TextView sectionHeader(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 9.5f, Ui.INK3, Ui.MONO);
        tv.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(18);
        lp.bottomMargin = Ui.dpi(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------ navegação e dados

    private void stepMonth(int delta) {
        month += delta;
        if (month < 1) {
            month = 12;
            year--;
        } else if (month > 12) {
            month = 1;
            year++;
        }
        // mantém o dia selecionado se ele pertencer ao mês exibido; senão, limpa a seleção
        if (selectedDay != 0) {
            LocalDate d = LocalDate.ofEpochDay(selectedDay);
            if (d.getYear() != year || d.getMonthValue() != month) {
                selectedDay = 0;
            }
        }
        reloadMonth();
        if (selectedDay == 0) {
            // sem seleção: mostra o resumo do mês no cartão do dia
            int t = Ui.today();
            if (t >= 0) {
                LocalDate td = LocalDate.ofEpochDay(t);
                if (td.getYear() == year && td.getMonthValue() == month) {
                    selectedDay = t;
                }
            }
        }
        if (selectedDay != 0) {
            loadDay(selectedDay);
        } else {
            showMonthPlaceholder();
        }
    }

    /** Volta ao mês atual com o dia de hoje selecionado (FAB e chip "Hoje"). */
    public void goToday() {
        int t = Ui.today();
        LocalDate d = LocalDate.ofEpochDay(t);
        year = d.getYear();
        month = d.getMonthValue();
        selectedDay = t;
        reloadMonth();
        loadDay(t);
    }

    public void onShown() {
        refresh();
        int key = ++enterSeq;
        Fx3D.enter(monthCard, "cal-m" + key, 0);
        Fx3D.enter(dayCard, "cal-d" + key, 1);
        roll.request();
    }

    /** Os slots fixos do mês e do dia são a base do efeito de rolagem; linhas do dia entram depois. */
    private void resetRollItems() {
        roll.clearItems();
        roll.add(monthSlot);
        roll.add(daySlot);
    }

    /** Recarrega o mês exibido e o dia selecionado (chamado pelo host após qualquer alteração). */
    public void refresh() {
        reloadMonth();
        if (selectedDay != 0) {
            loadDay(selectedDay);
        } else {
            showMonthPlaceholder();
        }
    }

    private void reloadMonth() {
        JSONObject r = act.call("calendar.month", NativeCore.obj(
                "year", year, "month", month, "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            subtitle.setText(("ERRO · " + r.optString("error", "falha ao carregar o mês")).toUpperCase(new Locale("pt", "BR")));
            return;
        }
        JSONArray arr = r.optJSONArray("cells");
        cells = arr == null ? new JSONArray() : arr;
        monthLabel.setText(cap(Ui.MONTHS_FULL[month - 1]) + " " + year);
        grid.setData(cells, Ui.today(), selectedDay == 0 ? Integer.MIN_VALUE : selectedDay);

        int mt = r.optInt("month_total", 0);
        int mn = r.optInt("month_notes", 0);
        int mk = r.optInt("month_tasks", 0);
        monthSummary.setText(mt + (mt == 1 ? " contribuição" : " contribuições")
                + " · " + mn + (mn == 1 ? " nota" : " notas")
                + " · " + mk + (mk == 1 ? " tarefa" : " tarefas"));
    }

    private void showMonthPlaceholder() {
        dayTitle.setText(cap(Ui.MONTHS_FULL[month - 1]) + " " + year);
        daySub.setText("TOQUE EM UM DIA PARA VER NOTAS E TAREFAS");
        notesHeader.setVisibility(View.GONE);
        dueHeader.setVisibility(View.GONE);
        doneHeader.setVisibility(View.GONE);
        notesBox.removeAllViews();
        dueBox.removeAllViews();
        doneBox.removeAllViews();
        resetRollItems();
        roll.request();
        emptyHint.setVisibility(View.VISIBLE);
        grid.setSelectedDay(Integer.MIN_VALUE);
    }

    @Override
    public void onCell(JSONObject cell, int col, int row) {
        if (cell == null) {
            return;
        }
        int day = cell.optInt("day", 0);
        boolean inMonth = cell.optBoolean("in_month", false);
        if (!inMonth) {
            // toque em célula do mês vizinho: navega para o mês daquele dia
            LocalDate d = LocalDate.ofEpochDay(day);
            year = d.getYear();
            month = d.getMonthValue();
            selectedDay = day;
            reloadMonth();
            loadDay(day);
            return;
        }
        if (day == selectedDay) {
            return;
        }
        selectedDay = day;
        grid.setSelectedDay(day);
        loadDay(day);
    }

    private void loadDay(final int day) {
        if (selectedDay != day) {
            selectedDay = day;
        }
        Context c = getContext();
        JSONObject r = act.call("calendar.day", NativeCore.obj("day", day, "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            dayTitle.setText("Não foi possível carregar o dia");
            daySub.setText(r.optString("error", "erro").toUpperCase(new Locale("pt", "BR")));
            notesHeader.setVisibility(View.GONE);
            dueHeader.setVisibility(View.GONE);
            doneHeader.setVisibility(View.GONE);
            notesBox.removeAllViews();
            dueBox.removeAllViews();
            doneBox.removeAllViews();
            emptyHint.setVisibility(View.GONE);
            return;
        }

        String full = cap(Ui.formatFullDate(day));
        int t = Ui.today();
        if (day == t) {
            dayTitle.setText("Hoje · " + full);
        } else if (day == t - 1) {
            dayTitle.setText("Ontem · " + full);
        } else if (day == t + 1) {
            dayTitle.setText("Amanhã · " + full);
        } else {
            dayTitle.setText(full);
        }

        JSONObject a = r.optJSONObject("activity");
        int total = a == null ? 0 : a.optInt("total", 0);
        int nc = a == null ? 0 : a.optInt("notes_created", 0);
        int ne = a == null ? 0 : a.optInt("notes_edited", 0);
        int tc = a == null ? 0 : a.optInt("tasks_created", 0);
        int tk = a == null ? 0 : a.optInt("tasks_completed", 0);
        StringBuilder sub = new StringBuilder();
        if (total > 0) {
            sub.append(total).append(total == 1 ? " CONTRIBUIÇÃO" : " CONTRIBUIÇÕES");
            if (nc > 0) {
                sub.append(" · ").append(nc).append(nc == 1 ? " NOTA CRIADA" : " NOTAS CRIADAS");
            }
            if (ne > 0) {
                sub.append(" · ").append(ne).append(ne == 1 ? " EDIÇÃO" : " EDIÇÕES");
            }
            if (tc > 0) {
                sub.append(" · ").append(tc).append(tc == 1 ? " TAREFA CRIADA" : " TAREFAS CRIADAS");
            }
            if (tk > 0) {
                sub.append(" · ").append(tk).append(tk == 1 ? " CONCLUÍDA" : " CONCLUÍDAS");
            }
        } else {
            sub.append("SEM ATIVIDADE NESTE DIA");
        }
        daySub.setText(sub.toString());

        JSONArray notes = r.optJSONArray("notes");
        JSONArray due = r.optJSONArray("tasks_due");
        JSONArray done = r.optJSONArray("tasks_completed");

        notesBox.removeAllViews();
        dueBox.removeAllViews();
        doneBox.removeAllViews();
        resetRollItems();

        int notesCount = notes == null ? 0 : notes.length();
        if (notesCount > 0) {
            notesHeader.setVisibility(View.VISIBLE);
            notesHeader.setText(("NOTAS DO DIA · " + notesCount).toUpperCase(new Locale("pt", "BR")));
            for (int i = 0; i < notesCount; i++) {
                JSONObject n = notes.optJSONObject(i);
                if (n != null) {
                    View rv = Fx3D.wrapTilt(c, noteRow(n));
                    FrameLayout slot = Fx3D.wrapSlot(c, rv);
                    notesBox.addView(slot);
                    roll.add(slot);
                    Fx3D.enter(rv, null, i);
                }
            }
        } else {
            notesHeader.setVisibility(View.GONE);
        }

        int dueCount = due == null ? 0 : due.length();
        if (dueCount > 0) {
            dueHeader.setVisibility(View.VISIBLE);
            dueHeader.setText(("TAREFAS PARA O DIA · " + dueCount).toUpperCase(new Locale("pt", "BR")));
            for (int i = 0; i < dueCount; i++) {
                JSONObject task = due.optJSONObject(i);
                if (task != null) {
                    View rv = Fx3D.wrapTilt(c, taskRow(task, false));
                    FrameLayout slot = Fx3D.wrapSlot(c, rv);
                    dueBox.addView(slot);
                    roll.add(slot);
                    Fx3D.enter(rv, null, notesCount + i);
                }
            }
        } else {
            dueHeader.setVisibility(View.GONE);
        }

        int doneCount = done == null ? 0 : done.length();
        if (doneCount > 0) {
            doneHeader.setVisibility(View.VISIBLE);
            doneHeader.setText(("TAREFAS CONCLUÍDAS · " + doneCount).toUpperCase(new Locale("pt", "BR")));
            for (int i = 0; i < doneCount; i++) {
                JSONObject task = done.optJSONObject(i);
                if (task != null) {
                    View rv = Fx3D.wrapTilt(c, taskRow(task, true));
                    FrameLayout slot = Fx3D.wrapSlot(c, rv);
                    doneBox.addView(slot);
                    roll.add(slot);
                    Fx3D.enter(rv, null, notesCount + dueCount + i);
                }
            }
        } else {
            doneHeader.setVisibility(View.GONE);
        }

        boolean empty = notesCount == 0 && dueCount == 0 && doneCount == 0;
        emptyHint.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            if (total > 0) {
                emptyHint.setText("Houve atividade neste dia, mas a nota ou tarefa que a gerou já não existe na lista. O histórico de contribuições é mantido.");
            } else {
                emptyHint.setText("Nenhuma nota ou tarefa registrada neste dia.\nUma nota criada, a primeira edição do dia, uma tarefa criada ou concluída aparecem aqui.");
            }
        }
        roll.request();
    }

    // ------------------------------------------------------------ linhas

    private View noteRow(final JSONObject card) {
        Context c = getContext();
        final long id = card.optLong("id", 0L);
        boolean blurred = card.optBoolean("blur", false) || act.discreet();
        int accent = blurred ? Ui.PINK : Ui.accentFor(id);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dpi(12), Ui.dpi(11), Ui.dpi(8), Ui.dpi(11));
        row.setBackground(Ui.roundRect(14f, 0x0DFFFFFF, 0x1AFFFFFF, 1f));
        row.setClickable(true);

        View dot = new View(c);
        dot.setBackground(Ui.roundRect(100f, accent, 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dpi(4), Ui.dpi(36));
        row.addView(dot, dlp);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dpi(11);
        row.addView(col, clp);

        TextView title = new TextView(c);
        title.setText(blurred ? "Nota protegida" : card.optString("display_title", "Sem título"));
        Ui.tf(title, 15f, Ui.INK, Ui.MEDIUM);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(title);

        String preview = blurred ? "Conteúdo oculto." : card.optString("preview", "");
        if (preview != null && !preview.isEmpty()) {
            TextView pv = new TextView(c);
            pv.setText(preview);
            Ui.tf(pv, 12.5f, Ui.INK2, Ui.REGULAR);
            pv.setMaxLines(1);
            pv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Ui.dpi(2);
            col.addView(pv, plp);
        }

        TextView meta = new TextView(c);
        int words = card.optInt("words", 0);
        String stamp = Ui.stamp(card.optLong("updated_at", 0L), card.optInt("updated_day", Ui.today()));
        String m = (stamp.isEmpty() ? "" : stamp.toUpperCase(new Locale("pt", "BR")) + " · ")
                + words + " " + Ui.plural(words, "PALAVRA", "PALAVRAS");
        meta.setText(m);
        Ui.tf(meta, 9f, Ui.INK3, Ui.MONO);
        meta.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(4);
        col.addView(meta, mlp);

        ImageView chev = new ImageView(c);
        chev.setImageDrawable(Ui.icon(c, R.drawable.ic_chevron_right, Ui.INK3));
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(Ui.dpi(16), Ui.dpi(16));
        chlp.leftMargin = Ui.dpi(6);
        row.addView(chev, chlp);

        Ui.bindClick(row, new Runnable() {
            @Override
            public void run() {
                act.openEditor(id);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                act.noteMenu(card);
                return true;
            }
        });

        LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrap.topMargin = Ui.dpi(7);
        row.setLayoutParams(wrap);
        return row;
    }

    private View taskRow(final JSONObject task, boolean completed) {
        Context c = getContext();
        boolean done = task.optBoolean("done", false);
        int priority = task.optInt("priority", 1);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dpi(12), Ui.dpi(11), Ui.dpi(12), Ui.dpi(11));
        row.setBackground(Ui.roundRect(14f, 0x0DFFFFFF, 0x1AFFFFFF, 1f));
        row.setClickable(true);

        TextView mark = new TextView(c);
        mark.setText(done ? "✓" : "○");
        Ui.tf(mark, 16f, done ? Ui.CYAN : (priority >= 2 ? Ui.PINK : Ui.VIOLET), Ui.BOLD);
        row.addView(mark, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dpi(11);
        row.addView(col, clp);

        TextView title = new TextView(c);
        title.setText(task.optString("title", ""));
        Ui.tf(title, 15f, done ? Ui.INK3 : Ui.INK, Ui.MEDIUM);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (done) {
            title.setPaintFlags(title.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        col.addView(title);

        String rel = task.optString("due_relation", "none");
        String sub = "";
        int subColor = Ui.INK3;
        if (done) {
            long at = task.optLong("completed_at", 0L);
            Integer cday = Ui.optInt(task, "completed_day");
            if (at > 0 && cday != null) {
                String st = Ui.stamp(at, cday);
                if (!st.isEmpty()) {
                    sub = "CONCLUÍDA · " + st.toUpperCase(new Locale("pt", "BR"));
                }
            }
        } else {
            Integer dueDay = Ui.optInt(task, "due_day");
            if (dueDay != null) {
                if ("overdue".equals(rel)) {
                    sub = "ATRASADA";
                    subColor = Ui.DANGER;
                } else if ("today".equals(rel)) {
                    sub = "VENCE HOJE";
                    subColor = Ui.CYAN;
                } else if ("tomorrow".equals(rel)) {
                    sub = "AMANHÃ";
                    subColor = Ui.VIOLET;
                } else {
                    sub = "PRAZO · " + Ui.formatDayMedium(dueDay).toUpperCase(new Locale("pt", "BR"));
                    subColor = "soon".equals(rel) ? Ui.VIOLET : Ui.INK3;
                }
            }
            if (priority >= 2) {
                sub = sub.isEmpty() ? "PRIORIDADE ALTA" : sub + " · ALTA";
            }
        }
        if (!sub.isEmpty()) {
            TextView st = new TextView(c);
            st.setText(sub);
            Ui.tf(st, 9f, subColor, Ui.MONO);
            st.setLetterSpacing(0.07f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dpi(3);
            col.addView(st, slp);
        }

        ImageView chev = new ImageView(c);
        chev.setImageDrawable(Ui.icon(c, R.drawable.ic_chevron_right, Ui.INK3));
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(Ui.dpi(16), Ui.dpi(16));
        chlp.leftMargin = Ui.dpi(6);
        row.addView(chev, chlp);

        Ui.bindClick(row, new Runnable() {
            @Override
            public void run() {
                act.openTaskSheet(task);
            }
        });

        LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrap.topMargin = Ui.dpi(7);
        row.setLayoutParams(wrap);
        return row;
    }
}
