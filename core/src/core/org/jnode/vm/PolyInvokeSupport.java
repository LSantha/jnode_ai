/*
 * $Id$
 *
 * Copyright (C) 2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 */

package org.jnode.vm;

/**
 * Runtime helpers used by the JIT when it compiles signature-polymorphic
 * ({@code java.lang.invoke.MethodHandle}) call sites.
 *
 * <p>The erased {@code MethodHandle.invokeExact(Object[])} (and the
 * {@code linkTo*} family) are the only entry points the VM can call; the
 * compiler packs the site's arguments into an {@code Object[]} using the
 * plain helpers below. Primitive values are boxed/unboxed here rather than
 * inline so the compiled code stays small and the calling convention stays
 * the ordinary one.</p>
 *
 * <p>Nothing in here is reachable from user code directly; the compiler
 * emits direct calls to these methods with a plain invokestatic call site.</p>
 */
public final class PolyInvokeSupport {

    private PolyInvokeSupport() {
    }

    public static Object[] allocateObjectArray(int length) {
        return new Object[length];
    }

    public static Object boxBoolean(boolean v) {
        return Boolean.valueOf(v);
    }

    public static Object boxByte(byte v) {
        return Byte.valueOf(v);
    }

    public static Object boxChar(char v) {
        return Character.valueOf(v);
    }

    public static Object boxShort(short v) {
        return Short.valueOf(v);
    }

    public static Object boxInt(int v) {
        return Integer.valueOf(v);
    }

    public static Object boxFloat(float v) {
        return Float.valueOf(v);
    }

    public static Object boxLong(long v) {
        return Long.valueOf(v);
    }

    public static Object boxDouble(double v) {
        return Double.valueOf(v);
    }

    public static boolean unboxBoolean(Object o) {
        return ((Boolean) o).booleanValue();
    }

    public static byte unboxByte(Object o) {
        return ((Byte) o).byteValue();
    }

    public static char unboxChar(Object o) {
        return ((Character) o).charValue();
    }

    public static short unboxShort(Object o) {
        return ((Short) o).shortValue();
    }

    public static int unboxInt(Object o) {
        return ((Integer) o).intValue();
    }

    public static float unboxFloat(Object o) {
        return ((Float) o).floatValue();
    }

    public static long unboxLong(Object o) {
        return ((Long) o).longValue();
    }

    public static double unboxDouble(Object o) {
        return ((Double) o).doubleValue();
    }
}
