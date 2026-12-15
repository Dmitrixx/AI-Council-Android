#!/usr/bin/env python3
"""Verify the committed configurable PDF OCR feature; never patch sources during CI."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".")

FILES = {
    "policy": ROOT / "app/src/main/java/com/aicouncil/app/ocr/OcrInputPolicy.java",
    "processor": ROOT / "app/src/main/java/com/aicouncil/app/ocr/OcrDocumentProcessor.java",
    "activity": ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java",
    "policy_test": ROOT / "tools/desktop_smoke/src/com/aicouncil/app/ocr/OcrInputPolicySmokeTest.java",
    "processor_test": ROOT / "tools/desktop_smoke/src/com/aicouncil/app/ocr/OcrDocumentProcessorSmokeTest.java",
    "readme": ROOT / "README_RU.md",
}

def require(name: str, source: str, markers: tuple[str, ...]) -> None:
    missing = [marker for marker in markers if marker not in source]
    if missing:
        raise SystemExit(name + " is missing PDF OCR feature markers: " + repr(missing))

def main() -> int:
    missing_files = [str(path) for path in FILES.values() if not path.is_file()]
    if missing_files:
        raise SystemExit("Required OCR source/documentation missing: " + repr(missing_files))
    sources = {name: path.read_text(encoding="utf-8") for name, path in FILES.items()}

    require("OcrInputPolicy", sources["policy"], (
        "DEFAULT_MAX_PAGES = 5",
        "ABSOLUTE_MAX_PAGES = 20",
        "clampPageLimit(int requestedPages)",
        "pagesToProcess(int pageCount, int requestedPages)",
    ))
    require("OcrDocumentProcessor", sources["processor"], (
        "private final int maxPages",
        "input.maxPages",
        "OcrInputPolicy.clampPageLimit(requestedMaxPages)",
        "Input pdf(byte[] pdfBytes, String sourceName, String language, int maxPages)",
    ))
    require("MainActivity", sources["activity"], (
        "private int ocrPdfPageLimit()",
        "private void showOcrPdfPageLimitDialog(Button button)",
        'prefs.getInt("ocr_pdf_max_pages", 5)',
        'OcrDocumentProcessor.Input.pdf(fileBytes, displayName, "eng", ocrPdfPageLimit())',
        "OcrDocumentProcessor.Input.scannedPdf(pdfBytes, displayName, language, ocrPdfPageLimit())",
    ))
    require("OcrInputPolicySmokeTest", sources["policy_test"], (
        "invalid stored preference returns to safe default",
        "page preference is clamped at twenty",
    ))
    require("OcrDocumentProcessorSmokeTest", sources["processor_test"], (
        "PDF input accepts the explicit twenty-page preference",
        "legacy scanned-PDF input remains source-compatible",
    ))
    require("README_RU", sources["readme"], (
        "сканированных PDF",
        "первых пяти страниц",
        "увеличить его до 20",
    ))

    print("Tracked configurable PDF OCR (5/20 pages), input factories, UI and smoke tests verified; no files changed.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
