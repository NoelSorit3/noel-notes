package com.noel.notes.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;

import java.util.ArrayList;
import java.util.List;

/** Folhas deslizantes de baixo (ações, confirmação, entrada de texto, avisos). */
public final class Sheets {

    public interface TextCallback {
        void onText(String text);
    }

    public static final class Act {
        public final String label;
        public final int icon;
        public final int tint;
        public final boolean danger;
        public final Runnable run;

        Act(String label, int icon, int tint, boolean danger, Runnable run) {
            this.label = label;
            this.icon = icon;
            this.tint = tint;
            this.danger = danger;
            this.run = run;
        }
    }

    private Sheets() {
    }

    public static Act act(String label, int icon, int tint, Runnable run) {
        return new Act(label, icon, tint, false, run);
    }

    public static Act danger(String label, int icon, Runnable run) {
        return new Act(label, icon, Ui.DANGER, true, run);
    }

    // ------------------------------------------------------------ base visual

    static LinearLayout content(Context c) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dpi(20), Ui.dpi(6), Ui.dpi(20), Ui.dpi(22));
        return col;
    }

    static void addHeader(Context c, LinearLayout col, String title, String subtitle) {
        TextView t = new TextView(c);
        t.setText(title);
        Ui.tf(t, 21f, Ui.INK, Ui.BOLD);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(c);
            s.setText(subtitle);
            Ui.tf(s, 10.5f, Ui.INK3, Ui.MONO);
            s.setLetterSpacing(0.08f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dpi(6);
            col.addView(s, lp);
        }
    }

    static EditText field(Context c, String hint, String initial, boolean multiline, int maxLen) {
        EditText e = new EditText(c);
        e.setBackground(Ui.fieldBg(14f));
        e.setPadding(Ui.dpi(14), Ui.dpi(13), Ui.dpi(14), Ui.dpi(13));
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(16f));
        e.setTypeface(Ui.font(Ui.REGULAR));
        e.setTextColor(Ui.INK);
        e.setHintTextColor(Ui.INK3);
        e.setHint(hint);
        e.setIncludeFontPadding(false);
        if (initial != null) {
            e.setText(initial);
            e.setSelection(initial.length());
        }
        if (maxLen > 0) {
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        }
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(2);
            e.setMaxLines(5);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        return e;
    }

    static LinearLayout buttonRow(Context c, View left, View right) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, Ui.dpi(50), 1f);
        row.addView(left, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, Ui.dpi(50), 1f);
        lp2.leftMargin = Ui.dpi(10);
        row.addView(right, lp2);
        return row;
    }

    static TextView secondaryButton(Context c, String label, final Runnable onClick) {
        TextView tv = new TextView(c);
        tv.setText(label);
        Ui.tf(tv, 13f, Ui.INK, Ui.MONO);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Ui.roundRect(16f, 0x1AFFFFFF, 0x2EFFFFFF, 1f));
        tv.setClickable(true);
        tv.setFocusable(true);
        if (onClick != null) {
            Ui.bindClick(tv, onClick);
        }
        return tv;
    }

    /** Apresenta um conteúdo já montado como folha inferior. */
    public static Dialog present(Context ctx, View content) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF121829, 0xFF0A0D18});
        float r = Ui.dp(28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Ui.dpi(1)), 0x26FFFFFF);
        wrap.setBackground(bg);

        View handle = new View(ctx);
        handle.setBackground(Ui.roundRect(10f, 0x40FFFFFF, 0, 0));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(Ui.dpi(40), Ui.dpi(4));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.topMargin = Ui.dpi(10);
        wrap.addView(handle, hl);
        // rolagem interna: folhas altas ou com teclado aberto continuam acessíveis
        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Dialog d = new Dialog(ctx, R.style.Theme_NoelNotes_Sheet);
        d.setContentView(wrap);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        d.show();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            if (Build.VERSION.SDK_INT >= 31) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                try {
                    lp.setBlurBehindRadius(Ui.dpi(22));
                } catch (Throwable ignored) {
                }
                w.setAttributes(lp);
            }
        }
        return d;
    }

    // ------------------------------------------------------------ folha de ações

    public static Dialog actions(Context ctx, String title, String subtitle, Act... acts) {
        LinearLayout col = content(ctx);
        addHeader(ctx, col, title, subtitle);
        View spacer = new View(ctx);
        col.addView(spacer, new LinearLayout.LayoutParams(1, Ui.dpi(8)));
        return actionsOn(ctx, col, acts);
    }

    private static Dialog actionsOn(final Context ctx, LinearLayout col, final Act... acts) {
        // A folha é criada antes das linhas para que cada clique possa fechá-la.
        final Dialog[] holder = new Dialog[1];
        for (final Act a : acts) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dpi(2), Ui.dpi(13), Ui.dpi(2), Ui.dpi(13));
            row.setBackground(Ui.selectable(ctx));
            row.setClickable(true);
            row.setFocusable(true);

            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(Ui.icon(ctx, a.icon, a.tint));
            row.addView(iv, new LinearLayout.LayoutParams(Ui.dpi(22), Ui.dpi(22)));

            TextView tv = new TextView(ctx);
            tv.setText(a.label);
            Ui.tf(tv, 16f, a.danger ? Ui.DANGER : Ui.INK, Ui.MEDIUM);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Ui.dpi(14);
            row.addView(tv, lp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    if (a.run != null) {
                        a.run.run();
                    }
                }
            });
            col.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        Dialog d = present(ctx, col);
        holder[0] = d;
        return d;
    }

    // ------------------------------------------------------------ confirmação

    public static Dialog confirm(Context ctx, String title, String message, String confirmLabel,
                                 boolean danger, final Runnable onConfirm) {
        final Dialog[] holder = new Dialog[1];
        LinearLayout col = content(ctx);
        addHeader(ctx, col, title, null);

        TextView msg = new TextView(ctx);
        msg.setText(message);
        Ui.tf(msg, 15f, Ui.INK2, Ui.REGULAR);
        msg.setLineSpacing(Ui.dp(3), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(10);
        mlp.bottomMargin = Ui.dpi(18);
        col.addView(msg, mlp);

        TextView cancel = secondaryButton(ctx, "Cancelar", new Runnable() {
            @Override
            public void run() {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
            }
        });
        final GradientButton ok = new GradientButton(ctx, confirmLabel);
        if (danger) {
            ok.setColors(0xFFFF8A9C, 0xFFFF5C7A);
        }
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                if (onConfirm != null) {
                    onConfirm.run();
                }
            }
        });
        col.addView(buttonRow(ctx, cancel, ok), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Dialog d = present(ctx, col);
        holder[0] = d;
        return d;
    }

    // ------------------------------------------------------------ texto curto

    public static Dialog prompt(Context ctx, String title, String subtitle, String hint, String initial,
                                int maxLen, String confirmLabel, final TextCallback cb) {
        final Dialog[] holder = new Dialog[1];
        LinearLayout col = content(ctx);
        addHeader(ctx, col, title, subtitle);

        final EditText edit = field(ctx, hint, initial, false, maxLen);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dpi(14);
        elp.bottomMargin = Ui.dpi(16);
        col.addView(edit, elp);

        TextView cancel = secondaryButton(ctx, "Cancelar", new Runnable() {
            @Override
            public void run() {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
            }
        });
        final GradientButton ok = new GradientButton(ctx, confirmLabel);
        col.addView(buttonRow(ctx, cancel, ok), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Dialog d = present(ctx, col);
        holder[0] = d;

        final Runnable submit = new Runnable() {
            @Override
            public void run() {
                String text = edit.getText().toString().trim();
                if (text.isEmpty()) {
                    return;
                }
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                if (cb != null) {
                    cb.onText(text);
                }
            }
        };
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit.run();
            }
        });
        edit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submit.run();
                    return true;
                }
                return false;
            }
        });
        edit.requestFocus();
        Window w = d.getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return d;
    }

    // ------------------------------------------------------------ aviso / sobre

    public static Dialog info(Context ctx, String title, String message, String meta, String buttonLabel) {
        final Dialog[] holder = new Dialog[1];
        LinearLayout col = content(ctx);
        addHeader(ctx, col, title, null);

        TextView msg = new TextView(ctx);
        msg.setText(message);
        Ui.tf(msg, 15f, Ui.INK2, Ui.REGULAR);
        msg.setLineSpacing(Ui.dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(12);
        col.addView(msg, mlp);

        if (meta != null && !meta.isEmpty()) {
            TextView m = new TextView(ctx);
            m.setText(meta);
            Ui.tf(m, 11f, Ui.INK3, Ui.MONO);
            m.setLetterSpacing(0.05f);
            m.setLineSpacing(Ui.dp(4), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dpi(14);
            col.addView(m, lp);
        }

        final GradientButton ok = new GradientButton(ctx, buttonLabel == null ? "Fechar" : buttonLabel);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        blp.topMargin = Ui.dpi(18);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
            }
        });
        col.addView(ok, blp);
        Dialog d = present(ctx, col);
        holder[0] = d;
        return d;
    }

    // ------------------------------------------------------------ ajustes

    public static Dialog settings(Context ctx, final boolean discreetOn, Act... acts) {
        LinearLayout col = content(ctx);
        addHeader(ctx, col, "Ajustes", "NOEL NOTES · DADOS SÓ NESTE APARELHO");
        View spacer = new View(ctx);
        col.addView(spacer, new LinearLayout.LayoutParams(1, Ui.dpi(8)));
        return actionsOn(ctx, col, acts);
    }

    static List<Act> list(Act... acts) {
        List<Act> out = new ArrayList<>();
        for (Act a : acts) {
            out.add(a);
        }
        return out;
    }
}
