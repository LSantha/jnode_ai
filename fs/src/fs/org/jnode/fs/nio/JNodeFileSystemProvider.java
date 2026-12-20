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
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AccessMode;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.spi.FileSystemProvider;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A {@link FileSystemProvider} for JNode.
 *
 * <p>The provider is backed by {@link java.io.File}, the front end of the
 * JNode file system service, so NIO.2 paths address exactly the same file
 * system as the classic API, with the same mounts and permission checks.</p>
 *
 * <p>This is a first implementation: basic attributes, byte channels,
 * directory streams, copy/move are supported; symbolic links, watch
 * services, file stores attributes and advanced channels are not.</p>
 */
public final class JNodeFileSystemProvider extends FileSystemProvider {

    public static final String SCHEME = "file";

    private static final JNodeFileSystemProvider INSTANCE = new JNodeFileSystemProvider();

    private final JNodeFileSystem fileSystem = new JNodeFileSystem(this);

    /**
     * Gets the shared provider instance used for the default file system.
     *
     * @return the shared provider
     */
    public static JNodeFileSystemProvider getInstance() {
        return INSTANCE;
    }

    @Override
    public String getScheme() {
        return SCHEME;
    }

    @Override
    public FileSystem newFileSystem(URI uri, Map<String, ?> env) throws IOException {
        if (!SCHEME.equals(uri.getScheme())) {
            throw new IllegalArgumentException("URI scheme is not '" + SCHEME + "'");
        }
        return getFileSystem(uri);
    }

    @Override
    public FileSystem getFileSystem(URI uri) {
        if (!SCHEME.equals(uri.getScheme())) {
            throw new IllegalArgumentException("URI scheme is not '" + SCHEME + "'");
        }
        if (!fileSystem.isOpen()) {
            throw new FileSystemNotFoundException();
        }
        return fileSystem;
    }

    @Override
    public JNodePath getPath(URI uri) {
        if (!SCHEME.equals(uri.getScheme())) {
            throw new IllegalArgumentException("URI scheme is not '" + SCHEME + "'");
        }
        if (uri.getPath() == null) {
            throw new IllegalArgumentException("URI has no path: " + uri);
        }
        return new JNodePath(fileSystem, uri.getPath());
    }

    private JNodePath toJNodePath(Path path) {
        if (!(path instanceof JNodePath)) {
            throw new IllegalArgumentException("Path is not of this provider: " + path);
        }
        return (JNodePath) path;
    }

    @Override
    public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options,
                                              FileAttribute<?>... attrs) throws IOException {
        final File file = toJNodePath(path).toFile();
        final boolean read;
        final boolean write;
        final boolean append;
        final boolean createNew;

        if (options.isEmpty()) {
            read = true;
            write = false;
            append = false;
            createNew = false;
        } else {
            read = options.contains(StandardOpenOption.READ);
            append = options.contains(StandardOpenOption.APPEND);
            createNew = options.contains(StandardOpenOption.CREATE_NEW);
            write = append || createNew ||
                options.contains(StandardOpenOption.WRITE) ||
                options.contains(StandardOpenOption.CREATE) ||
                options.contains(StandardOpenOption.TRUNCATE_EXISTING);
        }

        for (OpenOption option : options) {
            if ((option == StandardOpenOption.DELETE_ON_CLOSE) ||
                (option == StandardOpenOption.SYNC) ||
                (option == StandardOpenOption.DSYNC) ||
                (option == StandardOpenOption.SPARSE)) {
                throw new UnsupportedOperationException("'" + option + "' not supported");
            }
        }

        if (createNew) {
            if (file.exists()) {
                throw new FileAlreadyExistsException(file.getPath());
            }
        } else if (write && !file.exists() &&
            !options.contains(StandardOpenOption.CREATE)) {
            throw new NoSuchFileException(file.getPath());
        }

        return new JNodeSeekableByteChannel(file, read, write, append);
    }

    @Override
    public DirectoryStream<Path> newDirectoryStream(Path dir,
                                                   DirectoryStream.Filter<? super Path> filter)
        throws IOException {
        final JNodePath path = toJNodePath(dir);
        final File file = path.toFile();
        if (!file.exists()) {
            throw new NoSuchFileException(file.getPath());
        }
        if (!file.isDirectory()) {
            throw new NotDirectoryException(file.getPath());
        }
        return new JNodeDirectoryStream(path, filter);
    }

    @Override
    public void createDirectory(Path dir, FileAttribute<?>... attrs) throws IOException {
        final File file = toJNodePath(dir).toFile();
        if (file.exists()) {
            throw new FileAlreadyExistsException(file.getPath());
        }
        if (!file.mkdir()) {
            throw new IOException("Cannot create directory " + file);
        }
    }

    @Override
    public void delete(Path path) throws IOException {
        final File file = toJNodePath(path).toFile();
        if (!file.exists()) {
            throw new NoSuchFileException(file.getPath());
        }
        if (file.isDirectory()) {
            final String[] content = file.list();
            if ((content != null) && (content.length > 0)) {
                throw new DirectoryNotEmptyException(file.getPath());
            }
        }
        if (!file.delete()) {
            throw new IOException("Cannot delete " + file);
        }
    }

    @Override
    public void copy(Path source, Path target, CopyOption... options) throws IOException {
        final File src = toJNodePath(source).toFile();
        final File dst = toJNodePath(target).toFile();
        boolean replaceExisting = false;
        boolean copyAttributes = false;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.REPLACE_EXISTING) {
                replaceExisting = true;
            } else if (option == StandardCopyOption.COPY_ATTRIBUTES) {
                copyAttributes = true;
            } else {
                throw new UnsupportedOperationException("'" + option + "' not supported");
            }
        }
        if (!src.exists()) {
            throw new NoSuchFileException(src.getPath());
        }
        if (dst.exists()) {
            if (!replaceExisting) {
                throw new FileAlreadyExistsException(dst.getPath());
            }
            delete(target);
        }
        if (src.isDirectory()) {
            createDirectory(target);
        } else {
            final InputStream in = new FileInputStream(src);
            try {
                final OutputStream out = new FileOutputStream(dst);
                try {
                    final byte[] buffer = new byte[8192];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                    }
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
            if (copyAttributes) {
                dst.setLastModified(src.lastModified());
            }
        }
    }

    @Override
    public void move(Path source, Path target, CopyOption... options) throws IOException {
        final File src = toJNodePath(source).toFile();
        final File dst = toJNodePath(target).toFile();
        boolean replaceExisting = false;
        boolean atomic = false;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.REPLACE_EXISTING) {
                replaceExisting = true;
            } else if (option == StandardCopyOption.ATOMIC_MOVE) {
                atomic = true;
            } else {
                throw new UnsupportedOperationException("'" + option + "' not supported");
            }
        }
        if (!src.exists()) {
            throw new NoSuchFileException(src.getPath());
        }
        if (dst.exists() && !replaceExisting) {
            throw new FileAlreadyExistsException(dst.getPath());
        }
        if (src.renameTo(dst)) {
            return;
        }
        if (atomic) {
            throw new AtomicMoveNotSupportedException(src.getPath(), dst.getPath(),
                "rename failed");
        }
        copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        delete(source);
    }

    @Override
    public boolean isSameFile(Path path, Path path2) throws IOException {
        if (path.equals(path2)) {
            return true;
        }
        final File file = toJNodePath(path).toFile();
        final File other = toJNodePath(path2).toFile();
        if (!file.exists() || !other.exists()) {
            return false;
        }
        return file.getCanonicalFile().equals(other.getCanonicalFile());
    }

    @Override
    public boolean isHidden(Path path) throws IOException {
        return toJNodePath(path).toFile().isHidden();
    }

    @Override
    public FileStore getFileStore(Path path) throws IOException {
        toJNodePath(path);
        return new JNodeFileStore();
    }

    @Override
    public void checkAccess(Path path, AccessMode... modes) throws IOException {
        final File file = toJNodePath(path).toFile();
        if (modes.length == 0) {
            if (!file.exists()) {
                throw new NoSuchFileException(file.getPath());
            }
            return;
        }
        for (AccessMode mode : modes) {
            final boolean allowed;
            switch (mode) {
                case READ:
                    allowed = file.canRead();
                    break;
                case WRITE:
                    allowed = file.canWrite();
                    break;
                case EXECUTE:
                    allowed = file.canExecute();
                    break;
                default:
                    throw new IllegalArgumentException("mode: " + mode);
            }
            if (!allowed) {
                throw new AccessDeniedException(file.getPath());
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type,
                                                               LinkOption... options) {
        final JNodePath jnodePath = toJNodePath(path);
        if (type == BasicFileAttributeView.class) {
            return (V) new JNodeBasicFileAttributeView(jnodePath);
        }
        if (type == FileAttributeView.class) {
            return (V) new JNodeBasicFileAttributeView(jnodePath);
        }
        return null;
    }

    @Override
    public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type,
                                                            LinkOption... options)
        throws IOException {
        if (type == BasicFileAttributes.class) {
            @SuppressWarnings("unchecked")
            final A attributes = (A) new JNodeFileAttributes(toJNodePath(path).toFile());
            return attributes;
        }
        throw new UnsupportedOperationException("Attributes of type " + type.getName() +
            " not supported");
    }

    @Override
    public Map<String, Object> readAttributes(Path path, String attributes,
                                             LinkOption... options) throws IOException {
        String view = "basic";
        String list = attributes;
        final int colon = attributes.indexOf(':');
        if (colon >= 0) {
            view = attributes.substring(0, colon);
            list = attributes.substring(colon + 1);
        }
        if (!view.equals("basic")) {
            throw new UnsupportedOperationException("View '" + view + "' not supported");
        }
        final JNodeFileAttributes fileAttributes =
            new JNodeFileAttributes(toJNodePath(path).toFile());
        return fileAttributes.toMap(list);
    }

    @Override
    public void setAttribute(Path path, String attribute, Object value,
                             LinkOption... options) throws IOException {
        final int colon = attribute.indexOf(':');
        final String name = (colon >= 0) ? attribute.substring(colon + 1) : attribute;
        final JNodeBasicFileAttributeView view =
            new JNodeBasicFileAttributeView(toJNodePath(path));
        view.setAttribute(name, value);
    }

    /**
     * Opens an input stream on a file.
     */
    @Override
    public InputStream newInputStream(Path path, OpenOption... options) throws IOException {
        if (options.length > 0) {
            for (OpenOption option : options) {
                if (option != StandardOpenOption.READ) {
                    throw new UnsupportedOperationException("'" + option + "' not allowed");
                }
            }
        }
        return Channels.newInputStream(newByteChannel(path, new HashSet<OpenOption>()));
    }

    /**
     * Opens an output stream on a file.
     */
    @Override
    public OutputStream newOutputStream(Path path, OpenOption... options) throws IOException {
        final Set<OpenOption> opts = new HashSet<OpenOption>();
        if (options.length == 0) {
            opts.add(StandardOpenOption.CREATE);
            opts.add(StandardOpenOption.TRUNCATE_EXISTING);
        } else {
            for (OpenOption option : options) {
                if (option == StandardOpenOption.READ) {
                    throw new IllegalArgumentException("READ not allowed");
                }
                opts.add(option);
            }
        }
        opts.add(StandardOpenOption.WRITE);
        return Channels.newOutputStream(newByteChannel(path, opts));
    }
}
