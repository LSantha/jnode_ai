---
name: jnode-networking
description: Configure JNode networking (DHCP or static) for VirtualBox (NAT/bridged) or QEMU (user-net, rtl8139) and reference the JNode network commands (ping, ifconfig, route, resolver, arp, netstat, dhcp, bootp, wget, tftp, rpcinfo, tcpinout) (uses jnode-serial skill)
license: MIT
---

## What I do

This skill configures JNode networking for VirtualBox network adapters and QEMU user-mode networking, and serves as the reference for JNode's networking commands (see "JNode networking commands" below). The easiest path is DHCP (one command); static configuration is kept for deterministic addresses and for networks without a DHCP server.

**DHCP (preferred)** — wherever a DHCP server is reachable:
- One command: `dhcp eth-pci(0,3,0)`.
- Sets the IP address, default route, DNS server and the loopback address in a single step.
- Works on QEMU user-net (slirp's built-in DHCP server), VirtualBox NAT (its built-in DHCP server) and VirtualBox bridged / any LAN with a DHCP server (lease from the LAN router; gateway and DNS usually the router itself).
- Result on QEMU user-net and VBox NAT: IP `10.0.2.15`, gateway `10.0.2.2`, DNS `10.0.2.3`.
- Validated on all three: QEMU user-net, VBox NAT (gateway ping + external HTTP fetch) and VBox bridged over WiFi (LAN lease `192.168.1.6`, `ping google.com` 4/4).
- If the device stays unconfigured (`null`) after the first run, run `dhcp` again — the first exchange can fail (seen on VBox bridged over WiFi).

Static modes:

1. **Bridged mode** — preferred by default.
   - Uses `jnode-serial` skill for serial console interaction.
   - Detects the host LAN IP, default gateway, and LAN DNS server.
   - Sets the guest IP to a free LAN IP, defaulting to `192.168.1.4` when it is in the host subnet and not the host IP.
   - Adds a default route to the detected gateway.
   - Configures DNS from the detected gateway/DNS server.
   - Tests connectivity to host, gateway, and DNS-resolved internet hosts.

2. **NAT mode** — kept for VirtualBox NAT adapters.
   - Uses `jnode-serial` skill for serial console interaction.
   - Sets guest IP to `10.0.2.15`.
   - Adds default route to `10.0.2.2`.
   - Configures DNS server `8.8.8.8`.
   - Tests connectivity to gateway and internet.

3. **QEMU user-net mode** — for JNode running in QEMU with the rtl8139 NIC.
   - Uses `jnode-serial` skill for serial console interaction (per-instance).
   - Sets guest IP to `10.0.2.15`.
   - Adds default route to `10.0.2.2`.
   - Configures DNS server `10.0.2.3` (QEMU slirp's virtual DNS; `8.8.8.8` is NOT reachable through slirp).
   - Tests the gateway ping and an external HTTP fetch (external ICMP does not traverse slirp).
   - Requires the rtl8139 driver with PCI bus mastering enabled (JNode commit `80f52ce2e`) and a QEMU launch that attaches an rtl8139 NIC.

## Dependencies

**Requires:** `jnode-serial` skill must be loaded first.
- It provides `scripts/serial_cmd.py` for serial interaction.

All commands below run **from the JNode repo root** (the checkout containing
this skill), so the skill paths are repo-relative:

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py
```

QEMU VMs and named VirtualBox VMs are per-instance: add
`--instance <id>` to every `serial_cmd.py` call (QEMU instances are created by
the `jnode-qemu` skill, VBox instances by the `jnode-vbox` skill).

## When to use me

Use this skill when:
- JNode is running in VirtualBox with a detected NIC.
- JNode is running in QEMU with an rtl8139 NIC (user-net).
- You need to configure networking from scratch.
- You want to verify network connectivity.
- You need the usage/flags of a JNode network command (`ping`, `route`,
  `resolver`, `arp`, `netstat`, `wget`, `tftp`, `rpcinfo`, `tcpinout`,
  `bootp`, `dhcp`, `ifconfig`) — see the command reference below.

Mode preference:
- Prefer **DHCP** first (`dhcp eth-pci(0,3,0)`): it configures everything in one
  step on QEMU user-net, VirtualBox NAT and most bridged LANs.
- Use the static **bridged** flow when the LAN has no DHCP server or a fixed guest IP is required.
- Use the static **NAT** flow when a deterministic address/config is wanted on VirtualBox NAT.
- Use the static **QEMU user-net** flow when a deterministic config is wanted under QEMU (the `jnode-qemu` skill).

## Prerequisites

1. **jnode-serial skill loaded**: `skill({ name: "jnode-serial" })`
2. **JNode VM running** with NIC detected:
    ```
    UART 2: I/O address: 0x02f8, IRQ: 3, attached to pipe (server) '/tmp/jnode.serial2'
    ```

The serial console is enabled by the default JNode config and larger configs, so no manual `serialconsole ... -a` startup command is needed.

## Modes

### DHCP mode (preferred)

Use whenever the network has a DHCP server — QEMU user-net and VirtualBox NAT
always do (built into slirp/VBox), and most bridged LANs do.

- Command: `dhcp eth-pci(0,3,0)` (device name from `ifconfig` output).
- Result on QEMU user-net and VBox NAT: IP `10.0.2.15`, default route via
  `10.0.2.2`, DNS `10.0.2.3`, plus the loopback address `127.0.0.1`.
- Result on VBox bridged: a lease from the LAN's DHCP server (e.g.
  `192.168.1.x`), default route and DNS pointing at the LAN router.
- Retry once if the first run leaves the device unconfigured (`null`).
- Static values below document what DHCP hands out on each network and
  double as the fallback when DHCP is unavailable.

### Bridged mode

Use when the VirtualBox adapter is **Bridged Adapter**.

If the LAN has a DHCP server, prefer `dhcp eth-pci(0,3,0)` — it leases a
LAN address from the router (e.g. `192.168.1.x`), sets the default route and
DNS to it, and external ICMP works on bridged (`ping google.com`). Use the
static flow below for a fixed guest address or on DHCP-less LANs.

Typical values used here:
- Guest IP: detected free LAN IP, preferred `192.168.1.4` when valid
- Host IP: detected from the active LAN route
- Gateway: detected default gateway
- DNS: detected gateway/DNS server, often the LAN router
- Device: `eth-pci(0,3,0)` unless `ifconfig` shows a different device name.

Bridged mode makes JNode appear as another host on the physical LAN. The guest IP must not already be used by another host on the LAN.

### NAT mode

Use when the VirtualBox adapter is **NAT**.

Typical values:
- Guest IP: `10.0.2.15`
- Gateway: `10.0.2.2`
- DNS: `8.8.8.8`
- Device: `eth-pci(0,3,0)` unless `ifconfig` shows a different device name.

### QEMU user-net mode

Use when JNode runs under QEMU (started via the `jnode-qemu` skill) with the rtl8139 NIC.

Typical values:
- Guest IP: `10.0.2.15`
- Gateway: `10.0.2.2` (slirp itself answers ARP and ICMP)
- DNS: `10.0.2.3` (slirp's virtual DNS forwarder — mandatory; other DNS IPs are not redirected)
- Device: `eth-pci(0,3,0)` unless `ifconfig` shows a different device name.

Constraints:
- The NIC model must be **rtl8139** — it is the only JNode NIC driver working
  under QEMU (lance/pcnet: TX works but RX interrupt delivery fails; ne2k and
  eepro100 are broken there).
- `start_qemu.sh` attaches **no NIC by default**; pass one via `JNODE_QEMU_ARGS`
  (see the launch block below).
- External **ICMP does not traverse slirp**: `ping 8.8.8.8` or
  `ping example.com` will fail. Verify external connectivity with a TCP
  HTTP fetch: `cat --urls http://example.com/`.
- QEMU VMs are per-instance: drive them with `serial_cmd.py --instance <id>`.

## How to use

Run: `skill({ name: "jnode-networking" })`

Choose one of the command sets below. All of them run from the repo root.

### DHCP setup (easiest — try this first)

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

python3 $SERIAL "dhcp eth-pci(0,3,0)"     # add --instance <id> for QEMU/named VBox VMs
python3 $SERIAL "ifconfig" "route" "resolver"
```

Works on QEMU user-net, VBox NAT and VBox bridged alike. If `ifconfig`
still shows `null`, run the `dhcp` command once more (first exchange can
fail, e.g. bridged over WiFi).

Then verify per your mode below: QEMU → gateway ping + HTTP fetch;
VBox NAT → gateway ping + external ping; bridged → gateway ping +
`ping google.com`.

### Bridged setup

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

# Derive the host IP, gateway, subnet mask, and a guest IP that is not the host IP.
HOST_IP=$(ip -4 route get 8.8.8.8 2>/dev/null | awk '{for (i = 1; i <= NF; i++) if ($i == "src") {print $(i + 1); exit}}')
GATEWAY=$(ip route | awk '/default/ {print $3; exit}')
HOST_MASK=$(ip -o -4 addr show scope global | awk -v ip="$HOST_IP" '$4 ~ "^"ip"/" {split($4, a, "/"); print a[2]; exit}')
GUEST_IP=$(python3 - "$HOST_IP" "$HOST_MASK" <<'PY'
import ipaddress, sys
host = ipaddress.ip_address(sys.argv[1])
mask = int(sys.argv[2])
net = ipaddress.ip_network(f"{host}/{mask}", strict=False)
preferred = ipaddress.ip_address("192.168.1.4")
if str(preferred) in net and preferred != host:
    print(preferred)
else:
    hosts = list(net.hosts())
    print(hosts[-1] if hosts else "")
PY
)

python3 $SERIAL "ifconfig eth-pci(0,3,0) $GUEST_IP 255.255.255.0"
python3 $SERIAL "route -a 0.0.0.0 eth-pci(0,3,0) $GATEWAY"
python3 $SERIAL "resolver --add $GATEWAY"
python3 $SERIAL "ifconfig"
python3 $SERIAL "route"
python3 $SERIAL "resolver"
python3 $SERIAL "arp -c" "ping $HOST_IP"
python3 $SERIAL "arp -c" "ping $GATEWAY"
python3 $SERIAL "ping google.com"
```

### NAT setup

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

python3 $SERIAL "ifconfig eth-pci(0,3,0) 10.0.2.15"
python3 $SERIAL "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2"
python3 $SERIAL "resolver --add 8.8.8.8"
python3 $SERIAL "ifconfig"
python3 $SERIAL "route"
python3 $SERIAL "resolver"
python3 $SERIAL "ping 10.0.2.2"
python3 $SERIAL "ping 8.8.8.8"
python3 $SERIAL "ping example.com"
```

### QEMU setup

If the VM is not running yet, launch it with an rtl8139 NIC on user-net
(`start_qemu.sh` adds no NIC on its own; optionally add
`-object filter-dump,id=d0,netdev=net0,file=/tmp/opencode/qnet.pcap` to
capture the traffic):

```bash
QEMU_ACCEL=tcg JNODE_QEMU_ARGS='-netdev user,id=net0 -device rtl8139,netdev=net0' \
  bash .opencode/skills/jnode-qemu/scripts/start_qemu.sh --instance qnet \
  --wait-ready 300 simple all/build/cdroms/jnode-x86-lite.iso 0
```

Then configure and test through the serial console (`--instance` is required
for non-default QEMU VMs; `--wait` blocks until the shell is up):

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

python3 $SERIAL --instance qnet --wait 300 \
  "ifconfig eth-pci(0,3,0) 10.0.2.15 255.255.255.0" \
  "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2" \
  "resolver --add 10.0.2.3"
python3 $SERIAL --instance qnet "ifconfig" "route" "resolver"
python3 $SERIAL --instance qnet "ping 10.0.2.2"
python3 $SERIAL --instance qnet "cat --urls http://example.com/"
```

## Commands to run

### Check current state

```bash
SERIAL_SKILL=.opencode/skills/jnode-serial/scripts

python3 $SERIAL_SKILL/serial_cmd.py "ifconfig"
python3 $SERIAL_SKILL/serial_cmd.py "route"
python3 $SERIAL_SKILL/serial_cmd.py "resolver"
```

### Bridged commands

```bash
SERIAL_SKILL=.opencode/skills/jnode-serial/scripts

# Derive the host IP, gateway, subnet mask, and a guest IP that is not the host IP.
HOST_IP=$(ip -4 route get 8.8.8.8 2>/dev/null | awk '{for (i = 1; i <= NF; i++) if ($i == "src") {print $(i + 1); exit}}')
GATEWAY=$(ip route | awk '/default/ {print $3; exit}')
HOST_MASK=$(ip -o -4 addr show scope global | awk -v ip="$HOST_IP" '$4 ~ "^"ip"/" {split($4, a, "/"); print a[2]; exit}')
GUEST_IP=$(python3 - "$HOST_IP" "$HOST_MASK" <<'PY'
import ipaddress, sys
host = ipaddress.ip_address(sys.argv[1])
mask = int(sys.argv[2])
net = ipaddress.ip_network(f"{host}/{mask}", strict=False)
preferred = ipaddress.ip_address("192.168.1.4")
if str(preferred) in net and preferred != host:
    print(preferred)
else:
    hosts = list(net.hosts())
    print(hosts[-1] if hosts else "")
PY
)

# Set detected free bridged guest IP
python3 $SERIAL_SKILL/serial_cmd.py "ifconfig eth-pci(0,3,0) $GUEST_IP 255.255.255.0"

# Add default route through detected LAN gateway
python3 $SERIAL_SKILL/serial_cmd.py "route -a 0.0.0.0 eth-pci(0,3,0) $GATEWAY"

# Add detected LAN DNS resolver
python3 $SERIAL_SKILL/serial_cmd.py "resolver --add $GATEWAY"

# Verify configuration
python3 $SERIAL_SKILL/serial_cmd.py "ifconfig"
python3 $SERIAL_SKILL/serial_cmd.py "route"
python3 $SERIAL_SKILL/serial_cmd.py "resolver"

# Test LAN and internet connectivity
python3 $SERIAL_SKILL/serial_cmd.py "arp -c" "ping $HOST_IP"
python3 $SERIAL_SKILL/serial_cmd.py "arp -c" "ping $GATEWAY"
python3 $SERIAL_SKILL/serial_cmd.py "ping google.com"
```

### NAT commands

```bash
SERIAL_SKILL=.opencode/skills/jnode-serial/scripts

# Set IP address for VirtualBox NAT
python3 $SERIAL_SKILL/serial_cmd.py "ifconfig eth-pci(0,3,0) 10.0.2.15"

# Add default route through VirtualBox NAT gateway
python3 $SERIAL_SKILL/serial_cmd.py "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2"

# Add DNS server
python3 $SERIAL_SKILL/serial_cmd.py "resolver --add 8.8.8.8"

# Verify configuration
python3 $SERIAL_SKILL/serial_cmd.py "ifconfig"
python3 $SERIAL_SKILL/serial_cmd.py "route"
python3 $SERIAL_SKILL/serial_cmd.py "resolver"

# Test connectivity
python3 $SERIAL_SKILL/serial_cmd.py "ping 10.0.2.2"
python3 $SERIAL_SKILL/serial_cmd.py "ping 8.8.8.8"

# Verify DNS resolution
python3 $SERIAL_SKILL/serial_cmd.py "ping example.com"

# Verify full stack with HTTP fetch when useful
python3 $SERIAL_SKILL/serial_cmd.py "cat --urls http://example.com/"
```

### QEMU commands

```bash
SERIAL_SKILL=.opencode/skills/jnode-serial/scripts

# Set IP address for QEMU user-net (slirp)
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "ifconfig eth-pci(0,3,0) 10.0.2.15"

# Add default route through the slirp gateway
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2"

# Add DNS server (slirp's virtual DNS forwarder)
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "resolver --add 10.0.2.3"

# Verify configuration
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "ifconfig"
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "route"
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "resolver"

# Test connectivity
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "ping 10.0.2.2"

# Verify full stack with an external HTTP fetch (external ICMP does not
# traverse slirp, so ping 8.8.8.8 / ping example.com will NOT work here)
python3 $SERIAL_SKILL/serial_cmd.py --instance qnet "cat --urls http://example.com/"
```

## Complete setup one-liners

### DHCP one-liner (preferred)

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py
python3 $SERIAL "dhcp eth-pci(0,3,0)" "ifconfig" "route" "resolver" "arp -c" "ping 10.0.2.2"
# For bridged, replace the last command with "ping <router-IP>" (see ifconfig/route).
# Retry the dhcp command once if the device comes back unconfigured (null).
```

### Bridged one-liner

Prefer the auto-detect block above when the host IP/gateway may change. If you still want a compact static command, use it only after confirming the host LAN is `192.168.1.0/24` and the host is not `192.168.1.4`:

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py
python3 $SERIAL "ifconfig eth-pci(0,3,0) 192.168.1.4 255.255.255.0" "route -a 0.0.0.0 eth-pci(0,3,0) 192.168.1.1" "resolver --add 192.168.1.1" "arp -c" "ping 192.168.1.3" "arp -c" "ping 192.168.1.1" "ping google.com"
```

### NAT one-liner

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py
python3 $SERIAL "ifconfig eth-pci(0,3,0) 10.0.2.15" "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2" "resolver --add 8.8.8.8" "ping 10.0.2.2" "ping 8.8.8.8" "ping example.com"
```

### QEMU one-liner

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py
python3 $SERIAL --instance qnet "ifconfig eth-pci(0,3,0) 10.0.2.15 255.255.255.0" "route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2" "resolver --add 10.0.2.3" "arp -c" "ping 10.0.2.2"
# external check (ICMP cannot leave slirp): python3 $SERIAL --instance qnet "cat --urls http://example.com/"
```

## Post-config verification

After running the setup, verify the full network stack is working.

### Bridged verification

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

# 1. Check interface has detected bridged IP
python3 $SERIAL "ifconfig"
# Expect: eth-pci(0,3,0) ... $GUEST_IP

# 2. Check default route exists
python3 $SERIAL "route"
# Expect: default via $GATEWAY dev eth-pci(0,3,0)

# 3. Check DNS resolver
python3 $SERIAL "resolver"
# Expect: $GATEWAY

# 4. Ping host on LAN
python3 $SERIAL "arp -c" "ping $HOST_IP"
# Expect: Reply from detected host IP ...

# 5. Ping LAN gateway
python3 $SERIAL "arp -c" "ping $GATEWAY"
# Expect: Reply from detected gateway ...

# 6. Ping by hostname
python3 $SERIAL "ping google.com"
# Expect: Reply from resolved IP ...
```

### NAT verification

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

# 1. Check interface has NAT IP
python3 $SERIAL "ifconfig"
# Expect: eth-pci(0,3,0) ... 10.0.2.15

# 2. Check route exists
python3 $SERIAL "route"
# Expect: default via 10.0.2.2 dev eth-pci(0,3,0)

# 3. Check DNS resolver
python3 $SERIAL "resolver"
# Expect: 8.8.8.8

# 4. Ping gateway
python3 $SERIAL "ping 10.0.2.2"
# Expect: Reply from 10.0.2.2 ...

# 5. Ping internet IP
python3 $SERIAL "ping 8.8.8.8"
# Expect: Reply from 8.8.8.8 ...

# 6. Ping by hostname
python3 $SERIAL "ping example.com"
# Expect: Reply from resolved IP ...

# 7. HTTP fetch
python3 $SERIAL "cat --urls http://example.com/"
# Checks TCP connection plus HTTP response.
```

### QEMU verification

```bash
SERIAL=.opencode/skills/jnode-serial/scripts/serial_cmd.py

# 1. Check interface has the user-net IP
python3 $SERIAL --instance qnet "ifconfig"
# Expect: eth-pci(0,3,0) ... 10.0.2.15

# 2. Check route exists
python3 $SERIAL --instance qnet "route"
# Expect: 0.0.0.0 - 0.0.0.0 - 10.0.2.2 - UG - 0 - eth-pci(0,3,0)

# 3. Check DNS resolver
python3 $SERIAL --instance qnet "resolver"
# Expect: 10.0.2.3

# 4. Ping the gateway (slirp answers ARP and ICMP itself)
python3 $SERIAL --instance qnet "ping 10.0.2.2"
# Expect: Reply from 10.0.2.2 ...

# 5. External HTTP fetch (external ICMP does NOT traverse slirp, so
#    "ping 8.8.8.8" and "ping example.com" are expected to fail)
python3 $SERIAL --instance qnet "cat --urls http://example.com/"
# Expect: the HTML page content.

# The first DNS query can time out under TCG; simply retry the fetch.
```

## VirtualBox network details

### Bridged

- Adapter mode: **Bridged Adapter**
- Guest IP: detected free LAN IP, preferred `192.168.1.4` when valid
- Host IP: detected from the active LAN route
- Gateway: detected default gateway
- DNS: detected gateway/DNS server
- Guest IP must not already be used by another host on the LAN.

### NAT

- Adapter mode: **NAT**
- Guest IP: `10.0.2.15`
- Gateway: `10.0.2.2`
- DNS: `8.8.8.8`
- VirtualBox performs the NAT; JNode only needs the correct IP, gateway, and DNS.

## QEMU user-net details

- NIC model: **rtl8139** (`-netdev user,id=net0 -device rtl8139,netdev=net0`)
- Guest IP: `10.0.2.15`
- Gateway: `10.0.2.2` (slirp answers ARP and ICMP for it itself)
- DNS: `10.0.2.3` (slirp's virtual DNS forwarder; UDP/53 to other addresses is not redirected)
- Guest memory: at least `1024M` (`JNODE_QEMU_MEM=1024`, the default); a 256M guest OOMs during boot.
- Requires the rtl8139 driver with PCI bus mastering enabled (JNode commit `80f52ce2e`); older ISOs transmit zeroed frames and ARP times out.
- Capture traffic with `-object filter-dump,id=d0,netdev=net0,file=/tmp/opencode/qnet.pcap` in `JNODE_QEMU_ARGS`; inspect with `tcpdump -nn -r <file>`.
- External ICMP does not traverse slirp; use the gateway ping plus an external HTTP fetch as the end-to-end check.

## JNode networking commands

All commands are shell aliases in `cli/descriptors/org.jnode.command.net.xml`
(sources in `cli/src/commands/org/jnode/command/net/`). Run them over the
serial console, e.g.:

```bash
python3 .opencode/skills/jnode-serial/scripts/serial_cmd.py --instance qnet "ping 10.0.2.2"
```

The device name is `eth-pci(0,3,0)` unless `ifconfig` shows another (always
take it from `ifconfig` output).

### Configuration

| Command | What it does |
|---|---|
| `dhcp <device>` | Configure IP, default route, DNS and loopback via DHCP (see "DHCP mode"). On QEMU/VBox NAT and most bridged LANs this is all you need. Retry once if `ifconfig` still shows `null`. |
| `bootp <device>` | Configure via BOOTP. Honours the subnet-mask option (RFC 1048 option 1) in the reply and installs the network/host routes with that mask, falling back to the classful default only when the option is absent (fixed in #1032). |
| `ifconfig` | Print MAC, MTU and IPv4 addresses for all network devices. |
| `ifconfig <device>` | Print the IPv4 address(es) of one device. |
| `ifconfig <device> <ip> [<netmask>]` | Static IPv4 address (waits up to 5 s for the address to be confirmed, fixed in PR #1018). |
| `route` | Print the IPv4 routing table. |
| `route -a <target> <device> [<gateway>]` | Add a route. `<target>` accepts a network address optionally with a prefix length or mask (`10.0.0.0/8`). Examples: `route -a 0.0.0.0 eth-pci(0,3,0) 10.0.2.2` (default route); `route -a 10.0.0.0/8 eth-pci(0,3,0)` (directly connected network, no gateway). The gateway argument is optional and may also come before the device. |
| `route -d <target> <device> [<gateway>]` | Delete a route (same arguments as `-a`). |
| `resolver` | List DNS servers. |
| `resolver --add <ip>` / `resolver --del <ip>` | Add/remove a DNS server. |

### Diagnostics

| Command | What it does |
|---|---|
| `ping <host>` | Send 4 ICMP echo requests (5 s per attempt) and print replies plus `min/avg/max` statistics. The statistics count each request exactly once as received or lost (fixed by PR #1018) and the average is computed in floating point (#1036). Works to the slirp/VBox gateway and across a bridged LAN; **external ICMP does not traverse slirp** (see "QEMU user-net details"). |
| `arp` | Print the ARP cache. |
| `arp -c` | Clear the ARP cache. |
| `netstat` | Per-network/transport-layer statistics. Outbound ICMP and ARP counters now increment (`icmp.opackets`, `arp.arpreq`/`arp.opackets`; fixed in #1033). |

### Data transfer and tools

| Command | What it does |
|---|---|
| `cat --urls <url>...` | Print the contents of one or more HTTP URLs (the usual external-connectivity check). |
| `wget [--debug] <url>...` | Save one or more HTTP URLs to files in the current directory. A directory URL defaults to `index.html`; a write failure names the target (fixed in #1034). **Run it from a writable directory** (e.g. `cd /jnode/tmp`) - the virtual root `/` refuses file creation. |
| `tftp [--timeout <sec>] [<host>]` | Interactive TFTP client (default timeout 30 s). |
| `tftp --get [--timeout <sec>] <host> <file>` | Non-interactive TFTP get. |
| `tftp --put [--timeout <sec>] <host> <file>` | Non-interactive TFTP put. `--timeout` bounds the transfer and reports `timed out after Ns` (added in #1035). |
| `rpcinfo [--timeout <sec>] <host>` | Probe a host's portmapper (default timeout 30 s, added in #1035). |
| `tcpinout <host> <port>` | Interactive TCP client (netcat-style: stdin -> socket, socket -> stdout). It blocks on stdin by design - leave it with an interrupt (`serial_cmd.py --interrupt`). Exits on its own when the remote side closes. |
| `tcpinout <localPort>` | Interactive TCP server mode: accept one connection on `<localPort>`. Same interrupt rule. |
| `wlanctl --setessid <device> <value>` | Set the ESSID of a wireless device (needs a supported wireless NIC; no hardware in the standard VMs). |

### Known limitations

- **No HTTPS/TLS**: `cat --urls https://...` and `wget https://...` fail
  (connection reset) - use `http://` URLs.
- **QEMU slirp**: external ICMP is not carried, DNS only works via the slirp
  DNS forwarder (`10.0.2.3`), and first DNS queries can time out under TCG
  (retry the HTTP fetch).
- **tcpinout** is interactive by design; scripted use needs an interrupt.
- **wlanctl** requires wireless hardware that none of the test VMs provides.

## GitHub Actions (CI runner) notes

The whole skill was validated on a GitHub Actions runner in the #1016
investigation (run 5271, commit `feaf9b9`; QEMU 10.2.1, `QEMU_ACCEL=tcg`,
`-m 1024`, `-netdev user,id=net0 -device rtl8139,netdev=net0`, instance
`qnet`, pre-built ISO `all/build/cdroms/jnode-x86-lite.iso`). Special cases
for agents running networking tests there:

- **No VirtualBox and no LAN on the runner.** Only the QEMU user-net flow is
  testable: `QEMU_ACCEL=tcg JNODE_QEMU_ARGS='-netdev user,id=net0 -device
  rtl8139,netdev=net0' bash .opencode/skills/jnode-qemu/scripts/start_qemu.sh
  --instance qnet --wait-ready 300 simple all/build/cdroms/jnode-x86-lite.iso 0`
  then `serial_cmd.py --instance qnet ...`. The VirtualBox NAT/bridged flows
  cannot be exercised there.
- **Use TCG and allow for slow boot.** `--wait-ready 300` (boot takes minutes
  under emulation); a `serial_cmd.py --wait <N>` call legitimately blocks
  until the shell answers. The cached/prebuilt ISO was used in CI; no rebuild
  was needed.
- **Outbound HTTP must be allowed by the runner.** The end-to-end external
  check is `cat --urls http://example.com/` through slirp NAT; if the runner
  policy blocks outbound HTTP the fetch fails while the gateway ping still
  passes.
- **External ICMP does not traverse slirp on GH either** (`ping 8.8.8.8` 0/4,
  `ping example.com` resolves but 0/4); DNS resolves and the HTTP fetch
  succeeds.
- **The "first DNS query may time out under TCG" caveat was NOT reproduced on
  the GH runner** - every fetch succeeded on the first attempt. If it does
  fail, retry the HTTP fetch.
- **Console-blocking commands:** `tcpinout` waits on stdin by design - recover
  the shell with `serial_cmd.py --interrupt`; `tftp`/`rpcinfo` now bound
  their run with `--timeout` (default 30 s).
- **Not exercised on the runner:** `tftp` interactive mode, `tcpinout` server
  mode, and any VirtualBox flow.

## Key files in jnode-serial skill

- `scripts/serial_cmd.py` - agent-mode serial client (mux-backed; `--wait`, batches; `--instance` for non-default VMs).
- `jnode-networking` has no scripts; it reuses `jnode-serial`.

## Troubleshooting

### "unknown device: eth-pci"
- Use the full device name from `ifconfig` output.
- Correct example: `eth-pci(0,3,0)`.
- In QEMU: no `eth-pci` at all means the VM was started without a NIC —
  `start_qemu.sh` attaches none by default; relaunch with
  `JNODE_QEMU_ARGS='-netdev user,id=net0 -device rtl8139,netdev=net0'`.

### "IP address already in use" or no replies in bridged mode
- The preferred guest IP may be occupied or may equal the host IP.
- Run the auto-detect block from **Bridged commands** to choose a guest IP from the current host subnet.
- If it still conflicts, pick another free LAN IP and update `$GUEST_IP`.

### "Cannot find hardware address"
- ARP table may be empty.
- Wait a moment or clear ARP and ping the detected gateway/host:
  ```bash
  HOST_IP=$(ip -4 route get 8.8.8.8 2>/dev/null | awk '{for (i = 1; i <= NF; i++) if ($i == "src") {print $(i + 1); exit}}')
  GATEWAY=$(ip route | awk '/default/ {print $3; exit}')
  python3 .opencode/skills/jnode-serial/scripts/serial_cmd.py "arp -c" "ping $HOST_IP" "ping $GATEWAY"
  ```
- In QEMU: ARP timeouts plus zero-filled frames in a `filter-dump` capture
  mean the guest ISO predates the rtl8139 bus master fix (commit `80f52ce2e`);
  rebuild the ISO.

### "No DNS servers found"
- Add DNS manually:
  - Bridged: `resolver --add $GATEWAY`
  - NAT: `resolver --add 8.8.8.8`
  - QEMU: `resolver --add 10.0.2.3`

### "dhcp" leaves the device unconfigured (`null`) or no DNS server appears
- Run `dhcp eth-pci(0,3,0)` again — the first exchange can fail (observed on
  VBox bridged over WiFi; a retry got the lease).
- On QEMU/VBox NAT the DHCP server is built in; on bridged the LAN router
  must have one.
- If DHCP is unavailable, fall back to the static flows in this skill.

### Route not working
- Check `route`.
- Bridged expected default route:
  ```text
  0.0.0.0 - 0.0.0.0 - $GATEWAY - UG - 0 - eth-pci(0,3,0)
  ```
- NAT and QEMU expected default route:
  ```text
  0.0.0.0 - 0.0.0.0 - 10.0.2.2 - UG - 0 - eth-pci(0,3,0)
  ```

### Ping fails
- Verify IP: `ifconfig`
- Verify route: `route`
- Verify DNS: `resolver`
- Bridged:
  - Ping host: `ping $HOST_IP`
  - Ping gateway: `ping $GATEWAY`
- NAT:
  - Ping gateway: `ping 10.0.2.2`
  - Ping internet IP: `ping 8.8.8.8`
- QEMU:
  - Ping gateway: `ping 10.0.2.2`
  - External pings (`ping 8.8.8.8`, `ping example.com`) are expected to
    fail behind slirp — verify externally with
    `cat --urls http://example.com/` instead.
  - If the first HTTP fetch fails on name resolution, retry it: the first
    DNS query can time out under TCG.

## Notes

- JNode ships a DHCP client: the `dhcp <device>` command
  (`org.jnode.command.net.DhcpCommand`) configures the address, default
  route, DNS server and loopback in one step. Validated on QEMU user-net,
  VirtualBox NAT and VirtualBox bridged. Prefer it over the static flows.
- Prefer bridged mode when host-LAN reachability is needed (VirtualBox);
  on bridged, external ICMP works (`ping google.com`), unlike QEMU slirp.
- Keep NAT setup available for isolated VirtualBox NAT testing.
- Use the QEMU user-net mode for headless QEMU runs; the device name there is also `eth-pci(0,3,0)`.
- MTU is normally `1500` on `eth-pci`.
- The `null` in `ifconfig` output for `loopback` is normal when no loopback IP is set (run `dhcp`/`bootp` or `ifconfig loopback 127.0.0.1` to set it).
- The whole skill was validated end-to-end on a GitHub Actions runner under TCG (`#1016`): DHCP one-shot config, gateway ping, slirp HTTP fetch, external-ICMP-blocked-but-DNS-works, static flow, `route`/`resolver` mutate+revert.
- Follow-up fixes merged after that investigation: bootp subnet mask (#1032), netstat ICMP/ARP counters (#1033), wget `index.html` + write error (#1034), tftp/rpcinfo `--timeout` (#1035), ping floating-point average (#1036), plus the ping/tcpinout/ifconfig fixes of PR #1018.
