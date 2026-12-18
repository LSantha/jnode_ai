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
import sun.awt.image.BufImgSurfaceData;
import sun.java2d.SurfaceData;
import sun.java2d.loops.Blit;
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.MaskBlit;
import sun.java2d.loops.SurfaceType;
import sun.java2d.pipe.Region;

/**
 * JNode specific implementation of sun.java2d.loops.MaskBlit
 * for BufImgSurfaceData pairs: honors the coverage mask, the
 * composite (Src/SrcOver with extra alpha) and the clip
 * region. Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); the previous version
 * copied pixels ignoring mask and composite (and printed to
 * stdout), which would corrupt AA edges if selected.
 *
 * @author Levente S\u00e1ntha
 */
public class JNodeMaskBlit extends MaskBlit {
    static {
        GraphicsPrimitive[] primitives = {
            new JNodeMaskBlit(SurfaceType.IntArgb,
                CompositeType.SrcNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgb,
                CompositeType.SrcOverNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgb,
                CompositeType.SrcOver,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgbPre,
                CompositeType.SrcNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgbPre,
                CompositeType.SrcOverNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgbPre,
                CompositeType.SrcOver,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntRgb,
                CompositeType.SrcOver,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntRgb,
                CompositeType.SrcNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntBgr,
                CompositeType.SrcOver,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntBgr,
                CompositeType.SrcNoEa,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgb,
                CompositeType.Xor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgbPre,
                CompositeType.Xor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntRgb,
                CompositeType.Xor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntBgr,
                CompositeType.Xor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgb,
                CompositeType.AlphaXor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntArgbPre,
                CompositeType.AlphaXor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntRgb,
                CompositeType.AlphaXor,
                SurfaceType.Any),
            new JNodeMaskBlit(SurfaceType.IntBgr,
                CompositeType.AlphaXor,
                SurfaceType.Any),
        };
        GraphicsPrimitiveMgr.register(primitives);
    }

    Blit convertsrc;
    Blit convertdst;
    MaskBlit performop;
    Blit convertresult;


    public JNodeMaskBlit(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        return new JNodeMaskBlit(srctype, comptype, dsttype);

    }

    public void setPrimitives(Blit srcconverter,
                              Blit dstconverter,
                              GraphicsPrimitive genericop,
                              Blit resconverter) {
        this.convertsrc = srcconverter;
        this.convertdst = dstconverter;
        this.performop = (MaskBlit) genericop;
        this.convertresult = resconverter;
    }

    public synchronized void MaskBlit(SurfaceData srcData,
                                      SurfaceData dstData,
                                      Composite comp,
                                      Region clip,
                                      int srcx, int srcy,
                                      int dstx, int dsty,
                                      int width, int height,
                                      byte mask[], int offset, int scan) {
        if (!(srcData instanceof BufImgSurfaceData) || !(dstData instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeMaskBlit: unsupported surface pair");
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
        final int[] srcPx = sbi.getRGB(sx0, sy0, w, h, null, 0, w);
        final int[] dstPx = dbi.getRGB(dx0, dy0, w, h, null, 0, w);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final int idx = y * w + x;
                final int cov = (mask == null) ? 255
                    : (mask[offset + (dy0 + y - dsty) * scan + (dx0 + x - dstx)] & 0xff);
                if (cov == 0) {
                    continue;
                }
                if (clearRule) {
                    dstPx[idx] = 0;
                    continue;
                }
                final int spix = srcPx[idx];
                final int sA = (spix >>> 24) & 0xff;
                final float ea = (sA * cov / 255.0f) * compAlpha;
                if (ea <= 0.0f) {
                    continue;
                }
                final int sR = (spix >> 16) & 0xff;
                final int sG = (spix >> 8) & 0xff;
                final int sB = spix & 0xff;
                final int outR;
                final int outG;
                final int outB;
                final int outA;
                final float inv = 1.0f - ea / 255.0f;
                if (srcRule) {
                    outR = clamp255(sR * ea / 255.0f);
                    outG = clamp255(sG * ea / 255.0f);
                    outB = clamp255(sB * ea / 255.0f);
                    outA = clamp255(ea);
                } else if (xorRule) {
                    final int dpix = dstPx[idx];
                    final int dA = (dpix >>> 24) & 0xff;
                    final float dAF = dA / 255.0f;
                    final float eaf = ea / 255.0f;
                    outR = clamp255(sR * ea / 255.0f * (1.0f - dAF)
                        + ((dpix >> 16) & 0xff) * dAF * (1.0f - eaf));
                    outG = clamp255(sG * ea / 255.0f * (1.0f - dAF)
                        + ((dpix >> 8) & 0xff) * dAF * (1.0f - eaf));
                    outB = clamp255(sB * ea / 255.0f * (1.0f - dAF)
                        + (dpix & 0xff) * dAF * (1.0f - eaf));
                    outA = clamp255(ea + dA - 2.0f * ea * dAF);
                } else {
                    final int dpix = dstPx[idx];
                    final int dA = (dpix >>> 24) & 0xff;
                    final float dAF = dA / 255.0f;
                    outR = clamp255(sR * ea / 255.0f + ((dpix >> 16) & 0xff) * dAF * inv);
                    outG = clamp255(sG * ea / 255.0f + ((dpix >> 8) & 0xff) * dAF * inv);
                    outB = clamp255(sB * ea / 255.0f + (dpix & 0xff) * dAF * inv);
                    outA = clamp255(ea + dA * inv);
                }
                dstPx[idx] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            }
        }
        dbi.setRGB(dx0, dy0, w, h, dstPx, 0, w);
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }
}
