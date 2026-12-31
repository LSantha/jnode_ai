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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FileArgument;

/**
 * Compare two files line by line.
 *
 * @author Levente S\u00e1ntha
 */
public class DiffCommand extends AbstractCommand {

    private static final String HELP_SUPER = "Compare two files line by line";
    private static final String HELP_FILE = "a file to compare";
    private static final String ERR_MISSING = "diff: missing operand%n";
    private static final String ERR_NOT_FILE = "diff: %s: No such file or not a regular file%n";
    private static final String ERR_READ = "diff: %s: %s%n";

    private final FileArgument file1Arg;
    private final FileArgument file2Arg;

    public DiffCommand() {
        super(HELP_SUPER);
        file1Arg = new FileArgument("file1", Argument.MANDATORY | Argument.EXISTING, HELP_FILE);
        file2Arg = new FileArgument("file2", Argument.MANDATORY | Argument.EXISTING, HELP_FILE);
        registerArguments(file1Arg, file2Arg);
    }

    public static void main(String[] args) throws Exception {
        new DiffCommand().execute(args);
    }

    @Override
    public void execute() throws IOException {
        File file1 = file1Arg.getValue();
        File file2 = file2Arg.getValue();
        PrintWriter out = getOutput().getPrintWriter();
        PrintWriter err = getError().getPrintWriter();
        int rc = diffFiles(file1, file2, out, err);
        out.flush();
        err.flush();
        if (rc != 0) {
            exit(rc);
        }
    }

    static int diffFiles(File file1, File file2, PrintWriter out, PrintWriter err) {
        if (file1 == null || file2 == null) {
            err.format(ERR_MISSING);
            return 2;
        }
        if (!file1.isFile()) {
            err.format(ERR_NOT_FILE, file1);
            return 2;
        }
        if (!file2.isFile()) {
            err.format(ERR_NOT_FILE, file2);
            return 2;
        }

        BufferedReader r1 = null;
        BufferedReader r2 = null;
        boolean different = false;
        try {
            r1 = new BufferedReader(new InputStreamReader(new FileInputStream(file1)));
            r2 = new BufferedReader(new InputStreamReader(new FileInputStream(file2)));

            int lineNo = 1;
            while (true) {
                String l1 = r1.readLine();
                String l2 = r2.readLine();
                if (l1 == null && l2 == null) {
                    break;
                }
                if (l1 == null) {
                    different = true;
                    out.format("%da%d%n", lineNo - 1, lineNo);
                    out.format("> %s%n", l2);
                    lineNo++;
                    // drain remaining lines from file2
                    String extra;
                    int addLine = lineNo;
                    while ((extra = r2.readLine()) != null) {
                        out.format("%da%d%n", lineNo - 1, addLine);
                        out.format("> %s%n", extra);
                        addLine++;
                    }
                    break;
                }
                if (l2 == null) {
                    different = true;
                    out.format("%dd%d%n", lineNo, lineNo - 1);
                    out.format("< %s%n", l1);
                    // drain remaining lines from file1
                    String extra;
                    int delLine = lineNo + 1;
                    while ((extra = r1.readLine()) != null) {
                        out.format("%dd%d%n", delLine, lineNo - 1);
                        out.format("< %s%n", extra);
                        delLine++;
                    }
                    break;
                }
                if (!l1.equals(l2)) {
                    different = true;
                    out.format("%dc%d%n", lineNo, lineNo);
                    out.format("< %s%n", l1);
                    out.println("---");
                    out.format("> %s%n", l2);
                }
                lineNo++;
            }
        } catch (IOException e) {
            String name = file1.getPath();
            err.format(ERR_READ, name, e.getMessage());
            return 2;
        } finally {
            closeQuietly(r1);
            closeQuietly(r2);
        }
        return different ? 1 : 0;
    }

    private static void closeQuietly(BufferedReader r) {
        if (r != null) {
            try {
                r.close();
            } catch (IOException x) {
                // ignore
            }
        }
    }
}
