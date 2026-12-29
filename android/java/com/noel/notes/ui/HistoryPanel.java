package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

/** Histórico: tudo o que o app registrou, agrupado por dia, com filtros por tipo. */
public final class HistoryPanel implements ExtrasPanel {

    private static final String[] FILTER_IDS = {"all", "notes", "tasks", "study", "tools"};
    private static final String[] FILTER_LABELS = {"Tudo", "Notas", "Tarefas", "Estudos", "Ferramentas"};
    private static final int LIMIT = 300;

    private final Context ctx;
    private final SideDrawer.Host host;
    private final ScrollView root;
    private final LinearLayout col;
    private final LinearLayout chipRow;
    private final TextView[] chips = new TextView[FILTER_IDS.length];
    private final LinearLayout listBox;
    private final TextView limitNote;
    private final TextView clearBtn;
    private final Fx3D.Roll roll;

    private String filter = "all";
    private boolean loading = false;

    public HistoryPanel(Context ctx, SideDrawer.Host host) {
        this.ctx = ctx;
        this.host = host;

        root = new ScrollView(ctx);
        root.setFillViewport(true);
        root.setVerticalScrollBarEnabled(false);
        root.setClipToPadding(false);
        col = ExtrasKit.column(ctx);
        col.setPadding(Ui.dpi(16), Ui.dpi(4), Ui.dpi(16), Ui.dpi(26));

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setHorizontalFadingEdgeEnabled(true);
        hsv.setFadingEdgeLength(Ui.dpi(22));
        hsv.setClipToPadding(false);
        chipRow = ExtrasKit.row(ctx);
        chipRow.setPadding(0, 0, Ui.dpi(14), 0);
        for (int i = 0; i < FILTER_IDS.length; i++) {
            final String id = FILTER_IDS[i];
            TextView ch = Ui.chip(ctx, FILTER_LABELS[i], id.equals(filter), Ui.AMBER);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!id.equals(filter)) {
                        filter = id;
                        refresh();
                    }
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
        col.addView(hsv);

        listBox = ExtrasKit.column(ctx);
        LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lbp.topMargin = Ui.dpi(14);
        col.addView(listBox, lbp);

        limitNote = ExtrasKit.mono(ctx, "", 11.5f, Ui.INK3);
        limitNote.setTextIsSelectable(false);
        limitNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams lnp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lnp.topMargin = Ui.dpi(12);
        col.addView(limitNote, lnp);

        clearBtn = ExtrasKit.dangerPill(ctx, "Limpar histórico", new Runnable() {
            @Override
            public void run() {
                confirmClear();
            }
        });
        clearBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbp.topMargin = Ui.dpi(18);
        col.addView(clearBtn, cbp);

        root.addView(col, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        roll = Fx3D.Roll.onScroll(root);
        roll.auto(listBox);
        rebuild(null);
    }

    @Override
    public View view() {
        return root;
    }

    @Override
    public void onShow() {
        refresh();
    }

    @Override
    public void onHide() {
        loading = false;
    }

    @Override
    public boolean onBack() {
        return false;
    }

    // ------------------------------------------------------------------ dados

    private void refresh() {
        loading = true;
        JSONObject r = host.call("history.list", NativeCore.obj(
                "today", Ui.today(), "filter", filter, "limit", LIMIT));
        loading = false;
        for (int i = 0; i < FILTER_IDS.length; i++) {
            chips[i].setBackground(Ui.chipBg(FILTER_IDS[i].equals(filter), Ui.AMBER));
            chips[i].setTextColor(FILTER_IDS[i].equals(filter) ? Ui.DARK_TEXT : Ui.INK2);
        }
        rebuild(r);
    }

    private void rebuild(JSONObject r) {
        listBox.removeAllViews();
        limitNote.setVisibility(View.GONE);
        clearBtn.setVisibility(View.GONE);
        if (r == null || !r.optBoolean("ok", false)) {
            String msg = r == null ? "Carregando…" : r.optString("error", "não foi possível ler o histórico");
            if (r != null) {
                listBox.addView(ExtrasKit.empty(ctx, "Histórico indisponível", msg));
            }
            roll.request();
            return;
        }
        JSONObject counts = r.optJSONObject("counts");
        if (counts != null) {
            int[] values = {counts.optInt("all", 0), counts.optInt("notes", 0),
                    counts.optInt("tasks", 0), counts.optInt("study", 0), counts.optInt("tools", 0)};
            for (int i = 0; i < FILTER_IDS.length && i < values.length; i++) {
                chips[i].setText(FILTER_LABELS[i] + "  " + values[i]);
            }
            clearBtn.setVisibility(values[0] > 0 ? View.VISIBLE : View.GONE);
        }
        JSONArray events = r.optJSONArray("events");
        int filtered = r.optInt("filtered", 0);
        if (events == null || events.length() == 0) {
            if ("all".equals(filter)) {
                listBox.addView(ExtrasKit.empty(ctx, "Nada por aqui ainda",
                        "Notas, tarefas, sessões de estudo, consultas DNS, varreduras e quadros "
                                + "aparecem aqui conforme você usa o app."));
            } else {
                listBox.addView(ExtrasKit.empty(ctx, "Nenhum evento deste tipo",
                        "Troque o filtro para ver o restante do histórico."));
            }
            roll.request();
            return;
        }

        int lastDay = Integer.MIN_VALUE;
        int today = Ui.today();
        for (int i = 0; i < events.length(); i++) {
            JSONObject ev = events.optJSONObject(i);
            if (ev == null) {
                continue;
            }
            int day = ev.optInt("day", today);
            if (day != lastDay) {
                lastDay = day;
                TextView head = ExtrasKit.label(ctx, Ui.formatDayMedium(day));
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = listBox.getChildCount() == 0 ? Ui.dpi(2) : Ui.dpi(18);
                hlp.leftMargin = Ui.dpi(2);
                listBox.addView(head, hlp);
            }
            View row = eventRow(ev);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dpi(7);
            listBox.addView(row, rlp);
        }

        if (filtered > events.length()) {
            limitNote.setText("Mostrando os " + events.length() + " eventos mais recentes de " + filtered + ".");
            limitNote.setVisibility(View.VISIBLE);
        }
        roll.request();
    }

    private View eventRow(JSONObject ev) {
        String kind = ev.optString("kind", "");
        int tint = tintFor(kind);
        LinearLayout row = ExtrasKit.row(ctx);
        row.setBackground(Ui.roundRect(16f, 0x10FFFFFF, 0x1EFFFFFF, 1f));
        row.setPadding(Ui.dpi(12), Ui.dpi(11), Ui.dpi(12), Ui.dpi(11));

        View dot = new View(ctx);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(tint);
        dot.setBackground(g);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dpi(9), Ui.dpi(9));
        row.addView(dot, dlp);

        LinearLayout texts = ExtrasKit.column(ctx);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(11);
        tlp.rightMargin = Ui.dpi(8);
        TextView title = new TextView(ctx);
        title.setText(ev.optString("title", ""));
        Ui.tf(title, 14.2f, Ui.INK, Ui.MEDIUM);
        title.setLineSpacing(Ui.dp(2), 1f);
        texts.addView(title);
        String detail = ev.optString("detail", "");
        if (!detail.isEmpty()) {
            TextView d = new TextView(ctx);
            d.setText(detail);
            Ui.tf(d, 12.4f, Ui.INK2, Ui.REGULAR);
            d.setLineSpacing(Ui.dp(2), 1f);
            d.setMaxLines(3);
            d.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dl.topMargin = Ui.dpi(3);
            texts.addView(d, dl);
        }
        row.addView(texts, tlp);

        TextView time = new TextView(ctx);
        time.setText(Ui.clock(ev.optLong("at", 0)));
        Ui.tf(time, 11.2f, Ui.INK3, Ui.MONO);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        row.addView(time, tl);
        return row;
    }

    private static int tintFor(String kind) {
        switch (kind) {
            case "note":
                return Ui.CYAN;
            case "task":
                return Ui.VIOLET;
            case "study":
                return Ui.PINK;
            case "dns":
                return Ui.CYAN;
            case "scan":
                return Ui.VIOLET;
            case "canvas":
                return Ui.AMBER;
            default:
                return Ui.INK3;
        }
    }

    private void confirmClear() {
        Sheets.confirm(ctx, "Limpar histórico",
                "Isso apaga todos os eventos registrados. Notas, tarefas, baralhos e quadros não são afetados.",
                "Limpar", true, new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r = host.call("history.clear", NativeCore.obj());
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível limpar: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        int n = r.optInt("cleared", 0);
                        host.snack(n == 1 ? "1 evento apagado." : n + " eventos apagados.", null, null);
                        refresh();
                        host.refreshAll();
                    }
                });
    }
}
