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
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.StringArgument;

public class WaitCommand extends AbstractCommand {

    private static final String help_jobid = "the id of a background job to wait for";
    private static final String help_super = "Wait for background jobs to complete";

    private final StringArgument argJobIds;

    public WaitCommand() {
        super(help_super);
        argJobIds = new StringArgument("jobid", Argument.OPTIONAL | Argument.MULTIPLE, help_jobid);
        registerArguments(argJobIds);
    }

    public static void main(String[] args) throws Exception {
        new WaitCommand().execute(args);
    }

    @Override
    public void execute() throws Exception {
        PrintWriter err = getError().getPrintWriter();
        CommandShell shell = (CommandShell) ShellUtils.getShellManager().getCurrentShell();
        JobTable table = shell.getJobTable();
        String[] jobIds = argJobIds.getValues();
        int rc = 0;
        if (jobIds.length == 0) {
            List<Job> jobs = table.getJobs();
            for (Job job : jobs) {
                try {
                    int jobRc = job.waitFor();
                    if (jobRc != 0) {
                        rc = jobRc;
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    rc = 130;
                    break;
                }
                table.removeJob(job);
            }
        } else {
            for (String jobId : jobIds) {
                int id;
                try {
                    id = Integer.parseInt(jobId);
                } catch (NumberFormatException ex) {
                    err.println("wait: invalid job id: " + jobId);
                    rc = 1;
                    continue;
                }
                Job job = table.getJob(id);
                if (job == null) {
                    err.println("wait: no such job: " + jobId);
                    rc = 1;
                    continue;
                }
                try {
                    int jobRc = job.waitFor();
                    if (jobRc != 0) {
                        rc = jobRc;
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    rc = 130;
                    break;
                }
                table.removeJob(job);
            }
        }
        if (rc != 0) {
            exit(rc);
        }
    }
}
