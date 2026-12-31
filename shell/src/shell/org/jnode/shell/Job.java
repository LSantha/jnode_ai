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

package org.jnode.shell;

public class Job {

    public static final String STATE_RUNNING = "Running";
    public static final String STATE_DONE = "Done";

    private final int id;
    private final long startTime;
    private final String commandLine;
    private boolean done;
    private int returnCode;
    private Throwable terminatingException;

    Job(int id, String commandLine) {
        this.id = id;
        this.startTime = System.currentTimeMillis();
        this.commandLine = commandLine;
    }

    public int getId() {
        return id;
    }

    public long getStartTime() {
        return startTime;
    }

    public String getCommandLine() {
        return commandLine;
    }

    public synchronized boolean isDone() {
        return done;
    }

    public synchronized String getState() {
        return done ? STATE_DONE : STATE_RUNNING;
    }

    public synchronized int getReturnCode() {
        return returnCode;
    }

    public synchronized Throwable getTerminatingException() {
        return terminatingException;
    }

    public synchronized void complete(int rc, Throwable ex) {
        if (done) {
            return;
        }
        this.done = true;
        this.returnCode = (ex != null && rc == 0) ? 1 : rc;
        this.terminatingException = ex;
        notifyAll();
    }

    public synchronized int waitFor() throws InterruptedException {
        while (!done) {
            wait();
        }
        return returnCode;
    }

    public synchronized String getDisplayLine() {
        return "[" + id + "] " + getState() + " " + commandLine;
    }

    @Override
    public String toString() {
        return getDisplayLine();
    }
}
