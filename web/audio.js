import { RATE, sounds, vibrations, guidance, plan } from "./model.js";
const urls = new Map(),
  buffers = new Map();
export function wavHeader(bytes, rate = RATE, bits = 16) {
  const b = new ArrayBuffer(44),
    v = new DataView(b);
  const text = (n, s) =>
    [...s].forEach((c, i) => v.setUint8(n + i, c.charCodeAt(0)));
  text(0, "RIFF");
  v.setUint32(4, bytes + 36, true);
  text(8, "WAVE");
  text(12, "fmt ");
  v.setUint32(16, 16, true);
  v.setUint16(20, 1, true);
  v.setUint16(22, 1, true);
  v.setUint32(24, rate, true);
  v.setUint32(28, (rate * bits) / 8, true);
  v.setUint16(32, bits / 8, true);
  v.setUint16(34, bits, true);
  text(36, "data");
  v.setUint32(40, bytes, true);
  return b;
}
export function pcm(wav) {
  const v = new DataView(wav);
  for (let n = 12; n + 8 <= v.byteLength; ) {
    const id = String.fromCharCode(...new Uint8Array(wav, n, 4)),
      size = v.getUint32(n + 4, true);
    if (id === "data") return wav.slice(n + 8, n + 8 + size);
    n += 8 + size + (size % 2);
  }
  throw Error("Missing audio samples");
}
async function fetchFile(path) {
  if (!urls.has(path))
    urls.set(
      path,
      fetch(new URL(`audio/${path}`, import.meta.url))
        .then((r) => {
          if (!r.ok) throw Error(`Could not load ${path}`);
          return r.arrayBuffer();
        })
        .catch((e) => {
          urls.delete(path);
          throw e;
        }),
    );
  return urls.get(path);
}
export async function assemble(plan) {
  const clips = await Promise.all(
    plan.spans.map(async (s) => ({
      ...s,
      data: pcm(await fetchFile(s.clip + ".wav")),
    })),
  );
  // Keep the decoded cues, but release source WAVs once the Blob owns its PCM.
  for (const s of clips) urls.delete(s.clip + ".wav");
  const parts = [wavHeader(plan.frames * 2)];
  let cursor = 0;
  for (const s of clips) {
    if (s.data.byteLength !== s.frames * 2)
      throw Error("Approved phrase length mismatch");
    if (s.start > cursor) parts.push(new Uint8Array((s.start - cursor) * 2));
    parts.push(s.data);
    cursor = s.start + s.frames;
  }
  if (cursor < plan.frames)
    parts.push(new Uint8Array((plan.frames - cursor) * 2));
  return new Blob(parts, { type: "audio/wav" });
}
export function silence(seconds) {
  const count = Math.round(seconds * 8000),
    chunk = new Uint8Array(8000 * 60).fill(128),
    parts = [wavHeader(count, 8000, 8)];
  for (let n = 0; n < count; n += chunk.length)
    parts.push(chunk.subarray(0, Math.min(chunk.length, count - n)));
  return new Blob(parts, { type: "audio/wav" });
}
const soundFile = sound => (sound === "double" ? "completion" : sound) +
  (sound.includes("_") && sound !== "singing_bowl" ? ".flac" : ".wav");

// Keep the files used by playback, cue previews and WAV export together.
// A link fixes the reading. Ordinary presets can draw a new take on each
// Play, so include both takes of this practice and its shortened ending.
export function presetAudio(config, checkpoint) {
  if (!config.guided) return sounds.map(([id]) => "audio/" + soundFile(id));
  const files = new Set(["audio/completion.wav"]);
  for (const {sound} of Object.values(config.cues).flat())
    if (sound) files.add("audio/" + soundFile(sound));
  function include(timeline) {
    for (const {clip} of timeline.spans) files.add("audio/" + clip + ".wav");
  }
  if (checkpoint) include(checkpoint);
  if (config.sharedMix) include(plan(config, Math.random, config.sharedMix));
  else {
    const {full,min} = guidance(config);
    for (const take of [0,0.999]) {
      include(plan({...config,sections:full}, () => take));
      if (min < full) include(plan({...config,sections:min}, () => take));
    }
  }
  return [...files].sort();
}

export function allowBackgroundAudio(connection, mobile) {
  if (connection?.saveData || connection?.metered ||
      ["cellular","bluetooth","none"].includes(connection?.type) ||
      ["slow-2g","2g","3g"].includes(connection?.effectiveType)) return false;
  // Some mobile browsers omit the connection type even on cellular data.
  return !mobile || ["ethernet","wifi"].includes(connection?.type);
}

// Save the mix the clock is previewing, without advancing its cue queues.
// Guided boundary bells are at half the sample rate of the spoken passages.
export async function exportAudio(c, rotation, timeline) {
  const rate = 22050;
  if (timeline) {
    const bell = new Int16Array(pcm(await fetchFile("completion.wav")));
    const boundary = new Int16Array(2*bell.length);
    for (let i=0;i<bell.length;i++) {
      boundary[i*2] = bell[i];
      boundary[i*2+1] = (bell[i]+(bell[i+1] ?? bell[i]))/2;
    }
    const audio = await assemble(timeline);
    return new Blob([wavHeader(timeline.frames*2+2*boundary.byteLength),
      boundary, audio.slice(44), boundary],{type:"audio/wav"});
  }
  const clips = new Map();
  async function cue(event,index=0) {
    const list = c.cues[event];
    const sound = list[(rotation[event]+1+index)%list.length]?.sound;
    if (!sound) return new Uint8Array();
    if (!clips.has(sound)) {
      const file = soundFile(sound), bytes = await fetchFile(file);
      if (file.endsWith(".wav")) clips.set(sound,new Uint8Array(pcm(bytes)));
      else {
        const decoder = new OfflineAudioContext(1,1,rate);
        const pcmData = (await decoder.decodeAudioData(bytes.slice(0))).getChannelData(0);
        const samples = Int16Array.from(pcmData, n=>Math.min(32767,Math.max(-32768,Math.round(n*32768))));
        clips.set(sound,new Uint8Array(samples.buffer));
      }
    }
    return clips.get(sound);
  }
  const end = await cue("end"), seconds = c.minutes*60, step = c.interval || seconds;
  const parts = [wavHeader(2*rate*seconds + end.length,rate)];
  const silence = new Blob([new Uint8Array(rate*2*60)]);
  for (let i=0;i<seconds;i+=step) {
    const bell = i===0 ? await cue("start") : await cue("interval",i/step-1);
    const bytes = 2*rate*Math.min(step,seconds-i);
    parts.push(bell.subarray(0,bytes));
    for (let remaining=bytes-bell.length;remaining>0;remaining-=silence.size)
      parts.push(silence.slice(0,remaining));
  }
  return new Blob([...parts,end],{type:"audio/wav"});
}

export class Playback {
  constructor(hooks) {
    this.hooks = hooks;
    this.media = new Audio();
    this.media.preload = "auto";
    this.sources = [];
    this.vibrationTimers = [];
    this.scheduled = [];
    this.generation = 0;
    this.previewId = 0;
    this.media.addEventListener("ended", () => this.complete());
    this.media.addEventListener("error", () => {
      if (this.media.getAttribute("src"))
        this.fail("Playback could not continue. Resume to retry.");
    });
    this.media.addEventListener("pause", () => {
      if (this.active && !this.media.ended && !this.internalPause)
        this.hooks.interrupt("Playback paused. Resume when you’re ready.");
    });
    this.media.addEventListener("waiting", () => {
      if (!this.active) return;
      this.stopSources(true);
      clearTimeout(this.waitingTimer);
      this.waitingTimer = setTimeout(() => {
        if (this.active) this.hooks.interrupt("Audio was interrupted. Resume when you’re ready.");
      }, 2000);
    });
    this.media.addEventListener("playing", () => {
      clearTimeout(this.waitingTimer);
      if (this.active) this.schedule();
    });
  }
  async activate() {
    if (!this.ctx) {
      this.ctx = new AudioContext();
      this.ctx
        .createMediaElementSource(this.media)
        .connect(this.ctx.destination);
      this.ctx.addEventListener("statechange", () => {
        if ((this.active || this.preparing) && this.ctx.state !== "running")
          this.hooks.interrupt(
            "Audio was interrupted. Resume when you’re ready.",
          );
      });
    }
    await this.ctx.resume();
    if (this.ctx.state !== "running")
      throw Error("Audio is unavailable. Tap Play to retry.");
  }
  async buffer(sound) {
    if (!buffers.has(sound)) {
      buffers.set(
        sound,
        fetchFile(soundFile(sound))
          .then((x) => this.ctx.decodeAudioData(x.slice(0)))
          .catch((e) => {
            buffers.delete(sound);
            throw e;
          }),
      );
    }
    return buffers.get(sound);
  }
  async prepareCues(config) {
    await Promise.all(
      [
        ...new Set(
          Object.values(config.cues)
            .flat()
            .map((x) => x.sound)
            .filter(Boolean),
        ),
      ].map((s) => this.buffer(s)),
    );
  }
  stopSources(futureOnly = false) {
    this.previewId++;
    const now = this.ctx?.currentTime || 0;
    this.sources = this.sources.filter((item) => {
      if (futureOnly && item.when < now) return true;
      try {
        item.node.stop();
      } catch {}
      return false;
    });
    this.vibrationTimers.forEach(clearTimeout);
    this.vibrationTimers = [];
    if (!futureOnly) navigator.vibrate?.(0);
    this.scheduled = futureOnly
      ? this.scheduled.filter((x) => x.when < now)
      : [];
  }
  cue(item, when = this.ctx.currentTime, end = Infinity, preview = false) {
    if (!item) return 0;
    let length = 0;
    if (item.sound) {
      const b = buffers.get(item.sound);
      if (b) {
        const resolved = b instanceof AudioBuffer ? b : null;
        if (resolved) {
          const times = [0];
          for (const offset of times) {
            if (when + offset >= end) continue;
            const s = this.ctx.createBufferSource();
            s.buffer = resolved;
            s.connect(this.ctx.destination);
            s.start(when + offset);
            if (end < when + offset + resolved.duration) s.stop(end);
            this.sources.push({ node: s, when });
          }
          length = resolved.duration + (times.at(-1) || 0);
        }
      }
    }
    if (item.vibration) {
      length = Math.max(
        length,
        vibrations[item.vibration].reduce((a, b) => a + b, 0) / 1000,
      );
      if (when <= this.ctx.currentTime + 0.05)
        navigator.vibrate?.(vibrations[item.vibration]);
      else {
        const generation = this.generation;
        this.vibrationTimers.push(
          setTimeout(
            () => {
              if (
                this.active &&
                this.generation === generation &&
                this.ctx.state === "running" &&
                Math.abs(this.ctx.currentTime - when) < 0.75
              )
                navigator.vibrate?.(vibrations[item.vibration]);
            },
            Math.max(0, (when - this.ctx.currentTime) * 1000),
          ),
        );
      }
    }
    this.scheduled.push({ item, when, end, preview });
    return length;
  }
  async resolveBuffers() {
    for (const [key, value] of buffers) buffers.set(key, await value);
  }
  async preview(item) {
    if (item.vibration && !navigator.vibrate) throw Error("Vibration is unavailable in this browser.");
    const id = ++this.previewId;
    await this.activate();
    await this.prepareCues({ cues: { preview: [item] } });
    await this.resolveBuffers();
    if (id !== this.previewId) return 0;
    this.stopSources();
    return this.cue(item);
  }
  async start(session, config, startCue) {
    const token = ++this.generation;
    this.preparing = true;
    await this.activate();
    if (token !== this.generation) return false;
    await this.prepareCues(config);
    await this.resolveBuffers();
    const blob = session.plan
      ? await assemble(session.plan)
      : silence(session.total);
    if (token !== this.generation) return false;
    this.stopSources();
    if (this.url) URL.revokeObjectURL(this.url);
    this.url = URL.createObjectURL(blob);
    this.media.src = this.url;
    await new Promise((resolve, reject) => {
      this.media.onloadedmetadata = resolve;
      this.media.onerror = () =>
        reject(Error("Could not prepare meditation audio."));
      this.media.load();
    });
    if (token !== this.generation) return false;
    this.media.currentTime = Math.min(session.position, session.total);
    this.config = config;
    this.session = session;
    const lead = startCue
      ? this.cue(
          startCue,
          this.ctx.currentTime,
          session.plan
            ? Infinity
            : this.ctx.currentTime + (config.interval || session.total),
        )
      : 0;
    // Guided narration waits for the complete starting cue; timer time begins immediately.
    if (session.plan && lead > 0) {
      this.hooks.preparing?.();
      await new Promise((resolve) => {
        this.leadResolve = resolve;
        const s = this.ctx.createConstantSource();
        s.connect(this.ctx.createGain());
        s.onended = resolve;
        s.start();
        s.stop(this.ctx.currentTime + lead);
        this.sources.push({ node: s, when: this.ctx.currentTime });
      });
    }
    if (token !== this.generation) return false;
    await this.media.play();
    if (token !== this.generation) return false;
    this.preparing = false;
    this.active = true;
    this.schedule(false);
    return true;
  }
  schedule(reset = true) {
    const s = this.session,
      c = this.config;
    if (reset) this.stopSources(true);
    if (!s || c.guided || !c.interval) return;
    const now = this.ctx.currentTime,
      pos = this.media.currentTime;
    let rotation =
      (s.intervalRotation ?? -1) +
      Math.max(0, Math.floor(pos / c.interval) - (s.intervals || 0));
    const first = Math.floor(pos / c.interval) + 1;
    for (let time = first * c.interval; time < s.total; time += c.interval) {
      const queue = c.cues.interval;
      if (!queue.length) break;
      rotation = (rotation + 1) % queue.length;
      const when = now + time - pos;
      this.cue(
        queue[rotation],
        when,
        Math.min(now + s.total - pos, when + c.interval),
      );
    }
  }
  pause() {
    clearTimeout(this.waitingTimer);
    this.active = false;
    this.preparing = false;
    this.generation++;
    this.internalPause = true;
    this.media.pause();
    this.internalPause = false;
    this.stopSources();
    this.leadResolve?.();
    this.leadResolve = null;
    return this.media.currentTime || 0;
  }
  stop() {
    this.pause();
    this.media.removeAttribute("src");
    this.media.load();
    if (this.url) URL.revokeObjectURL(this.url);
    this.url = null;
    this.session = null;
  }
  complete() {
    if (!this.active) return;
    this.active = false;
    this.stopSources();
    this.hooks.complete();
  }
  fail(message) {
    this.hooks.interrupt(message);
  }
  get position() {
    return this.media.currentTime || 0;
  }
}
