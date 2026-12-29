package com.starraffle.tv.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 零外部音频依赖的 TV 音效引擎：
 * 启动时用纯波形合成 4 个清脆短音效（拨片声、焦点轻响、普通中奖、大奖号角）并加载到 SoundPool，
 * 保证转盘高频过格时播放延迟极低且不卡顿界面。
 */
class TvSoundEngine(context: Context) {
    private val cacheDir = File(context.cacheDir, "raffle_sfx").apply { mkdirs() }
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private var tickId = 0
    private var focusId = 0
    private var winId = 0
    private var jackpotId = 0
    @Volatile
    var enabled: Boolean = true

    init {
        Thread {
            runCatching {
                tickId = loadWav("tick.wav", synthTick())
                focusId = loadWav("focus.wav", synthFocus())
                winId = loadWav("win.wav", synthChord(doubleArrayOf(523.25, 659.25, 783.99, 1046.50), 0.11, 0.28))
                jackpotId = loadWav("jackpot.wav", synthChord(doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 783.99, 1046.50, 1318.51), 0.10, 0.36))
            }
        }.start()
    }

    fun playTick(speedRatio: Float = 0.5f) {
        if (!enabled || tickId == 0) return
        val rate = (0.88f + speedRatio.coerceIn(0f, 1f) * 0.32f)
        pool.play(tickId, 0.78f, 0.78f, 1, 0, rate)
    }

    fun playFocus() {
        if (!enabled || focusId == 0) return
        pool.play(focusId, 0.45f, 0.45f, 0, 0, 1f)
    }

    fun playWin(isBig: Boolean) {
        if (!enabled) return
        val id = if (isBig) jackpotId else winId
        if (id != 0) pool.play(id, 0.92f, 0.92f, 2, 0, 1f)
    }

    fun release() {
        pool.release()
    }

    private fun loadWav(name: String, pcm: ShortArray): Int {
        val file = File(cacheDir, name)
        writeWav(file, pcm, SAMPLE_RATE)
        return pool.load(file.absolutePath, 1)
    }

    private fun synthTick(): ShortArray {
        val count = (SAMPLE_RATE * 0.045).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 720.0 - 420.0 * (i.toDouble() / count)
            val env = exp(-t * 85.0)
            val sample = (sin(2 * PI * freq * t) * 0.7 + sin(2 * PI * freq * 2.1 * t) * 0.3) * env
            (sample * Short.MAX_VALUE * 0.75).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun synthFocus(): ShortArray {
        val count = (SAMPLE_RATE * 0.032).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 110.0)
            val sample = sin(2 * PI * 640.0 * t) * env
            (sample * Short.MAX_VALUE * 0.5).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun synthChord(notes: DoubleArray, stepSec: Double, tailSec: Double): ShortArray {
        val totalSec = notes.size * stepSec + tailSec
        val count = (SAMPLE_RATE * totalSec).toInt()
        val buf = DoubleArray(count)
        notes.forEachIndexed { idx, freq ->
            val start = (idx * stepSec * SAMPLE_RATE).toInt()
            val len = ((stepSec + tailSec) * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val pos = start + k
                if (pos >= count) break
                val t = k.toDouble() / SAMPLE_RATE
                val attack = (t / 0.012).coerceAtMost(1.0)
                val decay = exp(-t * 7.5)
                val wave = sin(2 * PI * freq * t) * 0.65 + sin(2 * PI * freq * 2.0 * t) * 0.25 + sin(2 * PI * freq * 3.0 * t) * 0.10
                buf[pos] += wave * attack * decay * 0.45
            }
        }
        return ShortArray(count) { i ->
            (buf[i].coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun writeWav(file: File, pcm: ShortArray, sampleRate: Int) {
        val dataSize = pcm.size * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeStr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        writeStr("RIFF")
        writeIntLe(36 + dataSize)
        writeStr("WAVE")
        writeStr("fmt ")
        writeIntLe(16)
        writeShortLe(1)
        writeShortLe(1)
        writeIntLe(sampleRate)
        writeIntLe(sampleRate * 2)
        writeShortLe(2)
        writeShortLe(16)
        writeStr("data")
        writeIntLe(dataSize)
        for (s in pcm) writeShortLe(s.toInt())
        FileOutputStream(file).use { it.write(out.toByteArray()) }
    }

    companion object {
        private const val SAMPLE_RATE = 22050
    }
}
