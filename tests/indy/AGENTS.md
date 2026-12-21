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

## Observed status (2026-12-19/20, current tree)

**The probes reproduce VM bugs, they do not currently gate a green build.**
Latest measured run (fresh boot, current HEAD tree):

```
HandleProbe   PASS
MetaProbe     FAIL  (first indy link in the boot → clinit NPE, VM survived)
MetaProbe2    FAIL  (VM wedged inside metafactory — had to power-cycle)
MetaProbe3    FAIL  (fresh boot after reboot → clinit NPE again)
IndyProbe2    PASS  (after a failed link earlier in the same boot)
IndyVoidProbe PASS
LambdaStress  PASS
```

Pattern that holds every time so far:

1. **The first `invokedynamic` link in a fresh VM always throws.**
   `InnerClassLambdaMetafactory.<clinit>` calls
   `AccessController.doPrivileged(action, null)`; the native bridge
   (`NativeAccessController.doPrivileged(action, context)`) dereferences
   `context.getVmContext()` without a null check. A null-guard removes that
   specific NPE, but the failed clinit leaves `VmType`'s `INITIALIZING` bit
   set forever (`VmType.doInitialize` never clears it on the exception path),
   so subsequent initialization of that class is a no-op and the class is used
   half-initialized.
2. **The wedge is timing-dependent.** After the first failed link, one boot
   hung on the *second* metafactory call (`MetaProbe2`, 0% CPU, serial
   silent, required poweroff), another boot survived several subsequent links.
   With the null-guard applied instead, the first link proceeds further and
   the VM dies with `Real panic: getStackTrace` — the exception walker NPEs
   inside `VmStackReader.getCompiledCode` while building the trace for the
   exception thrown out of the lambda path. See also the
   `Exception in getStackTrace` handler in `VmThread.getStackTrace`
   (`Unsafe.die("getStackTrace")`).
3. Because of (1)+(2) the suite is **not** a regression gate yet. It is a
   characterization harness: it exists to demonstrate these bugs and to verify
   the fix once landed. Expect a fresh boot to fail the first probe that
   links a lambda, and expect the suite to leave the VM in an unusable state;
   the runner reboots the VM between probes when a probe wedges.

4. `java.util.function.Function` and friends do **not** exist in this classlib
   (JDK 7-era), so the probes use hand-written SAM interfaces. Anything
   importing `java.util.function` cannot run here.
5. HandleProbe exercises only the erased `(Object[])Object` calling
   convention (the only one the trampoline emits for `invokeExact`), which is
   why it survives while real lambda bootstrapping does not.
6. The AWT desktop boots and paints on this same tree; the indy failure is
   independent of it (different subsystems, same VM).

What *is* believed to work: constant-pool parsing of `CONSTANT_InvokeDynamic`
/ `BootstrapMethods` (`ClassDecoder`, `VmCP`), the indy trampoline generation
and linking path (`InvokeDynamicSupport` — bootstrap runs, call sites link),
the erased `MethodHandle.invokeExact` dispatch, and the LambdaForm
interpreter. Once the clinit/wedge issue is fixed these probes are expected
to pass without other changes.

When you change the indy implementation: rebuild (`sh build.sh cd-x86-lite`),
then `tests/indy/run.sh --fresh`. Until the status above says otherwise, a
green run means "probes happened to pass after a lucky first link", not "the
feature is correct".

## Files

- `probes/*.java` — probe sources (JDK 8 bytecode)
- `build/` — compiled probe classes (generated, git-ignored)
- `results/` — per-run logs from `run.sh` (generated, git-ignored)
- `run.sh` — harness: builds, boots/reuses the VM, uploads classes, runs probes, reports

Probe artifacts are uploaded to the guest ramfs at `/jnode/indy`; they vanish
on reboot. The guest shell, serial agent (`inv1` by default), and
`SerialConsolePlugin` must be working in the ISO for this to function.
