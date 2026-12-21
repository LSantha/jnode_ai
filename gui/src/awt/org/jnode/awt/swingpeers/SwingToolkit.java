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

import java.awt.AWTError;
import java.awt.AWTEvent;
import java.awt.Button;
import java.awt.Canvas;
import java.awt.Checkbox;
import java.awt.CheckboxMenuItem;
import java.awt.Choice;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.FileDialog;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Label;
import java.awt.Menu;
import java.awt.MenuBar;
import java.awt.MenuItem;
import java.awt.Panel;
import java.awt.Point;
import java.awt.PopupMenu;
import java.awt.Rectangle;
import java.awt.ScrollPane;
import java.awt.Scrollbar;
import java.awt.Shape;
import java.awt.TextArea;
import java.awt.TextField;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.dnd.DragGestureEvent;
import java.awt.dnd.peer.DragSourceContextPeer;
import java.awt.event.InvocationEvent;
import java.awt.image.BufferedImage;
import java.awt.peer.ButtonPeer;
import java.awt.peer.CanvasPeer;
import java.awt.peer.CheckboxMenuItemPeer;
import java.awt.peer.CheckboxPeer;
import java.awt.peer.ChoicePeer;
import java.awt.peer.ComponentPeer;
import java.awt.peer.DialogPeer;
import java.awt.peer.FileDialogPeer;
import java.awt.peer.FramePeer;
import java.awt.peer.LabelPeer;
import java.awt.peer.LightweightPeer;
import java.awt.peer.ListPeer;
import java.awt.peer.MenuBarPeer;
import java.awt.peer.MenuItemPeer;
import java.awt.peer.MenuPeer;
import java.awt.peer.PanelPeer;
import java.awt.peer.PopupMenuPeer;
import java.awt.peer.ScrollPanePeer;
import java.awt.peer.ScrollbarPeer;
import java.awt.peer.TextAreaPeer;
import java.awt.peer.TextFieldPeer;
import java.awt.peer.WindowPeer;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.security.AccessController;
import java.security.PrivilegedAction;
import javax.swing.JComponent;
import javax.swing.JDesktopPane;
import javax.swing.JInternalFrame;
import javax.swing.JMenuBar;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import org.jnode.awt.JNodeAwtContext;
import org.jnode.awt.JNodeToolkit;
import org.jnode.annotation.SharedStatics;
import sun.awt.AWTAutoShutdown;
import sun.awt.AppContext;
import sun.awt.SunToolkit;

/**
 * AWT toolkit implemented entirely with JFC peers, thus allowing a lightweight
 * simulation of the operating system desktop.
 *
 * @author Levente S\u00e1ntha
 * @author Ewout Prangsma (epr@users.sourceforge.net)
 */
@SharedStatics
public final class SwingToolkit extends JNodeToolkit {

    private static final int MAX_ACTIVATION_WARNINGS = 3;

    private int activationWarningCount;

    /**
     * An empty border
     */
    static final Border EMPTY_BORDER = new EmptyBorder(0, 0, 0, 0);

    /**
     * My repaint manager.  Only valid between onInitialize and onClose
     */
    private RepaintManager repaintManager;

    public static void add(Component component, JComponent peer) {
        final ISwingContainerPeer containerPeer = getContainerPeer(component);
        if (containerPeer != null) {
            containerPeer.addAWTComponent(component, peer);
        }
    }

    /**
     * Copies the generic component properties from the AWT component into the
     * peer.
     *
     * @param awtComponent
     * @param peer
     */
    static void copyAwtProperties(Component awtComponent, Component peer) {
        Color c;
        Font f;
        if ((c = awtComponent.getForeground()) != null) {
            peer.setForeground(c);
        }
        if ((c = awtComponent.getBackground()) != null) {
            peer.setBackground(c);
        }
        if ((f = awtComponent.getFont()) != null) {
            peer.setFont(f);
        }
    }

    @SuppressWarnings("deprecation")
    private static ISwingContainerPeer getContainerPeer(Component component) {
        final Component parent = component.getParent();
        if (parent == null) {
            return null;
        } else {
            final ComponentPeer parentPeer = parent.getPeer();
            if (parentPeer instanceof ISwingContainerPeer) {
                return (ISwingContainerPeer) parentPeer;
            } else {
                return getContainerPeer(parent);
            }
        }
    }

    /**
     * Paint all the lightweight children of the given container.
     *
     * @param awtContainer
     * @param g
     */
    public static void paintLightWeightChildren(Container awtContainer,
                                                Graphics g, int dx, int dy) {
        final Shape oldClip = g.getClip();
        try {
            final Component[] comps = awtContainer.getComponents();
            final int cnt = comps.length;
            for (int i = 0; i < cnt; i++) {
                final Component child = comps[i];
                if (child.isVisible() && child.isLightweight()) {
                    final int x = child.getX() - dx;
                    final int y = child.getY() - dy;
                    final int width = child.getWidth();
                    final int height = child.getHeight();
                    g.setClip(x, y, width, height);
                    g.translate(x, y);
                    try {
                        child.paint(g);
                    } finally {
                        g.translate(-x, -y);
                    }
                }
            }
        } finally {
            g.setClip(oldClip);
        }
    }

    private DesktopFrame desktopFrame;

    /**
     * Initialize this instance.
     */
    public SwingToolkit() {
    }

    // Peers

    public ButtonPeer createButton(Button target) {
        return new SwingButtonPeer(this, target);
    }

    public CanvasPeer createCanvas(Canvas target) {
        // return super.createCanvas( target );
        return new SwingCanvasPeer(this, target);
    }

    public CheckboxPeer createCheckbox(Checkbox target) {
        return new SwingCheckboxPeer(this, target);
    }

    public CheckboxMenuItemPeer createCheckboxMenuItem(
        CheckboxMenuItem target) {
        return new SwingCheckboxMenuItemPeer(this, target);
    }

    public ChoicePeer createChoice(Choice target) {
        return new SwingChoicePeer(this, target);
    }

    public LightweightPeer createComponent(Component target) {
        //todo investigate the idea used in super for applying here
        if (target instanceof Container)
            return new SwingLightweightContainerPeer(this, (Container) target);
        else
            return new SwingLightweightPeer(this, target);
    }

    public DialogPeer createDialog(Dialog target) {
        return new SwingDialogPeer(this, target);
    }

    public DragSourceContextPeer createDragSourceContextPeer(
        DragGestureEvent dge) {
        return null;
    }

    public FileDialogPeer createFileDialog(FileDialog target) {
        return new SwingFileDialogPeer(this, target);
    }

    public FramePeer createFrame(final Frame target) {
        final FramePeer[] ret = new FramePeer[1];

        final Runnable run = new Runnable() {
            public void run() {

                if (!isGuiActive()) {
                    //throw new AWTError("AWT is currently not available");
                    initGui();
                }
                if (target instanceof DesktopFrame) {
                    setTop(target);
                    log.debug("createFrame:desktopFramePeer(" + target + ")");
                    // Only desktop is real frame
                    //return new DesktopFramePeer(SwingToolkit.this, (DesktopFrame) target);
                    synchronized (ret) {
                        ret[0] = new DesktopFramePeer(SwingToolkit.this, (DesktopFrame) target);
                        try {
                            Method method = AWTAutoShutdown.class.getDeclaredMethod("registerPeer",
                                Object.class, Object.class);
                            method.setAccessible(true);
                            method.invoke(AWTAutoShutdown.getInstance(), target, ret[0]);
                        } catch (Exception x) {
                            x.printStackTrace();
                        }
                    }
                } else /*if (target instanceof JFrame) */ {
                    if (!isGuiActive()) {
                        throw new AWTError("Gui is not active");
                    }
                    log.debug("createFrame:normal(" + target + ")");
                    // Other frames are emulated
                    //return new SwingFramePeer(SwingToolkit.this, target);
                    synchronized (ret) {
                        ret[0] = new SwingFramePeer(SwingToolkit.this, target);
                    }
                } /*else {
            if (!isGuiActive()) {
                throw new AWTError("Gui is not active");
            }
            log.debug("createFrame:normal(" + target + ")");
            // Other frames are emulated
            return new SwingJFramePeer(this, target);
        }   */
            }
        };
        AccessController.doPrivileged(new PrivilegedAction<Object>() {
            public Object run() {


                //peer frames should be created in the same app context where the desktop is
                //todo refactor this into a generic inter-appcontext invoke and wait
                AppContext ac = SunToolkit.targetToAppContext(target);
                if (ac != null) {
                    EventQueue eq = (EventQueue) ac.get(sun.awt.AppContext.EVENT_QUEUE_KEY);
                    if (eq != null) {
                        try {
                            Method met = EventQueue.class.getDeclaredMethod("initDispatchThread");
                            met.setAccessible(true);
                            met.invoke(eq);
                        } catch (Exception x) {
                            x.printStackTrace();
                        }
                    }
                }

                // invoke and wait --
                EventQueue eq = getMainEventQueue();

                if (eq == getSystemEventQueueImpl()) {
                    run.run();
                    synchronized (ret) {
                        return ret[0];
                    }
                }

                try {
                    Field field = EventQueue.class.getField("dispatchThread");
                    field.setAccessible(true);
                    Thread edt = (Thread) field.get(eq);
                    if (Thread.currentThread() == edt) {
                        run.run();
                        synchronized (ret) {
                            return ret[0];
                        }
                    }
                } catch (Exception x) {
                    throw new RuntimeException(x);
                }

                class AWTInvocationLock {
                }
                Object lock = new AWTInvocationLock();

                InvocationEvent event = new InvocationEvent(Toolkit.getDefaultToolkit(), run, lock, true);

                try {
                    synchronized (lock) {
                        eq.postEvent(event);
                        lock.wait();
                    }
                } catch (Exception x) {
                    throw new RuntimeException(x);
                }

                Throwable eventThrowable = event.getThrowable();
                if (eventThrowable != null) {
                    throw new RuntimeException(eventThrowable);
                }

                 // --invoke and wait


                return null;
            }
        });



        synchronized (ret) {
            return ret[0];
        }
    }

    public LabelPeer createLabel(Label target) {
        return new SwingLabelPeer(this, target);
    }

    public ListPeer createList(java.awt.List target) {
        return new SwingListPeer(this, target);
    }

    public MenuPeer createMenu(Menu target) {
        return new SwingMenuPeer(this, target);
    }

    public MenuBarPeer createMenuBar(MenuBar target) {
        return new SwingMenuBarPeer(this, target);
    }

    public MenuItemPeer createMenuItem(MenuItem target) {
        return new SwingMenuItemPeer(this, target);
    }

    public PanelPeer createPanel(Panel target) {
        return new SwingPanelPeer(this, target);
    }

    public PopupMenuPeer createPopupMenu(PopupMenu target) {
        return new SwingPopupMenuPeer(this, target);
    }

    public ScrollbarPeer createScrollbar(Scrollbar target) {
        return new SwingScrollbarPeer(this, target);
    }

    public ScrollPanePeer createScrollPane(ScrollPane target) {
        return new SwingScrollPanePeer(this, target);
    }

    public TextAreaPeer createTextArea(TextArea target) {
        return new SwingTextAreaPeer(this, target);
    }

    public TextFieldPeer createTextField(TextField target) {
        return new SwingTextFieldPeer(this, target);
    }

    public WindowPeer createWindow(Window target) {
        return new SwingWindowPeer(this, target);
    }

    public JNodeAwtContext getAwtContext() {
        return desktopFrame;
    }

    List<Rectangle> getWindowPaintRegions(JInternalFrame source) {
        if (source == null) {
            return null;
        }
        // SwingWindow popups (menus/submenus) need occlusion regions
        // too: a parent popup repainted via RepaintManager while its
        // child submenu is open above it otherwise paints over the
        // child's overlap strip (flicker; hovering the child repaints
        // it back). Unlike regular frames, popups are NOT clipped to
        // the desktop work area: stacking is taskbar < start button <
        // menu, so a menu legitimately paints over the taskbar top
        // border. Only frames above the source occlude it.
        final boolean popup = source instanceof SwingWindow;
        final JDesktopPane desktop = source.getDesktopPane();
        if (desktop == null) {
            return null;
        }
        final int sourceZ = desktop.getComponentZOrder(source);
        if (sourceZ < 0) {
            return null;
        }
        final List<Rectangle> occlusions = new ArrayList<Rectangle>();
        final JInternalFrame[] frames = desktop.getAllFrames();
        for (JInternalFrame frame : frames) {
            if (frame == source || !frame.isVisible() || frame.isIcon()) {
                continue;
            }
            final int frameZ = desktop.getComponentZOrder(frame);
            if (frameZ >= 0 && frameZ < sourceZ) {
                occlusions.add(frame.getBounds());
            }
        }
        Rectangle sourceBounds = new Rectangle(source.getX(), source.getY(), source.getWidth(),
            source.getHeight());
        if (!popup) {
            sourceBounds = sourceBounds.intersection(new Rectangle(0, 0, desktop.getWidth(),
                desktop.getHeight()));
            if (sourceBounds.isEmpty()) {
                return new ArrayList<Rectangle>();
            }
        }
        if (occlusions.isEmpty()) {
            final Rectangle fullBounds = new Rectangle(source.getX(), source.getY(),
                source.getWidth(), source.getHeight());
            if (popup || sourceBounds.equals(fullBounds)) {
                return null;
            }
            final List<Rectangle> clipped = new ArrayList<Rectangle>();
            clipped.add(sourceBounds);
            return clipped;
        }
        List<Rectangle> regions = new ArrayList<Rectangle>();
        regions.add(sourceBounds);
        for (Rectangle occlusion : occlusions) {
            final List<Rectangle> remaining = new ArrayList<Rectangle>();
            for (Rectangle region : regions) {
                subtract(region, occlusion, remaining);
            }
            regions = remaining;
        }
        return regions;
    }

    /**
     * Paint regions for graphics of the desktop frame itself
     * (taskbar, desktop background and other lightweight desktop
     * components): the full screen minus the bounds of visible
     * popup (SwingWindow) frames. Direct RepaintManager repaints
     * of desktop-frame components (e.g. the start button when a
     * menu opens) must not paint over an open menu that lies above
     * the taskbar; the desktop pass clears these regions and
     * repaints the popups on top afterwards instead. Returns null
     * when no popup is showing.
     */
    List<Rectangle> getDesktopFramePaintRegions() {
        final JNodeAwtContext ctx = getAwtContext();
        if (ctx == null) {
            return null;
        }
        final JDesktopPane desktop = ctx.getDesktop();
        if (desktop == null) {
            return null;
        }
        List<Rectangle> regions = null;
        for (JInternalFrame frame : desktop.getAllFrames()) {
            if (!(frame instanceof SwingWindow) || !frame.isVisible()
                    || frame.isIcon()) {
                continue;
            }
            if (regions == null) {
                final Dimension ss = getScreenSize();
                regions = new ArrayList<Rectangle>();
                regions.add(new Rectangle(0, 0, ss.width, ss.height));
            }
            final List<Rectangle> remaining = new ArrayList<Rectangle>();
            for (Rectangle region : regions) {
                subtract(region, frame.getBounds(), remaining);
            }
            regions = remaining;
            if (regions.isEmpty()) {
                break;
            }
        }
        return regions;
    }

    private static void subtract(Rectangle region, Rectangle occlusion,
            List<Rectangle> result) {
        if (!region.intersects(occlusion)) {
            result.add(region);
            return;
        }
        final int left = Math.max(region.x, occlusion.x);
        final int right = Math.min(region.x + region.width, occlusion.x + occlusion.width);
        final int top = Math.max(region.y, occlusion.y);
        final int bottom = Math.min(region.y + region.height, occlusion.y + occlusion.height);
        if (top > region.y) {
            result.add(new Rectangle(region.x, region.y, region.width, top - region.y));
        }
        if (bottom < region.y + region.height) {
            result.add(new Rectangle(region.x, bottom, region.width,
                region.y + region.height - bottom));
        }
        if (left > region.x) {
            result.add(new Rectangle(region.x, top, left - region.x, bottom - top));
        }
        if (right < region.x + region.width) {
            result.add(new Rectangle(right, top, region.x + region.width - right, bottom - top));
        }
    }

    /**
     * @see org.jnode.awt.JNodeToolkit#refresh()
     */
    protected void refresh() {
        log.info("Refresh");
        final JNodeAwtContext ctx = getAwtContext();
        if (ctx == null) {
            log.info("Refresh: no AWT context");
            return;
        }
        final Container root = ctx.getAwtRoot();
        if (root != null) {
            root.repaint();
        } else {
            log.info("Refresh: no AWT root");
        }
    }

    public Component getTopComponentAt(int x, int y) {
        if (desktopFrame == null) {
            //no AWT yet, drop the event
            return null;
        }
        Component comp = desktopFrame.getComponentAt(x, y);
        if (comp instanceof SwingBaseWindow) {
            SwingBaseWindow<?, ?> base = (SwingBaseWindow<?, ?>) comp;
            if (base.isShowing()) {
                Window w = base.getAWTComponent();
                if (w instanceof Frame) {
                    MenuBar mb = ((Frame) w).getMenuBar();
                    if (mb != null) {
                        JMenuBar jmb = ((SwingMenuBarPeer) mb.getPeer()).jComponent;
                        Point p = new Point(x, y);
                        SwingUtilities.convertPointFromScreen(p, jmb);
                        comp = SwingUtilities.getDeepestComponentAt(jmb, p.x, p.y);
                        if (comp != null && (comp != jmb || jmb.contains(p.x, p.y))) {
                            return comp;
                        }
                    }
                }
                Point p = new Point(x, y);
                SwingUtilities.convertPointFromScreen(p, w);
                comp = SwingUtilities.getDeepestComponentAt(w, p.x, p.y);
                if (comp == w) {
                    p = new Point(x, y);
                    SwingUtilities.convertPointFromScreen(p, base);
                    comp = SwingUtilities.getDeepestComponentAt(base, p.x, p.y);
                } else if (comp != null) {
                    comp = deepestInScroller(comp, x, y);
                }
            }
        } else {
            comp = super.getTopComponentAt(x, y);
            if (comp instanceof SwingWindow) {
                // findComponentAt stopped at the popup window
                // itself (its peer-container descent misses the
                // items when the peer reports insets the AWT
                // coordinate conversion does not expect, e.g.
                // after a look & feel switch): descend manually
                // with the point relative to the window's screen
                // origin. The ancestor search below starts at the
                // parent, so it would never find this window.
                final Point loc = comp.getLocationOnScreen();
                final int qx = x - loc.x;
                final int qy = y - loc.y;
                if (qx >= 0 && qy >= 0 && qx < comp.getWidth() && qy < comp.getHeight()) {
                    Component c = ((SwingWindow) comp).getAWTComponent().findComponentAt(qx, qy);
                    if (c != null) {
                        comp = c;
                    }
                }
            }
            SwingBaseWindow<?, ?> window = (SwingBaseWindow<?, ?>) SwingUtilities.
                getAncestorOfClass(SwingBaseWindow.class, comp);
            if (window != null) {
              if (window instanceof SwingWindow) {
                // Popup window (menu/tooltip): descend into its
                // contents with the point relative to the window's
                // unadjusted bounds. The inset-adjusted rect used
                // for regular frames below wrongly excludes points
                // near the top of the popup whenever the peer
                // reports non-zero insets (e.g. after a look & feel
                // switch installs a titled internal-frame border):
                // the press then landed on the popup window itself
                // instead of the menu item, so menu actions never
                // fired after an L&F switch.
                final Rectangle wr = window.getBounds();
                if (wr.contains(x, y)) {
                    Component c = window.getAWTComponent().findComponentAt(x - wr.x, y - wr.y);
                    if (c != null) {
                        comp = c;
                    }
                }
              } else {
                Rectangle r = window.getBounds();
                Insets ins = window.getSwingPeer().getInsets();
                r.x = r.x + ins.left;
                r.y = r.y + ins.top;
                r.width = r.width - ins.left - ins.right;
                r.height = r.height - ins.top - ins.bottom;
                if (r.contains(x, y)) {
                    Component c = window.getAWTComponent().findComponentAt(x - r.x + ins.left, y - r.y + ins.top);
                    if (c != null) {
                        comp = c;
                    }
                }
              }
            }
            if (comp != null) {
                comp = deepestInScroller(comp, x, y);
            }
        }
        return comp;
    }

    // The AWT-side searches cannot see Swing-only components
    // inside a wrapper peer (e.g. the scroll bars of the
    // JScrollPane wrapping a List/TextArea peer): presses there
    // landed on the wrapped component instead (scrollbar drags
    // became row drag-selections). When the found component's
    // peer is a JScrollPane view, descend into the wrapper and
    // return the deeper Swing component actually hit.
    private static Component deepestInScroller(Component comp, int x, int y) {
        if (!(comp.getPeer() instanceof SwingComponentPeer)) {
            return comp;
        }
        final javax.swing.JComponent peerComp =
            (javax.swing.JComponent) ((SwingComponentPeer<?, ?>) comp.getPeer()).peerComponent;
        javax.swing.JScrollPane scroller = null;
        if (peerComp instanceof javax.swing.JScrollPane) {
            scroller = (javax.swing.JScrollPane) peerComp;
        } else if (peerComp.getParent() instanceof javax.swing.JViewport
                && ((javax.swing.JViewport) peerComp.getParent()).getView() == peerComp
                && peerComp.getParent().getParent() instanceof javax.swing.JScrollPane) {
            scroller = (javax.swing.JScrollPane) peerComp.getParent().getParent();
        }
        if (scroller == null) {
            // The found component can also be content *inside* a
            // scroll pane's viewport whose AWT bounds underlap the
            // bar strip (content wider/taller than the viewport,
            // e.g. a 28pt label wider than the pane): hit-testing
            // lands on the content, the visible Swing bar never
            // sees clicks/drags (wheel still works, it retargets
            // by ancestor). Find the enclosing ScrollPane peer and
            // retarget only when the deepest Swing component at
            // the point is (inside) its scroll bar.
            for (Component c = comp; c != null && !(c instanceof java.awt.Window);
                 c = c.getParent()) {
                if (c instanceof ScrollPane
                        && c.getPeer() instanceof SwingComponentPeer) {
                    final javax.swing.JComponent pc =
                        (javax.swing.JComponent) ((SwingComponentPeer<?, ?>) c.getPeer()).peerComponent;
                    if (pc instanceof javax.swing.JScrollPane) {
                        scroller = (javax.swing.JScrollPane) pc;
                    }
                    break;
                }
            }
            if (scroller != null) {
                final Point p3 = new Point(x, y);
                SwingUtilities.convertPointFromScreen(p3, scroller);
                Component deep = SwingUtilities.getDeepestComponentAt(scroller, p3.x, p3.y);
                for (Component d = deep; d != null && d != scroller; d = d.getParent()) {
                    if (d instanceof javax.swing.JScrollBar) {
                        return d;
                    }
                }
            }
            return comp;
        }
        final Point p2 = new Point(x, y);
        SwingUtilities.convertPointFromScreen(p2, scroller);
        final Component deep =
            SwingUtilities.getDeepestComponentAt(scroller, p2.x, p2.y);
        return (deep != null && deep != scroller) ? deep : comp;
    }

    public void activateWindow(Component comp) {
        if (comp == null) return;

        Window w = SwingUtilities.getWindowAncestor(comp);
        if (w == null) return;

        WindowPeer p = (WindowPeer) w.getPeer();
        if (p instanceof SwingBaseWindowPeer) {
            JInternalFrame f = (JInternalFrame) ((SwingBaseWindowPeer<?, ?>) p).peerComponent;
            if (f.isShowing() && !f.isSelected()) {
                try {
                    f.setSelected(true);
                    activationWarningCount = 0;
                } catch (PropertyVetoException e) {
                    if (log.isDebugEnabled()) {
                        log.debug("Internal frame refused selection", e);
                    }
                } catch (RuntimeException e) {
                    if (activationWarningCount < MAX_ACTIVATION_WARNINGS) {
                        activationWarningCount++;
                        log.warn("Unable to activate internal frame", e);
                    } else if (activationWarningCount == MAX_ACTIVATION_WARNINGS) {
                        activationWarningCount++;
                        log.warn("Further internal-frame activation failures suppressed", e);
                    } else if (log.isDebugEnabled()) {
                        log.debug("Internal-frame activation failure suppressed", e);
                    }
                }
            }
        }
    }

    /**
     * @see org.jnode.awt.JNodeToolkit#onClose()
     */
    protected void onClose() {
        log.debug("onClose");
        // Stop the repaint manager
        if (repaintManager != null) {
            //repaintManager.shutdown();
            repaintManager = null;
        }

        // sometime when the start of wat has failed, desktopFrame can be null
        // so, we must check it is not null
        if (desktopFrame != null) {
            // Close the desktop
            desktopFrame.dispose();
            desktopFrame = null;
        }
    }

    // /////////////////////////////////////////////////////////////////////////////////////
    // Private

    final void onDisposeFrame(SwingBaseWindowPeer<?, ?> windowPeer) {
        // Nothing to do
    }

    /**
     * @see org.jnode.awt.JNodeToolkit#onInitialize()
     */
    protected void onInitialize() {
        log.debug("onInitialize");

        // Set the repaint manager
        RepaintManager.setCurrentManager(repaintManager = new SwingRepaintManager(new JNodeAwtContext() {
            public JComponent getAwtRoot() {
                final JNodeAwtContext ctx = getAwtContext();
                return (ctx == null) ? null : ctx.getAwtRoot();
            }

            public JDesktopPane getDesktop() {
                final JNodeAwtContext ctx = getAwtContext();
                return (ctx == null) ? null : ctx.getDesktop();
            }

            public void adjustDesktopSize(int width, int height) {
                getAwtContext().adjustDesktopSize(width, height);
            }

            public void setBackgroundImage(BufferedImage img) {
                getAwtContext().setBackgroundImage(img);
            }

            public Component getTopLevelRootComponent() {
                final JNodeAwtContext ctx = getAwtContext();
                return (ctx == null) ? null : ctx.getTopLevelRootComponent();
            }
        }));

        boolean nimbusInstalled = false;
        try {
            UIManager.setLookAndFeel(new NimbusLookAndFeel());
            nimbusInstalled = true;
        } catch (Throwable x) {
            log.warn("Nimbus Look And Feel not found, falling back to Metal: ", x);
        }
        if (nimbusInstalled) {
          try {
            // The Nimbus DesktopPane background painter fills the whole
            // desktop with expensive gradients on every repaint (and
            // its translucent colours render opaque on JNode); remove
            // it so the desktop uses the solid background colour.
            // NimbusStyle reads from the look & feel's own defaults
            // table (getDefaultsForPrefix), not UIManager's shared one.
            javax.swing.LookAndFeel laf = UIManager.getLookAndFeel();
            if (laf instanceof NimbusLookAndFeel) {
                ((NimbusLookAndFeel) laf).getDefaults()
                    .put("DesktopPane[Enabled].backgroundPainter", null);
            }
            UIManager.getDefaults().put("DesktopPane[Enabled].backgroundPainter", null);
            // Force evaluation of the Nimbus palette derived colours
            // now, so first paints (e.g. the start menu on first hover)
            // do not flash dark while they are lazily computed.
            final String[] paletteKeys = {"text", "control", "nimbusBase", "nimbusBlueGrey",
                "nimbusOrange", "nimbusGreen", "nimbusRed", "nimbusBorder", "nimbusSelection",
                "nimbusInfoBlue", "nimbusAlertYellow", "nimbusFocus", "nimbusSelectedText",
                "nimbusSelectionBackground", "nimbusDisabledText", "nimbusLightBackground",
                "infoText", "info", "menuText", "menu", "scrollbar", "controlText",
                "controlHighlight", "controlLHighlight", "controlShadow", "controlDkShadow",
                "textHighlight", "textHighlightText", "textInactiveText", "desktop",
                "activeCaption", "inactiveCaption", "textForeground", "textBackground", "background"};
            for (String paletteKey : paletteKeys) {
                try {
                    UIManager.getColor(paletteKey);
                } catch (Throwable ignore) {
                }
            }
            // Pre-paint sample components offscreen so their Synth
            // styles (including derived colours) are populated before
            // anything is shown; first real paints then come out right.
            try {
                java.awt.image.BufferedImage warmImg = new java.awt.image.BufferedImage(
                        200, 200, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D warmG = warmImg.createGraphics();
                javax.swing.JPopupMenu warmMenu = new javax.swing.JPopupMenu();
                warmMenu.add(new javax.swing.JMenuItem("warm"));
                warmMenu.setSize(120, 60);
                warmMenu.paint(warmG);
                javax.swing.JButton warmButton = new javax.swing.JButton("warm");
                warmButton.setSize(120, 30);
                warmG.translate(0, 70);
                warmButton.paint(warmG);
                warmG.translate(0, -70);
                warmG.dispose();
            } catch (Throwable ignore) {
            }
          } catch (Throwable x) {
            // Warming/painter tweaks are best-effort only: never
            // replace a successfully installed Nimbus default with
            // the (brown) Metal fallback here.
            log.warn("Nimbus desktop warming failed: ", x);
          }
        } else {
            try {
                MetalLookAndFeel.setCurrentTheme(new JNodeOceanTheme());
                UIManager.setLookAndFeel(new MetalLookAndFeel());
            } catch (Throwable x2) {
                log.warn("Look And Feel not found: ", x2);
            }
        }
        // Create the desktop
        desktopFrame = new DesktopFrame(getScreenSize());
        desktopFrame.show();
        desktopFrame.getContentPane().repaint();
    }

    protected void onResize() {
        //nothing to do here yet
    }

    public boolean isWindow(Component comp) {
        return comp instanceof SwingWindow;
    }

    /**
     * Sets the source of the event to the given component.
     */
    static <T extends AWTEvent> T convertEvent(T event, Component awtComponent) {
        event.setSource(awtComponent);
        return event;
    }

    /**
     * Run the runnable now, if the current thread is the event dispatch thread,
     * otherwise invoke it on the event thread.
     */
    public static void invokeNowOrLater(final Runnable runnable) {
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run();
        } else {
            SwingUtilities.invokeLater(runnable);
        }
    }

    /*
     * Modality
     */
    public boolean isModalityTypeSupported(Dialog.ModalityType modalityType) {
        //todo implement it
        return true;
    }

}
