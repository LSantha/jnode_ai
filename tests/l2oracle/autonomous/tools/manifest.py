#!/usr/bin/env python3
"""Write a machine-readable autonomous-shard provenance and verdict manifest."""

from pathlib import Path
import argparse
import datetime
import hashlib
import json
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[4]


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def properties(path):
    result = {}
    if not path or not Path(path).is_file():
        return result
    for raw in Path(path).read_text(encoding="utf-8", errors="replace").splitlines():
        if "=" in raw:
            key, value = raw.split("=", 1)
            result[key] = value
    return result


def class_count(path):
    with Path(path).open(encoding="utf-8", errors="replace") as f:
        return sum(1 for raw in f if raw.strip() and not raw.startswith("#"))


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--iso", required=True)
    parser.add_argument("--classes", required=True)
    parser.add_argument("--baseline")
    parser.add_argument("--verdict", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--hypervisor", required=True)
    parser.add_argument("--runner-rc", required=True, type=int)
    parser.add_argument("--compare-rc", required=True, type=int)
    args = parser.parse_args(argv[1:])
    artifact = Path(args.iso + ".artifact")
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT,
                                     text=True).strip()
    dirty = bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT,
                                         text=True).strip())
    verdict = {}
    if Path(args.verdict).is_file():
        verdict = json.loads(Path(args.verdict).read_text(encoding="utf-8"))
    manifest = {
        "schema": "jnode-l2-autonomous-v1",
        "created_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "source_commit": commit,
        "source_dirty": dirty,
        "iso": str(Path(args.iso).resolve()),
        "iso_sha256": sha256(args.iso),
        "artifact": properties(artifact),
        "classes": str(Path(args.classes).resolve()),
        "classes_sha256": sha256(args.classes),
        "class_count": class_count(args.classes),
        "baseline": str(Path(args.baseline).resolve()) if args.baseline else None,
        "baseline_sha256": sha256(args.baseline) if args.baseline else None,
        "hypervisor": args.hypervisor,
        "runner_rc": args.runner_rc,
        "compare_rc": args.compare_rc,
        "verdict": verdict,
    }
    Path(args.output).write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n",
                                 encoding="utf-8")
    print("manifest: %s (%d classes, verdict=%s)" %
          (args.output, manifest["class_count"], verdict.get("status", "MISSING")))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
