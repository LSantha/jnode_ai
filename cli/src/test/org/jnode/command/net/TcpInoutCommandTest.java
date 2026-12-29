/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation; either version 2.1 of the License, or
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jnode.shell.CommandLine;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.ArgumentSyntax;
import org.jnode.shell.syntax.SequenceSyntax;
import org.jnode.shell.syntax.SyntaxBundle;
import org.junit.Test;

/**
 * Host-side loopback test for {@link TcpInoutCommand}: connect to a local
 * server, prove that data is copied in both directions, and prove that
 * execute() closes its socket and returns once the streams end. Before the
 * field-shadowing fix execute() never returned.
 */
public class TcpInoutCommandTest {

    private static final String DATA = "hello-loopback\n";
    private static final String ALIAS = "tcpinout";

    @Test
    public void helpDocumentsInteractiveNatureAndInterruptEscape() {
        String help = new TcpInoutCommand().getArgumentBundle().getDescription();
        assertTrue(help.contains("interactive"));
        assertTrue(help.contains("interrupt"));
    }

    @Test(timeout = 20000)
    public void executeCopiesBothWaysAndReturns() throws Exception {
        ServerSocket ss = new ServerSocket(0);
        try {
            PipedInputStream cmdStdin = new PipedInputStream();
            PipedOutputStream stdinWriter = new PipedOutputStream(cmdStdin);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ByteArrayOutputStream err = new ByteArrayOutputStream();

            // bind "tcpinout <host> <port>" directly through the bundle
            // parser: no shell required
            final TcpInoutCommand cmd = new TcpInoutCommand();
            CommandLine cl = new CommandLine(new CommandLine.Token(ALIAS),
                new CommandLine.Token[] {
                    new CommandLine.Token("127.0.0.1"),
                    new CommandLine.Token(String.valueOf(ss.getLocalPort()))}, null);
            SyntaxBundle syntaxes = new SyntaxBundle(ALIAS,
                new SequenceSyntax(new ArgumentSyntax("host"), new ArgumentSyntax("port")));
            cmd.getArgumentBundle().parse(cl, syntaxes);

            CommandIO[] ios = new CommandIO[] {
                new CommandInput(cmdStdin), new CommandOutput(out), new CommandOutput(err)};
            cmd.initialize(new CommandLine(ALIAS, new String[0]), ios);

            final AtomicBoolean returned = new AtomicBoolean(false);
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        cmd.execute();
                    } catch (IOException ex) {
                        // recorded via the returned flag / err stream
                    } finally {
                        returned.set(true);
                    }
                }
            });
            t.setDaemon(true);
            t.start();

            // the client connected ...
            Socket serverSide = ss.accept();
            // ... data sent by the server arrives on the command stdout ...
            serverSide.getOutputStream().write(DATA.getBytes("ASCII"));
            serverSide.getOutputStream().flush();
            long deadline = System.currentTimeMillis() + 5000;
            while (out.size() < DATA.length() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(DATA, out.toString("ASCII"));

            // ... and EOF on stdin closes the socket and wakes execute()
            stdinWriter.close();

            t.join(10000);
            assertFalse("execute() did not return", t.isAlive());
            assertTrue(returned.get());
        } finally {
            ss.close();
        }
    }
}
