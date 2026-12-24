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
 
package org.jnode.vm.compiler.ir;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.jnode.vm.objects.BootableArrayList;

/**
 * @author Madhu Siddalingaiah
 */
public class LinearScanAllocator<T> {
    private LiveRange<T>[] liveRanges;
    private List<LiveRange<T>> active;
    private RegisterPool<T> registerPool;
    private EndPointComparator<T> endPointComparator;
    private List<Variable<T>> spilledVariableList;
    private Variable<T>[] spilledVariables;
    /**
     * Ranges that must take stack homes even under zero pressure (107:
     * values in caller-saved regs do not survive calls; nothing is
     * preserved across the native unwinder). Identity-compared; the
     * instances must be the same ones passed in {@code liveRanges}.
     */
    private final Set<LiveRange<T>> forcedSpills;

    public LinearScanAllocator(LiveRange<T>[] liveRanges) {
        this(liveRanges, Collections.<LiveRange<T>>emptySet());
    }

    public LinearScanAllocator(LiveRange<T>[] liveRanges, Set<LiveRange<T>> forcedSpills) {
        this.liveRanges = liveRanges;
        this.forcedSpills = forcedSpills;
        final CodeGenerator<T> cg = CodeGenerator.getInstance();
        this.registerPool = cg.getRegisterPool();
        this.active = new BootableArrayList<LiveRange<T>>();
        this.endPointComparator = new EndPointComparator<T>();
        this.spilledVariableList = new BootableArrayList<Variable<T>>();
    }

    public void allocate() {
        // VM-internal sorts (see IRBasicBlockFinder.createBasicBlocks): the
        // classlib sort would run during L2 compilation itself and recurse
        // into a nested L2 compile.
        for (int i = 1; i < liveRanges.length; i++) {
            final LiveRange<T> lr = liveRanges[i];
            int j = i - 1;
            while (j >= 0 && liveRanges[j].compareTo(lr) > 0) {
                liveRanges[j + 1] = liveRanges[j];
                j--;
            }
            liveRanges[j + 1] = lr;
        }

        int n = liveRanges.length;
        for (int i = 0; i < n; i += 1) {
            LiveRange<T> lr = liveRanges[i];
            Variable<T> var = lr.getVariable();
            if (var instanceof MethodArgument) {
                // ANCHOR-L2-171 (NEW-1): an argument slot's versions must
                // NOT all share the caller's frame slot. Only the version
                // that was never defined -- `getAssignQuad() == null`, the
                // idiom IRControlFlowGraph uses for the incoming value --
                // keeps that slot: it IS the value the caller passed. A
                // DEFINED version (a clone that received a def, e.g. the
                // iinc of `a[i++]`) would otherwise be written straight
                // over an older version that is still live, so give it its
                // own spill home. setSpilledVariables de-aliases the spilled
                // list and endMethod reserves those slots, so the frame
                // still holds the incoming value where entry code reads it.
                // Registers stay off limits for arguments (see below), and
                // a stack home survives calls and handler entry by
                // construction -- which is also why forcedSpills may keep
                // skipping argument ranges.
                if (var.getAssignQuad() == null) {
                    continue;
                }
                lr.setLocation(new StackLocation<T>());
                this.spilledVariableList.add(var);
                continue;
            }
            if (!(var instanceof MethodArgument)) {
                // don't allocate method arguments to registers
                expireOldRange(lr);
                if (forcedSpills.contains(lr)) {
                    // 107: live across a call or into a handler: callers
                    // preserve nothing (saveRegisters is a no-op everywhere)
                    // and neither does the native unwinder. Bypass the swap
                    // below -- it could hand this range a register.
                    lr.setLocation(new StackLocation<T>());
                    this.spilledVariableList.add(var);
                    continue;
                }
                T reg = registerPool.request(var.getType());
                if (reg == null) {
                    spillRange(lr);
                } else {
                    lr.setLocation(new RegisterLocation<T>(reg));
                    active.add(lr);
                    sortRanges(active, endPointComparator);
                }
            }
        }
        // This sort is probably not necessary...
        sortVariables(spilledVariableList, new StorageSizeComparator<T>());
        n = spilledVariableList.size();
        spilledVariables = new Variable[n];
        for (int i = 0; i < n; i += 1) {
            spilledVariables[i] = spilledVariableList.get(i);
        }
    }

    private static <T> void sortRanges(java.util.List<LiveRange<T>> list,
                                        java.util.Comparator<LiveRange<T>> cmp) {
        for (int i = 1; i < list.size(); i++) {
            final LiveRange<T> lr = list.get(i);
            int j = i - 1;
            while (j >= 0 && cmp.compare(list.get(j), lr) > 0) {
                list.set(j + 1, list.get(j));
                j--;
            }
            list.set(j + 1, lr);
        }
    }

    private static <T> void sortVariables(java.util.List<Variable<T>> list,
                                           java.util.Comparator<Variable<T>> cmp) {
        for (int i = 1; i < list.size(); i++) {
            final Variable<T> var = list.get(i);
            int j = i - 1;
            while (j >= 0 && cmp.compare(list.get(j), var) > 0) {
                list.set(j + 1, list.get(j));
                j--;
            }
            list.set(j + 1, var);
        }
    }

    public Variable<T>[] getSpilledVariables() {
        return spilledVariables;
    }

    /**
     * ANCHOR-L2-235: the ranges this allocator placed. Read back by the
     * census REGSPANSCALL lint so the corpus-wide audit sees exactly the
     * locations production assigned, stack homes included.
     */
    public LiveRange<T>[] getLiveRanges() {
        return liveRanges;
    }

    /**
     * ANCHOR-L2-239 (bracket elision): true when some range homed in the
     * given register covers the quad address, i.e. the register may not be
     * clobbered while that quad is emitted. Coverage mirrors the
     * allocator's own overlap model (expireOldRange): a range occupies its
     * home through lastUseAddress + 1, because a quad reads its operands
     * and writes its result in one emission. Over-preserving is safe: the
     * array emitters only use this to decide whether the ECX save bracket
     * around sub-word access is needed; a false positive costs two
     * instructions, a false positive in the other direction would corrupt
     * a live variable.
     *
     * @param register the pooled register being probed
     * @param address the (dense, post-fixup) quad address being emitted
     * @return true if any live range in this register covers the address
     */
    public boolean isRegisterLiveAt(T register, int address) {
        for (int i = 0; i < liveRanges.length; i += 1) {
            final LiveRange<T> lr = liveRanges[i];
            final Location<T> loc = lr.getLocation();
            if (!(loc instanceof RegisterLocation)) {
                continue;
            }
            if (!register.equals(((RegisterLocation<T>) loc).getRegister())) {
                continue;
            }
            if (lr.getAssignAddress() <= address
                && address <= lr.getLastUseAddress() + 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param lr
     */
    private void expireOldRange(LiveRange<T> lr) {
        for (LiveRange<T> l : new ArrayList<LiveRange>(active)) {
            // 108: a quad reads its operands and writes its result in one
            // emission, so a ref used at N and a result assigned at N+1
            // (post-def convention) are simultaneously live: keep refs one
            // address longer, or the result reuses a home that is read
            // after it is destroyed (instanceof zeroed its own object).
            if (l.getLastUseAddress() + 1 >= lr.getAssignAddress()) {
                return;
            }
            active.remove(l);
            RegisterLocation<T> regLoc = (RegisterLocation<T>) l.getLocation();
            registerPool.release(regLoc.getRegister());
        }
    }

    /**
     * @param lr
     */
    private void spillRange(LiveRange<T> lr) {
        // ANCHOR-L2-089: LONG, DOUBLE and FLOAT spill directly (wide values
        // need spill homes; floats only implement stack shapes since the
        // x87 backend needs memory operands -- letting them steal a register
        // in the swap below reintroduces GPR floats the emitters reject).
        if (active.isEmpty() || lr.getVariable().getType() == Operand.LONG ||
            lr.getVariable().getType() == Operand.DOUBLE ||
            lr.getVariable().getType() == Operand.FLOAT) {
            lr.setLocation(new StackLocation<T>());
            this.spilledVariableList.add(lr.getVariable());
            return;
        }
        // OPT-14 (ANCHOR-L2-248): victim = the cheapest active range, not
        // simply the farthest end. Evicting an in-loop range for a once-used
        // straight-line one turns every iteration into a memory round-trip
        // (the MiniSieve probes: induction variables homed in [ebp-N] and
        // incrementing through memory). Costs are per-read loop-depth
        // weights set by IRControlFlowGraph.assignLoopSpillCosts; with all
        // costs equal (default 0, assignment never ran) this degenerates to
        // the legacy farthest-end rule (ANCHOR-L2-134), i.e. the legacy
        // victim = active's farthest end.
        LiveRange<T> spill = null;
        for (LiveRange<T> cand : active) {
            if (spill == null
                || cand.getSpillCost() < spill.getSpillCost()
                || (cand.getSpillCost() == spill.getSpillCost()
                    && cand.getLastUseAddress() > spill.getLastUseAddress())) {
                spill = cand;
            }
        }
        // Only hand the victim's register over when this range needs it at
        // least as much: a strictly cheaper victim is a strict win, and
        // equal costs keep the legacy farthest-end comparison.
        if (spill.getSpillCost() < lr.getSpillCost()
            || (spill.getSpillCost() == lr.getSpillCost()
                && spill.getLastUseAddress() > lr.getLastUseAddress())) {
            lr.setLocation(spill.getLocation());
            spill.setLocation(new StackLocation<T>());
            this.spilledVariableList.add(spill.getVariable());
            active.remove(spill);
            active.add(lr);
            // ANCHOR-L2-134: re-sort by END point. Natural ordering is by
            // START address, so after a spill decision expireOldRange's
            // early-exit needs the end order (the victim choice above
            // scans for min cost and does not rely on it).
            Collections.sort(active, endPointComparator);
        } else {
            lr.setLocation(new StackLocation<T>());
            this.spilledVariableList.add(lr.getVariable());
        }
    }
}

class EndPointComparator<T> implements Comparator<LiveRange<T>> {
    /**
     * @see java.util.Comparator#compare(java.lang.Object, java.lang.Object)
     */
    public int compare(LiveRange<T> lr1, LiveRange<T> lr2) {
        return lr1.getLastUseAddress() - lr2.getLastUseAddress();
    }
}

class StorageSizeComparator<T> implements Comparator<Variable<T>> {
    /**
     * @see java.util.Comparator#compare(java.lang.Object, java.lang.Object)
     */
    public int compare(Variable<T> lr1, Variable<T> lr2) {
        int size1 = 0;
        int size2 = 0;
        // These are defined in the order on the stack
        switch (lr1.getType()) {
            case Operand.BYTE:
                size1 = 1;
                break;
            case Operand.SHORT:
                size1 = 2;
                break;
            case Operand.CHAR:
                size1 = 3;
                break;
            case Operand.INT:
                size1 = 4;
                break;
            case Operand.FLOAT:
                size1 = 5;
                break;
                // this could be 32 or 64 bits, in between FLOAT and LONG is best
            case Operand.REFERENCE:
                size1 = 6;
                break;
            case Operand.LONG:
                size1 = 7;
                break;
            case Operand.DOUBLE:
                size1 = 8;
                break;
        }
        switch (lr2.getType()) {
            case Operand.BYTE:
                size2 = 1;
                break;
            case Operand.SHORT:
                size2 = 2;
                break;
            case Operand.CHAR:
                size2 = 3;
                break;
            case Operand.INT:
                size2 = 4;
                break;
            case Operand.FLOAT:
                size2 = 5;
                break;
            case Operand.REFERENCE:
                size2 = 6;
                break;
            case Operand.LONG:
                size2 = 7;
                break;
            case Operand.DOUBLE:
                size2 = 8;
                break;
        }
        return size1 - size2;
    }
}
