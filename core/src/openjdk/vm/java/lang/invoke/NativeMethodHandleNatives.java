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
 *
 * <p>JNode implements member resolution and field access in plain Java (see
 * {@code NativeMethodHandleSupport}), on top of the VM's ordinary reflection
 * machinery, and interprets invocation through the OpenJDK
 * {@code LambdaForm} machinery (see {@code NativeMethodHandle}).
 *
 * <p>NOTE: this class is transplanted into {@link MethodHandleNatives} by the
 * native machinery. Calls from here into other members of <em>this</em>
 * class fault (the transplanted bytecode executes in the context of the
 * target native method), so all real work lives in
 * {@link NativeMethodHandleSupport}.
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
        if (name != null && name.length > 0) {
            name[0] = null;
        }
        return 0;
    }

    /**
     * @see MethodHandleNatives#resolve(MemberName, Class)
     */
    static MemberName resolve(MemberName self, Class<?> caller) {
        return NativeMethodHandleSupport.resolve(self, caller);
    }

    /**
     * @see MethodHandleNatives#expand(MemberName)
     */
    static void expand(MemberName self) {
        // Only used for MemberNames created out of raw VM bytecode, which
        // never reaches JNode's natives. Everything we hand out is already
        // fully expanded.
        throw new UnsupportedOperationException(
            "MethodHandleNatives.expand(MemberName) is not used on JNode");
    }

    /**
     * @see MethodHandleNatives#init(MemberName, Object)
     */
    static void init(MemberName self, Object ref) {
        NativeMethodHandleSupport.init(self, ref);
        return;
    }

    static long objectFieldOffset(MemberName self) {
        return NativeMethodHandleSupport.objectFieldOffset(self);
    }

    static long staticFieldOffset(MemberName self) {
        return NativeMethodHandleSupport.staticFieldOffset(self);
    }

    static Object staticFieldBase(MemberName self) {
        return NativeMethodHandleSupport.staticFieldBase(self);
    }

    /**
     * @see MethodHandleNatives#getMemberVMInfo(MemberName)
     */
    static Object getMemberVMInfo(MemberName self) {
        if (self.isField()) {
            return new Object[] {0L, self.getDeclaringClass()};
        }
        return new Object[] {0L, self};
    }

    /**
     * @see MethodHandleNatives#setCallSiteTargetNormal(CallSite, MethodHandle)
     */
    static void setCallSiteTargetNormal(CallSite site, MethodHandle target) {
        sun.misc.Unsafe.getUnsafe().putObject(site,
                NativeMethodHandleSupport.CALL_SITE_TARGET_OFFSET, target);
    }

    /**
     * @see MethodHandleNatives#setCallSiteTargetVolatile(CallSite, MethodHandle)
     */
    static void setCallSiteTargetVolatile(CallSite site, MethodHandle target) {
        sun.misc.Unsafe.getUnsafe().putObjectVolatile(site,
                NativeMethodHandleSupport.CALL_SITE_TARGET_OFFSET, target);
    }

    /**
     * @see MethodHandleNatives#getMembers(Class, String, String, int, Class, int, MemberName[])
     */
    static int getMembers(Class<?> defc, String matchName, String matchSig,
                          int matchFlags, Class<?> caller, int skip,
                          MemberName[] found) {
        return NativeMethodHandleSupport.getMembers(defc, matchName, matchSig,
                matchFlags, caller, skip, found);
    }
}
