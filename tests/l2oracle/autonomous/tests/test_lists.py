#!/usr/bin/env python3
from pathlib import Path
import subprocess
import sys
import unittest

ROOT = Path(__file__).resolve().parents[4]
LISTS = ROOT / "tests" / "l2oracle" / "autonomous" / "lists"
BASELINE = ROOT / "tests" / "l2oracle" / "autonomous" / "baselines" / "legacy-expected.tsv"
EXCLUSIONS = ROOT / "tests" / "l2oracle" / "autonomous" / "exclusions.tsv"
RESOURCE_STRESS = "gnu.testlet.java.util.logging.Logger.PR35974"


def read_list(path):
    with path.open(encoding="utf-8") as f:
        return {line.strip() for line in f if line.strip() and not line.startswith("#")}


class GeneratedListsTest(unittest.TestCase):
    def test_generator_check_is_clean(self):
        rc = subprocess.call([sys.executable,
                              str(ROOT / "tests" / "l2oracle" / "autonomous" / "tools" / "gen_lists.py"),
                              "--check"], cwd=ROOT)
        self.assertEqual(0, rc)

    def test_current_coverage_contract(self):
        legacy = read_list(LISTS / "legacy.txt")
        pr = read_list(LISTS / "pr.txt")
        full = read_list(LISTS / "full.txt")
        exceptions = read_list(LISTS / "legacy-exceptions.txt")
        self.assertEqual(165, len(legacy))
        self.assertEqual(593, len(pr))
        self.assertEqual(685, len(full))
        self.assertEqual(29, len(exceptions))
        self.assertTrue(legacy <= pr)
        self.assertTrue(pr <= full)
        self.assertTrue(exceptions <= legacy)
        self.assertNotIn(RESOURCE_STRESS, pr)
        self.assertIn(RESOURCE_STRESS, full)

    def test_resource_exclusion_is_explicit_and_pr_only(self):
        with EXCLUSIONS.open(encoding="utf-8") as f:
            rows = [line.split("\t") for line in f
                    if line.strip() and not line.startswith("#")]
        self.assertEqual(1, len(rows))
        testlet, scope, reason = rows[0]
        self.assertEqual(RESOURCE_STRESS, testlet)
        self.assertEqual("pr", scope)
        self.assertIn("L1A and L2", reason)
        self.assertIn("4 GiB", reason)

    def test_every_baseline_entry_is_an_exception(self):
        exceptions = read_list(LISTS / "legacy-exceptions.txt")
        baseline = set()
        with BASELINE.open(encoding="utf-8") as f:
            for raw in f:
                line = raw.strip()
                if line and not line.startswith("#"):
                    baseline.add(line.split("\t")[0])
        self.assertEqual(exceptions, baseline)


if __name__ == "__main__":
    unittest.main()
