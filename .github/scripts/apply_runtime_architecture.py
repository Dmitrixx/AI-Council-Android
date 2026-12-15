#!/usr/bin/env python3
"""Validate that bounded executors are committed in MainActivity; never patch source during CI."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"

REQUIRED = (
    "private final ExecutorService pool = AppExecutors.background();",
    "private final ExecutorService councilWorkers = AppExecutors.council();",
    "private final ExecutorService searchWorkers = AppExecutors.search();",
    "private final ExecutorService ioPool = AppExecutors.io();",
    "new WebSearchService(searchWorkers,",
    "new CouncilExecutionEngine(councilWorkers)",
    "pool.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);",
    "storeToClose.close();",
)

def main() -> int:
    if not ACTIVITY.is_file():
        raise SystemExit("MainActivity.java is missing")
    source = ACTIVITY.read_text(encoding="utf-8")
    missing = [marker for marker in REQUIRED if marker not in source]
    if missing:
        raise SystemExit("Bounded executor architecture is not committed in MainActivity: " + repr(missing))
    print("Tracked MainActivity uses separate bounded executors and waits for them before closing Room.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
