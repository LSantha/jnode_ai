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

import java.awt.BorderLayout;
import java.awt.Window;
import java.awt.peer.WindowPeer;
import javax.swing.JRootPane;
import javax.swing.plaf.InternalFrameUI;
import javax.swing.plaf.basic.BasicInternalFrameUI;

/**
 * AWT window peer implemented as a {@link javax.swing.JInternalFrame}.
 *
 * @author Levente S\u00e1ntha
 * @author Ewout Prangsma (epr@users.sourceforge.net)
 */
final class SwingWindowPeer extends SwingBaseWindowPeer<Window, SwingWindow>
    implements WindowPeer {

    public SwingWindowPeer(SwingToolkit toolkit, Window window) {
        super(toolkit, window, new SwingWindow(window));
        // Popup windows paint a few pixels outside their peer
        // bounds (border/shadow offset by the peer insets), so
        // the normal damage rect on hide leaves an edge strip of
        // the old popup behind after a submenu switch. Repaint
        // the desktop area expanded by that margin on hide.
        // Track last shown bounds: at hide time getBounds() may
        // already reflect the post-hide reset, making the damage
        // rect below smaller than the painted popup area.
        final java.awt.Rectangle[] lastBounds = { new java.awt.Rectangle() };
        peerComponent.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentShown(java.awt.event.ComponentEvent e) {
                lastBounds[0].setBounds(peerComponent.getBounds());
            }

            @Override
            public void componentMoved(java.awt.event.ComponentEvent e) {
                lastBounds[0].setBounds(peerComponent.getBounds());
            }

            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                lastBounds[0].setBounds(peerComponent.getBounds());
            }

            @Override
            public void componentHidden(java.awt.event.ComponentEvent e) {
                final java.awt.Rectangle r = (lastBounds[0].width > 0
                        && lastBounds[0].height > 0)
                    ? new java.awt.Rectangle(lastBounds[0])
                    : peerComponent.getBounds();
                final javax.swing.JDesktopPane desktop =
                    peerComponent.getDesktopPane();
                if (desktop != null) {
                    desktop.repaint(Math.max(0, r.x - 8), Math.max(0, r.y - 8),
                        r.width + 16, r.height + 16);
                }
                // A popup anchored at the taskbar (start menu)
                // extends a few rows below the desktop pane's
                // bottom edge, over the taskbar top border. The
                // desktop repaint above clips to the desktop
                // bounds, so those rows were never damaged and
                // the popup's bottom edge remained as a leftover
                // strip after the first popup close. Damage the
                // desktop frame's root pane (which owns the
                // taskbar) as well - NOT peerComponent's root
                // pane, which is the internal frame's own and
                // clips the damage to the iframe rect.
                final javax.swing.JRootPane root =
                    (desktop != null) ? desktop.getRootPane() : null;
                if (root != null) {
                    // Deferred: a synchronous flush here would
                    // still see this frame visible and repaint
                    // the popup on top of the cleared strip.
                    // NOTE: directly painting the taskbar child
                    // also clears the strip but breaks all
                    // subsequent taskbar painting in this VM
                    // (blank taskbar), so it is not used; with
                    // correct (last-shown) bounds this root
                    // repaint reaches the taskbar rows.
                    final java.awt.Rectangle damage =
                        new java.awt.Rectangle(Math.max(0, r.x - 8),
                            Math.max(0, r.y - 8), r.width + 16, r.height + 16);
                    javax.swing.SwingUtilities.invokeLater(new Runnable() {
                        public void run() {
                            root.repaint(damage.x, damage.y,
                                damage.width, damage.height);
                        }
                    });
                }
            }
        });
        addToDesktop();
    }
}

final class SwingWindow extends SwingBaseWindow<Window, SwingWindow> {
    private static final long serialVersionUID = 1L;

    public SwingWindow(Window target) {
        super(target);
        setResizable(false);
        setIconifiable(false);
        setMaximizable(false);
        setClosable(false);
        InternalFrameUI ui1 = getUI();
        if (ui1 instanceof BasicInternalFrameUI) {
            //removing upper decoration
            ((BasicInternalFrameUI) ui1).setNorthPane(null);
        } else {
            throw new RuntimeException("Unknown UI: " + ui1);
        }
    }

    /**
     * @see javax.swing.JComponent#updateUI()
     */
    public void updateUI() {
        setMinimumSize(null);
        setBorder(null);
        super.updateUI();
        setMinimumSize(null);

        final JRootPane rootpane = getRootPane();
        setBorder(SwingToolkit.EMPTY_BORDER);
        removeAll();
        setLayout(new BorderLayout());
        //add(rootpane, BorderLayout.CENTER);
        setRootPane(rootpane);
        getLayout().layoutContainer(this);

        this.setOpaque(false);
        rootpane.setOpaque(false);
        getLayeredPane().setOpaque(false);
    }
}
