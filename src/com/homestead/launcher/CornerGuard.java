/*
 * Homestead - a replacement home screen for Fire TV.
 * Copyright (C) 2026 Homestead contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms
 * of the GNU General Public License as published by the Free Software Foundation, either
 * version 3 of the License, or (at your option) any later version. It is distributed in
 * the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General
 * Public License for more details. You should have received a copy of the GNU General
 * Public License along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.homestead.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OLED corner watermark protection: places non-touchable, non-focusable black or feathered
 * dark patches over fixed corner watermarks (e.g. Bilibili top-left / top-right logos) so
 * static bright pixels do not burn into OLED panels.
 *
 * Supports continuous masking (interval = 0) or periodic 1-second pulses every 1..60 seconds.
 */
public final class CornerGuard {

    private static final String TAG = "Homestead";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long PULSE_SHOW_MS = 1000L;

    private static final int TOP_LEFT = 0;
    private static final int TOP_RIGHT = 1;
    private static final int BOTTOM_LEFT = 2;
    private static final int BOTTOM_RIGHT = 3;

    private static final CornerPatchView[] PATCHES = new CornerPatchView[4];
    private static WindowManager patchWm;

    private static Context appCtx;
    private static String foregroundPkg;
    private static String foregroundCls;
    private static String lastNonHomePkg;
    private static boolean homeOverlayUp;
    private static Boolean manualOverride;
    private static boolean previewing;
    private static boolean guardActive;
    private static boolean pulseVisible = true;
    private static int activeIntervalSec = -1;

    private static final Runnable PULSE_TICK = new Runnable() {
        @Override
        public void run() {
            Context c = appCtx;
            if (c == null || !shouldShow(c)) {
                removeAllNow();
                return;
            }
            int interval = Prefs.cornerGuardIntervalSec(c);
            if (interval <= 0) {
                pulseVisible = true;
                activeIntervalSec = interval;
                renderPatches(c, false);
                return;
            }
            pulseVisible = !pulseVisible;
            if (pulseVisible) {
                // Re-attach fresh overlay windows on each pulse so Fire OS / Android TV
                // never loses the surface or drops below hardware video layers.
                if (renderPatches(c, true)) {
                    MAIN.postDelayed(this, PULSE_SHOW_MS);
                } else {
                    removeAllNow();
                }
            } else {
                detachAllPatchViews();
                MAIN.postDelayed(this, interval * 1000L);
            }
        }
    };

    private CornerGuard() { }

    private static boolean isTransientOverlayPackage(String pkg, String cls) {
        if (pkg == null || pkg.isEmpty()) return true;
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg)) return true;
        String lower = pkg.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".ime") || lower.contains("inputmethod") || lower.contains("keyboard")) {
            return true;
        }
        return false;
    }

    public static void onForegroundChanged(final Context c, final String pkg, final String cls,
                                           final boolean isHomeOverlayUp) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                homeOverlayUp = isHomeOverlayUp;
                if (isTransientOverlayPackage(pkg, cls)) {
                    syncNow(app);
                    return;
                }
                String self = app.getPackageName();
                if (self.equals(pkg)) {
                    // Ignore Homestead's own overlay views (CornerPatchView, OverlayPanelHost,
                    // dimmer, HUD) so showing our overlays never overwrites the foreground app.
                    if (cls != null && cls.endsWith("Activity")) {
                        foregroundPkg = pkg;
                        foregroundCls = cls;
                    }
                    syncNow(app);
                    return;
                }
                if (!pkg.equals(lastNonHomePkg)) {
                    lastNonHomePkg = pkg;
                    manualOverride = null;
                }
                foregroundPkg = pkg;
                foregroundCls = cls;
                syncNow(app);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    public static void onHomeOverlayChanged(final Context c, final boolean up) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                homeOverlayUp = up;
                syncNow(app);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    public static void sync(final Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            syncNow(app);
        } else {
            MAIN.post(new Runnable() {
                @Override
                public void run() { syncNow(app); }
            });
        }
    }

    public static void toggleManual(final Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                boolean next = !guardActive;
                manualOverride = Boolean.valueOf(next);
                syncNow(app);
                String msg = app.getString(next ? R.string.cg_hud_on : R.string.cg_hud_off);
                Toast.makeText(app, msg, Toast.LENGTH_SHORT).show();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    public static void removeAll() {
        Runnable task = new Runnable() {
            @Override
            public void run() {
                removeAllNow();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    private static void restartPulse(final Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                activeIntervalSec = -1;
                syncNow(app);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    private static boolean isOnHomeScreen(Context c) {
        if (homeOverlayUp || HomeRedirectService.isOverlayUp() || HomeWatchService.isOverlayUp()) {
            return true;
        }
        MainActivity act = HomeRedirectService.getLiveActivity();
        if (act != null && !act.isFinishing() && act.hasWindowFocus()) {
            return true;
        }
        String self = c.getPackageName();
        if (self.equals(foregroundPkg)) {
            return foregroundCls != null && foregroundCls.endsWith("Activity")
                    && !foregroundCls.endsWith("HdmiActivity");
        }
        return false;
    }

    private static boolean shouldShow(Context c) {
        if (previewing) return true;
        if (manualOverride != null) return manualOverride.booleanValue();
        int mode = Prefs.cornerGuardMode(c);
        if (mode == Prefs.CORNER_MODE_OFF) return false;
        if (isOnHomeScreen(c)) return false;
        if (mode == Prefs.CORNER_MODE_ALWAYS) return true;
        return Prefs.isCornerGuardApp(c, foregroundPkg);
    }

    private static void syncNow(Context c) {
        appCtx = c;
        if (!shouldShow(c)) {
            removeAllNow();
            return;
        }
        int interval = Prefs.cornerGuardIntervalSec(c);
        boolean needSchedule = !guardActive || activeIntervalSec != interval;

        if (interval <= 0) {
            MAIN.removeCallbacks(PULSE_TICK);
            pulseVisible = true;
            activeIntervalSec = interval;
            guardActive = renderPatches(c, false);
            return;
        }

        if (needSchedule) {
            MAIN.removeCallbacks(PULSE_TICK);
            pulseVisible = true;
            activeIntervalSec = interval;
            guardActive = renderPatches(c, true);
            if (guardActive) {
                MAIN.postDelayed(PULSE_TICK, PULSE_SHOW_MS);
            } else {
                activeIntervalSec = -1;
            }
        } else if (pulseVisible) {
            renderPatches(c, false);
        }
    }

    private static boolean renderPatches(Context c, boolean recreateForTop) {
        HomeRedirectService s = HomeRedirectService.getInstance();
        Context hostCtx = s != null ? s : HomeWatchService.getInstance();
        if (hostCtx == null) {
            detachAllPatchViews();
            return false;
        }
        WindowManager wm = (WindowManager) hostCtx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            detachAllPatchViews();
            return false;
        }
        if (patchWm != null && patchWm != wm) {
            detachAllPatchViews();
        }
        patchWm = wm;

        DisplayMetrics dm = hostCtx.getResources().getDisplayMetrics();
        int w = Math.max(AppModel.dp(hostCtx, 64), dm.widthPixels * Prefs.cornerGuardWidthPct(c) / 100);
        int h = Math.max(AppModel.dp(hostCtx, 36), dm.heightPixels * Prefs.cornerGuardHeightPct(c) / 100);
        int alpha = Math.round(Prefs.cornerGuardOpacityPct(c) * 255f / 100f);
        int style = Prefs.cornerGuardStyle(c);
        int corners = Prefs.cornerGuardCorners(c);

        boolean[] want = new boolean[4];
        want[TOP_LEFT] = (corners == Prefs.CORNERS_TOP_BOTH || corners == Prefs.CORNERS_TOP_LEFT || corners == Prefs.CORNERS_ALL);
        want[TOP_RIGHT] = (corners == Prefs.CORNERS_TOP_BOTH || corners == Prefs.CORNERS_TOP_RIGHT || corners == Prefs.CORNERS_ALL);
        want[BOTTOM_LEFT] = (corners == Prefs.CORNERS_ALL);
        want[BOTTOM_RIGHT] = (corners == Prefs.CORNERS_ALL);

        boolean anyAttached = false;
        for (int i = 0; i < 4; i++) {
            if (!want[i]) {
                detachPatch(i);
                continue;
            }
            CornerPatchView v = PATCHES[i];
            if (!recreateForTop && v != null && v.getParent() != null) {
                v.configure(i, alpha, style);
                v.setVisibility(View.VISIBLE);
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) v.getLayoutParams();
                if (lp.width != w || lp.height != h) {
                    lp.width = w;
                    lp.height = h;
                    try { wm.updateViewLayout(v, lp); } catch (Throwable ignored) { }
                }
                anyAttached = true;
                continue;
            }

            detachPatch(i);
            v = new CornerPatchView(hostCtx, i, alpha, style);
            if (attachPatch(wm, v, i, w, h)) {
                PATCHES[i] = v;
                anyAttached = true;
            }
        }
        return anyAttached;
    }

    private static boolean attachPatch(WindowManager wm, CornerPatchView v, int corner, int w, int h) {
        int gravity;
        switch (corner) {
            case TOP_LEFT: gravity = Gravity.TOP | Gravity.LEFT; break;
            case TOP_RIGHT: gravity = Gravity.TOP | Gravity.RIGHT; break;
            case BOTTOM_LEFT: gravity = Gravity.BOTTOM | Gravity.LEFT; break;
            default: gravity = Gravity.BOTTOM | Gravity.RIGHT; break;
        }
        int[] types = (Build.VERSION.SDK_INT >= 26)
                ? new int[]{ WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                             WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY }
                : new int[]{ WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                             WindowManager.LayoutParams.TYPE_SYSTEM_ALERT };
        for (int i = 0; i < types.length; i++) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    w, h, types[i],
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = gravity;
            try {
                wm.addView(v, lp);
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "add corner guard type " + types[i] + " failed: " + t);
                try { wm.removeViewImmediate(v); } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private static void detachPatch(int idx) {
        CornerPatchView v = PATCHES[idx];
        PATCHES[idx] = null;
        if (v == null) return;
        v.release();
        try {
            v.setVisibility(View.GONE);
            if (patchWm != null && v.getParent() != null) {
                try {
                    patchWm.removeViewImmediate(v);
                } catch (IllegalArgumentException ignored) {
                } catch (Throwable t) {
                    try { patchWm.removeView(v); } catch (Throwable ignored) { }
                }
            }
            ViewParent p = v.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).removeView(v);
            }
        } catch (Throwable ignored) { }
    }

    private static void detachAllPatchViews() {
        for (int i = 0; i < 4; i++) {
            detachPatch(i);
        }
        patchWm = null;
    }

    private static void removeAllNow() {
        MAIN.removeCallbacks(PULSE_TICK);
        detachAllPatchViews();
        guardActive = false;
        pulseVisible = false;
        activeIntervalSec = -1;
    }

    /**
     * Renders a single corner mask.
     * Soft style builds a cached bitmap with a rectangular solid opaque core covering the entire
     * corner watermark region and smooth cosine-feathered inner borders.
     */
    private static final class CornerPatchView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private Bitmap cachedBmp;
        private int corner;
        private int alpha;
        private int style;
        private int lastW = -1, lastH = -1, lastCorner = -1, lastAlpha = -1, lastStyle = -1;

        CornerPatchView(Context c, int corner, int alpha, int style) {
            super(c);
            configure(corner, alpha, style);
        }

        void configure(int corner, int alpha, int style) {
            if (this.corner == corner && this.alpha == alpha && this.style == style) return;
            this.corner = corner;
            this.alpha = alpha;
            this.style = style;
            lastAlpha = -1;
            invalidate();
        }

        void release() {
            if (cachedBmp != null) {
                cachedBmp.recycle();
                cachedBmp = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            release();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (style == Prefs.CORNER_STYLE_SOLID) {
                release();
                paint.setShader(null);
                paint.setColor(Color.argb(alpha, 0, 0, 0));
                float r = AppModel.dp(getContext(), 10);
                boolean left = (corner == TOP_LEFT || corner == BOTTOM_LEFT);
                boolean top = (corner == TOP_LEFT || corner == TOP_RIGHT);
                rect.set(left ? -r : 0, top ? -r : 0, left ? w : w + r, top ? h : h + r);
                canvas.drawRoundRect(rect, r, r, paint);
                return;
            }

            if (cachedBmp == null || lastW != w || lastH != h
                    || lastCorner != corner || lastAlpha != alpha || lastStyle != style) {
                lastW = w;
                lastH = h;
                lastCorner = corner;
                lastAlpha = alpha;
                lastStyle = style;
                rebuildSoftBitmap(w, h);
            }
            if (cachedBmp != null) {
                canvas.drawBitmap(cachedBmp, 0f, 0f, null);
            }
        }

        private void rebuildSoftBitmap(int w, int h) {
            release();
            boolean left = (corner == TOP_LEFT || corner == BOTTOM_LEFT);
            boolean top = (corner == TOP_LEFT || corner == TOP_RIGHT);

            float featherX = Math.min(w * 0.22f, AppModel.dp(getContext(), 14));
            float featherY = Math.min(h * 0.22f, AppModel.dp(getContext(), 12));
            float solidW = w - featherX;
            float solidH = h - featherY;

            float[] fx = new float[w];
            for (int x = 0; x < w; x++) {
                float dx = left ? x : (w - 1 - x);
                if (dx <= solidW || featherX <= 0f) {
                    fx[x] = 1f;
                } else {
                    float t = Math.max(0f, Math.min(1f, (w - 1 - dx) / featherX));
                    fx[x] = t * t * (3f - 2f * t);
                }
            }

            float[] fy = new float[h];
            for (int y = 0; y < h; y++) {
                float dy = top ? y : (h - 1 - y);
                if (dy <= solidH || featherY <= 0f) {
                    fy[y] = 1f;
                } else {
                    float t = Math.max(0f, Math.min(1f, (h - 1 - dy) / featherY));
                    fy[y] = t * t * (3f - 2f * t);
                }
            }

            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                float rowF = alpha * fy[y];
                int rowOff = y * w;
                for (int x = 0; x < w; x++) {
                    int a = Math.round(rowF * fx[x]);
                    pixels[rowOff + x] = (a << 24);
                }
            }
            cachedBmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
        }
    }

    // ---------------------------------------------------------------- settings UI

    static String modeLabel(Context c) {
        int m = Prefs.cornerGuardMode(c);
        if (m == Prefs.CORNER_MODE_AUTO) return c.getString(R.string.cg_mode_auto);
        if (m == Prefs.CORNER_MODE_ALWAYS) return c.getString(R.string.cg_mode_always);
        return c.getString(R.string.v_off);
    }

    static String appsSummary(Context c) {
        int count = Prefs.cornerGuardApps(c).size();
        return count == 0
                ? c.getString(R.string.cg_apps_none)
                : c.getString(R.string.cg_apps_count, count);
    }

    static String intervalLabel(Context c) {
        int sec = Prefs.cornerGuardIntervalSec(c);
        return sec <= 0
                ? c.getString(R.string.cg_interval_always)
                : c.getString(R.string.cg_interval_fmt, sec);
    }

    private static String cornersLabel(Context c) {
        switch (Prefs.cornerGuardCorners(c)) {
            case Prefs.CORNERS_TOP_LEFT: return c.getString(R.string.cg_pos_top_left);
            case Prefs.CORNERS_TOP_RIGHT: return c.getString(R.string.cg_pos_top_right);
            case Prefs.CORNERS_ALL: return c.getString(R.string.cg_pos_all);
            default: return c.getString(R.string.cg_pos_top_both);
        }
    }

    private static String styleLabel(Context c) {
        return Prefs.cornerGuardStyle(c) == Prefs.CORNER_STYLE_SOLID
                ? c.getString(R.string.cg_style_solid)
                : c.getString(R.string.cg_style_soft);
    }

    private static void autoEnableIfUnset(Context c, boolean forceWhenOff) {
        int cur = Prefs.cornerGuardMode(c);
        if (cur == Prefs.CORNER_MODE_OFF && (forceWhenOff || !Prefs.hasExplicitCornerGuardMode(c))) {
            Prefs.setCornerGuardMode(c, Prefs.CORNER_MODE_AUTO);
        }
    }

    public static View buildPanel(final Context c, final SettingsPanel.Host host, final Runnable onChanged) {
        final Panel p = new Panel(c, c.getString(R.string.set_corner_guard),
                c.getString(R.string.cg_sub), Panel.SHEET);

        p.root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                previewing = true;
                restartPulse(c);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                previewing = false;
                restartPulse(c);
            }
        });

        final Panel.Row modeRow = p.addRow(c.getString(R.string.cg_mode), modeLabel(c), null);
        modeRow.setHelp(c.getString(R.string.cg_mode_help));
        modeRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = (Prefs.cornerGuardMode(c) + 1) % 3;
                Prefs.setCornerGuardMode(c, next);
                manualOverride = null;
                modeRow.setValue(modeLabel(c));
                sync(c);
                if (onChanged != null) onChanged.run();
            }
        });

        final Runnable syncModeLabel = new Runnable() {
            @Override
            public void run() {
                modeRow.setValue(modeLabel(c));
            }
        };

        final Panel.Row appsRow = p.addRow(c.getString(R.string.cg_apps), appsSummary(c), null).opens();
        appsRow.setValueColor(0xFF8FA3B8);
        appsRow.setHelp(c.getString(R.string.cg_apps_help));
        final Runnable refreshApps = new Runnable() {
            @Override
            public void run() {
                appsRow.setValue(appsSummary(c));
                syncModeLabel.run();
                if (onChanged != null) onChanged.run();
            }
        };
        appsRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.showPanel(buildAppPicker(c, host, refreshApps));
            }
        });

        final Panel.Row intervalRow = p.addRow(c.getString(R.string.cg_interval), intervalLabel(c), null).opens();
        intervalRow.setHelp(c.getString(R.string.cg_interval_help));
        final Runnable refreshInterval = new Runnable() {
            @Override
            public void run() {
                if (Prefs.cornerGuardIntervalSec(c) > 0) {
                    autoEnableIfUnset(c, true);
                } else {
                    autoEnableIfUnset(c, false);
                }
                intervalRow.setValue(intervalLabel(c));
                syncModeLabel.run();
                sync(c);
                if (onChanged != null) onChanged.run();
            }
        };
        intervalRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.showPanel(buildIntervalPicker(c, host, refreshInterval));
            }
        });
        intervalRow.cell.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
                    return false;
                }
                if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                    int delta = (code == KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : -1;
                    int next = Math.max(0, Math.min(60, Prefs.cornerGuardIntervalSec(c) + delta));
                    Prefs.setCornerGuardIntervalSec(c, next);
                    refreshInterval.run();
                }
                return true;
            }
        });

        final Panel.Row posRow = p.addRow(c.getString(R.string.cg_pos), cornersLabel(c), null);
        posRow.setHelp(c.getString(R.string.cg_pos_help));
        posRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = (Prefs.cornerGuardCorners(c) + 1) % 4;
                Prefs.setCornerGuardCorners(c, next);
                autoEnableIfUnset(c, false);
                posRow.setValue(cornersLabel(c));
                syncModeLabel.run();
                restartPulse(c);
                if (onChanged != null) onChanged.run();
            }
        });

        final Panel.Row styleRow = p.addRow(c.getString(R.string.cg_style), styleLabel(c), null);
        styleRow.setHelp(c.getString(R.string.cg_style_help));
        styleRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = Prefs.cornerGuardStyle(c) == Prefs.CORNER_STYLE_SOFT
                        ? Prefs.CORNER_STYLE_SOLID : Prefs.CORNER_STYLE_SOFT;
                Prefs.setCornerGuardStyle(c, next);
                autoEnableIfUnset(c, false);
                styleRow.setValue(styleLabel(c));
                syncModeLabel.run();
                restartPulse(c);
                if (onChanged != null) onChanged.run();
            }
        });

        final int[] widths = { 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 34 };
        final Panel.Row widthRow = p.addRow(c.getString(R.string.cg_width),
                Prefs.cornerGuardWidthPct(c) + "%", null);
        widthRow.setHelp(c.getString(R.string.cg_size_help));
        widthRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = Prefs.cornerGuardWidthPct(c);
                int next = widths[0];
                for (int i = 0; i < widths.length; i++) {
                    if (widths[i] > cur) { next = widths[i]; break; }
                }
                Prefs.setCornerGuardWidthPct(c, next);
                autoEnableIfUnset(c, false);
                widthRow.setValue(next + "%");
                syncModeLabel.run();
                restartPulse(c);
                if (onChanged != null) onChanged.run();
            }
        });
        widthRow.cell.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                    int next = Math.max(8, Math.min(34,
                            Prefs.cornerGuardWidthPct(c) + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)));
                    Prefs.setCornerGuardWidthPct(c, next);
                    autoEnableIfUnset(c, false);
                    widthRow.setValue(next + "%");
                    syncModeLabel.run();
                    restartPulse(c);
                    if (onChanged != null) onChanged.run();
                }
                return true;
            }
        });

        final int[] heights = { 6, 8, 9, 10, 11, 12, 14, 16, 18, 20 };
        final Panel.Row heightRow = p.addRow(c.getString(R.string.cg_height),
                Prefs.cornerGuardHeightPct(c) + "%", null);
        heightRow.setHelp(c.getString(R.string.cg_size_help));
        heightRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = Prefs.cornerGuardHeightPct(c);
                int next = heights[0];
                for (int i = 0; i < heights.length; i++) {
                    if (heights[i] > cur) { next = heights[i]; break; }
                }
                Prefs.setCornerGuardHeightPct(c, next);
                autoEnableIfUnset(c, false);
                heightRow.setValue(next + "%");
                syncModeLabel.run();
                restartPulse(c);
                if (onChanged != null) onChanged.run();
            }
        });
        heightRow.cell.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                    int next = Math.max(6, Math.min(22,
                            Prefs.cornerGuardHeightPct(c) + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)));
                    Prefs.setCornerGuardHeightPct(c, next);
                    autoEnableIfUnset(c, false);
                    heightRow.setValue(next + "%");
                    syncModeLabel.run();
                    restartPulse(c);
                    if (onChanged != null) onChanged.run();
                }
                return true;
            }
        });

        final int[] opacities = { 100, 90, 80, 65 };
        final Panel.Row opacityRow = p.addRow(c.getString(R.string.cg_opacity),
                Prefs.cornerGuardOpacityPct(c) + "%", null);
        opacityRow.setHelp(c.getString(R.string.cg_opacity_help));
        opacityRow.cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = Prefs.cornerGuardOpacityPct(c);
                int next = opacities[0];
                for (int i = 0; i < opacities.length; i++) {
                    if (opacities[i] == cur) {
                        next = opacities[(i + 1) % opacities.length];
                        break;
                    }
                }
                Prefs.setCornerGuardOpacityPct(c, next);
                autoEnableIfUnset(c, false);
                opacityRow.setValue(next + "%");
                syncModeLabel.run();
                restartPulse(c);
                if (onChanged != null) onChanged.run();
            }
        });

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            @Override
            public void run() { host.closePanel(); }
        });

        return p.root;
    }

    private static View buildIntervalPicker(final Context c, final SettingsPanel.Host host,
                                            final Runnable onChanged) {
        final Panel p = new Panel(c, c.getString(R.string.cg_interval), null, Panel.SHEET);

        final Panel.Row curStatus = p.addStatus(c.getString(R.string.cg_interval));
        curStatus.setValue(intervalLabel(c));

        p.addRow(c.getString(R.string.cg_interval_plus1), "", new Runnable() {
            @Override
            public void run() {
                int next = Math.min(60, Prefs.cornerGuardIntervalSec(c) + 1);
                Prefs.setCornerGuardIntervalSec(c, next);
                curStatus.setValue(intervalLabel(c));
                if (onChanged != null) onChanged.run();
            }
        });

        p.addRow(c.getString(R.string.cg_interval_minus1), "", new Runnable() {
            @Override
            public void run() {
                int next = Math.max(0, Prefs.cornerGuardIntervalSec(c) - 1);
                Prefs.setCornerGuardIntervalSec(c, next);
                curStatus.setValue(intervalLabel(c));
                if (onChanged != null) onChanged.run();
            }
        });

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            @Override
            public void run() { host.closePanel(); }
        });

        p.focusFirst();
        return p.root;
    }

    public static View buildAppPicker(final Context c, final SettingsPanel.Host host, final Runnable onChanged) {
        AppModel.ensureLoaded(c);
        final Panel p = new Panel(c, c.getString(R.string.cg_apps),
                c.getString(R.string.cg_apps_sub), Panel.SHEET);

        PackageManager pm = c.getPackageManager();
        String selfPkg = c.getPackageName();
        Map<String, String> labels = new HashMap<String, String>();
        List<AppModel.Item> all = AppModel.allItems();
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                AppModel.Item it = all.get(i);
                if (it.pkg != null && !it.pkg.equals(selfPkg) && it.type == AppModel.TYPE_APP) {
                    if (!labels.containsKey(it.pkg)) labels.put(it.pkg, it.label != null ? it.label : it.pkg);
                }
            }
        }
        try {
            List<ApplicationInfo> installed = pm.getInstalledApplications(0);
            for (int i = 0; i < installed.size(); i++) {
                ApplicationInfo ai = installed.get(i);
                if (ai == null || ai.packageName == null || ai.packageName.equals(selfPkg)) continue;
                boolean hasLaunch = pm.getLeanbackLaunchIntentForPackage(ai.packageName) != null
                        || pm.getLaunchIntentForPackage(ai.packageName) != null;
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && !hasLaunch
                        && !labels.containsKey(ai.packageName)) {
                    if (!Prefs.isBilibiliLikePackage(ai.packageName, null)
                            && !Prefs.isCornerGuardApp(c, ai.packageName)) {
                        continue;
                    }
                }
                if (!labels.containsKey(ai.packageName)) {
                    CharSequence cs = pm.getApplicationLabel(ai);
                    labels.put(ai.packageName, cs != null ? cs.toString() : ai.packageName);
                }
            }
        } catch (Throwable ignored) { }

        List<String> pkgs = new ArrayList<String>(labels.keySet());
        final Map<String, String> labelMap = labels;
        Collections.sort(pkgs, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                boolean ab = Prefs.isBilibiliLikePackage(a, labelMap.get(a));
                boolean bb = Prefs.isBilibiliLikePackage(b, labelMap.get(b));
                if (ab != bb) return ab ? -1 : 1;
                String la = labelMap.get(a);
                String lb = labelMap.get(b);
                return (la == null ? "" : la).compareToIgnoreCase(lb == null ? "" : lb);
            }
        });

        final List<Panel.Row> appRows = new ArrayList<Panel.Row>();
        final List<String> rowPkgs = new ArrayList<String>();
        p.addHeader(c.getString(R.string.set_remote_sec_apps));
        for (int i = 0; i < pkgs.size(); i++) {
            final String pkg = pkgs.get(i);
            String label = labelMap.get(pkg);
            boolean picked = Prefs.isCornerGuardApp(c, pkg);
            final Panel.Row row = p.addRow(label,
                    c.getString(picked ? R.string.v_on : R.string.v_off), null).asSwitch();
            try {
                Drawable icon = pm.getApplicationIcon(pkg);
                row.setIcon(icon);
            } catch (Throwable ignored) { }
            row.cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean nowOn = Prefs.toggleCornerGuardApp(c, pkg);
                    if (nowOn) autoEnableIfUnset(c, true);
                    row.setValue(c.getString(nowOn ? R.string.v_on : R.string.v_off));
                    sync(c);
                    if (onChanged != null) onChanged.run();
                }
            });
            appRows.add(row);
            rowPkgs.add(pkg);
        }

        p.addRow(c.getString(R.string.cg_detect_bili), "", new Runnable() {
            @Override
            public void run() {
                Set<String> bili = Prefs.detectBilibiliPackages(c);
                Set<String> current = Prefs.cornerGuardApps(c);
                current.addAll(bili);
                Prefs.setCornerGuardApps(c, current);
                if (!bili.isEmpty()) autoEnableIfUnset(c, true);
                for (int i = 0; i < rowPkgs.size(); i++) {
                    boolean on = current.contains(rowPkgs.get(i));
                    appRows.get(i).setValue(c.getString(on ? R.string.v_on : R.string.v_off));
                }
                sync(c);
                if (onChanged != null) onChanged.run();
                Toast.makeText(c, c.getString(R.string.cg_detect_bili_done, bili.size()),
                        Toast.LENGTH_SHORT).show();
            }
        }).setHelp(c.getString(R.string.cg_detect_bili_help));

        p.addRow(c.getString(R.string.cg_apps_clear), "", new Runnable() {
            @Override
            public void run() {
                Prefs.setCornerGuardApps(c, new HashSet<String>());
                String off = c.getString(R.string.v_off);
                for (int i = 0; i < appRows.size(); i++) {
                    appRows.get(i).setValue(off);
                }
                sync(c);
                if (onChanged != null) onChanged.run();
            }
        }).setHelp(c.getString(R.string.cg_apps_clear_help));

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            @Override
            public void run() { host.closePanel(); }
        });

        p.focusFirst();
        return p.root;
    }
}
