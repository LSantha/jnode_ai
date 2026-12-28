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

import javax.swing.plaf.metal.MetalLookAndFeel;

/**
 * The VGA look and feel: the lightweight flat Metal look with the
 * {@link VGAMetalTheme} 16-colour palette. No gradients, no textures
 * and no blue - tuned for the 640x480x16 VGA driver.
 */
public class VGALookAndFeel extends MetalLookAndFeel {

    private static final long serialVersionUID = 1L;

    public VGALookAndFeel() {
        MetalLookAndFeel.setCurrentTheme(new VGAMetalTheme());
    }

    public String getName() {
        return "VGA";
    }

    public String getID() {
        return "VGA";
    }

    public String getDescription() {
        return "Minimal 16-colour look and feel for the VGA driver";
    }

    public boolean isNativeLookAndFeel() {
        return false;
    }

    public boolean isSupportedLookAndFeel() {
        return true;
    }
}
