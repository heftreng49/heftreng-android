package com.heftreng.app.util

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Kullanıcıların yüklediği sesler (Instagram "ses seç" mantığı).
 *
 *  Firestore  sounds/{id}            : uid, authorName, title, titleLower, url, durationMs, sizeBytes, usageCount, createdAt
 *  Firestore  soundSaves/{uid_id}    : uid, soundId, createdAt
 *  Cloudflare R2  sounds/{uid}/{id}.m4a : kesilmiş+sıkıştırılmış ses (en fazla 5 MB), Worker üzerinden yüklenir
 */
data class Sound(
    val id         : String,
    val uid        : String,
    val authorName : String,
    val title      : String,
    val url        : String,
    val durationMs : Int,
    val usageCount : Long,
) {
    fun toTrack() = MusicTrack(
        provider   = MusicRepository.PROVIDER_SOUND,
        trackId    = id,
        title      = title,
        artist     = authorName,
        previewUrl = url,
        totalMs    = durationMs,
    )
}

object SoundRepository {

    private const val TAG = "SoundRepo"
    /** Seçilebilecek kaynak dosya (cihazda kesilip sıkıştırılacağı için geniş). */
    const val MAX_SOURCE_BYTES    = 150L * 1024 * 1024
    const val MAX_SOURCE_DURATION = 90 * 60 * 1000
    /** Yüklenen klip: 5–90 sn, AAC 96 kbps ≈ 1,1 MB. */
    const val MIN_DURATION  = MusicRepository.MIN_CLIP_MS
    const val MAX_DURATION  = 90_000
    const val MAX_BYTES     = 5L * 1024 * 1024

    private val db      get() = FirebaseFirestore.getInstance()
    private val scope   = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun com.google.firebase.firestore.DocumentSnapshot.toSound(): Sound? {
        val url = getString("url").orEmpty()
        if (!MusicRepository.isTrustedUrl(url)) return null
        val title = getString("title").orEmpty().ifBlank { return null }
        return Sound(
            id         = id,
            uid        = getString("uid").orEmpty(),
            authorName = getString("authorName").orEmpty(),
            title      = title,
            url        = url,
            durationMs = (getLong("durationMs") ?: 0L).toInt(),
            usageCount = getLong("usageCount") ?: 0L,
        )
    }

    // ── Listeler ──────────────────────────────────────────────────────────────

    suspend fun popular(): List<Sound> = query {
        db.collection("sounds").orderBy("usageCount", Query.Direction.DESCENDING).limit(40).get().await()
            .documents.mapNotNull { it.toSound() }
    }

    suspend fun search(q: String): List<Sound> = query {
        val key = q.trim().lowercase().take(60)
        db.collection("sounds")
            .whereGreaterThanOrEqualTo("titleLower", key)
            .whereLessThanOrEqualTo("titleLower", key + "\uf8ff")
            .limit(40).get().await()
            .documents.mapNotNull { it.toSound() }
    }

    suspend fun mine(uid: String): List<Sound> = query {
        db.collection("sounds").whereEqualTo("uid", uid).limit(100).get().await()
            .documents.mapNotNull { it.toSound() }
    }

    private suspend fun <T> query(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    // ── Kaydet / kaldır (tüm sağlayıcılar: musicSaves) ───────────────────────

    private fun saveDocId(uid: String, t: MusicTrack) = "${uid}_${t.provider}_${t.trackId}"

    suspend fun setSaved(uid: String, track: MusicTrack, saved: Boolean) = withContext(Dispatchers.IO) {
        val ref = db.collection("musicSaves").document(saveDocId(uid, track))
        if (saved) {
            ref.set(
                mapOf(
                    "uid" to uid, "provider" to track.provider, "trackId" to track.trackId,
                    "title" to track.title.take(120), "artist" to track.artist.take(120),
                    "coverUrl" to track.coverUrl, "previewUrl" to track.previewUrl,
                    "totalMs" to track.totalMs, "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        } else {
            ref.delete().await()
        }
    }

    /** Kaydedilen parçaların anahtarları ("provider:trackId"). */
    suspend fun savedKeys(uid: String): Set<String> = query {
        db.collection("musicSaves").whereEqualTo("uid", uid).limit(300).get().await()
            .documents.mapNotNull {
                val p = it.getString("provider").orEmpty(); val id = it.getString("trackId").orEmpty()
                if (p.isNotBlank() && id.isNotBlank()) "$p:$id" else null
            }.toSet()
    }

    suspend fun savedTracks(uid: String): List<MusicTrack> = query {
        db.collection("musicSaves").whereEqualTo("uid", uid).limit(200).get().await()
            .documents.sortedByDescending { it.getTimestamp("createdAt")?.seconds ?: 0L }
            .mapNotNull { d ->
                MusicRepository.sanitize(
                    MusicTrack(
                        provider   = d.getString("provider").orEmpty(),
                        trackId    = d.getString("trackId").orEmpty(),
                        title      = d.getString("title").orEmpty(),
                        artist     = d.getString("artist").orEmpty(),
                        coverUrl   = d.getString("coverUrl").orEmpty(),
                        previewUrl = d.getString("previewUrl").orEmpty(),
                        totalMs    = (d.getLong("totalMs") ?: MusicRepository.PREVIEW_MS.toLong()).toInt(),
                    )
                )
            }
    }

    suspend fun get(id: String): Sound? = query {
        db.collection("sounds").document(id).get().await().takeIf { it.exists() }?.toSound()
    }

    // ── Kullanım sayacı ───────────────────────────────────────────────────────

    fun incrementUsage(soundId: String) {
        scope.launch {
            try {
                db.collection("sounds").document(soundId).update("usageCount", FieldValue.increment(1)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "incrementUsage failed: ${e.message}")
            }
        }
    }

    suspend fun fetchUrl(soundId: String): String? = withContext(Dispatchers.IO) {
        try {
            db.collection("sounds").document(soundId).get().await().toSound()?.url
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // ── Yükleme ───────────────────────────────────────────────────────────────

    class PickedAudio(val uri: Uri, val name: String, val sizeBytes: Long, val durationMs: Int)

    /** Seçilen dosyanın adı/boyutu/süresi. Okunamazsa null. */
    suspend fun inspect(context: Context, uri: Uri): PickedAudio? = withContext(Dispatchers.IO) {
        try {
            var name = "ses"; var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0) size = c.getLong(si)
                }
            }
            val mmr = MediaMetadataRetriever()
            val dur = try {
                mmr.setDataSource(context, uri)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
            PickedAudio(uri, name, size, dur)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "inspect failed: ${e.message}")
            null
        }
    }

    /** Kesilmiş + sıkıştırılmış m4a dosyasını R2'ye (Worker üzerinden) yükler ve sounds/{id} belgesini yazar. */
    suspend fun uploadClip(
        file       : java.io.File,
        durationMs : Int,
        title      : String,
        authorName : String,
        onProgress : (Float) -> Unit,
    ): Sound = withContext(Dispatchers.IO) {
        check(SoundConfig.isConfigured) { "R2 adresleri SoundConfig.kt içinde ayarlanmamış" }
        val user = FirebaseAuth.getInstance().currentUser ?: throw IllegalStateException("not signed in")
        val uid = user.uid
        require(file.length() in 1..MAX_BYTES) { "size" }
        require(durationMs in MIN_DURATION..MAX_DURATION) { "duration" }
        val cleanTitle = title.trim().take(100)
        require(cleanTitle.isNotBlank()) { "title" }

        val docRef = db.collection("sounds").document()
        val key    = "sounds/$uid/${docRef.id}.m4a"
        val token  = user.getIdToken(false).await().token ?: throw IllegalStateException("no token")

        val url = putToWorker(key, file, token, onProgress)
        if (!MusicRepository.isTrustedUrl(url)) throw java.io.IOException("untrusted url from worker: $url")

        docRef.set(
            mapOf(
                "uid"        to uid,
                "authorName" to authorName.trim().take(60),
                "title"      to cleanTitle,
                "titleLower" to cleanTitle.lowercase(),
                "url"        to url,
                "key"        to key,
                "durationMs" to durationMs,
                "sizeBytes"  to file.length(),
                "usageCount" to 0L,
                "createdAt"  to FieldValue.serverTimestamp(),
            )
        ).await()
        Sound(docRef.id, uid, authorName.trim(), cleanTitle, url, durationMs, 0L)
    }

    private fun putToWorker(key: String, file: java.io.File, token: String, onProgress: (Float) -> Unit): String {
        val conn = java.net.URL("${SoundConfig.WORKER_URL}/$key").openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod  = "PUT"
            conn.doOutput       = true
            conn.connectTimeout = 15_000
            conn.readTimeout    = 60_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "audio/mp4")
            conn.setFixedLengthStreamingMode(file.length())
            val total = file.length().toFloat()
            var sent = 0L
            conn.outputStream.use { out ->
                file.inputStream().use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress(sent / total)
                    }
                }
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw java.io.IOException("Worker HTTP $code: ${body.take(200)}")
            return org.json.JSONObject(body).getString("url")
        } finally {
            conn.disconnect()
        }
    }

    /** Kendi sesini sil (Firestore + R2). Gönderilerdeki kopya bozulmaz: oynatma hata verirse "oynatılamıyor" görünür. */
    suspend fun delete(sound: Sound) = withContext(Dispatchers.IO) {
        val snap = db.collection("sounds").document(sound.id).get().await()
        val key  = snap.getString("key").orEmpty()
        db.collection("sounds").document(sound.id).delete().await()
        if (key.startsWith("sounds/") && SoundConfig.isConfigured) {
            try {
                val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                val conn = java.net.URL("${SoundConfig.WORKER_URL}/$key").openConnection() as java.net.HttpURLConnection
                try {
                    conn.requestMethod = "DELETE"
                    conn.connectTimeout = 15_000; conn.readTimeout = 20_000
                    conn.setRequestProperty("Authorization", "Bearer $token")
                    conn.responseCode
                } finally { conn.disconnect() }
            } catch (e: Exception) {
                Log.w(TAG, "r2 delete failed: ${e.message}")
            }
        }
    }
}
