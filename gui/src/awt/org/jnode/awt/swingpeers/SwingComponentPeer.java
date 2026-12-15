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

import gnu.classpath.SystemProperties;
import java.awt.AWTEvent;
import java.awt.BufferCapabilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.PaintEvent;
import java.awt.image.ColorModel;
import java.awt.image.ImageObserver;
import java.awt.image.ImageProducer;
import java.awt.image.VolatileImage;
import java.awt.peer.ComponentPeer;
import java.awt.peer.ContainerPeer;
import java.lang.reflect.Method;
import java.security.AccessController;
import java.security.PrivilegedAction;
import org.apache.log4j.Logger;
import org.jnode.awt.GraphicsFactory;
import org.jnode.awt.JNodeGenericPeer;
import org.jnode.awt.JNodeGraphics2D;
import org.jnode.awt.JNodeToolkit;
import org.jnode.awt.util.SurfaceGraphics2D;
import sun.awt.CausedFocusEvent;
import sun.java2d.pipe.Region;

/**
 * Base class for virtual component peers. Satisfies the requirements for AWT
 * peers without actually displaying anything (hence, they are virtual) or by
 * delegating to the parent component, under the assumption is that somewhere up
 * in the hierarchy there is a parent who can produce a display.
 *
 * @author Levente S\u00e1ntha
 */

abstract class SwingComponentPeer<awtT extends Component, swingPeerT extends Component>
    extends JNodeGenericPeer<SwingToolkit, awtT> implements ComponentPeer {

    ///////////////////////////////////////////////////////////////////////////////////////
    // Private
    protected final Logger log = Logger.getLogger(getClass());
    protected final swingPeerT peerComponent;

    /**
     * Initialize this instance.
     *
     * @param toolkit
     * @param target
     */
    public SwingComponentPeer(SwingToolkit toolkit, awtT target, swingPeerT swingPeer) {
        super(toolkit, target);
        this.peerComponent = swingPeer;
        if (!(swingPeer instanceof ISwingPeer)) {
            throw new IllegalArgumentException("peer must implement ISwingPeer");
        }
        SwingToolkit.copyAwtProperties(target, swingPeer);
        setBounds(target.getX(), target.getY(), target.getWidth(),
            target.getHeight());
        // Sync visibility: a component hidden before its peer was
        // created (e.g. the non-current cards of a CardLayout at
        // add time) would otherwise keep a visible peer component
        // that paints over the actually visible card (Swing paints
        // first-added children last, i.e. on top).
        swingPeer.setVisible(target.isVisible());
    }

    public boolean canDetermineObscurity() {
        return false;
    }

    public final int checkImage(Image img, int width, int height, ImageObserver o) {
        return toolkit.checkImage(img, width, height, o);
    }

    public final void coalescePaintEvent(PaintEvent e) {
        //System.err.println( "coalescePaintEvent: " + e );
    }

    // Buffer

    public final void createBuffers(int x, BufferCapabilities bufferCapabilities) {
    }

    public final void destroyBuffers() {
    }

    // Image

    public final Image createImage(ImageProducer producer) {
        return toolkit.createImage(producer);
    }

    public final Image createImage(int width, int height) {
        return toolkit.createCompatibleImage(width, height);
    }

    public final VolatileImage createVolatileImage(int width, int height) {
        return toolkit.createVolatileImage(width, height);
    }

    public final void disable() {
        setEnabled(false);
    }

    public final void enable() {
        setEnabled(true);
    }

    public final void flip(BufferCapabilities.FlipContents flipContents) {
    }

    /**
     * jnode: OpenJDK 7 addition to ComponentPeer. JNode has no partial flip, so
     * the region-aware overload forwards the whole region to the single
     * whole-buffer flip, exactly as java.awt.peer.ComponentPeer documents.
     */
    public final void flip(int x1, int y1, int x2, int y2,
            BufferCapabilities.FlipContents flipContents) {
        flip(flipContents);
    }

    /**
     * jnode: OpenJDK 7 additions to ComponentPeer. JNode has no z-order
     * stacking and no per-peer graphics data, and java.awt.Component.updateZOrder
     * (the caller of setZOrder) is an empty method on this port while
     * setGraphicsConfiguration recreates the peer instead of asking
     * updateGraphicsData - so both are inert here, matching that behaviour.
     */
    public final void setZOrder(ComponentPeer above) {
        //TODO implement it
    }

    public final boolean updateGraphicsData(GraphicsConfiguration gc) {
        return false;
    }

    public final Image getBackBuffer() {
        return null;
    }

    // Color

    public final ColorModel getColorModel() {
        return toolkit.getColorModel();
    }

    // Fonts

    public final FontMetrics getFontMetrics(Font font) {
        return toolkit.getFontMetrics(font);
    }

    private SwingBaseWindow getWindowAncestor() {
        Component component = peerComponent;
        while (component != null && !(component instanceof SwingBaseWindow)) {
            component = component.getParent();
        }
        return (SwingBaseWindow) component;
    }

    public Graphics getGraphics() {
        /*
        final Component parent = targetComponent.getParent();
        if (parent != null) {
            final int x = peerComponent.getX();
            final int y = peerComponent.getY();
            final int width = peerComponent.getWidth();
            final int height = peerComponent.getHeight();
            return parent.getGraphics().create(x, y, width, height);
        } else {
            throw new Error();
        }
        */
        //TODO review this !!!
        final int x = peerComponent.getX();
        final int y = peerComponent.getY();
        final int width = peerComponent.getWidth();
        final int height = peerComponent.getHeight();
        Graphics g = SystemProperties.getProperty("gnu.javax.swing.noGraphics2D") == null ?
            new JNodeGraphics2D(this) : GraphicsFactory.getInstance().createGraphics(this);
        g.translate(x, y);
        g.clipRect(0, 0, width, height);
        if (g instanceof SurfaceGraphics2D) {
            final SwingBaseWindow window = getWindowAncestor();
            if (window != null) {
                ((SurfaceGraphics2D) g).setPaintClip(toolkit.getWindowPaintRegions(window));
            }
        }

        /*
        Throwable t = new Throwable();
        StackTraceElement[] st = t.getStackTrace();
        for(StackTraceElement ste : st){
            if(ste.getClassName().contains("BoxWorld") && ste.getMethodName().equals("changeState")){
                System.out.println("SwingComponent.getGraphics");
                t.printStackTrace(System.out);
                System.out.println("target compoennt: " + targetComponent);
                System.out.println("peer compoennt: " + peerComponent);
            }
        }
        */

        return g;
    }

    public final GraphicsConfiguration getGraphicsConfiguration() {
        return toolkit.getGraphicsConfiguration();
    }

    /**
     * @return The location on screen
     * @see java.awt.peer.ComponentPeer#getLocationOnScreen()
     */
    public Point getLocationOnScreen() {
        Point p = targetComponent.getLocation();
        Container parent = targetComponent.getParent();
        while (parent != null) {
            p.translate(parent.getX(), parent.getY());
            parent = parent.getParent();
        }
        return p;
    }

    public final Dimension getMinimumSize() {
        return peerComponent.getMinimumSize();
    }

    public final Dimension getPreferredSize() {
        final Dimension d = peerComponent.getPreferredSize();
        // Button/Checkbox/Choice delegate preferred sizes
        // undercount their paint needs by a few pixels (focus
        // insets/border the paint subtracts but the preferred
        // computation does not fully add), so components laid
        // out at exactly preferred width ellipsise their text
        // ("Clear" -> "C...", "black" -> "bl..."). Pad slightly.
        final int pad = targetComponent instanceof java.awt.Button
            ? (javax.swing.UIManager.getLookAndFeel()
                instanceof javax.swing.plaf.metal.MetalLookAndFeel ? 20 : 8)
            : targetComponent instanceof java.awt.Checkbox ? 6
            : targetComponent instanceof java.awt.Choice ? 12 : 0;
        if (pad > 0) {
            return new Dimension(d.width + pad, d.height + 2);
        }
        return d;
    }

    // An AWT Canvas target with listeners is painted by its
    // SwingCanvas peer component (see SwingCanvas.paint/update),
    // which runs on every paint of the peer component - peer
    // direct paints here as well as ancestor Swing repaints.
    // Painting the target here too would paint it twice (which
    // would cancel XOR-mode drawing), and listenerless canvases
    // are handled by the legacy paint dispatch as before.

    // Mouse coordinates are in the source component's local
    // space, but the AWT component and its peer component sit at
    // different on-screen origins (accumulated container insets),
    // so forwarding an event across the boundary without
    // translation shifts hit-testing by that delta (list rows
    // off by one, caret positions off, etc.). Translate through
    // SwingUtilities.convertPoint, which uses on-screen locations.
    static AWTEvent translateMouseEvent(
            AWTEvent event, java.awt.Component newSource) {
        if (!(event instanceof java.awt.event.MouseEvent)
                || event instanceof java.awt.event.MouseWheelEvent
                || !(event.getSource() instanceof java.awt.Component)) {
            return event;
        }
        final java.awt.event.MouseEvent me = (java.awt.event.MouseEvent) event;
        try {
            final java.awt.Point p = javax.swing.SwingUtilities.convertPoint(
                (java.awt.Component) me.getSource(), me.getX(), me.getY(), newSource);
            if (p.x == me.getX() && p.y == me.getY() && newSource == me.getSource()) {
                return me;
            }
            return new java.awt.event.MouseEvent(newSource, me.getID(),
                me.getWhen(), me.getModifiers(), p.x, p.y,
                me.getClickCount(), me.isPopupTrigger(), me.getButton());
        } catch (java.awt.IllegalComponentStateException ex) {
            return me;
        }
    }

    /**
     * Response on paint events.
     */
    private void processPaintEvent(PaintEvent event) {
        if (!targetComponent.isVisible() || !peerComponent.isVisible())
            return;
        {
            final Integer postedSeq;
            synchronized (peerPaintPostedSeq) {
                postedSeq = peerPaintPostedSeq.remove(event);
            }
            if (postedSeq != null) {
                final javax.swing.RepaintManager rm =
                    javax.swing.RepaintManager.currentManager(peerComponent);
                if (rm instanceof SwingRepaintManager) {
                    final Rectangle vr = (peerComponent instanceof javax.swing.JComponent)
                        ? ((javax.swing.JComponent) peerComponent).getVisibleRect()
                        : new Rectangle(0, 0, peerComponent.getWidth(), peerComponent.getHeight());
                    if (((SwingRepaintManager) rm).wasPaintedByFlushAfter(
                            peerComponent, vr, postedSeq.intValue())) {
                        return;
                    }
                }
            }
        }
        final Graphics g = peerComponent.getGraphics();
        if (g != null) {
            // Clip to the peer component's own bounds: this path
            // paints the whole component directly to the screen
            // graphics, bypassing the hierarchy clipping the
            // repaint-manager path applies, so without a clip a
            // component whose content is taller than its bounds
            // (e.g. a scrolling list with more rows than fit)
            // paints over whatever is below it.
            g.setClip(0, 0, peerComponent.getWidth(), peerComponent.getHeight());
            // Also intersect with the visible rect (bounds
            // intersected with all ancestors): a peer component
            // that is the view of a scroll pane (list, text
            // area, scroll pane content panel) is sized to its
            // full content, so the bounds clip above still lets
            // the parts below/right of the viewport paint over
            // neighbouring components - e.g. a partially visible
            // label row crossing the scroll pane's bottom
            // border. The visible rect is the bounds for normal
            // components fully contained in their ancestors, so
            // this only affects such scroll views.
            if (peerComponent instanceof javax.swing.JComponent) {
                final Rectangle vr = ((javax.swing.JComponent) peerComponent)
                    .getVisibleRect();
                g.clipRect(vr.x, vr.y, vr.width, vr.height);
            }
            if (event.getID() == PaintEvent.PAINT) {
                if (!(targetComponent instanceof java.awt.Window))
                    peerComponent.paint(g);
                //todo isolates related
                //if(targetComponent instanceof RootPaneContainer) {
                //      JRootPane jRootPane = ((RootPaneContainer) targetComponent).getRootPane();
                //jRootPane.paintImmediately(0,0, jRootPane.getWidth(), jRootPane.getHeight());
                //}
            } else {
                if (!(targetComponent instanceof java.awt.Window))
                    peerComponent.update(g);
                //todo isolates related
                //if(targetComponent instanceof RootPaneContainer)
                //  ((RootPaneContainer) targetComponent).getRootPane().update(g);
                //if(targetComponent instanceof RootPaneContainer) {
                //  JRootPane jRootPane = ((RootPaneContainer) targetComponent).getRootPane();
                //  jRootPane.paintImmediately(0,0, jRootPane.getWidth(), jRootPane.getHeight());
                //}
            }
            g.dispose();
        }
    }

    /**
     * Event handling.
     */
    public final void handleEvent(AWTEvent event) {
        final int id = event.getID();
        switch (id) {
            case PaintEvent.PAINT:
            case PaintEvent.UPDATE: {
                processPaintEvent((PaintEvent) event);
                break;
            }
            default: {
                if (event.getSource() == targetComponent) {
                    event = translateMouseEvent(event, peerComponent);
                    event.setSource(peerComponent);
                }
                if (event.getID() == MouseEvent.MOUSE_ENTERED) {
                    Object source = event.getSource();
                    if (source instanceof Component) {
                        Component comp = (Component) source;
                        Cursor cur = comp.getCursor();
                        if (cur != null) {
                            comp.setCursor(cur);
                        } else {
                            comp.setCursor(Cursor.getDefaultCursor());
                        }
                    }
                }
                if (id == MouseEvent.MOUSE_PRESSED
                        && targetComponent.isFocusable()
                        && !targetComponent.isFocusOwner()) {
                    // A mouse press on a focusable AWT component
                    // transfers AWT focus to it (standard AWT
                    // dispatch behaviour). Our dispatch reaches
                    // the peer component directly, bypassing that
                    // transfer, so do it here - previously only
                    // list/text peers did this explicitly, leaving
                    // button/checkbox clicks unfocused (no AWT
                    // focus owner, no focus indication).
                    targetComponent.requestFocusInWindow();
                }
                ((ISwingPeer<?>) peerComponent).processAWTEvent(event);
                break;
            }
        }
    }

    /**
     * Post a paint event for the AWT component on the event queue.
     */
    // Flush sequence at post time per PaintEvent, for skipping
    // peer paints already covered by a later RM flush (see
    // processPaintEvent).
    private static final java.util.Map<PaintEvent, Integer> peerPaintPostedSeq =
        new java.util.IdentityHashMap<PaintEvent, Integer>();

    protected final void postPaintEvent() {
        if (targetComponent != null) {
            final PaintEvent event = new PaintEvent(targetComponent, PaintEvent.PAINT, targetComponent.getBounds());
            final javax.swing.RepaintManager rm =
                javax.swing.RepaintManager.currentManager(peerComponent);
            if (rm instanceof SwingRepaintManager) {
                synchronized (peerPaintPostedSeq) {
                    peerPaintPostedSeq.put(event,
                        Integer.valueOf(((SwingRepaintManager) rm).getFlushSeq()));
                }
            }
            JNodeToolkit.postToTarget(event, targetComponent);
        }
    }

    public boolean handlesWheelScrolling() {
        return false;
    }

    public final void hide() {
        setVisible(false);
    }

    // Focus

    public final boolean isFocusable() {
        return peerComponent.isFocusable();
    }

    // Obscurity

    public boolean isObscured() {
        return false;
    }

    public final Dimension minimumSize() {
        return peerComponent.getMinimumSize();
    }

    public final void paint(Graphics g) {
        if (!(targetComponent instanceof java.awt.Window)) {
            peerComponent.paint(g);
            // A listener-bearing Canvas target was already painted
            // by SwingCanvas.paint above; painting it again here
            // would double-paint (cancelling XOR-mode drawing).
            if (!(targetComponent instanceof java.awt.Canvas)
                    || !SwingCanvasPeer.canvasHasListeners(
                        (java.awt.Canvas) targetComponent)) {
                targetComponent.paint(g);
            }
        } else
            toolkit.postEvent(new PaintEvent(targetComponent, PaintEvent.PAINT, targetComponent.getBounds()));
    }

    // Deprecated

    public final Dimension preferredSize() {
        return getPreferredSize();
    }

    public final boolean prepareImage(Image img, int width, int height, ImageObserver o) {
        return toolkit.prepareImage(img, width, height, o);
    }

    public final void print(Graphics g) {
        peerComponent.print(g);
    }

    public final void repaint(long tm, int x, int y, int width, int height) {
        //peerComponent.repaint(tm, x, y, width, height);
        //postPaintEvent();
        toolkit.postEvent(new PaintEvent(targetComponent, PaintEvent.UPDATE, targetComponent.getBounds()));
    }

    /**
     * @see java.awt.peer.ComponentPeer#requestFocus()
     */
    public final void requestFocus() {


        peerComponent.requestFocus();
    }

    public final boolean requestFocus(final Component lightweightChild, final boolean temporary,
                                      final boolean focusedWindowChangeAllowed, final long time) {
        return AccessController.doPrivileged(new PrivilegedAction<Boolean>() {
            public Boolean run() {
                try {
                    Method processSynchronousLightweightTransferMethod =
                        KeyboardFocusManager.class.getDeclaredMethod("processSynchronousLightweightTransfer",
                            new Class[]{Component.class, Component.class, Boolean.TYPE, Boolean.TYPE, Long.TYPE});
                    processSynchronousLightweightTransferMethod.setAccessible(true);

                    Object[] params = new Object[]{targetComponent, peerComponent, Boolean.valueOf(temporary),
                        Boolean.valueOf(focusedWindowChangeAllowed), Long.valueOf(time)};
                    return ((Boolean) processSynchronousLightweightTransferMethod.invoke(null, params)).booleanValue();
                } catch (Exception x) {
                    x.printStackTrace();
                    org.jnode.vm.Unsafe.debug("SwingComponentPeer.requestFocus() exception\n");
                    org.jnode.vm.Unsafe.debugStackTrace();
                    return false;
                }
            }
        });
    }

    public boolean requestFocus(final Component lwChild, final boolean temporary,
                                final boolean focusedWindowChangeAllowed, final long time,
                                final CausedFocusEvent.Cause cause) {
        return AccessController.doPrivileged(new PrivilegedAction<Boolean>() {
            public Boolean run() {
                try {
                    Component lightweightChild = lwChild;
                    Method processSynchronousLightweightTransferMethod =
                        KeyboardFocusManager.class.getDeclaredMethod("processSynchronousLightweightTransfer",
                            new Class[]{Component.class, Component.class, Boolean.TYPE, Boolean.TYPE, Long.TYPE});
                    processSynchronousLightweightTransferMethod.setAccessible(true);

                    Object[] params = new Object[]{targetComponent, peerComponent,
                        Boolean.valueOf(temporary), Boolean.valueOf(focusedWindowChangeAllowed), Long.valueOf(time)};
                    @SuppressWarnings("unused")
                    boolean ret =
                        ((Boolean) processSynchronousLightweightTransferMethod.invoke(null, params)).booleanValue();
                    //if(ret)
                    //  return true;

                    if (lightweightChild == null) {
                        lightweightChild = targetComponent;
                    }
                    Component currentOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    if (currentOwner != null && currentOwner.getPeer() == null) {
                        currentOwner = null;
                    }

                    //if (focusLog.isLoggable(Level.FINER)) focusLog.finer("Simulating transfer from " + currentOwner +
                    // " to " + lightweightChild);
                    FocusEvent fg =
                        new CausedFocusEvent(lightweightChild, FocusEvent.FOCUS_GAINED, false, currentOwner, cause);
                    FocusEvent fl = null;
                    if (currentOwner != null) {
                        fl = new CausedFocusEvent(currentOwner, FocusEvent.FOCUS_LOST, false, lightweightChild, cause);
                    }

                    if (fl != null) {
                        postPaintEvent();
                        JNodeToolkit.postToTarget(fl, currentOwner);
                    }
                    JNodeToolkit.postToTarget(fg, (Component) fg.getSource());
                    return true;


                } catch (Exception x) {
                    x.printStackTrace();
                    return false;
                }
            }
        });
    }

    boolean isReshapeInProgress = false;
    private boolean reshapePending;
    private int pendingX;
    private int pendingY;
    private int pendingW;
    private int pendingH;

    public final void reshape(int x, int y, int width, int height) {
        if (isReshapeInProgress) {
            // Coalesce instead of dropping: a layout cascade
            // triggered by our own setBounds re-enters with the
            // final bounds, and dropping them left the peer
            // component stuck at an intermediate cascade size
            // (e.g. on window maximise the Fonts scroll pane
            // peer kept 266x456 while its AWT bounds became
            // 287x280, hiding its bottom border and scroll bar
            // down arrow behind neighbouring components; AWT
            // never re-calls reshape because its own bounds are
            // already final). Apply the latest pending bounds
            // when the outer reshape finishes.
            pendingX = x;
            pendingY = y;
            pendingW = width;
            pendingH = height;
            reshapePending = true;
            return;
        }
        final int oldWidth = peerComponent.getWidth();
        final int oldHeight = peerComponent.getHeight();
        isReshapeInProgress = true;
        try {
            while (true) {
                reshapePending = false;
                peerComponent.setBounds(x, y, width, height);
                // If this component is the view of a JScrollPane wrapper
                // (TextArea/List peers), resize the wrapper with it: the
                // container layout only sets the wrapper's location (and
                // size only when it next validates), so wrapper bounds
                // otherwise lag behind AWT bounds changes.
                final java.awt.Container parent = peerComponent.getParent();
                if (parent instanceof javax.swing.JViewport
                        && ((javax.swing.JViewport) parent).getView() == peerComponent
                        && parent.getParent() != null) {
                    parent.getParent().setBounds(x, y, width, height);
                }
                if (!reshapePending) {
                    break;
                }
                x = pendingX;
                y = pendingY;
                width = pendingW;
                height = pendingH;
            }
        } finally {
            isReshapeInProgress = false;
        }
        fireComponentEvent(oldWidth, width, oldHeight, height);
    }

    public final void setBackground(Color c) {
        peerComponent.setBackground(c);
        postPaintEvent();
    }

    // Bounds

    public final void setBounds(int x, int y, int width, int height) {
        reshape(x, y, width, height);
    }

    final void fireComponentEvent(final int oldWidth, int width, final int oldHeight, int height) {
        if ((oldWidth != width) || (oldHeight != height)) {
            fireComponentEvent(ComponentEvent.COMPONENT_RESIZED);
        } else {
            fireComponentEvent(ComponentEvent.COMPONENT_MOVED);
        }
    }


    /**
     * @see java.awt.peer.ComponentPeer#setCursor(java.awt.Cursor)
     */
    public final void setCursor(Cursor cursor) {
        peerComponent.setCursor(cursor);

    }

    public final void setEnabled(boolean b) {
        peerComponent.setEnabled(b);
    }

    /**
     * @see java.awt.peer.ComponentPeer#setEventMask(long)
     */
    public final void setEventMask(long mask) {
    }

    public final void setFont(Font f) {
        peerComponent.setFont(f);
        postPaintEvent();
    }

    public final void setForeground(Color c) {
        peerComponent.setForeground(c);
        postPaintEvent();
    }

    public void setVisible(boolean b) {
        final boolean wasVisible = peerComponent.isVisible();
        // JComponent.setVisible issues a full-bounds repaint
        // through the RM for the peer component. When the AWT
        // parent is a CardLayout, the sibling card being hidden
        // (and, on show, this card's own peer PaintEvent posted
        // below) paints the same area directly, so that RM
        // repaint is a duplicate full-area paint (measured
        // ~1s at Nimbus speeds on every card switch, visible
        // as draw-flash-draw). Suppress it for CardLayout
        // children only; other visibility changes keep it.
        SwingRepaintManager suppressRm = null;
        boolean inCardLayout = false;
        Container cardAncestor = targetComponent.getParent();
        for (int depth = 0; depth < 3 && cardAncestor != null; depth++) {
            if (cardAncestor.getLayout() instanceof java.awt.CardLayout) {
                inCardLayout = true;
                break;
            }
            cardAncestor = cardAncestor.getParent();
        }
        if (inCardLayout) {
            final javax.swing.RepaintManager rm =
                javax.swing.RepaintManager.currentManager(peerComponent);
            if (rm instanceof SwingRepaintManager) {
                suppressRm = (SwingRepaintManager) rm;
                suppressRm.suppressFullRepaintOf(peerComponent);
                suppressRm.enterCardSwitch();
            }
        }
        try {
            peerComponent.setVisible(b);
        } finally {
            if (suppressRm != null) {
                suppressRm.exitCardSwitch();
                suppressRm.clearSuppressFullRepaintOf(peerComponent);
            }
        }
        if (b && !wasVisible) {
            // Repaint the newly shown component through the peer
            // paint path. The Swing repaint-manager path alone
            // does not reliably paint a component that becomes
            // visible inside an already-showing window (e.g. the
            // incoming card of a CardLayout switch kept showing
            // the previous card's pixels), whereas a PaintEvent
            // paints this component's subtree directly. Only on
            // an actual false->true transition: posting on every
            // setVisible(true) floods the queue during initial
            // show/validate cascades (peer components are created
            // visible, so the initial show is not a transition).
            postPaintEvent();
            postPaintEventsToCanvasDescendants(targetComponent);
        }
    }

    // An ancestor becoming visible does not generate paint events
    // for descendant canvases (only the ancestor's own peer paint
    // runs, which paints the empty Swing peer component), leaving
    // custom Canvas.paint() content blank until an explicit
    // repaint. Post a paint event to each visible Canvas
    // descendant so its paint() runs when an ancestor is shown.
    private void postPaintEventsToCanvasDescendants(Component comp) {
        if (!(comp instanceof java.awt.Container)) {
            return;
        }
        for (Component child : ((java.awt.Container) comp).getComponents()) {
            if (!child.isVisible()) {
                continue;
            }
            if (child instanceof java.awt.Canvas) {
                final java.awt.peer.ComponentPeer p = child.getPeer();
                if (p instanceof SwingComponentPeer) {
                    ((SwingComponentPeer) p).postPaintEvent();
                }
            } else {
                postPaintEventsToCanvasDescendants(child);
            }
        }
    }

    public final void show() {
        setVisible(true);
    }

    // Cursor

    public final void updateCursorImmediately() {

        Cursor cur = targetComponent.getCursor();
//        org.jnode.vm.Unsafe.debug("JNodeToolkit.updateCursor()-2 " + cur +  " for " + targetComponent + "\n");
//        org.jnode.vm.Unsafe.debugStackTrace(100);
        peerComponent.setCursor(cur);
        toolkit.updateCursor(cur);
    }

    /**
     * Posts a component event to the AWT event queue.
     *
     * @param what
     */
    protected final void fireComponentEvent(int what) {
        JNodeToolkit.postToTarget(new ComponentEvent(targetComponent, what), targetComponent);
    }

    public void layout() {
        peerComponent.doLayout();
        targetComponent.doLayout();
    }

    public Rectangle getBounds() {
        return peerComponent.getBounds();
    }

    public void setBounds(int x, int y, int width, int height, int z) {
        setBounds(x, y, width, height);
        //peerComponent.setBounds(x, y, width, height);
    }

    public boolean isReparentSupported() {
        //TODO implement it
        return false;
    }

    public void reparent(ContainerPeer parent) {
        //TODO implement it
    }

    public void applyShape(Region shape) {
        //TODO
    }
}
