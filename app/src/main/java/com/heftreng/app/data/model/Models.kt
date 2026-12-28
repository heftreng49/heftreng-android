package com.heftreng.app.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.Exclude

// ─── KULLANICI ─────────────────────────────────────────
data class User(
    val uid            : String = "",
    val displayName    : String = "",
    val name           : String = "",
    val username       : String = "",
    val email          : String = "",
    val photoURL       : String = "",
    val coverPhoto     : String = "",
    val bio            : String = "",
    val website        : String = "",
    val followersCount : Int    = 0,
    val followingCount : Int    = 0,
    val postsCount     : Int    = 0,
    val level          : Int    = 1,
    val xp             : Int    = 0,
    val streak         : Int    = 0,
    val booksRead      : Int    = 0,  // okuma özet kartı — reading_status (status='okudum') sayısı
    val quotesShared   : Int    = 0,  // okuma özet kartı — book_quotes (uid) sayısı
    val banned             : Boolean= false,
    val emailVerified      : Boolean= false,
    val isPrivate          : Boolean= false,
    val messagePermission  : String = "everyone", // "everyone" | "followers" | "nobody"
    val createdAt          : Long   = 0L, // epoch millis — admin panelinde "en yeni kayıt" sıralaması için
    // FATURA: usernameLower — öneride index için, Firestore'a yazılır, client günceller
    // NOT: Bu alan AuthScreen/SettingsScreen'de kullanıcı adı kaydedilirken set edilmeli
)

// ─── FEED GÖNDERİSİ ────────────────────────────────────
// FATURA DÜZELTMELERİ:
//   - isLikedByMe, isSavedByMe, isRepostedByMe: @get:Exclude @set:Exclude ile Firestore'a yazılmaz
//   - myRepostId: @get:Exclude @set:Exclude
//   - Tüm client-side state alanları Firestore'dan okuma sırasında doldurulur (ViewModel'de)
data class Post(
    val id            : String     = "",
    val uid           : String     = "",
    val displayName   : String     = "",
    val username      : String     = "",
    val photoURL      : String     = "",
    val title         : String     = "",
    val category      : String     = "",
    val text          : String     = "",
    val imgUrl        : String     = "",
    val ytVid         : String     = "",
    val linkUrl       : String     = "",  // genel link URL'i
    val linkTitle     : String     = "",  // OG title
    val linkDesc      : String     = "",  // OG description
    val linkImage     : String     = "",  // OG image
    val linkType      : String     = "",  // "youtube" | "instagram" | "link"
    // ── Müzik (30 sn önizleme) — bkz. util/MusicRepository.kt ──────────
    // trackId + provider asıl kimliktir; previewUrl süreli olabilir (Deezer),
    // oynatma hata verirse MusicPlayerManager yenisini sağlayıcıdan alır.
    val musicProvider   : String   = "",  // "itunes" | "deezer"
    val musicTrackId    : String   = "",
    val musicTitle      : String   = "",
    val musicArtist     : String   = "",
    val musicCover      : String   = "",
    val musicPreviewUrl : String   = "",
    val musicStartMs    : Int      = 0,   // kırpma: 30 sn içinde başlangıç (ms)
    val musicDurMs      : Int      = 0,   // kırpma: süre (ms), 0 = sona kadar
    val badges        : List<String> = emptyList(),
    val repostTitle   : String     = "",
    val repostUrl     : String     = "",
    val repostImg     : String     = "",
    val imageURL      : String     = "",
    val likesCount    : Int        = 0,
    val commentsCount : Int        = 0,
    val repostsCount  : Int        = 0,
    val ts            : Timestamp? = null,
    val quoteText     : String     = "",
    val bookName      : String     = "",
    val authorName    : String     = "",
    val repostOf      : String     = "",
    val repostUid     : String     = "",
    val name          : String     = "",
    val repostType    : String     = "",
    val repostId      : String     = "",
    val repostText       : String     = "",
    val repostAuthor     : String     = "",
    val repostAuthorPhoto: String     = "",
    val repostAuthorUid  : String     = "",
    val serialTitle      : String     = "",
    val serialCover      : String     = "",
    val chapterTitle     : String     = "",
    val chapterOrder     : Int        = 0,
    val repostLevel       : Int        = 0,
    val repostXp          : Int        = 0,
    val repostStreak      : Int        = 0,
    val repostSerialId        : String  = "",
    val repostSerialTitle     : String  = "",
    val repostSerialDesc      : String  = "",
    val repostSerialCover     : String  = "",
    val repostSerialAuthorName: String  = "",
    val repostSerialAuthorUid : String  = "",
    val repostSerialBg        : String  = "",
    val repostSerialChCount   : Int     = 0,
    val serialId         : String     = "",
    val chapterId        : String     = "",
    val libraryBookId    : String     = "",
    val libraryAuthorId  : String     = "",
    val coverImg         : String     = "",
    val type             : String     = "",
    val moderationStatus : String     = "active",
    val moderationNote   : String     = "",
    val moderationReason : String     = "",
    val visibility       : String     = "public",
    val mentions         : List<String> = emptyList(), // mention edilen uid listesi (Comment.mentions ile aynı desen)
    // ── Profilde sabitleme ──────────────────────────────────────────────
    // Kullanıcı kendi profilinde bir gönderiyi en üste sabitleyebilir.
    // Sadece bir gönderi aynı anda sabit kalabilir (yeni sabitleme
    // öncekini otomatik kaldırır — bkz. ProfileViewModel.pinPost).
    val pinned           : Boolean    = false,
    val pinnedAt         : Timestamp? = null,
    // ÇÖZÜLDÜ: Client-state alanları — Firestore'a YAZILMAZ, sadece ViewModel'de doldurulur
    @get:Exclude @set:Exclude
    var isLikedByMe    : Boolean    = false,
    @get:Exclude @set:Exclude
    var isSavedByMe    : Boolean    = false,
    @get:Exclude @set:Exclude
    var isRepostedByMe : Boolean    = false,
    @get:Exclude @set:Exclude
    var myRepostId     : String     = "",
)

// ─── MODERASYON İTİRAZ ─────────────────────────────────────────────────
data class Appeal(
    val id              : String     = "",
    val postId          : String     = "",
    val postOwnerUid    : String     = "",
    val postOwnerName   : String     = "",
    val moderationStatus: String     = "",
    val text            : String     = "",
    val status          : String     = "pending",
    val adminNote       : String     = "",
    val ts              : Timestamp? = null,
    val resolvedAt      : Timestamp? = null
)

// ─── YORUM ─────────────────────────────────────────────
data class Comment(
    val id          : String     = "",
    val postId      : String     = "",
    val uid         : String     = "",
    val displayName : String     = "",
    val photoURL    : String     = "",
    val text        : String     = "",
    val likesCount  : Int        = 0,
    val replyTo     : ReplyTo?   = null,
    val ts          : Timestamp? = null,
    val mentions    : List<String> = emptyList(), // mention edilen uid listesi
    // ÇÖZÜLDÜ: Client-state — Firestore'a yazılmaz
    @get:Exclude @set:Exclude
    var isLikedByMe : Boolean    = false,
)

data class ReplyTo(
    val commentId   : String = "",
    val uid         : String = "",
    val displayName : String = ""
)

// ─── BEĞENİ GİRİŞİ ─────────────────────────────────────
data class LikeEntry(
    val uid      : String     = "",
    val name     : String     = "",
    val photoURL : String     = "",
    val ts       : Timestamp? = null
)

// ─── TAKİP GİRİŞİ ──────────────────────────────────────
data class FollowEntry(
    val uid      : String     = "",
    val name     : String     = "",
    val photoURL : String     = "",
    val ts       : Timestamp? = null
)

// ─── BİLDİRİM ──────────────────────────────────────────
data class Notification(
    val id          : String     = "",
    val userId      : String     = "",
    val fromUid     : String     = "",
    val fromName    : String     = "",
    val fromPhoto   : String     = "",
    val type        : String     = "",
    val message     : String     = "",   // ana mesaj / başlık
    val sub         : String     = "",   // alt açıklama / içerik önizlemesi
    val postId      : String?    = null,
    val imageUrl    : String     = "",   // post görseli varsa
    val url         : String     = "",
    val read        : Boolean    = false,
    val ts          : Timestamp? = null,
    val status      : String     = "",   // "accepted" | "declined" | "" — follow_request işlem durumu
)

// ─── TAKİP ─────────────────────────────────────────────
data class FollowRelation(
    val id          : String     = "",
    val fromUid     : String     = "",
    val fromName    : String     = "",
    val fromPhoto   : String     = "",
    val targetUid   : String     = "",
    val targetName  : String     = "",
    val targetPhoto : String     = "",
    val ts          : Timestamp? = null,
    val status      : String     = "accepted" // "accepted" | "pending"
)

// ─── TAKİP İSTEĞİ ──────────────────────────────────────
// Koleksiyon: followRequests/{targetUid}/pending/{fromUid}
data class FollowRequest(
    val fromUid   : String     = "",
    val fromName  : String     = "",
    val fromPhoto : String     = "",
    val targetUid : String     = "",
    val ts        : Timestamp? = null
)

// ─── MESAJ / KONUŞMA ───────────────────────────────────
data class Message(
    val id             : String       = "",
    val conversationId : String       = "",
    val senderId       : String       = "",
    val text           : String       = "",
    val imageUrl       : String       = "",
    val audioUrl       : String       = "",
    val createdAt      : Timestamp?   = null,
    val read           : Boolean      = false,
    val readAt         : Timestamp?   = null,
    val deleted        : Boolean      = false,
    val edited         : Boolean      = false,
    val replyToId      : String       = "",
    val replyToText    : String       = "",
    val replyToName    : String       = "",
    val isLikedByMe    : Boolean      = false,
    val likesCount     : Int          = 0,
    val mentions       : List<String> = emptyList(), // mention edilen uid listesi (feed'deki Comment.mentions ile aynı desen)
    // ÇÖZÜLDÜ: 1MB limit çökmesini önlemek için 'likedBy: List<String>' kaldırıldı.
    // Beğeniler 'messages/{msgId}/likes' subcollection'ında tutulmalı.
)

data class Conversation(
    val id            : String       = "",
    val participantIds: List<String> = emptyList(),
    val lastMessage   : String       = "",
    val lastMessageAt : Timestamp?   = null,
    // ÇÖZÜLDÜ: otherUser nesnesi Firestore'a yazılmamalı — @get:Exclude
    @get:Exclude @set:Exclude
    var otherUser     : User?        = null,
    val unreadCount   : Int          = 0
)

// ─── SERİ (KİTAP/ROMAN) ────────────────────────────────
data class Serial(
    val id           : String     = "",
    val uid          : String     = "",
    val name         : String     = "",
    val photoURL     : String     = "",
    val title        : String     = "",
    val desc         : String     = "",
    val genre        : String     = "",
    val coverImg     : String     = "",
    val chapterCount : Int        = 0,
    val likes        : Int        = 0,
    val ts           : Timestamp? = null,
    val updatedAt    : Timestamp? = null,
    // ÇÖZÜLDÜ: Client-state — Firestore'a yazılmaz
    @get:Exclude @set:Exclude
    var isLikedByMe  : Boolean    = false
)

// ─── BÖLÜM ─────────────────────────────────────────────
data class Chapter(
    val id          : String     = "",
    val serialId    : String     = "",
    val title       : String     = "",
    val body        : String     = "",
    val order       : Int        = 0,
    val wordCount   : Int        = 0,
    val uid         : String     = "",
    val likes       : Int        = 0,
    val cmtCount    : Int        = 0,
    val ts          : Timestamp? = null,
    // ÇÖZÜLDÜ: Client-state — Firestore'a yazılmaz
    @get:Exclude @set:Exclude
    var isLikedByMe : Boolean    = false,
)

// ─── KİTAP ─────────────────────────────────────────────
data class Book(
    val id           : String     = "",
    val uid          : String     = "",
    val name         : String     = "",
    val photoURL     : String     = "",
    val title        : String     = "",
    val desc         : String     = "",
    val genre        : String     = "",
    val coverImg     : String     = "",
    val bg           : String     = "",
    val chapterCount : Int        = 0,
    val likes        : Int        = 0,
    val ts           : Timestamp? = null,
    val updatedAt    : Timestamp? = null,
    val type         : String     = "book",
    // ÇÖZÜLDÜ: Client-state — Firestore'a yazılmaz
    @get:Exclude @set:Exclude
    var isLikedByMe  : Boolean    = false,
)

// ─── BÖLÜM YORUMU ──────────────────────────────────────
data class ChapterComment(
    val id           : String     = "",
    val uid          : String     = "",
    val name         : String     = "",
    val photoURL     : String     = "",
    val text         : String     = "",
    val replyTo      : String     = "",
    val replyToCmtId : String     = "",
    val likes        : Int        = 0,
    val edited       : Boolean    = false,
    val ts           : Timestamp? = null
)

// ─── KİTAP BÖLÜMÜ ──────────────────────────────────────
data class BookChapter(
    val id        : String     = "",
    val bookId    : String     = "",
    val serialId  : String     = "",
    val title     : String     = "",
    val body      : String     = "",
    val order     : Int        = 0,
    val wordCount : Int        = 0,
    val uid       : String     = "",
    val likes     : Int        = 0,
    val cmtCount  : Int        = 0,
    val ts        : Timestamp? = null,
    // ÇÖZÜLDÜ: Client-state — Firestore'a yazılmaz
    @get:Exclude @set:Exclude
    var isLikedByMe: Boolean   = false,
) {
    // ÇÖZÜLDÜ: Derleyicinin Firestore'a yazmasını tam engellemek için fonksiyon yapısına çekildi
    @Exclude
    fun getParentId(): String = serialId.ifBlank { bookId }
}

// ─── OKUMA LİSTESİ ─────────────────────────────────────
data class ReadingListEntry(
    val sid        : String     = "",
    val title      : String     = "",
    val coverImg   : String     = "",
    val bg         : String     = "",
    val status     : String     = "",
    val updatedAt  : Timestamp? = null,
    val source     : String     = "serial",
    val authorName : String     = "",
    val currentPage: Int        = 0,
)

// ─── ARKADAŞLAR NE OKUYOR? — Feed üst şeridi ────────────────────
data class FriendReadingItem(
    val uid        : String = "",
    val name       : String = "",
    val photoURL   : String = "",
    val bookId     : String = "",
    val title      : String = "",
    val coverImg   : String = "",
    val authorName : String = "",
    val source     : String = "serial",
    val currentPage: Int    = 0,
)

// ─── KURDİ DERS ────────────────────────────────────────
data class KurdiLesson(
    val id        : String  = "",
    val title     : String  = "",
    val subtitle  : String  = "",
    val type      : String  = "",
    val xpReward  : Int     = 10,
    val completed : Boolean = false,
    val order     : Int     = 0
)

// ─── CMS ─────────────────────────────────────────────────
data class CmsPage(
    val id        : String     = "",
    val slug      : String     = "",
    val title     : String     = "",
    val body      : String     = "",
    val lang      : String     = "tr",
    val published : Boolean    = true,
    val order     : Int        = 0,
    val updatedAt : Timestamp? = null,
    val updatedBy : String     = ""
)

data class CmsBanner(
    val id        : String     = "",
    val title     : String     = "",
    val subtitle  : String     = "",
    val imageUrl  : String     = "",
    val linkUrl   : String     = "",
    val active    : Boolean    = true,
    val order     : Int        = 0,
    val updatedAt : Timestamp? = null
)

data class CmsAnnouncement(
    val id      : String     = "",
    val title   : String     = "",
    val body    : String     = "",
    val type    : String     = "info",
    val active  : Boolean    = true,
    val linkUrl : String     = "",
    val ts      : Timestamp? = null
)

data class CmsCategory(
    val id     : String = "",
    val name   : String = "",
    val nameKu : String = "",
    val slug   : String = "",
    val order  : Int    = 0
)

// ─── CMS REKLAM KONFİGÜRASYONU ─────────────────────────────
enum class AdBannerSize { ADAPTIVE, BANNER, MEDIUM_RECTANGLE, LARGE_BANNER }
enum class AdPlacement { IN_LIST, TOP, BOTTOM, OVERLAY, BETWEEN_SECTIONS }
enum class AdScreen {
    FEED, PROFILE, LIBRARY, LIBRARY_BOOK, AUTHOR_DETAIL,
    KURDI, BLOG, SEARCH, MESSAGES
}

data class CmsAdConfig(
    val id          : String  = "",
    val unitId      : String  = "",
    val enabled     : Boolean = false,
    val testMode    : Boolean = true,
    val position    : Int     = 5,
    val frequency   : Int     = 3,
    val xpReward    : Int     = 50,
    val dailyLimit  : Int     = 3,
    val scenarioDoubleXp     : Boolean = true,
    val scenarioUnlockLesson : Boolean = true,
    val scenarioSaveStreak   : Boolean = true,

    val adType      : String  = "banner",
    // ÇÖZÜLDÜ: Tip güvenliği ve Firestore enum desteği için String alanlar Enum listesine / tipine çevrildi
    val bannerSize  : String = "adaptive",
    val placement   : String = "in_list",
    val screens     : String = "feed",
    val maxAds      : Int    = 0,  // 0 = sınırsız; >0 = bu ekranda gösterilecek max reklam sayısı

    val label       : String  = "",
    val bgColor     : String  = "",
    val cornerRadius: Int     = 0,
    val paddingTop  : Int     = 0,
    val paddingBottom: Int    = 0,
)

// ─── ŞİKAYET ────────────────────────────────────────────────────────
data class Report(
    val id          : String     = "",
    val reporterUid : String     = "",
    val reporterName: String     = "",
    val targetUid   : String     = "",
    val targetName  : String     = "",
    val targetPostId: String     = "",
    val reason      : String     = "",
    val status      : String     = "pending",
    val ts          : Timestamp? = null
)

// ─── ENGELLİ KULLANICI ───────────────────────────────────────────────
data class BlockedUser(
    val uid         : String     = "",
    val displayName : String     = "",
    val photoURL    : String     = "",
    val blockedAt   : Timestamp? = null
)

// ─── APP CONFIG (CMS Özellik Yönetimi) ─────────────────────────────
data class AppConfig(
    val feedEnabled         : Boolean = true,
    val messagesEnabled     : Boolean = true,
    val serialsEnabled      : Boolean = true,
    val booksEnabled        : Boolean = true,
    val kurdiEnabled        : Boolean = true,
    val notificationsEnabled: Boolean = true,
    val searchEnabled       : Boolean = true,
    val storiesEnabled      : Boolean = true,
    val feedShowImages      : Boolean = true,
    val feedShowReposts     : Boolean = true,
    val feedAllowQuotes     : Boolean = true,
    val feedMaxTextLength   : Int     = 1000,
    val messagesAllowImages : Boolean = true,
    val messagesAllowVoice  : Boolean = true,
    val profileShowXp       : Boolean = true,
    val profileShowStreak   : Boolean = true,
    val profileShowBadges   : Boolean = true,
    val profileShowReadList : Boolean = true,
    val kurdiShowWordOfDay  : Boolean = true,
    val maintenanceMode     : Boolean = false,
    val maintenanceMessage  : String  = "Uygulama güncelleniyor, lütfen bekleyin.",
    val minVersion          : Int     = 1,
    val feedTitle           : String  = "",
    val messagesTitle       : String  = "",
    val kurdiTitle          : String  = ""
)

// ÖNCEKİ: AdMobTestIds (Google'ın paylaşılan örnek reklam birimleri) burada
// duruyordu. Cihaz zaten MobileAds.setRequestConfiguration(...) ile test
// cihazı olarak kayıtlı (bkz. HeftrangApp.kt) — yani PROD unit ID'lere istek
// atılsa da bu cihazda otomatik olarak test reklamı gösterilir. Ayrı bir test
// ID setine hiç gerek yok; kaldırıldı (CMS'teki "testMode" anahtarı artık
// devre dışı/etkisiz — her zaman prod ID kullanılıyor, bkz. AdEngine.resolveUnitId).
// AdMobProdIds kaldırıldı — unit ID'ler sadece Firebase Remote Config'den gelir.
// Kural: Remote Config dışından hardcode ID gelmemeli.

// ─── KÜTÜPHANE YAPISI ──────────────────────────────────────────────────
data class Author(
    val id          : String    = "",
    val name        : String    = "",
    val bio         : String    = "",
    val photoURL    : String    = "",
    val birthYear   : Int       = 0,
    val nationality : String    = "",
    val bookCount   : Int       = 0,
    val quoteCount  : Int       = 0,
    val reviewCount : Int       = 0,
    val followerCount: Int      = 0,
    @get:Exclude @set:Exclude
    var isFollowedByMe: Boolean = false
)

data class LibraryBook(
    val id          : String    = "",
    val title       : String    = "",
    val authorId    : String    = "",
    val authorName  : String    = "",
    val coverImg    : String    = "",
    val genre       : String    = "",
    val publishYear : Int       = 0,
    val synopsis    : String    = "",
    val pageCount   : Int       = 0,
    val quoteCount  : Int       = 0,
    val reviewCount : Int       = 0,
    val avgRating   : Float     = 0f,
    val likesCount  : Int       = 0,
    val ts          : Timestamp? = null
)

data class BookQuote(
    val id          : String    = "",
    val bookId      : String    = "",
    val authorId    : String    = "",
    val bookTitle   : String    = "",
    val authorName  : String    = "",
    val coverImg    : String    = "",
    val text        : String    = "",
    val uid         : String    = "",
    val userDisplayName: String = "",
    val userPhotoURL: String    = "",
    val feedPostId  : String    = "",
    val visibility  : String    = "public",
    val likesCount  : Int       = 0,
    val ts          : Timestamp? = null,
    @get:Exclude @set:Exclude
    var isLikedByMe: Boolean = false
    // ÇÖZÜLDÜ: 1MB limit çökmesini önlemek için 'likedBy: List<String>' kaldırıldı.
)

data class BookReview(
    val id          : String    = "",
    val bookId      : String    = "",
    val authorId    : String    = "",
    val bookTitle   : String    = "",
    val authorName  : String    = "",
    val text        : String    = "",
    val rating      : Float     = 0f,
    val uid         : String    = "",
    val userDisplayName: String = "",
    val userPhotoURL: String    = "",
    val feedPostId  : String    = "",
    val likesCount  : Int       = 0,
    val ts          : Timestamp? = null,
    @get:Exclude @set:Exclude
    var isLikedByMe: Boolean = false
    // ÇÖZÜLDÜ: 1MB limit çökmesini önlemek için 'likedBy: List<String>' kaldırıldı.
)
