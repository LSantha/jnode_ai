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
 *
 * <p>Dispatch happens in two tiers:
 *
 * <ol>
 *   <li><b>Direct method handles</b> are dispatched directly to the referenced
 *   member (via reflective invocation). This is the common case and avoids
 *   interpreting any LambdaForm at all.</li>
 *   <li><b>Everything else</b> (bound handles, adapters created by
 *   {@code asType}, {@code filterArguments}, guards, etc.) falls back to
 *   {@link LambdaForm#interpretWithArguments}, i.e. the interpreter the
 *   OpenJDK 8 implementation carries for exactly this purpose. That
 *   interpreter itself terminates at (1) for its embedded direct method
 *   handles.</li>
 * </ol>
 *
 * <p>Invocation here is <em>not</em> signature exact: the polymorphic
 * descriptor JVM call sites would carry is not enforced (it is impossible to
 * see from Java), so {@code invokeExact} behaves like {@code invoke} - a
 * call site that would linkage-error on HotSpot silently does the coercing
 * thing here. The erased-signature convention also means
 * {@code invokeExact(0, "x")} boxes the int, matching the only source-level
 * erasure the language can spell without {@code -target 8} polymorphic
 * methods.
 *
 * <p>NOTE: this class is transplanted into {@link MethodHandle} by the
 * native machinery. Calls from here into other members of <em>this</em>
 * class fault (the transplanted bytecode executes in the context of the
 * target native method), so all real work lives in
 * {@link NativeMethodHandleSupport}.
 */
final class NativeMethodHandle {

    private NativeMethodHandle() {
    }

    /**
     * @see MethodHandle#invokeExact(Object...)
     */
    static Object invokeExact(MethodHandle self, Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatch(self, args);
    }

    /**
     * @see MethodHandle#invoke(Object...)
     */
    static Object invoke(MethodHandle self, Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatch(self, args);
    }

    /**
     * @see MethodHandle#invokeBasic(Object...)
     */
    static Object invokeBasic(MethodHandle self, Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatch(self, args);
    }

    /**
     * @see MethodHandle#linkToVirtual(Object...)
     */
    static Object linkToVirtual(Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatchLinked(args);
    }

    /**
     * @see MethodHandle#linkToStatic(Object...)
     */
    static Object linkToStatic(Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatchLinked(args);
    }

    /**
     * @see MethodHandle#linkToSpecial(Object...)
     */
    static Object linkToSpecial(Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatchLinked(args);
    }

    /**
     * @see MethodHandle#linkToInterface(Object...)
     */
    static Object linkToInterface(Object[] args) throws Throwable {
        return NativeMethodHandleSupport.dispatchLinked(args);
    }
}
