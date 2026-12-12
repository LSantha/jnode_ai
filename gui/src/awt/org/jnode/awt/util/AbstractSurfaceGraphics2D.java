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
 
package org.jnode.awt.util;

import gnu.java.awt.java2d.AbstractGraphics2D;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.Toolkit;
import java.awt.Transparency;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DirectColorModel;
import java.awt.image.ImageObserver;
import java.awt.image.IndexColorModel;
import java.awt.image.PixelGrabber;
import java.awt.image.Raster;
import java.awt.image.RenderedImage;
import java.awt.image.WritableRaster;
import org.apache.log4j.Logger;
import org.jnode.awt.JNodeToolkit;
import org.jnode.driver.video.Surface;
import org.jnode.driver.video.util.AbstractSurface;

/**
 * @deprecated
 * @author epr
 */
public abstract class AbstractSurfaceGraphics2D extends AbstractGraphics2D {

    private AbstractSurface surface;
    private static final Logger log = Logger.getLogger(AbstractSurfaceGraphics2D.class);
    private int mode = Surface.PAINT_MODE;

    private int width;
    private int height;

    /**
     * @param src
     */
    public AbstractSurfaceGraphics2D(AbstractSurfaceGraphics2D src) {
        super();
        this.surface = src.surface;
        this.width = src.width;
        this.height = src.height;
    }

    /**
     * @param surface
     * @param width
     * @param height
     */
    public AbstractSurfaceGraphics2D(AbstractSurface surface, int width, int height) {
        super();
        this.surface = surface;
        this.width = width;
        this.height = height;
    }


    public Object clone() {
        AbstractSurfaceGraphics2D copy = (AbstractSurfaceGraphics2D) super.clone();

        copy.surface = surface;
        copy.width = width;
        copy.height = height;

        return copy;
    }

    /**
     * @see java.awt.Graphics#setPaintMode()
     */
    public final void setPaintMode() {
        super.setPaintMode();
        mode = Surface.PAINT_MODE;
    }

    /**
     * @param color
     * @see java.awt.Graphics#setXORMode(java.awt.Color)
     */
    public final void setXORMode(Color color) {
        super.setXORMode(color);
        mode = Surface.XOR_MODE;
    }

    /**
     * @param image
     * @param x
     * @param y
     * @param observer
     * @return boolean
     * @see java.awt.Graphics#drawImage(java.awt.Image, int, int, java.awt.image.ImageObserver)
     */
    protected final boolean rawDrawImage(Image image, int x, int y, ImageObserver observer) {
        try {
            if (transform != null) {
                Point p = new Point(x, y);
                transform.transform(p, p);
                x = p.x;
                y = p.y;
            }
            final Raster raster = getCompatibleRaster(image);
            // Intersect the destination rect with the clip (device
            // coordinates) and blit the matching source sub-rect.
            // Previously this drew min(raster, clip) size from the
            // raster origin at (x, y), so partial repaints (dirty
            // regions offset from the origin) blitted the wrong
            // sub-rectangle and left stale/ghost content behind.
            Rectangle dstRect = new Rectangle(x, y, raster.getWidth(), raster.getHeight());
            Rectangle clip = getClipBounds();
            if (clip != null) {
                dstRect = dstRect.intersection(clip);
            }
            if (!dstRect.isEmpty()) {
                surface.drawCompatibleRaster(raster, dstRect.x - x, dstRect.y - y,
                        dstRect.x, dstRect.y, dstRect.width, dstRect.height, null);
            }
            return true;
        } catch (InterruptedException ex) {
            return false;
        }
    }


    /**
     * @param text
     * @param x
     * @param y
     * @see java.awt.Graphics#drawString(String,int,int)
     */
    public void rawDrawString(String text, int x, int y) {
        try {

            //System.out.println("drawText():" + text);
            final Font font = getFont();
            if (font != null) {
                JNodeToolkit tk = ((JNodeToolkit) Toolkit.getDefaultToolkit());
                if (tk == null) {
                    System.err.println("Toolkit is null");
                    return;
                }
                if (tk.getFontManager() == null) {
                    System.err.println("FontManager is null");
                    return;
                }
                // fontmanager == org.jnode.awt.font.def.DefaultFontManager
                tk.getFontManager().drawText(surface, getClip(), this.transform, text, font, x, y, getColor());
            }
        } catch (Throwable t) {
            log.error("error in drawString", t);
        }
    }


    protected void rawDrawLine(int x0, int y0, int x1, int y1) {
        surface.drawLine(x0, y0, x1, y1, getColor().getRGB(), this.mode);
    }

    protected void rawClearRect(int x, int y, int w, int h) {
        surface.fillRect(x, y, w, h, 0, this.mode);
    }

    protected void rawFillRect(int x, int y, int w, int h) {
        surface.fillRect(x, y, w, h, getColor().getRGB(), this.mode);
    }


    protected void rawCopyArea(int x, int y, int w, int h, int dx, int dy) {
        surface.copyArea(x, y, w, h, dx, dy);
    }

    /**
     * Notifies the backend that the raster has changed in the specified
     * rectangular area. The raster that is provided in this method is always
     * the same as the one returned in {@link #getDestinationRaster}.
     * Backends that reflect changes to this raster directly don't need to do
     * anything here.
     *
     * @param raster the updated raster, identical to the raster returned
     *               by {@link #getDestinationRaster()}
     * @param x      the upper left corner of the updated region, X coordinate
     * @param y      the upper lef corner of the updated region, Y coordinate
     * @param w      the width of the updated region
     * @param h      the height of the updated region
     */
    protected void rawUpdateRaster(Raster raster, int x, int y, int w, int h) {
        // Destination rasters of live-raster subclasses (offscreen
        // images) already reflect the painting; subclasses with a
        // detached temp raster override updateRaster() to blit it.
        // (Previously this blitted every generic-path update to the
        // surface origin with swapped source/destination, corrupting
        // painting done through the generic raster path.)
    }

    protected final AbstractSurface getSurface() {
        return surface;
    }

    private boolean isOpaqueFastPath() {
        final Paint p = getPaint();
        final Color c = (p instanceof Color) ? (Color) p : null;
        if (c == null || c.getAlpha() != 255) {
            return false;
        }
        return AlphaComposite.SrcOver.equals(getComposite());
    }

    private Paint effectivePaint() {
        final Paint p = getPaint();
        return (p != null) ? p : getColor();
    }

    private boolean isCompositeOpaque() {
        final Composite comp = getComposite();
        if (comp == null) {
            return true;
        }
        if (comp instanceof AlphaComposite) {
            return ((AlphaComposite) comp).getAlpha() == 1.0f;
        }
        return false;
    }

    /**
     * Rasterize a shape filled with the current paint into a temp
     * image and blend it over the surface with the current
     * composite. Used for gradient/translucent painting, which the
     * inherited generic raster path (detached temp raster at wrong
     * offsets) cannot render correctly on a surface.
     */
    private void rasterizeAndBlend(Shape userShape) {
        final AffineTransform dev = new AffineTransform(getTransform());
        final Shape deviceShape = dev.createTransformedShape(userShape);
        final Rectangle bounds = deviceShape.getBounds();
        if (bounds.isEmpty()) {
            return;
        }
        final BufferedImage temp = new BufferedImage(bounds.width, bounds.height,
                BufferedImage.TYPE_INT_ARGB);
        final Graphics2D tg = temp.createGraphics();
        try {
            final AffineTransform rel = new AffineTransform();
            rel.translate(-bounds.x, -bounds.y);
            rel.concatenate(dev);
            tg.setTransform(rel);
            tg.setPaint(effectivePaint());
            tg.setComposite(AlphaComposite.Src);
            final Shape clip = getClip();
            if (clip != null) {
                tg.setClip(clip);
            }
            tg.fill(userShape);
        } finally {
            tg.dispose();
        }
        Shape clipShape = deviceShape;
        final Shape userClip = getClip();
        if (userClip != null) {
            final Area a = new Area(deviceShape);
            a.intersect(new Area(dev.createTransformedShape(userClip)));
            clipShape = a;
        }
        blendTemp(temp, bounds.x, bounds.y, clipShape);
    }

    private void blendTemp(BufferedImage temp, int dx, int dy, Shape deviceClipShape) {
        final ColorModel cm = temp.getColorModel();
        final Raster sr = temp.getRaster();
        final boolean premultiplied = cm.isAlphaPremultiplied();
        final boolean srcRule;
        float compAlpha = 1.0f;
        final Composite comp = getComposite();
        if (comp instanceof AlphaComposite) {
            final AlphaComposite ac = (AlphaComposite) comp;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == AlphaComposite.SRC);
        } else {
            srcRule = false;
        }
        Object de = null;
        boolean blendFailed = false;
        outer: for (int j = 0; j < temp.getHeight(); j++) {
            final int py = dy + j;
            for (int i = 0; i < temp.getWidth(); i++) {
                final int px = dx + i;
                if ((deviceClipShape != null) && !deviceClipShape.contains(px, py)) {
                    continue;
                }
                de = sr.getDataElements(i, j, de);
                final float sa = (cm.hasAlpha() ? (cm.getAlpha(de) / 255.0f) : 1.0f) * compAlpha;
                if (!srcRule && (sa <= 0.0f)) {
                    continue;
                }
                final int dst;
                try {
                    dst = surface.getRGBPixel(px, py);
                } catch (RuntimeException ex) {
                    blendFailed = true;
                    break outer;
                }
                final int dr = (dst >> 16) & 0xff;
                final int dg = (dst >> 8) & 0xff;
                final int db = dst & 0xff;
                final int dstA = (dst >> 24) & 0xff;
                final int sR = cm.getRed(de);
                final int sG = cm.getGreen(de);
                final int sB = cm.getBlue(de);
                final int outR, outG, outB, outA;
                if (premultiplied) {
                    outR = srcRule ? clamp255(sR * compAlpha)
                            : clamp255(sR * compAlpha + dr * (1.0f - sa));
                    outG = srcRule ? clamp255(sG * compAlpha)
                            : clamp255(sG * compAlpha + dg * (1.0f - sa));
                    outB = srcRule ? clamp255(sB * compAlpha)
                            : clamp255(sB * compAlpha + db * (1.0f - sa));
                } else {
                    outR = srcRule ? clamp255(sR * sa)
                            : clamp255(sR * sa + dr * (1.0f - sa));
                    outG = srcRule ? clamp255(sG * sa)
                            : clamp255(sG * sa + dg * (1.0f - sa));
                    outB = srcRule ? clamp255(sB * sa)
                            : clamp255(sB * sa + db * (1.0f - sa));
                }
                outA = srcRule ? clamp255(sa * 255.0f)
                        : clamp255(sa * 255.0f + dstA * (1.0f - sa));
                surface.drawPixel(px, py, (outA << 24) | (outR << 16) | (outG << 8) | outB,
                        Surface.PAINT_MODE);
            }
        }
        if (blendFailed) {
            surface.drawCompatibleRaster(temp.getRaster(), 0, 0, dx, dy,
                    temp.getWidth(), temp.getHeight(), null);
        }
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }

    @Override
    public void fillRect(int x, int y, int width, int height) {
        if (isOpaqueFastPath()) {
            super.fillRect(x, y, width, height);
        } else {
            rasterizeAndBlend(new Rectangle(x, y, width, height));
        }
    }

    @Override
    public void fill(Shape s) {
        if (isOpaqueFastPath()) {
            super.fill(s);
        } else {
            rasterizeAndBlend(s);
        }
    }

    @Override
    public void draw(Shape s) {
        final Stroke stroke = getStroke();
        if (isOpaqueFastPath() && (stroke != null) && stroke.equals(new BasicStroke())) {
            super.draw(s);
        } else {
            rasterizeAndBlend(stroke.createStrokedShape(s));
        }
    }

    @Override
    public boolean drawImage(Image img, int x, int y, ImageObserver obs) {
        if ((img instanceof RenderedImage)
                && (((RenderedImage) img).getColorModel().getTransparency() != Transparency.OPAQUE)) {
            // Translucent source: blend via the temp-render path
            // instead of the opaque raw blit below.
            return drawTransformed((RenderedImage) img, img,
                    AffineTransform.getTranslateInstance(x, y), obs,
                    img.getWidth(obs), img.getHeight(obs));
        }
        return super.drawImage(img, x, y, obs);
    }

    @Override
    public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) {
        if (img == null) {
            return true;
        }
        final int iw = img.getWidth(obs);
        final int ih = img.getHeight(obs);
        if ((iw <= 0) || (ih <= 0)) {
            return false;
        }
        return drawTransformed(img instanceof RenderedImage ? (RenderedImage) img : null, img, xform, obs, iw, ih);
    }

    @Override
    public void drawRenderedImage(RenderedImage img, AffineTransform xform) {
        if (img == null) {
            return;
        }
        drawTransformed(img, img instanceof Image ? (Image) img : null, xform, null,
                img.getWidth(), img.getHeight());
    }

    private boolean drawTransformed(RenderedImage ri, Image img, AffineTransform xform,
                                    ImageObserver obs, int iw, int ih) {
        final AffineTransform dev = new AffineTransform(getTransform());
        if (xform != null) {
            dev.concatenate(xform);
        }
        final Rectangle bounds = dev.createTransformedShape(
                new Rectangle(0, 0, iw, ih)).getBounds();
        if (bounds.isEmpty()) {
            return true;
        }
        final BufferedImage temp = new BufferedImage(bounds.width, bounds.height,
                BufferedImage.TYPE_INT_ARGB);
        final Graphics2D tg = temp.createGraphics();
        try {
            final AffineTransform rel = new AffineTransform();
            rel.translate(-bounds.x, -bounds.y);
            rel.concatenate(dev);
            tg.setTransform(rel);
            tg.setComposite(AlphaComposite.SrcOver);
            final Shape clip = getClip();
            if (clip != null) {
                tg.setClip(clip);
            }
            if (ri != null) {
                tg.drawRenderedImage(ri, new AffineTransform());
            } else {
                tg.drawImage(img, new AffineTransform(), obs);
            }
        } finally {
            tg.dispose();
        }
        Shape clipShape = new Rectangle(bounds);
        final Shape userClip = getClip();
        if (userClip != null) {
            // The clip is in user space: transform it by the
            // user-to-device transform only. dev additionally contains
            // the image-to-user xform, which would translate the clip
            // a second time (same double-translation ghost bug as in
            // util SurfaceGraphics2D.drawRenderedImageImpl).
            final Area a = new Area(clipShape);
            a.intersect(new Area(new AffineTransform(getTransform())
                    .createTransformedShape(userClip)));
            clipShape = a;
        }
        blendTemp(temp, bounds.x, bounds.y, clipShape);
        return true;
    }

    // HELPER Methods:


    /**
     * Gets the Raster of a given image.
     *
     * @param image
     * @return Raster
     * @throws InterruptedException
     */
    private Raster getCompatibleRaster(Image image) throws InterruptedException {
        final ColorModel dstModel = surface.getColorModel();
        if (image instanceof BufferedImage) {
            final BufferedImage b_image = (BufferedImage) image;
            // We have a direct raster
            final Raster raster = b_image.getRaster();
            if (dstModel.isCompatibleRaster(raster)) {
                // Raster is compatible, return without changes
                return raster;
            } else {
                // Convert it into a compatible raster
                return createCompatibleRaster(raster, b_image.getColorModel());
            }
        } else if (image instanceof RenderedImage) {
            final RenderedImage r_image = (RenderedImage) image;
            // We have a direct raster
            final Raster raster = r_image.getData();
            if (dstModel.isCompatibleRaster(raster)) {
                // Raster is compatible, return without changes
                return raster;
            } else {
                // Convert it into a compatible raster
                return createCompatibleRaster(raster, r_image.getColorModel());
            }
        } else {
            // Convert it to a raster
            final PixelGrabber grabber = new PixelGrabber(image, 0, 0, -1, -1, true);
            if (grabber.grabPixels()) {
                final int w = grabber.getWidth();
                final int h = grabber.getHeight();
                final WritableRaster raster = dstModel.createCompatibleWritableRaster(w, h);
                final int[] pixels = (int[]) grabber.getPixels();
                Object dataElems = null;
                for (int y = 0; y < h; y++) {
                    final int ofsY = y * w;
                    for (int x = 0; x < w; x++) {
                        final int rgb = pixels[ofsY + x];
                        dataElems = dstModel.getDataElements(rgb, dataElems);
                        raster.setDataElements(x, y, dataElems);
                    }
                }
                return raster;
            } else {
                throw new IllegalArgumentException("Cannot grab pixels");
            }
        }
    }

    /**
     * Create a raster that is compatible with the surface and contains
     * data derived from the given raster.
     *
     * @param raster
     * @return the new raster
     */
    private Raster createCompatibleRaster(Raster raster, ColorModel model) {

        //todo optimize
        final ColorModel dst_model = surface.getColorModel();
        final int[] samples = new int[4];
        final int w = raster.getWidth();
        final int h = raster.getHeight();
        final WritableRaster dst_raster = dst_model.createCompatibleWritableRaster(w, h);

        if (dst_model instanceof DirectColorModel)
            if (model instanceof ComponentColorModel) {
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++)
                        dst_raster.setPixel(x, y, raster.getPixel(x, y, samples));
            } else if (model instanceof IndexColorModel) {
                final IndexColorModel icm = (IndexColorModel) model;
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++) {
                        int sample = raster.getSample(x, y, 0);
                        samples[0] = icm.getRed(sample);
                        samples[1] = icm.getGreen(sample);
                        samples[2] = icm.getBlue(sample);
                        samples[3] = icm.getAlpha(sample);
                        dst_raster.setPixel(x, y, samples);
                    }
            } else {
                log.error("Unimplemented raster conversion");
                return raster;
            }
        else {
            log.error("Unimplemented raster conversion");
            return raster;
        }

        return dst_raster;
    }
}
