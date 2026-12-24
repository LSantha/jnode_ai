/*
 * Copyright (c) 2003-2026, JNode.org
 *
 * This library is free software; you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package java.lang;

import sun.misc.JavaLangAccess;
import sun.misc.SharedSecrets;
import sun.nio.ch.Interruptible;
import sun.reflect.ConstantPool;
import sun.reflect.annotation.AnnotationType;

/**
 * JNode's {@link JavaLangAccess} implementation.
 * <p>
 * HotSpot installs this accessor from {@code System.initializeSystemClass()},
 * which the VM calls after the System class is initialized. JNode has no such
 * native bootstrap hook, and nothing called {@code initializeSystemClass()}, so
 * {@code SharedSecrets.getJavaLangAccess()} returned null and the first
 * annotation lookup during plugin startup (ClassDecoder asks for the
 * {@code @Pragma} annotations) died with a NullPointerException.
 * <p>
 * The implementation is the anonymous class from {@code System}'s
 * {@code initializeSystemClass()}, moved into its own class so that
 * {@code org.jnode.vm.VmSystem} can install it once the VM is up. It must live
 * in {@code java.lang}: the constant pool, the thread blocker and the
 * Throwable stack-trace accessors are package-private there.
 */
public final class JNodeJavaLangAccess implements JavaLangAccess {

    private static final JNodeJavaLangAccess INSTANCE = new JNodeJavaLangAccess();

    private JNodeJavaLangAccess() {
    }

    /**
     * Install the accessor. Called from {@code VmSystem.initialize()} once the
     * heap, the thread machinery and the compile service are up.
     */
    public static void install() {
        SharedSecrets.setJavaLangAccess(INSTANCE);
    }

    public ConstantPool getConstantPool(Class klass) {
        return klass.getConstantPool();
    }

    public boolean casAnnotationType(Class<?> klass, AnnotationType oldType,
                                     AnnotationType newType) {
        return klass.casAnnotationType(oldType, newType);
    }

    public AnnotationType getAnnotationType(Class<?> klass) {
        return klass.getAnnotationType();
    }

    public java.util.Map<Class<? extends java.lang.annotation.Annotation>,
            java.lang.annotation.Annotation> getDeclaredAnnotationMap(Class<?> klass) {
        return klass.getDeclaredAnnotationMap();
    }

    public byte[] getRawClassAnnotations(Class<?> klass) {
        return klass.getRawAnnotations();
    }

    public byte[] getRawClassTypeAnnotations(Class<?> klass) {
        return klass.getRawTypeAnnotations();
    }

    public byte[] getRawExecutableTypeAnnotations(
            java.lang.reflect.Executable executable) {
        return Class.getExecutableTypeAnnotationBytes(executable);
    }

    public <E extends Enum<E>> E[] getEnumConstantsShared(Class<E> klass) {
        return klass.getEnumConstantsShared();
    }

    public void blockedOn(Thread t, Interruptible b) {
        t.blockedOn(b);
    }

    public void registerShutdownHook(int slot, boolean registerShutdownInProgress,
                                     Runnable hook) {
        Shutdown.add(slot, registerShutdownInProgress, hook);
    }

    public int getStackTraceDepth(Throwable t) {
        return t.getStackTraceDepth();
    }

    public StackTraceElement getStackTraceElement(Throwable t, int i) {
        return t.getStackTraceElement(i);
    }

    public String newStringUnsafe(char[] chars) {
        return new String(chars, true);
    }

    public Thread newThreadWithAcc(Runnable target,
                                   java.security.AccessControlContext acc) {
        return new Thread(target, acc);
    }

    public void invokeFinalize(Object o) throws Throwable {
        o.finalize();
    }
}
