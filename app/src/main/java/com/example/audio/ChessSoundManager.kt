package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class ChessSoundEvent {
    MOVE,
    CAPTURE,
    CASTLE,
    CHECK,
    PROMOTION,
    GAME_OVER,
}

/**
 * Lightweight offline PCM sound synthesizer using Android's built-in AudioTrack.
 * Generates short woody/tactile Chess.com-style sounds in memory with zero external audio files
 * and zero extra dependencies. Safe to use on headless/unit-test environments.
 */
class ChessSoundManager(
    context: Context? = null,
) {
    private val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "chess-sound-thread").apply { isDaemon = true }
    }

    @Volatile
    var isSoundEnabled: Boolean = prefs?.getBoolean(KEY_SOUND_ENABLED, true) ?: true
        private set

    // Pre-synthesized 16-bit mono PCM waveforms cached lazily on first use
    private val movePcm by lazy { synthesizeWoodThock(durationMs = 62, baseFreq = 250.0, endFreq = 112.0, gain = 0.65) }
    private val capturePcm by lazy { synthesizeCaptureSnap() }
    private val castlePcm by lazy { synthesizeCastleDoubleThock() }
    private val checkPcm by lazy { synthesizeCheckPing() }
    private val promotionPcm by lazy { synthesizeTwoNoteChime(587.33, 880.0, 0.50) } // D5 -> A5
    private val gameOverPcm by lazy { synthesizeTwoNoteChime(523.25, 659.25, 0.52) } // C5 -> E5

    fun setSoundEnabled(enabled: Boolean) {
        isSoundEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_SOUND_ENABLED, enabled)?.apply()
    }

    fun toggleSound(): Boolean {
        val next = !isSoundEnabled
        setSoundEnabled(next)
        return next
    }

    fun play(event: ChessSoundEvent) {
        if (!isSoundEnabled) return
        executor.execute {
            runCatching {
                val pcm = when (event) {
                    ChessSoundEvent.MOVE -> movePcm
                    ChessSoundEvent.CAPTURE -> capturePcm
                    ChessSoundEvent.CASTLE -> castlePcm
                    ChessSoundEvent.CHECK -> checkPcm
                    ChessSoundEvent.PROMOTION -> promotionPcm
                    ChessSoundEvent.GAME_OVER -> gameOverPcm
                }
                playStaticPcm(pcm)
            }
        }
    }

    fun release() {
        runCatching { executor.shutdownNow() }
    }

    private fun playStaticPcm(pcm: ShortArray) {
        val byteCount = pcm.size * 2
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(byteCount)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val sleepMs = (pcm.size * 1000L / SAMPLE_RATE) + 35L
            Thread.sleep(sleepMs)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    /**
     * Soft woody percussive "thock": damped downward sine pitch sweep + subtle short attack click.
     */
    private fun synthesizeWoodThock(
        durationMs: Int,
        baseFreq: Double,
        endFreq: Double,
        gain: Double,
    ): ShortArray {
        val samples = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(samples)
        val rng = Random(42)
        var phase = 0.0

        for (i in 0 until samples) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / samples
            val freq = baseFreq + (endFreq - baseFreq) * progress
            phase += 2.0 * PI * freq / SAMPLE_RATE

            // Warm body resonance + gentle upper woody harmonic
            val env = exp(-t * 58.0) * (1.0 - exp(-t * 900.0))
            val body = sin(phase) * 0.78 + sin(phase * 2.15) * 0.22

            // Crisp micro wood tap transient in the first ~6 ms
            val clickEnv = exp(-t * 420.0)
            val click = (rng.nextDouble() * 2.0 - 1.0) * 0.35 * clickEnv

            val value = ((body * env) + click) * gain
            out[i] = clampToShort(value)
        }
        return out
    }

    /**
     * Sharper, slightly louder double-click/snap for captures.
     */
    private fun synthesizeCaptureSnap(): ShortArray {
        val durationMs = 88
        val samples = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(samples)
        val rng = Random(99)
        var phase1 = 0.0
        var phase2 = 0.0
        val secondHitStart = (SAMPLE_RATE * 20) / 1000

        for (i in 0 until samples) {
            val t = i.toDouble() / SAMPLE_RATE

            // Initial sharp piece impact crack
            val f1 = 420.0 - 240.0 * (i.toDouble() / samples)
            phase1 += 2.0 * PI * f1 / SAMPLE_RATE
            val env1 = exp(-t * 72.0) * (1.0 - exp(-t * 1400.0))
            val hit1 = (sin(phase1) * 0.6 + sin(phase1 * 2.7) * 0.25) * env1 +
                (rng.nextDouble() * 2.0 - 1.0) * 0.45 * exp(-t * 480.0)

            // Secondary lower wooden clack as the capturing piece settles
            var hit2 = 0.0
            if (i >= secondHitStart) {
                val t2 = (i - secondHitStart).toDouble() / SAMPLE_RATE
                val f2 = 240.0 - 110.0 * (t2 / 0.068).coerceAtMost(1.0)
                phase2 += 2.0 * PI * f2 / SAMPLE_RATE
                val env2 = exp(-t2 * 64.0) * (1.0 - exp(-t2 * 1000.0))
                hit2 = (sin(phase2) * 0.8 + sin(phase2 * 2.0) * 0.2) * env2 +
                    (rng.nextDouble() * 2.0 - 1.0) * 0.28 * exp(-t2 * 450.0)
            }

            out[i] = clampToShort((hit1 * 0.68 + hit2 * 0.56))
        }
        return out
    }

    /**
     * Two sequential woody thocks mimicking King and Rook landing during Castling.
     */
    private fun synthesizeCastleDoubleThock(): ShortArray {
        val gapSamples = (SAMPLE_RATE * 78) / 1000
        val thock1 = synthesizeWoodThock(durationMs = 58, baseFreq = 240.0, endFreq = 108.0, gain = 0.64)
        val thock2 = synthesizeWoodThock(durationMs = 60, baseFreq = 295.0, endFreq = 128.0, gain = 0.58)
        val out = ShortArray(gapSamples + thock2.size)
        for (i in thock1.indices) {
            if (i < out.size) out[i] = thock1[i]
        }
        for (i in thock2.indices) {
            val idx = gapSamples + i
            if (idx < out.size) {
                val mixed = out[idx].toInt() + thock2[i].toInt()
                out[idx] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return out
    }

    /**
     * Crisp glassy chime/ping for Check alerts.
     */
    private fun synthesizeCheckPing(): ShortArray {
        val durationMs = 155
        val samples = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(samples)
        for (i in 0 until samples) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 24.0) * (1.0 - exp(-t * 1600.0))
            val tone = sin(2.0 * PI * 987.77 * t) * 0.62 + // B5
                sin(2.0 * PI * 1479.98 * t) * 0.28 + // F#6 overtone
                sin(2.0 * PI * 1975.53 * t) * 0.10
            out[i] = clampToShort(tone * env * 0.52)
        }
        return out
    }

    /**
     * Clean two-note confirmation chime for Promotion and Game Over.
     */
    private fun synthesizeTwoNoteChime(freq1: Double, freq2: Double, gain: Double): ShortArray {
        val durationMs = 270
        val noteGapSamples = (SAMPLE_RATE * 95) / 1000
        val samples = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(samples)

        for (i in 0 until samples) {
            val t1 = i.toDouble() / SAMPLE_RATE
            val env1 = exp(-t1 * 18.0) * (1.0 - exp(-t1 * 900.0))
            val note1 = (sin(2.0 * PI * freq1 * t1) * 0.78 + sin(2.0 * PI * freq1 * 2.0 * t1) * 0.16) * env1

            var note2 = 0.0
            if (i >= noteGapSamples) {
                val t2 = (i - noteGapSamples).toDouble() / SAMPLE_RATE
                val env2 = exp(-t2 * 14.0) * (1.0 - exp(-t2 * 900.0)) * (0.5 + 0.5 * cos((t2 / 0.175).coerceAtMost(1.0) * PI))
                note2 = (sin(2.0 * PI * freq2 * t2) * 0.8 + sin(2.0 * PI * freq2 * 2.0 * t2) * 0.14) * env2
            }

            out[i] = clampToShort((note1 * 0.6 + note2 * 0.82) * gain)
        }
        return out
    }

    private fun clampToShort(sample: Double): Short =
        (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()

    companion object {
        private const val SAMPLE_RATE = 22050
        private const val PREFS_NAME = "chess_prefs"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
    }
}
