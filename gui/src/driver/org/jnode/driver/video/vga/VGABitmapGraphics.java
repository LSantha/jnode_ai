/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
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
 
package org.jnode.driver.video.vga;

import java.awt.Rectangle;
import java.awt.image.Raster;

import org.jnode.awt.util.AbstractBitmapGraphics;
import org.jnode.awt.util.AwtUtils;
import org.jnode.driver.video.Surface;
import org.jnode.driver.video.vgahw.VgaConstants;

/**
 * Planar 640x480x16 VGA backing store.
 * <p>
 * Every primitive normalizes the Graphics Controller state before
 * writing (write mode 0, set/reset disabled, GC3=0) and performs
 * read-modify-write in software against the shadow (below).
 * <p>
 * GC3=0x18 (REPLACE on spec) does not behave as REPLACE on
 * VirtualBox's VGA (empirically it ORs with the plane latches,
 * like GC3=0). A CPU write in write mode 0 computes
 * {@code latch | cpuData}, where the latches hold the bytes from
 * the most recent CPU read. The old driver read hardware memory
 * for cursor backdrops and BDF blending, poisoning the latch and
 * turning later fills/text white. Here the latch stays at the
 * zero loaded by the mode-set font save (StandardVGA) and
 * hardware is never read again (the shadow serves all
 * read-modify-write), so OR writes of
 * fully computed bytes are exact. GC1/GC5/GC3 leakage between
 * primitives (e.g. XOR shape draws poisoning later blits) is
 * likewise eliminated by normalizing at entry.
 * <p>
 * A RAM shadow of the four planes mirrors every write. CPU reads
 * from VGA memory proved unreliable on VirtualBox (0xFF or
 * nibble-rotated bytes depending on GC6), so all read-modify-write
 * merges, cursor backdrop saves, copyArea snapshots and pixel
 * readbacks use the shadow instead of the hardware. The shadow
 * starts zeroed, matching the mode-set clear in StandardVGA.
 */
public class VGABitmapGraphics extends AbstractBitmapGraphics implements VgaConstants {

    /** GC3 function select: OR (bits 4-3 = 00), rotate 0. The
     *  latches are kept at zero (see class javadoc), so OR of a
     *  fully computed byte is exact. */
    private static final int GC3_OR = 0x00;

    private final StandardVGAIO vgaIO;
    /** Plane-major mirror of VGA memory: plane * planeSize + offset. */
    private final byte[] shadow;
    private final int planeSize;
    private byte[] segBuffer;
    private byte[] segBuffer2;
    private boolean argbCacheValid;
    private int lastArgb;
    private int lastIndex;

    /**
     * @param vga
     * @param vgaIO
     * @param width
     * @param height
     * @param offset
     * @param bytesPerLine
     */
    public VGABitmapGraphics(StandardVGA vga, StandardVGAIO vgaIO, int width, int height,
                             int offset, int bytesPerLine) {
        super(vga.getVgaMem(), width, height, offset, bytesPerLine);
        this.vgaIO = vgaIO;
        this.planeSize = bytesPerLine * height;
        this.shadow = new byte[4 * planeSize];
    }

    protected void doCopyArea(int x, int y, int width, int height, int dx, int dy) {
        copyAreaPlanar(x, y, width, height, x + dx, y + dy);
    }

    /**
     * Planar copy of a rectangle (the {@code AbstractBitmapGraphics}
     * final copyArea does a raw single-plane mem.copy, leaving the
     * other planes stale). The source is snapshotted per plane first
     * so overlapping copies are safe; destination edge bytes are
     * merged in software.
     */
    public void copyAreaPlanar(int srcX, int srcY, int w, int h, int dstX, int dstY) {
        if (srcX < 0) {
            w += srcX;
            dstX -= srcX;
            srcX = 0;
        }
        if (srcY < 0) {
            h += srcY;
            dstY -= srcY;
            srcY = 0;
        }
        if (dstX < 0) {
            srcX -= dstX;
            w += dstX;
            dstX = 0;
        }
        if (dstY < 0) {
            srcY -= dstY;
            h += dstY;
            dstY = 0;
        }
        w = Math.min(w, Math.min(width - srcX, width - dstX));
        h = Math.min(h, Math.min(height - srcY, height - dstY));
        if (w <= 0 || h <= 0) {
            return;
        }

        final int srcFirstByte = srcX >> 3;
        final int srcBpr = (((srcX & 7) + w) + 7) >> 3;
        final int dstFirstByte = dstX >> 3;
        final int dstBpr = (((dstX & 7) + w) + 7) >> 3;
        final byte[] snap = new byte[4 * h * srcBpr];
        final byte[] dstBuf = ensureSeg(dstBpr);
        final byte[] dstRead = ensureSeg2(dstBpr);
        final byte[] cover = new byte[dstBpr];
        for (int i = 0; i < dstBpr; i++) {
            cover[i] = (byte) coverMask(dstFirstByte + i, dstX, dstX + w);
        }

        beginWrite();
        for (int plane = 0; plane < 4; plane++) {
            final int planeOfs = plane * h * srcBpr;
            for (int row = 0; row < h; row++) {
                readPlane(plane, getOffset(srcFirstByte << 3, srcY + row), snap,
                    planeOfs + row * srcBpr, srcBpr);
            }
        }
        for (int plane = 0; plane < 4; plane++) {
            vgaIO.setSEQ(2, 1 << plane);
            final int planeOfs = plane * h * srcBpr;
            for (int row = 0; row < h; row++) {
                for (int i = 0; i < dstBpr; i++) {
                    dstBuf[i] = 0;
                }
                final int snapRow = planeOfs + row * srcBpr;
                for (int col = 0; col < w; col++) {
                    final int srcPos = (srcX & 7) + col;
                    if (((snap[snapRow + (srcPos >> 3)] >> (7 - (srcPos & 7))) & 1) != 0) {
                        final int dstPos = (dstX & 7) + col;
                        dstBuf[dstPos >> 3] |= (byte) getBit(dstX + col);
                    }
                }
                final int ofs = getOffset(dstFirstByte << 3, dstY + row);
                readPlane(plane, ofs, dstRead, 0, dstBpr);
                for (int i = 0; i < dstBpr; i++) {
                    final int m = cover[i] & 0xFF;
                    dstRead[i] = (byte) ((dstRead[i] & ~m) | (dstBuf[i] & m));
                }
                writePlane(plane, ofs, dstRead, 0, dstBpr);
            }
        }
        endWrite();
    }

    protected void doDrawImage(Raster src, int srcX, int srcY, int dstX, int dstY, int width,
                               int height) {
        beginWrite();
        final int dstShift = dstX & 7;
        final int pWidth = (dstShift + width + 7) >> 3;
        final boolean fullBytes = (dstShift == 0) && ((width & 7) == 0);
        final int dstFirstByte = dstX >> 3;
        final byte[] plane0 = new byte[pWidth];
        final byte[] plane1 = new byte[pWidth];
        final byte[] plane2 = new byte[pWidth];
        final byte[] plane3 = new byte[pWidth];
        final byte[][] planes = {plane0, plane1, plane2, plane3};
        final byte[] buf = new byte[width];
        final byte[] dstBuf = ensureSeg(pWidth);
        for (int row = 0; row < height; row++) {
            final int y = dstY + row;
            src.getDataElements(srcX, srcY + row, width, 1, buf);
            for (int col = 0; col < width; col++) {
                final int bit = getBit(dstX + col);
                final int pixel = buf[col] & 0xFF;
                final int i = (dstShift + col) >> 3;
                if ((pixel & 0x01) != 0) {
                    plane0[i] |= bit;
                }
                if ((pixel & 0x02) != 0) {
                    plane1[i] |= bit;
                }
                if ((pixel & 0x04) != 0) {
                    plane2[i] |= bit;
                }
                if ((pixel & 0x08) != 0) {
                    plane3[i] |= bit;
                }
            }

            final int dstOfs = getOffset(dstX, y);
            for (int plane = 0; plane < 4; plane++) {
                vgaIO.setSEQ(2, 1 << plane);
                final byte[] pb = planes[plane];
                if (fullBytes) {
                    writePlane(plane, dstOfs, pb, 0, pWidth);
                } else {
                    readPlane(plane, dstOfs, dstBuf, 0, pWidth);
                    for (int i = 0; i < pWidth; i++) {
                        final int m = coverMask(dstFirstByte + i, dstX, dstX + width);
                        dstBuf[i] = (byte) ((dstBuf[i] & ~m) | (pb[i] & m));
                    }
                    writePlane(plane, dstOfs, dstBuf, 0, pWidth);
                }
            }

            for (int i = 0; i < pWidth; i++) {
                plane0[i] = 0;
                plane1[i] = 0;
                plane2[i] = 0;
                plane3[i] = 0;
            }
        }
        endWrite();
    }

    protected void doDrawImage(Raster src, int srcX, int srcY, int dstX, int dstY, int width,
                               int height, int bgColor) {
        //TODO use bgColor parameter
        doDrawImage(src, srcX, srcY, dstX, dstY, width, height);
    }

    protected void doDrawLine(int x, int y, int lineWidth, int color, int mode) {
        if (lineWidth <= 0) {
            return;
        }
        final int index = indexOf(color);
        final boolean xor = (mode == Surface.XOR_MODE);
        beginWrite();
        for (int plane = 0; plane < 4; plane++) {
            vgaIO.setSEQ(2, 1 << plane);
            drawLinePlane(x, y, lineWidth, plane, index, xor);
        }
        endWrite();
    }

    @Override
    protected void doFillRect(int x, int y, int width, int height, int color, int mode) {
        if (width <= 0 || height <= 0) {
            return;
        }
        final int index = indexOf(color);
        final boolean xor = (mode == Surface.XOR_MODE);
        beginWrite();
        // Plane-outer: only four SEQ/GC4 switches for the whole rect.
        for (int plane = 0; plane < 4; plane++) {
            vgaIO.setSEQ(2, 1 << plane);
            for (int row = 0; row < height; row++) {
                drawLinePlane(x, y + row, width, plane, index, xor);
            }
        }
        endWrite();
    }

    protected void doDrawPixels(int x, int y, int count, int color, int mode) {
        //TODO (do)DrawLine/(do)doDrawPixels appear to be duplicates at higher level => remove one
        doDrawLine(x, y, count, color, mode);
    }

    protected void doDrawAlphaRaster(Raster raster, int srcX, int srcY, int dstX, int dstY,
                                     int width, int height, int color) {
        // 16-color planar mode cannot blend coverage; draw every
        // covered pixel in the foreground color (previously the
        // coverage bytes were drawn as palette indices, which made
        // TTF text invisible). Packed per row like doDrawImage so a
        // glyph row costs 4 bulk writes, not one register setup per
        // pixel.
        final int index = indexOf(color);
        final int dstShift = dstX & 7;
        final int pWidth = (dstShift + width + 7) >> 3;
        final byte[] buf = new byte[width];
        final byte[] cover = new byte[pWidth];
        final byte[] dstBuf = ensureSeg(pWidth);
        beginWrite();
        for (int row = 0; row < height; row++) {
            raster.getDataElements(srcX, srcY + row, width, 1, buf);
            boolean any = false;
            for (int i = 0; i < pWidth; i++) {
                cover[i] = 0;
            }
            for (int col = 0; col < width; col++) {
                if ((buf[col] & 0xFF) > 0) {
                    cover[(dstShift + col) >> 3] |= (byte) getBit(dstX + col);
                    any = true;
                }
            }
            if (!any) {
                continue;
            }
            final int dstOfs = getOffset(dstX, dstY + row);
            for (int plane = 0; plane < 4; plane++) {
                vgaIO.setSEQ(2, 1 << plane);
                readPlane(plane, dstOfs, dstBuf, 0, pWidth);
                if (((index >> plane) & 1) != 0) {
                    for (int i = 0; i < pWidth; i++) {
                        dstBuf[i] |= cover[i];
                    }
                } else {
                    for (int i = 0; i < pWidth; i++) {
                        dstBuf[i] &= (byte) ~cover[i];
                    }
                }
                writePlane(plane, dstOfs, dstBuf, 0, pWidth);
            }
        }
        endWrite();
    }

    public int doGetPixel(int x, int y) {
        // Read the pixel back from the shadow planes: plane p holds
        // bit p of the palette index. The software cursor needs this
        // to save/restore the screen area under the pointer.
        final int offset = getOffset(x, y);
        final int bit = getBit(x);
        int index = 0;
        for (int plane = 0; plane < 4; plane++) {
            if ((shadow[plane * planeSize + offset] & bit) != 0) {
                index |= (1 << plane);
            }
        }
        return VGADriver.COLOR_MODEL.getRGB(index);
    }

    public int[] doGetPixels(Rectangle r) {
        // Plane-outer with bulk row reads: one read-map switch per
        // plane and one getBytes per row, instead of four register
        // switches and a getByte per pixel (the software cursor
        // saves its backdrop through here on every mouse move).
        final int[] indices = new int[r.width * r.height];
        if (r.width <= 0 || r.height <= 0) {
            return indices;
        }
        final int firstByte = r.x >> 3;
        final int bytesPerRow = (((r.x & 7) + r.width) + 7) >> 3;
        final byte[] rowBuf = new byte[bytesPerRow];
        for (int plane = 0; plane < 4; plane++) {
            final int bit = 1 << plane;
            for (int row = 0; row < r.height; row++) {
                readPlane(plane, getOffset(firstByte << 3, r.y + row), rowBuf, 0, bytesPerRow);
                final int rowBase = row * r.width;
                for (int col = 0; col < r.width; col++) {
                    final int pos = (r.x & 7) + col;
                    if (((rowBuf[pos >> 3] >> (7 - (pos & 7))) & 1) != 0) {
                        indices[rowBase + col] |= bit;
                    }
                }
            }
        }
        final int[] result = new int[indices.length];
        for (int i = 0; i < indices.length; i++) {
            result[i] = VGADriver.COLOR_MODEL.getRGB(indices[i]);
        }
        return result;
    }

    /**
     * Bulk-write ARGB (or palette-index) pixels. Used by the
     * software cursor for backdrop restore; the generic fallback
     * painted pixel by pixel through doDrawLine register setup,
     * which made mouse movement during paints crawl.
     */
    public void doSetPixels(int[] pixels, Rectangle r) {
        if (r.width <= 0 || r.height <= 0) {
            return;
        }
        final int dstShift = r.x & 7;
        final int pWidth = (dstShift + r.width + 7) >> 3;
        final int dstFirstByte = r.x >> 3;
        final boolean fullBytes = (dstShift == 0) && ((r.width & 7) == 0);
        final byte[] plane0 = new byte[pWidth];
        final byte[] plane1 = new byte[pWidth];
        final byte[] plane2 = new byte[pWidth];
        final byte[] plane3 = new byte[pWidth];
        final byte[][] planes = {plane0, plane1, plane2, plane3};
        final byte[] dstBuf = ensureSeg(pWidth);
        beginWrite();
        for (int row = 0; row < r.height; row++) {
            for (int col = 0; col < r.width; col++) {
                final int idx = indexOf(pixels[row * r.width + col]);
                final int bit = getBit(r.x + col);
                final int i = (dstShift + col) >> 3;
                if ((idx & 0x01) != 0) plane0[i] |= bit;
                if ((idx & 0x02) != 0) plane1[i] |= bit;
                if ((idx & 0x04) != 0) plane2[i] |= bit;
                if ((idx & 0x08) != 0) plane3[i] |= bit;
            }
            final int dstOfs = getOffset(r.x, r.y + row);
            for (int plane = 0; plane < 4; plane++) {
                vgaIO.setSEQ(2, 1 << plane);
                final byte[] pb = planes[plane];
                if (fullBytes) {
                    writePlane(plane, dstOfs, pb, 0, pWidth);
                } else {
                    readPlane(plane, dstOfs, dstBuf, 0, pWidth);
                    for (int i = 0; i < pWidth; i++) {
                        final int m = coverMask(dstFirstByte + i, r.x, r.x + r.width);
                        dstBuf[i] = (byte) ((dstBuf[i] & ~m) | (pb[i] & m));
                    }
                    writePlane(plane, dstOfs, dstBuf, 0, pWidth);
                }
            }
            for (int i = 0; i < pWidth; i++) {
                plane0[i] = 0;
                plane1[i] = 0;
                plane2[i] = 0;
                plane3[i] = 0;
            }
        }
        endWrite();
    }

    @Override
    protected int getBytesForWidth(int width) {
        return (width * bytesPerLine) / this.width;
    }

    @Override
    protected int getOffset(int x, int y) {
        return y * 80 + (x >> 3);
    }

    private int getBit(int x) {
        return 0x80 >> (x & 7);
    }

    /**
     * Bit mask of the covered pixels within one plane byte.
     *
     * @param byteIdx byte column (x >> 3)
     * @param x first covered pixel x
     * @param xEnd covered pixel range end (exclusive)
     */
    private static int coverMask(int byteIdx, int x, int xEnd) {
        final int lo = Math.max(x, byteIdx << 3);
        final int hi = Math.min(xEnd, (byteIdx << 3) + 8);
        if (hi <= lo) {
            return 0;
        }
        final int startBit = lo & 7;
        final int count = hi - lo;
        return ((1 << count) - 1) << (8 - startBit - count);
    }

    /**
     * Palette index for a color reaching this layer: either an
     * already-converted palette index (shape/fill paths, alpha byte
     * clear) or an ARGB value (software cursor, BDF blending).
     */
    private int indexOf(int color) {
        if ((color & 0xFF000000) != 0) {
            if (!argbCacheValid || color != lastArgb) {
                lastArgb = color;
                lastIndex = AwtUtils.getClosestColorIndex(VGADriver.COLOR_MODEL, color);
                argbCacheValid = true;
            }
            return lastIndex;
        }
        return color & 0x0F;
    }

    private void beginWrite() {
        vgaIO.setGRAF(5, 0); // write mode 0
        vgaIO.setGRAF(1, 0); // set/reset disabled: CPU data used
        vgaIO.setGRAF(3, GC3_OR);
        vgaIO.setGRAF(8, 0xFF); // masking done in software
    }

    private void endWrite() {
        vgaIO.setSEQ(2, 0x0F);
        vgaIO.setGRAF(4, 0);
        vgaIO.setGRAF(8, 0xFF);
    }

    private byte[] ensureSeg(int n) {
        if (segBuffer == null || segBuffer.length < n) {
            segBuffer = new byte[n];
        }
        return segBuffer;
    }

    private byte[] ensureSeg2(int n) {
        if (segBuffer2 == null || segBuffer2.length < n) {
            segBuffer2 = new byte[n];
        }
        return segBuffer2;
    }

    /**
     * Write one plane of one horizontal run. SEQ2 must already
     * select {@code plane}; GC state must be begun.
     */
    private void drawLinePlane(int x, int y, int lineWidth, int plane, int index, boolean xor) {
        final boolean bit = ((index >> plane) & 1) != 0;
        if (xor && !bit) {
            return; // XOR with a 0 plane bit is the identity
        }
        final int xEnd = x + lineWidth;
        final int firstByte = x >> 3;
        final int segLen = ((xEnd - 1) >> 3) - firstByte + 1;
        final byte[] buf = ensureSeg(segLen);
        final int ofs = getOffset(x, y);
        if (!xor && (x & 7) == 0 && (xEnd & 7) == 0) {
            // Fully covered bytes: no read-modify-write needed.
            final byte v = (byte) (bit ? 0xFF : 0x00);
            for (int i = 0; i < segLen; i++) {
                buf[i] = v;
            }
        } else {
            readPlane(plane, ofs, buf, 0, segLen);
            for (int i = 0; i < segLen; i++) {
                final int m = coverMask(firstByte + i, x, xEnd);
                if (xor) {
                    buf[i] ^= (byte) m;
                } else if (bit) {
                    buf[i] |= (byte) m;
                } else {
                    buf[i] &= (byte) ~m;
                }
            }
        }
        writePlane(plane, ofs, buf, 0, segLen);
    }

    /** Read a plane segment from the shadow (never from hardware). */
    private void readPlane(int plane, int ofs, byte[] dst, int dstOfs, int len) {
        System.arraycopy(shadow, plane * planeSize + ofs, dst, dstOfs, len);
    }

    /** Write a plane segment to hardware and mirror it in the shadow. */
    private void writePlane(int plane, int ofs, byte[] src, int srcOfs, int len) {
        mem.setBytes(src, srcOfs, ofs, len);
        System.arraycopy(src, srcOfs, shadow, plane * planeSize + ofs, len);
    }
}
