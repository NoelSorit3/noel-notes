package com.noel.notes.ui;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Cartão grande de nota: vidro, título, prévia, etiquetas, data e proteção por desfoque. */
public class NoteCardView extends GlassCardView {

    public interface Listener {
        void onOpen(long id);

        void onMenu(JSONObject card);
    }

    private final LinearLayout contentWrap;
    private final LinearLayout row1;
    private final LinearLayout tagsRow;
    private final TextView title;
    private final TextView preview;
    private final TextView meta;
    private final ImageView pinIcon;
    private final GlassButton revealBtn;
    private final float blurPx;

    private long noteId;
    private boolean blurred;
    private boolean revealed;
    private boolean hasTags;
    private String boundTitle = "";
    private String boundPreview = "";
    private String fxKey = "";

    public NoteCardView(Context c) {
        super(c);
        blurPx = Ui.dp(12f);
        setRadiusDp(22f);
        setGlowStrength(0.16f);
        setTilt(true);
        setPadding(Ui.dpi(1), Ui.dpi(1), Ui.dpi(1), Ui.dpi(1));

        contentWrap = new LinearLayout(c);
        contentWrap.setOrientation(LinearLayout.VERTICAL);
        contentWrap.setPadding(Ui.dpi(18), Ui.dpi(17), Ui.dpi(18), Ui.dpi(16));
        addView(contentWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row1 = new LinearLayout(c);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);

        title = new TextView(c);
        Ui.tf(title, 18.5f, Ui.INK, Ui.MEDIUM);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(Ui.dp(1.5f), 1f);
        row1.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pinIcon = new ImageView(c);
        pinIcon.setImageDrawable(Ui.icon(c, R.drawable.ic_pin, Ui.CYAN));
        LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(Ui.dpi(15), Ui.dpi(15));
        pilp.leftMargin = Ui.dpi(8);
        row1.addView(pinIcon, pilp);
        contentWrap.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        preview = new TextView(c);
        Ui.tf(preview, 14.5f, Ui.INK2, Ui.REGULAR);
        preview.setMaxLines(3);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setLineSpacing(Ui.dp(3.5f), 1f);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dpi(7);
        contentWrap.addView(preview, plp);

        tagsRow = new LinearLayout(c);
        tagsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dpi(12);
        contentWrap.addView(tagsRow, tlp);

        meta = new TextView(c);
        Ui.tf(meta, 10.5f, Ui.INK3, Ui.MONO);
        meta.setLetterSpacing(0.07f);
        meta.setSingleLine(true);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(12);
        contentWrap.addView(meta, mlp);

        revealBtn = new GlassButton(c, R.drawable.ic_eye, Ui.PINK, 36f);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.gravity = Gravity.TOP | Gravity.END;
        rlp.topMargin = Ui.dpi(9);
        rlp.rightMargin = Ui.dpi(9);
        addView(revealBtn, rlp);
        revealBtn.setVisibility(GONE);
        revealBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                revealed = !revealed;
                applyPrivacy();
            }
        });
    }

    public long getNoteId() {
        return noteId;
    }

    /** Chave de conteúdo: a entrada em cascata só repete quando a nota muda de verdade. */
    public String fxKey() {
        return fxKey;
    }

    public void bind(final JSONObject card, boolean discreet, final Listener listener) {
        noteId = card.optLong("id", 0L);
        boundTitle = card.optString("display_title", "Sem título");
        boundPreview = card.optString("preview", "");
        boolean pinned = card.optBoolean("pinned", false);
        blurred = card.optBoolean("blur", false) || discreet;
        revealed = false;

        int accent = blurred ? Ui.PINK : Ui.accentFor(noteId);
        setAccent(accent);

        pinIcon.setVisibility(pinned ? android.view.View.VISIBLE : android.view.View.GONE);
        pinIcon.setImageDrawable(Ui.icon(getContext(), R.drawable.ic_pin, accent));

        tagsRow.removeAllViews();
        JSONArray tags = card.optJSONArray("tags");
        hasTags = false;
        if (tags != null && tags.length() > 0) {
            int shown = 0;
            for (int i = 0; i < tags.length() && shown < 4; i++) {
                String tg = tags.optString(i, "");
                if (tg.isEmpty()) {
                    continue;
                }
                TextView chip = tagChip("#" + tg, Ui.accentFor(tg.hashCode()));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (shown > 0) {
                    lp.leftMargin = Ui.dpi(6);
                }
                tagsRow.addView(chip, lp);
                shown++;
            }
            if (tags.length() > 4) {
                TextView more = new TextView(getContext());
                more.setText("+" + (tags.length() - 4));
                Ui.tf(more, 10.5f, Ui.INK3, Ui.MONO);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = Ui.dpi(6);
                tagsRow.addView(more, lp);
            }
            hasTags = tagsRow.getChildCount() > 0;
        }

        int words = card.optInt("words", 0);
        int updatedDay = card.optInt("updated_day", Ui.today());
        String stamp = Ui.stamp(card.optLong("updated_at", 0L), updatedDay);
        String wordsLabel = words + " " + Ui.plural(words, "PALAVRA", "PALAVRAS");
        String m = stamp.isEmpty() ? wordsLabel : stamp.toUpperCase(new Locale("pt", "BR")) + " · " + wordsLabel;
        meta.setText(m);
        fxKey = noteId + "|" + boundTitle + "|" + boundPreview.length() + "|" + m + "|"
                + (blurred ? "b" : "v") + "|" + (pinned ? "p" : "n") + "|" + hasTags;

        applyPrivacy();

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                if (listener != null) {
                    listener.onOpen(noteId);
                }
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(android.view.View v) {
                if (listener != null) {
                    listener.onMenu(card);
                }
                return true;
            }
        });
    }

    private TextView tagChip(String text, int accent) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        Ui.tf(tv, 10.5f, accent, Ui.MONO);
        tv.setLetterSpacing(0.03f);
        tv.setSingleLine(true);
        tv.setPadding(Ui.dpi(9), Ui.dpi(5), Ui.dpi(9), Ui.dpi(5));
        tv.setBackground(Ui.roundRect(100f, Ui.alpha(accent, 0.14f), Ui.alpha(accent, 0.34f), 1f));
        return tv;
    }

    private void applyPrivacy() {
        android.view.View row1v = row1;
        row1v.setPadding(0, 0, blurred ? Ui.dpi(38) : 0, 0);
        revealBtn.setVisibility(blurred ? android.view.View.VISIBLE : android.view.View.GONE);
        boolean hidden = blurred && !revealed;
        revealBtn.setIcon(hidden ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        revealBtn.setTint(hidden ? Ui.PINK : Ui.CYAN);

        boolean fallbackHidden = hidden && !Blur.available();

        Blur.clear(contentWrap);
        if (hidden && !fallbackHidden) {
            Blur.apply(contentWrap, blurPx);
        }
        title.setText(fallbackHidden ? "Nota protegida" : boundTitle);
        preview.setText(fallbackHidden ? "Conteúdo oculto. Toque no olho para mostrar." : boundPreview);
        preview.setVisibility((fallbackHidden || !boundPreview.isEmpty())
                ? android.view.View.VISIBLE : android.view.View.GONE);
        tagsRow.setVisibility((!fallbackHidden && hasTags) ? android.view.View.VISIBLE : android.view.View.GONE);
    }
}
