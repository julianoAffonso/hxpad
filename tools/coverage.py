#!/usr/bin/env python3
"""Line coverage per source file, from the reports Kover writes.

  ./gradlew :core:koverXmlReport :app:koverXmlReportDebug
  tools/coverage.py                  the table
  tools/coverage.py --save FILE      the table, and its numbers kept in FILE
  tools/coverage.py --against FILE   the table beside the numbers kept before

The number is how many of a file's lines the tests ran, not how well they check them: use it to find code that
writes to the unit and that no test runs, not as a score to raise.
"""
import json
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPORTS = {"core": ROOT / "core/build/reports/kover/report.xml", "app": ROOT / "app/build/reports/kover/reportDebug.xml"}


def read():
    out = {}
    for module, path in REPORTS.items():
        if not path.exists():
            sys.exit(f"no report at {path}: run ./gradlew :core:koverXmlReport :app:koverXmlReportDebug")
        for package in ET.parse(path).getroot().iter("package"):
            for source in package.findall("sourcefile"):
                for counter in source.findall("counter"):
                    if counter.get("type") == "LINE":
                        covered = int(counter.get("covered"))
                        out[f"{module}/{source.get('name')}"] = [covered, covered + int(counter.get("missed"))]
    return out


def pct(c):
    return "    -" if not c or not c[1] else f"{100 * c[0] / c[1]:4.0f}%"


def main():
    now = read()
    before = None
    if "--against" in sys.argv:
        before = json.loads(Path(sys.argv[sys.argv.index("--against") + 1]).read_text())
    if "--save" in sys.argv:
        Path(sys.argv[sys.argv.index("--save") + 1]).write_text(json.dumps(now, indent=1, sort_keys=True))
    print(f"{'file':38} {'lines':>6} " + ("before   now" if before else "covered"))
    for name in sorted(now):
        c = now[name]
        print(f"{name:38} {c[1]:6} " + (f"{pct(before.get(name))}  {pct(c)}" if before else pct(c)))
    for module in REPORTS:
        def total(d):
            rows = [v for k, v in d.items() if k.startswith(module + "/")]
            return [sum(r[0] for r in rows), sum(r[1] for r in rows)]
        t = total(now)
        print(f"{module + ' in all':38} {t[1]:6} " + (f"{pct(total(before))}  {pct(t)}" if before else pct(t)))


if __name__ == "__main__":
    main()
