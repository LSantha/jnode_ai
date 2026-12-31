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

package org.jnode.shell;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;

import org.jnode.shell.io.CommandIO;

final class DefaultShellBuiltins {

    private DefaultShellBuiltins() {
    }

    static boolean isBuiltin(String name) {
        return "export".equals(name)
                || "unset".equals(name)
                || "set".equals(name)
                || "shift".equals(name)
                || "source".equals(name)
                || ".".equals(name);
    }

    static int execute(CommandShell shell, CommandInterpreter interpreter,
            CommandLine cmdLine) throws ShellException {
        String name = cmdLine.getCommandName();
        String[] args = cmdLine.getArguments();
        ShellState state = shell.getShellState();
        CommandIO[] streams = cmdLine.getStreams();
        PrintWriter err = shell.resolveStream(streams[Command.STD_ERR]).getPrintWriter();
        int rc;
        if ("export".equals(name)) {
            rc = export(state, args, err);
        } else if ("unset".equals(name)) {
            rc = unset(state, args, err);
        } else if ("set".equals(name)) {
            rc = set(state, args, err);
        } else if ("shift".equals(name)) {
            rc = shift(state, args, err);
        } else {
            rc = source(shell, interpreter, args, err);
        }
        err.flush();
        return rc;
    }

    private static int export(ShellState state, String[] args, PrintWriter err) {
        int rc = 0;
        for (String arg : args) {
            int pos = arg.indexOf('=');
            String name;
            String value = null;
            if (pos < 0) {
                name = arg;
            } else {
                name = arg.substring(0, pos);
                value = arg.substring(pos + 1);
            }
            if (!isValidName(name)) {
                err.println("export: " + arg + ": not a valid identifier");
                rc = 1;
            } else if (value == null) {
                state.markExported(name);
            } else {
                state.setExported(name, value);
            }
        }
        return rc;
    }

    private static int unset(ShellState state, String[] args, PrintWriter err) {
        int rc = 0;
        for (String arg : args) {
            if (!isValidName(arg)) {
                err.println("unset: " + arg + ": not a valid identifier");
                rc = 1;
            } else {
                state.unset(arg);
            }
        }
        return rc;
    }

    private static int set(ShellState state, String[] args, PrintWriter err) {
        int pos = 0;
        boolean explicit = false;
        while (pos < args.length) {
            String arg = args[pos];
            if ("--".equals(arg)) {
                pos++;
                explicit = true;
                break;
            }
            if (arg.length() > 1 && (arg.charAt(0) == '-' || arg.charAt(0) == '+')) {
                for (int i = 1; i < arg.length(); i++) {
                    char ch = arg.charAt(i);
                    if (ch != 'x' && ch != 'f') {
                        err.println("set: " + arg + ": invalid option");
                        return 1;
                    }
                }
                pos++;
            } else {
                break;
            }
        }
        if (explicit || pos < args.length) {
            String[] newArgs = new String[args.length - pos];
            System.arraycopy(args, pos, newArgs, 0, newArgs.length);
            state.setArgs(newArgs);
        }
        return 0;
    }

    private static int shift(ShellState state, String[] args, PrintWriter err) {
        if (args.length > 1) {
            err.println("shift: too many arguments");
            return 1;
        }
        int count = 1;
        if (args.length == 1) {
            try {
                count = Integer.parseInt(args[0]);
            } catch (NumberFormatException ex) {
                err.println("shift: " + args[0] + ": numeric argument required");
                return 1;
            }
            if (count < 0) {
                err.println("shift: " + args[0] + ": numeric argument required");
                return 1;
            }
        }
        if (!state.shift(count)) {
            err.println("shift: can't shift that many");
            return 1;
        }
        return 0;
    }

    private static int source(CommandShell shell, CommandInterpreter interpreter,
            String[] args, PrintWriter err) throws ShellException {
        if (args.length == 0) {
            err.println("source: filename argument required");
            return 1;
        }
        try (Reader reader = new FileReader(new File(args[0]))) {
            return interpreter.interpret(shell, reader, true, args[0], null);
        } catch (IOException ex) {
            err.println("source: " + args[0] + ": " + ex.getMessage());
            return 1;
        }
    }

    private static boolean isValidName(String name) {
        if (name == null || name.length() == 0) {
            return false;
        }
        char ch = name.charAt(0);
        if (!isLetter(ch) && ch != '_') {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            ch = name.charAt(i);
            if (!isLetter(ch) && !isDigit(ch) && ch != '_') {
                return false;
            }
        }
        return true;
    }

    private static boolean isLetter(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }
}
