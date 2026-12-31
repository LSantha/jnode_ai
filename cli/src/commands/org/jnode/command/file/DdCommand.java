/*
 * $Id$
 *
 * Copyright (C) 2026 JNode.org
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

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.StringArgument;

/**
 * Copy blocks between files or standard streams.  Copies are byte-wise
 * (binary safe).  Supports the operands 'if=', 'of=', 'bs=', 'count=' and
 * 'skip='.  Input defaults to standard input, output defaults to standard
 * output and the block size defaults to 512 bytes.  The optional size
 * suffixes 'k', 'm' and 'g' are interpreted as multiples of 1024.
 */
public class DdCommand extends AbstractCommand {

    private static final String HELP_OPERAND =
        "operand of the form if=<file>, of=<file>, bs=<n>, count=<n> or skip=<n>";
    private static final String HELP_SUPER = "Copy blocks between files or standard streams";
    private static final String FMT_INVALID_OPERAND = "dd: unrecognized operand '%s'%n";
    private static final String FMT_BAD_NUMBER = "dd: invalid number '%s'%n";
    private static final String FMT_BAD_BLOCK_SIZE = "dd: block size must be between 1 and %d bytes%n";
    private static final String FMT_OPEN_INPUT = "dd: cannot open '%s': %s%n";
    private static final String FMT_OPEN_OUTPUT = "dd: cannot create '%s': %s%n";
    private static final String FMT_IO_ERROR = "dd: %s%n";
    private static final String FMT_RECORDS_IN = "%d+%d records in%n";
    private static final String FMT_RECORDS_OUT = "%d+%d records out%n";
    private static final String FMT_BYTES_COPIED = "%d bytes copied%n";

    private static final long DEFAULT_BLOCK_SIZE = 512;
    private static final long MAX_BLOCK_SIZE = 64L * 1024L * 1024L;

    private final StringArgument argOperand;

    public DdCommand() {
        super(HELP_SUPER);
        argOperand = new StringArgument("operand", Argument.MULTIPLE, HELP_OPERAND);
        registerArguments(argOperand);
    }

    public static void main(String[] args) throws Exception {
        new DdCommand().execute(args);
    }

    @Override
    public void execute() throws Exception {
        PrintWriter err = getError().getPrintWriter();
        String inputName = null;
        String outputName = null;
        long blockSize = DEFAULT_BLOCK_SIZE;
        long count = -1;
        long skip = 0;

        String[] operands = argOperand.getValues();
        for (String operand : operands) {
            int pos = operand.indexOf('=');
            if (pos <= 0) {
                error(err, String.format(FMT_INVALID_OPERAND, operand));
                return;
            }
            String key = operand.substring(0, pos);
            String value = operand.substring(pos + 1);
            if ("if".equals(key)) {
                inputName = value;
            } else if ("of".equals(key)) {
                outputName = value;
            } else if ("bs".equals(key)) {
                blockSize = parseSize(err, value);
                if (blockSize < 0) {
                    return;
                }
            } else if ("count".equals(key)) {
                count = parseNumber(err, value);
                if (count < 0) {
                    return;
                }
            } else if ("skip".equals(key)) {
                skip = parseNumber(err, value);
                if (skip < 0) {
                    return;
                }
            } else {
                error(err, String.format(FMT_INVALID_OPERAND, operand));
                return;
            }
        }

        if (blockSize > MAX_BLOCK_SIZE) {
            error(err, String.format(FMT_BAD_BLOCK_SIZE, MAX_BLOCK_SIZE));
            return;
        }

        InputStream in = null;
        boolean closeIn = false;
        if (inputName != null) {
            try {
                in = new FileInputStream(inputName);
                closeIn = true;
            } catch (IOException ex) {
                error(err, String.format(FMT_OPEN_INPUT, inputName, messageOf(ex)));
                return;
            }
        } else {
            in = getInput().getInputStream();
        }

        OutputStream out = null;
        boolean closeOut = false;
        if (outputName != null) {
            try {
                out = new FileOutputStream(outputName, false);
                closeOut = true;
            } catch (IOException ex) {
                if (closeIn) {
                    closeQuietly(in);
                }
                error(err, String.format(FMT_OPEN_OUTPUT, outputName, messageOf(ex)));
                return;
            }
        } else {
            out = getOutput().getOutputStream();
        }

        long bytesCopied = 0;
        long fullIn = 0;
        long partialIn = 0;
        long fullOut = 0;
        long partialOut = 0;
        IOException closeFailure = null;
        try {
            byte[] buffer = new byte[(int) blockSize];
            for (long i = 0; i < skip; i++) {
                if (readBlock(in, buffer) <= 0) {
                    break;
                }
            }
            long remaining = (count < 0) ? Long.MAX_VALUE : count;
            while (remaining > 0) {
                int n = readBlock(in, buffer);
                if (n <= 0) {
                    break;
                }
                if (n < buffer.length) {
                    partialIn++;
                } else {
                    fullIn++;
                }
                out.write(buffer, 0, n);
                if (n < buffer.length) {
                    partialOut++;
                } else {
                    fullOut++;
                }
                bytesCopied += n;
                remaining--;
            }
            out.flush();
        } catch (IOException ex) {
            error(err, String.format(FMT_IO_ERROR, messageOf(ex)));
            return;
        } finally {
            if (closeOut) {
                closeFailure = closeOutputStream(out);
            }
            if (closeIn) {
                closeQuietly(in);
            }
        }
        if (closeFailure != null) {
            error(err, String.format(FMT_IO_ERROR, messageOf(closeFailure)));
            return;
        }

        err.format(FMT_RECORDS_IN, fullIn, partialIn);
        err.format(FMT_RECORDS_OUT, fullOut, partialOut);
        err.format(FMT_BYTES_COPIED, bytesCopied);
        err.flush();
    }

    private int readBlock(InputStream in, byte[] buffer) throws IOException {
        int total = 0;
        while (total < buffer.length) {
            int n = in.read(buffer, total, buffer.length - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    private long parseSize(PrintWriter err, String value) {
        if (value.length() == 0) {
            error(err, String.format(FMT_BAD_NUMBER, value));
            return -1;
        }
        char last = value.charAt(value.length() - 1);
        long multiplier = 1;
        String digits = value;
        if (last == 'k' || last == 'K') {
            multiplier = 1024L;
            digits = value.substring(0, value.length() - 1);
        } else if (last == 'm' || last == 'M') {
            multiplier = 1024L * 1024L;
            digits = value.substring(0, value.length() - 1);
        } else if (last == 'g' || last == 'G') {
            multiplier = 1024L * 1024L * 1024L;
            digits = value.substring(0, value.length() - 1);
        }
        long number = parseNumber(err, digits);
        if (number < 0) {
            return -1;
        }
        if (number > Long.MAX_VALUE / multiplier) {
            error(err, String.format(FMT_BAD_NUMBER, value));
            return -1;
        }
        long result = number * multiplier;
        if (result > MAX_BLOCK_SIZE) {
            error(err, String.format(FMT_BAD_BLOCK_SIZE, MAX_BLOCK_SIZE));
            return -1;
        }
        if (result == 0) {
            error(err, String.format(FMT_BAD_BLOCK_SIZE, MAX_BLOCK_SIZE));
            return -1;
        }
        return result;
    }

    private long parseNumber(PrintWriter err, String value) {
        if (value.length() == 0) {
            error(err, String.format(FMT_BAD_NUMBER, value));
            return -1;
        }
        long result = 0;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') {
                error(err, String.format(FMT_BAD_NUMBER, value));
                return -1;
            }
            int digit = ch - '0';
            if (result > (Long.MAX_VALUE - digit) / 10) {
                error(err, String.format(FMT_BAD_NUMBER, value));
                return -1;
            }
            result = result * 10 + digit;
        }
        return result;
    }

    private void error(PrintWriter err, String message) {
        err.print(message);
        err.flush();
        exit(1);
    }

    private static String messageOf(IOException ex) {
        String message = ex.getMessage();
        return (message != null) ? message : ex.toString();
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
        }
    }

    static IOException closeOutputStream(OutputStream out) {
        try {
            out.close();
            return null;
        } catch (IOException ex) {
            return ex;
        }
    }
}
