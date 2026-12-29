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

package org.jnode.net.arp;

import java.lang.reflect.Method;

import org.jnode.driver.Device;
import org.jnode.driver.net.NetDeviceAPI;
import org.jnode.driver.net.NetDeviceListener;
import org.jnode.net.HardwareAddress;
import org.jnode.net.ProtocolAddress;
import org.jnode.net.ProtocolAddressInfo;
import org.jnode.net.SocketBuffer;
import org.jnode.net.ethernet.EthernetAddress;
import org.jnode.net.ethernet.EthernetConstants;
import org.jnode.net.ipv4.IPv4Address;
import org.jnode.vm.objects.Counter;
import org.jnode.vm.objects.Statistic;
import org.jnode.vm.objects.Statistics;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ARPNetworkLayerTest {

    @Test
    public void requestIncrementsArpreqAndOpackets() throws Exception {
        final ARPNetworkLayer layer = new ARPNetworkLayer();
        final RecordingNetDeviceAPI api = new RecordingNetDeviceAPI();
        final Device device = new Device(null, "test0");
        device.registerAPI(NetDeviceAPI.class, api);

        final int arpreqBefore = counterValue(layer.getStatistics(), "arpreq");
        final int opacketsBefore = counterValue(layer.getStatistics(), "opackets");

        request(layer, device);
        request(layer, device);

        assertEquals(2, api.transmitCount);
        assertEquals(EthernetConstants.ETH_P_ARP, api.lastPacket.getProtocolID());
        assertEquals(arpreqBefore + 2, counterValue(layer.getStatistics(), "arpreq"));
        assertEquals(opacketsBefore + 2, counterValue(layer.getStatistics(), "opackets"));
    }

    private static void request(ARPNetworkLayer layer, Device device) throws Exception {
        final Method request = ARPNetworkLayer.class.getDeclaredMethod("request",
                ProtocolAddress.class, ProtocolAddress.class, Device.class);
        request.setAccessible(true);
        request.invoke(layer, new IPv4Address("192.168.0.1"), new IPv4Address("192.168.0.2"), device);
    }

    private static int counterValue(Statistics statistics, String name) {
        for (Statistic statistic : statistics.getStatistics()) {
            if (name.equals(statistic.getName())) {
                return ((Counter) statistic).get();
            }
        }
        fail("No counter named " + name);
        return -1;
    }

    private static class RecordingNetDeviceAPI implements NetDeviceAPI {

        private final HardwareAddress address = new EthernetAddress("00-11-22-33-44-55");

        int transmitCount;
        SocketBuffer lastPacket;

        public HardwareAddress getAddress() {
            return address;
        }

        public int getMTU() {
            return 1500;
        }

        public void transmit(SocketBuffer packet, HardwareAddress destination) {
            transmitCount++;
            lastPacket = packet;
        }

        public ProtocolAddressInfo getProtocolAddressInfo(int protocolID) {
            return null;
        }

        public void setProtocolAddressInfo(int protocolID, ProtocolAddressInfo addressInfo) {
        }

        public void addEventListener(NetDeviceListener listener) {
        }

        public void removeEventListener(NetDeviceListener listener) {
        }
    }
}
