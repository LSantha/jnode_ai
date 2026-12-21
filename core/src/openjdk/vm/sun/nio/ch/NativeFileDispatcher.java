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
import java.nio.ByteBuffer;

import org.jnode.java.io.VMFileHandle;

/**
 * JNode native replacement for the base {@link FileDispatcher} (Native* pattern).
 * <p>
 * The I/O goes through {@link VMFileHandle}; the address/length pairs passed by
 * {@code IOUtil} are direct buffer memory, so each call copies between that
 * memory and a temporary byte array around the handle operation.
 * <p>
 * The vectored variants are not implemented; {@code IOUtil.iovMax()} returns 1
 * in JNode, which makes {@code IOUtil} use the scalar variants only.
 */
class NativeFileDispatcher {

    static int read0(FileDescriptor fd, long address, int len) throws IOException {
        final NativeNet.SocketState socketState = NativeNet.getSocket(fd);
        if ((socketState != null) && (socketState.getSocket() != null)) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            final int n = socketState.getSocket().getInputStream().read(data);
            if (n > 0) {
                NativeIO.writeMemory(data, 0, address, n);
            }
            return n;
        }
        final VMFileHandle handle = NativeIO.getHandle(fd);
        if (len == 0) {
            return 0;
        }
        final byte[] data = new byte[len];
        final int n = handle.read(ByteBuffer.wrap(data));
        if (n > 0) {
            NativeIO.writeMemory(data, 0, address, n);
        }
        return n;
    }

    static int pread0(FileDescriptor fd, long address, int len, long position)
        throws IOException {
        final VMFileHandle handle = NativeIO.getHandle(fd);
        final long saved = handle.getPosition();
        try {
            handle.setPosition(position);
            return read0(fd, address, len);
        } finally {
            handle.setPosition(saved);
        }
    }

    static long readv0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored reads are not supported");
    }

    static int write0(FileDescriptor fd, long address, int len) throws IOException {
        final NativeNet.SocketState socketState = NativeNet.getSocket(fd);
        if ((socketState != null) && (socketState.getSocket() != null)) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            NativeIO.readMemory(address, data, 0, len);
            socketState.getSocket().getOutputStream().write(data);
            return len;
        }
        final VMFileHandle handle = NativeIO.getHandle(fd);
        if (len == 0) {
            return 0;
        }
        final byte[] data = new byte[len];
        NativeIO.readMemory(address, data, 0, len);
        handle.write(ByteBuffer.wrap(data));
        return len;
    }

    static int pwrite0(FileDescriptor fd, long address, int len, long position)
        throws IOException {
        final VMFileHandle handle = NativeIO.getHandle(fd);
        final long saved = handle.getPosition();
        try {
            handle.setPosition(position);
            return write0(fd, address, len);
        } finally {
            handle.setPosition(saved);
        }
    }

    static long writev0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored writes are not supported");
    }

    static void close0(FileDescriptor fd) throws IOException {
        if (NativeNet.getSocket(fd) != null) {
            NativeNet.close(fd);
            return;
        }
        final VMFileHandle handle = NativeIO.getHandle(fd);
        if (!handle.isClosed()) {
            handle.close();
        }
    }

    static void preClose0(FileDescriptor fd) throws IOException {
        // nothing to do
    }

    static void closeIntFD(int fd) throws IOException {
        // JNode has no int file descriptors
    }

    static void init() {
        // no JNI ids to initialize
    }
}
