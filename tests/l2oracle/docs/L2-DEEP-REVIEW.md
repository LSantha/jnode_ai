# L2 Backend Deep Review — branch `L2-Nex-N2.5-Pro` @ 5813624ad (2026-09-23)

Method: full-file review of the L2 pipeline (not just the branch diff — master-side
code is in scope), four parallel deep passes (SSA/deSSA in `IRControlFlowGraph`,
IR/quads/allocator, x86 codegen, verification infrastructure), followed by
personal spot-verification of every headline finding against the current tree
(all HIGH findings below were re-confirmed by direct reads; two were additionally
machine-verified by executing the current compiled pipeline on the host).

Existing state: `../SIBLING-BUGS-PLAN.md` queue P0–P5 applied
(L2-142..146), P6–P19 pending. Host suites green at review time: T0 18/18,
T3 15/15, T1 30/31 (the 1 failure is the documented `testSSAVerifierCorpus`
anomaly, `L2PipelineTest.java:670`). Census: 11,373 OK / 169 FAILED / 29 OTHER /
7 MAGIC over ~11.6k boot methods.

---

## 1. Verdict summary

The Cytron/SSA skeleton is structurally sound (iterated-DF seeding, Cooper
dominators, tagged sources, pruned-SSA, edge-based deSSA with critical-edge
splitting). The remaining miscompiles concentrate in three areas, exactly
where the test net is weakest:

1. **Emitter mode-matrix corners** (H1–H4 below) — silent value corruption
   reached by ordinary Java shapes; nothing in the current net sees wrong
   values from these paths.
2. **Register/stack discipline around special sequences** (H5, M1–M4) —
   push/pop imbalance and scratch-register assumptions.
3. **Exceptional-edge versioning** (pending P6/P7/P9/P18 + F2 amplifier) —
   structurally the riskiest cluster, only partially value-covered.

**Seven new bugs confirmed that are not in the sibling-bug plan** (H1–H7),
plus four medium/low finds (M1–M5) and verification of all pending P-items.

---

## 2. New confirmed bugs (not in SIBLING-BUGS-PLAN)

### H1 — HIGH — `a >> b` / `a >>> b` emits a LEFT shift when the count is in ECX
`GenericX86CodeGenerator.java:1756` and `:1777`, overload
`generateBinaryOP(T reg1, T reg2, BinaryOperation, T reg3)` (MODE_RRR):

```java
case ISHR:
    ...
    if (reg3 != X86Register.ECX) { PUSH ECX; MOV ECX,reg3; writeSAR_CL(reg1); POP ECX; }
    } else { os.writeSAL_CL((GPR) reg1); }   // should be SAR_CL
case IUSHR:
    ...
    } else { os.writeSAL_CL((GPR) reg1); }   // should be SHR_CL
```

The ISHL arms two lines up correctly use SAL_CL; the ISHR/IUSHR else-arms are a
copy-paste. Sibling audit over all 17 ISHR/IUSHR overload arms: **these two are
the only SAL_CL slips** (`grep writeSAL_CL` — every other occurrence sits in an
ISHL arm or the long-shift helper). Direct sibling of fixed ANCHOR-L2-051 (which
fixed only the non-ECX branch of this same overload).

Trigger: any `>>`/`>>>` whose value, count and result are all register-homed
with the count third in line for the pool. Pool order is ESI → EBX → ECX
(`X86RegisterPool.java:39-42` + remove-from-end), so ≥3 simultaneously
register-homed ints reach ECX. Dispatcher has no shift special-casing
(`BinaryQuad.java:505-509`). Effect: silent `a >> b` → `a << b`.

Why the net missed it: mode-matrix test drives fixed registers and `String.contains`
substring assertions; oracle shift probes evidently never landed the count in ECX.

Fix: two one-word edits (SAR_CL, SHR_CL). Regression test: mode-matrix row with
**all four allocatable registers swept as count**, value-asserted on the oracle
(`shl/shr/ushr` probes with counts that force RRR × ECX; a disassembly pin is
sufficient and cheap).

### H2 — HIGH — LCMP (register result, spilled long, long constant) destroys the operand's spill slot
`GenericX86CodeGenerator.java:2190-2201`, overload
`generateBinaryOP(BinaryQuad, T reg1, int disp2, op, Constant c3)` (MODE_RSC):

```java
os.writeXOR(gpr1, gpr1);
os.writeSUB(BITS32, X86Register.EBP, disp2lsb, v_lsb);   // writes BACK into op1's home
os.writeSBB(BITS32, X86Register.EBP, disp2msb, v_msb);
```

SUB/SBB with a memory destination **store** `v1 - v2` into the compared long's
spill slot; every later use of that variable reads garbage. This exact defect
was already diagnosed and fixed in the SSC twin
(`:3576-3579`, ANCHOR-L2-061 comment: *"old code SUB/SBB'd immediates into the
operand slots, destroying a live spilled long"*) — the fix was applied to one
mode and not the other.

Trigger: `long x = ...; boolean b = x < 123456789012L; use(x);` with x spilled
and the LCMP int result register-homed. `ldc2_w` yields a parse-time
LongConstant (never re-homed), so RSC is directly reachable.

Fix: compute via scratch registers (copy halves into SR1+another, or XOR-then-test
pattern like the SSC arm), never writing the operand slot. Regression test:
spilled-long compare vs `ldc2_w` constant with a post-compare use, host IR +
guest value rows.

### H3 — HIGH — `putstatic` of a wide constant loads the halves and never stores
`GenericX86CodeGenerator.java:6725-6736` (ANCHOR-L2-095 arm):

```java
if (val.getAddressingMode() == CONSTANT
    && (val instanceof LongConstant || val instanceof DoubleConstant)) {
    ...
    os.writeMOV_Const(SR1, (int) (bits & 0xFFFFFFFFL));
    os.writeMOV_Const(X86Register.EDX, (int) ((bits >>> 32) & 0xFFFFFFFFL));
    // <-- falls off: no writePutStaticsEntry64 call
}
```

The stack-mode arm immediately below (`:6740-6753`) does call
`writePutStaticsEntry64`. Effect: `static long X = 5L;` / `static double D = 1.5;`
in an L2-compiled `<clinit>` silently leaves the zero default. Reachable via
`ldc2_w` and via copy-propagated wide constants (the case the anchor added).

Fix: append the shared/isolated `writePutStaticsEntry64` block (same shape as
the stack arm). Regression: oracle clinit probe (add a class with wide const
statics, read back in a probe method).

### H4 — HIGH — D2I / F2L / D2L emit raw FISTP: wrong rounding, wrong NaN/overflow semantics
- `GenericX86CodeGenerator.java:746-756` — D2I, register dest
- `GenericX86CodeGenerator.java:950-954` — F2L, stack dest
- `GenericX86CodeGenerator.java:960-964` — D2I, stack dest
- `GenericX86CodeGenerator.java:965-970` — D2L, stack dest

All are bare `FLD32/FLD64` + `FISTP32/64`. Under the global round-to-nearest
control word (post `c1b3b584f`), `(int) 3.7d` ⇒ 4 (JLS: 3); NaN ⇒ 0x80000000
(JLS: 0); ±Inf/overflow ⇒ INT_MIN/impl. (JLS: ±MAX saturate). Meanwhile
**F2I was fixed** to call `X86CompilerHelper.emitF2I` (:736, :841, :947), and a
full JLS-correct `X86CompilerHelper.emitF2L` exists at `X86CompilerHelper.java:1108`
— **but no L2 call site uses it** (only l1a/l1b do). The L2 half of the
FISTP fix (`453ca9d1e`) never landed.

Trigger: `(int)doubleVar`, `(long)floatVar`, `(long)doubleVar` — ordinary Java.
The oracle has zero D2I/F2L/D2L rows (conversion probes are absent from
`Probes.java` value grid), so this has been invisible.

Fix: route all four sites through `emitF2I`/`emitF2L` (new wrappers where the
dest shape differs). Regression: conversion probes incl. 3.7/−3.7, NaN, ±Inf,
±2^31/±2^63 boundaries, −0.0, both directions, both destination modes.

### H5 — HIGH — Successful checkcast leaks 8 bytes of stack; interface/array checkcast clobbers pooled EBX
`GenericX86CodeGenerator.java:5907-5923` vs `:5968-5969`:

`writeInstanceTest` pushes ECX+EBX (after the null test) and the success path
**jumps into `trueLabel` from inside the test** (`instanceOfClass`
`writeJMP(trueLabel)` at ~:6083; `instanceOf` loop `JCC(trueLabel,JE)` at
~:6143) with both values still on the stack. `generateCodeFor(CheckcastQuad)`
pops them on the false fallthrough only; the code at `trueLabel`
(:5922-5923) has **no pops**. Contrast `InstanceofAssignQuad` (:6007-6009)
which pops on both paths.

Effects: (a) every successful non-null checkcast leaves ESP 8 bytes higher —
masked by EBP-relative locals but accumulates in loops (eventual overflow) and
corrupts any ESP-relative addressing elsewhere in the method; (b) on the
interface/array path the loop counter **is EBX, which the L2 pool allocates** —
a value live across the checkcast returns as a decremented count. Master had a
no-op checkcast (`//todo`), so this is a new-on-branch emission; reachable by
plain `(String) obj`.

Secondary defect in the same helper: for interface/array targets the
resolve+class-init sequence (`:5946-5947`) runs **before** the ref is normalized
out of ECX (:5950-5955), so an ECX-allocated ref is *read after* the init call
that clobbers ECX — the comment at :5927-5933 states the hazard and the code
still steps into it. (Class fast paths init inside `instanceOfClass` after the
moves, so this is interface/array + not-always-initialized + ref-in-ECX.)

Fix: pops at `trueLabel` before joining `endLabel` (checkcast), or restructure
to match the instanceof quad; move the ECX normalization (and the pushes) ahead
of the interface/array init call, or null-test then load the ref late.
Regression: oracle checkcast-success probe inside a loop (catches the ESP leak
via survival + value checks), plus an interface-target probe with the ref forced
into ECX; disassembly pin asserting the pops at cc_true.

### H6 — HIGH — `dup2_x1` form 1 / `dup2_x2` form 1 transpose the duplicated pair (silent miscompile; master threw loudly)
`IRGenerator.java:618-641` (dup2_x1 F1) and `:663-697` (dup2_x2 F1), ANCHOR-L2-078:

dup2_x1 form 1 must map `[..., v3, v2, v1]` → `[..., v2, v1, v3, v2, v1]`.
Tracing the five emitted `VariableRefAssignQuad`s (ctor is `(lhs, rhs)`,
`VariableRefAssignQuad.java:41-45`): the 4th and 5th copies cross-wire their
sources (`index` ↔ `index+1`), yielding `[..., v1, v2, v3, v2, v1]` — the bottom
two result slots swapped. dup2_x2-F1 has the identical transposition one slot
deeper. Verdict double-checked independently: hand simulation of the quad
sequence against JVMS §6.5 and by driving the current compiled `IRGenerator`
on the host.

All other dup forms trace correct. Reachability: javac-1.6 emits only the
form-2 variants for surveyed shapes; form 1 needs another compiler or
hand-built bytecode (repo precedent: `jsr/mkjsr.py`). On master these forms
threw `IllegalArgumentException` (`git show master:IRGenerator.java:553-576`);
the branch converted a loud failure into silent corruption.

Fix: swap the two RHS slots in the form-1 copy sequences. Regression: host
VM-level probes via the existing hand-built-class machinery.

### H7 — HIGH — Constant folding `IDIV`/`IREM` by a zero constant crashes compilation instead of trapping at runtime
`Constant.java:168-178` executes raw host `i1 / i2`; chain:
any use's `doPass2` → `Variable.simplify` → `BinaryQuad.propagate` (:366-374) →
`foldConstants` (:189-200) → `compute` (:237) → host `ArithmeticException`.
Machine-verified end-to-end on the current pipeline: method
`static int f() { int lz = 0; return 10 / lz; }` fails L2 compilation with
`ArithmeticException: / by zero at Constant.iDiv(...:171)`. The P5 keep-list
(L2-146) cannot help: the fold is pre-DCE and substitutes the def away.
LDIV/LREM are masked by the wide-const pin (`BinaryQuad.maybeKeepVariable`);
`MIN_VALUE % -1`-style overflow pairs are computed per Java semantics (no trap
on host) — only the **zero divisor** fires.

Trigger: zero divisor hidden behind a local so javac doesn't fold but copy
propagation does. Legal, real-world bytecode.

Fix: in the IDIV/IREM (and LDIV/LREM, for uniformity) fold paths, refuse the
fold when the divisor constant is zero (return `this`; keep the trapping quad
and let DCE keep-list handle it). Regression: host pipeline test expecting
successful compile + handler-visible trap on guest.

### M1 — MED — Three conditional-branch overloads emit no yieldpoint
`GenericX86CodeGenerator.java:4420-4424` (disp1, const), `:4434-4438`
(disp1, reg2), `:4440-4444` (reg1, const). All sibling overloads call
`yieldPoint(quad)` (:4334, :4341, :4387, :4395, :4404, :4412, :4426, :4446,
:4453). A loop whose exit test lands in one of these modes (spilled index vs
pooled bound = the disp1/reg2 shape) has **no safepoint on its back edge** → B52
thread-switch/GC starvation, a hang class, not a value bug.

### M2 — MED — Allocator's `isCallLike` omits quads whose slow paths call out
`X86Level2Compiler.java:445-461` (mirror-forcedSpills side) omits:
`CheckcastQuad` (classCastFailed + class-init call), `InstanceofAssignQuad`
(class-init on the interface/array pre-path, `GenericX86CodeGenerator:5947`
before the ECX push), `StaticRefAssignQuad`/`StaticRefStoreQuad` (class-init
call; only ECX is saved around it), `RefStoreQuad` (write-barrier call —
`ArrayStoreQuad` is listed, `RefStoreQuad` is not). Since `saveRegisters()` is
a no-op everywhere, a pooled value live across one of these is clobbered when
the slow path fires (first-touch init, GC barrier). Narrow but silent.

### M3 — MED — Float binary ops with a constant operand die at compile time (ClassCastException); the FREM arm under the cast is additionally wrong
The SCS overload casts `c2` to `IntConstant<T>` at entry (:2803), and SSC arms
inline-cast constants likewise (:2166, :3540+). A `FloatConstant` (extends
`Constant` directly, not `IntConstant`) therefore CCEs ⇒ "ERROR in compilation
of …" ⇒ contributes to census FAILED=169. *Underneath* that firewall the FREM
SCS arm has a stray `writeFSUB32` (:2926-2928 — subtracts op2 from the constant
before the remainder sequence) and lacks the FPREM C2-completion loop that the
SSS twin has (:4011 region). So the float-const support is both loud-broken
(now) and silent-broken (if the casts are ever widened to accept FloatConstant
as raw bits, which is presumably intended).

Actionable sub-task: attribute the whole census FAILED=169 bucket by exception
type (one-day census instrumentation) — the float-const CCE and the
CAS-spilled-offset cases below likely account for most of it, and what remains
is the real latent-bug list.

### M4 — MED/LOW — CAS with a spilled offset operand throws at compile time
`loadEffectiveAddress(EDX, addr, ofs)` refuses STACK offsets when dst is EDX
(`:4704-4706`); the CAS arm (`:4854`) always passes EDX. `attemptX(old,new,ofsVar)`
with a spilled offset → compile failure. Loud, but this is disabled-capability
noise that today hides inside the same census bucket as real bugs.

### M5 — LOW cluster (verified, latent)
- **`LiveRange.compareTo` is not a valid comparator** (`LiveRange.java:53-55`):
  `this.assignAddress` (post-L2-085 clamped to firstDef+1) vs
  `other.getVariable().getAssignAddress()` (raw, never clamped) ⇒ asymmetric for
  two loop-carried ranges. Misorders allocation (conservative, so low risk of
  wrong code — freeing is end-based) but violates the contract; JDK7+ TimSort
  throws IAE (host-side exposure only). L2-085 introduced the asymmetry.
- **`ConstantClassAssignQuad` stamps its lhs INT** (`:40`) though the value is a
  reference; `IRGenerator.visit_ldc` types the slot REFERENCE (:323-327). Masked
  today (32-bit int/ref home equivalence, no L2 GC stack maps); latent for any
  type-consuming pass (interacts with P13 `typePhiResults`). Same family:
  `aconst_null` via `ConstantRefAssignQuad` copies the NULL constant's INT type.
- **DCE keep-list still misses `getfield`/`getstatic` defs**
  (`IRControlFlowGraph.java:146-168`): `RefAssignQuad` (NPE on null receiver)
  and `StaticRefAssignQuad` (class init / ExceptionInInitializerError). Zero-use
  defs are killed at :170 — the P5 mechanism (L2-146) one class over. Trigger
  needs unused field loads (non-javac bytecode); fold into the P19 shared
  predicate work.
- **`PhiAssignQuad.equals` without `hashCode`** (`:117-123`): all current
  quad-keyed maps are IdentityHashMap (verified) — latent contract violation,
  same family as fixed P3.

---

## 3. Pending plan items P6–P19 — status verified against current tree

| Item | Verdict | Notes (current lines) |
|---|---|---|
| P6 IR `isCallLike` misses LDIV/LREM | **Still present** | `IRControlFlowGraph.java:1870-1878` (no `isThrowingBinary` call — helper exists unused at :196); mirror drift vs `X86Level2Compiler.java:454-459` persists. Feeds `isDefUnwrittenOnExceptionalEdge` (:1848-1868). |
| P7 deSSA primaries bypass usability | **Still present** | :1092-1098 — primaries claim `defBlock` with no `isUsableEdge`/handler-flow screening; only ambiguous path is screened. |
| P8 `foldConstants2` shared-lhs re-type | **Still present** | Unary live (`UnaryQuad.java:99-111`, callers :224/:245); Binary dormant (no callers). No boundary clones. |
| P9 `isUsableEdge` ignores always-executed defs | **Still present** | :1438-1454 — handler-flow branch never consults `isDefUnwrittenOnExceptionalEdge`. (F-cluster with P6/P7/P18 — fix as one unit, §5 Wave C.) |
| P10 `removeDefUseChains` lhs aliasing | **Still present** | :218-219 aliasing, no clone. |
| P11 fall-through/ret-resume edges never explicit | **Still present (staged)** | `isExplicitEdge`/`retargetEdge` :632-683; documented in `splitCriticalEdges` javadoc. |
| P12 `fixType` shared-slot mutation | **Still present** | `IRGenerator.java:492-513` (:504 mutates shared slot object). |
| P13 `typePhiResults` single-wide-source upgrade | **Still present** | :483-516 — wide on *any* wide source (:503-505). Interacts with M5's INT-stamped class-const lhs values. |
| P14 undefined-source drop in deSSA | **Still present** | :1087-1088 continue; floor kills phi at :1214-1216. |
| P15 loop classification full-edge | **Still present** | `routeCandidates` :1376-1386; note `taggedUsableEdge` (:1412-1421, added by L2-136 after the audit) reuses the same full-edge `blockReaches` — a second drift site. |
| P16 switch `retarget` stale `defaultAddress` | **Closed: document-only** | Emission follows block links (`:6182`, `:6196-6201`); stale ints unread. No hunk. |
| P17 RetQuad rename carve-out | **Done** | Verifier documents and skips; `testCompileJsr` pins. |
| P18 inter-block over-pop | **Still present (instrument-first)** | `popHandlerVersions` :1797-1837 still pops any `defBlock ∈ exPreds` subject only to the intra-block L2-139 guard. No instrumentation added yet. |
| P19 shared predicate + leftovers | **Partial** | handlerTops/handlerPres gone. Predicate still triplicated; `hasPhiFor` break-at-first-non-phi (:1937-1949) still saved only by the phi-prepend convention. |

## 4. Additional structural observations (mine, from the full deSSA read)

- **deSSA floor ignores tags** (`deconstructOnePhi` :1202-1231): when no copy was
  placed by primaries/ambiguous rounds, the floor takes `sources.get(0)` and
  places it in that source's *def block*, not on its tagged edge. Combined with
  P14's silent drop this is where handler-join phis can still lose an edge
  silently. Recommend the floor prefer the tagged predecessor of the first
  defined source and consult `isUsableEdge`, falling back to dead-phi (mark +
  verify) rather than a guess-copy.
- **Handler-entry idom heuristic** (`doComputeDominance` :358-366): a handler
  whose idom can't be computed is given *the idom of the try-start block*. DF
  and the rename walk then treat the handler as ordinary code dominated by the
  outer scope. The L2-125/127/129 machinery compensates at phi/routing level,
  but any future DF-consumer inherits the approximation. Watch-item; folds into
  P18's instrumentation.
- **Never-popped `ExceptionArgument`** (rename, :1736-1750, deliberate since
  L2-128): the exception version sits permanently on top of its slot stack for
  the handler subtree. Today this is benign *given JVM stack-map discipline*
  (post-handler join slots must be redefined on each path) — but it is exactly
  the leak class L2-129 fixed for other slots, minus the guard. Recommend a
  P17-style pinning test over a two-scope shape that reads the exception slot's
  index after the handler subtree, to turn "benign by argument" into "pinned".
- **Verified clean during this review** (bounding the search space): Cytron
  iterated-DF seeding incl. queuing of inserted phis; Cooper intersect;
  postOrder/DF/rename/pop discipline; phi-of-phi producer-first ordering;
  dead-phi pruning soundness; L2-140 I2B fixed in all four arms; L2-141 narrow
  array ECX handling both directions; L2-121/122 spill homes + char/short scale;
  L2-134 active-set re-sort; L2-116 CAS ECX restore; long-shift SHLD/SHRD
  sequences incl. count∈{0,32,>32}; FP compare NaN polarity (fcmpl/fcmpg);
  tableswitch emission; wide load/store/param/return half-layout consistency.

---

## 5. Why the hidden bugs hide — net assessment

The infrastructure audit (all host suites executed green during the review —
T0 18/18, T3 15/15, T1 30/31 with the known anomaly) found the net to be
**asymmetric**: strong where bugs were recently fixed, blind exactly where the
queue is open.

1. **Regression-net holes**: 12 fixed bugs leave no automated tripwire
   (L2-110, 112/113, 114, 116, 118/119, 120, 123, 134 + numbering gaps), 8 more
   are guest-or-manual only (121/122, 125, 127, 128-value, 135/136, 138, 139),
   and the L2-126 test pins a boundary *stricter than production*
   (`testNoRegisterSpansCall` uses `call < last`; production fix is
   `call <= last` at `X86Level2Compiler.java:~423` — a reversion passes the test).
2. **Harness/production divergence**: `L2PipelineTest.compileMethod` creates the
   codegen **after** optimize/deSSA (:180), production creates it **before**
   (ANCHOR-L2-119, `X86Level2Compiler.java:243-250`), and phi `doPass2` reads
   the global codegen instance — the host suite validates a pipeline variant
   production no longer runs, with order-dependent global state.
3. **Census is compile-only**: 11k methods prove "doesn't throw", never "emits
   the right value". L2-138 (synthetic edge block fall-through) compiled fine
   and laid out wrong code. The FAILED=169 bucket has never been attributed by
   failure type.
4. **Verifier not wired in**: `SSAVerifier` runs only from `L2PipelineTest`;
   it skips phi-source-def-reachability pre-deSSA (the L2-110/113 class),
   checks tag-set *equality* but not per-edge *source correctness* (the
   L2-127 swap class needs values, not sets), assumes mid-block all-or-nothing
   execution (post-deSSA), and currently tolerates the `finallyThrowsLong`
   post-deSSA violation whose probed inputs never execute the flagged block
   (so the oracle cannot resolve it either — the probe's try body can't throw;
   make `n` a divisor).
5. **Oracle weaknesses**: no same-VM L1-vs-L2 differential (each output is
   diffed against host, so classlib quirks mask compiler diffs); accepted diffs
   are not machine-pinned (a mutation inside an accepted row skims green);
   value grid omits float entirely, NaN/±0/Inf, narrow-type boundaries,
   LREM MIN%-1, negative/null array indices, exception-object reads,
   catch-in-loop; one-shot invocation (no re-seeding); `force|N` gating lets a
   partially-forced batch silently degrade rows to L1A (`forceall` exists,
   unwired); bisection probes are not referenced by any script.
6. **Compiled-but-never-executed tests**: `CompilerTest` (0 `@Test`),
   `L2Census`/`L2Dump` main-only, no meta-check that `@Test` classes are in
   `CoreTestSuite`.

---

## 6. Proposed methodology — from heroics to gates

Ordered so each phase multiplies the next; all pieces exist in-tree.

**Wave A — fix the confirmed silent corrupters (no CFG interaction, one commit each).**
H1 (SAR/SHR), H2 (LCMP RSC), H3 (putstatic64 const), H4 (F2L/D2I/D2L via
helpers), H6 (dup2 transposition), H7 (fold zero-divisor refusal), then the
M-cluster (M1 yieldpoints, M3 float-const casts + FREM arm, M5 comparator +
keep-list + stamps). Each with a red→green host probe + oracle row, per the
established P-queue discipline. H5 (checkcast restructure) is last in this wave
— it touches shared instance-of code.

**Wave B — make structure a compile-time gate (kills whole bug classes).**
1. Wire `SSAVerifier` (pre + post + widths) into `L2Census` as a default pass —
   turns the one-off 10.7k-method corpus walks (which caught P2/P4's offenders)
   into a permanent gate.
2. Promote the ANCHOR-L2-131 tag check from log-only counting to a census
   failure condition (the tags are the per-edge ground truth the routing
   heuristic should satisfy; census currently reads SSATAG 0/92 — make nonzero
   a gate kill).
3. Add three cheap structural lints as census passes: terminator-last per block;
   per-edge deSSA copy completeness (live phi source ⇒ copy effective on that
   edge, incl. fall-through and ret→resume — the P11 check); phi-source def
   reachability pre-deSSA (the L2-110/113 check).
4. Attribute census FAILED=169/OTHER=29 by exception class and pin the list.

**Wave C — the exceptional-edge cluster, as one unit.**
P19 shared throwing predicate first (kills the drift class), then P6 → P9 → P7 →
P18, gated by new probes that close the coverage holes named in §5: probes that
*read the caught exception object*, a *catch-inside-loop* probe, the plan's own
`divInTry`/`divAfterAdd`, and a `finallyThrowsLong` variant whose try body can
actually throw. These share one code site cluster
(`isCallLike`/`isDefUnwrittenOnExceptionalEdge`/`popHandlerVersions`/
`isUsableEdge`); landing them separately re-destabilizes the same functions.

**Wave D — value truth on the guest.**
1. Same-VM `compare.sh out-l1.txt out-l2.txt` (one line in the runner) + a
   machine-pinned accepted-diff whitelist file.
2. Complete the CASES value grid with the existing decode plumbing (floats;
   NaN/±0.0/Inf; byte/char/short boundaries; LREM MIN/−1; null and negative
   array indices; D2I/F2L/D2L conversions for H4; wide-const statics for H3;
   looped checkcast for H5; shift-count-in-ECX sweeps for H1).
3. Repeat-K invocation in `OracleDriver` (re-seeding sensitivity) and wire
   `forceall` into the scoreboard so forcedness is per-method proven.
4. Automate the mauve chunk cycle end-to-end (script the cold-boot loop like
   the gitignored `run_v5.sh` pattern; machine-pin known-cancels).

**Wave E — generative coverage.**
Fuzz the host pipeline: a small random method generator (the
`JsrProbeBuilder`/byte-emitter machinery already builds hand-made classes) →
compile with `L2TestVm` → SSAVerifier as structural oracle → value-differential
for survivors via the OracleDriver plumbing. This directly targets the
combination space (type × shape × handler placement) the fixed corpus can't
enumerate.

**Standing process rules** (extending what already works):
- Every fix: red→green host probe + census FAILED-list identity (or reviewed
  delta) + oracle row where the class is guest-visible. (As now.)
- Add the corpus-walk fire-proofs from P2/P4 as a permanent suite member.
- Meta-test: every class under `../../core/build/testclasses` containing `@Test` must
  be in `CoreTestSuite`.
- Fix `L2PipelineTest` to delegate to the production helpers
  (`constructAndOptimize`/`optimizeOnce`/`deSSAAndFixup`/`allocateRanges`) so
  the host net guards the pipeline production actually runs, and correct the
  `testNoRegisterSpansCall` boundary to `call <= last`.

---

## 7. Suggested immediate sequence

1. H1, H2, H3 (all three are ≤10-line emitter fixes; H1/H2 corrupt common code).
2. H7 + M5 keep-list (compiler-crash + silent DCE; shared predicate overlaps P19).
3. H4 (needs the emitF2L wiring decision — wrappers or direct helper calls).
4. H6 (4-line swap; add hand-built dup probes).
5. H5 (restructure checkcast true-path pops + ECX normalization order).
6. Wave B items 1–4 (bakes the win rate of Waves A/C into permanent gates).
7. Wave C cluster.
8. Waves D–E in parallel with normal bug work thereafter.

Probes to add regardless of wave: shift-RRR×ECX sweep; spilled-long vs wide
const compare with post-use; wide-const clinit; conversion battery
(3.7/−3.7/NaN/±Inf/2^k boundaries, int&long, both dest modes); looped successful
checkcast (ESP-leak survival + EBX liveness) incl. interface target with ref in
ECX; dup2_x1/dup2_x2 form-1 hand-built classes; zero-divisor-behind-local fold;
float-literal arithmetic (compile-success + value).

*Coverage note for this review: every file named above was read in full except
`PrimitiveTest.java` (probe sections read), `FPX86CodeGenerator.java`
(uninstantiated per ANCHOR-L2-050), and the legacy `IRTest`/`NativeTest`
harnesses. All HIGH findings were verified by at least two of: direct code read,
sibling-pattern sweep, host machine execution of the compiled pipeline.*
