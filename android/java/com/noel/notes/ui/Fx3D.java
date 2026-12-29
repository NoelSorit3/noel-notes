package com.noel.notes.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.WeakHashMap;

/**
 * Efeitos 3D leves para cartões: inclinação que acompanha o dedo (afunda no lado tocado e volta
 * devagar ao soltar), entrada em cascata e efeito de escada ao rolar. Usa só propriedades de
 * View (câmera, rotação, escala, translação) — sem camadas extras.
 */
public final class Fx3D {

    private static final float CAMERA_DP = 1400f;
    private static final float MAX_TILT = 3.5f;
    private static final float PRESS_SCALE = 1.006f;
    private static final WeakHashMap<View, Object> ENTERED = new WeakHashMap<>();

    // escada ao rolar: fração da altura do viewport/do item
    private static final float ROLL_SPAN_FRAC = 0.30f;
    private static final float ROLL_SPAN_MIN_DP = 120f;
    private static final float ROLL_SPAN_MAX_DP = 280f;
    private static final float ROLL_ITEM_SPAN = 0.65f;
    private static final float ROLL_OVERLAP_FRAC = 0.28f;
    private static final float ROLL_OVERLAP_CAP = 0.50f;
    private static final float ROLL_EXIT_FRAC = 0.35f;
    private static final float ROLL_EXIT_CAP = 0.65f;
    private static final float ROLL_SCALE_LOSS = 0.06f;
    private static final float ROLL_ALPHA_LOSS = 0.30f;

    private Fx3D() {
    }

    /**
     * Entrada em cascata: sobe, desrotaciona no eixo X e clareia. A chave evita repetir a
     * animação na mesma view (reciclagem de lista); chave nova reanima.
     */
    public static void enter(View v, Object key, int index) {
        if (v == null) {
            return;
        }
        if (key != null) {
            Object prev = ENTERED.get(v);
            if (key.equals(prev)) {
                return;
            }
            ENTERED.put(v, key);
        }
        v.animate().cancel();
        v.setCameraDistance(Ui.dp(CAMERA_DP));
        v.setAlpha(0f);
        v.setRotationX(-4f);
        v.setTranslationY(Ui.dp(8f));
        v.setScaleX(0.99f);
        v.setScaleY(0.99f);
        v.animate()
                .alpha(1f)
                .rotationX(0f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(Math.min(Math.max(index, 0), 8) * 38L)
                .setDuration(460L)
                .setInterpolator(new DecelerateInterpolator(1.5f))
                .start();
    }

    /** Estado de inclinação preso a um alvo (cartão de vidro ou contêiner Tilt3D). */
    public static final class Tilt {
        private final View target;
        private final float maxDeg;
        private boolean enabled = true;
        private boolean down = false;

        public Tilt(View target) {
            this(target, MAX_TILT);
        }

        public Tilt(View target, float maxDeg) {
            this.target = target;
            this.maxDeg = maxDeg;
            target.setCameraDistance(Ui.dp(CAMERA_DP));
        }

        public void setEnabled(boolean on) {
            enabled = on;
            if (!on && down) {
                release(false);
            }
        }

        /** true enquanto o dedo está sobre o alvo e o tilt aplicado. */
        public boolean isActive() {
            return down;
        }

        public boolean isEnabled() {
            return enabled;
        }

        /** Observa o evento sem consumir; chamar antes de repassar o toque para os filhos. */
        public void observe(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!enabled) {
                        return;
                    }
                    target.animate().cancel();
                    target.setAlpha(1f);
                    target.setTranslationY(0f);
                    down = true;
                    apply(e.getX(), e.getY());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (down) {
                        apply(e.getX(), e.getY());
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (down) {
                        release(true);
                    }
                    break;
                default:
                    break;
            }
        }

        private void apply(float x, float y) {
            float w = Math.max(1f, target.getWidth());
            float h = Math.max(1f, target.getHeight());
            float nx = clamp((x - w * 0.5f) / (w * 0.5f));
            float ny = clamp((y - h * 0.5f) / (h * 0.5f));
            // o lado tocado afunda: direita → rotationY+, base → rotationX-
            target.setRotationY(nx * maxDeg);
            target.setRotationX(-ny * maxDeg);
            target.setScaleX(PRESS_SCALE);
            target.setScaleY(PRESS_SCALE);
            if (target instanceof GlassCardView) {
                ((GlassCardView) target).setTiltLight(nx, ny);
            }
        }

        private void release(boolean animate) {
            down = false;
            if (target instanceof GlassCardView) {
                ((GlassCardView) target).clearTiltLight();
            }
            if (!animate) {
                target.animate().cancel();
                target.setRotationX(0f);
                target.setRotationY(0f);
                target.setScaleX(1f);
                target.setScaleY(1f);
                return;
            }
            target.animate()
                    .rotationX(0f)
                    .rotationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(0L)
                    .setDuration(420L)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .start();
        }

        private static float clamp(float v) {
            return Math.max(-1f, Math.min(1f, v));
        }
    }

    /** Envolve uma linha comum num contêiner que inclina o conjunto com o toque. */
    public static final class Tilt3D extends FrameLayout {
        private final Tilt tilt;

        public Tilt3D(Context c, View child) {
            super(c);
            setClipChildren(false);
            tilt = new Tilt(this, 2.5f);
            addView(child, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        public void setTiltEnabled(boolean on) {
            tilt.setEnabled(on);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (!tilt.isEnabled()) {
                return super.dispatchTouchEvent(ev);
            }
            boolean had = tilt.isActive();
            tilt.observe(ev);
            if (super.dispatchTouchEvent(ev)) {
                return true;
            }
            // ninguém abaixo consumiu (título, padding): segura o gesto para receber UP/CANCEL
            int action = ev.getActionMasked();
            return action == MotionEvent.ACTION_DOWN || had || tilt.isActive();
        }
    }

    /**
     * Devolve o próprio cartão quando ele já é um GlassCardView (liga o tilt); caso contrário
     * envolve num Tilt3D preservando as margens do LayoutParams original (pai LinearLayout).
     */
    public static View wrapTilt(Context c, View child) {
        if (child instanceof GlassCardView) {
            ((GlassCardView) child).setTilt(true);
            return child;
        }
        int top = 0;
        int bottom = 0;
        int left = 0;
        int right = 0;
        ViewGroup.LayoutParams raw = child.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) raw;
            top = m.topMargin;
            bottom = m.bottomMargin;
            left = m.leftMargin;
            right = m.rightMargin;
        }
        Tilt3D wrap = new Tilt3D(c, child);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        lp.leftMargin = left;
        lp.rightMargin = right;
        wrap.setLayoutParams(lp);
        return wrap;
    }

    /**
     * Escada ao rolar: o item que sobe pelo topo encolhe, desce um pouco sobre o seguinte (que
     * é desenhado depois e o cobre) e perde opacidade até sumir sob ele. O item que volta pelo
     * topo sai de trás do seguinte e reocupa o lugar. O chamador entrega um slot neutro por
     * item (o wrapper do adapter no ListView, ou wrapSlot num ScrollView) para não brigar com
     * tilt e entrada, que continuam no filho.
     */
    public static final class Roll {
        private final View viewport;
        private final ListView list;
        private final ArrayList<View> items = new ArrayList<>();
        private final ArrayList<ViewGroup> autoHosts = new ArrayList<>();
        private final ArrayList<View> autoSkips = new ArrayList<>();
        private final Runnable applyLater = new Runnable() {
            @Override
            public void run() {
                apply();
            }
        };

        private Roll(View viewport, ListView list) {
            this.viewport = viewport;
            this.list = list;
        }

        public static Roll onList(ListView list) {
            final Roll roll = new Roll(list, list);
            list.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(AbsListView view, int scrollState) {
                    roll.apply();
                }

                @Override
                public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                    roll.apply();
                }
            });
            return roll;
        }

        public static Roll onScroll(ScrollView scroll) {
            final Roll roll = new Roll(scroll, null);
            scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    roll.apply();
                }
            });
            // reconstrução de painel (removeAllViews + add) muda o layout sem rolar
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    roll.apply();
                }
            });
            return roll;
        }

        /** Itens do modo ScrollView, na ordem de cima para baixo. */
        public void add(View item) {
            if (item != null && !items.contains(item)) {
                items.add(item);
            }
        }

        public void clearItems() {
            items.clear();
        }

        /**
         * Filhos diretos de {@code host} participam do efeito (itens sem tilt/entrada própria,
         * como listas e painéis da gaveta). {@code skip} fica de fora (ex.: caixa de resultado
         * alta que precisa ficar parada para leitura).
         */
        public void auto(ViewGroup host) {
            auto(host, null);
        }

        public void auto(ViewGroup host, View skip) {
            if (host == null) {
                return;
            }
            autoHosts.add(host);
            autoSkips.add(skip);
        }

        /** Reaplica depois do próximo layout (mudança de dados, troca de aba, novo dia). */
        public void request() {
            viewport.removeCallbacks(applyLater);
            viewport.post(applyLater);
        }

        public void apply() {
            int vh = viewport.getHeight();
            if (vh <= 0) {
                return;
            }
            float span = Math.max(Ui.dp(ROLL_SPAN_MIN_DP),
                    Math.min(Ui.dp(ROLL_SPAN_MAX_DP), vh * ROLL_SPAN_FRAC));
            if (list != null) {
                int n = list.getChildCount();
                for (int i = 0; i < n; i++) {
                    View child = list.getChildAt(i);
                    if (child == null || child.getVisibility() != View.VISIBLE) {
                        continue;
                    }
                    applyItem(child, child.getTop(), child.getHeight(), span);
                }
                return;
            }
            for (int i = 0; i < items.size(); i++) {
                applyIfVisible(items.get(i), viewport, vh, span);
            }
            for (int h = 0; h < autoHosts.size(); h++) {
                ViewGroup host = autoHosts.get(h);
                View skip = autoSkips.get(h);
                if (host == null) {
                    continue;
                }
                int n = host.getChildCount();
                for (int i = 0; i < n; i++) {
                    View child = host.getChildAt(i);
                    if (child == null || child == skip) {
                        continue;
                    }
                    applyIfVisible(child, viewport, vh, span);
                }
            }
        }

        private static void applyIfVisible(View item, View viewport, int vh, float span) {
            if (item == null || item.getVisibility() != View.VISIBLE || item.getParent() == null) {
                return;
            }
            float top = topInViewport(item, viewport);
            float h = item.getHeight();
            if (h <= 0f || top + h <= 0f || top >= vh) {
                return;
            }
            applyItem(item, top, h, span);
        }

        private static float topInViewport(View item, View viewport) {
            float y = 0f;
            View v = item;
            while (v != null && v != viewport) {
                y += v.getTop();
                android.view.ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            }
            if (viewport instanceof ScrollView) {
                y -= viewport.getScrollY();
            }
            return y;
        }

        private static void applyItem(View item, float top, float h, float spanViewport) {
            if (h <= 0f) {
                return;
            }
            float span = Math.min(spanViewport, h * ROLL_ITEM_SPAN);
            float overlap = Math.min(h * ROLL_OVERLAP_FRAC, span * ROLL_OVERLAP_CAP);
            float exitWin = Math.min(h * ROLL_EXIT_FRAC, span * ROLL_EXIT_CAP);
            float p = clamp01(-top / span);
            float e = p * p * (3f - 2f * p);
            float bottom = top + h;
            float ex = clamp01(1f - bottom / exitWin);
            float exE = ex * ex * (3f - 2f * ex);
            float scale = 1f - ROLL_SCALE_LOSS * e;
            item.setScaleX(scale);
            item.setScaleY(scale);
            item.setTranslationY(e * overlap * (1f - exE));
            item.setAlpha((1f - ROLL_ALPHA_LOSS * e) * (1f - exE));
        }

        private static float clamp01(float v) {
            return v < 0f ? 0f : (v > 1f ? 1f : v);
        }
    }

    /**
     * Slot neutro para o Roll em itens de ScrollView: recebe as transformações de rolagem e
     * deixa tilt/entrada no filho. O chamador adiciona o slot ao pai com os LayoutParams dele.
     */
    public static FrameLayout wrapSlot(Context c, View child) {
        return wrapSlot(c, child, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static FrameLayout wrapSlot(Context c, View child, int childWidth, int childHeight) {
        FrameLayout slot = new FrameLayout(c);
        slot.setClipChildren(false);
        if (child.getParent() instanceof ViewGroup) {
            ((ViewGroup) child.getParent()).removeView(child);
        }
        slot.addView(child, new FrameLayout.LayoutParams(childWidth, childHeight));
        return slot;
    }
}
