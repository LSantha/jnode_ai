#!/usr/bin/env python3
"""Convert a Mauve `results.txt` (captured from the guest FAT image) into JUnit XML.

The guest runs each class as `mauve-plugin -c -q <class>`; with quiet mode each
invocation prints only:
  * `FAIL: <class>: <checkPoint> - <message> (number N)` for each failed check,
  * `Exception in <class` (followed by a stack trace) if the testlet threw,
  * one trailing `Tests passed: X, failed: Y` tally.

The results are written as one merged stream, so this script reconstructs the
per-class blocks by splitting on the tallies and maps them, in order, to the
class list that was fed to `make_fat_image.sh`.

Usage:
  junit_from_results.py <results.txt> <classes.txt> <out.xml>

Prints two lines:
  JUnit XML: <path> (<n> testcases, <f> failures, <e> errors)
  SUMMARY <n> <f> <e>
"""

import re
import sys


def esc(s):
    return (s.replace('&', '&amp;').replace('<', '&lt;')
             .replace('>', '&gt;').replace('"', '&quot;'))


def main(argv):
    if len(argv) != 4:
        sys.stderr.write(__doc__)
        return 2
    results_file, classes_file, junit_xml = argv[1], argv[2], argv[3]

    classes = []
    with open(classes_file, 'r', errors='replace') as f:
        for line in f:
            c = line.strip()
            if c and not c.startswith('#'):
                classes.append(c)

    blocks = []          # (passed, failed, failures[], errors[])
    cur_fail = []
    cur_err = []
    with open(results_file, 'r', errors='replace') as f:
        for raw in f:
            s = raw.strip()
            if s.startswith('FAIL: '):
                cur_fail.append(s)
            elif s.startswith('Exception in '):
                cur_err.append(s)
            elif s.startswith('Tests passed:'):
                m = re.match(r'Tests passed:\s*(\d+),\s*failed:\s*(\d+)', s)
                if m:
                    blocks.append((int(m.group(1)), int(m.group(2)),
                                   cur_fail, cur_err))
                    cur_fail = []
                    cur_err = []
    if cur_fail or cur_err:
        # Trailing block with no tally (e.g. the class hung).
        blocks.append((0, 0, cur_fail, cur_err))

    # Map blocks to classes by order; flag classes that produced no result.
    cases = []
    for i, cls in enumerate(classes):
        if i < len(blocks):
            _p, _f, fails, errs = blocks[i]
            cases.append((cls, fails, errs))
        else:
            cases.append((cls, [], ['ERROR: no result (class did not run or hung)']))
    for j in range(len(classes), len(blocks)):
        _p, _f, fails, errs = blocks[j]
        cases.append(('mauve-extra-%d' % j, fails, errs))

    total_tests = len(cases)
    total_fail = sum(len(c[1]) for c in cases)
    total_err = sum(len(c[2]) for c in cases)

    with open(junit_xml, 'w') as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n')
        f.write('<testsuite name="mauve32" tests="%d" failures="%d" errors="%d" time="0">\n'
                % (total_tests, total_fail, total_err))
        for name, fails, errs in cases:
            if fails or errs:
                f.write('  <testcase name="%s" time="0">\n' % esc(name))
                for fail in fails:
                    f.write('    <failure message="%s"/>\n' % esc(fail))
                for err in errs:
                    f.write('    <error message="%s"/>\n' % esc(err))
                f.write('  </testcase>\n')
            else:
                f.write('  <testcase name="%s" time="0"/>\n' % esc(name))
        f.write('</testsuite>\n')

    print('JUnit XML: %s (%d testcases, %d failures, %d errors)'
          % (junit_xml, total_tests, total_fail, total_err))
    print('SUMMARY %d %d %d' % (total_tests, total_fail, total_err))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
