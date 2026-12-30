/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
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

package org.jnode.command.file;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class MvCommandTest {

    private File base;
    private StringWriter errBuffer;
    private PrintWriter err;

    @Before
    public void setUp() throws Exception {
        base = new File(System.getProperty("java.io.tmpdir"),
                "mvcommandtest-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000000));
        assertTrue(base.mkdir());
        errBuffer = new StringWriter();
        err = new PrintWriter(errBuffer);
    }

    @After
    public void tearDown() {
        deleteTree(base);
    }

    @Test
    public void renameFile() throws Exception {
        File source = file("a", "hello");
        File dest = new File(base, "b");
        assertEquals(0, MvCommand.moveAll(new File[] {source}, dest, err));
        assertFalse(source.exists());
        assertEquals("hello", read(dest));
    }

    @Test
    public void moveFileIntoDirectory() throws Exception {
        File source = file("a", "hello");
        File dir = dir("d");
        assertEquals(0, MvCommand.moveAll(new File[] {source}, dir, err));
        assertFalse(source.exists());
        assertEquals("hello", read(new File(dir, "a")));
    }

    @Test
    public void moveFileIntoDirectoryWithTrailingSlash() throws Exception {
        File source = file("a", "hello");
        File dir = dir("d");
        File dest = new File(dir.getPath() + File.separator);
        assertEquals(0, MvCommand.moveAll(new File[] {source}, dest, err));
        assertFalse(source.exists());
        assertTrue(new File(dir, "a").isFile());
    }

    @Test
    public void moveMultipleFilesIntoDirectory() throws Exception {
        File first = file("a", "one");
        File second = file("b", "two");
        File dir = dir("d");
        assertEquals(0, MvCommand.moveAll(new File[] {first, second}, dir, err));
        assertFalse(first.exists());
        assertFalse(second.exists());
        assertEquals("one", read(new File(dir, "a")));
        assertEquals("two", read(new File(dir, "b")));
    }

    @Test
    public void moveDirectory() throws Exception {
        File source = dir("a");
        file(new File(source, "child"), "data");
        File dest = new File(base, "b");
        assertEquals(0, MvCommand.moveAll(new File[] {source}, dest, err));
        assertFalse(source.exists());
        assertEquals("data", read(new File(dest, "child")));
    }

    @Test
    public void missingSourceFails() throws Exception {
        File source = new File(base, "does-not-exist");
        File dest = new File(base, "x");
        assertEquals(1, MvCommand.moveAll(new File[] {source}, dest, err));
        err.flush();
        assertTrue(errBuffer.toString().indexOf("does-not-exist") >= 0);
        assertFalse(dest.exists());
    }

    @Test
    public void multipleSourcesToNonDirectoryFails() throws Exception {
        File first = file("a", "one");
        File second = file("b", "two");
        File dest = new File(base, "target");
        assertEquals(1, MvCommand.moveAll(new File[] {first, second}, dest, err));
        assertTrue(first.exists());
        assertTrue(second.exists());
        assertFalse(dest.exists());
    }

    @Test
    public void existingTargetFailsAndPreservesBoth() throws Exception {
        File source = file("a", "one");
        File dest = file("b", "two");
        assertEquals(1, MvCommand.moveAll(new File[] {source}, dest, err));
        assertEquals("one", read(source));
        assertEquals("two", read(dest));
    }

    @Test
    public void moveToMissingParentFails() throws Exception {
        File source = file("a", "one");
        File dest = new File(new File(base, "nope"), "b");
        assertEquals(1, MvCommand.moveAll(new File[] {source}, dest, err));
        assertTrue(source.exists());
        assertFalse(dest.exists());
    }

    @Test
    public void moveIntoItselfFails() throws Exception {
        File source = dir("a");
        File inside = dir(new File(source, "inner"));
        assertEquals(1, MvCommand.moveAll(new File[] {source}, inside, err));
        assertTrue(source.isDirectory());
        assertTrue(inside.isDirectory());
    }

    @Test
    public void moveToItselfFails() throws Exception {
        File source = file("a", "one");
        assertEquals(1, MvCommand.moveAll(new File[] {source}, source, err));
        assertEquals("one", read(source));
    }

    @Test
    public void trailingSlashOnFileTargetFails() throws Exception {
        File source = file("a", "one");
        File destFile = file("b", "two");
        File dest = new File(destFile.getPath() + File.separator);
        assertEquals(1, MvCommand.moveAll(new File[] {source}, dest, err));
        assertTrue(source.exists());
    }

    @Test
    public void noSourceFails() throws Exception {
        assertEquals(1, MvCommand.moveAll(new File[0], new File(base, "b"), err));
    }

    private File file(String name, String content) throws Exception {
        return file(new File(base, name), content);
    }

    private File file(File file, String content) throws Exception {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(content.getBytes("UTF-8"));
        } finally {
            out.close();
        }
        return file;
    }

    private File dir(String name) {
        return dir(new File(base, name));
    }

    private File dir(File dir) {
        assertTrue(dir.mkdir());
        return dir;
    }

    private String read(File file) throws Exception {
        InputStream in = new FileInputStream(file);
        try {
            StringBuffer buffer = new StringBuffer();
            byte[] chunk = new byte[1024];
            int read;
            while ((read = in.read(chunk)) > 0) {
                buffer.append(new String(chunk, 0, read, "UTF-8"));
            }
            return buffer.toString();
        } finally {
            in.close();
        }
    }

    private void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    deleteTree(children[i]);
                }
            }
        }
        file.delete();
    }
}
