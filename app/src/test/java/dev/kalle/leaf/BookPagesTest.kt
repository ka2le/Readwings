package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class BookPagesTest {
    @Test fun pagesAccumulateAcrossUnequalSections() {
        val pages=BookPages(listOf(12,3,27))
        assertEquals(42,pages.total)
        assertEquals(13,pages.page(1,0))
        assertEquals(20,pages.page(2,4))
        assertEquals(1 to 0,pages.destination(12))
        assertEquals(2 to 26,pages.destination(41))
        assertNull(pages.destination(42))
    }
    @Test fun measuredPositionDrivesBookPercentage() {
        assertEquals(28f/93,Place(chapter=1,page=0,pages=31,chapters=3,bookPage=28,bookPages=93).fraction)
    }
    @Test fun partialCountsNeverMasqueradeAsBookPages() {
        val pages=BookPages(listOf(12,0,27))
        assertFalse(pages.ready); assertNull(pages.total); assertNull(pages.page(2,0)); assertEquals(2,pages.counted)
    }
}
