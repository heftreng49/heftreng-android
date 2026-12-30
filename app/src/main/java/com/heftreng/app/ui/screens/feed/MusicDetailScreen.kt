package com.heftreng.app.ui.screens.feed

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.heftreng.app.data.model.Post
import com.heftreng.app.navigation.Screen
import com.heftreng.app.ui.component.ConnectedPostCard
import com.heftreng.app.ui.theme.Background
import com.heftreng.app.ui.theme.Divider
import com.heftreng.app.ui.theme.Muted
import com.heftreng.app.ui.theme.OnBackground
import com.heftreng.app.ui.theme.Primary
import com.heftreng.app.ui.theme.SurfaceVar
import com.heftreng.app.util.MusicDraft
import com.heftreng.app.util.MusicPlayerManager
import com.heftreng.app.util.MusicRepository
import com.heftreng.app.util.MusicTrack
import com.heftreng.app.util.Sound
import com.heftreng.app.util.SoundRepository
import com.heftreng.app.util.musicTrack
import com.heftreng.app.viewmodel.FeedViewModel
import com.heftreng.app.viewmodel.SettingsViewModel
import com.heftreng.app.viewmodel.SocialViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Instagram'daki "ses sayfası": parçanın kapağı/adı, dinleme, kaydet, "Bu sesi kullan"
 * ve bu sesi kullanan gönderiler. Gönderide ad altındaki ses satırına dokununca açılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicDetailScreen(
    navController : NavController,
    provider      : String,
    trackId       : String,
    feedVm        : FeedViewModel     = hiltViewModel(),
    socialVm      : SocialViewModel   = hiltViewModel(),
    settingsVm    : SettingsViewModel = hiltViewModel(),
) {
    val language by settingsVm.language.collectAsState()
    val ku      = language == "ku"
    val context = LocalContext.current
    val scope   = rememberCoroutineScope()
    val myUid   = remember { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }
    val key     = "detail:$provider:$trackId"

    var loading   by remember { mutableStateOf(true) }
    var track     by remember { mutableStateOf<MusicTrack?>(null) }
    var sound     by remember { mutableStateOf<Sound?>(null) }
    var removed   by remember { mutableStateOf(false) }
    var posts     by remember { mutableStateOf<List<Post>>(emptyList()) }
    var saved     by remember { mutableStateOf(false) }

    val play by remember(key) {
        MusicPlayerManager.state
            .map { if (it.key == key) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    LaunchedEffect(provider, trackId) {
        loading = true
        try {
            val snap = FirebaseFirestore.getInstance().collection("feed")
                .whereEqualTo("musicProvider", provider)
                .whereEqualTo("musicTrackId", trackId)
                .limit(40).get().await()
            posts = snap.documents
                .mapNotNull { with(feedVm) { it.toPost() } }
                .filter { it.moderationStatus != "removed" }
                .sortedByDescending { it.ts?.seconds ?: 0L }

            var t = posts.firstNotNullOfOrNull { it.musicTrack() }
            if (provider == MusicRepository.PROVIDER_SOUND) {
                val s = SoundRepository.get(trackId)
                sound = s
                if (s != null) t = s.toTrack() else removed = true
            }
            track = t
            if (myUid.isNotBlank() && t != null) saved = "${t.provider}:${t.trackId}" in SoundRepository.savedKeys(myUid)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        loading = false
    }

    DisposableEffect(key) { onDispose { MusicPlayerManager.stopIfKey(key) } }

    Scaffold(
        containerColor = Background,
        topBar = {
            TopAppBar(
                title = { Text(if (ku) "Deng" else "Ses", color = OnBackground, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = OnBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background),
            )
        },
    ) { padding ->
        val t = track
        when {
            loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Primary)
            }
            t == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    if (ku) "Ev deng nema heye" else "Bu ses artık mevcut değil",
                    color = Muted, fontSize = 15.sp,
                )
            }
            else -> LazyColumn(
                modifier       = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 80.dp),
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(
                                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).background(Primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (t.coverUrl.isNotBlank()) {
                                    AsyncImage(model = t.coverUrl, contentDescription = null,
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(40.dp))
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(t.title, color = OnBackground, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(t.artist.ifBlank { "—" }, color = Muted, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val count = sound?.usageCount?.toInt()?.coerceAtLeast(posts.size) ?: posts.size
                                Text(
                                    "$count " + if (ku) "post" else "gönderi",
                                    color = Muted, fontSize = 13.sp,
                                )
                            }
                            Box(
                                modifier = Modifier.size(52.dp).clip(CircleShape).background(Primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                IconButton(onClick = {
                                    val clip = if (t.isFull) t.copy(startMs = 0, durationMs = MusicRepository.MAX_CLIP_MS)
                                               else t.copy(startMs = 0, durationMs = 0)
                                    MusicPlayerManager.toggle(context, clip, key)
                                }) {
                                    when {
                                        play.loading   -> CircularProgressIndicator(Modifier.size(22.dp), color = androidx.compose.ui.graphics.Color.White, strokeWidth = 2.dp)
                                        play.isPlaying -> Icon(Icons.Default.Pause, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(28.dp))
                                        else           -> Icon(Icons.Default.PlayArrow, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(30.dp))
                                    }
                                }
                            }
                        }
                        if (play.failed) {
                            Text(if (ku) "Ev deng nayê lêdan" else "Ses oynatılamıyor", color = com.heftreng.app.ui.theme.Error, fontSize = 12.sp)
                        }
                        if (removed) {
                            Text(
                                if (ku) "Ev deng ji aliyê xwediyê wê hat jêbirin."
                                else    "Bu ses sahibi tarafından silinmiş. Eski gönderilerde çalmayabilir.",
                                color = Muted, fontSize = 12.sp,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val now = !saved
                                    saved = now
                                    scope.launch {
                                        try { SoundRepository.setSaved(myUid, t, now) }
                                        catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { saved = !now }
                                    }
                                },
                                shape    = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, null,
                                    tint = if (saved) Primary else Muted, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    if (saved) { if (ku) "Hat tomarkirin" else "Kaydedildi" } else { if (ku) "Tomar bike" else "Kaydet" },
                                    color = OnBackground, fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Button(
                                onClick = {
                                    MusicPlayerManager.stop()
                                    MusicDraft.pending.value = t
                                    navController.navigate(Screen.Feed.route) {
                                        popUpTo(Screen.Feed.route) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                enabled  = !removed,
                                shape    = RoundedCornerShape(12.dp),
                                colors   = ButtonDefaults.buttonColors(containerColor = Primary),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (ku) "Vê dengê bi kar bîne" else "Bu sesi kullan",
                                    color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    HorizontalDivider(color = Divider, thickness = 0.5.dp)
                }
                if (posts.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            Text(if (ku) "Hê post tune" else "Henüz bu sesi kullanan gönderi yok", color = Muted, fontSize = 14.sp)
                        }
                    }
                } else {
                    items(posts, key = { it.id }) { post ->
                        ConnectedPostCard(
                            post          = post,
                            navController = navController,
                            feedVm        = feedVm,
                            socialVm      = socialVm,
                            language      = language,
                        )
                        HorizontalDivider(color = Divider, thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}
