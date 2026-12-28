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

package org.jnode.awt.swingpeers;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import javax.swing.Icon;
import javax.swing.JComponent;

/**
 * Minimal internal-frame title bar icons for the VGA look and feel.
 * The glyph is drawn in the title text colour without filling the
 * background, so the title bar (light gray when selected, dark gray
 * when not) shows through the transparent button area. The stock
 * Metal icons fill their own box with the primary-control/control
 * colours, which did not match the VGA title bars.
 */
public final class VGAFrameIcon implements Icon {

    public static final int CLOSE = 0;
    public static final int MAXIMIZE = 1;
    public static final int ICONIFY = 2;
    public static final int RESTORE = 3;

    private static final int SIZE = 16;

    private final int kind;

    public VGAFrameIcon(int kind) {
        this.kind = kind;
    }

    public int getIconWidth() {
        return SIZE;
    }

    public int getIconHeight() {
        return SIZE;
    }

    public void paintIcon(Component c, Graphics g, int x, int y) {
        final boolean active = (c instanceof JComponent)
            && Boolean.TRUE.equals(((JComponent) c).getClientProperty("paintActive"));
        g.setColor(active ? Color.BLACK : Color.WHITE);
        g.translate(x, y);
        switch (kind) {
            case CLOSE:
                g.drawRect(2, 2, 11, 11);
                g.drawLine(5, 5, 10, 10);
                g.drawLine(10, 5, 5, 10);
                break;
            case MAXIMIZE:
                g.drawRect(2, 2, 11, 11);
                g.drawLine(2, 5, 13, 5);
                break;
            case ICONIFY:
                g.drawRect(2, 2, 11, 11);
                g.fillRect(4, 10, 8, 2);
                break;
            case RESTORE:
                g.drawRect(2, 5, 8, 8);
                g.drawRect(5, 2, 8, 8);
                break;
            default:
                break;
        }
        g.translate(-x, -y);
    }
}
