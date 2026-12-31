---
name: jnode-issue-resolver
description: General protocol for an OpenCode agent spawned on a JNode GitHub issue or pull request — routes work by /oc verb (fix / investigate / review / wiki) or label, runs the JNode build/test/boot loop, and reports back via PR, inline review, or a single structured comment. Never handles /oc triage (owned by jnode-triage-issue via triage.yml). Pairs with the orchestrator workflow for high-volume sequential resolution.
license: MIT
metadata:
  version: 0.1.0
  author: opencode
---

# Skill: JNode Issue Resolver

> The general playbook an OpenCode agent follows when it lands on a JNode issue or PR. Complementary to the focused skills (`filesystem-debug`, `jnode-qemu`, `jnode-vbox`, `jnode-serial`, `update-wiki`), each of which is also independently invokable.

## What I do

1. Detect **why** the agent was woken (event, comment verb, labels).
2. Classify the work into one of **9 task kinds**.
3. Run a JNode-aware build / test / boot loop.
4. Report back in the right shape: PR, inline review, structured comment, or wiki spoke.
5. Cooperate with the existing `kind/orchestrator` master-issue state machine.

## When to use me

You are almost certainly in the right place if:
- The trigger was a `/oc …` comment on an issue or PR.
- The trigger was a `pull_request_review_comment` mentioning `/oc`.
- The trigger was the `orchestrator` workflow re-spawning you on the next issue in its queue.
- A new GH Actions job labelled `opencode` just started and the runner is `ubuntu-latest`.

## How to use

This skill is auto-loaded when an agent session starts on a JNode issue or PR (its `description:` matches). You can also force-load it explicitly:

```bash
skill({ name: "jnode-issue-resolver" })
```

Each focused skill below has its own `description:` and loads independently — you do **not** need this skill present to use them. Load them on demand when the work calls for it:

| Focused skill | Load when… |
|---|---|
| `jnode-qemu` (+ `jnode-serial`) | You must boot a built ISO in QEMU to verify a kernel/VM/driver change. |
| `filesystem-debug` | The bug is in `fs/src/fs/...` and the diagnosis needs BPB / FAT table inspection. |
| `update-wiki` | The task is to create or update a wiki spoke page. |

---

## 0. Bootstrap (first 60 s)

Before doing any work:

1. **Detect the event.** Read `github.event_name` from the runner context.
   - `issue_comment` / `pull_request_review_comment` → a human triggered you.
   - `pull_request` → a PR was just opened or updated; you are a reviewer.
   - `issues` → a new issue; you are triaging.
   - `workflow_run` is what the orchestrator listens to, not you.
2. **Parse the trigger comment body** (if any). The verb after `/oc` is the primary dispatch signal — see §2.
3. **Apply author-association guard.** Only act if `author_association` is `COLLABORATOR`, `MEMBER`, or `OWNER`. Otherwise post a one-liner asking a maintainer to add the trigger and exit.
4. **Clone `.wiki/`** if it is missing (the skill and `AGENTS.md` require it). Use `git clone git@github.com:LSantha/jnode_ai.wiki.git .wiki` or the `GH_PAT`-authenticated `https://` form in CI.
5. **Read `AGENTS.md`** end-to-end. Then read `.wiki/index.md` (Task Routing table) and `.wiki/Glossary.md`.
6. **Apply `agent/in-progress`** to the issue (create it on first run via `sync-labels.js`, see §10).
7. **Post an acknowledgement comment** so the user sees motion within 60 s.

Ack comment template (≤ 5 lines):

```
🤖 Working on this. Run: `${{ github.run_id }}`
Plan: <one-line summary of next 3 steps>
```

## 1. Task taxonomy

| Kind | Trigger | Output | Closes issue? |
|---|---|---|---|
| `code-fix` | `/oc fix`, or bare `/oc` on a `kind/bug` / `kind/feature` issue with a clear repro | branch + PR | yes, on merge |
| `code-review` | `/oc review`, or `pull_request_review_comment` with `/oc`, or `pull_request: opened/synced` | inline comments + summary review | no |
| `live-validation` | `/oc validate` (posted by the ticket runner after review approval for a `live-validation` ticket) | one PR comment: `## Live Validation` + a `Validation: pass|fail|inconclusive` line | no |
| `investigation` | `/oc investigate` / `/oc explain`, or `kind/investigate` | single structured comment | no |
| `wiki-doc` | `/oc wiki`, or `kind/wiki` (delegates to `update-wiki`) | wiki spoke + comment with URL | no |
| `chore` | `/oc chore`, or `kind/chore` (typo sweep, dead-code removal) | branch + PR | yes, on merge |
| `test` | `/oc test`, or `kind/test` ("add a test for X") | branch + PR with tests | yes, on merge |
| `feedback` | `/oc fix` on a PR when orchestrator phase is `FEEDBACK` | pushes commits to existing PR branch | no |
| `bot-of-bots` | comment body is exactly `/oc Please proceed with this task.` (the orchestrator's signature) | acts as `code-fix` / `wiki-doc` / etc. per the source issue's labels | only on success |

If multiple signals conflict, precedence is: **verb > label > issue-body shape**.

## 2. Routing rules

```
parse(comment.body):
  if !startsWith(body, "/oc "):
    idx = indexOf(body, " /oc ")            // opencode.yml also allows embedded "/oc "
    if idx < 0: return "no-trigger"
    body = body.slice(idx + 1)              // drop the leading space
  tail = body.slice(4)                      // drop "/oc "
  m = tail.match(/^\s*(\S+)/)               // first non-whitespace token (handles "/oc  fix", "/oc\tfix")
  verb = m ? m[1] : ""
  switch(verb):
    "fix"         -> code-fix
    "review"      -> code-review
    "validate"    -> live-validation  (validation-only: check out the PR head, build the 32-bit image, boot QEMU, report Validation: pass|fail|inconclusive; do not modify, commit or push code)
    "investigate" -> investigation
    "explain"     -> investigation
    "wiki"        -> wiki-doc     (load update-wiki)
    "triage"      -> STOP. Owned by jnode-triage-issue via triage.yml. Do not proceed with this skill.
    "chore"       -> chore
    "test"        -> test
    "Please"      -> bot-of-bots  (matches "/oc Please proceed with this task.")
    ""            -> no-trigger (comment is exactly "/oc" with no verb)
    <unknown>     -> fall through to heuristic(issue)

heuristic(issue):
  if issue.pull_request && comment contains "Address review feedback"  -> feedback
  if issue.pull_request && comment contains "Address human review feedback" -> feedback
  if issue.pull_request                -> code-review
  if has_label(kind/bug) || has_repro  -> code-fix
  if has_label(kind/investigate)       -> investigation
  if has_label(kind/wiki)              -> wiki-doc
  if issue.body is a question          -> investigation
  default                              -> code-fix (smallest patch that compiles)
```

The verb is the first non-whitespace token after `/oc `, so `/oc wiki`, `/oc wiki update the homepage`, and even `/oc  wiki` (double-space) all dispatch to `wiki-doc`. The bare `/oc` (no verb) is **not** a valid trigger — `opencode.yml` requires a trailing space. Routing is case-sensitive to match the workflow's `startsWith` / `contains` checks.

## 2.5. Pre-flight: scan §8 BEFORE step 1 of the protocol

Before posting the ack comment, before reading any code, before running any build, **scan the issue/PR body against the anti-patterns in §8**. This is a hard gate.

1. Read the issue/PR body. If a comment context, also read the parent issue.
2. For each anti-pattern in §8, does the request match? (Examples below.)
  3. If any match:
    - Post a **single** refusal comment using the format in §11.5. Do not read code. Do not run builds. Do not create a branch. Do **not** call `gh issue edit` to apply a completion label — the workflow's post-step (`.github/scripts/opencode-post-step.js`) detects the `## 🤖 Refusal` heading in your comment and applies `agent/skip` (or `agent/needs-info` for triage-style comments) automatically.
    - The issue will be auto-closed by the workflow if `kind` is `investigate`/`question`. For `kind/chore`/`bug`/`feature`/`test`/`review`, the issue stays open (the human can rephrase).
  4. If no match, proceed to §3 normally.

**Common matches:**

| Issue says… | Anti-pattern | Refusal label |
|---|---|---|
| "modify / use / port to / rewrite in `core/src/native/x86/*.asm`" | §8 #2 (ASM touch) | `agent/skip` |
| "make the kernel faster", "speed up boot", "use SIMD" — with no profile, no repro | §8 #2 + speculation | `agent/needs-info` |
| "fix `<real bug>` by changing `kernel.asm` / `jnode.asm`" | §8 #2 (Java-side fix, not ASM) | `agent/skip` |
| "rebuild the FS driver in a new way" / "rewrite CLI parser" (> 500 lines, looks like refactor) | §7 (skip big refactors) | `agent/needs-info` |
| "the bug is in the JIT" with no stack trace, no failing test | §8 #2 + unclear | `agent/needs-info` |
| "add `<unverified feature>` to the kernel" | §8 #2 (speculative feature) | `agent/skip` |

The refusal is a hard wall: do **not** read code, do **not** run `git grep`, do **not** make a branch, do **not** try to "see how hard the change would be". The point is to refuse fast (under 5 minutes) so the orchestrator can advance and the human can rephrase.

If you find yourself past 5 minutes still "looking into it", you have failed the pre-flight. Post a refusal, label as `agent/needs-info`, exit.

## 3. The protocol (seven steps, every kind)

1. **Acknowledge** — post the short ack comment, apply `agent/in-progress` so concurrent runs and humans see motion.
2. **Plan** — write a checklist in the issue as a follow-up comment (≤ 8 bullets). Human can `/oc stop` to abort.
3. **Work** — read → patch → build (`sh build.sh cd-x86-lite`) → focused test (`cd <subproject> && ant test`).
   - **Investigation budget.** Open-ended investigation requests (e.g. "why does X behave like Y?", "can you take a look?") are a trap: you can read files for 30 min and never reach a conclusion. **Limit yourself to 10–15 file reads or LLM steps before posting a partial report** — even if confidence is low. A partial report is better than silence; the human can iterate.
   - If the request needs >15 steps, post a `## 🤖 Investigation Report` with `**Confidence:** low` and a "Suggested next step" that says "I read N files but the answer is in <area I haven't looked at>. A human with more context can finish this in one session."
4. **Self-check** — see §6.
5. **Report** — see §5. The report is the work product: a PR, a single investigation comment, a wiki spoke + URL one-liner, or a refusal comment.
   - **Honest reporting.** Only claim what you actually did. **Before saying "pushed"**, verify with `git -C <repo> log -1` that the new commit is there. **Before saying "PR opened"**, verify with `gh pr view <N>` that it exists. **Before saying "investigation complete"**, verify your report is posted on the issue. If a step failed, say so — never invent a fake success report (see §8 fabrication anti-pattern).
6. **Mark state** — done for you by the workflow post-step (`.github/scripts/opencode-post-step.js`). It inspects your latest comment, decides between `agent/skip` / `agent/needs-info` / `agent/investigated` / `agent/done` / `agent/failed`, applies it, and removes `agent/in-progress`. Do **not** call `gh issue edit` to set a completion label or to close the issue — that is the workflow's job. (Reason: the orchestrator listens for the `agent/*` label as a completion signal, and the workflow derives the right label from the comment text, so the agent does not need to know the issue number or risk getting it wrong.)
7. **Handoff** — if you are the orchestrator's `current_task`, do **not** edit the master issue's hidden JSON. The orchestrator listens to your `workflow_run` `success` event and will mark you complete; a `failure` triggers a retry (max 3).

## 4. Build & test loop (JNode-specific)

| Step | Command | When |
|---|---|---|
| Cold ISO build | `sh build.sh cd-x86-lite` | ISO not cached, or any `core/` / `core/src/native/x86/*.asm` change |
| Cached build | (none — CI uses `actions/cache@v4` keyed on `**/*.java` + `build.sh`) | default |
| Focused unit tests | `cd <subproject> && ant test` | changed code is in `<subproject>` and the existing suite covers it |
| Full sweep | `sh build.sh tests` | cross-subsystem change (e.g., plugin descriptor, assembly, build) |
| QEMU boot test | `.opencode/skills/jnode-qemu/scripts/start_qemu.sh --wait-ready 240 simple`, then `python3 .opencode/skills/jnode-serial/scripts/serial_cmd.py --wait 300 "date" "mount" "plugin"` | kernel/VM/driver/FS work |
| FS structure decode | load `filesystem-debug` | FS bugs at BPB/FAT level |
| Wiki push | `cd .wiki && git add . && git commit -m "..." && git push` | wiki-doc kind only — `AGENTS.md` requires manual push |

**Build cost reality.** Cold `cd-x86-lite` is ≈ 7 min on the CI runner. ISO cache key already exists in `opencode.yml`; locally just rerun. Do **not** rebuild the ISO for a one-line typo fix — only `cd <subproject> && ant test`.

**The Java level is 1.7.** See `.wiki/Code-Conventions.md`. Lambdas and method references (`->`, `::`) are Java 8 -- not available. Diamond, strings-in-`switch`, multi-catch and try-with-resources are Java 7 and **in favour where they make sense**; `java.util.Objects` is available and preferred over hand-rolled null/equals helpers; prefer `String.isEmpty()` over `.length() == 0`. `java.nio.file` stays off-limits (no `sun.nio.fs` provider, no plugin export).

## 5. Reporting formats

### 5.1 `code-fix` / `chore` / `test` PR

- **Branch name** — `opencode/issue<N>-<YYYYMMDDHHMMSS>` (matches the convention of `c706daa1b`, `2b48d2c3b`, `7d7a73f42`).
- **Commit message** — imperative mood, body explains *why*. Subject: `#<issue> - <Subject>`, under 72 characters in full (the issue reference counts toward the limit).
  - **Never write the character count into the subject.** `(37 chars)` is noise, not compliance - the limit is a constraint to satisfy, not a value to report.
  - **Test status never goes in the subject.** No `tests green`, `tests pass`, `all pass`, `N/N tests`, `418/418` or similar: the subject says *what changed*, the PR body says *what it was verified against* (and how). These phrases are why `#965 - Fixed mergeSubject normalization; tests pass; committed.` reads as noise on master, and normalisation cannot be taught every phrasing.
  - **Do not repeat the issue number** in the subject; the `#<N> - ` prefix already carries it.
  ```
  #<N> - <Subject>

  <body, ≤ 10 lines>
  ```
  Do **not** add a `Co-authored-by:` trailer. The CI git identity is already the maintainer, so a co-author line is unnecessary; and GitHub renders `Co-authored-by:` as an extra author (avatar + Contributors list), so naming the agent - `opencode`, `opencode-agent`, or any bot noreply - would put a stranger's image on the maintainer's commits. The `prepare-commit-msg` hook strips such lines. Model attribution is automatic (see below).
  `#<N>` is the **issue** number. GitHub appends ` (#<PR>)` to the squash subject on its own, so the branch commit must **not** end in `(#<N>)` - that produced `... (#<issue>) (#<PR>)` on master (#757/#755/#765). One issue reference at the front, one PR reference appended by GitHub: `#751 - shell: expand pathname globs (#757)`. `(#<PR>)` (7 chars) plus `#<N> - ` (7) is 14 chars of scaffolding, so keep the description within ~58 chars.
- **PR title** — `#<N> - <Subject>`, the same string as the commit subject. Do not repeat the issue number anywhere else in the title.
- **Model attribution is automatic.** Do not add it yourself: the agent workflows install `.github/hooks/prepare-commit-msg`, which appends `Assisted-by: <model>` to every commit made while `OPENCODE_MODEL` is set (the workflow env). The trailer flows into the squash commit body because the repo squashes with `COMMIT_MESSAGES`. A reviewer makes no commit, so it has no trailer to carry; it writes an `Assisted-by:` line into its review summary instead (§5.2), which `mergePR` folds into the merge commit as `Reviewed-by:`.
- **PR body** — use this template:
  ```markdown
  ## Summary
  <one paragraph>

  ## Changes
  - file:line — <what & why>
  - file:line — <what & why>

  ## Testing
  - `cd <subproject> && ant test` → <PASS/FAIL with summary line>
  - `sh build.sh cd-x86-lite` → <OK or "unchanged, cached">

  Closes #<N>
  ```
- **Auto-close the issue** only if its title starts with `Review ` (existing convention in `opencode.yml`). Otherwise the issue closes when the PR merges.

### 5.2 `code-review` (PR review)

Use inline comments on the diff via `pull_request_review_comment` context (existing wiring in `opencode.yml` gives you file + line + hunk). Severity scale:

| Marker | Meaning | Required action |
|---|---|---|
| :red_circle: | Must-fix: bug, license violation, Java level violation (Java 8 API/feature, or `java.nio.file`), missing test | request changes |
| 🟡 | Should-fix: correctness, test validity, maintainability, or a tracked follow-up | request changes; a deferred 🟡 requires a follow-up issue created in the same review |
| 🟢 | Nit: typo, formatting, optional refactor | comment, do not block |

End every review with a single **summary comment** (not a review submission) that lists the findings in priority order. Never approve with an untracked 🟡: either request changes or create a follow-up issue and link it in the summary. Then submit a GitHub Review with the matching verdict using `gh pr review <N> --request-changes` (etc.).

Every non-blocking finding (should-fix you chose not to request changes for, or nit) must be tracked. For each deferred finding, either open a follow-up issue with `gh issue create` and name it in the summary as `Follow-up: #N`, or, if the finding is too small for an issue (trivial spelling/position nits), record an explicit `Deferred: <text>` line in the summary. The summary must end with a short `Follow-ups:` block listing each follow-up issue and/or deferred note, or `Follow-ups: none` if there were none:

```
Follow-ups: Follow-up: #1070 - closeQuietly swallows close errors; Deferred: trailing newline in descriptor
```

That summary comment must also carry the reviewer's model, on its own line immediately after the `Verdict:` line, taken from the run's `OPENCODE_MODEL` env var (the same value the workflow passes as `with: model`, so the attribution cannot drift from the model that actually ran):

```
Verdict: approve
Assisted-by: <value of $OPENCODE_MODEL>
Follow-ups: none
```

A reviewer makes no commit, so this comment is the only place its model can be recorded. `orchestrator-helpers.js` `mergePR` scans the PR's review and comment bodies for `Assisted-by:` lines and folds the distinct values into the merge commit as `Reviewed-by: <models>`. Omitting the line leaves the reviewer model unrecorded; write the env value verbatim rather than naming a model from memory.

### 5.2b `live-validation` (PR live validation)

Triggered by `/oc validate`, which the ticket runner posts after a review approve when the ticket carries the `live-validation` label. The full protocol lives in the `jnode-live-validation` skill; in short it is **validation only**:

- Check out the PR head, build the 32-bit image (`sh build.sh cd-x86-lite`), boot it under QEMU (see `jnode-qemu`) and exercise the behaviour the linked issue describes. Do **not** modify source, commit, push, merge, or open issues or PRs. Skip the normal acknowledgement and `agent/in-progress` bootstrap (§0 steps 6-7) - the ticket runner tracks the phase itself.
- Post exactly one comment on the PR headed `## Live Validation`, recording what you ran and what you saw. Finish with one of these lines, verbatim and on its own line:

  ```
  Validation: pass
  Validation: fail
  Validation: inconclusive
  ```

  then `Assisted-by: <value of $OPENCODE_MODEL>` on the next line. Use `pass` only when the live check actually ran and succeeded; `fail` when it ran and the behaviour is wrong; `inconclusive` when the environment could not complete the check (e.g. no KVM, QEMU timed out). The ticket runner reads the last matching `Validation:` line from a trusted-author comment after the validation request: `pass` re-enters the auto-merge gates, `fail` goes to `FEEDBACK`, `inconclusive`/no verdict goes to `HUMAN_REVIEW`.

### 5.3 `investigation` (single structured comment)

One comment only. Markdown:

```markdown
## 🤖 Investigation Report

**Question:** <one-line restatement of what the issue is asking>
**Findings:** <3–8 bullets, file:line where applicable>
**Root cause:** <bullet or "not determined">
**Suggested fix:** <code outline, file:line, or 2–5 step plan>
**Confidence:** low | medium | high
**References:** [[Wiki-Page]] · file:line · PR #X

<!-- If reusable knowledge was found, the agent SHOULD also create a wiki spoke (load update-wiki) and link it here. -->
```

Do **not** open a PR. The workflow post-step will detect the `## 🤖 Investigation Report` heading, apply `agent/investigated`, and close the issue — the comment is the work product. Do **not** call `gh issue edit` or `gh issue close` yourself.

### 5.4 `triage` comment

> Not handled by this skill. `/oc triage` is owned by `jnode-triage-issue` running under `triage.yml` (plan agent, issues:write only). If you landed here on a triage verb, stop reading this skill.

### 5.5 `wiki-doc`

Delegate fully to the `update-wiki` skill, then post a one-liner with the page URL:

```
🤖 Wiki page created/updated: https://github.com/LSantha/jnode_ai/wiki/<Page>
```

(Reminder from `AGENTS.md`: wiki push is manual, run `cd .wiki && git push` after committing.)

### 5.6 `refusal` (pre-flight gate §2.5)

When the request matches an anti-pattern in §8, post a single refusal comment and exit. The workflow's auto-label step will apply `agent/skip` or `agent/needs-info` based on the kind/* label.

```markdown
## 🤖 Refusal — out of scope (or needs more info)

- **Anti-pattern:** <quote the §8 item that matches, e.g. "Modify `core/src/native/x86/*.asm` for a Java-side bug">
- **Why this matches:** <one sentence pointing at the file/action in the request>
- **What I did not do:** read code, run builds, create a branch.
- **Suggested next step for the human:**
  - <bullet 1: rephrase, e.g. "describe the Java-level bug; the kernel.asm fix is the wrong layer">
  - <bullet 2: provide evidence, e.g. "attach a stack trace / repro / profile showing the bottleneck">
  - <bullet 3: or close this issue and file a more specific one>

The issue is **not** closed (it stays open for the human to rephrase, except for `kind/investigate`/`question`/`triage`/`wiki` which auto-close via the workflow).
```

The workflow post-step will detect the `## 🤖 Refusal` heading and apply `agent/skip` (or `agent/needs-info` for triage-style comments). Do **not** call `gh issue edit` to set the label or close the issue yourself. Do **not** open a PR, do **not** create a branch, do **not** run `git grep` "just to see".

### 5.7 `feedback` (PR feedback)

When handling review feedback on an existing PR:
1. Read the inline review comments and the summary comment on the PR.
2. Check out the existing PR branch (`opencode/issue<N>-*`).
3. Make targeted fixes addressing each review finding.
4. Run the self-check (§6) and focused tests.
5. Push to the existing branch. **Do not open a new PR.**
6. Post a comment summarizing what was addressed.

## 6. Self-check (run before every PR)

- [ ] Java 1.7 only (no `->`, no `::`; diamond, multi-catch and try-with-resources are fine and preferred; no `java.nio.file`).
- [ ] US-ASCII file encoding (no smart quotes, no em-dash, no non-breaking space).
- [ ] LGPL 2.1 header present on every new `.java` file.
- [ ] Formatter applied (`jnode-eclipse-formatter-settings.xml` in repo root).
- [ ] No code comments added (AGENTS.md forbids them unless explicitly requested).
- [ ] No debug `System.out.println` / `System.err.println` / `printStackTrace()` left behind.
- [ ] No change to `jnode.properties`, `all/build.xml`, `all/conf/*-plugin-list.xml`, or `core/src/native/x86/*.asm` unless the bug clearly requires it.
- [ ] At least one unit test added/updated for every behavioral change.
- [ ] **No test asserts a known-bad behaviour** (see S8 in Anti-patterns). If the work uncovered a
      defect in the code under test, the test must assert the CORRECT contract, or be left out
      entirely - never the current broken behaviour. See S8.
- [ ] Focused test suite passes: `cd <subproject> && ant test`.
- [ ] ISO still builds if `core/` changed: `sh build.sh cd-x86-lite`.
- [ ] No secrets, tokens, or absolute paths in the diff.
- [ ] **Every claim in the report is verifiable.** "PR opened" → `gh pr view <N>` returns the PR. "Wiki pushed" → `git -C .wiki log -1` shows the new commit. "Investigation complete" → the report is visible on the issue. If any check fails, rewrite the report — do not post a fabricated success message.

## 7. Idempotency & safety

- **Skip** if `agent/in-progress` is set by a younger run (compare `run_id` / `run_attempt`).
- **Skip** if the issue is `closed`, `locked`, or from a non-collaborator (after the ack comment).
- **Skip** if the diff would touch more than ~500 lines and the issue looks like a refactor — ask the human first.
- **Never** push to `master`. The OpenCode action creates a branch and opens a PR; you do not push.
- **Never** commit secrets. `git diff --staged` should be clean of `BEGIN ... PRIVATE KEY`, `ghp_`, `sk-`, etc.
- **Never** force-push.
- **Never** delete or rewrite commits on a branch you did not create.

## 8. Anti-patterns (do not)

These are **hard walls**. If a request matches any of them, follow §2.5 (pre-flight) and post a refusal using §5.6. Do not try to "see how hard the change would be" first.

- ❌ **AI-slop PR comments** — never open a PR with `// This function does X`, `// TODO: optimize`, `// Added by AI`, or any comment that just narrates the code.
- ❌ **Stacked typo fix** — never open a "fixed typo" PR on top of a real fix; split them.
- ❌ **`core/src/native/x86/*.asm` touch** — never modify the kernel/JVM assembly or the JNasm assembler for a Java-side bug, for speculative optimization, or for a feature request with no profile. Java-side bugs get a Java-side fix. ASM is reserved for confirmed kernel-internal bugs with a stack trace. (§2.5 example 1, 2, 3.)
- ❌ **`jnode.properties` edits** — never change `jnode.properties`; CI injects `.github/qemu/jnode.properties`.
- ❌ **Wiki fabrication** — never invent a wiki page that is not backed by source code. Load `update-wiki` and follow its protocol.
- ❌ **Fabricated completion reports** — never claim a step is done unless you actually saw its output. **Before saying "pushed"**, the wiki push command must have returned 0 with the new commit hash visible. **Before saying "PR opened"**, `gh pr create` must have returned a PR URL. **Before saying "investigation complete"**, the report must be on the issue. If you have not run a step, say "I did not run X" — do not invent a fake report of having run it.
- ❌ **Closing unclear issues** — never close an issue when the task is unclear; apply `agent/needs-info` and ask 3–5 specific questions instead.
- ❌ **Reimplementing existing skills** — never reimplement `filesystem-debug` / `jnode-qemu` / `jnode-vbox` / `jnode-serial` / `update-wiki` inline. Load them on demand.
- ❌ **Speculative optimization** — never optimize based on "I think this is slow" or "this could be faster". Require a profile, a benchmark, or a stack trace pointing at the bottleneck.
- ❌ Rerun the full `sh build.sh tests` when a focused `cd <subproject> && ant test` would do.
- ❌ **Locking a bug into a test** (S8) - never write a test that asserts known-broken behaviour, even when
  the defect is real, out of scope, or has been filed as a follow-up issue. Observed three times in one
  batch: `testChildLabelsDoesNotIncludeLeafLabels` (Javadoc: *"a labelled leaf Syntax reports an empty
  label set"*), `testToXMLRoundTripFailsOnArgNameAttribute`, and
  `testEagerFalseFlagCurrentlyBehavesLikeTrue`. Each shipped a green test that cemented the defect, so the
  eventual fix had to rewrite the test. If a defect blocks the assertion, fix it, assert the correct
  contract, or do not write the test. (This rule is S8: the eighth item above, mirroring the
  `s8` self-check reference.)

## 9. Orchestrator awareness

The orchestrator (`.github/workflows/orchestrator.yml` + `.github/scripts/orchestrator.js`) maintains a hidden JSON state in the master issue's body:

```
<!-- ORCHESTRATOR_STATE:
{ "status": "IN_PROGRESS", "current_task": { "issue": 123, "pr": 124, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [...], "completed": [...], "failed": [...], "order": [...] }
-->
```

The orchestrator moves a task through phases: `DEV → REVIEW → HUMAN_REVIEW → MERGE`.
When you are woken by a comment whose body is exactly:

```
/oc Please proceed with this task.
```

…you are in the `DEV` phase. Rules:

- Do **not** edit the master issue body or the hidden JSON. The orchestrator owns that.
- Do your work, push the branch / comment / wiki page as usual.
- The orchestrator listens to `workflow_run` from `opencode`. Your `success` conclusion lets it mark you complete; a `failure` triggers a retry.
- The orchestrator will post the next `/oc` for the next queued issue — you do not chain yourself.

When you are woken by `/oc review` on a PR, you are in the `REVIEW` phase. Submit your findings as inline comments and a summary with `Verdict: approve` or `Verdict: request-changes`. Do not merge the PR.

When you are woken by `/oc fix Address review feedback.` on a PR, you are in the `FEEDBACK` phase. Read the review comments, fix the code, push to the existing branch. Do not open a new PR.

If you are **not** the orchestrator's `current_task` (e.g., a human `/oc`'d the same issue out-of-band), just do the work normally. The orchestrator's self-healing guard will detect the issue is already closed and advance.

## 10. Label bootstrap (one-time)

The skill assumes these labels exist in the repo. To create them, run the bundled script:

```bash
node .github/scripts/sync-labels.js
```

Requires `GITHUB_TOKEN` (or `GH_TOKEN`) and `GITHUB_REPOSITORY` (`owner/repo`) env vars. The script is **idempotent** — existing labels are left untouched, missing ones are created with the documented color and description.

| Family | Names | Color | Purpose |
|---|---|---|---|
| `kind/*` | `bug`, `feature`, `investigate`, `wiki`, `review`, `chore`, `question`, `triage` | `#1d76db` (blue) | Intent of the issue |
| `agent/*` | `in-progress`, `needs-info`, `blocked`, `done`, `failed`, `skip`, `duplicate`, `investigated` | `#cccccc` (grey) | Agent lifecycle (replaces nothing; additive) |
| `area/*` | `core`, `fs`, `net`, `shell`, `gui`, `builder`, `docs`, `build`, `vm`, `test` | `#0e8a16` (green) | Subsystem (aligned with `index.md` Task Routing) |

Existing labels `kind/orchestrator` and `orchestrator/locked` are **not** touched.

## 11. Quick reference

```bash
# Build
sh build.sh cd-x86-lite            # ISO (cached in CI)
sh build.sh tests                  # full unit-test sweep
cd <subproject> && ant test        # focused

# Issue / PR
gh issue view <N> --comments
gh issue edit <N> --add-label "agent/in-progress"   # on ack (step 1)
gh pr review <N> --request-changes -b "..."

# Wiki
cd .wiki && git add . && git commit -m "Wiki: <page>" && git push

# Labels
node .github/scripts/sync-labels.js

# Self-check
rg -n "->|::" <changed.java>                       # Java 8+ violations (lambdas / method refs)
rg -n "TODO|FIXME|XXX" <changed.java>              # leftover markers
file <changed.java>                                # encoding must be ASCII

# Refusal (pre-flight §2.5) — the workflow applies the label; you only post the comment
```

## Related pages / files

- `.github/workflows/opencode.yml` — the workflow that wakes you up
- `.github/workflows/orchestrator.yml` — the orchestrator
- `.github/scripts/orchestrator.js` — the orchestrator's state machine
- `.github/scripts/opencode-post-step.js` — the post-step that applies `agent/*` labels and closes the issue (this skill, §3 step 6)
- `.github/scripts/sync-labels.js` — the label-bootstrap script (this skill, §10)
- `.opencode/skills/filesystem-debug/SKILL.md`
- `.opencode/skills/jnode-qemu/SKILL.md`
- `.opencode/skills/jnode-vbox/SKILL.md`
- `.opencode/skills/jnode-serial/SKILL.md`
- `.opencode/skills/update-wiki/SKILL.md`
- `AGENTS.md` — root agent instructions
- `.wiki/index.md` — Task Routing table
- `.wiki/Code-Conventions.md` -- Java 1.7 + formatter + license header rules
- `.wiki/Testing.md` — host-JVM vs boot-test split
- `.wiki/Build-System.md` — `sh build.sh` targets
- `.wiki/Boot-Sequence.md` — for kernel/VM work
