package cohere.nano

/**
 * The line to CrispASR, the engine that runs Cohere Transcribe 2.0 Nano.
 *
 * The engine is not in the APK. The model's folder holds the model, CrispASR's
 * libraries and `libcrisp_bridge.so` (built by `scripts/build_android.sh`), so an
 * app can offer Nano as a download and a phone that never downloads it pays
 * nothing. [load] picks the bridge up from that folder with `System.load`; the
 * bridge then loads the engine from the same folder.
 *
 * The bridge registers its natives against this class's name. If you move this
 * file to your own package, build the bridge with
 * `BRIDGE_CLASS=your/package/CrispBridge`.
 *
 * One engine per process: once loaded it stays loaded. Sessions are not
 * thread-safe; use one session from one thread at a time.
 */
object CrispBridge {

    @Volatile
    private var ready = false

    /**
     * Loads the bridge at [bridgePath] and the engine from [dir]. Null when ready;
     * otherwise the reason, in words, to show or log.
     */
    @Synchronized
    fun load(dir: String, bridgePath: String = "$dir/libcrisp_bridge.so"): String? {
        if (ready) return null
        try {
            System.load(bridgePath)
        } catch (e: Throwable) {
            return "Could not load the bridge: ${e.message ?: e.javaClass.simpleName}"
        }
        val problem = nativeLoad(dir)
        if (problem == null) ready = true
        return problem
    }

    /**
     * A loaded model, or 0 when the engine could not read it. Six threads was the
     * fastest setting on a Snapdragon 8+ Gen 1 (eight added nothing); see
     * docs/MEASUREMENTS.md.
     */
    fun open(modelPath: String, threads: Int = 6): Long = nativeOpen(modelPath, threads)

    /** The text of 16 kHz mono samples in -1..1. Empty when nothing was heard. */
    fun transcribe(handle: Long, samples: FloatArray, language: String = "en"): String =
        nativeTranscribe(handle, samples, language)?.trim() ?: ""

    fun close(handle: Long) = nativeClose(handle)

    @JvmStatic private external fun nativeLoad(dir: String): String?
    @JvmStatic private external fun nativeOpen(modelPath: String, threads: Int): Long
    @JvmStatic private external fun nativeTranscribe(handle: Long, samples: FloatArray, language: String): String?
    @JvmStatic private external fun nativeClose(handle: Long)
}
