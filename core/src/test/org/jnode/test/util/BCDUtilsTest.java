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

import static org.junit.Assert.assertEquals;

import org.jnode.util.BCDUtils;
import org.junit.Test;

public class BCDUtilsTest {

    @Test
    public void testBin2BcdZero() {
        assertEquals(0, BCDUtils.bin2bcd(0));
    }

    @Test
    public void testBin2BcdNibbleBoundaries() {
        assertEquals(0x09, BCDUtils.bin2bcd(9));
        assertEquals(0x10, BCDUtils.bin2bcd(10));
        assertEquals(0x19, BCDUtils.bin2bcd(19));
        assertEquals(0x20, BCDUtils.bin2bcd(20));
        assertEquals(0x99, BCDUtils.bin2bcd(99));
    }

    @Test
    public void testBcd2BinNibbleBoundaries() {
        assertEquals(0, BCDUtils.bcd2bin(0x00));
        assertEquals(9, BCDUtils.bcd2bin(0x09));
        assertEquals(10, BCDUtils.bcd2bin(0x10));
        assertEquals(19, BCDUtils.bcd2bin(0x19));
        assertEquals(20, BCDUtils.bcd2bin(0x20));
        assertEquals(99, BCDUtils.bcd2bin(0x99));
    }

    @Test
    public void testBin2BcdRoundTrip0To99() {
        for (int bin = 0; bin <= 99; bin++) {
            assertEquals("bin=" + bin, bin, BCDUtils.bcd2bin(BCDUtils.bin2bcd(bin)));
        }
    }

    @Test
    public void testBcd2BinRoundTripValidBcdValues() {
        for (int tens = 0; tens <= 9; tens++) {
            for (int units = 0; units <= 9; units++) {
                int bcd = (tens << 4) + units;
                assertEquals("bcd=0x" + Integer.toHexString(bcd), bcd,
                    BCDUtils.bin2bcd(BCDUtils.bcd2bin(bcd)));
            }
        }
    }
}
