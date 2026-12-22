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
 * JNode native replacement for {@link FileDispatcherImpl} (Native* pattern).
 * <p>
 * The I/O goes through {@link VMFileHandle}; the address/length pairs passed by
 * {@code IOUtil} are direct buffer memory, so each call copies between that
 * memory and a temporary byte array around the handle operation.
 * <p>
 * The pipe and socket lookups are delegated to {@link NativeIOUtil} and
 * {@link NativeNet} instead of reading the descriptor value here: a helper
 * called from a transplanted native body must itself live in another class.
 * <p>
 * The vectored variants are not implemented; {@code IOUtil.iovMax()} returns 1
 * in JNode, which makes {@code IOUtil} use the scalar variants only.
 */
class NativeFileDispatcherImpl {

    private static int read0(FileDescriptor fd, long address, int len) throws IOException {
        // pipe read end (Pipe.open and the selector wakeup pipe)
        final PipeState.WakeupPipe pipe = PipeState.getReadPipe(fd);
        if (pipe != null) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            int n = 0;
            while (n == 0) {
                n = pipe.read(data, 0, len);
                if (n == 0) {
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException ex) {
                        throw new java.io.InterruptedIOException();
                    }
                }
            }
            NativeIO.writeMemory(data, 0, address, n);
            return n;
        }
        final NativeNet.SocketState socketState = NativeNet.getSocket(fd);
        if ((socketState != null) && (socketState.socket != null)) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            final int n = socketState.socket.getInputStream().read(data);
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

    private static int pread0(FileDescriptor fd, long address, int len, long position)
        throws IOException {
        // Inlined file read: a same-class helper call from a transplanted
        // native body does not resolve on JNode.
        final VMFileHandle handle = NativeIO.getHandle(fd);
        final long saved = handle.getPosition();
        try {
            handle.setPosition(position);
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            final int n = handle.read(ByteBuffer.wrap(data));
            if (n > 0) {
                NativeIO.writeMemory(data, 0, address, n);
            }
            return n;
        } finally {
            handle.setPosition(saved);
        }
    }

    private static long readv0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored reads are not supported");
    }

    private static int write0(FileDescriptor fd, long address, int len) throws IOException {
        // pipe write end (Pipe.open and the selector wakeup pipe)
        final PipeState.WakeupPipe pipe = PipeState.getWritePipe(fd);
        if (pipe != null) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            NativeIO.readMemory(address, data, 0, len);
            return pipe.write(data, 0, len);
        }
        final NativeNet.SocketState socketState = NativeNet.getSocket(fd);
        if ((socketState != null) && (socketState.socket != null)) {
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            NativeIO.readMemory(address, data, 0, len);
            socketState.socket.getOutputStream().write(data);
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

    private static int pwrite0(FileDescriptor fd, long address, int len, long position)
        throws IOException {
        // Inlined file write, see pread0.
        final VMFileHandle handle = NativeIO.getHandle(fd);
        final long saved = handle.getPosition();
        try {
            handle.setPosition(position);
            if (len == 0) {
                return 0;
            }
            final byte[] data = new byte[len];
            NativeIO.readMemory(address, data, 0, len);
            handle.write(ByteBuffer.wrap(data));
            return len;
        } finally {
            handle.setPosition(saved);
        }
    }

    private static long writev0(FileDescriptor fd, long address, int len) throws IOException {
        throw new UnsupportedOperationException("Vectored writes are not supported");
    }

    private static int force0(FileDescriptor fd, boolean metaData) throws IOException {
        NativeIO.getHandle(fd).flush();
        return 0;
    }

    private static int truncate0(FileDescriptor fd, long size) throws IOException {
        NativeIO.getHandle(fd).setLength(size);
        return 0;
    }

    private static long size0(FileDescriptor fd) throws IOException {
        return NativeIO.getHandle(fd).getLength();
    }

    private static int lock0(FileDescriptor fd, boolean blocking, long pos, long size,
                             boolean shared) throws IOException {
        // JNode locks the whole file, the range/exclusivity arguments are
        // not part of the VMFileHandle contract.
        if (NativeIO.getHandle(fd).lock()) {
            return 0;
        }
        throw new IOException("Cannot lock file");
    }

    private static void release0(FileDescriptor fd, long pos, long size) throws IOException {
        NativeIO.getHandle(fd).unlock(pos, size);
    }

    private static void close0(FileDescriptor fd) throws IOException {
        if (PipeState.closePipe(fd)) {
            return;
        }
        if (NativeNet.getSocket(fd) != null) {
            NativeNet.close(fd);
            return;
        }
        final VMFileHandle handle = NativeIO.getHandle(fd);
        if (!handle.isClosed()) {
            handle.close();
        }
    }

    private static void preClose0(FileDescriptor fd) throws IOException {
        // nothing to do
    }

    private static void closeIntFD(int fd) throws IOException {
        // JNode has no int file descriptors
    }

    private static void init() {
        // no JNI ids to initialize
    }
}
