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
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package sun.nio.ch;

import java.io.FileDescriptor;
import java.io.IOException;
import java.net.DatagramPacket;

/**
 * JNode native replacement for {@link DatagramDispatcher} (Native* pattern).
 * <p>
 * Serves the connected read/write paths of {@link DatagramChannelImpl}
 * through the {@link java.net.DatagramSocket} held by {@link NativeNet}.
 * The vectored variants are not implemented; {@code IOUtil.iovMax()} returns
 * 1 in JNode, which makes {@code IOUtil} use the scalar variants only.
 */
class NativeDatagramDispatcher {

    private static int read0(FileDescriptor fd, long address, int len) throws IOException {
        final NativeNet.SocketState state = NativeNet.getSocket(fd);
        if ((state == null) || (state.datagram == null)) {
            throw new IOException("Datagram socket not initialized");
        }
        if (len == 0) {
            return 0;
        }
        final DatagramPacket packet = NativeNet.receivePacket(state, len, false);
        final int n = Math.min(packet.getLength(), len);
        NativeIO.writeMemory(packet.getData(), packet.getOffset(), address, n);
        return n;
    }

    private static long readv0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored reads are not supported");
    }

    private static int write0(FileDescriptor fd, long address, int len) throws IOException {
        final NativeNet.SocketState state = NativeNet.getSocket(fd);
        if ((state == null) || (state.datagram == null)) {
            throw new IOException("Datagram socket not initialized");
        }
        if (len == 0) {
            return 0;
        }
        final byte[] data = new byte[len];
        NativeIO.readMemory(address, data, 0, len);
        state.datagram.send(new DatagramPacket(data, len));
        return len;
    }

    private static long writev0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored writes are not supported");
    }
}
