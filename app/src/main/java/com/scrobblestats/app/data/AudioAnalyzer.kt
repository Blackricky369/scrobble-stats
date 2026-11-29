package com.scrobblestats.app.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.scrobblestats.app.domain.AudioStats
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Decoded PCM, one FloatArray (-1..1) per channel. */
class Pcm(val sampleRate: Int, val channels: List<FloatArray>)

/**
 * Analyses the 30 s preview of a song: loudness (ITU-R BS.1770 / EBU R128), sample peak,
 * bass share below 120 Hz and the lowest strong tone. Everything runs on the device.
 */
object AudioAnalyzer {

    /** Decodes an audio file with the platform codecs (MP3/AAC), at most [maxSeconds]. */
    fun decode(file: File, maxSeconds: Int = 35): Pcm {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            val out = ShortArrayBuilder()
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                val limitFrames = maxSeconds.toLong() * sampleRate
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val buf = codec.getOutputBuffer(outIdx)!!
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val shorts = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                            while (shorts.hasRemaining()) out.add(shorts.get())
                            codec.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            if (out.size / channelCount.coerceAtLeast(1) >= limitFrames) outputDone = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channelCount = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            val ch = channelCount.coerceAtLeast(1)
            val frames = out.size / ch
            val channels = List(ch) { FloatArray(frames) }
            for (i in 0 until frames) for (c in 0 until ch) channels[c][i] = out[i * ch + c] / 32768f
            return Pcm(sampleRate, channels)
        } finally {
            extractor.release()
        }
    }

    fun analyze(pcm: Pcm): AudioStats {
        if (pcm.channels.isEmpty() || pcm.channels[0].size < pcm.sampleRate / 2) return AudioStats(null, null, null, null)
        val mono = mixDown(pcm.channels)
        val spectrum = averagePowerSpectrum(mono, pcm.sampleRate)
        return AudioStats(
            lufs = integratedLoudness(pcm),
            peakDb = samplePeakDb(pcm.channels),
            bassShare = bassShare(spectrum, pcm.sampleRate),
            lowestToneHz = lowestStrongTone(spectrum, pcm.sampleRate),
        )
    }

    // ------------------------------------------------------------------ loudness (BS.1770-4)

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    /** K-weighting filters for any sample rate (same design as libebur128). */
    private fun kWeighting(fs: Int): Pair<Biquad, Biquad> {
        var f0 = 1681.974450955533
        val g = 3.999843853973347
        var q = 0.7071752369554196
        var k = tan(PI * f0 / fs)
        val vh = 10.0.pow(g / 20.0)
        val vb = vh.pow(0.4996667741545416)
        var a0 = 1.0 + k / q + k * k
        val shelf = Biquad(
            (vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
            2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0,
        )
        f0 = 38.13547087602444
        q = 0.5003270373238773
        k = tan(PI * f0 / fs)
        a0 = 1.0 + k / q + k * k
        val highPass = Biquad(1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
        return shelf to highPass
    }

    /** Gated integrated loudness in LUFS (400 ms blocks, 75 % overlap, −70 LUFS and −10 LU gates). */
    fun integratedLoudness(pcm: Pcm): Double? {
        val fs = pcm.sampleRate
        val n = pcm.channels[0].size
        val block = (0.4 * fs).toInt()
        val step = (0.1 * fs).toInt()
        if (n < block) return null
        // weighted, squared signal per channel (channel weights 1.0 for L/R/mono)
        val sq = pcm.channels.map { ch ->
            val (s1, s2) = kWeighting(fs)
            DoubleArray(n) { i -> val y = s2.process(s1.process(ch[i].toDouble())); y * y }
        }
        // prefix sums for fast block means
        val prefix = sq.map { arr -> DoubleArray(n + 1).also { p -> for (i in 0 until n) p[i + 1] = p[i] + arr[i] } }
        val blocks = ArrayList<Double>()
        var start = 0
        while (start + block <= n) {
            blocks += prefix.sumOf { p -> (p[start + block] - p[start]) / block }
            start += step
        }
        fun lufs(z: Double) = -0.691 + 10 * log10(z)
        val abs = blocks.filter { it > 0 && lufs(it) > -70.0 }
        if (abs.isEmpty()) return null
        val relGate = lufs(abs.average()) - 10.0
        val rel = abs.filter { lufs(it) > relGate }
        if (rel.isEmpty()) return null
        return lufs(rel.average())
    }

    fun samplePeakDb(channels: List<FloatArray>): Double? {
        var peak = 0f
        channels.forEach { ch -> ch.forEach { v -> val a = abs(v); if (a > peak) peak = a } }
        return if (peak <= 0f) null else 20 * log10(peak.toDouble())
    }

    // ------------------------------------------------------------------ spectrum

    private const val FFT_SIZE = 8192

    private fun mixDown(channels: List<FloatArray>): FloatArray {
        val n = channels[0].size
        return FloatArray(n) { i -> var s = 0f; channels.forEach { s += it[i] }; s / channels.size }
    }

    /** Welch-averaged power spectrum (Hann window, 50 % overlap), bins 0..FFT_SIZE/2. */
    fun averagePowerSpectrum(x: FloatArray, sampleRate: Int, size: Int = FFT_SIZE): DoubleArray {
        val half = size / 2
        val result = DoubleArray(half + 1)
        if (x.size < size) return result
        val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        var frames = 0
        var start = 0
        while (start + size <= x.size) {
            for (i in 0 until size) { re[i] = x[start + i] * window[i]; im[i] = 0.0 }
            fft(re, im)
            for (k in 0..half) result[k] += re[k] * re[k] + im[k] * im[k]
            frames++
            start += half
        }
        if (frames > 0) for (k in result.indices) result[k] /= frames
        return result
    }

    /** In-place iterative radix-2 FFT. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** Share of the energy (20 Hz … Nyquist) that lies below 120 Hz. */
    fun bassShare(spectrum: DoubleArray, sampleRate: Int, cutoffHz: Double = 120.0): Double? {
        val binHz = sampleRate.toDouble() / ((spectrum.size - 1) * 2)
        val first = (20.0 / binHz).toInt().coerceAtLeast(1)
        val cut = (cutoffHz / binHz).toInt()
        var low = 0.0; var total = 0.0
        for (k in first until spectrum.size) { total += spectrum[k]; if (k <= cut) low += spectrum[k] }
        return if (total <= 0) null else low / total
    }

    /**
     * Lowest local maximum between 25 Hz and 2 kHz that is at most 12 dB below the strongest
     * peak in that range – the "lowest strong tone" (usually the bass line or kick drum).
     */
    fun lowestStrongTone(spectrum: DoubleArray, sampleRate: Int, rangeDb: Double = 12.0): Double? {
        val binHz = sampleRate.toDouble() / ((spectrum.size - 1) * 2)
        val lo = (25.0 / binHz).toInt().coerceAtLeast(2)
        val hi = (2000.0 / binHz).toInt().coerceAtMost(spectrum.size - 2)
        if (hi <= lo) return null
        var maxP = 0.0
        for (k in lo..hi) maxP = max(maxP, spectrum[k])
        if (maxP <= 0) return null
        val threshold = maxP * 10.0.pow(-rangeDb / 10.0)
        for (k in lo..hi) {
            val p = spectrum[k]
            if (p >= threshold && p >= spectrum[k - 1] && p >= spectrum[k + 1]) {
                // parabolic interpolation on the log magnitude for sub-bin accuracy
                val a = ln(spectrum[k - 1] + 1e-20); val b = ln(p + 1e-20); val c = ln(spectrum[k + 1] + 1e-20)
                val denom = a - 2 * b + c
                val offset = if (denom != 0.0) (0.5 * (a - c) / denom).coerceIn(-0.5, 0.5) else 0.0
                return (k + offset) * binHz
            }
        }
        return null
    }

    private val NOTES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

    /** Note name of a frequency, e.g. 55 Hz → "A1". */
    fun noteName(hz: Double): String {
        val midi = (69 + 12 * (ln(hz / 440.0) / ln(2.0))).roundToInt()
        return NOTES[((midi % 12) + 12) % 12] + (midi / 12 - 1)
    }

    /** Root mean square level of a signal in dBFS (for tests and sanity checks). */
    fun rmsDb(x: FloatArray): Double = 10 * log10(x.sumOf { (it * it).toDouble() } / x.size.coerceAtLeast(1))

}

/** Growable ShortArray without boxing. */
private class ShortArrayBuilder {
    private var data = ShortArray(1 shl 16)
    var size = 0; private set
    fun add(v: Short) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }
    operator fun get(i: Int): Short = data[i]
}
