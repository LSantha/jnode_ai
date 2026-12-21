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
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 */

package org.jnode.vm.compiler;

import java.util.HashMap;
import java.util.Map;

import org.jnode.vm.JvmType;
import org.jnode.vm.classmgr.VmClassLoader;
import org.jnode.vm.classmgr.VmConstMethodRef;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;

/**
 * Support for compiling signature-polymorphic call sites in the x86 JIT.
 *
 * <p>A signature-polymorphic call site is a call site whose descriptor is
 * chosen by the <em>caller</em>, e.g. {@code mh.invokeExact(I)I}. The method
 * named by the site does not exist in the class file; only the erased
 * {@code (Object...)Object} variant does. This VM therefore recognizes the
 * call sites by <em>owner</em> + <em>name</em> rather than by descriptor and
 * compiles them to a boxing + erased-call sequence (see
 * {@code X86BytecodeVisitor.visitSignaturePolymorphic}).
 * </p>
 *
 * <p>Resolution of the erased target is cached per {@link VmClassLoader};
 * failure to resolve yields {@code null} and the caller reports a compile
 * error (there is no useful fallback for a site like this).</p>
 */
public final class SignaturePolymorphic {

    private SignaturePolymorphic() {
    }

    /** Internal name of the only class that declares signature-polymorphic methods. */
    public static final String METHOD_HANDLE_INTERNAL_NAME = "java/lang/invoke/MethodHandle";
    private static final String METHOD_HANDLE_NAME = "java.lang.invoke.MethodHandle";

    /** The erased descriptor of every signature-polymorphic method. */
    public static final String ERASED_DESC = "([Ljava/lang/Object;)Ljava/lang/Object;";

    private static final String[] ERASED_NAMES = {
        "invokeExact",
        "invoke",
        "invokeBasic",
        "linkToVirtual",
        "linkToStatic",
        "linkToSpecial",
        "linkToInterface",
        "linkToNative",
    };

    private static final class Key {
        final VmClassLoader loader;
        final int id;

        Key(VmClassLoader loader, int id) {
            this.loader = loader;
            this.id = id;
        }

        @Override
        public int hashCode() {
            return (loader.hashCode() * 31) + id;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key other = (Key) o;
            return id == other.id && loader == other.loader;
        }
    }

    private static final Map<Key, VmMethod> ERASED = new HashMap<Key, VmMethod>();
    private static final Map<Key, VmMethod> HELPERS = new HashMap<Key, VmMethod>();

    /**
     * Is the given name one of the signature-polymorphic method names?
     */
    public static boolean isPolyName(String name) {
        switch (name) {
            case "invokeExact":
            case "invoke":
            case "invokeBasic":
            case "linkToVirtual":
            case "linkToStatic":
            case "linkToSpecial":
            case "linkToInterface":
            case "linkToNative":
                return true;
            default:
                return false;
        }
    }

    /**
     * Is this member-ref a signature-polymorphic call site?
     *
     * <p>This predicate runs inside the JIT for every invokestatic and
     * invokevirtual whose name merely happens to match a polymorphic name:
     * plain {@code "invoke"} alone covers {@code java.lang.reflect.Method.invoke},
     * {@code sun.reflect.MethodAccessorImpl.invoke}, {@code InvocationHandler.invoke},
     * {@code org.jnode.vm.VmReflection.invoke}, proxy handlers, RMI, JMX, ...
     * It must therefore be strictly side-effect free. The previous
     * implementation ran {@code loader.loadClass(owner)} on each of those
     * false-positive sites, which loaded classes at compile time during early
     * bootstrap, perturbed class-initialization order and broke the AWT
     * desktop with seemingly unrelated NPEs. Class loading is never done
     * here.</p>
     *
     * <p>All signature-polymorphic methods of this classlib are declared in
     * {@code java.lang.invoke.MethodHandle} itself: {@code invokeExact},
     * {@code invoke}, {@code invokeBasic} and the {@code linkTo*} family.
     * javac emits the receiver's <em>static type</em> as the constant-pool
     * owner. {@code MethodHandle}'s constructors are package-private, so no
     * subclass is nameable outside {@code java.lang.invoke}, and the j.l.i
     * internals as well as the InvokerBytecodeGenerator-generated invoker and
     * species classes all use {@code java/lang/invoke/MethodHandle} as the
     * owner. A subclass-typed owner is therefore accepted only when that
     * subclass is already loaded ({@code findLoadedClass}, a pure lookup); an
     * unloaded owner is treated as an ordinary call site.</p>
     *
     * @param ref the constant pool entry (unresolved)
     * @param loader the loader of the compiling class (never used to load)
     * @return true when the site is a signature-polymorphic call
     */
    public static boolean isPolymorphicSite(VmConstMethodRef ref, VmClassLoader loader) {
        if (!isPolyName(ref.getName())) {
            return false;
        }
        if (ERASED_DESC.equals(ref.getSignature())) {
            // The erased (Object[])Object form is an ordinary call site: it
            // links against the erased native methods directly. The indy
            // trampolines and the box/unbox helper sites use exactly this
            // form, so it must NOT be treated as polymorphic.
            return false;
        }
        final String owner = ref.getConstClass().getClassName().replace('/', '.');
        if (METHOD_HANDLE_NAME.equals(owner)) {
            // The declared class of every signature-polymorphic method: the
            // common case (javac receiver type == MethodHandle, and all
            // generated invoker/species/linkTo* sites).
            return true;
        }
        // Possible subclass-typed receiver (rare; j.l.i internals only).
        // Lookup-only: never load the class, even with resolve=false -- this
        // runs at JIT time in the bootstrap compiler.
        if (loader == null) {
            return false;
        }
        try {
            for (VmType<?> t = loader.findLoadedClass(owner); t != null; t = t.getSuperClass()) {
                if (METHOD_HANDLE_NAME.equals(t.getName())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Not loaded or unreadable: treat as an ordinary call site.
        }
        return false;
    }

    /**
     * Resolve a box/unbox helper on {@code org.jnode.vm.PolyInvokeSupport}.
     *
     * @param loader   loader to resolve with (cached per loader)
     * @param jvmType  the JvmType of to box (or the unboxed type for unbox)
     * @param box      true for box, false for unbox
     * @return the helper method, or null when not resolvable
     */
    public static VmMethod boxHelper(VmClassLoader loader, int jvmType, boolean box) {
        final String name;
        final String desc;
        if (box) {
            switch (jvmType) {
                case JvmType.BOOLEAN: name = "boxBoolean"; desc = "(Z)Ljava/lang/Object;"; break;
                case JvmType.BYTE:    name = "boxByte";    desc = "(B)Ljava/lang/Object;"; break;
                case JvmType.CHAR:    name = "boxChar";    desc = "(C)Ljava/lang/Object;"; break;
                case JvmType.SHORT:   name = "boxShort";   desc = "(S)Ljava/lang/Object;"; break;
                case JvmType.INT:     name = "boxInt";     desc = "(I)Ljava/lang/Object;"; break;
                case JvmType.FLOAT:   name = "boxFloat";   desc = "(F)Ljava/lang/Object;"; break;
                case JvmType.LONG:    name = "boxLong";    desc = "(J)Ljava/lang/Object;"; break;
                case JvmType.DOUBLE:  name = "boxDouble";  desc = "(D)Ljava/lang/Object;"; break;
                default: throw new IllegalArgumentException("cannot box " + jvmType);
            }
        } else {
            switch (jvmType) {
                case JvmType.BOOLEAN: name = "unboxBoolean"; desc = "(Ljava/lang/Object;)Z"; break;
                case JvmType.BYTE:    name = "unboxByte";    desc = "(Ljava/lang/Object;)B"; break;
                case JvmType.CHAR:    name = "unboxChar";    desc = "(Ljava/lang/Object;)C"; break;
                case JvmType.SHORT:   name = "unboxShort";   desc = "(Ljava/lang/Object;)S"; break;
                case JvmType.INT:     name = "unboxInt";     desc = "(Ljava/lang/Object;)I"; break;
                case JvmType.FLOAT:   name = "unboxFloat";   desc = "(Ljava/lang/Object;)F"; break;
                case JvmType.LONG:    name = "unboxLong";    desc = "(Ljava/lang/Object;)J"; break;
                case JvmType.DOUBLE:  name = "unboxDouble";  desc = "(Ljava/lang/Object;)D"; break;
                default: throw new IllegalArgumentException("cannot unbox " + jvmType);
            }
        }
        return helper(loader, name, desc);
    }

    private static int polyId(String name) {
        for (int i = 0; i < ERASED_NAMES.length; i++) {
            if (ERASED_NAMES[i].equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException("not a poly name: " + name);
    }

    /**
     * Resolve the erased method for a signature-polymorphic name, e.g.
     * {@code java.lang.invoke.MethodHandle.invokeExact([Ljava/lang/Object;)Ljava/lang/Object;}.
     *
     * @param loader loader to resolve with (cached per loader)
     * @param name   one of {@link #isPolyName(String)}
     * @return the erased method, or null when not resolvable
     */
    public static VmMethod erasedMethod(VmClassLoader loader, String name) {
        Key key = new Key(loader, polyId(name));
        synchronized (SignaturePolymorphic.class) {
            VmMethod cached = ERASED.get(key);
            if (cached != null) {
                return cached;
            }
            try {
                VmType<?> mh = loader.loadClass(METHOD_HANDLE_NAME, true);
                VmMethod m = mh.getMethod(name, ERASED_DESC);
                if (m != null) {
                    ERASED.put(key, m);
                }
                return m;
            } catch (Throwable t) {
                return null;
            }
        }
    }

    /**
     * Resolve a box/unbox helper on {@code org.jnode.vm.PolyInvokeSupport}.
     *
     * @param loader loader to resolve with (cached per loader)
     * @param name   helper method name
     * @param sig    helper method signature
     * @return the helper method, or null when not resolvable
     */
    public static VmMethod helper(VmClassLoader loader, String name, String sig) {
        int id = name.hashCode() & 0x7fffffff;
        Key key = new Key(loader, id);
        synchronized (SignaturePolymorphic.class) {
            VmMethod cached = HELPERS.get(key);
            if (cached != null && cached.getSignature().equals(sig)) {
                return cached;
            }
            try {
                VmType<?> cls = loader.loadClass("org.jnode.vm.PolyInvokeSupport", true);
                VmMethod m = cls.getMethod(name, sig);
                if (m != null) {
                    HELPERS.put(key, m);
                }
                return m;
            } catch (Throwable t) {
                return null;
            }
        }
    }

    /**
     * Is the given descriptor the erased signature (as opposed to a
     * call-site signature)?
     */
    public static boolean isErasedDescriptor(String descriptor) {
        return ERASED_DESC.equals(descriptor);
    }

    /**
     * Compute the argument offsets (in slots) relative to the current stack
     * pointer at the call site, matching the flush order of the JIT: the
     * receiver is pushed first, then the arguments in source order, so the
     * <em>last</em> argument ends up at offset 0 and the first argument at
     * offset (totalSlots - ownSlots).
     */
    public static int[] argumentSlotOffsets(int[] argTypes) {
        final int[] offsets = new int[argTypes.length];
        int slot = 0;
        for (int i = argTypes.length - 1; i >= 0; i--) {
            offsets[i] = slot;
            slot += JvmType.getCategory(argTypes[i]);
        }
        return offsets;
    }

    /**
     * Total number of slots the arguments occupy.
     */
    public static int argumentSlots(int[] argTypes) {
        int slots = 0;
        for (int t : argTypes) {
            slots += JvmType.getCategory(t);
        }
        return slots;
    }
}
