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

package sun.font;

import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/**
 * Java implementation of the FreetypeFontScaler native
 * methods. All logic lives in FreetypeScalerImpl (ordinary
 * class in this package): stub-dispatched methods fault
 * on same-class calls in this VM, so each stub delegates
 * with a single external call (observed in-guest with
 * ShapeSpanIterator).
 *
 * @see sun.font.FreetypeFontScaler
 */
class NativeFreetypeFontScaler {
    /**
     * @see sun.font.FreetypeFontScaler#initIDs(java.lang.Class)
     */
    private static void initIDs(Class<?> arg1) {
        //todo implement it
    }

    /**
     * @see sun.font.FreetypeFontScaler#initNativeScaler(sun.font.Font2D, int, int, boolean, int)
     */
    private static long initNativeScaler(
            FreetypeFontScaler instance, Font2D arg1, int arg2, int arg3, boolean arg4, int arg5) {
        return FreetypeScalerImpl.initScaler(arg1, arg2);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getFontMetricsNative(sun.font.Font2D, long, long)
     */
    private static StrikeMetrics getFontMetricsNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3) {
        return FreetypeScalerImpl.fontMetrics(arg2);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphAdvanceNative(sun.font.Font2D, long, long, int)
     */
    private static float getGlyphAdvanceNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4) {
        return FreetypeScalerImpl.glyphAdvance(arg2, arg4);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphMetricsNative(sun.font.Font2D, long, long, int, java.awt.geom.Point2D.Float)
     */
    private static void getGlyphMetricsNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4,
            Point2D.Float arg5) {
        FreetypeScalerImpl.glyphMetrics(arg2, arg4, arg5);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphImageNative(sun.font.Font2D, long, long, int)
     */
    private static long getGlyphImageNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4) {
        return FreetypeScalerImpl.glyphImage(arg2, arg4);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphOutlineBoundsNative(sun.font.Font2D, long, long, int)
     */
    private static Rectangle2D.Float getGlyphOutlineBoundsNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4) {
        return FreetypeScalerImpl.glyphOutlineBounds(arg2, arg4);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphOutlineNative(sun.font.Font2D, long, long, int, float, float)
     */
    private static GeneralPath getGlyphOutlineNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4,
            float arg5, float arg6) {
        return FreetypeScalerImpl.glyphOutline(arg2, arg4, arg5, arg6);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphVectorOutlineNative(sun.font.Font2D, long, long, int[], int, float, float)
     */
    private static GeneralPath getGlyphVectorOutlineNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int[] arg4,
            int arg5, float arg6, float arg7) {
        return FreetypeScalerImpl.glyphVectorOutline(arg2, arg4, arg5, arg6, arg7);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphPointNative(sun.font.Font2D, long, long, int, int)
     */
    private static Point2D.Float getGlyphPointNative(
            FreetypeFontScaler instance, Font2D arg1, long arg2, long arg3, int arg4, int arg5) {
        return FreetypeScalerImpl.glyphPoint(arg2, arg4, arg5);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getLayoutTableCacheNative(long)
     */
    private static long getLayoutTableCacheNative(FreetypeFontScaler instance, long arg1) {
        return FreetypeScalerImpl.layoutTableCache(arg1);
    }

    /**
     * @see sun.font.FreetypeFontScaler#disposeNativeScaler(sun.font.Font2D, long)
     */
    private static void disposeNativeScaler(FreetypeFontScaler instance, Font2D arg1, long arg2) {
        FreetypeScalerImpl.disposeScaler(arg2);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getGlyphCodeNative(sun.font.Font2D, long, char)
     */
    private static int getGlyphCodeNative(FreetypeFontScaler instance, Font2D arg1, long arg2, char arg3) {
        return FreetypeScalerImpl.glyphCode(arg2, arg3);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getNumGlyphsNative(long)
     */
    private static int getNumGlyphsNative(FreetypeFontScaler instance, long arg1) {
        return FreetypeScalerImpl.numGlyphs(arg1);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getMissingGlyphCodeNative(long)
     */
    private static int getMissingGlyphCodeNative(FreetypeFontScaler instance, long arg1) {
        return FreetypeScalerImpl.missingGlyphCode(arg1);
    }

    /**
     * @see sun.font.FreetypeFontScaler#getUnitsPerEMNative(long)
     */
    private static long getUnitsPerEMNative(FreetypeFontScaler instance, long arg1) {
        return FreetypeScalerImpl.unitsPerEm(arg1);
    }

    /**
     * @see sun.font.FreetypeFontScaler#createScalerContextNative(long, double[], int, int, float, float)
     */
    private static long createScalerContextNative(FreetypeFontScaler instance, long arg1, double[] arg2, int arg3, int arg4, float arg5, float arg6) {
        return FreetypeScalerImpl.createScalerContext(arg1, arg2, arg3, arg4, arg5, arg6);
    }
}
