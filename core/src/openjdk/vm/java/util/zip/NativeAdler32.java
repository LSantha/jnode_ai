/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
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
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package java.util.zip;

import sun.misc.Unsafe;

/**
 * Native bridge for {@link Adler32} (JNode has no zlib; the checksum math is
 * implemented here, stateless).  All state lives in the Adler32 instance
 * (the int argument), this class only provides the update primitives.
 */
class NativeAdler32 {

    private static final int BASE = 65521;
    private static final int NMAX = 5552;

    private NativeAdler32() {
    }

    private static int update(int adler, int b) {
        int s1 = adler & 0xffff;
        int s2 = (adler >>> 16) & 0xffff;
        s1 += (b & 0xff);
        if (s1 >= BASE) {
            s1 -= BASE;
        }
        s2 += s1;
        if (s2 >= BASE) {
            s2 -= BASE;
        }
        return (s2 << 16) | s1;
    }

    private static int updateBytes(int adler, byte[] b, int off, int len) {
        if (b == null || len <= 0) {
            return adler;
        }
        int s1 = adler & 0xffff;
        int s2 = (adler >>> 16) & 0xffff;
        int i = off;
        int end = off + len;
        while (i < end) {
            int chunk = Math.min(end - i, NMAX);
            int stop = i + chunk;
            while (i < stop) {
                s1 += (b[i++] & 0xff);
                s2 += s1;
            }
            s1 %= BASE;
            s2 %= BASE;
        }
        return (s2 << 16) | s1;
    }

    private static int updateByteBuffer(int adler, long addr, int off, int len) {
        if (addr == 0 || len <= 0) {
            return adler;
        }
        Unsafe unsafe = Unsafe.getUnsafe();
        int s1 = adler & 0xffff;
        int s2 = (adler >>> 16) & 0xffff;
        long p = addr + off;
        for (int i = 0; i < len; i++) {
            s1 += (unsafe.getByte(p + i) & 0xff);
            s2 += s1;
        }
        return ((s2 % BASE) << 16) | (s1 % BASE);
    }
}
