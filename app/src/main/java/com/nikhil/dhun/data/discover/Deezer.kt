package com.nikhil.dhun.data.discover

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A song from the online catalogue (not on the phone). */
data class WebTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val album: String,
    val cover: String?,
    val preview: String?,
    val durationSec: Int,
)

data class WebArtist(val id: Long, val name: String, val picture: String?, val fans: Int)

/**
 * Deezer's public catalogue API (no account or key needed).
 * Every call is blocking: run it on Dispatchers.IO. Any problem returns null / empty.
 */
object Deezer {
    private const val BASE = "https://api.deezer.com"

    private fun get(path: String): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Dhun/1.9 (Android music player)")
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            if (json.has("error")) null else json
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun enc(s: String) = Uri.encode(s)

    private fun data(json: JSONObject?): JSONArray = json?.optJSONArray("data") ?: JSONArray()

    private fun parseTrack(o: JSONObject): WebTrack? {
        val id = o.optLong("id", 0L)
        if (id == 0L) return null
        val title = o.optString("title_short").ifBlank { o.optString("title") }
        if (title.isBlank()) return null
        val artist = o.optJSONObject("artist")
        val album = o.optJSONObject("album")
        return WebTrack(
            id = id,
            title = title,
            artist = artist?.optString("name").orEmpty(),
            artistId = artist?.optLong("id", 0L) ?: 0L,
            album = album?.optString("title").orEmpty(),
            cover = album?.optString("cover_medium")?.takeIf { it.startsWith("http") }
                ?: album?.optString("cover")?.takeIf { it.startsWith("http") },
            preview = o.optString("preview").takeIf { it.startsWith("http") },
            durationSec = o.optInt("duration", 0),
        )
    }

    private fun parseTracks(arr: JSONArray): List<WebTrack> =
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseTrack) }

    private fun parseArtist(o: JSONObject): WebArtist? {
        val id = o.optLong("id", 0L)
        val name = o.optString("name")
        if (id == 0L || name.isBlank()) return null
        return WebArtist(id, name, o.optString("picture_medium").takeIf { it.startsWith("http") }, o.optInt("nb_fan", 0))
    }

    /** Best match for an artist name from the phone's tags. */
    fun findArtist(name: String): WebArtist? {
        val arr = data(get("/search/artist?q=${enc(name)}&limit=5"))
        val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseArtist) }
        if (list.isEmpty()) return null
        val want = name.lowercase().filter { it.isLetterOrDigit() }
        return list.firstOrNull { it.name.lowercase().filter { c -> c.isLetterOrDigit() } == want }
            ?: list.maxByOrNull { it.fans }
    }

    /** Songs Deezer's "artist radio" picks: this artist and similar ones. */
    fun artistRadio(artistId: Long, limit: Int = 40): List<WebTrack> =
        parseTracks(data(get("/artist/$artistId/radio?limit=$limit")))

    fun topTracks(artistId: Long, limit: Int = 10): List<WebTrack> =
        parseTracks(data(get("/artist/$artistId/top?limit=$limit")))

    fun relatedArtists(artistId: Long, limit: Int = 10): List<WebArtist> {
        val arr = data(get("/artist/$artistId/related?limit=$limit"))
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseArtist) }
    }

    /** Tracks from the biggest public playlists matching a mood, e.g. "bollywood romantic". */
    fun moodTracks(query: String, playlists: Int = 2, perPlaylist: Int = 60): List<WebTrack> {
        val arr = data(get("/search/playlist?q=${enc(query)}&limit=8"))
        val ids = (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it) }
            .filter { it.optInt("nb_tracks", 0) >= 15 }
            .map { it.optLong("id", 0L) }
            .filter { it != 0L }
            .take(playlists)
        val fromPlaylists = ids.flatMap { parseTracks(data(get("/playlist/$it/tracks?limit=$perPlaylist"))) }
        if (fromPlaylists.isNotEmpty()) return fromPlaylists
        // Fallback: plain track search.
        return parseTracks(data(get("/search/track?q=${enc(query)}&limit=50")))
    }
}
