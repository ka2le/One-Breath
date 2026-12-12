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
]) {
  const a = routes[key + "_a"], b = routes[key + "_b"];
  const total = RATE * (id === "body-scan-glen-a" ? 840 : 600);
  const mean = Math.floor([...a, ...b].reduce((n, s) => n + s.fixed, 0) / 2);
  const step = (a.length - 1) * RATE;
  studio.set(id, { a, b, links, total, mean, step, nominal: Math.round((total - mean) / step) });
}
export const isStudio = id => studio.has(id);
function silenceFor({total, step, nominal}, fixed, seconds) {
  return seconds < nominal
    ? Math.floor((total - fixed) * seconds / nominal)
    : total - fixed + step * (seconds - nominal);
}
function studioPlan({guided, pause}, random, choices) {
  const data = studio.get(guided);
  if (choices == null) {
    const picks = data.a.map(() => random() < 0.5 ? "a" : "b");
    for (const [first, last] of data.links) picks.fill(picks[first-1], first-1, last);
    choices = picks.join("");
  }
  if (typeof choices !== "string" || choices.length !== data.a.length || /[^ab]/.test(choices)
      || data.links.some(([i,j]) => new Set(choices.slice(i-1, j)).size !== 1))
    throw Error("Invalid guided checkpoint.");
  const sections = [...choices].map((pick, i) => data[pick][i]);
  const fixed = sections.reduce((n, s) => n + s.fixed, 0);
  const weight = sections.reduce((n, s) => n + s.quiet, 0);
  const silence = silenceFor(data, fixed, pause);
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
export function plan(config, random = Math.random, chosen = null) {
  // Existing Glen checkpoints carry a v2 array of section choices.
  if (isStudio(config.guided) && !Array.isArray(chosen))
    return studioPlan(config, random, chosen);
  return legacyPlan(config, random, chosen);
}
export function legacyPlan(config, random = Math.random, chosen = null) {
  const cat = catalog[config.guided];
  if (!cat) return null;
  let choices =
    chosen ||
    cat.sections.map((s) => ({
      id: s.id,
      opening: config.guided === "guided-meditation" ? Math.floor(random() * s.openings.length) : 0,
    }));
  if (!chosen && config.guided === "guided-meditation") {
    let middle = choices.slice(1, 7);
    for (let i = middle.length - 1; i > 0; i--) {
      let j = Math.floor(random() * (i + 1));
      [middle[i], middle[j]] = [middle[j], middle[i]];
    }
    choices = [choices[0], ...middle, ...choices.slice(7)];
  }
  let cursor = 0;
  const spans = [];
  choices.forEach((c, i) => {
    const s = cat.sections.find((s) => s.id === c.id);
    [s.openings[c.opening], ...s.shared].forEach((clip, j) => {
      spans.push({
        clip: `${cat.folder}/${clip}`,
        start: cursor,
        frames: cat.frames[clip],
      });
      cursor += cat.frames[clip] + (s.pauses[j] || 0);
    });
    cursor += s.tail;
    if (i < choices.length - 1) cursor += config.pause * RATE;
  });
  return {
    version: 2,
    recording: config.guided,
    choices,
    spans,
    frames: cursor,
  };
}
export function pauseForMinutes(id, minutes) {
  if (isStudio(id)) {
    const {total, nominal, step, mean} = studio.get(id), frames = minutes * 60 * RATE;
    const value = frames < total ? (frames - mean) * nominal / (total - mean)
      : nominal + (frames - total) / step;
    return Math.max(0, Math.min(300, Math.round(value)));
  }
  const min = legacyPlan({ guided: id, pause: 0 }, () => 0).frames;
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
export function duration(c) {
  if (!c.guided) return c.minutes * 60;
  const data = studio.get(c.guided);
  if (data) return (data.mean + silenceFor(data, data.mean, c.pause)) / RATE;
  return legacyPlan(c, () => 0).frames / RATE;
}
const additions = {vision: "Vision", sound: "Sound", together: "Together"};
function addStudioPresets(state) {
  if (!state.studioPresets) {
    for (const [id, name] of Object.entries(additions)) {
      if (!state.presets.some(p => p.id === id))
        state.presets.push({id, name, config: guidedDefault(id)});
    }
    state.studioPresets = true;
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
// Current working configurations and explicit saved baselines are independent.
export function migratePresets(state) {
  addStudioPresets(state);
  for (const p of state.presets) p.current ??= clone(p.config);
  const selected = state.presets.find(p => p.id === state.editing);
  if (selected) selected.current = clone(state.config);
  return state;
}
