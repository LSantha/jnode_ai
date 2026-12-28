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

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.GraphicsConfiguration;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.Image;
import java.awt.Paint;
import java.awt.PaintContext;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.Toolkit;
import java.awt.Transparency;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.ImageObserver;
import java.awt.image.IndexColorModel;
import java.awt.image.PixelGrabber;
import java.awt.image.Raster;
import java.awt.image.RenderedImage;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import org.jnode.awt.image.BufferedImageSurface;
import org.jnode.awt.image.JNodeVolatileImage;
import sun.java2d.pisces.PiscesRenderingEngine;
import sun.java2d.pipe.AATileGenerator;
import sun.java2d.pipe.Region;
import sun.java2d.pipe.RenderingEngine;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jnode.awt.JNodeToolkit;
import org.jnode.awt.font.FontManager;
import org.jnode.awt.font.TGlyphVector;
import org.jnode.driver.video.Surface;
import org.jnode.driver.video.util.AbstractSurface;

/**
 * @author Levente S\u00e1ntha
 */
public abstract class SurfaceGraphics2D extends Graphics2D {
    private static final BasicStroke DEFAULT_STROKE = new BasicStroke();
    private static final HashMap<RenderingHints.Key, ?> DEFAULT_HINTS;

    static {
        HashMap<RenderingHints.Key, Object> hints = new HashMap<RenderingHints.Key, Object>();
        hints.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_DEFAULT);
        hints.put(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_DEFAULT);
        DEFAULT_HINTS = hints;
    }

    private final BasicSurfaceGraphics simpleGraphics;
    private final AbstractSurface surface;
    private int mode = Surface.PAINT_MODE;
    private Color background = Color.WHITE;
    private AffineTransform transform = new AffineTransform();
    private Composite composite = AlphaComposite.SrcOver;
    private Stroke stroke = DEFAULT_STROKE;
    private Paint paint;
    private Shape clip2D;
    private RenderingHints renderingHints = new RenderingHints(DEFAULT_HINTS);

    protected SurfaceGraphics2D(AbstractSurface surface) {
        this.simpleGraphics = new BasicSurfaceGraphics(surface);
        this.surface = surface;
    }

    protected SurfaceGraphics2D(SurfaceGraphics2D g) {
        this.simpleGraphics = new BasicSurfaceGraphics(g.simpleGraphics);
        this.surface = g.surface;
        this.mode = g.mode;
        this.background = g.background;
        this.transform = g.transform;
        this.composite = g.composite;
        this.stroke = g.stroke;
        this.paint = g.paint;
        this.clip2D = g.clip2D;
        this.renderingHints = g.renderingHints;
    }

    /**
     * Sets the values of an arbitrary number of preferences for the
     * rendering algorithms.
     * Only values for the rendering hints that are present in the
     * specified <code>Map</code> object are modified.
     * All other preferences not present in the specified
     * object are left unmodified.
     * Hint categories include controls for rendering quality and
     * overall time/quality trade-off in the rendering process.
     * Refer to the <code>RenderingHints</code> class for definitions of
     * some common keys and values.
     *
     * @param hints the rendering hints to be set
     * @see java.awt.RenderingHints
     */
    public void addRenderingHints(Map<?, ?> hints) {
        renderingHints.putAll(hints);
    }

    /**
     * Intersects the current <code>Clip</code> with the interior of the
     * specified <code>Shape</code> and sets the <code>Clip</code> to the
     * resulting intersection.  The specified <code>Shape</code> is
     * transformed with the current <code>Graphics2D</code>
     * <code>Transform</code> before being intersected with the current
     * <code>Clip</code>.  This method is used to make the current
     * <code>Clip</code> smaller.
     * To make the <code>Clip</code> larger, use <code>setClip</code>.
     * The <i>user clip</i> modified by this method is independent of the
     * clipping associated with device bounds and visibility.  If no clip has
     * previously been set, or if the clip has been cleared using
     * {@link java.awt.Graphics#setClip(java.awt.Shape) setClip} with a <code>null</code>
     * argument, the specified <code>Shape</code> becomes the new
     * user clip.
     *
     * @param s the <code>Shape</code> to be intersected with the current
     *          <code>Clip</code>.  If <code>s</code> is <code>null</code>,
     *          this method clears the current <code>Clip</code>.
     */
    public void clip(Shape s) {
        //todo implement it
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.clip() not implemented\n");
/*
//        todo attempt to fix metal ocean slider painting
        AffineTransform t = new AffineTransform();
        t.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
        s = t.createTransformedShape(s);
        Shape clip = simpleGraphics.getClip();
        if (clip != null) {
            Area as = new Area(s);
            Area ac = new Area(clip);
            as.intersect(ac);
            s = as;
        }
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.clip() 1 "+ s + "\n");
        if (clip2D != null) {
            Area as = new Area(s);
            Area ac = new Area(clip2D);
            as.intersect(ac);
            s = as;
        }
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.clip() 2 "+ s + "\n");
        clip2D = s;

         */
    }

    /**
     * Strokes the outline of a <code>Shape</code> using the settings of the
     * current <code>Graphics2D</code> context.  The rendering attributes
     * applied include the <code>Clip</code>, <code>Transform</code>,
     * <code>Paint</code>, <code>Composite</code> and
     * <code>Stroke</code> attributes.
     *
     * @param s the <code>Shape</code> to be rendered
     * @see #setStroke
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     * @see #transform
     * @see #setTransform
     * @see #clip
     * @see #setClip
     * @see #setComposite
     */
    public void draw(Shape s) {
        if (transform.isIdentity()
                && (paint == null || (paint instanceof Color && ((Color) paint).getAlpha() == 255))
                && isCompositeOpaque()) {
            //todo G2D clip & transfom
            //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.draw() not implemented\n");
            Point p = simpleGraphics.origin;
            AffineTransform t = AffineTransform.getTranslateInstance(p.x, p.y);
            surface.draw(s, simpleGraphics.getClip(), t, getColor(), mode);
        } else {
            // Rotated/scaled transform, non-opaque paint or blending
            // composite: the direct surface draw above would ignore
            // the transform (thumb borders under the vertical Synth
            // orientation rotation were displaced). Rasterize instead.
            rasterizeAndBlend(getStroke().createStrokedShape(s));
        }
    }

    /**
     * Renders the text of the specified
     * {@link java.awt.font.GlyphVector} using
     * the <code>Graphics2D</code> context's rendering attributes.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>, <code>Paint</code>, and
     * <code>Composite</code> attributes.  The <code>GlyphVector</code>
     * specifies individual glyphs from a {@link java.awt.Font}.
     * The <code>GlyphVector</code> can also contain the glyph positions.
     * This is the fastest way to render a set of characters to the
     * screen.
     *
     * @param g the <code>GlyphVector</code> to be rendered
     * @param x the x position in User Space where the glyphs should
     *          be rendered
     * @param y the y position in User Space where the glyphs should
     *          be rendered
     * @throws NullPointerException if <code>g</code> is <code>null</code>.
     * @see java.awt.Font#createGlyphVector
     * @see java.awt.font.GlyphVector
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     * @see #setTransform
     * @see #setComposite
     * @see #setClip
     */
    public void drawGlyphVector(GlyphVector g, float x, float y) {
        //todo improve it
        if (g instanceof TGlyphVector) {
            char[] chars = ((TGlyphVector) g).getChars();
            simpleGraphics.drawChars(chars, 0, chars.length, (int) x, (int) y);
        } else if (g instanceof sun.font.StandardGlyphVector) {
            // Upstream java.awt.Font.createGlyphVector produces
            // StandardGlyphVector (the TGlyphVector path above is
            // the legacy peer-created vector). Paint each glyph
            // outline at its laid-out position.
            final int n = g.getNumGlyphs();
            for (int i = 0; i < n; i++) {
                final java.awt.Shape outline = g.getGlyphOutline(i);
                final java.awt.geom.Point2D pos = g.getGlyphPosition(i);
                final java.awt.Shape placed = java.awt.geom.AffineTransform
                    .getTranslateInstance(x + pos.getX(), y + pos.getY())
                    .createTransformedShape(outline);
                fill(placed);
            }
        } else {
            org.jnode.vm.Unsafe.debug("Unsupported GlyphVector type: " +
                (g == null ? "null" : g.getClass().getName()) + "\n");
        }
    }

    /**
     * Renders a <code>BufferedImage</code> that is
     * filtered with a
     * {@link java.awt.image.BufferedImageOp}.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>
     * and <code>Composite</code> attributes.  This is equivalent to:
     * <pre>
     * img1 = op.filter(img, null);
     * drawImage(img1, new AffineTransform(1f,0f,0f,1f,x,y), null);
     * </pre>
     *
     * @param op  the filter to be applied to the image before rendering
     * @param img the specified <code>BufferedImage</code> to be rendered.
     *            This method does nothing if <code>img</code> is null.
     * @param x   the x coordinate of the location in user space where
     *            the upper left corner of the image is rendered
     * @param y   the y coordinate of the location in user space where
     *            the upper left corner of the image is rendered
     * @see #transform
     * @see #setTransform
     * @see #setComposite
     * @see #clip
     * @see #setClip
     */
    public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) {
        //todo implement it
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage() - 0 not implemented\n");
    }

    /**
     * Renders an image, applying a transform from image space into user space
     * before drawing.
     * The transformation from user space into device space is done with
     * the current <code>Transform</code> in the <code>Graphics2D</code>.
     * The specified transformation is applied to the image before the
     * transform attribute in the <code>Graphics2D</code> context is applied.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>, and <code>Composite</code> attributes.
     * Note that no rendering is done if the specified transform is
     * noninvertible.
     *
     * @param img   the specified image to be rendered.
     *              This method does nothing if <code>img</code> is null.
     * @param xform the transformation from image space into user space
     * @param obs   the {@link java.awt.image.ImageObserver}
     *              to be notified as more of the <code>Image</code>
     *              is converted
     * @return <code>true</code> if the <code>Image</code> is
     *         fully loaded and completely rendered, or if it's null;
     *         <code>false</code> if the <code>Image</code> is still being loaded.
     * @see #transform
     * @see #setTransform
     * @see #setComposite
     * @see #clip
     * @see #setClip
     */
    public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) {
        if (img == null) {
            return true;
        }
        if (img instanceof RenderedImage) {
            return drawRenderedImageImpl((RenderedImage) img, xform);
        }
        // Generic Image: grab its pixels into a BufferedImage and draw that.
        final PixelGrabber grabber = new PixelGrabber(img, 0, 0, -1, -1, true);
        try {
            if (grabber.grabPixels()) {
                final BufferedImage tmp = new BufferedImage(grabber.getWidth(), grabber.getHeight(),
                        BufferedImage.TYPE_INT_ARGB);
                tmp.setRGB(0, 0, grabber.getWidth(), grabber.getHeight(),
                        (int[]) grabber.getPixels(), 0, grabber.getWidth());
                return drawRenderedImageImpl(tmp, xform);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    /**
     * Draw a rendered image with bilinear sampling through the given
     * transform (image space to user space), blended over the
     * destination with the current composite and clipped to the
     * current clip. Used for transformed blits such as the Nimbus
     * painter cache (ImageScalingHelper).
     */
    // Live raster without the copy getData() makes: painter-cache
    // slice blits called this twice per drawImage (impl + bulk),
    // copying the whole source image each time. Safe here: the
    // raster is read immediately on the EDT by the blit loops.
    private static Raster liveRaster(RenderedImage ri) {
        if (ri instanceof BufferedImage) {
            return ((BufferedImage) ri).getRaster();
        }
        if (ri instanceof JNodeVolatileImage) {
            return ((JNodeVolatileImage) ri).getRaster();
        }
        return ri.getData();
    }

    private boolean drawRenderedImageImpl(RenderedImage ri, AffineTransform xform) {
        if (ri == null) {
            return true;
        }
        final AffineTransform userToDevice = new AffineTransform();
        userToDevice.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
        userToDevice.concatenate(transform);
        final AffineTransform dev = new AffineTransform(userToDevice);
        if (xform != null) {
            dev.concatenate(xform);
        }
        final double[] dm = new double[6];
        dev.getMatrix(dm);
        final double[] m = new double[6];
        Rectangle bounds;
        {
            if ((dm[1] == 0.0) && (dm[2] == 0.0)) {
                if ((dm[0] == 0.0) || (dm[3] == 0.0)) {
                    return true;
                }
                // Axis-aligned inverse directly (the generic
                // createInverse allocates and inverts the full
                // matrix on every slice blit).
                m[0] = 1.0 / dm[0];
                m[3] = 1.0 / dm[3];
                m[4] = -dm[4] / dm[0];
                m[5] = -dm[5] / dm[3];
                // Axis-aligned: bounds from transformed corners
                // without building an Area shape (per-slice blits
                // in the Nimbus painter cache hit this constantly).
                final double x0 = dm[0] * ri.getMinX() + dm[4];
                final double x1 = dm[0] * (ri.getMinX() + ri.getWidth()) + dm[4];
                final double y0 = dm[3] * ri.getMinY() + dm[5];
                final double y1 = dm[3] * (ri.getMinY() + ri.getHeight()) + dm[5];
                bounds = new Rectangle(
                    (int) Math.floor(Math.min(x0, x1)), (int) Math.floor(Math.min(y0, y1)),
                    (int) Math.ceil(Math.max(x0, x1)) - (int) Math.floor(Math.min(x0, x1)),
                    (int) Math.ceil(Math.max(y0, y1)) - (int) Math.floor(Math.min(y0, y1)));
            } else {
                final AffineTransform inv;
                try {
                    inv = dev.createInverse();
                } catch (NoninvertibleTransformException ex) {
                    return true;
                }
                inv.getMatrix(m);
                bounds = dev.createTransformedShape(
                    new Rectangle(ri.getMinX(), ri.getMinY(), ri.getWidth(), ri.getHeight())).getBounds();
            }
        }
        // The clip is expressed in user space, so it must be taken to
        // device space by the user-to-device transform only. Using dev
        // here would apply the image-to-user xform a second time
        // (double-counting the destination origin): on hover damage
        // repaints the blit then drew the stale volatile buffer copy
        // at twice the damage origin, leaving ghost buttons on the
        // desktop (measured: button at x=68 ghosted at x=137).
        final Rectangle deviceClip = getDeviceClipBounds(userToDevice);
        if (deviceClip != null) {
            bounds = bounds.intersection(deviceClip);
        }
        if (bounds.isEmpty()) {
            return true;
        }
        final ColorModel scm = ri.getColorModel();
        final Raster src = liveRaster(ri);
        final boolean premultiplied = scm.isAlphaPremultiplied();
        final float compAlpha;
        final boolean srcRule;
        if (composite instanceof AlphaComposite) {
            final AlphaComposite ac = (AlphaComposite) composite;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == AlphaComposite.SRC);
        } else {
            compAlpha = 1.0f;
            srcRule = false;
        }
        final int srcMinX = ri.getMinX();
        final int srcMinY = ri.getMinY();
        final int srcW = ri.getWidth();
        final int srcH = ri.getHeight();
        final BulkAccess bulk = bulkAccess(src, scm);
        // Respect the window paint regions (the visible part of
        // this peer window on the desktop, clipped to the desktop
        // work area): RepaintManager tile blits for windows
        // extending below the work area previously painted over
        // the taskbar, while direct desktop passes clipped.
        final boolean hasPaint = simpleGraphics.hasPaintClip();
        final List<Rectangle> effectiveBounds = simpleGraphics.clipToPaint(bounds);
        if ((compAlpha == 1.0f) && (scm instanceof IndexColorModel)
                && !((IndexColorModel) scm).hasAlpha()
                && scm.equals(surface.getColorModel())
                && (m[0] == 1.0) && (m[3] == 1.0) && (m[1] == 0.0) && (m[2] == 0.0)
                && (m[4] == Math.rint(m[4])) && (m[5] == Math.rint(m[5]))) {
            // Integer-translation blit of an opaque indexed raster (the
            // VGA-compatible offscreen buffers): use the surface's bulk
            // indexed raster path. The generic per-pixel loop below
            // calls surface.drawPixel per pixel, which on the planar VGA
            // driver sets up the VGA registers for every single pixel.
            final int offX = (int) Math.rint(m[4]);
            final int offY = (int) Math.rint(m[5]);
            for (Rectangle paintBounds : effectiveBounds) {
                surface.drawCompatibleRaster(src, paintBounds.x + offX, paintBounds.y + offY,
                    paintBounds.x, paintBounds.y, paintBounds.width, paintBounds.height, null);
            }
            return true;
        }
        for (Rectangle paintBounds : effectiveBounds) {
        if (bulk != null) {
            drawRenderedImageBulk(ri, paintBounds, m, premultiplied, compAlpha, srcRule, bulk, deviceClip);
            continue;
        }
        // Pure integer translations (the common tile blit) must copy
        // pixels exactly: centre-based bilinear sampling mixes each
        // dest pixel 50/50 with its neighbour, which shows as a 1px
        // blended line at damage-rect edges where the neighbour
        // pixel outside the painted tile differs (stale volatile).
        final boolean exactInteger = (m[0] == 1.0) && (m[3] == 1.0)
                && (m[1] == 0.0) && (m[2] == 0.0)
                && (m[4] == Math.rint(m[4])) && (m[5] == Math.rint(m[5]));
        Object de = null;
        try {
            for (int py = paintBounds.y; py < paintBounds.y + paintBounds.height; py++) {
                for (int px = paintBounds.x; px < paintBounds.x + paintBounds.width; px++) {
                    if ((deviceClip != null) && !deviceClip.contains(px, py)) {
                        continue;
                    }
                    if (hasPaint && !simpleGraphics.paintClipContains(px, py)) {
                        continue;
                    }
                    final double sx = exactInteger
                            ? (m[0] * px + m[2] * py + m[4])
                            : (m[0] * (px + 0.5) + m[2] * (py + 0.5) + m[4]);
                    final double sy = exactInteger
                            ? (m[1] * px + m[3] * py + m[5])
                            : (m[1] * (px + 0.5) + m[3] * (py + 0.5) + m[5]);
                    final int ix = (int) Math.floor(sx);
                    final int iy = (int) Math.floor(sy);
                    final double fx = sx - ix;
                    final double fy = sy - iy;
                    // Bilinear sample in premultiplied space, clamping to source edges.
                    float pa = 0.0f, pr = 0.0f, pg = 0.0f, pb = 0.0f;
                    for (int ny = 0; ny <= 1; ny++) {
                        final int cy = Math.max(srcMinY, Math.min(srcMinY + srcH - 1, iy + ny));
                        final float wy = (ny == 0) ? (1.0f - (float) fy) : (float) fy;
                        if (wy == 0.0f) {
                            continue;
                        }
                        for (int nx = 0; nx <= 1; nx++) {
                            final float wx = (nx == 0) ? (1.0f - (float) fx) : (float) fx;
                            if (wx == 0.0f) {
                                continue;
                            }
                            final int cx = Math.max(srcMinX, Math.min(srcMinX + srcW - 1, ix + nx));
                            de = src.getDataElements(cx, cy, de);
                            final int argb = scm.getRGB(de);
                            final float a = (argb >>> 24) & 0xff;
                            final float w = wx * wy;
                            pa += a * w;
                            if (premultiplied) {
                                pr += ((argb >> 16) & 0xff) * w;
                                pg += ((argb >> 8) & 0xff) * w;
                                pb += (argb & 0xff) * w;
                            } else {
                                final float af = a / 255.0f;
                                pr += ((argb >> 16) & 0xff) * af * w;
                                pg += ((argb >> 8) & 0xff) * af * w;
                                pb += (argb & 0xff) * af * w;
                            }
                        }
                    }
                    final float sa = (pa / 255.0f) * compAlpha;
                    if (!srcRule && (sa <= 0.0f)) {
                        continue;
                    }
                    final int dst = (sa >= 1.0f) ? 0 : surface.getRGBPixel(px, py);
                    final int dr = (dst >> 16) & 0xff;
                    final int dg = (dst >> 8) & 0xff;
                    final int db = dst & 0xff;
                    final int outR = srcRule ? clamp255(pr * compAlpha)
                            : clamp255(pr * compAlpha + dr * (1.0f - sa));
                    final int outG = srcRule ? clamp255(pg * compAlpha)
                            : clamp255(pg * compAlpha + dg * (1.0f - sa));
                    final int outB = srcRule ? clamp255(pb * compAlpha)
                            : clamp255(pb * compAlpha + db * (1.0f - sa));
                    surface.drawPixel(px, py, (0xff << 24) | (outR << 16) | (outG << 8) | outB,
                            Surface.PAINT_MODE);
                }
            }
        } catch (RuntimeException ex) {
            // Surface does not support pixel read-back or pixel is
            // outside the surface; stop drawing this image.
            return true;
        }
        }
        return true;
    }

    private static final class BulkAccess {
        int[] srcData;
        int[] dstData;
        int srcStride;
        int dstStride;
        int dstMinX;
        int dstMinY;
        int dstMaxX;
        int dstMaxY;
        int sAMask;
        int sRMask;
        int sGMask;
        int sBMask;
        int sAShift;
        int sRShift;
        int sGShift;
        int sBShift;
        int dAMask;
        int dRMask;
        int dGMask;
        int dBMask;
        int dAShift;
        int dRShift;
        int dGShift;
        int dBShift;
        boolean screenBulk;
    }

    /**
     * Direct int[] access for packed source/destination rasters, or
     * null if either side is not a packed int raster on a
     * BufferedImageSurface (the generic per-pixel path is used then).
     */
    // Single-entry BulkAccess cache: the Nimbus painter cache
    // issues 9-slice drawImage calls on the same graphics and
    // source raster within one paint; rebuilding masks/strides
    // per call dominated small-clip repaints.
    private Raster lastBulkSrc;
    private Object lastBulkSurface;
    private BulkAccess lastBulk;
    private boolean lastBulkComputed;

    private BulkAccess bulkAccess(Raster src, ColorModel srcCM) {
        if (lastBulkComputed && (src == lastBulkSrc) && (surface == lastBulkSurface)) {
            return lastBulk;
        }
        final BulkAccess result = computeBulkAccess(src, srcCM);
        lastBulkSrc = src;
        lastBulkSurface = surface;
        lastBulk = result;
        lastBulkComputed = true;
        return result;
    }

    private BulkAccess computeBulkAccess(Raster src, ColorModel srcCM) {
        if (!(src.getDataBuffer() instanceof DataBufferInt)
                || !(src.getSampleModel() instanceof SinglePixelPackedSampleModel)
                || !(srcCM instanceof DirectColorModel)) {
            return null;
        }
        final BulkAccess b = new BulkAccess();
        b.srcData = ((DataBufferInt) src.getDataBuffer()).getData();
        b.srcStride = ((SinglePixelPackedSampleModel) src.getSampleModel()).getScanlineStride();
        final DirectColorModel d;
        if (surface instanceof BufferedImageSurface) {
            final WritableRaster dstRaster = ((BufferedImageSurface) surface).getWritableRaster();
            if (!(dstRaster.getDataBuffer() instanceof DataBufferInt)
                    || !(dstRaster.getSampleModel() instanceof SinglePixelPackedSampleModel)
                    || !(((BufferedImageSurface) surface).getColorModel() instanceof DirectColorModel)) {
                return null;
            }
            b.dstData = ((DataBufferInt) dstRaster.getDataBuffer()).getData();
            b.dstStride = ((SinglePixelPackedSampleModel) dstRaster.getSampleModel()).getScanlineStride();
            b.dstMinX = dstRaster.getMinX();
            b.dstMinY = dstRaster.getMinY();
            b.dstMaxX = b.dstMinX + dstRaster.getWidth();
            b.dstMaxY = b.dstMinY + dstRaster.getHeight();
            d = (DirectColorModel) ((BufferedImageSurface) surface).getColorModel();
        } else if (surface.supportsBulkPixels()) {
            // Screen surface with row-bulk pixel access: destination
            // rows are fetched/written via get/setRGBPixels instead
            // of a backing int[].
            if (!(surface.getColorModel() instanceof DirectColorModel)) {
                return null;
            }
            b.screenBulk = true;
            b.dstMinX = 0;
            b.dstMinY = 0;
            b.dstMaxX = surface.getWidth();
            b.dstMaxY = surface.getHeight();
            d = (DirectColorModel) surface.getColorModel();
        } else {
            return null;
        }
        final DirectColorModel s = (DirectColorModel) srcCM;
        b.sAMask = s.getAlphaMask();
        b.sRMask = s.getRedMask();
        b.sGMask = s.getGreenMask();
        b.sBMask = s.getBlueMask();
        b.sAShift = Integer.numberOfTrailingZeros(b.sAMask);
        b.sRShift = Integer.numberOfTrailingZeros(b.sRMask);
        b.sGShift = Integer.numberOfTrailingZeros(b.sGMask);
        b.sBShift = Integer.numberOfTrailingZeros(b.sBMask);
        b.dAMask = d.getAlphaMask();
        b.dRMask = d.getRedMask();
        b.dGMask = d.getGreenMask();
        b.dBMask = d.getBlueMask();
        b.dAShift = Integer.numberOfTrailingZeros(b.dAMask);
        b.dRShift = Integer.numberOfTrailingZeros(b.dRMask);
        b.dGShift = Integer.numberOfTrailingZeros(b.dGMask);
        b.dBShift = Integer.numberOfTrailingZeros(b.dBMask);
        return b;
    }

    private void drawRenderedImageBulk(RenderedImage ri, Rectangle bounds, double[] m,
                                       boolean premultiplied, float compAlpha, boolean srcRule,
                                       BulkAccess bulk, Rectangle deviceClip) {
        final Raster src = liveRaster(ri);
        final int srcMinX = ri.getMinX();
        final int srcMinY = ri.getMinY();
        final int srcW = ri.getWidth();
        final int srcH = ri.getHeight();
        final int srcMinXRaster = src.getMinX();
        final int srcMinYRaster = src.getMinY();
        // See drawRenderedImageImpl: exact sampling for integer translations.
        final boolean exactInteger = (m[0] == 1.0) && (m[3] == 1.0)
                && (m[1] == 0.0) && (m[2] == 0.0)
                && (m[4] == Math.rint(m[4])) && (m[5] == Math.rint(m[5]));
        // Whole-rectangle destination fetch for screen surfaces:
        // one bulk read + one bulk write per blit instead of a
        // synchronized get/set (and a fresh row allocation) per
        // scanline. Painter slices are small; huge areas keep
        // the per-row path to bound the temporary allocation.
        final int effX0 = Math.max(bounds.x, bulk.dstMinX);
        final int effX1 = Math.min(bounds.x + bounds.width, bulk.dstMaxX);
        final int effY0 = Math.max(bounds.y, bulk.dstMinY);
        final int effY1 = Math.min(bounds.y + bounds.height, bulk.dstMaxY);
        final boolean wholeRect = bulk.screenBulk && (effX1 > effX0) && (effY1 > effY0)
            && ((long) (effX1 - effX0) * (effY1 - effY0) <= 262144);
        final int wholeW = wholeRect ? (effX1 - effX0) : 0;
        int[] destRectData = null;
        Rectangle destRect = null;
        try {
            if (wholeRect) {
                destRect = new Rectangle(effX0, effY0, wholeW, effY1 - effY0);
                destRectData = surface.getRGBPixels(destRect);
                if ((destRectData == null) || (destRectData.length < wholeW * destRect.height)) {
                    destRectData = null;
                    destRect = null;
                }
            }
            final int loopY0 = (destRectData != null) ? effY0 : bounds.y;
            final int loopY1 = (destRectData != null) ? effY1 : bounds.y + bounds.height;
            final int loopX0 = (destRectData != null) ? effX0 : bounds.x;
            final int loopX1 = (destRectData != null) ? effX1 : bounds.x + bounds.width;
            if ((exactInteger) && (compAlpha == 1.0f)) {
                // Exact-integer fast loop: source coordinates are
                // dest + constant integer offset, so index
                // incrementally with integer blending instead of
                // per-pixel double math, floor and clamping.
                // Only when the whole dest rect maps inside the
                // source (otherwise the generic loop's edge
                // replication semantics apply).
                final int srcDx = (int) m[4];
                final int srcDy = (int) m[5];
                if ((loopX0 >= srcMinX - srcDx) && (loopX1 <= srcMinX + srcW - srcDx)
                        && (loopY0 >= srcMinY - srcDy) && (loopY1 <= srcMinY + srcH - srcDy)) {
                    final int opaqueAlphaBits = (255 << bulk.dAShift) & bulk.dAMask;
                    final boolean masksEqual = (bulk.sAMask == bulk.dAMask)
                        && (bulk.sRMask == bulk.dRMask) && (bulk.sGMask == bulk.dGMask)
                        && (bulk.sBMask == bulk.dBMask);
                    for (int py = loopY0; py < loopY1; py++) {
                        if ((py < bulk.dstMinY) || (py >= bulk.dstMaxY)) {
                            continue;
                        }
                        final int iy = py + srcDy;
                        final int srcBase = (iy - srcMinYRaster) * bulk.srcStride
                            - srcMinXRaster + srcDx;
                        final int[] dstArr;
                        final int dstBase;
                        int[] screenRow = null;
                        int screenRowX = 0;
                        if (destRectData != null) {
                            dstArr = destRectData;
                            dstBase = (py - effY0) * wholeW - effX0;
                        } else if (bulk.screenBulk) {
                            final int rx0 = Math.max(loopX0, bulk.dstMinX);
                            final int rx1 = Math.min(loopX1, bulk.dstMaxX);
                            if (rx1 <= rx0) {
                                continue;
                            }
                            screenRowX = rx0;
                            screenRow = surface.getRGBPixels(
                                new Rectangle(rx0, py, rx1 - rx0, 1));
                            dstArr = screenRow;
                            dstBase = -screenRowX;
                        } else {
                            dstArr = bulk.dstData;
                            dstBase = (py - bulk.dstMinY) * bulk.dstStride - bulk.dstMinX;
                        }
                        if (dstArr == null) {
                            continue;
                        }
                        for (int px = loopX0; px < loopX1; px++) {
                            if ((px < bulk.dstMinX) || (px >= bulk.dstMaxX)) {
                                continue;
                            }
                            final int spix = bulk.srcData[srcBase + px];
                            final int a = (bulk.sAMask != 0)
                                ? ((spix & bulk.sAMask) >>> bulk.sAShift) : 255;
                            final int didx = dstBase + px;
                            if (a == 255) {
                                dstArr[didx] = masksEqual ? spix
                                    : (opaqueAlphaBits
                                        | (((spix & bulk.sRMask) >> bulk.sRShift) << bulk.dRShift & bulk.dRMask)
                                        | (((spix & bulk.sGMask) >> bulk.sGShift) << bulk.dGShift & bulk.dGMask)
                                        | (((spix & bulk.sBMask) >> bulk.sBShift) << bulk.dBShift & bulk.dBMask));
                                continue;
                            }
                            if (a == 0) {
                                if (srcRule) {
                                    dstArr[didx] = 0;
                                }
                                continue;
                            }
                            int sR = (spix & bulk.sRMask) >> bulk.sRShift;
                            int sG = (spix & bulk.sGMask) >> bulk.sGShift;
                            int sB = (spix & bulk.sBMask) >> bulk.sBShift;
                            if (!premultiplied) {
                                sR = (sR * a + 127) / 255;
                                sG = (sG * a + 127) / 255;
                                sB = (sB * a + 127) / 255;
                            }
                            final int inv = 255 - a;
                            final int outR;
                            final int outG;
                            final int outB;
                            final int outA;
                            if (srcRule) {
                                outR = sR; outG = sG; outB = sB; outA = a;
                            } else {
                                final int dst = dstArr[didx];
                                final int dr = (bulk.dRMask != 0) ? ((dst & bulk.dRMask) >> bulk.dRShift) : 0;
                                final int dg = (bulk.dGMask != 0) ? ((dst & bulk.dGMask) >> bulk.dGShift) : 0;
                                final int db = (bulk.dBMask != 0) ? ((dst & bulk.dBMask) >> bulk.dBShift) : 0;
                                final int dstA = (bulk.dAMask != 0) ? ((dst & bulk.dAMask) >>> bulk.dAShift) : 255;
                                outR = sR + (dr * inv + 127) / 255;
                                outG = sG + (dg * inv + 127) / 255;
                                outB = sB + (db * inv + 127) / 255;
                                outA = a + (dstA * inv + 127) / 255;
                            }
                            dstArr[didx] = ((outA << bulk.dAShift) & bulk.dAMask)
                                | ((outR << bulk.dRShift) & bulk.dRMask)
                                | ((outG << bulk.dGShift) & bulk.dGMask)
                                | ((outB << bulk.dBShift) & bulk.dBMask);
                        }
                        if (screenRow != null) {
                            surface.setRGBPixels(screenRow,
                                new Rectangle(screenRowX, py, screenRow.length, 1));
                        }
                    }
                    if (destRectData != null) {
                        surface.setRGBPixels(destRectData, destRect);
                    }
                    return;
                }
            }
            // Axis-aligned scaled blits (painter centre slices):
            // source columns are identical for every row, so
            // precompute ix/fx/clamped taps once per blit instead
            // of double math + floor + clamps per pixel per row.
            final boolean axisAligned = (!exactInteger) && (m[1] == 0.0) && (m[2] == 0.0);
            int[] colIx = null;
            float[] colFx = null;
            int[] colCx0 = null;
            int[] colCx1 = null;
            if (axisAligned && (loopX1 > loopX0)) {
                final int cw = loopX1 - loopX0;
                colIx = new int[cw];
                colFx = new float[cw];
                colCx0 = new int[cw];
                colCx1 = new int[cw];
                for (int px = loopX0; px < loopX1; px++) {
                    final double sx = m[0] * (px + 0.5) + m[4];
                    final int ix = (int) Math.floor(sx);
                    final int ci = px - loopX0;
                    colIx[ci] = ix;
                    colFx[ci] = (float) (sx - ix);
                    colCx0[ci] = Math.max(srcMinX, Math.min(srcMinX + srcW - 1, ix));
                    colCx1[ci] = Math.max(srcMinX, Math.min(srcMinX + srcW - 1, ix + 1));
                }
            }
            for (int py = loopY0; py < loopY1; py++) {
                if ((py < bulk.dstMinY) || (py >= bulk.dstMaxY)) {
                    continue;
                }
                final int dstRow = (py - bulk.dstMinY) * bulk.dstStride - bulk.dstMinX;
                int rowIy = 0;
                int rowCy0 = 0;
                int rowCy1 = 0;
                float rowFy = 0.0f;
                if (axisAligned) {
                    final double sy = m[3] * (py + 0.5) + m[5];
                    rowIy = (int) Math.floor(sy);
                    rowFy = (float) (sy - rowIy);
                    rowCy0 = Math.max(srcMinY, Math.min(srcMinY + srcH - 1, rowIy));
                    rowCy1 = Math.max(srcMinY, Math.min(srcMinY + srcH - 1, rowIy + 1));
                }
                int[] screenRow = null;
                int screenRowX = 0;
                if ((bulk.screenBulk) && (destRectData == null)) {
                    final int rx0 = Math.max(bounds.x, bulk.dstMinX);
                    final int rx1 = Math.min(bounds.x + bounds.width, bulk.dstMaxX);
                    if (rx1 > rx0) {
                        screenRowX = rx0;
                        screenRow = surface.getRGBPixels(new Rectangle(rx0, py, rx1 - rx0, 1));
                    }
                }
                for (int px = loopX0; px < loopX1; px++) {
                    if ((px < bulk.dstMinX) || (px >= bulk.dstMaxX)) {
                        continue;
                    }
                    // No per-pixel deviceClip/paint-region checks:
                    // bounds here is the caller's paintBounds,
                    // already intersected with the device clip
                    // and with a single paint region.
                    final int ix;
                    final int iy;
                    final double fx;
                    final double fy;
                    int ci = 0;
                    if (axisAligned) {
                        ci = px - loopX0;
                        ix = colIx[ci];
                        fx = colFx[ci];
                        iy = rowIy;
                        fy = rowFy;
                    } else {
                        final double sx = exactInteger
                                ? (m[0] * px + m[2] * py + m[4])
                                : (m[0] * (px + 0.5) + m[2] * (py + 0.5) + m[4]);
                        final double sy = exactInteger
                                ? (m[1] * px + m[3] * py + m[5])
                                : (m[1] * (px + 0.5) + m[3] * (py + 0.5) + m[5]);
                        ix = (int) Math.floor(sx);
                        iy = (int) Math.floor(sy);
                        fx = sx - ix;
                        fy = sy - iy;
                    }
                    float pa, pr, pg, pb;
                    if (exactInteger) {
                        final int cx = Math.max(srcMinX, Math.min(srcMinX + srcW - 1, ix));
                        final int cy = Math.max(srcMinY, Math.min(srcMinY + srcH - 1, iy));
                        final int spix = bulk.srcData[(cy - srcMinYRaster) * bulk.srcStride
                                + (cx - srcMinXRaster)];
                        final float a = (bulk.sAMask != 0) ? ((spix & bulk.sAMask) >>> bulk.sAShift) : 255;
                        pa = a;
                        if (premultiplied) {
                            pr = (spix & bulk.sRMask) >> bulk.sRShift;
                            pg = (spix & bulk.sGMask) >> bulk.sGShift;
                            pb = (spix & bulk.sBMask) >> bulk.sBShift;
                        } else {
                            final float af = a / 255.0f;
                            pr = ((spix & bulk.sRMask) >> bulk.sRShift) * af;
                            pg = ((spix & bulk.sGMask) >> bulk.sGShift) * af;
                            pb = ((spix & bulk.sBMask) >> bulk.sBShift) * af;
                        }
                    } else {
                        pa = 0.0f; pr = 0.0f; pg = 0.0f; pb = 0.0f;
                    for (int ny = 0; ny <= 1; ny++) {
                        final int cy = axisAligned ? ((ny == 0) ? rowCy0 : rowCy1)
                            : Math.max(srcMinY, Math.min(srcMinY + srcH - 1, iy + ny));
                        final float wy = (ny == 0) ? (1.0f - (float) fy) : (float) fy;
                        if (wy == 0.0f) {
                            continue;
                        }
                        for (int nx = 0; nx <= 1; nx++) {
                            final float wx = (nx == 0) ? (1.0f - (float) fx) : (float) fx;
                            if (wx == 0.0f) {
                                continue;
                            }
                            final int cx = axisAligned ? ((nx == 0) ? colCx0[ci] : colCx1[ci])
                                : Math.max(srcMinX, Math.min(srcMinX + srcW - 1, ix + nx));
                            final int spix = bulk.srcData[(cy - srcMinYRaster) * bulk.srcStride
                                    + (cx - srcMinXRaster)];
                            final float a = (bulk.sAMask != 0) ? ((spix & bulk.sAMask) >>> bulk.sAShift) : 255;
                            final float w = wx * wy;
                            pa += a * w;
                            if (premultiplied) {
                                pr += ((spix & bulk.sRMask) >> bulk.sRShift) * w;
                                pg += ((spix & bulk.sGMask) >> bulk.sGShift) * w;
                                pb += ((spix & bulk.sBMask) >> bulk.sBShift) * w;
                            } else {
                                final float af = a / 255.0f;
                                pr += ((spix & bulk.sRMask) >> bulk.sRShift) * af * w;
                                pg += ((spix & bulk.sGMask) >> bulk.sGShift) * af * w;
                                pb += ((spix & bulk.sBMask) >> bulk.sBShift) * af * w;
                            }
                        }
                    }
                    }
                    final float sa = (pa / 255.0f) * compAlpha;
                    if (!srcRule && (sa <= 0.0f)) {
                        continue;
                    }
                    if (sa >= 1.0f) {
                        // Opaque result (implies compAlpha == 1): no
                        // destination read or blending needed.
                        final int outPix = ((255 << bulk.dAShift) & bulk.dAMask)
                                | ((clamp255(pr) << bulk.dRShift) & bulk.dRMask)
                                | ((clamp255(pg) << bulk.dGShift) & bulk.dGMask)
                                | ((clamp255(pb) << bulk.dBShift) & bulk.dBMask);
                        if (destRectData != null) {
                            destRectData[(py - effY0) * wholeW + (px - effX0)] = outPix;
                        } else if (bulk.screenBulk) {
                            screenRow[px - screenRowX] = outPix;
                        } else {
                            bulk.dstData[dstRow + px] = outPix;
                        }
                        continue;
                    }
                    final int dstIdx = (destRectData != null)
                        ? ((py - effY0) * wholeW + (px - effX0))
                        : (bulk.screenBulk ? (px - screenRowX) : (dstRow + px));
                    final int dst = (destRectData != null) ? destRectData[dstIdx]
                        : (bulk.screenBulk ? screenRow[dstIdx] : bulk.dstData[dstIdx]);
                    final int dr = (bulk.dRMask != 0) ? ((dst & bulk.dRMask) >> bulk.dRShift) : 0;
                    final int dg = (bulk.dGMask != 0) ? ((dst & bulk.dGMask) >> bulk.dGShift) : 0;
                    final int db = (bulk.dBMask != 0) ? ((dst & bulk.dBMask) >> bulk.dBShift) : 0;
                    final int dstA = (bulk.dAMask != 0) ? ((dst & bulk.dAMask) >>> bulk.dAShift) : 255;
                    final int outR = srcRule ? clamp255(pr * compAlpha)
                            : clamp255(pr * compAlpha + dr * (1.0f - sa));
                    final int outG = srcRule ? clamp255(pg * compAlpha)
                            : clamp255(pg * compAlpha + dg * (1.0f - sa));
                    final int outB = srcRule ? clamp255(pb * compAlpha)
                            : clamp255(pb * compAlpha + db * (1.0f - sa));
                    final int outA = srcRule ? clamp255(sa * 255.0f)
                            : clamp255(sa * 255.0f + dstA * (1.0f - sa));
                    final int outPix = ((outA << bulk.dAShift) & bulk.dAMask)
                            | ((outR << bulk.dRShift) & bulk.dRMask)
                            | ((outG << bulk.dGShift) & bulk.dGMask)
                            | ((outB << bulk.dBShift) & bulk.dBMask);
                    if (destRectData != null) {
                        destRectData[dstIdx] = outPix;
                    } else if (bulk.screenBulk) {
                        screenRow[dstIdx] = outPix;
                    } else {
                        bulk.dstData[dstIdx] = outPix;
                    }
                }
                if ((bulk.screenBulk) && (destRectData == null) && (screenRow != null)) {
                    surface.setRGBPixels(screenRow,
                            new Rectangle(screenRowX, py, screenRow.length, 1));
                }
            }
            if (destRectData != null) {
                surface.setRGBPixels(destRectData, destRect);
            }
        } catch (RuntimeException ex) {
            // Stop drawing this image on unexpected raster errors.
        }
    }

    /**
     * Renders a
     * {@link java.awt.image.RenderableImage},
     * applying a transform from image space into user space before drawing.
     * The transformation from user space into device space is done with
     * the current <code>Transform</code> in the <code>Graphics2D</code>.
     * The specified transformation is applied to the image before the
     * transform attribute in the <code>Graphics2D</code> context is applied.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>, and <code>Composite</code> attributes. Note
     * that no rendering is done if the specified transform is
     * noninvertible.
     * <p/>
     * Rendering hints set on the <code>Graphics2D</code> object might
     * be used in rendering the <code>RenderableImage</code>.
     * If explicit control is required over specific hints recognized by a
     * specific <code>RenderableImage</code>, or if knowledge of which hints
     * are used is required, then a <code>RenderedImage</code> should be
     * obtained directly from the <code>RenderableImage</code>
     * and rendered using
     * {@link #drawRenderedImage(java.awt.image.RenderedImage , java.awt.geom.AffineTransform) drawRenderedImage}.
     *
     * @param img   the image to be rendered. This method does
     *              nothing if <code>img</code> is null.
     * @param xform the transformation from image space into user space
     * @see #transform
     * @see #setTransform
     * @see #setComposite
     * @see #clip
     * @see #setClip
     * @see #drawRenderedImage
     */
    public void drawRenderableImage(RenderableImage img, AffineTransform xform) {
        //todo implement it
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawRenderableImage() not implemented\n");
    }

    /**
     * Renders a {@link java.awt.image.RenderedImage},
     * applying a transform from image
     * space into user space before drawing.
     * The transformation from user space into device space is done with
     * the current <code>Transform</code> in the <code>Graphics2D</code>.
     * The specified transformation is applied to the image before the
     * transform attribute in the <code>Graphics2D</code> context is applied.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>, and <code>Composite</code> attributes. Note
     * that no rendering is done if the specified transform is
     * noninvertible.
     *
     * @param img   the image to be rendered. This method does
     *              nothing if <code>img</code> is null.
     * @param xform the transformation from image space into user space
     * @see #transform
     * @see #setTransform
     * @see #setComposite
     * @see #clip
     * @see #setClip
     */
    public void drawRenderedImage(RenderedImage img, AffineTransform xform) {
        drawRenderedImageImpl(img, xform);
    }

    /**
     * Renders the text of the specified iterator applying its attributes
     * in accordance with the specification of the {@link java.awt.font.TextAttribute} class.
     * <p/>
     * The baseline of the first character is at position
     * (<i>x</i>,&nbsp;<i>y</i>) in User Space.
     * For characters in script systems such as Hebrew and Arabic,
     * the glyphs can be rendered from right to left, in which case the
     * coordinate supplied is the location of the leftmost character
     * on the baseline.
     *
     * @param iterator the iterator whose text is to be rendered
     * @param x        the x coordinate where the iterator's text is to be
     *                 rendered
     * @param y        the y coordinate where the iterator's text is to be
     *                 rendered
     * @throws NullPointerException if <code>iterator</code> is
     *                              <code>null</code>
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     * @see #setTransform
     * @see #setComposite
     * @see #setClip
     */
    public void drawString(AttributedCharacterIterator iterator, float x, float y) {
        simpleGraphics.drawString(iterator, (int) x, (int) y);
    }

    /**
     * Renders the text specified by the specified <code>String</code>,
     * using the current text attribute state in the <code>Graphics2D</code> context.
     * The baseline of the first character is at position
     * (<i>x</i>,&nbsp;<i>y</i>) in the User Space.
     * The rendering attributes applied include the <code>Clip</code>,
     * <code>Transform</code>, <code>Paint</code>, <code>Font</code> and
     * <code>Composite</code> attributes. For characters in script systems
     * such as Hebrew and Arabic, the glyphs can be rendered from right to
     * left, in which case the coordinate supplied is the location of the
     * leftmost character on the baseline.
     *
     * @param str the <code>String</code> to be rendered
     * @param x   the x coordinate of the location where the
     *            <code>String</code> should be rendered
     * @param y   the y coordinate of the location where the
     *            <code>String</code> should be rendered
     * @throws NullPointerException if <code>str</code> is
     *                              <code>null</code>
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     * @see java.awt.Graphics#setFont
     * @see #setTransform
     * @see #setComposite
     * @see #setClip
     */
    public void drawString(String str, float x, float y) {
        // we should call "simpleGraphics.drawString(str, (int) x, (int) y);"
        // but since it doesn't handle transform, we have to implement ourself the rendering
        // TODO should we move that code to simpleGraphics implementation ?
        JNodeToolkit tk = (JNodeToolkit) Toolkit.getDefaultToolkit();
        FontManager fm = tk.getFontManager();
        fm.drawText(surface, getClip(), getTransform(), str, getFont(), (int) x, (int) y, getColor());
    }

    /**
     * Fills the interior of a <code>Shape</code> using the settings of the
     * <code>Graphics2D</code> context. The rendering attributes applied
     * include the <code>Clip</code>, <code>Transform</code>,
     * <code>Paint</code>, and <code>Composite</code>.
     *
     * @param s the <code>Shape</code> to be filled
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     * @see #transform
     * @see #setTransform
     * @see #setComposite
     * @see #clip
     * @see #setClip
     */
    public void fill(Shape s) {
        if ((paint == null || (paint instanceof Color && ((Color) paint).getAlpha() == 255))
                && isCompositeOpaque() && transform.isIdentity()) {
            if ((mode == Surface.PAINT_MODE) && tryPiscesFill(s)) {
                return;
            }
            //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.fill() todo G2D clip & transfom\n");
            //todo G2D clip & transfom
            Point p = simpleGraphics.origin;
            AffineTransform t = AffineTransform.getTranslateInstance(p.x, p.y);
            surface.fill(s, simpleGraphics.getClip(), t, getColor(), mode);
            return;
        }
        rasterizeAndBlend(s);
    }

    // Pisces is present in the classlib jar but unreachable via
    // RenderingEngine.getInstance() on JNode (ServiceLoader finds
    // no module in the boot image: "No RenderingEngine module
    // found", verified in-guest), and our main graphics stack
    // bypasses classlib SunGraphics2D entirely. Instantiating
    // PiscesRenderingEngine directly works (its factory methods
    // create a fresh Renderer per call) once sun.java2d.pisces
    // is exported by the classpath descriptors.
    private static RenderingEngine piscesEngine;
    private static boolean piscesTried;

    private static RenderingEngine piscesEngine() {
        if (!piscesTried) {
            piscesTried = true;
            try {
                piscesEngine = new PiscesRenderingEngine();
            } catch (Throwable t) {
                piscesEngine = null;
            }
        }
        return piscesEngine;
    }

    // Large-shape opaque fill via Pisces AA tiles: interior
    // tiles become bulk fillRects, edge tiles blend by coverage.
    // Measured in-guest generation alone: 400x400 ellipse tile
    // iteration ~4.1ms vs the per-pixel contains fill's ~52ms.
    // Falls back (returns false) on any problem; re-filling via
    // the old path is idempotent for opaque PAINT_MODE fills.
    private boolean tryPiscesFill(Shape s) {
        final Rectangle bounds = s.getBounds();
        if (((long) bounds.width * bounds.height) <= 16384) {
            return false;
        }
        final RenderingEngine engine = piscesEngine();
        if (engine == null) {
            return false;
        }
        final ColorModel scm = surface.getColorModel();
        if (!(scm instanceof DirectColorModel)) {
            return false;
        }
        final DirectColorModel dcm = (DirectColorModel) scm;
        final int dAMask = dcm.getAlphaMask();
        final int dRMask = dcm.getRedMask();
        final int dGMask = dcm.getGreenMask();
        final int dBMask = dcm.getBlueMask();
        final int dAShift = Integer.numberOfTrailingZeros(dAMask);
        final int dRShift = Integer.numberOfTrailingZeros(dRMask);
        final int dGShift = Integer.numberOfTrailingZeros(dGMask);
        final int dBShift = Integer.numberOfTrailingZeros(dBMask);
        final Color effColor = (paint instanceof Color) ? (Color) paint : getColor();
        final int sr = (effColor.getRGB() >> 16) & 0xff;
        final int sg = (effColor.getRGB() >> 8) & 0xff;
        final int sb = effColor.getRGB() & 0xff;
        final int fullAlphaBits = (255 << dAShift) & dAMask;
        final boolean aa = RenderingHints.VALUE_ANTIALIAS_ON.equals(
            renderingHints.get(RenderingHints.KEY_ANTIALIASING));
        final AffineTransform tx = AffineTransform.getTranslateInstance(
            simpleGraphics.origin.x, simpleGraphics.origin.y);
        final Rectangle clipRect = simpleGraphics.getClipDeviceRect();
        // Not WHOLE_REGION when unclipped: its MIN_VALUE bounds
        // upset the Pisces renderer (verified: BufferedImage
        // fills silently fell back). The translated shape bounds
        // bound the tiles just as well.
        final Region clip = (clipRect == null)
            ? Region.getInstanceXYWH(bounds.x + simpleGraphics.origin.x,
                bounds.y + simpleGraphics.origin.y,
                Math.max(0, bounds.width), Math.max(0, bounds.height))
            : Region.getInstanceXYWH(clipRect.x, clipRect.y,
                Math.max(0, clipRect.width), Math.max(0, clipRect.height));
        AATileGenerator aatg = null;
        try {
            final int[] bbox = new int[4];
            aatg = engine.getAATileGenerator(s, tx, clip, null, false, false, bbox);
            if (aatg == null) {
                return false;
            }
            simpleGraphics.setColor(effColor);
            final int tw = aatg.getTileWidth();
            final int th = aatg.getTileHeight();
            byte[] tile = null;
            for (int y = bbox[1]; y < bbox[3]; y += th) {
                for (int x = bbox[0]; x < bbox[2]; x += tw) {
                    final int w = Math.min(tw, bbox[2] - x);
                    final int h = Math.min(th, bbox[3] - y);
                    final int typical = aatg.getTypicalAlpha();
                    if (typical == 0) {
                        aatg.nextTile();
                    } else if (typical == 0xff) {
                        aatg.nextTile();
                        simpleGraphics.fillRect(x - simpleGraphics.origin.x,
                            y - simpleGraphics.origin.y, w, h);
                    } else {
                        if (tile == null) {
                            tile = new byte[tw * th];
                        }
                        aatg.getAlpha(tile, 0, tw);
                        final Rectangle trect = new Rectangle(x, y, w, h);
                        final int[] dst = surface.getRGBPixels(trect);
                        if (dst == null) {
                            return false;
                        }
                        for (int ty = 0; ty < h; ty++) {
                            for (int txp = 0; txp < w; txp++) {
                                final int cov = tile[ty * tw + txp] & 0xff;
                                if (cov == 0) {
                                    continue;
                                }
                                final int idx = ty * w + txp;
                                if (!aa && (cov < 128)) {
                                    continue;
                                }
                                if ((!aa) || (cov == 255)) {
                                    dst[idx] = fullAlphaBits
                                        | ((sr << dRShift) & dRMask)
                                        | ((sg << dGShift) & dGMask)
                                        | ((sb << dBShift) & dBMask);
                                } else {
                                    final int dpix = dst[idx];
                                    final int dr = (dRMask != 0) ? ((dpix & dRMask) >> dRShift) : 0;
                                    final int dg = (dGMask != 0) ? ((dpix & dGMask) >> dGShift) : 0;
                                    final int db = (dBMask != 0) ? ((dpix & dBMask) >> dBShift) : 0;
                                    final int da = (dAMask != 0) ? ((dpix & dAMask) >>> dAShift) : 255;
                                    final int inv = 255 - cov;
                                    final int outR = (sr * cov + dr * inv + 127) / 255;
                                    final int outG = (sg * cov + dg * inv + 127) / 255;
                                    final int outB = (sb * cov + db * inv + 127) / 255;
                                    final int outA = cov + (da * inv + 127) / 255;
                                    dst[idx] = ((outA << dAShift) & dAMask)
                                        | ((outR << dRShift) & dRMask)
                                        | ((outG << dGShift) & dGMask)
                                        | ((outB << dBShift) & dBMask);
                                }
                            }
                        }
                        surface.setRGBPixels(dst, trect);
                    }
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (aatg != null) {
                aatg.dispose();
            }
        }
    }

    private void rasterizeAndBlend(Shape s) {
        // Gradient/texture paint, transparent colour, or a blending
        // composite: rasterize the paint over the shape bounds and
        // blend it over the destination instead of filling solid.
        AffineTransform dev = new AffineTransform();
        dev.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
        dev.concatenate(transform);
        Shape deviceShape = dev.createTransformedShape(s);
        Rectangle bounds = deviceShape.getBounds();
        if (bounds.isEmpty()) {
            return;
        }
        final Rectangle deviceClip = getDeviceClipBounds(dev);
        if ((deviceClip != null) && !bounds.intersects(deviceClip)) {
            // Clip misses the shape entirely (e.g. a 10x10 damage
            // repaint of a large gradient-filled component):
            // skip filler generation and blending altogether.
            return;
        }
        Rectangle userBounds = s.getBounds();
        Rectangle deviceRect = dev.createTransformedShape(userBounds).getBounds();
        BufferedImage img = getFillerImage(userBounds.x, userBounds.y, userBounds.width,
                userBounds.height, dev);
        blendImage(img, deviceRect.x, deviceRect.y, deviceShape, deviceClip);
    }

    /**
     * Returns the background color used for clearing a region.
     *
     * @return the current <code>Graphics2D</code> <code>Color</code>,
     *         which defines the background color.
     * @see #setBackground
     */
    public Color getBackground() {
        return background;
    }

    /**
     * Returns the current <code>Composite</code> in the
     * <code>Graphics2D</code> context.
     *
     * @return the current <code>Graphics2D</code> <code>Composite</code>,
     *         which defines a compositing style.
     * @see #setComposite
     */
    public Composite getComposite() {
        return composite;
    }

    /**
     * Returns the device configuration associated with this
     * <code>Graphics2D</code>.
     *
     * @return the device configuration of this <code>Graphics2D</code>.
     */
    public GraphicsConfiguration getDeviceConfiguration() {
        //todo implement it
        return null;
    }

    /**
     * Get the rendering context of the <code>Font</code> within this
     * <code>Graphics2D</code> context.
     * The {@link java.awt.font.FontRenderContext}
     * encapsulates application hints such as anti-aliasing and
     * fractional metrics, as well as target device specific information
     * such as dots-per-inch.  This information should be provided by the
     * application when using objects that perform typographical
     * formatting, such as <code>Font</code> and
     * <code>TextLayout</code>.  This information should also be provided
     * by applications that perform their own layout and need accurate
     * measurements of various characteristics of glyphs such as advance
     * and line height when various rendering hints have been applied to
     * the text rendering.
     *
     * @return a reference to an instance of FontRenderContext.
     * @see java.awt.font.FontRenderContext
     * @see java.awt.Font#createGlyphVector
     * @see java.awt.font.TextLayout
     * @since 1.2
     */

    public FontRenderContext getFontRenderContext() {
        //todo implement it
        //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.getFontRendererContext() not implemented\n");
        //return null;
        return new FontRenderContext(getTransform(), true, false);
    }

    /**
     * Returns the current <code>Paint</code> of the
     * <code>Graphics2D</code> context.
     *
     * @return the current <code>Graphics2D</code> <code>Paint</code>,
     *         which defines a color or pattern.
     * @see #setPaint
     * @see java.awt.Graphics#setColor
     */
    public Paint getPaint() {
        if (paint == null)
            return simpleGraphics.getColor();
        else
            return paint;
    }

    /**
     * Returns the value of a single preference for the rendering algorithms.
     * Hint categories include controls for rendering quality and overall
     * time/quality trade-off in the rendering process.  Refer to the
     * <code>RenderingHints</code> class for definitions of some common
     * keys and values.
     *
     * @param hintKey the key corresponding to the hint to get.
     * @return an object representing the value for the specified hint key.
     *         Some of the keys and their associated values are defined in the
     *         <code>RenderingHints</code> class.
     * @see java.awt.RenderingHints
     * @see #setRenderingHint(java.awt.RenderingHints.Key, Object)
     */
    public Object getRenderingHint(RenderingHints.Key hintKey) {
        return renderingHints.get(hintKey);
    }

    /**
     * Gets the preferences for the rendering algorithms.  Hint categories
     * include controls for rendering quality and overall time/quality
     * trade-off in the rendering process.
     * Returns all of the hint key/value pairs that were ever specified in
     * one operation.  Refer to the
     * <code>RenderingHints</code> class for definitions of some common
     * keys and values.
     *
     * @return a reference to an instance of <code>RenderingHints</code>
     *         that contains the current preferences.
     * @see java.awt.RenderingHints
     * @see #setRenderingHints(java.util.Map)
     */
    public RenderingHints getRenderingHints() {
        return renderingHints;
    }

    /**
     * Returns the current <code>Stroke</code> in the
     * <code>Graphics2D</code> context.
     *
     * @return the current <code>Graphics2D</code> <code>Stroke</code>,
     *         which defines the line style.
     * @see #setStroke
     */
    public Stroke getStroke() {
        return stroke;
    }

    /**
     * Returns a copy of the current <code>Transform</code> in the
     * <code>Graphics2D</code> context.
     *
     * @return the current <code>AffineTransform</code> in the
     *         <code>Graphics2D</code> context.
     * @see #transform
     * @see #setTransform
     */
    public AffineTransform getTransform() {
        return new AffineTransform(transform);
    }

    /**
     * Checks whether or not the specified <code>Shape</code> intersects
     * the specified {@link java.awt.Rectangle}, which is in device
     * space. If <code>onStroke</code> is false, this method checks
     * whether or not the interior of the specified <code>Shape</code>
     * intersects the specified <code>Rectangle</code>.  If
     * <code>onStroke</code> is <code>true</code>, this method checks
     * whether or not the <code>Stroke</code> of the specified
     * <code>Shape</code> outline intersects the specified
     * <code>Rectangle</code>.
     * The rendering attributes taken into account include the
     * <code>Clip</code>, <code>Transform</code>, and <code>Stroke</code>
     * attributes.
     *
     * @param rect     the area in device space to check for a hit
     * @param s        the <code>Shape</code> to check for a hit
     * @param onStroke flag used to choose between testing the
     *                 stroked or the filled shape.  If the flag is <code>true</code>, the
     *                 <code>Stroke</code> oultine is tested.  If the flag is
     *                 <code>false</code>, the filled <code>Shape</code> is tested.
     * @return <code>true</code> if there is a hit; <code>false</code>
     *         otherwise.
     * @see #setStroke
     * @see #fill
     * @see #draw
     * @see #transform
     * @see #setTransform
     * @see #clip
     * @see #setClip
     */
    public boolean hit(Rectangle rect, Shape s, boolean onStroke) {
        //todo implement it
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.hit() not implemented\n");
        return false;
    }

    /**
     * Concatenates the current <code>Graphics2D</code>
     * <code>Transform</code> with a rotation transform.
     * Subsequent rendering is rotated by the specified radians relative
     * to the previous origin.
     * This is equivalent to calling <code>transform(R)</code>, where R is an
     * <code>AffineTransform</code> represented by the following matrix:
     * <pre>
     *           [   cos(theta)    -sin(theta)    0   ]
     *           [   sin(theta)     cos(theta)    0   ]
     *           [       0              0         1   ]
     * </pre>
     * Rotating with a positive angle theta rotates points on the positive
     * x axis toward the positive y axis.
     *
     * @param theta the angle of rotation in radians
     */
    public void rotate(double theta) {
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.rotate1() invoked\n");
        transform.concatenate(AffineTransform.getRotateInstance(theta));
    }

    /**
     * Concatenates the current <code>Graphics2D</code>
     * <code>Transform</code> with a translated rotation
     * transform.  Subsequent rendering is transformed by a transform
     * which is constructed by translating to the specified location,
     * rotating by the specified radians, and translating back by the same
     * amount as the original translation.  This is equivalent to the
     * following sequence of calls:
     * <pre>
     *           translate(x, y);
     *           rotate(theta);
     *           translate(-x, -y);
     * </pre>
     * Rotating with a positive angle theta rotates points on the positive
     * x axis toward the positive y axis.
     *
     * @param theta the angle of rotation in radians
     * @param x     the x coordinate of the origin of the rotation
     * @param y     the y coordinate of the origin of the rotation
     */
    public void rotate(double theta, double x, double y) {
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.rotate2() invoked\n");
        transform.concatenate(AffineTransform.getRotateInstance(theta, x, y));
    }

    /**
     * Concatenates the current <code>Graphics2D</code>
     * <code>Transform</code> with a scaling transformation
     * Subsequent rendering is resized according to the specified scaling
     * factors relative to the previous scaling.
     * This is equivalent to calling <code>transform(S)</code>, where S is an
     * <code>AffineTransform</code> represented by the following matrix:
     * <pre>
     *           [   sx   0    0   ]
     *           [   0    sy   0   ]
     *           [   0    0    1   ]
     * </pre>
     *
     * @param sx the amount by which X coordinates in subsequent
     *           rendering operations are multiplied relative to previous
     *           rendering operations.
     * @param sy the amount by which Y coordinates in subsequent
     *           rendering operations are multiplied relative to previous
     *           rendering operations.
     */
    public void scale(double sx, double sy) {
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.scale() invoked\n");
        transform.concatenate(AffineTransform.getScaleInstance(sx, sy));
    }

    /**
     * Sets the background color for the <code>Graphics2D</code> context.
     * The background color is used for clearing a region.
     * When a <code>Graphics2D</code> is constructed for a
     * <code>Component</code>, the background color is
     * inherited from the <code>Component</code>. Setting the background color
     * in the <code>Graphics2D</code> context only affects the subsequent
     * <code>clearRect</code> calls and not the background color of the
     * <code>Component</code>.  To change the background
     * of the <code>Component</code>, use appropriate methods of
     * the <code>Component</code>.
     *
     * @param color the background color that isused in
     *              subsequent calls to <code>clearRect</code>
     * @see #getBackground
     * @see java.awt.Graphics#clearRect
     */
    public void setBackground(Color color) {
        this.background = color;
    }

    /**
     * Sets the <code>Composite</code> for the <code>Graphics2D</code> context.
     * The <code>Composite</code> is used in all drawing methods such as
     * <code>drawImage</code>, <code>drawString</code>, <code>draw</code>,
     * and <code>fill</code>.  It specifies how new pixels are to be combined
     * with the existing pixels on the graphics device during the rendering
     * process.
     * <p>If this <code>Graphics2D</code> context is drawing to a
     * <code>Component</code> on the display screen and the
     * <code>Composite</code> is a custom object rather than an
     * instance of the <code>AlphaComposite</code> class, and if
     * there is a security manager, its <code>checkPermission</code>
     * method is called with an <code>AWTPermission("readDisplayPixels")</code>
     * permission.
     *
     * @param comp the <code>Composite</code> object to be used for rendering
     * @throws SecurityException if a custom <code>Composite</code> object is being
     *                           used to render to the screen and a security manager
     *                           is set and its <code>checkPermission</code> method
     *                           does not allow the operation.
     * @see java.awt.Graphics#setXORMode
     * @see java.awt.Graphics#setPaintMode
     * @see #getComposite
     * @see java.awt.AlphaComposite
     * @see SecurityManager#checkPermission
     * @see java.awt.AWTPermission
     */
    public void setComposite(Composite comp) {
        this.composite = comp;
    }

    /**
     * Sets the <code>Paint</code> attribute for the
     * <code>Graphics2D</code> context.  Calling this method
     * with a <code>null</code> <code>Paint</code> object does
     * not have any effect on the current <code>Paint</code> attribute
     * of this <code>Graphics2D</code>.
     *
     * @param paint the <code>Paint</code> object to be used to generate
     *              color during the rendering process, or <code>null</code>
     * @see java.awt.Graphics#setColor
     * @see #getPaint
     * @see java.awt.GradientPaint
     * @see java.awt.TexturePaint
     */
    public void setPaint(Paint paint) {
        if (paint == null)
            return;

        this.paint = paint;
        if (paint instanceof Color) {
            simpleGraphics.setColor((Color) paint);
        }
    }

    /**
     * Sets the value of a single preference for the rendering algorithms.
     * Hint categories include controls for rendering quality and overall
     * time/quality trade-off in the rendering process.  Refer to the
     * <code>RenderingHints</code> class for definitions of some common
     * keys and values.
     *
     * @param hintKey   the key of the hint to be set.
     * @param hintValue the value indicating preferences for the specified
     *                  hint category.
     * @see #getRenderingHint(java.awt.RenderingHints.Key)
     * @see java.awt.RenderingHints
     */
    public void setRenderingHint(RenderingHints.Key hintKey, Object hintValue) {
        renderingHints.put(hintKey, hintValue);
    }

    /**
     * Replaces the values of all preferences for the rendering
     * algorithms with the specified <code>hints</code>.
     * The existing values for all rendering hints are discarded and
     * the new set of known hints and values are initialized from the
     * specified {@link java.util.Map} object.
     * Hint categories include controls for rendering quality and
     * overall time/quality trade-off in the rendering process.
     * Refer to the <code>RenderingHints</code> class for definitions of
     * some common keys and values.
     *
     * @param hints the rendering hints to be set
     * @see #getRenderingHints
     * @see java.awt.RenderingHints
     */
    public void setRenderingHints(Map<?, ?> hints) {
        renderingHints.clear();
        renderingHints.putAll(hints);
    }

    /**
     * Sets the <code>Stroke</code> for the <code>Graphics2D</code> context.
     *
     * @param s the <code>Stroke</code> object to be used to stroke a
     *          <code>Shape</code> during the rendering process
     * @see java.awt.BasicStroke
     * @see #getStroke
     */
    public void setStroke(Stroke s) {
        this.stroke = s;
    }

    /**
     * Overwrites the Transform in the <code>Graphics2D</code> context.
     * WARNING: This method should <b>never</b> be used to apply a new
     * coordinate transform on top of an existing transform because the
     * <code>Graphics2D</code> might already have a transform that is
     * needed for other purposes, such as rendering Swing
     * components or applying a scaling transformation to adjust for the
     * resolution of a printer.
     * <p>To add a coordinate transform, use the
     * <code>transform</code>, <code>rotate</code>, <code>scale</code>,
     * or <code>shear</code> methods.  The <code>setTransform</code>
     * method is intended only for restoring the original
     * <code>Graphics2D</code> transform after rendering, as shown in this
     * example:
     * <pre><blockquote>
     * // Get the current transform
     * AffineTransform saveAT = g2.getTransform();
     * // Perform transformation
     * g2d.transform(...);
     * // Render
     * g2d.draw(...);
     * // Restore original transform
     * g2d.setTransform(saveAT);
     * </blockquote></pre>
     *
     * @param Tx the <code>AffineTransform</code> that was retrieved
     *           from the <code>getTransform</code> method
     * @see #transform
     * @see #getTransform
     * @see java.awt.geom.AffineTransform
     */
    public void setTransform(AffineTransform Tx) {
        //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.setTransform() invoked\n");
        this.transform = new AffineTransform(Tx);
    }

    /**
     * Concatenates the current <code>Graphics2D</code>
     * <code>Transform</code> with a shearing transform.
     * Subsequent renderings are sheared by the specified
     * multiplier relative to the previous position.
     * This is equivalent to calling <code>transform(SH)</code>, where SH
     * is an <code>AffineTransform</code> represented by the following
     * matrix:
     * <pre>
     *           [   1   shx   0   ]
     *           [  shy   1    0   ]
     *           [   0    0    1   ]
     * </pre>
     *
     * @param shx the multiplier by which coordinates are shifted in
     *            the positive X axis direction as a function of their Y coordinate
     * @param shy the multiplier by which coordinates are shifted in
     *            the positive Y axis direction as a function of their X coordinate
     */
    public void shear(double shx, double shy) {
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.shear() invoked\n");
        transform.concatenate(AffineTransform.getShearInstance(shx, shy));
    }

    /**
     * Composes an <code>AffineTransform</code> object with the
     * <code>Transform</code> in this <code>Graphics2D</code> according
     * to the rule last-specified-first-applied.  If the current
     * <code>Transform</code> is Cx, the result of composition
     * with Tx is a new <code>Transform</code> Cx'.  Cx' becomes the
     * current <code>Transform</code> for this <code>Graphics2D</code>.
     * Transforming a point p by the updated <code>Transform</code> Cx' is
     * equivalent to first transforming p by Tx and then transforming
     * the result by the original <code>Transform</code> Cx.  In other
     * words, Cx'(p) = Cx(Tx(p)).  A copy of the Tx is made, if necessary,
     * so further modifications to Tx do not affect rendering.
     *
     * @param Tx the <code>AffineTransform</code> object to be composed with
     *           the current <code>Transform</code>
     * @see #setTransform
     * @see java.awt.geom.AffineTransform
     */
    public void transform(AffineTransform Tx) {
        //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.transform() invoked\n");
        transform.concatenate(Tx);
    }

    /**
     * Concatenates the current
     * <code>Graphics2D</code> <code>Transform</code>
     * with a translation transform.
     * Subsequent rendering is translated by the specified
     * distance relative to the previous position.
     * This is equivalent to calling transform(T), where T is an
     * <code>AffineTransform</code> represented by the following matrix:
     * <pre>
     *           [   1    0    tx  ]
     *           [   0    1    ty  ]
     *           [   0    0    1   ]
     * </pre>
     *
     * @param tx the distance to translate along the x-axis
     * @param ty the distance to translate along the y-axis
     */
    public void translate(double tx, double ty) {
        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.translate() invoked\n");
        transform.concatenate(AffineTransform.getTranslateInstance(tx, ty));
    }

    //Basic Graphics Related Methods

    public Graphics create() {
        return simpleGraphics.create();
    }

    public void translate(int x, int y) {
        // Graphics2D.translate() is in user space: the device-space
        // delta is the current transform's linear part applied to
        // (x, y). Adding the vector to the origin unrotated displaced
        // painting done under rotated transforms (e.g. vertical
        // Synth scroll bar thumbs, which are painted through a 90
        // degree rotation, while horizontal ones were unaffected).
        final double[] m = new double[6];
        transform.getMatrix(m);
        final int dx = (int) Math.round(m[0] * x + m[2] * y);
        final int dy = (int) Math.round(m[1] * x + m[3] * y);
        simpleGraphics.translate(dx, dy);
    }

    public Color getColor() {
        return simpleGraphics.getColor();
    }

    public void setColor(Color c) {
        simpleGraphics.setColor(c);
    }

    public void setPaintMode() {
        simpleGraphics.setPaintMode();
    }

    public void setXORMode(Color c1) {
        simpleGraphics.setXORMode(c1);
    }

    public Font getFont() {
        return simpleGraphics.getFont();
    }

    public void setFont(Font font) {
        simpleGraphics.setFont(font);
    }

    public FontMetrics getFontMetrics(Font f) {
        return simpleGraphics.getFontMetrics(f);
    }

    /**
     * Current user-to-device transform: device coords are
     * {@code translate(origin) o transform(field) o user}. The clip
     * is stored in BasicGraphics in device coordinates (computed at
     * set time from this transform), so it stays correct when later
     * origin/transform changes happen (e.g. a damage clip set in
     * component space must not be re-interpreted in a rotated
     * painter's user space -- that turned vertical scrollbar track
     * damage clips into horizontal strips, leaving stale thumb caps
     * un-erased after scrolling).
     */
    private AffineTransform currentUserToDevice() {
        final AffineTransform t = new AffineTransform();
        t.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
        t.concatenate(transform);
        return t;
    }

    private void setUserClip(Rectangle userRect) {
        if ((userRect.width <= 0) || (userRect.height <= 0)) {
            simpleGraphics.setClipDeviceRect(new Rectangle(0, 0, 0, 0));
            return;
        }
        simpleGraphics.setClipDeviceRect(
                currentUserToDevice().createTransformedShape(userRect).getBounds());
    }

    public Rectangle getClipBounds() {
        final Rectangle device = simpleGraphics.getClipDeviceRect();
        if (device == null) {
            return null;
        }
        try {
            return currentUserToDevice().createInverse()
                    .createTransformedShape(device).getBounds();
        } catch (NoninvertibleTransformException ex) {
            return simpleGraphics.getClipBounds();
        }
    }

    public void clipRect(int x, int y, int width, int height) {
        final Rectangle userRect = new Rectangle(x, y, width, height);
        final Rectangle deviceRect = currentUserToDevice()
                .createTransformedShape(userRect).getBounds();
        final Rectangle current = simpleGraphics.getClipDeviceRect();
        if (current == null) {
            simpleGraphics.setClipDeviceRect(deviceRect);
        } else {
            final Rectangle in = current.intersection(deviceRect);
            if (in.width < 0) {
                in.width = 0;
            }
            if (in.height < 0) {
                in.height = 0;
            }
            simpleGraphics.setClipDeviceRect(in);
        }
    }

    public void setClip(int x, int y, int width, int height) {
        setUserClip(new Rectangle(x, y, width, height));
    }

    public Shape getClip() {
        return getClipBounds();
    }

    public void setClip(Shape clip) {
        if (clip == null) {
            simpleGraphics.setClipDeviceRect(null);
        } else if ((clip instanceof Rectangle) || (clip instanceof Rectangle2D)) {
            setUserClip(clip.getBounds());
        } else {
            simpleGraphics.setClip(clip);
        }
        //todo improve support for Graphics2D
        //clip2D = null;
    }

    public void setPaintClip(List<Rectangle> regions) {
        simpleGraphics.setPaintClip(regions);
    }

    public void copyArea(int x, int y, int width, int height, int dx, int dy) {
        simpleGraphics.copyArea(x, y, width, height, dx, dy);
    }

    public void drawLine(int x1, int y1, int x2, int y2) {
        if (!transform.isIdentity()) {
            rasterizeAndBlend(getStroke().createStrokedShape(
                    new java.awt.geom.Line2D.Double(x1, y1, x2, y2)));
        } else {
            simpleGraphics.drawLine(x1, y1, x2, y2);
        }
    }

    public void fillRect(int x, int y, int width, int height) {
//        if(clip2D == null){
        if ((paint == null || (paint instanceof Color && ((Color) paint).getAlpha() == 255))
                && isCompositeOpaque() && transform.isIdentity()) {
            simpleGraphics.fillRect(x, y, width, height);
        } else {
            AffineTransform dev = new AffineTransform();
            dev.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
            dev.concatenate(transform);
            Rectangle deviceRect = dev.createTransformedShape(
                    new Rectangle(x, y, width, height)).getBounds();

            BufferedImage img = getFillerImage(x, y, width, height, dev);
            //org.jnode.vm.Unsafe.debug("SurfaceGraphics2D - 2\n");
            blendImage(img, deviceRect.x, deviceRect.y, null, getDeviceClipBounds(dev));
        }
/*
todo attempt to fix metal ocean slider painting
(Graphics2D.clip() is used with non-rectangular shape + fillRect() with gradient paint)
        } else {

            AffineTransform af = new AffineTransform();
            af.translate(simpleGraphics.origin.x, simpleGraphics.origin.y);
            if(paint == null){
                org.jnode.vm.Unsafe.debug("SurfaceGraphics2D - 3\n");
                //surface.fill(new Rectangle(x, y, width, height), clip2D, af, simpleGraphics.getColor(),
                // Surface.PAINT_MODE);
                x = x + simpleGraphics.origin.x;
                y = y + simpleGraphics.origin.y;

                org.jnode.vm.Unsafe.debug("SurfaceGraphics2D - 4\n");
                int rgb = simpleGraphics.getColor().getRGB();
                for(int i = 0; i < width; i++){
                    for(int j = 0; j < height; j++){
                        if(clip2D.contains(x + i , y + j)){                            
                            surface.drawPixel(x + i, y + j, rgb, Surface.PAINT_MODE);
                        }
                    }
                }
            } else {

                x = x + simpleGraphics.origin.x;
                y = y + simpleGraphics.origin.y;

                org.jnode.vm.Unsafe.debug("SurfaceGraphics2D - 4\n");
                BufferedImage img = getFillerImage(x, y, width, height);
                for(int i = 0; i < width; i++){
                    for(int j = 0; j < height; j++){
                        if(clip2D.contains(x + i , y + j)){
                            int rgb = img.getRGB(i, j);
                            surface.drawPixel(x + i, y + j, rgb, Surface.PAINT_MODE);
                        }
                    }
                }
            }
        }
        */
    }

    private boolean isCompositeOpaque() {
        if (composite == null) {
            return true;
        }
        if (composite instanceof AlphaComposite) {
            final AlphaComposite ac = (AlphaComposite) composite;
            // Only SrcOver/Src with alpha 1 may take the opaque fast
            // paths; Clear (used to clear painter cache images) and
            // other rules must go through blendImage().
            return (ac.getAlpha() == 1.0f)
                    && ((ac.getRule() == AlphaComposite.SRC_OVER)
                        || (ac.getRule() == AlphaComposite.SRC));
        }
        return false;
    }

    /**
     * Bulk blend path for packed int destinations: blends img over
     * the backing raster of a BufferedImageSurface using direct
     * int[] access instead of per-pixel virtual calls. Returns
     * false if either raster is not a packed int raster (caller
     * then uses the generic per-pixel path).
     */
    /**
     * Effective clip in device coordinates. The stored clip is kept
     * in device coordinates (converted at set time, see setUserClip),
     * so it is returned as-is. Callers must still pass the
     * user-to-device transform only - never a transform that also
     * includes an image-to-user xform (see drawRenderedImageImpl) --
     * the argument is retained for call-site clarity.
     *
     * Returning the stored clip directly regressed hover repaints
     * when the stored clip was origin-only (clips set under an
     * active transform were stored untransformed); storing the
     * clip in device coordinates at set time removes that divergence.
     */
    private Rectangle getDeviceClipBounds(AffineTransform userToDevice) {
        // The stored clip is already in device coordinates (computed
        // at set time from the then-current origin+field; see
        // setUserClip). Re-deriving it from the origin-relative clip
        // under the *current* transform is wrong when the clip was
        // set before a later transform/origin change -- e.g. a
        // vertical scrollbar track damage clip set in component
        // space became a horizontal strip under the Synth transpose
        // painter transform, so track repaints erased only a 15px
        // band and stale thumb caps survived scrolling. The
        // userToDevice argument is retained for call-site clarity
        // (callers must still pass the user-to-device transform
        // only, never an image-to-user xform).
        return simpleGraphics.getClipDeviceRect();
    }

    private boolean blendImageBulk(BufferedImage img, int dx, int dy, Shape clipShape,
                                   boolean premultiplied, float compAlpha, boolean srcRule,
                                   boolean clearRule, Rectangle deviceClip) {
        final Raster sr = img.getRaster();
        if (!(sr.getDataBuffer() instanceof DataBufferInt)
                || !(sr.getSampleModel() instanceof SinglePixelPackedSampleModel)) {
            return false;
        }
        final ColorModel scm = img.getColorModel();
        if (!(scm instanceof DirectColorModel)) {
            return false;
        }
        final boolean screenBulk;
        final int[] dstData;
        final int dstStride;
        final int dstMinX;
        final int dstMinY;
        final int dstMaxX;
        final int dstMaxY;
        final DirectColorModel ddcm;
        if (surface instanceof BufferedImageSurface) {
            final BufferedImageSurface bis = (BufferedImageSurface) surface;
            final WritableRaster dstRaster = bis.getWritableRaster();
            if (!(dstRaster.getDataBuffer() instanceof DataBufferInt)
                    || !(dstRaster.getSampleModel() instanceof SinglePixelPackedSampleModel)
                    || !(bis.getColorModel() instanceof DirectColorModel)) {
                return false;
            }
            screenBulk = false;
            dstData = ((DataBufferInt) dstRaster.getDataBuffer()).getData();
            dstStride = ((SinglePixelPackedSampleModel) dstRaster.getSampleModel()).getScanlineStride();
            dstMinX = dstRaster.getMinX();
            dstMinY = dstRaster.getMinY();
            dstMaxX = dstMinX + dstRaster.getWidth();
            dstMaxY = dstMinY + dstRaster.getHeight();
            ddcm = (DirectColorModel) bis.getColorModel();
        } else if (surface.supportsBulkPixels()) {
            if (!(surface.getColorModel() instanceof DirectColorModel)) {
                return false;
            }
            screenBulk = true;
            dstData = null;
            dstStride = 0;
            dstMinX = 0;
            dstMinY = 0;
            dstMaxX = surface.getWidth();
            dstMaxY = surface.getHeight();
            ddcm = (DirectColorModel) surface.getColorModel();
        } else {
            return false;
        }
        final DirectColorModel sdcm = (DirectColorModel) scm;
        final int sAMask = sdcm.getAlphaMask();
        final int sRMask = sdcm.getRedMask();
        final int sGMask = sdcm.getGreenMask();
        final int sBMask = sdcm.getBlueMask();
        final int sAShift = Integer.numberOfTrailingZeros(sAMask);
        final int sRShift = Integer.numberOfTrailingZeros(sRMask);
        final int sGShift = Integer.numberOfTrailingZeros(sGMask);
        final int sBShift = Integer.numberOfTrailingZeros(sBMask);
        final int dAMask = ddcm.getAlphaMask();
        final int dRMask = ddcm.getRedMask();
        final int dGMask = ddcm.getGreenMask();
        final int dBMask = ddcm.getBlueMask();
        final int dAShift = Integer.numberOfTrailingZeros(dAMask);
        final int dRShift = Integer.numberOfTrailingZeros(dRMask);
        final int dGShift = Integer.numberOfTrailingZeros(dGMask);
        final int dBShift = Integer.numberOfTrailingZeros(dBMask);
        final int[] srcData = ((DataBufferInt) sr.getDataBuffer()).getData();
        final int srcStride = ((SinglePixelPackedSampleModel) sr.getSampleModel()).getScanlineStride();
        final boolean hasPaint = simpleGraphics.hasPaintClip();
        // Bound the iteration by the effective clip intersect destination
        // intersect shape bounds up front: previously every pixel of the
        // full filler image was visited (with per-pixel clip and
        // shape contains checks) even for a 10x10 damage repaint
        // of a large gradient-filled component.
        int effX0 = Math.max(dx, dstMinX);
        int effY0 = Math.max(dy, dstMinY);
        int effX1 = Math.min(dx + img.getWidth(), dstMaxX);
        int effY1 = Math.min(dy + img.getHeight(), dstMaxY);
        if (deviceClip != null) {
            effX0 = Math.max(effX0, deviceClip.x);
            effY0 = Math.max(effY0, deviceClip.y);
            effX1 = Math.min(effX1, deviceClip.x + deviceClip.width);
            effY1 = Math.min(effY1, deviceClip.y + deviceClip.height);
        }
        if (clipShape != null) {
            final Rectangle cb = clipShape.getBounds();
            effX0 = Math.max(effX0, cb.x);
            effY0 = Math.max(effY0, cb.y);
            effX1 = Math.min(effX1, cb.x + cb.width);
            effY1 = Math.min(effY1, cb.y + cb.height);
        }
        if ((effX1 <= effX0) || (effY1 <= effY0)) {
            return true;
        }
        // Whole-rectangle destination fetch (see
        // drawRenderedImageBulk): one bulk read/write for the
        // whole blend instead of synchronized per-row calls.
        int[] destRectData = null;
        Rectangle destRect = null;
        final int destW = effX1 - effX0;
        if (screenBulk && ((long) destW * (effY1 - effY0) <= 262144)) {
            destRect = new Rectangle(effX0, effY0, destW, effY1 - effY0);
            try {
                destRectData = surface.getRGBPixels(destRect);
            } catch (RuntimeException ex) {
                return false;
            }
            if ((destRectData == null) || (destRectData.length < destW * destRect.height)) {
                destRectData = null;
                destRect = null;
            }
        }
        // Scanline spans for the clip shape: flatten once, then
        // per row intersect the scanline with the segments to get
        // the inside span(s). Pixels strictly inside/outside the
        // single span skip the per-pixel contains() ray-cast
        // (Path2D.contains dominated gradient fills of rounded
        // shapes); a 1px boundary zone still tests contains()
        // exactly, so results match the previous per-pixel test.
        float[] segData = null;
        int segCount = 0;
        double[] crossX = null;
        int[] crossD = null;
        if (clipShape != null) {
            try {
                final java.awt.geom.FlatteningPathIterator fit =
                    new java.awt.geom.FlatteningPathIterator(
                        clipShape.getPathIterator(null), 0.25);
                float[] buf = new float[256];
                double curX = 0;
                double curY = 0;
                double startX = 0;
                double startY = 0;
                final double[] pts = new double[6];
                while (!fit.isDone()) {
                    final int type = fit.currentSegment(pts);
                    if (type == java.awt.geom.PathIterator.SEG_MOVETO) {
                        curX = startX = pts[0];
                        curY = startY = pts[1];
                    } else if (type == java.awt.geom.PathIterator.SEG_LINETO) {
                        if (segCount * 4 + 4 > buf.length) {
                            final float[] nb = new float[buf.length * 2];
                            System.arraycopy(buf, 0, nb, 0, buf.length);
                            buf = nb;
                        }
                        final int o = segCount * 4;
                        buf[o] = (float) curX;
                        buf[o + 1] = (float) curY;
                        buf[o + 2] = (float) pts[0];
                        buf[o + 3] = (float) pts[1];
                        segCount++;
                        curX = pts[0];
                        curY = pts[1];
                    } else if (type == java.awt.geom.PathIterator.SEG_CLOSE) {
                        if (segCount * 4 + 4 > buf.length) {
                            final float[] nb = new float[buf.length * 2];
                            System.arraycopy(buf, 0, nb, 0, buf.length);
                            buf = nb;
                        }
                        final int o = segCount * 4;
                        buf[o] = (float) curX;
                        buf[o + 1] = (float) curY;
                        buf[o + 2] = (float) startX;
                        buf[o + 3] = (float) startY;
                        segCount++;
                        curX = startX;
                        curY = startY;
                    }
                    fit.next();
                }
                segData = buf;
                if (segCount > 0) {
                    crossX = new double[segCount];
                    crossD = new int[segCount];
                }
            } catch (RuntimeException ex) {
                segData = null;
                segCount = 0;
                crossX = null;
                crossD = null;
            }
        }
        for (int j = effY0 - dy; j < effY1 - dy; j++) {
            final int py = dy + j;
            final int dstRow = (py - dstMinY) * dstStride - dstMinX;
            final int srcRow = j * srcStride;
            boolean useSpan = false;
            int spanLo = 0;
            int spanHi = 0;
            if (segCount > 0) {
                int nc = 0;
                for (int si = 0; si < segCount; si++) {
                    final int o = si * 4;
                    final double y1 = segData[o + 1];
                    final double y2 = segData[o + 3];
                    final double ymin = (y1 < y2) ? y1 : y2;
                    final double ymax = (y1 < y2) ? y2 : y1;
                    if ((py >= ymin) && (py < ymax)) {
                        crossX[nc] = segData[o] + (py - y1) * (segData[o + 2] - segData[o])
                            / (y2 - y1);
                        crossD[nc] = (y2 > y1) ? 1 : -1;
                        nc++;
                    }
                }
                if (nc > 0) {
                    for (int a = 1; a < nc; a++) {
                        final double vx = crossX[a];
                        final int vd = crossD[a];
                        int b = a - 1;
                        while ((b >= 0) && (crossX[b] > vx)) {
                            crossX[b + 1] = crossX[b];
                            crossD[b + 1] = crossD[b];
                            b--;
                        }
                        crossX[b + 1] = vx;
                        crossD[b + 1] = vd;
                    }
                    int winding = 0;
                    int spans = 0;
                    double spanL = 0;
                    double spanR = 0;
                    double prevX = crossX[0];
                    int idx = 0;
                    while (idx < nc) {
                        final double cx = crossX[idx];
                        int delta = 0;
                        while ((idx < nc) && (crossX[idx] == cx)) {
                            delta += crossD[idx];
                            idx++;
                        }
                        if ((winding != 0) && (cx > prevX)) {
                            spans++;
                            spanL = prevX;
                            spanR = cx;
                        }
                        winding += delta;
                        prevX = cx;
                    }
                    if (spans == 1) {
                        useSpan = true;
                        spanLo = (int) Math.ceil(spanL);
                        spanHi = (int) Math.ceil(spanR);
                    }
                }
            }
            int[] screenRow = null;
            int screenRowX = 0;
            if ((screenBulk) && (destRectData == null)) {
                screenRowX = effX0;
                screenRow = surface.getRGBPixels(new Rectangle(effX0, py, effX1 - effX0, 1));
            }
            for (int i = effX0 - dx; i < effX1 - dx; i++) {
                final int px = dx + i;
                // Destination and device-clip bounds are already
                // folded into effX0/effX1 above; only the paint
                // regions and the exact shape test remain.
                if (hasPaint && !simpleGraphics.paintClipContains(px, py)) {
                    continue;
                }
                if (clipShape != null) {
                    if (useSpan) {
                        if ((px < spanLo - 1) || (px >= spanHi + 1)) {
                            continue;
                        }
                        if (!((px >= spanLo + 1) && (px < spanHi - 1))
                                && !clipShape.contains(px, py)) {
                            continue;
                        }
                    } else if (!clipShape.contains(px, py)) {
                        continue;
                    }
                }
                final int dstIdx = (destRectData != null)
                    ? ((py - effY0) * destW + (px - effX0))
                    : (screenBulk ? (px - screenRowX) : (dstRow + px));
                if (clearRule) {
                    if (destRectData != null) {
                        destRectData[dstIdx] = 0;
                    } else if (screenBulk) {
                        screenRow[dstIdx] = 0;
                    } else {
                        dstData[dstIdx] = 0;
                    }
                    continue;
                }
                final int spix = srcData[srcRow + i];
                final int a255 = (sAMask != 0) ? ((spix & sAMask) >>> sAShift) : 255;
                final int sR = (spix & sRMask) >> sRShift;
                final int sG = (spix & sGMask) >> sGShift;
                final int sB = (spix & sBMask) >> sBShift;
                if ((a255 == 255) && (compAlpha == 1.0f)) {
                    final int outPix = ((255 << dAShift) & dAMask)
                            | ((sR << dRShift) & dRMask)
                            | ((sG << dGShift) & dGMask)
                            | ((sB << dBShift) & dBMask);
                    if (destRectData != null) {
                        destRectData[dstIdx] = outPix;
                    } else if (screenBulk) {
                        screenRow[dstIdx] = outPix;
                    } else {
                        dstData[dstIdx] = outPix;
                    }
                    continue;
                }
                final float sa = (a255 / 255.0f) * compAlpha;
                if (!srcRule && (sa <= 0.0f)) {
                    continue;
                }
                if (sa >= 1.0f) {
                    final int outPix = ((255 << dAShift) & dAMask)
                            | ((sR << dRShift) & dRMask)
                            | ((sG << dGShift) & dGMask)
                            | ((sB << dBShift) & dBMask);
                    if (destRectData != null) {
                        destRectData[dstIdx] = outPix;
                    } else if (screenBulk) {
                        screenRow[dstIdx] = outPix;
                    } else {
                        dstData[dstIdx] = outPix;
                    }
                    continue;
                }
                final int dst = (destRectData != null) ? destRectData[dstIdx]
                    : (screenBulk ? screenRow[dstIdx] : dstData[dstIdx]);
                final int dr = (dRMask != 0) ? ((dst & dRMask) >> dRShift) : 0;
                final int dg = (dGMask != 0) ? ((dst & dGMask) >> dGShift) : 0;
                final int db = (dBMask != 0) ? ((dst & dBMask) >> dBShift) : 0;
                final int dstA = (dAMask != 0) ? ((dst & dAMask) >>> dAShift) : 255;
                final int outR, outG, outB, outA;
                if (premultiplied) {
                    outR = srcRule ? clamp255(sR * compAlpha) : clamp255(sR * compAlpha + dr * (1.0f - sa));
                    outG = srcRule ? clamp255(sG * compAlpha) : clamp255(sG * compAlpha + dg * (1.0f - sa));
                    outB = srcRule ? clamp255(sB * compAlpha) : clamp255(sB * compAlpha + db * (1.0f - sa));
                } else {
                    outR = srcRule ? clamp255(sR * sa) : clamp255(sR * sa + dr * (1.0f - sa));
                    outG = srcRule ? clamp255(sG * sa) : clamp255(sG * sa + dg * (1.0f - sa));
                    outB = srcRule ? clamp255(sB * sa) : clamp255(sB * sa + db * (1.0f - sa));
                }
                outA = srcRule ? clamp255(sa * 255.0f) : clamp255(sa * 255.0f + dstA * (1.0f - sa));
                final int outPix = ((outA << dAShift) & dAMask) | ((outR << dRShift) & dRMask)
                        | ((outG << dGShift) & dGMask) | ((outB << dBShift) & dBMask);
                if (destRectData != null) {
                    destRectData[dstIdx] = outPix;
                } else if (screenBulk) {
                    screenRow[dstIdx] = outPix;
                } else {
                    dstData[dstIdx] = outPix;
                }
            }
            if ((screenBulk) && (destRectData == null) && (screenRow != null)) {
                surface.setRGBPixels(screenRow,
                        new Rectangle(screenRowX, py, screenRow.length, 1));
            }
        }
        if (destRectData != null) {
            surface.setRGBPixels(destRectData, destRect);
        }
        return true;
    }

    /**
     * Blend a filler image over this surface at device position
     * (dx, dy), honoring the current composite (alpha and rule) and
     * clip. If clipShape is non-null, only pixels inside it (device
     * coordinates) are blended. Falls back to an opaque drawImage if
     * the surface cannot read pixels back.
     */
    private void blendImage(BufferedImage img, int dx, int dy, Shape clipShape, Rectangle deviceClip) {
        final ColorModel cm = img.getColorModel();
        final Raster sr = img.getRaster();
        final boolean premultiplied = cm.isAlphaPremultiplied();
        final boolean srcRule;
        final boolean clearRule;
        float compAlpha = 1.0f;
        if (composite instanceof AlphaComposite) {
            final AlphaComposite ac = (AlphaComposite) composite;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == AlphaComposite.SRC);
            clearRule = (ac.getRule() == AlphaComposite.CLEAR);
        } else {
            srcRule = false;
            clearRule = false;
        }
        if (blendImageBulk(img, dx, dy, clipShape, premultiplied, compAlpha, srcRule, clearRule, deviceClip)) {
            return;
        }
        final boolean hasPaint = simpleGraphics.hasPaintClip();
        Object de = null;
        boolean blendFailed = false;
        // Same bounds clamp as the bulk path (see there).
        int effX0 = dx;
        int effY0 = dy;
        int effX1 = dx + img.getWidth();
        int effY1 = dy + img.getHeight();
        if (deviceClip != null) {
            effX0 = Math.max(effX0, deviceClip.x);
            effY0 = Math.max(effY0, deviceClip.y);
            effX1 = Math.min(effX1, deviceClip.x + deviceClip.width);
            effY1 = Math.min(effY1, deviceClip.y + deviceClip.height);
        }
        if (clipShape != null) {
            final Rectangle cb = clipShape.getBounds();
            effX0 = Math.max(effX0, cb.x);
            effY0 = Math.max(effY0, cb.y);
            effX1 = Math.min(effX1, cb.x + cb.width);
            effY1 = Math.min(effY1, cb.y + cb.height);
        }
        if ((effX1 <= effX0) || (effY1 <= effY0)) {
            return;
        }
        outer: for (int j = effY0 - dy; j < effY1 - dy; j++) {
            final int py = dy + j;
            for (int i = effX0 - dx; i < effX1 - dx; i++) {
                final int px = dx + i;
                // clip2D is in device coordinates in this implementation;
                // do not use simpleGraphics.getClipBounds() here, it is
                // in user coordinates and would wrongly skip pixels
                // whenever the transform or origin is not identity.
                if ((deviceClip != null) && !deviceClip.contains(px, py)) {
                    continue;
                }
                if (hasPaint && !simpleGraphics.paintClipContains(px, py)) {
                    continue;
                }
                if ((clipShape != null) && !clipShape.contains(px, py)) {
                    continue;
                }
                if (clearRule) {
                    surface.drawPixel(px, py, 0, Surface.PAINT_MODE);
                    continue;
                }
                de = sr.getDataElements(i, j, de);
                final float sa = (cm.hasAlpha() ? (cm.getAlpha(de) / 255.0f) : 1.0f) * compAlpha;
                if (!srcRule && (sa <= 0.0f)) {
                    continue;
                }
                final int dst;
                try {
                    dst = (sa >= 1.0f) ? 0 : surface.getRGBPixel(px, py);
                } catch (RuntimeException ex) {
                    blendFailed = true;
                    break outer;
                }
                final int srgb = cm.getRed(de);
                final int sgnb = cm.getGreen(de);
                final int sblu = cm.getBlue(de);
                final int dr = (dst >> 16) & 0xff;
                final int dg = (dst >> 8) & 0xff;
                final int db = dst & 0xff;
                final int outR, outG, outB;
                if (premultiplied) {
                    if (srcRule) {
                        outR = clamp255(srgb * compAlpha);
                        outG = clamp255(sgnb * compAlpha);
                        outB = clamp255(sblu * compAlpha);
                    } else {
                        outR = clamp255(srgb * compAlpha + dr * (1.0f - sa));
                        outG = clamp255(sgnb * compAlpha + dg * (1.0f - sa));
                        outB = clamp255(sblu * compAlpha + db * (1.0f - sa));
                    }
                } else {
                    if (srcRule) {
                        outR = clamp255(srgb * sa);
                        outG = clamp255(sgnb * sa);
                        outB = clamp255(sblu * sa);
                    } else {
                        outR = clamp255(srgb * sa + dr * (1.0f - sa));
                        outG = clamp255(sgnb * sa + dg * (1.0f - sa));
                        outB = clamp255(sblu * sa + db * (1.0f - sa));
                    }
                }
                final int dstA = (dst >> 24) & 0xff;
                final int outA = srcRule ? clamp255(sa * 255.0f)
                        : clamp255(sa * 255.0f + dstA * (1.0f - sa));
                surface.drawPixel(px, py, (outA << 24) | (outR << 16) | (outG << 8) | outB,
                        Surface.PAINT_MODE);
            }
        }
        if (blendFailed) {
            drawImage(img, dx, dy, background, null);
        }
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }

    // Filler images for immutable paints (colors/gradients) are
    // deterministic for a given paint value, device bounds and
    // transform, and are only read by blendImage: cache them
    // (bounded LRU) instead of recreating the PaintContext and
    // raster on every fill (title bars, buttons and menus repaint
    // the same gradients constantly). Key building uses a manual
    // digit conversion (see appendLong) rather than String.valueOf
    // int formatting in paint paths.
    private static final java.util.Map<String, BufferedImage> FILLER_CACHE =
            new LinkedHashMap<String, BufferedImage>(16, 0.75f, true) {
                private static final long serialVersionUID = 1L;
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, BufferedImage> eldest) {
                    return size() > 32;
                }
            };

    private static void appendLong(StringBuilder sb, long v) {
        if (v == Long.MIN_VALUE) {
            sb.append("-9223372036854775808");
            return;
        }
        if (v < 0) {
            sb.append('-');
            v = -v;
        }
        char[] buf = new char[20];
        int pos = 20;
        if (v == 0) {
            buf[--pos] = '0';
        }
        while (v > 0) {
            buf[--pos] = (char) ('0' + (v % 10));
            v /= 10;
        }
        sb.append(buf, pos, 20 - pos);
    }

    private static String fillerCacheKey(Paint paint, Rectangle deviceBounds,
                                         AffineTransform t, RenderingHints hints,
                                         ColorModel scm) {
        if ((deviceBounds.width * deviceBounds.height) > 262144) {
            return null;
        }
        final StringBuilder sb = new StringBuilder(96);
        if (paint instanceof Color) {
            sb.append('C');
            appendLong(sb, ((Color) paint).getRGB());
        } else if (paint instanceof GradientPaint) {
            final GradientPaint gp = (GradientPaint) paint;
            sb.append('G');
            appendLong(sb, Double.doubleToLongBits(gp.getPoint1().getX()));
            appendLong(sb, Double.doubleToLongBits(gp.getPoint1().getY()));
            appendLong(sb, Double.doubleToLongBits(gp.getPoint2().getX()));
            appendLong(sb, Double.doubleToLongBits(gp.getPoint2().getY()));
            appendLong(sb, ((Color) gp.getColor1()).getRGB());
            appendLong(sb, ((Color) gp.getColor2()).getRGB());
            appendLong(sb, gp.isCyclic() ? 1 : 0);
        } else if (paint instanceof LinearGradientPaint) {
            final LinearGradientPaint lg = (LinearGradientPaint) paint;
            sb.append('L');
            appendLong(sb, Double.doubleToLongBits(lg.getStartPoint().getX()));
            appendLong(sb, Double.doubleToLongBits(lg.getStartPoint().getY()));
            appendLong(sb, Double.doubleToLongBits(lg.getEndPoint().getX()));
            appendLong(sb, Double.doubleToLongBits(lg.getEndPoint().getY()));
            final float[] fractions = lg.getFractions();
            for (int i = 0; i < fractions.length; i++) {
                appendLong(sb, Float.floatToIntBits(fractions[i]));
            }
            final Color[] colors = lg.getColors();
            for (int i = 0; i < colors.length; i++) {
                appendLong(sb, ((Color) colors[i]).getRGB());
            }
            appendLong(sb, lg.getCycleMethod().ordinal());
            appendLong(sb, System.identityHashCode(lg.getColorSpace()));
        } else {
            return null;
        }
        sb.append('|');
        appendLong(sb, deviceBounds.x);
        appendLong(sb, deviceBounds.y);
        appendLong(sb, deviceBounds.width);
        appendLong(sb, deviceBounds.height);
        sb.append('|');
        appendLong(sb, Double.doubleToLongBits(t.getScaleX()));
        appendLong(sb, Double.doubleToLongBits(t.getShearY()));
        appendLong(sb, Double.doubleToLongBits(t.getShearX()));
        appendLong(sb, Double.doubleToLongBits(t.getScaleY()));
        // No translate in the key: with the user-space rect as
        // the key's bounds (see getFillerImage caller), the
        // raster content depends only on the linear part - the
        // same gradient fill at a different device position
        // reuses the cached filler instead of regenerating it.
        sb.append('|');
        appendLong(sb, hints.hashCode());
        appendLong(sb, System.identityHashCode(scm));
        return sb.toString();
    }

    // Bulk int[] copy between packed rasters (the common
    // PaintContext output): one arraycopy per row/contiguous run
    // instead of per-row get/setDataElements. Returns false when
    // either raster is not a packed int raster.
    private static boolean copyRasterBulk(Raster src, WritableRaster dst, int w, int h) {
        if (!(src.getDataBuffer() instanceof DataBufferInt)
                || !(dst.getDataBuffer() instanceof DataBufferInt)
                || !(src.getSampleModel() instanceof SinglePixelPackedSampleModel)
                || !(dst.getSampleModel() instanceof SinglePixelPackedSampleModel)) {
            return false;
        }
        final int[] srcData = ((DataBufferInt) src.getDataBuffer()).getData();
        final int[] dstData = ((DataBufferInt) dst.getDataBuffer()).getData();
        final int srcStride = ((SinglePixelPackedSampleModel) src.getSampleModel())
            .getScanlineStride();
        final int dstStride = ((SinglePixelPackedSampleModel) dst.getSampleModel())
            .getScanlineStride();
        // Buffer offset 0 for freshly created rasters (as the
        // bulkAccess/blend paths above assume); indexes below
        // are relative to each raster's min coordinate.
        final int srcOff = 0;
        final int dstOff = 0;
        if ((srcOff < 0) || (dstOff < 0)
                || (srcOff + (h - 1) * srcStride + w > srcData.length)
                || (dstOff + (h - 1) * dstStride + w > dstData.length)) {
            return false;
        }
        if ((srcStride == w) && (dstStride == w)) {
            System.arraycopy(srcData, srcOff, dstData, dstOff, w * h);
        } else {
            for (int j = 0; j < h; j++) {
                System.arraycopy(srcData, srcOff + j * srcStride,
                    dstData, dstOff + j * dstStride, w);
            }
        }
        return true;
    }

    private BufferedImage getFillerImage(int userX, int userY, int width, int height,
                                         AffineTransform userToDevice) {
        ColorModel scm = surface.getColorModel();
        // paint is only set via setPaint(); setColor() leaves it null.
        Paint effectivePaint = (paint != null) ? paint : getColor();
        // Sample the paint in user space: create the context with the
        // real user-to-device transform so gradients/textures anchored
        // in user coordinates land where the caller painted them
        // (previously identity made them sample at device coordinates
        // and clamp to their edge colours).
        Rectangle2D userBounds = new Rectangle2D.Double(userX, userY, width, height);
        Rectangle deviceBounds = userToDevice.createTransformedShape(userBounds).getBounds();
        final String fillerKey = fillerCacheKey(effectivePaint,
                new Rectangle(userX, userY, width, height),
                userToDevice, renderingHints, scm);
        if (fillerKey != null) {
            synchronized (FILLER_CACHE) {
                final BufferedImage cached = FILLER_CACHE.get(fillerKey);
                if (cached != null) {
                    return cached;
                }
            }
        }
        // NOTE: bounds passed to createContext are hints/clip for the
        // paint context; this classlib's MultipleGradientPaintContext
        // truncates output when given tight bounds (bottom rows of a
        // gradient went missing), so pass generous bounds and rely on
        // the transform for anchoring (as the original code did).
        PaintContext pc = effectivePaint.createContext(scm, new Rectangle(0, 0, 800, 600),
            new Rectangle2D.Double(0, 0, 800, 600), userToDevice, renderingHints);

        Raster raster = pc.getRaster(deviceBounds.x, deviceBounds.y,
            deviceBounds.width, deviceBounds.height);

        ColorModel cm = pc.getColorModel();
        if (cm == null) {
            cm = scm;
        }

        // Preserve the paint colour model (including alpha) so that
        // translucent paints can be blended by blendImage(); forcing
        // the surface colour model and alpha=0xFF here made every
        // gradient render opaque.
        WritableRaster raster2 = cm.createCompatibleWritableRaster(
                deviceBounds.width, deviceBounds.height);
        if (!copyRasterBulk(raster, raster2, deviceBounds.width, deviceBounds.height)) {
            Object de1 = null;
            for (int j = 0; j < deviceBounds.height; j++) {
                de1 = raster.getDataElements(0, j, deviceBounds.width, 1, de1);
                raster2.setDataElements(0, j, deviceBounds.width, 1, de1);
            }
        }

        final BufferedImage filler = new BufferedImage(cm, raster2,
                cm.isAlphaPremultiplied(), null);
        if (fillerKey != null) {
            synchronized (FILLER_CACHE) {
                FILLER_CACHE.put(fillerKey, filler);
            }
        }
        return filler;
    }

    public void clearRect(int x, int y, int width, int height) {
        simpleGraphics.clearRect(x, y, width, height);
        /*
        Rectangle r = new Rectangle(x, y, width, height);
        simpleGraphics._transform(r);

        if(simpleGraphics.clip != null)
            r = simpleGraphics.clip.intersection(r);

        surface.fillRect(r.x, r.y, r.width, r.height, background.getRGB(), Surface.PAINT_MODE);
        surface.update(r.x, r.y, r.width, r.height);
          */
    }

    public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        draw(new RoundRectangle2D.Float(x, y, width, height, arcWidth, arcHeight));
    }

    public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        fill(new RoundRectangle2D.Float(x, y, width, height, arcWidth, arcHeight));
    }

    public void drawOval(int x, int y, int width, int height) {
        draw(new Ellipse2D.Float(x, y, width, height));
    }

    public void fillOval(int x, int y, int width, int height) {
        fill(new Ellipse2D.Float(x, y, width, height));
    }

    public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        draw(new Arc2D.Float(x, y, width, height, startAngle, arcAngle, Arc2D.OPEN));
    }

    public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        fill(new Arc2D.Float(x, y, width, height, startAngle, arcAngle, Arc2D.OPEN));
    }

    public void drawPolyline(int[] xPoints, int[] yPoints, int nPoints) {
        final GeneralPath path = new GeneralPath(GeneralPath.WIND_NON_ZERO, nPoints * 2);
        path.moveTo(xPoints[0], yPoints[0]);
        for (int i = 1; i < nPoints; i++) {
            path.lineTo(xPoints[i], yPoints[i]);
        }
        draw(path);
    }

    public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) {
        draw(new Polygon(xPoints, yPoints, nPoints));
    }

    public void drawPolygon(Polygon p) {
        draw(p);
    }

    public void fillPolygon(int[] xPoints, int[] yPoints, int nPoints) {
        fill(new Polygon(xPoints, yPoints, nPoints));
    }

    public void fillPolygon(Polygon p) {
        fill(p);
    }

    public void drawString(String str, int x, int y) {
        simpleGraphics.drawString(str, x, y);
    }

    public void drawString(AttributedCharacterIterator iterator, int x, int y) {
        simpleGraphics.drawString(iterator, x, y);
    }

    public boolean drawImage(Image img, int x, int y, ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-1\n");
        if ((img instanceof RenderedImage)
                && ((((RenderedImage) img).getColorModel().getTransparency() != Transparency.OPAQUE)
                    || !transform.isIdentity())) {
            // Translucent source: blend through the sampling path
            // instead of copying RGB opaque (which turns transparent
            // pixels black, e.g. Synth arrow painter cache images).
            // Non-identity transform (e.g. Synth rotated painters):
            // simpleGraphics only applies the origin translation, so
            // route through the transform-aware sampling path too.
            return drawRenderedImageImpl((RenderedImage) img,
                    AffineTransform.getTranslateInstance(x, y));
        }
        return simpleGraphics.drawImage(img, x, y, observer);
    }

    public boolean drawImage(Image img, int x, int y, int width, int height, ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-2\n");
        if ((img instanceof RenderedImage)
                && ((((RenderedImage) img).getColorModel().getTransparency() != Transparency.OPAQUE)
                    || !transform.isIdentity())
                && (img.getWidth(observer) > 0) && (img.getHeight(observer) > 0)) {
            AffineTransform tx = AffineTransform.getTranslateInstance(x, y);
            tx.scale((double) width / (double) img.getWidth(observer),
                    (double) height / (double) img.getHeight(observer));
            return drawRenderedImageImpl((RenderedImage) img, tx);
        }
        return simpleGraphics.drawImage(img, x, y, width, height, observer);
    }

    public boolean drawImage(Image img, int x, int y, Color bgcolor, ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-3\n");
        if ((img instanceof RenderedImage) && !transform.isIdentity() && bgcolor != null) {
            final RenderedImage ri = (RenderedImage) img;
            final SurfaceGraphics2D clone = cloneGraphics();
            if (clone != null) {
                try {
                    clone.setPaint(bgcolor);
                    clone.fillRect(x, y, ri.getWidth(), ri.getHeight());
                    return clone.drawRenderedImageImpl(ri, AffineTransform.getTranslateInstance(x, y));
                } finally {
                    clone.dispose();
                }
            }
        }
        return simpleGraphics.drawImage(img, x, y, bgcolor, observer);
    }

    public boolean drawImage(Image img, int x, int y, int width, int height, Color bgcolor, ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-4\n");
        if ((img instanceof RenderedImage) && !transform.isIdentity() && bgcolor != null
                && (img.getWidth(observer) > 0) && (img.getHeight(observer) > 0)) {
            AffineTransform tx = AffineTransform.getTranslateInstance(x, y);
            tx.scale((double) width / (double) img.getWidth(observer),
                    (double) height / (double) img.getHeight(observer));
            final SurfaceGraphics2D clone = cloneGraphics();
            if (clone != null) {
                try {
                    clone.setPaint(bgcolor);
                    clone.fillRect(x, y, width, height);
                    return clone.drawRenderedImageImpl((RenderedImage) img, tx);
                } finally {
                    clone.dispose();
                }
            }
        }
        return simpleGraphics.drawImage(img, x, y, width, height, bgcolor, observer);
    }

    public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2,
                             ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-5\n");
        // Non-opaque sources must blend even under an identity
        // transform: the simpleGraphics raster-copy path writes
        // transparent pixels as black (visible in MetalBumps title
        // textures and Nimbus painter corners over opaque tiles).
        if ((img instanceof RenderedImage) && (!transform.isIdentity()
                || (((RenderedImage) img).getColorModel().getTransparency() != Transparency.OPAQUE))) {
            if (drawSubImageImpl((RenderedImage) img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, null)) {
                return true;
            }
        }
        return simpleGraphics.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer);
    }

    public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2,
                             Color bgcolor, ImageObserver observer) {
//        org.jnode.vm.Unsafe.debug("SurfaceGraphics2D.drawImage()-6\n");
        if ((img instanceof RenderedImage) && (!transform.isIdentity()
                || (((RenderedImage) img).getColorModel().getTransparency() != Transparency.OPAQUE))) {
            if (drawSubImageImpl((RenderedImage) img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor)) {
                return true;
            }
        }
        return simpleGraphics.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor, observer);
    }

    private SurfaceGraphics2D cloneGraphics() {
        final Graphics g = create();
        return (g instanceof SurfaceGraphics2D) ? (SurfaceGraphics2D) g : null;
    }

    /**
     * Transform-aware subrect blit for non-identity transforms (e.g.
     * Synth rotated painters): maps the source subrect onto the dest
     * rect through the image-to-user xform and restricts drawing to
     * the dest rect (intersected with the current user clip) via a
     * cloned graphics, since drawRenderedImageImpl's bounds come from
     * the full image. Returns false if the subrect is degenerate.
     */
    private boolean drawSubImageImpl(RenderedImage ri, int dx1, int dy1, int dx2, int dy2,
                                     int sx1, int sy1, int sx2, int sy2, Color bgcolor) {
        if ((sx1 == sx2) || (sy1 == sy2) || (dx1 == dx2) || (dy1 == dy2)) {
            return true;
        }
        final double scaleX = (double) (dx2 - dx1) / (double) (sx2 - sx1);
        final double scaleY = (double) (dy2 - dy1) / (double) (sy2 - sy1);
        final AffineTransform xform = new AffineTransform(scaleX, 0, 0, scaleY,
                dx1 - sx1 * scaleX, dy1 - sy1 * scaleY);
        final int destX = Math.min(dx1, dx2);
        final int destY = Math.min(dy1, dy2);
        final int destW = Math.abs(dx2 - dx1);
        final int destH = Math.abs(dy2 - dy1);
        Rectangle clipRect = new Rectangle(destX, destY, destW, destH);
        final Rectangle userClip = getClipBounds();
        if (userClip != null) {
            // getClipBounds() returns the clip in current user space
            // (the stored device clip mapped back through the inverse
            // user-to-device transform), so it can be intersected
            // with the dest rect directly. The clone's setClip below
            // converts this user rect back to device coordinates
            // using the clone's (shared) transform field and origin.
            clipRect = clipRect.intersection(userClip);
            if (clipRect.isEmpty()) {
                return true;
            }
        }
        final SurfaceGraphics2D clone = cloneGraphics();
        if (clone == null) {
            return false;
        }
        try {
            clone.setClip(clipRect.x, clipRect.y, clipRect.width, clipRect.height);
            if (bgcolor != null) {
                clone.setPaint(bgcolor);
                clone.fillRect(destX, destY, destW, destH);
            }
            return clone.drawRenderedImageImpl(ri, xform);
        } finally {
            clone.dispose();
        }
    }

    public void dispose() {
        simpleGraphics.dispose();
    }
}
