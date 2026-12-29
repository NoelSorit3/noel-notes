package com.noel.notes.ui;

import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/** Desfoque real via RenderEffect (API 31+); em APIs antigas a UI usa fallback opaco. */
public final class Blur {

    private Blur() {
    }

    public static boolean available() {
        return Build.VERSION.SDK_INT >= 31;
    }

    public static void apply(View v, float radiusPx) {
        if (v == null || radiusPx <= 0f) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            v.setRenderEffect(RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP));
        }
    }

    public static void clear(View v) {
        if (v != null && Build.VERSION.SDK_INT >= 31) {
            v.setRenderEffect(null);
        }
    }
}
