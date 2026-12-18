package com.nikhil.dhun.data.discover

import android.content.Context
import android.content.SharedPreferences
import com.nikhil.dhun.data.Duplicates
import com.nikhil.dhun.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp

// ---------------------------------------------------------------- Taste profile

data class TasteArtist(val name: String, val score: Double, val songCount: Int)

/** "Arijit Singh, Shilpa Rao" / "Udit Narayan - Topic" / "A feat. B" -> clean single names. */
fun splitArtists(raw: String): List<String> {
    val cleaned = raw.replace(" - Topic", "", ignoreCase = true).replace("- Topic", "", ignoreCase = true)
    val separators = listOf(",", "&", "/", ";", " feat. ", " feat ", " ft. ", " ft ", " featuring ", " x ", " and ", " | ")
    var parts = listOf(cleaned)
    for (sep in separators) parts = parts.flatMap { it.split(sep, ignoreCase = true) }
    return parts.map { it.trim() }
        .filter { it.length > 1 && !it.equals("unknown artist", true) && !it.contains("various", true) }
}

object Taste {
    /**
     * Artists you like most: every song on the phone counts a little, songs you listened to
     * count much more, and recent listening counts the most (fades over ~a month).
     */
    fun topArtists(songs: List<Song>, heard: Map<Long, Long>, limit: Int): List<TasteArtist> {
        val now = System.currentTimeMillis()
        val month = 30.0 * 24 * 3600 * 1000
        val score = HashMap<String, Double>()
        val display = HashMap<String, String>()
        val counts = HashMap<String, Int>()
        for (s in songs) {
            val artists = splitArtists(s.artist)
            if (artists.isEmpty()) continue
            val h = heard[s.id]
            val w = 1.0 + if (h != null) 1.0 + 5.0 * exp(-(now - h) / month) else 0.0
            for (a in artists) {
                val k = a.lowercase()
                score[k] = (score[k] ?: 0.0) + w / artists.size
                display.putIfAbsent(k, a)
                counts[k] = (counts[k] ?: 0) + 1
            }
        }
        return score.entries.sortedByDescending { it.value }.take(limit)
            .map { TasteArtist(display.getValue(it.key), it.value, counts[it.key] ?: 0) }
    }
}

/** Is a catalogue song already on the phone? (by cleaned-up title) */
class OwnedIndex(songs: List<Song>) {
    private val byTitle = HashMap<String, Song>().apply {
        songs.forEach { s ->
            val n = Duplicates.normalize(s.title)
            if (n.isNotEmpty()) putIfAbsent(n, s)
        }
    }
    private val artists = songs.flatMap { splitArtists(it.artist) }.map { it.lowercase() }.toHashSet()

    /** The phone's copy of a catalogue song, if there is one. */
    fun find(t: WebTrack): Song? {
        val n = Duplicates.normalize(t.title)
        if (n.isEmpty()) return null
        byTitle[n]?.let { return it }
        // Downloaded files often have long names like "kesariya brahmastra arijit singh".
        if (n.length < 8) return null
        return byTitle.entries.firstOrNull { it.key.length > n.length && it.key.contains(n) }?.value
    }

    fun owns(t: WebTrack): Boolean = find(t) != null

    fun hasArtist(name: String) = name.lowercase() in artists
}

private fun trackKey(t: WebTrack) = Duplicates.normalize(t.title) + "|" + t.artist.lowercase()

// ---------------------------------------------------------------- Recommendations

data class RecSection(val title: String, val subtitle: String, val tracks: List<WebTrack>)

enum class Mood(val label: String, val query: String) {
    ROMANTIC("Romantic", "bollywood romantic"),
    SAD("Sad", "bollywood sad songs"),
    PARTY("Party", "bollywood party"),
    CHILL("Chill", "bollywood lofi"),
    RETRO("90s", "90s bollywood"),
    BHAKTI("Bhakti", "bhajan"),
    WORKOUT("Workout", "bollywood workout"),
    PUNJABI("Punjabi", "punjabi hits"),
}

object Recommender {
    private class ArtistResult(val name: String, val radio: List<WebTrack>, val related: List<WebArtist>)

    suspend fun forYou(songs: List<Song>, heard: Map<Long, Long>, hidden: Set<Long>): List<RecSection> =
        withContext(Dispatchers.IO) {
            val top = Taste.topArtists(songs, heard, 6)
            if (top.isEmpty()) return@withContext emptyList()
            val owned = OwnedIndex(songs)
            val topNames = top.map { it.name.lowercase() }.toSet()

            val results = coroutineScope {
                top.map { ta ->
                    async {
                        val a = Deezer.findArtist(ta.name) ?: return@async null
                        ArtistResult(a.name, Deezer.artistRadio(a.id, 50), Deezer.relatedArtists(a.id, 8))
                    }
                }.awaitAll().filterNotNull()
            }

            val seen = HashSet<String>()
            val sections = ArrayList<RecSection>()
            for (r in results) {
                val perArtist = HashMap<Long, Int>()
                val picks = ArrayList<WebTrack>()
                for (t in r.radio) {
                    if (picks.size >= 10) break
                    if (t.id in hidden || owned.owns(t)) continue
                    if ((perArtist[t.artistId] ?: 0) >= 3) continue
                    if (!seen.add(trackKey(t))) continue
                    perArtist[t.artistId] = (perArtist[t.artistId] ?: 0) + 1
                    picks += t
                }
                if (picks.size >= 3) {
                    sections += RecSection("Because you play ${r.name}", "Similar songs not on your phone", picks)
                }
            }

            // Artists you don't have yet, related to the ones you love.
            val newArtists = results.flatMap { it.related }
                .distinctBy { it.id }
                .filter { it.name.lowercase() !in topNames && !owned.hasArtist(it.name) }
                .sortedByDescending { it.fans }
                .take(6)
            if (newArtists.isNotEmpty()) {
                val tracks = coroutineScope {
                    newArtists.map { a -> async { Deezer.topTracks(a.id, 5) } }.awaitAll()
                }
                val picks = ArrayList<WebTrack>()
                tracks.forEach { list ->
                    list.filter { it.id !in hidden && !owned.owns(it) }
                        .filter { seen.add(trackKey(it)) }
                        .take(2)
                        .forEach { picks += it }
                }
                if (picks.size >= 3) {
                    val names = newArtists.take(3).joinToString(", ") { it.name }
                    sections.add(minOf(1, sections.size), RecSection("Artists you might like", names, picks))
                }
            }
            sections
        }

    suspend fun mood(mood: Mood, songs: List<Song>, heard: Map<Long, Long>, hidden: Set<Long>): List<WebTrack> =
        withContext(Dispatchers.IO) {
            val tracks = Deezer.moodTracks(mood.query)
            val owned = OwnedIndex(songs)
            val liked = Taste.topArtists(songs, heard, 25).map { it.name.lowercase() }.toSet()
            val seen = HashSet<String>()
            tracks.filter { it.id !in hidden && !owned.owns(it) && seen.add(trackKey(it)) }
                // Songs by artists you already like come first (stable sort keeps the rest in order).
                .sortedByDescending { t -> splitArtists(t.artist).any { it.lowercase() in liked } }
                .take(60)
        }
}

// ---------------------------------------------------------------- Saved & hidden

/** "To download" list, "not interested" songs, and a cache of the For-you page. */
object DiscoverStore {
    private const val PREFS = "dhun_discover"
    private const val CACHE_MS = 12L * 3600 * 1000
    private var prefs: SharedPreferences? = null

    private val _saved = MutableStateFlow<List<WebTrack>>(emptyList())
    val saved: StateFlow<List<WebTrack>> = _saved.asStateFlow()

    private val _hidden = MutableStateFlow<Set<Long>>(emptySet())
    val hidden: StateFlow<Set<Long>> = _hidden.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _saved.value = parseTracks(p.getString("saved", null))
        _hidden.value = try {
            val arr = JSONArray(p.getString("hidden", "[]"))
            (0 until arr.length()).map { arr.getLong(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun isSaved(id: Long) = _saved.value.any { it.id == id }

    @Synchronized
    fun toggleSaved(context: Context, t: WebTrack): Boolean {
        init(context)
        val now = if (isSaved(t.id)) _saved.value.filterNot { it.id == t.id } else listOf(t) + _saved.value
        _saved.value = now
        prefs?.edit()?.putString("saved", tracksJson(now).toString())?.apply()
        return now.any { it.id == t.id }
    }

    @Synchronized
    fun hide(context: Context, t: WebTrack) {
        init(context)
        _hidden.value = _hidden.value + t.id
        prefs?.edit()?.putString("hidden", JSONArray(_hidden.value.toList()).toString())?.remove("for_you")?.apply()
    }

    fun cachedForYou(context: Context): List<RecSection>? {
        init(context)
        val p = prefs ?: return null
        if (System.currentTimeMillis() - p.getLong("for_you_at", 0L) > CACHE_MS) return null
        return try {
            val arr = JSONArray(p.getString("for_you", null) ?: return null)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                RecSection(o.getString("title"), o.getString("subtitle"), parseTracks(o.getJSONArray("tracks").toString()))
            }
        } catch (e: Exception) {
            null
        }
    }

    fun cacheForYou(context: Context, sections: List<RecSection>) {
        init(context)
        val arr = JSONArray()
        sections.forEach {
            arr.put(JSONObject().put("title", it.title).put("subtitle", it.subtitle).put("tracks", tracksJson(it.tracks)))
        }
        prefs?.edit()?.putString("for_you", arr.toString())?.putLong("for_you_at", System.currentTimeMillis())?.apply()
    }

    private fun tracksJson(list: List<WebTrack>): JSONArray {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id).put("title", t.title).put("artist", t.artist).put("artistId", t.artistId)
                    .put("album", t.album).put("cover", t.cover ?: "").put("preview", t.preview ?: "")
                    .put("duration", t.durationSec)
            )
        }
        return arr
    }

    private fun parseTracks(raw: String?): List<WebTrack> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                WebTrack(
                    id = o.getLong("id"),
                    title = o.getString("title"),
                    artist = o.optString("artist"),
                    artistId = o.optLong("artistId"),
                    album = o.optString("album"),
                    cover = o.optString("cover").takeIf { c -> c.isNotBlank() },
                    preview = o.optString("preview").takeIf { c -> c.isNotBlank() },
                    durationSec = o.optInt("duration"),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
