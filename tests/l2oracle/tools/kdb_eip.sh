#!/bin/sh
# kdb_eip.sh - layer-2 boot-crash attribution helper (GH #652, Proposal B stopgap).
# Usage: tests/l2oracle/tools/kdb_eip.sh <kdb-log> <class> <method> [sigfilter]
#   <kdb-log> : KDB panic log with EIP/STACK/CODE lines (UART1 file mode)
#   <class>   : binary class name to regenerate, e.g. org.jnode.vm.scheduler.MonitorManager
#   <method>  : method name, e.g. monitorEnter
#   [sigfilter]: optional BinDump signature substring filter
# Parses EIP + fault bytes from the log, regenerates boot-image-identical L2
# codegen (BinDump --resolve), and prints the best-matching disasm window.
# A match ATTRIBUTES the crash to that method/offset; no match means "try the
# next candidate" (short byte patterns repeat across methods - see GH #652).
set -e
ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
cd "$ROOT"

# Per-machine overrides (JDK, VM, instance): gitignored env.sh.
[ -f "$ROOT/tests/l2oracle/env.sh" ] && . "$ROOT/tests/l2oracle/env.sh"
# Unpacked classlib dir when present, else the tracked packed jar.
if [ -d "$ROOT/local/classlib" ]; then
  CLASSLIB=${CLASSLIB:-$ROOT/local/classlib}
else
  CLASSLIB=${CLASSLIB:-$ROOT/all/lib/classlib.jar}
fi
LOG="$1"; CLS="$2"; MTH="$3"; SIG="${4:-}"
if [ -z "$LOG" ] || [ -z "$CLS" ] || [ -z "$MTH" ]; then
  echo "usage: tests/l2oracle/tools/kdb_eip.sh <kdb-log> <class> <method> [sigfilter]"; exit 2
fi
EIP=$(grep -m1 -oE "EIP  *: *[0-9A-Fa-f]+" "$LOG" | grep -oE "[0-9A-Fa-f]+$" | tr 'a-f' 'A-F')
[ -z "$EIP" ] && { echo "no EIP line in $LOG"; exit 2; }
echo "== crash summary =="
grep -m1 -E "int  *:|Real panic" "$LOG" | cut -c1-100
grep -m1 -E "EIP  *:" "$LOG" | cut -c1-100
# fault bytes: CODE line whose address equals EIP (strip address + spaces)
BYTES=$(grep -m1 -E "CODE\(${EIP} *\):" "$LOG" | sed -E "s/.*\): *//" | tr -d ' \r' | cut -c1-32)
echo "EIP=$EIP faultbytes=$BYTES"
[ -z "$BYTES" ] && { echo "no CODE() line for EIP $EIP"; exit 2; }
echo "== regenerating $CLS.$MTH (BinDump --resolve) =="
HJ=${HJ:-$(command -v java)}
# Build the helper classes on demand (sources are tracked, classes are not).
[ -f "$ROOT/tests/l2oracle/tools/classes/BinDump.class" ] || \
  bash "$ROOT/tests/l2oracle/tools/build.sh"
CP="$ROOT/tests/l2oracle/tools/classes:$ROOT/core/build/classes:$CLASSLIB:$ROOT/core/lib/log4j-1.2.8.jar"
mkdir -p /tmp/oracle
if [ -n "$SIG" ]; then
  "$HJ" -Djnode.root="$ROOT" -cp "$CP" \
    BinDump "$CLS" "$MTH" /tmp/oracle/eip.asm resolve "$SIG" 2>/tmp/oracle/eip.err || true
else
  "$HJ" -Djnode.root="$ROOT" -cp "$CP" \
    BinDump "$CLS" "$MTH" /tmp/oracle/eip.asm resolve 2>/tmp/oracle/eip.err || true
fi
if [ ! -s /tmp/oracle/eip.asm ]; then
  echo "BinDump produced no output (method not found?); stderr:"; head -5 /tmp/oracle/eip.err; exit 2
fi
echo "== best match for $BYTES =="
FAULT="$BYTES" BIN=/tmp/oracle/eip.asm python3 - <<'EOF'
import os
fault = bytes.fromhex(os.environ["FAULT"])
blob = open(os.environ["BIN"], "rb").read()
print("blob %d bytes (BinDump emits raw machine code + small header)" % len(blob))
# specificity: need >= 4 fault bytes; CODE() lines give 16
if len(fault) < 4:
    print("fault run too short (%d bytes), refusing to match" % len(fault))
    raise SystemExit(0)
hits, start, key = [], 0, bytes(fault[:16])
while True:
    i = blob.find(key, start)
    if i < 0:
        break
    hits.append(i)
    start = i + 1
if not hits:
    print("no match for %s; try another method/sigfilter" % key.hex().upper())
else:
    print("%d hit(s) at file offsets %s (first shown, 48B window):"
          % (len(hits), ["0x%X" % h for h in hits[:8]]))
    i = hits[0]
    lo, hi = max(0, i - 16), min(len(blob), i + 32)
    w = blob[lo:hi]
    for j in range(0, len(w), 16):
        chunk = w[j:j+16]
        arrow = " <== hit" if lo + j <= i < lo + j + 16 else ""
        print("0x%08X  %-47s%s" % (lo + j,
              " ".join("%02X" % b for b in chunk), arrow))
EOF
