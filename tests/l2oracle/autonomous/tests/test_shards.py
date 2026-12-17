#!/usr/bin/env python3
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
SHARD_LIST = ROOT / "tests" / "l2oracle" / "autonomous" / "tools" / "shard_list.py"
SUMMARIZE = ROOT / "tests" / "l2oracle" / "autonomous" / "tools" / "summarize_shards.py"


class ShardToolsTest(unittest.TestCase):
    def test_shard_list_is_deterministic_and_bounded(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            classes = tmp / "classes.txt"
            classes.write_text("a.A\nb.B\nc.C\nd.D\ne.E\n", encoding="utf-8")
            rc = subprocess.call([sys.executable, str(SHARD_LIST), "--classes", str(classes),
                                  "--out", str(tmp / "work"), "--size", "2"])
            self.assertEqual(0, rc)
            self.assertEqual("3\n", (tmp / "work" / "count.txt").read_text())
            self.assertEqual("a.A\nb.B\n", (tmp / "work" / "classes-000.txt").read_text())
            self.assertEqual("c.C\nd.D\n", (tmp / "work" / "classes-001.txt").read_text())
            self.assertEqual("e.E\n", (tmp / "work" / "classes-002.txt").read_text())

    def test_summary_keeps_failed_shards_visible(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            for name, status in (("shard-000", "PASS"), ("shard-001", "FAIL")):
                directory = tmp / name
                directory.mkdir()
                verdict = {"requested": 2, "results": 2, "status": status,
                           "problems": [] if status == "PASS" else ["bad"]}
                (directory / "verdict.json").write_text(json.dumps(verdict), encoding="utf-8")
            rc = subprocess.call([sys.executable, str(SUMMARIZE), str(tmp)])
            self.assertEqual(1, rc)
            report = json.loads((tmp / "summary.json").read_text())
            self.assertEqual(4, report["requested"])
            self.assertEqual(4, report["results"])
            self.assertEqual(1, report["failed_shards"])
            self.assertEqual("FAIL", report["status"])


if __name__ == "__main__":
    unittest.main()
