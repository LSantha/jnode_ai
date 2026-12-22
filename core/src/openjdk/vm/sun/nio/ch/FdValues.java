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
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The int descriptor values of JNode, shared by the native replacement
 * classes.
 * <p>
 * JNode has no int file descriptors. The class library carries one in every
 * {@link FileDescriptor} ({@code 1} while valid, {@code -1} when closed), and
 * the pipe and socket natives overwrite it with their own values.
 * <p>
 * The state lives in this plain helper class instead of a native replacement
 * class: a native replacement method must only be invoked as the native
 * itself, so shared logic called from other natives has to be ordinary Java.
 */
final class FdValues {

    /**
     * Fallback association used when the class library does not provide the
     * {@code JavaIOFileDescriptorAccess} shared secret.
     */
    private static final Map<FileDescriptor, Integer> VALUES =
        new WeakHashMap<FileDescriptor, Integer>();
    private static int nextValue = 1;

    private FdValues() {
    }

    /**
     * Gets the descriptor value.
     *
     * @param fd the descriptor
     * @return the value
     */
    static int get(FileDescriptor fd) {
        final sun.misc.JavaIOFileDescriptorAccess access =
            sun.misc.SharedSecrets.getJavaIOFileDescriptorAccess();
        if (access != null) {
            return access.get(fd);
        }
        synchronized (VALUES) {
            Integer value = VALUES.get(fd);
            if (value == null) {
                value = nextValue++;
                VALUES.put(fd, value);
            }
            return value;
        }
    }

    /**
     * Sets the descriptor value.
     *
     * @param fd the descriptor
     * @param value the value
     */
    static void set(FileDescriptor fd, int value) {
        final sun.misc.JavaIOFileDescriptorAccess access =
            sun.misc.SharedSecrets.getJavaIOFileDescriptorAccess();
        if (access != null) {
            access.set(fd, value);
            return;
        }
        synchronized (VALUES) {
            VALUES.put(fd, value);
        }
    }
}
