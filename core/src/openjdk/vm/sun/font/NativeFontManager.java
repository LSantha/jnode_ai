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
 
package sun.font;

import java.awt.Font;
import java.awt.Rectangle;
import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D.Float;
import java.util.HashMap;
import java.util.Locale;

/**
 * @see sun.font.FontManager
 * @author Levente S\u00e1ntha
 */
class NativeFontManager {
    /**
     * @see sun.font.FontManager#initIDs()
     */
    private static void initIDs() {
        // No native IDs to initialize. FontManagerFactory resolves via
        // the classlib's own @vm-specific default (sun.font.FontManager);
        // setting the sun.font.fontmanager property here would leak onto
        // the host JDK's bootstrap FontManagerFactory in host-run tests.
        // Register the shipped fonts now (called from
        // FontManager.<clinit>, before any font lookup): registration
        // uses createTrueTypeFont (pure byte parsing + FontFamily
        // registration), not Font.createFont/registerFont, so it is
        // safe mid-clinit. Early-boot lookups (FBConsole) precede
        // toolkit init and would otherwise find no fonts at all.
        try {
            FontManagerImpl.registerShippedFonts();
        } catch (Throwable ignored) {
        }
    }
    
    /**
     * @see sun.font.FontManager#setFont2D(java.awt.Font, sun.font.Font2DHandle)
     */
    private static void setFont2D(Font arg1, Font2DHandle arg2) {
        //todo implement it
    }
    
    /**
     * @see sun.font.FontManager#isCreatedFont(java.awt.Font)
     */
    private static boolean isCreatedFont(Font arg1) {
        return FontManagerImpl.isCreatedFont(arg1);
    }

    /**
     * @see sun.font.FontManager#setCreatedFont(java.awt.Font)
     */
    private static void setCreatedFont(Font arg1) {
        FontManagerImpl.setCreatedFont(arg1);
    }
    
    /**
     * @see sun.font.FontManager#populateFontFileNameMap(java.util.HashMap, java.util.HashMap, java.util.HashMap, java.util.Locale)
     */
    private static void populateFontFileNameMap(
            HashMap<?, ?> arg1, HashMap<?, ?> arg2, HashMap<?, ?> arg3, Locale arg4) {
        //todo implement it
    }
    
    /**
     * @see sun.font.FontManager#getFont2D(java.awt.Font)
     */
    private static Font2D getFont2D(Font arg1) {
        return FontManagerImpl.getFont2D(arg1);
    }
    /**
     * @see sun.font.FontManager#getPlatformFontVar()
     */
    private static boolean getPlatformFontVar() {
        //todo implement it
        return false;
    }
    /**
     * @see sun.font.FontManager#getFontPath(boolean)
     */
    private static String getFontPath(boolean arg1) {
        //todo implement it
        return null;
    }
    /**
     * @see sun.font.FontManager#setNativeFontPath(java.lang.String)
     */
    private static void setNativeFontPath(String arg1) {
        //todo implement it
    }
    /**
     * @see sun.font.FontManager#getFontConfigAASettings(java.lang.String, java.lang.String)
     */
    private static int getFontConfigAASettings(String arg1, String arg2) {
        //todo implement it
        return 0;
    }

    /**
     * @see sun.font.FontManager#getFontConfig(java.lang.String, sun.font.FontManager.FontConfigInfo[])
     */
    private static void getFontConfig(String arg1, FontManager.FontConfigInfo[] arg2) {
        //todo implement it
    }
}
