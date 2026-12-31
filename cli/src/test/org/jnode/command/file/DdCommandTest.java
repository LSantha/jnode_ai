/*
 * $Id$
 *
 * Copyright (C) 2026 JNode.org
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import org.jnode.nanoxml.XMLElement;
import org.jnode.shell.CommandLine;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.shell.syntax.SyntaxSpecLoader;
import org.jnode.shell.syntax.XMLSyntaxSpecAdapter;
import org.jnode.vm.VmExit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class DdCommandTest {

    private static final String DESCRIPTOR = "org.jnode.command.file.xml";
    private static final String[] SEARCH_PATHS = {
        "cli/descriptors", "descriptors", "all/build/descriptors"
    };

    private File base;
    private SyntaxBundle syntaxes;

    @Before
    public void setUp() throws Exception {
        base = new File(System.getProperty("java.io.tmpdir"),
                "ddcommandtest-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000000));
        assertTrue(base.mkdir());
        syntaxes = loadSyntaxes();
    }

    @After
    public void tearDown() {
        deleteTree(base);
    }

    @Test
    public void descriptorRegistersAlias() throws Exception {
        XMLElement plugin = loadDescriptor();
        List<XMLElement> extensions = childrenNamed(plugin, "extension");
        boolean found = false;
        for (int i = 0; i < extensions.size(); i++) {
            XMLElement extension = extensions.get(i);
            if (!"org.jnode.shell.aliases".equals(extension.getStringAttribute("point"))) {
                continue;
            }
            List<XMLElement> aliases = childrenNamed(extension, "alias");
            for (int j = 0; j < aliases.size(); j++) {
                XMLElement alias = aliases.get(j);
                if ("dd".equals(alias.getStringAttribute("name"))) {
                    assertEquals("org.jnode.command.file.DdCommand",
                            alias.getStringAttribute("class"));
                    found = true;
                }
            }
        }
        assertTrue("descriptor has no dd alias", found);
    }

    @Test
    public void copyFileWithBlockSizeAndCount() throws Exception {
        File input = file("a", "0123456789abcdef");
        File output = new File(base, "b");
        Output result = execute("if=" + input.getPath(), "of=" + output.getPath(),
                "bs=8", "count=1");
        assertEquals(0, result.status);
        assertEquals("01234567", readFile(output));
        assertTrue(result.err.contains("records in"));
        assertTrue(result.err.contains("records out"));
        assertTrue(result.err.contains("8 bytes copied"));
    }

    @Test
    public void copyWholeFileByDefault() throws Exception {
        File input = file("a", "the quick brown fox jumps over the lazy dog");
        File output = new File(base, "b");
        Output result = execute("if=" + input.getPath(), "of=" + output.getPath());
        assertEquals(0, result.status);
        assertEquals(readFile(input), readFile(output));
        assertTrue(result.err.contains(readFile(input).length() + " bytes copied"));
    }

    @Test
    public void existingOutputFileIsTruncated() throws Exception {
        File input = file("a", "short");
        File output = file("b", "this output file is much longer than the input");
        Output result = execute("if=" + input.getPath(), "of=" + output.getPath());
        assertEquals(0, result.status);
        assertEquals("short", readFile(output));
    }

    @Test
    public void missingInputPrintsErrorAndReturnsNonZero() throws Exception {
        File missing = new File(base, "nope");
        File output = new File(base, "b");
        Output result = execute("if=" + missing.getPath(), "of=" + output.getPath());
        assertEquals(1, result.status);
        assertTrue(result.err.contains(missing.getPath()));
        assertFalse(output.exists());
    }

    @Test
    public void stdinIsCopiedToStdoutByDefault() throws Exception {
        byte[] input = new byte[] { 0x00, 0x01, 0x02, (byte) 0xff, 0x10, 0x7f };
        Output result = execute(input);
        assertEquals(0, result.status);
        assertEquals(6, result.outBytes.length);
        assertEquals(0x00, result.outBytes[0] & 0xff);
        assertEquals(0xff, result.outBytes[3] & 0xff);
        assertTrue(result.err.contains("6 bytes copied"));
    }

    @Test
    public void skipSkipsLeadingBlocks() throws Exception {
        File input = file("a", "AAAABBBBCCCC");
        File output = new File(base, "b");
        Output result = execute("if=" + input.getPath(), "of=" + output.getPath(),
                "bs=4", "skip=1", "count=2");
        assertEquals(0, result.status);
        assertEquals("BBBBCCCC", readFile(output));
    }

    @Test
    public void invalidOperandPrintsErrorAndReturnsNonZero() throws Exception {
        Output result = execute("bogus");
        assertEquals(1, result.status);
        assertTrue(result.err.length() > 0);
    }

    @Test
    public void countStopsAfterRequestedBlocks() throws Exception {
        File input = file("a", "0123456789abcdef0123456789abcdef");
        File output = new File(base, "b");
        Output result = execute("if=" + input.getPath(), "of=" + output.getPath(),
                "bs=8", "count=2");
        assertEquals(0, result.status);
        assertEquals("0123456789abcdef", readFile(output));
        assertTrue(result.err.contains("2+0 records in"));
        assertTrue(result.err.contains("2+0 records out"));
        assertTrue(result.err.contains("16 bytes copied"));
    }

    @Test
    public void closeOutputStreamReturnsFailureWhenCloseThrows() {
        OutputStream failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
            }

            @Override
            public void close() throws IOException {
                throw new IOException("close blew up");
            }
        };
        IOException failure = DdCommand.closeOutputStream(failing);
        assertNotNull(failure);
        assertTrue(failure.getMessage().indexOf("close blew up") >= 0);
    }

    @Test
    public void closeOutputStreamReturnsNullWhenCloseSucceeds() {
        ByteArrayOutputStream ok = new ByteArrayOutputStream();
        assertNull(DdCommand.closeOutputStream(ok));
    }

    @Test
    public void ioFailurePrintsDdErrorAndReturnsNonZero() throws Exception {
        File input = file("a", "0123456789abcdef");
        Output result = execute("if=" + input.getPath(), "of=/dev/full", "bs=4");
        assertEquals(1, result.status);
        assertTrue(result.err.startsWith("dd: "));
    }

    private Output execute(String... words) throws Exception {
        return execute(new byte[0], words);
    }

    private Output execute(byte[] stdin, String... words) throws Exception {
        DdCommand cmd = new DdCommand();
        CommandLine commandLine = new CommandLine("dd", words);
        cmd.getArgumentBundle().parse(commandLine, syntaxes);
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        ByteArrayOutputStream errStream = new ByteArrayOutputStream();
        CommandIO[] ios = new CommandIO[] {
            new CommandInput(new ByteArrayInputStream(stdin)),
            new CommandOutput(outStream),
            new CommandOutput(errStream)};
        cmd.initialize(commandLine, ios);
        int status = 0;
        try {
            cmd.execute();
        } catch (VmExit exit) {
            status = exit.getStatus();
        }
        return new Output(status, outStream.toByteArray(),
                errStream.toString("UTF-8"));
    }

    private static SyntaxBundle loadSyntaxes() throws Exception {
        XMLElement plugin = loadDescriptor();
        XMLElement ddSyntax = null;
        List<XMLElement> extensions = childrenNamed(plugin, "extension");
        for (int i = 0; i < extensions.size() && ddSyntax == null; i++) {
            XMLElement extension = extensions.get(i);
            if (!"org.jnode.shell.syntaxes".equals(extension.getStringAttribute("point"))) {
                continue;
            }
            List<XMLElement> syntaxList = childrenNamed(extension, "syntax");
            for (int j = 0; j < syntaxList.size(); j++) {
                XMLElement candidate = syntaxList.get(j);
                if ("dd".equals(candidate.getStringAttribute("alias"))) {
                    ddSyntax = candidate;
                    break;
                }
            }
        }
        assertNotNull("descriptor has no dd syntax", ddSyntax);
        return new SyntaxSpecLoader().loadSyntax(new XMLSyntaxSpecAdapter(ddSyntax));
    }

    private static XMLElement loadDescriptor() throws Exception {
        File descriptor = findDescriptor();
        assertNotNull("cannot find " + DESCRIPTOR, descriptor);
        XMLElement plugin = new XMLElement();
        InputStream in = new FileInputStream(descriptor);
        try {
            plugin.parseFromReader(new InputStreamReader(in, "UTF-8"));
        } finally {
            in.close();
        }
        return plugin;
    }

    private static File findDescriptor() {
        String configured = System.getProperty("jnode.descriptors.dir");
        if (configured != null) {
            File candidate = new File(configured, DESCRIPTOR);
            if (candidate.isFile()) {
                return candidate;
            }
        }
        File dir = new File(System.getProperty("user.dir"));
        while (dir != null) {
            for (int i = 0; i < SEARCH_PATHS.length; i++) {
                File candidate = new File(dir, SEARCH_PATHS[i] + "/" + DESCRIPTOR);
                if (candidate.isFile()) {
                    return candidate;
                }
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static List<XMLElement> childrenNamed(XMLElement parent, String name) {
        List<XMLElement> result = new ArrayList<XMLElement>();
        List<XMLElement> children = parent.getChildren();
        for (int i = 0; i < children.size(); i++) {
            if (name.equals(children.get(i).getName())) {
                result.add(children.get(i));
            }
        }
        return result;
    }

    private File file(String name, String content) throws Exception {
        File file = new File(base, name);
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(content.getBytes("UTF-8"));
        } finally {
            out.close();
        }
        return file;
    }

    private String readFile(File file) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        InputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[8192];
            int n = in.read(buffer);
            while (n >= 0) {
                out.write(buffer, 0, n);
                n = in.read(buffer);
            }
        } finally {
            in.close();
        }
        return out.toString("UTF-8");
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

    private static final class Output {
        private final int status;
        private final byte[] outBytes;
        private final String err;

        Output(int status, byte[] outBytes, String err) {
            this.status = status;
            this.outBytes = outBytes;
            this.err = err;
        }
    }
}
