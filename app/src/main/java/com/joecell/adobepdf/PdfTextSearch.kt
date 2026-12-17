package com.joecell.adobepdf

/** Pure, locale-independent substring search shared by the PDF reader and JVM tests. */
internal object PdfTextSearch {
    fun matches(text: String, term: String, pageIndex: Int, limit: Int): List<PdfSearchMatch> {
        require(limit >= 0)
        if (term.isEmpty() || limit == 0) return emptyList()
        val matches = mutableListOf<PdfSearchMatch>()
        var start = 0
        while (start < text.length && matches.size < limit) {
            val found = text.indexOf(term, startIndex = start, ignoreCase = true)
            if (found == -1) break
            val from = (found - 45).coerceAtLeast(0)
            val until = (found + term.length + 65).coerceAtMost(text.length)
            matches.add(PdfSearchMatch(pageIndex, text.substring(from, until).replace(Regex("\\s+"), " ").trim(), found))
            start = found + term.length
        }
        return matches
    }
}
