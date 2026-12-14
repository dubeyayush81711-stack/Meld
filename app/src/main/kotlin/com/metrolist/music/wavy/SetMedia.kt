// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The set, as something Android can control from outside the app.
 *
 * The set plays on its own two decks inside SetDeck, so the app's own media session never saw it. This exposes those
 * decks as one player: play, pause, next and stop, with the current song's title, artist and artwork, so the phone's
 * media controls (notification, lock screen, headset) drive the same audio the app shows (Ayush, Dec 14).
 */
class SetDeckPlayer(private val ctx: android.content.Context) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val artworkUri: String?
        get() = SetDeck.nowPlaying?.track?.cover

    override fun getState(): State {
        val cur = SetDeck.nowPlaying
        val durMs = ((cur?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
        val meta = MediaMetadata.Builder()
            .setTitle(cur?.track?.title ?: "Wavy set")
            .setArtist(cur?.track?.artist ?: "")
            .apply { artworkUri?.let { setArtworkUri(android.net.Uri.parse(it)) } }
            .build()
        val item = MediaItem.Builder().setMediaId(cur?.track?.id ?: "set").setMediaMetadata(meta).build()
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_RELEASE,
            ).build()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf(MediaItemData.Builder(item.mediaId).setMediaItem(item).setDurationUs(durMs * 1000L).build()))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(SetDeck.positionMs.coerceIn(0L, durMs))
            .setPlayWhenReady(SetDeck.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (cur == null) Player.STATE_IDLE else Player.STATE_READY)
            .build()
    }

    /** The session draws its own clock, so the position is pushed again while the set is playing. */
    fun refresh() { invalidateState() }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady != SetDeck.playing) SetDeck.togglePause()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        SetDeck.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        // the only "next" the set understands is its own hand-over
        if (seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
            try { SetDeck.skip(ctx) } catch (e: Exception) { }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        // the service is going away on its own: nothing to stop, and stopping would call back into the session
        return Futures.immediateVoidFuture()
    }
}

/**
 * The foreground service behind the media controls. It exists only while a set is playing, so leaving the app keeps
 * the music under a notification the listener can stop, and nothing runs unseen.
 */
class SetMediaService : MediaSessionService() {
    private var session: MediaSession? = null
    private var player: SetDeckPlayer? = null

    override fun onCreate() {
        super.onCreate()
        attach(this)
        // A foreground service has five seconds to post its notification or the system kills the process with
        // RemoteServiceException. Media3 only posts once the player has something to show, and the deck is started
        // before the first song is ready, so the app crashed right as the set began (seen in the demo run, 14 Dec).
        // A quiet placeholder holds the slot; the real controls replace it a moment later.
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                nm?.createNotificationChannel(
                    android.app.NotificationChannel("wavy_set", "Set playing", android.app.NotificationManager.IMPORTANCE_LOW)
                )
            }
            val n = androidx.core.app.NotificationCompat.Builder(this, "wavy_set")
                .setSmallIcon(com.wavy.music.R.drawable.small_icon)
                .setContentTitle("Wavy")
                .setContentText("Starting the set")
                .setOngoing(true)
                .setSilent(true)
                .build()
            startForeground(PLACEHOLDER_ID, n)
            android.util.Log.i("WavySet", "foreground slot taken while the set starts")
        } catch (e: Exception) {
            android.util.Log.i("WavySet", "could not take the foreground slot: " + (e.message ?: "?"))
        }
        val p = SetDeckPlayer(this)
        player = p
        // the app's own MusicService already owns the default session id, and two sessions with the same id crash the
        // process (Ayush's realme, Android 11). This session gets its own id, and if anything still goes wrong the set
        // plays in the foreground without controls instead of taking the app down.
        session = try { MediaSession.Builder(this, p).setId("wavy.set." + android.os.SystemClock.elapsedRealtime())
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    val stop = SessionCommand("wavy.stop", Bundle.EMPTY)
                    val layout = listOf(
                        CommandButton.Builder()
                            .setSessionCommand(stop)
                            .setDisplayName("Stop")
                            .setIconResId(android.R.drawable.ic_menu_close_clear_cancel)
                            .build()
                    )
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(stop).build()
                        )
                        .setCustomLayout(layout)
                        .build()
                }

                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    if (customCommand.customAction == "wavy.stop") {
                        android.util.Log.i("WavySet", "stop from the notification")
                        SetDeck.stop()
                        stopSelf()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build() } catch (e: Exception) {
            android.util.Log.i("WavySet", "media session could not be created, the set runs without controls: " + (e.message ?: "?"))
            null
        }
        // the notification taps back into the app
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, Class.forName("com.wavy.music.MainActivity")).apply { addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session?.setSessionActivity(open)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** The real controls are up: drop the placeholder so only one notification is left. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired)
        try { getSystemService(android.app.NotificationManager::class.java)?.cancel(PLACEHOLDER_ID) } catch (e: Exception) { }
    }

    /** Called by SetDeck while a set plays: keeps the clock in the notification honest. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { SetDeck.stop(); stopSelf(); return START_NOT_STICKY }
        player?.refresh()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // swiping the app away stops the set: nothing plays without a way to stop it
        SetDeck.stop()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        detach(this)
        try { getSystemService(android.app.NotificationManager::class.java)?.cancel(PLACEHOLDER_ID) } catch (e: Exception) { }
        try { session?.release() } catch (e: Exception) { }
        session = null
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.wavy.music.wavy.STOP_SET"
        private const val PLACEHOLDER_ID = 4711

        /** Starts the controls, but only when the phone will actually show them. */
        fun start(ctx: android.content.Context) {
            if (!notificationsAllowed(ctx)) {
                android.util.Log.i("WavySet", "no notification permission, the set stays in the foreground")
                return
            }
            try {
                androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, SetMediaService::class.java))
            } catch (e: Exception) {
                android.util.Log.i("WavySet", "could not start the media controls: " + (e.message ?: "?"))
            }
        }

        /** Called from the deck's ticker: pushes a fresh position into the notification without a service call. */
        fun refreshQuietly(ctx: android.content.Context) {
            INSTANCE?.player?.refresh()
        }

        @Volatile private var INSTANCE: SetMediaService? = null
        fun attach(s: SetMediaService) { INSTANCE = s }
        fun detach(s: SetMediaService) { if (INSTANCE === s) INSTANCE = null }

        fun stop(ctx: android.content.Context) {
            try { ctx.stopService(Intent(ctx, SetMediaService::class.java)) } catch (e: Exception) { }
        }

        fun notificationsAllowed(ctx: android.content.Context): Boolean {
            if (android.os.Build.VERSION.SDK_INT < 33) return true
            return ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
}
