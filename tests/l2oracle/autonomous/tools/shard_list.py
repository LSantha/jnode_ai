#!/usr/bin/env python3
"""Split an autonomous class list into deterministic bounded shard files."""

from pathlib import Path
import argparse
import sys


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--size", type=int, default=50)
    args = parser.parse_args(argv[1:])
    if args.size < 1:
        print("shard size must be positive", file=sys.stderr)
        return 2
    with Path(args.classes).open(encoding="utf-8", errors="replace") as f:
        names = [line.strip() for line in f if line.strip() and not line.startswith("#")]
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    for old in out.glob("classes-*.txt"):
        old.unlink()
    count = 0
    for start in range(0, len(names), args.size):
        chunk = names[start:start + args.size]
        path = out / ("classes-%03d.txt" % count)
        path.write_text("\n".join(chunk) + "\n", encoding="utf-8")
        count += 1
    (out / "count.txt").write_text("%d\n" % count, encoding="utf-8")
    print("%d shards, %d classes, size=%d" % (count, len(names), args.size))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
