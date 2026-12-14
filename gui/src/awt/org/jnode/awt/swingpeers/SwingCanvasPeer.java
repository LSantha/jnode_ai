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
import java.awt.Canvas;
import java.awt.GraphicsConfiguration;
import java.awt.peer.CanvasPeer;
import javax.swing.JComponent;

/**
 * AWT canvas peer implemented as a {@link javax.swing.JComponent}.
 */

final class SwingCanvasPeer extends SwingComponentPeer<Canvas, SwingCanvas> implements CanvasPeer {

    public SwingCanvasPeer(SwingToolkit toolkit, Canvas canvas) {
        super(toolkit, canvas, new SwingCanvas(canvas));
        SwingToolkit.add(canvas, peerComponent);
        SwingToolkit.copyAwtProperties(canvas, peerComponent);
    }
    /**
     * jnode: OpenJDK 7 addition to CanvasPeer. There is one graphics
     * configuration to choose from on JNode, so the requested one is returned
     * unchanged - the interface requires a non-null result.
     */
    public GraphicsConfiguration getAppropriateGraphicsConfiguration(
            GraphicsConfiguration gc) {
        return gc;
    }

    /**
     * Whether the canvas has any listener registered. Listenerless
     * canvases are painted through the legacy AWT paint dispatch;
     * listener-bearing ones never receive it (this classlib's
     * Component.eventTypeEnabled has no PaintEvent case, so with
     * listeners present the dispatch never delivers paint), and
     * are painted by the peer instead - exactly once.
     */
    static boolean canvasHasListeners(Canvas canvas) {
        return canvas.getMouseListeners().length > 0
            || canvas.getMouseMotionListeners().length > 0
            || canvas.getMouseWheelListeners().length > 0
            || canvas.getComponentListeners().length > 0
            || canvas.getFocusListeners().length > 0
            || canvas.getKeyListeners().length > 0;
    }


}

final class SwingCanvas extends JComponent implements ISwingPeer<Canvas> {
    private static final long serialVersionUID = 1L;
    private final Canvas awtComponent;

    public SwingCanvas(Canvas awtComponent) {
        this.awtComponent = awtComponent;
    }

    // AWT Canvas paint contract in this peer stack: the target's
    // paint() must run whenever this peer component is painted,
    // including ancestor (Swing) repaints - a repaint of any
    // ancestor panel fills the canvas area with the panel
    // background and, without this, nothing restored the
    // drawing (moving the mouse anywhere triggered such a
    // repaint and the canvas went blank). Only for canvases
    // with listeners: this classlib's Component.eventTypeEnabled
    // has no PaintEvent case, so listener-bearing canvases never
    // receive the legacy paint dispatch, while listenerless
    // canvases are painted by that legacy path and must not be
    // painted twice (it would cancel XOR-mode drawing). The
    // peer PaintEvent path reaches these overrides through
    // peerComponent.paint/update, so it must not paint the
    // target again itself.
    public void paint(java.awt.Graphics g) {
        super.paint(g);
        if (SwingCanvasPeer.canvasHasListeners(awtComponent)) {
            awtComponent.paint(g);
        }
    }

    public void update(java.awt.Graphics g) {
        if (SwingCanvasPeer.canvasHasListeners(awtComponent)) {
            awtComponent.update(g);
        } else {
            super.update(g);
        }
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public Canvas getAWTComponent() {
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
