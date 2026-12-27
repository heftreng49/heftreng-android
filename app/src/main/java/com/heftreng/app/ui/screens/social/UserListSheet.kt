package com.heftreng.app.ui.screens.social

// ═══════════════════════════════════════════════════════
//  UserListSheet — Takipçi / Takip / Beğenen listesi
//  Tema (site): .follow-list, .follow-item, .fl-av, .fl-name
// ═══════════════════════════════════════════════════════

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.heftreng.app.data.model.FollowEntry
import com.heftreng.app.data.model.LikeEntry
import com.heftreng.app.ui.theme.*

// ── Sıralama tipi ─────────────────────────────────────────────────────────────
enum class FollowSort(val label: String) {
    NEW("Yeni"),
    OLD("Eski"),
    MIXED("Karışık"),
}

// ── Takipçi / Takip bottom sheet ────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowListSheet(
    title            : String,
    entries          : List<FollowEntry>,
    loading          : Boolean,
    hasMore          : Boolean = false,
    onLoadMore       : (() -> Unit)? = null,
    onDismiss        : () -> Unit,
    onProfile        : (String) -> Unit,
    onRemoveFollower : ((String) -> Unit)? = null,   // null → başkasının profili, butonu gösterme
) {
    var sort by remember { mutableStateOf(FollowSort.NEW) }
    // listState when/else dışında tanımlanmalı — içeride olursa
    // her recompose'da sıfırlanır ve scroll pozisyonu kaybolur.
    val listState = rememberLazyListState()

    val sortedEntries = remember(entries, sort) {
        when (sort) {
            FollowSort.NEW   -> entries.sortedByDescending { it.ts?.seconds ?: 0L }
            FollowSort.OLD   -> entries.sortedBy { it.ts?.seconds ?: Long.MAX_VALUE }
            FollowSort.MIXED -> entries.shuffled()
        }
    }

    ModalBottomSheet(
        onDismissRequest  = onDismiss,
        containerColor    = HeftSurface,
        dragHandle        = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Divider))
            }
        },
    ) {
        // Başlık + kapat
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(title, color = OnBackground, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (entries.isNotEmpty())
                    Text("${entries.size} kişi", color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, null, tint = Muted)
            }
        }

        // Sıralama chips
        if (entries.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FollowSort.entries.forEach { s ->
                    val selected = sort == s
                    Surface(
                        shape    = RoundedCornerShape(20.dp),
                        color    = if (selected) Primary else SurfaceVar,
                        modifier = Modifier.clickable { sort = s },
                    ) {
                        Text(
                            s.label,
                            color      = if (selected) Color.White else Muted,
                            fontSize   = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            modifier   = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = Divider)

        // Crossfade: loading→liste geçişini 300ms fade ile yumuşatır
        Crossfade(
            targetState  = when { loading -> "loading"; entries.isEmpty() -> "empty"; else -> "list" },
            animationSpec = tween(durationMillis = 300),
            label        = "followListState",
        ) { state ->
            when (state) {
                "loading" -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    items(8) { FollowShimmerRow() }
                }
                "empty" -> Box(
                    Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Person, null, tint = Divider, modifier = Modifier.size(44.dp))
                        Text(com.heftreng.app.ui.i18n.Strings.noOneYet(com.heftreng.app.ui.i18n.AppLanguage.code), color = Muted, fontSize = 13.sp)
                    }
                }
                else -> LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
                    items(sortedEntries, key = { it.uid }) { entry ->
                        FollowEntryRow(
                            entry    = entry,
                            onClick  = { onProfile(entry.uid) },
                            onRemove = if (onRemoveFollower != null) {{ onRemoveFollower(entry.uid) }} else null,
                        )
                        HorizontalDivider(color = Divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 64.dp))
                    }
                    if (hasMore && onLoadMore != null) {
                        item(key = "load_more") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                TextButton(onClick = onLoadMore) {
                                    Text(com.heftreng.app.ui.i18n.Strings.loadMore(com.heftreng.app.ui.i18n.AppLanguage.code), color = Primary, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Beğenen listesi bottom sheet ─────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikerListSheet(
    title     : String = "Beğenenler",
    likers    : List<LikeEntry>,
    loading   : Boolean,
    onDismiss : () -> Unit,
    onProfile : (String) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest  = onDismiss,
        containerColor    = HeftSurface,
        dragHandle        = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Divider))
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = OnBackground, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, null, tint = Muted)
            }
        }
        HorizontalDivider(color = Divider)

        Crossfade(
            targetState  = when { loading -> "loading"; likers.isEmpty() -> "empty"; else -> "list" },
            animationSpec = tween(durationMillis = 300),
            label        = "likerListState",
        ) { state ->
            when (state) {
                "loading" -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    items(8) { FollowShimmerRow() }
                }
                "empty" -> Box(
                    Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("❤️", fontSize = 32.sp)
                        Text(com.heftreng.app.ui.i18n.Strings.noLikesYet(com.heftreng.app.ui.i18n.AppLanguage.code), color = Muted, fontSize = 13.sp)
                    }
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    items(likers, key = { it.uid }) { entry ->
                        LikeEntryRow(entry = entry, onClick = { onProfile(entry.uid) })
                        HorizontalDivider(color = Divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 64.dp))
                    }
                }
            }
        }
    }
}

// ── Satır bileşenleri ─────────────────────────────────────────────────────────
@Composable
fun FollowEntryRow(
    entry    : FollowEntry,
    onClick  : () -> Unit,
    onRemove : (() -> Unit)? = null,
) {
    var showConfirm by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(name = entry.name, photoURL = entry.photoURL, size = 42)
        Spacer(Modifier.width(12.dp))
        Text(
            entry.name.ifBlank { "Kullanıcı" },
            color      = OnBackground,
            fontWeight = FontWeight.Medium,
            fontSize   = 14.sp,
            maxLines   = 1,
            overflow   = TextOverflow.Ellipsis,
            modifier   = Modifier.weight(1f),
        )
        if (onRemove != null) {
            TextButton(
                onClick      = { showConfirm = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(com.heftreng.app.ui.i18n.Strings.removeAction(com.heftreng.app.ui.i18n.AppLanguage.code), color = androidx.compose.ui.graphics.Color(0xFFEF4444), fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            }
        }
    }

    if (showConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(com.heftreng.app.ui.i18n.Strings.removeFollowerTitle(com.heftreng.app.ui.i18n.AppLanguage.code), color = OnBackground, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
            text  = { Text("${entry.name.ifBlank { "Bu kullanıcı" }} artık seni takip edemeyecek.", color = Muted) },
            confirmButton = {
                TextButton(onClick = { showConfirm = false; onRemove?.invoke() }) {
                    Text(com.heftreng.app.ui.i18n.Strings.removeAction(com.heftreng.app.ui.i18n.AppLanguage.code), color = androidx.compose.ui.graphics.Color(0xFFEF4444), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(com.heftreng.app.ui.i18n.Strings.cancel(com.heftreng.app.ui.i18n.AppLanguage.code), color = Muted)
                }
            },
            containerColor = HeftSurface,
        )
    }
}

@Composable
fun LikeEntryRow(entry: LikeEntry, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(name = entry.name, photoURL = entry.photoURL, size = 42)
        Spacer(Modifier.width(12.dp))
        Text(
            entry.name.ifBlank { "Kullanıcı" },
            color      = OnBackground,
            fontWeight = FontWeight.Medium,
            fontSize   = 14.sp,
            maxLines   = 1,
            overflow   = TextOverflow.Ellipsis,
        )
    }
}

// ── Shimmer yardımcısı ────────────────────────────────────────────────────────
// Base: koyu gri — parlak: açık gri. Tema ne olursa olsun görünür kontrast.
@Composable
fun shimmerBrush(): Brush {
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    val base   = if (isDark) Color(0xFF2A2A2A) else Color(0xFFE0E0E0)
    val bright = if (isDark) Color(0xFF3D3D3D) else Color(0xFFF5F5F5)
    val shimmerColors = listOf(base, bright, base)

    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateX by transition.animateFloat(
        initialValue  = -400f,
        targetValue   = 1200f,
        animationSpec = infiniteRepeatable(
            animation  = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerX",
    )
    return Brush.linearGradient(
        colors = shimmerColors,
        start  = Offset(translateX, 0f),
        end    = Offset(translateX + 400f, 0f),
    )
}

// ── Shimmer satır — CircularProgressIndicator'ın yerini alır ─────────────────
// Gerçek satır yüksekliğiyle (62dp) aynı boyutu korur:
// liste yüksekliği loading → loaded geçişinde değişmez → scroll kaymaz
@Composable
fun FollowShimmerRow() {
    val brush = shimmerBrush()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Avatar placeholder
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(brush)
        )
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // İsim satırı
            Box(
                Modifier
                    .width(140.dp)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush)
            )
            // Alt bilgi satırı
            Box(
                Modifier
                    .width(90.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush)
            )
        }
    }
}

// ── Ortak avatar bileşeni ─────────────────────────────────────────────────────
@Composable
fun UserAvatar(name: String, photoURL: String, size: Int = 40) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Primary, PrimaryLight))),
        contentAlignment = Alignment.Center,
    ) {
        if (photoURL.isNotBlank()) {
            AsyncImage(
                model = coil.request.ImageRequest.Builder(
                    androidx.compose.ui.platform.LocalContext.current
                ).data(photoURL).crossfade(true).build(),
                contentDescription = null,
                contentScale       = ContentScale.Crop,
                modifier           = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name.firstOrNull()?.uppercase() ?: "?",
                color      = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize   = (size / 2.5).sp,
            )
        }
    }
}
