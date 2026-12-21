# Mauve test suite artifacts

This note covers the two Mauve files in this directory. For running the
suite and maintaining the test lists see `tests/mauve/AGENTS.md`.

| File | Content |
|------|---------|
| `mauve.jar` | compiled testlets + Mauve runner, JNode-modified |
| `mauve-src.jar` | sources of the same snapshot |

## Origin

- Upstream: GNU Mauve, the GNU test suite for Java class libraries.
- Our snapshot was packaged on 2009-05-17 (manifest: `Timestamp: 20090517`,
  `Built-By: fabien`, Ant 1.7.1, JDK 1.6.0_03). It matches upstream commit
  `7dcc7b6c` (2009-05-17, authored by JNode's Fabien Duminy): 3787 of the 3806
  common `.java` files are byte identical, most other deltas are CVS `$Id$`
  keyword expansion.
- JNode changes on top of that snapshot: `gnu/testlet/config.java` added,
  `RunTests.java` modified, `junit.framework` filtered out of the source jar,
  and runner patches for XML/HTML reports carrying system properties and for
  reuse in jtestserver (JNode SVN commits `aaa54e42b`, `4f8432788`,
  `44a34a7c2`; imported in r4708, Nov 2008).

## The active upstream

- Original project page: https://www.sourceware.org/mauve/
- Active tree: https://github.com/ingelabs/mauve - a fork of the original
  Mauve CVS repository ("A free test suite for the Java class libraries"),
  last pushed 2026-02. `https://gitlab.com/mauve/mauve` is not publicly
  reachable (git asks for credentials).
- Latest upstream vs our jar (checked 2026-12): 7360 `.java` files vs 3807;
  3693 of 3806 common files unchanged, 113 testlets changed, 3554 new tests.
  Upstream still ships the CORBA testlets.

## Rebuilding from upstream is not a drop-in

- There is no jar target upstream (autotools only: `configure`,
  `Makefile.am`); the jar has to be assembled manually (`javac` + `jar`).
- The JNode runner patches must be re-applied to the newer runner.
- `tests/mauve/fast.txt` and `slow.txt` reference testlet names and need a
  full re-validation run before switching.

## CORBA testlets

The CORBA testlets cannot run (the classlib has no CORBA). If they are ever
filtered out, keep `gnu/testlet/org/omg/CORBA/Asserter.class`: it is a generic
assertion helper extended by the swing robot tests (`JComboBox.ComboRobot`,
`JTable.TableRobot`, `JTree.TreeRobot`), not CORBA functionality.
