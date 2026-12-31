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

package org.jnode.command.common;

import java.io.PrintWriter;
import java.util.List;

import org.jnode.shell.AbstractCommand;
import org.jnode.shell.CommandShell;
import org.jnode.shell.Job;
import org.jnode.shell.JobTable;
import org.jnode.shell.ShellUtils;

public class JobsCommand extends AbstractCommand {

    private static final String help_super = "List background jobs";

    public JobsCommand() {
        super(help_super);
    }

    public static void main(String[] args) throws Exception {
        new JobsCommand().execute(args);
    }

    @Override
    public void execute() throws Exception {
        PrintWriter out = getOutput().getPrintWriter();
        CommandShell shell = (CommandShell) ShellUtils.getShellManager().getCurrentShell();
        JobTable table = shell.getJobTable();
        List<Job> jobs = table.getJobs();
        for (Job job : jobs) {
            out.println(job.getDisplayLine());
        }
        table.pruneCompletedJobs();
    }
}
