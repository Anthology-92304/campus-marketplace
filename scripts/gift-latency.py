"""Summarize the gift service's measurement window from stdin (no warm-up logs)."""
import json
import math
import re
import statistics
import sys
from collections import Counter

LINE = re.compile(
    r"request=\S+ operation=(/api/v1/gifts|claim/\d+|allocate/\d+) status=(\d{3}) elapsedMs=(\d+)"
)


def summarize(lines):
    groups = {name: [] for name in ("search", "claim", "allocate")}
    for line in lines:
        match = LINE.search(line)
        if match:
            op, status, elapsed = match.groups()
            group = "search" if op == "/api/v1/gifts" else op.split("/")[0]
            groups[group].append((int(status), int(elapsed)))

    report = {}
    for name, samples in groups.items():
        times = sorted(ms for code, ms in samples if 200 <= code < 300)
        failures = sum(code == 408 or code >= 500 for code, _ in samples)
        report[name] = {
            "total": len(samples),
            "success": len(times),
            "medianMs": statistics.median(times) if times else None,
            "p95Ms": times[math.ceil(len(times) * 0.95) - 1] if times else None,
            "rejections": Counter(code for code, _ in samples if 400 <= code < 500 and code != 408),
            "technicalFailures": failures,
            "technicalFailureRate": failures / len(samples) if samples else None,
        }
    return report


if __name__ == "__main__":
    print(json.dumps(summarize(sys.stdin), indent=2))
