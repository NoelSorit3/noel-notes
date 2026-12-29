package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** FAB flutuante: halo suave, círculo com gradiente ciano→violeta→rosa e ícone escuro. */
public class FabView extends View {

    private static final float SIZE_DP = 62f;

    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private Drawable icon;
    private float press = 0f;

    public FabView(Context c, int iconRes) {
        super(c);
        icon = Ui.icon(c, iconRes, 0xFF07101E);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Ui.dp(1.2f));
        rim.setColor(0x66FFFFFF);
        setClickable(true);
        setFocusable(true);
    }

    public void setIcon(int res) {
        icon = Ui.icon(getContext(), res, 0xFF07101E);
        invalidate();
    }

    /** Pulso curto de escala para sinalizar a troca de aba. */
    public void pulse() {
        if (getWidth() <= 0) {
            return;
        }
        animate().cancel();
        setScaleX(0.84f);
        setScaleY(0.84f);
        animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(2.4f)).start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = Ui.dpi(SIZE_DP);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.5f;
        halo.setShader(new RadialGradient(cx, cy + r * 0.18f, r * 1.55f,
                new int[]{Ui.alpha(Ui.VIOLET, 0.48f), Ui.alpha(Ui.CYAN, 0.22f), 0x00000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean pressed = isPressed();
        animate().cancel();
        animate().scaleX(pressed ? 0.9f : 1f).scaleY(pressed ? 0.9f : 1f)
                .setDuration(pressed ? 80 : 160).start();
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
        float r = Math.min(w, h) * 0.38f;

        canvas.drawCircle(cx, cy, r * 1.6f, halo);

        oval.set(cx - r, cy - r, cx + r, cy + r);
        body.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                new int[]{Ui.CYAN, Ui.VIOLET, Ui.PINK},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawOval(oval, body);
        canvas.drawOval(oval, rim);

        if (icon != null) {
            int is = Math.round(r * 1.05f);
            int left = Math.round(cx - is * 0.5f);
            int top = Math.round(cy - is * 0.5f);
            icon.setBounds(left, top, left + is, top + is);
            icon.draw(canvas);
        }
    }
}
