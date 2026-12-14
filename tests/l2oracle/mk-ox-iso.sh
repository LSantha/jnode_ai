#!/bin/sh
# Oracle ISO builder (tracked: tests/l2oracle/mk-ox-iso.sh): normal lite
# build, then stage the oracle sources onto the CD under ox/ and re-master
# the ISO with mkisofs
# (same El Torito flags as all/build-x86.xml). Guest reads them from the CD
# (8.3-mangled names -- copy+rename on guest, then javac). This kills the
# per-line echo push, which reliably OOMs the guest heap (~440 lines).
set -e
# Resolve $0 through the local/mk-ox-iso.sh symlink, so the tracked location
# (tests/l2oracle/mk-ox-iso.sh) and the compatibility symlink both compute
# the same repository root.
ROOT=$(cd "$(dirname "$(readlink -f "$0")")/../.." && pwd)
cd "$ROOT"

# Per-machine overrides (JDK, VM, instance): gitignored env.sh.
[ -f "$ROOT/tests/l2oracle/env.sh" ] && . "$ROOT/tests/l2oracle/env.sh"

# ANCHOR-L2-234 (F4): knobs for the aotoracle leg. OX_COMPILER_FLAGS builds
# the bootimage with the given compilers (pure L2/L2), OX_ISO_OUT redirects
# the build AND the re-master AND the .artifact stamp off the live path.
# Guard: a compiler-flagged build must never write the LIVE oracle ISO --
# that is the ANCHOR-L2-170 clobber backwards (the live legs would then boot
# an L2 image without knowing), so refuse instead of guessing.
OX_ISO_OUT=${OX_ISO_OUT:-all/build/cdroms/jnode-x86-lite.iso}
# Normalize to absolute: a relative OX_ISO_OUT is passed to ant as
# -Djnode-x86-lite.iso and ant resolves it against basedir=all/, which
# doubles to all/all/build/cdroms/... and jiic-iso dies FileNotFoundException
# (reproduced 2026-10-07, interactive shell included -- not an env issue).
case "$OX_ISO_OUT" in
  /*) ;;
  *) OX_ISO_OUT="$ROOT/$OX_ISO_OUT" ;;
esac
OX_COMPILER_FLAGS=${OX_COMPILER_FLAGS:-}
# Which GRUB menu the CD masters: conf-x86-tests defaults to the tests entry
# (tests.jgz, needed by the live oracle+mauve legs); conf-x86 defaults to the
# full entry (full.jgz). The aotoracle leg passes conf-x86: its probe run
# needs neither junit nor mauve, and the tests entry boots with an
# intermittent plugin-start exception spectrum (NNF/NPE/IAE -- OPEN row) that
# would make the serial-log score flaky for reasons unrelated to AOT values.
OX_CONF_DIR=${OX_CONF_DIR:-$ROOT/tests/l2oracle/conf-x86-tests}
if [ -n "$OX_COMPILER_FLAGS" ] && [ "$OX_ISO_OUT" = "$ROOT/all/build/cdroms/jnode-x86-lite.iso" ]; then
  echo "REFUSING: OX_COMPILER_FLAGS=[$OX_COMPILER_FLAGS] with the live ISO path." >&2
  echo "Set OX_ISO_OUT too (e.g. core/build/l2-aot-oracle.iso)." >&2
  exit 2
fi
echo "== out=$OX_ISO_OUT flags=[$OX_COMPILER_FLAGS] conf=$OX_CONF_DIR"

echo "== drop stale ox/ staging (not idempotent otherwise: leftover ox/ from"
echo "   a previous run lands in the build's own jiic-iso basedir and trips"
echo "   the jiic-iso large-tree NPE, GH #648; 2026-09-18)"
rm -rf "$ROOT/all/build/x86/cdrom-lite/ox"

echo "== stub gate"
if grep -rl "Unresolved compilation problem" cli/build/classes 2>/dev/null | head -n 1 | grep -q .; then
  echo "STUBS PRESENT -- abort"; exit 1
fi
echo "gate clean"

echo "== touch backend, but only what is stale (ISO hygiene, no needless recompile)"
# ANCHOR-L2-160: the bootimage is NOT rebuilt when only -Djnode.compiler
# changes (Ant sees it up to date), so an ISO built right after an L2 build
# silently carries the L2 bootimage and panics at boot. Drop it and let the
# default (L1A) image be regenerated; the .debug/.txt dumps are ~400MB.
# ANCHOR-L2-173: the KERNEL BLOB has to go too, not just bootimage.bin.
# jnode32.gz is what the guest actually boots and it is what the ISO ships;
# Ant happily reuses it, so deleting only bootimage.bin left a ~3h-old
# bootimage in the "fresh" ISO (its embedded version string still read
# a6df367f8-dirty-20260926-235942 while HEAD was 6616ecd02). Delete the
# whole bootimage dir and both kernel blobs so the L1A image is really
# regenerated, then verify the version string inside the new blob below.
rm -rf "$ROOT/all/build/x86/32bits/bootimage"
rm -f "$ROOT/all/build/x86/jnode32.gz" "$ROOT/all/build/x86/jnode64.gz"
# Touching unconditionally recompiled 64 files (~35s) on every ISO build even
# when core/build/classes was already current -- the very thing the hygiene
# exists to prevent (stale backend), inverted into wasted work. Touch only
# sources with no up-to-date class.
STALE=0
for src in core/src/core/org/jnode/vm/x86/compiler/l2/*.java \
           core/src/core/org/jnode/vm/compiler/ir/IRControlFlowGraph.java \
           core/src/core/org/jnode/vm/compiler/ir/LinearScanAllocator.java \
           core/src/core/org/jnode/vm/compiler/ir/quad/*.java \
           core/src/core/org/jnode/assembler/x86/X86BinaryAssembler.java; do
  cls="core/build/classes/${src#core/src/core/}"
  cls="${cls%.java}.class"
  if [ ! -f "$cls" ] || [ "$src" -nt "$cls" ]; then
    touch "$src"
    STALE=$((STALE + 1))
  fi
done
echo "touched $STALE stale backend source(s)"

echo "== build (local conf: $OX_CONF_DIR, hands-off boots)"
# shellcheck disable=SC2086 -- OX_COMPILER_FLAGS is deliberately word-split
sh build.sh $OX_COMPILER_FLAGS -Djnode-x86-lite.iso="$OX_ISO_OUT" \
  "-Dmy-conf.dir=$OX_CONF_DIR" cd-x86-lite

STAGE=all/build/x86/cdrom-lite
# The ISO task can leave an existing, newer menu.lst untouched when the
# requested conf directory changes. That produced a default-0 ISO from a
# conf-x86-tests build (no javac/mauve plugins) on 2026-12-14. Install the
# selected menu unconditionally before the re-master below.
cp "$OX_CONF_DIR/menu-cdrom.lst" "$STAGE/boot/grub/menu.lst"
cmp "$OX_CONF_DIR/menu-cdrom.lst" "$STAGE/boot/grub/menu.lst"

echo "== stage ox/"
mkdir -p "$STAGE/ox"
cp tests/l2oracle/Probes.java tests/l2oracle/OracleDriver.java \
   tests/l2oracle/MiniProbes.java tests/l2oracle/MiniRun.java \
   tests/l2oracle/Run1.java tests/l2oracle/PropsForce.java \
   tests/l2oracle/MiniSieve.java tests/l2oracle/FixProbe.java \
   tests/l2oracle/ImgMemCacheProbe.java "$STAGE/ox/"

echo "== stage ox/mauve/ (testlet classes come from the gnu.mauve plugin in"
echo "   tests.jgz, loaded in place; only local probes not in mauve.jar here)"
mkdir -p "$STAGE/ox/mauve"
# Compile MauveDriver fresh from source: /tmp/l2t/MauveDriver.class was a
# Sep-17 artifact and went stale when the driver gained the ANCHOR-ORACLE-
# RESOLVE / resolveCpRefs forcing path. Stale bytecode on the CD silently
# re-runs the old driver (wrong forcing) -- always bake from source.
JAVAC="${JAVAC:-$(command -v javac)}"
mkdir -p /tmp/mauve-build
"$JAVAC" -cp /tmp/jars/mauve -d /tmp/mauve-build \
    tests/l2oracle/MauveDriver.java \
    tests/l2oracle/Run1.java \
    tests/l2oracle/HashProbe5.java
cp /tmp/mauve-build/MauveDriver.class \
    "/tmp/mauve-build/MauveDriver\$Harness.class" \
    /tmp/mauve-build/Run1.class /tmp/mauve-build/HashProbe5.class "$STAGE/ox/mauve/"
rm -rf /tmp/mauve-build
# ANCHOR-L2-140: StrProbe is the minimal reproducer for the L2 byte[] String
# regression (StringTest #14/#17, String.decode). Staged as a sibling so it
# survives the fresh staging and can be run via MauveDriver force/noforce.
# (Package path: gnu/testlet/java/lang/StrProbe.class.)
mkdir -p "$STAGE/ox/mauve/gnu/testlet/java/lang"
# StrProbe.class was a per-machine /tmp leftover; its source is not in the
# tree and no staged ISO survives on this host (measured 2026-09-30: no ISO
# under the repo or /tmp carries /ox at all). It is not referenced by any of
# mauve-subset-v1..v5, so skipping it does not change any batch result --
# but say so, rather than silently dropping a probe.
if [ -f /tmp/StrProbe.class ]; then
  cp /tmp/StrProbe.class "$STAGE/ox/mauve/gnu/testlet/java/lang/"
else
  echo "WARNING: /tmp/StrProbe.class absent, not staged (not in any mauve list)" >&2
fi
cp tests/l2oracle/mauve-subset-v1.txt "$STAGE/ox/mauve/list.txt"
cp tests/l2oracle/mauve-subset-v2.txt "$STAGE/ox/mauve/list2.txt"
cp tests/l2oracle/mauve-subset-v3.txt "$STAGE/ox/mauve/list3.txt"
cp tests/l2oracle/mauve-subset-v4.txt "$STAGE/ox/mauve/list4.txt"
cp tests/l2oracle/mauve-subset-v5.txt "$STAGE/ox/mauve/list5.txt"
# v3 chunk lists staged on CD (flat ox/mauve/ level): JFAT writes corrupt
# (free-entry-in-chain, 2026-09-17) so run_chunk.sh --cd reads lists from
# the CD instead of pushing them to hdb1. Split on the "# --- eN" markers.
for _c in e1 e2 e3; do
  awk "/^# --- $_c/{f=1;next} /^# --- /{f=0} f && \$0 !~ /^#/ && \$0 != \"\"" \
    tests/l2oracle/mauve-subset-v3.txt > "$STAGE/ox/mauve/chunk-$_c.txt"
done
# v4 chunk lists (same JFAT-avoidance rationale; split on "# --- fN").
for _c in f1 f2 f3; do
  awk "/^# --- $_c/{f=1;next} /^# --- /{f=0} f && \$0 !~ /^#/ && \$0 != \"\"" \
    tests/l2oracle/mauve-subset-v4.txt > "$STAGE/ox/mauve/chunk-$_c.txt"
done
# v5 chunk lists (same JFAT-avoidance rationale; split on "# --- gN").
for _c in g1 g2 g3 g4 g5; do
  awk "/^# --- $_c/{f=1;next} /^# --- /{f=0} f && \$0 !~ /^#/ && \$0 != \"\"" \
    tests/l2oracle/mauve-subset-v5.txt > "$STAGE/ox/mauve/chunk-$_c.txt"
done
ls -la "$STAGE/ox/mauve/"chunk-*.txt

echo "== re-master ISO"
# -R (Rock Ridge) is REQUIRED: without it mkisofs is 8.3-only (MAUVEDRI.CLA)
# and the guest cannot match long class names. -J (Joliet) is harmless.
mkisofs -o "$OX_ISO_OUT" -R -J \
  -b boot/grub/eltorito.s2 -no-emul-boot -boot-load-size 4 -boot-info-table \
  "$STAGE" > /tmp/mkisofs.log 2>&1
tail -n 3 /tmp/mkisofs.log

# ANCHOR-L2-172: assert the staged probes actually made it into the image.
# A plain `build.sh cd-x86-lite` (the host compile gate) re-masters this ISO
# from the build's own cdrom-lite dir, which does NOT contain ox/ -- the guest
# then boots an image where /devices/sg0/ox is missing and every oracle,
# PropsForce and one-testlet run fails with "no protocol" / "syntax error",
# which looks like a broken probe rather than a broken artifact. Caught exactly
# that way on 2026-09-27.
if command -v isoinfo >/dev/null 2>&1; then
  # NB: isoinfo lists ISO9660 names, which are UPPERCASE (/OX). The guest
  # reads them through Rock Ridge, which preserves the staged case
  # (/devices/sg0/ox/...), so the check must be case-insensitive.
  if isoinfo -f -i "$OX_ISO_OUT" 2>/dev/null | grep -qiE "^/ox(/|$)|/ox/"; then
    echo "== staged ox/ present in ISO: yes"
  else
    echo "== staged ox/ MISSING from ISO -- probes would not be visible to the guest"
    exit 1
  fi
  MENU_EXTRACT=/tmp/mk-ox-iso-menu.$$.lst
  isoinfo -i "$OX_ISO_OUT" -x '/BOOT/GRUB/MENU.LST;1' > "$MENU_EXTRACT" 2>/dev/null
  if ! cmp -s "$OX_CONF_DIR/menu-cdrom.lst" "$MENU_EXTRACT"; then
    echo "== GRUB menu MISMATCH: ISO does not carry $OX_CONF_DIR/menu-cdrom.lst"
    diff -u "$OX_CONF_DIR/menu-cdrom.lst" "$MENU_EXTRACT" | head -n 40
    exit 1
  fi
  rm -f "$MENU_EXTRACT"
  echo "== GRUB menu matches $OX_CONF_DIR/menu-cdrom.lst"
else
  echo "== isoinfo unavailable; cannot assert staged ox/ (checked on the host instead)"
  [ -f "$STAGE/ox/Probes.java" ] || { echo "staging dir has no Probes.java"; exit 1; }
fi

echo "== verify backend baked"
javap -classpath core/build/classes -c \
  org.jnode.vm.x86.compiler.l2.GenericX86CodeGenerator 2>/dev/null \
  | grep -c TopStackLocation
ls -la "$OX_ISO_OUT"

# Deterministic backend/IR source fingerprint: sorted, git-tracked, per-file
# digests. A `cat globbed/*.java | md5sum` is NOT usable as a gate -- it shifts
# with glob order and with any temporary file that appears in those directories
# (observed 2026-09-27: a transient file made an identical tree hash
# differently), which is a false "sources changed" on an unchanged tree.
backend_src_md5() {
  git ls-files -- core/src/core/org/jnode/vm/x86/compiler/l2 \
    core/src/core/org/jnode/vm/compiler/ir | sort | while read -r f; do
    printf '%s %s\n' "$f" "$(md5sum "$f" | cut -d" " -f1)"
  done | md5sum | cut -d" " -f1
}
# ANCHOR-L2-170: stamp the artifact identity. A host-phase
# `build.sh -Djnode.compiler=L2 cd-x86-lite` writes an L2-bootimage ISO to THIS
# SAME PATH, and that ISO panics at boot (the deferred AOT defect: null+8 store
# at proid 0), so a later live leg can silently boot the wrong image -- which is
# exactly how a mauve run died on 2026-09-27 after a C1 host gate. regress.sh
# refuses to run ANY live leg unless the ISO size and the backend fingerprint
# still match this stamp.
STAMP="$OX_ISO_OUT.artifact"
{
  echo "iso_bytes=$(stat -c %s "$OX_ISO_OUT")"
  echo "src_md5=$(backend_src_md5)"
  echo "built=$(date -u +%Y%m%dT%H%M%SZ)"
  echo "compiler_flags=$OX_COMPILER_FLAGS"
  echo "conf_dir=$OX_CONF_DIR"
} > "$STAMP"
cat "$STAMP"
