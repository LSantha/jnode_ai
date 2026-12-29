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
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

import org.jnode.net.ipv4.tftp.TFTPClient;
import org.jnode.shell.CommandLine;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.vm.VmExit;
import org.junit.Test;

/**
 * Host-side tests for the {@code --timeout} knob of {@link TftpCommand}: the
 * descriptor syntax parses it in batch and interactive forms, the default is
 * 30s, the budget is handed to the TFTP client, a silent server makes the
 * command give up with a timeout message, and a loopback transfer still
 * completes.
 */
public class TftpCommandTest {

    private static final String ALIAS = "tftp";
    private static final String LOOPBACK = "127.0.0.1";

    private TftpCommand parse(String... words) throws Exception {
        SyntaxBundle syntaxes = DescriptorSyntaxes.load(ALIAS);
        TftpCommand cmd = new TftpCommand();
        cmd.getArgumentBundle().parse(new CommandLine(ALIAS, words), syntaxes);
        return cmd;
    }

    private ByteArrayOutputStream[] initialize(TftpCommand cmd) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        CommandIO[] ios = new CommandIO[] {
            new CommandInput(new ByteArrayInputStream(new byte[0])),
            new CommandOutput(out), new CommandOutput(err)};
        cmd.initialize(new CommandLine(ALIAS, new String[0]), ios);
        return new ByteArrayOutputStream[] {out, err};
    }

    @Test
    public void getWithTimeoutParses() throws Exception {
        TftpCommand cmd = parse("--get", "--timeout", "7", LOOPBACK, "foo.txt");
        assertTrue("get flag should be set: host=" + cmd.getArgumentBundle().getArgument("host").getValue()
                + " filename=" + cmd.getArgumentBundle().getArgument("filename").getValue(),
                cmd.getArgumentBundle().getArgument("get").isSet());
        assertEquals(7, cmd.getTimeoutSeconds());
    }

    @Test
    public void getWithoutTimeoutDefaultsToThirtySeconds() throws Exception {
        TftpCommand cmd = parse("--get", LOOPBACK, "foo.txt");
        assertEquals(TftpCommand.DEFAULT_TIMEOUT_SECONDS, cmd.getTimeoutSeconds());
        assertEquals(30, cmd.getTimeoutSeconds());
    }

    @Test
    public void putWithTimeoutParses() throws Exception {
        TftpCommand cmd = parse("--put", "--timeout", "3", LOOPBACK, "foo.txt");
        assertEquals(3, cmd.getTimeoutSeconds());
    }

    @Test
    public void interactiveFormsStillParse() throws Exception {
        TftpCommand plain = parse();
        assertEquals(30, plain.getTimeoutSeconds());

        TftpCommand withHost = parse(LOOPBACK);
        assertEquals(30, withHost.getTimeoutSeconds());

        TftpCommand withTimeout = parse("--timeout", "9", LOOPBACK);
        assertEquals(9, withTimeout.getTimeoutSeconds());
    }

    @Test
    public void applyTimeoutSetsClientBudget() {
        TFTPClient client = new TFTPClient(new PrintWriter(new ByteArrayOutputStream()));
        assertEquals(0, client.getTimeoutBudgetSeconds());

        TftpCommand.applyTimeout(client, 30);
        assertEquals(30, client.getTimeoutBudgetSeconds());

        TftpCommand.applyTimeout(client, 5);
        assertEquals(5, client.getTimeoutBudgetSeconds());
    }

    @Test(timeout = 30000)
    public void silentHostTimesOutWithMessage() throws Exception {
        File outfile = File.createTempFile("tftp-timeout", ".txt");
        outfile.delete();
        try {
            TftpCommand cmd = parse("--get", "--timeout", "1", LOOPBACK, outfile.getAbsolutePath());
            ByteArrayOutputStream[] streams = initialize(cmd);

            long start = System.currentTimeMillis();
            try {
                cmd.execute();
            } catch (VmExit e) {
                long elapsed = System.currentTimeMillis() - start;
                cmd.getOutput().getPrintWriter().flush();
                String out = streams[0].toString("ASCII");
                assertEquals(1, e.getStatus());
                assertTrue("expected a timeout message, got: " + out,
                        out.contains("timed out after 1s"));
                assertFalse(out.contains("Error code"));
                assertTrue("took " + elapsed + "ms", elapsed < 20000);
                return;
            }
            cmd.getOutput().getPrintWriter().flush();
            throw new AssertionError("execute() should have exited on timeout; out=["
                    + streams[0].toString("ASCII") + "] err=[" + streams[1].toString("ASCII") + "]");
        } finally {
            outfile.delete();
        }
    }

    @Test(timeout = 30000)
    public void successfulGetFromLoopbackServer() throws Exception {
        DatagramSocket listen;
        try {
            listen = new DatagramSocket(69, InetAddress.getByName(LOOPBACK));
        } catch (Exception e) {
            assumeTrue(false);
            return;
        }
        final byte[] payload = "hello-tftp\n".getBytes("ASCII");
        final DatagramSocket listenSocket = listen;
        Thread server = new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] buf = new byte[1024];
                    DatagramPacket request = new DatagramPacket(buf, buf.length);
                    listenSocket.receive(request);
                    DatagramSocket reply = new DatagramSocket(0, InetAddress.getByName(LOOPBACK));
                    try {
                        byte[] data = new byte[4 + payload.length];
                        data[1] = 3;
                        data[3] = 1;
                        System.arraycopy(payload, 0, data, 4, payload.length);
                        reply.send(new DatagramPacket(data, data.length,
                                request.getAddress(), request.getPort()));
                        reply.setSoTimeout(10000);
                        byte[] ack = new byte[1024];
                        reply.receive(new DatagramPacket(ack, ack.length));
                    } finally {
                        reply.close();
                    }
                } catch (Exception e) {
                    // the client assertions below report the failure
                } finally {
                    listenSocket.close();
                }
            }
        });
        server.setDaemon(true);
        server.start();

        File outfile = File.createTempFile("tftp-get", ".txt");
        outfile.delete();
        try {
            TftpCommand cmd = parse("--get", "--timeout", "5", LOOPBACK, outfile.getAbsolutePath());
            ByteArrayOutputStream[] streams = initialize(cmd);
            cmd.execute();
            cmd.getOutput().getPrintWriter().flush();
            assertTrue(streams[0].toString("ASCII").contains("bytes transferred"));

            ByteArrayOutputStream content = new ByteArrayOutputStream();
            FileInputStream in = new FileInputStream(outfile);
            try {
                byte[] buffer = new byte[1024];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    content.write(buffer, 0, n);
                }
            } finally {
                in.close();
            }
            assertEquals("hello-tftp\n", content.toString("ASCII"));
        } finally {
            server.join(15000);
            listenSocket.close();
            outfile.delete();
        }
    }
}
