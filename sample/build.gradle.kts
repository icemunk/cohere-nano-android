// The sample app: record, and see the text. Plain Android SDK, no other libraries.
// The engine libraries are not in git; the first build fetches them (below).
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

dependencies {
    implementation(project(":nano"))
}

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
            logger.lifecycle("fetching the $which engine: $url")
            URI(url).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
            val got = MessageDigest.getInstance("SHA-256").digest(zip.readBytes())
                .joinToString("") { "%02x".format(it) }
            check(got == sum) { "$url: SHA-256 is $got, expected $sum - not used" }
            project.copy { from(project.zipTree(zip)); into(dir) }
        }
    }
}

// The engines go into the APK as assets (engines/fast, engines/any); the app copies
// the one this phone's CPU can run into its files on first start.
val engineAssets = tasks.register<Copy>("engineAssets") {
    dependsOn(fetchEngines)
    from("engines") { include("fast/*.so", "any/*.so") }
    into(layout.projectDirectory.dir("engines-assets/engines"))
}
tasks.named("preBuild") { dependsOn(engineAssets) }
