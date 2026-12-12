package cohere.nano

/**
 * Joining the pieces of a dictation that Nano heard one at a time.
 *
 * Nano, like most attention models, punctuates every clip it hears as if it were
 * a whole utterance: each piece ends with a full stop and the next begins with a
 * capital. Heard in pieces at each pause, "We walked along the river and the
 * old bridge" comes back as "We walked along the river and. The old bridge".
 *
 * Pause length cannot tell a real sentence end from a cut one. In the dictations
 * this was tuned on, mid-sentence pauses ran to 2.6, 3.2 and 5.9 s against about
 * 1.1 s at a sentence end (faster-whisper word times over five recordings). So
 * each seam is judged by its words instead.
 */
object Seams {

    /** Words a spoken sentence does not end on. */
    private val DANGLING = setOf(
        "a", "an", "the", "and", "or", "nor", "but", "that", "which", "who", "whose",
        "whom", "to", "of", "in", "on", "at", "for", "with", "from", "by", "about",
        "into", "onto", "than", "as", "if", "because", "my", "your", "our", "their",
        "his", "her", "its", "i", "i'm", "we're", "you're", "they're", "it's", "is",
        "are", "was", "were", "am", "be", "very", "really", "some", "any", "every",
        "although", "unless", "whether",
    )

    /** Words that carry a sentence on and seldom start one in dictation. */
    private val CONTINUING = setOf(
        "and", "or", "nor", "on", "in", "at", "of", "to", "for", "with", "from", "by",
        "about", "than", "through", "into", "onto", "which", "whom", "whose", "rather",
    )

    private fun bare(word: String): String =
        word.lowercase().trim { !it.isLetterOrDigit() && it != '\'' }

    /**
     * What a model like Nano says for a breath, a bump or a pause with no words in
     * it: stock phrases learned from subtitles. Only ever dropped when they are the
     * whole of a short hearing ([isSilencePhrase]), so the same words inside real
     * speech are kept.
     */
    private val SILENCE_PHRASES = setOf(
        "thank you", "thank you very much", "thanks", "thanks for watching",
        "thank you for watching", "bye", "you", "yeah", "okay", "so", "um", "uh", "hmm",
    )

    /**
     * Whether a hearing of [speechMs] of audio that came back as [text] is the
     * model filling silence: the whole text is a stock phrase and the audio was
     * under [maxMs]. A real "yeah" said alone is lost only when it is the whole of
     * a stretch the detector closed on its own, under that length.
     */
    fun isSilencePhrase(text: String, speechMs: Long, maxMs: Long = 1_500L): Boolean =
        speechMs < maxMs && text.lowercase().trim { !it.isLetterOrDigit() }
            .replace(Regex("[^a-z' ]"), "").replace(Regex(" +"), " ") in SILENCE_PHRASES

    /** Whether [text] ends a sentence: a full stop, question mark or exclamation. */
    fun endsSentence(text: String): Boolean {
        val t = text.trim()
        return t.endsWith(".") || t.endsWith("?") || t.endsWith("!")
    }

    /**
     * [pieces] joined into one text. At each seam where the piece before ends with
     * a full stop, and either ends on a word a sentence does not end on or the
     * piece after starts with one that carries a sentence on, the full stop goes
     * and the capital is lowered - unless the word is "I", has a capital inside it
     * ("YouTube"), or the next word is capitalised too ("New York"). A piece that
     * starts in lower case always joins, and so does a piece before it that ends
     * in "...": Nano writes a pause mid-thought as "we could make... Pasta". A
     * question mark or an exclamation is the speaker's and stays.
     */
    fun join(pieces: List<String>): String {
        val out = StringBuilder()
        for (raw in pieces) {
            val piece = raw.trim()
            if (piece.isEmpty()) continue
            if (out.isEmpty()) { out.append(piece); continue }
            val words = piece.split(' ')
            val before = out.trimEnd()
            val lastWord = before.substring(before.lastIndexOf(' ') + 1)
            val ellipsis = before.endsWith("...") || before.endsWith("\u2026")
            val stop = before.endsWith(".") && !ellipsis
            val startsLower = words[0].firstOrNull()?.isLowerCase() == true
            // A trailing "..." at a seam is the speaker pausing mid-thought, and a
            // piece starting in lower case is the same sentence carrying on.
            val cut = ellipsis || ((stop) &&
                (startsLower || bare(lastWord) in DANGLING || bare(words[0]) in CONTINUING))
            if (!cut) { out.append(' ').append(piece); continue }
            out.setLength(before.length - if (before.endsWith("...")) 3 else 1)
            while (out.isNotEmpty() && (out.last() == ',' || out.last() == ' ')) out.setLength(out.length - 1)
            val first = words[0]
            val keepCapital = bare(first).let { it == "i" || it.startsWith("i'") } ||
                first.drop(1).any { it.isUpperCase() } ||
                words.getOrNull(1)?.firstOrNull()?.isUpperCase() == true
            val lowered = if (keepCapital) first else first.replaceFirstChar { it.lowercaseChar() }
            out.append(' ').append(lowered)
            if (words.size > 1) out.append(' ').append(words.drop(1).joinToString(" "))
        }
        return out.toString()
    }
}
