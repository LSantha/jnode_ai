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

package org.jnode.net.ipv4.icmp;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.jnode.net.SocketBuffer;
import org.jnode.net.ipv4.IPv4Address;
import org.jnode.net.ipv4.IPv4Constants;
import org.jnode.net.ipv4.IPv4Header;
import org.jnode.net.ipv4.IPv4Protocol;
import org.jnode.net.ipv4.IPv4RoutingTable;
import org.jnode.net.ipv4.IPv4Service;
import org.jnode.util.QueueProcessorThread;
import org.jnode.vm.objects.Counter;
import org.jnode.vm.objects.Statistic;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class ICMPProtocolTest {

    private final List<ICMPProtocol> protocols = new ArrayList<ICMPProtocol>();

    @After
    public void stopReplyThreads() throws Exception {
        for (ICMPProtocol protocol : protocols) {
            final Field threadField = ICMPProtocol.class.getDeclaredField("replyRequestsThread");
            threadField.setAccessible(true);
            ((QueueProcessorThread) threadField.get(protocol)).stopProcessor();
        }
        protocols.clear();
    }

    @Test
    public void sendIncrementsOpacketsAndTransmits() throws Exception {
        final RecordingIPv4Service service = new RecordingIPv4Service();
        final ICMPProtocol protocol = newProtocol(service);
        assertEquals(0, counterValue(protocol, "opackets"));

        final SocketBuffer packet = newPacket();
        final ICMPEchoHeader header = new ICMPEchoHeader(0, 1);
        protocol.send(newIpHeader(), header, packet);

        assertEquals(1, counterValue(protocol, "opackets"));
        assertEquals(1, service.transmitCount);
        assertSame(packet, service.lastBuffer);
        assertEquals(72, packet.getSize());
        assertSame(header, packet.getTransportLayerHeader());
    }

    @Test
    public void sendIncrementsOpacketsForEveryPacket() throws Exception {
        final RecordingIPv4Service service = new RecordingIPv4Service();
        final ICMPProtocol protocol = newProtocol(service);

        protocol.send(newIpHeader(), new ICMPEchoHeader(0, 1), newPacket());
        protocol.send(newIpHeader(), new ICMPEchoHeader(0, 2), newPacket());

        assertEquals(2, counterValue(protocol, "opackets"));
        assertEquals(2, service.transmitCount);
    }

    private ICMPProtocol newProtocol(IPv4Service service) {
        final ICMPProtocol protocol = new ICMPProtocol(service);
        protocols.add(protocol);
        return protocol;
    }

    private static SocketBuffer newPacket() {
        final SocketBuffer packet = new SocketBuffer();
        packet.insert(64);
        return packet;
    }

    private static IPv4Header newIpHeader() throws Exception {
        return new IPv4Header(0, 255, IPv4Constants.IPPROTO_ICMP, new IPv4Address("10.0.2.2"), 8);
    }

    private static int counterValue(ICMPProtocol protocol, String name) {
        for (Statistic statistic : protocol.getStatistics().getStatistics()) {
            if (name.equals(statistic.getName())) {
                return ((Counter) statistic).get();
            }
        }
        fail("No counter named " + name);
        return -1;
    }

    private static class RecordingIPv4Service implements IPv4Service {

        int transmitCount;
        SocketBuffer lastBuffer;

        public IPv4RoutingTable getRoutingTable() {
            return null;
        }

        public void transmit(IPv4Header hdr, SocketBuffer skbuf) {
            transmitCount++;
            lastBuffer = skbuf;
        }

        public IPv4Protocol getProtocol(int protocolID) {
            return null;
        }
    }
}
