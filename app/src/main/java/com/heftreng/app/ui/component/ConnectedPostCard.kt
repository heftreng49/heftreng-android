package com.heftreng.app.ui.component

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.heftreng.app.data.model.Post
import com.heftreng.app.navigation.Screen
import com.heftreng.app.ui.i18n.Strings
import com.heftreng.app.ui.screens.feed.PostCard
import com.heftreng.app.viewmodel.AdminViewModel
import com.heftreng.app.viewmodel.FeedViewModel
import com.heftreng.app.viewmodel.SocialViewModel
import java.net.URLEncoder

/**
 * ConnectedPostCard — tek kaynak, tüm ekranlarda aynı davranış.
 *
 * Tüm navigation + like/save/repost mantığı burada.
 * Ekranlar sadece şunu yazar:
 *
 *   ConnectedPostCard(post = post, navController = navController, feedVm = vm)
 *
 * Ekrana özgü ek aksiyonlar (onDelete, onSave override, isDetailScreen vb.)
 * isteğe bağlı parametrelerle geçirilir.
 */
@Composable
fun ConnectedPostCard(
    post            : Post,
    navController   : NavController,
    feedVm          : FeedViewModel,
    socialVm        : SocialViewModel? = null,
    language        : String = "tr",
    // Ekrana özgü overrides
    isDetailScreen  : Boolean = false,   // true → onTap null (zaten detaydasın)
    onSaveOverride  : (() -> Unit)? = null, // SavedPostsScreen gibi ekstra mantık için
    // DÜZELTME: Profil/Kütüphane gibi ekranlar kendi post listesini
    // (feedVm._posts DEĞİL, kendi ViewModel'inin _posts'unu) gösteriyor.
    // Beğeni feedVm.toggleLike() ile yapılınca Firestore'a doğru yazılıyordu
    // ama o ekranın kendi listesindeki post kopyası hiç güncellenmiyordu —
    // bu yüzden buton anında kırmızı olmuyordu (ekran yenilenince düzeliyordu).
    // Bu override ile o ekranın kendi toggleLike fonksiyonu çağrılabilir.
    onLikeOverride  : (() -> Unit)? = null,
    onDeleteOverride: (() -> Unit)? = null,
    onPinOverride   : (() -> Unit)? = null,
    onUnpinOverride : (() -> Unit)? = null,
    onEditOverride  : ((title: String, text: String) -> Unit)? = null,
    showReport      : Boolean = false,
    onReport        : (() -> Unit)? = null,
    onBlock         : (() -> Unit)? = null,
    // Profil/Kütüphane gibi feedVm dışında kendi post listesini tutan ekranlar
    // için: repost/unrepost sonrası bu ekranın da kendi state'ini güncellemesi gerekir.
    onRepostOverride   : (() -> Unit)? = null,
    onUnrepostOverride : (() -> Unit)? = null,
    adminVm            : AdminViewModel = hiltViewModel(),
) {
    // ── Çeviri ────────────────────────────────────────────────────────────
    // Çeviri state'i her zaman feedVm üzerinden yönetiliyor (hangi ekrandan
    // açıldığına bakılmaksızın tek merkezi cache) — like/repost gibi
    // ekrana-özgü override gerekmiyor çünkü çeviri o ekranın kendi post
    // listesini DEĞİL, sadece o anki UI durumunu etkiliyor.
    val translatedTexts    by feedVm.translatedTexts.collectAsState()
    val translatingPostIds by feedVm.translatingPostIds.collectAsState()
    val translateErrors    by feedVm.translateErrors.collectAsState()
    val showTranslateButton = remember(post.id, post.text, language) {
        com.heftreng.app.util.LanguageDetector.isLikelyDifferentLanguage(post.text, language)
    }
    // FAZ 1 devamı: ConnectedPostCard tüm ekranların (Kütüphane, Profil,
    // Blog, Kaydedilenler) ORTAK kart kaynağı — moderatör hızlı kaldırma
    // menüsü burada bir kez eklenince tüm bu ekranlara otomatik yayılır.
    // Bkz. FeedScreen.kt'deki PostCard'a doğrudan eklenen aynı mantık —
    // burada FeedScreen'in kendi adminVm'i yerine ayrı bir instance
    // kullanılıyor (her ekran kendi route-scoped ViewModel'ini alır),
    // ama ikisi de aynı Firestore admins/{uid} dökümanını okur.
    val adminPerms by adminVm.perms.collectAsState()
    LaunchedEffect(Unit) { adminVm.checkAdmin() }
    val canModeratePosts = adminPerms?.can("edit") == true

    // Twitter tarzı: repostu geri almadan önce onay iste — yanlışlıkla geri almayı önler.
    var showUnrepostConfirm by remember(post.id) { mutableStateOf(false) }

    PostCard(
        post           = post,
        language       = language,
        isDetailScreen = isDetailScreen,

        // ── Sosyal aksiyonlar ──────────────────────────────────────────────
        onLike   = onLikeOverride ?: { feedVm.toggleLikeById(post.id) },
        onSave   = onSaveOverride ?: { feedVm.toggleSave(post) },
        onShare  = {
            if (post.isRepostedByMe) showUnrepostConfirm = true
            else {
                feedVm.repost(post)
                onRepostOverride?.invoke()
            }
        },
        onDelete = onDeleteOverride,
        onPin    = onPinOverride,
        onUnpin  = onUnpinOverride,
        onEdit   = onEditOverride,
        canModerate = canModeratePosts,
        isRemoved   = post.moderationStatus == "removed",
        onModerate  = { status ->
            if (status == "active") adminVm.restorePost(post.id, post.uid)
            else adminVm.moderatePost(post.id, post.uid, post.displayName, status, "", "")
        },

        // ── Navigation ────────────────────────────────────────────────────
        onProfile = { if (post.uid.isNotBlank()) navController.navigate(Screen.Profile.go(post.uid, post.displayName, post.photoURL ?: "")) },
        onComment = { navController.navigate(Screen.PostDetail.go(post.id)) },
        onTap     = if (isDetailScreen) null
                    else { { navController.navigate(Screen.PostDetail.go(post.id)) } },

        // ── Likers ────────────────────────────────────────────────────────
        onShowLikers = socialVm?.let { svm ->
            { svm.loadPostLikers(post.id) }
        },

        // ── Kitap / Yazar — her zaman aynı mantık ─────────────────────────
        onTapBook = { _ ->
            if (post.libraryBookId.isNotBlank())
                navController.navigate("library_book_detail/${post.libraryBookId}")
            else if (post.bookName.isNotBlank())
                navController.navigate("book_quotes/${URLEncoder.encode(post.bookName, "UTF-8")}")
        },
        onTapMusic = { prov, id -> navController.navigate(com.heftreng.app.navigation.Screen.Music.go(prov, id)) },
        onTapAuthor = { _ ->
            if (post.libraryAuthorId.isNotBlank())
                navController.navigate("author_detail/${post.libraryAuthorId}")
            else if (post.authorName.isNotBlank())
                navController.navigate("author_quotes/${URLEncoder.encode(post.authorName, "UTF-8")}")
        },

        // ── Repost tipleri — her zaman aynı mantık ────────────────────────
        onTapRepost = { repostId, repostType ->
            when (repostType) {
                "feed"         -> navController.navigate(Screen.PostDetail.go(repostId))
                "serial"       -> navController.navigate("serial/$repostId")
                "chapter"      -> {
                    val sid = post.serialId.ifBlank { "" }
                    val cid = post.chapterId.ifBlank { repostId }
                    if (sid.isNotBlank()) navController.navigate("chapter/$sid/$cid")
                    else navController.navigate("serial/${post.repostId}")
                }
                "book_chapter" -> {
                    val bid = post.serialId.ifBlank { "" }
                    val cid = post.chapterId.ifBlank { repostId }
                    if (bid.isNotBlank()) navController.navigate("book_chapter/$bid/$cid")
                }
                "blog"         -> navController.navigate("blog/$repostId")
                "kf_lesson"    -> navController.navigate(Screen.Kurdi.openLesson(repostId))
                "grammar"      -> navController.navigate(Screen.Kurdi.openGrammar(repostId))
                "kf_achievement" -> navController.navigate(Screen.Kurdi.base())
                else           -> navController.navigate(Screen.PostDetail.go(repostId))
            }
        },

        onReport = onReport,
        onBlock  = onBlock,
        onTapHashtag = { taggedPostId -> navController.navigate(Screen.PostDetail.go(taggedPostId)) },
        onTapMention = { mentionedUid -> if (mentionedUid.isNotBlank()) navController.navigate("profile/$mentionedUid") },

        // ── Çeviri ────────────────────────────────────────────────────────
        showTranslateButton = showTranslateButton,
        translatedText      = translatedTexts[post.id],
        isTranslating       = post.id in translatingPostIds,
        translateError      = translateErrors[post.id],
        onTranslate         = { feedVm.translatePost(post, language) },
        onShowOriginal      = { feedVm.clearTranslation(post.id) },
    )

    if (showUnrepostConfirm) {
        AlertDialog(
            onDismissRequest = { showUnrepostConfirm = false },
            shape   = RoundedCornerShape(16.dp),
            title   = { Text(Strings.undoRepostTitle(language)) },
            text    = { Text(Strings.undoRepostBody(language)) },
            confirmButton = {
                TextButton(onClick = {
                    feedVm.unrepost(post)
                    onUnrepostOverride?.invoke()
                    showUnrepostConfirm = false
                }) { Text(Strings.undoRepostConfirm(language), color = androidx.compose.ui.graphics.Color(0xFFEF4444)) }
            },
            dismissButton = {
                TextButton(onClick = { showUnrepostConfirm = false }) { Text(Strings.cancel(language)) }
            },
        )
    }
}
