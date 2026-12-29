/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation; either version 2.1 of the License, or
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

import org.junit.Test;

public class WgetCommandTest {

    @Test
    public void directoryUrlDefaultsToIndexHtml() throws Exception {
        WgetCommand cmd = new WgetCommand();
        assertEquals("index.html", cmd.getLocalFileName(new URL("http://example.com/")));
        assertEquals("index.html", cmd.getLocalFileName(new URL("http://example.com")));
        assertEquals("index.html", cmd.getLocalFileName(new URL("http://example.com/dir/sub/")));
    }

    @Test
    public void normalPathUsesLastSegment() throws Exception {
        WgetCommand cmd = new WgetCommand();
        assertEquals("s.js", cmd.getLocalFileName(new URL("http://example.com/s.js")));
        assertEquals("file.txt", cmd.getLocalFileName(new URL("http://example.com/a/b/file.txt")));
    }

    @Test
    public void queryStringIsNotPartOfFileName() throws Exception {
        WgetCommand cmd = new WgetCommand();
        assertEquals("s.js", cmd.getLocalFileName(new URL("http://example.com/s.js?v=1")));
    }

    @Test
    public void emptyPathDefaultsToIndexHtml() {
        assertEquals("index.html", WgetCommand.localFileNameForPath(null));
        assertEquals("index.html", WgetCommand.localFileNameForPath(""));
        assertEquals("index.html", WgetCommand.localFileNameForPath("/"));
    }

    @Test
    public void writeFailureMessageNamesTargetPath() {
        String message = WgetCommand.writeFailureMessage("/s.js", new IOException("s.js (Not allowed)"));
        assertTrue(message.startsWith("Cannot write /s.js: s.js (Not allowed)"));
        assertTrue(message.contains("target directory is writable"));
    }

    @Test
    public void getReportsUnwritableTargetPath() throws Exception {
        StubCommand cmd = new StubCommand();
        try {
            cmd.get(new URL("http://example.com/s.js"), "/jnode-no-such-dir-1034/s.js");
            fail("expected a write failure for a missing target directory");
        } catch (IOException ex) {
            assertTrue(ex.getMessage().startsWith("Cannot write /jnode-no-such-dir-1034/s.js: "));
            assertTrue(ex.getMessage().contains("target directory is writable"));
        }
    }

    private static class StubCommand extends WgetCommand {
        @Override
        protected InputStream openUrlStream(URL url) throws IOException {
            return new ByteArrayInputStream(new byte[0]);
        }
    }
}
