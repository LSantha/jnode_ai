# Mauve Test Suite - Agent Instructions

Autonomous in-guest GNU Mauve regression suite. This file tells agents where
the test lists live and how to extend them while resolving issues.

## The list to maintain

| File | Meaning |
|------|---------|
| `tests/mauve/fast.txt` | **Default CI set (563 classes).** JNode-green testlets that finish in < 3 s. Extend this when coverage grows. |
| `tests/mauve/slow.txt` | Classes that pass but take >= 3 s each. |

Both files are plain text: one fully-qualified Mauve testlet class name per
line. Blank lines and `#` comments are ignored. Keep them sorted
(`LC_ALL=C sort -u`) and deduplicated.

## Adding a test class (typical issue-resolution flow)

1. Boot JNode and confirm the class currently **passes** and is reasonably fast:
   ```
   mauve-plugin -c -q <fully.qualified.ClassName>
   ```
   A pass ends with `Tests passed: N, failed: 0`. If you see `FAIL:` lines or
   `Exception in <class>`, do NOT add it -- it would make the suite red.
2. Estimate the time. If it takes >= 3 s, add it to `slow.txt`; otherwise to
   `fast.txt`.
3. Append the class and re-sort:
   ```
   printf '%s\n' <fully.qualified.ClassName> >> tests/mauve/fast.txt
   LC_ALL=C sort -u tests/mauve/fast.txt -o tests/mauve/fast.txt
   ```
4. (Optional) Verify the list still runs green with a short local run:
   ```
   tests/mauve/run_mauve.sh            # fast.txt
   ```

Do not remove classes from `fast.txt` to silence failures -- a failure is a
real regression signal. If a class becomes flaky or starts failing because of
an environment limitation, move it to `slow.txt` or document the exclusion
instead.

## Running

```bash
tests/mauve/run_mauve.sh                 # fast.txt, VirtualBox
tests/mauve/run_mauve.sh --list slow               # slow.txt
tests/mauve/run_mauve.sh --classes FILE --hypervisor qemu
```

Prerequisite ISO: `sh build.sh cd-x86-lite`. Results land in
`/tmp/jnode-mauve-out/` (`results.txt`, `TEST-mauve.xml`, `summary.txt`).
Exit code `2` means the run produced failures/errors.

## CI

`.github/workflows/ant.yml` runs the fast list in the `mauve32` job (QEMU, after
`build`) and fails the job on any failure/error. On GitHub the results are in
the run's **Job Summary** (`test-summary/action` renders `TEST-mauve.xml`) and
in the artifact `jnode_mauve_results` (`TEST-mauve.xml`, `results.txt`,
`summary.txt`, `boot.log`, `console.log`).

## Suite layout

| File | Purpose |
|------|---------|
| `fast.txt` / `slow.txt` | Test class lists (see above). |
| `autorun.ini` | Standalone redirecting driver copied to the FAT (`run run.ini > results.txt; sync; halt`). |
| `menu-mauve-ci.lst` | GRUB menu driving the autonomous run via `cmd=run /mnt/hda0/autorun.ini`. |
| `make_fat_image.sh` | Builds the FAT image with `run.ini` from a list (copies `autorun.ini`). |
| `run_mauve.sh` | End-to-end runner (ISO + FAT + VM + collect + JUnit). |
| `junit_from_results.py` | `results.txt` -> `TEST-mauve.xml`. |

## How the guest runs (do not break these)

- The run is driven from the kernel command line, not a baked `jnode.ini`:
  `cmd=run /mnt/hda0/autorun.ini` (simple path args only).
- GRUB appends loaded module paths (e.g. ` /tests.jgz`) to the kernel command
  line; `CommandShell.stripModulePaths` removes them so `run` gets only its file
  argument (otherwise `run` sees two files and aborts with `Usage: run <file>`).
- `autorun.ini` (standalone, copied to the FAT by `make_fat_image.sh`) is the
  redirecting driver:
  ```
  #!redirecting
  run /mnt/hda0/run.ini > /mnt/hda0/results.txt
  sync
  halt
  ```
  The `>`/`;` live here, NOT in the GRUB `kernel` line: GRUB rejects them with
  a syntax error, which silently drops the redirect.
- `halt` must stay **outside** the redirected `run`: the redirect flushes on
  close, while the IDE bus is still alive. Putting `halt` inside `run.ini`
  closes the bus first and loses `results.txt`.
- Quiet mode (`-q`) means `results.txt` only contains failures/errors plus one
  `Tests passed: X, failed: Y` tally per class, in list order.

## Known limitations

- A `mauve-plugin` filter that is a prefix of several testlets runs all of them
  and they share one tally; failures still carry the testlet class name.
- A class that hangs produces no tally and is reported as an error testcase.
- Network/security-dependent Mauve testlets are generally not in the lists.
