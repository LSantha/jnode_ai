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
import sun.awt.image.BufImgSurfaceData;
import sun.java2d.SurfaceData;
import sun.java2d.loops.BlitBg;
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.SurfaceType;
import sun.java2d.pipe.Region;

/**
 * Direct BlitBg loop for BufImgSurfaceData pairs: like
 * JNodeBlit, but fully transparent source pixels are
 * replaced by the background color before compositing.
 * Bypasses BlitBg.General, which allocates a temporary
 * BufferedImage plus SurfaceData per call.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeBlitBg extends BlitBg {
    static {
        final java.util.List<GraphicsPrimitive> prims =
            new java.util.ArrayList<GraphicsPrimitive>();
        final SurfaceType[] srcTypes = {SurfaceType.IntArgb, SurfaceType.IntArgbPre};
        final CompositeType[] compTypes = {
            CompositeType.SrcNoEa, CompositeType.SrcOverNoEa, CompositeType.SrcOver};
        final SurfaceType[] dstTypes = {
            SurfaceType.IntArgb, SurfaceType.IntArgbPre, SurfaceType.IntRgb};
        for (int s = 0; s < srcTypes.length; s++) {
            for (int c = 0; c < compTypes.length; c++) {
                for (int d = 0; d < dstTypes.length; d++) {
                    prims.add(new JNodeBlitBg(srcTypes[s], compTypes[c], dstTypes[d]));
                }
            }
        }
        GraphicsPrimitiveMgr.register(
            prims.toArray(new GraphicsPrimitive[prims.size()]));
    }

    public JNodeBlitBg(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        if (CompositeType.Xor.equals(comptype)) {
            throw new InternalError("Cannot construct BlitBg for XOR mode");
        }
        return new JNodeBlitBg(srctype, comptype, dsttype);
    }

    public void BlitBg(SurfaceData srcData, SurfaceData dstData, Composite comp, Region clip,
                       Color bgColor, int srcx, int srcy, int dstx, int dsty,
                       int width, int height) {
        if (!(srcData instanceof BufImgSurfaceData) || !(dstData instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeBlitBg: unsupported surface pair");
        }
        final BufferedImage sbi = (BufferedImage) ((BufImgSurfaceData) srcData).getDestination();
        final BufferedImage dbi = (BufferedImage) ((BufImgSurfaceData) dstData).getDestination();
        float compAlpha = 1.0f;
        boolean srcRule = false;
        if (comp instanceof java.awt.AlphaComposite) {
            final java.awt.AlphaComposite ac = (java.awt.AlphaComposite) comp;
            compAlpha = ac.getAlpha();
            srcRule = (ac.getRule() == java.awt.AlphaComposite.SRC);
        }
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
        final int bgArgb = bgColor.getRGB();
        final int[] srcPx = sbi.getRGB(sx0, sy0, w, h, null, 0, w);
        final int[] dstPx = dbi.getRGB(dx0, dy0, w, h, null, 0, w);
        final boolean srcPremult = sbi.getColorModel().isAlphaPremultiplied();
        final boolean dstPremult = dbi.getColorModel().isAlphaPremultiplied();
        for (int i = 0; i < srcPx.length; i++) {
            int spix = srcPx[i];
            int sA = (spix >>> 24) & 0xff;
            if (sA == 0) {
                spix = bgArgb;
                sA = (spix >>> 24) & 0xff;
                // Background color is straight alpha; treat the
                // substituted pixel as non-premultiplied.
                final float ea = sA * compAlpha;
                if (ea <= 0.0f) {
                    continue;
                }
                final int sR = (spix >> 16) & 0xff;
                final int sG = (spix >> 8) & 0xff;
                final int sB = spix & 0xff;
                final int outA;
                final int outR;
                final int outG;
                final int outB;
                if (srcRule) {
                    outA = clamp255(ea);
                    outR = clamp255(sR * ea / 255.0f);
                    outG = clamp255(sG * ea / 255.0f);
                    outB = clamp255(sB * ea / 255.0f);
                } else {
                    final int dpix = dstPx[i];
                    final int dA = (dpix >>> 24) & 0xff;
                    final float inv = 1.0f - ea / 255.0f;
                    outA = clamp255(ea + dA * inv);
                    outR = clamp255(sR * ea / 255.0f + ((dpix >> 16) & 0xff) * (dA / 255.0f) * inv);
                    outG = clamp255(sG * ea / 255.0f + ((dpix >> 8) & 0xff) * (dA / 255.0f) * inv);
                    outB = clamp255(sB * ea / 255.0f + (dpix & 0xff) * (dA / 255.0f) * inv);
                }
                dstPx[i] = packResult(outA, outR, outG, outB, dstPremult);
                continue;
            }
            int sR = (spix >> 16) & 0xff;
            int sG = (spix >> 8) & 0xff;
            int sB = spix & 0xff;
            if (!srcPremult) {
                sR = (sR * sA + 127) / 255;
                sG = (sG * sA + 127) / 255;
                sB = (sB * sA + 127) / 255;
            }
            final float ea = sA * compAlpha;
            final int outA;
            final int outR;
            final int outG;
            final int outB;
            if (srcRule) {
                outA = clamp255(ea);
                outR = clamp255(sR * compAlpha);
                outG = clamp255(sG * compAlpha);
                outB = clamp255(sB * compAlpha);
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
                final float inv = 1.0f - ea / 255.0f;
                outA = clamp255(ea + dA * inv);
                outR = clamp255(sR * compAlpha + dR * inv);
                outG = clamp255(sG * compAlpha + dG * inv);
                outB = clamp255(sB * compAlpha + dB * inv);
            }
            dstPx[i] = packResult(outA, outR, outG, outB, dstPremult);
        }
        dbi.setRGB(dx0, dy0, w, h, dstPx, 0, w);
    }

    private static int packResult(int outA, int outR, int outG, int outB, boolean dstPremult) {
        if (dstPremult) {
            return (outA << 24) | (outR << 16) | (outG << 8) | outB;
        }
        if (outA <= 0) {
            return 0;
        }
        return (outA << 24)
            | (clamp255(outR * 255.0f / outA) << 16)
            | (clamp255(outG * 255.0f / outA) << 8)
            | clamp255(outB * 255.0f / outA);
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }
}
