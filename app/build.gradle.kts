import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.heftreng.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.heftreng.app"
        minSdk = 26
        targetSdk = 36
        // GitHub Actions'ta GITHUB_RUN_NUMBER her push'ta otomatik artar
        // Lokalde 1 olur, CI'da her build'de 1 artar — artık elle değiştirmene gerek yok
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0.${versionCode}"

        // Supabase credentials — GitHub Secrets'tan (CI) veya local.properties'den (lokal) okunur
        // Lokal geliştirme için local.properties dosyasına ekle (git'e gitmez):
        //   SUPABASE_URL=https://xxxxx.supabase.co
        //   SUPABASE_ANON_KEY=eyJxxx...
        val localProps = Properties()
        val localPropsFile = rootProject.file("local.properties")
        if (localPropsFile.exists()) localProps.load(localPropsFile.inputStream())

        val supabaseUrl      = System.getenv("SUPABASE_URL")        ?: localProps.getProperty("SUPABASE_URL",        "")
        val supabaseAnonKey  = System.getenv("SUPABASE_ANON_KEY")   ?: localProps.getProperty("SUPABASE_ANON_KEY",   "")
        val elevenLabsApiKey = System.getenv("ELEVENLABS_API_KEY")  ?: localProps.getProperty("ELEVENLABS_API_KEY",  "")

        buildConfigField("String", "SUPABASE_URL",        "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY",   "\"$supabaseAnonKey\"")
        buildConfigField("String", "ELEVENLABS_API_KEY",  "\"$elevenLabsApiKey\"")

        ndk {
            // arm64-v8a  → modern telefonların tamamı (2018+)
            // armeabi-v7a → eski/bütçe 32-bit ARM cihazlar
            // x86_64     → emülatör + bazı Intel tabletler
            // x86 (32-bit) kasıtlı çıkarıldı — 2024+ cihazlarda yok, AAB'yi şişirir
            abiFilters += setOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            // GitHub Actions veya yerel ortamdaki Keystore ayarları
            storeFile = file(System.getenv("KEYSTORE_PATH") ?: "keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("KEY_ALIAS") ?: ""
            keyPassword = System.getenv("KEY_PASSWORD") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                // ÖNCEDEN bu hiç tanımlı değildi — bu yüzden native-debug-symbols.zip
                // hiç üretilmiyordu, GitHub Actions'ta "heftreng-native-symbols" artifact'i
                // hiç oluşmuyordu, ve publish job'ı onu indirmeye çalışınca
                // "Artifact not found" hatası alıyorduk. FULL: hem Firebase/Supabase gibi
                // bağımlılıkların native kütüphaneleri hem de gelecekte native kod eklenirse
                // onun da sembolleri Play Console'da crash raporlarında okunabilir olur.
                debugSymbolLevel = "FULL"
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }

    // Native .so sembol dosyalarını AAB'a göm — Play Console uyarısını giderir
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    bundle {
        language { enableSplit = true }
        density { enableSplit = true }
        abi { enableSplit = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation("com.google.android.material:material:1.11.0")
    // Android Core & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    
    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation("androidx.compose.material:material:1.6.7")
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)

    // Hilt (Dependency Injection)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation("com.google.firebase:firebase-config-ktx")
    // Çökme raporları + kullanım analizi — veriye sadece Firebase Console'dan proje üyeleri erişir
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.analytics)
    // Şifreli SharedPreferences (hesap bilgisi güvenliği)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.functions)
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)
    implementation(libs.play.services.auth)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Networking & Images
    implementation(libs.coil.compose)

    // Media3 ExoPlayer — YouTube WebView embed yerine native oynatma
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation("com.google.android.play:review-ktx:2.0.1")
    implementation(libs.ktor.client.android)

    // Supabase
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.realtime)
    implementation(libs.ktor.client.okhttp)

    // --- TEMAYI KURTARAN KRİTİK EKLEME ---
    // Themes.xml'deki "Theme.Material3..." hatasını bu satır çözer.
    implementation(libs.google.material)

    // AdMob
    implementation(libs.admob)
    implementation(libs.ump)   // UMP — reklam izni (GDPR/CCPA)

    // Room — Offline cache (Öncelik 4: alıntılar)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // WorkManager — Günlük Kurdî ders hatırlatıcısı
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(libs.glance.appwidget)

    // Markdown render — CMS sayfaları (Kullanım Koşulları, Gizlilik, Hakkında)
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:linkify:4.6.2")
    implementation("androidx.browser:browser:1.8.0")
    implementation("com.pierfrancescosoffritti.androidyoutubeplayer:core:12.1.1")
}
