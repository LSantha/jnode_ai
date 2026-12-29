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

import java.util.NoSuchElementException;

import org.jnode.util.ObjectArrayIterator;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ObjectArrayIteratorTest {

    @Test
    public void testWalkInOrder() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"a", "b", "c"});
        assertTrue(it.hasNext());
        assertEquals("a", it.next());
        assertTrue(it.hasNext());
        assertEquals("b", it.next());
        assertTrue(it.hasNext());
        assertEquals("c", it.next());
        assertFalse(it.hasNext());
    }

    @Test
    public void testNextWithoutHasNext() {
        final ObjectArrayIterator<Integer> it =
            new ObjectArrayIterator<Integer>(new Integer[] {Integer.valueOf(1), Integer.valueOf(2)});
        assertEquals(Integer.valueOf(1), it.next());
        assertEquals(Integer.valueOf(2), it.next());
        assertFalse(it.hasNext());
    }

    @Test
    public void testHasNextDoesNotAdvance() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"a", "b"});
        assertTrue(it.hasNext());
        assertTrue(it.hasNext());
        assertTrue(it.hasNext());
        assertEquals("a", it.next());
        assertTrue(it.hasNext());
        assertTrue(it.hasNext());
        assertEquals("b", it.next());
        assertFalse(it.hasNext());
        assertFalse(it.hasNext());
    }

    @Test
    public void testExhaustionThrows() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"only"});
        assertEquals("only", it.next());
        assertFalse(it.hasNext());
        try {
            it.next();
            fail("expected NoSuchElementException");
        } catch (NoSuchElementException expected) {
        }
        assertFalse(it.hasNext());
        try {
            it.next();
            fail("expected NoSuchElementException on repeated next");
        } catch (NoSuchElementException expected) {
        }
    }

    @Test
    public void testEmptyArray() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[0]);
        assertFalse(it.hasNext());
        try {
            it.next();
            fail("expected NoSuchElementException");
        } catch (NoSuchElementException expected) {
        }
    }

    @Test
    public void testNullArrayTreatedAsEmpty() {
        final ObjectArrayIterator<String> it = new ObjectArrayIterator<String>(null);
        assertFalse(it.hasNext());
        try {
            it.next();
            fail("expected NoSuchElementException");
        } catch (NoSuchElementException expected) {
        }
    }

    @Test
    public void testNullElements() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"a", null, "c", null});
        assertTrue(it.hasNext());
        assertEquals("a", it.next());
        assertTrue(it.hasNext());
        assertNull(it.next());
        assertTrue(it.hasNext());
        assertEquals("c", it.next());
        assertTrue(it.hasNext());
        assertNull(it.next());
        assertFalse(it.hasNext());
    }

    @Test
    public void testSingleElement() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"x"});
        assertTrue(it.hasNext());
        assertEquals("x", it.next());
        assertFalse(it.hasNext());
    }

    @Test
    public void testIndependentIterators() {
        final String[] array = new String[] {"a", "b"};
        final ObjectArrayIterator<String> first = new ObjectArrayIterator<String>(array);
        final ObjectArrayIterator<String> second = new ObjectArrayIterator<String>(array);
        assertEquals("a", first.next());
        assertEquals("a", second.next());
        assertEquals("b", second.next());
        assertFalse(second.hasNext());
        assertTrue(first.hasNext());
        assertEquals("b", first.next());
        assertFalse(first.hasNext());
    }

    @Test
    public void testRemoveThrows() {
        final ObjectArrayIterator<String> it =
            new ObjectArrayIterator<String>(new String[] {"a", "b"});
        try {
            it.remove();
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
        }
        assertEquals("a", it.next());
        try {
            it.remove();
            fail("expected UnsupportedOperationException after next");
        } catch (UnsupportedOperationException expected) {
        }
    }

    @Test(expected = UnsupportedOperationException.class)
    public void testRemoveThrowsOnEmptyIterator() {
        new ObjectArrayIterator<String>(new String[0]).remove();
    }
}
