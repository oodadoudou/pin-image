package app.pinimage.ui

import app.pinimage.ui.kit.Cell
import app.pinimage.ui.kit.breakLines
import org.junit.Assert.assertEquals
import org.junit.Test

class BreakLinesTest {
    private fun cells(vararg groups: Int) = groups.flatMapIndexed { index, size ->
        (if (index == 0) emptyList() else listOf(Cell(12, gap = true))) + List(size) { Cell(44) }
    }

    private fun sizes(groups: List<Cell>, room: Int) = breakLines(groups, room).map { line -> line.count { !groups[it].gap } }

    @Test
    fun `stays on one line when it fits`() = assertEquals(listOf(13), sizes(cells(5, 4, 4), 1000))

    @Test
    fun `breaks between groups first`() {
        assertEquals(listOf(5, 4, 4), sizes(cells(5, 4, 4), 300))
        assertEquals(listOf(5, 8), sizes(cells(5, 4, 4), 400))
    }

    @Test
    fun `a group wider than the line is split`() {
        assertEquals(listOf(6, 5), sizes(cells(8, 3), 270))
        assertEquals("no gap is left at the start of a line", listOf(0, 1), breakLines(listOf(Cell(12, gap = true), Cell(44), Cell(44)), 100).flatten().map { it - 1 })
    }
}
