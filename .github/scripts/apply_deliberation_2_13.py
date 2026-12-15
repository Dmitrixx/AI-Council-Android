#!/usr/bin/env python3
"""Verify tracked directional disagreement and confidence checks without patching them."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
ENGINE = ROOT / "app/src/main/java/com/aicouncil/app/DeliberationIntelligence.java"
TEST = ROOT / "tools/desktop_smoke/src/com/aicouncil/app/DeliberationIntelligenceSmokeTest.java"

def require(label: str, source: str, markers: tuple[str, ...]) -> None:
    missing = [marker for marker in markers if marker not in source]
    if missing:
        raise SystemExit(label + " is missing markers: " + repr(missing))

def main() -> int:
    if not ENGINE.is_file() or not TEST.is_file():
        raise SystemExit("Deliberation intelligence or its smoke test is missing")
    engine = ENGINE.read_text(encoding="utf-8")
    test = TEST.read_text(encoding="utf-8")

    require("DeliberationIntelligence", engine, (
        "directionalConflicts(a.toLowerCase(Locale.ROOT), b.toLowerCase(Locale.ROOT), conflicts)",
        "private static void directionalConflicts(",
        "detectConfidence(a, b, conflicts)",
        "private static void detectConfidence(",
        "private static int extractConfidence(",
    ))
    require("DeliberationIntelligenceSmokeTest", test, (
        "flags confidence mismatch",
        "flags directional antonyms",
        "bare percents are not a confidence clash",
        "ukrainian direction markers clash",
    ))

    print("Tracked directional/confidence logic and regression cases verified; no files changed.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
