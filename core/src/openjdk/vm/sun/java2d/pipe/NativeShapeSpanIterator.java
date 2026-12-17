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

/**
 * Java implementation of the ShapeSpanIterator native methods,
 * required for the classlib SunGraphics2D pipeline (shape
 * clips and non-AA span fills) on JNode. All logic lives in
 * org.jnode.vm.ShapeSpanIteratorImpl: methods invoked through
 * native stub dispatch fault (NPE at address 0) when calling
 * other methods of this stub class, while a single call into
 * an ordinary VM-package class works (observed in-guest).
 *
 * @see sun.java2d.pipe.ShapeSpanIterator
 * @author Levente S\u00e1ntha
 */
class NativeShapeSpanIterator {

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#initIDs()
     */
    private static void initIDs() {
        //todo implement it
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#appendPoly(int[], int[], int, int, int)
     */
    private static void appendPoly(ShapeSpanIterator instance, int[] xPoints, int[] yPoints,
            int nPoints, int xoff, int yoff) {
        org.jnode.vm.ShapeSpanIteratorImpl.appendPoly(instance, xPoints, yPoints,
            nPoints, xoff, yoff);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setNormalize(boolean)
     */
    private static void setNormalize(ShapeSpanIterator instance, boolean adjust) {
        org.jnode.vm.ShapeSpanIteratorImpl.setNormalize(instance, adjust);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setOutputAreaXYXY(int, int, int, int)
     */
    private static void setOutputAreaXYXY(ShapeSpanIterator instance, int lox, int loy, int hix, int hiy) {
        org.jnode.vm.ShapeSpanIteratorImpl.setOutputAreaXYXY(instance, lox, loy, hix, hiy);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#setRule(int)
     */
    private static void setRule(ShapeSpanIterator instance, int rule) {
        org.jnode.vm.ShapeSpanIteratorImpl.setRule(instance, rule);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#addSegment(int, float[])
     */
    private static void addSegment(ShapeSpanIterator instance, int type, float[] coords) {
        org.jnode.vm.ShapeSpanIteratorImpl.addSegment(instance, type, coords);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getPathBox(int[])
     */
    private static void getPathBox(ShapeSpanIterator instance, int[] pathbox) {
        org.jnode.vm.ShapeSpanIteratorImpl.getPathBox(instance, pathbox);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#intersectClipBox(int, int, int, int)
     */
    private static void intersectClipBox(ShapeSpanIterator instance, int lox, int loy, int hix, int hiy) {
        org.jnode.vm.ShapeSpanIteratorImpl.intersectClipBox(instance, lox, loy, hix, hiy);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#nextSpan(int[])
     */
    private static boolean nextSpan(ShapeSpanIterator instance, int[] spanbox) {
        return org.jnode.vm.ShapeSpanIteratorImpl.nextSpan(instance, spanbox);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#skipDownTo(int)
     */
    private static void skipDownTo(ShapeSpanIterator instance, int y) {
        org.jnode.vm.ShapeSpanIteratorImpl.skipDownTo(instance, y);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getNativeIterator()
     */
    private static long getNativeIterator(ShapeSpanIterator instance) {
        return 0;
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#dispose()
     */
    private static void dispose(ShapeSpanIterator instance) {
        org.jnode.vm.ShapeSpanIteratorImpl.dispose(instance);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#moveTo(float, float)
     */
    private static void moveTo(ShapeSpanIterator instance, float x, float y) {
        org.jnode.vm.ShapeSpanIteratorImpl.moveTo(instance, x, y);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#lineTo(float, float)
     */
    private static void lineTo(ShapeSpanIterator instance, float x, float y) {
        org.jnode.vm.ShapeSpanIteratorImpl.lineTo(instance, x, y);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#quadTo(float, float, float, float)
     */
    private static void quadTo(ShapeSpanIterator instance, float x1, float y1, float x2, float y2) {
        org.jnode.vm.ShapeSpanIteratorImpl.quadTo(instance, x1, y1, x2, y2);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#curveTo(float, float, float, float, float, float)
     */
    private static void curveTo(ShapeSpanIterator instance, float x1, float y1, float x2, float y2, float x3, float y3) {
        org.jnode.vm.ShapeSpanIteratorImpl.curveTo(instance, x1, y1, x2, y2, x3, y3);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#closePath()
     */
    private static void closePath(ShapeSpanIterator instance) {
        org.jnode.vm.ShapeSpanIteratorImpl.closePath(instance);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#pathDone()
     */
    private static void pathDone(ShapeSpanIterator instance) {
        org.jnode.vm.ShapeSpanIteratorImpl.pathDone(instance);
    }

    /**
     * @see sun.java2d.pipe.ShapeSpanIterator#getNativeConsumer()
     */
    private static long getNativeConsumer(ShapeSpanIterator instance) {
        return 0;
    }
}
