package app.tapedeck.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamingTest {
    @Test
    fun removesForbiddenCharacters() {
        assertEquals("abcdefghi", Naming.sanitizeFileName("a\\b/c:d*e?f\"g<h>i|"))
    }

    @Test
    fun collapsesWhitespaceAndTrims() {
        assertEquals("a b c", Naming.sanitizeFileName("  a \t b\n c  "))
        assertEquals("a b", Naming.sanitizeFileName("a / b"))
    }

    @Test
    fun removesControlCharacters() {
        assertEquals("ab", Naming.sanitizeFileName("a\u0000b\u0085"))
    }

    @Test
    fun trimsDotsAndSpacesAtEnds() {
        assertEquals("name", Naming.sanitizeFileName(" ..name.. "))
        assertEquals("a.b", Naming.sanitizeFileName(".a.b."))
    }

    @Test
    fun keepsCyrillic() {
        assertEquals("Тарас Шевченко - Кобзар", Naming.sanitizeFileName("Тарас Шевченко - Кобзар"))
    }

    @Test
    fun neverEmpty() {
        assertEquals("без назви", Naming.sanitizeFileName(""))
        assertEquals("без назви", Naming.sanitizeFileName("..."))
        assertEquals("без назви", Naming.sanitizeFileName("/:*?"))
    }

    @Test
    fun cutsToMaxLength() {
        assertEquals(120, Naming.sanitizeFileName("a".repeat(300)).length)
    }

    @Test
    fun cutsOnCodePointBoundary() {
        val result = Naming.sanitizeFileName("a" + "😀".repeat(100))
        assertEquals(119, result.length)
        assertTrue(Character.isHighSurrogate(result[result.length - 2]))
        assertTrue(Character.isLowSurrogate(result[result.length - 1]))
        val aligned = Naming.sanitizeFileName("😀".repeat(100))
        assertEquals(120, aligned.length)
    }

    @Test
    fun partDigitsUsesTwoAtLeast() {
        assertEquals(2, Naming.partDigits(1))
        assertEquals(2, Naming.partDigits(9))
        assertEquals(2, Naming.partDigits(10))
        assertEquals(2, Naming.partDigits(99))
        assertEquals(3, Naming.partDigits(100))
    }

    @Test
    fun partFileNameIsPadded() {
        assertEquals("03 - Розділ.mp3", Naming.partFileName(3, "Розділ", 9))
        assertEquals("007 - Розділ.mp3", Naming.partFileName(7, "Розділ", 120))
        assertEquals("12 - ab.mp3", Naming.partFileName(12, "a/b", 20))
        assertEquals("03 - Розділ.m4a", Naming.partFileName(3, "Розділ", 9, "m4a"))
    }

    @Test
    fun fileNameAppendsExtension() {
        assertEquals("Пісня.mp3", Naming.fileName("Пісня", "mp3"))
        assertEquals("ab.mp4", Naming.fileName("a:b", "mp4"))
    }

    @Test
    fun uniqueFileNameAddsCounter() {
        assertEquals("a.mp3", Naming.uniqueFileName("a.mp3", emptySet()))
        assertEquals("a (2).mp3", Naming.uniqueFileName("a.mp3", setOf("a.mp3")))
        assertEquals("a (3).mp3", Naming.uniqueFileName("a.mp3", setOf("a.mp3", "a (2).mp3")))
    }

    @Test
    fun uniqueFolderNameIgnoresCase() {
        assertEquals("Книга", Naming.uniqueFolderName("Книга", listOf("Інша")))
        assertEquals("Книга (2)", Naming.uniqueFolderName("Книга", listOf("книга")))
    }

    private fun names(count: Int, order: List<Int>): List<Pair<Long, String>> =
        order.mapIndexed { index, id -> id.toLong() to Naming.partFileName(index + 1, "p$id", count) }

    private fun simulate(
        files: Map<Long, String>,
        plan: List<Rename>,
    ): Map<Long, String> {
        val dir = files.values.toMutableSet()
        val state = files.toMutableMap()
        for (r in plan) {
            assertTrue(dir.remove(r.from))
            assertTrue("temp collides: ${r.temp}", dir.add(r.temp))
            state[r.id] = r.temp
        }
        for (r in plan) {
            assertTrue(dir.remove(r.temp))
            assertTrue("target collides: ${r.to}", dir.add(r.to))
            state[r.id] = r.to
        }
        return state
    }

    @Test
    fun noChangesGivesEmptyPlan() {
        val current = names(3, listOf(1, 2, 3))
        assertTrue(Naming.planRenames(current, current).isEmpty())
    }

    @Test
    fun swapTwo() {
        val current = names(2, listOf(1, 2))
        val desired = names(2, listOf(2, 1))
        val plan = Naming.planRenames(current, desired)
        assertEquals(2, plan.size)
        assertEquals(".~tapedeck-1.tmp", plan[0].temp)
        val result = simulate(current.toMap(), plan)
        assertEquals(desired.toMap(), result)
    }

    @Test
    fun swapTwoWithIdenticalTitles() {
        val current = listOf(1L to Naming.partFileName(1, "p", 2), 2L to Naming.partFileName(2, "p", 2))
        val desired = listOf(2L to Naming.partFileName(1, "p", 2), 1L to Naming.partFileName(2, "p", 2))
        val plan = Naming.planRenames(current, desired)
        assertEquals(2, plan.size)
        assertEquals(desired.toMap(), simulate(current.toMap(), plan))
    }

    @Test
    fun rotateThree() {
        val current = names(3, listOf(1, 2, 3))
        val desired = names(3, listOf(3, 1, 2))
        val plan = Naming.planRenames(current, desired)
        assertEquals(3, plan.size)
        assertEquals(desired.toMap(), simulate(current.toMap(), plan))
    }

    @Test
    fun insertInMiddleShiftsFollowing() {
        val current = names(4, listOf(1, 2, 3, 4))
        val desired = names(5, listOf(1, 2, 5, 3, 4)).filter { it.first != 5L }
        val plan = Naming.planRenames(current, desired)
        assertEquals(listOf(3L, 4L), plan.map { it.id })
        assertEquals(desired.toMap(), simulate(current.toMap(), plan))
    }

    @Test
    fun nineToTenKeepsTwoDigits() {
        val current = names(9, (1..9).toList())
        val desired = names(10, (1..9).toList())
        assertTrue(Naming.planRenames(current, desired).isEmpty())
    }

    @Test
    fun ninetyNineToHundredGoesToThreeDigits() {
        val current = names(99, (1..99).toList())
        val desired = names(100, (1..99).toList())
        val plan = Naming.planRenames(current, desired)
        assertEquals(99, plan.size)
        assertEquals("001 - p1.mp3", plan[0].to)
        assertEquals(desired.toMap(), simulate(current.toMap(), plan))
    }

    @Test
    fun ignoresPartsWithoutDesiredName() {
        val plan = Naming.planRenames(listOf(1L to "01 - a.mp3"), emptyList())
        assertTrue(plan.isEmpty())
    }
}
