/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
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
 
package org.jnode.vm.classmgr;

/**
 * Entry of a constantpool describing a method reference.
 *
 * @author epr
 */
public class VmConstMethodRef extends VmConstMemberRef {

    /**
     * The resolved method
     */
    private VmMethod vmMethod;

    /**
     * Constructor for VmMethodRef.
     *
     * @param cp
     * @param classIndex
     * @param nameTypeIndex
     */
    VmConstMethodRef(VmConstClass constClass, String name, String descriptor) {
        super(constClass, name, descriptor);
    }

    /**
     * Create a synthetic method reference that is already resolved to the
     * given method. Used by the IR compiler to lower invokedynamic to a
     * static call to its generated trampoline method, which has no
     * constant-pool entry of its own.
     *
     * @param method the resolved target method
     * @return a resolved reference to {@code method}
     */
    public static VmConstMethodRef forResolvedMethod(VmMethod method) {
        final VmType decl = method.getDeclaringClass();
        final VmConstClass constClass = new VmConstClass(
            decl.getName().replace('.', '/'));
        constClass.setResolvedVmClass(decl);
        final VmConstMethodRef ref = new VmConstMethodRef(constClass,
            method.getName(), method.getSignature());
        ref.setResolvedVmMethod(method);
        return ref;
    }

    /**
     * Resolve the references of this constant to loaded VmXxx objects.
     *
     * @param clc
     */
    protected void doResolveMember(VmClassLoader clc) {
        final VmType vmClass = getConstClass().getResolvedVmClass();
        // Java 8 allows invokespecial/invokestatic to call interface
        // default/static methods through a CONSTANT_Methodref, so do not
        // reject interface targets here.
        final VmMethod vmMethod = vmClass.getMethod(getName(), getSignature());
        if (vmMethod == null) {
            throw new NoSuchMethodError(toString() + " in class " + getClassName());
        }
        if (vmMethod.isAbstract() && !vmClass.isAbstract()) {
            throw new AbstractMethodError("Abstract method " + toString() + " in class " + getClassName());
        }
        this.vmMethod = vmMethod;
    }

    /**
     * Returns the resolved method.
     *
     * @return VmMethod
     */
    public VmMethod getResolvedVmMethod() {
        if (vmMethod == null) {
            throw new NotResolvedYetException("vmMethod is not yet resolved");
        } else {
            return vmMethod;
        }
    }

    /**
     * Sets the resolved vmMethod. If the resolved vmMethod was already set,
     * any call to this method is silently ignored.
     *
     * @param vmMethod The vmMethod to set
     */
    public void setResolvedVmMethod(VmMethod vmMethod) {
        if (this.vmMethod == null) {
            this.vmMethod = vmMethod;
        }
    }

    /**
     * @see org.jnode.vm.classmgr.VmConstObject#getConstType()
     */
    public int getConstType() {
        return CONST_METHODREF;
    }
}
