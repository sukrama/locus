package dev.locus.feature.workspace

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Test
import kotlin.test.assertEquals

/** The long-press menu's placement: below its row when that fits, above it near the screen's bottom. */
class FileActionsTest {
    private val provider = AnchoredMenuPosition(marginPx = 48, gapPx = 24)
    private val window = IntSize(1080, 2400)
    private val menu = IntSize(700, 650)

    @Test
    fun `a row near the top opens the menu below it, right-aligned`() {
        val row = IntRect(left = 48, top = 300, right = 1032, bottom = 470)
        val at = provider.calculatePosition(row, window, LayoutDirection.Ltr, menu)
        assertEquals(470 + 24, at.y)
        assertEquals(1032 - 700 - 24, at.x)
    }

    @Test
    fun `a row near the bottom opens the menu directly above it`() {
        val row = IntRect(left = 48, top = 2100, right = 1032, bottom = 2270)
        val at = provider.calculatePosition(row, window, LayoutDirection.Ltr, menu)
        assertEquals(2100 - 24 - 650, at.y)
        assertEquals(1032 - 700 - 24, at.x)
    }
}
