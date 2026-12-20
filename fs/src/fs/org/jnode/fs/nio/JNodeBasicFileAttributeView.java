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

package org.jnode.fs.nio;

import java.io.File;
import java.io.IOException;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;

/**
 * The {@link BasicFileAttributeView} of the JNode file system provider.
 */
public final class JNodeBasicFileAttributeView implements BasicFileAttributeView {

    private final JNodePath path;

    JNodeBasicFileAttributeView(JNodePath path) {
        this.path = path;
    }

    @Override
    public String name() {
        return "basic";
    }

    @Override
    public JNodeFileAttributes readAttributes() throws IOException {
        final File file = path.toFile();
        if (!file.exists()) {
            throw new java.nio.file.NoSuchFileException(file.getPath());
        }
        return new JNodeFileAttributes(file);
    }

    @Override
    public void setTimes(FileTime lastModifiedTime, FileTime lastAccessTime,
                         FileTime createTime) throws IOException {
        if (lastModifiedTime != null) {
            if (!path.toFile().setLastModified(lastModifiedTime.toMillis())) {
                throw new IOException("Cannot set last modified time of " + path);
            }
        }
        // the classic API cannot set the access or creation time
    }

    /**
     * Sets a single attribute.
     *
     * @param name the attribute name
     * @param value the new value
     */
    void setAttribute(String name, Object value) throws IOException {
        if (name.equals("lastModifiedTime")) {
            setTimes((FileTime) value, null, null);
        } else {
            throw new UnsupportedOperationException("Attribute '" + name + "' not supported");
        }
    }
}
