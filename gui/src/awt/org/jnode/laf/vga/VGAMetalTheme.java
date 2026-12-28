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

import java.awt.Font;

import javax.swing.UIDefaults;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.metal.MetalTheme;

/**
 * A flat, high-contrast 16-colour theme designed for the 640x480 VGA
 * driver (and its 16-colour palette). No gradients, no textures, no
 * blue: neutral grays, black text on white/light-gray surfaces, a
 * yellow selection highlight and a dark-gray title bar. Every colour
 * is an exact VGA palette entry so the driver does not have to dither
 * or approximate them.
 */
public class VGAMetalTheme extends MetalTheme {

    private static final ColorUIResource BLACK = new ColorUIResource(0x000000);
    private static final ColorUIResource WHITE = new ColorUIResource(0xFFFFFF);
    private static final ColorUIResource LIGHT_GRAY = new ColorUIResource(0xA8A8A8); // 168,168,168
    private static final ColorUIResource DARK_GRAY = new ColorUIResource(0x545454);  // 84,84,84
    private static final ColorUIResource BROWN = new ColorUIResource(0xA85400);      // 168,84,0
    private static final ColorUIResource YELLOW = new ColorUIResource(0xFFFF54);     // 255,255,84

    private static final FontUIResource CONTROL_FONT =
        new FontUIResource(Font.DIALOG, Font.PLAIN, 12);
    private static final FontUIResource TITLE_FONT =
        new FontUIResource(Font.DIALOG, Font.BOLD, 12);
    private static final FontUIResource SMALL_FONT =
        new FontUIResource(Font.DIALOG, Font.PLAIN, 10);

    public String getName() {
        return "VGA";
    }

    protected ColorUIResource getPrimary1() {
        return DARK_GRAY;
    }

    protected ColorUIResource getPrimary2() {
        return BROWN;
    }

    protected ColorUIResource getPrimary3() {
        return WHITE;
    }

    protected ColorUIResource getSecondary1() {
        return DARK_GRAY;
    }

    protected ColorUIResource getSecondary2() {
        return DARK_GRAY;
    }

    protected ColorUIResource getSecondary3() {
        return LIGHT_GRAY;
    }

    @Override
    public ColorUIResource getFocusColor() {
        return BROWN;
    }

    /**
     * The selected frame's close button uses the primary control
     * shadow as its background (MetalInternalFrameTitlePane):
     * keep it white to match the selected title bar.
     */
    @Override
    public ColorUIResource getPrimaryControlShadow() {
        return WHITE;
    }

    @Override
    public ColorUIResource getDesktopColor() {
        // The VGA palette's brown (168,84,0). It is the only brown in
        // the 16-colour palette and reads as a dark warm desktop; the
        // gray frame borders and dark title bar stand out against it
        // (a gray desktop made the frame borders vanish).
        return BROWN;
    }

    @Override
    public ColorUIResource getTextHighlightColor() {
        return YELLOW;
    }

    @Override
    public ColorUIResource getHighlightedTextColor() {
        return BLACK;
    }

    @Override
    public ColorUIResource getMenuSelectedBackground() {
        return YELLOW;
    }

    @Override
    public ColorUIResource getMenuSelectedForeground() {
        return BLACK;
    }

    @Override
    public ColorUIResource getMenuDisabledForeground() {
        return DARK_GRAY;
    }

    @Override
    public ColorUIResource getInactiveControlTextColor() {
        return DARK_GRAY;
    }

    @Override
    public ColorUIResource getInactiveSystemTextColor() {
        return DARK_GRAY;
    }

    @Override
    public ColorUIResource getWindowTitleBackground() {
        return WHITE;
    }

    @Override
    public ColorUIResource getWindowTitleForeground() {
        return BLACK;
    }

    @Override
    public ColorUIResource getWindowTitleInactiveBackground() {
        return LIGHT_GRAY;
    }

    @Override
    public ColorUIResource getWindowTitleInactiveForeground() {
        return BLACK;
    }

    @Override
    public FontUIResource getControlTextFont() {
        return CONTROL_FONT;
    }

    @Override
    public FontUIResource getSystemTextFont() {
        return CONTROL_FONT;
    }

    @Override
    public FontUIResource getUserTextFont() {
        return CONTROL_FONT;
    }

    @Override
    public FontUIResource getMenuTextFont() {
        return CONTROL_FONT;
    }

    @Override
    public FontUIResource getWindowTitleFont() {
        return TITLE_FONT;
    }

    @Override
    public FontUIResource getSubTextFont() {
        return SMALL_FONT;
    }

    @Override
    public void addCustomEntriesToTable(UIDefaults table) {
        final Object[] defaults = new Object[] {
            "Desktop.background", BROWN,
            "DesktopPane.background", BROWN,

            "Button.select", YELLOW,
            "ToggleButton.select", YELLOW,
            "ComboBox.selectionBackground", YELLOW,
            "ComboBox.selectionForeground", BLACK,

            "MenuItem.selectionBackground", YELLOW,
            "MenuItem.selectionForeground", BLACK,
            "Menu.selectionBackground", YELLOW,
            "Menu.selectionForeground", BLACK,

            "Text.selectionBackground", YELLOW,
            "Text.selectionForeground", BLACK,
            "TextArea.selectionBackground", YELLOW,
            "TextArea.selectionForeground", BLACK,

            "List.selectionBackground", YELLOW,
            "List.selectionForeground", BLACK,
            "Table.selectionBackground", YELLOW,
            "Table.selectionForeground", BLACK,
            "TableHeader.selectionBackground", YELLOW,
            "TableHeader.selectionForeground", BLACK,
            "Tree.selectionBackground", YELLOW,
            "Tree.selectionForeground", BLACK,

            "ToolTip.background", YELLOW,
            "ToolTip.foreground", BLACK,
            "info", YELLOW,
            "infoText", BLACK,

            "InternalFrame.activeTitleBackground", WHITE,
            "InternalFrame.activeTitleForeground", BLACK,
            "InternalFrame.inactiveTitleBackground", LIGHT_GRAY,
            "InternalFrame.inactiveTitleForeground", BLACK,

            "InternalFrameUI", "org.jnode.laf.vga.VGAInternalFrameUI",

            "InternalFrame.closeIcon", new VGAFrameIcon(VGAFrameIcon.CLOSE),
            "InternalFrame.maximizeIcon", new VGAFrameIcon(VGAFrameIcon.MAXIMIZE),
            "InternalFrame.iconifyIcon", new VGAFrameIcon(VGAFrameIcon.ICONIFY),
            "InternalFrame.minimizeIcon", new VGAFrameIcon(VGAFrameIcon.RESTORE),

            "List.focusCellHighlightBorder",
                new javax.swing.plaf.BorderUIResource.LineBorderUIResource(BROWN),
            "Table.focusCellHighlightBorder",
                new javax.swing.plaf.BorderUIResource.LineBorderUIResource(BROWN),
            "Tree.selectionBorderColor", BROWN
        };
        table.putDefaults(defaults);
    }
}
