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
import java.awt.Composite;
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
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.MaskFill;
import sun.java2d.loops.SurfaceType;

/**
 * Direct MaskFill loop for BufImgSurfaceData destinations,
 * registered for the solid-color combos SunGraphics2D
 * requests. Bypasses MaskFill.General, which allocates a
 * temporary BufferedImage plus SurfaceData and blits it
 * through MaskBlit for every single tile/glyph mask.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeMaskFill extends MaskFill {
    static {
        GraphicsPrimitive[] primitives = {
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntArgbPre),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntArgbPre),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntArgbPre),
            // Opaque colour + SrcOver with COMP_ISCOPY: getFillCompositeType()
            // synthesises CompositeType.OpaqueSrcOverNoEa for this (the usual
            // state of an opaque fill). Without a match getMaskFill()
            // returned null and the AA pipe fell back to the slow
            // AAPaintViaShape path (and never set sg2d.loops).
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntArgbPre),
            // TYPE_INT_RGB destinations: the RepaintManager tiles and
            // compatible images on VESA.
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.SrcOver, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.OpaqueColor, CompositeType.OpaqueSrcOverNoEa, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcNoEa, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOverNoEa, SurfaceType.IntRgb),
            new JNodeMaskFill(SurfaceType.AnyColor, CompositeType.SrcOver, SurfaceType.IntRgb),
        };
        GraphicsPrimitiveMgr.register(primitives);
    }

    public JNodeMaskFill(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        if (SurfaceType.OpaqueColor.equals(srctype) || SurfaceType.AnyColor.equals(srctype)) {
            if (CompositeType.Xor.equals(comptype)) {
                throw new InternalError("Cannot construct MaskFill for XOR mode");
            }
            return new JNodeMaskFill(srctype, comptype, dsttype);
        }
        throw new InternalError("MaskFill can only fill with colors");
    }

    public void MaskFill(SunGraphics2D sg2d, SurfaceData sData, Composite comp,
                         int x, int y, int w, int h,
                         byte[] mask, int maskoff, int maskscan) {
        if (!(sData instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeMaskFill: unsupported destination");
        }
        final BufferedImage dbi = (BufferedImage) ((BufImgSurfaceData) sData).getDestination();
        final Color col = sg2d.getColor();
        final int srcA0 = col.getAlpha();
        final int sR = (col.getRGB() >> 16) & 0xff;
        final int sG = (col.getRGB() >> 8) & 0xff;
        final int sB = col.getRGB() & 0xff;
        float compAlpha = 1.0f;
        boolean srcRule = false;
        boolean clearRule = false;
        if (comp instanceof java.awt.AlphaComposite) {
            final java.awt.AlphaComposite ac = (java.awt.AlphaComposite) comp;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == java.awt.AlphaComposite.SRC);
            clearRule = (ac.getRule() == java.awt.AlphaComposite.CLEAR);
        }
        // Clamp to destination, adjusting loop origin accordingly
        // (mask index is computed from the original x/y below).
        int cx0 = x;
        int cy0 = y;
        int cw = w;
        int ch = h;
        if (cx0 < 0) {
            cw += cx0;
            cx0 = 0;
        }
        if (cy0 < 0) {
            ch += cy0;
            cy0 = 0;
        }
        cw = Math.min(cw, dbi.getWidth() - cx0);
        ch = Math.min(ch, dbi.getHeight() - cy0);
        if ((cw <= 0) || (ch <= 0)) {
            return;
        }
        final WritableRaster ras = dbi.getRaster();
        final ColorModel cm = dbi.getColorModel();
        if ((ras.getDataBuffer() instanceof DataBufferInt)
                && (ras.getSampleModel() instanceof SinglePixelPackedSampleModel)
                && (cm instanceof DirectColorModel)
                && (ras.getMinX() == 0) && (ras.getMinY() == 0)) {
            final DirectColorModel dcm = (DirectColorModel) cm;
            final int[] data = ((DataBufferInt) ras.getDataBuffer()).getData();
            final int stride = ((SinglePixelPackedSampleModel) ras.getSampleModel()).getScanlineStride();
            final int aMask = dcm.getAlphaMask();
            final int rMask = dcm.getRedMask();
            final int gMask = dcm.getGreenMask();
            final int bMask = dcm.getBlueMask();
            final int aShift = Integer.numberOfTrailingZeros(aMask);
            final int rShift = Integer.numberOfTrailingZeros(rMask);
            final int gShift = Integer.numberOfTrailingZeros(gMask);
            final int bShift = Integer.numberOfTrailingZeros(bMask);
            final boolean premultDst = (aMask != 0) && dcm.isAlphaPremultiplied();
            if ((mask == null) && (srcA0 == 255) && (compAlpha == 1.0f)) {
                final int packedFull = pack(aMask, rMask, gMask, bMask,
                    aShift, rShift, gShift, bShift, 255, sR, sG, sB);
                for (int row = 0; row < ch; row++) {
                    final int off = (cy0 + row) * stride + cx0;
                    java.util.Arrays.fill(data, off, off + cw, packedFull);
                }
                return;
            }
            // Run-length scan: with a fully opaque source the
            // coverage-255 interior (almost all of an AA shape)
            // becomes plain Arrays.fill runs, coverage-0 spans
            // are skipped, and only partial-coverage edge
            // pixels take the per-pixel blend path below.
            final boolean fullSrc = (srcA0 == 255) && (compAlpha == 1.0f);
            final int packedFull = pack(aMask, rMask, gMask, bMask,
                aShift, rShift, gShift, bShift, 255, sR, sG, sB);
            for (int row = 0; row < ch; row++) {
                final int py = cy0 + row;
                final int off = py * stride + cx0;
                final int mrow = (mask == null) ? 0
                    : maskoff + (py - y) * maskscan + (cx0 - x);
                int i = 0;
                while (i < cw) {
                    final int cov = (mask == null) ? 255 : (mask[mrow + i] & 0xff);
                    if (cov == 0) {
                        i++;
                        continue;
                    }
                    if (clearRule) {
                        data[off + i] = 0;
                        i++;
                        continue;
                    }
                    if (fullSrc && (cov == 255)) {
                        int runEnd = i + 1;
                        while ((runEnd < cw)
                                && ((mask == null) || ((mask[mrow + runEnd] & 0xff) == 255))) {
                            runEnd++;
                        }
                        java.util.Arrays.fill(data, off + i, off + runEnd, packedFull);
                        i = runEnd;
                        continue;
                    }
                    final int ea255;
                    if (cov == 255) {
                        ea255 = srcA0;
                    } else if (compAlpha == 1.0f) {
                        ea255 = (srcA0 * cov + 127) / 255;
                    } else {
                        ea255 = (int) (srcA0 * (cov / 255.0f) * compAlpha + 0.5f);
                    }
                    if (ea255 > 0) {
                        if (ea255 >= 255) {
                            data[off + i] = packedFull;
                        } else {
                            blendMaskPixel(data, off + i, aMask, rMask, gMask, bMask,
                                aShift, rShift, gShift, bShift, premultDst, srcRule,
                                ea255, sR, sG, sB);
                        }
                    }
                    i++;
                }
            }
            return;
        }
        // Generic fallback through ARGB pixel arrays.
        final int[] dstPx = dbi.getRGB(cx0, cy0, cw, ch, null, 0, cw);
        for (int row = 0; row < ch; row++) {
            for (int i = 0; i < cw; i++) {
                final int idx = row * cw + i;
                final int cov = (mask == null) ? 255
                    : (mask[maskoff + (cy0 + row - y) * maskscan + (cx0 + i - x)] & 0xff);
                if (cov == 0) {
                    continue;
                }
                if (clearRule) {
                    dstPx[idx] = 0;
                    continue;
                }
                final float ea = srcA0 * (cov / 255.0f) * compAlpha;
                if (ea <= 0.0f) {
                    continue;
                }
                final int dpix = dstPx[idx];
                final int dA = (dpix >>> 24) & 0xff;
                final float inv = 1.0f - ea / 255.0f;
                final int outR;
                final int outG;
                final int outB;
                final int outA;
                if (srcRule) {
                    outA = clamp255(ea);
                    outR = sR;
                    outG = sG;
                    outB = sB;
                } else {
                    final float dAF = dA / 255.0f;
                    outA = clamp255(ea + dA * inv);
                    if (outA > 0) {
                        outR = clamp255((sR * ea / 255.0f + ((dpix >> 16) & 0xff) * dAF * inv) * 255.0f / outA);
                        outG = clamp255((sG * ea / 255.0f + ((dpix >> 8) & 0xff) * dAF * inv) * 255.0f / outA);
                        outB = clamp255((sB * ea / 255.0f + (dpix & 0xff) * dAF * inv) * 255.0f / outA);
                    } else {
                        outR = 0;
                        outG = 0;
                        outB = 0;
                    }
                }
                dstPx[idx] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            }
        }
        dbi.setRGB(cx0, cy0, cw, ch, dstPx, 0, cw);
    }

    // SrcOver/SRC blend of one pixel with effective alpha
    // ea255 (1..254) of the unpremultiplied source colour.
    private static void blendMaskPixel(int[] data, int off,
            int aMask, int rMask, int gMask, int bMask,
            int aShift, int rShift, int gShift, int bShift,
            boolean premultDst, boolean srcRule,
            int ea255, int sR, int sG, int sB) {
        final int dpix = data[off];
        final int dA = (aMask != 0) ? ((dpix & aMask) >>> aShift) : 255;
        final int dR = (rMask != 0) ? ((dpix & rMask) >> rShift) : 0;
        final int dG = (gMask != 0) ? ((dpix & gMask) >> gShift) : 0;
        final int dB = (bMask != 0) ? ((dpix & bMask) >> bShift) : 0;
        final int inv = 255 - ea255;
        final int outA;
        final int outR;
        final int outG;
        final int outB;
        if (srcRule) {
            outA = ea255;
            if (premultDst) {
                outR = (sR * ea255 + 127) / 255;
                outG = (sG * ea255 + 127) / 255;
                outB = (sB * ea255 + 127) / 255;
            } else {
                outR = sR;
                outG = sG;
                outB = sB;
            }
        } else if (premultDst) {
            outA = ea255 + (dA * inv + 127) / 255;
            outR = (sR * ea255 + dR * inv + 127) / 255;
            outG = (sG * ea255 + dG * inv + 127) / 255;
            outB = (sB * ea255 + dB * inv + 127) / 255;
        } else {
            outA = ea255 + (dA * inv + 127) / 255;
            if (outA > 0) {
                // out = (s*ea + d*dA*inv/255) / outA, scaled by 255
                outR = (sR * ea255 * 255 + dR * dA * inv + (outA * 127)) / (outA * 255);
                outG = (sG * ea255 * 255 + dG * dA * inv + (outA * 127)) / (outA * 255);
                outB = (sB * ea255 * 255 + dB * dA * inv + (outA * 127)) / (outA * 255);
            } else {
                outR = 0;
                outG = 0;
                outB = 0;
            }
        }
        data[off] = pack(aMask, rMask, gMask, bMask,
            aShift, rShift, gShift, bShift,
            clamp255(outA), clamp255(outR), clamp255(outG), clamp255(outB));
    }

    private static int pack(int aMask, int rMask, int gMask, int bMask,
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
