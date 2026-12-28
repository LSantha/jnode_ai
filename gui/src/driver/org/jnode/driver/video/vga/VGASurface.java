/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but 
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public 
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc., 
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */
 
package org.jnode.driver.video.vga;

import java.awt.Color;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;

import org.jnode.awt.util.AwtUtils;
import org.jnode.awt.util.BitmapGraphics;
import org.jnode.driver.DriverException;
import org.jnode.driver.video.FrameBufferConfiguration;
import org.jnode.driver.video.HardwareCursor;
import org.jnode.driver.video.HardwareCursorAPI;
import org.jnode.driver.video.cursor.SoftwareCursor;
import org.jnode.driver.video.util.AbstractSurface;
import org.jnode.driver.video.vgahw.VgaConstants;
import org.jnode.system.resource.ResourceNotFreeException;

/**
 * @author epr
 */
public class VGASurface extends AbstractSurface implements VgaConstants, HardwareCursorAPI {

    private final VGADriver driver;
    private final StandardVGA vga;
    private final StandardVGAIO vgaIO;
    private final IndexColorModel model;
    private final VGABitmapGraphics vgaGraphics;
    private final SoftwareCursor bitmapGraphics;

    public VGASurface(VGADriver driver) throws ResourceNotFreeException, DriverException {
        super(640, 480);
        this.vga = new StandardVGA(driver.getDevice(), VGADriver.COLOR_MODEL);
        this.vgaIO = new StandardVGAIO(driver.getDevice(), vga.getVgaMem());
        this.driver = driver;
        this.model = VGADriver.COLOR_MODEL;
        this.vgaGraphics = new VGABitmapGraphics(vga, vgaIO, width, height, 0, width / 8);
        this.bitmapGraphics = new SoftwareCursor(vgaGraphics);
    }

    /**
     * Open the given configuration
     * 
     * @param config
     */
    public synchronized void open(FrameBufferConfiguration config) {
        vga.startService(vgaIO);
    }

    /**
     * Close the VGA surface
     */
    public synchronized void close() {
        vgaIO.setGRAF(3, LOGOP_NONE);
        vga.stopService(vgaIO);
        vga.release();
        vgaIO.release();
        driver.close(this);
    }

    /**
     * Draw the given shape
     * 
     * @param shape
     * @param color
     * @param mode
     */
    public synchronized void draw(Shape shape, Shape clip, AffineTransform tx, Color color, int mode) {
        // Pass the converted index through. VGABitmapGraphics
        // normalizes the GC state per primitive, so no register
        // presets are needed (or wanted: they leaked into blits).
        // Suspend the cursor for the whole shape: the loop paints
        // pixel by pixel and would strobe it otherwise.
        bitmapGraphics.suspendCursorDraw();
        try {
            draw(shape, clip, tx, convertColor(color), mode);
        } finally {
            bitmapGraphics.resumeCursorDraw();
        }
    }

    @Override
    public synchronized void fill(Shape shape, Shape clip, AffineTransform trans, Color color, int mode) {
        bitmapGraphics.suspendCursorDraw();
        try {
            super.fill(shape, clip, trans, color, mode);
        } finally {
            bitmapGraphics.resumeCursorDraw();
        }
    }

    @Override
    public synchronized void fillRect(int x, int y, int w, int h, int color, int mode) {
        // Bulk plane-outer fill (the AbstractSurface default loops
        // rows through drawLine, re-normalizing GC state per row).
        bitmapGraphics.suspendCursorDraw();
        try {
            bitmapGraphics.fillRect(x, y, w, h, color, mode);
        } finally {
            bitmapGraphics.resumeCursorDraw();
        }
    }

    /**
     * @see org.jnode.driver.video.Surface#copyArea(int, int, int, int, int,
     *      int)
     */
    public synchronized void copyArea(int x, int y, int width, int height, int dx, int dy) {
        // Planar copy in the bitmap graphics (per-plane snapshot);
        // the inherited raw mem.copy leaves stale planes behind.
        bitmapGraphics.suspendCursorDraw();
        try {
            vgaGraphics.copyAreaPlanar(x, y, width, height, x + dx, y + dy);
        } finally {
            bitmapGraphics.resumeCursorDraw();
        }
    }

    /**
     * Draw an image to this surface
     * 
     * @param src
     * @param srcX
     * @param srcY
     * @param x The upper left x coordinate
     * @param y The upper left y coordinate
     * @param w
     * @param h
     * @param bgColor
     */
    public void drawCompatibleRaster(Raster src, int srcX, int srcY, int x, int y, int w, int h,
            Color bgColor) {
        if (bgColor != null) {
            bitmapGraphics.drawImage(src, srcX, srcY, x, y, w, h, convertColor(bgColor));
        } else {
            bitmapGraphics.drawImage(src, srcX, srcY, x, y, w, h);
        }
    }

    /**
     * Unused in this class
     * 
     * @see org.jnode.driver.video.util.AbstractSurface#convertColor(java.awt.Color)
     */
    protected final int convertColor(Color color) {
        return AwtUtils.getClosestColorIndex(model, color.getRGB());
    }

    /**
     * @see org.jnode.driver.video.util.AbstractSurface#drawPixel(int, int, int,
     *      int)
     */
    public void drawPixel(int x, int y, int color, int mode) {
        bitmapGraphics.drawPixels(x, y, 1, color, mode);
    }

    /**
     * @see org.jnode.driver.video.util.AbstractSurface#drawLine(int, int, int,
     *      int, int, int)
     */
    public void drawLine(int x1, int y1, int x2, int y2, int color, int mode) {
        if (y1 == y2) {
            bitmapGraphics.drawLine(Math.min(x1, x2), y1, Math.abs(x2 - x1) + 1, color, mode);
        } else if (x1 == x2) {
            // Vertical line: one-pixel-wide fill through the plane-outer
            // path instead of the per-pixel Bresenham loop (each pixel
            // there reprogrammed all four VGA planes).
            fillRect(x1, Math.min(y1, y2), 1, Math.abs(y2 - y1) + 1, color, mode);
        } else {
            super.drawLine(x1, y1, x2, y2, color, mode);
        }
    }

    /**
     * @see org.jnode.driver.video.Surface#getColorModel()
     */
    public ColorModel getColorModel() {
        return model;
    }

    /**
     * @see org.jnode.driver.video.Surface#drawAlphaRaster(java.awt.image.Raster,
     *      java.awt.geom.AffineTransform, int, int, int, int, int, int,
     *      java.awt.Color)
     */
    public void drawAlphaRaster(Raster raster, AffineTransform tx, int srcX, int srcY, int dstX,
            int dstY, int width, int height, Color color) {
        bitmapGraphics.drawAlphaRaster(raster, tx, srcX, srcY, dstX, dstY, width, height,
                convertColor(color));
    }

    @Override
    public synchronized void setRGBPixels(int[] pixels, Rectangle region) {
        bitmapGraphics.suspendCursorDraw();
        try {
            bitmapGraphics.doSetPixels(pixels, region);
        } finally {
            bitmapGraphics.resumeCursorDraw();
        }
    }

    @Override
    public int getRGBPixel(int x, int y) {
        return bitmapGraphics.doGetPixel(x, y);
    }

    @Override
    public int[] getRGBPixels(Rectangle region) {
        return bitmapGraphics.doGetPixels(region);
    }

    /**
     * @see org.jnode.driver.video.HardwareCursorAPI#setCursorImage(org.jnode.driver.video.HardwareCursor)
     */
    public void setCursorImage(HardwareCursor cursor) {
        bitmapGraphics.setCursorImage(cursor);
    }

    /**
     * @see org.jnode.driver.video.HardwareCursorAPI#setCursorPosition(int, int)
     */
    public void setCursorPosition(int x, int y) {
        bitmapGraphics.setCursorPosition(x, y);
    }

    /**
     * @see org.jnode.driver.video.HardwareCursorAPI#setCursorVisible(boolean)
     */
    public void setCursorVisible(boolean visible) {
        bitmapGraphics.setCursorVisible(visible);
    }
}
