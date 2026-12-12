#!/bin/bash
# Poll guest word across the failure window.
# Usage: watch_word.sh <hexaddr> <seconds>
ADDR="${1:-0x5055B8}"
SECS="${2:-40}"
END=$(($(date +%s) + SECS))
while [ "$(date +%s)" -lt "$END" ]; do
  OUT=$(printf "stop\nxp /1wx %s\ncont\n" "$ADDR" | socat - UNIX-CONNECT:/tmp/qemu_monitor.sock 2>/dev/null | tr '\r' '\n' | grep -o "[0-9a-f]*: 0x[0-9a-f]*" | tail -n 1)
  echo "$(date +%S) $OUT"
  sleep 1
done
