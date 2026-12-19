package com.joecell.adobepdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextSearchTest {
    @Test
    fun matchesCaseInsensitivelyAndKeepsPageOffsets() {
        val matches = PdfTextSearch.matches("Start. Adobe PDF Reader. adobe viewer.", "ADOBE", 2, 10)
        assertEquals(2, matches.size)
        assertEquals(2, matches[0].pageIndex)
        assertTrue(matches[0].excerpt.contains("Adobe PDF Reader"))
        assertEquals(7, matches[0].offset)
        assertTrue(matches[1].offset > matches[0].offset)
    }

    @Test
    fun emptyAndAbsentTermsReturnNoMatches() {
        assertTrue(PdfTextSearch.matches("text", "", 0, 20).isEmpty())
        assertTrue(PdfTextSearch.matches("text", "missing", 0, 20).isEmpty())
        assertTrue(PdfTextSearch.matches("", "text", 0, 20).isEmpty())
    }

    @Test
    fun respectsLimitAndDoesNotReturnOverlappingMatches() {
        assertEquals(2, PdfTextSearch.matches("foo foo foo foo", "foo", 0, 2).size)
        assertEquals(2, PdfTextSearch.matches("aaaa", "aa", 0, 10).size)
        assertTrue(PdfTextSearch.matches("foo", "foo", 0, 0).isEmpty())
    }

    @Test
    fun rejectsInvalidPageAndLimit() {
        val negativePage = runCatching { PdfTextSearch.matches("foo", "foo", -1, 1) }
        val negativeLimit = runCatching { PdfTextSearch.matches("foo", "foo", 0, -1) }
        assertTrue(negativePage.isFailure)
        assertTrue(negativeLimit.isFailure)
    }
}
