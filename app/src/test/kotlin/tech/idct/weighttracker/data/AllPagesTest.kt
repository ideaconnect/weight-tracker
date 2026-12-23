package tech.idct.weighttracker.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.data.health.allPages

class AllPagesTest {

    /** Three pages, ended by [last]; asked for a fourth it fails rather than going round. */
    private fun read(last: String?): List<Int> = runBlocking {
        val asked = mutableListOf<String?>()
        allPages { token ->
            asked += token
            check(asked.size <= 3) { "read past the last page: $asked" }
            when (token) {
                null -> listOf(1, 2) to "a"
                "a" -> listOf(3) to "b"
                else -> listOf(4) to last
            }
        }
    }

    @Test
    fun `reading ends at the last page on Android 14 and later`() {
        assertEquals(listOf(1, 2, 3, 4), read(last = null))
    }

    @Test
    fun `reading ends at the last page on Android 13 and older`() {
        assertEquals(listOf(1, 2, 3, 4), read(last = ""))
    }
}
