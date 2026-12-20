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
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The {@link FileSystem} of the JNode file system provider.
 *
 * <p>There is a single file system for the "file" scheme, rooted at "/", and
 * its file operations are the ones of {@link java.io.File}, i.e. the JNode
 * file system service.</p>
 */
public final class JNodeFileSystem extends FileSystem {

    private static final String SEPARATOR = "/";
    private static final Set<String> SUPPORTED_VIEWS =
        new HashSet<String>(Arrays.asList("basic"));

    private final JNodeFileSystemProvider provider;

    JNodeFileSystem(JNodeFileSystemProvider provider) {
        this.provider = provider;
    }

    @Override
    public JNodeFileSystemProvider provider() {
        return provider;
    }

    @Override
    public void close() throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return false;
    }

    @Override
    public String getSeparator() {
        return SEPARATOR;
    }

    @Override
    public Iterable<Path> getRootDirectories() {
        final List<Path> roots = new ArrayList<Path>();
        final File[] fileRoots = File.listRoots();
        if ((fileRoots == null) || (fileRoots.length == 0)) {
            roots.add(new JNodePath(this, SEPARATOR));
        } else {
            for (File root : fileRoots) {
                roots.add(new JNodePath(this, root.getPath()));
            }
        }
        return roots;
    }

    @Override
    public Iterable<FileStore> getFileStores() {
        final List<FileStore> stores = new ArrayList<FileStore>();
        stores.add(new JNodeFileStore());
        return stores;
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
        return java.util.Collections.unmodifiableSet(SUPPORTED_VIEWS);
    }

    @Override
    public JNodePath getPath(String first, String... more) {
        final StringBuilder sb = new StringBuilder(first);
        for (String part : more) {
            if ((sb.length() > 0) && (sb.charAt(sb.length() - 1) != '/')) {
                sb.append(SEPARATOR);
            }
            sb.append(part);
        }
        return new JNodePath(this, sb.toString());
    }

    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
        final int colon = syntaxAndPattern.indexOf(':');
        if ((colon <= 0) || (colon == syntaxAndPattern.length() - 1)) {
            throw new IllegalArgumentException("syntaxAndPattern: " + syntaxAndPattern);
        }
        final String syntax = syntaxAndPattern.substring(0, colon);
        final String input = syntaxAndPattern.substring(colon + 1);
        final Pattern pattern;
        if (syntax.equals("regex")) {
            pattern = Pattern.compile(input);
        } else if (syntax.equals("glob")) {
            pattern = Pattern.compile(globToRegex(input));
        } else {
            throw new UnsupportedOperationException("Syntax '" + syntax + "' not recognized");
        }
        return new PathMatcher() {
            @Override
            public boolean matches(Path path) {
                return pattern.matcher(path.toString()).matches();
            }
        };
    }

    /**
     * Converts a (simple) glob expression to a regular expression.
     * Supports '*' and '**' (any characters), '?' (one character) and
     * character classes in brackets.
     */
    static String globToRegex(String glob) {
        final StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < glob.length()) {
            final char c = glob.charAt(i);
            switch (c) {
                case '*':
                    if (((i + 1) < glob.length()) && (glob.charAt(i + 1) == '*')) {
                        sb.append(".*");
                        i++;
                    } else {
                        sb.append("[^/]*");
                    }
                    break;
                case '?':
                    sb.append("[^/]");
                    break;
                case '[':
                    sb.append(c);
                    i++;
                    while ((i < glob.length()) && (glob.charAt(i) != ']')) {
                        char b = glob.charAt(i);
                        if ((b == '\\') || (b == '^')) {
                            sb.append('\\');
                        }
                        sb.append(b);
                        i++;
                    }
                    if (i < glob.length()) {
                        sb.append(']');
                    } else {
                        throw new IllegalArgumentException("Missing ']' in glob: " + glob);
                    }
                    break;
                case '\\':
                    if ((i + 1) < glob.length()) {
                        sb.append(Pattern.quote(String.valueOf(glob.charAt(++i))));
                    }
                    break;
                default:
                    if ("\\.[]{}()+-^$|".indexOf(c) >= 0) {
                        sb.append('\\');
                    }
                    sb.append(c);
            }
            i++;
        }
        return sb.toString();
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
        throw new UnsupportedOperationException();
    }

    @Override
    public WatchService newWatchService() throws IOException {
        throw new UnsupportedOperationException("WatchService is not supported");
    }
}
