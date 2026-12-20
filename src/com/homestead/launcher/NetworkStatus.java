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

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Live network status and real-time download/upload speed indicator (Wi-Fi / LAN connected in
 * green, disconnected in red) for the home screen and all menu panels.
 */
final class NetworkStatus {

    static final int OFFLINE = 0;
    static final int WIFI = 1;
    static final int LAN = 2;
    static final int OTHER = 3;

    private static final int GREEN = 0xFF2EE6A6;
    private static final int RED = 0xFFFF5C5C;
    private static final int GREEN_STROKE = 0x662EE6A6;
    private static final int RED_STROKE = 0x77FF5C5C;
    private static final long SAMPLE_INTERVAL_MS = 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<BadgeView> WATCHERS = new LinkedHashSet<BadgeView>();

    private static Context appCtx;
    private static ConnectivityManager.NetworkCallback netCallback;
    private static BroadcastReceiver netReceiver;

    private static long lastRxBytes = -1L;
    private static long lastTxBytes = -1L;
    private static long lastSampleAtMs = 0L;
    private static long currentRxBps = -1L;
    private static long currentTxBps = -1L;
    private static boolean speedRunning = false;

    private static final Runnable NOTIFY_ALL = new Runnable() {
        @Override
        public void run() {
            refreshAll(false);
        }
    };

    private static final Runnable SPEED_TICK = new Runnable() {
        @Override
        public void run() {
            speedRunning = false;
            refreshAll(true);
        }
    };

    private NetworkStatus() { }

    @SuppressWarnings("deprecation")
    static int currentState(Context c) {
        if (c == null) return OFFLINE;
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return OFFLINE;

            boolean hasLan = false;
            boolean hasWifi = false;
            boolean hasOther = false;

            if (Build.VERSION.SDK_INT >= 23) {
                Network[] nets = cm.getAllNetworks();
                if (nets != null) {
                    for (int i = 0; i < nets.length; i++) {
                        Network n = nets[i];
                        if (n == null) continue;
                        NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                        if (nc == null) continue;
                        if (!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                        NetworkInfo ni = cm.getNetworkInfo(n);
                        if (ni != null && !ni.isConnected()) continue;

                        boolean isVpn = nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                        if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                            hasLan = true;
                        } else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            hasWifi = true;
                        } else if (!isVpn) {
                            hasOther = true;
                        }
                    }
                }
            } else {
                NetworkInfo[] infos = cm.getAllNetworkInfo();
                if (infos != null) {
                    for (int i = 0; i < infos.length; i++) {
                        NetworkInfo ni = infos[i];
                        if (ni == null || !ni.isConnected()) continue;
                        int t = ni.getType();
                        if (t == ConnectivityManager.TYPE_ETHERNET) {
                            hasLan = true;
                        } else if (t == ConnectivityManager.TYPE_WIFI) {
                            hasWifi = true;
                        } else if (t != 17 /* TYPE_VPN */) {
                            hasOther = true;
                        }
                    }
                }
            }

            if (hasLan) return LAN;
            if (hasWifi) return WIFI;
            if (hasOther) return OTHER;

            NetworkInfo active = cm.getActiveNetworkInfo();
            if (active != null && active.isConnected()) {
                int t = active.getType();
                if (t == ConnectivityManager.TYPE_ETHERNET) return LAN;
                if (t == ConnectivityManager.TYPE_WIFI) return WIFI;
                if (t != 17 /* TYPE_VPN */) return OTHER;
            }
        } catch (Throwable ignored) { }
        return OFFLINE;
    }

    static View createBadge(Context c, boolean compact) {
        return new BadgeView(c, compact);
    }

    private static boolean hasVisibleWatcher() {
        for (BadgeView b : WATCHERS) {
            if (b.getWindowVisibility() == View.VISIBLE) return true;
        }
        return false;
    }

    private static void sampleSpeed(boolean connected) {
        if (!connected) {
            lastRxBytes = -1L;
            lastTxBytes = -1L;
            lastSampleAtMs = 0L;
            currentRxBps = -1L;
            currentTxBps = -1L;
            return;
        }
        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        boolean rxOk = (rx != TrafficStats.UNSUPPORTED && rx >= 0L);
        boolean txOk = (tx != TrafficStats.UNSUPPORTED && tx >= 0L);
        if (!rxOk && !txOk) {
            lastRxBytes = -1L;
            lastTxBytes = -1L;
            lastSampleAtMs = 0L;
            currentRxBps = -1L;
            currentTxBps = -1L;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (lastSampleAtMs > 0L) {
            long dt = now - lastSampleAtMs;
            if (dt >= 400L) {
                if (rxOk && lastRxBytes >= 0L) {
                    long dRx = rx - lastRxBytes;
                    currentRxBps = dRx >= 0L ? (dRx * 1000L / dt) : 0L;
                } else {
                    currentRxBps = rxOk ? 0L : -1L;
                }
                if (txOk && lastTxBytes >= 0L) {
                    long dTx = tx - lastTxBytes;
                    currentTxBps = dTx >= 0L ? (dTx * 1000L / dt) : 0L;
                } else {
                    currentTxBps = txOk ? 0L : -1L;
                }
                lastRxBytes = rxOk ? rx : -1L;
                lastTxBytes = txOk ? tx : -1L;
                lastSampleAtMs = now;
            }
        } else {
            lastRxBytes = rxOk ? rx : -1L;
            lastTxBytes = txOk ? tx : -1L;
            lastSampleAtMs = now;
            currentRxBps = rxOk ? 0L : -1L;
            currentTxBps = txOk ? 0L : -1L;
        }
    }

    private static void refreshAll(boolean fromSpeedTick) {
        Context c = appCtx;
        if (c == null || WATCHERS.isEmpty()) {
            stopSpeedLoop();
            return;
        }
        int state = currentState(c);
        boolean connected = (state != OFFLINE);
        if (!connected) {
            sampleSpeed(false);
            stopSpeedLoop();
        } else if (fromSpeedTick || lastSampleAtMs <= 0L) {
            sampleSpeed(true);
        }

        for (BadgeView b : new java.util.ArrayList<BadgeView>(WATCHERS)) {
            b.render(state, currentRxBps, currentTxBps);
        }

        if (connected && hasVisibleWatcher()) {
            if (!speedRunning) {
                speedRunning = true;
                MAIN.postDelayed(SPEED_TICK, SAMPLE_INTERVAL_MS);
            }
        } else {
            stopSpeedLoop();
        }
    }

    private static void stopSpeedLoop() {
        MAIN.removeCallbacks(SPEED_TICK);
        speedRunning = false;
    }

    private static void register(Context c) {
        if (c == null) return;
        appCtx = c.getApplicationContext();
        if (netCallback == null && Build.VERSION.SDK_INT >= 21) {
            try {
                ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    netCallback = new ConnectivityManager.NetworkCallback() {
                        @Override public void onAvailable(Network network) { scheduleNotify(); }
                        @Override public void onLost(Network network) { scheduleNotify(); }
                        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities nc) {
                            scheduleNotify();
                        }
                    };
                    NetworkRequest req = new NetworkRequest.Builder()
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            .build();
                    cm.registerNetworkCallback(req, netCallback);
                }
            } catch (Throwable ignored) {
                netCallback = null;
            }
        }
        if (netReceiver == null) {
            try {
                netReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        scheduleNotify();
                    }
                };
                @SuppressWarnings("deprecation")
                IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
                appCtx.registerReceiver(netReceiver, filter);
            } catch (Throwable ignored) {
                netReceiver = null;
            }
        }
    }

    private static void unregisterIfEmpty() {
        if (!WATCHERS.isEmpty() || appCtx == null) return;
        MAIN.removeCallbacks(NOTIFY_ALL);
        stopSpeedLoop();
        lastRxBytes = -1L;
        lastTxBytes = -1L;
        lastSampleAtMs = 0L;
        currentRxBps = -1L;
        currentTxBps = -1L;
        if (netCallback != null && Build.VERSION.SDK_INT >= 21) {
            try {
                ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) { }
            netCallback = null;
        }
        if (netReceiver != null) {
            try { appCtx.unregisterReceiver(netReceiver); } catch (Throwable ignored) { }
            netReceiver = null;
        }
    }

    private static void scheduleNotify() {
        MAIN.removeCallbacks(NOTIFY_ALL);
        MAIN.post(NOTIFY_ALL);
    }

    private static String formatSpeed(long bps, boolean compact) {
        if (bps < 0L) return "";
        if (bps < 1024L) {
            return compact ? (bps + "B/s") : (bps + " B/s");
        }
        if (bps < 1024L * 1024L) {
            long kb = bps / 1024L;
            return compact ? (kb + "K/s") : (kb + " KB/s");
        }
        float mb = bps / (1024f * 1024f);
        return String.format(Locale.US, compact ? "%.1fM/s" : "%.1f MB/s", mb);
    }

    private static final class BadgeView extends LinearLayout {
        private final boolean compact;
        private final View dot;
        private final TextView label;
        private final GradientDrawable bg = new GradientDrawable();
        private final GradientDrawable dotBg = new GradientDrawable();
        private int lastState = -1;
        private String lastText;

        BadgeView(Context c, boolean compact) {
            super(c);
            this.compact = compact;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setFocusable(false);
            setFocusableInTouchMode(false);
            setClickable(false);

            int padH = dp(compact ? 6 : 10);
            int padV = dp(compact ? 2 : 4);
            setPadding(padH, padV, padH, padV);

            bg.setColor(compact ? 0x16FFFFFF : 0x780A101C);
            bg.setCornerRadius(dp(compact ? 10 : 16));
            setBackground(bg);

            int dotSize = dp(compact ? 6 : 7);
            dotBg.setShape(GradientDrawable.OVAL);
            dot = new View(c);
            dot.setBackground(dotBg);
            LayoutParams dlp = new LayoutParams(dotSize, dotSize);
            dlp.rightMargin = dp(compact ? 4 : 6);
            addView(dot, dlp);

            label = new TextView(c);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setSingleLine(true);
            int sp = compact ? 10 : 12;
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            if (compact) TextFit.attach(label, 7, sp, 1);
            addView(label, new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            int st = currentState(c);
            sampleSpeed(st != OFFLINE);
            render(st, currentRxBps, currentTxBps);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            WATCHERS.add(this);
            register(getContext());
            refreshAll(false);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == View.VISIBLE) {
                refreshAll(false);
            } else if (!hasVisibleWatcher()) {
                stopSpeedLoop();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            WATCHERS.remove(this);
            unregisterIfEmpty();
            super.onDetachedFromWindow();
        }

        void render(int state, long rxBps, long txBps) {
            boolean connected = (state != OFFLINE);
            if (state != lastState) {
                lastState = state;
                int color = connected ? GREEN : RED;
                int stroke = connected ? GREEN_STROKE : RED_STROKE;
                dotBg.setColor(color);
                dot.invalidate();
                bg.setStroke(Math.max(1, dp(1)), stroke);
                label.setTextColor(color);
            }

            Context c = getContext();
            String base;
            if (state == LAN) {
                base = c.getString(R.string.net_lan);
            } else if (state == WIFI) {
                base = c.getString(R.string.net_wifi);
            } else if (state == OTHER) {
                base = c.getString(R.string.net_online);
            } else {
                base = c.getString(R.string.net_offline);
            }

            String text = base;
            if (connected) {
                String rx = formatSpeed(rxBps, compact);
                String tx = formatSpeed(txBps, compact);
                if (!rx.isEmpty() && !tx.isEmpty()) {
                    text = compact
                            ? (base + " ↓" + rx + " ↑" + tx)
                            : (base + "  ↓ " + rx + "  ↑ " + tx);
                } else if (!rx.isEmpty()) {
                    text = compact ? (base + " ↓" + rx) : (base + "  ↓ " + rx);
                } else if (!tx.isEmpty()) {
                    text = compact ? (base + " ↑" + tx) : (base + "  ↑ " + tx);
                }
            }
            if (!text.equals(lastText)) {
                lastText = text;
                label.setText(text);
            }
        }

        private int dp(int v) { return AppModel.dp(getContext(), v); }
    }
}
