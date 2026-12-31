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
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class DiffCommandTest {

    private File base;
    private StringWriter outBuffer;
    private StringWriter errBuffer;
    private PrintWriter out;
    private PrintWriter err;

    @Before
    public void setUp() throws Exception {
        base = new File(System.getProperty("java.io.tmpdir"),
                "diffcommandtest-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000000));
        assertTrue(base.mkdir());
        outBuffer = new StringWriter();
        errBuffer = new StringWriter();
        out = new PrintWriter(outBuffer);
        err = new PrintWriter(errBuffer);
    }

    @After
    public void tearDown() {
        deleteTree(base);
    }

    @Test
    public void identicalFilesReturnZeroAndNoOutput() throws Exception {
        File a = file("a", "one\n" + "two\n");
        File b = file("b", "one\n" + "two\n");
        int rc = DiffCommand.diffFiles(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(0, rc);
        assertEquals("", outBuffer.toString());
        assertEquals("", errBuffer.toString());
    }

    @Test
    public void differentFilesReturnOneAndPrintDifference() throws Exception {
        File a = file("a", "one\n" + "two\n");
        File b = file("b", "one\n" + "TWO\n");
        int rc = DiffCommand.diffFiles(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String text = outBuffer.toString();
        assertTrue(text.indexOf("2c2") >= 0);
        assertTrue(text.indexOf("< two") >= 0);
        assertTrue(text.indexOf("> TWO") >= 0);
    }

    @Test
    public void missingFileReturnsError() throws Exception {
        File a = file("a", "one\n");
        File missing = new File(base, "missing");
        int rc = DiffCommand.diffFiles(a, missing, out, err);
        out.flush();
        err.flush();
        assertEquals(2, rc);
        assertTrue(errBuffer.toString().indexOf("missing") >= 0);
    }

    @Test
    public void missingOperandReturnsError() throws Exception {
        File a = file("a", "one\n");
        int rc = DiffCommand.diffFiles(a, null, out, err);
        out.flush();
        err.flush();
        assertEquals(2, rc);
        assertTrue(errBuffer.toString().length() > 0);
    }

    @Test
    public void extraTrailingLinesAreReported() throws Exception {
        File a = file("a", "one\n");
        File b = file("b", "one\n" + "two\n");
        int rc = DiffCommand.diffFiles(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String text = outBuffer.toString();
        assertTrue(text.indexOf("> two") >= 0);
    }

    @Test
    public void binaryBytesDoNotCrash() throws Exception {
        File a = binaryFile("a", new byte[] {0x00, 0x01, 0x02, 0x0A});
        File b = binaryFile("b", new byte[] {0x00, 0x01, 0x03, 0x0A});
        int rc = DiffCommand.diffFiles(a, b, out, err);
        out.flush();
        err.flush();
        assertTrue(rc == 1 || rc == 0);
    }

    private File file(String name, String content) throws Exception {
        return file(new File(base, name), content);
    }

    private File file(File file, String content) throws Exception {
        OutputStream s = null;
        try {
            s = new FileOutputStream(file);
            s.write(content.getBytes("UTF-8"));
            s.flush();
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (IOException ex) {
                    // ignore
                }
            }
        }
        return file;
    }

    private File binaryFile(String name, byte[] content) throws Exception {
        File file = new File(base, name);
        OutputStream s = null;
        try {
            s = new FileOutputStream(file);
            s.write(content);
            s.flush();
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (IOException ex) {
                    // ignore
                }
            }
        }
        return file;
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
