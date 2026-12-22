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

## Observed status (2026-12-22, salvaged stack-walking tree)

**The probes characterize a partially working indy implementation; they are
not yet a green gate.** Latest measured run (fresh boot, salvaged
stack-walking changes + `NativeAccessController` null guard):

```
HandleProbe   PASS
MetaProbe     FAIL  (AbstractMethodError inside metafactory via erased invokeExact)
MetaProbe2    FAIL  (AbstractMethodError on lambda apply via erased invokeExact)
MetaProbe3    PASS  (invokeWithArguments path)
IndyProbe2    PASS
IndyVoidProbe PASS
LambdaStress  PASS
```

The suite now completes in one boot without wedging or rebooting the VM.
Remaining failure mode:

1. **Erased-`invokeExact` lambda dispatch throws `AbstractMethodError`.**
   Probes that obtain the metafactory target through the erased
   `invokeExact(Object[])` form (`MetaProbe`, `MetaProbe2`) fail when the
   forwarding handle dispatches to an abstract-method stub. The same probes
   pass through `invokeWithArguments` (`MetaProbe3`), and real `invokedynamic`
   lambdas (`IndyProbe2`, `IndyVoidProbe`, `LambdaStress`) work end-to-end.
2. Earlier failure mode (fixed here, kept for history): the first indy link
   in a VM threw `NullPointerException` from
   `InnerClassLambdaMetafactory.<clinit>` because the native access-controller
   bridge dereferenced a null `AccessControlContext`; the poisoned walker
   could then panic the VM (`Real panic: getStackTrace`) or wedge it. The
   null guard plus the salvaged stack-walking hardening (bounded walks,
   `inException` always cleared, empty trace instead of `Unsafe.die`) removed
   the wedge/panic. Note `VmType.doInitialize` still never clears
   `INITIALIZING` on the exception path — irrelevant while clinit succeeds,
   but a latent trap for any future clinit failure.
3. `java.util.function.Function` and friends do **not** exist in this classlib
   (JDK 7-era), so the probes use hand-written SAM interfaces. Anything
   importing `java.util.function` cannot run here.
4. The AWT desktop boots and paints on this same tree.

What works: constant-pool parsing of `CONSTANT_InvokeDynamic` /
`BootstrapMethods` (`ClassDecoder`, `VmCP`), indy trampoline generation and
linkage (`InvokeDynamicSupport`), `LambdaMetafactory` spinning via ASM +
`Unsafe.defineClass`, the LambdaForm interpreter, and `invokeWithArguments`
dispatch. Erased `invokeExact` forwarding dispatch is the open bug.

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
