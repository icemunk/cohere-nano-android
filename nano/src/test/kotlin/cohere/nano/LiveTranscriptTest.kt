package cohere.nano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fake model: each clip is a run of samples whose value names a phrase. */
class LiveTranscriptTest {

    private val phrases = mapOf(
        1f to "We walked along the river.",
        2f to "and the old bridge",
        3f to "which is nearly finished.",
        5f to "Thank you.",
    )
    private val heardSeconds = ArrayList<Double>()

    private fun words(samples: FloatArray): String {
        heardSeconds.add(samples.size / 16_000.0)
        return samples.filter { it != 0f }.distinct().joinToString(" ") { phrases[it] ?: "?" }
    }

    /** Like Nano: every clip comes back capitalised and ending with a full stop. */
    private fun nano(samples: FloatArray): String = words(samples).let { text ->
        if (text.isEmpty()) text
        else text.replaceFirstChar { it.uppercaseChar() } + if (Seams.endsSentence(text)) "" else "."
    }

    private fun clip(phrase: Float, seconds: Double) = FloatArray((seconds * 16_000).toInt()) { phrase }

    @Test
    fun `speech settles once it is long enough, so the stop hears only the last few seconds`() {
        val live = LiveTranscript(::nano, settleMs = 3_000)
        live.closed(clip(1f, 3.0))
        live.talking(clip(2f, 2.0))
        assertTrue(live.step())
        assertEquals("We walked along the river and the old bridge.", live.text())
        live.closed(clip(2f, 2.5))
        live.talking(null)
        live.step()
        heardSeconds.clear()
        live.talking(clip(3f, 2.0))
        assertEquals("We walked along the river and the old bridge which is nearly finished.", live.finish())
        assertEquals("the stop hears the short open stretch and the last words, nothing settled",
            1, heardSeconds.size)
        assertEquals(4.5, heardSeconds[0], 0.01)
    }

    @Test
    fun `a long run with no sentence end is settled once it passes the limit`() {
        val live = LiveTranscript(::words, settleMs = 4_000, forceMs = 8_000)
        live.closed(clip(2f, 9.0))
        live.step()
        heardSeconds.clear()
        live.closed(clip(3f, 1.0))
        assertEquals("and the old bridge which is nearly finished.", live.finish())
        assertEquals(listOf(1.0), heardSeconds)
    }

    @Test
    fun `a short run with no sentence end stays open and is heard again`() {
        val live = LiveTranscript(::words, settleMs = 4_000, forceMs = 8_000)
        live.closed(clip(2f, 3.0))
        live.step()
        heardSeconds.clear()
        live.closed(clip(3f, 1.0))
        assertEquals("and the old bridge which is nearly finished.", live.finish())
        assertEquals("the open 3 s and the new 1 s, heard together", 1, heardSeconds.size)
        assertEquals(4.0, heardSeconds[0], 0.01)
    }

    @Test
    fun `a breath that comes back as Thank you is dropped, the words around it kept`() {
        val live = LiveTranscript(::nano, settleMs = 3_000)
        live.closed(clip(1f, 3.0))
        live.talking(clip(5f, 0.6))
        live.step()
        assertEquals("We walked along the river.", live.text())
        live.talking(null)
        live.closed(clip(3f, 2.0))
        assertEquals("We walked along the river which is nearly finished.", live.finish())
    }

    @Test
    fun `a dictation that is only a stock phrase is kept`() {
        val live = LiveTranscript(::nano)
        live.closed(clip(5f, 0.6))
        assertEquals("Thank you.", live.finish())
    }

    @Test
    fun `nothing heard gives nothing`() {
        val live = LiveTranscript(::nano)
        assertFalse(live.step())
        assertEquals("", live.finish())
    }

    @Test
    fun `settled pieces are heard again together once the next one does not fit beside them`() {
        val live = LiveTranscript(::nano, settleMs = 2_000, reviseMs = 6_000)
        live.closed(clip(2f, 2.5)); live.step()             // piece 1 settles: 2.5 s
        live.closed(clip(3f, 2.5)); live.step()             // piece 2 settles: 5.0 s together, still room
        heardSeconds.clear()
        live.closed(clip(1f, 2.5)); live.step()             // piece 3 does not fit beside them
        assertEquals("piece 3, then pieces 1 and 2 again as one stretch", listOf(2.5, 5.0), heardSeconds)
        assertEquals("And the old bridge which is nearly finished. We walked along the river.", live.text())
    }

    @Test
    fun `re-hearing can be turned off`() {
        val live = LiveTranscript(::nano, settleMs = 2_000, reviseMs = 0)
        live.closed(clip(1f, 2.5)); live.step()
        live.closed(clip(2f, 2.5)); live.step()
        heardSeconds.clear()
        live.closed(clip(3f, 2.5)); live.step()
        assertEquals(listOf(2.5), heardSeconds)
    }
}
