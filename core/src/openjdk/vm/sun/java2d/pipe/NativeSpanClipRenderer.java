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

package sun.java2d.pipe;

import java.util.ArrayList;
import java.util.List;

/**
 * Java implementation of the SpanClipRenderer native tile
 * masking methods, required for shape-clipped AA rendering
 * under the classlib SunGraphics2D pipeline on JNode.
 * Semantics (matching the C implementation):
 * fillTile generates a coverage tile from the clip region
 * (0xff inside, 0 outside); eraseTile masks an existing
 * coverage tile by the clip region (0 outside, unchanged
 * inside). Both update band[] to the intersection bounds.
 *
 * @see sun.java2d.pipe.SpanClipRenderer
 * @author Levente S\u00e1ntha
 */
class NativeSpanClipRenderer {
    /**
     * @see sun.java2d.pipe.SpanClipRenderer#initIDs(java.lang.Class, java.lang.Class)
     */
    private static void initIDs(Class<?> arg1, Class<?> arg2) {
        //todo implement it
    }

    /**
     * @see sun.java2d.pipe.SpanClipRenderer#fillTile(sun.java2d.pipe.RegionIterator, byte[], int, int, int[])
     */
    private static void fillTile(SpanClipRenderer instance, RegionIterator ri,
            byte[] alpha, int offset, int tsize, int[] band) {
        final int x0 = band[0];
        final int y0 = band[1];
        final int x1 = band[2];
        final int y1 = band[3];
        final int w = x1 - x0;
        if ((w <= 0) || (y1 <= y0)) {
            return;
        }
        for (int y = y0; y < y1; y++) {
            final int off = offset + (y - y0) * tsize;
            java.util.Arrays.fill(alpha, off, off + w, (byte) 0);
        }
        int resLoX = x1;
        int resLoY = y1;
        int resHiX = x0;
        int resHiY = y0;
        final int[] range = new int[4];
        while (ri.nextYRange(range)) {
            final int ry0 = range[1];
            final int ry1 = range[3];
            final int iy0 = Math.max(ry0, y0);
            final int iy1 = Math.min(ry1, y1);
            while (ri.nextXBand(range)) {
                if (iy1 <= iy0) {
                    continue;
                }
                final int ix0 = Math.max(range[0], x0);
                final int ix1 = Math.min(range[2], x1);
                if (ix1 <= ix0) {
                    continue;
                }
                for (int y = iy0; y < iy1; y++) {
                    final int off = offset + (y - y0) * tsize + (ix0 - x0);
                    java.util.Arrays.fill(alpha, off, off + (ix1 - ix0), (byte) 0xff);
                }
                if (ix0 < resLoX) resLoX = ix0;
                if (iy0 < resLoY) resLoY = iy0;
                if (ix1 > resHiX) resHiX = ix1;
                if (iy1 > resHiY) resHiY = iy1;
            }
        }
        if (resHiX > resLoX) {
            band[0] = resLoX;
            band[1] = resLoY;
            band[2] = resHiX;
            band[3] = resHiY;
        } else {
            band[2] = band[0];
            band[3] = band[1];
        }
    }

    /**
     * @see sun.java2d.pipe.SpanClipRenderer#eraseTile(sun.java2d.pipe.RegionIterator, byte[], int, int, int[])
     */
    private static void eraseTile(SpanClipRenderer instance, RegionIterator ri,
            byte[] alpha, int offset, int tsize, int[] band) {
        final int x0 = band[0];
        final int y0 = band[1];
        final int x1 = band[2];
        final int y1 = band[3];
        final int w = x1 - x0;
        if ((w <= 0) || (y1 <= y0)) {
            return;
        }
        // Collect region bands first (iterator is sequential).
        final List<int[]> bands = new ArrayList<int[]>();
        int resLoX = x1;
        int resLoY = y1;
        int resHiX = x0;
        int resHiY = y0;
        final int[] range = new int[4];
        while (ri.nextYRange(range)) {
            final int ry0 = range[1];
            final int ry1 = range[3];
            final int iy0 = Math.max(ry0, y0);
            final int iy1 = Math.min(ry1, y1);
            while (ri.nextXBand(range)) {
                if (iy1 <= iy0) {
                    continue;
                }
                final int ix0 = Math.max(range[0], x0);
                final int ix1 = Math.min(range[2], x1);
                if (ix1 <= ix0) {
                    continue;
                }
                bands.add(new int[] {ix0, iy0, ix1, iy1});
                if (ix0 < resLoX) resLoX = ix0;
                if (iy0 < resLoY) resLoY = iy0;
                if (ix1 > resHiX) resHiX = ix1;
                if (iy1 > resHiY) resHiY = iy1;
            }
        }
        // Zero everything outside the bands, row by row.
        for (int y = y0; y < y1; y++) {
            final int rowOff = offset + (y - y0) * tsize;
            int cursor = x0;
            for (int i = 0; i < bands.size(); i++) {
                final int[] b = bands.get(i);
                if ((y < b[1]) || (y >= b[3])) {
                    continue;
                }
                if (b[0] > cursor) {
                    java.util.Arrays.fill(alpha, rowOff + (cursor - x0),
                        rowOff + (Math.min(b[0], x1) - x0), (byte) 0);
                }
                cursor = Math.max(cursor, b[2]);
            }
            if (cursor < x1) {
                java.util.Arrays.fill(alpha, rowOff + (cursor - x0), rowOff + w, (byte) 0);
            }
        }
        if (resHiX > resLoX) {
            band[0] = resLoX;
            band[1] = resLoY;
            band[2] = resHiX;
            band[3] = resHiY;
        } else {
            band[2] = band[0];
            band[3] = band[1];
        }
    }
}
