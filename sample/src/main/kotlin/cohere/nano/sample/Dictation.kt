package cohere.nano.sample

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import cohere.nano.CrispBridge
import cohere.nano.Seams
import cohere.nano.Windows
import java.util.concurrent.Executors

/**
 * Stretches mode, the most accurate: the microphone at 16 kHz, cut into stretches of up to 30 s at
 * pauses as it records (Windows), each stretch heard by Nano on one worker thread
 * while the speaker goes on, and the pieces joined with the seam rules (Seams).
 * At the stop only the last stretch is left to hear.
 *
 * [onText] gets the text so far after every stretch, and the whole text at the end,
 * on the worker thread.
 */
class Dictation(
    private val nano: Long,
    private val onText: (text: String, done: Boolean, stats: String) -> Unit,
) : Session {
    private val worker = Executors.newSingleThreadExecutor()
    private val windows = Windows()
    private val pieces = ArrayList<String>()
    @Volatile private var recording = false
    private var thread: Thread? = null
    private var hearMs = 0L
    @Volatile private var samples = 0L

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

    /** Stops the microphone and hears what is left. [onText] is called with done = true. */
    override fun stop() {
        recording = false
        thread?.join()
        finish()
    }

    /** The same path for samples that are already recorded (a test file). */
    override fun hearAll(pcm: FloatArray) {
        var at = 0
        while (at < pcm.size) {
            val n = minOf(RATE / 10, pcm.size - at)
            feed(pcm.copyOfRange(at, at + n), n)
            at += n
        }
        finish()
    }

    private fun feed(floats: FloatArray, n: Int) {
        samples += n
        for (stretch in windows.add(floats, n)) worker.execute { hear(stretch, done = false) }
    }

    private fun finish() {
        val stoppedAt = SystemClock.elapsedRealtime()
        val rest = windows.rest()
        worker.execute {
            hear(rest, done = true, stoppedAt = stoppedAt)
        }
        worker.shutdown()
    }

    private fun hear(stretch: FloatArray, done: Boolean, stoppedAt: Long = 0L) {
        if (stretch.size >= RATE / 5) { // under 0.2 s is not worth a pass
            val t = SystemClock.elapsedRealtime()
            val text = CrispBridge.transcribe(nano, stretch)
            hearMs += SystemClock.elapsedRealtime() - t
            val ms = stretch.size * 1000L / RATE
            if (text.isNotBlank() && !Seams.isSilencePhrase(text, ms)) pieces.add(text)
        }
        val joined = Seams.join(pieces)
        val stats = if (done) {
            val wait = SystemClock.elapsedRealtime() - stoppedAt
            "%.1f s recorded · heard in %.1f s · ready %.1f s after the stop".format(
                samples / RATE.toDouble(), hearMs / 1000.0, wait / 1000.0,
            )
        } else "%.0f s so far".format(samples / RATE.toDouble())
        onText(joined, done, stats)
    }

    companion object { const val RATE = 16_000 }
}
