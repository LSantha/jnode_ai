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
import sun.java2d.loops.FillRect;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.SurfaceType;

/**
 * Direct FillRect loop for BufImgSurfaceData destinations,
 * registered for the solid-color combos SunGraphics2D
 * requests. Bypasses FillRect.General, which delegates to
 * MaskFill.General and allocates a temporary BufferedImage
 * plus SurfaceData for every single fillRect call.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeFillRect extends FillRect {
    static {
        GraphicsPrimitive[] primitives = {
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            // Opaque colour + SrcOver with COMP_ISCOPY resolves to the
            // synthesised CompositeType.OpaqueSrcOverNoEa in
            // SurfaceData.getFillCompositeType (the usual opaque fill
            // state) - without a match the generic SetFillRectANY loop
            // was used.
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgbPre),
            // TYPE_INT_RGB destinations (RepaintManager tiles, compatible
            // images on VESA).
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeFillRect(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntRgb),
        };
        GraphicsPrimitiveMgr.register(primitives);
    }

    public JNodeFillRect(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        return new JNodeFillRect(srctype, comptype, dsttype);
    }

    public void FillRect(SunGraphics2D sg2d, SurfaceData dest, int x, int y, int w, int h) {
        if (!(dest instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeFillRect: unsupported destination");
        }
        final BufferedImage dbi = (BufferedImage) ((BufImgSurfaceData) dest).getDestination();
        final Color col = sg2d.getColor();
        // Clamp to destination bounds (callers pre-clip, but the
        // raster may be a subimage with its own origin).
        if (x < 0) {
            w += x;
            x = 0;
        }
        if (y < 0) {
            h += y;
            y = 0;
        }
        w = Math.min(w, dbi.getWidth() - x);
        h = Math.min(h, dbi.getHeight() - y);
        if ((w <= 0) || (h <= 0)) {
            return;
        }
        final WritableRaster ras = dbi.getRaster();
        final ColorModel cm = dbi.getColorModel();
        final int colA = col.getAlpha();
        final java.awt.Composite comp = sg2d.getComposite();
        float compAlpha = 1.0f;
        boolean srcRule = false;
        boolean clearRule = false;
        if (comp instanceof java.awt.AlphaComposite) {
            final java.awt.AlphaComposite ac = (java.awt.AlphaComposite) comp;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == java.awt.AlphaComposite.SRC);
            clearRule = (ac.getRule() == java.awt.AlphaComposite.CLEAR);
        }
        final boolean opaqueResult = (colA == 255) && (compAlpha == 1.0f);
        if ((ras.getDataBuffer() instanceof DataBufferInt)
                && (ras.getSampleModel() instanceof SinglePixelPackedSampleModel)
                && (cm instanceof DirectColorModel)
                && (ras.getMinX() == 0) && (ras.getMinY() == 0)) {
            final DirectColorModel dcm = (DirectColorModel) cm;
            final int[] data = ((DataBufferInt) ras.getDataBuffer()).getData();
            final int stride = ((SinglePixelPackedSampleModel) ras.getSampleModel()).getScanlineStride();
            final int packed;
            if (clearRule) {
                packed = 0;
            } else if (srcRule && !opaqueResult) {
                // SRC with composite alpha < 1 (or translucent
                // colour): stored alpha is the effective alpha,
                // RGB premultiplied when the destination is.
                final int ea255 = clamp255(colA * compAlpha);
                int sr = (col.getRGB() >> 16) & 0xff;
                int sg = (col.getRGB() >> 8) & 0xff;
                int sb = col.getRGB() & 0xff;
                if (dcm.isAlphaPremultiplied()) {
                    sr = sr * ea255 / 255;
                    sg = sg * ea255 / 255;
                    sb = sb * ea255 / 255;
                }
                packed = packWith(dcm.getAlphaMask(), dcm.getRedMask(),
                    dcm.getGreenMask(), dcm.getBlueMask(),
                    Integer.numberOfTrailingZeros(dcm.getAlphaMask()),
                    Integer.numberOfTrailingZeros(dcm.getRedMask()),
                    Integer.numberOfTrailingZeros(dcm.getGreenMask()),
                    Integer.numberOfTrailingZeros(dcm.getBlueMask()),
                    ea255, sr, sg, sb);
            } else {
                packed = pack(dcm, col);
            }
            if (clearRule || opaqueResult || srcRule) {
                for (int row = 0; row < h; row++) {
                    final int off = (y + row) * stride + x;
                    java.util.Arrays.fill(data, off, off + w, packed);
                }
            } else {
                final int sr = (col.getRGB() >> 16) & 0xff;
                final int sg = (col.getRGB() >> 8) & 0xff;
                final int sb = col.getRGB() & 0xff;
                final float ea = colA * compAlpha;
                final float invF = 1.0f - ea / 255.0f;
                final float srea = sr * ea / 255.0f;
                final float sgea = sg * ea / 255.0f;
                final float sbea = sb * ea / 255.0f;
                final int aMask = dcm.getAlphaMask();
                final int rMask = dcm.getRedMask();
                final int gMask = dcm.getGreenMask();
                final int bMask = dcm.getBlueMask();
                final int aShift = Integer.numberOfTrailingZeros(aMask);
                final int rShift = Integer.numberOfTrailingZeros(rMask);
                final int gShift = Integer.numberOfTrailingZeros(gMask);
                final int bShift = Integer.numberOfTrailingZeros(bMask);
                for (int row = 0; row < h; row++) {
                    int off = (y + row) * stride + x;
                    for (int i = 0; i < w; i++, off++) {
                        final int dpix = data[off];
                        final int dA = (aMask != 0) ? ((dpix & aMask) >>> aShift) : 255;
                        final int dR = (rMask != 0) ? ((dpix & rMask) >> rShift) : 0;
                        final int dG = (gMask != 0) ? ((dpix & gMask) >> gShift) : 0;
                        final int dB = (bMask != 0) ? ((dpix & bMask) >> bShift) : 0;
                        final float dAF = dA / 255.0f;
                        final int outR = clamp255(srea + dR * dAF * invF);
                        final int outG = clamp255(sgea + dG * dAF * invF);
                        final int outB = clamp255(sbea + dB * dAF * invF);
                        final int outA = clamp255(ea + dA * invF);
                        data[off] = packWith(aMask, rMask, gMask, bMask,
                            aShift, rShift, gShift, bShift, outA, outR, outG, outB);
                    }
                }
            }
            return;
        }
        // Generic fallback through ARGB pixel arrays.
        final int[] px = new int[w * h];
        if (clearRule) {
            java.util.Arrays.fill(px, 0);
        } else if (opaqueResult || srcRule) {
            final int ea255 = srcRule ? clamp255(colA * compAlpha) : 255;
            java.util.Arrays.fill(px, (ea255 << 24) | (col.getRGB() & 0x00ffffff));
        } else {
            final int[] dstPx = dbi.getRGB(x, y, w, h, null, 0, w);
            final float ea = colA * compAlpha;
            final float inv = 1.0f - ea / 255.0f;
            for (int i = 0; i < px.length; i++) {
                final int dpix = dstPx[i];
                final int dA = (dpix >>> 24) & 0xff;
                final float dAF = dA / 255.0f;
                final int outR = clamp255(((col.getRGB() >> 16) & 0xff) * ea / 255.0f
                    + ((dpix >> 16) & 0xff) * dAF * inv);
                final int outG = clamp255(((col.getRGB() >> 8) & 0xff) * ea / 255.0f
                    + ((dpix >> 8) & 0xff) * dAF * inv);
                final int outB = clamp255((col.getRGB() & 0xff) * ea / 255.0f
                    + (dpix & 0xff) * dAF * inv);
                final int outA = clamp255(ea + dA * inv);
                px[i] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            }
        }
        dbi.setRGB(x, y, w, h, px, 0, w);
    }

    private static int pack(DirectColorModel dcm, Color col) {
        return packWith(dcm.getAlphaMask(), dcm.getRedMask(), dcm.getGreenMask(), dcm.getBlueMask(),
            Integer.numberOfTrailingZeros(dcm.getAlphaMask()),
            Integer.numberOfTrailingZeros(dcm.getRedMask()),
            Integer.numberOfTrailingZeros(dcm.getGreenMask()),
            Integer.numberOfTrailingZeros(dcm.getBlueMask()),
            col.getAlpha(),
            (col.getRGB() >> 16) & 0xff, (col.getRGB() >> 8) & 0xff, col.getRGB() & 0xff);
    }

    private static int packWith(int aMask, int rMask, int gMask, int bMask,
            int aShift, int rShift, int gShift, int bShift,
            int a, int r, int g, int b) {
        int out = 0;
        if (aMask != 0) {
            out |= (a << aShift) & aMask;
        }
        if (rMask != 0) {
            out |= (r << rShift) & rMask;
        }
        if (gMask != 0) {
            out |= (g << gShift) & gMask;
        }
        if (bMask != 0) {
            out |= (b << bShift) & bMask;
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
