# Agent Instructions for JNode

## Project Context

JNode is a Java operating system with custom JVM. ~3,300 Java files, 25 assembly files, organized into sub-projects (core, fs, net, shell, gui, builder, etc.).

## Build System

- **Command**: `sh build.sh <target>` from root
- **Main targets**: `assemble`, `x86`, `x86_64`, `cd-x86-lite`, `cd-x86_64-lite`, `cd-x86-combined-lite`, `tests`
- **Java**: 1.7 or 1.8 required (host JDK; CI uses Zulu 8)
- **Assemblers**: 32-bit uses nasm (or JNAsm if enabled), 64-bit requires yasm
- **Output**: `all/build/cdroms/jnode-*.iso`
- **Classlib**: Downloaded during build to `all/lib/classlib.jar`

## Key Directories

| Path | Purpose |
|------|---------|
| `core/src/core/` | VM, kernel (579 Java files) |
| `core/src/driver/` | Driver framework (262 files) |
| `core/src/vmmagic/` | VM magic annotations |
| `core/src/native/x86/` | Assembly (kernel.asm, vm.asm, mm32/64.asm, etc.) |
| `core/src/classpath/` | GNU Classpath integration |
| `core/src/openjdk/` | OpenJDK patches |
| `core/src/mmtk-vm/` | MMTk bindings |
| `builder/src/` | Build tools, JNasm assembler, BootImageBuilder |
| `shell/` | Shell commands |
| `fs/` | Filesystems, block drivers |
| `net/` | Network stack |
| `gui/` | AWT, video/input drivers |
| `all/build.xml` | Master build file |
| `tests/jdwp/` | JDWP integration tests (75 tests, pytest, requires VirtualBox JNode VM) |
| `tests/mauve/` | Autonomous GNU Mauve regression suite (in-guest, fast/slow lists; see `tests/mauve/AGENTS.md`) |

## Running Tests

- **All tests**: `sh build.sh tests` (from root)
- **Per subproject JUnit**: `sh build.sh -f <subproject>/build-tests.xml all-junit`
- **Framework**: JUnit 4.5, JMock, Mockito
- **Test locations**: `<subproject>/src/test/` (390 test files total)
- **JDWP tests**: `python3 -m pytest tests/jdwp/ -v` (requires running JNode VM with JDWP listener; see `tests/jdwp/AGENTS.md`). **Run these after any JDWP code change** — they are the regression test suite for the debug backend.
- **Mauve tests**: `tests/mauve/run_mauve.sh` (autonomous, no serial; default `tests/mauve/fast.txt`). **When an issue fix makes a Mauve testlet pass, add it to `tests/mauve/fast.txt` (or `slow.txt` if >= 3 s)** — see `tests/mauve/AGENTS.md`.
- **Indy probes**: `tests/indy/run.sh` (reboots or reuses the VirtualBox VM, uploads probe classes over the serial console, runs them, prints PASS/FAIL per probe; see `tests/indy/AGENTS.md`). **These are diagnostic, not a regression gate**: as of 2026-12 the invokedynamic path is partially implemented — the first lambda link in a VM usually NPEs and later attempts can wedge the VM (see `tests/indy/AGENTS.md` for the current status and open failure modes).

## Boot Testing

1. Build: `sh build.sh cd-x86-lite` (32-bit), `cd-x86_64-lite` (64-bit), or `cd-x86-combined-lite` (both)
2. Run: VirtualBox or QEMU (`qemu-system-x86_64 -cdrom all/build/cdroms/jnode-x86-combined-lite.iso -m 1G -nographic`)
3. Check logs for crashes
4. VirtualBox note: 64-bit requires Long Mode and PAE enabled (`vboxmanage modifyvm <vm> --long-mode on --pae on`)

## Code Style

- **File encoding**: US-ASCII
- **Java target**: 1.7 (`java.source`/`java.target` in `all/build.xml`) -- Java 7 features (diamond, strings in `switch`, multi-catch, try-with-resources) are in favour where they make sense; lambdas and method references are Java 8 and still off-limits
- **Formatting**: Use `jnode-eclipse-formatter-settings.xml`

## Constraints

- Never commit unless explicitly requested
- Never push force to main/master
- Don't commit secrets or credentials

## Commit attribution (all agents, any harness)

`.github/hooks/prepare-commit-msg` appends an `Assisted-by: <model>` trailer to
commits. `.github/AGENTS.md` holds the full source precedence.

If you are **not** OpenCode (Kilo Code, another harness, a wrapper): export
`ASSISTED_BY=<provider>/<model>` before committing. The OpenCode-specific
sources are gated on `OPENCODE_SESSION_ID` and will not fire here, so without
that variable your commits carry no trailer. A missing trailer is deliberate -
it is preferred over crediting the wrong agent.

## Key Files

- `all/conf/default-plugin-list.xml` - Default plugins
- `all/conf/full-plugin-list.xml` - Full plugin set
- `jnode.properties` - Build configuration

## Documentation

- **Wiki Repository**: `https://github.com/LSantha/jnode_ai.wiki.git`
- **Initialization**: The wiki is a separate, gitignored repository. If the `.wiki/` directory is missing, you MUST run:
  `git clone git@github.com:LSantha/jnode_ai.wiki.git .wiki`
- **Persistence Rule**: Any changes made to the `.wiki/` directory MUST be manually pushed using `git push` from inside that directory. The OpenCode auto-push mechanism DOES NOT cover the `.wiki` folder.
- **Reporting**: After a successful push, always provide the URL to the updated wiki page in your final issue comment.
- **Wiki schema**: See `WIKI_SCHEMA.md` for structure and maintenance rules
- **Skills**: Check the `.opencode/skills/` directory. Each skill auto-loads when its `description:` matches the current task — `jnode-issue-resolver` for issue/PR work woken by `.github/workflows/opencode.yml`, `filesystem-debug` for filesystem bug diagnosis, `jnode-qemu`/`jnode-vbox` for VM boot testing, `jnode-serial` for the agent console/KDB transport, `update-wiki` for wiki spoke pages. Each is also invokable on demand by name.
- **LLM agents**: follow the Wiki Knowledge Retrieval Protocol to locate relevant wiki pages for your task

### Wiki Knowledge Retrieval Protocol
You have access to a Karpathy-style wiki. This consists of highly compressed, factual, and interlinked markdown files. Follow these strict rules to query and use it efficiently:

*   **Greedy Keyword Search:** Run initial searches using single, high-density keywords rather than natural language questions.
*   **Follow Markdown Links:** If a retrieved page contains file links (e.g., `[[topic-b]]`), proactively read those linked files to gather complete context.
*   **Prioritize Code Blocks:** Treat syntax examples and raw code snippets within the wiki as the definitive ground truth for implementation.
*   **Exact Terminology:** Reuse the exact variable names, directory paths, and technical terms found in the wiki. Do not paraphrase.
*   **No Structural Assumptions:** The wiki is flat and fluid. Do not assume a hierarchical folder structure unless explicitly documented.
*   **Synthesize, Don't Exploded:** Match the wiki's tone. Provide dense, factual answers. Eliminate conversational filler and introductory fluff.
