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
 
package org.jnode.vm.x86.compiler.l2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.jnode.assembler.Label;
import org.jnode.assembler.NativeStream;
import org.jnode.assembler.ObjectResolver;
import org.jnode.assembler.x86.X86Assembler;
import org.jnode.assembler.x86.X86BinaryAssembler;
import org.jnode.vm.bytecode.BytecodeParser;
import org.jnode.vm.bytecode.BytecodeVisitorSupport;
import org.jnode.vm.classmgr.VmByteCode;
import org.jnode.vm.classmgr.VmInterpretedExceptionHandler;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.compiler.CompiledMethod;
import org.jnode.vm.compiler.CompilerBytecodeVisitor;
import org.jnode.vm.compiler.CompilerFlags;
import org.jnode.vm.compiler.EntryPoints;
import org.jnode.vm.compiler.GCMapIterator;
import org.jnode.vm.compiler.ir.CodeGenerator;
import org.jnode.vm.compiler.ir.IRRangeAnalysis;
import org.jnode.vm.compiler.ir.Constant;
import org.jnode.vm.compiler.ir.IRBasicBlock;
import org.jnode.vm.compiler.ir.IRControlFlowGraph;
import org.jnode.vm.compiler.ir.IRGenerator;
import org.jnode.vm.compiler.ir.IntConstant;
import org.jnode.vm.compiler.ir.LinearScanAllocator;
import org.jnode.vm.compiler.ir.LiveRange;
import org.jnode.vm.compiler.ir.MethodArgument;
import org.jnode.vm.compiler.ir.MethodInliner;
import org.jnode.vm.compiler.ir.Operand;
import org.jnode.vm.compiler.ir.StackLocation;
import org.jnode.vm.compiler.ir.Variable;
import org.jnode.vm.compiler.ir.quad.AssignQuad;
import org.jnode.vm.compiler.ir.quad.BinaryQuad;
import org.jnode.vm.compiler.ir.quad.ConditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.ConstantRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.Quad;
import org.jnode.vm.compiler.ir.quad.VariableRefAssignQuad;
import org.jnode.vm.facade.TypeSizeInfo;
import org.jnode.vm.scheduler.VmProcessor;
import org.jnode.vm.x86.X86CpuID;
import org.jnode.vm.x86.compiler.AbstractX86Compiler;
import org.jnode.vm.x86.compiler.X86CompilerHelper;

import static org.jnode.vm.x86.compiler.X86CompilerConstants.L2_COMPILER_MAGIC;

/**
 * User: lsantha
 * Date: 8/31/14 8:33 PM
 */
public class X86Level2Compiler extends AbstractX86Compiler {

    public static boolean canCompile(VmMethod method) {
        try {
            // The per-opcode gate (L2ByteCodeSupportChecker) was retired once
            // the backend covered all bytecodes: this parse only rejects
            // malformed bytecode now. Shapes that cannot occur in loadable
            // classes fail loud in translation instead.
            BytecodeParser.parse(method.getBytecode(), new BytecodeVisitorSupport() {
            });
            return true;
        } catch (Exception x) {
            //ignore
        }
        return false;
    }

    /**
     * Compile the given method during runtime.
     *
     * @param method
     * @param resolver
     * @param level    Optimization level
     * @param os       The native stream, can be null
     */
    public void compileRuntime(VmMethod method, ObjectResolver resolver,
                               int level, NativeStream os) {
        if (method.isNative()) {
            throw new IllegalArgumentException("Cannot compile native methods");
        }
        if (method.isAbstract() || canCompile(method)) {
            super.compileRuntime(method, resolver, level, os);
        }
    }

    /**
     * Create a native stream for the current architecture.
     *
     * @param resolver
     * @return NativeStream
     */
    public NativeStream createNativeStream(ObjectResolver resolver) {
        X86CpuID cpuid = (X86CpuID) VmProcessor.current().getCPUID();
        X86BinaryAssembler os = new X86BinaryAssembler(cpuid, getMode(), 0);
        os.setResolver(resolver);
        return os;
    }

    public static LiveRange<?>[] getLiveRanges(List<Variable<?>> liveVariables) {
        Collection<Variable<?>> lv = liveVariables;
        LiveRange<?>[] liveRanges = new LiveRange[lv.size()];
        int i = 0;
        for (Variable<?> var : lv) {
            LiveRange<?> range = new LiveRange(var);
            liveRanges[i++] = range;
        }
        return liveRanges;
    }

    public static LinearScanAllocator allocate(LiveRange[] liveRanges, Set<LiveRange> forcedSpills) {
        LinearScanAllocator lsa = new LinearScanAllocator(liveRanges, forcedSpills);
        lsa.allocate();
        return lsa;
    }

    public static void generateCode(CodeGenerator cg, IRControlFlowGraph cfg,
                                                            IRGenerator irg, LinearScanAllocator lsa) {
        X86CodeGenerator x86cg = (X86CodeGenerator) cg;
//        x86cg.setArgumentVariables(irg.getVariables(), irg.getNoArgs());
        x86cg.setSpilledVariables(lsa.getSpilledVariables());
        // ANCHOR-L2-239: the emitters consult allocation results while
        // emitting (bracket elision around array access), so hand them the
        // allocator that assigned the homes.
        x86cg.setAllocator(lsa);
        // ANCHOR-L2-158: the safepoint test is structural (CFG back
        // edge), so the generator needs the CFG and a layout index.
        x86cg.setCFG(cfg);
        x86cg.emitHeader();
        // 104: position the per-BCI helper labels the exception-table
        // trailer (X86StackFrame.emitTrailer) resolves start/end/handler
        // against. Boundaries are bytecode PCs but emission runs on dense
        // post-fixup addresses; IRControlFlowGraph snapshots each quad's
        // pre-fixup address for exactly this mapping. Checked per quad
        // (dead or not: a label position needs no code).
        final HashSet<Integer> pendingBounds = new HashSet<Integer>();
        final VmByteCode bc = x86cg.getCurrentMethod().getBytecode();
        final VmInterpretedExceptionHandler[] exceptionHandlers =
            bc.getExceptionHandlerArray();
        if (exceptionHandlers != null) {
            for (VmInterpretedExceptionHandler eh : exceptionHandlers) {
                pendingBounds.add(Integer.valueOf(eh.getStartPC()));
                pendingBounds.add(Integer.valueOf(eh.getEndPC()));
                pendingBounds.add(Integer.valueOf(eh.getHandlerPC()));
            }
        }
        final X86CompilerHelper helper = x86cg.getHelper();
        final java.util.Map bcAddrs = cfg.getBcQuadAddresses();
        // ANCHOR-L2-241: build the (method, bci, inlineDepth) address map
        // as code is emitted, the way L1's startInstruction does. Without
        // it every L2 frame resolves via pc 0, i.e. the method's first
        // line (NpeTest: h1@3 instead of h1@4), and inlined bodies have
        // no entries at all, so VmStackFrameEnumerator cannot attribute
        // them or walk back to the call site. byteCodeAddress is the
        // original bci for caller AND grafted callee quads; synthetic
        // quads carry a negative pc (Integer.MIN_VALUE counter) and are
        // skipped, so their range falls back to the preceding entry.
        final CompiledMethod cm = x86cg.stackFrame.getCm();
        final VmMethod topMethod = x86cg.getCurrentMethod();
        final int codeStartOffset = x86cg.startOffset;
        boolean anyEntry = false;
        VmMethod lastEntryMethod = null;
        int lastEntryBci = 0;
        int lastEntryDepth = 0;
        for (IRBasicBlock b : ((Iterable<? extends IRBasicBlock>) cfg)) {
//            System.out.println();
//            System.out.println(b);
            for (Quad q :  (List<Quad>) b.getQuads()) {
                if (bcAddrs != null) {
                    final Integer oldPc = (Integer) bcAddrs.get(q);
                    if (oldPc != null && pendingBounds.remove(oldPc)) {
                        x86cg.os.setObjectRef(helper.getInstrLabel(oldPc.intValue()));
                    }
                }
                if (!q.isDeadCode()) {
                    final int bci = q.getByteCodeAddress();
                    if (bci >= 0) {
                        final VmMethod origin = q.getInlineOrigin();
                        lastEntryMethod = (origin != null) ? origin : topMethod;
                        lastEntryBci = bci;
                        lastEntryDepth = (origin != null) ? 1 : 0;
                        cm.add(lastEntryMethod, lastEntryBci,
                            x86cg.os.getLength() - codeStartOffset,
                            lastEntryDepth);
                        anyEntry = true;
                    }
                    q.generateCode(cg);
                }
            }
        }
        // ANCHOR-L2-244: flush every deferred out-of-bounds stub at the
        // footer position, BEFORE the leftover handler-end binds below:
        // whole-method try rows then extend over the stub region and keep
        // covering the stub PCs (VmSystem.findThrowableHandler -> isInScope
        // matches by raw offset). Methods with mid-range handler rows keep
        // their legacy inline stubs (see checkBounds deferBoundsOk).
        x86cg.flushDeferredBounds();
        // Leftover PCs have no block (endPC == code length): bind at the
        // footer start. No throwing ops live in the footer, so the
        // over-coverage is inert.
        for (Integer pc : pendingBounds) {
            x86cg.os.setObjectRef(helper.getInstrLabel(pc.intValue()));
        }
        // ANCHOR-L2-241: sentinel covering the footer (def-ex handler,
        // epilogue): VmAddressMap.getIndexForOffset returns -1 for an
        // offset at/after the last entry, which would send the lookup
        // back to pc 0. Repeats the last body position.
        if (anyEntry) {
            cm.add(lastEntryMethod, lastEntryBci,
                x86cg.os.getLength() - codeStartOffset, lastEntryDepth);
        }
        x86cg.endMethod();
        // ANCHOR-L2-161 census: any dense label that was handed to a jmp/jcc
        // but never bound by checkLabel() ships with a placeholder rel32, and
        // both the NativeCodeCompiler and boot-image emit loops skip
        // unresolved Labels by design. Report it loudly instead of booting a
        // wild jump. Silent in a healthy build.
        final int unbound = x86cg.countUnboundInstrLabels();
        if (unbound > 0) {
            System.err.println("L2 label census: " + unbound + " undefined _qb_ label(s) in "
                + x86cg.getCurrentMethod().getFullName());
        }
    }

    @Override
    protected CompilerBytecodeVisitor createBytecodeVisitor(VmMethod method, CompiledMethod cm, NativeStream os,
                                                            int level, boolean isBootstrap) {
        return null;
    }

    @Override
    public int getMagic() {
        return L2_COMPILER_MAGIC;
    }

    @Override
    public String getName() {
        return "X86-L2";
    }

    @Override
    public GCMapIterator createGCMapIterator() {
        return null;
    }

    @Override
    public String[] getCompilerPackages() {
        return new String[]{
            "org.jnode.vm.compiler.ir",
            "org.jnode.vm.compiler.ir.quad",
            "org.jnode.vm.x86.compiler",
            "org.jnode.vm.x86.compiler.l2"
        };
    }

    @Override
    protected CompiledMethod doCompile(VmMethod method, NativeStream os, int level, boolean isBootstrap) {
        final CompiledMethod cm = new CompiledMethod(level);
        // ANCHOR-L2-196: the codegen pin is published by the X86CodeGenerator
        // ctor (GenericX86CodeGenerator:167, CodeGenerator.setCodeGenerator(this))
        // and read by allocateRanges -> LinearScanAllocator.<init> ->
        // cg.getRegisterPool(). A compile nested inside this one --
        // LoadCompileService compiles inline rather than queueing when the
        // caller is a LoadCompileThread (or the service has not started),
        // e.g. resolving a type during IR construction runs its <clinit>,
        // which compiles -- used to clear the pin on the way out, so the
        // OUTER compile reached allocateRanges with getInstance() == null
        // and died in LinearScanAllocator.<init> on a null CodeGenerator:
        // the NPE that made an explicitly-L2-configured image hang at plugin
        // startup (the shape X86-L1A then rescued).
        // Save and restore instead of clearing: for the outermost compile
        // the saved value is null, so ANCHOR-L2-118's boot-image leak
        // guarantee still holds exactly. The save/restore above is scoped to
        // ONE thread since ANCHOR-L2-202 moved the holder to a ThreadLocal:
        // it preserves this nesting, and the other LoadCompileThread never
        // observes this compile's pin at all.
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        try {
            if (method.isNative()) {
                Object label = new Label(method.getMangledName());
                cm.setCodeStart(os.getObjectRef(label));
            } else {
                EntryPoints entryPoints = getEntryPoints();
                X86CompilerHelper helper = new X86CompilerHelper((X86Assembler) os, null, entryPoints, isBootstrap);
                helper.setMethod(method);
                X86StackFrame stackFrame = new X86StackFrame((X86Assembler) os, helper, method, entryPoints, cm);
                TypeSizeInfo typeSizeInfo = getTypeSizeInfo();

                VmByteCode bytecode = method.getBytecode();
                IRControlFlowGraph cfg = new IRControlFlowGraph(bytecode);
                IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, method.getDeclaringClass().getLoader());
                BytecodeParser.parse(bytecode, irg);

                initMethodArguments(method, stackFrame, typeSizeInfo, irg);

                // ANCHOR-L2-237: IR-level method inlining. After parse and
                // argument setup, before the codegen ctor and SSA: the
                // splice only touches the graph, and constructSSA must see
                // the merged blocks (its version array now sizes from every
                // block's slot space, not just the entry array's).
                MethodInliner.inlineCallSites(cfg, method, typeSizeInfo);

                // ANCHOR-L2-119: create the codegen BEFORE optimize, not
                // after. Phi doPass2 queries CodeGenerator.getInstance()
                // (PhiAssignQuad.doPass2 -> Variable.getAssignAddress ->
                // BinaryQuad.getLHSLiveAddress, the 3-addr liveness check);
                // the old order relied on the previous method's leftover
                // instance, which the ANCHOR-L2-118 finally now restores to
                // what this compile entered with (null when outermost).
                // Same order as L2Dump.
                X86CodeGenerator x86cg = new X86CodeGenerator(method, (X86Assembler) os, bytecode.getLength(),
                    typeSizeInfo, stackFrame);
                constructAndOptimize(cfg);
                optimizeOnce(cfg);
                deSSAAndFixup(cfg);

                // ANCHOR-L2-245: elide bounds guards proven redundant by
                // the interval range analysis. Reads dense pre-fixup quad
                // addresses, so it MUST stay right after deSSAAndFixup
                // (before fixupAddresses runs inside that call) and only
                // sets consult state on the generator.
                // ANCHOR-L2-256 (cold fast path): skip the interval analysis
                // for tiny methods, where it costs more than it saves (it is
                // the dominant per-method JIT cost for them).
                if (!"false".equals(CompilerFlags.L2_BCE) && !coldFast(bytecode)) {
                    x86cg.setGuardElideAddresses(IRRangeAnalysis.markElidableGuards(cfg, bytecode));
                }

                LinearScanAllocator lsa = allocateRanges(cfg);
                generateCode(x86cg, cfg, irg, lsa);

//                Unsafe.debug("L2 compiled method: " + method.getFullName() + "\n");
            }
        } catch (RuntimeException x) {
            // ANCHOR-L2-252b: report on the kernel debug device BEFORE
            // touching System.err. System.err is NULL during the boot's own
            // on-demand compiles: classpath's System.<clinit> fills both out
            // and err from nullPrintStream(), which returns null whenever
            // currentTimeMillis() > 0, and only the console plugin's setErr
            // replaces it. The old unconditional println then page-faulted
            // on the null receiver stream BEFORE the rethrow -- the real
            // compile exception was masked and the kernel panicked in the
            // compiler's own error path (measured 2026-11-11: relaxed-leg
            // boot died at EIP 0x51C419 inside this println dispatch, CR2
            // FFFFFFFC, EAX=0). Unsafe.debug has native backing only inside
            // the booted VM; on the host harness it fails and the guarded
            // print below takes over (same idiom as IRRangeAnalysis's
            // BCE-ABORT path).
            compileErrorDebug(x, method);
            if (System.err != null) {
                System.err.println("ERROR in compilation of "
                    + method.getFullName());
            }
            throw x;
        } catch (Error x) {
            compileErrorDebug(x, method);
            if (System.err != null) {
                System.err.println("ERROR in compilation of "
                    + method.getFullName());
            }
            throw x;
        } finally {
            // ANCHOR-L2-118: drop the codegen pin. The ctor publishes it for
            // phi/live-range queries during this compile, but the value roots
            // spilledVariables and the assemblers. While the holder was a bare
            // static (before ANCHOR-L2-202) leaving it set dragged the last
            // method's whole IR graph plus the native streams into the boot
            // image via static copying (locked-list crashes and hashCode cycles
            // in emitObjects). The static now roots only the ThreadLocal
            // holder itself -- the generator lives in the thread's map -- so
            // that path no longer reaches the graph; the restore below stays
            // because it is what ANCHOR-L2-196 relies on.
            // ANCHOR-L2-196: restore what was there when this compile
            // STARTED, which is null for the outermost compile (so nothing
            // is left published once the outermost compile finishes) and the
            // caller's pin for a nested one (so the caller's allocateRanges
            // still works).
            CodeGenerator.setCodeGenerator(prevCg);
        }

        return cm;
    }

    /**
     * ANCHOR-L2-252b: report a compile failure on the kernel debug device,
     * with the method name, the exception and a bounded stack. This is the
     * only sink that is safe on the compile path inside the booted VM:
     * System.err is null until the console plugin calls setErr, so during
     * the boot's own on-demand compiles the old println in doCompile's
     * catch page-faulted on the null receiver and masked the real
     * exception. On the host (no native debug backing) the calls fail and
     * the caller's guarded System.err print takes over -- never swallowed
     * here, so the host census failure signatures stay byte-comparable.
     */
    private static void compileErrorDebug(Throwable x, VmMethod method) {
        try {
            org.jnode.vm.Unsafe.debug("ERROR in compilation of "
                + method.getFullName() + ": " + x + '\n');
            final StackTraceElement[] st = x.getStackTrace();
            for (int i = 0; i < st.length && i < 16; i++) {
                org.jnode.vm.Unsafe.debug("\tat " + st[i] + '\n');
            }
        } catch (Throwable t2) {
            // no native debug on this host
        }
    }

    /**
     * Mark {@code x = x} self-copy quads dead. Same-variable copies are
     * no-ops (the reg-reg backend already skips them); deSSA emits them for
     * slot-merged variables and they can keep otherwise-dead defs alive.
     * Public so the L2Dump dev tool mirrors the production pipeline.
     */
    public static void removeSelfCopies(IRControlFlowGraph cfg) {
        for (IRBasicBlock b : ((Iterable<? extends IRBasicBlock>) cfg)) {
            for (Quad q : (List<Quad>) b.getQuads()) {
                if (q instanceof VariableRefAssignQuad && !q.isDeadCode()) {
                    VariableRefAssignQuad vq = (VariableRefAssignQuad) q;
                    Object[] refs = vq.getReferencedOps();
                    if (refs != null && refs.length > 0 && refs[0] == vq.getLHS()) {
                        q.setDeadCode(true);
                        // The lhs assignQuad pointer may aim at this dead quad
                        // (last doPass2 writer wins), which makes DCE skip the
                        // variable outright. Repoint to another live def.
                        Variable lhs = vq.getLHS();
                        if (lhs.getAssignQuad() == q) {
                            AssignQuad live = findLiveDef(cfg, lhs);
                            if (live != null) {
                                lhs.setAssignQuad(live);
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Another live AssignQuad defining {@code v}, or null. Raw-type walk;
     * used only to repair assignQuad pointers after self-copy removal.
     */
    private static AssignQuad findLiveDef(IRControlFlowGraph cfg, Variable v) {
        for (IRBasicBlock b : ((Iterable<? extends IRBasicBlock>) cfg)) {
            for (Quad q : (List<Quad>) b.getQuads()) {
                if (!q.isDeadCode() && q instanceof AssignQuad
                    && ((AssignQuad) q).getLHS() == v) {
                    return (AssignQuad) q;
                }
            }
        }
        return null;
    }

    /**
     * SSA construct + one optimize/DCE pair. The pair runs twice (see
     * optimizeOnce): simplification during the first optimize() can kill a
     * def that a later-processed quad keeps referencing (ANCHOR-L2-060,
     * CG-3): the wide-const gate in BinaryQuad.doPass2 and the phi pin in
     * PhiAssignQuad.doPass2 revive/keep such defs, but a subsequent
     * copy-propagation in the SAME pass can kill them again, stranding a
     * live use on a dead def (slot never written). Re-running converges the
     * kill/revive interplay: revived defs have live uses so the second DCE
     * keeps them, and anything stranded is collected.
     */
    public static void constructAndOptimize(IRControlFlowGraph cfg) {
        // M1: lower magic calls to plain quads BEFORE SSA, so versioning
        // and all downstream passes see ordinary moves/constants.
        MagicHelper.lowerMagicCalls(cfg);
        cfg.constructSSA();
        optimizeOnce(cfg);
    }

    /** One optimize/DCE pair (second half of the closure pair above). */
    public static void optimizeOnce(IRControlFlowGraph cfg) {
        cfg.optimize();
        // ANCHOR-L2-242: integer simplification + local CSE (ported from
        // L2-MiniMax-M3); must run between the SSA optimizer and DCE.
        cfg.simplifyAlgebraicExpressions();
        cfg.eliminateCommonSubexpressions();
        cfg.removeUnusedVars();
    }

    /**
     * deSSA + fixup with the post-deSSA DCE pair (ANCHOR-L2-099): deSSA
     * leaves {@code x = x} self-copies that keep otherwise-dead defs alive,
     * so drop them (with assignQuad repair) and re-run DCE before the
     * def-use chains are removed.
     */
    /**
     * ANCHOR-L2-256 (cold fast path): true when the interval range analysis
     * should be skipped for this method. Controlled by jnode.l2.coldfast
     * (default on) and jnode.l2.coldfast.bytes (default 64); a method is
     * "cold" only when its bytecode is smaller than that threshold. All other
     * passes still run, so this only costs bounds-check elision on tiny
     * methods, never correctness.
     */
    public static boolean coldFast(VmByteCode bytecode) {
        if ("false".equals(CompilerFlags.L2_COLDFAST)) {
            return false;
        }
        int threshold = 64;
        try {
            threshold = Integer.parseInt(CompilerFlags.L2_COLDFAST_BYTES);
        } catch (NumberFormatException e) {
            // unresolved token on a fresh checkout: keep the default
        }
        return bytecode.getLength() < threshold;
    }

    public static void deSSAAndFixup(IRControlFlowGraph cfg) {
        cfg.deconstrucSSA();
        removeSelfCopies(cfg);
        foldConstantCompares(cfg);
        cfg.removeUnusedVars();
        // ANCHOR-L2-257: cross-block copy coalescing before the same-block
        // collapse, so the copies it feeds are shrunk first.
        if (!"false".equals(CompilerFlags.L2_COALESCE)) {
            cfg.coalesceCrossBlockCopies();
        }
        cfg.removeDefUseChains();
        // ANCHOR-L2-255 (SCCP-lite): fold constant branches and sweep
        // unreachable blocks BEFORE the dense renumbering, so the range
        // analysis sees addresses that match the surviving quads.
        if (!"false".equals(CompilerFlags.L2_BRANCHFOLD)) {
            cfg.foldConstantBranchesAndSweepUnreachable();
        }
        cfg.fixupAddresses();
    }

    /**
     * ANCHOR-L2-242 (compare-imm folding): rewrite a binary conditional
     * branch operand that is a variable whose value is an IntConstant
     * into that constant, so the compare consumes it directly
     * ("cmp esi, 0x1ffe" / "cmp dword[ebp-4], 7") instead of the
     * allocator materializing it into a pooled home ("mov ebx, 0x1ffe" +
     * "cmp esi, ebx" -- one dead instruction and one register of pressure
     * per loop-rematerialized constant).
     *
     * The value is chased through copy chains: deSSA's phi moves leave
     * the loop-carried versions of a constant as VariableRefAssignQuad
     * copies of the original ConstantRefAssignQuad (Sieve: s15_4 = 8190
     * prints as a constant but its own def is a copy of the length fold).
     * Depth is bounded -- post-deSSA chains are acyclic, but the bound
     * keeps a pathological cycle from spinning here.
     *
     * Must run between removeSelfCopies and removeUnusedVars: dropping the
     * reference here is what lets removeUnusedVars see the ORIGINAL
     * constant def with zero readers and kill it the ANCHOR-L2-132-safe
     * way (never mark a def dead while another live use still reads it --
     * folding does not touch any def quad at all). IntConstant only: the
     * (REGISTER, CONSTANT) and (STACK, CONSTANT) branch emitters consume
     * IntConstant directly, and liveness/ranges/allocation all run after
     * this pass and read the mutated refs.
     */
    public static void foldConstantCompares(IRControlFlowGraph cfg) {
        // ANCHOR-L2-242 soundness: getAssignQuad() only remembers the LAST
        // assignment. A phi-merge target (deSSA turned it into one copy per
        // predecessor) has several defs; chasing from its last def would
        // fold a loop-carried counter to its entry-edge constant and the
        // compare would stop reading the counter's home (an infinite loop
        // with the counter still updated in its spill slot). So count defs
        // per variable first (identity: PhiAssignQuad.equals is on getLHS)
        // and only chase variables with exactly one def -- SSA guarantees
        // that def dominates every use of that version.
        final java.util.Map defCounts = new java.util.IdentityHashMap();
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof AssignQuad)) {
                    continue;
                }
                final Variable lhs = ((AssignQuad) q).getLHS();
                final Integer n = (Integer) defCounts.get(lhs);
                defCounts.put(lhs, Integer.valueOf(n == null ? 1 : n + 1));
            }
        }
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof ConditionalBranchQuad)) {
                    continue;
                }
                final ConditionalBranchQuad cbq = (ConditionalBranchQuad) q;
                final Operand[] refs = cbq.getReferencedOps();
                if (refs == null || refs.length < 2) {
                    continue;
                }
                for (int i = 0; i < 2; i += 1) {
                    if (!(refs[i] instanceof Variable)) {
                        continue;
                    }
                    final IntConstant c = constValueOf((Variable) refs[i], defCounts, 0);
                    if (c != null) {
                        refs[i] = c;
                    }
                }
            }
        }
    }

    /**
     * The IntConstant a variable's definition chain ends in, or null.
     * Follows VariableRefAssignQuad copies (depth-bounded); every quad on
     * the chain must be alive and every variable on it must have exactly
     * one def (see the def-count guard in foldConstantCompares).
     */
    private static IntConstant constValueOf(Variable v, java.util.Map defCounts, int depth) {
        if (depth > 4) {
            return null;
        }
        final Integer n = (Integer) defCounts.get(v);
        if (n == null || n.intValue() != 1) {
            return null;
        }
        final AssignQuad aq = v.getAssignQuad();
        if (aq == null || aq.isDeadCode()) {
            return null;
        }
        if (aq instanceof ConstantRefAssignQuad) {
            final Constant c = ((ConstantRefAssignQuad) aq).getRHS();
            return (c instanceof IntConstant) ? (IntConstant) c : null;
        }
        if (aq instanceof VariableRefAssignQuad) {
            // The copy's rhs may already BE the constant: doPass2's
            // simplify() propagates through the copy chain, so deSSA's
            // phi-move copies read "s15_4 = 8190" directly.
            final Operand rhs = ((VariableRefAssignQuad) aq).getRHS();
            if (rhs instanceof IntConstant) {
                return (IntConstant) rhs;
            }
            if (rhs instanceof Variable) {
                return constValueOf((Variable) rhs, defCounts, depth + 1);
            }
        }
        return null;
    }

    /**
     * Live ranges + linear-scan allocation for a fixed-up CFG.
     */
    public static LinearScanAllocator allocateRanges(IRControlFlowGraph cfg) {
        List liveVariables = cfg.computeLiveVariables();
        LiveRange[] liveRanges = getLiveRanges(liveVariables);
        // OPT-14 (ANCHOR-L2-248): weighted victim choice needs the per-range
        // spill cost before the scan. Without it every cost ties at 0 and the
        // allocator falls back to the legacy farthest-end victim (which is
        // what let loop-carried values get evicted: the MiniSieve probe
        // rounds measured 17-27 forcedSpills against a 3-GPR pool and
        // per-iteration home round-trips on the induction variables).
        cfg.assignLoopSpillCosts(liveRanges);
        return allocate(liveRanges, forcedSpills(cfg, liveRanges));
    }

    /**
     * 107: values held in caller-saved registers (EBX/ESI/ECX -- since
     * ANCHOR-L2-235 the emitters save none of them around calls either)
     * do not survive calls -- nothing preserves them, saveRegisters is a no-op in
     * every x86 stack frame -- and nothing survives the native unwinder.
     * Returns the ranges that must take stack homes:
     * (a) any range spanning a REAL call ({@code isRealCall}: the quads
     * whose emission transfers control out of the frame without a register
     * preservation bracket), (b) any range whose last use is inside a
     * handler entry block, and (c) -- ANCHOR-L2-249 (OPT-14, trap
     * precision) -- any range whose interval CROSSES a handler entry:
     * created before it ({@code assignAddress <= entryStart}) and used at
     * or after it ({@code lastUse >= entryStart}).
     * <p/>
     * Rule (c) exists because a trapping-only quad (array ops, field
     * loads, integer divides: {@code isTrapOnly} stops being call-like for
     * the span rule) still destroys the pooled registers on its exceptional
     * edge: the dispatcher leaves garbage (observed: zeros) in EBX/ESI/ECX
     * on the way into a same-frame handler. Every value the exceptional
     * path carries onward -- post-join reads bind pre-try versions (the
     * S6.4 approximation), and the deSSA join-edge copies read them AFTER
     * the handler, in blocks no handler-region analysis can see -- must
     * therefore sit in a home the transition cannot clobber. The
     * entry-span test is that condition stated without dominance or
     * liveness: def before the transition, use at/after it. Values whose
     * interval ends inside the try (normal-flow-only) are not forced, and
     * a def INSIDE the entry block executes after the clobber, so it needs
     * no protection -- the rule is exact on both sides.
     * <p/>
     * MEASURED BOOT FAILURE of the first rule-(c) draft (region live-in
     * via the idom closure): the pure-L2 image died in VmSystem.initialize
     * -- a join-edge copy stored a dispatcher-zero into a join home and
     * the next instruction dereferenced it ([null-4], EIP in
     * `mov eax,[eax-4]`); the region closure missed the post-handler
     * edge-copy blocks (post-deSSA split blocks have no idom), and rule
     * (b) only covers last uses INSIDE the entry block. trapreg=false
     * boots: the legacy blanket span covered the hole by accident.
     * <p/>
     * ANCHOR-L2-249 soundness chain for the span relaxation: getfield
     * faults like L1A with no helper call (ANCHOR-L2-075), array ops and
     * INTEGER divides (IDIV/IREM) trap at instruction level. LONG divides
     * (LDIV/LREM) are real calls and stay span-forcing (ANCHOR-L2-253).
     * getstatic is DELIBERATELY kept
     * a real call: its first-access cinit stub is pusha/popa-bracketed on
     * the host probes, but at boot scale every getstatic is a first
     * access through the compile-request entry point, and the measured
     * cost of the conservatism is negligible.
     * Kill switch: jnode.l2.trapreg (CompilerFlags.L2_TRAPREG); "false"
     * restores the legacy rule where EVERY isCallLike quad forces its
     * spanning ranges (which is what made the probe loops spill 17-27
     * ranges against a 3-GPR pool -- the class-init and array-trap spans
     * sat inside the bodies).
     * Requires dense post-fixup addresses.
     *
     * @param cfg fixed-up graph
     * @param liveRanges ranges over the same graph
     * @return identity set over {@code liveRanges} instances
     */
    public static Set<LiveRange> forcedSpills(IRControlFlowGraph cfg, LiveRange[] liveRanges) {
        final boolean trapPrecise = !"false".equals(CompilerFlags.L2_TRAPREG);
        // Kill switch: jnode.l2.arrayforce (CompilerFlags.L2_ARRAYFORCE);
        // "false" drops rule (d). See the flag javadoc for the measurement
        // and the ANCHOR-L2-252 mechanism that made the relaxation
        // non-boot-green.
        final boolean arrayForce = !"false".equals(CompilerFlags.L2_ARRAYFORCE);
        final HashSet<Integer> callAddrs = new HashSet<Integer>();
        final ArrayList<int[]> handlerRanges = new ArrayList<int[]>();
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (b.isStartOfExceptionHandler()) {
                handlerRanges.add(new int[]{b.getStartPC(), b.getEndPC()});
            }
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                final boolean spansIt = trapPrecise
                    ? IRControlFlowGraph.isRealCall(q)
                    : IRControlFlowGraph.isCallLike(q);
                if (spansIt) {
                    callAddrs.add(Integer.valueOf(q.getAddress()));
                }
            }
        }
        final HashSet<LiveRange> forced = new HashSet<LiveRange>();
        // ANCHOR-L2-249 rule (d): every array quad's OPERANDS (ref, index,
        // store value) take stack homes. Measured on the pure-L2 boot
        // (2026-11-07): with array spans relaxed, register-homed operands
        // corrupt the boot's own IR machinery no matter which subset of
        // (ref, index, value) is forced -- ref+index-only panics, value-only
        // panics, ALL THREE boots; the store value is the sharpest single
        // operand but no strict subset of the three is boot-green. Every
        // array cube we can audit is bracketed or EAX/EDX-based and the
        // write barrier is a no-op on the default heap, so the clobbering
        // mechanism is not yet identified (see PROGRESS). The cost is
        // bounded: the operands of one array quad per site; spanning
        // loop-carried values -- the whole point of the relaxation -- keep
        // their registers.
        // <p/>
        // Constant operands (the null-constant shapes of Quad quads) are
        // skipped: on those the referenced-ops entry is an IntConstant and
        // no range exists for it (measured: Probes#nullArrayLength died
        // with a ClassCastException when this went through the typed
        // getRef() accessor).
        final java.util.IdentityHashMap<Variable<?>, Boolean> arrayOperands =
            new java.util.IdentityHashMap<Variable<?>, Boolean>();
        if (arrayForce) {
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q instanceof org.jnode.vm.compiler.ir.quad.ArrayAssignQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.ArrayStoreQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.ArrayLengthAssignQuad) {
                    final Operand[] ops = q.getReferencedOps();
                    if (ops == null) {
                        continue;
                    }
                    for (int oi = 0; oi < ops.length; oi++) {
                        if (ops[oi] instanceof Variable) {
                            arrayOperands.put((Variable<?>) ops[oi], Boolean.TRUE);
                        }
                    }
                }
            }
        }
        }
        for (int i = 0; i < liveRanges.length; i++) {
            final LiveRange lr = liveRanges[i];
            if (lr.getVariable() instanceof MethodArgument) {
                continue;
            }
            if (arrayOperands.get(lr.getVariable()) != null) {
                forced.add(lr);
            }

            // NB: assignAddress is the POST-def address (def quad + 1), so
            // a call at exactly `def` runs after the value is homed and can
            // clobber it: the low side is inclusive. The high side is
            // inclusive as well: a use AT the call is consumed before the
            // clobber for a single execution, but a call inside a loop
            // executes once per iteration and a loop-carried operand (e.g.
            // the receiver of the same synchronized get(i) call) must
            // survive it -- callees preserve nothing (saveRegisters is a
            // no-op everywhere), so the register would hold garbage from
            // the second iteration on (guest: AcuniaBitSetTest.test_clone
            // NPE: b.clone() result homed in EBX, clobbered by BitSet.get).
            final int def = lr.getAssignAddress();
            final int last = lr.getLastUseAddress();
            boolean isForced = false;
            for (Integer c : callAddrs) {
                final int call = c.intValue();
                if (def <= call && call <= last) {
                    isForced = true;
                    break;
                }
            }
            if (!isForced) {
                for (int[] h : handlerRanges) {
                    // (b) legacy: last use inside the handler entry block.
                    if (h[0] <= last && last < h[1]) {
                        isForced = true;
                        break;
                    }
                    // (c) ANCHOR-L2-249: the entry-span rule -- the value
                    // was created before the exceptional transition and is
                    // used at/after it, so the transition's register
                    // clobber is on its live path. assignAddress is the
                    // POST-def address, so assignAddress <= h[0] means the
                    // def quad precedes the entry.
                    if (trapPrecise && def <= h[0] && h[0] <= last) {
                        isForced = true;
                        break;
                    }
                }
            }
            if (isForced) {
                forced.add(lr);
            }
        }
        return forced;
    }

    public static void initMethodArguments(VmMethod method, X86StackFrame stackFrame, TypeSizeInfo typeSizeInfo,
                                     IRGenerator irg) {
        int nArgs = method.getArgSlotCount();
        Variable[] variables = irg.getVariables();
        for (int i = 0; i < nArgs; i += 1) {
            variables[i].setLocation(new StackLocation(stackFrame.getEbpOffset(typeSizeInfo, i)));
        }
    }
}
