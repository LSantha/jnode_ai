/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this file. If not, see <http://www.gnu.org/licenses/>.
 */

package org.jnode.awt.java2d.loops;

import java.awt.Composite;
import java.awt.geom.AffineTransform;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import sun.java2d.SurfaceData;
import sun.java2d.loops.CompositeType;
import sun.java2d.loops.GraphicsPrimitive;
import sun.java2d.loops.GraphicsPrimitiveMgr;
import sun.java2d.loops.MaskBlit;
import sun.java2d.loops.SurfaceType;
import sun.java2d.loops.TransformHelper;
import sun.java2d.pipe.Region;

/**
 * Java implementation of sun.java2d.loops.TransformHelper (the
 * upstream one is a native method; no native loops are
 * registered on JNode, so DrawImage.renderImageXform found a
 * null helper and NPE'd on any generic transformed drawImage -
 * e.g. Nimbus 9-slice painting). Used only when the
 * SunGraphics2D stack is enabled (see Sun2dGraphics).
 *
 * <p>The output MaskBlit is ignored: pixels are written
 * directly to the destination raster (the only in-tree caller
 * path on JNode renders into an INT_ARGB temp image and copies
 * scanlines out itself, applying clip/composite there). The
 * edges[] buffer is filled per the TransformHelper contract:
 * edges[0..1] = [first valid row, last valid row) relative to
 * the destination rect, then a packed [left,right) pair per
 * row in that range, relative to the destination rect origin.
 * Source coordinates are computed as scalars from the inverse
 * transform's matrix getters (avoids both the upstream
 * in-place array transform and scratch-array allocation in
 * this hot path).
 */
public class JNodeTransformHelper extends TransformHelper {
    static {
        GraphicsPrimitive[] primitives = {
            new JNodeTransformHelper(SurfaceType.IntArgbPre),
            new JNodeTransformHelper(SurfaceType.IntArgb),
            new JNodeTransformHelper(SurfaceType.IntRgb),
        };
        GraphicsPrimitiveMgr.register(primitives);
    }

    public JNodeTransformHelper(SurfaceType srctype) {
        super(srctype);
    }

    public JNodeTransformHelper(SurfaceType srctype,
                                CompositeType comptype,
                                SurfaceType dsttype) {
        super(srctype);
    }

    @Override
    public void Transform(MaskBlit output, SurfaceData src,
                          SurfaceData dst, Composite comp, Region clip,
                          AffineTransform itx, int txtype,
                          int sx1, int sy1, int sx2, int sy2,
                          int dx1, int dy1, int dx2, int dy2,
                          int[] edges, int dxoff, int dyoff) {
        edges[0] = 0;
        edges[1] = 0;
        Raster srcRaster = src.getRaster(sx1, sy1, sx2 - sx1, sy2 - sy1);
        Raster dstRaster = dst.getRaster(dx1, dy1, dx2 - dx1, dy2 - dy1);
        if (!(dstRaster instanceof WritableRaster)) {
            return;
        }
        WritableRaster dstW = (WritableRaster) dstRaster;
        ColorModel srcCM = src.getColorModel();
        ColorModel dstCM = dst.getColorModel();

        double im00 = itx.getScaleX();
        double im01 = itx.getShearX();
        double im02 = itx.getTranslateX();
        double im10 = itx.getShearY();
        double im11 = itx.getScaleY();
        double im12 = itx.getTranslateY();

        int height = dy2 - dy1;
        int[] rowLeft = new int[height];
        int[] rowRight = new int[height];
        for (int r = 0; r < height; r++) {
            rowLeft[r] = -1;
            rowRight[r] = -1;
        }

        // Packed-buffer fast paths: Raster.getPixel returns unpacked
        // per-band samples and getDataElements with a caller-supplied
        // oversized array silently leaves elements untouched on this
        // tree's packed rasters, so neither can be trusted to yield
        // packed pixels. Read/write the DataBufferInt directly (the
        // only surface type pair in tree: BufImgSurfaceData sources
        // and the INT_ARGB temp destination), with a correctly-sized
        // getDataElements fallback for anything else.
        final int[] srcDataArr = packedIntData(srcRaster, srcCM);
        final int[] dstDataArr = packedIntData(dstW, dstCM);
        final int dstStride = dstDataArr != null
            ? ((SinglePixelPackedSampleModel) dstRaster.getSampleModel()).getScanlineStride() : 0;
        // SinglePixelPackedSampleModel always has pixel stride 1
        // (no getPixelStride in this classlib's SampleModel API).
        final int dstPixelStride = 1;
        final int dstOffset = dstDataArr != null
            ? ((DataBufferInt) dstRaster.getDataBuffer()).getOffset() : 0;
        final int dstMinX = dstRaster.getMinX();
        final int dstMinY = dstRaster.getMinY();
        boolean nearest = (txtype == 1); // TYPE_NEAREST_NEIGHBOR
        int firstRow = -1;
        int lastRow = -1;

        // The inverse transform maps device coordinates into the
        // source SUBRECT's local space: (0,0) is the subrect origin
        // (sx1,sy1 in image coordinates), per the DrawImage caller
        // contract (its corner analysis transforms the (0,0,w,h)
        // box). Sample image coordinates are therefore local +
        // (sx1,sy1); srcRaster spans the full source image here
        // (BufImgSurfaceData.getRaster ignores the subrect), and
        // for a child raster the same absolute sample coordinates
        // are correct in raster space.
        final int srcW = sx2 - sx1;
        final int srcH = sy2 - sy1;
        for (int y = dy1; y < dy2; y++) {
            int devY = y + dyoff;
            int left = -1;
            int right = -1;
            for (int x = dx1; x < dx2; x++) {
                int devX = x + dxoff;
                double fx = im00 * devX + im01 * devY + im02;
                double fy = im10 * devX + im11 * devY + im12;
                if (fx < 0.0 || fx >= srcW || fy < 0.0 || fy >= srcH) {
                    continue;
                }
                int argb;
                if (nearest) {
                    int ix = (int) Math.floor(fx + 0.5);
                    int iy = (int) Math.floor(fy + 0.5);
                    if (ix < 0) {
                        ix = 0;
                    } else if (ix >= srcW) {
                        ix = srcW - 1;
                    }
                    if (iy < 0) {
                        iy = 0;
                    } else if (iy >= srcH) {
                        iy = srcH - 1;
                    }
                    argb = sample(srcRaster, srcCM, srcDataArr, sx1 + ix, sy1 + iy);
                } else {
                    // Bilinear over clamped neighbours.
                    int ix = (int) Math.floor(fx);
                    int iy = (int) Math.floor(fy);
                    double tx = fx - ix;
                    double ty = fy - iy;
                    int ix1 = ix;
                    int iy1 = iy;
                    int ix2 = ix + 1;
                    int iy2 = iy + 1;
                    if (ix1 < 0) {
                        ix1 = 0;
                    } else if (ix1 >= srcW) {
                        ix1 = srcW - 1;
                    }
                    if (ix2 < 0) {
                        ix2 = 0;
                    } else if (ix2 >= srcW) {
                        ix2 = srcW - 1;
                    }
                    if (iy1 < 0) {
                        iy1 = 0;
                    } else if (iy1 >= srcH) {
                        iy1 = srcH - 1;
                    }
                    if (iy2 < 0) {
                        iy2 = 0;
                    } else if (iy2 >= srcH) {
                        iy2 = srcH - 1;
                    }
                    int p00 = sample(srcRaster, srcCM, srcDataArr, sx1 + ix1, sy1 + iy1);
                    int p10 = sample(srcRaster, srcCM, srcDataArr, sx1 + ix2, sy1 + iy1);
                    int p01 = sample(srcRaster, srcCM, srcDataArr, sx1 + ix1, sy1 + iy2);
                    int p11 = sample(srcRaster, srcCM, srcDataArr, sx1 + ix2, sy1 + iy2);
                    argb = blend(p00, p10, p01, p11, tx, ty);
                }
                if (dstDataArr != null) {
                    dstDataArr[dstOffset + (y - dstMinY) * dstStride
                        + (x - dstMinX) * dstPixelStride] = pack(argb, (DirectColorModel) dstCM);
                } else {
                    dstW.setDataElements(x, y, dstCM.getDataElements(argb, null));
                }
                int relX = x - dx1;
                if (left < 0 || relX < left) {
                    left = relX;
                }
                if (relX + 1 > right) {
                    right = relX + 1;
                }
            }
            if (left >= 0) {
                int relY = y - dy1;
                rowLeft[relY] = left;
                rowRight[relY] = right;
                if (firstRow < 0) {
                    firstRow = relY;
                }
                lastRow = relY;
            }
        }

        if (firstRow >= 0) {
            edges[0] = firstRow;
            edges[1] = lastRow + 1;
            int index = 2;
            for (int r = firstRow; r <= lastRow; r++) {
                if (rowLeft[r] >= 0) {
                    edges[index++] = rowLeft[r];
                    edges[index++] = rowRight[r];
                } else {
                    edges[index++] = 0;
                    edges[index++] = 0;
                }
            }
        }
    }

    private static int[] packedIntData(Raster raster, ColorModel cm) {
        if ((raster.getDataBuffer() instanceof DataBufferInt)
                && (raster.getSampleModel() instanceof SinglePixelPackedSampleModel)
                && (cm instanceof DirectColorModel)) {
            return ((DataBufferInt) raster.getDataBuffer()).getData();
        }
        return null;
    }

    private static int sample(Raster raster, ColorModel cm, int[] packedData,
                              int x, int y) {
        if (packedData != null) {
            final SinglePixelPackedSampleModel sm =
                (SinglePixelPackedSampleModel) raster.getSampleModel();
            final int idx = ((DataBufferInt) raster.getDataBuffer()).getOffset()
                + (y - raster.getMinY()) * sm.getScanlineStride()
                + (x - raster.getMinX());
            return unpack(packedData[idx], (DirectColorModel) cm);
        }
        // Correctly-sized element array (a caller-supplied oversized
        // array is silently left untouched by this tree's packed
        // rasters, and getPixel returns unpacked samples).
        return cm.getRGB(raster.getDataElements(x, y, null));
    }

    private static int unpack(int pixel, DirectColorModel cm) {
        final int aMask = cm.getAlphaMask();
        final int alpha = (aMask == 0) ? 0xFF
            : (pixel & aMask) >>> Integer.numberOfTrailingZeros(aMask);
        final int rMask = cm.getRedMask();
        final int gMask = cm.getGreenMask();
        final int bMask = cm.getBlueMask();
        final int r = (rMask == 0) ? 0
            : (pixel & rMask) >>> Integer.numberOfTrailingZeros(rMask);
        final int g = (gMask == 0) ? 0
            : (pixel & gMask) >>> Integer.numberOfTrailingZeros(gMask);
        final int b = (bMask == 0) ? 0
            : (pixel & bMask) >>> Integer.numberOfTrailingZeros(bMask);
        return (alpha << 24) | (r << 16) | (g << 8) | b;
    }

    private static int pack(int argb, DirectColorModel cm) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        if (cm.isAlphaPremultiplied() && (a != 0) && (a != 0xFF)) {
            r = (r * a + 127) / 255;
            g = (g * a + 127) / 255;
            b = (b * a + 127) / 255;
        }
        int pixel = 0;
        final int aMask = cm.getAlphaMask();
        if (aMask != 0) {
            pixel |= (a << Integer.numberOfTrailingZeros(aMask)) & aMask;
        }
        final int rMask = cm.getRedMask();
        if (rMask != 0) {
            pixel |= (r << Integer.numberOfTrailingZeros(rMask)) & rMask;
        }
        final int gMask = cm.getGreenMask();
        if (gMask != 0) {
            pixel |= (g << Integer.numberOfTrailingZeros(gMask)) & gMask;
        }
        final int bMask = cm.getBlueMask();
        if (bMask != 0) {
            pixel |= (b << Integer.numberOfTrailingZeros(bMask)) & bMask;
        }
        return pixel;
    }

    private static int blend(int p00, int p10, int p01, int p11,
                             double tx, double ty) {
        double w00 = (1.0 - tx) * (1.0 - ty);
        double w10 = tx * (1.0 - ty);
        double w01 = (1.0 - tx) * ty;
        double w11 = tx * ty;
        int a = chan(p00 >>> 24, p10 >>> 24, p01 >>> 24, p11 >>> 24,
            w00, w10, w01, w11);
        int r = chan((p00 >>> 16) & 0xFF, (p10 >>> 16) & 0xFF,
            (p01 >>> 16) & 0xFF, (p11 >>> 16) & 0xFF, w00, w10, w01, w11);
        int g = chan((p00 >>> 8) & 0xFF, (p10 >>> 8) & 0xFF,
            (p01 >>> 8) & 0xFF, (p11 >>> 8) & 0xFF, w00, w10, w01, w11);
        int b = chan(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF,
            w00, w10, w01, w11);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int chan(int c00, int c10, int c01, int c11,
                            double w00, double w10, double w01,
                            double w11) {
        int v = (int) (c00 * w00 + c10 * w10 + c01 * w01 + c11 * w11 + 0.5);
        if (v < 0) {
            return 0;
        }
        if (v > 255) {
            return 255;
        }
        return v;
    }
}
