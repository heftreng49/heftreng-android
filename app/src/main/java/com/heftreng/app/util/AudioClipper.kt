package com.heftreng.app.util

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Ses dosyasından [startMs, endMs) aralığını keser ve AAC (m4a) olarak sıkıştırır.
 * Tamamen cihazda, ek kütüphane olmadan (MediaExtractor → MediaCodec çözücü → AAC kodlayıcı → MediaMuxer).
 * 60 sn'lik bir klip 96 kbps'de ~0,7 MB tutar.
 */
object AudioClipper {

    private const val TIMEOUT_US = 10_000L
    private const val BITRATE_STEREO = 96_000
    private const val BITRATE_MONO   = 64_000

    suspend fun clip(
        context    : Context,
        uri        : Uri,
        startMs    : Int,
        endMs      : Int,
        out        : File,
        onProgress : (Float) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        try {
            run(context, uri, startMs * 1000L, endMs * 1000L, out, onProgress)
        } catch (e: Exception) {
            out.delete()
            throw if (e is kotlinx.coroutines.CancellationException) e else IOException("clip failed: ${e.message}", e)
        }
        out
    }

    private fun run(context: Context, uri: Uri, startUs: Long, endUs: Long, out: File, onProgress: (Float) -> Unit) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var inFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; inFormat = f; break }
            }
            if (track < 0 || inFormat == null) throw IOException("no audio track")
            extractor.selectTrack(track)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            var decInDone = false
            var decOutDone = false
            var encInDone = false
            var encOutDone = false

            var pcm: ByteArray? = null      // çözücüden gelen, kodlayıcıya henüz verilmemiş PCM
            var pcmOff = 0
            var sampleRate = 0
            var channels = 0
            var fedFrames = 0L              // kodlayıcıya verilen toplam örnek (zaman damgası için)
            val spanUs = (endUs - startUs).coerceAtLeast(1)

            fun initEncoder(fmt: MediaFormat) {
                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels   = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (channels > 2) throw IOException("channels>2")
                if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) != android.media.AudioFormat.ENCODING_PCM_16BIT
                ) throw IOException("pcm encoding")
                val ef = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, if (channels == 1) BITRATE_MONO else BITRATE_STEREO)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                }
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
                    it.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    it.start()
                }
            }

            var guard = 0
            while (!encOutDone) {
                if (++guard > 2_000_000) throw IOException("stuck")

                // 1) Çözücüye sıkıştırılmış veri ver
                if (!decInDone) {
                    val idx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (idx >= 0) {
                        val buf = decoder.getInputBuffer(idx)!!
                        val n = extractor.readSampleData(buf, 0)
                        val t = extractor.sampleTime
                        if (n < 0 || t > endUs) {
                            decoder.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decInDone = true
                        } else {
                            decoder.queueInputBuffer(idx, 0, n, t, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2) Çözücüden PCM al (bekleyen PCM yoksa)
                if (!decOutDone && pcm == null) {
                    val oi = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    when {
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (encoder == null) initEncoder(decoder.outputFormat)
                        }
                        oi >= 0 -> {
                            if (encoder == null) initEncoder(decoder.outputFormat)
                            val ob = decoder.getOutputBuffer(oi)!!
                            val pts = decInfo.presentationTimeUs
                            if (decInfo.size > 0 && pts >= startUs && pts < endUs) {
                                val bytes = ByteArray(decInfo.size)
                                ob.position(decInfo.offset)
                                ob.get(bytes, 0, decInfo.size)
                                pcm = bytes; pcmOff = 0
                                onProgress(((pts - startUs).toFloat() / spanUs).coerceIn(0f, 1f))
                            }
                            if (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || pts >= endUs) decOutDone = true
                            decoder.releaseOutputBuffer(oi, false)
                        }
                    }
                }

                // 3) Kodlayıcıya PCM ver
                val enc = encoder
                if (enc != null && !encInDone) {
                    val cur = pcm
                    if (cur != null) {
                        val idx = enc.dequeueInputBuffer(TIMEOUT_US)
                        if (idx >= 0) {
                            val ib = enc.getInputBuffer(idx)!!
                            ib.clear()
                            val n = minOf(ib.remaining(), cur.size - pcmOff)
                            ib.put(cur, pcmOff, n)
                            val ptsUs = fedFrames * 1_000_000L / sampleRate
                            enc.queueInputBuffer(idx, 0, n, ptsUs, 0)
                            fedFrames += n / (2 * channels)
                            pcmOff += n
                            if (pcmOff >= cur.size) pcm = null
                        }
                    } else if (decOutDone) {
                        val idx = enc.dequeueInputBuffer(TIMEOUT_US)
                        if (idx >= 0) {
                            val ptsUs = fedFrames * 1_000_000L / sampleRate
                            enc.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encInDone = true
                        }
                    }
                }

                // 4) Kodlayıcıdan AAC al, muxer'a yaz
                if (enc != null) {
                    val oi = enc.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                    when {
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxTrack = muxer.addTrack(enc.outputFormat)
                            muxer.start(); muxerStarted = true
                        }
                        oi >= 0 -> {
                            val eb = enc.getOutputBuffer(oi)!!
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) encInfo.size = 0
                            if (encInfo.size > 0 && muxerStarted) {
                                eb.position(encInfo.offset)
                                eb.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxTrack, eb, encInfo)
                            }
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encOutDone = true
                            enc.releaseOutputBuffer(oi, false)
                        }
                    }
                } else if (decOutDone) {
                    throw IOException("no decoded audio")
                }
            }
            onProgress(1f)
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }
}
