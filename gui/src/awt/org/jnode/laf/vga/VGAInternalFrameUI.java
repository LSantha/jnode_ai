/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License, or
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

package org.jnode.laf.vga;

import java.awt.Color;
import java.awt.Graphics;
import java.lang.reflect.Field;

import javax.swing.JComponent;
import javax.swing.JInternalFrame;
import javax.swing.plaf.metal.MetalInternalFrameTitlePane;
import javax.swing.plaf.metal.MetalInternalFrameUI;
import javax.swing.plaf.metal.MetalLookAndFeel;

/**
 * VGA internal frame UI: the Metal frame UI with evenly spaced title bar
 * control buttons. Metal's own title pane puts 10 px between close and
 * maximize but only 2 px between maximize and iconify.
 */
public class VGAInternalFrameUI extends MetalInternalFrameUI {

    public VGAInternalFrameUI(JInternalFrame b) {
        super(b);
    }

    public static javax.swing.plaf.ComponentUI createUI(JComponent c) {
        return new VGAInternalFrameUI((JInternalFrame) c);
    }

    @Override
    protected JComponent createNorthPane(JInternalFrame w) {
        return new VGATitlePane(w);
    }

    /**
     * Title pane with equal gaps between the close / maximize / iconify
     * buttons (4 px, matching the right edge margin).
     */
    public static class VGATitlePane extends MetalInternalFrameTitlePane {

        private static final int GAP = 4;
        private static final Field BUTTONS_WIDTH_FIELD = findButtonsWidthField();

        public VGATitlePane(JInternalFrame f) {
            super(f);
        }

        private static Field findButtonsWidthField() {
            try {
                final Field f = MetalInternalFrameTitlePane.class.getDeclaredField("buttonsWidth");
                f.setAccessible(true);
                return f;
            } catch (Exception ex) {
                return null;
            }
        }

        @Override
        public void doLayout() {
            super.doLayout();
            uniformSpacing();
        }

        @Override
        public void paintComponent(Graphics g) {
            // The control buttons paint their own background when the
            // frame is selected; use the selected title colour (white)
            // instead of the light-gray control background.
            if (frame.isSelected()) {
                final Color bg = MetalLookAndFeel.getWindowTitleBackground();
                if (bg != null) {
                    closeButton.setBackground(bg);
                    maxButton.setBackground(bg);
                    iconButton.setBackground(bg);
                }
            }
            super.paintComponent(g);
        }

        private void uniformSpacing() {
            if (isPalette) {
                return;
            }
            final boolean ltr = frame.getComponentOrientation().isLeftToRight();
            int x = ltr ? getWidth() : 0;
            if (frame.isClosable()) {
                if (ltr) {
                    x -= GAP + closeButton.getWidth();
                    closeButton.setLocation(x, closeButton.getY());
                } else {
                    closeButton.setLocation(x, closeButton.getY());
                    x += closeButton.getWidth() + GAP;
                }
            }
            if (frame.isMaximizable()) {
                if (ltr) {
                    x -= GAP + maxButton.getWidth();
                    maxButton.setLocation(x, maxButton.getY());
                } else {
                    maxButton.setLocation(x, maxButton.getY());
                    x += maxButton.getWidth() + GAP;
                }
            }
            if (frame.isIconifiable()) {
                if (ltr) {
                    x -= GAP + iconButton.getWidth();
                    iconButton.setLocation(x, iconButton.getY());
                } else {
                    iconButton.setLocation(x, iconButton.getY());
                    x += iconButton.getWidth() + GAP;
                }
            }
            if (BUTTONS_WIDTH_FIELD != null) {
                try {
                    BUTTONS_WIDTH_FIELD.setInt(this, ltr ? getWidth() - x : x);
                } catch (Exception ignore) {
                    // painting falls back to the stale width
                }
            }
        }
    }
}
