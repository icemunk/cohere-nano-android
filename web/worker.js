// The engine: CrispASR's own WebAssembly build (bindings/javascript, built by
// scripts/build_web.sh into engine/), driven through its backend-agnostic
// session calls - asrOpen and asrTranscribe - which reach the Cohere backend.
//
// This file is also what the engine's threads load: Emscripten starts each
// thread from the script of the worker that created it, named "em-pthread",
// and the engine starts itself there. Such a thread must not take over onmessage.

importScripts("engine/libwhisper.js");

if (self.name !== "em-pthread") {
  let engine = null;

  self.onmessage = async (e) => {
    const m = e.data;
    try {
      if (m.type === "load") {
        const t = performance.now();
        postMessage({ type: "status", text: "Starting the engine…" });
        engine = await whisper_factory({ locateFile: (f) => "engine/" + f });
        engine.FS_createDataFile("/", "model.gguf", new Uint8Array(m.model), true, false, true);
        const threads = self.crossOriginIsolated ? Math.min(8, navigator.hardwareConcurrency || 4) : 1;
        postMessage({ type: "status", text: "Reading the model…" });
        if (!engine.asrOpen("/model.gguf", "", threads)) throw new Error("the engine could not open the model");
        postMessage({ type: "ready", ms: performance.now() - t, threads });
      }
      if (m.type === "transcribe") {
        const t = performance.now();
        const segments = engine.asrTranscribe(m.pcm, "en");
        const text = Array.from(segments, (s) => s.text || "").join(" ").replace(/\s+/g, " ").trim();
        postMessage({ type: "text", text, ms: performance.now() - t, audioS: m.pcm.length / 16000 });
      }
    } catch (err) {
      postMessage({ type: "error", text: String((err && err.message) || err) });
    }
  };
}
