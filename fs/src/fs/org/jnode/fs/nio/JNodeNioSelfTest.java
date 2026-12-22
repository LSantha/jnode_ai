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
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.Pipe;
import java.nio.charset.Charset;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * A small self test of the JNode NIO.2 provider, runnable inside JNode:
 * <pre>
 *     java org.jnode.fs.nio.JNodeNioSelfTest /jnode
 * </pre>
 * The optional argument is a writable base directory (default: the current
 * directory). Every check prints PASS or FAIL; the exit code is the number
 * of failures.
 */
public final class JNodeNioSelfTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static int failures;

    private JNodeNioSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        final File base = (args.length > 0) ? new File(args[0]) : new File(".");
        final File dir = new File(base, "nio-selftest");
        deleteRecursive(dir);
        if (!dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }

        try {
            final JNodeFileSystemProvider provider = new JNodeFileSystemProvider();
            final JNodeFileSystem fs =
                (JNodeFileSystem) provider.getFileSystem(URI.create("file:///"));
            final Path root = fs.getPath(dir.getAbsolutePath());

            check("path normalize", fs.getPath("/a/b/../c").normalize().toString()
                .equals("/a/c"));
            check("path resolve", fs.getPath("/a").resolve("b").toString().equals("/a/b"));
            check("root listed", fs.getRootDirectories().iterator().hasNext());

            final Path file = root.resolve("hello.txt");
            final byte[] data = "Hello JNode NIO.2".getBytes(UTF8);
            Files.write(file, data);
            check("file exists", Files.exists(file));
            check("file size", Files.size(file) == data.length);
            check("file content", new String(Files.readAllBytes(file), UTF8)
                .equals("Hello JNode NIO.2"));

            final BasicFileAttributes attributes =
                Files.readAttributes(file, BasicFileAttributes.class);
            check("is regular file", attributes.isRegularFile());
            check("not a directory", !attributes.isDirectory());

            final Path copy = root.resolve("copy.txt");
            Files.copy(file, copy);
            check("copy exists", Files.exists(copy));
            final Path moved = root.resolve("moved.txt");
            Files.move(copy, moved, StandardCopyOption.REPLACE_EXISTING);
            check("move", Files.exists(moved) && !Files.exists(copy));
            Files.delete(moved);
            check("delete", !Files.exists(moved));

            final Path sub = root.resolve("sub");
            Files.createDirectory(sub);
            Files.write(sub.resolve("one.txt"), data);
            Files.write(sub.resolve("two.txt"), data);
            Files.write(sub.resolve("skip.dat"), data);
            int count = 0;
            final DirectoryStream<Path> stream = Files.newDirectoryStream(sub, "*.txt");
            try {
                for (Path entry : stream) {
                    count++;
                }
            } finally {
                stream.close();
            }
            check("directory stream filter", count == 2);

            check("glob matcher", fs.getPathMatcher("glob:**/Foo.java")
                .matches(fs.getPath("a/b/Foo.java")));

            checkFileChannel(root);
        } finally {
            deleteRecursive(dir);
        }

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
    }

    /**
     * Exercises the sun.nio.ch.FileChannelImpl native replacements. The
     * sun.nio.ch package is only visible in the all-plugins configuration,
     * so the test is skipped when the class cannot be loaded.
     */
    private static void checkFileChannel(Path root) {
        try {
            Class.forName("sun.nio.ch.FileChannelImpl");
        } catch (Throwable ex) {
            System.out.println("SKIP FileChannel (sun.nio.ch not available)");
            return;
        }

        try {
            final Path file = root.resolve("channel.txt");
            final RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw");
            try {
                final FileChannel channel = raf.getChannel();
                final byte[] data = "channel".getBytes(UTF8);
                channel.write(ByteBuffer.wrap(data));
                channel.force(false);
                check("channel size", channel.size() == data.length);
                channel.position(0);
                final ByteBuffer buffer = ByteBuffer.allocate(data.length);
                final int n = channel.read(buffer);
                check("channel read", n == data.length);
                channel.truncate(3);
                check("channel truncate", channel.size() == 3);

                // transferTo goes through the transferTo0 native replacement
                final Path copy = root.resolve("channel-copy.txt");
                final RandomAccessFile rafCopy = new RandomAccessFile(copy.toFile(), "rw");
                try {
                    final long transferred = channel.transferTo(0, 3, rafCopy.getChannel());
                    check("channel transferTo file", transferred == 3);
                    rafCopy.seek(0);
                    final byte[] copied = new byte[3];
                    rafCopy.readFully(copied);
                    check("channel transferTo content", "cha".equals(new String(copied, UTF8)));
                } finally {
                    rafCopy.close();
                }

                final Pipe pipe = Pipe.open();
                try {
                    final long piped = channel.transferTo(0, 3, pipe.sink());
                    check("channel transferTo pipe", piped == 3);
                    final ByteBuffer pipedData = ByteBuffer.allocate(3);
                    pipe.source().read(pipedData);
                    pipedData.flip();
                    check("channel transferTo pipe content",
                        "cha".equals(new String(pipedData.array(), 0, pipedData.limit(), UTF8)));
                } finally {
                    pipe.source().close();
                    pipe.sink().close();
                }
                channel.close();
            } finally {
                raf.close();
            }
        } catch (Throwable ex) {
            check("FileChannel operations (" + ex + ")", false);
        }
    }

    private static void check(String name, boolean condition) {
        System.out.println((condition ? "PASS " : "FAIL ") + name);
        if (!condition) {
            failures++;
        }
    }

    private static void deleteRecursive(File file) {
        final File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursive(child);
            }
        }
        file.delete();
    }
}
