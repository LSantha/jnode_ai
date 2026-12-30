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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.Properties;

import org.jnode.shell.Command;
import org.jnode.shell.CommandLine;
import org.jnode.shell.DefaultInterpreter;
import org.jnode.shell.RedirectingInterpreter;
import org.jnode.shell.ShellException;
import org.jnode.shell.ShellInvocationException;
import org.jnode.shell.ShellSyntaxException;
import org.jnode.shell.SymbolSource;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandOutput;
import org.junit.Assert;
import org.junit.Test;

public class FdRedirectTest {

    private static class TestableRedirecting extends RedirectingInterpreter {
        public int runLine(TestShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }

        public SymbolSource<CommandLine.Token> tokenize(String line)
            throws ShellException {
            return new Tokenizer(line, REDIRECTS_FLAG);
        }
    }

    private static class TestableDefault extends DefaultInterpreter {
        public SymbolSource<CommandLine.Token> tokenize(String line, int flags)
            throws ShellException {
            return new Tokenizer(line, flags);
        }
    }

    private static class CapturingShell extends TestShell {
        CommandLine captured;
        int invokeCount;
        String stdinText;

        @Override
        public int invoke(CommandLine cmdLine, Properties sysProps,
                          Map<String, String> env) throws ShellException {
            invokeCount++;
            captured = cmdLine;
            CommandIO[] ios = cmdLine.getStreams();
            stdinText = null;
            if (ios[Command.STD_IN] != CommandLine.DEFAULT_STDIN
                    && ios[Command.STD_IN] != CommandLine.DEVNULL) {
                stdinText = readAll(ios[Command.STD_IN].getInputStream());
            }
            writeMarker(ios[Command.STD_OUT], CommandLine.DEFAULT_STDOUT, "OUT\n");
            writeMarker(ios[Command.STD_ERR], CommandLine.DEFAULT_STDERR, "ERR\n");
            return 0;
        }

        private void writeMarker(CommandIO io, CommandIO marker, String text) {
            if (io == marker || io == CommandLine.DEFAULT_STDIN
                    || io == CommandLine.DEFAULT_STDOUT
                    || io == CommandLine.DEFAULT_STDERR
                    || io == CommandLine.DEVNULL) {
                return;
            }
            try {
                OutputStream out = io.getOutputStream();
                out.write(text.getBytes("UTF-8"));
                out.flush();
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }

        private String readAll(InputStream in) {
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[64];
                int n;
                while ((n = in.read(buf)) != -1) {
                    baos.write(buf, 0, n);
                }
                return baos.toString("UTF-8");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
    }

    private final File workDir = new File(System.getProperty("java.io.tmpdir"),
            "jnode-fd-redir-" + System.nanoTime());

    private void setUp() {
        Assert.assertTrue(workDir.mkdir());
    }

    private void tearDown() {
        File[] files = workDir.listFiles();
        if (files != null) {
            for (int i = 0; i < files.length; i++) {
                files[i].delete();
            }
        }
        workDir.delete();
    }

    private String readFile(File file) throws Exception {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[64];
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return baos.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private void writeFile(File file, String text) throws Exception {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    @Test
    public void testTokenizerFdRedirectTokens() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        SymbolSource<CommandLine.Token> t = interp.tokenize("echo hi 2>&1");
        Assert.assertEquals("echo", t.next().text);
        Assert.assertEquals("hi", t.next().text);
        CommandLine.Token token = t.next();
        Assert.assertEquals("2>&1", token.text);
        Assert.assertEquals(DefaultInterpreter.SPECIAL, token.tokenType);
        Assert.assertEquals(false, t.hasNext());

        t = interp.tokenize("echo hi 2>file 1>out 0<in");
        Assert.assertEquals("echo", t.next().text);
        Assert.assertEquals("hi", t.next().text);
        Assert.assertEquals("2>", t.next().text);
        Assert.assertEquals(DefaultInterpreter.SPECIAL, t.last().tokenType);
        Assert.assertEquals("file", t.next().text);
        Assert.assertEquals("1>", t.next().text);
        Assert.assertEquals("out", t.next().text);
        Assert.assertEquals("0<", t.next().text);
        Assert.assertEquals("in", t.next().text);
        Assert.assertEquals(false, t.hasNext());

        t = interp.tokenize("echo >&2");
        Assert.assertEquals("echo", t.next().text);
        Assert.assertEquals(">&2", t.next().text);
        Assert.assertEquals(DefaultInterpreter.SPECIAL, t.last().tokenType);
        Assert.assertEquals(false, t.hasNext());
    }

    @Test
    public void testTokenizerWordEndingInDigitIsNotFd() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        SymbolSource<CommandLine.Token> t = interp.tokenize("echo foo2>file");
        Assert.assertEquals("echo", t.next().text);
        Assert.assertEquals("foo2", t.next().text);
        Assert.assertEquals(">", t.next().text);
        Assert.assertEquals("file", t.next().text);
        Assert.assertEquals(false, t.hasNext());

        t = interp.tokenize("echo 2 >file");
        Assert.assertEquals("echo", t.next().text);
        tokenAssertLiteral(t.next(), "2");
        Assert.assertEquals(">", t.next().text);
        Assert.assertEquals("file", t.next().text);
        Assert.assertEquals(false, t.hasNext());
    }

    @Test
    public void testTokenizerFdTokenWithoutRedirectsFlagIsLiteral() throws Exception {
        SymbolSource<CommandLine.Token> t =
                new TestableDefault().tokenize("echo 2>&1", 0);
        Assert.assertEquals("echo", t.next().text);
        tokenAssertLiteral(t.next(), "2>&1");
        Assert.assertEquals(false, t.hasNext());
    }

    private void tokenAssertLiteral(CommandLine.Token token, String text) {
        Assert.assertEquals(text, token.text);
        Assert.assertEquals(DefaultInterpreter.LITERAL, token.tokenType);
    }

    @Test
    public void testEscapeWordFdRedirectStaysLiteral() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        String escaped = interp.escapeWord("2>&1");
        SymbolSource<CommandLine.Token> t = interp.tokenize(escaped);
        Assert.assertTrue(t.hasNext());
        tokenAssertLiteral(t.next(), "2>&1");
        Assert.assertEquals(false, t.hasNext());
    }

    @Test
    public void testStderrDupToStdout() throws Exception {
        CapturingShell shell = new CapturingShell();
        new TestableRedirecting().runLine(shell, "echo hello 2>&1");
        Assert.assertEquals(1, shell.invokeCount);
        Assert.assertArrayEquals(new String[] {"hello"}, shell.captured.getArguments());
        CommandIO[] ios = shell.captured.getStreams();
        Assert.assertSame(CommandLine.DEFAULT_STDOUT, ios[Command.STD_OUT]);
        Assert.assertSame(ios[Command.STD_OUT], ios[Command.STD_ERR]);
    }

    @Test
    public void testStdoutDupToStderr() throws Exception {
        CapturingShell shell = new CapturingShell();
        new TestableRedirecting().runLine(shell, "echo hello 1>&2");
        Assert.assertArrayEquals(new String[] {"hello"}, shell.captured.getArguments());
        CommandIO[] ios = shell.captured.getStreams();
        Assert.assertSame(CommandLine.DEFAULT_STDERR, ios[Command.STD_ERR]);
        Assert.assertSame(ios[Command.STD_ERR], ios[Command.STD_OUT]);
    }

    @Test
    public void testStderrToFile() throws Exception {
        setUp();
        try {
            File errFile = new File(workDir, "err.txt");
            CapturingShell shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "echo hi 2>" + errFile.getAbsolutePath());
            Assert.assertArrayEquals(new String[] {"hi"}, shell.captured.getArguments());
            CommandIO[] ios = shell.captured.getStreams();
            Assert.assertSame(CommandLine.DEFAULT_STDOUT, ios[Command.STD_OUT]);
            Assert.assertNotSame(CommandLine.DEFAULT_STDERR, ios[Command.STD_ERR]);
            Assert.assertEquals("ERR\n", readFile(errFile));
        } finally {
            tearDown();
        }
    }

    @Test
    public void testStdoutFdToFile() throws Exception {
        setUp();
        try {
            File outFile = new File(workDir, "out.txt");
            CapturingShell shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "echo hi 1>" + outFile.getAbsolutePath());
            Assert.assertArrayEquals(new String[] {"hi"}, shell.captured.getArguments());
            CommandIO[] ios = shell.captured.getStreams();
            Assert.assertSame(CommandLine.DEFAULT_STDERR, ios[Command.STD_ERR]);
            Assert.assertNotSame(CommandLine.DEFAULT_STDOUT, ios[Command.STD_OUT]);
            Assert.assertEquals("OUT\n", readFile(outFile));
        } finally {
            tearDown();
        }
    }

    @Test
    public void testStdoutToFileThenStderrDupSharesFile() throws Exception {
        setUp();
        try {
            File outFile = new File(workDir, "both.txt");
            CapturingShell shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "echo hi >" + outFile.getAbsolutePath() + " 2>&1");
            CommandIO[] ios = shell.captured.getStreams();
            Assert.assertSame(ios[Command.STD_OUT], ios[Command.STD_ERR]);
            String content = readFile(outFile);
            Assert.assertTrue(content.contains("OUT\n"));
            Assert.assertTrue(content.contains("ERR\n"));
        } finally {
            tearDown();
        }
    }

    @Test
    public void testStderrDupBeforeStdoutRedirectKeepsOriginalStdout() throws Exception {
        setUp();
        try {
            File outFile = new File(workDir, "out.txt");
            CapturingShell shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "echo hi 2>&1 >" + outFile.getAbsolutePath());
            CommandIO[] ios = shell.captured.getStreams();
            Assert.assertSame(CommandLine.DEFAULT_STDOUT, ios[Command.STD_ERR]);
            Assert.assertNotSame(CommandLine.DEFAULT_STDOUT, ios[Command.STD_OUT]);
            Assert.assertEquals("OUT\n", readFile(outFile));
        } finally {
            tearDown();
        }
    }

    @Test
    public void testStdinFdZeroFromFile() throws Exception {
        setUp();
        try {
            File inFile = new File(workDir, "in.txt");
            writeFile(inFile, "hello-input");
            CapturingShell shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "cat 0<" + inFile.getAbsolutePath());
            Assert.assertEquals("hello-input", shell.stdinText);

            shell = new CapturingShell();
            new TestableRedirecting().runLine(shell,
                    "cat <" + inFile.getAbsolutePath());
            Assert.assertEquals("hello-input", shell.stdinText);
        } finally {
            tearDown();
        }
    }

    @Test
    public void testCloseStderr() throws Exception {
        CapturingShell shell = new CapturingShell();
        new TestableRedirecting().runLine(shell, "echo hi 2>&-");
        Assert.assertArrayEquals(new String[] {"hi"}, shell.captured.getArguments());
        Assert.assertSame(CommandLine.DEVNULL,
                shell.captured.getStreams()[Command.STD_ERR]);
    }

    @Test
    public void testUnsupportedFdIsSyntaxError() throws Exception {
        assertSyntaxError("echo hi 3>somefile");
        assertSyntaxError("echo hi 2>&9");
    }

    @Test
    public void testWrongDirectionFdIsSyntaxError() throws Exception {
        assertSyntaxError("echo hi 0>somefile");
        assertSyntaxError("echo hi 2<somefile");
        assertSyntaxError("echo hi 1<somefile");
    }

    @Test
    public void testAppendFdRedirectIsRejected() throws Exception {
        CapturingShell shell = new CapturingShell();
        try {
            new TestableRedirecting().runLine(shell, "echo hi 2>>somefile");
            Assert.fail("expected ShellSyntaxException");
        } catch (ShellSyntaxException ex) {
            Assert.assertEquals("unsupported '2>>' redirection: use '2>' instead",
                    ex.getMessage());
        }
        Assert.assertEquals(0, shell.invokeCount);
    }

    @Test
    public void testFdRedirectWithoutFilenameIsSyntaxError() throws Exception {
        CapturingShell shell = new CapturingShell();
        try {
            new TestableRedirecting().runLine(shell, "echo hi 2>");
            Assert.fail("expected ShellSyntaxException");
        } catch (ShellSyntaxException ex) {
            Assert.assertEquals("no filename after '2>'", ex.getMessage());
        }
        Assert.assertEquals(0, shell.invokeCount);
    }

    private void assertSyntaxError(String line) throws Exception {
        CapturingShell shell = new CapturingShell();
        try {
            new TestableRedirecting().runLine(shell, line);
            Assert.fail("expected ShellSyntaxException for: " + line);
        } catch (ShellSyntaxException ex) {
            Assert.assertTrue(ex.getMessage() != null && ex.getMessage().length() > 0);
        }
        Assert.assertEquals(0, shell.invokeCount);
    }

    @Test
    public void testPipelineStderrRedirectFailureReportsReason() throws Exception {
        setUp();
        try {
            String badPath = workDir.getAbsolutePath();
            CapturingShell shell = new CapturingShell();
            try {
                new TestableRedirecting().runLine(shell,
                        "echo a 2>" + badPath + " | echo b");
                Assert.fail("expected ShellInvocationException");
            } catch (ShellInvocationException ex) {
                Assert.assertEquals("cannot open '" + badPath + "': "
                        + ex.getCause().getMessage(), ex.getMessage());
            }
        } finally {
            tearDown();
        }
    }

    @Test
    public void testDiagnoseUsesRedirectedStderr() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        CommandOutput errStream = new CommandOutput(baos);
        CommandLine cmdLine = new CommandLine("echo", new String[0],
                new CommandIO[] {CommandLine.DEFAULT_STDIN, CommandLine.DEFAULT_STDOUT,
                        errStream, CommandLine.DEFAULT_STDERR});
        new TestShell().diagnose(new ShellInvocationException("boom"), cmdLine);
        errStream.flush();
        Assert.assertTrue(baos.toString("UTF-8").contains("boom"));
    }
}
