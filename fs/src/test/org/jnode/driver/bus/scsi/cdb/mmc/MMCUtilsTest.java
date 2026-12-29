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

package org.jnode.driver.bus.scsi.cdb.mmc;

import org.jnode.driver.bus.scsi.CDB;
import org.jnode.driver.bus.scsi.SCSIDevice;
import org.jnode.driver.bus.scsi.SCSIException;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link MMCUtils} transfer-length validation.
 */
public class MMCUtilsTest {

    @Test
    public void testReadCapacityRejectsShortTransfer() throws Exception {
        final SCSIDevice dev = mock(SCSIDevice.class);
        when(dev.executeCommand(any(CDB.class), any(byte[].class), anyInt(), anyLong()))
            .thenReturn(Integer.valueOf(0));
        try {
            MMCUtils.readCapacity(dev);
            fail("expected SCSIException for a short READ CAPACITY transfer");
        } catch (SCSIException expected) {
            assertEquals("Short READ CAPACITY transfer: 0 of 8 bytes",
                expected.getMessage());
        }
    }

    @Test
    public void testReadCapacityAcceptsFullTransfer() throws Exception {
        final SCSIDevice dev = mock(SCSIDevice.class);
        when(dev.executeCommand(any(CDB.class), any(byte[].class), anyInt(), anyLong()))
            .thenAnswer(new org.mockito.stubbing.Answer<Object>() {
                public Object answer(org.mockito.invocation.InvocationOnMock invocation) {
                    final byte[] data = (byte[]) invocation.getArguments()[1];
                    data[7] = 0;
                    data[6] = 8;
                    data[5] = 0;
                    data[4] = 0;
                    return Integer.valueOf(CapacityData.DEFAULT_LENGTH);
                }
            });
        final CapacityData capacity = MMCUtils.readCapacity(dev);
        assertEquals(2048, capacity.getBlockLength());
    }

    @Test
    public void testReadDataReturnsTransferredCount() throws Exception {
        final SCSIDevice dev = mock(SCSIDevice.class);
        when(dev.executeCommand(any(CDB.class), any(byte[].class), anyInt(), anyLong()))
            .thenReturn(Integer.valueOf(1234));
        final int transferred = MMCUtils.readData(dev, 16, 1, new byte[2048], 0);
        assertEquals(1234, transferred);
    }
}
