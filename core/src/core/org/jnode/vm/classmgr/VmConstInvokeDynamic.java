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
 * Entry of a constantpool describing an invokedynamic call site.
 */
public final class VmConstInvokeDynamic extends VmConstObject {

    private final int bootstrapMethodAttrIndex;

    private final int nameAndTypeIndex;

    private final String name;

    private final String descriptor;

    /**
     * Constant pool index of this entry. Used as the site's stable identity
     * when linking the call site.
     */
    private final int cpIndex;

    VmConstInvokeDynamic(int cpIndex, int bootstrapMethodAttrIndex, int nameAndTypeIndex,
                         String name, String descriptor) {
        this.bootstrapMethodAttrIndex = bootstrapMethodAttrIndex;
        this.nameAndTypeIndex = nameAndTypeIndex;
        this.name = name;
        this.descriptor = descriptor;
        this.cpIndex = cpIndex;
    }

    public int getBootstrapMethodAttrIndex() {
        return bootstrapMethodAttrIndex;
    }

    public int getNameAndTypeIndex() {
        return nameAndTypeIndex;
    }

    public String getName() {
        return name;
    }

    public String getDescriptor() {
        return descriptor;
    }

    public int getCpIndex() {
        return cpIndex;
    }

    public int getConstType() {
        return CONST_INVOKEDYNAMIC;
    }
}
