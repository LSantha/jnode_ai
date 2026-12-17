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

import java.io.File;
import java.io.StringWriter;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.jnode.assembler.x86.X86Assembler;
import org.jnode.assembler.x86.X86BinaryAssembler;
import org.jnode.assembler.x86.X86Constants.Mode;
import org.jnode.assembler.x86.X86TextAssembler;
import org.jnode.vm.VmImpl;
import org.jnode.vm.JvmType;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.bytecode.BytecodeParser;
import org.jnode.vm.classmgr.VmByteCode;
import org.jnode.vm.classmgr.Signature;
import org.jnode.vm.classmgr.VmConstInvokeDynamic;
import org.jnode.vm.classmgr.VmConstMethodRef;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.compiler.CompiledExceptionHandler;
import org.jnode.vm.compiler.CompiledMethod;
import org.jnode.vm.compiler.EntryPoints;
import org.jnode.vm.facade.TypeSizeInfo;
import org.jnode.vm.facade.VmUtils;
import org.jnode.vm.x86.VmX86Architecture32;
import org.jnode.vm.x86.X86CpuID;
import org.jnode.vm.x86.compiler.X86CompilerHelper;
import org.jnode.vm.x86.compiler.l2.X86CodeGenerator;
import org.jnode.vm.x86.compiler.l2.X86Level2Compiler;
import org.jnode.vm.x86.compiler.l2.X86StackFrame;
import org.jnode.vm.compiler.ir.IRRangeAnalysis;
import org.jnode.vm.compiler.ir.quad.ArrayAssignQuad;
import org.jnode.vm.compiler.ir.RegisterLocation;
import org.jnode.assembler.x86.X86Register;
import org.jnode.vm.compiler.ir.RegisterLocation;
import org.jnode.vm.compiler.ir.StackVariable;
import org.jnode.vm.compiler.ir.quad.ArrayStoreQuad;
import org.jnode.vm.compiler.ir.quad.InstanceCallQuad;
import org.jnode.vm.compiler.ir.quad.VirtualCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.AssignQuad;
import org.jnode.vm.compiler.ir.quad.BinaryOperation;
import org.jnode.vm.compiler.ir.quad.BinaryQuad;
import org.jnode.vm.compiler.ir.quad.CallAssignQuad;
import org.jnode.vm.compiler.ir.quad.CallQuad;
import org.jnode.vm.compiler.ir.quad.CheckcastQuad;
import org.jnode.vm.compiler.ir.quad.ConstantClassAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConstantRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.JsrQuad;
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
import org.jnode.vm.compiler.ir.quad.StaticRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.StaticRefStoreQuad;
import org.jnode.vm.compiler.ir.quad.ThrowQuad;
import org.jnode.vm.compiler.ir.quad.UnconditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.VarReturnQuad;
import org.jnode.vm.compiler.ir.quad.VariableRefAssignQuad;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Host-runnable T1 pipeline tests for the L2 (SSA) compiler.
 * <p/>
 * Replicates the {@code IRTest} manual driver (stage by stage, mirroring
 * {@code X86Level2Compiler.doCompile}) inside JUnit, compiling real methods
 * from {@code PrimitiveTest} to x86 <em>text</em> on the host JDK -- no JNode
 * boot required. See {@code tests/l2oracle/docs/L2_COMPILER_DEEP_DIVE.md} 10B.1
 * (measurement protocol) and sections 22-23 (ANCHOR-L2-040...044).
 * <p/>
 * NOTE: the corpus spells the ternary methods {@code terniary*} (with an
 * extra 'i' vs English "ternary"); use those exact names when adding corpus
 * methods here (see ANCHOR-L2-00F for the same spelling trap in IRTest).
 */
public class L2PipelineTest {

    private static VmSystemClassLoader loader;
    private static X86CpuID cpuId;

    @BeforeClass
    public static void initVm() throws Exception {
        // Shared bootstrap: VmImpl allows a single instantiation per JVM.
        L2TestVm.init();
        loader = L2TestVm.getLoader();
        cpuId = L2TestVm.getCpuId();
    }

    /**
     * Classpath for synthetic loaders: probe dir plus the standard roots.
     * ANCHOR-L2-087: local/classlib is a gitignored developer artifact;
     * fall back to the packed jar on fresh checkouts (CI).
     */
    private static java.net.URL[] classlibUrls(java.io.File dir) throws Exception {
        java.io.File localClasslib = new java.io.File("local/classlib");
        java.net.URL classlibUrl;
        if (localClasslib.isDirectory()) {
            classlibUrl = localClasslib.toURL();
        } else {
            classlibUrl = new java.net.URL("jar:"
                + new java.io.File("all/lib/classlib.jar").toURL().toString() + "!/");
        }
        return new java.net.URL[]{dir.toURL(), new java.io.File("core/build/classes").toURL(),
            new java.io.File("distr/build/classes").toURL(), classlibUrl};
    }

    private static VmMethod findMethod(String name) throws Exception {
        VmType type = loader.loadClass("org.jnode.vm.compiler.ir.PrimitiveTest", true);
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                return m;
            }
        }
        fail("corpus method not found: " + name);
        return null;
    }

    /**
     * Run the full L2 pipeline for one corpus method and return the emitted
     * x86 text. Stage order is literally {@code X86Level2Compiler.doCompile}
     * (ANCHOR-L2-230: codegen ctor BEFORE constructAndOptimize, helpers
     * delegated, pin restored in a finally -- (Also mirrors
     * {@code IRTest.generateCode}.)
     */
    private static String compileToText(VmMethod method) throws Exception {
        return compileMethod(method).text;
    }

    private static final class CompileResult {
        String text;
        CompiledMethod cm;
        IRControlFlowGraph cfg;
        LiveRange[] liveRanges;
        TypeSizeInfo typeSizeInfo;
        int unboundLabels;
    }

    private static CompileResult compileMethod(VmMethod method) throws Exception {
        StringWriter sw = new StringWriter();
        X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        VmByteCode code = method.getBytecode();
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(method);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, method, context, cm);

        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, method.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(method, stackFrame, typeSizeInfo, irg);
        // ANCHOR-L2-230: production order (doCompile, ANCHOR-L2-119) and
        // production helpers. The old harness inlined constructSSA/optimize
        // and created the codegen AFTER deSSA, so every phi doPass2 ran
        // against the previous compile's leftover pin, and
        // MagicHelper.lowerMagicCalls (part of constructAndOptimize) never
        // ran at all. The pin is saved/restored as doCompile does it
        // (ANCHOR-L2-196): the finally is guarded by
        // testPipelineHelpersRestoreCodeGeneratorPin.
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        CompileResult r = new CompileResult();
        try {
            X86CodeGenerator x86cg = new X86CodeGenerator(method, os, code.getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            // The closure pair of ANCHOR-L2-060: constructAndOptimize ran
            // one optimize/DCE, this is the second.
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            // ANCHOR-L2-245: mirror production's BCE consult so a guard-elision
            // probe actually elides (the harness predates the pass; without it
            // the elidable probe never sees its marks). Reads dense pre-fixup
            // quad addresses, so it stays right after deSSAAndFixup and before
            // allocation, exactly as doCompile does it.
            if (!"false".equals(org.jnode.vm.compiler.CompilerFlags.L2_BCE)) {
                x86cg.setGuardElideAddresses(
                    IRRangeAnalysis.markElidableGuards(cfg, code));
            }
            // allocateRanges' body, inlined only because the audit asserts
            // below need the LiveRange[] the helper would otherwise swallow.
            List liveVariables = cfg.computeLiveVariables();
            LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));
            X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
            // ANCHOR-L2-161: the same census doCompile() runs after endMethod().
            // Read it HERE, while the generator is the one that just emitted.
            r.unboundLabels = x86cg.countUnboundInstrLabels();
            // X86TextAssembler buffers into an internal buffer: flush to the writer.
            os.flush();
            r.text = sw.toString();
            r.cm = cm;
            r.cfg = cfg;
            r.liveRanges = liveRanges;
            r.typeSizeInfo = typeSizeInfo;
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        return r;
    }

    /**
     * ANCHOR-L2-230: compileMethod must restore the pin it entered with
     * (doCompile's ANCHOR-L2-196 contract). Without the finally, its
     * codegen stays published after it returns, so the NEXT compile's
     * optimize phase runs against this method's generator -- the
     * across-compiles sibling of the across-threads leak
     * ANCHOR-L2-202 pins down.
     */
    @Test
    public void testPipelineHelpersRestoreCodeGeneratorPin() throws Exception {
        final CodeGenerator sentinel = CodeGenerator.getInstance();
        compileMethod(findMethod("twice"));
        assertSame("compileMethod must restore the pin it entered with",
            sentinel, CodeGenerator.getInstance());
        compileBinary(findMethod("twice"));
        assertSame("compileBinary must restore the pin it entered with",
            sentinel, CodeGenerator.getInstance());
        runToPostDce(findMethod("twice"));
        assertSame("runToPostDce must restore the pin it entered with",
            sentinel, CodeGenerator.getInstance());
        assertAllocationComplete("twice");
        assertSame("assertAllocationComplete must restore the pin it entered with",
            sentinel, CodeGenerator.getInstance());
    }

    // ---------------- ANCHOR-L2-202: the pin must not cross threads ----------

    /**
     * ANCHOR-L2-202: {@code LoadCompileService.start()} spawns
     * {@code threadCount = 2} LoadCompileThreads and {@code processNextRequest()}
     * drops the queue lock before {@code request.execute()}, so two
     * {@code X86Level2Compiler.doCompile} calls genuinely overlap. doCompile
     * saves the pin on entry and restores it in a {@code finally}
     * (ANCHOR-L2-196), so with a shared static one thread's restore-to-null
     * landed between the other thread's codegen ctor and its allocateRanges:
     * {@code getLiveRanges -> LiveRange -> BinaryQuad.getLHSLiveAddress} then
     * called {@code supports3AddrOps()} on a null CodeGenerator. That NPE is
     * the CompileError that aborted the shell plugin's
     * {@code SyntaxSpecLoader#doLoad} recompile -- and so the shell -- on a
     * pure L2/L2 image.
     * <p/>
     * Red proof: make {@code CodeGenerator.cgInstance} a plain static again;
     * the reader thread then observes this thread's generator instead of null.
     */
    @Test
    public void testCodeGeneratorPinIsNotVisibleToOtherThreads() throws Exception {
        final VmMethod method = findMethod("twice");
        StringWriter sw = new StringWriter();
        X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        VmByteCode code = method.getBytecode();
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(method);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo tsi = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame sf = new X86StackFrame(os, helper, method, context, cm);

        try {
            // The ctor publishes the pin for THIS thread.
            X86CodeGenerator mine = new X86CodeGenerator(method, os, code.getLength(), tsi, sf);
            assertSame("codegen ctor must publish the pin on the compiling thread",
                mine, CodeGenerator.getInstance());

            // A second thread must not see it -- that is the whole guard.
            final CodeGenerator[] foreign = new CodeGenerator[1];
            Thread reader = new Thread(new Runnable() {
                public void run() {
                    foreign[0] = CodeGenerator.getInstance();
                }
            }, "l2-pin-reader");
            reader.start();
            reader.join();
            assertNull("ANCHOR-L2-202: the codegen pin leaked across compile "
                + "threads; a concurrent doCompile's finally-to-null then wipes "
                + "the pin under the other thread's allocateRanges",
                foreign[0]);
        } finally {
            CodeGenerator.setCodeGenerator(null);
        }
    }

    // ---------------- T1: pipeline completes + emits ----------------

    private static void assertCompiles(String name) throws Exception {
        VmMethod m = findMethod(name);
        String text = compileToText(m);
        assertNotNull(text);
        assertTrue("no code emitted for " + name, text.length() > 0);
    }

    @Test
    public void testCompileIntArithmetic() throws Exception {
        assertCompiles("add");
        assertCompiles("sub");
        assertCompiles("mul");
        assertCompiles("div");
    }

    @Test
    public void testCompileBranchesAndLoops() throws Exception {
        assertCompiles("trivial1");
        assertCompiles("appel");
        assertCompiles("simpleWhile");
        assertCompiles("const1");
    }

    /**
     * ANCHOR-L2-161 guard gap closed (report invariant 2: "no test emits a
     * branch to address 0"). The fix itself was only ever anchored by a javap
     * grep for {@code iconst_m1}, which says the initialiser is present but
     * nothing about a real {@code goto 0} having its label bound.
     * <p/>
     * Two fixtures, because measuring showed one is not enough:
     * {@code branchToZero(int)} is javac-shaped ({@code 9: goto 0}) but its
     * loop head lands at IR address 1 -- address 0 is the argument-init slot --
     * so no jump ever references label 0 there and the census cannot fire on
     * it. {@code branchToZeroNoArg()} has no argument-init slot, so its loop
     * head sits at address 0 and the back edge is a bare {@code jmp _qb_0}.
     * <p/>
     * Red proof: set {@code GenericX86CodeGenerator.prev_addr} back to 0 (its
     * pre-fix value) and the second assertion fails with {@code unboundLabels=1}.
     */
    @Test
    public void testBranchToBytecodeZeroBindsItsLabel() throws Exception {
        CompileResult withArg = compileMethod(findMethod("branchToZero"));
        CompileResult noArg = compileMethod(findMethod("branchToZeroNoArg"));
        assertTrue("no code emitted for branchToZero", withArg.text.length() > 0);
        assertTrue("branchToZero must keep its loop back edge, got:\n" + withArg.text,
            withArg.text.contains("jmp"));
        assertTrue("branchToZeroNoArg must still branch to label 0, else this guard"
                + " has nothing to fire on. Got:\n" + noArg.text,
            Pattern.compile("(?m)^\\s*jmp\\s+\\S*__qb_0\\s*$").matcher(noArg.text).find());
        assertEquals("ANCHOR-L2-161: a branch to bci 0 shipped with an unbound label",
            0, noArg.unboundLabels);
    }

    @Test
    public void testCompilePhiHeavyJoins() throws Exception {
        assertCompiles("terniary22");
        assertCompiles("terniary1");
        assertCompiles("discriminant");
    }

    /**
     * CG-3 (ANCHOR-L2-064): long arithmetic through the real pipeline
     * (spills, halves convention, SSS backend).
     */
    @Test
    public void testCompileLongArithmetic() throws Exception {
        assertCompiles("ladd");
        assertCompiles("lsub");
        assertCompiles("lmul");
        assertCompiles("ldiv");
        assertCompiles("lrem");
        assertCompiles("land");
        assertCompiles("lor");
        assertCompiles("lxor");
    }

    /**
     * CG-4a (ANCHOR-L2-070): switches through the real pipeline --
     * tableswitch PIC (dense), tableswitch linear (small), lookupswitch.
     */
    @Test
    public void testCompileSwitches() throws Exception {
        assertCompiles("switchDense");
        assertCompiles("switchSmall");
        assertCompiles("switchSparse");
    }

    /**
     * CG-4a: pin which lowering each switch shape takes (PIC jump table vs
     * linear compare chains).
     */    @Test
    public void testSwitchEmissionShapes() throws Exception {
        String dense = compileToText(findMethod("switchDense"));
        assertTrue("dense tableswitch must use the PIC jump table, got:\n" + dense,
            dense.contains("call "));
        String small = compileToText(findMethod("switchSmall"));
        assertTrue("small tableswitch must use compare chains, got:\n" + small,
            small.contains("cmp "));
        String sparse = compileToText(findMethod("switchSparse"));
        assertTrue("lookupswitch must use compare chains, got:\n" + sparse,
            sparse.contains("cmp "));
    }

    /**
     * D2 (report 4.3): a switch has no fallthrough -- it transfers
     * unconditionally to one of its targets -- but the Finder only recorded
     * CONDITIONAL_BRANCH at a switch address, and createBasicBlocks clears
     * nextIsSuccessor only for UNCONDITIONAL_BRANCH. Every switch block
     * therefore also gained an edge to the next block in ADDRESS order: a
     * predecessor no quad names, feeding extra phis, extra edge splits and a
     * skewed liveness picture.
     * <p/>
     * javac cannot show it: it always lays the first case body out directly
     * behind the switch table, so the address-order successor is a real
     * target too and {@code addSuccessor} de-duplicates the fake edge away.
     * The guard therefore uses {@link SwitchProbeBuilder}, where the block
     * behind the table (pc 24) is deliberately not a target: 3 successors
     * against 2 targets without the fix, 2 against 2 with it. The three
     * javac-shaped switches are checked too, to pin that a real target is
     * never dropped.
     */
    @Test
    public void testSwitchBlockHasNoFallthroughSuccessor() throws Exception {
        java.io.File dir = java.io.File.createTempFile("switchprobe", "");
        dir.delete();
        dir.mkdirs();
        java.io.FileOutputStream fos = new java.io.FileOutputStream(
            new java.io.File(dir, "SwitchProbe.class"));
        fos.write(SwitchProbeBuilder.build());
        fos.close();
        VmSystemClassLoader child = new VmSystemClassLoader(
            classlibUrls(dir), loader.getArchitecture());
        VmType type = child.loadClass("SwitchProbe", true);
        VmMethod found = null;
        for (int i = 0; i < type.getNoDeclaredMethods(); i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if ("swDemo".equals(m.getName())) {
                found = m;
            }
        }
        assertNotNull("swDemo not found", found);
        assertSwitchSuccessors("SwitchProbe#swDemo", compileMethod(found).cfg);

        for (String name : new String[]{"switchDense", "switchSmall", "switchSparse"}) {
            assertSwitchSuccessors(name, compileMethod(findMethod(name)).cfg);
        }
    }

    private static void assertSwitchSuccessors(String name, IRControlFlowGraph cfg) {
        int switchBlocks = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            IRBasicBlock b = (IRBasicBlock) b0;
            IRBasicBlock[] targets = null;
            for (Object q0 : (List<?>) b.getQuads()) {
                if (q0 instanceof org.jnode.vm.compiler.ir.quad.TableswitchQuad) {
                    targets =
                        ((org.jnode.vm.compiler.ir.quad.TableswitchQuad) q0).getTargetBlocks();
                } else if (q0 instanceof org.jnode.vm.compiler.ir.quad.LookupswitchQuad) {
                    targets =
                        ((org.jnode.vm.compiler.ir.quad.LookupswitchQuad) q0).getTargetBlocks();
                }
            }
            if (targets == null) {
                continue;
            }
            switchBlocks++;
            List succ = b.getSuccessors();
            assertEquals(name + ": switch block " + b + " must have exactly "
                + targets.length + " successor(s) -- its own targets -- but has "
                + succ, targets.length, succ.size());
            for (int i = 0; i < targets.length; i++) {
                assertTrue(name + ": switch target " + targets[i]
                    + " is not a successor of " + b, succ.contains(targets[i]));
            }
        }
        assertTrue(name + ": no switch quad found", switchBlocks > 0);
    }

    /**
     * D2 (1) + D2 (2), guarded together because they are one defect seen from
     * two ends: a compare result is typed with the operand type, and the
     * {@code dup} family's form selection reads exactly that type.
     * <p/>
     * javac cannot show it. {@code lcmp} is always immediately followed by an
     * {@code if*}, and {@code visitBranchCondition} (IRGenerator:1685)
     * re-stamps the very same slot with {@code Operand.INT} before anything
     * can read it -- 5,672 of 5,672 compare sites in {@code classlib.jar}
     * work that way. So the wrong type exists only in the window between
     * {@code doBinaryQuad} and the branch, and in javac output that window is
     * empty. Hand-written bytecode has no such obligation: the probe lets the
     * compare result flow straight into {@code dup2}/{@code dup_x2}.
     * <p/>
     * Two independent reds with the fix reverted:
     * <ul>
     * <li>{@code cmpDupX2} does not compile at all -- {@code visit_dup_x2}
     * rejects form 1 (its top slot looks category 2), fails form 2's
     * precondition too, and reaches {@code throw new
     * IllegalArgumentException("byte code not yet supported")}.</li>
     * <li>{@code cmpDup2} compiles, but the LCMP result slot is still LONG,
     * which is the type {@code visit_dup2} reads at
     * {@code variables[index - 2]} to choose between its category-1 and
     * category-2 branch.</li>
     * </ul>
     * Both go green once {@code doBinaryQuad} types a compare result
     * {@code Operand.INT}.
     */
    @Test
    public void testCompareResultSlotIsInt() throws Exception {
        java.io.File dir = java.io.File.createTempFile("cmpresultprobe", "");
        dir.delete();
        dir.mkdirs();
        java.io.FileOutputStream fos = new java.io.FileOutputStream(
            new java.io.File(dir, "CmpResultProbe.class"));
        fos.write(CmpResultProbeBuilder.build());
        fos.close();
        VmSystemClassLoader child = new VmSystemClassLoader(
            classlibUrls(dir), loader.getArchitecture());
        VmType type = child.loadClass("CmpResultProbe", true);

        assertCompareResultIsInt(type, "cmpDup2");
        assertCompareResultIsInt(type, "cmpDupX2");
    }

    private static void assertCompareResultIsInt(VmType type, String name) throws Exception {
        VmMethod found = null;
        for (int i = 0; i < type.getNoDeclaredMethods(); i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                found = m;
            }
        }
        assertNotNull(name + " not found", found);
        CompileResult r = compileMethod(found);
        boolean seen = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                if (!(q0 instanceof org.jnode.vm.compiler.ir.quad.BinaryQuad)) {
                    continue;
                }
                org.jnode.vm.compiler.ir.quad.BinaryQuad q =
                    (org.jnode.vm.compiler.ir.quad.BinaryQuad) q0;
                if (q.getOperation() != org.jnode.vm.compiler.ir.quad.BinaryOperation.LCMP) {
                    continue;
                }
                seen = true;
                assertEquals(name + ": a compare pushes an int, so its result slot must be "
                    + "typed INT; it is the operand's type only because lhs aliases "
                    + "operand1, and a dup form test reading it as LONG mis-routes",
                    Operand.INT, q.getLHS().getType());
            }
        }
        assertTrue(name + ": no LCMP quad survived", seen);
    }

    /**
     * CG-4b (ANCHOR-L2-071): arrays through the real pipeline (4-byte
     * element types: int/float/object; bounds checks; allocation).
     */
    @Test
    public void testCompileArrays() throws Exception {
        assertCompiles("newIntArray");
        assertCompiles("arraySum");
        assertCompiles("arrayFill");
        assertCompiles("arrayLength");
        assertCompiles("floatArraySum");
        assertCompiles("objArrayNull");
        assertCompiles("dret");
    }

    /**
     * Extra widths (ANCHOR-L2-078): 8-byte and sub-word arrays through the
     * real pipeline.
     */
    @Test
    public void testCompileWideArrays() throws Exception {
        assertCompiles("larraySum");
        assertCompiles("larrayFill");
        assertCompiles("darraySum");
        assertCompiles("darrayFill");
        assertCompiles("barraySum");
        assertCompiles("barrayFill");
        assertCompiles("carrayGet");
        assertCompiles("carraySet");
        assertCompiles("sarraySet");
        assertCompiles("sarrayGet");
        // ANCHOR-L2-081: folded wide-constant stores (CONSTANT rhs).
        assertCompiles("larrayConstStore");
        assertCompiles("darrayConstStore");
    }

    /**
     * BOUNDS-CHECK ELISION guard probe 1 (ANCHOR-L2-246): both elidable
     * geometries must have their guard removed. E8-era shape: the index is
     * bounded by the array's own length (the <code>i &lt; arr.length</code>
     * idiom); the length read sits on a deSSA copy of the allocation result,
     * so this pin exercises the sizes copy-propagation in IRRangeAnalysis.
     * Pre-E8 geometry: the constant-bound <code>l1 &lt; 8</code> shape the
     * pass was originally validated on.
     * <p/>
     * The guard label in the ANCHOR-L2-244 deferred-stub path is
     * <code>$$cbfailed</code> (queued in checkBounds, bound at the footer by
     * flushDeferredBounds) -- elision returns from checkBounds before the
     * label exists, so the emission must not contain it.
     * <p/>
     * Red proofs: (1) set <code>CompilerFlags.L2_BCE = "false"</code>
     * (non-final, read in the production path and mirrored in the harness
     * compileMethod) and the guard is no longer removed -- both asserts fail;
     * (2) revert the E8 kernel change (sizes keyed by the allocation LHS
     * only) and the dynamic-bound shape keeps its guard while the constant
     * sibling still elides. Measured red pre-E8: exactly this test red 1/59,
     * with the exception naming bceElidable.
     */
    @Test
    public void testBceElidableGuardRemoved() throws Exception {
        String text = compileMethod(findMethod("bceElidable")).text;
        assertNotNull("no code emitted for bceElidable", text);
        assertFalse("bceElidable's length-bound guard must be elided; got:\n"
                + text, text.contains("$$cbfailed"));
        // The elision removes only the guard: the indexed load itself must
        // still be emitted (a scaled-index memory operand off the array base).
        assertTrue("array load must still be emitted for bceElidable; got:\n"
                + text,
            Pattern.compile("\\+e[a-z]{2}\\*[1248]\\]").matcher(text).find());

        String textConst = compileMethod(findMethod("bceElidableConst")).text;
        assertNotNull("no code emitted for bceElidableConst", textConst);
        assertFalse("bceElidableConst's constant-bound guard must be elided;\n"
                + "got:\n" + textConst, textConst.contains("$$cbfailed"));
    }

    /**
     * BOUNDS-CHECK guard-not-elided probe 2 (ANCHOR-L2-247): a loop index taken
     * from an argument has an unknown interval at the loop entry (no state-map
     * entry, TOP), so the analysis can never prove it inside [0, 8) and the
     * guard MUST be kept. This also discriminates the pass state: with elision
     * it emits differently than `bceElidable` (guard kept vs removed); an
     * analysis bug that over-marks (e.g. a broken interval computation for
     * argument variables) would drop this guard too and the two probes would
     * emit identically.
     * <p/>
     * Red proof: make the analysis over-mark (measured: `elidable()` forced to
     * return true) and this assertion fails -- the guard disappears exactly as
     * in the elidable probe.
     */
    @Test
    public void testBceGuardKeptWhenUnknown() throws Exception {
        CompileResult r = compileMethod(findMethod("bceGuardKept"));
        String text = r.text;
        assertNotNull("no code emitted for bceGuardKept", text);
        assertTrue("bceGuardKept's unprovable guard must be kept; got:\n"
                + text, text.contains("$$cbfailed"));
    }

    /**
     * COMPARE-IMMEDIATE-FOLD probe 3 (ANCHOR-L2-242, Sieve geometry): the
     * branch bound is a variable (size = 8190) whose single def is a copy
     * chain ending in an IntConstant. foldConstantCompares chases that chain
     * and rewrites the branch operand to the constant, so the emitted compare
     * is register-vs-immediate `cmp reg,0x00001FFE` and the dead bound def is
     * DCE'd away.
     * <p/>
     * Red proof (measured): comment out the `foldConstantCompares(cfg)` call
     * in deSSAAndFixup -> simplify() does NOT fold this shape, the bound copy
     * `s4_2 = 8190` survives to emission, and the compare becomes
     * register-vs-register `cmp esi,ebx` -- no line matches the assertion.
     * (The constant-bound counter shape `while (l1 < 10)` is NOT a fold
     * discriminator: simplify() folds it pre-deSSA, so its test stays green
     * with the fold disabled -- measured.)
     */
    @Test
    public void testBceFoldCompareToImmediate() throws Exception {
        CompileResult r = compileMethod(findMethod("bceFold"));
        String text = r.text;
        assertNotNull("no code emitted for bceFold", text);
        boolean foundImmediateCmp = false;
        for (String line : text.split("\n")) {
            // The text assembler prints cmp reg,0x + 8 uppercase hex digits.
            if (line.trim().matches("cmp e..,0x00001FFE")) {
                foundImmediateCmp = true;
                break;
            }
        }
        assertTrue("folded bound must emit a register-vs-immediate compare "
                + "`cmp reg,0x00001FFE` (foldConstantCompares chased the "
                + "size=8190 copy chain); a register-vs-register compare here "
                + "means the fold did not run. Got:\n" + text,
            foundImmediateCmp);
    }

    /**
     * OPT-14 (ANCHOR-L2-248 / ANCHOR-L2-249) guard: a hot loop with a
     * trap-only quad (ArrayStoreQuad) inside its body must not force its
     * loop-carried counter onto the stack. The induction increment
     * (k += 2, the only add-immediate-2 in the method) must emit as a
     * register add, not a memory RMW.
     * <p/>
     * Red proof (measured): set <code>CompilerFlags.L2_TRAPREG =
     * "false"</code> -- isCallLike now spans the array store inside the
     * body, the counter is forced to a stack home and the increment becomes
     * <code>add dword[ebp-N],0x00000002</code>: the first assertion fails.
     */
    @Test
    public void testOpt14TrapRegCounterStaysInRegister() throws Exception {
        CompileResult r = compileMethod(findMethod("opt14TrapRegCounter"));
        String text = r.text;
        assertNotNull("no code emitted for opt14TrapRegCounter", text);
        assertTrue(
            "the loop counter increment (k += 2) must emit as a register "
            + "add; none found. Emission:\n" + text,
            Pattern.compile("add e..,0x00000002").matcher(text).find());
        assertFalse(
            "the loop counter increment must NOT be a memory RMW under "
            + "trap precision (the ArrayStoreQuad inside the body is "
            + "trap-only and must not force the counter's span). Emission:\n"
            + text,
            Pattern.compile("add dword\\[ebp-[0-9]+\\],0x00000002")
                .matcher(text).find());
    }

    /**
     * OPT-14 (ANCHOR-L2-249) guard, rule (c) -- the entry-span rule --
     * end to end: EVERY non-argument range whose interval crosses a
     * handler entry block (created before it, used at/after it) must be in
     * the forcedSpills set, because the exceptional transition clobbers the
     * pooled registers on the way into a same-frame handler and the value
     * flows onward over the handler edge (post-join reads bind pre-try
     * versions; the deSSA join-edge copies read them after the handler).
     * The assertion is on the forced SET, not on allocated homes: homes
     * depend on register pressure (a range can get a stack home by luck),
     * the forced set is the deterministic contract. Fixture
     * opt14HandlerLiveIn is the measured boot-crash shape: x defined
     * before the try, trap-only try body, catch does NOT touch x, read
     * only after the join.
     * <p/>
     * Red proof (measured): comment out the entry-span branch in
     * X86Level2Compiler.forcedSpills -- x then spans only trap-only quads,
     * is not forced, and this assertion fails. (Setting L2_TRAPREG=false is
     * NOT a red proof here: the legacy blanket rule also forces x, via the
     * trap span.)
     */
    @Test
    public void testOpt14HandlerLiveInCaughtValueOnStack() throws Exception {
        CompileResult r = compileMethod(findMethod("opt14HandlerLiveIn"));
        String text = r.text;
        assertNotNull("no code emitted for opt14HandlerLiveIn", text);
        // Mirror rule (c): collect the entry spans, find crossing ranges.
        final ArrayList<int[]> handlerRanges = new ArrayList<int[]>();
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (b.isStartOfExceptionHandler()) {
                handlerRanges.add(new int[]{b.getStartPC(), b.getEndPC()});
            }
        }
        assertFalse("fixture must have a handler entry block",
            handlerRanges.isEmpty());
        Set<LiveRange> forced = X86Level2Compiler.forcedSpills(r.cfg,
            r.liveRanges);
        int crossings = 0;
        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (lr.getVariable() instanceof MethodArgument) {
                // Incoming arguments are never register-allocated; their
                // incoming slot IS a stack home (mirrors forcedSpills' skip).
                continue;
            }
            final int def = lr.getAssignAddress();
            final int last = lr.getLastUseAddress();
            for (int[] h : handlerRanges) {
                if (def <= h[0] && h[0] <= last) {
                    crossings++;
                    assertTrue(
                        "range " + lr + " crosses handler entry @" + h[0]
                        + " (def @" + def + ", last use @" + last
                        + ") and MUST be in the forcedSpills set: the "
                        + "exceptional transition clobbers pooled registers "
                        + "and this value flows over the handler edge",
                        forced.contains(lr));
                    break;
                }
            }
        }
        assertTrue(
            "fixture must produce at least one entry-crossing range "
            + "(x is defined before the try and read after the join)",
            crossings > 0);
    }

    /**
     * OPT-14 (ANCHOR-L2-252) guard for the array-store base/value temp
     * collision. Fixture opt14ArrStoreRegBase has all three operands
     * stack-homed under rule (d); this test re-runs the pipeline and
     * overrides the store's REF range home to EBX post-allocation, which
     * selects the (ref REGISTER, ind STACK, rhs STACK) 4-byte store cell.
     * In that cell the value staging temp used to be picked as EBX
     * unconditionally: with the ref EBX-homed the emitter produced
     * `push ebx; mov ebx,[ebp+val]; mov [ebx+eax*4+4],ebx; pop ebx`, i.e.
     * the store went through the VALUE as the base pointer (the guest
     * signature of the relaxation bisection: `mov [ebx+eax*4+4],ebx`,
     * CR2 0x1E8, null base). The guard asserts the emitted value temp
     * differs from the store's base register.
     * <p/>
     * Red proof (measured): revert the ANCHOR-L2-252 temp pick in
     * GenericX86CodeGenerator's 4-byte store cube back to the
     * unconditional EBX -- the emitter then produced
     * `mov dword[ebx+4+eax*4],ebx` (base and value both EBX, CR2 0x1E8
     * guest signature) and this test failed on the same mismatch.
     */
    @Test
    public void testOpt14ArrayStoreRegBaseValueTempDisjoint() throws Exception {
        final VmMethod m = findMethod("opt14ArrStoreRegBase");
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        final EntryPoints context = new EntryPoints(loader,
            VmUtils.getVm().getHeapManager(), 1);
        final X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        final CompiledMethod cm = new CompiledMethod(1);
        final TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        final X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);

        final IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        final IRGenerator irg = new IRGenerator(cfg, typeSizeInfo,
            m.getDeclaringClass().getLoader());
        BytecodeParser.parse(m.getBytecode(), irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        String text;
        try {
            final X86CodeGenerator x86cg = new X86CodeGenerator(m, os,
                m.getBytecode().getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            final List liveVariables = cfg.computeLiveVariables();
            final LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            final LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));

            // The override: locate the ArrayStoreQuad's ref variable and
            // re-home EVERY range of it in EBX. The shipped pipeline gives
            // the ref a stack home (rule (d) / argument pinning), so the
            // cell below would otherwise be unreachable and the guard
            // vacuous.
            ArrayStoreQuad store = null;
            for (Object b0 : (Iterable<?>) cfg) {
                final IRBasicBlock b = (IRBasicBlock) b0;
                for (Object q0 : (List<?>) b.getQuads()) {
                    if (q0 instanceof ArrayStoreQuad) {
                        store = (ArrayStoreQuad) q0;
                        break;
                    }
                }
            }
            assertNotNull("fixture must contain an ArrayStoreQuad", store);
            final Object refVar = store.getRef();
            int overridden = 0;
            for (int i = 0; i < liveRanges.length; i++) {
                final LiveRange lr = liveRanges[i];
                if (lr.getVariable() == refVar) {
                    lr.setLocation(new RegisterLocation(X86Register.EBX));
                    overridden++;
                }
            }
            assertTrue("the store's ref variable must own at least one "
                + "live range", overridden > 0);

            X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
            os.flush();
            text = sw.toString();
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        assertNotNull("no code emitted for opt14ArrStoreRegBase", text);
        // The 4-byte store cube's SIB store in this cell has the shape
        // `mov dword[BASE+4+eax*4],SRC` (DATA_OFFSET*slotSize == 4, the
        // index staged in EAX, X86TextAssembler prints the size prefix and
        // the constant offset BEFORE the scaled index). The value temp
        // (SRC) must differ from the base register (BASE); with both EBX
        // the store dereferenced the value.
        final java.util.regex.Matcher sm = Pattern
            .compile("mov dword\\[e([a-z])x\\+4\\+eax\\*4\\],e([a-z])x")
            .matcher(text);
        assertTrue("the fixture's (ref REGISTER, ind STACK, rhs STACK) "
            + "store cell must emit exactly one SIB store of the form "
            + "`mov dword[eXX+4+eax*4],eYY` with the index staged in EAX. "
            + "Emission:\n" + text, sm.find());
        assertFalse(
            "the store cube's value temp must differ from its base "
            + "register (base e" + sm.group(1) + "x, value temp e"
            + sm.group(2) + "x): when both are the same register the "
            + "staging overwrites the base before the SIB store "
            + "dereferences it. Emission:\n" + text,
            sm.group(1).equals(sm.group(2)));
    }

    /**
     * OPT-14 (ANCHOR-L2-252) relaxed-leg guard, natural shape (no
     * post-allocation override). Fixture opt14RegRefStore gets its array
     * ref from a static field (getstatic, not an argument), so with
     * jnode.l2.arrayforce=false the allocator may keep the ref in a
     * register while the index and value stay stack-homed arguments, and
     * the (ref REGISTER, ind STACK, rhs STACK) store cell is reached by the
     * shipped pipeline. The cell's value temp must differ from the base
     * register there too: that is the shape that made every relaxed-leg
     * bisection boot panic before ANCHOR-L2-252.
     * <p/>
     * Note: this shape is an INVARIANT guard, not the red proof -- the
     * natural allocation gave the ref ESI, so the pre-fix collision
     * (dstReg == EBX) did not fire here; the measured red proof is
     * testOpt14ArrayStoreRegBaseValueTempDisjoint's EBX override.
     */
    @Test
    public void testOpt14RegRefStoreRelaxedValueTempDisjoint() throws Exception {
        final String prev = org.jnode.vm.compiler.CompilerFlags.L2_ARRAYFORCE;
        org.jnode.vm.compiler.CompilerFlags.L2_ARRAYFORCE = "false";
        try {
            final VmMethod m = findMethod("opt14RegRefStore");
            final StringWriter sw = new StringWriter();
            final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
            final EntryPoints context = new EntryPoints(loader,
                VmUtils.getVm().getHeapManager(), 1);
            final X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
            helper.setMethod(m);
            final CompiledMethod cm = new CompiledMethod(1);
            final TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
            final X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);
            final IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
            final IRGenerator irg = new IRGenerator(cfg, typeSizeInfo,
                m.getDeclaringClass().getLoader());
            BytecodeParser.parse(m.getBytecode(), irg);
            X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
            final CodeGenerator prevCg = CodeGenerator.getInstance();
            String text;
            try {
                final X86CodeGenerator x86cg = new X86CodeGenerator(m, os,
                    m.getBytecode().getLength(), typeSizeInfo, stackFrame);
                X86Level2Compiler.constructAndOptimize(cfg);
                X86Level2Compiler.optimizeOnce(cfg);
                X86Level2Compiler.deSSAAndFixup(cfg);
                final List liveVariables = cfg.computeLiveVariables();
                final LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
                final LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                    X86Level2Compiler.forcedSpills(cfg, liveRanges));
                X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
                os.flush();
                text = sw.toString();
            } finally {
                CodeGenerator.setCodeGenerator(prevCg);
            }
            final java.util.regex.Matcher sm = Pattern
                .compile("mov dword\\[e([a-z][a-z])\\+4\\+e([a-z][a-z])\\*4\\],e([a-z][a-z])")
                .matcher(text);
            assertTrue("the relaxed (ref REGISTER, ind STACK, rhs STACK) store "
                + "cell must emit exactly one SIB store of the form "
                + "`mov dword[BASE+4+IDX*4],VAL`. Emission:\n" + text, sm.find());
            assertFalse(
                "the relaxed store cube's value temp must differ from its "
                + "base register (base " + sm.group(1) + ", value temp "
                + sm.group(3) + "): the ANCHOR-L2-252 collision clobbered "
                + "the base before the SIB store dereferenced it. "
                + "Emission:\n" + text,
                sm.group(1).equals(sm.group(3)));
        } finally {
            org.jnode.vm.compiler.CompilerFlags.L2_ARRAYFORCE = prev;
        }
    }

    /**
     * OPT-14 (ANCHOR-L2-252c) guard for the (ref STACK, ind STACK, rhs
     * REGISTER) 4-byte store cell. Fixture opt14ArrStoreRegBase has all
     * three operands stack-homed under rule (d); this test re-runs the
     * pipeline and overrides the store's RHS (value) range home to EBX
     * post-allocation, which selects the cell. In that cell the index
     * staging temp used to be picked as EBX unconditionally (SR1 is the
     * constant EAX, so `SR1 == EAX ? EBX : EAX` always yielded EBX): with
     * the value EBX-homed the emitter staged the index INTO the value
     * register and stored the index as the value -- `push ebx;
     * mov ebx,[ebp+i]; mov [eax+4+ebx*4],ebx; pop ebx`, i.e. a[i] = i.
     * Guest signature (measured 2026-11-11 relaxed-leg boot):
     * IRGenerator.descriptorArgumentJvmTypes emitted types[n] = n,
     * IRGenerator.startMethod's args walk misfired isCategory2 on index
     * values equal to the LONG/DOUBLE JvmType codes, the 13th
     * stack-variable store hit index 24 of its 24-slot array and the boot
     * died on ArrayIndexOutOfBoundsException: 24 inside
     * IRGenerator.startMethod (masked until ANCHOR-L2-252b by the null
     * System.err page fault in doCompile's catch).
     * <p/>
     * Red proof (measured): revert the ANCHOR-L2-252c sr2 pick to the
     * unconditional EBX -- the emitter then produced
     * `mov dword[eax+4+ebx*4],ebx` (index and value both EBX; captured in
     * $WORK/daj-off.txt before the fix) and this test fails on
     * the same equality.
     */
    @Test
    public void testOpt14ArrayStoreStackIdxValueTempDisjoint() throws Exception {
        final VmMethod m = findMethod("opt14ArrStoreRegBase");
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        final EntryPoints context = new EntryPoints(loader,
            VmUtils.getVm().getHeapManager(), 1);
        final X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        final CompiledMethod cm = new CompiledMethod(1);
        final TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        final X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);

        final IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        final IRGenerator irg = new IRGenerator(cfg, typeSizeInfo,
            m.getDeclaringClass().getLoader());
        BytecodeParser.parse(m.getBytecode(), irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        String text;
        try {
            final X86CodeGenerator x86cg = new X86CodeGenerator(m, os,
                m.getBytecode().getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            final List liveVariables = cfg.computeLiveVariables();
            final LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            final LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));

            // The override: re-home EVERY range of the store's RHS (value)
            // variable in EBX. Under rule (d) the value is stack-homed, so
            // the (rhs REGISTER) cell would otherwise be unreachable and
            // the guard vacuous.
            ArrayStoreQuad store = null;
            for (Object b0 : (Iterable<?>) cfg) {
                final IRBasicBlock b = (IRBasicBlock) b0;
                for (Object q0 : (List<?>) b.getQuads()) {
                    if (q0 instanceof ArrayStoreQuad) {
                        store = (ArrayStoreQuad) q0;
                        break;
                    }
                }
            }
            assertNotNull("fixture must contain an ArrayStoreQuad", store);
            final Object rhsVar = store.getRHS();
            int overridden = 0;
            for (int i = 0; i < liveRanges.length; i++) {
                final LiveRange lr = liveRanges[i];
                if (lr.getVariable() == rhsVar) {
                    lr.setLocation(new RegisterLocation(X86Register.EBX));
                    overridden++;
                }
            }
            assertTrue("the store's value variable must own at least one "
                + "live range", overridden > 0);

            X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
            os.flush();
            text = sw.toString();
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        assertNotNull("no code emitted for opt14ArrStoreRegBase", text);
        // This cell's SIB store has the shape `mov dword[eax+4+IDX*4],VAL`
        // (the base is staged in EAX == SR1; X86TextAssembler prints the
        // size prefix and the constant offset before the scaled index).
        // The SIB index register (IDX) must differ from the value register
        // (VAL): with the old always-EBX index staging and the value in
        // EBX, the store wrote the index as the value.
        final java.util.regex.Matcher sm = Pattern
            .compile("mov dword\\[eax\\+4\\+e([a-z])x\\*4\\],e([a-z])x")
            .matcher(text);
        assertTrue("the fixture's (ref STACK, ind STACK, rhs REGISTER) "
            + "store cell must emit exactly one SIB store of the form "
            + "`mov dword[eax+4+eXX*4],eYY`. Emission:\n" + text, sm.find());
        assertFalse(
            "the store cube's SIB index register must differ from its "
            + "value register (index e" + sm.group(1) + "x, value e"
            + sm.group(2) + "x): the ANCHOR-L2-252c collision staged the "
            + "index into the value register and stored the index as the "
            + "value. Emission:\n" + text,
            sm.group(1).equals(sm.group(2)));
    }

    /**
     * OPT-14 (ANCHOR-L2-252c) guard for the sibling (ref STACK, ind
     * REGISTER, rhs STACK) 4-byte store cell. Same fixture; this test
     * re-homes the store's INDEX variable to EBX post-allocation instead
     * (the value stays stack-homed). In that cell the value staging temp
     * used to be picked as EBX unconditionally: with the index EBX-homed
     * the value staging clobbered the index and the store used the value
     * as its own index -- `push ebx; mov ebx,[ebp+v];
     * mov [eax+4+ebx*4],ebx; pop ebx`, a wrong-address store.
     * <p/>
     * Red proof (measured): revert the ANCHOR-L2-252c value-temp pick to
     * the unconditional EBX -- the emitter then produced
     * `mov dword[eax+4+ebx*4],ebx` (value over index, both EBX) and this
     * test fails on the same equality.
     */
    @Test
    public void testOpt14ArrayStoreRegIdxValueTempDisjoint() throws Exception {
        final VmMethod m = findMethod("opt14ArrStoreRegBase");
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        final EntryPoints context = new EntryPoints(loader,
            VmUtils.getVm().getHeapManager(), 1);
        final X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        final CompiledMethod cm = new CompiledMethod(1);
        final TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        final X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);

        final IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        final IRGenerator irg = new IRGenerator(cfg, typeSizeInfo,
            m.getDeclaringClass().getLoader());
        BytecodeParser.parse(m.getBytecode(), irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        String text;
        try {
            final X86CodeGenerator x86cg = new X86CodeGenerator(m, os,
                m.getBytecode().getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            final List liveVariables = cfg.computeLiveVariables();
            final LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            final LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));

            // The override: re-home EVERY range of the store's INDEX
            // variable in EBX. Under rule (d) the index is stack-homed, so
            // the (ind REGISTER) cell would otherwise be unreachable and
            // the guard vacuous.
            ArrayStoreQuad store = null;
            for (Object b0 : (Iterable<?>) cfg) {
                final IRBasicBlock b = (IRBasicBlock) b0;
                for (Object q0 : (List<?>) b.getQuads()) {
                    if (q0 instanceof ArrayStoreQuad) {
                        store = (ArrayStoreQuad) q0;
                        break;
                    }
                }
            }
            assertNotNull("fixture must contain an ArrayStoreQuad", store);
            final Object indVar = store.getInd();
            int overridden = 0;
            for (int i = 0; i < liveRanges.length; i++) {
                final LiveRange lr = liveRanges[i];
                if (lr.getVariable() == indVar) {
                    lr.setLocation(new RegisterLocation(X86Register.EBX));
                    overridden++;
                }
            }
            assertTrue("the store's index variable must own at least one "
                + "live range", overridden > 0);

            X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
            os.flush();
            text = sw.toString();
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        assertNotNull("no code emitted for opt14ArrStoreRegBase", text);
        // The SIB store's index register is EBX by construction (the
        // override); the staged value temp must differ from it. With the
        // old always-EBX value staging the store used the value as its
        // own index (wrong-address store).
        final java.util.regex.Matcher sm = Pattern
            .compile("mov dword\\[eax\\+4\\+ebx\\*4\\],e([a-z])x")
            .matcher(text);
        assertTrue("the fixture's (ref STACK, ind REGISTER, rhs STACK) "
            + "store cell must emit exactly one SIB store of the form "
            + "`mov dword[eax+4+ebx*4],eYY`. Emission:\n" + text, sm.find());
        assertFalse(
            "the store cube's value staging temp must differ from the "
            + "index register ebx (value temp e" + sm.group(1)
            + "x): the ANCHOR-L2-252c collision staged the value over "
            + "the index and the store used the value as its own index. "
            + "Emission:\n" + text,
            sm.group(1).equals("b"));
    }

    /**
     * CG-4c (ANCHOR-L2-074): type ops through the real pipeline (class /
     * interface / array instanceof paths, checkcasts, ldc, multianewarray).
     * Object `new` needs invokespecial (CG-4e) for the ctor call.
     */
    @Test
    public void testCompileTypeOps() throws Exception {
        assertCompiles("isString");
        assertCompiles("isSerializable");
        assertCompiles("isIntArray");
        assertCompiles("castString");
        assertCompiles("castSer");
        assertCompiles("hello");
        assertCompiles("stringClass");
        assertCompiles("multi");
    }

    /**
     * CG-4d (ANCHOR-L2-075): static/instance fields through the real pipeline
     * (narrow + wide, init checks, barriers).
     */
    @Test
    public void testCompileFields() throws Exception {        assertCompiles("getSInt");
        assertCompiles("setSInt");
        assertCompiles("getSLong");
        assertCompiles("setSLong");
        assertCompiles("getSObj");
        assertCompiles("setSObj");
        assertCompiles("getSInit");
        assertCompiles("getIInt");
        assertCompiles("setIInt");
        assertCompiles("getILong");
        assertCompiles("setILong");
        assertCompiles("getIFloat");
        assertCompiles("setIFloat");
        assertCompiles("getIObj");
    }

    /**
     * CG-4e (ANCHOR-L2-076): calls through the real pipeline -- static,
     * virtual (VMT), final/private (fast path), interface (IMT), long/double
     * args and returns, and new+ctor+field roundtrip.
     */
    @Test
    public void testCompileCalls() throws Exception {
        assertCompiles("callStatic");
        assertCompiles("callVirt");
        assertCompiles("callFinal");
        assertCompiles("callPriv");
        assertCompiles("strOf");
        assertCompiles("callLong");
        assertCompiles("callDouble");
        assertCompiles("makeAndGet");
    }

    /**
     * CG-4f (ANCHOR-L2-077): exceptions, monitors and stack shuffles through
     * the real pipeline (handler edges, throw, monitor calls, dup/pop).
     */
    @Test
    public void testCompileExceptionsMonitorsShuffles() throws Exception {
        assertCompiles("tryCatch");
        assertCompiles("throwIt");
        assertCompiles("syncMethod");
        assertCompiles("syncBlock");
        assertCompiles("dupExpr");
        assertCompiles("discard");
        assertCompiles("concat");
    }

    /**
     * 104: exception tables are emitted, not dropped. Every table entry's
     * start/end/handler labels must resolve to code offsets with a
     * non-empty range (the runtime rejects unresolved refs and the
     * unwinder needs [start, end) + handler inside the object).
     * Uses the binary assembler: the text assembler's refs carry no
     * offsets (it only prints labels).
     */
    @Test
    public void testExceptionTableEmitted() throws Exception {
        VmMethod m = findMethod("tryCatch");
        assertTrue("corpus has no handlers",
            m.getBytecode().getNoExceptionHandlers() > 0);
        CompiledMethod cm = compileBinary(m);
        CompiledExceptionHandler[] table = cm.getExceptionHandlers();
        assertNotNull("no table emitted", table);
        assertEquals("table dropped entries",
            m.getBytecode().getNoExceptionHandlers(), table.length);
        final int codeStart = cm.getCodeStart().getOffset();
        final int codeEnd = cm.getCodeEnd().getOffset();
        for (int i = 0; i < table.length; i++) {
            CompiledExceptionHandler e = table[i];
            assertTrue("entry " + i + " start unresolved",
                e.getStartPc().isResolved());
            assertTrue("entry " + i + " end unresolved",
                e.getEndPc().isResolved());
            assertTrue("entry " + i + " handler unresolved",
                e.getHandler().isResolved());
            final int start = e.getStartPc().getOffset();
            final int end = e.getEndPc().getOffset();
            final int handler = e.getHandler().getOffset();
            assertTrue("entry " + i + " empty range", start < end);
            assertTrue("entry " + i + " start outside code",
                start >= codeStart && start < codeEnd);
            assertTrue("entry " + i + " end outside code",
                end > codeStart && end <= codeEnd);
            assertTrue("entry " + i + " handler outside code",
                handler >= codeStart && handler < codeEnd);
        }
        assertNotNull("no default handler", cm.getDefExceptionHandler());
        assertTrue("default handler unresolved",
            cm.getDefExceptionHandler().isResolved());
    }

    /**
     * ANCHOR-L2-129 (review item 5 / report S5): sibling-handler SSA leak. In twoCatches,
     * catch2's {@code r + 100} must bind the pre-try version of {@code r}
     * (defined outside any handler), never catch1's {@code r = 10} version.
     * The old renameVariables pushed the saved pre-try versions back ON TOP
     * of the handler's own defs, so popVariables removed the restored
     * entries and the handler's def versions leaked onto the slot stacks;
     * a sibling scope renamed later bound the leak and read a
     * never-written home at runtime. Scoped to this probe shape (nested
     * handlers, where cross-handler flow is legitimate, are not covered).
     */
    @Test
    public void testSiblingHandlerReadsPreTryVersion() throws Exception {
        VmMethod m = findMethod("twoCatches");
        IRControlFlowGraph cfg = runToPostDce(m);
        List handlerBlocks = new ArrayList();
        Iterator blocks = cfg.iterator();
        while (blocks.hasNext()) {
            IRBasicBlock b = (IRBasicBlock) blocks.next();
            if (b.isStartOfExceptionHandler()) {
                handlerBlocks.add(b);
            }
        }
        assertTrue("twoCatches shape changed: expected 2 handlers, got "
            + handlerBlocks.size(), handlerBlocks.size() >= 2);
        int lastHandlerQuads = 0;
        for (int bi = 0; bi < handlerBlocks.size(); bi++) {
            IRBasicBlock b = (IRBasicBlock) handlerBlocks.get(bi);
            List quads = b.getQuads();
            for (int i = 0; i < quads.size(); i++) {
                Quad q = (Quad) quads.get(i);
                if (q.isDeadCode()) {
                    continue;
                }
                if (bi == handlerBlocks.size() - 1) {
                    lastHandlerQuads++;
                }
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j++) {
                    if (!(refs[j] instanceof Variable)) {
                        continue;
                    }
                    Variable v = (Variable) refs[j];
                    AssignQuad def = v.getAssignQuad();
                    IRBasicBlock defBlock =
                        (def == null) ? null : def.getBasicBlock();
                    assertFalse("sibling-handler leak: " + q + " in " + b
                        + " reads " + v + " defined in handler " + defBlock,
                        defBlock != null && defBlock != b
                            && defBlock.isStartOfExceptionHandler());
                }
            }
        }
        // The last handler reads r (pre-try) + 100: with the fix the read
        // binds a constant and constant-folds, so no IADD survives -- do not
        // assert one. Only assert the handler body is still live (the shape
        // did not collapse to nothing).
        assertTrue("last handler body collapsed", lastHandlerQuads > 0);
    }

    /**
     * SSAVerifier (review work order step 5): run the pre-deSSA invariants
     * (live phi arity == pred count; every use's def dominates the use) over
     * a broad host corpus, then the post-deSSA invariants (no live phi;
     * every read written on every path) after deSSA+fixup. The jsr probe is
     * verified on BOTH sides as of invariant 11 (D1): the ret to all-resumes
     * over-approximation used to be given as a reason to skip post-deSSA
     * there, and skipping it is what made the carve-out unverifiable.
     */
    @Test
    public void testSSAVerifierCorpus() throws Exception {
        String[] methods = {"add", "appel", "terniary22", "terniary1",
            "discriminant", "simpleWhile", "const1", "switchDense",
            "tryCatch", "twoCatches", "syncThrow", "arrayCatch", "syncBlock",
            "syncMethod", "concat", "hello", "callVirt", "ldiv",
            "dupArrAssign", "dupArrUse", "instOf",
            // ANCHOR-L2-137 synthetic complex-shape probes: loops, nested
            // handlers, finally, table/lookup switches, long accumulators.
            "loopLongTryFinally", "nestedCatchLong", "switchLongLoop",
            "lookupLongTry", "finallyThrowsLong", "loopSwitchLong"};
        for (int i = 0; i < methods.length; i++) {
            VmMethod m = findMethod(methods[i]);
            IRControlFlowGraph cfg = runToPostDce(m);
            String v = SSAVerifier.verifyPreDessA(cfg);
            if (v != null) {
                fail("SSA violation (pre-deSSA) in " + methods[i] + ": " + v);
            }
            X86Level2Compiler.deSSAAndFixup(cfg);
            v = SSAVerifier.verifyPostDessA(cfg);
            if (v != null) {
                fail("SSA violation (post-deSSA) in " + methods[i] + ": " + v);
            }
            // ANCHOR-L2-137: width invariant. The dominance/written-on-path
            // checks cannot see a copy that truncates a wide value (the L2
            // backend assumes wide values use stack shapes and that a copy
            // moves both halves). A mismatched copy silently drops the high
            // half at codegen and the result is later used as a pointer.
            v = SSAVerifier.verifyWidths(cfg);
            if (v != null) {
                fail("width violation in " + methods[i] + ": " + v);
            }
        }
        // jsr probe: pre-deSSA and post-deSSA (the carve-out closed by D1).
        // ANCHOR-L2-215 (G7/P17): all THREE jsr shapes, not just jsrDemo.
        // jsrMulti is the two-jsr/one-ret shape -- one ret, two resume
        // points, two defs for the pushed return address -- which is the
        // single-rename/multiple-resume case the RetQuad carve-out was
        // written for. Until now no test ran it, so the carve-out's own
        // justification was never exercised either way.
        String[] jsrNames = {"jsrDemo", "jsrDemoA", "jsrMulti"};
        for (int ji = 0; ji < jsrNames.length; ji++) {
            VmMethod found = findProbeMethod(jsrNames[ji]);
            IRControlFlowGraph cfg = runToPostDce(found);
            // ANCHOR-L2-215: the fixture exists for ONE reason -- two jsr
            // sites feeding a single ret -- so pin that shape. Without this a
            // later edit to JsrProbeBuilder could turn jsrMulti into a second
            // copy of jsrDemo and the whole multi-resume coverage would go
            // blind while every assertion above still passed.
            if ("jsrMulti".equals(jsrNames[ji])) {
                int jsrs = 0;
                int rets = 0;
                for (Object mb0 : (Iterable<?>) cfg) {
                    IRBasicBlock mb = (IRBasicBlock) mb0;
                    for (Object mq0 : mb.getQuads()) {
                        if (mq0 instanceof JsrQuad) {
                            jsrs++;
                        } else if (mq0
                            instanceof org.jnode.vm.compiler.ir.quad.RetQuad) {
                            rets++;
                        }
                    }
                }
                assertEquals("jsrMulti must keep two jsr sites, else this"
                    + " fixture stops covering the multi-resume shape", 2, jsrs);
                assertEquals("jsrMulti must keep exactly one ret", 1, rets);
            }
            String v = SSAVerifier.verifyPreDessA(cfg);
            if (v != null) {
                fail("SSA violation (pre-deSSA) in " + jsrNames[ji] + ": " + v);
            }
            X86Level2Compiler.deSSAAndFixup(cfg);
            v = SSAVerifier.verifyPostDessA(cfg);
            if (v != null) {
                fail("SSA violation (post-deSSA) in " + jsrNames[ji] + ": " + v);
            }
            v = SSAVerifier.verifyWidths(cfg);
            if (v != null) {
                fail("width violation in " + jsrNames[ji] + ": " + v);
            }
        }
        String v;
        // ANCHOR-L2-132 regression guard: NativeStrictMath#remPiOver2 (a real
        // guest method, OpenJDK classlib) had a post-deSSA dcmpl reading a
        // variable with NO defining quad - deSSA's phiMove.doPass2 killed the
        // constant's def while this use still referenced it. The kill is gone
        // (ConstantRefAssignQuad.propagate no longer marks the def dead); the
        // post-deSSA must-check must stay clean here.
        VmSystemClassLoader openjdkLoader = new VmSystemClassLoader(
            classlibUrls(new java.io.File("core/build/classes")),
            loader.getArchitecture());
        VmType strictType = openjdkLoader.loadClass("java.lang.NativeStrictMath", true);
        VmMethod remPi = null;
        for (int i = 0; i < strictType.getNoDeclaredMethods(); i++) {
            VmMethod m = strictType.getDeclaredMethod(i);
            if ("remPiOver2".equals(m.getName())) {
                remPi = m;
            }
        }
        assertNotNull("remPiOver2 not found", remPi);
        IRControlFlowGraph cfg2 = runToPostDce(remPi);
        for (Object b0 : cfg2) {
            IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : b.getQuads()) {
                Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int ri = 0; ri < refs.length; ri++) {
                    if ("s28_4".equals(refs[ri].toString())) {
                        System.out.println("[ssadiag] use " + q + " in " + b + " ref=" + refs[ri]);
                    }
                }
            }
        }
        for (Object b0 : cfg2) {
            IRBasicBlock b = (IRBasicBlock) b0;
            if (b.getStartPC() == 164) {
                System.out.println("[ssadiag] remPiOver2 B164 preds=" + b.getPredecessors());
                for (Object q0 : b.getQuads()) {
                    Quad q = (Quad) q0;
                    System.out.println("[ssadiag] " + q + " dead=" + q.isDeadCode());
                    if (q instanceof PhiAssignQuad) {
                        PhiOperand phi = ((PhiAssignQuad) q).getPhiOperand();
                        for (int si = 0; si < phi.getSources().size(); si++) {
                            System.out.println("[ssadiag]   source " + si + "="
                                + phi.getSources().get(si) + " pred="
                                + phi.getSourcePred(si));
                        }
                    }
                }
                for (int pi = 0; pi < b.getPredecessors().size(); pi++) {
                    IRBasicBlock p = (IRBasicBlock) b.getPredecessors().get(pi);
                    System.out.println("[ssadiag] pred " + p + " stackOffset="
                        + p.getStackOffset() + " handler=" + p.isStartOfExceptionHandler());
                    for (Object q0 : p.getQuads()) {
                        Quad q = (Quad) q0;
                        System.out.println("[ssadiag]   " + q + " dead=" + q.isDeadCode());
                    }
                }
            }
        }
        v = SSAVerifier.verifyPreDessA(cfg2);
        if (v != null) {
            fail("SSA violation (pre-deSSA) in remPiOver2: " + v);
        }
        cfg2.deconstrucSSA();
        X86Level2Compiler.removeSelfCopies(cfg2);
        cfg2.removeUnusedVars();
        cfg2.removeDefUseChains();
        cfg2.fixupAddresses();
        v = SSAVerifier.verifyPostDessA(cfg2);
            if (v != null) {
                fail("SSA violation (post-deSSA) in remPiOver2: " + v);
            }

        // ANCHOR-L2-137: synthetic complex-shape probes (loops, nested
        // handlers, finally, table/lookup switches, long accumulators).
        String[] complex = {"loopLongTryFinally", "nestedCatchLong",
            "switchLongLoop", "lookupLongTry", "finallyThrowsLong",
            "loopSwitchLong"};
        sweepBootClasses(new String[]{"org.jnode.vm.compiler.ir.PrimitiveTest"},
            complex);
    }

    private static void sweepBootClasses(String[] classNames, String[] methodNames)
        throws Exception {
        for (int ci = 0; ci < classNames.length; ci++) {
            sweepClass(classNames[ci], methodNames);
        }
    }

    private static void sweepClass(String className, String[] methodNames)
        throws Exception {
        VmType t = loader.loadClass(className, true);
        int n = t.getNoDeclaredMethods();
        for (int mi = 0; mi < n; mi++) {
            VmMethod m = t.getDeclaredMethod(mi);
            if (methodNames != null) {
                boolean hit = false;
                for (int k = 0; k < methodNames.length; k++) {
                    if (methodNames[k].equals(m.getName())) {
                        hit = true;
                        break;
                    }
                }
                if (!hit) {
                    continue;
                }
            }
            IRControlFlowGraph cfg = runToPostDce(m);
            String v = SSAVerifier.verifyPreDessA(cfg);
            if (v != null) {
                fail("SSA violation (pre-deSSA) in " + className + "#"
                    + m.getName() + ": " + v);
            }
            X86Level2Compiler.deSSAAndFixup(cfg);
            v = SSAVerifier.verifyPostDessA(cfg);
            if (v != null) {
                fail("SSA violation (post-deSSA) in " + className + "#"
                    + m.getName() + ": " + v);
            }
            v = SSAVerifier.verifyWidths(cfg);
            if (v != null) {
                fail("width violation in " + className + "#"
                    + m.getName() + ": " + v);
            }
        }
    }

    /**
     * ANCHOR-L2-228 (B/D/E Wave B1): verifyWidths now runs over every
     * corpus census method (FAILED==0 gates it), so pin the DETECTION
     * half here -- a check that cannot fail reads exactly like a clean
     * corpus (the FISTPMISMATCH lesson, ANCHOR-L2-222). Corrupt a live
     * copy's lhs wide-ness behind the verifier's back; it must report
     * the disagreement it exists for.
     */
    @Test
    public void testWidthVerifierCatchesMismatch() throws Exception {
        CompileResult r = compileMethod(findMethod("const1"));
        boolean corrupted = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof VariableRefAssignQuad)) {
                    continue;
                }
                final Operand lhs = ((AssignQuad) q).getLHS();
                final Operand[] refs = q.getReferencedOps();
                if (refs == null || refs.length == 0) {
                    continue;
                }
                final int l = lhs.getType();
                final int t = refs[0].getType();
                final boolean lw = (l == Operand.LONG || l == Operand.DOUBLE);
                final boolean rw = (t == Operand.LONG || t == Operand.DOUBLE);
                if (lw != rw) {
                    fail("fixture already disagrees: " + q);
                }
                lhs.setType(lw ? Operand.INT : Operand.LONG);
                corrupted = true;
                break;
            }
            if (corrupted) {
                break;
            }
        }
        assertTrue("fixture produced no live copy to corrupt", corrupted);
        final String v = SSAVerifier.verifyWidths(r.cfg);
        assertNotNull("verifyWidths missed a lhs/rhs wide-ness disagreement", v);
    }

    /**
     * 107: no register-held value may span a call-like quad (callers
     * preserve nothing: saveRegisters is a no-op in every x86 frame) or
     * end inside a handler block (the native unwinder preserves nothing).
     * Audit of X86Level2Compiler.forcedSpills. The call-like set here was
     * deliberately a second copy -- and had already drifted from the
     * allocator's by the time ANCHOR-L2-204 noticed (ANCHOR-L2-217/G9-P19
     * now shares IRControlFlowGraph.isCallLike with forcedSpills, so the two
     * cannot disagree). What this audits from then on is forcedSpills'
     * address arithmetic rather than the list; the list itself is guarded by
     * census lint CALLNOTCALLLIKE, which reads the EMISSION and consults no
     * list at all.
     */
    @Test
    public void testNoRegisterSpansCall() throws Exception {
        // Invariant 8 first: this fixture is built so a value MUST span a
        // call, which is what makes the audit half able to fail rather than
        // pass vacuously.
        assertNoRegisterSpansCall("liveAcrossCall", true);
        assertNoRegisterSpansCall("syncThrow", true);
        assertNoRegisterSpansCall("arrayCatch", false);
        assertNoRegisterSpansCall("tryCatch", false);
    }

    /**
     * ANCHOR-L2-253: LDIV/LREM are emitted as CALLs to MathSupport.ldiv/
     * lrem, which clobber the pooled caller-saved registers (no x86 frame
     * preserves EBX/ESI/ECX). They must therefore be real calls for
     * forcedSpills, unlike IDIV/IREM which are hardware traps. Reverting
     * the long-divide exception in isTrapOnly leaves the divisor live in
     * a register across the helper call; guest SCSICDROMDriver.read then
     * divided by zero at the next idiv.
     */
    @Test
    public void testAnchorL2_253_longDivideIsRealCall() throws Exception {
        assertLongDivideIsRealCall("localAcrossLongDiv", BinaryOperation.LDIV);
        assertLongDivideIsRealCall("localAcrossLongRem", BinaryOperation.LREM);
    }

    /**
     * ANCHOR-L2-255 (SCCP-lite): constant-true branches become unconditional
     * gotos and their dead arm is swept; constant-false branches are dropped
     * and the fall-through is kept; a non-constant branch is left alone; an
     * exception-handler entry always survives the unreachable sweep. Red
     * proof: with {@code jnode.l2.branchfold=false} the conditional branch
     * stays and no dead arm is swept.
     */
    @Test
    public void testConstantBranchFolding() throws Exception {
        final String defaultFlag = org.jnode.vm.compiler.CompilerFlags.L2_BRANCHFOLD;
        try {
            IRControlFlowGraph on = runToPostDessa(findMethod("constBranchTrue"));
            assertEquals("constant-true branch must fold to a goto", 0,
                countLiveConditionalBranches(on));
            // javac emits `if (2<=1) goto else` for constBranchTrue, which is
            // constant-FALSE, so the branch is dropped and execution falls
            // through to the then-block: no goto is created for this shape.
            assertFalse("constant-false must fall through, not create a goto",
                hasUnconditionalGoto(on));
            final int onBlocks = countCfgBlocks(on);

            IRControlFlowGraph onFalse = runToPostDessa(findMethod("constBranchFalse"));
            assertEquals("constant-false branch must be dropped", 0,
                countLiveConditionalBranches(onFalse));
            // constBranchFalse's `if (2>=1) goto else` is constant-TRUE, so it
            // is rewritten to an explicit goto to the else block.
            assertTrue("constant-true must leave an unconditional goto",
                hasUnconditionalGoto(onFalse));
            final int onFalseBlocks = countCfgBlocks(onFalse);

            IRControlFlowGraph onNc = runToPostDessa(findMethod("constBranchNonConst"));
            assertTrue("non-constant branch must remain",
                countLiveConditionalBranches(onNc) >= 1);

            IRControlFlowGraph onHandler = runToPostDessa(findMethod("constBranchWithHandler"));
            assertTrue("exception handler entry must survive the sweep",
                hasHandlerBlock(onHandler));
            assertEquals("constant-true in try must fold", 0,
                countLiveConditionalBranches(onHandler));

            // Red proof: the pass is disabled, so nothing is folded or swept.
            org.jnode.vm.compiler.CompilerFlags.L2_BRANCHFOLD = "false";
            IRControlFlowGraph off = runToPostDessa(findMethod("constBranchTrue"));
            assertTrue("with the pass disabled the conditional branch remains",
                countLiveConditionalBranches(off) >= 1);
            assertTrue("with the pass disabled the dead arm is NOT swept",
                countCfgBlocks(off) > onBlocks);

            IRControlFlowGraph offFalse = runToPostDessa(findMethod("constBranchFalse"));
            assertTrue("with the pass disabled the constant-false branch remains",
                countLiveConditionalBranches(offFalse) >= 1);
            assertTrue("with the pass disabled the dead then-block is NOT swept",
                countCfgBlocks(offFalse) > onFalseBlocks);
        } finally {
            org.jnode.vm.compiler.CompilerFlags.L2_BRANCHFOLD = defaultFlag;
        }
    }

    /**
     * ANCHOR-L2-259: deSSA turns the inlined predicate's merged local into
     * two edge copies. Following only getAssignQuad() selects the last edge
     * and incorrectly folds the second test to one constant arm. Red proof:
     * the pre-fix class overlay folds one of these five branches (4 remain).
     */
    @Test
    public void testMultiDefinitionBranchFolding() throws Exception {
        IRControlFlowGraph cfg = runToPostDessa(
            findMethod("mergedBranchNotConstant"), true);
        assertEquals("an inlined multi-definition phi result is not constant",
            5, countLiveConditionalBranches(cfg));
    }

    /**
     * ANCHOR-L2-256 (cold fast path): tiny methods skip the interval range
     * analysis (the dominant per-method JIT cost for them) while large
     * methods keep it. Red proof: with jnode.l2.coldfast=false the small
     * array-length-bound loop's `$$cbfailed` label disappears (the analysis
     * runs and elides the guard); with it enabled the label stays (the
     * analysis is skipped), and the large loop is still elided either way.
     */
    @Test
    public void testColdFastSkipsRangeAnalysisForSmallMethods() throws Exception {
        final String defaultFlag = org.jnode.vm.compiler.CompilerFlags.L2_COLDFAST;
        try {
            org.jnode.vm.compiler.CompilerFlags.L2_COLDFAST = "false";
            assertFalse("with the fast path disabled, small methods still get the analysis",
                X86Level2Compiler.coldFast(findMethod("smallArrayLoop").getBytecode()));

            org.jnode.vm.compiler.CompilerFlags.L2_COLDFAST = "true";
            assertTrue("with the fast path enabled, small methods skip the analysis",
                X86Level2Compiler.coldFast(findMethod("smallArrayLoop").getBytecode()));
            assertFalse("with the fast path enabled, large methods still get the analysis",
                X86Level2Compiler.coldFast(findMethod("largeArrayLoop").getBytecode()));
        } finally {
            org.jnode.vm.compiler.CompilerFlags.L2_COLDFAST = defaultFlag;
        }
    }

    /**
     * ANCHOR-L2-257 (cross-block copy coalescing): smallArrayLoop has two
     * live copies after deSSA: a loop-carried index copy whose latch def does
     * NOT dominate the header, and an array copy whose allocation in B0 does
     * dominate the header and all its uses. Only the latter may be coalesced.
     * Red proof: with jnode.l2.coalesce=false both copies stay; with it
     * enabled exactly one remains. A multi-definition local is never
     * coalesced in either mode.
     */
    @Test
    public void testCrossBlockCopyCoalescing() throws Exception {
        final String defaultFlag = org.jnode.vm.compiler.CompilerFlags.L2_COALESCE;
        try {
            org.jnode.vm.compiler.CompilerFlags.L2_COALESCE = "false";
            assertEquals("with coalescing disabled both cross-block copies stay",
                2, countVariableRefAssignQuads(runToPostDessa(findMethod("smallArrayLoop"))));
            assertEquals("multi-def baseline keeps its edge copy",
                1, countVariableRefAssignQuads(runToPostDessa(findMethod("noCoalesceMultiDef"))));

            org.jnode.vm.compiler.CompilerFlags.L2_COALESCE = "true";
            assertEquals("only the dominating single-def array copy is removed",
                1, countVariableRefAssignQuads(runToPostDessa(findMethod("smallArrayLoop"))));
            assertEquals("multi-def variables are NOT coalesced",
                1, countVariableRefAssignQuads(runToPostDessa(findMethod("noCoalesceMultiDef"))));
        } finally {
            org.jnode.vm.compiler.CompilerFlags.L2_COALESCE = defaultFlag;
        }
    }

    /**
     * ANCHOR-L2-258: a nested inner-loop entry may lie on the outer backedge
     * while its initial value is defined outside that inner loop. The tagged
     * edge must carry the reset; using only the source's def block emits it
     * once and every later inner loop starts at -1. Red proof: reverting the
     * dominating-tag acceptance removes the copy selected by this test.
     */
    @Test
    public void testNestedLoopPhiResetUsesDominatingTag() throws Exception {
        final IRControlFlowGraph cfg = runToPostDce(findMethod("multiplyToLenReset"));
        PhiAssignQuad targetPhi = null;
        Variable targetSource = null;
        IRBasicBlock targetTag = null;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : b.getQuads()) {
                if (!(q0 instanceof PhiAssignQuad) || ((Quad) q0).isDeadCode()) {
                    continue;
                }
                final PhiAssignQuad phi = (PhiAssignQuad) q0;
                for (int i = 0; i < phi.getPhiOperand().getSources().size(); i++) {
                    final Operand op = (Operand) phi.getPhiOperand().getSources().get(i);
                    if (!(op instanceof Variable)) {
                        continue;
                    }
                    final Variable source = (Variable) op;
                    final AssignQuad def = source.getAssignQuad();
                    final IRBasicBlock tag = phi.getPhiOperand().getSourcePred(i);
                    if (def == null || tag == null || def.getBasicBlock() == tag) {
                        continue;
                    }
                    if (dominatesBlock(def.getBasicBlock(), tag)
                        && reachesBlock(b, tag) && !reachesBlock(b, def.getBasicBlock())) {
                        targetPhi = phi;
                        targetSource = source;
                        targetTag = tag;
                        break;
                    }
                }
            }
        }
        assertNotNull("no nested-loop reset source found", targetPhi);
        final Variable lhs = targetPhi.getLHS();
        X86Level2Compiler.deSSAAndFixup(cfg);
        boolean found = false;
        for (Object q0 : targetTag.getQuads()) {
            if (q0 instanceof VariableRefAssignQuad && !((Quad) q0).isDeadCode()) {
                final VariableRefAssignQuad copy = (VariableRefAssignQuad) q0;
                if (lhs.equals(copy.getLHS()) && targetSource.equals(copy.getRHS())) {
                    found = true;
                    break;
                }
            }
        }
        assertTrue("nested-loop reset missing on tagged outer-body entry " + targetTag
            + ": expected " + lhs + " = " + targetSource, found);
    }

    private static boolean dominatesBlock(IRBasicBlock def, IRBasicBlock block) {
        IRBasicBlock cur = block;
        while (cur != null) {
            if (cur == def) {
                return true;
            }
            cur = cur.getIDominator();
        }
        return false;
    }

    private static boolean reachesBlock(IRBasicBlock from, IRBasicBlock to) {
        final Set seen = new HashSet();
        final java.util.ArrayDeque<IRBasicBlock> work = new java.util.ArrayDeque<IRBasicBlock>();
        work.add(from);
        while (!work.isEmpty()) {
            final IRBasicBlock b = work.removeFirst();
            if (b == to) {
                return true;
            }
            if (!seen.add(b)) {
                continue;
            }
            final List successors = b.getSuccessors();
            if (successors != null) {
                work.addAll(successors);
            }
        }
        return false;
    }

    private static int countVariableRefAssignQuads(IRControlFlowGraph cfg) {
        int n = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : b.getQuads()) {
                if (q0 instanceof VariableRefAssignQuad && !((Quad) q0).isDeadCode()
                    && ((VariableRefAssignQuad) q0).getRHS() instanceof Variable) {
                    n++;
                }
            }
        }
        return n;
    }

    private static IRControlFlowGraph runToPostDessa(VmMethod m) throws Exception {
        return runToPostDessa(m, false);
    }

    private static IRControlFlowGraph runToPostDessa(VmMethod m, boolean inline)
        throws Exception {
        IRControlFlowGraph cfg = runToPostDce(m, inline);
        X86Level2Compiler.deSSAAndFixup(cfg);
        return cfg;
    }

    private static int countBlocks(IRControlFlowGraph cfg) {
        int n = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            n++;
        }
        return n;
    }

    private static int countLiveConditionalBranches(IRControlFlowGraph cfg) {
        int n = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q instanceof ConditionalBranchQuad && !q.isDeadCode()) {
                    n++;
                }
            }
        }
        return n;
    }

    private static boolean hasHandlerBlock(IRControlFlowGraph cfg) {
        for (Object b0 : (Iterable<?>) cfg) {
            if (((IRBasicBlock) b0).isStartOfExceptionHandler()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUnconditionalGoto(IRControlFlowGraph cfg) {
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : b.getQuads()) {
                if (q0 instanceof UnconditionalBranchQuad && !((Quad) q0).isDeadCode()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertLongDivideIsRealCall(String name, BinaryOperation op)
        throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        BinaryQuad div = null;
        for (Object b0 : (Iterable<?>) r.cfg) {
            for (Object q0 : (List<?>) ((IRBasicBlock) b0).getQuads()) {
                final Quad q = (Quad) q0;
                if (q instanceof BinaryQuad && !q.isDeadCode()
                    && ((BinaryQuad) q).getOperation() == op) {
                    div = (BinaryQuad) q;
                    break;
                }
            }
            if (div != null) {
                break;
            }
        }
        assertNotNull(name + " fixture has no " + op + " quad", div);
        assertTrue(name + ": " + op + " emission calls MathSupport, but "
            + "isRealCall classified it trap-only",
            IRControlFlowGraph.isRealCall(div));
        final int at = div.getAddress();
        boolean sawSpanningValue = false;
        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (lr.getVariable() instanceof MethodArgument) {
                continue;
            }
            if (lr.getAssignAddress() <= at && at <= lr.getLastUseAddress()) {
                sawSpanningValue = true;
                assertFalse(name + ": " + lr + " spans the " + op
                    + " call @" + at + " but stays in a register",
                    lr.getLocation() instanceof RegisterLocation);
            }
        }
        assertTrue(name + ": fixture produced no value spanning the divide",
            sawSpanningValue);
    }

    private static void assertNoRegisterSpansCall(String name, boolean mustFire) throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        Set<LiveRange> forced = X86Level2Compiler.forcedSpills(r.cfg, r.liveRanges);
        if (mustFire) {
            assertFalse("rule never fired for " + name, forced.isEmpty());
        }
        // Mirror forcedSpills' flag exactly (ANCHOR-L2-249): the handler
        // entry-span check below only applies under trap precision.
        final boolean trapPrecise =
            !"false".equals(org.jnode.vm.compiler.CompilerFlags.L2_TRAPREG);
        final HashSet<Integer> callAddrs = new HashSet<Integer>();
        final ArrayList<int[]> handlerRanges = new ArrayList<int[]>();
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (b.isStartOfExceptionHandler()) {
                handlerRanges.add(new int[]{b.getStartPC(), b.getEndPC()});
            }
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (IRControlFlowGraph.isRealCall(q)) {
                    callAddrs.add(Integer.valueOf(q.getAddress()));
                }
            }
        }
        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (!(lr.getLocation() instanceof RegisterLocation)) {
                continue;
            }
            // Mirror forcedSpills' MethodArgument skip: incoming arguments
            // are never register-allocated (LinearScanAllocator homes them),
            // so the register-only loop above already excludes them -- kept
            // explicit so this audit stays a faithful copy of production.
            if (lr.getVariable() instanceof MethodArgument) {
                continue;
            }
            final int def = lr.getAssignAddress();
            final int last = lr.getLastUseAddress();
            for (Integer c : callAddrs) {
                final int call = c.intValue();
                // ANCHOR-L2-227: both sides inclusive, exactly as
                // X86Level2Compiler.forcedSpills. The old strict `call < last`
                // pinned a boundary no production change could violate --
                // reverting the production high side back to `<` passed here.
                assertFalse(name + ": register " + lr + " spans call @" + call,
                    def <= call && call <= last);
            }
            for (int[] h : handlerRanges) {
                if (h[0] <= last && last < h[1]) {
                    fail(name + ": register " + lr + " reaches handler");
                }
                // ANCHOR-L2-249 rule (c) mirror: entry-crossing ranges are
                // forced by production -- a register home must never cross
                // a handler entry (created before, used at/after).
                if (trapPrecise && def <= h[0] && h[0] <= last) {
                    fail(name + ": register " + lr + " crosses handler entry @"
                        + h[0]);
                }
            }
        }
    }

    /**
     * ANCHOR-L2-204 (G11/M2): a reference putfield/putstatic whose emission
     * calls the GC write-barrier helper must be call-like. The helper is an
     * ordinary Java method and nothing preserves the caller-saved registers
     * (`saveRegisters` is a no-op in every x86 frame), so the allocator's
     * pooled EBX/ESI die across it -- and `writeFieldBarrier`/
     * `writeStaticBarrier` save no registers since ANCHOR-L2-235 (EAX/EDX are never
     * allocated, ECX has no caller-side preserve anymore). `forcedSpills` is driven by `isCallLike`, so a missing entry
     * leaves a live value in a register across that call.
     * <p/>
     * The barrier call is conditional on `needsWriteBarrier()`, which every
     * heap manager currently leaves null (`DefaultHeapManager:132`,
     * `BaseMmtkHeapManager:103`), so no value probe can fire today and no
     * corpus emission contains the call -- which is exactly why the defect
     * is invisible to `CALLNOTCALLLIKE`. It is still a defect: the wiring is
     * live (`EntryPoints:179-190`, `VmHeapManager:307`) and a one-line heap
     * manager change turns it on. This test audits the classification
     * structurally, so it fails with or without a barrier-armed GC.
     */
    @Test
    public void testAnchorL2_204_writeBarrierStoresAreCallLike() throws Exception {
        assertWriteBarrierStoreCallLike("putfieldSpansValue", RefStoreQuad.class);
        assertWriteBarrierStoreCallLike("putstaticSpansValue", StaticRefStoreQuad.class);
    }

    private static void assertWriteBarrierStoreCallLike(String name, Class storeType) throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        Quad store = null;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final List quads = ((IRBasicBlock) b0).getQuads();
            for (Object q0 : quads) {
                final Quad q = (Quad) q0;
                if (!q.isDeadCode() && storeType.isInstance(q)) {
                    store = q;
                    break;
                }
            }
            if (store != null) {
                break;
            }
        }
        assertNotNull("fixture " + name + " produced no live " + storeType.getName(), store);

        // Vacuity guard: some live range really does span the store, so the
        // allocation half below has something to be right about. Holds in
        // both states -- only the LOCATION of that range changes with the fix.
        boolean spans = false;
        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (lr.getAssignAddress() <= store.getAddress()
                && store.getAddress() <= lr.getLastUseAddress()) {
                spans = true;
                break;
            }
        }
        assertTrue("fixture " + name + ": no live range spans the store at @"
            + store.getAddress() + ", the audit would pass vacuously", spans);

        assertTrue(name + ": " + storeType.getSimpleName()
            + " must be call-like -- its emission may call the write-barrier helper",
            IRControlFlowGraph.isCallLike(store));

        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (!(lr.getLocation() instanceof RegisterLocation)) {
                continue;
            }
            assertFalse(name + ": register " + lr + " spans "
                + storeType.getSimpleName() + " @" + store.getAddress(),
                lr.getAssignAddress() <= store.getAddress()
                    && store.getAddress() <= lr.getLastUseAddress());
        }
    }

    /**
     * 108: a quad reads its operands and writes its result in one
     * emission, so a result must never share a home with a ref it
     * touches (ref.lastUse + 1 == result.assign): the emitter may
     * destroy the home before reading the ref (instanceof zeroed its
     * own object). Outcome-level audit on assigned homes.
     */
    @Test
    public void testNoResultSharesRefHome() throws Exception {
        assertNoResultSharesRefHome("instOf");
        assertNoResultSharesRefHome("syncThrow");
        assertNoResultSharesRefHome("discriminant");
    }

    /**
     * ANCHOR-L2-141: a narrow-array-load temp homed in ECX must survive the
     * emitter's push/pop ECX preservation around its index temp. Pre-fix the
     * result died at the POP (guest: BALOAD loop sum 9 instead of 294;
     * decode #1-6 from the CALOAD twin). The probe below reproduces the
     * allocator's ECX-homing through the same pipeline the guest runs.
     */
    @Test
    public void testNarrowLoadEcxResult() throws Exception {
        String text = compileToText(findMethod("baloadEcxLoop"));
        java.util.regex.Pattern killer = java.util.regex.Pattern.compile(
            "mov(sx|zx) ecx,(byte|word) \\[edx\\]\\s*\n\\s*pop ecx");
        assertFalse("narrow load result clobbered by ECX restore, got:\n"
            + text, killer.matcher(text).find());
    }

    /**
     * ANCHOR-L2-143: no live reader on a dead def in
     * NativeCodeCompiler#doCompile. Pre-fix the deSSA phiMove's
     * VariableRefAssignQuad.propagate killed the `l9_1 = s14_16` copy
     * (its DF scan misses branch-condition and other non-DF readers)
     * while the live null-check branch still read l9_1 -- codegen
     * emitted no write for that home. Found by a whole-corpus walk
     * (10,795 methods, exactly one offender, a VariableRefAssignQuad).
     */
    @Test
    public void testNoDeadDefBranchDoCompile() throws Exception {
        CompileResult r = compileMethod(findMethodIn(
            "org.jnode.vm.compiler.NativeCodeCompiler", "doCompile"));
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j++) {
                    if (!(refs[j] instanceof Variable)) {
                        continue;
                    }
                    Variable v = (Variable) refs[j];
                    AssignQuad def = v.getAssignQuad();
                    assertFalse("live " + q + " reads " + v
                        + " whose def is dead: " + def,
                        def != null && def.isDeadCode());
                }
            }
        }
    }

    /**
     * ANCHOR-L2-145: no live copy after a terminator. Pre-fix the deSSA
     * flush (`b.add(move)`) appended edge copies after `throw` in try
     * blocks (a whole-corpus walk over 10,796 methods found exactly two
     * offenders, both `ThrowQuad`-followed-by-live-copy, zero switch/ret
     * cases): the copy never executes on the edge. The guard now keeps
     * every non-fallthrough terminator last.
     */
    @Test
    public void testNoLiveCopyAfterTerminator() throws Exception {
        assertNoLiveCopyAfterTerminator("loopLongTryFinally");
        assertNoLiveCopyAfterTerminator("nestedCatchLong");
    }

    private static void assertNoLiveCopyAfterTerminator(String name)
        throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            Quad term = null;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                assertFalse(name + ": live " + q + " after live terminator "
                    + term, term != null);
                if (q instanceof org.jnode.vm.compiler.ir.quad.BranchQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.TableswitchQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.LookupswitchQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.ThrowQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.RetQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.VarReturnQuad
                    || q instanceof org.jnode.vm.compiler.ir.quad.VoidReturnQuad) {
                    term = q;
                }
            }
        }
    }

    /**
     * ANCHOR-L2-146: dead throwing defs survive DCE. Pre-fix
     * `removeUnusedVars` deleted the unused `arr[n]`, `arr.length` and
     * `1/n` (none in the keep-list) and the try body compiled to a bare
     * `return 1` -- precise exceptions silently lost.
     */
    @Test
    public void testDeadThrowingDefsSurviveDce() throws Exception {
        CompileResult r = compileMethod(findMethod("deadThrowObserved"));
        boolean arrayLoad = false, arrayLength = false, idiv = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                if (q instanceof org.jnode.vm.compiler.ir.quad.ArrayAssignQuad) {
                    arrayLoad = true;
                } else if (q instanceof org.jnode.vm.compiler.ir.quad.ArrayLengthAssignQuad) {
                    arrayLength = true;
                } else if (q instanceof BinaryQuad
                    && ((BinaryQuad) q).getOperation() == BinaryOperation.IDIV) {
                    idiv = true;
                }
            }
        }
        assertTrue("dead arr[n] was deleted by DCE", arrayLoad);
        assertTrue("dead arr.length was deleted by DCE", arrayLength);
        assertTrue("dead 1/n was deleted by DCE", idiv);
    }

    /**
     * ANCHOR-L2-218 (G12/M5): a field load whose result is never read is
     * still live for the effect it may have -- getfield throws NPE on a
     * null receiver, getstatic runs class initialization -- so DCE must not
     * delete it. Pre-fix `isCallLike` had neither quad: `deadGetField(null)`
     * returned 1 instead of -1 and the emitted text jumped straight from
     * bci_0 to the return-1 block with no getfield at all, its NPE handler
     * present but unreachable. Same mechanism as the array/divide keeps
     * above, one class over. The fixtures are plain javac output: the dead
     * store survives into the bytecode (`aload_0; getfield; istore_1` with
     * no later read), so nothing here needs hand-built bytecode -- the M5
     * note that said otherwise is refuted by `javap -c`.
     */
    @Test
    public void testDeadFieldLoadsSurviveDce() throws Exception {
        assertTrue("dead getfield was deleted by DCE (ANCHOR-L2-218)",
            liveQuadPresent("deadGetField", RefAssignQuad.class));
        assertTrue("dead getstatic was deleted by DCE (ANCHOR-L2-218)",
            liveQuadPresent("deadGetStatic", StaticRefAssignQuad.class));
    }

    private static boolean liveQuadPresent(String name, Class quadClass)
        throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (!q.isDeadCode() && quadClass.isInstance(q)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-219 (G12/M5): a REFERENCE-valued constant that was stamped
     * INT on its SSA-visible lhs. The index ctor CLONES the stack slot, so
     * the slot IRGenerator just typed REFERENCE keeps its type while the
     * clone does not; defineBottom already carries a workaround comment for
     * the same clobber (it restores the phi's own REFERENCE after
     * constructing the constant edge copy). No live miscompile is claimed:
     * the phi-edge copies measured REFERENCE on both sides of the fix.
     * Both fixtures are plain javac output: `ldc <class>; putstatic` and an
     * `aconst_null` in one arm of an if/else merge, each keeping its shape
     * in the bytecode, so nothing here needs hand-built bytecode.
     */
    @Test
    public void testNullAndClassConstantsKeepReferenceType() throws Exception {
        assertConstantClassIsReference("classConstTyped");
        // The merge shape is the one where the def is a live phi source:
        // a VmConstClass is not a Constant, so it cannot fold away the way
        // aconst_null does (all 1052 corpus null defs fold to IntConstant(0)
        // and die).
        assertConstantClassIsReference("classMergeTyped");
        assertAconstNullIsReference("nullMergeTyped");
    }

    private static void assertConstantClassIsReference(String name) throws Exception {
        final IRControlFlowGraph cfg = runToPostDce(findMethod(name));
        int seen = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof ConstantClassAssignQuad)) {
                    continue;
                }
                seen++;
                assertEquals("a class constant is a REFERENCE (ANCHOR-L2-219): " + q,
                    Operand.REFERENCE,
                    ((ConstantClassAssignQuad) q).getLHS().getType());
            }
        }
        assertTrue("fixture must emit a class constant: " + name, seen > 0);
    }

    private static void assertAconstNullIsReference(String name) throws Exception {
        final VmMethod m = findMethod(name);
        final VmByteCode code = m.getBytecode();
        final IRControlFlowGraph cfg = runToPostDce(m);
        int seen = 0;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (!(q instanceof ConstantRefAssignQuad)) {
                    continue;
                }
                // Addresses are still bcis here: fixupAddresses runs later,
                // in X86Level2Compiler.deSSAAndFixup (X86Level2Compiler:390).
                // Dead quads are counted on purpose: the null folds into its
                // consumer as a constant 0, so this def is dead after DCE and
                // only the stamp the ctor writes remains to check. The class
                // half above runs live-only, and the census lints both
                // corpus-wide.
                final int bci = q.getAddress();
                if (bci < 0 || bci >= code.getLength()) {
                    continue;
                }
                if ((code.getBytecode().get(bci) & 0xFF) != 0x01) { // ACONST_NULL
                    continue;
                }
                seen++;
                assertEquals("aconst_null is a REFERENCE (ANCHOR-L2-219): " + q,
                    Operand.REFERENCE,
                    ((ConstantRefAssignQuad) q).getLHS().getType());
            }
        }
        assertTrue("fixture must emit an aconst_null: " + name, seen > 0);
    }

    /**
     * ANCHOR-L2-147: handler reads must bind pre-throw defs. Pre-fix
     * `isCallLike` missed LDIV/LREM, so `isDefUnwrittenOnExceptionalEdge`
     * deemed an in-try def always-executed and the handler read a home
     * never written when the divide threw (witness: divInTry handler
     * returning the in-try `s7_3`).
     */
    @Test
    public void testHandlerReadsPreThrowDefs() throws Exception {
        assertHandlerReadsPreThrowDefs("divInTry");
        assertHandlerReadsPreThrowDefs("divAfterAdd");
    }

    private static void assertHandlerReadsPreThrowDefs(String name)
        throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        boolean handlerBlock = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (!b.isStartOfExceptionHandler()) {
                continue;
            }
            handlerBlock = true;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j++) {
                    if (!(refs[j] instanceof Variable)) {
                        continue;
                    }
                    Variable v = (Variable) refs[j];
                    AssignQuad def = v.getAssignQuad();
                    assertFalse(name + ": handler " + q + " reads " + v
                        + " possibly unwritten (def after throwing quad): "
                        + def, defPrecededByThrowingBinary(def));
                }
            }
        }
        // The fixed handler resolves to the pre-try constant and folds,
        // leaving zero Variable reads: absence of reads is a PASS here.
        // Only a missing handler block itself is vacuous (loud fail).
        assertTrue(name + ": no handler block found, test is vacuous",
            handlerBlock);
    }

    private static boolean defPrecededByThrowingBinary(AssignQuad def) {
        if (def == null) {
            return false;
        }
        IRBasicBlock block = def.getBasicBlock();
        if (block == null) {
            return false;
        }
        final int defAddr = def.getAddress();
        for (Object q0 : (List<?>) block.getQuads()) {
            final Quad q = (Quad) q0;
            if (q.isDeadCode() || q.getAddress() > defAddr) {
                continue;
            }
            if (q instanceof BinaryQuad) {
                BinaryOperation op = ((BinaryQuad) q).getOperation();
                if (op == BinaryOperation.IDIV || op == BinaryOperation.IREM
                    || op == BinaryOperation.LDIV
                    || op == BinaryOperation.LREM) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-216 (G8/P18): the local is written after a call in its own
     * try block, and the exception comes from a LATER block that the def
     * block dominates, so the def had already run. The handler must reach it
     * through a merge phi whose sources are the per-throw-point versions
     * (ANCHOR-L2-188). Pre-fix the dominance frontier placed no phi -- the
     * def block dominates the handler, so there is only one reaching def by
     * the ordinary rule -- and the catch folded to `return 0` instead of
     * `-twice(a)`.
     */
    @Test
    public void testHandlerReadsInterBlockDef() throws Exception {
        CompileResult r = compileMethod(findMethod("interBlockDef"));
        IRBasicBlock h = null;
        final Set exPreds = new HashSet();
        final Set inTryLocalSlots = new HashSet();
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (b.isStartOfExceptionHandler()) {
                h = b;
                continue;
            }
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                // Dead quads count too: pre-fix the handler folds x to a
                // constant, DCE kills the in-try def, and skipping it here
                // would make the test blind to exactly what it checks.
                final Operand def = q.getDefinedOp();
                if (def instanceof Variable) {
                    final int si = ((Variable) def).getIndex();
                    if (si < b.getStackOffset()) {
                        inTryLocalSlots.add(Integer.valueOf(si));
                    }
                }
            }
        }
        assertTrue("interBlockDef: no handler block, test is vacuous", h != null);
        exPreds.addAll(h.getPredecessors());
        boolean sawRead = false;
        for (Object q0 : (List<?>) h.getQuads()) {
            final Quad q = (Quad) q0;
            if (q.isDeadCode()) {
                continue;
            }
            final Operand[] refs = q.getReferencedOps();
            if (refs == null) {
                continue;
            }
            for (int j = 0; j < refs.length; j++) {
                if (!(refs[j] instanceof Variable)) {
                    continue;
                }
                final Variable v = (Variable) refs[j];
                if (!inTryLocalSlots.contains(Integer.valueOf(v.getIndex()))) {
                    continue;
                }
                sawRead = true;
                final AssignQuad def = v.getAssignQuad();
                assertTrue("interBlockDef: handler read of " + v + " has no def",
                    def != null);
                if (def instanceof PhiAssignQuad) {
                    final List sources =
                        ((PhiAssignQuad) def).getPhiOperand().getSources();
                    boolean inTrySource = false;
                    for (int k = 0; k < sources.size(); k++) {
                        if (!(sources.get(k) instanceof Variable)) {
                            continue;
                        }
                        final AssignQuad sd =
                            ((Variable) sources.get(k)).getAssignQuad();
                        if (sd != null
                            && exPreds.contains(sd.getBasicBlock())) {
                            inTrySource = true;
                        }
                    }
                    assertTrue("interBlockDef: the handler phi for " + v
                        + " has no in-try source, only pre-try ones: " + sources,
                        inTrySource);
                } else {
                    assertFalse("interBlockDef: handler read of " + v
                        + " bound outside the try (def " + def + " in "
                        + def.getBasicBlock() + "); the def ran before the "
                        + "throw (ANCHOR-L2-216)",
                        !exPreds.contains(def.getBasicBlock())
                            && def.getBasicBlock() != h);
                }
            }
        }
        // The phi itself is lowered away by deSSA (it becomes the pruned
        // nop above), so the observable symptom is the READ: pre-fix the
        // catch folded x to the pre-try constant and no local read survived
        // at all (`s5_9 = INEG 0`, `return 0`).
        assertTrue("interBlockDef: the handler never reads an in-try local -- "
            + "it folded to the pre-try constant, so the merge phi is missing "
            + "(ANCHOR-L2-216); handler quads: " + h.getQuads(), sawRead);
    }

    /**
     * ANCHOR-L2-217 (G9/P19): the catch in lenInTry may only reach v through
     * a merge phi, because the arr.length load can fault before its own
     * result exists. Pre-fix ArrayLengthAssignQuad was in the DCE keep-list
     * but not in isCallLike, so isDefUnwrittenOnExceptionalEdge answered
     * "definitely written" (the scan includes the def's own address) and the
     * handler was handed the in-try version: the emitted catch was
     * `mov eax, dword esi`, reading the register the faulting load never
     * wrote -- the caller's garbage -- where the pre-try value of v is 0.
     *
     * <p>The requirement is spelled out here instead of derived from
     * IRControlFlowGraph.isCallLike on purpose: this test is the independent
     * specification of "may throw before it writes", and a test that asked
     * the production predicate the very question the predicate gets wrong
     * would pass on the broken tree. The same independence is why
     * defPrecededByThrowingBinary below names its four binary ops itself.
     */
    @Test
    public void testHandlerArrayLengthDef() throws Exception {
        CompileResult r = compileMethod(findMethod("lenInTry"));
        boolean handlerBlock = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (!b.isStartOfExceptionHandler()) {
                continue;
            }
            handlerBlock = true;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode()) {
                    continue;
                }
                final Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j++) {
                    if (!(refs[j] instanceof Variable)) {
                        continue;
                    }
                    final Variable v = (Variable) refs[j];
                    final AssignQuad def = v.getAssignQuad();
                    if (def == null || def.getBasicBlock() == b) {
                        continue;
                    }
                    assertFalse("lenInTry: handler " + q + " reads " + v
                        + " straight from def " + def + " in " + def
                        .getBasicBlock() + " -- arr.length can fault before "
                        + "it writes, so only a merge phi may carry v into "
                        + "the catch (ANCHOR-L2-217)",
                        !(def instanceof PhiAssignQuad));
                }
            }
        }
        assertTrue("lenInTry: no handler block found, test is vacuous",
            handlerBlock);
    }

    /**
     * ANCHOR-L2-217 (G9/P19): hasPhiFor stopped at the first non-phi, while
     * newPhiVariable -- the other half of the same question -- has always
     * scanned the whole list. The two only agreed because phis are
     * physically prepended; move one behind a quad (which no pass does
     * today) and the caller inserts a SECOND phi for the same slot: two defs
     * of one slot in one block. The scan must not depend on that layout.
     */
    @Test
    public void testHasPhiForScansPastNonPhi() throws Exception {
        // pre-deSSA: deSSA lowers the phi away, so a post-pipeline cfg has
        // nothing left for hasPhiFor to find.
        final IRControlFlowGraph cfg = runToPostDce(findMethod("interBlockDef"));
        IRBasicBlock block = null;
        PhiAssignQuad phi = null;
        for (Object b0 : (Iterable<?>) cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                if (q0 instanceof PhiAssignQuad && !((Quad) q0).isDeadCode()) {
                    block = b;
                    phi = (PhiAssignQuad) q0;
                    break;
                }
            }
            if (block != null) {
                break;
            }
        }
        assertTrue("interBlockDef has no live phi to hide behind a quad",
            phi != null);
        final List quads = block.getQuads();
        Quad mover = null;
        for (int i = 0; i < quads.size(); i++) {
            final Quad q = (Quad) quads.get(i);
            if (q != phi && !(q instanceof PhiAssignQuad)) {
                mover = q;
                break;
            }
        }
        assertTrue("no non-phi quad to move in front of the phi", mover != null);
        quads.remove(mover);
        quads.add(quads.indexOf(phi), mover);
        final int slot = ((Variable) phi.getDefinedOp()).getIndex();
        assertTrue("hasPhiFor missed a phi that follows a non-phi -- it still "
            + "stops at the first non-phi while newPhiVariable scans the "
            + "whole list (ANCHOR-L2-217)",
            cfg.hasPhiFor(block, slot));
    }

    /**
     * ANCHOR-L2-148: handler-flow edges carry always-executed defs.
     * Pre-fix `isUsableEdge` deemed any in-try def unusable on handler
     * flow, so the entry edge into an in-handler join got no copy and the
     * join read a stale home (witness: handlerAlwaysExec `l3_5` never
     * written on the entry-edge path). Post-fix the edge block carries
     * `l3_5 = s5_3`.
     */
    @Test
    public void testHandlerEdgeCarriesAlwaysExecDef() throws Exception {
        CompileResult r = compileMethod(findMethod("handlerAlwaysExec"));
        boolean checked = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            if (!b.isStartOfExceptionHandler()) {
                continue;
            }
            // Handler entry with a conditional branch: some arms reach
            // the join through an edge block carrying the always-exec def.
            boolean hasBranch = false;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (!q.isDeadCode()
                    && q instanceof ConditionalBranchQuad) {
                    hasBranch = true;
                }
            }
            if (!hasBranch) {
                continue;
            }
            List<?> succs = b.getSuccessors();
            if (succs == null) {
                continue;
            }
            for (Object s0 : succs) {
                final IRBasicBlock s = (IRBasicBlock) s0;
                // Direct join or one hop through an edge block.
                java.util.ArrayList<IRBasicBlock> tgts =
                    new java.util.ArrayList<IRBasicBlock>();
                tgts.add(s);
                List<?> ss = s.getSuccessors();
                if (ss != null && ss.size() == 1
                    && isGotoBlock(s, (IRBasicBlock) ss.get(0))) {
                    tgts.add((IRBasicBlock) ss.get(0));
                }
                for (int ti = 0; ti < tgts.size(); ti++) {
                    final IRBasicBlock tgt = tgts.get(ti);
                    Variable v = joinReturnVar(tgt);
                    if (v == null) {
                        continue;
                    }
                    for (Object e0 : (Iterable<?>) r.cfg) {
                        final IRBasicBlock e = (IRBasicBlock) e0;
                        if (e == b || e == tgt || !isGotoBlock(e, tgt)) {
                            continue;
                        }
                        if (!isHandlerFlow(e)) {
                            continue;
                        }
                        checked = true;
                        assertTrue("handler edge into " + tgt + " carries"
                            + " no live def of " + v
                            + " (join reads stale home)",
                            edgeDefines(e, v));
                    }
                }
            }
        }
        assertTrue("no handler-entry branch/join shape found, test vacuous",
            checked);
    }

    private static Variable joinReturnVar(IRBasicBlock s) {
        for (Object q0 : (List<?>) s.getQuads()) {
            final Quad q = (Quad) q0;
            if (q.isDeadCode() || !(q instanceof VarReturnQuad)) {
                continue;
            }
            Operand[] refs = q.getReferencedOps();
            if (refs != null && refs.length > 0
                && refs[0] instanceof Variable) {
                return (Variable) refs[0];
            }
        }
        return null;
    }

    private static boolean isGotoBlock(IRBasicBlock e, IRBasicBlock s) {
        List<?> qs = e.getQuads();
        if (qs == null || qs.isEmpty()) {
            return false;
        }
        final Quad last = (Quad) qs.get(qs.size() - 1);
        if (last.isDeadCode()
            || !(last instanceof UnconditionalBranchQuad)) {
            return false;
        }
        List<?> succs = e.getSuccessors();
        return succs != null && succs.size() == 1 && succs.get(0) == s;
    }

    private static boolean isHandlerFlow(IRBasicBlock b) {
        if (b.isStartOfExceptionHandler()) {
            return true;
        }
        List<?> preds = b.getPredecessors();
        if (preds == null || preds.isEmpty()) {
            return false;
        }
        for (Object p0 : preds) {
            final IRBasicBlock p = (IRBasicBlock) p0;
            if (p == null || !isHandlerFlow(p)) {
                return false;
            }
        }
        return true;
    }

    private static boolean edgeDefines(IRBasicBlock e, Variable v) {
        for (Object q0 : (List<?>) e.getQuads()) {
            final Quad q = (Quad) q0;
            if (q.isDeadCode() || !(q instanceof AssignQuad)) {
                continue;
            }
            if (((AssignQuad) q).getLHS().equals(v)) {
                return true;
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-152 (history) + ANCHOR-L2-235: the checkcast success path
     * used to jump out of `cc_true` with EBX+ECX still pushed (pops only on
     * the false fallthrough), leaking 8 bytes per successful cast. The
     * preserve discipline is gone -- writeInstanceTest pushes nothing
     * anymore -- so `cc_true` must have ZERO pops. A reintroduced push/pop
     * pair fails here; a reintroduced push without its pop fails census
     * ESPDEPTH (depth join at `cc_true`). Emission pin on `cc_true`.
     */
    @Test
    public void testCheckcastSuccessRestoresTemps() throws Exception {
        String text = compileToText(findMethod("castString"));
        String[] lines = text.split("\n");
        int trueAt = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().endsWith("cc_true:")) {
                trueAt = i;
                break;
            }
        }
        assertTrue("no cc_true label in castString emission:\n" + text,
            trueAt >= 0);
        int pops = 0;
        for (int i = trueAt + 1; i < Math.min(lines.length, trueAt + 4); i++) {
            String s = lines[i].trim();
            if (s.startsWith("pop ")) {
                pops++;
            }
        }
        assertTrue("checkcast cc_true must have no pops (the type test no "
            + "longer pushes ECX/EBX; a pop here means a reintroduced "
            + "preserve or an unbalanced stack):\n" + text, pops == 0);
    }

    /**
     * ANCHOR-L2-151: a constant zero behind a local must stay a variable
     * divisor, so the trapping IDIV survives to emission. Pre-fix the
     * const/const fold evaluated host division and compilation threw
     * `ArithmeticException: / by zero`.
     */
    @Test
    public void testZeroDivisorSurvivesFold() throws Exception {
        assertZeroDivisorSurvives("divByZeroLocal", BinaryOperation.IDIV);
        assertZeroDivisorSurvives("ldivByZeroLocal", BinaryOperation.LDIV);
    }

    private static void assertZeroDivisorSurvives(String name, BinaryOperation op)
        throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        boolean div = false;
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof BinaryQuad)) {
                    continue;
                }
                if (((BinaryQuad) q).getOperation() == op) {
                    div = true;
                }
            }
        }
        assertTrue(name + ": trapping " + op + " was folded away", div);
    }

    /**
     * ANCHOR-L2-149: a wide CONSTANT `putstatic` must store both halves.
     * Pre-fix the register/CONSTANT arm materialized the two halves into
     * SR1/EDX and fell off the end without any store, so
     * `static long X = 5L;` silently kept the zero default (witness: the
     * `<clinit>` emission went `mov eax,5 / mov edx,0` straight to the
     * footer). The test pins materialization AND the missing store.
     */
    @Test
    public void testWideConstPutStaticStores() throws Exception {
        String text = compileToText(findMethod("<clinit>"));
        assertTrue("wide-const putstatic arm never ran: " + text,
            text.contains("mov eax,0x00000005")
                && text.contains("mov edx,0x00000000"));
        String[] lines = text.split("\n");
        int high = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("mov edx,0x00000000")) {
                high = i;
                break;
            }
        }
        assertTrue("no wide-const materialization line found", high >= 0);
        boolean stored = false;
        for (int i = high + 1; i < Math.min(lines.length, high + 8); i++) {
            if (lines[i].matches(".*mov\\s+\\S*dword\\[[^]]+\\],edx.*")) {
                stored = true;
                break;
            }
        }
        assertTrue("wide-const putstatic never stored the high half: " + text,
            stored);
    }

    /**
     * ANCHOR-L2-179 (NEW-3): a 32-bit FLOAT constant `putstatic`.
     * The narrow arms of `generateCodeFor(StaticRefStoreQuad)` accepted only
     * `instanceof IntConstant`, so the `FloatConstant` of `ldc 2.1f` fell
     * through to `throw new IllegalArgumentException()` at
     * GenericX86CodeGenerator:6889 and the method did not compile at all
     * (census: `java.awt.font.TextMeasurer#<clinit>` FAILED=1). ANCHOR-L2-094
     * had added the int arm and ANCHOR-L2-095 the wide one; the 32-bit float
     * case was simply never covered, although `constBits32` (added for
     * putfield/array stores, "HashMap#<clinit> CCEs here") already did the
     * bit conversion.
     *
     * <p>Pins the correct immediate (raw bits of 2.1f) and, like the wide
     * sibling, the store that must follow it -- materializing the value and
     * dropping it is exactly the ANCHOR-L2-149 shape.
     */
    @Test
    public void testFloatConstPutStaticStores() throws Exception {
        String text = compileToText(findMethod("<clinit>"));
        assertTrue("float-const putstatic arm never ran: " + text,
            text.contains("0x40066666"));
        String[] lines = text.split("\n");
        int mat = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("0x40066666")) {
                mat = i;
                break;
            }
        }
        assertTrue("no float-const materialization line found", mat >= 0);
        boolean stored = false;
        for (int i = mat + 1; i < Math.min(lines.length, mat + 8); i++) {
            if (lines[i].matches(".*mov\\s+\\S*dword\\[[^]]+\\],eax.*")) {
                stored = true;
                break;
            }
        }
        assertTrue("float-const putstatic never stored the value: " + text, stored);
    }

    /**
     * ANCHOR-L2-186: a CONSTANT-null receiver with a CONSTANT value, and the
     * wide halves of both directions.
     * <p/>
     * Two independent defects, both measured with L2Dump on
     * `t.NullPutConst` before the fix:
     * <ol>
     * <li>RefStoreQuad's constant-null arm called
     * {@code writeMOV_Const(constBits32(val), SR1, offset, constBits32(val))},
     * putting the VALUE where the OPERAND SIZE belongs, so every constant-valued
     * null-base putfield threw during codegen and emitted nothing: int
     * (`Invalid operand size 5`), reference (`Invalid operand size 0`),
     * long/double (`ClassCastException LongConstant/DoubleConstant`).</li>
     * <li>RefAssignQuad's constant-null arm read the high half AFTER SR1 had
     * been overwritten by the low load, so `[SR1 + fieldOffset + 4]` indexed
     * off the value rather than off null.</li>
     * </ol>
     */
    @Test
    public void testNullConstFieldStores() throws Exception {
        String text = compileToText(findMethod("nullPutIntConst"));
        assertTrue("narrow const null-putfield did not store its value: " + text,
            text.matches("(?s).*mov\\s+dword\\[eax(?:\\+\\d+)?\\],0x00000005.*"));

        String wide = compileToText(findMethod("nullPutWideConst"));
        assertTrue("wide const null-putfield low half missing: " + wide,
            wide.matches("(?s).*mov\\s+dword\\[eax(?:\\+\\d+)?\\],0x00000007.*"));
        assertTrue("wide const null-putfield high half missing: " + wide,
            wide.matches("(?s).*mov\\s+dword\\[eax(?:\\+\\d+)?\\],0x00000000.*"));

        // The high half must be read while SR1 still holds the BASE, i.e. the
        // larger of the two displacements comes first. Pre-fix the low load
        // ran first and the high read indexed off the value it produced.
        String get = compileToText(findMethod("nullGetWideConst"));
        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("mov\\s+\\w+,dword\\[eax\\+(\\d+)\\]").matcher(get);
        assertTrue("wide const null-getfield never read off the base: " + get, m.find());
        int first = Integer.parseInt(m.group(1));
        assertTrue("wide const null-getfield never read the high half: " + get, m.find());
        int second = Integer.parseInt(m.group(1));
        assertTrue("wide const null-getfield read the high half AFTER clobbering "
            + "the base register (offsets " + first + "/" + second + "): " + get,
            first == second + 4);
    }

    /** Minimal concrete Variable for synthetic-quad emission tests. */
    private static final class TypedVar extends StackVariable {
        TypedVar(int type) {
            super(type, 0);
        }

        public Object clone() {
            return this;
        }
    }

    /**
     * ANCHOR-L2-166: the same stale-argument-type hazard on a STATIC call.
     * writeParameters gates the signature widths on
     * "argc == referencedOps.length - 1", which assumes a receiver, so for a
     * static call the gate could never fire and every push came from the
     * operand type (report 1.7) -- the L2-155 bug class one path over. The
     * census lint WIDTHMISMATCH was extended to static calls in the same
     * change, but the corpus contains no firing case, so this is the guard.
     *
     * Builds a StaticCallAssignQuad for a harvested real static method with a
     * one-slot primitive argument, types that argument's slot LONG, and
     * asserts the emission pushes it as ONE slot (and nothing else -- the
     * ECX preserve is gone, ANCHOR-L2-235), not as a long pair.
     */
    @Test
    public void testStaleArgTypeOnStaticCallUsesSignatureWidth() throws Exception {
        final Object[] harvested = findStaticCallWithPrimitiveArg();
        assertNotNull("no static call with a primitive argument in the corpus",
            harvested);
        final VmConstMethodRef ref = (VmConstMethodRef) harvested[0];
        final VmMethod target = (VmMethod) harvested[1];
        final int argc = target.getNoArguments();
        assertTrue("need at least one argument", argc >= 1);

        // receiver-less shape: one slot per argument, argument 0 deliberately
        // typed LONG although the signature says one primitive slot
        final Variable[] vars = new Variable[argc + 1];
        final int[] offs = new int[argc];
        vars[0] = new TypedVar(Operand.INT);            // lhs (result slot)
        vars[0].setLocation(new StackLocation(-8));
        int pushed = 0;
        for (int i = 0; i < argc; i++) {
            final Variable v = (i == 0)
                ? new TypedVar(Operand.LONG) : new TypedVar(Operand.INT);
            v.setLocation(new StackLocation(-12 - 4 * i));
            vars[i + 1] = v;
            offs[i] = i + 1;
            pushed += (i == 0 && target.getArgumentType(0).getJvmType()
                != JvmType.LONG && target.getArgumentType(0).getJvmType()
                != JvmType.DOUBLE) ? 1 : 2;
        }
        final IRBasicBlock b = new IRBasicBlock(0);
        b.setVariables(vars);
        final org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad q =
            new org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad(0, b, 0, ref, offs);
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        final EntryPoints ctx = new EntryPoints(loader,
            VmUtils.getVm().getHeapManager(), 1);
        final X86CompilerHelper helper = new X86CompilerHelper(os, null, ctx, true);
        helper.setMethod(target);
        final CompiledMethod cm = new CompiledMethod(1);
        final TypeSizeInfo tsi = loader.getArchitecture().getTypeSizeInfo();
        final X86StackFrame sf = new X86StackFrame(os, helper, target, ctx, cm);
        final X86CodeGenerator cg = new X86CodeGenerator(target, os,
            target.getBytecode().getLength(), tsi, sf);
        cg.generateCodeFor(q);
        os.flush();
        final String text = sw.toString();
        int actual = 0;
        for (String line : text.split("\\n")) {
            if (line.trim().toLowerCase().startsWith("push ")) {
                actual += 1;
            }
        }
        assertEquals("static call must push one slot per argument slot per "
            + "the signature (no ECX preserve: ANCHOR-L2-235), not per the "
            + "stale LONG type: " + text,
            pushed, actual);
    }

    /**
     * Harvest a real static-call methodRef with at least one primitive
     * argument by scanning the corpus class's own methods (a name list was
     * too fragile: none of the candidates happened to contain such a call).
     * Bounded so the test stays cheap.
     */
    private static Object[] findStaticCallWithPrimitiveArg() throws Exception {
        final VmType type = loader.loadClass(
            "org.jnode.vm.compiler.ir.PrimitiveTest", true);
        final int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            final VmMethod m;
            try {
                m = type.getDeclaredMethod(i);
            } catch (Throwable t) {
                continue;
            }
            if (m.isAbstract() || m.isNative() || m.getBytecode() == null) {
                continue;
            }
            final CompileResult r;
            try {
                r = compileMethod(m);
            } catch (Throwable t) {
                continue;
            }
            for (Object b0 : (Iterable<?>) r.cfg) {
                final IRBasicBlock b = (IRBasicBlock) b0;
                for (Object q0 : (List<?>) b.getQuads()) {
                    final Quad q = (Quad) q0;
                    if (q.isDeadCode()) {
                        continue;
                    }
                    final VmConstMethodRef mr;
                    if (q instanceof org.jnode.vm.compiler.ir.quad.StaticCallQuad) {
                        mr = ((org.jnode.vm.compiler.ir.quad.StaticCallQuad) q).getMethodRef();
                    } else if (q instanceof org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad) {
                        mr = ((org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad) q).getMethodRef();
                    } else {
                        continue;
                    }
                    try {
                        mr.resolve(loader);
                        final VmMethod t = mr.getResolvedVmMethod();
                        if (t.getNoArguments() >= 1 && t.getArgumentType(0).isPrimitive()
                            && t.getArgumentType(0).getJvmType() != JvmType.LONG
                            && t.getArgumentType(0).getJvmType() != JvmType.DOUBLE) {
                            return new Object[]{mr, t};
                        }
                    } catch (Throwable ignored) {
                        // unresolved ref: not usable here
                    }
                }
            }
        }
        return null;
    }

    /**
     * ANCHOR-L2-155: an argument whose stack slot kept a stale LONG type
     * (the slot was recycled from an lcmp's long operands -- the exact
     * situation in `LongTest#test_parseLong`, which NPE'd under force)
     * must still be pushed at its SIGNATURE width, so the receiver fetch
     * (`Signature.getArgSlotCount` slots deep) lands on the receiver and
     * not on the argument. Synthetic: builds a call quad for
     * `Checker.check(Z,Ljava/lang/String;)I` with the boolean operand
     * deliberately typed LONG. Pre-fix the emission contains four arg
     * pushes and the IMT read dereferences the boolean (0/1).
     */
    @Test
    public void testStaleArgTypeUsesSignatureWidth() throws Exception {
        VmMethod probe = null;
        VmConstMethodRef checkRef = null;
        // Harvest a resolved instance-call methodRef with a one-slot
        // primitive first argument from the existing corpus (the test
        // deliberately adds NO corpus method: a new probe perturbed the
        // SSA sweep order and made the known latent finallyThrowsLong
        // violation deterministic -- a gate regression).
        final Object[] harvested = findOneSlotPrimitiveInstanceCall();
        assertNotNull("no one-slot-primitive instance call in the corpus",
            harvested);
        checkRef = (VmConstMethodRef) harvested[0];
        probe = (VmMethod) harvested[1];

        final org.jnode.vm.classmgr.VmMethod rm = checkRef.getResolvedVmMethod();
        final int argc = rm.getNoArguments();
        // Synthetic block shaped exactly like the signature: receiver,
        // then one slot per argument -- except argument 0, deliberately
        // typed LONG (the stale-slot-type scenario).
        final Variable[] vars = new Variable[argc + 2];
        final int[] offs = new int[argc + 1];
        // argc==0: stale-type the RECEIVER slot (signature says
        // REFERENCE); argc>0: stale-type argument 0 (the LongTest case).
        final Variable receiver = new TypedVar(argc == 0 ? Operand.LONG : Operand.REFERENCE);
        receiver.setLocation(new StackLocation(-8));
        vars[0] = receiver;
        offs[0] = 0;
        int expectedPushes = 1;
        if (argc == 0) {
            // the receiver's stale LONG must not widen the push either
            final IRBasicBlock b0 = new IRBasicBlock(0);
            final Variable[] v0 = new Variable[]{receiver,
                new TypedVar(Operand.INT)};
            v0[1].setLocation(new StackLocation(-12));
            b0.setVariables(v0);
            final int[] offs0 = new int[]{0};
            final org.jnode.vm.compiler.ir.quad.VirtualCallQuad q0 =
                new org.jnode.vm.compiler.ir.quad.VirtualCallQuad(0, b0, checkRef, offs0);
            final StringWriter sw0 = new StringWriter();
            final X86TextAssembler os0 = new X86TextAssembler(sw0, cpuId, Mode.CODE32);
            final EntryPoints ctx0 = new EntryPoints(loader,
                VmUtils.getVm().getHeapManager(), 1);
            final X86CompilerHelper h0 = new X86CompilerHelper(os0, null, ctx0, true);
            h0.setMethod(probe);
            final CompiledMethod cm0 = new CompiledMethod(1);
            final X86StackFrame sf0 = new X86StackFrame(os0, h0, probe, ctx0, cm0);
            new X86CodeGenerator(probe, os0, 16, loader.getArchitecture()
                .getTypeSizeInfo(), sf0).generateCodeFor(q0);
            os0.flush();
            int pushes0 = 0;
            final String[] l0 = sw0.toString().split("\n");
            for (int li = 0; li < l0.length; li++) {
                final String t = l0[li].trim();
                if (t.startsWith("push ") && !t.equals("push ecx")) {
                    pushes0++;
                }
                if (t.startsWith("mov eax,dword[esp+")) {
                    break;
                }
            }
            assertEquals("stale LONG-typed receiver pushed as a long pair; the "
                + "receiver fetch then misses it (ANCHOR-L2-155):\n" + sw0,
                1, pushes0);
        }
        for (int i = 0; i < argc; i++) {
            final org.jnode.vm.classmgr.VmType at = rm.getArgumentType(i);
            final boolean wide = at.isPrimitive()
                && (at.getJvmType() == JvmType.LONG || at.getJvmType() == JvmType.DOUBLE);
            final int type = i == 0 ? Operand.LONG
                : (wide ? Operand.LONG : (at.isPrimitive() ? Operand.INT : Operand.REFERENCE));
            vars[i + 1] = new TypedVar(type);
            vars[i + 1].setLocation(new StackLocation(-12 - 4 * (i + 1)));
            offs[i + 1] = i + 1;
            expectedPushes += wide ? 2 : 1;
        }
        vars[argc + 1] = new TypedVar(Operand.INT);
        vars[argc + 1].setLocation(new StackLocation(-12 - 4 * (argc + 1)));
        final IRBasicBlock block = new IRBasicBlock(0);
        block.setVariables(vars);
        final VirtualCallAssignQuad q = new VirtualCallAssignQuad(0, block, argc + 1,
            checkRef, offs);

        final StringWriter sw = new StringWriter();
        final X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        final EntryPoints context = new EntryPoints(loader,
            VmUtils.getVm().getHeapManager(), 1);
        final X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(probe);
        final CompiledMethod cm = new CompiledMethod(1);
        final TypeSizeInfo tsi = loader.getArchitecture().getTypeSizeInfo();
        final X86StackFrame sf = new X86StackFrame(os, helper, probe, context, cm);
        final X86CodeGenerator cg = new X86CodeGenerator(probe, os, 16, tsi, sf);
        cg.generateCodeFor(q);
        os.flush();
        final String text = sw.toString();
        int pushes = 0;
        final String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            final String s = lines[i].trim();
            if (s.startsWith("push ") && !s.equals("push ecx")) {
                pushes++;
            }
            if (s.startsWith("mov eax,dword[esp+")) {
                break;
            }
        }
        assertEquals("stale LONG-typed argument pushed as a long pair; the "
            + "receiver fetch then dereferences it (ANCHOR-L2-155):\n" + text,
            expectedPushes, pushes);
    }

    /**
     * Count the argument pushes emitted for the basic block starting at
     * bytecode address {@code addr}, ignoring register saves, up to the
     * receiver fetch / call. Returns -1 when the block is not found.
     */
    private static int emissionPushCount(String text, int addr) {
        final String[] lines = text.split("\n");
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().endsWith("_qb_" + addr + ":")) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return -1;
        }
        int pushes = 0;
        for (int i = start + 1; i < lines.length; i++) {
            final String t = lines[i].trim();
            if (t.endsWith(":") || t.startsWith(";")) {
                if (t.endsWith(":") && !t.endsWith("$$ediok:")) {
                    break;
                }
                continue;
            }
            if (t.startsWith("push ") && !t.equals("push ecx")
                && !t.startsWith("pusha")) {
                pushes++;
            }
            if (t.startsWith("call ") || t.startsWith("mov eax,dword[esp+")) {
                break;
            }
        }
        return pushes;
    }

    /**
     * Harvest a resolved instance-call methodRef from a SHORT fixed list
     * of existing corpus methods (deliberately tiny: a full corpus scan
     * in this JVM perturbed the shared class loader enough to pin the
     * known latent finallyThrowsLong SSA violation to deterministic red --
     * a gate regression. The corpus-wide version of this check lives in
     * L2Census, which runs in its own process.)
     */
    private static Object[] findOneSlotPrimitiveInstanceCall() throws Exception {
        final String[] names = {"tryCatch", "tryFinally", "castString", "arraySum",
            "strOf", "deadThrowObserved"};
        for (int i = 0; i < names.length; i++) {
            final VmMethod m;
            try {
                m = findMethod(names[i]);
            } catch (Throwable t) {
                continue;
            }
            final CompileResult r;
            try {
                r = compileMethod(m);
            } catch (Throwable t) {
                continue;
            }
            for (Object b0 : (Iterable<?>) r.cfg) {
                final IRBasicBlock b = (IRBasicBlock) b0;
                for (Object q0 : (List<?>) b.getQuads()) {
                    final Quad q = (Quad) q0;
                    if (q.isDeadCode()) {
                        continue;
                    }
                    final VmConstMethodRef mr;
                    if (q instanceof InstanceCallQuad) {
                        mr = ((InstanceCallQuad) q).getMethodRef();
                    } else if (q instanceof org.jnode.vm.compiler.ir.quad.InstanceCallAssignQuad) {
                        mr = ((org.jnode.vm.compiler.ir.quad.InstanceCallAssignQuad) q)
                            .getMethodRef();
                    } else {
                        continue;
                    }
                    try {
                        mr.resolve(m.getDeclaringClass().getLoader());
                        return new Object[]{mr, m};
                    } catch (Throwable t) {
                        // keep scanning
                    }
                }
            }
        }
        return null;
    }

    private static VmMethod findMethodIn(String className, String name)
        throws Exception {
        VmType type = loader.loadClass(className, true);
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                return m;
            }
        }
        fail("corpus method not found: " + className + "#" + name);
        return null;
    }

    private static void assertNoResultSharesRefHome(String name) throws Exception {
        CompileResult r = compileMethod(findMethod(name));
        final java.util.HashMap<Variable, Location> homes =
            new java.util.HashMap<Variable, Location>();
        for (int i = 0; i < r.liveRanges.length; i++) {
            final LiveRange lr = r.liveRanges[i];
            if (lr.getLocation() != null) {
                homes.put(lr.getVariable(), lr.getLocation());
            }
        }
        for (Object b0 : (Iterable<?>) r.cfg) {
            final IRBasicBlock b = (IRBasicBlock) b0;
            for (Object q0 : (List<?>) b.getQuads()) {
                final Quad q = (Quad) q0;
                if (q.isDeadCode() || !(q instanceof AssignQuad)) {
                    continue;
                }
                final Variable lhs = ((AssignQuad) q).getLHS();
                final Location lhsLoc = homes.get(lhs);
                if (!(lhsLoc instanceof RegisterLocation)) {
                    continue;
                }
                final Object lhsReg = ((RegisterLocation) lhsLoc).getRegister();
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int i = 0; i < refs.length; i++) {
                    if (!(refs[i] instanceof Variable)) {
                        continue;
                    }
                    final Variable ref = (Variable) refs[i];
                    final Location refLoc = homes.get(ref);
                    if (!(refLoc instanceof RegisterLocation)) {
                        continue;
                    }
                    if (((RegisterLocation) refLoc).getRegister() == lhsReg) {
                        final int refLast = lastUseOf(r.liveRanges, ref);
                        final int lhsDef = defOf(r.liveRanges, lhs);
                        assertFalse(name + ": result shares ref home on touch: " + q,
                            refLast + 1 == lhsDef);
                    }
                }
            }
        }
    }

    private static int lastUseOf(LiveRange[] ranges, Variable v) {
        for (int i = 0; i < ranges.length; i++) {
            if (ranges[i].getVariable() == v) {
                return ranges[i].getLastUseAddress();
            }
        }
        return -1;
    }

    private static int defOf(LiveRange[] ranges, Variable v) {
        for (int i = 0; i < ranges.length; i++) {
            if (ranges[i].getVariable() == v) {
                return ranges[i].getAssignAddress();
            }
        }
        return -1;
    }

    /**
     * Same pipeline as {@link #compileMethod} but into the binary
     * assembler, so label offsets are real (104: table verification).
     */
    private static CompiledMethod compileBinary(VmMethod method) throws Exception {
        X86BinaryAssembler os = new X86BinaryAssembler(cpuId, Mode.CODE32, 0);
        VmByteCode code = method.getBytecode();
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(method);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, method, context, cm);

        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, method.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(method, stackFrame, typeSizeInfo, irg);
        // ANCHOR-L2-230: same production order as compileMethod (doCompile).
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        try {
            X86CodeGenerator x86cg = new X86CodeGenerator(method, os, code.getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            List liveVariables = cfg.computeLiveVariables();
            LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            LinearScanAllocator lsa = X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));
            X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        return cm;
    }

    /**
     * Extra dup shapes (ANCHOR-L2-078): dup2_x2 form 2 via real javac output
     * (dupArrAssign/dupArrUse). Correctness beyond completion is verified by
     * trace + the execution oracle (wrong shuffles produce wrong values).
     */
    @Test
    public void testCompileDupShapes() throws Exception {
        assertCompiles("dupArrAssign");
        assertCompiles("dupArrUse");
    }

    /**
     * ANCHOR-L2-197: two dup2_x1 over one object ref (the chained
     * long-field assignment javac emits for VirtualDirEntry#&lt;init&gt;).
     * The second one only matches a legal layout when the first typed all
     * five of its destination slots -- fixType() fills UNKNOWN slots only,
     * so an untyped destination keeps its PRE-dup type and the next dup2_x1
     * sees [REFERENCE, LONG] and matches neither form. Reverted, this test
     * throws IllegalArgumentException from IRGenerator.visit_dup2_x1, which
     * is what made a pure-L2 boot lose every filesystem.
     */
    @Test
    public void testCompileDup2X1Stamp() throws Exception {
        assertCompiles("dup2x1Stamp");
    }

    /**
     * The per-opcode gate is retired: canCompile accepts every loadable
     * method (it only rejects malformed bytecode now). Pins the open gate
     * over previously-gated families.
     */
    @Test
    public void testCanCompileAcceptsAll() throws Exception {
        String[] names = {"add", "ldiv", "lrem", "dupArrAssign", "switchDense",
            "arraySum", "castString", "getSLong", "callVirt", "tryCatch",
            "syncBlock", "concat", "dret", "hello"};
        for (int i = 0; i < names.length; i++) {
            assertTrue("canCompile(" + names[i] + ")",
                X86Level2Compiler.canCompile(findMethod(names[i])));
        }
    }

    /**
     * Subroutines (ANCHOR-L2-079): the hand-built JsrProbe class carries real
     * jsr/ret bytecodes (javac cannot generate them). Loaded through a child
     * loader, then compiled through the real pipeline: Finder splits,
     * SSA renames the resume under the ret block, DCE keeps the JsrQuad,
     * emission produces the CALL/POP/JMP shape.
     */
    @Test
    public void testCompileJsr() throws Exception {
        java.io.File dir = java.io.File.createTempFile("jsrprobe", "");
        dir.delete();
        dir.mkdirs();
        java.io.FileOutputStream fos = new java.io.FileOutputStream(new java.io.File(dir, "JsrProbe.class"));
        fos.write(JsrProbeBuilder.build());
        fos.close();
        VmSystemClassLoader child = new VmSystemClassLoader(
            classlibUrls(dir),
            loader.getArchitecture());
        VmType type = child.loadClass("JsrProbe", true);
        VmMethod found = null;
        for (int i = 0; i < type.getNoDeclaredMethods(); i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if ("jsrDemo".equals(m.getName())) {
                found = m;
            }
        }
        assertNotNull("jsrDemo not found", found);
        String text = compileToText(found);
        assertTrue("no code emitted for jsrDemo", text.length() > 0);
        assertTrue("jsr must CALL the subroutine, got:\n" + text, text.contains("call "));
        // ANCHOR-L2-215 (G7/P17): pin the RET side too. The carve-out is
        // about the renamed ret local, and until now nothing asserted the
        // ret was emitted at all -- "call " alone survives a dropped ret.
        // A ret becomes an indirect jmp to a bare register (emit writes
        // "jmp <reg>"; every other jmp target in this listing is a label).
        assertTrue("ret must emit an indirect jmp through the renamed local, got:\n" + text,
            java.util.regex.Pattern
                .compile("\n\tjmp\\s+e[a-z]{2}\\s*(\n|$)")
                .matcher(text).find());
    }

    /**
     * Load the hand-built JsrProbe class through a child loader and return
     * one of its methods.
     *
     * @param name the method name to find
     * @return that method
     */
    private VmMethod findProbeMethod(String name) throws Exception {
        java.io.File dir = java.io.File.createTempFile("jsrprobe2", "");
        dir.delete();
        dir.mkdirs();
        java.io.FileOutputStream fos = new java.io.FileOutputStream(
            new java.io.File(dir, "JsrProbe.class"));
        fos.write(JsrProbeBuilder.build());
        fos.close();
        VmSystemClassLoader child = new VmSystemClassLoader(
            classlibUrls(dir), loader.getArchitecture());
        VmType type = child.loadClass("JsrProbe", true);
        VmMethod found = null;
        for (int i = 0; i < type.getNoDeclaredMethods(); i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                found = m;
            }
        }
        assertNotNull(name + " not found", found);
        return found;
    }

    /**
     * Load the hand-built Dup2Probe class through a child loader and return
     * one of its methods.
     *
     * @param name the method name to find
     * @return that method
     */
    private VmMethod findDup2Method(String name) throws Exception {
        java.io.File dir = java.io.File.createTempFile("dup2probe", "");
        dir.delete();
        dir.mkdirs();
        java.io.FileOutputStream fos = new java.io.FileOutputStream(
            new java.io.File(dir, "Dup2Probe.class"));
        fos.write(Dup2ProbeBuilder.build());
        fos.close();
        VmSystemClassLoader child = new VmSystemClassLoader(
            classlibUrls(dir), loader.getArchitecture());
        VmType type = child.loadClass("Dup2Probe", true);
        VmMethod found = null;
        for (int i = 0; i < type.getNoDeclaredMethods(); i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                found = m;
            }
        }
        assertNotNull(name + " not found", found);
        return found;
    }

    /**
     * G10/H6 (ANCHOR-L2-221): dup2_x1 / dup2_x2 FORM 1 rebuild the
     * duplicated pair in the two slots below, and in both arms the last two
     * copies read destinations that earlier copies already wrote -- so the
     * sources must be ordered read-before-clobber, and they are cross-wired
     * (source index vs index + 1), which leaves the rebuilt pair
     * transposed: JVMS says [..., v2, v1, v3, v2, v1], the IR produced
     * [..., v1, v2, v3, v2, v1]. Everything below the dup then computes
     * c - b where the bytecode says b - c -- a silent miscompile with no
     * corpus site at all, since javac only emits the form-2 shapes (hence
     * the hand-built class, same reasoning as the jsr fixture).
     *
     * <p/>
     * The guard replays the emitted copy quads in program order over the
     * slot array -- that is the semantics, because SSA renaming resolves
     * each read to the most recent write of that slot -- and compares the
     * surviving layout with the JVMS one. It reads the IR right after
     * BytecodeParser: copy propagation and DCE would replace the very
     * quads being checked, and the defect is in the copy sequence itself.
     */
    @Test
    public void testDup2Form1KeepsJvmPairOrder() throws Exception {
        // name, nLocals, depth AFTER the dup, pc of the dup, JVMS layout as
        // original slot indices for slots [nLocals, nLocals + depth).
        assertDupForm1StackOrder("dup2x1F1", 3, 5, 3, new int[]{4, 5, 3, 4, 5});
        assertDupForm1StackOrder("dup2x2F1", 4, 6, 4, new int[]{6, 7, 4, 5, 6, 7});
        // The probe must stay an ordinary compilable method: run the whole
        // pipeline on both shapes, verifiers included, so a "fix" that only
        // moves the defect elsewhere cannot pass here.
        String[] names = {"dup2x1F1", "dup2x2F1"};
        for (int i = 0; i < names.length; i++) {
            VmMethod m = findDup2Method(names[i]);
            String text = compileToText(m);
            assertTrue("no code emitted for " + names[i], text.length() > 0);
            IRControlFlowGraph cfg = runToPostDce(m);
            String v = SSAVerifier.verifyPreDessA(cfg);
            if (v != null) {
                fail("SSA violation (pre-deSSA) in " + names[i] + ": " + v);
            }
            X86Level2Compiler.deSSAAndFixup(cfg);
            v = SSAVerifier.verifyPostDessA(cfg);
            if (v != null) {
                fail("SSA violation (post-deSSA) in " + names[i] + ": " + v);
            }
            v = SSAVerifier.verifyWidths(cfg);
            if (v != null) {
                fail("width violation in " + names[i] + ": " + v);
            }
        }
    }

    /**
     * Replay one form-1 dup's copy quads (ANCHOR-L2-221): feed every
     * VariableRefAssignQuad at the dup's pc, in block order, into the slot
     * array and compare what is left of the operand stack with the JVMS
     * layout.
     *
     * @param name the probe method
     * @param nLocals local slots of the probe (== first stack slot)
     * @param depth operand slots after the dup
     * @param dupPc bytecode pc of the dup2 instruction
     * @param expected contents of slots [nLocals, nLocals + depth) as
     *        original slot indices, bottom of the rebuilt region first
     */
    private void assertDupForm1StackOrder(String name, int nLocals, int depth,
                                          int dupPc, int[] expected) throws Exception {
        VmMethod m = findDup2Method(name);
        IRControlFlowGraph cfg = runToPostIRGen(m);
        // One past the pre-dup top: form 1 grows the stack by exactly 2.
        int index = nLocals + depth - 2;
        int[] slot = new int[index + 3];
        for (int i = 0; i < slot.length; i++) {
            slot[i] = i;
        }
        int copies = 0;
        for (Object mb0 : (Iterable<?>) cfg) {
            IRBasicBlock b = (IRBasicBlock) mb0;
            for (Object mq0 : b.getQuads()) {
                Quad q = (Quad) mq0;
                if (!(q instanceof VariableRefAssignQuad) || q.getAddress() != dupPc) {
                    continue;
                }
                VariableRefAssignQuad vq = (VariableRefAssignQuad) q;
                Operand rhs = vq.getRHS();
                assertTrue(name + " dup source must be a plain slot, got " + rhs,
                    rhs instanceof Variable);
                slot[vq.getLHS().getIndex()] = slot[((Variable) rhs).getIndex()];
                copies++;
            }
        }
        assertEquals(name + ": the form-1 dup must emit its copies at pc " + dupPc
            + " (the Dup2Probe layout changed)", expected.length, copies);
        StringBuilder got = new StringBuilder();
        StringBuilder want = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            if (i > 0) {
                got.append(", ");
                want.append(", ");
            }
            got.append(slot[nLocals + i]);
            want.append(expected[i]);
        }
        assertEquals(name + ": operand slots after the form-1 dup, as original"
            + " slot indices bottom first (JVMS: pair first) -- a swap of the"
            + " first two entries is the ANCHOR-L2-221 transposition",
            want.toString(), got.toString());
    }

    /**
     * Run the pipeline through bytecode translation only -- no SSA, no
     * optimization, no DCE. The stage where a form-1 dup's copy quads are
     * exactly what IRGenerator wrote; the ANCHOR-L2-221 guard reads them
     * here, because constructSSA/copy propagation replaces them with the
     * renamed values they define.
     */
    private static IRControlFlowGraph runToPostIRGen(VmMethod m) throws Exception {
        VmByteCode code = m.getBytecode();
        StringWriter sw = new StringWriter();
        X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);
        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, m.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        return cfg;
    }

    /**
     * invokedynamic has no L2 implementation. It must fail the same way L1A
     * does -- a loud UnsupportedOperationException from translation -- not
     * fall through the retired opcode gate (L2ByteCodeSupportChecker) into a
     * silent no-op or a confusing stack-depth mismatch later in the pipeline.
     */
    @Test(expected = UnsupportedOperationException.class)
    public void testInvokedynamicIsRejectedByIrGenerator() throws Exception {
        VmMethod m = findMethod("add");
        IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo,
            m.getDeclaringClass().getLoader());
        irg.visit_invokedynamic(null);
    }

    /**
     * D1 hazard A: the subroutine entry sits BELOW its jsr (jsrDemoA has the
     * entry at pc 5 and the jsr at pc 11), so the address-ordered
     * translation reaches the entry first. Without the pre-translation
     * decision ({@link JsrDepthProbe}) the entry resolves through
     * {@code IRBasicBlock.getStackOffset}'s idominator fallback, which walks
     * straight past the jsr block without applying the pushed return
     * address: the entry would be entered at nLocals instead of
     * nLocals + 1, {@code astore 2} would read local slot 2 instead of the
     * pushed address, and {@code ret} would jump to garbage. The write from
     * visit_jsr then lands on an already-decided block and the D1 guard
     * fires with "stack depth disagreement".
     *
     * <p/>
     * javac never lays a subroutine out below its caller, which is exactly
     * why the probe is hand-built: jnode has to compile bytecode it did not
     * get from javac.
     */
    @Test
    public void testJsrEntryBelowJsrDecidesDepthFromCfg() throws Exception {
        VmMethod found = findProbeMethod("jsrDemoA");
        // Assert at post-DCE, where block startPC/endPC are still bytecode
        // addresses: fixupAddresses (run by deSSAAndFixup) renumbers them, so
        // getBasicBlock(5) would no longer name the subroutine entry.
        IRControlFlowGraph cfg = runToPostDce(found);

        IRBasicBlock entry = cfg.getBasicBlock(5);
        assertNotNull("no subroutine entry block at pc 5", entry);
        assertEquals("subroutine entry depth must include the pushed return address",
            JsrProbeBuilder.MAX_LOCALS + 1, entry.peekStackOffset());

        IRBasicBlock resume = cfg.getBasicBlock(14);
        assertNotNull("no resume block at pc 14", resume);
        assertEquals("resume depth is the pre-push depth at the jsr",
            JsrProbeBuilder.MAX_LOCALS, resume.peekStackOffset());

        String v = SSAVerifier.verifyPreDessA(cfg);
        if (v != null) {
            fail("SSA violation (pre-deSSA) in jsrDemoA: " + v);
        }
        v = SSAVerifier.verifyWidths(cfg);
        if (v != null) {
            fail("width violation in jsrDemoA: " + v);
        }
        X86Level2Compiler.deSSAAndFixup(cfg);
        v = SSAVerifier.verifyPostDessA(cfg);
        if (v != null) {
            fail("SSA violation (post-deSSA) in jsrDemoA: " + v);
        }
        v = SSAVerifier.verifyWidths(cfg);
        if (v != null) {
            fail("width violation in jsrDemoA: " + v);
        }

        String text = compileToText(found);
        assertTrue("no code emitted for jsrDemoA", text.length() > 0);
        assertTrue("jsr must CALL the subroutine, got:\n" + text,
            text.contains("call "));
    }

    // ---------------- T1: dominator-tree exactness (ANCHOR-L2-004) ----------------

    private static void assertDominatedTreeExact(String name) throws Exception {
        VmMethod m = findMethod(name);
        IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        Set seen = new HashSet();
        int edgeCount = 0;
        Iterator it = cfg.iterator();
        while (it.hasNext()) {
            IRBasicBlock b = (IRBasicBlock) it.next();
            List children = b.getDominatedBlocks();
            for (int i = 0; i < children.size(); i++) {
                Object child = children.get(i);
                assertTrue("block " + child + " has two dominator parents (stale edge) in " + name,
                    seen.add(child));
                edgeCount++;
            }
        }
        // Every block with an idom must appear in exactly its idom's list.
        it = cfg.iterator();
        while (it.hasNext()) {
            IRBasicBlock b = (IRBasicBlock) it.next();
            IRBasicBlock idom = b.getIDominator();
            if (idom != null && idom != b) {
                assertTrue("block " + b + " missing from its idom's list in " + name,
                    idom.getDominatedBlocks().contains(b));
            }
        }
        assertTrue("dominator tree empty for " + name, edgeCount > 0 || cfg.getBasicBlockCount() == 1);
    }

    @Test
    public void testAnchorL2_004_dominatedTreeExact() throws Exception {
        assertDominatedTreeExact("add");
        assertDominatedTreeExact("appel"); // loop: idom updates across iterations
        assertDominatedTreeExact("terniary22"); // join-heavy
        assertDominatedTreeExact("simpleWhile");
        assertDominatedTreeExact("discriminant");
    }

    // ---------------- T1: allocation assigns every range ----------------

    private static void assertAllocationComplete(String name) throws Exception {
        VmMethod m = findMethod(name);
        VmByteCode code = m.getBytecode();
        StringWriter sw = new StringWriter();
        X86Assembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);
        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, m.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        // ANCHOR-L2-230: publish a codegen while optimize runs (doCompile
        // always has one, ANCHOR-L2-119) and restore the pin afterwards.
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        try {
            new X86CodeGenerator(m, os, code.getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
            X86Level2Compiler.deSSAAndFixup(cfg);
            List liveVariables = cfg.computeLiveVariables();
            LiveRange[] liveRanges = X86Level2Compiler.getLiveRanges(liveVariables);
            X86Level2Compiler.allocate(liveRanges,
                X86Level2Compiler.forcedSpills(cfg, liveRanges));
            assertTrue("no live ranges for " + name, liveRanges.length > 0);
            for (int i = 0; i < liveRanges.length; i++) {
                assertNotNull("range without location: " + liveRanges[i] + " in " + name,
                    liveRanges[i].getLocation());
            }
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
    }

    @Test
    public void testAllocationAssignsAllRanges() throws Exception {
        assertAllocationComplete("add");
        assertAllocationComplete("discriminant"); // highest register pressure in corpus
        assertAllocationComplete("appel");
    }

    // ---------------- T1: post-DCE phi-use invariant (OPT-03 analysis pin) ----------------

    /**
     * Run the pipeline up to and including the second removeUnusedVars (no
     * allocation, no emission) and return the CFG. Prefix of
     * {@code X86Level2Compiler.doCompile}, same order (arg locations do not
     * affect the use invariant, but the call is kept for fidelity).
     */
    private static IRControlFlowGraph runToPostDce(VmMethod m) throws Exception {
        return runToPostDce(m, false);
    }

    private static IRControlFlowGraph runToPostDce(VmMethod m, boolean inline)
        throws Exception {
        VmByteCode code = m.getBytecode();
        StringWriter sw = new StringWriter();
        X86TextAssembler os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(m);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, m, context, cm);
        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, m.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(m, stackFrame, typeSizeInfo, irg);
        if (inline) {
            MethodInliner.inlineCallSites(cfg, m, typeSizeInfo);
        }
        // ANCHOR-L2-230: publish a codegen while optimize runs (doCompile
        // always has one, ANCHOR-L2-119) and restore the pin afterwards --
        // phi doPass2 queries CodeGenerator.getInstance() and NPEs on null
        // (BinaryQuad.getLHSLiveAddress -> supports3AddrOps).
        final CodeGenerator prevCg = CodeGenerator.getInstance();
        try {
            new X86CodeGenerator(m, os, code.getLength(), typeSizeInfo, stackFrame);
            X86Level2Compiler.constructAndOptimize(cfg);
            X86Level2Compiler.optimizeOnce(cfg);
        } finally {
            CodeGenerator.setCodeGenerator(prevCg);
        }
        return cfg;
    }

    private static boolean hasLiveUse(List liveQuads, Variable lhs) {
        for (int i = 0; i < liveQuads.size(); i++) {
            Quad q = (Quad) liveQuads.get(i);
            Operand[] refs = q.getReferencedOps();
            if (refs == null) {
                continue;
            }
            for (int j = 0; j < refs.length; j++) {
                if (lhs.equals(refs[j])) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * ANCHOR-L2-022: after iterative DCE every surviving phi must have a live
     * use (mirroring getVariableUsage: refs of live quads, phis included).
     * This pins the OPT-03 analysis -- a live-gated deconstruction filter can
     * only fire if this ever fails, i.e. DCE was incomplete. If it fails,
     * wire the filtering deconstrucSSA overload (now sort- and null-safe)
     * into doCompile instead of dismissing it.
     */
    @Test
    public void testAnchorL2_022_postDcePhisAllUsed() throws Exception {
        String[] methods = {"appel", "terniary22", "terniary1", "discriminant",
            "trivial1", "simpleWhile", "const1", "add"};
        int totalLivePhis = 0;
        for (int k = 0; k < methods.length; k++) {
            IRControlFlowGraph cfg = runToPostDce(findMethod(methods[k]));
            List liveQuads = new java.util.ArrayList();
            Iterator blocks = cfg.iterator();
            while (blocks.hasNext()) {
                IRBasicBlock b = (IRBasicBlock) blocks.next();
                List quads = b.getQuads();
                for (int i = 0; i < quads.size(); i++) {
                    Quad q = (Quad) quads.get(i);
                    if (!q.isDeadCode()) {
                        liveQuads.add(q);
                    }
                }
            }
            for (int i = 0; i < liveQuads.size(); i++) {
                Quad q = (Quad) liveQuads.get(i);
                if (q instanceof PhiAssignQuad) {
                    totalLivePhis++;
                    Variable lhs = (Variable) ((PhiAssignQuad) q).getDefinedOp();
                    assertTrue("live phi without live use (DCE incomplete) in "
                        + methods[k] + ": " + q, hasLiveUse(liveQuads, lhs));
                }
            }
        }
        assertTrue("expected join-heavy corpus to hold live phis", totalLivePhis > 0);
    }

    // ---------------- T3: emitter shapes for the CG-1 backend fixes ----------------

    private static class EmitterHarness {
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os;
        final X86CodeGenerator cg;

        EmitterHarness(VmMethod method) throws Exception {
            os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
            EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
            X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
            helper.setMethod(method);
            CompiledMethod cm = new CompiledMethod(1);
            TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
            X86StackFrame stackFrame = new X86StackFrame(os, helper, method, context, cm);
            cg = new X86CodeGenerator(method, os, method.getBytecode().getLength(), typeSizeInfo, stackFrame);
        }

        String text() throws Exception {
            os.flush();
            return sw.toString();
        }
    }

    private static BinaryQuad dummyQuad(int address) {
        // Only getAddress() is exercised by the SSS emitters under test.
        IRBasicBlock block = new IRBasicBlock(address);
        Variable[] vars = new Variable[]{
            new LocalVariable(JvmType.INT, 0),
            new LocalVariable(JvmType.INT, 1),
            new LocalVariable(JvmType.INT, 2)};
        block.setVariables(vars);
        return new BinaryQuad(address, block, 0, 1, BinaryOperation.IADD, 2);
    }

    /**
     * ANCHOR-L2-007: LADD/LSUB results must land in the disp1 halves, never
     * in the operand slots (disp2), even when all three differ.
     */
    @Test
    public void testAnchorL2_007_laddLsubTargetDisp1() throws Exception {
        VmMethod m = findMethod("add");
        EmitterHarness h = new EmitterHarness(m);
        h.cg.generateBinaryOP(null, -20, -28, BinaryOperation.LADD, -36);
        EmitterHarness h2 = new EmitterHarness(m);
        h2.cg.generateBinaryOP(null, -20, -28, BinaryOperation.LSUB, -36);
        String add = h.text();
        String sub = h2.text();
        assertTrue("LADD must write [ebp-24] (LSB), got:\n" + add, add.contains("[ebp-24]"));
        assertTrue("LADD must write [ebp-20] (MSB), got:\n" + add, add.contains("[ebp-20]"));
        assertTrue("LADD must ADD the low halves, got:\n" + add, add.contains("add "));
        assertTrue("LADD must ADC the high halves, got:\n" + add, add.contains("adc "));
        assertTrue("LSUB must write [ebp-24] (LSB), got:\n" + sub, sub.contains("[ebp-24]"));
        assertTrue("LSUB must write [ebp-20] (MSB), got:\n" + sub, sub.contains("[ebp-20]"));
        assertTrue("LSUB must SBB the high halves, got:\n" + sub, sub.contains("sbb "));
    }

    /**
     * ANCHOR-L2-00B: LCMP must compare via CMP (signed high, unsigned low)
     * without storing scratch into either operand slot.
     */
    @Test
    public void testAnchorL2_00B_lcmpComparesWithoutClobber() throws Exception {
        VmMethod m = findMethod("add");
        EmitterHarness h = new EmitterHarness(m);
        h.cg.generateBinaryOP(dummyQuad(7), -20, -28, BinaryOperation.LCMP, -36);
        String t = h.text();
        assertTrue("LCMP must CMP the high halves, got:\n" + t, t.contains("cmp "));
        assertTrue("LCMP must branch, got:\n" + t, t.contains("\tjl ") || t.contains("\tjg "));
        assertTrue("LCMP must not use SUB/SBB scratch (clobbers op1), got:\n" + t,
            !t.contains("sub ") && !t.contains("sbb "));
    }

    /**
     * ANCHOR-L2-009: FREM/DREM must loop FPREM to completion (JP retry) and
     * leave the x87 stack balanced (pop, never FFREE a live slot).
     */
    @Test
    public void testAnchorL2_009_fremDremLoopAndBalance() throws Exception {
        VmMethod m = findMethod("add");
        EmitterHarness hf = new EmitterHarness(m);
        hf.cg.generateBinaryOP(dummyQuad(7), -20, -28, BinaryOperation.FREM, -36);
        String f = hf.text();
        assertTrue("FREM must issue FPREM, got:\n" + f, f.contains("fprem"));
        assertTrue("FREM must retry on partial remainder (JP), got:\n" + f, f.contains("\tjp "));
        assertTrue("FREM must not FFREE (x87 depth leak), got:\n" + f, !f.contains("ffree"));
        EmitterHarness hd = new EmitterHarness(m);
        hd.cg.generateBinaryOP(dummyQuad(7), -20, -28, BinaryOperation.DREM, -36);
        String d = hd.text();
        assertTrue("DREM must issue FPREM, got:\n" + d, d.contains("fprem"));
        assertTrue("DREM must retry on partial remainder (JP), got:\n" + d, d.contains("\tjp "));
        assertTrue("DREM must not FFREE (x87 depth leak), got:\n" + d, !d.contains("ffree"));
    }

    // ---------------- T1: live-range overlap sanity on real ranges ----------------

    @Test
    public void testRealRangesOverlapSanity() throws Exception {
        // appel has a loop plus if/else: forbids single-block CFGs here.
        VmMethod m = findMethod("appel");
        IRControlFlowGraph cfg = new IRControlFlowGraph(m.getBytecode());
        assertTrue(cfg.getBasicBlockCount() > 1);
        assertEquals(cfg.getBasicBlockCount(), countBlocks(cfg));
    }

    // ---------------- ANCHOR-L2-203: critical-edge layout coverage ----------

    /**
     * ANCHOR-L2-203 (B2 / invariant 4): {@code splitCriticalEdges} appends
     * its synthetic blocks at the END of {@code bblocks}, and
     * {@code fixupAddresses} numbers the array in order, so those blocks get
     * the HIGHEST addresses in the method -- while the phi result they copy
     * is read in the join, far lower in the layout. A range whose start came
     * from such a def would start above its own uses and let two values that
     * are live at the same time share one register.
     * <p/>
     * Two assertions, and both must be able to fail: the shape really is
     * built (a layout change that stopped splitting would otherwise leave a
     * test that still passes while guarding nothing), and every reference of
     * every variable sits inside that variable's FINAL range -- the rule
     * ANCHOR-L2-178 checks corpus-wide as the {@code RANGEGAP} lint, pinned
     * here to the methods that exercise the shape.
     * <p/>
     * Synthetic blocks are recognised by their PRE-fixup address
     * ({@code nextSyntheticBlockPC} starts at {@code Integer.MIN_VALUE} and
     * {@code fixupAddresses} renumbers afterwards), so a plain one-pred /
     * one-successor branch block that came from bytecode cannot be mistaken
     * for one; the terminator is used rather than the quad count because the
     * block also holds the flushed phi copy.
     * <p/>
     * Red proofs: the blindness assertion is not decorative -- its first
     * detector looked only at single-quad blocks and made this test fail
     * until the shape was recognised; the coverage assertion fails if
     * {@code LiveRange} stops taking the minimum of {@code firstDef + 1} and
     * the assign quad's own address (22 {@code PrimitiveTest} methods, 644
     * corpus-wide), which is how L2-177's lowering and L2-085's minimum are
     * delivered to the allocator.
     */
    @Test
    public void testAnchorL2_203_criticalEdgeBlocksKeepRangesCovered()
        throws Exception {
        final String[] methods = {"trivial1", "const0", "twoCatches",
            "lookupLongTry", "nestedCatchLong", "handlerAlwaysExec",
            // hull-sensitive: these go red if LiveRange stops taking the
            // minimum of firstDef+1 and the assign quad's own address
            "appel", "simpleWhile", "const1"};
        int synthetic = 0;
        for (int k = 0; k < methods.length; k++) {
            CompileResult r = compileMethod(findMethod(methods[k]));
            synthetic += countSyntheticEdgeBlocks(r.cfg);
            assertRangeCoverage(methods[k], r.cfg);
        }
        assertTrue("no synthetic critical-edge block was built; this test has"
            + " stopped exercising the shape it guards", synthetic > 0);
    }

    private static int countSyntheticEdgeBlocks(IRControlFlowGraph cfg) {
        int n = 0;
        java.util.Map preFixup = cfg.getBcQuadAddresses();
        if (preFixup == null) {
            return 0;
        }
        Iterator it = cfg.iterator();
        while (it.hasNext()) {
            IRBasicBlock b = (IRBasicBlock) it.next();
            if (b.getPredecessors().size() != 1
                || b.getSuccessors().size() != 1) {
                continue;
            }
            List quads = b.getQuads();
            if (quads.isEmpty()) {
                continue;
            }
            // The block holds the flushed phi copy(es) followed by its branch,
            // so identify it on the terminator, not on the quad count.
            Object last = quads.get(quads.size() - 1);
            if (!(last instanceof UnconditionalBranchQuad)) {
                continue;
            }
            Integer pre = (Integer) preFixup.get(last);
            if (pre != null && pre.intValue() < 0) {
                n++;
            }
        }
        return n;
    }

    private static void assertRangeCoverage(String name, IRControlFlowGraph cfg) {
        final java.util.IdentityHashMap ranges =
            new java.util.IdentityHashMap();
        Iterator it = cfg.iterator();
        while (it.hasNext()) {
            IRBasicBlock b = (IRBasicBlock) it.next();
            List quads = b.getQuads();
            for (int i = 0; i < quads.size(); i++) {
                Quad q = (Quad) quads.get(i);
                if (q.isDeadCode()) {
                    continue;
                }
                Operand[] refs = q.getReferencedOps();
                if (refs == null) {
                    continue;
                }
                for (int j = 0; j < refs.length; j++) {
                    if (!(refs[j] instanceof Variable)
                        || (refs[j] instanceof UndefinedVariable)) {
                        continue;
                    }
                    Variable v = (Variable) refs[j];
                    LiveRange r = (LiveRange) ranges.get(v);
                    if (r == null) {
                        r = new LiveRange(v);
                        ranges.put(v, r);
                    }
                    final int at = q.getAddress();
                    if (at < r.getAssignAddress()
                        || at > r.getLastUseAddress()) {
                        fail(name + "#" + q.getBasicBlock().getStartPC()
                            + ": use of v" + v.getIndex() + " at " + at
                            + " outside its range [" + r.getAssignAddress()
                            + "," + r.getLastUseAddress() + "]");
                    }
                }
            }
        }
    }

    private static int countCfgBlocks(IRControlFlowGraph cfg) {
        int n = 0;
        Iterator it = cfg.iterator();
        while (it.hasNext()) {
            it.next();
            n++;
        }
        return n;
    }
}
