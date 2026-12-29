# JIT miscompilation observations — AffineTransform array transform in DrawImage paths

> Recorded 2026-12-20. `AffineTransform.transform(double[], int, double[], int, int)`
> returns correct results from direct callers, but corrupt destination bounds /
> spurious `ArrayIndexOutOfBoundsException` when JIT-compiled inside
> `sun.java2d.pipe.DrawImage` drawing paths. Worked around with scalar corner
> computation; root cause in the compiler is **not** identified.

## Summary

While flipping the SunGraphics2D stack (`jnode.graphics.sun2d`) to default-on for
`BufferedImage` graphics, ordinary Nimbus desktop painting (`startawt`) immediately
tripped the `SafeSunGraphics2D` failover: a scaled `drawImage` from Nimbus 9-slice
painting (`ImageScalingHelper.drawChunk`) threw inside `sun.java2d.pipe.DrawImage`.
The same operations in isolated probes mostly worked, which made the failure look
context-dependent. Systematic probing (temporary in-guest probe class, delegate
unwrapping to bypass the failover wrapper, temporary debug prints in the classlib)
isolated three distinct-looking symptoms that all trace to the corner-transform
computations in `DrawImage`:

1. **Collapsed destination bounds.** `transformImage`/`renderImageXform` compute the
   destination rectangle by transforming source corners with
   `AffineTransform.transform(coords, 0, coords, 0, n)`. In-context the computed
   bounds were degenerate (details below), so downstream code created a 1×0 temp
   image (`IllegalArgumentException: Width (1) and height (0)`) or a zero-length
   `edges` array.
2. **Spurious AIOOBE at index 0.** On other runs the same call path threw
   `ArrayIndexOutOfBoundsException: Array index out of range: 0`, attributed by the
   (inlining-collapsed) stack trace to the `coords[3] = coords[5] = ...` store in
   `transformImage` — an array freshly allocated as `new double[6]`, so the
   attribution cannot be literal; it points at the adjacent inlined transform call.
3. **Correct results from direct callers.** The identical `AffineTransform.transform`
   call, made from a fresh probe method with the same matrices, produced exactly
   correct points, both in-place and with separate source/destination arrays.

The upstream `AffineTransform.transform` implementation is textbook Java (per-state
loops with post-incremented offsets) and is correct when interpreted or when called
from the probe. The working hypothesis — **unproven** — is a JNode JIT miscompilation
triggered when the method is compiled/inlined in the `DrawImage` call chains
(repeated nested `drawImage` calls through `makeBufferedImage`, `copyImage`,
`scaleImage`, `ValidatePipe`). Which compiler (L1A JIT vs boot-image AOT) compiled
the affected methods in these boots was not determined.

An adjacent, *separate* bug found at the same time is **not** a miscompilation:
upstream `TransformHelper.Transform` is a native method and no native loops are
registered on JNode, so `TransformHelper.getFromCache(...)` returned null and
`renderImageXform` NPE'd on generic transformed `drawImage`. Fixed separately with
a Java `JNodeTransformHelper` (see "Shipped fix").

## Relevant code

| Location | Role |
|---|---|
| `DrawImage.java` (classlib_ai `core/src/openjdk/sun/sun/java2d/pipe/`) | Upstream `DrawImagePipe`. Three corner-transform sites were miscomputing; now scalar locals + degenerate-bounds guard (`@vm-specific`, classlib commit `de38d65b`, release `classlib-2026.12.20_01`) |
| `AffineTransform.java` (classlib_ai `core/src/openjdk/java/java/awt/geom/`, ~line 3137) | Upstream `transform(double[], int, double[], int, int)`; the per-state post-increment loops are the suspected miscompiled code. Unmodified |
| `core/src/core/org/jnode/vm/SoftByteCodes.java:371` | `throwArrayOutOfBounds(array, index)` — the observed AIOOBE message index is the real index argument (`new ArrayIndexOutOfBoundsException(index)`), so "index out of range: 0" means an access at index 0 on a zero-length (or wrongly-tracked) array |
| `gui/src/awt/org/jnode/awt/Sun2dGraphics.java` | Sun2D entry point; `noteFailure` diagnostics were extended (line numbers, 40 frames) because the default 16-frame, line-less traces were not actionable |
| `gui/src/awt/org/jnode/awt/java2d/loops/JNodeTransformHelper.java` | Java `TransformHelper` replacing the missing native one (separate bug, same investigation); scalar inverse mapping, no scratch arrays |
| `gui/src/awt/org/jnode/awt/SafeSunGraphics2D.java` | Failover wrapper that contained every failure above (snapshot → global disable → replay on legacy stack); useful safety net, but it also *masks* failures in naive probes (steps report OK after replay) |

## Evidence

All values measured in-guest (VirtualBox, entry 3, `cd-x86-lite` ISO) during the
2026-12-20 Sun2D default-on work. Source image for probes: solid-red 24×24
`BufferedImage`.

### Probe 1 — scaled 8-arg drawImage under a scale transform

`g.setTransform(scale(2,2)); g.drawImage(src, 0, 20, 24, 44, 0, 0, 24, 24, null)` on
`SafeSunGraphics2D`-wrapped graphics. Chain (with line numbers, after diagnostics
improvement):

```
IllegalArgumentException: Width (1) and height (0) cannot be <= 0
  at DrawImage.renderImageXform:489        (new BufferedImage(dx2-dx1, dy2-dy1, ...))
  at DrawImage.transformImage:268
  at DrawImage.scaleImage:770
  at DrawImage.copyImage:94
```

Temporary debug print in `renderImageXform` showed the computed transform was sane
but the bounds were not:

```
tx = AffineTransform[[2.0, 0.0, 0.0], [0.0, 2.0, 40.0]]   sx1,sy1,sx2,sy2 = 0,0,24,24
expected dest bounds: (0,40) .. (48,88)
actual:               dx1=0 dy1=40 dx2=1 dy2=40
```

A flip transform (`translate(150,30) ∘ scale(-1,1)`, expected x∈[126,150],
y∈[30,54]) similarly collapsed to `dx1=dx2=150, dy1=dy2=30` — as if only the first
corner had been transformed and the rest read back near-origin values.

### Probe 2 — the same transform from a direct caller (correct)

From the probe's `main` method, `AffineTransform.getScaleInstance(2,2)` then
`translate(0,20)` (identical matrix), transforming `{0,0, 24,0, 0,24, 24,24}`:

```
in-place:   0.0 40.0 48.0 40.0 0.0 88.0 48.0 88.0
separate:   0.0 40.0 48.0 40.0 0.0 88.0 48.0 88.0
```

Both aliasing modes correct. The separate-array variant was **not** retested inside
`DrawImage` after this, so aliasing as the trigger is neither confirmed nor excluded
for the in-context case.

### Probe 3 — Nimbus boot failure (the original symptom)

`startawt` → Nimbus button background → `ImageScalingHelper.drawChunk` →
`SunGraphics2D.drawImage` → `ValidatePipe.scaleImage` → `DrawImage.scaleImage` →
`DrawImage.transformImage` threw
`ArrayIndexOutOfBoundsException: Array index out of range: 0`. With the failover
wrapper this presented only as `SUN2D disabled after failure: ...` in the boot log;
the desktop itself recovered by replaying on the legacy stack.

### Probe 4 — helper-method variant also failed

Replacing the three `tx.transform(coords, ...)` sites with a private static helper
`transformCorners(tx, coords, n)` (plain indexed loop over matrix-getter scalars,
in-place on the scratch array) did **not** fix it: failure moved to `transformImage`
at the `coords[3] = coords[5] = ...` line with the same AIOOBE at index 0, and a debug
print as the helper's first statement never executed — consistent with the helper
being inlined and the fault occurring in the inlined body with call-site attribution,
or with the scratch-array allocation/length tracking itself being miscompiled. This
was not fully distinguished.

### Probe 5 — scalar locals (fix, verified)

Computing the corners as scalar locals (no scratch array, no
`transform(double[])` call) at all three sites fixed every failing case:

- `transformImage` (translate/scale optimisation path): corners `(0,0)`,
  `(imgw,imgh)` through extraAT, +x/+y, then through `sg.transform` — all scalar.
- `transformImage` (rectilinear test): corners `(0,0)`, `(w,h)`, `(0,h)` as scalars;
  the `coords[]` array for `tryCopyOrScale` is built from the scalars only afterwards.
- `renderImageXform`: four corners as scalars, min/max via `Math.min/Math.max`
  chains; plus a guard returning early on zero/negative destination size.

Verification: unwrapped-delegate probe steps (scaled, tiny, AffineTransform-xform,
zero-width, 8-arg, translated, scaled-transform, flip) all pass against the raw
`SunGraphics2D` with no exceptions and plausible ink coverage; `startawt` Nimbus
desktop paints with **zero** `SUN2D disabled` failovers; gui JUnit 11/11. Shipped as
classlib `de38d65b` (scalar corners + guard, marked `@vm-specific`) in release
`classlib-2026.12.20_01`, OS commit `81575f4a916`.

## The pattern that breaks

Upstream `DrawImage` computes transformed corners into a scratch `double[]` and
calls `AffineTransform.transform(src, 0, dst, 0, n)` with `src == dst`. The
`APPLY_SCALE | APPLY_TRANSLATE` loop body is:

```java
while (--numPts >= 0) {
    dstPts[dstOff++] = M00 * srcPts[srcOff++] + M02;
    dstPts[dstOff++] = M11 * srcPts[srcOff++] + M12;
}
```

Correct Java; correct when run from direct callers on JNode; corrupt when the same
bytecode executes inside the `DrawImage` chains. The three affected call sites were
in `transformImage` (two overloads) and `renderImageXform`.

## Diagnostic lessons (reusable)

- **`SafeSunGraphics2D`-style failover wrappers hide failures.** Probe steps reported
  OK because the operation was replayed on the fallback stack. Unwrap the delegate
  (reflection on the private field) to observe the raw behaviour.
- **16-frame, line-less stack traces are not enough.** `Sun2dGraphics.noteFailure`
  now prints 40 frames with `:line`. The line numbers were decisive (e.g.
  `renderImageXform:489`).
- **Attribution under inlining is approximate.** A frame pointing at a plain array
  store (`coords[3] = ...`) with `AIOOBE index 0` really meant "the inlined callee at
  the adjacent call site". Treat the reported line as ±a few lines around an inlined
  call.
- **`ArrayIndexOutOfBoundsException: Array index out of range: 0` is a real index-0
  access** (see `SoftByteCodes.throwArrayOutOfBounds`), i.e. some array was empty or
  its tracked length was 0 at the access — not a formatting artifact.
- **Cold vs hot matters.** The same source-level operation behaved differently from
  a fresh probe method (few calls) vs. inside repeatedly-invoked drawing chains with
  nested `drawImage` recursion (`makeBufferedImage` → `drawImage` → …). When a bug
  smells like miscompilation, test the identical call from a trivial direct caller as
  the control.

## Untried levers (for whoever picks this up)

- `@org.vmmagic.pragma.NoOptCompilePragma` on `AffineTransform.transform(double[], ...)`
  or on the `DrawImage` methods ("skip optimization passes for this method"). Never
  tested against this bug; the scalar rewrite made it unnecessary for `DrawImage`,
  but other callers of `transform(double[], ...)` may still be exposed.
- `@org.jnode.annotation.NoInline` on a helper was **not** tried (the helper variant
  tested was inlined; forcing no-inline remains a possible discriminator between
  "callee body miscompiled" vs "inlining interaction").
- Reproducing under explicit L1/L2 selection (`tests/l2oracle/`) to identify which
  backend miscompiles; the l2oracle census/guard methodology in
  `tests/l2oracle/AGENTS.md` is the right harness for that, and this case would make
  a good narrow guard candidate (scale+translate state, in-place, 3–4 points, from
  a hot loop).

## Gotchas

- The miscompilation is **call-site/context dependent for the same method**:
  `AffineTransform.transform` is not globally broken; it worked from the probe and
  broke from `DrawImage`. Do not "fix" it by rewriting `AffineTransform` wholesale
  without a repro that covers the hot path.
- A separate-array transform was verified correct only from the probe, never
  in-context; aliasing is not exonerated.
- Scratch-array corner computation appears elsewhere in classlib AWT
  (`sun.awt.image` helpers, `sun.java2d.pisces`); any of them is a suspect if similar
  degenerate-bounds symptoms appear.
- The degenerate-bounds guard in `renderImageXform` (`return` when dest
  width/height ≤ 0) is a safety net for legitimately collapsed transforms — upstream
  instead throws from the `BufferedImage` constructor. With correct scalar corners
  it should rarely fire.
- `TransformHelper` being native-only was a second, independent blocker in the same
  code path; do not conflate "helper null" NPEs with the bounds miscompilation.

## Shipped fix

- classlib_ai `de38d65b`: scalar corner computation at the three `DrawImage` sites +
  degenerate-bounds guard, marked `@vm-specific`; released as `classlib-2026.12.20_01`.
- jnode_ai `81575f4a916`: `JNodeTransformHelper` (Java replacement for the native
  `TransformHelper`), `jnode.graphics.sun2d` default-on, `noteFailure` diagnostics
  with line numbers / 40 frames.
- jnode_ai `d98f21aa5a2`: classlib pin bumped to `classlib-2026.12.20_01`.

## Postscript 2026-12-20 (same day): default-on reverted

With the fixes above, default-on no longer crashed (`startawt` Nimbus desktop: zero
`SUN2D disabled` failovers), but the desktop regressed badly in day-to-day use:

- **VESA repaint barely usable.** `SafeSunGraphics2D` snapshots the whole image
  (`getRGB`/`setRGB` of the full raster) around *every* painting operation while the
  Sun delegate is live. Swing paints components into `BufferedImage` buffers
  constantly, so each op paid two full-image copies.
- **Peculiar text rendering.** Sun2D/Pisces text visibly differed from the legacy TTF
  renderer (earlier probes already showed rasterizer-level pixel differences vs. the
  default stack; on the real desktop this reads as "peculiar" glyphs).

`jnode.graphics.sun2d` default was reverted to opt-in (unset = disabled). The scalar
corner fix, the degenerate-bounds guard and `JNodeTransformHelper` stay — they only
affect the Sun2D path, which is now off by default again. Re-enable by default only
after the snapshot cost is addressed (e.g. snapshot only around risky ops, or drop
snapshots once confidence is high) and the Sun2D text appearance is understood.

## Addendum 2026-12-27: popup leftover strip over the taskbar

After the first popup (start menu) is dismissed, a 1px dark line
(row 565, the popup's bottom row over the taskbar top border,
x = popup width) remains. Measured in-guest: popup bounds
(0,435,123,131); desktop pane height 564, so rows 564-565 lie
below the desktop over the taskbar. The pre-existing hide handler
repaints only the desktop (clipped to desktop bounds). Damage
rects from getBounds() at hide time may also already be shrunk.

Attempts:
- Desktop + root-pane repaint (deferred via invokeLater): repaints
  row 564 but hierarchy paint still loses row 565.
- RM-mediated repaint of the taskbar child in its own coords:
  same loss (row 565 unchanged).
RepaintManager/hierarchy paint appears to drop the last row of a
child whose top is at the clip boundary (legacy SurfaceGraphics2D
create/clipRect chain). Direct child paint with peer graphics
clears row 565 but corrupts subsequent taskbar painting (blank
taskbar) in this VM, with or without dispose - not viable.

Resolved: the missing piece was last-shown-bounds tracking
(shown/moved/resized listeners; getBounds() at hide time may
already be reset/shrunk, so the damage rect missed the bottom
rows). With correct bounds, the deferred root-pane repaint
alone clears the strip (row 565 white again, desktop healthy).
Direct child painting also clears it but corrupts subsequent
taskbar painting in this VM (blank taskbar even without
dispose) - not used.
