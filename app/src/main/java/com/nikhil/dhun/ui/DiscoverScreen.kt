package com.nikhil.dhun.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nikhil.dhun.data.Song
import com.nikhil.dhun.data.discover.DiscoverStore
import com.nikhil.dhun.data.discover.Mood
import com.nikhil.dhun.data.discover.OwnedIndex
import com.nikhil.dhun.data.discover.RecSection
import com.nikhil.dhun.data.discover.Recommender
import com.nikhil.dhun.data.discover.Taste
import com.nikhil.dhun.data.discover.WebTrack
import com.nikhil.dhun.ui.theme.DhunColors
import kotlinx.coroutines.launch

private const val TAB_FOR_YOU = "for_you"
private const val TAB_SAVED = "saved"

@Composable
fun DiscoverScreen(
    songs: List<Song>,
    heard: Map<Long, Long>,
    onBack: () -> Unit,
    onPlayLocal: (Song) -> Unit,
    bottomPadding: Dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(TAB_FOR_YOU) }
    val saved by DiscoverStore.saved.collectAsState()
    val hidden by DiscoverStore.hidden.collectAsState()
    var forYou by remember { mutableStateOf(DiscoverStore.cachedForYou(context)) }
    var moodLists by remember { mutableStateOf<Map<String, List<WebTrack>>>(emptyMap()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val owned = remember(songs) { OwnedIndex(songs) }
    val taste = remember(songs, heard) { Taste.topArtists(songs, heard, 6) }

    fun load(force: Boolean) {
        if (loading) return
        val which = tab
        if (which == TAB_SAVED) return
        if (!force && which == TAB_FOR_YOU && forYou != null) return
        if (!force && which != TAB_FOR_YOU && moodLists[which] != null) return
        scope.launch {
            loading = true
            error = null
            try {
                if (which == TAB_FOR_YOU) {
                    if (taste.isEmpty()) {
                        error = "Play a few songs first, so Dhun can learn your taste."
                    } else {
                        val r = Recommender.forYou(songs, heard, hidden)
                        if (r.isEmpty()) {
                            error = "Couldn't get suggestions. Check your internet and try again."
                        } else {
                            forYou = r
                            DiscoverStore.cacheForYou(context, r)
                        }
                    }
                } else {
                    val mood = Mood.valueOf(which)
                    val r = Recommender.mood(mood, songs, heard, hidden)
                    if (r.isEmpty()) error = "Couldn't get ${mood.label} songs. Check your internet and try again."
                    else moodLists = moodLists + (which to r)
                }
            } catch (e: Exception) {
                error = "Something went wrong (${e.javaClass.simpleName}). Try again."
            }
            loading = false
        }
    }

    LaunchedEffect(tab) {
        error = null
        load(false)
    }
    DisposableEffect(Unit) { onDispose { PreviewPlayer.stop() } }

    val onHide: (WebTrack) -> Unit = { t ->
        DiscoverStore.hide(context, t)
        forYou = forYou?.map { s -> s.copy(tracks = s.tracks.filterNot { it.id == t.id }) }
        moodLists = moodLists.mapValues { (_, list) -> list.filterNot { it.id == t.id } }
        toast(context, "Won't suggest this again")
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = DhunColors.Text)
            }
            Column(Modifier.weight(1f)) {
                Text("Discover", color = DhunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("Songs for your taste that aren't on your phone", color = DhunColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tab != TAB_SAVED) {
                IconButton(onClick = { load(true) }, enabled = !loading) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh suggestions", tint = DhunColors.Text)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp),
        ) {
            item { TabChip("For you", tab == TAB_FOR_YOU) { tab = TAB_FOR_YOU } }
            item { TabChip(if (saved.isEmpty()) "Saved" else "Saved · ${saved.size}", tab == TAB_SAVED) { tab = TAB_SAVED } }
            items(Mood.entries.toList()) { m -> TabChip(m.label, tab == m.name) { tab = m.name } }
        }

        val tracksForTab: List<WebTrack>? = when (tab) {
            TAB_FOR_YOU -> null
            TAB_SAVED -> saved
            else -> moodLists[tab]
        }
        val hasContent = when (tab) {
            TAB_FOR_YOU -> !forYou.isNullOrEmpty()
            TAB_SAVED -> true
            else -> !tracksForTab.isNullOrEmpty()
        }

        Box(Modifier.weight(1f)) {
            when {
                loading && !hasContent -> LoadingState(taste.map { it.name }, tab)
                error != null && !hasContent -> ErrorState(error!!) { load(true) }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPadding)) {
                    if (loading) {
                        item(key = "progress") {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(3.dp),
                                color = DhunColors.Accent,
                                trackColor = DhunColors.Chip,
                            )
                        }
                    }
                    when (tab) {
                        TAB_FOR_YOU -> {
                            if (taste.isNotEmpty()) {
                                item(key = "taste") {
                                    Text(
                                        "Based on what you play most: " + taste.joinToString(", ") { it.name },
                                        color = DhunColors.Muted,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            forYou.orEmpty().forEachIndexed { i, s ->
                                item(key = "h_$i") { SectionTitle(s) }
                                items(s.tracks, key = { "s${i}_${it.id}" }) { t ->
                                    WebTrackRow(t, owned.find(t), saved.any { it.id == t.id }, onHide, onPlayLocal)
                                }
                            }
                        }
                        TAB_SAVED -> {
                            if (saved.isEmpty()) {
                                item(key = "empty") {
                                    SectionEmpty(
                                        "Your to-download list",
                                        "Tap the bookmark on any suggested song to save it here. Search it on Google, download it, and it gets a tick here and lands in your New downloads playlist.",
                                    )
                                }
                            } else {
                                val sorted = saved.sortedBy { owned.owns(it) }
                                items(sorted, key = { "sv_${it.id}" }) { t ->
                                    WebTrackRow(t, owned.find(t), true, onHide = null, onPlayLocal = onPlayLocal, savedTab = true)
                                }
                            }
                        }
                        else -> {
                            items(tracksForTab.orEmpty(), key = { "m_${it.id}" }) { t ->
                                WebTrackRow(t, owned.find(t), saved.any { it.id == t.id }, onHide, onPlayLocal)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(if (on) DhunColors.Accent else DhunColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (on) DhunColors.OnAccent else DhunColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionTitle(s: RecSection) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)) {
        Text(s.title, color = DhunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(s.subtitle, color = DhunColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LoadingState(artists: List<String>, tab: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = DhunColors.Accent)
        Spacer(Modifier.height(18.dp))
        Text("Finding songs you'll like…", color = DhunColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (tab == TAB_FOR_YOU && artists.isNotEmpty()) {
            Text(
                "Looking for music like " + artists.take(3).joinToString(", "),
                color = DhunColors.Muted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = DhunColors.Muted, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, color = DhunColors.Text, fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = DhunColors.Accent, contentColor = DhunColors.OnAccent),
        ) { Text("Try again", fontWeight = FontWeight.Bold) }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast(context, "No app found to open this")
    }
}

private fun googleSearch(context: Context, t: WebTrack) {
    openUrl(context, "https://www.google.com/search?q=" + Uri.encode("${t.title} ${t.artist} song"))
}

@Composable
private fun WebTrackRow(
    t: WebTrack,
    local: Song?,
    isSaved: Boolean,
    onHide: ((WebTrack) -> Unit)?,
    onPlayLocal: (Song) -> Unit,
    savedTab: Boolean = false,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val playing = PreviewPlayer.playingId == t.id
    val preparing = PreviewPlayer.loadingId == t.id
    val query = Uri.encode("${t.title} ${t.artist}")
    val onPhone = local != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (onPhone) "Play from your phone" else "Play 30 second preview") {
                if (local != null) {
                    PreviewPlayer.stop()
                    onPlayLocal(local)
                } else {
                    PreviewPlayer.toggle(context, t)
                }
            }
            .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(DhunColors.Surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = DhunColors.Muted, modifier = Modifier.size(22.dp))
            if (t.cover != null) {
                AsyncImage(model = t.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
            Box(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = if (playing || preparing) 0.55f else 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    preparing -> CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                    playing -> EqualizerBars(playing = true, color = DhunColors.Accent)
                    onPhone -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = DhunColors.Accent, modifier = Modifier.size(24.dp))
                    else -> Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                t.title,
                color = if (playing) DhunColors.Accent else DhunColors.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · "),
                color = DhunColors.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onPhone) {
                Text("On your phone · tap to play", color = DhunColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (savedTab && !onPhone) {
            IconButton(onClick = { googleSearch(context, t) }) {
                Icon(Icons.Rounded.Search, contentDescription = "Search on Google", tint = DhunColors.Accent)
            }
        } else if (!savedTab) {
            IconButton(onClick = {
                val nowSaved = DiscoverStore.toggleSaved(context, t)
                toast(context, if (nowSaved) "Saved to your to-download list" else "Removed from saved")
            }) {
                Icon(
                    if (isSaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (isSaved) "Remove from saved" else "Save to download later",
                    tint = if (isSaved) DhunColors.Accent else DhunColors.Muted,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = DhunColors.Muted)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Search on Google") }, onClick = {
                    menu = false
                    googleSearch(context, t)
                })
                DropdownMenuItem(text = { Text(if (playing) "Stop preview" else "Play 30 s preview") }, onClick = {
                    menu = false
                    PreviewPlayer.toggle(context, t)
                })
                DropdownMenuItem(text = { Text("Find on YouTube") }, onClick = {
                    menu = false
                    openUrl(context, "https://www.youtube.com/results?search_query=$query")
                })
                DropdownMenuItem(text = { Text("Find on JioSaavn") }, onClick = {
                    menu = false
                    openUrl(context, "https://www.jiosaavn.com/search/$query")
                })
                DropdownMenuItem(text = { Text("Find on Spotify") }, onClick = {
                    menu = false
                    openUrl(context, "https://open.spotify.com/search/$query")
                })
                DropdownMenuItem(text = { Text("Copy song name") }, onClick = {
                    menu = false
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Song", "${t.title} - ${t.artist}"))
                    toast(context, "Copied")
                })
                if (savedTab) {
                    DropdownMenuItem(text = { Text("Remove from saved") }, onClick = {
                        menu = false
                        DiscoverStore.toggleSaved(context, t)
                    })
                }
                if (onHide != null) {
                    DropdownMenuItem(text = { Text("Not interested") }, onClick = {
                        menu = false
                        if (PreviewPlayer.playingId == t.id) PreviewPlayer.stop()
                        onHide(t)
                    })
                }
            }
        }
    }
}
