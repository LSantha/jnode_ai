#!/usr/bin/env python3
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
TOOL = ROOT / "tests" / "l2oracle" / "autonomous" / "tools" / "compare_results.py"


class CompareResultsTest(unittest.TestCase):
    def run_compare(self, classes, results, baseline_rows=None, allow_subset=False):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            classes_file = tmp / "classes.txt"
            results_file = tmp / "results.txt"
            baseline_file = tmp / "baseline.tsv"
            json_file = tmp / "verdict.json"
            text_file = tmp / "verdict.txt"
            classes_file.write_text("\n".join(classes) + "\n", encoding="utf-8")
            results_file.write_text(results, encoding="utf-8")
            baseline_file.write_text("\n".join(baseline_rows or []) + "\n", encoding="utf-8")
            command = [sys.executable, str(TOOL), "--classes", str(classes_file),
                       "--results", str(results_file), "--baseline", str(baseline_file),
                       "--json", str(json_file), "--text", str(text_file)]
            if allow_subset:
                command.append("--allow-baseline-subset")
            rc = subprocess.call(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            return rc, json.loads(json_file.read_text(encoding="utf-8"))

    def test_green_and_expected_failure_pass(self):
        results = """CI-MAUVE-START
Tests passed: 2, failed: 0
FAIL: example.Expected: check - bad (number 153)
Tests passed: 0, failed: 1
CI-MAUVE-END
"""
        baseline = ["example.Expected\tok\t0\t1\t-"]
        rc, summary = self.run_compare(["example.Green", "example.Expected"], results, baseline)
        self.assertEqual(0, rc, summary)
        self.assertEqual("PASS", summary["status"])

    def test_green_failure_is_rejected(self):
        results = """CI-MAUVE-START
FAIL: example.Green: check - bad (number 1)
Tests passed: 0, failed: 1
CI-MAUVE-END
"""
        rc, summary = self.run_compare(["example.Green"], results)
        self.assertEqual(1, rc)
        self.assertIn("expected green", summary["unexpected"][0])

    def test_changed_pass_fail_count_is_rejected(self):
        results = """CI-MAUVE-START
Tests passed: 1, failed: 1
CI-MAUVE-END
"""
        baseline = ["example.Expected\tok\t0\t1\t-"]
        rc, summary = self.run_compare(["example.Expected"], results, baseline)
        self.assertEqual(1, rc)
        self.assertIn("pass/fail 0/1 -> 1/1", summary["changed"][0])

    def test_same_count_different_checkpoint_is_rejected(self):
        results = """CI-MAUVE-START
FAIL: example.Expected: check - other (number 154)
Tests passed: 0, failed: 1
CI-MAUVE-END
"""
        baseline = ["example.Expected\tok\t0\t1\t153"]
        rc, summary = self.run_compare(["example.Expected"], results, baseline)
        self.assertEqual(1, rc)
        self.assertIn("154", summary["changed"][0])

    def test_missing_result_and_end_marker_are_rejected(self):
        rc, summary = self.run_compare(["example.Green"], "CI-MAUVE-START\n")
        self.assertEqual(1, rc)
        self.assertIn("example.Green", summary["missing"])
        self.assertIn("missing CI-MAUVE-END marker", summary["problems"])
        self.assertEqual("FAIL", summary["status"])

    def test_trailing_empty_checkpoint_field_is_valid(self):
        results = """CI-MAUVE-START
Tests passed: 0, failed: 1
CI-MAUVE-END
"""
        baseline = ["example.Expected\tok\t0\t1\t"]
        rc, summary = self.run_compare(["example.Expected"], results, baseline)
        self.assertEqual(0, rc, summary)

    def test_expected_exception_passes(self):
        results = """CI-MAUVE-START
Exception in example.Expected: boom
Tests passed: 1, failed: 0
CI-MAUVE-END
"""
        baseline = ["example.Expected\trunEX\t0\t0\t-"]
        rc, summary = self.run_compare(["example.Expected", "example.Green"], results, baseline)
        self.assertEqual(0, rc, summary)

    def test_baseline_subset_is_allowed_for_shards(self):
        results = """CI-MAUVE-START
Tests passed: 1, failed: 0
CI-MAUVE-END
"""
        baseline = ["example.Other\tok\t0\t1\t-"]
        rc, summary = self.run_compare(["example.Green"], results, baseline,
                                       allow_subset=True)
        self.assertEqual(0, rc, summary)
        self.assertEqual(0, summary["baseline_rule"])

    def test_baseline_entry_not_requested_is_rejected(self):
        results = """CI-MAUVE-START
Tests passed: 1, failed: 0
CI-MAUVE-END
"""
        baseline = ["example.Other\tok\t0\t1\t-"]
        rc, summary = self.run_compare(["example.Green"], results, baseline)
        self.assertEqual(1, rc)
        self.assertEqual(["example.Other"], summary["baseline_not_requested"])


if __name__ == "__main__":
    unittest.main()
