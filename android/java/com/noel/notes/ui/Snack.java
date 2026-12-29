package com.noel.notes.ui;

import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** Aviso flutuante temporário com ação opcional (ex.: Desfazer). */
public final class Snack {

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static WeakReference<View> current = new WeakReference<>(null);
    private static Runnable currentDismiss;

    private Snack() {
    }

    public static void show(FrameLayout host, String message, String actionLabel, final Runnable action,
                            float bottomMarginPx) {
        if (host == null || message == null) {
            return;
        }
        dismissCurrent();

        final LinearLayout row = new LinearLayout(host.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dpi(16), Ui.dpi(12), Ui.dpi(12), Ui.dpi(12));
        GradientDrawable bg = Ui.roundRect(16f, 0xF2141929, 0x33FFFFFF, 1f);
        row.setBackground(bg);
        row.setElevation(Ui.dp(10));

        TextView msg = new TextView(host.getContext());
        msg.setText(message);
        Ui.tf(msg, 14f, Ui.INK, Ui.MEDIUM);
        msg.setMaxLines(3);
        row.addView(msg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Runnable close = new Runnable() {
            @Override
            public void run() {
                if (row.getParent() == host) {
                    row.animate().alpha(0f).translationY(Ui.dp(14)).setDuration(160)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    if (row.getParent() == host) {
                                        host.removeView(row);
                                    }
                                }
                            }).start();
                }
            }
        };

        if (actionLabel != null && action != null) {
            TextView act = new TextView(host.getContext());
            act.setText(actionLabel);
            Ui.tf(act, 12.5f, Ui.CYAN, Ui.MONO);
            act.setPadding(Ui.dpi(14), Ui.dpi(10), Ui.dpi(8), Ui.dpi(10));
            act.setClickable(true);
            Ui.bindClick(act, new Runnable() {
                @Override
                public void run() {
                    HANDLER.removeCallbacks(close);
                    close.run();
                    action.run();
                }
            });
            row.addView(act, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.leftMargin = Ui.dpi(14);
        lp.rightMargin = Ui.dpi(14);
        lp.bottomMargin = Math.round(bottomMarginPx);
        row.setAlpha(0f);
        row.setTranslationY(Ui.dp(16));
        host.addView(row, lp);
        row.animate().alpha(1f).translationY(0f).setDuration(180).start();

        current = new WeakReference<>(row);
        currentDismiss = close;
        HANDLER.postDelayed(close, actionLabel != null ? 4200 : 2600);
    }

    private static void dismissCurrent() {
        View v = current.get();
        if (currentDismiss != null) {
            HANDLER.removeCallbacks(currentDismiss);
        }
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
        current = new WeakReference<>(null);
        currentDismiss = null;
    }
}
