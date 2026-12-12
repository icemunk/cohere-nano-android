package cohere.nano

/**
 * Words while you speak, from a model that gives no word times (Nano).
 *
 * A streaming model writes as it hears. Nano is not one: it hears a clip and
 * returns its text. Re-hearing the whole recording every few seconds shows words
 * live, but the last hearing after the speaker stops is then the whole recording
 * again (44.7 s of speech left a 10.6 s wait on a Snapdragon 8+ Gen 1). So speech
 * is settled as it goes:
 *
 * - Your voice detector reports each stretch of speech it has closed (a pause came
 *   after it) with [closed], and what is being said right now with [talking].
 * - [step] hears the closed speech not yet settled, and settles it once it is at
 *   least [settleMs] long and its text ends a sentence, or [forceMs] long
 *   whatever it ends with. Nano ends every hearing with a full stop, so a sentence
 *   end alone says nothing; waiting for 10 s of speech gives the model whole
 *   sentences and room to punctuate, and leaves a seam every 10-20 s instead of
 *   at every pause. The speech still going on is heard only to show it.
 * - A hearing that is only a stock phrase ("Thank you.") on under 1.5 s of audio
 *   is the model filling silence and is dropped ([Seams.isSilencePhrase]).
 * - [finish] hears what is left - the last few seconds - and settles everything.
 *
 * The settled pieces are joined by [Seams.join], which removes the full stops
 * Nano puts at pauses that were not sentence ends.
 *
 * On the same phone, settling as it goes took a 52.8 s dictation from a 10.6 s
 * wait after the stop to under 2 s.
 *
 * Not thread-safe: call it from one thread (the one that runs the model).
 */
class LiveTranscript(
    /** The model: 16 kHz mono samples in, text out. */
    private val hear: (FloatArray) -> String,
    /** Closed speech at least this long is settled when its text ends a sentence. */
    private val settleMs: Long = 10_000L,
    /** Closed speech at least this long is settled whatever it ends with. */
    private val forceMs: Long = 20_000L,
    /**
     * Silence put between closed stretches when they are heard together. Better:
     * hand [closed] the recording as it was, the pause before each stretch
     * included, and leave this 0 - Nano reads speech with its pauses cut out worse
     * (docs/MEASUREMENTS.md, "Live: pauses and re-hearing").
     */
    private val joinMs: Long = 0L,
    /** Settled pieces are heard again together in stretches up to this long; 0 turns it off. */
    private val reviseMs: Long = 30_000L,
    /** Also hear the unrevised pieces again at the stop: closer to whole, but the stop waits for it. */
    private val reviseAtStop: Boolean = false,
) {
    private val settled = ArrayList<String>()
    private val settledAudio = ArrayList<FloatArray>()
    private var revised = 0
    private val pending = ArrayList<FloatArray>()
    private var talking: FloatArray? = null
    private var current = ""
    private var dropped = ""

    /** A stretch of speech the detector has closed: a pause came after it. */
    fun closed(samples: FloatArray) {
        if (samples.isNotEmpty()) pending.add(samples)
    }

    /** The speech still going on, from the end of the last closed stretch; null when quiet. */
    fun talking(samples: FloatArray?) {
        talking = samples?.takeIf { it.isNotEmpty() }
    }

    /** One hearing. Call every few seconds while the speaker talks. True when the text changed. */
    fun step(): Boolean = hearPending(last = false)

    /** The dictation's text: what is left heard once, everything settled. */
    fun finish(): String {
        talking?.let { pending.add(it) }
        talking = null
        if (!(reviseAtStop && finishTogether())) hearPending(last = true)
        if (reviseAtStop) revise(more = false)
        // A dictation that was nothing but "Okay." is a real one-word dictation.
        return text().ifEmpty { dropped }
    }

    /** Everything written so far: settled, then what is still open. */
    fun text(): String = Seams.join(settled + current)

    private fun hearPending(last: Boolean): Boolean {
        val before = text()
        val closedMs = pending.sumOf { it.size.toLong() } * 1000L / RATE
        val closedText = if (pending.isEmpty()) "" else heard(joined(pending), closedMs)
        val settle = pending.isNotEmpty() && (last ||
            closedText.isNotBlank() && (closedMs >= forceMs || closedMs >= settleMs && Seams.endsSentence(closedText)))
        val talkingText = talking?.let { heard(it, it.size * 1000L / RATE) } ?: ""
        if (settle) {
            if (closedText.isNotBlank()) { settled.add(closedText); settledAudio.add(joined(pending)) }
            pending.clear()
            current = talkingText
            if (!last) revise(more = true)
        } else {
            if (last) pending.clear()
            current = listOf(closedText, talkingText).filter { it.isNotBlank() }.joinToString(" ")
        }
        return text() != before
    }

    /**
     * Settled pieces heard again together: each was heard alone, so a word at its
     * edge was guessed without the words after it. Once the next piece is there and
     * does not fit in [reviseMs] beside them, the pieces before it are heard as one
     * stretch and their text replaced. On 14 real dictations, against hearing each
     * recording whole: pieces alone differed by 47 words in 679, 30 s stretches by 3.
     */
    private fun revise(more: Boolean) {
        if (reviseMs <= 0) return
        while (true) {
            val lengths = settledAudio.drop(revised).map { it.size * 1000L / RATE }
            if (lengths.isEmpty()) return
            var count = 0
            var sum = 0L
            for ((i, ms) in lengths.withIndex()) {
                if (i > 0 && sum + ms > reviseMs) { count = i; break }
                sum += ms
            }
            if (count == 0) { if (more) return; count = lengths.size }
            if (count == 1) { revised++; continue }
            val audio = joined(settledAudio.subList(revised, revised + count).toList())
            val text = heard(audio, audio.size * 1000L / RATE)
            if (text.isBlank()) { revised += count; continue }
            repeat(count) { settled.removeAt(revised); settledAudio.removeAt(revised) }
            settled.add(revised, text)
            settledAudio.add(revised, audio)
            revised++
        }
    }

    /** At the stop: what is left and the unrevised pieces before it heard once, when they fit. */
    private fun finishTogether(): Boolean {
        if (reviseMs <= 0 || pending.isEmpty() || settledAudio.size <= revised) return false
        val parts = settledAudio.drop(revised) + pending
        if (parts.sumOf { it.size.toLong() } * 1000L / RATE > reviseMs) return false
        val audio = joined(parts)
        val text = heard(audio, audio.size * 1000L / RATE)
        if (text.isBlank()) return false
        while (settled.size > revised) { settled.removeAt(revised); settledAudio.removeAt(revised) }
        settled.add(text); settledAudio.add(audio); revised = settled.size
        pending.clear(); current = ""
        return true
    }

    /** What the model heard in [samples], or nothing when it only filled silence. */
    private fun heard(samples: FloatArray, ms: Long): String =
        hear(samples).trim().let { if (Seams.isSilencePhrase(it, ms)) { dropped = it; "" } else it }

    private fun joined(parts: List<FloatArray>): FloatArray {
        if (parts.size == 1) return parts[0]
        val gap = (joinMs * RATE / 1000L).toInt()
        val out = FloatArray(parts.sumOf { it.size } + gap * (parts.size - 1))
        var at = 0
        for ((i, p) in parts.withIndex()) {
            if (i > 0) at += gap
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    companion object {
        /** Nano's sample rate. */
        const val RATE = 16_000
    }
}
