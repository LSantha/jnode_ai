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

import static org.jnode.vm.compiler.ir.AddressingMode.CONSTANT;
import static org.jnode.vm.compiler.ir.AddressingMode.REGISTER;
import static org.jnode.vm.compiler.ir.AddressingMode.STACK;
import static org.jnode.vm.compiler.ir.AddressingMode.TOPS;
import static org.jnode.vm.x86.compiler.X86CompilerConstants.INTSIZE;

import org.jnode.assembler.Label;
import org.jnode.assembler.x86.X86Assembler;
import org.jnode.assembler.x86.X86Constants;
import org.jnode.assembler.x86.X86Register;
import org.jnode.assembler.x86.X86Register.GPR;
import org.jnode.bootlog.BootLogInstance;
import org.jnode.vm.JvmType;
import org.jnode.vm.classmgr.ObjectLayout;
import org.jnode.vm.classmgr.Signature;
import org.jnode.vm.classmgr.TIBLayout;
import org.jnode.vm.classmgr.VmArray;
import org.jnode.vm.classmgr.VmClassType;
import org.jnode.vm.classmgr.VmConstClass;
import org.jnode.vm.classmgr.VmConstString;
import org.jnode.vm.classmgr.VmConstFieldRef;
import org.jnode.vm.classmgr.VmConstMethodRef;
import org.jnode.vm.classmgr.VmField;
import org.jnode.vm.classmgr.VmInstanceField;
import org.jnode.vm.classmgr.ObjectFlags;
import org.jnode.vm.classmgr.ObjectLayout;
import org.jnode.vm.classmgr.TIBLayout;
import org.jnode.vm.classmgr.VmArray;
import org.jnode.vm.classmgr.VmIsolatedStaticsEntry;
import org.jnode.vm.classmgr.VmInstanceMethod;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmSharedStaticsEntry;
import org.jnode.vm.classmgr.VmStaticField;
import org.jnode.vm.classmgr.VmStaticMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.compiler.CompileError;
import org.jnode.vm.compiler.ir.AddressingMode;
import org.jnode.vm.compiler.ir.CodeGenerator;
import org.jnode.vm.compiler.ir.Constant;
import org.jnode.vm.compiler.ir.IRBasicBlock;
import org.jnode.vm.compiler.ir.DoubleConstant;
import org.jnode.vm.compiler.ir.FloatConstant;
import org.jnode.vm.compiler.ir.IntConstant;
import org.jnode.vm.compiler.ir.LinearScanAllocator;
import org.jnode.vm.compiler.ir.LongConstant;
import org.jnode.vm.compiler.ir.Operand;
import org.jnode.vm.compiler.ir.RegisterLocation;
import org.jnode.vm.compiler.ir.RegisterPool;
import org.jnode.vm.compiler.ir.StackLocation;
import org.jnode.vm.compiler.ir.TopStackLocation;
import org.jnode.vm.compiler.ir.Variable;
import org.jnode.vm.compiler.ir.quad.ArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.ArrayLengthAssignQuad;
import org.jnode.vm.compiler.ir.quad.ArrayStoreQuad;
import org.jnode.vm.compiler.ir.quad.AtomicStoreQuad;
import org.jnode.vm.compiler.ir.quad.BinaryOperation;
import org.jnode.vm.compiler.ir.quad.BinaryQuad;
import org.jnode.vm.compiler.ir.quad.BranchCondition;
import org.jnode.vm.compiler.ir.quad.CheckcastQuad;
import org.jnode.vm.compiler.ir.quad.CmpAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.ConstantClassAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConstantRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.ConstantStringAssignQuad;
import org.jnode.vm.compiler.ir.quad.InstanceofAssignQuad;
import org.jnode.vm.compiler.ir.quad.InterfaceCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.InterfaceCallQuad;
import org.jnode.vm.compiler.ir.quad.JsrQuad;
import org.jnode.vm.compiler.ir.quad.LookupswitchQuad;
import org.jnode.vm.compiler.ir.quad.MagicOpAssignQuad;
import org.jnode.vm.compiler.ir.quad.MemLoadAssignQuad;
import org.jnode.vm.compiler.ir.quad.MemStoreQuad;
import org.jnode.vm.compiler.ir.quad.MonitorenterQuad;
import org.jnode.vm.compiler.ir.quad.MonitorexitQuad;
import org.jnode.vm.compiler.ir.quad.NewAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewMultiArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewObjectArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.NewPrimitiveArrayAssignQuad;
import org.jnode.vm.compiler.ir.quad.Quad;
import org.jnode.vm.compiler.ir.quad.RefAssignQuad;
import org.jnode.vm.compiler.ir.quad.RefStoreQuad;
import org.jnode.vm.compiler.ir.quad.RetQuad;
import org.jnode.vm.compiler.ir.quad.SpecialCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.SpecialCallQuad;
import org.jnode.vm.compiler.ir.quad.StaticCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.StaticCallQuad;
import org.jnode.vm.compiler.ir.quad.StaticRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.StaticRefStoreQuad;
import org.jnode.vm.compiler.ir.quad.TableswitchQuad;
import org.jnode.vm.compiler.ir.quad.ThrowQuad;
import org.jnode.vm.compiler.ir.quad.UnaryOperation;
import org.jnode.vm.compiler.ir.quad.UnaryQuad;
import org.jnode.vm.compiler.ir.quad.UnconditionalBranchQuad;
import org.jnode.vm.compiler.ir.quad.VarReturnQuad;
import org.jnode.vm.compiler.ir.quad.VariableRefAssignQuad;
import org.jnode.vm.compiler.ir.quad.VirtualCallAssignQuad;
import org.jnode.vm.compiler.ir.quad.VirtualCallQuad;
import org.jnode.vm.compiler.ir.quad.VoidReturnQuad;
import org.jnode.vm.facade.TypeSizeInfo;
import org.jnode.vm.facade.VmUtils;
import org.jnode.vm.x86.compiler.X86CompilerHelper;
import org.jnode.vm.x86.compiler.X86IMTCompiler32;
import org.jnode.vm.x86.compiler.X86JumpTable;

/**
 * @author Madhu Siddalingaiah
 * @author Levente S\u00e1ntha
 */
public class GenericX86CodeGenerator<T extends X86Register> extends CodeGenerator<T> implements
    X86Constants {
    private static final GPR SR1 = X86Register.EAX;

    /**
     * ANCHOR-L2-238 (array base handshake): true exactly when checkBounds
     * just loaded a STACK-resident array base into EAX; the four array
     * consumers (4-byte load/store, wide/narrow store) consult it right
     * after checkBounds to skip their own duplicate base load. Writer and
     * readers are strictly sequential inside one quad's emission.
     */
    private boolean eaxHoldsArrayRef;

    /**
     * ANCHOR-L2-243 (index staging handshake): true exactly when checkBounds
     * just loaded a STACK-resident array index into ECX (only ever with ECX
     * free, hence never while a value/result is homed in it -- a home makes
     * the variable's range cover the quad). The wide/narrow store/load
     * consumers consult it immediately after checkBounds and skip their own
     * duplicate index load; checkBounds clears it on entry for the next
     * quad, and the 4-byte cell consumers simply ignore it.
     */
    private boolean ecxHoldsIdx;

    /**
     * ANCHOR-L2-244 (deferred OOB stubs): checkBounds no longer emits its
     * inline out-of-bounds throw stub between the caller's code and the
     * guard compare, which used to cost every guarded access a 2-byte
     * `jmp cbtest` around the stub. Instead each checkBounds call queues
     * (failed-label, ref, index) here and only the forward `jbe cbfailed`
     * is emitted inline. flushDeferredBounds() binds every queued label
     * once at the method footer (after the exception-handler TRAILER
     * binds, before endMethod) and emits the push/push/call stubs there --
     * unreachable from hot flow, since the footer follows the epilogue.
     * Operand homes are fixed before emission (SSA), so re-emitting the
     * pushes at flush time uses the same displacements/registers as an
     * inline stub would have.
     */
    private java.util.ArrayList deferredBoundsStubs;

    /** ANCHOR-L2-244: cached method-level defer eligibility (see
     * checkBounds): deferral requires no exception handler whose BC range
     * ends before the code length, so no row can miss the footer stubs. */
    private Boolean deferredBoundsOk;

    /**
     * ANCHOR-L2-245: dense quad addresses whose bounds guard the range
     * analysis (IRRangeAnalysis) proved redundant; checkBounds consults
     * it and emits nothing for such an access (no compare, no branch, no
     * stub), only resetting the per-quad handshakes.
     */
    private java.util.HashSet guardElideAddresses;

    /**
     * Installs the elide set for this method's emission. Null (or empty)
     * means no elisions; every guarded access behaves as before.
     */
    public void setGuardElideAddresses(java.util.HashSet guardElideAddresses) {
        this.guardElideAddresses = guardElideAddresses;
    }

    // private static final Register SR2 = Register.EBX;
    // private static final Register SR3 = Register.ECX;
    // private static final Register SR4 = Register.EDX;
    public static final int BYTESIZE = X86Constants.BITS8;

    public static final int WORDSIZE = X86Constants.BITS16;
    protected final VmMethod currentMethod;
    protected final X86StackFrame stackFrame;
    protected final TypeSizeInfo typeSizeInfo;

    protected Variable<T>[] spilledVariables;

    protected X86Assembler os;
    protected int startOffset;

    private int displacement = -4;

    private String labelPrefix;

    private String instrLabelPrefix;

    private Label[] addressLabels;

    /** Which dense labels have actually been handed to {@code setObjectRef}. */
    private boolean[] labelBound;

    private final RegisterPool<T> registerPool;

    /**
     * ANCHOR-L2-239: the allocator that assigned this method's homes, set
     * by X86Level2Compiler.generateCode before the quad walk. Emission-time
     * bracket decisions (is ECX/EBX currently pooled to a live variable at
     * this quad?) consult it. Null means "unknown": keep every bracket.
     */
    private LinearScanAllocator<T> allocator;

    /**
     * Initialize this instance
     */
    public GenericX86CodeGenerator(X86Assembler x86Stream, RegisterPool<T> pool, int lenght, TypeSizeInfo typeSizeInfo,
                                   X86StackFrame stackFrame, VmMethod method) {
        CodeGenerator.setCodeGenerator(this);
        this.registerPool = pool;
        this.os = x86Stream;

        labelPrefix = stackFrame.getHelper().genLabel("").toString();
        // 104: dense quad-address namespace must NOT share the helper's
        // "_bci_" prefix: assembler ObjectRefs key by label NAME, so same
        // names would alias table-boundary labels with dense labels and
        // whichever setObjectRef runs last would misresolve the other.
        instrLabelPrefix = labelPrefix + "_qb_";
        addressLabels = new Label[lenght];
        labelBound = new boolean[lenght];
        this.typeSizeInfo = typeSizeInfo;
        this.stackFrame = stackFrame;
        this.currentMethod = method;
    }

    public final Label getInstrLabel(int address) {        // ANCHOR-L2-00D: dense quad addresses can exceed the bytecode length
        // the table was sized with (dup/phi-moves expand one bytecode into
        // several quads), so grow on demand instead of crashing.
        if (address >= addressLabels.length) {
            Label[] grown = new Label[address + 16];
            System.arraycopy(addressLabels, 0, grown, 0, addressLabels.length);
            addressLabels = grown;
            boolean[] grownBound = new boolean[address + 16];
            System.arraycopy(labelBound, 0, grownBound, 0, labelBound.length);
            labelBound = grownBound;
        }
        Label l = addressLabels[address];
        if (l == null) {
            l = new Label(instrLabelPrefix + address);
            addressLabels[address] = l;
        }
        return l;
    }

    /**
     * Fresh anonymous label for emitters without a quad address (RSS/SSR
     * overloads). Names are unique per code-generator instance (one instance
     * per compiled method); {@code Label} equality is name-based, so reuse
     * would misresolve jumps (ANCHOR-L2-061, CG-3).
     */
    private int anonLabelSeq = 0;

    private Label anonLabel(String tag) {
        return new Label(instrLabelPrefix + tag + "_" + (anonLabelSeq++));
    }

    public RegisterPool<T> getRegisterPool() {
        return registerPool;
    }

    /**
     * ANCHOR-L2-239: install the allocation result before the quad walk
     * (see the field comment).
     */
    public void setAllocator(LinearScanAllocator<T> allocator) {
        this.allocator = allocator;
    }

    /**
     * True when the pooled register may be clobbered freely while the quad
     * at the given address is emitted: no live range is homed in it there.
     * With no allocator installed this conservatively reports NOT free.
     */
    protected final boolean isRegisterFreeAt(T register, int address) {
        return (allocator != null) && !allocator.isRegisterLiveAt(register, address);
    }

    /**
     * @return the compiler helper (owns the per-BCI label namespace the
     * exception-table trailer resolves against; 104)
     */
    public final X86CompilerHelper getHelper() {
        return stackFrame.getHelper();
    }

    /**
     * @return the method being compiled
     */
    public final VmMethod getCurrentMethod() {
        return currentMethod;
    }

    public boolean supports3AddrOps() {
        return false;
    }

//    public void setArgumentVariables(Variable<T>[] vars, int nArgs) {
//        displacement = 0;
//        for (int i = 0; i < nArgs; i += 1) {
//            // TODO this might not be right, check with Ewout
//            displacement = vars[i].getIndex() * 4;
//            vars[i].setLocation(new StackLocation<T>(displacement));
//        }
//        // not sure how big the last arg is...
//        displacement += 8;
//    }

//    public void setSpilledVariables(Variable<T>[] variables) {
//        this.spilledVariables = variables;
//        int n = spilledVariables.length;
//        for (int i = 0; i < n; i += 1) {
//            StackLocation<T> loc = (StackLocation<T>) spilledVariables[i]
//                .getLocation();
//            loc.setDisplacement(displacement);
//            switch (spilledVariables[i].getType()) {
//                case Operand.BYTE:
//                case Operand.CHAR:
//                case Operand.SHORT:
//                case Operand.INT:
//                case Operand.FLOAT:
//                case Operand.REFERENCE:
//                    displacement -= 4;
//                    break;
//                case Operand.LONG:
//                case Operand.DOUBLE:
//                    displacement -= 8;
//                    break;
//            }
//        }
//    }

    public void setSpilledVariables(Variable[] variables) {
        this.spilledVariables = variables;
        int n = spilledVariables.length;
        // ANCHOR-L2-086: spill homes are JVM slots, not variables. Base the
        // index on the argument SLOT count (getNoArguments undercounts wide
        // args, aliasing temps over live arg slots) and advance 2 for wide
        // values (one index per variable shared 4 bytes between co-live
        // double temps; oracle: addCC garbage). Narrow temps are unaffected.
        // ANCHOR-L2-121: base above ALL JVM slots (getNoLocals), not just the
        // args. Basing at argSlotCount aliased spill homes over live JVM
        // locals -- and with no JVM locals at all the homes landed below EBP
        // in the unreserved outgoing-args area, so every call's pushes
        // clobbered live spills (guest: NPEs in StringBuilder.append chains,
        // Math.min wrong values, substring -8; MauveBug.line spill [ebp-4]
        // destroyed by the very next push ecx). The frame reserves the extra
        // homes in endMethod.
        int slot = currentMethod.getBytecode().getNoLocals();
        for (int i = 0; i < n; i += 1) {
            Variable<X86Register> var = (Variable<X86Register>) spilledVariables[i];
            StackLocation loc = (StackLocation) var.getLocation();
            loc.setDisplacement(stackFrame.getEbpOffset(typeSizeInfo, slot));
            int type = var.getType();
            slot += (type == Operand.LONG || type == Operand.DOUBLE) ? 2 : 1;
        }
    }

//    public void emitHeader() {
//        os.writePUSH(X86Register.EBP);
//        // os.writePUSH(context.getMagic());
//        // os.writePUSH(0); // PC, which is only used in interpreted methods
//        /** EAX MUST contain the VmMethod structure upon entry of the method */
//        // os.writePUSH(Register.EAX);
//        os.writeMOV(X86Constants.BITS32, X86Register.EBP, X86Register.ESP);
//    }

    @Override
    public void emitHeader() {
        this.startOffset = stackFrame.emitHeader();
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad) {
        throw new IllegalArgumentException("Unknown operation");
    }

    public void generateCodeFor(ConstantRefAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        Variable<T> lhs = quad.getLHS();
        // ANCHOR-L2-073 (CG-4b): the RHS type decides. Only int constants can
        // land in a register (wide values always spill); anything else here is
        // a backend bug -- fail loud instead of ClassCastException. (A spilled
        // int const-def emits nothing by design: its uses were substituted
        // with immediates and DCE collects it; see VariableRefAssign S<-C.)
        if (lhs.getAddressingMode() == REGISTER) {
            T reg1 = ((RegisterLocation<T>) lhs.getLocation()).getRegister();
            if (!(quad.getRHS() instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int constant to register: " + quad.getRHS());
            }
            IntConstant<T> rhs = (IntConstant<T>) quad.getRHS();
            os.writeMOV_Const((GPR) reg1, rhs.getValue());
        } else if (lhs.getAddressingMode() == STACK) {
            int disp1 = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            Constant<T> rhs = quad.getRHS();
            if (rhs instanceof IntConstant) {
                // A spilled int const-def that reaches emission still has a
                // stack use and MUST be materialized. Most int uses are
                // substituted with immediates and DCE collects the def, but
                // copied constants (notably inside an inlined body) can keep
                // a stack home as their operand form. Skipping this store
                // leaves that home unwritten (guest: idiv by zero in an
                // inlined isJulianLeapYear, ANCHOR-L2-258).
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1,
                    ((IntConstant<T>) rhs).getValue());
            } else if (rhs instanceof LongConstant) {
                // ANCHOR-L2-073 (CG-4b): halves layout, like S<-C moves.
                long value = ((LongConstant<T>) rhs).getValue();
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE,
                    (int) (value & 0xFFFFFFFFL));
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, (int) ((value >>> 32) & 0xFFFFFFFFL));
            } else if (rhs instanceof FloatConstant) {
                // ANCHOR-L2-073 (CG-4b).
                os.writeMOV_Const(X86Constants.BITS32, X86Register.EBP, disp1,
                    ((FloatConstant<T>) rhs).getIntBits());
            } else if (rhs instanceof DoubleConstant) {
                // ANCHOR-L2-073 (CG-4b): high-base convention (ANCHOR-L2-082):
                // store the qword at disp-4 via the x87 stack.
                final long bits = Double.doubleToRawLongBits(((DoubleConstant<T>) rhs).getValue());
                os.writePUSH((int) ((bits >>> 32) & 0xFFFFFFFFL));
                os.writePUSH((int) (bits & 0xFFFFFFFFL));
                os.writeFLD64(X86Register.ESP, 0);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                os.writeADD(X86Register.ESP, 8);
            } else {
                throw new IllegalArgumentException("Non-int constant def: " + rhs);
            }
        } else {
            throw new IllegalArgumentException("Unknown operation");
        }
    }

    // ANCHOR-L2-161: must start at -1, not 0. The loop below is (prev..addr],
    // so with prev_addr == 0 the very first call (address 0) binds nothing and
    // "_qb_0" is never passed to setObjectRef. Every "goto 0" / "if* 0" then
    // ships an unpatched rel32 = a jump to LOAD_BASE + 2R + 8 (wild jump).
    private int prev_addr = -1;

    public void checkLabel(int address) {
        for (int i = prev_addr + 1; i <= address; i++) {
            // getInstrLabel (not direct indexing) so the table can grow (ANCHOR-L2-00D).
            os.setObjectRef(getInstrLabel(i));
            labelBound[i] = true;
        }
        prev_addr = address;
    }

    /**
     * Census: every dense label handed out must have been bound by
     * {@link #checkLabel(int)}. An unbound one means some jmp/jcc still carries
     * its placeholder rel32 (a wild jump at run time), which the assembler's
     * Label exemption lets through unnoticed (ANCHOR-L2-161).
     * <p>
     * The binding state is tracked here rather than read back through
     * {@code os.getObjectRef(l).isResolved()}, because
     * {@code X86TextAssembler.ObjectRefImpl.isResolved()} is hardcoded to
     * return {@code true} -- asking it could never report an unbound label, so
     * the census (and every guard built on it) was vacuous for as long as L2
     * runs under the text assembler. {@link #checkLabel(int)} is the only site
     * that binds a dense label, so recording it there is both cheap and exact.
     *
     * @return the number of referenced-but-undefined {@code _qb_} labels
     */
    public int countUnboundInstrLabels() {
        int unbound = 0;
        for (int i = 0; i < addressLabels.length; i++) {
            if ((addressLabels[i] != null) && !labelBound[i]) {
                unbound++;
            }
        }
        return unbound;
    }

    /**
     * FP compare quads (FCMPG/FCMPL/DCMPG/DCMPL) are emitted by the x87
     * helper. Wired from {@code BinaryQuad.generateCode} (ANCHOR-L2-050).
     *
     * @param quad the compare quad
     */
    @Override
    public void generateCompareOP(BinaryQuad<T> quad) {
        new FPX86CodeGenerator<T>(os, this).generateBinaryOP(quad);
    }

    /**
     * Call a runtime helper method, leaving a non-void result in EAX for the
     * caller to move (L2 reads EAX directly). Unlike
     * {@code X86CompilerHelper.invokeJavaMethod} this does NOT push the result
     * onto the L1 virtual stack: L2 constructs its helper with a null
     * stack manager, so the shared method NPE'd on every non-void call
     * (ANCHOR-L2-072, CG-4b/B18). Void calls are unaffected either way.
     *
     * ANCHOR-L2-235: push arguments and call with NO register preserve
     * around the call. Every quad that reaches a call here is call-like
     * (isCallLike covers every emission-level CALL, guarded by census
     * CALLNOTCALLLIKE), so X86Level2Compiler.forcedSpills stack-homes every
     * register live across the call address (inclusive both sides,
     * ANCHOR-L2-227); arguments are never register-allocated. Census lint
     * REGSPANSCALL audits this corpus-wide.
     *
     * @param method the runtime helper to call
     */
    private void callJavaMethod(VmMethod method) {
        final X86CompilerHelper helper = stackFrame.getHelper();
        helper.ediGuard("callJavaMethod " + method.getName());
        final int offset = helper.getSharedStaticsOffset(method);
        os.noteCallArgs(method.getArgSlotCount());
        os.writeCALL(helper.STATICS, offset);
    }

    public void generateCodeFor(UnconditionalBranchQuad<T> quad) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-158: same structural back-edge test as the
        // conditional branches (see yieldPoint).
        if (isBackEdge(quad.getBasicBlock(), quad.getAddress(), quad.getTargetAddress())) {
            stackFrame.getHelper().writeYieldPoint(getInstrLabel(quad.getAddress()));
        }
        os.writeJMP(getInstrLabel(quad.getTargetAddress()));
    }

    @Override
    public void generateCodeFor(JsrQuad<T> quad) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-103: L1A scheme, not a call/pop trampoline. CALL pushes
        // the native resume address; the subroutine's entry astore pops it
        // (the lhs is stack-top: see below), and ret jumps back through the
        // local. A trampoline is WRONG here: ret would re-enter at the pop
        // and consume a caller word (stack imbalance + garbage jump; wedges
        // the VM in a fault flood). Back-edge jsr gets a yield point.
        // The lhs location is forced to stack-top: whatever the allocator
        // chose is abandoned (tiny range, register in practice).
        Variable<T> lhs = quad.getLHS();
        lhs.setLocation(new TopStackLocation<T>());
        os.writeCALL(getInstrLabel(quad.getTargetBlockStartPC()));
        // ANCHOR-L2-083: jump to the target block's CURRENT startPC, not the
        // stale bytecode address (fixupAddresses renumbers quads). Both sides
        // are post-fixup here, so the back-edge test stays valid.
        if (quad.getTargetBlockStartPC() < quad.getAddress()) {
            stackFrame.getHelper().writeYieldPoint(getInstrLabel(quad.getAddress()));
        }
    }

    @Override
    public void generateCodeFor(RetQuad<T> quad) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-079: indirect jump through the local (L1A shape).
        Operand<T> op = quad.getReferencedOps()[0];
        if (op.getAddressingMode() == REGISTER) {
            GPR reg = (GPR) ((RegisterLocation<T>) ((Variable<T>) op).getLocation()).getRegister();
            os.writeJMP(reg);
        } else if (op.getAddressingMode() == STACK) {
            int disp = ((StackLocation<T>) ((Variable<T>) op).getLocation()).getDisplacement();
            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
            os.writeJMP(SR1);
        } else {
            throw new IllegalArgumentException("ret of constant");
        }
    }

    public void generateCodeFor(VariableRefAssignQuad<T> quad) {
        checkLabel(quad.getAddress());

        Variable<T> lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            T reg1 = ((RegisterLocation<T>) lhs.getLocation()).getRegister();
            Operand<T> rhs = quad.getRHS();
            AddressingMode mode = rhs.getAddressingMode();
            if (mode == CONSTANT) {
                // Only int constants can land in a register (long/double/float
                // always spill; anything else is a backend bug, not a cast).
                if (!(rhs instanceof IntConstant)) {
                    throw new IllegalArgumentException("Non-int constant to register: " + rhs);
                }
                os.writeMOV_Const((GPR) reg1, ((IntConstant<T>) rhs).getValue());
            } else if (mode == REGISTER) {
                T reg2 = ((RegisterLocation<T>) ((Variable<T>) rhs).getLocation()).getRegister();
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
            } else if (mode == STACK) {
                int disp2 = ((StackLocation<T>) ((Variable<T>) rhs).getLocation()).getDisplacement();
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
            } else if (mode == TOPS) {
                os.writePOP((GPR) reg1);
            } else {
                throw new IllegalArgumentException();
            }
        } else if (lhs.getAddressingMode() == STACK) {
            int disp1 = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            Operand<T> rhs = quad.getRHS();
            AddressingMode mode = rhs.getAddressingMode();
            if (mode == CONSTANT) {
                //todo investigate lhs.getType() based checks
//                if (lhs.getType() == Operand.INT) {
//                    os.writeMOV_Const(X86Constants.BITS32,  X86Register.EBP, disp1, ((IntConstant<T>) rhs).getValue());
//                } else if (lhs.getType() == Operand.LONG) {
//                    long value = ((LongConstant<T>) rhs).getValue();
//                    final int v_lsb = (int) (value & 0xFFFFFFFFL);
//                    final int v_msb = (int) ((value >>> 32) & 0xFFFFFFFFL);
//                    os.writeMOV_Const(BITS32,  X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE, v_lsb);
//                    os.writeMOV_Const(BITS32,  X86Register.EBP, disp1, v_msb);
//                } else {
//                    throw new IllegalArgumentException("Type: " + lhs.getType());
//                }
                if (rhs instanceof IntConstant) {
                    os.writeMOV_Const(X86Constants.BITS32,  X86Register.EBP, disp1, ((IntConstant<T>) rhs).getValue());
                } else if (rhs instanceof LongConstant) {
                    long value = ((LongConstant<T>) rhs).getValue();
                    final int v_lsb = (int) (value & 0xFFFFFFFFL);
                    final int v_msb = (int) ((value >>> 32) & 0xFFFFFFFFL);
                    os.writeMOV_Const(BITS32,  X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE, v_lsb);
                    os.writeMOV_Const(BITS32,  X86Register.EBP, disp1, v_msb);
                } else if (rhs instanceof FloatConstant) {
                    // ANCHOR-L2-073 (CG-4b): float stores (fconst_0 hits this).
                    os.writeMOV_Const(X86Constants.BITS32, X86Register.EBP, disp1,
                        ((FloatConstant<T>) rhs).getIntBits());
                } else if (rhs instanceof DoubleConstant) {
                    // ANCHOR-L2-082: high-base convention (see DADD): low
                    // half at disp-4, high half at disp (long halves layout).
                    final long bits = Double.doubleToRawLongBits(((DoubleConstant<T>) rhs).getValue());
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE,
                        (int) (bits & 0xFFFFFFFFL));
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1,
                        (int) ((bits >>> 32) & 0xFFFFFFFFL));
                } else {
                    throw new IllegalArgumentException("Type: " + lhs.getType());
                }
            } else if (mode == REGISTER) {
                T reg2 = ((RegisterLocation<T>) ((Variable<T>) rhs).getLocation()).getRegister();
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
            } else if (mode == STACK) {
                //todo optimize it
                int disp2 = ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement();
                if (disp1 != disp2) {
                    if (lhs.getType() == Operand.LONG || lhs.getType() == Operand.DOUBLE) {
                        // ANCHOR-L2-082: wide moves copy both halves (high
                        // half at [disp], low half at [disp-4]); the old
                        // single-slot move dropped half the value.
                        os.writePUSH(X86Register.EBP, disp2);
                        os.writePUSH(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                        os.writePOP(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                        os.writePOP(X86Register.EBP, disp1);
                    } else {
                        os.writePUSH(X86Register.EBP, disp2);
                        os.writePOP(X86Register.EBP, disp1);
                    }
                }
            } else if (mode == TOPS) {
                os.writePOP(X86Register.EBP, disp1);
            } else {
                throw new IllegalArgumentException();
            }
        }
    }

    public void generateCodeFor(VarReturnQuad<T> quad) {
        checkLabel(quad.getAddress());
        Operand<T> op = quad.getOperand();
        if (op.getAddressingMode() == CONSTANT) {
            if (op instanceof IntConstant) {
                IntConstant<T> iconst = (IntConstant<T>) op;
                os.writeMOV_Const(X86Register.EAX, iconst.getValue());
            } else if (op instanceof LongConstant) {
                LongConstant<T> lconst = (LongConstant<T>) op;
                long value = lconst.getValue();
                if (value != 0) {
                    final int lsbv = (int) (value & 0xFFFFFFFFL);
                    final int msbv = (int) ((value >>> 32) & 0xFFFFFFFFL);

                    os.writeMOV_Const(X86Register.EAX, lsbv);
                    os.writeMOV_Const(X86Register.EDX, msbv);
                } else {
                    os.writeXOR(X86Register.EAX, X86Register.EAX);
                    os.writeXOR(X86Register.EDX, X86Register.EDX);
                }
            } else if (op instanceof FloatConstant) {
                // ANCHOR-L2-088: float constant return (EAX holds the bits).
                os.writeMOV_Const(X86Register.EAX, ((FloatConstant<T>) op).getIntBits());
            } else if (op instanceof DoubleConstant) {
                // ANCHOR-L2-088: double constant return (EAX=lo, EDX=hi).
                final long bits = Double.doubleToRawLongBits(((DoubleConstant<T>) op).getValue());
                os.writeMOV_Const(X86Register.EAX, (int) (bits & 0xFFFFFFFFL));
                os.writeMOV_Const(X86Register.EDX, (int) ((bits >>> 32) & 0xFFFFFFFFL));
            } else {
                throw new IllegalArgumentException();
            }
        } else if (op.getAddressingMode() == REGISTER) {
            GPR src = (GPR) ((RegisterLocation<T>) ((Variable<T>) op).getLocation()).getRegister();
            if (!src.equals(X86Register.EAX)) {
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, src);
            }
        } else if (op.getAddressingMode() == STACK) {
            if (op.getType() != Operand.LONG && op.getType() != Operand.DOUBLE) {
                StackLocation<T> stackLoc = (StackLocation<T>) ((Variable<T>) op).getLocation();
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, stackLoc.getDisplacement());
            } else if (op.getType() == Operand.LONG) {
                int disp1 = ((StackLocation<T>) ((Variable<T>) op).getLocation()).getDisplacement();
                int disp2 = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EBP, disp1);
            } else if (op.getType() == Operand.DOUBLE) {
                // ANCHOR-L2-082: high-base convention (see DADD): EAX takes
                // the low half at disp-4, EDX the high half at disp.
                int disp1 = ((StackLocation<T>) ((Variable<T>) op).getLocation()).getDisplacement();
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP,
                    disp1 - stackFrame.getHelper().SLOTSIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EBP, disp1);
            } else {
                throw new IllegalArgumentException();
            }
        } else {
            throw new IllegalArgumentException();
        }

        stackFrame.emitReturn();
    }

    public void generateCodeFor(VoidReturnQuad<T> quad) {
        checkLabel(quad.getAddress());

        // TODO: hack for testing
//        os.writeMOV(X86Constants.BITS32, X86Register.ESP, X86Register.EBP);
//        os.writePOP(X86Register.EBP);

//        os.writeRET();

        stackFrame.emitReturn();
    }

    public void generateCodeFor(UnaryQuad<T> quad, Object lhsReg, UnaryOperation operation,
                                Constant<T> con) {
        throw new IllegalArgumentException("Constants should be folded");
    }

    public void generateCodeFor(UnaryQuad<T> quad, Object lhsReg, UnaryOperation operation, Object rhsReg) {
        checkLabel(quad.getAddress());
        switch (operation) {
            case I2L:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case I2F:
                os.writePUSH((GPR) rhsReg);
                os.writeFILD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case I2D:
            case L2I:
            case L2F:
            case L2D:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case F2I:
                os.writePUSH((GPR) rhsReg);
                os.writeFLD32(X86Register.ESP, 0);
                org.jnode.vm.x86.compiler.X86CompilerHelper.emitF2I(os, X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case F2L:
            case F2D:
            case D2I:
            case D2L:
            case D2F:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case I2B: {
                // ANCHOR-L2-140: ESI/EDI/EBP have no 8-bit alias in 32-bit
                // mode, so a reg-reg byte movsx with such a SOURCE silently
                // encodes an AH/CH/DH/BH read (guest: StringTest #14/#17 read
                // DH garbage instead of the operand, although the text disasm
                // prints a plausible "byte esi"). Route an unsuitable source
                // through the stack; an unsuitable DEST goes via SR1.
                GPR lhsGpr = (GPR) lhsReg;
                GPR rhsGpr = (GPR) rhsReg;
                if (rhsGpr.isSuitableForBits8() && lhsGpr.isSuitableForBits8()) {
                    os.writeMOVSX(lhsGpr, rhsGpr, BYTESIZE);
                } else {
                    if (rhsGpr.isSuitableForBits8()) {
                        os.writeMOVSX(SR1, rhsGpr, BYTESIZE);
                    } else {
                        os.writePUSH(rhsGpr);
                        os.writeMOVSX(SR1, X86Register.ESP, 0, BYTESIZE);
                        os.writeADD(X86Register.ESP, 4);
                    }
                    if (!lhsGpr.equals(SR1)) {
                        os.writeMOV(X86Constants.BITS32, lhsGpr, SR1);
                    }
                }
                break;
            }

            case I2C:
                os.writeMOVZX((GPR) lhsReg, (GPR) rhsReg, WORDSIZE);
                break;

            case I2S:
                os.writeMOVSX((GPR) lhsReg, (GPR) rhsReg, WORDSIZE);
                break;

            case INEG:
                if (lhsReg != rhsReg) {
                    os.writeMOV(X86Constants.BITS32, (GPR) lhsReg, (GPR) rhsReg);
                }
                os.writeNEG((GPR) lhsReg);
                break;

            case LNEG:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FNEG:
                os.writePUSH((GPR) rhsReg);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFCHS();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case DNEG:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateCodeFor(UnaryQuad<T> quad, Object lhsReg, UnaryOperation operation,
                                int rhsDisp) {
        checkLabel(quad.getAddress());
        switch (operation) {
            case I2L:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case I2F:
                os.writePUSH(X86Register.EBP, rhsDisp);
                os.writeFILD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case L2I:
                os.writeMOV(BITS32, (GPR) lhsReg, X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            case I2D:
            case L2F:
            case L2D:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case F2I:
                os.writePUSH(X86Register.EBP, rhsDisp);
                os.writeFLD32(X86Register.ESP, 0);
                org.jnode.vm.x86.compiler.X86CompilerHelper.emitF2I(os, X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case F2L:
            case F2D:
            case D2L:
            case D2F:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case D2I: {
                // ANCHOR-L2-091: double stack source to int register dest via
                // an 8-byte scratch (hi pushed first so lo lands on top).
                // ANCHOR-L2-156: route through the JLS-correct converter
                // (truncate-toward-zero control word, NaN -> 0, +Inf ->
                // MAX_VALUE, -Inf/overflow -> MIN_VALUE). The raw FISTP
                // used the global round-to-nearest word, so (int) 3.7d
                // gave 4 and NaN gave Integer.MIN_VALUE.
                int srcLo = rhsDisp - stackFrame.getHelper().SLOTSIZE;
                os.writePUSH(X86Register.EBP, rhsDisp);
                os.writePUSH(X86Register.EBP, srcLo);
                os.writeFLD64(X86Register.ESP, 0);
                // Store through ESP (the helper shifts the displacement
                // past its own scratch reservation), then pop into the
                // register as before.
                X86CompilerHelper.emitF2I(os, X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                os.writeADD(X86Register.ESP, 4);
                break;
            }

            case I2B: {
                GPR lhsGpr = (GPR) lhsReg;
                if (lhsGpr.isSuitableForBits8()) {
                    os.writeMOVSX(lhsGpr, X86Register.EBP, rhsDisp, BYTESIZE);
                } else {
                    os.writeMOVSX(SR1, X86Register.EBP, rhsDisp, BYTESIZE);
                    os.writeMOV(X86Constants.BITS32, lhsGpr, SR1);
                }
                break;
            }

            case I2C:
                os.writeMOVZX((GPR) lhsReg, X86Register.EBP, rhsDisp, WORDSIZE);
                break;

            case I2S:
                os.writeMOVSX((GPR) lhsReg, X86Register.EBP, rhsDisp, WORDSIZE);
                break;

            case INEG:
                os.writeMOV(X86Constants.BITS32, (GPR) lhsReg, X86Register.EBP, rhsDisp);
                os.writeNEG((GPR) lhsReg);
                break;

            case LNEG:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FNEG:
                os.writePUSH(X86Register.EBP, rhsDisp);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFCHS();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) lhsReg);
                break;

            case DNEG:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateCodeFor(UnaryQuad<T> quad, int lhsDisp, UnaryOperation operation,
                                Object rhsReg) {
        checkLabel(quad.getAddress());
        switch (operation) {
            case I2L:
                os.writePUSH(X86Register.EAX);
                os.writePUSH(X86Register.EDX);
                os.writeMOV(BITS32, X86Register.EAX, (GPR) rhsReg);
                os.writeCDQ(BITS32);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp, X86Register.EDX);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE, X86Register.EAX);
                os.writePOP(X86Register.EDX);
                os.writePOP(X86Register.EAX);
                break;

            case I2F:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, (GPR) rhsReg);
                os.writeFILD32(X86Register.EBP, lhsDisp);
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;

            case I2D:
                // ANCHOR-L2-063 (CG-3): int in reg to double spill (was grouped
                // with F2I below, mistaking int bits for float bits -- B13).
                // ANCHOR-L2-082: high-base double convention (see DADD).
                os.writePUSH((GPR) rhsReg);
                os.writeFILD32(X86Register.ESP, 0);
                os.writeFSTP64(X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeADD(X86Register.ESP, 4);
                break;

            case L2I:
            case L2F:
            case L2D:
                // Unreachable: long sources are always spilled, never in a
                // register (X86RegisterPool.request(LONG) is null). Loudly.
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case F2I:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, (GPR) rhsReg);
                os.writeFLD32(X86Register.EBP, lhsDisp);
                org.jnode.vm.x86.compiler.X86CompilerHelper.emitF2I(os, X86Register.EBP, lhsDisp);
                break;

            case F2L:
            case F2D:
            case D2I:
            case D2L:
            case D2F:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case I2B: {
                // ANCHOR-L2-140: same unsuitable-source hazard as the reg-reg
                // I2B above (no 8-bit alias for ESI/EDI/EBP); bounce through
                // the stack when the source register lacks one.
                GPR rhsGpr = (GPR) rhsReg;
                os.writePUSH(SR1);
                if (rhsGpr.isSuitableForBits8()) {
                    os.writeMOVSX(SR1, rhsGpr, BYTESIZE);
                } else {
                    os.writePUSH(rhsGpr);
                    os.writeMOVSX(SR1, X86Register.ESP, 0, BYTESIZE);
                    os.writeADD(X86Register.ESP, 4);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;
            }

            case I2C:
                os.writePUSH(SR1);
                os.writeMOVZX(SR1, (GPR) rhsReg, WORDSIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;

            case I2S:
                os.writePUSH(SR1);
                os.writeMOVSX(SR1, (GPR) rhsReg, WORDSIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;

            case INEG:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, (GPR) rhsReg);
                os.writeNEG(BITS32, X86Register.EBP, lhsDisp);
                break;

            case LNEG:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FNEG:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, (GPR) rhsReg);
                os.writeFLD32(X86Register.EBP, lhsDisp);
                os.writeFCHS();
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;

            case DNEG:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateCodeFor(UnaryQuad<T> quad, int lhsDisp, UnaryOperation operation,
                                int rhsDisp) {
        checkLabel(quad.getAddress());
        switch (operation) {
            case I2L:
                os.writePUSH(X86Register.EAX);
                os.writePUSH(X86Register.EDX);
                os.writeMOV(BITS32, X86Register.EAX, X86Register.EBP, rhsDisp);
                os.writeCDQ(BITS32);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp, X86Register.EDX);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE, X86Register.EAX);
                os.writePOP(X86Register.EDX);
                os.writePOP(X86Register.EAX);
                break;

            case I2F:
                os.writeFILD32(X86Register.EBP, rhsDisp);
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;

            case I2D:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double dest.
                os.writeFILD32(X86Register.EBP, rhsDisp);
                os.writeFSTP64(X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            case L2I:
                os.writeMOV(BITS32, SR1, X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp, SR1);
                break;
            case L2F:
                // ANCHOR-L2-063 (CG-3): FILD reads the 8 bytes at [disp-SLOT].
                os.writeFILD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;
            case L2D:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double dest
                // (the FILD source is a long: [disp-SLOT] is its low half).
                os.writeFILD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;

            case F2I:
                os.writeFLD32(X86Register.EBP, rhsDisp);
                org.jnode.vm.x86.compiler.X86CompilerHelper.emitF2I(os, X86Register.EBP, lhsDisp);
                break;

            case F2L:
                // ANCHOR-L2-063 (CG-3): the long dest is [disp-SLOT].
                // ANCHOR-L2-156: JLS-correct conversion (raw FISTP rounded
                // to nearest and mapped NaN/Inf wrongly).
                os.writeFLD32(X86Register.EBP, rhsDisp);
                X86CompilerHelper.emitF2L(os, X86Register.EBP,
                    lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            case F2D:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double dest.
                os.writeFLD32(X86Register.EBP, rhsDisp);
                os.writeFSTP64(X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            case D2I:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double source.
                // ANCHOR-L2-156: JLS-correct conversion.
                os.writeFLD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                X86CompilerHelper.emitF2I(os, X86Register.EBP, lhsDisp);
                break;
            case D2L:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double source
                // (the long dest is [disp-SLOT]). ANCHOR-L2-156: JLS-correct
                // conversion (NaN -> 0, +Inf -> MAX_VALUE, -Inf -> MIN_VALUE;
                // the raw FISTP produced the x87 indefinite value).
                os.writeFLD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                X86CompilerHelper.emitF2L(os, X86Register.EBP,
                    lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            case D2F:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base double source.
                os.writeFLD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;

            case I2B:
                os.writePUSH(SR1);
                os.writeMOVSX(SR1, X86Register.EBP, rhsDisp, BYTESIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;

            case I2C:
                os.writePUSH(SR1);
                os.writeMOVZX(SR1, X86Register.EBP, rhsDisp, WORDSIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;

            case I2S:
                os.writePUSH(SR1);
                os.writeMOVSX(SR1, X86Register.EBP, rhsDisp, WORDSIZE);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lhsDisp, SR1);
                os.writePOP(SR1);
                break;

            case INEG:
                if (rhsDisp != lhsDisp) {
                    os.writePUSH(X86Register.EBP, rhsDisp);
                    os.writePOP(X86Register.EBP, lhsDisp);
                }
                os.writeNEG(BITS32, X86Register.EBP, lhsDisp);
                break;

            case LNEG: {
                // ANCHOR-L2-063 (CG-3): 64-bit negate (neg lo; adc hi; neg hi).
                int srcLo = rhsDisp - stackFrame.getHelper().SLOTSIZE;
                int dstLo = lhsDisp - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, srcLo);
                os.writeNEG(SR1);
                os.writeMOV(BITS32, X86Register.EBP, dstLo, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, rhsDisp);
                os.writeADC(SR1, 0);
                os.writeNEG(SR1);
                os.writeMOV(BITS32, X86Register.EBP, lhsDisp, SR1);
                break;
            }

            case FNEG:
                os.writeFLD32(X86Register.EBP, rhsDisp);
                os.writeFCHS();
                os.writeFSTP32(X86Register.EBP, lhsDisp);
                break;

            case DNEG:
                // ANCHOR-L2-063 (CG-3). ANCHOR-L2-082: high-base convention.
                os.writeFLD64(X86Register.EBP, rhsDisp - stackFrame.getHelper().SLOTSIZE);
                os.writeFCHS();
                os.writeFSTP64(X86Register.EBP, lhsDisp - stackFrame.getHelper().SLOTSIZE);
                break;
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateCodeFor(UnaryQuad<T> quad, int lhsDisp, UnaryOperation operation,
                                Constant<T> con) {
        throw new IllegalArgumentException("Constants should be folded");
    }

    public void generateBinaryOP(T reg1, Constant<T> c2,
                                 BinaryOperation operation, Constant<T> c3) {
        // ANCHOR-L2-098: copy-prop substitutes int constants into binary uses
        // (BinaryQuad.doPass2) without re-folding the use itself (e.g. count
        // increments collapsing to `l = 2 + 1`), so const-const reaches
        // emission. Fold here with the same Constant algebra the parse-time
        // folder uses (BinaryQuad.compute); the result is identical by construction.
        if (c2 instanceof IntConstant && c3 instanceof IntConstant) {
            os.writeMOV_Const((GPR) reg1, foldIntConstants((IntConstant<T>) c2, operation,
                (IntConstant<T>) c3));
            return;
        }
        throw new IllegalArgumentException("Constants should be folded");
    }

    /**
     * Emission-time fold of an int const-const binary (ANCHOR-L2-098).
     * Delegates to the Constant algebra so semantics match the parse-time
     * folder exactly, including ArithmeticException on divide-by-zero.
     */
    private int foldIntConstants(IntConstant<T> c1, BinaryOperation operation, IntConstant<T> c2) {
        Constant<T> r;
        switch (operation) {
            case IADD:
                r = c1.iAdd(c2);
                break;
            case ISUB:
                r = c1.iSub(c2);
                break;
            case IMUL:
                r = c1.iMul(c2);
                break;
            case IDIV:
                r = c1.iDiv(c2);
                break;
            case IREM:
                r = c1.iRem(c2);
                break;
            case IAND:
                r = c1.iAnd(c2);
                break;
            case IOR:
                r = c1.iOr(c2);
                break;
            case IXOR:
                r = c1.iXor(c2);
                break;
            case ISHL:
                r = c1.iShl(c2);
                break;
            case ISHR:
                r = c1.iShr(c2);
                break;
            case IUSHR:
                r = c1.iUshr(c2);
                break;
            default:
                throw new IllegalArgumentException("Constants should be folded");
        }
        return ((IntConstant<T>) r).getValue();
    }

    public void generateBinaryOP(T reg1, Constant<T> c2,
                                 BinaryOperation operation, T reg3) {
        IntConstant<T> iconst2 = (IntConstant<T>) c2;
        switch (operation) {
            case IADD:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeADD((GPR) reg1, (GPR) reg3);
                break;

            case IAND:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeAND((GPR) reg1, (GPR) reg3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeIMUL_3((GPR) reg1, (GPR) reg3, iconst2.getValue());
                break;

            case IOR:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeOR((GPR) reg1, (GPR) reg3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // needs CL
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 0);
                break;

            case ISHR: // needs CL
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 1);
                break;

            case ISUB:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeSUB((GPR) reg1, (GPR) reg3);
                break;

            case IUSHR:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 2);
                break;

            case IXOR:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeXOR((GPR) reg1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFADD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFDIV32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFMUL32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV_Const(BITS32, X86Register.ESP, 0, iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFSUB32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, Constant<T> c2,
                                 BinaryOperation operation, int disp3) {
        IntConstant<T> iconst2 = (IntConstant<T>) c2;
        switch (operation) {

            case IADD:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeADD((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IAND:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeAND((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IDIV: // not supported
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeIMUL_3((GPR) reg1, X86Register.EBP, disp3, iconst2.getValue());
                break;

            case IOR:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IREM:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // not supported
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 0);
                break;

            case ISHR: // not supported
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 1);
                break;

            case ISUB:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeSUB((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IUSHR: // not supported
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 2);
                break;

            case IXOR:
                os.writeMOV_Const((GPR) reg1, iconst2.getValue());
                os.writeXOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH(iconst2.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, T reg2,
                                 BinaryOperation operation, Constant<T> c3) {
        IntConstant<T> iconst3 = (IntConstant<T>) c3;
        switch (operation) {

            case IADD:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeADD((GPR) reg1, iconst3.getValue());
                break;

            case IAND:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeAND((GPR) reg1, iconst3.getValue());
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(iconst3.getValue());
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EDX);
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeIMUL_3((GPR) reg1, (GPR) reg2, iconst3.getValue());
                break;

            case IOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeOR((GPR) reg1, iconst3.getValue());
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(iconst3.getValue());
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EAX);
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSAL((GPR) reg1, iconst3.getValue());
                break;

            case ISHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSAR((GPR) reg1, iconst3.getValue());
                break;

            case ISUB:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSUB((GPR) reg1, iconst3.getValue());
                break;

            case IUSHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSHR((GPR) reg1, iconst3.getValue());
                break;

            case IXOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeXOR((GPR) reg1, iconst3.getValue());
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV_Const(BITS32, X86Register.ESP, 0, iconst3.getValue());
                os.writeFADD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV_Const(BITS32, X86Register.ESP, 0, iconst3.getValue());
                os.writeFDIV32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV_Const(BITS32, X86Register.ESP, 0, iconst3.getValue());
                os.writeFMUL32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH(iconst3.getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV_Const(BITS32, X86Register.ESP, 0, iconst3.getValue());
                os.writeFSUB32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, T reg2,
                                 BinaryOperation operation, T reg3) {

        switch (operation) {

            case IADD:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeADD((GPR) reg1, (GPR) reg3);
                break;

            case IAND:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeAND((GPR) reg1, (GPR) reg3);
                break;

            case IDIV:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeIMUL((GPR) reg1, (GPR) reg3);
                break;

            case IOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeOR((GPR) reg1, (GPR) reg3);
                break;

            case IREM: // needs EAX, EDX //TODO verify
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 0);
                break;

            case ISHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                if (reg3 != X86Register.ECX) {
                    writeShiftCountInCL((GPR) reg1, (GPR) reg3, 1);
                } else {
                    // ANCHOR-L2-150: ECX-count arm was SAR, not SAL
                    // (copy-paste from ISHL; silent `a >> b` -> `a << b`).
                    os.writeSAR_CL((GPR) reg1);
                }
                break;

            case ISUB:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSUB((GPR) reg1, (GPR) reg3);
                break;

            case IUSHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 2);
                break;

            case IXOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeXOR((GPR) reg1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFADD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFDIV32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFMUL32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.ESP, 0, (GPR) reg3);
                os.writeFSUB32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, T reg2,
                                 BinaryOperation operation, int disp3) {
        switch (operation) {

            case IADD:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeADD((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IAND:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeAND((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeIMUL((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            // ANCHOR-L2-254: the count is in its frame slot here, so this
            // must go through writeShiftCountInCL just like the reg3 arm.
            // The old inline push/load/sal/pop overwrote the destination
            // when it was ECX: `sal ecx,cl` shifted the count in place and
            // the POP then put the unshifted value back (guest:
            // FDBigInt.lshiftMe's `data[i] <<= shift` was a no-op, breaking
            // big5pow/FDBigInt.mult and hanging Double.parseDouble).
            case ISHL: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 0);
                break;

            case ISHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 1);
                break;

            case ISUB:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeSUB((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IUSHR: // needs CL
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 2);
                break;

            case IXOR:
                if (reg1 != reg2) {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, (GPR) reg2);
                }
                os.writeXOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH((GPR) reg2);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(BinaryQuad<T> quad, T reg1, int disp2,
                                 BinaryOperation operation, Constant<T> c3) {
        switch (operation) {
            case IADD:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeADD((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeAND((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EDX);
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeIMUL_3((GPR) reg1, X86Register.EBP, disp2, ((IntConstant<T>) c3).getValue());
                break;

            case IOR:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeOR((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EAX);
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSAL((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSAR((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSUB((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSHR((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeXOR((GPR) reg1, ((IntConstant<T>) c3).getValue());
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LCMP: {
                // ANCHOR-L2-154: const-long compare with a register
                // result and a spilled long operand. The old code
                // SUB/SBB'd the immediates INTO the operand's spill slot
                // (the ANCHOR-L2-061 defect, fixed in the SSC twin but
                // not here), destroying a live spilled long and then
                // reading the destroyed slot back. Compare with
                // CMP_Const against SR1; materialize 0/1/-1 in the
                // result register.
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label ltLabel = new Label(curInstrLabel + "lt");
                final Label gtLabel = new Label(curInstrLabel + "gt");
                final Label endLabel = new Label(curInstrLabel + "end");
                GPR gpr1 = (GPR) reg1;

                if (os.isCode32()) {
                    long value = ((LongConstant<T>) c3).getValue();
                    final int v_lsb = (int) (value & 0xFFFFFFFFL);
                    final int v_msb = (int) ((value >>> 32) & 0xFFFFFFFFL);
                    int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                    os.writeCMP_Const(SR1, v_msb);
                    os.writeJCC(ltLabel, X86Constants.JL);
                    os.writeJCC(gtLabel, X86Constants.JG);
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                    os.writeCMP_Const(SR1, v_lsb);
                    os.writeJCC(ltLabel, X86Constants.JB);
                    os.writeJCC(gtLabel, X86Constants.JA);
                    os.writeXOR(gpr1, gpr1);
                    os.writeJMP(endLabel);
                    os.setObjectRef(gtLabel);
                    os.writeMOV_Const(gpr1, 1);
                    os.writeJMP(endLabel);
                    os.setObjectRef(ltLabel);
                    os.writeMOV_Const(gpr1, -1);
                    os.setObjectRef(endLabel);
                } else {
                    throw new IllegalArgumentException("Unknown operation: " + operation);
                }
                break;
            }
            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, int disp2,
                                 BinaryOperation operation, T reg3) {
        switch (operation) {
            case IADD:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeADD((GPR) reg1, (GPR) reg3);
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeAND((GPR) reg1, (GPR) reg3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeIMUL((GPR) reg1, (GPR) reg3);
                break;

            case IOR:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeOR((GPR) reg1, (GPR) reg3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 0);
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 1);
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSUB((GPR) reg1, (GPR) reg3);
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, (GPR) reg3, 2);
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeXOR((GPR) reg1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.ESP, 0);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFPREM();
                os.writeFSTP32(X86Register.ESP, 0);
                os.writeFFREE(X86Register.ST0);
                os.writePOP((GPR) reg1);
                break;

            case FSUB:
                os.writePUSH((GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.ESP, 0);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(T reg1, int disp2,
                                 BinaryOperation operation, int disp3) {
        switch (operation) {
            case IADD:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeADD((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeAND((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EAX) {
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else if (reg1 == X86Register.EDX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EAX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            case IMUL:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeIMUL((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IOR: // not supported
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                if (reg1 == X86Register.EDX) {
                    os.writePOP(X86Register.EAX);
                    os.writeADD(X86Register.ESP, 4);
                } else if (reg1 == X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                    os.writePOP(X86Register.EDX);
                } else {
                    os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EDX);
                    os.writePOP(X86Register.EAX);
                    os.writePOP(X86Register.EDX);
                }
                break;

            // ANCHOR-L2-254: spilled lhs, count in its frame slot. Same
            // dst==ECX hazard as the reg1/reg2/disp3 arm above; route both
            // through the parking helper instead of staging the count into
            // the destination register.
            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 0);
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 1);
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeSUB((GPR) reg1, X86Register.EBP, disp3);
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, 2);
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, (GPR) reg1, X86Register.EBP, disp2);
                os.writeXOR((GPR) reg1, X86Register.EBP, disp3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writePUSH((GPR) reg1);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FDIV:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writePUSH((GPR) reg1);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FMUL:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writePUSH((GPR) reg1);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case FREM:
                os.writeFLD32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFPREM();
                os.writePUSH((GPR) reg1);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writePUSH((GPR) reg1);
                os.writeFSTP32(X86Register.ESP, 0);
                os.writePOP((GPR) reg1);
                break;

            case LCMP: {
                // ANCHOR-L2-061 (CG-3): long compare, int result to register.
                // 32-bit EBP-frame shape only; fail loud on 64-bit like the
                // sibling shapes (round-2 review).
                if (!os.isCode32()) {
                    throw new IllegalArgumentException("LCMP RSS 64-bit deferred (CG-5)");
                }
                final Label ltLabel = anonLabel("lcmplt");
                final Label gtLabel = anonLabel("lcmpgt");
                final Label endLabel = anonLabel("lcmpend");
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                os.writeCMP(SR1, X86Register.EBP, disp3);
                os.writeJCC(ltLabel, X86Constants.JL); // high1 < high2
                os.writeJCC(gtLabel, X86Constants.JG); // high1 > high2
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeCMP(SR1, X86Register.EBP, disp3lsb);
                os.writeJCC(ltLabel, X86Constants.JB); // low1 < low2
                os.writeJCC(gtLabel, X86Constants.JA); // low1 > low2
                os.writeMOV_Const((GPR) reg1, 0);
                os.writeJMP(endLabel);
                os.setObjectRef(gtLabel);
                os.writeMOV_Const((GPR) reg1, 1);
                os.writeJMP(endLabel);
                os.setObjectRef(ltLabel);
                os.writeMOV_Const((GPR) reg1, -1);
                os.setObjectRef(endLabel);
                break;
            }

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    // / WE should not get to this method
    public void generateBinaryOP(int disp1, Constant<T> c2,
                                 BinaryOperation operation, Constant<T> c3) {
        // ANCHOR-L2-098: same copy-prop const-const leak as the reg-lhs
        // overload above; fold int consts, materialize to the spill slot.
        if (c2 instanceof IntConstant && c3 instanceof IntConstant) {
            os.writeMOV_Const(BITS32, X86Register.EBP, disp1, foldIntConstants(
                (IntConstant<T>) c2, operation, (IntConstant<T>) c3));
            return;
        }
        throw new IllegalArgumentException("Constants should be folded");
    }

    public void generateBinaryOP(int disp1, Constant<T> c2,
                                 BinaryOperation operation, T reg3) {
        IntConstant<T> iconst2 = (IntConstant<T>) c2;
        switch (operation) {
            case IADD:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeADD(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IAND:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeAND(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH((GPR) reg3);
                os.writeIMUL_3((GPR) reg3, (GPR) reg3, iconst2.getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writePOP((GPR) reg3);
                break;

            case IOR:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeOR(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISHR: // needs CL
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISUB:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeSUB(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IUSHR: // needs CL
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case IXOR: // not supported
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeXOR(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFADD32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFDIV32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFMUL32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFSUB32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(int disp1, Constant<T> c2,
                                 BinaryOperation operation, int disp3) {
        IntConstant<T> iconst2 = (IntConstant<T>) c2;
        switch (operation) {
            case IADD:
                os.writePUSH(SR1);
                os.writeMOV_Const(SR1, iconst2.getValue());
                os.writeADD(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IAND:
                os.writePUSH(SR1);
                os.writeMOV_Const(SR1, iconst2.getValue());
                os.writeAND(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IDIV:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH(SR1);
                os.writeIMUL_3(SR1, X86Register.EBP, disp3, iconst2.getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IOR:
                os.writePUSH(SR1);
                os.writeMOV_Const(SR1, iconst2.getValue());
                os.writeOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IREM:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV_Const(X86Register.EAX, iconst2.getValue());
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISHR:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISUB:
                os.writePUSH(SR1);
                os.writeMOV_Const(SR1, iconst2.getValue());
                os.writeSUB(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IUSHR:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case IXOR:
                os.writePUSH(SR1);
                os.writeMOV_Const(SR1, iconst2.getValue());
                os.writeXOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(int disp1, T reg2,
                                 BinaryOperation operation, Constant<T> c3) {
        IntConstant<T> iconst3 = (IntConstant<T>) c3;
        switch (operation) {

            case IADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeADD(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeAND(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(iconst3.getValue());
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EDX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH((GPR) reg2);
                os.writeIMUL_3((GPR) reg2, (GPR) reg2, iconst3.getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IOR:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeOR(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(iconst3.getValue());
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeSAL(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeSAR(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeSUB(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeSHR(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeXOR(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                os.writeFADD32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                os.writeFDIV32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                os.writeFMUL32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst3.getValue());
                os.writeFSUB32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(int disp1, T reg2,
                                 BinaryOperation operation, T reg3) {
        switch (operation) {
            case IADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeADD(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeAND(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH((GPR) reg2);
                os.writeIMUL((GPR) reg2, (GPR) reg3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IOR:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeOR(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeSUB(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeXOR(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFADD32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFDIV32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFMUL32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFSUB32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(int disp1, T reg2, BinaryOperation operation, int disp3) {
        switch (operation) {
            case IADD:
                os.writePUSH((GPR) reg2);
                os.writeADD((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IAND:
                os.writePUSH((GPR) reg2);
                os.writeAND((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH((GPR) reg2);
                os.writeIMUL((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IOR:
                os.writePUSH((GPR) reg2);
                os.writeOR((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                if (reg2 != X86Register.EAX) {
                    os.writeMOV(X86Constants.BITS32, X86Register.EAX, (GPR) reg2);
                }
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISUB:
                os.writePUSH((GPR) reg2);
                os.writeSUB((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case IUSHR: // needs CL
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case IXOR:
                os.writePUSH((GPR) reg2);
                os.writeXOR((GPR) reg2, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writePOP((GPR) reg2);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg2);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSHL:
            case LSHR:
            case LSUB:
            case LUSHR:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(BinaryQuad<T> quad, int disp1, int disp2, BinaryOperation operation, Constant<T> c3) {
        switch (operation) {
            case IADD: // not supported due to the move bellow
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeADD(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case IAND:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeAND(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EDX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH(SR1);
                os.writeIMUL_3(SR1, X86Register.EBP, disp2, ((IntConstant<T>) c3).getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                os.writePOP(SR1);
                break;

            case IOR:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeOR(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writePUSH(((IntConstant<T>) c3).getValue());
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                os.writePOP(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeSAL(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case ISHR: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeSAR(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case ISUB: // not supported
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeSUB(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case IUSHR: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeSHR(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case IXOR: // not supported
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeXOR(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case FSUB:
                os.writeMOV_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c3).getValue());
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LCMP: {
                // ANCHOR-L2-061 (CG-3): const-long compare without scratch stores
                // (old code SUB/SBB'd immediates into the operand slots,
                // destroying a live spilled long -- same class as B6).
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label ltLabel = new Label(curInstrLabel + "lt");
                final Label gtLabel = new Label(curInstrLabel + "gt");
                final Label endLabel = new Label(curInstrLabel + "end");

                // Calculate
                if (os.isCode32()) {
                    long value = ((LongConstant<T>) c3).getValue();
                    final int v_lsb = (int) (value & 0xFFFFFFFFL);
                    final int v_msb = (int) ((value >>> 32) & 0xFFFFFFFFL);
                    int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                    os.writeCMP_Const(SR1, v_msb);
                    os.writeJCC(ltLabel, X86Constants.JL); // high1 < high2
                    os.writeJCC(gtLabel, X86Constants.JG); // high1 > high2
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                    os.writeCMP_Const(SR1, v_lsb);
                    os.writeJCC(ltLabel, X86Constants.JB); // low1 < low2
                    os.writeJCC(gtLabel, X86Constants.JA); // low1 > low2
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, 0);
                    os.writeJMP(endLabel);
                    /** GT */
                    os.setObjectRef(gtLabel);
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, 1);
                    os.writeJMP(endLabel);
                    /** LT */
                    os.setObjectRef(ltLabel);
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, -1);
                    os.setObjectRef(endLabel);
                } else {
                    throw new IllegalArgumentException("Unknown operation: " + operation);
                }
                break;
            }
            case LSHL:
            case LSHR:
            case LUSHR: {
                // ANCHOR-L2-061 (CG-3): 64-bit shifts; int count immediate.
                int opLo = disp2 - stackFrame.getHelper().SLOTSIZE;
                int resLo = disp1 - stackFrame.getHelper().SLOTSIZE;
                int count = ((IntConstant<T>) c3).getValue();
                os.writePUSH(X86Register.ECX);
                os.writeMOV_Const(X86Register.ECX, count);
                writeLongShift(anonLabel("sh"), operation, resLo, disp1, opLo, disp2);
                os.writePOP(X86Register.ECX);
                break;
            }
            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSUB:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(int disp1, int disp2,
                                 BinaryOperation operation, T reg3) {
        switch (operation) {
            case IADD:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeADD(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IAND:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeAND(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IDIV: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writePUSH((GPR) reg3);
                os.writeIMUL((GPR) reg3, X86Register.EBP, disp2);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writePOP((GPR) reg3);
                break;

            case IOR:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeOR(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IREM: // needs EAX
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                if (reg3 == X86Register.EAX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 0);
                } else if (reg3 == X86Register.EDX) {
                    os.writeIDIV_EAX(BITS32, X86Register.ESP, 4);
                } else {
                    os.writeIDIV_EAX((GPR) reg3);
                }
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISHR: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case ISUB:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeSUB(X86Register.EBP, disp1, (GPR) reg3);
                break;

            case IUSHR: // needs CL
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                if (reg3 != X86Register.ECX) {
                    os.writePUSH(X86Register.ECX);
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                    os.writePOP(X86Register.ECX);
                } else {
                    os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                }
                break;

            case IXOR:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writeXOR(GPR.EBP, disp1, (GPR) reg3);
                break;

            case DADD:
            case DDIV:
            case DMUL:
            case DREM:
            case DSUB:
                throw new IllegalArgumentException("Unknown operation: " + operation);

            case FADD:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp1);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFPREM();
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFFREE(X86Register.ST0);
                break;

            case LSHL:
            case LSHR:
            case LUSHR: {
                // ANCHOR-L2-061 (CG-3): 64-bit shifts; int count in reg3.
                int opLo = disp2 - stackFrame.getHelper().SLOTSIZE;
                int resLo = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writePUSH(X86Register.ECX);
                if (reg3 != X86Register.ECX) {
                    os.writeMOV(BITS32, X86Register.ECX, (GPR) reg3);
                }
                writeLongShift(anonLabel("sh"), operation, resLo, disp1, opLo, disp2);
                os.writePOP(X86Register.ECX);
                break;
            }

            case FSUB:
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, (GPR) reg3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.EBP, disp1);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LADD:
            case LAND:
            case LDIV:
            case LMUL:
            case LOR:
            case LREM:
            case LSUB:
            case LXOR:
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    public void generateBinaryOP(BinaryQuad<T> quad, int disp1, int disp2, BinaryOperation operation, int disp3) {
        // ANCHOR-L2-239: SR1 (EAX) is never pooled (see X86RegisterPool --
        // EAX/EDX are commented out), so the old push/pop bracket around
        // these cells preserved nothing: no live variable can be homed in
        // EAX across a quad, and no cross-quad protocol leaves a value
        // there (the array-base handshake is consumed within its quad).
        switch (operation) {
            case IADD:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeADD(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            case IAND:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeAND(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            case IDIV:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EAX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case IMUL:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeIMUL(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            case IOR:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            case IREM:
                os.writePUSH(X86Register.EDX);
                os.writePUSH(X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EAX, X86Register.EBP, disp2);
                os.writeCDQ(BITS32);
                os.writeIDIV_EAX(BITS32, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, X86Register.EDX);
                os.writePOP(X86Register.EAX);
                os.writePOP(X86Register.EDX);
                break;

            case ISHL:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAL_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISHR:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSAR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case ISUB:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeSUB(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            case IUSHR:
                if (disp1 != disp2) {
                    os.writePUSH(X86Register.EBP, disp2);
                    os.writePOP(X86Register.EBP, disp1);
                }
                os.writePUSH(X86Register.ECX);
                os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP, disp3);
                os.writeSHR_CL(BITS32, X86Register.EBP, disp1);
                os.writePOP(X86Register.ECX);
                break;

            case IXOR:
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp2);
                os.writeXOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp1, SR1);
                break;

            // ANCHOR-L2-082: doubles share the long disp convention (disp
            // addresses the HIGH half); the x87 qword base is disp-4, not
            // disp. The old qword-at-disp read every double one slot high
            // (oracle: id_d returned hi=input-hi, lo=garbage).
            case DADD:
                os.writeFLD64(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                os.writeFADD64(X86Register.EBP, disp3 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                break;

            case DDIV:
                os.writeFLD64(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                os.writeFDIV64(X86Register.EBP, disp3 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                break;

            case DMUL:
                os.writeFLD64(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                os.writeFMUL64(X86Register.EBP, disp3 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                break;

            case DREM: {
                // ANCHOR-L2-009: FPREM loop to completion (C2 -> PF set -> retry)
                // and pop the divisor, keeping the x87 stack balanced.
                // The old sequence issued a single FPREM (partial remainder for
                // operands 2^64 apart) and leaked a stack slot via FFREE.
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label againLabel = new Label(curInstrLabel + "again");
                os.writeFLD64(X86Register.EBP, disp3 - stackFrame.getHelper().SLOTSIZE);
                os.writeFLD64(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                os.setObjectRef(againLabel);
                os.writeFPREM();
                os.writeFNSTSW_AX();
                os.writeSAHF();
                os.writeJCC(againLabel, X86Constants.JP);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP(X86Register.ST0);
                break;
            }

            case DSUB:
                os.writeFLD64(X86Register.EBP, disp2 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSUB64(X86Register.EBP, disp3 - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE);
                break;

            case FADD:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFADD32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FDIV:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFDIV32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FMUL:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFMUL32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case FREM: {
                // ANCHOR-L2-009: see DREM above (loop + balanced x87 stack).
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label againLabel = new Label(curInstrLabel + "again");
                os.writeFLD32(X86Register.EBP, disp3);
                os.writeFLD32(X86Register.EBP, disp2);
                os.setObjectRef(againLabel);
                os.writeFPREM();
                os.writeFNSTSW_AX();
                os.writeSAHF();
                os.writeJCC(againLabel, X86Constants.JP);
                os.writeFSTP32(X86Register.EBP, disp1);
                os.writeFSTP(X86Register.ST0);
                break;
            }

            case FSUB:
                os.writeFLD32(X86Register.EBP, disp2);
                os.writeFSUB32(X86Register.EBP, disp3);
                os.writeFSTP32(X86Register.EBP, disp1);
                break;

            case LCMP: {
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label ltLabel = new Label(curInstrLabel + "lt");
                final Label gtLabel = new Label(curInstrLabel + "gt");
                final Label endLabel = new Label(curInstrLabel + "end");

                // Calculate
                if (os.isCode32()) {
                    // ANCHOR-L2-00B: compare without clobbering either operand.
                    // The old sequence stored the low-half difference back into
                    // [disp2lsb], corrupting op1 whenever it was still live.
                    int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                    int disp3msb = disp3;
                    int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                    int disp2msb = disp2;
                    // Signed compare of the high halves first ...
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2msb);
                    os.writeCMP(SR1, X86Register.EBP, disp3msb);
                    os.writeJCC(ltLabel, X86Constants.JL); // high1 < high2
                    os.writeJCC(gtLabel, X86Constants.JG); // high1 > high2
                    // ... then unsigned compare of the low halves.
                    os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                    os.writeCMP(SR1, X86Register.EBP, disp3lsb);
                    os.writeJCC(ltLabel, X86Constants.JB); // low1 < low2
                    os.writeJCC(gtLabel, X86Constants.JA); // low1 > low2
                    /** EQ */
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, 0);
                    os.writeJMP(endLabel);
                    /** GT */
                    os.setObjectRef(gtLabel);
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, 1);
                    os.writeJMP(endLabel);
                    /** LT */
                    os.setObjectRef(ltLabel);
                    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, -1);
                    os.setObjectRef(endLabel);
                } else {
                    throw new IllegalArgumentException("Unknown operation: " + operation);
                }
                break;
            }
            case LADD: {
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp3msb = disp3;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp2msb = disp2;
                // ANCHOR-L2-007: result halves go to disp1 (were disp2).
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                int disp1msb = disp1;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeADD(SR1, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2msb);
                os.writeADC(SR1, X86Register.EBP, disp3msb);
                os.writeMOV(BITS32, X86Register.EBP, disp1msb, SR1);
                break;
            }
            case LAND: {
                // ANCHOR-L2-061 (CG-3): 64-bit AND as two 32-bit ops.
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeAND(SR1, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                os.writeAND(SR1, X86Register.EBP, disp3);
                os.writeMOV(BITS32, X86Register.EBP, disp1, SR1);
                break;
            }
            case LOR: {
                // ANCHOR-L2-061 (CG-3): 64-bit OR as two 32-bit ops.
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeOR(SR1, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                os.writeOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(BITS32, X86Register.EBP, disp1, SR1);
                break;
            }
            case LXOR: {
                // ANCHOR-L2-061 (CG-3): 64-bit XOR as two 32-bit ops.
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeXOR(SR1, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2);
                os.writeXOR(SR1, X86Register.EBP, disp3);
                os.writeMOV(BITS32, X86Register.EBP, disp1, SR1);
                break;
            }
            case LDIV: {
                // ANCHOR-L2-080: 64-bit division via the shared Java helper
                // (the same one L1A calls: exact JVM edge semantics, including
                // divide-by-zero and MIN_VALUE/-1).
                // ANCHOR-L2-235: no ECX preserve around this call (the quad
                // is call-like, so forcedSpills homes any spanning value).
                // Frame shape still matters: the callee pops its own 16 arg
                // bytes and reads them EBP-relative, so never push a word
                // between args and the return address (oracle: MIN/-1 came
                // back -1, x/0 came back garbage with no throw).
                writeParameters(quad);
                callJavaMethod(stackFrame.getEntryPoints().getLdivMethod());
                os.writeMOV(BITS32, X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE,
                    X86Register.EAX);
                os.writeMOV(BITS32, X86Register.EBP, disp1, X86Register.EDX);
                break;
            }
            case LMUL: {
                // ANCHOR-L2-080: 64-bit multiply, ported from L1A visit_lmul
                // (fast path when both high words are zero, else the full
                // 4-MUL computation). EBX/ECX/ESI may hold live values
                // (PUSH/POP); EDI doubles as v1hi and the statics base is
                // reloaded after, exactly like L1A.
                stackFrame.getHelper().ediGuard("lmul");
                final Label curInstrLabel = getInstrLabel(quad.getAddress());
                final Label tmp1 = new Label(curInstrLabel + "$tmp1");
                final Label tmp2 = new Label(curInstrLabel + "$tmp2");
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                final GPR v2_lsb = X86Register.EBX;
                final GPR v2_msb = X86Register.ECX;
                final GPR v1_lsb = X86Register.ESI;
                final GPR v1_msb = X86Register.EDI;
                final GPR EAX = X86Register.EAX;
                final GPR EDX = X86Register.EDX;
                os.writePUSH(X86Register.EBX);
                os.writePUSH(X86Register.ECX);
                os.writePUSH(X86Register.ESI);
                os.writeMOV(BITS32, v2_lsb, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, v2_msb, X86Register.EBP, disp3);
                os.writeMOV(BITS32, v1_lsb, X86Register.EBP, disp2lsb);
                os.writeMOV(BITS32, v1_msb, X86Register.EBP, disp2);
                os.writeMOV(INTSIZE, EAX, v1_msb); // hi2
                os.writeOR(EAX, v2_msb); // hi1 | hi2
                os.writeJCC(tmp1, X86Constants.JNZ);
                os.writeMOV(INTSIZE, EAX, v1_lsb); // lo2
                os.writeMUL_EAX(v2_lsb); // lo1*lo2
                os.writeJMP(tmp2);
                os.setObjectRef(tmp1);
                os.writeMOV(INTSIZE, EAX, v1_lsb); // lo2
                os.writeMUL_EAX(v2_msb); // hi1*lo2
                os.writeMOV(INTSIZE, v2_msb, EAX);
                os.writeMOV(INTSIZE, EAX, v1_msb); // hi2
                os.writeMUL_EAX(v2_lsb); // hi2*lo1
                os.writeADD(v2_msb, EAX); // hi2*lo1 + hi1*lo2
                os.writeMOV(INTSIZE, EAX, v1_lsb); // lo2
                os.writeMUL_EAX(v2_lsb); // lo1*lo2
                os.writeADD(EDX, v2_msb); // hi2*lo1 + hi1*lo2 + hi(lo1*lo2)
                os.setObjectRef(tmp2);
                // Reload the statics table, since EDI was destroyed above.
                stackFrame.getHelper().writeLoadSTATICS(curInstrLabel, "lmul", false);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, EAX);
                os.writeMOV(BITS32, X86Register.EBP, disp1, EDX);
                os.writePOP(X86Register.ESI);
                os.writePOP(X86Register.ECX);
                os.writePOP(X86Register.EBX);
                break;
            }
            case LREM: {
                // ANCHOR-L2-080: 64-bit remainder via the shared Java helper
                // (same one L1A calls). No preserve, same as LDIV (L2-235).
                writeParameters(quad);
                callJavaMethod(stackFrame.getEntryPoints().getLremMethod());
                os.writeMOV(BITS32, X86Register.EBP, disp1 - stackFrame.getHelper().SLOTSIZE,
                    X86Register.EAX);
                os.writeMOV(BITS32, X86Register.EBP, disp1, X86Register.EDX);
                break;
            }
            case LSHL:
            case LSHR:
            case LUSHR: {
                // ANCHOR-L2-061 (CG-3): 64-bit shifts; the count is a spilled int.
                int opLo = disp2 - stackFrame.getHelper().SLOTSIZE;
                int resLo = disp1 - stackFrame.getHelper().SLOTSIZE;
                os.writePUSH(X86Register.ECX);
                os.writeMOV(BITS32, X86Register.ECX, X86Register.EBP, disp3);
                writeLongShift(quad, operation, resLo, disp1, opLo, disp2);
                os.writePOP(X86Register.ECX);
                break;
            }
            case LSUB:
                int disp3lsb = disp3 - stackFrame.getHelper().SLOTSIZE;
                int disp3msb = disp3;
                int disp2lsb = disp2 - stackFrame.getHelper().SLOTSIZE;
                int disp2msb = disp2;
                // ANCHOR-L2-007: result halves go to disp1 (were disp2).
                int disp1lsb = disp1 - stackFrame.getHelper().SLOTSIZE;
                int disp1msb = disp1;
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2lsb);
                os.writeSUB(SR1, X86Register.EBP, disp3lsb);
                os.writeMOV(BITS32, X86Register.EBP, disp1lsb, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, disp2msb);
                os.writeSBB(SR1, X86Register.EBP, disp3msb);
                os.writeMOV(BITS32, X86Register.EBP, disp1msb, SR1);
                break;
            default:
                throw new IllegalArgumentException("Unknown operation: " + operation);
        }
    }

    /**
     * Emit a 64-bit shift with the count in ECX. Masks the count to 6 bits
     * (JVM semantics) and routes counts &gt;= 32 through a second path.
     * Value halves use the spill convention ([disp-SLOTSIZE] = LSB,
     * ANCHOR-L2-007). Clobbers SR1 and EDX (saved/restored); ECX preserved.
     * (ANCHOR-L2-061, CG-3)
     *
     * @param quad      the shift quad (address labels)
     * @param operation LSHL, LSHR or LUSHR
     * @param resLo     LSB displacement of the result
     * @param resHi     MSB displacement of the result (disp)
     * @param opLo      LSB displacement of the value
     * @param opHi      MSB displacement of the value (disp)
     */
    private void writeLongShift(BinaryQuad<T> quad, BinaryOperation operation,
                                int resLo, int resHi, int opLo, int opHi) {
        writeLongShift(getInstrLabel(quad.getAddress()), operation, resLo, resHi, opLo, opHi);
    }

    /**
     * Emit a 64-bit shift with the count in ECX. Masks the count to 6 bits
     * (JVM semantics) and routes counts &gt;= 32 through a second path.
     * Value halves use the spill convention ([disp-SLOTSIZE] = LSB,
     * ANCHOR-L2-007). Clobbers SR1 and EDX (saved/restored); ECX preserved.
     * (ANCHOR-L2-061, CG-3)
     *
     * @param baseLabel base for the internal labels (address label where the
     *                  quad address is known, {@link #anonLabel} otherwise)
     * @param operation LSHL, LSHR or LUSHR
     * @param resLo     LSB displacement of the result
     * @param resHi     MSB displacement of the result (disp)
     * @param opLo      LSB displacement of the value
     * @param opHi      MSB displacement of the value (disp)
     */
    private void writeLongShift(Label baseLabel, BinaryOperation operation,
                                int resLo, int resHi, int opLo, int opHi) {
        final Label curLabel = baseLabel;
        final Label bigLabel = new Label(curLabel + "shbig");
        final Label endLabel = new Label(curLabel + "shend");
        os.writeAND(X86Register.ECX, 0x3F);
        os.writeCMP_Const(X86Register.ECX, 32);
        os.writeJCC(bigLabel, X86Constants.JAE);
        os.writePUSH(X86Register.EDX);
        if (operation == BinaryOperation.LSHL) {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opLo);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, opHi);
            os.writeSHLD_CL(X86Register.EDX, SR1);
            os.writeSAL_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resLo, SR1);
            os.writeMOV(BITS32, X86Register.EBP, resHi, X86Register.EDX);
        } else if (operation == BinaryOperation.LSHR) {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opHi);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, opLo);
            os.writeSHRD_CL(X86Register.EDX, SR1);
            os.writeSAR_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resHi, SR1);
            os.writeMOV(BITS32, X86Register.EBP, resLo, X86Register.EDX);
        } else {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opHi);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, opLo);
            os.writeSHRD_CL(X86Register.EDX, SR1);
            os.writeSHR_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resHi, SR1);
            os.writeMOV(BITS32, X86Register.EBP, resLo, X86Register.EDX);
        }
        os.writePOP(X86Register.EDX);
        os.writeJMP(endLabel);
        os.setObjectRef(bigLabel);
        os.writeSUB(X86Register.ECX, 32);
        if (operation == BinaryOperation.LSHL) {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opLo);
            os.writeSAL_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resHi, SR1);
            os.writeMOV_Const(BITS32, X86Register.EBP, resLo, 0);
        } else if (operation == BinaryOperation.LSHR) {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opHi);
            os.writeMOV(BITS32, X86Register.EDX, SR1);
            os.writeSAR(X86Register.EDX, 31);
            os.writeSAR_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resHi, X86Register.EDX);
            os.writeMOV(BITS32, X86Register.EBP, resLo, SR1);
        } else {
            os.writeMOV(BITS32, SR1, X86Register.EBP, opHi);
            os.writeSHR_CL(SR1);
            os.writeMOV(BITS32, X86Register.EBP, resLo, SR1);
            os.writeMOV_Const(BITS32, X86Register.EBP, resHi, 0);
        }
        os.setObjectRef(endLabel);
    }

    /** ******** BRANCHES ************************************** */

    public void generateCodeFor(ConditionalBranchQuad<T> quad, BranchCondition condition, Object reg) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeTEST((GPR) reg, (GPR) reg);
        generateJumpForUnaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, BranchCondition condition, int disp) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeCMP_Const(BITS32, X86Register.EBP, disp, 0);
        generateJumpForUnaryCondition(quad, condition);
    }

    private void generateJumpForUnaryCondition(ConditionalBranchQuad<T> quad, BranchCondition condition) {
        switch (condition) {
            case IFEQ:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JE);
                break;

            case IFNE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JNE);
                break;

            case IFGT:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JG);
                break;

            case IFGE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JGE);
                break;

            case IFLT:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JL);
                break;

            case IFLE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JLE);
                break;

            case IFNULL:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JE);
                break;

            case IFNONNULL:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JNE);
                break;

            default:
                throw new IllegalArgumentException("Unknown condition " + condition);
        }
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, BranchCondition condition, Constant<T> cons) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeMOV_Const(SR1, ((IntConstant) cons).getValue());
        os.writeCMP_Const(SR1, 0);
        generateJumpForUnaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Constant<T> c1, BranchCondition condition,
                                Constant<T> c2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeMOV_Const(SR1, ((IntConstant) c1).getValue());
        os.writeCMP_Const(SR1, ((IntConstant) c2).getValue());
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Constant<T> c1, BranchCondition condition, int disp2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeMOV_Const(SR1, ((IntConstant) c1).getValue());
        os.writeCMP(SR1, X86Register.EBP, disp2);
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Constant<T> c1, BranchCondition condition, Object reg2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeMOV_Const(SR1, ((IntConstant) c1).getValue());
        os.writeCMP(SR1, (GPR) reg2);
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, int disp1, BranchCondition condition, Constant<T> c2) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-158: back-edge safepoint (M1). The three sibling
        // overloads that skipped yieldPoint left loops whose exit test
        // lands in this mode with no poll on the back edge --
        // thread-switch/GC starvation (B52 hang class; census witness
        // HeapHelperImpl#setFinalized).
        yieldPoint(quad);
        os.writeCMP_Const(BITS32, X86Register.EBP, disp1, ((IntConstant<T>) c2).getValue());
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, int disp1, BranchCondition condition, int disp2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP, disp1);
        os.writeCMP(SR1, X86Register.EBP, disp2);
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, int disp1, BranchCondition condition, Object reg2) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-158: back-edge safepoint (M1), see above.
        yieldPoint(quad);
        os.writeCMP(X86Register.EBP, disp1, (GPR) reg2);
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Object reg1, BranchCondition condition, Constant<T> c2) {
        checkLabel(quad.getAddress());
        // ANCHOR-L2-158: back-edge safepoint (M1), see above.
        yieldPoint(quad);
        os.writeCMP_Const((GPR) reg1, ((IntConstant<T>) c2).getValue());
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Object reg1, BranchCondition condition, int disp2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeCMP((GPR) reg1, X86Register.EBP, disp2);
        generateJumpForBinaryCondition(quad, condition);
    }

    public void generateCodeFor(ConditionalBranchQuad<T> quad, Object reg1, BranchCondition condition, Object reg2) {
        checkLabel(quad.getAddress());
        yieldPoint(quad);
        os.writeCMP((GPR) reg1, (GPR) reg2);
        generateJumpForBinaryCondition(quad, condition);
    }

    private void generateJumpForBinaryCondition(ConditionalBranchQuad<T> quad, BranchCondition condition) {
        switch (condition) {
            case IF_ICMPEQ:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JE);
                break;

            case IF_ICMPNE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JNE);
                break;

            case IF_ICMPGT:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JG);
                break;

            case IF_ICMPGE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JGE);
                break;

            case IF_ICMPLT:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JL);
                break;

            case IF_ICMPLE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JLE);
                break;

            case IF_ACMPEQ:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JE);
                break;

            case IF_ACMPNE:
                os.writeJCC(getInstrLabel(quad.getTargetAddress()), X86Constants.JNE);
                break;

            default:
                throw new IllegalArgumentException("Unknown condition " + condition);
        }
    }

    /**
     * Value-producing comparison (M1 comparisons): {@code lhs = (op1 cond
     * op2) ? 1 : 0}. SR1 (EAX, never allocated -- see X86RegisterPool) is
     * scratch; MOV preserves flags so the cmp->setcc chain is intact, and
     * the lhs is written only after the flags are consumed (alias-safe).
     */
    public void generateCodeFor(CmpAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        // op1 -> SR1.
        Operand<T> op1 = quad.getOperand1();
        if (op1.getAddressingMode() == CONSTANT) {
            if (!(op1 instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int cmp operand: " + op1);
            }
            os.writeMOV_Const((GPR) SR1, ((IntConstant<T>) op1).getValue());
        } else if (op1.getAddressingMode() == REGISTER) {
            T r1 = ((RegisterLocation<T>) ((Variable<T>) op1).getLocation()).getRegister();
            os.writeMOV(X86Constants.BITS32, (GPR) SR1, (GPR) r1);
        } else if (op1.getAddressingMode() == STACK) {
            int d1 = ((StackLocation<T>) ((Variable<T>) op1).getLocation()).getDisplacement();
            os.writeMOV(X86Constants.BITS32, (GPR) SR1, X86Register.EBP, d1);
        } else {
            throw new IllegalArgumentException("Bad cmp op1: " + op1);
        }
        // cmp SR1, op2.
        Operand<T> op2 = quad.getOperand2();
        if (op2.getAddressingMode() == CONSTANT) {
            if (!(op2 instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int cmp operand: " + op2);
            }
            os.writeCMP_Const((GPR) SR1, ((IntConstant<T>) op2).getValue());
        } else if (op2.getAddressingMode() == REGISTER) {
            T r2 = ((RegisterLocation<T>) ((Variable<T>) op2).getLocation()).getRegister();
            os.writeCMP((GPR) SR1, (GPR) r2);
        } else if (op2.getAddressingMode() == STACK) {
            int d2 = ((StackLocation<T>) ((Variable<T>) op2).getLocation()).getDisplacement();
            os.writeCMP((GPR) SR1, X86Register.EBP, d2);
        } else {
            throw new IllegalArgumentException("Bad cmp op2: " + op2);
        }
        // SR1 = condition ? 1 : 0 (MOV keeps flags; SETCC masks JCC codes).
        os.writeMOV_Const((GPR) SR1, 0);
        os.writeSETCC((GPR) SR1, cmpConditionToCC(quad.getCondition()));
        // lhs = SR1.
        Variable<T> lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            T lr = ((RegisterLocation<T>) lhs.getLocation()).getRegister();
            os.writeMOV(X86Constants.BITS32, (GPR) lr, (GPR) SR1);
        } else if (lhs.getAddressingMode() == STACK) {
            int ld = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            os.writeMOV(X86Constants.BITS32, X86Register.EBP, ld, (GPR) SR1);
        } else {
            throw new IllegalArgumentException("Bad cmp lhs: " + lhs);
        }
    }

    /**
     * BranchCondition to SETCC code. Mirrors L1b's methodToCC quirk exactly:
     * plain LT/LE/GT/GE are UNSIGNED, S-prefixed are signed
     * (BaseX86MagicHelper.methodToCC).
     */
    private int cmpConditionToCC(BranchCondition condition) {
        switch (condition) {
            case IF_ICMPEQ:
            case IF_ACMPEQ:
                return X86Constants.JE;
            case IF_ICMPNE:
            case IF_ACMPNE:
                return X86Constants.JNE;
            case IF_ICMPLT:
                return X86Constants.JL;
            case IF_ICMPLE:
                return X86Constants.JLE;
            case IF_ICMPGT:
                return X86Constants.JG;
            case IF_ICMPGE:
                return X86Constants.JGE;
            case IF_ICMPULT:
                return X86Constants.JB;
            case IF_ICMPULE:
                return X86Constants.JBE;
            case IF_ICMPUGT:
                return X86Constants.JA;
            case IF_ICMPUGE:
                return X86Constants.JAE;
            default:
                throw new IllegalArgumentException("Unknown cmp condition " + condition);
        }
    }

    /**
     * Raw-memory load (M2): effaddr (EAX) then one width-specific move.
     * EAX/EDX are unpooled scratch (see X86RegisterPool); the lhs is
     * written only after the address is consumed (alias-safe).
     */
    public void generateCodeFor(MemLoadAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        loadEffectiveAddress((GPR) SR1, quad.getAddr(), quad.getOfs());
        final int kind = quad.getKind();
        Variable<T> lhs = quad.getLHS();
        final GPR dst;
        final boolean dstIsScratch;
        if (lhs.getAddressingMode() == REGISTER) {
            dst = (GPR) ((RegisterLocation<T>) lhs.getLocation()).getRegister();
            dstIsScratch = false;
        } else if (lhs.getAddressingMode() == STACK) {
            dst = (GPR) SR1;
            dstIsScratch = true;
        } else {
            throw new IllegalArgumentException("Bad memload lhs: " + lhs);
        }
        if (kind == Operand.BYTE) {
            os.writeMOVSX(dst, X86Register.EAX, 0, BYTESIZE);
        } else if (kind == Operand.SHORT) {
            os.writeMOVSX(dst, X86Register.EAX, 0, WORDSIZE);
        } else if (kind == Operand.CHAR) {
            os.writeMOVZX(dst, X86Register.EAX, 0, WORDSIZE);
        } else if (kind == Operand.LONG || kind == Operand.DOUBLE) {
            if (!dstIsScratch) {
                throw new IllegalArgumentException("Wide memload to register");
            }
            if (lhs.getAddressingMode() != STACK) {
                throw new IllegalArgumentException("Bad wide memload lhs: " + lhs);
            }
            int disp = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            int lo = disp - stackFrame.getHelper().SLOTSIZE;
            // ANCHOR-L2-082 high-base: low half at disp-4, high at disp.
            os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX, 0);
            os.writeMOV(X86Constants.BITS32, X86Register.EBP, lo, X86Register.EDX);
            os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EAX, 4);
            os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, X86Register.EDX);
            return;
        } else {
            // INT/FLOAT/REFERENCE: one word, raw bits.
            os.writeMOV(X86Constants.BITS32, dst, X86Register.EAX, 0);
        }
        if (dstIsScratch) {
            int disp = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, dst);
        }
    }

    /**
     * Raw-memory store (M2): effaddr (EAX), value (EDX), one width store.
     */
    public void generateCodeFor(MemStoreQuad<T> quad) {
        checkLabel(quad.getAddress());
        loadEffectiveAddress((GPR) SR1, quad.getAddr(), quad.getOfs());
        final int kind = quad.getKind();
        Operand<T> value = quad.getValue();
        if (kind == Operand.LONG || kind == Operand.DOUBLE) {
            if (value.getAddressingMode() == CONSTANT) {
                long v;
                if (value instanceof LongConstant) {
                    v = ((LongConstant<T>) value).getValue();
                } else if (value instanceof DoubleConstant) {
                    v = Double.doubleToRawLongBits(((DoubleConstant<T>) value).getValue());
                } else {
                    throw new IllegalArgumentException("Bad wide memstore const: " + value);
                }
                os.writeMOV_Const(X86Constants.BITS32, X86Register.EAX, 0,
                    (int) (v & 0xFFFFFFFFL));
                os.writeMOV_Const(X86Constants.BITS32, X86Register.EAX, 4,
                    (int) ((v >>> 32) & 0xFFFFFFFFL));
                return;
            }
            if (value.getAddressingMode() != STACK) {
                throw new IllegalArgumentException("Wide memstore value from register");
            }
            int vdisp = ((StackLocation<T>) ((Variable<T>) value).getLocation()).getDisplacement();
            int vlo = vdisp - stackFrame.getHelper().SLOTSIZE;
            os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EBP, vlo);
            os.writeMOV(X86Constants.BITS32, X86Register.EAX, 0, X86Register.EDX);
            os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EBP, vdisp);
            os.writeMOV(X86Constants.BITS32, X86Register.EAX, 4, X86Register.EDX);
            return;
        }
        moveWordToReg(X86Register.EDX, value);
        if (kind == Operand.BYTE) {
            // EDX is low-byte-capable (cf. ANCHOR-L2-084).
            os.writeMOV(X86Constants.BITS8, X86Register.EAX, 0, X86Register.EDX);
        } else if (kind == Operand.SHORT || kind == Operand.CHAR) {
            os.writeMOV(X86Constants.BITS16, X86Register.EAX, 0, X86Register.EDX);
        } else {
            // INT/FLOAT/REFERENCE: one word, raw bits.
            os.writeMOV(X86Constants.BITS32, X86Register.EAX, 0, X86Register.EDX);
        }
    }

    /**
     * Effective address to a scratch register: mov addr, then fold the
     * offset (LEA for register offsets, ADD for immediates; L1b LEA parity).
     * The offset temp is always EDX, so callers must not hold anything live
     * in EDX across this call.
     */
    private void loadEffectiveAddress(GPR dst, Operand<T> addr, Operand<T> ofs) {
        // EDX is the historical scratch and is correct for the array-store
        // callers, whose destination is SR1.
        loadEffectiveAddress(dst, addr, ofs, X86Register.EDX);
    }

    /**
     * ANCHOR-L2-182: {@code tmp} is a register the caller guarantees is free,
     * used to materialise a STACK offset before the LEA. It used to be hardcoded
     * to EDX with a "collides with dst" refusal, which made the CAS arm -- whose
     * destination IS EDX -- unable to compile a legal four-operand magic CAS
     * (`Address.attempt(int,int,Offset)`, BaseMagicHelper ATTEMPTINT_OFS) at all:
     * it threw "Offset temp collides with dst". Reproducer:
     * Probes#casOfs_iio, whose register pressure puts the Offset in a frame
     * slot. The CAS arm pushes ECX before computing the address and pops it
     * after, so ECX is exactly the free register to pass.
     */
    private void loadEffectiveAddress(GPR dst, Operand<T> addr, Operand<T> ofs,
                                      GPR tmp) {
        moveWordToReg(dst, addr);
        if (ofs == null) {
            return;
        }
        if (ofs.getAddressingMode() == REGISTER) {
            GPR or_ = (GPR) ((RegisterLocation<T>) ((Variable<T>) ofs).getLocation()).getRegister();
            os.writeLEA(dst, dst, or_, 1, 0);
        } else if (ofs.getAddressingMode() == STACK) {
            int d = ((StackLocation<T>) ((Variable<T>) ofs).getLocation()).getDisplacement();
            if (dst == tmp) {
                throw new IllegalArgumentException("Offset temp collides with dst");
            }
            os.writeMOV(X86Constants.BITS32, tmp, X86Register.EBP, d);
            os.writeLEA(dst, dst, tmp, 1, 0);
        } else if (ofs.getAddressingMode() == CONSTANT) {
            if (!(ofs instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int mem offset: " + ofs);
            }
            os.writeADD(dst, ((IntConstant<T>) ofs).getValue());
        } else {
            throw new IllegalArgumentException("Bad mem offset: " + ofs);
        }
    }

    /**
     * Multi-step VmMagic facades (M3): one scratch sequence per kind
     * (EAX/EDX, both unpooled). Field/table offsets come from the live
     * EntryPoints (same source L1b uses); slot arithmetic is CODE32.
     */
    public void generateCodeFor(MagicOpAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        final int kind = quad.getKind();
        final Operand<T>[] refs = quad.getReferencedOps();
        Variable<T> lhs = quad.getLHS();
        switch (kind) {
            case MagicOpAssignQuad.FRAME_EBP: {
                os.writeMOV(X86Constants.BITS32, (GPR) SR1, X86Register.EBP);
                storeRegToLhs((GPR) SR1, lhs);
                break;
            }
            case MagicOpAssignQuad.SEG_PROCESSOR: {
                int off = stackFrame.getEntryPoints().getVmProcessorMeField().getOffset();
                os.writePrefix(X86Constants.FS_PREFIX);
                os.writeMOV((GPR) SR1, off);
                storeRegToLhs((GPR) SR1, lhs);
                break;
            }
            case MagicOpAssignQuad.SEG_SHARED_STATICS:
            case MagicOpAssignQuad.SEG_ISOLATED_STATICS: {
                final boolean shared = (kind == MagicOpAssignQuad.SEG_SHARED_STATICS);
                int tableOff = shared
                    ? stackFrame.getEntryPoints().getVmProcessorSharedStaticsTable().getOffset()
                    : stackFrame.getEntryPoints().getVmProcessorIsolatedStaticsTable().getOffset();
                os.writePrefix(X86Constants.FS_PREFIX);
                os.writeMOV((GPR) SR1, tableOff);
                Operand<T> idx = refs[0];
                final int dataOff = VmArray.DATA_OFFSET * 4;
                if (idx.getAddressingMode() == CONSTANT) {
                    if (!(idx instanceof IntConstant)) {
                        throw new IllegalArgumentException("Non-int statics index: " + idx);
                    }
                    os.writeADD((GPR) SR1,
                        ((IntConstant<T>) idx).getValue() * 4 + dataOff);
                } else if (idx.getAddressingMode() == REGISTER) {
                    // ANCHOR-L2-183: the index already lives in a register, so use
                    // it directly -- no move, and EDX is left alone. The old code
                    // needlessly copied it into EDX here and then used EDX as the
                    // LEA index, which is what made SR1 == EDX silently compute
                    // idx*4 + idx + dataOff instead of idx*4 + dataOff.
                    GPR or_ = (GPR) ((RegisterLocation<T>) ((Variable<T>) idx)
                        .getLocation()).getRegister();
                    os.writeLEA((GPR) SR1, (GPR) SR1, or_, 4, dataOff);
                } else {
                    // The index is in memory, so it needs a register. Pick one
                    // that is not the LEA base: if SR1 were EDX, EDX as both
                    // base and index yields a silently wrong address. ECX is
                    // pushed first so that it is provably free, and popped right
                    // after the LEA -- the LEA result is in SR1 and the store
                    // below touches only SR1 and the destination, so the restore
                    // cannot disturb it. This costs two instructions in the
                    // SR1 == EDX case only, which no measured allocation produces.
                    GPR idxReg = ((GPR) SR1 == X86Register.EDX) ? X86Register.ECX
                        : X86Register.EDX;
                    if (idxReg == X86Register.ECX) {
                        os.writePUSH(X86Register.ECX);
                    }
                    moveWordToReg(idxReg, idx);
                    os.writeLEA((GPR) SR1, (GPR) SR1, idxReg, 4, dataOff);
                    if (idxReg == X86Register.ECX) {
                        os.writePOP(X86Register.ECX);
                    }
                }
                storeRegToLhs((GPR) SR1, lhs);
                break;
            }
            case MagicOpAssignQuad.OBJ_TYPE: {
                moveWordToReg((GPR) SR1, refs[0]);
                os.writeMOV(X86Constants.BITS32, (GPR) SR1, (GPR) SR1,
                    ObjectLayout.TIB_SLOT * 4);
                os.writeMOV(X86Constants.BITS32, X86Register.EDX, (GPR) SR1,
                    (TIBLayout.VMTYPE_INDEX + VmArray.DATA_OFFSET) * 4);
                storeRegToLhs(X86Register.EDX, lhs);
                break;
            }
            case MagicOpAssignQuad.OBJ_COLOR:
            case MagicOpAssignQuad.OBJ_FINALIZED: {
                final int mask = (kind == MagicOpAssignQuad.OBJ_COLOR)
                    ? ObjectFlags.GC_COLOUR_MASK : ObjectFlags.STATUS_FINALIZED;
                moveWordToReg((GPR) SR1, refs[0]);
                os.writeMOV(X86Constants.BITS32, X86Register.EDX, (GPR) SR1,
                    ObjectLayout.FLAGS_SLOT * 4);
                os.writeAND(X86Register.EDX, mask);
                storeRegToLhs(X86Register.EDX, lhs);
                break;
            }
            case MagicOpAssignQuad.TIMESTAMP: {
                if (lhs.getAddressingMode() != STACK) {
                    throw new IllegalArgumentException("Timestamp to register");
                }
                int disp = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
                int lo = disp - stackFrame.getHelper().SLOTSIZE;
                os.writeRDTSC();
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lo, X86Register.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, X86Register.EDX);
                break;
            }
            case MagicOpAssignQuad.TO_LONG: {
                // Zero-extend one word to a wide home (L1b TOLONG parity:
                // low = word, high = 0).
                if (lhs.getAddressingMode() != STACK) {
                    throw new IllegalArgumentException("Wide toLong to register");
                }
                int disp = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
                int lo = disp - stackFrame.getHelper().SLOTSIZE;
                moveWordToReg((GPR) SR1, refs[0]);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, lo, (GPR) SR1);
                os.writeMOV_Const(X86Register.EDX, 0);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, X86Register.EDX);
                break;
            }
            case MagicOpAssignQuad.FROM_LONG: {
                // Truncate a wide home to its low half (L1b FROMLONG parity).
                Operand<T> src = refs[0];
                if (src instanceof LongConstant) {
                    // Constant long (VmX86Architecture64#getEnd/#getStart
                    // AVAILABLE_END/START): fold to the low half immediate.
                    os.writeMOV_Const((GPR) SR1, (int) ((LongConstant<T>) src).getValue());
                    storeRegToLhs((GPR) SR1, lhs);
                    break;
                }
                if (src.getAddressingMode() != STACK) {
                    throw new IllegalArgumentException("fromLong of register long");
                }
                int d = ((StackLocation<T>) ((Variable<T>) src).getLocation()).getDisplacement();
                os.writeMOV(X86Constants.BITS32, (GPR) SR1, X86Register.EBP,
                    d - stackFrame.getHelper().SLOTSIZE);
                storeRegToLhs((GPR) SR1, lhs);
                break;
            }
            case MagicOpAssignQuad.CAS: {
                // attempt(old, new[, ofs]): LOCK CMPXCHG. The new value is
                // staged through the stack (push/pop) so aliasing between
                // old/new/addr homes cannot corrupt the sequence; ECX is
                // pooled so it is push/pop-protected like array stores.
                Operand<T> addr;
                Operand<T> ofs;
                Operand<T> oldW;
                Operand<T> newW;
                if (refs.length == 3) {
                    addr = refs[0];
                    ofs = null;
                    oldW = refs[1];
                    newW = refs[2];
                } else if (refs.length == 4) {
                    addr = refs[0];
                    oldW = refs[1];
                    newW = refs[2];
                    ofs = refs[3];
                } else {
                    throw new IllegalArgumentException("Bad CAS arity " + refs.length);
                }
                os.writePUSH(X86Register.ECX);
                pushWord(newW);
                moveWordToReg(X86Register.EAX, oldW);
                // ANCHOR-L2-182: ECX was pushed at the top of this arm and is
                // popped just below, so it is free here and is the scratch the
                // STACK-offset case needs (EDX is this arm's destination).
                loadEffectiveAddress(X86Register.EDX, addr, ofs, X86Register.ECX);
                os.writePOP(X86Register.ECX);
                os.writeCMPXCHG_EAX(X86Register.EDX, 0, X86Register.ECX, true);
                os.writeMOV_Const(X86Register.EDX, 0);
                os.writeSETCC(X86Register.EDX, X86Constants.JZ);
                // ANCHOR-L2-116: restore ECX BEFORE publishing the result:
                // the result home may itself be ECX (monitorExit's attempt
                // landed there) and the restore would clobber it, making a
                // successful CAS report failure (boot hung in monitorExit's
                // "Lock not owned by us" on the second loop pass).
                os.writePOP(X86Register.ECX);
                storeRegToLhs(X86Register.EDX, lhs);
                break;
            }
            default:
                throw new IllegalArgumentException("Unknown magic op " + kind);
        }
    }

    /**
     * Locked read-modify-write (M4 atomics): LOCK op [effaddr] = value.
     */
    public void generateCodeFor(AtomicStoreQuad<T> quad) {
        checkLabel(quad.getAddress());
        loadEffectiveAddress(X86Register.EDX, quad.getAddr(), null);
        Operand<T> value = quad.getValue();
        os.writePUSH(X86Register.ECX);
        moveWordToReg(X86Register.ECX, value);
        os.writePrefix(X86Constants.LOCK_PREFIX);
        os.writeArithOp(quad.getOperation(), X86Register.EDX, 0, X86Register.ECX);
        os.writePOP(X86Register.ECX);
    }

    /**
     * Push one word (register/stack/int-constant) on the machine stack.
     */
    private void pushWord(Operand<T> src) {
        if (src.getAddressingMode() == REGISTER) {
            GPR r = (GPR) ((RegisterLocation<T>) ((Variable<T>) src).getLocation()).getRegister();
            os.writePUSH(r);
        } else if (src.getAddressingMode() == STACK) {
            int d = ((StackLocation<T>) ((Variable<T>) src).getLocation()).getDisplacement();
            os.writePUSH(X86Register.EBP, d);
        } else if (src.getAddressingMode() == CONSTANT) {
            if (!(src instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int push operand: " + src);
            }
            os.writePUSH(((IntConstant<T>) src).getValue());
        } else {
            throw new IllegalArgumentException("Bad push operand: " + src);
        }
    }

    /**
     * Store a scratch register to an assign home (register or stack).
     */
    private void storeRegToLhs(GPR src, Variable<T> lhs) {
        if (lhs.getAddressingMode() == REGISTER) {
            GPR lr = (GPR) ((RegisterLocation<T>) lhs.getLocation()).getRegister();
            if (lr != src) {
                os.writeMOV(X86Constants.BITS32, lr, src);
            }
        } else if (lhs.getAddressingMode() == STACK) {
            int d = ((StackLocation<T>) lhs.getLocation()).getDisplacement();
            os.writeMOV(X86Constants.BITS32, X86Register.EBP, d, src);
        } else {
            throw new IllegalArgumentException("Bad magicop lhs: " + lhs);
        }
    }

    /**
     * One word (register/stack/int-constant) to a register.
     */
    private void moveWordToReg(GPR dst, Operand<T> src) {
        if (src.getAddressingMode() == REGISTER) {
            GPR r = (GPR) ((RegisterLocation<T>) ((Variable<T>) src).getLocation()).getRegister();
            if (r != dst) {
                os.writeMOV(X86Constants.BITS32, dst, r);
            }
        } else if (src.getAddressingMode() == STACK) {
            int d = ((StackLocation<T>) ((Variable<T>) src).getLocation()).getDisplacement();
            os.writeMOV(X86Constants.BITS32, dst, X86Register.EBP, d);
        } else if (src.getAddressingMode() == CONSTANT) {
            if (!(src instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-int mem operand: " + src);
            }
            os.writeMOV_Const(dst, ((IntConstant<T>) src).getValue());
        } else {
            throw new IllegalArgumentException("Bad mem operand: " + src);
        }
    }

    public void endMethod() {
        // ANCHOR-L2-121: reserve frame space for spill homes. Spill slots
        // live above all JVM slots (see setSpilledVariables); the prolog
        // must push enough zeros to cover them or the homes land in the
        // unreserved outgoing-args area. JVM local/arg mapping is untouched
        // (indices below getNoLocals map exactly as before); the footer
        // still returns argSlotCount slots; handler clearing just covers
        // more zeros.
        int maxLocals = currentMethod.getBytecode().getNoLocals();
        if (spilledVariables != null) {
            for (int i = 0; i < spilledVariables.length; i += 1) {
                int type = ((Variable) spilledVariables[i]).getType();
                maxLocals += (type == Operand.LONG || type == Operand.DOUBLE) ? 2 : 1;
            }
        }
        stackFrame.emitTrailer(typeSizeInfo, maxLocals);
    }

    public synchronized void startMethod(VmMethod method) {

//        this.maxLocals = method.getBytecode().getNoLocals();
//        this.loader = method.getDeclaringClass().getLoader();
////        helper.reset();
////        helper.setMethod(method);
//        // this.startOffset = os.getLength();
//
//        this.startOffset = stackFrame.emitHeader();
    }

    private org.jnode.vm.compiler.ir.IRControlFlowGraph cfg;
    private java.util.HashMap lay;

    /**
     * ANCHOR-L2-158: hand the generator the CFG (and a block layout
     * index) so the safepoint test can be structural. Set by
     * {@code X86Level2Compiler.generateCode} before emission.
     */
    public void setCFG(org.jnode.vm.compiler.ir.IRControlFlowGraph c) {
        cfg = c;
        lay = new java.util.HashMap();
        int i = 0;
        for (Object bo : (Iterable<?>) c) {
            lay.put(bo, Integer.valueOf(i++));
        }
        domsets.clear();
        domsets.putAll(computeDominators(c));
    }

    /**
     * ANCHOR-L2-XP2: dominator sets for the CFG's blocks, computed by the
     * classic iterative dataflow in CFG linear order (the builder emits
     * blocks in RPO; non-recursive, boot-time once per method compile).
     * Query shape: backedge = branch target DOMINATES the branch's own
     * block -- the reaches() form additionally fired for forward targets
     * that merely participate in a later cycle (Sieve loop-head
     * conditionals qb_4/qb_12/qb_19 and the short-circuit qb_14 got a YP
     * every iteration), doubling the per-iteration YP cadence vs L1A's
     * backedge-only rule while covering nothing new: probes measured L2 at
     * 0.83-0.91x per loop despite a better static instruction budget.
     */
    @SuppressWarnings("unchecked")
    private final java.util.HashMap domsets = new java.util.HashMap();

    private java.util.HashMap computeDominators(
        org.jnode.vm.compiler.ir.IRControlFlowGraph c) {
        final java.util.ArrayList blocks = new java.util.ArrayList();
        for (Object bo : (Iterable<?>) c) {
            blocks.add(bo);
        }
        final int n = blocks.size();
        return computeDominatorsBody(c, blocks, n);
    }

    /**
     * ANCHOR-L2-XP2B: dominator sets live in a flat {@code long[]} word
     * matrix (block i's words at rows[i*w .. ]). No classpath utility
     * classes are touched from the compiler's own compile frame: every
     * stub-bound call from here re-enters recompileMethod while this
     * compile is still on the stack and the stub/call graph can cycle.
     * Query shape unchanged: backedge = branch's target block dominates
     * the branch's own block.
     */
    @SuppressWarnings("unchecked")
    private java.util.HashMap computeDominatorsBody(
        org.jnode.vm.compiler.ir.IRControlFlowGraph c,
        java.util.ArrayList blocks, int n) {
        final java.util.HashMap pairs = new java.util.HashMap();
        if (n == 0) {
            return pairs;
        }
        final java.util.HashMap idxOf = new java.util.HashMap();
        for (int i = 0; i < n; i++) {
            idxOf.put(blocks.get(i), Integer.valueOf(i));
        }
        final int w = (n + 63) >> 6;
        final long[] domWords = new long[n * w];
        // init: entry = {entry}, every other block = full set 0..n-1
        domWords[0] = 1L;
        for (int i = 1; i < n; i++) {
            final int base = i * w;
            for (int k = 0; k < w; k++) {
                domWords[base + k] = -1L;
            }
            // clear bits >= n in the last partial word
            if ((n & 63) != 0) {
                domWords[base + w - 1] &= ~(0xFFFFFFFFFFFFFFFFL
                    << (n & 63));
            }
            domWords[base] |= 1L << i;
        }
        final long[] tmp = new long[w];
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 1; i < n; i++) {
                final org.jnode.vm.compiler.ir.IRBasicBlock b =
                    (org.jnode.vm.compiler.ir.IRBasicBlock) blocks.get(i);
                boolean any = false;
                for (int k = 0; k < w; k++) {
                    tmp[k] = -1L;
                }
                for (Object po : (Iterable<?>) b.getPredecessors()) {
                    final Integer pi = (Integer) idxOf.get(po);
                    if (pi == null) {
                        continue;
                    }
                    any = true;
                    final int pBase = pi.intValue() * w;
                    for (int k = 0; k < w; k++) {
                        tmp[k] &= domWords[pBase + k];
                    }
                }
                if (!any) {
                    // unreachable block: keep full set
                    continue;
                }
                final int selfBase = i * w;
                tmp[i >> 6] |= 1L << (i & 63);
                boolean same = true;
                for (int k = 0; k < w; k++) {
                    if (tmp[k] != domWords[selfBase + k]) {
                        same = false;
                        break;
                    }
                }
                if (!same) {
                    for (int k = 0; k < w; k++) {
                        domWords[selfBase + k] = tmp[k];
                    }
                    changed = true;
                }
            }
        }
        for (int src = 0; src < n; src++) {
            final int sBase = src * w;
            for (int tgt = 0; tgt < n; tgt++) {
                if (((domWords[sBase + (tgt >> 6)]
                    >>> (tgt & 63)) & 1L) == 0L) {
                    continue;
                }
                java.util.HashMap inner =
                    (java.util.HashMap) pairs.get(blocks.get(tgt));
                if (inner == null) {
                    inner = new java.util.HashMap();
                    pairs.put(blocks.get(tgt), inner);
                }
                inner.put(blocks.get(src), Boolean.TRUE);
            }
        }
        return pairs;
    }

    /**
     * ANCHOR-L2-158: a loop back edge, decided WITHOUT addresses: the
     * jump's target block reaches the branch's own block. The target
     * successor is identified by LAYOUT (the conditional branch's
     * fall-through is the block emitted right after this one; the other
     * successor is the jump target) because post-fixup addresses are
     * renumbered and the old numeric test (`targetAddress < address`)
     * misses real loops -- census lint: dozens of poll-free back edges
     * including MathSupport#ldiv/lrem and VmThreadQueue#addToQueue (B52
     * thread-switch/GC starvation hang class; some fixup artifacts even
     * produce negative target addresses). Falls back to the numeric test
     * when the layout rule does not apply (direct generator use in the
     * mode-matrix harness, which has no CFG).
     */
    /**
     * ANCHOR-L2-YPB: a conditional branch becomes a yield point only when
     * it closes a loop (isBackEdge); loop-head/short-circuit forward tests
     * must stay YP-free or the per-iteration cadence doubles vs L1A.
     */
    private void yieldPoint(ConditionalBranchQuad<T> quad) {
        if (isBackEdge(quad.getBasicBlock(), quad.getAddress(), quad.getTargetAddress())) {
            stackFrame.getHelper().writeYieldPoint(getInstrLabel(quad.getAddress()));
        }
    }



    private boolean isBackEdge(org.jnode.vm.compiler.ir.IRBasicBlock b, int address,
        int targetAddress) {
        if (cfg != null && lay != null && b != null) {
            final Integer myIdx = (Integer) lay.get(b);
            if (myIdx != null) {
                org.jnode.vm.compiler.ir.IRBasicBlock target = null;
                org.jnode.vm.compiler.ir.IRBasicBlock next = null;
                int nsucc = 0;
                for (Object so : (Iterable<?>) b.getSuccessors()) {
                    nsucc++;
                    final org.jnode.vm.compiler.ir.IRBasicBlock sb =
                        (org.jnode.vm.compiler.ir.IRBasicBlock) so;
                    // The address identifies WHICH successor is the jump
                    // target (a loop head is often the next block in
                    // layout); the back-edge DECISION never uses it.
                    if (sb.getStartPC() == targetAddress) {
                        target = sb;
                    }
                    final Integer si = (Integer) lay.get(so);
                    if (si != null && si.intValue() == myIdx.intValue() + 1) {
                        next = sb;
                    }
                }
                if (target == null) {
                    if (nsucc <= 1) {
                        // unconditional: the only successor is the
                        // target even when the addresses are corrupt
                        if (nsucc == 1) {
                            target = (org.jnode.vm.compiler.ir.IRBasicBlock)
                                b.getSuccessors().get(0);
                        }
                    } else {
                        // conditional with unusable addresses: the
                        // fall-through is the next block in layout
                        for (Object so : (Iterable<?>) b.getSuccessors()) {
                            if (so != next) {
                                target = (org.jnode.vm.compiler.ir.IRBasicBlock) so;
                                break;
                            }
                        }
                        if (target == null) {
                            target = next;
                        }
                    }
                }
                if (target != null) {
                    final java.util.HashMap tmap =
                        (java.util.HashMap) domsets.get(target);
                    if (tmap != null) {
                        // complete pair map: absence == no dominance
                        final Boolean dmn = (Boolean) tmap.get(b);
                        return dmn != null && dmn.booleanValue();
                    }
                    return reaches(target, b, new java.util.HashSet());
                }
            }
        }
        return targetAddress < address;
    }

    /**
     * ANCHOR-L2-238: iterative successor reachability. The recursive form
     * walked as deep as the CFG's longest path on the caller's thread stack
     * -- the same depth that already overflowed the 64KB guest stack in
     * computePostOrder and renameVariables during L2 compiles of 1000+-block
     * methods (see IRBasicBlock.computePostOrder), and this runs later in
     * the very same compiles, on the very same CFGs. The {@code seen} guard
     * is carried over unchanged; reachability is a boolean, so visit order
     * is irrelevant.
     */
    private boolean reaches(org.jnode.vm.compiler.ir.IRBasicBlock from,
        org.jnode.vm.compiler.ir.IRBasicBlock to, java.util.HashSet seen) {
        java.util.ArrayList<org.jnode.vm.compiler.ir.IRBasicBlock> work =
            new java.util.ArrayList<org.jnode.vm.compiler.ir.IRBasicBlock>();
        work.add(from);
        while (!work.isEmpty()) {
            final org.jnode.vm.compiler.ir.IRBasicBlock b = work.remove(
                work.size() - 1);
            if (b == to) {
                return true;
            }
            if (!seen.add(b)) {
                continue;
            }
            for (Object so : (Iterable<?>) b.getSuccessors()) {
                work.add((org.jnode.vm.compiler.ir.IRBasicBlock) so);
            }
        }
        return false;
    }

    @Override
    public void generateCodeFor(NewPrimitiveArrayAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // Setup a call to SoftByteCodes.allocArray
        X86CompilerHelper helper = stackFrame.getHelper();
        // ANCHOR-L2-235: no ECX preserve (was L2-074's push/pop): the quad
        // is call-like, so forcedSpills stack-homes every value that would
        // span this call. Callee frame shape still matters: it pops its own
        // arg bytes and reads them EBP-relative (oracle: newarray got the
        // length as its type, "Unknown type N") -- pushing nothing cannot
        // shift those slots.
        helper.writePushStaticsEntry(getInstrLabel(quad.getAddress()),
            helper.getMethod().getDeclaringClass()); /* currentClass */
        os.writePUSH(quad.getType()); /* type */
        Operand size = quad.getSize();
        /* count */
        if (size.getAddressingMode() == CONSTANT) {
            os.writePUSH(((IntConstant) size).getValue());
        } else if (size.getAddressingMode() == REGISTER) {
            os.writePUSH((GPR) ((RegisterLocation) ((Variable) size).getLocation()).getRegister());
        } else if (size.getAddressingMode() == STACK) {
            os.writePUSH(X86Register.EBP,
                ((StackLocation) ((Variable) size).getLocation()).getDisplacement());
        } else {
            throw new IllegalArgumentException();
        }

        // ANCHOR-L2-235: no ECX preserve (was L2-074's push/pop): the quad is
        // call-like, so forcedSpills stack-homes every value that would span
        // this call (EBX/ESI need nothing anyway: JNode convention).
        callJavaMethod(stackFrame.getEntryPoints().getAllocPrimitiveArrayMethod());
        Variable lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            os.writeMOV(BITS32, (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), X86Register.EAX);
        } else if (lhs.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EBP,
                ((StackLocation) lhs.getLocation()).getDisplacement(), X86Register.EAX);
        } else {
            throw new IllegalArgumentException();
        }

    }

    @Override
    public void generateCodeFor(NewObjectArrayAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstClass clazz = quad.getComponentType();
        Label label = getInstrLabel(quad.getAddress());
        writeResolveAndLoadClassToReg(clazz, SR1, label);
        // ANCHOR-L2-074 (CG-4c): preserve caller-saved ECX across the call,
        // below the arguments (same frame-shift reason as above).
        os.writePUSH(SR1);
        Operand sizeOp = quad.getSize();
        if (sizeOp.getAddressingMode() == CONSTANT) {
            os.writePUSH(((IntConstant) sizeOp).getValue());
        } else if (sizeOp.getAddressingMode() == REGISTER) {
            os.writePUSH((GPR) ((RegisterLocation) ((Variable) sizeOp).getLocation()).getRegister());
        } else if (sizeOp.getAddressingMode() == STACK) {
            os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) sizeOp).getLocation()).getDisplacement());
        } else {
            throw new IllegalArgumentException();
        }
        // ANCHOR-L2-235: no ECX preserve (forcedSpills homes spanning values).
        callJavaMethod(stackFrame.getEntryPoints().getAnewarrayMethod());
        Variable lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            os.writeMOV(BITS32, (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), X86Register.EAX);
        } else if (lhs.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(),
                X86Register.EAX);
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(NewMultiArrayAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // Create the dimensions array
        Operand[] sizes = quad.getSizes();
        Label label = getInstrLabel(quad.getAddress());
        X86CompilerHelper helper = stackFrame.getHelper();
        // ANCHOR-L2-235: no ECX preserve below the arguments (was L2-074);
        // the quad is call-like, so forcedSpills homes spanning values.
        helper.writePushStaticsEntry(label, currentMethod.getDeclaringClass()); /* currentClass */
        os.writePUSH(10); /* type=int */
        os.writePUSH(sizes.length); /* elements */
        callJavaMethod(stackFrame.getEntryPoints().getAllocPrimitiveArrayMethod());
        final GPR dimsr = SR1;
        if (SR1 != X86Register.EAX) {
            os.writeMOV(BITS32, SR1, X86Register.EAX);
        }
        // Dimension array is now in dimsr
        // Pop all dimensions (note the reverse order that allocMultiArray
        // expects)
        final int slotSize = stackFrame.getHelper().SLOTSIZE;
        int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;
        for (int i = 0; i < sizes.length; i++) {
            final int ofs = arrayDataOffset + (i * 4);
            Operand size = sizes[i];
            if (size.getAddressingMode() == CONSTANT) {
                os.writeMOV_Const(BITS32, dimsr, ofs, ((IntConstant) size).getValue());
            } else if (size.getAddressingMode() == REGISTER) {
                os.writeMOV(BITS32, dimsr, ofs,
                    (GPR) ((RegisterLocation) ((Variable) size).getLocation()).getRegister());
            } else if (size.getAddressingMode() == STACK) {
                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                os.writePUSH(sr2);
                os.writeMOV(BITS32, sr2, X86Register.EBP,
                    ((StackLocation) ((Variable) size).getLocation()).getDisplacement());
                os.writeMOV(BITS32, dimsr, ofs, sr2);
                os.writePOP(sr2);
            } else {
                throw new IllegalArgumentException();
            }
        }
        // Preserve caller-saved ECX below the call arguments (the XCHG
        // juggling above assumes the dims word on top; ECX goes under it).
        os.writePUSH(dimsr);
        VmConstClass clazz = quad.getComponentType();
        // Resolve the array class
        writeResolveAndLoadClassToReg(clazz, dimsr, label);
        // Now call the multianewarrayhelper
        os.writeXCHG(X86Register.ESP, 0, dimsr);
        os.writePUSH(dimsr); // dimensions[]
        // ANCHOR-L2-235: no ECX preserve (forcedSpills homes spanning values).
        callJavaMethod(stackFrame.getEntryPoints().getAllocMultiArrayMethod());
        Variable lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            os.writeMOV(BITS32, (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), X86Register.EAX);
        } else if (lhs.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(),
                X86Register.EAX);
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(ArrayLengthAssignQuad quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        Variable lhs = quad.getLHS();
        final int slotSize = stackFrame.getHelper().SLOTSIZE;
        int arrayLengthOffset = VmArray.LENGTH_OFFSET * slotSize;
        if (quad.getReferencedOps()[0].getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-225 (B5): only null reaches here -- a sole
            // aconst_null def propagates through ArrayLengthAssignQuad.doPass2
            // simplify (NULL_CONSTANT is IntConstant(0)), and getRef() would
            // CCE on the constant: the L2-078 arm ArrayAssignQuad and
            // ArrayStoreQuad already carry and this quad never got. Fault
            // exactly like L1A's trap model (load at 0+LENGTH_OFFSET).
            Operand rawRef = quad.getReferencedOps()[0];
            if (!(rawRef instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-null constant array ref: " + rawRef);
            }
            os.writeMOV_Const(SR1, ((IntConstant) rawRef).getValue());
            if (lhs.getAddressingMode() == REGISTER) {
                GPR dstReg = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
                os.writeMOV(INTSIZE, dstReg, SR1, arrayLengthOffset);
            } else if (lhs.getAddressingMode() == STACK) {
                os.writeMOV(INTSIZE, SR1, SR1, arrayLengthOffset);
                os.writeMOV(BITS32, X86Register.EBP,
                    ((StackLocation) lhs.getLocation()).getDisplacement(), SR1);
            } else {
                throw new IllegalArgumentException();
            }
            return;
        }
        if (lhs.getAddressingMode() == REGISTER) {
            GPR dstReg = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
            Variable ref = quad.getRef();
            if (ref.getAddressingMode() == REGISTER) {
                os.writeMOV(INTSIZE, dstReg, (GPR) ((RegisterLocation) ref.getLocation()).getRegister(),
                    arrayLengthOffset);
            } else if (ref.getAddressingMode() == STACK) {
                os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                os.writeMOV(INTSIZE, dstReg, SR1, arrayLengthOffset);
            } else {
                throw new IllegalArgumentException();
            }
        } else if (lhs.getAddressingMode() == STACK) {
            Variable ref = quad.getRef();
            if (ref.getAddressingMode() == REGISTER) {
                os.writeMOV(INTSIZE, SR1, (GPR) ((RegisterLocation) ref.getLocation()).getRegister(),
                    arrayLengthOffset);
            } else if (ref.getAddressingMode() == STACK) {
                // ANCHOR-L2-163: the array reference is read from its frame
                // slot, so no second register is needed -- the old code took
                // "sr2 = SR1 == EAX ? EBX : EAX" and loaded the slot into it
                // with no push/pop. EBX is allocatable (the pool is
                // ECX/EBX/ESI), so on the stack/stack shape this destroyed
                // whatever the allocator had live there: a silent miscompile
                // L1A cannot produce. EAX is scratch (never allocated), and
                // "mov eax,[eax+off]" reads before it writes.
                os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                os.writeMOV(INTSIZE, SR1, SR1, arrayLengthOffset);
            } else {
                throw new IllegalArgumentException();
            }
            os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(), SR1);
        } else {
            throw new IllegalArgumentException();
        }
    }

    /**
     * Non-4-byte array loads (ANCHOR-L2-078). Materializes ref->EAX and
     * index->ECX (PUSH/POP-protected; EAX never holds a live allocated
     * value), then one width-specific sequence. Long/double results always
     * spill; sub-word results are ints (R/S).
     */
    private void loadWideOrNarrowArray(ArrayAssignQuad quad, Variable lhs, Variable ref, Operand ind,
                                       int arrayDataOffset, boolean baseInEax, boolean idxInEcx) {
        if (ref.getAddressingMode() == REGISTER) {
            GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
            os.writeMOV(BITS32, X86Register.EAX, refr);
        } else if (ref.getAddressingMode() == STACK) {
            if (!baseInEax) {
                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.EAX, X86Register.EBP, disp);
            }
        } else {
            throw new IllegalArgumentException();
        }
        // ANCHOR-L2-239: ECX is pooled (a live variable's home), so the
        // classic bracket is only needed when ECX actually holds something
        // live across this quad. When it is free, skip the push/pop pair
        // and use ECX as the index temp directly -- two instructions less
        // in every narrow/wide array loop iteration. Every cell below that
        // consumes the bracket (the resultr==ECX and valr==ECX [esp]
        // recoveries) is only reachable when ecxLive is true: a result or
        // value homed in ECX makes its range cover this quad.
        final boolean ecxLive = !isRegisterFreeAt((T) X86Register.ECX, quad.getAddress());
        if (ecxLive) {
            os.writePUSH(X86Register.ECX);
        }
        // ANCHOR-L2-141: ECX is pushed live across narrow loads/stores and
        // reused as the index temp; a result/value homed in ECX must be
        // staged elsewhere (see resultr check below). Tracks whether the
        // restore at the end already happened inside a branch.
        boolean ecxRestored = false;
        if (ind.getAddressingMode() == REGISTER) {
            GPR indr = (GPR) ((RegisterLocation) ((Variable) ind).getLocation()).getRegister();
            if (indr != X86Register.ECX) {
                os.writeMOV(BITS32, X86Register.ECX, indr);
            }
        } else if (ind.getAddressingMode() == STACK) {
            // ANCHOR-L2-243: checkBounds may already have staged this stack
            // index into ECX (only ever with ECX free, hence bracketless);
            // skip the duplicate load when it did.
            if (!idxInEcx) {
                int disp = ((StackLocation) ((Variable) ind).getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.ECX, X86Register.EBP, disp);
            }
        } else if (ind.getAddressingMode() == CONSTANT) {
            os.writeMOV_Const(X86Register.ECX, ((IntConstant) ind).getValue());
        } else {
            if (ecxLive) {
                os.writePOP(X86Register.ECX);
            }
            throw new IllegalArgumentException();
        }
        final int elemType = quad.getType();
        if (elemType == Operand.LONG) {
            if (lhs.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException("Wide array load to register");
            }
            int resd = ((StackLocation) lhs.getLocation()).getDisplacement();
            int resLo = resd - stackFrame.getHelper().SLOTSIZE;
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset);
            os.writeMOV(BITS32, X86Register.EBP, resLo, X86Register.EDX);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset + 4);
            os.writeMOV(BITS32, X86Register.EBP, resd, X86Register.EDX);
        } else if (elemType == Operand.DOUBLE) {
            if (lhs.getAddressingMode() != STACK) {
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException("Wide array load to register");
            }
            int resd = ((StackLocation) lhs.getLocation()).getDisplacement();
            os.writeLEA(X86Register.EDX, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset);
            os.writeFLD64(X86Register.EDX, 0);
            // ANCHOR-L2-082: high-base spill convention (see DADD).
            os.writeFSTP64(X86Register.EBP, resd - stackFrame.getHelper().SLOTSIZE);
        } else {
            // BYTE (signed), CHAR (unsigned), SHORT (signed) -> int result.
            // ANCHOR-L2-122: CHAR/SHORT elements are 2 bytes: scale the index
            // by 2 (scale 1 scrambled every char[]/short[] access; guest:
            // String.compareTo 7 wrong values from a garbled char[] source).
            final int narrowScale = (elemType == Operand.BYTE) ? 1 : 2;
            os.writeLEA(X86Register.EDX, X86Register.EAX, X86Register.ECX, narrowScale, arrayDataOffset);
            final boolean signed = (elemType != Operand.CHAR);
            final int size = (elemType == Operand.BYTE) ? BYTESIZE : WORDSIZE;
            if (lhs.getAddressingMode() == REGISTER) {
                GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
                if (resultr == X86Register.ECX) {
                    // ANCHOR-L2-141: ECX is pushed live across the load and
                    // used as the index temp; a result homed in ECX would die
                    // at the POP below (guest: BALOAD temp in a length-checked
                    // loop read back the stale length, sum 9 instead of 294).
                    // Stage via SR1 (EAX is free: ref already consumed into
                    // EDX), restore ECX, then publish the result home.
                    if (signed) {
                        os.writeMOVSX(SR1, X86Register.EDX, 0, size);
                    } else {
                        os.writeMOVZX(SR1, X86Register.EDX, 0, size);
                    }
                    // ANCHOR-L2-239: the result home IS ECX, and a def at
                    // this quad does not make the range cover it (post-def
                    // convention: assignAddress = def + 1), so this branch
                    // can run with the bracket elided. The POP below only
                    // balances the bracketed case; when ECX was free there
                    // is nothing to restore and the result write below
                    // simply publishes the home.
                    if (ecxLive) {
                        os.writePOP(X86Register.ECX);
                    }
                    os.writeMOV(BITS32, X86Register.ECX, SR1);
                    ecxRestored = true;
                } else if (signed) {
                    os.writeMOVSX(resultr, X86Register.EDX, 0, size);
                } else {
                    os.writeMOVZX(resultr, X86Register.EDX, 0, size);
                }
            } else if (lhs.getAddressingMode() == STACK) {
                int resd = ((StackLocation) lhs.getLocation()).getDisplacement();
                if (signed) {
                    os.writeMOVSX(SR1, X86Register.EDX, 0, size);
                } else {
                    os.writeMOVZX(SR1, X86Register.EDX, 0, size);
                }
                os.writeMOV(BITS32, X86Register.EBP, resd, SR1);
            } else {
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException();
            }
        }
        if (ecxLive && !ecxRestored) {
            os.writePOP(X86Register.ECX);
        }
    }

    @Override
    public void generateCodeFor(ArrayAssignQuad quad) {
        checkLabel(quad.getAddress());

        final int slotSize = stackFrame.getHelper().SLOTSIZE;
        int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;

        if (quad.getReferencedOps()[1].getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-078: only null reaches here (copy-propagated); getRef()
            // would CCE on it, so read via getReferencedOps. Fault exactly
            // like L1A's trap model.
            Operand rawRef = quad.getReferencedOps()[1];
            if (!(rawRef instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-null constant array ref: " + rawRef);
            }
            os.writeMOV_Const(SR1, ((IntConstant) rawRef).getValue());
            os.writeMOV(BITS32, SR1, SR1, arrayDataOffset);
            return;
        }

        Variable lhs = quad.getLHS();
        Variable ref = quad.getRef();
        Operand ind = quad.getInd();

        checkBounds(ref, ind, quad.getAddress());

        // ANCHOR-L2-238: consume the base-in-EAX handshake (see checkBounds).
        final boolean baseInEax = eaxHoldsArrayRef;
        eaxHoldsArrayRef = false;
        // ANCHOR-L2-243: consume the index-in-ECX handshake (see checkBounds)
        // and pass it to the wide/narrow load path below.
        final boolean idxInEcx = ecxHoldsIdx;
        ecxHoldsIdx = false;

        final int elemType = quad.getType();
        if (elemType != Operand.INT && elemType != Operand.FLOAT && elemType != Operand.REFERENCE) {
            // ANCHOR-L2-078: 8-byte and sub-word loads (the cube below stays
            // 4-byte only, byte-identical to the reviewed CG-4b shape).
            loadWideOrNarrowArray(quad, lhs, ref, ind, arrayDataOffset, baseInEax, idxInEcx);
            return;
        }

        // Load data
//        if (idx.isConstant()) {
//            final int offset = idx.getValue() * scale;
//            os.writeMOV(valSize, resultr, refr, offset + arrayDataOffset);
//        } else {
        int scale = 4;
        if (quad.getInd().getAddressingMode() == CONSTANT) {
            IntConstant indr = (IntConstant) ind;
            // ANCHOR-L2-092: constant indexes reach here with spilled results
            // (the register-only shape below threw CCE); mirror it via SR1.
            if (lhs.getAddressingMode() == REGISTER) {
                GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
//            if (os.isCode64()) {
//                final GPR64 idxr64 = (GPR64) eContext.getGPRPool().getRegisterInSameGroup(idxr, JvmType.LONG);
//                os.writeMOVSXD(idxr64, (GPR32) idxr);
//                idxr = idxr64;
//            }

            if (ref.getAddressingMode() == REGISTER) {
                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                os.writeMOV(BITS32, resultr, refr, indr.getValue() * scale + arrayDataOffset);
            } else if (ref.getAddressingMode() == STACK) {
                if (!baseInEax) {
                    os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                }
                os.writeMOV(BITS32, resultr, SR1, indr.getValue() * scale + arrayDataOffset);
            } else {
                throw new IllegalArgumentException();
            }
            } else if (lhs.getAddressingMode() == STACK) {
                int rdisp = ((StackLocation) lhs.getLocation()).getDisplacement();
                if (ref.getAddressingMode() == REGISTER) {
                    GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                    os.writeMOV(BITS32, SR1, refr, indr.getValue() * scale + arrayDataOffset);
                    os.writeMOV(BITS32, X86Register.EBP, rdisp, SR1);
                } else if (ref.getAddressingMode() == STACK) {
                    if (!baseInEax) {
                        os.writeMOV(BITS32, SR1, X86Register.EBP,
                            ((StackLocation) ref.getLocation()).getDisplacement());
                    }
                    os.writeMOV(BITS32, SR1, SR1, indr.getValue() * scale + arrayDataOffset);
                    os.writeMOV(BITS32, X86Register.EBP, rdisp, SR1);
                } else {
                    throw new IllegalArgumentException();
                }
            } else {
                throw new IllegalArgumentException();
            }
        } else if (quad.getInd().getAddressingMode() == REGISTER) {
            GPR indr = (GPR) ((RegisterLocation) ((Variable) ind).getLocation()).getRegister();
            if (lhs.getAddressingMode() == REGISTER) {
                GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
                if (ref.getAddressingMode() == REGISTER) {
                    GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                    os.writeMOV(BITS32, resultr, refr, indr, scale,  arrayDataOffset);
                } else if (ref.getAddressingMode() == STACK) {
                    if (!baseInEax) {
                        os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                    }
                    os.writeMOV(BITS32, resultr, SR1, indr, scale,  arrayDataOffset);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (lhs.getAddressingMode() == STACK) {
                int rdisp = ((StackLocation) lhs.getLocation()).getDisplacement();
                if (ref.getAddressingMode() == REGISTER) {
                    GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                    os.writeMOV(BITS32, SR1, refr, indr, scale,  arrayDataOffset);
                    os.writeMOV(BITS32, X86Register.EBP, rdisp, SR1);
                } else if (ref.getAddressingMode() == STACK) {
                    if (!baseInEax) {
                        os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                    }
                    os.writePUSH(SR1, indr, scale,  arrayDataOffset);
                    os.writePOP(X86Register.EBP, rdisp);
                } else {
                    throw new IllegalArgumentException();
                }
            } else {
                throw new IllegalArgumentException();
            }
//            if (os.isCode64()) {
//                final GPR64 idxr64 = (GPR64) eContext.getGPRPool().getRegisterInSameGroup(idxr, JvmType.LONG);
//                os.writeMOVSXD(idxr64, (GPR32) idxr);
//                idxr = idxr64;
//            }

            //os.writeMOV(BITS32, resultr, refr, indr, scale, arrayDataOffset);
        } else if (quad.getInd().getAddressingMode() == STACK) {
            int indDisp = ((StackLocation) ((Variable) ind).getLocation()).getDisplacement();
            if (lhs.getAddressingMode() == REGISTER) {
                GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
                if (ref.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, SR1, X86Register.EBP, indDisp);
                    GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                    os.writeMOV(BITS32, resultr, refr, SR1, scale,  arrayDataOffset);
                } else if (ref.getAddressingMode() == STACK) {
                    if (!baseInEax) {
                        os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                    }
                    GPR sr2 = (resultr == X86Register.EDX) ? X86Register.EBX : X86Register.EDX;
                    os.writePUSH(sr2);
                    os.writeMOV(BITS32, sr2, X86Register.EBP, indDisp);
                    os.writeMOV(BITS32, resultr, SR1, sr2, scale,  arrayDataOffset);
                    os.writePOP(sr2);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (lhs.getAddressingMode() == STACK) {
                int rdisp = ((StackLocation) lhs.getLocation()).getDisplacement();
                if (ref.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, SR1, X86Register.EBP, indDisp);
                    GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                    os.writePUSH(refr, SR1, scale,  arrayDataOffset);
                    os.writePOP(X86Register.EBP, rdisp);
                } else if (ref.getAddressingMode() == STACK) {
                    if (!baseInEax) {
                        os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
                    }
                    GPR sr2 = (SR1 == X86Register.EDX) ? X86Register.EBX : X86Register.EDX;
                    os.writePUSH(sr2);
                    os.writeMOV(BITS32, sr2, X86Register.EBP, indDisp);
                    os.writePUSH(SR1, sr2, scale,  arrayDataOffset);
                    os.writePOP(X86Register.EBP, rdisp);
                    os.writePOP(sr2);
                } else {
                    throw new IllegalArgumentException();
                }
            } else {
                throw new IllegalArgumentException();
            }

//            if (os.isCode64()) {
//                final GPR64 idxr64 = (GPR64) eContext.getGPRPool().getRegisterInSameGroup(idxr, JvmType.LONG);
//                os.writeMOVSXD(idxr64, (GPR32) idxr);
//                idxr = idxr64;
//            }

            //os.writeMOV(BITS32, resultr, refr, indr, scale, arrayDataOffset);
        } else {
            throw new IllegalArgumentException();
        }
    }

    /**
     * Non-4-byte array stores (ANCHOR-L2-078). Materializes ref->EAX and
     * index->ECX (PUSH/POP-protected), then one width-specific sequence.
     * Long/double values always spill; sub-word int values are R/S/C.
     */
    private void storeWideOrNarrowArray(ArrayStoreQuad quad, Variable ref, Operand ind, Operand rhs,
                                        int arrayDataOffset, boolean baseInEax, boolean idxInEcx) {
        if (ref.getAddressingMode() == REGISTER) {
            GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
            os.writeMOV(BITS32, X86Register.EAX, refr);
        } else if (ref.getAddressingMode() == STACK) {
            if (!baseInEax) {
                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.EAX, X86Register.EBP, disp);
            }
        } else {
            throw new IllegalArgumentException();
        }
        // ANCHOR-L2-239: ECX is pooled (a live variable's home), so the
        // classic bracket is only needed when ECX actually holds something
        // live across this quad. When it is free, skip the push/pop pair
        // and use ECX as the index temp directly -- two instructions less
        // in every narrow/wide array loop iteration. The [esp] recovery
        // path (valr==ECX) below can then not trigger: a value homed in
        // ECX makes ecxLive true, which keeps the bracket.
        final boolean ecxLive = !isRegisterFreeAt((T) X86Register.ECX, quad.getAddress());
        if (ecxLive) {
            os.writePUSH(X86Register.ECX);
        }
        if (ind.getAddressingMode() == REGISTER) {
            GPR indr = (GPR) ((RegisterLocation) ((Variable) ind).getLocation()).getRegister();
            if (indr != X86Register.ECX) {
                os.writeMOV(BITS32, X86Register.ECX, indr);
            }
        } else if (ind.getAddressingMode() == STACK) {
            // ANCHOR-L2-243: checkBounds may already have staged this stack
            // index into ECX (only ever with ECX free, hence bracketless);
            // skip the duplicate load when it did.
            if (!idxInEcx) {
                int disp = ((StackLocation) ((Variable) ind).getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.ECX, X86Register.EBP, disp);
            }
        } else if (ind.getAddressingMode() == CONSTANT) {
            os.writeMOV_Const(X86Register.ECX, ((IntConstant) ind).getValue());
        } else {
            if (ecxLive) {
                os.writePOP(X86Register.ECX);
            }
            throw new IllegalArgumentException();
        }
        final int elemType = quad.getType();
        if (elemType == Operand.LONG) {
            if (rhs.getAddressingMode() == CONSTANT) {
                // ANCHOR-L2-081: copy-prop folds constants into the store
                // (the "always spill" gate only sees STACK); store the
                // halves as immediates, low word first like the path below.
                final long value = ((LongConstant) rhs).getValue();
                os.writeMOV_Const(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset,
                    (int) (value & 0xFFFFFFFFL));
                os.writeMOV_Const(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset + 4,
                    (int) ((value >>> 32) & 0xFFFFFFFFL));
            } else if (rhs.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException("Wide array value from register");
            } else {
            // EDX as value temp (EAX still holds the base; both free).
            int vdisp = ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement();
            int vdispLo = vdisp - stackFrame.getHelper().SLOTSIZE;
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, vdispLo);
            os.writeMOV(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset, X86Register.EDX);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, vdisp);
            os.writeMOV(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset + 4, X86Register.EDX);
            }
        } else if (elemType == Operand.DOUBLE) {
            if (rhs.getAddressingMode() == CONSTANT) {
                // ANCHOR-L2-081: folded double constant; raw bits as two
                // immediates (low word at the element address).
                final long bits =
                    Double.doubleToRawLongBits(((DoubleConstant) rhs).getValue());
                os.writeMOV_Const(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset,
                    (int) (bits & 0xFFFFFFFFL));
                os.writeMOV_Const(BITS32, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset + 4,
                    (int) ((bits >>> 32) & 0xFFFFFFFFL));
            } else if (rhs.getAddressingMode() != STACK) {
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException("Wide array value from register");
            } else {
            int vdisp = ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement();
            os.writeLEA(X86Register.EDX, X86Register.EAX, X86Register.ECX, 8, arrayDataOffset);
            // ANCHOR-L2-082: high-base spill convention (see DADD); the
            // element itself stays lo-first (heap layout, like LONG above).
            os.writeFLD64(X86Register.EBP, vdisp - stackFrame.getHelper().SLOTSIZE);
            os.writeFSTP64(X86Register.EDX, 0);
            }
        } else {
            // BYTE/CHAR/SHORT stores narrow the int value to 1/2 bytes.
            // ANCHOR-L2-122: CHAR/SHORT scale is 2 (see load side above).
            final int size = (elemType == Operand.BYTE) ? BYTESIZE : WORDSIZE;
            final int narrowScale = (elemType == Operand.BYTE) ? 1 : 2;
            // Value staging into EDX (free: EAX holds the base, ECX the target),
            // then a single SIB store "mov [base+idx*sc+off], dl)". This
            // replaces the old "lea edx, addr" + "mov byte[edx], al" pair;
            // both encoders accept the base+index form (DL is 8-bit-safe,
            // nr==2). Same count for reg/stack values, one less instruction
            // for constants (no separate "mov eax, imm".
            if (rhs.getAddressingMode() == REGISTER) {
                GPR valr = (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister();
                if (valr == X86Register.ECX) {
                    // ANCHOR-L2-141: ECX was repurposed as the index temp
                    // above, so the value must come from the PUSH slot (our
                    // own pushed home). No pushes intervene on the narrow
                    // path between that PUSH and this read; keep it that way.
                    os.writeMOV(BITS32, X86Register.EDX, X86Register.ESP, 0);
                } else {
                    os.writeMOV(BITS32, X86Register.EDX, valr);
                }
            } else if (rhs.getAddressingMode() == STACK) {
                int disp = ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, disp);
            } else if (rhs.getAddressingMode() == CONSTANT) {
                os.writeMOV_Const(X86Register.EDX, ((IntConstant) rhs).getValue());
            } else {
                if (ecxLive) {
                    os.writePOP(X86Register.ECX);
                }
                throw new IllegalArgumentException();
            }
            os.writeMOV(size, X86Register.EAX, X86Register.ECX, narrowScale, arrayDataOffset,
                X86Register.EDX);
        }
        if (ecxLive) {
            os.writePOP(X86Register.ECX);
        }
    }

    /**
     * Bit pattern of a constant 32-bit store value (array element or field).
     * The 4-byte store cubes are type-agnostic machine-wise, but FLOAT
     * stores carry a {@link FloatConstant}, not an {@link IntConstant}
     * (Arrays#sort([FII)V and HashMap#<clinit> CCEs here). A float store
     * is a raw 32-bit move.
     */
    private static int constBits32(Operand c) {
        if (c instanceof FloatConstant) {
            return Float.floatToRawIntBits(((FloatConstant) c).getValue());
        }
        return ((IntConstant) c).getValue();
    }

    @Override
    public void generateCodeFor(ArrayStoreQuad quad) {
        checkLabel(quad.getAddress());

        final int slotSize = stackFrame.getHelper().SLOTSIZE;
        int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;

        if (quad.getReferencedOps()[2].getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-078: only null reaches here (copy-propagated); getRef()
            // would CCE on it, so read via getReferencedOps. Fault exactly
            // like L1A's trap model.
            Operand rawRef = quad.getReferencedOps()[2];
            if (!(rawRef instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-null constant array ref: " + rawRef);
            }
            os.writeMOV_Const(SR1, ((IntConstant) rawRef).getValue());
            os.writeMOV(BITS32, SR1, SR1, arrayDataOffset);
            return;
        }

        final Variable ref = quad.getRef();
        Operand ind = quad.getInd();
        Operand rhs = quad.getRHS();

        checkBounds(ref, ind, quad.getAddress());

        // ANCHOR-L2-238: checkBounds left a STACK-resident base in EAX;
        // consume the flag before any of the internal cells can clobber EAX
        // again (they may: SR1==EAX also stages results inside some cells).
        final boolean baseInEax = eaxHoldsArrayRef;
        eaxHoldsArrayRef = false;
        // ANCHOR-L2-243: consume the index-in-ECX handshake (see checkBounds)
        // and pass it to the wide/narrow store path below.
        final boolean idxInEcx = ecxHoldsIdx;
        ecxHoldsIdx = false;

        final int elemType = quad.getType();
        if (elemType != Operand.INT && elemType != Operand.FLOAT && elemType != Operand.REFERENCE) {
            // ANCHOR-L2-078: 8-byte and sub-word loads (the cube below stays
            // 4-byte only, byte-identical to the reviewed CG-4b shape).
            storeWideOrNarrowArray(quad, ref, ind, rhs, arrayDataOffset, baseInEax, idxInEcx);
            return;
        }

        // Load data
//        if (idx.isConstant()) {
//            final int offset = idx.getValue() * scale;
//            os.writeMOV(valSize, resultr, refr, offset + arrayDataOffset);
//        } else {
        int scale = 4;

        // Verify
        //todo spec issue: add type compatibility check (elemType <- valueType), throw ArrayStoreException


        if (ref.getAddressingMode() == REGISTER) {
            GPR dstReg = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
            if (ind.getAddressingMode() == CONSTANT) {
                final int offset = ((IntConstant) ind).getValue() * scale;
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, dstReg, offset + arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, dstReg, offset + arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, dstReg, offset + arrayDataOffset, SR1);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (ind.getAddressingMode() == REGISTER) {
                GPR idxReg = (GPR) ((RegisterLocation) ((Variable) ind).getLocation()).getRegister();
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, dstReg, idxReg, scale, arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, dstReg, idxReg, scale, arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, dstReg, idxReg, scale, arrayDataOffset, SR1);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (ind.getAddressingMode() == STACK) {
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                    ((StackLocation) ((Variable) ind).getLocation()).getDisplacement());
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, dstReg, SR1, scale, arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, dstReg, SR1, scale, arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    // ANCHOR-L2-252: the value staging temp sr2 must never
                    // equal the array ref (base pointer) dstReg. The original
                    // pick `sr2 = SR1 == EAX ? EBX : EAX` collides with
                    // dstReg == EBX (SR1 == EAX): the emitter produced
                    // `push ebx; mov ebx,[value]; mov [ebx+eax*4+4],ebx; pop
                    // ebx` -- the STORE dereferenced the VALUE as its base
                    // pointer (guest bisection signature `mov [ebx+eax*4+4],
                    // ebx`, CR2 0x1E8 null-base fault). EDX is unpooled in
                    // X86RegisterPool, hence always free: pick EDX when the
                    // base is EBX, else EBX.
                    GPR sr2 = dstReg == X86Register.EBX
                        ? X86Register.EDX
                        : X86Register.EBX;
                    os.writePUSH(sr2);
                    os.writeMOV(BITS32, sr2, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, dstReg, SR1, scale, arrayDataOffset, sr2);
                    os.writePOP(sr2);
                } else {
                    throw new IllegalArgumentException();
                }
            } else {
                throw new IllegalArgumentException();
            }
        } else if (ref.getAddressingMode() == STACK) {
            if (!baseInEax) {
                os.writeMOV(BITS32, SR1, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
            }
            if (ind.getAddressingMode() == CONSTANT) {
                final int offset = ((IntConstant) ind).getValue() * scale;
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, SR1, offset + arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, SR1, offset + arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                    os.writePUSH(sr2);
                    os.writeMOV(BITS32, sr2, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, SR1, offset + arrayDataOffset, sr2);
                    os.writePOP(sr2);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (ind.getAddressingMode() == REGISTER) {
                GPR idxReg = (GPR) ((RegisterLocation) ((Variable) ind).getLocation()).getRegister();
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, SR1, idxReg, scale, arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, SR1, idxReg, scale, arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    // ANCHOR-L2-252c (sibling of the ind-STACK cell below):
                    // the value staging temp sr2 must never equal the index
                    // register idxReg. The old pick is constant EBX, so with
                    // the index homed in EBX the value staging clobbered the
                    // index and the store used the value as its own index:
                    // `push ebx; mov ebx,[value]; mov [eax+4+ebx*4],ebx;
                    // pop ebx` -- a wrong-address store. Same EDX escape.
                    GPR sr2 = idxReg == X86Register.EBX
                        ? X86Register.EDX
                        : X86Register.EBX;
                    os.writePUSH(sr2);
                    os.writeMOV(BITS32, sr2, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, SR1, idxReg, scale, arrayDataOffset, sr2);
                    os.writePOP(sr2);
                } else {
                    throw new IllegalArgumentException();
                }
            } else if (ind.getAddressingMode() == STACK) {
                // ANCHOR-L2-252c: the index staging temp sr2 must never
                // equal a REGISTER-resident store value. The old pick
                // `sr2 = SR1 == EAX ? EBX : EAX` is constant EBX (SR1 is
                // the constant EAX, see line 133), so with the value homed
                // in EBX the emitter staged the index INTO the value
                // register and stored the index as the value:
                // `push ebx; mov ebx,[ebp+n]; mov [eax+4+ebx*4],ebx;
                // pop ebx` -- measured 2026-11-11 in the relaxed-leg boot:
                // IRGenerator.descriptorArgumentJvmTypes emitted types[n]=n,
                // startMethod's args walk misfired isCategory2 on index
                // values equal to the LONG/DOUBLE JvmType codes, the 13th
                // stack-variable store hit index 24 of a 24-slot array and
                // the boot died on AIOOBE(24) inside IRGenerator.startMethod
                // (X86Level2Compiler.doCompile's catch). Unreachable under
                // rule (d) (array-quad rhs forced to stack); live under
                // relaxation. EDX is unpooled in X86RegisterPool, hence
                // always free: pick EDX when the value sits in EBX, else
                // EBX.
                GPR sr2 = X86Register.EBX;
                if (rhs.getAddressingMode() == REGISTER) {
                    final GPR rhsReg = (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister();
                    if (rhsReg == X86Register.EBX) {
                        sr2 = X86Register.EDX;
                    }
                }
                os.writePUSH(sr2);
                os.writeMOV(BITS32, sr2, X86Register.EBP,
                    ((StackLocation) ((Variable) ind).getLocation()).getDisplacement());
                if (rhs.getAddressingMode() == CONSTANT) {
                    os.writeMOV_Const(BITS32, SR1, sr2, scale, arrayDataOffset, constBits32(rhs));
                } else if (rhs.getAddressingMode() == REGISTER) {
                    os.writeMOV(BITS32, SR1, sr2, scale, arrayDataOffset,
                        (GPR) ((RegisterLocation) ((Variable) rhs).getLocation()).getRegister());
                } else if (rhs.getAddressingMode() == STACK) {
                    GPR sr3;
                    if (SR1 != X86Register.ECX) {
                        if (sr2 != X86Register.ECX) {
                            sr3 = X86Register.ECX;
                        } else if (SR1 != X86Register.EDX) {
                            sr3 = X86Register.EDX;
                        } else {
                            sr3 = X86Register.EAX;
                        }
                    } else {
                        sr3 = sr2 == X86Register.EDX ? X86Register.EBX : X86Register.EDX;
                    }
                    os.writePUSH(sr3);
                    os.writeMOV(BITS32, sr3, X86Register.EBP,
                        ((StackLocation) ((Variable) rhs).getLocation()).getDisplacement());
                    os.writeMOV(BITS32, SR1, sr2, scale, arrayDataOffset, sr3);
                    os.writePOP(sr3);
                } else {
                    throw new IllegalArgumentException();
                }
                os.writePOP(sr2);
            } else {
                throw new IllegalArgumentException();
            }
        } else {
            throw new IllegalArgumentException();
        }

        // ANCHOR-L2-075 (CG-4d): GC barrier for reference stores (completes
        // CG-4b; same conditions as L1A, no-op unless the GC provides one).
        if (quad.getType() == Operand.REFERENCE) {
            writeArrayBarrier(ref, ind, rhs);
        }
    }

    private final void checkBounds(Variable ref, Operand index, int address) {
//        counters.getCounter("checkbounds").inc();
        // ANCHOR-L2-245: the IRRangeAnalysis marks set contains this quad's
        // address when the index was proven inside [0, len): no compare,
        // no branch, no throw stub. The consumer handshakes are reset so
        // each consumer re-loads/refetches on its own, exactly as it would
        // with no checkBounds call in front of it.
        if (guardElideAddresses != null && guardElideAddresses.contains(Integer.valueOf(address))) {
            eaxHoldsArrayRef = false;
            ecxHoldsIdx = false;
            return;
        }
        final Label curInstrLabel = getInstrLabel(address);

//        assertCondition(ref.isGPR(), "ref must be in a register");
//        final GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();

        // ANCHOR-L2-244: deferred OOB stubs. The throw stub is emitted at
        // the method footer and the guard's jbe is a plain forward branch,
        // so every guarded access drops its 2-byte `jmp cbtest`. Sound
        // only when the stub PC still resolves: exception-table rows
        // (VmSystem.findThrowableHandler -> isInScope) match by raw code
        // offset, and this stub's PC is the footer. Handlers whose BC
        // range ends at the code length bind their end label AFTER the
        // stub region (footer binds), so they keep covering it; a
        // mid-range try's row does not. Any method with a mid-range
        // handler therefore keeps the legacy inline stub for all its
        // guarded accesses.
        final boolean defer;
        if (deferredBoundsOk == null) {
            boolean ok = true;
            final org.jnode.vm.classmgr.VmByteCode bc = currentMethod.getBytecode();
            final int noHandlers = bc.getNoExceptionHandlers();
            for (int i = 0; i < noHandlers; i++) {
                final org.jnode.vm.classmgr.VmInterpretedExceptionHandler eh = bc
                    .getExceptionHandler(i);
                if (eh.getEndPC() < bc.getLength()) {
                    ok = false;
                    break;
                }
            }
            deferredBoundsOk = Boolean.valueOf(ok);
        }
        defer = deferredBoundsOk.booleanValue();

        final Label failed = new Label(curInstrLabel + "$$cbfailed");
        if (!defer) {
            final Label test = new Label(curInstrLabel + "$$cbtest");
            os.writeJMP(test);
            os.setObjectRef(failed);
            // Call SoftByteCodes.throwArrayOutOfBounds
            if (ref.getAddressingMode() == REGISTER) {
                os.writePUSH((GPR) ((RegisterLocation) ref.getLocation()).getRegister());
            } else if (ref.getAddressingMode() == STACK) {
                os.writePUSH(X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
            } else {
                throw new IllegalArgumentException();
            }
            if (index.getAddressingMode() == CONSTANT) {
                os.writePUSH(((IntConstant) index).getValue());
            } else if (index.getAddressingMode() == REGISTER) {
                os.writePUSH((GPR) ((RegisterLocation) ((Variable) index).getLocation()).getRegister());
            } else if (index.getAddressingMode() == STACK) {
                os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) index).getLocation()).getDisplacement());
            } else {
                throw new IllegalArgumentException();
            }
            os.markNextCallNoReturn();
            stackFrame.getHelper().invokeJavaMethod(stackFrame.getEntryPoints().getThrowArrayOutOfBounds());
            os.setObjectRef(test);
        } else {
            // ANCHOR-L2-244: queue (label, ref, index); flushDeferredBounds
            // emits the stub at the method footer, unreachable from hot
            // flow, and the jbe below becomes a forward branch.
            if (deferredBoundsStubs == null) {
                deferredBoundsStubs = new java.util.ArrayList();
            }
            deferredBoundsStubs.add(failed);
            deferredBoundsStubs.add(ref);
            deferredBoundsStubs.add(index);
        }

        final int slotSize = stackFrame.getHelper().SLOTSIZE;
        int arrayLengthOffset = VmArray.LENGTH_OFFSET * slotSize;

        // CMP length, index
        // ANCHOR-L2-238 (array base handshake): a STACK-resident ref is
        // loaded into EAX exactly once here; the four array consumers
        // (4-byte load/store cubes, wide/narrow store) read the flag right
        // after this call and skip their own duplicate base load. The flag
        // is only meaningful immediately after a checkBounds call for the
        // same quad (writer+reader are sequential in one emission thread).
        eaxHoldsArrayRef = false;
        // ANCHOR-L2-243 (index staging handshake): per-quad validity, same
        // discipline as the base flag: cleared before the dispatch, set by
        // the (STACK,STACK) cell only when ECX is free, consumed by the
        // quad's own store/load cube right after.
        ecxHoldsIdx = false;
        if (index.getAddressingMode() == CONSTANT) {
            if (ref.getAddressingMode() == REGISTER) {
                os.writeCMP_Const(X86Constants.BITS32, (GPR) ((RegisterLocation) ref.getLocation()).getRegister(),
                    arrayLengthOffset, ((IntConstant) index).getValue());
            } else if (ref.getAddressingMode() == STACK) {
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                    ((StackLocation) ref.getLocation()).getDisplacement());
                eaxHoldsArrayRef = true;
                os.writeCMP_Const(X86Constants.BITS32, SR1, arrayLengthOffset, ((IntConstant) index).getValue());
            } else {
                throw new IllegalArgumentException();
            }
        } else if (index.getAddressingMode() == REGISTER) {
            if (ref.getAddressingMode() == REGISTER) {
                os.writeCMP((GPR) ((RegisterLocation) ref.getLocation()).getRegister(),
                    arrayLengthOffset, (GPR) ((RegisterLocation) ((Variable) index).getLocation()).getRegister());
            } else if (ref.getAddressingMode() == STACK) {
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                    ((StackLocation) ref.getLocation()).getDisplacement());
                eaxHoldsArrayRef = true;
                os.writeCMP(SR1, arrayLengthOffset,
                    (GPR) ((RegisterLocation) ((Variable) index).getLocation()).getRegister());

            } else {
                throw new IllegalArgumentException();
            }
        } else if (index.getAddressingMode() == STACK) {
            if (ref.getAddressingMode() == REGISTER) {
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                    ((StackLocation) ((Variable) index).getLocation()).getDisplacement());
                os.writeCMP((GPR) ((RegisterLocation) ref.getLocation()).getRegister(), arrayLengthOffset, SR1);
            } else if (ref.getAddressingMode() == STACK) {
                // 105: the length field must be DEREFERENCED (all other
                // paths compare [ref+off]; this one compared ref+off
                // itself, so OOB indexes sailed through and nulls threw
                // the wrong exception). The deref stays -- as a memory
                // operand of the compare: load base->EAX (also the
                // consumer handshake, see eaxHoldsArrayRef), load
                // index->EDX, then "cmp dword[base+off], edx" reads the
                // length directly, replacing the old separate mov-deref.
                // That old shape needed the second MOV only because the
                // compare could not name [reg+disp] with a register RHS.
                os.writeMOV(X86Constants.BITS32, SR1, X86Register.EBP,
                    ((StackLocation) ref.getLocation()).getDisplacement());
                eaxHoldsArrayRef = true;
                // ANCHOR-L2-243 (index staging handshake): with ECX free at
                // this quad, stage the stack index straight into ECX and let
                // the quad's wide/narrow store/load consumer skip its own
                // duplicate index load (ecxHoldsIdx). This can only fire when
                // ECX is a throwaway temp: a value or result homed in ECX
                // makes its range cover this quad, which is the same
                // invariant that lets the consumers (ANCHOR-L2-239) skip
                // their brackets when ECX is free.
                if (isRegisterFreeAt((T) X86Register.ECX, address)) {
                    os.writeMOV(X86Constants.BITS32, X86Register.ECX, X86Register.EBP,
                        ((StackLocation) ((Variable) index).getLocation()).getDisplacement());
                    ecxHoldsIdx = true;
                    os.writeCMP(SR1, arrayLengthOffset, X86Register.ECX);
                } else {
                    os.writeMOV(X86Constants.BITS32, X86Register.EDX, X86Register.EBP,
                        ((StackLocation) ((Variable) index).getLocation()).getDisplacement());
                    os.writeCMP(SR1, arrayLengthOffset, X86Register.EDX);
                }
            } else {
                throw new IllegalArgumentException();
            }
        } else {
            throw new IllegalArgumentException();
        }

//        }
        os.writeJCC(failed, X86Constants.JNA);
    }

    /**
     * ANCHOR-L2-244 (deferred OOB stubs): emit every out-of-bounds throw
     * stub queued by checkBounds at the method footer. Called once per
     * method by X86Level2Compiler just before endMethod(): the footer
     * follows the epilogue, so no hot path can fall into a stub, and each
     * guard's `jbe cbfailed` is a plain forward branch. Stub contents are
     * exactly the inline stub checkBounds used to emit (same operands,
     * same call, same markNextCallNoReturn); homes are SSA-fixed before
     * emission, so re-reading the operands here is sound.
     */
    public void flushDeferredBounds() {
        if (deferredBoundsStubs == null) {
            return;
        }
        final int n = deferredBoundsStubs.size();
        for (int i = 0; i < n; i += 3) {
            final Label failed = (Label) deferredBoundsStubs.get(i);
            final Operand ref = (Operand) deferredBoundsStubs.get(i + 1);
            final Operand index = (Operand) deferredBoundsStubs.get(i + 2);
            os.setObjectRef(failed);
            // Call SoftByteCodes.throwArrayOutOfBounds (moved verbatim
            // from the former inline stub in checkBounds).
            if (ref.getAddressingMode() == REGISTER) {
                os.writePUSH((GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister());
            } else if (ref.getAddressingMode() == STACK) {
                os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) ref).getLocation()).getDisplacement());
            } else {
                throw new IllegalArgumentException();
            }
            if (index.getAddressingMode() == CONSTANT) {
                os.writePUSH(((IntConstant) index).getValue());
            } else if (index.getAddressingMode() == REGISTER) {
                os.writePUSH((GPR) ((RegisterLocation) ((Variable) index).getLocation()).getRegister());
            } else if (index.getAddressingMode() == STACK) {
                os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) index).getLocation()).getDisplacement());
            } else {
                throw new IllegalArgumentException();
            }
            os.markNextCallNoReturn();
            stackFrame.getHelper().invokeJavaMethod(stackFrame.getEntryPoints().getThrowArrayOutOfBounds());
        }
        deferredBoundsStubs = null;
    }

    @Override
    public void generateCodeFor(ConstantClassAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstClass clazz = quad.getConstClass();
        // Resolve the class
        Label label = getInstrLabel(quad.getAddress());
        writeResolveAndLoadClassToReg(clazz, SR1, label);
        // Call SoftByteCodes#getClassForVmType (no preserve: ANCHOR-L2-235).
        os.writePUSH(SR1);
        // ANCHOR-L2-074 (CG-4c): EAX-result model (shared invokeJavaMethod
        // NPEs with L2's null stackMgr, B18). No ECX preserve: L2-235.
        callJavaMethod(stackFrame.getEntryPoints().getGetClassForVmTypeMethod());
        Variable lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            os.writeMOV(BITS32, (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), X86Register.EAX);
        } else if (lhs.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(),
                X86Register.EAX);
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(ConstantStringAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // ANCHOR-L2-074 (CG-4c): interned strings live in the shared statics
        // table (L1A RefItem.loadToConstant shape).
        VmConstString value = quad.getConstString();
        Variable lhs = quad.getLHS();
        X86CompilerHelper helper = stackFrame.getHelper();
        Label label = getInstrLabel(quad.getAddress());
        if (lhs.getAddressingMode() == REGISTER) {
            GPR reg = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
            helper.writeGetStaticsEntry(label, reg, value);
        } else if (lhs.getAddressingMode() == STACK) {
            int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
            helper.writeGetStaticsEntry(label, SR1, value);
            os.writeMOV(BITS32, X86Register.EBP, disp, SR1);
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(CheckcastQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // ANCHOR-L2-074 (CG-4c): null passes in place; otherwise the shared
        // type test, else classCastFailed(ref, type). Mirrors L1A checkcast.
        VmConstClass clazz = quad.getConstClass();
        clazz.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmType<?> resolvedType = clazz.getResolvedVmClass();
        final Label curLabel = getInstrLabel(quad.getAddress());
        final Label trueLabel = new Label(curLabel + "cc_true");
        final Label endLabel = new Label(curLabel + "cc_end");
        Operand ref = quad.getRef();
        writeInstanceTest(ref, clazz, resolvedType, curLabel, trueLabel, endLabel);
        if (ref.getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-224: a CONSTANT ref is always null, so
            // writeInstanceTest already emitted an unconditional jump to
            // endLabel. The false-failure text below is unreachable; its
            // intermediate labels would re-validate the depth tracker inside
            // a dead region (spurious 0-vs--2 join). Nothing left to emit.
            os.setObjectRef(endLabel);
            return;
        }
        // False fallthrough: fail (throw path: nothing live).
        if (ref.getAddressingMode() == REGISTER) {
            GPR origReg = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
            os.writeMOV(BITS32, X86Register.EAX, origReg);
        } else if (ref.getAddressingMode() == STACK) {
            int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
            os.writeMOV(BITS32, X86Register.EAX, X86Register.EBP, disp);
        } // CONSTANT took the null branch above and never reaches here.
        os.writePUSH(X86Register.EAX);
        writeResolveAndLoadClassToReg(clazz, X86Register.EDX, curLabel);
        os.writePUSH(X86Register.EDX);
        os.markNextCallNoReturn();
        callJavaMethod(stackFrame.getEntryPoints().getClassCastFailedMethod());
        os.setObjectRef(trueLabel);
        // ANCHOR-L2-152: the success path used to jump straight here with
        // EBX+ECX still pushed (pops only on the false fallthrough), leaking
        // 8 bytes of stack per successful checkcast. The pushes/pops are
        // gone with ANCHOR-L2-235 -- the type test pushes nothing anymore --
        // so nothing can leak; kept as history in case a push is ever
        // reintroduced around this test (then it MUST be restored here).
        os.setObjectRef(endLabel);
    }

    /**
     * Shared instanceof/checkcast type test (ANCHOR-L2-074, CG-4c). Loads the
     * reference (normalizing ECX-allocated refs to EAX, since the init CALL
     * below would kill ECX), lets null jump to {@code nullLabel} (only null
     * constants arrive as CONSTANT; strings/classes have their own quads),
     * then runs the class fast path ({@code instanceOfClass}, which
     * initializes internally) or the interface/array loop ({@code instanceOf},
     * with explicit resolve + init emitted after the null test so a null
     * reference never runs the target's {@code <clinit>}).
     * Jumps to {@code trueLabel} on success, falls through on failure; since
     * ANCHOR-L2-235 nothing is pushed for the caller to pop on either path.
     * <p/>
     * Register discipline: EAX/EDX are never allocated (free scratch); EBX
     * is the loop counter and the init call destroys ECX -- both safe
     * because the quad is call-like and forcedSpills has homed every value
     * spanning those calls. EBX/ESI values also survive via the JNode
     * callee-saved convention (same model as L1A's pool).
     */
    private void writeInstanceTest(Operand ref, VmConstClass clazz, VmType<?> resolvedType,
                                   Label curLabel, Label trueLabel, Label nullLabel) {
        X86CompilerHelper helper = stackFrame.getHelper();
        GPR refr;
        if (ref.getAddressingMode() == REGISTER) {
            refr = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
            if (refr == X86Register.ECX) {
                os.writeMOV(BITS32, SR1, refr);
                refr = SR1;
            }
        } else if (ref.getAddressingMode() == STACK) {
            int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
            refr = SR1;
        } else if (ref.getAddressingMode() == CONSTANT) {
            os.writeJMP(nullLabel);
            return;
        } else {
            throw new IllegalArgumentException();
        }
        os.writeTEST(refr, refr);
        os.writeJCC(nullLabel, X86Constants.JZ);
        if (resolvedType.isInterface() || resolvedType.isArray()) {
            // D2(4): resolve + init belong to the non-null path only. Emitted
            // before the TEST above, `null instanceof Iface` ran the target's
            // <clinit> before deciding the answer (oracle red:
            // instanceofNullInit host I:0 vs L2 I:1); the class path already
            // initializes after its null test, inside instanceOfClass. The
            // CONSTANT case returns before this point, so it never inits.
            writeResolveAndLoadClassToReg(clazz, X86Register.EDX, curLabel);
            // tmpReg must NOT be EAX: SR1 == EAX and holds refr here, so the
            // isolated-statics load would overwrite the reference with the
            // statics table and checkcast would fail on a valid object (boot
            // red: ClassCastException WorkManager/WorkPlugin). ECX is already
            // pushed above, is documented as destroyed by the init call, and
            // the initializer body is PUSHA/POPA guarded so EAX and EDX survive.
            helper.writeClassInitialize(curLabel, X86Register.EDX, X86Register.ECX, resolvedType);
            instanceOf(refr, X86Register.EDX, X86Register.EAX, X86Register.EBX, trueLabel, true, curLabel);
        } else {
            instanceOfClass(refr, (VmClassType<?>) resolvedType, X86Register.EDX, null, trueLabel, true,
                curLabel);
        }
    }

    @Override
    public void generateCodeFor(InstanceofAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstClass clazz = quad.getConstClass();
        Operand ref = quad.getRef();
        Variable lhs = quad.getLHS();
        Label currentLabel = getInstrLabel(quad.getAddress());
        // Resolve the classRef
        clazz.resolve(currentMethod.getDeclaringClass().getLoader());

        // ANCHOR-L2-074 (CG-4c): 1/0 result via the shared type test (null
        // yields 0). Class fast path and interface/array loop below.
        final VmType<?> resolvedType = clazz.getResolvedVmClass();
        final Label trueLabel = new Label(currentLabel + "io_true");
        final Label endLabel = new Label(currentLabel + "io_end");
        if (lhs.getAddressingMode() == REGISTER) {
            GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
            os.writeXOR(resultr, resultr);
        } else if (lhs.getAddressingMode() == STACK) {
            int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
            os.writeMOV_Const(BITS32, X86Register.EBP, disp, 0);
        } else {
            throw new IllegalArgumentException();
        }
        writeInstanceTest(ref, clazz, resolvedType, currentLabel, trueLabel, endLabel);
        if (ref.getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-224: null constant jumped straight to endLabel with
            // result already cleared; the fallthrough below is unreachable
            // and its labels must not re-validate the depth tracker mid-dead
            // region (spurious join on the census lint).
            os.setObjectRef(endLabel);
            return;
        }
        // False fallthrough.
        os.writeJMP(endLabel);
        os.setObjectRef(trueLabel);
        if (lhs.getAddressingMode() == REGISTER) {
            GPR resultr = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
            os.writeMOV_Const(resultr, 1);
        } else {
            int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
            os.writeMOV_Const(BITS32, X86Register.EBP, disp, 1);
        }
        os.setObjectRef(endLabel);
    }

    /**
     * Emit the core of the instanceof code.
     *
     * @param objectr   Register containing the object reference
     * @param trueLabel Where to jump for a true result. A false result will continue
     *                  directly after this method Register ECX must be free and it
     *                  destroyed.
     */
    private void instanceOfClass(GPR objectr, VmClassType<?> type, GPR tmpr,
                                 GPR resultr, Label trueLabel, boolean skipNullTest, Label currentLabel) {

        final int depth = type.getSuperClassDepth();
        X86CompilerHelper helper = stackFrame.getHelper();
        final int staticsOfs = helper.getSharedStaticsOffset(type);
        final Label curInstrLabel = currentLabel;
        final Label notInstanceOfLabel = new Label(curInstrLabel
            + "notInstanceOf");

        if (!type.isAlwaysInitialized()) {
            if (os.isCode32()) {
                helper.writeGetStaticsEntry(curInstrLabel, tmpr, type);
            }
//            else {
//                helper.writeGetStaticsEntry64(curInstrLabel, (GPR64) tmpr, (VmSharedStaticsEntry) type);
//            }
            helper.writeClassInitialize(curInstrLabel, tmpr, tmpr, type);
        }

        // Clear result (means !instanceof)
        if (resultr != null) {
            os.writeXOR(resultr, resultr);
        }
        // Test objectr == null
        if (!skipNullTest) {
            // Is objectr null?
            os.writeTEST(objectr, objectr);
            os.writeJCC(notInstanceOfLabel, X86Constants.JZ);
        }

        final int slotSize = helper.SLOTSIZE;
        final int asize = helper.ADDRSIZE;
        final int tibOffset = ObjectLayout.TIB_SLOT * slotSize;
        final int arrayLengthOffset = VmArray.LENGTH_OFFSET * slotSize;
        final int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;

        // TIB -> tmp
        os.writeMOV(asize, tmpr, objectr, tibOffset);
        // SuperClassesArray -> tmp
        os.writeMOV(asize, tmpr, tmpr, arrayDataOffset
            + (TIBLayout.SUPERCLASSES_INDEX * slotSize));
        // Length of superclassarray must be >= depth
        os.writeCMP_Const(BITS32, tmpr, arrayLengthOffset, depth);
        os.writeJCC(notInstanceOfLabel, X86Constants.JNA);
        // Get superClassesArray[depth] -> objectr
        os.writeMOV(asize, tmpr, tmpr, arrayDataOffset + (depth * slotSize));
        // Compare objectr with classtype
        helper.ediGuard("instanceofCMP");
        os.writeCMP(helper.STATICS, staticsOfs, tmpr);
        if (resultr != null) {
            os.writeSETCC(resultr, X86Constants.JE);
        } else {
            // Conditional forward jump is assumed not to be taken.
            // Therefor will the JCC followed by a JMP be faster.
            os.writeJCC(notInstanceOfLabel, X86Constants.JNE);
            os.writeJMP(trueLabel);
        }
        os.setObjectRef(notInstanceOfLabel);
    }

    /**
     * Emit the core of the instanceof code.
     *
     * @param objectr   Register containing the object reference
     * @param typer     Register containing the type reference
     * @param trueLabel Where to jump for a true result. A false result will continue
     *                  directly after this method Register ECX must be free and it
     *                  destroyed.
     */
    private void instanceOf(GPR objectr, GPR typer, GPR tmpr, GPR cntr,
                            Label trueLabel, boolean skipNullTest, Label currentLabel) {
        final Label curInstrLabel = currentLabel;
        final Label loopLabel = new Label(curInstrLabel + "loop");
        final Label notInstanceOfLabel = new Label(curInstrLabel
            + "notInstanceOf");

        X86CompilerHelper helper = stackFrame.getHelper();

        if (VmUtils.verifyAssertions()) {
            VmUtils._assert(objectr.getSize() == helper.ADDRSIZE, "objectr size");
            VmUtils._assert(typer.getSize() == helper.ADDRSIZE, "typer size");
            VmUtils._assert(tmpr.getSize() == helper.ADDRSIZE, "tmpr size");
            VmUtils._assert(cntr.getSize() == BITS32, "cntr size");
        }

        if (!skipNullTest) {
            /* Is objectref null? */
            os.writeTEST(objectr, objectr);
            os.writeJCC(notInstanceOfLabel, X86Constants.JZ);
        }

        final int slotSize = helper.SLOTSIZE;
        final int asize = helper.ADDRSIZE;
        final int tibOffset = ObjectLayout.TIB_SLOT * slotSize;
        final int arrayLengthOffset = VmArray.LENGTH_OFFSET * slotSize;
        final int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;

        // TIB -> tmp
        os.writeMOV(asize, tmpr, objectr, tibOffset);
        // SuperClassesArray -> tmp
        os.writeMOV(asize, tmpr, tmpr, arrayDataOffset
            + (TIBLayout.SUPERCLASSES_INDEX * slotSize));
        // SuperClassesArray.length -> cntr
        os.writeMOV(BITS32, cntr, tmpr, arrayLengthOffset);
        // &superClassesArray[cnt-1] -> tmpr
//        if (os.isCode64()) {
//            // the MOV to cntr already zero-extends it, so no extension needed.
//            cntr = L1AHelper.get64BitReg(eContext, cntr);
//        }
        os.writeLEA(tmpr, tmpr, cntr, slotSize, arrayDataOffset - slotSize);

        os.setObjectRef(loopLabel);
        // cmp superClassesArray[index],type
        os.writeCMP(tmpr, 0, typer);
        // Is equal?
        os.writeJCC(trueLabel, X86Constants.JE);
        // index--
        os.writeLEA(tmpr, tmpr, -slotSize);
        // cnt--
        os.writeDEC(cntr);
        // if (cnt == 0)
        os.writeJCC(notInstanceOfLabel, X86Constants.JZ);
        // Goto loop
        os.writeJMP(loopLabel);

        // Not instanceof
        os.setObjectRef(notInstanceOfLabel);
    }

    @Override
    public void generateCodeFor(LookupswitchQuad<T> quad) {
        checkLabel(quad.getAddress());
        int[] matchValues = quad.getMatchValues();
        final int n = matchValues.length;
        final GPR keyr;
        Operand key = quad.getKey();
        if (key.getAddressingMode() == CONSTANT) {
            //todo optimize it
            os.writeMOV_Const(SR1, ((IntConstant) key).getValue());
            keyr = SR1;
        } else if (key.getAddressingMode() == REGISTER) {
            keyr = (GPR) ((RegisterLocation) ((Variable) key).getLocation()).getRegister();
        } else if (key.getAddressingMode() == STACK) {
            int displacement1 = ((StackLocation) ((Variable) key).getLocation()).getDisplacement();
            os.writeMOV(BITS32, SR1, X86Register.EBP, displacement1);
            keyr = SR1;
        } else {
            throw new IllegalArgumentException();
        }
        IRBasicBlock[] blocks = quad.getTargetBlocks();
        for (int i = 0; i < n; i++) {
            os.writeCMP_Const(keyr, matchValues[i]);
            os.writeJCC(getInstrLabel(blocks[i].getStartPC()), X86Constants.JE); // JE
        }
        os.writeJMP(getInstrLabel(blocks[n].getStartPC()));
    }

    @Override
    public void generateCodeFor(TableswitchQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // IMPROVE: check Jaos implementation
        Operand val = quad.getValue();
        IRBasicBlock[] blocks = quad.getTargetBlocks();
        int lowValue = quad.getLowValue();
        int highValue = quad.getHighValue();
        X86CompilerHelper helper = stackFrame.getHelper();

        final int n = blocks.length;
        // ANCHOR-L2-070 (CG-4a): the default target is the last entry of
        // targetBlocks (quad.getDefaultAddress() is a stale bytecode address
        // from translation time; fixupAddresses() renumbers block PCs, so only
        // block-relative labels resolve. helper.getInstrLabel() labels are
        // never positioned in the L2 flow).
        final Label defaultLabel = getInstrLabel(blocks[n - 1].getStartPC());
        if (false && (n > 4) && os.isCode32()) {
            // ANCHOR-L2-109: optimized jump-table path DISABLED. Its
            // hardcoded l12distance (12) never matches the emitted
            // CALL/POP/LEA/ADD/LEA/JMP length, which varies by key home
            // (CONSTANT/REGISTER/STACK) and displacement size -- the
            // (l2Ofs - l1Ofs) != l12distance guard throws in every binary
            // stream (text streams skip it, which is why census/oracle
            // never caught it; first victim: CharacterData00#
            // getDirectionality at image build). Reviving it needs a
            // label-difference LEA (l2-l1 as assembler expression), not a
            // constant. Until then every tableswitch uses the simple
            // CMP/JE chain below (correct for any n).
            // Optimized version.  Needs some overhead, so only useful for
            // larger tables.
            //counters.getCounter("tableswitch-opt").inc();
            final Label curInstrLabel = getInstrLabel(quad.getAddress());
            final Label l1 = new Label(curInstrLabel + "$$l1");
            final Label l2 = new Label(curInstrLabel + "$$l2");
            final int l12distance = os.isCode32() ? 12 : 23;
            final int l1Ofs;
            if (val.getAddressingMode() == CONSTANT) {
                //todo optimize it more
                int value = ((IntConstant) val).getValue();
                final GPR tmp = SR1;
                value -= lowValue;
                // If outsite low-high range, jump to default
                if (value >= n) {
                    os.writeJMP(defaultLabel);
                }
                // Get absolute address of l1 into S0. (do not use
                // stackMgr.writePOP!)
                os.writeCALL(l1);
                os.setObjectRef(l1);
                l1Ofs = os.getLength();
                os.writePOP(tmp);
                // Calculate absolute address of jumptable entry into S1
                os.writeLEA(tmp, tmp, value * helper.ADDRSIZE + l12distance);
                // Calculate absolute address of jump target
                os.writeADD(tmp, tmp, 0);
                os.writeLEA(tmp, tmp, 4); // Compensate for writeRelativeObject
                // difference
                // Jump to the calculated address
                os.writeJMP(tmp);
            } else if (val.getAddressingMode() == REGISTER) {
                GPR valr = (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister();
                final GPR tmp = SR1;
                if (lowValue != 0) {
                    os.writeSUB(valr, lowValue);
                }
                // If outsite low-high range, jump to default
                os.writeCMP_Const(valr, n);
                os.writeJCC(defaultLabel, X86Constants.JAE);



                // Get absolute address of l1 into S0. (do not use
                // stackMgr.writePOP!)
                os.writeCALL(l1);
                os.setObjectRef(l1);
                l1Ofs = os.getLength();
                os.writePOP(tmp);
                // Calculate absolute address of jumptable entry into S1
                os.writeLEA(tmp, tmp, valr, helper.ADDRSIZE, l12distance);
                // Calculate absolute address of jump target
                os.writeADD(tmp, tmp, 0);
                os.writeLEA(tmp, tmp, 4); // Compensate for writeRelativeObject
                // difference
                // Jump to the calculated address
                os.writeJMP(tmp);
            } else if (val.getAddressingMode() == STACK) {
                int vald = ((StackLocation) ((Variable) val).getLocation()).getDisplacement();
                final GPR tmp = SR1;
                if (lowValue != 0) {
                    os.writeSUB(BITS32, X86Register.EBP, vald, lowValue);
                }
                // If outsite low-high range, jump to default
                os.writeCMP_Const(BITS32, X86Register.EBP, vald, n);
                os.writeJCC(defaultLabel, X86Constants.JAE);



                // Get absolute address of l1 into S0. (do not use
                // stackMgr.writePOP!)
                os.writeCALL(l1);
                os.setObjectRef(l1);
                l1Ofs = os.getLength();
                os.writePOP(tmp);
                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                os.writePUSH(sr2);
                os.writeMOV(BITS32, sr2, X86Register.EBP, vald);
                // Calculate absolute address of jumptable entry into S1
                os.writeLEA(tmp, tmp, sr2, helper.ADDRSIZE, l12distance);
                os.writePOP(sr2);
                // Calculate absolute address of jump target
                os.writeADD(tmp, tmp, 0);
                os.writeLEA(tmp, tmp, 4); // Compensate for writeRelativeObject
                // difference
                // Jump to the calculated address
                os.writeJMP(tmp);
            } else {
                throw new IllegalArgumentException();
            }

            // Emit offsets relative to where they are emitted
            os.setObjectRef(l2);
            final int l2Ofs = os.getLength();
            if ((l2Ofs - l1Ofs) != l12distance) {
                if (!os.isTextStream()) {
                    throw new CompileError("l12distance must be "
                        + (l2Ofs - l1Ofs));
                }
            }

            for (int i = 0; i < n; i++) {
                os.writeRelativeObjectRef(getInstrLabel(blocks[i].getStartPC()));
            }
//            L1AHelper.releaseRegister(eContext, tmp);
        } else {
            // Space wasting, but simple implementation

//            counters.getCounter("tableswitch-nonopt").inc();
            GPR valr;
            if (val.getAddressingMode() == CONSTANT) {
                //todo optimize it
                os.writeMOV_Const(SR1, ((IntConstant) val).getValue());
                valr = SR1;
            } else if (val.getAddressingMode() == REGISTER) {
                valr = (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister();
            } else if (val.getAddressingMode() == STACK) {
                int displacement1 = ((StackLocation) ((Variable) val).getLocation()).getDisplacement();
                os.writeMOV(BITS32, SR1, X86Register.EBP, displacement1);
                valr = SR1;
            } else {
                throw new IllegalArgumentException();
            }
            for (int i = 0; i < n; i++) {
                os.writeCMP_Const(valr, lowValue + i);
                os.writeJCC(getInstrLabel(blocks[i].getStartPC()), X86Constants.JE); // JE
            }
            os.writeJMP(defaultLabel);
        }

//        val.release(eContext);
    }

    @Override
    public void generateCodeFor(MonitorenterQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        Operand op = quad.getOperand();
        // ANCHOR-L2-235: no ECX preserve below the monitor argument.
        if (op.getAddressingMode() == REGISTER) {
            os.writePUSH((GPR) ((RegisterLocation) ((Variable) op).getLocation()).getRegister());
        } else if (op.getAddressingMode() == STACK) {
            os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) op).getLocation()).getDisplacement());
        } else {
            throw new IllegalArgumentException();
        }
        // ANCHOR-L2-077 (CG-4f): EAX-result model (monitor calls return
        // normally; shared invokeJavaMethod happens to work for void, but
        // the uniform L2 shape is used). No ECX preserve: L2-235.
        callJavaMethod(stackFrame.getEntryPoints().getMonitorEnterMethod());
    }

    @Override
    public void generateCodeFor(MonitorexitQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        Operand op = quad.getOperand();
        // ANCHOR-L2-235: no ECX preserve below the monitor argument.
        if (op.getAddressingMode() == REGISTER) {
            os.writePUSH((GPR) ((RegisterLocation) ((Variable) op).getLocation()).getRegister());
        } else if (op.getAddressingMode() == STACK) {
            os.writePUSH(X86Register.EBP, ((StackLocation) ((Variable) op).getLocation()).getDisplacement());
        } else {
            throw new IllegalArgumentException();
        }
        // ANCHOR-L2-077 (CG-4f): see MonitorenterQuad above.
        callJavaMethod(stackFrame.getEntryPoints().getMonitorExitMethod());
    }

    @Override
    public void generateCodeFor(NewAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstClass clazz = quad.getType();
        Label label = getInstrLabel(quad.getAddress());
        writeResolveAndLoadClassToReg(clazz, SR1, label);
        /* Setup a call to SoftByteCodes.allocObject (no preserve: L2-235). */
        os.writePUSH(SR1); /* vmClass */
        os.writePUSH(-1); /* Size */
        // ANCHOR-L2-074 (CG-4c): EAX-result model (shared invokeJavaMethod
        // NPEs with L2's null stackMgr, B18). No ECX preserve: L2-235.
        callJavaMethod(stackFrame.getEntryPoints().getAllocObjectMethod());
        Variable lhs = quad.getLHS();
        if (lhs.getAddressingMode() == REGISTER) {
            os.writeMOV(BITS32, (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), X86Register.EAX);
        } else if (lhs.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(),
                X86Register.EAX);
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(ThrowQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        // Exception must be in EAX
        Operand op = quad.getOperand();
        if (op.getAddressingMode() == REGISTER) {
            GPR reg = (GPR) ((RegisterLocation) ((Variable) op).getLocation()).getRegister();
            if (reg != X86Register.EAX) {
                os.writeMOV(BITS32, X86Register.EAX, reg);
            }
        } else if (op.getAddressingMode() == STACK) {
            os.writeMOV(BITS32, X86Register.EAX, X86Register.EBP,
                ((StackLocation) ((Variable) op).getLocation()).getDisplacement());
        } else if (op.getAddressingMode() == TOPS) {
            // ANCHOR-L2-194: a handler whose FIRST instruction is athrow.
            // javac never emits that shape, but ProxyGenerator does: the
            // "catch (RuntimeException e) { throw e; }" fast path of a
            // generated proxy is `athrow` AT the handler pc with no astore,
            // so IRGenerator's pushFreshExceptionArgument leaves the operand
            // as the raw ExceptionArgument (TopStackLocation, mode TOPS).
            // The VM has already put the exception on the machine stack at
            // dispatch (X86StackFrame: lea esp,[ebp-ofs]; push eax), which is
            // exactly what VariableRefAssignQuad's TOPS arm consumes with a
            // POP -- and POP is what leaves ESP where the handler prologue
            // put it, so vm_athrow sees the frame it expects.
            os.writePOP(X86Register.EAX);
        } else if (op.getAddressingMode() == CONSTANT) {
            // aconst_null reaches here as IRGenerator.NULL_CONSTANT, i.e.
            // IntConstant(0). Materialise it in EAX exactly the way L1A's
            // BytecodeVisitor#visit_athrow does (ref.loadTo(EAX) for the
            // constant) so both compilers hand vm_athrow the same value.
            // findThrowableHandler then reports the null itself; see
            // tests/l2oracle/OPEN-BUGS.md for that separate pre-existing gap.
            if (!(op instanceof IntConstant)) {
                throw new IllegalArgumentException("ThrowQuad operand: class="
                    + op.getClass().getName() + " str=" + op
                    + " mode=" + op.getAddressingMode()
                    + " loc=" + (op instanceof Variable
                        ? String.valueOf(((Variable<T>) op).getLocation()) : "n/a"));
            }
            os.writeMOV_Const(X86Register.EAX, ((IntConstant) op).getValue());
        } else {
            // Only REGISTER/STACK/TOPS/CONSTANT are reachable; anything else
            // is a backend bug, and the operand has to be named (a bare
            // "IllegalArgumentException" once cost a whole investigation).
            throw new IllegalArgumentException("ThrowQuad operand: class="
                + op.getClass().getName() + " str=" + op
                + " mode=" + op.getAddressingMode()
                + " loc=" + (op instanceof Variable
                    ? String.valueOf(((Variable<T>) op).getLocation()) : "n/a"));
        }

        // Jump
        stackFrame.getHelper().writeJumpTableCALL(X86JumpTable.VM_ATHROW_IDX);
    }

    /**
     * Write code to resolve the given constant class (if needed) and load the
     * resolved class (VmType instance) into the given register.
     *
     * @param classRef
     * @param label
     */
    private void writeResolveAndLoadClassToReg(VmConstClass classRef, GPR dst, Label label) {
        // Resolve the class
        classRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmType type = classRef.getResolvedVmClass();

        // Load the class from the statics table
        X86CompilerHelper helper = stackFrame.getHelper();
        if (os.isCode32()) {
            helper.writeGetStaticsEntry(label, dst, type);
        } else {
            helper.writeGetStaticsEntry64(label, (X86Register.GPR64) dst, (VmSharedStaticsEntry) type);
        }
    }

    /**
     * Emit declaring-class initialization for a static field access
     * (ANCHOR-L2-075, CG-4d). Mirror of L1A writeInitializeClass; EDX doubles
     * as classReg+tmp (never allocated, no save needed). The slow-path CALL
     * is inside, so callers on fall-through paths must preserve caller-saved
     * ECX around this (they do).
     */
    /**
     * ANCHOR-L2-165: emit a shift that x86 requires to take its count in CL,
     * without breaking when the DESTINATION is ECX.
     *
     * Every shift arm used this shape:
     *
     *   if (count != ECX) { push ecx; mov ecx,count; SHIFT cl,dst; pop ecx; }
     *
     * which is right for any dst except ECX itself: there the push saves the
     * value, `mov ecx,count` makes ECX the count, the shift therefore operates
     * on the COUNT, and the pop restores the value unchanged -- so
     * `dst = dst << count` silently computes nothing (report 1.4, 12 arms).
     *
     * With dst == ECX the value must leave ECX before ECX becomes the count,
     * and the shifted value must come back. EAX is scratch (the pool is
     * ECX/EBX/ESI) and is provably not live here: at this point it can only
     * be an operand that was already consumed. The value is parked on the
     * stack and read back through ESP, so the sequence is correct even when
     * the count itself arrives in EAX.
     */
    private void writeShiftCountInCL(GPR dst, GPR count, int kind) {
        if (count == X86Register.ECX) {
            emitShiftCL(dst, kind);
            return;
        }
        if (dst != X86Register.ECX) {
            os.writePUSH(X86Register.ECX);
            os.writeMOV(BITS32, X86Register.ECX, count);
            emitShiftCL(dst, kind);
            os.writePOP(X86Register.ECX);
            return;
        }
        // dst == ECX, count elsewhere
        os.writePUSH(X86Register.ECX);            // park the value
        os.writeMOV(BITS32, X86Register.ECX, count);   // CL = count
        os.writeMOV(BITS32, SR1, X86Register.ESP, 0);  // scratch = value
        emitShiftCL(SR1, kind);                   // shift the scratch
        os.writeMOV(BITS32, X86Register.ECX, SR1);      // result -> dst
        os.writePOP(SR1);                         // restore EAX
    }

    /**
     * ANCHOR-L2-165: as {@link #writeShiftCountInCL(GPR, GPR, int)}, with the
     * count still in its frame slot. Same hazard when the destination is ECX:
     * staging the count into ECX would overwrite the value, so it is parked on
     * the stack and the shift runs in the scratch register.
     */
    private void writeShiftCountInCL(GPR dst, GPR countBase, int countDisp, int kind) {
        if (dst != X86Register.ECX) {
            os.writePUSH(X86Register.ECX);
            os.writeMOV(BITS32, X86Register.ECX, countBase, countDisp);
            emitShiftCL(dst, kind);
            os.writePOP(X86Register.ECX);
            return;
        }
        os.writePUSH(X86Register.ECX);
        os.writeMOV(BITS32, X86Register.ECX, countBase, countDisp);
        os.writeMOV(BITS32, SR1, X86Register.ESP, 0);
        emitShiftCL(SR1, kind);
        os.writeMOV(BITS32, X86Register.ECX, SR1);
        os.writePOP(SR1);
    }

    /** kind: 0 = SHL, 1 = SAR, 2 = SHR (x86 needs CL). */
    private void emitShiftCL(GPR dst, int kind) {
        if (kind == 0) {
            os.writeSAL_CL(dst);
        } else if (kind == 1) {
            os.writeSAR_CL(dst);
        } else {
            os.writeSHR_CL(dst);
        }
    }

    private void writeInitializeClass(VmConstFieldRef fieldRef, Label curInstrLabel) {
        final VmType<?> declClass = fieldRef.getResolvedVmField().getDeclaringClass();
        if (!declClass.isAlwaysInitialized()) {
            X86CompilerHelper helper = stackFrame.getHelper();
            if (os.isCode32()) {
                helper.writeGetStaticsEntry(new Label(curInstrLabel + "$$ic"), X86Register.EDX, declClass);
            } else {
                throw new IllegalArgumentException("64-bit statics init deferred (CG-5)");
            }
            helper.writeClassInitialize(curInstrLabel, X86Register.EDX, X86Register.EDX, declClass);
        }
    }

    /**
     * GC write barrier after a putfield of a reference (ANCHOR-L2-075, CG-4d).
     * Mirror of {@code X86CompilerHelper.writePutfieldWriteBarrier}, which
     * cannot be reused (L1-model invokeJavaMethod, B18). No-op unless the
     * active GC provides a barrier (same conditions as L1A). Values are
     * materialized to EAX/EDX (never allocated); no register is preserved
     * around the barrier call (ANCHOR-L2-235: ref putfield/putstatic are
     * call-like, ANCHOR-L2-204, so forcedSpills homes spanning values).
     */
    private void writeFieldBarrier(VmInstanceField field, Operand ref, Operand val) {
        X86CompilerHelper helper = stackFrame.getHelper();
        if (field.isPrimitive() || !helper.needsWriteBarrier() || !field.isObjectRef()) {
            return;
        }
        loadBarrierOperand(ref, X86Register.EAX);
        loadBarrierOperand(val, X86Register.EDX);
        os.writeMOV_Const(X86Register.ECX, stackFrame.getEntryPoints().getWriteBarrier());
        os.writePUSH(X86Register.ECX);
        os.writePUSH(X86Register.EAX);
        os.writePUSH(field.getOffset());
        os.writePUSH(X86Register.EDX);
        callJavaMethod(stackFrame.getEntryPoints().getPutfieldWriteBarrier());
    }

    /**
     * GC write barrier after a putstatic of a reference (ANCHOR-L2-075, CG-4d).
     * Mirror of {@code X86CompilerHelper.writePutstaticWriteBarrier} (same
     * four pushes: wb, shared-flag, statics index, value).
     */
    private void writeStaticBarrier(VmStaticField field, Operand val) {
        X86CompilerHelper helper = stackFrame.getHelper();
        if (field.isPrimitive() || !helper.needsWriteBarrier() || !field.isObjectRef()) {
            return;
        }
        loadBarrierOperand(val, X86Register.EDX);
        os.writeMOV_Const(X86Register.ECX, stackFrame.getEntryPoints().getWriteBarrier());
        os.writePUSH(X86Register.ECX);
        if (field.isShared()) {
            os.writePUSH(1); // shared = true
            os.writePUSH(field.getSharedStaticsIndex());
        } else {
            os.writePUSH(0); // shared = false
            os.writePUSH(field.getIsolatedStaticsIndex());
        }
        os.writePUSH(X86Register.EDX);
        callJavaMethod(stackFrame.getEntryPoints().getPutstaticWriteBarrier());
    }

    /**
     * GC write barrier after an aastore of a reference (ANCHOR-L2-075, CG-4d;
     * completes CG-4b). Mirror of {@code writeArrayStoreWriteBarrier}.
     */
    private void writeArrayBarrier(Operand ref, Operand index, Operand val) {
        X86CompilerHelper helper = stackFrame.getHelper();
        if (!helper.needsWriteBarrier()) {
            return;
        }
        loadBarrierOperand(ref, X86Register.EAX);
        loadBarrierOperand(index, X86Register.EDX);
        loadBarrierOperand(val, X86Register.EBX);
        os.writeMOV_Const(X86Register.ECX, stackFrame.getEntryPoints().getWriteBarrier());
        os.writePUSH(X86Register.ECX);
        os.writePUSH(X86Register.EAX);
        os.writePUSH(X86Register.EDX);
        os.writePUSH(X86Register.EBX);
        callJavaMethod(stackFrame.getEntryPoints().getArrayStoreWriteBarrier());
    }

    /**
     * Materialize a barrier operand (register, spill or null constant) into a
     * free register for the sequences above.
     */
    private void loadBarrierOperand(Operand op, GPR dst) {
        if (op.getAddressingMode() == REGISTER) {
            GPR src = (GPR) ((RegisterLocation) ((Variable) op).getLocation()).getRegister();
            if (src != dst) {
                os.writeMOV(BITS32, dst, src);
            }
        } else if (op.getAddressingMode() == STACK) {
            int disp = ((StackLocation) ((Variable) op).getLocation()).getDisplacement();
            os.writeMOV(BITS32, dst, X86Register.EBP, disp);
        } else if (op.getAddressingMode() == CONSTANT) {
            // Only null constants occur here; anything else fails loud below.
            os.writeMOV_Const(dst, ((IntConstant) op).getValue());
        } else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void generateCodeFor(StaticRefAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        VmConstFieldRef fieldRef = quad.getRHS().getFiledRef();
        final Label curInstrLabel = getInstrLabel(quad.getAddress());
        fieldRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final int type = JvmType.SignatureToType(fieldRef.getSignature());
        final VmStaticField sf = (VmStaticField) fieldRef.getResolvedVmField();

        // Initialize if needed (JLS 12.4; slow path CALLs; no preserve: L2-235).
        if (!sf.getDeclaringClass().isAlwaysInitialized()) {
            writeInitializeClass(fieldRef, curInstrLabel);
        }

        // Get static field object
//        if (JvmType.isFloat(type)) {
//            final boolean is32bit = !fieldRef.isWide();
//            if (sf.isShared()) {
//                stackFrame.getHelper().writeGetStaticsEntryToFPU(curInstrLabel, (VmSharedStaticsEntry) sf, is32bit);
//            } else {
//                final GPR tmp = (GPR) L1AHelper.requestRegister(eContext,
//                    JvmType.REFERENCE, false);
//                helper.writeGetStaticsEntryToFPU(curInstrLabel,
//                    (VmIsolatedStaticsEntry) sf, is32bit, tmp);
//                L1AHelper.releaseRegister(eContext, tmp);
//            }
//            final Item result = ifac.createFPUStack(type);
//            pushFloat(result);
//            vstack.push(result);
//        } else
        if (!fieldRef.isWide()) {
            //final WordItem result = L1AHelper.requestWordRegister(eContext, type, false);
            Variable<T> lhs = quad.getLHS();
            //final GPR resultr = lhs result.getRegister();
            if (os.isCode32() || (type != JvmType.REFERENCE)) {
                if (sf.isShared()) {
                    if (lhs.getAddressingMode() == REGISTER) {
                        stackFrame.getHelper().writeGetStaticsEntry(curInstrLabel,
                            (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), sf);
                    } else if (lhs.getAddressingMode() == STACK) {
                        // ANCHOR-L2-075 (CG-4d): spilled destination (was a
                        // silent no-op). Floats ride the int path: exact bits.
                        int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
                        stackFrame.getHelper().writeGetStaticsEntry(curInstrLabel, SR1, sf);
                        os.writeMOV(BITS32, X86Register.EBP, disp, SR1);
                    } else {
                        throw new IllegalArgumentException();
                    }
                } else {
                    if (lhs.getAddressingMode() == REGISTER) {
                        // ANCHOR-L2-075 (CG-4d): tmp EDX (was hardcoded ESI,
                        // which may hold a live allocated value -- B19).
                        stackFrame.getHelper().writeGetStaticsEntry(curInstrLabel,
                            (GPR) ((RegisterLocation) lhs.getLocation()).getRegister(), sf,
                            X86Register.EDX);
                    } else if (lhs.getAddressingMode() == STACK) {
                        // ANCHOR-L2-075 (CG-4d): spilled destination.
                        int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
                        stackFrame.getHelper().writeGetStaticsEntry(curInstrLabel, SR1, sf,
                            X86Register.EDX);
                        os.writeMOV(BITS32, X86Register.EBP, disp, SR1);
                    } else {
                        throw new IllegalArgumentException();
                    }
                }
            } else {
                throw new IllegalArgumentException("64-bit reference statics deferred (CG-5)");
            }
        } else {
            // ANCHOR-L2-075 (CG-4d): wide statics (long/double spill halves).
            Variable<T> lhsW = quad.getLHS();
            if (lhsW.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                throw new IllegalArgumentException("Wide static to register");
            }
            int dispW = ((StackLocation) lhsW.getLocation()).getDisplacement();
            int dispLoW = dispW - stackFrame.getHelper().SLOTSIZE;
            if (sf.isShared()) {
                stackFrame.getHelper().writeGetStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                    (VmSharedStaticsEntry) sf);
            } else {
                stackFrame.getHelper().writeGetStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                    (VmIsolatedStaticsEntry) sf);
            }
            os.writeMOV(BITS32, X86Register.EBP, dispLoW, SR1);
            os.writeMOV(BITS32, X86Register.EBP, dispW, X86Register.EDX);
        }
    }

    public void generateCodeFor(StaticRefStoreQuad<T> quad) {
        checkLabel(quad.getAddress());
        final Label curInstrLabel = getInstrLabel(quad.getAddress());
        VmConstFieldRef fieldRef = quad.getField().getFiledRef();
        fieldRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final int type = JvmType.SignatureToType(fieldRef.getSignature());
        final VmStaticField sf = (VmStaticField) fieldRef.getResolvedVmField();

        // Initialize if needed (JLS 12.4; slow path CALLs; no preserve: L2-235).
        if (!sf.getDeclaringClass().isAlwaysInitialized()) {
            writeInitializeClass(fieldRef, curInstrLabel);
        }

        if (!fieldRef.isWide()) {

            if (os.isCode32() || (type != JvmType.REFERENCE)) {
                if (sf.isShared()) {
                    if (quad.getOperand().getAddressingMode() == REGISTER) {
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel,
                            (GPR) ((RegisterLocation) ((Variable) quad.getOperand()).getLocation()).getRegister(), sf);
                    } else if (quad.getOperand().getAddressingMode() == STACK) {
                        // ANCHOR-L2-075 (CG-4d): spilled value (was silent no-op).
                        int disp = ((StackLocation) ((Variable) quad.getOperand()).getLocation())
                            .getDisplacement();
                        os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel, SR1, sf);
                    } else if (quad.getOperand().getAddressingMode() == CONSTANT
                        && (quad.getOperand() instanceof IntConstant
                            || quad.getOperand() instanceof FloatConstant)) {
                        // ANCHOR-L2-094: folded int/null constant via SR1;
                        // ANCHOR-L2-179 (NEW-3): a 32-bit putstatic also
                        // carries FloatConstant -- java.awt.font.TextMeasurer
                        // <clinit> does "ldc 2.1f; putstatic float" and the
                        // IntConstant-only test threw IAE at 6889.
                        os.writeMOV_Const(SR1, constBits32(quad.getOperand()));
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel, SR1, sf);
                    } else {
                        throw new IllegalArgumentException();
                    }
                } else {
                    if (quad.getOperand().getAddressingMode() == REGISTER) {
                        // ANCHOR-L2-075 (CG-4d): tmp EDX (was hardcoded ESI -- B19).
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel,
                            (GPR) ((RegisterLocation) ((Variable) quad.getOperand()).getLocation()).getRegister(),
                            sf, X86Register.EDX);
                    } else if (quad.getOperand().getAddressingMode() == STACK) {
                        // ANCHOR-L2-075 (CG-4d): spilled value.
                        int disp = ((StackLocation) ((Variable) quad.getOperand()).getLocation())
                            .getDisplacement();
                        os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel, SR1, sf,
                            X86Register.EDX);
                    } else if (quad.getOperand().getAddressingMode() == CONSTANT
                        && (quad.getOperand() instanceof IntConstant
                            || quad.getOperand() instanceof FloatConstant)) {
                        // ANCHOR-L2-094 / ANCHOR-L2-179 (NEW-3): int, null and
                        // float immediates all store as a raw 32-bit move.
                        os.writeMOV_Const(SR1, constBits32(quad.getOperand()));
                        stackFrame.getHelper().writePutStaticsEntry(curInstrLabel, SR1, sf,
                            X86Register.EDX);
                    } else {
                        throw new IllegalArgumentException();
                    }
                }
            } else {
                throw new IllegalArgumentException("64-bit reference statics deferred (CG-5)");
            }
            writeStaticBarrier(sf, quad.getOperand());
        } else {
            // ANCHOR-L2-075 (CG-4d): wide statics from spill halves.
            Operand val = quad.getOperand();
            if (val.getAddressingMode() == CONSTANT
                && (val instanceof LongConstant || val instanceof DoubleConstant)) {
                // ANCHOR-L2-095: folded wide constant (copy-prop/ldc); halves
                // as immediates, low word first (long layout).
                long bits;
                if (val instanceof LongConstant) {
                    bits = ((LongConstant) val).getValue();
                } else {
                    bits = Double.doubleToRawLongBits(((DoubleConstant) val).getValue());
                }
                os.writeMOV_Const(SR1, (int) (bits & 0xFFFFFFFFL));
                os.writeMOV_Const(X86Register.EDX, (int) ((bits >>> 32) & 0xFFFFFFFFL));
                // ANCHOR-L2-149: the wide-CONSTANT arm fell off the end here,
                // silently leaving the static at its default. Store both
                // halves like the STACK arm below (which was already right).
                if (sf.isShared()) {
                    stackFrame.getHelper().writePutStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                        (VmSharedStaticsEntry) sf);
                } else {
                    os.writePUSH(X86Register.EBX);
                    stackFrame.getHelper().writePutStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                        (VmIsolatedStaticsEntry) sf, X86Register.EBX);
                    os.writePOP(X86Register.EBX);
                }
            } else if (val.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                throw new IllegalArgumentException("Wide static from register");
            } else {
            int disp = ((StackLocation) ((Variable) val).getLocation()).getDisplacement();
            int dispLo = disp - stackFrame.getHelper().SLOTSIZE;
            os.writeMOV(BITS32, SR1, X86Register.EBP, dispLo);
            os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, disp);
            if (sf.isShared()) {
                stackFrame.getHelper().writePutStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                    (VmSharedStaticsEntry) sf);
            } else {
                os.writePUSH(X86Register.EBX);
                stackFrame.getHelper().writePutStaticsEntry64(curInstrLabel, SR1, X86Register.EDX,
                    (VmIsolatedStaticsEntry) sf, X86Register.EBX);
                os.writePOP(X86Register.EBX);
            }
            }
        }

    }

    /**
     * ANCHOR-L2-181: write a just-loaded constant-null field value into the
     * quad's destination. A getfield destination may live in a register or a
     * frame slot, and both must be written so the quad's contract ("the LHS is
     * defined") holds even on a path where the null-trap load does not fault.
     * <p/>
     * {@code delta} is added to the destination's displacement. It is 0 for a
     * narrow field and for the HIGH half of a wide field, and
     * {@code -SLOTSIZE} for the LOW half: this frame uses the high-base spill
     * convention (ANCHOR-L2-075/082 -- "spill halves [d-SLOT]=LSB"), so the
     * location's displacement is the address of the MSB, not of the value's
     * first word. ANCHOR-L2-186: the first cut used +4 for the high half,
     * which put it at {@code [EBP+0]} (the saved frame pointer) and was caught
     * by {@code X86BinaryAssembler.testDst} during the bootimage AOT compile.
     */
    private void writeConstNullFieldResult(GPR src, Variable dest, int delta) {
        if (dest.getAddressingMode() == REGISTER) {
            if (delta != 0) {
                // Wide values always spill; the normal path throws here too.
                throw new IllegalArgumentException("Wide const-null field to "
                    + dest.getAddressingMode());
            }
            final GPR destr =
                (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
            os.writeMOV(BITS32, destr, src);
        } else if (dest.getAddressingMode() == STACK) {
            final int destd =
                ((StackLocation) dest.getLocation()).getDisplacement() + delta;
            os.writeMOV(BITS32, X86Register.EBP, destd, src);
        } else {
            throw new IllegalArgumentException("Const-null field to "
                + dest.getAddressingMode());
        }
    }

    @Override
    public void generateCodeFor(RefAssignQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstFieldRef fieldRef = quad.getFieldRef();
        fieldRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmField field = fieldRef.getResolvedVmField();
        if (field.isStatic()) {
            throw new IncompatibleClassChangeError(
                "getfield called on static field " + fieldRef.getName());
        }
        final VmInstanceField inf = (VmInstanceField) field;
        final int fieldOffset = inf.getOffset();
        final int type = JvmType.SignatureToType(fieldRef.getSignature());
        final boolean isfloat = JvmType.isFloat(type);

        Variable dest = quad.getLHS();

        if (quad.getRef().getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-075 (CG-4d): only null reaches here; fault exactly
            // like L1A's trap model (no explicit null check anywhere).
            Operand refOp = quad.getRef();
            if (!(refOp instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-null constant ref: " + refOp);
            }
            os.writeMOV_Const(SR1, ((IntConstant) refOp).getValue());
            // ANCHOR-L2-181: the load below faults, but the quad's
            // DESTINATION must still be written. It was not: the loaded value
            // was discarded and the method returned whatever happened to be in
            // the result slot -- an undefined value on any path where the trap
            // does not fire. Reproducer: `return ((Holder) null).f;`, which
            // javac compiles to `aconst_null; getfield f:I`; L2Dump of the old
            // emission was `mov eax,0; mov eax,[eax]` followed by
            // `mov eax,dword esi` -- reading a slot this method never wrote.
            // Write the destination the same way the normal path below does.
            //
            // ANCHOR-L2-186: the HIGH half must be read while SR1 still holds
            // the BASE. The first cut emitted the low load first and then read
            // `[SR1 + fieldOffset + 4]`, i.e. it indexed off the value just
            // loaded instead of off null -- `mov eax,[eax+8]; mov ebx,[eax+12]`
            // for a long at offset 8. Reachable only where the null trap does
            // not fire, but it is the same defect A8 was: an address computed
            // from the wrong register, with no diagnostic.
            if (fieldRef.isWide()) {
                final GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                os.writePUSH(sr2);
                os.writeMOV(BITS32, sr2, SR1, fieldOffset + 4);
                writeConstNullFieldResult(sr2, dest, 0);
                os.writePOP(sr2);
            }
            os.writeMOV(BITS32, SR1, SR1, fieldOffset);
            writeConstNullFieldResult(SR1, dest,
                fieldRef.isWide() ? -stackFrame.getHelper().SLOTSIZE : 0);
            return;
        }
        Variable ref = (Variable) quad.getRef();

        // get field
        if (!fieldRef.isWide()) {
            if (isfloat) {
                // ANCHOR-L2-075 (CG-4d): float loads (dest always spills
                // post-pinning; a register dest is unreachable).
                if (dest.getAddressingMode() == REGISTER) {
                    throw new IllegalArgumentException("Float field to register");
                } else if (dest.getAddressingMode() == STACK) {
                    int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                    if (ref.getAddressingMode() == REGISTER) {
                        GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                        os.writeFLD32(refr, fieldOffset);
                    } else if (ref.getAddressingMode() == STACK) {
                        int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                        os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                        os.writeFLD32(SR1, fieldOffset);
                    } else {
                        throw new IllegalArgumentException();
                    }
                    os.writeFSTP32(X86Register.EBP, destd);
                } else {
                    throw new IllegalArgumentException();
                }
            } else {
                final char fieldType = field.getSignature().charAt(0);
                //todo check 8bits support for registers
                switch (fieldType) {
                    case 'Z': { // boolean
                        if (dest.getAddressingMode() == REGISTER) {
                            GPR destr = (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVZX(destr, refr, fieldOffset, BITS8);
                            } else if (ref.getAddressingMode() == STACK) {
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVZX(destr, SR1, fieldOffset, BITS8);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else if (dest.getAddressingMode() == STACK) {
                            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVZX(SR1, refr, fieldOffset, BITS8);
                                os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                            } else if (ref.getAddressingMode() == STACK) {
                                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                                os.writePUSH(sr2);
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVZX(sr2, SR1, fieldOffset, BITS8);
                                os.writeMOV(BITS32, X86Register.EBP, destd, sr2);
                                os.writePOP(sr2);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else {
                            throw new IllegalArgumentException();
                        }
                        break;
                    }
                    case 'B': { // byte
                        if (dest.getAddressingMode() == REGISTER) {
                            GPR destr = (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVSX(destr, refr, fieldOffset, BITS8);
                            } else if (ref.getAddressingMode() == STACK) {
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVSX(destr, SR1, fieldOffset, BITS8);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else if (dest.getAddressingMode() == STACK) {
                            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVSX(SR1, refr, fieldOffset, BITS8);
                                os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                            } else if (ref.getAddressingMode() == STACK) {
                                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                                os.writePUSH(sr2);
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVSX(sr2, SR1, fieldOffset, BITS8);
                                os.writeMOV(BITS32, X86Register.EBP, destd, sr2);
                                os.writePOP(sr2);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else {
                            throw new IllegalArgumentException();
                        }
                        break;
                    }
                    case 'C': { // char
                        if (dest.getAddressingMode() == REGISTER) {
                            GPR destr = (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVZX(destr, refr, fieldOffset, BITS16);
                            } else if (ref.getAddressingMode() == STACK) {
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVZX(destr, SR1, fieldOffset, BITS16);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else if (dest.getAddressingMode() == STACK) {
                            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVZX(SR1, refr, fieldOffset, BITS16);
                                os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                            } else if (ref.getAddressingMode() == STACK) {
                                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                                os.writePUSH(sr2);
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVZX(sr2, SR1, fieldOffset, BITS16);
                                os.writeMOV(BITS32, X86Register.EBP, destd, sr2);
                                os.writePOP(sr2);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else {
                            throw new IllegalArgumentException();
                        }
                        break;
                    }
                    case 'S': { // short
                        if (dest.getAddressingMode() == REGISTER) {
                            GPR destr = (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVSX(destr, refr, fieldOffset, BITS16);
                            } else if (ref.getAddressingMode() == STACK) {
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVSX(destr, SR1, fieldOffset, BITS16);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else if (dest.getAddressingMode() == STACK) {
                            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOVSX(SR1, refr, fieldOffset, BITS16);
                                os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                            } else if (ref.getAddressingMode() == STACK) {
                                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                                os.writePUSH(sr2);
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOVSX(sr2, SR1, fieldOffset, BITS16);
                                os.writeMOV(BITS32, X86Register.EBP, destd, sr2);
                                os.writePOP(sr2);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else {
                            throw new IllegalArgumentException();
                        }
                        break;
                    }
                    case 'I': // int
                    case 'L': // Object
                    case '[': { // array
                        if (dest.getAddressingMode() == REGISTER) {
                            GPR destr = (GPR) ((RegisterLocation) dest.getLocation()).getRegister();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOV(BITS32, destr, refr, fieldOffset);
                            } else if (ref.getAddressingMode() == STACK) {
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOV(BITS32, destr, SR1, fieldOffset);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else if (dest.getAddressingMode() == STACK) {
                            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
                            if (ref.getAddressingMode() == REGISTER) {
                                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                                os.writeMOV(BITS32, SR1, refr, fieldOffset);
                                os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                            } else if (ref.getAddressingMode() == STACK) {
                                GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                                os.writePUSH(sr2);
                                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                                os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                                os.writeMOV(BITS32, sr2, SR1, fieldOffset);
                                os.writeMOV(BITS32, X86Register.EBP, destd, sr2);
                                os.writePOP(sr2);
                            } else {
                                throw new IllegalArgumentException();
                            }
                        } else {
                            throw new IllegalArgumentException();
                        }
                        break;
                    }
                    default:
                        throw new IllegalArgumentException("Unknown fieldType " + fieldType);
                }
            }
        } else {
            // ANCHOR-L2-075 (CG-4d): wide instance fields. Field halves live
            // [off+0]=LSB (L1A MSB/LSB shape); spill halves [d-SLOT]=LSB.
            // EDX holds the ref (SR1 is the data temp; both free).
            if (dest.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                throw new IllegalArgumentException("Wide field to register");
            }
            int destd = ((StackLocation) dest.getLocation()).getDisplacement();
            int destLo = destd - stackFrame.getHelper().SLOTSIZE;
            if (ref.getAddressingMode() == REGISTER) {
                GPR refr = (GPR) ((RegisterLocation) ref.getLocation()).getRegister();
                if (type == JvmType.LONG) {
                    // Field halves [off+0]=LSB, [off+4]=MSB (L1A shape).
                    os.writeMOV(BITS32, SR1, refr, fieldOffset);
                    os.writeMOV(BITS32, X86Register.EBP, destLo, SR1);
                    os.writeMOV(BITS32, SR1, refr, fieldOffset + 4);
                    os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                } else {
                    os.writeFLD64(refr, fieldOffset);
                    // ANCHOR-L2-082: high-base spill convention (see DADD).
                    os.writeFSTP64(X86Register.EBP, destd - stackFrame.getHelper().SLOTSIZE);
                }
            } else if (ref.getAddressingMode() == STACK) {
                int disp = ((StackLocation) ref.getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, disp);
                if (type == JvmType.LONG) {
                    os.writeMOV(BITS32, SR1, X86Register.EDX, fieldOffset);
                    os.writeMOV(BITS32, X86Register.EBP, destLo, SR1);
                    os.writeMOV(BITS32, SR1, X86Register.EDX, fieldOffset + 4);
                    os.writeMOV(BITS32, X86Register.EBP, destd, SR1);
                } else {
                    os.writeFLD64(X86Register.EDX, fieldOffset);
                    // ANCHOR-L2-082: high-base spill convention (see DADD).
                    os.writeFSTP64(X86Register.EBP, destd - stackFrame.getHelper().SLOTSIZE);
                }
            } else {
                throw new IllegalArgumentException();
            }
        }
    }

    @Override
    public void generateCodeFor(RefStoreQuad<T> quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstFieldRef fieldRef = quad.getFieldRef();
        fieldRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmField field = fieldRef.getResolvedVmField();
        if (field.isStatic()) {
            throw new IncompatibleClassChangeError(
                "getfield called on static field " + fieldRef.getName());
        }
        final VmInstanceField inf = (VmInstanceField) field;
        final int offset = inf.getOffset();
        final boolean wide = fieldRef.isWide();

        // Get operands
//        final Item val = vstack.pop();
//        assertCondition(val.getCategory() == ((wide) ? 2 : 1),
//            "category mismatch");

        Operand ref = quad.getRef();
        Operand val = quad.getValue();

        if (ref.getAddressingMode() == CONSTANT) {
            // ANCHOR-L2-075 (CG-4d): only null reaches here; fault exactly
            // like L1A's trap model.
            if (!(ref instanceof IntConstant)) {
                throw new IllegalArgumentException("Non-null constant ref: " + ref);
            }
            // ANCHOR-L2-181: this arm used to LOAD from the null address and
            // return, so a putfield stored nothing at all and the value
            // operand was silently dropped. Reproducer:
            // `((Holder) null).f = v;`, which javac compiles to
            // `aconst_null; putfield f:I`; L2Dump of the old emission was
            // `mov eax,0; mov eax,[eax]` then a jump to the footer. Emit the
            // store the quad actually means. It still faults at [0+offset]
            // under the null-trap model, so behaviour is unchanged where the
            // trap fires -- but the quad is now correct where it would not.
            os.writeMOV_Const(SR1, ((IntConstant) ref).getValue());
            // SR1 now holds the null base; the store forms below are the same
            // ones the normal path uses, with SR1 preloaded instead of a
            // ref register. Note writeMOV(size, base, disp, src) is a STORE.
            final int vsize = wide ? X86Constants.BITS64 : X86Constants.BITS32;
            if (val.getAddressingMode() == CONSTANT) {
                // ANCHOR-L2-186: this branch passed constBits32(val) as the
                // OPERAND SIZE of writeMOV_Const(size, base, disp, imm), i.e.
                // it stored the value where the size belongs. Measured with
                // L2Dump on t.NullPutConst, all four shapes failed to compile:
                //   ((NField) null).f = 5   -> IllegalArgumentException
                //                               Invalid operand size 5
                //   ((NField) null).o = null-> IllegalArgumentException
                //                               Invalid operand size 0
                //   ((NField) null).g = 7L  -> ClassCastException LongConstant
                //   ((NField) null).d = 1.5 -> ClassCastException DoubleConstant
                // i.e. EVERY constant-valued null-base putfield emitted no code
                // at all, which is worse than the A8 behaviour this arm was
                // written to fix. The guarded probe took an int PARAMETER, so
                // it exercised the REGISTER/STACK arms and never this one.
                // The sizes below mirror the normal path (Z/B -> 8, S/C -> 16,
                // I/F -> 32, J/D -> two 32-bit halves).
                if (wide) {
                    final long bits;
                    if (val instanceof LongConstant) {
                        bits = ((LongConstant) val).getValue();
                    } else if (val instanceof DoubleConstant) {
                        bits = Double.doubleToRawLongBits(((DoubleConstant) val).getValue());
                    } else {
                        throw new IllegalArgumentException(
                            "Wide const-null putfield of " + val);
                    }
                    os.writeMOV_Const(BITS32, SR1, offset, (int) (bits & 0xFFFFFFFFL));
                    os.writeMOV_Const(BITS32, SR1, offset + 4,
                        (int) ((bits >>> 32) & 0xFFFFFFFFL));
                } else {
                    final char ft = field.getSignature().charAt(0);
                    final int csize = (ft == 'Z' || ft == 'B') ? X86Constants.BITS8
                        : (ft == 'S' || ft == 'C') ? X86Constants.BITS16
                        : X86Constants.BITS32;
                    os.writeMOV_Const(csize, SR1, offset, constBits32(val));
                }
            } else if (val.getAddressingMode() == REGISTER) {
                final GPR valr = (GPR) ((RegisterLocation)
                    ((Variable) val).getLocation()).getRegister();
                if (valr == SR1) {
                    // the value IS the base: stage it through a pushed scratch
                    final GPR sr2 = SR1 == X86Register.EAX
                        ? X86Register.EBX : X86Register.EAX;
                    os.writePUSH(sr2);
                    os.writeMOV(vsize, sr2, SR1);
                    os.writeMOV(vsize, SR1, offset, sr2);
                    os.writePOP(sr2);
                } else {
                    os.writeMOV(vsize, SR1, offset, valr);
                }
            } else if (val.getAddressingMode() == STACK) {
                final int vald = ((StackLocation)
                    ((Variable) val).getLocation()).getDisplacement();
                final GPR sr2 = SR1 == X86Register.EAX
                    ? X86Register.EBX : X86Register.EAX;
                os.writePUSH(sr2);
                os.writeMOV(BITS32, sr2, X86Register.EBP, vald);
                os.writeMOV(vsize, SR1, offset, sr2);
                os.writePOP(sr2);
            } else {
                throw new IllegalArgumentException("Const-null putfield of "
                    + val.getAddressingMode());
            }
            return;
        }

        if (!wide) {
            final char fieldType = field.getSignature().charAt(0);
            // Store field
            switch (fieldType) {
                case 'Z': // boolean
                case 'B': // byte
                    //todo 8bits support wval.loadToBITS8GPR(eContext);
                    if (ref.getAddressingMode() == REGISTER) {
                        GPR refr = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV_Const(BITS8, refr, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            // ANCHOR-L2-084: byte source via SR1 (EAX); the
                            // value register may lack a low byte (ESI/...).
                            os.writeMOV(BITS32, SR1,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                            os.writeMOV(BITS8, refr, offset, SR1);
                        } else if (val.getAddressingMode() == STACK) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS8, refr, offset, SR1);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else if (ref.getAddressingMode() == STACK) {
                        int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV_Const(BITS8, SR1, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            // ANCHOR-L2-084: SR1 holds the ref here; use a
                            // pushed scratch with a low byte (EBX/EAX).
                            GPR sr2b = X86Register.EBX;
                            os.writePUSH(sr2b);
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS32, sr2b,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                            os.writeMOV(BITS8, SR1, offset, sr2b);
                            os.writePOP(sr2b);
                        } else if (val.getAddressingMode() == STACK) {
                            GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                            os.writePUSH(sr2);
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS32, sr2, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS8, SR1, offset, sr2);
                            os.writePOP(sr2);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else {
                        throw new IllegalArgumentException();
                    }
                    break;
                case 'C': // char
                case 'S': // short
                    if (ref.getAddressingMode() == REGISTER) {
                        GPR refr = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV_Const(BITS16, refr, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            os.writeMOV(BITS16, refr, offset,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                        } else if (val.getAddressingMode() == STACK) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS16, refr, offset, SR1);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else if (ref.getAddressingMode() == STACK) {
                        int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV_Const(BITS16, SR1, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS16, SR1, offset,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                        } else if (val.getAddressingMode() == STACK) {
                            GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                            os.writePUSH(sr2);
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS32, sr2, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS16, SR1, offset, sr2);
                            os.writePOP(sr2);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else {
                        throw new IllegalArgumentException();
                    }
                    break;
                case 'F': // float
                case 'I': // int
                case 'L': // Object
                case '[': // array
                    if (ref.getAddressingMode() == REGISTER) {
                        GPR refr = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV_Const(BITS32, refr, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            os.writeMOV(BITS32, refr, offset,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                        } else if (val.getAddressingMode() == STACK) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS32, refr, offset, SR1);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else if (ref.getAddressingMode() == STACK) {
                        int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
                        if (val.getAddressingMode() == CONSTANT) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV_Const(BITS32, SR1, offset, constBits32(val));
                        } else if (val.getAddressingMode() == REGISTER) {
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS32, SR1, offset,
                                (GPR) ((RegisterLocation) ((Variable) val).getLocation()).getRegister());
                        } else if (val.getAddressingMode() == STACK) {
                            GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
                            os.writePUSH(sr2);
                            os.writeMOV(BITS32, SR1, X86Register.EBP, disp);
                            os.writeMOV(BITS32, sr2, X86Register.EBP,
                                ((StackLocation) ((Variable) val).getLocation()).getDisplacement());
                            os.writeMOV(BITS32, SR1, offset, sr2);
                            os.writePOP(sr2);
                        } else {
                            throw new IllegalArgumentException();
                        }
                    } else {
                        throw new IllegalArgumentException();
                    }
                    break;
                default:
                    throw new IllegalArgumentException("Unknown fieldType: " + fieldType);
            }
            // Writebarrier (L1A parity; no-op unless the GC provides one).
            writeFieldBarrier(inf, ref, val);
        } else {
            // ANCHOR-L2-075 (CG-4d): wide stores from spill halves/qword.
            // EDX holds the ref (SR1 is the data temp; both free).
            GPR refrW;
            if (ref.getAddressingMode() == REGISTER) {
                refrW = (GPR) ((RegisterLocation) ((Variable) ref).getLocation()).getRegister();
            } else if (ref.getAddressingMode() == STACK) {
                int disp = ((StackLocation) ((Variable) ref).getLocation()).getDisplacement();
                os.writeMOV(BITS32, X86Register.EDX, X86Register.EBP, disp);
                refrW = X86Register.EDX;
            } else {
                throw new IllegalArgumentException();
            }
            if (val.getAddressingMode() == CONSTANT
                && (val instanceof LongConstant || val instanceof DoubleConstant)) {
                // ANCHOR-L2-097: folded wide constant (copy-prop/ldc); halves
                // as immediates, lo-first (heap layout, like LONG above).
                long bits;
                if (val instanceof LongConstant) {
                    bits = ((LongConstant) val).getValue();
                } else {
                    bits = Double.doubleToRawLongBits(((DoubleConstant) val).getValue());
                }
                os.writeMOV_Const(BITS32, refrW, offset, (int) (bits & 0xFFFFFFFFL));
                os.writeMOV_Const(BITS32, refrW, offset + 4, (int) ((bits >>> 32) & 0xFFFFFFFFL));
            } else if (val.getAddressingMode() != STACK) {
                // Wide values always spill; a register here is unreachable.
                throw new IllegalArgumentException("Wide value from register");
            } else {
            int vdisp = ((StackLocation) ((Variable) val).getLocation()).getDisplacement();
            if (field.getSignature().charAt(0) == 'J') {
                // Field halves [off+0]=LSB, [off+4]=MSB (L1A shape).
                int vdispLo = vdisp - stackFrame.getHelper().SLOTSIZE;
                os.writeMOV(BITS32, SR1, X86Register.EBP, vdispLo);
                os.writeMOV(BITS32, refrW, offset, SR1);
                os.writeMOV(BITS32, SR1, X86Register.EBP, vdisp);
                os.writeMOV(BITS32, refrW, offset + 4, SR1);
            } else {
                // ANCHOR-L2-082: high-base spill source (see DADD); the field
                // table itself stays lo-first (matches the field loads).
                os.writeFLD64(X86Register.EBP, vdisp - stackFrame.getHelper().SLOTSIZE);
                os.writeFSTP64(refrW, offset);
            }
            }
            // No barrier: long/double fields never hold references.
        }
    }

    /**
     * Move a call result from EAX (+EDX for wide) to the lhs (ANCHOR-L2-076,
     * CG-4e). Wide spills keep halves at [d-SLOT]=LSB, [d]=MSB, for LONG and
     * DOUBLE alike (ANCHOR-L2-082). A wide result in a register is
     * unreachable (never allocated).
     */
    private void storeCallResult(Variable lhs) {
        if (lhs.getAddressingMode() == REGISTER) {
            if (lhs.getType() == Operand.LONG || lhs.getType() == Operand.DOUBLE) {
                throw new IllegalArgumentException("Wide call result in register");
            }
            GPR reg = (GPR) ((RegisterLocation) lhs.getLocation()).getRegister();
            if (reg != GPR.EAX) {
                os.writeMOV(X86Constants.BITS32, reg, GPR.EAX);
            }
        } else if (lhs.getAddressingMode() == STACK) {
            int disp = ((StackLocation) lhs.getLocation()).getDisplacement();
            // ANCHOR-L2-008: spills are EBP-relative (was ESP).
            if (lhs.getType() == Operand.LONG) {
                os.writeMOV(X86Constants.BITS32, X86Register.EBP,
                    disp - stackFrame.getHelper().SLOTSIZE, GPR.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, GPR.EDX);
            } else if (lhs.getType() == Operand.DOUBLE) {
                // ANCHOR-L2-082: same halves layout as LONG (see DADD).
                os.writeMOV(X86Constants.BITS32, X86Register.EBP,
                    disp - stackFrame.getHelper().SLOTSIZE, GPR.EAX);
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, GPR.EDX);
            } else {
                os.writeMOV(X86Constants.BITS32, X86Register.EBP, disp, GPR.EAX);
            }
        }
    }

    @Override
    public void generateCodeFor(SpecialCallAssignQuad quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        try {
            final VmMethod sm = methodRef.getResolvedVmMethod();
            // M0: no magic check on invokespecial. L1a+L1b compile
            // invokespecial (always <init>/private, incl. magic constructors
            // like Word(long)) through the ordinary path -- verified against
            // both backends 2026-09-12. ANCHOR-L2-076 still guards
            // virtual/static/interface dispatch on magic types.

            //dropParameters(sm, true);
            writeParameters(quad, methodRef);
            // Call the methods code from the statics table (EAX-result model,
            // ANCHOR-L2-076; no ECX preserve: ANCHOR-L2-235).
            callJavaMethod(sm);
            // Result is already on the stack.
        } catch (ClassCastException ex) {
            BootLogInstance.get().error(methodRef.getResolvedVmMethod().getClass().getName() + '#' +
                methodRef.getName());
            throw ex;
        }
        Variable lhs = quad.getLHS();
        storeCallResult(lhs);
    }

    @Override
    public void generateCodeFor(SpecialCallQuad quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        try {
            final VmMethod sm = methodRef.getResolvedVmMethod();
            // M0: no magic check on invokespecial (L1a+L1b parity, see above).

            //dropParameters(sm, true);
            writeParameters(quad, methodRef);
            // Call the methods code from the statics table (L2-235: no preserve).
            callJavaMethod(sm);
            // Result is already on the stack.
        } catch (ClassCastException ex) {
//            BootLogInstance.get().error(methodRef.getResolvedVmMethod().getClass().getName() + '#' +
//                methodRef.getName());
            throw ex;
        }
    }

    @Override
    public void generateCodeFor(VirtualCallAssignQuad quad) {
        checkLabel(quad.getAddress());
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmMethod mts = methodRef.getResolvedVmMethod();

        if (mts.isStatic()) {
            throw new IncompatibleClassChangeError(
                "Static method in invokevirtual");
        }

        final VmInstanceMethod method = (VmInstanceMethod) mts;
        final VmType<?> declClass = method.getDeclaringClass();
        if (declClass.isMagicType()) {
            // ANCHOR-L2-076 (CG-4e): fail loud, never silently skip.
            throw new IllegalArgumentException("L2 magic not implemented: " + methodRef.getName());
        } else {
            // TODO: port to ORP style (http://orp.sourceforge.net/)
//            vstack.push(eContext);

            // ANCHOR-L2-101: the receiver fetch below measures the
            // writeParameters words from ESP; ANCHOR-L2-235 removed the ECX
            // that used to sit above them (the fetch never reached it).
            writeParameters(quad, methodRef);
//            dropParameters(mts, true);

            if (method.isFinal() || method.isPrivate() || declClass.isFinal()) {
                // Do a fast invocation
//                counters.getCounter("virtual-final").inc();

                // Call the methods native code from the statics table.
                callJavaMethod(method);
                // Result is already on the stack.
            } else if (declClass.isInterface()) {
                // Interface default method selected by invokevirtual: no TIB
                // slot in the receiver class; dispatch via the IMT, exactly
                // like InterfaceCall below (32-bit emission, as there).
                final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef
                    .getSignature());
                final X86CompilerHelper helper = stackFrame.getHelper();
                os.writeMOV(helper.ADDRSIZE, helper.AAX, helper.SP, argSlotCount * helper.SLOTSIZE);
                X86IMTCompiler32.emitInvokeInterface(os, method);
            } else {
                // Do a virtual method table invocation
//                counters.getCounter("virtual-vmt").inc();

                final int tibIndex = method.getTibOffset();
                final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef
                    .getSignature());

                final int slotSize = stackFrame.getHelper().SLOTSIZE;
                final int asize = stackFrame.getHelper().ADDRSIZE;
                int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;
                int tibOffset = ObjectLayout.TIB_SLOT * slotSize;

                /* Get objectref -> EAX (ECX already below: SP math holds) */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().SP, argSlotCount * slotSize);
                /* Get VMT of objectref -> EAX */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().AAX, tibOffset);
                /* Get entry in VMT -> EAX */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().AAX,
                    arrayDataOffset + (tibIndex * slotSize));

                /* Now invoke the method */
                os.writeCALL(stackFrame.getHelper().AAX,
                    stackFrame.getEntryPoints().getVmMethodNativeCodeField().getOffset());
//                stackFrame.getHelper().pushReturnValue(methodRef.getSignature());
                // Result is already on the stack.
            }
        }


        Variable lhs = quad.getLHS();
        storeCallResult(lhs);
    }

    @Override
    public void generateCodeFor(VirtualCallQuad quad) {
        checkLabel(quad.getAddress());
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmMethod mts = methodRef.getResolvedVmMethod();

        if (mts.isStatic()) {
            throw new IncompatibleClassChangeError(
                "Static method in invokevirtual");
        }

        final VmInstanceMethod method = (VmInstanceMethod) mts;
        final VmType<?> declClass = method.getDeclaringClass();
        if (declClass.isMagicType()) {
            // ANCHOR-L2-076 (CG-4e): fail loud, never silently skip.
            throw new IllegalArgumentException("L2 magic not implemented: " + methodRef.getName());
        } else {
            // TODO: port to ORP style (http://orp.sourceforge.net/)
//            vstack.push(eContext);

            writeParameters(quad, methodRef);
//            dropParameters(mts, true);

            if (method.isFinal() || method.isPrivate() || declClass.isFinal()) {
                // Do a fast invocation
//                counters.getCounter("virtual-final").inc();

                // Call the methods native code from the statics table.
                callJavaMethod(method);
                // Result is already on the stack.
            } else if (declClass.isInterface()) {
                // Interface default method selected by invokevirtual: no TIB
                // slot in the receiver class; dispatch via the IMT, exactly
                // like InterfaceCall below (32-bit emission, as there).
                final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef
                    .getSignature());
                final X86CompilerHelper helper = stackFrame.getHelper();
                os.writeMOV(helper.ADDRSIZE, helper.AAX, helper.SP, argSlotCount * helper.SLOTSIZE);
                X86IMTCompiler32.emitInvokeInterface(os, method);
            } else {
                // Do a virtual method table invocation
//                counters.getCounter("virtual-vmt").inc();

                final int tibIndex = method.getTibOffset();
                final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef
                    .getSignature());

                final int slotSize = stackFrame.getHelper().SLOTSIZE;
                final int asize = stackFrame.getHelper().ADDRSIZE;
                int arrayDataOffset = VmArray.DATA_OFFSET * slotSize;
                int tibOffset = ObjectLayout.TIB_SLOT * slotSize;

                /* Get objectref -> EAX (ECX already below: SP math holds) */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().SP, argSlotCount * slotSize);
                /* Get VMT of objectref -> EAX */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().AAX, tibOffset);
                /* Get entry in VMT -> EAX */
                os.writeMOV(asize, stackFrame.getHelper().AAX, stackFrame.getHelper().AAX,
                    arrayDataOffset + (tibIndex * slotSize));

                /* Now invoke the method */
                os.writeCALL(stackFrame.getHelper().AAX,
                    stackFrame.getEntryPoints().getVmMethodNativeCodeField().getOffset());
//                stackFrame.getHelper().pushReturnValue(methodRef.getSignature());
                // Result is already on the stack.
            }
        }
    }

    @Override
    public void generateCodeFor(StaticCallAssignQuad<T> quad) {
        checkLabel(quad.getAddress());
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmStaticMethod method = (VmStaticMethod) methodRef.getResolvedVmMethod();
        if (method.getDeclaringClass().isMagicType()) {
            // ANCHOR-L2-076 (CG-4e): fail loud, never silently skip.
            throw new IllegalArgumentException("L2 magic not implemented: " + methodRef.getName());
        } else {
            writeParameters(quad, methodRef);
            //todo handle return types
            final int offset = stackFrame.getHelper().getSharedStaticsOffset(method);
            stackFrame.getHelper().ediGuard("staticCall");
            os.writeCALL(stackFrame.getHelper().STATICS, offset);
            Variable lhs = quad.getLHS();
            storeCallResult(lhs);
        }
    }

    @Override
    public void generateCodeFor(StaticCallQuad<T> quad) {
        checkLabel(quad.getAddress());
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmStaticMethod method = (VmStaticMethod) methodRef.getResolvedVmMethod();
        if (method.getDeclaringClass().isMagicType()) {
            // ANCHOR-L2-076 (CG-4e): fail loud, never silently skip.
            throw new IllegalArgumentException("L2 magic not implemented: " + methodRef.getName());
        } else {
            writeParameters(quad, methodRef);
            final int offset = stackFrame.getHelper().getSharedStaticsOffset(method);
            stackFrame.getHelper().ediGuard("staticCall");
            os.writeCALL(stackFrame.getHelper().STATICS, offset);
        }
    }

    @Override
    public void generateCodeFor(InterfaceCallAssignQuad quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstMethodRef methodRef = quad.getMethodRef();
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
        final VmMethod method = methodRef.getResolvedVmMethod();
        // ANCHOR-L2-076 (CG-4e): slot-based count (was refs.length-1, which
        // undercounts wide args: one Variable can occupy two slots, so the
        // receiver fetch below read the wrong slot). Matches VirtualCall.
        final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef.getSignature());
        writeParameters(quad, methodRef);
        // Get objectref -> EAX (fetch = writeParameters words: L2-235).
        // emitInvokeInterface takes EAX and uses no SP math itself.
        X86CompilerHelper helper = stackFrame.getHelper();
        os.writeMOV(helper.ADDRSIZE, helper.AAX, helper.SP, argSlotCount * helper.SLOTSIZE);
        X86IMTCompiler32.emitInvokeInterface(os, method);

        Variable lhs = quad.getLHS();
        storeCallResult(lhs);
    }

    @Override
    public void generateCodeFor(InterfaceCallQuad quad) {
        checkLabel(quad.getAddress()); // ANCHOR-L2-00C: position this quad's label
        VmConstMethodRef methodRef = quad.getMethodRef();
        // Resolve the method
        methodRef.resolve(currentMethod.getDeclaringClass().getLoader());

        final VmMethod method = methodRef.getResolvedVmMethod();
        // ANCHOR-L2-076 (CG-4e): slot-based receiver depth (see above).
        final int argSlotCount = Signature.getArgSlotCount(typeSizeInfo, methodRef.getSignature());

        // remove parameters from vstack
        writeParameters(quad, methodRef);
        // Get objectref -> EAX (fetch = writeParameters words: L2-235).
        X86CompilerHelper helper = stackFrame.getHelper();
        os.writeMOV(helper.ADDRSIZE, helper.AAX, helper.SP, argSlotCount * helper.SLOTSIZE);
        // Write the actual invokeinterface
//        if (os.isCode32()) {
        X86IMTCompiler32.emitInvokeInterface(os, method);
//        } else {
//            X86IMTCompiler64.emitInvokeInterface(os, method);
//        }
        // Test the stack alignment
        //stackFrame.writeStackAlignmentTest(getInstrLabel(quad.getAddress()));
    }

    private void writeParameters(Quad quad) {
        writeParameters(quad, null);
    }

    /**
     * ANCHOR-L2-155: for instance calls the RESOLVED SIGNATURE is the only
     * authority on argument width. An operand's own type can be stale (a
     * stack slot recycled from a long keeps the LONG type through
     * deSSA), and the receiver fetch in the call sequences is computed
     * from {@code Signature.getArgSlotCount}: a push sequence of a
     * different width lands the receiver fetch on an argument (or past
     * the receiver) and faults in the CALLER. Witness:
     * `LongTest#test_parseLong` NPE'd under force because a boolean
     * argument typed LONG was pushed as a long pair, so
     * `mov eax,[esp+8]` dereferenced the boolean 0/1. Signature-driven
     * widths make the two computations agree by construction (and fix
     * the mirror case: a real long argument with a stale int type).
     */
    /**
     * ANCHOR-L2-166: does this call quad carry a receiver operand? Instance
     * and interface calls do, static calls do not, and the difference decides
     * how writeParameters lines its signature widths up with the operand
     * array.
     */
    private static boolean hasReceiver(Quad quad) {
        return !(quad instanceof StaticCallQuad)
            && !(quad instanceof StaticCallAssignQuad);
    }

    private void writeParameters(Quad quad, VmConstMethodRef methodRef) {
        Operand<T>[] referencedOps = quad.getReferencedOps();
        VmType<?>[] argTypes = null;
        VmMethod resolvedMethod = null;
        if (methodRef != null) {
            try {
                methodRef.resolve(currentMethod.getDeclaringClass().getLoader());
                final VmMethod rm = methodRef.getResolvedVmMethod();
                resolvedMethod = rm;
                final int argc = rm.getNoArguments();
                // ANCHOR-L2-166: the gate must account for the receiver. A
                // static call has none, so op0 is the FIRST ARGUMENT, not a
                // receiver: with the hardcoded "- 1" the gate could never be
                // true for a static call and the operand-derived widths were
                // used -- the L2-155 bug class, on the static path (report
                // 1.7). The census lint WIDTHMISMATCH could not see it either,
                // because it only looked at instance quads (invariant 7).
                final int expected = argc + (hasReceiver(quad) ? 1 : 0);
                if (referencedOps.length == expected) {
                    argTypes = new VmType<?>[argc];
                    for (int i = 0; i < argc; i++) {
                        argTypes[i] = rm.getArgumentType(i);
                    }
                }
            } catch (Throwable t) {
                argTypes = null;
            }
        }
        for (int i = 0; i < referencedOps.length; i++) {
            Operand operand = referencedOps[i];
            // Signature width for argument i (op0 is the receiver, which
            // is always exactly one reference slot).
            boolean wideBySignature = false;
            boolean haveSignature = false;
            if (argTypes != null) {
                // ANCHOR-L2-166: argument index skips the receiver only when
                // the call actually has one; for a static call op0 IS the
                // first argument, and reading argTypes[-1] (silently skipped
                // before) is what left the static path on operand types.
                final int argIndex = i - (hasReceiver(quad) ? 1 : 0);
                if (argIndex < 0) {
                    haveSignature = true;            // the receiver itself
                } else if (argIndex < argTypes.length) {
                    final VmType at = argTypes[argIndex];
                    haveSignature = true;
                    if (at.isPrimitive()) {
                        final int jt = at.getJvmType();
                        wideBySignature = jt == JvmType.LONG || jt == JvmType.DOUBLE;
                    }
                }
            }
            if (operand.getAddressingMode() == CONSTANT) {
                // ANCHOR-L2-076 (CG-4e, B14): all constant kinds, halves in
                // callee order (MSB/high pushed first, like L1A and the spill
                // paths above -- cross-compiler consistent).
                if (operand instanceof IntConstant) {
                    os.writePUSH(((IntConstant) operand).getValue());
                } else if (operand instanceof LongConstant) {
                    final long value = ((LongConstant) operand).getValue();
                    os.writePUSH((int) ((value >>> 32) & 0xFFFFFFFFL));
                    os.writePUSH((int) (value & 0xFFFFFFFFL));
                } else if (operand instanceof FloatConstant) {
                    os.writePUSH(((FloatConstant) operand).getIntBits());
                } else if (operand instanceof DoubleConstant) {
                    final long bits = Double.doubleToRawLongBits(((DoubleConstant) operand).getValue());
                    os.writePUSH((int) ((bits >>> 32) & 0xFFFFFFFFL));
                    os.writePUSH((int) (bits & 0xFFFFFFFFL));
                } else {
                    throw new IllegalArgumentException("Unsupported constant arg: " + operand);
                }
            } else if (operand.getAddressingMode() == REGISTER) {
                GPR reg = (GPR) ((RegisterLocation) ((Variable) operand).getLocation()).getRegister();
                os.writePUSH(reg);
            } else if (operand.getAddressingMode() == STACK) {
                int disp = ((StackLocation) ((Variable) operand).getLocation()).getDisplacement();
                final boolean wide = haveSignature ? wideBySignature
                    : (operand.getType() == Operand.LONG || operand.getType() == Operand.DOUBLE);
                if (wide) {
                    os.writePUSH(GPR.EBP, disp);
                    os.writePUSH(GPR.EBP, disp - stackFrame.getHelper().SLOTSIZE);
                } else {
                    os.writePUSH(GPR.EBP, disp);
                }
            } else if (operand.getAddressingMode() == TOPS) {
                // ANCHOR-L2-258: a VM-generated value can already be on the
                // machine stack in call-argument order (notably generated
                // serialization constructors). It needs no push of its own.
            } else {
                throw new IllegalArgumentException("Unsupported call argument: " + operand
                    + " mode=" + operand.getAddressingMode());
            }
        }
        // ANCHOR-L2-224: the callee pops exactly its own arg slots (ret n)
        if (resolvedMethod != null) {
            os.noteCallArgs(resolvedMethod.getArgSlotCount());
        }
    }
}
