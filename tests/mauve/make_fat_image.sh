#!/usr/bin/env bash
# Build a FAT32 disk image carrying a Mauve `run.ini` script.
#
# The image has a DOS partition table so JNode's IDE driver sees `hda0`, and
# the earlymount plugin mounts it at /mnt/hda0 during boot.  The host-side
# helper `run_mauve.sh` boots the VM with this image attached and reads the
# `results.txt` the guest writes back.
#
# The generated run.ini is just a list of `mauve-plugin -c -q <class>` lines
# (quiet mode: only failures/errors and the per-class "Tests passed" tally are
# printed).  It deliberately ends WITHOUT `halt`: the halt (and `sync`) is
# issued from the kernel command line after the redirected run completes, so
# `results.txt` is flushed while the IDE bus is still alive.
#
# Usage:
#   make_fat_image.sh <classes_file> <output_image> [label]
#
# Example:
#   make_fat_image.sh tests/mauve/fast.txt /tmp/fat_fast.img JNODE_SMOKE

set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"

CLASSES_FILE="${1:?usage: make_fat_image.sh <classes_file> <output_image> [label]}"
OUTPUT="${2:?usage: make_fat_image.sh <classes_file> <output_image> [label]}"
LABEL="${3:-JNODE_MAUVE}"

# Standalone redirecting driver (tracked in the repo); copied verbatim to the FAT.
AUTORUN_INI="$HERE/autorun.ini"
if [[ ! -f "$AUTORUN_INI" ]]; then
    echo "ERROR: autorun.ini not found at $AUTORUN_INI" >&2
    exit 1
fi

# 64 MB is ample: run.ini is ~55 bytes/class and results.txt is dominated by
# per-class tallies plus any failure lines.
SIZE_MB=64

if [[ ! -f "$CLASSES_FILE" ]]; then
    echo "ERROR: classes file not found: $CLASSES_FILE" >&2
    exit 1
fi

CLASS_COUNT=$(grep -c . "$CLASSES_FILE" || true)
echo "Building FAT image: $OUTPUT ($CLASS_COUNT classes, ${SIZE_MB}MB)"

dd if=/dev/zero of="$OUTPUT" bs=1M count="$SIZE_MB" 2>/dev/null

# DOS partition table, one FAT32 (type 0x0c) partition starting at 1MB.
sfdisk "$OUTPUT" 2>/dev/null <<EOF
label: dos
start=2048, type=c
EOF

# Format the partition as FAT32 (extract, format, copy back).
PART_IMG=$(mktemp)
trap 'rm -f "$PART_IMG"' EXIT
dd if="$OUTPUT" of="$PART_IMG" bs=512 skip=2048 count=$((SIZE_MB * 2048 - 2048)) 2>/dev/null
mkfs.vfat -F 32 -n "$LABEL" "$PART_IMG" 2>/dev/null
dd if="$PART_IMG" of="$OUTPUT" bs=512 seek=2048 conv=notrunc 2>/dev/null

# Build run.ini.  No `halt` here; see the header comment.
RUN_INI=$(mktemp)
trap 'rm -f "$PART_IMG" "$RUN_INI"' EXIT
{
    echo "# Mauve run - $CLASS_COUNT classes"
    echo "echo CI-MAUVE-START"
    while IFS= read -r cls; do
        [[ -z "$cls" ]] && continue
        [[ "$cls" == \#* ]] && continue
        echo "mauve-plugin -c -q $cls"
    done < "$CLASSES_FILE"
    echo "echo CI-MAUVE-END"
} > "$RUN_INI"

# autorun.ini: standalone redirecting driver (kept in the repo, not generated
# here).  Keeping the redirection/sync/halt in this file (not the GRUB cmdline)
# avoids GRUB metacharacter errors: '>' and ';' are not valid in a `kernel` line.
mcopy -i "${OUTPUT}@@1M" "$RUN_INI" ::/run.ini 2>/dev/null
mcopy -i "${OUTPUT}@@1M" "$AUTORUN_INI" ::/autorun.ini 2>/dev/null

echo "Contents of $OUTPUT:"
mdir -i "${OUTPUT}@@1M" :: 2>/dev/null
echo "Done: $OUTPUT"
