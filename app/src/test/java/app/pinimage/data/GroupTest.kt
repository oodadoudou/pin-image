package app.pinimage.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupTest {
    private val groups = listOf(Group("1", "手", listOf("a", "b")), Group("2", "脸", listOf("c")))

    @Test fun `a file is in one group only`() {
        assertEquals(listOf(listOf("b"), listOf("c", "a")), groups.move(listOf("a"), "2").map { it.uris })
    }

    @Test fun `without a target it leaves its group`() {
        assertEquals(listOf(listOf("a"), emptyList()), groups.move(listOf("b", "c"), null).map { it.uris })
    }
}
