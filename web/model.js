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
export function plan(config, random = Math.random, chosen = null) {
  const cat = catalog[config.guided];
  if (!cat) return null;
  let choices =
    chosen ||
    cat.sections.map((s) => ({
      id: s.id,
      opening: config.mix && config.guided === "guided-meditation" ? Math.floor(random() * s.openings.length) : 0,
    }));
  if (!chosen && config.mix && config.guided === "guided-meditation") {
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
  const min = plan({ guided: id, pause: 0, mix: false }).frames;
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
  pause: pauseForMinutes(id, 10),
  interval: 0,
  mix: false,
  cues: {
    start: [{ sound: "double" }],
    interval: [],
    end: [{ sound: "double" }],
  },
});
export const duration = (c) =>
  c.guided ? plan({ ...c, mix: false }).frames / RATE : c.minutes * 60;
export function initial() {
  const config = timerDefault();
  return {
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
  };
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

export const meditationType = (c) => !c.guided ? "chimes" : c.guided.startsWith("body-scan") ? "body" : "breath";
export const voice = (c) => c.guided?.includes("glen") ? "glen" : c.mix ? "mixed" : "henry";
export function withVoice(c, value) {
  if (voice(c) === value) return c;
  const body = meditationType(c) === "body";
  const id = body ? value === "glen" ? "body-scan-glen-a" : "body-scan-current" : value === "glen" ? "breath-glen-a" : "guided-meditation";
  return { ...guidedDefault(id), pause: pauseForMinutes(id, duration(c) / 60), mix: !body && value === "mixed" };
}
export function withType(c, type) {
  if (meditationType(c) === type) return c;
  if (type === "chimes") {
    const minutes = Math.max(1, Math.min(180, Math.round(duration(c) / 60)));
    return { ...timerDefault(), minutes, interval: defaultInterval(minutes) };
  }
  let narrator = c.guided ? voice(c) : "glen";
  if (type === "body" && narrator === "mixed") narrator = "henry";
  const id = type === "body" ? narrator === "glen" ? "body-scan-glen-a" : "body-scan-current" : narrator === "glen" ? "breath-glen-a" : "guided-meditation";
  return { ...guidedDefault(id), pause: pauseForMinutes(id, duration(c) / 60), mix: narrator === "mixed" };
}
// Current working configurations and explicit saved baselines are independent.
export function migratePresets(state) {
  for (const p of state.presets) p.current ??= clone(p.config);
  const selected = state.presets.find(p => p.id === state.editing);
  if (selected) selected.current = clone(state.config);
  return state;
}
