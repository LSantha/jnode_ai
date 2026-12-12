# RESUME — 2026-09-27 00:30, start of the overnight session

Branch `L2-SpaceBunny`, **nothing pushed**. 20 unpushed commits on top of
`origin/L2-SpaceBunny`; the last four are from tonight.

## Where the tree stands (all green)

| Gate | Result |
|---|---|
| clean build (from zero classes) | 69s |
| T0 L2HostTest / T3 L2ModeMatrixTest / T1 L2PipelineTest | 18/18, 17/17, 37/37 |
| all-junit | 250 / 0 |
| census (SSA-verified, jars on the loader) | `OK=11603 SKIP=1511 SKIP_CLASSES=0 MAGIC=0 HANDLERS=524 FAIL_64=0` **FAILED=0** |
| L2 boot | panics ~10s in, EIP `0x18EC3B`, identical 3/3 boots (opt-in check now) |
| guest oracle | 172 rows, 1 divergence — proven a JNode-vs-host semantic difference |
| guest mauve v1–v5 (171 testlets, fresh boot per mode) | no new force-only regressions |

Run any of it with `tests/l2oracle/regress.sh` (see its header; the L2 boot
check is opt-in on purpose).

## Closed tonight (do not re-chase)

- **The 169 census FAILED methods were never compiler defects.** The census
  loader never saw `mmtk.jar`, `log4j`, `junit`, `jmock` (all in the repo).
  `L2Census` now takes jars; FAILED 169 → 0 and +206 methods genuinely
  compile. The baseline is retired; the gate is `FAILED == 0`.
- **classLiteral / `Class.getModifiers()` returning 1 instead of 0x411 is
  JNode classlib semantics, not L2** — the guest's L1A values are identical
  to its L2-forced values.
- **`Class.init` has no force-only failure** — isolated: noforce 14/1,
  force (`force=9`) 14/1. The list-run 7-vs-1 was cross-testlet state.
  By extension the whole mauve `Class`/`ClassLoader` cluster is state and
  host-semantics, not codegen.
- **L2-161/162** (the two P0s) are landed and guarded: the unbound-label
  census covers all 1402 classes, and the SSA verifier now runs over every
  corpus method, so the L2-162 class (a deSSA copy before its own source)
  is caught corpus-wide, not just by T1's synthetic suite.

## Open, in the order I will work it

1. **Boot blocker (report defect #14).** `$$ic` class-init barrier in
   `GenericX86CodeGenerator.writeInitializeClass` →
   `X86CompilerHelper.writeClassInitialize`: the emitted sequence is
   `mov edx,[edi+ENTRY]; test dword[edx+12],0x100` — the
   "already initialized?" test dereferences the holder, so a null holder
   faults (`mov eax,[eax]`, EAX=0) instead of reaching the init call. That
   is the `Integer.stringSize` panic. Plan: read the helper and the L1A
   reference for the correct order, null-test the holder first, route null
   into the init call. Guards: a synthetic emitter test in T3 (assert the
   pointer test precedes the deref) **plus** a whole-corpus census lint,
   then gates + a boot attempt (3 boots) before committing.
2. **Report #6** — synthetic critical-edge blocks appended at layout end →
   inverted live intervals → register aliasing at the join
   (`allocObject #PF CR2=8`). A naive fix was tried and reverted before:
   instrument the live intervals around the synthetic block first.
3. **Report #11** — my `handlerEntryTops` snapshot is skipped when the
   exception slot has no SSA stack → self-referential phi copy.
4. **Report #5** — the handler-entry phi is still unwritten on the
   exceptional dispatch for **non-self-edge** handlers (ordinary
   try/catch). L2-159 only covered the self-edge case; needs a real
   try/catch probe.
5. Queue behind those: H6 dup2 (hand-built bytecode infra), M2
   forcedSpills, M5, the P-queue.

## Working rules (learned the hard way tonight)

- One fresh boot per live batch; never stack workloads in a guest (that is
  what produced the phantom mauve regressions and a GC loop).
- Never run a host-phase `build` while live work is in flight: it passes
  `-Djnode.compiler=L2` and overwrites the ISO, so the next guest boots
  the panicking L2 image.
- `tests/l2oracle/mk-ox-iso.sh` must drop `bootimage.bin` first (same reason) and
  now touches only genuinely stale sources.
- Guards: `tests/l2oracle/gsh.sh` for every guest command (hard cap, stall
  kill, GC-loop classification, VM poweroff), `boot-wait.sh` probes for
  the shell and aborts on a panic.
- POSIX `sh` only: no `${@:3}`.
- Every fix: red-green, `FAILED == 0` census, gates green, commit
  locally, never push. Revert to the last green commit rather than leave
  the tree red; after two failed attempts on a blocker, document and move
  on.
