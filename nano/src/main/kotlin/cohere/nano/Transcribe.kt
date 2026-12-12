package cohere.nano

import java.io.File

/**
 * Transcribes WAV files through the bridge, on the phone, from a shell: proof the
 * engine folder, the bridge and this Kotlin side work together, and a timer.
 *
 *   bench/run_on_phone.sh does the packing and pushing; by hand:
 *   CLASSPATH=nano.dex app_process / cohere.nano.Transcribe ENGINE_DIR MODEL THREADS a.wav [b.wav ...]
 *
 * WAV: 16 kHz, mono, 16-bit PCM. Prints load time, then per file two lines:
 * WHOLE - the file heard in one go (seconds of audio, milliseconds, text), the
 * best Nano can do with the whole context; LIVE - the same file through
 * [LiveTranscript] in 3 s steps, as an app would while somebody speaks ([replay]),
 * with the time the stop took; WINDOWS - the file in stretches of up to 30 s cut at
 * pauses, each heard alone ([windows]), as re-hearing the last half-minute would.
 */
object Transcribe {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 4) {
            System.err.println("usage: Transcribe ENGINE_DIR MODEL THREADS a.wav [b.wav ...]")
            kotlin.system.exitProcess(2)
        }
        val (dir, model, threads) = Triple(args[0], args[1], args[2].toInt())
        CrispBridge.load(dir)?.let { System.err.println(it); kotlin.system.exitProcess(1) }
        var t = System.nanoTime()
        val handle = CrispBridge.open(model, threads)
        if (handle == 0L) { System.err.println("the engine could not open $model"); kotlin.system.exitProcess(1) }
        println("LOAD\t${(System.nanoTime() - t) / 1_000_000} ms")
        for (path in args.drop(3)) {
            val pcm = readWav(File(path))
            t = System.nanoTime()
            val text = CrispBridge.transcribe(handle, pcm)
            println("$path\t${"%.2f".format(pcm.size / 16_000.0)} s\t${(System.nanoTime() - t) / 1_000_000} ms\tWHOLE\t$text")
            val (stopMs, live) = replay(pcm) { CrispBridge.transcribe(handle, it) }
            println("$path\tstop $stopMs ms\tLIVE\t$live")
            t = System.nanoTime()
            val windows = windows(pcm).map { (a, b) -> CrispBridge.transcribe(handle, pcm.copyOfRange(a, b)).trim() }
            println("$path\t${(System.nanoTime() - t) / 1_000_000} ms\tWINDOWS\t${Seams.join(windows.filter { it.isNotBlank() })}")
        }
        CrispBridge.close(handle)
    }

    /**
     * [pcm] as a live dictation: an energy detector stands in for a real one (Silero
     * VAD in an app), closing a stretch of speech after half a second of quiet; a
     * hearing every 3 s, then the stop. The milliseconds the stop took, and the text.
     */
    fun replay(pcm: FloatArray, hear: (FloatArray) -> String): Pair<Long, String> {
        val speech = speechFrames(pcm)
        val live = LiveTranscript(hear, joinMs = if (RAW) 0L else 100L, reviseMs = if (REVISE) 30_000L else 0L, reviseAtStop = System.getenv("STOPREV") == "1")
        var closedTo = 0 // frames
        var at = STEP_FRAMES
        while (at < speech.size) {
            for ((from, to) in stretches(speech, closedTo, at)) {
                if (to + QUIET_FRAMES <= at) {
                    // RAW=1: the recording as it was, the pause before included, not speech alone.
                    val start = if (RAW) minOf(from, maxOf(closedTo - QUIET_FRAMES, 0)) else from
                    live.closed(pcm.copyOfRange(start * FRAME, to * FRAME))
                    closedTo = to + QUIET_FRAMES
                }
            }
            val now = stretches(speech, closedTo, at).firstOrNull()
            live.talking(now?.let { pcm.copyOfRange(it.first * FRAME, at * FRAME) })
            live.step()
            at += STEP_FRAMES
        }
        for ((from, to) in stretches(speech, closedTo, speech.size)) {
            val start = if (RAW) minOf(from, maxOf(closedTo - QUIET_FRAMES, 0)) else from
            live.closed(pcm.copyOfRange(start * FRAME, to * FRAME)); closedTo = to + QUIET_FRAMES
        }
        live.talking(null)
        val t = System.nanoTime()
        val text = live.finish()
        return (System.nanoTime() - t) / 1_000_000 to text
    }

    /**
     * [pcm] cut into stretches of at most [WINDOW_MAX_S] seconds, each at the longest
     * pause between [WINDOW_MIN_S] and [WINDOW_MAX_S] into it: what re-hearing the
     * last half-minute at a time ("revise as you go") would hear. Sample ranges.
     */
    fun windows(pcm: FloatArray): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var at = 0
        for (part in Windows.cut(pcm, WINDOW_MIN_S, WINDOW_MAX_S)) { out.add(at to at + part.size); at += part.size }
        return out
    }

    private const val WINDOW_MIN_S = 15
    private const val WINDOW_MAX_S = 30

    private val RAW = System.getenv("RAW") != "0"
    private val REVISE = System.getenv("REVISE") != "0"

    private const val FRAME = 480 // 30 ms at 16 kHz
    private const val QUIET_FRAMES = 17 // about 0.5 s, the pause a detector closes a stretch at
    private const val STEP_FRAMES = 100 // 3 s

    /** Per 30 ms frame, whether it is speech: louder than three times the quiet floor. */
    private fun speechFrames(pcm: FloatArray): BooleanArray {
        val rms = DoubleArray(pcm.size / FRAME) { f ->
            var e = 0.0
            for (k in f * FRAME until (f + 1) * FRAME) e += pcm[k] * pcm[k]
            Math.sqrt(e / FRAME)
        }
        val floor = rms.sorted().let { it[it.size / 10] }
        val threshold = maxOf(0.01, floor * 3)
        return BooleanArray(rms.size) { rms[it] > threshold }
    }

    /** Runs of speech in frames [from, to), joined across gaps shorter than [QUIET_FRAMES]; at least 0.2 s each. */
    private fun stretches(speech: BooleanArray, from: Int, to: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var start = -1
        var last = -1
        for (f in from until minOf(to, speech.size)) {
            if (!speech[f]) continue
            if (start >= 0 && f - last > QUIET_FRAMES) { out.add(start to last + 1); start = -1 }
            if (start < 0) start = f
            last = f
        }
        if (start >= 0) out.add(start to last + 1)
        return out.filter { it.second - it.first >= 7 }
    }

    /** 16-bit PCM WAV to floats in -1..1. */
    fun readWav(file: File): FloatArray {
        val b = file.readBytes()
        var p = 12
        while (p + 8 <= b.size) {
            val len = (b[p + 4].toInt() and 0xff) or ((b[p + 5].toInt() and 0xff) shl 8) or
                ((b[p + 6].toInt() and 0xff) shl 16) or ((b[p + 7].toInt() and 0xff) shl 24)
            if (String(b, p, 4, Charsets.US_ASCII) == "data") {
                val start = p + 8
                val n = minOf(len, b.size - start) / 2
                return FloatArray(n) { i ->
                    val lo = b[start + 2 * i].toInt() and 0xff
                    val hi = b[start + 2 * i + 1].toInt()
                    ((hi shl 8) or lo).toShort() / 32768f
                }
            }
            p += 8 + len + (len and 1)
        }
        error("no data chunk in $file")
    }
}
