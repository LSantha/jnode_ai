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
import java.util.Random;
import java.util.WeakHashMap;

/**
 * JNode native replacement for {@link IOUtil} (Native* pattern).
 * <p>
 * JNode has no int file descriptors, so the descriptor values used for
 * identity bookkeeping are synthetic numbers assigned per FileDescriptor
 * object. The vectored I/O maximum is 1, which makes {@code IOUtil} take the
 * scalar read/write paths (the vectored natives are not implemented).
 */
class NativeIOUtil {

    private static final Map<FileDescriptor, Integer> FD_VALUES =
        new WeakHashMap<FileDescriptor, Integer>();
    private static int nextFdValue = 1;

    private static boolean randomBytes(byte[] someBytes) {
        new Random().nextBytes(someBytes);
        return true;
    }

    private static long makePipe(boolean blocking) {
        synchronized (PIPES) {
            final WakeupPipe pipe = new WakeupPipe();
            final int readId = nextPipeId--;
            final int writeId = nextPipeId--;
            PIPES.put(readId, pipe);
            PIPES.put(writeId, pipe);
            // read end in the high 32 bits, write end in the low 32 bits
            return ((long) readId << 32) | (writeId & 0xFFFFFFFFL);
        }
    }

    private static boolean drain(int fd) throws IOException {
        final WakeupPipe pipe = getPipe(fd);
        return (pipe != null) && pipe.drain();
    }

    /**
     * The state of a wakeup pipe (the interrupt pipe of the poll selector).
     */
    static final class WakeupPipe {
        private int pending;

        synchronized void signal() {
            pending++;
        }

        synchronized boolean drain() {
            final boolean wasReadable = pending > 0;
            pending = 0;
            return wasReadable;
        }

        synchronized boolean readable() {
            return pending > 0;
        }
    }

    private static final Map<Integer, WakeupPipe> PIPES =
        new HashMap<Integer, WakeupPipe>();
    private static int nextPipeId = -1;

    /**
     * Gets the wakeup pipe registered for a descriptor value.
     *
     * @param id the descriptor value
     * @return the pipe, or null
     */
    static WakeupPipe getPipe(int id) {
        synchronized (PIPES) {
            return PIPES.get(id);
        }
    }

    private static void configureBlocking(FileDescriptor fd, boolean blocking)
        throws IOException {
        // blocking mode is fixed for JNode file descriptors
    }

    static int fdVal(FileDescriptor fd) {
        final sun.misc.JavaIOFileDescriptorAccess access =
            sun.misc.SharedSecrets.getJavaIOFileDescriptorAccess();
        if (access != null) {
            return access.get(fd);
        }
        synchronized (FD_VALUES) {
            Integer value = FD_VALUES.get(fd);
            if (value == null) {
                value = nextFdValue++;
                FD_VALUES.put(fd, value);
            }
            return value;
        }
    }

    static void setfdVal(FileDescriptor fd, int value) {
        final sun.misc.JavaIOFileDescriptorAccess access =
            sun.misc.SharedSecrets.getJavaIOFileDescriptorAccess();
        if (access != null) {
            access.set(fd, value);
        }
        synchronized (FD_VALUES) {
            FD_VALUES.put(fd, value);
        }
    }

    /**
     * Gets the descriptor for a value returned by {@link #fdVal}.
     *
     * @param value the descriptor value
     * @return the descriptor, or null when it is no longer known
     */
    static FileDescriptor getDescriptor(int value) {
        synchronized (FD_VALUES) {
            for (Map.Entry<FileDescriptor, Integer> entry : FD_VALUES.entrySet()) {
                if (entry.getValue() == value) {
                    return entry.getKey();
                }
            }
        }
        return null;
    }

    private static int fdLimit() {
        return 1024;
    }

    private static int iovMax() {
        return 1;
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
