---
name: jnode-desktop-robot
description: Drive and validate the JNode Swing/AWT desktop - boot to startawt, click/type/drag with the robotawt command, inspect components and prove what happened with screenshots and numeric pixel checks. Use for any task that needs interactive GUI input or must assert what the desktop or a GUI app rendered.
license: MIT
---

## What this is

The **interaction and validation layer** for the JNode desktop. It exists so an agent
can *operate* the desktop (menu navigation, typing, dragging windows, launching apps)
and *prove* the result, instead of looking at a screenshot and guessing.

It builds on two other skills and does not duplicate them:

| skill | provides |
|---|---|
| `jnode-serial` | the console transport (`serial_cmd.py`), the boot-log tailing, KDB |
| `jnode-vbox` | VM lifecycle (`startvm`, `poweroff`, `screenshotpng`) |

Never talk to COM2 yourself - always through the `jnode-serial` skill's client.

## Ground rules

- **One event per call.** `robotawt` has no script mode and no looping, deliberately: a
  loop inside the VM's shell starves the 1 Hz taskbar repaint and makes the desktop
  look hung. Compose several calls from the host side.
- **Do not touch the serial config.** COM2 stays `server,/tmp/jnode.serial2`. No
  `socat`, no `tcpserver`.
- **VirtualBox only** for desktop work. QEMU is misleading here: KVM faults very early
  and `-vga none` under TCG stalls the shell (shows up as an `OutOfMemoryError`).
- **Every claim gets a number.** A screenshot is evidence only after a numeric check:
  distinct colours in a region, the count of a signature colour, the bounding box of a
  signature colour, or a pixel diff against a baseline.
- **Menu coordinates are only valid while nothing covers them.** An open window can sit
  on top of the start menu/submenu; verify with a screenshot (or `robotawt dump`) before
  clicking a remembered coordinate, or close/move the window first.

## The desktop model (800x600, 32 bpp)

```
y=564 ──────────────────────────────────────────────── taskbar (800x36, L&F-coloured)
       JNode | (start 66x32 at x=2) | WindowBar | clock 44x32 at x=754
y=0   ┬ JDesktopPane: internal frames (AWT window peers live here)
      └ desktop background colour (69,54,48)
```

**Colour signatures** - the fastest way to recognise a desktop element:

| element | signature |
|---|---|
| desktop background | `(69,54,48)` flat brown |
| popup / menu background | `(238,234,232)` beige |
| window frame border (AWT/classic frames) | `(165,89,61)` |
| taskbar | **varies with the active Look&Feel** (white or beige) - assert the bottom 36 rows are *not* desktop-coloured, not that they are a specific colour |
| text on beige | dark rows inside a popup rectangle |

The framebuffer repaint path introduces **+-1 LSB noise**: a repainted desktop patch
can measure `(68,53,47)` where the original paint was `(69,54,48)`. The numeric
helpers match with a per-channel tolerance of 2 by default; use `--exact` when you
really need byte equality.

**Main desktop elements** - measured against the live VM (`robotawt dump` gives the
popup bounds; the item rows below are the **text centres** from a screenshot).
Verify again when the desktop changes - a submenu click needs the item's centre, not
its top edge:

| element | where |
|---|---|
| start button | `(35,582)` (centre); `dump`: `JButton @2,2 66x32` → screen `(2,566)` |
| start menu | dump: `Popup$HeavyWeightWindow @0,435 103x131`; item centres `y≈447/469/490/510/532/552` (AWT tests, Swing tests, Games, Tools, Settings, Exit) |
| AWT-tests submenu | `@98,331 169x131`; item centres `y≈343/364/385/406/427/449` (RobotTest, AWTTest, AWTMenuTest, AWTMenuBuilderTest, AWTFrameTest, AWTDemo) |
| Games submenu | `@98,477 87x68`; item centres `y≈488/511/532` (Tetris, BoxWorld, Rubik) |
| Settings submenu | `@98,457 159x89`; item centres `y≈469/490/511/532` (Screen Resolution, Look & Feel, Desktop color, Desktop image) |
| Tools submenu | `@98,498 75x26`; the "Console" item centre is `(135,511)` - clicking `(135,496)` hits the main-menu row and only dismisses the submenu |
| Swing console | a `JFrame` titled "Console" (Tools menu) - the best text target for typing |
| classic windows | classic `JInternalFrame` peers with the `(165,89,61)` border colour |

The submenu popup's own bounds are available in `robotawt dump` even while hidden;
an item's centre is `popup.y + popup.height / 2` for a single-item submenu, or
`popup.y + 11 + 21*n` for a multi-item one.

## Bringing the desktop up (and recovering)

Standard loop (see `jnode-vbox` for the picker):

```
VBoxManage controlvm JNode7-validate poweroff; sleep 2
VBoxManage startvm JNode7-validate --type headless
python3 .opencode/skills/jnode-vbox/scripts/vbox_grub_pick.py --vm JNode7-validate --entry 3 --delay 3 --timeout 45
sleep 45
VBoxManage controlvm JNode7-validate keyboardputstring "startawt"
VBoxManage controlvm JNode7-validate keyboardputscancode 1c 9c   # Enter
sleep 18
```

- **Entry 3** = "all plugins (VESA mode)". The `cmd=startawt` GRUB entry is racy against
  the framebuffer text console - type `startawt` manually.
- **The picker sometimes misses the menu** ("GRUB menu never appeared"): the VM then
  boots entry 0 into the text shell. Detect it (screenshot shows `JNode / >` on black),
  `poweroff`, start again, re-pick. It usually succeeds on the second attempt.
- **Is the desktop really up?** screenshot and check that the desktop body is the brown
  background and the bottom 36 rows are *not* brown (the taskbar, whatever colour the
  active Look&Feel gives it); do not trust the sleep alone:

  ```
  ./scripts/shot.sh up
  python3 scripts/region.py /tmp/opencode/shots/up.png 100 100 400 200 --expect desktop
  python3 scripts/region.py /tmp/opencode/shots/up.png 0 564 800 36 --count desktop   # ~0
  ```

## Leaving and returning to the desktop - two different keys

Verified in code, and they are **not** equivalent:

| key | code path | effect | desktop state |
|---|---|---|---|
| **Alt-F11** | `KeyboardHandler` → `JNodeToolkit.leaveGUI()` | snapshots the screen to a back buffer, closes the input handlers + framebuffer graphics, releases framebuffer ownership so the text console can draw | **preserved** - `startawt`/`ownershipGained` → `joinGUI()` reopens everything and repaints the AWT root |
| **Alt-F12** | `KeyboardHandler` → `JNodeToolkit.stopGui()` → `decRefCount(true)` + `Toolkit.clearDefaultToolkit()` + event-queue shutdown | tears the toolkit and the desktop down | **destroyed** - `startawt` builds a brand-new desktop, previously opened windows are gone |

(Also `Ctrl+Alt+F5` = `refreshGui()`, and `Alt+PrintScreen` makes JNode itself write a
PNG into *its own* `java.io.tmpdir` - only useful if you can get the file out of the VM.)

**Rule:** Alt-F11 to peek at the text console during a test and come back; Alt-F12 only
to wipe the session.

## Input guide (`robotawt ...`)

`<action> [params]` - see `robotawt help`:

| action | effect |
|---|---|
| `move X Y` | move the pointer |
| `down` / `up` / `click` `[left\|middle\|right]` | mouse buttons |
| `drag X1 Y1 X2 Y2` | press, wander to the target in ~50 steps, release - use for window drags |
| `wheel N` | wheel rotation |
| `key COMBO` | press+release, e.g. `ENTER`, `A`, `CTRL+A`, `ALT+F` |
| `keydown KEY` / `keyup KEY` | hold/release a single key |
| `pixel X Y` | prints `#rrggbb` - the cheapest colour probe |
| `dump` | prints the AWT/Swing component tree with bounds, visibility and screen position |
| `help` | usage |

Use `scripts/robot.sh` so recipes are one-liners: `./scripts/robot.sh move 35 582`.

### Focus discipline (the number one trap)

Robot key events go to the **AWT focus owner**, not to "whatever looks active":

1. **Click the window** (title bar) to make it the active window.
2. **Click the target** inside it (text area / text field).
3. Then type.

Corollaries learned the hard way:

- TAB is bound *by virtual keycode* in the text consoles (completion), so it "works" even
  where printable characters are dropped - never use TAB as evidence that typing works.
- The start menu swallows keys; a `JTextArea` that never received focus silently drops
  every character. The **Swing console** and **JNote** do accept typing once focused.
  If the menu click dismisses the menu but no window appears, first re-check the
  submenu item's centre with `robotawt dump` (a click on the main-menu row only closes
  the submenu). If the coordinate was right, check the serial log for
  `Cannot find class ...SwingConsole` - the app is only present when its plugin made it
  into the boot image - and validate typing in JNote instead.
- A mouse press inside a component that requests focus (the console screen, text areas)
  is what actually moves focus - clicking the desktop does not.

## Interacting with an unknown GUI app (inspection loop)

1. Open it from the start menu (or `robotawt drag`/`click` its launcher).
2. `robotawt dump` - find the widget by class/title and read its bounds. Prefer this
   over hard-coded coordinates whenever the app is new.
3. Locate regions with colour signatures (`scripts/region.py --bbox`), or sample
   specific pixels with `robotawt pixel`.
4. Drive it, take a screenshot **at the moment** (2-3 s after the input), and assert a
   numeric delta: the widget's bbox moved, the rows changed, the colour count changed.
5. When the app prints text, you can also use it as a *query device*: type a shell
   command into the Swing console and read the result by row-diffing the text rows.

## Validation recipes

All of these are host-side shell, one event per call, one screenshot, one assertion.

**Menu hovers are clean (the ghost regression net)** - open the menu, hover AWT tests,
hover Games, hover back, then assert the area left of the submenu is *uniform desktop*
and the submenu is still pixel-identical to a stored baseline:

```
./scripts/robot.sh move 35 582 && sleep 0.5 && ./scripts/robot.sh click && sleep 1.5
./scripts/robot.sh move 30 445 && sleep 3
./scripts/robot.sh move 30 490 && sleep 1.5
./scripts/robot.sh move 30 445 && sleep 3
./scripts/shot.sh menu_awt
python3 scripts/region.py /tmp/opencode/shots/menu_awt.png 0 331 98 104 --expect desktop
python3 scripts/region.py /tmp/opencode/shots/menu_awt.png 98 331 169 131 --count popupbg
```

**A window really moved** - bbox of the frame-border colour before/after, plus zero
non-desktop pixels in the vacated rectangle:

```
./scripts/shot.sh before
./scripts/robot.sh drag 100 16 420 250 && sleep 2
./scripts/shot.sh after
python3 scripts/region.py /tmp/opencode/shots/after.png 0 0 800 560 --bbox frame
python3 scripts/region.py /tmp/opencode/shots/after.png 0 0 246 430 --expect desktop
```

**Typing worked** - compare the dark-pixel rows inside the target widget's rectangle
before and after; a line of text changes the row profile even when you cannot read it.

**Console output** - type `info` + `ENTER` into the Swing console and assert the text rows
below the previous prompt changed.

## Reading the logs

`/tmp/qemu_serial.log` is the boot log; it **flushes slowly** (an event can appear
minutes later) and grows continuously (~10k lines) because the taskbar clock repaints
at 1 Hz. Always capture a mark and read the tail:

```
MARK=$(wc -l < /tmp/qemu_serial.log)     # before the action
tail -n +$MARK /tmp/qemu_serial.log      # after it
```

Screenshots go to `/tmp/opencode/shots/` so they can be diffed between runs.

## Known state (check before assuming)

Fixed and verified (regression nets above): start-menu ghost, window drag tracking,
robot key characters/buttons, AWT demos failing with a `ClassCastException` in
`Component.addNotify`.

Still broken, do not build recipes on them: keyboard navigation inside an open start
menu (focus is stuck on a disposed frame), `JTextArea` focus for robot typing, and
TLS 1.2 (no route to HTTPS endpoints from this stack).

## Troubleshooting

| symptom | meaning | action |
|---|---|---|
| screen shows `JNode / >` on black | picker missed the GRUB menu | `poweroff`, start, re-pick entry 3 |
| clicks do nothing | pointer landed on a window that covers the target | `robotawt dump` for real bounds, or close the window |
| typing does nothing | focus owner is not the text widget | click the window, then the text area; check `dump` |
| TAB works, letters do not | TAB is VK-bound; the char is missing | same as above - a focus problem, not a key-delivery one |
| nothing painted after `startawt` | AWT not yet initialised | wait longer, then re-screenshot |
| `robotawt` says "AWT is not running" | the desktop was stopped | `startawt` again (state is gone if Alt-F12 was used) |