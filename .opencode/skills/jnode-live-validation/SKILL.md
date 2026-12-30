---
name: jnode-live-validation
description: Live-validate a JNode PR on QEMU - check out the PR head, build the 32-bit image, boot it, exercise the change and post a Validation pass/fail/inconclusive report
license: MIT
---

## What this is

The reporting and evidence protocol for the **live validation agent** (the
`/oc validate` verb, role `validation`). The ticket runner posts that prompt
after the code review approves a ticket that carries the `live-validation`
label; this skill tells you what to do and how to report the result.

The runner accepts your verdict only when it comes from a trusted-author
comment posted **after** the validation request, as a whole line
`Validation: pass|fail|inconclusive`, and the PR head is still the commit the
validation was requested for. Everything else routes the ticket to a human.

## Rules

- **Validation only.** Do not modify source, commit, push, merge, open issues
  or PRs, or apply labels. Do not post an acknowledgement comment - exactly
  one report comment on the PR.
- Read the linked issue / PR description first: the validation must exercise
  the behaviour the change is meant to deliver, not just "does it boot".
- Boot the image built from **the PR head**, not from master.

## Procedure

1. **Check out the PR head.**

   ```sh
   gh pr view <N> --json headRefOid,title        # confirm the PR
   gh pr checkout <N>                             # or: git fetch origin refs/pull/<N>/head && git checkout FETCH_HEAD
   ```

2. **Build the 32-bit image.**

   ```sh
   sh build.sh cd-x86-lite
   ISO=all/build/cdroms/jnode-x86-lite.iso
   ```

3. **Boot it in QEMU** (the `jnode-qemu` skill has the lifecycle; you do not
   need to invent a raw qemu line):

   ```sh
   .opencode/skills/jnode-qemu/scripts/start_qemu.sh --wait-ready 300 simple "$ISO"
   ```

   CI runners usually have no usable `/dev/kvm` (`failed to initialize kvm:
   Permission denied`); the script falls back to TCG, which is slow. A boot
   that has not reached the console/ready point within your budget is
   **inconclusive**, not a failure of the code.

4. **Exercise the change.** Use the serial console (`jnode-serial` skill,
   `serial_cmd.py`) to run the commands the issue describes, capture the
   output, and compare with the expected behaviour. If the change is a pure
   unit-test or non-observable change, say so and report `inconclusive`.

5. **Stop the VM** before finishing:

   ```sh
   .opencode/skills/jnode-qemu/scripts/start_qemu.sh --stop
   ```

## Report format

Post **one** comment on the PR:

```markdown
## Live Validation

- PR head: `<sha>` (built from `gh pr checkout <N>`)
- What I ran: <command(s) and how the image was booted>
- Observed: <output / behaviour>

Validation: pass | fail | inconclusive
Assisted-by: <value of $OPENCODE_MODEL>
```

Decide the verdict:

- `pass` - the live check actually ran and the change behaves as the issue
  describes.
- `fail` - it ran and the behaviour is wrong (or the build of the PR head
  fails). The runner sends the ticket back to FEEDBACK.
- `inconclusive` - the environment could not complete the check (no KVM /
  TCG timeout / QEMU failed to start). The runner routes the ticket to a
  human; do not guess a `pass`.

The `Validation:` line must be on its own line, exactly one of the three
values; the **last** matching line in your comment wins.
