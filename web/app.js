import {today, pad, prepareJournal, sessions, period, stats, offset, register, undo, due, newReminder} from "./journal.js";
import {t, setLanguage, displayName} from "./language.js";
import {grass} from "./grass.js";
import {
  clone,
  meditationType, voice, withType, withVoice, migratePresets,
  initial, isStudio, legacyPlan,
  plan,
  duration,
  pauseForMinutes,
  intervals,
  resizeInterval,
  intervalLabel,
  clock,
  sounds,
  vibrations,
  move,
  nextCue,
  RATE,
  recordPractice,
} from "./model.js";
import { Playback } from "./audio.js";
const $ = (s) => document.querySelector(s),
  key = "one-breath.meditation.v1";
let state;
try {
  state = JSON.parse(localStorage.getItem(key));
  if (
    state?.version !== 1 ||
    !state.config?.cues ||
    !Array.isArray(state.presets)
  )
    state = null;
} catch {}
state ??= initial();

if (
  state.session?.status === "running" ||
  state.session?.status === "preparing"
)
  state.session.status = "paused";
let message = state.session
    ? "Session restored paused. Resume when you’re ready."
    : "",
  sheetType = null,
  deletion = state.deletion || null,
  picker = null,
  queueScroll = 0,
  preview = null,
  reorder = null,
  toastTimer,
  preparing = false;
const paths = {
  history: "M5 19v-6 M12 19V5 M19 19V9",
  meditate: "M6 21L14 10M14 10l-3-5M14 10l-1-6M14 10l1-7M14 10l4-6M14 10l6-4M14 10l6-1M14 10l6 1",
  forward: "M9 5l7 7-7 7",
  next: "M5 12h14M12 5l7 7-7 7",
  back: "M19 12H5M12 5l-7 7 7 7",
  play: "M9 5l11 7-11 7z",
  pause: "M8 5v14M16 5v14",
  stop: "M6 6h12v12H6z",
  edit: "M4 20l4-1L20 7l-4-4L4 15zM13 6l4 4",
  reset: "M4 10a8 8 0 1 1 1 8M4 4v6h6",
  close: "M6 6l12 12M18 6L6 18",
  settings:
    "M9 3h6l1 3 3 1 2 5-2 5-3 1-1 3H9l-1-3-3-1-2-5 2-5 3-1zM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0",
  presets: "M6 3h12v18l-6-4-6 4z",
  bell: "M5 17h14l-2-3V9a5 5 0 0 0-10 0v5zM10 21h4",
  mute: "M4 4l16 16M5 17h10M7 10v4l-2 3M17 13V9a5 5 0 0 0-8-4",
  info: "M12 11v6M12 7v1M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0",
  add: "M12 5v14M5 12h14",
  save: "M5 3h12l4 4v14H3V3zM7 3v6h10V3M7 21v-8h10v8",
  check: "M5 12l4 4L20 5",
  grip: "M8 5v.1M16 5v.1M8 12v.1M16 12v.1M8 19v.1M16 19v.1",
  fullscreen: "M3 9V3h6M15 3h6v6M21 15v6h-6M9 21H3v-6",
  exit: "M9 3v6H3M21 9h-6V3M15 21v-6h6M3 15h6v6",
  sound: "M3 10h4l5-5v14l-5-5H3zM16 8a6 6 0 0 1 0 8M19 5a10 10 0 0 1 0 14",
  vibrate: "M8 4h8v16H8zM4 7l-2 5 2 5M20 7l2 5-2 5",
  up: "M5 15l7-7 7 7",
  down: "M5 9l7 7 7-7",
  download: "M12 3v12M7 10l5 5 5-5M4 17v4h16v-4",
  upload: "M12 16V4M7 9l5-5 5 5M4 17v4h16v-4",
};
const settingsArt =
  '<circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none"/>' +
  Array.from({ length: 12 }, (_, i) => {
    const a = (i * Math.PI) / 6,
      x = Math.cos(a),
      y = Math.sin(a);
    return `<path d="M${12 + 3.6 * x} ${12 + 3.6 * y}L${12 + 8.2 * x} ${12 + 8.2 * y}" stroke-width="1.2"/><circle cx="${12 + 9.6 * x}" cy="${12 + 9.6 * y}" r="1.35" fill="currentColor" stroke="none"/>`;
  }).join("");
export const icon = (name) =>
  name === "settings"
    ? `<svg viewBox="0 0 24 24" aria-hidden="true">${settingsArt}</svg>`
    : `<svg viewBox="0 0 24 24" aria-hidden="true"><path ${name === "play" || name === "stop" ? 'fill="currentColor" stroke="none"' : ""} d="${paths[name] || paths.info}"/></svg>`;
const escape = (s) =>
  String(s).replace(
    /[&<>"']/g,
    (c) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[
        c
      ],
  );
const iconButton = (name, label, attrs = "") =>
  `<button class="icon" aria-label="${escape(t(label))}" data-tip="${escape(t(label))}" ${attrs}>${icon(name)}</button>`;
function save() {
  const selected = state.presets.find(p => p.id === state.editing);
  if (selected) selected.current = clone(state.config);
  try {
    localStorage.setItem(key, JSON.stringify(state));
  } catch {
    notify(
      "Local storage is unavailable. Keep this page open or export a backup.",
    );
  }
}
function notify(text) {
  text = t(text);
  const inSheet = $("#sheet").open;
  $("#sheet-status").hidden = !inSheet;
  $("#sheet-status").textContent = inSheet ? text : "";
  $("#toast").textContent = inSheet ? "" : text;
  $("#toast").style.display = inSheet ? "none" : "block";
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    $("#toast").style.display = "none";
    $("#sheet-status").hidden = true;
  }, 4500);
}
function editable() {
  return !["running", "preparing"].includes(state.session?.status);
}
function changed(mutator) {
  if (!editable()) return;
  const before = JSON.stringify(state.config);
  mutator(state.config);
  if (JSON.stringify(state.config) !== before) {
    if (state.session) {
      engine.stop();
      state.session = null;
      preparing = false;
      message = "";
    }
    if (!state.config.guided) state.timerConfig = clone(state.config);
    save();
    render();
  }
}
function title() {
  return displayName(state.presets.find(p => p.id === state.editing));
}
function pickCue(event) {
  return nextCue(state, event);
}
function complete() {
  const session = state.session;
  if (!session) return;
  checkpoint();
  const day = today();
  const total = (state.days[day] ??= { seconds: 0, completed: 0 });
  total.completed++;
  const cue = pickCue("end");
  state.session = null;
  preparing = false;
  message = "";
  save();
  render();
  engine.cue(cue);
  releaseWake();
}
const engine = new Playback({
  complete,
  interrupt: (text) => {
    if (
      state.session &&
      ["running", "preparing"].includes(state.session.status)
    )
      pause(text);
  },
  preparing: () => {
    preparing = true;
    render();
  },
});
async function wake() {
  try {
    if ("wakeLock" in navigator)
      engine.wake = await navigator.wakeLock.request("screen");
  } catch {}
}
function releaseWake() {
  engine.wake?.release();
  engine.wake = null;
}
function checkpoint() {
  const s = state.session;
  if (!s) return;
  if (s.status === "running") {
    const position = engine.position,
      delta = Math.max(0, position - (s.accounted || 0));
    if (delta) {
      recordPractice(state.days, delta);
      s.accounted = position;
    }
    s.position = position;
    const reached = state.config.interval
      ? Math.floor(Math.min(position, s.total - 0.001) / state.config.interval)
      : 0;
    const count = Math.max(0, reached - (s.intervals || 0));
    const queue = state.config.cues.interval;
    if (queue.length && count) {
      s.intervalRotation = ((s.intervalRotation ?? -1) + count) % queue.length;
      state.rotation.interval = s.intervalRotation;
    }
    s.intervals = reached;
  }
  save();
}
async function start() {
  if (preparing) return;
  message = "";
  if (state.session?.status === "running") return;
  const fresh = !state.session;
  if (fresh) {
    const resolved = plan(state.config);
    state.session = {
      id: crypto.randomUUID(),
      status: "preparing",
      total: resolved ? resolved.frames / RATE : duration(state.config),
      position: 0,
      accounted: 0,
      plan: resolved,
      intervals: 0,
      intervalRotation: state.rotation.interval,
    };
  } else state.session.status = "preparing";
  preparing = true;
  save();
  render();
  const session = state.session;
  try {
    const cue = fresh ? pickCue("start") : null;
    await engine.start(session, clone(state.config), cue);
    if (state.session !== session || session.status !== "preparing") return;
    session.status = "running";
    preparing = false;
    save();
    render();
    wake();
    if ("mediaSession" in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: state.config.guided ? title() : "Meditation",
        artist: "One Breath",
      });
      navigator.mediaSession.playbackState = "playing";
    }
  } catch (e) {
    if (state.session === session && session.status === "preparing") {
      session.status = "paused";
      preparing = false;
      message = (e.message || "") + " " + t("Tap Resume to retry.", "Tryck på Återuppta för att försöka igen.");
      engine.pause();
      save();
      render();
    }
  }
}
function pause(text = "") {
  checkpoint();
  if (!state.session) return;
  const position = engine.pause();
  if (!preparing) state.session.position = position;
  state.session.status = "paused";
  preparing = false;
  message = text;
  save();
  render();
  releaseWake();
  if ("mediaSession" in navigator)
    navigator.mediaSession.playbackState = "paused";
}
function stop() {
  checkpoint();
  engine.stop();
  state.session = null;
  preparing = false;
  message = "";
  save();
  render();
  releaseWake();
}

$("#settings").innerHTML = icon("settings");
$("#chimes").innerHTML = icon("bell");
$("#reset").innerHTML = icon("reset");
$("#stop").innerHTML = icon("stop");
$("#sheet-close").innerHTML = icon("close");
$("#sheet-info").innerHTML = icon("info");

$("#play").onclick = () =>
  state.session?.status === "running" || preparing ? pause() : start();
$("#stop").onclick = stop;
$("#reset").onclick = stop;
$("#presets").onclick = () => openSheet("presets");
$("#settings").onclick = () => openSheet("settings");
$("#time").onclick = () => editable() && openSheet("time");
$("#pause-value").onclick = () => openSheet("time");
$("#chimes").onclick = () => openSheet("chimes");

$("#interval").oninput = (e) =>
  changed((c) => (c.interval = intervals(c.minutes)[+e.target.value]));
function quickValue(value) {
  changed((c) => {
    if (c.guided) c.pause = pauseForMinutes(c.guided, value);
    else {
      c.interval = resizeInterval(c.interval, c.minutes, value);
      c.minutes = value;
    }
  });
  if (sheetType === "time") syncWheel();
}
const moveGrass = grass($("#grass"));
let historyVisible = false;
function label(selector, text, tip = text) {
  $(selector).setAttribute("aria-label",t(text));
  $(selector).dataset.tip = t(tip);
}
function pauseLabel(c) {
  return t(isStudio(c.guided) ? "Avg. pause" : "Pause");
}
function render() {
  setLanguage(state.language);
  document.documentElement.lang = state.language;
  document.title = "One Breath · " + t(historyVisible ? "History" : "Meditate");
  label("#settings","Settings");
  label("#presets", t("Meditation presets") + ", " + title(),"Presets");
  label("#history-info","About history");
  label("#chimes","Chimes");
  label("#stop","Stop meditation","Stop");
  label("#reset","Reset timer","Reset");
  $(".sheet-handle").setAttribute("aria-label",t("Close settings sheet"));
  $("#interval").setAttribute("aria-label",t("Interval chime"));
  $("#history-info").innerHTML = icon("info");
  $("#history-tab").innerHTML = icon("history")+t("History");
  $("#meditate-tab").innerHTML = icon("meditate")+t("Meditate");
  $("#history-tab").setAttribute("aria-pressed",historyVisible);
  $("#meditate-tab").setAttribute("aria-pressed",!historyVisible);
  $("#app").classList.toggle("show-history",historyVisible);
  $("#journal").hidden = $("#history-info").hidden = !historyVisible;
  $("#presets").hidden = $(".controls").hidden = $(".practice").hidden = historyVisible;
  if (historyVisible) renderHistory();
  const c = state.config,
    s = state.session,
    running = s?.status === "running",
    active = !!s,
    canEdit = editable();
  $("#presets").innerHTML = escape(title()) + icon("down");
  moveGrass(running);
  $("#play").innerHTML = icon(running || preparing ? "pause" : "play");
  $("#play").setAttribute(
    "aria-label",
    t(preparing
      ? "Pause preparation"
      : running
        ? "Pause meditation"
        : s
          ? "Resume meditation"
          : "Start meditation"),
  );
  $("#play").dataset.tip = t(preparing
    ? "Pause"
    : running
      ? "Pause"
      : s
        ? "Resume"
        : "Play");
  $("#reset").style.visibility = active ? "visible" : "hidden";
  $("#stop").style.visibility = active ? "visible" : "hidden";
  $("#time").disabled = !canEdit;
  $("#time").setAttribute(
    "aria-label",
    t(c.guided ? "Set guided pauses" : "Set meditation duration"),
  );
  $("#pause-value").hidden = !c.guided;
  $("#pause-value").disabled = !canEdit;
  $("#pause-value").textContent = `${pauseLabel(c)} ${c.pause} s`;
  $("#interval-row").hidden = !!c.guided;
  $("#interval-label").textContent = t(intervalLabel(c.interval));
  $("#interval").max = intervals(c.minutes).length - 1;
  $("#interval").value = intervals(c.minutes).indexOf(c.interval);
  $("#interval").style.setProperty("--progress", 100*$("#interval").value/$("#interval").max + "%");
  $("#interval").style.setProperty("--steps", $("#interval").max);
  $("#interval").disabled = !canEdit;
  $("#interval").setAttribute(
    "aria-valuetext",
    c.interval ? t("Every","Var") + " " + intervalLabel(c.interval) : t("Off"),
  );
  for (const selector of ["#time", "#pause-value", "#interval"])
    $(selector).setAttribute("aria-description", canEdit ? "" : t("Pause meditation before changing settings."));
  $("#status").hidden = !message && !preparing;
  $("#status").textContent = t(message || (preparing ? "Preparing audio…" : ""));
  $("#quick").innerHTML = (c.guided ? [10, 15, 20, 30] : [5, 10, 20, 30])
    .map(
      (v) =>
        `<button aria-label="${v} ${t("minutes")}" ${canEdit ? "" : "disabled"} aria-pressed="${c.guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v}" class="${c.guided ? (c.pause === pauseForMinutes(c.guided, v) ? "selected" : "") : c.minutes === v ? "selected" : ""}" data-minutes="${v}">${v}</button>`,
    )
    .join("");
  $("#quick")
    .querySelectorAll("button")
    .forEach((b) => (b.onclick = () => quickValue(+b.dataset.minutes)));
  draw();
}
function draw() {
  const canvas = $("#seeds"),
    ctx = canvas.getContext("2d"),
    s = state.session,
    total = s?.total || duration(state.config),
    position = s?.status === "running" ? engine.position : s?.position || 0,
    remaining = Math.max(0, total - position);
  $("#time").textContent = clock(remaining);
  const size = 720,
    c = 360,
    r = 310,
    flight = Math.min(9, total * 0.5),
    span = total - flight;
  ctx.clearRect(0, 0, size, size);
  ctx.fillStyle = "#b3c9b808";
  ctx.strokeStyle = "#2a3738b3";
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.arc(c, c, r * 0.66, 0, Math.PI * 2);
  ctx.fill();
  ctx.stroke();
  const marks = new Set();
  if (state.config.interval && !state.config.guided)
    for (let t = state.config.interval; t < total; t += state.config.interval)
      marks.add(Math.round((t * 60) / total));
  const smooth = (x) => {
    x = Math.max(0, Math.min(1, x));
    return x * x * (3 - 2 * x);
  };
  for (let i = 0; i < 60; i++) {
    let f = Math.max(0, Math.min(1, (position - (span * i) / 60) / flight));
    if (f >= 1) continue;
    const e = smooth(f),
      j = (((Math.sin(i * 12.9898) * 43758.547) % 1) + 1) % 1,
      angle =
        i * 6 + e * (10 + 14 * j) + Math.sin(f * Math.PI * 2 + j * 6) * 2.5,
      a = ((angle - 90) * Math.PI) / 180,
      inner = r * (0.7 + e * (0.48 + 0.26 * j)),
      x = c + Math.cos(a) * inner,
      y = c + Math.sin(a) * inner,
      major = i % 5 === 0,
      alpha =
        (major || marks.has(i) ? 0.9 : 0.5) * (1 - smooth((f - 0.3) / 0.7));
    ctx.globalAlpha = alpha;
    ctx.strokeStyle = marks.has(i) ? "#a8ddf5" : major ? "#e5ebe7" : "#8fa2a3";
    ctx.lineWidth = 2;
    ctx.lineCap = "round";
    const seedAngle = ((angle + e * (12 + 22 * j) - 90) * Math.PI) / 180,
      length = r * (major ? 0.19 : 0.15) * (1 - e * 0.2),
      tx = x + Math.cos(seedAngle) * length,
      ty = y + Math.sin(seedAngle) * length;
    ctx.beginPath();
    ctx.moveTo(x, y);
    ctx.lineTo(tx, ty);
    for (let k = -3; k <= 3; k++) {
      const b = seedAngle + (k * 22 * Math.PI) / 180,
        l = r * 0.085 * (1 - Math.abs(k) * 0.08);
      ctx.moveTo(tx, ty);
      ctx.lineTo(tx + Math.cos(b) * l, ty + Math.sin(b) * l);
    }
    ctx.stroke();
    ctx.fillStyle = ctx.strokeStyle;
    ctx.beginPath();
    ctx.ellipse(x, y, 2.2, 4, seedAngle + Math.PI / 2, 0, Math.PI * 2);
    ctx.fill();
  }
  ctx.globalAlpha = 1;
}
let stack = [];
let modalDepth = 0;
const modalToken = crypto.randomUUID();
function pushModal() {
  history.pushState({oneBreath:modalToken, depth:++modalDepth}, "");
}
function dropModal() {
  if (modalDepth) {
    const n = modalDepth;
    modalDepth = 0;
    history.go(-n);
  }
}
window.addEventListener("popstate", e => {
  const depth = e.state?.oneBreath === modalToken ? e.state.depth : 0;
  if (!$("#sheet").open || depth >= modalDepth) return;
  modalDepth = depth;
  if (!depth) closeSheet();
  else backOrClose();
});
function closeSheet() {
  dropModal();
  stack = [];
  editingRule = null;
  if (editable()) engine.stopSources();
  preview = null;
  picker = null;
  reorder = null;
  namingPreset = false;
  confirmingDelete = null;
  chimesReturn = null;
  sheetType = null;
  $("#presets").setAttribute("aria-expanded",false);
  $("#sheet").close();
}
const sheetHandle = $(".sheet-handle");
let handleStart = null,
  handleDrag = 0;
sheetHandle.onclick = () => {
  if (handleDrag < 8) closeSheet();
};
sheetHandle.onpointerdown = (e) => {
  handleStart = e.clientY;
  handleDrag = 0;
  sheetHandle.setPointerCapture(e.pointerId);
};
sheetHandle.onpointermove = (e) => {
  if (handleStart === null) return;
  handleDrag = Math.max(0, e.clientY - handleStart);
  $("#sheet").style.transform = `translateY(${handleDrag}px)`;
};
sheetHandle.onpointerup = () => {
  handleStart = null;
  $("#sheet").style.transform = "";
  if (handleDrag >= 56) closeSheet();
};
sheetHandle.onpointercancel = () => {
  handleStart = null;
  handleDrag = 0;
  $("#sheet").style.transform = "";
};
function backOrClose() {
  if (stack.length) {
    const prev = stack.pop();
    showSheet(prev.type);
    $("#sheet").scrollTop = prev.scroll;
    const target = prev.focus && $(prev.focus);
    if (target) { target.focus({preventScroll:true}); target.scrollIntoView({block:"nearest"}); }
    return;
  }
  if (sheetType === "preset-info") {
    namingPreset = false;
    showSheet("presets");
    $("#sheet-info").focus();
    return;
  }
  if (sheetType === "presets" && confirmingDelete) {
    confirmingDelete = null;
    renderPresets();
    $("[data-delete]")?.focus();
    return;
  }
  if (sheetType === "presets" && namingPreset) {
    namingPreset = false;
    renderPresets();
    $("#new-preset")?.focus();
    return;
  }
  if (sheetType === "chimes" && picker) {
    const event = picker.event;
    picker = null;
    preview = null;
    if (editable()) engine.stopSources();
    renderChimes();
    $("#sheet").scrollTop = queueScroll;
    $(`[data-event="${event}"] [data-add]`)?.focus();
    return;
  }
  if (sheetType === "chimes" && chimesReturn) { chimesReturn = null; showSheet("time"); $("#time-chimes").focus(); return; }
  closeSheet();
}
function back() {
  if (sheetType === "presets" && namingPreset) backOrClose();
  else if (modalDepth > 1) history.back();
  else closeSheet();
}
$("#sheet-close").onclick = back;
$("#sheet").addEventListener("cancel", (e) => {
  e.preventDefault();
  back();
});
$("#sheet").addEventListener("click", (e) => {
  if (e.target === $("#sheet")) {
    const r = e.target.getBoundingClientRect();
    if (e.clientY < r.top || e.clientY > r.bottom || e.clientX < r.left || e.clientX > r.right)
      closeSheet();
  }
});
function openSheet(type, focus) {
  if (preparing && ["time","chimes"].includes(type)) return;
  if (sheetType && ["settings","info","reminders","reminder-editor","reminder-help","permission"].includes(sheetType))
    stack.push({type:sheetType, scroll:$("#sheet").scrollTop, focus});
  pushModal();
  showSheet(type);
}
function showSheet(type) {
  if (preparing && ["time","chimes"].includes(type)) return;
  if (editable()) engine.stopSources();
  preview = null;
  picker = null;
  sheetType = type;
  $("#sheet").dataset.kind = type;
  $("#presets").setAttribute("aria-expanded",type==="presets");
  const titles = {
    presets:"Meditation presets", "preset-info":"About meditation presets", settings:"Settings",
    time:"Meditation duration", chimes:"Chimes", info:"How it works", reminders:"Reminders",
    "reminder-editor":"Edit reminder", "reminder-help":"About reminders", permission:"Enable notifications",
    "history-info":"About history", "streak-info":"About meditation streaks",
  };
  $("#sheet").setAttribute("aria-label", t(titles[type]));
  $("#sheet-status").hidden = true;
  const reminder = ["reminders","reminder-editor"].includes(type);
  $("#sheet-info").hidden = type !== "presets" && !reminder;
  $("#sheet-info").onclick = () => openSheet(reminder ? "reminder-help" : "preset-info", "#sheet-info");
  label("#sheet-info",reminder ? "About reminders" : "About meditation presets");
  const prev = stack.at(-1)?.type;
  const destination = type === "preset-info" ? "Back to presets"
    : prev === "settings" ? "Back to settings" : prev === "reminder-editor" ? "Back to reminder editor"
    : prev ? "Back to reminders" : "Close";
  $("#sheet-close").innerHTML = icon(destination === "Close" ? "close" : "back");
  label("#sheet-close",destination);
  $("#sheet").classList.toggle("child", !!prev);
  $("#remove-reminder")?.remove();
  $("#sheet").scrollTop = 0;
  $("#sheet-label").textContent = "";
  $("#sheet-body").innerHTML = "";
  if (!$("#sheet").open) $("#sheet").showModal();
  renderSheet();
  if (stack.length) $("#sheet-close").focus({preventScroll:true});
}
function menuAction(label, name, fn) {
  const b = document.createElement("button");
  b.innerHTML = icon(name) + escape(t(label));
  b.onclick = fn;
  return b;
}
function renderSheet() {
  if (!sheetType) return;
  const body = $("#sheet-body");
  if (sheetType === "settings") renderSettings(body);
  if (["preset-info","info","history-info","streak-info","reminder-help","permission"].includes(sheetType)) renderHelp(body);
  if (sheetType === "reminders") renderReminders(body);
  if (sheetType === "reminder-editor") renderReminderEditor(body);
  if (sheetType === "time") renderWheel();
  if (sheetType === "presets") {
    renderPresets();
    $(".preset.selected")?.scrollIntoView({block:"nearest"});
  }
  if (sheetType === "chimes") {
    renderChimes();
    requestAnimationFrame(() => {
      $(`[data-event="${state.lastChimeEvent || "start"}"]`)?.scrollIntoView({
        block: "start",
      });
    });
  }
}
let wheelSync = false,
  wheelTimer;
let namingPreset = false,
  confirmingDelete = null,
  chimesReturn = null,
  presetScroll = 0;
function renderWheel() {
  const c = state.config,
    guided = !!c.guided,
    value = guided ? c.pause : c.minutes,
    min = guided ? 0 : 1,
    max = guided ? 300 : 180;
  $("#sheet-body").innerHTML =
    `${timeHeader(c)}<div class="time-total">${guided ? "" : iconButton("bell", "Chimes", 'id="time-chimes"')}<div class="wheel-total">${clock(duration(c))}</div>${guided ? voiceControl(c) : ""}</div>${guided ? `<div class="wheel-caption">${pauseLabel(c)}</div>` : ""}<div class="wheel-wrap"><div class="wheel" tabindex="0" role="spinbutton" aria-label="${t(guided ? "Practice pause seconds" : "Meditation minutes")}" aria-valuemin="${min}" aria-valuemax="${max}" aria-valuenow="${value}">${Array.from({ length: max - min + 1 }, (_, i) => `<button tabindex="-1" data-value="${i + min}">${i + min}</button>`).join("")}</div><span class="wheel-unit">${guided ? "s" : "min"}</span>${guided ? "" : `<div class="wheel-interval"><span class="wheel-bell">${icon(c.interval ? "bell" : "mute")}</span><span id="wheel-interval-value">${t(intervalLabel(c.interval))}</span><input id="wheel-interval" type="range" aria-label="${t("Interval chime")}"></div>`}</div><div class="quick sheet-quick"></div>`;
  bindTimeHeader();
  const wheel = $(".wheel");
  wheel.onscroll = () => {
    if (wheelSync) return;
    clearTimeout(wheelTimer);
    wheelTimer = setTimeout(() => {
      if (sheetType !== "time") return;
      const v = Math.max(
        min,
        Math.min(max, Math.round(wheel.scrollTop / 48) + min),
      );
      changed((c) => {
        if (guided) c.pause = v;
        else {
          c.interval = resizeInterval(c.interval, c.minutes, v);
          c.minutes = v;
        }
      });
      syncWheel(false);
    }, 90);
  };
  wheel.onkeydown = (e) => {
    let v = guided ? state.config.pause : state.config.minutes;
    if (
      e.key === "ArrowDown" ||
      e.key === "ArrowUp" ||
      e.key === "Home" ||
      e.key === "End"
    ) {
      e.preventDefault();
      v =
        e.key === "Home"
          ? min
          : e.key === "End"
            ? max
            : v + (e.key === "ArrowDown" ? 1 : -1);
      changed((c) => {
        v = Math.max(min, Math.min(max, v));
        if (guided) c.pause = v;
        else {
          c.interval = resizeInterval(c.interval, c.minutes, v);
          c.minutes = v;
        }
      });
      syncWheel();
    }
  };
  wheel.querySelectorAll("button").forEach(
    (b) =>
      (b.onclick = () => {
        changed((c) => {
          const v = +b.dataset.value;
          if (guided) c.pause = v;
          else {
            c.interval = resizeInterval(c.interval, c.minutes, v);
            c.minutes = v;
          }
        });
        syncWheel();
      }),
  );
  syncWheel();
}
function syncWheel(scroll = true) {
  if (sheetType !== "time") return;
  const c = state.config,
    guided = !!c.guided,
    value = guided ? c.pause : c.minutes,
    wheel = $(".wheel");
  if (!wheel) return;
  wheel.setAttribute("aria-valuenow", value);
  wheel
    .querySelectorAll("button")
    .forEach((b) => b.classList.toggle("selected", +b.dataset.value === value));
  if (scroll) {
    wheelSync = true;
    wheel.scrollTop = (value - (guided ? 0 : 1)) * 48;
    requestAnimationFrame(() => (wheelSync = false));
  }
  $(".wheel-total").textContent = clock(duration(c));
  if (!guided) {
    const input = $("#wheel-interval");
    input.style.cssText =
      "writing-mode:vertical-lr;direction:rtl;width:48px;flex:1;min-height:0";
    $("#wheel-interval-value").textContent = t(intervalLabel(c.interval));
    $(".wheel-bell").innerHTML = icon(c.interval ? "bell" : "mute");
    input.max = intervals(c.minutes).length - 1;
    input.value = intervals(c.minutes).indexOf(c.interval);
    input.setAttribute("aria-valuetext", t(intervalLabel(c.interval)));
    input.oninput = (e) => {
      changed((c) => (c.interval = intervals(c.minutes)[+e.target.value]));
      syncWheel(false);
    };
  }
  $(".sheet-quick").innerHTML = (guided ? [10, 15, 20, 30] : [5, 10, 20, 30])
    .map(
      (v) =>
        `<button data-minutes="${v}" aria-pressed="${guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v}" class="${(guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v) ? "selected" : ""}" aria-label="${v} ${t("minutes")}">${v}</button>`,
    )
    .join("");
  $(".sheet-quick")
    .querySelectorAll("button")
    .forEach((b) => (b.onclick = () => quickValue(+b.dataset.minutes)));
}
function replaceConfiguration(next) {
  if (JSON.stringify(next) === JSON.stringify(state.config)) return;
  checkpoint(); engine.stop(); releaseWake();
  state.session = null; preparing = false; message = "";
  state.config = clone(next);
  state.rotation = { start: -1, interval: -1, end: -1 };
  save(); render();
}
function loadPreset(id) {
  const p = state.presets.find(p => p.id === id);
  if (!p) return;
  // Switching always ends the old practice, even if its configuration is identical.
  checkpoint(); engine.stop(); releaseWake();
  state.session = null; preparing = false; message = "";
  save(); state.editing = id; state.config = clone(p.current || p.config);
  state.rotation = { start: -1, interval: -1, end: -1 };
  namingPreset = false; save(); closeSheet(); render();
}
function rename(id, value) {
  const name = value.trim();
  if (!name) return;
  let p = state.presets.find(p => p.id === id);
  if (!p) {
    p = {id: crypto.randomUUID(), name, config: clone(state.config), current: clone(state.config)};
    state.presets.push(p); state.editing = p.id;
  }
  p.name = name; save(); render();
}
function timeHeader(c) {
  return `<div class="time-header"><input id="time-name" aria-label="${t("Meditation name")}" maxlength="80" value="${escape(title())}"><select id="meditation-type" aria-label="${t("Meditation type")}">${[["chimes","Chimes"],["breath","Guided Breath"],["body","Guided Body Scan"],["vision","Guided Vision"],["sound","Guided Sound"],["together","Guided Together"]].map(([id,label]) => `<option value="${id}" ${meditationType(c) === id ? "selected" : ""}>${t(label)}</option>`).join("")}</select></div>`;
}
function voiceControl(c) {
  if (!["body","breath"].includes(meditationType(c))) return "";
  return `<select id="guided-voice" aria-label="${t("Guided voice")}">${[["glen","Glen"],["henry","Henry"]].map(([id,label]) => `<option value="${id}" ${voice(c) === id ? "selected" : ""}>${t(label)}</option>`).join("")}</select>`;
}
function bindTimeHeader() {
  const name = $("#time-name");
  name.oninput = () => rename(state.editing, name.value);
  name.onblur = () => { name.value = title(); };
  name.onkeydown = e => { if (e.key === "Enter") { e.preventDefault(); name.blur(); } };
  $("#meditation-type").onchange = e => { changed(c => Object.assign(c, withType(c,e.target.value))); renderWheel(); $("#meditation-type").focus(); };
  $("#guided-voice")?.addEventListener("change", e => { changed(c => Object.assign(c, withVoice(c,e.target.value))); renderWheel(); $("#guided-voice").focus(); });
  $("#time-chimes")?.addEventListener("click", () => { chimesReturn = "time"; openSheet("chimes"); });
}
function presetSummary(c) {
  if (!c.guided) return c.minutes + " min · " + t(intervalLabel(c.interval));
  const name = {breath:"Guided Breath",body:"Guided Body Scan",vision:"Guided Vision",sound:"Guided Sound",together:"Guided Together"}[meditationType(c)];
  return t(name) + " · " + clock(duration(c));
}
function anchorMenu() {
  $("#sheet").style.setProperty("--anchor-left",$("#presets").getBoundingClientRect().left + "px");
  $("#sheet").style.setProperty("--anchor-top",Math.min($("#presets").getBoundingClientRect().bottom,96) + "px");
}
window.addEventListener("resize",anchorMenu);
function renderPresets() {
  anchorMenu();
  const body = $("#sheet-body"), old = body.querySelector(".preset-list") ? $("#sheet").scrollTop : presetScroll;
  body.innerHTML = `<div class="preset-actions">${iconButton("upload","Reset to saved settings",'id="preset-reset"')}${iconButton("download","Save current settings",'id="preset-save"')}${iconButton("add","New meditation",'id="new-preset"')}</div>${deletion ? `<div class="undo"><span>${t("Deleted")} ${escape(displayName(deletion.preset))}</span><button id="undo">${t("Undo")}</button></div>` : ""}<div class="preset-list">${state.presets.map(p => `<div class="preset ${state.editing === p.id ? "selected" : ""}" data-id="${p.id}">${namingPreset === p.id ? `<input aria-label="${t("Preset name")}" maxlength="80" value="${escape(displayName(p))}">${confirmingDelete === p.id ? `<div class="delete-confirm"><span>${t("Delete")} ${escape(displayName(p))}?</span><button data-keep>${t("Keep")}</button><button data-confirm>${t("Delete")}</button></div>` : iconButton("close",`${t("Delete preset")} ${displayName(p)}`,"data-delete")}` : `<button class="preset-select" aria-pressed="${p.id===state.editing}" aria-label="${t("Load preset")} ${escape(displayName(p))}"><span>${escape(displayName(p))}</span><small>${presetSummary(p.current || p.config)}</small></button>${iconButton("edit",`${t("Rename preset")} ${displayName(p)}`,"data-rename")}`}</div>`).join("")}</div>`;
  $("#sheet-label").replaceChildren(body.querySelector(".preset-actions"));
  $("#sheet").scrollTop = old;
  $("#sheet").onscroll = () => {if (sheetType === "presets") presetScroll = $("#sheet").scrollTop;};
  $("#preset-reset").disabled = !state.presets.some(p => p.id === state.editing);
  $("#preset-reset").onclick = () => { const p = state.presets.find(p => p.id === state.editing); if (p) {replaceConfiguration(p.config); renderPresets();} };
  $("#preset-save").onclick = () => {
    let p = state.presets.find(p => p.id === state.editing);
    if (!p) { rename(null,"NEW MEDITATION"); p = state.presets.find(p => p.id === state.editing); }
    p.config = clone(state.config); save(); renderPresets(); notify(t("Saved") + " " + displayName(p));
  };
  $("#new-preset").onclick = () => {
    const p = { id: crypto.randomUUID(), name: "NEW MEDITATION", config: clone(state.config), current: clone(state.config) };
    save(); state.presets.push(p); state.editing = p.id; save(); closeSheet(); render();
  };
  body.querySelectorAll(".preset").forEach(row => {
    const id = row.dataset.id;
    row.querySelector(".preset-select")?.addEventListener("click", () => loadPreset(id));
    row.querySelector("[data-rename]")?.addEventListener("click", () => { namingPreset = id; renderPresets(); $(`[data-id="${id}"] input`).focus(); });
    const input = row.querySelector("input");
    if (input) {
      input.oninput = () => rename(id,input.value);
      input.onkeydown = e => { if(e.key === "Enter") { e.preventDefault(); namingPreset=false; renderPresets(); } };
    }
    row.querySelector("[data-delete]")?.addEventListener("click", () => { confirmingDelete = id; renderPresets(); });
    row.querySelector("[data-keep]")?.addEventListener("click", () => { confirmingDelete=null; renderPresets(); });
    row.querySelector("[data-confirm]")?.addEventListener("click", () => {
      const index=state.presets.findIndex(p => p.id === id);
      state.deletion=deletion={preset:clone(state.presets[index]),index}; state.presets.splice(index,1);
      if(state.editing === id) state.editing=null;
      namingPreset=false; confirmingDelete=null; save(); renderPresets(); render();
    });
  });
  $("#undo")?.addEventListener("click", () => { state.presets.splice(deletion.index,0,deletion.preset); state.deletion=deletion=null; save(); renderPresets(); });
}
function translateMove(key) {
  return t("Move to") + " " + t(key[0].toUpperCase() + key.slice(1));
}
function entryName(item) {
  return [
    t(sounds.find((s) => s[0] === item.sound)?.[1]),
    item.vibration
      ? `${t(item.vibration[0].toUpperCase() + item.vibration.slice(1))} vibration`
      : null,
  ]
    .filter(Boolean)
    .join(" · ");
}
function entryLabel(item) {
  const sound = t(sounds.find((s) => s[0] === item.sound)?.[1]);
  const vibration = item.vibration &&
    t(item.vibration[0].toUpperCase() + item.vibration.slice(1));
  return (vibration ? icon("vibrate") : "") +
    escape([sound, vibration].filter(Boolean).join(" · "));
}
async function editCues(fn) {
  const scroll = $("#sheet").scrollTop;
  checkpoint();
  const previousInterval = JSON.stringify(state.config.cues.interval);
  if (editable()) engine.stopSources();
  preview = null;
  fn();
  if (!state.config.guided) state.timerConfig = clone(state.config);
  if (state.session && previousInterval !== JSON.stringify(state.config.cues.interval)) {
    state.session.intervalRotation = -1;
    state.session.intervals = state.config.interval ? Math.floor(engine.position / state.config.interval) : 0;
  }
  save();
  if (state.session?.status === "running") {
    engine.config = clone(state.config);
    try {
      await engine.prepareCues(state.config);
      await engine.resolveBuffers();
      engine.schedule();
    } catch (e) {
      pause(e.message || "Audio could not load. Resume to retry.");
      notify(e.message || "Audio could not load.");
    }
  } else if (state.session) {
    engine.stop();
    state.session = null;
    render();
  }
  renderChimes();
  $("#sheet").scrollTop = scroll;
}
function renderChimes() {
  if (sheetType !== "chimes") return;
  const pickerControlFocus = document.activeElement?.dataset.pickerType;
  $("#sheet-close").innerHTML = icon(picker || chimesReturn ? "back" : "close");
  label("#sheet-close", picker ? "Back to chimes" : chimesReturn ? "Back to duration" : "Close");
  $("#sheet").dataset.picker = String(!!picker);
  $("#sheet-label").innerHTML = picker
    ? `<span>${t(picker.event[0].toUpperCase() + picker.event.slice(1))}</span><div class="picker-switch">${iconButton("bell", "Sounds", 'data-picker-type="sound" aria-pressed="' + (picker.type === "sound") + '"')}${iconButton("vibrate", "Vibrations", 'data-picker-type="vibration" aria-pressed="' + (picker.type === "vibration") + '"')}</div>`
    : "";
  const body = $("#sheet-body"),
    disabled = !!state.config.guided,
    pickerScroll = body.querySelector(".picker-options")?.scrollTop || 0,
    focused =
      document.activeElement?.dataset.pick ||
      document.activeElement?.dataset.pickPreview,
    active = document.activeElement,
    focusControl = [
      "data-up",
      "data-down",
      "data-transfer",
      "data-done",
      "data-move",
      "data-remove",
      "data-preview",
    ].find((a) => active?.hasAttribute(a)),
    focusEvent = active?.closest(".queue-section")?.dataset.event,
    focusIndex = Number(
      active?.closest("[data-index]")?.dataset.index ?? reorder?.index ?? 0,
    );
  body.innerHTML = disabled
    ? '<div class="notes"><p>Guided practices use Double at Start and End, without interval cues.</p></div>'
    : picker ? pickerHTML() : `<div class="queues">${["start", "interval", "end"]
        .map(
          (event) =>
            `<section class="queue-section" data-event="${event}"><div class="queue-head"><span>${t(event[0].toUpperCase() + event.slice(1))}</span>${iconButton("add", t(`Add ${event} sound or vibration`, `Lägg till ljud eller vibration · ${t(event[0].toUpperCase()+event.slice(1))}`), "data-add")}</div>${state.config.cues[event].length ? "" : `<div class="empty-queue" aria-label="${t(event[0].toUpperCase()+event.slice(1))} · ${t("Off")}">${icon("mute")}</div>`}<ol class="queue">${state.config.cues[
              event
            ]
              .map(
                (item, i) =>
                  `<li class="queue-row" draggable="true" data-index="${i}">${iconButton("grip", `${t("Move")} ${entryName(item)}`, "data-move")}<span class="entry-name">${entryLabel(item)}</span>${iconButton(preview === `${event}:${i}` ? "stop" : "play", `${t("Preview")} ${entryName(item)}`, "data-preview " + (!editable() ? "disabled" : ""))}${iconButton("close", `${t("Remove")} ${entryName(item)}`, "data-remove")}</li>${
                    reorder?.event === event && reorder.index === i
                      ? `<li class="reorder" data-index="${i}">${i > 0 ? iconButton("up", "Move earlier", "data-up") : ""}${i < state.config.cues[event].length - 1 ? iconButton("down", "Move later", "data-down") : ""}${[
                          "start",
                          "interval",
                          "end",
                        ]
                          .filter((t) => t !== event)
                          .map(
                            (t) =>
                              `<button data-transfer="${t}">${translateMove(t)}</button>`,
                          )
                          .join(
                            "",
                          )}${iconButton("close", "Close movement controls", "data-done")}</li>`
                      : ""
                  }`,
              )
              .join(
                "",
              )}</ol></section>`,
        )
        .join("")}</div>`;
  body.querySelectorAll(".queue-section").forEach((section) => {
    const event = section.dataset.event;
    section.querySelector("[data-add]").onclick = () => {
      queueScroll = $("#sheet").scrollTop;
      pushModal();
      picker = picker?.event === event ? null : { event, type: "sound" };
      state.lastChimeEvent = event;
      save();
      preview = null;
      if (editable()) engine.stopSources();
      renderChimes();
      section.scrollIntoView?.({ block: "nearest" });
    };
    section.querySelectorAll(".queue-row").forEach((row) => {
      const i = +row.dataset.index,
        item = state.config.cues[event][i];
      bindGrip(row,event,i);
      row.querySelector("[data-preview]").onclick = async () => {
        if (preview === `${event}:${i}`) {
          engine.stopSources();
          preview = null;
          renderChimes();
          return;
        }
        try {
          preview = `${event}:${i}`;
          const time = await engine.preview(item);
          if (preview !== `${event}:${i}` || sheetType !== "chimes") return;
          renderChimes();
          setTimeout(() => {
            if (preview === `${event}:${i}`) {
              preview = null;
              if (sheetType === "chimes") renderChimes();
            }
          }, time * 1000);
        } catch (e) {
          preview = null; notify(e.message);
        }
      };
      row.querySelector("[data-remove]").onclick = () =>
        editCues(() => {
          state.config.cues[event].splice(i, 1);
          state.rotation[event] = -1;
          reorder = null;
        });
      row.querySelector("[data-move]").onclick = () => {
        reorder =
          reorder?.event === event && reorder.index === i
            ? null
            : { event, index: i };
        renderChimes();
      };
      row.ondragstart = (e) => {
        e.dataTransfer.setData(
          "text/plain",
          JSON.stringify({ event, index: i }),
        );
        row.classList.add("dragging");
      };
      row.ondragend = () => row.classList.remove("dragging");
      row.ondragover = (e) => e.preventDefault();
      row.ondrop = (e) => {
        e.preventDefault();
        e.stopPropagation();
        try {
          const from = JSON.parse(e.dataTransfer.getData("text/plain"));
          editCues(() => {
            state.config.cues = move(
              state.config.cues,
              from.event,
              from.index,
              event,
              i,
            );
            state.rotation[from.event] = -1;
            state.rotation[event] = -1;
          });
        } catch {}
      };
    });
    section.ondragover = (e) => {
      e.preventDefault();
      section.classList.add("over");
    };
    section.ondragleave = () => section.classList.remove("over");
    section.ondrop = (e) => {
      e.preventDefault();
      try {
        const from = JSON.parse(e.dataTransfer.getData("text/plain"));
        editCues(() => {
          state.config.cues = move(
            state.config.cues,
            from.event,
            from.index,
            event,
            state.config.cues[event].length,
          );
          state.rotation[from.event] = -1;
          state.rotation[event] = -1;
        });
      } catch {}
    };
    if (reorder?.event === event) {
      const i = reorder.index;
      section.querySelector("[data-up]")?.addEventListener("click", () =>
        editCues(() => {
          state.config.cues = move(
            state.config.cues,
            event,
            i,
            event,
            Math.max(0, i - 1),
          );
          state.rotation[event] = -1;
          reorder.index = Math.max(0, i - 1);
        }),
      );
      section.querySelector("[data-down]")?.addEventListener("click", () =>
        editCues(() => {
          const n = Math.min(state.config.cues[event].length - 1, i + 1);
          state.config.cues = move(state.config.cues, event, i, event, n + 1);
          state.rotation[event] = -1;
          reorder.index = n;
        }),
      );
      section.querySelectorAll("[data-transfer]").forEach(
        (button) =>
          (button.onclick = () =>
            editCues(() => {
              const target = button.dataset.transfer;
              state.config.cues = move(
                state.config.cues,
                event,
                i,
                target,
                state.config.cues[target].length,
              );
              state.rotation[event] = -1;
              state.rotation[target] = -1;
              reorder = null;
            })),
      );
      section.querySelector("[data-done]").onclick = () => {
        reorder = null;
        renderChimes();
      };
    }
  });
  $("#sheet").querySelectorAll("[data-picker-type]").forEach(
    (b) =>
      (b.onclick = () => {
        preview = null;
        picker.type = b.dataset.pickerType;
        if (editable()) engine.stopSources();
        renderChimes();
      }),
  );
  body.querySelectorAll("[data-pick]").forEach(
    (b) =>
      (b.onclick = async () => {
        const event = picker.event;
        await editCues(() => {
          const item =
            picker.type === "sound"
              ? { sound: b.dataset.pick }
              : { vibration: b.dataset.pick };
          state.config.cues[picker.event].push(item);
          state.rotation[picker.event] = -1;
          picker = null;
          if (modalDepth > 1) { modalDepth--; history.back(); }
        });
        $("#sheet").scrollTop = queueScroll;
        const row = $(`[data-event="${event}"] .queue-row:last-child`);
        row?.scrollIntoView({ block: "nearest" });
        row?.querySelector("[data-move]")?.focus({ preventScroll: true });
      }),
  );
  body.querySelectorAll("[data-pick-preview]").forEach(
    (b) =>
      (b.onclick = async () => {
        try {
          const id = b.dataset.pickPreview;
          if (preview === id) { engine.stopSources(); preview = null; renderChimes(); return; }
          preview = id;
          const time = await engine.preview(
            picker.type === "sound"
              ? { sound: b.dataset.pickPreview }
              : { vibration: b.dataset.pickPreview },
          );
          if (preview !== id || !picker) return;
          renderChimes();
          setTimeout(()=>{
            if (preview===id && picker) {preview=null;renderChimes();}
          },time*1000);
        } catch (e) {
          preview = null; notify(e.message);
        }
      }),
  );
  if (pickerControlFocus)
    $("#sheet").querySelector(`[data-picker-type="${pickerControlFocus}"]`)?.focus({ preventScroll: true });
  if (body.querySelector(".picker-options"))
    body.querySelector(".picker-options").scrollTop = pickerScroll;
  if (focused)
    body
      .querySelector(`[${active.dataset.pickPreview ? "data-pick-preview" : "data-pick"}="${focused}"]`)
      ?.focus({ preventScroll: true });
  if (focusControl && focusEvent) {
    const section = body.querySelector(`[data-event="${focusEvent}"]`);
    if (reorder?.event === focusEvent)
      (
        section.querySelector(`.reorder [${focusControl}]`) ||
        section.querySelector(".reorder button:not([data-done])") ||
        section.querySelector(".reorder [data-done]")
      )?.focus({ preventScroll: true });
    else {
      const rows = section.querySelectorAll(".queue-row"),
        row = rows[Math.min(focusIndex, rows.length - 1)];
      (
        row?.querySelector(`[${focusControl}]`) ||
        row?.querySelector("[data-move]") ||
        section.querySelector("[data-add]")
      )?.focus({ preventScroll: true });
    }
  }
}
function pickerHTML() {
  const choices =
    picker.type === "sound"
      ? sounds
      : Object.keys(vibrations).map((k) => [
          k,
          k[0].toUpperCase() + k.slice(1),
        ]);
  return `<div class="picker"><div class="picker-options">${choices.map(([id, label]) => `<div class="pick-option"><button data-pick="${id}" aria-label="${t("Add")} ${escape(t(label))}"><span>${escape(t(label))}</span>${icon("add")}</button>${iconButton(preview === id ? "stop" : "play", `${t(preview === id ? "Stop" : "Preview")} ${t(label)}`, `data-pick-preview="${id}" ${editable() ? "" : "disabled"}`)}</div>`).join("")}</div></div>`;
}
async function fullscreen() {
  try {
    if (document.fullscreenElement) await document.exitFullscreen();
    else if (document.documentElement.requestFullscreen)
      await document.documentElement.requestFullscreen();
    else throw Error("Fullscreen is unavailable in this browser.");
  } catch (e) {
    notify(e.message || "Fullscreen was denied by this browser.");
  }
  syncFullscreenAction();
}
function syncFullscreenAction() {
  const action = $("[data-fullscreen]");
  if (!action) return;
  const active = !!document.fullscreenElement;
  action.innerHTML = icon(active ? "exit" : "fullscreen") +
    t(active ? "Exit fullscreen" : "Fullscreen");
}
document.addEventListener("fullscreenchange", syncFullscreenAction);
function backup() {
  checkpoint();
  const blob = new Blob(
      [
        JSON.stringify(
          { format: "one-breath-meditation", version: 1, state },
          null,
          2,
        ),
      ],
      { type: "application/json" },
    ),
    url = URL.createObjectURL(blob),
    a = document.createElement("a");
  a.href = url;
  a.download = "one-breath-meditation.json";
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}
function restore() {
  if (!editable()) {
    notify("Pause meditation before restoring a backup.");
    return;
  }
  const input = document.createElement("input");
  input.type = "file";
  input.accept = "application/json,.json";
  input.onchange = async () => {
    try {
      if (input.files[0].size > 2e6) throw Error("Backup is too large.");
      const data = JSON.parse(await input.files[0].text());
      if (
        data.format !== "one-breath-meditation" ||
        data.version !== 1 ||
        !data.state?.config?.cues ||
        !Array.isArray(data.state.presets)
      )
        throw Error("Choose a One Breath meditation backup.");
      validate(data.state);
      engine.stop();
      state = data.state;
      deletion = state.deletion || null;
      if (state.session) state.session.status = "paused";
      message = "";
      save();
      closeSheet();
      render();
      notify("Backup restored");
    } catch (e) {
      notify(e.message);
    }
  };
  input.click();
}
function validate(s) {
  prepareJournal(s);
  migratePresets(s);
  const all = [...s.presets];
  if (s.deletion) {
    if (!Number.isInteger(s.deletion.index) || s.deletion.index < 0 || !s.deletion.preset)
      throw Error("Invalid preset.");
    all.push(s.deletion.preset);
  }
  if (
    !s.days ||
    typeof s.days !== "object" ||
    !s.rotation ||
    ["start", "interval", "end"].some(
      (e) => !Number.isInteger(s.rotation[e]) || s.rotation[e] < -1,
    ) ||
    s.presets.length > 503 ||
    new Set(all.map((p) => p.id)).size !== all.length
  )
    throw Error("Invalid saved meditation data.");
  for (const c of [
    s.config,
    ...(s.timerConfig ? [s.timerConfig] : []),
    ...all.flatMap((p) => [p.config, ...(p.current ? [p.current] : [])]),
  ]) {
    if (
      !Number.isInteger(c.minutes) ||
      c.minutes < 1 ||
      c.minutes > 180 ||
      !Number.isInteger(c.interval) ||
      !intervals(c.minutes).includes(c.interval) ||
      !["guided-meditation", "body-scan", "breath-glen-a", "body-scan-glen-a", "body-scan-current", "vision", "sound", "together", null].includes(c.guided)
    )
      throw Error("Invalid meditation settings.");
    if (
      c.guided &&
      (!Number.isInteger(c.pause) || c.pause < 0 || c.pause > 300)
    )
      throw Error("Invalid practice pause.");
    for (const event of ["start", "interval", "end"])
      if (
        !Array.isArray(c.cues[event]) ||
        c.cues[event].some(
          (x) =>
            (x.sound && !sounds.some((a) => a[0] === x.sound)) ||
            (x.vibration && !vibrations[x.vibration]),
        )
      )
        throw Error("Invalid sound queue.");
  }
  if (
    all.some(
      (p) =>
        typeof p.id !== "string" ||
        !/^[a-zA-Z0-9-]{1,80}$/.test(p.id) ||
        typeof p.name !== "string" ||
        p.name.length > 80,
    )
  )
    throw Error("Invalid preset.");
  if (s.session) {
    const s1 = s.session;
    if (
      !Number.isFinite(s1.total) ||
      !Number.isFinite(s1.position) ||
      s1.position < 0 ||
      s1.position > s1.total
    )
      throw Error("Invalid checkpoint.");
    if (Boolean(s1.plan) !== Boolean(s.config.guided)) throw Error("Invalid checkpoint.");
    if (s1.plan?.version === 3 && isStudio(s.config.guided)) {
      const resolved = plan(s.config, Math.random, s1.plan.choices);
      if (JSON.stringify(resolved) !== JSON.stringify(s1.plan) ||
          Math.abs(s1.total - resolved.frames/RATE) > 0.001) throw Error("Invalid audio timeline.");
    } else if (s1.plan) {
      const c = { ...s.config, mix: false },
        choices = s1.plan.choices;
      const base = legacyPlan(c, () => 0);
      if (
        !Array.isArray(choices) ||
        choices.length !== base.choices.length ||
        new Set(choices.map((x) => x.id)).size !== base.choices.length ||
        choices[0].id !== base.choices[0].id ||
        choices.at(-1).id !== base.choices.at(-1).id
      )
        throw Error("Invalid guided checkpoint.");
      if (
        c.guided !== "guided-meditation" &&
        JSON.stringify(choices) !== JSON.stringify(base.choices)
      )
        throw Error("Invalid body route.");
      if (
        c.guided === "guided-meditation" &&
        choices[7].id !== "fresh-sensation"
      )
        throw Error("Invalid final practice.");
      const resolved = plan(c, Math.random, choices);
      if (
        JSON.stringify(resolved) !== JSON.stringify(s1.plan) ||
        Math.abs(s1.total - resolved.frames / RATE) > 0.001
      )
        throw Error("Invalid audio timeline.");
    }
  }
}
try {
  validate(state);
} catch {
  state = initial();
  deletion = null;
  validate(state);
  message = "Saved settings could not be read. A fresh timer is ready.";
}
document.addEventListener("visibilitychange", () => {
  checkpoint();
  if (!document.hidden && state.session?.status === "running") wake();
  if (document.hidden && preview && editable()) {
    engine.stopSources();
    preview = null;
  }
});
window.addEventListener("pagehide", () => {
  checkpoint();
  if (state.session?.status === "running" || preparing) {
    pause("");
    save();
  }
});
window.addEventListener("storage", (e) => {
  if (e.key === key && e.newValue) {
    if (state.session?.status === "running" || preparing)
      pause("Another tab changed the saved practice. Resume here explicitly.");
    else {
      try {
        const next = JSON.parse(e.newValue);
        validate(next);
        if (next.session) next.session.status = "paused";
        state = next;
        deletion = state.deletion || null;
        render();
      } catch {}
    }
  }
});
if ("mediaSession" in navigator) {
  navigator.mediaSession.setActionHandler("pause", () => pause());
  navigator.mediaSession.setActionHandler("play", start);
  navigator.mediaSession.setActionHandler("stop", stop);
}
setInterval(() => {
  if (state.session?.status === "running") {
    draw();
    checkpoint();
    if (historyVisible && !registering && !sheetType && !$("#journal").contains(document.activeElement)) renderHistory();
  }
}, 1000);
function frame() {
  if (state.session?.status === "running") draw();
  requestAnimationFrame(frame);
}


function renderSettings(body) {
  body.innerHTML = '<div class="menu"></div>';
  const list = body.firstChild;
  function link(name, art, target) {
    const action = menuAction(name, art, () => openSheet(target, "#" + action.id));
    action.id = "go-" + target;
    action.insertAdjacentHTML("beforeend",icon("forward"));
    return action;
  }
  const screen = menuAction("Fullscreen","fullscreen",fullscreen);
  screen.dataset.fullscreen = "";
  list.append(link("Reminders","bell","reminders"));
  if (document.fullscreenEnabled) list.append(screen);
  list.append(menuAction("Export backup","download",backup),menuAction("Restore backup","upload",restore));
  list.append(link("How it works","info","info"));
  syncFullscreenAction();
}
function renderHelp(body) {
  const notes = document.createElement("div");
  notes.className = "notes";
  body.append(notes);
  const paragraph = (en,sv) => {
    const p = document.createElement("p");
    p.textContent = t(en,sv);
    notes.append(p);
  };
  if (["preset-info","info"].includes(sheetType)) {
    paragraph("Tap the clock to change the duration, practice or narrator. Pause before editing. Changing the setup while paused ends that session and keeps the elapsed time.",
      "Tryck på klockan för att ändra längd, övning eller röst. Pausa före ändringar. Ändringar i ett pausat pass avslutar det och behåller den tid som gått.");
    paragraph("Tap the preset name to switch. Each preset keeps your last changes. Save replaces its saved version and Reset returns to it. Use + to copy the current setup, or the pen to rename or delete a preset.",
      "Tryck på förvalets namn för att byta. Varje förval behåller dina ändringar. Spara ersätter den sparade versionen och Återställ hämtar den. Tryck på + för att kopiera inställningarna eller på pennan för att byta namn eller radera.");
    paragraph("Glen guides all five practices in English. Breath and Body Scan also offer Henry. Play varies the wording automatically where available. Resume keeps the same take. The pause wheel adjusts Glen’s average silence between sections. Even at zero, instructions, tones and closing pauses stay intact.",
      "Glen leder alla fem övningarna på engelska. Andning och Kroppsskanning finns även med Henry. Formuleringarna varieras automatiskt där det finns alternativ. När du fortsätter behålls samma inspelning. Paushjulet ändrar snittpausen mellan Glens avsnitt. Även vid noll är instruktioner, toner och avslutande pauser kvar.");
  }
  if (sheetType === "info") {
    paragraph("Chimes rotate one sound or vibration at a time in each list. Drag a grip or tap it to move a cue. Repeat an entry to hear it more often. Empty lists are silent. Guided practices use Double at the start and end.",
      "Signalerna växlar mellan ljud och vibrationer i varje lista. Dra i handtaget eller tryck på det för att flytta en signal. Lägg till samma signal flera gånger för att höra den oftare. Tomma listor är tysta. Guidade övningar börjar och slutar med Dubbel.");
    paragraph("Keep this page open for playback and reminders. Browsers can suspend inactive tabs or stop audio when the screen locks. Reopening restores the latest checkpoint paused. Headphones, vibration and screen wake depend on your browser.",
      "Håll sidan öppen för uppspelning och påminnelser. Webbläsaren kan pausa inaktiva flikar eller stoppa ljudet när skärmen låses. När du öppnar sidan igen återställs den senaste positionen pausad. Hörlurar, vibration och skärmlås beror på webbläsaren.");
    paragraph("This browser stores settings, reminders and daily totals locally. Export a backup before clearing site data. Audio downloads as needed. A new take may need a connection.",
      "Inställningar, påminnelser och dagssummor sparas lokalt i webbläsaren. Exportera en säkerhetskopia innan du rensar webbplatsens data. Ljud hämtas vid behov. En ny variant kan kräva anslutning.");
    if ("caches" in window && "serviceWorker" in navigator) {
      notes.insertAdjacentHTML("beforeend",'<button id="offline" class="text-action"></button>');
      $("#offline").onclick = cacheAudio;
      offlineLabel();
    }
    notes.insertAdjacentHTML("beforeend",`<label class="language">${t("App language")}<select id="language"><option value="en">English</option><option value="sv">Svenska</option></select></label>`);
    $("#language").value = state.language;
    $("#language").onchange = e => {
      state.language = e.target.value;
      save();
      render();
      showSheet("info");
      $("#language").focus();
      $("#language").scrollIntoView({block:"end"});
    };
  }
  if (sheetType === "history-info") {
    paragraph("Week shows seven days and Month shows thirty. Select a bar for its date. A dash means no data. Percentage change compares complete periods with a nonzero previous total. Today’s time is still accumulating.",
      "Vecka visar sju dagar och Månad visar trettio. Välj en stapel för att se datumet. Ett streck betyder att uppgifter saknas. Procentuell ändring jämför fullständiga perioder där föregående summa var större än noll. Dagens tid är preliminär.");
  }
  if (sheetType === "streak-info") {
    paragraph("Only days with completed meditations count. A gap of 3 days connects Monday and Thursday. If you skip Thursday the streak ends on Friday. Changing the gap recalculates both streaks.",
      "Bara dagar med slutförda meditationer räknas. Med tre dagars uppehåll hör måndag och torsdag ihop. Hoppar du över torsdagen bryts sviten på fredag. Båda sviterna räknas om när du ändrar uppehållet.");
    paragraph("Register a meditation done elsewhere to count it for streaks and reminders. It adds a session without adding minutes. Undo removes only the last registration.",
      "Registrera en meditation du gjort på annat håll så räknas den med för sviter och påminnelser. Den lägger till ett pass utan att lägga till minuter. Ångra tar bara bort den senaste registreringen.");
  }
  if (sheetType === "reminder-help") {
    paragraph("Choose one or more weekdays and a local time for each reminder. Zero days means no completed meditation today. One day means the day after your last meditation or later. Completing or registering a session silences reminders for that day.",
      "Välj en eller flera veckodagar och en lokal tid för varje påminnelse. Noll dagar betyder ingen slutförd meditation i dag. En dag betyder dagen efter din senaste meditation eller senare. Ett slutfört eller registrerat pass tystar dagens påminnelser.");
    paragraph("Before your first completion, days count from the first enabled reminder. Reminders appear here while this page is active. Browser notifications are optional. A closed or suspended page can miss them.",
      "Före ditt första slutförda pass räknas dagarna från den första aktiverade påminnelsen. Påminnelser visas här när sidan är aktiv. Webbläsaraviseringar är frivilliga. Påminnelser kan utebli om sidan är stängd eller pausad.");
  }
  if (sheetType === "permission") {
    paragraph("Allow this browser to show meditation reminders while the page is running. Closing the page, screen lock or tab suspension can prevent delivery.",
      "Tillåt webbläsaren att visa meditationspåminnelser medan sidan körs. Om du stänger sidan, låser skärmen eller fliken pausas kan påminnelsen utebli.");
    function syncPermission() {
      const current = permission();
      notes.querySelector("button")?.remove();
      if (current === "denied") {
        paragraph("Notifications are blocked. Allow them in this site’s browser permissions.", "Aviseringar är blockerade. Tillåt dem i webbläsarens behörigheter för webbplatsen.");
      } else {
        const button = document.createElement("button");
        button.className = "filled";
        button.textContent = t(current === "granted" ? "Done" : "Allow notifications");
        button.onclick = async () => {
          if (current === "granted") return back();
          try {
            await Notification.requestPermission();
            if (sheetType === "permission") syncPermission();
          } catch (e) {notify(e.message);}
        };
        notes.append(button);
      }
    }
    syncPermission();
  }
}

const permission = () => window.Notification?.permission || "unavailable";
const dayCount = n => n+" "+t(n===1?"day":"days");
const weekday = n => t(["","Mon","Tue","Wed","Thu","Fri","Sat","Sun"][n],
  ["","Mån","Tis","Ons","Tor","Fre","Lör","Sön"][n]);
function weekdays(list) {
  return t({"1234567":"Every day","12345":"Weekdays","67":"Weekends"}[list.join("")] || list.map(weekday).join(" · "));
}
let editingRule = null;
function saveRule() {
  if (state.reminders.some(r=>r.enabled)) state.trackingSince ??= today();
  save();
}
function renderReminders(body) {
  body.innerHTML = state.reminders.map(rule => {
    const time = pad(rule.hour) + ":" + pad(rule.minute);
    const summary = dayCount(rule.days) + " · " + weekdays(rule.weekdays);
    return `<div class="rule">
      <button id="edit-${rule.id}" data-edit="${rule.id}" aria-label="${t("Edit reminder")}, ${time}, ${summary}">${time}<small>${summary}</small></button>
      <button role="switch" id="toggle-${rule.id}" data-toggle="${rule.id}" aria-checked="${rule.enabled}" aria-label="${t("Reminder")}, ${time}, ${summary}"></button>
    </div>`;
  }).join("");
  body.insertAdjacentHTML("beforeend",`<div class="delivery"></div><button id="add-rule" class="filled" aria-label="${t("Add reminder")}" data-tip="${t("Add reminder")}">${icon("add")}</button>`);
  body.querySelectorAll("[data-edit]").forEach(b=>b.onclick=()=>{
    editingRule = b.dataset.edit;
    openSheet("reminder-editor","#"+b.id);
  });
  body.querySelectorAll("[data-toggle]").forEach(b=>b.onclick=()=>{
    const rule = state.reminders.find(r=>r.id===b.dataset.toggle);
    rule.enabled = !rule.enabled;
    b.setAttribute("aria-checked",rule.enabled);
    saveRule();
    deliveryStatus();
  });
  $("#add-rule").onclick=()=>{
    const rule = newReminder();
    state.reminders.push(rule);
    editingRule = rule.id;
    saveRule();
    openSheet("reminder-editor","#edit-"+rule.id);
  };
  deliveryStatus();
}
function deliveryStatus() {
  if (sheetType !== "reminders") return;
  const delivery = $(".delivery");
  const mode = permission();
  delivery.textContent = mode === "granted"
    ? t("Notifications need this page running.","Aviseringar kräver att sidan körs.")
    : t("Reminders appear here while the page is active.","Påminnelser visas här när sidan är aktiv.");
  if (!state.reminders.some(r=>r.enabled) || mode === "unavailable" || mode === "granted") return;
  if (mode === "denied") {
    delivery.textContent += " " + t("Allow notifications in this site’s permissions.","Tillåt aviseringar i webbplatsens behörigheter.");
  } else {
    delivery.insertAdjacentHTML("beforeend",`<button id="enable-notifications" class="text-action">${t("Enable notifications")}</button>`);
    $("#enable-notifications").onclick = ()=>openSheet("permission","#enable-notifications");
  }
}
function renderReminderEditor(body) {
  const rule = state.reminders.find(r=>r.id===editingRule);
  if (!rule) return back();
  $("#sheet header").insertAdjacentHTML("beforeend",`<button id="remove-reminder">${t("Remove")}</button>`);
  $("#remove-reminder").onclick = () => {
    state.reminders.splice(state.reminders.indexOf(rule),1);
    saveRule();
    stack.at(-1).focus = "#add-rule";
    back();
  };
  const fields = [["days",999,"Days"],["hour",23,"Hours"],["minute",59,"Minutes"]];
  body.innerHTML = `<div class="rule-wheels">${fields.map(([key,max,name]) => `<div>
    <div class="wheel-caption">${t(name)}</div>
    <div class="wheel-wrap"><div class="wheel" tabindex="0" role="spinbutton" id="rule-${key}" aria-label="${t(name)}" aria-valuemin="0" aria-valuemax="${max}">
      ${Array.from({length:max+1},(_,n)=>`<button tabindex="-1">${n}</button>`).join("")}
    </div></div></div>`).join("")}</div>
    <div class="weekdays">${[1,2,3,4,5,6,7].map(n=>`<button data-weekday="${n}" aria-label="${weekday(n)}" aria-pressed="${rule.weekdays.includes(n)}">${weekday(n).slice(0,2)}</button>`).join("")}</div>`;
  for (const [key,max] of fields) {
    const wheel = $("#rule-"+key);
    function sync(n, scroll = true) {
      n = Math.min(max,Math.max(0,n));
      wheel.children[rule[key]].classList.remove("selected");
      wheel.children[n].classList.add("selected");
      wheel.setAttribute("aria-valuenow",n);
      if (scroll) wheel.scrollTop = n*48;
      if (rule[key] !== n) { rule[key] = n; saveRule(); }
    }
    sync(rule[key]);
    wheel.onscroll = ()=>sync(Math.round(wheel.scrollTop/48),false);
    wheel.onclick = e=>{ if(e.target.matches("button")) sync(+e.target.textContent); };
    wheel.onkeydown = e=>{
      const n = rule[key];
      const next = {ArrowDown:n+1,ArrowUp:n-1,PageDown:n+10,PageUp:n-10,Home:0,End:max}[e.key];
      if (next !== undefined) {e.preventDefault(); sync(next);}
    };
  }
  body.querySelectorAll("[data-weekday]").forEach(b=>b.onclick=()=>{
    const n = +b.dataset.weekday, active = rule.weekdays.includes(n);
    if (active && rule.weekdays.length===1)
      return notify(t("Keep at least one weekday.","Behåll minst en veckodag."));
    rule.weekdays = active ? rule.weekdays.filter(x=>x!==n) : [...rule.weekdays,n].sort();
    b.setAttribute("aria-pressed",!active);
    saveRule();
  });
}
async function checkReminders() {
  for (const {rule,days,last} of due(state)) {
    rule.considered = today();
    save();
    const text = !days ? t("No meditation completed today.","Ingen slutförd meditation i dag.")
      : last ? t(`It’s been ${dayCount(days)} since your last meditation.`,`Det har gått ${dayCount(days)} sedan din senaste meditation.`)
      : t(`${dayCount(days)} without a completed meditation.`,`${dayCount(days)} utan en slutförd meditation.`);
    notify(text);
    if (permission() !== "granted") continue;
    try {
      const options = {body:text,tag:"one-breath-"+rule.id,icon:"./icon.svg"};
      const worker = await navigator.serviceWorker?.getRegistration();
      if (worker?.active) await worker.showNotification("One Breath",options);
      else new Notification("One Breath",options);
    } catch (e) { notify(text + " " + e.message); }
  }
}

let selected = today(), count = 7, registering = false, journalDay = today();
const formatDate = (date,year = false) => new Date(date+"T00:00:00Z").toLocaleDateString(t("en-GB","sv-SE"),
  {day:"numeric",month:"short",year:year?"numeric":undefined,timeZone:"UTC"});
const lengthText = n => n == null ? "—" : n < 60 ? Math.floor(n)+" s"
  : n < 3600 ? Math.floor(n/60)+" min" : Math.floor(n/3600)+" h "+Math.floor(n/60%60)+" min";
function renderHistory() {
  const panel = $("#journal");
  const focus = panel.contains(document.activeElement) && document.activeElement.id;
  const scroll = panel.scrollTop, draft = $("#outside-day")?.value;
  const now = today();
  if (selected > now) selected = now;
  const {end,dates,values,delta,total} = period(state,selected,count,now);
  const {current,longest,total:completed,seconds} = stats(state);
  const record = state.days[selected], n = sessions(record), index = dates.indexOf(selected);
  const scale = Math.max(1,...values);
  const sessionText = t(n===1?"1 session":n+" sessions",n+" pass");
  const detail = values[index] === null ? t("No data") : lengthText(values[index])+" · "+sessionText+
    (record?.registered ? " · "+record.registered+" "+t("registered",record.registered===1?"registrerat":"registrerade") : "");
  function stat(label, value) {return `<div class="stat">${value}<small>${t(label)}</small></div>`;}
  panel.innerHTML = `<div>
    <div class="period"><button id="week" aria-pressed="${count===7}">${t("Week")}</button><button id="month" aria-pressed="${count===30}">${t("Month")}</button></div>
    <div class="row period-nav">${iconButton("back","Previous period",'id="previous"')}
      <span>${formatDate(dates[0])} – ${formatDate(end)}</span>
      ${selected===now?"":`<button id="today">${t("Today")}</button>`}
      ${iconButton("next","Next period",'id="next" '+(end===now?"disabled":""))}</div>
    <div class="card">
      <div class="row"><strong>${lengthText(total)}</strong><small>Δ ${delta===null?"—":(delta>0?"+":"")+delta+"%"}</small></div>
      <small>${t(`vs previous ${count} days`,`jämfört med föregående ${count} dagar`)}</small>
      <div id="chart" role="slider" tabindex="0" aria-label="${t("Daily meditation","Daglig meditation")}" aria-valuemin="0" aria-valuemax="${count-1}" aria-valuenow="${index}" aria-valuetext="${formatDate(selected,true)}, ${detail}">
        ${values.map((v,i)=>`<span class="${i===index?"chosen ":""}${v===null?"absent":""}" style="height:${v?Math.max(3,95*v/scale):2}%"></span>`).join("")}
      </div>
      <div class="detail">${formatDate(selected,true)} · ${detail}</div>
    </div>
  </div>
  <div class="card streaks">
    <div class="row">${stat("Current streak",dayCount(current))}${iconButton("info","About meditation streaks",'id="streak-info"')}</div>
    <div class="row gap"><small>${t("Streak gap")}</small>
      <button id="shorter" aria-label="${t("Shorter meditation streak gap")}" ${state.gap===1?"disabled":""}>−</button>
      ${dayCount(state.gap)}${iconButton("add","Longer meditation streak gap",'id="longer" '+(state.gap===30?"disabled":""))}</div>
    <div class="row">${stat("Longest streak",dayCount(longest))}${stat("Sessions",completed)}</div>
    ${stat("Time in app",lengthText(seconds))}
    ${registering?`<form id="outside"><input type="date" id="outside-day" aria-label="${t("Register meditation")}" value="${draft||selected}" required max="${now}"><div class="row">
      <button type="button" id="cancel">${t("Cancel")}</button><button>${t("Confirm")}</button></div></form>`
      :`<button class="text-action" id="register">${t("Register meditation")}</button>`}
    ${state.undoDay?`<div class="undo"><span>${formatDate(state.undoDay,true)} · ${t("registered")}</span><button id="undo-day">${t("Undo")}</button></div>`:""}
  </div>`;
  panel.scrollTop = scroll;
  if (focus) document.getElementById(focus)?.focus({preventScroll:true});
  $("#week").onclick=()=>{count=7;renderHistory();};
  $("#month").onclick=()=>{count=30;renderHistory();};
  $("#previous").onclick=()=>{selected=offset(end,-count);renderHistory();};
  $("#next").onclick=()=>{selected=offset(end,count);renderHistory();};
  if ($("#today")) $("#today").onclick=()=>{selected=now;renderHistory();};
  $("#chart").onclick=e=>{
    const rect = $("#chart").getBoundingClientRect();
    selected = dates[Math.min(count-1,Math.max(0,Math.floor(count*(e.clientX-rect.left)/rect.width)))];
    renderHistory();
  };
  $("#chart").onkeydown=e=>{
    const n = {ArrowLeft:index-1,ArrowRight:index+1,ArrowDown:index-1,ArrowUp:index+1,Home:0,End:count-1}[e.key];
    if (n !== undefined) {e.preventDefault();selected=dates[n]||selected;renderHistory();}
  };
  $("#streak-info").onclick=()=>openSheet("streak-info");
  for (const [name,n] of [["shorter",-1],["longer",1]]) {
    $("#"+name).onclick=()=>{state.gap+=n;save();renderHistory();};
  }
  if (registering) {
    $("#cancel").onclick=()=>{registering=false;renderHistory();$("#register").focus();};
    $("#outside").onsubmit=e=>{
      e.preventDefault();
      selected=$("#outside-day").value;
      register(state,selected);
      registering=false;
      save();
      renderHistory();
      $("#undo-day").focus();
    };
  } else $("#register").onclick=()=>{registering=true;renderHistory();$("#outside-day").focus();};
  if ($("#undo-day")) $("#undo-day").onclick=()=>{undo(state);save();renderHistory();$("#register")?.focus();};
}
$("#history-info").onclick=()=>openSheet("history-info");
$("#history-tab").onclick=()=>{historyVisible=true;render();};
$("#meditate-tab").onclick=()=>{historyVisible=false;render();};
setInterval(()=>{
  if (journalDay !== today()) {
    if (selected === journalDay) selected = today();
    journalDay = today();
    if (historyVisible) renderHistory();
  }
  checkReminders();
}, 10000);
window.addEventListener("focus",()=>{deliveryStatus();checkReminders();});

let offlineTask = null, downloaded = 0, fileCount = 0;
function offlineLabel() {
  const b = $("#offline");
  if (!b) return;
  b.textContent = offlineTask ? t("Cancel","Avbryt")+" · "+downloaded+"/"+fileCount
    : fileCount && downloaded === fileCount ? t("Audio saved · Check again","Ljud sparat · Kontrollera igen")
    : t("Download audio for offline use · 250 MB","Hämta ljud för offlinebruk · 250 MB");
}
async function cacheAudio() {
  if (offlineTask) {offlineTask.abort();return;}
  const task = offlineTask = new AbortController();
  downloaded = fileCount = 0;
  try {
    const sw = await navigator.serviceWorker.getRegistration();
    if (!sw?.active) throw Error(t("Offline storage isn’t ready. Reload and retry.","Offlinelagringen är inte redo. Ladda om och försök igen."));
    const cache = await caches.open("one-breath-audio-v1");
    const {files} = await (await fetch("./audio/provenance.json",{signal:task.signal})).json();
    const queue = files.filter(f=>!f.path.endsWith(".mp3"));
    fileCount = queue.length;
    offlineLabel();
    async function download() {
      while (queue.length) {
        task.signal.throwIfAborted();
        const {path} = queue.shift();
        if (!await cache.match(path)) {
          const response = await fetch(path,{signal:task.signal});
          if (!response.ok) throw Error(path+" · "+response.status);
          await cache.put(path,response);
        }
        downloaded++;
        offlineLabel();
      }
    }
    await Promise.all(Array.from({length:4},download));
  } catch(e) {
    task.abort();
    if (e.name !== "AbortError") notify(t("Audio download failed. Retry here.","Kunde inte hämta ljud. Försök igen här.")+" "+e.message);
  } finally { offlineTask=null;offlineLabel(); }
}
if ("serviceWorker" in navigator)
  navigator.serviceWorker.register("./sw.js").catch(()=>{});
render();
save();
checkReminders();
requestAnimationFrame(frame);

// A tap on the grip exposes the accessible move commands. Touch dragging
// starts only on the grip, so scrolling a long list cannot dismiss the sheet.
function bindGrip(row,event,index) {
  const grip = row.querySelector("[data-move]");
  grip.onpointerdown = down => {
    if (down.pointerType === "mouse" || !down.isPrimary) return;
    grip.setPointerCapture(down.pointerId);
    const sheet = $("#sheet");
    let dragging = false, target, slot, frame, lastY;
    function clear() {
      sheet.querySelectorAll(".insert-before,.insert-after").forEach(el=>el.classList.remove("insert-before","insert-after"));
    }
    function locate() {
      if (!dragging || !grip.isConnected) return;
      const bounds = sheet.getBoundingClientRect();
      const y = Math.max(bounds.top+102,Math.min(bounds.bottom-1,lastY));
      if (y < bounds.top+142) sheet.scrollTop -= 8;
      if (y > bounds.bottom-40) sheet.scrollTop += 8;
      const sections = [...sheet.querySelectorAll(".queue-section")];
      const section = sections.find(s=>s.getBoundingClientRect().bottom>=y)||sections.at(-1);
      target = section.dataset.event;
      const rows = [...section.querySelectorAll(".queue-row")];
      slot = rows.findIndex(r=>{const b=r.getBoundingClientRect();return b.top+b.height/2>y;});
      clear();
      if (slot < 0) {
        slot = rows.length;
        (rows.at(-1)||section.querySelector(".empty-queue")).classList.add("insert-after");
      } else rows[slot].classList.add("insert-before");
      frame=requestAnimationFrame(locate);
    }
    grip.onpointermove = move => {
      lastY = move.clientY;
      if (dragging || Math.abs(lastY-down.clientY)<8) return;
      dragging=true;
      row.classList.add("dragging");
      locate();
    };
    grip.onpointerup = grip.onpointercancel = up => {
      cancelAnimationFrame(frame);
      row.classList.remove("dragging");
      clear();
      grip.onpointermove=grip.onpointerup=grip.onpointercancel=null;
      if (!dragging || up.type==="pointercancel") return;
      // Suppress a synthetic tap when a drag ends back at its starting point.
      grip.onclick = null;
      editCues(()=>{
        state.config.cues=move(state.config.cues,event,index,target,slot);
        state.rotation[event]=state.rotation[target]=-1;
        state.lastChimeEvent=target;
        reorder=null;
      });
    };
  };
}

// A long press reveals the same help keyboard focus and hover provide.
let hintTimer, hinted;
document.addEventListener("pointerdown",e=>{
  clearTimeout(hintTimer);
  hinted=null;
  const item=e.target.closest(".icon[data-tip],.filled[data-tip]");
  if (item && e.pointerType==="touch") hintTimer=setTimeout(()=>{
    hinted=item;
    notify(item.dataset.tip);
  },550);
},true);
for(const event of ["pointerup","pointercancel","pointermove"])
  document.addEventListener(event,()=>clearTimeout(hintTimer),true);
document.addEventListener("click",e=>{
  if (hinted?.contains(e.target)) {e.preventDefault();e.stopImmediatePropagation();}
  hinted=null;
},true);
