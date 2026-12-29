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
 * Stateless native bridge for {@link Deflater}.  All zlib deflate state
 * lives in {@link DeflaterState} and is reached through the long handle
 * returned by {@link #init(int, int, boolean)}.
 */
class NativeDeflater {

    private static final Unsafe UNSAFE = Unsafe.getUnsafe();
    private static final long BUF_OFF = offset("buf");
    private static final long OFF_OFF = offset("off");
    private static final long LEN_OFF = offset("len");
    private static final long LEVEL_OFF = offset("level");
    private static final long STRATEGY_OFF = offset("strategy");
    private static final long SET_PARAMS_OFF = offset("setParams");
    private static final long FINISH_OFF = offset("finish");
    private static final long FINISHED_OFF = offset("finished");

    private NativeDeflater() {
    }

    private static long offset(String name) {
        try {
            Field f = Deflater.class.getDeclaredField(name);
            return UNSAFE.objectFieldOffset(f);
        } catch (NoSuchFieldException e) {
            throw new InternalError(e);
        }
    }

    private static void initIDs() {
    }

    private static long init(int level, int strategy, boolean nowrap) {
        return DeflaterState.create(level, strategy, nowrap);
    }

    private static void setDictionary(long addr, byte[] b, int off, int len) {
        DeflaterState.get(addr).setDictionary(b, off, len);
    }

    private static int deflateBytes(Deflater self, long addr,
                                    byte[] b, int off, int len, int flush) {
        DeflaterState st = DeflaterState.get(addr);
        if (UNSAFE.getBoolean(self, SET_PARAMS_OFF)) {
            st.setLevel(UNSAFE.getInt(self, LEVEL_OFF));
            st.setStrategy(UNSAFE.getInt(self, STRATEGY_OFF));
            UNSAFE.putBoolean(self, SET_PARAMS_OFF, false);
        }
        byte[] buf = (byte[]) UNSAFE.getObject(self, BUF_OFF);
        int inOff = UNSAFE.getInt(self, OFF_OFF);
        int inLen = UNSAFE.getInt(self, LEN_OFF);
        if (inLen > 0 && st.needsInput()) {
            st.setInput(buf, inOff, inLen);
        }
        if (UNSAFE.getBoolean(self, FINISH_OFF)) {
            st.finish();
        } else if (flush == Deflater.SYNC_FLUSH
                || flush == Deflater.FULL_FLUSH) {
            // FULL_FLUSH is approximated by SYNC_FLUSH; the engine does not
            // reset its history window (rare in practice).
            st.flush();
        }
        long before = st.getBytesRead();
        int n = st.deflate(b, off, len);
        int consumed = (int) (st.getBytesRead() - before);
        UNSAFE.putInt(self, OFF_OFF, inOff + consumed);
        UNSAFE.putInt(self, LEN_OFF, inLen - consumed);
        if (st.finished()) {
            UNSAFE.putBoolean(self, FINISHED_OFF, true);
        }
        return n;
    }

    private static int getAdler(long addr) {
        return DeflaterState.get(addr).getAdler();
    }

    private static void reset(long addr) {
        DeflaterState.get(addr).reset();
    }

    private static void end(long addr) {
        DeflaterState.release(addr);
    }
}
