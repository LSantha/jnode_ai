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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.jnode.shell.CommandLine;
import org.jnode.shell.CommandShell;
import org.jnode.shell.CommandThread;
import org.jnode.shell.DefaultInterpreter;
import org.jnode.shell.Job;
import org.jnode.shell.JobTable;
import org.jnode.shell.RedirectingInterpreter;
import org.jnode.shell.ShellException;
import org.jnode.shell.ThreadExitListener;
import org.junit.Assert;
import org.junit.Test;

public class BackgroundJobTest {

    private static class TestableRedirecting extends RedirectingInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }
    }

    private static class TestableDefault extends DefaultInterpreter {
        public int runLine(CommandShell shell, String line) throws ShellException {
            return interpret(shell, line);
        }
    }

    private static class StubCommandThread implements CommandThread {
        private final StubShell shell;
        private final CommandLine commandLine;
        private Thread thread;
        private int rc;
        private Throwable terminatingException;

        StubCommandThread(StubShell shell, CommandLine commandLine) {
            this.shell = shell;
            this.commandLine = commandLine;
        }

        public void start(final ThreadExitListener listener) {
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
        final List<StubCommandThread> asyncThreads =
                new ArrayList<StubCommandThread>();
        boolean fallback;
        String blockOn;
        CountDownLatch blockEntered;
        CountDownLatch blockRelease;

        public int invoke(CommandLine cmdLine, Properties sysProps,
                Map<String, String> env) throws ShellException {
            String name = cmdLine.getCommandName();
            if (blockOn != null && blockOn.equals(name) &&
                    blockEntered != null && blockRelease != null) {
                blockEntered.countDown();
                try {
                    blockRelease.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            Integer rc = rcByCommand.get(name);
            return rc == null ? 0 : rc.intValue();
        }

        public CommandThread invokeAsynchronous(CommandLine cmdLine)
            throws ShellException {
            if (fallback) {
                throw new UnsupportedOperationException();
            }
            StubCommandThread thread = new StubCommandThread(this, cmdLine);
            asyncThreads.add(thread);
            return thread;
        }
    }

    @Test
    public void testJobTableLifecycle() {
        JobTable table = new JobTable();
        Job job = table.addJob("sleep 5");
        Assert.assertEquals(1, job.getId());
        Assert.assertEquals("sleep 5", job.getCommandLine());
        Assert.assertTrue(job.getStartTime() > 0);
        Assert.assertFalse(job.isDone());
        Assert.assertEquals(Job.STATE_RUNNING, job.getState());
        Assert.assertEquals("[1] Running sleep 5", job.getDisplayLine());

        job.complete(7, null);
        Assert.assertTrue(job.isDone());
        Assert.assertEquals(Job.STATE_DONE, job.getState());
        Assert.assertEquals(7, job.getReturnCode());
        Assert.assertEquals("[1] Done sleep 5", job.getDisplayLine());
        Assert.assertEquals(1, table.getJobs().size());

        table.pruneCompletedJobs();
        Assert.assertTrue(table.getJobs().isEmpty());
    }

    @Test
    public void testJobFailureFromException() {
        JobTable table = new JobTable();
        Job job = table.addJob("bad");
        job.complete(0, new RuntimeException("boom"));
        Assert.assertEquals(1, job.getReturnCode());
        Assert.assertNotNull(job.getTerminatingException());
    }

    @Test
    public void testJobWaitBlocksUntilCompletion() throws Exception {
        final JobTable table = new JobTable();
        final Job job = table.addJob("sleep 5");
        final int[] result = new int[] {-1};
        Thread waiter = new Thread(new Runnable() {
            public void run() {
                try {
                    result[0] = job.waitFor();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        waiter.start();
        Thread.sleep(50);
        Assert.assertTrue(waiter.isAlive());
        job.complete(3, null);
        waiter.join(2000);
        Assert.assertFalse(waiter.isAlive());
        Assert.assertEquals(3, result[0]);
    }

    @Test
    public void testRedirectingBackgroundJobTracked() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = new StubShell();
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);

        int rc = interp.runLine(shell, "sleep 30 &");
        Assert.assertEquals(0, rc);
        List<Job> jobs = shell.getJobTable().getJobs();
        Assert.assertEquals(1, jobs.size());
        Job job = jobs.get(0);
        Assert.assertEquals(1, job.getId());
        Assert.assertEquals("sleep 30", job.getCommandLine());
        Assert.assertEquals(Job.STATE_RUNNING, job.getState());
        Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));
        Assert.assertTrue(shell.asyncThreads.get(0).isAlive());

        shell.blockRelease.countDown();
        Assert.assertEquals(0, job.waitFor());
        Assert.assertEquals(Job.STATE_DONE, job.getState());
        shell.getJobTable().pruneCompletedJobs();
        Assert.assertTrue(shell.getJobTable().getJobs().isEmpty());
    }

    @Test
    public void testRedirectingBackgroundJobFailureStatus() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = new StubShell();
        shell.rcByCommand.put("false", Integer.valueOf(7));

        int rc = interp.runLine(shell, "false &");
        Assert.assertEquals(0, rc);
        List<Job> jobs = shell.getJobTable().getJobs();
        Assert.assertEquals(1, jobs.size());
        Assert.assertEquals(7, jobs.get(0).waitFor());
        Assert.assertEquals(Job.STATE_DONE, jobs.get(0).getState());
    }

    @Test
    public void testRedirectingPlainThreadFallbackTracked() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = new StubShell();
        shell.fallback = true;
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);

        int rc = interp.runLine(shell, "sleep 30 &");
        Assert.assertEquals(0, rc);
        Assert.assertEquals(0, shell.asyncThreads.size());
        List<Job> jobs = shell.getJobTable().getJobs();
        Assert.assertEquals(1, jobs.size());
        Job job = jobs.get(0);
        Assert.assertEquals("sleep 30", job.getCommandLine());
        Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));
        Assert.assertFalse(job.isDone());

        shell.blockRelease.countDown();
        Assert.assertEquals(0, job.waitFor());
        Assert.assertTrue(job.isDone());
    }

    @Test
    public void testRedirectingPipelineJobTracked() throws Exception {
        TestableRedirecting interp = new TestableRedirecting();
        StubShell shell = new StubShell();
        shell.rcByCommand.put("sleep", Integer.valueOf(4));
        shell.blockOn = "sleep";
        shell.blockEntered = new CountDownLatch(1);
        shell.blockRelease = new CountDownLatch(1);

        int rc = interp.runLine(shell, "echo a | sleep 30 &");
        Assert.assertEquals(0, rc);
        List<Job> jobs = shell.getJobTable().getJobs();
        Assert.assertEquals(1, jobs.size());
        Job job = jobs.get(0);
        Assert.assertEquals("echo a | sleep 30", job.getCommandLine());
        Assert.assertTrue(shell.blockEntered.await(2, TimeUnit.SECONDS));
        Assert.assertFalse(job.isDone());

        shell.blockRelease.countDown();
        Assert.assertEquals(4, job.waitFor());
        Assert.assertTrue(job.isDone());
    }

    @Test
    public void testDefaultInterpreterBackgroundJobTracked() throws Exception {
        TestableDefault interp = new TestableDefault();
        StubShell shell = new StubShell();
        shell.rcByCommand.put("false", Integer.valueOf(5));

        int rc = interp.runLine(shell, "false &");
        Assert.assertEquals(0, rc);
        List<Job> jobs = shell.getJobTable().getJobs();
        Assert.assertEquals(1, jobs.size());
        Assert.assertEquals("false", jobs.get(0).getCommandLine());
        Assert.assertEquals(5, jobs.get(0).waitFor());
    }
}
