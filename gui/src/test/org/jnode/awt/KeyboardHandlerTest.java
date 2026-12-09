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
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.awt;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;

import org.jnode.driver.input.KeyboardAPI;
import org.jnode.driver.input.KeyboardEvent;
import org.jnode.driver.input.KeyboardInterpreter;
import org.jnode.driver.input.KeyboardListener;
import org.junit.Test;

/**
 * Tests for the lookup of the keyboard layout interpreter.
 * <p/>
 * The layout does not live in the AWT keyboard handler's own API (that shim
 * only registers listeners), it lives in the keyboard devices.  Selecting the
 * wrong one is why the Robot once delivered keys bound by virtual keycode (TAB)
 * but no character at all.
 */
public class KeyboardHandlerTest {

    private KeyboardAPI apiWith(final KeyboardInterpreter interpreter) {
        return new KeyboardAPI() {
            public void addKeyboardListener(KeyboardListener l) {
            }

            public void removeKeyboardListener(KeyboardListener l) {
            }

            public void setPreferredListener(KeyboardListener l) {
            }

            public KeyboardInterpreter getKbInterpreter() {
                return interpreter;
            }

            public void setKbInterpreter(KeyboardInterpreter kbInterpreter) {
            }
        };
    }

    @Test
    public void theInterpreterComesFromAKeyboardDevice() {
        final KeyboardInterpreter interpreter = new StubInterpreter();
        assertSame(interpreter, KeyboardHandler.findInterpreter(
            Arrays.asList(apiWith(interpreter))));
    }

    @Test
    public void devicesWithoutALayoutAreSkipped() {
        // A keyboard API that was never configured with a layout - the Swing
        // console's own keyboard device is one of those - must not hide the
        // layout of the real keyboard.
        final KeyboardInterpreter interpreter = new StubInterpreter();
        final List<KeyboardAPI> apis = Arrays.asList(apiWith(null), apiWith(null),
            apiWith(interpreter));
        assertSame(interpreter, KeyboardHandler.findInterpreter(apis));
    }

    @Test
    public void theFirstApiWithALayoutWins() {
        final KeyboardInterpreter first = new StubInterpreter();
        final KeyboardInterpreter other = new StubInterpreter();
        assertSame(first, KeyboardHandler.findInterpreter(
            Arrays.asList(apiWith(first), apiWith(other), apiWith(other))));
    }

    @Test
    public void noKeyboardDeviceMeansNoLayout() {
        assertNull(KeyboardHandler.findInterpreter(Arrays
            .asList(new KeyboardAPI[0])));
        assertNull(KeyboardHandler.findInterpreter(Arrays.asList(apiWith(null))));
    }

    private static class StubInterpreter implements KeyboardInterpreter {
        public KeyboardEvent interpretScancode(int scancode) {
            return null;
        }

        public KeyboardEvent interpretKeycode(int keycode) {
            return null;
        }

        public KeyboardEvent interpretKeycode(int keycode, int modifiers) {
            return null;
        }
    }

    @Test
    public void nullEntriesAreIgnored() {
        final KeyboardInterpreter interpreter = new StubInterpreter();
        assertSame(interpreter, KeyboardHandler.findInterpreter(Arrays.asList(
            (KeyboardAPI) null, apiWith(interpreter))));
    }
}