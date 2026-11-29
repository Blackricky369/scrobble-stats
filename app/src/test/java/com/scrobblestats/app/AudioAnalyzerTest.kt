package com.scrobblestats.app

import com.scrobblestats.app.data.AudioAnalyzer
import com.scrobblestats.app.data.Pcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The preview analysis on synthetic signals with known results. */
class AudioAnalyzerTest {
    private val fs = 44_100

    private fun sine(vararg parts: Pair<Double, Double>, seconds: Double = 10.0) = FloatArray((fs * seconds).toInt()) { i ->
        parts.sumOf { (hz, amp) -> amp * sin(2 * PI * hz * i / fs) }.toFloat()
    }

    @Test fun loudnessOfReferenceSine() {
        // ITU-R BS.1770: a 997 Hz sine at 0 dBFS in one channel reads −3.01 LUFS
        val lufs = AudioAnalyzer.integratedLoudness(Pcm(fs, listOf(sine(997.0 to 1.0))))!!
        assertEquals(-3.01, lufs, 0.1)
        // −20 dB quieter → −23 LUFS (EBU R128 target level)
        val quiet = AudioAnalyzer.integratedLoudness(Pcm(fs, listOf(sine(997.0 to 0.1))))!!
        assertEquals(-23.01, quiet, 0.1)
        // stereo: both channels add up (+3 dB)
        val stereo = AudioAnalyzer.integratedLoudness(Pcm(fs, listOf(sine(997.0 to 0.1), sine(997.0 to 0.1))))!!
        assertEquals(-20.0, stereo, 0.1)
    }

    @Test fun peak() {
        assertEquals(-6.02, AudioAnalyzer.samplePeakDb(listOf(sine(1000.0 to 0.5)))!!, 0.05)
    }

    @Test fun bassShareAndLowestTone() {
        val bass = sine(55.0 to 0.5, 440.0 to 0.25)
        val spectrum = AudioAnalyzer.averagePowerSpectrum(bass, fs)
        val share = AudioAnalyzer.bassShare(spectrum, fs)!!
        assertEquals(0.8, share, 0.03) // power ratio 0.25 : 0.0625
        assertEquals(55.0, AudioAnalyzer.lowestStrongTone(spectrum, fs)!!, 1.5)

        val treble = AudioAnalyzer.averagePowerSpectrum(sine(1000.0 to 0.5), fs)
        assertTrue(AudioAnalyzer.bassShare(treble, fs)!! < 0.01)
        assertEquals(1000.0, AudioAnalyzer.lowestStrongTone(treble, fs)!!, 2.0)

        // a weak sub-bass (−30 dB) is not "strong": the 110 Hz bass line wins
        val weakSub = AudioAnalyzer.averagePowerSpectrum(sine(30.0 to 0.01, 110.0 to 0.5), fs)
        assertEquals(110.0, AudioAnalyzer.lowestStrongTone(weakSub, fs)!!, 1.5)
    }

    @Test fun noteNames() {
        assertEquals("A4", AudioAnalyzer.noteName(440.0))
        assertEquals("A1", AudioAnalyzer.noteName(55.0))
        assertEquals("E1", AudioAnalyzer.noteName(41.2))
        assertEquals("C4", AudioAnalyzer.noteName(261.6))
    }

    @Test fun silenceAndTooShort() {
        val stats = AudioAnalyzer.analyze(Pcm(fs, listOf(FloatArray(fs * 5))))
        assertEquals(null, stats.lufs)
        assertEquals(null, stats.peakDb)
        val short = AudioAnalyzer.analyze(Pcm(fs, listOf(FloatArray(100))))
        assertEquals(null, short.bassShare)
    }
}
