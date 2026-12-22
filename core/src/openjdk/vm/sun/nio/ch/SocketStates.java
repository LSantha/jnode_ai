/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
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

package sun.nio.ch;

import java.util.HashMap;
import java.util.Map;

/**
 * The registry of the java.net objects behind the JNode socket descriptors.
 * <p>
 * The state lives in this plain helper class instead of the
 * {@link NativeNet} native replacement class, which only keeps the
 * operations on it.
 */
final class SocketStates {

    /**
     * Socket states by descriptor value.
     */
    static final Map<Integer, NativeNet.SocketState> STATES =
        new HashMap<Integer, NativeNet.SocketState>();

    /**
     * The next socket descriptor value. The ids start above the file
     * descriptor values: JNode file descriptors are 0, 1 or 2 (all open files
     * report 1) and pipe ends are negative, so a file can never be mistaken
     * for a socket.
     */
    static int nextId = 0x40000000;

    private SocketStates() {
    }
}
