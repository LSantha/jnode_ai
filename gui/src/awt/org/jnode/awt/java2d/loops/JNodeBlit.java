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

import java.awt.Composite;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import sun.awt.image.BufImgSurfaceData;
import sun.java2d.SurfaceData;
import sun.java2d.loops.Blit;
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.SurfaceType;
import sun.java2d.pipe.Region;

/**
 * Direct Blit loop for BufImgSurfaceData pairs, registered
 * for the IntArgb/IntArgbPre combinations SunGraphics2D
 * requests. Bypasses Blit.General, which delegates to
 * MaskBlit (with per-call getRGB/setRGB copies in our
 * JNodeMaskBlit) for every drawImage.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeBlit extends Blit {
    static {
        final java.util.List<GraphicsPrimitive> prims =
            new java.util.ArrayList<GraphicsPrimitive>();
        final SurfaceType[] srcTypes = {
            SurfaceType.IntArgb, SurfaceType.IntArgbPre, SurfaceType.IntRgb};
        final CompositeType[] compTypes = {
            CompositeType.SrcNoEa, CompositeType.SrcOverNoEa, CompositeType.SrcOver,
            CompositeType.Xor, CompositeType.AlphaXor};
        final SurfaceType[] dstTypes = {
            SurfaceType.IntArgb, SurfaceType.IntArgbPre, SurfaceType.IntRgb};
        for (int s = 0; s < srcTypes.length; s++) {
            for (int c = 0; c < compTypes.length; c++) {
                for (int d = 0; d < dstTypes.length; d++) {
                    prims.add(new JNodeBlit(srcTypes[s], compTypes[c], dstTypes[d]));
                }
            }
        }
        GraphicsPrimitiveMgr.register(
            prims.toArray(new GraphicsPrimitive[prims.size()]));
    }

    public JNodeBlit(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        return new JNodeBlit(srctype, comptype, dsttype);
    }

    public void Blit(SurfaceData srcData, SurfaceData dstData, Composite comp, Region clip,
                     int srcx, int srcy, int dstx, int dsty, int width, int height) {
        if (!(srcData instanceof BufImgSurfaceData) || !(dstData instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeBlit: unsupported surface pair");
        }
        final BufferedImage sbi = (BufferedImage) ((BufImgSurfaceData) srcData).getDestination();
        final BufferedImage dbi = (BufferedImage) ((BufImgSurfaceData) dstData).getDestination();
        float compAlpha = 1.0f;
        boolean srcRule = false;
        boolean xorRule = false;
        if (comp instanceof java.awt.AlphaComposite) {
            final java.awt.AlphaComposite ac = (java.awt.AlphaComposite) comp;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == java.awt.AlphaComposite.SRC);
            xorRule = (ac.getRule() == java.awt.AlphaComposite.XOR);
        }
        final boolean clearRule = (comp instanceof java.awt.AlphaComposite)
            && (((java.awt.AlphaComposite) comp).getRule()
                == java.awt.AlphaComposite.CLEAR);
        int dx0 = dstx;
        int dy0 = dsty;
        int sx0 = srcx;
        int sy0 = srcy;
        int w = width;
        int h = height;
        if (clip != null) {
            final int cbx = clip.getLoX();
            final int cby = clip.getLoY();
            final int cbx2 = clip.getHiX();
            final int cby2 = clip.getHiY();
            if (dx0 < cbx) {
                sx0 += cbx - dx0;
                w -= cbx - dx0;
                dx0 = cbx;
            }
            if (dy0 < cby) {
                sy0 += cby - dy0;
                h -= cby - dy0;
                dy0 = cby;
            }
            w = Math.min(w, cbx2 - dx0);
            h = Math.min(h, cby2 - dy0);
        }
        if (dx0 < 0) {
            sx0 -= dx0;
            w += dx0;
            dx0 = 0;
        }
        if (dy0 < 0) {
            sy0 -= dy0;
            h += dy0;
            dy0 = 0;
        }
        w = Math.min(w, Math.min(sbi.getWidth() - sx0, dbi.getWidth() - dx0));
        h = Math.min(h, Math.min(sbi.getHeight() - sy0, dbi.getHeight() - dy0));
        if (w <= 0 || h <= 0) {
            return;
        }
        final WritableRaster sras = sbi.getRaster();
        final WritableRaster dras = dbi.getRaster();
        final ColorModel scm = sbi.getColorModel();
        final ColorModel dcmObj = dbi.getColorModel();
        if ((sras.getDataBuffer() instanceof DataBufferInt)
                && (dras.getDataBuffer() instanceof DataBufferInt)
                && (sras.getSampleModel() instanceof SinglePixelPackedSampleModel)
                && (dras.getSampleModel() instanceof SinglePixelPackedSampleModel)
                && (scm instanceof DirectColorModel) && (dcmObj instanceof DirectColorModel)
                && (sras.getMinX() == 0) && (sras.getMinY() == 0)
                && (dras.getMinX() == 0) && (dras.getMinY() == 0)) {
            blitInt(sbi, dbi, sras, dras, (DirectColorModel) scm, (DirectColorModel) dcmObj,
                sx0, sy0, dx0, dy0, w, h, compAlpha, srcRule, xorRule, clearRule);
            return;
        }
        blitArgb(sbi, dbi, sx0, sy0, dx0, dy0, w, h, compAlpha, srcRule, xorRule, clearRule);
    }

    private static void blitInt(BufferedImage sbi, BufferedImage dbi,
                                WritableRaster sras, WritableRaster dras,
                                DirectColorModel scm, DirectColorModel dcm,
                                int sx0, int sy0, int dx0, int dy0, int w, int h,
                                float compAlpha, boolean srcRule, boolean xorRule, boolean clearRule) {
        final int[] sdata = ((DataBufferInt) sras.getDataBuffer()).getData();
        final int[] ddata = ((DataBufferInt) dras.getDataBuffer()).getData();
        final int sstride = ((SinglePixelPackedSampleModel) sras.getSampleModel()).getScanlineStride();
        final int dstride = ((SinglePixelPackedSampleModel) dras.getSampleModel()).getScanlineStride();
        final int sAMask = scm.getAlphaMask();
        final int sRMask = scm.getRedMask();
        final int sGMask = scm.getGreenMask();
        final int sBMask = scm.getBlueMask();
        final int sAShift = Integer.numberOfTrailingZeros(sAMask);
        final int sRShift = Integer.numberOfTrailingZeros(sRMask);
        final int sGShift = Integer.numberOfTrailingZeros(sGMask);
        final int sBShift = Integer.numberOfTrailingZeros(sBMask);
        final int dAMask = dcm.getAlphaMask();
        final int dRMask = dcm.getRedMask();
        final int dGMask = dcm.getGreenMask();
        final int dBMask = dcm.getBlueMask();
        final int dAShift = Integer.numberOfTrailingZeros(dAMask);
        final int dRShift = Integer.numberOfTrailingZeros(dRMask);
        final int dGShift = Integer.numberOfTrailingZeros(dGMask);
        final int dBShift = Integer.numberOfTrailingZeros(dBMask);
        final boolean srcPremult = scm.isAlphaPremultiplied();
        final boolean dstPremult = dcm.isAlphaPremultiplied();
        final boolean masksEqual = (sAMask == dAMask) && (sRMask == dRMask)
            && (sGMask == dGMask) && (sBMask == dBMask)
            && (sAShift == dAShift) && (sRShift == dRShift)
            && (sGShift == dGShift) && (sBShift == dBShift);
        for (int row = 0; row < h; row++) {
            int soff = (sy0 + row) * sstride + sx0;
            int doff = (dy0 + row) * dstride + dx0;
            for (int i = 0; i < w; i++, soff++, doff++) {
                if (clearRule) {
                    ddata[doff] = 0;
                    continue;
                }
                final int spix = sdata[soff];
                final int sA = (sAMask != 0) ? ((spix & sAMask) >>> sAShift) : 255;
                if (!xorRule && (compAlpha == 1.0f) && ((sA == 255) || srcRule)) {
                    if (masksEqual && (srcPremult == dstPremult) && (compAlpha == 1.0f)) {
                        ddata[doff] = spix;
                    } else {
                        final int outA255 = clamp255(sA * compAlpha);
                        int cR = straightChannel(spix, sRMask, sRShift, sA, srcPremult);
                        int cG = straightChannel(spix, sGMask, sGShift, sA, srcPremult);
                        int cB = straightChannel(spix, sBMask, sBShift, sA, srcPremult);
                        if (dstPremult) {
                            cR = (cR * outA255 + 127) / 255;
                            cG = (cG * outA255 + 127) / 255;
                            cB = (cB * outA255 + 127) / 255;
                        }
                        ddata[doff] = pack(dAMask, dRMask, dGMask, dBMask,
                            dAShift, dRShift, dGShift, dBShift,
                            outA255, cR, cG, cB);
                    }
                    continue;
                }
                int sR = (spix & sRMask) >> sRShift;
                int sG = (spix & sGMask) >> sGShift;
                int sB = (spix & sBMask) >> sBShift;
                if (!srcPremult) {
                    sR = (sR * sA + 127) / 255;
                    sG = (sG * sA + 127) / 255;
                    sB = (sB * sA + 127) / 255;
                }
                final float ea = sA * compAlpha;
                if (ea <= 0.0f) {
                    continue;
                }
                final float eaf = ea / 255.0f;
                final int outA;
                final int outR;
                final int outG;
                final int outB;
                if (srcRule) {
                    outA = clamp255(ea);
                    outR = clamp255(sR * compAlpha);
                    outG = clamp255(sG * compAlpha);
                    outB = clamp255(sB * compAlpha);
                } else if (xorRule) {
                    // Porter-Duff XOR on premultiplied values:
                    // out = src*(1-da) + dst*(1-ea)
                    final int dpix = ddata[doff];
                    final int dA = (dAMask != 0) ? ((dpix & dAMask) >>> dAShift) : 255;
                    int dR = (dpix & dRMask) >> dRShift;
                    int dG = (dpix & dGMask) >> dGShift;
                    int dB = (dpix & dBMask) >> dBShift;
                    if (!dstPremult) {
                        dR = (dR * dA + 127) / 255;
                        dG = (dG * dA + 127) / 255;
                        dB = (dB * dA + 127) / 255;
                    }
                    final float daf = dA / 255.0f;
                    outA = clamp255(ea + dA - 2.0f * ea * daf);
                    outR = clamp255(sR * compAlpha * (1.0f - daf) + dR * (1.0f - eaf));
                    outG = clamp255(sG * compAlpha * (1.0f - daf) + dG * (1.0f - eaf));
                    outB = clamp255(sB * compAlpha * (1.0f - daf) + dB * (1.0f - eaf));
                } else {
                    final int dpix = ddata[doff];
                    final int dA = (dAMask != 0) ? ((dpix & dAMask) >>> dAShift) : 255;
                    // Fast integer SrcOver for the common opaque-dest,
                    // straight-alpha source, unit composite alpha case.
                    if ((compAlpha == 1.0f) && !srcPremult && (dA == 255)) {
                        final int inv = 255 - sA;
                        final int dRf = (dpix & dRMask) >> dRShift;
                        final int dGf = (dpix & dGMask) >> dGShift;
                        final int dBf = (dpix & dBMask) >> dBShift;
                        ddata[doff] = pack(dAMask, dRMask, dGMask, dBMask,
                            dAShift, dRShift, dGShift, dBShift, 255,
                            (sR * 255 + dRf * inv + 127) / 255,
                            (sG * 255 + dGf * inv + 127) / 255,
                            (sB * 255 + dBf * inv + 127) / 255);
                        continue;
                    }
                    int dR = (dpix & dRMask) >> dRShift;
                    int dG = (dpix & dGMask) >> dGShift;
                    int dB = (dpix & dBMask) >> dBShift;
                    if (!dstPremult) {
                        dR = (dR * dA + 127) / 255;
                        dG = (dG * dA + 127) / 255;
                        dB = (dB * dA + 127) / 255;
                    }
                    outA = clamp255(ea + dA * (1.0f - eaf));
                    outR = clamp255(sR * compAlpha + dR * (1.0f - eaf));
                    outG = clamp255(sG * compAlpha + dG * (1.0f - eaf));
                    outB = clamp255(sB * compAlpha + dB * (1.0f - eaf));
                }
                if (dstPremult) {
                    ddata[doff] = pack(dAMask, dRMask, dGMask, dBMask,
                        dAShift, dRShift, dGShift, dBShift, outA, outR, outG, outB);
                } else if (outA > 0) {
                    ddata[doff] = pack(dAMask, dRMask, dGMask, dBMask,
                        dAShift, dRShift, dGShift, dBShift, outA,
                        clamp255(outR * 255.0f / outA), clamp255(outG * 255.0f / outA),
                        clamp255(outB * 255.0f / outA));
                } else {
                    ddata[doff] = 0;
                }
            }
        }
    }

    private static int straightChannel(int pix, int mask, int shift, int alpha, boolean premult) {
        final int c = (mask != 0) ? ((pix & mask) >> shift) : 0;
        if (!premult || (alpha == 0) || (alpha == 255)) {
            return c;
        }
        final int v = (c * 255 + alpha / 2) / alpha;
        return (v > 255) ? 255 : v;
    }

    private static void blitArgb(BufferedImage sbi, BufferedImage dbi,
                                 int sx0, int sy0, int dx0, int dy0, int w, int h,
                                 float compAlpha, boolean srcRule, boolean xorRule, boolean clearRule) {
        final boolean srcPremult = sbi.getColorModel().isAlphaPremultiplied();
        final boolean dstPremult = dbi.getColorModel().isAlphaPremultiplied();
        final int[] srcPx = sbi.getRGB(sx0, sy0, w, h, null, 0, w);
        final int[] dstPx = dbi.getRGB(dx0, dy0, w, h, null, 0, w);
        for (int i = 0; i < srcPx.length; i++) {
            if (clearRule) {
                dstPx[i] = 0;
                continue;
            }
            final int spix = srcPx[i];
            final int sA = (spix >>> 24) & 0xff;
            final float ea = sA * compAlpha;
            if (ea <= 0.0f) {
                continue;
            }
            int sR = (spix >> 16) & 0xff;
            int sG = (spix >> 8) & 0xff;
            int sB = spix & 0xff;
            if (!srcPremult && (sA != 255)) {
                sR = (sR * sA + 127) / 255;
                sG = (sG * sA + 127) / 255;
                sB = (sB * sA + 127) / 255;
            }
            final float eaf = ea / 255.0f;
            final int outA;
            final int outR;
            final int outG;
            final int outB;
            if (srcRule) {
                outA = clamp255(ea);
                outR = clamp255(sR * compAlpha);
                outG = clamp255(sG * compAlpha);
                outB = clamp255(sB * compAlpha);
            } else if (xorRule) {
                final int dpix = dstPx[i];
                final int dA = (dpix >>> 24) & 0xff;
                int dR = (dpix >> 16) & 0xff;
                int dG = (dpix >> 8) & 0xff;
                int dB = dpix & 0xff;
                if (!dstPremult) {
                    dR = (dR * dA + 127) / 255;
                    dG = (dG * dA + 127) / 255;
                    dB = (dB * dA + 127) / 255;
                }
                final float daf = dA / 255.0f;
                outA = clamp255(ea + dA - 2.0f * ea * daf);
                outR = clamp255(sR * compAlpha * (1.0f - daf) + dR * (1.0f - eaf));
                outG = clamp255(sG * compAlpha * (1.0f - daf) + dG * (1.0f - eaf));
                outB = clamp255(sB * compAlpha * (1.0f - daf) + dB * (1.0f - eaf));
            } else {
                final int dpix = dstPx[i];
                final int dA = (dpix >>> 24) & 0xff;
                int dR = (dpix >> 16) & 0xff;
                int dG = (dpix >> 8) & 0xff;
                int dB = dpix & 0xff;
                if (!dstPremult) {
                    dR = (dR * dA + 127) / 255;
                    dG = (dG * dA + 127) / 255;
                    dB = (dB * dA + 127) / 255;
                }
                outA = clamp255(ea + dA * (1.0f - eaf));
                outR = clamp255(sR * compAlpha + dR * (1.0f - eaf));
                outG = clamp255(sG * compAlpha + dG * (1.0f - eaf));
                outB = clamp255(sB * compAlpha + dB * (1.0f - eaf));
            }
            if (dstPremult) {
                dstPx[i] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            } else if (outA > 0) {
                dstPx[i] = (outA << 24)
                    | (clamp255(outR * 255.0f / outA) << 16)
                    | (clamp255(outG * 255.0f / outA) << 8)
                    | clamp255(outB * 255.0f / outA);
            } else {
                dstPx[i] = 0;
            }
        }
        dbi.setRGB(dx0, dy0, w, h, dstPx, 0, w);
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
