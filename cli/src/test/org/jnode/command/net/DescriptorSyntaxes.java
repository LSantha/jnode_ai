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

package org.jnode.command.net;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

import org.jnode.nanoxml.XMLElement;
import org.jnode.shell.syntax.SyntaxBundle;
import org.jnode.shell.syntax.SyntaxSpecLoader;
import org.jnode.shell.syntax.XMLSyntaxSpecAdapter;

final class DescriptorSyntaxes {

    private static final String DESCRIPTOR = "org.jnode.command.net.xml";
    private static final String[] SEARCH_PATHS = {
        "cli/descriptors", "descriptors", "all/build/descriptors"
    };

    private DescriptorSyntaxes() {
    }

    static SyntaxBundle load(String alias) throws Exception {
        final File descriptor = findDescriptor();
        if (descriptor == null) {
            throw new IllegalStateException("cannot find " + DESCRIPTOR);
        }
        final XMLElement plugin = new XMLElement();
        final InputStream in = new FileInputStream(descriptor);
        try {
            plugin.parseFromReader(new InputStreamReader(in, "UTF-8"));
        } finally {
            in.close();
        }
        final XMLElement syntax = findSyntax(plugin, alias);
        if (syntax == null) {
            throw new IllegalStateException("no '" + alias + "' syntax in " + DESCRIPTOR);
        }
        return new SyntaxSpecLoader().loadSyntax(new XMLSyntaxSpecAdapter(syntax));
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
}
