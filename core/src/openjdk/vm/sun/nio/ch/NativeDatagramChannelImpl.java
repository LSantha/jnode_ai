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
import java.lang.reflect.Field;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

import sun.misc.Unsafe;

/**
 * JNode native replacement for {@link DatagramChannelImpl} (Native* pattern).
 * <p>
 * The datagrams go through the {@link DatagramSocket} held by
 * {@link NativeNet}; the sender of a received packet is stored in the
 * channel's {@code sender} field, exactly as the JNI implementation does.
 */
class NativeDatagramChannelImpl {

    private static final int UNAVAILABLE = -2;

    private static void disconnect0(FileDescriptor fd) throws IOException {
        final int id = FdValues.get(fd);
        final NativeNet.SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if ((state != null) && (state.datagram != null)) {
            state.datagram.disconnect();
        }
    }

    private static int receive0(DatagramChannelImpl channel, FileDescriptor fd,
                                long address, int len, boolean connected)
        throws IOException {
        final int id = FdValues.get(fd);
        final NativeNet.SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if ((state == null) || (state.datagram == null)) {
            throw new IOException("Datagram socket not initialized");
        }
        if (len == 0) {
            return 0;
        }
        boolean nonBlocking = false;
        try {
            nonBlocking = !channel.isBlocking();
        } catch (Exception ex) {
            // a closed channel surfaces through the normal path below
        }
        final DatagramPacket packet = NativeNet.receivePacket(state, len, nonBlocking);
        if (packet == null) {
            return UNAVAILABLE;
        }
        final int n = Math.min(packet.getLength(), len);
        NativeIO.writeMemory(packet.getData(), packet.getOffset(), address, n);
        // Inlined sender store (a same-class helper call from a transplanted
        // native body does not resolve on JNode): the JNI receive0 sets the
        // channel's sender field the same way.
        try {
            final Field field = DatagramChannelImpl.class.getDeclaredField("sender");
            final Unsafe unsafe = Unsafe.getUnsafe();
            unsafe.putObject(channel, unsafe.objectFieldOffset(field),
                             packet.getSocketAddress());
        } catch (Exception ex) {
            throw new InternalError(ex);
        }
        return n;
    }

    private static int send0(DatagramChannelImpl channel, boolean preferIPv6,
                             FileDescriptor fd, long address, int len,
                             SocketAddress sa) throws IOException {
        final int id = FdValues.get(fd);
        final NativeNet.SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if ((state == null) || (state.datagram == null)) {
            throw new IOException("Datagram socket not initialized");
        }
        if (len == 0) {
            return 0;
        }
        if (!state.datagram.isBound()) {
            final InetAddress addr = state.bindAddress;
            final int port = state.bindPort < 0 ? 0 : state.bindPort;
            state.datagram.bind((addr == null) ? new InetSocketAddress(port)
                : new InetSocketAddress(addr, port));
        }
        final byte[] data = new byte[len];
        NativeIO.readMemory(address, data, 0, len);
        final DatagramPacket packet = (sa != null)
            ? new DatagramPacket(data, len, sa)
            : new DatagramPacket(data, len);
        state.datagram.send(packet);
        return len;
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
