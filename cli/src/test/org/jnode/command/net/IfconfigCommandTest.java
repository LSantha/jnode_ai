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

import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.jnode.driver.net.NetDeviceAPI;
import org.jnode.net.ProtocolAddressInfo;
import org.jnode.net.ethernet.EthernetConstants;
import org.jnode.net.ipv4.IPv4Address;
import org.jnode.net.ipv4.IPv4ProtocolAddressInfo;
import org.junit.Test;

/**
 * Host-side test for the confirmation wait of {@link IfconfigCommand}: the
 * post-set poll must keep polling the device API until the address becomes
 * visible instead of giving up after the first read.
 */
public class IfconfigCommandTest {

    /**
     * The address appears only after a few polls; the wait must keep
     * retrying until the deadline and then return the confirmed info.
     */
    @Test
    public void confirmWaitPollsUntilAddressVisible() throws Exception {
        IfconfigCommand cmd = new IfconfigCommand();
        IPv4Address ip = new IPv4Address("192.168.10.20");
        ProtocolAddressInfo info =
            new IPv4ProtocolAddressInfo(ip, new IPv4Address("255.255.255.0"));

        NetDeviceAPI api = mock(NetDeviceAPI.class);
        when(api.getProtocolAddressInfo(EthernetConstants.ETH_P_IP))
            .thenReturn(null, null, info);

        ProtocolAddressInfo result = cmd.waitForProtocolAddressInfo(api, ip);
        assertSame(info, result);
    }

    /**
     * The address is visible immediately; the wait returns without polling
     * in a loop for the whole deadline.
     */
    @Test(timeout = 5000)
    public void confirmWaitReturnsImmediatelyWhenVisible() throws Exception {
        IfconfigCommand cmd = new IfconfigCommand();
        IPv4Address ip = new IPv4Address("192.168.10.20");
        ProtocolAddressInfo info =
            new IPv4ProtocolAddressInfo(ip, new IPv4Address("255.255.255.0"));

        NetDeviceAPI api = mock(NetDeviceAPI.class);
        when(api.getProtocolAddressInfo(EthernetConstants.ETH_P_IP)).thenReturn(info);

        ProtocolAddressInfo result = cmd.waitForProtocolAddressInfo(api, ip);
        assertSame(info, result);
    }
}
