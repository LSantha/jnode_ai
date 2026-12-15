/*
 * Copyright (C) 2003-2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA 02111-1307  USA
 */

package org.jnode.awt.image;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.ImageCapabilities;
import java.awt.Transparency;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ImageObserver;
import java.awt.image.ImageProducer;
import java.awt.image.Raster;
import java.awt.image.RenderedImage;
import java.awt.image.SampleModel;
import java.awt.image.WritableRaster;
import java.util.Vector;

/**
 * A {@link java.awt.image.VolatileImage} backed by a regular
 * {@link BufferedImage}. JNode has no accelerated video-memory
 * surfaces for volatile images, so this is a heap-backed image that
 * never loses its contents: {@link #validate(GraphicsConfiguration)}
 * always returns {@link #IMAGE_OK} and {@link #contentsLost()} is
 * always false. It exists so that painting code that caches
 * rendered results in volatile images (for example the Nimbus
 * region painters and Swing's double-buffering) works at all on
 * JNode instead of falling back to repainting everything.
 *
 * @see org.jnode.awt.JNodeGraphicsConfiguration#createCompatibleVolatileImage(int, int, int)
 */
public class JNodeVolatileImage extends java.awt.image.VolatileImage implements RenderedImage {

    private final BufferedImage image;

    public JNodeVolatileImage(int width, int height, int transparency) {
        if ((width <= 0) || (height <= 0)) {
            throw new IllegalArgumentException("Width and height must be > 0");
        }
        this.transparency = transparency;
        final int type = (transparency == Transparency.OPAQUE)
            ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        this.image = new BufferedImage(width, height, type);
    }

    /**
     * @return the backing buffered image
     */
    public BufferedImage getBufferedImage() {
        return image;
    }

    @Override
    public BufferedImage getSnapshot() {
        final int type = (transparency == Transparency.OPAQUE)
            ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        final BufferedImage copy = new BufferedImage(getWidth(), getHeight(), type);
        final Graphics2D g = copy.createGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return copy;
    }

    @Override
    public int getWidth() {
        return image.getWidth();
    }

    @Override
    public int getHeight() {
        return image.getHeight();
    }

    @Override
    public int getWidth(ImageObserver observer) {
        return getWidth();
    }

    @Override
    public int getHeight(ImageObserver observer) {
        return getHeight();
    }

    @Override
    public Object getProperty(String name, ImageObserver observer) {
        return image.getProperty(name, observer);
    }

    @Override
    public ImageProducer getSource() {
        // Live producer over the backing image; avoids a snapshot copy
        // when this image is drawn with drawImage() (which grabs pixels
        // through the producer).
        return image.getSource();
    }

    @Override
    public Graphics2D createGraphics() {
        return image.createGraphics();
    }

    @Override
    public int validate(GraphicsConfiguration gc) {
        // Heap-backed: compatible with every configuration and never lost.
        return IMAGE_OK;
    }

    @Override
    public boolean contentsLost() {
        return false;
    }

    @Override
    public ImageCapabilities getCapabilities() {
        return new ImageCapabilities(false);
    }

    // RenderedImage delegation to the backing image, so that drawImage()
    // fast paths for rendered images apply instead of the slow
    // PixelGrabber path used for generic Images.

    @Override
    public Raster getData() {
        return image.getData();
    }

    // Not an override: RenderedImage has no getRaster() in this
    // classlib; SurfaceGraphics2D calls it directly on this type.
    public Raster getRaster() {
        // Live raster (no copy): drawRenderedImageImpl reads it
        // immediately on the EDT after rendering completed.
        return image.getRaster();
    }

    @Override
    public Raster getData(Rectangle rect) {
        return image.getData(rect);
    }

    @Override
    public WritableRaster copyData(WritableRaster raster) {
        return image.copyData(raster);
    }

    @Override
    public ColorModel getColorModel() {
        return image.getColorModel();
    }

    @Override
    public int getMinX() {
        return image.getMinX();
    }

    @Override
    public int getMinY() {
        return image.getMinY();
    }

    @Override
    public int getTileWidth() {
        return image.getTileWidth();
    }

    @Override
    public int getTileHeight() {
        return image.getTileHeight();
    }

    @Override
    public int getNumXTiles() {
        return image.getNumXTiles();
    }

    @Override
    public int getNumYTiles() {
        return image.getNumYTiles();
    }

    @Override
    public Raster getTile(int tileX, int tileY) {
        return image.getTile(tileX, tileY);
    }

    @Override
    public int getTileGridXOffset() {
        return image.getTileGridXOffset();
    }

    @Override
    public int getTileGridYOffset() {
        return image.getTileGridYOffset();
    }

    @Override
    public Vector<RenderedImage> getSources() {
        return image.getSources();
    }

    @Override
    public Object getProperty(String name) {
        return image.getProperty(name);
    }

    @Override
    public String[] getPropertyNames() {
        return image.getPropertyNames();
    }

    @Override
    public SampleModel getSampleModel() {
        return image.getSampleModel();
    }

    @Override
    public int getMinTileX() {
        return image.getMinTileX();
    }

    @Override
    public int getMinTileY() {
        return image.getMinTileY();
    }

    @Override
    public void flush() {
        // Nothing to release beyond the backing image, which is
        // reclaimed with this object.
    }
}
