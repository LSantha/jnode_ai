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

package org.jnode.vm.classmgr;

/**
 * One entry of the BootstrapMethods attribute of a class, as parsed from the
 * class file. Used for invokedynamic bootstrap resolution. Kept separate from
 * the constant pool proper because it is method-level call site data.
 */
public final class VmBootstrapMethod {

    /**
     * Constant pool index of the CONSTANT_MethodHandle entry denoting the
     * bootstrap method.
     */
    private final int methodRef;

    /**
     * Constant pool indices of the static arguments passed to the bootstrap
     * method, in order.
     */
    private final int[] arguments;

    public VmBootstrapMethod(int methodRef, int[] arguments) {
        this.methodRef = methodRef;
        this.arguments = arguments;
    }

    public int getMethodRef() {
        return methodRef;
    }

    public int[] getArguments() {
        return arguments;
    }
}
