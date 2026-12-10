#!/usr/bin/env python3
"""Summarise flaky-lab runs from Surefire XML reports.

Usage: python3 .github/scripts/flaky_summary.py [report dir ...]   (default: target/surefire-reports)

Writes a markdown table to $GITHUB_STEP_SUMMARY when it is set, otherwise to stdout.
Flakes and failures are reported, never fatal. Exit 1 only when the lab itself is broken:
no TEST-*.xml at all (for example a compile error), or no flaky-lab test in them
(for example a broken -Dgroups / excludedGroups setup).
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

CATEGORIES = {
    "HoldExpiryTimingFlakyTest": "Timing",
    "SharedBookingOrderFlakyTest": "Test order",
    "CallbackConfirmationAsyncFlakyTest": "Async",
    "HoldEndDateTimeZoneFlakyTest": "Time zone",
    "PaymentAttemptsOrderFlakyTest": "Unordered SQL",
}
FAILED = {"failure", "error"}  # still failing after every rerun
FAILED_ATTEMPTS = {"flakyFailure", "flakyError", "rerunFailure", "rerunError"}  # one element per failed attempt


def main(dirs):
    files = [f for d in dirs for f in glob.glob(os.path.join(d, "**", "TEST-*.xml"), recursive=True)]
    if not files:
        print(f"No TEST-*.xml under {', '.join(dirs)}: the lab did not run.", file=sys.stderr)
        return 1

    stats = {}  # (class, method) -> [runs, fails, passes]
    for path in files:
        for case in ET.parse(path).getroot().iter("testcase"):
            cls = case.get("classname", "").rsplit(".", 1)[-1]
            if cls not in CATEGORIES:
                continue
            children = {child.tag for child in case}
            if "skipped" in children:
                continue
            # Repetitions ("name()[3]") count as runs of one test.
            method = re.sub(r"\[\d+\]$", "", case.get("name", ""))
            failed = bool(children & FAILED)
            fails = sum(1 for child in case if child.tag in FAILED_ATTEMPTS) + (1 if failed else 0)
            passes = 0 if failed else 1
            s = stats.setdefault((cls, method), [0, 0, 0])
            s[0] += fails + passes
            s[1] += fails
            s[2] += passes

    if not stats:
        print("No flaky-lab test in the reports: check -Dgroups and excludedGroups.", file=sys.stderr)
        return 1

    lines = ["## Flaky-test lab", "", "| Test | Category | Runs | Fails | Flaky |", "|---|---|---|---|---|"]
    for (cls, method), (runs, fails, passes) in sorted(stats.items(), key=lambda kv: CATEGORIES[kv[0][0]]):
        flaky = "yes" if fails and passes else "no"
        lines.append(f"| {cls}.{method} | {CATEGORIES[cls]} | {runs} | {fails} | {flaky} |")
    lines.append("")
    lines.append("Flaky = failed at least once and passed at least once. Runs count every attempt, including reruns.")
    table = "\n".join(lines) + "\n"

    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(table)
    print(table)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:] or ["target/surefire-reports"]))
