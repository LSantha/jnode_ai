# L2 Compiler — Status, Gaps, and Optimization Roadmap

**Date:** 2026-12-13; updated 2026-12-14 (branch: `master`, post L2-SpaceBunny merge)
**Author:** Kimi K3.1 Pro (nvidia/moonshotai/kimi-k3.1-pro)
**Scope:** the x86 32-bit L2 (SSA) compiler backend — where it is today, what is
inconsistent or incomplete, which optimizations exist and how complete they are,
and what to do next to reach L2's architectural performance goals.

---

## 1. Executive summary

L2 has crossed the correctness threshold: it is merged on `master`, the host
gate is green (458 JUnit tests, census `FAILED=0`), and a **pure L2/L2 boot is
validated on every push** by the new `boot32-L2` CI job (L2 compiles the entire
bootimage *and* the runtime JIT — no L1A anywhere). Mauve v1–v5 results are
**identical to the L1A baseline** in both noforce and force modes, and the
execution oracle (force + AOT) matches the host reference with only the
documented retired-set divergences.

**Performance is the open problem, and it is now the right problem to have.**
On a real-world corpus (695 methods from `java.lang.String`, `StringBuilder`,
`ArrayList`, `HashMap`, `Arrays`, `Integer`, `Long`, `Double`,
`sun.misc.FloatingDecimal`, `PrimitiveTest`), L2 currently costs:

| Metric | L1A | L2 | Ratio |
|---|---:|---:|---:|
| Instructions (quality) | 38,846 | 46,222 | **1.19×** |
| Code bytes | 218,944 | 271,512 | **1.24×** |
| Memory references | 19,015 | 28,093 | **1.48×** |
| Spill push+pop | 6,541 | 10,782 | **1.65×** |
| Stores | 4,483 | 11,300 | **2.52×** |
| JIT compile time (1 pass) | 249 ms | 479 ms | **1.92×** |

On the small optimization-friendly corpus (`ArithOpt`, `Sieve`, `PrimitiveTest`,
190 methods) L2 **already wins**: −17% instructions, −3% bytes, −15% memory
references. So the SSA architecture is delivering real optimization value; the
loss on real code is dominated by **data movement** — spill stores, deSSA
phi-copies, and call traffic — not by worse instruction selection (control flow
is within ~9%, arithmetic within ~3%).

The rest of this report is about turning that one weakness into the roadmap:
close the data-movement gap and L2's structural advantages (SSA-based
optimization) start to show up on real code, not just on benchmarks crafted for it.

---

## 2. Where we are (validated state)

| Area | State |
|---|---|
| Merge | L2-SpaceBunny merged into `master`; branch deleted. All L2 work is on master. |
| Host gate | `regress.sh host` green: build/anchors/t0/t3/t1/alljunit/census. **458 tests / 0 failures / 0 errors**, census `FAILED=0`, all lints 0. |
| CI | `build`, `test`, `boot32`, `boot64`, `mauve32` green; **`boot32-L2` green** (added this week: pure L2/L2 ISO build + QEMU boot + failure scan). |
| Pure L2/L2 boot | Boots to a working shell and halts cleanly with no `CompileError`/panic. CD mounts (`ANCHOR-L2-253` fixed). |
| Oracle | Force and AOT runs match the host JDK reference except the documented retired-set rows (`div_iii\|-2147483648,-1` → `EX:ArithmeticException`, `classLiteral_i\|4/|5` = 1). |
| Mauve | v1–v5 noforce + force: every testlet's result rows **identical to L1A** (except a code address inside a pre-existing `SimpleDateFormat.regress` divide-by-zero message). The `Double.parseDouble` hang is fixed (`ANCHOR-L2-254`). |
| Guards | Every L2 fix has a red-proofed regression guard (per `tests/l2oracle/AGENTS.md`). 171 `ANCHOR-L2-XXX` entries are indexed in `tests/l2oracle/ANCHORS.md`. |
| Documentation | Methodology is fully tracked: `tests/l2oracle/{docs,tools,conf-x86*,baselines}`, `ANCHORS.md` + generator, environment-neutral harness with optional gitignored `env.sh`. |

So: **correctness is no longer the blocker.** L2 is a viable compiler for the
whole classlib on 32-bit, and the remaining work is performance and completeness.

---

## 3. Measured performance (fresh, 2026-12-13)

Measurements were taken with `tests/l2oracle/CompilerEval` (same harness used by
the earlier reviews) on the current master tree.

### 3.1 Real-world corpus (695 methods)

`java.lang.String`, `java.lang.StringBuilder`, `java.util.ArrayList`,
`java.util.HashMap`, `java.util.Arrays`, `java.lang.Integer`, `java.lang.Long`,
`java.lang.Double`, `sun.misc.FloatingDecimal`, `org.jnode.vm.compiler.ir.PrimitiveTest`.

| Metric | L1A | L2 | Δ |
|---|---:|---:|---:|
| quality_instrs | 38,846 | 46,222 | +19% |
| code_bytes | 218,944 | 271,512 | +24% |
| mem_refs | 19,015 | 28,093 | +48% |
| loads | 13,912 | 16,089 | +16% |
| stores | 4,483 | 11,300 | **+152%** |
| pushes | 5,911 | 7,920 | +34% |
| pops | 630 | 2,862 | **+354%** |
| calls | 2,749 | 2,590 | −6% |
| jumps | 3,031 | 2,875 | −5% |
| cond_jumps | 4,130 | 4,506 | +9% |
| compile time (1 pass) | 249 ms | 479 ms | +92% |

### 3.2 Optimization-friendly corpus (190 methods)

`ArithOpt`, `Sieve`, `PrimitiveTest`.

| Metric | L1A | L2 | Δ |
|---|---:|---:|---:|
| quality_instrs | 4,960 | 4,113 | **−17%** |
| code_bytes | 51,640 | 50,096 | −3% |
| mem_refs | 2,435 | 2,076 | −15% |
| calls | 468 | 386 | −18% |

### 3.3 Historical trajectory (for context)

| Point in time | Instructions (L2/L1A) | Spills | Bytes | Memrefs |
|---|---|---|---|---|
| 2026-10-06 (baseline `ceval-20`) | 1.42× | 2.40× | 1.35× | 1.42× |
| After ANCHOR-L2-235 (call-preserve removal) | 1.21× | 1.41× | 1.31× | 1.42× |
| **2026-12-13 (this measurement)** | **1.19×** | **1.65×** | **1.24×** | **1.48×** |

**Reading:** instruction count is improving steadily (1.42 → 1.21 → 1.19), code
bytes are improving (1.35 → 1.31 → 1.24), but **memory references and spill
traffic are not improving** (memrefs 1.42 → 1.42 → 1.48; spills 2.40 → 1.41 →
1.65). The `ANCHOR-L2-235` call-preserve removal paid off; the next big bucket
is *stack data movement*, not calls.

### 3.4 What the numbers actually say

- The remaining loss is **not** "L2 generates worse instructions". Control flow
  is within ~9%, arithmetic within ~3%, and on the benchmark corpus L2 wins
  outright. The loss is **spill stores, phi-copies, and reload traffic** —
  i.e. register allocation and deSSA lowering, not instruction selection.
- The `+92%` compile-time delta is a separate, addressable problem: L2 runs a
  full SSA + range-analysis + linear-scan pipeline per method (the expensive
  `IRRangeAnalysis.buildInState` shows up in guest KDB stacks during long
  compiles). Boot-time JIT cost is user-visible (L2/L2 boot is minutes under TCG).

### 3.5 S2 cross-block coalescing ablation (2026-12-14)

Same-artifact off/on ablation of ANCHOR-L2-257 (`jnode.l2.coalesce=false` vs
`true`), using the §3.1 class set. The current classlib/test corpus discovers
702 methods rather than the 695 in the historical table above, so these numbers
must be compared with their own coalescing-off column, not mixed into §3.1.
Generated-code metrics are identical across repeated runs.

| Metric | S2 off | S2 on | Delta | L2/L1A (S2 on) |
|---|---:|---:|---:|---:|
| quality_instrs | 45,364 | 45,212 | **−152 (−0.335%)** | 1.188× |
| code_bytes | 273,568 | 273,056 | **−512 (−0.187%)** | 1.236× |
| mem_refs | 28,198 | 28,095 | **−103 (−0.365%)** | 1.469× |
| stores | 11,330 | 11,235 | **−95 (−0.838%)** | 2.493× |
| pushes | 7,960 | 7,930 | −30 | 1.336× |
| pops | 2,881 | 2,851 | −30 | 4.518× |
| cond_jumps | 4,520 | 4,520 | 0 | 1.090× |

The §3.2 small corpus improves by 8 instructions, 32 bytes, 8 memory
references, and 8 stores; L2 remains ahead of L1A there (0.828× instructions,
0.971× bytes, 0.853× memory references). JIT timing is retained as a secondary
metric: separate-process medians are noisy, but the indexed implementation
avoids the original candidate-per-CFG rescanning and has a no-copy early exit.
Generated-code quality is the acceptance priority for this stage.

---

## 4. What is implemented, and how complete it is

### 4.1 Optimizations that exist today

| Optimization | Where | Completeness |
|---|---|---|
| Constant folding + copy/constant propagation (`doPass2`) | `BinaryQuad.foldConstants`, `VariableRefAssignQuad.propagate`, `PhiAssignQuad.doPass2` | Works for fully-constant quads and copy chains. ANCHOR-L2-255 adds the first SCCP-lite slice: constant conditional-branch folding plus an unreachable-block sweep. Full sparse conditional propagation remains open. |
| Use-count DCE | `IRControlFlowGraph.removeUnusedVars` | Iterative, conservative (keeps all calls/news). ANCHOR-L2-255 supplies the separate unreachable-block sweep. |
| Copy coalescing | `removeDefUseChains`, `coalesceCrossBlockCopies` | Same-block single-use collapse, plus conservative cross-block renaming (ANCHOR-L2-257): single source/destination defs, source and use dominance, no handlers or subroutines. General interference-based coalescing remains open. |
| deSSA phi lowering | `deconstrucSSA` + `splitCriticalEdges` + `fixupAddresses` | Works, heavily guarded (B1/B2/B3 anchors). Produces the phi-copy traffic that dominates memrefs. |
| Range analysis / bounds-check elision | `IRRangeAnalysis.markElidableGuards` | Implemented and sound, incl. the dynamic-length fix (E8, ANCHOR-L2-226/E8 landed 2026-10-29). Elides the `arr.length` bound shape and constant lengths; does not yet do induction-variable range proofs. |
| Spill tuning | `forcedSpills` rules (a)(b)(c)(d), `ANCHOR-L2-235` call-preserve removal, `jnode.l2.arrayforce` switch (OPT-14 rule d) | Partial. Call-preserve traffic removed; array-operand spans still force-homed by default because rule-(d)-off was not boot-green until the array-store clobber was fixed (`ANCHOR-L2-252`). Live-range splitting and true callee-saved usage are **not** done. |
| ECX/scratch discipline | `writeShiftCountInCL`, `isRegisterFreeAt` | Correct after L2-165/254. Some brackets are elided when ECX is free; many remain unconditional. |
| Wide values (long/double) | high-base spill convention (ANCHOR-L2-082), `writeLongShift`, MathSupport.ldiv/lrem | Complete for 32-bit, incl. the LDIV/LREM real-call fix (253). |
| Guard infrastructure | `SSAVerifier`, census lints (25+), `L2PipelineTest`/`L2ModeMatrixTest`/`L2HostTest` | Strong; every fix has a red-proofed guard. This is L2's main asset going forward. |

### 4.2 Proposed optimizations not yet implemented (from the deep-dive roadmap)

| OPT | Idea | Status |
|---|---|---|
| OPT-01 | SCCP-lite (sparse conditional constant propagation + branch folding + unreachable sweep) | First slice implemented (ANCHOR-L2-255): constant branch folding + unreachable sweep. Full SCCP remains open. |
| OPT-02 | GVN (redundant expression elimination) | Not started. Directly attacks redundant arithmetic on real code (`terniary22`-style). |
| OPT-03 | Pruned SSA | Refuted as specified (§10B.6); merged into OPT-11 liveness work. |
| OPT-04 | Copy coalescing (cross-block) | Conservative single-def/dominance slice implemented (ANCHOR-L2-257); measured in §3.5. Full interference-based coalescing remains open. |
| OPT-05 | Branch & comparison optimization | Not started. |
| OPT-06 | Switch lowering (density + binary search) | Not started. |
| OPT-07 | **Peephole + addressing-mode selection** | Not started. **Highest leverage for the spill/move bucket.** |
| OPT-08 | LICM, strength reduction, induction variables | Not started. |
| OPT-09 | Method inlining | Not started. Biggest long-term unlock. |
| OPT-10 | Critical-edge splitting + swap-safe phi lowering | Partially exists (`splitCriticalEdges` is in and guarded); swap-safe lowering not done. |
| OPT-11 | Liveness fixpoint + interference graph | Not started. Required for coalescing and better allocation. |
| OPT-12 | Trace/block layout (fall-through maximization) | Not started. Cheap jump reduction. |
| OPT-13 | SSE scalar FP (XMM) instead of x87 | Not started. Simplifies and speeds all FP code. |
| OPT-14 | Allocator tuning (splitting, callee-saved) | Partially done (rule d relaxation + 235); splitting/callee-saved not done. |

---

## 5. Inconsistencies, gaps, and open issues

### 5.1 Performance (E1 — the main open structural issue)

- `OPEN-BUGS.md` **E1**: L2 images are larger than L1A everywhere. The
  register-pool-widening hypothesis was **refuted by ablation** (3→6 registers
  moved instructions by only 0.02%); the ABI ceiling is 5 registers anyway
  (`STATICS32 = EDI`). The measured lever so far was call-preserve traffic
  (ANCHOR-L2-235). Residual buckets: **stack stores, deSSA phi-copies, call
  traffic**. This is exactly what §3.1 measures today, so it is the correct
  target for the next round of work.

### 5.2 64-bit L2 (E2)

`writeInitializeClass` throws, interface dispatch is commented out: L2 is
**32-bit only** by design. The `boot64` CI job uses L1A for the 64-bit image.
If 64-bit L2 is ever a goal, it is a separate workstream (calling convention,
wide-value model, statics layout), not a small fix. Recommend treating it as
out of scope for the performance roadmap.

### 5.3 AOT `<clinit>` ordering and statics (F5, F6)

- **F5 (OPEN):** `doInitialize` never runs on the early AOT path (invariant 15);
  only runtime-forced `<clinit>` runs. This is a real correctness/perf gap for
  the AOT bootimage (the image carries code whose statics are not seeded).
- **F6 (OPEN, hypothesis):** `AbstractBootImageBuilder.copyStaticFields` skips
  every `java.*` class, so `java.*` static values may never be seeded into the
  image while their AOT `<clinit>`s run on whichever boot thread gets there
  first. Two competing theories were disproved by measurement; the hypothesis
  itself is unconfirmed and needs an AOT-path print. Related: F1
  (`Integer.sizeTable` null at boot) is closed by the boot campaign, but the
  underlying "slot null after the barrier" question was never answered and is
  explicitly **not** claimed solved.

These are the highest-**correctness-risk** remaining items because they affect
the AOT image the L2/L2 CI boot relies on.

### 5.4 Tests-entry boot exception spectrum (F7, unguarded)

On the tests entry (`tests.jgz`, entry 4), L2 boots show a spectrum of
plugin-start exceptions (IAE/NPE/NNF) that L1A never shows (L1A is NNF-only).
The NPE at `VmType.fromClass` ← `DefaultNameSpace.lookup` ←
`Log4jConfigurePlugin.startPlugin` during `SecurityPlugin.<init>` is **not
root-caused** (EIP `0x3BBC06` never mapped to a symbol). The `full.jgz` entry
is clean (141/141 boots). Today no gate scores tests-entry serial logs, so this
is an **unguarded L2-attributable failure mode**. It is the most important
correctness gap after F5/F6, and it is exactly the entry the mauve legs use.

### 5.5 Pre-existing, not-L2-attributable issues (do not chase as L2 bugs)

- `SimpleDateFormat.regress` divide-by-zero: reproduces identically on L1A
  (pass=5|fail=4). JNode issue, not L2.
- `Class`/reflection modifiers and `Class.forName("int")` failures: identical on
  L1A. JNode VM/classlib semantics, not L2.
- Desktop NPE (#923): under investigation since before the merge; not shown to
  be L2-related.
- `mauve` C1 (`Integer.parseInt("+10")`): fixed upstream in classlib
  2026.12.12_02 (now merged), not an L2 issue.

### 5.6 Toolchain/coverage limitations (not miscompiles)

- `L2Census` `SKIP` = abstract/native/no-code (not a compiler failure);
  `SKIP_CLASSES`/`SKIP_ENV` = harness/classpath issues (log4j/mmtk/JDWP/junit),
  `MAGIC` = vmmagic-only methods deferred. These are **not** coverage gaps in
  the sense of "L2 cannot compile X" — the pure L2/L2 image boots and runs the
  full classlib.
- `invokedynamic` is rejected by `IRGenerator` (correctly — there is no
  backend for it). Java 7 classlib is fine; **Java 9+ string-concat would need
  it** (`-XDstringConcat=inline` is used on the host for that reason). A future
  classlib/JDK bump will force this issue.
- GUI census deadlocks the host loader (harness issue, out of scope).
- 64-bit `FAIL_64=0` everywhere today, so 32-bit is the only supported target.

---

## 6. Architectural invariants to preserve

These are the hard-won invariants that every future optimization must respect.
Violating any of them has already caused a boot failure once.

1. **Trap-only classification:** `IRControlFlowGraph.isTrapOnly` is true **only**
   for `IDIV`/`IREM` (real hardware traps). `LDIV`/`LREM` are *real calls* to
   `MathSupport.ldiv/lrem` and must take the call path for spilling (253).
2. **Call-like classification:** `isCallLike` (conservative, for DCE and
   always-executed reasoning) vs `isRealCall` (used by `forcedSpills` when
   `jnode.l2.trapreg` is on). Any new quad that emits a `CALL` — including
   barriers and `ConstantClassAssignQuad` — must be in the call-like set (164).
3. **No callee-saved registers:** the x86 frame preserves nothing across Java
   calls, so a value may only survive a call if `forcedSpills` stack-homed it.
   `REGSPANSCALL` census lint audits this (235). Any optimization that keeps a
   value in a register across a call must prove the call is not call-like.
4. **forcedSpills rules (a)(b)(c)(d):** entry-block last uses, exception-handler
   spans, call spans (inclusive high side, `MethodArgument` skip), and array-quad
   operands (rule d, `jnode.l2.arrayforce`). Rule-(d)-off was not boot-green
   until the array-store temp collision was fixed (252) — relaxations must be
   re-proven with the full guest gate, not just the host gate.
5. **Wide-value spill convention:** high base (the location's displacement is
   the MSB; the LSB lives at `disp − SLOTSIZE`), and wide values always spill
   (never register-homed) (075/082).
6. **ECX discipline:** ECX is a pooled, live register *and* the x86 shift-count
   register. Any shift whose destination is ECX must park the value and shift in
   the scratch register (`writeShiftCountInCL`), and ECX brackets may only be
   elided when `isRegisterFreeAt` proves ECX dead at that point (141/165/239/254).
7. **Null-trap model:** constant-null field/array accesses must still fault
   (~0), with the destination written the same way as the normal path
   (181/186/225). Never "optimize away" a null check.
8. **Bounds-check elision is sound, never over-eager:** elide only when the
   range proof holds (E8's dynamic-length rule and the phi "all sources carry a
   length" rule). A missed elision is fine; a wrong elision is a memory-safety bug.
9. **Every fix ships a red-proofed guard** (per `AGENTS.md`): a census lint, an
   SSA/deSSA structural check, or an emitter/pipeline test that **fails when the
   fix is reverted**. This is the single most important process invariant for
   the performance work below.

---

## 7. Optimization roadmap

Ordered by leverage on the *measured* overhead (§3), not by the age of the idea.
Effort ratings reuse the deep-dive's scale (XS <0.5d, S 0.5–1.5d, M 2–5d, L 1–3wk).

### 7.1 Short term (highest ROI, days not weeks)

| # | Action | Why (measured bucket) | Effort |
|---|---|---|---|
| S1 | **Peephole pass over emitted quads** (OPT-07): kill redundant `mov reg,[home]` reloads, duplicate stores to the same home, `push/pop` pairs around a quad that never needed a scratch, and use 2-address forms + `lea` for address arithmetic instead of move+add. | Spills (1.65×), stores (2.52×), memrefs (1.48×) — this is the single biggest bucket and is purely mechanical. | M |
| S2 | **deSSA phi-copy coalescing (OPT-04): DONE, conservative slice (ANCHOR-L2-257).** Single-def source/destination plus source/use dominance; handlers and subroutines excluded. | §3.5: −152 instructions, −103 memory references, −95 stores on the real corpus. General interference-based coalescing still needs OPT-11. | M |
| S3 | **Spill-store elimination (dirty-bit tracking):** remember that a value is already in its stack home; do not re-store on every def, and do not reload a home that has not been clobbered since the last load. | Stores are **2.52×** L1A. Most are redundant re-stores of an already-homed value. | S–M |
| S4 | **Call-argument traffic reduction:** stop staging arguments through scratch registers and remove the extra push/pop around calls where the target register is already correct; remove the remaining unconditional ECX brackets when `isRegisterFreeAt` is false-positive-free. | Calls are only −6% today, but call-adjacent moves are part of the store/pushpop overhead. | S |
| S5 | **Compile-time tiering: DONE, first cold threshold (ANCHOR-L2-256).** Methods below `jnode.l2.coldfast.bytes` (default 64) skip `IRRangeAnalysis`; larger methods keep it. | Reduces per-method analysis cost on tiny methods. Invocation-count tiering and skipping additional passes remain open. | M |
| S6 | **Branch folding (SCCP-lite, OPT-01): DONE, first slice (ANCHOR-L2-255).** Fold constant conditional branches and sweep unreachable blocks before dense quad renumbering. | Removes unreachable regions and multiplies DCE. Full sparse conditional propagation through phis remains open. | M |

### 7.2 Mid term (weeks)

| # | Action | Why |
|---|---|---|
| M1 | **GVN-lite (OPT-02):** dominance-based value numbering for binary/unary quads with commutativity normalization and a barrier at calls/monitors/volatile loads. | Directly removes redundant arithmetic on real code (`terniary22`-style repeated sums). M |
| M2 | **Liveness fixpoint + interference (OPT-11):** proper live-in/out sets and an interference query, used to generalize S2 beyond the conservative single-def slice and to improve allocation. | Prerequisite for general coalescing, live-range splitting, and pruned SSA (OPT-03). L |
| M3 | **Live-range splitting + better home reuse (OPT-14 continued):** split ranges at calls/loops instead of forcing whole-range stack homes; reuse a home only when the split makes it legal. | Cuts forcedSpills-driven stores further without breaking the call invariants. M–L |
| M4 | **Block layout / fall-through maximization (OPT-12):** order blocks to make the common successor the fall-through, removing unconditional jumps and some conditional-jump polarity flips. | cond_jumps are +9%; jumps are already −5%, so this is a small but cheap win. S–M |
| M5 | **Switch lowering (OPT-06):** density check + binary search for sparse switches; table for dense ones. | Only helps switch-heavy code; do after S1–S6. M |
| M6 | **Induction-variable range proofs (extend `IRRangeAnalysis`):** prove `i++`/`i+=k` ranges through loops so more bounds checks elide (array loops, `String`/`StringBuilder` code). | Builds on the existing range analysis; real-world array/char loops benefit. M–L |

### 7.3 Long term (structural)

| # | Action | Why |
|---|---|---|
| L1 | **SSE scalar FP (OPT-13):** XMM registers for float/double instead of the x87 stack. Removes the whole class of x87 stack-discipline bugs and the `fp_spills` traffic, and is faster on every FP method (`FloatingDecimal`, mauve `Double`/`Float` tests). | L |
| L2 | **Method inlining (OPT-09):** inline small methods at IR level (or pre-IR). Biggest single unlock for real-world speed — it is what makes SSA optimizations pay off across call boundaries. Needs call/exception semantics preserved (safepoints, monitor state). | L–XL |
| L3 | **LICM + strength reduction + induction variables (OPT-08):** hoist invariants, turn multiplies into adds/shifts, and fold loop bounds. | M–L (depends on M1/M2). |
| L4 | **Pruned SSA (OPT-03, folded into OPT-11):** place phis only for live variables to cut phi-copies at the source rather than coalescing them later. | M (after OPT-11). |
| L5 | **Profile-guided tiering:** use invocation counts to pick the cold/hot path from S5, and eventually to guide inlining (L2) and layout (M4). | M–L. |
| L6 | **64-bit L2 (E2):** a separate workstream (calling convention, wide model, statics). Only if 64-bit becomes a project goal. | XL. |

---

## 8. Measurement methodology (required, not optional)

Every performance change must be measured the same way the correctness changes
were guarded. Concretely:

1. **CompilerEval on a fixed corpus.** Keep the §3.1 real-world corpus (the 10
   classes above) and the §3.2 small corpus as the standing scoreboard. Report
   `quality_instrs`, `code_bytes`, `mem_refs`, `stores`, `pushes`, `pops`,
   `cond_jumps`, and compile time, as ratios L2/L1A. No lever lands without a
   ratio table in its commit message.
2. **Guest micro-benchmarks.** `MiniSieve` (init/load/store rep counts and the
   sum checksum) and `MiniRun` on the pure L2/L2 guest *and* the L1A baseline
   guest. These catch "the metric improved but the machine got slower" effects
   that host-side counts miss (branch layout, cache behavior).
3. **Correctness gates stay green.** `regress.sh host` (458 tests, census
   `FAILED=0`), oracle force + AOT (retired-set only), mauve v1–v5 identical to
   L1A, and the `boot32-L2` CI job. A performance change that trades a guard for
   speed is not accepted — the OPT-14 rule-(d) episode is the standing lesson:
   a relaxation that looked free corrupted the boot until the array-store
   clobber was found and fixed.
4. **Track compile time separately from code quality.** A lever that makes code
   smaller but doubles JIT time is a *regression* for L2's main user-visible
   weakness (boot time, first-use latency), not a win.

---

## 9. Low-hanging fruit (concrete first actions)

S6 (ANCHOR-L2-255), S5 (ANCHOR-L2-256), and the conservative S2 slice
(ANCHOR-L2-257) are now implemented and measured. The next generated-code
actions, in order, are:

1. **S3 — stop re-storing already-homed values.** Add a per-variable "home is
   current" flag in the emitter: a def into a stack home that is already current
   emits nothing, and a load of a still-current home is skipped. Expected to cut
   the largest single term (stores 2.52×). Guard: emitter test asserting the
   redundant store is gone, plus the full host gate and a guest MiniSieve number.
2. **S1 — peephole for push/pop and reload pairs.** A small pass over the emitted
   stream that removes `push X; pop Y` when Y is the destination, `mov r,[home]`
   when `r` already holds that value, and duplicate `mov` chains. Mechanical,
   big instruction-count win, and it makes L2 code *look* like L1A code instead
   of spill soup.
3. **S4 — reduce call-adjacent traffic.** Remove scratch staging and avoidable
   ECX brackets only where the existing register-freedom proof is exact.

Do **not** start with inlining, SSE FP, or 64-bit: they are the largest wins on
paper but the least measurable per unit of effort, and they are where a
correctness slip is most likely. S1–S4 turn L2's biggest measured weakness
(data movement) into a strength, and they are exactly the kind of work the
existing guard infrastructure can protect.

---

## 10. Bottom line

L2 is **correct and validated on 32-bit**, with a real CI boot test and mauve
parity. It is **not yet faster than L1A on real code** (+19% instructions, +24%
bytes, +48% memrefs, +92% compile time), but the loss is concentrated in spill
stores, deSSA phi-copies, and JIT cost — all fixable, all measurable. The SSA
architecture is already proving its value on suitable code (−17% instructions on
the benchmark corpus). The fastest path to L2's performance goals is:

**stop moving data (S1–S4), make JIT cheaper (S5), then let SSA do what it is
for (S6 → M1/M2 → L1–L3).**

---

### Sources

- Fresh measurements: `tests/l2oracle/CompilerEval` runs on 2026-12-13
  (`/tmp/ceval-real`, `/tmp/ceval-fresh`).
- `tests/l2oracle/docs/L2_COMPILER_DEEP_DIVE.md` (pipeline, OPT-01…OPT-14
  roadmap and effort estimates), `tests/l2oracle/OPEN-BUGS.md` (E1/E2/F5/F6/F7),
  `tests/l2oracle/ANCHORS.md` (171 anchors), `tests/l2oracle/AGENTS.md`
  (guard requirements), `tests/l2oracle/docs/PROGRESS.md` (validation log).
- Guest evidence: pure L2/L2 boot + `boot32-L2` CI run 49107441599, oracle
  force/AOT, mauve v1–v5 vs the L1A baseline, `MiniSieve`/`MiniRun` outputs.
