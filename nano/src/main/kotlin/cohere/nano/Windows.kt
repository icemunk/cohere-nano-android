package cohere.nano

/**
 * Cuts a recording, as it comes in, into stretches of at most [maxS] seconds, each
 * cut at the longest pause between [minS] and [maxS] seconds into it.
 *
 * This is the most accurate way found to transcribe a long recording with Nano,
 * which hears at most about 30 s well at once: over 14 real dictations (679 words)
 * it differed from hearing each one whole by 3 words, against 47 for joining the
 * speech between pauses and 14 for settling piece by piece while talking
 * (docs/MEASUREMENTS.md). Cutting while recording means only the last stretch is
 * left to hear when the speaker stops.
 *
 * Feed it 16 kHz mono samples with [add]; it returns each stretch the moment it can
 * be cut. [rest] gives what is left at the stop.
 */
class Windows(private val minS: Int = 15, private val maxS: Int = 30) {

    private var buf = FloatArray(16_000 * 60)
    private var size = 0
    private var start = 0 // the first sample not yet handed out

    /** Adds [samples]; returns the stretches that are now complete, oldest first. */
    fun add(samples: FloatArray, n: Int = samples.size): List<FloatArray> {
        if (size + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + n))
        System.arraycopy(samples, 0, buf, size, n)
        size += n
        val out = ArrayList<FloatArray>()
        while (size - start > maxS * RATE) {
            val cut = start + cutAt(buf, start, start + maxS * RATE)
            out.add(buf.copyOfRange(start, cut))
            start = cut
        }
        return out
    }

    /** What is left after the last complete stretch: the end of the recording. */
    fun rest(): FloatArray = buf.copyOfRange(start, size)

    /** Every sample added so far. */
    fun all(): FloatArray = buf.copyOf(size)

    /** Where to cut [pcm] between [from] and [to]: the middle of the longest pause after [minS] s, as an offset from [from]. */
    private fun cutAt(pcm: FloatArray, from: Int, to: Int): Int {
        val speech = speechFrames(pcm, from, to)
        val lo = minS * RATE / FRAME
        var bestMid = speech.size
        var bestLen = 0
        var f = lo
        while (f < speech.size) {
            if (!speech[f]) {
                var e = f
                while (e < speech.size && !speech[e]) e++
                if (e - f > bestLen) { bestLen = e - f; bestMid = (f + e) / 2 }
                f = e
            } else f++
        }
        return bestMid * FRAME
    }

    companion object {
        const val RATE = 16_000
        private const val FRAME = 480 // 30 ms

        /** All of [pcm] cut the same way: what [add] would hand out, then [rest]. */
        fun cut(pcm: FloatArray, minS: Int = 15, maxS: Int = 30): List<FloatArray> {
            val w = Windows(minS, maxS)
            return w.add(pcm) + listOf(w.rest())
        }

        /** Per 30 ms frame, whether it is speech: louder than three times the quiet floor. */
        internal fun speechFrames(pcm: FloatArray, from: Int, to: Int): BooleanArray {
            val n = (to - from) / FRAME
            val rms = DoubleArray(n) { f ->
                var e = 0.0
                val s = from + f * FRAME
                for (k in s until s + FRAME) e += pcm[k] * pcm[k]
                Math.sqrt(e / FRAME)
            }
            if (n == 0) return BooleanArray(0)
            val sorted = rms.sorted()
            val floor = sorted[n / 10]
            // Also under half the median: in a stretch with no pause at all the "floor"
            // is speech, and without this every frame would count as a pause.
            val threshold = minOf(maxOf(0.01, floor * 3), sorted[n / 2] * 0.5)
            return BooleanArray(n) { rms[it] > threshold }
        }
    }
}
