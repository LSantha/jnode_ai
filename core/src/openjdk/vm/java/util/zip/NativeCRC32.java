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
 * Native bridge for {@link CRC32} (JNode has no zlib; the CRC-32 math is
 * implemented here, stateless).  The running checksum lives in the CRC32
 * instance (the int argument).
 */
class NativeCRC32 {

    private static final int[] TABLE = makeTable();

    private NativeCRC32() {
    }

    private static int[] makeTable() {
        int[] t = new int[256];
        for (int n = 0; n < 256; n++) {
            int c = n;
            for (int k = 8; --k >= 0; ) {
                if ((c & 1) != 0) {
                    c = 0xedb88320 ^ (c >>> 1);
                } else {
                    c = c >>> 1;
                }
            }
            t[n] = c;
        }
        return t;
    }

    private static int update(int crc, int b) {
        int c = ~crc;
        c = TABLE[(c ^ b) & 0xff] ^ (c >>> 8);
        return ~c;
    }

    private static int updateBytes0(int crc, byte[] b, int off, int len) {
        if (b == null || len <= 0) {
            return crc;
        }
        int c = ~crc;
        int end = off + len;
        for (int i = off; i < end; i++) {
            c = TABLE[(c ^ b[i]) & 0xff] ^ (c >>> 8);
        }
        return ~c;
    }

    private static int updateByteBuffer0(int crc, long addr, int off, int len) {
        if (addr == 0 || len <= 0) {
            return crc;
        }
        Unsafe unsafe = Unsafe.getUnsafe();
        int c = ~crc;
        long p = addr + off;
        for (int i = 0; i < len; i++) {
            c = TABLE[(c ^ unsafe.getByte(p + i)) & 0xff] ^ (c >>> 8);
        }
        return ~c;
    }
}
