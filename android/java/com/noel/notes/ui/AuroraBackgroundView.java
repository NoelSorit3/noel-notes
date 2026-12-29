package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/** Fundo aurora: gradientes suaves pré-renderizados num bitmap pequeno, com deriva lenta. */
public class AuroraBackgroundView extends View {

    private Bitmap cache;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Rect dst = new Rect();
    private float phase = 0f;
    private boolean running = false;
    private boolean active = true;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            phase += 0.038f;
            invalidate();
            handler.postDelayed(this, 70);
        }
    };

    public AuroraBackgroundView(Context c) {
        super(c);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setRunning(active && getVisibility() == VISIBLE);
    }

    @Override
    protected void onDetachedFromWindow() {
        setRunning(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        setRunning(active && visibility == VISIBLE && isAttachedToWindow());
    }

    /** Pausa a deriva quando a atividade sai de primeiro plano (economia de bateria). */
    public void setActive(boolean on) {
        active = on;
        setRunning(active && isAttachedToWindow() && getVisibility() == VISIBLE);
    }

    private void setRunning(boolean on) {
        if (on == running) {
            return;
        }
        running = on;
        handler.removeCallbacks(tick);
        if (on) {
            handler.postDelayed(tick, 70);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        build(w, h);
    }

    private void build(int w, int h) {
        if (cache != null) {
            cache.recycle();
            cache = null;
        }
        if (w <= 0 || h <= 0) {
            return;
        }
        // O fundo é difuso: renderizar em resolução reduzida economiza memória e bateria.
        int bw = Math.min(w, 640);
        int bh = Math.max(1, Math.round(bw * (h / (float) w)));
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        p.setShader(new LinearGradient(0, 0, bw, bh,
                new int[]{0xFF080B1A, 0xFF06070D, 0xFF070812},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, bh, p);

        blob(c, p, bw * 0.10f, bh * 0.08f, bw * 0.95f, Ui.CYAN, 0.24f);
        blob(c, p, bw * 0.98f, bh * 0.30f, bw * 0.80f, Ui.VIOLET, 0.24f);
        blob(c, p, bw * 0.72f, bh * 0.92f, bw * 0.75f, Ui.PINK, 0.11f);
        blob(c, p, bw * 0.10f, bh * 0.72f, bw * 0.80f, Ui.mix(Ui.CYAN, 0xFF2F5BFF, 0.55f), 0.17f);

        // grade técnica discreta
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, bw / 640f));
        p.setColor(0x0BFFFFFF);
        float step = bw / 16f;
        for (float x = step * 0.5f; x < bw; x += step) {
            c.drawLine(x, 0, x, bh, p);
        }
        for (float y = step * 0.5f; y < bh; y += step) {
            c.drawLine(0, y, bw, y, p);
        }

        // vinheta para aprofundar as bordas
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(bw * 0.5f, bh * 0.38f, Math.max(bw, bh) * 0.78f,
                new int[]{0x00000000, 0x0006070D, 0xC206070D},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, bh, p);

        cache = bmp;
    }

    private static void blob(Canvas c, Paint p, float cx, float cy, float r, int rgb, float a) {
        int base = 0xFF000000 | rgb;
        p.setShader(new RadialGradient(cx, cy, r,
                new int[]{Ui.alpha(base, a), Ui.alpha(base, a * 0.45f), 0x00000000},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        canvas.drawColor(Ui.BG);
        if (cache == null || cache.isRecycled()) {
            return;
        }
        float dx = (float) Math.sin(phase) * Ui.dp(11);
        float dy = (float) Math.cos(phase * 0.73f) * Ui.dp(7);
        float zoom = 1.10f;
        dst.set(0, 0, w, h);
        canvas.save();
        canvas.translate(dx - w * 0.05f, dy - h * 0.05f);
        canvas.scale(zoom, zoom);
        canvas.drawBitmap(cache, null, dst, paint);
        canvas.restore();
    }
}
