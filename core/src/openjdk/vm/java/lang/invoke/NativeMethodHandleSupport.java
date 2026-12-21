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

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

import sun.invoke.util.BytecodeDescriptor;

/**
 * Worker methods for the {@code java.lang.invoke} native stubs. This class
 * is deliberately separate from the stub classes themselves: JNode's native
 * mechanism transplants a stub's bytecode into the target native method, and
 * calls from such a transplanted frame into methods of the *same* stub class
 * fault. Keeping the logic here (a plain class) avoids the problem and also
 * keeps the stub classes themselves minimal.
 */
public final class NativeMethodHandleSupport {

    private NativeMethodHandleSupport() {
    }

    private static final sun.misc.Unsafe UNSAFE = sun.misc.Unsafe.getUnsafe();
    private static final long FLAGS_OFFSET = UNSAFE.objectFieldOffset(findPlainField(MemberName.class, "flags"));
    private static final long OFF_CLAZZ = UNSAFE.objectFieldOffset(findPlainField(MemberName.class, "clazz"));
    private static final long OFF_NAME = UNSAFE.objectFieldOffset(findPlainField(MemberName.class, "name"));
    private static final long OFF_TYPE = UNSAFE.objectFieldOffset(findPlainField(MemberName.class, "type"));
    private static final long OFF_FLAGS = FLAGS_OFFSET;
    private static final long OFF_RESOLUTION = UNSAFE.objectFieldOffset(findPlainField(MemberName.class, "resolution"));
    static final long CALL_SITE_TARGET_OFFSET =
            UNSAFE.objectFieldOffset(findPlainField(CallSite.class, "target"));

    private static Field findPlainField(Class<?> cls, String name) {
        try {
            return cls.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            throw new InternalError("no field " + name + " in " + cls, e);
        }
    }

    static long flagsOffset() {
        return FLAGS_OFFSET;
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Member resolution
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    static MemberName resolve(MemberName self, Class<?> caller) {
        Class<?> defc = self.getDeclaringClass();
        if (defc == null) {
            throw new LinkageError("no declaring class: " + self);
        }
        try {
            if (self.isConstructor()) {
                Constructor<?> ctor = findConstructor(defc, self.getMethodType());
                if (ctor == null) {
                    throw new NoSuchMethodError(defc.getName() + ".<init>" + self.getMethodType());
                }
                checkAccess(caller, ctor.getDeclaringClass(), ctor.getModifiers());
                setFlags(self, ctor.getModifiers());
                return self;
            }
            if (self.isField()) {
                Field f = findField(defc, self.getName(), self.getFieldType());
                if (f == null) {
                    throw new NoSuchFieldError(defc.getName() + "." + self.getName());
                }
                checkAccess(caller, f.getDeclaringClass(), f.getModifiers());
                setFlags(self, f.getModifiers());
                return self;
            }
            if (self.isMethod()) {
                Method m = findMethod(defc, self.getName(), self.getMethodType(),
                        self.getReferenceKind());
                if (m == null) {
                    throw new NoSuchMethodError(defc.getName() + "." + self.getName()
                        + BytecodeDescriptor.unparse(self.getMethodType()));
                }
                checkAccess(caller, m.getDeclaringClass(), m.getModifiers());
                setFlags(self, m.getModifiers());
                return self;
            }
            // REF_TYPE / REF_NONE: the declaring class is the member.
            return self;
        } catch (LinkageError e) {
            throw e;
        } catch (RuntimeException e) {
            LinkageError le = new LinkageError(String.valueOf(self));
            le.initCause(e);
            throw le;
        }
    }

    // HotSpot's init native fills the vmtarget/vmindex injected fields. JNode
    // has no such injected fields; instead, we materialize the descriptive
    // fields the plain Java API reads (clazz, name, type, flags), which is
    // all a MemberName built from a Method/Constructor/Field needs.
    static void init(MemberName self, Object ref) {
        if (ref instanceof Method) {
            Method m = (Method) ref;
            int mods = m.getModifiers();
            int rk;
            if (Modifier.isStatic(mods)) {
                rk = MethodHandleNatives.Constants.REF_invokeStatic;
            } else if (Modifier.isPrivate(mods)) {
                rk = MethodHandleNatives.Constants.REF_invokeSpecial;
            } else if (m.getDeclaringClass().isInterface()) {
                rk = MethodHandleNatives.Constants.REF_invokeInterface;
            } else {
                rk = MethodHandleNatives.Constants.REF_invokeVirtual;
            }
            fillMemberName(self, m.getDeclaringClass(), m.getName(),
                    MethodType.methodType(m.getReturnType(), m.getParameterTypes()),
                    flagsMods(MemberName.IS_METHOD, mods, rk));
            return;
        }
        if (ref instanceof Constructor) {
            Constructor<?> ctor = (Constructor<?>) ref;
            fillMemberName(self, ctor.getDeclaringClass(), "<init>",
                    MethodType.methodType(void.class, ctor.getParameterTypes()),
                    flagsMods(MemberName.IS_CONSTRUCTOR, ctor.getModifiers(),
                            MethodHandleNatives.Constants.REF_newInvokeSpecial));
            return;
        }
        if (ref instanceof Field) {
            Field f = (Field) ref;
            int mods = f.getModifiers();
            int rk = Modifier.isStatic(mods) ? MethodHandleNatives.Constants.REF_getStatic : MethodHandleNatives.Constants.REF_getField;
            fillMemberName(self, f.getDeclaringClass(), f.getName(), f.getType(),
                    flagsMods(MemberName.IS_FIELD, mods, rk));
            return;
        }
        throw new IllegalArgumentException("unsupported member: " + ref);
    }

    private static int flagsMods(int kind, int mods, int refKind) {
        return kind | (mods & 0xFFFF) | (refKind << 24);
    }

    private static void fillMemberName(MemberName self, Class<?> defc, String name,
                                       Object type, int flags) {
        UNSAFE.putObject(self, OFF_CLAZZ, defc);
        UNSAFE.putObject(self, OFF_NAME, name);
        UNSAFE.putObject(self, OFF_TYPE, type);
        UNSAFE.putInt(self, OFF_FLAGS, flags);
    }

    /** Clear the &quot;unresolved&quot; marker on a bare MemberName. Names returned by
     * this package's factories (getMembers and friends) describe members that
     * exist for sure (we found them with reflection), like VM-resolved names;
     * callers such as {@code DirectMethodHandle.make} require isResolved(). */
    private static void markResolved(MemberName mn) {
        UNSAFE.putObject(mn, OFF_RESOLUTION, null);
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Field offsets (used by BoundMethodHandle field accessors)
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    static long objectFieldOffset(MemberName self) {
        Field f = requireField(self);
        return UNSAFE.objectFieldOffset(f);
    }

    static long staticFieldOffset(MemberName self) {
        Field f = requireField(self);
        return UNSAFE.staticFieldOffset(f);
    }

    static Object staticFieldBase(MemberName self) {
        Field f = requireField(self);
        return UNSAFE.staticFieldBase(f);
    }

    private static Field requireField(MemberName self) {
        Field f = findField(self.getDeclaringClass(), self.getName(), self.getFieldType());
        if (f == null) {
            throw new InternalError("field not found: " + self);
        }
        return f;
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Member enumeration
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    /**
     * Enumerate members matching the query. Returns the number of matching
     * members (possibly larger than {@code found.length}, signalling the
     * caller to retry with a bigger buffer). Inaccessible members are
     * skipped. See {@link MethodHandleNatives#getMembers}.
     */
    static int getMembers(Class<?> defc, String matchName, String matchSig,
                          int matchFlags, Class<?> caller, int skip,
                          MemberName[] found) {
        boolean search = (matchFlags & (MethodHandleNatives.Constants.MN_SEARCH_SUPERCLASSES
                | MethodHandleNatives.Constants.MN_SEARCH_INTERFACES)) != 0;
        boolean wantMethod = (matchFlags & MemberName.IS_METHOD) != 0;
        boolean wantCtor = (matchFlags & MemberName.IS_CONSTRUCTOR) != 0;
        boolean wantField = (matchFlags & MemberName.IS_FIELD) != 0;
        boolean wantType = (matchFlags & MemberName.IS_TYPE) != 0;

        int matched = 0;
        int skipped = 0;
        int out = 0;
        for (Class<?> c : hierarchy(defc, search)) {
            if (wantField) {
                for (Field f : c.getDeclaredFields()) {
                    if (!matches(matchName, matchSig, f.getName(),
                            BytecodeDescriptor.unparse(f.getType()))) {
                        continue;
                    }
                    if (!verifyAccess(caller, c, f.getModifiers())) {
                        continue;
                    }
                    matched++;
                    if (skipped < skip) { skipped++; continue; }
                    if (out < found.length) {
                        found[out] = makeFieldName(c, f);
                        out++;
                    }
                }
            }
            if (wantMethod) {
                for (Method m : c.getDeclaredMethods()) {
                    if (!matches(matchName, matchSig, m.getName(), methodSig(m))) {
                        continue;
                    }
                    if (!verifyAccess(caller, c, m.getModifiers())) {
                        continue;
                    }
                    matched++;
                    if (skipped < skip) { skipped++; continue; }
                    if (out < found.length) {
                        found[out] = makeMethodName(c, m);
                        out++;
                    }
                }
            }
            if (wantCtor) {
                for (Constructor<?> ctor : c.getDeclaredConstructors()) {
                    String sig = BytecodeDescriptor.unparse(
                            MethodType.methodType(void.class, ctor.getParameterTypes()));
                    if (!matches(matchName, matchSig, "<init>", sig)) {
                        continue;
                    }
                    if (!verifyAccess(caller, c, ctor.getModifiers())) {
                        continue;
                    }
                    matched++;
                    if (skipped < skip) { skipped++; continue; }
                    if (out < found.length) {
                        found[out] = makeConstructorName(c, ctor);
                        out++;
                    }
                }
            }
            if (wantType) {
                for (Class<?> nt : c.getDeclaredClasses()) {
                    if (matchName != null && !nt.getSimpleName().equals(matchName)) {
                        continue;
                    }
                    if (!verifyAccess(caller, c, nt.getModifiers())) {
                        continue;
                    }
                    matched++;
                    if (skipped < skip) { skipped++; continue; }
                    if (out < found.length) {
                        found[out] = makeTypeName(nt);
                        out++;
                    }
                }
            }
        }
        return matched;
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Helpers
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    private static List<Class<?>> hierarchy(Class<?> defc, boolean withInterfaces) {
        List<Class<?>> out = new ArrayList<>();
        LinkedHashSet<Class<?>> ifaces = new LinkedHashSet<>();
        if (defc.isInterface()) {
            out.add(defc);
            collectInterfaces(defc, ifaces);
            out.addAll(ifaces);
            return out;
        }
        Class<?> c = defc;
        while (c != null) {
            out.add(c);
            c = c.getSuperclass();
        }
        if (withInterfaces) {
            for (Class<?> s : new ArrayList<Class<?>>(out)) {
                collectInterfaces(s, ifaces);
            }
            out.addAll(ifaces);
        }
        return out;
    }

    private static void collectInterfaces(Class<?> c, LinkedHashSet<Class<?>> out) {
        for (Class<?> iface : c.getInterfaces()) {
            if (out.add(iface)) {
                collectInterfaces(iface, out);
            }
        }
    }

    static Method findMethod(Class<?> defc, String name, MethodType type, byte refKind) {
        Class<?>[] params = type.parameterArray();
        Class<?> ret = type.returnType();
        for (Class<?> c : hierarchy(defc, true)) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name)) {
                    continue;
                }
                Class<?>[] mp = m.getParameterTypes();
                if (mp.length != params.length || !Arrays.equals(mp, params)) {
                    continue;
                }
                if (m.getReturnType() != ret) {
                    continue;
                }
                int mods = m.getModifiers();
                if (refKind == MethodHandleNatives.Constants.REF_invokeStatic) {
                    if (!Modifier.isStatic(mods)) {
                        continue;
                    }
                } else if (refKind == MethodHandleNatives.Constants.REF_invokeInterface) {
                    if (!c.isInterface()) {
                        continue;
                    }
                } else if (refKind == MethodHandleNatives.Constants.REF_invokeSpecial) {
                    if (Modifier.isStatic(mods)) {
                        continue;
                    }
                } else { // REF_invokeVirtual and friends
                    if (Modifier.isStatic(mods)) {
                        continue;
                    }
                    if (Modifier.isPrivate(mods)) {
                        continue;
                    }
                }
                return m;
            }
        }
        // Signature-polymorphic methods on java.lang.invoke.MethodHandle are
        // declared with the erased descriptor (Object...)Object; call sites
        // (and LambdaForm linker names) use descriptors for many different
        // signatures. Map any of those onto the one erased native method.
        // (The receiver class may be a MethodHandle subclass after virtual
        // re-resolution, so match on assignability rather than identity.)
        if (MethodHandle.class.isAssignableFrom(defc) && isSignaturePolymorphicName(name)) {
            try {
                Method erased = MethodHandle.class.getDeclaredMethod(name, Object[].class);
                if (erased.getReturnType() == Object.class) {
                    return erased;
                }
            } catch (NoSuchMethodException e) {
                // fall through
            }
        }
        return null;
    }

    private static boolean isSignaturePolymorphicName(String name) {
        return "invokeExact".equals(name) || "invoke".equals(name)
            || "invokeBasic".equals(name) || "invokeWithArguments".equals(name)
            || "linkToVirtual".equals(name) || "linkToStatic".equals(name)
            || "linkToSpecial".equals(name) || "linkToInterface".equals(name);
    }

    static Field findField(Class<?> defc, String name, Class<?> type) {
        for (Class<?> c : hierarchy(defc, true)) {
            try {
                Field f = c.getDeclaredField(name);
                if (f.getType() == type) {
                    return f;
                }
            } catch (NoSuchFieldException e) {
                continue;
            }
        }
        return null;
    }

    static Constructor<?> findConstructor(Class<?> defc, MethodType type) {
        if (defc.isInterface()) {
            return null;
        }
        try {
            return defc.getDeclaredConstructor(type.parameterArray());
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    static void checkAccess(Class<?> caller, Class<?> declaring, int modifiers) {
        if (caller == null) {
            return;
        }
        if (!sun.reflect.Reflection.verifyMemberAccess(caller, declaring, null, modifiers)) {
            throw new IllegalAccessError(caller + " cannot access " + declaring.getName()
                    + " (" + Modifier.toString(modifiers) + ")");
        }
    }

    static boolean verifyAccess(Class<?> caller, Class<?> declaring, int modifiers) {
        if (caller == null) {
            return true;
        }
        return sun.reflect.Reflection.verifyMemberAccess(caller, declaring, null, modifiers);
    }

    static void setFlags(MemberName self, int modifiers) {
        int flags = UNSAFE.getInt(self, FLAGS_OFFSET);
        UNSAFE.putInt(self, FLAGS_OFFSET, (flags & ~0x0000FFFF) | (modifiers & 0x0000FFFF));
    }

    private static boolean matches(String matchName, String matchSig, String name, String sig) {
        if (matchName != null && !matchName.equals(name)) {
            return false;
        }
        if (matchSig != null && !matchSig.equals(sig)) {
            return false;
        }
        return true;
    }

    private static String methodSig(Method m) {
        return BytecodeDescriptor.unparse(
                MethodType.methodType(m.getReturnType(), m.getParameterTypes()));
    }

    private static MemberName makeMethodName(Class<?> defc, Method m) {
        int mods = m.getModifiers();
        byte refKind;
        if (defc.isInterface()) {
            refKind = Modifier.isStatic(mods) ? MethodHandleNatives.Constants.REF_invokeStatic
                    : Modifier.isPrivate(mods) ? MethodHandleNatives.Constants.REF_invokeSpecial
                    : (byte) MethodHandleNatives.Constants.REF_invokeInterface;
        } else if (Modifier.isStatic(mods)) {
            refKind = MethodHandleNatives.Constants.REF_invokeStatic;
        } else if (Modifier.isPrivate(mods)) {
            refKind = MethodHandleNatives.Constants.REF_invokeSpecial;
        } else {
            refKind = MethodHandleNatives.Constants.REF_invokeVirtual;
        }
        MemberName mn = new MemberName(defc, m.getName(),
                MethodType.methodType(m.getReturnType(), m.getParameterTypes()), refKind);
        setFlags(mn, mods);
        markResolved(mn);
        return mn;
    }

    private static MemberName makeConstructorName(Class<?> defc, Constructor<?> ctor) {
        MemberName mn = new MemberName(defc, "<init>",
                MethodType.methodType(void.class, ctor.getParameterTypes()),
                MethodHandleNatives.Constants.REF_newInvokeSpecial);
        setFlags(mn, ctor.getModifiers());
        markResolved(mn);
        return mn;
    }

    private static MemberName makeFieldName(Class<?> defc, Field f) {
        int mods = f.getModifiers();
        byte refKind = (byte) (Modifier.isStatic(mods)
                ? MethodHandleNatives.Constants.REF_getStatic
                : MethodHandleNatives.Constants.REF_getField);
        MemberName mn = new MemberName(defc, f.getName(), f.getType(), refKind);
        setFlags(mn, mods);
        markResolved(mn);
        return mn;
    }

    private static MemberName makeTypeName(Class<?> type) {
        MemberName mn = new MemberName(type);
        setFlags(mn, type.getModifiers());
        markResolved(mn);
        return mn;
    }


    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Invocation dispatch (called from the NativeMethodHandle transplants)
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    private static final long FORM_OFFSET = UNSAFE.objectFieldOffset(findPlainField(MethodHandle.class, "form"));

    private static final java.util.concurrent.ConcurrentHashMap<MemberName, Object> MEMBER_CACHE =
            new java.util.concurrent.ConcurrentHashMap<MemberName, Object>();
    private static final java.util.concurrent.ConcurrentHashMap<MemberName,
            java.util.concurrent.ConcurrentHashMap<Class<?>, Method>> VTABLE_CACHE = new java.util.concurrent.ConcurrentHashMap<MemberName,
            java.util.concurrent.ConcurrentHashMap<Class<?>, Method>>();

    static Object dispatch(MethodHandle self, Object[] args) throws Throwable {
        if (self instanceof DirectMethodHandle) {
            DirectMethodHandle dmh = (DirectMethodHandle) self;
            MemberName m = dmh.member;
            if (isLinker(m)) {
                return dispatchLinked(args);
            }
            return invokeMember(m, args);
        }
        LambdaForm form = (LambdaForm) UNSAFE.getObject(self, FORM_OFFSET);
        if (form == null) {
            throw new InternalError("no form for " + self);
        }
        // LambdaForms take the invoked MethodHandle itself as argument 0
        // (see LambdaForm's "a0:L" convention used by the interpreter entries).
        Object[] av = new Object[args.length + 1];
        av[0] = self;
        System.arraycopy(args, 0, av, 1, args.length);
        return form.interpretWithArguments(av);
    }

    private static boolean isLinker(MemberName m) {
        if (m.getDeclaringClass() != MethodHandle.class) {
            return false;
        }
        String n = m.getName();
        return "linkToVirtual".equals(n) || "linkToStatic".equals(n)
            || "linkToSpecial".equals(n) || "linkToInterface".equals(n);
    }

    static Object dispatchLinked(Object[] args) throws Throwable {
        // The last argument is the target MemberName.
        MemberName m = (MemberName) args[args.length - 1];
        Object[] a = new Object[args.length - 1];
        System.arraycopy(args, 0, a, 0, a.length);
        return invokeMember(m, a);
    }

    static Object invokeMember(MemberName m, Object[] args) throws Throwable {
        boolean virtual = isVirtualMember(m);
        if (!virtual) {
            Object cached = MEMBER_CACHE.get(m);
            if (cached instanceof Method) {
                return invokeMethod((Method) cached, m, args);
            } else if (cached instanceof Field) {
                return invokeField((Field) cached, m, args);
            } else if (cached instanceof Constructor) {
                return invokeConstructor((Constructor<?>) cached, m, args);
            }
        }
        if (m.isConstructor()) {
            @SuppressWarnings("unchecked")
            Constructor<Object> ctor = (Constructor<Object>) findConstructor(
                    m.getDeclaringClass(), m.getMethodType());
            if (ctor == null) {
                throw new NoSuchMethodError(String.valueOf(m));
            }
            ctor.setAccessible(true);
            MEMBER_CACHE.put(m, ctor);
            return invokeConstructor(ctor, m, args);
        }
        if (m.isField()) {
            Field f = findField(m.getDeclaringClass(), m.getName(), m.getFieldType());
            if (f == null) {
                throw new NoSuchFieldError(m.getDeclaringClass().getName() + "." + m.getName());
            }
            f.setAccessible(true);
            MEMBER_CACHE.put(m, f);
            return invokeField(f, m, args);
        }
        // Signature-polymorphic members (invokeBasic/invokeExact/...) do not
        // exist as real methods: the only MethodHandle method is the erased
        // varargs one. The arguments that arrive here are exactly the erased
        // call's payload, i.e. [receiver, method args...] for instance
        // handles. Route them back through dispatch on the receiver handle.
        if (m.getDeclaringClass() == MethodHandle.class && isSignaturePolymorphicName(m.getName())) {
            byte rk = m.getReferenceKind();
            if (rk == MethodHandleNatives.Constants.REF_invokeVirtual
                    || rk == MethodHandleNatives.Constants.REF_invokeInterface
                    || rk == MethodHandleNatives.Constants.REF_invokeSpecial) {
                if (args.length < 1 || !(args[0] instanceof MethodHandle)) {
                    throw new WrongMethodTypeException(String.valueOf(m) + ": no receiver in " + java.util.Arrays.toString(args));
                }
                MethodHandle receiver = (MethodHandle) args[0];
                return dispatch(receiver, java.util.Arrays.copyOfRange(args, 1, args.length));
            }
            // Static signature-polymorphic member (no receiver): dispatch the
            // whole payload as-is via the linker path.
            return dispatchLinked(args);
        }
        Method method = findMethodForCall(m, args);
        if (method == null) {
            throw new NoSuchMethodError(m.getDeclaringClass().getName() + "."
                    + m.getName() + m.getMethodType());
        }
        method.setAccessible(true);
        if (!virtual) {
            MEMBER_CACHE.put(m, method);
        }
        return invokeMethod(method, m, args);
    }

    private static boolean isVirtualMember(MemberName m) {
        byte refKind = m.getReferenceKind();
        return refKind == MethodHandleNatives.Constants.REF_invokeVirtual
                || refKind == MethodHandleNatives.Constants.REF_invokeInterface;
    }

    // Virtual calls must dispatch on the receiver's runtime class; JNode's
    // reflective dispatch is static (it jumps to the declaring class' compiled
    // code), so resolve the actual override here. Results are cached per
    // (member, receiver class).
    private static Method findMethodForCall(MemberName m, Object[] args) {
        byte refKind = m.getReferenceKind();
        boolean isVirtual = (refKind == MethodHandleNatives.Constants.REF_invokeVirtual)
                || (refKind == MethodHandleNatives.Constants.REF_invokeInterface);
        Class<?> receiver = (!isVirtual || args.length == 0) ? null : (args[0] == null ? null : args[0].getClass());
        if (receiver == null) {
            return findMethod(m.getDeclaringClass(), m.getName(), m.getMethodType(),
                    m.getReferenceKind());
        }
        java.util.concurrent.ConcurrentHashMap<Class<?>, Method> vc = VTABLE_CACHE.get(m);
        if (vc != null) {
            Method cached = vc.get(receiver);
            if (cached != null) {
                return cached;
            }
        }
        Method found = findMethod(receiver, m.getName(), m.getMethodType(), m.getReferenceKind());
        if (found != null) {
            vc = VTABLE_CACHE.get(m);
            if (vc == null) {
                vc = new java.util.concurrent.ConcurrentHashMap<Class<?>, Method>();
                java.util.concurrent.ConcurrentHashMap<Class<?>, Method> prev = VTABLE_CACHE.putIfAbsent(m, vc);
                if (prev != null) {
                    vc = prev;
                }
            }
            vc.put(receiver, found);
        }
        return found;
    }

    private static Object invokeMethod(Method method, MemberName m, Object[] args)
            throws Throwable {
        boolean stat = Modifier.isStatic(method.getModifiers());
        int expected = method.getParameterTypes().length + (stat ? 0 : 1);
        if (args.length != expected) {
            throw new WrongMethodTypeException(m + " expects " + expected + " args, got " + args.length);
        }
        Object target = stat ? null : args[0];
        Object[] params = stat ? args : Arrays.copyOfRange(args, 1, args.length);
        try {
            return method.invoke(target, params);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        } catch (IllegalArgumentException e) {
            throw new WrongMethodTypeException(m + ": " + e);
        }
    }

    private static Object invokeConstructor(Constructor<?> ctor, MemberName m, Object[] args)
            throws Throwable {
        if (args.length != ctor.getParameterTypes().length) {
            throw new WrongMethodTypeException(m + " expects " + ctor.getParameterTypes().length
                    + " args, got " + args.length);
        }
        try {
            return ctor.newInstance(args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        } catch (IllegalArgumentException e) {
            throw new WrongMethodTypeException(m + ": " + e);
        }
    }

    private static Object invokeField(Field field, MemberName m, Object[] args) throws Throwable {
        boolean stat = Modifier.isStatic(field.getModifiers());
        boolean isGetter = m.getReferenceKind() == MethodHandleNatives.Constants.REF_getField
                || m.getReferenceKind() == MethodHandleNatives.Constants.REF_getStatic;
        Object target = stat ? null : args[0];
        if (isGetter) {
            return field.get(target);
        }
        Object value = stat ? args[0] : args[1];
        field.set(target, value);
        return null;
    }
}
