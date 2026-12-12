# L2 Compiler Deep Review — Correctness Report

**Branch:** `L2-SpaceBunny` @ `a6df367f8` (122 commits ahead of `master`)
**Date:** 2026-09-26
**Scope:** the L2 SSA compiler end-to-end — IR construction (dominators / dominance
frontiers / Cytron phi placement), deSSA and copy placement, register allocation,
the x86 code generator, the IR generator / quad semantics, and **L1A↔L2
interoperability** (call conventions, code shapes, runtime features).
**Goal:** identify correctness defects that cause L2-built bootimages to crash very
early (known symptom: `java.lang.Integer.stringSize` reads a null
`Integer.sizeTable`).

**Method.** Six parallel deep reviews were run over disjoint subsystems, followed by
independent re-verification of every top-ranked claim against the source and, where
possible, by *executing the real compiler pipeline on the host*. Findings below are
tagged:

* **[VERIFIED]** — reproduced by running the actual L2 pipeline or the actual
  assembler output on the host in this session (transcripts included).
* **[CODE-READ]** — confirmed by direct reading of the cited lines (not executed).
* **[ANALYSIS]** — subagent analysis, cited with file:line, not independently
  re-executed.

Parts 1-8 and Appendix A are the read-only review output. **Parts 9-11 are the
experiment log** of the follow-up session (2026-09-26) and record the two fixes
that were applied to the tree — `GenericX86CodeGenerator.java` (fix #1),
`X86Level2Compiler.java` (fix #1 census hook), `IRControlFlowGraph.java`
(fix #2) — all still **uncommitted**.

---

<a id="toc"></a>

## Table of contents

* [**0. Executive summary — ranked defect list**](#s0)
* [**Part 1 — Code generator and assembler**](#part-1)
  * [1.1 P0 — `_qb_0` is never bound → wild jump `[VERIFIED]`](#s1-1)
  * [1.2 P0/P1 — deSSA `flushCopy` places a copy before its source `[VERIFIED]`](#s1-2)
  * [1.3 P1 — `arraylength` clobbers EBX (an allocated register) `[CODE-READ]`](#s1-3)
  * [1.4 P1 — shift destination in ECX is destroyed by count staging `[CODE-READ]`](#s1-4)
  * [1.5 P1 — `isCallLike` omits quads that really emit a `CALL` `[CODE-READ]`](#s1-5)
  * [1.6 P2 — `FREM` with a constant left operand `FSUB`s on an empty x87 stack `[CODE-READ]`](#s1-6)
  * [1.7 P2 — `writeParameters` signature gate never fires for statics `[CODE-READ]`](#s1-7)
  * [1.8 P3 — constant-null field arms `[CODE-READ]`](#s1-8)
  * [1.9 Other codegen notes](#s1-9)
* [**Part 2 — IR construction: dominators, dominance frontiers, Cytron phi placement**](#part-2)
  * [2.1 Checked and correct](#s2-1)
  * [2.2 P1 — handler-entry phi is never written on the exceptional dispatch `[ANALYSIS]`](#s2-2)
  * [2.3 P1 — synthetic critical-edge blocks get inverted live ranges `[ANALYSIS]`](#s2-3)
  * [2.4 P2/P3 — smaller construction-side items `[ANALYSIS]`](#s2-4)
* [**Part 3 — deSSA, live ranges, register allocation**](#part-3)
  * [3.1 P0 — see §1.2 (`flushCopy`) `[VERIFIED]`](#s3-1)
  * [3.2 P2 — `LiveRange.compareTo` is not a valid total order `[ANALYSIS]`](#s3-2)
  * [3.3 P2 — `removeDefUseChains` coalescing is unguarded `[ANALYSIS]`](#s3-3)
  * [3.4 Checked clean](#s3-4)
* [**Part 4 — IR generator and quad semantics**](#part-4)
  * [4.1 Checked clean](#s4-1)
  * [4.2 P2 — jsr/ret entry depth depends on translation order `[ANALYSIS]`](#s4-2)
  * [4.3 P3 / latent](#s4-3)
* [**Part 5 — L1A ↔ L2 interoperability**](#part-5)
  * [5.1 Contracts that MATCH (verified, do not re-investigate)](#s5-1)
  * [5.2 Deviations ranked by interop risk](#s5-2)
  * [5.3 Compactness audit (L2 must be *more* compact — it currently is not, everywhere)](#s5-3)
* [**Part 6 — Bearing on the early boot crash**](#part-6)
* [**Part 7 — Invariants with no test, lint, or verifier coverage**](#part-7)
* [**Part 8 — Suggested fix order**](#part-8)
* [**Appendix A — artifacts produced during this review**](#appendix-a)
* [**Part 9 — Experiment log (2026-09-26): fix #1 executed end-to-end**](#part-9)
  * [9.1 The change](#s9-1)
  * [9.2 Verification gates (all green)](#s9-2)
  * [9.3 Boot result — panic moved, and is now a *real* instruction](#s9-3)
  * [9.4 Attribution — `DefaultHeapManager.allocObject`, quad `_qb_81`](#s9-4)
  * [9.5 Why: stale `result` home, live-range vs. layout inversion](#s9-5)
  * [9.6 The panic is *not* new — it is the documented long-standing second crash](#s9-6)
  * [9.7 The boot image is not reproducible from identical source](#s9-7)
  * [9.8 Next steps (revised order)](#s9-8)
* [**Part 10 — Experiment log (2026-09-26): corpus verifier census, fix #2**](#part-10)
  * [10.1 The census harness (host-only, no build needed)](#s10-1)
  * [10.2 Baseline census (before fix #2)](#s10-2)
  * [10.3 Attribution — the introducing pass](#s10-3)
  * [10.4 Fix #2 — ANCHOR-L2-162](#s10-4)
  * [10.5 Gates after fix #2 (all green)](#s10-5)
  * [10.6 Boot — unchanged panic, so fix #2 does not reach the crash](#s10-6)
  * [10.7 Class B evidence — why `allocObject` is a layout bug](#s10-7)
  * [10.8 Recommended next step (for the following session)](#s10-8)
  * [10.9 Part 8 / Part 6 status after this session](#s10-9)
* [**Part 11 — Experiment log (2026-09-26): §2.3 layout attempt, reverted**](#part-11)
  * [11.1 Fix #3 (ANCHOR-L2-163): tried, regressed, reverted](#s11-1)
  * [11.2 Reverted state re-verified](#s11-2)
  * [11.3 The boot now alternates between two faults — fault-2 attribution corrected](#s11-3)
  * [11.4 Where this leaves us](#s11-4)
  * [11.5 Suggested order for the next session](#s11-5)

---


<a id="s0"></a>

## 0. Executive summary — ranked defect list

| # | Sev | Area | Defect | Status |
|---|-----|------|--------|--------|
| 1 | **P0** | Codegen / assembler | `_qb_0` label is never bound → every branch to quad address 0 emits an **unpatched rel32 = wild jump**. 64 branch sites in 47 core methods + 632 branch sites in 522 classlib methods affected (`IdleThread.run`, `GCThread.run`, `Semaphore.down`, `VmSystemClassLoader$ClassInfo.getVmClass`, …) | **[VERIFIED — FIXED, censused, booted; see Part 9]** |
| 2 | **P0** | deSSA | `flushCopy` places an edge copy **before its own source's definition**; live loop-carried phi miscompiled. Production never runs the SSA verifier that catches it | **[VERIFIED — FIXED, census 53→0 over 65,420 methods, 72 tests; Part 10]** |
| 3 | **P1** | Codegen | `arraylength` clobbers **EBX** (an allocated register) with no push/pop — silent value corruption | **[CODE-READ]** |
| 4 | **P1** | Codegen | Shift arms destroy the **destination when it is ECX** (12 arms): `r = c` instead of `r = c << n` | **[CODE-READ]** |
| 5 | **P1** | SSA constr. | Handler-entry phi is **never written on the exceptional dispatch** for non-self-edge handlers (ordinary try/catch) | **[ANALYSIS]** |
| 6 | **P1** | Regalloc/layout | Synthetic critical-edge blocks are **appended at layout end** → inverted live intervals → register aliasing at the join | **[VERIFIED — boot blocker #1 (`allocObject` `#PF CR2=8`); naive fix tried + reverted, §11.1]** |
| 14 | **P0** | Class init / statics | `java.lang.Integer.sizeTable` reads **null** at boot: `Integer.stringSize` #PFs *inside the array bounds check* (`mov eax,[eax]`, EAX=0, `CR2=0`, EIP `0018EC3B`). `$$cbtest`/`$$cbfailed` are `checkBounds`, **not** a class-init barrier — the reading previously recorded in this row is withdrawn, see §11.3. Fault #2 of the alternating pair | **[MECHANISM CORRECTED 2026-09-27 — §11.3; register F1, not yet fixed]** |
| 7 | **P1** | Codegen | `isCallLike` omits quads whose emission contains a real `CALL` (`ConstantClassAssignQuad`, barriers, IDIV/IREM drift) → live ranges not force-spilled across calls, but callees preserve nothing | **[CODE-READ]** |
| 8 | **P2** | Codegen | `FREM` with a constant left operand emits `FSUB` on an empty x87 stack (copy-paste mnemonic typo) | **[CODE-READ]** |
| 9 | **P2** | Codegen | `writeParameters` signature gate is never true for **static** calls → operand-derived push widths (the L2-155 bug class on the static path) | **[CODE-READ]** |
| 10 | **P2** | Regalloc | `LiveRange.compareTo` is non-antisymmetric (mixes this range's hull start with the other's raw assign address) → wrong scan order | **[ANALYSIS]** |
| 11 | **P2** | SSA constr. | `handlerEntryTops` snapshot silently skipped when the exception slot has no SSA stack → self-referential phi copy | **[ANALYSIS]** |
| 12 | **P3** | Codegen | constant-null `getfield`/`putfield` arms: `getfield` never writes lhs, `putfield` emits a load instead of a store (both fault under the null-trap model ⇒ latent) | **[CODE-READ]** |
| 13 | **P3** | Interop | 64-bit paths stubbed (`CG-5`): `writeInitializeClass` throws, interface dispatch 64-bit branch commented out | **[ANALYSIS]** |

Also confirmed **clean** (important negatives): getstatic/putstatic addressing and
ordering, allocation size computation, `ldc <class>` helper target, vtable/IMT
dispatch, frame prologue/footer layout, callee `RET n` cleanup, safepoint/yield
instruction, GC-map generation (L2's `null` is harmless — the iterator has no
callers), dominator / dominance-frontier / Cytron seed computation.

---

<a id="part-1"></a>

# Part 1 — Code generator and assembler

<a id="s1-1"></a>

## 1.1 P0 — `_qb_0` is never bound → wild jump `[VERIFIED]`

**Where**

* `core/src/core/org/jnode/vm/x86/compiler/l2/GenericX86CodeGenerator.java:361-369`

```java
private int prev_addr = 0;

public void checkLabel(int address) {
    for (int i = prev_addr + 1; i <= address; i++) {
        os.setObjectRef(getInstrLabel(i));   // <-- the ONLY binding site for _qb_ labels
    }
    prev_addr = address;
}
```

`prev_addr` starts at **0**, so for `address == 0` the loop is
`for (i = 1; i <= 0; …)` — a no-op. `_qb_0` is therefore **never** passed to
`setObjectRef`.

The `_qb_` namespace is *exclusive* to this file (confirmed by grep):
`X86CompilerHelper.getInstrLabel` uses a separate `_bci_` prefix
(`X86CompilerHelper.java:202`, deliberately disjoint — see the comment at
`GenericX86CodeGenerator.java:169-173`), and `X86Level2Compiler.generateCode:160-190`
binds only the `_bci_` namespace.

**Why it produces a wild jump**

1. `IRControlFlowGraph.fixupAddresses()` (`:1712-1726`) assigns dense address **0**
   to the first quad of `bblocks[0]` (the entry block).
2. `BranchQuad.getTargetAddress()` returns `targetBlock.getStartPC()`
   (`BranchQuad.java:50-52`) → a `goto 0` / `if* 0` targets dense address 0.
3. Emission: `os.writeJMP(getInstrLabel(0))` → `X86BinaryAssembler.writeRelativeObjectRef`
   (`X86BinaryAssembler.java:4387-4405`):

```java
final int ofs = m_used + 4;
...
} else {
    ref.addUnresolvedLink(m_used, 4);
    write32(ofs);          // placeholder, patched ONLY by setOffset()
}
```

4. `setOffset` is called only from `setObjectRef` (`X86BinaryAssembler.java:712`,
   `:244`). With `_qb_0` never bound, the link is never patched and the instruction
   ships with `rel32 = R+4` where `R` = stream offset of the rel32 field.
5. At runtime: `target = (LOAD_BASE + R + 4) + (R + 4) = LOAD_BASE + 2R + 8`.

**Why nothing catches it**

* `NativeCodeCompiler.java:230-232` throws `Unresolved labels after compile!` —
  but `X86BinaryAssembler.hasUnresolvedObjectRefs()` (`:644-654`) *explicitly
  exempts* objects that are `instanceof Label`.
* `AbstractBootImageBuilder`'s emit loop (`:697` onward) has the identical
  exemption: `if (!(obj instanceof Label)) { … }`. Unresolved labels are skipped
  by design in both places.
* `L2PipelineTest` asserts `isResolved()` only for exception-table refs (the
  `_bci_`/frame namespaces), never for `_qb_` targets.
* `tests/l2oracle/docs/L2_COMPILER_DEEP_DIVE.md:941` documents the loop as `(prev..addr]` —
  the off-by-one is enshrined in the docs, nobody noticed it excludes 0.

**Empirical proof (this session).** Ran the real pipeline
(`IRControlFlowGraph` → `IRGenerator` → `constructAndOptimize` → `deSSAAndFixup` →
`LinearScanAllocator` → `generateCode` → `X86TextAssembler`) on
`static void f(int x) { while (x > 0) x--; }`:

```
Q..._$$code:
	cmp dword[ebp+12],0x00000000
	jle Q...__qb_3
Q...__qb_1:
	add dword[ebp+12],0xFFFFFFFF
Q...__qb_2:
	fs cmp dword[0],0x00000003
	je  Q...__qb_2$$yp
	jmp Q...__qb_2noYP
Q...__qb_2$$yp:
	int 0x30
Q...__qb_2noYP:
	jmp Q...__qb_0            <-- label NEVER defined anywhere in this emission
Q...__qb_3:
	jmp Q..._$$footer
```

Label report: `_qb_0 label DEFINED: false`,
`UNDEFINED branch targets: [Q…__qb_0]` for `f`, `h`, `k`; `g` (whose `goto` targets
bci > 0) is clean.

**Blast radius (scanned class files in this session):**

```
core/build/classes : 64 branch sites in 47 methods target bytecode offset 0
$CLASSLIB     : 632 branch sites in 522 methods target bytecode offset 0
```

Boot-critical examples from `core`:

* `org.jnode.vm.scheduler.IdleThread#run()V @3` — `while(true){Unsafe.idle();}`
  (`IdleThread.java:37-41` → `0: invokestatic idle; 3: goto 0`) — fires **every**
  idle iteration.
* `org.jnode.vm.memmgr.def.GCThread#run()V`, `FinalizerThread#run()V`
* `java.lang.ref.Reference$ReferenceHandler#run @55,@84,@105`
* `org.jnode.vm.VmSystemClassLoader$ClassInfo#getVmClass @55,@59` — the
  `synchronized/wait` loop hit during class loading, i.e. extremely early boot.
* `org.jnode.vm.scheduler.Semaphore#down @11,@15`
* `org.jnode.vm.MemoryBlockManager#enter @23`, `AllocationBitmap#lock @15`
* `org.jnode.vm.LoadCompileThread#run @7,@18`, `VmProcess#waitFor`,
  `AbstractDeviceManager#waitUntilExtensionsLoaded`

**Bearing on the boot crash.** The observed fault EIPs are all consistent with a
wild-jump landing:

| Build | fault EIP | `R` implied by `EIP-1 = 0x100000 + 2R + 8` |
|---|---|---|
| post-H3 | `0x18E11B` | `R = 0x47089` ✓ integer |
| post-H5/H2/L2-155 | `0x18E243` | `R = 0x4711D` ✓ integer |

i.e. `0x18E242 = 0x100000 + 2·0x47121` (matches the arithmetic note in
`../SIBLING-BUGS-PLAN.md`). Landing on an even address, executing the byte there
(e.g. `EC` = `in al,dx`, the tail of a preceding `mov eax,[ebp-0x14]`) and then
faulting on `mov eax,[eax]` at `landing+1` reproduces the exact observed
signature — *and* explains why the EIP moves with code layout across builds while
the compiler sources are unchanged.

**This is a hypothesis, not a proof.** The forensics team attributed the fault to
`stringSize` via a byte-pattern match over the image, which is equally consistent
with genuine sequential execution. The decisive experiment is Part 6, experiment 1.

**Status:** pre-existing in L2 (present on `master` too — verified with
`git show master:…`), but only *L2-built bootimages* ever hit it, because L1A binds
a label for **every** bytecode offset (`l1a/X86BytecodeVisitor.java:1170`).

**Fix:** `private int prev_addr = -1;` plus a census lint: every
`jmp/jcc/call` target matching `*_qb_N` must have a matching `*_qb_N:` line in the
emission.

---

<a id="s1-2"></a>

## 1.2 P0/P1 — deSSA `flushCopy` places a copy before its source `[VERIFIED]`

**Where:** `core/src/core/org/jnode/vm/compiler/ir/IRControlFlowGraph.java:1375-1412`

```java
b.insertQuadAt(after > firstUse ? firstUse : after, q);   // :1411
```

* `firstUse` = index of the first live quad reading the copy's **lhs**
  (`readsVersion`, `:1418-1430`, identity-based).
* `after` = (index of the quad defining the copy's **source**) + 1 (`:1393-1410`).
* `insertQuadAt(pos, q)` inserts **before** index `pos`
  (`IRBasicBlock.java:233-243`).

When the block both *uses the phi result* and *defines the incoming source* — the
normal shape of a loop latch/body — `after > firstUse` holds, and the ternary
selects `firstUse`, i.e. the copy is inserted **before the source is defined**.
The copy then reads an unwritten home.

**Reproduction (this session).** Built `DessAStage` (runs
`constructAndOptimize` → `deconstrucSSA` → `removeSelfCopies` → `removeUnusedVars`
→ `removeDefUseChains` → `fixupAddresses` → `SSAVerifier`) and compiled:

```java
public static int f(int n, int x0) {
    int x = x0; int sum = 0; int i = 0;
    while (i < n) {
        sum = sum + x;      // use of phi(x)
        x = x + 1;          // def of the latch source
        sum = sum + x;
        i = i + 1;
    }
    return sum * 100 + x;
}
```

Final post-deSSA IR (production path):

```
B13, preds=[B7]
   6: l2_2 = l2_3                 <-- LIVE copy, at index 6
   7: s5_7 = l3_2 + l2_2          <-- consumes l2_2 (now = l2_3)
   8: l2_3 = l2_2 + 1             <-- source DEFINED AFTER the copy read it
  ...
post verify: read of l2_3 at 6: l2_2 = l2_3 in B13 is not written on every path;
             defs: [8: l2_3 = l2_2 + 1 in B13 @8] (use @6)
```

On the first iteration `l2_3` has never been written, so `l2_2` (the phi home the
body reads) is overwritten with garbage *before* the body's first read of the loop
variable. The `post verify` message is emitted by `SSAVerifier` — which
`X86Level2Compiler.deSSAAndFixup` (`:357-363`) **never invokes** in production.

**Why it does not break *every* loop.** `removeSelfCopies`/`removeDefUseChains`
coalesces the phi home with the source home when their live ranges allow it, after
which the misplaced copy degenerates into a self-copy and is marked DEAD. Verified
on a plain `for (i…) x++;` loop — there the copies end up `DEAD` and the result is
correct. The defect therefore fires only when coalescing is refused — e.g. when the
source is consumed twice, exactly as in the probe above. The coalescer is the
*safety net*, not the fix.

**Related:** `IRBasicBlock.java:224-231` (ANCHOR-L2-159) documents both failure
modes of this placement ("appended after the block's own USE … leaves that use
without a reaching definition" *and* "placed before its source's in-block
definition reads a stale value"). The two constraints are genuinely contradictory
for a single copy; the current code picks the stale-value side whenever they
conflict. A correct resolution needs live-range splitting (two copies, or separate
homes) rather than a single position choice.

**Fix direction:** when `after > firstUse`, the copy cannot be placed in this block
at all — split the live range (insert a *second* copy that materialises the source
into a scratch home before `firstUse`), or keep the phi home distinct from the
source home and place at `after` while giving the in-block uses the pre-edge home.

---

<a id="s1-3"></a>

## 1.3 P1 — `arraylength` clobbers EBX (an allocated register) `[CODE-READ]`

`GenericX86CodeGenerator.java:5280-5292` (inside `generateCodeFor(ArrayLengthAssignQuad)`):

```java
} else if (ref.getAddressingMode() == STACK) {
    GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;  // SR1 == EAX (:132) ⇒ sr2 == EBX
    os.writeMOV(BITS32, sr2, X86Register.EBP, ((StackLocation) ref.getLocation()).getDisplacement());
    os.writeMOV(INTSIZE, SR1, sr2, arrayLengthOffset);
} ...
os.writeMOV(BITS32, X86Register.EBP, ((StackLocation) lhs.getLocation()).getDisplacement(), SR1);
```

* `SR1` is `X86Register.EAX` (`:132`), so `sr2` is **always EBX**.
* The L2 register pool is `[ECX, EBX, ESI]` (`X86RegisterPool.java:41-44`) — EBX
  holds live values.
* **No push/pop of `sr2`**, unlike every other `sr2 = EBX` site in the file
  (`:5228, :5795, :5817, :5834, :5844, :6432, :6991, :7026, :7061, :7096, :7133,
  :7259, :7267, :7307, :7349` all push/pop; `:5531/:5548` use unallocated EDX).
* Protection mechanisms miss it: `isCallLike` lists `ArrayAssignQuad`/`ArrayStoreQuad`
  but **not** `ArrayLengthAssignQuad` (`X86Level2Compiler.java:448-464`), and
  anyway this is not a call — it is a direct clobber.

**Trigger:** any method where a value lives in EBX across an `x.length` read with
both operands stacked (array is a `MethodArgument` — arguments are never
register-allocated, `LinearScanAllocator.java:71-72`).

```java
int k = q + 1;        // gets EBX
int t = a.length;     // ref = param ⇒ STACK;  clobbers EBX
int m = k * 2;        // k is now the array's data pointer
```

**Interop impact:** L1A cannot have this bug — it only ever writes registers it
requested from its own allocator. Same bytecode ⇒ different results depending on
which compiler produced the caller/callee. This is exactly the "silent wrong value"
family behind the boot crash.

**Fix:** wrap in `push sr2`/`pop sr2`, or use EDX (never allocated).

---

<a id="s1-4"></a>

## 1.4 P1 — shift destination in ECX is destroyed by count staging `[CODE-READ]`

`GenericX86CodeGenerator.java:1196-1206` (representative of **12 identical arms**):

```java
case ISHL: // needs CL
    os.writeMOV_Const((GPR) reg1, iconst2.getValue());
    if (reg3 != X86Register.ECX) {
        os.writePUSH(X86Register.ECX);
        os.writeMOV(X86Constants.BITS32, X86Register.ECX, (GPR) reg3);
        os.writeSAL_CL((GPR) reg1);
        os.writePOP(X86Register.ECX);   // <-- restores the UN-shifted value
    } else { os.writeSAL_CL((GPR) reg1); }
```

When `reg1 == ECX && reg3 != ECX`:
`MOV ECX,c; PUSH ECX; MOV ECX,reg3; SAL ECX,CL; POP ECX` ⇒ final `ECX = c`, the
unshifted constant. The shift result is silently discarded.

Affected arms (same shape):

| overload | ISHL | ISHR | IUSHR |
|---|---|---|---|
| `(reg1, c2, op, reg3)` @1121 | 1196 | 1208 | 1226 |
| `(reg1, c2, op, disp3)` @1314 | 1378 | 1386 | 1399 |
| `(reg1, reg2, op, reg3)` @1660 | 1749 | 1763 | 1786 |
| `(reg1, reg2, op, disp3)` @1878 | 1954 | 1964 | 1981 |

`reg1 == ECX` is reachable: the pool's 3rd `request()` returns ECX, so any shift
with ≥2 other live ranges lands the destination in ECX.

**Test gap:** `L2ModeMatrixTest` pins `rL=ECX` (so it *does* execute the buggy arm)
but `assertIntOp` only asserts `text.contains("sal ")`. `testShiftCountInEcx`
pins `reg1=EBX`. No probe asserts a shift **value**.

---

<a id="s1-5"></a>

## 1.5 P1 — `isCallLike` omits quads that really emit a `CALL` `[CODE-READ]`

Two "twin" predicates gate two different safety mechanisms:

* `X86Level2Compiler.isCallLike` (`:448-464`) → `forcedSpills` (`:389-434`):
  forces live ranges to EBP homes across calls.
* `IRControlFlowGraph.isCallLike` (`:2009-2024`) → `isDefUnwrittenOnExceptionalEdge`
  (L2-139): decides whether a def is "always executed" on the exceptional edge.

The premise is explicit in the `forcedSpills` comment (`:411-421`):
*"callees preserve nothing (saveRegisters is a no-op everywhere)"* — verified:
`l1a/X86StackFrame.java:389-404` has `saveRegisters`/`restoreRegisters` **commented
out**, and the L2 footer emits no EBX/ESI save either. So a gap in `isCallLike` is
a real corruption, not a style issue.

**Missing from the X86 twin:**

| Quad | Hidden `CALL` in emission | Site |
|---|---|---|
| `ConstantClassAssignQuad` (`ldc <class>`) | `callJavaMethod(getClassForVmType)` — **unconditional**, no PUSHA wrapper | `:5995` |
| `StaticRefStoreQuad` (putstatic) | write-barrier `callJavaMethod` (only ECX saved) | `:6645-6664`, `:6864` |
| `RefStoreQuad` (putfield) | `writeFieldBarrier` → `callJavaMethod` | `:6623-6643`, `:7367` |
| `BinaryQuad` IDIV/IREM | trapping `IDIV` (the IR twin treats it as throwing; documented as "drift" at `IRControlFlowGraph.java:2017-2022`) | — |

Mitigations verified: the class-init slow path *is* register-safe because
`X86CompilerHelper.writeClassInitializers` wraps the call in `PUSHA/POPA`
(`:444-490`); and write barriers are disabled by default
(`DefaultHeapManager.java:131-132` installs none). So in a **default build** the
live gaps are `ConstantClassAssignQuad` and IDIV/IREM — plus the L2-139
exceptional-edge twin for the `StaticRef*` entries, which is live everywhere.

---

<a id="s1-6"></a>

## 1.6 P2 — `FREM` with a constant left operand `FSUB`s on an empty x87 stack `[CODE-READ]`

`GenericX86CodeGenerator.java:2950-2957`:

```java
case FREM:
    os.writeMOV_Const(BITS32, X86Register.EBP, disp1, iconst2.getValue());
    os.writeFSUB32(X86Register.EBP, disp3);   // <-- should be writeFLD32
    os.writeFLD32(X86Register.EBP, disp1);
    os.writeFPREM();
    ...
```

Compare the adjacent `FSUB` arm (`:2959-2965`) and the other 14 `FREM` arms, all
of which follow `MOV; FLD divisor; FLD dividend; FPREM; FSTP`. This is the only
`FSUB32` inside a `case FREM:` in the file — a copy-paste typo. `FSUB ST0,[disp3]`
on an empty x87 stack faults (masked) and yields garbage/NaN.

Reachable in the *normal* shape: floats/doubles are never register-allocated
(`X86RegisterPool.request` returns null for FLOAT/DOUBLE/LONG), so `const % var`
always hits this arm.

**Fix:** one word — `writeFSUB32` → `writeFLD32` at `:2952`.

---

<a id="s1-7"></a>

## 1.7 P2 — `writeParameters` signature gate never fires for statics `[CODE-READ]`

`GenericX86CodeGenerator.java:7755-7768`:

```java
final int argc = rm.getNoArguments();          // declared params, no receiver
if (argc == referencedOps.length - 1) {        // assumes op0 is a receiver
    argTypes = new VmType<?>[argc]; ...
}
```

`IRGenerator.visit_invokestatic` (`:1366+`) builds `varOffs = new int[nrArguments]`
→ `CallAssignQuad.getReferencedOps()` returns exactly `argc` refs
(`CallAssignQuad.java:50-52` / `CallAssignQuad.java:62-64`, lhs **not** included).
So `argc == argc - 1` is always false, `argTypes` stays `null`, and every static
call falls through to the operand-derived width at `:7815-7817`:

```java
final boolean wide = haveSignature ? wideBySignature
    : (operand.getType() == Operand.LONG || operand.getType() == Operand.DOUBLE);
```

This is precisely the **L2-155** failure mode (`LongTest#test_parseLong` NPE) on
the unfixed static path: a stale operand type pushes the wrong width, the callee's
`RET argSlotCount*4` disagrees, and ESP drifts after the call.

Test gap: `L2Census.checkCallPushWidths:455-460` explicitly `continue`s unless the
quad is an `InstanceCall*` — static calls are never linted.

---

<a id="s1-8"></a>

## 1.8 P3 — constant-null field arms `[CODE-READ]`

`GenericX86CodeGenerator.java:6931-6941` (getfield) and `:7216-7225` (putfield):

```java
os.writeMOV_Const(SR1, ((IntConstant) refOp).getValue());   // 0
os.writeMOV(BITS32, SR1, SR1, fieldOffset);                 // mov SR1,[SR1+ofs]  (a LOAD)
return;                                                     // getfield: lhs never written
                                                            // putfield: store dropped
```

Under the documented null-trap model both fault at `[0+ofs]`, matching L1A (which
also has no explicit null check). Deviation only matters if the low page is mapped.
**Latent, low priority** — but `getfield`'s unwritten `lhs` is an
"undefined value" path with no diagnostic, so worth an explicit NPE.

<a id="s1-9"></a>

## 1.9 Other codegen notes

* **64-bit is stubbed, not implemented:** `writeInitializeClass` throws
  `"... deferred (CG-5)"` (`:6614`); `invokeinterface` 64-bit branch commented
  (`:7704-7707`). L1A handles both. Hard interop gap for `cd-x86_64-lite`, fails
  loud (not silent).
* **`checkLabel` never called from 3 `generateCodeFor` overloads** (measured);
  their address labels alias forward to the next positioned quad. Documented as B7
  ("19 methods") in `tests/l2oracle/docs/L2_COMPILER_DEEP_DIVE.md:1155`.
* **`loadEffectiveAddress(EDX, …, STACK)` throws** `IllegalArgumentException`
  (`:4739`) — compile-time crash waiting for the first user of the 3-arg CAS magic
  (currently no production call sites).

---

<a id="part-2"></a>

# Part 2 — IR construction: dominators, dominance frontiers, Cytron phi placement

Reviewed: `IRControlFlowGraph` (dominance/DF/phi/rename), `IRBasicBlock`,
`IRBasicBlockFinder`, `PhiOperand`, `PhiAssignQuad`, `SSAVerifier`.

<a id="s2-1"></a>

## 2.1 Checked and correct

| Area | Location | Verdict |
|---|---|---|
| Dominator fixpoint | `IRControlFlowGraph.java:330-363` | Cooper–Harvey–Kennedy: `startBlock.idom=self` seed, RPO sweep, `intersect` by postorder number (`:401-411`). DFS-postorder monotonicity holds ⇒ correct LCA. |
| Null-root + handler fixup | `:363-382` | Root nulled after fixpoint; unreachable handlers re-rooted; `computeDominatedBlocks` rebuilt from scratch afterwards (L2-004). |
| Dominance frontier | `:422-437` | Matches the Cytron doc at `:413-421`. Unreachable preds can only *over*-place phis (pruned later), never under-place. |
| Cytron seed + iterated-DF worklist | `:1744-1794`, `:1796-1821` | Per-def seeding; phi nvars re-queued until closure; dedup by slot scan is identity-safe despite `Variable.equals`. |
| L2-128 stack-slot filter at handler entries | `:1778-1781` | Correct: the VM resets the operand stack on dispatch. |
| Rename stack discipline | `:1826-1924`, `:2100-2158`, `:2165-2204` | Per-block push/pop balance; `rewritePhiParams` runs before child recursion **and** before `popVariables`, so `st.peek()` is the pred's end-of-block reaching definition in every ordering; phi LHS refs skipped (L2-130). |
| `placeHandlerPhis` (resume merges) | `:2042-2077` | Fills the genuine DF gap for single-covered-block tries; skipped for self-edge handlers (covered by `DF(handler)`). |
| Pre-deSSA verifier | `SSAVerifier.java:66-168` | arity == npred, tag set == pred set, def-dominates-use — solid *for what it checks*. |
| `splitCriticalEdges` mechanics | `:552-670` | Standard criticality test, `retargetEdge` covers Branch/Jsr/Table/Lookup, synthetic block wired with single pred/succ + explicit `UnconditionalBranchQuad` (L2-138). |
| Exception-edge model | `IRBasicBlockFinder.java:148-163` | Overlap test correct; self-edge ⟺ `handlerPC < endPC` (matches `javap`: finally `13 14 13`, catch `2 10 13`). |
| `pruneDeadPhis` | `:710-758` | Liveness seeded from live non-phi quads, transitively through phis, identity-keyed, runs before copies exist. |
| Topological phi-destruction order | `:841-895` | Producer-before-consumer fixed point (L2-022). |
| `typePhiResults` | `:489-522` | Wide-preference typing prevents narrow-homed wide merges. |

<a id="s2-2"></a>

## 2.2 P1 — handler-entry phi is never written on the exceptional dispatch `[ANALYSIS]`

Every predecessor edge of a handler block *is* an exceptional dispatch edge
(`IRBasicBlockFinder.java:157-162`) — there is no normal control transfer into a
handler. But deSSA flushes the corresponding copy at the **end of a covered
predecessor** (`IRControlFlowGraph.java:1129-1135`, `:1160-1236`), which executes
only when that predecessor completes *normally* — routing to the try's normal
successor, never to the handler.

Consequences for a try/catch with ≥2 covered blocks whose handler *reads* a local
defined outside `idom(handler)`:

* no covered pred finished before the throw ⇒ the phi home is never written
  (prolog-zeroed → 0/null);
* some covered pred finished earlier ⇒ the home holds that pred's end-of-block
  value (stale mix).

The self-edge case (`finally`, javac emits `13 14 13`) *is* handled (L2-159:
`rewritePhiParams(H,H)` + the guard at `:2185-2195` + the in-handler copy at
`:1109-1127`). Ordinary try/catch (`from 2 to 10 target 13`) has **no** self-edge,
so none of that fires.

**Deliberately invisible to the verifiers:**

* `IRControlFlowGraph.java:1283-1289` — "Handler-entry joins: copies on tagged
  normal edges do not execute on the exceptional dispatch … Counted for
  visibility, not flagged" (`tagHandlerEntryPhis++`).
* `SSAVerifier.java:52-55` — "the stale pre-try VALUE … is the documented S6.4
  approximation and is deliberately not flagged."

**Corpus gap:** every try/catch method in `PrimitiveTest.java` is either
single-covered-block (no phi) or has no handler read of a multi-block-defined local.
The triggering shape is absent from the test suite.

**Symptom class:** silent 0/null for locals read in catch blocks — the same family
the L2-125…L2-159 series has been patching piecemeal. Not a direct explanation of
`Integer.sizeTable` (that `<clinit>` is straight-line).

<a id="s2-3"></a>

## 2.3 P1 — synthetic critical-edge blocks get inverted live ranges `[ANALYSIS]`

* `splitCriticalEdges` (`:552-636`) creates edge blocks and `addBasicBlock`
  (`:691-697`) **appends** them to `bblocks`.
* `fixupAddresses` (`:1712-1726`) numbers blocks in array order ⇒ synthetic blocks
  (and their phi copies) get addresses **after every original block**, while the
  phi's readers at the join keep their mid-method addresses.
* Emission order == array order (`X86Level2Compiler.generateCode:168-190`), but
  runtime order is `pred → synthetic → join`.

A copy `X` for phi `P` in a synthetic block therefore gets an interval
`[E+1, M]` with `M < E` — **inverted**. Effects:

1. `LiveRange.interferesWith` (`LiveRange.java:45-47`) is a symmetric overlap test
   → `X` never interferes with any original range, although at runtime it executes
   immediately before the join read.
2. `LinearScanAllocator` sorts by assign address and expires ranges with
   `lastUse+1 < assign` (`:109-123`) → `X` can be handed the register of a
   *different* local `W` whose last use is the join read. `W` is then destroyed
   before its join read.
3. `forcedSpills` tests `def <= call <= last` → empty for inverted ranges, so such
   copies are never spill-protected.

Trigger: any explicit critical edge with a live phi **plus** another non-spilled
local live across the join. L2-138 fixed the *fall-through* hazard of these blocks;
their address placement is the remaining half.

<a id="s2-4"></a>

## 2.4 P2/P3 — smaller construction-side items `[ANALYSIS]`

* **`handlerEntryTops` silently skipped** when `excSlot >= renumberArray.length`
  or the slot is null (`:1852-1875`) ⇒ the L2-159 substitution at `:2185-2195`
  finds `null` and the self-edge phi source stays the phi's own nvar → a
  self-referential copy whose source home is never written. Gated by the same
  guard as the L2-128 `ExceptionArgument` push; practically rare (javac always
  touches the operand stack), but silent.
* **Null-`assignQuad` phi sources are silently dropped** (`:1091-1094`), and the
  floor at `:1239-1268` can kill a phi that still has live readers (`:1251-1253`).
* **Live phi cycles fall back to arbitrary order** when the producer-before-consumer
  topological sort detects a cycle (`:887-894`). `pruneDeadPhis` only kills *dead*
  cycles.

---

<a id="part-3"></a>

# Part 3 — deSSA, live ranges, register allocation

<a id="s3-1"></a>

## 3.1 P0 — see §1.2 (`flushCopy`) `[VERIFIED]`

<a id="s3-2"></a>

## 3.2 P2 — `LiveRange.compareTo` is not a valid total order `[ANALYSIS]`

`LiveRange.java:53-55` mixes *this* range's hull start with the *other* variable's
raw assign address → `sgn(a.compareTo(b)) != -sgn(b.compareTo(a))` in general. Fed
to `Arrays.sort` (`LinearScanAllocator.java:65`), which yields wrong scan order and,
for methods with ≥32 ranges, a potential `TimSort` "Comparison method violates its
general contract!" throw.

<a id="s3-3"></a>

## 3.3 P2 — `removeDefUseChains` coalescing is unguarded `[ANALYSIS]`

`IRControlFlowGraph.java:211-234`: no def-before-copy ordering check, uses
`equals` instead of identity, and does not exclude an operand after a match. It is
simultaneously (a) the *accidental* safety net that rescues §1.2 in the common case
and (b) a source of further mis-coalescing risk.

<a id="s3-4"></a>

## 3.4 Checked clean

* Per-version homes (no swap hazard between simultaneously-live copies).
* Spill-home / frame accounting: `setSpilledVariables` and `endMethod` agree
  (`GenericX86CodeGenerator.java:266-289`, `:4980-5010`); slots start at
  `noLocals`, distinct from argument slots.
* `expireOldRange` / `spillRange` ordering; the L2-134 active-set re-sort after a
  spill.
* Safepoints do not clobber registers (they are `cmp/jmp/int`, not `CALL`).
* `popHandlerVersions` + L2-129/L2-139 restore order; `handlerEntryTops` snapshot
  timing (when it does run).
* Constant-fold/phi revival (`dc70195af` L2-132) no longer kills defs with live uses.

---

<a id="part-4"></a>

# Part 4 — IR generator and quad semantics

<a id="s4-1"></a>

## 4.1 Checked clean

* **Binary operand order**: `doBinaryQuad` passes `(s1, s1, op, stackOffset)` so
  `refs[0]` = value1, `refs[1]` = value2; backend emits `op1 op op2`
  (`IRGenerator.java:1596-1618`, `GenericX86CodeGenerator.java:3865-3960`).
  Covered by `L2ModeMatrixTest.testIntAluModeMatrix`.
* Shift slot math for `lshl/lshr/lushr` (`:883-919`) — op1 = long base, op2 = count.
* `multianewarray` dimension order matches `SoftByteCodes.multinewarray_helper`
  and the working L1b.
* Switch key popped before construction; targets resolved with `retarget()` for
  split edges (L2-138).
* Handler entry: `ExceptionArgument` pushed into a per-handler **cloned** array,
  slot re-armed with a fresh `StackVariable` after the first instruction
  (`IRGenerator.java:236-300`) — clone is shallow but the exception slot is
  replaced in both arrays ⇒ no frozen-type divergence.
* jsr/ret wiring (`IRBasicBlockFinder.java:117-146`, `IRGenerator.java:1562-1594`):
  resume depth set explicitly; `ret` over-approximates to all resumes;
  `JsrQuad` deliberately not a terminator (`IRBasicBlock.java:194-205`).
* Terminators / dead code: `IRBasicBlock.add` inserts non-terminators *before* an
  existing terminator; terminator set covers Branch/Table/Lookup/Throw/Ret/return
  (`:206-215`).
* `putstatic` cannot be DCE'd (`StaticRefStoreQuad.getDefinedOp()` returns null;
  `AssignQuad.doPass3` is never invoked in production).
* Static field quads resolve at IR-gen *and* emit; store executes before the
  barrier; wide-const arm fixed by L2-149 with a red-green test.

<a id="s4-2"></a>

## 4.2 P2 — jsr/ret entry depth depends on translation order `[ANALYSIS]`

`IRGenerator.java:1562-1593`, `IRBasicBlockFinder.java:263-270` + `:114-136`.

* **Hazard A:** if a subroutine's entry address is *lower* than its `jsr`, the
  subroutine block is translated before `visit_jsr` can set its stack depth via
  `setSuccessorStackOffset()`; the depth then comes from the idom chain (possibly
  missing the pushed return address) → `astore <ret-slot>` writes a local slot
  instead of the pushed address → `ret` jumps to garbage.
* **Hazard B:** shared subroutines called at unequal depths — the last-processed
  `jsr` wins (`:1572`), and `visit_ret` overwrites *all* resume-block depths
  (`:1592`).

javac normally places subroutines last at equal depth, so probability is low, but
**nothing asserts depth agreement**. Post-deSSA verification of the jsr probe is
deliberately skipped (`L2PipelineTest.java:499-501`).

<a id="s4-3"></a>

## 4.3 P3 / latent

* **Compare results typed with the *operand* type**, not int
  (`IRGenerator.doBinaryQuad:1596-1618`, `visit_lcmp:1069-1079`). Benign today
  only because LONG/DOUBLE/FLOAT are never register-allocated and consumers pick
  width from the *destination* type. Any future consumer keying off the source
  type performs an 8-byte move and corrupts the adjacent slot.
* **`visit_dup2` / `visit_dup_x2` still branch on slot type**
  (`IRGenerator.java:574-576`, `621-622`) — the exact class of stale check L2-093
  removed from `dup`. One push that forgets to type its dest ⇒ wrong wide/narrow
  form ⇒ read of an unversioned high-half slot (the `s4_8` "unwritten-on-path"
  signature in `../L2-REGRESSION.md:217`).
* **Switch blocks acquire a spurious fallthrough successor**
  (`IRBasicBlockFinder.java:272-288` + `:79-94`) — *identical on master*, pre-existing;
  adds fake predecessors → extra phis / edge splits, skews liveness.
* **`instanceof` runs class initialization before the null test**
  (`:6123-6300`): `null instanceof X` must be `false` *without* initializing `X`.
  Side effect only; `checkcast` gets the order right.

---

<a id="part-5"></a>

# Part 5 — L1A ↔ L2 interoperability

L1A is the proven compiler and is the ground truth. Two reviews compared L1A and
L2 contract-by-contract and operation-by-operation.

<a id="s5-1"></a>

## 5.1 Contracts that MATCH (verified, do not re-investigate)

| Contract | Evidence |
|---|---|
| Frame layout: `[EBP]=codeId`, `[EBP+4]=saved EBP`, `[EBP+8]=retaddr`, `getEbpOffset`/`getWideEbpOffset` formulas | `l1a/X86StackFrame.java:330` == `l2/X86StackFrame.java:328`; prologue/footer emitted **line-for-line identical** (`l1a:200-256` vs `l2:199-255`): stack-overflow test, `writeLoadSTATICS`, `push ebp; push codeId; mov ebp,esp`, locals clear, `writeClassInitializers` |
| `SAVED_REGISTERSPACE = 0`, `saveRegisters()` a no-op | both compilers — and `forcedSpills` documents it explicitly (`X86Level2Compiler.java:411-421`) |
| Argument order (first arg pushed first / deepest), callee `ret argSlotCount*4` cleanup | `X86BytecodeVisitor` `vstack.push(eContext)`+`dropParameters` vs `GenericX86CodeGenerator.writeParameters` — same shape; ECX word pushed *first* ⇒ above the args, so it never shifts the callee's `[esp+n]` receiver fetch |
| Wide arg halves: hi pushed first, lo at the lower address (`[ebp+12]=lo,[ebp+16]=hi`) | `writeParameters:7794-7806` vs L1A `dwstore` |
| Return values: EAX / EAX:EDX / ST0 | both |
| `athrow`: EAX ← ref, `writeJumpTableCALL(VM_ATHROW_IDX)` | `l1a:1320-1333` vs `ThrowQuad:6554` |
| Handler stub shape: `LEA ESP,[ebp-n]; PUSH EAX; JMP` | `l1a` and `l2` `X86StackFrame` identical |
| STATICS/EDI: excluded from both register pools, shared `writeLoadSTATICS` (unconditional `XOR+MOV`), identical `hasLoadStaticsPragma` prologue | shared `X86CompilerHelper` |
| Safepoint: shared `writeYieldPoint` = `CMP FS:` + `INT` (no CALL, no register/flag clobber) | `X86CompilerHelper.java:319-343` — **not** a clobber source; placement differs only (L1A numeric back-edge vs L2 structural, L2-158) |
| getstatic/putstatic init guard: class → EDX, test `ST_ALWAYS_INITIALIZED`/`IST_INITIALIZED`, slow path through the `PUSHA/POPA` wrapper | L2 `writeInitializeClass:6602` mirrors L1A `:4311` |
| `getstatic`/`putstatic` ordering, wide halves `[d-4]=lo, [d]=hi`, shared `writeGetStaticsEntry`/`writePutStaticsEntry` | `X86CompilerHelper:699/717/807` shared by both; **no statics-index deviation found** |
| `getfield`/`putfield` offsets and per-signature loads/stores | MATCH (except the constant-null arms, §1.8) |
| Array bounds-check idiom | L2 `checkBounds:5889` vs L1A `:344` — same labels, same push order, same helper, same `cmp [ref+LENGTH_OFFSET*SLOT],idx; jna` (⇒ a null array faults at address 0 in **both**) |
| Allocation size: `push class; push -1` → `SoftByteCodes.allocObject(VmType,int)` with `size<0` → `hm.newInstance(vmClass)` | L1A `:3723-3724` == L2 `:6535-6536` |
| `ldc <class>`: same `writeResolveAndLoadClassToReg` → `getClassForVmType` target, same arg order | L1A `:3173` vs L2 `:5984` |
| `invokevirtual` TIB dispatch: identical 3-load + `call [AAX+nativeCode]` | L1A `:2879-2890` vs L2 `:7545-7566` |
| `invokeinterface`: same `argSlotCount`, same `X86IMTCompiler32.emitInvokeInterface` | 32-bit MATCH; 64-bit deferred |
| `ldiv/lrem` helper call: ECX pushed *below* the args (ANCHOR-L2-080) | MATCH |
| `lmul`: same 4-MUL shape, same push/pop discipline, EDI reloaded via `writeLoadSTATICS` | MATCH |
| `idiv/irem`: both `cdq; idiv`, both trap on `#DE` (`VmThread.java:1392` maps vector 0 → `ArithmeticException`) | MATCH |
| FPU control word set once in `cpu.asm`, not per compiler | MATCH |
| GC maps | L2 `createGCMapIterator()` returns `null` (`X86Level2Compiler.java:210-212`) — **harmless**: `VmProcessor.getGCMapIterator` (`VmProcessor.java:674`) has **no callers**; JNode's GC is a conservative whole-stack + saved-reg scan (`VmX86Thread.accept`). Ruled out as a boot-crash cause. |

<a id="s5-2"></a>

## 5.2 Deviations ranked by interop risk

1. **§1.3 `arraylength` clobbers EBX** — L1A cannot produce this; same bytecode
   yields different results per compiler. *Highest interop risk.*
2. **§1.5 `isCallLike` gaps** — `ConstantClassAssignQuad` (unconditional call, no
   PUSHA wrapper) is the concrete case; barriers only in barriered-GC builds.
3. **§1.7 static-call push widths** — the L2-155 class on the static path.
4. **§1.1 `_qb_0` wild jump** — L1A binds every bytecode label
   (`l1a/X86BytecodeVisitor.java:1170`) so L1A is immune; only L2 images jump wild.
5. **§1.4 shift-ECX, §1.6 FREM** — pure L2 miscompiles, silent divergence.
6. **64-bit stubs** — L2 fails *loud* where L1A works (blocks `cd-x86_64-lite`).
7. **`checkcast` success path pops EBX+ECX (L2-152/H5)** — an L2-only extra
   register discipline; correct post-fix but it means L2 frames and L1A frames
   differ in EBX/ECX liveness across checkcast. Any reasoning about EBX across a
   call must use the `forcedSpills` model, not a callee-saved model.

**Not a divergence (explicitly checked):** ECX frame discipline — L2 pushes ECX
first (deepest) everywhere, every `push ECX`/`pop ECX` pair audited is balanced
(including the 5-push/4-arg field barrier, 6-push/4-arg array barrier, 5-push/4-arg
static barrier), and because L1A never pushes ECX, the arg frame seen by a callee is
identical for both callers.

<a id="s5-3"></a>

## 5.3 Compactness audit (L2 must be *more* compact — it currently is not, everywhere)

| Site | L1A | L2 | Delta |
|---|---|---|---|
| `iinc` | `inc [ebp+ofs]` for ±1 | `add [ebp+ofs],imm` | +0/+1 B |
| `tableswitch` (n>4) | jump table ≈ `30 + 4n` B (`:3995`) | n×(`cmp imm; je rel`) ≈ `12n` B (`:6345`, disabled by `if (false && …)`, ANCHOR-L2-109) | **+8n−30 B — L2 worse** |
| every helper call (`new`, `ldc`, calls, barriers, ldiv) | n pushes | **+2 B** (`push ecx`/`pop ecx`) | ≈ +2 × call count |
| stack↔stack field/array ops | 1–2 insns | `push sr2` + 4–6 insns | +4–6 insns/op |
| `arraylength` stack/stack | 2 insns | 3 insns (and buggy, §1.3) | +1 insn |
| `checkcast` success | shared path | +2 pops per success (L2-152) | +2 insns |
| general int arithmetic | register-resident, 1 insn/op | spilled → `push; mov; op; mov; pop` (5 insns, e.g. `:3867-3873`) | +4 insns/op |
| register pool | full GPR pool (`L1AHelper.requestRegister`) | **ECX, EBX, ESI only** (`X86RegisterPool:41-44`) | *root cause of the spill tax* |

L2 recovers some of it through IR-level constant folding (`foldIntConstants:1079`,
`BinaryQuad.foldConstants`) and by materialising int constants as immediates
(`ConstantRefAssignQuad:335-338`). **Net: L2 is currently larger than L1A on
helper calls, memory ops, switches and arithmetic.** The compactness goal is not
met; the 3-register pool plus the mandatory ECX frame are the structural reasons.

Note the coupling: the *absence* of an ECX frame around `arraylength` is exactly
what turns §1.3 into a bug rather than a 2-byte cost.

---

<a id="part-6"></a>

# Part 6 — Bearing on the early boot crash

Established forensics (from `../SIBLING-BUGS-PLAN.md`, `tests/l2oracle/docs/PROGRESS.md`,
`tests/l2oracle/docs/RESUME.md`):

* Fault: `CODE(0018E243): 8B 00 3B 45 F0` = `mov eax,[eax]` with **eax = 0**, i.e.
  the L2 bounds idiom reading the length word of the **null** `Integer.sizeTable`
  in `java.lang.Integer.stringSize`. Attribution via image byte-pattern + methodmap.
* EIP moves across builds with identical compiler sources:
  `0x18E11B → 0x18E243 → 0x18E5E3 → 0x18EC43 → 0x18EC3B` (+ `0x10B807` under
  instrumentation). "EIPs are comparable only within one build."
* **Ruled out:** statics index mismatch, per-thread isolated statics, `getstatic`
  addressing (L2-160 probes green), the whole H-batch (H1/H2/H3/H5/H7), all of
  Wave C / L2-155 / L2-156, and — per §5.1 — GC maps, yield-point clobbering,
  class-init guard, and putstatic/getstatic store codegen.
* **The `<clinit>` store provably lands** (sentinel stores move the fault).
* Competing documented hypotheses: (a) `AbstractBootImageBuilder.copyStaticFields`
  skips `java.*` (`builder/.../AbstractBootImageBuilder.java:1438`) so java.*
  static *values* are never seeded while their AOT `<clinit>`s run at boot on
  whichever thread gets there first; (b) "emitter stack discipline" (H5-class ESP
  imbalance) — the ESP-depth lint was built, validated, and deliberately **not
  shipped** as unsound.

### What this review adds

1. **§1.1 is a new, concrete, previously-unlisted defect** that fits the *observed
   signature* (EIP moves with layout; landing arithmetic matches `0x18E242`/`0x18E11A`),
   fires in boot-critical methods (`IdleThread.run` executes `goto 0` on **every**
   iteration; `ClassInfo.getVmClass` is the class-loading wait loop), and is
   currently invisible to every gate (census, junit, oracle) because no gate checks
   that a referenced `_qb_N` label is defined.
2. **§1.2 is a live, verifier-visible miscompile of loop-carried phis** that the
   production pipeline silently ignores. Any boot method whose loop body reads the
   loop variable before updating it *and* whose source home cannot be coalesced
   computes garbage — a "layout-sensitive value corruption" of exactly the kind the
   ledger describes.
3. **§1.3 / §1.4 / §1.5** are all in the same family: an allocated register
   (EBX/ECX/ESI) silently destroyed, so a later read observes a value that "should
   have been stored but wasn't". A `sizeTable` reference held in a register across
   such an instruction would read as null even though `putstatic` executed — which
   is *precisely* the ledger's "the store lands, the read is null".
4. **`putstatic`/`getstatic` codegen itself is clean** (§5.1) — consistent with the
   "store lands" evidence. The remaining builder-side hypothesis
   (`copyStaticFields` skipping `java.*`) is orthogonal to the compiler and should
   be pursued in parallel.

### Recommended falsification experiments (in order)

1. **One-line fix `prev_addr = -1`**, add an undefined-`_qb_N` census lint, rebuild
   `sh build.sh -Djnode.compiler=L2 cd-x86-lite`, boot. *This single change is the
   highest-information experiment available.*
   **DONE 2026-09-26 — result in Part 9: the wild jump is gone (census clean), the
   panic moved to a real, decodable, previously-documented fault in
   `DefaultHeapManager.allocObject`. Step 2 is now the live blocker.**
2. If the crash persists: instrument the post-deSSA verifier into the production
   path (or gate the build on `SSAVerifier.verifyPostDessA` returning null) and fix
   §1.2 — the verifier already flags it, nothing just runs it.
3. Land §1.3/§1.4/§1.5 (all small, all red-green testable) and re-boot.
4. Only then pursue `copyStaticFields` / the `java.*` seeding hypothesis (it needs
   a native/entry-helper probe point because early AOT boot bypasses every Java
   probe tried so far).

---

<a id="part-7"></a>

# Part 7 — Invariants with **no** test, lint, or verifier coverage

1. **Every referenced label is bound.** Nothing checks that each
   `jmp/jcc/call` target has a definition; `L2Census.emissionBlock:415` /
   `emissionPushCount:497` treat a *missing* `_qb_N:` as "fall back to whole
   emission" — i.e. the tooling absorbs the symptom of §1.1.
2. **Address 0 specifically.** No method in `PrimitiveTest`/`L2HostTest` has a
   branch to bci 0.
3. **Runtime value correctness of handler-entry phi copies on the dispatch path** —
   carved out of `verifyPostDessA` (`SSAVerifier.java:52-55`) *and* of the tag
   assertion (`IRControlFlowGraph.java:1283-1289`).
4. **Register/address correspondence under synthetic-block layout** —
   `interferesWith` is never exercised against execution order.
5. **Shift destination == ECX** — matrix pins `rL=ECX` but only asserts the
   mnemonic substring; no probe asserts a shift *value*.
6. **Any FP arithmetic emission test** — `L2ModeMatrixTest` covers only FCMPG/FCMPL;
   there is no FADD/FSUB/FDIV/FMUL/FREM emission assert nor oracle probe ⇒ §1.6 is
   invisible.
7. **Static-call push widths** — `L2Census.checkCallPushWidths` skips non-instance
   quads, so `WIDTHMISMATCH` can never fire for `invokestatic`.
8. **EBX/ESI preservation across calls** — the M2 write-up asserts "callee-saved by
   JNode convention" but `l1a/X86StackFrame:389-404` has the pushes commented out
   and the L2 footer emits none. No test pins this; `forcedSpills` is the only
   mechanism and only for quads in `isCallLike`.
9. **`disp1 == disp2` operand aliasing** — the integer arms guard it (dead code in
   the real pipeline), the FP arms do not; neither direction is tested.
10. **`#DE` semantics** for `/0` and `MIN_VALUE / -1` (shared with L1A, untested).
11. **Post-deSSA verification of the jsr probe** — deliberately skipped
    (`L2PipelineTest.java:499-501`).
12. **Wide (LONG/DOUBLE) phi homes across critical-edge copies** — `verifyWidths`
    checks type symmetry, not that both halves are written on every edge.
13. **`ExceptionArgument` as a phi source at non-handler joins** — no corpus shape.
14. **The oracle never tests the bootimage/AOT path**: `all/build-x86.xml:106`
    defaults `jnode.compiler` to `default` (= L1A), so every oracle/mauve/census
    result describes a VM that *booted with L1A* and only force-compiles individual
    methods with L2 at runtime. Nothing in the harness observes AOT-emitted L2 code.
15. **clinit ordering at AOT boot** — `doInitialize` never runs on the early AOT
    path (`tests/l2oracle/docs/PROGRESS.md:1431-1434`); `AotClinitProbe` covers only a
    runtime-forced clinit.

---

<a id="part-8"></a>

# Part 8 — Suggested fix order

| Step | Change | Size | Gate to add |
|---|---|---|---|
| 1 | `prev_addr = -1` in `checkLabel` | 1 line | census lint: zero undefined `*_qb_N` targets — **DONE 2026-09-26 (Part 9)** |
| 2 | Run `SSAVerifier.verifyPostDessA` in `deSSAAndFixup` (build-fail on non-null), then fix `flushCopy` position (§1.2) | small + design | red-green on `P2.f` shape |
| 3 | push/pop `sr2` in `arraylength` (or use EDX) | 2 lines | executed probe with a value in EBX across `x.length` |
| 4 | guard the 12 shift arms when `reg1 == ECX` | 12 sites | value-asserting probe `int u=a+1; int v=b*2; return u<<v;` |
| 5 | add `ConstantClassAssignQuad` (+ decide IDIV/IREM drift) to `X86Level2Compiler.isCallLike`; align the IR twin | 2 lines | census lint |
| 6 | `writeParameters`: accept `argc == referencedOps.length` for statics | 1 line | extend `checkCallPushWidths` to `StaticCall*` |
| 7 | `FREM` `writeFSUB32` → `writeFLD32` at `:2952` | 1 word | FP emission assert |
| 8 | handler-entry phi placement (§2.2) and synthetic-block layout (§2.3) | design | add the missing corpus shapes to `PrimitiveTest` |
| 9 | re-boot `-Djnode.compiler=L2 cd-x86-lite` after each of 1–7 | — | boot to shell |

---

<a id="appendix-a"></a>

## Appendix A — artifacts produced during this review

* `L2_COMPILER_DEEP_DIVE.md` — pre-existing internal docs; note §15.1
  documents `checkLabel` as `(prev..addr]` (the off-by-one, unnoticed).
* Host-side harnesses used for verification (outside the repo, uncommitted):
  `L0Check`/`Emit` (full pipeline → text emission → undefined-label report),
  `DessAStage` (pipeline → SSA verifier transcript), `scan_goto0.py` (class-file
  scan for branches to offset 0).
* Existing ledgers to read next: `../SIBLING-BUGS-PLAN.md`
  (`:724-749` boot investigation, `:1209-1249` evidence ledger, `:1267-1279`
  stack-discipline hypothesis, `:1412-1515` L2-160), `tests/l2oracle/L2-REGRESSION.md`,
  `tests/l2oracle/docs/RESUME.md` (`NEXT` at `:72-85`).
* **Note:** `L2-157` does not exist anywhere in the repo (number skipped).
  **Open:** L2-160 (class-literal / `getModifiers` divergence), mauve v3
  `Class.init` (7 reproducible failures), the boot crash itself (queue item 1).

---

<a id="part-9"></a>

# Part 9 — Experiment log (2026-09-26): fix #1 executed end-to-end

Status of Part 6 / Part 8 step 1 after this session. Tree state: `a6df367f8` +
2 modified files, uncommitted.

<a id="s9-1"></a>

## 9.1 The change

```java
// GenericX86CodeGenerator.java:361  (was: private int prev_addr = 0;)
// ANCHOR-L2-161
private int prev_addr = -1;
```

plus a census, `GenericX86CodeGenerator.countUnboundInstrLabels()` (scans
`addressLabels`, reports every label handed out but never passed to
`setObjectRef`, i.e. `!os.getObjectRef(l).isResolved()`), invoked from
`X86Level2Compiler.generateCode` immediately after `endMethod()`:

```java
final int unbound = x86cg.countUnboundInstrLabels();
if (unbound > 0) {
    System.err.println("L2 label census: " + unbound + " undefined _qb_ label(s) in "
        + x86cg.getCurrentMethod().getFullName());
}
```

Silent in a healthy build — **zero** census lines in all three bootimage builds
run today.

<a id="s9-2"></a>

## 9.2 Verification gates (all green)

| Gate | Result |
|---|---|
| `L0Probe` text emission | `_qb_0:` now **defined**; `UNDEFINED branch targets: []` for `f`, `g`, `h`, `k` |
| `L2PipelineTest` | OK (37 tests) |
| `L2ModeMatrixTest` | OK (17 tests) |
| `L2HostTest` | OK (18 tests) |
| build census | 0 `L2 label census` lines over the whole image |
| fix baked into ISO | `countUnboundInstrLabels` string present in `bootimage.bin` (4 hits) — proves the ISO carries the new class (`jnode-core.jar` resolves to the `../../core/build/classes` *directory*, so no stale-jar trap) |

Bootimage builds: `sh build.sh -Djnode.compiler=L2 cd-x86-lite`, 36-37 s
incremental, `[bootimage] Compiling using X86-Stub and X86-L2 compilers`.

<a id="s9-3"></a>

## 9.3 Boot result — panic moved, and is now a *real* instruction

`/tmp/qemu_serial.log` (QEMU, 1 GB, entry 0), one boot:

```
... Initialize MemoryBlockManager
Start end: 07D50000 3FFE0000
Size     : 38290000
end of initialize.

proid: 00000000
int  : 0000000E  Error: 00000006  CR2  : 00000008  CR3  : 00001000
EIP  : 00451E08  CS   : 0000001B  FLAGS: 00213203  CR0  : 80000011
EAX  : 00000008  EBX  : 00000001  ECX  : 00000000  EDX  : 00000001
EBP  : 0011CDCC  ESP  : 0011CD44  EDI  : 02EF83C8  ESI  : 00000000
STACK: 00000000 00000000 00000010 00000000 00000000 00000000
CODE(00451DF8 ): 0C 24 00 00 59 8B 45 80 83 C0 F8 BA 01 00 00 00
CODE(00451E08 ): 89 10 83 7D CC 00 0F 84 40 00 00 00 51 FF 75 CC Real panic: int_die_halt! 00000000
```

Decoded (from `EIP-16`, image load base `0x100000`):

```
0x451DFC  59                      pop ecx
0x451DFD  8B 45 80                mov eax,dword[ebp-128]
0x451E00  83 C0 F8                add eax,0xFFFFFFF8
0x451E03  BA 01 00 00 00          mov edx,0x00000001
0x451E08  89 10                   mov dword[eax],edx     <-- #PF, CR2 = 8
0x451E0A  83 7D CC 00             cmp dword[ebp-52],0
0x451E0E  0F 84 40 00 00 00       je ...
0x451E14  51                      push ecx
0x451E15  FF 75 CC                push dword[ebp-52]
```

* `int 0000000E` = **#PF**, `Error 00000006` = user-mode write, page not present.
* `CR2 = 8`, `EAX = 8` ⇒ the store went through `base - 8` with `base = 0x10`.
* Verified against the image: bytes at file offset `0x351E08` match the `CODE()`
  lines exactly (load base `0x100000` re-confirmed).

**This is not wild-jump garbage** — it is a coherent instruction stream that
faults deterministically on a bad pointer.

<a id="s9-4"></a>

## 9.4 Attribution — `DefaultHeapManager.allocObject`, quad `_qb_81`

Method (no tooling needed): scan the text listing
`../../all/build/x86/32bits/bootimage/bootimage.txt` for the distinctive sequence

```
mov eax,dword[ebp-128] / add eax,0xFFFFFFF8 / mov edx,0x00000001 / mov dword[eax],edx
```

— 3 hits, only one followed by the crash's `cmp dword[ebp-52],0` tail:

```
Q…18DefaultHeapManager23allocObject…__qb_81:
   mov eax,dword[ebp-128]
   add eax,0xFFFFFFF8
   mov edx,0x00000001
   mov dword[eax],edx
Q…allocObject…__qb_82:
   cmp dword[ebp-52],0x00000000
   je  Q…allocObject…__qb_90
```

i.e. `org.jnode.vm.memmgr.def.DefaultHeapManager.allocObject(VmClassType,int)`.

Source correspondence — the last two statements of the method
(`DefaultHeapManager.java:367-371`):

```java
vmClass.incInstanceCount();                                  // -> __qb_80
VmMagic.setObjectFlags(result, Word.fromIntZeroExtend(
    ObjectFlags.GC_DEFAULT_COLOR));                          // -> __qb_81: mem[result-8] = 1
```

`MagicHelper` inlines `setObjectFlags` as `obj - 8` store of the flags word, so
**`result` was `0x10`**, not a heap pointer. ESI = 0 at panic time (clobbered by
the `call [edi+4280]` = `incInstanceCount` in `_qb_80` — the §7.8
callee-saved gap is real, though here the bad value was already in memory).

<a id="s9-5"></a>

## 9.5 Why: stale `result` home, live-range vs. layout inversion

Host pipeline (`L2Dump … allocObject --ir` / `--ranges`) for the same method:

```
B298:  76: allocatedSinceGcTrigger = 0
       77: s10_77 = gcThread
       78: s10_77.trigger(0)
       79: l5_5 = l5_3                  <-- copy, emitted as mov dword[ebp-128],esi
B311:  80: a1_1.incInstanceCount()
       81: mem[l5_5 + -8] = 1           <-- the fault
       …
B-2147483648:  91: l5_3 = 0             <-- DEFINITION of l5_3
               92: l6_2 = 0
               93: l4_2 = s10_5
               94: goto B95
```

Live ranges:

```
l5_2: 17-97  (local0)        l5_3: 92-117 (esi)
l5_4: 59-111 (local0)        l5_5: 80-117 (local0)
```

`l5_3` is **read at 79 and at 22**, but its live range starts at **92** — because
its definitions (`91`, `107`, `111`) all sit in **synthetic blocks appended at
the layout end** (`B-2147483648`, `B-2147483642`, …), while the read at 79 is
earlier *in address order*. Execution order is the opposite (the entry block
`B-2147483648` runs first, then loops to `B95`).

Consequences, both visible in the emitted code:

* the allocator treats ESI as free across address 79 (its last assignment before
  the copy is `and esi,0x00000004` in `_qb_72`), so the "spilled `result`" home
  receives whatever ESI happens to hold — `0x10` in this run;
* `mov dword[ebp-128],esi` then `call …` then read-back ⇒ the copy is not
  protected by the call either.

This is the report's **§2.3 (synthetic-block layout → inverted live ranges)** and
/or **§1.2 (`flushCopy` before the source def)** landing on the boot path —
whichever of the two is the precise mechanism here still needs the verifier run
(`SSAVerifier.verifyPostDessA` on this method) to separate.

<a id="s9-6"></a>

## 9.6 The panic is *not* new — it is the documented long-standing second crash

`tests/l2oracle/docs/RESUME.md:74` already lists it:

> `1. Boot crash … Integer.stringSize reads a null sizeTable (`mov eax,[eax]`,
> eax=0) **+ allocObject result=16 behind it**`

and `tests/l2oracle/docs/PROGRESS.md:637` records an earlier `allocObject` null
"entry copy had landed on the allocHeap edge".

A previous sighting with a **byte-identical signature** survives in
`/tmp/kdb_mux.log` (2026-09-23, version `5813624ad-20260923-083633`):

```
int  : 0000000E  Error: 00000006  CR2  : 00000008
EIP  : 00442ACD
CODE(00442ABD ): 0C 24 00 00 59 8B 45 80 83 C0 F8 BA 01 00 00 00
CODE(00442ACD ): 89 10 83 7D CC 00 0F 84 40 00 00 00 51 FF 75 CC
EAX  : 00000008  EBX  : 00000001  ECX  : 00000000  EDX  : 00000001  ESI  : 00000000
```

Same registers, same error code, same `CR2`, same bytes — only `EIP` differs
(`00442ACD` → `00451E08`, +`0xF33B`). The **same Sep-23 log also contains a
later boot of the same version string crashing at `0018E11B` with `CR2 = 0`**
(the `stringSize` signature), i.e. the two latent faults alternate across boots.

**Reading:** fix #1 removed the wild-jump *class*, and the panic that now fires
first is a pre-existing, coherently-decodable fault that was already documented
one build-generation back. Progress is real but partial: the previous
"`stringSize`" attribution has not been re-observed (single boot sample — needs
repeated boots to know whether it is gone or merely later).

<a id="s9-7"></a>

## 9.7 The boot image is **not** reproducible from identical source

Two back-to-back `cd-x86-lite` builds of byte-identical class files (`javac`
output hash `4fcc85a9…` for both runs):

| | build A | build B |
|---|---|---|
| `bootimage.bin` size | 63,893,504 | 63,893,504 (equal) |
| sha256 | `546706e1…` | `1765efdd…` |
| differing bytes | — | **48,715,708 of 63.9 M (76 %)** |
| faulting `add eax,-8` | **0x451EA2** | **0x451E62** |

Equal total size with 76 % of bytes different ⇒ the object *set* is identical
but the **emission order reshuffles** between runs (hash-iteration driven), so
every address downstream shifts. It is not only layout either — the codegen for
the *same method* differs between the manual-`javac` build and the ant builds:

```
run1 : 59 8B 45 80                83 C0 F8    mov eax,[ebp-128] ; add eax,-8
antA : 59 8B 85 78 FF FF FF       83 C0 F8    mov eax,[ebp-136] ; add eax,-8
```

(the spill slot moved 128 → 136), confirming that L2's IR/allocator also depends
on hash order — the caveat `L2Dump` already documents.

**Consequence for all forensics:** *EIPs are comparable only within one build.*
Cross-build comparisons must be byte-pattern + method attribution (as in §9.4),
never raw addresses. Address spread observed for this same instruction:

| build | version | address |
|---|---|---|
| 2026-09-23 | `5813624ad` | `0x442ABD` / `0x442ACD` |
| 2026-09-26 run1 | `9e558436b-dirty` | `0x451E00` / `0x451E08` |
| 2026-09-26 build A | `9e558436b-dirty` | `0x451EA2` |
| 2026-09-26 build B | `9e558436b-dirty` | `0x451E62` |

<a id="s9-8"></a>

## 9.8 Next steps (revised order)

1. Boot the **same** ISO 3-5×, record whether the `stringSize`/`CR2=0` signature
   reappears or `allocObject` is now the stable first fault. (10 min, decides
   whether §9.6 is "gone" or "later".)
2. Run `SSAVerifier.verifyPostDessA` over `DefaultHeapManager.allocObject` (and
   the whole boot corpus) to separate §1.2 from §2.3 as the mechanism here;
   gate the build on it.
3. Fix the mechanism — for §2.3 the fix is *layout* (emit synthetic blocks next
   to their CFG neighbours instead of appending at the end); for §1.2 it is the
   `flushCopy` position (needs live-range splitting per §1.2 "Fix direction").
4. Re-apply §1.3/§1.4/§1.5 (register-clobber family) — §7.8 shows `ESI` really is
   not preserved across calls, which matters now that we have a live example.

---

<a id="part-10"></a>

# Part 10 — Experiment log (2026-09-26): corpus verifier census, fix #2

Follow-up to Part 9, same session. Tree at the end of this part:
**3 modified files, uncommitted** — `GenericX86CodeGenerator.java` (fix #1),
`X86Level2Compiler.java` (fix #1 census hook), `IRControlFlowGraph.java`
(fix #2) — plus this report untracked.

<a id="s10-1"></a>

## 10.1 The census harness (host-only, no build needed)

Three throw-away tools in `$WORK/`, all sharing the `L2Dump` bootstrap
(`-Djnode.root=.`, classpath
`$WORK:core/build/testclasses:core/build/classes:$CLASSLIB:distr/build/classes:core/lib/log4j-1.2.8.jar`):

| tool | what it does |
|---|---|
| `VerifierCensus.java` | walks a class-file tree, pushes every loadable non-abstract/non-native method through `constructAndOptimize → optimizeOnce → deSSAAndFixup`, runs `SSAVerifier.verifyPreDessA` / `verifyPostDessA` on each |
| `StageProbe.java` | same methods, but builds the CFG four times and verifies after (S1) pre-deSSA, (S2) `deconstrucSSA`, (S3) `deconstrucSSA + fixupAddresses`, (S4) full `deSSAAndFixup` — attributes the introducing pass |
| `CopyOrderProbe.java` | address-independent "copy before source def" check (superseded by StageProbe S3, see 10.3) |

```sh
javac -nowarn -source 1.6 -target 1.6 \
  -cp "core/build/classes:core/build/testclasses:$CLASSLIB:distr/build/classes" \
  -d $WORK $WORK/VerifierCensus.java
java -Djnode.root=. -cp "$CP" VerifierCensus core/build/classes   # ~20 s
java -Djnode.root=. -cp "$CP" VerifierCensus $CLASSLIB       # ~3 min
java -Djnode.root=. -cp "$CP" StageProbe $WORK/offenders.txt
```

<a id="s10-2"></a>

## 10.2 Baseline census (before fix #2)

| corpus | classes | methods seen | compiled | **pre-deSSA** | **post-deSSA** |
|---|---|---|---|---|---|
| `../../core/build/classes` | 1,493 | 13,029 | 11,465 | **0** | **3** |
| `../classlib` | 25,901 | 63,720 | 53,955 | **0** | **50** |
| total | | 76,749 | 65,420 | **0** | **53** |

* `compile errors` (619 core / 7,821 classlib) are **harness classpath noise**,
  not compiler failures: `NoClassDefFoundError: org.apache.log4j.Logger`,
  `NoSuchMethodError: ConstMethodRef: …` from host/VM resolution differences.
  They are identical before and after fix #2.
* `verifyPreDessA = 0` over 65,420 methods ⇒ SSA construction, phi arity and
  dominance are clean; **every defect the verifier can see is post-deSSA.**
* One violation signature for all 53:
  `read of X at N: copy = X …; defs: [M: X = <expr> @M] (use @N)` with
  `M > N` — a deconstructed-phi copy placed **before the quad that defines its
  source**. Core offenders include `AbstractDeviceManager#rename`,
  `ParseNode#find`, `MemoryResourceImpl#claimMemoryResource`; classlib includes
  `java.lang.Integer#getChars`, `java.lang.Long#getChars`, `java.math.BigInteger#*`,
  `java.nio.*Buffer#hashCode`, `java.util.Arrays#sort2`.

<a id="s10-3"></a>

## 10.3 Attribution — the introducing pass

`StageProbe` results (49 of 51 offenders usable; 2 `WritableRaster` methods did
not reproduce → hash-order nondeterminism, see §9.7):

* **S3 (`deconstrucSSA` + `fixupAddresses`) is already dirty for 45/49.**
* S4 (full) dirty for the same set; the `F` cases are host resolution noise.
* S2 is dirty too but **unreliable**: quad addresses are still unset
  (`use @0`) until `fixupAddresses` runs, so `writtenOnEveryPath`'s in-block
  comparison false-positives there. S2 reports a *different* (spurious) copy
  than S3/S4 for e.g. `rename`.

Two facts close the attribution:

1. `IRControlFlowGraph.fixupAddresses()` (`:1712`) **only renumbers** — it
   walks `bblocks`, stores the old address in `bcQuadAddresses` and assigns
   dense ones. It never moves a quad. So S3's violations were already present
   in the quad list produced by `deconstrucSSA`.
2. The list order is fixed by `insertQuadAt` inside
   `deconstructOnePhi → flushCopy` (`IRControlFlowGraph:1375`).

⇒ **the copies are misplaced by `flushCopy`, i.e. report §1.2 / ANCHOR-L2-159's
conflict branch.**

The conflict logic, verbatim before the fix:

```java
// firstUse = first quad in b that reads the copy's LHS (identity compare)
// after    = (last in-block def of the copy's source) + 1
b.insertQuadAt(after > firstUse ? firstUse : after, q);
```

When `after > firstUse` it honoured (b) "before the first use of lhs" and
therefore placed the copy **in front of the source's definition**. That read
can only ever want the *pre*-copy value — the copied value does not exist yet —
so (a) "after the source's def" must win. Typical shape, `rename`:

```
15: l5_2 = l5_3        <- copy, source not yet defined
16: l5_3 = l5_2 + 1    <- defines the source, and is also firstUse (reads l5_2)
```

<a id="s10-4"></a>

## 10.4 Fix #2 — ANCHOR-L2-162

`../../core/src/core/org/jnode/vm/compiler/ir/IRControlFlowGraph.java`, one line plus
javadoc:

```java
// ANCHOR-L2-162: (a) wins the conflict with (b) -- see the javadoc.
b.insertQuadAt(after, q);
```

`firstUse` is still computed (the `firstUse < 0 → b.add(q)` append path is
unchanged), so the blast radius is exactly the conflicting cases.

<a id="s10-5"></a>

## 10.5 Gates after fix #2 (all green)

| gate | before | after |
|---|---|---|
| `L2PipelineTest` + `L2ModeMatrixTest` + `L2HostTest` | 72 OK | **72 OK** (incl. `finallyThrowsLong`, `nestedCatchLong`, `test_keySet` — the L2-159/L2-127 regressions that motivated the old branch) |
| core census post-deSSA | 3 | **0** |
| classlib census post-deSSA | 50 | **0** |
| pre-deSSA census (both) | 0 | 0 |
| `sh build.sh -Djnode.compiler=L2 cd-x86-lite` | — | `BUILD SUCCESSFUL`, 0 `L2 label census` lines |

Reproducing the gate:

```sh
java -Djnode.root=. -cp "core/build/testclasses:core/build/classes:$CLASSLIB:\
core/lib/junit-4.5.jar:core/lib/log4j-1.2.8.jar:distr/build/classes" \
  org.junit.runner.JUnitCore org.jnode.vm.compiler.ir.L2PipelineTest \
  org.jnode.vm.compiler.ir.L2ModeMatrixTest org.jnode.vm.compiler.ir.L2HostTest
```

Census files kept at `$WORK/census-{core,classlib}.txt` (before) and
`census-{core,classlib}2.txt` (after); offenders list in
`$WORK/offenders.txt`, stage attribution in `stageprobe.txt`.

<a id="s10-6"></a>

## 10.6 Boot — unchanged panic, so fix #2 does not reach the crash

QEMU (`start_qemu.sh simple all/build/cdroms/jnode-x86-lite.iso`, ISO built
after the edit):

```
end of initialize.
int  : 0000000E  Error: 00000006  CR2  : 00000008
EIP  : 00451DE8
CODE(00451DD8 ): 0C 24 00 00 59 8B 45 80 83 C0 F8 BA 01 00 00 00
CODE(00451DE8 ): 89 10 83 7D CC 00 0F 84 40 00 00 00 51 FF 75 CC
EAX  : 00000008  EBX  : 00000001  ECX  : 00000000  EDX  : 00000001  ESI  : 00000000
```

Byte-for-byte the Part 9 signature (`add eax,-8; mov [eax],edx` in
`DefaultHeapManager.allocObject`, `result == 0x10`); EIP moved `0x451E08 →
0x451DE8` (−0x20), pure image drift.

`L2Dump … allocObject --ir` output is **byte-identical to the pre-fix dump**
(`$WORK/alloc_ir.txt`, diff = 0 lines): `allocObject` contains no
`flushCopy` conflict, so fix #2 could not touch it. **Two independent defect
classes are now confirmed:**

* **class A — §1.2 copy placement** (53 methods, fixed by §10.4, invisible to
  the boot crash so far);
* **class B — §2.3 layout vs. live ranges** (`allocObject`, the actual first
  panic, still open).

<a id="s10-7"></a>

## 10.7 Class B evidence — why `allocObject` is a layout bug

Post-deSSA dump of `DefaultHeapManager.allocObject` (list order = address
order = emission order):

```
B0..B37:
   7: if s10_14 == 0 goto B-2147483648
   … 22: s10_28 = l5_3            <- use of l5_3 at address 22
   … 79: l5_5 = l5_3              <- copy into the spill home (the crash site)
B-2147483648:                      <- id = Integer.MIN_VALUE = nextSyntheticBlockPC
  91: l5_3 = 0                     <- def of l5_3
  …
B-2147483641: 111: l5_3 = l5_4     <- other defs, also at the tail
B-2147483640: 115: l5_5 = l5_3; goto B311
B-2147483639: 117: l5_5 = l5_3; goto B311
```

live ranges: `l5_3: 92-117 (esi)`, `l5_5: 80-117`, `l5_4: 59-111`.

* Synthetic blocks are allocated from `nextSyntheticBlockPC = Integer.MIN_VALUE`
  (`IRControlFlowGraph.java:95`, used at `:594`) and **appended to `bblocks`**
  when created, i.e. they are laid out last — after every block that reads the
  value they define.
* The value *is* defined before the use along the CFG (that is why the census
  and `verifyPostDessA` report `allocObject` as clean: `writtenOnEveryPath`
  accepts dominance, not address order). But the allocator works on **address
  intervals**, so `l5_3`'s range starts at 92 while it is read at 79 and 22:
  at address 79 ESI is considered free, and the copy
  `mov dword[ebp-128],esi` stores whatever ESI holds (`0x10` here), which
  `setObjectFlags` then decrements to `8` and dereferences → `#PF CR2=8`.
* This is exactly §2.3. It is *not* fixable by any `flushCopy` change, and the
  SSAVerifier as written will never report it (its model is CFG/dominance
  correct; only the address-derived layout is wrong).

<a id="s10-8"></a>

## 10.8 Recommended next step (for the following session)

Add a layout pass so that address order matches the CFG, then re-run the same
gates:

1. `IRControlFlowGraph.layoutBlocks()` — walk successors from the entry block
   (DFS/prefer-fallthrough, the order the emitter already walks), rebuild
   `bblocks` in that order, append unreachable blocks at the end. Call it from
   `X86Level2Compiler.deSSAAndFixup` immediately **before** `fixupAddresses()`.
   Rationale: linear scan over `[start,end]` intervals is only sound when
   address order is a topological/trace order of the CFG, and synthetic edge
   blocks currently break that.
2. Gates: 72 host tests → both censuses (expect still 0) → build → boot.
3. Watch for: handler/try block ordering (`isStartOfExceptionHandler`),
   `setStartPC` consumers, and the `bcQuadAddresses` map (identity-keyed, so
   reordering is safe for it).
4. If layout is too invasive, the alternative is CFG-based live ranges
   (§2.3 "Fix direction" in the original review) — bigger change, no new
   invariant to get wrong.

Then re-check the boot panic, and in parallel run the repeated-boot experiment
from §9.8.1 (3-5 boots) to learn whether the `stringSize`/`CR2=0` signature is
really gone or just later than `allocObject`.

<a id="s10-9"></a>

## 10.9 Part 8 / Part 6 status after this session

| step | status |
|---|---|
| 8.1 fix `prev_addr` + census lint | **DONE** (Part 9) |
| 8.2 build + boot | **DONE** (Part 9), panic moved to a decodable site |
| Part 6 exp. 1 (`prev_addr = -1`, rebuild, boot) | **DONE** (Part 9) |
| Part 6 exp. 2 (verifier in the production path) | **DONE in spirit** — census exists and runs over 65,420 methods in ~4 min; not yet wired into the build |
| Part 6 exp. 3 (flushCopy / synthetic layout) | **half done**: `flushCopy` fixed and measured (§10.4-10.5); **layout (§2.3) attempted and reverted (§11.1)** |
| boot to shell | **blocked — two alternating faults, §11.3** |

---

<a id="part-11"></a>

# Part 11 — Experiment log (2026-09-26): §2.3 layout attempt, reverted

End state of the session. **Tree: 3 modified files, uncommitted** —
`GenericX86CodeGenerator.java` (fix #1), `X86Level2Compiler.java` (fix #1
census hook), `IRControlFlowGraph.java` (fix #2 only) — plus this report
untracked. `git diff --stat` → `47 insertions(+), 2 deletions(-)`.

<a id="s11-1"></a>

## 11.1 Fix #3 (ANCHOR-L2-163): tried, regressed, reverted

**What it did.** `splitCriticalEdges` appended every synthetic edge block at
the end of `bblocks` (`addBasicBlock`). The attempt inserted each block
immediately **after its source** (`insertBasicBlockAfter`), so its phi copies
are laid out before the blocks that read them.

**It fixed exactly what it targeted.** For `DefaultHeapManager.allocObject`:

| | before | after |
|---|---|---|
| `B-2147483648` (the edge block) | address 91, i.e. after every reader | address 7, right after its source `B37` |
| `l5_3` live range | `92-117 (esi)` — **misses the reads at 22 and 79** | `9-107 (local0)` — covers them |
| register | `esi` (dead/free at address 79 → copy stores `0x10`) | stack home |

72/72 host tests still passed, both censuses stayed at **0/0**, build clean.

**Why it was reverted: boot went *backwards*.**

```
Starting JNode / VmSystem.initialize            <- crash here now
int 0000000E  Error: 00000004  CR2 : FFFFFFFC
EIP : 00343914   EAX : 00000000
CODE: 8B 40 FC BA C0 01 00 00 8B 40 10 8D 40 04 FF D0
```

attributed to `org.jnode.vm.SoftByteCodes.allocObject(VmType,int)`,
`__qb_9` (byte-identical `51 FF 75 F4 FF 75 10` = `push ecx;
push [ebp-12]; push [ebp+16]` prologue): a helper call whose receiver was
null, i.e. a phi copy that should not have executed did.

**Mechanism (why the naive insert is unsafe).** `splitCriticalEdges` only
splits an edge when `pred.getSuccessors().size() > 1` — the source is always a
**conditional branch with an implicit fall-through**, plus one explicit target
which is the edge being split. Inserting the edge block right after the source
makes it the source's *layout successor*, so the source now **falls through
into the edge block**: both branch outcomes run the edge's phi copies. In
`allocObject` terms, `7: if s10_14 == 0 goto E` used to fall through to `B44`;
after the change it fell into `E` (`l5_3 = 0; l6_2 = 0; l4_2 = s10_5; goto B95`),
so the `!= 0` path also saw `l5_3 == 0`.

The IR is explicit about this: ANCHOR-L2-138 added an *unconditional* branch to
each split block precisely because **IR blocks fall through to their layout
successor** when the last quad is not a branch. Anything inserted between a
block and its fall-through target therefore changes semantics.

**Lesson for the next attempt:** the 72 host tests are IR/SSA-level and do
**not** catch emitted fall-through errors — only a boot does. A safe placement
rule must satisfy both:

1. the block may only be inserted **after a block with no implicit
   fall-through** (terminator is `UnconditionalBranchQuad` / `RetQuad` /
   throw / switch), and
2. **before the first reader** of its copies (in practice: before the join, and
   before every block in the join's dominance subtree that reads them).

A single insertion point satisfying both does not always exist; when it does
not, the correct fix is a real layout pass (DFS from the entry block with
explicit fall-through decisions) rather than a local splice — i.e. the §2.3
"Fix direction" as originally written.

<a id="s11-2"></a>

## 11.2 Reverted state re-verified

After the revert (fix #1 + fix #2 only):

* `sh build.sh -Djnode.compiler=L2 cd-x86-lite` → `BUILD SUCCESSFUL`,
  0 `L2 label census` lines;
* 72/72 host tests;
* diff reduced to the two intended fixes (see the head of this Part).

<a id="s11-3"></a>

## 11.3 The boot now alternates between two faults — fault-2 attribution corrected

Same compiler (fix #1 + fix #2), two boots, two different signatures:

| boot | reached | fault |
|---|---|---|
| build after fix #2 | `end of initialize.` | `#PF error 6, CR2=8, EIP 00451DE8` → `DefaultHeapManager.allocObject`, `result == 0x10` (§9.3-9.5) |
| build after revert | `end of initialize.` | **`#PF error 4, CR2=0, EIP 0018EC3B, EAX=0`** → `java.lang.Integer.stringSize` (below) |

So the `stringSize`/`CR2=0` signature of §9.6 is **not gone — it alternates
with `allocObject`**, matching the Sep-23 log (`0018E11B`, `CR2=0`) and
`tests/l2oracle/docs/RESUME.md:74`, which already lists both together.

**Attribution of fault 2** (from `bootimage.txt`,
`Q34java4lang7Integer23stringSize2e28I29I`):

```
; the class-init barrier for the getstatic -- emitted, and in the right order
__bci_3:
        mov ebx,dword[edi+69740]         ; VmType ref (shared statics)
        test dword[ebx+12],0x00000100    ; state & ST_ALWAYS_INITIALIZED
        je  __bci_3$$testiso_cinit
        jmp __bci_3$$done_cinit_ex
__bci_3$$testiso_cinit:
        fs mov ebx,[+12]                 ; isolated statics table
        test dword[ebx+11860],0x00000100 ; IST_INITIALIZED
        je  __bci_3$$do_cinit_ex
        jmp __bci_3$$done_cinit_ex
__bci_3$$do_cinit_ex:
        call ..._$$init_java.lang.Integer
        jmp __bci_3$$done_cinit_ex
__bci_3$$done_cinit_ex:
        fs  mov ecx,[+12]
        mov esi,dword[ecx+11888]         ; ESI = Integer.sizeTable  <-- NULL
        mov ecx,dword[ebp-4]             ; ECX = index = 0
        jmp __bci_7$$cbtest
__bci_7$$cbfailed:                       ; == SoftByteCodes.throwArrayOutOfBounds
        push esi ; push ecx ; call [edi+1420]
__bci_7$$cbtest:                         ; == checkBounds
        cmp [esi],ecx                    ; <-- #PF here: register-indirect
        jbe __bci_7$$cbfailed            ;     form `mov eax,[eax]` in the
                                         ;     0018EC3B build
```

**Correction (2026-09-27).** The reading recorded here on 2026-09-26 was wrong
in two ways:

1. `$$cbtest`/`$$cbfailed` are created **only** in `checkBounds`
   (`GenericX86CodeGenerator.java:5849-5850`; L1A `X86BytecodeVisitor.java:347`)
   and the `failed` arm ends in `invokeJavaMethod(getThrowArrayOutOfBounds())`
   → `call [edi+1420]` = `SoftByteCodes.throwArrayOutOfBounds(Object, int)`
   (`SoftByteCodes.java:371`). It is the **array bounds check**, not a
   class-init barrier: `jbe cbfailed` means `length <= index`, not "not
   initialised".
2. The barrier *is* emitted for this getstatic and in the correct order
   (holder test → isolated test → init call → load the slot), so "no barrier /
   elided at compile time" is dead as a hypothesis too.

What faults is the **array-length load on a null arrayref**. The panic's stack
words are `[ebp-0x14]`=0 (arrayref), `[ebp-0x10]`=0 (index), `[ebp-0x0c]`=6
(the argument), with `EAX`=0 and `CR2`=0. The null object is
`java.lang.Integer.sizeTable`, read from isolated slot 11888 *after* the
barrier returned.

So the open question — register **F1** — is why the slot is null *after* a
barrier that ran and decided the class was done:

- **(i)** runtime `state&ST_ALWAYS_INITIALIZED` (0x100) or `IST_INITIALIZED`
  (0x100) is set while the slot is still null;
- **(ii)** `<clinit>` was never entered, or is stuck `IST_INITIALIZING`;
- **(iii)** F6 — the read and the write reach different isolated tables.

**Withdrawn:** §11.4(2) and §11.5(1) as previously written ("make the test
tolerate a null holder") — that would patch the bounds check instead of the
cause. Fix #1 already guarantees every branch target here is bound (census 0);
this was never a label problem.

**One probe build separates the three.** Hook `MemoryBlockManager.initialize`
(`MemoryBlockManager.java:299`) immediately after its
`Unsafe.debug("end of initialize.")` — proven to execute on the AOT path, it is
the last line printed before the panic — and dump `state`, the isolated state
and the slot value for
`VmSystem.getSystemClassLoader().findLoadedClass("java.lang.Integer")`
(loads without initialising). Do **not** instrument `VmType.initialize()`: it
is `@Inline` on the barrier path, and doing so in this session moved the boot
to an unrelated earlier crash (`int 0x31` stack-overflow trap, EIP `0010B807`);
reverting restored `0018EC3B` byte-for-byte.

**Or try the zero-boot discriminator first** (register F1): emission is gated
on `cls.isAlwaysInitialized()` at *compile* time and the barrier exists, so
`state & 0x100` was clear in the compiler — yet the code tests `state` again at
runtime on the image's serialized VmType. `VmType.link()` (`:1769`) and
`VmType.verifyBeforeEmit()` (`:2232`) both set that bit when
`getInitializerMethod()` returns null, which happens whenever `methodTable` is
null (`:2314`). Logging "class file has `<clinit>` but emitted state says
always-initialised" on the build side confirms cause (i) with no boot at all.

<a id="s11-4"></a>

## 11.4 Where this leaves us

Two independent, both-boot-blocking defects remain, and they take turns:

1. **§2.3 layout / linear-scan** — `allocObject`, `CR2=8`. Diagnosed to the
   exact quad and register (§10.7); a naive placement fix regresses boot
   (§11.1); needs the safe rule or a real layout pass.
2. **`Integer.sizeTable` null at boot** — `Integer.stringSize`, `CR2=0`
   (§11.3; mechanism corrected 2026-09-27: an NPE **inside** `checkBounds`,
   after a barrier that was emitted correctly — not a null-unsafe barrier).
   The next step is the one probe build of §11.3, which also decides register
   F5/F6.

Fixed and gated earlier in this review (since committed as **L2-161** and
**L2-162**): **#1** `_qb_0` binding + census lint, **#2** `flushCopy` conflict
(53 → 0 verifier violations over 65,420 methods, 72/72 tests).

<a id="s11-5"></a>

## 11.5 Suggested order for the next session

1. Run the **F1 probe build** of §11.3 (one edit in
   `MemoryBlockManager.initialize`, one build, one boot) and read off which of
   the three causes it is. It is a *measurement*, not a fix, and cheap enough
   to do ahead of the bootimage block — it decides register F5/F6 — but the
   fix itself still waits for the compiler queue (`HANDOVER.md` §5.1–§5.5).
2. Fix §2.3 with the §11.1 rule (insert only after a fall-through-free block,
   before the first reader), or the layout pass. Boot again.
3. Wire `VerifierCensus` into the build as the §1.1 "missing guard rail"
   (`-Djnode.census=true` → fail the build on any post-deSSA violation).
4. Repeat boots ×3 once a boot survives to `end of initialize.`, to make sure
   a third latent fault is not waiting behind these two.
