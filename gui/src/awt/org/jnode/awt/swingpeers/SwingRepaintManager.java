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
 
package org.jnode.awt.swingpeers;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.Map;
import java.util.WeakHashMap;
import javax.swing.JComponent;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import org.apache.log4j.Logger;
import org.jnode.awt.JNodeAwtContext;

/**
 * @author Ewout Prangsma (epr@users.sourceforge.net)
 */
final class SwingRepaintManager extends RepaintManager {

    private static final Logger log = Logger.getLogger(SwingRepaintManager.class);

    /**
     * The AWT context
     */
    private final JNodeAwtContext context;

    /**
     * Should we stop
     */
    private boolean shutdown = false;

    /**
     * The actual dirty region (on awtRoot coordinate space)
     */
    private Rectangle dirtyRegion = new Rectangle(0, 0, 0, 0);

    /**
     * The offscreen buffers, one per painted component.
     * <p/>
     * jnode: RepaintManager keeps a <em>single</em> shared offscreen buffer
     * which is used by every double buffered paint.  A paint that is started
     * while another paint is still running (for example the paint of a
     * heavyweight popup menu, which lives in an AWT window and therefore is
     * not part of the Swing component tree that is painted) stages its
     * content in the top left corner of that shared buffer and copies the
     * result to its final position afterwards.  The staged pixels are left
     * behind in the shared buffer, so the enclosing paint copies them to the
     * screen as well: a ghost copy of the staged content shows up at the
     * wrong screen position (for example a duplicate of the start menu
     * submenu, which was drawn at (0,331) instead of (98,331)).
     * <p/>
     * Giving every component its own buffer keeps the staged content of a
     * nested paint out of the buffer of the enclosing paint.
     */
    private final Map<Component, Image> offscreenBuffers =
        new WeakHashMap<Component, Image>();

    /**
     * Initialize this instance.
     *
     * @param context
     */
    public SwingRepaintManager(JNodeAwtContext context) {
        this.context = context;
    }

    /**
     * Stop this repaint manager.
     */
    final void shutdown() {
        this.shutdown = true;
        log.debug("shutdown");
    }

    /**
     * Dirty regions grouped by the paint root for their subtree:
     * the enclosing internal frame (or the child of the AWT root
     * when the dirty component is not in a frame). Painting from
     * the desktop root for every flush traversed the whole
     * desktop tree (taskbar, all internal frames) even for a
     * 10x10 hover repaint; painting per group does that work
     * only inside the affected frame.
     */
    private final java.util.Map<Component, Rectangle> dirtyByGroup =
        new java.util.LinkedHashMap<Component, Rectangle>();
    private final Object dirtyLock = new Object();

    // One-shot suppression of the full-bounds repaint that
    // JComponent.setVisible issues for a peer component (see
    // SwingComponentPeer.setVisible): the peer PaintEvent path
    // paints the same subtree directly, so the RM repaint is
    // a duplicate full-area paint (measured ~1s at Nimbus
    // speeds on every CardLayout switch).
    private Component suppressFullRepaintOf;

    void suppressFullRepaintOf(Component c) {
        suppressFullRepaintOf = c;
    }

    // Depth of nested CardLayout-child setVisible cascades:
    // full-bounds repaints of peer components issued anywhere
    // inside the cascade are duplicates of the peer PaintEvent
    // paint (and of the sibling card's paint on hide).
    private int cardSwitchDepth;

    void enterCardSwitch() {
        cardSwitchDepth++;
    }

    void exitCardSwitch() {
        cardSwitchDepth--;
    }

    void clearSuppressFullRepaintOf(Component c) {
        if (suppressFullRepaintOf == c) {
            suppressFullRepaintOf = null;
        }
    }

    private static boolean isDescendantOrSelf(Component c, Component ancestor) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p == ancestor) {
                return true;
            }
        }
        return false;
    }

    // Recent flush history for peer-paint deduplication: a peer
    // PaintEvent posted before a flush that already painted the
    // same area (e.g. CardLayout switch: RM flush paints the
    // new card, then the queued peer PaintEvent repaints it
    // again - the visible draw-flash-draw) can be skipped.
    private static final class FlushRect {
        final int seq;
        final Component group;
        final Rectangle rect;
        FlushRect(int seq, Component group, Rectangle rect) {
            this.seq = seq;
            this.group = group;
            this.rect = rect;
        }
    }

    private final java.util.List<FlushRect> flushHistory = new java.util.ArrayList<FlushRect>();
    private int flushSeq;

    int getFlushSeq() {
        synchronized (dirtyLock) {
            return flushSeq;
        }
    }

    private void recordFlush(int seq, Component group, Rectangle rect) {
        synchronized (dirtyLock) {
            flushHistory.add(new FlushRect(seq, group, new Rectangle(rect)));
            while (!flushHistory.isEmpty() && flushHistory.get(0).seq < seq - 3) {
                flushHistory.remove(0);
            }
        }
    }

    boolean wasPaintedByFlushAfter(Component peerComponent, Rectangle visibleRect, int sinceSeq) {
        final JComponent root = context.getAwtRoot();
        if (root == null) {
            return false;
        }
        final Component group = paintGroupOf((Component) peerComponent, root);
        final Rectangle local;
        try {
            local = SwingUtilities.convertRectangle(
                (Component) peerComponent, visibleRect, group);
        } catch (RuntimeException ex) {
            return false;
        }
        synchronized (dirtyLock) {
            for (FlushRect fr : flushHistory) {
                if ((fr.seq > sinceSeq) && (fr.group == group) && fr.rect.contains(local)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Component paintGroupOf(Component component, JComponent root) {
        Component lastJComponent = null;
        Component g = component;
        while (g != null && g != root) {
            if (g instanceof JComponent) {
                lastJComponent = g;
            }
            if (g instanceof javax.swing.JInternalFrame) {
                return g;
            }
            final Component p = g.getParent();
            if (p == null) {
                return (lastJComponent != null) ? lastJComponent : g;
            }
            if (p == root) {
                return g;
            }
            if (p instanceof java.awt.Window) {
                // Foreign top-level window below the desktop root
                // (popups, tooltips, standalone Swing windows):
                // group by the last JComponent below it (its root
                // pane), which paintImmediately can paint directly
                // instead of falling back to a whole-root paint.
                return (lastJComponent != null) ? lastJComponent : g;
            }
            g = p;
        }
        return root;
    }

    /**
     * @see javax.swing.RepaintManager#addDirtyRegion(javax.swing.JComponent, int, int, int, int)
     */
    public void addDirtyRegion(JComponent component, int x, int y, int w, int h) {
        if ((cardSwitchDepth > 0) && (x == 0) && (y == 0)
                && (w == component.getWidth()) && (h == component.getHeight())) {
            super.addDirtyRegion(component, x, y, w, h);
            return;
        }
        if ((suppressFullRepaintOf != null) && (x == 0) && (y == 0)
                && (w == component.getWidth()) && (h == component.getHeight())
                && isDescendantOrSelf(component, suppressFullRepaintOf)) {
            super.addDirtyRegion(component, x, y, w, h);
            return;
        }
        if ((!shutdown) && (w > 0) && (h > 0)) {
            if (!component.isShowing()) {
                // Adds from not-yet/never-showing components
                // (hidden card subtrees during layout cascades)
                // only pollute the flush union/fallback rect and
                // cost a full extra paint; they repaint for real
                // when shown. Keep the upstream table updated.
                super.addDirtyRegion(component, x, y, w, h);
                return;
            }
            checkThread();
            final JComponent root = context.getAwtRoot();
            boolean grouped = false;
            if (root != null) {
                try {
                    final Component group = paintGroupOf(component, root);
                    if (!(group instanceof JComponent)) {
                        throw new IllegalArgumentException("group not paintable");
                    }
                    final Rectangle local = SwingUtilities.convertRectangle(
                        component, new Rectangle(x, y, w, h), group);
                    synchronized (dirtyLock) {
                        Rectangle r = dirtyByGroup.get(group);
                        if (r == null) {
                            dirtyByGroup.put(group, local);
                        } else {
                            r.add(local);
                        }
                    }
                    grouped = true;
                } catch (RuntimeException ex) {
                    // Detached/not-yet-showing component: fall
                    // through to the global root region below.
                }
            }
            if (!grouped) {
                if (root != null) {
                    final Point p = SwingUtilities.convertPoint(component, x, y, root);
                    dirtyRegion.add(p);
                    dirtyRegion.add(p.x + w, p.y + h);
                } else {
                    dirtyRegion.add(x, y);
                    dirtyRegion.add(x + w, y + h);
                }
            }
            super.addDirtyRegion(component, x, y, w, h);
        }
    }

    /**
     * @see javax.swing.RepaintManager#addInvalidComponent(javax.swing.JComponent)
     */
    public void addInvalidComponent(JComponent component) {
        if (!shutdown) {
            checkThread();
            super.addInvalidComponent(component);
        }
    }

    private static int rmSeq;

    /**
     * @see javax.swing.RepaintManager#paintDirtyRegions()
     */
    public void paintDirtyRegions() {
        final int seq = ++rmSeq;
        /* jnode: paint the accumulated dirty region straight through the AWT
           root into the desktop peer's screen graphics, which is what the
           pre-7 JNode repaint manager did. Upstream's implementation paints
           through the offscreen buffers of RepaintManager.getOffscreenBuffer()
           - this port has no native window to blit them through, so those
           buffers end up visible as grey flicker (Tetris board, desktop) while
           the rest of the screen keeps the last painted content. */
        if (!shutdown) {
            final java.util.Map<Component, Rectangle> groups;
            final Rectangle fallback;
            synchronized (dirtyLock) {
                groups = new java.util.LinkedHashMap<Component, Rectangle>(dirtyByGroup);
                dirtyByGroup.clear();
                fallback = new Rectangle(dirtyRegion);
                dirtyRegion.setRect(0, 0, 0, 0);
            }
            synchronized (dirtyLock) {
                flushSeq = seq;
            }
            for (java.util.Map.Entry<Component, Rectangle> e : groups.entrySet()) {
                ((JComponent) e.getKey()).paintImmediately(e.getValue());
                recordFlush(seq, e.getKey(), e.getValue());
            }
            if (!fallback.isEmpty()) {
                final JComponent root = context.getAwtRoot();
                if (root != null) {
                    root.paintImmediately(fallback);
                }
            }
        }
    }

    /**
     * @see javax.swing.RepaintManager#validateInvalidComponents()
     */
    public void validateInvalidComponents() {
        if (!shutdown) {
            super.validateInvalidComponents();
        }
    }

    /**
     * @see javax.swing.RepaintManager#setDoubleBufferingEnabled(boolean)
     */
    public void setDoubleBufferingEnabled(boolean buffer) {
//        log.info("setDoubleBufferingEnabled " + buffer);
        super.setDoubleBufferingEnabled(buffer);
    }

    /**
     * Returns the offscreen buffer to use for the given component.
     * <p/>
     * jnode: unlike the upstream implementation, which hands out one shared
     * buffer for all components, every component gets its own buffer here.
     * See {@link #offscreenBuffers} for why.
     * <p/>
     * The buffer size is capped by {@link #getDoubleBufferMaximumSize()} and
     * only ever grows, just like the upstream implementation; a request that
     * exceeds the maximum simply makes
     * {@link javax.swing.RepaintManager.PaintManager#paintDoubleBuffered} tile
     * the paint over several passes.
     * <p/>
     * Note that these buffers are not reset by
     * {@link javax.swing.RepaintManager#resetDoubleBuffer()} or
     * {@link javax.swing.RepaintManager#clearImages()} - both are package
     * private upstream and therefore cannot be hooked from here.  A component
     * that is removed from the tree and later shown again therefore keeps its
     * old content, which is not a regression: the leftover pixels can only
     * leak into a paint of the very same component, whereas the single shared
     * buffer upstream leaks them into every other component's paint (that leak
     * was the start menu ghost).
     *
     * @see javax.swing.RepaintManager#getOffscreenBuffer(java.awt.Component, int, int)
     */
    @Override
    public Image getOffscreenBuffer(Component c, int proposedWidth, int proposedHeight) {
        if (c == null) {
            return null;
        }
        final Dimension maxSize = getDoubleBufferMaximumSize();
        final int width = Math.max(1, Math.min(proposedWidth, maxSize.width));
        final int height = Math.max(1, Math.min(proposedHeight, maxSize.height));
        synchronized (offscreenBuffers) {
            Image image = offscreenBuffers.get(c);
            if (image == null || image.getWidth(null) < width
                || image.getHeight(null) < height) {
                image = createImage(c, width, height);
                if (image == null) {
                    return null;
                }
                offscreenBuffers.put(c, image);
            }
            return image;
        }
    }

    /**
     * Creates an offscreen image that is compatible with the given component.
     */
    private Image createImage(Component c, int width, int height) {
        Image image = c.createImage(width, height);
        if (image == null) {
            // A component without a peer of its own cannot create an image;
            // use the peer of the AWT root instead.
            final JComponent root = context.getAwtRoot();
            if (root != null && root != c) {
                image = root.createImage(width, height);
            }
        }
        return image;
    }

    private void checkThread() {
        if (!SwingUtilities.isEventDispatchThread()) {
            // log.debug("Wrong Thread: " + Thread.currentThread(), new Exception("Stacktrace"));
        }
    }
}
