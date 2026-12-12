package cohere.nano.sample

/** One dictation, in either mode: [LiveDictation] (words while you speak) or [Dictation] (text per stretch). */
interface Session {
    /** Starts the microphone. */
    fun start()

    /** Stops the microphone and hears what is left; the text arrives with done = true. */
    fun stop()

    /** A recorded file (16 kHz mono) through the same path, for tests. */
    fun hearAll(pcm: FloatArray)
}
