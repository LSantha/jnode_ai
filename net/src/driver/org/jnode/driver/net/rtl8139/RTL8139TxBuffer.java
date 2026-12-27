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
 
package org.jnode.driver.net.rtl8139;

import org.jnode.net.SocketBuffer;
import org.jnode.net.ethernet.EthernetConstants;
import org.jnode.system.resource.MemoryResource;
import org.vmmagic.unboxed.Address;

/**
 * @author Martin Husted Hartvig
 */

public class RTL8139TxBuffer implements RTL8139Constants {

    private static final int DPD_SIZE = 16;

    private static final int FRAME_SIZE = EthernetConstants.ETH_FRAME_LEN;

    public static final int SIZE = (DPD_SIZE + FRAME_SIZE) + 16 /* alignment */;

    /**
     * DMA-visible buffer for the frame data.
     */
    private final MemoryResource mem;

    /**
     * Scratch buffer used to copy from SocketBuffer into DMA memory.
     */
    private final byte[] data;

    /**
     * Offset within mem of first DPD
     */
    private final int firstDPDOffset;

    /**
     * 32-bit address first DPD
     */
    private final Address firstDPDAddress;

    /**
     * Create a new instance backed by a slice of a DMA-visible MemoryResource.
     */
    public RTL8139TxBuffer(MemoryResource mem, int offset) {
        this.mem = mem;
        this.data = new byte[SIZE];
        this.firstDPDOffset = offset;
        this.firstDPDAddress = mem.getAddress().add(firstDPDOffset);
    }

    /**
     * Initialize this ring to its default (empty) state
     */
    public void initialize(SocketBuffer src) throws IllegalArgumentException {
        // Setup the DPD

        // Copy the data from the buffer
        final int len = src.getSize();
        if (len > FRAME_SIZE) {
            throw new IllegalArgumentException("Length must be <= ETH_FRAME_LEN");
        }

        // Copy into the DMA-visible MemoryResource (not the Java byte[] view).
        src.get(data, 0, 0, len);
        mem.setBytes(data, 0, firstDPDOffset, len);
    }

    /**
     * Gets the address of the first DPD in this buffer.
     */
    public Address getFirstDPDAddress() {
        return firstDPDAddress;
    }
}
