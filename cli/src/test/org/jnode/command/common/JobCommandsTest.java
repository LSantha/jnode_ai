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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

import org.jnode.emu.naming.BasicNameSpace;
import org.jnode.naming.InitialNaming;
import org.jnode.nanoxml.XMLElement;
import org.jnode.shell.CommandLine;
import org.jnode.shell.CommandShell;
import org.jnode.shell.Job;
import org.jnode.shell.JobTable;
import org.jnode.shell.ShellManager;
import org.jnode.shell.ShellUtils;
import org.jnode.shell.def.DefaultShellManager;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.ArgumentBundle;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.shell.syntax.SyntaxSpecLoader;
import org.jnode.shell.syntax.XMLSyntaxSpecAdapter;
import org.jnode.vm.VmExit;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public class JobCommandsTest {

    private static final String DESCRIPTOR = "org.jnode.command.common.xml";

    private static final String[] SEARCH_PATHS = {
        "cli/descriptors", "descriptors", "all/build/descriptors"
    };

    private static class TestCommandShell extends CommandShell {
        TestCommandShell() {
            super(null, null);
        }
    }

    private static class CommandResult {
        final int status;
        final String out;
        final String err;

        CommandResult(int status, String out, String err) {
            this.status = status;
            this.out = out;
            this.err = err;
        }
    }

    private static boolean initialized;

    private SyntaxBundle waitSyntax;
    private TestCommandShell shell;

    private static synchronized void initEnv() throws Exception {
        if (!initialized) {
            InitialNaming.setNameSpace(new BasicNameSpace());
            InitialNaming.bind(ShellManager.NAME, new DefaultShellManager());
            initialized = true;
        }
    }

    @Before
    public void setUp() throws Exception {
        initEnv();
        shell = new TestCommandShell();
        ShellUtils.getShellManager().registerShell(shell);
        waitSyntax = loadSyntax("wait");
    }

    private static SyntaxBundle loadSyntax(String alias) throws Exception {
        File descriptor = findDescriptor();
        Assert.assertNotNull("cannot find " + DESCRIPTOR, descriptor);
        XMLElement plugin = new XMLElement();
        InputStream in = new FileInputStream(descriptor);
        try {
            plugin.parseFromReader(new InputStreamReader(in, "UTF-8"));
        } finally {
            in.close();
        }
        XMLElement syntax = findSyntax(plugin, alias);
        Assert.assertNotNull("the descriptor has no '" + alias + "' syntax", syntax);
        return new SyntaxSpecLoader().loadSyntax(new XMLSyntaxSpecAdapter(syntax));
    }

    private static File findDescriptor() {
        String configured = System.getProperty("jnode.descriptors.dir");
        if (configured != null) {
            File candidate = new File(configured, DESCRIPTOR);
            if (candidate.isFile()) {
                return candidate;
            }
        }
        File dir = new File(System.getProperty("user.dir"));
        while (dir != null) {
            for (int i = 0; i < SEARCH_PATHS.length; i++) {
                File candidate = new File(dir, SEARCH_PATHS[i] + "/" + DESCRIPTOR);
                if (candidate.isFile()) {
                    return candidate;
                }
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static XMLElement findSyntax(XMLElement plugin, String alias) {
        List<XMLElement> extensions = childrenNamed(plugin, "extension");
        for (int i = 0; i < extensions.size(); i++) {
            XMLElement extension = extensions.get(i);
            if (!"org.jnode.shell.syntaxes".equals(
                    extension.getStringAttribute("point"))) {
                continue;
            }
            List<XMLElement> syntaxes = childrenNamed(extension, "syntax");
            for (int j = 0; j < syntaxes.size(); j++) {
                if (alias.equals(syntaxes.get(j).getStringAttribute("alias"))) {
                    return syntaxes.get(j);
                }
            }
        }
        return null;
    }

    private static List<XMLElement> childrenNamed(XMLElement parent, String name) {
        List<XMLElement> result = new ArrayList<XMLElement>();
        List<XMLElement> children = parent.getChildren();
        for (int i = 0; i < children.size(); i++) {
            if (name.equals(children.get(i).getName())) {
                result.add(children.get(i));
            }
        }
        return result;
    }

    private CommandResult runJobs() throws Exception {
        JobsCommand command = new JobsCommand();
        return runCommand(command, new CommandLine("jobs", new String[0], null));
    }

    private CommandResult runWait(String... args) throws Exception {
        WaitCommand command = new WaitCommand();
        ArgumentBundle bundle = command.getArgumentBundle();
        bundle.setStatus(ArgumentBundle.UNPARSED);
        bundle.clear();
        CommandLine parsed = new CommandLine("wait", args, null);
        bundle.parse(parsed, waitSyntax);
        return runCommand(command, parsed);
    }

    private CommandResult runCommand(org.jnode.shell.Command command,
            CommandLine commandLine) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        CommandOutput errOutput = new CommandOutput(new PrintWriter(err, true));
        CommandIO[] ios = new CommandIO[] {
            new CommandInput(new ByteArrayInputStream(new byte[0])),
            new CommandOutput(new PrintWriter(out, true)),
            errOutput,
            errOutput
        };
        command.initialize(new CommandLine(commandLine.getCommandName(),
                commandLine.getArguments(), ios), ios);
        int status = 0;
        try {
            command.execute();
        } catch (VmExit ex) {
            status = ex.getStatus();
        }
        return new CommandResult(status, out.toString("UTF-8"),
                err.toString("UTF-8"));
    }

    @Test
    public void testJobsListsAndPrunesDoneJobs() throws Exception {
        JobTable table = shell.getJobTable();
        Job running = table.addJob("sleep 5");
        Job done = table.addJob("echo hi");
        done.complete(0, null);

        CommandResult result = runJobs();
        Assert.assertEquals(0, result.status);
        Assert.assertEquals("[1] Running sleep 5\n[2] Done echo hi\n", result.out);
        Assert.assertEquals("", result.err);
        Assert.assertEquals(1, table.getJobs().size());
        Assert.assertSame(running, table.getJobs().get(0));

        running.complete(0, null);
        result = runJobs();
        Assert.assertEquals(0, result.status);
        Assert.assertEquals("[1] Done sleep 5\n", result.out);
        Assert.assertTrue(table.getJobs().isEmpty());

        result = runJobs();
        Assert.assertEquals(0, result.status);
        Assert.assertEquals("", result.out);
    }

    @Test
    public void testWaitWithoutJobsReturnsZero() throws Exception {
        CommandResult result = runWait();
        Assert.assertEquals(0, result.status);
        Assert.assertEquals("", result.out);
        Assert.assertEquals("", result.err);
    }

    @Test
    public void testWaitNoArgsWaitsAndRemovesJobs() throws Exception {
        final JobTable table = shell.getJobTable();
        final Job job = table.addJob("sleep 5");
        Thread completer = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                job.complete(0, null);
            }
        });
        completer.start();
        long start = System.currentTimeMillis();
        CommandResult result = runWait();
        long elapsed = System.currentTimeMillis() - start;
        completer.join(2000);
        Assert.assertEquals(0, result.status);
        Assert.assertTrue("wait returned too early", elapsed >= 50);
        Assert.assertTrue(table.getJobs().isEmpty());
    }

    @Test
    public void testWaitJobIdReturnsFailureStatusAndRemovesJob() throws Exception {
        JobTable table = shell.getJobTable();
        Job job = table.addJob("false");
        job.complete(7, null);
        CommandResult result = runWait("1");
        Assert.assertEquals(7, result.status);
        Assert.assertTrue(table.getJobs().isEmpty());
    }

    @Test
    public void testWaitSingleJobLeavesOtherJobs() throws Exception {
        JobTable table = shell.getJobTable();
        Job first = table.addJob("sleep 1");
        Job second = table.addJob("sleep 2");
        first.complete(0, null);
        CommandResult result = runWait("1");
        Assert.assertEquals(0, result.status);
        List<Job> remaining = table.getJobs();
        Assert.assertEquals(1, remaining.size());
        Assert.assertSame(second, remaining.get(0));
    }

    @Test
    public void testWaitUnknownOrInvalidJobIdReturnsNonZero() throws Exception {
        CommandResult result = runWait("99");
        Assert.assertEquals(1, result.status);
        Assert.assertTrue(result.err.contains("no such job"));

        result = runWait("abc");
        Assert.assertEquals(1, result.status);
        Assert.assertTrue(result.err.contains("invalid job id"));
    }
}
