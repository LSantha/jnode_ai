# L2 boot/debug tools

Host-side helpers for L2 debugging, moved out of the gitignored
`local/l2boot-tools/` on 2026-12-12. Sources are tracked; compiled classes
are not. Build them once with:

```sh
bash tests/l2oracle/tools/build.sh     # writes tools/classes/ (gitignored)
```

Per-machine settings (JDK, classlib) come from `tests/l2oracle/env.sh` when
present, else the JDK on `PATH` and the tracked `all/lib/classlib.jar`.

## Boot-crash attribution (the reason this directory exists)

When an L2-compiled kernel panics, the KDB log has an EIP and raw fault
bytes, not a Java stack. These regenerate boot-image-identical L2 codegen
and match the bytes to name the method/offset:

```sh
bash tests/l2oracle/tools/kdb_eip.sh <kdb-log> <class> <method> [sigfilter]
# e.g. ... /tmp/jnode/vbl2/boot.log org.jnode.vm.scheduler.MonitorManager monitorEnter
```

`kdb_eip.sh` builds the classes on demand, regenerates the method with
`BinDump ... resolve`, and prints the matching code window. A match is an
attribution; no match means try the next candidate (short byte patterns
repeat across methods -- see GH #652).

| Tool | Role |
|---|---|
| `BinDump` | Compile one method to raw x86 (SSA dump + binary), `resolve` mode for boot-image-identical output. |
| `EipMatch` | Sweep methods and match a fault byte pattern (the bulk form of the kdb_eip.sh search). |
| `BulkDump`, `BulkMatch` | The same, over many classes/methods. |
| `L1aDump` | L1A codegen for the same method -- the L2-vs-L1A comparison. |
| `CensusDump` | Dump a whole corpus of methods for offline inspection. |
| `SeqDump`, `TIBDump`, `XTableDump` | Sequenced/TIB/exception-table structural dumps. |
| `Rep` | Thin wrapper that re-invokes the tracked `org.jnode.vm.compiler.ir.L2Dump`. |

## Which dumper to use

- **`org.jnode.vm.compiler.ir.L2Dump`** (in `core/src/test`, built by the host
  gates): SSA and assembly text for one method. Use it while iterating on
  codegen.
- **`BinDump`/`EipMatch`** (here): boot-image-identical *binary* emission and
  fault-byte matching. Use them when you have a crash, not when you are
  reading IR.

## Low-level guest helpers

| File | Role |
|---|---|
| `qemu_gdb.sh` | Boot the lite ISO in QEMU with a gdb stub (`:1234`) and monitor socket. |
| `qemu_tb.sh` | Same with `-d in_asm,exec` translation-block logging. |
| `gdbcmds` | Example gdb command file for the stub (breakpoints + logging). |
| `watch_word.sh` | Poll a guest word through the QEMU monitor across a failure window. |
| `diag.patch` | Historical diagnostic patch (scheduler/codegen instrumentation); kept for reference, not for application. |

These QEMU helpers predate the `jnode-qemu`/`jnode-vbox` skills; prefer those
skills for normal boot work and use these only when you need a gdb stub.
