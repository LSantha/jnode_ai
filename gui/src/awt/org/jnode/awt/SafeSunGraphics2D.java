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

package org.jnode.awt;

import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.Map;
import org.jnode.awt.image.BufferedImageGraphics2D;

/**
 * Failover wrapper around a classlib SunGraphics2D (see
 * Sun2dGraphics). Two known classlib-side failure classes
 * reach this code as exceptions from painting operations:
 * translucent/XOR/shape-clipped fills die in
 * AlphaPaintPipe's WritableRaster cast, and text dies in
 * the font strike glyph-image path (empty freetype scaler
 * stubs). On the first such failure the wrapper disables
 * the Sun stack globally for the boot (Sun2dGraphics),
 * restores the destination image from a snapshot taken
 * before the failed operation, syncs the graphics state
 * to a default-stack BufferedImageGraphics2D, and retries
 * the operation there - so callers never see Sun2D-internal
 * failures and pixels end up as the default stack paints
 * them. Painting operations snapshot the image only while
 * the Sun delegate is live; after failover the wrapper is
 * a plain pass-through to the fallback.
 */
final class SafeSunGraphics2D extends Graphics2D {

    private Graphics2D delegate;
    private final BufferedImage image;
    private boolean failedOver;

    SafeSunGraphics2D(Graphics2D sun2d, BufferedImage image) {
        this.delegate = sun2d;
        this.image = image;
    }

    private Graphics2D failover(Throwable t) {
        if (!failedOver) {
            failedOver = true;
            Sun2dGraphics.noteFailure(t);
            final Graphics2D fb = new BufferedImageGraphics2D(image);
            syncState(delegate, fb);
            delegate = fb;
        }
        return delegate;
    }

    private static void syncState(Graphics2D from, Graphics2D to) {
        try {
            to.setTransform(from.getTransform());
        } catch (Throwable ignored) {
        }
        try {
            final Shape clip = from.getClip();
            if (clip != null) {
                to.setClip(clip);
            }
        } catch (Throwable ignored) {
        }
        try {
            to.setPaint(from.getPaint());
        } catch (Throwable ignored) {
        }
        try {
            to.setColor(from.getColor());
        } catch (Throwable ignored) {
        }
        try {
            to.setBackground(from.getBackground());
        } catch (Throwable ignored) {
        }
        try {
            to.setComposite(from.getComposite());
        } catch (Throwable ignored) {
        }
        try {
            to.setStroke(from.getStroke());
        } catch (Throwable ignored) {
        }
        try {
            to.setFont(from.getFont());
        } catch (Throwable ignored) {
        }
        try {
            final RenderingHints hints = from.getRenderingHints();
            if (hints != null) {
                to.addRenderingHints(hints);
            }
        } catch (Throwable ignored) {
        }
    }

    private int[] snapshot() {
        if (failedOver) {
            return null;
        }
        try {
            return image.getRGB(0, 0, image.getWidth(), image.getHeight(),
                null, 0, image.getWidth());
        } catch (Throwable t) {
            return null;
        }
    }

    private void restore(int[] snap) {
        if (snap == null) {
            return;
        }
        try {
            image.setRGB(0, 0, image.getWidth(), image.getHeight(),
                snap, 0, image.getWidth());
        } catch (Throwable ignored) {
        }
    }

    // -- creation / disposal ------------------------------------------------

    @Override
    public Graphics2D create() {
        try {
            final Graphics2D child = (Graphics2D) delegate.create();
            final SafeSunGraphics2D w = new SafeSunGraphics2D(child, image);
            w.failedOver = failedOver;
            return w;
        } catch (Throwable t) {
            final Graphics2D child = (Graphics2D) failover(t).create();
            final SafeSunGraphics2D w = new SafeSunGraphics2D(child, image);
            w.failedOver = true;
            return w;
        }
    }

    @Override
    public void dispose() {
        try {
            delegate.dispose();
        } catch (Throwable ignored) {
        }
    }

    // -- plain-delegation getters -------------------------------------------

    @Override
    public Color getColor() {
        return delegate.getColor();
    }

    @Override
    public Font getFont() {
        return delegate.getFont();
    }

    @Override
    public FontMetrics getFontMetrics(Font f) {
        return delegate.getFontMetrics(f);
    }

    @Override
    public Rectangle getClipBounds() {
        return delegate.getClipBounds();
    }

    @Override
    public Shape getClip() {
        return delegate.getClip();
    }

    @Override
    public AffineTransform getTransform() {
        return delegate.getTransform();
    }

    @Override
    public Paint getPaint() {
        return delegate.getPaint();
    }

    @Override
    public Composite getComposite() {
        return delegate.getComposite();
    }

    @Override
    public Color getBackground() {
        return delegate.getBackground();
    }

    @Override
    public Stroke getStroke() {
        return delegate.getStroke();
    }

    @Override
    public Object getRenderingHint(RenderingHints.Key key) {
        return delegate.getRenderingHint(key);
    }

    @Override
    public RenderingHints getRenderingHints() {
        return delegate.getRenderingHints();
    }

    @Override
    public java.awt.font.FontRenderContext getFontRenderContext() {
        return delegate.getFontRenderContext();
    }

    @Override
    public GraphicsConfiguration getDeviceConfiguration() {
        return delegate.getDeviceConfiguration();
    }

    @Override
    public boolean hit(Rectangle rect, Shape s, boolean onStroke) {
        try {
            return delegate.hit(rect, s, onStroke);
        } catch (Throwable t) {
            return failover(t).hit(rect, s, onStroke);
        }
    }

    // -- state operations (failover + retry, no snapshot) --------------------

    @Override
    public void translate(int x, int y) {
        try {
            delegate.translate(x, y);
        } catch (Throwable t) {
            failover(t).translate(x, y);
        }
    }

    @Override
    public void translate(double tx, double ty) {
        try {
            delegate.translate(tx, ty);
        } catch (Throwable t) {
            failover(t).translate(tx, ty);
        }
    }

    @Override
    public void rotate(double theta) {
        try {
            delegate.rotate(theta);
        } catch (Throwable t) {
            failover(t).rotate(theta);
        }
    }

    @Override
    public void rotate(double theta, double x, double y) {
        try {
            delegate.rotate(theta, x, y);
        } catch (Throwable t) {
            failover(t).rotate(theta, x, y);
        }
    }

    @Override
    public void scale(double sx, double sy) {
        try {
            delegate.scale(sx, sy);
        } catch (Throwable t) {
            failover(t).scale(sx, sy);
        }
    }

    @Override
    public void shear(double shx, double shy) {
        try {
            delegate.shear(shx, shy);
        } catch (Throwable t) {
            failover(t).shear(shx, shy);
        }
    }

    @Override
    public void transform(AffineTransform tx) {
        try {
            delegate.transform(tx);
        } catch (Throwable t) {
            failover(t).transform(tx);
        }
    }

    @Override
    public void setTransform(AffineTransform tx) {
        try {
            delegate.setTransform(tx);
        } catch (Throwable t) {
            failover(t).setTransform(tx);
        }
    }

    @Override
    public void setColor(Color c) {
        try {
            delegate.setColor(c);
        } catch (Throwable t) {
            failover(t).setColor(c);
        }
    }

    @Override
    public void setPaint(Paint paint) {
        try {
            delegate.setPaint(paint);
        } catch (Throwable t) {
            failover(t).setPaint(paint);
        }
    }

    @Override
    public void setComposite(Composite comp) {
        try {
            delegate.setComposite(comp);
        } catch (Throwable t) {
            failover(t).setComposite(comp);
        }
    }

    @Override
    public void setBackground(Color color) {
        try {
            delegate.setBackground(color);
        } catch (Throwable t) {
            failover(t).setBackground(color);
        }
    }

    @Override
    public void setPaintMode() {
        try {
            delegate.setPaintMode();
        } catch (Throwable t) {
            failover(t).setPaintMode();
        }
    }

    @Override
    public void setXORMode(Color c1) {
        try {
            delegate.setXORMode(c1);
        } catch (Throwable t) {
            failover(t).setXORMode(c1);
        }
    }

    @Override
    public void setStroke(Stroke s) {
        try {
            delegate.setStroke(s);
        } catch (Throwable t) {
            failover(t).setStroke(s);
        }
    }

    @Override
    public void setFont(Font font) {
        try {
            delegate.setFont(font);
        } catch (Throwable t) {
            failover(t).setFont(font);
        }
    }

    @Override
    public void setRenderingHint(RenderingHints.Key hintKey, Object hintValue) {
        try {
            delegate.setRenderingHint(hintKey, hintValue);
        } catch (Throwable t) {
            failover(t).setRenderingHint(hintKey, hintValue);
        }
    }

    @Override
    public void setRenderingHints(Map<?, ?> hints) {
        try {
            delegate.setRenderingHints(hints);
        } catch (Throwable t) {
            failover(t).setRenderingHints(hints);
        }
    }

    @Override
    public void addRenderingHints(Map<?, ?> hints) {
        try {
            delegate.addRenderingHints(hints);
        } catch (Throwable t) {
            failover(t).addRenderingHints(hints);
        }
    }

    @Override
    public void setClip(Shape clip) {
        try {
            delegate.setClip(clip);
        } catch (Throwable t) {
            failover(t).setClip(clip);
        }
    }

    @Override
    public void setClip(int x, int y, int width, int height) {
        try {
            delegate.setClip(x, y, width, height);
        } catch (Throwable t) {
            failover(t).setClip(x, y, width, height);
        }
    }

    @Override
    public void clipRect(int x, int y, int width, int height) {
        try {
            delegate.clipRect(x, y, width, height);
        } catch (Throwable t) {
            failover(t).clipRect(x, y, width, height);
        }
    }

    @Override
    public void clip(Shape s) {
        try {
            delegate.clip(s);
        } catch (Throwable t) {
            failover(t).clip(s);
        }
    }

    // -- painting operations (snapshot + failover + retry) -------------------

    @Override
    public void draw(Shape s) {
        final int[] snap = snapshot();
        try {
            delegate.draw(s);
        } catch (Throwable t) {
            restore(snap);
            failover(t).draw(s);
        }
    }

    @Override
    public void fill(Shape s) {
        final int[] snap = snapshot();
        try {
            delegate.fill(s);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fill(s);
        }
    }

    @Override
    public void drawString(String str, int x, int y) {
        final int[] snap = snapshot();
        try {
            delegate.drawString(str, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawString(str, x, y);
        }
    }

    @Override
    public void drawString(String str, float x, float y) {
        final int[] snap = snapshot();
        try {
            delegate.drawString(str, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawString(str, x, y);
        }
    }

    @Override
    public void drawString(AttributedCharacterIterator iterator, int x, int y) {
        final int[] snap = snapshot();
        try {
            delegate.drawString(iterator, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawString(iterator, x, y);
        }
    }

    @Override
    public void drawString(AttributedCharacterIterator iterator, float x, float y) {
        final int[] snap = snapshot();
        try {
            delegate.drawString(iterator, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawString(iterator, x, y);
        }
    }

    @Override
    public void drawGlyphVector(GlyphVector g, float x, float y) {
        final int[] snap = snapshot();
        try {
            delegate.drawGlyphVector(g, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawGlyphVector(g, x, y);
        }
    }

    @Override
    public void drawLine(int x1, int y1, int x2, int y2) {
        final int[] snap = snapshot();
        try {
            delegate.drawLine(x1, y1, x2, y2);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawLine(x1, y1, x2, y2);
        }
    }

    @Override
    public void fillRect(int x, int y, int width, int height) {
        final int[] snap = snapshot();
        try {
            delegate.fillRect(x, y, width, height);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fillRect(x, y, width, height);
        }
    }

    @Override
    public void clearRect(int x, int y, int width, int height) {
        final int[] snap = snapshot();
        try {
            delegate.clearRect(x, y, width, height);
        } catch (Throwable t) {
            restore(snap);
            failover(t).clearRect(x, y, width, height);
        }
    }

    @Override
    public void drawRoundRect(int x, int y, int width, int height,
                              int arcWidth, int arcHeight) {
        final int[] snap = snapshot();
        try {
            delegate.drawRoundRect(x, y, width, height, arcWidth, arcHeight);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawRoundRect(x, y, width, height, arcWidth, arcHeight);
        }
    }

    @Override
    public void fillRoundRect(int x, int y, int width, int height,
                              int arcWidth, int arcHeight) {
        final int[] snap = snapshot();
        try {
            delegate.fillRoundRect(x, y, width, height, arcWidth, arcHeight);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fillRoundRect(x, y, width, height, arcWidth, arcHeight);
        }
    }

    @Override
    public void drawOval(int x, int y, int width, int height) {
        final int[] snap = snapshot();
        try {
            delegate.drawOval(x, y, width, height);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawOval(x, y, width, height);
        }
    }

    @Override
    public void fillOval(int x, int y, int width, int height) {
        final int[] snap = snapshot();
        try {
            delegate.fillOval(x, y, width, height);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fillOval(x, y, width, height);
        }
    }

    @Override
    public void drawArc(int x, int y, int width, int height,
                        int startAngle, int arcAngle) {
        final int[] snap = snapshot();
        try {
            delegate.drawArc(x, y, width, height, startAngle, arcAngle);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawArc(x, y, width, height, startAngle, arcAngle);
        }
    }

    @Override
    public void fillArc(int x, int y, int width, int height,
                        int startAngle, int arcAngle) {
        final int[] snap = snapshot();
        try {
            delegate.fillArc(x, y, width, height, startAngle, arcAngle);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fillArc(x, y, width, height, startAngle, arcAngle);
        }
    }

    @Override
    public void drawPolyline(int[] xPoints, int[] yPoints, int nPoints) {
        final int[] snap = snapshot();
        try {
            delegate.drawPolyline(xPoints, yPoints, nPoints);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawPolyline(xPoints, yPoints, nPoints);
        }
    }

    @Override
    public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) {
        final int[] snap = snapshot();
        try {
            delegate.drawPolygon(xPoints, yPoints, nPoints);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawPolygon(xPoints, yPoints, nPoints);
        }
    }

    @Override
    public void fillPolygon(int[] xPoints, int[] yPoints, int nPoints) {
        final int[] snap = snapshot();
        try {
            delegate.fillPolygon(xPoints, yPoints, nPoints);
        } catch (Throwable t) {
            restore(snap);
            failover(t).fillPolygon(xPoints, yPoints, nPoints);
        }
    }

    @Override
    public void copyArea(int x, int y, int width, int height, int dx, int dy) {
        final int[] snap = snapshot();
        try {
            delegate.copyArea(x, y, width, height, dx, dy);
        } catch (Throwable t) {
            restore(snap);
            failover(t).copyArea(x, y, width, height, dx, dy);
        }
    }

    @Override
    public boolean drawImage(Image img, int x, int y, ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, x, y, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, x, y, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, int x, int y, int width, int height,
                             ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, x, y, width, height, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, x, y, width, height, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, int x, int y, Color bgColor,
                             ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, x, y, bgColor, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, x, y, bgColor, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, int x, int y, int width, int height,
                             Color bgColor, ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, x, y, width, height, bgColor, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, x, y, width, height, bgColor, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2,
                             int sx1, int sy1, int sx2, int sy2,
                             ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2,
                             int sx1, int sy1, int sx2, int sy2, Color bgColor,
                             ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2,
                bgColor, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2,
                bgColor, observer);
        }
    }

    @Override
    public boolean drawImage(Image img, AffineTransform xform,
                             ImageObserver observer) {
        final int[] snap = snapshot();
        try {
            return delegate.drawImage(img, xform, observer);
        } catch (Throwable t) {
            restore(snap);
            return failover(t).drawImage(img, xform, observer);
        }
    }

    @Override
    public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) {
        final int[] snap = snapshot();
        try {
            delegate.drawImage(img, op, x, y);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawImage(img, op, x, y);
        }
    }

    @Override
    public void drawRenderedImage(RenderedImage img, AffineTransform xform) {
        final int[] snap = snapshot();
        try {
            delegate.drawRenderedImage(img, xform);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawRenderedImage(img, xform);
        }
    }

    @Override
    public void drawRenderableImage(RenderableImage img, AffineTransform xform) {
        final int[] snap = snapshot();
        try {
            delegate.drawRenderableImage(img, xform);
        } catch (Throwable t) {
            restore(snap);
            failover(t).drawRenderableImage(img, xform);
        }
    }
}
