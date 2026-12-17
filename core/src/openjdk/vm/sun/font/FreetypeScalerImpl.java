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

import java.awt.geom.AffineTransform;
import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import sun.awt.SunHints;
import sun.java2d.pisces.PiscesRenderingEngine;
import sun.java2d.pipe.AATileGenerator;
import sun.java2d.pipe.Region;
import sun.misc.Unsafe;

/**
 * Java implementation of the FreetypeFontScaler native
 * contract (see NativeFreetypeFontScaler), plus the
 * StrikeCache glyph-cache description and the null-scaler
 * glyph image (see NativeStrikeCache/NativeNullFontScaler).
 *
 * This is the upstream architecture with the C freetype
 * scaler replaced by a Java equivalent: table access goes
 * through TrueTypeFont's own readBlock/readBytes (upstream
 * file access), char-to-glyph through its Java mapper,
 * outlines are parsed from the glyf table, and glyph
 * rasterization uses the upstream Pisces AA tile generator
 * (unhinted coverage, like Pisces shape rendering).
 * Glyph image structs use the layout described by
 * describeCache() below and live in Unsafe.allocateMemory
 * blocks owned by the scaler context that produced them;
 * they are freed on disposeNativeScaler. The managed byte
 * is set so StrikeCache's cache-free path skips them.
 *
 * Kept out of the Native* stub classes: stub-dispatched
 * methods fault on same-class calls in this VM (observed
 * with ShapeSpanIterator), so stubs delegate here with a
 * single external call.
 */
final class FreetypeScalerImpl {

    // Glyph-info struct layout (byte offsets). Header is
    // zero-padded to HDR_SIZE; pixel data follows inline
    // and the pixel-pointer field points at it.
    private static final int HDR_SIZE = 64;
    private static final int OFF_ADV_X = 0;
    private static final int OFF_ADV_Y = 4;
    private static final int OFF_W = 8;
    private static final int OFF_H = 10;
    private static final int OFF_ROWBYTES = 12;
    private static final int OFF_TLX = 16;
    private static final int OFF_TLY = 20;
    private static final int OFF_PIXPTR = 24;
    private static final int OFF_CELL = 28;
    private static final int OFF_MANAGED = 32;

    private FreetypeScalerImpl() {
    }

    private static Unsafe unsafe() {
        return StrikeCache.unsafe;
    }

    // -- StrikeCache description / null glyph -------------------------------

    private static long invisibleGlyphPtr;

    static synchronized long invisibleGlyphPtr() {
        if (invisibleGlyphPtr == 0L) {
            invisibleGlyphPtr = allocateGlyphStruct(0.0f, 0.0f, 0, 0, 0,
                0.0f, 0.0f, null);
        }
        return invisibleGlyphPtr;
    }

    static void describeCache(long[] desc) {
        desc[0] = 4; // nativeAddressSize (32-bit guest)
        desc[1] = HDR_SIZE; // glyphInfoSize
        desc[2] = OFF_ADV_X;
        desc[3] = OFF_ADV_Y;
        desc[4] = OFF_W;
        desc[5] = OFF_H;
        desc[6] = OFF_ROWBYTES;
        desc[7] = OFF_TLX;
        desc[8] = OFF_TLY;
        desc[9] = OFF_PIXPTR;
        desc[10] = invisibleGlyphPtr();
        desc[11] = OFF_CELL;
        desc[12] = OFF_MANAGED;
    }

    static long nullScalerContext() {
        return invisibleGlyphPtr();
    }

    static long nullGlyphImage() {
        return invisibleGlyphPtr();
    }

    private static long allocateGlyphStruct(float advX, float advY,
            int w, int h, int rowBytes, float topLeftX, float topLeftY,
            byte[] bitmap) {
        final Unsafe u = unsafe();
        final int bmpLen = (bitmap == null) ? 0 : bitmap.length;
        // +4 tail padding so the final int write stays in-bounds.
        final long ptr = u.allocateMemory(HDR_SIZE + bmpLen + 4);
        // allocateMemory blocks are not guaranteed zeroed.
        u.putFloat(ptr + OFF_ADV_X, advX);
        u.putFloat(ptr + OFF_ADV_Y, advY);
        u.putChar(ptr + OFF_W, (char) w);
        u.putChar(ptr + OFF_H, (char) h);
        u.putChar(ptr + OFF_ROWBYTES, (char) rowBytes);
        u.putFloat(ptr + OFF_TLX, topLeftX);
        u.putFloat(ptr + OFF_TLY, topLeftY);
        u.putInt(ptr + OFF_PIXPTR, (int) (ptr + HDR_SIZE));
        u.putInt(ptr + OFF_CELL, 0);
        u.putByte(ptr + OFF_MANAGED, (byte) 1);
        if (bmpLen > 0) {
            // Write via int-sized stores (putInt on raw
            // addresses is the verified-working primitive here;
            // copyMemory from a byte[] base with offset 0 reads
            // the object header, and putByte on raw addresses
            // did not reach memory - both observed in-guest).
            final int ints = bmpLen >> 2;
            for (int i = 0; i < ints; i++) {
                final int o = i << 2;
                final int v = (bitmap[o] & 0xff) | ((bitmap[o + 1] & 0xff) << 8)
                    | ((bitmap[o + 2] & 0xff) << 16) | ((bitmap[o + 3] & 0xff) << 24);
                u.putInt(ptr + HDR_SIZE + o, v);
            }
            int tail = 0;
            int shift = 0;
            for (int i = ints << 2; i < bmpLen; i++) {
                tail |= (bitmap[i] & 0xff) << shift;
                shift += 8;
            }
            if (shift > 0) {
                u.putInt(ptr + HDR_SIZE + (ints << 2), tail);
            }
        }
        if (bmpLen > 0) {
                    }
        return ptr;
    }

    // -- parsed font --------------------------------------------------------

    private static final class GlyphData {
        GeneralPath path; // font units, y-up
        List<Point2D.Float> points; // font units, stored order
    }

    private static final class ParsedFont {
        final MemTrueTypeFont memFont;
        final int unitsPerEm;
        final int numGlyphs;
        final int ascender;
        final int descender;
        final int lineGap;
        final int advanceWidthMax;
        final int[] advances; // numGlyphs, font units
        final int[] loca; // numGlyphs+1, glyf offsets
        final byte[] glyf;
        final Map<Integer, GlyphData> glyphCache =
            new HashMap<Integer, GlyphData>();

        ParsedFont(Font2D font2d) {
            if (!(font2d instanceof MemTrueTypeFont)) {
                throw new IllegalArgumentException("not a MemTrueTypeFont");
            }
            memFont = (MemTrueTypeFont) font2d;
            final byte[] fontData = memFont.data;
            final int[] headE = tableEntry(fontData, TrueTypeFont.headTag);
            final int[] maxpE = tableEntry(fontData, TrueTypeFont.maxpTag);
            final int[] hheaE = tableEntry(fontData, TrueTypeFont.hheaTag);
            final int[] hmtxE = tableEntry(fontData, TrueTypeFont.hmtxTag);
            final int[] locaE = tableEntry(fontData, TrueTypeFont.locaTag);
            final int[] glyfE = tableEntry(fontData, TrueTypeFont.glyfTag);
            if ((headE == null) || (maxpE == null) || (hheaE == null)
                    || (hmtxE == null) || (locaE == null) || (glyfE == null)) {
                throw new IllegalArgumentException("missing font tables");
            }
            final byte[] head = readTable(fontData, headE);
            final byte[] maxp = readTable(fontData, maxpE);
            final byte[] hhea = readTable(fontData, hheaE);
            final byte[] hmtx = readTable(fontData, hmtxE);
            final byte[] locaRaw = readTable(fontData, locaE);
            glyf = readTable(fontData, glyfE);
            unitsPerEm = u16(head, 18);
            final int locFormat = s16(head, 50);
            numGlyphs = u16(maxp, 4);
            ascender = s16(hhea, 4);
            descender = s16(hhea, 6);
            lineGap = s16(hhea, 8);
            advanceWidthMax = u16(hhea, 10);
            final int numHMetrics = u16(hhea, 34);
            if (unitsPerEm <= 0 || numGlyphs <= 0 || numHMetrics <= 0) {
                throw new IllegalArgumentException("bad font metrics");
            }
            advances = new int[numGlyphs];
            for (int g = 0; g < numGlyphs; g++) {
                final int m = Math.min(g, numHMetrics - 1);
                advances[g] = u16(hmtx, m * 4);
            }
            loca = new int[numGlyphs + 1];
            if (locFormat == 0) {
                for (int g = 0; g <= numGlyphs; g++) {
                    loca[g] = u16(locaRaw, g * 2) * 2;
                }
            } else {
                for (int g = 0; g <= numGlyphs; g++) {
                    loca[g] = (int) u32(locaRaw, g * 4);
                }
            }
        }

        private static byte[] readTable(byte[] fontData, int[] e) {
            if (e[0] < 0 || e[0] + e[1] > fontData.length) {
                throw new IllegalArgumentException("short font table");
            }
            final byte[] copy = new byte[e[1]];
            System.arraycopy(fontData, e[0], copy, 0, e[1]);
            return copy;
        }

        int advanceUnits(int gid) {
            return ((gid >= 0) && (gid < advances.length)) ? advances[gid] : 0;
        }

        synchronized GlyphData glyphData(int gid) {
            final Integer key = Integer.valueOf(gid);
            GlyphData gd = glyphCache.get(key);
            if (gd == null) {
                gd = parseGlyph(gid, 0);
                glyphCache.put(key, gd);
            }
            return gd;
        }

        private GlyphData parseGlyph(int gid, int depth) {
            final GlyphData gd = new GlyphData();
            gd.path = new GeneralPath();
            gd.points = new ArrayList<Point2D.Float>();
            if ((gid < 0) || (gid >= numGlyphs) || (depth > 6)) {
                return gd;
            }
            final int off = loca[gid];
            final int len = loca[gid + 1] - off;
            if (len <= 0 || off + len > glyf.length) {
                return gd;
            }
            final int nContours = s16(glyf, off);
            if (nContours >= 0) {
                parseSimple(gd, off, nContours);
            } else {
                parseComposite(gd, off, depth);
            }
            return gd;
        }

        private void parseSimple(GlyphData gd, int off, int nContours) {
            int p = off + 10;
            final int[] endPts = new int[nContours];
            for (int i = 0; i < nContours; i++) {
                endPts[i] = u16(glyf, p);
                p += 2;
            }
            final int instrLen = u16(glyf, p);
            p += 2 + instrLen;
            final int total = (nContours > 0) ? endPts[nContours - 1] + 1 : 0;
            final byte[] flags = new byte[total];
            int fi = 0;
            while (fi < total) {
                final int f = glyf[p++] & 0xff;
                flags[fi++] = (byte) f;
                if ((f & 0x08) != 0 && fi < total) {
                    final int rep = glyf[p++] & 0xff;
                    for (int r = 0; r < rep && fi < total; r++) {
                        flags[fi++] = (byte) f;
                    }
                }
            }
            final int[] xs = new int[total];
            int cur = 0;
            for (int i = 0; i < total; i++) {
                final int f = flags[i] & 0xff;
                if ((f & 0x02) != 0) {
                    final int v = glyf[p++] & 0xff;
                    cur += ((f & 0x10) != 0) ? v : -v;
                } else if ((f & 0x10) == 0) {
                    cur += s16(glyf, p);
                    p += 2;
                }
                xs[i] = cur;
            }
            final int[] ys = new int[total];
            cur = 0;
            for (int i = 0; i < total; i++) {
                final int f = flags[i] & 0xff;
                if ((f & 0x04) != 0) {
                    final int v = glyf[p++] & 0xff;
                    cur += ((f & 0x20) != 0) ? v : -v;
                } else if ((f & 0x20) == 0) {
                    cur += s16(glyf, p);
                    p += 2;
                }
                ys[i] = cur;
            }
            final boolean[] onCurve = new boolean[total];
            for (int i = 0; i < total; i++) {
                onCurve[i] = (flags[i] & 0x01) != 0;
                gd.points.add(new Point2D.Float(xs[i], ys[i]));
            }
            int start = 0;
            for (int c = 0; c < nContours; c++) {
                final int end = endPts[c];
                buildContourPath(gd.path, xs, ys, onCurve, start, end);
                start = end + 1;
            }
        }

        private void buildContourPath(GeneralPath path, int[] xs, int[] ys,
                boolean[] onCurve, int start, int end) {
            final int n = end - start + 1;
            if (n <= 0) {
                return;
            }
            // Cyclic sequence beginning at an on-curve point,
            // with the start repeated at the end (index cnt).
            final float[] sx = new float[n + 2];
            final float[] sy = new float[n + 2];
            final boolean[] son = new boolean[n + 2];
            final int cnt;
            if (onCurve[start]) {
                cnt = n;
                for (int i = 0; i < n; i++) {
                    sx[i] = xs[start + i];
                    sy[i] = ys[start + i];
                    son[i] = onCurve[start + i];
                }
            } else if (onCurve[end]) {
                cnt = n;
                sx[0] = xs[end];
                sy[0] = ys[end];
                son[0] = true;
                for (int i = 1; i < n; i++) {
                    sx[i] = xs[start + i - 1];
                    sy[i] = ys[start + i - 1];
                    son[i] = onCurve[start + i - 1];
                }
            } else {
                cnt = n + 1;
                sx[0] = (xs[end] + xs[start]) * 0.5f;
                sy[0] = (ys[end] + ys[start]) * 0.5f;
                son[0] = true;
                for (int i = 1; i <= n; i++) {
                    sx[i] = xs[start + i - 1];
                    sy[i] = ys[start + i - 1];
                    son[i] = onCurve[start + i - 1];
                }
            }
            sx[cnt] = sx[0];
            sy[cnt] = sy[0];
            son[cnt] = true;
            path.moveTo(sx[0], sy[0]);
            int i = 1;
            while (i < cnt) {
                if (son[i]) {
                    path.lineTo(sx[i], sy[i]);
                    i++;
                } else {
                    final int j = i + 1;
                    if (son[j]) {
                        path.quadTo(sx[i], sy[i], sx[j], sy[j]);
                        i = j + 1;
                    } else {
                        path.quadTo(sx[i], sy[i],
                            (sx[i] + sx[j]) * 0.5f, (sy[i] + sy[j]) * 0.5f);
                        i = j;
                    }
                }
            }
            path.closePath();
        }

        private void parseComposite(GlyphData gd, int off, int depth) {
            int p = off + 10;
            while (true) {
                final int compFlags = u16(glyf, p);
                final int compGid = u16(glyf, p + 2);
                p += 4;
                int dx = 0;
                int dy = 0;
                if ((compFlags & 0x0001) != 0) {
                    if ((compFlags & 0x0002) != 0) {
                        dx = s16(glyf, p);
                        dy = s16(glyf, p + 2);
                        p += 4;
                    } else {
                        dx = glyf[p];
                        dy = glyf[p + 1];
                        p += 2;
                    }
                } else {
                    p += ((compFlags & 0x0002) != 0) ? 4 : 2;
                    // point-matching args unsupported (offset 0,0)
                }
                final AffineTransform at = new AffineTransform();
                if ((compFlags & 0x0008) != 0) {
                    final double s = f2dot14(s16(glyf, p));
                    p += 2;
                    at.scale(s, s);
                } else if ((compFlags & 0x0040) != 0) {
                    final double sx = f2dot14(s16(glyf, p));
                    final double sy = f2dot14(s16(glyf, p + 2));
                    p += 4;
                    at.scale(sx, sy);
                } else if ((compFlags & 0x0080) != 0) {
                    final double sx = f2dot14(s16(glyf, p));
                    final double s01 = f2dot14(s16(glyf, p + 2));
                    final double s10 = f2dot14(s16(glyf, p + 4));
                    final double sy = f2dot14(s16(glyf, p + 6));
                    p += 8;
                    at.setTransform(sx, s10, s01, sy, 0.0, 0.0);
                }
                final GlyphData comp = parseGlyph(compGid, depth + 1);
                final GeneralPath cp = (GeneralPath) comp.path.clone();
                cp.transform(at);
                cp.transform(AffineTransform.getTranslateInstance(dx, dy));
                gd.path.append(cp, false);
                for (int i = 0; i < comp.points.size(); i++) {
                    final Point2D.Float fp = comp.points.get(i);
                    final double[] dst = new double[2];
                    at.transform(new double[] {fp.x, fp.y, 0.0, 0.0}, 0,
                        dst, 0, 1);
                    gd.points.add(new Point2D.Float(
                        (float) dst[0] + dx, (float) dst[1] + dy));
                }
                if ((compFlags & 0x0020) == 0) {
                    break;
                }
            }
            if (p + 1 < glyf.length) {
                // trailing instructions if flag 0x0100 was set on
                // the last component are ignored (no hinting)
            }
        }

        private static double f2dot14(int v) {
            return v / 16384.0;
        }
    }

    // -- scaler contexts ------------------------------------------------------

    private static final class ScalerEntry {
        final ParsedFont font;
        final List<Long> contextIds = new ArrayList<Long>();

        ScalerEntry(ParsedFont font) {
            this.font = font;
        }
    }

    private static final class Ctx {
        final ScalerEntry scaler;
        final double[] matrix; // [m00, m10, m01, m11]
        final int aaHint;
        final int fmHint;
        final float boldness;
        final float italic;
        final Map<Integer, Long> glyphPtrs = new HashMap<Integer, Long>();

        Ctx(ScalerEntry scaler, double[] matrix, int aaHint, int fmHint,
                float boldness, float italic) {
            this.scaler = scaler;
            this.matrix = (matrix == null) ? new double[] {1, 0, 0, 1}
                : new double[] {matrix[0], matrix[1], matrix[2], matrix[3]};
            this.aaHint = aaHint;
            this.fmHint = fmHint;
            this.boldness = boldness;
            this.italic = italic;
        }

        // The scaler matrix (glyphTx) maps font units to
        // device pixels through pt size only; the division by
        // unitsPerEm happens in the native freetype scaler up
        // stream, so it must happen here.
        private double sx() {
            return matrix[0] / scaler.font.unitsPerEm;
        }

        private double sy10() {
            return matrix[1] / scaler.font.unitsPerEm;
        }

        private double sx01() {
            return matrix[2] / scaler.font.unitsPerEm;
        }

        private double sy() {
            return matrix[3] / scaler.font.unitsPerEm;
        }

        AffineTransform transform() {
            // The glyphTx matrix is a plain positive (y-up) scale;
            // the C freetype rasterizer performs the y-flip into
            // its device bitmap internally. Pisces renders in AWT
            // device space (y-down), so negate the y components:
            // glyph coordinates run from the baseline upward and
            // must paint above the pen origin.
            final AffineTransform tx = new AffineTransform(
                sx(), -sy10(), -sx01(), -sy(), 0.0, 0.0);
            if (italic != 0.0f) {
                // algorithmic oblique shear (approximation of
                // the freetype synthetic italic skew)
                final AffineTransform shear = new AffineTransform(
                    1.0, 0.0, italic * 0.36, 1.0, 0.0, 0.0);
                shear.concatenate(tx);
                return shear;
            }
            return tx;
        }

        double advanceX(int advUnits) {
            return sx() * advUnits;
        }

        double advanceY(int advUnits) {
            return sy10() * advUnits;
        }
    }

    private static final Map<Long, ScalerEntry> SCALERS =
        new IdentityHashMap<Long, ScalerEntry>();
    private static final Map<Long, Ctx> CONTEXTS =
        new IdentityHashMap<Long, Ctx>();
    private static long nextId = 1L;

    private static synchronized long nextId() {
        return nextId++;
    }

    private static Ctx context(long ctxId) {
        synchronized (FreetypeScalerImpl.class) {
            return CONTEXTS.get(Long.valueOf(ctxId));
        }
    }

    static long initScaler(Font2D font, int type) {
        if (type != 1) { // TRUETYPE_FONT
            return 0L;
        }
        try {
            final ParsedFont pf = new ParsedFont(font);
            final long id;
            synchronized (FreetypeScalerImpl.class) {
                id = nextId();
                SCALERS.put(Long.valueOf(id), new ScalerEntry(pf));
            }
            return id;
        } catch (Throwable t) {
            return 0L;
        }
    }

    static long createScalerContext(long scalerId, double[] matrix,
            int aa, int fm, float boldness, float italic) {
        final ScalerEntry entry;
        synchronized (FreetypeScalerImpl.class) {
            entry = SCALERS.get(Long.valueOf(scalerId));
        }
        if (entry == null) {
            return nullScalerContext();
        }
        final Ctx ctx = new Ctx(entry, matrix, aa, fm, boldness, italic);
        final long id;
        synchronized (FreetypeScalerImpl.class) {
            id = nextId();
            CONTEXTS.put(Long.valueOf(id), ctx);
            entry.contextIds.add(Long.valueOf(id));
        }
        return id;
    }

    static void disposeScaler(long scalerId) {
        final List<Long> ctxIds;
        synchronized (FreetypeScalerImpl.class) {
            final ScalerEntry entry = SCALERS.remove(Long.valueOf(scalerId));
            if (entry == null) {
                return;
            }
            ctxIds = new ArrayList<Long>(entry.contextIds);
        }
        final Unsafe u = unsafe();
        synchronized (FreetypeScalerImpl.class) {
            for (int i = 0; i < ctxIds.size(); i++) {
                final Ctx ctx = CONTEXTS.remove(ctxIds.get(i));
                if (ctx != null) {
                    for (Long ptr : ctx.glyphPtrs.values()) {
                        try {
                            u.freeMemory(ptr.longValue());
                        } catch (Throwable ignored) {
                        }
                    }
                    ctx.glyphPtrs.clear();
                }
            }
        }
    }

    static int numGlyphs(long scalerId) {
        final ScalerEntry entry;
        synchronized (FreetypeScalerImpl.class) {
            entry = SCALERS.get(Long.valueOf(scalerId));
        }
        return (entry == null) ? 0 : entry.font.numGlyphs;
    }

    static long unitsPerEm(long scalerId) {
        final ScalerEntry entry;
        synchronized (FreetypeScalerImpl.class) {
            entry = SCALERS.get(Long.valueOf(scalerId));
        }
        return (entry == null) ? 0L : entry.font.unitsPerEm;
    }

    static int missingGlyphCode(long scalerId) {
        return 0;
    }

    static int glyphCode(long scalerId, char ch) {
        final ScalerEntry entry;
        synchronized (FreetypeScalerImpl.class) {
            entry = SCALERS.get(Long.valueOf(scalerId));
        }
        if (entry == null) {
            return 0;
        }
        try {
            return entry.font.memFont.getMapper().charToGlyph(ch) & 0xffff;
        } catch (Throwable t) {
            return 0;
        }
    }

    static long layoutTableCache(long scalerId) {
        return 0L;
    }

    // -- per-context operations ----------------------------------------------

    static StrikeMetrics fontMetrics(long ctxId) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return new StrikeMetrics(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
        final ParsedFont f = ctx.scaler.font;
        final double m00 = ctx.sx();
        final double m10 = ctx.sy10();
        final double m01 = ctx.sx01();
        final double m11 = ctx.sy();
        return new StrikeMetrics(
            (float) (m01 * f.ascender), (float) (m11 * f.ascender),
            (float) (m01 * f.descender), (float) (m11 * f.descender),
            0.0f, 0.0f,
            (float) (m01 * f.lineGap), (float) (m11 * f.lineGap),
            (float) (m00 * f.advanceWidthMax), (float) (m10 * f.advanceWidthMax));
    }

    static float glyphAdvance(long ctxId, int glyphCode) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return 0.0f;
        }
        return (float) ctx.advanceX(ctx.scaler.font.advanceUnits(glyphCode));
    }

    static void glyphMetrics(long ctxId, int glyphCode,
            Point2D.Float metrics) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            metrics.x = 0.0f;
            metrics.y = 0.0f;
            return;
        }
        final int adv = ctx.scaler.font.advanceUnits(glyphCode);
        metrics.x = (float) ctx.advanceX(adv);
        metrics.y = (float) ctx.advanceY(adv);
    }

    static Rectangle2D.Float glyphOutlineBounds(long ctxId, int glyphCode) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return new Rectangle2D.Float(0, 0, 0, 0);
        }
        final GeneralPath dev = deviceOutline(ctx, glyphCode);
        final Rectangle2D b = dev.getBounds2D();
        return new Rectangle2D.Float((float) b.getMinX(), (float) b.getMinY(),
            (float) b.getWidth(), (float) b.getHeight());
    }

    static GeneralPath glyphOutline(long ctxId, int glyphCode,
            float x, float y) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return new GeneralPath();
        }
        final GeneralPath dev = deviceOutline(ctx, glyphCode);
        if ((x != 0.0f) || (y != 0.0f)) {
            dev.transform(AffineTransform.getTranslateInstance(x, y));
        }
        return dev;
    }

    static GeneralPath glyphVectorOutline(long ctxId, int[] glyphs,
            int numGlyphs, float x, float y) {
        final Ctx ctx = context(ctxId);
        final GeneralPath result = new GeneralPath();
        if (ctx == null) {
            return result;
        }
        double penX = x;
        double penY = y;
        for (int i = 0; i < numGlyphs; i++) {
            final int gid = glyphs[i];
            final GeneralPath dev = deviceOutline(ctx, gid);
            dev.transform(AffineTransform.getTranslateInstance(penX, penY));
            result.append(dev, false);
            final int adv = ctx.scaler.font.advanceUnits(gid);
            penX += ctx.advanceX(adv);
            penY += ctx.advanceY(adv);
        }
        return result;
    }

    static Point2D.Float glyphPoint(long ctxId, int glyphCode, int ptNumber) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return null;
        }
        final GlyphData gd = ctx.scaler.font.glyphData(glyphCode);
        if ((ptNumber < 0) || (ptNumber >= gd.points.size())) {
            return null;
        }
        final Point2D.Float p = gd.points.get(ptNumber);
        final double[] dst = new double[2];
        ctx.transform().transform(new double[] {p.x, p.y, 0.0, 0.0}, 0, dst, 0, 1);
        return new Point2D.Float((float) dst[0], (float) dst[1]);
    }

    private static GeneralPath deviceOutline(Ctx ctx, int glyphCode) {
        final GlyphData gd = ctx.scaler.font.glyphData(glyphCode);
        final GeneralPath dev = (GeneralPath) gd.path.clone();
        dev.transform(ctx.transform());
        return dev;
    }

    // Simple LTR layout for SunLayoutEngine.nativeLayout:
    // one glyph per code point, positions accumulated from
    // user-space strike advances (the C implementation does
    // OpenType shaping here; complex scripts fall back to
    // this unshaped order - noted limitation).
    static void nativeLayout(Font2D font, FontStrike strike, float[] mat,
            int gmask, int baseIndex,
            char[] chars, int offset, int limit, int min, int max,
            int script, int lang, int typoFlags,
            Point2D.Float pt, GlyphLayout.GVData data,
            long upem, long layoutTables) {
        float penX = (pt != null) ? pt.x : 0.0f;
        float penY = (pt != null) ? pt.y : 0.0f;
        int count = 0;
        int i = offset;
        while (i < limit) {
            final char c1 = chars[i];
            final int cp;
            if (Character.isHighSurrogate(c1) && i + 1 < limit
                    && Character.isLowSurrogate(chars[i + 1])) {
                cp = Character.toCodePoint(c1, chars[i + 1]);
                i += 2;
            } else {
                cp = c1;
                i++;
            }
            final int gid = font.getMapper().charToGlyph(cp);
            if (count >= data._glyphs.length) {
                data.grow();
            }
            data._glyphs[count] = gid;
            data._positions[count * 2] = penX;
            data._positions[count * 2 + 1] = penY;
            data._indices[count] = count;
            final float adv = strike.getGlyphAdvance(gid);
            penX += adv;
            count++;
        }
        if (data._positions.length > count * 2 + 1) {
            data._positions[count * 2] = penX;
            data._positions[count * 2 + 1] = penY;
        }
        data._count = count;
    }

    static CharToGlyphMapper mapperForScaler(long ctxId) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return null;
        }
        return ctx.scaler.font.memFont.getMapper();
    }

    static long glyphImage(long ctxId, int glyphCode) {
        final Ctx ctx = context(ctxId);
        if (ctx == null) {
            return invisibleGlyphPtr();
        }
        synchronized (ctx) {
            final Long cached = ctx.glyphPtrs.get(Integer.valueOf(glyphCode));
            if (cached != null) {
                return cached.longValue();
            }
            final long ptr = rasterizeGlyph(ctx, glyphCode);
            ctx.glyphPtrs.put(Integer.valueOf(glyphCode), Long.valueOf(ptr));
            return ptr;
        }
    }

    private static long rasterizeGlyph(Ctx ctx, int glyphCode) {
        final ParsedFont font = ctx.scaler.font;
        final int advUnits = font.advanceUnits(glyphCode);
        final float advX = (float) ctx.advanceX(advUnits);
        final float advY = (float) ctx.advanceY(advUnits);
        final GeneralPath dev = deviceOutline(ctx, glyphCode);
        final Rectangle2D b = dev.getBounds2D();
        if (b.isEmpty()) {
            return allocateGlyphStruct(advX, advY, 0, 0, 0, 0.0f, 0.0f, null);
        }
        final int x0 = (int) Math.floor(b.getMinX());
        final int y0 = (int) Math.floor(b.getMinY());
        final int x1 = (int) Math.ceil(b.getMaxX());
        final int y1 = (int) Math.ceil(b.getMaxY());
        final int w = x1 - x0;
        final int h = y1 - y0;
        if ((w <= 0) || (h <= 0) || (w > 0xffff) || (h > 0xffff)
                || ((long) w * h > (1L << 22))) {
            // Also guards int overflow of w*h (two 16-bit
            // dimensions can overflow) which failed array
            // allocation with a bogus size (observed in-guest
            // as OOM in allocPrimitiveArray).
            return allocateGlyphStruct(advX, advY, 0, 0, 0, 0.0f, 0.0f, null);
        }
        final byte[] bitmap = new byte[w * h];
        rasterizePisces(dev, x0, y0, w, h, bitmap);
        // Threshold to 1-bit for AA-off requests. Unsigned
// comparison: coverage bytes >= 128 are negative as Java
// bytes, so a signed compare mapped them all to 0.
if (ctx.aaHint == SunHints.INTVAL_TEXT_ANTIALIAS_OFF) {
            for (int i = 0; i < bitmap.length; i++) {
                bitmap[i] = ((bitmap[i] & 0xff) > 127) ? (byte) 0xff : (byte) 0;
            }
        }
        return allocateGlyphStruct(advX, advY, w, h, w,
            (float) x0, (float) y0, bitmap);
    }

    private static PiscesRenderingEngine piscesEngine;
    private static boolean piscesTried;

    private static PiscesRenderingEngine piscesEngine() {
        if (!piscesTried) {
            piscesTried = true;
            try {
                piscesEngine = new PiscesRenderingEngine();
            } catch (Throwable t) {
                piscesEngine = null;
            }
        }
        return piscesEngine;
    }

    private static void rasterizePisces(GeneralPath dev, int x0, int y0,
            int w, int h, byte[] bitmap) {
        final PiscesRenderingEngine engine = piscesEngine();
        if (engine == null) {
            return;
        }
        AATileGenerator aatg = null;
        try {
            final Region clip = Region.getInstanceXYWH(x0, y0, w, h);
            final int[] bbox = new int[4];
            aatg = engine.getAATileGenerator(dev,
                new AffineTransform(), clip, null, false, false, bbox);
            if (aatg == null) {
                return;
            }
            final int tw = aatg.getTileWidth();
            final int th = aatg.getTileHeight();
            byte[] tile = null;
            for (int y = bbox[1]; y < bbox[3]; y += th) {
                for (int x = bbox[0]; x < bbox[2]; x += tw) {
                    final int typical = aatg.getTypicalAlpha();
                    final int cw = Math.min(tw, bbox[2] - x);
                    final int ch = Math.min(th, bbox[3] - y);
                    if (typical == 0xff) {
                        for (int row = 0; row < ch; row++) {
                            final int dstOff = (y + row - y0) * w + (x - x0);
                            for (int col = 0; col < cw; col++) {
                                final int di = dstOff + col;
                                if ((di >= 0) && (di < bitmap.length)) {
                                    bitmap[di] = (byte) 0xff;
                                }
                            }
                        }
                    } else if (typical != 0) {
                        if (tile == null) {
                            tile = new byte[tw * th];
                        }
                        aatg.getAlpha(tile, 0, tw);
                        for (int row = 0; row < ch; row++) {
                            final int dstOff = (y + row - y0) * w + (x - x0);
                            final int srcOff = row * tw;
                            for (int col = 0; col < cw; col++) {
                                final int di = dstOff + col;
                                if ((di >= 0) && (di < bitmap.length)) {
                                    bitmap[di] = tile[srcOff + col];
                                }
                            }
                        }
                    }
                    aatg.nextTile();
                }
            }
        } catch (Throwable t) {
            // leave whatever was rasterized so far (zeros on failure)
        } finally {
            if (aatg != null) {
                try {
                    aatg.dispose();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // -- big-endian table readers (bounds-checked) ----------------------------

    /** @return {offset, length} of the table with the given tag, or null. */
    static int[] tableEntry(byte[] data, int tag) {
        if (data == null || data.length < 12) {
            return null;
        }
        final int numTables = u16(data, 4);
        for (int i = 0; i < numTables; i++) {
            final int rec = 12 + i * 16;
            if (rec + 16 > data.length) {
                return null;
            }
            final int tableTag = (int) u32(data, rec);
            if (tableTag == tag) {
                return new int[] {(int) u32(data, rec + 8), (int) u32(data, rec + 12)};
            }
        }
        return null;
    }

    static int u16(byte[] b, int off) {
        if (off < 0 || off + 1 >= b.length) {
            return 0;
        }
        return ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
    }

    static int s16(byte[] b, int off) {
        return (short) u16(b, off);
    }

    static long u32(byte[] b, int off) {
        if (off < 0 || off + 3 >= b.length) {
            return 0L;
        }
        return ((long) (b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
            | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
    }
}
