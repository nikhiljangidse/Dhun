package com.nikhil.dhun.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nikhil.dhun.data.discover.WebTrack
import com.nikhil.dhun.playback.PlayerConnection

/** Plays the 30-second online preview of a suggested song (pauses your music first). */
object PreviewPlayer {
    var playingId by mutableStateOf<Long?>(null)
        private set
    var loadingId by mutableStateOf<Long?>(null)
        private set

    private var player: MediaPlayer? = null

    fun toggle(context: Context, t: WebTrack) {
        if (playingId == t.id || loadingId == t.id) {
            stop()
            return
        }
        val url = t.preview
        if (url == null) {
            toast(context, "No preview for this song")
            return
        }
        stop()
        PlayerConnection.pause()
        loadingId = t.id
        val m = MediaPlayer()
        player = m
        try {
            m.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            m.setDataSource(url)
            m.setOnPreparedListener { mp ->
                if (player === mp) {
                    loadingId = null
                    playingId = t.id
                    mp.start()
                }
            }
            m.setOnCompletionListener { mp -> if (player === mp) stop() }
            m.setOnErrorListener { mp, _, _ ->
                if (player === mp) {
                    stop()
                    toast(context, "Preview could not play. Check your internet.")
                }
                true
            }
            m.prepareAsync()
        } catch (e: Exception) {
            stop()
            toast(context, "Preview could not play")
        }
    }

    fun stop() {
        player?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // not started yet
            }
            it.release()
        }
        player = null
        playingId = null
        loadingId = null
    }
}
