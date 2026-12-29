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
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.test.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;

import org.jnode.util.ByteBufferUtils;
import org.junit.Test;

public class ByteBufferUtilsTest {

    private static ByteBuffer bufferOf(byte[] bytes) {
        ByteBuffer buf = ByteBuffer.allocate(bytes.length);
        buf.put(bytes);
        buf.flip();
        return buf;
    }

    private static byte[] contents(ByteBuffer buf) {
        ByteBuffer copy = buf.duplicate();
        copy.clear();
        byte[] out = new byte[copy.remaining()];
        copy.get(out);
        return out;
    }

    @Test
    public void testBuffercopyNonZeroOffsetsCopiesExactlyLenBytes() {
        byte[] srcBytes = new byte[] {10, 11, 12, 13, 14, 15, 16, 17, 18, 19};
        ByteBuffer src = bufferOf(srcBytes);
        ByteBuffer dest = bufferOf(new byte[] {100, 101, 102, 103, 104, 105, 106, 107});

        ByteBufferUtils.buffercopy(src, 3, dest, 2, 4);

        assertArrayEquals(new byte[] {100, 101, 13, 14, 15, 16, 106, 107}, contents(dest));
        assertArrayEquals(srcBytes, contents(src));
    }

    @Test
    public void testBuffercopyPositionAndLimitAfterCopy() {
        ByteBuffer src = bufferOf(new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
        ByteBuffer dest = bufferOf(new byte[] {9, 9, 9, 9, 9, 9, 9, 9});
        src.position(0);
        src.limit(2);
        dest.position(1);
        dest.limit(3);

        ByteBufferUtils.buffercopy(src, 2, dest, 3, 3);

        assertEquals(5, src.position());
        assertEquals(5, src.limit());
        assertEquals(0, src.remaining());
        assertEquals(6, dest.position());
        assertEquals(6, dest.limit());
        assertEquals(0, dest.remaining());
    }

    @Test
    public void testBuffercopyZeroLengthAtNonZeroOffsets() {
        byte[] srcBytes = new byte[] {1, 2, 3, 4, 5, 6};
        byte[] destBytes = new byte[] {7, 8, 9, 10, 11, 12};
        ByteBuffer src = bufferOf(srcBytes);
        ByteBuffer dest = bufferOf(destBytes);

        ByteBufferUtils.buffercopy(src, 4, dest, 3, 0);

        assertEquals(4, src.position());
        assertEquals(4, src.limit());
        assertEquals(3, dest.position());
        assertEquals(3, dest.limit());
        assertArrayEquals(srcBytes, contents(src));
        assertArrayEquals(destBytes, contents(dest));
    }

    @Test
    public void testBuffercopyExactFitAtEndOfBuffers() {
        ByteBuffer src = bufferOf(new byte[] {1, 2, 3, 4, 5, 6});
        ByteBuffer dest = bufferOf(new byte[] {0, 0, 0, 0, 0, 0});

        ByteBufferUtils.buffercopy(src, 4, dest, 4, 2);

        assertArrayEquals(new byte[] {0, 0, 0, 0, 5, 6}, contents(dest));
        assertEquals(6, src.position());
        assertEquals(6, src.limit());
        assertEquals(6, dest.position());
        assertEquals(6, dest.limit());
    }

    @Test
    public void testToArrayReturnsRemainingBytesAndAdvancesToLimit() {
        byte[] bytes = new byte[] {10, 11, 12, 13, 14, 15};
        ByteBuffer buf = bufferOf(bytes);
        buf.position(2);
        buf.limit(5);

        byte[] result = ByteBufferUtils.toArray(buf);

        assertArrayEquals(new byte[] {12, 13, 14}, result);
        assertEquals(5, buf.position());
        assertEquals(5, buf.limit());
        assertEquals(0, buf.remaining());
        assertArrayEquals(bytes, contents(buf));

        result[0] = 99;
        assertArrayEquals(bytes, contents(buf));
    }

    @Test
    public void testToArrayEmptyRemainingReturnsEmptyArray() {
        byte[] bytes = new byte[] {1, 2, 3, 4, 5};
        ByteBuffer buf = bufferOf(bytes);
        buf.limit(3);
        buf.position(3);

        byte[] result = ByteBufferUtils.toArray(buf);

        assertEquals(0, result.length);
        assertEquals(3, buf.position());
        assertEquals(3, buf.limit());
        assertArrayEquals(bytes, contents(buf));
    }

    @Test
    public void testByteArrayToArrayReturnsSnapshotAndDrainsBuffer() {
        byte[] bytes = new byte[] {20, 21, 22, 23, 24, 25, 26, 27};
        ByteBuffer buf = bufferOf(bytes);
        buf.position(2);
        buf.limit(6);

        ByteBufferUtils.ByteArray byteArray = ByteBufferUtils.toByteArray(buf);

        assertArrayEquals(new byte[] {22, 23, 24, 25}, byteArray.toArray());
        assertEquals(6, buf.position());
        assertEquals(6, buf.limit());
        assertArrayEquals(bytes, contents(buf));

        buf.put(3, (byte) 99);
        assertArrayEquals(new byte[] {22, 23, 24, 25}, byteArray.toArray());
    }

    @Test
    public void testRefreshByteBufferWritesMutatedSnapshotBack() {
        byte[] bytes = new byte[] {20, 21, 22, 23, 24, 25, 26, 27};
        ByteBuffer buf = bufferOf(bytes);
        buf.position(2);
        buf.limit(6);
        ByteBufferUtils.ByteArray byteArray = ByteBufferUtils.toByteArray(buf);
        byte[] snapshot = byteArray.toArray();
        snapshot[0] = 92;
        snapshot[3] = 95;

        buf.position(0);
        buf.limit(buf.capacity());
        buf.put(2, (byte) 0x11);
        buf.put(5, (byte) 0x11);
        byteArray.refreshByteBuffer();

        assertEquals(6, buf.position());
        assertEquals(6, buf.limit());
        assertArrayEquals(new byte[] {20, 21, 92, 23, 24, 95, 26, 27}, contents(buf));
    }

    @Test
    public void testRefreshByteBufferWithoutMutationRestoresOriginalContents() {
        byte[] bytes = new byte[] {30, 31, 32, 33, 34, 35, 36};
        ByteBuffer buf = bufferOf(bytes);
        buf.position(1);
        buf.limit(5);
        ByteBufferUtils.ByteArray byteArray = ByteBufferUtils.toByteArray(buf);

        buf.put(1, (byte) 0x22);
        buf.put(4, (byte) 0x22);
        buf.position(0);
        buf.limit(buf.capacity());
        byteArray.refreshByteBuffer();

        assertEquals(5, buf.position());
        assertEquals(5, buf.limit());
        assertArrayEquals(bytes, contents(buf));
    }

    @Test
    public void testRefreshByteBufferEmptyRemainingRestoresPositionAndLimit() {
        byte[] bytes = new byte[] {1, 2, 3, 4, 5};
        ByteBuffer buf = bufferOf(bytes);
        buf.limit(2);
        buf.position(2);
        ByteBufferUtils.ByteArray byteArray = ByteBufferUtils.toByteArray(buf);
        assertEquals(0, byteArray.toArray().length);

        buf.position(0);
        buf.limit(buf.capacity());
        byteArray.refreshByteBuffer();

        assertEquals(2, buf.position());
        assertEquals(2, buf.limit());
        assertArrayEquals(bytes, contents(buf));
    }
}
