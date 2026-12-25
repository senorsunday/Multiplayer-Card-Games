package com.cardgames.app.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowLayoutTest {
    private fun hinge(vertical: Boolean, separating: Boolean) =
        if (vertical) FoldBounds(400.dp, 0.dp, 420.dp, 800.dp, isVertical = true, separating = separating)
        else FoldBounds(0.dp, 400.dp, 800.dp, 420.dp, isVertical = false, separating = separating)

    @Test
    fun sizeClassesChangeExactlyAtTheMaterialBreakpoints() {
        val widths = mapOf(
            599 to WidthClass.COMPACT, 600 to WidthClass.MEDIUM, 839 to WidthClass.MEDIUM, 840 to WidthClass.EXPANDED,
            1199 to WidthClass.EXPANDED, 1200 to WidthClass.LARGE, 1599 to WidthClass.LARGE, 1600 to WidthClass.EXTRA_LARGE
        )
        for ((w, expected) in widths) assertEquals("$w dp wide", expected, WindowLayout(w.dp, 800.dp).widthClass)
        val heights = mapOf(479 to HeightClass.COMPACT, 480 to HeightClass.MEDIUM, 899 to HeightClass.MEDIUM, 900 to HeightClass.EXPANDED)
        for ((h, expected) in heights) assertEquals("$h dp high", expected, WindowLayout(400.dp, h.dp).heightClass)
    }

    @Test
    fun navigationMovesToTheSideOnWideWindowsAndLandscapePhones() {
        assertFalse("portrait phone", WindowLayout(400.dp, 800.dp).useNavigationRail)
        assertTrue("landscape phone", WindowLayout(560.dp, 360.dp).useNavigationRail)
        assertFalse("tiny window", WindowLayout(400.dp, 360.dp).useNavigationRail)
        assertTrue("tablet", WindowLayout(700.dp, 1000.dp).useNavigationRail)
    }

    @Test
    fun aBookFoldSplitsTheScreenAndAHingeWithAGapIsAvoidedEvenWhenFlat() {
        val flat = WindowLayout(700.dp, 800.dp)
        assertFalse(flat.useTwoPanes)
        assertTrue(WindowLayout(840.dp, 800.dp).useTwoPanes)
        val book = flat.copy(fold = FoldInfo(FoldPosture.BOOK, hinge(vertical = true, separating = false)))
        assertTrue(book.useTwoPanes)
        assertNotNull(book.bookHinge)
        assertNull(book.tabletopHinge)

        fun open(separating: Boolean) = flat.copy(fold = FoldInfo(FoldPosture.FLAT, hinge(vertical = true, separating = separating)))
        assertNull("a seamless crease is ignored when open", open(separating = false).bookHinge)
        assertNotNull("a gap is not", open(separating = true).bookHinge)
    }

    @Test
    fun cardsStayLegibleAndFitTheHalfBelowATabletopHinge() {
        for (w in 320..2000 step 40) for (h in 320..1400 step 40) {
            val card = WindowLayout(w.dp, h.dp).tableCardSize
            assertTrue("$w x $h: ${card.width}", card.width >= 60.dp && card.width <= 128.dp)
            assertEquals(WindowLayout.CARD_ASPECT, card.height / card.width, 0.001f)
        }
        val tabletop = WindowLayout(800.dp, 800.dp, FoldInfo(FoldPosture.TABLETOP, hinge(vertical = false, separating = true)))
        assertNotNull(tabletop.tabletopHinge)
        assertNull(tabletop.bookHinge)
        assertTrue("fits in the 380 dp below the hinge", tabletop.tableCardSize.height <= 380.dp / 2)
    }

    @Test
    fun readingColumnsStopGrowingOnWideScreens() {
        assertEquals(500.dp, WindowLayout(500.dp, 800.dp).readableContentWidth)
        for (w in listOf(1100, 1500, 2400)) assertTrue("$w", WindowLayout(w.dp, 900.dp).readableContentWidth < w.dp)
    }
}
