package shelf.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** The media item for a book, titled with the chapter so the watch and lock screen show it. */
fun Book.mediaItem(chapter: Int): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(chapters[chapter].title).setArtist(title).setIsPlayable(true).setIsBrowsable(false).build()
    )
    .build()

@OptIn(UnstableApi::class)
class PlayButtonReceiver : MediaButtonReceiver() {
    // Starting with nothing to play would crash: a foreground service must start playing at once.
    override fun shouldStartForegroundService(context: Context, intent: Intent) = Store.book(Store.lastBookId) != null
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private val handler = Handler(Looper.getMainLooper())
    private var chapter = 0

    private val book get() = Store.book(player.currentMediaItem?.mediaId)

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(30_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.setPlaybackSpeed(Store.speed)
        player.addListener(listener)
        session = MediaLibrarySession.Builder(this, ChapterPlayer(), Callback())
            .setSessionActivity(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .setMediaButtonPreferences(
                listOf(
                    CommandButton.Builder(CommandButton.ICON_SKIP_BACK_30)
                        .setDisplayName("Back 30 seconds").setPlayerCommand(Player.COMMAND_SEEK_BACK)
                        .setSlots(CommandButton.SLOT_OVERFLOW).build(),
                    CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
                        .setDisplayName("Forward 30 seconds").setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                        .setSlots(CommandButton.SLOT_OVERFLOW).build(),
                )
            )
            .build()
    }

    /**
     * Android refuses sound to an app that isn't in the foreground yet, and Media3 only goes there once playback
     * starts. So when a watch or headset wakes a closed Shelf, go first. Media3 then replaces this notification.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON && player.currentMediaItem == null) {
            val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(channel, "Now playing", NotificationManager.IMPORTANCE_LOW))
            startForeground(
                DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID,
                Notification.Builder(this, channel).setSmallIcon(androidx.media3.session.R.drawable.media3_icon_play)
                    .setContentTitle("Starting your book").build(),
            )
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        savePosition()
        session.release()
        player.release()
        super.onDestroy()
    }

    private fun savePosition() {
        book?.let { if (player.playbackState != Player.STATE_ENDED) Store.savePosition(it.id, player.currentPosition) }
    }

    private fun load(book: Book): MediaItemsWithStartPosition {
        Store.lastBookId = book.id
        val pos = Store.progress(book.id).posMs
        return MediaItemsWithStartPosition(listOf(book.mediaItem(book.chapters.at(pos))), 0, pos)
    }

    private fun enterChapter(book: Book, i: Int) {
        if (i == chapter) return
        chapter = i
        player.replaceMediaItem(0, book.mediaItem(i))
    }

    /** Runs while playing: checks off finished chapters, runs the chapter timer, saves the place. */
    private val tick = object : Runnable {
        override fun run() {
            val book = book ?: return
            val now = book.chapters.at(player.currentPosition)
            if (now != chapter) {
                val step = crossChapter(chapter, now, Store.timerLeft)
                step.finished?.let { Store.setDone(book.id, listOf(it), true) }
                Store.timerLeft = step.timerLeft
                if (step.pause) {
                    player.pause()
                    player.seekTo(book.chapters[now].startMs)
                }
                enterChapter(book, now)
            }
            if (kotlin.math.abs(Store.progress(book.id).posMs - player.currentPosition) > 5_000) savePosition()
            if (player.isPlaying) handler.postDelayed(this, 250)
        }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(tick)
            if (isPlaying) handler.post(tick) else savePosition()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            chapter = book?.chapters?.at(player.currentPosition) ?: 0
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            // A jump is not "finishing" a chapter.
            if (reason != Player.DISCONTINUITY_REASON_SEEK || old.mediaItem?.mediaId != new.mediaItem?.mediaId) return
            val book = book ?: return
            savePosition()
            enterChapter(book, book.chapters.at(new.positionMs))
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED) return
            val book = book ?: return
            Store.setDone(book.id, listOf(book.chapters.lastIndex), true)
            Store.savePosition(book.id, 0)
            Store.timerLeft = 0
        }

        override fun onPlaybackParametersChanged(p: PlaybackParameters) {
            Store.speed = p.speed
        }
    }

    /** Makes "next" and "previous" on the watch, headphones and lock screen move by chapter. */
    private inner class ChapterPlayer : ForwardingSimpleBasePlayer(player) {
        override fun getState(): State = super.getState().let { s ->
            s.buildUpon().setAvailableCommands(
                s.availableCommands.buildUpon().addAll(
                    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                ).build()
            ).build()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            val book = book ?: return Futures.immediateVoidFuture()
            val pos = player.currentPosition
            val i = book.chapters.at(pos)
            val target = when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                    book.chapters.getOrNull(i + 1)?.startMs ?: return Futures.immediateVoidFuture()
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                    book.chapters[if (pos - book.chapters[i].startMs > 3_000) i else maxOf(0, i - 1)].startMs
                else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
            }
            player.seekTo(target)
            return Futures.immediateVoidFuture()
        }
    }

    private inner class Callback : MediaLibrarySession.Callback {
        // Media3 ignores buttons from apps it can't look up, and Android hides a watch's companion app from Shelf.
        // So let any app control playback: the worst it can do is pause or skip a book.
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                .build()

        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> = resume(mediaItems.firstOrNull()?.mediaId)

        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> = resume(Store.lastBookId)

        private fun resume(id: String?): ListenableFuture<MediaItemsWithStartPosition> {
            val book = Store.book(id) ?: return Futures.immediateFailedFuture(IllegalStateException("No such book"))
            savePosition()
            return Futures.immediateFuture(load(book))
        }
    }
}
