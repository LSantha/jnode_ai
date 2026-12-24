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
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketOptions;
import java.net.SocketTimeoutException;

/**
 * JNode native replacement for the socket operations of {@link Net}
 * (Native* pattern).
 * <p>
 * JNode has no raw socket file descriptors. A descriptor value (see
 * {@link FdValues#get}) is mapped to a {@link SocketState} holding the
 * java.net objects, and the operations delegate to java.net, which is the
 * working socket stack on JNode (org.jnode.net's SocketImpl implementations).
 * <p>
 * The socket objects are created lazily: bind/listen create the server socket,
 * connect creates the client socket, so the same descriptor can serve the
 * SocketChannel and ServerSocketChannel paths. The state itself lives in
 * {@link SocketStates}.
 * <p>
 * The bodies are deliberately self contained (no calls to other methods of
 * this class): a transplanted native body cannot call a method of the class it
 * is transplanted from.
 */
class NativeNet {

    // Linux IPPROTO_IP / IP_MULTICAST_TTL option number (JDK 8's
    // SocketOptionRegistry no longer exposes it as an int constant).
    private static final int IP_MULTICAST_TTL = 33;

    /**
     * The java.net objects behind one descriptor.
     */
    static final class SocketState {
        Socket socket;
        ServerSocket server;
        DatagramSocket datagram;
        InetAddress bindAddress;
        int bindPort = -1;
        int timeout;
        Socket pendingAccept;
        DatagramPacket pendingDatagram;
    }

    private NativeNet() {
    }

    /**
     * Gets the socket state of a descriptor, creating it when needed.
     *
     * @param fd the descriptor
     * @return the state
     */
    static SocketState state(FileDescriptor fd) {
        final int id = FdValues.get(fd);
        synchronized (SocketStates.STATES) {
            SocketState state = SocketStates.STATES.get(id);
            if (state == null) {
                state = new SocketState();
                SocketStates.STATES.put(id, state);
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
        final int id = FdValues.get(fd);
        synchronized (SocketStates.STATES) {
            return SocketStates.STATES.get(id);
        }
    }

    /**
     * Gets the socket state for a descriptor value.
     *
     * @param id the descriptor value
     * @return the state or null
     */
    static SocketState getSocket(int id) {
        synchronized (SocketStates.STATES) {
            return SocketStates.STATES.get(id);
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
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.remove(FdValues.get(fd));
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

    /**
     * Receives one datagram packet, using a packet stashed by the poll
     * readiness probe when there is one.
     *
     * @param state the socket state
     * @param length the buffer length for a fresh packet
     * @param nonBlocking whether a timeout returns null instead of blocking
     * @return the packet, or null on a non-blocking timeout
     * @throws IOException on receive errors
     */
    static DatagramPacket receivePacket(SocketState state, int length,
                                        boolean nonBlocking) throws IOException {
        DatagramPacket pending = state.pendingDatagram;
        if (pending != null) {
            state.pendingDatagram = null;
            return pending;
        }
        final DatagramSocket datagram = state.datagram;
        if ((datagram != null) && !datagram.isBound()) {
            final InetAddress addr = state.bindAddress;
            final int port = state.bindPort < 0 ? 0 : state.bindPort;
            datagram.bind((addr == null) ? new InetSocketAddress(port)
                : new InetSocketAddress(addr, port));
        }
        final DatagramPacket packet = new DatagramPacket(new byte[length], length);
        if (!nonBlocking) {
            datagram.receive(packet);
            return packet;
        }
        final int oldTimeout = datagram.getSoTimeout();
        try {
            datagram.setSoTimeout(1);
            datagram.receive(packet);
            return packet;
        } catch (SocketTimeoutException ex) {
            return null;
        } finally {
            datagram.setSoTimeout(oldTimeout);
        }
    }

    // ---- Net natives -------------------------------------------------------

    private static boolean isIPv6Available0() {
        return false;
    }

    private static boolean canIPv6SocketJoinIPv4Group0() {
        return false;
    }

    private static boolean canJoin6WithIPv4Group0() {
        return false;
    }

    private static int socket0(boolean preferIPv6, boolean stream, boolean reuse)
        throws IOException {
        synchronized (SocketStates.STATES) {
            final int id = SocketStates.nextId++;
            final SocketState state = new SocketState();
            if (reuse) {
                // serverSocket() is the only caller with reuse set
                state.server = new ServerSocket();
            } else if (stream) {
                state.socket = new Socket();
            } else {
                // a datagram socket, created unbound like a raw socket
                state.datagram = new DatagramSocket((SocketAddress) null);
            }
            SocketStates.STATES.put(id, state);
            return id;
        }
    }

    private static void bind0(boolean preferIPv6, FileDescriptor fd, InetAddress addr,
                              int port) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state == null) {
            throw new IOException("Socket not initialized");
        }
        state.bindAddress = addr;
        state.bindPort = port;
        if (state.server != null) {
            if (!state.server.isBound()) {
                state.server.bind(new InetSocketAddress(addr, port));
            }
        } else if (state.datagram != null) {
            if (!state.datagram.isBound()) {
                state.datagram.bind(new InetSocketAddress(addr, port));
            }
        } else if (state.socket != null) {
            state.socket.bind(new InetSocketAddress(addr, port));
        }
    }

    private static void listen(FileDescriptor fd, int backlog) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if ((state != null) && (state.server != null) && !state.server.isBound()) {
            final InetAddress addr = state.bindAddress;
            final int port = state.bindPort < 0 ? 0 : state.bindPort;
            state.server.bind((addr == null) ? new InetSocketAddress(port)
                : new InetSocketAddress(addr, port), backlog);
        }
    }

    private static int connect0(boolean preferIPv6, FileDescriptor fd,
                                InetAddress remote, int remotePort) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state == null) {
            throw new IOException("Socket not initialized");
        }
        if (state.datagram != null) {
            if (!state.datagram.isBound()) {
                final InetAddress addr = state.bindAddress;
                final int port = state.bindPort < 0 ? 0 : state.bindPort;
                state.datagram.bind((addr == null) ? new InetSocketAddress(port)
                    : new InetSocketAddress(addr, port));
            }
            state.datagram.connect(remote, remotePort);
            return 1;
        }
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

    private static void shutdown(FileDescriptor fd, int how) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        final Socket socket = (state != null) ? state.socket : null;
        if (socket == null) {
            throw new IOException("Socket not initialized");
        }
        if (how == 0) {
            socket.shutdownInput();
        } else if (how == 1) {
            socket.shutdownOutput();
        } else {
            socket.close();
        }
    }

    private static int localPort(FileDescriptor fd) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        int port = -1;
        if (state != null) {
            if (state.server != null) {
                port = state.server.getLocalPort();
            } else if (state.datagram != null) {
                port = state.datagram.getLocalPort();
            } else if (state.socket != null) {
                port = state.socket.getLocalPort();
            }
        }
        // unbound sockets report -1 from java.net, getsockname reports 0
        return (port < 0) ? 0 : port;
    }

    private static InetAddress localInetAddress(FileDescriptor fd) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state != null) {
            if (state.server != null) {
                return state.server.getInetAddress();
            }
            if (state.datagram != null) {
                return state.datagram.getLocalAddress();
            }
            if (state.socket != null) {
                return state.socket.getLocalAddress();
            }
        }
        return null;
    }

    private static int remotePort(FileDescriptor fd) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state != null) {
            if (state.datagram != null) {
                return state.datagram.getPort();
            }
            if (state.socket != null) {
                return state.socket.getPort();
            }
        }
        return 0;
    }

    private static InetAddress remoteInetAddress(FileDescriptor fd) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state != null) {
            if (state.datagram != null) {
                return state.datagram.getInetAddress();
            }
            if (state.socket != null) {
                return state.socket.getInetAddress();
            }
        }
        return null;
    }

    private static int getIntOption0(FileDescriptor fd, boolean mayNeedConversion,
                                     int level, int opt) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state == null) {
            return 0;
        }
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
                if (datagram != null) {
                    return datagram.getReuseAddress() ? 1 : 0;
                }
                return (socket != null) && socket.getReuseAddress() ? 1 : 0;
            case SocketOptions.SO_RCVBUF:
                if (server != null) {
                    return server.getReceiveBufferSize();
                }
                if (datagram != null) {
                    return datagram.getReceiveBufferSize();
                }
                return (socket != null) ? socket.getReceiveBufferSize() : 0;
            case SocketOptions.SO_SNDBUF:
                if (datagram != null) {
                    return datagram.getSendBufferSize();
                }
                return (socket != null) ? socket.getSendBufferSize() : 0;
            case SocketOptions.SO_BROADCAST:
                return (datagram != null) && datagram.getBroadcast() ? 1 : 0;
            case SocketOptions.SO_OOBINLINE:
                return (socket != null) && socket.getOOBInline() ? 1 : 0;
            case IP_MULTICAST_TTL:
                // java.net.DatagramSocket does not expose the TTL here, and
                // multicast is not supported on JNode
                throw new SocketException("Option " + opt + " not supported");
            default:
                throw new SocketException("Option " + opt + " not supported");
        }
    }

    private static void setIntOption0(FileDescriptor fd, boolean mayNeedConversion,
                                      int level, int opt, int arg) throws IOException {
        final int id = FdValues.get(fd);
        final SocketState state;
        synchronized (SocketStates.STATES) {
            state = SocketStates.STATES.get(id);
        }
        if (state == null) {
            return;
        }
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
                if (datagram != null) {
                    datagram.setSoTimeout(arg);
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
                if (datagram != null) {
                    datagram.setReuseAddress(arg != 0);
                }
                if (socket != null) {
                    socket.setReuseAddress(arg != 0);
                }
                return;
            case SocketOptions.SO_RCVBUF:
                if (server != null) {
                    server.setReceiveBufferSize(arg);
                }
                if (datagram != null) {
                    datagram.setReceiveBufferSize(arg);
                }
                if (socket != null) {
                    socket.setReceiveBufferSize(arg);
                }
                return;
            case SocketOptions.SO_SNDBUF:
                if (datagram != null) {
                    datagram.setSendBufferSize(arg);
                }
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
            case IP_MULTICAST_TTL:
                // see getIntOption0: multicast is not supported on JNode
                throw new SocketException("Option " + opt + " not supported");
            default:
                throw new SocketException("Option " + opt + " not supported");
        }
    }

    private static int joinOrDrop4(boolean join, FileDescriptor fd, int group,
                                   int interf, int source) throws IOException {
        throw new SocketException("Multicast is not supported");
    }

    private static int blockOrUnblock4(boolean block, FileDescriptor fd, int group,
                                      int interf, int source) throws IOException {
        // sockets are always blocking on JNode
        return 1;
    }

    private static int joinOrDrop6(boolean join, FileDescriptor fd, byte[] group,
                                   int index, byte[] source) throws IOException {
        throw new SocketException("Multicast is not supported");
    }

    private static int blockOrUnblock6(boolean block, FileDescriptor fd, byte[] group,
                                       int index, byte[] source) throws IOException {
        // sockets are always blocking on JNode
        return 1;
    }

    private static void setInterface4(FileDescriptor fd, int interf) throws IOException {
        throw new SocketException("Multicast interface is not supported");
    }

    private static int getInterface4(FileDescriptor fd) throws IOException {
        throw new SocketException("Multicast interface is not supported");
    }

    private static void setInterface6(FileDescriptor fd, int index) throws IOException {
        throw new SocketException("Multicast interface is not supported");
    }

    private static int getInterface6(FileDescriptor fd) throws IOException {
        throw new SocketException("Multicast interface is not supported");
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
