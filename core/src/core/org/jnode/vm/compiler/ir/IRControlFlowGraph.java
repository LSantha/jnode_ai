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

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jnode.util.ObjectArrayIterator;
import org.jnode.vm.bytecode.BytecodeParser;
import org.jnode.vm.classmgr.VmByteCode;
import org.jnode.vm.classmgr.VmInterpretedExceptionHandler;
import org.jnode.vm.compiler.CompilerFlags;
import org.jnode.vm.compiler.ir.quad.ArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.ArrayLengthAssignQuad;
import org.jnode.vm.compiler.ir.quad.ArrayStoreQuad;
import org.jnode.vm.compiler.ir.quad.AssignQuad;
import org.jnode.vm.compiler.ir.quad.ConstantRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.BinaryOperation;
import org.jnode.vm.compiler.ir.quad.BinaryQuad;
import org.jnode.vm.compiler.ir.quad.BranchQuad;
import org.jnode.vm.compiler.ir.quad.CallAssignQuad;
import org.jnode.vm.compiler.ir.quad.CallQuad;
import org.jnode.vm.compiler.ir.quad.ConditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.BranchCondition;
import org.jnode.vm.compiler.ir.quad.InstanceofAssignQuad;
import org.jnode.vm.compiler.ir.quad.InterfaceCallQuad;
import org.jnode.vm.compiler.ir.quad.CheckcastQuad;
import org.jnode.vm.compiler.ir.quad.ConstantClassAssignQuad;
import org.jnode.vm.compiler.ir.quad.JsrQuad;
import org.jnode.vm.compiler.ir.quad.LookupswitchQuad;
import org.jnode.vm.compiler.ir.quad.MonitorenterQuad;
import org.jnode.vm.compiler.ir.quad.MonitorexitQuad;
import org.jnode.vm.compiler.ir.quad.NewAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewMultiArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewObjectArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewPrimitiveArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.PhiAssignQuad;
import org.jnode.vm.compiler.ir.quad.Quad;
import org.jnode.vm.compiler.ir.quad.RefAssignQuad;
import org.jnode.vm.compiler.ir.quad.RefStoreQuad;
import org.jnode.vm.compiler.ir.quad.RetQuad;
import org.jnode.vm.compiler.ir.quad.SpecialCallQuad;
import org.jnode.vm.compiler.ir.quad.StaticCallQuad;
import org.jnode.vm.compiler.ir.quad.StaticRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.StaticRefStoreQuad;
import org.jnode.vm.compiler.ir.quad.TableswitchQuad;
import org.jnode.vm.compiler.ir.quad.ThrowQuad;
import org.jnode.vm.compiler.ir.quad.UnconditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.VariableRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.VirtualCallQuad;
import org.jnode.vm.objects.BootableArrayList;

/**
 * @author Madhu Siddalingaiah
 */
//TODO simpify to use existing CFG from l1

public class IRControlFlowGraph<T> implements Iterable<IRBasicBlock<T>> {
    // ANCHOR-L2-131 (C2 assertion layer): tag-vs-placement disagreement
    // counts over all compiles in this JVM. Log-only: the first 20
    // disagreements print to stderr, all of them are counted. Read from
    // tests/census to decide whether the L2-124/127 routing heuristic can
    // be replaced by the tags (C3).
    public static int tagDisagreements = 0;
    public static int tagHandlerEntryPhis = 0;
    // ANCHOR-L2-213 (G5/P15 guard): phi copies accepted onto a predecessor that
    // ONLY the full-edge over-approximation supports -- reachable from the join
    // solely through exceptional dispatch. Structurally zero once the
    // classification uses blockReachesNormal; non-zero if it is reverted.
    public static int p15RouteBad = 0;
    public static int p15TagBad = 0;
    // ANCHOR-L2-216 (G8/P18 guard): a local popped at handler entry whose def
    // block dominates some OTHER exceptional predecessor of that handler AND
    // that has no merge phi. popHandlerVersions decides from the def block
    // alone (ANCHOR-L2-139 scans defBlock for a call-like quad at an address
    // <= the def), so it cannot see that the exception may have been thrown
    // from a LATER block that the def block dominates -- in which case the
    // def executed and the handler must not be given the pre-try value.
    // placeInterBlockHandlerPhis places the phi that closes the gap, so this
    // must be 0; 170 on the pre-fix core corpus (the 80 sites the standard
    // dominance frontier had already phi-covered are excluded by the check).
    public static int p18InterBlock = 0;
    public static String p18First = "";
    // Generated CompilerFlags constant, not Boolean.getBoolean and not an
    // EarlyFlags read: this clinit is the one that can run FIRST at boot
    // (the l237c chain, ANCHOR-L2-237) and also the one a nested preInit
    // compile can reach second -- a build-substituted literal needs no
    // properties table at all, in either the bake or the guest.
    static final boolean SSATAG_LOG =
        "true".equalsIgnoreCase(CompilerFlags.L2_SSATAG);

    private SSAStack<T>[] renumberArray;
    private IRBasicBlock<T>[] bblocks;
    private List<IRBasicBlock<T>> postOrderList;
    private IRBasicBlock<T> startBlock;
    /**
     * ANCHOR-L2-159 (Wave C): per handler-entry block, the pre-try top
     * version of every slot, snapshotted at handler entry (after
     * popHandlerVersions). The exceptional edge's phi source.
     */
    private java.util.HashMap<IRBasicBlock<T>, Variable<T>[]> handlerEntryTops;
    /**
     * ANCHOR-L2-188 (B1): per (predecessor, handler) edge, the slot tops
     * live at the FIRST throwing quad of that predecessor. This, not the
     * pre-try top and not the end-of-block top, is the value the handler
     * must observe: JVM locals are read as of the throw, so an in-try store
     * that already executed is visible to the handler while one that has
     * not executed is not. Either extreme is wrong somewhere -- pre-try
     * loses every in-try store (guest oracle: b1HandlerPhi returns the
     * pre-try 1 where 7 is required), end-of-block invents values the
     * throw never reached. Any throw-point top is at least always WRITTEN
     * on the path that reaches the throw, so it can never read a
     * prolog-zeroed home (the ANCHOR-L2-125 failure this must not
     * regress).
     */
    private java.util.IdentityHashMap<IRBasicBlock<T>,
        java.util.HashMap<IRBasicBlock<T>, Variable<T>[]>> throwTops;
    private final IRBasicBlockFinder<T> finder;
    /**
     * Pre-fixup bytecode address per quad (104: exception tables). The
     * backend's table boundaries are bytecode PCs but emission runs on
     * dense post-fixup addresses; this snapshot maps each quad back to
     * the bytecode address it was created for. Identity-keyed: quads are
     * never cloned between fixup and emission. Null until
     * {@code fixupAddresses} runs.
     */
    private Map<Quad<T>, Integer> bcQuadAddresses;
    private int nextSyntheticBlockPC = Integer.MIN_VALUE;
    /**
     * ANCHOR-L2-237: the first slot index owned by inlined-callee
     * variables (MethodInliner shifts them past the caller's space).
     * Integer.MAX_VALUE when nothing has been inlined, which makes the
     * placePhiFunctions domain guard inert.
     */
    private int inlinedVarBase = Integer.MAX_VALUE;

    /**
     * ANCHOR-L2-237: a fresh synthetic pre-fixup address, unique among
     * blocks and quads because the inliner, the entry preheader and the
     * critical-edge split all draw from this one counter. Pre-fixup only:
     * {@link #fixupAddresses()} renumbers everything densely afterwards.
     *
     * @return the next synthetic address
     */
    public int newSyntheticPC() {
        return nextSyntheticBlockPC++;
    }

    /**
     * ANCHOR-L2-237: tell the phi placer where the callee slot domain
     * starts, so a shifted definition cannot merge outside the grafted
     * run. Call after splicing, before constructSSA.
     *
     * @param base the first callee-domain slot index
     */
    public void setInlinedVarBase(int base) {
        this.inlinedVarBase = base;
    }

    /**
     * Create a new instance
     *
     * @param bytecode
     */
    public IRControlFlowGraph(VmByteCode bytecode) {
        // First determine the basic blocks
        final IRBasicBlockFinder<T> bbf = new IRBasicBlockFinder<T>();
        BytecodeParser.parse(bytecode, bbf);
        this.bblocks = bbf.createBasicBlocks();
        this.finder = bbf;
        startBlock = bblocks[0];
        insertEntryPreheader();
        computeDominance(bytecode);
    }

    /**
     * ANCHOR-L2-193: give a first block that is also a loop header a real
     * entry predecessor.
     * <p/>
     * {@code while (C != null) { ... C = ...; }} whose condition sits in the
     * method's FIRST block has exactly one CFG predecessor -- the back edge --
     * because the implicit method-entry edge is not a block. Two consequences:
     * {@link #computeDominanceFrontier()} skipped it (its {@code size >= 2}
     * test), so no phi was placed and the header kept reading the incoming
     * version forever. That is still valid SSA -- the incoming version
     * dominates the header -- which is why no verifier catches it; it only
     * shows up as a non-terminating loop. And even with a phi there would be
     * no predecessor to carry its entry copy, so the copy could only live in
     * the header itself -- where the back edge re-enters, clobbering the
     * latch's store on every iteration (ANCHOR-L2-124's clobber, in its other
     * guise). {@code for} loops are spared: their back edge aims at the
     * condition, which the finder starts a new block for, so the loop header
     * already has two predecessors.
     * <p/>
     * The synthetic block is the method's real entry: it carries the phis'
     * entry-edge copies and falls through into the original first block.
     * Layout follows {@code bblocks} order -- {@code fixupAddresses} numbers
     * it that way and codegen walks it that way -- so it goes in at index 0.
     * The back edge keeps targeting the ORIGINAL first block's first quad, so
     * the entry copies run exactly once. {@code IRGenerator.startMethod}
     * writes the method's variable array onto {@code bblocks[0]}, which is how
     * the preheader picks it up.
     * <p/>
     * Only needed when the first block really is a join, which is why this is
     * driven by the predecessor list rather than applied unconditionally: a
     * method whose first block has no back edge is entered only by the
     * implicit method-entry edge, and the existing dominance rules already do
     * the right thing for it.
     */
    private void insertEntryPreheader() {
        final List<IRBasicBlock<T>> preds = startBlock.getPredecessors();
        if (preds.isEmpty()) {
            return;
        }
        final int pc = nextSyntheticBlockPC++;
        final IRBasicBlock<T> body = startBlock;
        final IRBasicBlock<T> pre = new IRBasicBlock<T>(pc, pc, false);
        pre.setStackOffset(body.getStackOffset());
        // Stale-but-non-null until computeDominance rewrites it; the body's
        // getVariables/getStackOffset fallbacks may consult it in the interim.
        pre.setIDominator(body);
        pre.getSuccessors().add(body);
        preds.add(pre);
        final IRBasicBlock<T>[] expanded =
            (IRBasicBlock<T>[]) new IRBasicBlock[bblocks.length + 1];
        expanded[0] = pre;
        System.arraycopy(bblocks, 0, expanded, 1, bblocks.length);
        bblocks = expanded;
        startBlock = pre;
    }

    /**
     * @return the jsr sites recorded by the finder as {jsrAddr, subTarget,
     * resumeAddr}, for subroutine dataflow (ANCHOR-L2-079).
     */
    public List<int[]> getJsrSites() {
        return finder.getJsrSites();
    }

    //todo use set
    public List<Variable<?>> computeLiveVariables() {
        List<Variable<?>> liveVariables = new BootableArrayList<Variable<?>>();
        for (IRBasicBlock<T> b : this) {
//            System.out.println();
//            System.out.println(b + ", stackOffset = " + b.getStackOffset());
            for (Quad<T> q : b.getQuads()) {
                if (!q.isDeadCode()) {
                    q.computeLiveness(liveVariables);
//                    System.out.println(q);
                }
            }
        }
        extendRangesAcrossBackEdges(liveVariables);
        return liveVariables;
    }

    /**
     * ANCHOR-L2-177 (NEW-1b): a linear "highest address that references this
     * variable" is not a live range.
     *
     * <p>{@link Quad#computeLiveness} records the last address at which a
     * variable is <em>referenced</em>, which is enough for straight-line
     * code, but a value read in a loop header is read again after the back
     * edge: the loop <em>body</em> sits at higher addresses than the header's
     * references, is on a def-to-use path, and must therefore stay inside the
     * range. Otherwise the allocator hands the same register to a body
     * temporary and destroys the value before the next test.
     *
     * <p>Witness ({@code java.util.Properties.loadConvert}): {@code srcEnd =
     * startOff + len} was computed once before the loop and tested every
     * iteration, yet its range stopped at the header -- {@code 8-11 (esi)}
     * while the body spanned 13..54. The hex-digit path then used ESI
     * as scratch ({@code sal esi,4}), so after the last digit the bound read
     * {@code (0x00e << 4) + '9'} = 281. Guest: a 10-character input threw
     * {@code ArrayIndexOutOfBoundsException: 10}, and under
     * {@code Properties.load} the loop ran to index 280 and returned a
     * 272-character value (5 converted chars + 267 overrun).
     *
     * <p>Fix: backward liveness over the CFG gives exactly the def-to-use
     * path -- every block from which a use is reachable without re-defining
     * the variable -- and lastUseAddress is raised (never lowered) to the
     * highest address of any such block. The other end needs the same
     * treatment: a loop-carried phi is de-SSA'd into copies in the latch
     * blocks, which lay out after the blocks that read it, so the linear
     * "first def" can start the range past its own uses; every block the
     * variable is live into pulls the start back to its top
     * ({@link Variable#noteLiveFrom}). Straight-line methods are
     * unaffected: a value defined before it is read is never live-IN to the
     * block that defines it, so their start never moves. Values that now
     * span a call also become visible to the ANCHOR-L2-107 forced spill,
     * which is the point.
     */
    private void extendRangesAcrossBackEdges(List<Variable<?>> liveVariables) {
        final int nVars = liveVariables.size();
        if (nVars == 0) {
            return;
        }
        final Map<Variable<?>, Integer> indexOf = new IdentityHashMap<Variable<?>, Integer>();
        for (int i = 0; i < nVars; i++) {
            indexOf.put(liveVariables.get(i), Integer.valueOf(i));
        }
        final ArrayList<IRBasicBlock<T>> blocks = new ArrayList<IRBasicBlock<T>>();
        final Map<IRBasicBlock<T>, Integer> blockIndex =
            new IdentityHashMap<IRBasicBlock<T>, Integer>();
        for (IRBasicBlock<T> b : this) {
            blockIndex.put(b, Integer.valueOf(blocks.size()));
            blocks.add(b);
        }
        final int nB = blocks.size();
        if (nB == 0) {
            return;
        }
        // Per block: read-before-written variables, defined variables, and
        // the highest live quad address (addresses are dense and assigned in
        // layout order, so this is the block's extent).
        final boolean[][] use = new boolean[nB][nVars];
        final boolean[][] def = new boolean[nB][nVars];
        final int[] blockEnd = new int[nB];
        final int[] blockStart = new int[nB];
        for (int i = 0; i < nB; i++) {
            final boolean[] definedHere = new boolean[nVars];
            int end = -1;
            int start = Integer.MAX_VALUE;
            for (Quad<T> q : blocks.get(i).getQuads()) {
                if (q.isDeadCode()) {
                    continue;
                }
                if (q.getAddress() > end) {
                    end = q.getAddress();
                }
                if (q.getAddress() < start) {
                    start = q.getAddress();
                }
                final Operand<T>[] refs = q.getReferencedOps();
                if (refs != null) {
                    for (int r = 0; r < refs.length; r++) {
                        if (!(refs[r] instanceof Variable)) {
                            continue;
                        }
                        final Integer idx = indexOf.get(refs[r]);
                        if (idx != null && !definedHere[idx.intValue()]) {
                            use[i][idx.intValue()] = true;
                        }
                    }
                }
                if (q instanceof AssignQuad) {
                    final Integer idx = indexOf.get(((AssignQuad<T>) q).getLHS());
                    if (idx != null) {
                        def[i][idx.intValue()] = true;
                        definedHere[idx.intValue()] = true;
                    }
                }
            }
            blockEnd[i] = end;
            blockStart[i] = (end < 0) ? Integer.MAX_VALUE : start;
        }
        final boolean[][] liveIn = new boolean[nB][nVars];
        final boolean[][] liveOut = new boolean[nB][nVars];
        boolean changed = true;
        while (changed) {
            changed = false;
            // Reverse layout order so straight-line successors are already
            // final; the loop re-runs until back edges settle.
            for (int i = nB - 1; i >= 0; i--) {
                final List<IRBasicBlock<T>> succ = blocks.get(i).getSuccessors();
                for (int s = 0; s < succ.size(); s++) {
                    final Integer si = blockIndex.get(succ.get(s));
                    if (si == null) {
                        continue;
                    }
                    final boolean[] in = liveIn[si.intValue()];
                    final boolean[] out = liveOut[i];
                    for (int v = 0; v < nVars; v++) {
                        if (in[v] && !out[v]) {
                            out[v] = true;
                            changed = true;
                        }
                    }
                }
                final boolean[] out = liveOut[i];
                final boolean[] in = liveIn[i];
                for (int v = 0; v < nVars; v++) {
                    final boolean li = use[i][v] || (out[v] && !def[i][v]);
                    if (li && !in[v]) {
                        in[v] = true;
                        changed = true;
                    }
                }
            }
        }
        for (int i = 0; i < nB; i++) {
            if (blockEnd[i] < 0) {
                continue;
            }
            final boolean[] in = liveIn[i];
            final boolean[] out = liveOut[i];
            for (int v = 0; v < nVars; v++) {
                final Variable<?> var = liveVariables.get(v);
                if (in[v]) {
                    // ANCHOR-L2-177: the value has to exist from the top of
                    // this block on. A loop-carried phi is de-SSA'd into
                    // copies in the latch blocks, which lay out AFTER the
                    // readers, so a purely linear firstDef can start the
                    // range past its own uses (test_store: start defined at
                    // 163/168, read at 141/151 -> range 164-169 and its
                    // register went to the inner-loop temporaries too).
                    // LiveRange starts at firstDef + 1, hence the -1.
                    var.noteLiveFrom(blockStart[i] - 1);
                }
                if (out[v] && blockEnd[i] > var.getLastUseAddress()) {
                    var.setLastUseAddress(blockEnd[i]);
                }
            }
        }
    }

    public void removeUnusedVars() {
        // ANCHOR-L2-220 (G3/P13): liveness as reachability from the quads
        // that are live for their own effects, instead of the pure
        // use-count fixpoint this used to be. The count fixpoint cannot
        // start inside a phi cycle: A's only reader is phi B and B's only
        // reader is phi A, so both counts stay above zero forever and both
        // keep a home. Measured 40 live wide phi homes whose sources
        // include a one-word value (STALEWIDEMIX), every one of them read
        // by nothing but other phis -- two frame words for a value nobody
        // reads, and on a REFERENCE-typed home the half no edge writes is
        // the one the GC would follow if anything ever did read it. A def
        // is live here only when a LIVE quad reads it, seeded from the
        // quads that cannot be dropped, so a cycle with no reader outside
        // itself is dead and what it defined follows it down.
        final List<Quad<T>> quads = new ArrayList<Quad<T>>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (!q.isDeadCode()) {
                    quads.add(q);
                }
            }
        }
        // IdentityHashMap: PhiAssignQuad.equals is on getLHS(), so a plain
        // HashMap would merge two distinct quads that define equal lhs.
        final Map<Quad<T>, Boolean> live =
            new IdentityHashMap<Quad<T>, Boolean>();
        final List<Quad<T>> work = new ArrayList<Quad<T>>();
        for (Quad<T> q : quads) {
            if (keepForEffects(q)) {
                live.put(q, Boolean.TRUE);
                work.add(q);
            }
        }
        for (int i = 0; i < work.size(); i++) {
            final Operand<T>[] refs = work.get(i).getReferencedOps();
            if (refs == null) {
                continue;
            }
            for (Operand<T> ref : refs) {
                if (!(ref instanceof Variable) ||
                    ref instanceof UndefinedVariable) {
                    continue;
                }
                final Quad<T> dq = ((Variable<T>) ref).getAssignQuad();
                if (dq != null && !dq.isDeadCode() &&
                    live.put(dq, Boolean.TRUE) == null) {
                    work.add(dq);
                }
            }
        }
        for (Quad<T> q : quads) {
            if (!live.containsKey(q)) {
                q.setDeadCode(true);
            }
        }
    }

    /**
     * ANCHOR-L2-220 (G3/P13): the seeds of the reachability in
     * {@link #removeUnusedVars()} -- quads that stay live whatever the use
     * counts say.
     *
     * @param q a not-yet-dead quad
     * @return true when the quad must be kept
     */
    private boolean keepForEffects(Quad<T> q) {
        final Operand<T> def = q.getDefinedOp();
        if (!(def instanceof Variable)) {
            // Branches and the other side-effecting quads define no
            // variable, so the use-count loop never even considered them.
            return true;
        }
        final Variable<T> v = (Variable<T>) def;
        if (v instanceof MethodArgument || v instanceof UndefinedVariable) {
            // Same two exemptions the use-count loop had.
            return true;
        }
        if (v.getAssignQuad() != q) {
            // Not the armed def of its own lhs: the use-count loop could
            // only ever delete v.getAssignQuad(), so this one stays too.
            return true;
        }
        // ANCHOR-L2-146: throwing defs are live for their effects.
        // An apparently-unused arr[i] (bounds/NPE), arr.length (NPE)
        // or idiv/irem/ldiv/lrem (ArithmeticException) inside a try
        // must still trap; deleting it silently drops the precise
        // exception (witness: deadThrowObserved compiled to bare
        // `return 1`). MemLoad/MagicOp deliberately NOT kept: no
        // trap-capable instance identified (revisit with evidence).
        // ANCHOR-L2-217 (G9/P19): this was a second hand-kept list
        // of that same question; P5 asked for one shared predicate
        // and P19 delivers it -- isCallLike now answers for DCE, the
        // always-executed reasoning, the allocator and the mirrors.
        if (q instanceof VariableRefAssignQuad
            && ((VariableRefAssignQuad<?>) q).getRHS() instanceof
                ExceptionArgument) {
            // ANCHOR-L2-224: the handler prologue pushed the exception on
            // the real machine stack; this store IS the pop. Deleting it
            // because the catch local is never read leaves the exceptional
            // path one stack slot deep at every join downstream (census
            // witness: VMProcess$ProcessThread#run InterruptedException
            // handler at bci 204, join __qb_65 0 vs 1).
            return true;
        }
        return isCallLike(q);
    }

    /**
     * ANCHOR-L2-146 (shared with P6): divide/remainder throws
     * {@code ArithmeticException} on a zero divisor (IDIV/IREM as a
     * hardware trap, LDIV/LREM inside the MathSupport helpers). Used by
     * the DCE keep-list above; P6 reuses it for {@code isCallLike}.
     */
    static boolean isThrowingBinary(Quad<?> q) {
        if (q instanceof BinaryQuad) {
            final BinaryOperation op = ((BinaryQuad<?>) q).getOperation();
            return op == BinaryOperation.IDIV || op == BinaryOperation.IREM
                || op == BinaryOperation.LDIV || op == BinaryOperation.LREM;
        }
        return false;
    }

    public void removeDefUseChains() {
        Map<Variable, Integer> varUses = getVariableUsage();

        for (Map.Entry<Variable, Integer> u : varUses.entrySet()) {
            Variable var = u.getKey();
            if (u.getValue() == 1 && !(var instanceof MethodArgument) && var.getAssignQuad() != null && !var.getAssignQuad().isDeadCode()) {
                for (IRBasicBlock<T> b : this) {
                    for (Quad<T> q : b.getQuads()) {
                        if (!q.isDeadCode()) {
                            if (q instanceof VariableRefAssignQuad) {
                                VariableRefAssignQuad vq = (VariableRefAssignQuad) q;
                                if (vq.getRHS().equals(var) &&
                                    vq.getBasicBlock().equals(var.getAssignQuad().getBasicBlock()) &&
                                    // ANCHOR-L2-171 (NEW-1): this is copy
                                    // coalescing -- it renames the def's
                                    // target to the copy's LHS and deletes
                                    // the copy. That is only sound if nothing
                                    // between the def and the copy still
                                    // wants the OLD value of that LHS.
                                    // postIncrLoop_aii: `l2_3 = l2_2 + 1`,
                                    // then `a[l2_2]`, then the back-edge copy
                                    // `l2_2 = l2_3`. Collapsing them gave
                                    // `l2_2 = l2_2 + 1` and the load read the
                                    // increment (guest: host 0x3c vs 0x5a,
                                    // and AIOOBE "index 5" on a length-5
                                    // array), i.e. `a[i++]` observed i+1.
                                    !referencedBetween(var.getAssignQuad(), vq,
                                        (Variable<T>) vq.getLHS())) {
                                    vq.setDeadCode(true);
                                    var.getAssignQuad().setLHS(vq.getLHS());

                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * ANCHOR-L2-171 (NEW-1): does any live quad strictly between {@code def}
     * and {@code copy} in their shared block read or write {@code lhs}?
     * <p/>
     * Used to gate the copy coalescing in {@link #removeDefUseChains()}:
     * that pass rewrites {@code lhs = copyRHS}'s def to target {@code lhs}
     * directly and kills the copy, which is valid only when the value the
     * copy was about to overwrite is not read in between. The def quad
     * itself is skipped on purpose -- its own read of {@code lhs} (as an
     * operand) is evaluated before its write, so {@code x = x + 1} still
     * observes the old value. A missing copy, or a copy that sits BEFORE
     * the def, returns true (refuse): that shape is not the one this pass
     * was written for, and refusing costs one move, never correctness.
     *
     * @param def  the defining quad that would be retargeted
     * @param copy the {@code VariableRefAssignQuad} that would be deleted
     * @param lhs  the copy's LHS, i.e. the variable being coalesced into
     * @return true when the coalescing must not happen
     */
    private boolean referencedBetween(Quad<T> def, Quad<T> copy, Variable<T> lhs) {
        final List<Quad<T>> quads = def.getBasicBlock().getQuads();
        boolean afterDef = false;
        for (int i = 0; i < quads.size(); i += 1) {
            final Quad<T> q = quads.get(i);
            if (q == def) {
                afterDef = true;
                continue;
            }
            if (!afterDef) {
                continue;
            }
            if (q == copy) {
                return false;
            }
            if (q.isDeadCode()) {
                continue;
            }
            final Operand<T>[] refs = q.getReferencedOps();
            if (refs != null) {
                for (int r = 0; r < refs.length; r += 1) {
                    if ((refs[r] instanceof Variable) && lhs.equals(refs[r])) {
                        return true;
                    }
                }
            }
            final Operand<T> defined = q.getDefinedOp();
            if ((defined instanceof Variable) && lhs.equals(defined)) {
                return true;
            }
        }
        return true;
    }

    private Map<Variable, Integer> getVariableUsage() {
        Map<Variable, Integer> varUses = new HashMap<Variable, Integer>();
        for (IRBasicBlock<T> b : this) {
            for (Quad<T> q : b.getQuads()) {
                if (!q.isDeadCode()) {
                    if (q instanceof AssignQuad) {
                        AssignQuad aq = (AssignQuad) q;
                        Variable v = aq.getLHS();
                        if (!varUses.containsKey(v)) {
                            varUses.put(v, 0);
                        }
                    }
                    Operand<T>[] refs = q.getReferencedOps();
                    if (refs != null) {
                        for (Operand<T> ref : refs) {
                            if (ref instanceof Variable &&
                            !(ref instanceof UndefinedVariable)) {
                                Variable<T> v = (Variable<T>) ref;
                                Integer c = varUses.get(v);
                                if (c == null) {
                                    c = 0;
                                }
                                c++;
                                varUses.put(v, c);
                            }
                        }
                    }
                }
            }
        }
        return varUses;
    }

    /**
     * Create an iterator to iterate over all basic blocks.
     *
     * @return An iterator that will return instances of IRBasicBlock.
     */
    public Iterator<IRBasicBlock<T>> iterator() {
        return new ObjectArrayIterator<IRBasicBlock<T>>(bblocks);
    }

    /**
     * Gets the number of basic blocks in this graph
     *
     * @return count of basic blocks
     */
    public int getBasicBlockCount() {
        return bblocks.length;
    }

    /**
     * Gets the basic block that contains the given address.
     *
     * @param pc
     * @return the basic block or {@code null}.
     */
    public IRBasicBlock getBasicBlock(int pc) {
        final int max = bblocks.length;
        for (int i = 0; i < max; i++) {
            final IRBasicBlock bb = bblocks[i];
            if (bb.contains(pc)) {
                return bb;
            }
        }
        return null;
    }

    public void computeDominance(VmByteCode bytecode) {
        postOrderList = new BootableArrayList<IRBasicBlock<T>>();
        // ANCHOR-L2-237: computePostOrder marks blocks by postOrderNumber
        // and only descends into successors still at -1, so without this
        // reset a SECOND computeDominance call (MethodInliner recomputes
        // after splicing) would visit only the start block, the fixpoint
        // would run on a one-element list, and every idom would silently
        // stay at its pre-splice value: the graft would hang off the null
        // idom fallback and the handler blocks (stale children of an early
        // block) would rename before the continuation -- their never-popped
        // ExceptionArgument then poisons the shared slot for every use the
        // splice moved behind them.
        for (IRBasicBlock<T> b : bblocks) {
            b.setPostOrderNumber(-1);
        }
        startBlock.computePostOrder(postOrderList);
        doComputeDominance(bytecode);
        computeDominanceFrontier();
        computeDominatedBlocks();
    }

    /*
         for all nodes, b // initialize the dominators array
             doms[b] = Undefined
         doms[start_node] = start_node
         Changed = true
         while (Changed)
             Changed = false
             for all nodes, b, in reverse postorder (except start node)
                 new_idom = first (processed) predecessor of b // (pick one)
                 for all other predecessors, p, of b
                     if doms[p] != Undefined // i.e., if doms[p] already calculated
                         new_idom = intersect(p, new_idom)
             if doms[b] != new_idom
                 doms[b] = new_idom
                 Changed = true
     */
    private void doComputeDominance(VmByteCode bytecode) {
        // This is critical, must be done in reverse postorder
        // ANCHOR-L2-237: drop stale idoms from a previous run (the splice
        // changes the graph), so the fixpoint rebuilds the tree instead of
        // intersecting against pre-splice parent chains. computeDominance
        // rebuilds the dominated lists afterwards.
        for (IRBasicBlock<T> b : bblocks) {
            b.setIDominator(null);
        }
        startBlock.setIDominator(startBlock);
        boolean changed = true;
        while (changed) {
            changed = false;
            int i = postOrderList.size() - 1; // skip startBlock
            while (i >= 0) {
                IRBasicBlock<T> b = postOrderList.get(i--);
                if (b == startBlock) {
                    continue;
                }
                Iterator<IRBasicBlock<T>> ip = b.getPredecessors().iterator();
                if (!ip.hasNext()) {
                    throw new AssertionError(b + " has no predecessors!");
                }
                IRBasicBlock<T> newIdom = ip.next();
                while (newIdom.getIDominator() == null && ip.hasNext()) {
                    newIdom = ip.next();
                }
                if (newIdom.getIDominator() == null) {
                    throw new AssertionError(newIdom + " has no dominator!");
                }
                while (ip.hasNext()) {
                    IRBasicBlock<T> p = ip.next();
                    if (p.getIDominator() != null) {
                        newIdom = intersect(p, newIdom);
                    }
                }
                if (b.getIDominator() != newIdom) {
                    b.setIDominator(newIdom);
                    changed = true;
                }
            }
        }
        startBlock.setIDominator(null);
        final VmInterpretedExceptionHandler[] exceptionHandlers =
            bytecode.getExceptionHandlerArray();
        if (exceptionHandlers != null) {
            for (VmInterpretedExceptionHandler eh : exceptionHandlers) {
                IRBasicBlock block = getBasicBlock(eh.getHandlerPC());
            if (block != null && block.getIDominator() == null) {
                IRBasicBlock pBlock = getBasicBlock(eh.getStartPC());
                if (pBlock != null) {
                    block.setIDominator(pBlock.getIDominator());
                }
            }
            }

        }
        // ANCHOR-L2-102: unreachable blocks (no predecessors, e.g. padding
        // after ireturn) skip the fixpoint above and keep a null idom, which
        // NPEs block-offset queries during parse. Root them at start: their
        // quads (if any) never execute, and DCE collects their defs.
        for (IRBasicBlock<T> b : bblocks) {
            if (b != startBlock && b.getIDominator() == null) {
                b.setIDominator(startBlock);
            }
        }
    }

    /**
     * @param b1
     * @param b2
     * @return
     */
    /*
         function intersect(b1, b2) returns node
             finger1 = b1
             finger2 = b2
             while (finger1 != finger2)
                 while (finger1 < finger2)
                     finger1 = doms[finger1]
                 while (finger2 < finger1)
                     finger2 = doms[finger2]
             return finger1
     */
    private IRBasicBlock<T> intersect(IRBasicBlock<T> b1, IRBasicBlock<T> b2) {
        while (b1 != b2) {
            while (b1.getPostOrderNumber() < b2.getPostOrderNumber()) {
                b1 = b1.getIDominator();
            }
            while (b2.getPostOrderNumber() < b1.getPostOrderNumber()) {
                b2 = b2.getIDominator();
            }
        }
        return b1;
    }

    /*
         for all nodes, b
             if the number of predecessors of b >= 2
                 for all predecessors, p, of b
                     runner = p
                     while runner != doms[b]
                         add b to runner\u2019s dominance frontier set
                         runner = doms[runner]
     */
    private void computeDominanceFrontier() {
        for (IRBasicBlock<T> b : postOrderList) {
            List<IRBasicBlock<T>> predList = b.getPredecessors();
            // ANCHOR-L2-193: a first block that is also a loop header is
            // brought to two predecessors by insertEntryPreheader, so the plain
            // test below already sees it as the join it is.
            if (predList.size() >= 2) {
                for (IRBasicBlock<T> runner : predList) {
                    // ANCHOR-L2-096: null-safe walk. Blocks with no idom yet
                    // (unreachable/handler entries) used to NPE climbing past
                    // the root; stopping at null only affects those cases.
                    while (runner != null && runner != b.getIDominator()) {
                        runner.addDominanceFrontier(b);
                        runner = runner.getIDominator();
                    }
                }
            }
        }
    }

    /**
     * OPT-14 (ANCHOR-L2-248): loop-nesting depth per block, parallel to the
     * order {@link #iterator()} yields blocks. A natural loop is a back edge
     * t-&gt;h where h dominates t (h may equal t: a self-loop); its body starts
     * as {h} and grows backwards over predecessors of t until reaching h,
     * so a block's depth is the number of loop bodies that contain it and
     * the innermost loop of a nest carries the largest depth. Blocks with a
     * null idominator (unreachable/handler entries) can never prove an edge
     * a back edge, which is the conservative direction.
     * <p/>
     * Consumer: {@link #assignLoopSpillCosts(LiveRange[])} scales each read
     * of a variable by 2^depth of the reading block, and the linear-scan
     * allocator evicts the cheapest active range instead of always the
     * farthest end. Requires {@code computeDominance} to have run, which the
     * SSA pipeline does before allocation.
     */
    public int[] computeLoopDepthByBlock() {
        final ArrayList<IRBasicBlock<T>> blocks = new ArrayList<IRBasicBlock<T>>();
        for (IRBasicBlock<T> b : this) {
            blocks.add(b);
        }
        final int nB = blocks.size();
        final int[] depths = new int[nB];
        if (nB == 0) {
            return depths;
        }
        final IdentityHashMap<IRBasicBlock<T>, Integer> blockIndex =
            new IdentityHashMap<IRBasicBlock<T>, Integer>();
        for (int i = 0; i < nB; i++) {
            blockIndex.put(blocks.get(i), Integer.valueOf(i));
        }
        // Worklist stack; bounded by nB because every node is queued at
        // most once per loop (the queued flag stays set past processing).
        final int[] stack = new int[nB];
        for (int h = 0; h < nB; h++) {
            final IRBasicBlock<T> header = blocks.get(h);
            for (IRBasicBlock<T> latch : header.getPredecessors()) {
                if (!blockDominates(header, latch)) {
                    continue;
                }
                // Natural loop of the back edge latch -> header.
                final boolean[] inBody = new boolean[nB];
                inBody[h] = true;
                final boolean[] queued = new boolean[nB];
                int top = 0;
                final Integer latchIdx = blockIndex.get(latch);
                if (latchIdx != null) {
                    stack[top++] = latchIdx.intValue();
                    queued[latchIdx.intValue()] = true;
                }
                while (top > 0) {
                    final int m = stack[--top];
                    if (inBody[m]) {
                        continue;
                    }
                    inBody[m] = true;
                    for (IRBasicBlock<T> pred : blocks.get(m).getPredecessors()) {
                        final Integer pi = blockIndex.get(pred);
                        if (pi != null && !inBody[pi.intValue()]
                            && !queued[pi.intValue()]) {
                            queued[pi.intValue()] = true;
                            stack[top++] = pi.intValue();
                        }
                    }
                }
                for (int j = 0; j < nB; j++) {
                    if (inBody[j]) {
                        depths[j] += 1;
                    }
                }
            }
        }
        return depths;
    }

    /**
     * OPT-14 (ANCHOR-L2-248): spill cost per range for the linear-scan victim
     * choice. Cost = sum of 2^loopDepth(block) over every quad that
     * REFERENCES a range variable (getReferencedOps already contains the
     * LHS exactly when the quad READS its own target: the read-modify-write
     * increments are the hottest reads a loop has, and plain defs arrive
     * with an LHS outside refs -- so every ref counts, no LHS carve-out),
     * so a range read K times around a depth-d loop body costs at least
     * K * 2^(d+1) while a range read once outside any loop costs 1. Spilling
     * the cheap one instead of the loop-carried one is what removes the
     * per-iteration home round-trips the probe dumps showed (storeLoop kept
     * its induction variable homed in [ebp-N] and incremented it through
     * memory: forcedSpills 17-27 against a 3-GPR pool with the victim chosen
     * purely by end address).
     * <p/>
     * Unassigned ranges keep cost 0, which makes every range tie and the
     * victim choice degenerate to the legacy farthest-end rule
     * (ANCHOR-L2-134) -- behavior is unchanged until this runs, so tone
     * down/ revert by dropping the one call in allocateRanges.
     * <p/>
     * Requires dense post-fixup quad addresses and computed loop depths
     * ({@link #computeLoopDepthByBlock()}).
     */
    public void assignLoopSpillCosts(LiveRange<?>[] ranges) {
        if (ranges == null || ranges.length == 0) {
            return;
        }
        final int[] depths = computeLoopDepthByBlock();
        final int nB = depths.length;
        if (nB == 0) {
            return;
        }
        final IdentityHashMap<Variable<?>, LiveRange<?>> byVar =
            new IdentityHashMap<Variable<?>, LiveRange<?>>();
        for (int i = 0; i < ranges.length; i++) {
            byVar.put(ranges[i].getVariable(), ranges[i]);
        }
        final ArrayList<IRBasicBlock<T>> blocks = new ArrayList<IRBasicBlock<T>>();
        for (IRBasicBlock<T> b : this) {
            blocks.add(b);
        }
        for (int i = 0; i < nB && i < blocks.size(); i++) {
            final int add = 1 << Math.min(depths[i], 15);
            for (Quad<T> q : blocks.get(i).getQuads()) {
                if (q.isDeadCode()) {
                    continue;
                }
                final Operand<T>[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int r = 0; r < refs.length; r++) {
                    final Operand<T> ref = refs[r];
                    if (!(ref instanceof Variable)) {
                        continue;
                    }
                    final LiveRange<?> lr = (LiveRange<?>) byVar.get(ref);
                    if (lr != null) {
                        lr.setSpillCost(lr.getSpillCost() + add);
                    }
                }
            }
        }
    }

    /**
     * Rebuild the dominated-blocks tree from the final idom fixpoint.
     * Must not rely on edges accumulated by {@code setIDominator} during
     * {@code doComputeDominance}: idoms change between iterations and every
     * former parent keeps a stale child edge (entries are only added, never
     * removed). Stale edges make {@code renameVariables} visit blocks twice,
     * appending duplicate phi sources (ANCHOR-L2-004).
     */
    private void computeDominatedBlocks() {
        for (IRBasicBlock<T> b : bblocks) {
            b.clearDominatedBlocks();
        }
        for (IRBasicBlock<T> b : bblocks) {
            IRBasicBlock<T> idom = b.getIDominator();
            if (idom != null && idom != b) {
                idom.addDominatedBlock(b);
            }
        }
    }

    /**
     *
     */
    public void constructSSA() {
        Variable<T>[] vars = startBlock.getVariables();
        int nvars = vars.length;
        // ANCHOR-L2-237: an inlined callee contributes variables whose slot
        // indices were shifted past the caller's array (MethodInliner), so
        // the version array must cover every block's slot space, not just
        // the entry array's. Every definition and read resolves through
        // renumberArray[getIndex()]; a callee local beyond vars.length used
        // to mean an ArrayIndexOutOfBoundsException at rename time.
        for (IRBasicBlock<T> b : bblocks) {
            Variable<T>[] bv = b.getVariables();
            if (bv != null && bv.length > nvars) {
                nvars = bv.length;
            }
        }
        renumberArray = new SSAStack[nvars];
        // Push method arguments on the stack since they are not assigned
        for (int i = 0; i < vars.length; i += 1) {
            Variable<T> vi = vars[i];
            SSAStack<T> st = getStack(vi);
            if (vi instanceof MethodArgument) {
                st.getNewVariable();
            }
        }
        placePhiFunctions();
        // ANCHOR-L2-125: handler-resume merge phis, before the rename so the
        // resume uses bind to the phi results.
        placeHandlerPhis();
        // ANCHOR-L2-216 (G8/P18): handler-entry merge for locals the standard
        // dominance frontier misses (see the method javadoc).
        placeInterBlockHandlerPhis();
        renameVariables(startBlock);
        typePhiResults();
    }

    /**
     * Give every phi result the type of its sources. Without this a merge of
     * wide values keeps a narrow/unknown type and the allocator hands it a
     * register the emitters reject (oracle: LAND with a long in ESI).
     * Sources agree by verifier construction; on conflict prefer wide
     * (spilling a narrow is safe, registering a wide is fatal).
     *
     * <p>The reverse direction was missing: a result that starts out LONG or
     * DOUBLE because the bytecode slot was recycled from a wide value, while
     * every incoming source is the same narrow type, is not a merge of wide
     * values at all. It reserves two machine words for a one-word value, so
     * the half no source ever writes stays whatever the frame held, and a
     * reference-typed phi of that shape hands the GC a garbage pointer.
     */
    private void typePhiResults() {
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (!(q instanceof PhiAssignQuad) || q.isDeadCode()) {
                    continue;
                }
                PhiAssignQuad<T> paq = (PhiAssignQuad<T>) q;
                Variable<T> lhs = paq.getLHS();
                int type = lhs.getType();
                java.util.List<Operand<T>> sources =
                    paq.getPhiOperand().getSources();
                if (type == Operand.LONG || type == Operand.DOUBLE) {
                    int narrow = unanimousNarrowType(sources);
                    if (narrow != Operand.UNKNOWN) {
                        lhs.setType(narrow);
                    }
                    continue;
                }
                int found = Operand.UNKNOWN;
                for (int i = 0; i < sources.size(); i++) {
                    Operand<T> s = sources.get(i);
                    if (!(s instanceof Variable)) {
                        continue;
                    }
                    int st = ((Variable<T>) s).getType();
                    if (st == Operand.LONG || st == Operand.DOUBLE) {
                        found = st;
                        break;
                    }
                    if (found == Operand.UNKNOWN && st != Operand.UNKNOWN) {
                        found = st;
                    }
                }
                if (found != Operand.UNKNOWN) {
                    lhs.setType(found);
                }
            }
        }
    }

    /**
     * @return the single narrow type carried by every source of a phi, or
     * {@link Operand#UNKNOWN} when a source is not a typed variable, when any
     * source is wide, or when the sources do not all agree
     */
    private int unanimousNarrowType(java.util.List<Operand<T>> sources) {
        int found = Operand.UNKNOWN;
        for (int i = 0; i < sources.size(); i++) {
            Operand<T> s = sources.get(i);
            if (!(s instanceof Variable)) {
                return Operand.UNKNOWN;
            }
            int st = ((Variable<T>) s).getType();
            if (st == Operand.UNKNOWN) {
                continue;
            }
            if ((st == Operand.LONG) || (st == Operand.DOUBLE)) {
                return Operand.UNKNOWN;
            }
            if (found == Operand.UNKNOWN) {
                found = st;
            } else if (found != st) {
                return Operand.UNKNOWN;
            }
        }
        return found;
    }

    /**
     *
     */
    public void optimize() {
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                q.doPass2();
            }
        }
    }

    public void optimize(Collection<Variable<T>> values) {
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (!q.isDeadCode()) {
                    q.doPass3(values);
                }
            }
        }
    }

    /**
     * ANCHOR-L2-242 (ported from L2-MiniMax-M3 018d58f87, soundness fixes):
     * algebraic simplification of integer binary operations. Identity folds
     * (x+0, x*1, x&-1, x^x, ...) become copies or constants that keep the
     * original LHS and bytecode address; the folded quad is replaced in
     * place. Integer (int/long) only -- float/double identities are not
     * valid under IEEE-754 (x+0.0f is not always x) and are left alone.
     */
    public void simplifyAlgebraicExpressions() {
        for (IRBasicBlock<T> b : bblocks) {
            for (int i = 0; i < b.getQuads().size(); i += 1) {
                Quad<T> q = b.getQuads().get(i);
                if (q.isDeadCode() || !(q instanceof BinaryQuad)) {
                    continue;
                }
                BinaryQuad<T> bq = (BinaryQuad<T>) q;
                Quad<T> replacement = simplifyAlgebraicBinaryQuad(bq);
                if (replacement != bq) {
                    b.getQuads().set(i, replacement);
                }
            }
        }
    }

    private Quad<T> simplifyAlgebraicBinaryQuad(BinaryQuad<T> bq) {
        Operand<T> op1 = bq.getOperand1();
        Operand<T> op2 = bq.getOperand2();
        Variable<T> lhs = bq.getLHS();
        BinaryOperation op = bq.getOperation();

        // ANCHOR-L2-242 fix vs M3: fold x OP x only when the operand is a
        // variable. Interned Constant instances compare == as well, and the
        // x OP x -> x branch would have hit its (Variable) cast on c & c.
        if (op1 == op2 && op1 instanceof Variable) {
            switch (op) {
                case ISUB:
                case LSUB:
                case IXOR:
                case LXOR:
                    return new ConstantRefAssignQuad<T>(bq.getAddress(),
                        bq.getBasicBlock(), lhs, zeroForType(lhs.getType()));
                case IAND:
                case LAND:
                case IOR:
                case LOR:
                    return new VariableRefAssignQuad<T>(bq.getAddress(),
                        bq.getBasicBlock(), lhs, (Variable<T>) op1);
                default:
                    break;
            }
        }

        if (op2 instanceof Constant) {
            Constant<T> c = (Constant<T>) op2;
            Quad<T> r = simplifyWithConstantOnRight(op, op1, c, lhs,
                bq.getAddress(), bq.getBasicBlock());
            if (r != null) {
                return r;
            }
        }

        if (op1 instanceof Constant && op2 instanceof Variable &&
            isCommutative(op)) {
            Constant<T> c = (Constant<T>) op1;
            Quad<T> r = simplifyWithConstantOnRight(op, op2, c, lhs,
                bq.getAddress(), bq.getBasicBlock());
            if (r != null) {
                return r;
            }
        }

        return bq;
    }

    private Quad<T> simplifyWithConstantOnRight(BinaryOperation op,
        Operand<T> varOp, Constant<T> c, Variable<T> lhs,
        int address, IRBasicBlock<T> block) {
        // ANCHOR-L2-242 fix vs M3: both operands may be constants (5 + 0);
        // the identity folds below produce copies of the variable side.
        if (!(varOp instanceof Variable)) {
            return null;
        }
        if (isIntegerZero(c)) {
            switch (op) {
                case IADD:
                case LADD:
                case ISUB:
                case LSUB:
                case IOR:
                case LOR:
                case IXOR:
                case LXOR:
                case ISHL:
                case LSHL:
                case ISHR:
                case LSHR:
                case IUSHR:
                case LUSHR:
                    return new VariableRefAssignQuad<T>(address, block, lhs,
                        (Variable<T>) varOp);
                case IMUL:
                case LMUL:
                case IAND:
                case LAND:
                    return new ConstantRefAssignQuad<T>(address, block, lhs,
                        zeroForType(lhs.getType()));
                default:
                    break;
            }
        } else if (isIntegerOne(c)) {
            switch (op) {
                case IMUL:
                case LMUL:
                case IDIV:
                case LDIV:
                    return new VariableRefAssignQuad<T>(address, block, lhs,
                        (Variable<T>) varOp);
                case IREM:
                case LREM:
                    return new ConstantRefAssignQuad<T>(address, block, lhs,
                        zeroForType(lhs.getType()));
                default:
                    break;
            }
        } else if (isIntegerMinusOne(c)) {
            switch (op) {
                case IAND:
                case LAND:
                    return new VariableRefAssignQuad<T>(address, block, lhs,
                        (Variable<T>) varOp);
                case IOR:
                case LOR:
                    return new ConstantRefAssignQuad<T>(address, block, lhs, c);
                default:
                    break;
            }
        }
        return null;
    }

    /**
     * ANCHOR-L2-242 (ported from M3 018d58f87, soundness fixes): local
     * common-subexpression elimination. Within one basic block, a repeated
     * pure binary computation with SSA-identical operands reuses the first
     * result: later uses are renamed to it and the redundant quad is marked
     * dead. The map is cleared at side-effecting quads so a future extension
     * that keys loads stays conservative; binary results themselves do not
     * depend on memory. Reuse is valid for int, long and float alike: the
     * computation is a pure function of its operands and, in SSA, no
     * operand's value can change under the pass.
     */
    public void eliminateCommonSubexpressions() {
        for (IRBasicBlock<T> b : bblocks) {
            HashMap<CSEKey, Variable<T>> cseMap =
                new HashMap<CSEKey, Variable<T>>();
            for (int i = 0; i < b.getQuads().size(); i += 1) {
                Quad<T> q = b.getQuads().get(i);
                if (q.isDeadCode()) {
                    continue;
                }
                if (q instanceof BinaryQuad) {
                    BinaryQuad<T> bq = (BinaryQuad<T>) q;
                    CSEKey key = cseKey(bq);
                    if (key != null) {
                        Variable<T> prev = cseMap.get(key);
                        if (prev != null && prev != bq.getLHS()) {
                            replaceAllUses(bq.getLHS(), prev);
                            bq.setDeadCode(true);
                        } else {
                            cseMap.put(key, bq.getLHS());
                        }
                    }
                } else if (isSideEffectingQuad(q)) {
                    cseMap.clear();
                }
            }
        }
    }

    /**
     * Rename every use of {@code oldVar} (matched by SSA equality) to
     * {@code newOperand}. ANCHOR-L2-242 fix vs M3: phi sources are renamed
     * through {@link PhiAssignQuad#replaceSource} -- getReferencedOps is a
     * throwaway copy (ANCHOR-L2-130), so the original rewrite wrote into
     * that copy, the phi rename was lost, and the phi kept reading the
     * CSE-killed definition. All other quads expose a live refs array.
     */
    private void replaceAllUses(Variable<T> oldVar, Operand<T> newOperand) {
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (q.isDeadCode()) {
                    continue;
                }
                if (q instanceof PhiAssignQuad) {
                    ((PhiAssignQuad<T>) q).replaceSource(oldVar, newOperand);
                    continue;
                }
                Operand<T>[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j += 1) {
                    if (refs[j] != null && refs[j].equals(oldVar)) {
                        refs[j] = newOperand;
                    }
                }
            }
        }
    }

    /**
     * ANCHOR-L2-242: exact-operand key. Commutative ops are normalized
     * (constant right); non-commutative ops are keyed in exact order only
     * (extension vs M3: exact match, no reordering). Constant/constant
     * pairs are left to constant folding.
     */
    private CSEKey cseKey(BinaryQuad<T> bq) {
        Operand<T> op1 = bq.getOperand1();
        Operand<T> op2 = bq.getOperand2();
        if (op1 instanceof Variable && op2 instanceof Variable) {
            return new CSEKey(bq.getOperation(), op1, op2);
        }
        if (isCommutative(bq.getOperation())) {
            if (op1 instanceof Constant && op2 instanceof Variable) {
                return new CSEKey(bq.getOperation(), op2, op1);
            }
            if (op1 instanceof Variable && op2 instanceof Constant) {
                return new CSEKey(bq.getOperation(), op1, op2);
            }
        } else if (op1 instanceof Variable && op2 instanceof Constant) {
            return new CSEKey(bq.getOperation(), op1, op2);
        }
        return null;
    }

    private static boolean isSideEffectingQuad(Quad<?> q) {
        return q instanceof CallQuad
            || q instanceof StaticCallQuad
            || q instanceof VirtualCallQuad
            || q instanceof InterfaceCallQuad
            || q instanceof SpecialCallQuad
            || q instanceof ArrayStoreQuad
            || q instanceof RefStoreQuad
            || q instanceof StaticRefStoreQuad
            || q instanceof MonitorenterQuad
            || q instanceof MonitorexitQuad
            || q instanceof ThrowQuad;
    }

    private static boolean isCommutative(BinaryOperation op) {
        switch (op) {
            case IADD:
            case IMUL:
            case IAND:
            case IOR:
            case IXOR:
            case LADD:
            case LMUL:
            case LAND:
            case LOR:
            case LXOR:
            case FADD:
            case FMUL:
            case DADD:
            case DMUL:
                return true;
            default:
                return false;
        }
    }

    private boolean isIntegerZero(Constant<T> c) {
        if (c instanceof IntConstant) {
            return ((IntConstant<T>) c).getValue() == 0;
        }
        if (c instanceof LongConstant) {
            return ((LongConstant<T>) c).getValue() == 0L;
        }
        return false;
    }

    private boolean isIntegerOne(Constant<T> c) {
        if (c instanceof IntConstant) {
            return ((IntConstant<T>) c).getValue() == 1;
        }
        if (c instanceof LongConstant) {
            return ((LongConstant<T>) c).getValue() == 1L;
        }
        return false;
    }

    private boolean isIntegerMinusOne(Constant<T> c) {
        if (c instanceof IntConstant) {
            return ((IntConstant<T>) c).getValue() == -1;
        }
        if (c instanceof LongConstant) {
            return ((LongConstant<T>) c).getValue() == -1L;
        }
        return false;
    }

    private Constant<T> zeroForType(int type) {
        switch (type) {
            case Operand.LONG:
                return new LongConstant<T>(0L);
            default:
                return new IntConstant<T>(0);
        }
    }

    private static final class CSEKey {
        private final BinaryOperation op;
        private final Operand op1;
        private final Operand op2;

        CSEKey(BinaryOperation op, Operand op1, Operand op2) {
            this.op = op;
            this.op1 = op1;
            this.op2 = op2;
        }

        public boolean equals(Object other) {
            if (other instanceof CSEKey) {
                CSEKey k = (CSEKey) other;
                return op == k.op && op1 == k.op1 && op2 == k.op2;
            }
            return false;
        }

        public int hashCode() {
            int h = op.hashCode();
            h = h * 31 + System.identityHashCode(op1);
            h = h * 31 + System.identityHashCode(op2);
            return h;
        }
    }

    /**
     * Split live-phi critical edges before emitting predecessor copies. The
     * edge block has exactly one predecessor and one successor, so a copy
     * placed there cannot execute on an unrelated outgoing edge.
     * <p/>
     * Two edge kinds are split. A named one (branch / jsr / switch target)
     * is retargeted in the quads and the edge block is appended. A quad-less
     * fall-through has no quad to retarget, so the edge block is spliced
     * into the layout between the two instead -- see
     * {@link #isFallThroughEdge}. Exceptional dispatch edges and the
     * ret-to-all-resumes over-approximation are neither: they retain the
     * documented handler / ret approximations.
     */
    private void splitCriticalEdges(List<PhiAssignQuad<T>> phiQuads) {
        final java.util.IdentityHashMap<IRBasicBlock<T>, Boolean> joinBlocks =
            new java.util.IdentityHashMap<IRBasicBlock<T>, Boolean>();
        for (int i = 0; i < phiQuads.size(); i++) {
            IRBasicBlock<T> join = phiQuads.get(i).getBasicBlock();
            joinBlocks.put(join, Boolean.TRUE);
            join.setLivePhiJoin(true);
        }
        if (joinBlocks.isEmpty()) {
            return;
        }

        final List<IRBasicBlock<T>> originalBlocks =
            new ArrayList<IRBasicBlock<T>>();
        for (int i = 0; i < bblocks.length; i++) {
            originalBlocks.add(bblocks[i]);
        }
        final java.util.IdentityHashMap<IRBasicBlock<T>,
            java.util.IdentityHashMap<IRBasicBlock<T>, IRBasicBlock<T>>> splits =
            new java.util.IdentityHashMap<IRBasicBlock<T>,
                java.util.IdentityHashMap<IRBasicBlock<T>, IRBasicBlock<T>>>();

        for (int bi = 0; bi < originalBlocks.size(); bi++) {
            IRBasicBlock<T> pred = originalBlocks.get(bi);
            final List<IRBasicBlock<T>> successors =
                new ArrayList<IRBasicBlock<T>>(pred.getSuccessors());
            for (int si = 0; si < successors.size(); si++) {
                IRBasicBlock<T> join = successors.get(si);
                if (!joinBlocks.containsKey(join)
                    || pred.getSuccessors().size() <= 1
                    || join.getPredecessors().size() <= 1) {
                    continue;
                }
                // P11: only an edge some quad names can be retargeted, so
                // that used to be the sole kind split. A quad-less
                // fall-through into the join names no quad either, yet it is
                // exactly as critical -- the copy sits before pred's
                // terminator and therefore runs on pred's other successors
                // too. Such an edge is retargeted by putting the synthetic
                // block in the LAYOUT instead of in the quads: it goes
                // between pred and join, so pred's fall-through reaches it
                // and it branches on to join. Everything else (a real
                // branch/jsr/switch target, or an edge with no quad to
                // rewrite) keeps the old behaviour.
                final boolean explicit = isExplicitEdge(pred, join);
                final boolean fallThrough = !explicit
                    && isFallThroughEdge(pred, join);
                if (!explicit && !fallThrough) {
                    continue;
                }
                java.util.IdentityHashMap<IRBasicBlock<T>, IRBasicBlock<T>> byPred =
                    splits.get(pred);
                if (byPred == null) {
                    byPred = new java.util.IdentityHashMap<IRBasicBlock<T>, IRBasicBlock<T>>();
                    splits.put(pred, byPred);
                }
                if (byPred.containsKey(join)) {
                    continue;
                }

                int pc = nextSyntheticBlockPC++;
                IRBasicBlock<T> edge =
                    new IRBasicBlock<T>(pc, pc, false);
                edge.setVariables(join.getVariables());
                edge.setStackOffset(join.getStackOffset());
                edge.setIDominator(pred);
                retargetEdge(pred, join, edge);

                pred.getSuccessors().remove(join);
                pred.getSuccessors().add(edge);
                join.getPredecessors().remove(pred);
                join.getPredecessors().add(edge);
                edge.getPredecessors().add(pred);
                edge.getSuccessors().add(join);

                // ANCHOR-L2-138: the synthetic block is a single-edge
                // pass-through; it MUST terminate with an unconditional
                // branch to its join, or the linear layout falls through to
                // whatever follows it instead of reaching the merge. The
                // guest disassembly of lookupLongTry shows exactly this:
                // the case blocks jump to their synthetic edge blocks, which
                // then fall through past bci_67 (where l1_12 = l1_7 and
                // eax/edx are loaded) into the footer, so the normal-path
                // long return reads uninitialized registers -> low half =
                // the switch discriminant, high half = a stale pointer.
                // switchLongLoop (no catch, so no critical edge split) is
                // unaffected and stays green, which is what isolated it.
                // (Wired before the quad: BranchQuad's ctor resolves the
                // target against the block's successors.)
                edge.add(new UnconditionalBranchQuad<T>(pc, edge,
                    join.getStartPC()));

                for (int qi = 0; qi < phiQuads.size(); qi++) {
                    PhiAssignQuad<T> phi = phiQuads.get(qi);
                    if (phi.getBasicBlock() == join) {
                        phi.getPhiOperand().replaceSourcePred(pred, edge);
                    }
                }
                byPred.put(join, edge);
                if (fallThrough) {
                    // Layout, not quads: pred must fall into the edge block.
                    insertBasicBlock(blockIndexOf(pred) + 1, edge);
                } else {
                    addBasicBlock(edge);
                }
            }
        }
    }

    private boolean isExplicitEdge(IRBasicBlock<T> pred, IRBasicBlock<T> target) {
        List<Quad<T>> quads = pred.getQuads();
        for (int i = 0; i < quads.size(); i++) {
            Quad<T> q = quads.get(i);
            if (q instanceof BranchQuad
                && ((BranchQuad<T>) q).getTargetBlock() == target) {
                return true;
            }
            if (q instanceof JsrQuad
                && ((JsrQuad<T>) q).getTargetBlock() == target) {
                return true;
            }
            if (q instanceof LookupswitchQuad) {
                IRBasicBlock<T>[] targets =
                    ((LookupswitchQuad<T>) q).getTargetBlocks();
                for (int ti = 0; ti < targets.length; ti++) {
                    if (targets[ti] == target) {
                        return true;
                    }
                }
            }
            if (q instanceof TableswitchQuad) {
                IRBasicBlock<T>[] targets =
                    ((TableswitchQuad<T>) q).getTargetBlocks();
                for (int ti = 0; ti < targets.length; ti++) {
                    if (targets[ti] == target) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * P11: true when {@code join} is reached from {@code pred} purely by
     * falling off the end of {@code pred}, so no quad names the edge and
     * {@link #isExplicitEdge} says false. Only then does putting the
     * synthetic edge block between the two in the layout reproduce the
     * edge: {@code join} must be the very next block (the finder only ever
     * falls into {@code list[i + 1]}), {@code pred} must not end in a
     * {@code RetQuad} (a ret dispatches to its resume by VALUE, so it would
     * jump straight past a block inserted here and the edge copy would
     * never run -- the ret to all-resumes over-approximation is documented
     * and deliberately left unsplit), and {@code join} must not be a handler
     * entry (that edge is an exception dispatch, ANCHOR-L2-110, and is
     * documented as an approximation rather than split).
     *
     * @param pred the predecessor
     * @param join its successor
     * @return true for a pure layout fall-through
     */
    private boolean isFallThroughEdge(IRBasicBlock<T> pred,
                                      IRBasicBlock<T> join) {
        if (join.isStartOfExceptionHandler()) {
            return false;
        }
        final List<Quad<T>> quads = pred.getQuads();
        if (!quads.isEmpty() && quads.get(quads.size() - 1) instanceof RetQuad) {
            return false;
        }
        return blockIndexOf(join) == blockIndexOf(pred) + 1;
    }

    /**
     * ANCHOR-L2-237: package-visible now; MethodInliner needs the layout
     * index of the split block to place the grafted run.
     *
     * @param block a block of {@code bblocks}
     * @return its position in {@code bblocks}
     */
    int blockIndexOf(IRBasicBlock<T> block) {
        for (int i = 0; i < bblocks.length; i++) {
            if (bblocks[i] == block) {
                return i;
            }
        }
        throw new AssertionError("block not in bblocks: " + block);
    }

    /**
     * ANCHOR-L2-237: splice a whole run of blocks (an inlined callee plus
     * its continuation block) into the layout at {@code index}. Same
     * array discipline as insertBasicBlock, bulk form.
     *
     * @param index the position to insert at
     * @param run the blocks, in layout order
     */
    void graftBlocks(int index, IRBasicBlock<T>[] run) {
        final int n = run.length;
        IRBasicBlock<T>[] expanded =
            (IRBasicBlock<T>[]) new IRBasicBlock[bblocks.length + n];
        System.arraycopy(bblocks, 0, expanded, 0, index);
        System.arraycopy(run, 0, expanded, index, n);
        System.arraycopy(bblocks, index, expanded, index + n,
            bblocks.length - index);
        bblocks = expanded;
    }

    /**
     * Splice a synthetic block into the layout. Used for fall-through edge
     * blocks, which have to sit between their predecessor and their join to
     * be reachable at all; {@link #addBasicBlock} appends, which is right
     * for a block a quad can name.
     *
     * @param index the position to insert at
     * @param block the block
     */
    private void insertBasicBlock(int index, IRBasicBlock<T> block) {
        IRBasicBlock<T>[] expanded =
            (IRBasicBlock<T>[]) new IRBasicBlock[bblocks.length + 1];
        System.arraycopy(bblocks, 0, expanded, 0, index);
        expanded[index] = block;
        System.arraycopy(bblocks, index, expanded, index + 1,
            bblocks.length - index);
        bblocks = expanded;
    }

    private void retargetEdge(IRBasicBlock<T> pred, IRBasicBlock<T> oldTarget,
                              IRBasicBlock<T> newTarget) {
        List<Quad<T>> quads = pred.getQuads();
        for (int i = 0; i < quads.size(); i++) {
            Quad<T> q = quads.get(i);
            if (q instanceof BranchQuad
                && ((BranchQuad<T>) q).getTargetBlock() == oldTarget) {
                ((BranchQuad<T>) q).setTargetBlock(newTarget);
            } else if (q instanceof JsrQuad
                && ((JsrQuad<T>) q).getTargetBlock() == oldTarget) {
                ((JsrQuad<T>) q).setTargetBlock(newTarget);
            } else if (q instanceof LookupswitchQuad) {
                ((LookupswitchQuad<T>) q).retarget(oldTarget, newTarget);
            } else if (q instanceof TableswitchQuad) {
                ((TableswitchQuad<T>) q).retarget(oldTarget, newTarget);
            }
        }
    }

    private void addBasicBlock(IRBasicBlock<T> block) {
        IRBasicBlock<T>[] expanded =
            (IRBasicBlock<T>[]) new IRBasicBlock[bblocks.length + 1];
        System.arraycopy(bblocks, 0, expanded, 0, bblocks.length);
        expanded[bblocks.length] = block;
        bblocks = expanded;
    }

    /**
     * ANCHOR-L2-135: pruned-SSA dead-phi elimination. A phi is live iff its
     * result is read by a live non-phi quad, directly or transitively through
     * a live phi. Dead phis (the pruned form) are marked dead and left in the
     * block; the leading-phi scan in {@link #deconstrucSSA()} skips them.
     * <p/>
     * This is the honest fix for phi cycles: use-count DCE cannot break a
     * cycle whose members read only each other, so the cycle must be killed
     * by liveness before any copies exist. Running here (pre-lowering) keeps
     * the seed set to the real IR consumers.
     */
    private void pruneDeadPhis() {
        final java.util.IdentityHashMap<Quad<T>, Boolean> live =
            new java.util.IdentityHashMap<Quad<T>, Boolean>();
        final java.util.ArrayDeque<Quad<T>> work =
            new java.util.ArrayDeque<Quad<T>>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (q.isDeadCode()) {
                    continue;
                }
                if (q instanceof PhiAssignQuad) {
                    continue;
                }
                live.put(q, Boolean.TRUE);
                work.add(q);
            }
        }
        while (!work.isEmpty()) {
            Quad<T> q = work.removeFirst();
            Operand<T>[] refs = q.getReferencedOps();
            if (refs == null) {
                continue;
            }
            for (Operand<T> ref : refs) {
                if (!(ref instanceof Variable)) {
                    continue;
                }
                Variable<T> v = (Variable<T>) ref;
                AssignQuad<T> def = v.getAssignQuad();
                if (def == null || !(def instanceof PhiAssignQuad)) {
                    continue;
                }
                if (!def.isDeadCode() && !live.containsKey(def)) {
                    live.put(def, Boolean.TRUE);
                    work.add(def);
                }
            }
        }
        int pruned = 0;
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (q instanceof PhiAssignQuad && !q.isDeadCode()
                    && !live.containsKey(q)) {
                    q.setDeadCode(true);
                    pruned++;
                }
            }
        }
    }

    public void deconstrucSSA() {
        // ANCHOR-L2-135: pruned-SSA dead-phi elimination before lowering.
        // Use-count DCE cannot break a phi cycle whose members read only
        // each other (guest: NativeStrictMath#remPiOver2 s29_1/s29_2,
        // each the other's sole reader); the cycle survives as a pair of
        // self-referential copies and the post-deSSA verifier flags the
        // read as unwritten on the path that does not carry the copy.
        // Liveness (read by a live non-phi quad, transitively through live
        // phis) breaks it. Runs before the copies exist, so the seed is the
        // real IR consumers, not the copies themselves.
        pruneDeadPhis();
        final List<PhiAssignQuad<T>> phiQuads = new BootableArrayList<PhiAssignQuad<T>>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (q instanceof PhiAssignQuad) {
                    // ANCHOR-L2-123: skip pruned phis, do NOT break. Dead
                    // phis stay linked in the block (only skipped at print/
                    // codegen), so a pruned phi ahead of a live one used to
                    // end the scan and the live phi never got predecessor
                    // moves (guest: dumpMultibootMMap loop read never-written
                    // [ebp-0x2c], null-read at 0x4217B4). Non-phi still ends
                    // the leading-phi run.
                    if (!q.isDeadCode()) {
                        phiQuads.add((PhiAssignQuad<T>) q);
                    }
                } else {
                    break;
                }
            }
        }

        splitCriticalEdges(phiQuads);
        deconstructPhiList(phiQuads);
    }

    public void deconstrucSSA(Collection<Variable<T>> liveVariables) {
        final List<PhiAssignQuad<T>> phiQuads = new BootableArrayList<PhiAssignQuad<T>>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Quad<T> q : b.getQuads()) {
                if (q instanceof PhiAssignQuad) {
                    PhiAssignQuad<T> q1 = (PhiAssignQuad<T>) q;
                    if (liveVariables.contains(q1.getLHS())) {
                        phiQuads.add(q1);
                    } else {
                        q1.setDeadCode(true);
                    }
                }
//                else {
//                    break;
//                }
            }
        }
        splitCriticalEdges(phiQuads);
        deconstructPhiList(phiQuads);
    }

    /**
     * Shared phi-destruction: sort deepest-join first, then expand each phi
     * into predecessor copies. Used by both {@code deconstrucSSA} overloads
     * (OPT-03/ANCHOR-L2-022).
     * <p/>
     * The order is load-bearing for phi-of-phi chains (loop headers): an
     * outer phi whose source is another phi's result must observe the already
     * destructed move ({@code lhs.assignQuad}), otherwise the copy lands in
     * the phi's own block and reads a version that does not dominate the join.
     * The {@code MethodArgument} guard covers passthrough sources
     * (e.g. {@code c ? a0 : 1}), whose assignQuad is null.
     * <p/>
     * ANCHOR-L2-124: edge-based placement. The copy for a source must execute
     * on the edge that carries the value, i.e. at the end of a predecessor of
     * the join. The old code used the source version's def block, which is
     * wrong for loop-carried values: the def lives in the loop header, so the
     * copy landed in the header and executed unconditionally every iteration,
     * clobbering the body-computed value before the back-edge carry could read
     * it (guest: VmDefaultHeap.alloc looped forever, objectPtr never visibly
     * updated). Sources defined in a predecessor keep the old placement; the
     * rest are routed to a predecessor reachable from the def without passing
     * through the join (outside-loop values to entry edges, loop-carried
     * values to back edges). Ambiguous copies are flushed before primaries so
     * a same-block primary (the true edge value) wins.
     */
    private void deconstructPhiList(List<PhiAssignQuad<T>> phiQuads) {
        // A phi result used by another phi must be lowered first. End-PC order
        // is not a dominance order (remPiOver2 has the producer at B106 and
        // consumer at B164), so build an explicit producer-before-consumer
        // order and retain the original order only for cycles.
        final java.util.IdentityHashMap<Variable<T>, PhiAssignQuad<T>> phiByLHS =
            new java.util.IdentityHashMap<Variable<T>, PhiAssignQuad<T>>();
        for (int i = 0; i < phiQuads.size(); i++) {
            phiByLHS.put(phiQuads.get(i).getLHS(), phiQuads.get(i));
        }
        final java.util.IdentityHashMap<PhiAssignQuad<T>, Boolean> done =
            new java.util.IdentityHashMap<PhiAssignQuad<T>, Boolean>();
        final List<PhiAssignQuad<T>> ordered =
            new ArrayList<PhiAssignQuad<T>>();
        while (ordered.size() < phiQuads.size()) {
            boolean progress = false;
            for (int i = 0; i < phiQuads.size(); i++) {
                PhiAssignQuad<T> phi = phiQuads.get(i);
                if (done.containsKey(phi)) {
                    continue;
                }
                boolean ready = true;
                List<Operand<T>> sources = phi.getPhiOperand().getSources();
                for (int si = 0; si < sources.size(); si++) {
                    Operand<T> source = sources.get(si);
                    if (!(source instanceof Variable)
                        || source instanceof UndefinedVariable) {
                        continue;
                    }
                    AssignQuad<T> assignQuad =
                        ((Variable<T>) source).getAssignQuad();
                    if (assignQuad instanceof PhiAssignQuad) {
                        PhiAssignQuad<T> producer =
                            (PhiAssignQuad<T>) assignQuad;
                        if (!done.containsKey(producer)) {
                            ready = false;
                            break;
                        }
                    }
                }
                if (ready) {
                    ordered.add(phi);
                    done.put(phi, Boolean.TRUE);
                    progress = true;
                }
            }
            if (!progress) {
                // ANCHOR-L2-226 (B3/3, report 2.4): live phi cycles fall back
                // to the original order here. Measured 2026-10-05 on the core
                // corpus: the fallback fires 97 times (stuck sets of 1..31
                // phis) with FAILED=0 over 11,689 methods, and the ORDER is
                // unobservable -- newPhiMove re-arms
                // lhs.setAssignQuad(originalAssignQuad) after constructing
                // every edge copy, so during this whole loop each phi's
                // lhs.assignQuad is still the phi itself and source
                // resolution (rhs.getAssignQuad()) is order-independent.
                // The one mid-loop publish that does NOT re-arm,
                // defineBottom's REFERENCE branch, was instrumented as
                // B3ORDEROBS (a downstream phi resolving a bottom-defined
                // producer) and fired 0 times. Sort and fallback therefore
                // place identically wherever measured. See OPEN-BUGS B3.
                for (int i = 0; i < phiQuads.size(); i++) {
                    if (!done.containsKey(phiQuads.get(i))) {
                        ordered.add(phiQuads.get(i));
                        done.put(phiQuads.get(i), Boolean.TRUE);
                    }
                }
            }
        }
        final java.util.IdentityHashMap<Variable<T>, AssignQuad<T>> representatives =
            new java.util.IdentityHashMap<Variable<T>, AssignQuad<T>>();
        for (int i = 0; i < ordered.size(); i++) {
            AssignQuad<T> representative = deconstructOnePhi(ordered.get(i));
            if (representative != null) {
                representatives.put(ordered.get(i).getLHS(), representative);
            }
        }
        for (int i = 0; i < ordered.size(); i++) {
            Variable<T> lhs = ordered.get(i).getLHS();
            AssignQuad<T> representative = representatives.get(lhs);
            if (representative != null) {
                lhs.setAssignQuad(representative);
            }
        }
    }

    /**
     * Create a phi-destruction copy without publishing it as the lhs's current
     * definition.  AssignQuad's constructor normally overwrites that pointer;
     * retaining the original phi assignment until every phi has been lowered
     * keeps downstream phi sources tied to their join block instead of to an
     * arbitrary edge copy.
     */
    /**
     * ANCHOR-L2-185 (NEW-2): builds the definition that a phi needs on an edge
     * whose source is an {@link UndefinedVariable}.
     * <p/>
     * Three attempts, all measured on gnu.testlet.java.nio.channels.FileChannel.lock
     * (phi l12_3 in join B542, two UndefinedVariable sources tagged with the
     * synthetic critical-edge blocks B-2147483645 and B-2147483644):
     * <ol>
     * <li>The original code built the copy and then marked it dead. A dead quad is
     * invisible to the SSA verifier AND to liveness, so it was not a def at all and
     * the post-deSSA verifier rejected the method: {@code read of l12_3 at 129:
     * throw l12_3 in B539 is not written on every path}.</li>
     * <li>Leaving it live but copying the UndefinedVariable moves the complaint to
     * its own operand: {@code read of u12_0 at 176: l12_3 = u12_0 in B-2147483645 is
     * not written on every path}. Nothing ever writes an UndefinedVariable.</li>
     * <li>A self-copy {@code x = x} is a genuine definition and is tolerated by the
     * verifier, but it does not survive to the verifier -- it is elided as a
     * no-op, and the original failure comes back.</li>
     * </ol>
     * What is left is the honest lowering: the JVM gives an uninitialized local the
     * type's default value, so define the phi's result to that default on this edge.
     * For a reference that is {@code null}, which is what
     * {@link ConstantRefAssignQuad} already emits everywhere else in the compiler
     * ({@code aconst_null; astore}). Non-reference bottoms have no
     * constant-assign quad in this IR -- the index-based {@code BinaryQuad} ctor
     * clones its lhs, which would break the shared-lhs invariant ANCHOR-L2-137
     * depends on -- so they keep the self-copy.
     *
     * @param block the tagged edge that needs the definition
     * @param lhs   the phi's result variable
     * @param original the phi quad, for the address to attribute the new quad to
     * @return a live defining quad for {@code lhs} on {@code block}
     */
    private AssignQuad<T> defineBottom(IRBasicBlock<T> block, Variable<T> lhs,
                                       AssignQuad<T> original) {
        if (lhs.getType() == Operand.REFERENCE) {
            final int lhsType = lhs.getType();
            // A null reference is an IntConstant(0) in this IR, not a
            // ReferenceConstant: IRGenerator.NULL_CONSTANT is Constant.getInstance(0)
            // and the emitter's constant-assign arms are IntConstant-only (a
            // ReferenceConstant reaches them as "Non-int constant def: null").
            AssignQuad<T> def = new ConstantRefAssignQuad<T>(original.getAddress(),
                block, lhs, Constant.<T>getInstance(0));
            // ConstantRefAssignQuad's ctor re-types the lhs from the constant; every
            // edge copy for one phi shares the SAME lhs object, so put the phi's own
            // type back (ANCHOR-L2-137).
            lhs.setType(lhsType);
            return def;
        }
        return newPhiMove(block, lhs, lhs, original);
    }

    private VariableRefAssignQuad<T> newPhiMove(IRBasicBlock<T> block,
        Variable<T> lhs, Variable<T> rhs, AssignQuad<T> originalAssignQuad) {
        // ANCHOR-L2-137: preserve the phi result's own slot type. Every edge
        // copy for one phi shares the SAME lhs object, and
        // VariableRefAssignQuad's constructor re-types the lhs from the rhs
        // (getLHS().setType(rhs.getType())). So a single source whose type
        // differs from the result's (guest: NanoTime l6_5 phi, a long whose
        // sources include an int/REFERENCE version) flipped the shared LONG
        // lhs to REFERENCE. The register pool only hands out registers to
        // non-wide types, so the mis-typed long then got a register and the
        // binary emitter dispatched to MODE_SRS, which has no LSUB case
        // (only LSHL/LSHR/LUSHR) -> "Unknown operation: LSUB". The design
        // invariant (ANCHOR-L2-060) is that wide values use stack shapes;
        // keep the result's type and let the copy's rhs be widened/copied
        // as a long, exactly as the MODE_SSS long emitters expect.
        final int resultType = lhs.getType();
        VariableRefAssignQuad<T> move =
            new VariableRefAssignQuad<T>(0, block, lhs, rhs);
        if (lhs.getType() != resultType) {
            lhs.setType(resultType);
        }
        lhs.setAssignQuad(originalAssignQuad);
        return move;
    }

    /**
     * One phi source for {@code deconstructOnePhi}: resolved rhs version plus
     * its def block (startBlock for passthrough MethodArguments). tag is the
     * predecessor the source arrived from (ANCHOR-L2-131, null = legacy
     * no-tag source).
     */
    private static final class PhiSource<T> {
        final Variable<T> rhs;
        final IRBasicBlock<T> defBlock;
        final IRBasicBlock<T> tag;
        PhiSource(Variable<T> rhs, IRBasicBlock<T> defBlock, IRBasicBlock<T> tag) {
            this.rhs = rhs;
            this.defBlock = defBlock;
            this.tag = tag;
        }
    }

    /**
     * Dominance via the idominator chain (valid: no pass adds/removes blocks
     * between dominator computation and deSSA). A def in a dominating block
     * is live at the dominated block's end (single static assignment), so a
     * phi copy for it may go on any edge out of dominated predecessors.
     * This complements successor reachability, which misses edges whose
     * successor record went stale during optimization.
     */
    private boolean blockDominates(IRBasicBlock<T> a, IRBasicBlock<T> b) {
        if (a == null || b == null) {
            return false;
        }
        IRBasicBlock<T> cur = b;
        while (cur != null) {
            if (cur == a) {
                return true;
            }
            cur = cur.getIDominator();
        }
        return false;
    }

    /**
     * ANCHOR-L2-213 (G5/P15 guard): true only for a phi-copy predecessor that
     * the classification accepted but that normal-flow reachability rejects,
     * i.e. one whose path to the join exists solely through exceptional
     * dispatch. The classification itself is supposed to use
     * {@link #blockReachesNormal}, so while it does this cannot fire: the
     * first check below already rejects whatever the classification accepted.
     * Reverting the classification to {@link #blockReaches} makes it fire.
     *
     * @param join the join the copy is being routed onto
     * @param pred the candidate predecessor (tag or route candidate)
     * @param defBlock reaching-definition block of the phi, or null
     */
    private boolean p15FullOnly(IRBasicBlock<T> join, IRBasicBlock<T> pred,
                                IRBasicBlock<T> defBlock) {
        // ANCHOR-L2-258: a tagged reset accepted because its def dominates
        // the tag is not a full-edge-only acceptance. Keep this guard for
        // genuinely non-dominating edges, where the exceptional over-
        // approximation would be the only justification.
        if (blockDominates(defBlock, pred)) {
            return false;
        }
        final boolean entry = (defBlock == null) || (defBlock == join);
        final boolean nInLoop = entry
            || (blockReachesNormal(defBlock, join, null)
                && blockReachesNormal(join, defBlock, null));
        final boolean nInternal = blockReachesNormal(join, pred, null);
        if (nInLoop == nInternal) {
            return false;
        }
        final boolean fInLoop = entry
            || (blockReaches(defBlock, join, null)
                && blockReaches(join, defBlock, null));
        final boolean fInternal = blockReaches(join, pred, null);
        return fInLoop == fInternal;
    }

    /**
     * Reachability over successor edges, optionally refusing to pass through
     * one block, counting the exceptional dispatch into a handler entry as an
     * edge. Not for phi-copy routing -- see {@link #blockReachesNormal} and
     * the ANCHOR-L2-213 guard, which is now the only caller.
     */
    private boolean blockReaches(IRBasicBlock<T> from, IRBasicBlock<T> to,
                                 IRBasicBlock<T> avoid) {        if (from == null || to == null) {
            return false;
        }
        if (from == to) {
            return true;
        }
        java.util.ArrayList<IRBasicBlock<T>> stack =
            new java.util.ArrayList<IRBasicBlock<T>>();
        java.util.HashSet<IRBasicBlock<T>> seen =
            new java.util.HashSet<IRBasicBlock<T>>();
        stack.add(from);
        seen.add(from);
        while (!stack.isEmpty()) {
            IRBasicBlock<T> b = stack.remove(stack.size() - 1);
            List<IRBasicBlock<T>> succs = b.getSuccessors();
            if (succs == null) {
                continue;
            }
            for (IRBasicBlock<T> s : succs) {
                if (s == null || s == avoid || !seen.add(s)) {
                    continue;
                }
                if (s == to) {
                    return true;
                }
                stack.add(s);
            }
        }
        return false;
    }

    /**
     * Expand one phi into predecessor copies with edge-based placement
     * (ANCHOR-L2-124, see {@code deconstructPhiList}).
     * <p>
     * C3 decision (2026-09-18): the L2-124/127 routing machinery is KEPT and
     * the ANCHOR-L2-131 tags stay as a verification layer (the assertion
     * loop below). Census data over 11340+ methods: 144 tag-vs-placement
     * disagreements, all value-equivalent (same-object source rotations and
     * copy-propagation artifacts) - the machinery is correct for the actual
     * values. A pure tag-based placement was rejected: it loses the
     * def-block coalescing (one copy per source instead of per dominating
     * def) and needs a value-equivalence verifier through post-doPass2
     * propagated RHS forms.
     */
    private AssignQuad<T> deconstructOnePhi(PhiAssignQuad<T> paq) {
        Variable<T> lhs = paq.getLHS();
        final AssignQuad<T> originalAssignQuad = lhs.getAssignQuad();
        final IRBasicBlock<T> join = paq.getBasicBlock();
        final List<IRBasicBlock<T>> preds = join.getPredecessors();
        // Per-block buckets; ambiguous copies flush before primaries so a
        // same-block primary (the true edge value) wins over a stray copy.
        final Map<IRBasicBlock<T>, List<AssignQuad<T>>> ambBucket =
            new HashMap<IRBasicBlock<T>, List<AssignQuad<T>>>();
        final Map<IRBasicBlock<T>, List<AssignQuad<T>>> priBucket =
            new HashMap<IRBasicBlock<T>, List<AssignQuad<T>>>();
        final java.util.HashSet<IRBasicBlock<T>> claimed =
            new java.util.HashSet<IRBasicBlock<T>>();
        IRBasicBlock<T> firstBlock = null;
        AssignQuad<T> firstPhiMove = null;

        // Resolve sources, then place in two passes: primaries claim their
        // predecessor first, ambiguous sources route among the leftovers.
        // Single-pass claiming lets an early ambiguous source steal a
        // predecessor that a later primary owns (guest: allocObject entry
        // copy landed on the allocHeap edge, heap.alloc on null).
        final java.util.IdentityHashMap<PhiSource<T>, IRBasicBlock<T>> placed =
            new java.util.IdentityHashMap<PhiSource<T>, IRBasicBlock<T>>();
        List<PhiSource<T>> primaries = new ArrayList<PhiSource<T>>();
        List<PhiSource<T>> ambiguous = new ArrayList<PhiSource<T>>();
        final java.util.List<Operand<T>> phiSources =
            paq.getPhiOperand().getSources();
        for (int si = 0; si < phiSources.size(); si++) {
            Operand<T> o = phiSources.get(si);
            final IRBasicBlock<T> tag = paq.getPhiOperand().getSourcePred(si);
            if (o instanceof UndefinedVariable) {
                // ANCHOR-L2-185 (NEW-2): this copy used to be marked dead, on the
                // stated theory that it was "a real SSA def for verification but
                // must never be read by the code generator". Both halves were
                // wrong. A dead quad is invisible to the SSA verifier AND to
                // liveness, so it was not a def for verification at all: a phi
                // with an UndefinedVariable source left its join's incoming edge
                // without a definition, and the post-deSSA verifier rejected the
                // method. Measured: gnu.testlet.java.nio.channels.FileChannel.lock
                // phi l12_3 in join B542 has two UndefinedVariable sources, tagged
                // with the synthetic critical-edge blocks B-2147483645 and
                // B-2147483644, so two of its three incoming edges carried no live
                // def and `throw l12_3` in B539 was unwritten on those paths (same
                // shape in gnu.testlet.java.io.File.security, l25_3 / B1379).
                // The source is UndefinedVariable precisely because the value is
                // undefined along that path, so writing it is the faithful
                // lowering -- and a live write is also what lets the register
                // allocator give the phi's lhs a home instead of leaving the read
                // pointing at a slot nothing ever wrote.
                if (tag != null && preds.contains(tag)) {
                    AssignQuad<T> bottomMove =
                        defineBottom(tag, lhs, originalAssignQuad);
                    bottomMove.doPass2();
                    List<AssignQuad<T>> list = priBucket.get(tag);
                    if (list == null) {
                        list = new ArrayList<AssignQuad<T>>();
                        priBucket.put(tag, list);
                    }
                    list.add(bottomMove);
                    placed.put(new PhiSource<T>((Variable<T>) o, tag, tag), tag);
                    if (firstBlock == null
                        || tag.getStartPC() < firstBlock.getStartPC()) {
                        firstBlock = tag;
                        firstPhiMove = bottomMove;
                    }
                }
                continue;
            }
            Variable<T> rhs = (Variable<T>) o;
            AssignQuad<T> assignQuad = rhs.getAssignQuad();
            IRBasicBlock<T> defBlock;
            if (assignQuad == null && rhs instanceof MethodArgument) {
                // The incoming value: an argument version that was never
                // defined in this method. LinearScanAllocator (ANCHOR-L2-171)
                // documents getAssignQuad() == null as exactly this idiom.
                defBlock = startBlock;
            } else if (assignQuad == null) {
                // ANCHOR-L2-212 -- G4/P14 withdrawn 2026-10-03 by reading the
                // code, so this arm cannot drop an edge and needs no counter.
                //
                // Every phi source enters through the single addSource call in
                // rewritePhiParams, and the line before it materialises an
                // UndefinedVariable when the incoming edge has no reaching
                // definition ("keep that fact explicit until de-SSA") -- which
                // the arm above handles with a live bottom write. Every other
                // source is a real definition, and AssignQuad's constructors
                // all route through setLHS -> setAssignQuad(this), so it is
                // non-null. The one setAssignQuad(null) (newPhiVariable) is
                // transient: the PhiAssignQuad built for that variable arms it
                // again before any deconstruction runs.
                //
                // What is left is the MethodArgument case taken just above, so
                // this is the structural complement of that arm rather than a
                // third case. Measured 0 firings over 11,660 census methods and
                // 265 unit tests, which corroborates the reading without
                // proving it.
                continue;
            } else {
                defBlock = assignQuad.getBasicBlock();
            }
            // ANCHOR-L2-159 (Wave C): the EXCEPTIONAL edge into a
            // handler is not a CFG edge, so its phi source (the pre-try
            // top, tagged with the handler block itself by
            // rewritePhiParams) would be routed by the normal-flow
            // heuristic onto a NORMAL predecessor -- a copy that never
            // runs on the dispatch, leaving the handler's reads without a
            // definition (guest: finallyThrowsLong `s4_8 = s4_8 + s6_6`).
            // Such a source is copied INSIDE the handler, and the copy is
            // placed by the per-copy rule (before the handler's first
            // read of the version, since the pre-try source is defined
            // outside the block).
            if (join.isStartOfExceptionHandler()
                && (tag == join || defBlock == join)) {
                AssignQuad<T> hndMove =
                    newPhiMove(join, lhs, rhs, originalAssignQuad);
                hndMove.doPass2();
                List<AssignQuad<T>> list = priBucket.get(join);
                if (list == null) {
                    list = new ArrayList<AssignQuad<T>>();
                    priBucket.put(join, list);
                }
                list.add(hndMove);
                placed.put(new PhiSource<T>(rhs, join, tag), join);
                claimed.add(join);
                if (firstBlock == null
                    || join.getStartPC() < firstBlock.getStartPC()) {
                    firstBlock = join;
                    firstPhiMove = hndMove;
                }
                continue;
            }
            if (defBlock != null && preds.contains(defBlock)
                && !claimed.contains(defBlock)) {
                primaries.add(new PhiSource<T>(rhs, defBlock, tag));
                claimed.add(defBlock);
            } else {
                ambiguous.add(new PhiSource<T>(rhs, defBlock, tag));
            }
        }
        for (PhiSource<T> s : primaries) {
            AssignQuad<T> phiMove;
            phiMove = newPhiMove(s.defBlock, lhs, s.rhs, originalAssignQuad);
            phiMove.doPass2();
            List<AssignQuad<T>> list = priBucket.get(s.defBlock);
            if (list == null) {
                list = new ArrayList<AssignQuad<T>>();
                priBucket.put(s.defBlock, list);
            }
            list.add(phiMove);
            placed.put(s, s.defBlock);
            if (firstBlock == null
                || s.defBlock.getStartPC() < firstBlock.getStartPC()) {
                firstBlock = s.defBlock;
                firstPhiMove = phiMove;
            }
        }
        // Constraint rounds: an ambiguous source with exactly one usable
        // edge takes it (claiming it); repeat until fixpoint. This resolves
        // swaps deterministically however the sources interleave (guest:
        // allocObject entry copy and allocHeap copy swapped edges under
        // first-come claiming, heap.alloc on null). Leftovers take their
        // first usable edge, else the def block (old behavior).
        List<PhiSource<T>> pending = ambiguous;
        while (!pending.isEmpty()) {
            List<PhiSource<T>> next = new ArrayList<PhiSource<T>>();
            boolean progress = false;
            for (PhiSource<T> s : pending) {
                // ANCHOR-L2-136: an ambiguous source still carries the
                // predecessor it arrived from (ANCHOR-L2-131 tag). Place it
                // there when the edge is free and usable. The routing
                // heuristic below ignores tags and can scatter a phi's
                // sources over non-tagged edges, leaving the tagged edge
                // with no copy: the post-deSSA verifier then reports the
                // read as unwritten on that path (guest: NativeStrictMath#
                // remPiOver2 l6_6 phi at B519 - the B367->B519 edge carried
                // l6_5 and got no copy, so return l6_6 in B1000 read an
                // unwritten home). Tags are distinct per source (pre-deSSA
                // verifier), so a free tag is this source's alone.
                IRBasicBlock<T> tagged = taggedUsableEdge(join, preds,
                    claimed, s.tag, s.defBlock, s.rhs);
                IRBasicBlock<T> ab = (tagged != null) ? tagged : null;
                if (ab == null) {
                    List<IRBasicBlock<T>> cands = routeCandidates(join,
                        preds, claimed, s.defBlock, s.rhs);
                    if (cands.size() == 1) {
                        ab = cands.get(0);
                    }
                }
                if (ab != null) {
                    AssignQuad<T> phiMove;
                    phiMove = newPhiMove(ab, lhs, s.rhs, originalAssignQuad);
                    phiMove.doPass2();
                    List<AssignQuad<T>> list = ambBucket.get(ab);
                    if (list == null) {
                        list = new ArrayList<AssignQuad<T>>();
                        ambBucket.put(ab, list);
                    }
                    list.add(phiMove);
                    placed.put(s, ab);
                    claimed.add(ab);
                    progress = true;
                    if (firstBlock == null
                        || ab.getStartPC() < firstBlock.getStartPC()) {
                        firstBlock = ab;
                        firstPhiMove = phiMove;
                    }
                } else {
                    next.add(s);
                }
            }
            if (!progress) {
                for (PhiSource<T> s : next) {
                    List<IRBasicBlock<T>> cands = routeCandidates(join,
                        preds, claimed, s.defBlock, s.rhs);
                    IRBasicBlock<T> ab = cands.isEmpty() ? s.defBlock : cands.get(0);
                    if (ab == null) {
                        continue;
                    }
                    AssignQuad<T> phiMove;
                    phiMove = newPhiMove(ab, lhs, s.rhs, originalAssignQuad);
                    phiMove.doPass2();
                    List<AssignQuad<T>> list = ambBucket.get(ab);
                    if (list == null) {
                        list = new ArrayList<AssignQuad<T>>();
                        ambBucket.put(ab, list);
                    }
                    list.add(phiMove);
                    placed.put(s, ab);
                    claimed.add(ab);
                    if (firstBlock == null
                        || ab.getStartPC() < firstBlock.getStartPC()) {
                        firstBlock = ab;
                        firstPhiMove = phiMove;
                    }
                }
                break;
            }
            pending = next;
        }
        // Floor: a live phi must leave at least one copy (old behavior put it
        // in the def block). Without this a later assignQuad user could NPE.
        if (firstPhiMove == null) {
            List<Operand<T>> sources = paq.getPhiOperand().getSources();
            if (!sources.isEmpty()) {
                Variable<T> rhs = (Variable<T>) sources.get(0);
                if (rhs instanceof UndefinedVariable) {
                    paq.setDeadCode(true);
                    return null;
                }
                AssignQuad<T> assignQuad = rhs.getAssignQuad();
                IRBasicBlock<T> ab;
                if (assignQuad == null && rhs instanceof MethodArgument) {
                    ab = startBlock;
                } else if (assignQuad == null) {
                    paq.setDeadCode(true);
                    return null;
                } else {
                    ab = assignQuad.getBasicBlock();
                }
                firstPhiMove = newPhiMove(ab, lhs, rhs, originalAssignQuad);
                firstPhiMove.doPass2();
                List<AssignQuad<T>> list = priBucket.get(ab);
                if (list == null) {
                    list = new ArrayList<AssignQuad<T>>();
                    priBucket.put(ab, list);
                }
                list.add(firstPhiMove);
                firstBlock = ab;
                placed.put(new PhiSource<T>(rhs, ab, null), ab);
            }
        }
        // ANCHOR-L2-131 (C2 assertion layer, log-only): a copy for a tagged
        // source is sound iff it is on the tagged edge (X == T) or in a
        // block that (a) dominates the tag (executes before the tag's edge
        // on every path to it) and (b) is dominated by the source's def
        // (the copied value is defined before the copy runs). Anything else
        // is the routing heuristic guessing - the test_keySet swap class.
        // The placement above is UNCHANGED until tag routing is proven; this
        // only counts/logs, so census and guest behavior are untouched.
        for (java.util.Map.Entry<PhiSource<T>, IRBasicBlock<T>> e
            : placed.entrySet()) {
            final IRBasicBlock<T> tag = e.getKey().tag;
            if (tag == null) {
                continue;
            }
            if (join.isStartOfExceptionHandler()) {
                // Handler-entry joins: copies on tagged normal edges do not
                // execute on the exceptional dispatch; the L2-127/125
                // machinery and the documented S6.4 approximation own this
                // semantics. Counted for visibility, not flagged.
                tagHandlerEntryPhis++;
                continue;
            }
            final IRBasicBlock<T> x = e.getValue();
            // ANCHOR-L2-213: measured domDiff=0 over the core corpus, so this
            // stays on blockDominates (its normal twin agrees); see OPEN-BUGS
            // G5/P15.
            if (x != tag && !(blockDominates(x, tag)
                && blockDominates(e.getKey().defBlock, x))) {
                tagDisagreements++;
                if (SSATAG_LOG && tagDisagreements <= 20) {
                    System.err.println("[ssatag] DISAGREE phi for " + lhs
                        + ": copy in " + x + " but source arrived from "
                        + tag + " (def in " + e.getKey().defBlock + ")");
                }
            }
        }
        // Flush: ambiguous copies first, then primaries (source order kept
        // within each group by construction above). Identical (lhs,rhs)
        // copies in one block collapse to the first: same edge, same value,
        // pure bloat from duplicate visit records.
        java.util.HashSet<IRBasicBlock<T>> blocks =
            new java.util.HashSet<IRBasicBlock<T>>();
        blocks.addAll(ambBucket.keySet());
        blocks.addAll(priBucket.keySet());
        for (IRBasicBlock<T> b : blocks) {
            java.util.HashMap<Variable<T>, java.util.HashSet<Variable<T>>> seen =
                new java.util.HashMap<Variable<T>, java.util.HashSet<Variable<T>>>();
            List<AssignQuad<T>> amb = ambBucket.get(b);
            if (amb != null) {
                for (AssignQuad<T> q : amb) {
                    if (noteCopy(seen, q)) {
                        flushCopy(b, join, q);
                    } else {
                        q.setDeadCode(true);
                    }
                }
            }
            List<AssignQuad<T>> pri = priBucket.get(b);
            if (pri != null) {
                for (AssignQuad<T> q : pri) {
                    if (noteCopy(seen, q)) {
                        flushCopy(b, join, q);
                    } else {
                        q.setDeadCode(true);
                    }
                }
            }
        }
        AssignQuad<T> representativeMove = null;
        java.util.Iterator<List<AssignQuad<T>>> bucketIterator =
            priBucket.values().iterator();
        while (representativeMove == null && bucketIterator.hasNext()) {
            List<AssignQuad<T>> moves = bucketIterator.next();
            for (int i = 0; i < moves.size(); i++) {
                if (!moves.get(i).isDeadCode()) {
                    representativeMove = moves.get(i);
                    break;
                }
            }
        }
        bucketIterator = ambBucket.values().iterator();
        while (representativeMove == null && bucketIterator.hasNext()) {
            List<AssignQuad<T>> moves = bucketIterator.next();
            for (int i = 0; i < moves.size(); i++) {
                if (!moves.get(i).isDeadCode()) {
                    representativeMove = moves.get(i);
                    break;
                }
            }
        }
        if (representativeMove == null) {
            representativeMove = firstPhiMove;
        }
        paq.setDeadCode(true);
        return representativeMove;
    }

    /**
     * ANCHOR-L2-159 (Wave C half A): place one deconstructed-phi copy in
     * its destination block at the EARLIEST position that is (a) after
     * every in-block definition of the copy's source and (b) before every
     * use of the version the copy defines. Appending (the old behavior)
     * violates (b) whenever the block reads that version itself -- the
     * handler-entry case in finallyThrowsLong -- and hoisting everything
     * violates (a) whenever the source is computed in the block --
     * nestedCatchLong. Returns -1 when the block never uses the copy's
     * lhs version, i.e. the append is the correct (and historical)
     * placement.
     *
     * <p>ANCHOR-L2-162: when (a) and (b) conflict, i.e. the first in-block
     * read of the copy's lhs sits before the source's definition, that read
     * can only want the PRE-copy value -- the copied value does not exist
     * yet -- so (a) wins. Honoring (b) instead (the old resolution) places
     * the copy in front of the quad that defines its source and makes it
     * read a slot that is written one quad later, e.g.
     * {@code l5_2 = l5_3; l5_3 = l5_2 + 1} in
     * {@code AbstractDeviceManager#rename}, and 44 further boot-corpus
     * methods reported by the SSAVerifier census (L2-DEEP-REVIEW-REPORT
     * Part 9).
     *
     * <p>ANCHOR-L2-176 (NEW-1): bound (b) -- "before every use" -- only
     * holds when the copy is flushed into the phi's OWN block, where it
     * materializes the result for the reads below it. A copy flushed into a
     * predecessor is an EDGE copy: every in-block read of the phi result
     * there reads the previous visit's value (the join dominates such a
     * block, otherwise the read would not be a legal SSA use), so the copy
     * has to follow the LAST such read instead. Bound (a) still applies.
     * Witness: {@code Probes#postIncrLoop_aii}'s latch computed
     * {@code l2_3 = l2_2 + 1} then read {@code a[l2_2]} for {@code a[i++]};
     * the back-edge copy {@code l2_2 = l2_3} flushed at the FIRST use of
     * {@code l2_2} (quad 4, between the increment and the load) handed the
     * load the incremented index, so a 5-element array threw AIOOBE
     * "index 5" and {@code 10,20,30,40,1} summed as 0x5a instead of 0x3c.
     * Handler-entry copies ({@code finallyThrowsLong}) and source-in-block
     * copies ({@code nestedCatchLong}, {@code AbstractDeviceManager#rename})
     * flush into the join itself, so they keep the L2-159/L2-162 rule.
     */
    private void flushCopy(IRBasicBlock<T> b, IRBasicBlock<T> join, AssignQuad<T> q) {
        final List<Quad<T>> quads = b.getQuads();
        final Variable<T> lhs = q.getLHS();
        final boolean edgeCopy = (b != join);
        int firstUse = -1;
        int lastUse = -1;
        for (int i = 0; i < quads.size(); i += 1) {
            final Quad<T> u = quads.get(i);
            if (u == q || u.isDeadCode()) {
                continue;
            }
            if (readsVersion(u, lhs)) {
                if (firstUse < 0) {
                    firstUse = i;
                }
                lastUse = i;
                if (!edgeCopy) {
                    break;
                }
            }
        }
        if (firstUse < 0) {
            b.add(q);
            return;
        }
        int after = 0;
        final Operand<T>[] refs = q.getReferencedOps();
        if (refs != null) {
            for (int i = 0; i < refs.length; i += 1) {
                if (!(refs[i] instanceof Variable)) {
                    continue;
                }
                for (int j = 0; j < quads.size(); j += 1) {
                    if (quads.get(j) != q && !quads.get(j).isDeadCode()
                        && quads.get(j).getDefinedOp() == refs[i]) {
                        if (j + 1 > after) {
                            after = j + 1;
                        }
                        break;
                    }
                }
            }
        }
        if (edgeCopy) {
            // ANCHOR-L2-176: never in front of an in-block read, and never
            // past the terminator (a copy there would not execute on the
            // edge; a branch reading lhs pins it just before the branch).
            after = Math.max(after, lastUse + 1);
            for (int i = 0; i < quads.size(); i += 1) {
                if (IRBasicBlock.isTerminator(quads.get(i))) {
                    if (after > i) {
                        after = i;
                    }
                    break;
                }
            }
        }
        // ANCHOR-L2-162: (a) wins the conflict with (b) -- see the javadoc.
        b.insertQuadAt(after, q);
    }

    /**
     * True if {@code u} reads exactly this SSA version (identity, not
     * slot: two versions of one slot are different values).
     */
    private boolean readsVersion(Quad<T> u, Variable<T> v) {
        final Operand<T>[] refs = u.getReferencedOps();
        if (refs == null) {
            return false;
        }
        for (int i = 0; i < refs.length; i += 1) {
            if (refs[i] == v) {
                return true;
            }
        }
        return false;
    }

    /**
     * Record a (lhs,rhs) copy for flush dedup. Returns false for an exact
     * repeat in the same block (caller marks it dead).
     */
    private boolean noteCopy(
        java.util.HashMap<Variable<T>, java.util.HashSet<Variable<T>>> seen,
        AssignQuad<T> q) {
        Variable<T> lhs = q.getLHS();
        Operand<T>[] refs = q.getReferencedOps();
        Variable<T> rhs = (refs != null && refs.length > 0 && refs[0] instanceof Variable)
            ? (Variable<T>) refs[0] : null;
        java.util.HashSet<Variable<T>> set = seen.get(lhs);
        if (set == null) {
            set = new java.util.HashSet<Variable<T>>();
            seen.put(lhs, set);
        }
        if (rhs != null && !set.add(rhs)) {
            return false;
        }
        return true;
    }

    /**
     * Usable edges for an ambiguous phi source (def block is not a free
     * predecessor of the join), in predecessor order: unclaimed predecessors
     * the def normally dominates or normally reaches without passing through
     * the join, with outside-loop values restricted to entry edges and
     * loop-carried values to back edges (see {@code deconstructPhiList}).
     *
     * ANCHOR-L2-127: availability is NORMAL-FLOW only (exceptional edges
     * ignored). A value defined mid-try is not available on the handler
     * edge even though the handler is (exceptionally) dominated by and
     * reachable from the try; counting exceptional edges made in-try
     * values doubly routable, and leftover order then swapped resume-phi
     * copies whenever the handler predecessor came first (guest: HashMap
     * test_keySet resume phi l2_3 got pre-try null on the normal edge and
     * the in-try keySet on the handler edge -> NPE on s.add).
     */
    private List<IRBasicBlock<T>> routeCandidates(IRBasicBlock<T> join,
                                                  List<IRBasicBlock<T>> preds,
                                                  java.util.HashSet<IRBasicBlock<T>> claimed,
                                                  IRBasicBlock<T> defBlock,
                                                  Variable<T> version) {
        List<IRBasicBlock<T>> out = new ArrayList<IRBasicBlock<T>>();
        if (preds == null || preds.isEmpty()) {
            return out;
        }
        final boolean inLoop;
        if (defBlock == null || defBlock == join) {
            inLoop = true;
        } else {
            inLoop = blockReachesNormal(defBlock, join, null)
                && blockReachesNormal(join, defBlock, null);
        }
        // Internal preds are reachable back from the join (back edges);
        // the rest are entry edges.
        final java.util.HashSet<IRBasicBlock<T>> hflow = handlerFlowSet();
        for (IRBasicBlock<T> p : preds) {
            if (p == null || p == join || claimed.contains(p)) {
                continue;
            }
            final boolean internal = blockReachesNormal(join, p, null);
            if (inLoop == internal
                && isUsableEdge(join, p, hflow, defBlock, version)) {
                // ANCHOR-L2-213 (G5/P15 guard): must never be accepted on the
                // strength of the full-edge over-approximation alone.
                if (p15FullOnly(join, p, defBlock)) {
                    p15RouteBad++;
                    if (p15RouteBad <= 40) {
                        System.out.println("P15ROUTEBAD joinPC="
                            + join.getStartPC() + " predPC=" + p.getStartPC());
                    }
                }
                out.add(p);
            }
        }
        return out;
    }

    /**
     * ANCHOR-L2-136: the tagged edge for an ambiguous phi source, when it is
     * still free and usable. Tags are the predecessor each source arrived
     * from (ANCHOR-L2-131); placing the copy on its own edge keeps every
     * predecessor covered, which the routing heuristic below does not
     * guarantee. Returns null when the tag is absent, claimed, the join
     * itself, or unusable for this def (same normal-flow / handler-flow
     * rule as {@link #routeCandidates}).
     */
    private IRBasicBlock<T> taggedUsableEdge(IRBasicBlock<T> join,
                                             List<IRBasicBlock<T>> preds,
                                             java.util.HashSet<IRBasicBlock<T>> claimed,
                                             IRBasicBlock<T> tag,
                                             IRBasicBlock<T> defBlock,
                                             Variable<T> version) {
        if (tag == null || tag == join || !preds.contains(tag)
            || claimed.contains(tag)) {
            return null;
        }
        final boolean inLoop;
        if (defBlock == null || defBlock == join) {
            inLoop = true;
        } else {
            inLoop = blockReachesNormal(defBlock, join, null)
                && blockReachesNormal(join, defBlock, null);
        }
        final boolean internal = blockReachesNormal(join, tag, null);
        if (inLoop != internal && !blockDominates(defBlock, tag)) {
            return null;
        }
        // ANCHOR-L2-258: a nested inner-loop entry can be on the OUTER loop's
        // back edge while the source is defined outside the inner loop. The
        // reachability classes then disagree, but the tag is the exact edge
        // and the def dominates it, so its reset copy is valid there. Using
        // the fallback def block instead emits the reset only once, leaving
        // the inner index at -1 on every later outer iteration. The normal
        // handler/always-executed checks below still apply.
        // ANCHOR-L2-213 (G5/P15 guard): the acceptance above must come from
        // normal flow, not from the full-edge over-approximation, which used
        // to accept tags reachable from the join only through exceptional
        // dispatch (7 in the core corpus).
        if (p15FullOnly(join, tag, defBlock)) {
            p15TagBad++;
            if (p15TagBad <= 40) {
                System.out.println("P15TAGBAD joinPC=" + join.getStartPC()
                    + " tagPC=" + tag.getStartPC());
            }
        }
        final java.util.HashSet<IRBasicBlock<T>> hflow = handlerFlowSet();
        return isUsableEdge(join, tag, hflow, defBlock, version) ? tag : null;
    }

    /**
     * ANCHOR-L2-127: single-edge usability for an ambiguous phi source.
     * A normal-flow predecessor carries the def when the def normally
     * dominates it or normally reaches it without passing the join. A
     * handler-flow predecessor (handler entry, or only reachable through
     * one) carries only try-external defs: on the exceptional edge locals
     * hold whatever was stored before the throw, which the SSA models as
     * the pre-try version (see popHandlerVersions); an in-try def is the
     * normal edge's value and must never route here, however the leftover
     * order interleaves (guest: HashMap test_keySet resume phi l2_3).
     */
    private boolean isUsableEdge(IRBasicBlock<T> join, IRBasicBlock<T> p,
                                 java.util.HashSet<IRBasicBlock<T>> hflow,
                                 IRBasicBlock<T> defBlock,
                                 Variable<T> version) {
        if (defBlock == null) {
            return true;
        }
        if (hflow.contains(p)) {
            IRBasicBlock<T> h = nearestHandlerDominator(p);
            if (h == null) {
                return false;
            }
            List<IRBasicBlock<T>> epreds = h.getPredecessors();
            // ANCHOR-L2-148: a def preceding every call-like quad in
            // defBlock DID execute on the exceptional edge (L2-139), so
            // it stays usable on handler flow (witness: handlerAlwaysExec
            // entry edge carrying the always-executed in-try def).
            if (epreds == null || !epreds.contains(defBlock)
                || !isDefUnwrittenOnExceptionalEdge(version, defBlock)) {
                return true;
            }
            return false;
        }
        return blockDominatesNormal(defBlock, p)
            || blockReachesNormal(defBlock, p, join);
    }

    /**
     * ANCHOR-L2-127: blocks whose every normal path comes through a
     * handler entry (the entries themselves, plus blocks reachable only
     * via them, e.g. a handler's fallthrough into the resume). Edges into
     * such blocks are exceptional flow for phi-copy routing.
     */
    private java.util.HashSet<IRBasicBlock<T>> handlerFlowSet() {
        final java.util.HashSet<IRBasicBlock<T>> set =
            new java.util.HashSet<IRBasicBlock<T>>();
        for (IRBasicBlock<T> b : bblocks) {
            if (b.isStartOfExceptionHandler()) {
                set.add(b);
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (IRBasicBlock<T> b : bblocks) {
                if (set.contains(b)) {
                    continue;
                }
                List<IRBasicBlock<T>> preds = b.getPredecessors();
                if (preds == null || preds.isEmpty()) {
                    continue;
                }
                boolean all = true;
                for (IRBasicBlock<T> p : preds) {
                    if (p == null || !set.contains(p)) {
                        all = false;
                        break;
                    }
                }
                if (all) {
                    set.add(b);
                    changed = true;
                }
            }
        }
        return set;
    }

    /**
     * ANCHOR-L2-127: nearest handler entry on the full idominator chain
     * of {@code b} (itself first), or null when normally reachable.
     */
    private IRBasicBlock<T> nearestHandlerDominator(IRBasicBlock<T> b) {
        IRBasicBlock<T> cur = b;
        while (cur != null) {
            if (cur.isStartOfExceptionHandler()) {
                return cur;
            }
            cur = cur.getIDominator();
        }
        return null;
    }

    /**
     * ANCHOR-L2-127: normal-flow domination (exceptional edges ignored).
     * A handler entry has no normal predecessors, so only it dominates
     * itself; any other block is normally dominated by {@code a} when
     * {@code a == b} or every predecessor is. Single-pass DFS with an
     * in-progress-true guard is exact here: any false instance has a
     * simple (cycle-free) a-avoiding witness path, which the search
     * explores completely since only cyclic descents hit the guard.
     */
    private boolean blockDominatesNormal(IRBasicBlock<T> a, IRBasicBlock<T> b) {
        return blockDominatesNormal(a, b,
            new java.util.HashSet<IRBasicBlock<T>>());
    }

    private boolean blockDominatesNormal(IRBasicBlock<T> a,
                                         IRBasicBlock<T> b,
                                         java.util.HashSet<IRBasicBlock<T>> busy) {
        if (a == null || b == null) {
            return false;
        }
        if (a == b) {
            return true;
        }
        if (b.isStartOfExceptionHandler()) {
            return false;
        }
        if (!busy.add(b)) {
            return true;
        }
        final List<IRBasicBlock<T>> preds = b.getPredecessors();
        if (preds == null || preds.isEmpty()) {
            return false;
        }
        for (IRBasicBlock<T> p : preds) {
            if (!blockDominatesNormal(a, p, busy)) {
                return false;
            }
        }
        return true;
    }

    /**
     * ANCHOR-L2-127: normal-flow reachability (never steps into a handler
     * entry; exceptional dispatch is not a value-carrying edge for phi
     * copies, which materialize as code in normal blocks). Otherwise a
     * mirror of {@link #blockReaches}.
     */
    private boolean blockReachesNormal(IRBasicBlock<T> from, IRBasicBlock<T> to,
                                       IRBasicBlock<T> avoid) {
        if (from == null || to == null) {
            return false;
        }
        if (from == to) {
            return true;
        }
        java.util.ArrayList<IRBasicBlock<T>> stack =
            new java.util.ArrayList<IRBasicBlock<T>>();
        java.util.HashSet<IRBasicBlock<T>> seen =
            new java.util.HashSet<IRBasicBlock<T>>();
        stack.add(from);
        seen.add(from);
        while (!stack.isEmpty()) {
            IRBasicBlock<T> b = stack.remove(stack.size() - 1);
            List<IRBasicBlock<T>> succs = b.getSuccessors();
            if (succs == null) {
                continue;
            }
            for (IRBasicBlock<T> s : succs) {
                if (s == null || s == avoid || !seen.add(s)) {
                    continue;
                }
                if (s == to) {
                    return true;
                }
                if (s.isStartOfExceptionHandler()) {
                    continue;
                }
                stack.add(s);
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-255 (SCCP-lite, first slice): fold conditional branches whose
     * condition is a compile-time constant into an unconditional branch (or
     * into a plain fall-through), then delete the blocks that are no longer
     * reachable. Must run BEFORE {@link #fixupAddresses()} so the dense quad
     * addresses the range analysis consumes are renumbered AFTER the dead
     * blocks are gone (the guard-elision map would otherwise point at the
     * wrong quads).
     *
     * <p>Runs after deSSA, so there are no phi sources to repair: unreachable
     * blocks only contain plain quads. Any variable defined in a dead block
     * and used in a live one would be undefined on the live path, which a
     * correct input method cannot contain (SSA dominance), so dropping the
     * dead blocks cannot strand a use.
     *
     * <p>Exception-handler entry blocks are always kept (conservative: a
     * handler is reachable through the exception edge even when its try body
     * became unreachable, and the exception tables still reference it).
     */
    public void foldConstantBranchesAndSweepUnreachable() {
        // ANCHOR-L2-259: getAssignQuad() remembers only the LAST definition.
        // After deSSA a phi target has one copy per predecessor, so following
        // that pointer proves something about one edge, not about every use.
        // Count live definitions before folding any branch; every variable in
        // a constant chain must have exactly one, as in foldConstantCompares.
        final Map<Variable<T>, Integer> defCounts =
            new IdentityHashMap<Variable<T>, Integer>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Object q0 : b.getQuads()) {
                final Quad<T> q = (Quad<T>) q0;
                if (q.isDeadCode() || !(q instanceof AssignQuad)) {
                    continue;
                }
                final Variable<T> lhs = ((AssignQuad<T>) q).getLHS();
                final Integer n = defCounts.get(lhs);
                defCounts.put(lhs, Integer.valueOf(n == null ? 1 : n + 1));
            }
        }
        for (IRBasicBlock<T> b : bblocks) {
            final java.util.List<Quad<T>> quads = b.getQuads();
            for (int i = 0; i < quads.size(); i++) {
                final Quad<T> q = quads.get(i);
                if (!(q instanceof ConditionalBranchQuad)) {
                    continue;
                }
                final ConditionalBranchQuad<T> cb = (ConditionalBranchQuad<T>) q;
                final Boolean value = evalBranch(cb, defCounts);
                if (value == null) {
                    continue;
                }
                if (value.booleanValue()) {
                    // Constant-true: replace with an explicit goto the target.
                    final UnconditionalBranchQuad<T> nb = new UnconditionalBranchQuad<T>(
                        q.getAddress(), b, cb.getTargetBlock().getStartPC());
                    quads.set(i, nb);
                    b.getSuccessors().clear();
                    b.getSuccessors().add(cb.getTargetBlock());
                } else {
                    // Constant-false: the branch can never be taken, so drop it
                    // and keep only the fall-through edge. Execution then falls
                    // through to the next block in bblocks order, exactly as it
                    // would have done had the condition evaluated to false.
                    q.setDeadCode(true);
                    final IRBasicBlock<T> ft = fallThroughBlock(b);
                    b.getSuccessors().clear();
                    if (ft != null) {
                        b.getSuccessors().add(ft);
                    }
                }
            }
        }
        sweepUnreachableBlocks();
    }

    /** The block immediately following {@code b} in {@code bblocks} order. */
    private IRBasicBlock<T> fallThroughBlock(IRBasicBlock<T> b) {
        for (int i = 0; i < bblocks.length - 1; i++) {
            if (bblocks[i] == b) {
                return bblocks[i + 1];
            }
        }
        return null;
    }

    /** Delete blocks that cannot be reached from {@link #startBlock}. */
    private void sweepUnreachableBlocks() {
        final java.util.HashSet<IRBasicBlock<T>> reachable =
            new java.util.HashSet<IRBasicBlock<T>>();
        final java.util.ArrayDeque<IRBasicBlock<T>> work =
            new java.util.ArrayDeque<IRBasicBlock<T>>();
        work.add(startBlock);
        for (IRBasicBlock<T> b : bblocks) {
            if (b.isStartOfExceptionHandler()) {
                work.add(b);
            }
        }
        while (!work.isEmpty()) {
            final IRBasicBlock<T> b = work.removeFirst();
            if (!reachable.add(b)) {
                continue;
            }
            work.addAll(b.getSuccessors());
        }
        int n = 0;
        for (IRBasicBlock<T> b : bblocks) {
            if (reachable.contains(b)) {
                n++;
            }
        }
        if (n == bblocks.length) {
            return;
        }
        final IRBasicBlock<T>[] kept = (IRBasicBlock<T>[]) new IRBasicBlock[n];
        int i = 0;
        for (IRBasicBlock<T> b : bblocks) {
            if (reachable.contains(b)) {
                kept[i++] = b;
            }
        }
        this.bblocks = kept;
    }

    /**
     * Evaluate a conditional branch if and only if its condition is provably
     * constant, returning TRUE/FALSE, or null when it is not provable.
     * Int comparisons need both sides constant; reference comparisons are only
     * folded for the provably-null / provably-non-null cases and for two
     * identical constants.
     */
    private Boolean evalBranch(ConditionalBranchQuad<T> cb,
        Map<Variable<T>, Integer> defCounts) {
        final BranchCondition cond = cb.getCondition();
        final Operand<T>[] refs = cb.getReferencedOps();
        if (refs == null || refs.length == 0) {
            return null;
        }
        if (cond.isBinary()) {
            if (cond == BranchCondition.IF_ACMPEQ || cond == BranchCondition.IF_ACMPNE) {
                final Boolean n1 = constRefIsNull(refs[0], defCounts);
                final Boolean n2 = constRefIsNull(refs[1], defCounts);
                if (n1 == null || n2 == null) {
                    return null;
                }
                if (n1.booleanValue() && n2.booleanValue()) {
                    return Boolean.valueOf(cond == BranchCondition.IF_ACMPEQ);
                }
                if (n1.booleanValue() != n2.booleanValue()) {
                    return Boolean.valueOf(cond == BranchCondition.IF_ACMPNE);
                }
                // Both non-null: only equal if the constants are identical.
                if (refs[0] instanceof Constant && refs[1] instanceof Constant
                    && refs[0].equals(refs[1])) {
                    return Boolean.valueOf(cond == BranchCondition.IF_ACMPEQ);
                }
                return null;
            }
            final Integer a = constInt(refs[0], defCounts);
            final Integer b = constInt(refs[1], defCounts);
            if (a == null || b == null) {
                return null;
            }
            final int x = a.intValue();
            final int y = b.intValue();
            switch (cond) {
                case IF_ICMPEQ: return Boolean.valueOf(x == y);
                case IF_ICMPNE: return Boolean.valueOf(x != y);
                case IF_ICMPLT: return Boolean.valueOf(x < y);
                case IF_ICMPGE: return Boolean.valueOf(x >= y);
                case IF_ICMPGT: return Boolean.valueOf(x > y);
                case IF_ICMPLE: return Boolean.valueOf(x <= y);
                case IF_ICMPULT: return Boolean.valueOf((x & 0xFFFFFFFFL) < (y & 0xFFFFFFFFL));
                case IF_ICMPULE: return Boolean.valueOf((x & 0xFFFFFFFFL) <= (y & 0xFFFFFFFFL));
                case IF_ICMPUGT: return Boolean.valueOf((x & 0xFFFFFFFFL) > (y & 0xFFFFFFFFL));
                case IF_ICMPUGE: return Boolean.valueOf((x & 0xFFFFFFFFL) >= (y & 0xFFFFFFFFL));
                default: return null;
            }
        } else {
            if (cond == BranchCondition.IFNULL) {
                return constRefIsNull(refs[0], defCounts);
            }
            if (cond == BranchCondition.IFNONNULL) {
                final Boolean n = constRefIsNull(refs[0], defCounts);
                return n == null ? null : Boolean.valueOf(!n.booleanValue());
            }
            final Integer a = constInt(refs[0], defCounts);
            if (a == null) {
                return null;
            }
            final int x = a.intValue();
            switch (cond) {
                case IFEQ: return Boolean.valueOf(x == 0);
                case IFNE: return Boolean.valueOf(x != 0);
                case IFLT: return Boolean.valueOf(x < 0);
                case IFGE: return Boolean.valueOf(x >= 0);
                case IFGT: return Boolean.valueOf(x > 0);
                case IFLE: return Boolean.valueOf(x <= 0);
                default: return null;
            }
        }
    }

    /**
     * The integer value of an operand if it is an {@link IntConstant} or a
     * variable whose definition is (a short copy chain ending in) one.
     */
    private Integer constInt(Operand<T> op, Map<Variable<T>, Integer> defCounts) {
        if (op instanceof IntConstant) {
            return Integer.valueOf(((IntConstant<T>) op).getValue());
        }
        if (!(op instanceof Variable)) {
            return null;
        }
        Variable<T> v = (Variable<T>) op;
        for (int depth = 0; depth < 8; depth++) {
            final Integer n = defCounts.get(v);
            if (n == null || n.intValue() != 1) {
                return null;
            }
            final Quad<T> a = v.getAssignQuad();
            if (a == null || a.isDeadCode()) {
                return null;
            }
            if (a instanceof ConstantRefAssignQuad) {
                final Operand<T> rhs = ((ConstantRefAssignQuad<T>) a).getRHS();
                if (rhs instanceof IntConstant) {
                    return Integer.valueOf(((IntConstant<T>) rhs).getValue());
                }
                return null;
            }
            if (a instanceof VariableRefAssignQuad) {
                final Operand<T> rhs = ((VariableRefAssignQuad<T>) a).getRHS();
                if (rhs instanceof Variable) {
                    v = (Variable<T>) rhs;
                    continue;
                }
            }
            return null;
        }
        return null;
    }

    /**
     * TRUE if the operand is provably a null reference, FALSE if it is
     * provably non-null, null when unknown. A null reference is an
     * {@code IntConstant(0)} (the aconst_null shape); any other constant is a
     * non-null reference.
     */
    private Boolean constRefIsNull(Operand<T> op,
        Map<Variable<T>, Integer> defCounts) {
        if (op instanceof IntConstant) {
            return Boolean.valueOf(((IntConstant<T>) op).getValue() == 0);
        }
        if (op instanceof Constant) {
            return Boolean.FALSE;
        }
        if (!(op instanceof Variable)) {
            return null;
        }
        Variable<T> v = (Variable<T>) op;
        for (int depth = 0; depth < 8; depth++) {
            final Integer n = defCounts.get(v);
            if (n == null || n.intValue() != 1) {
                return null;
            }
            final Quad<T> a = v.getAssignQuad();
            if (a == null || a.isDeadCode()) {
                return null;
            }
            if (a instanceof ConstantRefAssignQuad) {
                final Operand<T> rhs = ((ConstantRefAssignQuad<T>) a).getRHS();
                if (rhs instanceof IntConstant) {
                    return Boolean.valueOf(((IntConstant<T>) rhs).getValue() == 0);
                }
                if (rhs instanceof Constant) {
                    return Boolean.FALSE;
                }
                return null;
            }
            if (a instanceof VariableRefAssignQuad) {
                final Operand<T> rhs = ((VariableRefAssignQuad<T>) a).getRHS();
                if (rhs instanceof Variable) {
                    v = (Variable<T>) rhs;
                    continue;
                }
            }
            return null;
        }
        return null;
    }

    /**
     * ANCHOR-L2-257 (cross-block copy coalescing): for a copy quad
     * {@code x = y} in block B, replace every use of x with y and mark the
     * copy dead, but only when all of these hold:
     * <ul>
     *   <li>y has exactly one live definition, in a different block that
     *       dominates B;</li>
     *   <li>x has exactly one live definition (this copy);</li>
     *   <li>B dominates every use of x, with same-block uses after the copy.</li>
     * </ul>
     * These conditions make the substitution a rename of one SSA value, not
     * a rewrite of unrelated values on paths that did not execute the copy.
     * Methods with exception handlers or subroutines are deliberately left
     * untouched: their exceptional/resume edges need the dedicated always-
     * executed-def reasoning in deSSA, which plain block dominance does not
     * express.
     *
     * <p>The substitution is only a variable rename; the copy's traffic
     * disappears when the dead quad is collected by removeUnusedVars, and the
     * deSSA phi-copy traffic it feeds shrinks with it (E1's residual bucket).
     */
    public void coalesceCrossBlockCopies() {
        boolean hasVariableCopy = false;
        for (IRBasicBlock<T> b : bblocks) {
            if (b.isStartOfExceptionHandler()) {
                return;
            }
            for (Object q0 : b.getQuads()) {
                final Quad<T> q = (Quad<T>) q0;
                if (q instanceof RetQuad || q instanceof JsrQuad) {
                    return;
                }
                if (!hasVariableCopy && !q.isDeadCode()
                    && q instanceof VariableRefAssignQuad
                    && ((VariableRefAssignQuad<T>) q).getRHS() instanceof Variable) {
                    hasVariableCopy = true;
                }
            }
        }
        if (!hasVariableCopy) {
            return;
        }

        // Index once instead of rescanning the whole CFG for every copy.
        // A null definition value means zero or multiple live definitions.
        final Map<Variable<T>, AssignQuad<T>> defs =
            new HashMap<Variable<T>, AssignQuad<T>>();
        final Map<Variable<T>, List<Quad<T>>> uses =
            new HashMap<Variable<T>, List<Quad<T>>>();
        for (IRBasicBlock<T> b : bblocks) {
            for (Object q0 : b.getQuads()) {
                final Quad<T> q = (Quad<T>) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                final Operand<T> def = q.getDefinedOp();
                if (def instanceof Variable) {
                    final Variable<T> v = (Variable<T>) def;
                    if (defs.containsKey(v)) {
                        defs.put(v, null);
                    } else {
                        defs.put(v, q instanceof AssignQuad
                            ? (AssignQuad<T>) q : null);
                    }
                }
                final Operand<T>[] refs = q.getReferencedOps();
                if (refs != null) {
                    for (int i = 0; i < refs.length; i++) {
                        if (refs[i] instanceof Variable) {
                            addUse(uses, (Variable<T>) refs[i], q);
                        }
                    }
                }
            }
        }

        for (IRBasicBlock<T> b : bblocks) {
            for (Object q0 : b.getQuads()) {
                final Quad<T> q = (Quad<T>) q0;
                if (!(q instanceof VariableRefAssignQuad) || q.isDeadCode()) {
                    continue;
                }
                final VariableRefAssignQuad<T> vq = (VariableRefAssignQuad<T>) q;
                final Operand<T> rhs = vq.getRHS();
                if (!(rhs instanceof Variable)) {
                    continue;
                }
                final Variable<T> src = (Variable<T>) rhs;
                final Variable<T> dst = vq.getLHS();
                if (src.equals(dst) || defs.get(dst) != vq) {
                    continue;
                }
                final AssignQuad<T> srcDef = defs.get(src);
                if (srcDef == null || srcDef.getBasicBlock() == b
                    || !dominates(srcDef.getBasicBlock(), b)
                    || !usesDominatedByCopy(dst, vq, uses.get(dst))) {
                    continue;
                }
                replaceUses(dst, src, uses);
                vq.setDeadCode(true);
                defs.put(dst, null);
            }
        }
    }

    /**
     * Add q to v's use index. Consecutive duplicates (a quad referencing v
     * more than once) are suppressed in O(1). A later copy-chain redirect may
     * append an already indexed quad out of order; that harmless duplicate is
     * preferable to a quadratic contains() scan on widely used variables.
     */
    private void addUse(Map<Variable<T>, List<Quad<T>>> uses,
        Variable<T> v, Quad<T> q) {
        List<Quad<T>> list = uses.get(v);
        if (list == null) {
            list = new ArrayList<Quad<T>>();
            uses.put(v, list);
        }
        if (list.isEmpty() || list.get(list.size() - 1) != q) {
            list.add(q);
        }
    }

    /** True when every live use of {@code v} is dominated by {@code copy}. */
    private boolean usesDominatedByCopy(Variable<T> v,
        VariableRefAssignQuad<T> copy, List<Quad<T>> useQuads) {
        if (useQuads == null) {
            return false;
        }
        final IRBasicBlock<T> copyBlock = copy.getBasicBlock();
        boolean found = false;
        for (Quad<T> q : useQuads) {
            if (q.isDeadCode()) {
                continue;
            }
            final Operand<T>[] refs = q.getReferencedOps();
            if (refs == null) {
                continue;
            }
            for (int i = 0; i < refs.length; i++) {
                if (v.equals(refs[i])) {
                    if (q.getBasicBlock() == copyBlock) {
                        if (!afterInBlock(copy, q)) {
                            return false;
                        }
                    } else if (!dominates(copyBlock, q.getBasicBlock())) {
                        return false;
                    }
                    found = true;
                    break;
                }
            }
        }
        return found;
    }

    /** True when {@code use} follows {@code def} in their shared block. */
    private boolean afterInBlock(Quad<T> def, Quad<T> use) {
        boolean afterDef = false;
        for (Object q0 : def.getBasicBlock().getQuads()) {
            if (q0 == def) {
                afterDef = true;
            } else if (q0 == use) {
                return afterDef;
            }
        }
        return false;
    }

    /** Replace every live use of {@code from} with {@code to}. */
    private void replaceUses(Variable<T> from, Variable<T> to,
        Map<Variable<T>, List<Quad<T>>> uses) {
        final List<Quad<T>> fromUses = uses.get(from);
        if (fromUses == null) {
            return;
        }
        for (Quad<T> q : fromUses) {
            if (q.isDeadCode()) {
                continue;
            }
            final Operand<T>[] refs = q.getReferencedOps();
            if (refs == null) {
                continue;
            }
            boolean changed = false;
            for (int i = 0; i < refs.length; i++) {
                if (from.equals(refs[i])) {
                    refs[i] = to;
                    changed = true;
                }
            }
            if (changed) {
                // A later copy in a chain may use this quad as its source.
                addUse(uses, to, q);
            }
        }
    }

    /** True when {@code d} is {@code b} or an immediate-dominator ancestor of it. */
    private boolean dominates(IRBasicBlock<T> d, IRBasicBlock<T> b) {
        IRBasicBlock<T> cur = b;
        while (cur != null) {
            if (cur == d) {
                return true;
            }
            cur = cur.getIDominator();
        }
        return false;
    }

    public void fixupAddresses() {
        int address = 0;
        bcQuadAddresses = new IdentityHashMap<Quad<T>, Integer>();
        for (IRBasicBlock<T> b : bblocks) {
            b.setStartPC(address);
            for (Quad<T> q : b.getQuads()) {
                bcQuadAddresses.put(q, Integer.valueOf(q.getAddress()));
                q.setAddress(address);
                if (!q.isDeadCode()) {
                    address += 1;
                }
            }
            b.setEndPC(address);
        }
    }

    /**
     * @return pre-fixup bytecode address per quad (104), or null if
     * {@code fixupAddresses} has not run
     */
    public Map<Quad<T>, Integer> getBcQuadAddresses() {
        return bcQuadAddresses;
    }

    private void placePhiFunctions() {
        final java.util.IdentityHashMap<Variable<T>, Boolean> hasPhi =
            new java.util.IdentityHashMap<Variable<T>, Boolean>();
        final java.util.ArrayList<Variable<T>> work =
            new java.util.ArrayList<Variable<T>>();
        final java.util.IdentityHashMap<Variable<T>, Boolean> queued =
            new java.util.IdentityHashMap<Variable<T>, Boolean>();

        // Cytron et al.: seed the iterated-DF worklist with the method's
        // concrete definitions. A phi inserted by the pass becomes a def and
        // is processed in turn until the closure reaches a fixed point.
        for (IRBasicBlock<T> b : bblocks) {
            List<Operand> defs = b.getDefList();
            if (defs == null) {
                continue;
            }
            for (int i = 0; i < defs.size(); i++) {
                Operand def = defs.get(i);
                if (!(def instanceof Variable)) {
                    continue;
                }
                Variable<T> variable = (Variable<T>) def;
                if (queued.containsKey(variable)) {
                    continue;
                }
                queued.put(variable, Boolean.TRUE);
                work.add(variable);
            }
        }

        for (int wi = 0; wi < work.size(); wi++) {
            Variable<T> def = work.get(wi);
            List<IRBasicBlock<T>> frontier =
                def.getAssignQuad().getBasicBlock().getDominanceFrontier();
            for (int fi = 0; fi < frontier.size(); fi++) {
                IRBasicBlock<T> dfb = frontier.get(fi);
                // ANCHOR-L2-128: a handler entry resets its operand stack
                // (the VM pushes the thrown object at the first stack slot;
                // the handler builds its own stack above). No stack slot
                // reaches a handler entry through exceptional edges; locals
                // still merge through the handler-entry restore and resume
                // phis.
                if (dfb.isStartOfExceptionHandler()
                    && def.getIndex() >= dfb.getStackOffset()) {
                    continue;
                }
                // ANCHOR-L2-237: a shifted (callee-domain) definition may
                // only merge inside the grafted run. Callee variables are
                // never read by caller quads, so a phi for one at a caller
                // join would be born dead -- and cannot even be built: a
                // caller block's variables array does not reach the shifted
                // index (newPhiVariable clones from it).
                if (def.getIndex() >= inlinedVarBase
                    && !dfb.isInlinedBody()) {
                    continue;
                }
                Variable<T> phiVariable =
                    newPhiVariable(dfb, def.getIndex(), hasPhi);
                if (phiVariable == null) {
                    continue;
                }
                dfb.add(new PhiAssignQuad<T>(dfb.getStartPC(), dfb, phiVariable));
                if (!queued.containsKey(phiVariable)) {
                    queued.put(phiVariable, Boolean.TRUE);
                    work.add(phiVariable);
                }
            }
        }
    }

    /**
     * Returns a fresh phi result when this block does not already have one for
     * the same bytecode slot. Phi clones all compare equal by slot and SSA
     * value, so equality/identity maps cannot be used for this lookup.
     */
    private Variable<T> newPhiVariable(IRBasicBlock<T> block, int index,
        java.util.IdentityHashMap<Variable<T>, Boolean> hasPhi) {
        List<Quad<T>> quads = block.getQuads();
        for (int i = 0; i < quads.size(); i++) {
            Quad<T> q = quads.get(i);
            if (!(q instanceof PhiAssignQuad)
                || q.getDefinedOp() == null
                || !(((Variable) q.getDefinedOp()).getIndex() == index)) {
                continue;
            }
            hasPhi.put((Variable<T>) q.getDefinedOp(), Boolean.TRUE);
            return null;
        }

        Variable<T> phiVariable =
            (Variable<T>) block.getVariables()[index].clone();
        phiVariable.setSSAValue(0);
        phiVariable.setAssignQuad(null);
        hasPhi.put(phiVariable, Boolean.TRUE);
        return phiVariable;
    }

    /**
     * ANCHOR-L2-238: iterative dominator-tree rename walk.
     *
     * <p>This used to recurse once per DOMINATOR-TREE depth on the caller's
     * thread stack. The dominator tree of a 1000+-block method (census:
     * GenericX86CodeGenerator.generateBinaryOP 1810 blocks, Thinlet.paint
     * 1750) is that deep in the worst case, and every guest thread stack is
     * only {@code VmThread.DEFAULT_STACK_SLOTS} = 64KB on 32-bit: observed
     * 2026-10-09 booting the L2/L2 all-plugins image, a caught
     * StackOverflowError whose trace showed renameVariables all the way
     * down, immediately followed by {@code Fatal stack overflow ... Real
     * panic: int_die_halt!} -- the same panic shape as the recursive
     * computePostOrder (also ANCHOR-L2-238), one pipeline stage later.
     * Host-side census and AOT builds never see it because the host JVM
     * stack is an order of magnitude larger.
     *
     * <p>The explicit stack below keeps the original order EXACTLY: frame
     * state 0 runs the original entry code (handler-entry restore,
     * doRenameVariables, rewritePhiParams on every successor, then -- for
     * the root only -- descends into the orphan blocks first); state 1
     * walks {@code getDominatedBlocks()} in list order, one child at a
     * time; state 2 runs the original exit code ({@code popVariables} then
     * the handlerPopped push-back). The shared {@code renumberArray} slot
     * stacks are therefore mutated in the same order as under the
     * recursion, child list included.
     *
     * @param block the dominator-tree root to start from
     */
    private void renameVariables(IRBasicBlock<T> block) {
        final java.util.ArrayList<RenameFrame> work =
            new java.util.ArrayList<RenameFrame>();
        work.add(new RenameFrame(block));
        while (!work.isEmpty()) {
            final RenameFrame frame = work.get(work.size() - 1);
            if (!frame.entered) {
                frame.entered = true;
                frame.handlerPopped = enterRenameVariables(frame.block);
                // ANCHOR-L2-193: the entry edge into a first-block loop
                // header is a real block now (insertEntryPreheader), so its
                // phi sources are bound by the successor loop below exactly
                // like every other predecessor's.
                doRenameVariables(frame.block);
                for (IRBasicBlock<T> s : frame.block.getSuccessors()) {
                    // ANCHOR-L2-131: pass the predecessor (the block being
                    // renamed) so each source is tagged with the edge it
                    // arrived on.
                    rewritePhiParams(s, frame.block);
                }
                if (frame.block == startBlock) {
                    // Orphans (no idom) are fully renamed BEFORE the
                    // dominated children, exactly as in the recursive form,
                    // and in bblocks order: the list is pushed reversed so
                    // LIFO pops it forward, and the state-1 children cursor
                    // only starts once this frame is resumed, i.e. after
                    // every orphan subtree has completed.
                    final java.util.ArrayList<IRBasicBlock<T>> orphans =
                        new java.util.ArrayList<IRBasicBlock<T>>();
                    for (IRBasicBlock<T> b : bblocks) {
                        if (b.getIDominator() == null && b != startBlock) {
                            orphans.add(b);
                        }
                    }
                    for (int i = orphans.size() - 1; i >= 0; i--) {
                        work.add(new RenameFrame(orphans.get(i)));
                    }
                }
            } else if (frame.dominatedIndex < frame.block.getDominatedBlocks()
                .size()) {
                final IRBasicBlock<T> child = frame.block.getDominatedBlocks()
                    .get(frame.dominatedIndex++);
                if (child != frame.block) {
                    work.add(new RenameFrame(child));
                }
            } else {
                work.remove(work.size() - 1);
                popVariables(frame.block);
                if (frame.handlerPopped != null) {
                    // ANCHOR-L2-129: restore the saved pre-try versions AFTER
                    // the handler's own defs are popped (was: before the
                    // recursion).
                    // The old order pushed the pre-try versions ON TOP of the
                    // handler's defs, so popVariables removed the restored
                    // entries and the handler's def versions leaked onto the
                    // slot stacks; any sibling scope renamed later (second
                    // catch block reading a shared local) bound the leaked
                    // version and read a never-written home at runtime
                    // (0/null via prologue zeroing).
                    for (int k = frame.handlerPopped.size() - 1; k >= 0; k--) {
                        getStack(frame.handlerPopped.get(k)).push(
                            frame.handlerPopped.get(k));
                    }
                }
            }
        }
    }

    /** One frame of the iterative rename walk; see renameVariables. */
    private final class RenameFrame {
        final IRBasicBlock<T> block;
        java.util.ArrayList<Variable<T>> handlerPopped;
        boolean entered;
        int dominatedIndex;

        RenameFrame(IRBasicBlock<T> block) {
            this.block = block;
        }
    }

    /**
     * ANCHOR-L2-125: handler-entry local restore. On the exceptional
     * edge into a handler, JVM locals hold their PRE-try values (the
     * in-try astore never executed when the throwing call fired), but
     * the SSA stack here reflects the normal path. Versions defined
     * inside the try (def block is an exceptional pred of this handler)
     * would be read after the handler from homes that are never written
     * on that path (prolog-zeroed -> NULL; guest: b6 = b6.append(...) in
     * try, always throws, post-catch append read NULL receiver ->
     * monitorEnter NPE -> unwind monitorExit(null) NPE -> SOE in trace
     * alloc -> panic). Pop those versions now; the handler body then
     * renames against the pre-try tops, and the popped versions are
     * pushed back AFTER popVariables (ANCHOR-L2-129) so sibling scopes
     * renamed later see the pre-try values, not the handler's defs.
     *
     * @param block the handler-entry block being entered
     * @return the popped pre-try versions to restore after the rename, or
     *         null when the block is not a handler entry
     */
    private java.util.ArrayList<Variable<T>> enterRenameVariables(
        IRBasicBlock<T> block) {
        java.util.ArrayList<Variable<T>> handlerPopped = null;
        if (block.isStartOfExceptionHandler()) {
            handlerPopped = new java.util.ArrayList<Variable<T>>();
            popHandlerVersions(block, handlerPopped);
            // ANCHOR-L2-128: the exception slot's SSA value at handler entry
            // is the VM-pushed thrown object, not any pre-try stack state.
            // Push a fresh ExceptionArgument so the handler's first read
            // (the astore of the catch variable) binds to the exception, and
            // pop it after the rename so the normal-path renames keep the
            // pre-handler stack. (Guest: Class.reflect#getCons
            // catch(Throwable) returned the phi-merged flag/ctor value
            // instead of the caught NoSuchMethodException.)
            final int excSlot = block.getStackOffset();
            // ANCHOR-L2-168: the snapshot does NOT depend on the exception
            // slot having an SSA stack. Report #5/#11: gating the pre-try
            // snapshot on renumberArray[excSlot] != null means a handler
            // whose exception slot has no stack yet silently gets NO
            // snapshot, and every handler-entry phi then falls back to a
            // source from inside the handler -- the self-referential copy
            // Wave C was about. Snapshot whenever the block is a handler
            // entry and the slot index is in range; the exception PUSH below
            // still needs a stack.
            if (excSlot >= 0 && excSlot < renumberArray.length) {
                // ANCHOR-L2-159 (Wave C): snapshot the pre-try tops of
                // every slot NOW (after popHandlerVersions, before the
                // exception is pushed and before the handler's own
                // definitions). A handler-entry phi's EXCEPTIONAL-edge
                // source must be one of these: the handler sees the
                // locals as of the try entry (the same approximation
                // popHandlerVersions restores for the handler body's
                // reads). Without it the only source left is whatever
                // the handler itself computes, and the deconstructed
                // copy reads the handler's own store-back (guest:
                // finallyThrowsLong `l1_4 = l1_5` feeding the lload).
                if (handlerEntryTops == null) {
                    handlerEntryTops = new java.util.HashMap<IRBasicBlock<T>,
                        Variable<T>[]>();
                }
                Variable<T>[] tops = new Variable[renumberArray.length];
                for (int i = 0; i < renumberArray.length; i += 1) {
                    if (renumberArray[i] != null) {
                        tops[i] = renumberArray[i].peek();
                    }
                }
                handlerEntryTops.put(block, tops);
            }
            if (excSlot < renumberArray.length && renumberArray[excSlot] != null) {
                // Push ONCE and never pop: the exception behaves like the
                // method arguments (version at the bottom of the slot's SSA
                // stack, invisible once real versions stack above). A
                // balanced pop is WRONG here: the handler's own pushes
                // (made during doRenameVariables, e.g. the
                // new java.io.IOException in ProcessBuilder#start) sit on
                // top, and they MUST stay - they are the SSA state flowing
                // into the handler-dominated continuation blocks (the
                // athrow there reads the freshly built object, not the
                // exception; popVariables' strict per-def balance would
                // also underflow).
                renumberArray[excSlot].push(
                    new ExceptionArgument(Operand.REFERENCE, excSlot));
            }
        }
        return handlerPopped;
    }

    /**
     * ANCHOR-L2-125: pop the versions whose def block is an exceptional
     * predecessor of this handler entry (locals only; the defs execute
     * after the potentially-throwing call, so on the exceptional edge they
     * are unwritten). Called BEFORE the block's rename so the handler's own
     * uses see the pre-try versions, and the popped versions are pushed
     * back by the caller after the rename (the resume phi sources read the
     * stack before the push-back). The reaching version (stack top per
     * slot) and the pre-try version (stack top after the pops) are recorded.
     */
    private void popHandlerVersions(IRBasicBlock<T> block,
        java.util.ArrayList<Variable<T>> popped) {
        final List<IRBasicBlock<T>> preds = block.getPredecessors();
        if (preds == null || preds.isEmpty()) {
            return;
        }
        final java.util.HashSet<IRBasicBlock<T>> exPreds =
            new java.util.HashSet<IRBasicBlock<T>>(preds);
        final int nLocalSlots = block.getStackOffset();
        for (int i = 0; i < nLocalSlots; i++) {
            SSAStack<T> st = renumberArray[i];
            if (st == null) {
                continue;
            }
            int cnt = 0;
            Variable<T> peeked;
            while ((peeked = st.peek()) != null) {
                AssignQuad<T> aq = peeked.getAssignQuad();
                IRBasicBlock<T> defBlock =
                    (aq != null) ? aq.getBasicBlock() : null;
                if (defBlock == null || !exPreds.contains(defBlock)) {
                    break;
                }
                // ANCHOR-L2-139: only pop a def that is UNWRITTEN on the
                // exceptional edge, i.e. a call-like (potentially-throwing)
                // instruction could have fired before it in the def block.
                // A def that precedes every call-like quad in its block
                // always executes (guest: nestedCatchLong(-3) inner try
                // `acc = acc + n` is a plain add before the throw, so the
                // inner catch must see -3, not the pre-try 0). The old
                // implementation popped every def in the block, which
                // discarded always-executed versions and bound the handler
                // read to the pre-try value -> 99 instead of 96.
                if (!isDefUnwrittenOnExceptionalEdge(peeked, defBlock)) {
                    break;
                }
                // ANCHOR-L2-216 (G8/P18 instrumentation): count, do not
                // change what is popped.
                p18CheckInterBlock(peeked, defBlock, exPreds, block, i);
                popped.add(st.pop());
                cnt++;
            }
        }
    }

    /**
     * ANCHOR-L2-216 (G8/P18 instrumentation): does the def being popped sit
     * in a block that dominates a DIFFERENT exceptional predecessor of this
     * handler, AND no merge phi covers the slot? Basic blocks have no
     * internal control flow, so a def in a block that dominates the block
     * which threw must have executed before that throw -- yet
     * {@link #isDefUnwrittenOnExceptionalEdge} only ever looks inside
     * {@code defBlock} and answers from there, so the handler would be
     * handed the pre-try value for a local that was actually written.
     * placeInterBlockHandlerPhis places the phi that makes this unreachable;
     * the counter is the guard that it did. Count-only: the pop itself is
     * left exactly as it was.
     */
    private void p18CheckInterBlock(Variable<T> var, IRBasicBlock<T> defBlock,
        java.util.HashSet<IRBasicBlock<T>> exPreds, IRBasicBlock<T> handler,
        int slot) {
        if (hasPhiFor(handler, slot)) {
            return;
        }
        for (Object t0 : exPreds) {
            IRBasicBlock<T> t = (IRBasicBlock<T>) t0;
            if (t == defBlock || !blockDominates(defBlock, t)) {
                continue;
            }
            p18InterBlock++;
            if (p18InterBlock == 1) {
                p18First = "handlerPC=" + handler.getStartPC() + " slot="
                    + slot + " defPC=" + defBlock.getStartPC() + " throwPC="
                    + t.getStartPC();
                System.out.println("P18INTERBLOCK " + p18First);
            }
            return;
        }
    }

    /**
     * ANCHOR-L2-139: is {@code var}'s def unwritten on the exceptional edge
     * out of {@code defBlock}? A def executes iff no exception fired before
     * it, and an exception can only fire at a call-like (potentially-throwing)
     * instruction. So the def is unwritten iff some call-like quad at an
     * address <= the def's address lives in {@code defBlock}. A def that
     * precedes every call-like quad in its block always executes and must be
     * kept on the stack for the handler to read.
     */
    private boolean isDefUnwrittenOnExceptionalEdge(Variable<T> var,
                                                     IRBasicBlock<T> defBlock) {
        AssignQuad<T> aq = var.getAssignQuad();
        if (aq == null) {
            return false;
        }
        final int defAddr = aq.getAddress();
        for (Object q0 : defBlock.getQuads()) {
            Quad<T> q = (Quad<T>) q0;
            if (q.isDeadCode()) {
                continue;
            }
            if (q.getAddress() > defAddr) {
                continue;
            }
            if (isCallLike(q)) {
                return true;
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-217 (G9/P19): THE call-like predicate. It answers one
     * question -- can this quad fail to complete normally (it calls out, or
     * it traps) -- and four call sites used to answer it from four hand
     * kept-in-step lists: the always-executed reasoning in
     * {@link #isDefUnwrittenOnExceptionalEdge}, the allocator's
     * {@code X86Level2Compiler.forcedSpills}, the DCE keep-list in
     * {@link #removeUnusedVars}, and the census/test mirrors. P6 (L2-147)
     * is what that arrangement costs: the IR copy missed LDIV/LREM, so a
     * def after a divide was deemed always-executed and the handler/resume
     * phi read a never-written home (witness: divInTry handler returning
     * in-try s7_3).
     *
     * <p>Census lint CALLNOTCALLLIKE is the structural backstop for this
     * list and is gated: it asks the EMISSION whether it calls out, without
     * consulting any list, so a quad that starts calling out without being
     * added here fails the gate instead of silently corrupting.
     *
     * @param q quad to classify
     * @return true if {@code q} may not complete normally
     */
    public static boolean isCallLike(Quad q) {
        return q instanceof CallQuad || q instanceof CallAssignQuad
            || q instanceof MonitorenterQuad || q instanceof MonitorexitQuad
            || q instanceof JsrQuad || q instanceof ThrowQuad
            || q instanceof NewAssignQuad || q instanceof NewObjectArrayAssignQuad
            || q instanceof NewPrimitiveArrayAssignQuad
            || q instanceof NewMultiArrayAssignQuad
            || q instanceof ArrayAssignQuad || q instanceof ArrayStoreQuad
            // ANCHOR-L2-217 (G9/P19): P5 put ArrayLengthAssignQuad in the
            // DCE keep-list only, so this list never saw it. Its address is
            // the def's own address and isDefUnwrittenOnExceptionalEdge
            // scans q.getAddress() <= defAddr, so membership alone decides
            // whether the handler is handed the pre-try version of the local
            // or the in-try one the NPE never produced. Witness lenInTry:
            // pre-fix the catch read ESI (the unwritten arr.length result,
            // caller garbage); post-fix it returns the pre-try 0.
            || q instanceof ArrayLengthAssignQuad
            // ANCHOR-L2-164: quads that CALL OUT without being calls -- a
            // class literal (getClassForVmType) and the interface/array
            // checkcast helper. Once a second copy in X86Level2Compiler had
            // to be kept in step with this one; ANCHOR-L2-217 removed it.
            || q instanceof ConstantClassAssignQuad
            || q instanceof CheckcastQuad
            // ANCHOR-L2-204 (G11/M2): a reference putfield/putstatic may
            // call the GC write-barrier helper, and it can also throw, so it
            // is not always-executed either.
            || q instanceof RefStoreQuad
            || q instanceof StaticRefStoreQuad
            // ANCHOR-L2-218 (G12/M5): a FIELD LOAD. getfield throws NPE on
            // a null receiver and getstatic runs class initialization
            // (ExceptionInInitializerError), so a zero-use field load is
            // still live for that effect -- and it is also call-like for the
            // always-executed reasoning above. Pre-fix the DCE keep-list
            // (which is this list since ANCHOR-L2-217) killed the def and
            // left the handler unreachable: deadGetField(null) returned 1
            // instead of -1 and the emitted text jumped straight from bci_0
            // to the return-1 block with no getfield at all. The same entry
            // is what puts the quad into forcedSpills -- and getstatic's
            // class-init is a real call, 6,395 live sites in the core
            // census before this entry.
            || q instanceof RefAssignQuad
            || q instanceof StaticRefAssignQuad
            // ANCHOR-L2-218: instanceof TESTS a type that may not be
            // initialized yet, and instanceOfClass writes the class-init
            // call for it (GenericX86CodeGenerator:6217) -- so the emission
            // calls out and the test can throw ExceptionInInitializerError.
            // Measured 78 live sites in the core census before this entry;
            // the emission-based lint could not see them until it stopped
            // ending the block at the first helper label (see L2Census).
            || q instanceof InstanceofAssignQuad
            // ANCHOR-L2-147: LDIV/LREM and IDIV/IREM trap. Without this a
            // def after a divide was deemed always-executed and
            // handler/resume phis read a never-written home (witness:
            // divInTry handler returning in-try s7_3). The allocator sees
            // the same list now: a trapping divide can transfer control to
            // a handler in the same frame, and nothing preserves the pooled
            // caller-saved registers across the unwind.
            || isThrowingBinary(q);
    }

    /**
     * OPT-14 (ANCHOR-L2-249): true when {@code q} is in
     * {@link #isCallLike} purely because it can TRAP -- not because its
     * emission actively calls out. For a trapping quad a lost register
     * only matters when the trap unwinds to a same-frame handler and
     * processing continues in this frame reading the old value, which the
     * forcedSpills entry-span rule (rule c) protects; the shipped members:
     * <ul>
     * <li>{@code RefAssignQuad} -- a direct load that faults like L1A
     * (ANCHOR-L2-075, no explicit null check and no helper call),</li>
     * <li>{@code IDIV}/{@code IREM} -- instruction-level trap, no call.
     * {@code LDIV}/{@code LREM} are NOT members: their emission calls
     * {@code MathSupport.ldiv}/{@code lrem}, which clobbers every pooled
     * caller-saved register (ANCHOR-L2-253).</li>
     * </ul>
     * DELIBERATELY NOT members, with the measured boot evidence:
     * <ul>
     * <li>{@code ArrayAssignQuad}/{@code ArrayStoreQuad}/
     * {@code ArrayLengthAssignQuad} -- relaxing their spans crashes or
     * hangs the pure-L2 boot (measured 2026-10-31: arrays-only trap-only
     * panics in VmSystem.initialize with a null element at
     * IRBasicBlockFinder.createBasicBlocks qb_44; loads-only hangs after
     * plugin load; getfield+binaries boots). Their load/store cubes
     * clobber pooled registers in shapes the legacy blanket span was
     * masking (values lived on stack, so the scratch use was invisible).
     * Revisit only with an emitter-level audit of every array cube's
     * scratch registers against isRegisterFreeAt/isRegisterLiveAt.</li>
     * <li>{@code StaticRefAssignQuad} -- the cinit stub is pusha/popa
     * bracketed on the host probes, but at boot scale every getstatic is
     * a first access through the compile-request entry point; kept a real
     * call (conservatism costs little: getstatics inside hot loops are
     * rare).</li>
     * </ul>
     * {@code instanceof}/{@code checkcast}/{@code ConstantClass} helpers
     * and the ref-store write barriers call out with no measured
     * preservation bracket, so they stay real calls here.
     * <p/>
     * Census lint CALLNOTCALLLIKE gates this list structurally; a
     * trap-only quad whose emission really calls (or vice versa) fails
     * the gate instead of silently corrupting.
     */
    public static boolean isTrapOnly(Quad q) {
        // REFERENCE array stores keep the legacy span forcing: the
        // post-store write barrier (GenericX86CodeGenerator.writeArrayBarrier,
        // emitted when the heap manager provides one) clobbers EAX/EDX/EBX
        // and makes a real call, both invisible to the quad-based
        // callAddrs scan -- ANCHOR-L2-204's discipline for putfield/
        // putstatic applies to array stores too.
        if (q instanceof ArrayStoreQuad) {
            return ((ArrayStoreQuad) q).getType() != Operand.REFERENCE;
        }
        // Primitive array loads/stores and array.length are hardware traps
        // with no call. Measured boot-safe under the entry-span rule (c).
        if (q instanceof ArrayAssignQuad || q instanceof ArrayLengthAssignQuad) {
            return true;
        }
        if (q instanceof RefAssignQuad) {
            return true;
        }
        if (q instanceof BinaryQuad) {
            final BinaryOperation op = ((BinaryQuad) q).getOperation();
            // ANCHOR-L2-253: only the INTEGER divides are hardware traps.
            // LDIV/LREM emit a real CALL to the shared Java helpers
            // (GenericX86CodeGenerator generateBinaryOP: MathSupport.ldiv/
            // lrem), so their normal edge clobbers EBX/ESI/ECX just like a
            // call quad. Classifying them as trap-only let forcedSpills
            // leave spanning values in pooled registers: guest
            // SCSICDROMDriver.read kept `blockLength` in ESI across the
            // LDIV call (`call [edi+1560]`), ldiv clobbered it, and the
            // following `idiv esi` (nrBlocks = length / blockLength) threw
            // "ArithmeticException: Division by zero at address ...".
            return op == BinaryOperation.IDIV || op == BinaryOperation.IREM;
        }
        return false;
    }

    /**
     * OPT-14 (ANCHOR-L2-249): the clobbering subset of {@link #isCallLike}
     * -- quads whose emissions really transfer control out of the frame
     * without a register-preservation bracket. Used by the allocator's
     * forced-spill rule; DCE and the always-executed reasoning keep
     * consulting {@link #isCallLike}.
     */
    public static boolean isRealCall(Quad q) {
        return isCallLike(q) && !isTrapOnly(q);
    }

    /**
     * ANCHOR-L2-125: place merge phis at the fallthrough successor (resume)
     * of every handler entry, for local slots defined in the covered blocks.
     * The dominance frontier misses these merges for single-block tries
     * (the try block strictly dominates the resume through both the goto and
     * the handler edge), yet the exceptional edge carries the PRE-try local
     * values while the normal edge carries the in-try ones, so the resume
     * reads one unwritten home on one of the paths (guest: b6 = b6.append(...)
     * in try, always throws, post-catch append read NULL receiver ->
     * monitorEnter NPE -> unwind monitorExit(null) NPE -> SOE in trace alloc
     * -> panic). The phi sources are filled by rewritePhiParams during the
     * rename: the normal edge contributes the in-try version, the handler
     * edge contributes the pre-try version (popHandlerVersions). Slots that
     * already have a frontier phi are skipped; slots with no pre-try version
     * yield a dead phi (rewritePhiParams) and keep the pre-existing behavior.
     */
    private void placeHandlerPhis() {
        for (IRBasicBlock<T> h : bblocks) {
            if (!h.isStartOfExceptionHandler()) {
                continue;
            }
            List<IRBasicBlock<T>> succs = h.getSuccessors();
            if (succs == null || succs.size() != 1) {
                continue;
            }
            IRBasicBlock<T> resume = succs.get(0);
            List<IRBasicBlock<T>> preds = h.getPredecessors();
            if (preds == null || preds.isEmpty()) {
                continue;
            }
            final int nLocalSlots = h.getStackOffset();
            for (IRBasicBlock<T> b : preds) {
                List<Operand> defs = b.getDefList();
                if (defs == null) {
                    continue;
                }
                for (Operand def : defs) {
                    if (!(def instanceof Variable)) {
                        continue;
                    }
                    int slot = ((Variable) def).getIndex();
                    if (slot >= nLocalSlots) {
                        continue;
                    }
                    if (hasPhiFor(resume, slot)) {
                        continue;
                    }
                    resume.add(new PhiAssignQuad<T>(resume, slot));
                }
            }
        }
    }

    /**
     * ANCHOR-L2-216 (G8/P18): merge at a handler entry for a local whose
     * standard dominance-frontier phi was never placed. The frontier misses
     * exactly this shape: the def sits in an exceptional predecessor P that
     * DOMINATES the handler (so P is the only reaching def and no phi is
     * needed by the ordinary rule), while the def is still possibly unwritten
     * on P's own exception edge -- a call-like quad at or before the def in
     * P may have thrown first. The edges therefore disagree: P's edge
     * carries the pre-try value, and the edge from any other exceptional
     * predecessor T that P dominates (control can only reach T after the def
     * ran) carries the in-try one. Without a phi the handler body reads a
     * single reaching def and is wrong on one of them: `interBlockDef`
     * compiled to `INEG 0` in the catch, returning 0 instead of -twice(a).
     * Placed before the rename, alongside placeHandlerPhis, so every
     * predecessor can still fill its source (throwTops on the exceptional
     * edges, ANCHOR-L2-188).
     */
    private void placeInterBlockHandlerPhis() {
        for (IRBasicBlock<T> h : bblocks) {
            if (!h.isStartOfExceptionHandler()) {
                continue;
            }
            final List<IRBasicBlock<T>> preds = h.getPredecessors();
            if (preds == null || preds.isEmpty()) {
                continue;
            }
            final java.util.HashSet<IRBasicBlock<T>> exPreds =
                new java.util.HashSet<IRBasicBlock<T>>(preds);
            final int nLocalSlots = h.getStackOffset();
            for (IRBasicBlock<T> p : preds) {
                final List defs = p.getDefList();
                if (defs == null) {
                    continue;
                }
                for (Object d0 : defs) {
                    if (!(d0 instanceof Variable)) {
                        continue;
                    }
                    final Variable<T> v = (Variable<T>) d0;
                    final int slot = v.getIndex();
                    if (slot < 0 || slot >= nLocalSlots) {
                        continue;
                    }
                    if (hasPhiFor(h, slot)) {
                        continue;
                    }
                    final AssignQuad<T> aq = v.getAssignQuad();
                    if (aq == null || aq.getBasicBlock() != p) {
                        continue;
                    }
                    if (!isDefUnwrittenOnExceptionalEdge(v, p)) {
                        continue;
                    }
                    if (!p18DefExecutedOnOtherEdge(p, exPreds)) {
                        continue;
                    }
                    h.add(new PhiAssignQuad<T>(h, slot));
                }
            }
        }
    }

    /**
     * ANCHOR-L2-216 (G8/P18): true when some OTHER exceptional predecessor
     * of the handler is dominated by {@code p}. Basic blocks have no
     * internal control flow, so reaching that block means every quad of
     * {@code p} ran -- including the def this is about.
     */
    private boolean p18DefExecutedOnOtherEdge(IRBasicBlock<T> p,
        java.util.HashSet<IRBasicBlock<T>> exPreds) {
        for (Object t0 : exPreds) {
            final IRBasicBlock<T> t = (IRBasicBlock<T>) t0;
            if (t != p && blockDominates(p, t)) {
                return true;
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-125: true when a live phi for the given local slot already
     * exists in the block.
     *
     * <p>ANCHOR-L2-217 (G9/P19): this used to stop at the first non-phi,
     * which is correct only while every phi is physically prepended, while
     * the other half of the same question ({@link #newPhiVariable}) has
     * always scanned the whole list. The two disagreed by construction and
     * were held together by the prepend convention alone: a phi that ever
     * lands after a quad makes this return false and the caller insert a
     * SECOND phi for the same slot -- two defs of one slot in one block.
     * Full scan now: never adds a duplicate, whatever the layout.
     * Package-visible for L2PipelineTest#testHasPhiForScansPastNonPhi.
     */
    boolean hasPhiFor(IRBasicBlock<T> block, int slot) {
        List<Quad<T>> quads = block.getQuads();
        for (Quad<T> q : quads) {
            if (!(q instanceof PhiAssignQuad)) {
                continue;
            }
            if (!q.isDeadCode() && q.getDefinedOp() != null
                && ((Variable) q.getDefinedOp()).getIndex() == slot) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param block
     */
    private void doRenameVariables(IRBasicBlock<T> block) {
        for (Quad<T> q : block.getQuads()) {
            // ANCHOR-L2-188 (B1): snapshot the slot tops BEFORE the throwing
            // quad is renamed (a throwing quad defines nothing itself, so
            // this is the state the handler sees on that edge). First throw
            // wins; see the field comment for why a throw point and not the
            // block end.
            if (!q.isDeadCode() && isCallLike(q)) {
                snapshotThrowTops(block);
            }
            // ANCHOR-L2-130: phi sources are FINAL SSA versions (appended by
            // rewritePhiParams per predecessor as each predecessor finishes
            // renaming). Re-applying the stack-top rewrite to them would
            // corrupt SSA (both sources of a diamond's phi would become the
            // pre-diamond version). Skip phis in the refs loop below
            // explicitly; their LHS rename (the AssignQuad branch) still
            // runs. Historically this only worked because
            // PhiAssignQuad.getReferencedOps() returns a fresh toArray copy
            // (the refs[i] = peek write landed in the throwaway array) - a
            // serendipity, not an invariant. All phi sources share the phi's
            // slot (rewritePhiParams reads the phi LHS's stack), so the
            // skipped vars[] write was always immediately overwritten by the
            // phi's own LHS rename; skipping it is a no-op.
            if (!(q instanceof PhiAssignQuad)) {
                Operand<T>[] refs = q.getReferencedOps();
                if (refs != null) {
                    int n = refs.length;
                    for (int i = 0; i < n; i += 1) {
                        SSAStack<T> st = getStack(refs[i]);
                        if (st != null) {
                            Variable[] vars = block.getVariables();
                            Variable<T> peek = st.peek();
                            // ANCHOR-L2-110: an empty stack means no reaching def
                            // on this path (dead/unreachable use). Storing the
                            // null would poison the quad and NPE a later doPass2;
                            // leave the pre-SSA variable instead.
                            if (peek == null) {
                                continue;
                            }
                            vars[((Variable) refs[i]).getIndex()] = peek;
                            refs[i] = peek;
                        }
                    }
                }
            }
            if (q instanceof AssignQuad) {
                AssignQuad<T> aq = (AssignQuad<T>) q;
                SSAStack<T> st = getStack(aq.getLHS());
                Variable var = aq.getLHS();
                Variable[] vars = block.getVariables();
                Variable<T> nvar = st.getNewVariable();
                nvar.setType(var.getType());
                vars[var.getIndex()] = nvar;
                aq.setLHS(nvar);
            }
        }
        if (block.isStartOfExceptionHandler()) {
            // ANCHOR-L2-128: the exception slot binds to the fresh
            // ExceptionArgument pushed by renameVariables before this
            // rename (the VM pushes the thrown object at the first stack
            // slot at handler dispatch). No per-quad patch is needed: the
            // SSA stack peek resolves handler reads of that slot to the
            // exception, and the exception-slot phi is not placed anymore
            // (placePhiFunctions). Phis keep their per-edge sources; the
            // ExceptionArgument is only valid at handler entry.
        }
    }

    /**
     * @param succ the successor whose leading phis are filled
     * @param pred the predecessor being renamed (tags each source with the
     *        edge it arrived on, ANCHOR-L2-131)
     */
    private void snapshotThrowTops(IRBasicBlock<T> block) {
        final List<IRBasicBlock<T>> succs = block.getSuccessors();
        if (succs == null || renumberArray == null) {
            return;
        }
        for (IRBasicBlock<T> h : succs) {
            if (h == null || !h.isStartOfExceptionHandler()) {
                continue;
            }
            java.util.HashMap<IRBasicBlock<T>, Variable<T>[]> perPred =
                (throwTops == null) ? null : throwTops.get(block);
            if (perPred != null && perPred.get(h) != null) {
                continue;   // first throwing quad already recorded
            }
            final int n = renumberArray.length;
            Variable<T>[] tops = new Variable[n];
            boolean any = false;
            for (int i = 0; i < n; i += 1) {
                if (renumberArray[i] != null) {
                    tops[i] = renumberArray[i].peek();
                    if (tops[i] != null) {
                        any = true;
                    }
                }
            }
            if (!any) {
                continue;
            }
            if (throwTops == null) {
                throwTops = new java.util.IdentityHashMap<IRBasicBlock<T>,
                    java.util.HashMap<IRBasicBlock<T>, Variable<T>[]>>();
            }
            perPred = throwTops.get(block);
            if (perPred == null) {
                perPred = new java.util.HashMap<IRBasicBlock<T>,
                    Variable<T>[]>();
                throwTops.put(block, perPred);
            }
            perPred.put(h, tops);
        }
    }

    private void rewritePhiParams(IRBasicBlock<T> succ, IRBasicBlock<T> pred) {
        if (succ == null) {
            return;
        }
        for (Quad<T> q : succ.getQuads()) {
            if (!(q instanceof PhiAssignQuad)) {
                break;
            }
            PhiAssignQuad<T> aq = (PhiAssignQuad<T>) q;
            if (aq.isDeadCode()) {
                continue;
            }
            SSAStack<T> st = getStack(aq.getLHS());
            Variable<T> var = st.peek();
            // ANCHOR-L2-188 (B1): the exceptional edge from a real
            // predecessor (not the handler's self-edge) takes the version
            // live at that predecessor's throw, not the end-of-block
            // version st.peek() gives. End-of-block versions are defined
            // AFTER the throwing instruction, so their homes are never
            // written on the dispatch, and -- because the phi then never
            // references the pre-throw store -- constant propagation folds
            // and DCE deletes the store the handler is supposed to read
            // (guest: b1HandlerPhi `x = 7` before the idiv vanished).
            if (pred != succ && succ.isStartOfExceptionHandler()
                && throwTops != null) {
                java.util.HashMap<IRBasicBlock<T>, Variable<T>[]> perPred =
                    throwTops.get(pred);
                if (perPred != null) {
                    Variable<T>[] tops = perPred.get(succ);
                    if (tops != null) {
                        final int idx = aq.getLHS().getIndex();
                        if (idx >= 0 && idx < tops.length
                            && tops[idx] != null) {
                            var = tops[idx];
                        }
                    }
                }
            }
            // ANCHOR-L2-159 (Wave C): a handler-entry phi rewritten from
            // the handler's OWN edge (the exceptional dispatch is modeled
            // as a self-tagged source) would take a version the handler
            // body computes -- the finally reading back its own store-back.
            // The exceptional path's value is the pre-try top, snapshotted
            // at handler entry.
            if (var != null && succ.isStartOfExceptionHandler()
                && var.getIndex() < renumberArray.length) {
                final AssignQuad<T> varDef = var.getAssignQuad();
                if (varDef != null && varDef.getBasicBlock() == succ
                    && handlerEntryTops != null) {
                    final Variable<T>[] tops = handlerEntryTops.get(succ);
                    if (tops != null && tops[var.getIndex()] != null) {
                        var = tops[var.getIndex()];
                    }
                }
            }
            if (var == null) {
                // Pure SSA placement admits joins whose incoming edge has no
                // reaching definition. Keep that fact explicit until de-SSA.
                var = new UndefinedVariable<T>(aq.getLHS().getType(),
                    aq.getLHS().getIndex());
            }
            aq.getPhiOperand().addSource(var, pred);
        }
    }

    /**
     * @param block
     */
    private void popVariables(IRBasicBlock<T> block) {
        for (Quad<T> q : block.getQuads()) {
            if (q instanceof AssignQuad) {
                AssignQuad<T> aq = (AssignQuad<T>) q;
                SSAStack<T> st = getStack(aq.getLHS());
                st.pop();
            }
        }
    }

    /**
     * @param operand
     * @return
     */
    private SSAStack<T> getStack(Operand<T> operand) {
        if (operand instanceof Variable) {
            return getStack((Variable<T>) operand);
        }
        return null;
    }

    private SSAStack<T> getStack(Variable<T> var) {
        int index = var.getIndex();
        SSAStack<T> st = renumberArray[index];
        if (st == null) {
            st = new SSAStack<T>(var);
            renumberArray[index] = st;
        }
        return st;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (IRBasicBlock<T> bb : this) {
            sb.append(bb.toString());
            sb.append(":\n  predecessors:");
            final List<IRBasicBlock<T>> pred = bb.getPredecessors();
            for (IRBasicBlock<T> aPred : pred) {
                sb.append("\n    ");
                sb.append(aPred.toString());
            }
            sb.append("\n  successors:");
            for (IRBasicBlock<T> succ : bb.getSuccessors()) {
                sb.append("\n    ");
                sb.append(succ);
            }
            sb.append("\n  idom: ");
            sb.append(bb.getIDominator());
            sb.append("\n  DF:");
            for (IRBasicBlock<T> dfb : bb.getDominanceFrontier()) {
                sb.append(' ');
                sb.append(dfb);
            }
            sb.append("\n\n");
        }
        return sb.toString();
    }
}
