// The page: the model download (kept in the browser's file storage), the microphone or
// a file as 16 kHz mono, and the engine in a worker (worker.js) so the page
// stays responsive while it works.

const MODEL_URL =
  "https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF/resolve/main/cohere-transcribe-2-nano-q8_0.gguf";
const KEPT = "cohere-transcribe-2-nano-q8_0.gguf";
const KEPT_DONE = KEPT + ".complete";
const $ = (id) => document.getElementById(id);

const worker = new Worker("worker.js");
let ready = false;
let pending = null;

worker.onmessage = (e) => {
  const m = e.data;
  if (m.type === "status") $("getNote").textContent = m.text;
  if (m.type === "ready") {
    ready = true;
    $("getNote").textContent = `Loaded in ${(m.ms / 1000).toFixed(1)} s, ${m.threads} threads. Ready.`;
    $("rec").disabled = false;
    $("pick").disabled = false;
    $("get").disabled = true;
  }
  if (m.type === "text") {
    pending = null;
    $("out").textContent = m.text || "(nothing heard)";
    $("out").classList.remove("note");
    const rtf = m.audioS / (m.ms / 1000);
    $("speed").innerHTML = `<span class="num">${m.audioS.toFixed(1)}</span> s of audio in ` +
      `<span class="num">${(m.ms / 1000).toFixed(1)}</span> s - ${rtf.toFixed(1)}× real time, on this device.`;
    $("rec").disabled = false;
    $("pick").disabled = false;
  }
  if (m.type === "error") {
    $("getNote").innerHTML = `<span class="bad">${m.text}</span>`;
    $("recNote").innerHTML = `<span class="bad">${m.text}</span>`;
  }
};

// ① The model: from the browser's private file storage (OPFS) when it is there, else
// downloaded with a progress bar and written there as it arrives. (The Cache API
// refuses a file this size in Chrome: "Unexpected internal error".)
async function keptModel() {
  try {
    const dir = await navigator.storage.getDirectory();
    await dir.getFileHandle(KEPT_DONE); // written only once the whole file is in
    return await (await dir.getFileHandle(KEPT)).getFile();
  } catch { return null; }
}

$("get").onclick = async () => {
  $("get").disabled = true;
  try {
    let file = await keptModel();
    let bytes;
    if (file) {
      $("getNote").textContent = "Reading the kept model…";
      bytes = await file.arrayBuffer();
    } else {
      $("bar").hidden = false;
      const net = await fetch(MODEL_URL, { mode: "cors" });
      if (!net.ok) throw new Error(`download failed: HTTP ${net.status}`);
      const total = Number(net.headers.get("content-length")) || 504498240;
      let out = null;
      try {
        const dir = await navigator.storage.getDirectory();
        await dir.removeEntry(KEPT_DONE).catch(() => {});
        out = await (await dir.getFileHandle(KEPT, { create: true })).createWritable();
      } catch { out = null; } // no file storage: it works, it just downloads again next time
      const reader = net.body.getReader();
      const parts = [];
      let got = 0;
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        parts.push(value);
        if (out) await out.write(value);
        got += value.length;
        $("bar").value = got / total;
        $("getNote").textContent = `${(got / 1e6).toFixed(0)} of ${(total / 1e6).toFixed(0)} MB`;
      }
      if (out) {
        await out.close();
        await (await navigator.storage.getDirectory()).getFileHandle(KEPT_DONE, { create: true });
      }
      bytes = await new Blob(parts).arrayBuffer();
    }
    $("getNote").textContent = "Loading the model…";
    worker.postMessage({ type: "load", model: bytes }, [bytes]);
  } catch (err) {
    $("get").disabled = false;
    $("getNote").innerHTML = `<span class="bad">${err.message}</span>`;
  }
};

// Any audio the browser can decode, as 16 kHz mono floats.
async function toPcm(arrayBuffer) {
  const ctx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
  const audio = await ctx.decodeAudioData(arrayBuffer);
  const mono = new Float32Array(audio.length);
  for (let c = 0; c < audio.numberOfChannels; c++) {
    const ch = audio.getChannelData(c);
    for (let i = 0; i < ch.length; i++) mono[i] += ch[i] / audio.numberOfChannels;
  }
  ctx.close();
  return mono;
}

function hear(pcm) {
  $("rec").disabled = true;
  $("pick").disabled = true;
  $("out").textContent = "Listening to it…";
  pending = Date.now();
  worker.postMessage({ type: "transcribe", pcm }, [pcm.buffer]);
}

// ② The microphone: tap to start, tap to stop.
let recorder = null;
$("rec").onclick = async () => {
  if (recorder) { recorder.stop(); return; }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    const chunks = [];
    recorder = new MediaRecorder(stream);
    recorder.ondataavailable = (e) => chunks.push(e.data);
    recorder.onstop = async () => {
      stream.getTracks().forEach((t) => t.stop());
      recorder = null;
      $("rec").textContent = "⏺ Record";
      $("recNote").textContent = "";
      hear(await toPcm(await new Blob(chunks).arrayBuffer()));
    };
    recorder.start();
    $("rec").textContent = "⏹ Stop";
    $("recNote").textContent = "Recording - tap Stop when you are done.";
  } catch (err) {
    $("recNote").innerHTML = `<span class="bad">Microphone: ${err.message}</span>`;
  }
};

$("pick").onclick = () => $("file").click();
$("file").onchange = async () => {
  const f = $("file").files[0];
  if (f) hear(await toPcm(await f.arrayBuffer()));
};

if (!self.crossOriginIsolated) {
  $("getNote").textContent = "Note: this page is not cross-origin isolated, so the engine runs on one thread (slower).";
}
