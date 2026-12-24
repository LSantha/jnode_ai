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
 
package sun.misc;

/**
 * @author Levente S\u00e1ntha
 */
class NativeVM {
    /**
     * @see sun.misc.VM#initialize()
     */
    private static void initialize() {
        //throw new UnsupportedOperationException();
        //todo what to do here?
        VM.booted();
    }

    /**
     * @see sun.misc.VM#latestUserDefinedLoader()
     */
    private static ClassLoader latestUserDefinedLoader() {
        Class<?>[] ctx = org.jnode.vm.VmSystem.getClassContext();
        for (int i = 0; i < ctx.length; i++) {
            Class<?> c = ctx[i];
            if (!sun.reflect.MethodAccessor.class.isAssignableFrom(c) &&
                    !sun.reflect.ConstructorAccessor.class.isAssignableFrom(c)) {
                return c.getClassLoader();
            }
        }
        return null;
    }
}
