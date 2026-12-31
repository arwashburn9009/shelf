package shelf.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ChaptersTest {
    private val chapters = listOf(Chapter(0, "a"), Chapter(10_000, "b"), Chapter(20_000, "c"))

    @Test fun findsChapter() {
        assertEquals(0, chapters.at(0))
        assertEquals(0, chapters.at(9_000))
        assertEquals(1, chapters.at(9_800))
        assertEquals(1, chapters.at(10_000))
        assertEquals(2, chapters.at(99_000))
    }

    @Test fun finishingAChapterChecksItOffAndRunsTheTimer() {
        assertEquals(Step(0, 0, false), crossChapter(0, 1, 0))
        assertEquals(Step(0, 1, false), crossChapter(0, 1, 2))
        assertEquals(Step(1, 0, true), crossChapter(1, 2, 1))
    }

    @Test fun jumpingDoesNotCheckOff() = assertEquals(Step(null, 1, false), crossChapter(0, 2, 1))

    @Test fun formatsTimes() {
        assertEquals("0:05", formatTime(5_400))
        assertEquals("20:10:07", formatTime(72_607_000))
    }
}
