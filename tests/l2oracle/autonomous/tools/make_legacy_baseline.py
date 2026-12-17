#!/usr/bin/env python3
"""Build the reviewed legacy exception baseline from five noforce result files."""

from pathlib import Path
import argparse
import re
import sys

ROOT = Path(__file__).resolve().parents[4]
FAIL_RE = re.compile(r"^FAIL\s+\S+\s+#(\d+)")


def parse_file(path, records):
    current = None
    with path.open(encoding="utf-8", errors="replace") as f:
        for raw in f:
            line = raw.strip()
            if line.startswith("mauve|"):
                parts = line.split("|")
                if len(parts) < 3:
                    continue
                name, event = parts[1], parts[2]
                if event in ("loading", "running", "forcing"):
                    current = name
                    records.setdefault(name, {"tag": "ok", "pass": 0, "fail": 0,
                                              "checkpoints": set()})
                    continue
                if name not in records:
                    continue
                rec = records[name]
                if event.startswith("pass="):
                    rec["tag"] = "ok"
                    for field in parts[2:]:
                        if field.startswith("pass="):
                            rec["pass"] = int(field[5:])
                        elif field.startswith("fail="):
                            rec["fail"] = int(field[5:])
                elif event.startswith(("runEX:", "loadEX:", "forceEX:")):
                    rec["tag"] = event.split(":", 1)[0]
                    rec["pass"] = rec["fail"] = 0
                continue
            if current in records:
                match = FAIL_RE.match(line)
                if match:
                    records[current]["checkpoints"].add(match.group(1))


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", nargs=5, help="v1-v5 noforce result files")
    parser.add_argument("--out", required=True)
    parser.add_argument("--source", default="accepted legacy noforce results")
    args = parser.parse_args(argv[1:])
    exceptions = set()
    with (ROOT / "tests" / "l2oracle" / "autonomous" / "lists" /
          "legacy-exceptions.txt").open(encoding="utf-8") as f:
        for raw in f:
            line = raw.strip()
            if line and not line.startswith("#"):
                exceptions.add(line)
    records = {}
    for name in args.results:
        parse_file(Path(name), records)
    missing = sorted(exceptions - set(records))
    if missing:
        print("missing baseline records: " + ", ".join(missing), file=sys.stderr)
        return 1
    lines = ["# Expected outcomes for legacy testlets absent from fast/slow green lists.",
             "# Source: %s" % args.source,
             "# name\ttag\tpass\tfail\tcheckpoints (comma-separated; '-' means not yet populated)"]
    for name in sorted(exceptions):
        rec = records[name]
        checkpoints = (",".join(sorted(rec["checkpoints"], key=lambda x: int(x)))
                       if rec["checkpoints"] else "-")
        lines.append("%s\t%s\t%d\t%d\t%s" %
                     (name, rec["tag"], rec["pass"], rec["fail"], checkpoints))
    Path(args.out).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("wrote %s: %d expected outcomes" % (args.out, len(exceptions)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
