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
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.NonReadableChannelException;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.SeekableByteChannel;

/**
 * A {@link SeekableByteChannel} over a {@link RandomAccessFile}.
 *
 * <p>The class library's FileChannel is backed by sun.nio.ch.FileChannelImpl,
 * which declares natives (e.g. map0) that are not implemented by the JNode VM,
 * so it cannot even be loaded in JNode. This channel only uses java.io
 * operations, which the VM does implement.</p>
 */
final class JNodeSeekableByteChannel implements SeekableByteChannel {

    private final RandomAccessFile file;
    private final boolean readable;
    private final boolean writable;
    private boolean open = true;

    JNodeSeekableByteChannel(File path, boolean readable, boolean writable,
                             boolean append) throws IOException {
        this.file = new RandomAccessFile(path, readable && !writable ? "r" : "rw");
        this.readable = readable;
        this.writable = writable;
        if (append) {
            file.seek(file.length());
        }
    }

    @Override
    public int read(ByteBuffer dst) throws IOException {
        checkOpen();
        if (!readable) {
            throw new NonReadableChannelException();
        }
        final byte[] buffer = new byte[dst.remaining()];
        final int n = file.read(buffer);
        if (n > 0) {
            dst.put(buffer, 0, n);
        }
        return n;
    }

    @Override
    public int write(ByteBuffer src) throws IOException {
        checkOpen();
        if (!writable) {
            throw new NonWritableChannelException();
        }
        final byte[] buffer = new byte[src.remaining()];
        src.get(buffer);
        file.write(buffer);
        return buffer.length;
    }

    @Override
    public long position() throws IOException {
        checkOpen();
        return file.getFilePointer();
    }

    @Override
    public SeekableByteChannel position(long newPosition) throws IOException {
        checkOpen();
        if (newPosition < 0) {
            throw new IllegalArgumentException("newPosition: " + newPosition);
        }
        file.seek(newPosition);
        return this;
    }

    @Override
    public long size() throws IOException {
        checkOpen();
        return file.length();
    }

    @Override
    public SeekableByteChannel truncate(long size) throws IOException {
        checkOpen();
        if (!writable) {
            throw new NonWritableChannelException();
        }
        if (size < 0) {
            throw new IllegalArgumentException("size: " + size);
        }
        final long position = file.getFilePointer();
        if (size < file.length()) {
            file.setLength(size);
        }
        if (position > size) {
            file.seek(size);
        }
        return this;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void close() throws IOException {
        if (open) {
            open = false;
            file.close();
        }
    }

    private void checkOpen() throws IOException {
        if (!open) {
            throw new java.nio.channels.ClosedChannelException();
        }
    }
}
