#!/bin/sh
# robot.sh - one robotawt invocation through the jnode-serial skill's client.
#
#   ./scripts/robot.sh move 35 582
#   ./scripts/robot.sh click
#   ./scripts/robot.sh drag 100 16 420 250
#   ./scripts/robot.sh key CTRL+A
#
# Deliberately one event per call: the VM's shell has no script mode and a loop
# inside it starves the taskbar repaint. Compose several calls from the host.
#
# Usage: robot.sh <action> [params...]        (as `robotawt <action> [params...]`)

set -e

# the sibling skills live under .opencode/skills; this script is two levels deep
SKILLS_DIR=$(cd "$(dirname "$0")/../.." && pwd)
SERIAL_CMD="$SKILLS_DIR/jnode-serial/scripts/serial_cmd.py"

if [ ! -f "$SERIAL_CMD" ]; then
    echo "robot.sh: cannot find the jnode-serial client at $SERIAL_CMD" >&2
    exit 1
fi

if [ $# -eq 0 ]; then
    echo "usage: robot.sh <action> [params...]" >&2
    echo "       robot.sh help for the full action list" >&2
    exit 1
fi

exec python3 "$SERIAL_CMD" --instance default "robotawt $*"