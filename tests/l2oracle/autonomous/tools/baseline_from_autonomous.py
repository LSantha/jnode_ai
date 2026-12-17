#!/usr/bin/env python3
"""Create an outcome baseline from one autonomous mauve result file."""

from pathlib import Path
import argparse
import importlib.util
import sys

ROOT = Path(__file__).resolve().parents[4]
TOOL = ROOT / "tests" / "l2oracle" / "autonomous" / "tools" / "compare_results.py"
SPEC = importlib.util.spec_from_file_location("compare_results", TOOL)
COMPARE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(COMPARE)


def read_names(path):
    with Path(path).open(encoding="utf-8", errors="replace") as f:
        return [line.strip() for line in f if line.strip() and not line.startswith("#")]


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", required=True)
    parser.add_argument("--results", required=True)
    parser.add_argument("--only", help="optional class list to include")
    parser.add_argument("--source", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args(argv[1:])
    classes = read_names(args.classes)
    selected = set(read_names(args.only)) if args.only else set(classes)
    results, missing, extras, has_start, has_end = COMPARE.parse_results(args.results, classes)
    if missing or extras or not has_start or not has_end:
        print("incomplete baseline: missing=%s extras=%d start=%s end=%s" %
              (missing, len(extras), has_start, has_end), file=sys.stderr)
        return 2
    lines = ["# Autonomous mauve outcome baseline.",
             "# Source: %s" % args.source,
             "# name\ttag\tpass\tfail\tcheckpoints (comma-separated; '-' means not populated)"]
    for name in classes:
        if name not in selected:
            continue
        actual = results[name]
        tag = "runEX" if actual["tag"] == "EX" else "ok"
        checkpoints = ",".join(sorted(actual["checkpoints"], key=lambda x: (len(x), x)))
        lines.append("%s\t%s\t%d\t%d\t%s" %
                     (name, tag, actual["pass"], actual["fail"], checkpoints))
    Path(args.out).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("wrote %s: %d outcomes" % (args.out, len(selected)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
