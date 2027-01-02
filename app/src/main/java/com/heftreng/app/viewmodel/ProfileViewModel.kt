package com.heftreng.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.heftreng.app.data.model.Post
import com.heftreng.app.data.model.User
import com.heftreng.app.data.model.FollowRow
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.heftreng.app.util.CacheEntry
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val auth     : FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val supabase : SupabaseClient,
    private val library  : com.heftreng.app.data.repository.LibraryRepository,
) : ViewModel() {

    private val _user = MutableStateFlow<User?>(null)
    val user = _user.asStateFlow()

    // Rozetler — Öncelik 4 (Supabase user_badges, katalog: BadgeCatalog)
    private val _badgeIds = MutableStateFlow<Set<String>>(emptySet())
    val badgeIds = _badgeIds.asStateFlow()

    private val _posts = MutableStateFlow<List<Post>>(emptyList())
    val posts = _posts.asStateFlow()

    private val _isFollowing = MutableStateFlow(false)
    val isFollowing = _isFollowing.asStateFlow()

    // "none" | "pending" | "accepted"
    private val _followRequestStatus = MutableStateFlow("none")
    val followRequestStatus = _followRequestStatus.asStateFlow()

    private val _userNotFound = MutableStateFlow(false)
    val userNotFound = _userNotFound.asStateFlow()

    private val _followersCount = MutableStateFlow(0)
    val followersCount = _followersCount.asStateFlow()

    private val _followingCount = MutableStateFlow(0)
    val followingCount = _followingCount.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()
    // Post yükleme ayrı state — header göründükten sonra postlar yüklenirken spinner
    private val _postsLoading = MutableStateFlow(false)
    val postsLoading = _postsLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    fun clearError() { _error.value = null }
    // Profil cache: 3 dk TTL (aynı profili tekrar açınca beklemeden göster)
    private val profileCache = mutableMapOf<String, CacheEntry<Unit>>()

    private val _hasMorePosts = MutableStateFlow(false)
    val hasMorePosts = _hasMorePosts.asStateFlow()

    private val _postCount = MutableStateFlow<Int?>(null)
    val postCount = _postCount.asStateFlow()

    // ── İlerleme kartı detayları: "X alıntı" tıklanınca açılan liste ─────────
    private val _userQuotes = MutableStateFlow<List<com.heftreng.app.data.repository.BookQuoteRow>>(emptyList())
    val userQuotes = _userQuotes.asStateFlow()

    private val _userQuotesLoading = MutableStateFlow(false)
    val userQuotesLoading = _userQuotesLoading.asStateFlow()

    fun loadUserQuotes(targetUid: String) {
        viewModelScope.launch {
            _userQuotesLoading.value = true
            try {
                _userQuotes.value = library.getQuotesByUser(targetUid)
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
            finally { _userQuotesLoading.value = false }
        }
    }

    private val _loadingMore = MutableStateFlow(false)
    val loadingMorePosts = _loadingMore.asStateFlow()

    private var lastPostDoc  : com.google.firebase.firestore.DocumentSnapshot? = null
    private var lastLoadedUid: String = ""
    private val POST_PAGE    = 20L

    private val _savedPosts = MutableStateFlow<List<Post>>(emptyList())
    val savedPosts = _savedPosts.asStateFlow()

    private val _savedLoading = MutableStateFlow(false)
    val savedLoading = _savedLoading.asStateFlow()

    val myUid get() = auth.currentUser?.uid ?: ""

    fun load(uid: String, preloadedUser: User? = null, forceRefresh: Boolean = false) {
        // uid parametresi UID veya username olabilir (web deeplink'ten gelince username gelir)
        // UID: 20-36 karakter alfanümerik (Firebase UID formatı)
        // Username: genellikle daha kısa, harf/rakam/nokta/alt çizgi içerir
        // Firebase UID: genellikle 28 karakter, alfanümerik (büyük/küçük harf + rakam).
        // Username: nokta (.), alt çizgi (_), tire (-) içerebilir ve genellikle daha kısa.
        // Eski kontrol: uid.length in 20..36 — bazı Google UID'lerini username sanıyordu.
        // Yeni kontrol: nokta/alt çizgi/tire yoksa UID say (Firebase UID'lerde bunlar olmaz).
        val looksLikeUid = uid == "me" ||
            (uid.isNotBlank() && uid.all { it.isLetterOrDigit() } && uid.length >= 20)
        if (!looksLikeUid && uid.isNotBlank()) {
            // Username gibi görünüyor — Firestore'da username ile ara, UID'e çevir
            viewModelScope.launch {
                try {
                    val snap = firestore.collection("users")
                        .whereEqualTo("username", uid)
                        .limit(1)
                        .get(Source.SERVER).await()
                    val resolvedUid = snap.documents.firstOrNull()?.getString("uid")
                    if (resolvedUid != null) {
                        load(resolvedUid, preloadedUser, forceRefresh)
                    } else {
                        _error.value = "@$uid bulunamadı"
                    }
                } catch (e: Exception) {
                    android.util.Log.w("ProfileVM", "username resolve: ${e.message}")
                    _error.value = e.message
                }
            }
            return
        }
        val targetUid = if (uid == "me") myUid else uid

        // ── Boş uid koruması: çevrimdışı veya oturumu olmayan kullanıcıda çökmeyi önler ──
        if (targetUid.isBlank()) {
            _userNotFound.value = true
            _loading.value = false
            return
        }

        // ── 1. Eğer önceki ekrandan User verisi geldiyse anında göster ──────
        if (preloadedUser != null && _user.value == null) {
            _user.value = preloadedUser
        }

        // ── TTL Cache: 3 dk içinde aynı profili tekrar yükleme ──────────────
        if (!forceRefresh) {
            val entry = profileCache[targetUid]
            if (entry?.isValid() == true && _user.value != null) return
        } else {
            profileCache[targetUid]?.invalidate()
        }

        viewModelScope.launch {
            // ── AŞAMA 1: Profil başlığı — fotoğraf, bio, takip butonu ─────────
            // Sadece user null ise skeleton göster, cache'den geliyorsa direkt header
            _loading.value = (_user.value == null)
            try {
                // user + follow durumu + followRequest paralel
                val userDocDeferred = async {
                    // Strateji: SERVER → CACHE → SERVER (retry)
                    // Sorun: SERVER ilk denemede zaman aşımına uğrayabilir (zayıf bağlantı),
                    // CACHE'te de hiç görülmemiş profil yoksa null döner → userNotFound = true.
                    // Çözüm: CACHE null gelirse 1 kez daha SERVER'a git (bağlantı toparlamış olabilir).
                    val userRef = firestore.collection("users").document(targetUid)
                    var doc: com.google.firebase.firestore.DocumentSnapshot? = null

                    // 1. Deneme: SERVER
                    doc = try {
                        userRef.get(Source.SERVER).await()
                    } catch (e: Exception) {
                        android.util.Log.w("ProfileVM", "userDoc SERVER #1 hata: ${e.message}")
                        null
                    }

                    // 2. Deneme: CACHE (anlık sonuç için)
                    if (doc == null || !doc.exists()) {
                        doc = try {
                            userRef.get(Source.CACHE).await().takeIf { it.exists() }
                        } catch (e: Exception) {
                            android.util.Log.w("ProfileVM", "userDoc CACHE hata: ${e.message}")
                            null
                        }
                    }

                    // 3. Deneme: SERVER tekrar (bağlantı toparlamış olabilir)
                    if (doc == null || !doc.exists()) {
                        android.util.Log.w("ProfileVM", "userDoc: hem SERVER hem CACHE boş, 3 sn sonra tekrar SERVER")
                        kotlinx.coroutines.delay(3_000L)
                        doc = try {
                            userRef.get(Source.SERVER).await()
                        } catch (e: Exception) {
                            android.util.Log.w("ProfileVM", "userDoc SERVER #2 hata: ${e.message}")
                            null
                        }
                    }

                    doc
                }
                val followDocDeferred = async {
                    if (targetUid != myUid && myUid.isNotEmpty()) {
                        try {
                            supabase.postgrest["follows"].select {
                                filter { eq("id", "${myUid}_$targetUid") }
                                limit(1)
                            }.decodeList<FollowRow>().isNotEmpty()
                        } catch (_: Exception) { false }
                    } else false
                }
                val followRequestDeferred = async {
                    if (targetUid != myUid && myUid.isNotEmpty()) {
                        try {
                            firestore.collection("followRequests").document(targetUid)
                                .collection("pending").document(myUid).get(Source.SERVER).await()
                        } catch (_: Exception) {
                            try {
                                firestore.collection("followRequests").document(targetUid)
                                    .collection("pending").document(myUid).get(Source.CACHE).await()
                            } catch (_: Exception) { null }
                        }
                    } else null
                }

                val userDoc           = userDocDeferred.await()
                val isFollowingResult = followDocDeferred.await()
                val followRequestDoc  = followRequestDeferred.await()

                // doc null: ya gerçekten silinmiş hesap ya da ağ sorunu.
                // exists() == false: Firestore'da hiç yok → silinmiş hesap.
                // exists() == true ama data null: beklenmedik Firestore durumu.
                val d = when {
                    userDoc == null -> {
                        // 3 deneme de başarısız → ağ sorunu
                        _error.value = "Profil yüklenemedi, bağlantınızı kontrol edin"
                        _loading.value = false
                        return@launch
                    }
                    !userDoc.exists() -> {
                        // Firestore'da bu UID hiç yok → gerçekten silinmiş/yok hesap
                        _userNotFound.value = true
                        _loading.value = false
                        return@launch
                    }
                    userDoc.data == null -> {
                        // Doküman var ama boş — beklenmedik durum, ağ sorunu gibi davran
                        _error.value = "Profil verisi alınamadı, lütfen tekrar deneyin"
                        _loading.value = false
                        return@launch
                    }
                    else -> userDoc.data!!
                }
                _user.value = User(
                    uid         = d["uid"] as? String ?: targetUid,
                    displayName = d["displayName"] as? String ?: d["name"] as? String ?: "",
                    name        = d["name"] as? String ?: "",
                    username    = d["username"] as? String ?: (d["email"] as? String)?.substringBefore("@") ?: "",
                    email       = d["email"] as? String ?: "",
                    photoURL    = d["photoURL"] as? String ?: "",
                    coverPhoto  = d["coverPhoto"] as? String ?: "",
                    bio         = d["bio"] as? String ?: "",
                    website     = d["website"] as? String ?: "",
                    level          = (d["level"] as? Long)?.toInt() ?: 1,
                    xp             = (d["xp"] as? Long)?.toInt() ?: 0,
                    streak         = (d["streak"] as? Long)?.toInt() ?: 0,
                    followersCount = (d["followersCount"] as? Long)?.toInt() ?: 0,
                    followingCount = (d["followingCount"] as? Long)?.toInt() ?: 0,
                    isPrivate          = d["private"]           as? Boolean ?: false,
                    messagePermission  = d["messagePermission"] as? String  ?: "everyone",
                )
                _isFollowing.value = isFollowingResult
                _followRequestStatus.value = when {
                    _isFollowing.value                 -> "accepted"
                    followRequestDoc?.exists() == true -> "pending"
                    else                               -> "none"
                }

                // ✅ AŞAMA 1 TAMAMLANDI — header hemen ekrana gelir
                _loading.value = false

                // Takipçi sayıları — önce Firestore user doc'taki cached sayıyı göster
                // Supabase COUNT sorgusu sadece sayı yoksa veya kendi profilindeyse
                val cachedFollowers = _user.value?.followersCount ?: -1
                val cachedFollowing = _user.value?.followingCount ?: -1
                if (cachedFollowers >= 0 && cachedFollowing >= 0) {
                    _followersCount.value = cachedFollowers
                    _followingCount.value = cachedFollowing
                }

                // Arka planda Supabase COUNT — sadece kendi profili veya sayı hiç yoksa
                val needsCount = cachedFollowers < 0 || cachedFollowing < 0 || targetUid == myUid
                if (needsCount) viewModelScope.launch {
                    try {
                        val followersDeferred = async {
                            supabase.postgrest["follows"].select {
                                filter { eq("target_uid", targetUid) }
                                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
                                limit(0)
                            }.countOrNull() ?: 0L
                        }
                        val followingDeferred = async {
                            supabase.postgrest["follows"].select {
                                filter { eq("from_uid", targetUid) }
                                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
                                limit(0)
                            }.countOrNull() ?: 0L
                        }
                        val followersCount = followersDeferred.await().toInt()
                        val followingCount = followingDeferred.await().toInt()
                        _followersCount.value = followersCount
                        _followingCount.value = followingCount
                        if (targetUid == myUid) {
                            val storedFollowers = _user.value?.followersCount ?: -1
                            val storedFollowing = _user.value?.followingCount ?: -1
                            if (followersCount != storedFollowers || followingCount != storedFollowing) {
                                try {
                                    firestore.collection("users").document(targetUid).update(
                                        mapOf("followersCount" to followersCount, "followingCount" to followingCount)
                                    ).await()
                                } catch (_: Exception) {}
                            }
                        }
                    } catch (e: Exception) {
                        if (cachedFollowers < 0) _followersCount.value = 0
                        if (cachedFollowing < 0) _followingCount.value = 0
                    }
                }

                // Rozet + okuma özeti arka planda
                syncReadingSummary(targetUid)

                // ── AŞAMA 2: Postlar — header görünür, altında skeleton göster ─
                val isOwnProfile  = (targetUid == myUid)
                val isPrivate     = _user.value?.isPrivate ?: false
                val canSeeContent = isOwnProfile || !isPrivate || _isFollowing.value
                if (!canSeeContent) { _posts.value = emptyList(); return@launch }

                if (lastLoadedUid != targetUid) {
                    lastPostDoc   = null
                    lastLoadedUid = targetUid
                    _posts.value  = emptyList()
                }

                _postsLoading.value = true
                val snap = try {
                    firestore.collection("feed")
                        .whereEqualTo("uid", targetUid)
                        .orderBy("ts", com.google.firebase.firestore.Query.Direction.DESCENDING)
                        .limit(POST_PAGE).get(Source.SERVER).await()
                } catch (_: Exception) {
                    // Çevrimdışı: önbellekten yükle
                    firestore.collection("feed")
                        .whereEqualTo("uid", targetUid)
                        .orderBy("ts", com.google.firebase.firestore.Query.Direction.DESCENDING)
                        .limit(POST_PAGE).get(Source.CACHE).await()
                }
                if (snap.documents.isNotEmpty()) lastPostDoc = snap.documents.last()
                _hasMorePosts.value = snap.documents.size >= POST_PAGE.toInt()

                // Gönderi sayısı arka planda
                viewModelScope.launch {
                    try {
                        val countSnap = firestore.collection("feed")
                            .whereEqualTo("uid", targetUid)
                            .count().get(com.google.firebase.firestore.AggregateSource.SERVER).await()
                        _postCount.value = countSnap.count.toInt()
                    } catch (e: Exception) {
                        _postCount.value = snap.documents.size
                    }
                }

                // Beğeniler
                val postIds = snap.documents.map { it.id }
                val likedIds = if (myUid.isNotEmpty() && postIds.isNotEmpty()) {
                    try {
                        supabase.postgrest["feed_likes"].select {
                            filter { eq("uid", myUid); isIn("post_id", postIds) }
                        }.decodeList<com.heftreng.app.data.model.FeedLikeRow>()
                            .mapNotNull { it.postId.takeIf { id -> id.isNotBlank() } }.toSet()
                    } catch (_: Exception) { emptySet() }
                } else emptySet()

                val rawPosts = snap.documents.mapNotNull { doc ->
                    val fd = doc.data ?: return@mapNotNull null
                    val postText = fd["text"] as? String ?: ""
                    val imageURL = fd["imageURL"] as? String ?: fd["imgUrl"] as? String ?: ""
                    val quoteObj = fd["quote"] as? Map<*, *>
                    val quoteText  = (quoteObj?.get("text")   as? String)?.takeIf { it.isNotBlank() } ?: fd["quoteText"]  as? String ?: ""
                    val bookName   = (quoteObj?.get("book")   as? String)?.takeIf { it.isNotBlank() } ?: fd["bookName"]   as? String ?: ""
                    val authorName = (quoteObj?.get("author") as? String)?.takeIf { it.isNotBlank() } ?: fd["authorName"] as? String ?: ""
                    val repostOf   = fd["repostOf"] as? String ?: fd["repostType"] as? String ?: ""
                    if (postText.isBlank() && imageURL.isBlank() && quoteText.isBlank() && repostOf.isBlank()) return@mapNotNull null

                    @Suppress("UNCHECKED_CAST")
                    val badges = (fd["badges"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    Post(
                        id            = doc.id,
                        uid           = fd["uid"]         as? String ?: "",
                        displayName   = (fd["displayName"] as? String)?.takeIf { it.isNotBlank() } ?: fd["name"] as? String ?: "",
                        name          = fd["name"]        as? String ?: "",
                        username      = fd["username"]    as? String ?: "",
                        photoURL      = fd["photoURL"]    as? String ?: "",
                        text          = postText,
                        imageURL      = imageURL,
                        ytVid         = fd["ytVid"]        as? String ?: "",
                        musicProvider   = fd["musicProvider"] as? String ?: "",
                        musicTrackId    = fd["musicTrackId"] as? String ?: "",
                        musicTitle      = fd["musicTitle"] as? String ?: "",
                        musicArtist     = fd["musicArtist"] as? String ?: "",
                        musicCover      = fd["musicCover"] as? String ?: "",
                        musicPreviewUrl = fd["musicPreviewUrl"] as? String ?: "",
                        musicStartMs    = (fd["musicStartMs"] as? Number)?.toInt() ?: 0,
                        musicDurMs      = (fd["musicDurMs"] as? Number)?.toInt() ?: 0,
                        badges        = badges,
                        quoteText     = quoteText,
                        bookName      = bookName,
                        authorName    = authorName,
                        repostOf            = repostOf,
                        repostUid           = fd["repostUid"]   as? String ?: "",
                        repostType          = fd["repostType"]  as? String ?: "",
                        repostId            = fd["repostId"]    as? String ?: "",
                        repostTitle         = fd["repostTitle"] as? String ?: "",
                        repostUrl           = fd["repostUrl"]   as? String ?: "",
                        repostImg           = fd["repostImg"]   as? String ?: "",
                        repostText          = fd["repostText"]        as? String ?: "",
                        repostAuthor        = fd["repostAuthor"]      as? String ?: "",
                        repostAuthorPhoto   = fd["repostAuthorPhoto"] as? String ?: "",
                        repostAuthorUid     = fd["repostAuthorUid"]   as? String ?: "",
                        repostSerialId         = fd["repostSerialId"]         as? String ?: "",
                        repostSerialTitle      = fd["repostSerialTitle"]      as? String ?: "",
                        repostSerialDesc       = fd["repostSerialDesc"]       as? String ?: "",
                        repostSerialCover      = fd["repostSerialCover"]      as? String ?: "",
                        repostSerialAuthorName = fd["repostSerialAuthorName"] as? String ?: "",
                        repostSerialAuthorUid  = fd["repostSerialAuthorUid"]  as? String ?: "",
                        repostSerialBg         = fd["repostSerialBg"]         as? String ?: "",
                        repostSerialChCount    = (fd["repostSerialChCount"]   as? Long)?.toInt() ?: 0,
                        serialId      = fd["serialId"]      as? String ?: "",
                        serialTitle   = fd["serialTitle"]   as? String ?: "",
                        serialCover   = fd["serialCover"]   as? String ?: fd["serialBg"] as? String ?: "",
                        chapterId     = fd["chapterId"]     as? String ?: "",
                        chapterTitle  = fd["chapterTitle"]  as? String ?: "",
                        chapterOrder  = (fd["chapterOrder"] as? Long)?.toInt() ?: 0,
                        likesCount      = (fd["likesCount"]    as? Long)?.toInt() ?: 0,
                        commentsCount   = (fd["commentsCount"] as? Long)?.toInt() ?: 0,
                        repostsCount    = (fd["reposts"]  as? Long)?.toInt() ?: 0,
                        isLikedByMe     = doc.id in likedIds,
                        ts              = fd["ts"] as? Timestamp,
                        coverImg        = fd["coverImg"]        as? String ?: "",
                        libraryBookId   = fd["libraryBookId"]   as? String ?: "",
                        libraryAuthorId = fd["libraryAuthorId"] as? String ?: "",
                        type            = fd["type"]            as? String ?: "",
                        mentions        = (fd["mentions"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        pinned          = fd["pinned"] as? Boolean ?: false,
                        pinnedAt        = fd["pinnedAt"] as? Timestamp,
                    )
                }.sortedWith(
                    // Sabitlenmiş gönderi(ler) her zaman en üstte, geri kalanı tarihe göre.
                    compareByDescending<Post> { it.pinned }
                        .thenByDescending { it.ts?.seconds ?: 0L }
                )

                // ✅ AŞAMA 2 TAMAMLANDI — postlar ekrana gelir
                _posts.value = rawPosts
                _postsLoading.value = false
                syncProfilePostCounts(rawPosts.map { it.id })
                enrichPostsInBackground(rawPosts)

                profileCache.getOrPut(targetUid) {
                    CacheEntry(ttlMs = 3 * 60_000L)
                }.set(Unit)

            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "loadProfile: ${e.message}")
                _error.value = e.message
            } finally {
                _loading.value = false
                _postsLoading.value = false
            }
        }
    }

    private fun enrichPostsInBackground(
        posts: List<Post>,
        target: MutableStateFlow<List<Post>> = _posts,
    ) {
        if (posts.isEmpty()) return
        viewModelScope.launch {
            try {
            // ── Avatar/isim: sadece eksik olanlar için Firestore'a git ─────────
            val uidsNeedingEnrich = posts
                .filter { it.displayName.isBlank() || it.photoURL.isBlank() }
                .map { it.uid }.filter { it.isNotBlank() }.distinct()

            if (uidsNeedingEnrich.isNotEmpty()) {
                val userMap = mutableMapOf<String, Pair<String, String>>()
                // chunk'ları paralel çalıştır
                uidsNeedingEnrich.chunked(10).map { chunk ->
                    async {
                        try {
                            firestore.collection("users")
                                .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                                .get().await()
                                .documents.forEach { doc ->
                                    val name  = (doc.getString("displayName") ?: doc.getString("name") ?: "").takeIf { it.isNotBlank() } ?: ""
                                    val photo = doc.getString("photoURL") ?: ""
                                    synchronized(userMap) { userMap[doc.id] = name to photo }
                                }
                        } catch (_: Exception) {}
                    }
                }.forEach { it.await() }

                if (userMap.isNotEmpty()) {
                    target.value = target.value.map { post ->
                        val (freshName, freshPhoto) = userMap[post.uid] ?: return@map post
                        post.copy(
                            displayName = freshName.ifBlank { post.displayName },
                            photoURL    = freshPhoto.ifBlank { post.photoURL },
                        )
                    }
                }
            }

            // ── Kapak görseli: sadece eksik olanlar, paralel Supabase sorgusu ──
            val needsCover = posts.filter { it.coverImg.isBlank() && it.bookName.isNotBlank() }
            if (needsCover.isNotEmpty()) {
                val coverEntries = needsCover.map { it.bookName }.distinct().map { title ->
                    async {
                        try {
                            val results = library.searchBooks(title)
                            val url = (results.firstOrNull { it.title.equals(title.trim(), ignoreCase = true) }
                                ?: results.firstOrNull())?.coverImg ?: ""
                            title to url
                        } catch (_: Exception) { title to "" }
                    }
                }.map { it.await() }

                val coverMap = coverEntries.filter { it.second.isNotBlank() }.toMap()
                if (coverMap.isNotEmpty()) {
                    target.value = target.value.map { post ->
                        if (post.coverImg.isBlank() && post.bookName.isNotBlank()) {
                            val url = coverMap[post.bookName] ?: return@map post
                            post.copy(coverImg = url)
                        } else post
                    }
                }
            }
            } catch (e: Exception) {
                // Arka plan zenginleştirme hatası — kullanıcı arayüzünü etkilemez, sessiz geç
                android.util.Log.w("ProfileVM", "enrichPostsInBackground: ${e.message}")
            }
        }
    }

    // ── Ana takip butonu — gizli hesap kontrolü yapar ────────────────────────
    // DÜZELTME: Hızlı ardışık tıklamalarda (veya bir önceki toggle isteği hâlâ
    // ağdayken) aynı anda iki farklı dala (ör. hem unfollow hem follow) girilip
    // optimistic state'in birbirini ezmesi, butonun "hiç değişmiyormuş" gibi
    // görünmesine yol açıyordu. İşlem sürerken yeni tıklamayı yok sayıyoruz.
    private var followActionInFlight = false

    fun toggleFollow(targetUid: String) {
        if (targetUid.isBlank()) {
            android.util.Log.w("ProfileVM", "toggleFollow: targetUid boş, işlem atlandı")
            return
        }
        if (followActionInFlight) {
            android.util.Log.d("ProfileVM", "toggleFollow: önceki işlem devam ediyor, atlandı")
            return
        }
        followActionInFlight = true
        val isPrivate = _user.value?.isPrivate ?: false
        android.util.Log.d(
            "ProfileVM",
            "toggleFollow: targetUid=$targetUid isFollowing=${_isFollowing.value} " +
                "requestStatus=${_followRequestStatus.value} isPrivate=$isPrivate"
        )
        when {
            _isFollowing.value                      -> unfollowUser(targetUid)
            _followRequestStatus.value == "pending" -> cancelFollowRequest(targetUid)
            isPrivate                               -> sendFollowRequest(targetUid)
            else                                    -> followUserDirectly(targetUid)
        }
    }

    // ── Takipten çık ─────────────────────────────────────────────────────────
    private fun unfollowUser(targetUid: String) {
        // Optimistic update — UI aninda guncellenir
        _isFollowing.value         = false
        _followRequestStatus.value = "none"
        _followersCount.value      = (_followersCount.value - 1).coerceAtLeast(0)
        viewModelScope.launch {
            try {
                supabase.postgrest["follows"].delete {
                    filter { eq("id", "${myUid}_$targetUid") }
                }
                firestore.collection("users").document(targetUid)
                    .update("followersCount", FieldValue.increment(-1))
                firestore.collection("users").document(myUid)
                    .update("followingCount", FieldValue.increment(-1))
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "unfollowUser hata, state geri alınıyor: ${e.message}")
                // Ağ hatasında optimistic değişikliği geri al — buton yanlış durumda takılı kalmasın
                _isFollowing.value    = true
                _followersCount.value = _followersCount.value + 1
                _error.value = e.message
            } finally { followActionInFlight = false }
        }
    }

    // ── Gizli hesaba takip isteği gönder ─────────────────────────────────────
    private fun sendFollowRequest(targetUid: String) {
        // Optimistic update — UI aninda guncellenir
        _followRequestStatus.value = "pending"
        viewModelScope.launch {
            try {
                // Tek Firestore çekimi — hem name hem photo için
                if (_cachedMyName2.isBlank() || _cachedMyPhoto2.isBlank()) {
                    val myDoc = try {
                        firestore.collection("users").document(myUid).get(Source.SERVER).await()
                    } catch (_: Exception) {
                        firestore.collection("users").document(myUid).get(Source.CACHE).await()
                    }
                    if (_cachedMyName2.isBlank())
                        _cachedMyName2  = myDoc.getString("displayName") ?: myDoc.getString("name") ?: ""
                    if (_cachedMyPhoto2.isBlank())
                        _cachedMyPhoto2 = myDoc.getString("photoURL") ?: ""
                }
                val fromName  = _cachedMyName2
                val fromPhoto = _cachedMyPhoto2

                // followRequests/{targetUid}/pending/{fromUid}
                firestore.collection("followRequests").document(targetUid)
                    .collection("pending").document(myUid).set(mapOf(
                        "fromUid"   to myUid,
                        "fromName"  to fromName,
                        "fromPhoto" to fromPhoto,
                        "targetUid" to targetUid,
                        "ts"        to Timestamp.now(),
                    )).await()

                _followRequestStatus.value = "pending"

                // Bildirim
                firestore.collection("userNotifs").document(targetUid).collection("msgs").add(mapOf(
                    "fromUid"   to myUid,
                    "fromName"  to fromName,
                    "fromPhoto" to fromPhoto,
                    "type"      to "follow_request",
                    "feedId"    to "",
                    "postId"    to "",
                    "title"     to "$fromName seni takip etmek istiyor",
                    "sub"       to "",
                    "ico"       to "person_add",
                    "message"   to "$fromName seni takip etmek istiyor",
                    "url"       to "",
                    "read"      to false,
                    "ts"        to Timestamp.now(),
                )).await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "sendFollowRequest hata, state geri alınıyor: ${e.message}")
                _followRequestStatus.value = "none"
                _error.value = e.message
            } finally { followActionInFlight = false }
        }
    }

    // ── Bekleyen isteği iptal et ──────────────────────────────────────────────
    private fun cancelFollowRequest(targetUid: String) {
        // Optimistic update — UI aninda guncellenir
        _followRequestStatus.value = "none"
        viewModelScope.launch {
            try {
                firestore.collection("followRequests").document(targetUid)
                    .collection("pending").document(myUid).delete().await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "cancelFollowRequest hata, state geri alınıyor: ${e.message}")
                _followRequestStatus.value = "pending"
                _error.value = e.message
            } finally { followActionInFlight = false }
        }
    }

    // ── Açık hesaba direkt takip ──────────────────────────────────────────────
    private fun followUserDirectly(targetUid: String) {
        // Optimistic update — UI aninda guncellenir
        _isFollowing.value         = true
        _followRequestStatus.value = "accepted"
        _followersCount.value     += 1
        viewModelScope.launch {
            try {
                // İki Firestore get() paralel — biri diğerini beklemez.
                // DÜZELTME: CACHE fallback'i de exception fırlatabiliyordu
                // (doküman cache'te hiç yoksa) — bu, async{} içinde coroutine
                // iptaliyle çakışıp uncaught exception olarak crash'e yol
                // açıyordu. Artık cache de başarısız olursa null dönüyor.
                val myDocDeferred     = async {
                    try { firestore.collection("users").document(myUid).get(Source.SERVER).await() }
                    catch (e: Exception) {
                        android.util.Log.w("ProfileVM", "myDoc SERVER hatası: ${e.message}")
                        try { firestore.collection("users").document(myUid).get(Source.CACHE).await() }
                        catch (e2: Exception) { android.util.Log.w("ProfileVM", "myDoc CACHE de başarısız: ${e2.message}"); null }
                    }
                }
                val targetDocDeferred = async {
                    try { firestore.collection("users").document(targetUid).get(Source.SERVER).await() }
                    catch (e: Exception) {
                        android.util.Log.w("ProfileVM", "targetDoc SERVER hatası: ${e.message}")
                        try { firestore.collection("users").document(targetUid).get(Source.CACHE).await() }
                        catch (e2: Exception) { android.util.Log.w("ProfileVM", "targetDoc CACHE de başarısız: ${e2.message}"); null }
                    }
                }
                val myDoc     = myDocDeferred.await()
                val targetDoc = targetDocDeferred.await()
                val fromName    = myDoc?.getString("displayName") ?: myDoc?.getString("name") ?: ""
                val fromPhoto   = myDoc?.getString("photoURL") ?: ""
                val targetName  = targetDoc?.getString("displayName") ?: targetDoc?.getString("name") ?: ""
                val targetPhoto = targetDoc?.getString("photoURL") ?: ""

                supabase.postgrest["follows"].upsert(
                    FollowRow(
                        id          = "${myUid}_$targetUid",
                        fromUid     = myUid,
                        fromName    = fromName,
                        fromPhoto   = fromPhoto,
                        targetUid   = targetUid,
                        targetName  = targetName,
                        targetPhoto = targetPhoto,
                    )
                )

                // NOT: _isFollowing/_followRequestStatus/_followersCount zaten
                // yukarıda optimistic olarak set edildi — burada TEKRAR
                // set etmek (özellikle += 1) çift sayıma yol açıyordu
                // (takip edilen kullanıcının takipçi sayısı +2 artıyordu).
                firestore.collection("users").document(targetUid)
                    .update("followersCount", FieldValue.increment(1))
                firestore.collection("users").document(myUid)
                    .update("followingCount", FieldValue.increment(1))

                // Bildirim
                firestore.collection("userNotifs").document(targetUid).collection("msgs").add(mapOf(
                    "fromUid"   to myUid,
                    "fromName"  to fromName,
                    "fromPhoto" to fromPhoto,
                    "type"      to "follow",
                    "feedId"    to "",
                    "postId"    to "",
                    "title"     to "$fromName seni takip etmeye başladı",
                    "sub"       to "",
                    "ico"       to "person_add",
                    "message"   to "$fromName seni takip etmeye başladı",
                    "url"       to "",
                    "read"      to false,
                    "ts"        to Timestamp.now(),
                )).await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "followUserDirectly hata, state geri alınıyor: ${e.message}")
                // Ağ hatasında optimistic değişikliği geri al — buton yanlış durumda takılı kalmasın
                _isFollowing.value         = false
                _followRequestStatus.value = "none"
                _followersCount.value      = (_followersCount.value - 1).coerceAtLeast(0)
                _error.value = e.message
            } finally { followActionInFlight = false }
        }
    }


    fun loadMorePosts(targetUid: String) {
        val last = lastPostDoc ?: return
        if (_loadingMore.value || !_hasMorePosts.value) return
        viewModelScope.launch {
            _loadingMore.value = true
            try {
                val snap = firestore.collection("feed")
                    .whereEqualTo("uid", targetUid)
                    .orderBy("ts", com.google.firebase.firestore.Query.Direction.DESCENDING)
                    .startAfter(last)
                    .limit(POST_PAGE).get().await()
                if (snap.documents.isNotEmpty()) lastPostDoc = snap.documents.last()
                _hasMorePosts.value = snap.documents.size >= POST_PAGE.toInt()
                val morePostIds = snap.documents.map { it.id }
                val moreLikedIds = if (myUid.isNotEmpty() && morePostIds.isNotEmpty()) {
                    try {
                        supabase.postgrest["feed_likes"].select {
                            filter { eq("uid", myUid); isIn("post_id", morePostIds) }
                        }.decodeList<com.heftreng.app.data.model.FeedLikeRow>()
                            .mapNotNull { it.postId.takeIf { id -> id.isNotBlank() } }.toSet()
                    } catch (_: Exception) { emptySet() }
                } else emptySet()
                // Yeni postları mevcut listeye ekle (tam parse için mevcut rawPost mantığını tekrar ederiz)
                val newPosts = snap.documents.mapNotNull { doc ->
                    val fd = doc.data ?: return@mapNotNull null
                    val quoteObj   = fd["quote"] as? Map<*, *>
                    val quoteText  = (quoteObj?.get("text")   as? String)?.takeIf { it.isNotBlank() } ?: fd["quoteText"]  as? String ?: ""
                    val bookName   = (quoteObj?.get("book")   as? String)?.takeIf { it.isNotBlank() } ?: fd["bookName"]   as? String ?: ""
                    val authorName = (quoteObj?.get("author") as? String)?.takeIf { it.isNotBlank() } ?: fd["authorName"] as? String ?: ""
                    val repostOf   = fd["repostOf"] as? String ?: fd["repostType"] as? String ?: ""
                    @Suppress("UNCHECKED_CAST")
                    val badges = (fd["badges"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    com.heftreng.app.data.model.Post(
                        id          = doc.id,
                        uid         = fd["uid"]         as? String ?: "",
                        displayName = fd["displayName"] as? String ?: fd["name"] as? String ?: "",
                        name        = fd["name"]        as? String ?: "",
                        username    = fd["username"]    as? String ?: "",
                        photoURL    = fd["photoURL"]    as? String ?: "",
                        text        = fd["text"]        as? String ?: "",
                        title       = fd["title"]        as? String ?: "",
                        category    = fd["category"]     as? String ?: "",
                        imageURL    = fd["imageURL"]    as? String ?: fd["imgUrl"] as? String ?: "",
                        ytVid       = fd["ytVid"]        as? String ?: "",
                        musicProvider   = fd["musicProvider"] as? String ?: "",
                        musicTrackId    = fd["musicTrackId"] as? String ?: "",
                        musicTitle      = fd["musicTitle"] as? String ?: "",
                        musicArtist     = fd["musicArtist"] as? String ?: "",
                        musicCover      = fd["musicCover"] as? String ?: "",
                        musicPreviewUrl = fd["musicPreviewUrl"] as? String ?: "",
                        musicStartMs    = (fd["musicStartMs"] as? Number)?.toInt() ?: 0,
                        musicDurMs      = (fd["musicDurMs"] as? Number)?.toInt() ?: 0,
                        badges      = badges,
                        quoteText   = quoteText,
                        bookName    = bookName,
                        authorName  = authorName,
                        repostOf            = repostOf,
                        repostUid           = fd["repostUid"]   as? String ?: "",
                        repostType          = fd["repostType"]  as? String ?: "",
                        repostId            = fd["repostId"]    as? String ?: "",
                        repostTitle         = fd["repostTitle"] as? String ?: "",
                        repostUrl           = fd["repostUrl"]   as? String ?: "",
                        repostImg           = fd["repostImg"]   as? String ?: "",
                        repostText          = fd["repostText"]        as? String ?: "",
                        repostAuthor        = fd["repostAuthor"]      as? String ?: "",
                        repostAuthorPhoto   = fd["repostAuthorPhoto"] as? String ?: "",
                        repostAuthorUid     = fd["repostAuthorUid"]   as? String ?: "",
                        repostSerialId         = fd["repostSerialId"]         as? String ?: "",
                        repostSerialTitle      = fd["repostSerialTitle"]      as? String ?: "",
                        repostSerialDesc       = fd["repostSerialDesc"]       as? String ?: "",
                        repostSerialCover      = fd["repostSerialCover"]      as? String ?: "",
                        repostSerialAuthorName = fd["repostSerialAuthorName"] as? String ?: "",
                        repostSerialAuthorUid  = fd["repostSerialAuthorUid"]  as? String ?: "",
                        repostSerialBg         = fd["repostSerialBg"]         as? String ?: "",
                        repostSerialChCount    = (fd["repostSerialChCount"]   as? Long)?.toInt() ?: 0,
                        serialId      = fd["serialId"]      as? String ?: "",
                        serialTitle   = fd["serialTitle"]   as? String ?: "",
                        serialCover   = fd["serialCover"]   as? String ?: fd["serialBg"] as? String ?: "",
                        chapterId     = fd["chapterId"]     as? String ?: "",
                        chapterTitle  = fd["chapterTitle"]  as? String ?: "",
                        chapterOrder  = (fd["chapterOrder"] as? Long)?.toInt() ?: 0,
                        likesCount    = (fd["likesCount"]    as? Long)?.toInt() ?: 0,
                        commentsCount = (fd["commentsCount"] as? Long)?.toInt() ?: 0,
                        repostsCount  = (fd["reposts"]  as? Long)?.toInt() ?: 0,
                        isLikedByMe   = doc.id in moreLikedIds,
                        ts          = fd["ts"]          as? com.google.firebase.Timestamp,
                        mentions    = (fd["mentions"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                    )
                }
                _posts.value = _posts.value + newPosts
                syncProfilePostCounts(newPosts.map { it.id })
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
            finally { _loadingMore.value = false }
        }
    }

    fun updateProfile(displayName: String, bio: String, website: String) {
        viewModelScope.launch {
            try {
                firestore.collection("users").document(myUid).update(mapOf(
                    "displayName" to displayName,
                    "name"        to displayName,
                    "bio"         to bio,
                    "website"     to website,
                )).await()
                _user.value = _user.value?.copy(displayName = displayName, bio = bio, website = website)

                // Supabase users tablosunu da güncelle — öneri listesi buradan besleniyor.
                try {
                    supabase.postgrest["users"].upsert(
                        mapOf(
                            "uid"          to myUid,
                            "display_name" to displayName,
                            "bio"          to bio,
                        )
                    )
                } catch (e: Exception) {
                    android.util.Log.w("ProfileVM", "Supabase users sync failed: ${e.message}")
                }

                // Feed gönderilerindeki displayName'i de güncelle (denormalization sync)
                syncUserFieldsInFeed(displayName = displayName, username = null)
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
        }
    }

    /** Profil "okuma özet kartı" — booksRead, quotesShared ve rozetler paralel çekilir.
     *  Tüm sorgular count(EXACT)+limit(0) kullanır; satır verisi inmez. */
    private fun syncReadingSummary(targetUid: String) {
        viewModelScope.launch {
            try {
                // 3 bağımsız Supabase isteği aynı anda
                val booksDeferred = async {
                    try {
                        supabase.postgrest["reading_status"].select {
                            filter { eq("uid", targetUid); eq("status", "okudum") }
                            count(io.github.jan.supabase.postgrest.query.Count.EXACT)
                            limit(0)
                        }.countOrNull()?.toInt() ?: 0
                    } catch (_: Exception) { 0 }
                }
                val quotesDeferred = async {
                    try {
                        supabase.postgrest["book_quotes"].select {
                            filter { eq("uid", targetUid) }
                            count(io.github.jan.supabase.postgrest.query.Count.EXACT)
                            limit(0)
                        }.countOrNull()?.toInt() ?: 0
                    } catch (_: Exception) { 0 }
                }
                val badgesDeferred = async {
                    try { library.getUserBadgeIds(targetUid) }
                    catch (_: Exception) { emptySet() }
                }

                val completedBooks = booksDeferred.await()
                val quotesCount    = quotesDeferred.await()
                val badgeIds       = badgesDeferred.await()

                _user.value = _user.value?.copy(
                    booksRead    = completedBooks,
                    quotesShared = quotesCount,
                )
                _badgeIds.value = badgeIds
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
        }
    }
    /** Beğeni / yorum sayılarını Supabase'den çek.
     *  Her post için ayrı count() yerine tek sorguda tüm id'leri filtreler,
     *  sadece post_id alanını seçer — büyük veri indirmez. */
    private fun syncProfilePostCounts(postIds: List<String>) {
        val ids = postIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            try {
                // Paralel: beğeni ve yorum sayıları aynı anda
                val likesDeferred = async {
                    try {
                        supabase.postgrest["feed_likes"]
                            .select { filter { isIn("post_id", ids) } }
                            .decodeList<com.heftreng.app.data.model.FeedLikeRow>()
                    } catch (_: Exception) { emptyList() }
                }
                val commentsDeferred = async {
                    try {
                        supabase.postgrest["feed_comments"]
                            .select { filter { isIn("post_id", ids) } }
                            .decodeList<com.heftreng.app.data.model.FeedCommentRow>()
                    } catch (_: Exception) { emptyList() }
                }

                val likeRows    = likesDeferred.await()
                val commentRows = commentsDeferred.await()

                val likeCounts    = likeRows.groupingBy { it.postId }.eachCount()
                val commentCounts = commentRows.groupingBy { it.postId }.eachCount()
                if (likeCounts.isEmpty() && commentCounts.isEmpty()) return@launch

                _posts.value = _posts.value.map { post ->
                    if (post.id !in ids) return@map post
                    post.copy(
                        likesCount    = likeCounts[post.id]    ?: post.likesCount,
                        commentsCount = commentCounts[post.id] ?: post.commentsCount,
                    )
                }
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
        }
    }

    // ── Profil gönderilerinde beğeni / silme / düzenleme ─────────────────────
    private var _cachedMyName2  : String = ""
    private var _cachedMyPhoto2 : String = ""

    fun toggleLikePost(post: com.heftreng.app.data.model.Post) {
        if (myUid.isEmpty()) return
        val nowLiked = !post.isLikedByMe
        _posts.value = _posts.value.map {
            if (it.id == post.id) it.copy(
                isLikedByMe = nowLiked,
                likesCount  = maxOf(0, it.likesCount + if (nowLiked) 1 else -1)
            ) else it
        }
        viewModelScope.launch {
            try {
                if (nowLiked) {
                    if (_cachedMyName2.isBlank()) {
                        val d = firestore.collection("users").document(myUid).get().await().data ?: emptyMap()
                        _cachedMyName2  = d["displayName"] as? String ?: d["name"] as? String
                            ?: auth.currentUser?.displayName ?: "Kullanıcı"
                        _cachedMyPhoto2 = d["photoURL"] as? String ?: ""
                    }
                    val myName  = _cachedMyName2
                    val myPhoto = _cachedMyPhoto2

                    val existing = try {
                        supabase.postgrest["feed_likes"]
                            .select { filter { eq("post_id", post.id); eq("uid", myUid) }; limit(1) }
                            .decodeList<com.heftreng.app.data.model.FeedLikeRow>()
                    } catch (_: Exception) { emptyList() }

                    if (existing.isEmpty()) {
                        supabase.postgrest["feed_likes"].insert(
                            mapOf(
                                "id"        to "${post.id}_$myUid",
                                "post_id"   to post.id,
                                "uid"       to myUid,
                                "name"      to myName,
                                "photo_url" to myPhoto,
                            )
                        )
                        if (post.uid.isNotEmpty() && post.uid != myUid) {
                            firestore.collection("userNotifs").document(post.uid).collection("msgs").add(mapOf(
                                "fromUid" to myUid, "fromName" to myName, "fromPhoto" to myPhoto,
                                "type" to "like", "feedId" to post.id, "postId" to post.id,
                                "title" to "$myName gönderini beğendi", "sub" to post.text.take(60),
                                "ico" to "favorite",
                                "ts" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                            )).await()
                        }
                    }
                } else {
                    supabase.postgrest["feed_likes"].delete {
                        filter { eq("post_id", post.id); eq("uid", myUid) }
                    }
                }
                // Gerçek sayıyı arka planda doğrula
                val realCount = try {
                    supabase.postgrest["feed_likes"]
                        .select { filter { eq("post_id", post.id) } }
                        .decodeList<com.heftreng.app.data.model.FeedLikeRow>().size
                } catch (_: Exception) { -1 }
                if (realCount >= 0) {
                    _posts.value = _posts.value.map {
                        if (it.id == post.id) it.copy(likesCount = realCount) else it
                    }
                }
            } catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
        }
    }

    /**
     * feedVm.repost()/unrepost() Firestore yazmasını yapar; bu fonksiyon sadece
     * Profile ekranının kendi _posts state'ini senkron tutar (ConnectedPostCard
     * onRepostOverride/onUnrepostOverride üzerinden çağırır).
     */
    fun markPostReposted(postId: String, reposted: Boolean) {
        _posts.value = _posts.value.map {
            if (it.id == postId) it.copy(
                isRepostedByMe = reposted,
                repostsCount   = maxOf(0, it.repostsCount + if (reposted) 1 else -1),
            ) else it
        }
    }

    // ── Profilde sabitleme ────────────────────────────────────────────────
    // Kullanıcı isteği: profilde bir gönderiyi en üste sabitleyebilme.
    // Aynı anda sadece bir gönderi sabit kalabilir — yeni bir gönderi
    // sabitlenince öncekinin sabitlemesi otomatik kaldırılır.
    fun pinPost(postId: String) {
        if (myUid.isEmpty()) return
        val previousPinnedId = _posts.value.firstOrNull { it.pinned }?.id
        val now = com.google.firebase.Timestamp.now()

        // Optimistic update — UI anında güncellenir.
        _posts.value = _posts.value
            .map { p ->
                when (p.id) {
                    postId            -> p.copy(pinned = true, pinnedAt = now)
                    previousPinnedId  -> p.copy(pinned = false, pinnedAt = null)
                    else              -> p
                }
            }
            .sortedWith(compareByDescending<Post> { it.pinned }.thenByDescending { it.ts?.seconds ?: 0L })

        viewModelScope.launch {
            try {
                val postRef = firestore.collection("feed").document(postId)
                if (postRef.get().await().getString("uid") != myUid) return@launch // güvenlik

                val batch = firestore.batch()
                batch.update(postRef, mapOf("pinned" to true, "pinnedAt" to now))
                if (previousPinnedId != null && previousPinnedId != postId) {
                    batch.update(
                        firestore.collection("feed").document(previousPinnedId),
                        mapOf("pinned" to false, "pinnedAt" to null),
                    )
                }
                batch.commit().await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "pinPost hata: ${e.message}")
                _error.value = e.message
                // Hata olursa optimistic değişikliği geri al.
                load(uid = myUid, forceRefresh = true)
            }
        }
    }

    fun unpinPost(postId: String) {
        if (myUid.isEmpty()) return
        _posts.value = _posts.value
            .map { p -> if (p.id == postId) p.copy(pinned = false, pinnedAt = null) else p }
            .sortedWith(compareByDescending<Post> { it.pinned }.thenByDescending { it.ts?.seconds ?: 0L })

        viewModelScope.launch {
            try {
                val postRef = firestore.collection("feed").document(postId)
                if (postRef.get().await().getString("uid") != myUid) return@launch
                postRef.update(mapOf("pinned" to false, "pinnedAt" to null)).await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "unpinPost hata: ${e.message}")
                _error.value = e.message
                load(uid = myUid, forceRefresh = true)
            }
        }
    }

    // ── Arşivleme ─────────────────────────────────────────────────────────
    // Kullanıcı isteği: "sildiğimiz paylaşımlara sonradan tekrar
    // ulaşabilmemiz mümkün mü?" — kalıcı silme yerine gönderi kendi
    // users/{uid}/archivedPosts alt koleksiyonuna taşınıyor (feed'den
    // gerçekten kaldırılıyor ama veri kaybolmuyor). Mevcut feed sorgularının
    // hiçbiri değişmiyor çünkü doküman feed koleksiyonundan gerçekten siliniyor.
    fun deleteOwnPost(postId: String) {
        if (myUid.isEmpty()) return
        val removedPost = _posts.value.firstOrNull { it.id == postId }
        _posts.value = _posts.value.filter { it.id != postId }
        viewModelScope.launch {
            try {
                val postRef = firestore.collection("feed").document(postId)
                val postDoc = postRef.get().await()
                if (postDoc.getString("uid") != myUid) return@launch

                val data = postDoc.data?.toMutableMap() ?: run {
                    // Doküman zaten okunamıyorsa arşivlemeden direkt sil.
                    postRef.delete().await()
                    return@launch
                }
                data["archivedAt"]       = com.google.firebase.Timestamp.now()
                data["originalPostId"]   = postId

                // Önce arşive yaz, yazma başarılı olduktan SONRA orijinali sil —
                // ters sırada yapılırsa yazma başarısız olduğunda veri kaybolur.
                firestore.collection("users").document(myUid)
                    .collection("archivedPosts").document(postId)
                    .set(data).await()
                postRef.delete().await()
            }
            catch (e: Exception) {
                android.util.Log.w("ProfileVM", "deleteOwnPost (arşivleme) hata: ${e.message}")
                _error.value = e.message
                // Arşivleme/silme başarısız oldu — gönderiyi listeye geri koy
                // ki kullanıcı "silindi" sanıp kaybolduğunu düşünmesin.
                removedPost?.let { p ->
                    if (_posts.value.none { it.id == p.id }) {
                        _posts.value = (_posts.value + p).sortedByDescending { it.ts }
                    }
                }
            }
        }
    }

    // Arşivlenmiş gönderileri listeler (Arşivim ekranı için).
    private val _archivedPosts = MutableStateFlow<List<Post>>(emptyList())
    val archivedPosts = _archivedPosts.asStateFlow()

    private val _archivedLoading = MutableStateFlow(false)
    val archivedLoading = _archivedLoading.asStateFlow()

    fun loadArchivedPosts() {
        if (myUid.isEmpty()) return
        viewModelScope.launch {
            _archivedLoading.value = true
            try {
                val snap = firestore.collection("users").document(myUid)
                    .collection("archivedPosts")
                    .orderBy("archivedAt", Query.Direction.DESCENDING)
                    .get().await()
                _archivedPosts.value = snap.documents.mapNotNull { it.toPostOrNull() }
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "loadArchivedPosts hata: ${e.message}")
            } finally {
                _archivedLoading.value = false
            }
        }
    }

    // Arşivden geri yükler: feed'e geri kopyalar, arşivden kaldırır.
    fun restoreArchivedPost(postId: String) {
        if (myUid.isEmpty()) return
        viewModelScope.launch {
            try {
                val archiveRef = firestore.collection("users").document(myUid)
                    .collection("archivedPosts").document(postId)
                val archiveDoc = archiveRef.get().await()
                val data = archiveDoc.data?.toMutableMap() ?: return@launch
                data.remove("archivedAt")
                data.remove("originalPostId")

                firestore.collection("feed").document(postId).set(data).await()
                archiveRef.delete().await()

                _archivedPosts.value = _archivedPosts.value.filter { it.id != postId }
                // Geri yüklenen gönderi feed listesine de eklensin (en üste).
                archiveDoc.toPostOrNull()?.let { restored ->
                    _posts.value = (listOf(restored) + _posts.value)
                }
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "restoreArchivedPost hata: ${e.message}")
                _error.value = e.message
            }
        }
    }

    // Arşivden kalıcı olarak siler (kullanıcı "kalıcı sil" derse).
    fun permanentlyDeleteArchivedPost(postId: String) {
        if (myUid.isEmpty()) return
        val removed = _archivedPosts.value.firstOrNull { it.id == postId }
        _archivedPosts.value = _archivedPosts.value.filter { it.id != postId }
        viewModelScope.launch {
            try {
                firestore.collection("users").document(myUid)
                    .collection("archivedPosts").document(postId)
                    .delete().await()
            } catch (e: Exception) {
                android.util.Log.w("ProfileVM", "permanentlyDeleteArchivedPost hata: ${e.message}")
                _error.value = e.message
                removed?.let { p ->
                    if (_archivedPosts.value.none { it.id == p.id }) {
                        _archivedPosts.value = _archivedPosts.value + p
                    }
                }
            }
        }
    }

    // DocumentSnapshot'tan Post'a dönüşüm — arşiv listesi için.
    private fun com.google.firebase.firestore.DocumentSnapshot.toPostOrNull(): Post? {
        val d = data ?: return null
        return try {
            Post(
                id           = id,
                uid          = d["uid"] as? String ?: "",
                text         = d["text"] as? String ?: "",
                title        = d["title"] as? String ?: "",
                displayName  = d["displayName"] as? String ?: d["name"] as? String ?: "",
                name         = d["name"] as? String ?: "",
                photoURL     = d["photoURL"] as? String ?: "",
                imageURL     = d["imageURL"] as? String ?: "",
                ts           = d["ts"] as? com.google.firebase.Timestamp ?: com.google.firebase.Timestamp.now(),
            )
        } catch (e: Exception) {
            android.util.Log.w("ProfileVM", "toPostOrNull hata: ${e.message}")
            null
        }
    }

    fun editOwnPost(postId: String, newTitle: String = "", newText: String) {
        if (myUid.isEmpty() || newText.isBlank()) return
        viewModelScope.launch {
            try {
                // Güvenlik: post sahibi mi kontrol et
                val postDoc = firestore.collection("feed").document(postId).get().await()
                if (postDoc.getString("uid") != myUid) return@launch
                firestore.collection("feed").document(postId)
                    .update(mapOf("text" to newText, "title" to newTitle.trim())).await()
                _posts.value = _posts.value.map { if (it.id == postId) it.copy(text = newText, title = newTitle.trim()) else it }
            }
            catch (e: Exception) { android.util.Log.w("ProfileVM", e.message ?: ""); _error.value = e.message }
        }
    }

    // ── Kaydedilen gönderiler (Beğendikleri tab) ─────────────────────────────
    fun loadSavedPosts() {
        val uid = myUid
        if (uid.isEmpty()) return
        viewModelScope.launch {
            _savedLoading.value = true
            try {
                // feed_saves Supabase'den oku
                val postIds = try {
                    supabase.postgrest["feed_saves"].select {
                        filter { eq("uid", uid) }
                        limit(30)
                    }.decodeList<com.heftreng.app.data.model.FeedSaveRow>()
                        .mapNotNull { it.postId.takeIf { id -> id.isNotBlank() } }.distinct()
                } catch (_: Exception) { emptyList() }

                if (postIds.isEmpty()) { _savedPosts.value = emptyList(); return@launch }

                // Batch: 10'ar 10'ar (Firestore in-query limiti)
                val posts = mutableListOf<Post>()
                postIds.chunked(10).forEach { chunk ->
                    val snap = firestore.collection("feed")
                        .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                        .get().await()
                    snap.documents.forEach { doc ->
                        val fd = doc.data ?: return@forEach
                        val quoteObj   = fd["quote"] as? Map<*, *>
                        val repostOf   = fd["repostOf"] as? String ?: fd["repostType"] as? String ?: ""
                        @Suppress("UNCHECKED_CAST")
                        val badges = (fd["badges"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                        posts.add(Post(
                            id            = doc.id,
                            uid           = fd["uid"]      as? String ?: "",
                            displayName   = (fd["name"]    as? String)?.takeIf { it.isNotBlank() } ?: "",
                            name          = fd["name"]     as? String ?: "",
                            username      = fd["username"] as? String ?: "",
                            photoURL      = fd["photoURL"] as? String ?: "",
                            text          = fd["text"]     as? String ?: "",
                            title         = fd["title"]    as? String ?: "",
                            category      = fd["category"] as? String ?: "",
                            imageURL      = fd["imgUrl"]   as? String ?: fd["imageURL"] as? String ?: "",
                            ytVid         = fd["ytVid"]     as? String ?: "",
                            musicProvider   = fd["musicProvider"] as? String ?: "",
                            musicTrackId    = fd["musicTrackId"] as? String ?: "",
                            musicTitle      = fd["musicTitle"] as? String ?: "",
                            musicArtist     = fd["musicArtist"] as? String ?: "",
                            musicCover      = fd["musicCover"] as? String ?: "",
                            musicPreviewUrl = fd["musicPreviewUrl"] as? String ?: "",
                            musicStartMs    = (fd["musicStartMs"] as? Number)?.toInt() ?: 0,
                            musicDurMs      = (fd["musicDurMs"] as? Number)?.toInt() ?: 0,
                            badges        = badges,
                            quoteText     = (quoteObj?.get("text")   as? String) ?: fd["quoteText"]  as? String ?: "",
                            bookName      = (quoteObj?.get("book")   as? String) ?: fd["bookName"]   as? String ?: "",
                            authorName    = (quoteObj?.get("author") as? String) ?: fd["authorName"] as? String ?: "",
                            repostOf            = repostOf,
                            repostUid           = fd["repostUid"]   as? String ?: "",
                            repostType          = fd["repostType"]  as? String ?: "",
                            repostId            = fd["repostId"]    as? String ?: "",
                            repostTitle         = fd["repostTitle"] as? String ?: "",
                            repostUrl           = fd["repostUrl"]   as? String ?: "",
                            repostImg           = fd["repostImg"]   as? String ?: "",
                            repostText          = fd["repostText"]        as? String ?: "",
                            repostAuthor        = fd["repostAuthor"]      as? String ?: "",
                            repostAuthorPhoto   = fd["repostAuthorPhoto"] as? String ?: "",
                            repostAuthorUid     = fd["repostAuthorUid"]   as? String ?: "",
                            repostSerialId         = fd["repostSerialId"]         as? String ?: "",
                            repostSerialTitle      = fd["repostSerialTitle"]      as? String ?: "",
                            repostSerialDesc       = fd["repostSerialDesc"]       as? String ?: "",
                            repostSerialCover      = fd["repostSerialCover"]      as? String ?: "",
                            repostSerialAuthorName = fd["repostSerialAuthorName"] as? String ?: "",
                            repostSerialAuthorUid  = fd["repostSerialAuthorUid"]  as? String ?: "",
                            repostSerialBg         = fd["repostSerialBg"]         as? String ?: "",
                            repostSerialChCount    = (fd["repostSerialChCount"]   as? Long)?.toInt() ?: 0,
                            serialId      = fd["serialId"]      as? String ?: "",
                            serialTitle   = fd["serialTitle"]   as? String ?: "",
                            serialCover   = fd["serialCover"]   as? String ?: fd["serialBg"] as? String ?: "",
                            chapterId     = fd["chapterId"]     as? String ?: "",
                            chapterTitle  = fd["chapterTitle"]  as? String ?: "",
                            chapterOrder  = (fd["chapterOrder"] as? Long)?.toInt() ?: 0,
                            likesCount    = (fd["likes"]    as? Long)?.toInt() ?: 0,
                            commentsCount = (fd["cmtCount"] as? Long)?.toInt() ?: 0,
                            repostsCount  = (fd["reposts"]  as? Long)?.toInt() ?: 0,
                            ts            = fd["ts"] as? com.google.firebase.Timestamp,
                            mentions      = (fd["mentions"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        ))
                    }
                }
                val sorted = posts.sortedByDescending { it.ts?.seconds ?: 0L }
                _savedPosts.value = sorted
                enrichPostsInBackground(sorted, _savedPosts)
            } catch (e: Exception) {
                com.heftreng.app.util.Analytics.recordError(e)
            } finally {
                _savedLoading.value = false
            }
        }
    }

    // ── Profil / Kapak fotoğrafı güncelle ────────────────────────────────────
    fun updateProfilePhoto(
        imageUri: android.net.Uri,
        storage : com.google.firebase.storage.FirebaseStorage,
        onDone  : (String) -> Unit = {},
        onError : (String) -> Unit = {},
    ) {
        if (myUid.isEmpty()) { onError("Kullanıcı bulunamadı"); return }
        _loading.value = true
        viewModelScope.launch {
            try {
                val ref = storage.reference.child("profile_photos/${myUid}.jpg")
                ref.putFile(imageUri).await()
                val url = ref.downloadUrl.await().toString()
                firestore.collection("users").document(myUid).update("photoURL", url).await()
                _user.value = _user.value?.copy(photoURL = url)
                onDone(url)
            } catch (e: Exception) {
                com.heftreng.app.util.Analytics.recordError(e)
                onError(e.localizedMessage ?: "Fotoğraf yüklenemedi")
            } finally {
                _loading.value = false
            }
        }
    }

    fun updateCoverPhoto(
        imageUri: android.net.Uri,
        storage : com.google.firebase.storage.FirebaseStorage,
        onDone  : (String) -> Unit = {},
        onError : (String) -> Unit = {},
    ) {
        if (myUid.isEmpty()) { onError("Kullanıcı bulunamadı"); return }
        _loading.value = true
        viewModelScope.launch {
            try {
                val ref = storage.reference.child("cover_photos/${myUid}.jpg")
                ref.putFile(imageUri).await()
                val url = ref.downloadUrl.await().toString()
                firestore.collection("users").document(myUid).update(mapOf(
                    "coverPhoto" to url,
                    "coverURL"   to url,
                )).await()
                _user.value = _user.value?.copy(coverPhoto = url)
                onDone(url)
            } catch (e: Exception) {
                com.heftreng.app.util.Analytics.recordError(e)
                onError(e.localizedMessage ?: "Kapak fotoğrafı yüklenemedi")
            } finally {
                _loading.value = false
            }
        }
    }

    // ── Username güncelle ─────────────────────────────────────────────────────
    /**
     * Türkçe karakterleri ASCII karşılıklarına dönüştürür (Locale.ROOT safe).
     * ğ→g  ş→s  ı→i  İ→i  ö→o  ü→u  ç→c
     */
    private fun normalizeTurkish(s: String): String = s
        .replace('ğ', 'g').replace('Ğ', 'g')
        .replace('ş', 's').replace('Ş', 's')
        .replace('ı', 'i').replace('İ', 'i')
        .replace('ö', 'o').replace('Ö', 'o')
        .replace('ü', 'u').replace('Ü', 'u')
        .replace('ç', 'c').replace('Ç', 'c')

    fun updateUsername(newUsername: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        if (myUid.isEmpty() || newUsername.isBlank()) return

        // 1. Türkçe normalize → ASCII lowercase → sadece [a-z0-9_] → max 20 karakter
        val handle = normalizeTurkish(newUsername.trim())
            .lowercase(java.util.Locale.ROOT)
            .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }
            .take(20)

        if (handle.isBlank())  { onError("Geçersiz kullanıcı adı"); return }
        if (com.heftreng.app.util.ReservedUsernames.isReserved(handle)) {
            onError("Bu kullanıcı adı site sayfaları için ayrılmış"); return
        }
        if (handle.length < 3) { onError("Kullanıcı adı en az 3 karakter olmalı"); return }
        if (handle.first() == '_' || handle.last() == '_') {
            onError("Kullanıcı adı alt çizgi ile başlayıp bitemez"); return
        }

        viewModelScope.launch {
            try {
                val oldHandle = _user.value?.username
                    ?.let { normalizeTurkish(it.trim()).lowercase(java.util.Locale.ROOT) } ?: ""

                // Aynı handle ise işlem yapma
                if (oldHandle == handle) { onSuccess(); return@launch }

                val usernamesRef = firestore.collection("usernames")
                val usersRef     = firestore.collection("users")

                // ── Atomik transaction: check→reserve aynı operasyonda ──────────
                // İki kullanıcının aynı anda aynı handle'ı alması engellenir.
                firestore.runTransaction { tx ->
                    val takenSnap = tx.get(usernamesRef.document(handle))
                    if (takenSnap.exists()) {
                        val ownerUid = takenSnap.getString("uid") ?: ""
                        if (ownerUid != myUid) throw Exception("Bu kullanıcı adı alınmış")
                    }
                    // Eski handle'ı serbest bırak
                    if (oldHandle.isNotBlank()) tx.delete(usernamesRef.document(oldHandle))
                    // Yeni handle'ı rezerve et
                    tx.set(
                        usernamesRef.document(handle),
                        mapOf(
                            "uid"       to myUid,
                            "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                        )
                    )
                    // users dokümanını güncelle
                    tx.update(
                        usersRef.document(myUid),
                        mapOf("username" to handle, "usernameLower" to handle)
                    )
                }.await()

                _user.value = _user.value?.copy(username = handle)
                syncUserFieldsInFeed(displayName = null, username = handle)

                // Supabase users tablosunu da güncelle — kullanıcı araması buradan besleniyor
                try {
                    supabase.postgrest["users"].upsert(
                        mapOf(
                            "uid"            to myUid,
                            "username"       to handle,
                            "username_lower" to handle,
                        )
                    )
                } catch (e: Exception) {
                    android.util.Log.w("ProfileVM", "Supabase username sync failed: ${e.message}")
                }

                onSuccess()

            } catch (e: Exception) {
                val msg = e.message ?: "Hata"
                val friendlyMsg = when {
                    msg.contains("PERMISSION_DENIED", ignoreCase = true) ->
                        "E-posta adresinizi doğrulamanız gerekiyor. Lütfen gelen kutunuzu kontrol edin."
                    msg.contains("alınmış", ignoreCase = true) -> msg
                    else -> msg
                }
                onError(friendlyMsg)
            }
        }
    }

    /**
     * Kullanıcının tüm feed gönderilerinde [displayName] ve/veya [username] alanını günceller.
     * Firestore batch limiti 500 olduğundan 400'erli gruplar hâlinde yazılır.
     * null geçilen alan güncellenmez.
     */
    private suspend fun syncUserFieldsInFeed(displayName: String?, username: String?) {
        if (displayName == null && username == null) return
        try {
            var lastDoc: com.google.firebase.firestore.DocumentSnapshot? = null
            val batchSize = 400
            while (true) {
                var query = firestore.collection("feed")
                    .whereEqualTo("uid", myUid)
                    .limit(batchSize.toLong())
                lastDoc?.let { query = query.startAfter(it) }

                val snap = query.get().await()
                if (snap.isEmpty) break

                val batch = firestore.batch()
                for (doc in snap.documents) {
                    val updates = mutableMapOf<String, Any>()
                    if (displayName != null) {
                        updates["displayName"] = displayName
                        updates["name"]        = displayName
                    }
                    if (username != null) {
                        updates["username"] = username
                    }
                    batch.update(doc.reference, updates)
                }
                batch.commit().await()

                if (snap.documents.size < batchSize) break
                lastDoc = snap.documents.last()
            }
        } catch (e: Exception) {
            android.util.Log.w("ProfileVM", "syncUserFieldsInFeed failed: ${e.message}")
        }
    }

}
