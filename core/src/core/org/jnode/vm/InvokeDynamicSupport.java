/*
 * $Id$
 *
 * Copyright (C) 2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the GNU General Public License as published by the Free Software
 * Foundation; either version 2.1 of the License, or (at your option) any
 * later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 */

package org.jnode.vm;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleInfo;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.security.AccessController;
import java.security.CodeSource;
import java.security.PrivilegedAction;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.jnode.vm.classmgr.VmBootstrapMethod;
import org.jnode.vm.classmgr.VmCP;
import org.jnode.vm.classmgr.VmConstClass;
import org.jnode.vm.classmgr.VmConstFieldRef;
import org.jnode.vm.classmgr.VmConstInvokeDynamic;
import org.jnode.vm.classmgr.VmConstMethodHandle;
import org.jnode.vm.classmgr.VmConstMethodRef;
import org.jnode.vm.classmgr.VmConstMethodType;
import org.jnode.vm.classmgr.VmConstString;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.facade.VmUtils;

/**
 * Runtime support for the {@code invokedynamic} instruction.
 *
 * <p>The JIT compiles an {@code invokedynamic} call site into a static call
 * to a per-site trampoline method. The trampoline is a small synthetic class
 * (generated here) whose signature matches the call site descriptor exactly.
 * On first execution the trampoline calls {@link #link(Class, int)}, which
 * resolves the bootstrap method and its static arguments from the caller's
 * constant pool, invokes it and caches the resulting {@link CallSite}.
 * On subsequent invocations the trampoline boxes the arguments into an
 * {@code Object[]}, calls the site's target via the erased
 * {@code MethodHandle.invokeExact} native, unboxes the result and returns it.
 *
 * <p>Bootstrap argument decoding reads the caller's constant pool directly,
 * using the VM's own constant-pool implementation, so arbitrary bootstrap
 * methods (e.g. {@code LambdaMetafactory}) work unchanged.
 */
public final class InvokeDynamicSupport {

    private InvokeDynamicSupport() {
    }

    private static final class Key {
        final String callerName;
        final int loaderId;
        final int cpIndex;

        Key(String callerName, int loaderId, int cpIndex) {
            this.callerName = callerName;
            this.loaderId = loaderId;
            this.cpIndex = cpIndex;
        }

        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            Key other = (Key) o;
            return cpIndex == other.cpIndex && loaderId == other.loaderId && callerName.equals(other.callerName);
        }

        public int hashCode() {
            return (callerName.hashCode() * 31 + loaderId) * 31 + cpIndex;
        }
    }

    private static final ConcurrentHashMap<Key, VmMethod> TRAMPOLINES =
            new ConcurrentHashMap<Key, VmMethod>();
    private static final AtomicLong TRAMPOLINE_COUNTER = new AtomicLong();

    /**
     * Called by the generated trampoline on its first invocation. Links the
     * call site and returns the CallSite. Subsequent calls must reuse the
     * cached site (the trampoline does that itself).
     *
     * @param caller  the class declaring the invokedynamic call site
     * @param cpIndex the index of the invokedynamic entry in the caller's constant pool
     * @return the bootstrap-produced call site (never {@code null})
     * @throws BootstrapMethodError if linking fails
     */
    public static CallSite link(Class<?> caller, int cpIndex) {
        try {
            VmType<?> type = VmType.fromClass(caller);
            VmCP cp = type.getCP();
            VmConstInvokeDynamic site = cp.getConstInvokeDynamic(cpIndex);
            if (site == null) {
                throw new BootstrapMethodError("no invokedynamic entry at constant pool index "
                        + cpIndex + " of " + caller);
            }
            VmBootstrapMethod[] bootstrapMethods = cp.getBootstrapMethods();
            if (bootstrapMethods == null || site.getBootstrapMethodAttrIndex() >= bootstrapMethods.length) {
                throw new BootstrapMethodError("no BootstrapMethods entry for invokedynamic site #"
                        + cpIndex + " in " + caller);
            }
            VmBootstrapMethod bsm = bootstrapMethods[site.getBootstrapMethodAttrIndex()];

            MethodHandle bsmHandle = resolveMethodHandle(cp, bsm.getMethodRef(), caller);

            Object[] bsmArgs = new Object[bsm.getArguments().length];
            for (int i = 0; i < bsmArgs.length; i++) {
                bsmArgs[i] = resolveConstant(cp, bsm.getArguments()[i], caller);
            }

            MethodHandles.Lookup lookup = fullPowerLookup(caller);
            MethodType siteType = MethodType.fromMethodDescriptorString(site.getDescriptor(), caller.getClassLoader());

            Object[] allArgs = new Object[3 + bsmArgs.length];
            allArgs[0] = lookup;
            allArgs[1] = site.getName();
            allArgs[2] = siteType;
            System.arraycopy(bsmArgs, 0, allArgs, 3, bsmArgs.length);

            Object result;
            try {
                result = bsmHandle.invokeWithArguments(allArgs);
            } catch (Throwable t) {
                throw new BootstrapMethodError("bootstrap method invocation failed for "
                        + site.getName() + site.getDescriptor(), t);
            }
            if (!(result instanceof CallSite)) {
                throw new BootstrapMethodError("bootstrap method did not return a CallSite: " + result);
            }
            return (CallSite) result;
        } catch (BootstrapMethodError e) {
            throw e;
        } catch (Throwable t) {
            throw new BootstrapMethodError("indy site linkage failed for " + caller + " #" + cpIndex, t);
        }
    }

    /**
     * Return (and if necessary create) the VmMethod for the per-site trampoline
     * the JIT uses to call the call site. Called at compile time only.
     */
    public static VmMethod getOrCreateTrampoline(VmType caller, int cpIndex, String name,
                                                 String descriptor) {
        Key key = new Key(caller.getName(), System.identityHashCode(caller.getLoader()), cpIndex);
        VmMethod cached = TRAMPOLINES.get(key);
        if (cached != null) {
            return cached;
        }
        synchronized (TRAMPOLINES) {
            VmMethod m = TRAMPOLINES.get(key);
            if (m == null) {
                m = createTrampolineClass(caller, cpIndex, descriptor);
                TRAMPOLINES.put(key, m);
            }
            return m;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, VmMethod> POLY_TRAMPOLINES =
            new ConcurrentHashMap<String, VmMethod>();

    /**
     * Return (and if necessary create) the trampoline for a signature-
     * polymorphic call site. Used by the L2 compiler, which cannot emit the
     * boxing + erased-call sequence inline: the trampoline is a plain static
     * method that boxes its arguments into an {@code Object[]}, calls the
     * erased {@code MethodHandle} entry point and unboxes the result. For
     * virtual sites the receiver handle is the trampoline's first parameter.
     * Stateless, so cached per (loader, name, descriptor, virtual).
     */
    public static VmMethod getOrCreatePolyTrampoline(VmType caller, String name,
                                                     String descriptor, boolean virtual) {
        Key key = new Key(caller.getName(), System.identityHashCode(caller.getLoader()), 0);
        String cacheKey = key.loaderId + "|" + (virtual ? "v" : "s") + "|" + name + "|" + descriptor;
        VmMethod cached = POLY_TRAMPOLINES.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        synchronized (POLY_TRAMPOLINES) {
            cached = POLY_TRAMPOLINES.get(cacheKey);
            if (cached == null) {
                cached = createPolyTrampolineClass(caller, name, descriptor, virtual);
                POLY_TRAMPOLINES.put(cacheKey, cached);
            }
            return cached;
        }
    }

    private static VmMethod createPolyTrampolineClass(VmType caller, String name,
                                                      String descriptor, boolean virtual) {
        long id = TRAMPOLINE_COUNTER.getAndIncrement();
        String className = "org/jnode/poly/PolySite" + id;
        byte[] bytes = new Generator().generatePoly(name, descriptor, virtual, className);
        ProtectionDomain pd = callerProtectionDomain(caller);
        try {
            VmType<?> defined = (VmType<?>) caller.getLoader()
                    .defineClass(className, bytes, 0, bytes.length, pd);
            defined.link();
            String trampDesc = virtual
                ? "(Ljava/lang/invoke/MethodHandle;" + descriptor.substring(1)
                : descriptor;
            VmMethod method = defined.getMethod("trampoline", trampDesc);
            if (method == null) {
                throw new IllegalStateException("generated poly trampoline has no method " + trampDesc);
            }
            return method;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("failed to define poly trampoline " + className, e);
        }
    }

    /**
     * Whether per-site support classes can be generated in the current
     * phase: on a running VM, or during the bootimage build, where the class
     * manager is live and the generated classes become part of the image
     * (so no call site needs generation at runtime).
     */
    public static boolean canGenerateSites() {
        // VmUtils.isWritingImage() is also true in a VM-less process (and in
        // the unit-test JVM), where there is no class manager to generate
        // sites with. The bootimage build therefore sets an explicit flag
        // around NativeCodeCompiler.compileBootstrap.
        return org.jnode.vm.facade.VmUtils.isRunningVm() || bootImageCompile;
    }

    /** True while NativeCodeCompiler.compileBootstrap compiles an AOT method. */
    private static boolean bootImageCompile;

    /**
     * Mark the start of a bootimage (AOT) compilation, so the compiler
     * visitors may generate per-site trampolines into the image.
     *
     * @return the previous value, to pass to {@link #restoreBootImageCompile}
     */
    public static boolean enterBootImageCompile() {
        final boolean previous = bootImageCompile;
        bootImageCompile = true;
        return previous;
    }

    public static void restoreBootImageCompile(boolean previous) {
        bootImageCompile = previous;
    }

    private static VmMethod createTrampolineClass(VmType caller, int cpIndex, String descriptor) {
        // Deterministic per call site. A global counter is NOT safe: its
        // value is baked into the bootimage during AOT generation and can
        // reset (the AtomicLong is an in-exact host object), so runtime
        // generation would restart at Site0 and collide with the trampolines
        // already in the image. Reusing an existing name makes defineClass
        // return the old site class, whose "trampoline" method has a
        // different descriptor. The '_' also keeps the new names disjoint
        // from the numeric AOT ones.
        final String key = caller.getName() + '#' + cpIndex + '#' + descriptor;
        String className = "org/jnode/indy/Site_" + Integer.toHexString(key.hashCode());
        for (int salt = 0; caller.getLoader().findLoadedClass(className) != null; salt++) {
            className = "org/jnode/indy/Site_" + Integer.toHexString(key.hashCode())
                + "_" + salt;
        }

        byte[] bytes = new Generator().generate(caller.getName(), cpIndex, descriptor, className);
        ProtectionDomain pd = callerProtectionDomain(caller);
        try {
            // Define the trampoline in the caller's loader: the trampoline
            // references the caller's classes (descriptor, bootstrap class,
            // checkcast), which are not visible to the VM system loader.
            // The name avoids the org.jnode.vm / java.lang prefixes that
            // non-system loaders are not allowed to define.
            VmType<?> defined = (VmType<?>) caller.getLoader()
                    .defineClass(className, bytes, 0, bytes.length, pd);
            // The trampoline is never reached through the constant pool, so the
            // usual resolution path that links (prepare/verify/compile) a class
            // never runs for it. Link it explicitly here: the caller's compiled
            // code calls through the shared-statics slot, which is only filled
            // when the method is compiled.
            defined.link();
            VmMethod method = defined.getMethod("trampoline", descriptor);
            if (method == null) {
                throw new IllegalStateException("generated trampoline has no method " + descriptor);
            }
            return method;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("failed to define indy trampoline " + className, e);
        }
    }

    private static ProtectionDomain callerProtectionDomain(VmType caller) {
        try {
            Class<?> callerClass = caller.asClass();
            if (callerClass != null) {
                ProtectionDomain pd = callerClass.getProtectionDomain();
                if (pd != null) {
                    return pd;
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        final CodeSource src = new CodeSource(null, (Certificate[]) null);
        return AccessController.doPrivileged(new PrivilegedAction<ProtectionDomain>() {
            public ProtectionDomain run() {
                return new ProtectionDomain(src, null);
            }
        });
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Bootstrap method resolution
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    private static org.jnode.vm.classmgr.VmClassLoader vmLoader(Class<?> caller) {
        return VmType.fromClass(caller).getLoader();
    }

    private static MethodHandle resolveMethodHandle(VmCP cp, int cpIndex, Class<?> caller) throws Exception {
        VmConstMethodHandle mh = cp.getConstMethodHandle(cpIndex);
        if (mh == null) {
            throw new BootstrapMethodError("expected CONSTANT_MethodHandle at constant pool index " + cpIndex);
        }
        int kind = mh.getReferenceKind();
        int refIndex = mh.getReferenceIndex();
        MethodHandles.Lookup lookup = fullPowerLookup(caller);
        ClassLoader callerLoader = caller.getClassLoader();
        org.jnode.vm.classmgr.VmClassLoader vmLoader = vmLoader(caller);

        switch (kind) {
            case MethodHandleInfo.REF_getField: // 1
            case MethodHandleInfo.REF_getStatic: // 2
            case MethodHandleInfo.REF_putField: // 3
            case MethodHandleInfo.REF_putStatic: // 4
            {
                VmConstFieldRef ref = cp.getConstFieldRef(refIndex);
                ref.resolve(vmLoader);
                Class<?> decl = resolveClass(ref.getConstClass(), caller);
                Class<?> ftype = fieldType(ref.getSignature(), callerLoader);
                switch (kind) {
                    case MethodHandleInfo.REF_getField:
                        return lookup.findGetter(decl, ref.getName(), ftype);
                    case MethodHandleInfo.REF_getStatic:
                        return lookup.findStaticGetter(decl, ref.getName(), ftype);
                    case MethodHandleInfo.REF_putField:
                        return lookup.findSetter(decl, ref.getName(), ftype);
                    default:
                        return lookup.findStaticSetter(decl, ref.getName(), ftype);
                }
            }
            case MethodHandleInfo.REF_invokeVirtual: // 5
            case MethodHandleInfo.REF_invokeStatic: // 6
            case MethodHandleInfo.REF_invokeSpecial: // 7
            case MethodHandleInfo.REF_newInvokeSpecial: // 8
            case MethodHandleInfo.REF_invokeInterface: // 9
            {
                VmConstMethodRef ref = cp.getConstMethodRef(refIndex);
                ref.resolve(vmLoader);
                Class<?> decl = resolveClass(ref.getConstClass(), caller);
                MethodType type = MethodType.fromMethodDescriptorString(ref.getSignature(), callerLoader);
                switch (kind) {
                    case MethodHandleInfo.REF_invokeVirtual:
                        return lookup.findVirtual(decl, ref.getName(), type);
                    case MethodHandleInfo.REF_invokeStatic:
                        return lookup.findStatic(decl, ref.getName(), type);
                    case MethodHandleInfo.REF_invokeSpecial:
                        return lookup.findSpecial(decl, ref.getName(), type, caller);
                    case MethodHandleInfo.REF_newInvokeSpecial:
                        return lookup.findConstructor(decl, type);
                    default: // REF_invokeInterface
                        return lookup.findVirtual(decl, ref.getName(), type);
                }
            }
            default:
                throw new BootstrapMethodError("unsupported method handle reference kind " + kind);
        }
    }

    private static Object resolveConstant(VmCP cp, int index, Class<?> caller) throws Exception {
        Object entry = cp.getAny(index);
        if (!(entry instanceof org.jnode.vm.classmgr.VmConstObject)) {
            throw new BootstrapMethodError("unsupported invokedynamic bootstrap argument at constant pool index "
                    + index + " (class " + (entry == null ? "null" : entry.getClass().getName()) + ")");
        }
        org.jnode.vm.classmgr.VmConstObject e = (org.jnode.vm.classmgr.VmConstObject) entry;
        ClassLoader loader = caller.getClassLoader();
        switch (e.getConstType()) {
            case org.jnode.vm.classmgr.VmConstObject.CONST_STRING:
                return VmUtils.getVm().getSharedStatics().getStringEntry(((VmConstString) e).getSharedStaticsIndex());
            case org.jnode.vm.classmgr.VmConstObject.CONST_CLASS: {
                VmConstClass cls = (VmConstClass) e;
                cls.resolve(vmLoader(caller));
                return cls.getResolvedVmClass().asClass();
            }
            case org.jnode.vm.classmgr.VmConstObject.CONST_METHODTYPE: {
                VmConstMethodType mtype = (VmConstMethodType) e;
                return MethodType.fromMethodDescriptorString(mtype.getDescriptor(cp), loader);
            }
            case org.jnode.vm.classmgr.VmConstObject.CONST_METHODHANDLE:
                return resolveMethodHandle(cp, index, caller);
            case org.jnode.vm.classmgr.VmConstObject.CONST_INT:
                return Integer.valueOf(cp.getInt(index));
            case org.jnode.vm.classmgr.VmConstObject.CONST_LONG:
                return Long.valueOf(cp.getLong(index));
            case org.jnode.vm.classmgr.VmConstObject.CONST_FLOAT:
                return Float.valueOf(cp.getFloat(index));
            case org.jnode.vm.classmgr.VmConstObject.CONST_DOUBLE:
                return Double.valueOf(cp.getDouble(index));
            default:
                throw new BootstrapMethodError("unsupported invokedynamic bootstrap argument constant tag "
                        + e.getConstType() + " at index " + index);
        }
    }

    private static Class<?> resolveClass(VmConstClass ref, Class<?> caller) {
        return ref.getResolvedVmClass().asClass();
    }

    private static Class<?> fieldType(String descriptor, ClassLoader loader) throws Exception {
        // Decode a field descriptor by parsing it as a no-arg method descriptor.
        return MethodType.fromMethodDescriptorString("(" + descriptor + ")V", loader).returnType();
    }

    private static Object IMPL_LOOKUP;

    private static synchronized MethodHandles.Lookup fullPowerLookup(Class<?> caller) {
        try {
            if (IMPL_LOOKUP == null) {
                Class<?> lookupClass = Class.forName("java.lang.invoke.MethodHandles$Lookup");
                Field f = lookupClass.getDeclaredField("IMPL_LOOKUP");
                f.setAccessible(true);
                IMPL_LOOKUP = f.get(null);
            }
            java.lang.reflect.Method in = IMPL_LOOKUP.getClass().getMethod("in", Class.class);
            return (MethodHandles.Lookup) in.invoke(IMPL_LOOKUP, caller);
        } catch (Throwable t) {
            throw new IllegalStateException("failed to obtain full-power Lookup", t);
        }
    }

    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
    // Trampoline generation
    // ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

    private static final class Generator {

    private final java.io.ByteArrayOutputStream cpBytes = new java.io.ByteArrayOutputStream();
    private int cpIndexCounter = 1;
    private final Map<String, Integer> cpCache = new HashMap<String, Integer>();

    private void cpU1(int v) {
        cpBytes.write(v & 0xff);
    }

    private void cpU2(int v) {
        cpBytes.write((v >>> 8) & 0xff);
        cpBytes.write(v & 0xff);
    }

    private int cpUtf8(String s) {
        String key = "1 " + s;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        cpU1(1);
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        cpU2(b.length);
        cpBytes.write(b, 0, b.length);
        return remember(key);
    }

    private int cpClass(String internalName) {
        String key = "7 " + internalName;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        int utf8 = cpUtf8(internalName);
        cpU1(7);
        cpU2(utf8);
        return remember(key);
    }

    private int cpNameAndType(String name, String desc) {
        String key = "12 " + name + " " + desc;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        int nameIdx = cpUtf8(name);
        int descIdx = cpUtf8(desc);
        cpU1(12);
        cpU2(nameIdx);
        cpU2(descIdx);
        return remember(key);
    }

    private int cpMethodref(int classIdx, String name, String desc) {
        String key = "10 " + classIdx + " " + name + " " + desc;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        int nat = cpNameAndType(name, desc);
        cpU1(10);
        cpU2(classIdx);
        cpU2(nat);
        return remember(key);
    }

    private int cpFieldref(int classIdx, String name, String desc) {
        String key = "9 " + classIdx + " " + name + " " + desc;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        int nat = cpNameAndType(name, desc);
        cpU1(9);
        cpU2(classIdx);
        cpU2(nat);
        return remember(key);
    }

    private int cpInt(int v) {
        String key = "3 " + v;
        Integer idx = cpCache.get(key);
        if (idx != null) {
            return idx;
        }
        cpU1(3);
        cpU2((v >>> 16) & 0xffff);
        cpU2(v & 0xffff);
        return remember(key);
    }

    private int remember(String key) {
        int idx = cpIndexCounter++;
        cpCache.put(key, idx);
        return idx;
    }

    private static boolean isPrimitive(String t) {
        return t.length() == 1;
    }

    private static boolean isReference(String t) {
        return t.charAt(0) == 'L' || t.charAt(0) == '[';
    }

    private static String internalName(String type) {
        if (type.charAt(0) == 'L') {
            return type.substring(1, type.length() - 1);
        }
        return type;
    }

    private static String toInternalName(String className) {
        return className.replace('.', '/');
    }

    private static List<String> parseParams(String descriptor) {
        List<String> params = new ArrayList<String>();
        int i = 1; // skip '('
        while (descriptor.charAt(i) != ')') {
            int start = i;
            char c = descriptor.charAt(i);
            if (c == 'L') {
                i = descriptor.indexOf(';', i) + 1;
            } else if (c == '[') {
                while (descriptor.charAt(i) == '[') {
                    i++;
                }
                if (descriptor.charAt(i) == 'L') {
                    i = descriptor.indexOf(';', i) + 1;
                } else {
                    i += 1;
                }
            } else {
                i += 1;
            }
            params.add(descriptor.substring(start, i));
        }
        return params;
    }

    private static String returnDescriptor(String descriptor) {
        return descriptor.substring(descriptor.indexOf(')') + 1);
    }

    private static String boxClass(String p) {
        switch (p.charAt(0)) {
            case 'I': return "java/lang/Integer";
            case 'J': return "java/lang/Long";
            case 'F': return "java/lang/Float";
            case 'D': return "java/lang/Double";
            case 'Z': return "java/lang/Boolean";
            case 'B': return "java/lang/Byte";
            case 'S': return "java/lang/Short";
            case 'C': return "java/lang/Character";
            default: throw new IllegalArgumentException(p);
        }
    }

    private static String boxDesc(String p) {
        switch (p.charAt(0)) {
            case 'I': return "(I)Ljava/lang/Integer;";
            case 'J': return "(J)Ljava/lang/Long;";
            case 'F': return "(F)Ljava/lang/Float;";
            case 'D': return "(D)Ljava/lang/Double;";
            case 'Z': return "(Z)Ljava/lang/Boolean;";
            case 'B': return "(B)Ljava/lang/Byte;";
            case 'S': return "(S)Ljava/lang/Short;";
            case 'C': return "(C)Ljava/lang/Character;";
            default: throw new IllegalArgumentException(p);
        }
    }

    private static String unboxMethodName(String p) {
        switch (p.charAt(0)) {
            case 'I': return "intValue";
            case 'J': return "longValue";
            case 'F': return "floatValue";
            case 'D': return "doubleValue";
            case 'Z': return "booleanValue";
            case 'B': return "byteValue";
            case 'S': return "shortValue";
            case 'C': return "charValue";
            default: throw new IllegalArgumentException(p);
        }
    }

    private static String unboxDesc(String p) {
        switch (p.charAt(0)) {
            case 'I': return "()I";
            case 'J': return "()J";
            case 'F': return "()F";
            case 'D': return "()D";
            case 'Z': return "()Z";
            case 'B': return "()B";
            case 'S': return "()S";
            case 'C': return "()C";
            default: throw new IllegalArgumentException(p);
        }
    }

    private static void emitLoad(byte[] out, int[] cursor, String type, int slot) {
        int base;
        switch (type.charAt(0)) {
            case 'L': case '[': base = 0x2A; break;  // aload_0
            case 'J': base = 0x1E; break;             // lload_0
            case 'F': base = 0x22; break;             // fload_0
            case 'D': base = 0x26; break;             // dload_0
            default:  base = 0x1A; break;             // iload_0
        }
        if (slot < 4) {
            out[cursor[0]++] = (byte) (base + slot);
        } else {
            switch (type.charAt(0)) {
                case 'L': case '[': out[cursor[0]++] = 0x19; break; // aload
                case 'J': out[cursor[0]++] = 0x16; break;           // lload
                case 'F': out[cursor[0]++] = 0x17; break;           // fload
                case 'D': out[cursor[0]++] = 0x18; break;           // dload
                default:  out[cursor[0]++] = 0x15; break;           // iload
            }
            out[cursor[0]++] = (byte) slot;
        }
    }

    private static void emitPushInt(byte[] out, int[] cursor, int value) {
        if (value == -1) {
            out[cursor[0]++] = 0x02; // iconst_m1
        } else if (value <= 5) {
            out[cursor[0]++] = (byte) (0x03 + value);
        } else if (value <= 127) {
            out[cursor[0]++] = 0x10;
            out[cursor[0]++] = (byte) value;
        } else if (value <= 32767) {
            out[cursor[0]++] = 0x11;
            out[cursor[0]++] = (byte) (value >>> 8);
            out[cursor[0]++] = (byte) value;
        } else {
            throw new IllegalArgumentException("push too big");
        }
    }

    private static void emitOp3(byte[] out, int[] cursor, int op, int idx) {
        out[cursor[0]++] = (byte) op;
        out[cursor[0]++] = (byte) (idx >>> 8);
        out[cursor[0]++] = (byte) idx;
    }

    private static void emitLdcw(byte[] out, int[] cursor, int idx) {
        out[cursor[0]++] = 0x13; // ldc_w
        out[cursor[0]++] = (byte) (idx >>> 8);
        out[cursor[0]++] = (byte) idx;
    }

    private static void emitU2(byte[] out, int[] cursor, int v) {
        out[cursor[0]++] = (byte) (v >>> 8);
        out[cursor[0]++] = (byte) v;
    }

    private static int maxStackFor(int paramCount) {
        return Math.max(8, paramCount + 4);
    }

    private static void writeU2(java.io.ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xff);
        out.write(v & 0xff);
    }

    private static void writeU4(java.io.ByteArrayOutputStream out, long v) {
        out.write((int) ((v >>> 24) & 0xff));
        out.write((int) ((v >>> 16) & 0xff));
        out.write((int) ((v >>> 8) & 0xff));
        out.write((int) (v & 0xff));
    }

    private static void writeMethod(java.io.ByteArrayOutputStream out,
                                    int nameIdx, int descIdx, int access,
                                    int maxStack, int maxLocals, byte[] code, int codeUtf8) {
        writeU2(out, access);
        writeU2(out, nameIdx);
        writeU2(out, descIdx);
        writeU2(out, 1); // one attribute: Code
        writeU2(out, codeUtf8);
        long attrLen = 2 + 2 + 4 + code.length + 2 + 2;
        writeU4(out, attrLen);
        writeU2(out, maxStack);
        writeU2(out, maxLocals);
        writeU4(out, code.length & 0xffffffffL);
        out.write(code, 0, code.length);
        writeU2(out, 0); // exception table length
        writeU2(out, 0); // code attributes
    }

    byte[] generate(String callerName, int cpIndex, String descriptor, String className) {
        List<String> params = parseParams(descriptor);
        String returnType = returnDescriptor(descriptor);

        int[] slotStart = new int[params.size()];
        int slot = 0;
        for (int p = 0; p < params.size(); p++) {
            slotStart[p] = slot;
            String t = params.get(p);
            slot += (t.equals("J") || t.equals("D")) ? 2 : 1;
        }
        int maxLocals = Math.max(1, slot);
        int maxStack = Math.max(8, params.size() + 4);

        // ---- constant pool
        int thisClass = cpClass(className);
        int objectClass = cpClass("java/lang/Object");
        int objectInit = cpMethodref(objectClass, "<init>", "()V");
        int callSiteClass = cpClass("java/lang/invoke/CallSite");
        int methodHandleClass = cpClass("java/lang/invoke/MethodHandle");
        int supportClass = cpClass("org/jnode/vm/InvokeDynamicSupport");
        int linkMethod = cpMethodref(supportClass, "link", "(Ljava/lang/Class;I)Ljava/lang/invoke/CallSite;");
        int getTarget = cpMethodref(callSiteClass, "getTarget", "()Ljava/lang/invoke/MethodHandle;");
        int invokeExact = cpMethodref(methodHandleClass, "invokeExact",
                "([Ljava/lang/Object;)Ljava/lang/Object;");
        int siteField = cpFieldref(thisClass, "site", "Ljava/lang/invoke/CallSite;");
        int callerClassConst = cpClass(toInternalName(callerName));
        int cpIndexConst = cpInt(cpIndex);
        int codeUtf8 = cpUtf8("Code");
        int trampolineNameUtf8 = cpUtf8("trampoline");
        int trampolineDesc = cpUtf8(descriptor);
        int initNameUtf8 = cpUtf8("<init>");
        int initDescUtf8 = cpUtf8("()V");
        int siteNameUtf8 = cpUtf8("site");
        int siteDescUtf8 = cpUtf8("Ljava/lang/invoke/CallSite;");
        int thisNameUtf8 = cpUtf8(className);

        Map<String, Integer> boxMethods = new HashMap<String, Integer>();
        for (String p : params) {
            if (isPrimitive(p)) {
                if (!boxMethods.containsKey(p)) {
                    boxMethods.put(p, cpMethodref(cpClass(boxClass(p)), "valueOf", boxDesc(p)));
                }
            }
        }
        Integer unboxMethod = null;
        if (isPrimitive(returnType)) {
            unboxMethod = cpMethodref(cpClass(boxClass(returnType)), unboxMethodName(returnType), unboxDesc(returnType));
        }
        Integer retClassConst = null;
        if (isReference(returnType) && !returnType.equals("Ljava/lang/Object;")) {
            retClassConst = cpClass(internalName(returnType));
        }

        // ---- trampoline body
        byte[] body = new byte[8192];
        int[] pc = {0};
        emitOp3(body, pc, 0xB2, siteField);            // getstatic site
        int branchPc = pc[0];
        body[pc[0]++] = (byte) 0xC7;                   // ifnonnull L_hasSite
        int patchAt = pc[0];
        emitU2(body, pc, 0);
        emitLdcw(body, pc, callerClassConst);          // ldc Class caller
        emitLdcw(body, pc, cpIndexConst);              // ldc cpIndex
        emitOp3(body, pc, 0xB8, linkMethod);           // invokestatic link
        emitOp3(body, pc, 0xB3, siteField);            // putstatic site
        int lHasSite = pc[0];
        // JVM branch offsets are relative to the start of the branch instruction
        int rel = lHasSite - branchPc;
        body[patchAt] = (byte) (rel >>> 8);
        body[patchAt + 1] = (byte) rel;
        emitOp3(body, pc, 0xB2, siteField);            // getstatic site
        emitOp3(body, pc, 0xB6, getTarget);            // invokevirtual getTarget
        emitPushInt(body, pc, params.size());
        emitOp3(body, pc, 0xBD, objectClass);          // anewarray java/lang/Object
        for (int p = 0; p < params.size(); p++) {
            String t = params.get(p);
            body[pc[0]++] = 0x59;                      // dup
            emitPushInt(body, pc, p);
            emitLoad(body, pc, t, slotStart[p]);
            if (isPrimitive(t)) {
                emitOp3(body, pc, 0xB8, boxMethods.get(t)); // invokestatic box
            }
            body[pc[0]++] = 0x53;                      // aastore
        }
        emitOp3(body, pc, 0xB6, invokeExact);          // invokevirtual invokeExact([Object;)Object

        switch (returnType.charAt(0)) {
            case 'V':
                body[pc[0]++] = 0x57; // pop
                body[pc[0]++] = (byte) 0xB1; // return
                break;
            case 'I': case 'J': case 'F': case 'D':
            case 'Z': case 'B': case 'S': case 'C':
                emitOp3(body, pc, 0xC0, cpClass(boxClass(returnType))); // checkcast
                emitOp3(body, pc, 0xB6, unboxMethod);                    // invokevirtual unbox
                switch (returnType.charAt(0)) {
                    case 'J': body[pc[0]++] = (byte) 0xAD; break; // lreturn
                    case 'F': body[pc[0]++] = (byte) 0xAE; break; // freturn
                    case 'D': body[pc[0]++] = (byte) 0xAF; break; // dreturn
                    default:  body[pc[0]++] = (byte) 0xAC; break; // ireturn
                }
                break;
            default:
                if (retClassConst != null) {
                    emitOp3(body, pc, 0xC0, retClassConst); // checkcast
                }
                body[pc[0]++] = (byte) 0xB0; // areturn
                break;
        }
        byte[] trampolineCode = new byte[pc[0]];
        System.arraycopy(body, 0, trampolineCode, 0, pc[0]);

        byte[] initCode = new byte[] {
            0x2A,
            (byte) 0xB7, (byte) (objectInit >>> 8), (byte) objectInit,
            (byte) 0xB1
        };

        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        writeU4(out, 0xCAFEBABEL);
        writeU2(out, 0);   // minor
        writeU2(out, 51);  // Java 7
        writeU2(out, cpIndexCounter);
        out.write(cpBytes.toByteArray(), 0, cpBytes.size());
        writeU2(out, 0x0031); // public | final | super
        writeU2(out, thisClass);
        writeU2(out, objectClass);
        writeU2(out, 0);   // interfaces
        // fields: private static CallSite site
        writeU2(out, 1);
        writeU2(out, 0x000A); // private static
        writeU2(out, siteNameUtf8);
        writeU2(out, siteDescUtf8);
        writeU2(out, 0);
        // methods
        writeU2(out, 2);
        writeMethod(out, initNameUtf8, initDescUtf8, 0x0001, 1, 1, initCode, codeUtf8);
        writeMethod(out, trampolineNameUtf8, trampolineDesc, 0x0009, maxStackFor(params.size()), maxLocals, trampolineCode, codeUtf8);
        writeU2(out, 0); // class attributes
        return out.toByteArray();
    }

    /**
     * Generate a stateless trampoline for a signature-polymorphic site.
     * Virtual sites take the receiver handle as first parameter; the body
     * boxes the remaining arguments, calls the erased entry point by name
     * and unboxes the result to the site descriptor's return type.
     */
    byte[] generatePoly(String name, String descriptor, boolean virtual, String className) {
        List<String> params = parseParams(descriptor);
        String returnType = returnDescriptor(descriptor);
        String trampDesc = virtual
            ? "(Ljava/lang/invoke/MethodHandle;" + descriptor.substring(1)
            : descriptor;

        int[] slotStart = new int[params.size()];
        int slot = virtual ? 1 : 0;
        for (int i = 0; i < params.size(); i++) {
            slotStart[i] = slot;
            String t = params.get(i);
            slot += (t.equals("J") || t.equals("D")) ? 2 : 1;
        }
        int maxLocals = Math.max(1, slot);
        int maxStack = Math.max(8, params.size() + 5);

        int thisClass = cpClass(className);
        int objectClass = cpClass("java/lang/Object");
        int objectInit = cpMethodref(objectClass, "<init>", "()V");
        int methodHandleClass = cpClass("java/lang/invoke/MethodHandle");
        int erasedMethod = cpMethodref(methodHandleClass, name,
                "([Ljava/lang/Object;)Ljava/lang/Object;");
        int codeUtf8 = cpUtf8("Code");
        int trampolineNameUtf8 = cpUtf8("trampoline");
        int trampolineDescUtf8 = cpUtf8(trampDesc);
        int initNameUtf8 = cpUtf8("<init>");
        int initDescUtf8 = cpUtf8("()V");

        Map<String, Integer> boxMethods = new HashMap<String, Integer>();
        for (String prm : params) {
            if (isPrimitive(prm) && !boxMethods.containsKey(prm)) {
                boxMethods.put(prm, cpMethodref(cpClass(boxClass(prm)), "valueOf", boxDesc(prm)));
            }
        }
        Integer unboxMethod = null;
        if (isPrimitive(returnType)) {
            unboxMethod = cpMethodref(cpClass(boxClass(returnType)), unboxMethodName(returnType), unboxDesc(returnType));
        }
        Integer retClassConst = null;
        if (isReference(returnType) && !returnType.equals("Ljava/lang/Object;")) {
            retClassConst = cpClass(internalName(returnType));
        }

        byte[] body = new byte[8192];
        int[] pc = {0};
        if (virtual) {
            emitLoad(body, pc, "Ljava/lang/invoke/MethodHandle;", 0);
        }
        emitPushInt(body, pc, params.size());
        emitOp3(body, pc, 0xBD, objectClass);
        for (int i = 0; i < params.size(); i++) {
            String t = params.get(i);
            body[pc[0]++] = 0x59;
            emitPushInt(body, pc, i);
            emitLoad(body, pc, t, slotStart[i]);
            if (isPrimitive(t)) {
                emitOp3(body, pc, 0xB8, boxMethods.get(t));
            }
            body[pc[0]++] = 0x53;
        }
        emitOp3(body, pc, virtual ? 0xB6 : 0xB8, erasedMethod);

        switch (returnType.charAt(0)) {
            case 'V':
                body[pc[0]++] = 0x57;
                body[pc[0]++] = (byte) 0xB1;
                break;
            case 'I': case 'J': case 'F': case 'D':
            case 'Z': case 'B': case 'S': case 'C':
                emitOp3(body, pc, 0xC0, cpClass(boxClass(returnType)));
                emitOp3(body, pc, 0xB6, unboxMethod);
                switch (returnType.charAt(0)) {
                    case 'J': body[pc[0]++] = (byte) 0xAD; break;
                    case 'F': body[pc[0]++] = (byte) 0xAE; break;
                    case 'D': body[pc[0]++] = (byte) 0xAF; break;
                    default:  body[pc[0]++] = (byte) 0xAC; break;
                }
                break;
            default:
                if (retClassConst != null) {
                    emitOp3(body, pc, 0xC0, retClassConst);
                }
                body[pc[0]++] = (byte) 0xB0;
                break;
        }
        byte[] trampolineCode = new byte[pc[0]];
        System.arraycopy(body, 0, trampolineCode, 0, pc[0]);

        byte[] initCode = new byte[] {
            0x2A,
            (byte) 0xB7, (byte) (objectInit >>> 8), (byte) objectInit,
            (byte) 0xB1
        };

        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        writeU4(out, 0xCAFEBABEL);
        writeU2(out, 0);
        writeU2(out, 51);
        writeU2(out, cpIndexCounter);
        out.write(cpBytes.toByteArray(), 0, cpBytes.size());
        writeU2(out, 0x0031);
        writeU2(out, thisClass);
        writeU2(out, objectClass);
        writeU2(out, 0);
        writeU2(out, 0); // no fields
        writeU2(out, 2);
        writeMethod(out, initNameUtf8, initDescUtf8, 0x0001, 1, 1, initCode, codeUtf8);
        writeMethod(out, trampolineNameUtf8, trampolineDescUtf8, 0x0009, maxStack, maxLocals, trampolineCode, codeUtf8);
        writeU2(out, 0);
        return out.toByteArray();
    }
}
}
