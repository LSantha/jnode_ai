#!/usr/bin/env bash
# Autonomous Mauve runner: boots JNode, runs a class list, collects results.
#
# The guest is driven entirely from the GRUB kernel command line
# (see tests/mauve/menu-mauve-ci.lst):
#
#   cmd=run /mnt/hda0/run.ini > /mnt/hda0/results.txt; sync; halt
#
# Usage:
#   run_mauve.sh [--list fast|slow] [--classes FILE] [--hypervisor vbox|qemu]
#                [--timeout SECS] [--out DIR] [--iso PATH] [--vm-name NAME]
#                QEMU_ACCEL=kvm:tcg may override the default TCG acceleration.
#
# --timeout is a ceiling for a hung guest only: the VM is stopped as soon as
# the guest halts (the 'System has finished' boot-log marker), so a healthy
# fast-list run finishes in ~13-19 minutes whatever the ceiling is.  The
# default is 2x the observed fast-list runtime.
#
# Exit status: 0 = clean, 1 = run/collections failed, 2 = failures/errors present.

set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"

HYPERVISOR="vbox"
LIST="fast"
CLASSES_FILE=""
TIMEOUT=1800
BUILD_DIR="/tmp/jnode-mauve-out"
ISO_SRC="$ROOT/all/build/cdroms/jnode-x86-lite.iso"
VM_NAME="${JNODE_MAUVE_VM_NAME:-JNode-mauve-ci}"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --list)       LIST="$2"; shift 2 ;;
        --classes)    CLASSES_FILE="$2"; shift 2 ;;
        --hypervisor) HYPERVISOR="$2"; shift 2 ;;
        --timeout)    TIMEOUT="$2"; shift 2 ;;
        --out)        BUILD_DIR="$2"; shift 2 ;;
        --iso)        ISO_SRC="$2"; shift 2 ;;
        --vm-name)    VM_NAME="$2"; shift 2 ;;
        -h|--help)    sed -n '1,21p' "$0"; exit 0 ;;
        *) echo "Unknown argument: $1" >&2; exit 2 ;;
    esac
done

[[ -n "$CLASSES_FILE" ]] || CLASSES_FILE="$HERE/$LIST.txt"
if [[ ! -f "$CLASSES_FILE" ]]; then
    echo "ERROR: classes file not found: $CLASSES_FILE" >&2
    exit 2
fi

MENU="$HERE/menu-mauve-ci.lst"
MAKE_FAT="$HERE/make_fat_image.sh"
JUNIT_PY="$HERE/junit_from_results.py"

mkdir -p "$BUILD_DIR"
ISO_CI="$BUILD_DIR/jnode-mauve-ci.iso"
FAT_IMG="$BUILD_DIR/fat_ci.img"
BOOT_LOG="$BUILD_DIR/boot.log"
CONSOLE_LOG="$BUILD_DIR/console.log"
RESULTS_FILE="$BUILD_DIR/results.txt"
JUNIT_XML="$BUILD_DIR/TEST-mauve.xml"
SUMMARY="$BUILD_DIR/summary.txt"

echo "=== Mauve Autonomous Runner ==="
echo "Hypervisor: $HYPERVISOR"
echo "Classes:    $CLASSES_FILE ($(grep -c . "$CLASSES_FILE" || true) classes)"
echo "Timeout:    ${TIMEOUT}s"
echo "Output:     $BUILD_DIR"
echo ""

cleanup() {
    if [[ "$HYPERVISOR" == "vbox" ]]; then
        VBoxManage controlvm "$VM_NAME" poweroff 2>/dev/null || true
    elif [[ "$HYPERVISOR" == "qemu" && -n "${qemu_pid:-}" ]]; then
        kill "$qemu_pid" 2>/dev/null || true
    fi
}
trap cleanup EXIT

# --- Step 1: base ISO + our GRUB menu ---
echo "Building CI ISO..."
if [[ ! -f "$ISO_SRC" ]]; then
    echo "ERROR: base ISO not found: $ISO_SRC" >&2
    echo "Build it first: sh build.sh cd-x86-lite" >&2
    exit 1
fi
EXTRACT="$BUILD_DIR/extract"
rm -rf "$EXTRACT"
mkdir -p "$EXTRACT"
xorriso -osirrox on -indev "$ISO_SRC" -extract / "$EXTRACT" 2>&1 | tail -1
chmod -R u+w "$EXTRACT"
cp "$MENU" "$EXTRACT/boot/grub/menu.lst"
xorriso -as mkisofs -o "$ISO_CI" \
    -b boot/grub/eltorito.s2 -no-emul-boot -boot-load-size 4 -boot-info-table \
    "$EXTRACT" 2>&1 | tail -1
echo "ISO: $ISO_CI"

# --- Step 2: FAT image with run.ini ---
echo "Building FAT image..."
bash "$MAKE_FAT" "$CLASSES_FILE" "$FAT_IMG" JNODE_MAUVE 2>&1 | tail -3

# --- Step 3: boot the VM ---
echo "Booting $HYPERVISOR..."
if [[ "$HYPERVISOR" == "vbox" ]]; then
    VDI="$BUILD_DIR/fat_ci.vdi"
    # A recreated VDI carries a fresh UUID, but VirtualBox's media registry
    # may still hold this path under the old one; the later storageattach or
    # startvm then fails with "UUID ... does not match the value stored in
    # the media registry". Measured 2026-12-27: two shard re-runs burned
    # their whole 30-minute timeout and reported verdict=MISSING because
    # every VBoxManage error in this block was silenced. Drop the stale
    # registration and let the must-succeed steps fail loudly -- a VM that
    # never starts must not look like a guest without results.
    VBoxManage closemedium disk "$VDI" 2>/dev/null || true
    qemu-img convert -f raw -O vdi "$FAT_IMG" "$VDI"

    VBoxManage unregistervm "$VM_NAME" --delete 2>/dev/null || true
    VBoxManage createvm --name "$VM_NAME" --ostype "Other" --register
    VBoxManage modifyvm "$VM_NAME" \
        --memory 2048 --acpi on --ioapic on \
        --boot1 dvd --boot2 disk --boot3 none --boot4 none \
        --uart1 0x3F8 4 --uartmode1 file "$BOOT_LOG" \
        --uart2 0x2F8 3 --uartmode2 file "$CONSOLE_LOG"
    VBoxManage storagectl "$VM_NAME" --name "IDE" --add ide --controller PIIX4
    VBoxManage storageattach "$VM_NAME" --storagectl "IDE" --port 0 --device 1 \
        --type dvddrive --medium "$ISO_CI"
    VBoxManage storageattach "$VM_NAME" --storagectl "IDE" --port 0 --device 0 \
        --type hdd --medium "$VDI"

    : > "$BOOT_LOG"
    : > "$CONSOLE_LOG"
    VBoxManage startvm "$VM_NAME" --type headless

    echo "Waiting for VM to power off (timeout: ${TIMEOUT}s)..."
    WAITED=0
    while (( WAITED < TIMEOUT )); do
        STATE=$(VBoxManage showvminfo "$VM_NAME" --machinereadable 2>/dev/null | grep "^VMState=" | cut -d'"' -f2 || true)
        if [[ "$STATE" != "running" ]]; then
            echo "VM powered off after ${WAITED}s (state: $STATE)"
            break
        fi
        if grep -q "System has finished" "$BOOT_LOG" 2>/dev/null; then
            echo "Guest halted after ${WAITED}s, powering off..."
            sleep 2
            VBoxManage controlvm "$VM_NAME" poweroff 2>/dev/null || true
            sleep 3
            break
        fi
        sleep 5
        WAITED=$((WAITED + 5))
        if (( WAITED % 30 == 0 )); then
            echo "  still running... ${WAITED}s"
        fi
    done
    if (( WAITED >= TIMEOUT )); then
        echo "TIMEOUT: VM still running after ${TIMEOUT}s"
        VBoxManage controlvm "$VM_NAME" poweroff 2>/dev/null || true
    fi

elif [[ "$HYPERVISOR" == "qemu" ]]; then
    : > "$BOOT_LOG"
    : > "$CONSOLE_LOG"
    # Wait for the guest to halt instead of burning the whole timeout: JNode's
    # halt does not power off QEMU, so a foreground run sits idle until
    # `timeout` kills it (observed on the fast list: the guest halts ~9 min
    # after boot, but the 14000s ceiling then idled the job for ~3h45m).
    # Run QEMU in the background and poll the boot log for the halt marker.
    # The timeout is now only a ceiling for a hung guest: it fails fast, and
    # the already-flushed results are still collected from the FAT either way.
    qemu-system-x86_64 -machine "accel=${QEMU_ACCEL:-tcg}" -m 2048 \
        -cdrom "$ISO_CI" \
        -drive "file=$FAT_IMG,if=ide,index=0,format=raw" \
        -boot order=d \
        -serial "file:$BOOT_LOG" \
        -serial "file:$CONSOLE_LOG" \
        -display none >/dev/null 2>&1 &
    qemu_pid=$!
    poll_start=$SECONDS
    echo "Booting qemu (pid $qemu_pid); waiting up to ${TIMEOUT}s for the guest to halt..."
    # Stop waiting on the halt marker or on QEMU exiting early (crash/reboot).
    # Heartbeat every 60s: the stall watchdog cancels jobs whose log has been
    # quiet for 25 minutes, which a slow-list run easily exceeds.
    halted=0
    waited=0
    while (( waited < TIMEOUT )); do
        if grep -q "System has finished" "$BOOT_LOG" || ! kill -0 "$qemu_pid" 2>/dev/null; then
            halted=1
            break
        fi
        sleep 2
        waited=$(( waited + 2 ))
        if (( waited % 60 == 0 )); then
            echo "  still running... ${waited}s"
        fi
    done
    if (( halted )); then
        sleep 2  # let the final serial writes drain
        if grep -q "System has finished" "$BOOT_LOG"; then
            echo "Guest halted after $(( SECONDS - poll_start ))s"
        else
            echo "QEMU exited before the guest halted ($(( SECONDS - poll_start ))s)"
        fi
    else
        echo "TIMEOUT: guest did not halt within ${TIMEOUT}s"
    fi
    kill "$qemu_pid" 2>/dev/null || true
    wait "$qemu_pid" 2>/dev/null || true
    echo "QEMU stopped"
else
    echo "ERROR: unknown hypervisor: $HYPERVISOR" >&2
    exit 2
fi

# --- Step 4: collect results.txt ---
echo ""
echo "=== Parsing results ==="
EARLYMOUNT_OK=0
if grep -qi "mounted JFAT.*on /mnt/hda0" "$BOOT_LOG" 2>/dev/null; then
    EARLYMOUNT_OK=1
    echo "earlymount: OK (JFAT mounted on /mnt/hda0)"
else
    echo "earlymount: FAILED (no mount message in boot log)"
fi

if [[ "$HYPERVISOR" == "vbox" ]]; then
    qemu-img convert -f vdi -O raw "$VDI" "$BUILD_DIR/fat_modified.img" 2>/dev/null || true
    mtype -i "$BUILD_DIR/fat_modified.img@@1M" ::/results.txt > "$RESULTS_FILE" 2>/dev/null || true
else
    mtype -i "$FAT_IMG@@1M" ::/results.txt > "$RESULTS_FILE" 2>/dev/null || true
fi

if [[ -s "$RESULTS_FILE" ]]; then
    echo "results.txt: $(wc -l < "$RESULTS_FILE") lines"
else
    echo "results.txt: NOT FOUND or empty"
fi

HAS_START=0
HAS_END=0
grep -q "CI-MAUVE-START" "$RESULTS_FILE" 2>/dev/null && HAS_START=1
grep -q "CI-MAUVE-END" "$RESULTS_FILE" 2>/dev/null && HAS_END=1
CLASSES_RESULT=$(grep -c "Tests passed:" "$RESULTS_FILE" 2>/dev/null || true)
FAIL_LINES=$(grep -c "FAIL:" "$RESULTS_FILE" 2>/dev/null || true)
echo "CI-MAUVE-START: $HAS_START"
echo "CI-MAUVE-END:   $HAS_END"
echo "Classes w/ result: $CLASSES_RESULT"
echo "Failure lines:     $FAIL_LINES"

# --- Step 5: JUnit XML + summary ---
echo "Generating JUnit XML..."
JUNIT_COUNTS=$(python3 "$JUNIT_PY" "$RESULTS_FILE" "$CLASSES_FILE" "$JUNIT_XML")
echo "$JUNIT_COUNTS" | grep -v '^SUMMARY'
JUNIT_SUMMARY=$(echo "$JUNIT_COUNTS" | grep '^SUMMARY' || true)
TC=$(echo "$JUNIT_SUMMARY" | awk '{print $2}')
TF=$(echo "$JUNIT_SUMMARY" | awk '{print $3}')
TE=$(echo "$JUNIT_SUMMARY" | awk '{print $4}')

cat > "$SUMMARY" << EOF
Mauve Summary
=============
Hypervisor:     $HYPERVISOR
Classes:        $(grep -c . "$CLASSES_FILE" || true)
Earlymount:     $([ "$EARLYMOUNT_OK" = 1 ] && echo "OK" || echo "FAILED")
CI-MAUVE-START: $([ "$HAS_START" = 1 ] && echo "OK" || echo "MISSING")
CI-MAUVE-END:   $([ "$HAS_END" = 1 ] && echo "OK" || echo "MISSING")
Testcases:      ${TC:-0}
Failures:       ${TF:-0}
Errors:         ${TE:-0}
EOF

echo ""
echo "=== Summary ==="
cat "$SUMMARY"
echo ""
echo "JUnit XML:  $JUNIT_XML"
echo "Boot log:   $BOOT_LOG"
echo "Console:    $CONSOLE_LOG"
echo ""

if (( ${TF:-0} > 0 || ${TE:-0} > 0 )); then
    exit 2
fi
exit 0
