package com.heftreng.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.heftreng.app.data.model.ReadingListEntry
import com.heftreng.app.ui.theme.*
import com.heftreng.app.viewmodel.RlStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Okuma listesinin TEK kaynağı: hem "Okuma Listesi" ekranı hem profildeki sekme bunu kullanır,
 * böylece iki yer birebir aynı görünür ve aynı veriyi gösterir.
 */
fun LazyListScope.readingShelfItems(
    entries      : Map<String, List<ReadingListEntry>>,
    loading      : Boolean,
    selected     : RlStatus,
    onSelect     : (RlStatus) -> Unit,
    isMine       : Boolean,
    language     : String,
    onOpen       : (ReadingListEntry) -> Unit,
    onRemove     : (ReadingListEntry) -> Unit = {},
    onUpdatePage : (ReadingListEntry, Int) -> Unit = { _, _ -> },
    beforeRow    : (@Composable (index: Int) -> Unit)? = null,
) {
    val ku = language == "ku"

    item(key = "rl_hero") {
        ReadingHero(entries = entries, isMine = isMine, ku = ku)
    }

    item(key = "rl_pills") {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RlStatus.values().forEach { st ->
                val sel = st == selected
                val c = Color(st.color)
                val count = entries[st.key]?.size ?: 0
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) c else c.copy(alpha = 0.12f))
                        .clickable { onSelect(st) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (ku) st.labelKu else st.labelTr,
                        color = if (sel) Color.White else c,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$count",
                        color = if (sel) Color.White.copy(alpha = 0.85f) else c.copy(alpha = 0.8f),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    val list = entries[selected.key] ?: emptyList()

    if (loading && entries.values.all { it.isEmpty() }) {
        item(key = "rl_loading") {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Amber, modifier = Modifier.size(28.dp))
            }
        }
        return
    }

    if (list.isEmpty()) {
        item(key = "rl_empty_${selected.key}") {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.LibraryBooks, null, tint = Muted.copy(alpha = 0.6f), modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    if (ku) "Di vê refê de pirtûk tune" else "Bu rafta henüz kitap yok",
                    color = Muted, fontSize = 14.sp,
                )
            }
        }
        return
    }

    itemsIndexedKeyed(list) { index, entry ->
        Column {
            beforeRow?.invoke(index)
            ShelfBookRow(
                entry        = entry,
                status       = selected,
                isMine       = isMine,
                ku           = ku,
                onClick      = { onOpen(entry) },
                onRemove     = { onRemove(entry) },
                onUpdatePage = { p -> onUpdatePage(entry, p) },
            )
        }
    }
    item(key = "rl_bottom_space") { Spacer(Modifier.height(110.dp)) }
}

private fun LazyListScope.itemsIndexedKeyed(
    list: List<ReadingListEntry>,
    content: @Composable (Int, ReadingListEntry) -> Unit,
) {
    items(count = list.size, key = { "rl_${list[it].sid}" }) { i -> content(i, list[i]) }
}

// ── Üst özet: yıllık hedef halkası + raf sayıları ────────────────────────────
@Composable
private fun ReadingHero(
    entries : Map<String, List<ReadingListEntry>>,
    isMine  : Boolean,
    ku      : Boolean,
) {
    val context = LocalContext.current
    val year    = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val prefs   = remember { context.getSharedPreferences("reading_goal", android.content.Context.MODE_PRIVATE) }
    var goal    by remember { mutableStateOf(prefs.getInt("goal_$year", 0)) }
    var showDialog by remember { mutableStateOf(false) }

    val readThisYear = remember(entries) {
        (entries[RlStatus.READ.key] ?: emptyList()).count { e ->
            val d = e.updatedAt?.toDate() ?: return@count false
            Calendar.getInstance().apply { time = d }.get(Calendar.YEAR) == year
        }
    }
    val progress by animateFloatAsState(
        targetValue   = if (goal > 0) (readThisYear.toFloat() / goal).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(900),
        label         = "readingGoal",
    )
    val done = goal > 0 && readThisYear >= goal

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E2A5A), Color(0xFF3A1F5D))))
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Halka
            Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress    = { if (goal > 0) 1f else 0f },
                    modifier    = Modifier.fillMaxSize(),
                    color       = Color.White.copy(alpha = 0.14f),
                    strokeWidth = 8.dp,
                )
                CircularProgressIndicator(
                    progress    = { progress },
                    modifier    = Modifier.fillMaxSize(),
                    color       = if (done) Color(0xFF34D399) else Amber,
                    strokeWidth = 8.dp,
                    strokeCap   = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$readThisYear", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
                    if (goal > 0) Text("/ $goal", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (ku) "Rêwîtiya Xwendinê $year" else "$year Okuma Yolculuğu",
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        goal == 0 && isMine -> if (ku) "Armancek diyar bike û dest pê bike" else "Bir hedef belirle ve başla"
                        goal == 0           -> if (ku) "$readThisYear pirtûk îsal" else "Bu yıl $readThisYear kitap okudu"
                        done                -> if (ku) "🎉 Armanc temam bû!" else "🎉 Hedef tamamlandı!"
                        else                -> if (ku) "${goal - readThisYear} pirtûk mane" else "${goal - readThisYear} kitap kaldı"
                    },
                    color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp,
                )
                if (isMine) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (goal > 0) (if (ku) "Biguhêre" else "Hedefi düzenle")
                        else (if (ku) "🎯 Armanc diyar bike" else "🎯 Hedef belirle"),
                        color = Amber, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { showDialog = true }
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
        Spacer(Modifier.height(14.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RlStatus.values().forEach { st ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("${entries[st.key]?.size ?: 0}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    Box(Modifier.padding(vertical = 3.dp).size(18.dp, 3.dp).clip(CircleShape).background(Color(st.color)))
                    Text(
                        if (ku) st.labelKu else st.labelTr,
                        color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showDialog) {
        var text by remember { mutableStateOf(if (goal > 0) goal.toString() else "") }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor   = HeftSurface,
            title = { Text(if (ku) "Armanca $year" else "$year Okuma Hedefi", color = OnBackground) },
            text  = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(3) },
                    singleLine = true,
                    label = { Text(if (ku) "Hejmara pirtûkan" else "Kaç kitap?") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val g = text.toIntOrNull() ?: 0
                    prefs.edit().putInt("goal_$year", g).apply()
                    goal = g
                    showDialog = false
                }) { Text(if (ku) "Tomar bike" else "Kaydet", color = Amber) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text(if (ku) "Betal" else "İptal", color = Muted) }
            },
        )
    }
}

// ── Raftaki kitap satırı ─────────────────────────────────────────────────────
@Composable
private fun ShelfBookRow(
    entry        : ReadingListEntry,
    status       : RlStatus,
    isMine       : Boolean,
    ku           : Boolean,
    onClick      : () -> Unit,
    onRemove     : () -> Unit,
    onUpdatePage : (Int) -> Unit,
) {
    val col = Color(status.color)
    var menu by remember { mutableStateOf(false) }
    var pageDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Kapak
        Box(
            Modifier
                .size(68.dp, 100.dp)
                .shadow(8.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceVar),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.coverImg.isNotBlank()) {
                AsyncImage(
                    model = entry.coverImg, contentDescription = entry.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Default.AutoStories, null, tint = Muted, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Text(
                entry.title, color = OnBackground, fontWeight = FontWeight.Bold,
                fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (entry.authorName.isNotBlank()) {
                Text(entry.authorName, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Durum rozeti
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(col.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(if (ku) status.labelKu else status.labelTr, color = col, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (status == RlStatus.READING && entry.currentPage > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        (if (ku) "Rûpel " else "Sayfa ") + entry.currentPage,
                        color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (status == RlStatus.READ && entry.updatedAt != null) {
                val d = SimpleDateFormat("d MMMM yyyy", Locale("tr")).format(entry.updatedAt.toDate())
                Text(
                    (if (ku) "Qediya · " else "Bitirdi · ") + d,
                    color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp),
                )
            }
        }

        if (isMine) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, null, tint = Muted)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = HeftSurface) {
                    if (status == RlStatus.READING) {
                        DropdownMenuItem(
                            text = { Text(if (ku) "Rûpel nûve bike" else "Sayfayı güncelle", color = OnBackground) },
                            onClick = { menu = false; pageDialog = true },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (ku) "Ji lîsteyê rake" else "Listeden çıkar", color = Color(0xFFEF4444)) },
                        onClick = { menu = false; onRemove() },
                    )
                }
            }
        }
    }

    if (pageDialog) {
        var text by remember { mutableStateOf(if (entry.currentPage > 0) entry.currentPage.toString() else "") }
        AlertDialog(
            onDismissRequest = { pageDialog = false },
            containerColor   = HeftSurface,
            title = { Text(if (ku) "Li kîderê yî?" else "Şu an kaçıncı sayfadasın?", color = OnBackground) },
            text  = {
                OutlinedTextField(
                    value = text, singleLine = true,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(5) },
                    placeholder = { Text(if (ku) "Hejmara rûpel" else "Sayfa numarası") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = { onUpdatePage(text.toIntOrNull() ?: 0); pageDialog = false }) {
                    Text(if (ku) "Tomar bike" else "Kaydet", color = Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { pageDialog = false }) { Text(if (ku) "Betal" else "Vazgeç", color = Muted) }
            },
        )
    }
}

/** Her iki ekranın aynı hedefe gitmesi için tek yönlendirme kuralı. */
fun readingEntryRoute(entry: ReadingListEntry): String = when {
    entry.source == "library"       -> "library_book_detail/${entry.sid}"
    entry.sid.startsWith("book_")   -> "book/${entry.sid.removePrefix("book_")}"
    else                            -> "serial/${entry.sid}"
}
