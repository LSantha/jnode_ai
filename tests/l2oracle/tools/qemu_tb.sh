#!/bin/bash
rm -f /tmp/qemu_serial.log /tmp/jnode.serial2 /tmp/qemu_monitor.sock /tmp/tb.log /tmp/qemu_err.log
qemu-system-x86_64 \
  -machine accel=tcg \
  -m 1024 \
  -name "JNode x86" \
  -cdrom all/build/cdroms/jnode-x86-lite.iso \
  -serial file:/tmp/qemu_serial.log \
  -serial unix:/tmp/jnode.serial2,server,nowait \
  -monitor unix:/tmp/qemu_monitor.sock,server,nowait \
  -d in_asm,exec -D /tmp/tb.log \
  -no-reboot \
  -display none \
  </tmp/qemu_tb_in >/tmp/qemu_err.log 2>&1 &
echo "QEMU started (PID: $!)"
for i in $(seq 1 10); do
  if [ -S /tmp/qemu_monitor.sock ]; then break; fi
  sleep 1
done
printf "sendkey down\nsendkey ret\n" | socat - UNIX-CONNECT:/tmp/qemu_monitor.sock 2>/dev/null || true
echo READY
