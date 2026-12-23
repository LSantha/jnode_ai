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
- `DefaultProbe` – interface default methods: pure-default dispatch,
  `Interface.super.` invokespecial, static interface methods, diamond override.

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

To exercise the L2 compiler specifically (it is registered as the test
compiler): add the probe dir to the guest classpath
(`classpath --add file:///jnode/indy/`), run the probe once via `java`
(links the type), then `compile --test --level 0 <ProbeClass>` installs
L2 code over the L1A code; a second `java` run executes it.

## Observed status (2026-12-22, after probe fixes + clinit erroneous-state fix)

**All probes pass on a fresh boot** (2026-12-23 run, `results/20261223-065013`):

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
DefaultProbe  PASS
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

- L2 `invokedynamic` works on the minimal path: `IRGenerator` lowers it
  (and signature-polymorphic sites, via generated poly trampolines in
  `InvokeDynamicSupport`) to static trampoline calls, same as L1. Verified
  three ways: force-compiled with `compile --test` on a booted L1A VM, and
  natively on a pure L2/L2 image (AOT=L2, JIT=L2, no fallback) in
  VirtualBox — `IndyProbe2`, `DefaultProbe`, `PolyProbe` and `ClinitProbe`
  all pass there. At AOT bootimage time (host-side, not running the VM)
  indy/poly methods still fail to compile and are left to the JIT stub,
  as before.
- Interface **default methods** work since 2026-12-23: `invokevirtual` on a
  concrete receiver resolving to an interface default now dispatches via
  the IMT in L1A/L1B/L2 (previously it used the interface method's
  meaningless TIB offset and faulted). Conflicting-default diamond
  resolution follows first-found interface order; javac rejects such
  classes at compile time, so this only affects hand-crafted classfiles.
- Java 8 runtime gaps beyond invoke (initial functional support):
  TLS 1.2 exists but is not the JSSE default and is untested end-to-end on
  JNode; LambdaForm dispatch is interpreter-only (performance, see the
  `defineAnonymousClass` record below); `java.time`/`java.util.stream`/
  `java.util.function`/`Optional`/`CompletableFuture` are classlib imports
  whose runtime prerequisites (default methods, lambdas, FJP) now work.
- `Unsafe.defineAnonymousClass` is unsupported (see decision record below);
  species/lambda classes use `Unsafe.defineClass` instead.
- Erased `MethodHandle.invokeExact` does not enforce exact type equality
  (by design on JNode — it behaves like `invoke`).

`java.util.function.*` does not exist in this classlib, so probes use
hand-written SAM interfaces (including the generic `GenericProbe.Fn<T>`).

When you change the indy implementation: rebuild (`sh build.sh cd-x86-lite`),
then `tests/indy/run.sh --fresh`.

## Decision record: `Unsafe.defineAnonymousClass` (2026-12-23)

**Decision: keep unsupported. It is not required for the Java 8 migration.**

Upstream JDK 8 uses anonymous classes in three places, all currently
bypassed by `@vm-specific` divergences in the classlib invoke tree (the
same convention as the `NativeMethodHandle` transplants):

| Upstream use | JNode status |
|---|---|
| Species classes (`BoundMethodHandle$Species_*`) | `Unsafe.defineClass` with a real name |
| `MethodHandleImpl$BindCaller` injected invoker | Direct argument-adapter binding (stack-walk caller resolution makes the template unnecessary) |
| Compiled LambdaForms (`prepare`/`compileToBytecode` → `InvokerBytecodeGenerator` → `defineAnonymousClass` with CP patches) | Disabled; forms run in the interpreter (`compileToBytecode()` returns null, predefined `invoke_*` NamedFunction invokers) |

Consequences and triggers to revisit:

- A pristine JDK 8 invoke sync that drops these bypasses breaks at runtime:
  LambdaForms try to compile themselves after `COMPILE_THRESHOLD` (default
  30) invocations and hit the `UnsupportedOperationException` stub.
  **Migration rule: carry the `@vm-specific` bypasses forward explicitly.**
- The expensive part of a real implementation is not anonymous naming
  (host loader/package, enclosing class, non-discoverable name) but
  **constant-pool patching**: generated invoker bytecode references live
  `MethodHandle` objects injected into CP entries, which `ClassDecoder`/
  `VmCP` and the compiler's `ldc`/invoke resolution would all need to
  materialize. That is invasive VM work for a performance feature.
- Benefit would be compiled LambdaForms (method-handle dispatch speed).
  Revisit only if profiling shows interpreter dispatch is the bottleneck
  for Java 8 workloads, or if a sync reintroduces a live call site.
- A partial `patches == null` shim (named synthetic `defineClass` in the
  host loader) was considered and rejected: generated invoker classfiles
  use placeholder names that would collide, and no current caller needs it.


## Files

- `probes/*.java` — probe sources (JDK 8 bytecode)
- `build/` — compiled probe classes (generated, git-ignored)
- `results/` — per-run logs from `run.sh` (generated, git-ignored)
- `run.sh` — harness: builds, boots/reuses the VM, uploads classes, runs probes, reports

Probe artifacts are uploaded to the guest ramfs at `/jnode/indy`; they vanish
on reboot. The guest shell, serial agent (`inv1` by default), and
`SerialConsolePlugin` must be working in the ISO for this to function.
