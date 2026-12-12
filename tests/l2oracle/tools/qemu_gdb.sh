#!/bin/bash
rm -f /tmp/qemu_serial.log /tmp/jnode.serial2 /tmp/qemu_monitor.sock
qemu-system-x86_64 \
  -machine accel=kvm:tcg \
  -m 1024 \
  -name "JNode x86" \
  -cdrom all/build/cdroms/jnode-x86-lite.iso \
  -serial file:/tmp/qemu_serial.log \
  -serial unix:/tmp/jnode.serial2,server,nowait \
  -monitor unix:/tmp/qemu_monitor.sock,server,nowait \
  -gdb tcp::1234,server,nowait \
  -no-reboot \
  -display none \
  </dev/null >/dev/null 2>&1 &
echo "QEMU started (PID: $!)"
for i in $(seq 1 10); do
  if [ -S /tmp/qemu_monitor.sock ]; then
    echo "Monitor ready after ${i}s"
    break
  fi
  sleep 1
done
printf "sendkey down\nsendkey ret\n" | socat - UNIX-CONNECT:/tmp/qemu_monitor.sock 2>/dev/null || true
echo "Sent DOWN + ENTER (entry #1)"
