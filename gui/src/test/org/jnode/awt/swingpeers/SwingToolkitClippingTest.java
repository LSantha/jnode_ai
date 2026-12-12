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
 * along with this library; if not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */
package org.jnode.awt.swingpeers;

import java.awt.Rectangle;
import java.util.List;
import javax.swing.JDesktopPane;
import javax.swing.JInternalFrame;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwingToolkitClippingTest {
    private JDesktopPane desktop;
    private JInternalFrame source;
    private SwingToolkit toolkit;

    @Before
    public void setUp() {
        toolkit = new SwingToolkit();
        desktop = new JDesktopPane();
        desktop.setSize(800, 600);
        source = new JInternalFrame("source");
        source.setBounds(5, 0, 237, 564);
        desktop.add(source);
        source.setVisible(true);
    }

    @After
    public void tearDown() {
        if (desktop != null) {
            JInternalFrame[] frames = desktop.getAllFrames();
            for (JInternalFrame frame : frames) {
                frame.dispose();
            }
        }
    }

    @Test
    public void returnsNullWhenWindowIsFullyVisible() {
        assertNull(toolkit.getWindowPaintRegions(source));
    }

    @Test
    public void subtractsFrontWindowFromVisibleRegions() {
        addFrontFrame("front", 0, 0, 498, 500);

        List<Rectangle> regions = toolkit.getWindowPaintRegions(source);

        assertEquals(1, regions.size());
        assertEquals(new Rectangle(5, 500, 237, 64), regions.get(0));
    }

    @Test
    public void supportsMultipleOccludingWindows() {
        source.setBounds(100, 100, 200, 200);
        addFrontFrame("top", 50, 50, 300, 100);
        addFrontFrame("bottom", 50, 250, 300, 100);

        List<Rectangle> regions = toolkit.getWindowPaintRegions(source);

        assertEquals(1, regions.size());
        assertEquals(new Rectangle(100, 150, 200, 100), regions.get(0));
    }

    @Test
    public void popupOccludedByChildPopupAbove() {
        // Parent menu popup with a child submenu above it overlapping
        // the parent's right edge by 4px: the parent's paint regions
        // must exclude the overlap strip, or RepaintManager repaints
        // of the parent paint over the child (flicker).
        SwingWindow parent = new SwingWindow(null);
        setBoundsField(parent, 0, 100, 128, 140);
        desktop.add(parent);
        parent.setVisible(true);

        SwingWindow child = new SwingWindow(null);
        setBoundsField(child, 124, 120, 120, 90);
        desktop.add(child);
        child.setVisible(true);

        desktop.setComponentZOrder(child, 0);
        desktop.setComponentZOrder(parent, 1);
        desktop.setComponentZOrder(source, desktop.getComponentCount() - 1);

        List<Rectangle> regions = toolkit.getWindowPaintRegions(parent);

        assertNotNull(regions);
        int area = 0;
        for (Rectangle r : regions) {
            assertTrue("region intersects child: " + r,
                    !r.intersects(child.getBounds()));
            area += r.width * r.height;
        }
        assertEquals(128 * 140 - 4 * 90, area);
        // The child on top is unoccluded.
        assertNull(toolkit.getWindowPaintRegions(child));
    }

    @Test
    public void popupExtendingBelowDesktopIsNotClipped() {
        // Stacking taskbar < start button < menu: popups legitimately
        // paint over the taskbar top border, so they are not clipped
        // to the desktop work area (unlike regular frames).
        SwingWindow popup = new SwingWindow(null);
        setBoundsField(popup, 0, 500, 128, 140);
        desktop.add(popup);
        popup.setVisible(true);

        assertNull(toolkit.getWindowPaintRegions(popup));
    }

    @Test
    public void returnsEmptyRegionsWhenFullyCovered() {
        addFrontFrame("front", 5, 0, 237, 564);

        List<Rectangle> regions = toolkit.getWindowPaintRegions(source);

        assertTrue(regions.isEmpty());
    }

    // SwingWindow with a null target cannot setBounds (reshape
    // delegates to the target window); set the fields directly.
    private static void setBoundsField(java.awt.Component c, int x, int y,
                                       int width, int height) {
        try {
            java.lang.reflect.Field fx = java.awt.Component.class
                    .getDeclaredField("x");
            java.lang.reflect.Field fy = java.awt.Component.class
                    .getDeclaredField("y");
            java.lang.reflect.Field fw = java.awt.Component.class
                    .getDeclaredField("width");
            java.lang.reflect.Field fh = java.awt.Component.class
                    .getDeclaredField("height");
            fx.setAccessible(true);
            fy.setAccessible(true);
            fw.setAccessible(true);
            fh.setAccessible(true);
            fx.setInt(c, x);
            fy.setInt(c, y);
            fw.setInt(c, width);
            fh.setInt(c, height);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private void addFrontFrame(String title, int x, int y, int width, int height) {
        JInternalFrame frame = new JInternalFrame(title);
        frame.setBounds(x, y, width, height);
        desktop.add(frame);
        frame.setVisible(true);
        desktop.setComponentZOrder(source, desktop.getComponentCount() - 1);
        desktop.setComponentZOrder(frame, 0);
    }
}
