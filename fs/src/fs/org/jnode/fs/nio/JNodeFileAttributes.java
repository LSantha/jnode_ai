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
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Basic attributes of a file, taken from {@link java.io.File}.
 */
public final class JNodeFileAttributes implements BasicFileAttributes {

    private final File file;

    JNodeFileAttributes(File file) {
        this.file = file;
    }

    File getFile() {
        return file;
    }

    @Override
    public FileTime lastModifiedTime() {
        return FileTime.fromMillis(file.lastModified());
    }

    /**
     * The classic API does not expose the access time, it is mapped to the
     * last modified time.
     */
    @Override
    public FileTime lastAccessTime() {
        return FileTime.fromMillis(file.lastModified());
    }

    /**
     * The classic API does not expose the creation time, it is mapped to the
     * last modified time.
     */
    @Override
    public FileTime creationTime() {
        return FileTime.fromMillis(file.lastModified());
    }

    @Override
    public boolean isRegularFile() {
        return file.isFile();
    }

    @Override
    public boolean isDirectory() {
        return file.isDirectory();
    }

    @Override
    public boolean isSymbolicLink() {
        return false;
    }

    @Override
    public boolean isOther() {
        return file.exists() && !file.isFile() && !file.isDirectory();
    }

    @Override
    public long size() {
        return file.length();
    }

    @Override
    public Object fileKey() {
        return null;
    }

    /**
     * Returns the attributes as a map, as expected by
     * {@link java.nio.file.spi.FileSystemProvider#readAttributes}.
     *
     * @param list comma separated attribute names, or "*" for all
     * @return the attributes
     */
    Map<String, Object> toMap(String list) throws IOException {
        if (!file.exists()) {
            throw new java.nio.file.NoSuchFileException(file.getPath());
        }
        final Map<String, Object> map = new HashMap<String, Object>();
        final boolean all = list.equals("*");
        final String[] names = list.split(",");
        for (String name : names) {
            final String attr = name.trim();
            if (all || attr.equals("size")) {
                map.put("size", size());
            }
            if (all || attr.equals("lastModifiedTime")) {
                map.put("lastModifiedTime", lastModifiedTime());
            }
            if (all || attr.equals("lastAccessTime")) {
                map.put("lastAccessTime", lastAccessTime());
            }
            if (all || attr.equals("creationTime")) {
                map.put("creationTime", creationTime());
            }
            if (all || attr.equals("isRegularFile")) {
                map.put("isRegularFile", isRegularFile());
            }
            if (all || attr.equals("isDirectory")) {
                map.put("isDirectory", isDirectory());
            }
            if (all || attr.equals("isSymbolicLink")) {
                map.put("isSymbolicLink", isSymbolicLink());
            }
            if (all || attr.equals("isOther")) {
                map.put("isOther", isOther());
            }
            if (all || attr.equals("fileKey")) {
                map.put("fileKey", fileKey());
            }
        }
        return map;
    }
}
