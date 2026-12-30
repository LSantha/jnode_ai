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
 
package org.jnode.command.common;

import java.io.PrintWriter;
import org.jnode.shell.AbstractCommand;
import org.jnode.shell.CommandLine;
import org.jnode.shell.CommandShell;
import org.jnode.shell.ShellException;
import org.jnode.shell.ShellUtils;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.StringArgument;

/**
 * Measures the execution time of a simple command.
 * <p/>
 *
 * @author petriai@gmail.com
 * @author chris boertien
 */
public class TimeCommand extends AbstractCommand {

    /* for i18n */
    private static final String help_command = "command to be run";
    private static final String help_args    = "command parameters";
    private static final String help_super   = "Measures execution time of commands";
    private static final String fmt_diff     = "time: %s%n";

    private final StringArgument Command;
    private final StringArgument Args;

    public TimeCommand() {
        super(help_super);
        Command = new StringArgument("command", Argument.MANDATORY, help_command);
        Args    = new StringArgument("args", Argument.MULTIPLE, help_args);
        registerArguments(Command, Args);
    }

    public static void main(String[] args) throws Exception {
        new TimeCommand().execute(args);
    }

    public void execute() throws Exception {
        PrintWriter out = getOutput().getPrintWriter();

        CommandShell shell = null;
        int ret = 1;
        try {
            shell = (CommandShell) ShellUtils.getShellManager().getCurrentShell();
            CommandLine cmdLine = buildCommandLine(Command.getValue(), Args.getValues(), getStreams());
            long start = System.currentTimeMillis();
            ret = shell.invoke(cmdLine, null, null);
            long end = System.currentTimeMillis();
            out.format(fmt_diff, getRuntime((int) (end - start)));
        } catch (ShellException ex) {
            throw ex;
        } finally {
            exit(ret);
        }
    }

    static CommandLine buildCommandLine(String command, String[] args, CommandIO[] ios) {
        return new CommandLine(command, args, ios);
    }

    private CommandIO[] getStreams() {
        CommandIO[] ios = new CommandIO[4];
        ios[0] = getIO(0);
        ios[1] = getIO(1);
        ios[2] = getIO(2);
        try {
            ios[3] = getIO(3);
        } catch (ArrayIndexOutOfBoundsException ex) {
            ios[3] = ios[2];
        }
        return ios;
    }
    
    public String getRuntime(int time) {
        int hours = time / (60 * 60 * 1000);
        int minutes = (time / (60 * 1000)) % 60;
        int seconds = (time / 1000) % 60;
        int millis  = time % 1000;
        if (hours > 0) {
            return String.format("%2d:%2d:%2d.%3ds", hours, minutes, seconds, millis);
        }
        if (minutes > 0) {
            return String.format("%2d:%2d.%3ds", minutes, seconds, millis);
        }
        if (seconds > 0) {
            return String.format("%2d.%3ds", seconds, millis);
        }
        return String.format("%3dms", millis);
    }
}
