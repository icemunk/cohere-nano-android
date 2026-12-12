// crisp_bridge: a small JNI line from an Android app to CrispASR, which runs
// Cohere Transcribe 2.0 Nano.
//
// It links nothing from CrispASR. nativeLoad() dlopens the engine's libraries
// from a folder in dependency order and looks up the six calls it needs, so the
// engine can ship as a download beside the model instead of inside the APK, and
// a missing or broken library comes back as a sentence, not a crash.
//
// The Kotlin class it binds to is set at build time (scripts/build_android.sh
// passes -DCRISP_BRIDGE_CLASS=...), and the natives are registered in
// JNI_OnLoad, so the same source serves any package name.
#include <jni.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef CRISP_BRIDGE_CLASS
#define CRISP_BRIDGE_CLASS "cohere/nano/CrispBridge"
#endif

typedef struct crispasr_session crispasr_session;
typedef struct crispasr_session_result crispasr_session_result;

static crispasr_session* (*p_open)(const char*, int);
static crispasr_session_result* (*p_transcribe)(crispasr_session*, const float*, int, const char*);
static int (*p_n_segments)(crispasr_session_result*);
static const char* (*p_segment_text)(crispasr_session_result*, int);
static void (*p_result_free)(crispasr_session_result*);
static void (*p_close)(crispasr_session*);

// Dependencies first: each later library finds the earlier ones by soname.
static const char* LIBS[] = {
    "libomp.so", "libggml-base.so", "libggml-cpu.so", "libggml.so", "libcrispasr.so",
};

static jstring err(JNIEnv* env, const char* what, const char* detail) {
    char buf[512];
    snprintf(buf, sizeof buf, "%s%s%s", what, detail ? ": " : "", detail ? detail : "");
    return (*env)->NewStringUTF(env, buf);
}

// Null when the engine is ready; otherwise what went wrong.
static jstring nativeLoad(JNIEnv* env, jclass cls, jstring jdir) {
    if (p_open) return NULL;
    const char* dir = (*env)->GetStringUTFChars(env, jdir, NULL);
    void* engine = NULL;
    for (size_t i = 0; i < sizeof LIBS / sizeof LIBS[0]; i++) {
        char path[1024];
        snprintf(path, sizeof path, "%s/%s", dir, LIBS[i]);
        void* h = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
        if (!h) {
            jstring e = err(env, "Could not load the engine", dlerror());
            (*env)->ReleaseStringUTFChars(env, jdir, dir);
            return e;
        }
        engine = h;
    }
    (*env)->ReleaseStringUTFChars(env, jdir, dir);
    p_open = dlsym(engine, "crispasr_session_open");
    p_transcribe = dlsym(engine, "crispasr_session_transcribe_lang");
    p_n_segments = dlsym(engine, "crispasr_session_result_n_segments");
    p_segment_text = dlsym(engine, "crispasr_session_result_segment_text");
    p_result_free = dlsym(engine, "crispasr_session_result_free");
    p_close = dlsym(engine, "crispasr_session_close");
    if (!p_open || !p_transcribe || !p_n_segments || !p_segment_text || !p_result_free || !p_close) {
        p_open = NULL;
        return err(env, "The engine library is missing a call the bridge needs", NULL);
    }
    return NULL;
}

// A session with the model loaded, or 0.
static jlong nativeOpen(JNIEnv* env, jclass cls, jstring jmodel, jint threads) {
    if (!p_open) return 0;
    const char* model = (*env)->GetStringUTFChars(env, jmodel, NULL);
    crispasr_session* s = p_open(model, threads);
    (*env)->ReleaseStringUTFChars(env, jmodel, model);
    return (jlong)(intptr_t)s;
}

// The text of 16 kHz mono float samples; null when the engine gave no result.
static jstring nativeTranscribe(JNIEnv* env, jclass cls, jlong handle, jfloatArray jpcm, jstring jlang) {
    if (!p_transcribe || !handle) return NULL;
    jsize n = (*env)->GetArrayLength(env, jpcm);
    jfloat* pcm = (*env)->GetFloatArrayElements(env, jpcm, NULL);
    const char* lang = (*env)->GetStringUTFChars(env, jlang, NULL);
    crispasr_session_result* r = p_transcribe((crispasr_session*)(intptr_t)handle, pcm, n, lang);
    (*env)->ReleaseStringUTFChars(env, jlang, lang);
    (*env)->ReleaseFloatArrayElements(env, jpcm, pcm, JNI_ABORT);
    if (!r) return NULL;
    size_t cap = 256, len = 0;
    char* text = malloc(cap);
    if (!text) { p_result_free(r); return NULL; }
    text[0] = 0;
    int segments = p_n_segments(r);
    for (int i = 0; i < segments; i++) {
        const char* t = p_segment_text(r, i);
        if (!t) continue;
        size_t add = strlen(t);
        if (len + add + 1 > cap) {
            while (len + add + 1 > cap) cap *= 2;
            char* grown = realloc(text, cap);
            if (!grown) break;
            text = grown;
        }
        memcpy(text + len, t, add + 1);
        len += add;
    }
    p_result_free(r);
    jstring out = (*env)->NewStringUTF(env, text);
    free(text);
    return out;
}

static void nativeClose(JNIEnv* env, jclass cls, jlong handle) {
    if (p_close && handle) p_close((crispasr_session*)(intptr_t)handle);
}

static const JNINativeMethod METHODS[] = {
    {"nativeLoad", "(Ljava/lang/String;)Ljava/lang/String;", (void*)nativeLoad},
    {"nativeOpen", "(Ljava/lang/String;I)J", (void*)nativeOpen},
    {"nativeTranscribe", "(J[FLjava/lang/String;)Ljava/lang/String;", (void*)nativeTranscribe},
    {"nativeClose", "(J)V", (void*)nativeClose},
};

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    JNIEnv* env;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass cls = (*env)->FindClass(env, CRISP_BRIDGE_CLASS);
    if (!cls) return JNI_ERR;
    if ((*env)->RegisterNatives(env, cls, METHODS, sizeof METHODS / sizeof METHODS[0]) != 0) return JNI_ERR;
    return JNI_VERSION_1_6;
}
