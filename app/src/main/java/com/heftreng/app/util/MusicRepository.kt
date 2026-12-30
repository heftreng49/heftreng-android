package com.heftreng.app.util

import android.util.Log
import com.heftreng.app.data.model.Post
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/**
 * Gönderiye eklenen 30 saniyelik müzik önizlemesi.
 *
 * Firestore'a düz alanlar olarak yazılır (musicProvider, musicTrackId, ...) —
 * projedeki link* alanlarıyla aynı desen. previewUrl bazı sağlayıcılarda
 * (Deezer) süreli imzalı olduğu için asıl kimlik provider + trackId'dir;
 * oynatma hata verirse MusicRepository.refreshPreviewUrl ile yenilenir.
 */
data class MusicTrack(
    val provider   : String = "",   // "itunes" | "deezer"
    val trackId    : String = "",
    val title      : String = "",
    val artist     : String = "",
    val coverUrl   : String = "",
    val previewUrl : String = "",
    // Kırpma: 30 sn'lik önizleme içinden seçilen kısım. durationMs = 0 → başlangıçtan sona kadar.
    val startMs    : Int    = 0,
    val durationMs : Int    = 0,
    // Parçanın toplam uzunluğu (kırpma arayüzü için; Firestore'a yazılmaz).
    // Önizlemelerde 30 sn, Audius'ta tam şarkı süresi.
    val totalMs    : Int    = MusicRepository.PREVIEW_MS,
) {
    /** Oynatıcıda "aynı parça" kimliği. */
    val key: String get() = "$provider:$trackId"

    /** Seçilen kısmın uzunluğu (ms). */
    val playLengthMs: Int get() =
        if (durationMs > 0) durationMs
        else minOf(totalMs, MusicRepository.PREVIEW_MS).coerceAtLeast(MusicRepository.MIN_CLIP_MS) - startMs

    /** Tam şarkı sağlayıcısı mı (Audius)? Aksi halde 30 sn önizleme. */
    val isFull: Boolean get() =
        provider == MusicRepository.PROVIDER_AUDIUS || provider == MusicRepository.PROVIDER_SOUND
}

/** Feed gönderisinden güvenli MusicTrack üretir; müzik yoksa/geçersizse null. */
fun Post.musicTrack(): MusicTrack? {
    if (musicTrackId.isBlank() || musicTitle.isBlank()) return null
    return MusicRepository.sanitize(
        MusicTrack(
            provider   = musicProvider,
            trackId    = musicTrackId,
            title      = musicTitle,
            artist     = musicArtist,
            coverUrl   = musicCover,
            previewUrl = musicPreviewUrl,
            startMs    = musicStartMs,
            durationMs = musicDurMs,
            // Tam şarkı toplamı Firestore'da tutulmaz; kırpma sınırı bozulmasın diye türet
            totalMs    = maxOf(MusicRepository.PREVIEW_MS, musicStartMs + maxOf(musicDurMs, MusicRepository.MAX_CLIP_MS)),
        )
    )
}

object MusicRepository {

    private const val TAG = "MusicRepo"

    const val PROVIDER_ITUNES = "itunes"
    const val PROVIDER_DEEZER = "deezer"
    /** Tam uzunlukta şarkı yayını (bağımsız sanatçılar). */
    const val PROVIDER_AUDIUS = "audius"
    /** Kullanıcıların yüklediği ses kütüphanesi (Firestore sounds + Firebase Storage). */
    const val PROVIDER_SOUND  = "sound"
    /** Gönderiye eklenecek klip en çok bu kadar olabilir. */
    const val MAX_CLIP_MS = 30_000
    private const val AUDIUS_APP = "HeftReng"
    private val AUDIUS_ID_REGEX = Regex("[A-Za-z0-9]{1,20}")

    fun audiusStreamUrl(id: String) =
        "https://api.audius.co/v1/tracks/$id/stream?app_name=$AUDIUS_APP"

    /** Sağlayıcıların verdiği önizleme klibi ~30 sn'dir. */
    const val PREVIEW_MS  = 30_000
    /** Kırpılan kısım en az bu kadar olmalı. */
    const val MIN_CLIP_MS = 5_000

    private val ID_REGEX = Regex("\\d{1,20}")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    // Firestore'daki URL istemci tarafından yazıldığı için rastgele bir sunucuya
    // (IP sızıntısı / istenmeyen içerik) yönlenmesin diye yalnızca bu sağlayıcıların
    // CDN alan adlarına izin verilir.
    private val TRUSTED_HOST_SUFFIXES = listOf(".mzstatic.com", ".apple.com", ".dzcdn.net", ".deezer.com", ".audius.co")

    fun isTrustedUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val u = URI(url)
            val host = u.host?.lowercase() ?: return false
            u.scheme?.equals("https", ignoreCase = true) == true &&
                (host == "firebasestorage.googleapis.com" || host.endsWith(".firebasestorage.app") ||
                    (SoundConfig.isConfigured && host == SoundConfig.publicHost) ||
                    TRUSTED_HOST_SUFFIXES.any { host.endsWith(it) })
        } catch (_: Exception) {
            false
        }
    }

    /** Alanları doğrular/kırpar; güvensiz URL'leri boşaltır. Geçersiz parçada null. */
    fun sanitize(t: MusicTrack): MusicTrack? {
        val audius = t.provider == PROVIDER_AUDIUS
        val sound  = t.provider == PROVIDER_SOUND
        val full   = audius || sound
        if (!full && t.provider != PROVIDER_ITUNES && t.provider != PROVIDER_DEEZER) return null
        if (!(if (full) AUDIUS_ID_REGEX else ID_REGEX).matches(t.trackId)) return null
        val title = t.title.trim().take(120)
        if (title.isBlank()) return null
        val start: Int
        val dur: Int
        val total: Int
        if (full) {
            // Tam şarkı: klip her zaman 5–30 sn, şarkının herhangi bir yerinde olabilir
            total = t.totalMs.coerceIn(MIN_CLIP_MS, 6 * 60 * 60 * 1000)
            start = t.startMs.coerceIn(0, (total - MIN_CLIP_MS).coerceAtLeast(0))
            val d = if (t.durationMs <= 0) MAX_CLIP_MS else t.durationMs
            dur   = d.coerceIn(MIN_CLIP_MS, MAX_CLIP_MS)
        } else {
            total = PREVIEW_MS
            // Kırpma değerleri istemciden geldiği için güvenli aralığa çek
            start = t.startMs.coerceIn(0, PREVIEW_MS - MIN_CLIP_MS)
            dur   = if (t.durationMs <= 0) 0 else t.durationMs.coerceIn(MIN_CLIP_MS, PREVIEW_MS - start)
        }
        return t.copy(
            startMs    = start,
            durationMs = dur,
            totalMs    = total,
            title      = title,
            artist     = t.artist.trim().take(120),
            coverUrl   = t.coverUrl.takeIf {
                when {
                    sound  -> false
                    audius -> it.startsWith("https://") && it.length < 400
                    else   -> isTrustedUrl(it)
                }
            } ?: "",
            // Audius akış adresi deterministik: kayıtlı değere güvenmeyip yeniden üret
            previewUrl = if (audius) audiusStreamUrl(t.trackId)
                         else t.previewUrl.takeIf { isTrustedUrl(it) } ?: "",
        )
    }

    // ── Arama ─────────────────────────────────────────────────────────────────

    /**
     * iTunes ve Deezer'da paralel arar, sonuçları dönüşümlü birleştirir ve
     * aynı şarkı+sanatçıyı tekilleştirir. İki sağlayıcı da başarısız olursa
     * IOException fırlatır (arayüz "bağlantı hatası" gösterebilsin diye).
     */
    suspend fun search(query: String): List<MusicTrack> {
        val q = query.trim()
        if (q.length < 2) return emptyList()

        return coroutineScope {
            val itunes = async { safe { searchItunes(q) } }
            val deezer = async { safe { searchDeezer(q) } }
            val audius = async { safe { searchAudius(q) } }
            val own    = async {
                try {
                    SoundRepository.search(q).map { it.toTrack() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "sound search failed: ${e.message}")
                    null
                }
            }
            val a = itunes.await()
            val b = deezer.await()
            val c = audius.await()
            val u = own.await()
            if (a == null && b == null && c == null && u == null) throw IOException("music search failed")

            val first  = a.orEmpty()
            val second = b.orEmpty()
            val third  = c.orEmpty()
            val mine   = u.orEmpty()
            val out  = ArrayList<MusicTrack>()
            val seen = HashSet<String>()
            for (i in 0 until maxOf(first.size, second.size, third.size, mine.size)) {
                for (t in listOfNotNull(mine.getOrNull(i), first.getOrNull(i), second.getOrNull(i), third.getOrNull(i))) {
                    val sig = normalize(t.title) + "|" + normalize(t.artist)
                    if (seen.add(sig)) out.add(t)
                }
            }
            out.take(50)
        }
    }

    private fun normalize(s: String): String = s.lowercase().replace(NON_ALNUM, "")

    private suspend fun safe(block: () -> List<MusicTrack>): List<MusicTrack>? =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "search provider failed: ${e.message}")
                null
            }
        }

    private fun searchItunes(q: String): List<MusicTrack> {
        val url = "https://itunes.apple.com/search?term=${enc(q)}&media=music&entity=song&limit=20&country=TR"
        val arr = JSONObject(httpGet(url)).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<MusicTrack>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("trackId", 0L)
            val preview = o.optString("previewUrl")
            if (id == 0L || preview.isBlank()) continue
            val track = MusicTrack(
                provider   = PROVIDER_ITUNES,
                trackId    = id.toString(),
                title      = o.optString("trackName"),
                artist     = o.optString("artistName"),
                coverUrl   = o.optString("artworkUrl100").replace("100x100bb", "300x300bb"),
                previewUrl = preview,
            )
            sanitize(track)?.takeIf { it.previewUrl.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    private fun searchDeezer(q: String): List<MusicTrack> {
        val url = "https://api.deezer.com/search?q=${enc(q)}&limit=20"
        val arr = JSONObject(httpGet(url)).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<MusicTrack>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (!o.optBoolean("readable", true)) continue
            val id = o.optLong("id", 0L)
            val preview = o.optString("preview")
            if (id == 0L || preview.isBlank()) continue
            val track = MusicTrack(
                provider   = PROVIDER_DEEZER,
                trackId    = id.toString(),
                title      = o.optString("title_short").ifBlank { o.optString("title") },
                artist     = o.optJSONObject("artist")?.optString("name").orEmpty(),
                coverUrl   = o.optJSONObject("album")?.optString("cover_medium").orEmpty(),
                previewUrl = preview,
            )
            sanitize(track)?.takeIf { it.previewUrl.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    private fun searchAudius(q: String): List<MusicTrack> {
        val url = "https://api.audius.co/v1/tracks/search?query=${enc(q)}&limit=15&app_name=$AUDIUS_APP"
        val arr = JSONObject(httpGet(url)).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<MusicTrack>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank() || o.optBoolean("is_streamable", true).not()) continue
            val secs = o.optInt("duration", 0)
            if (secs < MIN_CLIP_MS / 1000) continue
            val art = o.optJSONObject("artwork")
            val cover = art?.optString("480x480").orEmpty()
                .ifBlank { art?.optString("150x150").orEmpty() }
            val track = MusicTrack(
                provider = PROVIDER_AUDIUS,
                trackId  = id,
                title    = o.optString("title"),
                artist   = o.optJSONObject("user")?.optString("name").orEmpty(),
                coverUrl = cover,
                totalMs  = secs * 1000,
            )
            sanitize(track)?.let { out.add(it) }
        }
        return out
    }

    // ── Önizleme URL'ini yenile ───────────────────────────────────────────────

    /**
     * Kayıtlı previewUrl süresi dolduysa / kapandıysa sağlayıcıdan güncel linki ister.
     * Bulunamazsa (şarkı kataloğdan kalktıysa) null döner.
     */
    suspend fun refreshPreviewUrl(track: MusicTrack): String? = withContext(Dispatchers.IO) {
        try {
            val fresh: String? = when (track.provider) {
                PROVIDER_ITUNES -> JSONObject(
                    httpGet("https://itunes.apple.com/lookup?id=${track.trackId}&country=TR")
                ).optJSONArray("results")?.optJSONObject(0)?.optString("previewUrl")

                PROVIDER_DEEZER -> JSONObject(
                    httpGet("https://api.deezer.com/track/${track.trackId}")
                ).optString("preview")

                PROVIDER_AUDIUS -> audiusStreamUrl(track.trackId)
                PROVIDER_SOUND  -> SoundRepository.fetchUrl(track.trackId)

                else -> null
            }
            fresh?.takeIf { isTrustedUrl(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "refreshPreviewUrl failed: ${e.message}")
            null
        }
    }

    // ── HTTP ──────────────────────────────────────────────────────────────────

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 6000
            conn.readTimeout    = 8000
            conn.requestMethod  = "GET"
            conn.setRequestProperty("User-Agent", "HeftReng/1.0 (Android)")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
