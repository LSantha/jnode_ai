/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.test.util;

import org.jnode.util.Command;
import org.jnode.util.TimeoutException;
import org.junit.Test;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tests for {@link Command#waitUntilFinished(long)} deadline handling.
 */
public class CommandWaitTest {

    @Test
    public void testSpuriousWakeupsDoNotExtendDeadline() throws Exception {
        final TestCommand cmd = new TestCommand();
        final long[] elapsed = new long[1];
        final Throwable[] failure = new Throwable[1];
        final Thread waiter = new Thread(new Runnable() {
            public void run() {
                final long start = System.currentTimeMillis();
                try {
                    cmd.waitUntilFinished(400);
                } catch (Throwable t) {
                    failure[0] = t;
                }
                elapsed[0] = System.currentTimeMillis() - start;
            }
        }, "command-waiter");
        waiter.start();
        for (int i = 0; i < 4; i++) {
            Thread.sleep(80);
            synchronized (cmd) {
                cmd.notifyAll();
            }
        }
        waiter.join(5000);
        assertTrue("waiter did not finish", !waiter.isAlive());
        assertTrue("expected TimeoutException, got " + failure[0],
            failure[0] instanceof TimeoutException);
        assertTrue("deadline extended by spurious wakeups, elapsed=" + elapsed[0],
            elapsed[0] >= 350 && elapsed[0] < 650);
    }

    @Test
    public void testNotifyFinishedReturnsPromptly() throws Exception {
        final TestCommand cmd = new TestCommand();
        final Thread completer = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(80);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                cmd.complete();
            }
        }, "command-completer");
        completer.start();
        final long start = System.currentTimeMillis();
        try {
            cmd.waitUntilFinished(5000);
        } catch (TimeoutException ex) {
            fail("completion notify was missed: " + ex.getMessage());
        }
        final long elapsed = System.currentTimeMillis() - start;
        assertTrue("completion not prompt, elapsed=" + elapsed, elapsed < 2000);
        completer.join(5000);
    }

    @Test
    public void testAlreadyFinishedReturnsImmediately() throws Exception {
        final TestCommand cmd = new TestCommand();
        cmd.complete();
        final long start = System.currentTimeMillis();
        cmd.waitUntilFinished(5000);
        assertTrue("already-finished command waited",
            System.currentTimeMillis() - start < 1000);
    }

    private static final class TestCommand extends Command {
        void complete() {
            notifyFinished();
        }
    }
}
