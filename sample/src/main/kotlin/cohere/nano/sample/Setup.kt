package cohere.nano.sample

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Getting the engine and the model onto the phone.
 *
 * The engine (CrispASR, about 26 MB) comes in the APK twice: built for the int8
 * matrix instructions of phones from about 2021 on, and for any 64-bit phone. On
 * first start the one this CPU can run is copied into the app's files, beside the
 * model, because the bridge loads the engine from the model's folder.
 *
 * The model (504 MB) is downloaded once from Hugging Face.
 */
object Setup {

    const val MODEL_URL =
        "https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF/resolve/main/cohere-transcribe-2-nano-q8_0.gguf"
    const val MODEL_BYTES = 504_498_240L
    private const val MODEL_NAME = "cohere-transcribe-2-nano-q8_0.gguf"

    fun dir(context: Context): File = File(context.filesDir, "nano").apply { mkdirs() }
    fun model(context: Context): File = File(dir(context), MODEL_NAME)
    fun hasModel(context: Context): Boolean = model(context).length() == MODEL_BYTES

    /**
     * "fast" when the CPU has int8 dot product, int8 matrix multiply and half-precision
     * vector arithmetic (what the fast build was compiled for), else "any". Running the
     * fast build on a CPU without them stops the app with an illegal instruction.
     */
    fun engineFor(cpuinfo: String = readCpuinfo()): String {
        val features = cpuinfo.lineSequence()
            .filter { it.startsWith("Features") }
            .flatMap { it.substringAfter(':').trim().split(' ') }
            .toSet()
        return if (features.containsAll(listOf("asimddp", "i8mm", "asimdhp"))) "fast" else "any"
    }

    private fun readCpuinfo(): String = runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")

    /** Copies this CPU's engine out of the APK, once per install or update. Returns which one. */
    fun installEngine(context: Context): String {
        val which = engineFor()
        val stamp = File(dir(context), "engine.stamp")
        val want = "$which ${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"
        if (stamp.exists() && stamp.readText() == want) return which
        for (name in context.assets.list("engines/$which").orEmpty()) {
            context.assets.open("engines/$which/$name").use { input ->
                File(dir(context), name).outputStream().use { input.copyTo(it) }
            }
        }
        stamp.writeText(want)
        return which
    }

    /** Downloads the model, calling [progress] with bytes so far. Written to a .part file, renamed when whole. */
    fun downloadModel(context: Context, progress: (Long) -> Unit) {
        val part = File(dir(context), "$MODEL_NAME.part")
        val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true // Hugging Face answers with a redirect to its file store
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        try {
            check(conn.responseCode == 200) { "download failed: HTTP ${conn.responseCode}" }
            var got = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        progress(got)
                    }
                }
            }
            check(got == MODEL_BYTES) { "download incomplete: $got of $MODEL_BYTES bytes" }
            check(part.renameTo(model(context))) { "could not keep the model" }
        } finally {
            conn.disconnect()
        }
    }
}
