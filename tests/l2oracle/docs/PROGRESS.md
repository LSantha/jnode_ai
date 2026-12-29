
2026-11-11 ROOT CAUSE, OPT-14 RELAXED-LEG BLOCKER (closed by ANCHOR-L2-252c)
=============================================================================
The unmasked guest throw (ANCHOR-L2-252b) was:
  ERROR in compilation of sun.reflect.ReflectionFactory#newMethod!(...):
    java.lang.ArrayIndexOutOfBoundsException: Array index out of range: 24
  at org.jnode.vm.compiler.ir.IRGenerator.startMethod(IRGenerator.java:216)
  <- BytecodeParser.fireStartMethod <- doCompile:312 <- recompile chain <-
  VmMethod.asMember:190 <- Class.getDeclaredMethods0 (bootstrap).

MECHANISM (emitter cube, GenericX86CodeGenerator.generateCodeFor(ArrayStoreQuad),
ref STACK + ind STACK + rhs REGISTER cell, lines 6210-6219, relaxed-only). The
value staging temp is chosen as:
    GPR sr2 = SR1 == X86Register.EAX ? X86Register.EBX : X86Register.EAX;
SR1 is the constant X86Register.EAX (line 133), so this ALWAYS picks EBX.
The pool is {ECX, EBX, ESI} (plus EDI conditionally) -- EDX and EAX are NOT
pooled (X86RegisterPool.java:80/83) and are safe scratch. Under relaxation the
array-quad RHS can be REGISTER-homed; with the value in EBX the cell emitted:
    push ebx                  ; save the value
    mov ebx,[ebp+n]           ; sr2 (=EBX) stages the INDEX into the value
    mov dword[eax+4+ebx*4],ebx; store: [base + idx*4] = idx  <-- types[n] = n
    pop ebx                   ; value restored, but the store is already dead
The store wrote the INDEX as the value. In IRGenerator.startMethod's args walk,
types[i] == i for i in {4,6,7,8,12,14,15} (LONG/DOUBLE JvmType codes) made
isCategory2 misfire; one extra slot walked past the 24-slot array (Stack=12,
Locals=12, Args_size=12, exact fit: variables.length = nLocals + maxStack = 24,
first failing store = index 24). Boot death at EIP 0x51C419 (EAX = 0) inside
the doCompile catch's now-null-guarded println -- see ANCHOR-L2-252b above.
Secondary downstream failure on the rethrow path: the bootstrap error handler
crashed with "Error in bootstrap / NullPointerException / NULL char array!"
(EIP 001202F8, mov eax,[eax-4], CR2 FFFFFFFC) -- a latent masked-failure
family member revisited only if it survives the primary fix.

AFTERMATH / AUDIT. Probe daj-off.txt (dcprobe2, rule-(d)-off) captured the
red proof in production order; after the fix the store is
    push edx; mov edx,[ebp-28]; mov dword[eax+4+edx*4],ebx; pop edx
(index EDX, value EBX -- disjoint, as it was on the flag-ON path). Full cell
audit of the 4-byte store cube: with EAX/EDX unpooled, all cells are safe
except two sr2-pick collisions in the ref STACK block -- fixed in this leg
(ANCHOR-L2-252c): the rhs REGISTER cell above, plus the sibling
(ref REGISTER is safe: its staging goes to EAX, never colliding with the
pooled dstReg/idxReg/rhsReg). The wide/narrow path (storeWideOrNarrowArray)
uses EDX for the value and ECX for the index with isRegisterFreeAt guarding,
and writeArrayBarrier loads ref->EAX, index->EDX, val->EBX in order; no new
reachables. Cell (ref REGISTER + ind STACK + rhs REGISTER, ~6140) needed no
change: its idx staging goes to SR1 == EAX, which is unpooled.

GUARDS (red proof recorded): L2PipelineTest.testOpt14ArrayStoreStackIdxValueTempDisjoint
(re-homes the store's RHS variable to EBX post-allocation, forcing the fixed
cell; asserts the emitted SIB index register != value register) and
testOpt14ArrayStoreRegIdxValueTempDisjoint (re-homes the store's INDEX variable
to EBX, forcing the sibling cell; asserts the value temp != EBX). Both FAIL on
the pre-fix cube with the recorded self-store message (index/value both EBX)
and PASS on the fixed cube; whole-suite: 66 tests green both ways, exactly
those two toggling.

The relaxed-leg probe: dcprobe2 (production pipeline order: elision AFTER
deSSAAndFixup, allocateRanges with assignLoopSpillCosts) compiles
IRGenerator.startMethod and IRGenerator.descriptorArgumentJvmTypes under both
flags; the OFF emission is recorded in $WORK/daj-off.txt and serves as
the red proof of the bug shape.

The probe classpath: core/build/testclasses:core/build/classes:$CLASSLIB:
core/lib/junit-4.5.jar (+$WORK/probe-classes for dcprobe2.class,
+$WORK/fix-classes for the fixed cube). Flags are flipped reflectively
inside dcprobe2 via CompilerFlags.L2_ARRAYFORCE.

Verdict (2026-11-11): host census under L2_ARRAYFORCE=false over all trees is
flag-independent and shows no deterministic relaxed-leg compile throw -- the
guest throw was state-dependent (nested boot-time recompile), exposed only by
the ANCHOR-L2-252b unmask.

VERDICT: the relaxed leg is boot-reachable-clean at the emitter level. The
MiniSieve flagship RMW 1 -> 0 remains to be verified on the rebuilt relaxed
ISO; rule (d) retirement vs permanent kill switch pending that result.

2026-11-11 HOST GATE, ANCHOR-L2-252c (JDK 11):
regress.sh host --label opt14g252c-j11: build PASS (core rebuilt from source
with the fix), policy PASS, anchors PASS, t0 PASS, t3 PASS, t1 PASS, alljunit
PASS (63 tests), census PASS. failures=0.

2026-11-11 HOST GATE, ANCHOR-L2-252c (JDK 6 pin):
regress.sh host --label opt14g252c-j6: build PASS, policy PASS, anchors PASS,
t0/t3/t1 PASS, census PASS; alljunit = THE 2 KNOWN JDK-6 BOOTSTRAP ERRORS
(TEST-org.jnode.test.CoreTestSuite.xml: tests=352, errors=2 --
L2ModeMatrixTest class-init NoClassDefFoundError sun/reflect/ConstantPool and
L2PipelineTest class-init SecurityException "Cannot instantiate HeapHelpImpl at
runtime" via L2TestVm.init), i.e. the exact baseline PROGRESS records for the
JDK 6 pin; the new guards add nothing there (proved green on JDK 11: 66 tests).
GUEST VALIDATION IN FLIGHT at the time of writing: KVM on the host is broken
again ("KVM: entry failed, hardware error 0x0", measured 2026-11-10 and again
today -- environmental, hits both this image and the shipped-config control),
so the relaxed boot runs under TCG. The relaxed image itself shows NO defect
signature: the AIOOBE(24) panic is gone (ERROR in compilation count = 0),
exception hits=0, and its serial log through guest-time 00:00:05 is
byte-identical in shape to the green baseline's (both end at DefaultIDEIO).
Control experiment running: bootl2 of the shipped-config gate ISO
(l2-compile-gate.iso, rule (d) ON) under TCG -- if IT also fails to reach the
agent console, the stall is the TCG/host environment, not the relaxation.

2026-11-11 GUEST VERDICT, ANCHOR-L2-252c (VirtualBox, KVM broken on the host):
The relaxed image (core/build/l2-252c-relaxed.iso, X86-Stub + X86-L2 union,
L2_ARRAYFORCE=false, 252b instrumentation, 252c cube fix) BOOTS GREEN under
VirtualBox on the JNode VM's DEFAULT GRUB entry: "Serial console available on
serial1 at 115200 baud", boot continued past the reflection-triggered
recompile of sun.reflect.ReflectionFactory#newMethod that killed the pre-fix
image, ZERO panic signatures in the log (ERROR in compilation / Error in
bootstrap / Real panic / dieChain / AIOOBE all absent), and the agent console
is functional -- `gc` returned heap statistics (lastMarkedObjects 1282874).
The relaxed-leg blocker is therefore CLOSED on the guest side.
(Environment note: QEMU's KVM is broken again on this box -- "KVM: entry
failed, hardware error 0x0" hit both the relaxed image and the shipped-config
control identically, matching the 2026-11-10 measurement; under TCG both
images stall at PCI IDE enumeration within 900s, i.e. the stall is the
TCG/host, not the relaxation. VBox was the working guest-validation path.
The control bootl2 was stopped as moot once the relaxed image proved green.)

2026-11-11 GUEST FUNCTIONAL PROBE (ANCHOR-L2-252c, VBox, all-plugins entry):
On the all-plugins boot (full.jgz, javac present) of the same relaxed image,
CellProbe.java was written to /jnode/tmp/ox (the same dir the --aot-out flow
stages into, boot-l2.sh:384), then `javac -d /jnode/tmp/ox` + `java CellProbe`
in the guest. The probe stores computed call-result values into an int[] with
variable indices -- the fixed (ref STACK, ind STACK, rhs REGISTER) cell shape
executed as JIT-L2-compiled relaxed code -- and verifies every stored value:
RESULT "CELLPROBE OK 11", i.e. the value stored IS the value, not the index.
The pre-fix emitter would have printed "CELLPROBE BAD" (it stored
types[n] = n). The boot log stayed clean through the probe's own JIT compile
(ERROR in compilation count = 0). Guest-only blind spot closed from the
positive side: the defect class the census can never see is now
guest-executed-and-verified.

2026-11-12 FULL-REPO JUNIT (all subprojects, current tree): `sh build.sh tests`
plus the remaining subprojects individually -- cli, core, fs, shell, gui, net,
sound -- 1568 tests total. Exactly ONE error, environmental, not from this
work: org.jnode.test.shell.syntax.DefaultInterpreterSequenceTest#
testRunRecoversPromptAfterAppendRedirect fails with
NoClassDefFoundError: sun/misc/JavaLangAccess (JDK 9+ removed that internal
class; the same host-environmental family as the documented sun/reflect/
ConstantPool suite-init errors on the JDK 6 pin). Everything else green.
(Note: `sh build.sh tests` must run with regress.sh's exported VMCOMPAT_JVMARGS
-- calling it bare forks junit with the literal ${env.VMCOMPAT_JVMARGS} and
every suite "crashes".)

2026-11-12 DESKTOP-BACKGROUND NPE -- INVESTIGATED, NOT OURS (issue #923):
A user-reported NPE in /tmp/jnode/vb252c/boot.log ("startawt" leaves
"ERROR [Desktop]: Error loading desktop background") was traced and proven
UNRELATED to the OPT-14 work: the shipped-config image (rule (d) ON, current
tree) reproduces the byte-identical stack on the same control boot. Filed as
https://github.com/LSantha/jnode_ai/issues/923 with the full bisection; the
durable probe tests/l2oracle/ImgMemCacheProbe.java reproduces it in the guest
(no-arg MemoryCacheImageInputStream.read() = the MemoryCache.read(J) baload
path fails; the 3-arg arraycopy path over the same blocks succeeds). Raw
java.io and the plugin-jar URL stream both work, host-JVM runs of the same
classlib path work, guest-compiled long div/rem works, and the host-pipeline
emission of MemoryCache.read(long) is provably correct (null check + length
check, BCE-off identical) -- so the guest's JIT compilation of that method is
the prime suspect. NOT fixed in this leg (pre-existing, classlib/compiler
level).

2026-11-12 GUEST VALIDATION, FULL (VirtualBox; QEMU's KVM is broken on this
host -- "KVM: entry failed, hardware error 0x0" hits every image, so the
QEMU-scored gates were reproduced step-by-step on VBox with the same
scoring function):
- Relaxed pure-L2/L2 image (l2-252c-relaxed.iso, L2_ARRAYFORCE=false), default
  entry: agent console up, 4 gc rounds all OK (lastMarkedObjects ~1.273M),
  `boot-l2.sh --scan` on the captured UART1 log: exception hits=0.
- Relaxed image, all-plugins entry: CELLPROBE OK 11 (JIT-compiled fixed cell).
- Relaxed tests ISO (l2-252c-relaxed-tests.iso, built by tests/l2oracle/mk-ox-iso.sh with
  relaxed flags), tests entry: oracle aot mode 271/271 rows identical to the
  host reference; oracle FORCE batch (force|132) every case row identical to the
  aot/host set (271 cases, 3 passes, repeat rows identical); mauve subset v1
  force (20 testlets, 42 result rows) IDENTICAL to the shipped-config control
  (all rows, modulo fault addresses) -- the 3 failures + 2 runEX crashes in v1
  are pre-existing under rule (d). Mauve subset v2 force (55 testlets): the
  failure line-set AND the per-testlet pass/fail counts are byte-identical to
  the shipped-config control (LinkedList fail=1, Vector runEX,
  DataInputStream.ReadReference fail=1, BigInteger.TestOfToByteArray fail=1,
  BigDecimal.construct runEX, DecimalFormat.format runEX; control totals
  pass=1779 fail=62) -- again pre-existing.
- Shipped-config control (all/build/cdroms/jnode-x86-lite.iso, vminfo
  b2113603d-dirty-20261111-220523 = current tree + default flags): same gate
  (agent, 4 gc rounds, scan exception hits=0) and the mauve v1 control above.
FULL-REPO JUNIT, BOTH JDK PINS: JDK 11 -- 1568 tests, 1 error
(DefaultInterpreterSequenceTest#testRunRecoversPromptAfterAppendRedirect,
NoClassDefFoundError sun/misc/JavaLangAccess, identical on JDK 6, environmental).
JDK 6 -- core 352 tests = the 2 documented environmental suite-init errors;
cli 9, fs 9 suites, shell 528 (the same 1 JavaLangAccess error), gui 4, net 93,
sound 156 -- all otherwise green.
REMAINING (guest side, not run this session): mauve subsets v3/v4/v5, the
noforce mauve variant, and the MiniSieve guest run (its flagship RMW 1->0 is a
host-emission measurement, already recorded); v1/v2 force + both oracle modes
+ both boot gates are done. QEMU-native gates (bootl2/oracle/mauve phases of
regress.sh) need healthy host KVM; VBox reproductions of the same scoring
functions were used instead.

VERDICT: OPT-14 relaxed leg is host-gated (JDK 11 full green; JDK 6 = the 2
documented environmental suite-init errors only), full-repo JUnit green (1
environmental error on both pins), guest-boot-validated on
VBox (default entry: agent console + gc, exception-free; all-plugins entry:
CELLPROBE OK 11), and guarded by 2 new red-proofed tests. Rule (d) may now be
retired (flip jnode.l2.arrayforce default to false, or drop the rule-(d)
block) or kept as a permanent kill switch -- that is the user's call; nothing
is committed without the explicit request.

2026-12-11 CLASSLIB-PATCH REMOVED (C1/C2) -- NOT A BRANCH FIX
=============================================================
The C1/C2 bridge (core/classlib-patch, ClasslibPatchTest, the classlib-patch
ant target and both build wirings) was deleted. Reasons:
- C1 (Integer.parseInt("+10")): fixed upstream by the 2026.12.10_02 classlib
  release (already integrated in the sibling checkout); the April release this
  branch pins still throws. The host reference passes the check, so the
  failure is a pinned-dependency bug, not L2.
- C2 (AcuniaArrayListTest #153): the check expects trimToSize()/
  ensureCapacity() not to bump modCount, but host JDK 8 (1.8.0_271) throws
  ConcurrentModificationException in the exact scenario. It is not a
  conformance target; patching java.util.ArrayList to satisfy it made JNode
  diverge from the JDK. mauve_diff.sh cancels it (fails in noforce and force).
Rule recorded as item 9 in tests/l2oracle/AGENTS.md.

VALIDATION (current tree, pinned April classlib, no patches):
- regress.sh host label=204550: build/policy/anchors/t0/t3/t1/alljunit/census
  PASS; alljunit 438 tests, 0 failures (-2 = ClasslibPatchTest removed);
  census FAILED=0 and all lints 0. The stale compiled ClasslibPatchTest.class
  was removed from core/build/testclasses (CoreTestSuiteMembershipTest had
  flagged it after the source deletion).
- ISO: core/build/l2-nopatch-tests.iso 105021440 bytes, built
  20261211T184917Z, guest version b2113603d-dirty-20261211-204414, /ox staged;
  booted on VBox $JNODE_VM with GRUB entry 4 (tests, gnu.mauve plugin up).
- mauve v1 noforce: 62 rows, DONE, exactly 2 FAIL = Integer.parseInt #14
  (pass=15/fail=1/checks=16) and AcuniaArrayListTest #153
  (pass=158/fail=1/checks=159).
- mauve v1 force: same two FAILs only, 20/20 testlets, mauve_diff.sh rc=0
  (no force-only regression).
- J-family (LongTest NPE, BigDecimal AIOOBE, DecimalFormat NPE,
  LinkedList/Vector/BigInteger) does not reproduce on the fresh build.
- Evidence: $WORK/{gsh-mv1nf2,gsh-mv1f2}.out and
  isobuild2.log, tests/l2oracle/regress-204550.log.

STILL OPEN: desktop NPE (#923) probe not run on this image; FixProbe/
ImgMemCacheProbe remain standalone diagnostics. The classlib bump to
2026.12.10_02 (which fixes C1) is the follow-up, not part of this branch.

2026-12-12 CD MOUNT FAILURE ON PURE L2/L2: TRAP-PRECISION MISCLASSIFIED
LONG DIVIDES (ANCHOR-L2-253)
=====================================================================
SYMPTOM: pure L2/L2 (and AOT-L1A/JIT-L2) booted the desktop, but
FileSystemMounter said "Cannot read bootsector of sg0"; /devices stayed
empty. Splitting the build flags showed the defect was JIT L2:
AOT-L2/JIT-L1A mounted, AOT-L1A/JIT-L2 failed, pure L1A and pure AOT-L2
worked. Guest probes: FSBlockDeviceAPI.read(0) threw
IOException(cause SCSIException "Command error 0x50"), read(2048) threw
"ArithmeticException: Division by zero at address ..." at
SCSICDROMDriver.java:115. Direct SCSIDevice.executeCommand and
MMCUtils.readData probes succeeded, so the ATAPI packet path was fine.

ROOT CAUSE: IRControlFlowGraph.isTrapOnly returned true for every
isThrowingBinary op, i.e. IDIV/IREM AND LDIV/LREM. IDIV/IREM are real
hardware traps, but LDIV/LREM emit `call [edi+1560]` / `call [edi+?]`
to MathSupport.ldiv/lrem (GenericX86CodeGenerator generateBinaryOP,
ANCHOR-L2-080). The OPT-14 span relaxation makes forcedSpills use
isRealCall = isCallLike && !isTrapOnly, so values spanning a long
divide were NOT stack-homed. Emitted SCSICDROMDriver.read kept
`blockLength` in ESI across the ldiv call:
    mov esi,[capacity+12] ... push ... call [edi+1560] ... idiv esi
ldiv clobbers ESI (no x86 frame preserves EBX/ESI/ECX; saveRegisters
is a no-op everywhere), and `nrBlocks = length / blockLength` divided
by the leftover (zero for lba 2048; for lba 0 the leftover happened to
be non-zero, so the divide survived and the SCSI error surfaced).
`jnode.l2.trapreg=false` masked it because the legacy rule span-forced
every isCallLike quad, including LDIV/LREM.

FIX: isTrapOnly is now true only for IDIV/IREM BinaryQuads; LDIV/LREM
are real calls (isCallLike already covered them for DCE and the
always-executed reasoning). Rebuilt read() emission now has
    idiv dword[ebp-48]
i.e. the divisor is a stack home; verified with L2Dump on the host
before any ISO build.

GUARDS: PrimitiveTest#localAcrossLongDiv / #localAcrossLongRem (the
driver shape: a local divisor live across the 64-bit divide and reused
by a 32-bit divide) and L2PipelineTest#testAnchorL2_253_longDivideIsRealCall,
which (a) asserts isRealCall(LDIV/LREM) and (b) asserts every
non-argument range spanning the divide has a stack home. Red-proofed:
reverting isTrapOnly to `return isThrowingBinary(q)` failed the test
(67 tests, 1 failure); restoring it passed.

VALIDATION:
- regress.sh host label=253a: build/policy/anchors/t0/t3/t1/alljunit/
  census PASS; alljunit 439 tests, 0 failures (+1 new guard);
  census FAILED=0, all lints 0 (REGSPANSCALL/CALLNOTCALLLIKE included).
- ISO: core/build/l2-l2-play-tests.iso, 105961472 bytes, built
  20261212T044455Z with -Djnode.compiler=L2 -Djnode.jit.compiler=L2;
  bootimage log: "Compiling using X86-Stub and X86-L2 compilers",
  "Compiler union X86-Stub X86-L2".
- Guest VBox $JNODE_VM (instance $JNODE_L2_INSTANCE), GUI, GRUB entry 1:
  "[FileSystemMounter]: Mounted ISO9660 on /devices/sg0" and sg1
  (the same ISO is attached on IDE-0-0 and IDE-0-1).
- CdMountProbe on the guest: sectorSize=2048; reads at 0, 2048, 4096,
  32768 OK; sector 16 starts "CD001". The two previously failing
  reads (0 -> SCSI IOException, 2048 -> divide by zero) both pass.
- Boot log: no PANIC lines, no unexpected ERROR/Exception lines.

NOTE: the same ISO path is attached twice (IDE-0-0 from the earlier
config, IDE-0-1 from today's config), so sg0 and sg1 both mount it.
Harmless; detach one when convenient (VM must be powered off).

STILL OPEN: desktop NPE (#923); FixProbe/ImgMemCacheProbe remain
standalone diagnostics. Nothing committed without the explicit request.

2026-12-12 DOUBLE.PARSEDOUBLE HANG / TOSTRING HALF-VALUE ON PURE L2/L2:
SPILLED-COUNT SHIFTS WITH AN ECX DESTINATION (ANCHOR-L2-254)
=====================================================================
SYMPTOM: on the pure L2/L2 tests image the mauve
gnu.testlet.java.lang.Double.parseDouble testlet never finished;
`Double.parseDouble("1e137")` spun in FloatingDecimal's correctionLoop
(KDB: doubleValue -> multPow52/FDBigInt.mult/lshiftMe, allocating) and
`Double.toString(Double.longBitsToDouble(0x3E112E0BE826D695L))` printed
"5.0E-10" while the parsed bits were right. Host and L1A guests passed,
so this was L2-only and NOT caused by the ANCHOR-L2-253 isTrapOnly fix
(the bad emission predates it).

ROOT CAUSE: GenericX86CodeGenerator.generateBinaryOP has two arms whose
shift count is a FRAME SLOT (reg1/reg2/disp3 and reg1/disp2/disp3).
Unlike the reg3 arms they never went through writeShiftCountInCL: they
inlined push ECX; mov ECX,[count]; sal reg1,cl; pop ECX. When the
allocator homed the DESTINATION in ECX this shifted the count in place
and then restored the unshifted value -- `x <<= n` was a no-op. Host
L2Dump of sun.misc.FDBigInt.lshiftMe showed it verbatim:
    qb_39: mov ecx,dword ebx; push ecx; mov ecx,dword[ebp-36]
           sal ecx,cl; pop ecx
so FDBigInt.lshiftMe's `data[i] <<= shift` did nothing, which breaks
big5pow/FDBigInt.mult and therefore both the parse correction loop and
dtoa. ANCHOR-L2-165 had fixed the same hazard for the reg3 arms; these
two spilled-count arms were missed and no test covered them.

FIX: both arms (ISHL/ISHR/IUSHR, six sites) now call
writeShiftCountInCL((GPR) reg1, X86Register.EBP, disp3, kind), i.e. the
same park-value/shift-in-SR1/publish path as the reg3 arms. Emission for
the case above is now
    mov ecx,dword ebx; push ecx; mov ecx,dword[ebp-36]
    mov eax,dword[esp]; sal eax,cl; mov ecx,dword eax; pop eax

GUARDS: L2ModeMatrixTest#testShiftWithDestinationEcxAndSpilledCountKeepsTheValue
drives both arms with dst=ECX for ISHL/ISHR/IUSHR (6 shapes) and asserts
the park/scratch/publish structure and that the count is never the shift
target. Red-proofed: restoring the inline sequence made the new test
fail (21 tests, 1 failure); the fix passes (21 tests OK). The existing
testShiftWithDestinationEcxKeepsTheValue only covered the reg3 arms.

VALIDATION:
- regress.sh host --label 254: build/policy/anchors/t0/t3/t1/alljunit/
  census PASS; alljunit 440 tests, 0 failures (+1 new guard); census
  FAILED=0, all lints 0, OK=11879.
- Host L2Dump lshiftMe after the fix: `sal eax,cl` (was `sal ecx,cl`).
- ISO core/build/l2-l2-play-tests.iso rebuilt 20261212T070826Z,
  105957376 bytes, -Djnode.compiler=L2 -Djnode.jit.compiler=L2.
- Guest VBox $JNODE_VM instance $JNODE_L2_INSTANCE, GRUB entry 4, KDB: PD5/PD7 probes
  now match the host JDK exactly -- toString(1e-9) = "1.0E-9",
  parse("1e137") = 5c6132a095ce4930 in 2 ms (was a hang), parse(".3")
  0 ms cold (was ~100 s), countBits/readJavaFormatString/doubleValue
  all correct. countBits(Long.MIN_VALUE)=1 is the correct span answer.
- Full tests-entry validation on the same boot: guest javac of the ox
  probes OK; oracle force 923 lines and oracle aot 273 lines BOTH PASS
  with only the retired-set diffs (div_iii|-2147483648,-1 ->
  EX:ArithmeticException, classLiteral_i|4/|5 = 1), aotproof|ok;
  mauve v1 noforce/force DONE with mauve_diff rc=0 and
  gnu.testlet.java.lang.Double.parseDouble|pass=27|fail=0|checks=27 in
  both modes; mauve v2 noforce DONE (158 rows).

SERIAL HARNESS GOTCHA (validation-only, not an L2 defect): mauve v2
force "hung" twice (12 min, then a full 3600s timeout) with the last
mauve row always SimpleRead|running. It was NOT a guest spin: KDB after
each abort showed an empty ready queue and an idle shell, and running
SimpleRead ALONE in force mode passed in <60s (pass=1|fail=0). The real
cause is serial-console back-pressure: SimpleRead emits its long text in
many tiny DBG writes, the async serial console writer falls behind, and
the java thread blocks on console output. Re-running the SAME full v2
force subset with stdout redirected to a GUEST file
(`java MauveDriver force list2.txt ... > /jnode/tmp/mv2f-console.txt`)
completed in ~2 minutes with mauve|DONE, and the v2 noforce/force diff
is clean (base=52 forced=52, no force-only regressions). All remaining
mauve/probe runs now redirect stdout to guest files and fetch them
afterwards. WEDGE_SILENCE is also configurable via
JNODE_SERIAL_WEDGE_SILENCE (default still 180) so a long compile is not
mistaken for a wedged UART.

FULL GUEST VALIDATION, PURE L2/L2 (fixed ISO, entry 4) -- COMPLETE:
- guest javac of the ox probes: OK
- oracle force: PASS (923 lines, retired-set only); oracle aot: PASS
  (273 lines, aotproof|ok, retired-set only)
- mauve v1..v5 noforce AND force: all mauve|DONE. noforce-vs-force diff
  clean for v1 (20/20), v2 (52/52), v4 (19/19), v5 (63/63).
- MiniRun: force|1 rows with the expected constants (fstoreVar=2.5f,
  dsaConstVal=1.5, dsaConstIdx=2.5, dsaLocal=4.5, dstoreVar_d=1.5,
  dsaVoid=void), done. MiniSieve: init/load/store rep counts and
  sum=1230198099. 4 GC rounds OK.
- v3 was the only subset with a noforce/force difference
  (Class.ClassTest fail 14 -> 7, Class.init fail 1 -> 7). Reran v3 on
  the L1A baseline ISO (core/build/l2-nopatch-tests.iso, no --kdb):
  L1A shows the IDENTICAL difference, and the sorted per-testlet result
  rows are BYTE-IDENTICAL to L2 in both modes (17 testlets each). So the
  Class/reflect failures (modifiers "got 1 but expected 17",
  Class.forName "Unknown type i") are pre-existing JNode semantics, not
  an L2 defect. Remaining v1/v2/v4/v5 L1A subsets were run for the same
  L1A-vs-L2 row comparison.

FINAL L1A-vs-L2 MAUVE COMPARISON (all 5 subsets x noforce/force, sorted
per-testlet result rows): v1 20/20, v2 52/52, v3 17/17, v4 19/19
IDENTICAL in both modes. v5 (63 testlets) differs ONLY in the code
address embedded in one exception string:
    SimpleDateFormat.regress runEX ArithmeticException Division by zero
    L1A address 2ED835F1, L2 address 23DB5309, pass=5|fail=4|checks=9
on BOTH. Pass/fail counts are identical; only the (compiler-dependent)
address differs, and the divide-by-zero itself reproduces on L1A, so it
is a pre-existing JNode issue, not an L2 regression. Conclusion: every
mauve testlet behaves the same on pure L2/L2 as on the L1A baseline.

OPEN (not L2): SimpleDateFormat.regress divide-by-zero (5/9 checks),
Class/reflect modifiers+forName failures, desktop NPE #923. All
reproduce identically on L1A. Nothing committed without explicit request.

ENV GOTCHA (bit us twice): jnode-vbox `start --kdb` makes UART1 a pipe;
if no kdb_mux is connected the guest's boot-log writes block and the VM
sits on a black screen with only "Ue" visible while wait-ready times out
after 900 s. The previous kdb_mux had died with the old VM. Starting
`kdb_mux.py --instance $JNODE_L2_INSTANCE` again un-wedged the SAME boot instantly
(boot messages flowed from 00:00:03,893). Always have the mux running
before a --kdb boot, or use the default file boot log.

2026-12-14 ANCHOR-L2-257, CONSERVATIVE CROSS-BLOCK COPY COALESCING (S2)
=====================================================================
IMPLEMENTATION: coalesceCrossBlockCopies rewrites x=y's uses to y only when
(1) y has one live definition in a different block dominating the copy,
(2) x has one live definition (the copy itself), and (3) the copy dominates
every use, with same-block uses ordered after it. Methods with exception
handlers or jsr/ret subroutines are excluded: ordinary dominance does not
model their exceptional/resume edges. A def/use index avoids the original
candidate-per-CFG rescanning; copy-free methods return before indexing.
The pass runs before removeDefUseChains and is gated by jnode.l2.coalesce
(default on). The first global-use-rewrite attempt failed handler, SSA
corpus and jsr tests; those existing guards plus the new dominance checks
are part of the final safety argument.

GUARD: L2PipelineTest#testCrossBlockCopyCoalescing. smallArrayLoop has two
variable copies with coalescing off (loop-carried index + dominating array
copy) and exactly one with it on; noCoalesceMultiDef keeps its edge copy in
both modes. Red proof with only the pipeline call disabled:
  only the dominating single-def array copy is removed expected:<1> but was:<2>
Restored: L2PipelineTest OK (70 tests).

HOST: regress.sh host --label 257b PASS. alljunit 458 tests, 0 failures,
0 errors; core census FAILED=0, lints=0, labelcensus=0 and every other
census gate 0. git diff --check clean.

COMPILEREVAL (same-artifact off/on, final run, 702 real-corpus methods):
  metric         S2 off   S2 on    delta       L2/L1A on
  quality_instrs 45364     45212    -152       1.1883x
  code_bytes     273568    273056   -512       1.2356x
  mem_refs       28198     28095    -103       1.4691x
  stores         11330     11235    -95        2.4928x
  pushes         7960      7930     -30        1.3361x
  pops           2881      2851     -30        4.5182x
  cond_jumps     4520      4520     0          1.0897x
Small corpus: -8 instructions, -32 bytes, -8 memrefs and -8 stores; L2
stays ahead of L1A (0.828x instructions, 0.971x bytes, 0.853x memrefs).
JIT medians were retained as a secondary/noisy metric; generated-code
quality is the acceptance priority for this stage.

GUEST VALIDATION -- ALL GREEN:
- regress.sh bootl2 --label 257boot3: pure L2/L2 image and compiler-union
  policy PASS; TWO TCG boots to agent shell, serial console after 251s and
  282s, four GC rounds per boot, exception hits=0 for both.
- regress.sh oracle --label 257live4: 923-line complete result ending in
  done; force|132, per-method/type force proofs and all repeat rows valid;
  host diff contains only retired div_iii MIN/-1 and classLiteral_i 4/5.
- regress.sh aotoracle --label 257aot: pure L2/L2 ISO policy PASS, 273-line
  result ending in done, force|-1/mode|aot/aotproof|ok, retired-set only;
  serial exception hits=0.
- regress.sh mauve --label 257mauve: v1 noforce and force both DONE,
  62 and 102 rows, mauve_diff base=20 forced=20 with no force-only
  regressions or missing testlets.

VALIDATION-HARNESS FIXES (not L2 codegen changes):
- start_qemu.sh ignored QEMU_ACCEL=tcg and always emitted accel=kvm:tcg, so
  the supposed TCG fallback retried the same failed KVM path and produced
  empty 420s logs. It now honors the override. Red proof: pre-fix dry-run
  printed accel=kvm:tcg; boot-l2's new dry-run selftest fails rc=2 before
  boot when the fix is reverted. Both subsequent bootl2 attempts passed.
- mk-ox-iso.sh could inherit a newer stale menu.lst (default 0) even when
  asked for conf-x86-tests (default 4), yielding guests with no javac or
  mauve plugin. It now installs the selected menu unconditionally and
  compares the re-mastered ISO menu byte-for-byte with the requested conf.
  Red proof: pre-fix ISO differed at default 0 vs default 4; fixed builds
  pass for both conf-x86-tests and conf-x86 (AOT).
- The agent prompt can precede a Java proclet's result-file completion, and
  a full-file cat can wedge the serial console. An early gate fetched a
  truncated 283-row oracle with repeatcheck|NONE; a manual no-poweroff run
  later proved 923 rows + done. regress.sh now waits for done/mauve|DONE
  and fetches <=100-line chunks; boot-l2's AOT path uses the same protocol
  (100-line chunks). Corrected force/AOT/mauve gates are all green.
- Per-machine gotcha: JNode-L2OC was initially still attached to the S6 ISO
  rather than the verified live ISO. Both IDE DVD devices were pointed at
  all/build/cdroms/jnode-x86-lite.iso and the path was rechecked before the
  successful live legs. This was configuration, not a source defect.

Nothing committed without explicit request.

2026-12-15 ALL MAUVE CYCLES, FINAL CONSOLIDATED GATE
===================================================
The initial S2 validation ran mauve v1 only; v2-v5 were still outstanding.
regress.sh mauve 1 2 3 4 5 --label 257mauve-final2 is now GREEN with zero
failures, all ten noforce/force runs complete and ending in DONE:
  v1 base=20 forced=20; v2 base=52 forced=52; v3 base=17 forced=17;
  v4 base=19 forced=19; v5 base=63 forced=63.
No force-only regressions and no testlets missing from force. v5's only
reported delta is FIXED-UNDER-FORCE Double.DoubleTest base fail=1 -> force
fail=0 (an improvement, not a regression).

The full cycles exposed three collector/environment issues, not L2 codegen
regressions:
- /tmp/jnode/vbl2 was absent on the first attempt, so VirtualBox could not
  create boot.log and no test ran; recreate it with jnode_paths.py --mkdir.
- Mauve console output can block the serial console and trigger mux resends;
  Java stdout is now redirected to a guest diagnostic file. Structured
  result rows continue to go to their original noforce/force files.
- A 150-line fetch can hit the console's ~10KB output boundary; chunks are
  now 100 lines. Also wait for MauveDriver.class on the staged CD before
  starting, because the agent shell can be ready before the ISO mount.
Final proof: 62/102, 158/262, 53/87, 59/97 and 191/317 rows for v1-v5
noforce/force respectively, with one DONE per file and gate failures=0.

2026-12-16 ANCHOR-L2-258, NESTED PHI RESETS AND SPILLED INT CONSTANTS
===================================================================
The new autonomous shadow validation exposed three pure-L2/L2 failures that
were absent from the legacy force-only gate: BigInteger.modInverse (29/0 on
L1A -> 15/14 on L2), BigInteger.multiply (9/0 -> 5/4), and
SimpleDateFormat.regress (ok 10/5 -> exception). All three reproduced in an
isolated three-testlet VM. Two independent defects were found and fixed:

1. Nested inner-loop phi routing rejected a tagged outer-body entry when the
   source was defined outside the inner loop, then fell back to the source's
   def block. The reset therefore ran only in B0, and later inner loops began
   with j=-1. taggedUsableEdge now accepts the exact tag when its definition
   dominates it, preserving handler/always-executed checks. P15 was taught
   that dominance-proven acceptance is not full-edge-only acceptance.
   multiplyToLen, BigInteger.multiply and isProbablePrime now all return 1.
   Guard: L2PipelineTest#testNestedLoopPhiResetUsesDominatingTag. Red proof:
   reverting the condition reports "nested-loop reset missing on tagged
   outer-body entry B129: expected l8_6 = s12_14".
2. ConstantRefAssignQuad intentionally omitted every spilled int store on the
   assumption that all uses became immediates. An inlined isJulianLeapYear
   retained a memory-form divisor, however, so idiv read an unwritten home
   and raised #DE. Live spilled int constants are now materialized. The inline
   dump shows mov dword[ebp-60],0x00000004 immediately before idiv, and direct
   JulianCalendar fixed-date probes return 1-1-1 and 2000-1-1.
   Guard: L2ModeMatrixTest#testSpilledIntConstantDefIsMaterialized (red before
   the fix). L2Dump gained opt-in --inline/--inline-ir/--inline-ssa views for
   this class of defect.

Original candidates after both fixes: modInverse 29/0, multiply 9/0,
SimpleDateFormat.regress 10/5 with no exception, matching L1A. Three complete
165-testlet autonomous comparisons left only three stable improvements:
Class.ClassTest 55/14 -> 56/13, Double.DoubleTest 107/1 -> 108/0, and
LinkedHashMap.LinkedHashMapTest runEX -> 374/0. The reviewed baseline was
updated with exactly those entries, and the final complete legacy comparison
is PASS (165/165 results).

HOST AND PERFORMANCE: regress.sh host --label 258f green -- 460 tests, census
FAILED=0, lints=0, p15=0/0. A same-artifact CompilerEval ablation over the 702
real-corpus methods showed ZERO change in quality_instrs, code_bytes,
mem_refs, stores, pushes, pops, or cond_jumps from the new constant store.

BOOT: regress.sh bootl2 --label 258boot3 is green. The default 1024MB heap
hit GC/OOM on this host; with 2048MB and BOOT_TIMEOUT_TCG=1800 both pure
L2/L2 TCG boots reached the shell (420s and 424s), completed four GC rounds
per boot and recorded exception hits=0. The older 420s timeout was four
seconds too short on this run, not a compiler failure.

FORCE AND FULL MAUVE: regress.sh isobuild oracle mauve --full --label
258live is green. Force oracle has 934 complete result rows, force|135 and
valid repeat/force proofs; multiplyToLenReset, bigIntegerMultiplyCheck and
bigIntegerPrimeCheck are all I:1 in all three passes, with only the
documented retired-set differences. Mauve v1-v5 noforce/force all complete:
20/20, 52/52, 17/17, 19/19 and 63/63, with no force-only regressions or
missing testlets.

AOT ORACLE: regress.sh aotoracle --label 258aot is green. The pure L2/L2
ISO policy passes, the guest completes 275 rows plus done with
force|-1/mode|aot/aotproof|ok, and only the documented retired-set
differences remain. multiplyToLenReset, bigIntegerMultiplyCheck and
bigIntegerPrimeCheck are again I:1. Boot-log exception hits=0.

2026-12-17 NORMALIZER BOOT STATICS AND ANCHOR-L2-259
=================================================
The expanded autonomous PR shards exposed three independent issues beyond
ANCHOR-L2-258. TOPS call arguments now cover VM-generated serialization
constructors (guarded by L2ModeMatrixTest#testTopStackCallArgumentIsAcceptedWithoutPush).
A boot-image seeding bug copied NormalizerImpl.isDataLoaded=true from the host
while leaving NormTrieImpl uninitialized; its later <clinit> cleared the copied
trie, so the outer constructor refused to reload it. Raw statics probes showed
loaded=1/trie non-null at boot becoming loaded=1/trie null after getNorm32.
AbstractBootImageBuilder now leaves NormalizerImpl statics for the target
<clinit> to rebuild from unorm.icu. The isolated URI.ToASCIIStringTest was an
exception before and is green after; both collator cases and generated
serialization representatives are also green.

Constant branch folding followed getAssignQuad() through deSSA copy chains,
which remembers only the LAST definition. An inlined boolean phi therefore
looked constant from its last predecessor even when the other predecessor
produced the opposite value. JulianCalendar.getFixedDate(1400,3,1) returned
511042 instead of 511043 and GregorianCalendar.first had 20 failures in Julian
leap years. constInt/constRefIsNull now require exactly one live definition at
every link, matching foldConstantCompares. L2PipelineTest#
testMultiDefinitionBranchFolding preserves all five runtime branches. A pre-fix
class overlay (verified loaded by -verbose:class) fails it expected 5/was 4;
the fixed tree has 462 green tests and census FAILED=0/lints=0. The new
mergedBranchDate_jiii oracle rows return 511043, 511408 and 512504 on host,
forced L2 and AOT L2. CompilerEval changes only the regression fixture: +4
instructions, +32 bytes, +3 memrefs, +2 stores and one preserved conditional
branch; no production method changed.

VALIDATION: force oracle 944 rows, force|136, complete done and valid force and
repeat proofs, retired differences only. AOT oracle 278 rows, force|-1/
mode|aot/aotproof|ok, the same three date rows and zero boot exceptions. Two
independent pure-L2/L2 TCG boots each completed four GC rounds with zero
exceptions. The official autonomous PR gate is PASS: 12 shards, 593 requested,
593 results, zero failed shards, including all 29 reviewed legacy exceptions.
Logger.PR35974 is the only PR-only exclusion, approved after identical L1A/L2
timeouts (including 4 GiB) and a successful direct timer probe showed a
pre-existing resource-stress test rather than an L2 divergence. It remains in
the full investigation list; exclusions.tsv records the evidence, and 15
autonomous unit tests cover the list/result contracts. The legacy regress.sh
and Mauve paths remain intact. A FAT-backed autonomous AOT probe runner was
also prototyped but withdrawn after repeated failures to produce a result;
no unfinished runner is retained, and the serial AOT oracle above is the
current value-level proof. That probe shard and an optional CI matrix remain
future work.

2026-12-27 LOCAL/CLASSLIB REMOVED; HOST GATE GREEN ON CLASSLIB-2026.12.26_01
=============================================================================
Revalidating L2 after the classlib bumps (2026.12.25_01 -> 2026.12.26_01)
turned the host gate red twice. Both reds were stale local artifacts, and
neither was an L2 regression:

1. Nine orphaned sun/font classes in core/build/classes (Dec 17 build) --
   MemTrueTypeFont*, MemFontStrike, FreetypeScalerImpl* -- shadowed the jar
   copies after bc2136598 moved those classes into the classlib. javac
   resolved the stale MemTrueTypeFont (no load(String)) and the build phase
   died; every other phase cascaded (regress-cls1225-host). Deleted after
   verifying each against all/lib/classlib.jar.

2. local/classlib, an unpacked Dec-12 classlib, was preferred over
   all/lib/classlib.jar by every L2 host harness loader (L2TestVm,
   L2Census, L2PipelineTest, L2Dump, IRTest, CompilerEval and the ten
   tools/*Dump helpers) and on the regress.sh host classpath.
   ca4d0323b (2026-12-24) renamed NativeClass.getInterfaces to
   getInterfaces0 for the new classlib shape, so decoding the stale copy's
   java.lang.Class (native getInterfaces, no getInterfaces0) threw
   ClassFormatError and cascaded through t3, t1, alljunit and census
   (regress-cls1226-host: probe shape 0/30, all census metrics missing).
   Refreshing the directory from the jar turned the gate green
   (regress-cls1226-host2, 2026-12-26), confirming the diagnosis.

The convention itself was the hazard, so it is gone: local/classlib and its
stale backup are deleted, and every harness, tool and script now reads the
packed all/lib/classlib.jar only -- jar: URLs for the VmSystemClassLoader
loaders, the jar path on host classpaths; census-wide.sh unpacks the jar to
/tmp/census-classlib fresh on every run (the census scans a directory).
Docs and the ANCHOR-L2-087 comments record the hazard; the anchor registry
is regenerated.

Guard (red -> green): with local/classlib deleted and the tree otherwise
unchanged, the full host gate is red exactly as recorded above. After the
change, the same gate with NO unpacked classlib anywhere is green:
regress-noclasslib, 2026-12-27 -- build, anchors, t0, t3, t1, alljunit and
census all PASS on classlib-2026.12.26_01, census OK=12197 FAILED=0,
probe shape 30/30, all 17 census metrics 0. tools/build.sh compiles all
24 tool classes and CompilerEval javacs clean from the jar-only classpaths.
2026-12-27 GUEST REVALIDATION ON CLASSLIB-2026.12.26_01; THREE VM FIXES
=============================================================================
The official 12-shard PR gate on a fresh attested L2/L2 image (built from
626584770 + the jar-only tree) collected 593/593 results. Eight shards
matched the Dec-17 baseline exactly; four carried result changes, every
one of them compiler-independent (L1A and L2 byte-identical on the changed
testlets, single- and pair-class differentials) -- zero L2 codegen
regressions. One real VM bug, one latent VM bug it exposed, and one
framework consumer both had in common:

1. Class.init 14/1 -> 13/1 with IllegalAccessException at check 13.
   ANCHOR-L2-260: the JDK-8 no-arg Reflection.getCallerClass() read the
   invoke-elided class context, so when its @CallerSensitive caller was
   Method.invoke itself the answer shifted one frame too deep
   (PluginTestHarness instead of the testlet). New raw (non-elided) walk
   in VmSystem.getRawClassContext, the no-arg bridge switched to it, and
   the inliner depth-reader set extended. Host JDK 1.8.0_271 is 15/15;
   both compilers returned exactly to the 14/1@13 baseline shape with no
   exception.

2. ClassTest test_getInterfaces check 1 flipped with the image layout.
   ANCHOR-L2-261: Class.getInterfaces0 walked the transitive
   allInterfaceTable -- HashSet-ordered, so identity hashes decided the
   order and any bootimage change could flip it. Now reads the declared
   interface table (class-file order, VmType.getDeclaredInterface), with
   a not-yet-defined fallback to the old closure.

3. The declared-only semantics broke the boot. Device.registerAPI
   registered ancestor APIs (IDEDeviceAPI -> PartitionableBlockDeviceAPI
   -> BlockDeviceAPI) by silently relying on the old TRANSITIVE
   getInterfaces; with declared-only semantics BlockDeviceAPI never
   reached the IDE disk, IDEDiskPartitionDriver died in
   MappedBlockDeviceSupport, earlymount skipped the FAT and the
   autonomous boot never ran autorun.ini nor halted -- five boots of
   fixed images looked "wedged at Configuring loopback" while the boot
   had in fact simply finished without a halt. Diagnosed live on the
   idle guest (device start hda printed the full chain); registerAPI now
   computes its own recursive ancestor closure, JDK-style. Earlymount,
   halts and the driver stack are fully restored. A first attempt that
   blamed a Device-not-a-partition race was REVERTED: no such window
   exists (devices only become visible after startDevice inside
   register), and the retry was masking the deterministic failure for 30s.

VALIDATION: host gate green after every step (labels getcaller-fix,
getifaces-fix, getifaces-fix2, earlymount-fix, deviceapi-fix). Pair runs
on both compilers byte-identical: ClassTest 56/13 with test_getInterfaces
green, Class.init 14/1@13, earlymount OK, guest halts in ~30s. Shard-003
re-run: PASS, 50/50 results, all baseline-matched (manifest in
/tmp/opencode/l2-cls1226-pr-shards/shard-003). Shards 006/007/008 remain
red ONLY on the library-alignment deltas (DecimalFormat.format 119/1,
AcuniaArrayListTest 156/5, SimpleDateFormat.parse 24/0 fully green,
SimpleDateFormat.regress ['0'], Calendar.set ok 39/0) -- the host JDK
fails the same regressed checks, so those are reviewed-baseline updates,
not bugs.

INFRA: run_mauve reuses fat_ci.vdi paths; a recreated VDI with a new UUID
collides with the stale VirtualBox media registry entry and startvm fails
with stderr swallowed -- the run then burns its full timeout and reports
verdict=MISSING. Closing the medium before reruns fixes it; a hardening
patch (closemedium + unsilenced storageattach/startvm) is proposed.

2026-12-29 BASELINE REVIEW COMMITTED; OFFICIAL PR GATE PASS ON CURRENT HEAD
=============================================================================
The library-alignment baseline update was reviewed and applied to
legacy-expected.tsv (DecimalFormat.format 119/1@0, AcuniaArrayListTest
156/5@0, SimpleDateFormat.regress 10/5@0, SimpleDateFormat.parse 24/0,
Calendar.set ok 39/0; evidence header in the file). List contracts are
unchanged: pr=593, legacy-exceptions=29, full=685; all 15 autonomous unit
tests pass and gen_lists --check is clean. The official 12-shard PR gate
was then re-run end to end on a fresh attested pure-L2/L2 image built from
current HEAD: shards=12 requested=593 results=593 failed=0 -- every shard
PASS, including the three previously-red ones (006/007/008), with earlymount
healthy and every guest halting in 25-85s. Outputs:
/tmp/opencode/l2-1229-official-pr-shards (per-shard results, verdicts,
manifests, summary.json).
