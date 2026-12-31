package shelf.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MetadataRetriever
import androidx.media3.extractor.metadata.Chapter as FileChapter
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

val Bg = Color(0xFF14161A); val Panel = Color(0xFF1D2026); val Line = Color(0xFF2C3038)
val Ink = Color(0xFFE9E6DF); val Muted = Color(0xFF9A978F); val Accent = Color(0xFFE0A84F); val Done = Color(0xFF6FAE7A)

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<Player?>(null)
    private var connecting: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Held until onDestroy, not onStop: dropping it would drop the screen, and with it the file picker's answer.
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        connecting = f
        f.addListener({ if (!f.isCancelled) player = f.get() }, mainExecutor)
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        setContent {
            MaterialTheme(darkColorScheme(primary = Accent, onPrimary = Bg, background = Bg, surface = Panel, onSurface = Ink, secondaryContainer = Line)) {
                Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Ink) {
                    player?.let { App(it) }
                }
            }
        }
    }

    override fun onDestroy() {
        connecting?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}

/** Reads the title, length and chapters from the file the person picked. Throws if it can't be played. */
@OptIn(UnstableApi::class)
suspend fun readBook(context: Context, uri: Uri): Book {
    // Keeps access after a reboot, so the watch can start the book without opening Shelf.
    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val (name, size) = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)!!
        .use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
    val title = name.substringBeforeLast('.')
    MetadataRetriever.Builder(context, MediaItem.fromUri(uri)).build().use { file ->
        val durationMs = file.retrieveDurationUs().await() / 1000
        val tracks = file.retrieveTrackGroups().await()
        val metadata = (0 until tracks.length).mapNotNull { tracks[it].getFormat(0).metadata }
        val chapters = metadata.flatMap { m -> (0 until m.length()).map { m[it] } }
            .filterIsInstance<FileChapter>()
            .map { Chapter(it.startTimeMs, it.title?.value ?: "") }
            .distinct().sortedBy { it.startMs }
            .mapIndexed { i, c -> if (c.title.isBlank()) c.copy(title = "Chapter ${i + 1}") else c }
        return Book("$name:$size", uri.toString(), title, durationMs, chapters.ifEmpty { listOf(Chapter(0, title)) })
    }
}

@Composable
fun App(player: Player) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var openId by rememberSaveable { mutableStateOf(player.currentMediaItem?.mediaId ?: Store.lastBookId) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun open(book: Book) {
        openId = book.id
        if (player.currentMediaItem?.mediaId != book.id || player.playerError != null) {
            player.setMediaItem(MediaItem.Builder().setMediaId(book.id).build())
            player.prepare()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val book = readBook(context, uri)
                Store.put(book)
                open(book)
            } catch (e: Exception) {
                error = "Shelf couldn't read that file. Make sure it's saved on the phone, not only in the cloud.\n\n(${e.message})"
            }
            busy = false
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "The book stopped. If the file was moved or deleted, tap + Add book and pick it again. Your place is saved.\n\n(${e.errorCodeName})"
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    val book = Store.book(openId)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (book == null) "SHELF" else "NOW PLAYING", Modifier.weight(1f), color = Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp)
            if (book == null) TextButton({ picker.launch(arrayOf("audio/*", "video/mp4", "application/octet-stream")) }) { Text("+ Add book") }
            else TextButton({ openId = null }) { Text("Library") }
        }
        if (book == null) Library(player, ::open)
        else {
            BackHandler { openId = null }
            LaunchedEffect(book.id) { open(book) }
            PlayerScreen(player, book)
        }
    }
    if (busy) Box(Modifier.fillMaxSize().background(Color(0xB3000000)).clickable(enabled = false) {}, Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Text("Reading chapters…", Modifier.padding(16.dp)) }
    }
    error?.let {
        AlertDialog({ error = null }, { TextButton({ error = null }) { Text("OK") } }, text = { Text(it) })
    }
}


@Composable
fun Library(player: Player, open: (Book) -> Unit) {
    val context = LocalContext.current
    var removing by remember { mutableStateOf<Book?>(null) }
    if (Store.books.isEmpty()) Text(
        "No books yet. Tap + Add book and pick an .m4b file on this phone.\n\nShelf plays the file from where it is, so don't delete it afterwards.",
        Modifier.padding(horizontal = 18.dp, vertical = 40.dp), color = Muted,
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(Store.books) { _, b ->
            val p = Store.progress(b.id)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).clickable { open(b) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(b.title, fontWeight = FontWeight.SemiBold)
                    Text("${p.done.size}/${b.chapters.size} chapters done · at ${formatTime(p.posMs)}", color = Muted, fontSize = 13.sp)
                }
                TextButton({ removing = b }) { Text("Remove", color = Muted) }
            }
        }
    }
    removing?.let { b ->
        AlertDialog(
            { removing = null },
            {
                TextButton({
                    if (player.currentMediaItem?.mediaId == b.id) player.clearMediaItems()
                    runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(b.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    Store.remove(b)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } },
            text = { Text("Remove \"${b.title}\" from Shelf? The file and your progress are kept.") },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(player: Player, book: Book) {
    var pos by remember(book.id) { mutableLongStateOf(Store.progress(book.id).posMs) }
    var playing by remember { mutableStateOf(player.playWhenReady) }
    LaunchedEffect(player, book.id) {
        while (true) {
            if (player.currentMediaItem?.mediaId == book.id) pos = player.currentPosition
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            delay(200)
        }
    }
    fun seek(ms: Long) { player.seekTo(ms); pos = ms }
    fun togglePlay() = androidx.media3.common.util.Util.handlePlayPauseButtonAction(player)

    val cur = book.chapters.at(pos)
    val start = book.chapters[cur].startMs
    val end = book.endOf(cur)
    val progress = Store.progress(book.id)
    var dragging by remember { mutableStateOf<Float?>(null) }

    Column(Modifier.padding(horizontal = 18.dp)) {
        Text(book.title, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(book.chapters[cur].title, Modifier.padding(vertical = 4.dp), fontSize = 21.sp, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val shown = dragging?.toLong() ?: pos.coerceIn(start, maxOf(start, end))
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { seek(it.toLong()) }; dragging = null },
            valueRange = start.toFloat()..maxOf(start + 1, end).toFloat(),
            modifier = Modifier.semantics { contentDescription = "Position in chapter" },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(formatTime(shown - start), color = Muted, fontSize = 13.sp)
            Text("-" + formatTime(end - shown), color = Muted, fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Round(56, Panel, { player.seekToPrevious() }) { Icon(painterResource(androidx.media3.session.R.drawable.media3_icon_previous), "Previous chapter") }
            Round(56, Panel, { player.seekBack() }) { Icon(painterResource(androidx.media3.session.R.drawable.media3_icon_skip_back_30), "Back 30 seconds") }
            Round(76, Accent, ::togglePlay) {
                Icon(
                    painterResource(if (playing) androidx.media3.session.R.drawable.media3_icon_pause else androidx.media3.session.R.drawable.media3_icon_play),
                    if (playing) "Pause" else "Play", Modifier.size(36.dp), tint = Bg,
                )
            }
            Round(56, Panel, { player.seekForward() }) { Icon(painterResource(androidx.media3.session.R.drawable.media3_icon_skip_forward_30), "Forward 30 seconds") }
            Round(56, Panel, { player.seekToNext() }) { Icon(painterResource(androidx.media3.session.R.drawable.media3_icon_next), "Next chapter") }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Speed(player)
            Text("${cur + 1} of ${book.chapters.size} · ${formatTime(book.durationMs - pos)} left in book", color = Muted, fontSize = 13.sp)
        }
        ChapterTimer { if (!playing) togglePlay() }
    }
    val list = rememberLazyListState(maxOf(0, cur - 1))
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(10.dp, 6.dp)) {
        itemsIndexed(book.chapters) { i, c ->
            val done = i in progress.done
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (i == cur) Line else Color.Transparent)
                    .clickable { seek(c.startMs); player.play() }.padding(8.dp, 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .combinedClickable(
                            onClick = { Store.setDone(book.id, listOf(i), !done) },
                            onLongClickLabel = "Check off everything up to here",
                            onLongClick = { Store.setDone(book.id, 0..i, true) },
                        )
                        .semantics { contentDescription = if (done) "Finished. Tap to uncheck" else "Not finished. Tap to check off" }
                        .padding(9.dp).clip(CircleShape).background(if (done) Done else Color.Transparent)
                        .border(2.dp, if (done) Done else Muted.copy(alpha = .5f), CircleShape),
                    Alignment.Center,
                ) { if (done) Text("✓", color = Bg, fontSize = 14.sp) }
                Text(c.title, Modifier.weight(1f).padding(horizontal = 8.dp), color = if (done) Muted else Ink)
                Text(formatTime(book.endOf(i) - c.startMs), color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun Round(size: Int, color: Color, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.size(size.dp).clip(CircleShape).background(color).clickable(onClick = onClick), Alignment.Center, content = content)

@Composable
private fun Speed(player: Player) {
    var open by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(Store.speed) }
    Box {
        TextButton({ open = true }) { Text("${speed}×") }
        DropdownMenu(open, { open = false }) {
            for (s in listOf(0.8f, 1f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2f))
                DropdownMenuItem({ Text("${s}×") }, { player.setPlaybackSpeed(s); speed = s; open = false })
        }
    }
}

@Composable
private fun ChapterTimer(play: () -> Unit) {
    var n by rememberSaveable { mutableIntStateOf(1) }
    val left = Store.timerLeft
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp, 10.dp)) {
        Text(
            if (left > 0) "Will pause after $left more chapter end${if (left > 1) "s" else ""}." else "Chapter timer: play this many chapters, then pause",
            color = if (left > 0) Accent else Muted, fontSize = 13.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (left > 0) TextButton({ Store.timerLeft = 0 }) { Text("Cancel") }
            else {
                TextButton({ n = maxOf(1, n - 1) }, Modifier.semantics { contentDescription = "Fewer chapters" }) { Text("−", fontSize = 20.sp) }
                Text("$n", fontSize = 20.sp)
                TextButton({ n = minOf(99, n + 1) }, Modifier.semantics { contentDescription = "More chapters" }) { Text("+", fontSize = 20.sp) }
                Spacer(Modifier.width(8.dp))
                Button({ Store.timerLeft = n; play() }) { Text("Start") }
            }
        }
    }
}
