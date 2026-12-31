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
import java.io.FileWriter;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.jnode.shell.CommandLine;
import org.jnode.shell.CommandShell;
import org.jnode.shell.DefaultInterpreter;
import org.jnode.shell.RedirectingInterpreter;
import org.jnode.shell.ShellException;
import org.junit.Assert;
import org.junit.Test;

public class DefaultInterpreterBuiltinTest {

    private static class TestableDefault extends DefaultInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }
    }

    private static class TestableRedirecting extends RedirectingInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }
    }

    private static class RecordingShell extends TestShell {
        final List<String> commands = new ArrayList<String>();
        final List<Map<String, String>> environments =
                new ArrayList<Map<String, String>>();
        final Map<String, Integer> rcByCommand = new HashMap<String, Integer>();

        @Override
        public int invoke(CommandLine cmdLine, Properties sysProps,
                Map<String, String> env) throws ShellException {
            commands.add(cmdLine.getCommandName());
            Map<String, String> copy = null;
            if (env != null) {
                copy = new HashMap<String, String>(env);
            }
            environments.add(copy);
            Integer rc = rcByCommand.get(cmdLine.getCommandName());
            return rc == null ? 0 : rc.intValue();
        }

        Map<String, String> environmentOf(String command) {
            for (int i = commands.size() - 1; i >= 0; i--) {
                if (commands.get(i).equals(command)) {
                    return environments.get(i);
                }
            }
            Assert.fail("command was not invoked: " + command);
            return null;
        }
    }

    private static File writeScript(String content) throws Exception {
        File file = File.createTempFile("jnode-source-test", ".sh");
        file.deleteOnExit();
        FileWriter writer = new FileWriter(file);
        try {
            writer.write(content);
        } finally {
            writer.close();
        }
        return file;
    }

    @Test
    public void testExportVisibleToSubsequentCommand() throws Exception {
        String name = "JNODE_BUILTIN_EXPORT_TEST";
        RecordingShell shell = new RecordingShell();
        TestableRedirecting interpreter = new TestableRedirecting();

        int rc = interpreter.runLine(shell,
                "unset " + name + "; export " + name + "=bar; after");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(Arrays.asList("after"), shell.commands);
        Assert.assertEquals("bar", shell.environmentOf("after").get(name));
    }

    @Test
    public void testExportValueContainingEquals() throws Exception {
        String name = "JNODE_BUILTIN_EQUALS_TEST";
        RecordingShell shell = new RecordingShell();
        TestableRedirecting interpreter = new TestableRedirecting();

        int rc = interpreter.runLine(shell,
                "export " + name + "=a=b; after");
        Assert.assertEquals(0, rc);
        Assert.assertEquals("a=b", shell.environmentOf("after").get(name));
    }

    @Test
    public void testUnsetRemovesExportedVariable() throws Exception {
        String name = "JNODE_BUILTIN_UNSET_TEST";
        RecordingShell shell = new RecordingShell();
        TestableRedirecting interpreter = new TestableRedirecting();

        int rc = interpreter.runLine(shell,
                "export " + name + "=present; before; unset " + name + "; after");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(Arrays.asList("before", "after"), shell.commands);
        Assert.assertEquals("present", shell.environmentOf("before").get(name));
        Assert.assertFalse(shell.environmentOf("after").containsKey(name));
    }

    @Test
    public void testInvalidExportAndUnsetIdentifiers() throws Exception {
        PrintStream savedErr = System.err;
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errBytes));
        try {
            TestableRedirecting interpreter = new TestableRedirecting();

            RecordingShell exportShell = new RecordingShell();
            int rc = interpreter.runLine(exportShell, "export 1INVALID=value");
            Assert.assertEquals(1, rc);
            Assert.assertTrue(exportShell.commands.isEmpty());

            RecordingShell unsetShell = new RecordingShell();
            rc = interpreter.runLine(unsetShell, "unset 1INVALID");
            Assert.assertEquals(1, rc);
            Assert.assertTrue(unsetShell.commands.isEmpty());
        } finally {
            System.setErr(savedErr);
        }
        String err = errBytes.toString();
        Assert.assertTrue(err.contains("not a valid identifier"));
    }

    @Test
    public void testSourceRunsInCurrentShellContext() throws Exception {
        String name = "JNODE_BUILTIN_SOURCE_TEST";
        File script = writeScript(
                "export " + name + "=fromsource\n"
                + "after\n");
        try {
            RecordingShell shell = new RecordingShell();
            TestableRedirecting interpreter = new TestableRedirecting();

            int rc = interpreter.runLine(shell, "source " + script.getPath());
            Assert.assertEquals(0, rc);
            Assert.assertEquals(Arrays.asList("after"), shell.commands);
            Assert.assertEquals("fromsource",
                    shell.environmentOf("after").get(name));

            rc = interpreter.runLine(shell, "after");
            Assert.assertEquals(0, rc);
            Assert.assertEquals("fromsource",
                    shell.environmentOf("after").get(name));
        } finally {
            script.delete();
        }
    }

    @Test
    public void testDotAliasSourcesScript() throws Exception {
        String name = "JNODE_BUILTIN_DOT_TEST";
        File script = writeScript("export " + name + "=dot\n");
        try {
            RecordingShell shell = new RecordingShell();
            TestableRedirecting interpreter = new TestableRedirecting();

            int rc = interpreter.runLine(shell, ". " + script.getPath());
            Assert.assertEquals(0, rc);

            rc = interpreter.runLine(shell, "after");
            Assert.assertEquals(0, rc);
            Assert.assertEquals("dot", shell.environmentOf("after").get(name));
        } finally {
            script.delete();
        }
    }

    @Test
    public void testSourcePropagatesScriptReturnCode() throws Exception {
        File script = writeScript("fail\n");
        try {
            RecordingShell shell = new RecordingShell();
            shell.rcByCommand.put("fail", Integer.valueOf(1));
            TestableRedirecting interpreter = new TestableRedirecting();

            int rc = interpreter.runLine(shell, "source " + script.getPath());
            Assert.assertEquals(1, rc);
            Assert.assertEquals(Arrays.asList("fail"), shell.commands);
        } finally {
            script.delete();
        }
    }

    @Test
    public void testSourceMissingFileReportsFailure() throws Exception {
        PrintStream savedErr = System.err;
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errBytes));
        try {
            RecordingShell shell = new RecordingShell();
            TestableRedirecting interpreter = new TestableRedirecting();
            String missing = new File(System.getProperty("java.io.tmpdir"),
                    "jnode-missing-source-" + System.nanoTime() + ".sh").getPath();
            int rc = interpreter.runLine(shell, "source " + missing);
            Assert.assertEquals(1, rc);
            Assert.assertTrue(shell.commands.isEmpty());
        } finally {
            System.setErr(savedErr);
        }
        Assert.assertTrue(errBytes.toString().contains("source:"));
    }

    @Test
    public void testSourceMissingArgumentReportsFailure() throws Exception {
        RecordingShell shell = new RecordingShell();
        TestableRedirecting interpreter = new TestableRedirecting();

        int rc = interpreter.runLine(shell, "source");
        Assert.assertEquals(1, rc);
        Assert.assertTrue(shell.commands.isEmpty());
    }

    @Test
    public void testSetAndShiftPositionalParameters() throws Exception {
        RecordingShell shell = new RecordingShell();
        TestableRedirecting interpreter = new TestableRedirecting();

        Assert.assertEquals(0, interpreter.runLine(shell, "set -- one two three"));
        Assert.assertEquals(0, interpreter.runLine(shell, "shift"));
        Assert.assertEquals(0, interpreter.runLine(shell, "shift 2"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift"));
        Assert.assertEquals(0, interpreter.runLine(shell, "set one two"));
        Assert.assertEquals(0, interpreter.runLine(shell, "shift"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift 2"));
        Assert.assertEquals(0, interpreter.runLine(shell, "set --"));
        Assert.assertEquals(0, interpreter.runLine(shell, "shift 0"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift abc"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift -1"));
        Assert.assertEquals(1, interpreter.runLine(shell, "shift 1 2"));
    }

    @Test
    public void testDefaultInterpreterAlsoDispatchesBuiltins() throws Exception {
        String name = "JNODE_BUILTIN_DEFAULT_TEST";
        RecordingShell shell = new RecordingShell();
        TestableDefault interpreter = new TestableDefault();

        int rc = interpreter.runLine(shell,
                "export " + name + "=default; after");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(Arrays.asList("after"), shell.commands);
        Assert.assertEquals("default", shell.environmentOf("after").get(name));
    }
}
