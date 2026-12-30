package com.heftreng.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.heftreng.app.ui.theme.Divider
import com.heftreng.app.ui.theme.Error
import com.heftreng.app.ui.theme.HeftSurface
import com.heftreng.app.ui.theme.Muted
import com.heftreng.app.ui.theme.OnBackground
import com.heftreng.app.ui.theme.Primary
import com.heftreng.app.ui.theme.SurfaceVar
import com.heftreng.app.util.MusicPlayerManager
import com.heftreng.app.util.MusicRepository
import com.heftreng.app.util.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
//  Gönderideki / yazma ekranındaki müzik rozeti
//  Kapak + şarkı adı + sanatçı + oynat/duraklat + ilerleme çubuğu.
//  onRemove verilirse (yazma ekranı) sağda "kaldır" düğmesi çıkar.
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PostMusicBadge(
    track       : MusicTrack,
    instanceKey : String,
    language    : String = "tr",
    modifier    : Modifier = Modifier,
    onRemove    : (() -> Unit)? = null,
    onEdit      : (() -> Unit)? = null,   // yazma ekranında "kısmı değiştir" (makas)
) {
    val context = LocalContext.current
    val ku = language == "ku"
    val secs = (track.playLengthMs + 500) / 1000

    // Sadece bu örneğin durumu: başka kart çalarken bu rozet yeniden çizilmez.
    val play by remember(instanceKey) {
        MusicPlayerManager.state
            .map { if (it.key == instanceKey) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    val isPlaying = play.isPlaying
    val loading   = play.loading
    val failed    = play.failed
    val progress  = play.progress

    // Kart ekrandan çıkınca (liste kaydırma / ekran kapanma) bu karttaki müzik susar.
    DisposableEffect(instanceKey) {
        onDispose { MusicPlayerManager.stopIfKey(instanceKey) }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceVar)
            .border(0.7.dp, Divider, RoundedCornerShape(14.dp))
            .clickable { MusicPlayerManager.toggle(context, track, instanceKey) }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Kapak + oynat/duraklat
        Box(modifier = Modifier.size(50.dp), contentAlignment = Alignment.Center) {
            if (track.coverUrl.isNotBlank()) {
                AsyncImage(
                    model              = track.coverUrl,
                    contentDescription = null,
                    modifier           = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                    contentScale       = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(24.dp))
                }
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier    = Modifier.size(16.dp),
                        color       = Color.White,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) {
                            if (ku) "Rawestîne" else "Duraklat"
                        } else {
                            if (ku) "Lêde" else "Oynat"
                        },
                        tint     = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Şarkı bilgisi
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                track.title,
                color      = OnBackground,
                fontSize   = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines   = 1,
                overflow   = TextOverflow.Ellipsis,
            )
            if (track.artist.isNotBlank()) {
                Text(
                    track.artist,
                    color    = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (failed) {
                Text(
                    if (ku) "Pêşdîtin nayê lêdan" else "Önizleme oynatılamıyor",
                    color    = Error,
                    fontSize = 11.sp,
                )
            } else {
                Row(
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LinearProgressIndicator(
                        progress   = { progress },
                        modifier   = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color      = Primary,
                        trackColor = Divider,
                    )
                    Text(
                        if (ku) "$secs çirke" else "$secs sn",
                        color    = Muted,
                        fontSize = 10.sp,
                    )
                }
            }
        }

        if (onRemove != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onEdit != null) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.ContentCut,
                            contentDescription = if (ku) "Beşê biguherîne" else "Kısmı değiştir",
                            tint     = Primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = if (ku) "Rake" else "Kaldır",
                        tint     = Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else {
            Icon(
                Icons.Default.MusicNote, null,
                tint     = Primary.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Müzik seçici — arama kutusu + sonuç listesi + her satırda önizleme dinleme
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPickerSheet(
    language  : String = "tr",
    initial   : MusicTrack? = null,   // verilirse doğrudan kırpma adımı açılır (seçili şarkının kısmını değiştir)
    onDismiss : () -> Unit,
    onSelect  : (MusicTrack) -> Unit,
) {
    val ku = language == "ku"
    // Şarkı seçildikten sonra gelen "kısmı kırp" adımındaki parça
    var pending by remember { mutableStateOf(initial) }
    val focusRequester = remember { FocusRequester() }
    val focusManager   = LocalFocusManager.current

    var mode     by remember { mutableIntStateOf(0) }   // 0: katalog (Apple/Deezer/Audius), 1: kullanıcı sesleri
    var query    by remember { mutableStateOf("") }
    var results  by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var loading  by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var hasError by remember { mutableStateOf(false) }

    // Yazdıkça ara (450 ms debounce; LaunchedEffect yeni yazıda öncekini iptal eder)
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList(); loading = false; searched = false; hasError = false
            return@LaunchedEffect
        }
        loading = true
        delay(450)
        try {
            results  = MusicRepository.search(q)
            hasError = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results  = emptyList()
            hasError = true
        }
        searched = true
        loading  = false
    }

    LaunchedEffect(Unit) {
        delay(350)
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    // Sheet kapanınca seçici içindeki önizleme susar
    DisposableEffect(Unit) {
        onDispose { MusicPlayerManager.stopIfKeyStartsWith("pick:") }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState       = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor   = HeftSurface,
        dragHandle       = {
            Box(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Divider))
            }
        },
    ) {
        val trimTrack = pending
        if (trimTrack != null) {
            MusicTrimPanel(
                track     = trimTrack,
                ku        = ku,
                onBack    = if (initial == null) {
                    { MusicPlayerManager.stopIfKey("pick:trim"); pending = null }
                } else null,
                onConfirm = onSelect,
            )
        } else Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier              = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(22.dp))
                Text(
                    if (ku) "Muzîk lê zêde bike" else "Müzik ekle",
                    color      = OnBackground,
                    fontSize   = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier              = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    if (ku) "Şarkı" else "Şarkılar",
                    if (ku) "Dengên bikarhêneran" else "Kullanıcı sesleri",
                ).forEachIndexed { i, label ->
                    Text(
                        label,
                        color      = if (mode == i) Color.White else Muted,
                        fontWeight = FontWeight.SemiBold,
                        fontSize   = 13.sp,
                        modifier   = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (mode == i) Primary else SurfaceVar)
                            .clickable {
                                MusicPlayerManager.stopIfKeyStartsWith("pick:")
                                mode = i
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }

            if (mode == 1) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    SoundLibraryPanel(ku = ku, onPick = { pending = it })
                }
            } else {
            OutlinedTextField(
                value         = query,
                onValueChange = { query = it.take(80) },
                placeholder   = {
                    Text(
                        if (ku) "Stran an hunermend bigere" else "Şarkı veya sanatçı ara",
                        color = Muted,
                    )
                },
                leadingIcon   = { Icon(Icons.Default.Search, null, tint = Muted) },
                trailingIcon  = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, null, tint = Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                } else null,
                singleLine      = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                shape           = RoundedCornerShape(14.dp),
                colors          = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor      = Primary,
                    unfocusedBorderColor    = Divider,
                    focusedTextColor        = OnBackground,
                    unfocusedTextColor      = OnBackground,
                    cursorColor             = Primary,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )

            Spacer(Modifier.height(8.dp))

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading && results.isEmpty() -> {
                        CircularProgressIndicator(
                            modifier    = Modifier.align(Alignment.Center).size(28.dp),
                            color       = Primary,
                            strokeWidth = 2.5.dp,
                        )
                    }
                    hasError -> CenterHint(
                        if (ku) "Girêdan têk çû. Dîsa biceribîne." else "Bağlantı hatası. Tekrar dene.",
                        isError = true,
                    )
                    searched && results.isEmpty() -> CenterHint(
                        if (ku) "Encam nehat dîtin" else "Sonuç bulunamadı",
                    )
                    results.isEmpty() -> CenterHint(
                        if (ku) "Navê stranê an hunermend binivîse" else "Şarkı veya sanatçı adı yaz",
                    )
                    else -> {
                        LazyColumn(
                            modifier       = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 8.dp),
                        ) {
                            items(results, key = { it.key }) { track ->
                                MusicTrackRow(
                                    track = track,
                                    ku    = ku,
                                    onPick = { MusicPlayerManager.stop(); pending = track },
                                )
                                HorizontalDivider(color = Divider, thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }

            Text(
                if (ku) "Pêşdîtin ji Apple Music û Deezer, stranên temam ji Audius tên"
                else    "Önizlemeler Apple Music/Deezer, tam şarkılar Audius tarafından sağlanır",
                color     = Muted,
                fontSize  = 10.sp,
                textAlign = TextAlign.Center,
                modifier  = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
            )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Kırpma adımı — 30 sn'lik önizleme içinden istenen kısmı seç (en az 5 sn)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicTrimPanel(
    track     : MusicTrack,
    ku        : Boolean,
    onBack    : (() -> Unit)?,
    onConfirm : (MusicTrack) -> Unit,
) {
    val context = LocalContext.current
    val key     = "pick:trim"
    val totalS  = track.totalMs / 1000f
    val maxS    = if (track.isFull) MusicRepository.MAX_CLIP_MS / 1000f else totalS
    val minS    = MusicRepository.MIN_CLIP_MS / 1000f

    var range by remember {
        mutableStateOf((track.startMs / 1000f)..((track.startMs + track.playLengthMs) / 1000f))
    }

    val play by remember {
        MusicPlayerManager.state
            .map { if (it.key == key) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    fun clip(): MusicTrack {
        val s = range.start.roundToInt() * 1000
        val e = range.endInclusive.roundToInt() * 1000
        val full = !track.isFull && s == 0 && e >= MusicRepository.PREVIEW_MS
        return track.copy(startMs = s, durationMs = if (full) 0 else e - s)
    }

    fun fmt(x: Float): String {
        val t = x.roundToInt()
        return "%d:%02d".format(t / 60, t % 60)
    }

    val lenS = (range.endInclusive - range.start).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.ContentCut, null, tint = Primary, modifier = Modifier.size(20.dp))
            Text(
                if (ku) "Beşê hilbijêre" else "Kısmı seç",
                color = OnBackground, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            )
        }

        // Şarkı özeti
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (track.coverUrl.isNotBlank()) {
                AsyncImage(
                    model              = track.coverUrl,
                    contentDescription = null,
                    modifier           = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
                    contentScale       = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(26.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    track.title, color = OnBackground, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist, color = Muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Seçilen aralık
        Text(
            "${fmt(range.start)} – ${fmt(range.endInclusive)}  ·  " + if (ku) "$lenS çirke" else "$lenS sn",
            color = Primary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )

        ClipWindowPicker(
            range      = range,
            totalS     = totalS,
            lengths    = (if (track.isFull) listOf(15, 30, 60, 90) else listOf(5, 10, 15, 20, 30)).filter { it <= maxS + 0.01f },
            seed       = track.key.hashCode(),
            ku         = ku,
            onChange   = { range = it },
            onFinished = {
                // Aralık değişti → eski klip geçersiz; çalıyorsa yeni kısımla baştan başlat
                val wasActive = play.isPlaying || play.loading
                MusicPlayerManager.stopIfKey(key)
                if (wasActive) MusicPlayerManager.toggle(context, clip(), key)
            },
        )

        ClipNudgeRow(range, totalS, minS, maxS, ku) { r ->
            range = r
            val wasActive = play.isPlaying || play.loading
            MusicPlayerManager.stopIfKey(key)
            if (wasActive) MusicPlayerManager.toggle(context, clip(), key)
        }

        Text(
            if (track.isFull) {
                if (ku) "Beşa 5–90 çirkeyî ji stranê hilbijêre"
                else    "Şarkının herhangi bir yerinden 5–90 sn seç"
            } else {
                if (ku) "Destpêk û dawiyê bikişîne (herî kêm 5 çirke)"
                else    "Başlangıcı ve bitişi kaydır (en az 5 sn)"
            },
            color = Muted, fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )

        // Seçilen kısmı dinle
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(onClick = { MusicPlayerManager.toggle(context, clip(), key) }) {
                if (play.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp), color = Primary, strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        if (play.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        null, tint = if (play.failed) Error else Primary, modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.size(6.dp))
                Text(
                    if (play.isPlaying) { if (ku) "Rawestîne" else "Duraklat" }
                    else                { if (ku) "Bibihîse" else "Dinle" },
                    color = Primary, fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(
            modifier              = Modifier.fillMaxWidth(),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onBack != null) {
                TextButton(onClick = onBack) {
                    Text(if (ku) "Vegere" else "Geri", color = Muted)
                }
            }
            Button(
                onClick  = { onConfirm(clip()) },
                modifier = Modifier.weight(1f),
                colors   = ButtonDefaults.buttonColors(containerColor = Primary),
                shape    = RoundedCornerShape(14.dp),
            ) {
                Text(if (ku) "Zêde bike" else "Ekle", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun CenterHint(text: String, isError: Boolean = false) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color     = if (isError) Error else Muted,
            fontSize  = 13.sp,
            textAlign = TextAlign.Center,
            modifier  = Modifier.padding(horizontal = 24.dp),
        )
    }
}

@Composable
internal fun MusicTrackRow(
    track  : MusicTrack,
    ku     : Boolean,
    onPick : () -> Unit,
) {
    val context = LocalContext.current
    val instanceKey = "pick:${track.key}"
    val play by remember(instanceKey) {
        MusicPlayerManager.state
            .map { if (it.key == instanceKey) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPick() }
            .padding(vertical = 8.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (track.coverUrl.isNotBlank()) {
            AsyncImage(
                model              = track.coverUrl,
                contentDescription = null,
                modifier           = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)),
                contentScale       = ContentScale.Crop,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(22.dp))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                track.title,
                color      = OnBackground,
                fontSize   = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines   = 1,
                overflow   = TextOverflow.Ellipsis,
            )
            Text(
                track.artist + when {
                    track.provider == MusicRepository.PROVIDER_SOUND ->
                        "  ·  " + (if (ku) "Dengê bikarhêner" else "Kullanıcı sesi") +
                            " " + "%d:%02d".format(track.totalMs / 60000, (track.totalMs / 1000) % 60)
                    track.isFull ->
                        "  ·  " + (if (ku) "Stranê temam" else "Tam şarkı") +
                            " " + "%d:%02d".format(track.totalMs / 60000, (track.totalMs / 1000) % 60)
                    else -> ""
                },
                color    = Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Önizleme dinle
        IconButton(
            onClick  = {
                // Tam şarkıda listede yalnızca ilk 30 sn çalsın
                val t = if (track.isFull) track.copy(startMs = 0, durationMs = MusicRepository.PREVIEW_MS) else track
                MusicPlayerManager.toggle(context, t, instanceKey)
            },
            modifier = Modifier.size(40.dp),
        ) {
            if (play.loading) {
                CircularProgressIndicator(
                    modifier    = Modifier.size(18.dp),
                    color       = Primary,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    if (play.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (ku) "Pêşdîtin" else "Önizle",
                    tint     = if (play.failed) Error else Primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        TextButton(
            onClick        = onPick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                if (ku) "Hilbijêre" else "Seç",
                color      = Primary,
                fontWeight = FontWeight.Bold,
                fontSize   = 13.sp,
            )
        }
    }
}

/**
 * Instagram tarzı: kullanıcı adının hemen altındaki ses satırı.
 * Başındaki düğme çalar/duraklatır; satırın kalanına dokununca ses sayfası açılır.
 * Kaydırıp çıkınca ya da ekran kapanınca müzik durur.
 */
@Composable
fun PostMusicLine(
    track       : MusicTrack,
    instanceKey : String,
    onOpen      : () -> Unit,
    modifier    : Modifier = Modifier,
) {
    val context = LocalContext.current
    val play by remember(instanceKey) {
        MusicPlayerManager.state
            .map { if (it.key == instanceKey) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    androidx.compose.runtime.DisposableEffect(instanceKey) {
        onDispose { MusicPlayerManager.stopIfKey(instanceKey) }
    }

    Column(modifier = modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Primary.copy(alpha = 0.18f))
                    .clickable { MusicPlayerManager.toggle(context, track, instanceKey) },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    play.loading -> CircularProgressIndicator(Modifier.size(14.dp), color = Primary, strokeWidth = 2.dp)
                    play.isPlaying -> Icon(Icons.Default.Pause, null, tint = Primary, modifier = Modifier.size(16.dp))
                    else -> Icon(
                        Icons.Default.PlayArrow, null,
                        tint = if (play.failed) Error else Primary, modifier = Modifier.size(17.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onOpen() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(12.dp))
                Text(
                    if (play.failed) "Önizleme oynatılamıyor"
                    else track.title + if (track.artist.isNotBlank()) "  ·  ${track.artist}" else "",
                    color    = if (play.failed) Error else Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (play.isPlaying || play.progress > 0f) {
            LinearProgressIndicator(
                progress   = { play.progress.coerceIn(0f, 1f) },
                color      = Primary,
                trackColor = Primary.copy(alpha = 0.15f),
                modifier   = Modifier.padding(top = 4.dp).fillMaxWidth(0.6f).height(2.dp),
            )
        }
    }
}
