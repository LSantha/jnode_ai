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

package sun.font;

/**
 * Native replacements for sun.font.SunFontManager.
 *
 * @see sun.font.SunFontManager
 */
class NativeSunFontManager {

    /**
     * @see sun.font.SunFontManager#initIDs()
     *
     * No native IDs to initialize. The shipped fonts are registered
     * when the JNodeFontManager instance is created (see
     * JNodeFontManager's constructor and
     * FontManagerImpl.registerShippedFonts(SunFontManager)). This
     * cannot be done here: SunFontManager's registries are
     * per-instance and this class initializer runs while
     * FontManagerFactory is still instantiating the singleton.
     */
    private static void initIDs() {
    }
}
