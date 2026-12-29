package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Botão circular de vidro com ícone vetorial. */
public class GlassButton extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float size;
    private Drawable icon;
    private int tint;
    private boolean active = false;

    public GlassButton(Context c, int iconRes, int tintColor, float diameterDp) {
        super(c);
        size = Ui.dp(diameterDp);
        tint = tintColor;
        icon = Ui.icon(c, iconRes, tintColor);
        setClickable(true);
        setFocusable(true);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, Ui.dp(1)));
    }

    public void setIcon(int res) {
        icon = Ui.icon(getContext(), res, tint);
        invalidate();
    }

    public void setTint(int color) {
        tint = color;
        if (icon != null) {
            icon.setTint(color);
        }
        invalidate();
    }

    public void setActive(boolean on) {
        if (active != on) {
            active = on;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = Math.round(size);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean pressed = isPressed();
        animate().cancel();
        animate().scaleX(pressed ? 0.9f : 1f).scaleY(pressed ? 0.9f : 1f)
                .setDuration(pressed ? 80 : 140).start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.5f - stroke.getStrokeWidth();
        oval.set(cx - r, cy - r, cx + r, cy + r);
        fill.setColor(active ? Ui.alpha(tint, 0.22f) : 0x16FFFFFF);
        canvas.drawOval(oval, fill);
        stroke.setColor(active ? Ui.alpha(tint, 0.7f) : 0x2EFFFFFF);
        canvas.drawOval(oval, stroke);
        if (icon != null) {
            int is = Math.round(Math.min(w, h) * 0.48f);
            int left = Math.round(cx - is * 0.5f);
            int top = Math.round(cy - is * 0.5f);
            icon.setBounds(left, top, left + is, top + is);
            icon.draw(canvas);
        }
    }
}
