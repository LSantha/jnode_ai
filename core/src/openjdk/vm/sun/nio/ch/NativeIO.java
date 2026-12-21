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

import sun.misc.Unsafe;
import org.jnode.java.io.VMFileHandle;
import java.io.VMIOUtils;

/**
 * Shared helpers for the JNode native replacements in {@code sun.nio.ch}.
 * <p>
 * The file I/O itself goes through {@link VMFileHandle}, the JNode file system
 * service handle already used by the {@code java.io} natives. The byte copies
 * between a Java array and a raw memory address use {@link Unsafe}, the same
 * mechanism as the {@code java.nio.Bits} replacements.
 */
final class NativeIO {

    private NativeIO() {
    }

    /**
     * Gets the JNode file handle of a descriptor.
     *
     * @param fd the file descriptor
     * @return the handle
     * @throws IOException if the descriptor is not connected to a file
     */
    static VMFileHandle getHandle(FileDescriptor fd) throws IOException {
        if (fd == null) {
            throw new IOException("File descriptor is null");
        }
        final VMFileHandle handle = VMIOUtils.getHandle(fd);
        if (handle == null) {
            throw new IOException("File descriptor is not connected to a file");
        }
        return handle;
    }

    /**
     * Copies bytes from a Java array to a raw memory address.
     */
    static void writeMemory(byte[] source, int offset, long address, int length) {
        final Unsafe unsafe = Unsafe.getUnsafe();
        for (int i = 0; i < length; i++) {
            unsafe.putByte(address + i, source[offset + i]);
        }
    }

    /**
     * Copies bytes from a raw memory address to a Java array.
     */
    static void readMemory(long address, byte[] target, int offset, int length) {
        final Unsafe unsafe = Unsafe.getUnsafe();
        for (int i = 0; i < length; i++) {
            target[offset + i] = unsafe.getByte(address + i);
        }
    }
}
