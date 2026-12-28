package com.heftreng.app.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Uygulama genelinde tek bir ExoPlayer ile 30 sn'lik müzik önizlemesi çalar.
 *
 *  - Aynı anda yalnızca bir parça çalar (Instagram gibi): yenisine basınca eskisi durur.
 *  - "Kimlik" (key) parça değil, çalma örneğidir: aynı şarkı iki gönderide olsa
 *    sadece dokunulan kart "çalıyor" görünür. Gönderi için "post:<id>", seçici için
 *    "pick:<trackKey>", yazma ekranı için "compose" kullanılır.
 *  - Uygulama arka plana geçince duraklar; ses odağı ExoPlayer tarafından yönetilir.
 *  - Link hata verirse (Deezer linkleri süreli) sağlayıcıdan yenisi alınıp bir kez
 *    yeniden denenir.
 *
 * Tüm çağrılar ana thread'den yapılmalıdır (Compose callback'leri zaten öyledir).
 */
object MusicPlayerManager {

    private const val TAG = "MusicPlayer"

    data class PlayState(
        val key       : String  = "",     // şu an hedeflenen çalma örneği
        val isPlaying : Boolean = false,
        val loading   : Boolean = false,
        val progress  : Float   = 0f,     // 0..1
        val failed    : Boolean = false,
    )

    private val _state = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var currentKey = ""
    private var currentTrack: MusicTrack? = null
    private var refreshedOnce = false
    private var lifecycleHooked = false
    private var refreshJob: Job? = null

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val progressTick = object : Runnable {
        override fun run() {
            val p = player ?: return
            val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                ?: (currentTrack?.playLengthMs ?: MusicRepository.PREVIEW_MS).toLong()
            val prog = (p.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
            if (kotlin.math.abs(prog - _state.value.progress) > 0.002f) {
                _state.value = _state.value.copy(progress = prog)
            }
            if (p.isPlaying) handler.postDelayed(this, 100)
        }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(
                isPlaying = isPlaying,
                loading   = if (isPlaying) false else _state.value.loading,
            )
            handler.removeCallbacks(progressTick)
            if (isPlaying) handler.post(progressTick)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (player?.playWhenReady == true) {
                        _state.value = _state.value.copy(loading = true)
                    }
                }
                Player.STATE_READY -> _state.value = _state.value.copy(loading = false)
                Player.STATE_ENDED -> {
                    // 30 sn bitti: başa sar, duraklat — karta tekrar dokununca baştan çalar.
                    player?.run { pause(); seekTo(0) }
                    _state.value = _state.value.copy(isPlaying = false, loading = false, progress = 0f)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "playback error: ${error.errorCodeName}")
            handleError()
        }
    }

    // ── Genel API ─────────────────────────────────────────────────────────────

    /** Aynı örneğe dokununca oynat/duraklat, farklı örneğe dokununca onu başlatır. */
    fun toggle(context: Context, track: MusicTrack, key: String = track.key) {
        val p = ensurePlayer(context)

        if (currentKey == key && !_state.value.failed) {
            if (p.isPlaying || (p.playWhenReady && _state.value.loading)) {
                p.pause()
                _state.value = _state.value.copy(isPlaying = false, loading = false)
            } else {
                p.play()
            }
            return
        }

        // Yeni hedef
        refreshJob?.cancel()
        p.stop()
        p.clearMediaItems()
        currentKey = key
        currentTrack = track
        refreshedOnce = false
        _state.value = PlayState(key = key, loading = true)

        if (track.previewUrl.isBlank()) {
            // Kayıtlı link güvensiz/boş → doğrudan sağlayıcıdan al
            refreshedOnce = true
            refreshAndPlay(track, key)
        } else {
            startPlayback(track)
        }
    }

    fun pause() {
        player?.pause()
    }

    fun stop() {
        refreshJob?.cancel()
        handler.removeCallbacks(progressTick)
        player?.run { stop(); clearMediaItems() }
        currentKey = ""
        currentTrack = null
        _state.value = PlayState()
    }

    fun stopIfKey(key: String) {
        if (currentKey == key) stop()
    }

    fun stopIfKeyStartsWith(prefix: String) {
        if (currentKey.startsWith(prefix)) stop()
    }

    // ── İç işler ──────────────────────────────────────────────────────────────

    private fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val app = context.applicationContext
        val p = ExoPlayer.Builder(app)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.addListener(listener)
        player = p

        if (!lifecycleHooked) {
            lifecycleHooked = true
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    pause()   // uygulama arka plana gidince müzik susar
                }
            })
        }
        return p
    }

    private fun startPlayback(track: MusicTrack) {
        val p = player ?: return
        p.setMediaItem(buildMediaItem(track))
        p.prepare()
        p.playWhenReady = true
    }

    /** Kullanıcının kırptığı kısmı (başlangıç + süre) çalmak için klip yapılandırması ekler. */
    private fun buildMediaItem(track: MusicTrack): MediaItem {
        val b = MediaItem.Builder().setUri(track.previewUrl)
        if (track.startMs > 0 || track.durationMs > 0) {
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(track.startMs.toLong())
            if (track.durationMs > 0) {
                clip.setEndPositionMs((track.startMs + track.durationMs).toLong())
            }
            b.setClippingConfiguration(clip.build())
        }
        return b.build()
    }

    private fun refreshAndPlay(track: MusicTrack, key: String) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val fresh = MusicRepository.refreshPreviewUrl(track)
            if (currentKey != key) return@launch   // bu arada başka karta geçildi
            if (fresh != null && fresh != track.previewUrl) {
                val updated = track.copy(previewUrl = fresh)
                currentTrack = updated
                startPlayback(updated)
            } else {
                markFailed(key)
            }
        }
    }

    private fun handleError() {
        val track = currentTrack
        val key = currentKey
        if (track == null || key.isEmpty()) return
        if (!refreshedOnce) {
            refreshedOnce = true
            refreshAndPlay(track, key)
        } else {
            markFailed(key)
        }
    }

    private fun markFailed(key: String) {
        if (currentKey != key) return
        player?.run { stop(); clearMediaItems() }
        handler.removeCallbacks(progressTick)
        _state.value = PlayState(key = key, failed = true)
    }
}
