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

import gnu.java.security.action.GetEnvAction;

import java.security.AccessController;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ShellState {

    private final Map<String, String> variables = new HashMap<String, String>();
    private final Set<String> exported = new HashSet<String>();
    private final List<String> args = new ArrayList<String>();

    ShellState() {
        Map<String, String> env = AccessController.doPrivileged(new GetEnvAction());
        if (env != null) {
            for (Map.Entry<String, String> entry : env.entrySet()) {
                variables.put(entry.getKey(), entry.getValue());
                exported.add(entry.getKey());
            }
        }
    }

    synchronized void setExported(String name, String value) {
        variables.put(name, value);
        exported.add(name);
    }

    synchronized void markExported(String name) {
        exported.add(name);
    }

    synchronized void unset(String name) {
        variables.remove(name);
        exported.remove(name);
    }

    synchronized Map<String, String> getEnvironment() {
        Map<String, String> env = new HashMap<String, String>();
        for (String name : exported) {
            String value = variables.get(name);
            if (value != null) {
                env.put(name, value);
            }
        }
        return Collections.unmodifiableMap(env);
    }

    synchronized void setArgs(String[] newArgs) {
        args.clear();
        for (String arg : newArgs) {
            args.add(arg);
        }
    }

    synchronized boolean shift(int count) {
        if (count < 0 || count > args.size()) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            args.remove(0);
        }
        return true;
    }
}
