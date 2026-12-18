/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 59 Temple Place, Suite 330, Boston, MA 02111-1301 USA.
 */

package java.awt;

/**
 * Native-method replacements for java.awt.Font (upstream
 * OJDK7 class adopted in classlib). initIDs is a no-op here:
 * there are no native method IDs to register (the Freetype
 * scaler contract is implemented in Java in
 * sun.font.FreetypeScalerImpl, now part of the classlib).
 *
 * @see java.awt.Font
 */
class NativeFont {
    /**
     * @see java.awt.Font#initIDs()
     */
    private static void initIDs() {
    }
}
