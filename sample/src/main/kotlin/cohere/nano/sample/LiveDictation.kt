package cohere.nano.sample

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import cohere.nano.CrispBridge
import cohere.nano.LiveTranscript
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Live words: the text appears while you speak, and Nano goes back over it.
 *
 * Nano is not a streaming model (it hears a clip and returns its text), so the
 * words are made live the way LiveTranscript describes:
 *
 * - The Silero voice detector (through sherpa-onnx) listens to the microphone and
 *   closes a stretch of speech at every half-second pause.
 * - At each pause, and every 3 s while someone talks on without one, Nano hears
 *   what is not settled yet. Closed speech is settled once it is 10 s long and ends
 *   a sentence, or 20 s whatever it ends with; the words still being said are only
 *   shown, and replaced at the next hearing.
 * - Settled pieces are heard again together in stretches of up to 30 s, so a word
 *   at the edge of a piece is corrected by the words after it.
 * - At the stop, hearings that have not started are skipped and only the last few
 *   seconds are left to hear.
 *
 * The detector settings are the ones measured with live dictation on a phone
 * (threshold 0.35, 0.5 s of silence closes a stretch, 0.15 s of speech opens one,
 * 20 s at most). Threads: the microphone thread feeds the detector; Nano and the
 * LiveTranscript run on one worker thread.
 */
class LiveDictation(
    private val nano: Long,
    assets: AssetManager,
    private val onText: (text: String, done: Boolean, stats: String) -> Unit,
) : Session {

    private val vad = Vad(
        assets,
        VadModelConfig(
            SileroVadModelConfig(VAD_MODEL, THRESHOLD, MIN_SILENCE_S, MIN_SPEECH_S, WINDOW, MAX_SPEECH_S),
            TenVadModelConfig(), // the library's other detector, unused; the config wants one
            RATE, 1, "cpu", false,
        ),
    )
    private val worker = Executors.newSingleThreadExecutor()
    private var hearMs = 0L
    private var hearings = 0
    private val live = LiveTranscript(hear = { audio ->
        val t = SystemClock.elapsedRealtime()
        val text = CrispBridge.transcribe(nano, audio)
        hearMs += SystemClock.elapsedRealtime() - t
        hearings++
        text
    })

    // Written by the microphone thread, read under the lock by the worker.
    private val lock = Any()
    private var audio = FloatArray(RATE * 60)
    private var size = 0
    private var fed = 0
    private var handedTo = 0 // audio before this has gone to the LiveTranscript as closed speech
    private val closed = ArrayList<FloatArray>()
    private var speaking = false
    private var lastStepAt = 0

    private val stepQueued = AtomicBoolean(false)
    @Volatile private var stopping = false
    @Volatile private var recording = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // the activity asks for the microphone first
    override fun start() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE),
        )
        recording = true
        rec.startRecording()
        thread = Thread {
            val chunk = ShortArray(RATE / 10) // 100 ms
            val floats = FloatArray(chunk.size)
            while (recording) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                for (i in 0 until n) floats[i] = chunk[i] / 32768f
                feed(floats, n)
            }
            rec.stop()
            rec.release()
        }.apply { start() }
    }

    override fun stop() {
        recording = false
        thread?.join()
        finish()
    }

    /** A recorded file through the same path, fed at the pace of speech, as the microphone would. */
    override fun hearAll(pcm: FloatArray) {
        var at = 0
        while (at < pcm.size) {
            val n = minOf(RATE / 10, pcm.size - at)
            feed(pcm.copyOfRange(at, at + n), n)
            at += n
            Thread.sleep(100)
        }
        finish()
    }

    private fun feed(samples: FloatArray, n: Int) {
        val due: Boolean
        synchronized(lock) {
            if (size + n > audio.size) audio = audio.copyOf(maxOf(audio.size * 2, size + n))
            System.arraycopy(samples, 0, audio, size, n)
            size += n
            while (fed + WINDOW <= size) {
                vad.acceptWaveform(audio.copyOfRange(fed, fed + WINDOW))
                fed += WINDOW
            }
            val any = drain()
            speaking = vad.isSpeechDetected()
            due = any || speaking && (size - lastStepAt) * 1000L / RATE >= STEP_EVERY_MS
            if (due) lastStepAt = size
        }
        if (due && stepQueued.compareAndSet(false, true)) worker.execute { step() }
    }

    /**
     * The detector's closed stretches, as recorded: from where the last one was cut
     * to 0.3 s after this one ends, so the pauses between words stay in (Nano reads
     * speech with its pauses cut out worse). A silence of over 2 s before a stretch
     * is left out. Called under the lock.
     */
    private fun drain(): Boolean {
        var any = false
        while (!vad.empty()) {
            val seg = vad.front()
            vad.pop()
            val pad = PAD_MS * RATE / 1000
            val start = maxOf(0, seg.start - pad)
            val end = minOf(seg.start + seg.samples.size + pad, size)
            val from = if (start - handedTo > LONG_SILENCE_MS * RATE / 1000) start else handedTo
            if (end > from) {
                closed.add(audio.copyOfRange(from, end))
                handedTo = end
                any = true
            }
        }
        return any
    }

    /** One hearing, on the worker. */
    private fun step() {
        stepQueued.set(false)
        if (stopping) return // the stop is waiting: only the last hearing matters now
        val talking: FloatArray?
        synchronized(lock) {
            closed.forEach { live.closed(it) }
            closed.clear()
            talking = if (speaking && size > handedTo) audio.copyOfRange(handedTo, size) else null
        }
        live.talking(talking)
        if (live.step()) {
            val seconds = synchronized(lock) { size } / RATE.toDouble()
            onText(live.text(), false, "⚡ live · %.0f s".format(seconds))
        }
    }

    private fun finish() {
        val stoppedAt = SystemClock.elapsedRealtime()
        stopping = true
        val rest: FloatArray?
        val seconds: Double
        synchronized(lock) {
            vad.flush()
            drain()
            rest = if (size > handedTo) audio.copyOfRange(handedTo, size) else null
            seconds = size / RATE.toDouble()
        }
        worker.execute {
            synchronized(lock) {
                closed.forEach { live.closed(it) }
                closed.clear()
            }
            live.talking(rest)
            val text = live.finish()
            vad.release()
            val wait = SystemClock.elapsedRealtime() - stoppedAt
            onText(
                text, true,
                "%.1f s recorded · %d hearings, %.1f s of Nano · ready %.1f s after the stop".format(
                    seconds, hearings, hearMs / 1000.0, wait / 1000.0,
                ),
            )
        }
        worker.shutdown()
    }

    companion object {
        const val RATE = 16_000
        /** In the APK's assets: Silero VAD v5, fetched by the build. */
        const val VAD_MODEL = "silero_vad.onnx"
        const val WINDOW = 512
        const val THRESHOLD = 0.35f
        const val MIN_SILENCE_S = 0.5f
        const val MIN_SPEECH_S = 0.15f
        const val MAX_SPEECH_S = 20f
        const val STEP_EVERY_MS = 3_000L
        const val PAD_MS = 300
        const val LONG_SILENCE_MS = 2_000
    }
}
