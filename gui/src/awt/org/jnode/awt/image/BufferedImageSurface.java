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
 
package org.jnode.awt.image;

import java.awt.AWTError;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import org.jnode.awt.util.AwtUtils;
import org.jnode.awt.util.BitmapGraphics;
import org.jnode.driver.video.Surface;
import org.jnode.driver.video.util.AbstractSurface;

/**
 * @author Levente S\u00e1ntha
 */
public class BufferedImageSurface extends AbstractSurface {

    private final BufferedImage sImage;
    private final BitmapGraphics bitmapGraphics;
    private final ColorModel model;

    public BufferedImageSurface(BufferedImage image) {
        super(image.getWidth(), image.getHeight());
        this.model = image.getColorModel();
        this.sImage = image;
        final Raster raster = image.getRaster();
        final DataBuffer dataBuffer = raster.getDataBuffer();
        final SampleModel sampleModel = raster.getSampleModel();
        if (sampleModel instanceof SinglePixelPackedSampleModel) {
            final SinglePixelPackedSampleModel sppSM = (SinglePixelPackedSampleModel) sampleModel;
            final int dataType = dataBuffer.getDataType();
            final int dataTypeSize = DataBuffer.getDataTypeSize(dataType);
            this.bitmapGraphics = BitmapGraphics.createInstance(dataBuffer, width, height,
                sppSM.getScanlineStride() * dataTypeSize / 8, model.getTransparency());
        } else if ((dataBuffer instanceof DataBufferByte)
                && (model instanceof IndexColorModel)
                && (sampleModel instanceof ComponentSampleModel)
                && (sampleModel.getNumBands() == 1)
                && (sampleModel.getSampleSize(0) == 8)) {
            // 8bpp indexed image (the VGA-compatible offscreen buffer):
            // back it with BitmapGraphics8bpp so fillRect/drawLine use
            // bulk byte writes instead of the per-pixel setRGB fallback.
            this.bitmapGraphics = BitmapGraphics.createInstance(dataBuffer, width, height,
                ((ComponentSampleModel) sampleModel).getScanlineStride(), model.getTransparency());
        } else {
            this.bitmapGraphics = null;
        }
    }

    /**
     * @param color
     * @return The color value
     */
    protected int convertColor(Color color) {
        // Index conversion is only for the bulk 8bpp backing store;
        // the bitmapGraphics==null fallback paints via
        // BufferedImage.setRGB/getRGB, which expects ARGB.
        if ((bitmapGraphics != null) && (model instanceof IndexColorModel)) {
            return AwtUtils.getClosestColorIndex((IndexColorModel) model, color.getRGB());
        }
        return color.getRGB();
    }

    /**
     * Draw a pixel
     *
     * @param x
     * @param y
     * @param color
     * @param mode
     */
    /**
     * Convert an ARGB colour to a palette index for the 8bpp indexed
     * backing store. Values with a clear alpha byte are palette
     * indices already and pass through unchanged.
     */
    private int toIndex(int color) {
        if ((bitmapGraphics != null) && (model instanceof IndexColorModel)
                && ((color & 0xFF000000) != 0)) {
            return AwtUtils.getClosestColorIndex((IndexColorModel) model, color);
        }
        return color;
    }

    public void drawPixel(int x, int y, int color, int mode) {
        color = toIndex(color);
        if (bitmapGraphics != null) {
            bitmapGraphics.drawPixels(x, y, 1, color, mode);
        } else {
            if (mode == Surface.PAINT_MODE) {
                sImage.setRGB(x, y, color);
            } else {
                sImage.setRGB(x, y, sImage.getRGB(x, y) ^ color);
            }
        }
    }

    /**
     * @see org.jnode.driver.video.Surface#copyArea(int, int, int, int, int, int)
     */
    public void copyArea(int x, int y, int width, int height, int dx, int dy) {
        bitmapGraphics.copyArea(x, y, width, height, dx, dy);
    }

    /**
     * Draw an image to this surface
     *
     * @param src
     * @param srcX
     * @param srcY
     * @param x       The upper left x coordinate
     * @param y       The upper left y coordinate
     * @param w
     * @param h
     * @param bgColor
     */
    public void drawCompatibleRaster(Raster src, int srcX, int srcY, int x, int y, int w, int h, Color bgColor) {
        if (bitmapGraphics != null) {
            if (bgColor != null) {
                bitmapGraphics.drawImage(src, srcX, srcY, x, y, w, h, convertColor(bgColor));
            } else {
                bitmapGraphics.drawImage(src, srcX, srcY, x, y, w, h);
            }
        } else {
            final Object pData;
            final WritableRaster r = sImage.getRaster();
            pData = src.getDataElements(srcX, srcY, w, h, null);
            r.setDataElements(x, y, w, h, pData);
        }
    }

    /**
     * Draw a line
     *
     * @param x1
     * @param y1
     * @param x2
     * @param y2
     * @param color
     * @param mode
     */
    public void drawLine(int x1, int y1, int x2, int y2, int color, int mode) {
        color = toIndex(color);
        if ((y1 == y2) && (bitmapGraphics != null)) {
            bitmapGraphics.drawLine(Math.min(x1, x2), y1, Math.abs(x2 - x1) + 1, color, mode);
        } else if ((x1 == x2) && (bitmapGraphics != null)) {
            // Vertical lines via the bulk fillRect path instead of
            // the superclass Bresenham per-pixel loop.
            fillRect(x1, Math.min(y1, y2), 1, Math.abs(y2 - y1) + 1, color, mode);
        } else {
            super.drawLine(x1, y1, x2, y2, color, mode);
        }
    }

    /**
     * Fill a rectangle with the given color.
     *
     * @param x
     * @param y
     * @param w
     * @param h
     * @param color
     * @param mode
     */
    @Override
    public void fillRect(int x, int y, int w, int h, int color, int mode) {
        color = toIndex(color);
        if (bitmapGraphics != null) {
            // Bulk fill (row-wise mem.setInt in the 32bpp impl);
            // the superclass path draws line-by-line -> per-pixel
            // drawPixel, which made even empty component paints
            // (background fill) cost milliseconds per repaint.
            bitmapGraphics.fillRect(x, y, w, h, color, mode);
        } else {
            super.fillRect(x, y, w, h, color, mode);
        }
    }

    /**
     * @return the live writable raster of the backing image
     */
    public WritableRaster getWritableRaster() {
        return (WritableRaster) sImage.getRaster();
    }

    /**
     * @return the color model
     * @see org.jnode.driver.video.Surface#getColorModel()
     */
    public ColorModel getColorModel() {
        return model;
    }

    /**
     * @see org.jnode.driver.video.Surface#drawAlphaRaster(java.awt.image.Raster, java.awt.geom.AffineTransform,
     *      int, int, int, int, int, int, java.awt.Color)
     */
    public void drawAlphaRaster(Raster raster, AffineTransform tx, int srcX, int srcY,
                                int dstX, int dstY, int width, int height, Color color) {
        if (model instanceof IndexColorModel) {
            drawAlphaRasterIndexed(raster, tx, srcX, srcY, dstX, dstY, width, height, color);
        } else if (bitmapGraphics != null) {
            bitmapGraphics.drawAlphaRaster(raster, tx, srcX, srcY, dstX, dstY, width, height, convertColor(color));
        } else {
            throw new AWTError("Not implemented");
        }
    }

    /**
     * Source-over blend an alpha raster onto an indexed image.
     * BitmapGraphics8bpp's alpha path XORs coverage with the color
     * bytes and writes the result as indices over the whole glyph
     * cell ("still buggy" per its own comment), which made all
     * text vanish on indexed surfaces (the VGA compatible image).
     * Blending here goes through palette RGB both ways.
     */
    private void drawAlphaRasterIndexed(Raster raster, AffineTransform tx, int srcX, int srcY,
                                        int dstX, int dstY, int width, int height, Color color) {
        int dx = dstX;
        int dy = dstY;
        if (tx != null) {
            final Point2D dst = tx.transform(new Point2D.Float(dstX, dstY), null);
            dx = (int) dst.getX();
            dy = (int) dst.getY();
        }
        if (dx < 0) {
            srcX -= dx;
            width += dx;
            dx = 0;
        }
        if (dy < 0) {
            srcY -= dy;
            height += dy;
            dy = 0;
        }
        width = Math.min(width, this.width - dx);
        height = Math.min(height, this.height - dy);
        if (width <= 0 || height <= 0) {
            return;
        }
        final IndexColorModel icm = (IndexColorModel) model;
        final WritableRaster wr = sImage.getRaster();
        final int fg = color.getRGB();
        final int fr = (fg >> 16) & 0xFF;
        final int fgG = (fg >> 8) & 0xFF;
        final int fb = fg & 0xFF;
        final int fgIndex = AwtUtils.getClosestColorIndex(icm, fg);
        final byte[] alpha = new byte[width];
        final byte[] indices = new byte[width];
        for (int row = 0; row < height; row++) {
            raster.getDataElements(srcX, srcY + row, width, 1, alpha);
            wr.getDataElements(dx, dy + row, width, 1, indices);
            boolean changed = false;
            for (int col = 0; col < width; col++) {
                final int a = alpha[col] & 0xFF;
                if (a == 0) {
                    continue;
                }
                if (a == 255) {
                    indices[col] = (byte) fgIndex;
                } else {
                    final int drgb = icm.getRGB(indices[col] & 0xFF);
                    final int ia = 255 - a;
                    final int r = (fr * a + ((drgb >> 16) & 0xFF) * ia) / 255;
                    final int g = (fgG * a + ((drgb >> 8) & 0xFF) * ia) / 255;
                    final int b = (fb * a + (drgb & 0xFF) * ia) / 255;
                    indices[col] = (byte) AwtUtils.getClosestColorIndex(
                        icm, (0xFF << 24) | (r << 16) | (g << 8) | b);
                }
                changed = true;
            }
            if (changed) {
                wr.setDataElements(dx, dy + row, width, 1, indices);
            }
        }
    }

    @Override
    public int getRGBPixel(final int x, final int y) {
        if (model instanceof IndexColorModel) {
            if ((x >= 0) && (x < width) && (y >= 0) && (y < height)) {
                return ((IndexColorModel) model).getRGB(sImage.getRaster().getSample(x, y, 0));
            }
            return 0;
        }
        if (0 <= x && x < bitmapGraphics.getWidth() && 0 <= y && y < bitmapGraphics.getHeight()) {
            return bitmapGraphics.doGetPixel(x, y);
        } else {
            //todo investigate this case
            return 0;
        }
    }

    @Override
    public int[] getRGBPixels(Rectangle region) {
        if (model instanceof IndexColorModel) {
            final IndexColorModel icm = (IndexColorModel) model;
            final int[] result = new int[region.width * region.height];
            final byte[] indices = new byte[region.width];
            final WritableRaster wr = sImage.getRaster();
            for (int row = 0; row < region.height; row++) {
                wr.getDataElements(region.x, region.y + row, region.width, 1, indices);
                for (int col = 0; col < region.width; col++) {
                    result[row * region.width + col] = icm.getRGB(indices[col] & 0xFF);
                }
            }
            return result;
        }
        return bitmapGraphics.doGetPixels(region);
    }
}
