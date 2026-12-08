package com.joecell.adobepdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextObjectEditingTest {
    @Test fun acceptsExactlyOneMatchingStringInTjArray() {
        val array = COSArray().apply { add(COSString("Hello")) }
        assertTrue(isSingleStringTextArray(array, "Hello"))
    }

    @Test fun rejectsSplitStringsEvenWhenTheirJoinedTextMatches() {
        val array = COSArray().apply {
            add(COSString("Hel"))
            add(COSString("lo"))
        }
        assertFalse(isSingleStringTextArray(array, "Hello"))
    }

    @Test fun rejectsArraysContainingKerningAdjustments() {
        val array = COSArray().apply {
            add(COSString("Hel"))
            add(COSFloat(35f))
            add(COSString("lo"))
        }
        assertFalse(isSingleStringTextArray(array, "Hello"))
    }

    @Test fun rejectsDifferentTextAndEmptyArrays() {
        assertFalse(isSingleStringTextArray(COSArray().apply { add(COSString("Hello")) }, "World"))
        assertFalse(isSingleStringTextArray(COSArray(), ""))
    }
}
