#!/usr/bin/env python3
"""Wire named bounded executors into the tracked full MainActivity source."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"

def replace_once(source: str, old: str, new: str, marker: str) -> str:
    if marker in source:
        return source
    if old not in source:
        raise SystemExit("MainActivity shape changed; cannot apply " + marker)
    return source.replace(old, new, 1)

def main() -> int:
    if not ACTIVITY.is_file():
        raise SystemExit("MainActivity.java is missing")
    source = ACTIVITY.read_text(encoding="utf-8")
    if len(source.encode("utf-8")) < 100000:
        raise SystemExit("MainActivity.java must be a complete version-controlled source file")

    source = replace_once(
        source,
        "private final ExecutorService pool = Executors.newFixedThreadPool(6);",
        "private final ExecutorService pool = AppExecutors.background();\n"
        "    private final ExecutorService councilWorkers = AppExecutors.council();\n"
        "    private final ExecutorService searchWorkers = AppExecutors.search();",
        "private final ExecutorService councilWorkers = AppExecutors.council();"
    )
    source = replace_once(
        source,
        "private final ExecutorService ioPool = Executors.newSingleThreadExecutor();",
        "private final ExecutorService ioPool = AppExecutors.background();",
        "private final ExecutorService ioPool = AppExecutors.background();"
    )
    source = replace_once(
        source,
        "new WebSearchService(pool, new WebSearchClient(), new WebPageFetchClient())",
        "new WebSearchService(searchWorkers, new WebSearchClient(), new WebPageFetchClient())",
        "new WebSearchService(searchWorkers,"
    )
    source = replace_once(
        source,
        "new CouncilExecutionEngine(pool)",
        "new CouncilExecutionEngine(councilWorkers)",
        "new CouncilExecutionEngine(councilWorkers)"
    )
    source = replace_once(
        source,
        "pool.shutdownNow(); ioPool.shutdownNow();",
        "pool.shutdownNow(); councilWorkers.shutdownNow(); searchWorkers.shutdownNow(); ioPool.shutdownNow();",
        "councilWorkers.shutdownNow(); searchWorkers.shutdownNow();"
    )
    ACTIVITY.write_text(source, encoding="utf-8")
    print("MainActivity wired to separate bounded background, council, search and IO executors")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
