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
import java.util.HashMap;
import java.util.Map;

/**
 * The state of the JNode pipe implementation, shared by the pipe natives of
 * {@link NativeIOUtil} and the read/write/close paths of the dispatchers.
 * <p>
 * The state lives in this plain helper class instead of a native replacement
 * class, which only keeps the operations on it.
 */
final class PipeState {

    private static final Map<Integer, WakeupPipe> READ_ENDS =
        new HashMap<Integer, WakeupPipe>();
    private static final Map<Integer, WakeupPipe> WRITE_ENDS =
        new HashMap<Integer, WakeupPipe>();
    private static int nextPipeId = -1;

    private PipeState() {
    }

    /**
     * Creates a pipe.
     *
     * @param blocking whether the pipe is blocking (ignored: JNode pipes are
     *        in-memory streams)
     * @return the read end in the high 32 bits, the write end in the low ones
     */
    static long makePipe(boolean blocking) {
        synchronized (READ_ENDS) {
            final WakeupPipe pipe = new WakeupPipe();
            final int readId = nextPipeId--;
            final int writeId = nextPipeId--;
            READ_ENDS.put(readId, pipe);
            WRITE_ENDS.put(writeId, pipe);
            return ((long) readId << 32) | (writeId & 0xFFFFFFFFL);
        }
    }

    /**
     * Empties the selector wakeup pipe on the given descriptor value.
     *
     * @param id the descriptor value
     * @return true when there was something to drain
     * @throws IOException never
     */
    static boolean drain(int id) throws IOException {
        final WakeupPipe pipe = getPipe(id);
        return (pipe != null) && pipe.drain();
    }

    /**
     * Gets the pipe registered for a descriptor value, either end.
     *
     * @param id the descriptor value
     * @return the pipe, or null
     */
    static WakeupPipe getPipe(int id) {
        synchronized (READ_ENDS) {
            final WakeupPipe pipe = READ_ENDS.get(id);
            return (pipe != null) ? pipe : WRITE_ENDS.get(id);
        }
    }

    /**
     * Gets the pipe of a read end descriptor value.
     *
     * @param id the descriptor value
     * @return the pipe, or null
     */
    static WakeupPipe getReadPipe(int id) {
        synchronized (READ_ENDS) {
            return READ_ENDS.get(id);
        }
    }

    /**
     * Gets the pipe of a write end descriptor value.
     *
     * @param id the descriptor value
     * @return the pipe, or null
     */
    static WakeupPipe getWritePipe(int id) {
        synchronized (READ_ENDS) {
            return WRITE_ENDS.get(id);
        }
    }

    /**
     * Gets the pipe of a read end descriptor.
     *
     * @param fd the descriptor
     * @return the pipe, or null
     */
    static WakeupPipe getReadPipe(FileDescriptor fd) {
        return getReadPipe(FdValues.get(fd));
    }

    /**
     * Gets the pipe of a write end descriptor.
     *
     * @param fd the descriptor
     * @return the pipe, or null
     */
    static WakeupPipe getWritePipe(FileDescriptor fd) {
        return getWritePipe(FdValues.get(fd));
    }

    /**
     * Forgets the pipe end of a closed descriptor.
     *
     * @param fd the descriptor
     * @return true when the descriptor was a pipe end
     */
    static boolean closePipe(FileDescriptor fd) {
        final int id = FdValues.get(fd);
        synchronized (READ_ENDS) {
            if (!READ_ENDS.containsKey(id) && !WRITE_ENDS.containsKey(id)) {
                return false;
            }
            READ_ENDS.remove(id);
            WRITE_ENDS.remove(id);
            return true;
        }
    }

    /**
     * The state of a native pipe: the byte stream shared by its read and write
     * ends. Used both by {@code Pipe.open()} (the pipe channels) and by the
     * interrupt pipe of the poll selector (where only single wakeup bytes are
     * ever written, and {@link #drain} empties them).
     */
    static final class WakeupPipe {
        private byte[] buffer = new byte[64];
        private int start;
        private int count;

        synchronized void signal() {
            write(new byte[] {0}, 0, 1);
        }

        synchronized boolean drain() {
            final boolean wasReadable = count > 0;
            start = 0;
            count = 0;
            return wasReadable;
        }

        synchronized boolean readable() {
            return count > 0;
        }

        synchronized int read(byte[] target, int offset, int length) {
            final int n = Math.min(length, count);
            System.arraycopy(buffer, start, target, offset, n);
            start += n;
            count -= n;
            if (count == 0) {
                start = 0;
            }
            return n;
        }

        synchronized int write(byte[] source, int offset, int length) {
            if ((start + count + length) > buffer.length) {
                if ((count + length) <= buffer.length) {
                    // compact the pending bytes to the front
                    System.arraycopy(buffer, start, buffer, 0, count);
                } else {
                    final byte[] grown =
                        new byte[Math.max(buffer.length * 2, count + length)];
                    System.arraycopy(buffer, start, grown, 0, count);
                    buffer = grown;
                }
                start = 0;
            }
            System.arraycopy(source, offset, buffer, start + count, length);
            count += length;
            return length;
        }
    }
}
