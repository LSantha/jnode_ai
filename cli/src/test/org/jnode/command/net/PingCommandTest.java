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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.jnode.net.SocketBuffer;
import org.jnode.net.ipv4.IPv4Address;
import org.jnode.net.ipv4.IPv4Constants;
import org.jnode.net.ipv4.IPv4Header;
import org.jnode.net.ipv4.icmp.ICMPEchoHeader;
import org.junit.Test;

/**
 * Host-side regression tests for the request accounting of {@link PingCommand}:
 * a request must be counted exactly once, either as received or as lost, and
 * replies with a mismatched identifier must not consume a request.
 */
public class PingCommandTest {

    /**
     * A matched reply records the request as received, once. A duplicate
     * reply for the same request is ignored.
     */
    @Test
    public void matchedReplyRecordedOnce() throws Exception {
        PingCommand cmd = new PingCommand();
        PingCommand.Request r = cmd.new Request(cmd.stat, 60000, System.currentTimeMillis(), 0, 1);
        cmd.registerRequest(r);

        cmd.packetReceived(reply(0, 1));
        assertEquals(1, cmd.stat.getReceived());
        assertEquals(0, cmd.stat.getLost());

        // duplicate reply for the already-claimed request: not counted again
        cmd.packetReceived(reply(0, 1));
        assertEquals(1, cmd.stat.getReceived());
        assertEquals(0, cmd.stat.getLost());
        assertNull(cmd.lookupRequest(1));
        assertTrue(r.isFinished());
    }

    /**
     * A timeout records the request as lost, once. A late reply does not
     * additionally record it as received.
     */
    @Test
    public void timeoutRecordsLossOnce() throws Exception {
        PingCommand cmd = new PingCommand();
        PingCommand.Request r = cmd.new Request(cmd.stat, 50, System.currentTimeMillis(), 0, 2);
        cmd.registerRequest(r);

        r.arm();
        Thread.sleep(500);

        assertEquals(0, cmd.stat.getReceived());
        assertEquals(1, cmd.stat.getLost());
        assertNull(cmd.lookupRequest(2));
        assertTrue(r.isFinished());

        // late reply: the request is already finished, must not be counted
        cmd.packetReceived(reply(0, 2));
        assertEquals(0, cmd.stat.getReceived());
        assertEquals(1, cmd.stat.getLost());
    }

    /**
     * A reply with a mismatched identifier must not consume the request or
     * disturb the statistics; the matching reply still can.
     */
    @Test
    public void mismatchedIdentifierLeavesRequestPending() throws Exception {
        PingCommand cmd = new PingCommand();
        PingCommand.Request r = cmd.new Request(cmd.stat, 60000, System.currentTimeMillis(), 7, 3);
        cmd.registerRequest(r);

        // a stray echo reply with the same seq but another identifier
        cmd.packetReceived(reply(99, 3));

        assertEquals(0, cmd.stat.getReceived());
        assertEquals(0, cmd.stat.getLost());
        assertSame(r, cmd.lookupRequest(3));
        assertFalse(r.isFinished());

        // the real reply for id 7 still counts
        cmd.packetReceived(reply(7, 3));
        assertEquals(1, cmd.stat.getReceived());
        assertEquals(0, cmd.stat.getLost());
        assertNull(cmd.lookupRequest(3));
    }

    /**
     * Claiming a reply and firing the timeout must not double count: exactly
     * one of the two transitions records the request.
     */
    @Test
    public void claimedReplyIsNotAlsoCountedAsLost() throws Exception {
        PingCommand cmd = new PingCommand();

        // reply wins the race, then the (cancelled) timer fires
        PingCommand.Request r = cmd.new Request(cmd.stat, 60000, System.currentTimeMillis(), 0, 4);
        cmd.registerRequest(r);
        cmd.packetReceived(reply(0, 4));
        r.timeoutFired();
        assertEquals(1, cmd.stat.getReceived());
        assertEquals(0, cmd.stat.getLost());

        // timeout wins the race, then the late reply tries to claim
        PingCommand.Request r2 = cmd.new Request(cmd.stat, 60000, System.currentTimeMillis(), 0, 5);
        cmd.registerRequest(r2);
        r2.timeoutFired();
        cmd.packetReceived(reply(0, 5));
        assertEquals(1, cmd.stat.getReceived());
        assertEquals(1, cmd.stat.getLost());
    }

    @Test
    public void statisticsAverageIsNotTruncatedToInteger() {
        PingCommand cmd = new PingCommand();
        cmd.stat.recordPacket(10);
        cmd.stat.recordPacket(177);
        cmd.stat.recordPacket(177);
        cmd.stat.recordPacket(345);

        assertTrue(cmd.stat.getStatistics().contains("round-trip min/avg/max = 10/177.250/345ms"));
    }

    /**
     * Builds an ICMP echo reply packet for the given identifier/sequence.
     */
    private SocketBuffer reply(int id, int seq) throws Exception {
        SocketBuffer skbuf = new SocketBuffer();
        skbuf.setTransportLayerHeader(new ICMPEchoHeader(id, seq));
        skbuf.setNetworkLayerHeader(new IPv4Header(0, 64, IPv4Constants.IPPROTO_ICMP,
            new IPv4Address("127.0.0.1"), 8));
        return skbuf;
    }
}
