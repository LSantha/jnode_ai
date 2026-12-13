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
 
package sun.invoke.anon;

/**
 * VM replacement for {@link AnonymousClassLoader#loadClassInternal}.
 * <p>
 * Anonymous class definition needs {@code Unsafe.defineAnonymousClass}, which
 * JNode does not implement. Note that {@code AnonymousClassLoader} itself does
 * not depend on this native: it looks {@code defineAnonymousClass} up
 * reflectively and, when it is absent, falls back to its own
 * {@code fakeLoadClass}, which already throws
 * {@code UnsupportedOperationException("NYI")} upstream.
 *
 * @see AnonymousClassLoader#loadClassInternal(Class, byte[], Object[])
 */
final class NativeAnonymousClassLoader {

    private NativeAnonymousClassLoader() {
    }

    /**
     * @see AnonymousClassLoader#loadClassInternal(Class, byte[], Object[])
     */
    static Class<?> loadClassInternal(Class<?> hostClass, byte[] classFile,
                                      Object[] patchArray) {
        throw new UnsupportedOperationException(
            "sun.invoke.anon.AnonymousClassLoader.loadClassInternal is not implemented on JNode yet");
    }
}
