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
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Floating quick-access apps menu (triggerable via a remote button while inside any app or HDMI),
 * together with a picker panel to choose which installed apps appear inside the menu.
 */
public final class QuickAppsPanel {

    private QuickAppsPanel() { }

    /** Quick-launch sheet displaying the user-selected subset of installed apps. */
    public static View buildMenu(final Context c, final SettingsPanel.Host host, final Runnable onDismiss) {
        AppModel.ensureLoaded(c);
        final Panel p = new Panel(c, c.getString(R.string.quick_apps_title), null, Panel.SHEET);
        p.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onDismiss != null) onDismiss.run();
            }
        });

        PackageManager pm = c.getPackageManager();
        List<String> selected = Prefs.quickApps(c);
        Map<String, AppModel.Item> byPkg = new HashMap<String, AppModel.Item>();
        List<AppModel.Item> all = AppModel.allItems();
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                AppModel.Item it = all.get(i);
                if (it.pkg != null && it.type == AppModel.TYPE_APP) {
                    if (!byPkg.containsKey(it.pkg)) byPkg.put(it.pkg, it);
                }
            }
        }

        int shown = 0;
        for (int i = 0; i < selected.size(); i++) {
            final String pkg = selected.get(i);
            AppModel.Item cached = byPkg.get(pkg);
            String label = null;
            if (cached != null && cached.label != null && !cached.label.isEmpty()) {
                label = cached.label;
            } else {
                label = resolveLaunchableLabel(pm, pkg);
            }
            if (label == null) continue;

            Panel.Row row = p.addRow(label, "", new Runnable() {
                @Override
                public void run() {
                    RemoteActions.launchApp(c, pkg);
                    if (onDismiss != null) onDismiss.run();
                }
            });
            try {
                Drawable icon = pm.getApplicationIcon(pkg);
                row.setIcon(icon);
            } catch (Throwable ignored) { }
            shown++;
        }

        if (shown == 0) {
            p.addText(c.getString(R.string.quick_apps_empty));
        }

        if (host != null) {
            p.addRow(c.getString(R.string.quick_apps_manage_btn), "", new Runnable() {
                @Override
                public void run() {
                    host.showPanel(buildPicker(c, host, new Runnable() {
                        @Override
                        public void run() {
                            // Menu refreshes cleanly if reopened after editing
                        }
                    }, new Runnable() {
                        @Override
                        public void run() {
                            host.closePanel();
                            host.closePanel();
                            host.showPanel(buildMenu(c, host, onDismiss));
                        }
                    }));
                }
            }).opens().setHelp(c.getString(R.string.quick_apps_manage_help));
        }

        p.addRow(c.getString(R.string.set_close), "", new Runnable() {
            @Override
            public void run() {
                if (onDismiss != null) onDismiss.run();
            }
        });

        p.focusFirst();
        return p.root;
    }

    /** Multi-select picker allowing users to toggle which installed apps appear in the quick menu. */
    public static View buildPicker(final Context c, final SettingsPanel.Host host, final Runnable onChanged) {
        return buildPicker(c, host, onChanged, null);
    }

    private static View buildPicker(final Context c, final SettingsPanel.Host host,
                                    final Runnable onChanged, final Runnable onBackOverride) {
        AppModel.ensureLoaded(c);
        final Panel p = new Panel(c, c.getString(R.string.quick_apps_manage_title),
                c.getString(R.string.quick_apps_manage_sub), Panel.SHEET);

        PackageManager pm = c.getPackageManager();
        String selfPkg = c.getPackageName();
        Map<String, AppModel.Item> map = new HashMap<String, AppModel.Item>();
        List<AppModel.Item> all = AppModel.allItems();
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                AppModel.Item it = all.get(i);
                if (it.pkg == null || it.pkg.equals(selfPkg)) continue;
                if (it.type == AppModel.TYPE_APP) {
                    if (!map.containsKey(it.pkg)) map.put(it.pkg, it);
                }
            }
        }

        List<AppModel.Item> apps = new ArrayList<AppModel.Item>(map.values());
        Collections.sort(apps, new Comparator<AppModel.Item>() {
            @Override
            public int compare(AppModel.Item a, AppModel.Item b) {
                String la = a.label == null ? "" : a.label;
                String lb = b.label == null ? "" : b.label;
                return la.compareToIgnoreCase(lb);
            }
        });

        final List<Panel.Row> appRows = new ArrayList<Panel.Row>();
        p.addHeader(c.getString(R.string.set_remote_sec_apps));
        for (int i = 0; i < apps.size(); i++) {
            final AppModel.Item it = apps.get(i);
            final String pkg = it.pkg;
            boolean picked = Prefs.isQuickApp(c, pkg);
            final Panel.Row row = p.addRow(it.label,
                    c.getString(picked ? R.string.v_on : R.string.v_off), null).asSwitch();
            try {
                Drawable icon = pm.getApplicationIcon(pkg);
                row.setIcon(icon);
            } catch (Throwable ignored) { }
            row.cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean nowOn = Prefs.toggleQuickApp(c, pkg);
                    row.setValue(c.getString(nowOn ? R.string.v_on : R.string.v_off));
                    if (onChanged != null) onChanged.run();
                }
            });
            appRows.add(row);
        }

        if (!appRows.isEmpty()) {
            p.addRow(c.getString(R.string.quick_apps_clear), "", new Runnable() {
                @Override
                public void run() {
                    Prefs.setQuickApps(c, new ArrayList<String>());
                    String off = c.getString(R.string.v_off);
                    for (int i = 0; i < appRows.size(); i++) {
                        appRows.get(i).setValue(off);
                    }
                    if (onChanged != null) onChanged.run();
                }
            }).setHelp(c.getString(R.string.quick_apps_clear_help));
        }

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            @Override
            public void run() {
                if (onBackOverride != null) onBackOverride.run();
                else host.closePanel();
            }
        });

        if (onBackOverride != null) {
            p.root.setTag(new HomeGrid.BackHandler() {
                @Override
                public boolean onBack() {
                    onBackOverride.run();
                    return true;
                }
            });
        }

        p.focusFirst();
        return p.root;
    }

    private static String resolveLaunchableLabel(PackageManager pm, String pkg) {
        try {
            Intent it = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (it == null) it = pm.getLaunchIntentForPackage(pkg);
            if (it == null) return null;
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable t) {
            return null;
        }
    }
}
