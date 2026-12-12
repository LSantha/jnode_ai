# JNode L2 (SSA) Compiler — Deep-Dive Design Document

**Theory, algorithms, code map, optimization proposals, code-generator completion plan, code anchors, testing & validation plan**

| Field | Value |
|---|---|
| Status | Implementation in progress on branch `L2-MuseSpark-1.3` — CG-0…CG-4f + Extra + review + lmul/div/rem, checker retired (53 host tests green, zero rejections). No merge, no production behavior change (L2 remains test-only). |
| Scope | `core/src/core/org/jnode/vm/compiler/ir/**`, `core/src/core/org/jnode/vm/x86/compiler/l2/**`, plus `AbstractX86Compiler`, `X86CompilerHelper`, `X86StackFrame`, L1A/L1B comparands |
| Code revision pinned for all line numbers | `a4625cf78c9674a04bef5f9fa68d6248ee450865` (`origin = git@github.com:LSantha/jnode_ai.git`) |
| Remote blob base for validation | `https://github.com/LSantha/jnode_ai/blob/a4625cf78c9674a04bef5f9fa68d6248ee450865/` |
| Host JDK in this workspace | `java 1.6.0_45` (matches JNode Java 1.6 target) |
| Goal | A document a lower-grade LLM can implement from: make L2 **clearly superior to L1A and L1B** in code quality while staying correct, with host-JDK testability and fast live-JNode validation |
| Non-goals | Changing L1A/L1B, changing the build, committing code |

> **How to validate any `file:line` below.** Append the path to the blob base, e.g.
> `core/src/core/org/jnode/vm/x86/compiler/l2/X86Level2Compiler.java:168`
> → `https://github.com/LSantha/jnode_ai/blob/a4625cf78c9674a04bef5f9fa68d6248ee450865/core/src/core/org/jnode/vm/x86/compiler/l2/X86Level2Compiler.java#L168`.
> Line numbers were read at the pinned commit; the working tree at authoring time had only unrelated modifications (`all/conf/x86/menu*.lst`, `CommandLineInstaller.java`). If a link drifts by a few lines, search the named method.

---

## Table of contents

1. [Executive summary](#1-executive-summary)
2. [Reading guide & conventions](#2-reading-guide--conventions)
3. [Where L2 lives in JNode](#3-where-l2-lives-in-jnode)
4. [Pipeline overview (the intended algorithm in 30 lines)](#4-pipeline-overview-the-intended-algorithm-in-30-lines)
5. [Bytecode → basic blocks (IRBasicBlockFinder)](#5-bytecode--basic-blocks-irbasicblockfinder)
6. [Blocks (IRBasicBlock)](#6-blocks-irbasicblock)
7. [Bytecode → quads (IRGenerator stack simulation)](#7-bytecode--quads-irgenerator-stack-simulation)
8. [CFG, dominance, dominance frontiers (IRControlFlowGraph)](#8-cfg-dominance-dominance-frontiers-ircontrolflowgraph)
9. [SSA construction (intended Cytron-style algorithm vs actual code)](#9-ssa-construction-intended-cytron-style-algorithm-vs-actual-code)
10. [Existing intra-procedural optimizations (pass 2 / pass 3 / DCE)](#10-existing-intra-procedural-optimizations-pass-2--pass-3--dce)
10B. [Impact analysis of the existing optimizations](#10b-impact-analysis-of-the-existing-optimizations-per-pass-with-worked-examples)
11. [Quad catalogue (complete)](#11-quad-catalogue-complete)
12. [Operands, variables, constants, locations](#12-operands-variables-constants-locations)
13. [Liveness, live ranges, linear-scan allocation](#13-liveness-live-ranges-linear-scan-allocation)
14. [Code-generator architecture](#14-code-generator-architecture)
15. [GenericX86CodeGenerator emit reference (per quad family)](#15-genericx86codegenerator-emit-reference-per-quad-family)
16. [Calling convention, stack frame, safepoints, GC maps](#16-calling-convention-stack-frame-safepoints-gc-maps)
17. [Long / float / double handling](#17-long--float--double-handling)
18. [L1A vs L1B vs L2 (why L2 is quarantined today)](#18-l1a-vs-l1b-vs-l2-why-l2-is-quarantined-today)
19. [Gap & bug inventory (complete)](#19-gap--bug-inventory-complete)
20. [Proposed advanced optimizations OPT-01…OPT-14](#20-proposed-advanced-optimizations-opt-01opt-14)
20B. [OPT impact evaluation & effort estimates](#20b-opt-impact-evaluation--effort-estimates--deep-dive)
21. [Code-generator completion outline (phases CG-0…CG-7)](#21-code-generator-completion-outline-phases-cg-0cg-7)
22. [Implementation code anchors ANCHOR-L2-001…](#22-implementation-code-anchors-anchor-l2-001)
23. [Testing on the host JDK (correctness as implementation progresses)](#23-testing-on-the-host-jdk-correctness-as-implementation-progresses)
24. [Fast validation on live JNode](#24-fast-validation-on-live-jnode)
25. [Specifications & documentation (linked)](#25-specifications--documentation-linked)
26. [Appendices](#26-appendices)

---

## 1. Executive summary

JNode's **L2 (`X86Level2Compiler`)** is the only SSA-based optimizing backend in the tree. Its *intended* algorithm is a classical, small, ahead-of-time (AOT) optimizing pipeline:

1. Split bytecode into basic blocks (**IRBasicBlockFinder**).
2. Translate stack bytecode to register-style **quads** with symbolic stack simulation (**IRGenerator**).
3. Build the CFG, compute **dominators** (Cooper–Harvey–Kennedy iterative idom), **dominance frontiers**, **dominated sets** (**IRControlFlowGraph**).
4. Convert to **SSA**: unpruned φ-placement at DF join points + dominator-tree renaming with per-variable stacks (**constructSSA**, **SSAStack**, **PhiOperand**).
5. Run local/global cleanups: **constant folding + copy/constant propagation** (`doPass2`), **iterative use-count DCE** (`removeUnusedVars`), **φ-deconstruction to copies** (`deconstrucSSA`), **single-use same-block copy collapse** (`removeDefUseChains`), dense **address fixup**.
6. Compute **liveness** (`computeLiveness`), build **live ranges**, run a **linear-scan register allocator** (Poletto–Sarkar style) over 3 GPRs, spill the rest to the EBP frame.
7. **Emit x86** per quad via a large `Mode`-dispatched backend (**GenericX86CodeGenerator** + **FPX86CodeGenerator**), framed by **X86StackFrame** (prolog/epilog, overflow check, exception stubs, sync code).

That is a sound textbook design (Cytron et al. for SSA; Cooper et al. for dominance; Poletto & Sarkar for linear scan). **The implementation is incomplete**, which is why L2 is quarantined in `getTestCompilers()` and never selected for production (`VmX86Architecture` defaults to `L1A`). Concretely:

- The **support checker** (`L2ByteCodeSupportChecker`) rejects ~80 bytecode/magic kinds: all field/static access, all `invokevirtual/special/interface`, all array load/store, most stack shuffles, `lcmp/fcmp/dcmp`, both switches, `jsr/ret`, `monitor*`, `athrow/new/*array*`, `ldc Class`, and the `long/double` ALU — so L2 only compiles primitive-`int/float` test methods today (the `PrimitiveTest` corpus).
- The **backend** has matching holes: `ConstantString`, `Checkcast`, `Instanceof` are TODO no-ops; magic is an empty stub; there is **no inliner**, **no GC-map iterator** (`null`), **no SSE**, `long/double` only in the `SSS` (stack-stack-stack) mode, and several real bugs (§19: `LiveRange.interferesWith` uses OR instead of AND; `computeDominatedBlocks` only links two levels; `fRem` computes `/` not `%`; `SpecialCallAssign` uses `ESP` where siblings use `EBP`; `LADD/LSUB SSS` reads the wrong LSB displacement; float `FREM` corrupts the x87 stack with `FFREE`).
- The **algorithmic core that *is* present is the valuable part**: the SSA/linear-scan skeleton is correct enough that finishing the backend + adding a standard optimization ladder (§20) yields a compiler that can beat L1A/L1B (which are single-pass template compilers with only virtual-stack peepholing) on straight-line integer code, loops, and call-heavy code once inlining + regalloc improvements land.

**Recommended build order** (details in §21–§22):

- `CG-0` test harness first (host-JDK differential testing, §23) — every later phase must be green before moving on.
- `CG-1` correctness fixes (§19 bugs) — small, high-leverage.
- `CG-2…CG-4` backend completion (int → long/float → objects/arrays/fields/calls/switches/exceptions) by deleting checker rejections one family at a time.
- `CG-5` runtime integration (magic, GC maps, safepoints at calls, 64-bit paths).
- `CG-6` optimization ladder (`OPT-01…OPT-14`, §20) — GVN, LICM, strength reduction, branch/switch opts, inlining, coalescing/spill improvements, SSE.
- `CG-7` promotion: benchmarks vs L1A/L1B, then flip the default.

**What “clearly superior than L1A and L1B” means operationally** (§18, §24): smaller and/or faster code on agreed benchmarks (loop-heavy `PrimitiveTest`-style methods first, then `spec`-style call-heavy methods once inlining exists), with zero regressions on host differential tests + JDWP/live-boot smoke tests, correct GC maps, and correct exception/monitor semantics.

---

## 2. Reading guide & conventions

### 2.1 Multi-level description contract

Every major subsystem is described at **four levels**, so implementers with different capacities can all use this document:

- **L0 — one sentence.** What it is.
- **L1 — pipeline role.** Inputs, outputs, where it sits in `doCompile`.
- **L2 — algorithm.** Numbered steps + pseudocode + invariants.
- **L3 — code map.** Exact file:line anchors, method inventory, quirks/bugs, and copy-paste-ready patch sketches (§22).

If you are a lower-grade implementer: read L0+L1, then jump to the **anchor** in §22 for your task, then come back to L2 only if the anchor’s “why” is unclear.

### 2.2 Notation

- `V_n` = variable with `index=n`; `V_n_k` = version with `ssaValue=k` (rendered in dumps as `l3_2`, `s5_1`, `a0_0`, `e12_0`).
- `addr` = dense quad address *after* `fixupAddresses` (0…N-1). `bcAddr` = original bytecode offset (preserved in `Quad.byteCodeAddress`).
- `Mode` triples like `SSS`, `RCR` describe `(lhs, rhs1, rhs2)` addressing modes: `R` = register, `C` = constant, `S` = stack slot (`[EBP+disp]`).
- `SR1` = `EAX` scratch; `AAX/ABX/ACX/ADX/SP/BP/STATICS` = mode-abstracted registers from `X86CompilerHelper` (EAX/EBX/ECX/EDX/ESP/EBP/EDI in 32-bit, RAX/…/RDI/R12 in 64-bit).
- Code anchors look like `ANCHOR-L2-007` and always cite `file:line` at the pinned revision.

### 2.3 Diagram conventions

ASCII flow diagrams use `──▶` for control flow and `──┤` for data flow. Mermaid is avoided (plain-text renders everywhere, including serial consoles).

---

## 3. Where L2 lives in JNode

### L0

L2 is an *experimental* x86 backend: selectable only as a test compiler, never as the production compiler.

### L1

```
VmX86Architecture ──┬── compilers[0] = X86StubCompiler
                    ├── compilers[1] = L1A | L1B        ◀── production (default L1A)
                    └── testCompilers = { …, L2 }       ◀── experiments only
```

### L2 — selection logic

`core/src/core/org/jnode/vm/x86/VmX86Architecture.java:143-176`:

```java
// ctor(int) defaults to "L1A"; ctor(int,String) accepts only L1A/L1B (case-insensitive)
compilers[0] = new X86StubCompiler(...);
compilers[1] = name.equals("L1B") ? new X86Level1BCompiler(...) : new X86Level1ACompiler(...);
// L2 only in testCompilers (line 174-175), exposed via getTestCompilers() (line ~238)
```

`core/src/core/org/jnode/vm/x86/compiler/l2/X86Level2Compiler.java:60-86`:

```java
static boolean canCompile(VmMethod m) {
    try { BytecodeParser.parse(m.getBytecode(), new L2ByteCodeSupportChecker()); return true; }
    catch (Exception e) { return false; }   // any rejected opcode ⇒ refuse
}
compileRuntime(...) { if (m.isNative()) throw ...; if (m.isAbstract() || canCompile(m)) super.compileRuntime(...); }
createBytecodeVisitor(...) { return null; } // L2 bypasses the L1 visitor path entirely
getMagic() → 0x8e | MAGIC_COMPILED          // X86CompilerConstants.java:108; L1A=0x3c, L1B=0x3d
createGCMapIterator() → null                // ◀── GC-unsound today (see §16.4)
getCompilerPackages() → { ir, ir.quad, x86.compiler, x86.compiler.l2 }
```

No `../../jnode.properties`, `all/conf/*plugin-list*.xml`, or `../../all/build.xml` reference selects L2 — verified by grep (comparand task). Promotion to production therefore means (a) finishing the backend, (b) proving superiority, (c) touching exactly one selection site + default.

### L3 — files that define “L2”

| Layer | Files |
|---|---|
| Driver | `x86/compiler/l2/X86Level2Compiler.java` (223 lines) |
| Support gate | `x86/compiler/l2/L2ByteCodeSupportChecker.java` (333 lines) |
| Backend | `x86/compiler/l2/GenericX86CodeGenerator.java` (5750 lines), `x86/compiler/l2/FPX86CodeGenerator.java` (235), `x86/compiler/l2/X86CodeGenerator.java` (43), `x86/compiler/l2/X86RegisterPool.java` (71), `x86/compiler/l2/X86StackFrame.java` (421), `x86/compiler/l2/MagicHelper.java` (28, stub) |
| Shared IR | `vm/compiler/ir/IRGenerator.java` (1423), `IRControlFlowGraph.java` (667), `IRBasicBlock.java` (385), `IRBasicBlockFinder.java` (376), `CodeGenerator.java` (535), `LinearScanAllocator.java` (195), `LiveRange.java` (87), operand/variable/location files, `ir/quad/*.java` (~45 types) |
| Manual harness | `vm/compiler/ir/IRTest.java` (338), `NativeTest.java` (255, stale), `PrimitiveTest.java` (465, corpus) |

---

## 4. Pipeline overview (the intended algorithm in 30 lines)

### L0

Bytecode ▶ blocks ▶ quads ▶ SSA ▶ optimize ▶ de-SSA ▶ allocate ▶ x86.

### L1 diagram

```
VmByteCode
  │  IRBasicBlockFinder (visitor pass 1: split + successors + try/handler edges)
  ▼
IRBasicBlock[]  (startPC/endPC, succ/pred, stackOffset, quad list, variables view)
  │  IRGenerator (visitor pass 2: symbolic stack simulation → un-renamed quads)
  ▼
CFG + quads (per-block Variable[] with shared indices; stackOffset propagated to successors)
  │  constructSSA  (placePhi at DF joins + dom-tree rename with SSAStacks)
  ▼
SSA quads (each def is V_n_k; joins are PhiAssignQuads)
  │  optimize (doPass2: fold + propagate) ─┤ Constant.java ALU
  ▼
  │  removeUnusedVars (iterative use-count DCE, calls/new kept)
  ▼
  │  deconstrucSSA (φ → copies in predecessor blocks)
  ▼
  │  removeDefUseChains (same-block single-use x=y collapse) + fixupAddresses (dense 0..N)
  ▼
  │  computeLiveVariables → LiveRange[] → LinearScanAllocator (3 GPRs, rest spilled)
  ▼
GenericX86CodeGenerator per live quad (Mode-dispatched x86) + X86StackFrame header/trailer
  ▼
NativeStream (machine code) + CompiledMethod
```

### L2 — `doCompile` pseudocode (annotated)

`X86Level2Compiler.java:168-213` (exact):

```java
CompiledMethod cm = new CompiledMethod(level);
if (method.isNative()) {
    cm.setCodeStart(os.getObjectRef(new Label(mangledName))); // link stub only
} else {
    helper     = new X86CompilerHelper(os, null, entryPoints, isBootstrap);
    helper.setMethod(method);
    stackFrame = new X86StackFrame(os, helper, method, entryPoints, cm);
    typeSizeInfo = ...;
    bc  = method.getBytecode();
    cfg = new IRControlFlowGraph(bc);                 // Finder + dominance (§8)
    irg = new IRGenerator(cfg, typeSizeInfo, loader); // stack simulator (§7)
    BytecodeParser.parse(bc, irg);                    // bytecode → quads
    initMethodArguments(method, stackFrame, tsi, irg); // pin args to EBP slots (§16)
    cfg.constructSSA();        // φ-place + rename (§9)
    cfg.optimize();            // q.doPass2() (§10)
    cfg.removeUnusedVars();    // DCE (§10)
    cfg.deconstrucSSA();       // φ → moves (§9.5)
    cfg.removeDefUseChains();  // copy collapse (§10)
    cfg.fixupAddresses();      // dense addresses (§9.6)
    x86cg = new X86CodeGenerator(method, os, bc.getLength(), tsi, stackFrame);
    live  = cfg.computeLiveVariables();
    ranges = getLiveRanges(live);      // new LiveRange(v) each
    lsa    = allocate(ranges);         // linear scan (§13)
    generateCode(x86cg, cfg, irg, lsa);// emitHeader; per live quad q.generateCode(cg); endMethod
}
return cm; // on RuntimeException/Error: log "ERROR in compilation of <fullName>" + rethrow
```

`generateCode` (`X86Level2Compiler.java:118-134`):

```java
cg.setSpilledVariables(lsa.getSpilledVariables()); // assigns EBP displacements (§13.4)
cg.emitHeader();                                   // stackFrame.emitHeader (§16)
for (b : cfg) for (q : b.getQuads())
    if (!q.isDeadCode()) q.generateCode(cg);       // virtual dispatch per quad class
cg.endMethod();                                    // stackFrame.emitTrailer
```

There is **no linearization pass**: emission order = CFG array order, intra-block = quad list order; labels are gap-filled by `checkLabel` (§15.1). This is correct only because quads stay in their home blocks and branches reference block addresses — a future trace-layout optimization (OPT-12) can reorder blocks for fall-through without changing semantics as long as `checkLabel`/successor edges are kept consistent.

---

## 5. Bytecode → basic blocks (IRBasicBlockFinder)

### L0

A pre-pass visitor that cuts the bytecode into basic blocks and wires CFG edges before any quad exists.

### L1

`core/src/core/org/jnode/vm/compiler/ir/IRBasicBlockFinder.java:37-376` (`extends BytecodeVisitorSupport implements Comparator<IRBasicBlock>`). State: `nextIsStartOfBB`, `currentBlock`, `opcodeFlags[]`, `branchFlags[]`, `blocks`, `branchTargets: List<int[]{from,to}>`, `COND=1`, `UNCOND=2`.

### L2 — algorithm

**Pass A — flag leaders** (`startMethod:129`, `startInstruction:324`, per-opcode visitors `~219-272`):

```
startMethod: alloc flag arrays len=bc.length
  currentBlock = startBB(0); currentBlock.setStackOffset(nLocals)
  for each exception handler h: startTryBlock(h.startPC); startException(h.handlerPC)
    // flags: F_START_OF_BASICBLOCK | F_START_OF_EXCEPTIONHANDLER | F_START_OF_TRYBLOCK
per instruction at addr a:
  opcodeFlags[a] |= F_START_OF_INSTRUCTION
  if (nextIsStartOfBB || isStartOfBB(a)): currentBlock = startBB(a); nextIsStartOfBB=false
  conditional branch (ifeq…ifnonnull, *return, athrow, ret):
      addBranch(target, COND)   // record {a,target}; endBB(COND)
  goto/tableswitch/lookupswitch: addBranch(target, UNCOND) per target
  jsr: addBranch(target, UNCOND) + record site (sub edge only; resume via ret edges, ANCHOR-L2-079); ret: endBB(UNCOND) + record (wired to resumes later)
addBranch(t,f): branchTargets += {curAddr,t}; endBB(f)   // endBB: nextIsStartOfBB=true
startBB(a): if not flagged: flag it + blocks += new IRBasicBlock(a) else lookup by startPC
```

**Pass B — materialize** (`createBasicBlocks:55`):

```
sort(blocks by startPC)
i=0; idx=0
while i < len:
  if isStartOfBB(i):
    start=i; nextIsSucc = !(branchFlags[i] & UNCOND)
    i++; while i<len && !isStartOfBB(i): nextIsSucc &= !(branchFlags[i] & UNCOND); i++
    bb=list[idx++]; bb.startPC=start; bb.endPC=i
    if (nextIsSucc && idx<len): bb.addSuccessor(list[idx])   // fall-through
    bb.isHandler = isStartOfException(start)
    i--
  i++
for [from,to] in branchTargets: findBB(from).addSuccessor(findBB(to))   // O(n²) linear scans
for each handler h: handlerBB=findBB(h.handlerPC); tryBB=findBB(h.startPC)
  for p in tryBB.preds: p.addSuccessor(handlerBB)   // NOTE: try *predecessors*, not try block itself
```

### L3 — quirks an implementer must know

1. **Exception edges are wired from try-predecessors** (`IRBasicBlockFinder.java` handler loop). Consequence: the handler block’s predecessor set is approximate; dominance patch-up in `doComputeDominance` (`IRControlFlowGraph.java:247+`, handler `idom` fix) compensates, but precise handlers need re-verification when you touch either routine (see ANCHOR-L2-003).
2. **`findBB` is linear** (`:120`); fine for ≤ hundreds of blocks, worth indexing if methods grow after inlining (OPT-09).
3. **`jsr/ret` use the CALL model** (JsrQuad/RetQuad, ANCHOR-L2-079): jsr splits to the subroutine only; ret blocks are wired to resume blocks for dataflow while emission flows via addresses. Implemented for non-javac bytecode; javac ≥1.5 never emits `jsr`.

---

## 6. Blocks (IRBasicBlock)

### L0

CFG node: PC range + ordered quad list + succ/pred + dominance metadata + variable view.

### L1

`core/src/core/org/jnode/vm/compiler/ir/IRBasicBlock.java:33-385`.

### L2 — fields & invariants

```
startPC, endPC                 // [startPC,endPC) in *bytecode* PCs until fixupAddresses rewrites them
quads: List<Quad>              // phis at head (add(PhiAssignQuad) inserts at 0), BranchQuad pinned last
successors / predecessors      // deduped; addSuccessor auto-adds predecessor
idominator                     // setIDominator also registers this in idom.dominatedBlocks
dominatedBlocks / dominanceFrontier
variables: Variable[]          // shared-index view; blocks inherit from idominator if null (lazy)
defList: List<Variable>        // distinct LHS vars defined in this block (placePhi input)
stackOffset                    // next-free simulated stack slot at block entry (lazy-inherit)
postOrderNumber                // from computePostOrder DFS over successors
```

Key methods:

| Method | Line | Behavior |
|---|---|---|
| `add(Quad)` | 170 | `addDef`; if last quad is a `BranchQuad` and new quad is not, insert at `n-1` (branches stay last — φ-moves from deconstruction land before the branch) |
| `add(PhiAssignQuad)` | 180 | dedup via `contains` (relies on `PhiAssignQuad.equals` = LHS equality), `addDef`, insert at **head** |
| `addDef` | 187 | track distinct defined `Variable` |
| `getVariables` / `getStackOffset` | 130/150 | lazy-inherit from `idominator`; throws `AssertionError` on NPE (i.e. unreachable/exception blocks without idom crash loudly — intentional) |
| `computePostOrder` | 265 | DFS over successors; global static counter (never reset — deterministic within one compilation, do not rely across compilations) |
| `contains(pc)` | 378 | `startPC <= pc < endPC` |

---

## 7. Bytecode → quads (IRGenerator stack simulation)

### L0

A single linear pass that simulates the JVM operand stack with `Variable` slots and emits one or more quads per bytecode.

### L1

`core/src/core/org/jnode/vm/compiler/ir/IRGenerator.java:160-1423` (`extends BytecodeVisitor`). Owns `variables[nLocals+maxStack]`, `stackOffset` (next free stack slot), `currentBlock` cursor, `address` (current bc offset), `TypeSizeInfo`, `VmClassLoader`.

```
slots: [0 .. nLocals) = locals (MethodArgument + LocalVariable)
       [nLocals .. nLocals+maxStack) = stack (StackVariable)
stackOffset: index of next free stack slot; push = emit quad with lhs=stackOffset then += cat
                                                       pop   = -= cat first, then read
```

Category-2 (`long`/`double`) occupies **2 slots** (`getCategory:1416`, `isCategory2:1420`).

### L2 — setup & block transitions

`IRGenerator(cfg,tsi,loader):172`: `iterator=cfg.iterator(); currentBlock=next()`.

`startMethod:182`:

```java
nArgs = getArgSlotCount(); nLocals = code.getNoLocals(); maxStack = code.getMaxStack();
stackOffset = nLocals;
variables = new Variable[nLocals + maxStack];
index = 0;
if (!static) variables[0] = new MethodArgument(REFERENCE, 0);           // this
for each formal: VmType → jvmType (non-primitive ⇒ REFERENCE);
    variables[index] = new MethodArgument(UNKNOWN); setTypeFromJvmType(...);
    index++; if (cat2) index++;                                          // skip half slot
for (i in [nArgs, nLocals)) variables[i] = new LocalVariable(UNKNOWN);
for (i in [0, maxStack)) variables[nLocals+i] = new StackVariable(UNKNOWN, nLocals+i);
currentBlock.setVariables(variables);   // ⚠ shared array reference, not a copy
```

`startInstruction(addr):221` (block transition + stack-offset recovery):

```java
this.address = addr;
if (addr >= currentBlock.endPC) {
    last = currentBlock; currentBlock = iter.next();
    if (currentBlock.isStartOfExceptionHandler()) {
        stackOffset = nLocals;
        currentBlock.setStackOffset(stackOffset);
        currentBlock.setVariables(variables.clone());   // handler gets fresh view
        stackOffset++;                                   // + ExceptionArgument (rewritten in doRename:565)
    } else if (last != currentBlock.idominator) {
        stackOffset = currentBlock.stackOffset;          // ternary/join fix: use recorded entry offset
    }
}
assert currentBlock.startPC <= addr < currentBlock.endPC;
```

`setSuccessorStackOffset:1361` — after every branch/goto/switch/return-shape change: `for succ : succ.setStackOffset(sp)`. This is the *only* join handling at this stage; real merging happens via φ-nodes in §9.

### L2 — per-opcode idioms (representative; all ~145 `visit_*` follow these)

**Constants** (`visit_aconst_null:268`, `iconst:275`, `lconst:283`, …):

```java
// iconst v:  ConstantRefAssignQuad(addr, blk, stackOffset, new IntConstant(v)); sp++
add(new ConstantRefAssignQuad(address, currentBlock, stackOffset, IntConstant(v))); stackOffset += 1;
// lconst v:  both slots typed LONG, sp += 2
```

**Loads/stores** (`iload:314`, `istore:387`, …):

```java
// iload i:  VariableRefAssignQuad(addr, blk, sp /*lhs*/, i /*rhs*/); sp++   (both INT)
// istore i: sp--; VariableRefAssignQuad(addr, blk, i /*lhs*/, sp /*rhs*/)
```

**Binary ALU** (`doBinaryQuad:1330`, used by `iadd:582` etc.):

```java
sCount = (DOUBLE || LONG) ? 2 : 1;
sp -= sCount; s1 = sp - sCount;
vars[s1].setType(t); vars[sp].setType(t);
bop = new BinaryQuad(addr, blk, s1 /*lhs=reuse s1 slot*/, s1, op, sp);
if (op in {LCMP, DCMPL, DCMPG}) sp -= 1;   // 4 slots in, 1 int out
return bop.foldConstants();                // Constant⊕Constant ⇒ ConstantRefAssignQuad
```

Special cases: `lshl/lshr:690,702` second operand is INT not LONG; `lushr:714` has a historic quirk (verify against JVM spec §2.11 when touching); `iinc:748` ⇒ `BinaryQuad(idx,idx,IADD,IntConstant(inc)).foldConstants()`.

**Branches** (`visitBranchCondition:1395`):

```java
unary:  s1 = sp-1; add(new ConditionalBranchQuad(addr, blk, s1, cond, target)); sp--;
binary: s1 = sp-2; s2 = sp-1; add(new ConditionalBranchQuad(addr, blk, s1, cond, s2, target)); sp-=2;
setSuccessorStackOffset();   // propagate surviving sp to all successors
```

**Calls** (`1022-1248`): resolve `VmMethodRef`, walk argument slots in reverse building `varOffs[]` (receiver at `[0]` for instance calls), `stackChange` per arg category (ref=1 slot):

```java
if (returnType == VOID) add(new *CallQuad(...));        // Virtual/Special/Static/Interface
else { add(new *CallAssignQuad(lhs=sp, ...)); sp += stackSlots(returnType); }
```

**Allocation / fields / misc** (`new:1250`, `newarray:1255`, `anewarray:1261`, `arraylength:1267`, `checkcast:1279`, `instanceof:1285`, `monitorenter/exit:1291/96`, `multianewarray:1301` sizes built in reverse, `athrow:1273` ⇒ `ThrowQuad(sp-1); sp=nLocals+1`, `getstatic:989` ⇒ `StaticRefAssignQuad(sp)+=cat`, `putstatic:997`, `getfield:1004` ⇒ `RefAssignQuad`, `putfield:1013` ⇒ `RefStoreQuad`, `ireturn:955` ⇒ `VarReturnQuad(sp-1)`, `return:985` ⇒ `VoidReturnQuad`).

**Stack shuffles** (implemented in generator, but *rejected by the checker* — see §18):

`dup:462`, `dup_x1:494`, `dup_x2:513` (form-1 only), `dup2:533` (separate long/int forms), `dup2_x1:553` (form-2 only) via chains of `VariableRefAssignQuad` + `fixType:470` (back-scan block for `LHS.equals(RHS)` to propagate known types into UNKNOWN dup temps). `dup2_x2:574`, `swap:578` throw; `jsr:1321`, `ret:1325` throw; `dup_x2`-cat2 / `dup2_x1`-non-form2 throw `IllegalArgumentException`.

### L2 — who does what in “bytecode → SSA”

| Stage | Owner | Versioning? φ? | Join handling |
|---|---|---|---|
| Bytecode → quads | `IRGenerator` | **No** — emits un-renamed `Variable(index)` quads | Only `stackOffset` propagation (`setSuccessorStackOffset` + Finder successors + `startInstruction` dominator fallback) |
| φ-placement + renaming | `IRControlFlowGraph.constructSSA:362` | **Yes** — `placePhiFunctions:501` + `renameVariables:514` | Full Cytron-style (intented; §9 details gaps) |

> Implementer rule: never add versioning/φ logic to `IRGenerator`. All SSA reasoning lives in `IRControlFlowGraph` + `SSAStack` + `PhiOperand` + `PhiAssignQuad`.

---

## 8. CFG, dominance, dominance frontiers (IRControlFlowGraph)

### L0

Owns the block array and all global analyses: post-order, iterative dominators, frontiers, dominated sets, SSA in/out, DCE, liveness aggregation, address fixup.

### L1

`core/src/core/org/jnode/vm/compiler/ir/IRControlFlowGraph.java:62-667`. (`TODO simplify to use existing CFG from l1` at top — aspirational, not required.)

```
IRControlFlowGraph(VmByteCode bc):62
  finder = new IRBasicBlockFinder(); BytecodeParser.parse(bc, finder);
  bblocks = finder.createBasicBlocks(); startBlock = bblocks[0];
  computeDominance(bc);
```

### L2 — Cooper–Harvey–Kennedy iterative idom (`doComputeDominance:247`)

Reference: Cooper, Harvey & Kennedy, *“A Simple, Fast Dominance Algorithm”* (2001) — linked in §25. The code is a faithful variant with an exception-handler patch:

```java
doms[*] = UNDEF; doms[start] = start; changed = true;
while (changed) {
    changed = false;
    for (b in reversePostorder(startBlock first)) {
        newIdom = first (already processed) predecessor of b;
        for (p in b.preds)
            if (doms[p] != UNDEF) newIdom = intersect(p, newIdom);
        if (doms[b] != newIdom) { doms[b] = newIdom; changed = true; }
    }
}
startBlock.idom = null;
for (eh : bc.exceptionHandlers) {         // exception patch
    h = getBlock(eh.handlerPC);
    if (h.idom == null) h.idom = getBlock(eh.startPC).idom;
}
```

`intersect(b1,b2):311` — finger walk up idom chains ordered by `postOrderNumber` until equal:

```java
while (b1 != b2) {
    while (b1.postOrderNumber < b2.postOrderNumber) b1 = doms[b1];
    while (b2.postOrderNumber < b1.postOrderNumber) b2 = doms[b2];
}
return b1;
```

`computeDominanceFrontier:332` (standard):

```
for (b : bblocks) if (|b.preds| >= 2)
    for (runner : b.preds)
        while (runner != doms[b]) { runner.DF += b; runner = doms[runner]; }
```

`computeDominatedBlocks:349` — ⚠ **only links two levels** (quirk/bug, see §19.3): adds `b` to its idom, then links one level up; deeper subtrees rely on `setIDominator`’s own registration. `renameVariables` recursion uses `dominatedBlocks`, so verify traversal coverage with `IRTest` dumps before relying on it for new passes (ANCHOR-L2-004).

`computePostOrder` lives on the block (`IRBasicBlock.java:265`, DFS over successors, global static counter never reset).

### L2 — data-flow diagram (dominance)

```
bblocks ──▶ postOrder (DFS) ──▶ reversePostorder ──▶ idom fixpoint ──▶ DF ──▶ dominatedBlocks
   │                                                                 │
   └────────────── exception-handler idom patch ◀────────────────────┘
                              │
                              ▼
                    placePhi + rename (§9)
```

---

## 9. SSA construction (intended Cytron-style algorithm vs actual code)

Reference: Cytron, Ferrante, Rosen, Wegman & Zadeck, *“Efficiently Computing Static Single Assignment Form and the Control Dependence Graph”*, TOPLAS 1991 (§25).

### L0

Unpruned φ-placement at dominance-frontier joins + dominator-tree renaming with per-variable stacks.

### L1

`IRControlFlowGraph.java:362-380` (`constructSSA`), `:501-633` (helpers), `PhiOperand.java`, `SSAStack.java`, `PhiAssignQuad.java`.

### L2 — intended algorithm (textbook, for implementers)

```
placePhi (unpruned):
  for each variable index v defined anywhere:
    for each block d that defines v:
      for each block f in DF(d):
        insert "V_v = φ(...)" at head of f   (dedup by LHS)

rename (DFS on dom tree, per-index stacks S[v]):
  rename(b):
    for each quad q in b (phi first):
      for each use u of V_v in q: u.ssa := top(S[v])   (null ⇒ later pruned/killed)
      if q defines V_v: V_new := fresh(v); q.lhs := V_new; push(S[v], V_new)
    for each successor s of b: fix φ-params in s (append top(S[v]) or kill)
    for each child c of b in dom tree: rename(c)
    pop all defs made in b
```

### L2 — actual code path

`constructSSA:362`:

```java
renumberArray = new SSAStack[nvars];            // lazy per index via getStack(var):631
for (MethodArgument a : entry variables)         // pre-push so args are never null
    getStack(a).getNewVariable();
placePhiFunctions();                             // :501 unpruned: for each block def × each DF block → add PhiAssignQuad(dfb, varIndex)
renameVariables(startBlock);                     // :514 DFS on dom-tree
```

`renameVariables:514` → `doRename:539` per block → `rewritePhiParams:585` on successors → recurse `dominatedBlocks` **plus orphan `idominator==null` blocks** (exception handlers) → `popVariables:610`.

`doRename:539` details:

- Refs → `stack.peek()` (null tolerated — unpruned phis may reference undefined paths; killed later).
- LHS → `getNewVariable()` + `setType` propagation.
- **Exception join special** (`:565`): rewrites the handler block’s first quad `StackVariable(stackOffset)` ref into `ExceptionArgument(REFERENCE, stackOffset)` (location = `TopStackLocation`).

`SSAStack.java:38-71`: `peek()` returns top or null; `getNewVariable()` clones + `ssaValue=++count` + push; `pop()` removes last.

`PhiOperand.java:31-112`: `sources: List<Operand>`, `varIndex`; `addSource` inherits type/varIndex when UNKNOWN; `simplify:96` replaces stack/local sources via their own `simplify()`, else pins `assignQuad.dead=false`; `getAddressingMode` delegates to first source.

### L2 — φ-deconstruction (`deconstrucSSA:399-447`)

No lost-copy/swap handling, no critical-edge splitting (acceptable for the current backend; revisit with OPT-10/OPT-11):

```java
collect leading PhiAssignQuads per block; sort by (block.endPC desc, lhs.index);
for (paq : phis) {
    lhs = paq.LHS;
    for (rhs : phi.sources) {
        ab = (rhs.assignQuad != null) ? rhs.assignQuad.block : startBlock;  // MethodArgument ⇒ start
        move = new VariableRefAssignQuad(0, ab, lhs, rhs); move.doPass2(); ab.add(move);
        // ab.add pins before trailing BranchQuad (§6) — moves land in predecessors correctly
        track earliest ab as firstPhiMove;
    }
    lhs.assignQuad = firstPhiMove; paq.deadCode = true;
}
```

Overload `:448` filters by `liveVariables.contains(lhs)` (currently unused by `doCompile`; available for a pruned variant — see OPT-03).

### L2 — address fixup (`fixupAddresses:487-500`)

```java
addr = 0;
for (b : bblocks) { b.startPC = addr; for (q : b.quads) { q.address = addr; if (!q.dead) addr++; } b.endPC = addr; }
```

⚠ **Rewrites bytecode PCs into dense quad indices** (`byteCodeAddress` preserved separately). Everything downstream (labels, liveness, allocation) uses dense addresses.

### L2 — worked mini-example (ternary join)

Source `int f(int a,int b){ return a>b ? a : b; }` → blocks `B0 (test+condbr) B1 (lhs=a) B2 (lhs=b) B3 (join+return)`:

```
pre-SSA quads:            SSA (unpruned):                 de-SSA:
B0: c0 = a>b; br c0,B1,B2 B0: c0_1 = a0_0>b0_0; br ...    (same, versions kept)
B1: t = a                 B1: t_1 = a0_0                  B1: t_1 = a0_0
B2: t = b                 B2: t_2 = b0_0                  B2: t_2 = b0_0
B3: ret t                 B3: t_3 = φ(t_1, t_2); ret t_3  B3: ret t_3  +  moves t_3=t_1 in B1, t_3=t_2 in B2
```

`stackOffset` subtlety that makes this work: `IRGenerator.visitBranchCondition` calls `setSuccessorStackOffset`, and `startInstruction` falls back to `currentBlock.stackOffset` when entering a non-dominated join — so both arms agree on slot indices before renaming.

---

## 10. Existing intra-procedural optimizations (pass 2 / pass 3 / DCE)

### L0

Folding + propagation (`doPass2`), liveness-gated killing (`doPass3`), iterative use-count DCE, same-block copy collapse.

### L1

Scattered per-quad (`Quad.doPass2/doPass3`), orchestrated by `IRControlFlowGraph.optimize:381-397`, `removeUnusedVars:87-130`, `removeDefUseChains:131-155`.

### L2 — `doPass2` (fold + simplify; per quad class)

- `BinaryQuad`: `foldConstants()` — both sides `Constant` ⇒ evaluate via `Constant.java` ALU ⇒ replace self with `ConstantRefAssignQuad`. Else simplify operands (`Variable.simplify:112` follows def-use chain via `assignQuad.propagate`).
- `VariableRefAssignQuad.propagate:72`: kills self, returns RHS — unless the use sits in a DF-block φ (kept for SSA correctness).
- `PhiAssignQuad.doPass2:73-93`: for each source with `assignAddr < phi.addr`: `simplify`; `Stack/Local` ⇒ replace, else pin `assignQuad.dead=false` (conservative — keeps defs that φs need).
- `CallAssignQuad.doPass2`: simplify each ref (never folds — calls are opaque).

### L2 — `removeUnusedVars:87-130` (iterative use-count DCE)

```java
uses = getVariableUsage();          // Map<Var,Integer>; LHS ensures key (0), each Variable ref ++
repeat:
  for (e : uses)
    if (uses>0 || e.var is MethodArgument || e.assignQuad.dead) continue;
    dq = e.var.assignQuad;
    if (dq is Call* || New*) continue;      // side-effects preserved (conservative: keeps ALL calls/new)
    dq.dead = true;
    for (ref : dq.refs) if (ref is Variable) uses[ref]--;
    loop = true; break;
until (!loop);
```

### L2 — `removeDefUseChains:131-155` (copy collapse)

For vars used exactly once, same-block `x = y` copies: `vq.dead=true; use.assignQuad.setLHS(vq.lhs)`. Runs *after* de-SSA so φ-moves also collapse when safe.

### L2 — `doPass3:106` (`AssignQuad`) — currently dormant in `doCompile`

`if (!values.contains(lhs)) dead=true` — liveness-gated killing; the overload `deconstrucSSA(liveVars)` + `optimize(values)` exist for a pruned-SSA variant (OPT-03) but `doCompile` doesn’t call them yet.

### L2 — what this already buys (vs L1A/L1B)

`PrimitiveTest.trivial1_` (dead `b,c`), `const*` chains, `terniary22` (9× `(a0+a1)` sums) all fold/collapse before emission — L1A/L1B can only peephole locally via the virtual stack. The ladder in §20 builds on exactly this foundation.

---

---

## 10B. Impact analysis of the existing optimizations (per pass, with worked examples)

> All magnitudes below are **projections from code reading + corpus reasoning**, not measurements — confirming them with the §10B.6 protocol is a CG-0 task. They are stated as ranges so the scoreboard (§24.4) can falsify them.

### 10B.1 How to measure any pass (the protocol behind every number below)

Two cheap, host-only metrics, both derivable from the existing `IRTest` stage dumps (`IRTest.java:186-244`):

1. **Live-quad count** after each stage (`Initial / +SSA / +opt / +DCE / +deSSA / +collapse`). Count `!isDeadCode()` quads. This is the optimization signal: fewer live quads ⇒ less emitted x86, almost monotonically.
2. **Emitted-text size**: run the same method through `X86TextAssembler` and count lines/bytes. Correlates with I-cache pressure and is the "code size" column in the scoreboard.

Rule of thumb observed from the emitter shapes (§15): one live int `BinaryQuad` ≈ 1–4 x86 instructions (reg-reg = 1–2, stack-involved = 3–4, `IDIV/IREM` = 7+); one live copy ≈ 1–2; one φ-move ≈ 1–2. So **killing one live quad saves ~1–7 instructions** — DCE and copy-collapse are not cosmetic.

### 10B.2 Pass P2a — `BinaryQuad.foldConstants()` + `Constant.java` ALU

- **What fires.** Any `BinaryQuad`/`UnaryQuad` whose operands are both `Constant` (covers `iconst/lconst` chains, `iinc`-with-constant after propagation, `const*` corpus methods).
- **Corpus witness.** `PrimitiveTest.const6…const12`, `simple` (nested constant loops): e.g. `iconst_2; iconst_3; iadd` becomes a single `ConstantRefAssignQuad(s, 5)` at *translation* time (inside `doBinaryQuad:1330` — before SSA even runs), and the two `iconst` quads are dead on arrival.
- **Worked example** (illustrative quad dump for `int const1(){ return 2+3; }`):

```
Initial (pre-SSA):            After doPass2 (optimize):
  q0: s5 = const 2              q0: s5 = const 2      (dead)
  q1: s6 = const 3              q1: s6 = const 3      (dead)
  q2: s5 = s5 + s6              q2: s5 = const 5      (folded; sources dead)
  q3: return s5                 q3: return s5
```

- **Impact.** Code size: eliminates 100% of fully-constant arithmetic (typically 2–5 quads per expression ⇒ 4–15 x86 instructions saved each). Speed: removes the computation entirely (infinite speedup on that fragment — it becomes a move/imm). Scope: every method with constant expressions, array dimensions, enum switches (later). Compile-time cost: negligible (O(quads), single pass). Risk: **low**, except the two ALU bugs it amplifies — B1 (`fRem` folds `%` as `/`, `Constant.java:315`) and any `LADD/LSUB` fold path touching the LSB convention; both are CG-1 fixes with dedicated fold tests.
- **Rating. Effect: HIGH (on constant-heavy code) · Risk: LOW (post-CG-1) · Cost: ~0.**

### 10B.3 Pass P2b — copy/constant propagation (`Variable.simplify` + `propagate`)

- **What fires.** `VariableRefAssignQuad.propagate:72` (copy → RHS, kills self unless the use is a DF-block φ), `PhiAssignQuad.doPass2:73-93` (φ-source simplification), per-ref simplification in `CallAssignQuad.doPass2`.
- **Corpus witness.** `terniary22` (`9×(a0+a1)` sums): the repeated `iload` copies (`t = a`) propagate so that downstream `BinaryQuad`s reference the `MethodArgument` versions directly; `trivial1` (`if (a>b)`): the compare operands skip temporaries.
- **Worked example** (fragment of `terniary22`, illustrative):

```
Before propagate:                 After propagate + collapse:
  s7_1  = a0_0                      (dead — uses rewritten)
  s8_1  = a1_0                      (dead)
  s9_1  = s7_1 + s8_1               s9_1  = a0_0 + a1_0
  s10_1 = s9_1                      s10_2 = s9_1 + s9_1 ...   (chain shortens each round)
```

- **Impact.** Code size: typically 10–30% fewer live copies on `iload/istore`-heavy code; each removed copy saves a `MOV` *and* frees a live range (compounds with regalloc — fewer ranges ⇒ fewer spills). Speed: secondary (moves are cheap) but the freed register pressure is the real prize: on methods with >3 simultaneously-live values (e.g. `discriminant`, `arithOptLoop`), every collapsed copy can be the difference between a register and a spill (spill = 2+ memory ops per use). Risk: **low-medium** — `propagate` is correctly conservative around DF-block φs; the danger is only if a future pass reorders quads across the `assignAddress < phi.address` assumption in `PhiAssignQuad.doPass2` (documented constraint for OPT authors).
- **Rating. Effect: MEDIUM-HIGH (directly + via pressure relief) · Risk: LOW · Cost: ~0.**

### 10B.4 Pass DCE — `removeUnusedVars:87-130` (iterative use-count)

- **What fires.** Any variable with use-count 0 whose defining quad is not `Call*`/`New*` and not a `MethodArgument`, iterated to fixpoint (killing one quad decrements its operands’ counts, which may kill the next).
- **Corpus witness.** `trivial1_` (dead `b, c`): both dead stores *and their entire backward slices* (loads, computations feeding only them) die in successive iterations.
- **Worked example** (`int trivial1_(int a){ int b = a*2; int c = b+1; return a; }`, illustrative):

```
Iteration 1: c unused → kill (c = b+1); uses[b] drops to 0
Iteration 2: b unused → kill (b = a*2); uses[a-store-temps] drop
Iteration 3: fixpoint. Surviving: only (return a).
Saved: 2 BinaryQuads + 2 copies ≈ 6–10 x86 instructions on a 3-instruction method.
```

- **Impact.** Code size: 5–40% on methods with dead code (entire dead slices vanish, not just the store). Speed: removes dead *loops* only in combination with branch folding (today a dead arm still emits its branch — hence OPT-01’s value: SCCP-lite turns DCE from “dead expressions” into “dead regions”). Scope: universal — runs on every compile. Compile-time: O(quads × iterations); iterations bounded by chain depth, trivial on corpus scale. Risk: **low** — the `Call*/New*` keep-list is over-conservative (pure `invokestatic` like `Math.abs` is kept; refining this is OPT-08-adjacent work, *not* a correctness issue).
- **Rating. Effect: MEDIUM alone, HIGH with OPT-01 · Risk: LOW · Cost: negligible.**

### 10B.5 Pass `removeDefUseChains:131-155` (same-block single-use copy collapse)

- **What fires.** `x = y` where `y` is used exactly once, same block: rewrite the use to `y`, kill the copy. Runs *after* de-SSA, so it also eats φ-moves whose value flows straight into one use.
- **Corpus witness.** Every `?:` join in `terniary*` (φ-move → return/arith use), `iload; istore` temporaries in `appel`.
- **Impact.** Code size: 5–15% fewer moves; each kill also shortens one live range (pressure relief again — this pass and P2b are the two reasons the 3-register allocator survives at all). Speed: marginal directly; meaningful via spills avoided. Risk: **low** — same-block + single-use is the safest collapse shape that exists; the cross-block generalization is OPT-04 (needs the B1 interference fix + OPT-11 liveness, which is exactly why it is *not* done here).
- **Rating. Effect: MEDIUM (directly small, allocator-mediated large) · Risk: LOW · Cost: ~0.**

### 10B.6 Dormant pass `doPass3` + pruned deconstruction (OPT-03 preview)

`AssignQuad.doPass3:106` (`if (!values.contains(lhs)) dead=true`) and `deconstrucSSA(liveVars):448` exist but `doCompile` never calls them. Wiring them (move liveness before deconstruction) converts today’s *unpruned* φ-placement into *pruned* placement: φs for dead variables are never materialized as moves. Projected effect on branchy corpus methods (`terniary*`, `trivial1_`): 10–25% fewer φ-moves with zero backend change — the cheapest item in the whole plan (ANCHOR-L2-022, ~1 day). Risk: low (filter only removes moves for variables provably without live uses).

### 10B.7 Summary: existing-pass scoreboard (projected, to be confirmed in CG-0)

| Pass | Code-size effect | Speed effect | Compile-time cost | Risk | Verdict |
|---|---|---|---|---|---|
| P2a constant folding | HIGH on const-exprs (100% of folded fragments) | Removes computation entirely | ~0 | LOW post-CG-1 | Keep; extend (more fold shapes) |
| P2b propagation | MEDIUM-HIGH (10–30% copies + pressure) | Via spills avoided | ~0 | LOW | Keep; foundation for GVN |
| DCE `removeUnusedVars` | MEDIUM (5–40% w/ dead code) | MEDIUM; HIGH with OPT-01 | negligible | LOW | Keep; pair with SCCP-lite |
| `removeDefUseChains` | MEDIUM (5–15% moves + pressure) | Via spills avoided | ~0 | LOW | Keep; generalize in OPT-04 |
| `doPass3`/pruned-φ (dormant) | MEDIUM (10–25% fewer φ-moves) | Via pressure | ~0 | LOW | **Wire first (OPT-03)** |
| `fixupAddresses` | Enabler (dense labels/liveness) | — | ~0 | LOW | Keep; required before alloc |

Net assessment: the existing ladder is *correctly shaped* — each pass is cheap, safe, and compounds through register pressure. Its ceiling is what §20 raises: it cannot kill dead *regions* (needs OPT-01), cannot reuse values across quads (needs OPT-02), cannot hoist out of loops (needs OPT-08), and cannot reduce call cost at all (needs OPT-09). The next section prices each ceiling-raiser.

---

## 11. Quad catalogue (complete)

### L0

~45 quad types: the entire vocabulary between bytecode and x86. Every future optimization and every backend method speaks quads.

### L1

Base: `ir/quad/Quad.java:38-155` (`address, byteCodeAddress, deadCode, block`; abstract `getDefinedOp/getReferencedOps/doPass2/generateCode`; `computeLiveness:126` sets `lastUse=addr` on `Variable` refs). Assign base: `ir/quad/AssignQuad.java:36-122` (`lhs:Variable`; abstract `propagate/getLHSLiveAddress`; `setLHS:100` re-links `lhs.assignQuad`; `computeLiveness:113` extends last-use to LHS def).

### L2 — full inventory

| Quad | Superclass | Meaning | Emitted as |
|---|---|---|---|
| `PhiAssignQuad` | Assign | `lhs = φ(srcs)` | NOP (deconstructed first) |
| `VariableRefAssignQuad` | Assign | `lhs = rhs` (loads/stores/dup/φ-moves) | `MOV` family (§15.3) |
| `ConstantRefAssignQuad` | Assign | `lhs = const` (`refs=null`) | imm→reg/stack |
| `ConstantStringAssignQuad` | Assign | `ldc String` | **TODO empty** (gap) |
| `ConstantClassAssignQuad` | Assign | `ldc Class` | resolve + load |
| `BinaryQuad` | Assign | `lhs = op1 ⟨binop⟩ op2` (+`Mode`, `commutative` for ADD/MUL/AND/OR/XOR) | §15.5 (18 overloads) |
| `UnaryQuad` | Assign | `lhs = ⟨unop⟩ op` | §15.4 |
| `ArrayAssignQuad` | Assign | `x = y[z]:type` | bounds-check + scaled load |
| `ArrayLengthAssignQuad` | Assign | `x = arraylength y` | `[ref+LEN_OFF]` |
| `RefAssignQuad` | Assign | `x = y.field` | width-switched `MOV/MOVSX/MOVZX` |
| `StaticRefAssignQuad` | Assign | `x = static` | `writeGetStaticsEntry` (non-wide only) |
| `InstanceofAssignQuad` | Assign | `x = instanceof(y, class)` | **no-op today** (fast path commented out) |
| `NewAssignQuad` | Assign | `x = new C` | resolve + `allocObject` |
| `NewPrimitiveArrayAssignQuad` | Assign | `x = newprim[t](len)` | `allocPrimitiveArray` |
| `NewObjectArrayAssignQuad` | Assign | `x = anewarray(C,len)` | `allocObjectArray`-family |
| `NewMultiArrayAssignQuad` | Assign | `x = multianewarray(C,sizes[])` | dims array + `allocMultiArray` |
| `*CallAssignQuad` | Assign (via `CallAssign`→`InstanceCallAssign`→`Virtual/Special/Interface`, or `StaticCallAssign`) | call + return value | §16.1 |
| `ConditionalBranchQuad` | Branch | `if op1 cond op2 goto` (unary+binary ctors) | `TEST/CMP + Jcc` + back-edge safepoint |
| `UnconditionalBranchQuad` | Branch | `goto` | `JMP` + back-edge safepoint |
| `TableswitchQuad` | Quad | switch (`def/low/high/addrs`, resolved `targetBlocks[]`) | PIC jump-table (n>4, 32-bit) else linear `CMP+JE` |
| `LookupswitchQuad` | Quad | switch (`def/matches/addrs`) | linear `CMP+JE` chain + `JMP default` |
| `*CallQuad` | Quad (via `Call`→`InstanceCall`→`Virtual/Special/Interface`, or `StaticCall`) | void call | §16.1 |
| `ArrayStoreQuad` | Quad | `a[i] = v` | bounds-check + scaled store |
| `RefStoreQuad` | Quad | `obj.field = v` | width-switched stores (barrier commented out) |
| `StaticRefStoreQuad` | Quad | `static = v` | `writePutStaticsEntry` (non-wide only) |
| `CheckcastQuad` | Quad | in-place `checkcast` | **TODO empty** (gap) |
| `ThrowQuad` | Quad | `throw x` | move to `EAX` + `CALL VM_ATHROW` |
| `MonitorenterQuad` / `MonitorexitQuad` | Quad | sync | push obj + `invokeJavaMethod` |
| `VarReturnQuad` | Quad | `return x` | `EAX (+EDX)` + `JMP footer` |
| `VoidReturnQuad` | Quad | `return` | `JMP footer` |

Enums: `BinaryOperation` (`I/L/F/D ADD/SUB/MUL/DIV/REM` + `ISHL/ISHR/IUSHR/IAND/IOR/IXOR` + `LCMP/FCMPG/FCMPL/DCMPG/DCMPL`), `UnaryOperation` (`I2L/F/D, L2I/F/D, F2I/L/D, D2I/L/F, I2B/C/S, INEG/LNEG/FNEG/DNEG`), `BranchCondition` (unary `IFEQ/NE/LT/GE/GT/LE/NULL/NONNULL`, binary `IF_ICMP*/IF_ACMP*`, `isUnary/isBinary`).

Notables: `VariableRefAssignQuad(addr,block,lhsIdx,rhsIdx):41` inherits LHS type from RHS; `BinaryQuad.getLHSLiveAddress:532` returns `addr+1` for 3-address/commutative shapes else `addr` (2-address interference modeling for the allocator).

---

## 12. Operands, variables, constants, locations

### L0

`Operand` = anything a quad references. `Variable` = SSA-renamable. `Constant` = foldable. `Location` = where it lives after allocation.

### L1 diagram

```
Operand (type: UNKNOWN/BYTE/SHORT/CHAR/INT/LONG/FLOAT/DOUBLE/REFERENCE = JvmType.* <16)
 ├── Variable (index, ssaValue, location, assignQuad, lastUseAddress)
 │    ├── LocalVariable   ("l3_2")    ├── StackVariable ("s5_1")
 │    ├── MethodArgument  ("a0_0", simplify ⇒ this/opaque; never allocated to reg)
 │    └── ExceptionArgument ("e12_0", location = TopStackLocation)
 ├── Constant (full ALU: i*/l*/f*/d* folds + converts; simplify ⇒ this)
 │    └── Int/Long/Float/Double/ReferenceConstant (Long exposes getLSInt/getMSInt; Float getIntBits)
 ├── PhiOperand (sources[], varIndex; toString "phi(a,b)")
 └── StaticField (getAddressingMode ⇒ null — backend gap marker)
Location: RegisterLocation(T) | StackLocation(disp+setDisplacement) | TopStackLocation("TS")
AddressingMode: CONSTANT(1) | REGISTER(2) | STACK(3) | TOPS(4)
```

### L2 — contracts that matter

- `Variable.equals:146` = `index && ssaValue` — identity is (slot, version), enabling the `defList`/`contains` dedup and the use-count map.
- `Variable.simplify:112-119` follows the def-use chain (`assignQuad.propagate`) — the engine of copy/constant propagation.
- `Variable.getAddressingMode:134-145` delegates to `location` — **allocation result directly drives the backend’s `Mode` dispatch**; any new location kind requires a backend counterpart.
- `Constant.java:53-346` folds eagerly; the only known ALU bug is `fRem` (`:315` computes `f1/f2`, see §19.2).
- `RegisterPool.java:33-38`: `request(type)→T|null`, `release(T)` — the allocator’s only interface to the machine.

---

## 13. Liveness, live ranges, linear-scan allocation

Reference: Poletto & Sarkar, *“Linear Scan Register Allocation”*, TOPLAS 1999 (§25).

### L0

Liveness from quad refs → one range per variable → linear scan over 3 GPRs, spill the rest (size-sorted) to EBP slots.

### L1

`X86Level2Compiler.java:101-116` (`getLiveRanges`, `allocate`) + `LinearScanAllocator.java:34-195` + `LiveRange.java:26-87` + `X86RegisterPool.java:32-71`.

### L2 — liveness

`Quad.computeLiveness:126`: every `Variable` ref ⇒ `setLastUseAddress(addr)` + collect if absent. `AssignQuad.computeLiveness:113` extends to the LHS def. `IRControlFlowGraph.computeLiveVariables:72` flat-collects over live quads (skips dead). No per-block live-in/out fixpoint — ranges are global `[assignAddr, lastUseAddr]` intervals, which is exactly what linear scan needs and nothing more.

### L2 — ranges

`LiveRange(Variable v):31`: `assign = v.assignAddress` (`assignQuad.address`, 0 if none), `lastUse = v.lastUseAddress`. `compareTo:46` sorts by `assign`. ⚠ `interferesWith:37` uses **OR where AND is required** (§19.1) — currently harmless (nothing calls it; linear scan uses `expireOldRange` instead) but any future coalescing/graph-coloring work must fix it first (ANCHOR-L2-002).

### L2 — linear scan (`allocate:51`)

```java
sort(ranges by assign);
for (lr : ranges) {
    if (lr.var is MethodArgument) continue;      // args pinned to stack (§16.2)
    expireOldRange(lr);                           // release actives with lastUse < lr.assign
    reg = pool.request(lr.var.type);              // LONG/DOUBLE ⇒ null (always spilled)
    if (reg == null) spillRange(lr);
    else { lr.location = new RegisterLocation(reg); active.add(lr); sort active by end; }
}
sort spilledVariableList by StorageSizeComparator (BYTE=1 … DOUBLE=8); → spilledVariables[]
```

`expireOldRange:87` releases actives whose `lastUse < lr.assign` (loop returns at first live one — relies on end-sorted `active`). `spillRange:101`: if `active` empty or `LONG/DOUBLE` ⇒ stack; else spill the active with the furthest end if it outlives `lr` (take its register, stack the victim), else stack `lr`.

### L2 — machine pool (`X86RegisterPool.java:36-68`)

`registers = [ECX, EBX, ESI]`; `EAX` reserved (`SR1`/return), `EDX` reserved (div/long-hi), `EDI` = `STATICS`. `request(LONG|DOUBLE) ⇒ null`; empty ⇒ null. `supports3AddrOps() ⇒ false` — every 3-address quad is emulated with `MOV`+op or `SR1`.

### L2 — spill assignment (`GenericX86CodeGenerator.java:212-221`)

```java
setSpilledVariables(vars): for (i, v : vars /* size-sorted */)
    v.location.displacement = stackFrame.getEbpOffset(typeSizeInfo, noArgs + i);
```

Spills share the frame’s local area below `[EBP-4]` (§16.2). `long` LSB/MSB convention: `[disp-SLOTSIZE]=lsb` — respect it in every new `long` emitter or corrupt halves silently.

---

## 14. Code-generator architecture

### L0

Abstract `Mode`-dispatched contract (`CodeGenerator`) + one giant x86 implementation (`GenericX86CodeGenerator`) + float-compare helper (`FPX86CodeGenerator`).

### L1

`vm/compiler/ir/CodeGenerator.java:67-535` — singleton (`setCodeGenerator/getInstance`), `checkLabel`, `getRegisterPool`, `supports3AddrOps`, `setSpilledVariables`, `emitHeader`, then one overload family per quad:

- 6× `generateCodeFor(UnaryQuad, lhsReg|lhsDisp × rhsReg|rhsDisp|con)`
- 18× `generateBinaryOP(lhsReg|disp1 × c2|reg2|disp2 × op × c3|reg3|disp3)` (3×3×2 minus folded CC)
- 12× `generateCodeFor(ConditionalBranchQuad, …)` + unary (reg|disp|con)
- 1× each for the ~30 remaining quad kinds (`StaticRefAssign … VirtualCallAssign`, `:459-534`)

`BinaryQuad.generateCode:392-527` + `ConditionalBranchQuad.generateCodeForBinary:199-287` enumerate the `Mode` and dispatch; with `!supports3AddrOps()` + commutative op, operands swap to fit a 2-address form (`BinaryQuad.java:450-522`).

`x86/compiler/l2/GenericX86CodeGenerator.java:114-158`: `SR1=EAX`, pools, `addressLabels[length]` (one label per dense address), `labelPrefix/instrLabelPrefix`, self-registers as singleton.

`x86/compiler/l2/X86CodeGenerator.java:33-43`: `extends GenericX86CodeGenerator<X86Register>`, ctor wires `new X86RegisterPool()`. `FPX86CodeGenerator.java:22-235`: only `FCMPG/FCMPL/DCMPG/DCMPL` + x87 load/compare helpers. `MagicHelper.java:27-28`: empty stub.

### L2 — dispatch diagram

```
q.generateCode(cg) ──▶ cg.generateCodeFor((SpecificQuad) q)
                              │  BinaryQuad: Mode switch ──▶ generateBinaryOP(18 overloads)
                              │  CondBranch: Mode switch ──▶ generateCodeFor(12 overloads)
                              │  UnaryQuad:  Mode switch ──▶ generateCodeFor(6 overloads)
                              └── others: direct emit (calls/array/field/switch/throw/...)
```

### L2 — label discipline (`checkLabel:259-268`)

```java
checkLabel(addr): for (a in (prev..addr]) if (addressLabels[a]==null) addressLabels[a]=new Label(...);
                  os.setObjectRef(addressLabels[addr]);
```

Every dense address gets a label (gap-filled). Consequence: dead-code elimination *after* emission would leave dangling labels — always DCE before `fixupAddresses`, never after (current `doCompile` order is correct).

---

## 15. GenericX86CodeGenerator emit reference (per quad family)

All lines in `../../core/src/core/org/jnode/vm/x86/compiler/l2/GenericX86CodeGenerator.java` (5750 lines). Only supported paths are described; every `throw IllegalArgumentException("Unknown operation")` is a backend gap listed in §19.5.

### 15.1 Labels, header, footer

- `emitHeader:233` → `stackFrame.emitHeader()`; `endMethod:3826` → trailer; `startMethod:3830` no-op.
- `UnconditionalBranch:270-276`: `checkLabel(addr); JMP target; yieldPoint` if back-edge.
- `yieldPoint:3841-3845`: `if (target < address) helper.writeYieldPoint(...)` — **back-edges only** (§16.3).

### 15.2 Constants (`ConstantRefAssign:241-255`)

`REGISTER lhs` supported (imm→reg); `STACK lhs` has a commented-out TODO — constants to spilled vars go through `VariableRefAssign` copies today. `LongConstant` splits `lsb/msb` (`value & 0xFFFFFFFF`, `value >>> 32`).

### 15.3 Copies (`VariableRefAssign:278-345`) — the workhorse (loads, stores, dup, φ-moves)

| LHS × RHS | Emission |
|---|---|
| R←R | `MOV dst,src` (skip if same) |
| R←S | `MOV reg,[EBP+disp]` |
| R←C | `MOV_Const reg,imm` |
| R←TOPS | `POP reg` |
| S←R | `MOV [EBP+disp],reg` |
| S←S | `PUSH [EBP+src]; POP [EBP+dst]` (or `SR1` temp) |
| S←C | imm→stack via `SR1`/`PUSH` |
| S←TOPS | `POP [EBP+disp]` |
| long (any) | two halves; `disp-SLOTSIZE` = LSB (`:320-325`) |

### 15.4 Unary (`406-733`, 6 overloads)

Supported: `I2F/F2I` (`PUSH; FILD32/FLD32; FSTP32/FISTP32; POP`), `I2B` (`MOVSX 8`), `I2C` (`MOVZX 16`), `I2S` (`MOVSX 16`), `INEG` (`MOV+NEG`), `FNEG` (`FLD32+FCHS+FSTP32`), `I2L` (`MOV EAX + CDQ` → `[disp-SLOT]+[disp]`). `I2L/L2I` only in `lhsDisp` forms. `(*,con)` always throws (“should be folded”). Everything `L2F/L2D/D2*/F2L/F2D/DNEG/LNEG` (beyond narrow paths) throws — §19.5.

### 15.5 Binary (`735-3657`, 18 overloads)

Integer core fully covered in all `R/C/S` combos: `IADD/ISUB/IMUL/IAND/IOR/IXOR/ISHL/ISHR/IUSHR` (direct or `SR1`/push-`ECX` for shifts), `IDIV/IREM` via canonical sequence:

```asm
PUSH EDX; PUSH EAX
MOV  EAX, op1
CDQ
IDIV EAX, op2        ; quot→EAX, rem→EDX
MOV  result, EAX|EDX
POP  EAX; POP EDX
```

Float `FADD/FSUB/FMUL/FDIV/FREM` via x87 (`FLD32/Fxxx32/FSTP32`, `FPREM+FFREE` — ⚠ `FFREE` bug §19.2) through `[ESP]`/`[EBP]` scratch. `LADD/LSUB` **only `SSS`** (`:3410+`): `MOV SR1,[lsb]; ADD/SUB; …; MOV SR1,[msb]; ADC/SBB; …` (⚠ LSB-displacement bug §19.2). `LCMP` only `SSS` (`:3579-3614`, `SUB/SBB + JL/JZ/INC/-1`). `DADD/DDIV/DMUL/DREM/DSUB` only `SSS` (`:3515-3545`, `FLD64/Fxxx64/FSTP64`). All other `L*/D*` modes throw.

### 15.6 Branches (`3661-3824`)

`TEST reg,reg` / `CMP [EBP+disp],0` / `MOV_Const SR1,c; CMP`, then `JE/JNE/JG/JGE/JL/JLE` for `IFEQ…IFLE/IFNULL/IFNONNULL`, `JE/JNE/JG/JGE/JL/JLE` for `IF_ICMP*/IF_ACMP*`. `generateJumpForUnaryCondition:3675`, `generateJumpForBinaryCondition:3787` (private). Back-edge ⇒ `yieldPoint`.

### 15.7 Heap: arrays, fields, allocation, strings, type tests

- `ArrayLength:3966-3998`: `MOV dst,[ref + VmArray.LENGTH_OFFSET*slot]`.
- `ArrayAssign:4001-4123` / `ArrayStore:4126-4274`: full `R/C/S` cube via `SR1/sr2/sr3` temps, scale=4, `VmArray.DATA_OFFSET*slot`, preceded by `checkBounds:4276-4364` (push ref+index, `CALL throwArrayOutOfBounds`, then `CMP len,index; JNA failed`).
- `New:4836-4853`: `writeResolveAndLoadClassToReg + PUSH class + PUSH -1 + allocObject`.
- `NewPrimitiveArray:3848-3878`, `NewObjectArray:3881-3906`, `NewMultiArray:3909-3963` (build `int[]` dims via `allocPrimitiveArray`, then `XCHG+PUSH+allocMultiArray`).
- `ConstantClass:4367-4384` OK; `ConstantString:4387-4390` **empty**; `Checkcast:4393-4396` **empty**; `Instanceof:4399-4497` fast path **commented out → no-op** (`instanceOfClass:4507`, `instanceOf:4576` unused).
- `StaticRefAssign:4897-4980` / `StaticRefStore:4982-5053`: non-wide 32-bit only (`writeGet/PutStaticsEntry`); float/wide TODO. `RefAssign:5054-5285` / `RefStore:5288-5457`: width switch `Z/B→8, C/S→16, F/I/L/[→32` with `MOV/MOVSX/MOVZX`; wide throws; write barrier commented out.
- `Monitorenter/exit:4810-4833`: push obj + `invokeJavaMethod`. `Throw:4856-4873`: move to `EAX` + `writeJumpTableCALL(VM_ATHROW)`.

### 15.8 Switches

`Lookupswitch:4637-4662`: linear `CMP+JE` chain + `JMP default`. `Tableswitch:4665-4807`: `n>4` in 32-bit ⇒ PIC jump-table (`CALL l1/POP/LEA/ADD/JMP` + `writeRelativeObjectRef`); else linear `CMP+JE`. Both resolve `targetBlocks[]` by successor-`startPC` match (fragile across block reordering — keep successor lists authoritative, ANCHOR-L2-012).

### 15.9 Calls (see also §16.1)

`writeParameters:5728-5749` pushes each referenced op in order (`CONST→PUSH imm` IntConstant only; `REG→PUSH reg`; `STACK→PUSH [EBP+disp]` + extra half for `LONG`). Dispatch: `StaticCall(Assign):5640-5678`, `SpecialCall:5489-5505`, `VirtualCall:5508-5637` (final/private/declClass-final ⇒ direct `invokeJavaMethod`, else 3-load VMT sequence), `InterfaceCall:5681-5726` (`X86IMTCompiler32.emitInvokeInterface`). Result: `EAX→lhs` (`MOV reg,EAX` unless `EAX`; `MOV [EBP+disp],EAX`).

---

## 16. Calling convention, stack frame, safepoints, GC maps

### 16.1 Calling convention (L2)

Caller pushes args left-to-right (`writeParameters`), `CALL`s, result arrives in `EAX` (`+EDX` for `long`, §15.9/`VarReturn:354-366`). Callee cleans via `RET argSlots*slot` in the footer (`X86StackFrame.emitTrailer`). `X86CompilerHelper.invokeJavaMethod:310-314` = `CALL [STATICS+offset]`; L2 reads `EAX` directly (ignores L1’s `pushReturnValue`, `:276-303`). `writeJumpTableCALL/JMP:248-269` via `[STATICS + VmArray.DATA_OFFSET*SLOT + index*4 (×2 in 64-bit)]`.

### 16.2 Stack frame (`X86StackFrame.java:48-421`)

`emitHeader:124`: `startObject(VmMethodCode)`; `codeStart=startLabel`; `JMP initLabel`; `startCodeLabel`; return. `emitTrailer(typeSizeInfo,maxLocals):171`:

```
footerLabel: syncExit; LEA SP,BP+EbpFrameRefOffset; POP BP; restoreRegisters(NOP); RET args*slot
initLabel:   FS:CMP [ESP+stackEnd] (32) | CMP RSP,[R12+stackEnd] (64); JLE stackOverflow→INT 0x31
             loadSTATICS?; writeClassInitialize(method); saveRegisters(NOP)
             PUSH BP; PUSH compiledCodeId; MOV BP,SP
             XOR AAX,AAX; PUSH AAX × (maxLocals-argSlots)     // zero locals
             syncEnter; JMP startCodeLabel
             stackOverflow: INT 0x31; writeClassInitializers()
             per-handler stub: LEA SP,BP+locals*slot; PUSH EAX(exc); JMP handlerPC; ceh{...}
             default handler: syncExit; LEA/POP; JMP VM_ATHROW_NOTRACE
```

Layout (32-bit, `EBP`-relative): `[EBP+8..]` args ascending; `[EBP+4]` saved EBP (`EbpFrameRefOffset=1*slot`); `[EBP+0]` compiledCodeId; `[EBP-4..]` locals/spills (negative). `getEbpOffset:322` (args vs locals formulas), `getWideEbpOffset:351` (`+1` slot). `save/restoreRegisters` are NOPs (`SAVED_REGISTERSPACE=0`). `initMethodArguments` (`X86Level2Compiler.java:215-222`) pins each arg: `variables[i].setLocation(new StackLocation(ebpOffset(i)))` — args never enter regalloc.

### 16.3 Safepoints (yield points)

Only back-edge branches (`Generic:270-276,3841-3845` → `helper.writeYieldPoint:319-343` = `CMP VmThread.switchIndicator vs TSI_SWITCH_REQUESTED; JE→INT 0x30`), skipped when `method.isUninterruptible()`. **No safepoints at calls/returns/forward branches.** Stack overflow is separate (`CMP ESP/RSP vs stackEnd; JLE→INT 0x31`, `X86StackFrame:200-210,249-251`). CG-5 must add call-site safepoints or long call-only loops can starve the scheduler (ANCHOR-L2-014).

### 16.4 GC maps (unsound today — promotion blocker)

`X86Level2Compiler.createGCMapIterator:152-155` returns **`null`** (both L1s return `new X86GCMapIterator()`). Spills live in the frame but are invisible to the collector; `RefStore`/`StaticRef*` write barriers are commented out. Any heap-reference test passing through L2-compiled code is at GC risk — which is precisely why the checker rejects heap bytecodes today. CG-5 must walk linear-scan spill/stack locations and return a real iterator (ANCHOR-L2-015).

---

## 17. Long / float / double handling

### L0

Second-class today: `long/double` = stack-resident (2 slots), `float` = x87 stack, no SSE, narrow backend coverage.

### L1 summary

- `X86RegisterPool.request(LONG|DOUBLE) ⇒ null` — always spilled.
- Backend: `LADD/LSUB/LCMP` and `DADD/DDIV/DMUL/DREM/DSUB` **only in `SSS`**; `I2L/L2I` only in `lhsDisp` forms; `D*` in other modes, `L2F/L2D/F2L/F2D/D2*/D*/L*` converters mostly throw (§15.4–15.5, §19.5).
- `FPX86CodeGenerator:31-61` handles only `FCMPG/FCMPL/DCMPG/DCMPL`: `loadToFPUStack32/64` then `floatCompare` (`XOR result; MOV [EBP+disp],0; FUCOMPP; FNSTSW AX; SAHF; JA→gt; JB→lt; …; gt: INC|DEC; lt: DEC|INC`, polarity flips on `gt` for NaN semantics). `loadToFPUStack64` `REGISTER` path is commented out (unsupported).
- L1A/L1B are also x87-only (`fpCompiler = new FPCompilerFPU(...)`, `FPCompilerSSE` exists but unwired with a `TODO check for SSE support`) — so SSE (OPT-13) is a clean competitive win for L2, not catch-up.

### L2 — implementer rules for 64-bit values

1. Category-2 occupies 2 `Variable` slots; `LongConstant.getLSInt/getMSInt`, `FloatConstant.getIntBits` are the splitting primitives.
2. Frame convention: `[disp-SLOTSIZE]` = LSB — every new `long` emitter must honor it (the `LADD/LSUB SSS` bug is exactly a violation).
3. `VarReturn:354-366`: `long` returns `EAX+EDX`; callers (`writeParameters`) push both halves.

---

## 18. L1A vs L1B vs L2 (why L2 is quarantined today)

### 18.1 One-table comparison

| Capability | L1A (`x86/compiler/l1a/`, 4485-line visitor) | L1B (`x86/compiler/l1b/`, 5457-line fork) | L2 (`l2/` + `vm/compiler/ir/`) |
|---|---|---|---|
| Model | Single-pass stack-template compiler (`X86BytecodeVisitor` + `Item/VirtualStack/FPUStack`, direct `X86Assembler` emit; “virtual stack to delay item emission, ORP project”, `l1a/X86BytecodeVisitor.java:81-88`) | Same model, tuned fork (~1677 diff lines: `constLocals` caching, 32/64-bit branches, counters; `wstoreReg`, `countBytecode/countConstOps`) | Multi-phase IR: quads → SSA → DCE → linear scan → per-quad emit; `createBytecodeVisitor()` returns `null` |
| Bytecode coverage | Full (150 `visit_*`, incl. `jsr/ret`, switches, all `xaload/xastore`, `monitor*`) | Full (151 `visit_*`) | Frontend full (145 `visit_*` in `IRGenerator`), quads for everything — but **gate rejects ~80 kinds** (§18.2) |
| Inlining | `OptimizingBytecodeVisitor` (`SIZE_LIMIT=32`, `MAX_INLINE_DEPTH=-1` = unbounded) + `InlineBytecodeVisitor` protocol; `inlineMethods=true` | Identical policy | **None** |
| Magic | `MagicHelper.emitMagic` (~1000 lines), called at `X86BytecodeVisitor:2828-2829,2857-2858` | Same (isolate-shared helper) | **Empty stub** (`l2/MagicHelper.java:28`) |
| FP | x87 (`FPCompilerFPU`; `FPCompilerSSE` exists, unwired) | Same | Partial x87 inline; `D*` only `SSS` |
| Long | `LongItem/DoubleWordItem` (LSB/MSB or R64) | Same | Stack-only; `LADD/LSUB/LCMP` in `SSS` only |
| Regalloc | Local greedy (`X86RegisterPool` + `VirtualStack`, spill on pressure) | Same + const-local caching | **Global linear scan** (only true regalloc upgrade — unreachable for most methods today) |
| GC maps | `X86GCMapIterator` | Same | **`null`** |
| Compile speed | Fastest (one pass; L1A pools visitors via `ThreadLocal` + `reset()`) | Slightly slower (fresh visitor, `final` fields) | Slowest by design (CFG+SSA+alloc per method) |
| Default? | **Yes** (`VmX86Architecture` defaults to `L1A`) | Selectable (`"L1B"`) | **Test-only** (`getTestCompilers()`) |

### 18.2 The gate: what the checker rejects (`L2ByteCodeSupportChecker.java`)

Explicitly `notSupported()` (any hit ⇒ `canCompile=false` ⇒ silent fallback to L1):

- `39-41`: `ldc(VmConstClass)` (String `ldc` OK).
- `43-105`: all 16 `xaload/xastore`.
- `107-137`: `pop,pop2,dup_x1,dup_x2,dup2,dup2_x1,dup2_x2,swap` (note: several `dup*` *are* implemented in `IRGenerator` but still rejected).
- `139-177`: `d2f,lcmp,fcmpl,fcmpg,dcmpl,dcmpg,jsr,ret,tableswitch,lookupswitch`.
- `179-245`: `get/putstatic, get/putfield, invokevirtual/special/interface, new,newarray,anewarray,arraylength,athrow,checkcast,instanceof,monitorenter/exit,multianewarray`.
- `254-332`: numerics the backend also lacks — `lneg,i2l,i2d,l2i,l2f,l2d,f2l,f2d,d2i,d2l,dneg,dadd,ddiv,dmul,drem,dsub` (`d2f` is the only double op allowed).

Net effect: L2 compiles int/float/long-arithmetic, branches, locals/stack, `iinc`, non-`l/d` conversions, `if_*/goto`, returns, `invokestatic` — i.e. the `PrimitiveTest` corpus and little else.

---

## 19. Gap & bug inventory (complete)

Rated: 🔴 correctness (fix before any promotion) / 🟡 quality-completeness (fix per phase) / 🔵 robustness (fix opportunistically).

### 19.1 🔴 `LiveRange.interferesWith` uses OR instead of AND

`vm/compiler/ir/LiveRange.java:37`:

```java
// current (wrong): return lastUseAddress > other.getAssignAddress()       // almost always true
//                  || other.lastUseAddress > assignAddress;               // (either half alone is ~always true)
return lastUseAddress >= other.getAssignAddress()
    && other.lastUseAddress >= assignAddress;                              // correct overlap test
```

Harmless today (no caller; scan uses `expireOldRange`), fatal the moment anyone builds coalescing or graph coloring on it. Fix + unit test (ANCHOR-L2-002).

### 19.2 🔴 Wrong-code backend bugs (all in `GenericX86CodeGenerator.java` unless noted)

| # | Location | Fault | Fix sketch |
|---|---|---|---|
| B1 | `fRem` in `vm/compiler/ir/Constant.java:315` | `f1 % f2` folded as `f1 / f2` | `return getInstance(f1 % f2);` + fold test |
| B2 | `LADD/LSUB SSS :3410+` | LSB loaded from `disp2` instead of `disp1lsb` (`MOV SR1,[EBP+disp2]` where `MOV SR1,[EBP+disp1-SLOT]` belongs) — corrupts `long` adds/subs on spill | load `disp1`/`disp1-SLOTSIZE` for op1, `disp2`/`disp2-SLOTSIZE` for op2; differential-test `ladd/lsub` spill + reg shapes |
| B3 | `SpecialCallAssign` (~`:5484`) | result stored via `GPR.ESP` where siblings use `EBP` | use `[EBP+disp]` like `StaticCallAssign/VirtualCallAssign` |
| B4 | float `FREM` (`Fxxx32` path) | `FFREE` after `FPREM` corrupts x87 depth (should `FSTP`/`FFREEP` per loop-shape) | single-shot `FPREM`+store needs `FSTP`; multi-shot needs the `FPREM`-loop with `FSTSW AX & 0x400` retry; test `frem` incl. edge cases |
| B5 | `VarReturn`/`writeParameters` long halves | easy to regress when adding modes | pin the `[disp-SLOTSIZE]=LSB` convention with a dedicated test |

### 19.3 🔴 `computeDominatedBlocks:349` links only two levels

Only `b → idom` and one level up are registered; deeper dom-subtree traversal in `renameVariables` depends on `setIDominator`’s side-registration. Add an assertion/dump in `IRTest` (`printCFG` after `computeDominance`) and either fix to a full subtree walk or document the invariant (ANCHOR-L2-004).

### 19.4 🟡 Unimplemented quad emitters (TODO no-ops that silently miscompile if reached)

`ConstantStringAssign:4387-4390` (empty), `Checkcast:4393-4396` (empty), `InstanceofAssign:4399-4497` (fast path commented out). The checker currently prevents reaching them — **every phase that deletes a checker rejection must implement the matching emitter first** (phase plan §21 enforces this order).

### 19.5 🟡 Backend `throw` surface (must shrink phase by phase)

- Unary (`411-733`): `L2F/L2D/D2*/F2L/F2D/DNEG/LNEG` beyond narrow paths; all `(*,con)`.
- Binary: all `L*/D*` outside `SSS`; `FCMPG/FCMPL/DCMPG/DCMPL` live only in `FPX86CodeGenerator`.
- Fields/statics: wide (64-bit), float, isolated-statics paths; barriers commented out.
- 64-bit: mostly `isCode32` paths; 64-bit branches commented out/disabled.

### 19.7 🔴/🟡 Bugs found during CG-1 implementation (all fixed on `L2-MuseSpark-1.3`)

| # | Fault | Severity at find time | Fix | Pinned by |
|---|---|---|---|---|
| B6 | `LCMP SSS` stored the low-half difference back into `[disp2lsb]`, corrupting op1 whenever still live (same shape as B2) | 🔴 latent (fires in CG-3) | CMP-based rewrite: signed high-half compare, unsigned low-half compare, no scratch stores (ANCHOR-L2-00B) | T3 shape test |
| B3 ext. | `MOV [ESP+disp],EAX` result store in **all four** `*CallAssign` handlers (doc first listed one); spills are EBP-relative, ESP≠EBP after arg pushes | 🔴 latent (fires in CG-4) | ESP→EBP in Special/Virtual/Static/Interface handlers (ANCHOR-L2-008) | CG-4 call tests |
| B7 | 19 `generateCodeFor` methods never call `checkLabel`, so their address labels alias forward to the next positioned quad (verified `checkLabel:259-268` gap-fill semantics); miscompiles any branch targeting such a quad | 🔴 latent (fires in CG-4) | `checkLabel` first line in all 19 (ANCHOR-L2-00C) | CG-4 CFG tests |
| B9 | `addressLabels` sized by bytecode length but indexed by dense quad address → `ArrayIndexOutOfBoundsException` once quads outnumber bytecodes (dup/phi-moves) | 🟡 latent crash | grow-on-demand in `getInstrLabel` + route `checkLabel` through it (ANCHOR-L2-00D) | T3 dummy-quad growth |
| B8 | `IRTest` looked up `"terniary22"`; corpus spells `terniary22` → driver NPE'd | 🟡 harness | one-word fix (ANCHOR-L2-00F) | T1 suite |
| B10 | `X86TextAssembler.ccName` rejected `JP` (binary assembler fine) — broke text inspection of the FREM loop | 🔵 harness | add `JO/JNO/JP/JNP/JNS` (ANCHOR-L2-00E) | T3 FREM test |
| Q1 (downgraded) | `computeDominatedBlocks` "two-level" walk: harmless as written (direct edges come from `setIDominator`), but stale child edges accumulate across idom iterations → double rename visits + duplicate φ sources | 🔴 latent | rebuild `dominatedBlocks` from the final idom fixpoint + `clearDominatedBlocks()` (ANCHOR-L2-004) | T1 tree-exactness test |
| B11 | Shift-op copy-paste: `ISHL/ISHR` in RSR overload used `SHR_CL`; `ISHR/IUSHR` in RCR overload used `SAL_CL` (else-branches were correct) — found by the CG-2 mode matrix, audited all 48 shift cases | 🔴 live (any int shift in those modes) | correct `SAL_CL/SAR_CL/SHR_CL` per case (ANCHOR-L2-051) | T3 matrix (`sal/sar/shr` asserts) |
| B12 | `LocalVariable.clone()`/`StackVariable.clone()` dropped `location` while `MethodArgument.clone()` preserves it — broke any post-allocation clone consumer (hit via FP compare LHS) | 🟡 latent | preserve location in both clones, matching `MethodArgument` (ANCHOR-L2-052) | T3 FP-compare test |

Net CG-1: 6 pre-registered fixes (B1–B4, `interferesWith`, dominatedBlocks) + 6 implementation finds (B6–B10, Q1). 26/26 host tests green.

CG-2 (mode-matrix lock) additions: `L2ModeMatrixTest` (11 int ops × 16 reachable modes + commutative-swap + unary matrix + unary-const-throws contract + FP-compare wiring + pinned long/double limits), `L2TestVm` shared one-time VM bootstrap (VmImpl allows a single instantiation per JVM — running test classes together exposed this), FP-compare wiring `BinaryQuad.generateCode → CodeGenerator.generateCompareOP → FPX86CodeGenerator` (previously dead: nothing instantiated it; FCMP*/DCMP* fell into Mode dispatch and threw). 32/32 host tests green.

CG-3 (long/double completion) outcome: L*/D*/F* always spill (float pinning, one line) and wide constants never substitute into binary refs (gate in `BinaryQuad.doPass2`), so SSS (+RSS-LCMP, SSR/SSC shifts, (S,S)/(S,R) converts) is the only reachable wide shape — implemented: LAND/LOR/LXOR/LSHL/LSHR/LUSHR, LCMP (SSS+RSS+SSC-const), all converts except none (I2L/I2D/L2I/L2F/L2D/F2I/F2L/F2D/D2I/D2L/D2F/LNEG/DNEG), DADD/DDIV/DMUL/DREM/DSUB (pre-existing). Deferred with explicit checker rejections (clean L1 fallback): LMUL/LDIV/LREM (need multi-precision/helpers, CG-5). New finds: B13 (`(S,R)` convert group mistyped I2D/L2I/L2F/L2D as F2I — fixed I2D, others unreachable-throw), B14 (`writeParameters` casts any CONSTANT arg to IntConstant — long args crash; CG-4 scope, noted), B15 (kill/revive closure: gate+phi-pin vs same-pass copy-kills can strand a live use on a dead def — fixed by second optimize+DCE pair in `doCompile`, mirrored in tests/IRTest). Checker deletions match implemented bytecodes exactly (phase rule); corpus `ladd/lsub/land/lor/lxor` enabled, `lmul/ldiv` stay commented. 39/39 host tests green. Execution proof deferred to the oracle phase.

### 19.6 🟡 Missing subsystems

No inliner (§18.1), empty magic (§14), `GCMapIterator=null` (§16.4), call-site safepoints absent (§16.3), no SSE (§17), `Tableswitch/Lookupswitch` rejected though implemented, exception-edge approximation (§5), `O(n²)` successor wiring, global static `postOrderCounter` never reset.

---

## 20. Proposed advanced optimizations OPT-01…OPT-14

Each entry: **idea → theory → where in L2 → pseudocode → expected gain → risks → acceptance test**. Ordered by dependency (do 01–04 before 05–08; 09 needs backend calls solid; 10–14 are regalloc/code-layout wins).

### OPT-01 Constant propagation + sparse conditional constant propagation (SCCP-lite)

- **Idea.** Today `doPass2` folds only fully-constant quads. Propagate constants through copies/φs and evaluate conditional branches on constants (turn `if (2>1)` into `goto`, kill dead arms → more DCE).
- **Theory.** Wegman–Zadeck SCCP (lattice: ⊤/const/⊥ over SSA values; executable-edge marking). Full SCCP is ~200 lines; a *lite* version (propagate + fold branches, iterate to fixpoint with existing `optimize()` loop) captures 80% on `PrimitiveTest`-shaped code.
- **Where.** New `IRControlFlowGraph.sccpLite()` between `optimize()` and `removeUnusedVars()` (ANCHOR-L2-020).
- **Pseudocode.**

```
repeat:
  for q in live quads (dom order):
    v = eval(q) with lattice {TOP, CONST(c), BOTTOM}   // reuse Constant.java ALU
    if q is ConditionalBranch and cond value is CONST: rewrite to UnconditionalBranch; mark dead arm
    if q defines V and lattice(V)==CONST(c): replace uses with c (via Variable.simplify path)
until no change; then existing removeUnusedVars()
```

- **Gain.** Kills `const*`/`trivial1_` remnants fully; unlocks OPT-05 (branch opts) and OPT-06 (switch opts).
- **Test.** `PrimitiveTest.const0…const12`, new `sccp*` methods in host harness (§23.3).

### OPT-02 Global value numbering (GVN) + redundant-load/expression elimination

- **Idea.** `a+b` computed twice on all paths ⇒ reuse first. Number quads by `(op, value-numbers of operands)`; duplicates become copies (then collapse via `removeDefUseChains`).
- **Theory.** Classic GVN (Alpern–Wegman–Zadeck; or simpler “dominance-based GVN” using the idom tree already present — no RPO hash tables needed for v1).
- **Where.** New `gvn()` pass after `constructSSA`+`optimize` (ANCHOR-L2-021); key on `(BinaryOperation, vn(op1), vn(op2))` with commutativity normalization; φ-nodes get fresh numbers (conservative).
- **Pseudocode.**

```
vn = {}; for q in dom-order: if q is BinaryQuad and operands have numbers:
    key = (op, vn(a), vn(b)) normalized for commutative ops
    if key in table: q := VariableRefAssignQuad(lhs, table[key])   // reuse
    else table[key] = q.lhs
```

- **Gain.** The `terniary22` 9×`(a0+a1)` case collapses toward one add (modulo pressure). Directly beats L1A/L1B on redundant arithmetic.
- **Risk.** Must not merge across calls/monitors/volatile field loads (treat as barriers — see OPT-08).

### OPT-03 Pruned SSA + live-gated φ-deconstruction (use what exists)

- **Idea.** Placement is unpruned (φ for every DF join regardless of liveness). The pruned variant already half-exists: `deconstrucSSA(liveVars)` + `optimize(values)` + `AssignQuad.doPass3`.
- **Theory.** Cytron §“pruned SSA”: φ only for live variables.
- **Where.** Compute liveness *before* deconstruction (move `computeLiveVariables` earlier or add a light use pass), call the filtering overload (ANCHOR-L2-022).
- **Gain.** Fewer φ-moves, less register pressure, smaller code — pure win, no codegen change.
- **Outcome (implemented).** Refuted as specified — see §10B.6 correction: the filter cannot fire and post-DCE phis are all used (pinned by test). Hardening delivered; true pruning merged into OPT-11.

### OPT-04 Copy coalescing + aggressive `removeDefUseChains` generalization

- **Idea.** Extend the same-block single-use collapse to cross-block copies when safe (dominance + no interference), and coalesce φ-moves with their sources during deconstruction.
- **Theory.** Briggs–Cooper–Torczon coalescing (conservative: merge only if it cannot lengthen a live range across a conflicting def).
- **Where.** Generalize `removeDefUseChains:131` (ANCHOR-L2-023); needs B1 fix (§19.1) first since interference queries become load-bearing.
- **Gain.** Removes most φ-move and `iload/istore` shuffle overhead — visible on every method.

### OPT-05 Branch & comparison optimization

- Folds from OPT-01 plus: `TEST reg,reg` for null/zero (already), `CMP`-fusion (`cmp` once, multiple `Jcc` — needs flag-liveness, v2), redundant-compare elimination via GVN keys on `ConditionalBranchQuad`, branch-to-branch chaining (`goto L; L: goto M` ⇒ `goto M`; `if c goto L; L: return` peephole), invert-to-fall-through (swap taken/fall to delete a `JMP`).
- **Where.** `ConditionalBranchQuad` + new `branchOpt()` on CFG (ANCHOR-L2-024).

### OPT-06 Switch lowering (tableswitch/lookupswitch density + binary search)

- **Idea.** Today: PIC table if `n>4` else linear chain (and checker rejects both anyway). Proper lowering: density heuristic (`(high-low+1)/ncases ≥ ~0.5` ⇒ table, else sorted binary search or balanced `CMP+JE` tree; range-check once hoisted).
- **Theory.** Standard switch lowering (cf. `gcc`/`HotSpot`switch strategies; JVM spec §3.10 `tableswitch`/`lookupswitch`).
- **Where.** `TableswitchQuad/LookupswitchQuad.generateCode` + checker deletions (ANCHOR-L2-012).

### OPT-07 Peephole + addressing-mode selection (2-address x86)

- **Idea.** `supports3AddrOps=false` forces `MOV+op` everywhere. A peephole over emitted quads (or a pre-pass rewriting `Mode`s) recovers `LEA` for `a*4+b`-style address math, folds `PUSH/POP` pairs, uses `XOR reg,reg` for zeroing, picks `TEST` vs `CMP`, merges adjacent `[EBP]` accesses.
- **Where.** Post-alloc quad rewriter before `generateCode` (ANCHOR-L2-025) — machine-independent shape, x86-specific patterns in `GenericX86CodeGenerator`.

### OPT-08 Loop optimizations: LICM, strength reduction, induction variables

- **Idea.** The highest-ROI classical trio, in dependency order: (1) **LICM** hoist loop-invariant quads to preheader (needs loop detection — back-edges already identified by `yieldPoint`’s `target<address` test; build natural loops from them); (2) **strength reduction** (`i*4`→`i<<2`, `i*const`→`LEA`); (3) **induction-variable** tightening (increment reuse).
- **Theory.** Allen–Cocke intervals / natural loops from back-edges; Muchnick ch. 7–8.
- **Where.** New `LoopAnalysis` (back-edge ⇒ loop via CFG reverse reachability) + `licm()` + strength patterns in `BinaryQuad` lowering (ANCHOR-L2-026/027).
- **Gain.** Loop-heavy `appel/simpleWhile` corpus methods are where L2 must visibly beat L1A/L1B.

### OPT-09 Method inlining at IR level (or pre-IR via OptimizingBytecodeVisitor)

- **Idea.** No inliner = call-heavy code can never beat L1A/L1B. Two options: (a) run the existing `OptimizingBytecodeVisitor` (SIZE_LIMIT=32) *before* `IRGenerator` (cheap, reuses L1 policy); (b) true IR inlining (splice callee quads, remap `MethodArgument→actuals`, `VarReturn→copy+goto`). Ship (a) first, then (b).
- **Theory.** Muchnick ch. 13; keep `MAX_INLINE_DEPTH` bounded (L1’s `-1` = unbounded is unsafe for IR blowup — set depth 2–3 + size budget).
- **Where.** `X86Level2Compiler.doCompile` prolog (a) or new `CFG.inlineCallsite` (b) (ANCHOR-L2-028).

### OPT-10 Critical-edge splitting + lost-copy/swap-safe φ-lowering

- **Idea.** Today’s deconstruction appends moves to predecessor blocks — wrong if a predecessor has multiple successors (critical edge) or φs permute values (swap problem). Split critical edges with fresh blocks; sequence parallel copies via a temp (or `XCHG`).
- **Theory.** Standard SSA destruction (Sreedhar et al.; Briggs et al.).
- **Where.** `deconstrucSSA` (ANCHOR-L2-005). Required before OPT-04 aggressive coalescing and before promoting switches/exceptions (more joins ⇒ more exposure).

### OPT-11 Liveness fixpoint (live-in/out) + interference graph

- **Idea.** Today liveness is flat intervals. A backward per-block fixpoint (`liveOut = ∪ liveIn(succ)`) enables pruned SSA (OPT-03), precise DCE across blocks, and a real interference graph for coalescing/graph-coloring if linear scan ever saturates.
- **Theory.** Aho–Sethi–Ullman dataflow; Chaitin coloring as fallback reference.
- **Where.** `IRControlFlowGraph.computeLivenessFixpoint` (ANCHOR-L2-029). Keep linear scan as allocator; graph only informs coalescing/spill choice initially.

### OPT-12 Trace/block layout + fall-through maximization

- **Idea.** Emission order = CFG array order today. Order blocks so hot fall-throughs are adjacent (deletes `JMP`s, helps I-cache and the fetch window): DFS from entry following the likely-taken edge (loop back-edges last), keep `checkLabel` consistent.
- **Where.** Block-order permutation between `fixupAddresses` and `generateCode` (ANCHOR-L2-030).

### OPT-13 SSE scalar FP (XMM) instead of x87

- **Idea.** Both L1s and L2 are x87-only. Scalar SSE (`MOVSS/ADDSS/…`, `UCOMISS`, `CVTSI2SS`) is shorter, faster, and avoids x87 stack-depth bugs (B4). Gate on `cpuid` SSE (L1 already has `XMMs32/XMMs64` pools + `FPCompilerSSE` skeleton — port the pattern).
- **Where.** New SSE paths in `GenericX86CodeGenerator` + `X86RegisterPool` XMM extension (ANCHOR-L2-031).

### OPT-14 Spill-cost tuning, live-range splitting, callee-saved use

> **STATUS (2026-11-11): stage 1 (spill-cost by loop depth) + trap-precision
> spill forcing LANDED as ANCHOR-L2-248/249; GUEST-VALIDATED on the pure-L2
> boot (bootl2 PASS x2, "shell + 4 gc rounds, exception-free").**
> `assignLoopSpillCosts` (natural loops via idom back edges, `cost(v) =
> Σ 2^depth` over refs) + `isRealCall`/`isTrapOnly` split in `forcedSpills` +
> the ENTRY-SPAN rule (rule c: force any non-argument range whose interval
> crosses a handler entry -- the exceptional transition clobbers pooled
> registers and post-join reads receive the value over the handler edge);
> kill switch `jnode.l2.trapreg`. Shipped trap-only set = getfield +
> throwing binaries ONLY: the ARRAY-quad relaxation measured UNSOUND at
> boot (panic at createBasicBlocks qb_44, null element from upstream heap
> corruption; loads-only variant hangs after plugin load) -- the array
> cubes clobber pooled scratch registers in shapes the legacy blanket span
> was masking. Measured on the MiniSieve probes (host emission): memory-RMW
> loop counters 8→0, forced 17/21/27 → 15/15/15, runSieve RMW 5→3.
> Stages 2–4 (splitting, callee-saved, long pairs) remain open below.
>
> **STATUS (2026-11-11, ANCHOR-L2-252) — the array-span relaxation mechanism
> is PARTLY identified and one instance is FIXED; rule (d) stays shipped
> because a second mechanism remains.** The 2026-11-07 bisection ("no strict
> subset of (ref, index, value) is boot-green") had one already-fixed cause:
> `GenericX86CodeGenerator`'s 4-byte array-store cube picked its value
> staging temp as `sr2 = SR1 == EAX ? EBX : EAX` WITHOUT excluding the array
> ref (base pointer). With the ref EBX-homed the emitter produced
> `push ebx; mov ebx,[value]; mov [ebx+eax*4+4],ebx; pop ebx` — the store
> dereferenced the VALUE as its base (guest signature of the bisection:
> `mov [ebx+eax*4+4],ebx`, CR2 0x1E8, null base). Fix: `dstReg == EBX ?
> EDX : EBX` (EDX is unpooled in `X86RegisterPool`, hence always free).
> Guards (both green, first has the recorded red proof):
> `L2PipelineTest.testOpt14ArrayStoreRegBaseValueTempDisjoint` (forces the
> cell by overriding the ref's post-allocation home to EBX; red proof =
> the unfixed emitter's `mov dword[ebx+4+eax*4],ebx`, base == value) and
> `testOpt14RegRefStoreRelaxedValueTempDisjoint` (natural shape: getstatic
> ref + argument index/value, `jnode.l2.arrayforce=false`).
> Kill switch added: `jnode.l2.arrayforce` (default true = rule (d)).
> The prize, measured on the host for `PrimitiveTest.bceFold` (the
> MiniSieve#storeLoop geometry): rule (d) costs one per-iteration reload of
> the array ref (`mov eax,dword[ebp-16]` from the forced stack home);
> relaxed, the ref stays in ESI — the loop RMW goes **1 → 0**.
> **STILL OPEN:** guest boot validation of the full relaxed image (rebuild
> the pure-L2/L2 ISO with `-Djnode.l2.arrayforce=false` and bootl2; MiniSieve
> flagship RMW 1 → 0 on the relaxed boot). If green, rule (d) can be retired
> or kept as a permanent kill switch.


- **Idea.** Today: 3 GPRs, size-sorted spills, no splitting, args pinned. Improvements in order: spill-cost by loop depth (needs OPT-08 loops) → range splitting at loop boundaries → using callee-saved regs (`save/restoreRegisters` are NOPs today — wire them) → `long` in register pairs.
- **Where.** `LinearScanAllocator` + `X86StackFrame` (ANCHOR-L2-032).

### OPT dependency graph

```
CG-1 (bugfixes) ──▶ OPT-03 ──▶ OPT-04 ──▶ OPT-10 ──▶ OPT-11
      │                 │
      ▼                 ▼
   OPT-01 ──▶ OPT-02 ──▶ OPT-05 ──▶ OPT-06 ──▶ OPT-12
      │                                    ▲
      ▼                                    │
   OPT-07 ◀── OPT-08 (LICM/SR) ──▶ OPT-14 ─┘
      │
   OPT-09 (inline) ──▶ OPT-13 (SSE, needs FP backend solid)
```

   OPT-09 (inline) ──▶ OPT-13 (SSE, needs FP backend solid)
```

---

---

## 20B. OPT impact evaluation & effort estimates — deep dive

> Reading contract per OPT: **Mechanism** (how it works, deeper than §20) → **L2 integration** (exact methods/signatures to add or change) → **Worked example** (on corpus, illustrative dumps) → **Impact** (size/speed/scope/compile-time/risk, scored 1–5) → **Effort** (size + implementer-days including tests + dependencies).
>
> Effort scale (one lower-grade-LLM implementer + reviewer, tests included): **XS** <0.5d · **S** 0.5–1.5d · **M** 2–5d · **L** 1–3wk · **XL** 3+wk.
> Impact scale: **1** negligible · **2** small/measurable · **3** solid win on some methods · **4** broad win · **5** transformational for a code class.
> Scores are projections to be confirmed on the §24.4 scoreboard; wherever a number is a guess it is marked *(proj.)*.

### OPT-01 SCCP-lite — mechanism, deeper

Full SCCP (Wegman–Zadeck) maintains a lattice per SSA value — `⊤` (unknown), `CONST(c)`, `⊥` (overdefined/varying) — plus an executable-edge set, and iterates `eval` over φs and branches to fixpoint. The *lite* version proposed here keeps the lattice but skips executable-edge marking in v1 (all edges executable): that loses only the "dead-region" precision for regions guarded by never-taken paths, which v2 recovers. What v1 *does* capture, and why it matters for L2 specifically:

1. **Constant branch resolution.** `ConditionalBranchQuad` with a `CONST`-lattice condition rewrites to `UnconditionalBranchQuad` (keep successor lists consistent: drop the dead successor, keep `stackOffset` bookkeeping valid). Dead arms become unreachable ⇒ existing `removeUnusedVars` + a reachability sweep delete whole regions — this is the DCE multiplier (§10B.4).
2. **φ-aware constant flow.** `t_3 = φ(5, 5)` ⇒ `t_3 = CONST(5)` without any backend change (`PhiOperand` sources already carry versions; lattice join over sources is 10 lines).
3. **Feeds OPT-02/05/06.** GVN keys become constants more often; branches fold before `branchOpt`; switch keys resolve to single targets.

**L2 integration (concrete).**

```java
// IRControlFlowGraph.java — new, called between optimize() and removeUnusedVars()
public void sccpLite() {
    Map<Variable, Lattice> lat = new HashMap<Variable, Lattice>(); // TOP default
    boolean changed = true; int rounds = 0;
    while (changed && rounds++ < 10) {          // bound; assert convergence on corpus
        changed = false;
        for (b : bblocks) for (q : b.getQuads()) {
            if (q.isDeadCode()) continue;
            changed |= evalQuad(q, lat);        // fold/branch-rewrite, reuses Constant.java ALU
        }
    }
    changed |= sweepUnreachable();              // Lunar: blocks whose preds all died ⇒ kill quads
}
```

`Lattice` = tiny 3-state class (`TOP/CONST/BOTTOM`, `join()`); `evalQuad` handles `ConstantRefAssign` (seed), `BinaryQuad/UnaryQuad` (ALU over lattice — reuse `Constant.iAdd…` when both sides `CONST`), `VariableRefAssign` (copy lattice), `PhiAssignQuad` (join sources), `ConditionalBranchQuad` (rewrite when `CONST`). ~150–200 lines + tests.

**Worked example** (`int f(){ int x = 2*3; if (x > 5) return 1; else return 2; }`, illustrative):

```
After existing opt:  x_1 = const 6;  c_1 = (x_1 > 5);  br c_1, B1, B2
SCCP-lite round 1:   c_1 = CONST(true) → rewrite br → goto B1; B2 unreachable
Sweep:               B2 quads dead → removeUnusedVars kills (return 2) slice
Net: method ≈ (x_1 dead too) → return 1. Saved: compare + branch + arm ≈ 6–10 instructions.
```

**Impact.** Size 3–4 *(proj.)*: kills dead regions, not just dead expressions; compounds every downstream pass (fewer quads ⇒ fewer ranges ⇒ fewer spills). Speed 3: removes branches (mispredicts) on constant guards; enables loop-bound constants for OPT-08. Scope: any method with constant guards, debug flags (`static final boolean DEBUG`), enum ordinals. Compile-time: +1 bounded fixpoint over quads (~10 rounds max, typically 2–3). Risk: **medium-low** — the rewrite must preserve successor/stackOffset invariants; the bound + convergence assert + differential tests contain it.
**Effort: M (3–4d)** incl. `L2OptCorpus.sccp*` methods + unreachable-sweep tests. Depends on: CG-1 (correct ALU). Unlocks: OPT-02/05/06.

### OPT-02 GVN — mechanism, deeper

Dominance-based value numbering walks blocks in dominator order carrying a scoped table `key → defining Variable`. Key for `BinaryQuad` = `(BinaryOperation, vn(op1), vn(op2))` with operand-order normalization for commutative ops (order by `(index, ssaValue)`); `vn` of a `Constant` = the constant itself; φ-nodes and call results get fresh numbers (conservative: never merged). On a hit, the duplicate quad becomes `VariableRefAssignQuad(lhs, firstDef)` — the existing collapse/DCE chain then deletes it if truly redundant. Barriers (`Call*`, `Monitor*`, `Throw`, `RefStore/StaticRefStore/ArrayStore`, and later volatile loads) **clear the table** (conservative aliasing; field-load forwarding is a v2 refinement, not v1).

Why dominance-order + scoping instead of RPO hash tables: the idom tree and `dominatedBlocks` already exist; scoping (push table size on block entry, truncate on exit) gives correct kills across joins for free.

**L2 integration (concrete).**

```java
// IRControlFlowGraph.java — new, called after sccpLite()
public void gvn() {
    Map<GvnKey, Variable> table = new HashMap<GvnKey, Variable>();
    gvnWalk(startBlock, table);   // DFS over dominatedBlocks (+ orphan handler blocks, same pattern as renameVariables)
}
private void gvnWalk(IRBasicBlock b, Map<GvnKey,Variable> table) {
    int mark = table.size();
    for (q : b.getQuads()) {
        if (q instanceof BinaryQuad) { key = normalizedKey(q); ... hit? → replace with copy : table.put(key, q.lhs); }
        if (q is barrier) table.clear();
    }
    for (c : b.getDominatedBlocks()) gvnWalk(c, table);
    truncate(table, mark);        // scope exit
}
```

~150 lines + tests. `GvnKey` = small value class (`op, vn1, vn2, isCommutative-normalized`).

**Worked example** (`terniary22`: 9× `(a0+a1)` — the corpus’s purpose-built GVN probe, illustrative):

```
Before: s1=a+b; s2=a+b; s3=s1+s2; s4=a+b; ...   (9 adds, many live ranges)
GVN:    s2→copy(s1); s4→copy(s1); ...  → collapse/DCE leave s1 (+ dependents)
After:  ≈1 live add feeding the reduction tree. Saved ≈8 adds ≈ 8–24 instructions + pressure relief.
Acceptance threshold (scoreboard): terniary22 live BinaryQuad(IADD) count ≤ 2 after OPT-02.
```

**Impact.** Size 4 *(proj.)* on redundant arithmetic (the exact shape L1A/L1B can never touch — single-pass visitors have no cross-statement memory). Speed 3–4: fewer ALU ops + fewer spills. Scope: medium — needs repeated expressions (common in address math, unrolled loops, macro-expanded code; rare in hand-minimal methods). Compile-time: O(quads), one walk. Risk: **medium** — the barrier list must be complete; missing one (e.g. merging across a `Monitorenter`) is a silent miscompile. Mitigation: conservative default (clear on *any* non-pure quad in v1; whitelist pure ops instead of blacklisting barriers).
**Effort: M (3–5d)** incl. barrier tests + `gvnDupAdd/gvnBarrier` corpus methods. Depends on: OPT-01 (constants sharpen keys), CG-1. Unlocks: OPT-05/07/08.

### OPT-03 Pruned SSA — mechanism, deeper (the cheapest item on the board)

Unpruned placement inserts φ for every DF join of every defined index, even when the joined value is never used afterward (dead locals, overwritten-before-read temps). Pruning = φ only for *live* variables. L2 already owns both halves: liveness (`computeLiveVariables`) and the filtering deconstructor (`deconstrucSSA(liveVars):448`) + `doPass3`. The work is *wiring*: compute a use-set before deconstruction and call the filtering overload. No lattice, no fixpoint, no backend change.

**L2 integration:** in `doCompile`, move `computeLiveVariables()` above `deconstrucSSA()` (or add a light pre-use pass — cheaper and sufficient: `getVariableUsage()` already exists at `:156`), call `deconstrucSSA(liveVariables)`, keep everything else identical. ~20 lines + assertions (φ-move count on `terniary*` must not increase; ideally −10–25%).
**Worked example:** `trivial1_`’s dead `b, c` currently still get φ-moves at joins before DCE kills them; pruned placement never materializes those moves — the DCE iterations in §10B.4 shrink from 3 rounds to 1 on that method.
**Impact.** Size 3 *(proj.)*: 10–25% fewer φ-moves on branchy methods; small absolute numbers per method but *universal* (every method with a join benefits) and it relieves the allocator on exactly the methods closest to spilling. Speed 2 (moves are cheap; pressure relief is the gain). Risk: **low** — filtering only removes moves for provably unused variables; any mistake shows as a missing-def assertion in `IRTest` dumps, not silent miscompile.
**Effort: S (≤1d).** Depends on: nothing (do it first). Unlocks: makes OPT-04/10 measurements cleaner.

> **Implementation outcome (OPT-03 session, branch `L2-MuseSpark-1.3`): REFUTED as specified — do not wire the filtering overload into `doCompile`.** Two findings:
> 1. `AssignQuad.computeLiveness:113-121` adds every LHS to the live set unconditionally, so `computeLiveVariables()` pre-deconstruction contains *all* defined variables and the `:448` filter (`contains(lhs)`) can never fire.
> 2. Deeper: `removeUnusedVars` already iterates use-count DCE to fixpoint (killing dead phis and their slices), so post-DCE every surviving phi has ≥1 live use by construction — there is nothing left for a live-gated deconstruction to prune. Pinned empirically by `L2PipelineTest.testAnchorL2_022_postDcePhisAllUsed` (all corpus methods; fails if DCE ever becomes incomplete, which is exactly when the filter would matter).
>
> What was delivered instead (zero behavior change): hardened the `:448` overload via a shared `deconstructPhiList` (sort + `MethodArgument` null-guard — as written it NPE'd on arg-sourced phis like `c ? a0 : 1` and misordered phi-of-phi chains), so the trap is gone for future callers. **Genuine pruning needs block-level liveness before placement — that is OPT-11's fixpoint; OPT-03's goal is merged into OPT-11.** The measurable region-killing belongs to OPT-01 (SCCP + DCE re-run), not here.

### OPT-04 Coalescing + generalized copy collapse — mechanism, deeper

Today’s collapse (§10B.5) is same-block + single-use. Generalization: merge a copy `x = y` (including φ-moves) when `def(y)` dominates `use(x)`-region and no interfering definition of `y`’s value lies between — i.e. conservative Briggs-style coalescing where the "interference test" is the *fixed* `LiveRange.interferesWith` (hence the hard dependency on ANCHOR-L2-002). Ship in two steps: (a) φ-move/source coalescing *inside* `deconstrucSSA` (when a φ has one live source, or all sources are the same version, emit zero moves and alias); (b) cross-block `x=y` merge under dominance + non-interference. Step (a) alone captures most of the φ-move tax.

**L2 integration:** generalize `removeDefUseChains:131` with a dominance query (`isDominatedBy` via idom chains — already walkable) + interference query (fixed `interferesWith`); add single-source φ shortcut in `deconstrucSSA:399`. ~150–250 lines + tests.
**Worked example** (join feeding straight into return — every `terniary*` method, illustrative):

```
De-SSA today:   B1: t_3 = t_1;  B2: t_3 = t_2;  B3: return t_3     (2 moves)
With (a):       sources differ → moves stay, but collapse pass sees single-use → ... (unchanged here)
Single-source:  B1: t_3 = t_1;  B2: t_3 = t_1   (same version both sides) → zero moves, B3: return t_1
```

**Impact.** Size 3–4 *(proj.)*: removes most φ-move and load/store-shuffle overhead — visible on *every* method (copies are the most common quad). Speed 2–3 directly, 3–4 via pressure (coalescing is the highest-leverage pressure relief after GVN). Scope: universal. Compile-time: small (dominance walks are short). Risk: **medium** — interference queries become load-bearing; the B1 fix + OPT-11’s precise liveness are the safety net. Constrain v1 to (a) + same-`def.block`-dominates cases; full cross-block is v2.
**Effort: M (3–4d)** for (a)+conservative (b). Depends on: ANCHOR-L2-002 (hard), OPT-03 (cleaner measurements), OPT-10 for the aggressive variant. Unlocks: OPT-14 precision.

### OPT-05 Branch & comparison opts — mechanism, deeper

Five sub-rules, in implementation order (each independently shippable and testable):

1. **Fold** (free with OPT-01): constant conditions already rewritten; this rule just owns the `ConditionalBranchQuad → UnconditionalBranchQuad` constructor path + successor surgery.
2. **Chain**: `goto L; L: goto M` ⇒ `goto M`; `if c goto L; L: <empty>; M:` ⇒ retarget to `M`. Needs a block-skip walk (bounded, e.g. 8 hops) run after every structural pass (SCCP, LICM preheader splits, critical-edge splits all create chains).
3. **Invert-to-fall-through**: if the taken successor is the next emitted block and the fall-through isn’t (or vice versa), flip the condition (`IFEQ↔IFNE`, `IFLT↔IFGE`, … — `BranchCondition` enum already pairs them) and swap successors, deleting one `JMP`. Interacts with OPT-12 layout (layout decides order; this rule exploits it).
4. **Redundant-compare kill**: GVN keys extended to `ConditionalBranchQuad` conditions — `if (a>b) …; if (a>b) …` with no barrier between ⇒ second compare reuses the first (as a branch on the same version pair; flag-reuse `Jcc`-fusion is x86-v2 work, skip in v1).
5. **`TEST`-selection** (peephole-adjacent): null/zero compares already use `TEST`/`CMP 0`; extend to `x & c == 0` shapes in v2.

**L2 integration:** new `branchOpt()` on `IRControlFlowGraph` (rules 1–4, ~120 lines) + condition-negation helper on `BranchCondition`; run after OPT-01 and after OPT-12; keep `yieldPoint` on surviving back-edges (never delete/retarget a back-edge into a non-branch without re-adding the safepoint — assertion).
**Impact.** Size 2–3 *(proj.)*: −1 `JMP` per inverted branch, chains collapse (each chain link is a whole block’s branch). Speed 3: fewer taken branches ⇒ fewer mispredicts; fall-through layout is the single most reliable branch speedup on x86. Scope: every method with branches (i.e. all non-trivial code). Risk: **low-medium** — successor-list surgery is the delicate part; the `Tableswitch/Lookupswitch` `targetBlocks[]`-by-`startPC` resolution (§15.8) must be re-run after any retarget (assertion in ANCHOR-L2-024).
**Effort: S–M (2–3d).** Depends on: OPT-01 (fold fuel), OPT-12 for rule 3’s full value (but rules 1–2 stand alone).

### OPT-06 Switch lowering — mechanism, deeper

Today: PIC jump-table when `n>4` (32-bit) else linear `CMP+JE` — and the checker rejects both. Proper lowering, standard recipe (cf. HotSpot/`gcc`):

1. **Density test**: `density = ncases / (high − low + 1)`; `density ≥ ~0.5` ⇒ table (existing PIC sequence), else sorted **binary-search tree** over matches (new; `log2(n)` compares worst-case vs `n/2` average for linear).
2. **Range-check hoisting**: one unsigned compare `(key−low) > (high−low)` ⇒ default, instead of per-case bounds logic.
3. **Sparse-few shortcut**: `ncases ≤ 3` ⇒ linear chain (branch predictor friendly, no table footprint).
4. Thresholds are tunables — expose as constants, calibrate on the scoreboard (table costs I-cache + a data load; binary search costs mispredicts).

**L2 integration:** extend `TableswitchQuad/LookupswitchQuad.generateCode` + a shared `emitBinarySearch(matches[], targetLabels)` helper in `GenericX86CodeGenerator`; delete checker rejections per ANCHOR-L2-012/013; corpus: dense/sparse/negative-key/`default`-only switches (new `L2OptCorpus.switch*`).
**Impact.** Size 2–3, speed 2–3 *(proj.)*: switches are rare in most code (hence the modest score) but *pathological* when hot (interpreters, state machines, generated parsers — including, notably, bytecode interpreters). Scope: narrow-but-deep. Risk: **medium** — jump-table emission (PIC `CALL/POP/LEA/ADD/JMP`) is the most address-sensitive code in the backend; every new shape needs bounds tests (key = low−1, low, high, high+1, `Integer.MIN/MAX`).
**Effort: M (3–5d)** incl. checker deletion + edge tests. Depends on: CG-4 switch enablement. Unlocks: real-world methods with switches stop falling back to L1.

### OPT-07 Peephole + addressing-mode selection — mechanism, deeper

`supports3AddrOps=false` forces `MOV dst,src; OP dst,extra` everywhere, and each `Mode` overload was written independently, so systematic sloppiness exists: `PUSH [EBP+x]; POP [EBP+y]` pairs that could be one `MOV`, `MOV reg,0` that should be `XOR reg,reg`, `IMUL reg,4` that should be `SHL reg,2`, `ADD`+`ADD` address shapes that should be one `LEA`, back-to-back `[EBP]` accesses that could share a loaded register. Two complementary implementations: (a) **pre-pass `Mode` normalization** — rewrite quads to cheaper modes before allocation (e.g. mark `x*4` for `LEA` treatment, fold `+0`/`*1` — machine-independent, testable without asm); (b) **post-emit peephole patterns** in `GenericX86CodeGenerator` (x86-specific, verified against `X86TextAssembler` output). Ship (a) first (safer, portable), then the top-5 (b) patterns by frequency.

**L2 integration:** new `peephole()` between `fixupAddresses()` and `generateCode()` (ANCHOR-L2-025); patterns as small `(match→rewrite)` rules with a bounded window (1–2 quads); each rule has a positive + negative test.
**Impact.** Size 3 *(proj.)*: 5–15% fewer instructions on straight-line code (the `MOV+op` tax is everywhere). Speed 2–3: fewer µops, better pressure on decode; `LEA`/`XOR`-zeroing also relieve execution ports. Scope: universal. Compile-time: negligible. Risk: **low** — peephole rules are local and each is independently revertible; the standing rule is *no rule may change semantics of flags/memory order*, enforced by keeping memory-touching patterns out of v1.
**Effort: M seed (2d) + ongoing (each new pattern ~0.5d).** Depends on: mode-matrix lock (CG-2/ANCHOR-L2-010) so patterns don’t fight uncovered modes.

### OPT-08 Loops (LICM + strength reduction + induction variables) — mechanism, deeper

The highest-ROI classical trio, strictly ordered:

1. **Natural-loop construction.** Back-edges are already identified by the `yieldPoint` predicate (`target < address`). Loop of back-edge `n→h` = `{h} ∪ {m : m reaches n without passing through h}` (reverse CFG walk). Preheader = fresh block on the header’s non-back-edge entries (split). This `LoopAnalysis` (~100 lines) is shared infrastructure for LICM, spill-cost-by-depth (OPT-14), and loop-aware layout (OPT-12).
2. **LICM.** Hoist quads whose operands are loop-invariant (defined outside, or already hoisted) and side-effect-free (pure ALU on invariants; *never* calls/loads-from-heap in v1 — same barrier list as GVN) to the preheader. Safety condition (standard): the quad must dominate all loop exits *or* dominate the loop’s uses — v1 uses the simple sufficient form (hoist only if the defining block dominates every use inside the loop), v2 refines.
3. **Strength reduction.** `i*2^k ⇒ i<<k`; `i*C ⇒ (i<<a)+(i<<b)` when popcount(C) ≤ 2 else `LEA` shape; unsigned `i/2^k ⇒ SHR`, `i%2^k ⇒ AND`; float `x*2.0 ⇒ x+x` (exact per IEEE, no rounding change — safe; other float SR needs care and stays out of v1). Every rule guarded by signedness/overflow semantics (`JLS §15.17–15.18`); negatives in differential tests.
4. **Induction variables (v2).** Recognize `i = i + c` update shapes; reuse the incremented value across uses instead of recomputing.

**L2 integration:** `LoopAnalysis` (new file or CFG methods) + `licm()` + SR patterns in `BinaryQuad` lowering/pre-pass (ANCHOR-L2-026/027). Loop-depth metadata stored on blocks for OPT-14 reuse.
**Worked example** (`appel`/`simpleWhile`-shaped loop with invariant `n = a+b` used per iteration, illustrative):

```
Before: loop body:  t = a+b;  ... use t ...      (add executes N times)
LICM:   preheader:  t = a+b;  loop body: ... use t ...   (add executes once)
Saved: (N−1) adds. For N=10⁶: ~10⁶ instructions + the pressure relief of one fewer live range in the loop.
```

**Impact.** Size 2–4 *(proj.)* (code *moves*, shrinking hot paths at slight cold-path cost — the right trade). Speed **5 on loop-heavy code**: LICM + SR on hot loops is historically the largest single AOT win class; this is where L2 must visibly beat L1A/L1B (their template visitors cannot hoist anything). Scope: any loop (ubiquitous). Compile-time: loop analysis is linear-ish; LICM is one walk per loop nest. Risk: **medium-high** — hoisting past (or into) side effects, exception edges, and safepoints is the classic miscompile source. Containment: pure-ALU-only v1, barrier list shared with GVN, `yieldPoint` preserved on back-edges (never hoist the safepoint itself), differential tests with `N ∈ {0, 1, 2, 1000}` (zero/one-trip loops catch off-by-hoist errors).
**Effort: SR = S (2d); loop analysis + LICM = M–L (5–8d).** Depends on: OPT-01/02 (invariance detection reuses lattice/GVN keys), GVN barrier list. Unlocks: OPT-14 loop-depth spill costs; the L2-vs-L1 benchmark story.

### OPT-09 Inlining — mechanism, deeper (the biggest unlock, in two steps)

No inliner = call-heavy code can *never* beat L1A/L1B (call/return + arg shuffling dominate). Two steps, deliberately decoupled:

**Step 1 — pre-IR inlining (cheap, ~1–2d).** Run the *existing* `OptimizingBytecodeVisitor` (`SIZE_LIMIT=32`, but **bound depth to 2–3** — L1’s `MAX_INLINE_DEPTH=-1` unbounded policy is unsafe for IR blowup) *before* `IRGenerator`. L2 then compiles already-inlined bytecode with zero IR-splicing code. Captures getters/setters/tiny helpers — the majority of call sites by count.

**Step 2 — IR inlining (~1–2wk).** Splice callee quads at the call site: remap `MethodArgument → actual` (constants propagate beautifully here — inlining *multiplies* OPT-01/02’s value), `VarReturn → copy-to-fresh + goto join`, rebuild dominance locally (recompute idom for the spliced region; full recompute is simplest and fast enough at these method sizes). Budget: `calleeQuads ≤ 32` (same spirit as L1) + depth ≤ 2 + total growth cap per method (e.g. 3×). Never inline synchronized/magic/native/oversized callees in v1; virtual/interface calls inline only the statically-bound (final/private/monomorphic-guarded — v1: final/private only, matching the existing `VirtualCall` fast-path predicate in `Generic:5508+`).

**Impact.** Size 2–4 (code grows at inline sites, shrinks globally if it enables DCE/GVN across the boundary — net usually +, accepted for speed). Speed **5 on call-heavy code** *(proj.)*: eliminates call/return + prolog/epilog + arg shuffling per site *and* unlocks cross-boundary constant propagation, GVN, and LICM (a constant actual argument can collapse an entire inlined loop nest — the classic inlining multiplier). Scope: every non-trivial program. Compile-time: +IR growth (bounded by budget) + dominance recompute. Risk: **high for step 2** (exception tables of callee/caller must merge; `monitorenter` balance; recursion guard) — hence step 1 first, and step 2 behind the growth cap + a dedicated inline test battery (recursive, virtual, synchronized-rejected, exception-in-callee cases).
**Effort: step 1 = S (1–2d); step 2 = L (1–2wk).** Depends on: call backend solid (CG-4), OPT-01/02 (multiplier), dominance recompute tested. This is the promotion-critical optimization: without it, L2 wins loops but loses programs.

### OPT-10 Critical-edge splitting + safe φ-lowering — mechanism, deeper

Two related correctness upgrades sharing one implementation:

1. **Critical-edge splitting.** Edge `p→b` is critical if `p` has multiple successors *and* `b` has multiple predecessors. Today’s deconstruction appends φ-moves to `p` — on a critical edge that code also executes for *other* successors of `p` (wrong values on the wrong path in the general case; today masked by the limited compiled subset). Fix: insert a fresh block on each critical edge that carries a φ needing materialization; moves go there. (~60 lines; uses the same `add-before-BranchQuad` invariant from `IRBasicBlock.add:170`.)
2. **Parallel-copy sequencing (swap/lost-copy).** When one block must perform `{a=b, b=a}` (or longer permutations — arises with multiple φs sharing sources), naive sequential emission loses a value. Fix: detect cycles in the copy batch; break 2-cycles with `XCHG` (reg-reg) or a spill temp; longer cycles via one temp + ordered moves. (Lost-copy: `a=b` killing `b` needed by a later copy in the same batch — same temp treatment.)

You need this *before* switches/exceptions/monitor-heavy code compile at scale (more joins ⇒ more critical edges + copy batches) and before aggressive OPT-04. It is filed as an "optimization" because without it the others are capped — treat its priority as correctness-gated-by-CG-4.

**Impact.** Direct size/speed 2 (a few extra blocks on critical edges; occasionally one temp). Indirect: **unlocks** OPT-04-aggressive, OPT-06 tables, CG-4 handlers at full generality — score it as an enabler, not a win. Risk: **medium** — edge surgery must keep successor lists, `startPC` switch resolution, and `yieldPoint` back-edge predicates consistent (assert all three after splitting).
**Effort: M (3d).** Depends on: nothing to start; required by CG-4-late + OPT-04-aggressive.

### OPT-11 Liveness fixpoint — mechanism, deeper

Today: flat `[assignAddr, lastUseAddr]` intervals aggregated globally (`computeLiveVariables`). A backward per-block fixpoint gives *where* each value is live, not just *when*:

```
liveIn[b]  = use[b] ∪ (liveOut[b] − def[b])
liveOut[b] = ⋃ liveIn[s] for s in successors(b)
iterate reverse-postorder to fixpoint (bounded; bitsets over variable indices)
```

Uses: (a) precise DCE across blocks (today’s use-count DCE is global and over-conservative near joins); (b) exact interference for OPT-04 (replaces interval overlap); (c) pruned-φ precision beyond OPT-03’s use-set; (d) per-edge spill-cost accounting for OPT-14. Keep the flat intervals for the allocator itself until the graph version is validated side-by-side (run both, assert agreement on corpus — a 20-line cross-check that buys certainty).

**Impact.** Direct 2–3 (cleaner DCE near joins, fewer dead moves surviving). Indirect 4 as infrastructure (it sharpens OPT-03/04/08/14 simultaneously). Compile-time: bitset fixpoint, trivial at these sizes. Risk: **low-medium** — new analysis, but read-only (it informs other passes; mistakes degrade quality, and the cross-check catches them, rather than miscompiling).
**Effort: M (3–4d)** incl. cross-check + `use/def` computation per quad kind. Depends on: quad `getDefinedOp/getReferencedOps` contracts (already exist — the fixpoint is mostly assembly work).

### OPT-12 Trace/block layout — mechanism, deeper

Emission order = CFG array order today (whatever `createBasicBlocks` produced). Layout pass: order blocks so the likely-hot successor is physically next (fall-through, no `JMP`): DFS from entry preferring the loop-body/fall-through edge, loop headers grouped with bodies, back-edges kept backward (required — `yieldPoint`’s `target<address` predicate *and* the safepoint strategy assume backward = loop-closing). Cold arms (unreachable-swept remnants, `default:` stubs, overflow paths) sink to the end. After permutation: re-verify `checkLabel` gap-filling + successor `startPC` resolution (switches!) + back-edge set recomputation.

Why it matters on x86 specifically: fall-through saves the `JMP` (2–5 bytes + frontend slot), sequential code prefetches better, and branch predictors learn not-taken fall-throughs fastest. It also multiplies OPT-05 rule 3 (invert-to-fall-through needs a layout worth inverting toward).

**Impact.** Size 2 (fewer `JMP`s). Speed 2–3 *(proj.)*: small per branch, universal across branches; the classic "1–3% everywhere" optimization. Risk: **low** — pure permutation + re-verification; no semantic change possible if successor lists are preserved (assert: successor multiset identical before/after).
**Effort: S (1–2d).** Depends on: OPT-05 (rules 1–2 first so layout sees the final graph); loop info (OPT-08) improves hot-edge choice in v2 (v1: fall-through-first heuristic only).

### OPT-13 SSE scalar FP — mechanism, deeper

Both L1s and L2 are x87-only; scalar SSE (`MOVSS/ADDSS/SUBSS/MULSS/DIVSS/UCOMISS/CVTSI2SS/CVTTSS2SI`, `SD` doubles) is shorter per op, avoids the entire x87 stack-depth bug class (B4), and frees the allocator from x87’s stack discipline. Concretely: extend `X86RegisterPool` with an XMM file (port the `XMMs32/XMMs64` pattern from `l1a/X86RegisterPool.java:419-490`), add SSE paths in `GenericX86CodeGenerator` for `FADD/FSUB/FMUL/FDIV/FREM-via-sequence/FCMPG/FCMPL/D*` + converts, gate everything on the same cpuid SSE probe that guards XMM use in L1 (fall back to x87 when absent — JNode targets old hardware too), and mirror the `FPCompilerSSE` shape from `l1a/FPCompilerSSE.java` for emission idioms rather than inventing new ones.

Hard parts, honestly: `FREM` has no single SSE instruction (implement via `DIVSS`-floor-`MULSS`-`SUBSS` Newton-free sequence or keep x87 for ` frem` only — legitimate v1 scope cut); NaN semantics of `FCMPG/FCMPL` must be preserved (`UCOMISS` sets ZF/PF/CF unordered — branch accordingly, mirroring `floatCompare`’s polarity logic); 64-bit `double` halves handling disappears (XMM holds full `double` — a simplification, but every `SSS`-mode emitter touching doubles needs a parallel path).

**Impact.** Size 3, speed **4 on FP code** *(proj.)*: scalar SSE is typically 1.5–3× faster than equivalent x87 sequences on FP-heavy loops, plus the deleted stack-depth hazards. Scope: FP methods only (narrow today — but the corpus’s `terniary24`/float probes exist precisely to grow this). Risk: **medium-high** — NaN/rounding/inf edge semantics; containment: exhaustive differential grids incl. `NaN/±Inf/±0.0/subnormals` (§23.5 grids are mandatory here, not advisory) + keep x87 fallback per-method (any failure ⇒ whole method falls back, never a half-SSE method).
**Effort: L (1–2wk)** incl. pool + emitters + NaN battery. Depends on: FP backend solid first (CG-3 float paths + B4 fix), OPT-07 patterns (SSE shapes reuse the peephole structure). Do NOT start before CG-3.

### OPT-14 Allocator tuning — mechanism, deeper (staged, last for a reason)

> **STATUS (2026-10-31): stage 1 + trap precision LANDED (ANCHOR-L2-248/249),
> guest-validated; see the §20 STATUS block for the boot-crash story (the
> entry-span rule (c) and the deferred array/getstatic spans).**
> The loop-depth costs did NOT need the full OPT-08 `LoopAnalysis`: natural
> loops come from the idom back-edge walk already in the CFG
> (`computeLoopDepthByBlock`, ~60 lines). The signature failure it fixes was
> sharper than projected: the legacy `forcedSpills` forced a stack home for
> EVERY range spanning ANY `isCallLike` quad, and trap-only quads (array
> ops, field loads, divides — the bodies of every hot loop) are call-like,
> so 17–27 of the MiniSieve loops' ~26 ranges were forced against a 3-GPR
> pool and the counters lived in `[ebp-N]` regardless of any victim weights.
> The fix splits `isCallLike` into `isRealCall` (span-forcing) vs
> `isTrapOnly` (emitter-verified: getfield faults like L1A with no call,
> ANCHOR-L2-075; getstatic's cinit stub is pusha/popa-bracketed; array and
> divide traps are instruction-level) and adds handler-region live-in
> forcing (`collectHandlerLiveInVariables`, identity-based) so values a
> same-frame catch reads still get stack homes. Emitter-verified A/B:
> RMW counters 8→0 on the three MiniSieve loops, forced 17/21/27→15/15/15,
> runSieve RMW 5→3; guards `testOpt14TrapRegCounterStaysInRegister` (red:
> `L2_TRAPREG=false` reverts to memory RMW) and
> `testOpt14HandlerLiveInCaughtValueOnStack` (red: rule (c) disabled leaves
> the caught-read variable in ESI). Kill switch `jnode.l2.trapreg`.

Today: 3 GPRs, size-sorted spills, no splitting, args pinned, callee-saved regs NOP. Four stages, each shippable:

1. **Spill-cost by loop depth** (needs OPT-08 loop metadata): `cost(v) = Σ uses × 10^depth(use)`; spill cheapest first instead of size order. Fixes the signature failure where a loop-hot value spills for a cold one. (~1d once loops exist.)
2. **Range splitting at loop boundaries**: a value live through a loop but used only outside need not occupy a register *inside* the loop — split into two ranges with a spill/reload at the boundary (reloads outside hot code). (~2–3d.)
3. **Callee-saved regs**: wire `save/restoreRegisters` (today NOPs, `SAVED_REGISTERSPACE=0`) to add ESI/EDI-class regs to the pool for methods with enough live ranges to amortize the save/restore (heuristic: `liveRangeCount > poolSize + 2`). (~2d + frame-layout tests.)
4. **`long` in register pairs**: extend `request(LONG)` to return pairs (EDX:EAX discipline exists in the `IDIV` sequence already — reuse the convention). (~2–3d; touches every `long` emitter — do after CG-3 stabilizes.)

**Impact.** Size 2–3, speed 3 *(proj.)*: each spill removed saves 2+ memory ops per use-site; on pressure-heavy methods (`discriminant`, inlined call sequences post-OPT-09) this is the difference between L2 winning and losing vs L1A. Scope: pressure-heavy methods (grows as inlining/GVN create longer live ranges — note the feedback: better opts ⇒ more pressure ⇒ this matters *more* over time). Risk: **medium** — frame-layout changes (stage 3) and pair discipline (stage 4) touch the most brittle code; stages are ordered so the risky ones come last and can be reverted independently.
**Effort: M–L staged (5–10d total, 1–3d per stage).** Depends on: OPT-08 (stage 1), stable long backend (stage 4), frame tests (stage 3).

<!-- 20B-PART2 -->

### 20B.15 ROI matrix & recommended build order (the money table)

Scoring: **Impact** = max(size, speed) score from above; **Effort** converted to cost 1(XS)–5(XL); **ROI ≈ Impact² / Cost** (squaring impact expresses that transformational wins dominate several small ones at equal cost). Ties broken by dependency position (enablers first) and risk (lower risk first).

| Rank | OPT | Impact | Effort (cost) | ROI | Risk | Why this rank |
|---|---|---|---|---|---|---|
| 1 | OPT-03 pruned φ | ~0 standalone (see outcome below) | S — done as safety | — | LOW | Hardening landed; true pruning merged into OPT-11. Do NOT wire the filter (no-op + was NPE-prone). |
| 2 | OPT-01 SCCP-lite | 4 | M (3) | 5.3 | MED-LOW | Multiplies DCE + feeds 02/05/06. The DCE multiplier. |
| 3 | OPT-02 GVN | 4–5 | M (3) | 5.3–8.3 | MEDIUM | The showcase win L1s can never touch (`terniary22`). Barriers need care. |
| 4 | OPT-04 coalescing (conservative) | 3–4 | M (3) | 3–5.3 | MEDIUM | Universal copy-tax removal + pressure relief; needs B1 fix. |
| 5 | OPT-08-SR strength reduction | 3 | S (2) | 4.5 | LOW | 2 days, safe rules only, immediate loop/arith wins. Do before LICM. |
| 6 | OPT-05 branches | 3 | S–M (2.5) | 3.6 | LOW-MED | Universal 1–3%-style wins + JMP deletion; cheap. |
| 7 | OPT-09-step-1 pre-IR inline | 5* | S (2) | 12.5* | LOW | *Impact capped until calls compile (CG-4); rank jumps to #1 the moment they do. Cheapest unlock on the board. |
| 8 | OPT-07 peephole seed | 3 | M-seed (3) | 3 | LOW | Universal; revertible per-rule; compounds everything. |
| 9 | OPT-08-LICM loops | 5 | M–L (4) | 6.3 | MED-HIGH | The loop story L2 must tell vs L1A; needs barrier discipline. |
| 10 | OPT-10 critical edges | 2 (enabler) | M (3) | 1.3 | MEDIUM | Score lies: required before CG-4-late + aggressive 04. Schedule by dependency, not ROI. |
| 11 | OPT-11 liveness fixpoint | 2–3 (enabler) | M (3) | 1.3–3 | LOW-MED | Same: score lies; sharpens 03/04/08/14. Read-only = safe. |
| 12 | OPT-09-step-2 IR inline | 5 | L (4) | 6.3 | HIGH | Promotion-critical but expensive + risky; step 1 covers 80% of sites. |
| 13 | OPT-12 layout | 2–3 | S (2) | 2–4.5 | LOW | Cheap closer; do after 05 so the graph is final. |
| 14 | OPT-06 switches | 2–3 | M (3) | 1.3–3 | MEDIUM | Narrow scope; schedule with CG-4 switch enablement (same tests). |
| 15 | OPT-13 SSE | 4 (FP only) | L (4) | 4 | MED-HIGH | High but narrow (FP code); keep x87 fallback; not before CG-3. |
| 16 | OPT-14 alloc tuning | 3 | M–L (4) | 2.3 | MEDIUM | Value *grows* as 02/09 lengthen live ranges — deliberately last. |

**Recommended sequence (respects dependencies, front-loads ROI):**

```
CG-1 fixes → OPT-03 → OPT-01 → OPT-05(rules 1–2) → OPT-02 → OPT-04(conservative)
  → OPT-08-SR → OPT-07(seed) → OPT-10 → OPT-08-LICM → OPT-11
  → OPT-09-step-1 (with CG-4 calls) → OPT-12 → OPT-05(rules 3–4) → OPT-06
  → OPT-09-step-2 → OPT-13 → OPT-14(staged) → CG-7 promotion
```

**Cumulative projection** (to be replaced by scoreboard data): after OPT-01…05 on the integer corpus, expect *(proj.)* 15–35% smaller emitted code vs unoptimized L2 and parity-to-wins vs L1A on straight-line/branchy code; after OPT-08+09-step-1, expect visible loop/call wins (the "clearly superior" threshold lives here, not earlier — set expectations accordingly: OPT-01…07 make L2 *respectable*, OPT-08/09 make it *superior*).

---

## 21. Code-generator completion outline (phases CG-0…CG-7)

> Rule enforced by every phase: **implement the emitter BEFORE deleting the checker rejection.** Each phase ends with its §23 gate green.

### CG-0 Harness (ANCHOR-L2-040…044)

Build the host-JDK differential harness first (§23): `IRTest` extension + `L2HostTest` JUnit + corpus runner over `PrimitiveTest` + new `L2OptCorpus`. No compiler change. Exit: `sh` one-liner runs everything; results reproducible on JDK 1.6.

### CG-1 Correctness fixes (1–2 days, ANCHOR-L2-002…009)

B1 (`fRem`), B2 (`LADD/LSUB` LSB), B3 (`SpecialCallAssign` ESP), B4 (`FREM` x87), `interferesWith` AND, `computeDominatedBlocks` full subtree (or documented invariant + assertion). Each fix = one focused host test (§23.3). Exit: int/long/float differential tests green on the *currently* compilable subset.

### CG-2 Integer core plausibly done already — lock it (ANCHOR-L2-010/011)

Verify every `I*/i2b/c/s` path in all 18 `Mode`s via generated mode-matrix tests; fill any `throw` that fires. Delete nothing from the checker yet (int ops aren’t rejected). Exit: mode-matrix coverage report 100% for `IADD/ISUB/IMUL/IDIV/IREM/IAND/IOR/IXOR/ISHL/ISHR/IUSHR/INEG/I2B/I2C/I2S`.

### CG-3 Long/double completion (ANCHOR-L2-031/032 + §15.4/15.5 gaps)

Implement `L*/D*` in all modes (or explicitly route through `SSS` via pre-pass `Mode` normalization + document it), `I2L/I2D/L2I/L2F/L2D/F2L/F2D/D2I/D2L/D2F/LNEG/DNEG/DADD/DSUB/DMUL/DDIV/DREM`, `LCMP` all modes. Then delete `L2ByteCodeSupportChecker.java:143-161,254-332` rejections for the implemented family. Exit: `ladd/lsub/…` (uncomment in `PrimitiveTest:377-411`) differential-green.

### CG-4 Objects/arrays/fields/calls/switches/exceptions (ANCHOR-L2-012/013)

Order (each = emitter + checker deletion + tests): `tableswitch/lookupswitch` → `xaload/xastore` → `arraylength/new/newarray/anewarray/multianewarray` → `get/putstatic/field` → `invokevirtual/special/interface` → `checkcast/instanceof` (uncomment `instanceOfClass` path) → `ldc Class` + `ConstantString` → `athrow` + handler-edge audit → `monitorenter/exit` → `lcmp/fcmp/dcmp` → stack shuffles (all forms) → `jsr/ret` (CALL-model quads). Exit: checker reduced to `{lmul,ldiv,lrem}` + magic/64-bit; real-world classes compile.

### CG-5 Runtime integration (ANCHOR-L2-014…016)

Magic (`l2/MagicHelper` port from `l1a/MagicHelper.emitMagic`), real `GCMapIterator` (walk spill/stack locations), call-site safepoints, 64-bit paths (`isCode32` branches, `writeGetStaticsEntry64`, R64). Exit: boot-image build with L2 for a subset + live-JNode smoke (§24).

### CG-6 Optimization ladder (OPT-01…OPT-14, ANCHOR-L2-020…032)

Order per dependency graph §20. Each OPT = algorithm + tests + before/after code-size/cycle proxy. Exit: benchmark wins vs L1A/L1B (§24.4).

### CG-7 Promotion

Flip `VmX86Architecture` default behind a flag, A/B boot + benchmark + JDWP suite (§24), then default. Keep L1A as fallback via `canCompile=false` path indefinitely.

### Phase effort estimates (same XS–XL scale as §20B; includes tests + live gates)

| Phase | Effort | Calendar feel (1 implementer) | Dominant cost | Abort/skip rule |
|---|---|---|---|---|
| CG-0 harness | S (2–3d) | first week | `L2HostTest` tiers + corpus runner + grids | Never skip — everything else prices against it |
| CG-1 bugfixes | S (2d) | days | 6 fixes × (fix + focused test) | None may be deferred past CG-3 (B2/B4 block long/float) |
| CG-2 int lock | S (2–3d) | days | 18-mode matrix + gap punchlist | Stop when matrix is green; don’t gold-plate |
| CG-3 long/double | M (~1wk) | 1–2 weeks | `L*/D*` × modes + `SSS` normalization decision + grids | Cut scope by routing through `SSS` pre-pass if per-mode stalls |
| CG-4 heap/calls | L (2–4wk) | about a month | 10 families × (emitter + checker + tests + live probe) | Ship family-by-family; each family independently lands |
| CG-5 runtime | L (2–3wk) | weeks | Magic port (~1wk) + GC maps (~1wk) + safepoints/64-bit | Magic and GC maps are promotion blockers — no partial credit |
| CG-6 opts | per §20B.15 | rolling | see ROI table | Follow ROI order; stop each OPT at its acceptance threshold |
| CG-7 promotion | M (~1wk) | 1–2 weeks | Benchmark matrix + boot matrix + JDWP suite + flag flip | Any red ⇒ fix at the responsible phase, not in CG-7 |

Rough total to promotion: **~2–4 implementer-months** to CG-5 (correctness-complete L2), **+1–2 months** for the ROI-ordered OPT ladder to the "clearly superior" threshold (OPT-08 + OPT-09-step-1 are the threshold items). These assume the harness exists first; without CG-0, add ~50% debugging overhead to every later estimate (unverified work is rework).

### Phase-exit checklist (copy into every PR)

```
[ ] emitter-before-checker order respected
[ ] host differential suite green (CG gate)
[ ] new corpus methods added for the family
[ ] IRTest stage dumps eyeballed (Initial/SSA/opt/DCE/deSSA)
[ ] no new throws on PrimitiveTest corpus
[ ] live-JNode smoke (from CG-4 on): boot + snippet (§24.3)
```

---

## 22. Implementation code anchors ANCHOR-L2-001…

> Each anchor: **where → what → patch sketch → test**. Line numbers at `a4625cf…`. A lower-grade LLM should be able to execute one anchor per task without reading the whole document.

### ANCHOR-L2-001 — Pipeline entry (`X86Level2Compiler.java:168-213`)

- **Where.** `doCompile(VmMethod, NativeStream, int, boolean)`.
- **What.** Do not restructure the phase order until CG-6. New passes insert between `removeUnusedVars()` and `deconstrucSSA()` (for SSA-shape passes) or between `fixupAddresses()` and `generateCode()` (for post-alloc rewrites).
- **Sketch.**

```java
cfg.constructSSA();
cfg.optimize();
cfg.removeUnusedVars();
cfg.sccpLite();          // OPT-01 inserts HERE (new method, no other reorder)
cfg.gvn();               // OPT-02 inserts HERE
cfg.deconstrucSSA();
```

### ANCHOR-L2-002 — `LiveRange.interferesWith` (🔴, `ir/LiveRange.java:37`)

```java
// BEFORE (LiveRange.java:37-39): uses || of two half-conditions — nearly always true
public boolean interferesWith(LiveRange<T> other) {
    return lastUseAddress > other.getAssignAddress()
        || other.lastUseAddress > assignAddress;
}
// AFTER: conjunction of both halves (overlap test)
public boolean interferesWith(LiveRange other) {
    return (this.getAssignAddress() <= other.getLastUseAddress())
        && (other.getAssignAddress() <= this.getLastUseAddress());
}
```

Test: unit matrix `(a1,u1)×(a2,u2)` incl. touching endpoints.

### ANCHOR-L2-003 — Exception edges (`IRBasicBlockFinder.java: handler loop` + `IRControlFlowGraph.java:247+`)

Audit pair: handler successors are wired from try-*predecessors*; `doComputeDominance` patches handler `idom`. When implementing `athrow`/handlers (CG-4): dump `cfg.toString()` for a try/catch method in `IRTest`, assert handler `idom/DF`, add a host test with `try{…}catch(…){…}` + `finally`-shaped code.

### ANCHOR-L2-004 — `computeDominatedBlocks:349` (🔴)

Replace the two-level link with a full subtree build *or* keep + assert. Minimal correct version:

```java
for (b : bblocks) { IDom d = doms[b]; while (d != null) { d.dominatedBlocks.addIfAbsent(b); d = doms[d]; } }
```

 cheaper alternative: build children lists directly (`children[idom].add(b)`), then `renameVariables` recurses children. Assert in `IRTest`: every block reachable from start.

### ANCHOR-L2-005 — Safe φ-destruction (`IRControlFlowGraph.java:399-447`, OPT-10)

1. Split critical edges: for each φ in `b`, for each pred `p` with `p.successors.size()>1 && b.preds.size()>1`, insert fresh block on `p→b`.
2. Sequence parallel copies: collect `(lhs,rhs)` pairs per block; emit via temp when `rhs` is also a `lhs` in the same batch (`lhs_tmp=rhs…` or ordered moves; `XCHG` for 2-cycles in regs).
3. Then existing append-before-branch logic (relies on `IRBasicBlock.add(Quad):170`).

### ANCHOR-L2-006 — `fRem` fold (`ir/Constant.java:315`)

```java
public Constant fRem(Constant c) { return getInstance(this.f1 % ((FloatConstant) c).f1); } // was f1/f2
```

Add fold tests: `5.0f%3.0f`, negatives, `NaN/Inf` per `JLS §15.17.3`.

### ANCHOR-L2-007 — `LADD/LSUB SSS` LSB (`GenericX86CodeGenerator.java:3410+`)

Reload op1 from `[EBP+disp1-SLOTSIZE]`/`[EBP+disp1]`, op2 from `[EBP+disp2-SLOTSIZE]`/`[EBP+disp2]` (today LSB comes from the wrong disp). Template:

```java
os.writeMOV(SR1, EBP, disp1 - SLOTSIZE); os.writeADD(SR1, EBP, disp2 - SLOTSIZE);
os.writeMOV(EBP, disp0 - SLOTSIZE, SR1);
os.writeMOV(SR1, EBP, disp1); os.writeADC(SR1, EBP, disp2); os.writeMOV(EBP, disp0, SR1);
```

(`LSUB` with `SUB/SBB`.) Test: `0xFFFFFFFF+1`, `Long.MIN_VALUE-1`, spill+reg shapes.

### ANCHOR-L2-008 — `SpecialCallAssign` frame reg (`GenericX86CodeGenerator.java:~5484`)

Store result via `[EBP+disp]` (match `StaticCallAssign:5640-5678`, `VirtualCallAssign:5508+`). One-line fix + `invokespecial`-with-return differential test (needs CG-4 call support to fire).

### ANCHOR-L2-009 — `FREM` x87 (`GenericX86CodeGenerator.java: Fxxx32 path`)

Single-shot: `FLD; FLD; FPREM; FSTP result; FFREEP/FSTP cleanup` so depth is unchanged. Multi-shot (partial-remainder loop): `2: FPREM; FSTSW AX; TEST AH,0x04; JNZ 2b`. Never `FFREE` a live stack slot. Test `frem` incl. large/small operands.

### ANCHOR-L2-010 — Int mode-matrix lock (CG-2)

Generate the 18-mode cross product for each int op (R/C/S × R/C/S × R/S lhs): drive `BinaryQuad` construction directly in a host test (no bytecode needed), call `q.generateCode(testCG)`, assert no-throw + disassembly contains the expected mnemonic (`ADD/SUB/IMUL/IDIV/IAND/IOR/IXOR/SHL/SHR/SHR`). File new throws as CG-2 punchlist.

### ANCHOR-L2-011 — `I2B/I2C/I2S/INEG` lock

Same harness for the 6 `UnaryQuad` overloads (`Generic:406-733`): `MOVSX/MOVZX/NEG` presence + sign/zero-extension differential values (`0xFF→-1` for `i2b`, `0xFFFF→65535` for `i2c`).

### ANCHOR-L2-012 — Switch lowering (`TableswitchQuad:31-134`, `LookupswitchQuad:31-130`, `Generic:4637-4807`)

1. Keep successor resolution authoritative (match by `startPC`; assert all resolved).
2. Density heuristic: `(high-low+1)/ncases ≥ 0.5 ⇒ table (PIC sequence already there for n>4/32-bit), else binary-search tree over sorted matches` (new).
3. Delete `L2ByteCodeSupportChecker:163-177` rejections for the implemented kind. Tests: empty/single/dense/sparse/negative-key switches + `default`-only.

### ANCHOR-L2-013 — Heap family template (CG-4, per family)

Repeat per family (`xaload/xastore`, fields, calls, `new*`, `checkcast/instanceof`, `ldc`, `athrow`, `monitor`):

```
1. read emitter (e.g. ArrayAssign:4001-4123) + helper (checkBounds:4276-4364)
2. host-test emitter directly (bounds pass/fail paths)
3. delete matching notSupported() in L2ByteCodeSupportChecker
4. differential-test real bytecodes calling the family
5. IRTest dump: check φ/try edges if family introduces joins (arrays don’t; handlers do)
```

### ANCHOR-L2-014 — Call-site safepoints (`Generic:5460-5726` + `X86CompilerHelper:319-343`)

After `writeParameters` + `CALL`, unless `method.isUninterruptible()`, emit `writeYieldPoint`-equivalent keyed to a per-site label (not just back-edges). Keep the back-edge path unchanged. Test: call-only loop terminates under scheduler pressure on live JNode (§24.3).

### ANCHOR-L2-015 — Real GC maps (`X86Level2Compiler.java:152-155`)

Walk `lsa.getSpilledVariables()` + arg/stack `StackLocation`s; for each `REFERENCE`-typed live range at each safepoint/call, record the EBP displacement in a new `X86L2GCMapIterator` (model on `l1a/X86GCMapIterator.java`). Until this exists, heap families stay test-only even after CG-4.

### ANCHOR-L2-016 — 64-bit paths (`X86StackFrame:200-210`, `Generic` isCode32 branches, `X86CompilerHelper` R64 helpers)

Enable one 64-bit file at a time behind `os.isCode64()` with a 64-bit `IRTest` target (`X86BinaryAssembler(p5, CODE64)`); compare against 32-bit differential results. Requires yasm for image builds (../AGENTS.md).

### ANCHOR-L2-020 — OPT-01 SCCP-lite (`IRControlFlowGraph.java:381+`)

New `sccpLite()`; call from `doCompile` between `optimize()` and `removeUnusedVars()`; reuse `Constant.java` ALU; rewrite constant `ConditionalBranchQuad` → `UnconditionalBranchQuad` (keep successor lists consistent); iterate with `removeUnusedVars` to fixpoint (bound iterations at e.g. 10 + assert convergence on corpus).

### ANCHOR-L2-021 — OPT-02 GVN (new `IRControlFlowGraph.gvn()`)

Dom-order walk (reuse post-order + idom); map `(BinaryOperation, vn, vn)` → defining `Variable` (normalize commutative operand order by `(index,ssaValue)`); duplicates ⇒ `VariableRefAssignQuad`; barriers: any `Call*/Monitor*/Throw/RefStore/StaticRefStore/ArrayStore` clears the table (conservative; refine per-OPT-08 alias info later).

### ANCHOR-L2-022 — OPT-03 pruned φ (wire existing overload)

Move `computeLiveVariables()` before `deconstrucSSA()` (or add a light pre-use pass), call `deconstrucSSA(liveVars):448` instead of `:399`. Assert fewer φ-moves on `terniary*` corpus; zero codegen change.

> **Outcome: intentionally NOT wired (see §10B.6 correction).** The filter cannot fire (def-inclusive live set) and post-DCE phis are all used (pinned by `testAnchorL2_022_postDcePhisAllUsed`). Delivered instead: shared `deconstructPhiList` (sort + `MethodArgument` null-guard) used by both overloads. Genuine pruning ⇒ OPT-11.

### ANCHOR-L2-023 — OPT-04 copy collapse (`IRControlFlowGraph.java:131-155`)

Generalize `removeDefUseChains` to cross-block copies where `def.block` dominates `use.block` and no interfering def exists between (needs ANCHOR-L2-002 fixed + OPT-11 liveness for the precise version; ship the same-block + φ-move version first).

### ANCHOR-L2-024 — OPT-05 branches (`ConditionalBranchQuad:45-288`, `Generic:3661-3824`)

`branchOpt()` on CFG: fold (from OPT-01 lattice) → chain (`goto`-to-`goto`) → invert-to-fall-through → redundant-compare kill (GVN keys). Keep `yieldPoint` on surviving back-edges.

### ANCHOR-L2-025 — OPT-07 peephole (post-alloc, pre-emit)

New `peephole()` between `fixupAddresses()` and `generateCode()`: `MOV+op` fusion where 2-address allows, `PUSH/POP` cancel, `XOR r,r` zeroing, `LEA` for `add+mul` address shapes, `TEST` for `CMP x,0`. Patterns live next to emitters so disassembly tests can target them.

### ANCHOR-L2-026 — OPT-08 loops I: natural loops + LICM

Build loops from back-edges (`target<address` — same predicate as `yieldPoint`): loop = `{h} ∪ {n : n reaches back-edge source without passing h}`. Hoist quads whose operands are loop-invariant + side-effect-free to a new preheader block (split the header edge). Barriers same as GVN.

### ANCHOR-L2-027 — OPT-08 loops II: strength reduction

Patterns in `BinaryQuad` lowering / pre-pass: `i*2^k ⇒ i<<k`, `i*const ⇒ LEA` shape, `i/2^k` (unsigned) `⇒ SHR`, `i%2^k ⇒ AND`. Guard signedness/overflow per JVM semantics (`JLS §15.17–15.18`); differential-test negatives.

### ANCHOR-L2-028 — OPT-09 inline (two steps)

Step 1 (cheap): run existing `OptimizingBytecodeVisitor(SIZE_LIMIT=32, depth≤3)` before `IRGenerator` in `doCompile`. Step 2 (IR inline): splice callee CFG quads, remap `MethodArgument→actual`, `VarReturn→copy+goto join`, rebuild dominance locally. Cap size budget; never inline synchronized/magic/native callees in v1.

### ANCHOR-L2-029 — OPT-11 liveness fixpoint (new method)

```java
computeLivenessFixpoint(): liveIn[b] = use[b] ∪ (liveOut[b] − def[b]); liveOut[b] = ∪ liveIn[succ];
iterate reverse-postorder to fixpoint; derive per-edge liveness for OPT-03/04/10.
```

Keep flat `computeLiveVariables` for the allocator until the graph version is validated side-by-side.

### ANCHOR-L2-030 — OPT-12 layout (post-`fixupAddresses`)

Permute `bblocks` (hot fall-through adjacent; loop headers/targets grouped; back-edges remain backward for `yieldPoint`); re-verify `checkLabel` + successor `startPC` resolution (switches!) after permutation.

### ANCHOR-L2-031 — OPT-13 SSE (`Generic` FP paths + `X86RegisterPool`)

Gate on cpuid SSE; scalar `MOVSS/ADDSS/SUBSS/MULSS/DIVSS/UCOMISS/CVTSI2SS/CVTTSS2SI` (+`SD` doubles); port `XMMs32/XMMs64` pool pattern from `l1a/X86RegisterPool.java:419-490` and the `FPCompilerSSE` shape. Keep x87 as fallback for non-SSE targets.

### ANCHOR-L2-032 — OPT-14 alloc tuning (`LinearScanAllocator:34-195`, `X86StackFrame`)

Spill-cost by loop depth (needs ANCHOR-L2-026 loops) → split ranges at loop boundaries → use callee-saved regs (wire `save/restoreRegisters`, today NOPs) → `long` in register pairs (extend `request(LONG)`).

### ANCHOR-L2-040…044 — Harness anchors (see §23 for full code)

- `040`: `IRTest` stage-dump extension (print CFG after each phase; already partially there `:186-244`).
- `041`: `L2HostTest` JUnit skeleton (host JDK, no JNode boot).
- `042`: differential runner (L2 result vs host-JDK reflection result, same args).
- `043`: mode-matrix emitter tests (no bytecode needed).
- `044`: corpus manifest (`PrimitiveTest` + new `L2OptCorpus`) + one-command script.

### ANCHOR-L2-00B…00F — CG-1 implementation anchors (done on `L2-MuseSpark-1.3`)

- `00B` (B6): `LCMP SSS` rewrite without operand clobber (`GenericX86CodeGenerator` LCMP case; CMP-based signed-high/unsigned-low sequence). Pinned by `L2PipelineTest.testAnchorL2_00B_lcmpComparesWithoutClobber` (T3 text-asm shape).
- `00C` (B7): `checkLabel(quad.getAddress())` as first statement of every `generateCodeFor` whose quad class does not call `cg.checkLabel` itself (only `BinaryQuad`/`ConditionalBranchQuad` do) — 19 methods (New*/ArrayLength/ConstantClass/ConstantString/Checkcast/Instanceof/Tableswitch/Monitor*/Throw/Ref*/Special*/Interface*). Missing labels alias forward to the next positioned quad (verified semantics in `checkLabel:259-268`).
- `00D` (B9): `getInstrLabel` grows `addressLabels` on demand; `checkLabel` routes through it. Dense quad addresses can exceed the bytecode length the table was sized with (dup/phi-moves expand one bytecode into several quads) — previously a latent `ArrayIndexOutOfBoundsException` for larger methods (found because a T3 dummy quad used address 7 > `add`'s code length).
- `00E` (B10): `X86TextAssembler.ccName` gains `JO/JNO/JP/JNP/JNS` (binary assembler already emitted them; only the host text printer rejected `JP` from the FREM loop).
- `00F` (B8): `IRTest` hardcoded lookup corrected to the corpus spelling `"terniary22"` (the old literal matched nothing, so the manual-only driver would NPE if run).
- `050` (CG-2): FP-compare wiring — `CodeGenerator.generateCompareOP` contract + early-out in `BinaryQuad.generateCode` + `GenericX86CodeGenerator` delegation to `FPX86CodeGenerator` (the only `CodeGenerator` implementation, so the new abstract method is safe).
- `051` (B11): shift-op audit — script-checked all 48 `ISHL/ISHR/IUSHR` cases for first-op correctness; fixed 4 copy-paste sites (RSR `ISHL/ISHR`, RCR `ISHR/IUSHR` non-ECX branches).
- `052` (B12): `LocalVariable`/`StackVariable.clone()` preserve `location` (pre-alloc callers unaffected — locations are null there; matches `MethodArgument.clone`).
- `060` (CG-3): float pinning (`request(FLOAT)` → null) + wide-const gate (`BinaryQuad.doPass2/maybeKeepVariable`) + optimize/DCE closure pair in `doCompile` (kill/revive convergence, B15).
- `061` (CG-3): wide binary emitters — LAND/LOR/LXOR, LSHL/LSHR/LUSHR (`writeLongShift`: ECX count, 6-bit mask, ≥32 path, SHLD/SHRD), LCMP (SSS+RSS+SSC-const, no scratch stores), SSR/SSC shift counts.
- `062` (CG-3): LMUL/LDIV/LREM deferral (multi-precision/helpers → CG-5) + explicit checker rejections.
- `063` (CG-3): wide converts — (S,S) I2D/L2F/L2D/F2L/F2D/D2I/D2L/D2F/LNEG/DNEG, (S,R) I2D; B13 mistype fix; (S,R) L2I/L2F/L2D unreachable-throw.
- `064` (CG-3): checker deletions (d2f/lcmp/fcmp*/dcmp*/lneg/i2l/i2d/l2i/l2f/l2d/f2l/f2d/d2i/d2l/dneg/dadd/ddiv/dmul/drem/dsub) + corpus enablement. Correction: `d2f` was rejected (doc once claimed allowed).
- `070` (CG-4a): tableswitch/lookupswitch — default jumps used `helper.getInstrLabel(bytecodeAddr)` / `getInstrLabel(bytecodeAddr)` labels that are never positioned post-`fixupAddresses` (B16; demonstrated live: `jae bci_58` with no such label). Fixed via last-`targetBlocks[]`-entry block label. Corpus `switchDense` (PIC, verified dump: range check + CALL/POP/LEA table + 7 entries), `switchSmall` (linear tableswitch), `switchSparse` (lookupswitch chains).
- `071` (CG-4b): arrays — iaload/faload/aaload/iastore/fastore/aastore/arraylength/newarray/anewarray enabled (scale-4 cubes pre-existed and were reviewed; JNode uses trap-based implicit null checks like L1A, and L1A shares the missing ArrayStoreException check — both documented, not L2 gaps). Emitter type guards fail loud on sub-word/8-byte widths (still checker-gated). New finds: B18 (`invokeJavaMethod` NPEs on non-void calls — L2's helper has null stackMgr; new `callJavaMethod` keeps the EAX-result model; void paths unaffected), S<-C/R<-C/ConstantRefAssign/VarReturn gaps for float/double consts (fixed: bits/halves/qword materialization; int const-def non-emission proven safe), B14 (`writeParameters` long-const cast — CG-4e). Corpus int/float/object arrays + `dret` (verified dump: const bits, bounds, x87, double return). 45/45 green.
- `074` (CG-4c): allocation + type ops — new/multianewarray/checkcast/instanceof/ldc(String/Class) enabled. Wired the L1A-ported `instanceOf`/`instanceOfClass` helpers via shared `writeInstanceTest` (class fast path, interface/array loop, null passes, ECX/EBX preservation, EAX-objectr ordering around init); checkcast fails via `classCastFailed`; strings via shared-statics (L1A shape); New*/ConstantClass converted to `callJavaMethod` + PUSH/POP ECX (caller-saved; EBX/ESI survive per JNode convention = L1A pool model). Object `new` end-to-end needs invokespecial (CG-4e). Verified dumps (instanceof lowering, string load). 47/47 green.
- `075` (CG-4d): fields/statics — getstatic/putstatic/getfield/putfield enabled (all widths). Static+instance init emission (L1A mirror, EDX classReg, ECX preserved); STACK paths added (were silent no-ops); isolated-statics tmp EDX (was hardcoded ESI holding live values — B19); wide statics/fields via 64-bit helpers + halves layouts; float loads via x87 (stores already bitwise-correct); null-const refs fault like L1A traps; GC barriers for ref stores (L2-local mirror, incl. aastore completing CG-4b; no-op unless the GC provides one). Verified dumps (init path taken via PrimitiveTest.<clinit>, wide stores). 49/49 green.
- `076` (CG-4e): calls — invokevirtual/special/interface (+static) enabled. Shared `storeCallResult` (EAX/+EDX halves per long-vs-double layout); `callJavaMethod` + PUSH/POP ECX everywhere on fall-through paths (ECX caller-saved; EBX/ESI survive per convention); SP-math placed before pushes (receiver fetch, VMT/IMT); interface receiver depth via slot-based `Signature.getArgSlotCount` (was refs.length-1, wrong with wide args — B20); `writeParameters` long/double consts + double-spill halves (order matches L1A: MSB/high first); magic callees fail loud (were silent skip + stack imbalance). Verified dumps (static/long-halves, VMT, IMT, new+ctor+field roundtrip). 51/51 green.
- `077` (CG-4f): shuffles/exceptions/monitors — pop/pop2/dup/dup_x1/dup2 enabled (dup_x2-f2/dup2_x1-f1/dup2_x2/swap stay gated: unimplemented exotic forms; jsr/ret rejected permanently); athrow (existing emitter + handler edges) and monitorenter/exit (converted to `callJavaMethod` + ECX wrap; void-safe) enabled. Verified dumps (try/catch blocks, monitor call shape). 53/53 green.
- `078` (Extra): all array widths + all dup forms. Arrays: 4-byte cube untouched; 8-byte (scale-8 SIB) and sub-word (MOVSX/ZX, narrow stores) via normalized scratch-reg paths; null-const refs fault via getReferencedOps (getRef would CCE). Dups: completed dup_x2-f2/dup2_x1-f1/dup2_x2/swap from JVM-spec slot math (found+fixed 3 latent bugs: dup_x2 misroute, dup2 missing high copy, dup2_x1-f2 dropped half); high halves are sourced from bases (they carry types but no defining quads, so rename cannot version them — backend reads wides via base locations only); producers now type both slots and dup methods type new slots (conditions read slot categories); verifier-guaranteed shapes asserted loud (dup/swap guards). Verified dumps (long load/store halves).
- `079` (Extra): jsr/ret via L1A-style CALL-model (JsrQuad/RetQuad + CodeGenerator overloads). Pushed address is an int value (never a GC root — JvmType.RETURN_ADDRESS aliases REFERENCE, unusable here); DCE keeps JsrQuad (control effects); Finder splits jsr (UNCONDITIONAL, subroutine edge only) and wires ret->resume for DATAFLOW (rename/liveness/DF) while emission flows via addresses; per-edge depths (subroutine sees push, resume pre-depth) + handler guard; yield points on back-edge jsr. Verified: CFG shape (B0->B7, B7->B5, idom(B5)=B7) and full-pipeline dump of a hand-built jsr/ret class (JsrProbeBuilder, byte-identical to a javap-validated reference; child-loader T1). A switch-dispatch design was considered and abandoned (unnecessary: no depth analysis needed). 57/57 green.
- Review follow-ups (pre-merge): US-ASCII clean (17 em-dashes hand-fixed); FLD64 SLOTSIZE adjust dropped + DCMPG/DCMPL/FCMPL offset tests; putstatic barrier given the full L1A push shape (wb/shared/index/value) + setSObj corpus; test/IRTest stage order literal with doCompile; terniary22 comments corrected. 58/58 green.
- `080` (Extra): lmul/ldiv/lrem complete — LMUL ports L1A's inline sequence (fast path + 4-MUL, PUSH/POP EBX/ECX/ESI, EDI use + STATICS reload in L1A parity); LDIV/LREM call the shared Java helpers L1A uses (exact edge semantics) via writeParameters + halves store. Checker now rejects nothing. Verified dumps (mul partials, div call shape). 59/59 green. Only magic + 64-bit paths remain (CG-5).
- Checker retired: `L2ByteCodeSupportChecker` deleted (it was a no-op subclass: dead flag, dead `notSupported`, one empty override, ~30 lines of phase comments). `canCompile` parses with a base visitor (still fail-fast on malformed bytecode); the ~7 vacuous gate tests were removed, replaced by one `canCompile` smoke test over previously-gated families. History preserved in git + this document. 53/53 green.

Fast-loop recipe used (keep for later phases): compile changed sources + tests with host `javac` against `core/build/classes` into `/tmp/l2patch`, run `JUnitCore` with `/tmp/l2patch` first on the classpath so patched classes shadow stale ones; `jnode.root` system property locates the repo for `L2PipelineTest` (`-Djnode.root=…`, defaults to CWD).

---

## 23. Testing on the host JDK (correctness as implementation progresses)

> Principle: **no JNode boot needed for 95% of L2 work.** The IR→x86 layers are plain Java + a fake/real assembler; only final promotion needs the image. Every anchor in §22 names its host test.

### 23.1 Why host testing works for L2

- `IRGenerator` consumes `VmByteCode` (built from real class files via `VmSystemClassLoader` — see `IRTest.generateCode:132-184`) and produces quads — no hardware.
- `IRControlFlowGraph` opts are pure data-structure rewrites — assertable with `cfg.toString()` + quad dumps.
- Emitters write to `X86BinaryAssembler`/`X86TextAssembler` — the *text* assembler gives eyeball-able disassembly on any host; the binary assembler gives bytes for snapshot tests.
- Only *execution* of emitted x86 needs a machine — handled two ways: (a) differential value tests for folds/alloc decisions (pure Java), (b) native-execution oracle for the brave (below), (c) live-JNode execution (§24) for the final word.

### 23.2 Existing harnesses (reuse, don’t reinvent)

| Harness | File | State | Use |
|---|---|---|---|
| `IRTest` | `vm/compiler/ir/IRTest.java:59-244` | **Working manual driver.** `main [-b] [className=PrimitiveTest]` → `X86BinaryAssembler(p5,CODE32)` to `test.bin` or `X86TextAssembler` to stdout. `generateCode:186` reproduces `doCompile` step-by-step with `printCFG` after Initial→SSA→opt→DCE→deSSA→collapse. | Extend (ANCHOR-L2-040): add `--stage` dump flags, `--method` selector (today hardcoded `terniary22:160`), `--text` default for CI eyeballing. |
| `NativeTest` | `vm/compiler/ir/NativeTest.java:52-224` | **Stale.** `exec*` stubs return 0, pipeline gutted (`irg=null`), loads `const1`. | Do not fix as-is; salvage only the JNI-execution *idea* if a native oracle is later wanted (see 23.5). |
| `PrimitiveTest` | `vm/compiler/ir/PrimitiveTest.java:32-464` | **Working corpus** (static int methods: `appel`, `trivial*`, `arithOpt*`, `discriminant`, `const*`, `terniary…25`, `add/sub/mul/div/and/or/xor`, `test1/sum1/test2/sum2`; `ladd/lsub/…` commented out `:377-411`). | Corpus manifest seed; uncomment long/float groups as CG-3 lands. |
| JDWP suite | `../../tests/jdwp` (75 pytest tests, needs VirtualBox JNode VM) | Working per `../../tests/jdwp/AGENTS.md`. | Regression gate after any JDWP-touching change; not the L2 inner loop. |

### 23.3 Recommended harness: `L2HostTest` (JUnit 4.5, matches repo) + differential runner

Repo test facts: JUnit 4.5 + JMock/Mockito; per-subproject `sh build.sh -f <subproject>/build-tests.xml all-junit`; 390 test files under `<subproject>/src/test/`. New tests belong under `core/src/test/org/jnode/vm/compiler/ir/` (create; mirror the `org.jnode.vm.compiler.ir` package).

**Test tiers (fast → slow):**

```
T0  unit (ms):    Constant ALU folds, LiveRange overlap matrix, SSAStack push/peek/pop,
                  BranchCondition/BinaryOperation/UnaryOperation enums, Mode dispatch mapping
T1  IR shape:     parse corpus method → assert block count/succ/pred/idom/DF/φ-count/quad-count
                  per stage (Initial / +SSA / +opt / +DCE / +deSSA). Snapshot cfg.toString().
T2  differential: for each corpus method + arg grid: expected = host-JDK reflection call;
                  actual = <L2 value oracle>. See 23.4 for the three oracle options.
T3  emit:         mode-matrix emitter tests (no bytecode): construct quads directly,
                  generateCode(testCG), assert mnemonic bytes via X86TextAssembler output.
T4  image (slow): boot-image build + live snippet (§24). Nightly / pre-promotion only.
```

**Skeleton (JUnit 4.5, Java 1.6-compatible — no lambdas/diamond):**

```java
package org.jnode.vm.compiler.ir;

import org.junit.Test;
import static org.junit.Assert.*;

public class L2HostTest {
    @Test public void testIntConstantFold() {
        Constant c = Constant.getInstance(6).iAdd(Constant.getInstance(7));
        assertEquals(13, ((IntConstant) c).getValue());
    }
    @Test public void testLiveRangeOverlap() {
        // touching endpoints overlap; disjoint do not (pins ANCHOR-L2-002)
    }
    // T1: load PrimitiveTest.terniary22 via VmSystemClassLoader, run Finder→CFG,
    //     assert bblocks.length, startBlock successors, DF of branch block, phi count after constructSSA.
    // T2: differential grid over int args {-2^31 edge cases, -1,0,1,2, small, large}.
    // T3: BinaryQuad(IADD,R,C) → text asm contains "ADD".
}
```

Conventions: one `@Test` per anchor fix (name it `testAnchorL2_007_laddLsb` etc.); corpus additions go in a new `L2OptCorpus.java` next to `PrimitiveTest` (one method per OPT, e.g. `sccpFoldable`, `gvnDupAdd`, `licmHoistable`, `strengthMul4`).

### 23.4 The differential-execution question (three options, honest tradeoffs)

Emitted x86 cannot run on the host JVM directly. Options:

- **Option A — value-level differential (recommended inner loop).** Don’t execute x86 at all: assert *IR-level* semantics (folds, φ-resolution, DCE kill-sets, liveness, allocation maps) + *text-asm* shape (mnemonics, operand order, label targets). Catches ~90% of L2 bugs (all of §19 except B2/B3/B4 codegen details, which T3 mnemonics + review cover). Zero native code, runs on JDK 1.6, milliseconds.
- **Option B — native oracle via JNI (powerful, heavier).** Assemble with `X86BinaryAssembler` to bytes (`IRTest -b → test.bin` proves the path), `mmap(PROT_EXEC)` a buffer in a small JNI/C harness, call with the arg grid, compare vs reflection. `NativeTest.execIntIntInt/execFloatFloatFloat` + commented `System.loadLibrary("exec")` show this was the original intent. Cost: a C harness + 32-bit compat (host here is 64-bit; use `-m32` or run under the 32-bit JNode ABI carefully). Reserve for CG-3/CG-4 boundaries and pre-promotion.
- **Option C — live-JNode execution (§24).** The ground truth for codegen (real CPU, real GC/scheduler). Slower (image build + boot), so use as phase-exit gate, not inner loop.

Recommendation: **A daily, C at phase exits.** Document the choice in each anchor’s test note.

### 23.5 Fast host commands (copy-paste)

```sh
# all L2-relevant unit tests (once L2HostTest exists), from repo root:
sh build.sh -f core/build-tests.xml all-junit
# manual IR dump for one method (text asm, no binary):
#   (extend IRTest per ANCHOR-L2-040 first: --method <name> --stage <initial|ssa|opt|dce|dessa>)
# JDWP regression (only after JDWP-touching changes; needs running JNode VM w/ JDWP listener):
python3 -m pytest tests/jdwp/ -v   # see tests/jdwp/AGENTS.md
```

Corpus arg grids (suggested): ints `{-2147483648,-65536,-256,-2,-1,0,1,2,3,7,255,65535,2147483647}`; longs add `{-2^63, -2^32-1, -2^32, 2^32-1, 2^32, 2^63-1}`; floats add `{NaN, ±Inf, ±0.0, subnormals, 0.1f}`; doubles likewise. Always include both `SS` and `RS` allocation shapes (force spills by compiling a pressure synthetic with >3 live values).

---

## 24. Fast validation on live JNode

### 24.1 Boot targets (from ../AGENTS.md)

```sh
sh build.sh cd-x86-lite            # 32-bit, fastest inner loop
sh build.sh cd-x86_64-lite         # 64-bit (needs yasm; VBox needs Long Mode + PAE)
sh build.sh cd-x86-combined-lite   # both
qemu-system-x86_64 -cdrom all/build/cdroms/jnode-x86-combined-lite.iso -m 1G -nographic
```

Classlib downloads to `../../all/lib/classlib.jar` on first build. Java 1.6–1.8 required; 64-bit requires yasm; 32-bit uses nasm (or JNAsm).

### 24.2 When live validation is needed (and when it isn’t)

| Phase | Live gate |
|---|---|
| CG-0…CG-3 | Optional — host suite is the gate. One boot per phase to prove the image still builds. |
| CG-4 (heap/calls) | **Required** — GC/scheduler/exception semantics only exist on target. |
| CG-5 (magic/GC/safepoints/64-bit) | **Required** — boot + stress. |
| CG-6 (opts) | Benchmarks on target (§24.4). |
| CG-7 | Full promotion gate: boot matrix + benchmark + JDWP suite. |

### 24.3 Live snippet protocol (fast: one boot, many probes)

1. Boot `cd-x86-lite` in QEMU with serial log (see `../../.opencode/skills/jnode-qemu` — per-instance QEMU boot; `../../.opencode/skills/jnode-serial` for the mux agent console, same client under VirtualBox).
2. At the shell, run a probe class exercising the newly-enabled family (e.g. after array support: allocate/copy/sum `int[]`, trigger `ArrayIndexOutOfBoundsException`, catch and print).
3. Check serial log for `ERROR in compilation of` (`X86Level2Compiler` rethrow path), `INT 0x31` overflow loops, `INT 0x30` yield storms.
4. Keep a `LIVE_PROBES.md`-style scratch list per phase (probe source + expected output + actual). Promote passing probes into `L2OptCorpus`/JDWP-adjacent regression where feasible.

Skills available in this workspace (`../../.opencode/skills`): `jnode-qemu` (per-instance QEMU boot), `jnode-serial` (mux agent console, QEMU + VirtualBox), `jnode-vbox` (VirtualBox boot), `jnode-net-config`, `jnode-jdwp` (remote debug via `jdb`: classes/methods/fields/threads/where/classpath), `jnode-kdb-serial` (kernel debugger over UART1), `filesystem-debug`, `test-x64` (64-bit only), `update-wiki`.

### 24.4 Benchmarks: what “clearly superior” must show

Baseline: same workload compiled L1A vs L1B vs L2 (force via `VmX86Architecture` ctor / test-compiler hook). Metrics: **code bytes** (`CompiledMethod` size), **executed cycles proxy** (loop-trip counts × measured wall time on fixed QEMU allocation; keep `-m 1G`, same ISO shape), **compile time** (L2 may be slower — budget it, e.g. ≤3× L1A on corpus methods).

Workloads in order: `PrimitiveTest`-shaped integer loops (CG-3 exit) → `terniary22`/GVN probes (OPT-02) → LICM/strength probes (OPT-08) → call-heavy/inline probes (OPT-09) → FP probes (OPT-13). Publish a one-table scoreboard per phase in the PR description; promotion (CG-7) requires wins on a majority *and* no regression anywhere (L1A stays fallback regardless).

---

## 25. Specifications & documentation (linked)

### 25.1 Compiler theory (the papers behind L2’s intended algorithm)

- Cytron, Ferrante, Rosen, Wegman & Zadeck — *Efficiently Computing Static Single Assignment Form and the Control Dependence Graph* (TOPLAS 1991). The SSA construction L2 intends (`placePhi` + dom-tree rename, §9). PDF: `https://dl.acm.org/doi/10.1145/115372.115320` (also widely mirrored; search “Cytron SSA TOPLAS 1991 pdf”).
- Cooper, Harvey & Kennedy — *A Simple, Fast Dominance Algorithm* (2001; Rice TR). What `doComputeDominance`/`intersect` implement (§8). PDF: `https://www.cs.rice.edu/~keith/EMBED/dom.pdf`.
- Poletto & Sarkar — *Linear Scan Register Allocation* (TOPLAS 1999). What `LinearScanAllocator` implements (§13). PDF: `https://dl.acm.org/doi/10.1145/330249.330250`.
- Briggs, Cooper & Torczon — *Improvements to Graph Coloring Register Allocation* / *Conservative coalescing* notes. Background for OPT-04/OPT-11/OPT-14. Start at the Cooper group bibliography: `https://www.cs.rice.edu/~cwj3/`.
- Allen & Cocke — interval analysis / loop optimizations; Muchnick, *Advanced Compiler Design and Implementation* (Morgan Kaufmann, 1997), ch. 7–8 (loops), ch. 13 (inlining), ch. 16 (code shape). The OPT-08/OPT-09 playbook.
- Aho, Sethi & Ullman — *Compilers: Principles, Techniques, and Tools* (“Dragon Book”), ch. 8–10 (dataflow, SSA intro in 2nd ed.). The OPT-11 fixpoint reference.

### 25.2 Platform specs L2 must obey

- *The Java Virtual Machine Specification, Java SE 6* (matches JNode’s 1.6 target): bytecode semantics, verification, `tableswitch`/`lookupswitch`, monitor rules. Online: `https://docs.oracle.com/javase/specs/jvms/se6/html/` (bytecode reference: `…/Concepts.html`, instructions: `…/Instructions.html`).
- *Java Language Specification, SE 6* (`JLS §15.17–15.18` arithmetic promotion/overflow; `§15.17.3` float remainder): `https://docs.oracle.com/javase/specs/jls/se6/html/`.
- *Intel 64 and IA-32 Architectures Software Developer’s Manuals* (vol. 1 basic arch, vol. 2 instruction set — `ADD/SUB/IMUL/IDIV/CDQ/SHL/SHR/SAR/MOVSX/MOVZX/TEST/CMP/Jcc/LEA/XOR/PUSH/POP/CALL/RET`, vol. 3 exceptions/interrupts incl. `INT n`): `https://www.intel.com/content/www/us/en/developer/articles/technical/intel-sdm.html`.
- x87 specifics used by L2 FP (`FLD/FSTP/FILD/FISTP/FADD/FSUB/FMUL/FDIV/FPREM/FUCOMPP/FNSTSW/SAHF/FCHS`): Intel SDM vol. 1 ch. 8 + vol. 2 entries; SSE scalar (`MOVSS/ADDSS/…/UCOMISS/CVTSI2SS`) for OPT-13: vol. 1 ch. 10–11.
- System V i386 ABI (stack alignment, caller/callee-saved discipline — background for OPT-14 callee-saved use): `https://refspecs.linuxbase.org/elf/abi386-4.pdf`.

### 25.3 JNode-internal documentation

- `../../AGENTS.md` (repo root) — build/test/boot commands, Java 1.6–1.8, yasm/nasm, `../../tests/jdwp/AGENTS.md` pointer.
- `../../core/src/core/org/jnode/vm/x86/compiler/package.html` — compiler package overview (read before touching selection logic).
- `../../.opencode/skills` — `jnode-qemu` (per-instance QEMU boot), `jnode-serial` (mux agent console), `jnode-vbox`, `jnode-jdwp`, `jnode-kdb-serial`, `jnode-net-config`, `filesystem-debug`, `test-x64`, `jnode-issue-resolver`, `update-wiki`.
- Wiki repo (`git@github.com:LSantha/jnode_ai.wiki.git`, gitignored `../../.wiki`; clone if missing; push manually from inside `../../.wiki`) + `../../WIKI_SCHEMA.md` — publish the L2 scoreboard + spoke pages as CG-6/7 progress (skill: `update-wiki`).
- In-code TODOs worth re-reading before each phase: `IRControlFlowGraph` header (`simplify to use existing CFG from l1`), `IRTest:246` (arg locations, unimplemented CodeGen ops, unpruned phis), `FPCompilerSSE` wiring TODOs (`l1a/X86BytecodeVisitor:293`, `l1b:298-299`), `X86StackFrame.writeStackAlignmentTest` (disabled `false && is64`).

---

## 26. Appendices

### A. `GenericX86CodeGenerator` method inventory (all `generate*/emit*/check*/write*` with lines)

`146 ctor · 160 getInstrLabel · 169 getRegisterPool · 173 supports3AddrOps→false · 212 setSpilledVariables · 233 emitHeader · 237 CondBranch(stub-throw) · 241 ConstantRefAssign · 259 checkLabel · 270 UncondBranch · 278 VariableRefAssign · 347 VarReturn · 394 VoidReturn · 406/411/487/564/644/730 Unary×6 · 735/740/931/1094/1277/1492/1677/1870/2056/2219/2224/2395/2552/2699/2873/3027/3221/3410 Binary×18 · 3661/3668 CondBranch unary(reg/disp) · 3675 jumpForUnary (priv) · 3714/3722/3731/3739/3747/3753/3761/3767/3773/3780 CondBranch×10 · 3787 jumpForBinary (priv) · 3826 endMethod · 3830 startMethod (no-op) · 3841 yieldPoint (priv) · 3848 NewPrimitiveArray · 3881 NewObjectArray · 3909 NewMultiArray · 3966 ArrayLength · 4001 ArrayAssign · 4126 ArrayStore · 4276 checkBounds (priv final) · 4367 ConstantClass · 4387 ConstantString (TODO) · 4393 Checkcast (TODO) · 4399 Instanceof (no-op) · 4507 instanceOfClass (priv, unused) · 4576 instanceOf (priv, unused) · 4637 Lookupswitch · 4665 Tableswitch · 4810 Monitorenter · 4823 Monitorexit · 4836 New · 4856 Throw · 4882 writeResolveAndLoadClassToReg (priv) · 4897 StaticRefAssign · 4982 StaticRefStore · 5054 RefAssign · 5288 RefStore · 5460 SpecialCallAssign · 5489 SpecialCall · 5508 VirtualCallAssign · 5580 VirtualCall · 5640 StaticCallAssign · 5666 StaticCall · 5681 InterfaceCallAssign · 5705 InterfaceCall · 5728 writeParameters (priv).` No `do_*` methods exist; dispatch is `Quad.generateCode(cg)`.

### B. Opcode support matrix (as implemented on branch `L2-MuseSpark-1.3`; was "at pinned revision")

| Family | `IRGenerator` implements? | Backend emits? | Checker allows? | Phase |
|---|---|---|---|---|
| int ALU/branch/locals/`iinc`/returns/`invokestatic` | ✅ | ✅ all modes | ✅ | CG-2 lock |
| `dup/dup_x1/dup_x2/dup2/dup2_x1/dup2_x2/swap/pop/pop2` | ✅ (all forms; 3 latent bugs fixed; highs sourced from bases) | ✅ (copies) | ✅ | Extra-078 |
| `xaload/xastore` all widths | ✅ | ✅ (scale-4 cube + normalized 8-byte/sub-word) | ✅ | Extra-078 |
| `jsr/ret` | ✅ (CALL-model JsrQuad/RetQuad) | ✅ (CALL/POP/JMP) | ✅ | Extra-079 |
| `dup2_x2/swap`, `jsr/ret` | ❌ throw | n/a | ❌ reject-forever | (documented — SUPERSEDED, all enabled now) |
| `lcmp/fcmp/dcmp`, `d2f` | ✅ | ✅ (`LCMP` SSS/RSS/SSC, FP compare wired) | ✅ | CG-3/4 |
| `tableswitch/lookupswitch` | ✅ | ✅ (table+linear, block-based default B16) | ✅ | CG-4a |
| `iaload/faload/aaload/iastore/fastore/aastore`, `arraylength`, `newarray/anewarray` (+ all other widths) | ✅ | ✅ (scale-4 cube + normalized 8-byte/sub-word paths) | ✅ | CG-4b + Extra-078 |
| `new/multianewarray/checkcast/instanceof/ldc Str/ldc Class` | ✅ | ✅ (helpers wired, EAX model) | ✅ | CG-4c (`new` needs CG-4e ctor) |
| fields/statics all widths | ✅ | ✅ (R/S, init, barriers, halves) | ✅ | CG-4d |
| `invokevirtual/special/interface` | ✅ | ✅ (direct/VMT/IMT, ECX kept, magic throws) | ✅ | CG-4e |
| `athrow/monitorenter/exit` | ✅ | ✅ (throw path; monitor calls keep ECX) | ✅ | CG-4f |
| long/double ALU + converts | ✅ | ✅ SSS + converts + inline LMUL + helper LDIV/LREM | ✅ | CG-3 + Extra-080 |

### C. Anchor index (task → section)

`001 pipeline §4 · 002 interference §19.1 · 003 exceptions §5/§8 · 004 dom-blocks §19.3 · 005 φ-destruction §9/OPT-10 · 006 fRem §19.2 · 007 ladd/lsub §19.2 · 008 specialcall §19.2 · 009 frem §19.2 · 010 int matrix CG-2 · 011 i2b/c/s CG-2 · 012 switches OPT-06 · 013 heap template CG-4 · 014 safepoints §16.3 · 015 GC maps §16.4 · 016 64-bit §16.2 · 020 SCCP OPT-01 · 021 GVN OPT-02 · 022 pruned-φ OPT-03 · 023 copies OPT-04 · 024 branches OPT-05 · 025 peephole OPT-07 · 026 loops+LICM OPT-08 · 027 strength OPT-08 · 028 inline OPT-09 · 029 liveness OPT-11 · 030 layout OPT-12 · 031 SSE OPT-13 · 032 alloc OPT-14 · 040–044 harness §23 · 050 FP-compare wiring · 051 shifts B11 · 052 clone B12 · 060 pinning/gate/closure · 061 wide binary · 062 lmul/div/rem defer · 063 converts · 064 checker/corpus · 070 switches B16 · 071 arrays/B18 · 072 callJavaMethod · 073 const materialization · 074 types/Runtime · 075 fields/barriers · 076 calls/B20 · 077 shuffles/monitors/throw · 078 widths/dups · 079 jsr/ret · 080 lmul/div/rem.`

### D. Worked dump: what `IRTest` stage prints should show (healthy compile of `terniary22`)

`Initial`: 4+ blocks, un-renamed `s/t` indices, no φ. `+constructSSA`: φ at join (`t_3 = phi(t_1, t_2)`-shaped), all defs versioned, handler-free methods have single `idom` chain from `B0`. `+optimize`: folded constants gone, `const*` quads replaced. `+removeUnusedVars`: dead `trivial1_`-style vars’ quads marked dead. `+deconstrucSSA+fixup`: no φ, dense 0…N, moves before branches. `+collapse+fixup`: single-use copies gone. `+allocate`: ≤3 `RegisterLocation`s, rest `StackLocation(disp)`, args untouched (`StackLocation` from `initMethodArguments`).

### E. Glossary (terms a lower-grade implementer will meet)

`Quad` (one IR instruction) · `Mode` (R/C/S addressing triple) · `DF` (dominance frontier — where φs go) · `idom` (immediate dominator) · `φ/phi` (SSA join function) · `rename` (versioning pass) · `deconstruct` (φ→copies) · `fixup` (dense renumbering) · `live range` (`[def,lastUse]`) · `linear scan` (one-pass allocator) · `spill` (register→stack eviction) · `safepoint/yield` (`INT 0x30` scheduler check) · `GC map` (spill→reference table for the collector) · `TIB/VMT/IMT` (dispatch tables) · `STATICS` (EDI/RDI statics base) · `SR1` (EAX scratch) · `SSS/RCR` (mode triples).

---

*End of document. Next action: CG-0 (harness) — ANCHOR-L2-040…044, §23. Then CG-1 bugfixes with one host test per fix. Good luck — the skeleton is sound; finish the backend, then let the optimization ladder do the talking on the scoreboard.*






