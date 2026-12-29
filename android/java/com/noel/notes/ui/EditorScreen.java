package com.noel.notes.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/** Editor de nota em tela cheia: vidro fosco sobre a aurora, salvamento automático e ações. */
public class EditorScreen extends FrameLayout {

    public interface Host {
        JSONObject call(String method, JSONObject args);

        int topInset();

        int bottomInset();

        int imeInset();

        void closeEditor(EditorScreen ed);

        void refreshAll();

        void snack(String msg, String action, Runnable r);

        void shareText(String title, String body);

        void copyText(String label, String text);
    }

    private static final int MAX_TAGS = 8;

    private final Host host;
    private final LinearLayout col;
    private final EditText titleEt;
    private final EditText bodyEt;
    private final LinearLayout tagsRow;
    private final TextView headerLabel;
    private final TextView countTv;
    private final TextView statusTv;
    private final GlassButton pinBtn;
    private final GlassButton blurBtn;
    private final View pill;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> tags = new ArrayList<>();

    private long noteId;
    private boolean pinned;
    private boolean blur;
    private boolean dirty;
    private boolean closing;
    private boolean suppress;
    private long lastSavedAt;
    private Runnable autosave;

    public EditorScreen(Host host, JSONObject note) {
        super((Context) host);
        this.host = host;
        setClickable(true); // consome toques para não atravessar para as abas

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                Blur.available()
                        ? new int[]{0xDC080B16, 0xE8080A13}
                        : new int[]{0xFC080B16, 0xFC080A13});
        setBackground(bg);

        col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);

        // ---------------------------------------------------------- barra superior
        LinearLayout topBar = new LinearLayout(getContext());
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dpi(14), Ui.dpi(6), Ui.dpi(14), Ui.dpi(6));

        GlassButton backBtn = new GlassButton(getContext(), R.drawable.ic_back, Ui.INK, 42f);
        backBtn.setContentDescription("Voltar e salvar");
        Ui.bindClick(backBtn, new Runnable() {
            @Override
            public void run() {
                close();
            }
        });
        topBar.addView(backBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        headerLabel = new TextView(getContext());
        Ui.tf(headerLabel, 10.5f, Ui.INK3, Ui.MONO);
        headerLabel.setLetterSpacing(0.14f);
        headerLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(headerLabel, hlp);

        pinBtn = new GlassButton(getContext(), R.drawable.ic_pin, Ui.INK2, 42f);
        pinBtn.setContentDescription("Fixar nota");
        Ui.bindClick(pinBtn, new Runnable() {
            @Override
            public void run() {
                togglePin();
            }
        });
        topBar.addView(pinBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        blurBtn = new GlassButton(getContext(), R.drawable.ic_eye_off, Ui.INK2, 42f);
        blurBtn.setContentDescription("Proteger com desfoque");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.dpi(8);
        topBar.addView(blurBtn, blp);
        Ui.bindClick(blurBtn, new Runnable() {
            @Override
            public void run() {
                toggleBlur();
            }
        });

        GlassButton moreBtn = new GlassButton(getContext(), R.drawable.ic_more_dots, Ui.INK2, 42f);
        moreBtn.setContentDescription("Mais ações");
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dpi(8);
        topBar.addView(moreBtn, mlp);
        Ui.bindClick(moreBtn, new Runnable() {
            @Override
            public void run() {
                openMoreMenu();
            }
        });

        col.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- conteúdo rolável
        ScrollView scroll = new ScrollView(getContext());
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dpi(22), Ui.dpi(10), Ui.dpi(22), Ui.dpi(104));

        titleEt = new EditText(getContext());
        titleEt.setBackground(null);
        titleEt.setHint("Título");
        titleEt.setHintTextColor(Ui.alpha(Ui.INK3, 0.75f));
        titleEt.setTextColor(Ui.INK);
        titleEt.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(27f));
        titleEt.setTypeface(Ui.font(Ui.BOLD));
        titleEt.setSingleLine(true);
        titleEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        titleEt.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        titleEt.setIncludeFontPadding(false);
        titleEt.setPadding(Ui.dpi(0), Ui.dpi(6), Ui.dpi(0), Ui.dpi(6));
        content.addView(titleEt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView tagsScroll = new HorizontalScrollView(getContext());
        tagsScroll.setHorizontalScrollBarEnabled(false);
        tagsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tagsRow = new LinearLayout(getContext());
        tagsRow.setOrientation(LinearLayout.HORIZONTAL);
        tagsRow.setGravity(Gravity.CENTER_VERTICAL);
        tagsRow.setPadding(0, Ui.dpi(4), Ui.dpi(8), Ui.dpi(4));
        tagsScroll.addView(tagsRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tslp.topMargin = Ui.dpi(10);
        content.addView(tagsScroll, tslp);

        View divider = new View(getContext());
        divider.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dpi(1)));
        dlp.topMargin = Ui.dpi(14);
        dlp.bottomMargin = Ui.dpi(14);
        content.addView(divider, dlp);

        bodyEt = new EditText(getContext());
        bodyEt.setBackground(null);
        bodyEt.setHint("Escreva sem pressa…");
        bodyEt.setHintTextColor(Ui.alpha(Ui.INK3, 0.8f));
        bodyEt.setTextColor(Ui.INK);
        bodyEt.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(17f));
        bodyEt.setTypeface(Ui.font(Ui.REGULAR));
        bodyEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bodyEt.setGravity(Gravity.TOP | Gravity.START);
        bodyEt.setMinLines(12);
        bodyEt.setLineSpacing(Ui.dp(6), 1f);
        bodyEt.setIncludeFontPadding(false);
        bodyEt.setPadding(0, 0, 0, 0);
        content.addView(bodyEt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // "Próximo" no título leva direto ao corpo, pulando as etiquetas.
        bodyEt.setId(android.view.View.generateViewId());
        titleEt.setNextFocusDownId(bodyEt.getId());
        titleEt.setNextFocusForwardId(bodyEt.getId());

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------------------------------------------------------- pílula flutuante
        LinearLayout pillRow = new LinearLayout(getContext());
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        pillRow.setBackground(Ui.roundRect(100f, 0xF0121626, 0x2EFFFFFF, 1f));
        pillRow.setPadding(Ui.dpi(16), 0, Ui.dpi(16), 0);

        countTv = new TextView(getContext());
        Ui.tf(countTv, 10.5f, Ui.INK2, Ui.MONO);
        countTv.setLetterSpacing(0.05f);
        countTv.setSingleLine(true);
        pillRow.addView(countTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusTv = new TextView(getContext());
        Ui.tf(statusTv, 10.5f, Ui.CYAN, Ui.MONO);
        statusTv.setLetterSpacing(0.08f);
        statusTv.setSingleLine(true);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = Ui.dpi(14);
        pillRow.addView(statusTv, stlp);

        pill = pillRow;
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dpi(42));
        plp.gravity = Gravity.BOTTOM | Gravity.END;
        plp.rightMargin = Ui.dpi(18);
        addView(pill, plp);

        // ---------------------------------------------------------- dados iniciais
        if (note != null) {
            noteId = note.optLong("id", 0L);
            pinned = note.optBoolean("pinned", false);
            blur = note.optBoolean("blur", false);
            JSONArray tg = note.optJSONArray("tags");
            if (tg != null) {
                for (int i = 0; i < tg.length(); i++) {
                    String s = tg.optString(i, "");
                    if (!s.isEmpty()) {
                        tags.add(s);
                    }
                }
            }
            suppress = true;
            titleEt.setText(note.optString("title", ""));
            bodyEt.setText(note.optString("body", ""));
            titleEt.setSelection(titleEt.getText().length());
            suppress = false;
        }
        headerLabel.setText(noteId > 0 ? "NOTA" : "NOVA NOTA");
        renderTags();
        styleToggles();
        updateCount();
        setStatus(noteId > 0 ? "SALVO" : "RASCUNHO", noteId > 0 ? Ui.CYAN : Ui.INK3);

        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppress) {
                    return;
                }
                onEdited();
            }
        };
        titleEt.addTextChangedListener(watcher);
        bodyEt.addTextChangedListener(watcher);

        autosave = new Runnable() {
            @Override
            public void run() {
                if (!closing) {
                    saveNow(false);
                }
            }
        };

        applyInsets(host.topInset(), host.bottomInset(), host.imeInset());

        if (noteId == 0) {
            titleEt.requestFocus();
            // o teclado abre depois que a tela entra na árvore de views
            postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (closing || noteId != 0 || getWindowToken() == null) {
                        return;
                    }
                    InputMethodManager imm = (InputMethodManager) getContext()
                            .getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(titleEt, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }, 260);
        }
    }

    /** Reposiciona conteúdo e pílula quando barras do sistema ou teclado mudam. */
    public void applyInsets(int top, int bottom, int ime) {
        int b = Math.max(bottom, ime);
        col.setPadding(0, top + Ui.dpi(8), 0, b);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pill.getLayoutParams();
        lp.bottomMargin = b + Ui.dpi(12);
        pill.setLayoutParams(lp);
    }

    private void onEdited() {
        dirty = true;
        updateCount();
        if (noteId == 0) {
            headerLabel.setText("NOVA NOTA");
        }
        setStatus("EDITANDO…", Ui.AMBER);
        if (autosave != null) {
            handler.removeCallbacks(autosave);
            handler.postDelayed(autosave, 650);
        }
    }

    private void setStatus(String s, int color) {
        statusTv.setText(s);
        statusTv.setTextColor(color);
    }

    private void updateCount() {
        String b = bodyEt.getText().toString();
        int words = countWords(b);
        int chars = b.length();
        countTv.setText(words + " " + Ui.plural(words, "PALAVRA", "PALAVRAS")
                + " · " + chars + " " + Ui.plural(chars, "CARACTERE", "CARACTERES"));
    }

    private static int countWords(String s) {
        int n = 0;
        boolean in = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                in = false;
            } else if (!in) {
                in = true;
                n++;
            }
        }
        return n;
    }

    private JSONArray tagsJson() {
        JSONArray arr = new JSONArray();
        for (String t : tags) {
            arr.put(t);
        }
        return arr;
    }

    // ------------------------------------------------------------ etiquetas

    private void renderTags() {
        Context c = getContext();
        tagsRow.removeAllViews();
        for (int i = 0; i < tags.size(); i++) {
            final String name = tags.get(i);
            final int color = Ui.accentFor(name.hashCode());
            TextView chip = new TextView(c);
            chip.setText("#" + name + "  ✕");
            Ui.tf(chip, 11.5f, color, Ui.MONO);
            chip.setSingleLine(true);
            chip.setPadding(Ui.dpi(11), Ui.dpi(7), Ui.dpi(11), Ui.dpi(7));
            chip.setBackground(Ui.roundRect(100f, Ui.alpha(color, 0.14f), Ui.alpha(color, 0.4f), 1f));
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                lp.leftMargin = Ui.dpi(7);
            }
            Ui.bindClick(chip, new Runnable() {
                @Override
                public void run() {
                    tags.remove(name);
                    renderTags();
                    tagsChanged();
                }
            });
            tagsRow.addView(chip, lp);
        }
        if (tags.size() < MAX_TAGS) {
            TextView add = new TextView(c);
            add.setText("+ etiqueta");
            Ui.tf(add, 11.5f, Ui.INK2, Ui.MONO);
            add.setSingleLine(true);
            add.setPadding(Ui.dpi(11), Ui.dpi(7), Ui.dpi(11), Ui.dpi(7));
            add.setBackground(Ui.roundRect(100f, 0x10FFFFFF, 0x2EFFFFFF, 1f));
            add.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (tagsRow.getChildCount() > 0) {
                lp.leftMargin = Ui.dpi(7);
            }
            Ui.bindClick(add, new Runnable() {
                @Override
                public void run() {
                    promptTag();
                }
            });
            tagsRow.addView(add, lp);
        }
    }

    private void promptTag() {
        Sheets.prompt(getContext(), "Nova etiqueta", "ATÉ " + MAX_TAGS + " ETIQUETAS · 28 CARACTERES",
                "ex.: ideias", "", 28, "Adicionar", new Sheets.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String clean = cleanTag(text);
                        if (clean.isEmpty()) {
                            return;
                        }
                        for (String t : tags) {
                            if (t.equalsIgnoreCase(clean)) {
                                host.snack("Essa etiqueta já está na nota.", null, null);
                                return;
                            }
                        }
                        if (tags.size() >= MAX_TAGS) {
                            host.snack("Limite de " + MAX_TAGS + " etiquetas.", null, null);
                            return;
                        }
                        tags.add(clean);
                        renderTags();
                        tagsChanged();
                    }
                });
    }

    private static String cleanTag(String raw) {
        String s = raw == null ? "" : raw.trim();
        while (s.startsWith("#")) {
            s = s.substring(1).trim();
        }
        StringBuilder sb = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isISOControl(ch)) {
                continue;
            }
            if (Character.isWhitespace(ch)) {
                if (!space && sb.length() > 0) {
                    sb.append(' ');
                }
                space = true;
            } else {
                sb.append(ch);
                space = false;
            }
        }
        s = sb.toString().trim();
        if (s.length() > 28) {
            s = s.substring(0, 28).trim();
        }
        return s;
    }

    private void tagsChanged() {
        dirty = true;
        if (autosave != null) {
            handler.removeCallbacks(autosave);
        }
        saveNow(false);
    }

    // ------------------------------------------------------------ fixar / desfocar

    private void styleToggles() {
        pinBtn.setActive(pinned);
        pinBtn.setTint(pinned ? Ui.CYAN : Ui.INK2);
        blurBtn.setActive(blur);
        blurBtn.setTint(blur ? Ui.PINK : Ui.INK2);
        blurBtn.setIcon(blur ? R.drawable.ic_eye : R.drawable.ic_eye_off);
    }

    private void togglePin() {
        if (noteId == 0 && !saveNow(false)) {
            host.snack("Escreva algo antes de fixar a nota.", null, null);
            return;
        }
        boolean next = !pinned;
        JSONObject r = host.call("notes.set_pin", NativeCore.obj("id", noteId, "pinned", next));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível fixar: " + r.optString("error", "erro"), null, null);
            return;
        }
        pinned = r.optBoolean("pinned", next);
        styleToggles();
    }

    private void toggleBlur() {
        if (noteId == 0 && !saveNow(false)) {
            host.snack("Escreva algo antes de proteger a nota.", null, null);
            return;
        }
        boolean next = !blur;
        JSONObject r = host.call("notes.set_blur", NativeCore.obj("id", noteId, "blur", next));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível alterar o desfoque: " + r.optString("error", "erro"), null, null);
            return;
        }
        blur = r.optBoolean("blur", next);
        styleToggles();
        host.snack(blur ? "Nota protegida: o conteúdo fica desfocado na lista." : "Desfoque removido desta nota.", null, null);
    }

    // ------------------------------------------------------------ salvar

    private boolean saveNow(boolean leaving) {
        String t = titleEt.getText().toString();
        String b = bodyEt.getText().toString();
        if (noteId == 0 && t.trim().isEmpty() && b.trim().isEmpty() && tags.isEmpty()) {
            setStatus("VAZIA", Ui.INK3);
            return false;
        }
        if (!dirty && noteId > 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        JSONObject args;
        if (noteId > 0) {
            args = NativeCore.obj(
                    "now", now,
                    "today", Ui.today(),
                    "id", noteId,
                    "title", t,
                    "body", b,
                    "tags", tagsJson());
        } else {
            args = NativeCore.obj(
                    "now", now,
                    "today", Ui.today(),
                    "title", t,
                    "body", b,
                    "tags", tagsJson());
        }
        JSONObject r = host.call("notes.save", args);
        if (!r.optBoolean("ok", false)) {
            setStatus("NÃO SALVO", Ui.DANGER);
            if (!leaving) {
                host.snack("Não foi possível salvar: " + r.optString("error", "erro"), null, null);
            }
            return false;
        }
        boolean wasNew = noteId == 0;
        noteId = r.optLong("id", noteId);
        dirty = false;
        lastSavedAt = now;
        headerLabel.setText("NOTA");
        setStatus("SALVO", Ui.CYAN);
        JSONObject card = r.optJSONObject("card");
        if (card != null) {
            JSONArray tg = card.optJSONArray("tags");
            if (tg != null && !tg.toString().equals(tagsJson().toString())) {
                tags.clear();
                for (int i = 0; i < tg.length(); i++) {
                    String s = tg.optString(i, "");
                    if (!s.isEmpty()) {
                        tags.add(s);
                    }
                }
                renderTags();
            }
        }
        if (wasNew) {
            host.snack("Nota salva. +1 no mapa de atividades.", null, null);
        }
        return true;
    }

    /** Chamado pelo host em onPause para não perder edição pendente. */
    public void flush() {
        if (!closing) {
            handler.removeCallbacks(autosave);
            saveNow(true);
        }
    }

    public long getNoteId() {
        return noteId;
    }

    public void close() {
        if (closing) {
            return;
        }
        handler.removeCallbacks(autosave);
        if (!saveNow(false)) {
            boolean emptyDraft = noteId == 0
                    && titleEt.getText().toString().trim().isEmpty()
                    && bodyEt.getText().toString().trim().isEmpty()
                    && tags.isEmpty();
            if (!emptyDraft) {
                // falha real de gravação: mantém o editor aberto para o texto não se perder
                return;
            }
        }
        closing = true;
        hideKeyboard();
        host.closeEditor(this);
    }

    private void hideKeyboard() {
        titleEt.clearFocus();
        bodyEt.clearFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    // ------------------------------------------------------------ menu de ações

    private void openMoreMenu() {
        final boolean saved = noteId > 0;
        Sheets.Act dup = Sheets.act("Duplicar nota", R.drawable.ic_copy, Ui.VIOLET, new Runnable() {
            @Override
            public void run() {
                duplicate();
            }
        });
        Sheets.Act share = Sheets.act("Compartilhar", R.drawable.ic_share, Ui.CYAN, new Runnable() {
            @Override
            public void run() {
                host.shareText(titleEt.getText().toString(), bodyEt.getText().toString());
            }
        });
        Sheets.Act copy = Sheets.act("Copiar texto", R.drawable.ic_note, Ui.INK2, new Runnable() {
            @Override
            public void run() {
                host.copyText("Noel Notes", fullText());
            }
        });
        Sheets.Act del = Sheets.danger(saved ? "Excluir nota" : "Descartar rascunho", R.drawable.ic_trash, new Runnable() {
            @Override
            public void run() {
                if (!saved) {
                    closing = true;
                    handler.removeCallbacks(autosave);
                    hideKeyboard();
                    host.closeEditor(EditorScreen.this);
                } else {
                    confirmDelete();
                }
            }
        });
        Sheets.actions(getContext(), saved ? "Nota" : "Rascunho", null, dup, share, copy, del);
    }

    private String fullText() {
        String t = titleEt.getText().toString().trim();
        String b = bodyEt.getText().toString().trim();
        if (t.isEmpty()) {
            return b;
        }
        if (b.isEmpty()) {
            return t;
        }
        return t + "\n\n" + b;
    }

    private void duplicate() {
        if (!saveNow(false)) {
            host.snack("Escreva algo antes de duplicar.", null, null);
            return;
        }
        JSONObject r = host.call("notes.duplicate", NativeCore.obj(
                "id", noteId, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível duplicar: " + r.optString("error", "erro"), null, null);
            return;
        }
        noteId = r.optLong("id", noteId);
        dirty = false;
        JSONObject card = r.optJSONObject("card");
        if (card != null) {
            String newTitle = card.optString("title", "");
            if (!newTitle.equals(titleEt.getText().toString())) {
                suppress = true;
                titleEt.setText(newTitle);
                titleEt.setSelection(titleEt.getText().length());
                suppress = false;
            }
            blur = card.optBoolean("blur", blur);
        }
        pinned = false;
        styleToggles();
        setStatus("SALVO", Ui.CYAN);
        host.refreshAll();
        host.snack("Nota duplicada. Editando a cópia.", null, null);
    }

    private void confirmDelete() {
        Sheets.confirm(getContext(), "Excluir nota?", "A nota sai da lista na hora. O histórico de atividades do dia é mantido, e você pode desfazer logo em seguida.",
                "Excluir", true, new Runnable() {
                    @Override
                    public void run() {
                        deleteNow();
                    }
                });
    }

    private void deleteNow() {
        if (closing) {
            return;
        }
        handler.removeCallbacks(autosave);
        JSONObject r = host.call("notes.delete", NativeCore.obj(
                "id", noteId, "now", System.currentTimeMillis(), "today", Ui.today()));
        if (!r.optBoolean("ok", false)) {
            host.snack("Não foi possível excluir: " + r.optString("error", "erro"), null, null);
            return;
        }
        closing = true;
        final JSONObject snapshot = r.optJSONObject("note");
        hideKeyboard();
        host.closeEditor(this);
        host.snack("Nota excluída.", "DESFAZER", new Runnable() {
            @Override
            public void run() {
                if (snapshot == null) {
                    return;
                }
                JSONObject rr = host.call("notes.restore", NativeCore.obj("note", snapshot,
                        "now", System.currentTimeMillis(), "today", Ui.today()));
                if (rr.optBoolean("ok", false)) {
                    host.refreshAll();
                    host.snack("Nota restaurada.", null, null);
                } else {
                    host.snack("Não foi possível restaurar: " + rr.optString("error", "erro"), null, null);
                }
            }
        });
    }
}
