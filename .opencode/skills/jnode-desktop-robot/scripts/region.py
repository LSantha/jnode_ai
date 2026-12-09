#!/usr/bin/env python3
"""Numeric checks on a JNode desktop screenshot.

The desktop's colours are the fastest element identifiers, so this tool works on
regions rather than pixels:

  # what is in this region?
  region.py shot.png 0 331 98 104
  # expect a single signature colour (an empty desktop area, a clean vacated rect)
  region.py shot.png 0 331 98 104 --expect desktop
  # how much of a signature colour is here (a rendered menu, a painted window)
  region.py shot.png 98 331 169 131 --count popupbg
  # where is a signature colour (a window that moved, a menu that opened)
  region.py shot.png 0 0 800 560 --bbox frame
  # identical to a baseline?
  region.py shot.png --diff baseline.png --region 98 331 169 131

Exit status is 0 only when an --expect/--diff assertion holds, so the recipes can
be used directly as test steps.
"""

import sys

import numpy as np
from PIL import Image

# Colour signatures of the JNode desktop (see SKILL.md).
SIGNATURES = {
    "desktop": (69, 54, 48),
    "popupbg": (238, 234, 232),
    "frame": (165, 89, 61),
    "white": (255, 255, 255),
    "black": (0, 0, 0),
}


def load(path):
    return np.asarray(Image.open(path).convert("RGB")).astype(int)


def region(a, x, y, w, h):
    return a[y:y + h, x:x + w]


def matching(reg, colour, tol):
    """Boolean mask of pixels within `tol` per channel of `colour`.

    jnode: the framebuffer repaint path introduces a +-1 LSB noise on some
    colours (a repainted desktop patch measures (68,53,47) where the original
    paint measured (69,54,48)), so exact equality is too strict for regions
    that were repainted during the test.
    """
    return np.all(np.abs(reg - np.array(colour)) <= tol, axis=2)


def count(reg, colour, tol=2):
    return int(matching(reg, colour, tol).sum())


def describe(name, reg, path, tol=2):
    colours = np.unique(reg.reshape(-1, 3), axis=0)
    parts = ["%s: %d distinct colours" % (name, len(colours))]
    for key, colour in SIGNATURES.items():
        n = count(reg, colour, tol)
        if n:
            parts.append("%s=%d" % (key, n))
    print("%s [%s]" % (" ".join(parts), path))
    return len(colours)


def main(argv):
    args = list(argv[1:])
    if not args or args[0].startswith("-"):
        print(__doc__.strip())
        return 2

    path = args.pop(0)
    expect = count_of = diff_base = box = None
    rect = None
    TOL = 2

    # an optional "X Y W H" region, before the options
    if len(args) >= 4 and all(a.lstrip("-").isdigit() for a in args[:4]):
        rect = tuple(int(args.pop(0)) for _ in range(4))

    while args:
        opt = args.pop(0)
        if opt == "--expect":
            expect = args.pop(0)
        elif opt == "--count":
            count_of = args.pop(0)
        elif opt == "--bbox":
            box = args.pop(0)
        elif opt == "--tol":
            TOL = int(args.pop(0))
        elif opt == "--exact":
            TOL = 0
        elif opt == "--diff":
            diff_base = args.pop(0)
        elif opt == "--region":
            rect = tuple(int(args.pop(0)) for _ in range(4))
        else:
            print("unknown option %r" % opt)
            return 2

    a = load(path)
    x, y, w, h = rect if rect else (0, 0, a.shape[1], a.shape[0])
    reg = region(a, x, y, w, h)
    name = "%s [%d,%d %dx%d]" % (path.split("/")[-1], x, y, w, h)
    describe(name, reg, path, TOL)

    ok = True
    if expect is not None:
        colour = SIGNATURES.get(expect)
        if colour is None:
            print("  unknown signature %r" % expect)
            return 2
        n = count(reg, colour, TOL)
        total = reg.shape[0] * reg.shape[1]
        uniform = n == total
        print("  expect %s: %d of %d px (%.1f%%)"
              % (expect, n, total, 100.0 * n / total))
        print("  RESULT: %s"
              % ("region is entirely %s" % expect if uniform
                 else "region is NOT entirely %s (%d of %d)" % (expect, n, total)))
        ok = uniform

    if count_of is not None:
        colour = SIGNATURES.get(count_of)
        if colour is None:
            print("  unknown signature %r" % count_of)
            return 2
        print("  RESULT: %d px of %s" % (count(reg, colour, TOL), count_of))

    if box:
        colour = SIGNATURES.get(box)
        if colour is None:
            print("  unknown signature %r" % box)
            return 2
        mask = matching(a, colour, TOL)
        if rect:
            sub = np.zeros(mask.shape, bool)
            sub[y:y + h, x:x + w] = mask[y:y + h, x:x + w]
            mask = sub
        ys, xs = np.nonzero(mask)
        if len(xs) == 0:
            print("  RESULT: %s not found" % box)
            ok = False
        else:
            print("  RESULT: %s bbox x=[%d..%d] y=[%d..%d] (%d px)"
                  % (box, xs.min(), xs.max(), ys.min(), ys.max(), len(xs)))

    if diff_base:
        b = load(diff_base)
        d = np.abs(region(b, x, y, w, h) - reg).max()
        print("  vs %s: maxdiff=%d" % (diff_base.split("/")[-1], d))
        ok = ok and d <= 1

    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))