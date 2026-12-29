package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.R;

import org.json.JSONObject;

import java.util.Locale;

/** Linha de tarefa: círculo de conclusão, título, detalhes, etiquetas de prazo/prioridade e menu. */
public class TaskRowView extends GlassCardView {

    public interface Listener {
        void onToggle(JSONObject task);

        void onEdit(JSONObject task);

        void onMenu(JSONObject task);
    }

    private final CheckCircle check;
    private final TextView title;
    private final TextView details;
    private final TextView dueChip;
    private final TextView prioChip;
    private final TextView doneChip;
    private final LinearLayout chipsRow;
    private JSONObject bound;
    private String fxKey = "";

    public TaskRowView(Context c) {
        super(c);
        setRadiusDp(18f);
        setGlowStrength(0.1f);
        setTilt(true);
        setPadding(Ui.dpi(1), Ui.dpi(1), Ui.dpi(1), Ui.dpi(1));

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dpi(12), Ui.dpi(12), Ui.dpi(8), Ui.dpi(12));

        check = new CheckCircle(c);
        row.addView(check, new LinearLayout.LayoutParams(Ui.dpi(28), Ui.dpi(28)));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dpi(12);
        clp.rightMargin = Ui.dpi(4);
        row.addView(col, clp);

        title = new TextView(c);
        Ui.tf(title, 16f, Ui.INK, Ui.MEDIUM);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(Ui.dp(1.5f), 1f);
        col.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        details = new TextView(c);
        Ui.tf(details, 13f, Ui.INK3, Ui.REGULAR);
        details.setMaxLines(1);
        details.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dpi(3);
        col.addView(details, dlp);

        chipsRow = new LinearLayout(c);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setGravity(Gravity.CENTER_VERTICAL);

        dueChip = chip(c);
        chipsRow.addView(dueChip);
        prioChip = chip(c);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.dpi(6);
        chipsRow.addView(prioChip, plp);
        doneChip = chip(c);
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp2.leftMargin = Ui.dpi(6);
        chipsRow.addView(doneChip, clp2);

        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.topMargin = Ui.dpi(8);
        col.addView(chipsRow, chlp);

        GlassButton more = new GlassButton(c, R.drawable.ic_more_dots, Ui.INK3, 34f);
        more.setContentDescription("Ações da tarefa");
        row.addView(more, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.bindClick(more, new Runnable() {
            @Override
            public void run() {
                if (bound != null && listener != null) {
                    listener.onMenu(bound);
                }
            }
        });
    }

    private Listener listener;

    /** Chave de conteúdo: a entrada em cascata só repete quando a tarefa muda de verdade. */
    public String fxKey() {
        return fxKey;
    }

    private static TextView chip(Context c) {
        TextView tv = new TextView(c);
        Ui.tf(tv, 9.5f, Ui.INK2, Ui.MONO);
        tv.setLetterSpacing(0.07f);
        tv.setSingleLine(true);
        tv.setPadding(Ui.dpi(8), Ui.dpi(4), Ui.dpi(8), Ui.dpi(4));
        return tv;
    }

    private static void styleChip(TextView tv, String text, int color) {
        if (text == null || text.isEmpty()) {
            tv.setVisibility(View.GONE);
            return;
        }
        tv.setVisibility(View.VISIBLE);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setBackground(Ui.roundRect(100f, Ui.alpha(color, 0.13f), Ui.alpha(color, 0.34f), 1f));
    }

    public void bind(final JSONObject t, final Listener l) {
        bound = t;
        listener = l;
        final long id = t.optLong("id", 0L);
        boolean done = t.optBoolean("done", false);
        int priority = t.optInt("priority", 1);

        int accent = done ? Ui.INK3 : (priority >= 2 ? Ui.PINK : Ui.accentFor(id));
        setAccent(accent);

        title.setText(t.optString("title", ""));
        title.setTextColor(done ? Ui.INK3 : Ui.INK);
        if (done) {
            title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            title.setPaintFlags(title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        }

        String det = t.optString("details", "").trim();
        if (det.isEmpty()) {
            details.setVisibility(View.GONE);
        } else {
            details.setVisibility(View.VISIBLE);
            details.setText(det.replace('\n', ' '));
        }

        check.setChecked(done, accent);

        // prazo
        String dueText = "";
        int dueColor = Ui.INK2;
        Integer dueDay = Ui.optInt(t, "due_day");
        String rel = t.optString("due_relation", "none");
        Integer days = Ui.optInt(t, "days_until");
        if (!done && dueDay != null) {
            if ("overdue".equals(rel)) {
                int late = days == null ? 1 : Math.max(1, -days);
                dueText = late == 1 ? "ATRASADA · 1 DIA" : "ATRASADA · " + late + " DIAS";
                dueColor = Ui.DANGER;
            } else if ("today".equals(rel)) {
                dueText = "VENCE HOJE";
                dueColor = Ui.CYAN;
            } else if ("tomorrow".equals(rel)) {
                dueText = "AMANHÃ";
                dueColor = Ui.VIOLET;
            } else {
                dueText = "PRAZO · " + Ui.formatDayMedium(dueDay).toUpperCase(new Locale("pt", "BR"));
                dueColor = "soon".equals(rel) ? Ui.VIOLET : Ui.INK2;
            }
        }
        styleChip(dueChip, dueText, dueColor);

        // prioridade (normal não mostra chip)
        if (done) {
            styleChip(prioChip, "", Ui.INK3);
        } else if (priority >= 2) {
            styleChip(prioChip, "ALTA", Ui.PINK);
        } else if (priority <= 0) {
            styleChip(prioChip, "BAIXA", Ui.INK3);
        } else {
            styleChip(prioChip, "", Ui.INK3);
        }

        // conclusão
        if (done) {
            long at = t.optLong("completed_at", 0L);
            Integer cday = Ui.optInt(t, "completed_day");
            String st = (at > 0 && cday != null) ? Ui.stamp(at, cday) : "";
            styleChip(doneChip, st.isEmpty() ? "CONCLUÍDA" : "CONCLUÍDA · " + st.toUpperCase(new Locale("pt", "BR")), Ui.CYAN);
        } else {
            styleChip(doneChip, "", Ui.CYAN);
        }

        fxKey = id + "|" + done + "|" + title.getText() + "|" + details.getText() + "|"
                + dueChip.getText() + "|" + prioChip.getText() + "|" + doneChip.getText();

        check.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (l != null) {
                    l.onToggle(t);
                }
            }
        });

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (l != null) {
                    l.onEdit(t);
                }
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (l != null) {
                    l.onMenu(t);
                }
                return true;
            }
        });
    }

    /** Círculo de conclusão desenhado (vazio → gradiente com visto). */
    static class CheckCircle extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path checkPath = new Path();
        private boolean checked;
        private int accent = Ui.CYAN;

        CheckCircle(Context c) {
            super(c);
            setClickable(true);
            setFocusable(true);
            stroke.setStyle(Paint.Style.STROKE);
            tick.setStyle(Paint.Style.STROKE);
            tick.setStrokeCap(Paint.Cap.ROUND);
            tick.setStrokeJoin(Paint.Join.ROUND);
            tick.setColor(0xFF07101E);
        }

        void setChecked(boolean on, int accentColor) {
            checked = on;
            accent = accentColor;
            invalidate();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            boolean pressed = isPressed();
            animate().cancel();
            animate().scaleX(pressed ? 0.86f : 1f).scaleY(pressed ? 0.86f : 1f)
                    .setDuration(pressed ? 70 : 140).start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f - Ui.dp(2);
            oval.set(cx - r, cy - r, cx + r, cy + r);
            if (checked) {
                fill.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                        new int[]{Ui.CYAN, Ui.mix(Ui.VIOLET, Ui.PINK, 0.35f)},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawOval(oval, fill);
                tick.setStrokeWidth(Ui.dp(2.2f));
                checkPath.reset();
                checkPath.moveTo(cx - r * 0.44f, cy + r * 0.02f);
                checkPath.lineTo(cx - r * 0.1f, cy + r * 0.36f);
                checkPath.lineTo(cx + r * 0.48f, cy - r * 0.32f);
                canvas.drawPath(checkPath, tick);
            } else {
                fill.setShader(null);
                fill.setColor(0x12FFFFFF);
                canvas.drawOval(oval, fill);
                stroke.setStrokeWidth(Math.max(1f, Ui.dp(1.7f)));
                stroke.setColor(Ui.alpha(accent, 0.75f));
                canvas.drawOval(oval, stroke);
            }
        }
    }
}
