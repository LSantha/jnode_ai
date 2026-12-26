# L2 long-form documents

Long-form L2 material lives here; the operational harness (scripts, probes,
GRUB configs, baselines) stays one level up in `tests/l2oracle/`.

| Document | Content |
|---|---|
| `PROGRESS.md` | Running validation log: host gates, guest oracle/mauve results, environment gotchas. Append new evidence here. |
| `L2_COMPILER_DEEP_DIVE.md` | Compiler walkthrough and measurement protocol (§10B.1 is cited from `L2PipelineTest`/`L2HostTest`). |
| `L2-DEEP-REVIEW.md`, `L2-DEEP-REVIEW-REPORT.md` | The deep reviews deduplicated by `../OPEN-BUGS.md`. |
| `RESUME.md` | Archived 2026-09 session-resume note, kept because the deep-review report cites it. Not a living document. |

## Path placeholders used in these documents

These files contain historical command lines. They must not depend on any
one workstation, so machine-specific values appear as placeholders:

| Placeholder | Meaning |
|---|---|
| `$ROOT` | Repository root (the checkout). All repository references are relative to it. |
| `$HJ`, `$JAVAC` | Host JDK `java`/`javac`. Set per machine in the gitignored `tests/l2oracle/env.sh` (see `../env.sh.example`); defaults to the JDK on `PATH`. |
| `$CLASSLIB` | The packed classlib jar, `all/lib/classlib.jar`, used for host-side probing/census; the harnesses open it through `jar:` URLs. The former `local/classlib` unpacked directory is retired (stale-shadow hazard, removed 2026-12-27). |
| `$WORK` | Scratch directory for guest logs and probe sources produced during a validation session. Not tracked; the conclusions are recorded in `PROGRESS.md`. |
| `$JNODE_VM`, `$JNODE_L2_INSTANCE` | Test VM name and jnode-serial instance used for the guest legs (`jnode-vbox`, `jnode-serial`). |

Anything not listed here is a repository-relative path or a build output
(`core/build/...`, `all/build/...`), which is reproducible from the tree.
