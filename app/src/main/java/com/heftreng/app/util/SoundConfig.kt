package com.heftreng.app.util

/**
 * Cloudflare R2 ayarları. Worker'ı yayınlayınca iki adresi buraya yaz.
 *
 *  WORKER_URL  : yükleme/silme için Worker adresi, ör. "https://heftreng-sounds.hesabin.workers.dev"
 *  PUBLIC_BASE : dosyaların indirileceği adres. Worker kendisi sunduğu için WORKER_URL ile aynıdır
 *                (r2.dev bazı ağlarda açılmıyor), ör. "https://pub-xxxxxxxx.r2.dev" ya da kendi alan adın
 *                (sonunda / olmasın)
 */
object SoundConfig {
    const val WORKER_URL  = "https://heftreng-sounds.heftreng.workers.dev"
    const val PUBLIC_BASE = "https://heftreng-sounds.heftreng.workers.dev"

    val isConfigured: Boolean get() = !WORKER_URL.contains("BURAYA") && !PUBLIC_BASE.contains("BURAYA")

    val publicHost: String? by lazy {
        try { java.net.URI(PUBLIC_BASE).host?.lowercase() } catch (_: Exception) { null }
    }
}
