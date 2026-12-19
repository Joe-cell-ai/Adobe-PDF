package com.joecell.adobepdf

/**
 * Locale-independent, bounded substring search over extracted page text.
 * Offsets are UTF-16 indices, matching Kotlin String and Android selection APIs.
 */
internal object PdfTextSearch {
    fun matches(text: String, term: String, pageIndex: Int, limit: Int): List<PdfSearchMatch> {
        require(pageIndex >= 0) { "Page index must not be negative." }
        require(limit >= 0) { "Result limit must not be negative." }
        if (term.isEmpty() || limit == 0 || text.isEmpty()) return emptyList()

        val results = ArrayList<PdfSearchMatch>(minOf(limit, 16))
        var cursor = 0
        while (cursor <= text.length - term.length && results.size < limit) {
            val found = text.indexOf(term, startIndex = cursor, ignoreCase = true)
            if (found < 0) break
            val from = (found - 45).coerceAtLeast(0)
            val until = (found + term.length + 65).coerceAtMost(text.length)
            val excerpt = text.substring(from, until)
                .replace(Regex("\\s+"), " ")
                .trim()
            results += PdfSearchMatch(pageIndex, excerpt, found)
            // Advance by the full term to avoid returning overlapping occurrences.
            cursor = found + term.length
        }
        return results
    }
}
