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
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * JNode native replacement for {@link ServerSocketChannelImpl}
 * (Native* pattern). The operations delegate to the {@link ServerSocket}
 * held by {@link NativeNet}.
 */
class NativeServerSocketChannelImpl {

    private static int accept0(ServerSocketChannelImpl channel, FileDescriptor ssfd,
                               FileDescriptor newfd, InetSocketAddress[] isaa)
        throws IOException {
        final NativeNet.SocketState serverState = NativeNet.getSocket(ssfd);
        if ((serverState == null) || (serverState.server == null)) {
            throw new IOException("Server socket not initialized");
        }
        final Socket accepted;
        final Socket pending = serverState.pendingAccept;
        if (pending != null) {
            serverState.pendingAccept = null;
            accepted = pending;
        } else {
            accepted = serverState.server.accept();
        }
        // The JNI accept0 writes the new OS descriptor into newfd; JNode has
        // no raw descriptors, so a fresh synthetic id is assigned there and
        // the accepted socket registered under it.
        final int newId;
        synchronized (SocketStates.STATES) {
            newId = SocketStates.nextId++;
            final NativeNet.SocketState newState = new NativeNet.SocketState();
            newState.socket = accepted;
            SocketStates.STATES.put(newId, newState);
        }
        FdValues.set(newfd, newId);
        isaa[0] = (InetSocketAddress) accepted.getRemoteSocketAddress();
        return 1;
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
