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
 
package org.jnode.net;

import org.jnode.driver.net.lance.TxDescriptorRingTest;
import org.jnode.net.arp.ARPHeaderTest;
import org.jnode.net.arp.ARPNetworkLayerTest;
import org.jnode.net.ethernet.EthernetAddressTest;
import org.jnode.net.ipv4.IPv4AddressTest;
import org.jnode.net.ipv4.IPv4RoutingTableTest;
import org.jnode.net.ipv4.bootp.BOOTPSubnetMaskTest;
import org.jnode.net.ipv4.config.impl.IfconfigTest;
import org.jnode.net.ipv4.config.impl.RouteTest;
import org.jnode.net.ipv4.icmp.ICMPProtocolTest;
import org.jnode.net.ipv4.icmp.ICMPTypeTest;
import org.jnode.net.ipv4.tcp.TCPInChannelTest;
import org.jnode.net.ipv4.tcp.TCPOutChannelTest;
import org.jnode.net.ipv4.util.ResolverImplTest;
import org.jnode.net.syntax.IPv4NetworkArgumentTest;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;

@RunWith(Suite.class)
@Suite.SuiteClasses({SocketBufferTest.class, //
    TCPInChannelTest.class, //
    TCPOutChannelTest.class, //
    ICMPProtocolTest.class, //
    ICMPTypeTest.class, //
    ARPNetworkLayerTest.class, //
    IPv4AddressTest.class, //
    IPv4RoutingTableTest.class, //
    BOOTPSubnetMaskTest.class, //
    ResolverImplTest.class, //
    ARPHeaderTest.class, //
    EthernetAddressTest.class, //
    TxDescriptorRingTest.class, //
    IfconfigTest.class, //
    RouteTest.class, //
    IPv4NetworkArgumentTest.class })
public class AllTests {
}
