import { routes } from "./studio.js";
import { catalog } from "./catalog.js";
export const RATE = 44100;
export const clone = (x) => JSON.parse(JSON.stringify(x));
export const sounds = [
  ["chime", "Chime"],
  ["double", "Double"],
  ["gong", "Gong"],
  ["bowl", "Bowl"],
  ["wood", "Wood"],
  ["temple", "Temple"],
  ["singing_bowl", "Singing bowl"],
  ["shimmer", "Shimmer"],
  ["chime_a", "Clear chime"],
  ["chime_b", "Small bell"],
  ["double_a", "Clear chime, twice"],
  ["double_b", "Two tones, a fifth apart"],
  ["gong_a", "Bossed gong"],
  ["gong_b", "Great bell"],
  ["bowl_a", "Rin bowl"],
  ["bowl_b", "Crystal bowl"],
  ["wood_a", "Rosewood bar"],
  ["wood_b", "Wooden fish"],
  ["temple_a", "Zen rin"],
  ["temple_b", "Temple bell"],
  ["singing_bowl_a", "Tibetan bowl"],
  ["singing_bowl_b", "Crystal bowl, low"],
  ["shimmer_a", "Open fifths"],
  ["shimmer_b", "Wind-chime sparkle"],
];
export const vibrations = {
  single: [220],
  double: [160, 180, 160],
  triple: [110, 140, 110, 140, 110],
  wave: [180, 240, 300, 300, 240, 180],
};
export function intervals(minutes) {
  const total = minutes * 60,
    step = [5, 10, 15, 30, 60, 120, 180, 300, 600, 900, 1800].reduce((a, b) =>
      Math.abs(a - total / 20) <= Math.abs(b - total / 20) ? a : b,
    );
  return [
    0,
    ...Array.from(
      { length: Math.floor((total * 0.99) / step) },
      (_, i) => (i + 1) * step,
    ).filter((x) => x * 100 >= total),
  ];
}
export const snap = (seconds, minutes) =>
  seconds <= 0
    ? 0
    : intervals(minutes)
        .slice(1)
        .reduce((a, b) =>
          Math.abs(a - seconds) <= Math.abs(b - seconds) ? a : b,
        );
export const defaultInterval = (m) => snap((m * 60) / 5, m);
export const resizeInterval = (s, old, m) =>
  s === defaultInterval(old) ? defaultInterval(m) : snap(s, m);
export const timerDefault = () => ({
  minutes: 10,
  interval: 60,
  guided: null,
  pause: null,
  mix: false,
  cues: {
    start: [{ sound: "double_b" }],
    interval: [
      { sound: "temple" },
      { sound: "wood" },
      { sound: "singing_bowl_a" },
      { sound: "wood_b" },
      { sound: "chime_b" },
      { sound: "chime_a" },
      { sound: "wood_a" },
      { vibration: "double" },
      { sound: "bowl_a" },
      { sound: "temple_a" },
    ],
    end: [{ sound: "double" }],
  },
});
// A linked range uses one take for the introduction, cue and its follow-up.
// These 1-based ranges and frame arithmetic mirror StudioPractice.kt.
const studio = new Map();
for (const [id, key, links] of [
  ["breath-glen-a", "breath", []],
  ["body-scan-glen-a", "body_scan", []],
  ["vision", "vision", [[1,2], [7,8]]],
  ["sound", "sound", [[2,3], [4,6], [7,9]]],
  ["together", "together", [[3,8]]],
  ["one-at-a-time", "one_at_a_time", [[5,7]]],
  ["deep-breath", "deep_breath", []],
]) {
  const a = routes[key + "_a"] ?? routes[key], b = routes[key + "_b"];
  const total = RATE * (id === "body-scan-glen-a" ? 840 : 600);
  const takes = b ? [a, b] : [a];
  const mean = Math.floor(takes.flat().reduce((n, s) => n + s.fixed, 0) / takes.length);
  const step = (a.length - 1) * RATE;
  const last = a.at(-1), tail = last.fixed - last.spans.at(-1).start - last.spans.at(-1).frames;
  studio.set(id, { a, b, links, total, mean: mean-tail, step, nominal: Math.round((total - mean) / step) });
}
export const isStudio = id => studio.has(id);
function silenceFor({total, step, nominal}, fixed, seconds) {
  return seconds < nominal
    ? Math.floor((total - fixed) * seconds / nominal)
    : total - fixed + step * (seconds - nominal);
}
// Keep old checkpoints intact. A new plan has a resolved take, the original
// script positions to skip and a closing ending precisely at the final sample.
const optional = {
  breath: [4,5,6,7], body: [4,5,6,7,10,12,15,16,21,23,24,26],
  vision: [3,5,6,9], sound: [4,6,7,8], together: [2,6,9], "one-at-a-time": [2,3,6,8],
  "deep-breath": [4,7,8,9],
};
export function guidance(c) {
  const full = studio.get(c.guided)?.a.length ?? catalog[c.guided]?.sections.length ?? 0;
  const positions = c.guided === "body-scan" ? [] : optional[meditationType(c)] || [];
  return {full, min:full-positions.length, count:c.sections ?? full, positions};
}
function closing(id, last, short) {
  let spans = last.spans;
  if (short) {
    const eyes = id==="sound" ? routes.sound_a.at(-1).spans[1] :
      ["vision","together","one-at-a-time"].includes(id) ? routes.vision_a.at(-1).spans[1] : null;
    const breath = routes.breath_a.at(-1).spans;
    let start = 0;
    const closingParts = id === "deep-breath" ? last.spans : [eyes,breath[0],breath.at(-1)].filter(Boolean);
    spans = closingParts.map(part => {
      const phrase = {...part,start};
      start += part.frames + RATE;
      return phrase;
    });
  }
  return {...last,spans,fixed:spans.at(-1).start+spans.at(-1).frames};
}
function studioPlan({guided, pause}, random, choices, omit = null) {
  const data = studio.get(guided);
  if (choices == null) {
    const picks = data.a.map(() => !data.b || random() < 0.5 ? "a" : "b");
    for (const [first, last] of data.links) picks.fill(picks[first-1], first-1, last);
    choices = picks.join("");
  }
  if (typeof choices !== "string" || choices.length !== data.a.length || /[^ab]/.test(choices)
      || (!data.b && choices.includes("b"))
      || data.links.some(([i,j]) => new Set(choices.slice(i-1, j)).size !== 1))
    throw Error("Invalid guided checkpoint.");
  const sections = [...choices].map((pick, i) => {
    const section = data[pick][i];
    return omit && i === choices.length-1 ? closing(guided,section,omit.length > 0) : section;
  }).filter((_,i)=>!omit?.includes(i+1));
  const fixed = sections.reduce((n, s) => n + s.fixed, 0);
  const weight = sections.reduce((n, s) => n + s.quiet, 0);
  const silence = omit?.length ? pause * RATE * (sections.length-1) : silenceFor(data, fixed, pause);
  const spans = [];
  let cursor = 0, accumulated = 0;
  for (const s of sections) {
    // At 300 seconds the intermediate product can exceed safe JS integer precision.
    const start = cursor + Number(BigInt(accumulated) * BigInt(silence) / BigInt(weight));
    for (const part of s.spans) spans.push({...part, start: start + part.start});
    cursor += s.fixed;
    accumulated += s.quiet;
  }
  return {version: 3, recording: guided, choices, spans, frames: fixed + silence};
}
function shuffled(values, random) {
  const copy = [...values];
  for (let i=copy.length-1;i>0;i--) {
    const j = Math.floor(random()*(i+1));
    [copy[i],copy[j]] = [copy[j],copy[i]];
  }
  return copy;
}
export function plan(config, random = Math.random, chosen = null) {
  if (!config.guided) return null;
  if (typeof chosen === "string") return studioPlan(config,random,chosen);
  if (Array.isArray(chosen) || config.guided === "body-scan") return legacyPlan(config,random,chosen);
  const {min, full, count, positions} = guidance(config);
  if (!Number.isInteger(count) || count < min || count > full) throw Error("Invalid guidance level.");
  const resolve = isStudio(config.guided) ? studioPlan : legacyPlan;
  const route = chosen ? chosen.route : resolve(config,random).choices;
  const omitted = chosen ? chosen.omitted :
    shuffled(positions,random).slice(0,full-count).sort((a,b)=>a-b);
  if (!route || !Array.isArray(omitted) || omitted.length !== full-count ||
      new Set(omitted).size !== omitted.length || omitted.some(i=>!positions.includes(i)))
    throw Error("Invalid guided checkpoint.");
  const timeline = resolve(config,random,route,omitted);
  return {...timeline, version:4, choices:{route,omitted}};
}

// A single upcoming mix survives slider edits, shortcuts and export. Consume
// only at a fresh Play. Running and restored sessions have their own plan.
export function makePreview(seed = Math.floor(Math.random()*4294967296)) {
  const cache = new Map();
  return c => {
    if (!c.guided) return null;
    const key = [c.guided, c.pause, c.sections, JSON.stringify(c.sharedMix)].join("/");
    if (!cache.has(key)) {
      let x = seed;
      const random = () => ((x = (Math.imul(x,1664525) + 1013904223) >>> 0) / 4294967296);
      if (cache.size >= 100) cache.clear();
      cache.set(key,plan(c,random,c.sharedMix));
    }
    return cache.get(key);
  };
}
// A reload must reveal the same reading as the clock before it closed.
// Only a new Play consumes that reading. The session owns its resolved plan.
export function savedPreview(state, fresh = false) {
  if (fresh || !Number.isInteger(state.previewSeed) ||
      state.previewSeed < 0 || state.previewSeed >= 2**32)
    state.previewSeed = Math.floor(Math.random()*2**32);
  return makePreview(state.previewSeed);
}
export function legacyPlan(config, random = Math.random, chosen = null, omit = null) {
  const cat = catalog[config.guided];
  if (!cat) return null;
  let choices =
    chosen ||
    cat.sections.map((s) => ({
      id: s.id,
      opening: config.guided === "guided-meditation" ? Math.floor(random() * s.openings.length) : 0,
    }));
  if (!chosen && config.guided === "guided-meditation") {
    choices = [choices[0], ...shuffled(choices.slice(1,7), random), ...choices.slice(7)];
  }
  if (!Array.isArray(choices) || choices.length !== cat.sections.length ||
      new Set(choices.map(c=>c.id)).size !== choices.length ||
      choices.some(({id,opening},i) => {
        const s = cat.sections.find(s => s.id === id);
        return !s || !Number.isInteger(opening) || !s.openings[opening] ||
          ((config.guided !== "guided-meditation" || !i || i>6) && id !== cat.sections[i].id);
      })) throw Error("Invalid guided route.");
  let cursor = 0;
  const spans = [];
  const retained = choices.filter(c => !omit?.includes(1+cat.sections.findIndex(s=>s.id===c.id)));
  retained.forEach((c, i) => {
    let s = cat.sections.find((s) => s.id === c.id);
    if (omit && i===retained.length-1) {
      const over = "finish-expanded--over";
      s = omit.length ? {...s, shared:[over], pauses:[RATE],tail:0} :
        {...s,shared:[...s.shared.filter(clip=>clip!==over),over],tail:0};
      if (omit.length) c = {...c,opening:0};
    }
    [s.openings[c.opening], ...s.shared].forEach((clip, j) => {
      spans.push({
        clip: `${cat.folder}/${clip}`,
        start: cursor,
        frames: cat.frames[clip],
      });
      cursor += cat.frames[clip] + (s.pauses[j] || 0);
    });
    cursor += s.tail;
    if (i < retained.length - 1) cursor += config.pause * RATE;
  });
  return {
    version: 2,
    recording: config.guided,
    choices,
    spans,
    frames: cursor,
  };
}
export function pauseForMinutes(id, minutes, preview) {
  if (isStudio(id)) {
    const {total, nominal, step, mean: avg} = studio.get(id), frames = minutes * 60 * RATE;
    const mean = preview?.({guided:id,pause:0})?.frames ?? avg;
    const value = frames < total ? (frames - mean) * nominal / (total - mean)
      : nominal + (frames - total) / step;
    return Math.max(0, Math.min(300, Math.round(value)));
  }
  const min = plan({ guided: id, pause: 0 }, () => 0).frames;
  return Math.max(
    0,
    Math.min(
      300,
      Math.round(
        (minutes * 60 * RATE - min) /
          ((catalog[id].sections.length - 1) * RATE),
      ),
    ),
  );
}
export const guidedDefault = (id) => ({
  ...timerDefault(),
  guided: id,
  pause: pauseForMinutes(id, id === "body-scan-glen-a" ? 14 : 10),
  interval: 0,
  mix: false,
  cues: {
    start: [{ sound: "double" }],
    interval: [],
    end: [{ sound: "double" }],
  },
});

// Links describe only the practice, pause and guidance. The same count can
// omit different passages, so carry those positions and any variable takes.
export function presetHash(c, {route, omitted}) {
  const parts = [1, c.guided, c.pause, [guidance(c).count, ...omitted].join("-")];
  if (c.guided === "guided-meditation") {
    // Henry's Breath shuffles nine sections with two openings apiece.
    const sections = catalog[c.guided].sections;
    parts.push(route.map(({id, opening}) =>
      (sections.findIndex(s=>s.id===id)*2 + opening).toString(36)).join(""));
  } else if (studio.get(c.guided)?.b) parts.push(route);
  return "#preset=" + parts.join(".");
}

export function readPresetHash(hash) {
  if (hash.length > 128) return null;
  const match = /^#preset=1\.([a-z-]+)\.(\d{1,3})\.(\d+(?:-\d+)*)(?:\.([a-z0-9]+))?$/.exec(hash);
  if (!match) return null;
  const [,guided,pause,level,takes] = match;
  if (+pause > 300 || (!isStudio(guided) && !["guided-meditation","body-scan-current"].includes(guided)))
    return null;
  const c = {...guidedDefault(guided), pause:+pause};
  const [count,...omitted] = level.split("-").map(Number);
  if (count !== guidance(c).full) c.sections = count;
  let route = takes;
  if (guided === "guided-meditation") {
    route = Array.from(takes || "", code => {
      const n = parseInt(code,36);
      return {id:catalog[guided].sections[Math.floor(n/2)]?.id, opening:n%2};
    });
  } else if (!studio.get(guided)?.b) {
    route = plan(guidedDefault(guided),()=>0).choices.route;
  }
  c.sharedMix = {route,omitted};
  try {
    // Rebuild solely from bundled recordings, enforcing the same linked
    // sections, required passages and opening order as a saved checkpoint.
    plan(c,Math.random,c.sharedMix);
    return presetHash(c,c.sharedMix) === hash ? c : null;
  } catch {
    return null;
  }
}

export function duration(c) {
  if (!c.guided) return c.minutes * 60;
  if (c.sections != null) return plan(c,()=>0).frames / RATE;
  const data = studio.get(c.guided);
  if (data) return (data.mean + silenceFor(data, data.mean, c.pause)) / RATE;
  return plan(c, () => 0).frames / RATE;
}
const additions = {vision: "Vision", sound: "Sound", together: "Split attention", "one-at-a-time":"One at a Time", "deep-breath":"Deep Breath"};
function addStudioPresets(state) {
  if (!state.studioPresets) {
    for (const [id, name] of Object.entries(additions)) {
      if (!state.presets.some(p => p.id === id))
        state.presets.push({id, name, config: guidedDefault(id)});
    }
    state.studioPresets = true;
  }
  for (const [flag,id] of [["oneAtATime","one-at-a-time"],["deepBreath","deep-breath"]]) {
    if (state[flag]) continue;
    if (!state.presets.some(p=>p.id===id))
      state.presets.push({id, name:additions[id], config:guidedDefault(id)});
    state[flag] = true;
  }
  return state;
}
export function initial() {
  const config = timerDefault();
  return addStudioPresets({
    version: 1,
    config,
    timerConfig: clone(config),
    editing: "default",
    presets: [
      { id: "default", name: "Default", config: clone(config) },
      {
        id: "breath",
        name: "Breath",
        config: guidedDefault("breath-glen-a"),
      },
      { id: "body", name: "Body Scan", config: { ...guidedDefault("body-scan-glen-a"), pause: pauseForMinutes("body-scan-glen-a", 14) } },
    ],
    rotation: { start: -1, interval: -1, end: -1 },
    session: null,
    days: {},
  });
}
export function move(cues, source, index, target, slot) {
  const next = clone(cues);
  const [item] = next[source].splice(index, 1);
  if (!item) return cues;
  if (source === target && slot > index) slot--;
  next[target].splice(slot, 0, item);
  return next;
}
export function nextCue(state, event) {
  const queue = state.config.cues[event];
  if (!queue.length) return null;
  const index = (state.rotation[event] + 1) % queue.length;
  state.rotation[event] = index;
  return queue[index];
}
export const clock = (s) =>
  `${Math.floor(Math.ceil(s) / 60)}:${String(Math.ceil(s) % 60).padStart(2, "0")}`;
export const intervalLabel = (s) =>
  !s
    ? "Off"
    : s < 60
      ? `${s}s`
      : s % 60
        ? `${Math.floor(s / 60)}m ${s % 60}s`
        : `${s / 60}m`;

export function recordPractice(days, seconds, end = Date.now()) {
  let cursor = end - Math.max(0, seconds) * 1000;
  while (cursor < end) {
    const date = new Date(cursor),
      key = `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`,
      next = new Date(
        date.getFullYear(),
        date.getMonth(),
        date.getDate() + 1,
      ).getTime(),
      until = Math.min(end, next);
    const value = (days[key] ??= { seconds: 0, completed: 0 });
    value.seconds += (until - cursor) / 1000;
    cursor = until;
  }
  return days;
}

export function meditationType({guided}) {
  if (!guided) return "chimes";
  if (Object.hasOwn(additions, guided)) return guided;
  return guided.startsWith("body-scan") ? "body" : "breath";
}
export const voice = c => !c.guided || isStudio(c.guided) ? "glen" : "henry";
function recording(type, narrator) {
  if (Object.hasOwn(additions, type)) return type;
  if (type === "body") return narrator === "henry" ? "body-scan-current" : "body-scan-glen-a";
  return narrator === "henry" ? "guided-meditation" : "breath-glen-a";
}
export function withVoice(c, value) {
  if (voice(c) === value || !["body", "breath"].includes(meditationType(c))) return c;
  const id = recording(meditationType(c), value);
  const level = guidance(c);
  if (c.sections != null && level.count < level.full) {
    const value={...guidedDefault(id),sections:level.count,pause:0};
    value.pause=Math.max(0,Math.min(300,Math.round((duration(c)-duration(value))/(level.count-1))));
    return value;
  }
  return { ...guidedDefault(id), pause: pauseForMinutes(id, duration(c) / 60) };
}
export function withType(c, type) {
  if (meditationType(c) === type) return c;
  if (type === "chimes") {
    const minutes = Math.max(1, Math.min(180, Math.round(duration(c) / 60)));
    return { ...timerDefault(), minutes, interval: defaultInterval(minutes) };
  }
  const id = recording(type, voice(c));
  return { ...guidedDefault(id), pause: pauseForMinutes(id, duration(c) / 60) };
}
// A snapshot can only be renamed or deleted. Keep each distinct older
// working copy alongside its saved version, including the selected draft.
export function migratePresets(state) {
  addStudioPresets(state);
  if (state.snapshots) return state;
  const suffix = state.language === "sv" ? " (ändrad)" : " (edited)";
  const drafts = [];
  for (const p of state.presets) {
    if (p.id === "together" && p.name === "Together") p.name = additions.together;
    const current = p.id === state.editing ? state.config : p.current;
    if (current && JSON.stringify(current) !== JSON.stringify(p.config)) {
      const id = crypto.randomUUID();
      drafts.push({id, name:p.name.slice(0,80-suffix.length)+suffix, config:clone(current)});
      if (state.editing === p.id) state.editing = id;
    }
    delete p.current;
  }
  state.presets.push(...drafts);
  state.snapshots = true;
  return state;
}
