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
 */

package java.lang.invoke;

/**
 * VM replacements for the natives declared by {@link MethodHandleNatives}.
 * <p>
 * Only the natives needed to initialize the java.lang.invoke classes are
 * functional. {@code getConstant()} answers with the "no VM support" value,
 * which makes {@link MethodHandleNatives} fall back to its own defaults, and
 * {@code getNamedCon()} terminates the optional constant verification loop.
 * <p>
 * Everything that needs real VM method handle machinery - member resolution,
 * anonymous class definition, call site target updates and adapter creation is
 * replaced by {@code UnsupportedOperationException}. This is a deliberate stub
 * tier: the API classes load and the pure parts ({@code MethodType},
 * {@code MethodHandles.lookup()}) work, while creating and invoking a
 * {@code MethodHandle} - and hence initializing a {@code CallSite} - fails
 * with a clear message instead of a VM crash.
 * <p>
 * The exception is always constructed and thrown inline. Replacement
 * bytecode is executed in place of the native method, and a call to a
 * private helper from such a frame does not survive that transplant.
 *
 * @see MethodHandleNatives
 */
final class NativeMethodHandleNatives {

    private NativeMethodHandleNatives() {
    }

    /**
     * @see MethodHandleNatives#registerNatives()
     */
    static void registerNatives() {
        // Native methods are bound by the VM by convention (a Native* class in
        // the same package), so there is nothing to register at runtime.
    }

    /**
     * @see MethodHandleNatives#getConstant(int)
     */
    static int getConstant(int which) {
        // 0 makes MethodHandleNatives use its fallback constants.
        return 0;
    }

    /**
     * @see MethodHandleNatives#getNamedCon(int, Object[])
     */
    static int getNamedCon(int which, Object[] name) {
        // A null name entry terminates MethodHandleNatives.verifyConstants(),
        // so an empty table is enough to skip the VM constant comparison.
        if (name != null && name.length > 0) {
            name[0] = null;
        }
        return 0;
    }

    /**
     * @see MethodHandleNatives#init(MemberName, Object)
     */
    static void init(MemberName self, Object ref) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.init(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#expand(MemberName)
     */
    static void expand(MemberName self) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.expand(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#resolve(MemberName, Class)
     */
    static MemberName resolve(MemberName self, Class<?> caller) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.resolve(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#getMembers(Class, String, String, int, Class, int, MemberName[])
     */
    static int getMembers(Class<?> defc, String matchName, String matchSig,
                          int matchFlags, Class<?> caller, int skip,
                          MemberName[] results) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.getMembers(Class) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#objectFieldOffset(MemberName)
     */
    static long objectFieldOffset(MemberName self) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.objectFieldOffset(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#staticFieldOffset(MemberName)
     */
    static long staticFieldOffset(MemberName self) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.staticFieldOffset(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#staticFieldBase(MemberName)
     */
    static Object staticFieldBase(MemberName self) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.staticFieldBase(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#getMemberVMInfo(MemberName)
     */
    static Object getMemberVMInfo(MemberName self) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.getMemberVMInfo(MemberName) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#setCallSiteTargetNormal(CallSite, MethodHandle)
     */
    static void setCallSiteTargetNormal(CallSite site, MethodHandle target) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.setCallSiteTargetNormal(CallSite) is not implemented on JNode yet");
    }

    /**
     * @see MethodHandleNatives#setCallSiteTargetVolatile(CallSite, MethodHandle)
     */
    static void setCallSiteTargetVolatile(CallSite site, MethodHandle target) {
        throw new UnsupportedOperationException(
            "MethodHandleNatives.setCallSiteTargetVolatile(CallSite) is not implemented on JNode yet");
    }
}
