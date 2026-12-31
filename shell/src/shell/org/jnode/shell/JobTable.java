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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class JobTable {

    private final Map<Integer, Job> jobs = new LinkedHashMap<Integer, Job>();
    private int nextJobId = 1;

    public synchronized Job addJob(String commandLine) {
        Job job = new Job(nextJobId++, commandLine);
        jobs.put(Integer.valueOf(job.getId()), job);
        return job;
    }

    public synchronized Job getJob(int id) {
        return jobs.get(Integer.valueOf(id));
    }

    public synchronized List<Job> getJobs() {
        return new ArrayList<Job>(jobs.values());
    }

    public synchronized void removeJob(int id) {
        jobs.remove(Integer.valueOf(id));
    }

    public synchronized void removeJob(Job job) {
        if (job != null && jobs.get(Integer.valueOf(job.getId())) == job) {
            jobs.remove(Integer.valueOf(job.getId()));
        }
    }

    public synchronized void pruneCompletedJobs() {
        Iterator<Job> it = jobs.values().iterator();
        while (it.hasNext()) {
            if (it.next().isDone()) {
                it.remove();
            }
        }
    }
}
