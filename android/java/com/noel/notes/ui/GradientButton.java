package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Botão primário em gradiente (texto escuro), usado nas folhas e confirmações. */
public class GradientButton extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private String label;
    private int colorA = Ui.CYAN;
    private int colorB = Ui.VIOLET;
    private boolean shaderDirty = true;
    private boolean enabledState = true;

    public GradientButton(Context c, String label) {
        super(c);
        this.label = label == null ? "" : label;
        text.setTypeface(Ui.font(Ui.BOLD));
        text.setTextSize(Ui.sp(15f));
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0xFF07101E);
        setClickable(true);
        setFocusable(true);
    }

    public void setLabel(String s) {
        label = s == null ? "" : s;
        invalidate();
    }

    public void setColors(int a, int b) {
        colorA = a;
        colorB = b;
        shaderDirty = true;
        invalidate();
    }

    public void setEnabledState(boolean on) {
        if (enabledState != on) {
            enabledState = on;
            setEnabled(on);
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = Ui.dpi(50);
        int wMode = MeasureSpec.getMode(widthMeasureSpec);
        int w = wMode == MeasureSpec.UNSPECIFIED ? Ui.dpi(170) : MeasureSpec.getSize(widthMeasureSpec);
        int hMode = MeasureSpec.getMode(heightMeasureSpec);
        int hSize = hMode == MeasureSpec.UNSPECIFIED ? h : Math.max(h, MeasureSpec.getSize(heightMeasureSpec));
        setMeasuredDimension(w, hSize);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shaderDirty = true;
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean pressed = isPressed();
        animate().cancel();
        animate().scaleX(pressed ? 0.97f : 1f).scaleY(pressed ? 0.97f : 1f)
                .setDuration(pressed ? 70 : 140).start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (shaderDirty) {
            shaderDirty = false;
            fill.setShader(new LinearGradient(0, 0, w, h, new int[]{colorA, colorB},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        }
        rect.set(0, 0, w, h);
        float r = Ui.dp(16);
        fill.setAlpha(enabledState ? 255 : 90);
        canvas.drawRoundRect(rect, r, r, fill);
        text.setAlpha(enabledState ? 255 : 110);
        Paint.FontMetrics fm = text.getFontMetrics();
        float baseline = h * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(label, w * 0.5f, baseline, text);
    }
}
