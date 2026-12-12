#!/bin/sh
# Compile the L2 boot/debug helper tools into tools/classes (gitignored).
# Sources are tracked; classes are a local build product. kdb_eip.sh calls
# this automatically when the classes are missing.
set -e
ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
cd "$ROOT"
# Per-machine overrides (JDK, VM, instance): gitignored env.sh.
[ -f "$ROOT/tests/l2oracle/env.sh" ] && . "$ROOT/tests/l2oracle/env.sh"
JAVAC=${JAVAC:-$(command -v javac)}
if [ -d "$ROOT/local/classlib" ]; then
  CLASSLIB=${CLASSLIB:-$ROOT/local/classlib}
else
  CLASSLIB=${CLASSLIB:-$ROOT/all/lib/classlib.jar}
fi
OUT="$ROOT/tests/l2oracle/tools/classes"
mkdir -p "$OUT"
CP="$ROOT/core/build/classes:$ROOT/distr/build/classes:$CLASSLIB"
CP="$CP:$ROOT/core/lib/log4j-1.2.8.jar:$ROOT/core/lib/mmtk/mmtk.jar"
# Rep.java delegates to org.jnode.vm.compiler.ir.L2Dump, which is a TEST class
# (build with `sh build.sh -f core/build-tests.xml compile`).
if [ -d "$ROOT/core/build/testclasses" ]; then
  CP="$CP:$ROOT/core/build/testclasses"
fi
# Host-side vmmagic stubs when the harness has already built them. These MUST
# come last: /tmp/mghost also carries a 208-byte VmType STUB (no methods), and
# putting it first shadows the real class and fails compilation with
# "cannot find symbol getNoDeclaredMethods/getDeclaredMethod/getLoader".
if [ -d /tmp/mghost/classes ]; then
  CP="$CP:/tmp/mghost/classes"
fi
"$JAVAC" -cp "$CP" -d "$OUT" "$ROOT"/tests/l2oracle/tools/*.java
echo "built $(find "$OUT" -name '*.class' | wc -l) classes in $OUT"
