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
 * VM replacements for the signature-polymorphic natives of {@link MethodHandle}.
 * <p>
 * The declared signatures are the polymorphic ones
 * ({@code (Object[])Object}), so these stubs only answer calls that use the
 * generic descriptor. Typed call sites (the normal case) carry their own
 * descriptor in the constant pool and need the VM to implement
 * {@code @PolymorphicSignature} resolution before they can link at all.
 * <p>
 * The instance methods carry the receiver as the first parameter; the
 * {@code linkTo*} methods are static and take no receiver.
 *
 * @see MethodHandle#invokeExact(Object...)
 * @see MethodHandle#invoke(Object...)
 * @see MethodHandle#invokeBasic(Object...)
 * @see MethodHandle#linkToVirtual(Object...)
 */
final class NativeMethodHandle {

    private NativeMethodHandle() {
    }

    /**
     * @see MethodHandle#invokeExact(Object...)
     */
    static Object invokeExact(MethodHandle self, Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.invokeExact is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#invoke(Object...)
     */
    static Object invoke(MethodHandle self, Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.invoke is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#invokeBasic(Object...)
     */
    static Object invokeBasic(MethodHandle self, Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.invokeBasic is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#linkToVirtual(Object...)
     */
    static Object linkToVirtual(Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.linkToVirtual is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#linkToStatic(Object...)
     */
    static Object linkToStatic(Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.linkToStatic is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#linkToSpecial(Object...)
     */
    static Object linkToSpecial(Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.linkToSpecial is not implemented on JNode yet");
    }

    /**
     * @see MethodHandle#linkToInterface(Object...)
     */
    static Object linkToInterface(Object[] args) {
        throw new UnsupportedOperationException(
            "java.lang.invoke.MethodHandle.linkToInterface is not implemented on JNode yet");
    }
}
