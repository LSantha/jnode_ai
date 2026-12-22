# indy probes

Smoke probes for the `invokedynamic` / `java.lang.invoke` support in the VM,
run on a live JNode VM (not mocked, not the host JVM). They exercise:

- `HandleProbe` – plain `MethodHandle` lookups + invokes via the erased
  `(Object[])Object` calling convention (`invokeExact(Object[])` through the
  erased native). No lambda bootstrap.
- `MetaProbe` / `MetaProbe2` / `MetaProbe3` – explicit `LambdaMetafactory.metafactory`
  calls (the same path `javac` emits for a lambda), plus a bridge-method case.
- `IndyProbe2` – lambdas and method references compiled by javac to real
  `invokedynamic` sites (instance/static, capturing/non-capturing, void and
  value-returning SAMs).
- `IndyVoidProbe` – void-returning SAM through the indy trampoline.
- `LambdaStress` – lambdas in a hot loop + an exception thrown through the
  lambda call path.
- `GenericProbe` – generic/erased SAM through a real javac indy site
  (`altMetafactory` bridges).
- `ClinitProbe` – failing `<clinit>` must yield `ExceptionInInitializerError`
  once, then `NoClassDefFoundError` (JVMS 5.5).

## Running

```sh
tests/indy/run.sh             # reuse the running VM if possible, else boot the ISO
tests/indy/run.sh --fresh     # power off the VM and boot the ISO from scratch
tests/indy/run.sh --no-reboot # never touch VM power state; fail if shell is down
```

The runner builds the probes with the host `javac` (`-source/-target 8`),
boots or reuses the VirtualBox VM (`VM_NAME`, default `JNode7-validate`),
uploads the `.class` files to the guest ramfs at `/jnode/indy` over the serial
console (base64 over the serial agent — no network dependency), runs each
probe via the guest `java` command and checks the printed markers.

`/jnode` is a ramfs: the classes vanish on reboot, so the runner re-uploads
them every run. If a probe wedges the VM, the runner power-cycles it and
re-uploads before continuing with the remaining probes.

Results and logs land in `tests/indy/results/<timestamp>/<probe>.log`; the
script exits non-zero if any probe fails.

Prerequisites: a built ISO (`sh build.sh cd-x86-lite`), VirtualBox, and the
serial-agent skill (`.opencode/skills/jnode-serial/`).

## Observed status (2026-12-22, after probe fixes + clinit erroneous-state fix)

**All probes pass on a fresh boot** (2026-12-22 run, `results/20261222-075941`):

```
HandleProbe   PASS
MetaProbe     PASS
MetaProbe2    PASS
MetaProbe3    PASS
IndyProbe2    PASS
IndyVoidProbe PASS
LambdaStress  PASS
GenericProbe  PASS
ClinitProbe   PASS
```

What was fixed to get here:

1. **MetaProbe/MetaProbe2 were invalid probes.** They passed
   `samMethodType=(Object)Object` for an interface declaring `apply(int)int`
   and called the target through erased `invokeExact(Object[])`. The
   generated lambda class then only implements `apply(Object)Object`, so
   interface dispatch hits the abstract stub (`AbstractMethodError`) — the
   host JVM rejects the same probes with `WrongMethodTypeException`. The
   probes now pass the correct SAM type and use `invokeWithArguments`.
2. **Failing `<clinit>` poisoned the class.** `VmType.doInitialize` never
   cleared `INITIALIZING` (and had no erroneous state), so after a clinit
   failure later active uses silently proceeded with half-written statics.
   It now marks the type erroneous (shared and isolated state) and later
   uses throw `NoClassDefFoundError`, per JVMS 5.5 (`ClinitProbe` covers
   this: first use `ExceptionInInitializerError`, second `NoClassDefFoundError`).
3. Earlier blockers, fixed in the salvaged stack-walking work: null-context
   guard in the `AccessController` native bridge, bounded stack walks, and
   `VmThread.getStackTrace` no longer dying on walker faults.

Remaining known limitations (not covered by these probes):

- L2 still rejects `invokedynamic`; L1a/L1b compile it via trampolines.
- `Unsafe.defineAnonymousClass` is unsupported; species/lambda classes use
  `Unsafe.defineClass` instead.
- Erased `MethodHandle.invokeExact` does not enforce exact type equality
  (by design on JNode — it behaves like `invoke`).

`java.util.function.*` does not exist in this classlib, so probes use
hand-written SAM interfaces (including the generic `GenericProbe.Fn<T>`).

When you change the indy implementation: rebuild (`sh build.sh cd-x86-lite`),
then `tests/indy/run.sh --fresh`.

## Files

- `probes/*.java` — probe sources (JDK 8 bytecode)
- `build/` — compiled probe classes (generated, git-ignored)
- `results/` — per-run logs from `run.sh` (generated, git-ignored)
- `run.sh` — harness: builds, boots/reuses the VM, uploads classes, runs probes, reports

Probe artifacts are uploaded to the guest ramfs at `/jnode/indy`; they vanish
on reboot. The guest shell, serial agent (`inv1` by default), and
`SerialConsolePlugin` must be working in the ISO for this to function.
