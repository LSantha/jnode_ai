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

package org.jnode.awt.java2d.loops;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import sun.awt.image.BufImgSurfaceData;
import sun.java2d.SunGraphics2D;
import sun.java2d.SurfaceData;
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.FillSpans;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.SurfaceType;
import sun.java2d.pipe.SpanIterator;

/**
 * Direct FillSpans loop for BufImgSurfaceData destinations:
 * iterates the SpanIterator (our Java ShapeSpanIterator
 * implementation) and fills each span with the solid paint
 * color directly on the destination raster.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeFillSpans extends FillSpans {
    static {
        GraphicsPrimitive[] primitives = {
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillSpans(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntRgb),
        };
        GraphicsPrimitiveMgr.register(primitives);
    }

    public JNodeFillSpans(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        if (CompositeType.Xor.equals(comptype)) {
            throw new InternalError("Cannot construct FillSpans for XOR mode");
        }
        return new JNodeFillSpans(srctype, comptype, dsttype);
    }

    public void FillSpans(SunGraphics2D sg2d, SurfaceData dest, SpanIterator si) {
        if (!(dest instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeFillSpans: unsupported destination");
        }
        final BufferedImage dbi = (BufferedImage) ((BufImgSurfaceData) dest).getDestination();
        final Color col = (sg2d.getPaint() instanceof Color)
            ? (Color) sg2d.getPaint() : sg2d.getColor();
        float compAlpha = 1.0f;
        boolean srcRule = false;
        boolean clearRule = false;
        if (sg2d.getComposite() instanceof java.awt.AlphaComposite) {
            final java.awt.AlphaComposite ac = (java.awt.AlphaComposite) sg2d.getComposite();
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == java.awt.AlphaComposite.SRC);
            clearRule = (ac.getRule() == java.awt.AlphaComposite.CLEAR);
        }
        final int colA = col.getAlpha();
        final boolean opaqueResult = (colA == 255) && (compAlpha == 1.0f);
        final WritableRaster ras = dbi.getRaster();
        final ColorModel cm = dbi.getColorModel();
        final boolean intPath = (ras.getDataBuffer() instanceof DataBufferInt)
            && (ras.getSampleModel() instanceof SinglePixelPackedSampleModel)
            && (cm instanceof DirectColorModel)
            && (ras.getMinX() == 0) && (ras.getMinY() == 0);
        final int[] spanbox = new int[4];
        if (intPath) {
            final DirectColorModel dcm = (DirectColorModel) cm;
            final int[] data = ((DataBufferInt) ras.getDataBuffer()).getData();
            final int stride = ((SinglePixelPackedSampleModel) ras.getSampleModel()).getScanlineStride();
            final int packedA = clearRule ? 0
                : (srcRule ? clamp255(colA * compAlpha) : colA);
            int pr = (col.getRGB() >> 16) & 0xff;
            int pg = (col.getRGB() >> 8) & 0xff;
            int pb = col.getRGB() & 0xff;
            if (srcRule && !clearRule && dcm.isAlphaPremultiplied()) {
                pr = pr * packedA / 255;
                pg = pg * packedA / 255;
                pb = pb * packedA / 255;
            }
            final int packed = clearRule ? 0 : pack(dcm,
                Integer.numberOfTrailingZeros(dcm.getAlphaMask()),
                Integer.numberOfTrailingZeros(dcm.getRedMask()),
                Integer.numberOfTrailingZeros(dcm.getGreenMask()),
                Integer.numberOfTrailingZeros(dcm.getBlueMask()), packedA,
                pr, pg, pb);
            while (si.nextSpan(spanbox)) {
                final int x0 = Math.max(0, spanbox[0]);
                final int y0 = Math.max(0, spanbox[1]);
                final int x1 = Math.min(dbi.getWidth(), spanbox[2]);
                final int y1 = Math.min(dbi.getHeight(), spanbox[3]);
                if ((x1 <= x0) || (y1 <= y0)) {
                    continue;
                }
                if (clearRule || opaqueResult || srcRule) {
                    for (int y = y0; y < y1; y++) {
                        final int off = y * stride + x0;
                        java.util.Arrays.fill(data, off, off + (x1 - x0), packed);
                    }
                } else {
                    blendSpanInt(data, stride, dcm, col, compAlpha, x0, y0, x1, y1);
                }
            }
            return;
        }
        while (si.nextSpan(spanbox)) {
            final int x0 = Math.max(0, spanbox[0]);
            final int y0 = Math.max(0, spanbox[1]);
            final int x1 = Math.min(dbi.getWidth(), spanbox[2]);
            final int y1 = Math.min(dbi.getHeight(), spanbox[3]);
            final int w = x1 - x0;
            final int h = y1 - y0;
            if ((w <= 0) || (h <= 0)) {
                continue;
            }
            final int[] px = new int[w * h];
            if (clearRule) {
                java.util.Arrays.fill(px, 0);
            } else if (opaqueResult || srcRule) {
                final int ea255 = srcRule ? clamp255(colA * compAlpha) : 255;
                java.util.Arrays.fill(px, (ea255 << 24) | (col.getRGB() & 0x00ffffff));
            } else {
                final int[] dstPx = dbi.getRGB(x0, y0, w, h, null, 0, w);
                final float ea = colA * compAlpha;
                final float inv = 1.0f - ea / 255.0f;
                for (int i = 0; i < px.length; i++) {
                    final int dpix = dstPx[i];
                    final int dA = (dpix >>> 24) & 0xff;
                    final float dAF = dA / 255.0f;
                    final int outA = clamp255(ea + dA * inv);
                    final int outR = clamp255(((col.getRGB() >> 16) & 0xff) * ea / 255.0f
                        + ((dpix >> 16) & 0xff) * dAF * inv);
                    final int outG = clamp255(((col.getRGB() >> 8) & 0xff) * ea / 255.0f
                        + ((dpix >> 8) & 0xff) * dAF * inv);
                    final int outB = clamp255((col.getRGB() & 0xff) * ea / 255.0f
                        + (dpix & 0xff) * dAF * inv);
                    px[i] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
                }
            }
            dbi.setRGB(x0, y0, w, h, px, 0, w);
        }
    }

    private static void blendSpanInt(int[] data, int stride, DirectColorModel dcm,
                                     Color col, float compAlpha,
                                     int x0, int y0, int x1, int y1) {
        final int aMask = dcm.getAlphaMask();
        final int rMask = dcm.getRedMask();
        final int gMask = dcm.getGreenMask();
        final int bMask = dcm.getBlueMask();
        final int aShift = Integer.numberOfTrailingZeros(aMask);
        final int rShift = Integer.numberOfTrailingZeros(rMask);
        final int gShift = Integer.numberOfTrailingZeros(gMask);
        final int bShift = Integer.numberOfTrailingZeros(bMask);
        final boolean premultDst = (aMask != 0) && dcm.isAlphaPremultiplied();
        final float ea = col.getAlpha() * compAlpha;
        final float inv = 1.0f - ea / 255.0f;
        final int sR = (col.getRGB() >> 16) & 0xff;
        final int sG = (col.getRGB() >> 8) & 0xff;
        final int sB = col.getRGB() & 0xff;
        final float sRea = sR * ea / 255.0f;
        final float sGea = sG * ea / 255.0f;
        final float sBea = sB * ea / 255.0f;
        for (int y = y0; y < y1; y++) {
            int off = y * stride + x0;
            for (int x = x0; x < x1; x++, off++) {
                final int dpix = data[off];
                final int dA = (aMask != 0) ? ((dpix & aMask) >>> aShift) : 255;
                final int outA = clamp255(ea + dA * inv);
                final int outR;
                final int outG;
                final int outB;
                if (premultDst) {
                    outR = clamp255(sRea + ((dpix & rMask) >> rShift) * inv);
                    outG = clamp255(sGea + ((dpix & gMask) >> gShift) * inv);
                    outB = clamp255(sBea + ((dpix & bMask) >> bShift) * inv);
                } else {
                    final float dAF = dA / 255.0f;
                    final float pr = sRea + ((dpix & rMask) >> rShift) * dAF * inv;
                    final float pg = sGea + ((dpix & gMask) >> gShift) * inv;
                    final float pb = sBea + ((dpix & bMask) >> bShift) * inv;
                    if (outA > 0) {
                        outR = clamp255(pr * 255.0f / outA);
                        outG = clamp255(pg * 255.0f / outA);
                        outB = clamp255(pb * 255.0f / outA);
                    } else {
                        outR = 0;
                        outG = 0;
                        outB = 0;
                    }
                }
                data[off] = pack(dcm, aShift, rShift, gShift, bShift, outA, outR, outG, outB);
            }
        }
    }

    private static int pack(DirectColorModel dcm, int aShift, int rShift, int gShift, int bShift,
                            int a, int r, int g, int b) {
        int out = 0;
        if (dcm.getAlphaMask() != 0) {
            out |= (a << aShift) & dcm.getAlphaMask();
        }
        if (dcm.getRedMask() != 0) {
            out |= (r << rShift) & dcm.getRedMask();
        }
        if (dcm.getGreenMask() != 0) {
            out |= (g << gShift) & dcm.getGreenMask();
        }
        if (dcm.getBlueMask() != 0) {
            out |= (b << bShift) & dcm.getBlueMask();
        }
        return out;
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }
}
