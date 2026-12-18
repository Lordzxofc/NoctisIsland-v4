package com.lord.noctisisland.features

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lord.noctisisland.core.AppClassifier
import com.lord.noctisisland.core.ColorExtractor
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.MediaState
import com.lord.noctisisland.service.NoctisNotificationListener

class IslandMediaController(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionManager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val listenerComponent = ComponentName(context, NoctisNotificationListener::class.java)
    private val visualizerEngine = AudioVisualizerEngine(context)

    private var activeController: MediaController? = null
    private var lastArtSourceHash = 0
    private var lastScaledArt: Bitmap? = null
    private var lastAccentColor: Int = Color.WHITE
    private var isScreenOn = true

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pickController(list ?: emptyList())
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushState()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushState()
        }

        override fun onSessionDestroyed() {
            refreshSessions()
        }
    }

    fun start() {
        try {
            sessionManager?.addOnActiveSessionsChangedListener(
                sessionsChangedListener,
                listenerComponent,
                mainHandler
            )
            refreshSessions()
        } catch (_: SecurityException) {
            // Sem permissão de acesso a notificações ainda
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {
        }
        detachController()
        visualizerEngine.stop()
    }

    fun setScreenOn(on: Boolean) {
        isScreenOn = on
        if (!on) {
            visualizerEngine.stop()
        } else {
            pushState()
        }
    }

    fun refreshSessions() {
        try {
            val sessions = sessionManager?.getActiveSessions(listenerComponent) ?: emptyList()
            pickController(sessions)
        } catch (_: Exception) {
        }
    }

    private fun pickController(sessions: List<MediaController>) {
        if (sessions.isEmpty()) {
            detachController()
            visualizerEngine.stop()
            IslandHub.updateMedia(MediaState())
            return
        }

        // Prioriza: 1) tocando música; 2) tocando qualquer coisa; 3) música pausada; 4) primeiro
        val best = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING &&
                AppClassifier.isMusicPackage(it.packageName)
        } ?: sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull {
            AppClassifier.isMusicPackage(it.packageName)
        } ?: sessions.first()

        if (activeController?.sessionToken != best.sessionToken) {
            detachController()
            activeController = best
            try {
                best.registerCallback(mediaCallback, mainHandler)
            } catch (_: Exception) {
            }
        }
        pushState()
    }

    private fun detachController() {
        try {
            activeController?.unregisterCallback(mediaCallback)
        } catch (_: Exception) {
        }
        activeController = null
    }

    private fun pushState() {
        val c = activeController
        if (c == null) {
            visualizerEngine.stop()
            IslandHub.updateMedia(MediaState())
            return
        }

        val pb = c.playbackState
        val md = c.metadata
        val pkg = c.packageName ?: ""
        val isVideo = AppClassifier.isVideoPackage(pkg)
        val playing = pb?.state == PlaybackState.STATE_PLAYING ||
            pb?.state == PlaybackState.STATE_BUFFERING

        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val pos = pb?.position ?: 0L
        val posTime = pb?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime()

        val rawArt = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        var prevArt: Bitmap? = null
        var artChangedAt = IslandHub.currentSnapshot().media.artChangedAtMs
        val rawHash = computeArtHash(rawArt, title, artist)
        if (rawArt != null && !rawArt.isRecycled && rawHash != lastArtSourceHash) {
            prevArt = lastScaledArt
            lastScaledArt = scaleArt(rawArt, 192)
            lastAccentColor = ColorExtractor.extractAccentColor(lastScaledArt)
            lastArtSourceHash = rawHash
            artChangedAt = SystemClock.uptimeMillis()
        } else if (rawArt == null && title != IslandHub.currentSnapshot().media.title) {
            prevArt = lastScaledArt
            lastScaledArt = null
            lastAccentColor = Color.WHITE
            lastArtSourceHash = 0
            artChangedAt = SystemClock.uptimeMillis()
        }

        val hasSession = title.isNotBlank() || playing
        if (hasSession && playing && !isVideo && isScreenOn) {
            visualizerEngine.start()
        } else {
            visualizerEngine.stop()
        }

        IslandHub.updateMedia(
            MediaState(
                packageName = pkg,
                appLabel = AppClassifier.getAppLabel(context, pkg),
                title = title.ifBlank { AppClassifier.getAppLabel(context, pkg) },
                artist = artist,
                isPlaying = playing,
                positionMs = pos.coerceAtLeast(0L),
                durationMs = duration.coerceAtLeast(0L),
                positionUpdateTimeMs = posTime,
                artBitmap = lastScaledArt,
                previousArtBitmap = prevArt,
                artChangedAtMs = artChangedAt,
                accentColor = lastAccentColor,
                isVideoApp = isVideo,
                hasActiveSession = hasSession
            )
        )
    }

    private fun computeArtHash(bmp: Bitmap?, title: String, artist: String): Int {
        if (bmp == null || bmp.isRecycled) return 0
        var h = title.hashCode() * 31 + artist.hashCode()
        h = h * 31 + bmp.width
        h = h * 31 + bmp.height
        try {
            h = h * 31 + bmp.getPixel(bmp.width / 2, bmp.height / 2)
        } catch (_: Exception) {
        }
        return h
    }

    private fun scaleArt(src: Bitmap, maxSize: Int): Bitmap {
        val safeSrc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && src.config == Bitmap.Config.HARDWARE) {
            src.copy(Bitmap.Config.ARGB_8888, false) ?: src
        } else {
            src
        }
        val w = safeSrc.width
        val h = safeSrc.height
        if (w <= maxSize && h <= maxSize) {
            return safeSrc.copy(Bitmap.Config.ARGB_8888, false) ?: safeSrc
        }
        val ratio = maxSize.toFloat() / maxOf(w, h).toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(safeSrc, nw, nh, true)
    }

    fun playPause() {
        try {
            val c = activeController ?: return
            val state = c.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING) {
                c.transportControls.pause()
            } else {
                c.transportControls.play()
            }
        } catch (_: Exception) {
        }
    }

    fun pauseOnly() {
        try {
            activeController?.transportControls?.pause()
        } catch (_: Exception) {
        }
    }

    fun next() {
        try {
            activeController?.transportControls?.skipToNext()
        } catch (_: Exception) {
        }
    }

    fun previous() {
        try {
            activeController?.transportControls?.skipToPrevious()
        } catch (_: Exception) {
        }
    }

    fun seekTo(positionMs: Long) {
        try {
            activeController?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))
        } catch (_: Exception) {
        }
    }
}
