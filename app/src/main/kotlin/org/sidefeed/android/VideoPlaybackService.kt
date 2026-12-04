package org.sidefeed.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import java.util.UUID

internal class VideoPlaybackService : Service() {
    class Playback(val title: String, var playing: Boolean, var muted: Boolean, val command: (String) -> Unit) {
        val token: String = UUID.randomUUID().toString()
    }

    private lateinit var session: MediaSession
    private var displayed: Playback? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Background video", NotificationManager.IMPORTANCE_LOW),
        )
        session = MediaSession(this, "SidefeedVideo")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { displayed?.command?.invoke("play") }
            override fun onPause() { displayed?.command?.invoke("pause") }
            override fun onStop() { displayed?.command?.invoke("stop") }
            override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                if (action == "mute" || action == "stop") displayed?.command?.invoke(action)
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val playback = requested
        if (playback == null) {
            stopSelf()
        } else if (intent?.action == null) {
            render(playback)
        } else if (intent.getStringExtra("token") == playback.token) {
            when (intent.action) {
                "play", "pause", "mute", "stop" -> playback.command(intent.action!!)
            }
        }
        return START_NOT_STICKY
    }

    private fun render(playback: Playback) {
        displayed = playback
        val transport = if (playback.playing) "pause" else "play"
        val transportLabel = if (playback.playing) "Pause" else "Play"
        val transportIcon = if (playback.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val muteLabel = if (playback.muted) "Unmute" else "Mute"
        val muteIcon = if (playback.muted) android.R.drawable.ic_lock_silent_mode_off else android.R.drawable.ic_lock_silent_mode
        val stopIcon = R.drawable.sf_stop
        val open = PendingIntent.getActivity(this, 0, Intent(this, SidefeedActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        session.setSessionActivity(open)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, playback.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Sidefeed").build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
            .setState(if (playback.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playback.playing) 1f else 0f)
            .addCustomAction("mute", muteLabel, muteIcon)
            .addCustomAction("stop", "Stop background playback", stopIcon)
            .build())
        session.isActive = true
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.sf_globe)
            .setContentTitle(playback.title)
            .setContentText("Sidefeed background video")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(playback.playing)
            .addAction(action(playback, transport, transportLabel, transportIcon, 1))
            .addAction(action(playback, "mute", muteLabel, muteIcon, 2))
            .addAction(action(playback, "stop", "Stop", stopIcon, 3))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
        startForeground(NOTIFICATION, notification)
    }

    private fun action(playback: Playback, command: String, label: String, icon: Int, code: Int): Notification.Action {
        val intent = Intent(this, VideoPlaybackService::class.java).setAction(command).putExtra("token", playback.token)
        val pending = PendingIntent.getService(this, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, pending).build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        requested?.command?.invoke("stop")
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        val previous = displayed
        displayed = null
        if (requested === previous) {
            requested = null
            previous?.command?.invoke("stop")
        }
        session.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "sidefeed-video"
        private const val NOTIFICATION = 431
        private var requested: Playback? = null
        private var instance: VideoPlaybackService? = null

        fun start(context: Context, playback: Playback): Boolean {
            if (requested != null) return false
            requested = playback
            return try {
                context.startForegroundService(Intent(context, VideoPlaybackService::class.java))
                true
            } catch (_: IllegalStateException) {
                requested = null
                false
            } catch (_: SecurityException) {
                requested = null
                false
            }
        }

        fun update(playback: Playback) {
            if (requested === playback) instance?.render(playback)
        }

        fun stop(context: Context, playback: Playback) {
            if (requested !== playback) return
            requested = null
            context.stopService(Intent(context, VideoPlaybackService::class.java))
        }
    }
}
