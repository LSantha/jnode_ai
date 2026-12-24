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
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * A {@link Path} for the JNode file system provider.
 *
 * <p>The path is kept as a normalized string using '/' as separator. It is a
 * plain name-based path: no file system access happens until an operation
 * needs it, and all operations are delegated to {@link java.io.File}, which is
 * the view of the JNode file system service.</p>
 */
public final class JNodePath implements Path {

    private static final String SEPARATOR = "/";

    private final JNodeFileSystem fs;
    private final String path;

    JNodePath(JNodeFileSystem fs, String path) {
        if (path == null) {
            throw new NullPointerException("path");
        }
        this.fs = fs;
        this.path = clean(path);
    }

    /**
     * Collapses duplicate separators and drops a trailing separator (except
     * for the root). Does not touch "." or ".." (that is {@link #normalize()}).
     */
    private static String clean(String input) {
        if (input.indexOf((char) 0) >= 0) {
            throw new InvalidPathException(input, "Nul character not allowed");
        }
        final StringBuilder sb = new StringBuilder(input.length());
        boolean previousWasSeparator = false;
        for (int i = 0; i < input.length(); i++) {
            final char c = input.charAt(i);
            if (c == '/') {
                if (!previousWasSeparator) {
                    sb.append(c);
                }
                previousWasSeparator = true;
            } else {
                sb.append(c);
                previousWasSeparator = false;
            }
        }
        while ((sb.length() > 1) && (sb.charAt(sb.length() - 1) == '/')) {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }

    JNodeFileSystem getFs() {
        return fs;
    }

    String getPathString() {
        return path;
    }

    private String[] segments() {
        final List<String> list = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= path.length(); i++) {
            if ((i == path.length()) || (path.charAt(i) == '/')) {
                if (i > start) {
                    list.add(path.substring(start, i));
                }
                start = i + 1;
            }
        }
        return list.toArray(new String[list.size()]);
    }

    private static String join(List<String> parts) {
        final StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(part);
        }
        return sb.toString();
    }

    private JNodePath toJNodePath(Path other) {
        if (!(other instanceof JNodePath) || (((JNodePath) other).fs != fs)) {
            throw new IllegalArgumentException("Path is not of this file system: " + other);
        }
        return (JNodePath) other;
    }

    @Override
    public JNodeFileSystem getFileSystem() {
        return fs;
    }

    /**
     * A JNode path has a single root ("/"). Relative paths have no root.
     */
    @Override
    public Path getRoot() {
        if (isAbsolute()) {
            return new JNodePath(fs, SEPARATOR);
        }
        return null;
    }

    @Override
    public Path getFileName() {
        final String[] names = segments();
        if (names.length == 0) {
            return null;
        }
        return new JNodePath(fs, names[names.length - 1]);
    }

    @Override
    public Path getParent() {
        if (path.isEmpty() || path.equals(SEPARATOR)) {
            return null;
        }
        final int lastSeparator = path.lastIndexOf('/');
        if (lastSeparator < 0) {
            // A single-segment relative path has no parent (JDK 8 Path contract).
            return null;
        }
        if (lastSeparator == 0) {
            return new JNodePath(fs, SEPARATOR);
        }
        return new JNodePath(fs, path.substring(0, lastSeparator));
    }

    @Override
    public int getNameCount() {
        return segments().length;
    }

    @Override
    public Path getName(int index) {
        final String[] names = segments();
        if ((index < 0) || (index >= names.length)) {
            throw new IllegalArgumentException("index: " + index);
        }
        return new JNodePath(fs, names[index]);
    }

    @Override
    public Path subpath(int beginIndex, int endIndex) {
        final String[] names = segments();
        if ((beginIndex < 0) || (beginIndex >= names.length) ||
            (endIndex > names.length) || (beginIndex >= endIndex)) {
            throw new IllegalArgumentException("beginIndex: " + beginIndex +
                ", endIndex: " + endIndex);
        }
        final List<String> parts = new ArrayList<String>();
        for (int i = beginIndex; i < endIndex; i++) {
            parts.add(names[i]);
        }
        return new JNodePath(fs, join(parts));
    }

    @Override
    public boolean startsWith(Path other) {
        final JNodePath that = toJNodePath(other);
        final String[] mine = segments();
        final String[] theirs = that.segments();
        if (theirs.length > mine.length) {
            return false;
        }
        if (that.isAbsolute() && !isAbsolute()) {
            return false;
        }
        for (int i = 0; i < theirs.length; i++) {
            if (!mine[i].equals(theirs[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean startsWith(String other) {
        return startsWith(new JNodePath(fs, other));
    }

    @Override
    public boolean endsWith(Path other) {
        final JNodePath that = toJNodePath(other);
        final String[] mine = segments();
        final String[] theirs = that.segments();
        if (theirs.length > mine.length) {
            return false;
        }
        if (that.isAbsolute() && !isAbsolute()) {
            return false;
        }
        int j = mine.length - 1;
        for (int i = theirs.length - 1; i >= 0; i--, j--) {
            if (!mine[j].equals(theirs[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean endsWith(String other) {
        return endsWith(new JNodePath(fs, other));
    }

    @Override
    public Path normalize() {
        final String[] names = segments();
        final List<String> result = new ArrayList<String>();
        for (String name : names) {
            if (name.equals(".")) {
                continue;
            }
            if (name.equals("..")) {
                if (!result.isEmpty() && !result.get(result.size() - 1).equals("..")) {
                    result.remove(result.size() - 1);
                    continue;
                }
                if (!isAbsolute()) {
                    result.add(name);
                }
                continue;
            }
            result.add(name);
        }
        final String joined = join(result);
        if (isAbsolute()) {
            return new JNodePath(fs, SEPARATOR + joined);
        }
        return new JNodePath(fs, joined);
    }

    @Override
    public Path resolve(Path other) {
        final JNodePath that = toJNodePath(other);
        if (that.isAbsolute() || path.isEmpty()) {
            return that;
        }
        if (that.path.isEmpty()) {
            return this;
        }
        return new JNodePath(fs, path + SEPARATOR + that.path);
    }

    @Override
    public Path resolve(String other) {
        return resolve(new JNodePath(fs, other));
    }

    @Override
    public Path resolveSibling(Path other) {
        final Path parent = getParent();
        if (parent == null) {
            return other;
        }
        return parent.resolve(other);
    }

    @Override
    public Path resolveSibling(String other) {
        return resolveSibling(new JNodePath(fs, other));
    }

    @Override
    public Path relativize(Path other) {
        final JNodePath that = toJNodePath(other);
        if (isAbsolute() != that.isAbsolute()) {
            throw new IllegalArgumentException("'other' is different type of Path");
        }
        final String[] mine = segments();
        final String[] theirs = that.segments();
        int common = 0;
        final int max = Math.min(mine.length, theirs.length);
        while ((common < max) && mine[common].equals(theirs[common])) {
            common++;
        }
        final List<String> parts = new ArrayList<String>();
        for (int i = common; i < mine.length; i++) {
            parts.add("..");
        }
        for (int i = common; i < theirs.length; i++) {
            parts.add(theirs[i]);
        }
        return new JNodePath(fs, join(parts));
    }

    @Override
    public URI toUri() {
        try {
            return new URI("file", null, ((JNodePath) toAbsolutePath()).getPathString(), null);
        } catch (URISyntaxException ex) {
            throw new AssertionError(ex);
        }
    }

    @Override
    public Path toAbsolutePath() {
        if (isAbsolute()) {
            return this;
        }
        return new JNodePath(fs, new File(path).getAbsolutePath());
    }

    @Override
    public Path toRealPath(LinkOption... options) throws IOException {
        for (LinkOption option : options) {
            if (option == LinkOption.NOFOLLOW_LINKS) {
                return toAbsolutePath().normalize();
            }
        }
        return new JNodePath(fs, new File(path).getCanonicalPath());
    }

    @Override
    public File toFile() {
        return new File(path);
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events,
                             WatchEvent.Modifier... modifiers) {
        throw new UnsupportedOperationException("WatchService is not supported");
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>... events) {
        return register(watcher, events, new WatchEvent.Modifier[0]);
    }

    @Override
    public Iterator<Path> iterator() {
        final String[] names = segments();
        return new Iterator<Path>() {
            private int index;

            @Override
            public boolean hasNext() {
                return index < names.length;
            }

            @Override
            public Path next() {
                if (index >= names.length) {
                    throw new NoSuchElementException();
                }
                return new JNodePath(fs, names[index++]);
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Override
    public int compareTo(Path other) {
        if (!(other instanceof JNodePath)) {
            throw new ClassCastException();
        }
        return path.compareTo(((JNodePath) other).path);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof JNodePath)) {
            return false;
        }
        final JNodePath that = (JNodePath) other;
        return (fs == that.fs) && path.equals(that.path);
    }

    @Override
    public int hashCode() {
        return path.hashCode() ^ fs.hashCode();
    }

    @Override
    public String toString() {
        return path;
    }

    @Override
    public boolean isAbsolute() {
        return path.startsWith(SEPARATOR);
    }
}
