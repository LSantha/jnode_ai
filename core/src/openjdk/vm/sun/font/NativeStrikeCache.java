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

/**
 * @see sun.font.StrikeCache
 * @author Levente S\u00e1ntha
 */
class NativeStrikeCache {
    /**
     * @see sun.font.StrikeCache#getGlyphCacheDescription(long[])
     */
    private static void getGlyphCacheDescription(long[] arg1) {
        // Layout defined by FreetypeScalerImpl (the only
        // producer of glyph image structs in this VM).
        FreetypeScalerImpl.describeCache(arg1);
    }
    /**
     * @see sun.font.StrikeCache#freeIntPointer(int)
     */
    private static void freeIntPointer(int arg1) {
        // No-op: glyph structs produced by FreetypeScalerImpl
        // carry managed=1, so StrikeCache never asks to free
        // them here; they are freed in bulk at scaler dispose.
    }
    /**
     * @see sun.font.StrikeCache#freeLongPointer(long)
     */
    private static void freeLongPointer(long arg1) {
        // No-op, see freeIntPointer.
    }
    /**
     * @see sun.font.StrikeCache#freeIntMemory(int[], long)
     */
    private static void freeIntMemory(int[] arg1, long arg2) {
        //todo implement it
    }
    /**
     * @see sun.font.StrikeCache#freeLongMemory(long[], long)
     */
    private static void freeLongMemory(long[] arg1, long arg2) {
        //todo implement it
    }
}
