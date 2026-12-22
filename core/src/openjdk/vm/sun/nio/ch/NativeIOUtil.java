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
import java.util.Random;

/**
 * JNode native replacement for {@link IOUtil} (Native* pattern).
 * <p>
 * The bodies only delegate: the descriptor values live in {@link FdValues}
 * and the pipe state in {@link PipeState}. A native replacement method must
 * not be invoked directly from other code (only as the native itself), so
 * shared logic belongs to those plain helper classes.
 * <p>
 * The vectored I/O maximum is 1, which makes {@code IOUtil} take the scalar
 * read/write paths (the vectored natives are not implemented).
 */
class NativeIOUtil {

    private static boolean randomBytes(byte[] someBytes) {
        new Random().nextBytes(someBytes);
        return true;
    }

    private static long makePipe(boolean blocking) {
        return PipeState.makePipe(blocking);
    }

    private static boolean drain(int fd) throws IOException {
        return PipeState.drain(fd);
    }

    private static void configureBlocking(FileDescriptor fd, boolean blocking)
        throws IOException {
        // blocking mode is fixed for JNode file descriptors
    }

    private static int fdVal(FileDescriptor fd) {
        return FdValues.get(fd);
    }

    private static void setfdVal(FileDescriptor fd, int value) {
        FdValues.set(fd, value);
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
