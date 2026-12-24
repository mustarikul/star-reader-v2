package app.starreader.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.starreader.MainActivity
import app.starreader.R
import app.starreader.data.ArticleDetail
import app.starreader.data.Sources
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Non-persistent Quick Settings & lock-screen media control backed by Android's framework
 * MediaSession and Notification.MediaStyle (zero extra dependencies).
 *
 * - Displays the active article's headline, publication, narration voice, and downloaded thumbnail.
 * - Explicitly non-ongoing (`setOngoing(false)`) so the user can swipe it away anytime.
 * - Immediately dismissed when narration stops, finishes, errors, or the user leaves the article.
 */
class ArticleMediaSession(
    private val app: Context,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onStop: () -> Unit,
) {
    private companion object {
        const val CHANNEL_ID = "star_reader_narration"
        const val NOTIFICATION_ID = 4108
        const val MAX_ART_PX = 512

        const val ACTION_PREV = "app.starreader.action.NARRATION_PREV"
        const val ACTION_PLAY_PAUSE = "app.starreader.action.NARRATION_PLAY_PAUSE"
        const val ACTION_NEXT = "app.starreader.action.NARRATION_NEXT"
        const val ACTION_STOP = "app.starreader.action.NARRATION_STOP"
    }

    private val main = Handler(Looper.getMainLooper())
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val artExecutor = Executors.newSingleThreadExecutor()

    private val session = MediaSession(app, "StarReaderNarration").apply {
        setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() {
                    main.post(this@ArticleMediaSession.onPlay)
                }

                override fun onPause() {
                    main.post(this@ArticleMediaSession.onPause)
                }

                override fun onSkipToNext() {
                    main.post(this@ArticleMediaSession.onNext)
                }

                override fun onSkipToPrevious() {
                    main.post(this@ArticleMediaSession.onPrevious)
                }

                override fun onStop() {
                    main.post(this@ArticleMediaSession.onStop)
                }
            },
            main,
        )
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PREV -> main.post(onPrevious)
                ACTION_PLAY_PAUSE -> main.post { if (lastPlaying) onPause() else onPlay() }
                ACTION_NEXT -> main.post(onNext)
                ACTION_STOP -> main.post(onStop)
            }
        }
    }

    private var receiverRegistered = false
    private var active = false
    private var released = false
    private var lastPlaying = false
    private var lastDetail: ArticleDetail? = null
    private var lastState: NarrationState = NarrationState()
    private var cachedArtUrl: String? = null
    private var cachedArt: Bitmap? = null
    @Volatile private var pendingArtUrl: String? = null

    init {
        ensureChannel()
        registerControlsReceiver()
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Article narration",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Quick Settings media control while listening to an article"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm?.createNotificationChannel(channel)
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerControlsReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_PREV)
            addAction(ACTION_PLAY_PAUSE)
            addAction(ACTION_NEXT)
            addAction(ACTION_STOP)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        }
    }

    fun update(detail: ArticleDetail?, state: NarrationState) {
        if (released) return
        if (detail == null || state.status == NarrationStatus.Idle) {
            dismiss()
            return
        }

        active = true
        lastDetail = detail
        lastState = state
        lastPlaying = state.status == NarrationStatus.Playing

        val artUrl = detail.imageUrl?.takeIf { it.isNotBlank() }
        val art = if (artUrl != null && artUrl == cachedArtUrl) cachedArt else null
        if (artUrl != null && artUrl != cachedArtUrl && artUrl != pendingArtUrl) {
            fetchArtworkAsync(artUrl)
        }

        publish(detail, state, art)
    }

    fun dismiss() {
        if (released) return
        val wasActive = active
        active = false
        lastPlaying = false
        lastDetail = null
        pendingArtUrl = null
        runCatching {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_NONE, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                    .setActions(0L)
                    .build(),
            )
            session.setMetadata(null)
            session.isActive = false
        }
        if (wasActive) {
            runCatching { nm?.cancel(NOTIFICATION_ID) }
        } else {
            runCatching { nm?.cancel(NOTIFICATION_ID) }
        }
    }

    fun release() {
        if (released) return
        dismiss()
        released = true
        if (receiverRegistered) {
            receiverRegistered = false
            runCatching { app.unregisterReceiver(receiver) }
        }
        runCatching {
            session.release()
        }
        artExecutor.shutdownNow()
        cachedArt?.recycle()
        cachedArt = null
        cachedArtUrl = null
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun publish(detail: ArticleDetail, state: NarrationState, art: Bitmap?) {
        if (released || !active) return

        val playing = state.status == NarrationStatus.Playing
        val siteName = Sources.byId(detail.source)?.name ?: "Star Reader"
        val subtitle = if (state.voiceLabel.isNotBlank()) {
            "$siteName \u00b7 ${state.voiceLabel}"
        } else {
            siteName
        }

        val metadataBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, detail.title.ifBlank { "Star Reader" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, detail.category.ifBlank { siteName })
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, detail.title.ifBlank { "Star Reader" })
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
        if (art != null && !art.isRecycled) {
            metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ART, art)
            metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
        }

        val playbackStateCode = when {
            playing && state.buffering -> PlaybackState.STATE_BUFFERING
            playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_STOP

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(playbackStateCode, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) state.rate else 0f)
            .build()

        runCatching {
            session.setMetadata(metadataBuilder.build())
            session.setPlaybackState(playbackState)
            session.isActive = true
        }

        if (!canPostNotifications()) return

        val contentIntent = PendingIntent.getActivity(
            app,
            10,
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous,
            "Previous",
            actionIntent(ACTION_PREV, 1),
        ).build()
        val playPauseAction = Notification.Action.Builder(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (playing) "Pause" else "Play",
            actionIntent(ACTION_PLAY_PAUSE, 2),
        ).build()
        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next,
            "Next",
            actionIntent(ACTION_NEXT, 3),
        ).build()
        val stopIntent = actionIntent(ACTION_STOP, 4)
        val closeAction = Notification.Action.Builder(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Close",
            stopIntent,
        ).build()

        val style = Notification.MediaStyle()
            .setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        val builder = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_listen)
            .setContentTitle(detail.title.ifBlank { "Star Reader" })
            .setContentText(subtitle)
            .setSubText(if (state.buffering) "Buffering" else siteName)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOngoing(false)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setStyle(style)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(closeAction)

        if (art != null && !art.isRecycled) {
            builder.setLargeIcon(art)
        }

        try {
            nm?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked mid-session; safe to skip notification posting.
        }
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(app.packageName)
        return PendingIntent.getBroadcast(
            app,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun fetchArtworkAsync(url: String) {
        pendingArtUrl = url
        artExecutor.execute {
            val bitmap = downloadThumbnail(url)
            main.post {
                if (released) {
                    bitmap?.recycle()
                    return@post
                }
                if (pendingArtUrl == url) pendingArtUrl = null
                if (bitmap != null) {
                    val prev = cachedArt
                    cachedArtUrl = url
                    cachedArt = bitmap
                    if (prev != null && prev !== bitmap) prev.recycle()
                    val detail = lastDetail
                    if (active && detail != null && detail.imageUrl == url) {
                        publish(detail, lastState, bitmap)
                    }
                }
            }
        }
    }

    private fun downloadThumbnail(rawUrl: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "StarReader/2.0")
            }
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > MAX_ART_PX * 2) sample *= 2

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val largest = maxOf(decoded.width, decoded.height)
            if (largest <= MAX_ART_PX) {
                decoded
            } else {
                val scale = MAX_ART_PX.toFloat() / largest.toFloat()
                val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
                if (scaled !== decoded) decoded.recycle()
                scaled
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
