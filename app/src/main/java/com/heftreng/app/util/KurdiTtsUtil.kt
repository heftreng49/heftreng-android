package com.heftreng.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.util.Log
import com.heftreng.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Kürtçe TTS — ElevenLabs eleven_multilingual_v2
 * language_code: "ku" ile Kürtçe dil ipucu gönderiliyor.
 * Başarısız olursa Android TTS fallback.
 */
object KurdiTtsUtil {

    private const val TAG = "KurdiTTS"

    // Adam sesi — çok dilli, net telaffuz
    // Alternatif sesler: "EXAVITQu4vr4xnSDxMaL" (Bella), "onwK4e9ZLuTAKqWW03F9" (Daniel)
    private const val VOICE_ID = "pNInz6obpgDQGcFmaJgB"
    private const val MODEL_ID = "eleven_multilingual_v2"
    private const val ENDPOINT = "https://api.elevenlabs.io/v1/text-to-speech/$VOICE_ID"

    suspend fun speak(context: Context, word: String) {
        if (word.isBlank()) return
        val spoke = tryElevenLabs(context, word)
        // Hangi yoldan ses çıktığını ölçüyoruz: yedek (Android TTS) oranı yüksekse sağlayıcı sorunlu demektir.
        Analytics.event("kurdi_tts", "source" to if (spoke) "elevenlabs" else "android_fallback")
        if (!spoke) tryAndroidTts(context, word)
    }

    // ── ElevenLabs ────────────────────────────────────────────────────────────

    private suspend fun tryElevenLabs(context: Context, word: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val cacheFile = cacheFile(context, word)
                if (cacheFile.exists() && cacheFile.length() > 1024L) {
                    return@withContext playFile(cacheFile)
                }

                val apiKey = BuildConfig.ELEVENLABS_API_KEY
                if (apiKey.isBlank()) {
                    Log.w(TAG, "ELEVENLABS_API_KEY boş")
                    return@withContext false
                }

                val url = URL(ENDPOINT)
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("xi-api-key", apiKey)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "audio/mpeg")
                conn.doOutput = true
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000

                // language_code: "ku" — ElevenLabs'a Kürtçe olduğunu söyle
                val body = JSONObject().apply {
                    put("text", word)
                    put("model_id", MODEL_ID)
                    put("language_code", "ku")          // ← Kürtçe dil ipucu
                    put("voice_settings", JSONObject().apply {
                        put("stability", 0.6)           // biraz daha stabil telaffuz
                        put("similarity_boost", 0.8)
                        put("style", 0.0)               // nötr stil — dil algısı daha iyi
                        put("use_speaker_boost", true)
                    })
                }.toString()

                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code != 200) {
                    val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                    Log.e(TAG, "ElevenLabs HTTP $code: $err")
                    return@withContext false
                }

                cacheFile.parentFile?.mkdirs()
                FileOutputStream(cacheFile).use { fos ->
                    conn.inputStream.copyTo(fos)
                }

                if (cacheFile.length() < 1024L) {
                    cacheFile.delete()
                    return@withContext false
                }

                playFile(cacheFile)
            } catch (e: Exception) {
                Log.e(TAG, "ElevenLabs hatası: ${e.message}")
                false
            }
        }

    // ── Android TTS fallback ──────────────────────────────────────────────────

    private suspend fun tryAndroidTts(context: Context, word: String) {
        suspendCancellableCoroutine { cont ->
            var tts: TextToSpeech? = null
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val kuLocale = Locale("ku")
                    val result = tts?.isLanguageAvailable(kuLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    tts?.language = if (result >= TextToSpeech.LANG_AVAILABLE) kuLocale else Locale("tr")
                    tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?)  { tts?.shutdown(); if (cont.isActive) cont.resume(Unit) }
                        override fun onError(id: String?) { tts?.shutdown(); if (cont.isActive) cont.resume(Unit) }
                    })
                    tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "ku_tts")
                } else {
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            cont.invokeOnCancellation { tts?.shutdown() }
        }
    }

    // ── Yardımcılar ───────────────────────────────────────────────────────────

    private fun cacheFile(context: Context, word: String): File {
        // Dosya adı kelimenin SHA-256 özeti: eski yöntem ç/ş gibi harfleri siliyordu, bu yüzden
        // "av"/"çav" ve "ev"/"şev" aynı dosyaya düşüp yanlış kelimenin sesini çalıyordu.
        // Klasör adı "_v2": eski (yanlış anahtarlı / Türkçe telaffuzlu) önbellek yok sayılır.
        val dir = File(context.cacheDir, "kurdi_tts_v2").also { it.mkdirs() }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(word.trim().lowercase().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$digest.mp3")
    }

    private fun playFile(file: File): Boolean {
        return try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener { release() }
                start()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer hatası: ${e.message}")
            false
        }
    }

    /** Önbelleği temizle — tüm indirilen sesler silinir */
    fun clearCache(context: Context) {
        File(context.cacheDir, "kurdi_tts").deleteRecursively()
    }
}
