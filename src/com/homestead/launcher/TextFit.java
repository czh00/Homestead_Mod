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

import android.text.Editable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Automatically scales a TextView's text size down from maxSp to minSp whenever its text
 * would overflow its available width/height/maxLines, preventing awkward ellipsis truncation
 * across languages, tiles, panels, dialogs, and overlays.
 */
public final class TextFit {

    private static final int TAG_STATE = 0x7F0F0001;

    private static final class State {
        CharSequence lastText;
        int lastW = -1;
        int lastH = -1;
        boolean fitting;
        Runnable pendingFit;
    }

    private TextFit() { }

    /**
     * Attaches auto-scaling to a TextView.
     * @param maxLines Maximum allowed lines; pass 0 for height-constrained multiline text.
     */
    public static void attach(final TextView tv, final int minSp, final int maxSp, final int maxLines) {
        attach(tv, minSp, maxSp, maxLines, 0);
    }

    /**
     * Attaches auto-scaling with an initial approximate width hint (px) so pre-layout passes
     * start close to the final size.
     */
    public static void attach(final TextView tv, final int minSp, final int maxSp,
                              final int maxLines, int approxWidthPx) {
        if (tv == null) return;

        if (maxLines == 1) {
            tv.setSingleLine(true);
        } else if (maxLines > 1) {
            tv.setSingleLine(false);
            tv.setMaxLines(maxLines);
        } else {
            tv.setSingleLine(false);
            tv.setMaxLines(Integer.MAX_VALUE);
        }
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxSp);

        final State state = new State();
        tv.setTag(TAG_STATE, state);

        state.pendingFit = new Runnable() {
            @Override
            public void run() {
                if (state.fitting) return;
                int w = availableWidth(tv, tv.getWidth());
                int h = availableHeight(tv, tv.getHeight());
                if (w > 0) {
                    fitNow(tv, state, w, h, minSp, maxSp, maxLines);
                }
            }
        };

        if (approxWidthPx > 0 && tv.getText() != null && tv.getText().length() > 0) {
            fitNow(tv, state, approxWidthPx, 0, minSp, maxSp, maxLines);
        }

        tv.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (state.fitting) return;
                state.lastText = null;
                state.fitting = true;
                try {
                    float density = tv.getResources().getDisplayMetrics().scaledDensity;
                    float targetPx = maxSp * density;
                    if (Math.abs(tv.getTextSize() - targetPx) > 0.5f) {
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxSp);
                    }
                } finally {
                    state.fitting = false;
                }
                tv.removeCallbacks(state.pendingFit);
                tv.post(state.pendingFit);
            }
        });

        tv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (state.fitting) return;
                int w = availableWidth(tv, right - left);
                int h = availableHeight(tv, bottom - top);
                if (w > 0) {
                    fitNow(tv, state, w, h, minSp, maxSp, maxLines);
                }
            }
        });
    }

    /** Manually adjusts text size immediately given an explicit pixel width/height. */
    public static void fitImmediate(TextView tv, CharSequence text,
                                    int minSp, int maxSp, int maxLines, int widthPx, int heightPx) {
        if (tv == null || text == null || text.length() == 0 || widthPx <= 0) return;
        int bestSp = computeBestSp(tv, text, minSp, maxSp, maxLines, widthPx, heightPx);
        applySp(tv, null, bestSp);
    }

    private static int availableWidth(TextView tv, int rawW) {
        int maxW = tv.getMaxWidth();
        if (maxW > 0 && maxW < Integer.MAX_VALUE) {
            rawW = rawW > 0 ? Math.min(rawW, maxW) : maxW;
        }
        return rawW - tv.getCompoundPaddingLeft() - tv.getCompoundPaddingRight();
    }

    private static int availableHeight(TextView tv, int rawH) {
        ViewGroup.LayoutParams lp = tv.getLayoutParams();
        boolean fixed = lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT;
        int maxH = tv.getMaxHeight();
        if (maxH > 0 && maxH < Integer.MAX_VALUE) {
            int capped = (fixed && rawH > 0) ? Math.min(rawH, maxH) : maxH;
            return capped - tv.getCompoundPaddingTop() - tv.getCompoundPaddingBottom();
        }
        if (fixed && rawH > 0) {
            return rawH - tv.getCompoundPaddingTop() - tv.getCompoundPaddingBottom();
        }
        return 0;
    }

    private static void fitNow(TextView tv, State state, int w, int h,
                               int minSp, int maxSp, int maxLines) {
        CharSequence txt = tv.getText();
        if (txt == null || txt.length() == 0 || w <= 0) {
            if (state != null) {
                state.lastText = txt;
                state.lastW = w;
                state.lastH = h;
            }
            return;
        }
        if (state != null && w == state.lastW && h == state.lastH
                && TextUtils.equals(txt, state.lastText)) {
            return;
        }
        int bestSp = computeBestSp(tv, txt, minSp, maxSp, maxLines, w, h);
        if (state != null) {
            state.lastText = txt.toString();
            state.lastW = w;
            state.lastH = h;
        }
        applySp(tv, state, bestSp);
    }

    private static int computeBestSp(TextView tv, CharSequence txt,
                                     int minSp, int maxSp, int maxLines, int width, int height) {
        try {
            float density = tv.getResources().getDisplayMetrics().scaledDensity;
            if (density <= 0f) density = 1f;
            TextPaint paint = new TextPaint(tv.getPaint());
            int bestSp = minSp;
            for (int sp = maxSp; sp >= minSp; sp--) {
                paint.setTextSize(sp * density);
                if (maxLines == 1) {
                    if (paint.measureText(txt, 0, txt.length()) <= width) {
                        if (height <= 0) {
                            bestSp = sp;
                            break;
                        }
                        android.graphics.Paint.FontMetricsInt fm = paint.getFontMetricsInt();
                        if ((fm.descent - fm.ascent) <= height + 2) {
                            bestSp = sp;
                            break;
                        }
                    }
                } else {
                    StaticLayout layout = new StaticLayout(txt, paint, width,
                            Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, false);
                    boolean linesOk = (maxLines <= 0 || layout.getLineCount() <= maxLines);
                    boolean heightOk = (height <= 0 || layout.getHeight() <= height);
                    if (linesOk && heightOk) {
                        bestSp = sp;
                        break;
                    }
                }
            }
            return bestSp;
        } catch (Throwable ignored) {
            return minSp;
        }
    }

    private static void applySp(TextView tv, State state, int sp) {
        float density = tv.getResources().getDisplayMetrics().scaledDensity;
        float targetPx = sp * density;
        if (Math.abs(tv.getTextSize() - targetPx) <= 0.5f) return;
        if (state != null) state.fitting = true;
        try {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        } finally {
            if (state != null) state.fitting = false;
        }
    }
}
