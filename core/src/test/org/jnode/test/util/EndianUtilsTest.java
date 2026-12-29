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

import org.jnode.util.BigEndian;
import org.jnode.util.LittleEndian;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class EndianUtilsTest {

    private static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }

    private static byte[] filled(int length, int value) {
        byte[] result = new byte[length];
        for (int i = 0; i < length; i++) {
            result[i] = (byte) value;
        }
        return result;
    }

    private static byte[] reversed(byte[] src) {
        byte[] result = new byte[src.length];
        for (int i = 0; i < src.length; i++) {
            result[i] = src[src.length - 1 - i];
        }
        return result;
    }

    @Test
    public void testBigEndianInt8Boundaries() {
        assertEquals(0, BigEndian.getUInt8(bytes(0x00), 0));
        assertEquals(0, BigEndian.getInt8(bytes(0x00), 0));
        assertEquals(0x7F, BigEndian.getUInt8(bytes(0x7F), 0));
        assertEquals(0x7F, BigEndian.getInt8(bytes(0x7F), 0));
        assertEquals(0x80, BigEndian.getUInt8(bytes(0x80), 0));
        assertEquals(-0x80, BigEndian.getInt8(bytes(0x80), 0));
        assertEquals(0xFF, BigEndian.getUInt8(bytes(0xFF), 0));
        assertEquals(-1, BigEndian.getInt8(bytes(0xFF), 0));
        assertEquals(0x80, BigEndian.getUInt8(bytes(0x55, 0x80, 0x55), 1));
        assertEquals(-0x80, BigEndian.getInt8(bytes(0x55, 0x80, 0x55), 1));
    }

    @Test
    public void testBigEndianInt16BoundariesAndOffset() {
        assertEquals(0, BigEndian.getUInt16(bytes(0x00, 0x00), 0));
        assertEquals(0, BigEndian.getInt16(bytes(0x00, 0x00), 0));
        assertEquals(0x1234, BigEndian.getUInt16(bytes(0x12, 0x34), 0));
        assertEquals(0x1234, BigEndian.getInt16(bytes(0x12, 0x34), 0));
        assertEquals(0x7FFF, BigEndian.getUInt16(bytes(0x7F, 0xFF), 0));
        assertEquals(0x7FFF, BigEndian.getInt16(bytes(0x7F, 0xFF), 0));
        assertEquals(0x8000, BigEndian.getUInt16(bytes(0x80, 0x00), 0));
        assertEquals(-0x8000, BigEndian.getInt16(bytes(0x80, 0x00), 0));
        assertEquals(0xFFFF, BigEndian.getUInt16(bytes(0xFF, 0xFF), 0));
        assertEquals(-1, BigEndian.getInt16(bytes(0xFF, 0xFF), 0));
        assertEquals(0x1234, BigEndian.getUInt16(bytes(0x55, 0x55, 0x12, 0x34, 0x55), 2));
        assertEquals(-1, BigEndian.getInt16(bytes(0x55, 0xFF, 0xFF, 0x55), 1));
    }

    @Test
    public void testBigEndianInt24BoundariesAndOffset() {
        assertEquals(0, BigEndian.getUInt24(bytes(0x00, 0x00, 0x00), 0));
        assertEquals(0, BigEndian.getInt24(bytes(0x00, 0x00, 0x00), 0));
        assertEquals(0x123456, BigEndian.getUInt24(bytes(0x12, 0x34, 0x56), 0));
        assertEquals(0x123456, BigEndian.getInt24(bytes(0x12, 0x34, 0x56), 0));
        assertEquals(0x7FFFFF, BigEndian.getUInt24(bytes(0x7F, 0xFF, 0xFF), 0));
        assertEquals(0x7FFFFF, BigEndian.getInt24(bytes(0x7F, 0xFF, 0xFF), 0));
        assertEquals(0x800000, BigEndian.getUInt24(bytes(0x80, 0x00, 0x00), 0));
        assertEquals(-0x800000, BigEndian.getInt24(bytes(0x80, 0x00, 0x00), 0));
        assertEquals(0xFFFFFF, BigEndian.getUInt24(bytes(0xFF, 0xFF, 0xFF), 0));
        assertEquals(-1, BigEndian.getInt24(bytes(0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x123456, BigEndian.getUInt24(bytes(0x55, 0x12, 0x34, 0x56, 0x55), 1));
        assertEquals(-0x800000, BigEndian.getInt24(bytes(0x55, 0x55, 0x80, 0x00, 0x00), 2));
    }

    @Test
    public void testBigEndianInt32BoundariesAndOffset() {
        assertEquals(0L, BigEndian.getUInt32(bytes(0x00, 0x00, 0x00, 0x00), 0));
        assertEquals(0, BigEndian.getInt32(bytes(0x00, 0x00, 0x00, 0x00), 0));
        assertEquals(0x12345678L, BigEndian.getUInt32(bytes(0x12, 0x34, 0x56, 0x78), 0));
        assertEquals(0x12345678, BigEndian.getInt32(bytes(0x12, 0x34, 0x56, 0x78), 0));
        assertEquals(0x7FFFFFFFL, BigEndian.getUInt32(bytes(0x7F, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x7FFFFFFF, BigEndian.getInt32(bytes(0x7F, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x80000000L, BigEndian.getUInt32(bytes(0x80, 0x00, 0x00, 0x00), 0));
        assertEquals(Integer.MIN_VALUE, BigEndian.getInt32(bytes(0x80, 0x00, 0x00, 0x00), 0));
        assertEquals(0xFFFFFFFFL, BigEndian.getUInt32(bytes(0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(-1, BigEndian.getInt32(bytes(0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x12345678L, BigEndian.getUInt32(bytes(0x55, 0x55, 0x12, 0x34, 0x56, 0x78, 0x55), 2));
        assertEquals(Integer.MIN_VALUE, BigEndian.getInt32(bytes(0x55, 0x80, 0x00, 0x00, 0x00), 1));
    }

    @Test
    public void testBigEndianInt48BoundariesAndOffset() {
        assertEquals(0L, BigEndian.getUInt48(bytes(0, 0, 0, 0, 0, 0), 0));
        assertEquals(0L, BigEndian.getInt48(bytes(0, 0, 0, 0, 0, 0), 0));
        assertEquals(0x123456789ABCL, BigEndian.getUInt48(bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC), 0));
        assertEquals(0x123456789ABCL, BigEndian.getInt48(bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC), 0));
        assertEquals(0x7FFFFFFFFFFFL, BigEndian.getUInt48(bytes(0x7F, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x7FFFFFFFFFFFL, BigEndian.getInt48(bytes(0x7F, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x800000000000L, BigEndian.getUInt48(bytes(0x80, 0, 0, 0, 0, 0), 0));
        assertEquals(-0x800000000000L, BigEndian.getInt48(bytes(0x80, 0, 0, 0, 0, 0), 0));
        assertEquals(0xFFFFFFFFFFFFL, BigEndian.getUInt48(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(-1L, BigEndian.getInt48(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(1L, BigEndian.getUInt48(bytes(0x55, 0, 0, 0, 0, 0, 1, 0x55), 1));
        assertEquals(-1L, BigEndian.getInt48(bytes(0x55, 0x55, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 2));
    }

    @Test
    public void testBigEndianInt64BoundariesAndOffset() {
        assertEquals(0L, BigEndian.getInt64(bytes(0, 0, 0, 0, 0, 0, 0, 0), 0));
        assertEquals(0x123456789ABCDEF0L, BigEndian.getInt64(bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0xF0), 0));
        assertEquals(Long.MAX_VALUE, BigEndian.getInt64(bytes(0x7F, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(Long.MIN_VALUE, BigEndian.getInt64(bytes(0x80, 0, 0, 0, 0, 0, 0, 0), 0));
        assertEquals(-1L, BigEndian.getInt64(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x123456789ABCDEF0L, BigEndian.getInt64(bytes(0x55, 0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0xF0, 0x55), 1));
        assertEquals(Long.MIN_VALUE, BigEndian.getInt64(bytes(0x55, 0x55, 0x80, 0, 0, 0, 0, 0, 0, 0), 2));
    }

    @Test
    public void testLittleEndianBoundaries() {
        assertEquals(0x80, LittleEndian.getUInt8(bytes(0x80), 0));
        assertEquals(-0x80, LittleEndian.getInt8(bytes(0x80), 0));
        assertEquals(0xFF, LittleEndian.getUInt8(bytes(0xFF), 0));
        assertEquals(-1, LittleEndian.getInt8(bytes(0xFF), 0));
        assertEquals(0x1234, LittleEndian.getUInt16(bytes(0x34, 0x12), 0));
        assertEquals(0x1234, LittleEndian.getInt16(bytes(0x34, 0x12), 0));
        assertEquals(0x8000, LittleEndian.getUInt16(bytes(0x00, 0x80), 0));
        assertEquals(-0x8000, LittleEndian.getInt16(bytes(0x00, 0x80), 0));
        assertEquals(0xFFFF, LittleEndian.getUInt16(bytes(0xFF, 0xFF), 0));
        assertEquals(-1, LittleEndian.getInt16(bytes(0xFF, 0xFF), 0));
        assertEquals(0x123456, LittleEndian.getUInt24(bytes(0x56, 0x34, 0x12), 0));
        assertEquals(0x7FFFFF, LittleEndian.getInt24(bytes(0xFF, 0xFF, 0x7F), 0));
        assertEquals(0x800000, LittleEndian.getUInt24(bytes(0x00, 0x00, 0x80), 0));
        assertEquals(-0x800000, LittleEndian.getInt24(bytes(0x00, 0x00, 0x80), 0));
        assertEquals(0xFFFFFF, LittleEndian.getUInt24(bytes(0xFF, 0xFF, 0xFF), 0));
        assertEquals(-1, LittleEndian.getInt24(bytes(0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x12345678L, LittleEndian.getUInt32(bytes(0x78, 0x56, 0x34, 0x12), 0));
        assertEquals(0x80000000L, LittleEndian.getUInt32(bytes(0x00, 0x00, 0x00, 0x80), 0));
        assertEquals(Integer.MIN_VALUE, LittleEndian.getInt32(bytes(0x00, 0x00, 0x00, 0x80), 0));
        assertEquals(0xFFFFFFFFL, LittleEndian.getUInt32(bytes(0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(-1, LittleEndian.getInt32(bytes(0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x123456789ABCL, LittleEndian.getUInt48(bytes(0xBC, 0x9A, 0x78, 0x56, 0x34, 0x12), 0));
        assertEquals(0x800000000000L, LittleEndian.getUInt48(bytes(0, 0, 0, 0, 0, 0x80), 0));
        assertEquals(-0x800000000000L, LittleEndian.getInt48(bytes(0, 0, 0, 0, 0, 0x80), 0));
        assertEquals(-1L, LittleEndian.getInt48(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
        assertEquals(0x123456789ABCDEF0L, LittleEndian.getInt64(bytes(0xF0, 0xDE, 0xBC, 0x9A, 0x78, 0x56, 0x34, 0x12), 0));
        assertEquals(Long.MIN_VALUE, LittleEndian.getInt64(bytes(0, 0, 0, 0, 0, 0, 0, 0x80), 0));
        assertEquals(Long.MAX_VALUE, LittleEndian.getInt64(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F), 0));
        assertEquals(-1L, LittleEndian.getInt64(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 0));
    }

    @Test
    public void testLittleEndianOffsets() {
        assertEquals(0x1234, LittleEndian.getUInt16(bytes(0x55, 0x55, 0x34, 0x12, 0x55), 2));
        assertEquals(-0x8000, LittleEndian.getInt16(bytes(0x55, 0x00, 0x80, 0x55), 1));
        assertEquals(0x123456, LittleEndian.getUInt24(bytes(0x55, 0x56, 0x34, 0x12, 0x55), 1));
        assertEquals(-1, LittleEndian.getInt24(bytes(0x55, 0x55, 0xFF, 0xFF, 0xFF), 2));
        assertEquals(0x12345678L, LittleEndian.getUInt32(bytes(0x55, 0x55, 0x78, 0x56, 0x34, 0x12, 0x55), 2));
        assertEquals(Integer.MIN_VALUE, LittleEndian.getInt32(bytes(0x55, 0x00, 0x00, 0x00, 0x80), 1));
        assertEquals(1L, LittleEndian.getUInt48(bytes(0x55, 1, 0, 0, 0, 0, 0), 1));
        assertEquals(-1L, LittleEndian.getInt48(bytes(0x55, 0x55, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF), 2));
        assertEquals(0x123456789ABCDEF0L, LittleEndian.getInt64(bytes(0x55, 0xF0, 0xDE, 0xBC, 0x9A, 0x78, 0x56, 0x34, 0x12, 0x55), 1));
        assertEquals(Long.MIN_VALUE, LittleEndian.getInt64(bytes(0x55, 0x55, 0, 0, 0, 0, 0, 0, 0, 0x80), 2));
    }

    @Test
    public void testBigEndianSetGetRoundTripsAtOffset() {
        byte[] buf = filled(16, 0x55);
        BigEndian.setInt8(buf, 3, -1);
        assertEquals(-1, BigEndian.getInt8(buf, 3));
        assertEquals(0xFF, BigEndian.getUInt8(buf, 3));
        BigEndian.setInt16(buf, 3, 0x1234);
        assertEquals(0x1234, BigEndian.getInt16(buf, 3));
        assertEquals(0x1234, BigEndian.getUInt16(buf, 3));
        assertArrayEquals(bytes(0x12, 0x34), new byte[] {buf[3], buf[4]});
        BigEndian.setInt16(buf, 3, -0x8000);
        assertEquals(-0x8000, BigEndian.getInt16(buf, 3));
        assertEquals(0x8000, BigEndian.getUInt16(buf, 3));
        BigEndian.setInt24(buf, 3, 0x123456);
        assertEquals(0x123456, BigEndian.getInt24(buf, 3));
        assertEquals(0x123456, BigEndian.getUInt24(buf, 3));
        assertArrayEquals(bytes(0x12, 0x34, 0x56), new byte[] {buf[3], buf[4], buf[5]});
        BigEndian.setInt24(buf, 3, -1);
        assertEquals(-1, BigEndian.getInt24(buf, 3));
        assertEquals(0xFFFFFF, BigEndian.getUInt24(buf, 3));
        BigEndian.setInt32(buf, 3, 0x12345678);
        assertEquals(0x12345678, BigEndian.getInt32(buf, 3));
        assertEquals(0x12345678L, BigEndian.getUInt32(buf, 3));
        assertArrayEquals(bytes(0x12, 0x34, 0x56, 0x78), new byte[] {buf[3], buf[4], buf[5], buf[6]});
        BigEndian.setInt32(buf, 3, Integer.MIN_VALUE);
        assertEquals(Integer.MIN_VALUE, BigEndian.getInt32(buf, 3));
        assertEquals(0x80000000L, BigEndian.getUInt32(buf, 3));
        BigEndian.setInt32(buf, 3, -1);
        assertEquals(0xFFFFFFFFL, BigEndian.getUInt32(buf, 3));
        BigEndian.setInt48(buf, 3, 0x123456789ABCL);
        assertEquals(0x123456789ABCL, BigEndian.getInt48(buf, 3));
        assertEquals(0x123456789ABCL, BigEndian.getUInt48(buf, 3));
        assertArrayEquals(bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC), new byte[] {buf[3], buf[4], buf[5], buf[6], buf[7], buf[8]});
        BigEndian.setInt48(buf, 3, -0x800000000000L);
        assertEquals(-0x800000000000L, BigEndian.getInt48(buf, 3));
        assertEquals(0x800000000000L, BigEndian.getUInt48(buf, 3));
        BigEndian.setInt48(buf, 3, -1L);
        assertEquals(-1L, BigEndian.getInt48(buf, 3));
        assertEquals(0xFFFFFFFFFFFFL, BigEndian.getUInt48(buf, 3));
        BigEndian.setInt64(buf, 3, 0x123456789ABCDEF0L);
        assertEquals(0x123456789ABCDEF0L, BigEndian.getInt64(buf, 3));
        assertArrayEquals(bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0xF0), new byte[] {buf[3], buf[4], buf[5], buf[6], buf[7], buf[8], buf[9], buf[10]});
        BigEndian.setInt64(buf, 3, Long.MIN_VALUE);
        assertEquals(Long.MIN_VALUE, BigEndian.getInt64(buf, 3));
        BigEndian.setInt64(buf, 3, -1L);
        assertEquals(-1L, BigEndian.getInt64(buf, 3));
        assertEquals(0x55, buf[2] & 0xFF);
        assertEquals(0x55, buf[11] & 0xFF);
    }

    @Test
    public void testLittleEndianSetGetRoundTripsAtOffset() {
        byte[] buf = filled(16, 0x55);
        LittleEndian.setInt8(buf, 3, -128);
        assertEquals(-128, LittleEndian.getInt8(buf, 3));
        assertEquals(0x80, LittleEndian.getUInt8(buf, 3));
        LittleEndian.setInt16(buf, 3, 0x1234);
        assertEquals(0x1234, LittleEndian.getInt16(buf, 3));
        assertEquals(0x1234, LittleEndian.getUInt16(buf, 3));
        assertArrayEquals(bytes(0x34, 0x12), new byte[] {buf[3], buf[4]});
        LittleEndian.setInt24(buf, 3, 0x123456);
        assertEquals(0x123456, LittleEndian.getInt24(buf, 3));
        assertEquals(0x123456, LittleEndian.getUInt24(buf, 3));
        assertArrayEquals(bytes(0x56, 0x34, 0x12), new byte[] {buf[3], buf[4], buf[5]});
        LittleEndian.setInt24(buf, 3, -1);
        assertEquals(-1, LittleEndian.getInt24(buf, 3));
        assertEquals(0xFFFFFF, LittleEndian.getUInt24(buf, 3));
        LittleEndian.setInt32(buf, 3, 0x12345678);
        assertEquals(0x12345678, LittleEndian.getInt32(buf, 3));
        assertEquals(0x12345678L, LittleEndian.getUInt32(buf, 3));
        assertArrayEquals(bytes(0x78, 0x56, 0x34, 0x12), new byte[] {buf[3], buf[4], buf[5], buf[6]});
        LittleEndian.setInt32(buf, 3, Integer.MIN_VALUE);
        assertEquals(Integer.MIN_VALUE, LittleEndian.getInt32(buf, 3));
        assertEquals(0x80000000L, LittleEndian.getUInt32(buf, 3));
        LittleEndian.setInt48(buf, 3, 0x123456789ABCL);
        assertEquals(0x123456789ABCL, LittleEndian.getInt48(buf, 3));
        assertEquals(0x123456789ABCL, LittleEndian.getUInt48(buf, 3));
        assertArrayEquals(bytes(0xBC, 0x9A, 0x78, 0x56, 0x34, 0x12), new byte[] {buf[3], buf[4], buf[5], buf[6], buf[7], buf[8]});
        LittleEndian.setInt48(buf, 3, -1L);
        assertEquals(-1L, LittleEndian.getInt48(buf, 3));
        assertEquals(0xFFFFFFFFFFFFL, LittleEndian.getUInt48(buf, 3));
        LittleEndian.setInt64(buf, 3, 0x123456789ABCDEF0L);
        assertEquals(0x123456789ABCDEF0L, LittleEndian.getInt64(buf, 3));
        assertArrayEquals(bytes(0xF0, 0xDE, 0xBC, 0x9A, 0x78, 0x56, 0x34, 0x12), new byte[] {buf[3], buf[4], buf[5], buf[6], buf[7], buf[8], buf[9], buf[10]});
        LittleEndian.setInt64(buf, 3, Long.MAX_VALUE);
        assertEquals(Long.MAX_VALUE, LittleEndian.getInt64(buf, 3));
        LittleEndian.setInt64(buf, 3, Long.MIN_VALUE);
        assertEquals(Long.MIN_VALUE, LittleEndian.getInt64(buf, 3));
        assertEquals(0x55, buf[2] & 0xFF);
        assertEquals(0x55, buf[11] & 0xFF);
    }

    @Test
    public void testReversedByteOrderCrossCheck() {
        byte[] be16 = bytes(0x12, 0x34);
        assertEquals(BigEndian.getUInt16(be16, 0), LittleEndian.getUInt16(reversed(be16), 0));
        assertEquals(0x3412, LittleEndian.getUInt16(be16, 0));
        byte[] be24 = bytes(0x12, 0x34, 0x56);
        assertEquals(BigEndian.getUInt24(be24, 0), LittleEndian.getUInt24(reversed(be24), 0));
        assertEquals(0x563412, LittleEndian.getUInt24(be24, 0));
        byte[] be32 = bytes(0x12, 0x34, 0x56, 0x78);
        assertEquals(BigEndian.getUInt32(be32, 0), LittleEndian.getUInt32(reversed(be32), 0));
        assertEquals(0x78563412L, LittleEndian.getUInt32(be32, 0));
        assertEquals(BigEndian.getInt32(be32, 0), LittleEndian.getInt32(reversed(be32), 0));
        byte[] be48 = bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC);
        assertEquals(BigEndian.getUInt48(be48, 0), LittleEndian.getUInt48(reversed(be48), 0));
        assertEquals(0xBC9A78563412L, LittleEndian.getUInt48(be48, 0));
        byte[] be64 = bytes(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0xF0);
        assertEquals(BigEndian.getInt64(be64, 0), LittleEndian.getInt64(reversed(be64), 0));
        byte[] bigBuf = new byte[4];
        byte[] littleBuf = new byte[4];
        BigEndian.setInt32(bigBuf, 0, 0x12345678);
        LittleEndian.setInt32(littleBuf, 0, 0x12345678);
        assertArrayEquals(reversed(bigBuf), littleBuf);
        assertEquals(0x78563412, LittleEndian.getInt32(bigBuf, 0));
        byte[] big64 = new byte[8];
        byte[] little64 = new byte[8];
        BigEndian.setInt64(big64, 0, 0x123456789ABCDEF0L);
        LittleEndian.setInt64(little64, 0, 0x123456789ABCDEF0L);
        assertArrayEquals(reversed(big64), little64);
    }

    @Test
    public void testBigEndianCharRoundTrip() {
        byte[] buf = filled(8, 0x55);
        BigEndian.setChar(buf, 2, 'A');
        assertEquals('A', BigEndian.getChar(buf, 2));
        assertArrayEquals(bytes(0x00, 0x41), new byte[] {buf[2], buf[3]});
        BigEndian.setChar(buf, 2, (char) 0xFFFE);
        assertEquals((char) 0xFFFE, BigEndian.getChar(buf, 2));
        assertArrayEquals(bytes(0xFF, 0xFE), new byte[] {buf[2], buf[3]});
        assertEquals(0x55, buf[1] & 0xFF);
        assertEquals(0x55, buf[4] & 0xFF);
    }
}
