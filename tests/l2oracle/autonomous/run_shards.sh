#!/usr/bin/env bash
# Run bounded autonomous L2/L2 shards. Each shard gets a fresh VM and verdict;
# a failure in one area cannot hide the remaining testlets or exhaust the heap.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
LIST_NAME=""
CLASSES_FILE=""
ISO=""
OUT=""
HYPERVISOR="vbox"
TIMEOUT=1800
SHARD_SIZE=50
VM_PREFIX="JNode-l2-shard"
COMPARE_ONLY=0
ALLOW_UNATTESTED=0

usage() {
  cat <<'EOF'
Usage: run_shards.sh --list legacy|pr|full|--classes FILE --iso ISO --out DIR
                     [--shard-size N] [--hypervisor vbox|qemu] [--timeout SECS]
                     [--vm-prefix NAME] [--compare-only] [--allow-unattested]

Every shard runs independently and is compared. All shards are attempted even
when earlier ones fail. Existing regress.sh validation is unaffected.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --list)       LIST_NAME="$2"; shift 2 ;;
    --classes)    CLASSES_FILE="$2"; shift 2 ;;
    --iso)        ISO="$2"; shift 2 ;;
    --out)        OUT="$2"; shift 2 ;;
    --hypervisor) HYPERVISOR="$2"; shift 2 ;;
    --timeout)    TIMEOUT="$2"; shift 2 ;;
    --shard-size) SHARD_SIZE="$2"; shift 2 ;;
    --vm-prefix)  VM_PREFIX="$2"; shift 2 ;;
    --compare-only) COMPARE_ONLY=1; shift ;;
    --allow-unattested) ALLOW_UNATTESTED=1; shift ;;
    -h|--help)    usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

if [[ -n "$LIST_NAME" && -n "$CLASSES_FILE" ]]; then
  echo "use either --list or --classes, not both" >&2; exit 2
fi
if [[ -n "$LIST_NAME" ]]; then
  case "$LIST_NAME" in
    legacy|pr|full)
      python3 "$HERE/tools/gen_lists.py" --check || exit 2
      CLASSES_FILE="$HERE/lists/$LIST_NAME.txt"
      BASELINE="$HERE/baselines/legacy-expected.tsv"
      ;;
    *) echo "unknown list: $LIST_NAME" >&2; exit 2 ;;
  esac
else
  BASELINE=${BASELINE:-}
fi
[[ -n "$CLASSES_FILE" && -f "$CLASSES_FILE" ]] || {
  echo "classes file not found: $CLASSES_FILE" >&2; exit 2; }
[[ -n "$ISO" && -f "$ISO" ]] || { echo "ISO not found: $ISO" >&2; exit 2; }
[[ -n "$OUT" ]] || { echo "--out is required" >&2; exit 2; }
[[ "$SHARD_SIZE" =~ ^[1-9][0-9]*$ ]] || { echo "invalid shard size" >&2; exit 2; }
if [[ -n "${BASELINE:-}" && ! -f "$BASELINE" ]]; then
  echo "baseline not found: $BASELINE" >&2; exit 2
fi

mkdir -p "$OUT"
rm -f "$OUT/summary.json" "$OUT/summary.txt"
python3 "$HERE/tools/shard_list.py" --classes "$CLASSES_FILE" \
  --out "$OUT/work" --size "$SHARD_SIZE" || exit 2

COUNT=$(cat "$OUT/work/count.txt")
RUN_ARGS=(--iso "$ISO" --hypervisor "$HYPERVISOR" --timeout "$TIMEOUT"
  --allow-baseline-subset)
if [[ "$COMPARE_ONLY" -eq 1 ]]; then
  RUN_ARGS+=(--compare-only)
fi
if [[ "$ALLOW_UNATTESTED" -eq 1 ]]; then
  RUN_ARGS+=(--allow-unattested)
fi
if [[ -n "${BASELINE:-}" ]]; then
  RUN_ARGS+=(--baseline "$BASELINE")
fi

OVERALL=0
for ((i = 0; i < COUNT; i++)); do
  CLASSES=$(printf '%s/classes-%03d.txt' "$OUT/work" "$i")
  SHARD_OUT=$(printf '%s/shard-%03d' "$OUT" "$i")
  "$HERE/run_suite.sh" --classes "$CLASSES" --out "$SHARD_OUT" \
    --vm-name "$VM_PREFIX-$i-$$" "${RUN_ARGS[@]}"
  RC=$?
  if [[ "$RC" -ne 0 ]]; then
    OVERALL=1
  fi
done
python3 "$HERE/tools/summarize_shards.py" "$OUT"
SUMMARY_RC=$?
if [[ "$SUMMARY_RC" -ne 0 ]]; then
  OVERALL=1
fi
exit "$OVERALL"
