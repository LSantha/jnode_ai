#!/bin/bash
# indy probe runner for a booted JNode VM.
#
# Builds the probe classes, (re)boots the VM if the shell is not reachable,
# uploads the classes over the serial console (base64, no network needed), runs
# each probe, and reports per-probe PASS/FAIL. See AGENTS.md (this directory)
# for what each probe covers and the current, known-broken status of the
# invokedynamic implementation.
#
# Usage:
#   tests/indy/run.sh             # reuse running VM if the shell answers, else boot it
#   tests/indy/run.sh --fresh     # power off the VM and boot the ISO from scratch
#   tests/indy/run.sh --no-reboot # never touch VM power state; fail if shell is down
#
# Environment overrides:
#   VM_NAME        VirtualBox VM name        (default: JNode7-validate)
#   ISO            ISO to boot               (default: <repo>/all/build/cdroms/jnode-x86-lite.iso)
#   SERIAL_INSTANCE  serial mux instance id  (default: inv1)
#   PYTHON         python for serial_cmd.py  (default: python3)
#
set -uo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

VM_NAME="${VM_NAME:-JNode7-validate}"
ISO="${ISO:-$REPO_ROOT/all/build/cdroms/jnode-x86-lite.iso}"
INSTANCE="${SERIAL_INSTANCE:-inv1}"
PYTHON="${PYTHON:-python3}"
SERIAL="$REPO_ROOT/.opencode/skills/jnode-serial/scripts/serial_cmd.py"
HERE="$REPO_ROOT/tests/indy"
BUILD="$HERE/build"
GDIR="/jnode/indy"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUTDIR="$HERE/results/$STAMP"
mkdir -p "$BUILD" "$OUTDIR"

MODE=auto
case "${1:-}" in
  --fresh)    MODE=fresh ;;
  --no-reboot) MODE=noboot ;;
  "") ;;
  *) echo "unknown option: $1" >&2; exit 2 ;;
esac

serial() { # serial <wait-seconds> <command>
    "$PYTHON" "$SERIAL" --instance "$INSTANCE" --wait "${1:-30}" "$2"
}

shell_alive() {
    serial 20 "date" | grep -q "batch OK"
}

boot_vm() {
    local i
    echo ">> rebooting $VM_NAME from $ISO"
    VBoxManage controlvm "$VM_NAME" poweroff 2>/dev/null || true
    sleep 2
    VBoxManage startvm "$VM_NAME" --type headless >/dev/null
    sleep 8
    for sc in 39 B9 50 D0 50 D0 50 D0 1C 9C; do
        VBoxManage controlvm "$VM_NAME" keyboardputscancode "$sc"
        sleep 1
    done
    for i in $(seq 1 24); do
        if shell_alive; then echo ">> shell is up"; return 0; fi
        sleep 5
    done
    echo "ERROR: VM shell did not come up" >&2
    return 1
}

build_probes() {
    echo ">> building probes"
    javac -source 8 -target 8 -nowarn -d "$BUILD" "$HERE"/probes/*.java
}

upload_class() { # upload_class <classfile-basename>
    local f="$1" g b64 want got
    # the guest shell treats '$' as a variable reference; escape it
    g="${f//\$/\\$}"
    b64=$(base64 -w0 "$BUILD/$f")
    serial 15 "echo $b64 > /jnode/indy/$g.b64" >/dev/null
    serial 15 "base64 -d /jnode/indy/$g.b64 > /jnode/indy/$g" >/dev/null
    want=$(md5sum "$BUILD/$f" | cut -d' ' -f1)
    got=$(serial 15 "md5sum /jnode/indy/$g" | grep -oE '[0-9a-f]{32}' | head -1)
    [ "$want" = "$got" ]
}

upload_all() {
    echo ">> uploading probe classes to $GDIR"
    serial 15 "mkdir $GDIR" >/dev/null 2>&1 || true
    local f
    local files
    files=$(cd "$BUILD" && ls *.class)
    for f in $files; do
        if ! upload_class "$f"; then
            echo "!! upload/md5 failed for $f (retry)"
            if ! upload_class "$f"; then
                echo "FATAL: could not upload $f" >&2
                exit 3
            fi
        fi
    done
}

# probe name -> main class, space separated expected markers in output
PROBES=(
    "HandleProbe|HandleProbe|PROBE-START|FOO=42|PLUS=42|GREET=hello openjdk/7|BANNER=stage-9|SITE=42|DONE"
    "MetaProbe|MetaProbe|METAFAC=42"
    "MetaProbe2|MetaProbe2|METAFAC=42"
    "MetaProbe3|MetaProbe3|METAFAC=42|METAFAC-BRIDGE=|PROBE-OK"
    "IndyProbe2|IndyProbe2|INDY-START|INDY-1=42|INDY-2=42|INDY-3=42|INDY-4=42|INDY-5=42|INDY-6=42|INDY-7=5150|INDY-DONE"
    "IndyVoidProbe|IndyVoidProbe|VOID-START|VOID-RESULT=42|VOID-DONE"
    "LambdaStress|LambdaStress|STRESS-START|SORT=1,2,3,5,7,8,9|swaps=10|RSORT=9,8,7,5,3,2,1|CAUGHT=boom-42|STRESS-DONE"
    "GenericProbe|GenericProbe|GEN-START|GEN-1=hi!|GEN-2=42|GEN-DONE"
    "DefaultProbe|DefaultProbe|DEF-METHOD=override:ann|DEF-STATIC=greeter|DEF-SUPER=hi:bob!|DEF-DIAMOND=A+C|DEF-PURE=hi:pure|DEF-DONE"
    "PolyProbe|PolyProbe|POLY-EXACT-INT=42|POLY-EXACT-NONE=42|POLY-EXACT-MIX=stage-9|POLY-LOOSE=20|POLY-DONE"
    "ClinitProbe|ClinitProbe|CLINIT-START|CLINIT-FIRST=EIIE:|CLINIT-SECOND=NCDFE|CLINIT-DONE"
    "Java8Probe|Java8Probe|J8-START|J8-FUNC=4/JNO|J8-COMPOSE=N=4/true|J8-OPT=2/none/true|J8-B64=am5vZGU=/jnode|J8-DONE"
    "ReflectionProbe|ReflectionProbe|EXEC=true/1|PARAM=false/java.lang.String|DEFAULT=true|ANNOT=method|TYPEANN=java.lang.String|SUPER=true|INTER=0|REFLECT-DONE"
    "SerProbe|SerProbe|SER=42|SER-DONE"
    "IoProbe|IoProbe|LINES=3|CHARSET=hello/5|BB=1020304/BIG_ENDIAN|BAOS=x/1|UIO=x|CHARS=3|IO-DONE"
    "ConcurrentProbe|ConcurrentProbe|CF=abc|CF-EX=42|CF-ALL=ok|ADDER=6|ACC=15|CHM=3|DEQUE=2|STAMP=true|ATOMIC=2|CONC-DONE"
    "TimeProbe|TimeProbe|DATE=2026-12-23|DATETIME=2026-12-23T18:45:30|ZONED=2026-12-23T18:45:30Z|FORMAT=2026-12-23 18:45|PARSE=2024-02-29|DURATION=90|DAYS=356|TZ=true|LOCALE=hu_HU|TIME-DONE"
    "ManagementProbe|ManagementProbe|OS=true|RT=true|MEM=true|MBS=true|XML=root/1|XSLT=true|MGMT-DONE"
    "SecurityProbe|SecurityProbe|SHA=ba7816bf|RNG=8|EC=true|CIPHER=jnode|KEYSTORE=true|TLS=TLSv1.2|SEC-DONE"
    "StreamProbe|StreamProbe|STREAM-START|STREAM-SORTED=[a, b, c]|STREAM-SUM=220|STREAM-COUNT=3|STREAM-FIND=c|STREAM-JOIN=b,a,c|STREAM-PART={false=[1, 3, 5], true=[2, 4, 6]}|ARRAYS-SORT=[1, 3, 5]|ARRAYS-PSORT=[1, 3, 4, 5]|STRING-JOIN=a-b-c|STREAM-DONE"
)

declare -a RESULTS=()

run_probe() { # run_probe <name> <mainclass> <markers...>
    local name="$1"; shift
    local cls="$1"; shift
    local out
    out="$(serial 120 "cd $GDIR" >/dev/null 2>&1; serial 120 "java $cls" 2>&1)"
    printf '%s\n' "$out" > "$OUTDIR/$name.log"
    if ! printf '%s' "$out" | grep -q "batch OK"; then
        RESULTS+=("$name FAIL(hang/VM-dead)")
        return 2
    fi
    local missing=()
    local m
    for m in "$@"; do
        printf '%s' "$out" | grep -qF "$m" || missing+=("$m")
    done
    if [ ${#missing[@]} -eq 0 ]; then
        RESULTS+=("$name PASS")
        return 0
    else
        RESULTS+=("$name FAIL(missing: ${missing[*]})")
        return 1
    fi
}

echo "== indy probe suite (results: $OUTDIR)"
echo "== ISO: $ISO"
[ -f "$ISO" ] || { echo "ISO not found: $ISO" >&2; exit 2; }

build_probes

if [ "$MODE" = fresh ] || ! shell_alive; then
    if [ "$MODE" = noboot ]; then
        echo "ERROR: shell not answering and --no-reboot was given" >&2
        exit 2
    fi
    boot_vm
fi

upload_all

probe_index=0
for entry in "${PROBES[@]}"; do
    probe_index=$((probe_index + 1))
    IFS='|' read -r name cls markers <<< "$entry"
    IFS='|' read -ra marker_list <<< "$markers"
    run_probe "$name" "$cls" "${marker_list[@]}"
    rc=$?
    if [ $rc -eq 2 ]; then
        echo "!! $name: VM appears wedged; rebooting and continuing with remaining probes"
        boot_vm || { echo "FATAL: VM did not come back" >&2; exit 3; }
        upload_all || exit 3
    fi
done

echo
echo "==== results ===="
fail=0
for r in "${RESULTS[@]}"; do
    echo "  $r"
    case "$r" in *FAIL*) fail=$((fail+1));; esac
done
echo "results written to $OUTDIR"
[ "$fail" -eq 0 ]
