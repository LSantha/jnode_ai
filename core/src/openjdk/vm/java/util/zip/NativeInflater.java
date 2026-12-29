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

import java.lang.reflect.Field;
import sun.misc.Unsafe;

/**
 * Stateless native bridge for {@link Inflater}.  All zlib inflate state
 * lives in {@link InflaterState} and is reached through the long handle
 * returned by {@link #init(boolean)}.
 */
class NativeInflater {

    private static final Unsafe UNSAFE = Unsafe.getUnsafe();
    private static final long BUF_OFF = offset("buf");
    private static final long OFF_OFF = offset("off");
    private static final long LEN_OFF = offset("len");
    private static final long FINISHED_OFF = offset("finished");
    private static final long NEED_DICT_OFF = offset("needDict");

    private NativeInflater() {
    }

    private static long offset(String name) {
        try {
            Field f = Inflater.class.getDeclaredField(name);
            return UNSAFE.objectFieldOffset(f);
        } catch (NoSuchFieldException e) {
            throw new InternalError(e);
        }
    }

    private static void initIDs() {
    }

    private static long init(boolean nowrap) {
        return InflaterState.create(nowrap);
    }

    private static void setDictionary(long addr, byte[] b, int off, int len) {
        InflaterState.get(addr).setDictionary(b, off, len);
    }

    private static int inflateBytes(Inflater self, long addr,
                                    byte[] b, int off, int len)
            throws DataFormatException {
        InflaterState st = InflaterState.get(addr);
        byte[] buf = (byte[]) UNSAFE.getObject(self, BUF_OFF);
        int inOff = UNSAFE.getInt(self, OFF_OFF);
        int inLen = UNSAFE.getInt(self, LEN_OFF);
        if (inLen > 0 && st.needsInput()) {
            st.setInput(buf, inOff, inLen);
        }
        long before = st.getBytesRead();
        int n = st.inflate(b, off, len);
        int consumed = (int) (st.getBytesRead() - before);
        UNSAFE.putInt(self, OFF_OFF, inOff + consumed);
        UNSAFE.putInt(self, LEN_OFF, inLen - consumed);
        UNSAFE.putBoolean(self, NEED_DICT_OFF, st.needsDictionary());
        UNSAFE.putBoolean(self, FINISHED_OFF, st.finished());
        return n;
    }

    private static int getAdler(long addr) {
        return InflaterState.get(addr).getAdler();
    }

    private static void reset(long addr) {
        InflaterState.get(addr).reset();
    }

    private static void end(long addr) {
        InflaterState.release(addr);
    }
}
