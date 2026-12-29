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

package org.jnode.net.ipv4.bootp;

import java.net.DatagramPacket;

import org.jnode.net.SocketBuffer;
import org.jnode.net.ipv4.IPv4Address;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BOOTPSubnetMaskTest {

    private static final IPv4Address SUBNET_MASK = new IPv4Address("255.255.255.0");

    private static void writeAddress(byte[] data, int offset, String address) {
        final IPv4Address addr = new IPv4Address(address);
        for (int i = 0; i < 4; i++) {
            data[offset + i] = addr.get(i);
        }
    }

    private static byte[] option(int code, int... values) {
        final byte[] result = new byte[values.length + 2];
        result[0] = (byte) code;
        result[1] = (byte) values.length;
        for (int i = 0; i < values.length; i++) {
            result[i + 2] = (byte) values[i];
        }
        return result;
    }

    private static byte[] concat(byte[]... parts) {
        int length = 0;
        for (int i = 0; i < parts.length; i++) {
            length += parts[i].length;
        }
        final byte[] result = new byte[length];
        int offset = 0;
        for (int i = 0; i < parts.length; i++) {
            System.arraycopy(parts[i], 0, result, offset, parts[i].length);
            offset += parts[i].length;
        }
        return result;
    }

    private static byte[] replyWithOptions(byte[] options) {
        final byte[] data = new byte[BOOTPMessage.SIZE];
        data[0] = BOOTPHeader.BOOTREPLY;
        data[1] = 1;
        data[2] = 6;
        writeAddress(data, 16, "10.0.2.15");
        writeAddress(data, 20, "10.0.2.2");
        writeAddress(data, 24, "0.0.0.0");
        data[BOOTPHeader.SIZE] = 99;
        data[BOOTPHeader.SIZE + 1] = (byte) 130;
        data[BOOTPHeader.SIZE + 2] = 83;
        data[BOOTPHeader.SIZE + 3] = 99;
        System.arraycopy(options, 0, data, BOOTPHeader.SIZE + 4, options.length);
        return data;
    }

    private static BOOTPHeader header(byte[] data) {
        return new BOOTPHeader(new SocketBuffer(data, 0, data.length));
    }

    @Test
    public void testSubnetMaskOptionIsParsed() {
        final byte[] options = concat(new byte[] {0}, option(3, 10, 0, 2, 2),
                option(BOOTPHeader.SUBNET_MASK_OPTION, 255, 255, 255, 0), new byte[] {-1});
        final BOOTPHeader hdr = header(replyWithOptions(options));

        assertEquals(new IPv4Address("10.0.2.15"), new IPv4Address(hdr.getYourIPAddress()));
        assertEquals(SUBNET_MASK, hdr.getSubnetMask());
    }

    @Test
    public void testSubnetMaskOptionIsParsedFromDatagramPacket() {
        final byte[] options = concat(option(1, 255, 255, 255, 0), new byte[] {-1});
        final byte[] data = replyWithOptions(options);
        final DatagramPacket packet = new DatagramPacket(data, data.length);

        assertEquals(SUBNET_MASK, new BOOTPMessage(packet).getHeader().getSubnetMask());
    }

    @Test
    public void testMissingSubnetMaskOptionFallsBackToClassfulMask() {
        final byte[] options = concat(option(3, 10, 0, 2, 2), new byte[] {-1});
        final BOOTPHeader hdr = header(replyWithOptions(options));

        assertNull(hdr.getSubnetMask());
        assertEquals(new IPv4Address("255.0.0.0"),
                BOOTPClient.resolveSubnetMask(new IPv4Address("10.0.2.15"), hdr.getSubnetMask()));
        assertEquals(new IPv4Address("255.255.0.0"),
                BOOTPClient.resolveSubnetMask(new IPv4Address("172.16.0.5"), hdr.getSubnetMask()));
        assertEquals(new IPv4Address("255.255.255.0"),
                BOOTPClient.resolveSubnetMask(new IPv4Address("192.168.1.5"), hdr.getSubnetMask()));
    }

    @Test
    public void testResolveSubnetMaskPrefersOptionOverClassfulMask() {
        assertEquals(SUBNET_MASK,
                BOOTPClient.resolveSubnetMask(new IPv4Address("10.0.2.15"), SUBNET_MASK));
    }

    @Test
    public void testWrongMagicCookieReturnsNull() {
        final byte[] options = concat(option(1, 255, 255, 255, 0), new byte[] {-1});
        final byte[] data = replyWithOptions(options);
        data[BOOTPHeader.SIZE] = 0;

        assertNull(header(data).getSubnetMask());
    }

    @Test
    public void testTruncatedSubnetMaskOptionReturnsNull() {
        final byte[] options = option(1, 255, 255, 255, 0);
        final byte[] data = replyWithOptions(options);
        final byte[] truncated = new byte[BOOTPHeader.SIZE + 4 + 4];
        System.arraycopy(data, 0, truncated, 0, truncated.length);

        assertNull(header(truncated).getSubnetMask());
    }

    @Test
    public void testShortSubnetMaskOptionReturnsNull() {
        final byte[] options = concat(option(1, 255, 255), new byte[] {-1});

        assertNull(header(replyWithOptions(options)).getSubnetMask());
    }

    @Test
    public void testSubnetMaskAfterEndOptionIsIgnored() {
        final byte[] options = concat(new byte[] {-1}, option(1, 255, 255, 255, 0));

        assertNull(header(replyWithOptions(options)).getSubnetMask());
    }

    @Test
    public void testAnySubnetMaskOptionReturnsNull() {
        final byte[] options = concat(option(1, 0, 0, 0, 0), new byte[] {-1});

        assertNull(header(replyWithOptions(options)).getSubnetMask());
    }
}
