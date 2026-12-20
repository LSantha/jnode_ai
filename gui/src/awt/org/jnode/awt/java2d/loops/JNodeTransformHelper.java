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
import java.awt.image.Raster;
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

        int[] srcPix = new int[4];
        int[] dstPix = new int[4];
        boolean nearest = (txtype == 1); // TYPE_NEAREST_NEIGHBOR
        int firstRow = -1;
        int lastRow = -1;

        for (int y = dy1; y < dy2; y++) {
            int devY = y + dyoff;
            int left = -1;
            int right = -1;
            for (int x = dx1; x < dx2; x++) {
                int devX = x + dxoff;
                double fx = im00 * devX + im01 * devY + im02;
                double fy = im10 * devX + im11 * devY + im12;
                if (fx < sx1 || fx >= sx2 || fy < sy1 || fy >= sy2) {
                    continue;
                }
                int argb;
                if (nearest) {
                    int ix = (int) Math.floor(fx + 0.5);
                    int iy = (int) Math.floor(fy + 0.5);
                    if (ix < sx1) {
                        ix = sx1;
                    } else if (ix >= sx2) {
                        ix = sx2 - 1;
                    }
                    if (iy < sy1) {
                        iy = sy1;
                    } else if (iy >= sy2) {
                        iy = sy2 - 1;
                    }
                    srcRaster.getPixel(ix, iy, srcPix);
                    argb = srcCM.getRGB(srcPix);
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
                    if (ix1 < sx1) {
                        ix1 = sx1;
                    } else if (ix1 >= sx2) {
                        ix1 = sx2 - 1;
                    }
                    if (ix2 < sx1) {
                        ix2 = sx1;
                    } else if (ix2 >= sx2) {
                        ix2 = sx2 - 1;
                    }
                    if (iy1 < sy1) {
                        iy1 = sy1;
                    } else if (iy1 >= sy2) {
                        iy1 = sy2 - 1;
                    }
                    if (iy2 < sy1) {
                        iy2 = sy1;
                    } else if (iy2 >= sy2) {
                        iy2 = sy2 - 1;
                    }
                    int p00 = sample(srcRaster, srcCM, srcPix, ix1, iy1);
                    int p10 = sample(srcRaster, srcCM, srcPix, ix2, iy1);
                    int p01 = sample(srcRaster, srcCM, srcPix, ix1, iy2);
                    int p11 = sample(srcRaster, srcCM, srcPix, ix2, iy2);
                    argb = blend(p00, p10, p01, p11, tx, ty);
                }
                dstCM.getDataElements(argb, dstPix);
                dstW.setPixel(x, y, dstPix);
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

    private static int sample(Raster raster, ColorModel cm,
                              int[] pix, int x, int y) {
        raster.getPixel(x, y, pix);
        return cm.getRGB(pix);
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
