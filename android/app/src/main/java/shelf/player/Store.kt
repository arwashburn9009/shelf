package shelf.player

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Book(val id: String, val uri: String, val title: String, val durationMs: Long, val chapters: List<Chapter>) {
    fun endOf(i: Int) = chapters.getOrNull(i + 1)?.startMs ?: durationMs
}

data class Progress(val posMs: Long = 0, val done: Set<Int> = emptySet())

class ShelfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.load(getSharedPreferences("shelf", Context.MODE_PRIVATE))
    }
}

/** Books and progress, shared by the screen and the playback service. Main thread only. */
object Store {
    private lateinit var prefs: SharedPreferences
    val books = mutableStateListOf<Book>()
    private val progress = mutableStateMapOf<String, Progress>()

    /** Chapter ends left before the chapter timer pauses; 0 is off. */
    var timerLeft by mutableIntStateOf(0)

    var lastBookId: String?
        get() = prefs.getString("last", null)
        set(v) = prefs.edit().putString("last", v).apply()
    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(v) = prefs.edit().putFloat("speed", v).apply()

    fun load(p: SharedPreferences) {
        prefs = p
        books.clear()
        progress.clear()
        val saved = JSONArray(p.getString("books", "[]"))
        for (i in 0 until saved.length()) {
            val b = saved.getJSONObject(i)
            val cs = b.getJSONArray("chapters")
            books += Book(
                b.getString("id"), b.getString("uri"), b.getString("title"), b.getLong("duration"),
                List(cs.length()) { cs.getJSONObject(it).run { Chapter(getLong("start"), getString("title")) } },
            )
        }
    }

    fun book(id: String?) = books.find { it.id == id }

    fun put(book: Book) {
        val i = books.indexOfFirst { it.id == book.id }
        if (i >= 0) books[i] = book else books += book
        saveBooks()
    }

    /** Progress is kept, so adding the same file again picks up where it was. */
    fun remove(book: Book) {
        books.removeAll { it.id == book.id }
        if (lastBookId == book.id) lastBookId = null
        saveBooks()
    }

    fun progress(id: String): Progress = progress[id] ?: Progress(
        prefs.getLong("pos:$id", 0),
        prefs.getStringSet("done:$id", emptySet())!!.map { it.toInt() }.toSet(),
    )

    fun savePosition(id: String, posMs: Long) {
        progress[id] = progress(id).copy(posMs = posMs)
        prefs.edit().putLong("pos:$id", posMs).apply()
    }

    fun setDone(id: String, chapters: Iterable<Int>, done: Boolean) {
        val old = progress(id)
        val new = if (done) old.done + chapters else old.done - chapters.toSet()
        progress[id] = old.copy(done = new)
        prefs.edit().putStringSet("done:$id", new.map { it.toString() }.toSet()).apply()
    }

    private fun saveBooks() {
        val out = JSONArray()
        for (b in books) {
            val cs = JSONArray()
            for (c in b.chapters) cs.put(JSONObject().put("start", c.startMs).put("title", c.title))
            out.put(JSONObject().put("id", b.id).put("uri", b.uri).put("title", b.title).put("duration", b.durationMs).put("chapters", cs))
        }
        prefs.edit().putString("books", out.toString()).apply()
    }
}
