package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/** Cartão de vidro: gradiente translúcido, brilho de acento, contorno hairline e tilt 3D opcional. */
public class GlassCardView extends FrameLayout {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Path strokePath = new Path();
    private final RectF rect = new RectF();

    private float radius;
    private int accent = Ui.CYAN;
    private float glowStrength = 0.14f;
    private boolean shaderDirty = true;
    private boolean glowDirty = true;

    private Fx3D.Tilt tilt;
    private float lightX = Float.NaN;
    private float lightY = Float.NaN;

    public GlassCardView(Context c) {
        super(c);
        setWillNotDraw(false);
        radius = Ui.dp(22);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, Ui.dp(1)));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
    }

    /** Liga o tilt 3D: o cartão afunda no lado tocado e volta com mola ao soltar. */
    public GlassCardView setTilt(boolean on) {
        if (on) {
            if (tilt == null) {
                tilt = new Fx3D.Tilt(this);
            } else {
                tilt.setEnabled(true);
            }
        } else if (tilt != null) {
            tilt.setEnabled(false);
        }
        return this;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (tilt == null || !tilt.isEnabled()) {
            return super.dispatchTouchEvent(ev);
        }
        boolean had = tilt.isActive();
        tilt.observe(ev);
        if (super.dispatchTouchEvent(ev)) {
            return true;
        }
        // nenhum filho consumiu (título, padding, prévia): o cartão segura o gesto para
        // continuar recebendo MOVE/UP/CANCEL e soltar o tilt com mola no fim
        int action = ev.getActionMasked();
        return action == MotionEvent.ACTION_DOWN || had || tilt.isActive();
    }

    /** Move o brilho do vidro para perto do dedo (nx, ny em -1..1). */
    public void setTiltLight(float nx, float ny) {
        if (Float.isNaN(lightX) || Math.abs(nx - lightX) > 0.06f || Math.abs(ny - lightY) > 0.06f) {
            lightX = nx;
            lightY = ny;
            glowDirty = true;
            invalidate();
        }
    }

    /** Devolve o brilho ao canto padrão. */
    public void clearTiltLight() {
        if (!Float.isNaN(lightX) || !Float.isNaN(lightY)) {
            lightX = Float.NaN;
            lightY = Float.NaN;
            glowDirty = true;
            invalidate();
        }
    }

    public void setAccent(int color) {
        if (accent != color) {
            accent = color;
            shaderDirty = true;
            invalidate();
        }
    }

    public void setRadiusDp(float r) {
        radius = Ui.dp(r);
        shaderDirty = true;
        invalidateOutline();
        invalidate();
    }

    public void setGlowStrength(float s) {
        glowStrength = s;
        glowDirty = true;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shaderDirty = true;
        glowDirty = true;
        invalidateOutline();
    }

    private void ensureShader(int w, int h) {
        if (w <= 0 || h <= 0 || (!shaderDirty && !glowDirty)) {
            return;
        }
        boolean base = shaderDirty;
        shaderDirty = false;
        glowDirty = false;
        if (base) {
            rect.set(0, 0, w, h);
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);

            fill.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0x1FFFFFFF, 0x0EFFFFFF, 0x12FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));

            stroke.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0x5AFFFFFF, 0x16FFFFFF, Ui.alpha(accent, 0.42f)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        }

        float gr = Math.max(w * 0.62f, Ui.dp(180));
        float gx = Float.isNaN(lightX) ? w * 0.08f : w * (0.08f + (lightX + 1f) * 0.40f);
        float gy = Float.isNaN(lightY) ? 0f : h * (0.5f + lightY * 0.5f);
        glow.setShader(new RadialGradient(gx, gy, gr,
                new int[]{Ui.alpha(accent, glowStrength), Ui.alpha(accent, glowStrength * 0.35f), 0x00000000},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            ensureShader(w, h);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(0, 0, w, h, fill);
            canvas.drawRect(0, 0, w, h, glow);
            canvas.restore();
            float inset = stroke.getStrokeWidth() * 0.5f;
            rect.set(inset, inset, w - inset, h - inset);
            strokePath.reset();
            strokePath.addRoundRect(rect, radius - inset, radius - inset, Path.Direction.CW);
            canvas.drawPath(strokePath, stroke);
        }
        super.onDraw(canvas);
    }
}
