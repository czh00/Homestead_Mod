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
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Settings pages. Everything here is the launcher's own behaviour - nothing on these
 * pages touches the system, so none of it needs a privileged permission.
 */
public final class SettingsPanel {

    /** Implemented by HomeGrid so a panel can push another panel or apply changes. */
    public interface Host {
        void rebuildGrid();
        /** Scroll the grid to a row (Prefs.ROW_*), so a change to it can be seen. */
        void showRow(String row);
        void showPanel(View v);
        void closePanel();
        /** Put the focus where a Home press puts it, once no page is open. */
        void focusStart();
    }

    private SettingsPanel() { }

    /** Set just before the hub is redrawn for a new language, to land back on that row. */
    private static boolean focusLanguage;

    /**
     * The hub: a sheet over the home screen with the two pages of home-screen options, then
     * Simple mode and the system pages. Changes show on the grid behind it straight away.
     */
    public static View build(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_title),
                "Homestead " + UpdateChecker.installedVersionName(c), Panel.SHEET);

        final Panel.Row home = p.addRow(c.getString(R.string.set_home), homeSummary(c), null).opens();
        home.setValueColor(0xFF8FA3B8);
        home.setHelp(c.getString(R.string.set_home_help));
        final Panel.Row look = p.addRow(c.getString(R.string.set_bg), Backgrounds.label(c), null).opens();
        look.setValueColor(0xFF8FA3B8);
        look.setHelp(c.getString(R.string.set_bg_help));
        // Summaries catch up when a sub-page changes something.
        final Runnable summaries = new Runnable() {
            public void run() {
                home.setValue(homeSummary(c));
                look.setValue(Backgrounds.label(c));
            }
        };
        home.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildHome(c, host, summaries)); }
        });
        look.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildLook(c, host, summaries)); }
        });

        final Panel.Row lang = p.addRow(c.getString(R.string.set_lang), Lang.label(c), null).opens();
        lang.setValueColor(0xFF8FA3B8);
        lang.setHelp(c.getString(R.string.set_lang_help));
        lang.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildLanguage(c, host)); }
        });
        if (focusLanguage) {
            focusLanguage = false;
            // showPanel focuses the first row once the page is up, so this goes one step after.
            p.root.post(new Runnable() {
                public void run() {
                    p.root.post(new Runnable() { public void run() { lang.cell.requestFocus(); } });
                }
            });
        }

        final Panel.Row simple = p.addRow(c.getString(R.string.set_simple), onOff(Prefs.simpleMode(c)), null).asSwitch();
        simple.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.simpleMode(c);
                Prefs.setSimpleMode(c, n);
                simple.setValue(onOff(n));
                host.rebuildGrid();
            }
        });
        p.addNote(c.getString(R.string.set_simple_note));

        p.addHeader(c.getString(R.string.set_remote));

        final Panel.Row remote = p.addRow(c.getString(R.string.set_remote),
                c.getString(R.string.set_remote_summary), null).opens();
        remote.setValueColor(0xFF8FA3B8);
        remote.setHelp(c.getString(R.string.set_remote_help));
        remote.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildRemote(c, host));
            }
        });

        final Panel.Row cornerGuardRow = p.addRow(c.getString(R.string.set_corner_guard),
                CornerGuard.modeLabel(c), null).opens();
        cornerGuardRow.setValueColor(0xFF8FA3B8);
        cornerGuardRow.setHelp(c.getString(R.string.set_corner_guard_help));
        final Runnable refreshCornerGuard = new Runnable() {
            public void run() {
                cornerGuardRow.setValue(CornerGuard.modeLabel(c));
            }
        };
        cornerGuardRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(CornerGuard.buildPanel(c, host, refreshCornerGuard));
            }
        });

        p.addHeader(c.getString(R.string.set_system));

        boolean ready = SetupPanel.homeWorks(c);
        final Panel.Row setup = p.addRow(c.getString(R.string.set_setup),
                c.getString(ready ? R.string.set_setup_done
                        : Prefs.homeOffByUser(c) ? R.string.set_setup_off : R.string.set_setup_todo),
                null).opens();
        setup.setValueColor(ready ? 0xFFA7D28F : 0xFFE8C468);
        setup.setHelp(c.getString(R.string.set_setup_help));
        setup.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(SetupPanel.build(c, host)); }
        });

        // The guide a new install starts with, for anyone who skipped it or wants its
        // newer steps. It replaces this page, so finishing it lands on the home screen.
        p.addRow(c.getString(R.string.set_rerun), "", new Runnable() {
            public void run() {
                host.closePanel();
                host.showPanel(OnboardingPanel.build(c, host, true));
            }
        }).opens().setHelp(c.getString(R.string.set_rerun_help));

        SetupPanel.addTurnOffRow(c, p, new Runnable() {
            public void run() {
                setup.setValue(c.getString(R.string.set_setup_off));
                setup.setValueColor(0xFFE8C468);
            }
        });
        p.addNote(SetupPanel.turnOffHelp(c));

        p.addRow(c.getString(R.string.set_health), c.getString(R.string.set_health_value), new Runnable() {
            public void run() { host.showPanel(HealthPanel.build(c, host)); }
        }).opens().setHelp(c.getString(R.string.set_health_help));

        p.addRow(c.getString(R.string.set_debloat),
                c.getResources().getQuantityString(R.plurals.set_debloat_value,
                        Prefs.disabledByUs(c).size(), Prefs.disabledByUs(c).size()), new Runnable() {
            public void run() { host.showPanel(DebloatPanel.build(c, host)); }
        }).opens().setHelp(c.getString(R.string.set_debloat_help));

        p.addRow(c.getString(R.string.home_sec_settings), "", new Runnable() {
            public void run() { host.showPanel(FireTvSettingsPanel.build(c, host)); }
        }).opens().setHelp(c.getString(R.string.set_firetv_help));

        final Panel.Row updates = p.addRow(c.getString(R.string.set_updates),
                "v" + UpdateChecker.installedVersionName(c), null);
        updates.setValueColor(0xFF8FA3B8);
        updates.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { UpdatePanel.checkNow(c, host, updates); }
        });

        p.addRow(c.getString(R.string.set_close), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- amazon launcher off

    /**
     * The actions Amazon's launcher registers that nothing else on the TV answers, found by
     * resolving them with the launcher switched off (TCL 40V5D, Fire OS 14). A list to keep
     * up to date, not a promise about every TV.
     */
    static View buildLauncherOff(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.lo_title), null, Panel.SHEET);

        p.addHeader(c.getString(R.string.lo_only));
        p.addRow(c.getString(R.string.lo_inputs), c.getString(R.string.lo_inputs_v), null)
                .setHelp(c.getString(R.string.lo_inputs_help));
        p.addRow(c.getString(R.string.lo_recents), c.getString(R.string.lo_use_home), null)
                .setHelp(c.getString(R.string.lo_recents_help));
        p.addRow(c.getString(R.string.lo_allapps), c.getString(R.string.lo_use_home), null)
                .setHelp(c.getString(R.string.lo_allapps_help));
        p.addRow(c.getString(R.string.lo_games), c.getString(R.string.lo_nothing), null)
                .setHelp(c.getString(R.string.lo_games_help));
        p.addRow(c.getString(R.string.lo_network), c.getString(R.string.lo_network_v), null)
                .setHelp(c.getString(R.string.lo_network_help));
        p.addRow(c.getString(R.string.lo_lang), c.getString(R.string.lo_lang_v), null)
                .setHelp(c.getString(R.string.lo_lang_help));
        p.addRow(c.getString(R.string.lo_remote), c.getString(R.string.lo_remote_v), null)
                .setHelp(c.getString(R.string.lo_remote_help));

        p.addHeader(c.getString(R.string.lo_still));
        p.addNote(c.getString(R.string.lo_still_note));
        p.addNote(c.getString(R.string.lo_back_on));

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- home screen

    /** The dock layout is what the home screen draws: Dock chosen, and not Simple mode. */
    private static boolean dockLayout(Context c) {
        return Prefs.dockLayout(c);
    }

    private static View buildHome(final Context c, final Host host, final Runnable changed) {
        final Panel p = new Panel(c, c.getString(R.string.set_home), null, Panel.SHEET);

        // The design first: it decides what the rest of the page means. The dock's number
        // of tiles shows only with Dock; Row order (further down) keeps one order per design.
        final int[] designs = { R.string.opt_design_classic, R.string.opt_design_dock };
        final Panel.Row[] orderRow = new Panel.Row[1];
        final Panel.Row design = p.addRow(c.getString(R.string.opt_design),
                c.getString(designs[Prefs.design(c)]), null);
        final Panel.Row dockSize = p.addRow(c.getString(R.string.opt_dock_tiles),
                String.valueOf(Prefs.dockTiles(c)), null);
        dockSize.cell.setVisibility(Prefs.design(c) == Prefs.DESIGN_DOCK ? View.VISIBLE : View.GONE);
        design.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = (Prefs.design(c) + 1) % designs.length;
                Prefs.setDesign(c, n);
                design.setValue(c.getString(designs[n]));
                dockSize.cell.setVisibility(n == Prefs.DESIGN_DOCK ? View.VISIBLE : View.GONE);
                if (orderRow[0] != null) orderRow[0].setValue(orderSummary(c));
                host.rebuildGrid();
                changed.run();
            }
        });
        design.setHelp(c.getString(R.string.opt_design_help));
        dockSize.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = Prefs.dockTiles(c) + 1;
                if (n > Prefs.DOCK_TILES_MAX) n = Prefs.DOCK_TILES_MIN;
                Prefs.setDockTiles(c, n);
                dockSize.setValue(String.valueOf(n));
                host.rebuildGrid();
            }
        });
        dockSize.setHelp(c.getString(R.string.opt_dock_tiles_help));

        final Panel.Row hidden = p.addRow(c.getString(R.string.set_hidden),
                String.valueOf(Prefs.hiddenCount(c)), null).opens();
        hidden.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildHiddenList(c, host)); }
        });
        // The count changes on the page this row opens; repaint it on the way back.
        hidden.cell.setOnFocusChangeListener(chain(hidden.cell.getOnFocusChangeListener(),
                new Runnable() {
                    public void run() { hidden.setValue(String.valueOf(Prefs.hiddenCount(c))); }
                }));

        final Panel.Row pinnedRow = p.addRow(c.getString(R.string.set_pinned),
                String.valueOf(Prefs.pinnedCount(c)), null).opens();
        pinnedRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildPinnedList(c, host)); }
        });
        pinnedRow.cell.setOnFocusChangeListener(chain(pinnedRow.cell.getOnFocusChangeListener(),
                new Runnable() {
                    public void run() { pinnedRow.setValue(String.valueOf(Prefs.pinnedCount(c))); }
                }));

        p.addNote(c.getString(R.string.set_hidden_note));

        // Apps are locked from their tile menus; this row is where the PIN itself is
        // changed or removed, and it asks for the PIN before it opens.
        final Panel.Row lock = p.addRow(c.getString(R.string.set_pinlock),
                pinLockSummary(c), null).opens();
        lock.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!Pin.isSet(c)) {
                    host.showPanel(buildPinLock(c, host));
                    return;
                }
                host.showPanel(PinPanel.ask(c, host, c.getString(R.string.set_pinlock),
                        new Runnable() {
                            public void run() { host.showPanel(buildPinLock(c, host)); }
                        }));
            }
        });
        lock.cell.setOnFocusChangeListener(chain(lock.cell.getOnFocusChangeListener(),
                new Runnable() {
                    public void run() { lock.setValue(pinLockSummary(c)); }
                }));
        // The way out of a forgotten PIN stands here, where no PIN is needed to read it.
        lock.setHelp(c.getString(R.string.set_pinlock_help) + "\n\n"
                + PinResetProvider.COMMAND);

        final Panel.Row sort = p.addRow(c.getString(R.string.set_sort), sortLabel(c), null);
        sort.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Prefs.setSort(c, Prefs.sort(c) == Prefs.SORT_LAST_USED
                        ? Prefs.SORT_ALPHA : Prefs.SORT_LAST_USED);
                sort.setValue(sortLabel(c));
                AppModel.resort(c);
                host.rebuildGrid();
            }
        });

        final Panel.Row cols = p.addRow(c.getString(R.string.set_cols), String.valueOf(Prefs.columns(c)), null);
        cols.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = Prefs.columns(c) + 1;
                if (n > 8) n = 4;
                Prefs.setColumns(c, n);
                cols.setValue(String.valueOf(n));
                AppModel.invalidateMetrics();
                host.rebuildGrid();
                changed.run();
            }
        });

        final Panel.Row clock = p.addRow(c.getString(R.string.set_clock), clockLabel(c), null);
        clock.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = Prefs.clockMode(c) + 1;
                if (n > Prefs.CLOCK_OFF) n = Prefs.CLOCK_24H;
                Prefs.setClockMode(c, n);
                clock.setValue(clockLabel(c));
                host.rebuildGrid();
            }
        });

        final Panel.Row greet = p.addRow(c.getString(R.string.opt_greeting), onOff(Prefs.greeting(c)), null).asSwitch();
        greet.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.greeting(c);
                Prefs.setGreeting(c, n);
                greet.setValue(onOff(n));
                host.rebuildGrid();
            }
        });
        greet.setHelp(c.getString(R.string.opt_greeting_help));

        final Panel.Row date = p.addRow(c.getString(R.string.opt_date), dateLabel(c), null);
        date.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = Prefs.dateFormat(c) + 1;
                if (n > Prefs.DATE_SHORT) n = Prefs.DATE_OFF;
                Prefs.setDateFormat(c, n);
                date.setValue(dateLabel(c));
                host.rebuildGrid();
            }
        });
        date.setHelp(c.getString(R.string.opt_date_help));

        final Panel.Row resources = p.addRow(c.getString(R.string.opt_resources), resourcesLabel(c), null);
        resources.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int n = Prefs.resourceInfo(c) + 1;
                if (n > Prefs.RES_RAM_ONLY) n = Prefs.RES_OFF;
                Prefs.setResourceInfo(c, n);
                resources.setValue(resourcesLabel(c));
                host.rebuildGrid();
            }
        });
        resources.setHelp(c.getString(R.string.opt_resources_help));

        final Panel.Row wide = p.addRow(c.getString(R.string.opt_wide), onOff(Prefs.nonTvWide(c)), null).asSwitch();
        wide.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.nonTvWide(c);
                Prefs.setNonTvWide(c, n);
                wide.setValue(onOff(n));
                AppModel.reload(c);
                host.rebuildGrid();
            }
        });
        wide.setHelp(c.getString(R.string.opt_wide_help));
        // One row means wide tiles for the other apps, so that switch steps aside; so does
        // the switch for their row (further down), which the one row replaces.
        final Panel.Row[] secNonRow = new Panel.Row[1];
        final Panel.Row oneRow = p.addRow(c.getString(R.string.set_apps_one), onOff(Prefs.appsOneRow(c)), null).asSwitch();
        oneRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.appsOneRow(c);
                Prefs.setAppsOneRow(c, n);
                oneRow.setValue(onOff(n));
                wide.cell.setVisibility(n ? View.GONE : View.VISIBLE);
                if (secNonRow[0] != null) secNonRow[0].cell.setVisibility(n ? View.GONE : View.VISIBLE);
                AppModel.reload(c);
                host.rebuildGrid();
            }
        });
        oneRow.setHelp(c.getString(R.string.set_apps_one_help));
        wide.cell.setVisibility(Prefs.appsOneRow(c) ? View.GONE : View.VISIBLE);

        final Panel.Row fire = p.addRow(c.getString(R.string.opt_fire), onOff(Prefs.fireOsIcons(c)), null).asSwitch();
        fire.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.fireOsIcons(c);
                Prefs.setFireOsIcons(c, n);
                fire.setValue(onOff(n));
                AppModel.reload(c);
                host.rebuildGrid();
            }
        });
        fire.setHelp(c.getString(R.string.opt_fire_help));

        p.addHeader(c.getString(R.string.set_rows));

        final Panel.Row order = p.addRow(c.getString(R.string.set_row_order), orderSummary(c), null).opens();
        order.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { host.showPanel(buildRowOrder(c, host)); }
        });
        order.setHelp(c.getString(R.string.set_row_order_help));
        orderRow[0] = order;
        // The order changes on the page this row opens; repaint it on the way back.
        order.cell.setOnFocusChangeListener(chain(order.cell.getOnFocusChangeListener(),
                new Runnable() {
                    public void run() { order.setValue(orderSummary(c)); }
                }));

        // Only offered on a TV that has the Live TV tile.
        if (AppModel.hasLiveTv()) {
            final Panel.Row tvFirst = p.addRow(c.getString(R.string.set_tvfirst), onOff(Prefs.liveTvFirst(c)), null).asSwitch();
            tvFirst.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    boolean n = !Prefs.liveTvFirst(c);
                    Prefs.setLiveTvFirst(c, n);
                    tvFirst.setValue(onOff(n));
                    host.rebuildGrid();
                }
            });
            tvFirst.setHelp(c.getString(R.string.set_tvfirst_help));
        }

        final Panel.Row secIn = p.addRow(c.getString(R.string.set_show_section,
                c.getString(R.string.home_sec_inputs)), onOff(Prefs.showInputs(c)), null).asSwitch();
        secIn.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.showInputs(c);
                Prefs.setShowInputs(c, n);
                secIn.setValue(onOff(n));
                host.rebuildGrid();
            }
        });

        final Panel.Row secNon = p.addRow(c.getString(R.string.set_show_section,
                c.getString(R.string.home_sec_nontv)), onOff(Prefs.showNonTv(c)), null).asSwitch();
        secNon.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean n = !Prefs.showNonTv(c);
                Prefs.setShowNonTv(c, n);
                secNon.setValue(onOff(n));
                host.rebuildGrid();
            }
        });
        secNon.cell.setVisibility(Prefs.appsOneRow(c) ? View.GONE : View.VISIBLE);
        secNonRow[0] = secNon;

        p.addSectionHelp(c.getString(R.string.set_sections_help, c.getString(R.string.home_sec_inputs)));

        p.addHeader(c.getString(R.string.set_apps));
        p.addRow(c.getString(R.string.set_reload), "", new Runnable() {
            public void run() {
                AppModel.reload(c);
                host.rebuildGrid();
            }
        }).setHelp(c.getString(R.string.set_reload_help));

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- row order

    /**
     * The home screen's rows, top to bottom. OK picks a row up, Up and Down move it, and OK
     * or Back puts it down. The grid behind the sheet follows each move.
     */
    private static View buildRowOrder(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_row_order), null, Panel.SHEET);
        final List<String> order = Prefs.rowOrder(c);
        final Panel.Row[] slots = new Panel.Row[order.size()];
        final int[] lifted = { -1 };

        // Shows the order on the rows, and which of them is picked up.
        final Runnable paint = new Runnable() {
            public void run() {
                for (int i = 0; i < slots.length; i++) {
                    String row = order.get(i);
                    boolean up = i == lifted[0];
                    slots[i].setLabel(rowName(c, row));
                    String off = rowOff(c, row);
                    slots[i].setValue(up ? c.getString(R.string.ro_moving) : off);
                    slots[i].setValueColor(up ? LIFT_VALUE : off.length() > 0 ? MUTED : OK);
                    slots[i].setLifted(up);
                    slots[i].setHelp(up ? c.getString(R.string.ro_help_up)
                            : c.getString(R.string.ro_help) + (off.length() > 0 ? " " + c.getString(R.string.ro_help_off) : ""));
                }
            }
        };
        final Runnable drop = new Runnable() {
            public void run() {
                lifted[0] = -1;
                paint.run();
            }
        };

        p.addHeader(c.getString(R.string.ro_top));
        for (int i = 0; i < slots.length; i++) {
            final int at = i;
            slots[i] = p.addRow(rowName(c, order.get(i)), "", null);
            slots[i].cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    lifted[0] = lifted[0] == at ? -1 : at;
                    paint.run();
                }
            });
            slots[i].cell.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int code, android.view.KeyEvent e) {
                    if (lifted[0] != at) return false;
                    boolean up = code == android.view.KeyEvent.KEYCODE_DPAD_UP;
                    boolean down = code == android.view.KeyEvent.KEYCODE_DPAD_DOWN;
                    if (!up && !down) {
                        // Left and Right would leave the row with it still picked up.
                        return code == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                                || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
                    }
                    int to = at + (up ? -1 : 1);
                    if (e.getAction() != android.view.KeyEvent.ACTION_DOWN
                            || to < 0 || to >= slots.length) {
                        return true;
                    }
                    Collections.swap(order, at, to);
                    Prefs.setRowOrder(c, order);
                    lifted[0] = to;
                    paint.run();
                    slots[to].cell.requestFocus();
                    host.rebuildGrid();
                    host.showRow(order.get(to));
                    return true;
                }
            });
        }
        paint.run();

        p.addRow(c.getString(R.string.ro_reset), "", new Runnable() {
            public void run() {
                order.clear();
                order.addAll(Prefs.usualRowOrder(c));
                Prefs.setRowOrder(c, order);
                drop.run();
                host.rebuildGrid();
                host.showRow(order.get(0));
            }
        }).setHelp(c.getString(dockLayout(c) ? R.string.ro_reset_help_dock : R.string.ro_reset_help));
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });

        // Back puts a picked-up row down first; the next Back closes the page.
        p.root.setTag(new HomeGrid.BackHandler() {
            public boolean onBack() {
                if (lifted[0] < 0) return false;
                drop.run();
                return true;
            }
        });
        return p.root;
    }

    private static final int OK = 0xFFA7D28F, MUTED = 0xFF7F8FA0, LIFT_VALUE = 0xFF7FA8D8;

    /** A row's name, as its header reads on the home screen. */
    private static String rowName(Context c, String row) {
        if (row.equals(Prefs.ROW_SHORTCUTS)) return c.getString(R.string.home_sec_settings);
        if (row.equals(Prefs.ROW_INPUTS)) return c.getString(R.string.home_sec_inputs);
        if (row.equals(Prefs.ROW_NONTV)) return c.getString(R.string.home_sec_nontv);
        // With Apps in one row, the TV apps' row holds every app and is headed Apps.
        return c.getString(Prefs.appsOneRow(c) ? R.string.home_sec_apps : R.string.home_sec_tv);
    }

    /** Why a row is not on the home screen, or "" when it is. */
    private static String rowOff(Context c, String row) {
        if (row.equals(Prefs.ROW_SHORTCUTS)) {
            int place = Prefs.shortcutsPlace(c);
            return place == Prefs.SHORTCUTS_BAR ? c.getString(R.string.ro_in_bar)
                    : place == Prefs.SHORTCUTS_OFF ? c.getString(R.string.ftv_place_off) : "";
        }
        if (row.equals(Prefs.ROW_INPUTS)) return Prefs.showInputs(c) ? "" : c.getString(R.string.ro_hidden);
        if (row.equals(Prefs.ROW_NONTV)) {
            if (Prefs.appsOneRow(c)) return c.getString(R.string.ro_in_apps);
            return Prefs.showNonTv(c) ? "" : c.getString(R.string.ro_hidden);
        }
        return "";
    }

    /** "TV Applications first": the top row of those shown. */
    private static String orderSummary(Context c) {
        List<String> order = Prefs.rowOrder(c);
        for (int i = 0; i < order.size(); i++) {
            if (rowOff(c, order.get(i)).length() == 0) return c.getString(R.string.ro_first, shortName(c, order.get(i)));
        }
        return "";
    }

    private static String shortName(Context c, String row) {
        if (row.equals(Prefs.ROW_SHORTCUTS)) return c.getString(R.string.ro_s_shortcuts);
        if (row.equals(Prefs.ROW_INPUTS)) return c.getString(R.string.ro_s_inputs);
        if (row.equals(Prefs.ROW_NONTV)) return c.getString(R.string.ro_s_nontv);
        return c.getString(Prefs.appsOneRow(c) ? R.string.home_sec_apps : R.string.ro_s_tv);
    }

    private static String homeSummary(Context c) {
        return c.getString(R.string.set_columns_n, Prefs.columns(c));
    }

    /** Runs extra work after a row's own focus handling, when it gains focus. */
    private static View.OnFocusChangeListener chain(final View.OnFocusChangeListener first,
                                                    final Runnable onGain) {
        return new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) {
                if (first != null) first.onFocusChange(v, has);
                if (has) onGain.run();
            }
        };
    }

    // ---------------------------------------------------------------- background

    private static View buildLook(final Context c, final Host host, final Runnable changed) {
        final Panel p = new Panel(c, c.getString(R.string.set_bg), null, Panel.SHEET);

        // One row per look, the one in use marked. Selecting one applies it at once, and the
        // home screen beside the page shows it.
        p.addSectionHelp(c.getString(R.string.bg_list_help));
        final List<Panel.Row> rows = new ArrayList<Panel.Row>();
        final List<String> ids = new ArrayList<String>();
        final Runnable mark = new Runnable() {
            public void run() {
                String now = Backgrounds.currentId(c);
                boolean noFile = Backgrounds.photoFile(c) == null;
                for (int i = 0; i < rows.size(); i++) {
                    boolean on = ids.get(i).equals(now);
                    String v = on ? c.getString(R.string.bg_in_use) : "";
                    boolean good = on;
                    if (noFile && ids.get(i).equals(Backgrounds.PHOTO_ID)) {
                        v = c.getString(on ? R.string.bg_in_use_no_file : R.string.bg_no_file);
                    }
                    // Bing's row speaks for Bing's own cache, and only while it is the choice.
                    if (on && ids.get(i).equals(Backgrounds.BING_ID)) {
                        if (BingWallpaper.busy()) v = c.getString(R.string.bg_bing_loading);
                        else if (BingWallpaper.file(c) == null || BingWallpaper.stale(c)) {
                            v = c.getString(R.string.bg_bing_failed);
                            good = false;
                        }
                    }
                    if (on && ids.get(i).equals(WeatherService.ID)) {
                        WeatherService.State ws = WeatherService.current(c);
                        if (WeatherService.busy()) {
                            v = c.getString(R.string.weather_loading);
                        } else if (ws.valid) {
                            String cond = c.getString(WeatherService.conditionLabelRes(ws.weatherCode));
                            String deg = WeatherService.tempLabel(ws.tempC);
                            v = ws.city.isEmpty() ? (cond + " \u2022 " + deg)
                                    : (ws.city + " \u2022 " + deg);
                        } else if (!WeatherService.lastError().isEmpty()) {
                            v = c.getString(R.string.weather_failed);
                            good = false;
                        }
                    }
                    rows.get(i).setValue(v);
                    rows.get(i).setValueColor(good ? IN_USE : 0xFF8FA3B8);
                }
            }
        };
        for (int i = 0; i <= Backgrounds.PRESETS.length; i++) {
            boolean photo = i == Backgrounds.PRESETS.length;
            final Backgrounds.Preset look = photo ? Backgrounds.PHOTO_LOOK : Backgrounds.PRESETS[i];
            final Panel.Row r = p.addRow(Backgrounds.name(c, look), "", null);
            // The decoded picture may be a landscape; the Photo row shows only the photo.
            android.graphics.Bitmap shot = photo && Backgrounds.photoChosen(c) ? Backgrounds.lastPhoto() : null;
            r.setSwatch(shot != null
                    ? new android.graphics.drawable.BitmapDrawable(c.getResources(), shot)
                    : swatch(c, look));
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Backgrounds.choose(c, look.id);
                    mark.run();
                    host.rebuildGrid();
                    changed.run();
                }
            });
            rows.add(r);
            ids.add(look.id);
        }
        rows.get(ids.indexOf("black")).setHelp(c.getString(R.string.bg_black_help));
        rows.get(rows.size() - 1).setHelp(c.getString(R.string.bg_photo_help) + "\n\n"
                + "adb push background.jpg /sdcard/Download/\n"
                + "adb shell \"content write --uri content://" + BackgroundProvider.AUTHORITY
                + "/photo < /sdcard/Download/background.jpg\"");
        mark.run();

        p.addHeader(c.getString(R.string.bg_photo));
        final Panel.Row dim = p.addRow(c.getString(R.string.set_bg_dim), Backgrounds.dimLabel(c), null);
        dim.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Prefs.setPhotoDim(c, (Prefs.photoDim(c) + 1) % Backgrounds.DIM_NAMES.length);
                dim.setValue(Backgrounds.dimLabel(c));
                host.rebuildGrid();
            }
        });
        dim.setHelp(c.getString(R.string.set_bg_dim_help));

        p.addRow(c.getString(R.string.set_photo_pick), "", new Runnable() {
            public void run() { host.showPanel(PhotoPanel.build(c, host)); }
        }).opens().setHelp(c.getString(R.string.set_photo_pick_help));

        // Landscapes shipped in the app: a look of its own each, no computer needed, and the
        // photo sent before stays where it is.
        String[] scenes = Backgrounds.landscapes(c);
        if (scenes.length > 0) p.addHeader(c.getString(R.string.bg_landscapes));
        for (int i = 0; i < scenes.length; i++) {
            final String file = scenes[i];
            final Panel.Row r = p.addRow(Backgrounds.landscapeName(c, file), "", null);
            android.graphics.Bitmap thumb = Backgrounds.landscapeThumb(c, file);
            if (thumb != null) r.setSwatch(new android.graphics.drawable.BitmapDrawable(c.getResources(), thumb));
            r.setHelp(c.getString(R.string.bg_landscapes_help));
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Backgrounds.choose(c, Backgrounds.landscapeId(file));
                    mark.run();
                    host.rebuildGrid();
                    changed.run();
                }
            });
            rows.add(r);
            ids.add(Backgrounds.landscapeId(file));
        }

        p.addHeader(c.getString(R.string.bg_daily));
        final Panel.Row bing = p.addRow(c.getString(R.string.bg_bing), "", null);
        bing.setHelp(c.getString(R.string.bg_bing_help));
        bing.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Backgrounds.choose(c, Backgrounds.BING_ID);
                // Selecting the row is asking for the image now, so a failed attempt within
                // the last hour does not hold this one off. The grid asks again as it
                // rebuilds, and repaints itself when the image lands.
                BingWallpaper.refresh(c, true, new Runnable() {
                    public void run() {
                        mark.run();
                        changed.run();
                    }
                });
                mark.run();
                host.rebuildGrid();
                changed.run();
            }
        });
        rows.add(bing);
        ids.add(Backgrounds.BING_ID);
        mark.run();

        final Panel.Row market = p.addRow(c.getString(R.string.bg_bing_market), BingWallpaper.marketLabel(c), null).opens();
        market.setValueColor(0xFF8FA3B8);
        market.setHelp(c.getString(R.string.bg_bing_market_help));
        market.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildBingMarket(c, host, market, mark, changed));
            }
        });

        p.addHeader(c.getString(R.string.bg_animated));
        final Panel.Row[] wlocRow = new Panel.Row[1];
        for (int i = 0; i < Backgrounds.ANIMATED_IDS.length; i++) {
            final String animId = Backgrounds.ANIMATED_IDS[i];
            final Panel.Row r = p.addRow(Backgrounds.animatedName(c, animId), "", null);
            android.graphics.drawable.GradientDrawable sw = Backgrounds.animatedSwatch(animId);
            sw.setCornerRadius(AppModel.dp(c, 5));
            sw.setStroke(AppModel.dp(c, 1), 0x59FFFFFF);
            r.setSwatch(sw);
            r.setHelp(c.getString(R.string.bg_anim_weather_help));
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Backgrounds.choose(c, animId);
                    WeatherService.refresh(c, true, new Runnable() {
                        public void run() {
                            mark.run();
                            host.rebuildGrid();
                            changed.run();
                        }
                    });
                    mark.run();
                    host.rebuildGrid();
                    changed.run();
                    // Nothing to show the weather for yet: ask for the place right away.
                    if (!WeatherService.located(c)) {
                        host.showPanel(buildWeatherLocation(c, host, wlocRow[0], mark, changed));
                    }
                }
            });
            rows.add(r);
            ids.add(animId);
        }
        mark.run();

        final Panel.Row wloc = p.addRow(c.getString(R.string.weather_location),
                weatherSummary(c), null).opens();
        wloc.setValueColor(0xFF8FA3B8);
        wloc.setHelp(c.getString(R.string.weather_location_help));
        wlocRow[0] = wloc;
        wloc.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildWeatherLocation(c, host, wloc, mark, changed));
            }
        });

        // The weather label on its own: Live weather always has it, this puts it on every
        // other background too.
        final Panel.Row wany = p.addRow(c.getString(R.string.weather_any),
                c.getString(Prefs.weatherAny(c) ? R.string.v_on : R.string.v_off), null)
                .asSwitch();
        wany.setHelp(c.getString(R.string.weather_any_help));
        wany.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean next = !Prefs.weatherAny(c);
                Prefs.setWeatherAny(c, next);
                wany.setValue(c.getString(next ? R.string.v_on : R.string.v_off));
                // Shown nowhere any more: forget the last reading, so that switching this
                // on again some other day does not start with that day's weather.
                if (!next && !WeatherService.chosen(c)) WeatherService.clear(c);
                if (next) {
                    // Switching it on is asking for the weather now, not in half an hour.
                    WeatherService.refresh(c, true, new Runnable() {
                        public void run() {
                            mark.run();
                            host.rebuildGrid();
                            changed.run();
                        }
                    });
                }
                host.rebuildGrid();
                changed.run();
                // Nothing to show the weather for yet: ask for the place right away.
                if (next && !WeatherService.located(c)) {
                    host.showPanel(buildWeatherLocation(c, host, wloc, mark, changed));
                }
            }
        });

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });

        // Start on the look in use. showPanel focuses the first row once the page is up,
        // so this goes one step after that.
        final View start = rows.get(Math.max(0, ids.indexOf(Backgrounds.currentId(c)))).cell;
        p.root.post(new Runnable() {
            public void run() {
                p.root.post(new Runnable() { public void run() { start.requestFocus(); } });
            }
        });
        return p.root;
    }

    private static final int IN_USE = 0xFFA7D28F;

    /** A preset's colours as a small rounded sample, edged so dark ones show on the page. */
    private static android.graphics.drawable.Drawable swatch(Context c, Backgrounds.Preset look) {
        android.graphics.drawable.GradientDrawable d = Backgrounds.drawable(look);
        d.setCornerRadius(AppModel.dp(c, 5));
        d.setStroke(AppModel.dp(c, 1), 0x59FFFFFF);
        return d;
    }

    // ---------------------------------------------------------------- weather location

    private static String weatherSummary(Context c) {
        if (Prefs.weatherAuto(c)) {
            WeatherService.State ws = WeatherService.current(c);
            return ws.valid && !ws.city.isEmpty()
                    ? c.getString(R.string.weather_auto_city, ws.city)
                    : c.getString(R.string.weather_auto_on);
        }
        String city = Prefs.weatherCity(c);
        return city.isEmpty() ? c.getString(R.string.weather_none) : city;
    }

    private static View buildWeatherLocation(final Context c, final Host host,
            final Panel.Row parentSummary, final Runnable markBg, final Runnable changed) {
        final Panel p = new Panel(c, c.getString(R.string.weather_location), null, Panel.SHEET);
        p.addSectionHelp(c.getString(R.string.weather_location_help));

        final Panel.Row[] status = new Panel.Row[1];
        final Runnable updateStatus = new Runnable() {
            public void run() {
                WeatherService.State ws = WeatherService.current(c);
                boolean good = false;
                String v;
                if (!WeatherService.located(c)) {
                    v = c.getString(R.string.weather_none);
                } else if (WeatherService.busy()) {
                    v = c.getString(R.string.weather_loading);
                } else if (ws.valid) {
                    String cond = c.getString(WeatherService.conditionLabelRes(ws.weatherCode));
                    v = (ws.city.isEmpty() ? "" : ws.city + " \u2022 ")
                            + cond + " \u2022 " + WeatherService.tempLabel(ws.tempC);
                    good = true;
                } else if (!WeatherService.lastError().isEmpty()) {
                    v = c.getString(R.string.weather_failed);
                } else {
                    v = "";
                }
                if (status[0] == null) return;
                status[0].setValue(v);
                status[0].setValueColor(good ? IN_USE : 0xFF8FA3B8);
                if (parentSummary != null) parentSummary.setValue(weatherSummary(c));
                markBg.run();
                changed.run();
            }
        };
        // Fetch for the place as it is now set, and repaint the home screen: at once, so a
        // place that was removed goes, and again when the answer is in.
        final Runnable fetch = new Runnable() {
            public void run() {
                WeatherService.refresh(c, true, new Runnable() {
                    public void run() {
                        updateStatus.run();
                        host.rebuildGrid();
                    }
                });
                updateStatus.run();
                host.rebuildGrid();
            }
        };

        final Panel.Row city = p.addRow(c.getString(R.string.weather_city),
                Prefs.weatherCity(c).isEmpty()
                        ? c.getString(R.string.weather_none) : Prefs.weatherCity(c),
                null).opens();
        city.setValueColor(0xFF8FA3B8);
        city.setHelp(c.getString(R.string.weather_city_help));
        city.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildWeatherCity(c, host, new Runnable() {
                    public void run() {
                        String val = Prefs.weatherCity(c);
                        city.setValue(val.isEmpty() ? c.getString(R.string.weather_none) : val);
                        fetch.run();
                    }
                }));
            }
        });

        final Panel.Row auto = p.addRow(c.getString(R.string.weather_auto),
                c.getString(Prefs.weatherAuto(c) ? R.string.v_on : R.string.v_off), null)
                .asSwitch();
        auto.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean next = !Prefs.weatherAuto(c);
                Prefs.setWeatherAuto(c, next);
                auto.setValue(c.getString(next ? R.string.v_on : R.string.v_off));
                fetch.run();
            }
        });
        auto.setHelp(c.getString(R.string.weather_auto_help));

        status[0] = p.addRow(c.getString(R.string.weather_status), "", null);
        status[0].setHelp(c.getString(R.string.weather_status_help));
        status[0].cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { fetch.run(); }
        });

        updateStatus.run();

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    private static View buildWeatherCity(final Context c, final Host host, final Runnable onSaved) {
        final Panel p = new Panel(c, c.getString(R.string.weather_city), null, Panel.SHEET);
        p.addSectionHelp(c.getString(R.string.weather_city_help));
        final android.widget.EditText field =
                p.addField(Prefs.weatherCity(c), c.getString(R.string.weather_city_hint));

        p.addRow(c.getString(R.string.weather_city_save), "", new Runnable() {
            public void run() {
                Prefs.setWeatherCity(c, field.getText().toString().trim());
                host.closePanel();
                onSaved.run();
            }
        });
        p.addRow(c.getString(R.string.weather_city_clear), "", new Runnable() {
            public void run() {
                Prefs.setWeatherCity(c, "");
                host.closePanel();
                onSaved.run();
            }
        });
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- language

    /**
     * The languages Homestead has, each named in itself, the TV's own first. Selecting one
     * applies it at once and returns to Settings, drawn in that language; the one in use is
     * marked.
     */
    private static View buildLanguage(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_lang),
                c.getString(R.string.set_lang_help), Panel.SHEET);
        final String now = Prefs.language(c);
        View start = null;
        for (int i = 0; i < Lang.CODES.length; i++) {
            final String code = Lang.CODES[i];
            final boolean on = code.equals(now);
            final Panel.Row r = p.addRow(Lang.label(c, code), on ? c.getString(R.string.bg_in_use) : "", null);
            r.setValueColor(on ? IN_USE : 0xFF8FA3B8);
            if (on) start = r.cell;
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    host.closePanel();
                    if (code.equals(Prefs.language(c))) return;
                    Prefs.setLanguage(c, code);
                    HomeRedirectService.languageChanged(c);
                    // Settings was drawn in the old language; draw it again in the new one,
                    // back on the Language row.
                    host.closePanel();
                    focusLanguage = true;
                    host.showPanel(build(c, host));
                }
            });
        }
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });

        // Start on the language in use, one step after showPanel focuses the first row.
        final View first = start;
        if (first != null) {
            p.root.post(new Runnable() {
                public void run() {
                    p.root.post(new Runnable() { public void run() { first.requestFocus(); } });
                }
            });
        }
        return p.root;
    }

    // ---------------------------------------------------------------- remote buttons

    private static View buildRemote(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_remote),
                c.getString(R.string.set_remote_help), Panel.SHEET);

        // 0. Full-Key Intercept & Remap + Custom Keys List
        final Panel.Row captureRow = p.addRow(c.getString(R.string.set_remote_key_capture),
                c.getString(R.string.set_remote_key_capture_val), null).opens();
        captureRow.setHelp(c.getString(R.string.set_remote_key_capture_help));
        captureRow.setValueColor(0xFF7BD88F);

        final Panel.Row customListRow = p.addRow(c.getString(R.string.set_remote_custom_list),
                "", null).opens();
        customListRow.setHelp(c.getString(R.string.set_remote_custom_list_help));
        customListRow.setValueColor(0xFF8FA3B8);

        final Runnable refreshCustomSummary = new Runnable() {
            public void run() {
                int count = Prefs.customKeyCodes(c).size();
                customListRow.setValue(count == 0
                        ? c.getString(R.string.set_remote_custom_none)
                        : c.getString(R.string.set_remote_custom_count, count));
            }
        };
        refreshCustomSummary.run();

        captureRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildKeyCapture(c, host, refreshCustomSummary));
            }
        });
        customListRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildCustomKeyList(c, host, refreshCustomSummary));
            }
        });

        final Panel.Row quickAppsRow = p.addRow(c.getString(R.string.set_remote_quick_apps),
                "", null).opens();
        quickAppsRow.setHelp(c.getString(R.string.set_remote_quick_apps_help));
        quickAppsRow.setValueColor(0xFF8FA3B8);
        final Runnable refreshQuickAppsSummary = new Runnable() {
            public void run() {
                int count = Prefs.quickAppsCount(c);
                quickAppsRow.setValue(count == 0
                        ? c.getString(R.string.quick_apps_none)
                        : c.getString(R.string.quick_apps_count, count));
            }
        };
        refreshQuickAppsSummary.run();
        quickAppsRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(QuickAppsPanel.buildPicker(c, host, refreshQuickAppsSummary));
            }
        });

        // 1. Channel buttons
        p.addHeader(c.getString(R.string.set_remote_sec_channel));
        final Panel.Row chUpRow = p.addRow(c.getString(R.string.key_ch_up),
                RemoteActions.getKeyFullActionDescription(c, "ch_up"), null).opens();
        chUpRow.setValueColor(0xFF8FA3B8);
        chUpRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildKeyConfigPanel(c, host, "ch_up", new Runnable() {
                    public void run() {
                        chUpRow.setValue(RemoteActions.getKeyFullActionDescription(c, "ch_up"));
                    }
                }));
            }
        });

        final Panel.Row chDownRow = p.addRow(c.getString(R.string.key_ch_down),
                RemoteActions.getKeyFullActionDescription(c, "ch_down"), null).opens();
        chDownRow.setValueColor(0xFF8FA3B8);
        chDownRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildKeyConfigPanel(c, host, "ch_down", new Runnable() {
                    public void run() {
                        chDownRow.setValue(RemoteActions.getKeyFullActionDescription(c, "ch_down"));
                    }
                }));
            }
        });

        final Panel.Row brightModeRow = p.addRow(c.getString(R.string.set_remote_bright_mode),
                Prefs.isBrightnessModeOverlay(c)
                        ? c.getString(R.string.set_remote_bright_mode_overlay)
                        : c.getString(R.string.set_remote_bright_mode_system), null).asSwitch();
        brightModeRow.setHelp(c.getString(R.string.set_remote_bright_mode_help));
        brightModeRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean isOverlay = !Prefs.isBrightnessModeOverlay(c);
                Prefs.setBrightnessMode(c, isOverlay ? Prefs.BRIGHTNESS_MODE_OVERLAY : Prefs.BRIGHTNESS_MODE_SYSTEM);
                brightModeRow.setValue(isOverlay
                        ? c.getString(R.string.set_remote_bright_mode_overlay)
                        : c.getString(R.string.set_remote_bright_mode_system));
                if (isOverlay) RemoteActions.restoreSystemBrightness(c);
                RemoteActions.applyBrightness(c);
            }
        });

        // 2. Color buttons
        p.addHeader(c.getString(R.string.set_remote_sec_colors));
        final String[] colorKeys = { "red", "green", "yellow", "blue" };
        final int[] colorLabels = {
                R.string.key_color_red,
                R.string.key_color_green,
                R.string.key_color_yellow,
                R.string.key_color_blue
        };
        final Panel.Row[] colorRows = new Panel.Row[colorKeys.length];

        for (int i = 0; i < colorKeys.length; i++) {
            final String keyId = colorKeys[i];
            final Panel.Row row = p.addRow(c.getString(colorLabels[i]),
                    RemoteActions.getKeyFullActionDescription(c, keyId), null).opens();
            row.setValueColor(0xFF8FA3B8);
            row.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    host.showPanel(buildKeyConfigPanel(c, host, keyId, new Runnable() {
                        public void run() {
                            row.setValue(RemoteActions.getKeyFullActionDescription(c, keyId));
                        }
                    }));
                }
            });
            colorRows[i] = row;
        }

        p.addNote(c.getString(R.string.set_remote_note));

        p.addRow(c.getString(R.string.set_remote_reset), "", new Runnable() {
            public void run() {
                Prefs.resetRemoteDefaults(c);
                chUpRow.setValue(RemoteActions.getKeyFullActionDescription(c, "ch_up"));
                chDownRow.setValue(RemoteActions.getKeyFullActionDescription(c, "ch_down"));
                brightModeRow.setValue(Prefs.isBrightnessModeOverlay(c)
                        ? c.getString(R.string.set_remote_bright_mode_overlay)
                        : c.getString(R.string.set_remote_bright_mode_system));
                for (int i = 0; i < colorRows.length; i++) {
                    colorRows[i].setValue(RemoteActions.getKeyFullActionDescription(c, colorKeys[i]));
                }
                refreshCustomSummary.run();
                RemoteActions.restoreSystemBrightness(c);
                RemoteActions.applyBrightness(c);
                RemoteActions.updateKeyFilter(c);
                android.widget.Toast.makeText(c, R.string.set_remote_reset_done,
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        }).setHelp(c.getString(R.string.set_remote_reset_help));

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() {
                host.closePanel();
            }
        });

        return p.root;
    }

    private static void saveKeyAction(Context c, String keyId, boolean isLongPress, String action) {
        if (isLongPress) {
            Prefs.setKeyLongAction(c, keyId, action);
        } else {
            Prefs.setKeyAction(c, keyId, action);
        }
        if (keyId != null && keyId.startsWith("code_")) {
            try {
                int code = Integer.parseInt(keyId.substring(5));
                boolean hasAny = !Prefs.keyAction(c, keyId).isEmpty()
                        || !Prefs.keyLongAction(c, keyId).isEmpty();
                if (hasAny) {
                    Prefs.addCustomKeyCode(c, code, RemoteActions.cleanKeyName(code));
                } else {
                    Prefs.removeCustomKeyCode(c, code);
                }
            } catch (Throwable ignored) { }
        }
        RemoteActions.updateKeyFilter(c);
    }

    private static void clearKeyActions(Context c, String keyId) {
        Prefs.setKeyAction(c, keyId, "");
        Prefs.setKeyLongAction(c, keyId, "");
        if (keyId != null && keyId.startsWith("code_")) {
            try {
                int code = Integer.parseInt(keyId.substring(5));
                Prefs.removeCustomKeyCode(c, code);
            } catch (Throwable ignored) { }
        }
        RemoteActions.updateKeyFilter(c);
    }

    /**
     * Full-key intercept & remap screen:
     * Immediately upon entering, excludes ONLY Back and Home, intercepts every other remote key,
     * detects its keyCode/name, then unlocks navigation so the user can assign a custom replacement.
     */
    private static View buildKeyCapture(final Context c, final Host host, final Runnable onUpdated) {
        final Panel p = new Panel(c, c.getString(R.string.key_capture_title),
                c.getString(R.string.key_capture_sub), Panel.SHEET);

        final Panel.Row statusRow = p.addRow(c.getString(R.string.key_test_status),
                c.getString(R.string.key_capture_listening), null);
        statusRow.setValueColor(0xFFFFB74D);

        final Panel.Row keyRow = p.addRow(c.getString(R.string.key_test_detected_name),
                c.getString(R.string.key_capture_wait_hint), null);
        keyRow.setValueColor(0xFFE8EEF6);

        final Panel.Row currentActRow = p.addRow(c.getString(R.string.key_test_action), "-", null);
        currentActRow.setValueColor(0xFF8FA3B8);

        final String[] capturedKeyId = { null };

        final Panel.Row shortRow = p.addRow(c.getString(R.string.set_remote_key_short), "", null).opens();
        shortRow.setHelp(c.getString(R.string.set_remote_key_short_help));
        shortRow.setValueColor(0xFF8FA3B8);

        final Panel.Row longRow = p.addRow(c.getString(R.string.set_remote_key_long), "", null).opens();
        longRow.setHelp(c.getString(R.string.set_remote_key_long_help));
        longRow.setValueColor(0xFF8FA3B8);

        final Panel.Row clearRow = p.addRow(c.getString(R.string.set_remote_key_clear), "", null);
        final Panel.Row reCaptureRow = p.addRow(c.getString(R.string.key_capture_reenter), "", null);
        reCaptureRow.setHelp(c.getString(R.string.key_capture_reenter_help));

        p.addNote(c.getString(R.string.key_capture_note));

        final Panel.Row backRow = p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() {
                host.closePanel();
            }
        });

        final Runnable refreshCaptured = new Runnable() {
            public void run() {
                String kid = capturedKeyId[0];
                if (kid == null) {
                    currentActRow.setValue("-");
                    shortRow.setValue(c.getString(R.string.key_test_press_to_config));
                    longRow.setValue(c.getString(R.string.key_test_press_to_config));
                    shortRow.cell.setEnabled(false);
                    longRow.cell.setEnabled(false);
                    clearRow.cell.setEnabled(false);
                } else {
                    String sAct = Prefs.keyAction(c, kid);
                    String lAct = Prefs.keyLongAction(c, kid);
                    currentActRow.setValue(RemoteActions.getKeyFullActionDescription(c, kid));
                    shortRow.setValue(sAct.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, sAct));
                    longRow.setValue(lAct.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, lAct));
                    shortRow.cell.setEnabled(true);
                    longRow.cell.setEnabled(true);
                    clearRow.cell.setEnabled(!sAct.isEmpty() || !lAct.isEmpty());
                }
                if (onUpdated != null) onUpdated.run();
            }
        };

        final Runnable[] startCaptureHolder = new Runnable[1];
        final RemoteActions.KeyCaptureListener captureListener = new RemoteActions.KeyCaptureListener() {
            @Override
            public void onKeyCaptured(int keyCode, String keyName) {
                String kid = RemoteActions.captureKeyId(keyCode);
                capturedKeyId[0] = kid;
                statusRow.setValue(c.getString(R.string.key_capture_captured));
                statusRow.setValueColor(0xFFA7D28F);
                keyRow.setValue(RemoteActions.keyTitle(c, kid));
                refreshCaptured.run();
                shortRow.cell.post(new Runnable() {
                    public void run() {
                        shortRow.cell.requestFocus();
                    }
                });
            }
        };

        startCaptureHolder[0] = new Runnable() {
            public void run() {
                capturedKeyId[0] = null;
                statusRow.setValue(c.getString(R.string.key_capture_listening));
                statusRow.setValueColor(0xFFFFB74D);
                keyRow.setValue(c.getString(R.string.key_capture_wait_hint));
                refreshCaptured.run();
                RemoteActions.setKeyCapturing(c, true, captureListener);
            }
        };

        final View.OnAttachStateChangeListener pickerResume = new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) { }
            public void onViewDetachedFromWindow(View v) {
                boolean alive = android.os.Build.VERSION.SDK_INT >= 19
                        ? p.root.isAttachedToWindow() : p.root.getParent() != null;
                if (alive) {
                    RemoteActions.setKeyCapturing(c, true, captureListener);
                }
            }
        };

        shortRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (capturedKeyId[0] == null) return;
                RemoteActions.setKeyCapturing(c, false, null);
                View picker = buildActionPicker(c, host, capturedKeyId[0], false, refreshCaptured);
                picker.addOnAttachStateChangeListener(pickerResume);
                host.showPanel(picker);
            }
        });
        longRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (capturedKeyId[0] == null) return;
                RemoteActions.setKeyCapturing(c, false, null);
                View picker = buildActionPicker(c, host, capturedKeyId[0], true, refreshCaptured);
                picker.addOnAttachStateChangeListener(pickerResume);
                host.showPanel(picker);
            }
        });
        clearRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (capturedKeyId[0] == null) return;
                clearKeyActions(c, capturedKeyId[0]);
                refreshCaptured.run();
            }
        });
        reCaptureRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startCaptureHolder[0].run();
            }
        });

        p.root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {
                if (capturedKeyId[0] == null) {
                    startCaptureHolder[0].run();
                } else {
                    RemoteActions.setKeyCapturing(c, true, captureListener);
                }
            }
            public void onViewDetachedFromWindow(View v) {
                RemoteActions.setKeyCapturing(c, false, null);
                if (onUpdated != null) onUpdated.run();
            }
        });

        return p.root;
    }

    private static View buildCustomKeyList(final Context c, final Host host, final Runnable onUpdated) {
        final Panel p = new Panel(c, c.getString(R.string.set_remote_custom_list),
                c.getString(R.string.set_remote_custom_list_help), Panel.SHEET);

        p.addRow(c.getString(R.string.key_capture_add_new), "", new Runnable() {
            public void run() {
                host.closePanel();
                host.showPanel(buildKeyCapture(c, host, onUpdated));
            }
        }).opens();

        List<Integer> codes = Prefs.customKeyCodes(c);
        if (codes.isEmpty()) {
            p.addNote(c.getString(R.string.set_remote_custom_empty_note));
        } else {
            p.addHeader(c.getString(R.string.set_remote_custom_list));
            for (int i = 0; i < codes.size(); i++) {
                final int code = codes.get(i);
                final String keyId = "code_" + code;
                final Panel.Row r = p.addRow(RemoteActions.keyTitle(c, keyId),
                        RemoteActions.getKeyFullActionDescription(c, keyId), null).opens();
                r.setValueColor(0xFF8FA3B8);
                r.cell.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        host.showPanel(buildKeyConfigPanel(c, host, keyId, new Runnable() {
                            public void run() {
                                r.setValue(RemoteActions.getKeyFullActionDescription(c, keyId));
                                if (onUpdated != null) onUpdated.run();
                            }
                        }));
                    }
                });
            }
        }

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() {
                host.closePanel();
            }
        });

        return p.root;
    }

    private static View buildKeyConfigPanel(final Context c, final Host host,
                                            final String keyId, final Runnable onDone) {
        String keyTitle = RemoteActions.keyTitle(c, keyId);
        final Panel p = new Panel(c, keyTitle,
                c.getString(R.string.set_remote_key_sub), Panel.SHEET);

        // Row 1: Short Press Action
        final Panel.Row shortRow = p.addRow(c.getString(R.string.set_remote_key_short), "", null).opens();
        shortRow.setValueColor(0xFF8FA3B8);
        shortRow.setHelp(c.getString(R.string.set_remote_key_short_help));
        shortRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildActionPicker(c, host, keyId, false, new Runnable() {
                    public void run() {
                        String act = Prefs.keyAction(c, keyId);
                        shortRow.setValue(act.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, act));
                        if (onDone != null) onDone.run();
                    }
                }));
            }
        });

        // Row 2: Long Press Action
        final Panel.Row longRow = p.addRow(c.getString(R.string.set_remote_key_long), "", null).opens();
        longRow.setValueColor(0xFF8FA3B8);
        longRow.setHelp(c.getString(R.string.set_remote_key_long_help));
        longRow.cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                host.showPanel(buildActionPicker(c, host, keyId, true, new Runnable() {
                    public void run() {
                        String act = Prefs.keyLongAction(c, keyId);
                        longRow.setValue(act.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, act));
                        if (onDone != null) onDone.run();
                    }
                }));
            }
        });

        final Runnable refreshRows = new Runnable() {
            public void run() {
                String sAct = Prefs.keyAction(c, keyId);
                String lAct = Prefs.keyLongAction(c, keyId);
                shortRow.setValue(sAct.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, sAct));
                longRow.setValue(lAct.isEmpty() ? c.getString(R.string.key_act_none) : RemoteActions.actionLabel(c, lAct));
            }
        };
        refreshRows.run();

        // Row 3: Clear all actions for this key
        p.addRow(c.getString(R.string.set_remote_key_clear), "", new Runnable() {
            public void run() {
                clearKeyActions(c, keyId);
                refreshRows.run();
                if (onDone != null) onDone.run();
            }
        });

        // Row 4: Back
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() {
                host.closePanel();
            }
        });

        return p.root;
    }

    private static View buildActionPicker(final Context c, final Host host,
                                          final String keyId, final boolean isLongPress, final Runnable onDone) {
        String keyTitle = RemoteActions.keyTitle(c, keyId);
        String title = keyTitle + " (" + c.getString(isLongPress ? R.string.set_remote_key_long_title : R.string.set_remote_key_short_title) + ")";
        final Panel p = new Panel(c, title,
                c.getString(isLongPress ? R.string.set_remote_key_long_help : R.string.set_remote_picker_help), Panel.SHEET);

        final String currentAction = isLongPress ? Prefs.keyLongAction(c, keyId) : Prefs.keyAction(c, keyId);
        final List<Panel.Row> rows = new ArrayList<Panel.Row>();
        final List<String> actions = new ArrayList<String>();

        final Runnable inUse = new Runnable() {
            public void run() {
                String now = isLongPress ? Prefs.keyLongAction(c, keyId) : Prefs.keyAction(c, keyId);
                for (int i = 0; i < rows.size(); i++) {
                    boolean on = actions.get(i).equals(now);
                    rows.get(i).setValue(on ? c.getString(R.string.bg_in_use) : "");
                    rows.get(i).setValueColor(on ? IN_USE : 0xFF8FA3B8);
                }
            }
        };

        // Standard actions
        final String[] standardActions = {
                "",
                "quick_apps",
                "set_homestead",
                "info_hud",
                "picture_settings",
                "screen_display",
                "sleep",
                "inputs",
                "cycle_inputs",
                "hdmi_1",
                "hdmi_2",
                "hdmi_3",
                "hdmi_4",
                "livetv",
                "mute",
                "home",
                "back",
                "vol_up",
                "vol_down",
                "brightness_up",
                "brightness_down",
                "mask_off",
                "mask_100",
                "corner_guard"
        };

        p.addHeader(c.getString(R.string.set_remote_sec_standard));
        for (int i = 0; i < standardActions.length; i++) {
            final String act = standardActions[i];
            final Panel.Row r = p.addRow(RemoteActions.actionLabel(c, act), "", null);
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    saveKeyAction(c, keyId, isLongPress, act);
                    if (onDone != null) onDone.run();
                    host.closePanel();
                }
            });
            rows.add(r);
            actions.add(act);
        }

        // Homestead Settings Section
        final String[] homesteadActions = {
                "quick_apps",
                "set_corner_guard",
                "set_homestead",
                "set_health",
                "set_debloat",
                "set_firetv"
        };
        p.addHeader(c.getString(R.string.set_remote_sec_homestead));
        for (int i = 0; i < homesteadActions.length; i++) {
            final String act = homesteadActions[i];
            final Panel.Row r = p.addRow(RemoteActions.actionLabel(c, act), "", null);
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    saveKeyAction(c, keyId, isLongPress, act);
                    if (onDone != null) onDone.run();
                    host.closePanel();
                }
            });
            rows.add(r);
            actions.add(act);
        }

        // Built-in System Settings Section
        final String[] systemActions = {
                "info_hud",
                "picture_settings",
                "screen_display",
                "sys_settings",
                "sys_display",
                "sys_network",
                "sys_apps",
                "sys_controllers",
                "sys_preferences",
                "sys_device",
                "sys_accessibility",
                "sys_equipment"
        };
        p.addHeader(c.getString(R.string.set_remote_sec_system));
        for (int i = 0; i < systemActions.length; i++) {
            final String act = systemActions[i];
            final Panel.Row r = p.addRow(RemoteActions.actionLabel(c, act), "", null);
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    saveKeyAction(c, keyId, isLongPress, act);
                    if (onDone != null) onDone.run();
                    host.closePanel();
                }
            });
            rows.add(r);
            actions.add(act);
        }

        // Installed Apps Section
        p.addHeader(c.getString(R.string.set_remote_sec_apps));
        List<AppModel.Item> items = AppModel.allItems();
        Set<String> seenPkgs = new HashSet<String>();
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                AppModel.Item it = items.get(i);
                if (it.type == AppModel.TYPE_APP && it.pkg != null && !seenPkgs.contains(it.pkg)) {
                    seenPkgs.add(it.pkg);
                    final String act = "app:" + it.pkg;
                    final Panel.Row r = p.addRow(it.label, "", null);
                    r.cell.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            saveKeyAction(c, keyId, isLongPress, act);
                            if (onDone != null) onDone.run();
                            host.closePanel();
                        }
                    });
                    rows.add(r);
                    actions.add(act);
                }
            }
        }

        inUse.run();

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });

        int idx = actions.indexOf(currentAction);
        final View start = rows.get(Math.max(0, idx)).cell;
        p.root.post(new Runnable() {
            public void run() {
                p.root.post(new Runnable() { public void run() { start.requestFocus(); } });
            }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- bing region

    /**
     * The regions Bing offers a daily image for, the TV's own first. Selecting one applies it
     * at once and returns to the background page; the one in use is marked.
     */
    private static View buildBingMarket(final Context c, final Host host,
                                        final Panel.Row summary, final Runnable mark,
                                        final Runnable changed) {
        final Panel p = new Panel(c, c.getString(R.string.bg_bing_market),
                c.getString(R.string.bg_bing_market_help), Panel.SHEET);

        final List<Panel.Row> rows = new ArrayList<Panel.Row>();
        final List<String> codes = new ArrayList<String>();
        final Runnable inUse = new Runnable() {
            public void run() {
                String now = BingWallpaper.chosenMarket(c);
                for (int i = 0; i < rows.size(); i++) {
                    boolean on = codes.get(i).equals(now);
                    rows.get(i).setValue(on ? c.getString(R.string.bg_in_use) : "");
                    rows.get(i).setValueColor(on ? IN_USE : 0xFF8FA3B8);
                }
            }
        };

        String[] markets = BingWallpaper.markets();
        for (int i = 0; i < markets.length; i++) {
            final String code = markets[i];
            final Panel.Row r = p.addRow(BingWallpaper.marketLabel(c, code), "", null);
            r.cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!code.equals(BingWallpaper.chosenMarket(c))) {
                        Prefs.setBingMarket(c, code);
                        summary.setValue(BingWallpaper.marketLabel(c));
                        // Nothing on screen changes, and nothing is sent, unless Bing is
                        // the look in use. Then it goes as on the Bing row: ask now, and
                        // the grid repaints itself when the image lands.
                        if (Backgrounds.BING_ID.equals(Backgrounds.currentId(c))) {
                            BingWallpaper.refresh(c, true, new Runnable() {
                                public void run() {
                                    mark.run();
                                    changed.run();
                                }
                            });
                            mark.run();
                            host.rebuildGrid();
                            changed.run();
                        }
                    }
                    host.closePanel();
                }
            });
            rows.add(r);
            codes.add(code);
        }
        inUse.run();

        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });

        // Start on the region in use, one step after showPanel focuses the first row.
        final View start = rows.get(Math.max(0, codes.indexOf(BingWallpaper.chosenMarket(c)))).cell;
        p.root.post(new Runnable() {
            public void run() {
                p.root.post(new Runnable() { public void run() { start.requestFocus(); } });
            }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- PIN lock

    /** The number of locked apps, or "off" while no PIN is set. */
    private static String pinLockSummary(Context c) {
        return Pin.isSet(c) ? String.valueOf(Pin.lockedCount(c)) : c.getString(R.string.v_off);
    }

    /**
     * The PIN lock's page. With a PIN set it is reached only through the PIN, so changing or
     * removing it here asks for nothing more. Without one it only says how to lock an app.
     */
    private static View buildPinLock(final Context c, final Host host) {
        final String title = c.getString(R.string.set_pinlock);
        final Panel p = new Panel(c, title, null, Panel.SHEET);
        if (!Pin.isSet(c)) {
            p.addText(c.getString(R.string.pinlock_intro));
            p.addText(c.getString(R.string.pinlock_limits));
        } else {
            p.addRow(c.getString(R.string.pinlock_change), "", new Runnable() {
                public void run() {
                    host.showPanel(PinPanel.choose(c, host, title, new Runnable() {
                        public void run() {
                            android.widget.Toast.makeText(c, R.string.pinlock_changed,
                                    android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }));
                }
            }).opens().setHelp(c.getString(R.string.pinlock_limits));
            p.addRow(c.getString(R.string.pinlock_remove), "", new Runnable() {
                public void run() {
                    Pin.clear(c);
                    android.widget.Toast.makeText(c, R.string.pinlock_removed,
                            android.widget.Toast.LENGTH_SHORT).show();
                    host.closePanel();
                }
            }).setHelp(c.getString(R.string.pinlock_remove_help));
        }
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- hidden list

    private static View buildHiddenList(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_hidden),
                c.getString(R.string.set_hidden_sub), Panel.SHEET);

        Set<String> keys = Prefs.hidden(c);
        if (keys.isEmpty()) {
            p.addNote(c.getString(R.string.set_hidden_none));
        } else {
            // Resolve keys to human labels through the full model, not the visible list.
            List<AppModel.Item> all = AppModel.allItems();
            List<String> rows = new ArrayList<String>();
            final List<String> rowKeys = new ArrayList<String>();
            for (String k : keys) {
                String label = k;
                for (int i = 0; i < all.size(); i++) {
                    if (k.equals(all.get(i).key())) { label = all.get(i).label; break; }
                }
                // Live TV leaves the model when its app is switched off; still name it.
                if (label.equals(AppModel.LIVETV_KEY)) label = c.getString(R.string.home_livetv);
                rows.add(label);
                rowKeys.add(k);
            }
            // Stable, readable order.
            for (int i = 0; i < rows.size(); i++) {
                for (int j = i + 1; j < rows.size(); j++) {
                    if (rows.get(j).compareToIgnoreCase(rows.get(i)) < 0) {
                        Collections.swap(rows, i, j);
                        Collections.swap(rowKeys, i, j);
                    }
                }
            }
            for (int i = 0; i < rows.size(); i++) {
                final String key = rowKeys.get(i);
                final Panel.Row r = p.addRow(rows.get(i), c.getString(R.string.set_hidden_value), null);
                r.cell.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        Prefs.setHidden(c, key, false);
                        r.setValue(c.getString(R.string.set_shown_value));
                        r.cell.setEnabled(false);
                        host.rebuildGrid();
                    }
                });
            }
            p.addRow(c.getString(R.string.set_show_all), "", new Runnable() {
                public void run() {
                    Prefs.clearHidden(c);
                    host.rebuildGrid();
                    host.closePanel();
                }
            });
        }
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- pinned list

    /** The pinned tiles in their order, each unpinned with a press; the grid follows. */
    private static View buildPinnedList(final Context c, final Host host) {
        final Panel p = new Panel(c, c.getString(R.string.set_pinned),
                c.getString(R.string.set_pinned_sub), Panel.SHEET);

        List<String> keys = Prefs.pinned(c);
        if (keys.isEmpty()) {
            p.addNote(c.getString(R.string.set_pinned_none));
        } else {
            List<AppModel.Item> all = AppModel.allItems();
            for (int i = 0; i < keys.size(); i++) {
                final String key = keys.get(i);
                String label = key;
                for (int j = 0; j < all.size(); j++) {
                    if (key.equals(all.get(j).key())) { label = all.get(j).label; break; }
                }
                if (label.equals(AppModel.LIVETV_KEY)) label = c.getString(R.string.home_livetv);
                final Panel.Row r = p.addRow(label, c.getString(R.string.set_pinned_value), null);
                r.cell.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        Prefs.unpin(c, key);
                        r.setValue(c.getString(R.string.set_unpinned_value));
                        r.cell.setEnabled(false);
                        AppModel.resort(c);
                        host.rebuildGrid();
                    }
                });
            }
            p.addRow(c.getString(R.string.set_unpin_all), "", new Runnable() {
                public void run() {
                    Prefs.clearPinned(c);
                    AppModel.resort(c);
                    host.rebuildGrid();
                    host.closePanel();
                }
            });
        }
        p.addRow(c.getString(R.string.set_back), "", new Runnable() {
            public void run() { host.closePanel(); }
        });
        return p.root;
    }

    // ---------------------------------------------------------------- labels

    /** Read by Panel's switches, which draw a toggle instead of showing this text. */
    private static String onOff(boolean b) { return b ? "On" : "Off"; }

    private static String sortLabel(Context c) {
        return c.getString(Prefs.sort(c) == Prefs.SORT_ALPHA ? R.string.set_sort_az : R.string.set_sort_last);
    }

    private static String clockLabel(Context c) {
        switch (Prefs.clockMode(c)) {
            case Prefs.CLOCK_12H: return c.getString(R.string.set_clock_12);
            case Prefs.CLOCK_OFF: return c.getString(R.string.set_off);
            default: return c.getString(R.string.set_clock_24);
        }
    }

    private static String dateLabel(Context c) {
        switch (Prefs.dateFormat(c)) {
            case Prefs.DATE_LONG: return c.getString(R.string.opt_date_long);
            case Prefs.DATE_SHORT: return c.getString(R.string.opt_date_short);
            default: return c.getString(R.string.set_off);
        }
    }

    private static String resourcesLabel(Context c) {
        switch (Prefs.resourceInfo(c)) {
            case Prefs.RES_RAM_STORAGE: return c.getString(R.string.opt_res_ram_storage);
            case Prefs.RES_RAM_ONLY: return c.getString(R.string.opt_res_ram_only);
            default: return c.getString(R.string.set_off);
        }
    }
}
