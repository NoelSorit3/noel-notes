package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.R;

/** Peças visuais comuns aos painéis da gaveta lateral (DNS, portas, estudos, histórico, quadros). */
public final class ExtrasKit {

    public static final String[] CANVAS_COLOR_KEYS = {"", "cyan", "violet", "pink", "amber", "red", "slate"};

    private ExtrasKit() {
    }

    // ------------------------------------------------------------------ cores dos blocos

    public static int colorOf(String key) {
        String k = key == null ? "" : key.trim();
        switch (k) {
            case "cyan":
                return Ui.CYAN;
            case "violet":
                return Ui.VIOLET;
            case "pink":
                return Ui.PINK;
            case "amber":
                return Ui.AMBER;
            case "red":
                return 0xFFFF5C7A;
            case "slate":
                return 0xFF93A6C4;
            default:
                return 0;
        }
    }

    // ------------------------------------------------------------------ estrutura

    public static LinearLayout column(Context c) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }

    public static LinearLayout row(Context c) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    public static View spacer(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, Ui.dpi(dp)));
        return v;
    }

    public static View gap(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dpi(dp), 1));
        return v;
    }

    public static void margins(View v, float left, float top, float right, float bottom) {
        ViewGroup.LayoutParams raw = v.getLayoutParams();
        if (!(raw instanceof LinearLayout.LayoutParams)) {
            raw = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
        lp.leftMargin = Ui.dpi(left);
        lp.topMargin = Ui.dpi(top);
        lp.rightMargin = Ui.dpi(right);
        lp.bottomMargin = Ui.dpi(bottom);
        v.setLayoutParams(lp);
    }

    // ------------------------------------------------------------------ texto

    public static TextView title(Context c, String text, float sp) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, sp, Ui.INK, Ui.BOLD);
        tv.setLineSpacing(Ui.dp(2), 1f);
        return tv;
    }

    public static TextView subtitle(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 14f, Ui.INK2, Ui.REGULAR);
        tv.setLineSpacing(Ui.dp(3), 1f);
        return tv;
    }

    public static TextView label(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 11.5f, Ui.INK3, Ui.MONO);
        tv.setLetterSpacing(0.08f);
        tv.setAllCaps(true);
        return tv;
    }

    public static TextView mono(Context c, String text, float sp, int color) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, sp, color, Ui.MONO);
        tv.setLineSpacing(Ui.dp(2), 1f);
        tv.setTextIsSelectable(true);
        return tv;
    }

    public static TextView paragraph(Context c, String text, float sp, int color, int style) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, sp, color, style);
        tv.setLineSpacing(Ui.dp(3), 1f);
        tv.setTextIsSelectable(true);
        return tv;
    }

    // ------------------------------------------------------------------ superfícies e botões

    /** Cartão de vidro escuro com borda sutil. */
    public static LinearLayout card(Context c) {
        LinearLayout box = column(c);
        box.setBackground(Ui.roundRect(18f, 0x14FFFFFF, 0x22FFFFFF, 1f));
        int p = Ui.dpi(14);
        box.setPadding(p, p, p, p);
        return box;
    }

    /** Pílula clicável: preenchida usa o acento com texto escuro; vazada usa vidro com texto claro. */
    public static TextView pill(Context c, String text, int accent, boolean filled, final Runnable run) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 12.8f, filled ? Ui.DARK_TEXT : Ui.INK, Ui.MEDIUM);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dpi(14), Ui.dpi(9), Ui.dpi(14), Ui.dpi(9));
        if (filled) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Ui.mix(accent, 0xFFFFFFFF, 0.16f), Ui.mix(accent, 0xFF000000, 0.04f)});
            g.setCornerRadius(Ui.dp(100));
            tv.setBackground(g);
        } else {
            tv.setBackground(Ui.roundRect(100f, 0x14FFFFFF, 0x26FFFFFF, 1f));
        }
        tv.setClickable(true);
        tv.setFocusable(true);
        if (run != null) {
            Ui.bindClick(tv, run);
        }
        return tv;
    }

    public static TextView dangerPill(Context c, String text, final Runnable run) {
        TextView tv = pill(c, text, Ui.DANGER, false, run);
        tv.setTextColor(Ui.DANGER);
        tv.setBackground(Ui.roundRect(100f, 0x1AFF5C7A, 0x55FF5C7A, 1f));
        return tv;
    }

    /** Quadrado arredondado com ícone tintado, usado como "avatar" dos itens. */
    public static View iconBox(Context c, int iconRes, int tint, float sizeDp) {
        ImageView iv = new ImageView(c);
        int size = Ui.dpi(sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        iv.setImageDrawable(Ui.icon(c, iconRes, tint));
        iv.setPadding(Ui.dpi(sizeDp * 0.26f), Ui.dpi(sizeDp * 0.26f), Ui.dpi(sizeDp * 0.26f), Ui.dpi(sizeDp * 0.26f));
        iv.setBackground(Ui.roundRect(14f, Ui.alpha(tint, 0.14f), Ui.alpha(tint, 0.35f), 1f));
        return iv;
    }

    public static EditText field(Context c, String hint) {
        EditText et = new EditText(c);
        et.setHint(hint);
        et.setTextColor(Ui.INK);
        et.setHintTextColor(Ui.INK3);
        et.setTypeface(Ui.font(Ui.REGULAR));
        et.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(15f));
        et.setSingleLine(true);
        et.setBackground(Ui.fieldBg(14f));
        et.setPadding(Ui.dpi(14), Ui.dpi(12), Ui.dpi(14), Ui.dpi(12));
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        et.setSelectAllOnFocus(false);
        return et;
    }

    public static EditText area(Context c, String hint, int minLines) {
        EditText et = new EditText(c);
        et.setHint(hint);
        et.setTextColor(Ui.INK);
        et.setHintTextColor(Ui.INK3);
        et.setTypeface(Ui.font(Ui.REGULAR));
        et.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(15f));
        et.setBackground(Ui.fieldBg(14f));
        et.setPadding(Ui.dpi(14), Ui.dpi(12), Ui.dpi(14), Ui.dpi(12));
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setMinLines(minLines);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setLineSpacing(Ui.dp(3), 1f);
        return et;
    }

    /** Estado vazio: título curto e uma frase de orientação. */
    public static LinearLayout empty(Context c, String title, String detail) {
        LinearLayout box = column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dpi(20);
        box.setPadding(p, p, p, p);
        TextView t = title(c, title, 16f);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView d = subtitle(c, detail);
        d.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dpi(6);
        box.addView(d, dlp);
        return box;
    }

    public static Typeface typeface(int style) {
        return Ui.font(style);
    }

    public static void copy(Context c, String label, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        label == null ? "noel" : label, text == null ? "" : text));
            }
        } catch (Throwable ignored) {
            // sem clipboard disponível
        }
    }
}
