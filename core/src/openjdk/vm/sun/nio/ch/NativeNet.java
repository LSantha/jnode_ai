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
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketOptions;
import java.util.HashMap;
import java.util.Map;

/**
 * JNode native replacement for the socket operations of {@link Net}
 * (Native* pattern).
 * <p>
 * JNode has no raw socket file descriptors. A descriptor value (see
 * {@link NativeIOUtil#fdVal}) is mapped to a {@link SocketState} holding the
 * java.net objects, and the operations delegate to java.net, which is the
 * working socket stack on JNode (org.jnode.net's SocketImpl implementations).
 * <p>
 * The socket objects are created lazily: bind/listen create the server socket,
 * connect creates the client socket, so the same descriptor can serve the
 * SocketChannel and ServerSocketChannel paths.
 */
class NativeNet {

    /**
     * The java.net objects behind one descriptor.
     */
    static final class SocketState {
        private boolean stream = true;
        private Socket socket;
        private ServerSocket server;
        private DatagramSocket datagram;
        private InetAddress bindAddress;
        private int bindPort = -1;
        private int timeout;
        private Socket pendingAccept;

        Socket getSocket() {
            return socket;
        }

        void setSocket(Socket socket) {
            this.socket = socket;
        }

        Socket getPendingAccept() {
            return pendingAccept;
        }

        void setPendingAccept(Socket pendingAccept) {
            this.pendingAccept = pendingAccept;
        }

        ServerSocket getServer() {
            return server;
        }

        DatagramSocket getDatagram() {
            return datagram;
        }
    }

    private static final Map<Integer, SocketState> STATES =
        new HashMap<Integer, SocketState>();
    private static int nextId = 1;

    private NativeNet() {
    }

    /**
     * Gets the socket state of a descriptor, creating it when needed.
     *
     * @param fd the descriptor
     * @return the state
     */
    static SocketState state(FileDescriptor fd) {
        final int id = NativeIOUtil.fdVal(fd);
        synchronized (STATES) {
            SocketState state = STATES.get(id);
            if (state == null) {
                state = new SocketState();
                STATES.put(id, state);
            }
            return state;
        }
    }

    /**
     * Gets the socket state of a descriptor if one exists.
     *
     * @param fd the descriptor
     * @return the state or null
     */
    static SocketState getSocket(FileDescriptor fd) {
        final int id = NativeIOUtil.fdVal(fd);
        synchronized (STATES) {
            return STATES.get(id);
        }
    }

    /**
     * Gets the socket state for a descriptor value.
     *
     * @param id the descriptor value
     * @return the state or null
     */
    static SocketState getSocket(int id) {
        synchronized (STATES) {
            return STATES.get(id);
        }
    }

    /**
     * Removes the state of a descriptor, closing its socket objects.
     *
     * @param fd the descriptor
     * @throws IOException on close errors
     */
    static void close(FileDescriptor fd) throws IOException {
        final SocketState state;
        synchronized (STATES) {
            state = STATES.remove(NativeIOUtil.fdVal(fd));
        }
        if (state != null) {
            final IOException failure;
            try {
                if (state.socket != null) {
                    state.socket.close();
                }
                if (state.server != null) {
                    state.server.close();
                }
                if (state.datagram != null) {
                    state.datagram.close();
                }
                return;
            } catch (IOException ex) {
                failure = ex;
            }
            throw failure;
        }
    }

    // ---- Net natives -------------------------------------------------------

    private static int socket0(boolean stream, boolean reuse) throws IOException {
        synchronized (STATES) {
            final int id = nextId++;
            final SocketState state = new SocketState();
            state.stream = stream;
            if (reuse) {
                // serverSocket() is the only caller with reuse set
                state.server = new ServerSocket();
            } else {
                state.socket = new Socket();
            }
            STATES.put(id, state);
            return id;
        }
    }

    private static void bind(FileDescriptor fd, InetAddress addr, int port)
        throws IOException {
        final SocketState state = state(fd);
        state.bindAddress = addr;
        state.bindPort = port;
        if (state.server != null) {
            state.server.bind(new InetSocketAddress(addr, port));
        } else if (state.socket != null) {
            state.socket.bind(new InetSocketAddress(addr, port));
        }
    }

    /**
     * Binds a server socket with the given backlog, used by
     * {@code ServerSocketChannelImpl.listen}.
     *
     * @param fd the descriptor
     * @param backlog the pending connection queue length
     * @throws IOException if the socket is not a server socket
     */
    static void bindServer(FileDescriptor fd, int backlog) throws IOException {
        final SocketState state = state(fd);
        if (state.server == null) {
            throw new IOException("Not a server socket");
        }
        if (!state.server.isBound()) {
            final InetSocketAddress address = (state.bindAddress == null)
                ? new InetSocketAddress(state.bindPort < 0 ? 0 : state.bindPort)
                : new InetSocketAddress(state.bindAddress, state.bindPort);
            state.server.bind(address, backlog);
        }
    }

    private static int connect(FileDescriptor fd, InetAddress remote, int remotePort,
                               int trafficClass) throws IOException {
        final SocketState state = state(fd);
        if (state.socket == null) {
            state.socket = new Socket();
        }
        if ((state.bindPort >= 0) && !state.socket.isBound()) {
            state.socket.bind(new InetSocketAddress(state.bindAddress, state.bindPort));
        }
        if (!state.socket.isConnected()) {
            state.socket.connect(new InetSocketAddress(remote, remotePort), state.timeout);
        }
        return 1;
    }

    private static int localPort(FileDescriptor fd) throws IOException {
        final SocketState state = state(fd);
        int port = -1;
        if (state.server != null) {
            port = state.server.getLocalPort();
        } else if (state.socket != null) {
            port = state.socket.getLocalPort();
        }
        // unbound sockets report -1 from java.net, getsockname reports 0
        return (port < 0) ? 0 : port;
    }

    private static InetAddress localInetAddress(FileDescriptor fd) throws IOException {
        final SocketState state = state(fd);
        if (state.server != null) {
            return state.server.getInetAddress();
        }
        if (state.socket != null) {
            return state.socket.getLocalAddress();
        }
        return null;
    }

    private static int getIntOption0(FileDescriptor fd, int opt) throws IOException {
        final SocketState state = state(fd);
        final Socket socket = state.socket;
        final ServerSocket server = state.server;
        final DatagramSocket datagram = state.datagram;
        switch (opt) {
            case SocketOptions.SO_TIMEOUT:
                return state.timeout;
            case SocketOptions.TCP_NODELAY:
                return (socket != null) && socket.getTcpNoDelay() ? 1 : 0;
            case SocketOptions.SO_KEEPALIVE:
                return (socket != null) && socket.getKeepAlive() ? 1 : 0;
            case SocketOptions.SO_LINGER:
                return (socket != null) ? socket.getSoLinger() : -1;
            case SocketOptions.SO_REUSEADDR:
                if (server != null) {
                    return server.getReuseAddress() ? 1 : 0;
                }
                return (socket != null) && socket.getReuseAddress() ? 1 : 0;
            case SocketOptions.SO_RCVBUF:
                if (server != null) {
                    return server.getReceiveBufferSize();
                }
                return (socket != null) ? socket.getReceiveBufferSize() : 0;
            case SocketOptions.SO_SNDBUF:
                return (socket != null) ? socket.getSendBufferSize() : 0;
            case SocketOptions.SO_BROADCAST:
                return (datagram != null) && datagram.getBroadcast() ? 1 : 0;
            case SocketOptions.SO_OOBINLINE:
                return (socket != null) && socket.getOOBInline() ? 1 : 0;
            default:
                throw new SocketException("Option " + opt + " not supported");
        }
    }

    private static void setIntOption0(FileDescriptor fd, int opt, int arg)
        throws IOException {
        final SocketState state = state(fd);
        final Socket socket = state.socket;
        final ServerSocket server = state.server;
        final DatagramSocket datagram = state.datagram;
        switch (opt) {
            case SocketOptions.SO_TIMEOUT:
                state.timeout = arg;
                if (socket != null) {
                    socket.setSoTimeout(arg);
                }
                if (server != null) {
                    server.setSoTimeout(arg);
                }
                return;
            case SocketOptions.TCP_NODELAY:
                if (socket != null) {
                    socket.setTcpNoDelay(arg != 0);
                }
                return;
            case SocketOptions.SO_KEEPALIVE:
                if (socket != null) {
                    socket.setKeepAlive(arg != 0);
                }
                return;
            case SocketOptions.SO_LINGER:
                if (socket != null) {
                    socket.setSoLinger(arg != -1, arg);
                }
                return;
            case SocketOptions.SO_REUSEADDR:
                if (server != null) {
                    server.setReuseAddress(arg != 0);
                }
                if (socket != null) {
                    socket.setReuseAddress(arg != 0);
                }
                return;
            case SocketOptions.SO_RCVBUF:
                if (server != null) {
                    server.setReceiveBufferSize(arg);
                }
                if (socket != null) {
                    socket.setReceiveBufferSize(arg);
                }
                return;
            case SocketOptions.SO_SNDBUF:
                if (socket != null) {
                    socket.setSendBufferSize(arg);
                }
                return;
            case SocketOptions.SO_BROADCAST:
                if (datagram != null) {
                    datagram.setBroadcast(arg != 0);
                }
                return;
            case SocketOptions.SO_OOBINLINE:
                if (socket != null) {
                    socket.setOOBInline(arg != 0);
                }
                return;
            default:
                throw new SocketException("Option " + opt + " not supported");
        }
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
