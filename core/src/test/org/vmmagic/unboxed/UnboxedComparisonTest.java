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

package org.vmmagic.unboxed;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UnboxedComparisonTest {

    private static final int BELOW_SIGN_BIT = 0x7fffffff;
    private static final int AT_SIGN_BIT = 0x80000000;
    private static final int AVAILABLE_END = 0xbfc00000;
    private static final int ALL_BITS_SET = 0xffffffff;

    private static void assertLessThan(Address lower, Address higher) {
        assertTrue("lower LT higher", lower.LT(higher));
        assertTrue("lower LE higher", lower.LE(higher));
        assertFalse("higher LT lower", higher.LT(lower));
        assertFalse("higher LE lower", higher.LE(lower));
        assertFalse("lower GT higher", lower.GT(higher));
        assertFalse("lower GE higher", lower.GE(higher));
        assertTrue("higher GT lower", higher.GT(lower));
        assertTrue("higher GE lower", higher.GE(lower));
    }

    private static void assertLessThan(Word lower, Word higher) {
        assertTrue("lower LT higher", lower.LT(higher));
        assertTrue("lower LE higher", lower.LE(higher));
        assertFalse("higher LT lower", higher.LT(lower));
        assertFalse("higher LE lower", higher.LE(lower));
        assertFalse("lower GT higher", lower.GT(higher));
        assertFalse("lower GE higher", lower.GE(higher));
        assertTrue("higher GT lower", higher.GT(lower));
        assertTrue("higher GE lower", higher.GE(lower));
    }

    private static void assertLessThan(Extent lower, Extent higher) {
        assertTrue("lower LT higher", lower.LT(higher));
        assertTrue("lower LE higher", lower.LE(higher));
        assertFalse("higher LT lower", higher.LT(lower));
        assertFalse("higher LE lower", higher.LE(lower));
        assertFalse("lower GT higher", lower.GT(higher));
        assertFalse("lower GE higher", lower.GE(higher));
        assertTrue("higher GT lower", higher.GT(lower));
        assertTrue("higher GE lower", higher.GE(lower));
    }

    private static void assertEqualToItself(Address value) {
        assertFalse("value LT itself", value.LT(value));
        assertTrue("value LE itself", value.LE(value));
        assertFalse("value GT itself", value.GT(value));
        assertTrue("value GE itself", value.GE(value));
        assertTrue("value EQ itself", value.EQ(value));
    }

    private static void assertEqualToItself(Word value) {
        assertFalse("value LT itself", value.LT(value));
        assertTrue("value LE itself", value.LE(value));
        assertFalse("value GT itself", value.GT(value));
        assertTrue("value GE itself", value.GE(value));
        assertTrue("value EQ itself", value.EQ(value));
    }

    private static void assertEqualToItself(Extent value) {
        assertFalse("value LT itself", value.LT(value));
        assertTrue("value LE itself", value.LE(value));
        assertFalse("value GT itself", value.GT(value));
        assertTrue("value GE itself", value.GE(value));
        assertTrue("value EQ itself", value.EQ(value));
    }

    @Test
    public void testAddressSignExtendedAcrossSignBit() {
        final Address below = Address.fromIntSignExtend(BELOW_SIGN_BIT);
        final Address at = Address.fromIntSignExtend(AT_SIGN_BIT);
        final Address end = Address.fromIntSignExtend(AVAILABLE_END);
        final Address all = Address.fromIntSignExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }

    @Test
    public void testAddressZeroExtendedAcrossSignBit() {
        final Address below = Address.fromIntZeroExtend(BELOW_SIGN_BIT);
        final Address at = Address.fromIntZeroExtend(AT_SIGN_BIT);
        final Address end = Address.fromIntZeroExtend(AVAILABLE_END);
        final Address all = Address.fromIntZeroExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }

    @Test
    public void testWordSignExtendedAcrossSignBit() {
        final Word below = Word.fromIntSignExtend(BELOW_SIGN_BIT);
        final Word at = Word.fromIntSignExtend(AT_SIGN_BIT);
        final Word end = Word.fromIntSignExtend(AVAILABLE_END);
        final Word all = Word.fromIntSignExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }

    @Test
    public void testWordZeroExtendedAcrossSignBit() {
        final Word below = Word.fromIntZeroExtend(BELOW_SIGN_BIT);
        final Word at = Word.fromIntZeroExtend(AT_SIGN_BIT);
        final Word end = Word.fromIntZeroExtend(AVAILABLE_END);
        final Word all = Word.fromIntZeroExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }

    @Test
    public void testExtentSignExtendedAcrossSignBit() {
        final Extent below = Extent.fromIntSignExtend(BELOW_SIGN_BIT);
        final Extent at = Extent.fromIntSignExtend(AT_SIGN_BIT);
        final Extent end = Extent.fromIntSignExtend(AVAILABLE_END);
        final Extent all = Extent.fromIntSignExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }

    @Test
    public void testExtentZeroExtendedAcrossSignBit() {
        final Extent below = Extent.fromIntZeroExtend(BELOW_SIGN_BIT);
        final Extent at = Extent.fromIntZeroExtend(AT_SIGN_BIT);
        final Extent end = Extent.fromIntZeroExtend(AVAILABLE_END);
        final Extent all = Extent.fromIntZeroExtend(ALL_BITS_SET);

        assertLessThan(below, at);
        assertLessThan(at, end);
        assertLessThan(end, all);
        assertLessThan(below, all);
        assertEqualToItself(at);
        assertEqualToItself(all);
    }
}
