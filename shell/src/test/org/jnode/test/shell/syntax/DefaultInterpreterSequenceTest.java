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

package org.jnode.test.shell.syntax;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.jnode.shell.Command;
import org.jnode.shell.CommandLine;
import org.jnode.shell.CommandThread;
import org.jnode.shell.Completable;
import org.jnode.shell.CommandShell;
import org.jnode.shell.DefaultInterpreter;
import org.jnode.shell.RedirectingInterpreter;
import org.jnode.shell.ShellException;
import org.jnode.shell.ShellFailureException;
import org.jnode.shell.ShellInvocationException;
import org.jnode.shell.ShellSyntaxException;
import org.jnode.shell.SymbolSource;
import org.jnode.shell.ThreadExitListener;
import org.jnode.shell.io.CommandIO;
import org.jnode.test.shell.Cassowary;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests for '&&amp;' / '||' / ';' sequencing in the built-in interpreters.
 */
public class DefaultInterpreterSequenceTest {

    private static class TestableDefault extends DefaultInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }

        public int parseSize(String line, boolean completing) throws ShellException {
            return parseSequence(new Tokenizer(line), completing).size();
        }

        public String commandNameAt(String line, int index) throws ShellException {
            return ((SequenceEntry) parseSequence(
                    new Tokenizer(line), false).get(index)).commandLine.getCommandName();
        }

        public String operatorAt(String line, int index) throws ShellException {
            return ((SequenceEntry) parseSequence(
                    new Tokenizer(line), false).get(index)).operatorBefore;
        }

        public boolean backgroundAt(String line, int index) throws ShellException {
            return ((SequenceEntry) parseSequence(
                    new Tokenizer(line), false).get(index)).background;
        }

        public void parseExpectError(String line) throws ShellException {
            parseSequence(new Tokenizer(line), false);
        }

        public SymbolSource<CommandLine.Token> tokenize(String line)
            throws ShellException {
            return new Tokenizer(line);
        }
    }

    private static class TestableRedirecting extends RedirectingInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }

        public SymbolSource<CommandLine.Token> tokenize(String line)
            throws ShellException {
            return new Tokenizer(line, REDIRECTS_FLAG);
        }
    }

    private static class StubCommandThread implements CommandThread {
        private final StubShell shell;
        private final CommandLine commandLine;
        private Thread thread;
        private int rc;
        private Throwable terminatingException;
        volatile boolean started;

        StubCommandThread(StubShell shell, CommandLine commandLine) {
            this.shell = shell;
            this.commandLine = commandLine;
        }

        public void start(final ThreadExitListener listener) {
            started = true;
            thread = new Thread(new Runnable() {
                public void run() {
                    try {
                        rc = shell.invoke(commandLine, null, null);
                    } catch (Throwable ex) {
                        terminatingException = ex;
                        rc = 1;
                    } finally {
                        if (listener != null) {
                            listener.notifyThreadExited(StubCommandThread.this);
                        }
                    }
                }
            }, "stub-background:" + commandLine.getCommandName());
            thread.start();
        }

        public int getReturnCode() {
            return rc;
        }

        public Throwable getTerminatingException() {
            return terminatingException;
        }

        public boolean isAlive() {
            return thread != null && thread.isAlive();
        }

        public void stop(ThreadDeath threadDeath) {
            if (thread != null) {
                thread.interrupt();
            }
        }

        public void waitFor() {
            if (thread != null) {
                try {
                    thread.join();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static class StubShell extends TestShell {
        final Map<String, Integer> rcByCommand = new HashMap<String, Integer>();
        final Set<String> failing = new HashSet<String>();
        final List<String> executed = Collections.synchronizedList(new ArrayList<String>());
        final List<String> completed = Collections.synchronizedList(new ArrayList<String>());
        final List<CommandIO[]> invokeStreams =
                Collections.synchronizedList(new ArrayList<CommandIO[]>());
        final List<CommandIO[]> asyncStreams =
                Collections.synchronizedList(new ArrayList<CommandIO[]>());
        final List<StubCommandThread> asyncThreads = new ArrayList<StubCommandThread>();
        int diagnoseCount = 0;
        String blockOn;
        CountDownLatch blockEntered;
        CountDownLatch blockRelease;
        RuntimeException asyncRuntimeFailure;
        ShellException asyncShellFailure;

        public int invoke(CommandLine cmdLine, Properties sysProps,
                          Map<String, String> env) throws ShellException {
            String name = cmdLine.getCommandName();
            executed.add(name);
            invokeStreams.add(cmdLine.getStreams());
            if (failing.contains(name)) {
                throw new ShellInvocationException("unknown command: " + name);
            }
            if (blockOn != null && blockOn.equals(name) &&
                    blockEntered != null && blockRelease != null) {
                blockEntered.countDown();
                try {
                    blockRelease.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            completed.add(name);
            Integer rc = rcByCommand.get(name);
            return rc == null ? 0 : rc.intValue();
        }

        public CommandThread invokeAsynchronous(CommandLine cmdLine) throws ShellException {
            asyncStreams.add(cmdLine.getStreams());
            if (asyncShellFailure != null) {
                throw asyncShellFailure;
            }
            if (asyncRuntimeFailure != null) {
                throw asyncRuntimeFailure;
            }
            StubCommandThread thread = new StubCommandThread(this, cmdLine);
            asyncThreads.add(thread);
            return thread;
        }

        public void diagnose(Throwable ex, CommandLine cmdLine) {
            diagnoseCount++;
        }
    }

    private static void awaitAsync(StubShell shell) {
        for (StubCommandThread thread : new ArrayList<StubCommandThread>(shell.asyncThreads)) {
            thread.waitFor();
        }
    }

    private static void awaitCompleted(StubShell shell, String name) throws Exception {
        long deadline = System.currentTimeMillis() + 2000;
        while (!shell.completed.contains(name)) {
            if (System.currentTimeMillis() > deadline) {
                Assert.fail("timed out waiting for '" + name + "' to complete");
            }
            Thread.sleep(10);
        }
    }

    private static void assertOutputStreamClosed(CommandIO io) throws Exception {
        try {
            io.getOutputStream().write('x');
            io.getOutputStream().flush();
            Assert.fail("expected closed output stream");
        } catch (IOException ex) {
        }
    }

    private static void awaitOutputStreamClosed(CommandIO io) throws Exception {
        long deadline = System.currentTimeMillis() + 2000;
        while (true) {
            try {
                io.getOutputStream().write('x');
                io.getOutputStream().flush();
            } catch (IOException ex) {
                return;
            }
            if (System.currentTimeMillis() > deadline) {
                Assert.fail("timed out waiting for output stream to close");
            }
            Thread.sleep(10);
        }
    }

    private static void assertInputStreamClosed(CommandIO io) throws Exception {
        try {
            io.getInputStream().read();
            Assert.fail("expected closed input stream");
        } catch (IOException ex) {
        }
    }

    private static class StopAfterCommandShell extends StubShell {
        public int invoke(CommandLine cmdLine, Properties sysProps,
                          Map<String, String> env) throws ShellException {
            int rc = super.invoke(cmdLine, sysProps, env);
            consoleClosed(null);
            return rc;
        }
    }

    private StubShell newStub() {
        StubShell shell = new StubShell();
        shell.rcByCommand.put("true", Integer.valueOf(0));
        shell.rcByCommand.put("false", Integer.valueOf(1));
        shell.rcByCommand.put("echo", Integer.valueOf(0));
        shell.rcByCommand.put("sleep", Integer.valueOf(0));
        return shell;
    }

    @Test
    public void testParseSequenceOperators() throws Exception {
        TestableDefault interp = new TestableDefault();
        Assert.assertEquals(4, interp.parseSize("a && b || c ; d", false));
        Assert.assertEquals(null, interp.operatorAt("a && b || c ; d", 0));
        Assert.assertEquals("a", interp.commandNameAt("a && b || c ; d", 0));
        Assert.assertEquals("&&", interp.operatorAt("a && b || c ; d", 1));
        Assert.assertEquals("b", interp.commandNameAt("a && b || c ; d", 1));
        Assert.assertEquals("||", interp.operatorAt("a && b || c ; d", 2));
        Assert.assertEquals("c", interp.commandNameAt("a && b || c ; d", 2));
        Assert.assertEquals(";", interp.operatorAt("a && b || c ; d", 3));
        Assert.assertEquals("d", interp.commandNameAt("a && b || c ; d", 3));
    }

    @Test
    public void testAppendRedirectIsRejected() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        try {
            interp.runLine(shell, "echo 'HashProbe5' >> /tmp/mini.txt");
            Assert.fail("Expected unsupported append redirection");
        } catch (ShellSyntaxException ex) {
            Assert.assertEquals("unsupported '>>' redirection: use '>' instead", ex.getMessage());
        }
        Assert.assertEquals(0, shell.executed.size());
    }

    @Test
    public void testRunRecoversPromptAfterAppendRedirect() throws Exception {
        Cassowary.initEnv();

        InputStream savedIn = System.in;
        PrintStream savedOut = System.out;
        PrintStream savedErr = System.err;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream testOut = new PrintStream(out);
        PrintStream testErr = new PrintStream(err);

        try {
            System.setIn(new ByteArrayInputStream("echo >>\naccepted\n".getBytes()));
            System.setOut(testOut);
            System.setErr(testErr);

            StopAfterCommandShell shell = new StopAfterCommandShell();
            String prompt = new RedirectingInterpreter().getPrompt(shell, false);
            shell.run();

            Assert.assertEquals(1, shell.diagnoseCount);
            Assert.assertEquals(1, shell.executed.size());
            Assert.assertEquals("accepted", shell.executed.get(0));
            Assert.assertEquals(prompt + prompt, out.toString());
        } finally {
            testOut.flush();
            testErr.flush();
            System.setIn(savedIn);
            System.setOut(savedOut);
            System.setErr(savedErr);
        }
    }

    @Test
    public void testParseSequenceAdjacentOperators() throws Exception {
        TestableDefault interp = new TestableDefault();
        Assert.assertEquals(2, interp.parseSize("a&&b", false));
        Assert.assertEquals("a", interp.commandNameAt("a&&b", 0));
        Assert.assertEquals("&&", interp.operatorAt("a&&b", 1));
        Assert.assertEquals("b", interp.commandNameAt("a&&b", 1));
    }

    @Test
    public void testAndShortCircuit() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();

        int rc = interp.runLine(shell, "true && echo one");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());

        shell.executed.clear();
        rc = interp.runLine(shell, "false && echo two");
        Assert.assertEquals(1, rc);
        Assert.assertEquals(1, shell.executed.size());
        Assert.assertEquals("false", shell.executed.get(0));
    }

    @Test
    public void testAndChainStopsAtFirstFailure() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.rcByCommand.put("a", Integer.valueOf(0));
        shell.rcByCommand.put("b", Integer.valueOf(1));
        shell.rcByCommand.put("c", Integer.valueOf(0));

        int rc = interp.runLine(shell, "a && b && c");
        Assert.assertEquals(1, rc);
        Assert.assertEquals(2, shell.executed.size());
        Assert.assertEquals("a", shell.executed.get(0));
        Assert.assertEquals("b", shell.executed.get(1));
    }

    @Test
    public void testOrShortCircuit() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();

        int rc = interp.runLine(shell, "false || echo ok");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());

        shell.executed.clear();
        rc = interp.runLine(shell, "true || echo skipped");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(1, shell.executed.size());
    }

    @Test
    public void testSemiAlwaysExecutes() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();

        int rc = interp.runLine(shell, "false ; echo ok");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());

        shell.executed.clear();
        rc = interp.runLine(shell, "true ; false");
        Assert.assertEquals(1, rc);
        Assert.assertEquals(2, shell.executed.size());
    }

    @Test
    public void testLeftAssociativeMixed() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        // false && true is skipped, rc stays 1, so '|| true' runs.
        int rc = interp.runLine(shell, "false && true || true");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());
        Assert.assertEquals("false", shell.executed.get(0));
        Assert.assertEquals("true", shell.executed.get(1));
    }

    @Test
    public void testOrAfterUnknownCommand() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.failing.add("nosuch");

        int rc = interp.runLine(shell, "nosuch || echo ok");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());
        Assert.assertEquals(1, shell.diagnoseCount);
    }

    @Test
    public void testAndAfterUnknownCommandSkips() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.failing.add("nosuch");

        int rc = interp.runLine(shell, "nosuch && echo skipped");
        Assert.assertEquals(1, rc);
        Assert.assertEquals(1, shell.executed.size());
        Assert.assertEquals(1, shell.diagnoseCount);
    }

    @Test
    public void testSingleUnknownCommandRethrows() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.failing.add("nosuch");
        try {
            interp.runLine(shell, "nosuch");
            Assert.fail("expected ShellException");
        } catch (ShellException ex) {
            // expected: single-command contract preserved
        }
        Assert.assertEquals(0, shell.diagnoseCount);
    }

    @Test
    public void testSingleCommandFailurePropagates() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        shell.failing.add("nosuch");
        try {
            interp.runLine(shell, "nosuch");
            Assert.fail("expected ShellException");
        } catch (ShellException ex) {
            // expected
        }
        Assert.assertEquals(0, shell.diagnoseCount);
    }

    @Test
    public void testRedirectingSequenceWithoutPipes() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        int rc = interp.runLine(shell, "false || echo ok");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.executed.size());
    }

    @Test(expected = ShellSyntaxException.class)
    public void testTrailingOperatorIsError() throws Exception {
        new TestableDefault().parseExpectError("echo hi &&");
    }

    @Test(expected = ShellSyntaxException.class)
    public void testLeadingOperatorIsError() throws Exception {
        new TestableDefault().parseExpectError("&& echo hi");
    }

    @Test(expected = ShellSyntaxException.class)
    public void testTrailingOrIsError() throws Exception {
        new TestableDefault().parseExpectError("echo hi ||");
    }

    @Test(expected = ShellSyntaxException.class)
    public void testTrailingSemiIsError() throws Exception {
        new TestableDefault().parseExpectError("echo hi ;");
    }

    @Test(expected = ShellSyntaxException.class)
    public void testStandaloneAmpIsError() throws Exception {
        new TestableDefault().parseExpectError("echo a & echo b");
    }

    @Test
    public void testTrailingAmpMarksBackground() throws Exception {
        TestableDefault interp = new TestableDefault();
        Assert.assertEquals(1, interp.parseSize("sleep 30 &", false));
        Assert.assertEquals("sleep", interp.commandNameAt("sleep 30 &", 0));
        Assert.assertTrue(interp.backgroundAt("sleep 30 &", 0));

        Assert.assertEquals(1, interp.parseSize("sleep 30 & # comment", false));
        Assert.assertTrue(interp.backgroundAt("sleep 30 & # comment", 0));

        Assert.assertEquals(2, interp.parseSize("a && b &", false));
        Assert.assertFalse(interp.backgroundAt("a && b &", 0));
        Assert.assertTrue(interp.backgroundAt("a && b &", 1));

        Assert.assertEquals(2, interp.parseSize("a ; b &", false));
        Assert.assertFalse(interp.backgroundAt("a ; b &", 0));
        Assert.assertTrue(interp.backgroundAt("a ; b &", 1));

        Assert.assertEquals(1, interp.parseSize("echo a&b &", false));
        Assert.assertTrue(interp.backgroundAt("echo a&b &", 0));
        Assert.assertFalse(interp.backgroundAt("echo a&b", 0));
    }

    @Test(expected = ShellSyntaxException.class)
    public void testLeadingAmpIsError() throws Exception {
        new TestableDefault().parseExpectError("& echo hi");
    }

    @Test(expected = ShellSyntaxException.class)
    public void testAmpAfterOperatorIsError() throws Exception {
        new TestableDefault().parseExpectError("echo hi && &");
    }

    @Test
    public void testAmpBeforeEmptyQuotedArgIsError() throws Exception {
        TestableDefault interp = new TestableDefault();
        String[] lines = new String[] {"echo hi & \"\"", "echo hi & ''"};
        for (int i = 0; i < lines.length; i++) {
            try {
                interp.parseExpectError(lines[i]);
                Assert.fail("expected ShellSyntaxException for '" + lines[i] + "'");
            } catch (ShellSyntaxException ex) {
            }
        }
        Assert.assertTrue(interp.backgroundAt("echo \"\" &", 0));
        Assert.assertTrue(interp.backgroundAt("echo '' &", 0));
    }

    @Test
    public void testRedirectingAmpBeforeEmptyQuotedArgIsError() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        String[] lines = new String[] {"echo hi & \"\"", "echo hi & ''"};
        for (int i = 0; i < lines.length; i++) {
            try {
                interp.runLine(shell, lines[i]);
                Assert.fail("expected ShellSyntaxException for '" + lines[i] + "'");
            } catch (ShellSyntaxException ex) {
            }
        }
        Assert.assertEquals(0, shell.executed.size());
        Assert.assertEquals(0, shell.asyncThreads.size());
    }

    @Test
    public void testBackgroundFallbackWhenAsyncUnsupported() throws Exception {
        assertDefaultBackgroundFallback(new UnsupportedOperationException());
    }

    @Test
    public void testBackgroundFallbackWhenAsyncShellFailure() throws Exception {
        assertDefaultBackgroundFallback(new ShellFailureException("unexpected internal command"));
    }

    private void assertDefaultBackgroundFallback(RuntimeException failure) throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.asyncRuntimeFailure = failure;
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);

        int rc = interp.runLine(shell, "sleep 30 &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(0, shell.asyncThreads.size());
        Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));

        rc = interp.runLine(shell, "echo still-here");
        Assert.assertEquals(0, rc);
        Assert.assertTrue(shell.executed.contains("echo"));

        shell.blockRelease.countDown();
        awaitCompleted(shell, "sleep");
        Assert.assertTrue(shell.executed.contains("sleep"));
    }

    @Test
    public void testRedirectingBackgroundFallbackWhenAsyncUnsupported() throws Exception {
        assertRedirectingBackgroundFallback(new UnsupportedOperationException());
    }

    @Test
    public void testRedirectingBackgroundFallbackWhenAsyncShellFailure() throws Exception {
        assertRedirectingBackgroundFallback(new ShellFailureException("unexpected internal command"));
    }

    private void assertRedirectingBackgroundFallback(RuntimeException failure) throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        shell.asyncRuntimeFailure = failure;
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);
        File out = File.createTempFile("jnode-bg-fallback", ".txt");
        try {
            int rc = interp.runLine(shell, "sleep 30 > " + out.getAbsolutePath() + " &");
            Assert.assertEquals(0, rc);
            Assert.assertEquals(0, shell.asyncThreads.size());
            Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));
            CommandIO bgOut = shell.invokeStreams.get(0)[Command.STD_OUT];

            rc = interp.runLine(shell, "echo still-here");
            Assert.assertEquals(0, rc);
            Assert.assertTrue(shell.executed.contains("echo"));

            shell.blockRelease.countDown();
            awaitCompleted(shell, "sleep");
            awaitOutputStreamClosed(bgOut);
            Assert.assertTrue(out.exists());
        } finally {
            shell.blockRelease.countDown();
            out.delete();
        }
    }

    @Test
    public void testRedirectingBackgroundRedirectionClosesStreamsOnExit() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        File out = File.createTempFile("jnode-bg-redirect", ".txt");
        try {
            int rc = interp.runLine(shell, "echo hi > " + out.getAbsolutePath() + " &");
            Assert.assertEquals(0, rc);
            awaitAsync(shell);
            Assert.assertEquals(1, shell.executed.size());
            Assert.assertEquals(1, shell.asyncStreams.size());
            assertOutputStreamClosed(shell.asyncStreams.get(0)[Command.STD_OUT]);
            Assert.assertTrue(out.exists());
        } finally {
            out.delete();
        }
    }

    @Test
    public void testRedirectingBackgroundFailedLaunchClosesStreams() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        shell.asyncShellFailure = new ShellInvocationException("unknown command: nosuch");
        File in = File.createTempFile("jnode-bg-in", ".txt");
        File out = File.createTempFile("jnode-bg-out", ".txt");
        try {
            try {
                interp.runLine(shell,
                        "nosuch < " + in.getAbsolutePath() + " > " + out.getAbsolutePath() + " &");
                Assert.fail("expected ShellInvocationException");
            } catch (ShellInvocationException ex) {
            }
            Assert.assertEquals(0, shell.executed.size());
            Assert.assertEquals(0, shell.asyncThreads.size());
            Assert.assertEquals(0, shell.diagnoseCount);
            Assert.assertEquals(1, shell.asyncStreams.size());
            assertInputStreamClosed(shell.asyncStreams.get(0)[Command.STD_IN]);
            assertOutputStreamClosed(shell.asyncStreams.get(0)[Command.STD_OUT]);
        } finally {
            in.delete();
            out.delete();
        }
    }

    @Test
    public void testRedirectingBackgroundRuntimeFailureClosesStreams() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        shell.asyncRuntimeFailure = new IllegalStateException("boom");
        File out = File.createTempFile("jnode-bg-runtime", ".txt");
        try {
            try {
                interp.runLine(shell, "echo hi > " + out.getAbsolutePath() + " &");
                Assert.fail("expected IllegalStateException");
            } catch (IllegalStateException ex) {
            }
            Assert.assertEquals(0, shell.executed.size());
            Assert.assertEquals(0, shell.asyncThreads.size());
            Assert.assertEquals(1, shell.asyncStreams.size());
            assertOutputStreamClosed(shell.asyncStreams.get(0)[Command.STD_OUT]);
        } finally {
            out.delete();
        }
    }

    @Test
    public void testBackgroundReturnsImmediatelyAndShellStaysUsable() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);

        int rc = interp.runLine(shell, "sleep 30 &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(1, shell.asyncThreads.size());
        Assert.assertTrue(shell.asyncThreads.get(0).started);
        Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));
        Assert.assertTrue(shell.asyncThreads.get(0).isAlive());

        rc = interp.runLine(shell, "echo still-here");
        Assert.assertEquals(0, rc);
        Assert.assertTrue(shell.executed.contains("echo"));
        Assert.assertTrue(shell.asyncThreads.get(0).isAlive());

        shell.blockRelease.countDown();
        awaitAsync(shell);
        Assert.assertTrue(shell.executed.contains("sleep"));
        Assert.assertFalse(shell.asyncThreads.get(0).isAlive());
    }

    @Test
    public void testBackgroundAfterAnd() throws Exception {
        TestableDefault interp = new TestableDefault();

        StubShell shell = newStub();
        int rc = interp.runLine(shell, "true && echo yes &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(1, shell.asyncThreads.size());
        awaitAsync(shell);
        Assert.assertEquals(2, shell.executed.size());
        Assert.assertEquals("true", shell.executed.get(0));
        Assert.assertEquals("echo", shell.executed.get(1));

        StubShell shell2 = newStub();
        rc = interp.runLine(shell2, "false && echo no &");
        Assert.assertEquals(1, rc);
        Assert.assertEquals(0, shell2.asyncThreads.size());
        Assert.assertEquals(1, shell2.executed.size());
        Assert.assertEquals("false", shell2.executed.get(0));
    }

    @Test
    public void testRedirectingTrailingAmpRunsInBackground() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        int rc = interp.runLine(shell, "echo hi &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(1, shell.asyncThreads.size());
        Assert.assertTrue(shell.asyncThreads.get(0).started);
        awaitAsync(shell);
        Assert.assertEquals(1, shell.executed.size());
        Assert.assertEquals("echo", shell.executed.get(0));
    }

    @Test
    public void testRedirectingPipelineRunsInBackground() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        int rc = interp.runLine(shell, "echo a | echo b &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.asyncThreads.size());
        awaitAsync(shell);
        Assert.assertEquals(2, shell.executed.size());
    }

    @Test
    public void testRedirectingBackgroundFdDupToFile() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        File out = File.createTempFile("jnode-bg-fddup", ".txt");
        try {
            int rc = interp.runLine(shell,
                    "echo hi > " + out.getAbsolutePath() + " 2>&1 &");
            Assert.assertEquals(0, rc);
            awaitAsync(shell);
            Assert.assertEquals(1, shell.executed.size());
            Assert.assertEquals(1, shell.asyncStreams.size());
            Assert.assertSame(shell.asyncStreams.get(0)[Command.STD_OUT],
                    shell.asyncStreams.get(0)[Command.STD_ERR]);
            assertOutputStreamClosed(shell.asyncStreams.get(0)[Command.STD_OUT]);
        } finally {
            out.delete();
        }
    }

    @Test
    public void testRedirectingBackgroundPipelineFdDupToPipe() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        int rc = interp.runLine(shell, "echo a 2>&1 | echo b &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(2, shell.asyncThreads.size());
        awaitAsync(shell);
        Assert.assertEquals(2, shell.executed.size());
        Assert.assertEquals(2, shell.asyncStreams.size());
        Assert.assertSame(shell.asyncStreams.get(0)[Command.STD_OUT],
                shell.asyncStreams.get(0)[Command.STD_ERR]);
    }

    @Test
    public void testRedirectingBackgroundFailedOpenPropagates() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        File in = File.createTempFile("jnode-bg-open-in", ".txt");
        try {
            try {
                interp.runLine(shell,
                        "echo hi < " + in.getAbsolutePath() + " > /no/such/dir/out &");
                Assert.fail("expected ShellInvocationException");
            } catch (ShellInvocationException ex) {
                Assert.assertTrue(ex.getMessage().startsWith("cannot open '"));
            }
            Assert.assertEquals(0, shell.executed.size());
            Assert.assertEquals(0, shell.asyncThreads.size());
        } finally {
            in.delete();
        }
    }

    @Test
    public void testRedirectingMidAmpIsError() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        try {
            interp.runLine(shell, "echo a & echo b");
            Assert.fail("Expected unsupported mid-command '&'");
        } catch (ShellSyntaxException ex) {
            Assert.assertTrue(ex.getMessage().startsWith("unsupported '&'"));
        }
        Assert.assertEquals(0, shell.executed.size());
        Assert.assertEquals(0, shell.asyncThreads.size());
    }

    @Test(expected = ShellSyntaxException.class)
    public void testRedirectingAmpAfterOperatorIsError() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        interp.runLine(newStub(), "echo hi && &");
    }

    @Test
    public void testCompletionAfterTrailingAmpIsEmpty() throws Exception {
        StubShell shell = newStub();
        Completable c = new TestableDefault().parsePartial(shell, "sleep 30 &");
        Assert.assertTrue(c instanceof CommandLine);
        Assert.assertEquals("", ((CommandLine) c).getCommandName());

        c = new TestableRedirecting().parsePartial(shell, "sleep 30 &");
        Assert.assertTrue(c instanceof CommandLine);
        Assert.assertEquals("", ((CommandLine) c).getCommandName());
    }

    @Test(expected = ShellSyntaxException.class)
    public void testTripleAmpIsError() throws Exception {
        new TestableDefault().parseExpectError("a &&& b");
    }

    @Test
    public void testCompletionAfterTrailingOperatorIsEmpty() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = newStub();
        Completable c = interp.parsePartial(shell, "echo hi && ");
        Assert.assertTrue(c instanceof CommandLine);
        Assert.assertEquals("", ((CommandLine) c).getCommandName());

        c = interp.parsePartial(shell, "echo hi || ");
        Assert.assertEquals("", ((CommandLine) c).getCommandName());

        c = interp.parsePartial(shell, "echo hi ; ");
        Assert.assertEquals("", ((CommandLine) c).getCommandName());

        // No trailing operator: completion targets the last command.
        c = interp.parsePartial(shell, "echo hi && echo bye");
        Assert.assertEquals("echo", ((CommandLine) c).getCommandName());
    }

    @Test
    public void testRedirectingCompletionAfterTrailingOperatorIsEmpty()
        throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = newStub();
        Completable c = interp.parsePartial(shell, "echo hi && ");
        Assert.assertTrue(c instanceof CommandLine);
        Assert.assertEquals("", ((CommandLine) c).getCommandName());
    }

    @Test
    public void testEscapeWordRoundTrip() throws Exception {
        TestableDefault interp = new TestableDefault();
        assertSingleLiteralToken(interp, interp, "a&&b");
        assertSingleLiteralToken(interp, interp, "a||b");
        assertSingleLiteralToken(interp, interp, "a;b");
        assertSingleLiteralToken(interp, interp, "a&b");
        assertSingleLiteralToken(interp, interp, "a|b");

        TestableRedirecting rinterp = new TestableRedirecting();
        assertSingleLiteralToken(rinterp, "a&&b");
        assertSingleLiteralToken(rinterp, "a||b");
        assertSingleLiteralToken(rinterp, "a;b");
    }

    private void assertSingleLiteralToken(TestableDefault interp,
                                          DefaultInterpreter escaper, String word)
        throws ShellException {
        String escaped = escaper.escapeWord(word);
        SymbolSource<CommandLine.Token> tokenizer = interp.tokenize(escaped);
        Assert.assertTrue("no token for '" + word + "'", tokenizer.hasNext());
        CommandLine.Token token = tokenizer.next();
        Assert.assertEquals(word, token.text);
        Assert.assertEquals(DefaultInterpreter.LITERAL, token.tokenType);
        Assert.assertEquals(false, tokenizer.hasNext());
    }

    private void assertSingleLiteralToken(TestableRedirecting interp, String word)
        throws ShellException {
        String escaped = interp.escapeWord(word);
        SymbolSource<CommandLine.Token> tokenizer = interp.tokenize(escaped);
        Assert.assertTrue("no token for '" + word + "'", tokenizer.hasNext());
        CommandLine.Token token = tokenizer.next();
        Assert.assertEquals(word, token.text);
        Assert.assertEquals(DefaultInterpreter.LITERAL, token.tokenType);
        Assert.assertEquals(false, tokenizer.hasNext());
    }
}
