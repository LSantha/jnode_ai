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

package org.jnode.command.common;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

import org.jnode.nanoxml.XMLElement;
import org.jnode.shell.CommandLine;
import org.jnode.shell.syntax.ArgumentBundle;
import org.jnode.shell.syntax.StringArgument;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.shell.syntax.SyntaxSpecLoader;
import org.jnode.shell.syntax.XMLSyntaxSpecAdapter;
import org.junit.Before;
import org.junit.Test;

public class TimeCommandTest {

    private static final String DESCRIPTOR = "org.jnode.command.common.xml";

    private static final String[] SEARCH_PATHS = {
        "cli/descriptors", "descriptors", "all/build/descriptors"
    };

    private SyntaxBundle syntaxes;

    @Before
    public void setUp() throws Exception {
        final File descriptor = findDescriptor();
        assertTrue("cannot find " + DESCRIPTOR, descriptor != null);
        final XMLElement plugin = new XMLElement();
        final InputStream in = new FileInputStream(descriptor);
        try {
            plugin.parseFromReader(new InputStreamReader(in, "UTF-8"));
        } finally {
            in.close();
        }
        final XMLElement timeSyntax = findSyntax(plugin, "time");
        assertTrue("the descriptor has no 'time' syntax", timeSyntax != null);
        syntaxes = new SyntaxSpecLoader().loadSyntax(new XMLSyntaxSpecAdapter(timeSyntax));
    }

    private static File findDescriptor() {
        final String configured = System.getProperty("jnode.descriptors.dir");
        if (configured != null) {
            final File candidate = new File(configured, DESCRIPTOR);
            if (candidate.isFile()) {
                return candidate;
            }
        }
        File dir = new File(System.getProperty("user.dir"));
        while (dir != null) {
            for (int i = 0; i < SEARCH_PATHS.length; i++) {
                final File candidate = new File(dir, SEARCH_PATHS[i] + "/" + DESCRIPTOR);
                if (candidate.isFile()) {
                    return candidate;
                }
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static XMLElement findSyntax(XMLElement plugin, String alias) {
        final List<XMLElement> extensions = childrenNamed(plugin, "extension");
        for (int i = 0; i < extensions.size(); i++) {
            if (!"org.jnode.shell.syntaxes".equals(extensions.get(i).getStringAttribute("point"))) {
                continue;
            }
            final List<XMLElement> syntaxes = childrenNamed(extensions.get(i), "syntax");
            for (int j = 0; j < syntaxes.size(); j++) {
                if (alias.equals(syntaxes.get(j).getStringAttribute("alias"))) {
                    return syntaxes.get(j);
                }
            }
        }
        return null;
    }

    private static List<XMLElement> childrenNamed(XMLElement parent, String name) {
        final List<XMLElement> result = new ArrayList<XMLElement>();
        final List<XMLElement> children = parent.getChildren();
        for (int i = 0; i < children.size(); i++) {
            if (name.equals(children.get(i).getName())) {
                result.add(children.get(i));
            }
        }
        return result;
    }

    private StringArgument parseCommand(TimeCommand command, String... words) throws Exception {
        ArgumentBundle bundle = command.getArgumentBundle();
        bundle.setStatus(ArgumentBundle.UNPARSED);
        bundle.clear();
        bundle.parse(new CommandLine("time", words), syntaxes);
        return (StringArgument) bundle.getArgument("command");
    }

    @Test
    public void testCommandArgumentAcceptsAnyCommand() throws Exception {
        TimeCommand command = new TimeCommand();
        assertEquals("echo", parseCommand(command, "echo", "hello").getValue());
        assertEquals("org.jnode.command.common.EchoCommand",
                parseCommand(command, "org.jnode.command.common.EchoCommand", "hello").getValue());
        assertEquals("sleep", parseCommand(command, "sleep", "1").getValue());
    }

    @Test
    public void testArgumentsPreservedVerbatim() throws Exception {
        TimeCommand command = new TimeCommand();
        parseCommand(command, "echo", "a  b", "a;b", "");
        StringArgument args = (StringArgument) command.getArgumentBundle().getArgument("args");
        assertArrayEquals(new String[] {"a  b", "a;b", ""}, args.getValues());
    }

    @Test
    public void testBuildCommandLinePreservesArgumentBoundaries() {
        String[] args = new String[] {"hello", "a  b", "a;b", "", "-n"};
        CommandLine cmdLine = TimeCommand.buildCommandLine("echo", args, null);
        assertEquals("echo", cmdLine.getCommandName());
        assertArrayEquals(args, cmdLine.getArguments());
    }

    @Test
    public void testGetRuntime() {
        TimeCommand command = new TimeCommand();
        assertEquals("  0ms", command.getRuntime(0));
        assertEquals(" 1.500s", command.getRuntime(1500));
        assertEquals(" 1: 1.  0s", command.getRuntime(61000));
        assertEquals(" 1: 0: 0.  0s", command.getRuntime(3600000));
    }
}
