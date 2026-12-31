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

import java.io.File;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FileArgument;

public class StatCommand extends AbstractCommand {

    private static final String HELP_FILES = "the files or directories to report on";
    private static final String HELP_SUPER = "Display file or directory status";
    private static final String FMT_ERROR = "stat: cannot stat '%s': No such file or directory%n";
    private static final String TYPE_FILE = "regular file";
    private static final String TYPE_DIRECTORY = "directory";
    private static final String TYPE_OTHER = "other";
    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private final FileArgument argFiles;

    public StatCommand() {
        super(HELP_SUPER);
        argFiles = new FileArgument("files", Argument.MANDATORY | Argument.MULTIPLE, HELP_FILES);
        registerArguments(argFiles);
    }

    public static void main(String[] args) throws Exception {
        new StatCommand().execute(args);
    }

    @Override
    public void execute() {
        PrintWriter out = getOutput().getPrintWriter();
        PrintWriter err = getError().getPrintWriter();
        if (!printStats(argFiles.getValues(), out, err)) {
            exit(1);
        }
    }

    static boolean printStats(File[] files, PrintWriter out, PrintWriter err) {
        boolean ok = true;
        boolean printed = false;
        SimpleDateFormat dateFormat = new SimpleDateFormat(DATE_PATTERN);
        for (File file : files) {
            if (!file.exists()) {
                err.format(FMT_ERROR, file.getPath());
                ok = false;
                continue;
            }
            if (printed) {
                out.println();
            }
            out.println("File: " + file.getPath());
            out.println("Type: " + getType(file));
            out.println("Size: " + file.length() + " bytes");
            out.println("Modified: " + dateFormat.format(new Date(file.lastModified())));
            printed = true;
        }
        return ok;
    }

    private static String getType(File file) {
        if (file.isDirectory()) {
            return TYPE_DIRECTORY;
        }
        if (file.isFile()) {
            return TYPE_FILE;
        }
        return TYPE_OTHER;
    }
}
