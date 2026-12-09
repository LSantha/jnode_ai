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
 
package org.jnode.awt;

import java.awt.GraphicsDevice;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.peer.RobotPeer;
import org.jnode.driver.input.KeyboardAPI;
import org.jnode.driver.input.KeyboardEvent;
import org.jnode.driver.input.KeyboardInterpreter;
import org.jnode.driver.input.PointerEvent;

/**
 * @author Levente S\u00e1ntha
 */
public class JNodeRobotPeer<toolkitT extends JNodeToolkit> extends
    JNodeGenericPeer<toolkitT, GraphicsDevice> implements RobotPeer {

    /**
     * The modifiers currently held down by robot-generated key events.
     * The real keyboard has its own state in {@link KeyboardHandler}; robot
     * events are synthesized and need their own bookkeeping so that a key
     * pressed while SHIFT/CTRL/ALT is held carries the right modifiers.
     */
    private int modifiers;

    /**
     * @param toolkit
     * @param target
     */
    public JNodeRobotPeer(toolkitT toolkit, GraphicsDevice target) {
        super(toolkit, target);
    }

    /**
     * Return the color of the pixel at the given screen coordinates.
     *
     * @param x the x coordinate of the pixel
     * @param y the y coordinate of the pixel
     * @return the RGB color of the pixel at screen coodinates <code>(x, y)</code>
     * @see java.awt.peer.RobotPeer#getRGBPixel(int, int)
     */
    public int getRGBPixel(int x, int y) {
        return toolkit.getGraphics().getRGBPixel(x, y);
        /*
        //JNodeToolkit.createImage -> JNodeImage.getPixelColor
        //getToolkitImpl().getAwtContext().
        getAwtRoot().getGraphics().copyArea(x, y, width, height, dx, dy) setColor(null);
        final JNodeImage screen = null; //TODO get screen image
        final int[] pixel = new int[1];
        final PixelGrabber pg = new PixelGrabber(screen, x, y, 1, 1, pixel, 0, 1);
        try 
        { 
          pg.grabPixels(); 
        }
        catch (InterruptedException e)  { }
        
        return pixel[0];
        */
    }

    /**
     * Create an array of RGB colors containing pixels read from the screen.  The
     * image does not include the mouse pointer.
     *
     * @param screenRect the rectangle of pixels to capture, in screen
     *                   coordinates
     * @return an array of RGB colors containing the requested pixels
     * @see java.awt.peer.RobotPeer#getRGBPixels(java.awt.Rectangle)
     */
    public int[] getRGBPixels(Rectangle screenRect) {
        return toolkit.getGraphics().getRGBPixels(screenRect);
        /*
        final int w = (int)screen.getWidth();
        final int h = (int)screen.getHeight();
        final int[] pixels = new int[w * h];
        // TODO fill the array
        return pixels;
        */
    }

    /**
     * Press a key.
     *
     * @param keycode key to press, a {@link java.awt.event.KeyEvent} VK_ constant
     * @throws IllegalArgumentException if keycode is not a valid key
     * @see java.awt.peer.RobotPeer#keyPress(int)
     */
    public void keyPress(int keycode) {
        sendKeyboardEvent(keycode, true);
    }

    /**
     * Release a key.
     *
     * @param keycode key to release, a {@link java.awt.event.KeyEvent} VK_
     *                constant
     * @throws IllegalArgumentException if keycode is not a valid key
     * @see java.awt.peer.RobotPeer#keyRelease(int)
     */
    public void keyRelease(int keycode) {
        sendKeyboardEvent(keycode, false);
    }

    /**
     * Move the mouse pointer to absolute coordinates (x, y).
     *
     * @param x the destination x coordinate
     * @param y the destination y coordinate
     * @see java.awt.peer.RobotPeer#mouseMove(int, int)
     */
    public void mouseMove(int x, int y) {
        getToolkitImpl().getMouseHandler().mouseMove(x, y);
    }

    /**
     * Press one or more mouse buttons.
     *
     * @param buttons the buttons to press; a bitmask of one or more of
     *                these {@link java.awt.event.InputEvent} fields:
     *                <p/>
     *                <ul>
     *                <li>BUTTON1_MASK</li>
     *                <li>BUTTON2_MASK</li>
     *                <li>BUTTON3_MASK</li>
     *                </ul>
     * @see java.awt.peer.RobotPeer#mousePress(int)
     */
    public void mousePress(int buttons) {
        getToolkitImpl().getMouseHandler().mousePress(toPointerButtons(buttons));
    }

    /**
     * Release one or more mouse buttons.
     *
     * @param buttons the buttons to release; a bitmask of one or more
     *                of these {@link java.awt.event.InputEvent} fields:
     *                <p/>
     *                <ul>
     *                <li>BUTTON1_MASK</li>
     *                <li>BUTTON2_MASK</li>
     *                <li>BUTTON3_MASK</li>
     *                </ul>
     * @see java.awt.peer.RobotPeer#mouseRelease(int)
     */
    public void mouseRelease(int buttons) {
        getToolkitImpl().getMouseHandler().mouseRelease(toPointerButtons(buttons));
    }

    /**
     * Rotate the mouse scroll wheel.
     *
     * @param wheelAmt number of steps to rotate mouse wheel.  negative
     *                 to rotate wheel up (away from the user), positive to rotate wheel
     *                 down (toward the user).
     * @see java.awt.peer.RobotPeer#mouseWheel(int)
     * @since 1.4
     */
    public void mouseWheel(int wheelAmt) {
        getToolkitImpl().getMouseHandler().mouseWheel(wheelAmt);
    }

    /**
     * Synthesize a keyboard event for a {@link KeyEvent} VK code.
     * <p>
     * The robot works in VK codes, while
     * {@link org.jnode.driver.input.KeyboardInterpreter} interprets hardware
     * scancodes - feeding VK codes through the scancode path therefore used
     * the real keyboard's modifier state. The event is built from the layout
     * tables instead, so that a robot keypress produces exactly what a real
     * keypress of that key with those modifiers produces.
     *
     * @param keycode a {@link KeyEvent} VK_ constant
     * @param pressed true=key pressed, false=key released
     */
    private void sendKeyboardEvent(int keycode, boolean pressed) {
        final int mask = modifierMask(keycode);
        final int eventModifiers = pressed ? (modifiers | mask) : (modifiers & ~mask);
        modifiers = eventModifiers;
        final char keyChar = pressed ? charForKey(keycode, eventModifiers)
            : KeyEvent.CHAR_UNDEFINED;
        int eventKeyCode = keycode;
        final KeyboardEvent layoutEvent = interpretLayout(keycode, eventModifiers);
        if (layoutEvent != null) {
            // The layout decides which virtual keycode the modifier state
            // belongs to (Shift+1 is the exclamation mark key),
            // exactly like the real keyboard path does.
            eventKeyCode = layoutEvent.getKeyCode();
        }
        final KeyboardEvent event = new KeyboardEvent(
            pressed ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED,
            System.currentTimeMillis(), eventModifiers, eventKeyCode, keyChar);
        final KeyboardHandler kbHandler = getToolkitImpl().getKeyboardHandler();
        if (pressed) {
            kbHandler.keyPressed(event);
        } else {
            kbHandler.keyReleased(event);
        }
    }

    /**
     * Ask the layout tables which character and virtual keycode the given key
     * produces with the given modifier state.
     * <p/>
     * jnode: the layout is asked from the keyboard device, not from the
     * keyboard handler's own API: the handler's shim never carries a layout
     * interpreter (only the keyboard driver sets one), so asking it returned
     * null and every printable key was delivered without a character - which
     * is why the shell echoed keys bound by virtual keycode (TAB is bound to
     * completion) but dropped everything else.
     *
     * @param keycode   a {@link KeyEvent} VK_ constant
     * @param modifiers the modifier state to interpret the key with
     * @return the layout's event, or {@code null} when no layout is
     *         installed or the key has no layout entry
     */
    private KeyboardEvent interpretLayout(int keycode, int modifiers) {
        final KeyboardHandler kbHandler = getToolkitImpl().getKeyboardHandler();
        if (kbHandler == null) {
            return null;
        }
        final KeyboardInterpreter interpreter = kbHandler.getKbInterpreter();
        if (interpreter == null) {
            return null;
        }
        return interpreter.interpretKeycode(keycode, modifiers);
    }

    /**
     * @return the character that a key press would produce, or
     *         {@link KeyEvent#CHAR_UNDEFINED} when the layout has none
     */
    private char charForKey(int keycode, int modifiers) {
        final KeyboardEvent layoutEvent = interpretLayout(keycode, modifiers);
        return (layoutEvent == null) ? KeyEvent.CHAR_UNDEFINED : layoutEvent.getKeyChar();
    }

    /**
     * Translate the button mask given to {@link RobotPeer#mousePress(int)}
     * into the {@link PointerEvent} button bits that {@link MouseHandler}
     * expects. The AWT masks (both the legacy {@code BUTTONn_MASK} and the
     * {@code BUTTONn_DOWN_MASK} variants) do not overlap the pointer bits,
     * so passing them through unchanged made robot clicks invisible.
     * <p/>
     * NOTE: this relies on the JDK 6 values of these constants, in which
     * {@code BUTTON1_MASK} (16), {@code BUTTON2_MASK} (8) and
     * {@code BUTTON3_MASK} (4) are distinct single bits, and so are the
     * {@code BUTTONn_DOWN_MASK} variants (1024, 2048, 4096).  From JDK 8 on
     * {@code BUTTON2_MASK} and {@code BUTTON3_MASK} are multi-bit composites
     * ({@code 2<<15} and {@code 3<<15}), so an input mask would
     * match several buttons at once and this translation silently breaks -
     * rewrite it when the classlib is ever upgraded past JDK 6.
     */
    private static int toPointerButtons(int robotButtons) {
        int buttons = 0;
        if ((robotButtons & (InputEvent.BUTTON1_MASK | InputEvent.BUTTON1_DOWN_MASK)) != 0) {
            buttons |= PointerEvent.BUTTON_LEFT;
        }
        if ((robotButtons & (InputEvent.BUTTON2_MASK | InputEvent.BUTTON2_DOWN_MASK)) != 0) {
            buttons |= PointerEvent.BUTTON_MIDDLE;
        }
        if ((robotButtons & (InputEvent.BUTTON3_MASK | InputEvent.BUTTON3_DOWN_MASK)) != 0) {
            buttons |= PointerEvent.BUTTON_RIGHT;
        }
        return buttons;
    }

    /**
     * @return the modifier mask contributed by a modifier key VK code, or 0
     */
    private static int modifierMask(int keycode) {
        switch (keycode) {
            case KeyEvent.VK_SHIFT:
                return InputEvent.SHIFT_DOWN_MASK;
            case KeyEvent.VK_CONTROL:
                return InputEvent.CTRL_DOWN_MASK;
            case KeyEvent.VK_ALT:
                return InputEvent.ALT_DOWN_MASK;
            case KeyEvent.VK_META:
                return InputEvent.META_DOWN_MASK;
            case KeyEvent.VK_ALT_GRAPH:
                return InputEvent.ALT_GRAPH_DOWN_MASK;
            default:
                return 0;
        }
    }


}
