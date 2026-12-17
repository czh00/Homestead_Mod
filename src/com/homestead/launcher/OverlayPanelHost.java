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
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Displays Homestead settings/health/debloat/FireTV panels directly on top of the active
 * foreground app or HDMI feed via a focusable Accessibility/System overlay window, so
 * opening Settings does not kick the user back to the Home screen.
 */
public final class OverlayPanelHost {

    private static final String TAG = "Homestead";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static OverlayPanelHost active;

    private final Context ctx;
    private final WindowManager wm;
    private final FrameLayout root;
    private final List<View> panels = new ArrayList<View>();
    private final List<View> panelFocus = new ArrayList<View>();
    private String currentRootType;

    private final SettingsPanel.Host host = new SettingsPanel.Host() {
        @Override
        public void rebuildGrid() {
            HomeGrid.markLayoutDirty();
            HomeRedirectService hrs = HomeRedirectService.getInstance();
            if (hrs != null && hrs.getHome() != null) hrs.getHome().rebuild();
            HomeWatchService hws = HomeWatchService.getInstance();
            if (hws != null && hws.getHome() != null) hws.getHome().rebuild();
            MainActivity act = HomeRedirectService.getLiveActivity();
            if (act != null && !act.isFinishing()) act.rebuildGrid();
        }

        @Override
        public void showRow(String row) {
            // No-op while floating over another app; layout change will show when returning Home.
        }

        @Override
        public void showPanel(View v) {
            pushPanel(v);
        }

        @Override
        public void closePanel() {
            popPanel();
        }

        @Override
        public void focusStart() {
            dismiss();
        }
    };

    private final Runnable pendingDetach = new Runnable() {
        @Override
        public void run() {
            if (panels.isEmpty()) {
                detachImmediate();
            }
        }
    };

    private OverlayPanelHost(Context c, WindowManager wm) {
        this.ctx = c;
        this.wm = wm;
        this.root = new FrameLayout(c) {
            @Override
            public void onWindowFocusChanged(boolean hasWindowFocus) {
                super.onWindowFocusChanged(hasWindowFocus);
                if (hasWindowFocus && !panels.isEmpty()) {
                    View top = panels.get(panels.size() - 1);
                    if (top.findFocus() == null) {
                        top.requestFocus();
                    }
                }
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                if (RemoteActions.handleKeyEvent(ctx, e)) {
                    return true;
                }
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && !panels.isEmpty()) {
                    if (e.getAction() == KeyEvent.ACTION_UP) {
                        View top = panels.get(panels.size() - 1);
                        Object t = top.getTag();
                        if (t instanceof HomeGrid.BackHandler
                                && ((HomeGrid.BackHandler) t).onBack()) {
                            return true;
                        }
                        popPanel();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        this.root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    public static boolean isShowing() {
        return active != null && active.root.getParent() != null;
    }

    /**
     * Opens the requested panel type in-place over the current foreground screen.
     * Pressing the same panel shortcut while it is already open toggles it closed.
     * @return true if displayed (or toggled closed) via overlay, false if overlay window unavailable.
     */
    public static boolean open(final Context c, final String panelType) {
        final Context serviceCtx = resolveOverlayContext(c);
        if (serviceCtx == null) return false;
        final WindowManager wm = (WindowManager) serviceCtx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return false;

        Lang.apply(serviceCtx);
        AppModel.ensureLoaded(serviceCtx);

        if (active != null && active.root.getParent() != null && !active.panels.isEmpty()) {
            if (panelType != null && panelType.equals(active.currentRootType)) {
                dismiss();
                return true;
            }
            dismiss();
        }

        OverlayPanelHost overlay = new OverlayPanelHost(serviceCtx, wm);
        overlay.currentRootType = panelType;
        if (!overlay.attachWindow()) {
            return false;
        }
        active = overlay;

        View panel = buildPanel(serviceCtx, overlay.host, panelType);
        if (panel == null) {
            dismiss();
            return false;
        }
        overlay.pushPanel(panel);

        // Keep global screen dimmer mask on top of our newly attached panel overlay
        if (Prefs.screenBrightness(serviceCtx) < 100) {
            RemoteActions.ensureDimmerOnTop(serviceCtx);
        }
        return true;
    }

    public static void dismiss() {
        MAIN.removeCallbacksAndMessages(null);
        if (active != null) {
            active.detachImmediate();
        }
    }

    private static Context resolveOverlayContext(Context c) {
        HomeRedirectService hrs = HomeRedirectService.getInstance();
        if (hrs != null) return hrs;
        HomeWatchService hws = HomeWatchService.getInstance();
        if (hws != null && HomeWatchService.overlayPermitted(c)) return hws;
        return null;
    }

    private static View buildPanel(Context c, SettingsPanel.Host host, String panelType) {
        if ("settings".equals(panelType)) {
            return SettingsPanel.build(c, host);
        } else if ("health".equals(panelType)) {
            return HealthPanel.build(c, host);
        } else if ("debloat".equals(panelType)) {
            return DebloatPanel.build(c, host);
        } else if ("firetv".equals(panelType)) {
            return FireTvSettingsPanel.build(c, host);
        } else if ("setup".equals(panelType)) {
            return SetupPanel.build(c, host);
        } else if ("inputs".equals(panelType)) {
            return InputChooserActivity.buildPanel(c, new Runnable() {
                @Override
                public void run() {
                    host.closePanel();
                }
            });
        } else if ("quick_apps".equals(panelType)) {
            return QuickAppsPanel.buildMenu(c, host, new Runnable() {
                @Override
                public void run() {
                    host.closePanel();
                }
            });
        } else if ("corner_guard".equals(panelType)) {
            return CornerGuard.buildPanel(c, host, null);
        }
        return SettingsPanel.build(c, host);
    }

    private boolean attachWindow() {
        int[] types = (Build.VERSION.SDK_INT >= 26)
                ? new int[]{ WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                             WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY }
                : new int[]{ WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                             WindowManager.LayoutParams.TYPE_SYSTEM_ALERT };
        for (int i = 0; i < types.length; i++) {
            try {
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        types[i],
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                wm.addView(root, lp);
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "OverlayPanelHost window type " + types[i] + " refused: " + t);
                try { wm.removeViewImmediate(root); } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private void pushPanel(final View v) {
        MAIN.removeCallbacks(pendingDetach);
        View under = panels.isEmpty() ? null : panels.get(panels.size() - 1);
        if (under != null) panelFocus.set(panelFocus.size() - 1, under.findFocus());
        if (under instanceof ViewGroup) {
            ((ViewGroup) under).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        if (under != null) under.setVisibility(View.INVISIBLE);
        root.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panels.add(v);
        panelFocus.add(null);
        v.requestFocus();
        v.post(new Runnable() {
            @Override
            public void run() {
                if (!v.hasFocus()) v.requestFocus();
            }
        });
    }

    private void popPanel() {
        if (panels.isEmpty()) {
            detachImmediate();
            return;
        }
        View top = panels.remove(panels.size() - 1);
        panelFocus.remove(panelFocus.size() - 1);
        root.removeView(top);
        if (panels.isEmpty()) {
            // Defer actual window removal by one post tick so a closePanel() + showPanel()
            // replacement (such as switching language) stays seamless without window flicker.
            MAIN.post(pendingDetach);
            return;
        }
        final View below = panels.get(panels.size() - 1);
        below.setVisibility(View.VISIBLE);
        if (below instanceof ViewGroup) {
            ((ViewGroup) below).setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        }
        final View was = panelFocus.get(panelFocus.size() - 1);
        below.post(new Runnable() {
            @Override
            public void run() {
                boolean attached = Build.VERSION.SDK_INT >= 19
                        ? below.isAttachedToWindow() : below.getParent() != null;
                if (!attached) return;
                if (was == null || (Build.VERSION.SDK_INT >= 19 ? !was.isAttachedToWindow() : was.getParent() == null)
                        || !was.requestFocus()) {
                    below.requestFocus();
                }
            }
        });
    }

    private void detachImmediate() {
        MAIN.removeCallbacks(pendingDetach);
        RemoteActions.setKeyCapturing(ctx, false, null);
        panels.clear();
        panelFocus.clear();
        if (root.getParent() != null) {
            try {
                wm.removeViewImmediate(root);
            } catch (Throwable t) {
                try { wm.removeView(root); } catch (Throwable ignored) { }
            }
        }
        if (active == this) {
            active = null;
        }
        if (Prefs.screenBrightness(ctx) < 100) {
            RemoteActions.ensureDimmerOnTop(ctx);
        }
    }
}
