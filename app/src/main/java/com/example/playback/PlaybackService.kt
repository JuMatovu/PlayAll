package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity

/**
 * Single owner of the active ExoPlayer, MediaSession, and bounded rolling HLS TimeShift buffer
 * for PlayAll. Handles audio focus, noisy disconnects, foreground notification, and lock-screen transport.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    companion object {
        @Volatile
        var activePlayerInstance: ExoPlayer? = null
            private set

        @Volatile
        var activeTrackSelector: DefaultTrackSelector? = null
            private set

        @Volatile
        var timeShiftManagerInstance: HlsTimeShiftManager? = null
            private set

        fun getOrCreateTimeShiftManager(context: Context): HlsTimeShiftManager {
            return timeShiftManagerInstance ?: synchronized(this) {
                timeShiftManagerInstance ?: HlsTimeShiftManager(context.applicationContext).also {
                    timeShiftManagerInstance = it
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        getOrCreateTimeShiftManager(this)
        val trackSelector = DefaultTrackSelector(this)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("PlayAll-Android/1.0")
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)

        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)

        val player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        activePlayerInstance = player
        activeTrackSelector = trackSelector

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            timeShiftManagerInstance?.clearBuffer()
            stopSelf()
        }
    }

    override fun onDestroy() {
        activePlayerInstance = null
        activeTrackSelector = null
        timeShiftManagerInstance?.shutdown()
        timeShiftManagerInstance = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
