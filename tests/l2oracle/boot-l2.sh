#!/bin/sh
# ANCHOR-L2-202: boot a pure L2/L2 image all the way to a shell and GC it.
#
# The `boot` phase only polls for a panic signature on a VirtualBox KDB pipe;
# it says nothing about whether a boot actually produced a working shell, and
# an L2 miscompile that fails a single method at plugin startup looks like a
# slow boot from there. This phase is the other half: build nothing, just take
# an ISO, boot it under QEMU with the serial harness, require an agent shell,
# run `gc` BOOT_GC_TIMES times, and fail on any exception anywhere in the
# boot log.
#
#   usage: boot-l2.sh [--scan LOG] [--aot-out FILE] [ISO]
#
# --scan LOG  score an already-captured log instead of booting (used to prove
#             this gate can fail: feed it the recorded L2-202 CompileError).
# --aot-out F F4 (ANCHOR-L2-234): instead of the gc rounds, javac the staged
#             ox/ probes in the guest and run `java OracleDriver ... aot`
#             (never force-compile anything), then fetch the result file to
#             F on the host. Values therefore come from the code the L2
#             bootimage already carries (classlib/VM AOT-L2 + JIT-L2 for the
#             guest-javac'd probes); the serial log is still scored.
# ISO         defaults to core/build/l2-l2-gate.iso
#
# Exit status is the verdict; never infer it from what was printed last.
set -u
SELF_DIR=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$SELF_DIR/../.." && pwd)
cd "$ROOT" || exit 2

SERIAL="$ROOT/.opencode/skills/jnode-serial/scripts"
QSKILL="$ROOT/.opencode/skills/jnode-qemu/scripts"
LOG=${BOOTL2_LOG:-/tmp/qemu_serial.log}
BOOT_TIMEOUT=${BOOT_TIMEOUT:-180}
# TCG has no KVM entry failures but runs the guest about five times slower:
# measured 180s wall from launch to "Serial console available" on this host.
BOOT_TIMEOUT_TCG=${BOOT_TIMEOUT_TCG:-420}
QEMU_ERR=${QEMU_ERR:-/tmp/qemu.err}
BOOT_GC_TIMES=${BOOT_GC_TIMES:-4}
# A command that only prints once it finishes (gc collects, then reports)
# needs more tolerated silence than the agent's 10s default when the guest
# runs under TCG: measured 2026-10-01, gc round 1 returned with an EMPTY
# buffer and exit 0 while the guest was still collecting.
export JNODE_AGENT_OUTPUT_TIMEOUT=${BOOTL2_OUTPUT_TIMEOUT:-90}

# ANCHOR-L2-243 (co-session coexistence): the legacy endpoints
# (/tmp/jnode.serial2, /tmp/qemu_serial.log, /tmp/qemu_monitor.sock,
# /tmp/qemu.err) are one-server/one-client resources that every session
# and every worktree on this box shares; a parked serial_mux.py anywhere
# (ANCHOR-L2-205) fails every boot that names them with a guest that
# booted perfectly. With JNODE_L2_INSTANCE=<id> set, this gate runs
# entirely inside the instance namespace of the jnode-serial +
# jnode-qemu skills (STATE_DIR/<id>/agent.sock and boot log): its own
# socket, client slot, log and QEMU process -- unreachable by co-running
# legs and touching none of theirs, including other trees' muxes and VMs
# on the legacy endpoints. Unset keeps the legacy behavior.
INST=${JNODE_L2_INSTANCE:-}
SOC=/tmp/jnode.serial2
if [ -n "$INST" ]; then
  if ! eval "$(python3 "$SERIAL/jnode_paths.py" --env --instance "$INST")" ||
     [ -z "${JNODE_AGENT_SOCK:-}" ]; then
    echo "boot-l2: cannot resolve JNODE_L2_INSTANCE '$INST'"
    exit 2
  fi
  SOC=$JNODE_AGENT_SOCK
  LOG=${BOOTL2_LOG:-$JNODE_BOOT_LOG}
  # The KVM-failure scan below reads QEMU's own stderr, and start_qemu.sh
  # redirects it to the instance's stderr_log (STATE/<id>/qemu.log), NOT to
  # $JNODE_BOOT_LOG.stderr. Hardcoding that name made the instance path
  # grep a file QEMU never writes, so a host-KVM failure (measured
  # 2026-11-10: "KVM: entry failed, hardware error 0x0" with the boot log
  # frozen at DefaultIDEIO) was scored as a 180s guest stall instead of
  # triggering the TCG restart. Resolve it from the same paths helper.
  QEMU_ERR=$(python3 "$SERIAL/jnode_paths.py" --field stderr_log --instance "$INST")
  [ -n "$QEMU_ERR" ] || QEMU_ERR=${JNODE_BOOT_LOG}.stderr
fi

# The failure this gate exists for is not "the VM died" -- it is a method that
# refused to compile and was therefore never runnable. JNode has no
# interpreter: a method left uncompiled re-enters its stub forever, so one
# CompileError in the log is a boot that will hang at the first call to it.
# Measured clean (0 hits) on a good L2/L2 boot, 2+ on the L2-202 failure.
BAD_PAT='Exception|CompileError|Error in compilation|panic|FATAL'

scan_log() {
  _f=$1
  if [ ! -f "$_f" ]; then
    echo "boot-l2: no log at $_f"
    return 1
  fi
  _hits=$(tr -d '\r' < "$_f" | grep -aEc "$BAD_PAT" || true)
  echo "boot-l2: exception hits=$_hits in $_f"
  if [ "$_hits" -ne 0 ]; then
    echo "boot-l2: FAILED -- first offending lines:"
    tr -d '\r' < "$_f" | grep -aE "$BAD_PAT" | head -n 5
    return 1
  fi
  return 0
}

MODE=boot
ISO=""
AOT_OUT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --scan) MODE=scan; shift
            scan_log "${1:-}"; exit $? ;;
    --aot-out) AOT_OUT=$2; MODE=aot; shift 2 ;;
    -*)     echo "boot-l2: unknown option $1"; exit 2 ;;
    *)      ISO=$1; shift ;;
  esac
done
ISO=${ISO:-$ROOT/core/build/l2-l2-gate.iso}

rc=0
# Match the executable by comm name, NOT by its full argv0. /proc/PID/comm
# (what pgrep -x matches) is capped at 15 chars, so the pattern
# qemu-system-x86_64 can never match anything. Measured 2026-10-01 with one
# QEMU running: `pgrep -x qemu-system-x86_64` printed pgrep's own
# "pattern that searches for process name longer than 15 characters will
# result in zero matches" warning plus 0 pids, while
# `pgrep -x qemu-system-x86` printed 1. The old pattern therefore made this
# function a silent no-op and let stale QEMUs squat /tmp/jnode.serial2.
stop_qemu() {
  if [ -n "$INST" ]; then
    # ANCHOR-L2-243: the global pgrep sweep kills every QEMU on the box,
    # including co-running legs of other sessions and worktrees. Inside
    # an instance, stop only the QEMU the launcher registered for $INST
    # (pid from the registry, TERM -> wait -> KILL, then unregister).
    bash "$QSKILL/start_qemu.sh" --stop --instance "$INST" >/dev/null 2>&1 || true
    return
  fi
  for p in $(pgrep -x qemu-system-x86 2>/dev/null); do
    kill -9 "$p" 2>/dev/null
  done
}
trap stop_qemu EXIT

# guest_cmd TIMEOUT 'cmd...' : run agent-shell commands through the
# jnode-serial skill. TIMEOUT is the tolerated OUTPUT silence (the
# semantics the pre-mux agent gave BOOTL2_OUTPUT_TIMEOUT / BOOTL2_AOT_TIMEOUT);
# the protocol deadline passed to the client is 10x that, so a slow guest
# that keeps producing bytes is never cut mid-run by the total alone --
# both the legacy oneshot capture loop and the instance mux decide their
# own way to stop on silence. Legacy mode is --oneshot (direct connect,
# no mux -- exactly the pre-mux behaviour this gate was built on, and the
# only compatible shape next to the ANCHOR-L2-205 holder guards);
# instance mode goes through the mux of that instance (auto-started when
# absent), whose persistent client is the designed holder of $SOC.
guest_cmd() {
  _t=${1:?guest cmd needs a timeout}
  shift
  if [ -n "$INST" ]; then
    python3 "$SERIAL/serial_cmd.py" --instance "$INST" --timeout $((_t * 10)) "$@"
  else
    JNODE_SERIAL_ONESHOT_QUIET=$_t python3 "$SERIAL/serial_cmd.py" \
      --oneshot --timeout $((_t * 10)) "$@"
  fi
}

# Guard for the pgrep line above: it runs before anything else, against a
# process that carries exactly that comm name. Reverting the pattern to
# qemu-system-x86_64 makes this fake survive, and the gate exits 2 without
# booting -- a red that cannot be mistaken for a slow boot.
selftest_stopqemu() {
  d=$(mktemp -d) || { echo "boot-l2: selftest mktemp failed"; exit 2; }
  # Not /bin/sleep: on this host it is a coreutils multicall, so a copy
  # renamed to qemu-system-x86 refuses to run ("coreutils: unknown program")
  # and the check below would then pass while having proved nothing. A shell
  # takes its comm name from whatever argv[0] it was exec'd as, so it is a
  # stand-in that really does carry the name stop_qemu matches.
  cp /bin/sh "$d/qemu-system-x86" ||
    { echo "boot-l2: selftest cp failed"; exit 2; }
  "$d/qemu-system-x86" -c 'sleep 30' &
  fake=$!
  sleep 0.3
  comm=$(cat "/proc/$fake/comm" 2>/dev/null || echo missing)
  if [ "$comm" != "qemu-system-x86" ]; then
    kill -9 "$fake" 2>/dev/null
    rm -rf "$d"
    echo "boot-l2: selftest setup FAILED -- stand-in comm is '$comm', not qemu-system-x86"
    exit 2
  fi
  stop_qemu
  sleep 0.3
  rm -rf "$d"
  if kill -0 "$fake" 2>/dev/null; then
    kill -9 "$fake" 2>/dev/null
    echo "boot-l2: selftest FAILED -- stop_qemu left a qemu-system-x86 process alive"
    echo "boot-l2: the pgrep pattern in stop_qemu does not match the executable name"
    exit 2
  fi
}
# Legacy mode only: the red proof wants a pgrep-killable stray QEMU, and
# the legacy stop path is precisely the global sweep this test pins. Under
# $INST the stop is registry-scoped and structurally cannot touch another
# session's QEMU -- that is the whole point of ANCHOR-L2-243, so there is
# nothing sweep-shaped left to test.
if [ -z "$INST" ]; then
  selftest_stopqemu
fi

if [ ! -f "$ISO" ]; then
  echo "boot-l2: no ISO at $ISO (run the bootl2image phase first)"
  exit 2
fi

# The TCG fallback must really change QEMU's accelerator. The launcher used
# to ignore QEMU_ACCEL and always emit accel=kvm:tcg, so a host-KVM failure
# led to a second KVM boot and two empty 420s logs (2026-12-14). This dry-run
# guard fails before any guest boot if that regression returns.
_accel_probe="${INST:-default}-accel-$$"
_accel_out=$(QEMU_ACCEL=tcg bash "$QSKILL/start_qemu.sh" \
  --instance "$_accel_probe" --dry-run simple "$ISO" 0 2>&1) || {
  echo "boot-l2: accelerator selftest could not dry-run the launcher:"
  printf '%s\n' "$_accel_out"
  exit 2
}
rm -rf "${JNODE_STATE_DIR:-/tmp/jnode}/$_accel_probe"
if ! printf '%s\n' "$_accel_out" | grep -q -- '-machine accel=tcg '; then
  echo "boot-l2: accelerator selftest FAILED -- QEMU_ACCEL=tcg was ignored:"
  printf '%s\n' "$_accel_out" | grep '^qemu:' || true
  exit 2
fi

# ANCHOR-L2-205 (pre-boot half): /tmp/jnode.serial2 carries ONE client.
# QEMU starts it as `-serial unix:...,server,nowait`, which serves a single
# connection and leaves every further connect queued until it overflows and
# the connect fails EAGAIN. serial_mux.py -- the VirtualBox serial helper in
# the jnode-serial skill -- attaches to that same path and deliberately keeps
# "the single client attached even when idle", retrying every <=10s, so it
# wins the race against our agent most of the time it is running. The agent
# then fails every connect, and the gate burns its whole retry budget before
# reporting a guest that booted perfectly as "no agent shell" with
# ERROR: [Errno 11] Resource temporarily unavailable and exception hits=0.
# Measured 2026-10-02: 5 boots lost across 4 runs, each loss matching a
# `link up` -> `link lost (FIN)` pair in /tmp/jnode_serial_mux.log to the
# second. Refuse to spend a boot on it and name the holder instead.
#
# The `[m]` bracket keeps the literal name out of this script's own argv:
# `ps` shows the shell running it, so a bare serial_mux.py pattern would
# match that command line and every run would fail (the pgrep -f
# self-match documented for stop_qemu above, one level up).
guard_endpoint_holder() {
  # ANCHOR-L2-243: meaningful only on the shared legacy endpoint. Under
  # $INST the socket is instance-private: a foreign mux binds a different
  # path, and this gate's own persistent mux holding $SOC BETWEEN guest
  # commands is the designed client of the instance model, not a hazard.
  [ -n "$INST" ] && return 0
  _hold=$(ps -eo pid=,cmd= | grep -E 'serial_[m]ux\.py' || true)
  [ -n "$_hold" ] || return 0
  echo "boot-l2: FAILED -- a persistent helper already holds /tmp/jnode.serial2:"
  printf '%s\n' "$_hold"
  echo "boot-l2: it owns the socket's only client slot, so the agent cannot"
  echo "boot-l2: connect (ERROR: [Errno 11]). Kill it by the PID printed above"
  echo "boot-l2: and rerun; pkill and pgrep -f both self-match here."
  echo "boot-l2: or set JNODE_L2_INSTANCE=<id> to boot on a private socket."
  exit 2
}
guard_endpoint_holder

stop_qemu
if [ -n "$INST" ]; then
  rm -f "$LOG" "$QEMU_ERR"
else
  rm -f "$LOG" /tmp/jnode.serial2 /tmp/jnode_com2 /tmp/qemu_monitor.sock "$QEMU_ERR"
fi

if [ -n "$INST" ]; then
  bash "$QSKILL/start_qemu.sh" --instance "$INST" simple "$ISO" 0 ||
    { echo "boot-l2: start_qemu failed"; exit 2; }
else
  bash "$QSKILL/start_qemu.sh" --instance default simple "$ISO" 0 ||
    { echo "boot-l2: start_qemu failed"; exit 2; }
fi

# 1. serial up.
#
# A host KVM failure stops the guest dead before JNode logs a single line:
# QEMU prints "KVM: entry failed, hardware error 0x0", reports
# "VM status: paused (internal-error)" and then burns no CPU at all, so the
# serial log just stops growing. That is not a JNode verdict, and it is not
# even L2-specific -- measured 2026-10-01, both this image and the L1A
# oracle image hit it under -machine accel=kvm:tcg, while the very same
# image reached a working shell under -accel tcg. So detect it on QEMU's
# own stderr, restart once under TCG, and start the clock over; only a
# timeout with KVM still healthy is a boot this gate scores.
i=0
deadline=$BOOT_TIMEOUT
accel=kvm
while [ "$i" -lt "$deadline" ]; do
  if [ -f "$LOG" ] && grep -qa "Serial console available" "$LOG"; then
    break
  fi
  if [ "$accel" = kvm ] && [ -f "$QEMU_ERR" ] &&
     grep -qa "KVM: entry failed" "$QEMU_ERR"; then
    echo "boot-l2: host KVM failed (QEMU stderr in $QEMU_ERR) -- retrying under TCG"
    stop_qemu
    if [ -n "$INST" ]; then
      rm -f "$LOG" "$QEMU_ERR"
    else
      rm -f "$LOG" /tmp/jnode.serial2 /tmp/jnode_com2 /tmp/qemu_monitor.sock "$QEMU_ERR"
    fi
    if [ -n "$INST" ]; then
      QEMU_ACCEL=tcg bash "$QSKILL/start_qemu.sh" --instance "$INST" simple "$ISO" 0 ||
        { echo "boot-l2: TCG restart failed"; exit 2; }
    else
      QEMU_ACCEL=tcg bash "$QSKILL/start_qemu.sh" --instance default simple "$ISO" 0 ||
        { echo "boot-l2: TCG restart failed"; exit 2; }
    fi
    accel=tcg
    deadline=$BOOT_TIMEOUT_TCG
    i=0
    continue
  fi
  sleep 1
  i=$((i + 1))
done
if [ "$i" -ge "$deadline" ]; then
  echo "boot-l2: FAILED -- no serial console after ${deadline}s (accel=$accel)"
  scan_log "$LOG" || true
  exit 1
fi
echo "boot-l2: serial console after ${i}s (accel=$accel)"
[ -n "$INST" ] || ln -sfn /tmp/jnode.serial2 /tmp/jnode_com2

# ANCHOR-L2-205 (runtime half): the pre-boot scan only knows the helpers it
# names, so check the socket itself. Unattached, QEMU's unix chardev carries
# no path in `ss -xp` at all; once somebody is attached, the server side
# shows `ESTAB ... /tmp/jnode.serial2`. Our own agent has not connected yet
# at this point, so an ESTAB here is a foreign client on the only slot -- the
# peer inode resolves it to a pid. Say so now rather than let the agent-shell
# loop retry for minutes and then blame the guest for the squatter.
# ANCHOR-L2-243: legacy-shaped only. Under $INST the instance's own mux may
# hold an ESTAB on $SOC by design (persistent reconnecting client), so the
# distinguishing signal this check depends on ("our agent has not connected
# yet") does not exist there.
guard_foreign_client() {
  [ -n "$INST" ] && return 0
  command -v ss >/dev/null 2>&1 || return 0
  ss -xp 2>/dev/null | grep -F /tmp/jnode.serial2 | grep -q ESTAB || return 0
  echo "boot-l2: FAILED -- a foreign client is already on /tmp/jnode.serial2:"
  ss -xp 2>/dev/null | grep -F /tmp/jnode.serial2 | head -n 2
  _peer=$(ss -xp 2>/dev/null | grep -F /tmp/jnode.serial2 | grep ESTAB |
    head -n 1 | awk '{print $(NF-1)}')
  # The peer's own line has no path, only the inode and its users(): entry.
  # -w on an empty pattern matches every line, so only look when the inode
  # was actually extracted.
  if [ -n "$_peer" ]; then
    ss -xp 2>/dev/null | grep -w "$_peer" | grep -o 'users:([^)]*)' | head -n 2
  fi
  echo "boot-l2: that client owns the slot the agent needs (ERROR: [Errno 11])."
  echo "boot-l2: kill it by PID and rerun; pkill and pgrep -f self-match here."
  stop_qemu
  exit 2
}
guard_foreign_client

# 2. agent shell. Plugins finish well after the serial line, so this retries
#    rather than sleeping a fixed amount.
ready=0
i=0
agent_start=$(date +%s)
while [ "$i" -lt 30 ]; do
  if guest_cmd 20 "echo L2_SHELL_READY" \
       > /tmp/bootl2-ready.out 2>&1 && grep -q "L2_SHELL_READY" /tmp/bootl2-ready.out; then
    ready=1
    break
  fi
  sleep 5
  i=$((i + 1))
done
# Report wall clock, not i*5: each attempt also spends up to ~34s inside the
# agent's prompt handshake, so a 150s budget actually lasts ~20 minutes and
# the old figure understated the wait by an order of magnitude.
agent_secs=$(( $(date +%s) - agent_start ))
if [ "$ready" -ne 1 ]; then
  echo "boot-l2: FAILED -- no agent shell after ${agent_secs}s"
  tail -n 6 /tmp/bootl2-ready.out 2>/dev/null
  # Whoever holds the slot when the agent gives up is the diagnosis; without
  # this the output is an opaque errno from a guest that booted fine.
  command -v ss >/dev/null 2>&1 &&
    ss -xp 2>/dev/null | grep -F "$SOC" | head -n 2
  scan_log "$LOG" || true
  exit 1
fi
echo "boot-l2: agent shell up after ${agent_secs}s"

# F4 / ANCHOR-L2-234 (aot mode): read values back from the bootimage.
# Replace the gc rounds with the oracle run -- the run IS the workload here
# -- while keeping the serial-log score below. Each guest call gets a long
# silence window: javac and the driver print nothing for a while (minutes
# under TCG) and the default 90s would kill them mid-flight.
if [ "$MODE" = aot ]; then
  aot_rc=0
  aot_run() { # aot_run <capture-file> <single guest command>
    _cap=$1; shift
    guest_cmd "${BOOTL2_AOT_TIMEOUT:-600}" "$@" > "$_cap" 2>&1
  }
  # As in regress.sh, the agent prompt is not the Java proclet's completion
  # proof. Wait for the driver's done row, then fetch small chunks so a long
  # serial cat cannot truncate the result or wedge the console.
  aot_wait_done() {
    _begin=$(date +%s)
    while [ $(( $(date +%s) - _begin )) -lt "${BOOTL2_AOT_WAIT:-2400}" ]; do
      if guest_cmd 20 "tail -n 1 /jnode/tmp/ox/out-aot.txt" \
          > /tmp/bootl2-aot-tail.out 2>&1; then
        _last=$(grep -avE '^\[batch|still running' /tmp/bootl2-aot-tail.out |
          tr -d '\r' | tail -n 1)
        [ "$_last" = done ] && return 0
      fi
      sleep 2
    done
    return 1
  }
  aot_fetch() {
    : > "$AOT_OUT"
    _start=1
    _any=0
    while :; do
      _cap=/tmp/bootl2-aot-chunk-$_start.out
      if ! guest_cmd 60 "tail -n +$_start /jnode/tmp/ox/out-aot.txt | head -n 100" \
          > "$_cap" 2>&1; then
        return 1
      fi
      grep -avE '^\[batch|still running' "$_cap" | tr -d '\r' > "$_cap.txt"
      _n=$(wc -l < "$_cap.txt")
      if [ "$_n" -eq 0 ]; then
        [ "$_any" -eq 1 ] && break
        return 1
      fi
      cat "$_cap.txt" >> "$AOT_OUT"
      _any=1
      [ "$_n" -lt 100 ] && break
      _start=$((_start + 100))
    done
    return 0
  }
  aot_run /tmp/bootl2-aot-mkdir.out "mkdir -p /jnode/tmp/ox" ||
    { echo "boot-l2: aot mkdir FAILED"; tail -n 4 /tmp/bootl2-aot-mkdir.out; aot_rc=1; }
  aot_run /tmp/bootl2-aot-javac.out \
    "javac -d /jnode/tmp/ox /devices/sg0/ox/Probes.java /devices/sg0/ox/OracleDriver.java" ||
    { echo "boot-l2: aot javac client FAILED"; tail -n 4 /tmp/bootl2-aot-javac.out; aot_rc=1; }
  if ! aot_run /tmp/bootl2-aot-ls.out "ls /jnode/tmp/ox" ||
     ! grep -qa "OracleDriver.class" /tmp/bootl2-aot-ls.out ||
     ! grep -qa "Probes.class" /tmp/bootl2-aot-ls.out; then
    echo "boot-l2: aot probes did not compile:"
    tail -n 8 /tmp/bootl2-aot-javac.out 2>/dev/null
    tail -n 8 /tmp/bootl2-aot-ls.out 2>/dev/null
    aot_rc=1
  fi
  if [ "$aot_rc" -eq 0 ]; then
    # The shell on the serial console is a singleton, so the cd persists
    # into the java call; the result file is then read by absolute path.
    aot_run /tmp/bootl2-aot-cd.out "cd /jnode/tmp/ox" ||
      { echo "boot-l2: aot cd FAILED"; aot_rc=1; }
    aot_run /tmp/bootl2-aot-run.out "java OracleDriver out-aot.txt aot" ||
      { echo "boot-l2: aot oracle run client FAILED"; tail -n 6 /tmp/bootl2-aot-run.out; aot_rc=1; }
    if ! aot_wait_done; then
      echo "boot-l2: aot oracle produced no done marker"
      aot_rc=1
    elif ! aot_fetch; then
      echo "boot-l2: aot chunked result fetch FAILED"
      aot_rc=1
    elif ! grep -qa '^mode|aot' "$AOT_OUT" || ! grep -qa '^force|-1' "$AOT_OUT"; then
      echo "boot-l2: aot result lacks mode|aot / force|-1 markers:"
      head -n 5 "$AOT_OUT"
      aot_rc=1
    else
      echo "boot-l2: aot oracle rows=$(grep -c '|' "$AOT_OUT" 2>/dev/null) file=$AOT_OUT"
    fi
  fi
  [ "$aot_rc" -eq 0 ] || rc=1
fi

# 3. GC repeatedly. Each round re-enters the allocator; a compile that only
#    breaks under a warm heap is the bug class this gate is for. Skipped in
#    aot mode: there the oracle run above is the workload (and the longer
#    it runs, the more of the AOT image it walks).
if [ "$MODE" != aot ]; then
g=1
gc_failed=0
while [ "$g" -le "$BOOT_GC_TIMES" ]; do
  if ! guest_cmd "${BOOTL2_OUTPUT_TIMEOUT:-90}" "gc" > "/tmp/bootl2-gc-$g.out" 2>&1; then
    echo "boot-l2: gc round $g FAILED to run"
    tail -n 6 "/tmp/bootl2-gc-$g.out"
    gc_failed=1
    break
  fi
  # A gc that printed nothing did not run a collection.
  if ! grep -qa "lastMarkedObjects\|lastSweepDuration" "/tmp/bootl2-gc-$g.out"; then
    echo "boot-l2: gc round $g produced no collection stats"
    tail -n 6 "/tmp/bootl2-gc-$g.out"
    gc_failed=1
    break
  fi
  echo "boot-l2: gc round $g ok"
  g=$((g + 1))
done
[ "$gc_failed" -eq 0 ] || rc=1
fi

# 4. the log, not the exit code of the last command, is what a miscompile
#    leaves behind.
scan_log "$LOG" || rc=1

if [ "$rc" -eq 0 ]; then
  if [ "$MODE" = aot ]; then
    echo "boot-l2: PASS -- shell + aot oracle run, exception-free"
  else
    echo "boot-l2: PASS -- shell + $BOOT_GC_TIMES gc rounds, exception-free"
  fi
else
  echo "boot-l2: FAILED -- see above"
fi
exit "$rc"
