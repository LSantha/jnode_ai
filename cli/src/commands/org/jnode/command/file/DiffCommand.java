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
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FileArgument;

/**
 * Compare two files line by line.
 */
public class DiffCommand extends AbstractCommand {

    private static final String HELP_SUPER = "Compare two files line by line";
    private static final String HELP_FILE = "a file to compare";
    private static final String ERR_NOT_FILE = "diff: %s: No such file or not a regular file%n";
    private static final String ERR_READ = "diff: %s: %s%n";

    private final FileArgument file1Arg;
    private final FileArgument file2Arg;

    public DiffCommand() {
        super(HELP_SUPER);
        file1Arg = new FileArgument("file1", Argument.MANDATORY, HELP_FILE);
        file2Arg = new FileArgument("file2", Argument.MANDATORY, HELP_FILE);
        registerArguments(file1Arg, file2Arg);
    }

    public static void main(String[] args) throws Exception {
        new DiffCommand().execute(args);
    }

    @Override
    public void execute() {
        File file1 = file1Arg.getValue();
        File file2 = file2Arg.getValue();
        PrintWriter out = getOutput().getPrintWriter();
        PrintWriter err = getError().getPrintWriter();
        int rc = diff(file1, file2, out, err);
        out.flush();
        err.flush();
        if (rc != 0) {
            exit(rc);
        }
    }

    static int diff(File file1, File file2, PrintWriter out, PrintWriter err) {
        if (file1 == null || !file1.exists() || !file1.isFile()) {
            err.format(ERR_NOT_FILE, file1);
            return 2;
        }
        if (file2 == null || !file2.exists() || !file2.isFile()) {
            err.format(ERR_NOT_FILE, file2);
            return 2;
        }

        FileLines one;
        FileLines two;
        try {
            one = readLines(file1);
        } catch (IOException e) {
            err.format(ERR_READ, file1, e.getMessage());
            return 2;
        }
        try {
            two = readLines(file2);
        } catch (IOException e) {
            err.format(ERR_READ, file2, e.getMessage());
            return 2;
        }

        List<int[]> edits = buildEdits(one.lines, two.lines);
        if (edits.isEmpty()) {
            if (one.lastTerminated == two.lastTerminated) {
                return 0;
            }
            printNewlineOnly(one, two, out);
            return 1;
        }

        printNormal(edits, one, two, out);
        return 1;
    }

    private static FileLines readLines(File file) throws IOException {
        Reader reader = new InputStreamReader(new FileInputStream(file));
        StringBuilder content = new StringBuilder();
        char[] buffer = new char[8192];
        try {
            int n = reader.read(buffer);
            while (n >= 0) {
                content.append(buffer, 0, n);
                n = reader.read(buffer);
            }
        } finally {
            reader.close();
        }
        return splitLines(content.toString());
    }

    static FileLines splitLines(String content) {
        List<String> lines = new ArrayList<String>();
        int len = content.length();
        int i = 0;
        boolean lastTerminated = true;
        while (i < len) {
            int start = i;
            int end = -1;
            boolean terminated = false;
            while (i < len) {
                char c = content.charAt(i);
                if (c == '\n') {
                    end = i;
                    terminated = true;
                    i++;
                    break;
                }
                if (c == '\r') {
                    end = i;
                    terminated = true;
                    i++;
                    if (i < len && content.charAt(i) == '\n') {
                        i++;
                    }
                    break;
                }
                i++;
            }
            if (end < 0) {
                end = len;
            }
            lines.add(content.substring(start, end));
            lastTerminated = terminated;
        }
        return new FileLines(lines, lastTerminated);
    }

    private static List<int[]> buildEdits(List<String> lines1, List<String> lines2) {
        int n = lines1.size();
        int m = lines2.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            String a = lines1.get(i);
            for (int j = m - 1; j >= 0; j--) {
                if (a.equals(lines2.get(j))) {
                    lcs[i][j] = lcs[i + 1][j + 1] + 1;
                } else {
                    int down = lcs[i + 1][j];
                    int right = lcs[i][j + 1];
                    lcs[i][j] = down >= right ? down : right;
                }
            }
        }

        List<int[]> edits = new ArrayList<int[]>();
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && lines1.get(i).equals(lines2.get(j))) {
                i++;
                j++;
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                edits.add(new int[] {1, i, j});
                j++;
            } else {
                edits.add(new int[] {0, i, j});
                i++;
            }
        }
        return edits;
    }

    private static void printNewlineOnly(FileLines one, FileLines two, PrintWriter out) {
        int n = one.lines.size();
        String range = String.valueOf(n);
        out.print(range);
        out.print('c');
        out.println(range);
        printFileLine(out, "< ", one.lines.get(n - 1), !one.lastTerminated);
        out.println("---");
        printFileLine(out, "> ", two.lines.get(n - 1), !two.lastTerminated);
    }

    private static void printFileLine(PrintWriter out, String prefix, String line, boolean noNewline) {
        out.print(prefix);
        out.println(line);
        if (noNewline) {
            out.println("\\ No newline at end of file");
        }
    }

    private static void printNormal(List<int[]> edits, FileLines one, FileLines two, PrintWriter out) {
        List<String> lines1 = one.lines;
        List<String> lines2 = two.lines;
        int k = 0;
        while (k < edits.size()) {
            int startK = k;
            int leftStart = edits.get(k)[1];
            int rightStart = edits.get(k)[2];
            int leftEnd = leftStart;
            int rightEnd = rightStart;
            boolean hasDel = false;
            boolean hasAdd = false;

            while (k < edits.size()) {
                int[] e = edits.get(k);
                if (e[0] == 0) {
                    hasDel = true;
                    leftEnd = e[1] + 1;
                    rightEnd = e[2];
                } else {
                    hasAdd = true;
                    leftEnd = e[1];
                    rightEnd = e[2] + 1;
                }
                if (k + 1 < edits.size()) {
                    int[] next = edits.get(k + 1);
                    int curLeft = e[0] == 0 ? e[1] + 1 : e[1];
                    int curRight = e[0] == 1 ? e[2] + 1 : e[2];
                    if (next[1] != curLeft || next[2] != curRight) {
                        k++;
                        break;
                    }
                }
                k++;
            }

            String range1 = formatRange(leftStart, leftEnd);
            String range2 = formatRange(rightStart, rightEnd);
            char op;
            if (hasDel && hasAdd) {
                op = 'c';
            } else if (hasDel) {
                op = 'd';
            } else {
                op = 'a';
            }
            out.print(range1);
            out.print(op);
            out.println(range2);

            if (hasDel) {
                for (int t = startK; t < k; t++) {
                    int[] e = edits.get(t);
                    if (e[0] == 0) {
                        printFileLine(out, "< ", lines1.get(e[1]),
                                e[1] == lines1.size() - 1 && !one.lastTerminated);
                    }
                }
            }
            if (hasDel && hasAdd) {
                out.println("---");
            }
            if (hasAdd) {
                for (int t = startK; t < k; t++) {
                    int[] e = edits.get(t);
                    if (e[0] == 1) {
                        printFileLine(out, "> ", lines2.get(e[2]),
                                e[2] == lines2.size() - 1 && !two.lastTerminated);
                    }
                }
            }
        }
    }

    private static String formatRange(int start, int end) {
        if (start == end) {
            return String.valueOf(start);
        }
        if (end == start + 1) {
            return String.valueOf(start + 1);
        }
        return String.valueOf(start + 1) + "," + String.valueOf(end);
    }

    static final class FileLines {
        final List<String> lines;
        final boolean lastTerminated;

        FileLines(List<String> lines, boolean lastTerminated) {
            this.lines = lines;
            this.lastTerminated = lastTerminated;
        }
    }
}
