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

/**
 * JNode native replacement for {@link FileKey} (Native* pattern).
 * <p>
 * The OpenJDK implementation fills in the device and inode numbers of the
 * file, used to identify the file behind a descriptor. The JNode file system
 * API does not expose those values, so the key is left empty: all descriptors
 * share one key, which only makes the file lock table more conservative.
 */
class NativeFileKey {

    private static void init(FileKey key, FileDescriptor fd) throws IOException {
        // no device/inode information in the JNode file system API
    }

    private static void initIDs() {
        // no JNI ids to initialize
    }
}
