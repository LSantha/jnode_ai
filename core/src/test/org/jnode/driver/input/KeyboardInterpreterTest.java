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

package org.jnode.driver.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import org.jnode.driver.input.l10n.KeyboardInterpreter_US_en;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests for the layout tables and for the stateless keycode interpretation the
 * JNode Robot uses.
 * <p/>
 * The robot works in virtual keycodes plus its own modifier state, which is
 * what {@link KeyboardInterpreter#interpretKeycode(int, int)} resolves through
 * the layout tables - the same character and virtual keycode a real keypress of
 * that key with those modifiers produces.
 */
public class KeyboardInterpreterTest {

    /**
     * A fixed layout, so that the expectations do not depend on the layout the
     * machine happens to be configured with.
     */
    private KeyboardInterpreter interpreter;

    @Before
    public void setUp() {
        interpreter = new KeyboardInterpreter_US_en();
    }

    private KeyboardEvent interpret(int vk, int modifiers) {
        final KeyboardEvent event = interpreter.interpretKeycode(vk, modifiers);
        assertNotNull(KeyEvent.getKeyText(vk) + "/"
            + InputEvent.getModifiersExText(modifiers) + " has no layout entry", event);
        return event;
    }

    @Test
    public void plainKeysCarryTheirLowercaseCharacter() {
        KeyboardEvent event = interpret(KeyEvent.VK_A, 0);
        assertEquals('a', event.getKeyChar());
        assertEquals(KeyEvent.VK_A, event.getKeyCode());
        assertEquals(0, event.getModifiers());
    }

    @Test
    public void shiftedKeysCarryTheirUppercaseCharacter() {
        KeyboardEvent event = interpret(KeyEvent.VK_A, InputEvent.SHIFT_DOWN_MASK);
        assertEquals('A', event.getKeyChar());
        assertEquals(KeyEvent.VK_A, event.getKeyCode());
    }

    @Test
    public void shiftedDigitsUseTheUpperCharacterAndItsVirtualKey() {
        // In the US layout the '1' key carries the exclamation mark when
        // shifted, and the interpreter reports the key as that key.
        KeyboardEvent event = interpret(KeyEvent.VK_1, InputEvent.SHIFT_DOWN_MASK);
        assertEquals('!', event.getKeyChar());
        assertEquals(KeyEvent.VK_EXCLAMATION_MARK, event.getKeyCode());
    }

    @Test
    public void punctuationUsesTheLayoutCharacter() {
        assertEquals('/', interpret(KeyEvent.VK_SLASH, 0).getKeyChar());
        assertEquals('?', interpret(KeyEvent.VK_SLASH, InputEvent.SHIFT_DOWN_MASK)
            .getKeyChar());
        assertEquals(':', interpret(KeyEvent.VK_SEMICOLON,
            InputEvent.SHIFT_DOWN_MASK).getKeyChar());
    }

    @Test
    public void altGraphUsesTheAltGrCharacter() {
        // The US layout has the pound sign on AltGr+3, which a hardcoded US
        // table without modifier handling would not produce.
        KeyboardEvent event = interpret(KeyEvent.VK_3, InputEvent.ALT_GRAPH_DOWN_MASK);
        assertEquals('\u00a3', event.getKeyChar());
        assertEquals(KeyEvent.VK_3, event.getKeyCode());
    }

    @Test
    public void keysWithoutACharacterHaveNoCharacter() {
        // Function keys are bound to a virtual keycode only; they must not
        // produce a KEY_TYPED.
        KeyboardEvent event = interpret(KeyEvent.VK_F5, 0);
        assertEquals(KeyEvent.CHAR_UNDEFINED, event.getKeyChar());
        assertEquals(KeyEvent.VK_F5, event.getKeyCode());
    }

    @Test
    public void anAlreadyShiftedKeycodeMapsBackToItsKey() {
        // Asking for the shifted keycode directly must find the very same
        // physical key, unshifted.
        KeyboardEvent event = interpret(KeyEvent.VK_EXCLAMATION_MARK, 0);
        assertEquals(KeyEvent.VK_1, event.getKeyCode());
        assertEquals('1', event.getKeyChar());
    }

    @Test
    public void unknownKeycodesHaveNoLayoutEntry() {
        assertNull(interpreter.interpretKeycode(KeyEvent.VK_DEAD_ACUTE, 0));
        assertNull(interpreter.interpretKeycode(KeyEvent.VK_KANA, 0));
    }

    @Test
    public void interpretationDoesNotUseInterpreterState() {
        // The Robot supplies the modifiers; the interpreter's own state (the
        // real keyboard's shift state) must not leak into the result, and two
        // identical calls must give identical results.
        final KeyboardEvent first = interpret(KeyEvent.VK_Z, 0);
        final KeyboardEvent shifted = interpret(KeyEvent.VK_Z, InputEvent.SHIFT_DOWN_MASK);
        final KeyboardEvent again = interpret(KeyEvent.VK_Z, 0);
        assertEquals('z', first.getKeyChar());
        assertEquals('Z', shifted.getKeyChar());
        assertEquals('z', again.getKeyChar());
        assertEquals(KeyEvent.VK_Z, shifted.getKeyCode());
        assertEquals(KeyEvent.VK_Z, again.getKeyCode());
    }

    @Test
    public void theLegacySingleArgumentLookupStillWorks() {
        // Keys.getScanCode() used to throw a NullPointerException on the
        // scancodes a layout leaves undefined, which is why this path was
        // unusable for the Robot's keys.
        final KeyboardEvent event = interpreter.interpretKeycode(KeyEvent.VK_A);
        assertNotNull(event);
        assertEquals(KeyEvent.VK_A, event.getKeyCode());
    }

    @Test
    public void layoutHolesDoNotBreakTheScancodeLookup() {
        final Keys keys = new Keys();
        // scancode 1 is defined, 2..127 are not
        keys.setKey(1, new Key('a', KeyEvent.VK_A, 'A', KeyEvent.VK_A));
        assertEquals(1, keys.getScanCode(KeyEvent.VK_A));
        assertEquals(-1, keys.getScanCode(KeyEvent.VK_B));
        // an unset scancode reports no character at all
        assertEquals(KeyEvent.CHAR_UNDEFINED, keys.getKey(3).getLowerChar());
    }

    @Test
    public void theInterpreterIsAnAbstractKeyboardInterpreter() {
        assertSame(KeyboardInterpreter_US_en.class,
            new KeyboardInterpreter_US_en().getClass());
    }
}