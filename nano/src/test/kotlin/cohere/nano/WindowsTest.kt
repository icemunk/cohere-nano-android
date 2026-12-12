package cohere.nano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowsTest {

    private val rate = Windows.RATE

    /** Speech (a loud tone) with silences at the given seconds, [lengthS] long. */
    private fun recording(lengthS: Int, pauses: List<Pair<Double, Double>>): FloatArray =
        FloatArray(lengthS * rate) { i ->
            val t = i.toDouble() / rate
            if (pauses.any { t >= it.first && t < it.second }) 0.0005f
            else (0.3 * Math.sin(2 * Math.PI * 220 * t)).toFloat()
        }

    @Test
    fun shortRecordingIsOneStretch() {
        val pcm = recording(20, listOf(5.0 to 6.0))
        val w = Windows()
        assertTrue(w.add(pcm).isEmpty())
        assertEquals(pcm.size, w.rest().size)
    }

    @Test
    fun cutsAtTheLongestPauseBetween15And30Seconds() {
        // pauses at 10 s (too early), 18 s (short) and 24 s (longest in range)
        val pcm = recording(45, listOf(10.0 to 12.0, 18.0 to 18.4, 24.0 to 25.0))
        val parts = Windows.cut(pcm)
        assertEquals(2, parts.size)
        val firstS = parts[0].size.toDouble() / rate
        assertTrue("cut at $firstS s", firstS in 24.0..25.0)
        assertEquals(pcm.size, parts.sumOf { it.size })
    }

    @Test
    fun noPauseCutsAt30Seconds() {
        val pcm = recording(70, emptyList())
        val parts = Windows.cut(pcm)
        assertEquals(30.0, parts[0].size.toDouble() / rate, 0.05)
        assertTrue(parts.all { it.size <= 30 * rate })
        assertEquals(pcm.size, parts.sumOf { it.size })
    }

    @Test
    fun handsOutStretchesWhileRecording() {
        val pcm = recording(65, listOf(20.0 to 21.0, 45.0 to 46.0))
        val w = Windows()
        val handed = ArrayList<FloatArray>()
        var at = 0
        while (at < pcm.size) {
            val n = minOf(1_600, pcm.size - at) // 100 ms, as a recorder delivers it
            handed += w.add(pcm.copyOfRange(at, at + n))
            at += n
        }
        assertEquals(2, handed.size)
        assertEquals(pcm.size, handed.sumOf { it.size } + w.rest().size)
    }
}
