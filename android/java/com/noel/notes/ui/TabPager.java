package com.noel.notes.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;

/**
 * Container das abas com troca por arrasto horizontal.
 *
 * As quatro páginas ficam sempre visíveis, deslocadas em translationX (a atual em 0, as outras
 * fora da tela) — sem relayout ao começar o arrasto. O arrasto segue o dedo; o solto decide por
 * distância (28% da largura) ou velocidade (fling). Filhos que rolam na horizontal, como os chips
 * e o heatmap, ficam com o gesto para si.
 */
public final class TabPager extends FrameLayout {

    public interface Listener {
        /** O arrasto confirmou a troca para outra aba; a animação de encaixe ainda vai rodar. */
        void onSwipeSelected(int index);

        /** Página 0 arrastada para a direita (revela a gaveta à esquerda): pull vai de 0 (fechada) a 1 (aberta). */
        void onEdgePull(float pull);

        /** Soltou o overdrag da página 0; open=true quando o gesto passou do limiar. */
        void onEdgeRelease(boolean open);
    }

    private static final float COMMIT_FRACTION = 0.28f;
    private static final float EDGE_DAMP = 0.22f;
    private static final float EDGE_COMMIT = 0.30f;
    private static final float MIN_FLING_DP = 520f;

    private final int touchSlop;
    private final int minFling;

    private Listener listener;
    private int current = 0;
    private float pos = 0f;

    private boolean dragging = false;
    private boolean downTracked = false;
    private int dragBase = 0;
    private float downX, downY, dragX;
    private float edgePull = 0f;
    private VelocityTracker vt;
    private ValueAnimator animator;

    public TabPager(Context c) {
        super(c);
        ViewConfiguration vc = ViewConfiguration.get(c);
        touchSlop = vc.getScaledTouchSlop();
        minFling = Math.round(MIN_FLING_DP * c.getResources().getDisplayMetrics().density);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public int getCurrent() {
        return current;
    }

    /** Troca a página atual; com animate=true desliza a partir de onde estiver. */
    public void setCurrent(int index, boolean animate) {
        int n = getChildCount();
        if (index < 0 || index >= n) {
            return;
        }
        dragging = false;
        downTracked = false;
        current = index;
        if (!animate || getWidth() <= 0 || Math.abs(pos - index) < 0.0005f) {
            cancelAnimator();
            pos = index;
            applyPositions();
        } else {
            animateTo(index);
        }
    }

    // ---------------------------------------------------------------- páginas

    private void applyPositions() {
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        if (w <= 0) {
            return;
        }
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            getChildAt(i).setTranslationX((i - pos) * w);
        }
    }

    private void cancelAnimator() {
        if (animator != null) {
            ValueAnimator old = animator;
            animator = null;
            old.cancel();
        }
    }

    private void animateTo(final int target) {
        cancelAnimator();
        final float from = pos;
        final float to = target;
        if (Math.abs(to - from) < 0.0005f) {
            pos = to;
            applyPositions();
            return;
        }
        float dist = Math.abs(to - from);
        long dur = (long) Math.max(150f, Math.min(300f, 150f + 130f * dist));
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(dur);
        a.setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator an) {
                if (an != animator) {
                    return;
                }
                pos = (Float) an.getAnimatedValue();
                applyPositions();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator an) {
                if (an != animator) {
                    return;
                }
                animator = null;
                pos = to;
                applyPositions();
            }
        });
        animator = a;
        a.start();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        applyPositions();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        recycleTracker();
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------- toque

    private void recycleTracker() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }

    private void trackDown(MotionEvent e) {
        cancelAnimator();
        if (Math.abs(pos - current) > 0.0005f) {
            pos = current;
            applyPositions();
        }
        downX = e.getX();
        downY = e.getY();
        downTracked = true;
        dragging = false;
        recycleTracker();
        vt = VelocityTracker.obtain();
        vt.addMovement(e);
    }

    private void beginDrag(float x) {
        dragging = true;
        dragBase = current;
        dragX = x;
        pos = current;
        edgePull = 0f;
    }

    private void updateDrag(float x) {
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int n = getChildCount();
        if (w <= 0 || n == 0) {
            return;
        }
        float dx = x - dragX;
        float raw = dragBase - dx / w;
        float pull = 0f;
        if (raw < 0f) {
            pull = Math.min(1f, -raw);
            raw = raw * EDGE_DAMP;
        } else if (raw > n - 1f) {
            raw = (n - 1f) + (raw - (n - 1f)) * EDGE_DAMP;
        }
        pos = raw;
        applyPositions();
        if (Math.abs(pull - edgePull) > 0.0004f) {
            edgePull = pull;
            if (listener != null) {
                listener.onEdgePull(edgePull);
            }
        }
    }

    private void finishDrag(MotionEvent e) {
        dragging = false;
        float vx = 0f;
        if (vt != null) {
            vt.addMovement(e);
            vt.computeCurrentVelocity(1000);
            vx = vt.getXVelocity();
        }
        if (edgePull > 0f) {
            // overdrag da primeira página: a decisão é abrir a gaveta ou voltar ao lugar
            float pull = edgePull;
            edgePull = 0f;
            boolean open = pull >= EDGE_COMMIT || vx >= minFling;
            if (listener != null) {
                listener.onEdgeRelease(open);
            }
            animateTo(0);
            return;
        }
        if (vt == null) {
            animateTo(dragBase);
            return;
        }
        int n = getChildCount();
        int target;
        if (vx <= -minFling) {
            target = (int) Math.ceil(pos - 0.0001f);
        } else if (vx >= minFling) {
            target = (int) Math.floor(pos + 0.0001f);
        } else if (Math.abs(pos - dragBase) >= COMMIT_FRACTION) {
            target = dragBase + (pos > dragBase ? 1 : -1);
        } else {
            target = dragBase;
        }
        target = Math.max(0, Math.min(n - 1, target));
        if (target != current) {
            current = target;
            if (listener != null) {
                listener.onSwipeSelected(target);
            }
        }
        animateTo(target);
    }

    private void abortDrag() {
        dragging = false;
        if (edgePull > 0f) {
            edgePull = 0f;
            if (listener != null) {
                listener.onEdgeRelease(false);
            }
        }
        animateTo(current);
    }

    private void resetTouch() {
        downTracked = false;
        dragging = false;
        recycleTracker();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            trackDown(e);
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!downTracked) {
                return false;
            }
            if (vt != null) {
                vt.addMovement(e);
            }
            if (dragging) {
                return true;
            }
            if (e.getPointerCount() > 1) {
                return false;
            }
            float dx = e.getX() - downX;
            float dy = e.getY() - downY;
            if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.1f) {
                if (!canDragFrom(downX, downY, dx)) {
                    return false;
                }
                beginDrag(e.getX());
                return true;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            resetTouch();
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                trackDown(e);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!downTracked) {
                    return false;
                }
                if (vt != null) {
                    vt.addMovement(e);
                }
                if (e.getPointerCount() > 1) {
                    if (dragging) {
                        abortDrag();
                    }
                    return true;
                }
                if (!dragging) {
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.1f
                            && canDragFrom(downX, downY, dx)) {
                        beginDrag(e.getX());
                    } else {
                        return true;
                    }
                }
                updateDrag(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    finishDrag(e);
                }
                resetTouch();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    abortDrag();
                }
                resetTouch();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (dragging) {
                    abortDrag();
                }
                return true;
            default:
                return true;
        }
    }

    // ---------------------------------------------------------------- filhos roláveis

    /** true se o gesto horizontal pode virar aba (nenhum filho sob o dedo consegue rolar nessa direção). */
    private boolean canDragFrom(float x, float y, float dx) {
        View hit = findHit(this, x, y);
        int dir = dx > 0 ? -1 : 1; // dedo para a direita → conteúdo rolaria para a esquerda
        while (hit != null && hit != this) {
            if (scrollsHorizontally(hit, dir)) {
                return false;
            }
            ViewParent p = hit.getParent();
            hit = (p instanceof View) ? (View) p : null;
        }
        return true;
    }

    private static boolean scrollsHorizontally(View v, int dir) {
        if (v instanceof HorizontalScrollView) {
            ViewGroup g = (ViewGroup) v;
            if (g.getChildCount() == 0) {
                return false;
            }
            View child = g.getChildAt(0);
            int viewport = g.getWidth() - g.getPaddingLeft() - g.getPaddingRight();
            int max = child.getWidth() + g.getPaddingLeft() + g.getPaddingRight() - g.getWidth();
            if (max <= 0 || viewport <= 0) {
                return false;
            }
            int sx = g.getScrollX();
            return dir > 0 ? sx < max - 1 : sx > 0;
        }
        return v.canScrollHorizontally(dir);
    }

    private static View findHit(ViewGroup g, float x, float y) {
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != VISIBLE) {
                continue;
            }
            float cx = x - c.getTranslationX() + g.getScrollX() - c.getLeft();
            float cy = y - c.getTranslationY() + g.getScrollY() - c.getTop();
            if (cx < 0f || cy < 0f || cx >= c.getWidth() || cy >= c.getHeight()) {
                continue;
            }
            if (c instanceof ViewGroup) {
                View deeper = findHit((ViewGroup) c, cx, cy);
                if (deeper != null) {
                    return deeper;
                }
            }
            return c;
        }
        return null;
    }
}
