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
 
package org.jnode.vm;

import org.jnode.annotation.MagicPermission;
import org.jnode.vm.classmgr.VmCompiledCode;
import org.jnode.vm.classmgr.VmMethod;
import org.vmmagic.unboxed.Address;

@MagicPermission
final class VmStackFrameEnumerator {

    /**
     * Stack frame reader
     */
    private final VmStackReader reader;
    /**
     * Stack bounds (optional): frames outside [stackLo, stackHi) are treated as
     * unreadable instead of dereferenced. May be null (no bounds check).
     */
    private final Address stackLo;
    private final Address stackHi;
    /**
     * True when the walk had to stop because a frame pointer pointed outside
     * the plausible stack region.
     */
    private boolean unreadable;
    /**
     * Address of current stack frame
     */
    private Address framePtr;
    /**
     * Index in address map of current stack frame method (deals with inlined methods)
     */
    private int codeIndex;
    /**
     * Compiled code for the current frame
     */
    private VmCompiledCode cc;

    /**
     * Initialize this instance, with stack bounds for sanity checking.
     *
     * @param reader
     * @param framePtr
     * @param instrPtr
     * @param stackLo lower bound (inclusive) of plausible frame addresses, or null
     * @param stackHi upper bound (exclusive) of plausible frame addresses, or null
     */
    public VmStackFrameEnumerator(VmStackReader reader, Address framePtr, Address instrPtr,
                                  Address stackLo, Address stackHi) {
        this.reader = reader;
        this.stackLo = stackLo;
        this.stackHi = stackHi;
        reset(framePtr, instrPtr);
    }

    /**
     * Initialize this instance.
     * Set the enumerator to enumerate the stack of the current thread.
     *
     * @param reader
     */
    public VmStackFrameEnumerator(VmStackReader reader) {
        this(reader, null, null);
    }

    /**
     * Initialize this instance, with stack bounds.
     * Set the enumerator to enumerate the stack of the current thread.
     *
     * @param reader
     * @param stackLo lower bound (inclusive) of plausible frame addresses, or null
     * @param stackHi upper bound (exclusive) of plausible frame addresses, or null
     */
    public VmStackFrameEnumerator(VmStackReader reader, Address stackLo, Address stackHi) {
        this.reader = reader;
        this.stackLo = stackLo;
        this.stackHi = stackHi;
        final Address curFrame = VmMagic.getCurrentFrame();
        reset(reader.getPrevious(curFrame), reader.getReturnAddress(curFrame));
    }

    /**
     * Whether the walk stopped early because of an unreadable frame pointer.
     * Distinguishes "ran out of stack" (clean) from "frame pointer garbage".
     */
    public final boolean hitUnreadable() {
        return unreadable;
    }

    /**
     * Whether the given frame pointer lies inside the plausible stack
     * region. With no bounds configured, any non-null, non-zero pointer is
     * accepted (historical behaviour).
     */
    private boolean withinBounds(Address f) {
        if (stackLo == null || stackHi == null) {
            return true;
        }
        return !f.LT(stackLo) && f.LT(stackHi);
    }

    /**
     * Whether the given frame pointer may safely be dereferenced.
     */
    private boolean canDeref(Address f) {
        return (f != null) && !f.isZero() && withinBounds(f);
    }

    /**
     * Reset the enumerator to the given pointers.
     *
     * @param framePtr
     * @param instrPtr
     */
    public final void reset(Address framePtr, Address instrPtr) {
        this.framePtr = framePtr;
        this.unreadable = false;
        initializeCodeIndex(instrPtr);
    }

    /**
     * Is the current frameptr valid.
     *
     * @return
     */
    public final boolean isValid() {
        final Address f = framePtr;
        if (f == null || f.isZero()) {
            // End of the stack (or never set)
            return false;
        }
        if (!withinBounds(f)) {
            // Non-zero pointer outside the stack: treat as unreadable
            unreadable = true;
            return false;
        }
        return reader.isValid(f);
    }

    /**
     * Gets the current frame pointer (EBP/RBP).
     *
     * @return the native frame pointer
     */
    public final Address getFramePtr() {
        return framePtr;
    }

    /**
     * Move to the next stack position.
     */
    public final void next() {
        if (isValid()) {
            if (cc != null) {
                try {
                    final int newIndex = cc.getAddressMap().getCallSiteIndex(codeIndex);
                    if (newIndex >= 0) {
                        codeIndex = newIndex;
                        return;
                    }
                } catch (Throwable t) {
                    cc = null;
                    codeIndex = -1;
                }
            }
            final Address retAddr = reader.getReturnAddress(framePtr);
            if (retAddr == null) {
                this.framePtr = null;
                this.cc = null;
                this.codeIndex = -1;
                return;
            }
            final Address nextIP = retAddr.add(-1);
            this.framePtr = reader.getPrevious(framePtr);
            initializeCodeIndex(nextIP);
        }
    }

    /**
     * Gets the method at the current stack position.
     *
     * @return
     */
    public final VmMethod getMethod() {
        VmMethod m = null;
        if (cc != null) {
            try {
                m = cc.getAddressMap().getMethodAtIndex(codeIndex);
                if (m == null) {
                    m = cc.getMethod();
                }
            } catch (Throwable t) {
                m = null;
            }
        }
        if (m == null && canDeref(framePtr)) {
            m = reader.getMethod(framePtr);
        }
        return m;
    }

    /**
     * Gets the method at the current stack position.
     *
     * @return
     */
    public final int getProgramCounter() {
        if (cc != null && codeIndex >= 0) {
            try {
                return cc.getAddressMap().getProgramCounterAtIndex(codeIndex);
            } catch (Throwable t) {
                return -1;
            }
        } else {
            return -1;
        }
    }

    /**
     * Gets the line number at the current stack position.
     *
     * @return
     */
    public final int getLineNumber() {
        final VmMethod m = getMethod();
        if (m == null) {
            return -1;
        }
        return m.getBytecode().getLineNr(getProgramCounter());
    }

    private void initializeCodeIndex(Address instrPtr) {
        if (framePtr == null || framePtr.isZero()) {
            cc = null;
            codeIndex = -1;
            return;
        }
        if (!withinBounds(framePtr)) {
            // Never dereference a frame pointer outside the stack region:
            // reading the code id there could trap in the kernel.
            unreadable = true;
            cc = null;
            codeIndex = -1;
            return;
        }
        try {
            cc = reader.getCompiledCode(framePtr);
        } catch (Throwable t) {
            cc = null;
            codeIndex = -1;
            return;
        }
        if (cc != null) {
            try {
                codeIndex = cc.getAddressMapIndex(instrPtr);
            } catch (Throwable t) {
                cc = null;
                codeIndex = -1;
            }
        } else {
            codeIndex = -1;
        }
    }
}
