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
import kotlin.random.Random

/**
 * 44.1kHz 乐器级合成音效引擎（零外部音频资产依赖）：
 * - `playTick`：带木质敲击瞬态与泛音的实体拨片声（双音色微变，随速度调整音高与响度）；
 * - `playSpinStart`：轻快上扬的竖琴滑音，营造启动仪式感；
 * - `playChargeStep`：长按蓄力逐步升高的清脆马林巴音阶；
 * - `playFocus`：低沉柔和的磨砂轻叩按键音（类似 Apple TV）；
 * - `playWin`：温暖明亮的钢片琴大九和弦琶音；
 * - `playJackpot`：多声部庆典号角 + 闪烁高音风铃扫弦，专为四大稀有大奖打造。
 */
class TvSoundEngine(context: Context) {
    private val cacheDir = File(context.cacheDir, "raffle_sfx_v2").apply { mkdirs() }
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    @Volatile private var tickAId = 0
    @Volatile private var tickBId = 0
    private var tickToggle = false
    @Volatile private var spinStartId = 0
    @Volatile private var chargeNoteId = 0
    @Volatile private var focusId = 0
    @Volatile private var winId = 0
    @Volatile private var jackpotId = 0
    @Volatile private var released = false

    @Volatile
    var enabled: Boolean = true

    init {
        Thread({
            runCatching {
                tickAId = loadWav("tick_a.wav") { synthWoodPegTick(baseFreq = 920.0) }
                tickBId = loadWav("tick_b.wav") { synthWoodPegTick(baseFreq = 985.0) }
                spinStartId = loadWav("spin_start.wav") { synthHarpWhoosh() }
                chargeNoteId = loadWav("charge_note.wav") { synthMarimbaNote(523.25) }
                focusId = loadWav("focus_tap.wav") { synthSoftFocusTap() }
                winId = loadWav("win_celesta.wav") { synthCelestaWin() }
                jackpotId = loadWav("jackpot_fanfare.wav") { synthJackpotFanfare() }
            }
        }, "starraffle-sfx-init").apply { isDaemon = true }.start()
    }

    fun playTick(speedRatio: Float = 0.5f) {
        if (!enabled) return
        tickToggle = !tickToggle
        val id = if (tickToggle) tickAId else tickBId
        if (id == 0) return
        val clamped = speedRatio.coerceIn(0f, 1f)
        // 高速时更脆亮、慢速临停时浑厚抓心
        val rate = 0.84f + clamped * 0.28f
        val vol = 0.62f + (1f - clamped) * 0.28f
        pool.play(id, vol, vol, 1, 0, rate)
    }

    fun playSpinStart() {
        if (!enabled || spinStartId == 0) return
        pool.play(spinStartId, 0.72f, 0.72f, 2, 0, 1f)
    }

    fun playChargeStep(progress: Float) {
        if (!enabled || chargeNoteId == 0) return
        val semitoneRatios = floatArrayOf(1.0f, 1.122f, 1.26f, 1.498f, 1.682f, 2.0f)
        val idx = (progress * semitoneRatios.lastIndex).toInt().coerceIn(0, semitoneRatios.lastIndex)
        pool.play(chargeNoteId, 0.65f, 0.65f, 1, 0, semitoneRatios[idx])
    }

    fun playFocus() {
        if (!enabled || focusId == 0) return
        pool.play(focusId, 0.42f, 0.42f, 0, 0, 1f)
    }

    fun playWin(isBig: Boolean) {
        if (!enabled) return
        val id = if (isBig) jackpotId else winId
        if (id != 0) pool.play(id, 0.94f, 0.94f, 3, 0, 1f)
    }

    fun release() {
        released = true
        runCatching { pool.release() }
    }

    private fun loadWav(name: String, synth: () -> ShortArray): Int {
        if (released) return 0
        val file = File(cacheDir, name)
        if (!file.isFile || file.length() <= 44L) {
            writeWav(file, synth(), SAMPLE_RATE)
        }
        if (released) return 0
        return pool.load(file.absolutePath, 1)
    }

    /** 实体木质/竹片拨片声：3ms 短促敲击噪声 + 温暖木腔基频 + 清脆高次泛音 */
    private fun synthWoodPegTick(baseFreq: Double): ShortArray {
        val count = (SAMPLE_RATE * 0.055).toInt()
        val rnd = Random(baseFreq.toInt())
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val clickTransient = if (t < 0.004) (rnd.nextDouble() * 2.0 - 1.0) * exp(-t * 900.0) * 0.55 else 0.0
            val bodyFreq = baseFreq * (1.0 - 0.18 * (t / 0.055))
            val woodBody = sin(2 * PI * bodyFreq * t) * exp(-t * 95.0) * 0.62
            val overtone = sin(2 * PI * bodyFreq * 2.76 * t) * exp(-t * 170.0) * 0.28
            val subKnock = sin(2 * PI * 240.0 * t) * exp(-t * 140.0) * 0.24
            val sample = (clickTransient + woodBody + overtone + subKnock).coerceIn(-1.0, 1.0)
            (sample * Short.MAX_VALUE * 0.85).toInt().toShort()
        }
    }

    /** 启动上扬竖琴滑音 */
    private fun synthHarpWhoosh(): ShortArray {
        val notes = doubleArrayOf(392.0, 493.88, 587.33, 783.99, 987.77, 1174.66)
        val totalSec = 0.42
        val count = (SAMPLE_RATE * totalSec).toInt()
        val buf = DoubleArray(count)
        notes.forEachIndexed { idx, freq ->
            val start = (idx * 0.035 * SAMPLE_RATE).toInt()
            val len = (0.20 * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val p = start + k
                if (p >= count) break
                val t = k.toDouble() / SAMPLE_RATE
                val env = (t / 0.006).coerceAtMost(1.0) * exp(-t * 14.0)
                buf[p] += (sin(2 * PI * freq * t) * 0.7 + sin(2 * PI * freq * 2.0 * t) * 0.25) * env * 0.28
            }
        }
        return normalizeToShort(buf, 0.82)
    }

    /** 清脆马林巴单音（蓄力按音阶变速播放） */
    private fun synthMarimbaNote(freq: Double): ShortArray {
        val count = (SAMPLE_RATE * 0.18).toInt()
        val buf = DoubleArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.004).coerceAtMost(1.0)
            val f1 = sin(2 * PI * freq * t) * exp(-t * 16.0) * 0.72
            val f2 = sin(2 * PI * freq * 4.0 * t) * exp(-t * 48.0) * 0.24
            (f1 + f2) * attack
        }
        return normalizeToShort(buf, 0.80)
    }

    /** 柔和高级焦点轻叩（Apple TV 风格，不尖锐） */
    private fun synthSoftFocusTap(): ShortArray {
        val count = (SAMPLE_RATE * 0.030).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 420.0 - 150.0 * (t / 0.030)
            val env = (t / 0.002).coerceAtMost(1.0) * exp(-t * 160.0)
            val sample = (sin(2 * PI * freq * t) * 0.8 + sin(2 * PI * freq * 2.0 * t) * 0.2) * env
            (sample * Short.MAX_VALUE * 0.55).toInt().toShort()
        }
    }

    /** 普通中奖：温暖钢片琴 Cmaj9 琶音 + 轻柔和声余韵 */
    private fun synthCelestaWin(): ShortArray {
        val arpeggio = doubleArrayOf(523.25, 659.25, 783.99, 987.77, 1174.66, 1567.98)
        val totalSec = 1.25
        val count = (SAMPLE_RATE * totalSec).toInt()
        val buf = DoubleArray(count)
        arpeggio.forEachIndexed { idx, freq ->
            val start = (idx * 0.072 * SAMPLE_RATE).toInt()
            val len = (0.72 * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val p = start + k
                if (p >= count) break
                val t = k.toDouble() / SAMPLE_RATE
                val attack = (t / 0.008).coerceAtMost(1.0)
                val decay = exp(-t * 4.8)
                val bell = sin(2 * PI * freq * t) * 0.62 +
                    sin(2 * PI * freq * 2.0 * t) * 0.24 * exp(-t * 7.0) +
                    sin(2 * PI * freq * 3.0 * t) * 0.14 * exp(-t * 12.0)
                buf[p] += bell * attack * decay * 0.30
            }
        }
        return normalizeToShort(buf, 0.88)
    }

    /** 大奖 / 超级大奖：盛典铜管三和弦号角 + 闪烁高音风铃扫弦 */
    private fun synthJackpotFanfare(): ShortArray {
        val totalSec = 2.05
        val count = (SAMPLE_RATE * totalSec).toInt()
        val buf = DoubleArray(count)

        // 主旋律号角：C5 - E5 - G5 - C6 (短) - G5 (短) - C6 (长辉)
        val brassHits = listOf(
            Triple(0.00, 0.18, doubleArrayOf(261.63, 523.25)),
            Triple(0.14, 0.18, doubleArrayOf(329.63, 659.25)),
            Triple(0.28, 0.18, doubleArrayOf(392.00, 783.99)),
            Triple(0.44, 0.24, doubleArrayOf(523.25, 659.25, 783.99, 1046.50)),
            Triple(0.68, 0.16, doubleArrayOf(392.00, 783.99)),
            Triple(0.84, 1.10, doubleArrayOf(261.63, 523.25, 659.25, 783.99, 1046.50)),
        )
        for ((startSec, durSec, chord) in brassHits) {
            val start = (startSec * SAMPLE_RATE).toInt()
            val len = (durSec * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val p = start + k
                if (p >= count) break
                val t = k.toDouble() / SAMPLE_RATE
                val attack = (t / 0.018).coerceAtMost(1.0)
                val release = if (t > durSec - 0.12) ((durSec - t) / 0.12).coerceAtLeast(0.0) else 1.0
                val decay = exp(-t * 1.45)
                var chordSum = 0.0
                for (f in chord) {
                    // 温暖铜管谐波（基频 + 2/3/4 次谐波）
                    chordSum += sin(2 * PI * f * t) * 0.52 +
                        sin(2 * PI * f * 2.0 * t) * 0.26 +
                        sin(2 * PI * f * 3.0 * t) * 0.14 +
                        sin(2 * PI * f * 4.0 * t) * 0.08
                }
                buf[p] += (chordSum / chord.size) * attack * decay * release * 0.55
            }
        }

        // 结尾叠加高音闪光风铃扫弦
        val shimmer = doubleArrayOf(1046.5, 1318.5, 1568.0, 1975.5, 2093.0, 2637.0)
        shimmer.forEachIndexed { idx, f ->
            val start = ((0.90 + idx * 0.065) * SAMPLE_RATE).toInt()
            val len = (0.65 * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val p = start + k
                if (p >= count) break
                val t = k.toDouble() / SAMPLE_RATE
                val env = (t / 0.005).coerceAtMost(1.0) * exp(-t * 6.5)
                buf[p] += sin(2 * PI * f * t) * env * 0.14
            }
        }
        return normalizeToShort(buf, 0.92)
    }

    private fun normalizeToShort(buf: DoubleArray, gain: Double): ShortArray {
        val peak = buf.maxOfOrNull { kotlin.math.abs(it) }?.coerceAtLeast(1e-6) ?: 1.0
        val scale = (gain / peak) * Short.MAX_VALUE
        return ShortArray(buf.size) { i ->
            (buf[i] * scale).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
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
        private const val SAMPLE_RATE = 44100
    }
}
