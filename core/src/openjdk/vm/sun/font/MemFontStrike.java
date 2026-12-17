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
 * Inc., 59 Temple Place, Suite 330, Boston, MA 02111-1307 USA.
 */

package sun.font;

import java.awt.Rectangle;
import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import sun.misc.Unsafe;

/**
 * A FontStrike for MemTrueTypeFont, served entirely by the
 * Java freetype-scaler contract in FreetypeScalerImpl.
 *
 * This replaces classlib's FileFontStrike on the MemTrueTypeFont
 * path: that strike's glyph-image cache initialization throws a
 * NullPointerException in this VM (observed in-guest on the
 * first glyph of any sun.java2d text rendering; no frames
 * below the caller), so the whole strike layer is implemented
 * here instead. The glyph images are the same structs (same
 * layout), so every classlib consumer (GlyphList, StrikeCache,
 * GlyphLayout, SunLayoutEngine) works unchanged.
 */
final class MemFontStrike extends FontStrike {

    private final long ctxId;
    private final int numGlyphs;
    private long[] glyphPtrs;
    private final StrikeMetrics metrics;

    MemFontStrike(long scalerId, MemTrueTypeFont font, FontStrikeDesc desc) {
        this.numGlyphs = font.getMapper().getNumGlyphs();
        double[] matrix = new double[4];
        desc.glyphTx.getMatrix(matrix);
        float boldness = 0.0f;
        float italic = 0.0f;
        if ((desc.style & java.awt.Font.ITALIC) != 0
                && (font.style & java.awt.Font.ITALIC) == 0) {
            algoStyle = true;
            italic = 0.7f;
        }
        if ((desc.style & java.awt.Font.BOLD) != 0
                && (font.style & java.awt.Font.BOLD) == 0) {
            algoStyle = true;
            boldness = 1.33f;
        }
        this.ctxId = FreetypeScalerImpl.createScalerContext(scalerId, matrix,
            desc.aaHint, desc.fmHint, boldness, italic);
        this.metrics = FreetypeScalerImpl.fontMetrics(this.ctxId);
        this.glyphPtrs = new long[this.numGlyphs];
    }

    @Override
    public int getNumGlyphs() {
        return numGlyphs;
    }

    @Override
    StrikeMetrics getFontMetrics() {
        return metrics;
    }

    private long imagePtr(int glyphCode) {
        if (glyphCode >= numGlyphs) {
            return FreetypeScalerImpl.invisibleGlyphPtr();
        }
        long ptr = glyphPtrs[glyphCode];
        if (ptr == 0L) {
            ptr = FreetypeScalerImpl.glyphImage(ctxId, glyphCode);
            glyphPtrs[glyphCode] = ptr;
        }
        return ptr;
    }

    @Override
    long getGlyphImagePtr(int glyphCode) {
        return imagePtr(glyphCode);
    }

    @Override
    void getGlyphImagePtrs(int[] glyphCodes, long[] images, int len) {
        for (int i = 0; i < len; i++) {
            images[i] = imagePtr(glyphCodes[i]);
        }
    }

    @Override
    void getGlyphImageBounds(int glyphCode, Point2D.Float pt, Rectangle result) {
        final long ptr = imagePtr(glyphCode);
        if (ptr == 0L) {
            result.setBounds((int) Math.floor(pt.x), (int) Math.floor(pt.y), 0, 0);
            return;
        }
        final Unsafe u = StrikeCache.unsafe;
        final float topLeftX = u.getFloat(ptr + StrikeCache.topLeftXOffset);
        final float topLeftY = u.getFloat(ptr + StrikeCache.topLeftYOffset);
        result.x = (int) Math.floor(pt.x + topLeftX);
        result.y = (int) Math.floor(pt.y + topLeftY);
        result.width = u.getChar(ptr + StrikeCache.widthOffset) & 0x0ffff;
        result.height = u.getChar(ptr + StrikeCache.heightOffset) & 0x0ffff;
    }

    @Override
    Point2D.Float getGlyphMetrics(int glyphCode) {
        final Point2D.Float m = new Point2D.Float();
        if (glyphCode >= numGlyphs) {
            return m;
        }
        final long ptr = imagePtr(glyphCode);
        if (ptr != 0L) {
            m.x = StrikeCache.unsafe.getFloat(ptr + StrikeCache.xAdvanceOffset);
            m.y = StrikeCache.unsafe.getFloat(ptr + StrikeCache.yAdvanceOffset);
        } else {
            FreetypeScalerImpl.glyphMetrics(ctxId, glyphCode, m);
        }
        return m;
    }

    @Override
    Point2D.Float getCharMetrics(char ch) {
        return getGlyphMetrics(getGlyphForChar(ch));
    }

    private int getGlyphForChar(char ch) {
        try {
            return fontMapper().charToGlyph(ch) & 0xffff;
        } catch (Throwable t) {
            return 0;
        }
    }

    private CharToGlyphMapper fontMapper() {
        return FreetypeScalerImpl.mapperForScaler(ctxId);
    }

    @Override
    float getGlyphAdvance(int glyphCode) {
        return FreetypeScalerImpl.glyphAdvance(ctxId, glyphCode);
    }

    @Override
    float getCodePointAdvance(int cp) {
        if (cp < 0x10000) {
            return getGlyphAdvance(getGlyphForChar((char) cp));
        }
        return FreetypeScalerImpl.glyphAdvance(ctxId,
            getGlyphForSurrogatePair(cp));
    }

    private int getGlyphForSurrogatePair(int cp) {
        try {
            final char[] chars = Character.toChars(cp);
            return fontMapper().charToGlyph(
                Character.codePointAt(chars, 0)) & 0xffff;
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    Rectangle2D.Float getGlyphOutlineBounds(int glyphCode) {
        return FreetypeScalerImpl.glyphOutlineBounds(ctxId, glyphCode);
    }

    @Override
    GeneralPath getGlyphOutline(int glyphCode, float x, float y) {
        return FreetypeScalerImpl.glyphOutline(ctxId, glyphCode, x, y);
    }

    @Override
    GeneralPath getGlyphVectorOutline(int[] glyphs, float x, float y) {
        return FreetypeScalerImpl.glyphVectorOutline(ctxId, glyphs,
            glyphs.length, x, y);
    }
}