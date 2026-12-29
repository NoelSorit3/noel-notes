package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.noel.notes.MainActivity;
import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Aba Tarefas: resumo com progresso, filtros e lista de tarefas. */
public class TasksTab extends LinearLayout implements TaskRowView.Listener {

    private final MainActivity act;
    private final TextView subtitle;
    private final TextView statOpen;
    private final TextView statToday;
    private final TextView statOverdue;
    private final TextView statDone;
    private final TextView progressLabel;
    private final TextView clearLink;
    private final LinearLayout chipsRow;
    private final GlassCardView summaryCard;
    private final BarView bar;
    private final ListView list;
    private final Fx3D.Roll roll;
    private final TaskAdapter adapter = new TaskAdapter();
    private int enterSeq = 0;

    private JSONArray items = new JSONArray();
    private JSONObject counts = new JSONObject();
    private double progress = 0;
    private String filter = "all";

    public TasksTab(MainActivity act) {
        super(act);
        this.act = act;
        Context c = act;
        setOrientation(VERTICAL);

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(VERTICAL);
        header.setClipChildren(false);
        header.setPadding(Ui.dpi(18), Ui.dpi(14), Ui.dpi(18), Ui.dpi(4));

        // ---------------------------------------------------------- título
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(VERTICAL);
        TextView h = new TextView(c);
        h.setText("Tarefas");
        Ui.tf(h, 31f, Ui.INK, Ui.BOLD);
        titles.addView(h);
        subtitle = new TextView(c);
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
        header.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- resumo
        summaryCard = new GlassCardView(c);
        summaryCard.setRadiusDp(22f);
        summaryCard.setAccent(Ui.VIOLET);
        summaryCard.setGlowStrength(0.14f);
        summaryCard.setTilt(true);
        summaryCard.setPadding(Ui.dpi(16), Ui.dpi(15), Ui.dpi(16), Ui.dpi(15));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dpi(16);
        header.addView(summaryCard, clp);

        LinearLayout cardCol = new LinearLayout(c);
        cardCol.setOrientation(VERTICAL);

        LinearLayout stats = new LinearLayout(c);
        stats.setOrientation(HORIZONTAL);
        statOpen = statValue(c);
        statToday = statValue(c);
        statOverdue = statValue(c);
        statDone = statValue(c);
        stats.addView(statBlock(c, statOpen, "ABERTAS"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statBlock(c, statToday, "PARA HOJE"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statBlock(c, statOverdue, "ATRASADAS"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statBlock(c, statDone, "FEITAS"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardCol.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout progRow = new LinearLayout(c);
        progRow.setOrientation(HORIZONTAL);
        progRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView progTitle = new TextView(c);
        progTitle.setText("PROGRESSO");
        Ui.tf(progTitle, 9.5f, Ui.INK3, Ui.MONO);
        progTitle.setLetterSpacing(0.12f);
        progRow.addView(progTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        progressLabel = new TextView(c);
        Ui.tf(progressLabel, 10.5f, Ui.INK, Ui.MONO);
        progRow.addView(progressLabel);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = Ui.dpi(15);
        cardCol.addView(progRow, prlp);

        bar = new BarView(c);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(6));
        blp.topMargin = Ui.dpi(8);
        cardCol.addView(bar, blp);

        summaryCard.addView(cardCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- filtros
        chipsRow = new LinearLayout(c);
        chipsRow.setOrientation(HORIZONTAL);
        chipsRow.setPadding(0, Ui.dpi(12), 0, 0);
        header.addView(chipsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        clearLink = new TextView(c);
        Ui.tf(clearLink, 11f, Ui.PINK, Ui.MONO);
        clearLink.setLetterSpacing(0.04f);
        clearLink.setGravity(Gravity.END);
        clearLink.setPadding(Ui.dpi(8), Ui.dpi(9), Ui.dpi(4), Ui.dpi(4));
        clearLink.setClickable(true);
        LinearLayout.LayoutParams clrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        header.addView(clearLink, clrlp);
        Ui.bindClick(clearLink, new Runnable() {
            @Override
            public void run() {
                confirmClearCompleted();
            }
        });

        addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        list = new ListView(c);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dpi(4), 0, Ui.dpi(112));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setAdapter(adapter);
        roll = Fx3D.Roll.onList(list);
        addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private static TextView statValue(Context c) {
        TextView tv = new TextView(c);
        Ui.tf(tv, 22f, Ui.INK, Ui.BOLD);
        return tv;
    }

    private static LinearLayout statBlock(Context c, TextView value, String label) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        TextView l = new TextView(c);
        l.setText(label);
        Ui.tf(l, 8.8f, Ui.INK3, Ui.MONO);
        l.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(3);
        col.addView(value);
        col.addView(l, lp);
        return col;
    }

    public void onShown() {
        refresh();
        Fx3D.enter(summaryCard, "tasks-sum-" + (++enterSeq), 0);
    }

    public void refresh() {
        JSONObject r = act.call("tasks.list", NativeCore.obj("today", Ui.today(), "filter", filter));
        if (!r.optBoolean("ok", false)) {
            subtitle.setText(("ERRO · " + r.optString("error", "falha ao listar")).toUpperCase(new Locale("pt", "BR")));
            return;
        }
        JSONArray arr = r.optJSONArray("tasks");
        items = arr == null ? new JSONArray() : arr;
        JSONObject ct = r.optJSONObject("counts");
        counts = ct == null ? new JSONObject() : ct;
        progress = r.optDouble("progress", 0);
        if (Double.isNaN(progress) || progress < 0) {
            progress = 0;
        }
        if (progress > 1) {
            progress = 1;
        }
        render();
        adapter.notifyDataSetChanged();
        roll.request();
    }

    private void render() {
        int all = counts.optInt("all", 0);
        int open = counts.optInt("open", 0);
        int done = counts.optInt("done", 0);
        int overdue = counts.optInt("overdue", 0);
        int dueToday = counts.optInt("due_today", 0);

        StringBuilder sb = new StringBuilder();
        sb.append(open).append(' ').append(open == 1 ? "ABERTA" : "ABERTAS");
        if (overdue > 0) {
            sb.append(" · ").append(overdue).append(overdue == 1 ? " ATRASADA" : " ATRASADAS");
        }
        if (done > 0) {
            sb.append(" · ").append(done).append(" FEITA").append(done == 1 ? "" : "S");
        }
        subtitle.setText(sb.toString().toUpperCase(new Locale("pt", "BR")));

        statOpen.setText(String.valueOf(open));
        statOpen.setTextColor(Ui.INK);
        statToday.setText(String.valueOf(dueToday));
        statToday.setTextColor(dueToday > 0 ? Ui.CYAN : Ui.INK);
        statOverdue.setText(String.valueOf(overdue));
        statOverdue.setTextColor(overdue > 0 ? Ui.DANGER : Ui.INK3);
        statDone.setText(String.valueOf(done));
        statDone.setTextColor(done > 0 ? Ui.CYAN : Ui.INK3);

        int pct = (int) Math.round(progress * 100);
        progressLabel.setText(pct + "%");
        bar.setProgress((float) progress);

        // chips de filtro
        Context c = getContext();
        chipsRow.removeAllViews();
        final String[] keys = {"all", "open", "done"};
        final String[] labels = {"Todas", "Abertas", "Feitas"};
        final int[] countsArr = {all, open, done};
        final int[] accents = {Ui.CYAN, Ui.VIOLET, Ui.PINK};
        for (int i = 0; i < 3; i++) {
            final String key = keys[i];
            boolean on = filter.equals(key);
            TextView chip = Ui.chip(c, labels[i] + " " + countsArr[i], on, accents[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                lp.leftMargin = Ui.dpi(8);
            }
            chipsRow.addView(chip, lp);
            Ui.bindClick(chip, new Runnable() {
                @Override
                public void run() {
                    if (!filter.equals(key)) {
                        filter = key;
                        refresh();
                    }
                }
            });
        }

        if (done > 0) {
            clearLink.setVisibility(VISIBLE);
            clearLink.setText(("LIMPAR " + done + (done == 1 ? " CONCLUÍDA" : " CONCLUÍDAS") + "  ✕").toUpperCase(new Locale("pt", "BR")));
        } else {
            clearLink.setVisibility(GONE);
        }
    }

    private void confirmClearCompleted() {
        final int done = counts.optInt("done", 0);
        if (done <= 0) {
            return;
        }
        Sheets.confirm(getContext(), "Limpar concluídas?",
                done == 1 ? "1 tarefa concluída será removida da lista. O histórico de atividades é mantido."
                        : done + " tarefas concluídas serão removidas da lista. O histórico de atividades é mantido.",
                "Limpar", true, new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r = act.call("tasks.clear_completed", NativeCore.obj(
                                "today", Ui.today(), "now", System.currentTimeMillis()));
                        if (!r.optBoolean("ok", false)) {
                            act.snack("Não foi possível limpar: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        int removed = r.optInt("removed", 0);
                        act.refreshAll();
                        act.snack(removed + (removed == 1 ? " tarefa concluída removida." : " tarefas concluídas removidas."), null, null);
                    }
                });
    }

    // ------------------------------------------------------------ ações

    @Override
    public void onToggle(JSONObject task) {
        final long id = task.optLong("id", 0L);
        JSONObject r = act.call("tasks.toggle", NativeCore.obj(
                "id", id, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            act.snack("Não foi possível alterar: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONObject t = r.optJSONObject("task");
        boolean done = t != null && t.optBoolean("done", false);
        refresh();
        if (done) {
            act.snack("Tarefa concluída. +1 no mapa de atividades.", null, null);
        } else {
            act.snack("Tarefa reaberta.", null, null);
        }
    }

    @Override
    public void onEdit(JSONObject task) {
        act.openTaskSheet(task);
    }

    @Override
    public void onMenu(final JSONObject task) {
        final long id = task.optLong("id", 0L);
        final boolean done = task.optBoolean("done", false);
        Sheets.Act edit = Sheets.act("Editar tarefa", R.drawable.ic_edit, Ui.CYAN, new Runnable() {
            @Override
            public void run() {
                act.openTaskSheet(task);
            }
        });
        Sheets.Act toggle = Sheets.act(done ? "Reabrir tarefa" : "Concluir tarefa",
                done ? R.drawable.ic_clock : R.drawable.ic_check, done ? Ui.AMBER : Ui.VIOLET, new Runnable() {
                    @Override
                    public void run() {
                        onToggle(task);
                    }
                });
        Sheets.Act del = Sheets.danger("Excluir tarefa", R.drawable.ic_trash, new Runnable() {
            @Override
            public void run() {
                Sheets.confirm(getContext(), "Excluir tarefa?",
                        "A tarefa sai da lista na hora. O histórico de atividades do dia é mantido e você pode desfazer em seguida.",
                        "Excluir", true, new Runnable() {
                            @Override
                            public void run() {
                                act.deleteTask(id);
                            }
                        });
            }
        });
        Sheets.actions(getContext(), task.optString("title", "Tarefa"), null, edit, toggle, del);
    }

    private View buildEmpty(Context c) {
        FrameLayout wrap = new FrameLayout(c);
        wrap.setClipChildren(false);
        wrap.setPadding(Ui.dpi(16), Ui.dpi(14), Ui.dpi(16), Ui.dpi(16));
        GlassCardView card = new GlassCardView(c);
        card.setAccent(Ui.VIOLET);
        card.setTilt(true);
        card.setPadding(Ui.dpi(22), Ui.dpi(22), Ui.dpi(22), Ui.dpi(22));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        TextView t = new TextView(c);
        TextView m = new TextView(c);
        int all = counts.optInt("all", 0);
        if (all == 0) {
            t.setText("Nenhuma tarefa ainda");
            m.setText("Toque no botão flutuante para adicionar a primeira. Tarefas criadas e concluídas também somam no mapa de atividades.");
        } else if ("open".equals(filter)) {
            t.setText("Tudo em dia");
            m.setText("Nenhuma tarefa aberta neste filtro.");
        } else if ("done".equals(filter)) {
            t.setText("Nada concluído ainda");
            m.setText("Marque o círculo de uma tarefa para vê-la aqui.");
        } else {
            t.setText("Nada por aqui");
            m.setText("Nenhuma tarefa para mostrar.");
        }
        Ui.tf(t, 18f, Ui.INK, Ui.MEDIUM);
        Ui.tf(m, 14.5f, Ui.INK2, Ui.REGULAR);
        m.setLineSpacing(Ui.dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(8);
        col.addView(t);
        col.addView(m, mlp);
        card.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private final class TaskAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return Math.max(1, items.length());
        }

        @Override
        public Object getItem(int position) {
            return null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return items.length() == 0 ? 1 : 0;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return items.length() > 0;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = parent.getContext();
            if (items.length() == 0) {
                if (convertView != null && Boolean.TRUE.equals(convertView.getTag())) {
                    return convertView;
                }
                View empty = buildEmpty(c);
                empty.setTag(Boolean.TRUE);
                return empty;
            }
            FrameLayout wrap;
            TaskRowView row;
            if (convertView != null && convertView.getTag() instanceof TaskRowView) {
                wrap = (FrameLayout) convertView;
                row = (TaskRowView) convertView.getTag();
            } else {
                wrap = new FrameLayout(c);
                wrap.setClipChildren(false);
                wrap.setPadding(Ui.dpi(16), Ui.dpi(5), Ui.dpi(16), Ui.dpi(5));
                row = new TaskRowView(c);
                wrap.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                wrap.setTag(row);
            }
            JSONObject o = items.optJSONObject(position);
            if (o != null) {
                row.bind(o, TasksTab.this);
                if (position < 8) {
                    Fx3D.enter(row, row.fxKey(), position);
                }
            }
            return wrap;
        }
    }

    /** Barra de progresso fina com gradiente ciano→violeta→rosa. */
    static class BarView extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float progress = 0f;

        BarView(Context c) {
            super(c);
            track.setColor(0x1AFFFFFF);
        }

        void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float rad = h * 0.5f;
            r.set(0, 0, w, h);
            canvas.drawRoundRect(r, rad, rad, track);
            if (progress <= 0f) {
                return;
            }
            float fw = Math.max(h, w * progress);
            r.set(0, 0, fw, h);
            fill.setShader(new LinearGradient(0, 0, w, 0,
                    new int[]{Ui.CYAN, Ui.VIOLET, Ui.PINK},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, rad, rad, fill);
        }
    }
}
