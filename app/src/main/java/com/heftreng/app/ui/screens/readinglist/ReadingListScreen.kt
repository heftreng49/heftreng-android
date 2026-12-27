package com.heftreng.app.ui.screens.readinglist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.heftreng.app.data.model.ReadingListEntry
import com.heftreng.app.ads.RemoteConfigManager
import com.heftreng.app.ui.component.AdSlotView
import com.heftreng.app.ui.i18n.Strings
import com.heftreng.app.ui.theme.*
import com.heftreng.app.viewmodel.AdsViewModel
import com.heftreng.app.viewmodel.ReadingListViewModel
import kotlinx.coroutines.flow.debounce
import com.heftreng.app.viewmodel.RlStatus
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState

// ── Okuma Listesi ekranı ───────────────────────────────────────────────────────
// Supabase: reading_status — 4 sekme: okuyorum | okumak_istiyorum | okudum | biraktim
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)
@Composable
fun ReadingListScreen(
    uid           : String,
    navController : NavController,
    language      : String = "tr",
    vm            : ReadingListViewModel = hiltViewModel(),
    adsVm         : AdsViewModel         = hiltViewModel(),
) {
    val ku = language == "ku"
    val entries  by vm.entries.collectAsState()
    val loading  by vm.loading.collectAsState()
    var selectedStatus by remember { mutableStateOf(RlStatus.READING) }

    LaunchedEffect(uid) { vm.load(uid) }

    // ── Reklam altyapısı (enabled:false — unitId Firebase Console'dan girilene kadar kapalı) ──
    val adConfigs by adsVm.allConfigs.collectAsState()
    val rlGridState = rememberLazyGridState()
    DisposableEffect(Unit) {
        onDispose { adsVm.releaseAllNatives("readinglist_native_") }
    }

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullRefreshState(
        refreshing = isRefreshing,
        onRefresh  = {
            isRefreshing = true
            vm.load()
        }
    )
    LaunchedEffect(isRefreshing) { if (isRefreshing) isRefreshing = false }
    Scaffold(
        containerColor = Background,
        topBar = {
            TopAppBar(
                title = { Text(Strings.readingList(language), fontWeight = FontWeight.Bold, color = OnBackground) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, null, tint = OnBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background),
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().pullRefresh(pullRefreshState)) {
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {

            // Goodreads tarzı özet: raf sayıları + yıllık okuma hedefi
            if (!loading) {
                ReadingSummaryCard(
                    entries = entries,
                    isMine  = uid == "me" || uid == com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid,
                    ku      = ku,
                )
            }

            // Durum sekmeleri — XML'deki 4 durum
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RlStatus.values()) { status ->
                    val selected = selectedStatus == status
                    val bg = Color(status.color)
                    FilterChip(
                        selected = selected,
                        onClick  = { selectedStatus = status },
                        label    = { Text(if (ku) status.labelKu else status.labelTr, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors   = FilterChipDefaults.filterChipColors(
                            selectedContainerColor   = bg.copy(alpha = 0.2f),
                            selectedLabelColor       = bg,
                            containerColor           = SurfaceVar,
                            labelColor               = Muted,
                        ),
                        border   = FilterChipDefaults.filterChipBorder(
                            enabled         = true,
                            selected        = selected,
                            selectedBorderColor = bg,
                            borderColor     = Divider,
                            borderWidth     = 1.dp,
                            selectedBorderWidth = 1.5.dp,
                        ),
                    )
                }
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Amber)
                }
            } else {
                val list = entries[selectedStatus.key] ?: emptyList()
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.LibraryBooks, null, tint = Muted, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(Strings.readingListEmpty(language), color = Muted, fontSize = 14.sp)
                        }
                    }
                } else {
                    val rlAdPlan = remember(list.size, adConfigs) {
                            adsVm.planFor(
                                screenKey = "readinglist",
                                itemCount = list.size,
                                nativeKey = RemoteConfigManager.KEY_NATIVE_READINGLIST,
                            )
                        }
                    LaunchedEffect(rlGridState, rlAdPlan) {
                            adsVm.warmVisiblePositions(rlAdPlan, firstVisibleIndex = 0, maxInitialAds = 2)
                            snapshotFlow { rlGridState.firstVisibleItemIndex }
                                .debounce(300L)
                                .collect { firstVisible ->
                                    adsVm.warmVisiblePositions(rlAdPlan, firstVisibleIndex = firstVisible)
                                }
                        }
                    LazyVerticalGrid(
                        state          = rlGridState,
                        columns        = GridCells.Fixed(3),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement   = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(list) { index, entry ->
                            ReadingListBookCard(
                                entry    = entry,
                                status   = selectedStatus,
                                language = language,
                                onClick  = {
                            if (entry.sid.startsWith("book_")) {
                                navController.navigate("book/${entry.sid.removePrefix("book_")}")
                            } else {
                                navController.navigate("serial/${entry.sid}")
                            }
                        },
                                onRemove = { vm.remove(entry.sid) },
                                onUpdatePage = { page -> vm.updateCurrentPage(entry.sid, page) },
                            )
                        }
                        // Native reklam: plan'daki index'lere tam satır genişliğinde eklenir
                        rlAdPlan.keys.sorted().forEach { adIndex ->
                            val placement = rlAdPlan[adIndex] ?: return@forEach
                            item(span = { GridItemSpan(maxLineSpan) }, key = placement.slotKey) {
                                AdSlotView(
                                    placement = placement,
                                    adsVm     = adsVm,
                                    modifier  = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    
        PullRefreshIndicator(
            refreshing = isRefreshing,
            state      = pullRefreshState,
            modifier   = Modifier.align(Alignment.TopCenter),
        )
        } // pullRefresh Box
    }
}

@Composable
private fun ReadingListBookCard(
    entry    : ReadingListEntry,
    status   : RlStatus,
    language : String = "tr",
    onClick  : () -> Unit,
    onRemove : () -> Unit,
    onUpdatePage: (Int) -> Unit = {},
) {
    var showMenu by remember { mutableStateOf(false) }
    var showPageDialog by remember { mutableStateOf(false) }
    val ku = language == "ku"
    val bg = Color(status.color)

    if (showPageDialog) {
        UpdatePageDialog(
            currentPage = entry.currentPage,
            language    = language,
            onDismiss   = { showPageDialog = false },
            onConfirm   = { page -> onUpdatePage(page); showPageDialog = false },
        )
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(HeftSurface)
            .clickable { onClick() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            if (entry.coverImg.isNotEmpty()) {
                AsyncImage(
                    model        = entry.coverImg,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    modifier     = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .clip(RoundedCornerShape(7.dp)),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(SurfaceVar),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.AutoStories, null, tint = Muted, modifier = Modifier.size(28.dp))
                }
            }
            // Durum rozeti
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(bg.copy(alpha = 0.85f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(if (ku) status.labelKu else status.labelTr, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            // Sayfa rozeti — sadece "okuyorum" durumunda ve sayfa girilmişse
            if (status == RlStatus.READING && entry.currentPage > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        Strings.friendsReadingPage(language, entry.currentPage),
                        color    = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            // Menü butonu
            Box(Modifier.align(Alignment.TopStart)) {
                IconButton(
                    onClick  = { showMenu = true },
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(Icons.Default.MoreVert, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
                DropdownMenu(
                    expanded         = showMenu,
                    onDismissRequest = { showMenu = false },
                    containerColor   = HeftSurface,
                ) {
                    if (status == RlStatus.READING) {
                        DropdownMenuItem(
                            text    = { Text(if (ku) "Rûpel nûve bike" else "Sayfayı güncelle", color = OnBackground) },
                            onClick = { showMenu = false; showPageDialog = true },
                        )
                    }
                    DropdownMenuItem(
                        text    = { Text(Strings.removeFromList(language), color = Color(0xFFEF4444)) },
                        onClick = { showMenu = false; onRemove() },
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            entry.title,
            color      = OnBackground,
            fontSize   = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines   = 2,
            overflow   = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UpdatePageDialog(
    currentPage: Int,
    language   : String,
    onDismiss  : () -> Unit,
    onConfirm  : (Int) -> Unit,
) {
    val ku = language == "ku"
    var text by remember { mutableStateOf(if (currentPage > 0) currentPage.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor   = HeftSurface,
        title = {
            Text(
                if (ku) "Li kîderê yî?" else "Şu an kaçıncı sayfadasın?",
                color = OnBackground,
            )
        },
        text = {
            OutlinedTextField(
                value         = text,
                onValueChange = { input -> if (input.all { it.isDigit() }) text = input },
                placeholder   = { Text(if (ku) "Hejmara rûpel" else "Sayfa numarası") },
                singleLine    = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.toIntOrNull() ?: 0) }) {
                Text(Strings.save(language), color = Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (ku) "Betal" else "Vazgeç", color = Muted)
            }
        },
    )
}

// ── Seri/Kitap detay sayfasından okuma listesi durumu seçme bottom sheet ──────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingListStatusSheet(
    serialId  : String,
    title     : String,
    coverImg  : String,
    bg        : String,
    current   : RlStatus?,
    language  : String = "tr",
    onDismiss : () -> Unit,
    onSelect  : (RlStatus?) -> Unit,
) {
    val ku = language == "ku"
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor   = HeftSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 32.dp)) {
            Text(
                Strings.addToReadingList(language),
                fontWeight = FontWeight.Bold,
                color      = OnBackground,
                fontSize   = 16.sp,
                modifier   = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            HorizontalDivider(color = Divider)
            RlStatus.values().forEach { status ->
                val selected = current == status
                val col = Color(status.color)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(if (selected) null else status) }
                        .background(if (selected) col.copy(alpha = 0.08f) else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(col)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(if (ku) status.labelKu else status.labelTr, color = if (selected) col else OnBackground, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    Spacer(Modifier.width(6.dp))
                    
                    if (selected) {
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Default.Check, null, tint = col, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (current != null) {
                HorizontalDivider(color = Divider, modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(null) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Delete, null, tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(Strings.removeFromList(language), color = Color(0xFFEF4444))
                }
            }
        }
    }
}

// ── Okuma özeti + yıllık hedef ─────────────────────────────────────────────────
@Composable
private fun ReadingSummaryCard(
    entries : Map<String, List<ReadingListEntry>>,
    isMine  : Boolean,
    ku      : Boolean,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val year    = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    val prefs   = remember { context.getSharedPreferences("reading_goal", android.content.Context.MODE_PRIVATE) }
    var goal    by remember { mutableStateOf(prefs.getInt("goal_$year", 0)) }
    var showDialog by remember { mutableStateOf(false) }

    val readThisYear = remember(entries) {
        (entries[RlStatus.READ.key] ?: emptyList()).count { e ->
            val d = e.updatedAt?.toDate() ?: return@count false
            java.util.Calendar.getInstance().apply { time = d }.get(java.util.Calendar.YEAR) == year
        }
    }
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue   = if (goal > 0) (readThisYear.toFloat() / goal).coerceIn(0f, 1f) else 0f,
        animationSpec = androidx.compose.animation.core.tween(700),
        label         = "readingGoal",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(HeftSurface)
            .padding(16.dp)
    ) {
        // Raf sayıları
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RlStatus.values().forEach { st ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${entries[st.key]?.size ?: 0}",
                        color = Color(st.color), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
                    )
                    Text(
                        if (ku) st.labelKu else st.labelTr,
                        color = Muted, fontSize = 10.sp, maxLines = 1,
                    )
                }
            }
        }

        if (goal > 0 || isMine) {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = Divider, thickness = 0.5.dp)
            Spacer(Modifier.height(12.dp))
            if (goal > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (ku) "Armanca $year" else "$year Okuma Hedefi"),
                        color = OnBackground, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (isMine) {
                        TextButton(onClick = { showDialog = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(if (ku) "Biguhêre" else "Düzenle", fontSize = 12.sp, color = Amber)
                        }
                    }
                }
                LinearProgressIndicator(
                    progress   = { progress },
                    modifier   = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color      = if (readThisYear >= goal) Color(0xFF059669) else Amber,
                    trackColor = SurfaceVar,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (readThisYear >= goal)
                        (if (ku) "🎉 Armanc temam bû! $readThisYear / $goal pirtûk" else "🎉 Hedef tamamlandı! $readThisYear / $goal kitap")
                    else
                        (if (ku) "$readThisYear / $goal pirtûk • ${goal - readThisYear} mane"
                         else "$readThisYear / $goal kitap • ${goal - readThisYear} kaldı"),
                    color = Muted, fontSize = 12.sp,
                )
            } else {
                TextButton(onClick = { showDialog = true }) {
                    Text(
                        if (ku) "🎯 Armanca xwendinê ya $year destnîşan bike" else "🎯 $year okuma hedefi belirle",
                        color = Amber, fontWeight = FontWeight.SemiBold,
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
                    value         = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(3) },
                    singleLine    = true,
                    label         = { Text(if (ku) "Hejmara pirtûkan" else "Kaç kitap?") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    ),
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
