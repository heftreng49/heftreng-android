package com.heftreng.app.ui.component

import android.net.Uri
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import java.io.File
import kotlin.math.roundToInt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.heftreng.app.util.AudioClipper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.heftreng.app.ui.theme.Divider
import com.heftreng.app.ui.theme.Error
import com.heftreng.app.ui.theme.HeftSurface
import com.heftreng.app.ui.theme.Muted
import com.heftreng.app.ui.theme.OnBackground
import com.heftreng.app.ui.theme.Primary
import com.heftreng.app.util.MusicPlayerManager
import com.heftreng.app.util.MusicRepository
import com.heftreng.app.util.MusicTrack
import com.heftreng.app.util.Sound
import com.heftreng.app.util.SoundRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private fun fmtMs(ms: Int) = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

/**
 * Kullanıcıların yüklediği sesler: Popüler / Kaydedilenler / Seslerim sekmeleri,
 * arama ve "Yeni ses" yükleme. Seçilen ses MusicPickerSheet'teki kırpma adımına gider.
 */
@Composable
fun SoundLibraryPanel(
    ku     : Boolean,
    onPick : (MusicTrack) -> Unit,
) {
    val myUid = remember { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }
    val scope = rememberCoroutineScope()

    var tab       by remember { mutableIntStateOf(0) }        // 0 popüler, 1 kaydedilen, 2 seslerim
    var query     by remember { mutableStateOf("") }
    var sounds    by remember { mutableStateOf<List<Sound>>(emptyList()) }
    var loading   by remember { mutableStateOf(true) }
    var failed    by remember { mutableStateOf(false) }
    var savedIds  by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showNew   by remember { mutableStateOf(false) }
    var deleting  by remember { mutableStateOf<Sound?>(null) }

    LaunchedEffect(tab, query, reloadKey) {
        loading = true
        val q = query.trim()
        if (q.isNotEmpty()) delay(400)
        try {
            sounds = when {
                q.length >= 2 -> SoundRepository.search(q)
                q.isNotEmpty() -> emptyList()
                tab == 0 -> SoundRepository.popular()
                tab == 1 -> SoundRepository.saved(myUid)
                else     -> SoundRepository.mine(myUid).sortedByDescending { it.usageCount }
            }
            if (myUid.isNotEmpty()) savedIds = SoundRepository.savedIds(myUid)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sounds = emptyList(); failed = true
        }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value         = query,
                onValueChange = { query = it.take(60) },
                placeholder   = { Text(if (ku) "Deng bigere" else "Ses ara", color = Muted) },
                leadingIcon   = { Icon(Icons.Default.Search, null, tint = Muted) },
                trailingIcon  = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, null, tint = Muted, modifier = Modifier.size(18.dp)) } }
                } else null,
                singleLine = true,
                shape      = RoundedCornerShape(14.dp),
                colors     = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Primary, unfocusedBorderColor = Divider,
                    focusedTextColor = OnBackground, unfocusedTextColor = OnBackground, cursorColor = Primary,
                ),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { showNew = true },
                shape   = RoundedCornerShape(14.dp),
                colors  = ButtonDefaults.buttonColors(containerColor = Primary.copy(alpha = 0.15f), contentColor = Primary),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(if (ku) "Deng nû" else "Yeni ses", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        if (query.isBlank()) {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    if (ku) "Populer" else "Popüler",
                    if (ku) "Tomarkirî" else "Kaydedilenler",
                    if (ku) "Dengên min" else "Seslerim",
                ).forEachIndexed { i, label ->
                    Text(
                        label,
                        color      = if (tab == i) Primary else Muted,
                        fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                        fontSize   = 14.sp,
                        modifier   = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { MusicPlayerManager.stopIfKeyStartsWith("pick:"); tab = i }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && sounds.isEmpty() -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(28.dp), color = Primary, strokeWidth = 2.5.dp,
                )
                failed -> CenterHint(if (ku) "Girêdan têk çû. Dîsa biceribîne." else "Bağlantı hatası. Tekrar dene.", isError = true)
                sounds.isEmpty() -> CenterHint(
                    when {
                        query.isNotBlank() -> if (ku) "Encam nehat dîtin" else "Sonuç bulunamadı"
                        tab == 1 -> if (ku) "Hê deng neqeyd kirine" else "Henüz kaydettiğin ses yok"
                        tab == 2 -> if (ku) "Hê deng nebariye" else "Henüz ses yüklemedin. \"Yeni ses\" ile ekle."
                        else     -> if (ku) "Hê deng tune. Yekem tu bar bike!" else "Henüz ses yok. İlk sesi sen yükle!"
                    }
                )
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(sounds, key = { it.id }) { s ->
                        SoundRow(
                            sound   = s,
                            ku      = ku,
                            isSaved = s.id in savedIds,
                            isMine  = s.uid == myUid && myUid.isNotEmpty(),
                            onPick  = { MusicPlayerManager.stop(); onPick(s.toTrack()) },
                            onSave  = {
                                val now = s.id !in savedIds
                                savedIds = if (now) savedIds + s.id else savedIds - s.id
                                scope.launch {
                                    try { SoundRepository.setSaved(myUid, s.id, now) } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { savedIds = if (now) savedIds - s.id else savedIds + s.id }
                                }
                            },
                            onDelete = { deleting = s },
                        )
                        HorizontalDivider(color = Divider, thickness = 0.5.dp)
                    }
                }
            }
        }
    }

    if (showNew) {
        NewSoundDialog(
            ku        = ku,
            onDismiss = { showNew = false },
            onDone    = { showNew = false; query = ""; tab = 2; reloadKey++ },
        )
    }

    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor   = HeftSurface,
            title = { Text(if (ku) "Deng jê bibe?" else "Ses silinsin mi?", color = OnBackground) },
            text  = {
                Text(
                    if (ku) "Ev deng wê di postên heyî de neyê lêdan."
                    else    "Bu ses, onu kullanan mevcut gönderilerde artık çalmayacak.",
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        try { SoundRepository.delete(d) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                        reloadKey++
                    }
                }) { Text(if (ku) "Jê bibe" else "Sil", color = Error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(if (ku) "Betal" else "Vazgeç", color = Muted) } },
        )
    }
}

@Composable
private fun SoundRow(
    sound    : Sound,
    ku       : Boolean,
    isSaved  : Boolean,
    isMine   : Boolean,
    onPick   : () -> Unit,
    onSave   : () -> Unit,
    onDelete : () -> Unit,
) {
    val context = LocalContext.current
    val key = "pick:sound:${sound.id}"
    val play by remember(key) {
        MusicPlayerManager.state
            .map { if (it.key == key) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    Row(
        modifier = Modifier.fillMaxWidth().clickable { onPick() }.padding(vertical = 8.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(Primary.copy(alpha = 0.15f))
                .clickable {
                    MusicPlayerManager.toggle(
                        context, sound.toTrack().copy(startMs = 0, durationMs = MusicRepository.MAX_CLIP_MS), key,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                play.loading -> CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Primary, strokeWidth = 2.dp)
                play.isPlaying -> Icon(Icons.Default.Pause, null, tint = Primary, modifier = Modifier.size(24.dp))
                else -> Icon(
                    if (play.failed) Icons.Default.MusicNote else Icons.Default.PlayArrow,
                    null, tint = if (play.failed) Error else Primary, modifier = Modifier.size(24.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(sound.title, color = OnBackground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                sound.authorName.ifBlank { "—" } + "  ·  " + sound.usageCount + (if (ku) " post" else " gönderi") +
                    "  ·  " + fmtMs(sound.durationMs),
                color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (isMine) {
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Delete, null, tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
        IconButton(onClick = onSave, modifier = Modifier.size(36.dp)) {
            Icon(
                if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                contentDescription = if (ku) "Tomar bike" else "Kaydet",
                tint = if (isSaved) Primary else Muted, modifier = Modifier.size(22.dp),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Yeni ses yükleme
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Başlangıç/bitiş için ±1 sn ince ayar düğmeleri. Aralık her zaman [minS, maxS] uzunluğunda
 * ve [0, totalS] içinde kalır.
 */
@Composable
internal fun ClipNudgeRow(
    range    : ClosedFloatingPointRange<Float>,
    totalS   : Float,
    minS     : Float,
    maxS     : Float,
    ku       : Boolean,
    onChange : (ClosedFloatingPointRange<Float>) -> Unit,
) {
    fun nudgeStart(d: Float) {
        val st = (range.start + d).coerceIn((range.endInclusive - maxS).coerceAtLeast(0f), range.endInclusive - minS)
        onChange(st..range.endInclusive)
    }
    fun nudgeEnd(d: Float) {
        val en = (range.endInclusive + d).coerceIn(range.start + minS, minOf(totalS, range.start + maxS))
        onChange(range.start..en)
    }
    @Composable
    fun chip(label: String, onClick: () -> Unit) {
        Text(
            label, color = Primary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Primary.copy(alpha = 0.12f))
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (ku) "Destpêk" else "Başlangıç", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chip("−1") { nudgeStart(-1f) }
                chip("+1") { nudgeStart(1f) }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (ku) "Dawî" else "Bitiş", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chip("−1") { nudgeEnd(-1f) }
                chip("+1") { nudgeEnd(1f) }
            }
        }
    }
}

/**
 * Instagram tarzı kısım seçici: sabit uzunlukta bir pencere şarkının üzerinde kaydırılır
 * (sürükle ya da dokun). Altta süre seçenekleri (15 sn, 30 sn…) pencereyi büyütür/küçültür.
 * Çubuklar süslemedir (gerçek dalga biçimi değil), şarkı kimliğinden üretilir.
 */
@Composable
internal fun ClipWindowPicker(
    range      : ClosedFloatingPointRange<Float>,
    totalS     : Float,
    lengths    : List<Int>,
    seed       : Int,
    ku         : Boolean,
    enabled    : Boolean = true,
    onChange   : (ClosedFloatingPointRange<Float>) -> Unit,
    onFinished : () -> Unit,
) {
    val cur by androidx.compose.runtime.rememberUpdatedState(range)
    val primary = Primary
    val dim = Muted.copy(alpha = 0.45f)
    val bars = remember(seed) {
        FloatArray(96) { i ->
            val a = kotlin.math.abs(kotlin.math.sin(i * 0.37 + seed % 97))
            val b = kotlin.math.abs(kotlin.math.cos(i * 0.11 + (seed % 53) * 0.7))
            (0.22 + 0.78 * a * (0.55 + 0.45 * b)).toFloat().coerceIn(0.15f, 1f)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(com.heftreng.app.ui.theme.SurfaceVar)
                .pointerInput(totalS, enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(onDragEnd = { onFinished() }) { change, dx ->
                        change.consume()
                        val l = cur.endInclusive - cur.start
                        val st = (cur.start + dx / size.width * totalS).coerceIn(0f, (totalS - l).coerceAtLeast(0f))
                        onChange(st..(st + l))
                    }
                }
                .pointerInput(totalS, enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { off ->
                        val l = cur.endInclusive - cur.start
                        val st = (off.x / size.width * totalS - l / 2).coerceIn(0f, (totalS - l).coerceAtLeast(0f))
                        onChange(st..(st + l))
                        onFinished()
                    }
                },
        ) {
            val w = size.width; val h = size.height; val n = bars.size; val bw = w / n
            val x0 = cur.start / totalS * w
            val x1 = cur.endInclusive / totalS * w
            for (i in 0 until n) {
                val bh = bars[i] * h * 0.7f
                val cx = i * bw + bw / 2
                drawRoundRect(
                    color        = if (cx in x0..x1) primary else dim,
                    topLeft      = androidx.compose.ui.geometry.Offset(i * bw + bw * 0.2f, (h - bh) / 2),
                    size         = androidx.compose.ui.geometry.Size(bw * 0.6f, bh),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(bw * 0.3f),
                )
            }
            drawRoundRect(
                color        = primary,
                topLeft      = androidx.compose.ui.geometry.Offset(x0, 2f),
                size         = androidx.compose.ui.geometry.Size((x1 - x0).coerceAtLeast(4f), h - 4f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f),
                style        = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f),
            )
        }
        val len = range.endInclusive - range.start
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            lengths.filter { it <= totalS + 0.01f }.forEach { l ->
                val sel = kotlin.math.abs(len - l) < 0.5f
                Text(
                    "$l " + if (ku) "ç" else "sn",
                    color = if (sel) androidx.compose.ui.graphics.Color.White else Muted,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (sel) Primary else com.heftreng.app.ui.theme.SurfaceVar)
                        .clickable(enabled = enabled) {
                            val st = range.start.coerceAtMost((totalS - l).coerceAtLeast(0f))
                            onChange(st..(st + l))
                            onFinished()
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NewSoundDialog(
    ku        : Boolean,
    onDismiss : () -> Unit,
    onDone    : () -> Unit,
) {
    val context = LocalContext.current
    val scope   = rememberCoroutineScope()
    val key     = "pick:upload"

    var picked    by remember { mutableStateOf<SoundRepository.PickedAudio?>(null) }
    var range     by remember { mutableStateOf(0f..30f) }
    var title     by remember { mutableStateOf("") }
    var rights    by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var phase     by remember { mutableStateOf("") }
    var progress  by remember { mutableStateOf(0f) }
    var error     by remember { mutableStateOf<String?>(null) }

    val minS = SoundRepository.MIN_DURATION / 1000f
    val maxS = SoundRepository.MAX_DURATION / 1000f
    val totalS = (picked?.durationMs ?: 0) / 1000f

    val play by remember {
        MusicPlayerManager.state
            .map { if (it.key == key) it else MusicPlayerManager.PlayState() }
            .distinctUntilChanged()
    }.collectAsState(initial = MusicPlayerManager.PlayState())

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { MusicPlayerManager.stopIfKey(key) }
    }

    fun startMs() = (range.start * 1000).roundToInt()
    fun endMs()   = (range.endInclusive * 1000).roundToInt()
    fun clipTrack(a: SoundRepository.PickedAudio) = MusicTrack(
        provider = "local", trackId = "upload", title = title.ifBlank { a.name },
        previewUrl = a.uri.toString(), startMs = startMs(), durationMs = endMs() - startMs(),
    )
    fun restartIfPlaying(a: SoundRepository.PickedAudio) {
        val was = play.isPlaying || play.loading
        MusicPlayerManager.stopIfKey(key)
        if (was) MusicPlayerManager.toggle(context, clipTrack(a), key)
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val a = SoundRepository.inspect(context, uri)
            when {
                a == null -> error = if (ku) "Pelge nehat xwendin." else "Dosya okunamadı."
                a.sizeBytes > SoundRepository.MAX_SOURCE_BYTES -> error = if (ku) "Pelge pir mezin e (herî zêde 150 MB)." else "Dosya çok büyük (en fazla 150 MB)."
                a.durationMs < SoundRepository.MIN_DURATION -> error = if (ku) "Deng pir kurt e (herî kêm 5 çirke)." else "Ses çok kısa (en az 5 sn)."
                a.durationMs > SoundRepository.MAX_SOURCE_DURATION -> error = if (ku) "Deng pir dirêj e." else "Ses çok uzun (en fazla 90 dk)."
                else -> {
                    error = null
                    MusicPlayerManager.stopIfKey(key)
                    picked = a
                    range = 0f..minOf(a.durationMs / 1000f, maxS)
                    if (title.isBlank()) title = a.name.substringBeforeLast('.').take(100)
                }
            }
        }
    }

    fun fmt(x: Float): String { val t = x.roundToInt(); return "%d:%02d".format(t / 60, t % 60) }

    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        containerColor   = HeftSurface,
        title = { Text(if (ku) "Deng nû" else "Yeni ses", color = OnBackground, fontWeight = FontWeight.Bold) },
        text  = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedButton2(
                    label   = picked?.let { "${it.name}  ·  ${fmtMs(it.durationMs)}" }
                        ?: if (ku) "Pelga dengê hilbijêre" else "Ses dosyası seç",
                    enabled = !uploading,
                    onClick = { launcher.launch("audio/*") },
                )

                val a = picked
                if (a != null) {
                    Text(
                        if (ku) "Heta 60 çirke hilbijêre" else "En fazla 60 sn'lik kısmı seç",
                        color = Muted, fontSize = 12.sp,
                    )
                    Text(
                        "${fmt(range.start)} – ${fmt(range.endInclusive)}  ·  " +
                            (range.endInclusive - range.start).roundToInt() + if (ku) " çirke" else " sn",
                        color = Primary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    )
                    ClipWindowPicker(
                        range      = range,
                        totalS     = totalS,
                        lengths    = listOf(10, 15, 30, 60),
                        seed       = a.name.hashCode(),
                        ku         = ku,
                        enabled    = !uploading,
                        onChange   = { range = it },
                        onFinished = { restartIfPlaying(a) },
                    )
                    ClipNudgeRow(range, totalS, minS, maxS, ku) { range = it; restartIfPlaying(a) }
                    TextButton(
                        enabled  = !uploading,
                        onClick  = { MusicPlayerManager.toggle(context, clipTrack(a), key) },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        if (play.loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Primary, strokeWidth = 2.dp)
                        else Icon(if (play.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null,
                            tint = if (play.failed) Error else Primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            if (play.isPlaying) { if (ku) "Rawestîne" else "Duraklat" } else { if (ku) "Beşê bibihîse" else "Seçimi dinle" },
                            color = Primary, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                OutlinedTextField(
                    value         = title,
                    onValueChange = { title = it.take(100) },
                    label         = { Text(if (ku) "Nav" else "Başlık", color = Muted) },
                    singleLine    = true,
                    enabled       = !uploading,
                    shape         = RoundedCornerShape(12.dp),
                    colors        = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Primary, unfocusedBorderColor = Divider,
                        focusedTextColor = OnBackground, unfocusedTextColor = OnBackground, cursorColor = Primary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !uploading) { rights = !rights },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = rights, onCheckedChange = { rights = it }, enabled = !uploading,
                        colors = CheckboxDefaults.colors(checkedColor = Primary),
                    )
                    Text(
                        if (ku) "Mafê min ê vî dengî heye an destûra min heye. Dibe ku dengên li dijî qaîdeyan werin jêbirin."
                        else    "Bu sesi yükleme hakkım var veya izin aldım. Kurallara aykırı sesler kaldırılabilir.",
                        color = Muted, fontSize = 12.sp,
                    )
                }
                if (uploading) {
                    Text(phase, color = Muted, fontSize = 12.sp)
                    LinearProgressIndicator(progress = { progress }, color = Primary, modifier = Modifier.fillMaxWidth())
                }
                error?.let { Text(it, color = Error, fontSize = 12.sp, textAlign = TextAlign.Start) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked != null && title.isNotBlank() && rights && !uploading,
                onClick = {
                    val a = picked ?: return@TextButton
                    MusicPlayerManager.stopIfKey(key)
                    uploading = true; error = null
                    val s = startMs(); val e = endMs()
                    scope.launch {
                        var stage = "clip"
                        val tmp = File(context.cacheDir, "snd_${System.currentTimeMillis()}.m4a")
                        try {
                            phase = if (ku) "Tê kêmkirin…" else "Kesiliyor ve sıkıştırılıyor…"
                            AudioClipper.clip(context, a.uri, s, e, tmp) { progress = it * 0.5f }
                            stage = "upload"
                            phase = if (ku) "Tê barkirin…" else "Yükleniyor…"
                            val me = FirebaseAuth.getInstance().currentUser
                            SoundRepository.uploadClip(
                                tmp, e - s, title,
                                me?.displayName.orEmpty().ifBlank { if (ku) "Bikarhêner" else "Kullanıcı" },
                            ) { progress = 0.5f + it * 0.5f }
                            tmp.delete()
                            onDone()
                        } catch (ex: CancellationException) {
                            tmp.delete()
                            throw ex
                        } catch (ex: Exception) {
                            tmp.delete()
                            uploading = false
                            android.util.Log.e("SoundUpload", "stage=$stage", ex)
                            val reason = (ex.cause?.message ?: ex.message).orEmpty().take(140)
                            error = (if (stage == "clip")
                                        (if (ku) "Birîn/kêmkirin têk çû: " else "Kesme/sıkıştırma başarısız: ")
                                    else (if (ku) "Barkirin têk çû: " else "Yükleme başarısız: ")) + reason
                        }
                    }
                },
            ) { Text(if (ku) "Bar bike" else "Yükle", color = Primary, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(enabled = !uploading, onClick = onDismiss) { Text(if (ku) "Betal" else "Vazgeç", color = Muted) }
        },
    )
}

@Composable
private fun OutlinedButton2(label: String, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick  = onClick,
        enabled  = enabled,
        shape    = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Default.MusicNote, null, tint = Primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(label, color = OnBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
