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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FileArgument;

/**
 * Move or rename files and directories.
 */
public class MvCommand extends AbstractCommand {

    private static final String HELP_SOURCE = "source files or directories";
    private static final String HELP_TARGET = "target file or directory";
    private static final String HELP_SUPER = "Move or rename files or directories";
    private static final String ERR_NO_SOURCE = "mv: no source files supplied";
    private static final String ERR_MULTI_TARGET = "mv: target '%s' is not a directory";
    private static final String FMT_NO_EXISTS = "mv: cannot move '%s': no such file or directory%n";
    private static final String FMT_SAME_FILE = "mv: cannot move '%s' to itself%n";
    private static final String FMT_INTO_SELF = "mv: cannot move '%s' into itself%n";
    private static final String FMT_TARGET_EXISTS = "mv: cannot move '%s' to '%s': target already exists%n";
    private static final String FMT_TARGET_PARENT = "mv: cannot move '%s' to '%s': target directory does not exist%n";
    private static final String FMT_TARGET_NOT_DIR = "mv: target '%s' is not a directory%n";
    private static final String FMT_BAD_NAME = "mv: cannot move '%s': bad file name%n";
    private static final String FMT_CANNOT_MOVE = "mv: cannot move '%s' to '%s'%n";
    private static final String FMT_SPECIAL = "mv: cannot move '%s': not a regular file or directory%n";

    private final FileArgument argSource;
    private final FileArgument argTarget;

    public MvCommand() {
        super(HELP_SUPER);
        argSource = new FileArgument("source", Argument.MANDATORY | Argument.MULTIPLE, HELP_SOURCE);
        argTarget = new FileArgument("target", Argument.MANDATORY, HELP_TARGET);
        registerArguments(argSource, argTarget);
    }

    public static void main(String[] args) throws Exception {
        new MvCommand().execute(args);
    }

    public void execute() throws Exception {
        PrintWriter err = getError().getPrintWriter();
        File target = argTarget.getValue();
        int rc = moveAll(argSource.getValues(), target, targetHadTrailingSeparator(target), err);
        err.flush();
        if (rc != 0) {
            exit(rc);
        }
    }

    private boolean targetHadTrailingSeparator(File target) {
        try {
            String[] arguments = getCommandLine().getArguments();
            if (arguments.length > 0) {
                return hasTrailingSeparator(arguments[arguments.length - 1]);
            }
        } catch (IllegalStateException ex) {
            // fall back to the normalized File path
        }
        return target != null && hasTrailingSeparator(target.getPath());
    }

    static int moveAll(File[] sources, File target, PrintWriter err) {
        return moveAll(sources, target,
                target != null && hasTrailingSeparator(target.getPath()), err);
    }

    static int moveAll(File[] sources, File target, boolean targetTrailingSeparator,
            PrintWriter err) {
        if (sources == null || sources.length == 0) {
            err.println(ERR_NO_SOURCE);
            return 1;
        }
        boolean targetIsDir = target.isDirectory();
        if (targetTrailingSeparator && !targetIsDir) {
            err.format(FMT_TARGET_NOT_DIR, target);
            return 1;
        }
        if (sources.length > 1 && !targetIsDir) {
            err.format(ERR_MULTI_TARGET, target);
            return 1;
        }
        boolean ok = true;
        for (int i = 0; i < sources.length; i++) {
            File destination = target;
            if (targetIsDir) {
                String name = sources[i].getName();
                if (name == null || name.length() == 0) {
                    err.format(FMT_BAD_NAME, sources[i]);
                    ok = false;
                    continue;
                }
                destination = new File(target, name);
            }
            ok = moveOne(sources[i], destination, err) && ok;
        }
        return ok ? 0 : 1;
    }

    static boolean moveOne(File source, File destination, PrintWriter err) {
        if (!source.exists()) {
            err.format(FMT_NO_EXISTS, source);
            return false;
        }
        if (!source.isFile() && !source.isDirectory()) {
            err.format(FMT_SPECIAL, source);
            return false;
        }
        try {
            String sourcePath = source.getCanonicalPath();
            String destPath = destination.getCanonicalPath();
            if (sourcePath.equals(destPath)) {
                err.format(FMT_SAME_FILE, source);
                return false;
            }
            if (source.isDirectory()) {
                String prefix = sourcePath.endsWith(File.separator) ? sourcePath
                        : sourcePath + File.separator;
                if (destPath.startsWith(prefix)) {
                    err.format(FMT_INTO_SELF, source);
                    return false;
                }
            }
        } catch (IOException ex) {
            err.format(FMT_CANNOT_MOVE, source, destination);
            return false;
        }
        if (destination.exists()) {
            err.format(FMT_TARGET_EXISTS, source, destination);
            return false;
        }
        File parent = destination.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory()) {
            err.format(FMT_TARGET_PARENT, source, destination);
            return false;
        }
        if (source.renameTo(destination)) {
            return true;
        }
        return copyAndDelete(source, destination, err);
    }

    static boolean hasTrailingSeparator(String path) {
        return path != null && path.length() > 0
                && (path.charAt(path.length() - 1) == File.separatorChar || path.charAt(path.length() - 1) == '/');
    }

    private static boolean copyAndDelete(File source, File destination, PrintWriter err) {
        boolean copied;
        try {
            copied = source.isDirectory() ? copyTree(source, destination) : copyFile(source, destination);
        } catch (IOException ex) {
            copied = false;
        }
        if (!copied) {
            deleteTree(destination);
            err.format(FMT_CANNOT_MOVE, source, destination);
            return false;
        }
        if (!deleteTree(source)) {
            err.format(FMT_CANNOT_MOVE, source, destination);
            return false;
        }
        return true;
    }

    private static boolean copyTree(File source, File destination) throws IOException {
        if (!destination.mkdir()) {
            return false;
        }
        File[] children = source.listFiles();
        if (children == null) {
            deleteTree(destination);
            return false;
        }
        for (int i = 0; i < children.length; i++) {
            File childDest = new File(destination, children[i].getName());
            boolean copied = children[i].isDirectory() ? copyTree(children[i], childDest)
                    : copyFile(children[i], childDest);
            if (!copied) {
                deleteTree(destination);
                return false;
            }
        }
        return true;
    }

    private static boolean copyFile(File source, File destination) throws IOException {
        InputStream in = null;
        OutputStream out = null;
        boolean ok = false;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(destination);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            ok = true;
        } catch (IOException ex) {
            ok = false;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ex) {
                    ok = false;
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ex) {
                    ok = false;
                }
            }
        }
        if (!ok) {
            destination.delete();
            return false;
        }
        destination.setLastModified(source.lastModified());
        return true;
    }

    private static boolean deleteTree(File file) {
        boolean ok = true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    ok = deleteTree(children[i]) && ok;
                }
            }
        }
        return file.delete() && ok;
    }
}
