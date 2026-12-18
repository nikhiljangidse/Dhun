package com.nikhil.dhun.data

import android.content.Context
import org.json.JSONArray

/**
 * Notices songs that appear on the phone after the last library scan (e.g. something you just
 * downloaded) and puts them at the top of a "New downloads" playlist.
 */
object NewDownloads {
    const val PLAYLIST_NAME = "New downloads"
    private const val PREFS = "dhun_imports"

    /** Returns the songs that are new since the last call. The very first call only remembers. */
    @Synchronized
    fun process(context: Context, songs: List<Song>): List<Song> {
        if (songs.isEmpty()) return emptyList()
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = songs.map { it.id }
        val known = try {
            val arr = JSONArray(p.getString("known", null) ?: "[]")
            (0 until arr.length()).map { arr.getLong(it) }.toHashSet()
        } catch (e: Exception) {
            HashSet()
        }
        val firstRun = !p.getBoolean("ready", false)
        p.edit().putString("known", JSONArray(current).toString()).putBoolean("ready", true).apply()
        if (firstRun) return emptyList()

        val fresh = songs.filter { it.id !in known }.sortedByDescending { it.dateAdded }
        if (fresh.isEmpty()) return emptyList()
        PlaylistStore.init(context)
        val playlist = PlaylistStore.playlists.value.firstOrNull { it.name == PLAYLIST_NAME }
        val id = playlist?.id ?: PlaylistStore.create(context, PLAYLIST_NAME)
        PlaylistStore.addSongsFirst(context, id, fresh.map { it.id })
        return fresh
    }
}
