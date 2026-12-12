# Mauve Tests

Autonomous regression suite that runs the GNU Mauve testlets inside a booted
JNode VM and collects the results into JUnit XML, with no serial interaction.

## Layout

| File | Purpose |
|------|---------|
| `fast.txt` | Default CI set (563 classes): JNode-green testlets that finish in < 3 s. **This is the list to extend.** |
| `slow.txt` | Classes that take >= 3 s each; run them in a separate, longer job. |
| `menu-mauve-ci.lst` | GRUB entry: `kernel ... earlymount=hda0 cmd=run /mnt/hda0/autorun.ini` |
| `autorun.ini` | Standalone driver on the FAT: `run run.ini > results.txt; sync; halt` |
| `make_fat_image.sh` | Builds a FAT32 image carrying `run.ini` (copies `autorun.ini`). |
| `run_mauve.sh` | Builds the CI ISO, builds the FAT, boots VBox/QEMU, collects results, writes JUnit XML. |
| `junit_from_results.py` | Converts the guest `results.txt` into `TEST-mauve.xml`. |

## How it works

The guest is driven entirely from the kernel command line, so no CI-specific
`jnode.ini` is baked into the source tree:

1. `earlymount=hda0` mounts the FAT image at `/mnt/hda0` before the shell starts.
2. The GRUB cmdline is `cmd=run /mnt/hda0/autorun.ini` (simple path args only;
   GRUB appends module paths like ` /tests.jgz`, which `CommandShell` strips).
3. `autorun.ini` (standalone, copied to the FAT) is the redirecting driver:
   ```
   #!redirecting
   run /mnt/hda0/run.ini > /mnt/hda0/results.txt
   sync
   halt
   ```
   `RunCommand` propagates the `>` redirect into `run.ini`, so every class's
   output lands in `results.txt`; `sync` flushes the filesystem and block
   device; `halt` powers the VM off.

The host then reads `results.txt` back from the FAT image and turns it into
per-class JUnit results.

## Prerequisites

- Base ISO: `sh build.sh cd-x86-lite` -> `all/build/cdroms/jnode-x86-lite.iso`
- `xorriso`, `dosfstools` (`mcopy`/`mtype`/`mdir`), `qemu-img`
- VirtualBox (default, fast) or QEMU (software emulation, slow)

## Quick start

```bash
# default: fast.txt in VirtualBox
tests/mauve/run_mauve.sh

# slow set
tests/mauve/run_mauve.sh --list slow

# explicit list / hypervisor
tests/mauve/run_mauve.sh --classes /tmp/mini.txt --hypervisor qemu
```

Outputs (default `/tmp/jnode-mauve-out/`):

- `results.txt` - raw guest output (per-class tallies plus failure/error lines)
- `TEST-mauve.xml` - JUnit XML (one testcase per class, failures/errors split)
- `summary.txt` - counts and markers
- `boot.log`, `console.log` - UART captures

Exit status: `0` clean, `2` failures/errors present (usable directly as a CI
gate), `1` setup/collection failure.

## Maintaining the lists

`fast.txt` is the regression set executed first by CI. As coverage grows
(for example when an issue fixes a testlet so it now passes), add the class to
`fast.txt`. If a class takes >= 3 s, add it to `slow.txt` instead. See
`AGENTS.md` for the exact procedure and the verification requirement.

## CI integration

`.github/workflows/ant.yml` has a `mauve32` job (needs `build`) that runs the
fast list under QEMU and fails the job if any testcase fails/errors. On GitHub
the results are visible in three places:

1. **Job Summary** - `test-summary/action` renders `TEST-mauve.xml` as a
   per-testcase table (Actions run -> `mauve32` job -> Summary).
2. **Artifacts** - download `jnode_mauve_results` for `TEST-mauve.xml`,
   `results.txt`, `summary.txt`, `boot.log`, `console.log`.
3. **Step log** - the `Run Mauve` step prints the pass/fail/error totals and
   the paths of the collected files.

