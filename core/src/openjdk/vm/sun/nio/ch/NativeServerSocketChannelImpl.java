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

    private static void listen(FileDescriptor fd, int backlog) throws IOException {
        NativeNet.bindServer(fd, backlog);
    }

    private static int accept0(ServerSocketChannelImpl channel, FileDescriptor ssfd,
                               FileDescriptor newfd, InetSocketAddress[] isaa)
        throws IOException {
        final NativeNet.SocketState serverState = NativeNet.getSocket(ssfd);
        if ((serverState == null) || (serverState.getServer() == null)) {
            throw new IOException("Server socket not initialized");
        }
        final Socket accepted;
        final Socket pending = serverState.getPendingAccept();
        if (pending != null) {
            serverState.setPendingAccept(null);
            accepted = pending;
        } else {
            accepted = serverState.getServer().accept();
        }
        NativeNet.state(newfd).setSocket(accepted);
        isaa[0] = (InetSocketAddress) accepted.getRemoteSocketAddress();
        return 1;
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
