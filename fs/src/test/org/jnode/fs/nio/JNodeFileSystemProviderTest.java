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
import java.nio.charset.Charset;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Host-side tests for the first implementation of the JNode NIO.2 provider.
 * Since the provider is backed by {@link java.io.File}, it also runs on a
 * regular JVM.
 */
public class JNodeFileSystemProviderTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private JNodeFileSystemProvider provider;
    private JNodeFileSystem fs;
    private File dir;

    @Before
    public void setUp() throws IOException {
        provider = new JNodeFileSystemProvider();
        fs = (JNodeFileSystem) provider.getFileSystem(
            java.net.URI.create("file:///"));
        dir = File.createTempFile("jnode-nio", "");
        assertTrue(dir.delete());
        assertTrue(dir.mkdirs());
    }

    @After
    public void tearDown() {
        deleteRecursive(dir);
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

    @Test
    public void testPathOperations() {
        final Path path = fs.getPath("/a/b/../c/./d");
        assertEquals(6, path.getNameCount());
        assertEquals("d", path.getFileName().toString());
        assertEquals("/a/c/d", path.normalize().toString());
        assertEquals("/a/c", path.normalize().getParent().toString());

        final Path relative = fs.getPath("x/y");
        assertFalse(relative.isAbsolute());
        assertEquals("x/y", relative.toString());
        assertEquals("/x/y", fs.getPath("/").resolve(relative).toString());
        assertEquals(fs.getPath("y"), fs.getPath("x/y").resolve("y").getFileName());

        final Path base = fs.getPath("/a/b");
        assertEquals(fs.getPath("../c"), base.relativize(fs.getPath("/a/c")));
        assertTrue(base.startsWith("/a"));
        assertTrue(base.endsWith("b"));
        assertFalse(base.startsWith("/b"));

        assertEquals("/a/b", fs.getPath("/a").resolve(fs.getPath("b")).toString());
        assertEquals("/a/x", fs.getPath("/a/b").resolveSibling("x").toString());
        assertEquals("a", fs.getPath("/a/b").iterator().next().toString());
    }

    @Test
    public void testWriteAndRead() throws IOException {
        final Path file = fs.getPath(dir.getPath(), "hello.txt");
        final byte[] data = "Hello JNode NIO.2".getBytes(UTF8);
        Files.write(file, data);
        assertTrue(Files.exists(file));
        assertEquals(data.length, Files.size(file));
        assertEquals("Hello JNode NIO.2",
            new String(Files.readAllBytes(file), UTF8));

        final BasicFileAttributes attributes =
            Files.readAttributes(file, BasicFileAttributes.class);
        assertTrue(attributes.isRegularFile());
        assertFalse(attributes.isDirectory());
        assertEquals(data.length, attributes.size());
    }

    @Test
    public void testDirectoryStream() throws IOException {
        final Path directory = fs.getPath(dir.getPath(), "sub");
        Files.createDirectory(directory);
        Files.createFile(directory.resolve("one.txt"));
        Files.createFile(directory.resolve("two.txt"));
        Files.createFile(directory.resolve("skip.dat"));

        int count = 0;
        final DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.txt");
        try {
            for (Path entry : stream) {
                assertTrue(entry.getFileName().toString().endsWith(".txt"));
                count++;
            }
        } finally {
            stream.close();
        }
        assertEquals(2, count);
    }

    @Test
    public void testCopyMoveDelete() throws IOException {
        final Path source = fs.getPath(dir.getPath(), "source.txt");
        final Path target = fs.getPath(dir.getPath(), "target.txt");
        Files.write(source, "copy me".getBytes(UTF8));

        Files.copy(source, target);
        assertTrue(Files.exists(target));
        assertTrue(Files.exists(source));

        final Path moved = fs.getPath(dir.getPath(), "moved.txt");
        Files.move(target, moved, StandardCopyOption.REPLACE_EXISTING);
        assertFalse(Files.exists(target));
        assertTrue(Files.exists(moved));

        Files.delete(moved);
        assertFalse(Files.exists(moved));
    }

    @Test
    public void testGlobMatcher() {
        assertTrue(fs.getPathMatcher("glob:*.java").matches(fs.getPath("Foo.java")));
        assertFalse(fs.getPathMatcher("glob:*.java").matches(fs.getPath("Foo.class")));
        assertTrue(fs.getPathMatcher("glob:**/Foo.java").matches(fs.getPath("a/b/Foo.java")));
        assertTrue(fs.getPathMatcher("regex:.*\\.txt").matches(fs.getPath("x.txt")));
    }
}
