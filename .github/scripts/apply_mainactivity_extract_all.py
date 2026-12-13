#!/usr/bin/env python3
"""Validate the complete tracked MainActivity source. No network fallback is permitted."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"

def main() -> int:
    if not ACTIVITY.is_file():
        raise SystemExit("MainActivity.java is missing from the repository")
    source = ACTIVITY.read_text(encoding="utf-8")
    size = len(source.encode("utf-8"))
    required = (
        "class MainActivity",
        "new CouncilExecutionEngine(",
        "new LocalDataStore(",
        "private void runCouncil()",
        "private void importMultipleMaterials()"
    )
    if size < 100000 or any(marker not in source for marker in required):
        raise SystemExit("MainActivity.java is incomplete; restore and commit the full source before building")
    print("MainActivity source verified (%d bytes); no external restore was attempted" % size)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
