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

import org.jnode.util.BooleanUtils;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BooleanUtilsTest {

    @Test
    public void testValueOfNull() {
        assertFalse(BooleanUtils.valueOf(null));
    }

    @Test
    public void testValueOfAcceptedLiterals() {
        assertTrue(BooleanUtils.valueOf("true"));
        assertTrue(BooleanUtils.valueOf("on"));
        assertTrue(BooleanUtils.valueOf("yes"));
        assertTrue(BooleanUtils.valueOf("1"));
    }

    @Test
    public void testValueOfCaseInsensitive() {
        assertTrue(BooleanUtils.valueOf("TRUE"));
        assertTrue(BooleanUtils.valueOf("True"));
        assertTrue(BooleanUtils.valueOf("On"));
        assertTrue(BooleanUtils.valueOf("YeS"));
        assertTrue(BooleanUtils.valueOf("YES"));
        assertTrue(BooleanUtils.valueOf("oN"));
    }

    @Test
    public void testValueOfSurroundingWhitespace() {
        assertTrue(BooleanUtils.valueOf(" true "));
        assertTrue(BooleanUtils.valueOf("  on"));
        assertTrue(BooleanUtils.valueOf("yes  "));
        assertTrue(BooleanUtils.valueOf(" 1 "));
        assertTrue(BooleanUtils.valueOf("\ttrue\n"));
        assertTrue(BooleanUtils.valueOf(" TRUE "));
    }

    @Test
    public void testValueOfRejectedLiterals() {
        assertFalse(BooleanUtils.valueOf("false"));
        assertFalse(BooleanUtils.valueOf("off"));
        assertFalse(BooleanUtils.valueOf("no"));
        assertFalse(BooleanUtils.valueOf("0"));
        assertFalse(BooleanUtils.valueOf("y"));
        assertFalse(BooleanUtils.valueOf("t"));
        assertFalse(BooleanUtils.valueOf(""));
    }

    @Test
    public void testValueOfRejectedCaseAndWhitespaceVariants() {
        assertFalse(BooleanUtils.valueOf("FALSE"));
        assertFalse(BooleanUtils.valueOf("Off"));
        assertFalse(BooleanUtils.valueOf("NO"));
        assertFalse(BooleanUtils.valueOf(" false "));
        assertFalse(BooleanUtils.valueOf("   "));
    }

    @Test
    public void testValueOfArbitraryText() {
        assertFalse(BooleanUtils.valueOf("arbitrary"));
        assertFalse(BooleanUtils.valueOf("2"));
        assertFalse(BooleanUtils.valueOf("-1"));
        assertFalse(BooleanUtils.valueOf("truex"));
        assertFalse(BooleanUtils.valueOf("xtrue"));
        assertFalse(BooleanUtils.valueOf("yes please"));
        assertFalse(BooleanUtils.valueOf("tru e"));
        assertFalse(BooleanUtils.valueOf("11"));
    }
}
