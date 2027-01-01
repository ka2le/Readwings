package dev.kalle.leaf

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class ShelfPresentationTest {
    private val shared = "Tide Tables for the Outer Islands and the Narrow Channels Beyond the Breakwater — "
    private val spring = shared + "Spring Edition"
    private val winter = shared + "Winter Edition"
    private val differences = titleDifferences(listOf(winter, "Drift", spring, winter))

    @Test fun exposedSpinesUseTheSameBoundsAsInnerBooks() {
        fun spine(left: Float) = Placed(0, left, 68f, 337f, 68f, 229f, 1.57f, 0f)
        val right = spine(646f)
        val left = spine(-19f)
        for (x in listOf(679f, 681f, 713f)) assertTrue(right.contains(Offset(x, 820f), 989f, 28f))
        assertTrue(left.contains(Offset(29f, 820f), 989f, 28f))
        assertTrue(spine(160f).contains(Offset(194f, 820f), 989f, 28f))
        assertFalse(right.contains(Offset(645f, 820f), 989f, 28f))
        assertFalse(right.contains(Offset(714f, 820f), 989f, 28f))
        assertFalse(right.contains(Offset(681f, 651f), 989f, 28f))
    }

    @Test fun raisedCoverDoesNotCaptureTapsOnTheShelfOrItsShadow() {
        val cover = Placed(1, 264f, 192f, 282f, 60f, 192f, 0f, 1f)
        assertTrue(cover.contains(Offset(320f, 679f), 989f, 28f))
        assertFalse(cover.contains(Offset(320f, 962f), 989f, 28f))
    }

    @Test fun onlyCompleteLinesFitAboveTheReservedByline() {
        assertEquals(4, coverTitleLines(4, 184f) { (it + 1) * 36f })
        assertEquals(3, coverTitleLines(4, 184f) { (it + 1) * 50f })
        assertEquals(4, coverTitleLines(4, 200f) { (it + 1) * 50f })
        assertEquals(1, coverTitleLines(1, 184f) { 50f })
    }

    @Test fun collidingEditionsUseTheWholeDifferingWordOnSpinesAndNarrowCards() {
        for ((title, word) in listOf(spring to "Spring", winter to "Winter")) {
            val difference = differences.getValue(title)
            assertEquals("Tide…$word", editionLabel(title, difference) { it.length <= 11 })
            assertEquals("Tide…\n$word", editionLabel(title, difference) { it.lines().all { line -> line.length <= 8 } })
            assertEquals("Ti…$word", editionLabel(title, difference) { '\n' !in it && it.length <= 9 })
            assertEquals("Tide…$word", editionLabel(title, difference, middleEllipsis = true) { it.length <= 16 })
            assertEquals(title, editionLabel(title, difference, middleEllipsis = true) { it.length <= 30 })
            assertEquals("…$word", cardLastLine(title, 5, difference) { it.length <= 10 })
        }
    }

    @Test fun ordinaryEndingsAndAlreadyDistinctLabelsStayIntact() {
        val tail = winter.substring(5)
        assertEquals(tail, cardLastLine(winter, 5, differences[winter]) { it.length <= "…Winter Edition".length })
        assertEquals(tail, cardLastLine(winter, 5, null) { false })
        assertTrue(titleDifferences(listOf("The Glass Harbour", "The Glass Harbour")).isEmpty())
        val short = "North Pier"
        val visible = titleDifferences(listOf(short, "North Star")).getValue(short)
        assertEquals(short, editionLabel(short, visible) { it.length <= 10 })
        assertEquals(short, editionLabel(short, visible) { it.length <= 8 })
    }

    @Test fun aShorterVolumeNumberDoesNotGetReplacedByTheCommonSuffix() {
        val one = shared + "Volume 1 Edition"
        val twelve = shared + "Volume 12 Edition"
        val volumes = titleDifferences(listOf(one, twelve))
        assertEquals("Tide…1", editionLabel(one, volumes.getValue(one)) { it.length <= 11 })
        assertEquals("Tide…12", editionLabel(twelve, volumes.getValue(twelve)) { it.length <= 11 })
    }
}
