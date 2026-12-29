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

package org.jnode.command.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.jnode.shell.CommandLine;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.vm.VmExit;
import org.junit.Test;

/**
 * Host-side tests for the {@code --timeout} knob of {@link RpcInfoCommand}:
 * the descriptor syntax parses it, the default is 30s, deadline expiry is
 * recognised (the portmapper client wraps the underlying timeout exception),
 * and a non-answering host makes the command give up with a timeout message.
 */
public class RpcInfoCommandTest {

    private static final String ALIAS = "rpcinfo";

    private RpcInfoCommand parse(String... words) throws Exception {
        SyntaxBundle syntaxes = DescriptorSyntaxes.load(ALIAS);
        RpcInfoCommand cmd = new RpcInfoCommand();
        cmd.getArgumentBundle().parse(new CommandLine(ALIAS, words), syntaxes);
        return cmd;
    }

    @Test
    public void timeoutOptionParses() throws Exception {
        RpcInfoCommand cmd = parse("--timeout", "7", "10.0.2.2");
        assertEquals(7, cmd.getTimeoutSeconds());
    }

    @Test
    public void defaultTimeoutIsThirtySeconds() throws Exception {
        RpcInfoCommand cmd = parse("10.0.2.2");
        assertEquals(30, cmd.getTimeoutSeconds());
        assertEquals(RpcInfoCommand.DEFAULT_TIMEOUT_SECONDS, cmd.getTimeoutSeconds());
    }

    @Test
    public void reachedDeadlineOnlyAtTheDeadline() {
        assertFalse(RpcInfoCommand.reachedDeadline(0, 5));
        assertFalse(RpcInfoCommand.reachedDeadline(1000, 5));
        assertFalse(RpcInfoCommand.reachedDeadline(4899, 5));
        assertTrue(RpcInfoCommand.reachedDeadline(4900, 5));
        assertTrue(RpcInfoCommand.reachedDeadline(60000, 5));
        assertTrue(RpcInfoCommand.reachedDeadline(900, 1));
        assertFalse(RpcInfoCommand.reachedDeadline(899, 1));
    }

    @Test(timeout = 60000)
    public void silentHostTimesOutWithMessage() throws Exception {
        // 192.0.2.1 is TEST-NET-1 (RFC 5734): nothing answers there, so the
        // portmapper call must run into the configured deadline.
        RpcInfoCommand cmd = parse("--timeout", "1", "192.0.2.1");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        CommandIO[] ios = new CommandIO[] {
            new CommandInput(new ByteArrayInputStream(new byte[0])),
            new CommandOutput(out), new CommandOutput(err)};
        cmd.initialize(new CommandLine(ALIAS, new String[0]), ios);

        long start = System.currentTimeMillis();
        try {
            cmd.execute();
        } catch (VmExit e) {
            long elapsed = System.currentTimeMillis() - start;
            cmd.getError().getPrintWriter().flush();
            assertEquals(1, e.getStatus());
            String errText = err.toString("ASCII");
            assertTrue("expected a timeout message, got: " + errText,
                    errText.contains("timed out after 1s"));
            assertTrue("took " + elapsed + "ms", elapsed < 30000);
            return;
        }
        throw new AssertionError("execute() should have exited on timeout");
    }
}
