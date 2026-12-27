package com.heftreng.app.ui.screens.auth

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import coil.compose.AsyncImage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.res.painterResource
import com.heftreng.app.R
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.heftreng.app.ui.i18n.Strings
import com.heftreng.app.ui.theme.*
import com.heftreng.app.viewmodel.AuthViewModel
import com.heftreng.app.viewmodel.SettingsViewModel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    vm           : AuthViewModel     = hiltViewModel(),
    settingsVm   : SettingsViewModel = hiltViewModel(),
) {
    val context     = LocalContext.current
    val currentUser      by vm.currentUser.collectAsState()
    val verificationSent    by vm.verificationSent.collectAsState()
    val verificationPending by vm.verificationPending.collectAsState()
    val loading     by vm.loading.collectAsState()
    val error       by vm.error.collectAsState()
    val language    by settingsVm.language.collectAsState()
    val ku = language == "ku"

    var isRegister      by remember { mutableStateOf(false) }
    var email           by remember { mutableStateOf("") }
    var password        by remember { mutableStateOf("") }
    var displayName     by remember { mutableStateOf("") }
    var showPassword    by remember { mutableStateOf(false) }
    var showForgotDialog by remember { mutableStateOf(false) }
    var termsAccepted    by remember { mutableStateOf(false) }

    // ── Yerel sticky state — VM state true olunca yapışır, sadece "Geri Dön" ile sıfırlanır.
    // NavHost veya clearError() müdahalesinden korunur.
    var showVerifySent    by remember { mutableStateOf(false) }
    var showVerifyPending by remember { mutableStateOf(false) }

    LaunchedEffect(verificationSent)    {
        android.util.Log.d("AuthScreen", "verificationSent değişti: $verificationSent")
        if (verificationSent)    showVerifySent    = true
    }
    LaunchedEffect(verificationPending) {
        android.util.Log.d("AuthScreen", "verificationPending değişti: $verificationPending")
        if (verificationPending) showVerifyPending = true
    }

    // Kullanıcı oturumu varsa ve email doğrulandıysa ana sayfaya geç.
    // Doğrulanmamışsa doğrulama ekranı göster — onAuthSuccess çağrılmaz.
    LaunchedEffect(currentUser) {
        android.util.Log.d("AuthScreen", "currentUser değişti: uid=${currentUser?.uid}, email=${currentUser?.email}, isEmailVerified=${currentUser?.isEmailVerified}, showVerifySent=$showVerifySent, showVerifyPending=$showVerifyPending")
        val user = currentUser ?: return@LaunchedEffect
        // Kayıt akışı devam ediyorsa (verificationSent zaten true) — içeri alma
        if (showVerifySent || showVerifyPending) return@LaunchedEffect
        val isGoogle = user.providerData.any { it.providerId == "google.com" }
        if (isGoogle || user.isEmailVerified) {
            android.util.Log.d("AuthScreen", "onAuthSuccess çağrılıyor (isGoogle=$isGoogle, isEmailVerified=${user.isEmailVerified})")
            onAuthSuccess()
        } else {
            // E-posta ile giriş yaptı ama henüz doğrulanmamış
            android.util.Log.d("AuthScreen", "showVerifyPending=true set ediliyor, triggerVerificationPending çağrılıyor")
            showVerifyPending = true
            vm.triggerVerificationPending()
        }
    }

    val googleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                account.idToken?.let { vm.signInWithGoogle(it) }
            } catch (_: ApiException) {}
        }
    }

    // ── Giriş sonrası: doğrulanmamış hesap ekranı ─────────────────────────
    if (showVerifyPending) {
        var notYetError by remember { mutableStateOf(false) }
        // ÇÖZÜLDÜ (Play Console edge-to-edge uyarısı): systemBarsPadding() eklendi.
        Box(Modifier.fillMaxSize().background(Background).systemBarsPadding(), contentAlignment = Alignment.Center) {
            Column(
                modifier            = Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("📧", fontSize = 56.sp)
                Text(
                    if (ku) "E-posta Verifikasyonê" else "Email Doğrulama Gerekli",
                    color      = OnBackground,
                    fontWeight = FontWeight.Bold,
                    fontSize   = 22.sp,
                )
                Text(
                    if (ku)
                        "Hesabê te hêj nehatiye verîfîkekirin. Ji kerema xwe e-nameyê xwe kontrol bike û li ser lînkê bikirtîne."
                    else
                        "Hesabınız henüz doğrulanmamış. Email adresinize gönderilen linke tıklayın.",
                    color     = Muted,
                    fontSize  = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    lineHeight = 22.sp,
                )
                Surface(
                    shape    = RoundedCornerShape(10.dp),
                    color    = Amber.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("📁", fontSize = 20.sp)
                        Text(
                            if (ku) "Ger name hat, qutiya spamê jî kontrol bike."
                            else    "E-posta gelmedi mi? Spam / Önemsiz klasörünüzü de kontrol edin.",
                            color = Amber, fontSize = 12.sp, lineHeight = 18.sp,
                        )
                    }
                }
                if (notYetError) {
                    Text(
                        if (ku) "Hêj nehatiye verîfîkekirin. Ji kerema xwe li ser lînkê bikirtîne."
                        else    "Henüz doğrulanmamış. Lütfen email'inizdeki linke tıklayın.",
                        color     = Color(0xFFEF4444),
                        fontSize  = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Button(
                    onClick = {
                        notYetError = false
                        vm.reloadAndCheckVerification(
                            onVerified = {
                                showVerifyPending = false
                                vm.clearVerificationPending()
                                onAuthSuccess()
                            },
                            onNotYet = { notYetError = true },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors   = ButtonDefaults.buttonColors(containerColor = Amber),
                ) {
                    if (loading)
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else
                        Text(
                            if (ku) "✅ E-posta Verifîke Kir" else "✅ Email'i Doğruladım",
                            color = Color.White, fontWeight = FontWeight.Bold,
                        )
                }
                OutlinedButton(
                    onClick  = { vm.resendVerificationEmail() },
                    modifier = Modifier.fillMaxWidth(),
                    border   = androidx.compose.foundation.BorderStroke(1.dp, Amber.copy(alpha = 0.5f)),
                ) { Text(if (ku) "Dîsa Bişîne" else "Tekrar Gönder", color = Amber) }
                TextButton(onClick = { showVerifyPending = false; vm.clearVerificationPending(); vm.clearError(); vm.signOut() }) {
                    Text(if (ku) "Vegere" else "Geri Dön / Çıkış", color = Muted)
                }
            }
        }
        return
    }

    // ── Kayıt sonrası: doğrulama maili gönderildi ekranı ─────────────────
    if (showVerifySent) {
        var notYetError by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Background).systemBarsPadding(), contentAlignment = Alignment.Center) {
            Column(
                modifier            = Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("📧", fontSize = 56.sp)
                Text(com.heftreng.app.ui.i18n.Strings.emailVerifyTitle(com.heftreng.app.ui.i18n.AppLanguage.code), color = OnBackground,
                    fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text(
                    "Email adresinize bir doğrulama linki gönderdik. Lütfen gelen kutunuzu kontrol edin ve linke tıklayın.",
                    color = Muted, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    lineHeight = 22.sp,
                )
                // Spam uyarısı
                Surface(
                    shape  = RoundedCornerShape(10.dp),
                    color  = Amber.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("📁", fontSize = 20.sp)
                        Text(
                            if (ku)
                                "Ger name hat, qutiya spamê jî kontrol bike."
                            else
                                "E-posta gelmedi mi? Spam / Önemsiz klasörünüzü de kontrol edin.",
                            color    = Amber,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
                if (notYetError) {
                    Text(com.heftreng.app.ui.i18n.Strings.emailNotVerified(com.heftreng.app.ui.i18n.AppLanguage.code),
                        color = Color(0xFFEF4444), fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Button(
                    onClick = {
                        notYetError = false
                        vm.reloadAndCheckVerification(
                            onVerified = {
                                showVerifySent = false
                                vm.clearVerificationSent()
                                onAuthSuccess()
                            },
                            onNotYet   = { notYetError = true },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors   = ButtonDefaults.buttonColors(containerColor = Amber),
                ) {
                    if (loading)
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else
                        Text(com.heftreng.app.ui.i18n.Strings.emailVerifiedBtn(com.heftreng.app.ui.i18n.AppLanguage.code), color = Color.White, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick  = { vm.resendVerificationEmail() },
                    modifier = Modifier.fillMaxWidth(),
                    border   = androidx.compose.foundation.BorderStroke(1.dp, Amber.copy(alpha = 0.5f)),
                ) { Text(com.heftreng.app.ui.i18n.Strings.resend(com.heftreng.app.ui.i18n.AppLanguage.code), color = Amber) }
                TextButton(onClick = { showVerifySent = false; vm.clearVerificationSent(); vm.clearError(); vm.signOut() }) {
                    Text(com.heftreng.app.ui.i18n.Strings.goBack(com.heftreng.app.ui.i18n.AppLanguage.code), color = Muted)
                }
            }
        }
        return
    }

    // ÇÖZÜLDÜ (Play Console: "Uçtan uca ekran tüm kullanıcılara gösterilmeyebilir"):
    // targetSdk 35 ile Android 15+'ta edge-to-edge varsayılan. Bu ekran daha
    // önce sistem çubuğu padding'i olmadan tam ekrana yayılıyordu — logo ve
    // üst içerik durum çubuğunun (saat/batarya/sinyal) arkasında kalabiliyordu.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .imePadding()
            .systemBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // ÖNCEKİ HATA: bu Column kaydırılamıyordu — klavye açılınca (özellikle
                // kayıt modunda, alan sayısı fazla olduğu için) email/şifre alanları
                // klavyenin altında kalıp tamamen erişilemez oluyordu. verticalScroll
                // eklenince klavye açıkken de kullanıcı aşağı kaydırıp alanlara ulaşabiliyor.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp)
                .padding(top = 20.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ── Logo — gerçek uygulama ikonu + marka adı ─────────────────
            val logoSize = if (isRegister) 72.dp else 96.dp
            Box(
                modifier = Modifier
                    .size(logoSize)
                    .shadow(
                        elevation = 16.dp,
                        shape     = RoundedCornerShape(if (isRegister) 18.dp else 24.dp),
                        clip      = false,
                        ambientColor = Color(0x336C8EFF),
                        spotColor    = Color(0x336C8EFF),
                    )
                    .clip(RoundedCornerShape(if (isRegister) 18.dp else 24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter            = painterResource(R.drawable.ic_app_logo),
                    contentDescription = "Heftreng",
                    modifier           = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(if (isRegister) 4.dp else 8.dp))
            // "Heft Reng" — Kurdî başlık
            Text(
                text          = "Heft Reng",
                fontSize      = if (isRegister) 28.sp else 34.sp,
                fontWeight    = FontWeight.Black,
                style         = androidx.compose.ui.text.TextStyle(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF6C8EFF), Color(0xFF38BDF8))
                    )
                ),
                letterSpacing = (-1).sp,
            )
            Text(
                text     = if (language == "ku") "Kurdî" else if (isRegister) Strings.register(language) else Strings.welcome(language),
                fontSize = 13.sp,
                color    = Muted,
                letterSpacing = 0.3.sp,
                fontWeight = FontWeight.Medium,
            )

            Spacer(Modifier.height(4.dp))

            // Dil seçimi — giriş ekranında da görünür
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("tr" to "Türkçe", "ku" to "Kurdî").forEach { (code, label) ->
                    val selected = language == code
                    OutlinedButton(
                        onClick  = { settingsVm.setLanguage(code) },
                        modifier = Modifier.weight(1f),
                        shape    = RoundedCornerShape(10.dp),
                        colors   = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (selected) Amber else Color.Transparent,
                            contentColor   = if (selected) Color.Black else Muted,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selected) Amber else Divider,
                        ),
                    ) { Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            // ── Google ile Giriş — Önerilen Yöntem ───────────────────────────
            // Önerilen rozeti
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF22C55E).copy(alpha = 0.15f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("✓", color = Color(0xFF22C55E), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            Strings.googleRecommended(language),
                            color = Color(0xFF22C55E),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Google butonu — logo + metin
            Button(
                onClick = {
                    val client = vm.getGoogleSignInClient(context)
                    googleLauncher.launch(client.signInIntent)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape  = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor   = Color(0xFF1F1F1F),
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
            ) {
                Row(
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter            = painterResource(R.drawable.ic_google),
                        contentDescription = "Google",
                        modifier           = Modifier.size(22.dp),
                        tint               = Color.Unspecified,
                    )
                    Text(
                        Strings.continueWithGoogle(language),
                        fontWeight = FontWeight.SemiBold,
                        fontSize   = 15.sp,
                        color      = Color(0xFF1F1F1F),
                    )
                }
            }

            // E-posta ile devam etmek hakkında uyarı
            Surface(
                shape    = RoundedCornerShape(10.dp),
                color    = Amber.copy(alpha = 0.10f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("⚠️", fontSize = 16.sp)
                    Text(
                        Strings.googleWarning(language),
                        color      = Amber,
                        fontSize   = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            Row(
                modifier          = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Divider)
                Text(
                    "  ${Strings.orDivider(language)}  ",
                    color = Muted, fontSize = 12.sp,
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = Divider)
            }

            // Ad alanı (sadece kayıt modunda)
            AnimatedVisibility(visible = isRegister) {
                OutlinedTextField(
                    value         = displayName,
                    onValueChange = { displayName = it; if (error != null) vm.clearError() },
                    label         = { Text(Strings.yourName(language)) },
                    modifier      = Modifier.fillMaxWidth(),
                    shape         = RoundedCornerShape(12.dp),
                    colors        = heftrangTextFieldColors(),
                    singleLine    = true,
                )
            }

            OutlinedTextField(
                value           = email,
                onValueChange   = { email = it; if (error != null) vm.clearError() },
                label           = { Text("E-posta") },
                modifier        = Modifier.fillMaxWidth(),
                shape           = RoundedCornerShape(12.dp),
                colors          = heftrangTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine      = true,
            )

            OutlinedTextField(
                value         = password,
                onValueChange = { password = it; if (error != null) vm.clearError() },
                label         = { Text(Strings.password(language)) },
                modifier      = Modifier.fillMaxWidth(),
                shape         = RoundedCornerShape(12.dp),
                colors        = heftrangTextFieldColors(),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon  = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                            tint = Muted,
                        )
                    }
                },
                singleLine = true,
            )

            // Şifremi unuttum
            if (!isRegister) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    TextButton(
                        onClick        = { showForgotDialog = true },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(
                            Strings.forgotPass(language),
                            color = Amber, fontSize = 12.sp,
                        )
                    }
                }
            }

            error?.let { errCode ->
                if (errCode == "EMAIL_NOT_VERIFIED") {
                    Surface(
                        shape  = RoundedCornerShape(12.dp),
                        color  = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                Strings.emailNotVerifiedTitle(language),
                                color      = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                                fontSize   = 13.sp,
                            )
                            Text(
                                Strings.emailNotVerifiedBody(language),
                                color      = MaterialTheme.colorScheme.error,
                                fontSize   = 12.sp,
                                lineHeight = 17.sp,
                            )
                            HorizontalDivider(
                                color     = MaterialTheme.colorScheme.error.copy(alpha = 0.20f),
                                thickness = 0.5.dp,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    painter            = painterResource(R.drawable.ic_google),
                                    contentDescription = null,
                                    modifier           = Modifier.size(14.dp),
                                    tint               = Color.Unspecified,
                                )
                                Text(
                                    Strings.emailNotVerifiedGoogle(language),
                                    color      = Muted,
                                    fontSize   = 11.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    }
                } else {
                    Text(errCode, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                // ÖNCEKİ HATA: Burada "LaunchedEffect(errCode) { vm.clearError() }" vardı —
                // hata mesajı ekrana DÜŞER DÜŞMEZ (aynı anda) otomatik olarak siliniyordu.
                // Kullanıcı "e-posta zaten kayıtlı", "şifre çok kısa", oran-sınırı mesajı gibi
                // ÇOK ÖNEMLİ hata mesajlarını okuyamadan kayboluyordu — kayıt/giriş sırasında
                // "hiçbir şey olmuyor" gibi görünüyordu. Artık hata, kullanıcı alanlardan
                // birini düzenlemeye (yeniden yazmaya) başlayana kadar ekranda kalıyor.
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        brush = if (!loading && (!isRegister || termsAccepted))
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))
                            )
                        else
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(Color(0xFF4B4B6B), Color(0xFF4B4B6B))
                            )
                    )
                    .clickable(enabled = !loading && (!isRegister || termsAccepted)) {
                        android.util.Log.d("AuthScreen", "Buton tıklandı: isRegister=$isRegister, email=$email")
                        if (isRegister) vm.registerWithEmail(email, password, displayName)
                        else vm.signInWithEmail(email, password)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier    = Modifier.size(22.dp),
                        color       = Color.White,
                        strokeWidth = 2.5.dp,
                    )
                } else {
                    Text(
                        if (isRegister) Strings.register(language) else Strings.login(language),
                        fontWeight = FontWeight.Bold,
                        fontSize   = 15.sp,
                        color      = Color.White,
                        letterSpacing = 0.3.sp,
                    )
                }
            }

            // ── Kullanım Koşulları & Gizlilik Politikası ─────────────────────────
            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
            val termsUrl   = "https://heftreng.onrender.com/terms"
            val privacyUrl = "https://heftreng.onrender.com/privacy"

            // Kayıt modunda: onay checkbox'ı (zorunlu)
            // Giriş modunda: bilgilendirici metin (pasif)
            if (isRegister) {
                Row(
                    modifier          = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked         = termsAccepted,
                        onCheckedChange = { termsAccepted = it },
                        colors          = CheckboxDefaults.colors(
                            checkedColor        = Primary,
                            uncheckedColor      = Muted,
                            checkmarkColor      = androidx.compose.ui.graphics.Color.White,
                        ),
                        modifier = Modifier.size(20.dp),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow {
                        Text(
                            if (ku) "Ez " else "Okudum, ",
                            color = Muted, fontSize = 11.sp,
                        )
                        Text(
                            if (ku) "Mercên Bikaranînê" else "Kullanım Koşullarını",
                            color    = Primary,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { uriHandler.openUri(termsUrl) },
                        )
                        Text(if (ku) " û " else " ve ", color = Muted, fontSize = 11.sp)
                        Text(
                            if (ku) "Siyaseta Nepeniyê" else "Gizlilik Politikasını",
                            color    = Primary,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { uriHandler.openUri(privacyUrl) },
                        )
                        Text(
                            if (ku) " xwendim û qebûl dikim." else " kabul ediyorum.",
                            color = Muted, fontSize = 11.sp,
                        )
                    }
                }
            } else {
                // Giriş modunda bilgilendirici metin
                @OptIn(ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(if (ku) "Bi têketinê " else "Giriş yaparak ", color = Muted, fontSize = 11.sp)
                    Text(
                        if (ku) "Mercên Bikaranînê" else "Kullanım Koşullarını",
                        color    = Primary, fontSize = 11.sp,
                        modifier = Modifier.clickable { uriHandler.openUri(termsUrl) },
                    )
                    Text(if (ku) " û " else " ve ", color = Muted, fontSize = 11.sp)
                    Text(
                        if (ku) "Siyaseta Nepeniyê" else "Gizlilik Politikasını",
                        color    = Primary, fontSize = 11.sp,
                        modifier = Modifier.clickable { uriHandler.openUri(privacyUrl) },
                    )
                    Text(
                        if (ku) " qebûl dikî." else " kabul etmiş olursunuz.",
                        color = Muted, fontSize = 11.sp,
                    )
                }
            }

            TextButton(onClick = { isRegister = !isRegister; termsAccepted = false }) {
                Text(
                    if (isRegister)
                        Strings.hasAccount(language)
                    else
                        Strings.noAccount(language),
                    color    = Amber,
                    fontSize = 13.sp,
                )
            }
        }
    }

    if (showForgotDialog) {
        ForgotPasswordDialog(
            prefillEmail = email,
            onDismiss    = { showForgotDialog = false },
            vm           = vm,
            ku           = ku,
            language     = language,
        )
    }
}

@Composable
private fun ForgotPasswordDialog(
    prefillEmail: String,
    onDismiss   : () -> Unit,
    vm          : AuthViewModel,
    ku          : Boolean = false,
    language    : String  = "tr",
) {
    var resetEmail by remember { mutableStateOf(prefillEmail) }
    var error      by remember { mutableStateOf<String?>(null) }
    var loading    by remember { mutableStateOf(false) }
    var success    by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        containerColor   = HeftSurface,
        title = {
            Text(
                Strings.forgotPass(language),
                color      = OnBackground,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (success) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("✅", fontSize = 32.sp)
                    Text(
                        Strings.resetLinkSent(language),
                        color    = OnBackground,
                        fontSize = 14.sp,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        Strings.resetLinkDesc(language),
                        color    = Muted,
                        fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value         = resetEmail,
                        onValueChange = { resetEmail = it; error = null },
                        label         = { Text("E-posta") },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor      = Amber,
                            unfocusedBorderColor    = Divider,
                            focusedTextColor        = OnBackground,
                            unfocusedTextColor      = OnBackground,
                            unfocusedContainerColor = SurfaceVar,
                            focusedContainerColor   = SurfaceVar,
                            focusedLabelColor       = Amber,
                            unfocusedLabelColor     = Muted,
                            cursorColor             = Amber,
                        ),
                    )
                    if (error != null) {
                        Text(error!!, color = Error, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (!success) {
                TextButton(
                    onClick = {
                        loading = true
                        vm.sendPasswordReset(
                            email     = resetEmail,
                            onSuccess = { loading = false; success = true },
                            onError   = { msg -> loading = false; error = msg },
                        )
                    },
                    enabled = !loading,
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Amber, strokeWidth = 2.dp)
                    } else {
                        Text(Strings.send(language), color = Amber, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(Strings.confirm(language), color = Amber, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (!success) {
                TextButton(onClick = { if (!loading) onDismiss() }) {
                    Text(Strings.cancel(language), color = Muted)
                }
            }
        },
    )
}

@Composable
fun heftrangTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor      = Amber,
    unfocusedBorderColor    = Divider,
    focusedLabelColor       = Amber,
    unfocusedLabelColor     = Muted,
    cursorColor             = Amber,
    focusedTextColor        = OnBackground,
    unfocusedTextColor      = OnBackground,
    unfocusedContainerColor = HeftSurface,
    focusedContainerColor   = HeftSurface,
)
