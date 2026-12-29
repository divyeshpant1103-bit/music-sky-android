package com.divyesh.musicsky

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService

class SpotifyListener : NotificationListenerService() {
    companion object {
        private const val SPOTIFY_PACKAGE = "com.spotify.music"

        fun isEnabled(context: Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val target = ComponentName(context, SpotifyListener::class.java).flattenToString()
            return flat.split(":").any { it.equals(target, ignoreCase = true) }
        }
    }

    private var sessionManager: MediaSessionManager? = null
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            attachSpotifyControllers(controllers)
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val mgr = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        sessionManager = mgr
        val cn = ComponentName(this, SpotifyListener::class.java)
        runCatching {
            mgr.addOnActiveSessionsChangedListener(sessionsChangedListener, cn)
            attachSpotifyControllers(mgr.getActiveSessions(cn))
        }
    }

    override fun onListenerDisconnected() {
        detachAll()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        detachAll()
        super.onDestroy()
    }

    private fun detachAll() {
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
        callbacks.forEach { (controller, cb) ->
            runCatching { controller.unregisterCallback(cb) }
        }
        callbacks.clear()
    }

    private fun attachSpotifyControllers(controllers: List<MediaController>?) {
        val spotifyControllers = controllers
            ?.filter { it.packageName == SPOTIFY_PACKAGE }
            ?: emptyList()

        // Drop stale controllers
        val stale = callbacks.keys.filter { existing ->
            spotifyControllers.none { it.sessionToken == existing.sessionToken }
        }
        stale.forEach { ctrl ->
            callbacks.remove(ctrl)?.let { runCatching { ctrl.unregisterCallback(it) } }
        }

        // Attach new Spotify controllers
        for (ctrl in spotifyControllers) {
            if (callbacks.keys.any { it.sessionToken == ctrl.sessionToken }) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    recordIfPlaying(ctrl, metadata, ctrl.playbackState)
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    recordIfPlaying(ctrl, ctrl.metadata, state)
                }

                override fun onSessionDestroyed() {
                    callbacks.remove(ctrl)
                }
            }
            ctrl.registerCallback(cb)
            callbacks[ctrl] = cb
            recordIfPlaying(ctrl, ctrl.metadata, ctrl.playbackState)
        }
    }

    private fun recordIfPlaying(
        controller: MediaController,
        metadata: MediaMetadata?,
        state: PlaybackState?
    ) {
        if (state?.state != PlaybackState.STATE_PLAYING) return
        val meta = metadata ?: return
        val song = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: return
        val album = meta.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "Single"
        val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        SkyStore.onTrack(applicationContext, song, artist, album, art)
    }
}
