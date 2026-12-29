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
import com.google.firebase.storage.FirebaseStorage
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
 *  Storage    sounds/{uid}/{file}    : ses dosyası (en fazla 20 MB)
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
    const val MAX_BYTES    = 20L * 1024 * 1024
    const val MAX_DURATION = 10 * 60 * 1000          // 10 dk
    const val MIN_DURATION = MusicRepository.MIN_CLIP_MS

    private val db      get() = FirebaseFirestore.getInstance()
    private val storage get() = FirebaseStorage.getInstance()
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

    suspend fun saved(uid: String): List<Sound> = query {
        val ids = db.collection("soundSaves").whereEqualTo("uid", uid).limit(100).get().await()
            .documents.mapNotNull { it.getString("soundId") }
        // whereIn en çok 30 değer alır
        ids.chunked(30).flatMap { chunk ->
            db.collection("sounds").whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                .get().await().documents.mapNotNull { it.toSound() }
        }
    }

    suspend fun savedIds(uid: String): Set<String> = query {
        db.collection("soundSaves").whereEqualTo("uid", uid).limit(300).get().await()
            .documents.mapNotNull { it.getString("soundId") }.toSet()
    }

    private suspend fun <T> query(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    // ── Kaydet / kaldır ───────────────────────────────────────────────────────

    suspend fun setSaved(uid: String, soundId: String, saved: Boolean) = withContext(Dispatchers.IO) {
        val ref = db.collection("soundSaves").document("${uid}_$soundId")
        if (saved) {
            ref.set(mapOf("uid" to uid, "soundId" to soundId, "createdAt" to FieldValue.serverTimestamp())).await()
        } else {
            ref.delete().await()
        }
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

    /** Dosyayı Storage'a yükler ve sounds/{id} belgesini yazar. */
    suspend fun upload(
        context    : Context,
        audio      : PickedAudio,
        title      : String,
        authorName : String,
        onProgress : (Float) -> Unit,
    ): Sound = withContext(Dispatchers.IO) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: throw IllegalStateException("not signed in")
        require(audio.sizeBytes in 1..MAX_BYTES) { "size" }
        require(audio.durationMs in MIN_DURATION..MAX_DURATION) { "duration" }
        val cleanTitle = title.trim().take(100)
        require(cleanTitle.isNotBlank()) { "title" }

        val docRef = db.collection("sounds").document()
        val mime   = context.contentResolver.getType(audio.uri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        val ext    = when {
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "m4a"
            mime.contains("ogg") -> "ogg"
            mime.contains("wav") -> "wav"
            else -> "mp3"
        }
        val ref = storage.reference.child("sounds/$uid/${docRef.id}.$ext")
        val task = ref.putFile(audio.uri, com.google.firebase.storage.StorageMetadata.Builder().setContentType(mime).build())
        task.addOnProgressListener { s ->
            if (s.totalByteCount > 0) onProgress(s.bytesTransferred.toFloat() / s.totalByteCount)
        }
        task.await()
        val url = ref.downloadUrl.await().toString()

        docRef.set(
            mapOf(
                "uid"        to uid,
                "authorName" to authorName.trim().take(60),
                "title"      to cleanTitle,
                "titleLower" to cleanTitle.lowercase(),
                "url"        to url,
                "durationMs" to audio.durationMs,
                "sizeBytes"  to audio.sizeBytes,
                "usageCount" to 0L,
                "createdAt"  to FieldValue.serverTimestamp(),
            )
        ).await()
        Sound(docRef.id, uid, authorName.trim(), cleanTitle, url, audio.durationMs, 0L)
    }

    /** Kendi sesini sil (Firestore + Storage). Gönderilerdeki kopya bozulmaz: oynatma hata verirse "oynatılamıyor" görünür. */
    suspend fun delete(sound: Sound) = withContext(Dispatchers.IO) {
        db.collection("sounds").document(sound.id).delete().await()
        try { storage.getReferenceFromUrl(sound.url).delete().await() } catch (e: Exception) {
            Log.w(TAG, "storage delete failed: ${e.message}")
        }
    }
}
