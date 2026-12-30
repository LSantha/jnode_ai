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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;

import org.jnode.driver.console.TextConsole;
import org.jnode.driver.input.KeyboardEvent;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.ArgumentSyntax;
import org.jnode.shell.syntax.RepeatSyntax;
import org.jnode.shell.syntax.StringArgument;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.test.shell.syntax.TestAliasManager;
import org.jnode.test.shell.syntax.TestSyntaxManager;
import org.junit.Test;

public class AsyncCommandInvokerTest {

    private static class TestInvoker extends AsyncCommandInvoker {
        TestInvoker(CommandShell shell) {
            super(shell);
        }

        protected CommandThread createThread(CommandRunner cr) {
            throw new UnsupportedOperationException();
        }

        public String getName() {
            return "test";
        }
    }

    private static class TestShell extends CommandShell {
        TestShell(TestAliasManager aliasManager) {
            super(aliasManager, new TestSyntaxManager());
        }

        TestShell(TestAliasManager aliasManager, TestSyntaxManager syntaxManager) {
            super(aliasManager, syntaxManager);
        }
    }

    public static class ProbeMain {
        static String[] receivedArgs;

        public ProbeMain() {
        }

        public static void main(String[] args) {
            receivedArgs = args;
        }
    }

    public static class ProbeCommand extends AbstractCommand {
        static String[] receivedArgs;

        public ProbeCommand() {
            super("probe command");
            registerArguments(new StringArgument("args", Argument.MULTIPLE));
        }

        @Override
        public void execute() {
            receivedArgs = getCommandLine().getArguments();
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testCtrlCReportsStopRequested() {
        CommandThread command = mock(CommandThread.class);
        when(command.isAlive()).thenReturn(true);

        String message = pressCtrlC(command);

        verify(command).stop(any(ThreadDeath.class));
        assertTrue(message.contains("stop requested"));
        assertFalse(message.contains("has been killed"));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testCtrlCReportsFailedStop() {
        CommandThread command = mock(CommandThread.class);
        when(command.isAlive()).thenReturn(true);
        doThrow(new RuntimeException("cannot stop")).when(command).stop(any(ThreadDeath.class));

        String message = pressCtrlC(command);

        assertTrue(message.contains("could not be stopped"));
        assertFalse(message.contains("has been killed"));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testCtrlCMessageWrittenOnceWhenConsoleSharesSystemErr() {
        CommandThread command = mock(CommandThread.class);
        when(command.isAlive()).thenReturn(true);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        TextConsole console = mock(TextConsole.class);
        CommandShell shell = mock(CommandShell.class);
        when(shell.getConsole()).thenReturn(console);
        when(console.getErr()).thenReturn(new OutputStreamWriter(buffer));

        TestInvoker invoker = new TestInvoker(shell);
        invoker.threadProcess = command;
        invoker.blockingThread = Thread.currentThread();
        invoker.cmdName = "sleep";

        PrintStream oldErr = System.err;
        System.setErr(new PrintStream(buffer));
        try {
            invoker.keyPressed(new KeyboardEvent(KeyEvent.KEY_PRESSED, 0,
                    InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_C, 'c'));
        } finally {
            System.setErr(oldErr);
            Thread.interrupted();
        }

        String message = buffer.toString();
        int first = message.indexOf("stop requested");
        assertTrue(first >= 0);
        assertEquals(-1, message.indexOf("stop requested", first + 1));
    }

    private static CommandIO[] inheritedStreams(CommandShell shell) {
        CommandIO[] ios = new CommandIO[] {
            CommandLine.DEFAULT_STDIN, CommandLine.DEFAULT_STDOUT,
            CommandLine.DEFAULT_STDERR, CommandLine.DEFAULT_STDERR
        };
        shell.resolveStreams(ios);
        return ios;
    }

    @Test
    public void testInheritedStreamsRunClassicMainWithVerbatimArgs() throws Exception {
        TestAliasManager aliasManager = new TestAliasManager();
        aliasManager.add("probemain", ProbeMain.class.getName());
        TestShell shell = new TestShell(aliasManager);
        TestInvoker invoker = new TestInvoker(shell);
        ProbeMain.receivedArgs = null;
        String[] args = new String[] {"a  b", "a;b"};
        CommandLine cmdLine = new CommandLine("probemain", args, inheritedStreams(shell));

        CommandRunner runner = invoker.setup(cmdLine);
        assertFalse(runner.redirected);
        runner.run();

        assertNull(runner.getTerminatingException());
        assertArrayEquals(args, ProbeMain.receivedArgs);
    }

    @Test
    public void testInheritedStreamsRunJNodeCommandWithVerbatimArgs() throws Exception {
        TestAliasManager aliasManager = new TestAliasManager();
        aliasManager.add("probe", ProbeCommand.class.getName());
        TestSyntaxManager syntaxManager = new TestSyntaxManager();
        syntaxManager.add(new SyntaxBundle("probe",
                new RepeatSyntax(new ArgumentSyntax("args"))));
        TestShell shell = new TestShell(aliasManager, syntaxManager);
        TestInvoker invoker = new TestInvoker(shell);
        ProbeCommand.receivedArgs = null;
        String[] args = new String[] {"a  b", "a;b"};
        CommandLine cmdLine = new CommandLine("probe", args, inheritedStreams(shell));

        CommandRunner runner = invoker.setup(cmdLine);
        assertFalse(runner.redirected);
        runner.run();

        assertNull(runner.getTerminatingException());
        assertArrayEquals(args, ProbeCommand.receivedArgs);
    }

    @Test
    public void testDefaultStreamsAreNotRedirected() throws Exception {
        TestAliasManager aliasManager = new TestAliasManager();
        aliasManager.add("probemain", ProbeMain.class.getName());
        TestInvoker invoker = new TestInvoker(new TestShell(aliasManager));
        CommandLine cmdLine = new CommandLine("probemain", new String[] {"hello"});

        CommandRunner runner = invoker.setup(cmdLine);

        assertFalse(runner.redirected);
    }

    @Test
    public void testRedirectedStreamRejectsClassicMain() throws Exception {
        TestAliasManager aliasManager = new TestAliasManager();
        aliasManager.add("probemain", ProbeMain.class.getName());
        TestShell shell = new TestShell(aliasManager);
        TestInvoker invoker = new TestInvoker(shell);
        CommandIO[] ios = inheritedStreams(shell);
        ios[Command.STD_OUT] = new CommandOutput(new ByteArrayOutputStream());
        CommandLine cmdLine = new CommandLine("probemain", new String[] {"hello"}, ios);

        CommandRunner runner = invoker.setup(cmdLine);
        assertTrue(runner.redirected);
        ProbeMain.receivedArgs = null;
        runner.run();

        assertNull(ProbeMain.receivedArgs);
        assertTrue(runner.getTerminatingException() instanceof ShellInvocationException);
    }

    private String pressCtrlC(CommandThread command) {
        TestInvoker invoker = new TestInvoker(mock(CommandShell.class));
        invoker.threadProcess = command;
        invoker.blockingThread = Thread.currentThread();
        invoker.cmdName = "sleep";

        PrintStream oldErr = System.err;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buffer));
        try {
            invoker.keyPressed(new KeyboardEvent(KeyEvent.KEY_PRESSED, 0,
                    InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_C, 'c'));
        } finally {
            System.setErr(oldErr);
            Thread.interrupted();
        }
        return buffer.toString();
    }
}
