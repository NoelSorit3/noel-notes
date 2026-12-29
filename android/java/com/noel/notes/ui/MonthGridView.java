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

/** Grade mensal 7×6 desenhada à mão: intensidade ciano→violeta→rosa→âmbar (nunca verde). */
public class MonthGridView extends View {

    public interface Listener {
        void onCell(JSONObject cell, int col, int row);
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private final float rowH;
    private final float padX;
    private final float padTop;
    private final int touchSlop;

    private JSONArray cells = new JSONArray();
    private int selectedDay = Integer.MIN_VALUE;
    private int today = 0;
    private float downX;
    private float downY;
    private Listener listener;

    public MonthGridView(Context c) {
        super(c);
        rowH = Ui.dp(60f);
        padX = Ui.dp(2f);
        padTop = Ui.dp(4f);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        dayPaint.setTypeface(Ui.font(Ui.MEDIUM));
        dayPaint.setTextSize(Ui.sp(13.5f));
        dayPaint.setTextAlign(Paint.Align.LEFT);
        countPaint.setTypeface(Ui.font(Ui.MONO));
        countPaint.setTextSize(Ui.sp(9f));
        countPaint.setTextAlign(Paint.Align.LEFT);
        setClickable(true);
        setContentDescription("Grade do mês");
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setData(JSONArray list, int todayDay, int selected) {
        cells = list == null ? new JSONArray() : list;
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

    public JSONObject findCell(int day) {
        for (int i = 0; i < cells.length(); i++) {
            JSONObject o = cells.optJSONObject(i);
            if (o != null && o.optInt("day", Integer.MIN_VALUE) == day) {
                return o;
            }
        }
        return null;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = resolveSize(Ui.dpi(320), widthMeasureSpec);
        int h = Math.round(padTop + 6 * rowH + Ui.dp(2f));
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    private static int levelFor(int total) {
        if (total <= 0) {
            return 0;
        }
        if (total <= 2) {
            return 1;
        }
        if (total <= 4) {
            return 2;
        }
        if (total <= 7) {
            return 3;
        }
        return 4;
    }

    private static int colorFor(int level) {
        if (level <= 1) {
            return Ui.CYAN;
        }
        if (level == 2) {
            return Ui.VIOLET;
        }
        if (level == 3) {
            return Ui.PINK;
        }
        return Ui.AMBER;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = Math.min(42, cells.length());
        float w = getWidth();
        if (w <= 0 || n == 0) {
            return;
        }
        float cellW = (w - padX * 2f) / 7f;
        float inset = Ui.dp(3f);
        float rad = Ui.dp(12f);

        for (int i = 0; i < 42; i++) {
            int col = i % 7;
            int row = i / 7;
            float left = padX + col * cellW;
            float top = padTop + row * rowH;
            rect.set(left + inset, top + inset, left + cellW - inset, top + rowH - inset);

            JSONObject cell = i < n ? cells.optJSONObject(i) : null;
            boolean inMonth = cell != null && cell.optBoolean("in_month", false);
            int day = cell == null ? Integer.MIN_VALUE : cell.optInt("day", Integer.MIN_VALUE);
            int total = cell == null ? 0 : cell.optInt("total", 0);
            int due = cell == null ? 0 : cell.optInt("due", 0);
            int level = inMonth ? levelFor(total) : 0;
            boolean isToday = cell != null && cell.optBoolean("is_today", false);
            boolean isSelected = day != Integer.MIN_VALUE && day == selectedDay;

            // fundo
            fill.setShader(null);
            if (inMonth && level > 0) {
                int accent = colorFor(level);
                fill.setColor(Ui.alpha(accent, 0.11f + level * 0.045f));
            } else if (inMonth) {
                fill.setColor(0x0AFFFFFF);
            } else {
                fill.setColor(0x00000000);
            }
            if (fill.getColor() != 0) {
                canvas.drawRoundRect(rect, rad, rad, fill);
            }

            if (isSelected) {
                stroke.setStrokeWidth(Ui.dp(1.8f));
                stroke.setColor(Ui.CYAN);
                canvas.drawRoundRect(rect, rad, rad, stroke);
            } else if (isToday) {
                stroke.setStrokeWidth(Math.max(1f, Ui.dp(1.1f)));
                stroke.setColor(0x88FFFFFF);
                canvas.drawRoundRect(rect, rad, rad, stroke);
            }

            if (cell == null) {
                continue;
            }

            // número do dia
            if (inMonth) {
                dayPaint.setTypeface(Ui.font(isToday || isSelected ? Ui.BOLD : Ui.MEDIUM));
                dayPaint.setColor(isToday ? Ui.CYAN : Ui.INK);
            } else {
                dayPaint.setTypeface(Ui.font(Ui.REGULAR));
                dayPaint.setColor(Ui.alpha(Ui.INK3, 0.5f));
            }
            dayPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(String.valueOf(cell.optInt("day_number", 0)),
                    rect.left + Ui.dp(8f), rect.top + Ui.dp(20f), dayPaint);

            // total de contribuições
            if (inMonth && total > 0) {
                countPaint.setColor(colorFor(level));
                countPaint.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(String.valueOf(total), rect.left + Ui.dp(9f), rect.bottom - Ui.dp(9f), countPaint);
            }

            // marcador de prazo de tarefa
            if (inMonth && due > 0) {
                dotPaint.setColor(Ui.AMBER);
                float cx = rect.right - Ui.dp(12f);
                float cy = rect.bottom - Ui.dp(13f);
                canvas.drawCircle(cx, cy, Ui.dp(3f), dotPaint);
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
                    float w = getWidth();
                    if (w > 0) {
                        float cellW = (w - padX * 2f) / 7f;
                        int col = (int) Math.floor((e.getX() - padX) / cellW);
                        int row = (int) Math.floor((e.getY() - padTop) / rowH);
                        if (col >= 0 && col < 7 && row >= 0 && row < 6) {
                            int idx = row * 7 + col;
                            JSONObject cell = idx < cells.length() ? cells.optJSONObject(idx) : null;
                            if (cell != null) {
                                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                if (listener != null) {
                                    listener.onCell(cell, col, row);
                                }
                            }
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
