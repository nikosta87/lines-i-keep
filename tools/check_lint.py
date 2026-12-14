"""Reject unreviewed Android Lint findings in both build variants."""

from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
failures = []
for variant in ("debug", "release"):
    report = root / f"app/build/reports/lint-results-{variant}.xml"
    for issue in ET.parse(report).findall("issue"):
        kind = issue.get("id")
        message = issue.get("message")
        print(f"{variant} {kind} {message}")
        if issue.get("severity") == "Warning":
            # Keep version discovery visible without breaking existing releases overnight.
            if kind in {"GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion"}:
                continue
        failures.append(kind)
if failures:
    raise SystemExit("Unreviewed lint issues: " + ", ".join(failures))
