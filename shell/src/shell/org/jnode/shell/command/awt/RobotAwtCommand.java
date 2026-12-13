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

package org.jnode.shell.command.awt;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.IllegalComponentStateException;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.StringArgument;

/**
 * Drives the AWT robot: one mouse or keyboard action per invocation.
 * AWT (the desktop) must already be running.
 *
 * @author JNode.org
 */
public class RobotAwtCommand extends AbstractCommand {

    private final StringArgument ARG_ACTION = new StringArgument("action",
        Argument.MANDATORY,
        "one of: move, down, up, click, drag, wheel, key, keydown, keyup, pixel, dump, help");
    private final StringArgument ARG_PARAMS = new StringArgument("params",
        Argument.OPTIONAL | Argument.MULTIPLE,
        "the parameters of the action");

    private static final Map<String, Integer> KEYS = new HashMap<String, Integer>();

    private static void key(int vk, String... names) {
        for (String name : names) {
            KEYS.put(name, Integer.valueOf(vk));
        }
    }

    static {
        for (int i = 0; i < 26; i++) {
            key(KeyEvent.VK_A + i, String.valueOf((char) ('A' + i)));
        }
        for (int i = 0; i < 10; i++) {
            key(KeyEvent.VK_0 + i, String.valueOf((char) ('0' + i)));
        }
        key(KeyEvent.VK_ENTER, "ENTER", "RETURN");
        key(KeyEvent.VK_TAB, "TAB");
        key(KeyEvent.VK_SPACE, "SPACE");
        key(KeyEvent.VK_ESCAPE, "ESC", "ESCAPE");
        key(KeyEvent.VK_BACK_SPACE, "BACKSPACE", "BACK_SPACE");
        key(KeyEvent.VK_DELETE, "DELETE", "DEL");
        key(KeyEvent.VK_INSERT, "INSERT");
        key(KeyEvent.VK_HOME, "HOME");
        key(KeyEvent.VK_END, "END");
        key(KeyEvent.VK_PAGE_UP, "PAGEUP", "PAGE_UP");
        key(KeyEvent.VK_PAGE_DOWN, "PAGEDOWN", "PAGE_DOWN");
        key(KeyEvent.VK_UP, "UP");
        key(KeyEvent.VK_DOWN, "DOWN");
        key(KeyEvent.VK_LEFT, "LEFT");
        key(KeyEvent.VK_RIGHT, "RIGHT");
        key(KeyEvent.VK_SHIFT, "SHIFT");
        key(KeyEvent.VK_CONTROL, "CTRL", "CONTROL");
        key(KeyEvent.VK_ALT, "ALT");
        key(KeyEvent.VK_META, "META");
        key(KeyEvent.VK_CAPS_LOCK, "CAPSLOCK", "CAPS_LOCK");
        key(KeyEvent.VK_NUM_LOCK, "NUMLOCK", "NUM_LOCK");
        key(KeyEvent.VK_SCROLL_LOCK, "SCROLLLOCK", "SCROLL_LOCK");
        key(KeyEvent.VK_PRINTSCREEN, "PRINTSCREEN", "PRINT_SCREEN");
        key(KeyEvent.VK_PAUSE, "PAUSE");
        key(KeyEvent.VK_MINUS, "MINUS");
        key(KeyEvent.VK_EQUALS, "EQUALS");
        key(KeyEvent.VK_COMMA, "COMMA");
        key(KeyEvent.VK_PERIOD, "PERIOD", "DOT");
        key(KeyEvent.VK_SLASH, "SLASH");
        key(KeyEvent.VK_SEMICOLON, "SEMICOLON");
        key(KeyEvent.VK_QUOTE, "QUOTE", "APOSTROPHE");
        key(KeyEvent.VK_BACK_QUOTE, "BACKQUOTE", "BACK_QUOTE");
        key(KeyEvent.VK_OPEN_BRACKET, "OPENBRACKET", "OPEN_BRACKET", "LBRACKET");
        key(KeyEvent.VK_CLOSE_BRACKET, "CLOSEBRACKET", "CLOSE_BRACKET", "RBRACKET");
        key(KeyEvent.VK_BACK_SLASH, "BACKSLASH", "BACK_SLASH");
        for (int i = 1; i <= 12; i++) {
            key(KeyEvent.VK_F1 + i - 1, "F" + i);
        }
    }

    // Static so the Robot is created once per shell process:
    // repeated construction is wasteful, and creating it while a
    // modal dialog is up can block on EDT synchronization.
    private static Robot robot;

    public RobotAwtCommand() {
        super("drive the AWT robot");
        registerArguments(ARG_ACTION, ARG_PARAMS);
    }

    public static void main(String[] args) throws Exception {
        new RobotAwtCommand().execute(args);
    }

    @Override
    public void execute() throws Exception {
        final String action = ARG_ACTION.getValue();
        final String[] params = ARG_PARAMS.isSet() ? ARG_PARAMS.getValues() : new String[0];
        try {
            if (action.equals("move")) {
                require(params, 2, "move X Y");
                robot().mouseMove(intParam(params[0]), intParam(params[1]));
            } else if (action.equals("down")) {
                require(params, 0, "down [left|middle|right]", 1);
                robot().mousePress(buttonMask(param(params, 0)));
            } else if (action.equals("up")) {
                require(params, 0, "up [left|middle|right]", 1);
                robot().mouseRelease(buttonMask(param(params, 0)));
            } else if (action.equals("click")) {
                require(params, 0, "click [left|middle|right]", 1);
                final int mask = buttonMask(param(params, 0));
                robot().mousePress(mask);
                robot().mouseRelease(mask);
            } else if (action.equals("drag")) {
                require(params, 4, "drag X1 Y1 X2 Y2");
                drag(intParam(params[0]), intParam(params[1]),
                    intParam(params[2]), intParam(params[3]));
            } else if (action.equals("wheel")) {
                require(params, 1, "wheel N");
                robot().mouseWheel(intParam(params[0]));
            } else if (action.equals("key")) {
                require(params, 1, "key COMBO (e.g. ENTER, A, CTRL+A)");
                sendKey(robot(), params[0]);
            } else if (action.equals("keydown")) {
                require(params, 1, "keydown KEY");
                robot().keyPress(resolveKey(params[0]));
            } else if (action.equals("keyup")) {
                require(params, 1, "keyup KEY");
                robot().keyRelease(resolveKey(params[0]));
            } else if (action.equals("pixel")) {
                require(params, 2, "pixel X Y");
                final Color c = robot().getPixelColor(intParam(params[0]), intParam(params[1]));
                println("#" + hex(c.getRed()) + hex(c.getGreen()) + hex(c.getBlue()));
            } else if (action.equals("dump")) {
                require(params, 0, "dump", 0);
                dumpTree();
            } else if (action.equals("help")) {
                printUsage();
            } else {
                throw new IllegalArgumentException("unknown action '" + action + "'");
            }
        } catch (IllegalArgumentException ex) {
            getError().getPrintWriter().println("robotawt: " + ex.getMessage());
            exit(1);
        } catch (Throwable ex) {
            getError().getPrintWriter().println("robotawt: " + ex);
            exit(1);
        }
    }

    private Robot robot() {
        if (robot == null) {
            try {
                robot = new Robot();
            } catch (AWTException ex) {
                throw new IllegalStateException(
                    "AWT is not running - start the desktop first (startawt): " + ex.getMessage());
            } catch (Throwable ex) {
                throw new IllegalStateException(
                    "AWT is not running - start the desktop first (startawt): " + ex);
            }
        }
        return robot;
    }

    /**
     * Drag the mouse from (x1,y1) to (x2,y2) with the left button held down.
     * The path is split into small steps so that the components under the
     * pointer see a series of drag events instead of a single jump - that is
     * what moves a window across the desktop.
     */
    private void drag(int x1, int y1, int x2, int y2) {
        final Robot robot = robot();
        robot.mouseMove(x1, y1);
        robot.mousePress(InputEvent.BUTTON1_MASK);
        final int distance = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        final int steps = Math.min(50, Math.max(1, distance / 6));
        for (int i = 1; i <= steps; i++) {
            robot.mouseMove(x1 + ((x2 - x1) * i) / steps,
                y1 + ((y2 - y1) * i) / steps);
        }
        robot.mouseMove(x2, y2);
        robot.mouseRelease(InputEvent.BUTTON1_MASK);
    }

    /**
     * Press a key combination, e.g. CTRL+SHIFT+A: modifiers are pressed in
     * order around the key and released in reverse order.
     */
    private static void sendKey(Robot robot, String combo) {
        final String[] parts = combo.toUpperCase().split("\\+");
        final int vk = resolveKey(parts[parts.length - 1]);
        final int[] modifiers = new int[parts.length - 1];
        for (int i = 0; i < modifiers.length; i++) {
            modifiers[i] = resolveKey(parts[i]);
            if (!isModifier(modifiers[i])) {
                throw new IllegalArgumentException("'" + parts[i] + "' is not a modifier key");
            }
        }
        for (int modifier : modifiers) {
            robot.keyPress(modifier);
        }
        robot.keyPress(vk);
        robot.keyRelease(vk);
        for (int i = modifiers.length - 1; i >= 0; i--) {
            robot.keyRelease(modifiers[i]);
        }
    }

    private static boolean isModifier(int vk) {
        return vk == KeyEvent.VK_SHIFT || vk == KeyEvent.VK_CONTROL ||
            vk == KeyEvent.VK_ALT || vk == KeyEvent.VK_META ||
            vk == KeyEvent.VK_ALT_GRAPH;
    }

    private static int resolveKey(String name) {
        Integer vk = KEYS.get(name.toUpperCase());
        if (vk == null) {
            throw new IllegalArgumentException("unknown key '" + name + "'");
        }
        return vk.intValue();
    }

    private static int buttonMask(String name) {
        if (name == null || name.equals("left")) {
            return InputEvent.BUTTON1_MASK;
        } else if (name.equals("middle")) {
            return InputEvent.BUTTON2_MASK;
        } else if (name.equals("right")) {
            return InputEvent.BUTTON3_MASK;
        }
        throw new IllegalArgumentException("unknown button '" + name + "' (left, middle, right)");
    }

    private static String param(String[] params, int index) {
        return params.length > index ? params[index].toLowerCase() : null;
    }

    private static int intParam(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("not a number: '" + value + "'");
        }
    }

    private static void require(String[] params, int count, String usage) {
        require(params, count, usage, count);
    }

    private static void require(String[] params, int min, String usage, int max) {
        if (params.length < min || params.length > max) {
            throw new IllegalArgumentException("usage: robotawt " + usage);
        }
    }

    private void printUsage() {
        println("usage: robotawt <action> [params]");
        println("  move X Y                move the mouse pointer");
        println("  down|up [button]        press/release a mouse button (left, middle, right)");
        println("  click [button]          press and release a mouse button");
        println("  drag X1 Y1 X2 Y2        drag the left button from (X1,Y1) to (X2,Y2)");
        println("  wheel N                 rotate the wheel (positive = toward user)");
        println("  key COMBO               press and release a key combo, e.g. ENTER, A, CTRL+A");
        println("  keydown|keyup KEY       press/release a single key and hold it");
        println("  pixel X Y               print the screen pixel as #rrggbb");
        println("  dump                    dump the AWT/Swing component tree");
    }

    private void dumpTree() {
        // Traverse on the EDT: component tree reads from the shell
        // thread raced modal pumps holding the tree lock and could
        // hang indefinitely when modal dialogs were open. The EDT
        // always reaches the traversal between modal pump cycles.
        try {
            javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
                public void run() {
                    try {
                        final Object toolkit = Toolkit.getDefaultToolkit();
                        final Class<?> toolkitType = Class.forName("org.jnode.awt.JNodeToolkit");
                        final Object ctx = toolkitType.getMethod("getAwtContext").invoke(toolkit);
                        if (ctx == null) {
                            println("AWT is not running");
                            return;
                        }
                        println("== windows ==");
                        for (Window w : Window.getWindows()) {
                            dumpComponent(w, "W", 0);
                        }
                        final Object root = Class.forName("org.jnode.awt.JNodeAwtContext")
                            .getMethod("getAwtRoot").invoke(ctx);
                        println("== awt root ==");
                        dumpComponent((Component) root, "R", 0);
                    } catch (Throwable ex) {
                        println("dump failed: " + ex);
                        ex.printStackTrace(getError().getPrintWriter());
                    }
                }
            });
        } catch (Throwable ex) {
            println("dump failed: " + ex);
        }
    }

    private void dumpComponent(Component c, String tag, int depth) {
        if (depth > 14) {
            return;
        }
        final String cls = c.getClass().getName();
        final boolean interesting = depth <= 4 ||
            cls.indexOf("Menu") >= 0 || cls.indexOf("Popup") >= 0 ||
            cls.indexOf("Window") >= 0 || cls.indexOf("Frame") >= 0 ||
            cls.indexOf("Desktop") >= 0 || cls.indexOf("TaskBar") >= 0 ||
            cls.indexOf("RootPane") >= 0 || cls.indexOf("LayeredPane") >= 0;
        if (interesting) {
            final StringBuilder b = new StringBuilder();
            for (int i = 0; i < depth; i++) {
                b.append("  ");
            }
            b.append(tag).append(' ').append(cls)
                .append(" @").append(c.getX()).append(',').append(c.getY())
                .append(' ').append(c.getWidth()).append('x').append(c.getHeight())
                .append(c.isVisible() ? " vis" : " hid");
            if (c.isShowing()) {
                b.append(" showing");
            }
            b.append(c.isLightweight() ? " light" : " heavy");
            try {
                final java.awt.Point p = c.getLocationOnScreen();
                b.append(" screen=").append(p.x).append(',').append(p.y);
            } catch (IllegalComponentStateException ex) {
                b.append(" screen=?");
            }
            if (c instanceof javax.swing.JInternalFrame) {
                final javax.swing.JInternalFrame f = (javax.swing.JInternalFrame) c;
                b.append(" title=\"").append(f.getTitle()).append('"')
                    .append(f.isSelected() ? " selected" : "");
            }
            if (c instanceof javax.swing.JPopupMenu) {
                b.append(" label=\"").append(((javax.swing.JPopupMenu) c).getLabel()).append('"');
            }
            println(b.toString());
        }
        try {
            final Method m = c.getClass().getMethod("getAWTComponent");
            m.setAccessible(true);
            final Object target = m.invoke(c);
            if (target instanceof Component && target != c) {
                dumpComponent((Component) target, "T", depth + 2);
            }
        } catch (NoSuchMethodException ok) {
            // not a peer
        } catch (Throwable ex) {
            println("target dump failed for " + cls + ": " + ex);
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                dumpComponent(child, tag, depth + 1);
            }
        }
    }

    private void println(String text) {
        getOutput().getPrintWriter().println(text);
    }

    private static String hex(int value) {
        final String s = Integer.toHexString(value);
        return s.length() < 2 ? "0" + s : s;
    }
}
