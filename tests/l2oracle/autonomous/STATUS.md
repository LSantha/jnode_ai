# Autonomous L2/L2 shadow validation — current status

**Updated:** 2026-12-17

## Implemented and verified

- Standalone `run_suite.sh` and bounded `run_shards.sh`; legacy `regress.sh`
  and CI defaults are unchanged.
- Generated lists: 165 legacy, **593 PR**, 685 full, and 29 legacy exceptions.
- Pure-L2 artifact attestation, unique VM names, per-shard manifests, FAT/JUnit
  result collection, and green/reviewed-outcome comparison.
- Fifteen Python unit tests pass (`python3 -m unittest discover -s
  tests/l2oracle/autonomous/tests -v`).
- Five-class pure-L2/L2 proof: zero failures/errors on VirtualBox and QEMU TCG.
- Unattested images are rejected before boot.

## Fixes exposed by the expanded validation

- **ANCHOR-L2-258:** nested-loop tagged phi resets and spilled integer
  constants. The original BigInteger and SimpleDateFormat candidates match L1A;
  the complete 165-testlet legacy comparison is PASS (136 green + 29 reviewed).
- **TOPS call arguments:** VM-generated serialization constructors no longer
  fail when a value is already on the machine stack. A dedicated emitter test
  guards the shape.
- **Normalizer boot statics:** `AbstractBootImageBuilder` no longer copies the
  inconsistent host `NormalizerImpl.isDataLoaded=true` snapshot. Target
  `<clinit>` rebuilds the complete normalizer state from `unorm.icu`. The
  isolated `URI.ToASCIIStringTest` changed from one exception to green; both
  RuleBasedCollator representatives are green too.
- **ANCHOR-L2-259:** constant branch folding now requires one live definition
  at every link of an integer/reference constant chain. A deSSA phi target has
  multiple predecessor definitions and must not be evaluated from only its
  last one. `JulianCalendar.getFixedDate(1400,3,1)` is again 511043 and
  `GregorianCalendar.first` is fully green. The structural guard fails with a
  pre-fix class overlay (5 branches expected, 4 remain) and passes fixed.

## Current green evidence

- `regress.sh host --label 259final`: build, anchors, T0/T3/T1, all JUnit
  (462 tests), census `FAILED=0`, lints 0, P15 0/0.
- Force oracle: 944 rows, `force|136`, complete `done`, valid force/repeat
  proofs, retired differences only.
- AOT oracle: 278 rows, `force|-1`, `mode|aot`, `aotproof|ok`, retired
  differences only, zero boot-log exceptions. The three new merged-date values
  are correct on host, forced L2 and AOT L2.
- Two independent pure-L2/L2 TCG boot+GC runs: four GC rounds each, zero
  exceptions.
- **Official autonomous PR gate: PASS — 12 shards, 593 requested, 593 results,
  zero failed shards**, including every reviewed legacy exception.
- Default Mauve smoke after the infrastructure changes: six testcases, zero
  failures/errors.
- CompilerEval: only the new regression fixture changes (one correctly
  preserved conditional branch); no production method changes.

## Reviewed PR-only exclusion

`Logger.PR35974` is excluded only from the PR list. It intentionally adds
duplicate handlers for 30 seconds and times out identically on L1A and L2,
including a 4 GiB run; a direct `currentTimeMillis`/sleep/busy-wait probe is
correct. This is pre-existing resource stress, not an L2 divergence. The user
approved the explicit exclusion. It remains in the full investigation list,
and `tests/mauve/fast.txt` is unchanged. See `exclusions.tsv`.

## Remaining work

- An autonomous FAT-backed AOT probe shard is **not** claimed. The serial AOT
  oracle above is green, but several autonomous driver/shutdown variants were
  withdrawn after failing to produce a result; no unfinished probe runner is
  left in the tree.
- Add the optional CI matrix only after the autonomous probe question is
  resolved.

The legacy validation path remains available intact. No baseline update is
automatic; the 29 legacy exceptions and the single PR-only exclusion are
explicit, reviewed records.
