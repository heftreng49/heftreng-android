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
) {
    /** Oynatıcıda "aynı parça" kimliği. */
    val key: String get() = "$provider:$trackId"

    /** Seçilen kısmın uzunluğu (ms). */
    val playLengthMs: Int get() = if (durationMs > 0) durationMs else MusicRepository.PREVIEW_MS - startMs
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
        )
    )
}

object MusicRepository {

    private const val TAG = "MusicRepo"

    const val PROVIDER_ITUNES = "itunes"
    const val PROVIDER_DEEZER = "deezer"

    /** Sağlayıcıların verdiği önizleme klibi ~30 sn'dir. */
    const val PREVIEW_MS  = 30_000
    /** Kırpılan kısım en az bu kadar olmalı. */
    const val MIN_CLIP_MS = 5_000

    private val ID_REGEX = Regex("\\d{1,20}")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    // Firestore'daki URL istemci tarafından yazıldığı için rastgele bir sunucuya
    // (IP sızıntısı / istenmeyen içerik) yönlenmesin diye yalnızca bu sağlayıcıların
    // CDN alan adlarına izin verilir.
    private val TRUSTED_HOST_SUFFIXES = listOf(".mzstatic.com", ".apple.com", ".dzcdn.net", ".deezer.com")

    fun isTrustedUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val u = URI(url)
            val host = u.host?.lowercase() ?: return false
            u.scheme?.equals("https", ignoreCase = true) == true &&
                TRUSTED_HOST_SUFFIXES.any { host.endsWith(it) }
        } catch (_: Exception) {
            false
        }
    }

    /** Alanları doğrular/kırpar; güvensiz URL'leri boşaltır. Geçersiz parçada null. */
    fun sanitize(t: MusicTrack): MusicTrack? {
        if (t.provider != PROVIDER_ITUNES && t.provider != PROVIDER_DEEZER) return null
        if (!ID_REGEX.matches(t.trackId)) return null
        val title = t.title.trim().take(120)
        if (title.isBlank()) return null
        // Kırpma değerleri istemciden geldiği için güvenli aralığa çek
        val start = t.startMs.coerceIn(0, PREVIEW_MS - MIN_CLIP_MS)
        val dur   = if (t.durationMs <= 0) 0 else t.durationMs.coerceIn(MIN_CLIP_MS, PREVIEW_MS - start)
        return t.copy(
            startMs    = start,
            durationMs = dur,
            title      = title,
            artist     = t.artist.trim().take(120),
            coverUrl   = t.coverUrl.takeIf { isTrustedUrl(it) } ?: "",
            previewUrl = t.previewUrl.takeIf { isTrustedUrl(it) } ?: "",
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
            val a = itunes.await()
            val b = deezer.await()
            if (a == null && b == null) throw IOException("music search failed")

            val first  = a.orEmpty()
            val second = b.orEmpty()
            val out  = ArrayList<MusicTrack>()
            val seen = HashSet<String>()
            for (i in 0 until maxOf(first.size, second.size)) {
                for (t in listOfNotNull(first.getOrNull(i), second.getOrNull(i))) {
                    val sig = normalize(t.title) + "|" + normalize(t.artist)
                    if (seen.add(sig)) out.add(t)
                }
            }
            out.take(40)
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
