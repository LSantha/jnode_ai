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

import org.jnode.util.ObjectUtils;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ObjectUtilsTest {

    private static class NeverEqual {
        @Override
        public boolean equals(Object obj) {
            return false;
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    private static class Value {
        private final int value;

        Value(int value) {
            this.value = value;
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Value && ((Value) obj).value == value;
        }

        @Override
        public int hashCode() {
            return value;
        }
    }

    @Test
    public void testEqualsBothNull() {
        assertTrue(ObjectUtils.equals(null, null));
    }

    @Test
    public void testEqualsNullVsNonNull() {
        assertFalse(ObjectUtils.equals(null, "a"));
        assertFalse(ObjectUtils.equals("a", null));
        assertFalse(ObjectUtils.equals(null, new Object()));
        assertFalse(ObjectUtils.equals(new Object(), null));
    }

    @Test
    public void testEqualsSameReference() {
        final Object o = new Object();
        assertTrue(ObjectUtils.equals(o, o));
        final String s = "same";
        assertTrue(ObjectUtils.equals(s, s));
    }

    @Test
    public void testEqualsSameReferenceShortCircuitsEquals() {
        final NeverEqual o = new NeverEqual();
        assertFalse(o.equals(o));
        assertTrue(ObjectUtils.equals(o, o));
    }

    @Test
    public void testEqualsEqualObjects() {
        assertTrue(ObjectUtils.equals("a", new String("a")));
        assertTrue(ObjectUtils.equals(new String("a"), "a"));
        assertTrue(ObjectUtils.equals(Integer.valueOf(42), Integer.valueOf(42)));
        assertTrue(ObjectUtils.equals(new Value(7), new Value(7)));
    }

    @Test
    public void testEqualsUnequalObjects() {
        assertFalse(ObjectUtils.equals("a", "b"));
        assertFalse(ObjectUtils.equals(Integer.valueOf(1), Integer.valueOf(2)));
        assertFalse(ObjectUtils.equals(new Value(1), new Value(2)));
        assertFalse(ObjectUtils.equals(new Value(1), null));
    }

    @Test
    public void testEqualsDifferentTypes() {
        assertFalse(ObjectUtils.equals("1", Integer.valueOf(1)));
        assertFalse(ObjectUtils.equals(Integer.valueOf(1), "1"));
        assertFalse(ObjectUtils.equals(new Value(1), Integer.valueOf(1)));
    }
}
