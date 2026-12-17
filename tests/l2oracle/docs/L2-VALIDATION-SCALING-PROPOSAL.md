# Scaling L2 Validation with Pure L2/L2 Autonomous Suites

**Date:** 2026-12-15
**Status:** investigation and proposal; no validation phase is retired by this document.
The additive implementation has started in `tests/l2oracle/autonomous/`; see its
`README.md` and `STATUS.md` for current evidence and blockers.

## 1. Recommendation

Make a **pure L2/L2 test image plus autonomous, file-based test shards** the
primary guest validation model. Build that image once, run each test shard in
its own VM, write results directly to a per-shard FAT image, and publish JUnit
XML and a machine-readable manifest. Use L1A as an on-demand differential
diagnostic and a scheduled reference run, not as a second execution of every
L2 test on every change.

This is preferable to adding more serial-driven `regress.sh` loops. The
repository already has the required execution model in `tests/mauve`: an
autonomous GRUB `run.ini`, guest-side redirection to `results.txt`, `sync;
halt`, host-side FAT collection, and JUnit XML generation.

Host JUnit, pipeline guards, and the core census remain unchanged. They are
fast, precise, and cheap relative to guest boots.

## 2. What the current model costs

Measured S2 validation provides concrete numbers:

- The complete host gate (`build`, anchors, T0/T3/T1, all-JUnit, census)
  takes about 75 seconds and is not the scaling bottleneck.
- The legacy mauve v1-v5 gate takes about **5 minutes 24 seconds** and uses
  **10 guest boots**: noforce and force for each of five subsets.
- Those lists execute 171 testlet entries, representing **165 distinct
  testlets**. The two modes therefore execute 342 entries.
- The legacy force and AOT oracles use separate images/boots. A full local
  pass with two boot-health boots, force oracle, AOT oracle, and all mauve
  subsets amounts to **14 guest boots** and three purpose-built guest ISOs.
- Guest `javac` repeatedly compiles the same probe sources on oracle boots.
- Serial completion and output handling is a reliability tax: proclet
  completion races, CD-mount readiness races, and console back-pressure all
  required custom mitigation.

The existing CI has useful parallelism, but `boot32-L2` builds its own pure
L2/L2 image while `mauve32` independently runs the L1A fast list. There is no
shared pure-L2 test-image artifact for autonomous L2 shards.

## 3. Existing assets to reuse

### Autonomous mauve runner

`tests/mauve/run_mauve.sh`, `make_fat_image.sh`, `autorun.ini`, and
`junit_from_results.py` already provide:

- one command-driven guest run with no serial-agent commands;
- a writable FAT result channel, avoiding console size/back-pressure limits;
- per-class `Tests passed: X, failed: Y` tallies and detailed `FAIL:` rows;
- hang/missing-result detection and JUnit XML suitable for CI summaries;
- guest-initiated `sync; halt`, so a healthy run does not wait for a client.

### Large existing coverage lists

The lists overlap enough to eliminate duplication without losing coverage:

| List | Distinct testlets |
|---|---:|
| Legacy l2oracle v1-v5 | 165 |
| Autonomous `fast.txt` | 563 |
| Autonomous `slow.txt` | 94 |
| Legacy testlets present in fast/slow | 136 |
| `fast ∪ legacy` (proposed PR set) | **594** |
| `fast ∪ slow ∪ legacy` (proposed full set) | **685** |

Thus a single L2/L2 PR mode can cover **3.6 times as many distinct testlets**
as the legacy differential set. Only **29 legacy testlets** are absent from
the existing green fast/slow lists and need a reviewed expected-failure
baseline.

**Implementation addendum (2026-12-17):** the reviewed PR-only
`Logger.PR35974` resource-stress exclusion makes the actual PR gate 593
testlets. The full investigation list remains 685; see
`autonomous/exclusions.tsv` and `autonomous/STATUS.md`.

### Instance isolation and CI artifacts

QEMU instances already provide per-instance sockets and logs. More
importantly, an immutable ISO can be shared by any number of independent
autonomous VMs, each with its own FAT image and output directory. CI can
upload one pure L2/L2 test image and download it into a matrix of shards.

### Other in-guest tests

The shell has JUnit text-runner support (`TestCommand` and `SuiteCommand`), so
portable JUnit 3-style suites can join the same autonomous result framework.
Do not assume `CoreTestSuite` is directly guest-portable: it deliberately
contains host-bootstrap/compiler harnesses such as `L2HostTest`,
`L2ModeMatrixTest`, and `L2PipelineTest`. Inventory portable tests separately
instead of dropping or duplicating the host suite.

## 4. Coverage-preserving target model

| Current proof | Proposed primary proof | Disposition |
|---|---|---|
| Host JUnit and core census | Unchanged | Keep on every change |
| Pure L2/L2 boot + GC | Image attestation plus GC/health markers in each test shard | Fold into shards; no separate duplicate boot cycle |
| Force oracle on an L1A image | Pure L2/L2 differential probe shard against the host reference | Replace after repeat/attestation parity is demonstrated |
| AOT oracle | Same pure-L2 probe shard, with precompiled probe bytecode and L2 JIT policy | One implementation instead of two images |
| Mauve noforce vs force | One pure L2/L2 run compared with green rules and a narrow reviewed baseline | Remove the per-commit L1A leg |
| Serial-driven mauve subsets | Autonomous FAT-backed shards | Retire from the default path; keep for diagnosis |
| Guest `javac` of probes | Build probe bytecode once during image construction | Eliminate repeated work |

Two safeguards are essential:

1. **Do not discard repeat stability.** The current force oracle runs its
   case set three times. The pure-L2 probe shard must retain repeat-K rows
   and compare them, replacing `forceone` proofs with image/compiler-union
   attestation and, where useful, sampled per-method compiler identification.
2. **Do not bless failures wholesale.** The 29 non-green legacy testlets need
   per-testlet outcome tags, pass/fail counts, and per-check failure
   signatures. Count-only comparison can miss one failure replacing another.

L1A remains available for `regress.sh`-style differential diagnosis and for a
scheduled full reference run. A newly failing L2 shard can be rerun on L1A on
demand to distinguish compiler regression from library/platform behavior.

## 5. Proposed shard layout

Start conservatively, preserving the one-workload-per-VM rule:

1. **Probe shard:** `OracleDriver` in pure-L2 mode against the host reference,
   including repeat-K stability. No mauve workload in this VM.
2. **Fast mauve shards:** the PR list split by measured duration, initially
   3-4 shards. Each VM runs only mauve, then a GC health check.
3. **Legacy baseline shard:** the 29 non-green legacy testlets, with their
   dedicated expected-outcome manifest and longer timeout. Keeping them
   separate avoids making the green-list rule noisy.
4. **Slow shards (scheduled):** the full 685-class list split by historical
   duration.

GC before/after a suite is a health check, not a second test workload. A shard
must still produce start/end markers, a result for every requested class, and
a clean compiler-error/panic scan.

For execution, generate a per-shard FAT image containing its `run.ini` and
result manifest. Every VM uses the same attested ISO and a distinct FAT/output
path. This removes serial result transport from the critical path entirely.

## 6. Expected-outcome policy

The zero-failure rule remains the default for `fast.txt` and `slow.txt`.
For the 29 legacy exceptions, store a small reviewed manifest containing:

- testlet name and outcome tag (`ok`, `runEX`, `loadEX`, or `forceEX`);
- pass/fail/check counts;
- normalized `FAIL:` check identifiers and exception classes;
- normalization only for proven nondeterminism such as code addresses and
  timestamps;
- a short reason and the last reference validation date.

Baseline updates must be reviewed with before/after rows. CI must never update
the manifest automatically. Nightly L1A/reference runs revalidate waivers and
identify fixed tests that can move back to the green lists.

## 7. Migration and equivalence gates

### Phase 0: prove the execution model

- Boot a small autonomous class list on a pure L2/L2 ISO and collect JUnit
  results from FAT.
- Record image compiler union, classlib identity, requested class-list hash,
  and ISO digest in the result manifest.

**Measured proof (2026-12-15):** the existing unmodified autonomous runner
completed the same five classes on the pure L2/L2 ISO with 5 testcases, 0
failures, 0 errors, valid start/end markers, and JUnit XML read back from FAT
in both environments:

| Hypervisor | Wall time | Result |
|---|---:|---|
| QEMU, forced TCG | 795 s | 5/5 green |
| VirtualBox | **20 s** | 5/5 green |

This proves the execution model and shows that accelerator/boot cost, not test
collection, determines the best shard count. Parallel shards are attractive on
healthy VirtualBox/KVM; TCG needs fewer, larger shards. The runner's current
fixed VirtualBox VM name must become shard-unique before local parallelism.

### Phase 1: prove legacy equivalence

- Run all 165 legacy testlets in pure L2/L2 autonomous shards.
- Compare outcome tags, pass/fail counts, and normalized per-check failures
  with the accepted legacy results. Investigate every new or missing result.
- Run the pure-L2 probe shard with repeat-K and compare every host-reference
  row and repeat row with the existing force/AOT results.
- Repeat the comparison three times to identify state leakage and flaky
  normalization.

### Phase 2: make the autonomous path primary

- Use the 593-class PR set and the pure-L2 probe shard by default.
- Keep the old force/noforce commands as `legacy-differential` diagnostic
  options, not default duplicated work.
- Build one pure L2/L2 test ISO and publish it to CI shard jobs.

### Phase 3: parallelize and expand

- Start with three fast shards plus the probe and legacy shards. Tune shard
  count from measured CPU/KVM behavior rather than assuming TCG scales
  linearly.
- Add the 94 slow classes on a scheduled full run, for 685-class coverage.
- Retire default legacy phases only after the new path has a stable green
  record and demonstrates every required result is non-vacuous.

## 8. Expected savings

Conservative, without merging suites in the same VM:

- Legacy mauve: **10 boots to 5 boots** simply by removing the second mode.
- Full local legacy validation: **14 boots to roughly 6 one-workload shards**,
  while adding the probe, green-list, and health coverage to those shards.
- Purpose-built guest ISOs: **three to one** pure L2/L2 test image.
- Guest probe compilations: **one per oracle boot to zero**, by packaging
  bytecode during image construction.
- PR mauve coverage: **165 distinct testlets to 593**, with one execution per
  testlet rather than two executions of a smaller set.

A 3-4-way CI mauve matrix should move the critical path substantially below
the current serial 13-19 minute fast-list run on healthy runners. That is a
measurement target, not a claimed result: pure-L2 boot and TCG CPU contention
must be measured on the actual CI workers before choosing the final matrix.

## 9. Non-goals and risks

- Do not merge all test suites into one long-lived VM by default. Shared
  static state previously produced phantom regressions; shard isolation is
  intentional.
- Do not replace host JUnit/census with end-to-end suites. Structural compiler
  guards localize defects much better and are already inexpensive.
- Do not treat a green fast list as equivalent to the legacy expected-failure
  set. The 29 exceptions must be included explicitly.
- Do not assume all host JUnit tests are guest-portable. Inventory and migrate
  portable suites incrementally rather than dropping host coverage.
- Do not auto-accept improved or changed outcomes. Baseline changes require
  review, and repeat stability remains mandatory.

## 10. Concrete first implementation slice

1. Add a generated PR list (`fast ∪ legacy`) and a full list (`fast ∪ slow ∪
   legacy`), rather than manually duplicating class names.
2. Teach the autonomous runner to accept an expected-outcome manifest for the
   29 legacy exceptions and to emit shard/artifact metadata.
3. Add per-shard output directories, unique VirtualBox VM names, and
   configurable QEMU acceleration; reuse the existing FAT/JUnit path without
   serial commands. Choose shard count from measured boot cost.
4. Build and attest one pure L2/L2 test ISO, then run a small CI matrix from
   that artifact.
5. Move the probe workload to the same autonomous mechanism with precompiled
   bytecode and repeat-K enabled.
6. After equivalence evidence is green, demote L1A noforce/force runs to an
   explicit diagnostic/scheduled target and remove their default duplication.
