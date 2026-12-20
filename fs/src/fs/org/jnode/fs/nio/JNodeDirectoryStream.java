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
import java.nio.file.ClosedDirectoryStreamException;
import java.nio.file.DirectoryStream;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * A {@link DirectoryStream} over the entries of a directory, listed with
 * {@link java.io.File#listFiles()}.
 */
public final class JNodeDirectoryStream implements DirectoryStream<Path> {

    private final JNodePath directory;
    private final Filter<? super Path> filter;
    private final File[] entries;
    private boolean closed;

    JNodeDirectoryStream(JNodePath directory, Filter<? super Path> filter)
        throws IOException {
        this.directory = directory;
        this.filter = filter;
        final File dir = directory.toFile();
        if (!dir.isDirectory()) {
            throw new NotDirectoryException(dir.getPath());
        }
        final File[] files = dir.listFiles();
        if (files == null) {
            throw new IOException("Cannot list directory " + dir);
        }
        this.entries = files;
    }

    @Override
    public Iterator<Path> iterator() {
        if (closed) {
            throw new ClosedDirectoryStreamException();
        }
        return new Iterator<Path>() {
            private int index = -1;
            private Path next;

            private void fetch() {
                while ((next == null) && (++index < entries.length)) {
                    final Path candidate = new JNodePath(directory.getFs(),
                        entries[index].getPath());
                    try {
                        if ((filter == null) || filter.accept(candidate)) {
                            next = candidate;
                        }
                    } catch (IOException ex) {
                        throw new IllegalStateException("Filter failed", ex);
                    }
                }
            }

            @Override
            public boolean hasNext() {
                if (closed) {
                    throw new ClosedDirectoryStreamException();
                }
                fetch();
                return next != null;
            }

            @Override
            public Path next() {
                hasNext();
                if (next == null) {
                    throw new NoSuchElementException();
                }
                final Path result = next;
                next = null;
                return result;
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Override
    public void close() throws IOException {
        closed = true;
    }
}
