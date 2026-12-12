package cohere.nano.sample

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import cohere.nano.CrispBridge
import cohere.nano.Transcribe
import java.io.File
import kotlin.concurrent.thread

/**
 * One screen: get the model, then tap to record and tap to stop. Two modes, chosen
 * with the mode button and remembered:
 *  - Live words (LiveDictation): the text appears while you speak and Nano goes back
 *    over it; done 1-2 s after you stop.
 *  - Stretches (Dictation): the text appears at each pause, in stretches of up to 30 s;
 *    the most accurate.
 *
 * For a test without the microphone:
 *   adb push a.wav /data/local/tmp/ && adb shell run-as cohere.nano.sample cp /data/local/tmp/a.wav files/
 *   adb shell am start -n cohere.nano.sample/.MainActivity --es wav /data/data/cohere.nano.sample/files/a.wav
 * transcribes that 16 kHz mono 16-bit WAV the same way and logs the text under the tag NanoSample
 * (adb logcat -s NanoSample); --es mode live or --es mode stretches picks the mode (a file is
 * fed at the pace of speech in live mode, so it takes as long as the recording). On a fresh install, --ez download true starts the model download
 * without a tap; add --es wav as well to hear the file once it is in.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var getModel: Button
    private lateinit var record: Button
    private lateinit var text: TextView
    private lateinit var stats: TextView
    private lateinit var copy: Button
    private lateinit var modeButton: Button
    private lateinit var modeNote: TextView

    private var nano = 0L
    private var dictation: Session? = null
    private var live = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildScreen()
        live = intent.getStringExtra("mode")?.let { it != "stretches" }
            ?: getPreferences(MODE_PRIVATE).getBoolean("live", true)
        showMode()
        if (Setup.hasModel(this)) openNano() else showGetModel()
    }

    // ---- getting ready -----------------------------------------------------------

    private fun showGetModel() {
        status.text = "Nano needs its model once: 504 MB from Hugging Face. Best on Wi-Fi."
        getModel.visibility = View.VISIBLE
        getModel.setOnClickListener {
            getModel.isEnabled = false
            bar.visibility = View.VISIBLE
            thread(name = "download") {
                try {
                    val t = System.currentTimeMillis()
                    var shownMb = -1L
                    Setup.downloadModel(this) { got ->
                        val mb = got / 1_000_000
                        if (mb != shownMb) { // once a megabyte, not once a read
                            shownMb = mb
                            runOnUiThread {
                                bar.progress = (got * 1000 / Setup.MODEL_BYTES).toInt()
                                status.text = "Downloading: $mb of ${Setup.MODEL_BYTES / 1_000_000} MB"
                            }
                        }
                    }
                    Log.i(TAG, "model downloaded in ${(System.currentTimeMillis() - t) / 1000} s")
                    runOnUiThread { bar.visibility = View.GONE; getModel.visibility = View.GONE; openNano() }
                } catch (e: Exception) {
                    Log.e(TAG, "download failed", e)
                    runOnUiThread { status.text = "Could not download: ${e.message}"; getModel.isEnabled = true }
                }
            }
        }
        if (intent.getBooleanExtra("download", false)) getModel.performClick() // tests: --ez download true
    }

    private fun openNano() {
        status.text = "Loading Nano…"
        thread(name = "load") {
            val t = System.currentTimeMillis()
            val which = Setup.installEngine(this)
            val dir = Setup.dir(this).path
            val problem = CrispBridge.load(dir)
            if (problem != null) { runOnUiThread { status.text = problem }; return@thread }
            val threads = minOf(6, Runtime.getRuntime().availableProcessors())
            nano = CrispBridge.open(Setup.model(this).path, threads)
            val ms = System.currentTimeMillis() - t
            Log.i(TAG, "loaded: engine $which, $threads threads, ${ms} ms, handle $nano")
            runOnUiThread {
                if (nano == 0L) { status.text = "The engine could not read the model."; return@runOnUiThread }
                status.text = "Ready · $which engine · $threads threads · loaded in %.1f s".format(ms / 1000.0)
                record.isEnabled = true
                intent.getStringExtra("wav")?.let { hearFile(File(it)) }
            }
        }
    }

    // ---- dictating ---------------------------------------------------------------

    private fun toggle() {
        val d = dictation
        if (d != null) {
            record.isEnabled = false
            record.text = "…"
            thread(name = "stop") { d.stop() }
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        text.text = ""
        stats.text = "Listening…"
        dictation = newSession().also { it.start() }
        modeButton.isEnabled = false
        record.text = "⏹  Stop"
        style(record, RED_SOFT)
    }

    private fun show(words: String, done: Boolean, line: String) = runOnUiThread {
        text.text = if (done || words.isEmpty()) words else "$words …"
        stats.text = line
        if (done) {
            Log.i(TAG, "text: $words")
            Log.i(TAG, "stats: $line")
            dictation = null
            record.isEnabled = true
            modeButton.isEnabled = true
            record.text = "⏺  Record"
            style(record, RED)
            copy.visibility = if (words.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun hearFile(file: File) {
        record.isEnabled = false
        stats.text = "Hearing ${file.name}…"
        thread(name = "file") {
            val pcm = try {
                Transcribe.readWav(file)
            } catch (e: Exception) {
                runOnUiThread { stats.text = "Could not read ${file.path}: ${e.message}"; record.isEnabled = true }
                return@thread
            }
            runOnUiThread { modeButton.isEnabled = false }
            newSession().also { dictation = it }.hearAll(pcm)
        }
    }

    private fun newSession(): Session =
        if (live) LiveDictation(nano, assets, ::show) else Dictation(nano, ::show)

    private fun showMode() {
        if (live) {
            modeButton.text = "⚡  Live words  ·  tap to change"
            style(modeButton, AMBER)
            modeNote.text = "Words appear as you speak; Nano goes back over them as you go. Done a second or two after you stop."
        } else {
            modeButton.text = "🎯  Stretches  ·  tap to change"
            style(modeButton, GREEN)
            modeNote.text = "Text appears at each pause, up to 30 s at a time. The most accurate; at the stop the last stretch is heard."
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggle()
        else stats.text = "Nano needs the microphone to hear you."
    }

    override fun onDestroy() {
        if (dictation == null && nano != 0L) CrispBridge.close(nano)
        super.onDestroy()
    }

    // ---- the screen (built in code, so the whole app is these few files) --------

    private fun buildScreen() {
        val pad = dp(16)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(BG)
        }
        column.addView(label("🎙️ Nano Recorder", SKY, 24f, bold = true))
        column.addView(label("Cohere Transcribe 2.0 Nano, on this phone. Nothing leaves it.", DIM, 14f))
        status = label("", GREEN, 14f).also { column.addView(it, gap()) }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; visibility = View.GONE
        }
        column.addView(bar)
        getModel = button("⬇️  Get the model (504 MB)", AMBER).apply { visibility = View.GONE }
        column.addView(getModel, gap())
        modeButton = button("", AMBER).apply {
            setOnClickListener {
                live = !live
                getPreferences(MODE_PRIVATE).edit().putBoolean("live", live).apply()
                showMode()
            }
        }
        column.addView(modeButton, gap())
        modeNote = label("", DIM, 13f).also { column.addView(it) }
        record = button("⏺  Record", RED).apply { isEnabled = false; setOnClickListener { toggle() } }
        column.addView(record, gap())
        stats = label("", VIOLET, 13f).also { column.addView(it, gap()) }
        text = label("", Color.WHITE, 18f).apply { setTextIsSelectable(true) }
        column.addView(text, gap())
        copy = button("📋  Copy", SKY).apply {
            visibility = View.GONE
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Nano", this@MainActivity.text.text))
                stats.text = "Copied."
            }
        }
        column.addView(copy, gap())
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(column) })
        column.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(pad, pad + insets.systemWindowInsetTop, pad, pad + insets.systemWindowInsetBottom)
            insets
        }
    }

    private fun label(s: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextColor(color); textSize = size
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(s: String, color: Int) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        minHeight = dp(56); gravity = Gravity.CENTER
        style(this, color)
    }

    private fun style(b: Button, color: Int) {
        b.setTextColor(color)
        b.background = GradientDrawable().apply {
            setColor(Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)))
            setStroke(dp(2), color); cornerRadius = dp(10).toFloat()
        }
    }

    private fun gap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(12) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "NanoSample"
        private val BG = Color.rgb(11, 13, 18)
        private val DIM = Color.rgb(154, 163, 178)
        private val SKY = Color.rgb(92, 200, 255)
        private val GREEN = Color.rgb(92, 224, 138)
        private val AMBER = Color.rgb(255, 179, 71)
        private val RED = Color.rgb(255, 107, 107)
        private val RED_SOFT = Color.rgb(255, 150, 150)
        private val VIOLET = Color.rgb(180, 140, 255)
    }
}
