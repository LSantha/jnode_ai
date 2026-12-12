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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.io.StringWriter;

import org.jnode.shell.CommandShell;
import org.jnode.shell.RedirectingInterpreter;
import org.jnode.shell.ShellException;
import org.jnode.shell.ShellInvocationException;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that a failed redirection reports the underlying open() failure both
 * in the ShellInvocationException message and in its cause chain, so the
 * reason survives to the console log (issue #992).
 */
public class RedirectFailureCauseTest {

    private static class TestableRedirecting extends RedirectingInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }
    }
    private final File workDir = new File(System.getProperty("java.io.tmpdir"),
            "jnode-redir-cause-" + System.nanoTime());

    private void setUp() {
        Assert.assertTrue(workDir.mkdir());
    }

    private void tearDown() {
        final File[] files = workDir.listFiles();
        if (files != null) {
            for (int i = 0; i < files.length; i++) {
                files[i].delete();
            }
        }
        workDir.delete();
    }

    private ShellInvocationException runExpectingFailure(String line)
        throws Exception {
        final TestableRedirecting interp = new TestableRedirecting();
        final TestShell shell = new TestShell();
        try {
            interp.runLine(shell, line);
            Assert.fail("expected ShellInvocationException for: " + line);
            return null;
        } catch (ShellInvocationException ex) {
            return ex;
        }
    }

    private void assertReasonReported(ShellInvocationException ex, String path)
        throws Exception {
        final Throwable cause = ex.getCause();
        Assert.assertTrue("cause is a FileNotFoundException",
                cause instanceof FileNotFoundException);
        final String reason = cause.getMessage();
        Assert.assertNotNull("cause has a message", reason);
        Assert.assertEquals("message names the file and the reason",
                "cannot open '" + path + "': " + reason, ex.getMessage());
        final StringWriter trace = new StringWriter();
        ex.printStackTrace(new PrintWriter(trace));
        Assert.assertTrue("stack trace carries the Caused by chain",
                trace.toString().contains("Caused by:"));
    }

    @Test
    public void testOutputRedirectFailureReportsReason() throws Exception {
        setUp();
        try {
            final String path = workDir.getAbsolutePath();
            final ShellInvocationException ex =
                    runExpectingFailure("echo hi > " + path);
            assertReasonReported(ex, path);
            final String reason = ex.getCause().getMessage();
            Assert.assertTrue("reason goes beyond the bare path",
                    reason.length() > path.length());
        } finally {
            tearDown();
        }
    }

    @Test
    public void testInputRedirectFailureReportsReason() throws Exception {
        setUp();
        try {
            final String path = new File(workDir, "missing.txt").getAbsolutePath();
            final ShellInvocationException ex =
                    runExpectingFailure("echo hi < " + path);
            assertReasonReported(ex, path);
        } finally {
            tearDown();
        }
    }

    @Test
    public void testPipelineRedirectFailureReportsReason() throws Exception {
        setUp();
        try {
            final String badPath = workDir.getAbsolutePath();
            final String okPath = new File(workDir, "ok.txt").getAbsolutePath();
            final ShellInvocationException ex = runExpectingFailure(
                    "echo a > " + badPath + " | echo b > " + okPath);
            assertReasonReported(ex, badPath);
        } finally {
            tearDown();
        }
    }
}
