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
 
package sun.reflect;

import org.jnode.vm.VmSystem;
import org.jnode.vm.classmgr.VmType;

/**
 * @see sun.reflect.Reflection
 * @author Levente S\u00e1ntha
 */
class NativeReflection {
    /**
     *
     * @param realFramesToSkip
     * @return
     * @see Reflection#getCallerClass(int)
     */
    static Class<?> getCallerClass(int realFramesToSkip){
        // using realFramesToSkip + 1 to skip VmSystem 
        return VmSystem.getRealClassContext()[realFramesToSkip + 1];
    }

    /**
     * No-arg variant of the JDK 8 @CallerSensitive API
     * (Reflection.getCallerClass()). The callers that matter:
     * java.lang.reflect.Method.invoke (member access check),
     * MethodHandles.lookup, sun.misc.Unsafe.getUnsafe, Class.forName,
     * Class.newInstance and the reflective member operations. Each expects
     * the class of ITS OWN caller, i.e. raw context [3] below.
     *
     * <p>ANCHOR-L2-260: this must read the RAW class context.
     * getRealClassContext() elides every java.lang.reflect.Method.invoke
     * and org.jnode.vm.VmReflection.invoke frame -- the right shape for
     * the old depth-calibrated getCallerClass(int) API, but wrong here:
     * when the @CallerSensitive caller is Method.invoke itself, its frame
     * is elided, every index shifts up by one, and [3] returns the caller
     * of the caller. Measured 2026-12-27 on classlib-2026.12.26_01:
     * gnu.testlet.java.lang.Class.init check 13 threw
     * IllegalAccessException in the Method.invoke access check
     * (PluginTestHarness seen instead of the testlet), identically on L1A
     * and L2; the host JDK 1.8.0_271 is 15/15 green.
     *
     * @see Reflection#getCallerClass()
     */
    static Class<?> getCallerClass() {
        // getRawClassContext()[0] is the walk frame (VmSystem itself),
        // [1] is sun.reflect.Reflection.getCallerClass() -- the frame this
        // stub's replacement body executes in,
        // [2] is the @CallerSensitive caller of getCallerClass() (e.g.
        // Method.invoke, MethodHandles.lookup()),
        // [3] is that method's own caller -- the class we need.
        final Class<?>[] ctx = VmSystem.getRawClassContext();
        return ctx[Math.min(3, ctx.length - 1)];
    }

    /**
     *
     * @param c
     * @return
     * @see Reflection#getClassAccessFlags(Class)
     */
    static int getClassAccessFlags(Class<?> c) {
        return VmType.fromClass(c).getAccessFlags();
    }
}

