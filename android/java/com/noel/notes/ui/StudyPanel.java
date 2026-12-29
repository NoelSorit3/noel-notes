package com.noel.notes.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;

/**
 * Estudos: baralhos de flashcards com repetição espaçada. O núcleo Rust decide intervalos,
 * vencimentos e estatísticas; aqui ficam lista de baralhos, detalhe, formulário de cartão,
 * sessão de revisão (errei/difícil/bom/fácil) e o resumo final.
 */
public final class StudyPanel implements ExtrasPanel {

    private static final int SCREEN_LIST = 0;
    private static final int SCREEN_DECK = 1;
    private static final int SCREEN_FORM = 2;
    private static final int SCREEN_SESSION = 3;
    private static final int SCREEN_SUMMARY = 4;
    private static final int SESSION_LIMIT = 30;

    private final Context ctx;
    private final SideDrawer.Host host;
    private final ScrollView scroll;
    private final LinearLayout col;
    private final Fx3D.Roll roll;

    private int screen = SCREEN_LIST;
    private long deckId = 0;
    private String deckName = "";
    private JSONObject deckJson;
    private JSONArray cardsJson;
    private long editingCardId = 0;
    private EditText frontEt;
    private EditText backEt;

    private final ArrayList<JSONObject> queue = new ArrayList<JSONObject>();
    private final HashSet<Long> requeued = new HashSet<Long>();
    private int idx = 0;
    private boolean revealed = false;
    private int sReviewed = 0, sAgain = 0, sHard = 0, sGood = 0, sEasy = 0;
    private long sessionDeckId = 0;
    private String sessionDeckName = "";
    private boolean sessionActive = false;

    public StudyPanel(Context ctx, SideDrawer.Host host) {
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
        showList();
    }

    @Override
    public void onHide() {
        if (sessionActive) {
            finishSessionQuietly();
        }
    }

    @Override
    public boolean onBack() {
        switch (screen) {
            case SCREEN_SESSION:
                finishSession(true, false);
                return true;
            case SCREEN_FORM:
            case SCREEN_SUMMARY:
                showDeck(deckId > 0 ? deckId : sessionDeckId);
                return true;
            case SCREEN_DECK:
                sessionActive = false;
                showList();
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ utilitários

    private void resetCol() {
        col.removeAllViews();
    }

    private static LinearLayout.LayoutParams top(float dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(dp);
        return lp;
    }

    private static LinearLayout.LayoutParams weighted(float weight, float topDp, float leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        lp.topMargin = Ui.dpi(topDp);
        lp.leftMargin = Ui.dpi(leftDp);
        return lp;
    }

    private void scrollTop() {
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, 0);
            }
        });
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                View f = scroll.findFocus();
                if (f != null) {
                    imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private View statTile(String value, String label, int color) {
        LinearLayout t = ExtrasKit.column(ctx);
        t.setBackground(Ui.roundRect(15f, 0x12FFFFFF, 0x1FFFFFFF, 1f));
        t.setPadding(Ui.dpi(8), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = ExtrasKit.mono(ctx, value, 20f, color);
        v.setTextIsSelectable(false);
        v.setTypeface(Ui.font(Ui.BOLD));
        v.setSingleLine(true);
        t.addView(v);
        TextView l = ExtrasKit.label(ctx, label);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        l.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(10.6f));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dpi(3);
        t.addView(l, llp);
        return t;
    }

    private static String statusLabel(String status) {
        switch (status) {
            case "new":
                return "novo";
            case "learning":
                return "aprendendo";
            case "young":
                return "jovem";
            case "mature":
                return "maduro";
            case "suspended":
                return "suspenso";
            default:
                return status == null ? "" : status;
        }
    }

    private static int statusColor(String status) {
        switch (status) {
            case "new":
                return Ui.CYAN;
            case "learning":
                return Ui.AMBER;
            case "young":
                return Ui.VIOLET;
            case "mature":
                return Ui.PINK;
            default:
                return Ui.INK3;
        }
    }

    private static String dueText(JSONObject c) {
        if (c.optBoolean("suspended", false)) {
            return "suspenso";
        }
        if (c.optBoolean("is_new", false)) {
            return "pronto para estudar";
        }
        int d = c.optInt("due_in", 0);
        if (d < 0) {
            int late = -d;
            return late == 1 ? "atrasado 1 dia" : "atrasado " + late + " dias";
        }
        if (d == 0) {
            return "vence hoje";
        }
        return d == 1 ? "vence amanhã" : "vence em " + d + " dias";
    }

    private static String dueLine(JSONObject deck) {
        int cards = deck.optInt("cards", 0);
        int due = deck.optInt("due", 0);
        String s = cards + (cards == 1 ? " cartão" : " cartões");
        s += due > 0 ? " · " + due + (due == 1 ? " para revisar hoje" : " para revisar hoje")
                : " · em dia";
        return s;
    }

    // ------------------------------------------------------------------ lista

    private void showList() {
        screen = SCREEN_LIST;
        resetCol();
        int today = Ui.today();
        JSONObject r = host.call("study.list", NativeCore.obj("today", today));
        if (!r.optBoolean("ok", false)) {
            col.addView(ExtrasKit.empty(ctx, "Estudos indisponível",
                    r.optString("error", "não foi possível carregar os baralhos")));
            return;
        }
        JSONObject summary = r.optJSONObject("summary");
        JSONArray decks = r.optJSONArray("decks");
        int nDecks = decks == null ? 0 : decks.length();
        int totalCards = summary == null ? 0 : summary.optInt("cards", 0);
        int reviewsToday = summary == null ? 0 : summary.optInt("reviews_today", 0);

        if (summary != null && (totalCards > 0 || reviewsToday > 0 || summary.optInt("days_studied", 0) > 0)) {
            addSummaryCard(summary);
        }

        if (nDecks == 0) {
            LinearLayout empty = ExtrasKit.empty(ctx, "Nenhum baralho ainda",
                    "Crie um baralho, adicione cartões com frente e verso e estude quando quiser. "
                            + "O núcleo agenda cada cartão pelo seu desempenho (errei, difícil, bom, fácil).");
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dpi(14);
            col.addView(empty, elp);
        }

        GradientButton newBtn = new GradientButton(ctx, "Novo baralho");
        newBtn.setColors(Ui.PINK, Ui.VIOLET);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                promptDeck(null);
            }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        nlp.topMargin = Ui.dpi(nDecks == 0 ? 8 : 14);
        col.addView(newBtn, nlp);

        if (decks != null) {
            for (int i = 0; i < decks.length(); i++) {
                final JSONObject d = decks.optJSONObject(i);
                if (d == null) {
                    continue;
                }
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                dlp.topMargin = Ui.dpi(12);
                col.addView(deckCard(d), dlp);
            }
        }
        scrollTop();
    }

    private void addSummaryCard(JSONObject sum) {
        LinearLayout card = ExtrasKit.card(ctx);
        TextView head = ExtrasKit.title(ctx, "Hoje", 16.5f);
        card.addView(head);

        int due = sum.optInt("due", 0);
        int reviewsToday = sum.optInt("reviews_today", 0);
        int streak = sum.optInt("streak", 0);
        LinearLayout tiles = ExtrasKit.row(ctx);
        tiles.setGravity(Gravity.TOP);
        tiles.addView(statTile(String.valueOf(due), due == 1 ? "para revisar" : "para revisar",
                due > 0 ? Ui.PINK : Ui.INK2), weighted(1f, 0f, 0f));
        tiles.addView(statTile(String.valueOf(reviewsToday), "respondidas hoje",
                reviewsToday > 0 ? Ui.CYAN : Ui.INK2), weighted(1f, 0f, 6f));
        tiles.addView(statTile(String.valueOf(streak), streak == 1 ? "dia em sequência" : "dias em sequência",
                streak > 0 ? Ui.AMBER : Ui.INK2), weighted(1f, 0f, 6f));
        card.addView(tiles, top(10));

        JSONArray week = sum.optJSONArray("week");
        if (week != null && week.length() > 0) {
            int max = 0;
            for (int i = 0; i < week.length(); i++) {
                JSONObject w = week.optJSONObject(i);
                if (w != null) {
                    max = Math.max(max, w.optInt("reviews", 0));
                }
            }
            LinearLayout bars = new LinearLayout(ctx);
            bars.setOrientation(LinearLayout.HORIZONTAL);
            bars.setGravity(Gravity.BOTTOM);
            int today = sum.optInt("today", Ui.today());
            for (int i = 0; i < week.length(); i++) {
                JSONObject w = week.optJSONObject(i);
                int day = w == null ? today : w.optInt("day", today);
                int rev = w == null ? 0 : w.optInt("reviews", 0);
                boolean isToday = day == today;

                LinearLayout column = ExtrasKit.column(ctx);
                column.setGravity(Gravity.CENTER_HORIZONTAL);

                TextView count = ExtrasKit.mono(ctx, rev > 0 ? String.valueOf(rev) : "", 10.5f,
                        isToday ? Ui.PINK : Ui.INK2);
                count.setTextIsSelectable(false);
                count.setSingleLine(true);
                count.setGravity(Gravity.CENTER);
                column.addView(count);

                View bar = new View(ctx);
                float hDp;
                if (rev <= 0 || max <= 0) {
                    hDp = 5f;
                } else {
                    hDp = 8f + 34f * ((float) rev / (float) max);
                }
                bar.setBackground(Ui.roundRect(6f,
                        rev <= 0 ? 0x22FFFFFF : (isToday ? Ui.PINK : Ui.alpha(Ui.VIOLET, 0.72f)),
                        0, 0f));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dpi(16), Ui.dpi(hDp));
                blp.topMargin = Ui.dpi(4);
                column.addView(bar, blp);

                int wd = LocalDate.ofEpochDay(day).getDayOfWeek().getValue() % 7;
                TextView dl = ExtrasKit.mono(ctx, Ui.WEEKDAYS_SHORT[wd], 10.5f,
                        isToday ? Ui.INK : Ui.INK3);
                dl.setTextIsSelectable(false);
                dl.setSingleLine(true);
                LinearLayout.LayoutParams dllp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                dllp.topMargin = Ui.dpi(4);
                column.addView(dl, dllp);

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                bars.addView(column, clp);
            }
            card.addView(bars, top(12));
            TextView weekCap = ExtrasKit.label(ctx, "Últimos 7 dias · revisões por dia");
            card.addView(weekCap, top(8));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(4);
        col.addView(card, lp);
    }

    private View deckCard(final JSONObject d) {
        final long id = d.optLong("id", 0);
        final String name = d.optString("name", "Baralho");
        int due = d.optInt("due", 0);
        JSONObject counts = d.optJSONObject("counts");

        LinearLayout card = ExtrasKit.card(ctx);
        LinearLayout head = ExtrasKit.row(ctx);

        LinearLayout body = ExtrasKit.row(ctx);
        body.addView(ExtrasKit.iconBox(ctx, R.drawable.ic_study, Ui.PINK, 44f));
        LinearLayout texts = ExtrasKit.column(ctx);
        TextView title = ExtrasKit.title(ctx, name, 16.2f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        TextView sub = new TextView(ctx);
        sub.setText(dueLine(d));
        Ui.tf(sub, 12.6f, due > 0 ? Ui.PINK : Ui.INK2, Ui.REGULAR);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(3);
        texts.addView(sub, slp);
        if (counts != null) {
            TextView detail = ExtrasKit.mono(ctx, "novos " + counts.optInt("new", 0)
                    + " · aprendendo " + counts.optInt("learning", 0)
                    + " · jovens " + counts.optInt("young", 0)
                    + " · maduros " + counts.optInt("mature", 0), 11f, Ui.INK3);
            detail.setTextIsSelectable(false);
            detail.setSingleLine(true);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Ui.dpi(4);
            texts.addView(detail, dlp);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        blp.leftMargin = Ui.dpi(11);
        body.addView(texts, blp);
        body.setBackground(Ui.selectable(ctx));
        Ui.bindClick(body, new Runnable() {
            @Override
            public void run() {
                showDeck(id);
            }
        });
        head.addView(body, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        GlassButton more = new GlassButton(ctx, R.drawable.ic_more_dots, Ui.INK2, 34f);
        more.setContentDescription("Opções do baralho");
        Ui.bindClick(more, new Runnable() {
            @Override
            public void run() {
                deckMenu(d);
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dpi(6);
        head.addView(more, mlp);
        card.addView(head);

        LinearLayout actions = ExtrasKit.row(ctx);
        TextView study = ExtrasKit.pill(ctx, due > 0 ? "Estudar · " + due : "Nada vencido hoje",
                Ui.PINK, due > 0, new Runnable() {
                    @Override
                    public void run() {
                        startSession(id);
                    }
                });
        study.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.6f));
        study.setPadding(Ui.dpi(8), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
        if (due <= 0) {
            study.setClickable(false);
            study.setAlpha(0.6f);
        }
        actions.addView(study, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView open = ExtrasKit.pill(ctx, "Abrir", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                showDeck(id);
            }
        });
        open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.6f));
        open.setPadding(Ui.dpi(8), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
        actions.addView(open, weighted(0.62f, 0f, 6f));
        card.addView(actions, top(12));
        return card;
    }

    private void deckMenu(final JSONObject d) {
        final String name = d.optString("name", "Baralho");
        Sheets.actions(ctx, name, dueLine(d),
                Sheets.act("Renomear", R.drawable.ic_edit, Ui.CYAN, new Runnable() {
                    @Override
                    public void run() {
                        promptDeck(d);
                    }
                }),
                Sheets.act("Abrir", R.drawable.ic_study, Ui.PINK, new Runnable() {
                    @Override
                    public void run() {
                        showDeck(d.optLong("id", 0));
                    }
                }),
                Sheets.danger("Excluir baralho", R.drawable.ic_trash, new Runnable() {
                    @Override
                    public void run() {
                        confirmDeleteDeck(d, false);
                    }
                }));
    }

    private void promptDeck(final JSONObject existing) {
        final boolean creating = existing == null;
        final long id = existing == null ? 0 : existing.optLong("id", 0);
        String cur = existing == null ? "" : existing.optString("name", "");
        Sheets.prompt(ctx, creating ? "Novo baralho" : "Renomear baralho", null,
                "Nome do baralho", cur, 60, creating ? "Criar" : "Salvar",
                new Sheets.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = text == null ? "" : text.trim();
                        if (name.isEmpty()) {
                            host.snack("Dê um nome ao baralho.", null, null);
                            return;
                        }
                        long now = System.currentTimeMillis();
                        JSONObject args = creating
                                ? NativeCore.obj("now", now, "name", name, "today", Ui.today())
                                : NativeCore.obj("now", now, "id", id, "name", name, "today", Ui.today());
                        JSONObject r = host.call("study.deck.save", args);
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível salvar: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        long outId = r.optLong("id", id);
                        if (creating) {
                            host.snack("Baralho criado.", null, null);
                            showDeck(outId);
                        } else {
                            if (deckId == outId) {
                                deckName = name;
                                showDeck(outId);
                            } else {
                                showList();
                            }
                        }
                    }
                });
    }

    private void confirmDeleteDeck(final JSONObject d, final boolean fromDetail) {
        final long id = d.optLong("id", 0);
        final String name = d.optString("name", "Baralho");
        int cards = d.optInt("cards", 0);
        Sheets.confirm(ctx, "Excluir baralho",
                "“" + name + "” e seus " + cards + (cards == 1 ? " cartão" : " cartões")
                        + " serão apagados. Dá para desfazer logo depois.",
                "Excluir", true, new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r = host.call("study.deck.delete", NativeCore.obj("id", id));
                        if (!r.optBoolean("ok", false)) {
                            host.snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
                            return;
                        }
                        final JSONObject removed = r.optJSONObject("deck");
                        if (fromDetail) {
                            deckId = 0;
                            showList();
                        } else {
                            showList();
                        }
                        host.refreshAll();
                        if (removed == null) {
                            return;
                        }
                        host.snack("Baralho excluído.", "DESFAZER", new Runnable() {
                            @Override
                            public void run() {
                                JSONObject rr = host.call("study.deck.restore", NativeCore.obj(
                                        "deck", removed, "today", Ui.today()));
                                if (!rr.optBoolean("ok", false)) {
                                    host.snack("Não foi possível desfazer: " + rr.optString("error", "erro"),
                                            null, null);
                                    return;
                                }
                                showList();
                            }
                        });
                    }
                });
    }

    // ------------------------------------------------------------------ detalhe do baralho

    private void showDeck(long id) {
        screen = SCREEN_DECK;
        deckId = id;
        resetCol();
        JSONObject r = host.call("study.deck", NativeCore.obj("id", id, "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível abrir o baralho: " + r.optString("error", "erro"), null, null);
            showList();
            return;
        }
        deckJson = r.optJSONObject("deck");
        cardsJson = r.optJSONArray("cards");
        if (deckJson == null) {
            showList();
            return;
        }
        deckName = deckJson.optString("name", "Baralho");
        int due = deckJson.optInt("due", 0);
        int total = deckJson.optInt("cards", 0);
        JSONObject counts = deckJson.optJSONObject("counts");

        // cabeçalho do baralho
        LinearLayout headCard = ExtrasKit.card(ctx);
        TextView title = ExtrasKit.title(ctx, deckName, 18f);
        headCard.addView(title);
        TextView sub = new TextView(ctx);
        sub.setText(dueLine(deckJson));
        Ui.tf(sub, 13f, due > 0 ? Ui.PINK : Ui.INK2, Ui.REGULAR);
        headCard.addView(sub, top(5));

        if (counts != null) {
            LinearLayout tiles = ExtrasKit.row(ctx);
            tiles.setGravity(Gravity.TOP);
            tiles.addView(statTile(String.valueOf(counts.optInt("due", 0)), "vencidos",
                    due > 0 ? Ui.PINK : Ui.INK2), weighted(1f, 0f, 0f));
            tiles.addView(statTile(String.valueOf(counts.optInt("new", 0)), "novos", Ui.CYAN),
                    weighted(1f, 0f, 6f));
            tiles.addView(statTile(String.valueOf(counts.optInt("learning", 0)), "aprendendo", Ui.AMBER),
                    weighted(1f, 0f, 6f));
            tiles.addView(statTile(String.valueOf(counts.optInt("young", 0) + counts.optInt("mature", 0)),
                    "revisão", Ui.VIOLET), weighted(1f, 0f, 6f));
            headCard.addView(tiles, top(11));
        }

        GradientButton studyBtn = new GradientButton(ctx,
                due > 0 ? "Estudar " + due + (due == 1 ? " cartão" : " cartões") : "Nada vencido hoje");
        studyBtn.setColors(Ui.PINK, Ui.VIOLET);
        studyBtn.setEnabledState(due > 0);
        studyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSession(deckId);
            }
        });
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        sblp.topMargin = Ui.dpi(13);
        headCard.addView(studyBtn, sblp);

        LinearLayout ops = ExtrasKit.row(ctx);
        TextView addCard = ExtrasKit.pill(ctx, "Novo cartão", Ui.CYAN, true, new Runnable() {
            @Override
            public void run() {
                showForm(0, "", "");
            }
        });
        addCard.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.2f));
        addCard.setPadding(Ui.dpi(6), Ui.dpi(10), Ui.dpi(6), Ui.dpi(10));
        ops.addView(addCard, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView rename = ExtrasKit.pill(ctx, "Renomear", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                promptDeck(deckJson);
            }
        });
        rename.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.2f));
        rename.setPadding(Ui.dpi(6), Ui.dpi(10), Ui.dpi(6), Ui.dpi(10));
        ops.addView(rename, weighted(1f, 0f, 6f));

        final JSONObject deckSnap = deckJson;
        TextView del = ExtrasKit.dangerPill(ctx, "Excluir", new Runnable() {
            @Override
            public void run() {
                confirmDeleteDeck(deckSnap, true);
            }
        });
        del.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.2f));
        del.setPadding(Ui.dpi(6), Ui.dpi(10), Ui.dpi(6), Ui.dpi(10));
        ops.addView(del, weighted(0.86f, 0f, 6f));
        headCard.addView(ops, top(9));
        col.addView(headCard, top(4));

        // lista de cartões
        TextView listHead = ExtrasKit.label(ctx, "Cartões · " + total);
        LinearLayout.LayoutParams lhlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lhlp.topMargin = Ui.dpi(18);
        lhlp.leftMargin = Ui.dpi(2);
        col.addView(listHead, lhlp);

        if (cardsJson == null || cardsJson.length() == 0) {
            LinearLayout empty = ExtrasKit.empty(ctx, "Baralho vazio",
                    "Toque em “Novo cartão” e escreva a frente (pergunta) e o verso (resposta). "
                            + "Cartões novos ficam disponíveis na hora.");
            col.addView(empty, top(6));
        } else {
            for (int i = 0; i < cardsJson.length(); i++) {
                JSONObject c = cardsJson.optJSONObject(i);
                if (c == null) {
                    continue;
                }
                col.addView(cardRow(c), top(8));
            }
        }
        scrollTop();
    }

    private View cardRow(final JSONObject c) {
        final long cid = c.optLong("id", 0);
        final String front = c.optString("front", "");
        final String back = c.optString("back", "");
        String status = c.optString("status", "new");

        LinearLayout card = ExtrasKit.card(ctx);
        int p = Ui.dpi(12);
        card.setPadding(p, p, p, p);
        card.setBackground(Ui.roundRect(16f, 0x10FFFFFF, 0x1EFFFFFF, 1f));

        LinearLayout head = ExtrasKit.row(ctx);
        head.setGravity(Gravity.TOP);

        View dot = new View(ctx);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(statusColor(status));
        dot.setBackground(g);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dpi(8), Ui.dpi(8));
        dlp.topMargin = Ui.dpi(5);
        head.addView(dot, dlp);

        LinearLayout texts = ExtrasKit.column(ctx);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(10);
        TextView f = new TextView(ctx);
        f.setText(front);
        Ui.tf(f, 14.8f, Ui.INK, Ui.MEDIUM);
        f.setMaxLines(2);
        f.setEllipsize(TextUtils.TruncateAt.END);
        f.setLineSpacing(Ui.dp(2), 1f);
        texts.addView(f);
        if (!back.isEmpty()) {
            TextView b = new TextView(ctx);
            b.setText(back);
            Ui.tf(b, 12.8f, Ui.INK2, Ui.REGULAR);
            b.setMaxLines(2);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setLineSpacing(Ui.dp(2), 1f);
            texts.addView(b, top(4));
        }
        int reps = c.optInt("reps", 0);
        TextView meta = ExtrasKit.mono(ctx, statusLabel(status) + " · " + dueText(c)
                + (reps > 0 ? " · " + reps + (reps == 1 ? " revisão" : " revisões") : ""),
                11.2f, Ui.INK3);
        meta.setTextIsSelectable(false);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(5);
        texts.addView(meta, mlp);
        head.addView(texts, tlp);

        GlassButton more = new GlassButton(ctx, R.drawable.ic_more_dots, Ui.INK2, 30f);
        more.setContentDescription("Opções do cartão");
        Ui.bindClick(more, new Runnable() {
            @Override
            public void run() {
                cardMenu(c);
            }
        });
        LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp2.leftMargin = Ui.dpi(4);
        head.addView(more, mlp2);
        card.addView(head);

        Ui.bindClick(card, new Runnable() {
            @Override
            public void run() {
                showForm(cid, front, back);
            }
        });
        return card;
    }

    private void cardMenu(final JSONObject c) {
        final long cid = c.optLong("id", 0);
        String front = c.optString("front", "");
        Sheets.actions(ctx, front.length() > 60 ? front.substring(0, 60).trim() + "…" : front,
                statusLabel(c.optString("status", "new")) + " · " + dueText(c),
                Sheets.act("Editar", R.drawable.ic_edit, Ui.CYAN, new Runnable() {
                    @Override
                    public void run() {
                        showForm(cid, c.optString("front", ""), c.optString("back", ""));
                    }
                }),
                Sheets.act("Excluir cartão", R.drawable.ic_trash, Ui.INK2, new Runnable() {
                    @Override
                    public void run() {
                        confirmDeleteCard(c);
                    }
                }));
    }

    /** Exclusão de cartão com desfazer direto (sem sheet de confirmação: tem DESFAZER). */
    private void confirmDeleteCard(final JSONObject c) {
        final long cid = c.optLong("id", 0);
        long now = System.currentTimeMillis();
        JSONObject r = host.call("study.card.delete", NativeCore.obj(
                "id", cid, "now", now, "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
            return;
        }
        final JSONObject snap = r.optJSONObject("card");
        final long owner = r.optLong("deck_id", deckId);
        showDeck(owner);
        host.refreshAll();
        if (snap == null) {
            return;
        }
        host.snack("Cartão excluído.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                JSONObject rr = host.call("study.card.restore", NativeCore.obj(
                        "deck_id", owner, "card", snap, "today", Ui.today()));
                if (!rr.optBoolean("ok", false)) {
                    host.snack("Não foi possível desfazer: " + rr.optString("error", "erro"), null, null);
                    return;
                }
                if (screen == SCREEN_DECK) {
                    showDeck(owner);
                }
            }
        });
    }

    // ------------------------------------------------------------------ formulário de cartão

    private void showForm(long cardId, String front, String back) {
        screen = SCREEN_FORM;
        editingCardId = cardId;
        resetCol();
        hideKeyboard();

        TextView cap = ExtrasKit.label(ctx, (cardId > 0 ? "Editar cartão · " : "Novo cartão · ") + deckName);
        col.addView(cap);

        TextView titleTv = ExtrasKit.title(ctx, cardId > 0 ? "Editar cartão" : "Novo cartão", 19f);
        col.addView(titleTv, top(6));

        TextView fl = ExtrasKit.label(ctx, "Frente · pergunta");
        col.addView(fl, top(16));
        frontEt = ExtrasKit.area(ctx, "ex.: Qual é a fórmula da energia cinética?", 2);
        frontEt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        frontEt.setMaxLines(6);
        frontEt.setText(front == null ? "" : front);
        if (frontEt.getText().length() > 0) {
            frontEt.setSelection(frontEt.getText().length());
        }
        col.addView(frontEt, top(6));

        TextView bl = ExtrasKit.label(ctx, "Verso · resposta");
        col.addView(bl, top(14));
        backEt = ExtrasKit.area(ctx, "ex.: E = m·c²", 3);
        backEt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        backEt.setMaxLines(10);
        backEt.setText(back == null ? "" : back);
        if (backEt.getText().length() > 0) {
            backEt.setSelection(backEt.getText().length());
        }
        col.addView(backEt, top(6));

        GradientButton save = new GradientButton(ctx, cardId > 0 ? "Salvar alterações" : "Adicionar cartão");
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveForm();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        slp.topMargin = Ui.dpi(18);
        col.addView(save, slp);

        TextView cancel = ExtrasKit.pill(ctx, "Cancelar", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                hideKeyboard();
                showDeck(deckId);
            }
        });
        cancel.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(13f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dpi(9);
        col.addView(cancel, clp);
        scrollTop();
    }

    private void saveForm() {
        if (frontEt == null || backEt == null) {
            return;
        }
        String front = frontEt.getText().toString().trim();
        String back = backEt.getText().toString().trim();
        if (front.isEmpty()) {
            frontEt.requestFocus();
            host.snack("Escreva a frente do cartão.", null, null);
            return;
        }
        if (back.isEmpty()) {
            backEt.requestFocus();
            host.snack("Escreva a resposta do cartão.", null, null);
            return;
        }
        long now = System.currentTimeMillis();
        JSONObject args;
        if (editingCardId > 0) {
            args = NativeCore.obj("now", now, "deck_id", deckId, "id", editingCardId,
                    "front", front, "back", back, "today", Ui.today());
        } else {
            args = NativeCore.obj("now", now, "deck_id", deckId,
                    "front", front, "back", back, "today", Ui.today());
        }
        JSONObject r = host.call("study.card.save", args);
        if (!r.optBoolean("ok", false)) {
            host.snack(r.optString("error", "não foi possível salvar o cartão"), null, null);
            return;
        }
        hideKeyboard();
        editingCardId = 0;
        showDeck(deckId);
    }

    // ------------------------------------------------------------------ sessão

    private void startSession(long id) {
        deckId = id;
        JSONObject r = host.call("study.session.start", NativeCore.obj(
                "deck_id", id, "today", Ui.today(), "limit", SESSION_LIMIT));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível iniciar: " + r.optString("error", "erro"), null, null);
            return;
        }
        JSONArray cards = r.optJSONArray("cards");
        int total = r.optInt("total", cards == null ? 0 : cards.length());
        if (cards == null || total == 0) {
            host.snack("Nada para revisar neste baralho hoje.", null, null);
            showDeck(id);
            return;
        }
        queue.clear();
        requeued.clear();
        for (int i = 0; i < cards.length(); i++) {
            JSONObject c = cards.optJSONObject(i);
            if (c != null) {
                queue.add(c);
            }
        }
        idx = 0;
        revealed = false;
        sReviewed = 0;
        sAgain = 0;
        sHard = 0;
        sGood = 0;
        sEasy = 0;
        sessionDeckId = r.optLong("deck_id", id);
        sessionDeckName = r.optString("deck_name", deckName);
        sessionActive = true;
        screen = SCREEN_SESSION;
        renderSession();
    }

    private void renderSession() {
        if (!sessionActive || idx >= queue.size()) {
            return;
        }
        resetCol();
        JSONObject card = queue.get(idx);
        String front = card.optString("front", "");
        String back = card.optString("back", "");

        TextView cap = ExtrasKit.label(ctx, "Cartão " + (idx + 1) + " de " + queue.size()
                + " · " + sessionDeckName);
        cap.setSingleLine(true);
        cap.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(cap);

        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(Math.max(1, queue.size()));
        pb.setProgress(idx);
        pb.setProgressTintList(ColorStateList.valueOf(Ui.PINK));
        pb.setProgressBackgroundTintList(ColorStateList.valueOf(0x24FFFFFF));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(5));
        plp.topMargin = Ui.dpi(9);
        col.addView(pb, plp);

        // pergunta
        LinearLayout qCard = ExtrasKit.card(ctx);
        qCard.setPadding(Ui.dpi(16), Ui.dpi(14), Ui.dpi(16), Ui.dpi(16));
        qCard.addView(ExtrasKit.label(ctx, "Frente"));
        TextView q = new TextView(ctx);
        q.setText(front);
        Ui.tf(q, 19f, Ui.INK, Ui.MEDIUM);
        q.setLineSpacing(Ui.dp(4), 1f);
        q.setTextIsSelectable(true);
        qCard.addView(q, top(8));
        col.addView(qCard, top(12));

        if (!revealed) {
            GradientButton show = new GradientButton(ctx, "Mostrar resposta");
            show.setColors(Ui.PINK, Ui.VIOLET);
            show.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    revealed = true;
                    renderSession();
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
            blp.topMargin = Ui.dpi(16);
            col.addView(show, blp);
            return;
        }

        // resposta
        LinearLayout aCard = ExtrasKit.card(ctx);
        aCard.setPadding(Ui.dpi(16), Ui.dpi(14), Ui.dpi(16), Ui.dpi(16));
        aCard.setBackground(Ui.roundRect(18f, 0x14FFFFFF, 0x3AFFFFFF, 1f));
        aCard.addView(ExtrasKit.label(ctx, "Verso"));
        TextView a = new TextView(ctx);
        a.setText(back);
        Ui.tf(a, 16.5f, Ui.INK, Ui.REGULAR);
        a.setLineSpacing(Ui.dp(4), 1f);
        a.setTextIsSelectable(true);
        aCard.addView(a, top(8));
        col.addView(aCard, top(10));

        TextView ask = ExtrasKit.label(ctx, "Como você foi?");
        col.addView(ask, top(18));

        JSONObject next = card.optJSONObject("next_label");
        String againL = next == null ? "hoje" : next.optString("again", "hoje");
        String hardL = next == null ? "" : next.optString("hard", "");
        String goodL = next == null ? "" : next.optString("good", "");
        String easyL = next == null ? "" : next.optString("easy", "");

        LinearLayout row1 = ExtrasKit.row(ctx);
        row1.addView(gradeButton("Errei", againL, Ui.DANGER, 0),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row1.addView(gradeButton("Difícil", hardL, Ui.AMBER, 1), weighted(1f, 0f, 8f));
        col.addView(row1, top(8));

        LinearLayout row2 = ExtrasKit.row(ctx);
        row2.addView(gradeButton("Bom", goodL, Ui.CYAN, 2),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row2.addView(gradeButton("Fácil", easyL, Ui.VIOLET, 3), weighted(1f, 0f, 8f));
        col.addView(row2, top(8));

        TextView hint = ExtrasKit.subtitle(ctx,
                "“Errei” devolve o cartão para o fim desta sessão e marca para voltar hoje. "
                        + "As notas abaixo do botão mostram quando o cartão volta.");
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(12.2f));
        hint.setTextColor(Ui.INK3);
        col.addView(hint, top(14));
        scrollTop();
    }

    private TextView gradeButton(String title, String sub, int accent, final int grade) {
        String text = sub == null || sub.isEmpty() ? title : title + " · " + sub;
        TextView tv = ExtrasKit.pill(ctx, text, accent, true, new Runnable() {
            @Override
            public void run() {
                grade(grade);
            }
        });
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(13.4f));
        tv.setPadding(Ui.dpi(6), Ui.dpi(12), Ui.dpi(6), Ui.dpi(12));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private void grade(int g) {
        if (!sessionActive || idx >= queue.size()) {
            return;
        }
        JSONObject c = queue.get(idx);
        long cid = c.optLong("id", 0);
        JSONObject r = host.call("study.grade", NativeCore.obj(
                "deck_id", sessionDeckId, "card_id", cid, "grade", g,
                "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível registrar: " + r.optString("error", "erro"), null, null);
            return;
        }
        sReviewed++;
        switch (g) {
            case 0:
                sAgain++;
                break;
            case 1:
                sHard++;
                break;
            case 2:
                sGood++;
                break;
            default:
                sEasy++;
                break;
        }
        if (g == 0 && requeued.add(cid)) {
            // repete uma vez no fim da fila; quem errou de novo só volta hoje, fora da sessão
            queue.add(c);
        }
        idx++;
        revealed = false;
        if (idx >= queue.size()) {
            finishSession(false, true);
        } else {
            renderSession();
        }
    }

    /**
     * Encerra a sessão e registra no histórico o que foi respondido até aqui.
     * leaving=true volta para o baralho; leaving=false mostra o resumo final.
     */
    private void finishSession(boolean leaving, boolean notify) {
        if (!sessionActive) {
            if (leaving && deckId > 0) {
                showDeck(deckId);
            }
            return;
        }
        sessionActive = false;
        long sid = sessionDeckId;
        JSONObject r = host.call("study.session.end", NativeCore.obj(
                "deck_id", sid,
                "now", System.currentTimeMillis(),
                "today", Ui.today(),
                "reviewed", sReviewed, "again", sAgain, "hard", sHard, "good", sGood, "easy", sEasy));
        String detail = r.optString("detail", "");
        host.refreshAll();
        if (leaving) {
            if (notify && sReviewed > 0) {
                host.snack("Sessão registrada: " + detail, null, null);
            }
            deckId = sid;
            showDeck(sid);
            return;
        }
        showSummary(detail);
    }

    private void finishSessionQuietly() {
        if (!sessionActive) {
            return;
        }
        sessionActive = false;
        JSONObject r = host.call("study.session.end", NativeCore.obj(
                "deck_id", sessionDeckId,
                "now", System.currentTimeMillis(),
                "today", Ui.today(),
                "reviewed", sReviewed, "again", sAgain, "hard", sHard, "good", sGood, "easy", sEasy));
        String detail = r.optString("detail", "");
        host.refreshAll();
        if (sReviewed > 0) {
            host.snack("Sessão registrada: " + detail, null, null);
        }
    }

    // ------------------------------------------------------------------ resumo

    private void showSummary(String detail) {
        screen = SCREEN_SUMMARY;
        resetCol();
        int correct = sHard + sGood + sEasy;
        int pct = sReviewed > 0 ? Math.round(100f * correct / sReviewed) : 0;

        LinearLayout card = ExtrasKit.card(ctx);
        card.addView(ExtrasKit.label(ctx, "Sessão concluída · " + sessionDeckName));
        TextView title = ExtrasKit.title(ctx, sReviewed == 0 ? "Nada respondido"
                : (pct >= 80 ? "Mandou bem." : (pct >= 50 ? "Bom progresso." : "Segue o jogo.")), 20f);
        card.addView(title, top(8));
        if (!detail.isEmpty()) {
            TextView d = ExtrasKit.mono(ctx, detail, 12.5f, Ui.INK2);
            d.setTextIsSelectable(false);
            card.addView(d, top(5));
        }

        LinearLayout tiles = ExtrasKit.row(ctx);
        tiles.setGravity(Gravity.TOP);
        tiles.addView(statTile(String.valueOf(sReviewed), "respondidas", Ui.CYAN),
                weighted(1f, 0f, 0f));
        tiles.addView(statTile(String.valueOf(correct), "acertos", Ui.PINK),
                weighted(1f, 0f, 6f));
        tiles.addView(statTile(pct + "%", "precisão", Ui.AMBER),
                weighted(1f, 0f, 6f));
        card.addView(tiles, top(12));

        LinearLayout grades = ExtrasKit.row(ctx);
        grades.addView(gradeSummary("Errei", sAgain, Ui.DANGER), weighted(1f, 0f, 0f));
        grades.addView(gradeSummary("Difícil", sHard, Ui.AMBER), weighted(1f, 0f, 6f));
        grades.addView(gradeSummary("Bom", sGood, Ui.CYAN), weighted(1f, 0f, 6f));
        grades.addView(gradeSummary("Fácil", sEasy, Ui.VIOLET), weighted(1f, 0f, 6f));
        card.addView(grades, top(8));
        col.addView(card, top(4));

        final long sid = sessionDeckId;
        GradientButton back = new GradientButton(ctx, "Voltar ao baralho");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDeck(sid);
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        blp.topMargin = Ui.dpi(16);
        col.addView(back, blp);

        TextView again = ExtrasKit.pill(ctx, "Estudar mais", Ui.PINK, false, new Runnable() {
            @Override
            public void run() {
                startSession(sid);
            }
        });
        again.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(13.2f));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dpi(9);
        col.addView(again, alp);
        scrollTop();
    }

    private View gradeSummary(String label, int n, int color) {
        LinearLayout c = ExtrasKit.column(ctx);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setBackground(Ui.roundRect(13f, 0x10FFFFFF, Ui.alpha(color, 0.28f), 1f));
        c.setPadding(Ui.dpi(6), Ui.dpi(9), Ui.dpi(6), Ui.dpi(9));
        TextView v = ExtrasKit.mono(ctx, String.valueOf(n), 17f, color);
        v.setTextIsSelectable(false);
        v.setTypeface(Ui.font(Ui.BOLD));
        v.setSingleLine(true);
        c.addView(v);
        TextView l = ExtrasKit.label(ctx, label);
        l.setSingleLine(true);
        l.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(10.2f));
        l.setLetterSpacing(0.02f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(3);
        c.addView(l, lp);
        return c;
    }
}
