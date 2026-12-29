package com.noel.notes.ui;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

/** Lista de quadros (estilo Obsidian): abrir, criar, renomear e excluir com desfazer. */
public final class BoardListPanel implements ExtrasPanel {

    private final Context ctx;
    private final SideDrawer.Host host;
    private final ScrollView scroll;
    private final LinearLayout col;
    private final Fx3D.Roll roll;

    public BoardListPanel(Context ctx, SideDrawer.Host host) {
        this.ctx = ctx;
        this.host = host;
        scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        col = ExtrasKit.column(ctx);
        col.setPadding(Ui.dpi(16), Ui.dpi(4), Ui.dpi(16), Ui.dpi(26));
        scroll.addView(col, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        roll = Fx3D.Roll.onScroll(scroll);
        roll.auto(col);
    }

    @Override
    public View view() {
        return scroll;
    }

    @Override
    public void onShow() {
        refresh();
    }

    @Override
    public void onHide() {
        // nada pendente: toda escrita já foi para o núcleo
    }

    @Override
    public boolean onBack() {
        return false;
    }

    // ------------------------------------------------------------------ lista

    private void refresh() {
        col.removeAllViews();
        JSONObject r = host.call("canvas.list", NativeCore.obj());
        if (!r.optBoolean("ok", false)) {
            col.addView(ExtrasKit.empty(ctx, "Quadros indisponíveis",
                    r.optString("error", "não foi possível carregar os quadros")));
            roll.request();
            return;
        }
        JSONArray boards = r.optJSONArray("boards");
        int n = boards == null ? 0 : boards.length();

        if (n == 0) {
            LinearLayout empty = ExtrasKit.empty(ctx, "Nenhum quadro ainda",
                    "Um quadro é uma tela solta de blocos de texto flutuantes. Ligue um bloco ao outro "
                            + "com uma seta, pinte cada um com uma cor e arraste para organizar. "
                            + "É a mesma ideia do canvas do Obsidian.");
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dpi(12);
            col.addView(empty, elp);
        }

        GradientButton newBtn = new GradientButton(ctx, "Novo quadro");
        newBtn.setColors(Ui.CYAN, Ui.VIOLET);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                createBoard();
            }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        nlp.topMargin = Ui.dpi(n == 0 ? 6 : 2);
        col.addView(newBtn, nlp);

        if (boards != null) {
            for (int i = 0; i < boards.length(); i++) {
                JSONObject b = boards.optJSONObject(i);
                if (b == null) {
                    continue;
                }
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                blp.topMargin = Ui.dpi(12);
                col.addView(boardCard(b), blp);
            }
        }
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, 0);
            }
        });
        roll.request();
    }

    private View boardCard(final JSONObject b) {
        final long id = b.optLong("id", 0);
        final String name = b.optString("name", "Quadro");
        int nodes = b.optInt("nodes", 0);
        int edges = b.optInt("edges", 0);
        String preview = b.optString("preview", "");
        long updated = b.optLong("updated_at", 0);

        LinearLayout card = ExtrasKit.card(ctx);
        LinearLayout head = ExtrasKit.row(ctx);

        LinearLayout body = ExtrasKit.row(ctx);
        body.setGravity(android.view.Gravity.TOP);
        body.addView(ExtrasKit.iconBox(ctx, R.drawable.ic_canvas, Ui.CYAN, 44f));

        LinearLayout texts = ExtrasKit.column(ctx);
        TextView title = ExtrasKit.title(ctx, name, 16.2f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText(nodes + (nodes == 1 ? " bloco" : " blocos") + " · "
                + edges + (edges == 1 ? " ligação" : " ligações")
                + (updated > 0 ? " · " + Ui.formatDayMedium(dayOf(updated)) : ""));
        Ui.tf(sub, 12.4f, Ui.INK2, Ui.REGULAR);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(3);
        texts.addView(sub, slp);

        if (!preview.isEmpty()) {
            TextView pv = new TextView(ctx);
            pv.setText(preview);
            Ui.tf(pv, 12.6f, Ui.INK3, Ui.REGULAR);
            pv.setMaxLines(2);
            pv.setEllipsize(TextUtils.TruncateAt.END);
            pv.setLineSpacing(Ui.dp(2), 1f);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Ui.dpi(4);
            texts.addView(pv, plp);
        }

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(11);
        body.addView(texts, tlp);
        body.setBackground(Ui.selectable(ctx));
        Ui.bindClick(body, new Runnable() {
            @Override
            public void run() {
                host.openBoard(id);
            }
        });
        head.addView(body, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        GlassButton more = new GlassButton(ctx, R.drawable.ic_more_dots, Ui.INK2, 34f);
        more.setContentDescription("Opções do quadro");
        Ui.bindClick(more, new Runnable() {
            @Override
            public void run() {
                boardMenu(b);
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dpi(6);
        head.addView(more, mlp);
        card.addView(head);

        LinearLayout actions = ExtrasKit.row(ctx);
        TextView open = ExtrasKit.pill(ctx, "Abrir quadro", Ui.CYAN, true, new Runnable() {
            @Override
            public void run() {
                host.openBoard(id);
            }
        });
        open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.8f));
        open.setPadding(Ui.dpi(8), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
        actions.addView(open, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView rename = ExtrasKit.pill(ctx, "Renomear", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                promptRename(b);
            }
        });
        rename.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.8f));
        rename.setPadding(Ui.dpi(8), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        rlp.leftMargin = Ui.dpi(6);
        actions.addView(rename, rlp);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dpi(11);
        card.addView(actions, alp);
        return card;
    }

    private static int dayOf(long ms) {
        return (int) java.time.Instant.ofEpochMilli(ms)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay();
    }

    private void boardMenu(final JSONObject b) {
        final long id = b.optLong("id", 0);
        Sheets.actions(ctx, b.optString("name", "Quadro"),
                b.optInt("nodes", 0) + (b.optInt("nodes", 0) == 1 ? " bloco" : " blocos") + " · "
                        + b.optInt("edges", 0) + (b.optInt("edges", 0) == 1 ? " ligação" : " ligações"),
                Sheets.act("Abrir", R.drawable.ic_canvas, Ui.CYAN, new Runnable() {
                    @Override
                    public void run() {
                        host.openBoard(id);
                    }
                }),
                Sheets.act("Renomear", R.drawable.ic_edit, Ui.VIOLET, new Runnable() {
                    @Override
                    public void run() {
                        promptRename(b);
                    }
                }),
                Sheets.danger("Excluir quadro", R.drawable.ic_trash, new Runnable() {
                    @Override
                    public void run() {
                        confirmDelete(b);
                    }
                }));
    }

    private void createBoard() {
        long now = System.currentTimeMillis();
        JSONObject r = host.call("canvas.save", NativeCore.obj(
                "now", now, "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível criar o quadro: " + r.optString("error", "erro"), null, null);
            return;
        }
        long id = r.optLong("id", 0);
        host.refreshAll();
        if (id > 0) {
            host.openBoard(id);
        }
    }

    private void promptRename(final JSONObject b) {
        final long id = b.optLong("id", 0);
        Sheets.prompt(ctx, "Renomear quadro", null, "Nome do quadro", b.optString("name", ""),
                60, "Salvar", new Sheets.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = text == null ? "" : text.trim();
                        if (name.isEmpty()) {
                            host.snack("Dê um nome ao quadro.", null, null);
                            return;
                        }
                        JSONObject r = host.call("canvas.save", NativeCore.obj(
                                "now", System.currentTimeMillis(), "id", id, "name", name));
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível renomear: " + r.optString("error", "erro"),
                                    null, null);
                            return;
                        }
                        refresh();
                    }
                });
    }

    private void confirmDelete(final JSONObject b) {
        final long id = b.optLong("id", 0);
        final String name = b.optString("name", "Quadro");
        Sheets.confirm(ctx, "Excluir quadro",
                "“" + name + "” e todas as ligações serão apagados. Dá para desfazer logo depois.",
                "Excluir", true, new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r = host.call("canvas.delete", NativeCore.obj(
                                "id", id, "now", System.currentTimeMillis(), "today", Ui.today()));
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível excluir: " + r.optString("error", "erro"),
                                    null, null);
                            return;
                        }
                        final JSONObject board = r.optJSONObject("board");
                        refresh();
                        host.refreshAll();
                        if (board == null) {
                            return;
                        }
                        host.snack("Quadro excluído.", "DESFAZER", new Runnable() {
                            @Override
                            public void run() {
                                JSONObject rr = host.call("canvas.restore", NativeCore.obj("board", board));
                                if (!rr.optBoolean("ok", false)) {
                                    host.snack("Não foi possível desfazer: "
                                            + rr.optString("error", "erro"), null, null);
                                    return;
                                }
                                refresh();
                                host.refreshAll();
                            }
                        });
                    }
                });
    }
}
