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
 * @see sun.font.NullFontScaler
 * The null context and null glyph image are the shared
 * empty glyph struct owned by FreetypeScalerImpl (any
 * nonzero token works as context; FileFontStrike treats
 * a zero context as a bad font).
 */
class NativeNullFontScaler {
    /**
     * @see sun.font.NullFontScaler#getNullScalerContext()
     */
    private static long getNullScalerContext() {
        return FreetypeScalerImpl.nullScalerContext();
    }
    /**
     * @see sun.font.NullFontScaler#getGlyphImage(long, int)
     */
    private static long getGlyphImage(NullFontScaler instance, long arg1, int arg2) {
        return FreetypeScalerImpl.nullGlyphImage();
    }
}
