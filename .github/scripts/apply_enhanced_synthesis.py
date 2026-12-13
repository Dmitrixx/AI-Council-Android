#!/usr/bin/env python3
"""Validate coordinator synthesis wiring without fetching a fallback engine."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
ENGINE = ROOT / "app/src/main/java/com/aicouncil/app/CouncilExecutionEngine.java"

def main() -> int:
    if not ENGINE.is_file():
        raise SystemExit("CouncilExecutionEngine.java is missing")
    source = ENGINE.read_text(encoding="utf-8")
    if len(source.encode("utf-8")) < 20000:
        raise SystemExit("CouncilExecutionEngine.java is incomplete; external restore is disabled")
    if "CouncilAnalysisPolicy.buildCoordinatorOpening()" not in source:
        raise SystemExit("Coordinator opening policy is not integrated; add it to source before building")
    if "CouncilAnalysisPolicy.coordinatorEvidenceRules()" not in source:
        raise SystemExit("Coordinator evidence rules are not integrated")
    if "r.roles[3]" not in source:
        raise SystemExit("Dedicated fourth-slot coordinator is missing")
    print("Coordinator synthesis integration verified; no network fallback was used")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
