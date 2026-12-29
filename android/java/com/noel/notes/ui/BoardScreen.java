package com.noel.notes.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Quadro estilo Obsidian: blocos de texto flutuantes ligados entre si, com cor por bloco.
 * A tela cuida da barra, do editor flutuante e da persistência (canvas.*); o BoardView desenha e
 * interpreta os gestos. Toda escrita chama o núcleo Rust na hora — não há alteração só local.
 */
public final class BoardScreen extends FrameLayout implements BoardView.Listener {

    public interface Host {
        JSONObject call(String method, JSONObject args);

        void snack(String msg, String action, Runnable r);

        void refreshAll();

        int topInset();

        int bottomInset();

        int imeInset();

        void closeBoard(BoardScreen screen);

        void openBoard(long id);
    }

    private static final float HEADER_DP = 56f;

    private final Host host;
    private final LinearLayout header;
    private final GlassButton backBtn;
    private final TextView titleTv;
    private final TextView addBtn;
    private final GlassButton moreBtn;
    private final BoardView boardView;
    private final LinearLayout editorCard;
    private final EditText editText;
    private final TextView saveBtn;
    private final TextView linkBtn;
    private final TextView duplicateBtn;
    private final TextView deleteBtn;
    private final TextView hintTv;
    private final FrameLayout[] colorRings = new FrameLayout[ExtrasKit.CANVAS_COLOR_KEYS.length];
    private final View[] colorFills = new View[ExtrasKit.CANVAS_COLOR_KEYS.length];

    private long boardId = 0;
    private String boardName = "";
    private long editingId = 0;
    private String editColor = "";
    private int insetTop = 0;
    private int insetBottom = 0;
    private boolean busy = false;
    public String lastError = "";

    public BoardScreen(Context c, Host host) {
        super(c);
        this.host = host;
        setClickable(true);
        setBackgroundColor(0xFF070A12);

        boardView = new BoardView(c);
        boardView.setListener(this);
        addView(boardView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ------------------------------------------------------------ barra
        header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dpi(10), Ui.dpi(8), Ui.dpi(10), Ui.dpi(8));
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(0xF20A0E18);
        hbg.setStroke(Math.max(1, Ui.dpi(1f)), 0x1FFFFFFF);
        header.setBackground(hbg);

        backBtn = new GlassButton(c, R.drawable.ic_chevron_left, Ui.INK, 40f);
        backBtn.setContentDescription("Fechar quadro");
        Ui.bindClick(backBtn, new Runnable() {
            @Override
            public void run() {
                host.closeBoard(BoardScreen.this);
            }
        });
        header.addView(backBtn);

        titleTv = new TextView(c);
        titleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(16.5f));
        titleTv.setTextColor(Ui.INK);
        titleTv.setTypeface(Ui.font(Ui.BOLD));
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(10);
        tlp.rightMargin = Ui.dpi(8);
        header.addView(titleTv, tlp);

        addBtn = ExtrasKit.pill(c, "+ Bloco", Ui.VIOLET, true, new Runnable() {
            @Override
            public void run() {
                createNode();
            }
        });
        header.addView(addBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        moreBtn = new GlassButton(c, R.drawable.ic_more_dots, Ui.INK, 40f);
        moreBtn.setContentDescription("Opções do quadro");
        Ui.bindClick(moreBtn, new Runnable() {
            @Override
            public void run() {
                openMenu();
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dpi(4);
        header.addView(moreBtn, mlp);

        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        addView(header, hlp);

        // ------------------------------------------------------------ editor flutuante
        editorCard = new LinearLayout(c);
        editorCard.setOrientation(LinearLayout.VERTICAL);
        editorCard.setBackground(Ui.roundRect(20f, 0xF4161D2E, 0x48FFFFFF, 1f));
        editorCard.setElevation(Ui.dp(16f));
        editorCard.setClickable(true);
        int ep = Ui.dpi(14);
        editorCard.setPadding(ep, Ui.dpi(12), ep, ep);
        editorCard.setVisibility(View.GONE);

        LinearLayout topRow = new LinearLayout(c);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView cap = ExtrasKit.label(c, "Bloco flutuante");
        topRow.addView(cap, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        GlassButton closeX = new GlassButton(c, R.drawable.ic_close, Ui.INK2, 32f);
        closeX.setContentDescription("Fechar editor do bloco");
        Ui.bindClick(closeX, new Runnable() {
            @Override
            public void run() {
                closeEditor();
            }
        });
        topRow.addView(closeX);
        editorCard.addView(topRow);

        editText = ExtrasKit.area(c, "Digite o texto do bloco…", 3);
        editText.setMaxLines(6);
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        etlp.topMargin = Ui.dpi(8);
        editorCard.addView(editText, etlp);

        // paleta de cores
        LinearLayout palette = new LinearLayout(c);
        palette.setOrientation(LinearLayout.HORIZONTAL);
        palette.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < ExtrasKit.CANVAS_COLOR_KEYS.length; i++) {
            final String key = ExtrasKit.CANVAS_COLOR_KEYS[i];
            FrameLayout ring = new FrameLayout(c);
            View fill = new View(c);
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(Ui.dpi(20f), Ui.dpi(20f), Gravity.CENTER);
            ring.addView(fill, flp);
            ring.setClickable(true);
            ring.setFocusable(true);
            ring.setContentDescription("Cor " + (key.isEmpty() ? "padrão" : key));
            Ui.bindClick(ring, new Runnable() {
                @Override
                public void run() {
                    pickColor(key);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.dpi(32f), Ui.dpi(32f));
            if (i > 0) {
                rlp.leftMargin = Ui.dpi(3);
            }
            palette.addView(ring, rlp);
            colorRings[i] = ring;
            colorFills[i] = fill;
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dpi(8);
        editorCard.addView(palette, plp);

        saveBtn = ExtrasKit.pill(c, "Salvar bloco", Ui.CYAN, true, new Runnable() {
            @Override
            public void run() {
                saveEditor();
            }
        });
        saveBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(14f));
        saveBtn.setPadding(Ui.dpi(14), Ui.dpi(12), Ui.dpi(14), Ui.dpi(12));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(10);
        editorCard.addView(saveBtn, slp);

        LinearLayout ops = new LinearLayout(c);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setGravity(Gravity.CENTER_VERTICAL);
        linkBtn = ExtrasKit.pill(c, "Ligar", Ui.CYAN, false, new Runnable() {
            @Override
            public void run() {
                startLink();
            }
        });
        duplicateBtn = ExtrasKit.pill(c, "Duplicar", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                duplicateNode();
            }
        });
        deleteBtn = ExtrasKit.dangerPill(c, "Excluir", new Runnable() {
            @Override
            public void run() {
                deleteNode();
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ops.addView(linkBtn, olp);
        LinearLayout.LayoutParams olp2 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        olp2.leftMargin = Ui.dpi(6);
        ops.addView(duplicateBtn, olp2);
        LinearLayout.LayoutParams olp3 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        olp3.leftMargin = Ui.dpi(6);
        ops.addView(deleteBtn, olp3);
        LinearLayout.LayoutParams olpt = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        olpt.topMargin = Ui.dpi(8);
        editorCard.addView(ops, olpt);

        FrameLayout.LayoutParams eclp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        eclp.leftMargin = Ui.dpi(10);
        eclp.rightMargin = Ui.dpi(10);
        addView(editorCard, eclp);

        hintTv = new TextView(c);
        hintTv.setText("arraste para mover · pinça para zoom · toque num bloco para editar · toque numa seta para removê-la");
        hintTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(11f));
        hintTv.setTextColor(Ui.INK3);
        hintTv.setTypeface(Ui.font(Ui.MONO));
        hintTv.setGravity(Gravity.CENTER);
        hintTv.setPadding(Ui.dpi(14), 0, Ui.dpi(14), 0);
        FrameLayout.LayoutParams htlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        addView(hintTv, htlp);

        updateColorDots();
        applyInsets(host.topInset(), host.bottomInset(), host.imeInset());
    }

    // ------------------------------------------------------------------ abertura e insets

    public boolean open(long id) {
        JSONObject r = host.call("canvas.get", NativeCore.obj("id", id));
        if (!r.optBoolean("ok", false)) {
            lastError = r.optString("error", "erro");
            return false;
        }
        JSONObject board = r.optJSONObject("board");
        if (board == null) {
            lastError = "quadro não encontrado";
            return false;
        }
        boardId = board.optLong("id", id);
        boardName = board.optString("name", "Quadro");
        titleTv.setText(boardName);
        boardView.load(board.optJSONArray("nodes"), board.optJSONArray("edges"));
        return true;
    }

    public void applyInsets(int top, int bottom, int ime) {
        insetTop = top;
        insetBottom = bottom;
        header.setPadding(Ui.dpi(10), top + Ui.dpi(8), Ui.dpi(10), Ui.dpi(8));
        boardView.setInsets(top + Ui.dpi(HEADER_DP), bottom);
        FrameLayout.LayoutParams eclp = (FrameLayout.LayoutParams) editorCard.getLayoutParams();
        eclp.topMargin = top + Ui.dpi(HEADER_DP) + Ui.dpi(8);
        editorCard.setLayoutParams(eclp);
        FrameLayout.LayoutParams htlp = (FrameLayout.LayoutParams) hintTv.getLayoutParams();
        htlp.bottomMargin = bottom + Ui.dpi(10);
        hintTv.setLayoutParams(htlp);
        if (ime > 0) {
            hintTv.setVisibility(View.GONE);
        } else {
            hintTv.setVisibility(View.VISIBLE);
        }
    }

    /** Back físico: fecha editor, cancela ligação ou deixa a Activity fechar o quadro. */
    public boolean handleBack() {
        if (editorCard.getVisibility() == View.VISIBLE) {
            closeEditor();
            return true;
        }
        if (boardView.isLinkMode()) {
            boardView.setLinkMode(false, 0);
            host.snack("Ligação cancelada.", null, null);
            return true;
        }
        return false;
    }

    private void reloadBoard() {
        JSONObject r = host.call("canvas.get", NativeCore.obj("id", boardId));
        if (!r.optBoolean("ok", false)) {
            host.closeBoard(this);
            return;
        }
        JSONObject board = r.optJSONObject("board");
        if (board == null) {
            host.closeBoard(this);
            return;
        }
        boardName = board.optString("name", boardName);
        titleTv.setText(boardName);
        boardView.load(board.optJSONArray("nodes"), board.optJSONArray("edges"));
    }

    // ------------------------------------------------------------------ BoardView.Listener

    @Override
    public void onNodeTap(long id) {
        if (boardView.isLinkMode()) {
            if (id == boardView.linkFrom()) {
                host.snack("Escolha outro bloco para ligar.", null, null);
                return;
            }
            final long from = boardView.linkFrom();
            boardView.setLinkMode(false, 0);
            JSONObject r = host.call("canvas.edge.add", NativeCore.obj(
                    "board_id", boardId, "from", from, "to", id, "now", System.currentTimeMillis()));
            if (!r.optBoolean("ok", false)) {
                host.snack("Não foi possível ligar: " + r.optString("error", "erro"), null, null);
                return;
            }
            JSONObject ej = r.optJSONObject("edge");
            if (ej != null) {
                boardView.putEdge(BoardView.edgeFrom(ej));
            }
            boardView.select(id);
            host.snack(r.optBoolean("created", true) ? "Blocos ligados." : "Esses blocos já estavam ligados.",
                    null, null);
            return;
        }
        openEditor(id);
    }

    @Override
    public void onEdgeTap(long edgeId) {
        if (boardView.isLinkMode()) {
            return;
        }
        deleteEdge(edgeId);
    }

    @Override
    public void onNodeMoved(long id, float x, float y) {
        JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                "board_id", boardId, "id", id, "x", (double) x, "y", (double) y,
                "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível salvar a posição: " + r.optString("error", "erro"), null, null);
            reloadBoard();
            return;
        }
        JSONObject nj = r.optJSONObject("node");
        if (nj != null) {
            boardView.putNode(BoardView.nodeFrom(nj));
        }
    }

    @Override
    public void onBlankTap() {
        if (boardView.isLinkMode()) {
            boardView.setLinkMode(false, 0);
            host.snack("Ligação cancelada.", null, null);
            return;
        }
        if (editorCard.getVisibility() == View.VISIBLE) {
            closeEditor();
        }
    }

    // ------------------------------------------------------------------ editor flutuante

    private void openEditor(long id) {
        BoardView.Node n = boardView.findNode(id);
        if (n == null) {
            return;
        }
        editingId = id;
        editColor = n.color == null ? "" : n.color;
        editText.setText(n.text == null ? "" : n.text);
        editText.setSelection(editText.getText().length());
        updateColorDots();
        boardView.select(id);
        editorCard.setVisibility(View.VISIBLE);
        editText.requestFocus();
        showIme();
    }

    private void closeEditor() {
        editingId = 0;
        editorCard.setVisibility(View.GONE);
        hideIme();
        boardView.select(0);
    }

    private void showIme() {
        try {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT);
            }
        } catch (Throwable ignored) {
        }
    }

    private void hideIme() {
        try {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(editText.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateColorDots() {
        for (int i = 0; i < ExtrasKit.CANVAS_COLOR_KEYS.length; i++) {
            String key = ExtrasKit.CANVAS_COLOR_KEYS[i];
            boolean selected = key.equals(editColor);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            if (selected) {
                ring.setColor(0x00000000);
                ring.setStroke(Math.max(1, Ui.dpi(2f)), 0xFFFFFFFF);
            } else {
                ring.setColor(0x00000000);
                ring.setStroke(0, 0x00000000);
            }
            colorRings[i].setBackground(ring);

            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            int col = ExtrasKit.colorOf(key);
            if (col == 0) {
                fill.setColor(0xFF1B2233);
                fill.setStroke(Math.max(1, Ui.dpi(1.4f)), 0x88FFFFFF);
            } else {
                fill.setColor(col);
            }
            colorFills[i].setBackground(fill);
        }
    }

    private void pickColor(String key) {
        if (editingId == 0 || key.equals(editColor)) {
            return;
        }
        JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                "board_id", boardId, "id", editingId, "color", key, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível pintar o bloco: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONObject nj = r.optJSONObject("node");
        if (nj != null) {
            boardView.putNode(BoardView.nodeFrom(nj));
        }
        editColor = key;
        boardView.select(editingId);
        updateColorDots();
    }

    private void saveEditor() {
        if (editingId == 0) {
            return;
        }
        long id = editingId;
        String txt = editText.getText().toString();
        JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                "board_id", boardId, "id", id, "text", txt, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível salvar o bloco: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONObject nj = r.optJSONObject("node");
        if (nj != null) {
            boardView.putNode(BoardView.nodeFrom(nj));
        }
        closeEditor();
    }

    /** Salva o texto digitado (se mudou) e só então executa a próxima ação. */
    private void commitTextThen(Runnable next) {
        if (editingId == 0) {
            if (next != null) {
                next.run();
            }
            return;
        }
        long id = editingId;
        String txt = editText.getText().toString();
        BoardView.Node cur = boardView.findNode(id);
        if (cur != null && txt.equals(cur.text)) {
            if (next != null) {
                next.run();
            }
            return;
        }
        JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                "board_id", boardId, "id", id, "text", txt, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível salvar o bloco: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONObject nj = r.optJSONObject("node");
        if (nj != null) {
            boardView.putNode(BoardView.nodeFrom(nj));
        }
        if (next != null) {
            next.run();
        }
    }

    private void startLink() {
        final long id = editingId;
        if (id == 0) {
            return;
        }
        commitTextThen(new Runnable() {
            @Override
            public void run() {
                closeEditor();
                boardView.setLinkMode(true, id);
                host.snack("Toque no bloco de destino. Toque no vazio para cancelar.", null, null);
            }
        });
    }

    private void duplicateNode() {
        final long id = editingId;
        if (id == 0) {
            return;
        }
        commitTextThen(new Runnable() {
            @Override
            public void run() {
                BoardView.Node src = boardView.findNode(id);
                if (src == null) {
                    return;
                }
                JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                        "board_id", boardId,
                        "x", (double) (src.x + 26f),
                        "y", (double) (src.y + 26f),
                        "w", (double) src.w,
                        "h", (double) src.h,
                        "text", src.text == null ? "" : src.text,
                        "color", src.color == null ? "" : src.color,
                        "now", System.currentTimeMillis()));
                if (!r.optBoolean("ok", false)) {
                    host.snack("Não foi possível duplicar: " + r.optString("error", "erro"), null, null);
                    return;
                }
                JSONObject nj = r.optJSONObject("node");
                if (nj != null) {
                    BoardView.Node nn = BoardView.nodeFrom(nj);
                    boardView.putNode(nn);
                    openEditor(nn.id);
                }
            }
        });
    }

    private void deleteNode() {
        final long id = editingId;
        if (id == 0) {
            return;
        }
        closeEditor();
        JSONObject r = host.call("canvas.node.delete", NativeCore.obj(
                "board_id", boardId, "id", id, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível excluir o bloco: " + r.optString("error", "erro"), null, null);
            return;
        }
        final JSONObject nodeJson = r.optJSONObject("node");
        final JSONArray edgesJson = r.optJSONArray("edges");
        boardView.removeNodeLocal(id);
        host.snack("Bloco excluído.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                if (nodeJson == null) {
                    return;
                }
                JSONObject rr = host.call("canvas.node.restore", NativeCore.obj(
                        "board_id", boardId,
                        "node", nodeJson,
                        "edges", edgesJson == null ? new JSONArray() : edgesJson,
                        "now", System.currentTimeMillis()));
                if (!rr.optBoolean("ok", false)) {
                    host.snack("Não foi possível desfazer: " + rr.optString("error", "erro"), null, null);
                    return;
                }
                reloadBoard();
            }
        });
    }

    private void createNode() {
        if (busy) {
            return;
        }
        busy = true;
        try {
            if (editorCard.getVisibility() == View.VISIBLE && editingId != 0) {
                closeEditor();
            }
            float[] c = boardView.worldCenter();
            float x = c[0] - 100f + (float) ((Math.random() - 0.5) * 60.0);
            float y = c[1] - 55f + (float) ((Math.random() - 0.5) * 44.0);
            JSONObject r = host.call("canvas.node.save", NativeCore.obj(
                    "board_id", boardId,
                    "x", (double) x, "y", (double) y,
                    "w", 200.0, "h", 110.0,
                    "text", "", "color", "",
                    "now", System.currentTimeMillis()));
            if (!r.optBoolean("ok", false)) {
                host.snack("Não foi possível criar o bloco: " + r.optString("error", "erro"), null, null);
                return;
            }
            JSONObject nj = r.optJSONObject("node");
            if (nj != null) {
                BoardView.Node n = BoardView.nodeFrom(nj);
                boardView.putNode(n);
                openEditor(n.id);
            }
        } finally {
            busy = false;
        }
    }

    private void deleteEdge(final long edgeId) {
        JSONObject r = host.call("canvas.edge.delete", NativeCore.obj(
                "board_id", boardId, "id", edgeId, "now", System.currentTimeMillis()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível remover a ligação: " + r.optString("error", "erro"), null, null);
            return;
        }
        final JSONObject ej = r.optJSONObject("edge");
        boardView.removeEdgeLocal(edgeId);
        if (ej == null) {
            return;
        }
        host.snack("Ligação removida.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                JSONObject rr = host.call("canvas.edge.restore", NativeCore.obj(
                        "board_id", boardId, "edge", ej, "now", System.currentTimeMillis()));
                if (!rr.optBoolean("ok", false)) {
                    host.snack("Não foi possível desfazer: " + rr.optString("error", "erro"), null, null);
                    return;
                }
                JSONObject re = rr.optJSONObject("edge");
                if (re != null) {
                    boardView.putEdge(BoardView.edgeFrom(re));
                }
            }
        });
    }

    // ------------------------------------------------------------------ menu do quadro

    private void openMenu() {
        Sheets.actions(getContext(), "Quadro", boardName,
                Sheets.act("Renomear", R.drawable.ic_edit, Ui.CYAN, new Runnable() {
                    @Override
                    public void run() {
                        renameBoard();
                    }
                }),
                Sheets.act("Enquadrar blocos", R.drawable.ic_canvas, Ui.VIOLET, new Runnable() {
                    @Override
                    public void run() {
                        boardView.fit();
                    }
                }),
                Sheets.danger("Excluir quadro", R.drawable.ic_trash, new Runnable() {
                    @Override
                    public void run() {
                        confirmDeleteBoard();
                    }
                }));
    }

    private void renameBoard() {
        Sheets.prompt(getContext(), "Renomear quadro", null, "Nome do quadro", boardName, 60, "Salvar",
                new Sheets.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = text == null ? "" : text.trim();
                        if (name.isEmpty()) {
                            host.snack("Dê um nome ao quadro.", null, null);
                            return;
                        }
                        JSONObject r = host.call("canvas.save", NativeCore.obj(
                                "now", System.currentTimeMillis(), "id", boardId, "name", name));
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível renomear: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        JSONObject card = r.optJSONObject("card");
                        boardName = card == null ? name : card.optString("name", name);
                        titleTv.setText(boardName);
                    }
                });
    }

    private void confirmDeleteBoard() {
        Sheets.confirm(getContext(), "Excluir quadro",
                "“" + boardName + "” e todas as ligações serão apagados. Dá para desfazer logo depois.",
                "Excluir", true, new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r = host.call("canvas.delete", NativeCore.obj(
                                "id", boardId, "now", System.currentTimeMillis(), "today", Ui.today()));
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        final JSONObject board = r.optJSONObject("board");
                        host.closeBoard(BoardScreen.this);
                        if (board == null) {
                            return;
                        }
                        host.snack("Quadro excluído.", "DESFAZER", new Runnable() {
                            @Override
                            public void run() {
                                JSONObject rr = host.call("canvas.restore", NativeCore.obj("board", board));
                                if (!rr.optBoolean("ok", false)) {
                                    host.snack("Não foi possível desfazer: " + rr.optString("error", "erro"),
                                            null, null);
                                    return;
                                }
                                final long newId = rr.optLong("id", 0);
                                host.refreshAll();
                                if (newId > 0) {
                                    host.snack("Quadro restaurado.", "ABRIR", new Runnable() {
                                        @Override
                                        public void run() {
                                            host.openBoard(newId);
                                        }
                                    });
                                }
                            }
                        });
                    }
                });
    }
}
