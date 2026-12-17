package com.joecell.adobepdf

import java.net.URI

/** Small pure validation helpers shared by PDF editor operations and unit tests. */
internal object PdfEditorValidation {
    fun requirePageNumberOptions(firstNumber: Int, prefix: String, suffix: String, fontSize: Float) {
        require(firstNumber >= 0) { "Starting page number cannot be negative." }
        require(prefix.length <= 32 && suffix.length <= 32) { "Page-number prefix and suffix must be 32 characters or fewer." }
        require(fontSize.isFinite() && fontSize in 6f..24f) { "Font size must be between 6 and 24 points." }
    }

    fun requirePageIndex(pageIndex: Int, pageCount: Int) {
        require(pageCount > 0 && pageIndex in 0 until pageCount) { "Page not found." }
    }

    /** Validate a half-open character range against the exact extracted page text. */
    fun requireTextRange(start: Int, end: Int, textLength: Int) {
        require(textLength >= 0 && start >= 0 && end > start && end <= textLength) {
            "The selected text range is no longer valid. Select the text again."
        }
    }

    fun requireNormalizedPoint(x: Float, y: Float) {
        require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f) {
            "Position must be between 0 and 100 percent."
        }
    }

    fun requireNormalizedRectangle(left: Float, top: Float, width: Float, height: Float) {
        require(left.isFinite() && top.isFinite() && width.isFinite() && height.isFinite() &&
            left in 0f..1f && top in 0f..1f && width > 0f && height > 0f &&
            left + width <= 1.001f && top + height <= 1.001f) {
            "Redaction area must fit inside the page."
        }
    }

    fun requireHttpUrl(value: String) {
        val parsed = runCatching { URI(value.trim()) }.getOrNull()
        require(parsed != null &&
            (parsed.scheme.equals("https", true) || parsed.scheme.equals("http", true)) &&
            !parsed.host.isNullOrBlank()) { "Enter a valid http or https URL." }
    }

    fun requireSignatureStrokes(strokes: List<List<Pair<Float, Float>>>) {
        require(strokes.sumOf { it.size } >= 2) { "Draw a signature first." }
        require(strokes.all { stroke -> stroke.all { point ->
            point.first.isFinite() && point.second.isFinite() &&
                point.first in 0f..1f && point.second in 0f..1f
        } }) { "Signature coordinates are invalid." }
    }
}
