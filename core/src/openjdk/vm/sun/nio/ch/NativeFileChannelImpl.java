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
 * JNode native replacement for {@link FileChannelImpl} (Native* pattern).
 * <p>
 * Memory mapping is not supported: JNode has no page cache, demand paging or
 * write-back path for shared mappings, so {@code map0} reports a clean
 * IOException instead of violating the contract. {@code transferTo0} is
 * implemented for file to file and file to pipe transfers.
 */
class NativeFileChannelImpl {

    private static long map0(FileChannelImpl channel, int mode, long position, long size)
        throws IOException {
        throw new IOException("Memory-mapped files are not supported");
    }

    private static int unmap0(long address, long size) {
        return 0;
    }

    private static long transferTo0(FileChannelImpl channel, FileDescriptor src,
                                    long position, long count, FileDescriptor dst)
        throws IOException {
        final VMFileHandle source = NativeIO.getHandle(src);
        final PipeState.WakeupPipe pipe = PipeState.getWritePipe(dst);
        final VMFileHandle target = (pipe != null) ? null : NativeIO.getHandle(dst);
        final long saved = source.getPosition();
        long transferred = 0;
        try {
            source.setPosition(position);
            final byte[] buffer = new byte[8192];
            while (transferred < count) {
                final int max = (int) Math.min(buffer.length, count - transferred);
                final int n = source.read(ByteBuffer.wrap(buffer, 0, max));
                if (n <= 0) {
                    break;
                }
                if (pipe != null) {
                    pipe.write(buffer, 0, n);
                } else {
                    target.write(ByteBuffer.wrap(buffer, 0, n));
                }
                transferred += n;
            }
        } catch (IOException ex) {
            // like the sendfile native: report the bytes already moved
            if (transferred == 0) {
                throw ex;
            }
        } finally {
            source.setPosition(saved);
        }
        return transferred;
    }

    private static long position0(FileChannelImpl channel, FileDescriptor fd, long offset)
        throws IOException {
        final VMFileHandle handle = NativeIO.getHandle(fd);
        if (offset >= 0) {
            handle.setPosition(offset);
        }
        return handle.getPosition();
    }

    private static long initIDs() {
        return 4096; // allocation granularity used by map()
    }
}
