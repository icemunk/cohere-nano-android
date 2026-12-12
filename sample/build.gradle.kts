// The sample app: record, and see the text. Plain Android SDK, no other libraries.
// The engine libraries are not in git: put the two release downloads (or two
// builds of scripts/build_android.sh) in sample/engines/fast and sample/engines/any.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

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

// The engines go into the APK as assets (engines/fast, engines/any); the app copies
// the one this phone's CPU can run into its files on first start.
val engineAssets = tasks.register<Copy>("engineAssets") {
    val fast = file("engines/fast/libcrispasr.so")
    val any = file("engines/any/libcrispasr.so")
    doFirst {
        check(fast.exists() && any.exists()) {
            "Put the engine libraries in sample/engines/fast and sample/engines/any " +
                "(the two release downloads, unzipped) - see sample/README.md"
        }
    }
    from("engines") { include("fast/*.so", "any/*.so") }
    into(layout.projectDirectory.dir("engines-assets/engines"))
}
tasks.named("preBuild") { dependsOn(engineAssets) }
