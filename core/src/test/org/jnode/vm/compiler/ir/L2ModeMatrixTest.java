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

import org.jnode.assembler.x86.X86Constants.Mode;
import org.jnode.assembler.x86.X86Register;
import org.jnode.assembler.x86.X86TextAssembler;
import org.jnode.vm.JvmType;
import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmConstMethodRef;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.compiler.CompiledMethod;
import org.jnode.vm.compiler.EntryPoints;
import org.jnode.vm.compiler.ir.StackLocation;
import org.jnode.vm.compiler.ir.StackVariable;
import org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.SpecialCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConstantRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.ArrayAssignQuad;
import org.jnode.vm.compiler.ir.TopStackLocation;
import org.jnode.vm.compiler.ir.LongConstant;
import org.jnode.vm.compiler.ir.quad.BinaryOperation;
import org.jnode.vm.compiler.ir.quad.ArrayLengthAssignQuad;
import org.jnode.vm.compiler.ir.quad.BinaryQuad;
import org.jnode.vm.compiler.ir.quad.JsrQuad;
import org.jnode.vm.compiler.ir.quad.RetQuad;
import org.jnode.vm.compiler.ir.quad.UnaryOperation;
import org.jnode.vm.compiler.ir.quad.UnaryQuad;
import org.jnode.vm.facade.TypeSizeInfo;
import org.jnode.vm.facade.VmUtils;
import org.jnode.vm.x86.VmX86Architecture32;
import org.jnode.vm.x86.X86CpuID;
import org.jnode.vm.x86.compiler.X86CompilerHelper;
import org.jnode.vm.x86.compiler.l2.X86CodeGenerator;
import org.jnode.vm.x86.compiler.l2.X86StackFrame;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Host-runnable T3 mode-matrix tests for the L2 x86 emitters (CG-2,
 * ANCHOR-L2-010/011).
 * <p/>
 * Every integer ALU op is driven through every reachable addressing-mode
 * combination (lhs R/S x op1 R/C/S x op2 R/C/S, minus the constant-folded
 * C/C pairs that never reach the backend) against {@code X86TextAssembler}:
 * emission must not throw and must contain the expected mnemonic. Unary
 * converts, the FP-compare wiring (ANCHOR-L2-010) and the currently pinned
 * long/double limitations (CG-3 punchlist) are covered the same way.
 */
public class L2ModeMatrixTest {

    private static final int R = 0;
    private static final int C = 1;
    private static final int S = 2;

    private static VmSystemClassLoader loader;
    private static X86CpuID cpuId;
    private static VmMethod anyMethod;

    @BeforeClass
    public static void initVm() throws Exception {
        // Shared bootstrap: VmImpl allows a single instantiation per JVM.
        L2TestVm.init();
        loader = L2TestVm.getLoader();
        cpuId = L2TestVm.getCpuId();
        VmType type = loader.loadClass("org.jnode.vm.compiler.ir.PrimitiveTest", true);
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if ("add".equals(m.getName())) {
                anyMethod = m;
            }
        }
        if (anyMethod == null) {
            fail("corpus method add not found");
        }
    }

    /**
     * ANCHOR-L2-258: a spilled integer constant whose use was not immediate-
     * folded must be materialized. Inlining exposes this when a copied constant
     * is read through its stack home before idiv; emitting no store leaves the
     * divisor as zero and raises a hardware #DE.
     */
    @Test
    public void testSpilledIntConstantDefIsMaterialized() throws Exception {
        EmitterHarness h = new EmitterHarness();
        IRBasicBlock block = new IRBasicBlock(0);
        StackVariable v = new StackVariable(JvmType.INT, 0);
        v.setLocation(new StackLocation(-60));
        ConstantRefAssignQuad q = new ConstantRefAssignQuad(0, block, v,
            Constant.getInstance(4));
        q.generateCode(h.cg);
        final String text = h.text();
        assertTrue("spilled int constant must be written to its home; got:\n" + text,
            text.contains("mov dword[ebp-60],0x00000004"));
    }

    /**
     * ANCHOR-L2-258: TOPS is a valid call-argument location for VM-generated
     * values (including serialization constructor accessors). It is already
     * on the machine stack in call order, so writeParameters must not push
     * it again or reject it.
     */
    @Test
    public void testTopStackCallArgumentIsAcceptedWithoutPush() throws Exception {
        EmitterHarness h = new EmitterHarness();
        IRBasicBlock block = new IRBasicBlock(0);
        StackVariable value = new StackVariable(JvmType.REFERENCE, 0);
        block.setVariables(new StackVariable[]{value});
        value.setLocation(new TopStackLocation());
        java.lang.reflect.Constructor<?> cc = org.jnode.vm.classmgr.VmConstClass.class
            .getDeclaredConstructor(String.class);
        cc.setAccessible(true);
        Object classRef = cc.newInstance("java.lang.Object");
        java.lang.reflect.Constructor<?> cr = org.jnode.vm.classmgr.VmConstMethodRef.class
            .getDeclaredConstructor(org.jnode.vm.classmgr.VmConstClass.class,
                String.class, String.class);
        cr.setAccessible(true);
        org.jnode.vm.classmgr.VmConstMethodRef methodRef =
            (org.jnode.vm.classmgr.VmConstMethodRef) cr.newInstance(classRef,
                "<init>", "()V");
        SpecialCallAssignQuad q = new SpecialCallAssignQuad(0, block, 0,
            methodRef, new int[]{0});
        q.generateCode(h.cg);
        final String text = h.text();
        assertFalse("TOPS argument is already on the stack and needs no push: " + text,
            text.contains("push") || text.contains("pop"));
    }

    /**
     * ANCHOR-L2-165: a shift whose DESTINATION is ECX. x86 takes the count in
     * CL, so staging the count into ECX overwrote the value the destination
     * held, the shift operated on the count, and the destination came back
     * unchanged -- `d = d << n` silently computed nothing (report 1.4, 12
     * arms). The value must now be parked, the shift run in the scratch
     * register, and the result moved back.
     *
     * The existing matrix only asserted the MNEMONIC, never a value, so this
     * shape was invisible (report invariant 5). This asserts the structure
     * for every shift op with dst == ECX, and that the value still reaches
     * the scratch register.
     */
    @Test
    public void testShiftWithDestinationEcxKeepsTheValue() throws Exception {
        int[] kinds = {0, 1, 2};
        BinaryOperation[] ops = {BinaryOperation.ISHL, BinaryOperation.ISHR,
            BinaryOperation.IUSHR};
        for (int i = 0; i < kinds.length; i++) {
            EmitterHarness h = new EmitterHarness();
            // destination ECX, value from EBX, count from ESI (not ECX)
            h.cg.generateBinaryOP(X86Register.ECX, X86Register.EBX, ops[i],
                X86Register.ESI);
            String text = h.text();
            String low = text.toLowerCase();
            assertTrue(ops[i] + " with dst=ECX must park the value before the "
                + "count is staged: " + text, low.contains("push ecx"));
            assertTrue(ops[i] + " with dst=ECX must move the value into the "
                + "scratch register: " + text, low.contains("mov eax,dword[esp")
                    || low.contains("mov eax, dword[esp"));
            assertTrue(ops[i] + " with dst=ECX must move the result back: "
                + text, low.contains("mov ecx,eax")
                    || low.contains("mov ecx, eax")
                    || low.contains("mov ecx,dword eax")
                    || low.contains("mov ecx, dword eax"));
        }
    }

    /**
     * ANCHOR-L2-254: the spilled-count shift arms
     * ({@code generateBinaryOP(reg1, reg2, op, disp3)} and
     * {@code generateBinaryOP(reg1, disp2, op, disp3)}) staged the count
     * into ECX with an inline push/mov/shift/pop. When the destination was
     * ECX that overwrote the value and shifted the count instead, then put
     * the unchanged value back -- `data[i] <<= shift` was a no-op. Both
     * arms must use the parking path, exactly like the reg3 arms pinned by
     * {@link #testShiftWithDestinationEcxKeepsTheValue()}.
     */
    @Test
    public void testShiftWithDestinationEcxAndSpilledCountKeepsTheValue() throws Exception {
        BinaryOperation[] ops = {BinaryOperation.ISHL, BinaryOperation.ISHR,
            BinaryOperation.IUSHR};
        String[] mnemonics = {"sal ", "sar ", "shr "};
        int[] countSlot = {-12, -16};
        for (int shape = 0; shape < 2; shape++) {
            for (int i = 0; i < ops.length; i++) {
                EmitterHarness h = new EmitterHarness();
                if (shape == 0) {
                    // lhs in EBX, count spilled at disp3
                    h.cg.generateBinaryOP(X86Register.ECX, X86Register.EBX,
                        ops[i], countSlot[0]);
                } else {
                    // lhs spilled at disp2, count spilled at disp3
                    h.cg.generateBinaryOP(X86Register.ECX, -8, ops[i],
                        countSlot[1]);
                }
                String text = h.text();
                String low = text.toLowerCase();
                String tag = ops[i] + " shape " + shape;
                assertTrue(tag + " must park the ECX destination: " + text,
                    low.contains("push ecx"));
                assertTrue(tag + " must read the spilled count into ECX: "
                    + text, low.contains("mov ecx,dword[ebp"
                        + countSlot[shape] + "]"));
                assertTrue(tag + " must stage the value in the scratch "
                    + "register: " + text, low.contains("mov eax,dword[esp"));
                assertTrue(tag + " must shift the scratch register: " + text,
                    low.contains(mnemonics[i] + "eax,cl"));
                assertTrue(tag + " must publish the result to ECX: " + text,
                    low.contains("mov ecx,eax")
                        || low.contains("mov ecx,dword eax"));
                assertFalse(tag + " must not shift the count in ECX: " + text,
                    low.contains(mnemonics[i] + "ecx,cl"));
            }
        }
    }

    /**
     * ANCHOR-L2-163: arraylength with a STACK lhs and a STACK array
     * reference -- the shape that used to load the frame slot into EBX.
     * Both slots are STACK addressed here (the harness never runs the
     * allocator, so every variable keeps its frame location).
     */
    private static ArrayLengthAssignQuad stackStackArrayLength(int address) {
        IRBasicBlock block = new IRBasicBlock(address);
        Variable[] vars = new Variable[]{
            new StackVariable(JvmType.INT, 0),
            new StackVariable(JvmType.REFERENCE, 1),
            new StackVariable(JvmType.INT, 2)};
        block.setVariables(vars);
        ArrayLengthAssignQuad q = new ArrayLengthAssignQuad(address, block, 0, 1);
        // the allocator assigns locations in the real pipeline; the harness
        // has to do it by hand so both operands are STACK addressed
        q.getLHS().setLocation(new StackLocation(-8));
        q.getRef().setLocation(new StackLocation(-12));
        return q;
    }

    /**
     * ANCHOR-L2-163: the arraylength emission must not write an allocatable
     * register. The pool is ECX/EBX/ESI, and the old stack/stack arm did
     * "mov ebx,dword[ebp+..]" as an unprotected scratch -- a silent
     * miscompile L1A cannot produce. Corpus lint ARRAYLENGTHREG covers the
     * same shape over all 1,402 classes (105 sites pre-fix); this pins the
     * single emission without a VM.
     */
    @Test
    public void testArrayLengthDoesNotClobberPooledRegister() throws Exception {
        EmitterHarness h = new EmitterHarness();
        ArrayLengthAssignQuad q = stackStackArrayLength(0);
        h.cg.generateCodeFor(q);
        String text = h.text();
        String low = text.toLowerCase();
        String[] pooled = {"ebx", "esi", "ecx"};
        for (int i = 0; i < pooled.length; i++) {
            assertFalse("arraylength must not load a frame slot into "
                + pooled[i] + ": " + text,
                low.contains("mov " + pooled[i] + ",dword[ebp")
                    || low.contains("mov " + pooled[i] + ", ebp"));
        }
        // and it must still emit the length load from the array reference
        assertTrue("arraylength must still read the length word from the "
            + "array reference: " + text,
            low.contains("mov eax,dword[eax") || low.contains("mov eax, dword[eax"));
    }

    private static class EmitterHarness {
        final StringWriter sw = new StringWriter();
        final X86TextAssembler os;
        final X86CodeGenerator cg;

        EmitterHarness() throws Exception {
            os = new X86TextAssembler(sw, cpuId, Mode.CODE32);
            EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
            X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
            helper.setMethod(anyMethod);
            CompiledMethod cm = new CompiledMethod(1);
            TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
            X86StackFrame stackFrame = new X86StackFrame(os, helper, anyMethod, context, cm);
            cg = new X86CodeGenerator(anyMethod, os, anyMethod.getBytecode().getLength(),
                typeSizeInfo, stackFrame);
        }

        String text() throws Exception {
            os.flush();
            return sw.toString();
        }
    }

    private static BinaryQuad dummyBinaryQuad(int address) {
        IRBasicBlock block = new IRBasicBlock(address);
        Variable[] vars = new Variable[]{
            new LocalVariable(JvmType.INT, 0),
            new LocalVariable(JvmType.INT, 1),
            new LocalVariable(JvmType.INT, 2)};
        block.setVariables(vars);
        return new BinaryQuad(address, block, 0, 1, BinaryOperation.IADD, 2);
    }

    private static UnaryQuad dummyUnaryQuad(int address) {
        IRBasicBlock block = new IRBasicBlock(address);
        Variable[] vars = new Variable[]{
            new LocalVariable(JvmType.INT, 0),
            new LocalVariable(JvmType.INT, 1)};
        block.setVariables(vars);
        return new UnaryQuad(address, block, 0, UnaryOperation.INEG, 1);
    }

    /**
     * Emit one binary op in one mode triple. C/C pairs are constant-folded
     * before emission and never reach the backend (skipped by returning null).
     */
    private static String emitBinary(int l, int a, int b, BinaryOperation op) throws Exception {
        if (a == C && b == C) {
            return null;
        }
        EmitterHarness h = new EmitterHarness();
        X86Register rL = X86Register.ECX;
        X86Register rA = X86Register.EBX;
        X86Register rB = X86Register.ESI;
        Constant c = Constant.getInstance(3);
        int dL = -8;
        int dA = -12;
        int dB = -16;
        BinaryQuad q = dummyBinaryQuad(0);
        if (l == R) {
            if (a == R) {
                if (b == R) {
                    h.cg.generateBinaryOP(rL, rA, op, rB);
                } else if (b == C) {
                    h.cg.generateBinaryOP(rL, rA, op, c);
                } else {
                    h.cg.generateBinaryOP(rL, rA, op, dB);
                }
            } else if (a == C) {
                if (b == R) {
                    h.cg.generateBinaryOP(rL, c, op, rB);
                } else {
                    h.cg.generateBinaryOP(rL, c, op, dB);
                }
            } else {
                if (b == R) {
                    h.cg.generateBinaryOP(rL, dA, op, rB);
                } else if (b == C) {
                    h.cg.generateBinaryOP(q, rL, dA, op, c);
                } else {
                    h.cg.generateBinaryOP(rL, dA, op, dB);
                }
            }
        } else {
            if (a == R) {
                if (b == R) {
                    h.cg.generateBinaryOP(dL, rA, op, rB);
                } else if (b == C) {
                    h.cg.generateBinaryOP(dL, rA, op, c);
                } else {
                    h.cg.generateBinaryOP(dL, rA, op, dB);
                }
            } else if (a == C) {
                if (b == R) {
                    h.cg.generateBinaryOP(dL, c, op, rB);
                } else {
                    h.cg.generateBinaryOP(dL, c, op, dB);
                }
            } else {
                if (b == R) {
                    h.cg.generateBinaryOP(dL, dA, op, rB);
                } else if (b == C) {
                    h.cg.generateBinaryOP(q, dL, dA, op, c);
                } else {
                    h.cg.generateBinaryOP(q, dL, dA, op, dB);
                }
            }
        }
        return h.text();
    }

    private static String modeName(int l, int a, int b) {
        String[] names = {"R", "C", "S"};
        return names[l] + names[a] + names[b];
    }

    private static void assertIntOp(BinaryOperation op, String mnemonic) throws Exception {
        int[] modes = {R, C, S};
        for (int l = 0; l < 3; l += 2) {
            for (int a = 0; a < 3; a++) {
                for (int b = 0; b < 3; b++) {
                    if (a == C && b == C) {
                        continue;
                    }
                    String text = null;
                    try {
                        text = emitBinary(l, a, b, op);
                    } catch (Exception e) {
                        fail(op + " " + modeName(l, a, b) + " threw " + e);
                    }
                    assertTrue(op + " " + modeName(l, a, b) + " missing '" + mnemonic + "', got:\n" + text,
                        text.contains(mnemonic));
                }
            }
        }
    }

    /**
     * ANCHOR-L2-010: every integer ALU op in every reachable mode must emit
     * without throwing and contain its mnemonic.
     */
    @Test
    public void testIntAluModeMatrix() throws Exception {
        assertIntOp(BinaryOperation.IADD, "add ");
        assertIntOp(BinaryOperation.ISUB, "sub ");
        assertIntOp(BinaryOperation.IMUL, "imul ");
        assertIntOp(BinaryOperation.IAND, "and ");
        assertIntOp(BinaryOperation.IOR, "or ");
        assertIntOp(BinaryOperation.IXOR, "xor ");
        assertIntOp(BinaryOperation.IDIV, "idiv");
        assertIntOp(BinaryOperation.IREM, "idiv");
        assertIntOp(BinaryOperation.ISHL, "sal ");
        assertIntOp(BinaryOperation.ISHR, "sar ");
        assertIntOp(BinaryOperation.IUSHR, "shr ");
    }

    /**
     * ANCHOR-L2-150: the RRR shift arms with the COUNT already in ECX
     * (the count IS the implicit CL operand) took the reg3 == ECX
     * branch, which emitted SAL_CL for ISHR and IUSHR -- copy-paste from
     * the ISHL arm -- silently turning `a >> b` / `a >>> b` into
     * `a << b`. The mode matrix never hit it: its RRR row uses
     * reg3 = ESI. This row pins all four allocatable count registers.
     */
    @Test
    public void testShiftCountInEcx() throws Exception {
        X86Register[] counts = {X86Register.EAX, X86Register.EBX,
            X86Register.ECX, X86Register.ESI};
        for (int i = 0; i < counts.length; i++) {
            X86Register cnt = counts[i];
            EmitterHarness ishr = new EmitterHarness();
            ishr.cg.generateBinaryOP(X86Register.EBX, X86Register.ESI,
                BinaryOperation.ISHR, cnt);
            String ishrText = ishr.text();
            assertTrue("ISHR with count in " + cnt + " must emit sar: "
                + ishrText, ishrText.contains("sar "));
            assertFalse("ISHR with count in " + cnt
                + " must not emit sal: " + ishrText,
                ishrText.contains("sal "));

            EmitterHarness iushr = new EmitterHarness();
            iushr.cg.generateBinaryOP(X86Register.EBX, X86Register.ESI,
                BinaryOperation.IUSHR, cnt);
            String iushrText = iushr.text();
            assertTrue("IUSHR with count in " + cnt + " must emit shr: "
                + iushrText, iushrText.contains("shr "));
            assertFalse("IUSHR with count in " + cnt
                + " must not emit sal: " + iushrText,
                iushrText.contains("sal "));

            EmitterHarness ishl = new EmitterHarness();
            ishl.cg.generateBinaryOP(X86Register.EBX, X86Register.ESI,
                BinaryOperation.ISHL, cnt);
            assertTrue("ISHL with count in " + cnt + " must emit sal: "
                + ishl.text(), ishl.text().contains("sal "));
        }
    }

    /**
     * The commutative same-register swap path (RCR with reg1 == reg3) must
     * also emit (exercises the 2-address operand swap in BinaryQuad).
     */
    @Test
    public void testCommutativeSameRegSwap() throws Exception {
        EmitterHarness h = new EmitterHarness();
        h.cg.generateBinaryOP(X86Register.ECX, X86Register.ECX, BinaryOperation.IADD, X86Register.ECX);
        String text = h.text();
        assertTrue("same-reg IADD missing 'add ', got:\n" + text, text.contains("add "));
    }

    private static String emitUnary(int l, int a, UnaryOperation op) throws Exception {
        EmitterHarness h = new EmitterHarness();
        UnaryQuad q = dummyUnaryQuad(0);
        if (l == R) {
            Object lhsReg = (Object) X86Register.ECX;
            if (a == R) {
                h.cg.generateCodeFor(q, lhsReg, op, (Object) X86Register.EBX);
            } else {
                h.cg.generateCodeFor(q, lhsReg, op, -12);
            }
        } else {
            if (a == R) {
                h.cg.generateCodeFor(q, -8, op, (Object) X86Register.EBX);
            } else {
                h.cg.generateCodeFor(q, -8, op, -12);
            }
        }
        return h.text();
    }

    /**
     * ANCHOR-L2-011: int converts/neg in all reg/stack shapes; constant
     * right-hand sides must keep throwing (fold-before-emit contract).
     */
    @Test
    public void testUnaryModeMatrix() throws Exception {
        UnaryOperation[] ops = {UnaryOperation.INEG, UnaryOperation.I2B, UnaryOperation.I2C,
            UnaryOperation.I2S};
        String[] mnemonics = {"neg ", "movsx", "movzx", "movsx"};
        for (int i = 0; i < ops.length; i++) {
            int[] modes = {R, S};
            for (int l = 0; l < 2; l++) {
                for (int a = 0; a < 2; a++) {
                    String text = null;
                    try {
                        text = emitUnary(modes[l], modes[a], ops[i]);
                    } catch (Exception e) {
                        fail(ops[i] + " mode " + modes[l] + "/" + modes[a] + " threw " + e);
                    }
                    assertTrue(ops[i] + " mode " + modes[l] + "/" + modes[a]
                        + " missing '" + mnemonics[i] + "', got:\n" + text, text.contains(mnemonics[i]));
                }
            }
        }
    }

    /**
     * ANCHOR-L2-140: ESI/EDI/EBP have no 8-bit alias in 32-bit mode, so a
     * reg-reg byte movsx with such a SOURCE silently encodes an AH/CH/DH/BH
     * read (guest: StringTest test_Basics #14/#17 read DH garbage). The
     * emitter must route unsuitable sources through the stack, never print
     * them as a byte-register source.
     */
    @Test
    public void testI2BUnsuitableRegisters() throws Exception {
        // lhs ESI <- rhs ECX: must read ecx (via SR1), never "byte esi".
        EmitterHarness h1 = new EmitterHarness();
        h1.cg.generateCodeFor(dummyUnaryQuad(0), (Object) X86Register.ESI,
            UnaryOperation.I2B, (Object) X86Register.ECX);
        String t1 = h1.text();
        assertTrue("I2B ESI<-ECX must read ecx, got:\n" + t1,
            t1.contains("ecx") && !t1.contains("byte esi"));

        // lhs ESI <- rhs ESI: stack round-trip, no byte-register source.
        EmitterHarness h2 = new EmitterHarness();
        h2.cg.generateCodeFor(dummyUnaryQuad(0), (Object) X86Register.ESI,
            UnaryOperation.I2B, (Object) X86Register.ESI);
        String t2 = h2.text();
        assertTrue("I2B ESI<-ESI must bounce via stack, got:\n" + t2,
            t2.contains("[esp") && !t2.contains("byte esi"));

        // lhs ECX <- rhs ESI: stack round-trip as well.
        EmitterHarness h3 = new EmitterHarness();
        h3.cg.generateCodeFor(dummyUnaryQuad(0), (Object) X86Register.ECX,
            UnaryOperation.I2B, (Object) X86Register.ESI);
        String t3 = h3.text();
        assertTrue("I2B ECX<-ESI must bounce via stack, got:\n" + t3,
            t3.contains("[esp") && !t3.contains("byte esi"));

        // lhs ECX <- rhs EBX (both suitable): direct form, no round-trip.
        EmitterHarness h4 = new EmitterHarness();
        h4.cg.generateCodeFor(dummyUnaryQuad(0), (Object) X86Register.ECX,
            UnaryOperation.I2B, (Object) X86Register.EBX);
        String t4 = h4.text();
        assertTrue("I2B ECX<-EBX must stay direct, got:\n" + t4,
            t4.contains("ebx") && !t4.contains("[esp"));
    }

    /**
     * ANCHOR-L2-198: the (R,S) arm of I2B -- stack source, register
     * destination -- passed SR1 (EAX) as the BASE of the memory operand, so
     * it emitted "movsx ecx, byte [eax-12]" instead of reading the frame slot.
     * writeMOVSX(dst, base, disp, size) treats its second argument as the
     * base register, and every sibling arm (I2C, I2S, INEG, and the else
     * branch of I2B itself) correctly uses EBP. The old guard only asserted
     * that "movsx" appeared, which the wrong-base form still does, so this
     * asserts the BASE. The destination here is ECX, which is 8-bit
     * suitable, so the fixed branch is the one under test.
     */
    @Test
    public void testI2BStackSourceReadsFrameBase() throws Exception {
        String text = emitUnary(R, S, UnaryOperation.I2B);
        assertTrue("I2B (R,S) must read its source slot through ebp, got:\n" + text,
            text.contains("[ebp"));
        assertFalse("I2B (R,S) must not base the read on SR1, got:\n" + text,
            text.contains("[eax"));
    }

    @Test
    public void testUnaryConstantRhsStillThrows() throws Exception {        EmitterHarness h = new EmitterHarness();
        UnaryQuad q = dummyUnaryQuad(0);
        Constant c = Constant.getInstance(5);
        boolean thrown = false;
        try {
            h.cg.generateCodeFor(q, (Object) X86Register.ECX, UnaryOperation.INEG, c);
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        assertTrue("unary (R, con) must throw (fold-before-emit contract)", thrown);
    }

    private static BinaryQuad fpCompareQuad(int address, int type, BinaryOperation op) {
        IRBasicBlock block = new IRBasicBlock(address);
        StackVariable lhs = new StackVariable(type, 0);
        StackVariable v1 = new StackVariable(type, 1);
        StackVariable v2 = new StackVariable(type, 2);
        lhs.setLocation(new StackLocation(-8));
        v1.setLocation(new StackLocation(-12));
        v2.setLocation(new StackLocation(-16));
        Variable[] vars = new Variable[]{lhs, v1, v2};
        block.setVariables(vars);
        return new BinaryQuad(address, block, 0, 1, op, 2);
    }

    /**
     * ANCHOR-L2-050: FP compares must reach the x87 helper (previously dead:
     * nothing instantiated FPX86CodeGenerator and the Mode dispatch threw).
     */
    @Test
    public void testFpCompareWiring() throws Exception {
        EmitterHarness h = new EmitterHarness();
        BinaryQuad fcmp = fpCompareQuad(0, JvmType.FLOAT, BinaryOperation.FCMPG);
        fcmp.generateCode(h.cg);
        String f = h.text();
        assertTrue("FCMPG must FUCOMPP, got:\n" + f, f.contains("fucompp"));
        assertTrue("FCMPG must FNSTSW, got:\n" + f, f.contains("fnstsw"));

        EmitterHarness h2 = new EmitterHarness();
        BinaryQuad dcmp = fpCompareQuad(0, JvmType.DOUBLE, BinaryOperation.DCMPG);
        dcmp.generateCode(h2.cg);
        String d = h2.text();
        assertTrue("DCMPG must FUCOMPP, got:\n" + d, d.contains("fucompp"));
    }

    /**
     * ANCHOR-L2-082: doubles share the long disp convention (disp addresses
     * the HIGH half), so FLD64 uses disp-4 as the qword base. Operands at
     * -12/-16 therefore FLD [ebp-16]/[ebp-20]. (An earlier review pinned
     * qword-at-disp; the live oracle proved it read every double one slot
     * high.) Floats are single-slot and unaffected.
     */
    @Test
    public void testFpCompareDoubleOffsets() throws Exception {
        EmitterHarness h = new EmitterHarness();
        // Operands at -12/-16 (see fpCompareQuad): FLD64 must show the
        // high-base qword bases -16/-20.
        BinaryQuad dcmpg = fpCompareQuad(0, JvmType.DOUBLE, BinaryOperation.DCMPG);
        dcmpg.generateCode(h.cg);
        String g = h.text();
        assertTrue("DCMPG must FLD [ebp-16], got:\n" + g, g.contains("[ebp-16]"));
        assertTrue("DCMPG must FLD [ebp-20], got:\n" + g, g.contains("[ebp-20]"));

        EmitterHarness h2 = new EmitterHarness();
        BinaryQuad dcmpl = fpCompareQuad(0, JvmType.DOUBLE, BinaryOperation.DCMPL);
        dcmpl.generateCode(h2.cg);
        String l = h2.text();
        assertTrue("DCMPL must FUCOMPP, got:\n" + l, l.contains("fucompp"));
        assertTrue("DCMPL must FLD [ebp-16], got:\n" + l, l.contains("[ebp-16]"));
        assertTrue("DCMPL must FLD [ebp-20], got:\n" + l, l.contains("[ebp-20]"));

        EmitterHarness h3 = new EmitterHarness();
        BinaryQuad fcmpl = fpCompareQuad(0, JvmType.FLOAT, BinaryOperation.FCMPL);
        fcmpl.generateCode(h3.cg);
        String f = h3.text();
        assertTrue("FCMPL must FUCOMPP, got:\n" + f, f.contains("fucompp"));
        assertTrue("FCMPL must FLD [ebp-12], got:\n" + f, f.contains("[ebp-12]"));
    }

    private static IRBasicBlock jsrBlock(int address, Variable var) {
        IRBasicBlock block = new IRBasicBlock(address);
        block.setVariables(new Variable[]{var});
        return block;
    }

    /**
     * Subroutine emission shapes (ANCHOR-L2-079, corrected by ANCHOR-L2-103):
     * jsr CALLs the subroutine directly (the pushed resume address is the
     * lhs, stack-top); ret jumps indirectly. No pop/jmp trampoline: ret
     * would re-enter at the pop and consume a caller word.
     */
    @Test
    public void testJsrRetShapes() throws Exception {
        EmitterHarness h = new EmitterHarness();
        StackVariable lhs = new StackVariable(JvmType.INT, 0);
        lhs.setLocation(new StackLocation(-8));
        IRBasicBlock block = jsrBlock(0, lhs);
        // ANCHOR-L2-083: the target block must be wired (production blocks
        // come finder-wired; the ctor resolves it like BranchQuad).
        block.addSuccessor(new IRBasicBlock(7));
        JsrQuad jsr = new JsrQuad(0, block, 0, 7);
        jsr.generateCode(h.cg);
        String t = h.text();
        assertTrue("jsr must CALL the subroutine directly, got:\n" + t, t.contains("call "));
        // NOTE: the quad clones its lhs (AssignQuad index ctor), so assert on
        // the quad's own object: production downstream reads that clone (via
        // propagate substitution), never this test-local original.
        assertTrue("jsr lhs must be stack-top (sub entry pops it), got mode "
            + jsr.getLHS().getAddressingMode(),
            jsr.getLHS().getAddressingMode() == AddressingMode.TOPS);

        EmitterHarness h2 = new EmitterHarness();
        LocalVariable local = new LocalVariable(JvmType.INT, 2);
        local.setLocation(new RegisterLocation(X86Register.ECX));
        IRBasicBlock block2 = jsrBlock(11, local);
        RetQuad ret = new RetQuad(11, block2, 0);
        ret.generateCode(h2.cg);
        String r = h2.text();
        assertTrue("ret must jump indirectly, got:\n" + r, r.contains("jmp "));

        EmitterHarness h3 = new EmitterHarness();
        LocalVariable localS = new LocalVariable(JvmType.INT, 2);
        localS.setLocation(new StackLocation(-12));
        IRBasicBlock block3 = jsrBlock(11, localS);
        RetQuad retS = new RetQuad(11, block3, 0);
        retS.generateCode(h3.cg);
        String rs = h3.text();
        assertTrue("stack ret must load and jump, got:\n" + rs, rs.contains("jmp "));
    }

    private static String emitWideSSS(BinaryOperation op) throws Exception {
        // Wide values are always spilled: the SSS overload is the only
        // reachable shape for L*/D* (plus RSS-LCMP, SSR/SSC shifts below).
        EmitterHarness h = new EmitterHarness();
        h.cg.generateBinaryOP(dummyBinaryQuad(0), -20, -28, op, -36);
        return h.text();
    }

    /**
     * CG-3 (ANCHOR-L2-061): wide integer ops emit in SSS shape.
     */
    @Test
    public void testWideIntegerSSSShapes() throws Exception {
        assertTrue(emitWideSSS(BinaryOperation.LAND).contains("and "));
        assertTrue(emitWideSSS(BinaryOperation.LOR).contains("or "));
        assertTrue(emitWideSSS(BinaryOperation.LXOR).contains("xor "));
        String shl = emitWideSSS(BinaryOperation.LSHL);
        assertTrue("LSHL must SHLD, got:\n" + shl, shl.contains("shld"));
        String shr = emitWideSSS(BinaryOperation.LSHR);
        assertTrue("LSHR must SHRD, got:\n" + shr, shr.contains("shrd"));
        String ushr = emitWideSSS(BinaryOperation.LUSHR);
        assertTrue("LUSHR must SHRD, got:\n" + ushr, ushr.contains("shrd"));
        String lcmp = emitWideSSS(BinaryOperation.LCMP);
        assertTrue("LCMP SSS must CMP, got:\n" + lcmp, lcmp.contains("cmp "));
    }

    /**
     * CG-3 (ANCHOR-L2-061): LCMP with int result in a register; shifts with
     * the int count in a register (SSR) or immediate (SSC).
     */
    @Test
    public void testLcmpRSSAndShiftSSRSSC() throws Exception {
        String lcmp = emitBinary(R, S, S, BinaryOperation.LCMP);
        assertTrue("LCMP RSS must CMP, got:\n" + lcmp, lcmp.contains("cmp "));
        String ssr = emitBinary(S, S, R, BinaryOperation.LSHL);
        assertTrue("LSHL SSR must SHLD, got:\n" + ssr, ssr.contains("shld"));
        String ssc = emitBinary(S, S, C, BinaryOperation.LSHR);
        assertTrue("LSHR SSC must SHRD, got:\n" + ssc, ssc.contains("shrd"));
    }

    /**
     * ANCHOR-L2-154: LCMP with the int result in a register, the long
     * operand in a stack slot and the compared value a CONSTANT (R,S,C).
     * Pre-fix this arm SUB/SBB'd the constant's halves INTO the spilled
     * long's slot (the ANCHOR-L2-061 defect, fixed in the S,S,C twin
     * only), destroying a live spilled long and then comparing the
     * destroyed slot back through MOV+OR. Pin: compare with CMP in a
     * scratch register, materialize 0/1/-1 in the result register, and
     * never write a memory destination with SUB/SBB.
     */
    @Test
    public void testLcmpRSCKeepsOperandSlot() throws Exception {
        EmitterHarness h = new EmitterHarness();
        h.cg.generateBinaryOP(dummyBinaryQuad(0), X86Register.ECX, -16,
            BinaryOperation.LCMP, new LongConstant(0x123456789L));
        String text = h.text();
        assertTrue("LCMP RSC arm emitted nothing", text.trim().length() > 0);
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String s = lines[i].trim();
            assertTrue("LCMP RSC destroys its spilled long operand: " + s,
                !s.matches("sub\\s+dword\\[.*") && !s.matches("sbb\\s+dword\\[.*"));
        }
        assertTrue("LCMP RSC must CMP the high half against the constant: " + text,
            text.contains("cmp eax,0x00000001"));
        assertTrue("LCMP RSC must CMP the low half against the constant: " + text,
            text.contains("cmp eax,0x23456789"));
        assertTrue("LCMP RSC must materialize -1 for the LT case: " + text,
            text.contains("0xFFFFFFFF"));
    }

    private static String emitUnarySS(UnaryOperation op) throws Exception {
        EmitterHarness h = new EmitterHarness();
        h.cg.generateCodeFor(dummyUnaryQuad(0), -8, op, -12);
        return h.text();
    }

    /**
     * CG-3 (ANCHOR-L2-063): wide converts in (S,S) shape plus I2D in (S,R).
     */
    @Test
    public void testWideConvertShapes() throws Exception {
        assertTrue(emitUnarySS(UnaryOperation.I2D).contains("fild"));
        assertTrue(emitUnarySS(UnaryOperation.L2F).contains("fild"));
        assertTrue(emitUnarySS(UnaryOperation.L2D).contains("fild"));
        assertTrue(emitUnarySS(UnaryOperation.F2L).contains("fld"));
        assertTrue(emitUnarySS(UnaryOperation.F2D).contains("fld"));
        assertTrue(emitUnarySS(UnaryOperation.D2I).contains("fld"));
        assertTrue(emitUnarySS(UnaryOperation.D2L).contains("fld"));
        assertTrue(emitUnarySS(UnaryOperation.D2F).contains("fld"));
        String lneg = emitUnarySS(UnaryOperation.LNEG);
        assertTrue("LNEG must NEG, got:\n" + lneg, lneg.contains("neg "));
        String dneg = emitUnarySS(UnaryOperation.DNEG);
        assertTrue("DNEG must FCHS, got:\n" + dneg, dneg.contains("fchs"));

        EmitterHarness h = new EmitterHarness();
        h.cg.generateCodeFor(dummyUnaryQuad(0), -8, UnaryOperation.I2D, (Object) X86Register.EBX);
        assertTrue("I2D (S,R) must FILD, got:\n" + h.text(), h.text().contains("fild"));
    }

    /**
     * CG-4b (ANCHOR-L2-071): an int array load must be preceded by the bounds
     * check (length vs index compare) in every shape.
     */
    @Test
    public void testArrayLoadEmitsBoundsCheck() throws Exception {
        EmitterHarness h = new EmitterHarness();
        IRBasicBlock block = new IRBasicBlock(0);
        StackVariable lhs = new StackVariable(JvmType.INT, 0);
        StackVariable ind = new StackVariable(JvmType.INT, 1);
        StackVariable ref = new StackVariable(JvmType.REFERENCE, 2);
        lhs.setLocation(new StackLocation(-8));
        ind.setLocation(new StackLocation(-12));
        ref.setLocation(new StackLocation(-16));
        Variable[] vars = new Variable[]{lhs, ind, ref};
        block.setVariables(vars);
        ArrayAssignQuad q = new ArrayAssignQuad(0, block, 0, 1, 2, JvmType.INT);
        q.generateCode(h.cg);
        String text = h.text();
        assertTrue("array load must bounds-check (CMP), got:\n" + text, text.contains("cmp "));
        assertTrue("array load must scale by 4, got:\n" + text, text.contains("*4"));
    }

    private static ArrayAssignQuad arrayLoadQuad(int address, int lhsType, int lhsDisp,
                                                 int indDisp, int refDisp, int elemType) {
        IRBasicBlock block = new IRBasicBlock(address);
        StackVariable lhs = new StackVariable(lhsType, 0);
        StackVariable ind = new StackVariable(JvmType.INT, 1);
        StackVariable ref = new StackVariable(JvmType.REFERENCE, 2);
        lhs.setLocation(new StackLocation(lhsDisp));
        ind.setLocation(new StackLocation(indDisp));
        ref.setLocation(new StackLocation(refDisp));
        Variable[] vars = new Variable[]{lhs, ind, ref};
        block.setVariables(vars);
        return new ArrayAssignQuad(address, block, 0, 1, 2, elemType);
    }

    /**
     * Extra widths (ANCHOR-L2-078): 8-byte loads use scale-8 SIB traffic,
     * sub-word loads sign/zero-extend; all preceded by the bounds CMP.
     */
    @Test
    public void testArrayLoadWideShapes() throws Exception {
        EmitterHarness h = new EmitterHarness();
        arrayLoadQuad(0, JvmType.LONG, -8, -16, -20, JvmType.LONG).generateCode(h.cg);
        String l = h.text();
        assertTrue("long load must bounds-check, got:\n" + l, l.contains("cmp "));
        assertTrue("long load must scale by 8, got:\n" + l, l.contains("*8"));

        EmitterHarness h2 = new EmitterHarness();
        arrayLoadQuad(0, JvmType.DOUBLE, -8, -16, -20, JvmType.DOUBLE).generateCode(h2.cg);
        String d = h2.text();
        assertTrue("double load must FLD, got:\n" + d, d.contains("fld"));

        EmitterHarness h3 = new EmitterHarness();
        arrayLoadQuad(0, JvmType.INT, -8, -16, -20, JvmType.BYTE).generateCode(h3.cg);
        String b = h3.text();
        assertTrue("byte load must sign-extend, got:\n" + b, b.contains("movsx"));

        EmitterHarness h4 = new EmitterHarness();
        arrayLoadQuad(0, JvmType.INT, -8, -16, -20, JvmType.CHAR).generateCode(h4.cg);
        String c = h4.text();
        assertTrue("char load must zero-extend, got:\n" + c, c.contains("movzx"));
    }

    /**
     * Extra (ANCHOR-L2-080): LMUL emits the multi-precision sequence,
     * LDIV/LREM call the shared helpers.
     */
    @Test
    public void testLongMulDivRemShapes() throws Exception {
        String mul = emitWideSSS(BinaryOperation.LMUL);
        assertTrue("LMUL must MUL, got:\n" + mul, mul.contains("mul "));
        assertTrue("LMUL must combine partials, got:\n" + mul, mul.contains("add "));

        String div = emitWideHelperCall(BinaryOperation.LDIV);
        assertTrue("LDIV must call the helper, got:\n" + div, div.contains("call "));
        String rem = emitWideHelperCall(BinaryOperation.LREM);
        assertTrue("LREM must call the helper, got:\n" + rem, rem.contains("call "));
    }

    /**
     * LDIV/LREM route operands through writeParameters, which reads operand
     * locations: build located spill quads (unlike the location-free dummies
     * elsewhere in this class).
     */
    private static String emitWideHelperCall(BinaryOperation op) throws Exception {
        EmitterHarness h = new EmitterHarness();
        IRBasicBlock block = new IRBasicBlock(0);
        StackVariable lhs = new StackVariable(JvmType.LONG, 0);
        StackVariable op1 = new StackVariable(JvmType.LONG, 1);
        StackVariable op2 = new StackVariable(JvmType.LONG, 2);
        lhs.setLocation(new StackLocation(-20));
        op1.setLocation(new StackLocation(-28));
        op2.setLocation(new StackLocation(-36));
        block.setVariables(new Variable[]{lhs, op1, op2});
        BinaryQuad q = new BinaryQuad(0, block, 0, 1, op, 2);
        h.cg.generateBinaryOP(q, -20, -28, op, -36);
        return h.text();
    }

    private static void assertBinaryThrows(BinaryOperation op, String why) throws Exception {        EmitterHarness h = new EmitterHarness();
        boolean thrown = false;
        try {
            h.cg.generateBinaryOP(X86Register.ECX, X86Register.EBX, op, X86Register.ESI);
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        assertTrue(why, thrown);
    }

    /**
     * Pinned CG-3 scope: long/double ALU outside SSS (and I2L in R_R) still
     * throws today. Each flipped entry here is a CG-3 deliverable: implement
     * the emitter, then delete the assertion.
     */
    @Test
    public void testPinnedLongDoubleLimits() throws Exception {
        assertBinaryThrows(BinaryOperation.LADD, "LADD RRR must still throw (CG-3)");
        assertBinaryThrows(BinaryOperation.LMUL, "LMUL RRR must still throw (CG-3)");
        assertBinaryThrows(BinaryOperation.LDIV, "LDIV RRR must still throw (CG-3)");
        assertBinaryThrows(BinaryOperation.LREM, "LREM RRR must still throw (CG-3)");
        assertBinaryThrows(BinaryOperation.DADD, "DADD RRR must still throw (CG-3)");
        assertBinaryThrows(BinaryOperation.DDIV, "DDIV RRR must still throw (CG-3)");
    }
}
