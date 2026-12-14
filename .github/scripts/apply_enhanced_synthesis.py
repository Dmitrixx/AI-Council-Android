#!/usr/bin/env python3
"""Validate the tracked four-slot coordinator synthesis without a network fallback."""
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
    required = (
        "CouncilAnalysisPolicy.buildCoordinatorOpening()",
        "SynthesisProtocol.coordinatorBlock(",
        "StructuredClaimPolicy",
        "r.endpoints[3]",
        "r.roles[3]"
    )
    missing = [marker for marker in required if marker not in source]
    if missing:
        raise SystemExit("Four-slot coordinator synthesis is incomplete: " + ", ".join(missing))
    print("Coordinator opening, synthesis protocol and dedicated fourth slot verified; no network fallback used")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
