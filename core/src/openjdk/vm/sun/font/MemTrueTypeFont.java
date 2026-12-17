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

import java.awt.Font;
import java.awt.FontFormatException;
import java.nio.ByteBuffer;

/**
 * A TrueType Font2D backed by an in-memory byte array
 * instead of a RandomAccessFile/FileChannel.
 *
 * This exists because TrueTypeFont.open() goes through
 * RandomAccessFile.getChannel(), whose JIT compilation
 * fails in this VM (observed in-guest: RuntimeException
 * "Error in compilation of RandomAccessFile#getChannel"),
 * making every TrueTypeFont construction fail. Serving
 * readBlock from memory sidesteps the NIO channel stack
 * entirely; everything downstream (FileFontStrike, scaler
 * contract in FreetypeScalerImpl) is the upstream code.
 *
 * The char-to-glyph mapper parses the cmap subtable
 * (formats 0, 4 and 12) directly from the same bytes.
 */
final class MemTrueTypeFont extends FileFont {

    final byte[] data;
    private final CharToGlyphMapper mapper;
    private FontScaler scaler;

    MemTrueTypeFont(String platName, byte[] data) throws FontFormatException {
        super(platName, null);
        this.data = data;
        int style = Font.PLAIN;
        final int[] os2 = FreetypeScalerImpl.tableEntry(data, TrueTypeFont.os_2Tag);
        if (os2 != null && os2[1] >= 64) {
            final int fs = FreetypeScalerImpl.u16(data, os2[0] + 62);
            if ((fs & 0x20) != 0) {
                style |= Font.BOLD;
            }
            if ((fs & 0x01) != 0) {
                style |= Font.ITALIC;
            }
        }
        this.style = style;
        final String fam = nameString(data, 1);
        final String full = nameString(data, 4);
        familyName = (fam != null) ? fam : platName;
        fullName = (full != null) ? full : familyName;
        mapper = new CMapGlyphMapper(data);
    }

    @Override
    public CharToGlyphMapper getMapper() {
        return mapper;
    }

    @Override
    ByteBuffer readBlock(int offset, int length) {
        if (offset < 0 || offset >= data.length || length <= 0) {
            return ByteBuffer.allocate(0);
        }
        final int len = Math.min(length, data.length - offset);
        return ByteBuffer.wrap(data, offset, len).slice();
    }

    @Override
    protected void close() {
        // nothing to close (in-memory)
    }

    @Override
    protected FontScaler getScaler() {
        if (scaler == null) {
            scaler = FontScaler.getScaler(this, 0, false, data.length);
        }
        return scaler;
    }

    @Override
    FontStrike createStrike(FontStrikeDesc desc) {
        // Use our own strike: classlib's FileFontStrike glyph
        // cache initialization faults in this VM (NPE in
        // getGlyphImagePtrs on first use, observed in-guest),
        // so the strike layer is served by MemFontStrike.
        return new MemFontStrike(scalerId(), this, desc);
    }

    private long scalerId() {
        try {
            final FontScaler sc = getScaler();
            return (sc == null) ? 0L : FontScalerAccess.scalerId(sc);
        } catch (Throwable t) {
            return 0L;
        }
    }

    // -- name table (best effort family/full names) -------------------------

    private static String nameString(byte[] data, int wantedId) {
        final int[] ne = FreetypeScalerImpl.tableEntry(data, TrueTypeFont.nameTag);
        if (ne == null || ne[1] < 6) {
            return null;
        }
        final int off = ne[0];
        final int count = FreetypeScalerImpl.u16(data, off + 2);
        final int storage = off + FreetypeScalerImpl.u16(data, off + 4);
        String best = null;
        int bestScore = -1;
        for (int i = 0; i < count; i++) {
            final int rec = off + 6 + i * 12;
            final int platform = FreetypeScalerImpl.u16(data, rec);
            final int encoding = FreetypeScalerImpl.u16(data, rec + 2);
            final int lang = FreetypeScalerImpl.u16(data, rec + 4);
            final int nameId = FreetypeScalerImpl.u16(data, rec + 6);
            if (nameId != wantedId) {
                continue;
            }
            final int len = FreetypeScalerImpl.u16(data, rec + 8);
            final int soff = FreetypeScalerImpl.u16(data, rec + 10);
            int score;
            if (platform == 3 && lang == 0x0409) {
                score = 3;
            } else if (platform == 3) {
                score = 2;
            } else if (platform == 1) {
                score = 1;
            } else {
                score = 0;
            }
            if (score <= bestScore) {
                continue;
            }
            final int start = storage + soff;
            if (start < 0 || start + len > data.length) {
                continue;
            }
            final StringBuilder sb = new StringBuilder();
            if (platform == 3 || platform == 0) {
                for (int j = 0; j + 1 < len; j += 2) {
                    sb.append((char) FreetypeScalerImpl.u16(data, start + j));
                }
            } else {
                for (int j = 0; j < len; j++) {
                    sb.append((char) (data[start + j] & 0xff));
                }
            }
            best = sb.toString();
            bestScore = score;
            if (bestScore == 3) {
                break;
            }
        }
        return best;
    }

    // -- cmap-backed CharToGlyphMapper (formats 0, 4, 12) -------------------

    private static final class CMapGlyphMapper extends CharToGlyphMapper {

        private final byte[] data;
        private final int subOff;
        private final int format;
        private final int numGlyphs;

        CMapGlyphMapper(byte[] data) {
            this.data = data;
            int maxpGlyphs = 0;
            final int[] maxpE = FreetypeScalerImpl.tableEntry(data, TrueTypeFont.maxpTag);
            if (maxpE != null && maxpE[1] >= 6) {
                maxpGlyphs = FreetypeScalerImpl.u16(data, maxpE[0] + 4);
            }
            numGlyphs = maxpGlyphs;
            int chosenOff = -1;
            int chosenScore = -1;
            int chosenFormat = 0;
            final int[] cmapE = FreetypeScalerImpl.tableEntry(data, TrueTypeFont.cmapTag);
            if (cmapE != null && cmapE[1] >= 4) {
                final int cmapOff = cmapE[0];
                final int nTables = FreetypeScalerImpl.u16(data, cmapOff + 2);
                for (int i = 0; i < nTables; i++) {
                    final int rec = cmapOff + 4 + i * 8;
                    final int platform = FreetypeScalerImpl.u16(data, rec);
                    final int encoding = FreetypeScalerImpl.u16(data, rec + 2);
                    final int sub = cmapOff + (int) FreetypeScalerImpl.u32(data, rec + 4);
                    if (sub < 0 || sub + 2 > data.length) {
                        continue;
                    }
                    final int fmt = FreetypeScalerImpl.u16(data, sub);
                    int score;
                    if (platform == 3 && encoding == 10 && fmt == 12) {
                        score = 6;
                    } else if (platform == 0 && fmt == 12) {
                        score = 5;
                    } else if (platform == 3 && encoding == 1 && fmt == 4) {
                        score = 4;
                    } else if (platform == 0 && fmt == 4) {
                        score = 3;
                    } else if (fmt == 12) {
                        score = 2;
                    } else if (fmt == 4) {
                        score = 1;
                    } else {
                        score = 0;
                    }
                    if (score > chosenScore && (fmt == 4 || fmt == 12 || fmt == 0)) {
                        chosenScore = score;
                        chosenOff = sub;
                        chosenFormat = fmt;
                    }
                }
            }
            subOff = chosenOff;
            format = chosenFormat;
            int miss = rawGlyph(0xffff);
            if (miss == 0) {
                miss = rawGlyph(0);
            }
            missingGlyph = miss;
        }

        private int rawGlyph(int cp) {
            if (subOff < 0) {
                return 0;
            }
            if (format == 12) {
                final int nGroups = (int) FreetypeScalerImpl.u32(data, subOff + 12);
                int lo = 0;
                int hi = nGroups - 1;
                while (lo <= hi) {
                    final int mid = (lo + hi) >>> 1;
                    final int goff = subOff + 16 + mid * 12;
                    final long start = FreetypeScalerImpl.u32(data, goff);
                    final long end = FreetypeScalerImpl.u32(data, goff + 4);
                    if (cp < start) {
                        hi = mid - 1;
                    } else if (cp > end) {
                        lo = mid + 1;
                    } else {
                        return (int) (FreetypeScalerImpl.u32(data, goff + 8)
                            + (cp - start));
                    }
                }
                return 0;
            }
            if (format == 4) {
                if (cp > 0xffff) {
                    return 0;
                }
                final int segCountX2 = FreetypeScalerImpl.u16(data, subOff + 6);
                final int segCount = segCountX2 / 2;
                final int endOff = subOff + 14;
                int lo = 0;
                int hi = segCount - 1;
                int seg = -1;
                while (lo <= hi) {
                    final int mid = (lo + hi) >>> 1;
                    final int endCode = FreetypeScalerImpl.u16(data, endOff + mid * 2);
                    if (cp > endCode) {
                        lo = mid + 1;
                    } else {
                        seg = mid;
                        hi = mid - 1;
                    }
                }
                if (seg < 0) {
                    return 0;
                }
                final int startOff = endOff + segCountX2 + 2;
                final int startCode = FreetypeScalerImpl.u16(data, startOff + seg * 2);
                if (cp < startCode) {
                    return 0;
                }
                final int deltaOff = startOff + segCountX2;
                final int idDelta = FreetypeScalerImpl.s16(data, deltaOff + seg * 2);
                final int rangeOffBase = deltaOff + segCountX2;
                final int idRangeOffset = FreetypeScalerImpl.u16(data, rangeOffBase + seg * 2);
                if (idRangeOffset == 0) {
                    return (cp + idDelta) & 0xffff;
                }
                final int glyphIndexOff = rangeOffBase + seg * 2 + idRangeOffset
                    + (cp - startCode) * 2;
                final int glyph = FreetypeScalerImpl.u16(data, glyphIndexOff);
                if (glyph != 0) {
                    return (glyph + idDelta) & 0xffff;
                }
                return 0;
            }
            if (format == 0) {
                return (cp < 256) ? (data[subOff + 6 + cp] & 0xff) : 0;
            }
            return 0;
        }

        @Override
        public int getNumGlyphs() {
            return numGlyphs;
        }

        @Override
        public void charsToGlyphs(int count, char[] unicodes, int[] glyphs) {
            for (int i = 0; i < count; i++) {
                glyphs[i] = rawGlyph(unicodes[i]);
            }
        }

        @Override
        public boolean charsToGlyphsNS(int count, char[] unicodes, int[] glyphs) {
            boolean all = true;
            for (int i = 0; i < count; i++) {
                final int g = rawGlyph(unicodes[i]);
                glyphs[i] = g;
                if (g == missingGlyph) {
                    all = false;
                }
            }
            return all;
        }

        @Override
        public void charsToGlyphs(int count, int[] unicodes, int[] glyphs) {
            for (int i = 0; i < count; i++) {
                glyphs[i] = rawGlyph(unicodes[i]);
            }
        }
    }

    /** Reads the FontScaler's nativeScaler handle (package-private access). */
    private static final class FontScalerAccess {
        private FontScalerAccess() {
        }

        static long scalerId(FontScaler sc) {
            return sc.nativeScaler;
        }
    }
}
