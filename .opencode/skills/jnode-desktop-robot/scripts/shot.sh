#!/bin/sh
# shot.sh - take a screenshot of the running VM into /tmp/opencode/shots/.
#
#   ./scripts/shot.sh menu_awt          -> /tmp/opencode/shots/menu_awt.png
#   ./scripts/shot.sh menu_awt --crop 0 435 103 131
#
# A screenshot is only evidence together with a numeric check; use region.py.

set -e

VM=JNode7-validate
OUT_DIR=/tmp/opencode/shots

if [ $# -eq 0 ]; then
    echo "usage: shot.sh <name> [--crop X Y W H]" >&2
    exit 1
fi

NAME=$1
shift

mkdir -p "$OUT_DIR"
PNG="$OUT_DIR/$NAME.png"
VBoxManage controlvm "$VM" screenshotpng "$PNG"

if [ ! -s "$PNG" ]; then
    echo "shot.sh: no screenshot produced - is $VM running?" >&2
    exit 1
fi

if [ "$1" = "--crop" ]; then
    shift
    CROP="$PNG.crop.png"
    python3 - "$PNG" "$CROP" "$@" <<'EOF'
import sys
from PIL import Image

src, dst = sys.argv[1], sys.argv[2]
x, y, w, h = (int(v) for v in sys.argv[3:7])
im = Image.open(src).convert("RGB")
im.crop((x, y, x + w, y + h)).save(dst)
print("%s" % dst)
EOF
    echo "$CROP"
else
    echo "$PNG"
fi