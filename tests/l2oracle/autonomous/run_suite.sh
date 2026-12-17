#!/usr/bin/env bash
# Experimental additive L2/L2 autonomous validation. The legacy regress.sh
# path is unchanged; this wrapper reuses tests/mauve's FAT/JUnit runner.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
RUN_MAUVE="$ROOT/tests/mauve/run_mauve.sh"
COMPARE="$HERE/tools/compare_results.py"
MANIFEST="$HERE/tools/manifest.py"

LIST_NAME=""
CLASSES_FILE=""
ISO=""
OUT=""
HYPERVISOR="vbox"
TIMEOUT=1800
VM_NAME=""
BASELINE=""
COMPARE_ONLY=0
ALLOW_UNATTESTED=0
ALLOW_BASELINE_SUBSET=0

usage() {
  cat <<'EOF'
Usage: run_suite.sh --list legacy|pr|full|--classes FILE --iso ISO --out DIR
                    [--hypervisor vbox|qemu] [--timeout SECS] [--vm-name NAME]
                    [--baseline FILE] [--compare-only] [--allow-unattested]
                    [--allow-baseline-subset]

The ISO's .artifact sidecar must name both jnode.compiler=L2 and
jnode.jit.compiler=L2. --allow-unattested is for execution-model probes only,
not for acceptance evidence. Existing regress.sh validation is unaffected.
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
    --vm-name)    VM_NAME="$2"; shift 2 ;;
    --baseline)   BASELINE="$2"; shift 2 ;;
    --compare-only) COMPARE_ONLY=1; shift ;;
    --allow-baseline-subset) ALLOW_BASELINE_SUBSET=1; shift ;;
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
      BASELINE=${BASELINE:-$HERE/baselines/legacy-expected.tsv}
      ;;
    *) echo "unknown list: $LIST_NAME" >&2; exit 2 ;;
  esac
fi
[[ -n "$CLASSES_FILE" && -f "$CLASSES_FILE" ]] || {
  echo "classes file not found: $CLASSES_FILE" >&2; exit 2; }
[[ -n "$ISO" && -f "$ISO" ]] || { echo "ISO not found: $ISO" >&2; exit 2; }
[[ -n "$OUT" ]] || { echo "--out is required" >&2; exit 2; }
[[ "$HYPERVISOR" == vbox || "$HYPERVISOR" == qemu ]] || {
  echo "unknown hypervisor: $HYPERVISOR" >&2; exit 2; }
if [[ -n "$BASELINE" && ! -f "$BASELINE" ]]; then
  echo "baseline not found: $BASELINE" >&2; exit 2
fi

if [[ "$ALLOW_UNATTESTED" -eq 0 ]]; then
  FLAGS=$(sed -n 's/^compiler_flags=//p' "$ISO.artifact" 2>/dev/null || true)
  if [[ "$FLAGS" != *"-Djnode.compiler=L2"* || "$FLAGS" != *"-Djnode.jit.compiler=L2"* ]]; then
    echo "ISO is not attested pure L2/L2 (missing or wrong $ISO.artifact compiler_flags)" >&2
    exit 2
  fi
fi

BASELINE_ARGS=()
if [[ -n "$BASELINE" ]]; then
  BASELINE_ARGS=(--baseline "$BASELINE")
fi
COMPARE_SUBSET_ARGS=()
if [[ "$ALLOW_BASELINE_SUBSET" -eq 1 ]]; then
  COMPARE_SUBSET_ARGS=(--allow-baseline-subset)
fi
mkdir -p "$OUT"
if [[ "$COMPARE_ONLY" -eq 0 ]]; then
  rm -f "$OUT/results.txt"
fi
rm -f "$OUT/verdict.json" "$OUT/verdict.txt" "$OUT/manifest.json"
VM_NAME=${VM_NAME:-JNode-l2-${LIST_NAME:-custom}-$$}
RUNNER_RC=0
if [[ "$COMPARE_ONLY" -eq 0 ]]; then
  bash "$RUN_MAUVE" --classes "$CLASSES_FILE" --hypervisor "$HYPERVISOR" \
    --timeout "$TIMEOUT" --iso "$ISO" --out "$OUT" --vm-name "$VM_NAME"
  RUNNER_RC=$?
fi

COMPARE_RC=2
if [[ -f "$OUT/results.txt" ]]; then
  python3 "$COMPARE" --classes "$CLASSES_FILE" --results "$OUT/results.txt" \
    "${BASELINE_ARGS[@]}" "${COMPARE_SUBSET_ARGS[@]}" \
    --json "$OUT/verdict.json" --text "$OUT/verdict.txt"
  COMPARE_RC=$?
else
  echo "no results.txt produced" >&2
fi
python3 "$MANIFEST" --iso "$ISO" --classes "$CLASSES_FILE" \
  "${BASELINE_ARGS[@]}" --verdict "$OUT/verdict.json" \
  --output "$OUT/manifest.json" --hypervisor "$HYPERVISOR" \
  --runner-rc "$RUNNER_RC" --compare-rc "$COMPARE_RC"
MANIFEST_RC=$?
[[ "$MANIFEST_RC" -eq 0 ]] || exit "$MANIFEST_RC"
[[ "$RUNNER_RC" -ne 1 ]] || exit 1
[[ "$COMPARE_RC" -eq 0 ]] || exit "$COMPARE_RC"
# run_mauve.sh exits 2 for raw failures. Those are accepted only when the
# independent comparator proved every failure was expected.
exit 0
