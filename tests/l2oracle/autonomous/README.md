# Autonomous L2/L2 validation (shadow implementation)

This directory is an **additive** implementation of the validation-scaling
proposal. It does not replace `tests/l2oracle/regress.sh`, the legacy
L1A/L2 differential path, or any CI job. See `STATUS.md` for the current
shadow verdict and confirmed blockers.

## What is implemented

- Deterministic legacy, PR, full, and exception class lists.
- Pure-L2 image attestation and per-shard provenance manifests.
- Autonomous FAT-backed mauve execution through `tests/mauve/run_mauve.sh`.
- Green-list and reviewed-expected-failure result comparison.
- Unique VirtualBox VM names and configurable QEMU acceleration.
- Unit tests for missing/extra results, unexpected failures, changed counts,
  exception-only testlets, and per-check failure ID mismatches.

## Lists

Regenerate after changing `tests/mauve/fast.txt`, `slow.txt`, or the legacy
v1-v5 lists:

```sh
python3 tests/l2oracle/autonomous/tools/gen_lists.py
python3 tests/l2oracle/autonomous/tools/gen_lists.py --check
```

Current generated counts:

| List | Classes | Rule |
|---|---:|---|
| `legacy.txt` | 165 | Legacy v1-v5 coverage |
| `pr.txt` | 593 | `fast ∪ legacy`, minus the reviewed PR-only exclusion |
| `full.txt` | 685 | `fast ∪ legacy ∪ slow`; PR exclusions are not applied |
| `legacy-exceptions.txt` | 29 | Requires `legacy-expected.tsv` |

Every baseline entry must be requested by the selected list. A baseline entry
outside that list is an error, not an invisible waiver.

## Reviewed exclusions

`exclusions.tsv` is an explicit, testlet-specific coverage exception, not an
expected-outcome baseline. The only current entry is `Logger.PR35974`, excluded
from the PR list after identical L1A/L2 timeouts (including a 4 GiB run) and a
successful direct timer probe showed pre-existing resource stress rather than
an L2 defect. The test intentionally adds duplicate handlers for 30 seconds.
It remains in the full investigation list; `tests/mauve/fast.txt` is unchanged.
The generator and unit tests require this exact PR-only contract.

## Run

The input ISO must have an `.artifact` sidecar whose `compiler_flags` contains
both `-Djnode.compiler=L2` and `-Djnode.jit.compiler=L2`:

```sh
tests/l2oracle/autonomous/run_suite.sh \
  --list legacy \
  --iso core/build/l2-aot-oracle.iso \
  --out /tmp/jnode-l2-autonomous/legacy \
  --hypervisor vbox
```

Use `--list pr` for the PR set and `--list full` for the full set. Use
`--classes FILE` for a custom probe list; custom lists do not load the legacy
baseline unless `--baseline` is given explicitly.

For QEMU, acceleration defaults to the existing runner's TCG behavior and can
be overridden without changing scripts:

```sh
QEMU_ACCEL=kvm:tcg tests/l2oracle/autonomous/run_suite.sh ...
```

`--compare-only` re-evaluates an existing `results.txt` and regenerates the
verdict and manifest without booting. `--allow-unattested` exists only for
execution-model experiments; it is not acceptable for validation evidence.

## Bounded shards

`run_shards.sh` splits the same list into fresh VMs, with independent result
manifests and comparison. It continues through failed shards and writes a
combined summary:

```sh
tests/l2oracle/autonomous/run_shards.sh \
  --list pr \
  --iso core/build/l2-258-final-tests.iso \
  --out /tmp/jnode-l2-autonomous/pr-shards \
  --shard-size 50 \
  --hypervisor vbox
```

Each shard gets a unique VM name and output directory. Baseline entries from
other shards are ignored; a missing result within the current shard is still
an error. This isolates hangs and memory pressure instead of allowing one
large PR run to lose all results.

## Outputs

Each output directory contains the normal mauve artifacts plus:

- `verdict.json` / `verdict.txt`: independent comparison result;
- `manifest.json`: ISO/class-list/baseline SHA-256 digests, source commit,
  artifact properties, hypervisor, runner/comparator exit codes, and verdict;
- `summary.json` / `summary.txt` for `run_shards.sh`: per-shard outcomes and
  aggregate counts, including every failed shard.

The raw `TEST-mauve.xml` includes every raw failure. `verdict.json` is the
authoritative expected-failure-aware result for this shadow path.

## Expected-failure policy

`baselines/legacy-expected.tsv` contains only the 29 legacy testlets absent
from the green fast/slow lists. It records outcome tag and exact pass/fail
counts. Checkpoint `-` means the per-check IDs have not yet been populated;
an explicit ID set is compared exactly.

Baseline changes are review artifacts, never an automatic CI action. A new,
missing, changed, or extra result fails comparison. A populated checkpoint
set prevents one expected failure from hiding a different failure with the
same count.

## Tests

```sh
python3 -m unittest discover -s tests/l2oracle/autonomous/tests -v
bash -n tests/l2oracle/autonomous/run_suite.sh tests/mauve/run_mauve.sh
```

## Measured execution-model proof

The same five-class pure-L2/L2 probe produced 5 testcases with zero failures
and errors in both environments:

- VirtualBox: 20 seconds;
- QEMU forced TCG: 795 seconds.

This validates FAT-backed execution and collection. It also shows why shard
count must follow measured boot cost rather than a fixed parallelism policy.
