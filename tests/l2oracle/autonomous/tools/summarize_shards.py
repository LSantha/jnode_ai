#!/usr/bin/env python3
"""Aggregate per-shard autonomous verdicts without hiding failed shards."""

from pathlib import Path
import json
import sys


def main(argv):
    if len(argv) != 2:
        print("usage: summarize_shards.py <output-root>", file=sys.stderr)
        return 2
    root = Path(argv[1])
    shards = []
    requested = results = 0
    for shard_dir in sorted(root.glob("shard-*")):
        if not shard_dir.is_dir():
            continue
        name = shard_dir.name
        verdict_path = shard_dir / "verdict.json"
        verdict = {}
        if verdict_path.is_file():
            verdict = json.loads(verdict_path.read_text(encoding="utf-8"))
        requested += int(verdict.get("requested", 0))
        results += int(verdict.get("results", 0))
        shards.append({
            "shard": name,
            "requested": verdict.get("requested", 0),
            "results": verdict.get("results", 0),
            "status": verdict.get("status", "MISSING"),
            "problems": verdict.get("problems", ["missing verdict"]),
        })
    failed = [s for s in shards if s["status"] != "PASS"]
    report = {
        "schema": "jnode-l2-autonomous-shards-v1",
        "shards": shards,
        "shard_count": len(shards),
        "requested": requested,
        "results": results,
        "failed_shards": len(failed),
        "status": "PASS" if shards and not failed else "FAIL",
    }
    (root / "summary.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n",
                                       encoding="utf-8")
    lines = ["Autonomous shard summary: %s" % report["status"],
             "shards=%d requested=%d results=%d failed=%d" %
             (len(shards), requested, results, len(failed))]
    for shard in failed:
        lines.append("%s: %s" % (shard["shard"], "; ".join(shard["problems"][:8])))
    (root / "summary.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:2] + lines[2:22]))
    return 0 if report["status"] == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
