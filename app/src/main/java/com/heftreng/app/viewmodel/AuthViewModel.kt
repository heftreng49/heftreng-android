package com.heftreng.app.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.heftreng.app.R
import android.content.SharedPreferences
import javax.inject.Named
import com.heftreng.app.utils.HeftrangMessagingService
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val auth     : FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val supabase : SupabaseClient,
    @Named("auth_prefs") private val prefs: SharedPreferences,
) : ViewModel() {

    // ── Kayıtlı Hesaplar ─────────────────────────────────────────────────────
    // Format: "email1::pass1|||email2::pass2"  (Google hesapları pass="__google__")
    // Güvenlik notu: şifre cihaz-local SharedPreferences'ta şifrelenmemiş tutulur.
    // Production için EncryptedSharedPreferences kullanılabilir.

    private val _savedAccounts = MutableStateFlow<List<SavedAccount>>(emptyList())
    val savedAccounts = _savedAccounts.asStateFlow()

    data class SavedAccount(
        val email      : String,
        val displayName: String,
        val photoURL   : String,
        val password   : String,   // Google için "__google__"
        val uid        : String,
    )

    // Kayıt akışı sırasında authStateListener'ın _currentUser'ı erken (doğrulama
    // ekranından önce) güncellemesini önlemek için flag. createUserWithEmailAndPassword
    // çağrıldığı anda Firebase Auth SDK kullanıcıyı otomatik oturuma sokar ve listener
    // tetiklenir — bu, AuthScreen'in doğrulama ekranını atlayıp direkt içeri girmesine
    // sebep olabiliyordu (race condition).
    private var registrationInProgress = false

    private val authStateListener = FirebaseAuth.AuthStateListener {
        // registrationInProgress: kayıt akışı bitmeden listener'ın _currentUser'ı
        // güncellemesini engelle (race condition önlemi).
        // verificationSent/Pending: doğrulama ekranı açıkken currentUser null olsa bile
        // listener bunu sıfırlamamalı.
        if (!registrationInProgress && !_verificationSent.value && !_verificationPending.value) {
            _currentUser.value = it.currentUser
        }
    }

    init {
        auth.addAuthStateListener(authStateListener)
        loadSavedAccounts()
    }

    private fun loadSavedAccounts() {
        val raw = prefs.getString("saved_accounts", "") ?: ""
        _savedAccounts.value = raw.split("|||")
            .filter { it.contains("::") }
            .mapNotNull { entry ->
                val parts = entry.split("::")
                if (parts.size < 5) return@mapNotNull null
                SavedAccount(
                    email       = parts[0],
                    displayName = parts[1],
                    photoURL    = parts[2],
                    password    = parts[3],
                    uid         = parts[4],
                )
            }
    }

    private fun saveAccount(email: String, displayName: String, photoURL: String, password: String, uid: String) {
        val accounts = _savedAccounts.value.toMutableList()
        accounts.removeAll { it.email == email }   // güncelleme için önce sil
        accounts.add(0, SavedAccount(email, displayName, photoURL, password, uid))
        val raw = accounts.take(5).joinToString("|||") {
            "${it.email}::${it.displayName}::${it.photoURL}::${it.password}::${it.uid}"
        }
        prefs.edit().putString("saved_accounts", raw).apply()
        _savedAccounts.value = accounts.take(5)
    }

    fun removeAccount(email: String) {
        val accounts = _savedAccounts.value.filter { it.email != email }
        val raw = accounts.joinToString("|||") {
            "${it.email}::${it.displayName}::${it.photoURL}::${it.password}::${it.uid}"
        }
        prefs.edit().putString("saved_accounts", raw).apply()
        _savedAccounts.value = accounts
    }

    // Kaydedilmiş hesaba tek dokunuşla geçiş
    fun switchAccount(account: SavedAccount, context: Context) {
        viewModelScope.launch {
            _loading.value = true
            try {
                if (account.password == "__google__") {
                    // Google hesabı: mevcut oturumu kapat, Google picker aç
                    // Çağıran taraf googleLauncher'ı başlatmalı — sadece signOut yapıyoruz
                    auth.signOut()
                    _currentUser.value = null
                    _switchToGoogle.value = true
                } else {
                    auth.signOut()
                    val result = auth.signInWithEmailAndPassword(account.email, account.password).await()
                    val user = result.user ?: return@launch
                    if (!user.isEmailVerified) {
                        try { user.sendEmailVerification().await() } catch (_: Exception) {}
                        auth.signOut()
                        _error.value = "EMAIL_NOT_VERIFIED"
                        return@launch
                    }
                    syncFcmToken(user.uid)
                    _currentUser.value = user
                }
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _loading.value = false
            }
        }
    }

    private val _switchToGoogle = MutableStateFlow(false)
    val switchToGoogle = _switchToGoogle.asStateFlow()
    fun clearSwitchToGoogle() { _switchToGoogle.value = false }

    private val _verificationSent = MutableStateFlow(false)
    val verificationSent = _verificationSent.asStateFlow()
    private val _verificationPending = MutableStateFlow(false)
    val verificationPending = _verificationPending.asStateFlow()
    fun clearVerificationPending() {
        _verificationPending.value = false
        // Listener artık currentUser'ı normal güncelleyebilir
        _currentUser.value = auth.currentUser
    }
    fun clearVerificationSent() {
        _verificationSent.value = false
        _currentUser.value = auth.currentUser
    }

    // ── Doğrulama bekleyen hesabın bilgileri (bellekte, diske yazılmaz) ──────
    // signOut sonrası auth.currentUser=null olduğu için reload/resend için gerekiyor.
    private var pendingEmail    = ""
    private var pendingPassword = ""
    private fun clearPendingCredentials() { pendingEmail = ""; pendingPassword = "" }
    /** Giriş yapıldı ama e-posta henüz doğrulanmamış — UI'dan tetiklenir. */
    fun triggerVerificationPending() {
        if (!_verificationPending.value) {
            _verificationPending.value = true
            android.util.Log.d("AuthVM", "triggerVerificationPending: verificationPending=true set edildi (email=${auth.currentUser?.email})")
            // Eğer daha önce mail gönderilmemişse gönder
            viewModelScope.launch {
                try {
                    auth.currentUser?.sendEmailVerification()?.await()
                    android.util.Log.d("AuthVM", "triggerVerificationPending: sendEmailVerification BAŞARILI")
                } catch (e: Exception) {
                    android.util.Log.e("AuthVM", "triggerVerificationPending: sendEmailVerification HATA: ${e.javaClass.simpleName} - ${e.message}", e)
                }
            }
        }
    }

    private val _currentUser = MutableStateFlow<FirebaseUser?>(auth.currentUser)
    val currentUser = _currentUser.asStateFlow()

    val currentEmail: String get() = auth.currentUser?.email ?: ""

    private val _error   = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()


    fun getGoogleSignInClient(context: Context) = GoogleSignIn.getClient(
        context,
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(context.getString(R.string.default_web_client_id))
            .requestEmail()
            .build()
    )

    fun signInWithGoogle(idToken: String) {
        viewModelScope.launch {
            _loading.value = true
            try {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                val result     = auth.signInWithCredential(credential).await()
                val user       = result.user ?: return@launch
                if (result.additionalUserInfo?.isNewUser == true) {
                    // Yeni kullanıcı: Google profilini Firestore'a yaz
                    createUserDoc(user)
                    acceptTerms(method = "google_register")
                    com.heftreng.app.util.Analytics.event("sign_up", "method" to "google")
                } else {
                    // Eski kullanıcı: sadece lastSeen güncelle
                    // displayName/photoURL'e dokunma — kullanıcı uygulama içinde değiştirmiş olabilir
                    // Sadece Firestore'da hiç isim yoksa Google'dan doldur
                    val doc = firestore.collection("users").document(user.uid).get().await()
                    val existingName = doc.getString("displayName")?.takeIf { it.isNotBlank() && it != "Kullanıcı" }
                    val updates = mutableMapOf<String, Any>(
                        "lastSeen"   to com.google.firebase.Timestamp.now(),
                        "appVersion" to "",
                        "platform"   to "android",
                    )
                    if (existingName == null) {
                        // İsim hiç yok veya "Kullanıcı" yazıyor — Google'dan doldur
                        user.displayName?.takeIf { it.isNotBlank() }?.let {
                            updates["displayName"] = it
                            updates["name"]        = it
                        }
                        user.photoUrl?.toString()?.takeIf { it.isNotBlank() }?.let {
                            updates["photoURL"] = it
                        }
                    }
                    updates["signInMethod"] = "google"
                    firestore.collection("users").document(user.uid).update(updates)
                    acceptTerms(method = "google_login")
                    com.heftreng.app.util.Analytics.event("login", "method" to "google")
                }
                _currentUser.value = user
                syncFcmToken(user.uid)
                syncEmailVerified(user) // Google her zaman true — Firestore'u güncelle
                // Hesabı kaydet
                saveAccount(
                    email       = user.email ?: "",
                    displayName = user.displayName ?: user.email?.substringBefore("@") ?: "",
                    photoURL    = user.photoUrl?.toString() ?: "",
                    password    = "__google__",
                    uid         = user.uid,
                )
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _loading.value = false
            }
        }
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch {
            _loading.value = true
            try {
                val result = auth.signInWithEmailAndPassword(email, password).await()
                val user   = result.user ?: return@launch
                android.util.Log.d("AuthVM", "signInWithEmail: uid=${user.uid}, isEmailVerified=${user.isEmailVerified}")

                // Email doğrulanmamışsa içeri alma — doğrulama maili yeniden gönder
                if (!user.isEmailVerified) {
                    try {
                        user.sendEmailVerification().await()
                        android.util.Log.d("AuthVM", "signInWithEmail: sendEmailVerification BAŞARILI -> ${user.email}")
                    } catch (e: Exception) {
                        android.util.Log.e("AuthVM", "signInWithEmail: sendEmailVerification HATA: ${e.javaClass.simpleName} - ${e.message}", e)
                    }
                    pendingEmail    = email
                    pendingPassword = password
                    auth.signOut()
                    _verificationPending.value = true
                    _error.value = "EMAIL_NOT_VERIFIED" // AuthScreen bu kodu yakalar
                    com.heftreng.app.util.Analytics.event("login_blocked_unverified")
                    android.util.Log.d("AuthVM", "signInWithEmail: verificationPending=true, EMAIL_NOT_VERIFIED set edildi")
                    return@launch
                }

                syncFcmToken(user.uid)
                syncEmailVerified(user) // Firestore'u güncelle
                acceptTerms(method = "email_login")
                com.heftreng.app.util.Analytics.event("login", "method" to "email")
                // ── Tek Firestore çağrısı: displayName hem Auth'a hem saveAccount'a ──
                val userDoc  = try { firestore.collection("users").document(user.uid).get().await() } catch (_: Exception) { null }
                val nameFromDb = userDoc?.getString("displayName")?.takeIf { it.isNotBlank() }
                              ?: userDoc?.getString("name")?.takeIf { it.isNotBlank() }

                if (user.displayName.isNullOrBlank() && nameFromDb != null) {
                    try {
                        val profileUpdates = com.google.firebase.auth.userProfileChangeRequest { displayName = nameFromDb }
                        user.updateProfile(profileUpdates).await()
                        firestore.collection("users").document(user.uid)
                            .update(mapOf("displayName" to nameFromDb, "name" to nameFromDb))
                    } catch (_: Exception) {}
                }
                val nameForSave = nameFromDb ?: user.displayName ?: email.substringBefore("@")
                saveAccount(
                    email       = user.email ?: "",
                    displayName = nameForSave,
                    photoURL    = user.photoUrl?.toString() ?: "",
                    password    = password,
                    uid         = user.uid,
                )
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _loading.value = false
            }
        }
    }

    // ── Hesap Firebase Auth'ta oluşturulduktan SONRA çalışan adımlar ─────────
    // KRİTİK: Firestore'a profil yazma işlemi (createUserDoc) artık doğrulama
    // mailinin gönderilmesini ASLA engelleyemez. Eskiden bu yazım (security rules,
    // ağ hatası, vs. herhangi bir sebepten) başarısız olduğunda hata dışarıdaki
    // catch'e düşüyor; sendEmailVerification(), signOut() ve verificationSent=true
    // satırlarına hiç ulaşılmıyordu — kullanıcı kayıt ekranında donup kalıyor,
    // doğrulama onay ekranı hiç açılmıyordu. Artık profil yazımı ayrı try/catch
    // içinde — başarısız olsa bile loglanır ve akış doğrulama adımına devam eder.
    private suspend fun finishRegistrationAfterAccountCreated(
        user: FirebaseUser,
        displayName: String,
        email: String,
        password: String,
        tag: String = "AuthVM",
    ) {
        com.heftreng.app.util.Analytics.event("sign_up", "method" to "email")
        try {
            createUserDoc(user, displayName)
            syncFcmToken(user.uid)
            acceptTerms(method = "email_register")
            android.util.Log.d(tag, "Profil oluşturma adımları BAŞARILI -> uid=${user.uid}")
        } catch (e: Exception) {
            // Profil yazımı başarısız olsa bile kullanıcı doğrulama mailini almalı;
            // profil daha sonra (giriş/doğrulama sonrası) tekrar denenebilir.
            android.util.Log.e(tag, "Profil oluşturma HATA (yine de devam ediliyor): ${e.javaClass.simpleName} - ${e.message}", e)
        }

        try {
            user.sendEmailVerification().await()
            android.util.Log.d(tag, "sendEmailVerification BAŞARILI -> ${user.email}")
        } catch (e: Exception) {
            android.util.Log.e(tag, "sendEmailVerification HATA: ${e.javaClass.simpleName} - ${e.message}", e)
        }

        // signOut ÖNCE yapılmalı — authStateListener currentUser=null görür,
        // LaunchedEffect tetiklenmez, kullanıcı doğrudan içeri giremez.
        pendingEmail    = email
        pendingPassword = password
        auth.signOut()
        _currentUser.value = null
        // verificationSent ÖNCE set et, SONRA registrationInProgress kapat
        _verificationSent.value = true
        android.util.Log.d(tag, "verificationSent = true set edildi")
    }

    fun registerWithEmail(email: String, password: String, displayName: String) {
        viewModelScope.launch {
            _loading.value = true
            // createUserWithEmailAndPassword çağrılır çağrılmaz authStateListener tetiklenir;
            // doğrulama maili gönderilip signOut yapılana kadar _currentUser'ın güncellenmesini
            // engelle (aşağıdaki finally'de tekrar açılır).
            registrationInProgress = true
            try {
                // ── KATMAN 1: Cloud Function güvenlik kontrolü ────────────────
                // Tek kullanımlık email, hız sınırı, isim doğrulama
                android.util.Log.d("AuthVM", "registerWithEmail: verifyRegistration çağrılıyor (email=$email)")
                val verifyResult = com.google.firebase.functions.FirebaseFunctions
                    .getInstance()
                    .getHttpsCallable("verifyRegistration")
                    .call(mapOf("email" to email, "displayName" to displayName))
                    .await()
                @Suppress("UNCHECKED_CAST")
                val resultData = verifyResult.data as? Map<String, Any>
                val allowed    = resultData?.get("allowed") as? Boolean ?: true
                android.util.Log.d("AuthVM", "verifyRegistration sonucu: allowed=$allowed, data=$resultData")
                if (!allowed) {
                    _error.value = resultData?.get("reason") as? String ?: "Kayıt engeliendi"
                    android.util.Log.w("AuthVM", "Kayıt engellendi: ${_error.value}")
                    return@launch
                }

                // ── KATMAN 2: Firebase Auth ile hesap oluştur ─────────────────
                android.util.Log.d("AuthVM", "createUserWithEmailAndPassword çağrılıyor")
                val result = auth.createUserWithEmailAndPassword(email, password).await()
                val user   = result.user ?: run {
                    android.util.Log.e("AuthVM", "createUserWithEmailAndPassword: user null döndü")
                    _error.value = "Hesap oluşturulamadı, lütfen tekrar deneyin."
                    return@launch
                }
                android.util.Log.d("AuthVM", "Kullanıcı oluşturuldu: uid=${user.uid}")
                finishRegistrationAfterAccountCreated(user, displayName, email, password)
            } catch (e: com.google.firebase.functions.FirebaseFunctionsException) {
                // Function çalışmazsa (offline, cold start) devam et — açık kalmasın
                android.util.Log.w("AuthVM", "verifyRegistration unavailable: code=${e.code}, message=${e.message}", e)
                try {
                    android.util.Log.d("AuthVM", "Fallback: createUserWithEmailAndPassword çağrılıyor")
                    val result = auth.createUserWithEmailAndPassword(email, password).await()
                    val user   = result.user ?: run {
                        android.util.Log.e("AuthVM", "Fallback: createUserWithEmailAndPassword user null döndü")
                        _error.value = "Hesap oluşturulamadı, lütfen tekrar deneyin."
                        return@launch
                    }
                    android.util.Log.d("AuthVM", "Fallback: Kullanıcı oluşturuldu: uid=${user.uid}")
                    finishRegistrationAfterAccountCreated(user, displayName, email, password, tag = "AuthVM-Fallback")
                } catch (e2: Exception) {
                    android.util.Log.e("AuthVM", "Fallback HATA: ${e2.javaClass.simpleName} - ${e2.message}", e2)
                    _error.value = e2.message
                }
            } catch (e: Exception) {
                android.util.Log.e("AuthVM", "registerWithEmail genel HATA: ${e.javaClass.simpleName} - ${e.message}", e)
                _error.value = e.message
            } finally {
                // registrationInProgress, _verificationSent set edildikten SONRA kapatılmalı.
                // Yoksa authStateListener erken tetiklenip currentUser'ı günceller.
                registrationInProgress = false
                _loading.value = false
            }
        }
    }

    // ── FCM token senkronizasyonu ─────────────────────────────────────────────
    // 1. Önce SharedPreferences'taki pending token'a bak (uygulama ilk açılışta
    //    kullanıcı giriş yapmadan önce token yenilenmişse buraya yazılmış olur)
    // 2. Yoksa Firebase'den taze token al
    // Her iki durumda da Firestore'a yaz
    private fun syncFcmToken(uid: String) {
        viewModelScope.launch {
            try {
                val token = FirebaseMessaging.getInstance().token.await()
                if (token.isNotEmpty()) {
                    firestore.collection("users").document(uid)
                        .update(mapOf(
                            "fcmToken"     to token,
                            "fcmUpdatedAt" to FieldValue.serverTimestamp(),
                        ))
                }
            } catch (_: Exception) {}
        }
    }

    // Firebase Auth'un isEmailVerified değerini Firestore'a yaz.
    // Böylece admin paneli Firestore'dan okuyabilir; admin'in elle onaylamasına gerek yok.
    // Google kullanıcıları her zaman true döndürür, email kullanıcıları linke tıklayınca true olur.
    private fun syncEmailVerified(user: com.google.firebase.auth.FirebaseUser) {
        viewModelScope.launch {
            try {
                user.reload().await() // Auth token'ını yenile — en güncel değeri al
                firestore.collection("users").document(user.uid)
                    .update("emailVerified", user.isEmailVerified)
            } catch (_: Exception) {}
        }
    }

    // Context gerektiren varyant — MainActivity'den çağrılabilir
    fun syncFcmTokenWithContext(context: Context, uid: String) {
        // Önce pending token'ı dene (daha hızlı)
        val pending = HeftrangMessagingService.consumePendingToken(context)
        if (pending != null) {
            firestore.collection("users").document(uid)
                .update(mapOf(
                    "fcmToken"     to pending,
                    "fcmUpdatedAt" to FieldValue.serverTimestamp(),
                ))
        }
        // Ardından taze token ile güncelle
        syncFcmToken(uid)
    }

    private suspend fun createUserDoc(user: FirebaseUser, overrideName: String? = null) {
        val name     = overrideName?.takeIf { it.isNotBlank() }
                       ?: user.displayName?.takeIf { it.isNotBlank() }
                       ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                       ?: "Kullanıcı"
        val photoURL = user.photoUrl?.toString() ?: ""

        // 1. Firebase Auth profilini güncelle — displayName boş kalmasın
        try {
            val profileUpdates = com.google.firebase.auth.userProfileChangeRequest {
                displayName = name
            }
            user.updateProfile(profileUpdates).await()
        } catch (e: Exception) { com.heftreng.app.util.Analytics.recordError(e) }

        // 2. Firestore users koleksiyonuna yaz
        val username = generateUniqueUsername(name)
        firestore.collection("users").document(user.uid).set(mapOf(
            "uid"         to user.uid,
            "displayName" to name,
            "name"        to name,
            "username"      to username,
            "usernameLower" to username.lowercase(),
            "email"         to (user.email ?: ""),
            "photoURL"    to photoURL,
            "coverPhoto"  to "",
            "bio"         to "",
            "website"     to "",
            "xp"          to 0,  "kf_xp"     to 0,
            "level"       to 1,
            "streak"      to 0,  "kf_streak" to 0,
            "banned"        to false,
            "followersCount" to 0,
            "followingCount" to 0,
            "postsCount"     to 0,
            // Google ile giriş yapanların emaili Firebase tarafından zaten doğrulanmış olur.
            // Email/şifre ile kayıt olanlarda admin onayı gerektiği için false başlatıyoruz.
            "emailVerified" to user.providerData.any { it.providerId == "google.com" },
            "signInMethod"  to if (user.providerData.any { it.providerId == "google.com" }) "google" else "email",
            "createdAt"   to com.google.firebase.Timestamp.now(),
            "lastSeen"    to com.google.firebase.Timestamp.now(),
            "appVersion"  to "",
            "platform"    to "android",
        ), com.google.firebase.firestore.SetOptions.merge()).await()

        // 3. username benzersizlik kaydı
        firestore.collection("usernames").document(username).set(
            mapOf("uid" to user.uid)
        ).await()

        // NOT: Supabase users tablosuna yazma Cloud Function (onUserCreated) tarafından
        // yapılıyor — Firebase Auth trigger'ı ile service_role key kullanarak.
        // Android tarafından Supabase'e yazma yapılmıyor (güvenlik).
    }

    private suspend fun generateUniqueUsername(displayName: String): String {
        val uid = auth.currentUser?.uid ?: ""
        val existing = try {
            if (uid.isNotBlank())
                firestore.collection("users").document(uid).get().await().getString("username")
            else null
        } catch (e: Exception) { null }
        if (!existing.isNullOrBlank()) return existing

        val base = displayName.lowercase()
            .replace(Regex("[^a-z0-9_]"), "")
            .take(20)
            .ifBlank { "user" }
            .let { if (com.heftreng.app.util.ReservedUsernames.isReserved(it)) it.take(16) + "_kurdi" else it }

        var handle = base
        var attempt = 0
        while (attempt < 8) {
            // ÖNCEKİ: önce "var mı?" diye get() ile bakılıp SONRA ayrı bir adımda
            // set() ile yazılıyordu (createUserDoc içinde) — bu iki adım arasında
            // (TOCTOU / yarış durumu) iki kullanıcı aynı anda aynı isimle kayıt
            // olursa, ikisi de "boş" görüp aynı username'i alabiliyordu, ikinci
            // set() birinciyi sessizce eziyordu. Artık tek bir transaction içinde
            // "boşsa hemen rezerve et" yapılıyor — atomik, çakışma imkansız.
            if (claimUsername(handle, uid)) return handle
            handle = base.take(16) + (1000..9999).random()
            attempt++
        }
        // Son çare: uid'in bir kısmını ekleyip garanti benzersiz yap
        val fallback = base.take(12) + "_" + uid.takeLast(6)
        claimUsername(fallback, uid)
        return fallback
    }

    /** [handle] dolu değilse transaction içinde anında rezerve eder. Başarılıysa true. */
    private suspend fun claimUsername(handle: String, uid: String): Boolean = try {
        firestore.runTransaction { tx ->
            val ref  = firestore.collection("usernames").document(handle)
            val snap = tx.get(ref)
            if (snap.exists() && snap.getString("uid") != uid) {
                throw IllegalStateException("username_taken")
            }
            tx.set(ref, mapOf("uid" to uid))
        }.await()
        true
    } catch (e: Exception) { false }

    fun signOut() {
        auth.signOut()
        _currentUser.value = null
        clearPendingCredentials()
        _verificationPending.value = false
        _verificationSent.value    = false
    }

    fun sendPasswordReset(
        email    : String,
        onSuccess: () -> Unit,
        onError  : (String) -> Unit,
    ) {
        if (email.isBlank()) { onError("E-posta adresini girin"); return }
        viewModelScope.launch {
            try {
                auth.sendPasswordResetEmail(email.trim()).await()
                onSuccess()
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Hata oluştu")
            }
        }
    }

    fun clearError() { _error.value = null }
    // ══════════════════════════════════════════════════════════════════════
    //  KULLANIM KOŞULLARI KABULU — Yasal Audit Trail
    //
    //  Kaydedilen veriler:
    //    users/{uid}            → termsAcceptedAt, termsVersion (hızlı erişim)
    //    terms_acceptances/{id} → tam audit kaydı (denetim/mahkeme için)
    //
    //  Her kayıt şunları içerir:
    //    - uid, email
    //    - timestamp (sunucu saati)
    //    - termsVersion, privacyVersion
    //    - platform (android), appVersion
    //    - method: "email_register" | "google" | "email_login"
    //    - termsUrl, privacyUrl
    // ══════════════════════════════════════════════════════════════════════
    fun acceptTerms(method: String = "email_login", appVersion: String = "") {
        val user = auth.currentUser ?: return
        val uid  = user.uid
        val now  = com.google.firebase.Timestamp.now()

        viewModelScope.launch {
            try {
                val termsVersion   = "1.0"
                val privacyVersion = "1.0"
                val termsUrl       = "https://heftrengkurdi.com/terms"
                val privacyUrl     = "https://heftrengkurdi.com/privacy"

                // 1. users/{uid} — hızlı erişim için özet
                firestore.collection("users").document(uid).update(
                    mapOf(
                        "termsAcceptedAt"      to now,
                        "termsVersion"         to termsVersion,
                        "privacyVersion"       to privacyVersion,
                    )
                ).await()

                // 2. terms_acceptances — değiştirilemez audit trail
                //    Her kabul ayrı belge olarak saklanır (üzerine yazılmaz)
                firestore.collection("terms_acceptances").add(
                    mapOf(
                        "uid"            to uid,
                        "email"          to (user.email ?: ""),
                        "ts"             to now,
                        "termsVersion"   to termsVersion,
                        "privacyVersion" to privacyVersion,
                        "termsUrl"       to termsUrl,
                        "privacyUrl"     to privacyUrl,
                        "platform"       to "android",
                        "appVersion"     to appVersion,
                        "method"         to method,  // email_register | google | email_login
                    )
                ).await()

            } catch (_: Exception) {}
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    //  HESAP SİLME  (Play Store Politikası — Kasım 2023 zorunluluğu)
    //  1. Firestore kullanıcı belgesi silinir
    //  2. Firebase Auth hesabı silinir
    //  Büyük veriler (gönderiler, yorumlar) Cloud Function ile cascade silinir
    // ══════════════════════════════════════════════════════════════════════
    fun deleteAccount(
        onSuccess : () -> Unit,
        onError   : (String) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val user = auth.currentUser ?: run { onError("Oturum bulunamadı"); return@launch }
                val uid  = user.uid

                // 1. Firestore kullanıcı belgesi
                try { firestore.collection("users").document(uid).delete().await() }
                catch (_: Exception) {}

                // 2. Kullanıcının bildirim belgesi
                try { firestore.collection("userNotifs").document(uid).delete().await() }
                catch (_: Exception) {}

                // 3. Firestore feed postlarını sil — başkalarının feed'inde görünmesin
                try {
                    val postSnap = firestore.collection("feed")
                        .whereEqualTo("uid", uid)
                        .get().await()
                    val batch = firestore.batch()
                    postSnap.documents.forEach { batch.delete(it.reference) }
                    if (postSnap.documents.isNotEmpty()) batch.commit().await()
                } catch (_: Exception) {}

                // 4. Supabase users tablosunu sil — takip önerilerinde çıkmasın
                try {
                    supabase.postgrest["users"].delete {
                        filter { eq("uid", uid) }
                    }
                } catch (_: Exception) {}

                // 5. Supabase follows tablosunu temizle (takip eden/edilenler)
                try {
                    supabase.postgrest["follows"].delete {
                        filter { or { eq("from_uid", uid); eq("target_uid", uid) } }
                    }
                } catch (_: Exception) {}

                // 6. Kayıtlı hesabı SharedPreferences'tan kaldır
                try {
                    val saved = prefs.getString("saved_accounts", "") ?: ""
                    val remaining = saved.split("|").filter { !it.contains("::$uid") }.joinToString("|")
                    prefs.edit().putString("saved_accounts", remaining).apply()
                } catch (_: Exception) {}

                // 7. Firebase Auth hesabını sil (son adım — sonrası auth dinleyicisi tetiklenir)
                user.delete().await()

                onSuccess()
            } catch (e: com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException) {
                onError("Hesabı silmek için lütfen tekrar giriş yapın.")
            } catch (e: Exception) {
                onError(e.message ?: "Hesap silinirken hata oluştu")
            }
        }
    }


    fun reloadAndCheckVerification(onVerified: () -> Unit, onNotYet: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            try {
                val current = auth.currentUser
                if (current == null) {
                    // signOut yapıldıktan sonra currentUser null — pending credentials ile yeniden giriş
                    if (pendingEmail.isBlank() || pendingPassword.isBlank()) {
                        _error.value = "Oturum süresi doldu, lütfen tekrar giriş yapın."
                        return@launch
                    }
                    val result = auth.signInWithEmailAndPassword(pendingEmail, pendingPassword).await()
                    val user   = result.user ?: run { _error.value = "Giriş başarısız"; return@launch }
                    user.reload().await()
                    android.util.Log.d("AuthVM", "reloadAndCheckVerification (re-login): isEmailVerified=${user.isEmailVerified}")
                    if (user.isEmailVerified) {
                        clearPendingCredentials()
                        syncEmailVerified(user)
                        syncFcmToken(user.uid)
                        _currentUser.value = user
                        onVerified()
                    } else {
                        auth.signOut()
                        _currentUser.value = null
                        onNotYet()
                    }
                } else {
                    current.reload().await()
                    android.util.Log.d("AuthVM", "reloadAndCheckVerification: isEmailVerified=${current.isEmailVerified} (email=${current.email})")
                    if (current.isEmailVerified) {
                        clearPendingCredentials()
                        syncEmailVerified(current)
                        _currentUser.value = current
                        onVerified()
                    } else {
                        onNotYet()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AuthVM", "reloadAndCheckVerification HATA: ${e.javaClass.simpleName} - ${e.message}", e)
                _error.value = e.message
            } finally {
                _loading.value = false
            }
        }
    }

    fun resendVerificationEmail() {
        viewModelScope.launch {
            _loading.value = true
            try {
                val user = auth.currentUser
                    ?: if (pendingEmail.isNotBlank() && pendingPassword.isNotBlank()) {
                        val r = auth.signInWithEmailAndPassword(pendingEmail, pendingPassword).await()
                        val u = r.user
                        // Sadece mail göndermek için giriş yaptık — hemen signOut
                        auth.signOut()
                        _currentUser.value = null
                        u
                    } else null

                if (user != null) {
                    user.sendEmailVerification().await()
                    android.util.Log.d("AuthVM", "resendVerificationEmail: BAŞARILI -> ${user.email}")
                    _verificationSent.value = true
                } else {
                    _error.value = "E-posta tekrar gönderilemedi, lütfen giriş yapın."
                }
            } catch (e: Exception) {
                android.util.Log.e("AuthVM", "resendVerificationEmail HATA: ${e.javaClass.simpleName} - ${e.message}", e)
                _error.value = e.message
            } finally {
                _loading.value = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        auth.removeAuthStateListener(authStateListener)
    }
}
