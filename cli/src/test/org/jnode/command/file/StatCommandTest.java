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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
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

public class StatCommandTest {

    private static final String DESCRIPTOR = "org.jnode.command.file.xml";
    private static final String[] SEARCH_PATHS = {
        "cli/descriptors", "descriptors", "all/build/descriptors"
    };

    private File base;
    private SyntaxBundle syntaxes;

    @Before
    public void setUp() throws Exception {
        base = new File(System.getProperty("java.io.tmpdir"),
                "statcommandtest-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000000));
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
                if ("stat".equals(alias.getStringAttribute("name"))) {
                    assertEquals("org.jnode.command.file.StatCommand",
                            alias.getStringAttribute("class"));
                    found = true;
                }
            }
        }
        assertTrue("descriptor has no stat alias", found);
    }

    @Test
    public void regularFileReportsSizeAndModificationTime() throws Exception {
        File file = file("hello.txt", "hello");
        Output result = execute(file.getPath());
        assertEquals(0, result.status);
        assertTrue(result.out.contains("File: " + file.getPath()));
        assertTrue(result.out.contains("Type: regular file"));
        assertTrue(result.out.contains("Size: 5 bytes"));
        assertTrue(result.out.contains("Modified: "));
        assertFalse(result.out.contains("1970-01-01"));
        assertEquals("", result.err);
    }

    @Test
    public void directoryIsReportedAsDirectory() throws Exception {
        File dir = dir("sub");
        Output result = execute(dir.getPath());
        assertEquals(0, result.status);
        assertTrue(result.out.contains("File: " + dir.getPath()));
        assertTrue(result.out.contains("Type: directory"));
        assertTrue(result.out.contains("Size: "));
        assertTrue(result.out.contains("Modified: "));
    }

    @Test
    public void multipleOperandsAreAllReported() throws Exception {
        File file = file("a.txt", "abc");
        File dir = dir("b");
        Output result = execute(file.getPath(), dir.getPath());
        assertEquals(0, result.status);
        assertTrue(result.out.contains("File: " + file.getPath()));
        assertTrue(result.out.contains("Type: regular file"));
        assertTrue(result.out.contains("Size: 3 bytes"));
        assertTrue(result.out.contains("File: " + dir.getPath()));
        assertTrue(result.out.contains("Type: directory"));
        assertEquals("", result.err);
    }

    @Test
    public void missingFilePrintsErrorAndReturnsNonZero() throws Exception {
        File missing = new File(base, "nope");
        Output result = execute(missing.getPath());
        assertEquals(1, result.status);
        assertTrue(result.err.contains(missing.getPath()));
        assertTrue(result.err.contains("No such file or directory"));
        assertEquals("", result.out);
    }

    @Test
    public void missingFileDoesNotHideOtherOperands() throws Exception {
        File file = file("present.txt", "data");
        File missing = new File(base, "nope");
        Output result = execute(missing.getPath(), file.getPath());
        assertEquals(1, result.status);
        assertTrue(result.err.contains(missing.getPath()));
        assertTrue(result.out.contains("File: " + file.getPath()));
        assertTrue(result.out.contains("Size: 4 bytes"));
    }

    private Output execute(String... words) throws Exception {
        StatCommand cmd = new StatCommand();
        CommandLine commandLine = new CommandLine("stat", words);
        cmd.getArgumentBundle().parse(commandLine, syntaxes);
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        ByteArrayOutputStream errStream = new ByteArrayOutputStream();
        CommandIO[] ios = new CommandIO[] {
            new CommandInput(new ByteArrayInputStream(new byte[0])),
            new CommandOutput(outStream),
            new CommandOutput(errStream)};
        cmd.initialize(commandLine, ios);
        int status = 0;
        try {
            cmd.execute();
        } catch (VmExit exit) {
            status = exit.getStatus();
        }
        return new Output(status, outStream.toString("UTF-8"), errStream.toString("UTF-8"));
    }

    private static SyntaxBundle loadSyntaxes() throws Exception {
        XMLElement plugin = loadDescriptor();
        XMLElement statSyntax = null;
        List<XMLElement> extensions = childrenNamed(plugin, "extension");
        for (int i = 0; i < extensions.size() && statSyntax == null; i++) {
            XMLElement extension = extensions.get(i);
            if (!"org.jnode.shell.syntaxes".equals(extension.getStringAttribute("point"))) {
                continue;
            }
            List<XMLElement> syntaxList = childrenNamed(extension, "syntax");
            for (int j = 0; j < syntaxList.size(); j++) {
                XMLElement candidate = syntaxList.get(j);
                if ("stat".equals(candidate.getStringAttribute("alias"))) {
                    statSyntax = candidate;
                    break;
                }
            }
        }
        assertNotNull("descriptor has no stat syntax", statSyntax);
        return new SyntaxSpecLoader().loadSyntax(new XMLSyntaxSpecAdapter(statSyntax));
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
        File dir = new File(base, name);
        assertTrue(dir.mkdir());
        return dir;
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
        private final String out;
        private final String err;

        Output(int status, String out, String err) {
            this.status = status;
            this.out = out;
            this.err = err;
        }
    }
}
