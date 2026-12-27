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
import com.heftreng.app.ui.component.readingShelfItems
import com.heftreng.app.ui.component.readingEntryRoute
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
// İçerik, profildeki sekmeyle AYNI paylaşılan bileşenden gelir (ui/component/ReadingShelf.kt)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)
@Composable
fun ReadingListScreen(
    uid           : String,
    navController : NavController,
    language      : String = "tr",
    vm            : ReadingListViewModel = hiltViewModel(),
    adsVm         : AdsViewModel         = hiltViewModel(),
) {
    val entries  by vm.entries.collectAsState()
    val loading  by vm.loading.collectAsState()
    var selectedStatus by remember { mutableStateOf(RlStatus.READING) }
    val isMine = uid == "me" || uid == com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid

    LaunchedEffect(uid) { vm.load(uid) }

    // ── Reklam altyapısı ──
    val adConfigs by adsVm.allConfigs.collectAsState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    DisposableEffect(Unit) {
        onDispose { adsVm.releaseAllNatives("readinglist_native_") }
    }
    val list = entries[selectedStatus.key] ?: emptyList()
    val rlAdPlan = remember(list.size, adConfigs) {
        adsVm.planFor(
            screenKey = "readinglist",
            itemCount = list.size,
            nativeKey = RemoteConfigManager.KEY_NATIVE_READINGLIST,
        )
    }
    LaunchedEffect(listState, rlAdPlan) {
        adsVm.warmVisiblePositions(rlAdPlan, firstVisibleIndex = 0, maxInitialAds = 2)
        snapshotFlow { listState.firstVisibleItemIndex }
            .debounce(300L)
            .collect { first -> adsVm.warmVisiblePositions(rlAdPlan, firstVisibleIndex = (first - 2).coerceAtLeast(0)) }
    }

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullRefreshState(
        refreshing = isRefreshing,
        onRefresh  = { isRefreshing = true; vm.load() }
    )
    LaunchedEffect(isRefreshing) { if (isRefreshing) isRefreshing = false }

    Scaffold(
        containerColor = Background,
        topBar = {
            TopAppBar(
                title = { Text(Strings.readingList(language), fontWeight = FontWeight.ExtraBold, color = OnBackground) },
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
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding)) {
                readingShelfItems(
                    entries      = entries,
                    loading      = loading,
                    selected     = selectedStatus,
                    onSelect     = { selectedStatus = it },
                    isMine       = isMine,
                    language     = language,
                    onOpen       = { navController.navigate(readingEntryRoute(it)) },
                    onRemove     = { vm.remove(it.sid) },
                    onUpdatePage = { e, p -> vm.updateCurrentPage(e.sid, p) },
                    beforeRow    = { index ->
                        rlAdPlan[index]?.let { placement ->
                            AdSlotView(
                                placement = placement,
                                adsVm     = adsVm,
                                modifier  = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    },
                )
            }
            PullRefreshIndicator(
                refreshing = isRefreshing,
                state      = pullRefreshState,
                modifier   = Modifier.align(Alignment.TopCenter),
            )
        }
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

