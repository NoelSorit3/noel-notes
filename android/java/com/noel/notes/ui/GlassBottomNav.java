package com.noel.notes.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

import com.noel.notes.R;

/** Navegação inferior de vidro com 4 abas; desenhada à mão para manter custo baixo. */
public class GlassBottomNav extends View {

    public static final float HEIGHT_DP = 64f;

    public interface Listener {
        void onTab(int index);
    }

    private static final int[] ICONS = {
            R.drawable.ic_note, R.drawable.ic_task, R.drawable.ic_calendar, R.drawable.ic_activity};
    private static final String[] LABELS = {"Notas", "Tarefas", "Calendário", "Atividade"};

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private final Drawable[] iconsOn = new Drawable[4];
    private final Drawable[] iconsOff = new Drawable[4];

    private int selected = 0;
    private float pillPos = 0f;
    private ValueAnimator pillAnim;
    private int downIndex = -1;
    private Listener listener;

    public GlassBottomNav(Context c) {
        super(c);
        setClickable(true);
        setContentDescription("Navegação principal");
        text.setTypeface(Ui.font(Ui.MONO));
        text.setTextSize(Ui.sp(9.5f));
        text.setTextAlign(Paint.Align.CENTER);
        pillStroke.setStyle(Paint.Style.STROKE);
        pillStroke.setStrokeWidth(Math.max(1f, Ui.dp(1)));
        for (int i = 0; i < 4; i++) {
            iconsOn[i] = Ui.icon(c, ICONS[i], Ui.mix(Ui.CYAN, 0xFFFFFFFF, 0.82f));
            iconsOff[i] = Ui.icon(c, ICONS[i], Ui.INK3);
        }
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setSelectedTab(int index) {
        if (index >= 0 && index < 4 && selected != index) {
            selected = index;
            animatePill(index);
            invalidate();
        }
    }

    public int getSelectedTab() {
        return selected;
    }

    private void animatePill(final int index) {
        if (pillAnim != null) {
            ValueAnimator old = pillAnim;
            pillAnim = null;
            old.cancel();
        }
        if (getWidth() <= 0 || Math.abs(pillPos - index) < 0.001f) {
            pillPos = index;
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(pillPos, index);
        a.setDuration(280);
        a.setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator an) {
                if (an != pillAnim) {
                    return;
                }
                pillPos = (Float) an.getAnimatedValue();
                invalidate();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator an) {
                if (an != pillAnim) {
                    return;
                }
                pillAnim = null;
                pillPos = index;
                invalidate();
            }
        });
        pillAnim = a;
        a.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pillAnim != null) {
            ValueAnimator old = pillAnim;
            pillAnim = null;
            old.cancel();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int usable = getHeight() - getPaddingBottom();
        float w = getWidth();
        if (usable <= 0 || w <= 0) {
            return;
        }
        float slot = w / 4f;

        line.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{0x00FFFFFF, 0x30FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, Math.max(1f, Ui.dp(1)), line);

        float pillW = Math.min(Ui.dp(68), slot - Ui.dp(10));
        float pillH = Ui.dp(32);
        float centerY = Ui.dp(22);
        float labelBaseline = Ui.dp(53);
        float iconSize = Ui.dp(22);

        // pílula desliza entre os encaixes; ícones e rótulos acendem no alvo
        float pillCx = slot * (pillPos + 0.5f);
        pill.set(pillCx - pillW * 0.5f, centerY - pillH * 0.5f, pillCx + pillW * 0.5f, centerY + pillH * 0.5f);
        pillFill.setShader(new LinearGradient(pill.left, pill.top, pill.right, pill.bottom,
                new int[]{Ui.alpha(Ui.CYAN, 0.26f), Ui.alpha(Ui.VIOLET, 0.19f)}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(pill, pillH * 0.5f, pillH * 0.5f, pillFill);
        pillStroke.setColor(Ui.alpha(Ui.CYAN, 0.6f));
        canvas.drawRoundRect(pill, pillH * 0.5f, pillH * 0.5f, pillStroke);

        for (int i = 0; i < 4; i++) {
            float cx = slot * (i + 0.5f);
            boolean on = i == selected;
            Drawable ic = on ? iconsOn[i] : iconsOff[i];
            if (ic != null) {
                int l = Math.round(cx - iconSize * 0.5f);
                int t = Math.round(centerY - iconSize * 0.5f);
                ic.setBounds(l, t, l + Math.round(iconSize), t + Math.round(iconSize));
                ic.draw(canvas);
            }
            text.setColor(on ? Ui.INK : Ui.INK3);
            canvas.drawText(LABELS[i], cx, labelBaseline, text);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int usable = getHeight() - getPaddingBottom();
        float slot = getWidth() / 4f;
        if (slot <= 0) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downIndex = (int) Math.floor(e.getX() / slot);
                if (downIndex < 0 || downIndex > 3 || e.getY() > usable) {
                    downIndex = -1;
                }
                return downIndex >= 0;
            case MotionEvent.ACTION_UP: {
                int idx = (int) Math.floor(e.getX() / slot);
                if (downIndex >= 0 && idx == downIndex && e.getY() <= usable) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    setSelectedTab(idx);
                    if (listener != null) {
                        listener.onTab(idx);
                    }
                }
                downIndex = -1;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                downIndex = -1;
                return true;
            default:
                return true;
        }
    }
}
