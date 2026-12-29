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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.URL;

import org.jnode.command.util.HttpUrlStream;
import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FlagArgument;
import org.jnode.shell.syntax.URLArgument;

public class WgetCommand extends AbstractCommand {
    private static final int BUFFER_SIZE = 8192;
    private static final int URL_TIMEOUT = 30000;
    
    private static final String help_debug = "if set, output debug information";
    private static final String help_url = "the source URL(s)";
    private static final String help_super = "Fetch the contents of one or more URLs.";
    private static final String DEFAULT_FILE_NAME = "index.html";
    private static final String fmt_get_file = "Getting file %s from url %s%n";
    private static final String err_get_file = "Cannot get %s: %s%n";
    private static final String err_write_file = "%s%n";
    
    private final FlagArgument argDebug;
    private final URLArgument argUrl;

    private PrintWriter out;
    private PrintWriter err;
    
    public WgetCommand() {
        super(help_super);
        argDebug = new FlagArgument("debug", Argument.OPTIONAL, help_debug);
        argUrl   = new URLArgument("url", Argument.MANDATORY + Argument.MULTIPLE, help_url);
        registerArguments(argUrl, argDebug);
    }

    public static void main(String[] args) throws Exception {
        new WgetCommand().execute(args);
    }
    
    @Override
    public void execute() throws Exception {
        this.out = getOutput().getPrintWriter();
        this.err = getError().getPrintWriter();
        boolean debug = argDebug.isSet();
        int errorCount = 0;
        for (URL url : argUrl.getValues()) {
            String filename = getLocalFileName(url);
            if (filename == null) {
                errorCount++;
            } else {
                try {
                    out.format(fmt_get_file, filename, url.toString());
                    get(url, filename);
                } catch (WriteFailure ex) {
                    if (debug) {
                        ex.printStackTrace(err);
                    }
                    err.format(err_write_file, ex.getMessage());
                    errorCount++;
                } catch (IOException ex) {
                    if (debug) {
                        ex.printStackTrace(err);
                    }
                    err.format(err_get_file, filename, ex.getLocalizedMessage());
                    errorCount++;
                }
            }
        }
        exit(errorCount > 0 ? 1 : 0);
    }

    /**
     * Extract file name from url to save it locally.
     * 
     * @param url the URL we need to fetch
     * @return an appropriate local filename
     * 
     * @throws Exception
     */
    protected String getLocalFileName(URL url) {
        return localFileNameForPath(url == null ? null : url.getPath());
    }

    static String localFileNameForPath(String path) {
        if (path == null || path.length() == 0 || path.endsWith("/")) {
            return DEFAULT_FILE_NAME;
        }
        int lastSlashIndex = path.lastIndexOf('/');
        String filename = lastSlashIndex >= 0 ? path.substring(lastSlashIndex + 1) : path;
        if (filename.length() == 0 || ".".equals(filename) || "..".equals(filename)) {
            return DEFAULT_FILE_NAME;
        }
        return filename;
    }

    static String writeFailureMessage(String localFileName, IOException ex) {
        String target = new File(localFileName).getAbsolutePath();
        String detail = ex == null ? null : ex.getLocalizedMessage();
        if (detail == null || detail.length() == 0) {
            detail = "target directory is not writable";
        }
        return "Cannot write " + target + ": " + detail
            + " (check that the target directory is writable, e.g. by running 'cd /jnode' first)";
    }

    static class WriteFailure extends IOException {
        private static final long serialVersionUID = 1L;

        WriteFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Use the URL's protocol handler to fetch the URL's contents and write it
     * to the local file.
     * 
     * @param url the URL to be fetched
     * @param localFileName the name of the destination file
     * 
     * @throws IOException
     */
    protected void get(URL url, String localFileName) throws IOException {
        InputStream is = null;
        FileOutputStream os = null;
        try {
            is = openUrlStream(url);
            try {
                os = new FileOutputStream(localFileName);
            } catch (IOException ex) {
                throw new WriteFailure(writeFailureMessage(localFileName, ex), ex);
            }
            byte[] buffer = new byte[BUFFER_SIZE];
            int numRead;
            long numWritten = 0;
            while ((numRead = is.read(buffer)) != -1) {
                os.write(buffer, 0, numRead);
                numWritten += numRead;
            }
            is.close();
        } finally {
            if (is != null) {
                is.close();
            }
            if (os != null) {
                os.close();
            }
        }
    }

    protected InputStream openUrlStream(URL url) throws IOException {
        return HttpUrlStream.openInputStream(url, URL_TIMEOUT);
    }
}
