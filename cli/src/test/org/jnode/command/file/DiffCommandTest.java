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
        File a = file("a.txt", "hello\nworld\n");
        File b = file("b.txt", "hello\nworld\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(0, rc);
        assertEquals("", outBuffer.toString());
        assertEquals("", errBuffer.toString());
    }

    @Test
    public void differentFilesReturnOneAndPrintDifference() throws Exception {
        File a = file("a.txt", "hello\nworld\n");
        File b = file("b.txt", "hello\nthere\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2") >= 0);
        assertTrue(output.indexOf("< world") >= 0);
        assertTrue(output.indexOf("> there") >= 0);
    }

    @Test
    public void missingFileReturnsError() throws Exception {
        File a = new File(base, "missing.txt");
        File b = file("b.txt", "hello\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(2, rc);
        String errors = errBuffer.toString();
        assertTrue(errors.indexOf("missing.txt") >= 0);
    }

    @Test
    public void addedLineIsReported() throws Exception {
        File a = file("a.txt", "hello\n");
        File b = file("b.txt", "hello\nworld\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("1a2") >= 0);
        assertTrue(output.indexOf("> world") >= 0);
    }

    @Test
    public void removedLineIsReported() throws Exception {
        File a = file("a.txt", "hello\nworld\n");
        File b = file("b.txt", "hello\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2d1") >= 0);
        assertTrue(output.indexOf("< world") >= 0);
    }

    @Test
    public void fileWithoutTrailingNewlineDiffersFromFileWithTrailingNewline() throws Exception {
        File a = file("a.txt", "hello\nworld");
        File b = file("b.txt", "hello\nworld\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2") >= 0);
        assertTrue(output.indexOf("< world") >= 0);
        assertTrue(output.indexOf("\\ No newline at end of file") >= 0);
    }

    @Test
    public void unterminatedFinalLineWithEarlierEditShowsMarker() throws Exception {
        File a = file("a.txt", "hello\nworld\nfoo");
        File b = file("b.txt", "hello\nWorld\nfoo\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2,3c2,3") >= 0);
        assertTrue(output.indexOf("< world") >= 0);
        assertTrue(output.indexOf("< foo") >= 0);
        assertTrue(output.indexOf("> World") >= 0);
        assertTrue(output.indexOf("> foo") >= 0);
        assertEquals(1, countOccurrences(output, "\\ No newline at end of file"));
        assertTrue(output.indexOf("< foo") < output.indexOf("\\ No newline at end of file"));
    }

    @Test
    public void terminatedFinalLineAgainstUnterminatedWithEarlierEditShowsMarker() throws Exception {
        File a = file("a.txt", "hello\nworld\nfoo\n");
        File b = file("b.txt", "hello\nWorld\nfoo");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2,3c2,3") >= 0);
        assertEquals(1, countOccurrences(output, "\\ No newline at end of file"));
        assertTrue(output.indexOf("> foo") < output.indexOf("\\ No newline at end of file"));
    }

    @Test
    public void insertionAfterUnterminatedFinalLineShowsMarker() throws Exception {
        File a = file("a.txt", "x\nfoo");
        File b = file("b.txt", "x\nfoo\nbar\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2,3") >= 0);
        assertTrue(output.indexOf("< foo") >= 0);
        assertTrue(output.indexOf("> bar") >= 0);
        assertEquals(1, countOccurrences(output, "\\ No newline at end of file"));
    }

    @Test
    public void bothUnterminatedFinalLinesWithEarlierEditShowNoMarker() throws Exception {
        File a = file("a.txt", "hello\nworld\nfoo");
        File b = file("b.txt", "hello\nWorld\nfoo");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2") >= 0);
        assertEquals(-1, output.indexOf("\\ No newline at end of file"));
    }

    @Test
    public void fileWithTrailingNewlineDiffersFromFileWithoutTrailingNewline() throws Exception {
        File a = file("a.txt", "hello\nworld\n");
        File b = file("b.txt", "hello\nworld");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2") >= 0);
        assertTrue(output.indexOf("> world") >= 0);
        assertTrue(output.indexOf("\\ No newline at end of file") >= 0);
    }

    @Test
    public void singleLineFileDifferingOnlyByTrailingNewlineIsReported() throws Exception {
        File a = file("a.txt", "hello");
        File b = file("b.txt", "hello\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("1c1") >= 0);
        assertTrue(output.indexOf("\\ No newline at end of file") >= 0);
    }

    @Test
    public void filesDifferingOnlyByTrailingNewlineAndContentShowMarker() throws Exception {
        File a = file("a.txt", "hello\nworld");
        File b = file("b.txt", "hello\nthere\n");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(1, rc);
        String output = outBuffer.toString();
        assertTrue(output.indexOf("2c2") >= 0);
        assertTrue(output.indexOf("< world") >= 0);
        assertTrue(output.indexOf("> there") >= 0);
        assertTrue(output.indexOf("\\ No newline at end of file") >= 0);
    }

    @Test
    public void emptyFilesAreIdentical() throws Exception {
        File a = file("a.txt", "");
        File b = file("b.txt", "");
        int rc = DiffCommand.diff(a, b, out, err);
        out.flush();
        err.flush();
        assertEquals(0, rc);
        assertEquals("", outBuffer.toString());
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        int index = haystack.indexOf(needle, from);
        while (index >= 0) {
            count++;
            from = index + needle.length();
            index = haystack.indexOf(needle, from);
        }
        return count;
    }

    private File file(String name, String content) throws Exception {
        File f = new File(base, name);
        return file(f, content);
    }

    private File file(File f, String content) throws Exception {
        OutputStream os = null;
        try {
            os = new FileOutputStream(f);
            os.write(content.getBytes("US-ASCII"));
        } finally {
            if (os != null) {
                os.close();
            }
        }
        return f;
    }

    private void deleteTree(File path) {
        if (path == null || !path.exists()) {
            return;
        }
        if (path.isDirectory()) {
            File[] children = path.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    deleteTree(children[i]);
                }
            }
        }
        path.delete();
    }
}
