#!/usr/bin/env python3
"""Compare autonomous mauve results with green rules and a narrow baseline."""

from pathlib import Path
import argparse
import json
import re
import sys

TALLY = re.compile(r"Tests passed:\s*(\d+),\s*failed:\s*(\d+)")
NUMBER = re.compile(r"\(number\s+(\d+)\)")
EXCEPTION_CLASS = re.compile(
    r"^Exception in\s+<?([A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*)")


def read_classes(path):
    with Path(path).open(encoding="utf-8", errors="replace") as f:
        return [line.strip() for line in f if line.strip() and not line.startswith("#")]


def read_baseline(path):
    records = {}
    if not path:
        return records
    with Path(path).open(encoding="utf-8", errors="replace") as f:
        for raw in f:
            line = raw.rstrip("\r\n")
            if not line.strip() or line.startswith("#"):
                continue
            parts = line.split("\t")
            if len(parts) != 5:
                raise ValueError("baseline row needs 5 tab-separated fields: " + line)
            name, tag, passed, failed, checkpoints = parts
            if tag not in ("ok", "runEX", "loadEX", "forceEX"):
                raise ValueError("invalid baseline tag for %s: %s" % (name, tag))
            records[name] = {
                "tag": tag,
                "pass": int(passed),
                "fail": int(failed),
                # '-' means not yet populated; an empty field means no FAIL IDs.
                "checkpoints": None if checkpoints == "-" else set(filter(None, checkpoints.split(","))),
            }
    return records


def failure_id(text):
    match = NUMBER.search(text)
    if match:
        return match.group(1)
    return re.sub(r"\s+", " ", text.strip())


def parse_results(path, classes):
    text = Path(path).read_text(encoding="utf-8", errors="replace")
    has_start = "CI-MAUVE-START" in text
    has_end = "CI-MAUVE-END" in text
    blocks = []
    failures, errors = [], []
    errors_by_class = {}
    for raw in text.splitlines():
        line = raw.strip()
        if line.startswith("FAIL: "):
            failures.append(line)
        elif line.startswith("Exception in "):
            match = EXCEPTION_CLASS.match(line)
            if match and match.group(1) in classes:
                errors_by_class.setdefault(match.group(1), []).append(line)
            else:
                errors.append(line)
        else:
            match = TALLY.match(line)
            if match:
                blocks.append({"pass": int(match.group(1)), "fail": int(match.group(2)),
                               "failures": failures, "errors": errors})
                failures, errors = [], []
    if failures or errors:
        blocks.append({"pass": 0, "fail": 0, "failures": failures, "errors": errors})
    results = {}
    missing = []
    block_index = 0
    for index, name in enumerate(classes):
        named_errors = errors_by_class.get(name, [])
        # Exception-only testlets often have no tally. When the remaining
        # blocks exactly match the remaining classes, do not consume one for
        # a named exception; otherwise this class also produced a tally.
        consume = not named_errors or len(blocks) - block_index >= len(classes) - index
        if not consume:
            block = {"pass": 0, "fail": 0, "failures": [], "errors": []}
        elif block_index < len(blocks):
            block = blocks[block_index]
            block_index += 1
        else:
            missing.append(name)
            continue
        all_errors = block["errors"] + named_errors
        results[name] = {
            "pass": block["pass"],
            "fail": block["fail"],
            "tag": "EX" if all_errors else "ok",
            "checkpoints": {failure_id(text) for text in block["failures"]},
            "errors": all_errors,
        }
    extras = blocks[block_index:]
    return results, missing, extras, has_start, has_end


def compare(classes, results, missing, extras, baseline):
    unexpected = []
    changed = []
    for name in classes:
        if name not in results:
            continue
        actual = results[name]
        expected = baseline.get(name)
        if expected is None:
            if actual["tag"] != "ok" or actual["fail"] != 0:
                unexpected.append("%s: expected green, got tag=%s pass=%d fail=%d errors=%d" %
                                  (name, actual["tag"], actual["pass"], actual["fail"],
                                   len(actual["errors"])))
            continue
        differences = []
        if expected["tag"] == "ok":
            if actual["tag"] != "ok":
                differences.append("expected ok, got EX")
        elif actual["tag"] == "ok":
            differences.append("expected %s, got ok" % expected["tag"])
        if actual["pass"] != expected["pass"] or actual["fail"] != expected["fail"]:
            differences.append("pass/fail %d/%d -> %d/%d" %
                               (expected["pass"], expected["fail"], actual["pass"], actual["fail"]))
        if expected["checkpoints"] is not None and actual["checkpoints"] != expected["checkpoints"]:
            differences.append("checkpoints %s -> %s" %
                               (sorted(expected["checkpoints"]), sorted(actual["checkpoints"])))
        if differences:
            changed.append("%s: %s" % (name, "; ".join(differences)))
    return unexpected, changed


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", required=True)
    parser.add_argument("--results", required=True)
    parser.add_argument("--baseline")
    parser.add_argument("--allow-baseline-subset", action="store_true",
                        help="allow a shard to contain only part of the baseline")
    parser.add_argument("--json", required=True)
    parser.add_argument("--text", required=True)
    args = parser.parse_args(argv[1:])
    try:
        classes = read_classes(args.classes)
        baseline = read_baseline(args.baseline)
        results, missing, extras, has_start, has_end = parse_results(args.results, classes)
    except (OSError, ValueError) as exc:
        print("compare_results: %s" % exc, file=sys.stderr)
        return 2
    unexpected, changed = compare(classes, results, missing, extras, baseline)
    baseline_missing = ([] if args.allow_baseline_subset
                        else sorted(set(baseline) - set(classes)))
    baseline_used = len(set(baseline).intersection(classes))
    problems = ([] if has_start else ["missing CI-MAUVE-START marker"])
    if not has_end:
        problems.append("missing CI-MAUVE-END marker")
    problems += (["missing result: " + name for name in missing] + unexpected + changed +
                ["extra result block: %d" % (index + 1) for index in range(len(extras))] +
                ["baseline entry not requested: " + name for name in baseline_missing])
    summary = {
        "requested": len(classes),
        "results": len(results),
        "green_rule": len(classes) - baseline_used,
        "baseline_rule": baseline_used,
        "missing": missing,
        "unexpected": unexpected,
        "changed": changed,
        "extra_blocks": len(extras),
        "baseline_not_requested": baseline_missing,
        "problems": problems,
        "status": "PASS" if not problems else "FAIL",
    }
    Path(args.json).write_text(json.dumps(summary, indent=2, sort_keys=True) + "\n",
                               encoding="utf-8")
    lines = ["Autonomous result comparison: %s" % summary["status"],
             "requested=%d results=%d green=%d baseline=%d" %
             (len(classes), len(results), len(classes) - baseline_used, baseline_used)]
    lines.extend(problems)
    Path(args.text).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:2] + problems[:20]))
    return 0 if not problems else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
