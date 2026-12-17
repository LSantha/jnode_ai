/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 59 Temple Place, Suite 330, Boston, MA 02111-1301 USA.
 */

package org.jnode.vm;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Implementation backing the ShapeSpanIterator native stubs
 * (see sun.java2d.pipe.NativeShapeSpanIterator). Kept in
 * the VM package as an ordinary class: stub-dispatched
 * methods fault on same-class calls in this VM, so the
 * stubs delegate here with a single external call.
 * required for the classlib SunGraphics2D pipeline (shape
 * clips and non-AA span fills) on JNode. Segments are stored
 * flattened; spans are generated per scanline with pixel-
 * center sampling (matching non-AA fill semantics).
 *
 * @see sun.java2d.pipe.ShapeSpanIterator
 * @author Levente S\u00e1ntha
 */
public final class ShapeSpanIteratorImpl {

    private ShapeSpanIteratorImpl() {
    }

    private static final Map<Object, Object> REGISTRY =
        new IdentityHashMap<Object, Object>();

    // java.awt.geom.PathIterator constant values, inlined:
    // this class lives in the VM core plugin, whose boot
    // image classpath has no AWT classes to resolve against.
    private static final int WIND_EVEN_ODD = 0;
    private static final int WIND_NON_ZERO = 1;
    private static final int SEG_MOVETO = 0;
    private static final int SEG_LINETO = 1;
    private static final int SEG_QUADTO = 2;
    private static final int SEG_CUBICTO = 3;
    private static final int SEG_CLOSE = 4;

    static final class State {
        float[] seg = new float[256];
        int segCount;
        boolean normalize;
        int rule = WIND_NON_ZERO;
        boolean outputSet;
        int olox;
        int oloy;
        int ohix;
        int ohiy;
        float curX;
        float curY;
        float startX;
        float startY;
        boolean hasCur;
        int curYRow;
        boolean curYInit;
        List<int[]> rowSpans;
        int rowSpanIdx;
    }

    private static State state(Object instance) {
        synchronized (REGISTRY) {
            final Object existing = REGISTRY.get(instance);
            if (existing != null) {
                return (State) existing;
            }
            final State created = new State();
            REGISTRY.put(instance, created);
            return created;
        }
    }

    private static float snap(State st, float v) {
        return st.normalize ? (Math.round(v * 4.0f) / 4.0f) : v;
    }

    private static void addSeg(State st, float x1, float y1, float x2, float y2) {
        if (st.segCount * 4 + 4 > st.seg.length) {
            float[] nb = new float[st.seg.length * 2];
            System.arraycopy(st.seg, 0, nb, 0, st.seg.length);
            st.seg = nb;
        }
        final int o = st.segCount * 4;
        st.seg[o] = x1;
        st.seg[o + 1] = y1;
        st.seg[o + 2] = x2;
        st.seg[o + 3] = y2;
        st.segCount++;
    }

    private static void doMoveTo(State st, float x, float y) {
        x = snap(st, x);
        y = snap(st, y);
        st.curX = st.startX = x;
        st.curY = st.startY = y;
        st.hasCur = true;
    }

    private static void doLineTo(State st, float x, float y) {
        x = snap(st, x);
        y = snap(st, y);
        if (!st.hasCur) {
            doMoveTo(st, x, y);
            return;
        }
        addSeg(st, st.curX, st.curY, x, y);
        st.curX = x;
        st.curY = y;
    }

    private static void doQuadTo(State st, float x1, float y1, float x2, float y2) {
        x1 = snap(st, x1);
        y1 = snap(st, y1);
        x2 = snap(st, x2);
        y2 = snap(st, y2);
        if (!st.hasCur) {
            doMoveTo(st, x2, y2);
            return;
        }
        final double dx = Math.max(Math.abs(x1 - (st.curX + x2) * 0.5),
            Math.abs(y1 - (st.curY + y2) * 0.5));
        int n = (int) Math.ceil(dx * 4.0);
        if (n < 1) {
            n = 1;
        }
        if (n > 64) {
            n = 64;
        }
        final float px = st.curX;
        final float py = st.curY;
        for (int i = 1; i <= n; i++) {
            final double t = (double) i / n;
            final double mt = 1.0 - t;
            final float qx = (float) (mt * mt * px + 2.0 * mt * t * x1 + t * t * x2);
            final float qy = (float) (mt * mt * py + 2.0 * mt * t * y1 + t * t * y2);
            addSeg(st, st.curX, st.curY, qx, qy);
            st.curX = qx;
            st.curY = qy;
        }
    }

    private static void doCurveTo(State st, float x1, float y1, float x2, float y2, float x3, float y3) {
        x1 = snap(st, x1);
        y1 = snap(st, y1);
        x2 = snap(st, x2);
        y2 = snap(st, y2);
        x3 = snap(st, x3);
        y3 = snap(st, y3);
        if (!st.hasCur) {
            doMoveTo(st, x3, y3);
            return;
        }
        final double dx = Math.max(
            Math.abs(x1 - (st.curX + x3) * 0.5), Math.abs(x2 - (st.curX + x3) * 0.5));
        final double dy = Math.max(
            Math.abs(y1 - (st.curY + y3) * 0.5), Math.abs(y2 - (st.curY + y3) * 0.5));
        int n = (int) Math.ceil(Math.max(dx, dy) * 4.0);
        if (n < 1) {
            n = 1;
        }
        if (n > 64) {
            n = 64;
        }
        final float px = st.curX;
        final float py = st.curY;
        for (int i = 1; i <= n; i++) {
            final double t = (double) i / n;
            final double mt = 1.0 - t;
            final float qx = (float) (mt * mt * mt * px + 3.0 * mt * mt * t * x1
                + 3.0 * mt * t * t * x2 + t * t * t * x3);
            final float qy = (float) (mt * mt * mt * py + 3.0 * mt * mt * t * y1
                + 3.0 * mt * t * t * y2 + t * t * t * y3);
            addSeg(st, st.curX, st.curY, qx, qy);
            st.curX = qx;
            st.curY = qy;
        }
    }

    private static void doClosePath(State st) {
        if (st.hasCur) {
            addSeg(st, st.curX, st.curY, st.startX, st.startY);
            st.curX = st.startX;
            st.curY = st.startY;
        }
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#initIDs()
     */
    private static void initIDs() {
        //todo implement it
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#appendPoly(int[], int[], int, int, int)
     */
    public static void appendPoly(Object instance, int[] xPoints, int[] yPoints,
            int nPoints, int xoff, int yoff) {
        final State st = state(instance);
        if (nPoints <= 0) {
            return;
        }
        doMoveTo(st, xPoints[0] + xoff, yPoints[0] + yoff);
        for (int i = 1; i < nPoints; i++) {
            doLineTo(st, xPoints[i] + xoff, yPoints[i] + yoff);
        }
        doClosePath(st);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setNormalize(boolean)
     */
    public static void setNormalize(Object instance, boolean adjust) {
        state(instance).normalize = adjust;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setOutputAreaXYXY(int, int, int, int)
     */
    public static void setOutputAreaXYXY(Object instance, int lox, int loy, int hix, int hiy) {
        final State st = state(instance);
        st.outputSet = true;
        st.olox = lox;
        st.oloy = loy;
        st.ohix = hix;
        st.ohiy = hiy;
        st.curYInit = false;
        st.rowSpans = null;
        st.rowSpanIdx = 0;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setRule(int)
     */
    public static void setRule(Object instance, int rule) {
        state(instance).rule = rule;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#addSegment(int, float[])
     */
    public static void addSegment(Object instance, int type, float[] coords) {
        final State st = state(instance);
        switch (type) {
            case SEG_MOVETO:
                doMoveTo(st, coords[0], coords[1]);
                break;
            case SEG_LINETO:
                doLineTo(st, coords[0], coords[1]);
                break;
            case SEG_QUADTO:
                doQuadTo(st, coords[0], coords[1], coords[2], coords[3]);
                break;
            case SEG_CUBICTO:
                doCurveTo(st, coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
                break;
            case SEG_CLOSE:
                doClosePath(st);
                break;
            default:
                break;
        }
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getPathBox(int[])
     */
    public static void getPathBox(Object instance, int[] pathbox) {
        final State st = state(instance);
        if (st.segCount == 0) {
            if (st.outputSet) {
                pathbox[0] = st.olox;
                pathbox[1] = st.oloy;
                pathbox[2] = st.ohix;
                pathbox[3] = st.ohiy;
            } else {
                pathbox[0] = 0;
                pathbox[1] = 0;
                pathbox[2] = 0;
                pathbox[3] = 0;
            }
            return;
        }
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < st.segCount; i++) {
            final int o = i * 4;
            float v;
            v = st.seg[o];
            if (v < minX) minX = v;
            if (v > maxX) maxX = v;
            v = st.seg[o + 1];
            if (v < minY) minY = v;
            if (v > maxY) maxY = v;
            v = st.seg[o + 2];
            if (v < minX) minX = v;
            if (v > maxX) maxX = v;
            v = st.seg[o + 3];
            if (v < minY) minY = v;
            if (v > maxY) maxY = v;
        }
        int lox = (int) Math.floor(minX);
        int loy = (int) Math.floor(minY);
        int hix = (int) Math.ceil(maxX);
        int hiy = (int) Math.ceil(maxY);
        if (st.outputSet) {
            lox = Math.max(lox, st.olox);
            loy = Math.max(loy, st.oloy);
            hix = Math.min(hix, st.ohix);
            hiy = Math.min(hiy, st.ohiy);
            if (hix < lox) hix = lox;
            if (hiy < loy) hiy = loy;
        }
        pathbox[0] = lox;
        pathbox[1] = loy;
        pathbox[2] = hix;
        pathbox[3] = hiy;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#intersectClipBox(int, int, int, int)
     */
    public static void intersectClipBox(Object instance, int lox, int loy, int hix, int hiy) {
        final State st = state(instance);
        if (st.outputSet) {
            st.olox = Math.max(st.olox, lox);
            st.oloy = Math.max(st.oloy, loy);
            st.ohix = Math.min(st.ohix, hix);
            st.ohiy = Math.min(st.ohiy, hiy);
        } else {
            st.outputSet = true;
            st.olox = lox;
            st.oloy = loy;
            st.ohix = hix;
            st.ohiy = hiy;
        }
        st.curYInit = false;
        st.rowSpans = null;
        st.rowSpanIdx = 0;
    }

    private static List<int[]> computeRowSpans(State st, int y) {
        final List<int[]> spans = new ArrayList<int[]>();
        final double Y = y + 0.5;
        double[] xs = new double[16];
        int[] ds = new int[16];
        int nc = 0;
        for (int i = 0; i < st.segCount; i++) {
            final int o = i * 4;
            final double y1 = st.seg[o + 1];
            final double y2 = st.seg[o + 3];
            final double ymin = (y1 < y2) ? y1 : y2;
            final double ymax = (y1 < y2) ? y2 : y1;
            if ((Y >= ymin) && (Y < ymax)) {
                if (nc == xs.length) {
                    double[] nx = new double[xs.length * 2];
                    int[] nd = new int[ds.length * 2];
                    System.arraycopy(xs, 0, nx, 0, nc);
                    System.arraycopy(ds, 0, nd, 0, nc);
                    xs = nx;
                    ds = nd;
                }
                xs[nc] = st.seg[o] + (Y - y1) * (st.seg[o + 2] - st.seg[o]) / (y2 - y1);
                ds[nc] = (y2 > y1) ? 1 : -1;
                nc++;
            }
        }
        if (nc == 0) {
            return spans;
        }
        // insertion sort by x (nc is small)
        for (int a = 1; a < nc; a++) {
            final double vx = xs[a];
            final int vd = ds[a];
            int b = a - 1;
            while ((b >= 0) && (xs[b] > vx)) {
                xs[b + 1] = xs[b];
                ds[b + 1] = ds[b];
                b--;
            }
            xs[b + 1] = vx;
            ds[b + 1] = vd;
        }
        final boolean evenOdd = (st.rule == WIND_EVEN_ODD);
        int winding = 0;
        double prevX = xs[0];
        int idx = 0;
        while (idx < nc) {
            final double cx = xs[idx];
            int delta = 0;
            while ((idx < nc) && (xs[idx] == cx)) {
                delta += ds[idx];
                idx++;
            }
            final boolean active = evenOdd ? ((winding & 1) != 0) : (winding != 0);
            if (active && (cx > prevX)) {
                int pxLo = (int) Math.ceil(prevX - 0.5);
                int pxHi = (int) Math.ceil(cx - 0.5);
                if (st.outputSet) {
                    pxLo = Math.max(pxLo, st.olox);
                    pxHi = Math.min(pxHi, st.ohix);
                }
                if (pxHi > pxLo) {
                    spans.add(new int[] {pxLo, pxHi});
                }
            }
            winding += delta;
            prevX = cx;
        }
        return spans;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#nextSpan(int[])
     */
    public static boolean nextSpan(Object instance, int[] spanbox) {
        final State st = state(instance);
        final int yStart = st.outputSet ? st.oloy : Integer.MIN_VALUE / 2;
        final int yEnd = st.outputSet ? st.ohiy : Integer.MAX_VALUE / 2;
        int y = st.curYInit ? st.curYRow : yStart;
        // Find path bounds on first use when no output area set.
        if (!st.curYInit && !st.outputSet) {
            float minY = Float.POSITIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < st.segCount; i++) {
                minY = Math.min(minY, Math.min(st.seg[i * 4 + 1], st.seg[i * 4 + 3]));
                maxY = Math.max(maxY, Math.max(st.seg[i * 4 + 1], st.seg[i * 4 + 3]));
            }
            y = (st.segCount > 0) ? (int) Math.floor(minY) : 0;
        }
        while (true) {
            if ((st.rowSpans == null) || (st.rowSpanIdx >= st.rowSpans.size())) {
                if (y >= yEnd) {
                    return false;
                }
                st.rowSpans = computeRowSpans(st, y);
                st.rowSpanIdx = 0;
                st.curYRow = y;
                st.curYInit = true;
                if (st.rowSpans.isEmpty()) {
                    y++;
                    continue;
                }
            }
            final int[] span = st.rowSpans.get(st.rowSpanIdx++);
            spanbox[0] = span[0];
            spanbox[1] = st.curYRow;
            spanbox[2] = span[1];
            spanbox[3] = st.curYRow + 1;
            if (st.rowSpanIdx >= st.rowSpans.size()) {
                st.curYRow++;
            }
            return true;
        }
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#skipDownTo(int)
     */
    public static void skipDownTo(Object instance, int y) {
        final State st = state(instance);
        if (!st.curYInit || (y > st.curYRow)) {
            st.curYRow = y;
            st.curYInit = true;
            st.rowSpans = null;
            st.rowSpanIdx = 0;
        }
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getNativeIterator()
     */
    public static long getNativeIterator(Object instance) {
        return 0;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#dispose()
     */
    public static void dispose(Object instance) {
        synchronized (REGISTRY) {
            REGISTRY.remove(instance);
        }
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#moveTo(float, float)
     */
    public static void moveTo(Object instance, float x, float y) {
        doMoveTo(state(instance), x, y);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#lineTo(float, float)
     */
    public static void lineTo(Object instance, float x, float y) {
        doLineTo(state(instance), x, y);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#quadTo(float, float, float, float)
     */
    public static void quadTo(Object instance, float x1, float y1, float x2, float y2) {
        doQuadTo(state(instance), x1, y1, x2, y2);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#curveTo(float, float, float, float, float, float)
     */
    public static void curveTo(Object instance, float x1, float y1, float x2, float y2, float x3, float y3) {
        doCurveTo(state(instance), x1, y1, x2, y2, x3, y3);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#closePath()
     */
    public static void closePath(Object instance) {
        doClosePath(state(instance));
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#pathDone()
     */
    public static void pathDone(Object instance) {
        state(instance).hasCur = false;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getNativeConsumer()
     */
    public static long getNativeConsumer(Object instance) {
        return 0;
    }
}
