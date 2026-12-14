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

import java.awt.AWTEvent;
import java.awt.Adjustable;
import java.awt.Component;
import java.awt.ScrollPane;
import java.awt.peer.ScrollPanePeer;
import javax.swing.JComponent;
import javax.swing.JScrollPane;

/**
 * AWT scroll pane peer implemented as a {@link javax.swing.JScrollPane}.
 */

final class SwingScrollPanePeer extends
    SwingContainerPeer<ScrollPane, SwingScrollPane> implements
    ScrollPanePeer {

    //
    // Construction
    //

    public SwingScrollPanePeer(SwingToolkit toolkit, ScrollPane scrollPane) {
        super(toolkit, scrollPane, new SwingScrollPane(scrollPane));

        SwingToolkit.add(scrollPane, peerComponent);
        SwingToolkit.copyAwtProperties(scrollPane, peerComponent);
    }

    /**
     * The scroll pane's child is the viewport view, not a plain
     * child of the JScrollPane (the generic container-peer add
     * would leave the viewport empty and the content invisible).
     */
    @Override
    public void addAWTComponent(Component awtComponent, JComponent peer) {
        peerComponent.setViewportView(peer);
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#childResized(int, int)
     */
    public void childResized(int width, int height) {
        // The AWT ScrollPane layout tells the peer the child's
        // size here instead of resizing the child itself; without
        // this the viewport view keeps its 0x0 bounds and the
        // scroll pane paints empty.
        final java.awt.Component view = peerComponent.getViewport().getView();
        if (view != null) {
            view.setSize(width, height);
        }
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#getHScrollbarHeight()
     */
    public int getHScrollbarHeight() {
        if (targetComponent.getScrollbarDisplayPolicy()
                == ScrollPane.SCROLLBARS_NEVER) {
            return 0;
        }
        return peerComponent.getHorizontalScrollBar()
            .getPreferredSize().height;
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#getVScrollbarWidth()
     */
    public int getVScrollbarWidth() {
        if (targetComponent.getScrollbarDisplayPolicy()
                == ScrollPane.SCROLLBARS_NEVER) {
            return 0;
        }
        return peerComponent.getVerticalScrollBar()
            .getPreferredSize().width;
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#setScrollPosition(int, int)
     */
    public void setScrollPosition(int h, int v) {
        final javax.swing.JViewport viewport = peerComponent.getViewport();
        final java.awt.Component view = viewport.getView();
        int maxX = 0;
        int maxY = 0;
        if (view != null) {
            maxX = Math.max(0, view.getWidth() - viewport.getWidth());
            maxY = Math.max(0, view.getHeight() - viewport.getHeight());
        }
        viewport.setViewPosition(new java.awt.Point(
            Math.max(0, Math.min(h, maxX)),
            Math.max(0, Math.min(v, maxY))));
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#setUnitIncrement(java.awt.Adjustable,
     *      int)
     */
    public void setUnitIncrement(Adjustable item, int inc) {
        if (item == targetComponent.getHAdjustable()) {
            peerComponent.getHorizontalScrollBar().setUnitIncrement(inc);
        } else if (item == targetComponent.getVAdjustable()) {
            peerComponent.getVerticalScrollBar().setUnitIncrement(inc);
        }
    }

    /**
     * @see java.awt.peer.ScrollPanePeer#setValue(java.awt.Adjustable, int)
     */
    public void setValue(Adjustable item, int value) {
        final java.awt.Point p = peerComponent.getViewport().getViewPosition();
        if (item == targetComponent.getHAdjustable()) {
            setScrollPosition(value, p.y);
        } else if (item == targetComponent.getVAdjustable()) {
            setScrollPosition(p.x, value);
        }
    }

}

final class SwingScrollPane extends JScrollPane implements ISwingPeer<ScrollPane> {
    private static final long serialVersionUID = 1L;
    private final ScrollPane awtComponent;

    public SwingScrollPane(ScrollPane awtComponent) {
        this.awtComponent = awtComponent;
        // AWT scroll panes always place the vertical bar on the
        // right; an RTL component orientation inherited through
        // the peer hierarchy would move it to the left edge,
        // covering the content's first glyphs.
        setComponentOrientation(java.awt.ComponentOrientation.LEFT_TO_RIGHT);
    }

    // Paint each child with graphics translated to the child's
    // bounds and clipped to them, exactly as
    // JComponent.paintChildren does (create(x, y, w, h) copies the
    // graphics, translates by (x, y) and intersects the clip with
    // (0, 0, w, h)). The peer paint path paints this whole scroll
    // pane directly in one go, and the previous version painted
    // the scroll bars with the untranslated graphics - so they
    // appeared at the pane's (0, 0) corner (vertical bar down the
    // LEFT edge, horizontal bar across the TOP) instead of at
    // their bounds on the right/bottom, covering the view's
    // first glyphs - and setClip (replace, not intersect) on the
    // viewport let a view taller than the viewport paint over
    // the pane's bottom border and whatever is below the pane.
    protected void paintChildren(java.awt.Graphics g) {
        final java.awt.Component[] children = getComponents();
        for (int i = 0; i < children.length; i++) {
            final java.awt.Component child = children[i];
            if (!child.isVisible()) {
                continue;
            }
            final java.awt.Graphics cg = g.create(child.getX(), child.getY(),
                child.getWidth(), child.getHeight());
            child.paint(cg);
            cg.dispose();
        }
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public ScrollPane getAWTComponent() {
        return awtComponent;
    }

    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    /**
     * Process an event within this swingpeer
     *
     * @param event
     */
    public final void processAWTEvent(AWTEvent event) {
        super.processEvent(event);
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#validatePeerOnly()
     */
    public final void validatePeerOnly() {
        super.validate();
    }
}
