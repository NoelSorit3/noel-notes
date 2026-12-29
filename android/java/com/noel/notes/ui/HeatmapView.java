package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import org.json.JSONArray;
import org.json.JSONObject;

/** Mapa de contribuições estilo GitHub: 53 semanas × 7 dias, rolagem horizontal, verde só aqui. */
public class HeatmapView extends View {

    public interface Listener {
        void onSelect(int day, JSONObject cell);
    }

    public static final int WEEKS = 53;

    // Tons de verde do mapa (únicos verdes do app). Índice = nível 0..4.
    public static final int[] LEVEL_COLORS = {
            0xFF141B28, // 0: vazio
            0xFF0E4429, // 1: 1–2
            0xFF0D522F, // transição
            0xFF006D32, // 2: 3–4
            0xFF26A641, // 3: 5–7
            0xFF39D353, // 4: 8+
    };
    public static final int COLOR_FUTURE = 0xFF0C111B;

    private final int cell;
    private final int gap;
    private final int step;
    private final int left;
    private final int top;
    private final int touchSlop;

    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private JSONArray weeks = new JSONArray();
    private int today = 0;
    private int selectedDay = Integer.MIN_VALUE;
    private float downX;
    private float downY;
    private Listener listener;

    public HeatmapView(Context c) {
        super(c);
        cell = Ui.dpi(13);
        gap = Ui.dpi(3);
        step = cell + gap;
        left = Ui.dpi(28);
        top = Ui.dpi(18);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        ring.setStyle(Paint.Style.STROKE);
        label.setTypeface(Ui.font(Ui.MONO));
        label.setTextSize(Ui.sp(9f));
        label.setColor(Ui.INK3);
        label.setTextAlign(Paint.Align.LEFT);
        setClickable(true);
        setContentDescription("Mapa de contribuições das últimas 53 semanas");
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setData(JSONArray weeksArray, int todayDay, int selected) {
        weeks = weeksArray == null ? new JSONArray() : weeksArray;
        today = todayDay;
        selectedDay = selected;
        invalidate();
    }

    public void setSelectedDay(int day) {
        if (selectedDay != day) {
            selectedDay = day;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = Math.max(1, weeks.length());
        int desiredW = left + count * step + gap;
        int desiredH = top + 7 * step + gap;
        setMeasuredDimension(resolveSize(desiredW, widthMeasureSpec), resolveSize(desiredH, heightMeasureSpec));
    }

    private JSONObject cellAt(int w, int r) {
        JSONObject week = weeks.optJSONObject(w);
        if (week == null) {
            return null;
        }
        JSONArray days = week.optJSONArray("days");
        if (days == null || r < 0 || r >= days.length()) {
            return null;
        }
        return days.optJSONObject(r);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = weeks.length();
        if (n == 0) {
            return;
        }
        Paint.FontMetrics fm = label.getFontMetrics();
        float textOffset = -(fm.ascent + fm.descent) * 0.5f;

        // rótulos de mês
        int lastMonth = -1;
        float lastLabelEnd = -1f;
        for (int w = 0; w < n; w++) {
            JSONObject week = weeks.optJSONObject(w);
            if (week == null) {
                continue;
            }
            int month = week.optInt("month", 0);
            if (month != lastMonth) {
                lastMonth = month;
                float x = left + w * step;
                if (x > lastLabelEnd + Ui.dp(6) && month >= 1 && month <= 12) {
                    String name = Ui.MONTHS_SHORT[month - 1].toUpperCase(new java.util.Locale("pt", "BR"));
                    canvas.drawText(name, x, top - Ui.dp(6), label);
                    lastLabelEnd = x + label.measureText(name);
                }
            }
        }

        // rótulos de dia da semana (coluna 0 = domingo)
        String[] marks = {null, "Seg", null, "Qua", null, "Sex", null};
        label.setTextAlign(Paint.Align.LEFT);
        for (int r = 0; r < 7; r++) {
            if (marks[r] == null) {
                continue;
            }
            float y = top + r * step + cell * 0.5f + textOffset;
            canvas.drawText(marks[r], 0, y, label);
        }

        // células
        float rad = Ui.dp(3f);
        for (int w = 0; w < n; w++) {
            JSONObject week = weeks.optJSONObject(w);
            if (week == null) {
                continue;
            }
            JSONArray days = week.optJSONArray("days");
            if (days == null) {
                continue;
            }
            for (int r = 0; r < days.length() && r < 7; r++) {
                JSONObject d = days.optJSONObject(r);
                if (d == null) {
                    continue;
                }
                boolean future = d.optBoolean("future", false);
                int level = Math.max(0, Math.min(4, d.optInt("level", 0)));
                int color = future ? COLOR_FUTURE : LEVEL_COLORS[level == 0 ? 0 : level + 1];
                float x = left + w * step;
                float y = top + r * step;
                rect.set(x, y, x + cell, y + cell);
                box.setColor(color);
                canvas.drawRoundRect(rect, rad, rad, box);

                int day = d.optInt("day", 0);
                if (!future && day == today) {
                    ring.setStrokeWidth(Math.max(1f, Ui.dp(1.2f)));
                    ring.setColor(0xAAFFFFFF);
                    rect.set(x - Ui.dp(1), y - Ui.dp(1), x + cell + Ui.dp(1), y + cell + Ui.dp(1));
                    canvas.drawRoundRect(rect, rad + Ui.dp(1), rad + Ui.dp(1), ring);
                }
                if (!future && day == selectedDay) {
                    ring.setStrokeWidth(Math.max(1.5f, Ui.dp(1.7f)));
                    ring.setColor(Ui.CYAN);
                    float o = Ui.dp(1.4f);
                    rect.set(x - o, y - o, x + cell + o, y + cell + o);
                    canvas.drawRoundRect(rect, rad + o, rad + o, ring);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                return true;
            case MotionEvent.ACTION_UP: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) < touchSlop * 2 && Math.abs(dy) < touchSlop * 2) {
                    int w = (int) Math.floor((e.getX() - left) / (float) step);
                    int r = (int) Math.floor((e.getY() - top) / (float) step);
                    JSONObject d = cellAt(w, r);
                    if (d != null) {
                        boolean future = d.optBoolean("future", false);
                        int day = d.optInt("day", 0);
                        if (!future) {
                            selectedDay = day;
                            invalidate();
                        }
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (listener != null) {
                            listener.onSelect(day, d);
                        }
                    }
                }
                performClick();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
