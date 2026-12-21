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
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package sun.nio.ch;

import java.io.FileDescriptor;
import java.io.IOException;
import java.net.Socket;

/**
 * JNode native replacement for {@link SocketChannelImpl} (Native* pattern).
 * The operations delegate to the {@link Socket} held by {@link NativeNet}.
 */
class NativeSocketChannelImpl {

    private static final int SHUT_RD = 0;
    private static final int SHUT_WR = 1;

    private static int checkConnect(FileDescriptor fd, boolean block, boolean ready)
        throws IOException {
        final NativeNet.SocketState state = NativeNet.getSocket(fd);
        final Socket socket = (state != null) ? state.getSocket() : null;
        // a blocking java.net connect has already completed
        return ((socket != null) && socket.isConnected()) ? 1 : 0;
    }

    private static void shutdown(FileDescriptor fd, int how) throws IOException {
        final NativeNet.SocketState state = NativeNet.getSocket(fd);
        final Socket socket = (state != null) ? state.getSocket() : null;
        if (socket == null) {
            throw new IOException("Socket not initialized");
        }
        if (how == SHUT_RD) {
            socket.shutdownInput();
        } else if (how == SHUT_WR) {
            socket.shutdownOutput();
        } else {
            socket.close();
        }
    }

    private static int sendOutOfBandData(FileDescriptor fd, byte data)
        throws IOException {
        final NativeNet.SocketState state = NativeNet.getSocket(fd);
        final Socket socket = (state != null) ? state.getSocket() : null;
        if (socket == null) {
            throw new IOException("Socket not initialized");
        }
        socket.sendUrgentData(data & 0xFF);
        return 1;
    }
}
