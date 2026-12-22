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

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

import sun.misc.Unsafe;

/**
 * JNode native replacement for {@link PollArrayWrapper} (Native* pattern).
 * <p>
 * The poll array is a block of native memory holding {@code struct pollfd}
 * entries ({@code int fd; short events; short revents;}). There is no kernel
 * poll here: the descriptors are the synthetic values of {@link NativeIOUtil}
 * mapped to the java.net objects of {@link NativeNet}, and readiness is
 * derived from them, so a blocking poll is a polling loop with a short sleep.
 * <p>
 * Accept readiness is found by an accept with a 1 ms timeout; the accepted
 * connection is kept in the socket state for {@code accept0}.
 */
class NativePollArrayWrapper {

    private static final short POLLIN = 0x0001;
    private static final short POLLOUT = 0x0004;
    private static final short POLLERR = 0x0008;
    private static final short POLLHUP = 0x0010;

    private static final int SIZE_POLLFD = 8;

    private static int poll0(PollArrayWrapper wrapper, long pollAddress, int numfds,
                             long timeout) throws IOException {
        final Unsafe unsafe = Unsafe.getUnsafe();
        final long start = System.currentTimeMillis();
        while (true) {
            int count = 0;
            for (int i = 0; i < numfds; i++) {
                final long entry = pollAddress + (i * SIZE_POLLFD);
                final int fd = unsafe.getInt(entry);
                final short events = unsafe.getShort(entry + 4);
                // The readiness computation is inlined here on purpose: a
                // same-class helper call from a transplanted native body
                // does not resolve on JNode (it faults before entering).
                short revents = 0;
                final PipeState.WakeupPipe pipe = PipeState.getPipe(fd);
                if (pipe != null) {
                    if (((events & POLLIN) != 0) && pipe.readable()) {
                        revents = POLLIN;
                    }
                } else {
                    final NativeNet.SocketState state = NativeNet.getSocket(fd);
                    if (state != null) {
                        final Socket socket = state.socket;
                        final ServerSocket server = state.server;
                        final DatagramSocket datagram = state.datagram;
                        if (socket != null) {
                            if (socket.isClosed()) {
                                revents = POLLHUP;
                            } else {
                                if ((events & POLLIN) != 0) {
                                    try {
                                        if (socket.getInputStream().available() > 0) {
                                            revents |= POLLIN;
                                        }
                                    } catch (IOException ex) {
                                        revents |= POLLERR;
                                    }
                                }
                                if (((events & POLLOUT) != 0) && socket.isConnected()) {
                                    revents |= POLLOUT;
                                }
                            }
                        } else if (server != null) {
                            if (server.isClosed()) {
                                revents = POLLHUP;
                            } else if ((events & POLLIN) != 0) {
                                Socket pending = state.pendingAccept;
                                if (pending == null) {
                                    try {
                                        final int oldTimeout = server.getSoTimeout();
                                        try {
                                            server.setSoTimeout(1);
                                            pending = server.accept();
                                        } finally {
                                            server.setSoTimeout(oldTimeout);
                                        }
                                    } catch (SocketTimeoutException ex) {
                                        // no pending connection
                                    } catch (IOException ex) {
                                        revents |= POLLERR;
                                    }
                                    if (pending != null) {
                                        state.pendingAccept = pending;
                                    }
                                }
                                if (pending != null) {
                                    revents |= POLLIN;
                                }
                            }
                        } else if (datagram != null) {
                            if (datagram.isClosed()) {
                                revents = POLLHUP;
                            } else {
                                if ((events & POLLIN) != 0) {
                                    DatagramPacket pending = state.pendingDatagram;
                                    if ((pending == null) && datagram.isBound()) {
                                        try {
                                            final int oldTimeout = datagram.getSoTimeout();
                                            try {
                                                datagram.setSoTimeout(1);
                                                final DatagramPacket received =
                                                    new DatagramPacket(new byte[65535], 65535);
                                                datagram.receive(received);
                                                // only a received packet is stashed: a
                                                // timeout leaves it without a sender
                                                pending = received;
                                            } finally {
                                                datagram.setSoTimeout(oldTimeout);
                                            }
                                        } catch (SocketTimeoutException ex) {
                                            // no pending datagram
                                        } catch (IOException ex) {
                                            revents |= POLLERR;
                                        }
                                        if (pending != null) {
                                            state.pendingDatagram = pending;
                                        }
                                    }
                                    if (pending != null) {
                                        revents |= POLLIN;
                                    }
                                }
                                if ((events & POLLOUT) != 0) {
                                    revents |= POLLOUT;
                                }
                            }
                        }
                    }
                }
                unsafe.putShort(pollAddress + (i * SIZE_POLLFD) + 6, revents);
                if (revents != 0) {
                    count++;
                }
            }
            if ((count > 0) || (timeout == 0)) {
                return count;
            }
            if ((timeout > 0) && ((System.currentTimeMillis() - start) >= timeout)) {
                return 0;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                return 0;
            }
        }
    }

    private static void interrupt(int fd) {
        final PipeState.WakeupPipe pipe = PipeState.getPipe(fd);
        if (pipe != null) {
            pipe.signal();
        }
    }
}
