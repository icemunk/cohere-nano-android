// The sample app: record, and see the text. Plain Android SDK plus one library, the
// voice detector for live words (sherpa-onnx). Nothing large is in git: the first
// build fetches the engines, the detector library and its model (below).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "cohere.nano.sample"
    compileSdk = 36
    defaultConfig {
        applicationId = "cohere.nano.sample"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    sourceSets["main"].assets.srcDir("engines-assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes { release { isMinifyEnabled = false } }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// The voice detector for live words: sherpa-onnx's Android library (Apache-2.0) and
// Silero VAD v5 (MIT), the same files the live-dictation measurements were made with.
val sherpaVersion = "1.13.7"
val sherpaAar = file("libs/sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar")
val fetchVad = tasks.register("fetchVad") {
    val vadModel = file("engines-assets/silero_vad.onnx")
    outputs.files(sherpaAar, vadModel)
    doLast {
        fetchChecked(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/${sherpaAar.name}",
            "220d7cb25ac6e57ec34082bc2551ebd7ec7d4d96cbfea520839e208f92347837", sherpaAar,
        )
        fetchChecked(
            "https://huggingface.co/csukuangfj/vad/resolve/fba88cd2e921609e7675c3aaf51e0b9b295da4bc/silero_vad.onnx",
            "a35ebf52fd3ce5f1469b2a36158dba761bc47b973ea3382b3186ca15b1f5af28", vadModel,
        )
    }
}

dependencies {
    implementation(project(":nano"))
    implementation(files(sherpaAar).builtBy(fetchVad))
}

/** Downloads [url] to [to] unless it is there already, and refuses it unless its SHA-256 is [sum]. */
fun fetchChecked(url: String, sum: String, to: File) {
    if (to.exists() && sha256(to) == sum) return
    to.parentFile.mkdirs()
    logger.lifecycle("fetching $url")
    val part = File(to.path + ".part")
    URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
    val got = sha256(part)
    check(got == sum) { "$url: SHA-256 is $got, expected $sum - not used" }
    check(part.renameTo(to) || (to.delete() && part.renameTo(to))) { "could not write $to" }
}

fun sha256(f: File): String = MessageDigest.getInstance("SHA-256").digest(f.readBytes())
    .joinToString("") { "%02x".format(it) }

// The engines: the two release downloads, fetched on the first build and checked
// against their SHA-256 sums, unless sample/engines/fast and sample/engines/any
// already hold them (your own builds of scripts/build_android.sh, for example).
// -PengineUrl=<folder URL> fetches the zips from somewhere else (a mirror, file:///).
val engineRelease = "v1.0"
val engineSums = mapOf(
    "fast" to "d64e82c6e18a36b91f3a89c8fd98f3d74c2238e4ca712c5c158a0ef875defbbf",
    "any" to "968efa6c9c14fbfb3b007b45e6d035f708890f809bc56f04ce6c99a440f7207b",
)
val fetchEngines = tasks.register("fetchEngines") {
    doLast {
        val base = (project.findProperty("engineUrl") as String?)
            ?: "https://github.com/icemunk/cohere-nano-android/releases/download/$engineRelease"
        for ((which, sum) in engineSums) {
            val dir = file("engines/$which")
            if (File(dir, "libcrispasr.so").exists()) continue
            val zip = layout.buildDirectory.file("engine-$which.zip").get().asFile
            zip.parentFile.mkdirs()
            val url = "$base/cohere-nano-engine-arm64-$which.zip"
            fetchChecked(url, sum, zip)
            project.copy { from(project.zipTree(zip)); into(dir) }
        }
    }
}

// The engines go into the APK as assets (engines/fast, engines/any); the app copies
// the one this phone's CPU can run into its files on first start.
val engineAssets = tasks.register<Copy>("engineAssets") {
    dependsOn(fetchEngines, fetchVad)
    from("engines") { include("fast/*.so", "any/*.so") }
    into(layout.projectDirectory.dir("engines-assets/engines"))
}
tasks.named("preBuild") { dependsOn(engineAssets) }
