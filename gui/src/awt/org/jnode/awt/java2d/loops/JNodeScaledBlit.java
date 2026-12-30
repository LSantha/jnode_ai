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
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.ScaledBlit;
import sun.java2d.loops.SurfaceType;
import sun.java2d.pipe.Region;

/**
 * Direct ScaledBlit loop for BufImgSurfaceData pairs
 * (bilinear sampling, Src/SrcOver with extra alpha).
 * Bypasses ScaledBlit.General, whose TransformHelper
 * native stub produces a zero-size mask in this VM and
 * throws on scaled drawImage under SunGraphics2D.
 *
 * <p>Used only when the SunGraphics2D stack is enabled
 * (see org.jnode.awt.Sun2dGraphics); registration happens
 * only when this class is initialized from there.
 */
public class JNodeScaledBlit extends ScaledBlit {
    static {
        final java.util.List<GraphicsPrimitive> prims =
            new java.util.ArrayList<GraphicsPrimitive>();
        final SurfaceType[] srcTypes = {SurfaceType.IntArgb, SurfaceType.IntArgbPre, SurfaceType.IntRgb};
        final CompositeType[] compTypes = {
            CompositeType.SrcNoEa, CompositeType.SrcOverNoEa, CompositeType.SrcOver};
        final SurfaceType[] dstTypes = {
            SurfaceType.IntArgb, SurfaceType.IntArgbPre, SurfaceType.IntRgb};
        for (int s = 0; s < srcTypes.length; s++) {
            for (int c = 0; c < compTypes.length; c++) {
                for (int d = 0; d < dstTypes.length; d++) {
                    prims.add(new JNodeScaledBlit(srcTypes[s], compTypes[c], dstTypes[d]));
                }
            }
        }
        GraphicsPrimitiveMgr.register(
            prims.toArray(new GraphicsPrimitive[prims.size()]));
    }

    public JNodeScaledBlit(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        super(srctype, comptype, dsttype);
    }

    @Override
    public GraphicsPrimitive makePrimitive(SurfaceType srctype, CompositeType comptype, SurfaceType dsttype) {
        if (CompositeType.Xor.equals(comptype)) {
            throw new InternalError("Cannot construct ScaledBlit for XOR mode");
        }
        return new JNodeScaledBlit(srctype, comptype, dsttype);
    }

    public void Scale(SurfaceData srcData, SurfaceData dstData, Composite comp, Region clip,
                      int sx1, int sy1, int sx2, int sy2,
                      double dx1, double dy1, double dx2, double dy2) {
        if (!(srcData instanceof BufImgSurfaceData) || !(dstData instanceof BufImgSurfaceData)) {
            throw new InternalError("JNodeScaledBlit: unsupported surface pair");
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
        int ox0 = (int) Math.floor(dx1);
        int oy0 = (int) Math.floor(dy1);
        int ox1 = (int) Math.ceil(dx2);
        int oy1 = (int) Math.ceil(dy2);
        if (clip != null) {
            ox0 = Math.max(ox0, clip.getLoX());
            oy0 = Math.max(oy0, clip.getLoY());
            ox1 = Math.min(ox1, clip.getHiX());
            oy1 = Math.min(oy1, clip.getHiY());
        }
        ox0 = Math.max(ox0, 0);
        oy0 = Math.max(oy0, 0);
        ox1 = Math.min(ox1, dbi.getWidth());
        oy1 = Math.min(oy1, dbi.getHeight());
        final int w = ox1 - ox0;
        final int h = oy1 - oy0;
        if ((w <= 0) || (h <= 0) || (dx2 <= dx1) || (dy2 <= dy1)
                || (sx2 <= sx1) || (sy2 <= sy1)) {
            return;
        }
        if (scaleIntFixed(sbi, dbi, compAlpha, srcRule,
                sx1, sy1, sx2, sy2, dx1, dy1, dx2, dy2, ox0, oy0, ox1, oy1)) {
            return;
        }
        final int[] srcPx = sbi.getRGB(0, 0, sbi.getWidth(), sbi.getHeight(), null, 0, sbi.getWidth());
        final int sw = sbi.getWidth();
        final int[] dstPx = dbi.getRGB(ox0, oy0, w, h, null, 0, w);
        final double scaleX = (sx2 - sx1) / (dx2 - dx1);
        final double scaleY = (sy2 - sy1) / (dy2 - dy1);
        for (int y = 0; y < h; y++) {
            final double v = sy1 + ((oy0 + y + 0.5) - dy1) * scaleY - 0.5;
            int iy = (int) Math.floor(v);
            final float fy = (float) (v - iy);
            int cy0 = clamp(iy, sy1, sy2 - 1);
            int cy1 = clamp(iy + 1, sy1, sy2 - 1);
            for (int x = 0; x < w; x++) {
                final double u = sx1 + ((ox0 + x + 0.5) - dx1) * scaleX - 0.5;
                final int ix = (int) Math.floor(u);
                final float fx = (float) (u - ix);
                final int cx0 = clamp(ix, sx1, sx2 - 1);
                final int cx1 = clamp(ix + 1, sx1, sx2 - 1);
                int pa = 0;
                int pr = 0;
                int pg = 0;
                int pb = 0;
                for (int ny = 0; ny <= 1; ny++) {
                    final int yy = (ny == 0) ? cy0 : cy1;
                    final float wy = (ny == 0) ? (1.0f - fy) : fy;
                    if (wy == 0.0f) {
                        continue;
                    }
                    for (int nx = 0; nx <= 1; nx++) {
                        final int xx = (nx == 0) ? cx0 : cx1;
                        final float wx = (nx == 0) ? (1.0f - fx) : fx;
                        if (wx == 0.0f) {
                            continue;
                        }
                        final float wt = wx * wy;
                        final int spix = srcPx[yy * sw + xx];
                        pa += (int) (((spix >>> 24) & 0xff) * wt);
                        pr += (int) (((spix >> 16) & 0xff) * wt);
                        pg = pg + (int) (((spix >> 8) & 0xff) * wt);
                        pb = pb + (int) ((spix & 0xff) * wt);
                    }
                }
                final float ea = pa * compAlpha;
                if (ea <= 0.0f) {
                    continue;
                }
                final int idx = y * w + x;
                final int outA;
                final int outR;
                final int outG;
                final int outB;
                if (srcRule) {
                    outA = clamp255(ea);
                    outR = clamp255(pr * compAlpha);
                    outG = clamp255(pg * compAlpha);
                    outB = clamp255(pb * compAlpha);
                } else {
                    final int dpix = dstPx[idx];
                    final int dA = (dpix >>> 24) & 0xff;
                    final float inv = 1.0f - ea / 255.0f;
                    outA = clamp255(ea + dA * inv);
                    outR = clamp255(pr * compAlpha + ((dpix >> 16) & 0xff) * (dA / 255.0f) * inv);
                    outG = clamp255(pg * compAlpha + ((dpix >> 8) & 0xff) * (dA / 255.0f) * inv);
                    outB = clamp255(pb * compAlpha + (dpix & 0xff) * (dA / 255.0f) * inv);
                }
                dstPx[idx] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            }
        }
        dbi.setRGB(ox0, oy0, w, h, dstPx, 0, w);
    }

    // Fixed-point (8.8) bilinear sampling directly on the
    // standard-ARGB int rasters of both images: incremental
    // coordinates instead of per-pixel doubles, integer
    // weights, no whole-image getRGB/setRGB copies. Returns
    // false when either image is not a plain non-premultiplied
    // TYPE_INT_ARGB-style raster (caller falls back to the
    // generic getRGB path below). Blending for ea < 255 keeps
    // the generic path's float formula.
    private static boolean scaleIntFixed(BufferedImage sbi, BufferedImage dbi,
            float compAlpha, boolean srcRule,
            int sx1, int sy1, int sx2, int sy2,
            double dx1, double dy1, double dx2, double dy2,
            int ox0, int oy0, int ox1, int oy1) {
        final WritableRaster sras = sbi.getRaster();
        final WritableRaster dras = dbi.getRaster();
        if (!isStandardInt(sras, sbi.getColorModel())
                || !isStandardInt(dras, dbi.getColorModel())) {
            return false;
        }
        final int sAlphaMask = ((DirectColorModel) sbi.getColorModel()).getAlphaMask();
        final int dAlphaMask = ((DirectColorModel) dbi.getColorModel()).getAlphaMask();
        final int[] src = ((DataBufferInt) sras.getDataBuffer()).getData();
        final int[] dst = ((DataBufferInt) dras.getDataBuffer()).getData();
        final int sStride = ((SinglePixelPackedSampleModel) sras.getSampleModel())
            .getScanlineStride();
        final int dStride = ((SinglePixelPackedSampleModel) dras.getSampleModel())
            .getScanlineStride();
        final int w = ox1 - ox0;
        final int h = oy1 - oy0;
        final int stepX = (int) Math.round((sx2 - sx1) / (dx2 - dx1) * 256.0);
        final int stepY = (int) Math.round((sy2 - sy1) / (dy2 - dy1) * 256.0);
        final int startX = (int) Math.floor((sx1 + ((ox0 + 0.5) - dx1)
            * ((sx2 - sx1) / (dx2 - dx1)) - 0.5) * 256.0);
        int uy = (int) Math.floor((sy1 + ((oy0 + 0.5) - dy1)
            * ((sy2 - sy1) / (dy2 - dy1)) - 0.5) * 256.0);
        final int compA255 = (int) (compAlpha * 255.0f + 0.5f);
        for (int y = 0; y < h; y++, uy += stepY) {
            final int iy = uy >> 8;
            final int fy = uy & 0xff;
            final int wy0 = 256 - fy;
            final int wy1 = fy;
            final int cy0 = clamp(iy, sy1, sy2 - 1);
            final int cy1 = clamp(iy + 1, sy1, sy2 - 1);
            final int sRow0 = cy0 * sStride;
            final int sRow1 = cy1 * sStride;
            final int dRow = (oy0 + y) * dStride + ox0;
            int ux = startX;
            for (int x = 0; x < w; x++, ux += stepX) {
                final int ix = ux >> 8;
                final int fx = ux & 0xff;
                final int wx0 = 256 - fx;
                final int wx1 = fx;
                final int cx0 = clamp(ix, sx1, sx2 - 1);
                final int cx1 = clamp(ix + 1, sx1, sx2 - 1);
                int pa = 0;
                int pr = 0;
                int pg = 0;
                int pb = 0;
                if ((wy0 != 0) && (wx0 != 0)) {
                    final int sp = src[sRow0 + cx0];
                    final int wt = wx0 * wy0;
                    pa += (((sAlphaMask == 0 ? 255 : (sp >>> 24) & 0xff) * wt) + 128) >> 8;
                    pr += (((sp >> 16) & 0xff) * wt + 128) >> 8;
                    pg += (((sp >> 8) & 0xff) * wt + 128) >> 8;
                    pb += ((sp & 0xff) * wt + 128) >> 8;
                }
                if ((wy0 != 0) && (wx1 != 0)) {
                    final int sp = src[sRow0 + cx1];
                    final int wt = wx1 * wy0;
                    pa += (((sAlphaMask == 0 ? 255 : (sp >>> 24) & 0xff) * wt) + 128) >> 8;
                    pr += (((sp >> 16) & 0xff) * wt + 128) >> 8;
                    pg += (((sp >> 8) & 0xff) * wt + 128) >> 8;
                    pb += ((sp & 0xff) * wt + 128) >> 8;
                }
                if ((wy1 != 0) && (wx0 != 0)) {
                    final int sp = src[sRow1 + cx0];
                    final int wt = wx0 * wy1;
                    pa += (((sAlphaMask == 0 ? 255 : (sp >>> 24) & 0xff) * wt) + 128) >> 8;
                    pr += (((sp >> 16) & 0xff) * wt + 128) >> 8;
                    pg += (((sp >> 8) & 0xff) * wt + 128) >> 8;
                    pb += ((sp & 0xff) * wt + 128) >> 8;
                }
                if ((wy1 != 0) && (wx1 != 0)) {
                    final int sp = src[sRow1 + cx1];
                    final int wt = wx1 * wy1;
                    pa += (((sAlphaMask == 0 ? 255 : (sp >>> 24) & 0xff) * wt) + 128) >> 8;
                    pr += (((sp >> 16) & 0xff) * wt + 128) >> 8;
                    pg += (((sp >> 8) & 0xff) * wt + 128) >> 8;
                    pb += ((sp & 0xff) * wt + 128) >> 8;
                }
                // pa/pr/pg/pb are now in 1/256 units of the
                // weighted average; rescale to 0..255.
                pa = (pa + 128) >> 8;
                pr = (pr + 128) >> 8;
                pg = (pg + 128) >> 8;
                pb = (pb + 128) >> 8;
                if (pa <= 0) {
                    continue;
                }
                final int ea = (pa * compA255 + 127) / 255;
                final int off = dRow + x;
                if (ea >= 255) {
                    dst[off] = ((dAlphaMask != 0) ? 0xff000000 : 0)
                        | (clamp255(pr) << 16)
                        | (clamp255(pg) << 8) | clamp255(pb);
                    continue;
                }
                if (ea <= 0) {
                    continue;
                }
                final float eaF = pa * compAlpha;
                final int dpix = dst[off];
                final int dA = (dAlphaMask == 0) ? 255 : ((dpix >>> 24) & 0xff);
                final float inv = 1.0f - eaF / 255.0f;
                final int outA;
                final int outR;
                final int outG;
                final int outB;
                if (srcRule) {
                    outA = clamp255(eaF);
                    outR = clamp255(pr * compAlpha);
                    outG = clamp255(pg * compAlpha);
                    outB = clamp255(pb * compAlpha);
                } else {
                    final float dAF = dA / 255.0f;
                    outA = clamp255(eaF + dA * inv);
                    outR = clamp255(pr * compAlpha + ((dpix >> 16) & 0xff) * dAF * inv);
                    outG = clamp255(pg * compAlpha + ((dpix >> 8) & 0xff) * dAF * inv);
                    outB = clamp255(pb * compAlpha + ((dpix & 0xff) * dAF * inv));
                }
                dst[off] = ((dAlphaMask != 0) ? (outA << 24) : 0)
                    | (outR << 16) | (outG << 8) | outB;
            }
        }
        return true;
    }

    private static boolean isStandardInt(WritableRaster ras, ColorModel cm) {
        if (!(ras.getDataBuffer() instanceof DataBufferInt)
                || !(ras.getSampleModel() instanceof SinglePixelPackedSampleModel)
                || !(cm instanceof DirectColorModel)
                || (ras.getMinX() != 0) || (ras.getMinY() != 0)) {
            return false;
        }
        final DirectColorModel dcm = (DirectColorModel) cm;
        final int aMask = dcm.getAlphaMask();
        return !dcm.isAlphaPremultiplied()
            && ((aMask == 0xff000000) || (aMask == 0))
            && (dcm.getRedMask() == 0x00ff0000)
            && (dcm.getGreenMask() == 0x0000ff00)
            && (dcm.getBlueMask() == 0x000000ff);
    }

    private static int clamp(int v, int lo, int hi) {
        return (v < lo) ? lo : ((v > hi) ? hi : v);
    }

    private static int clamp255(float v) {
        final int iv = (int) (v + 0.5f);
        if (iv < 0) {
            return 0;
        }
        return (iv > 255) ? 255 : iv;
    }
}
