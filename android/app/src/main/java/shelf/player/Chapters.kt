package shelf.player

data class Chapter(val startMs: Long, val title: String)

/** Index of the chapter playing at [posMs]. A position just short of a boundary counts as the next chapter. */
fun List<Chapter>.at(posMs: Long): Int = indexOfLast { it.startMs <= posMs + 250 }.coerceAtLeast(0)

data class Step(val finished: Int?, val timerLeft: Int, val pause: Boolean)

/** What to do when playback (not a seek) moves from chapter [from] to chapter [to]. */
fun crossChapter(from: Int, to: Int, timerLeft: Int): Step {
    if (to != from + 1) return Step(null, timerLeft, false)
    val left = (timerLeft - 1).coerceAtLeast(0)
    return Step(from, left, pause = timerLeft == 1)
}

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
