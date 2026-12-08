import {
  clone,
  meditationType, voice, withType, withVoice, migratePresets,
  initial,
  timerDefault,
  guidedDefault,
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
migratePresets(state);
if (
  state.session?.status === "running" ||
  state.session?.status === "preparing"
)
  state.session.status = "paused";
let message = state.session
    ? "Session restored paused. Resume when you’re ready."
    : "",
  sheetType = null,
  deletion = null,
  picker = null,
  queueScroll = 0,
  preview = null,
  reorder = null,
  toastTimer,
  preparing = false;
const paths = {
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
  `<button class="icon" aria-label="${escape(label)}" data-tip="${escape(label)}" ${attrs}>${icon(name)}</button>`;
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
  return state.presets.find(p => p.id === state.editing)?.name || "NEW MEDITATION";
}
function pickCue(event) {
  return nextCue(state, event);
}
function complete() {
  const session = state.session;
  if (!session) return;
  checkpoint();
  const day = new Date().toLocaleDateString("en-CA");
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
      ? Math.floor(position / state.config.interval)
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
    if (state.session === session) {
      session.status = "paused";
      preparing = false;
      message = e.message || "Audio could not start. Tap Resume to retry.";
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
$("#sheet-info").onclick = () => openSheet("preset-info");
$("#play").onclick = () =>
  state.session?.status === "running" || preparing ? pause() : start();
$("#stop").onclick = stop;
$("#reset").onclick = stop;
$("#presets").onclick = () => openSheet("presets");
$("#settings").onclick = () => openSheet("settings");
$("#time").onclick = () => editable() && openSheet("time");
$("#pause-value").onclick = () => openSheet("time");
$("#chimes").onclick = () => openSheet("chimes");
$("#mix").onchange = (e) => changed((c) => (c.mix = e.target.checked));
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
function render() {
  const c = state.config,
    s = state.session,
    running = s?.status === "running",
    active = !!s,
    canEdit = editable();
  $("#practice-name").textContent = "";
  $("#presets").textContent = title() + " ▾";
  $("#play").innerHTML = icon(running ? "pause" : "play");
  $("#play").setAttribute(
    "aria-label",
    preparing
      ? "Pause preparation"
      : running
        ? "Pause meditation"
        : s
          ? "Resume meditation"
          : "Start meditation",
  );
  $("#play").dataset.tip = preparing
    ? "Pause"
    : running
      ? "Pause"
      : s
        ? "Resume"
        : "Play";
  $("#reset").style.visibility = active ? "visible" : "hidden";
  $("#stop").style.visibility = active ? "visible" : "hidden";
  $("#time").disabled = !canEdit;
  $("#time").setAttribute(
    "aria-label",
    c.guided ? "Set guided pauses" : "Set meditation duration",
  );
  $("#pause-value").hidden = !c.guided;
  $("#pause-value").disabled = !canEdit;
  $("#pause-value").textContent = `Pause ${c.pause} s`;
  $("#mix-row").hidden = true;
  $("#mix").checked = c.mix;
  $("#mix").disabled = !canEdit;
  $("#interval-row").hidden = !!c.guided;
  $("#interval-label").textContent = intervalLabel(c.interval);
  $("#interval").max = intervals(c.minutes).length - 1;
  $("#interval").value = intervals(c.minutes).indexOf(c.interval);
  $("#interval").disabled = !canEdit;
  $("#interval").setAttribute(
    "aria-valuetext",
    c.interval ? `Every ${intervalLabel(c.interval)}` : "Off",
  );
  for (const selector of ["#time", "#pause-value", "#mix", "#interval"])
    $(selector).setAttribute("aria-description", canEdit ? "" : "Pause meditation before changing settings.");
  $("#status").hidden = !message && !preparing;
  $("#status").textContent = message || (preparing ? "Preparing audio…" : "");
  $("#quick").innerHTML = (c.guided ? [10, 15, 20, 30] : [5, 10, 20, 30])
    .map(
      (v) =>
        `<button aria-label="${v} minutes" ${canEdit ? "" : "disabled"} aria-pressed="${c.guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v}" class="${c.guided ? (c.pause === pauseForMinutes(c.guided, v) ? "selected" : "") : c.minutes === v ? "selected" : ""}" data-minutes="${v}">${v}</button>`,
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
function closeSheet() {
  if (editable()) engine.stopSources();
  preview = null;
  picker = null;
  reorder = null;
  namingPreset = false;
  confirmingDelete = null;
  chimesReturn = null;
  sheetType = null;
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
  if (sheetType === "preset-info") {
    namingPreset = false;
    openSheet("presets");
    $("#sheet-info").focus();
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
  if (sheetType === "chimes" && chimesReturn) { chimesReturn = null; openSheet("time"); return; }
  closeSheet();
}
$("#sheet-close").onclick = backOrClose;
$("#sheet").addEventListener("cancel", (e) => {
  e.preventDefault();
  backOrClose();
});
$("#sheet").addEventListener("click", (e) => {
  if (e.target === $("#sheet")) {
    const r = e.target.getBoundingClientRect();
    if (e.clientY < r.top || e.clientX < r.left || e.clientX > r.right)
      closeSheet();
  }
});
function openSheet(type) {
  if (preparing && type !== "presets") return;
  if (editable()) engine.stopSources();
  preview = null;
  picker = null;
  sheetType = type;
  $("#sheet").dataset.kind = type === "preset-info" ? "presets" : type;
  $("#sheet").setAttribute("aria-label", {
    presets: "Meditation presets", "preset-info": "About meditation presets",
    settings: "Settings", time: "Meditation duration", chimes: "Chimes", info: "How it works",
  }[type]);
  $("#sheet-status").hidden = true;
  $("#sheet-info").hidden = type !== "presets";
  const back = type === "preset-info";
  $("#sheet-close").innerHTML = icon(back ? "back" : "close");
  $("#sheet-close").setAttribute("aria-label", back ? "Back to presets" : "Close");
  $("#sheet-close").dataset.tip = back ? "Back to presets" : "Close";
  $("#sheet-label").textContent = "";
  $("#sheet-body").innerHTML = "";
  if (!$("#sheet").open) $("#sheet").showModal();
  renderSheet();
}
function menuAction(label, name, fn) {
  const b = document.createElement("button");
  b.innerHTML = icon(name) + escape(label);
  b.onclick = fn;
  return b;
}
function renderSheet() {
  if (!sheetType) return;
  const body = $("#sheet-body");
  if (sheetType === "settings") {
    body.innerHTML = '<div class="menu"></div>';
    const list = body.firstChild;
    const fullscreenAction = menuAction("Fullscreen", "fullscreen", fullscreen);
    fullscreenAction.dataset.fullscreen = "";
    list.append(
      menuAction("How it works", "info", () => openSheet("info")),
      fullscreenAction,
      menuAction("Export backup", "download", backup),
      menuAction("Restore backup", "upload", restore),
    );
    syncFullscreenAction();
  }
  if (sheetType === "preset-info")
    body.innerHTML = `<div class="notes"><p>Presets are optional snapshots of duration, interval and all Start, Interval and End sounds and vibrations. Your normal settings and Play work without a preset.</p><p>Use a row to select its current setup, including while playing. Its pen renames it in place and reveals confirmed deletion. Reset restores the saved version; Save replaces that version; + copies the complete working setup as NEW MEDITATION. Ordinary edits persist independently for each preset. Any preset can use Chimes, Guided Breath or Guided Body Scan in the time editor.</p><p>Breath and Body Scan use whole-second practice pauses. Tap the clock to change them, including the silence already in the ten-minute practice. Lower values shorten it; zero keeps complete speech, natural joins and the protected closing. Shortcuts choose the nearest whole-second pause and the clock shows the actual total. Glen and Henry offer their delivered recordings; Henry Mixed varies Breath openings and middle order. Body Scan stays feet to head. Default keeps your timer setup.</p><p>Loading never starts meditation. It replaces a paused session with the selected setup, ready for Play. Switching ends the current practice and keeps elapsed practice time, without recording a completion. Editing a paused setup also returns it to ready. Deleting a preset leaves your current settings unchanged. Undo restores the most recently deleted snapshot without loading it.</p></div>`;
  if (sheetType === "info")
    body.innerHTML = `<div class="notes"><p>Tap the clock for the snapping minute or practice-pause wheel. Settings apply immediately. Pause before changing a running practice. A changed paused setup returns to Play without a completion.</p><p>Presets are optional snapshots. Names edit in place; load using the row, then save changes back explicitly. Loading never starts playback. Breath can mix approved openings and middle sections once per session. Body Scan keeps feet-to-head order. Guided cues stay Double at Start and End, without intervals.</p><p>Each sound or vibration is an ordered occurrence. Entries rotate separately for Start, Interval and End. Duplicates keep their own positions; previews do not advance rotation. Drag a grip to move an entry, or tap it for movement controls. An empty section is silent. New cues replace the previous tail. Resume is quiet.</p><p>Audio is prepared after Play. Keep this page open for playback. Browsers and mobile screen locks can suspend or stop audio; this page cannot offer Android’s background-service guarantee. Interruptions pause for explicit Resume. Reopening restores the last checkpoint paused, without skipping unheard guidance. Headphone removal behavior depends on your browser. Vibration is available only in browsers with vibration support; strength and fades differ from Android.</p><p>Settings, presets and daily practice aggregates stay in this browser. Export a backup before clearing site data. There is no account, analytics, backend or automatic phone sync. Guided audio is downloaded from this static site on first use.</p></div>`;
  if (sheetType === "time") renderWheel();
  if (sheetType === "presets") renderPresets();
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
const presetDrafts = new Map();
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
    `${timeHeader(c)}<div class="time-total">${guided ? "" : iconButton("bell", "Chimes", 'id="time-chimes"')}<div class="wheel-total">${clock(duration(c))}</div>${guided ? voiceControl(c) : ""}</div>${guided ? '<div class="wheel-caption">Pause</div>' : ""}<div class="wheel-wrap"><div class="wheel" tabindex="0" role="spinbutton" aria-label="${guided ? "Practice pause seconds" : "Meditation minutes"}" aria-valuemin="${min}" aria-valuemax="${max}" aria-valuenow="${value}">${Array.from({ length: max - min + 1 }, (_, i) => `<button tabindex="-1" data-value="${i + min}">${i + min}</button>`).join("")}</div><span class="wheel-unit">${guided ? "s" : "min"}</span>${guided ? "" : `<div class="wheel-interval"><span class="wheel-bell">${icon(c.interval ? "bell" : "mute")}</span><span id="wheel-interval-value">${intervalLabel(c.interval)}</span><input id="wheel-interval" type="range" aria-label="Interval chime"></div>`}</div><div class="quick sheet-quick"></div>`;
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
    $("#wheel-interval-value").textContent = intervalLabel(c.interval);
    $(".wheel-bell").innerHTML = icon(c.interval ? "bell" : "mute");
    input.max = intervals(c.minutes).length - 1;
    input.value = intervals(c.minutes).indexOf(c.interval);
    input.setAttribute("aria-valuetext", intervalLabel(c.interval));
    input.oninput = (e) => {
      changed((c) => (c.interval = intervals(c.minutes)[+e.target.value]));
      syncWheel(false);
    };
  }
  $(".sheet-quick").innerHTML = (guided ? [10, 15, 20, 30] : [5, 10, 20, 30])
    .map(
      (v) =>
        `<button data-minutes="${v}" aria-pressed="${guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v}" class="${(guided ? c.pause === pauseForMinutes(c.guided, v) : c.minutes === v) ? "selected" : ""}" aria-label="${v} minutes">${v}</button>`,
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
  return `<div class="time-header"><input id="time-name" aria-label="Meditation name" maxlength="80" value="${escape(title())}"><select id="meditation-type" aria-label="Meditation type">${[["chimes","Chimes"],["breath","Guided Breath"],["body","Guided Body Scan"]].map(([id,label]) => `<option value="${id}" ${meditationType(c) === id ? "selected" : ""}>${label}</option>`).join("")}</select></div>`;
}
function voiceControl(c) {
  return `<select id="guided-voice" aria-label="Guided voice">${[["glen","Glen"],["henry","Henry"],...(meditationType(c) === "breath" ? [["mixed","Henry Mixed"]] : [])].map(([id,label]) => `<option value="${id}" ${voice(c) === id ? "selected" : ""}>${label}</option>`).join("")}</select>`;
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
function renderPresets() {
  const body = $("#sheet-body"), old = body.querySelector(".preset-list")?.scrollTop ?? presetScroll;
  body.innerHTML = `<div class="preset-actions">${iconButton("upload","Reset to saved settings",'id="preset-reset"')}${iconButton("download","Save current settings",'id="preset-save"')}${iconButton("add","New meditation",'id="new-preset"')}</div>${deletion ? `<div class="undo"><span>Deleted ${escape(deletion.preset.name)}</span><button id="undo">Undo</button></div>` : ""}<div class="preset-list">${state.presets.map(p => `<div class="preset ${state.editing === p.id ? "selected" : ""}" data-id="${p.id}">${namingPreset === p.id ? `<input aria-label="Preset name" maxlength="80" value="${escape(p.name)}">${confirmingDelete === p.id ? `<div class="delete-confirm"><span>Delete ${escape(p.name)}?</span><button data-keep>Keep</button><button data-confirm>Delete</button></div>` : iconButton("close",`Delete preset ${p.name}`,"data-delete")}` : `<button class="preset-select" aria-label="Load preset ${escape(p.name)}"><span>${escape(p.name)}</span><small>${clock(duration(p.current || p.config))}</small></button>${iconButton("edit",`Rename preset ${p.name}`,"data-rename")}`}</div>`).join("")}</div>`;
  $(".preset-list").scrollTop = old;
  $(".preset-list").onscroll = e => presetScroll = e.target.scrollTop;
  $("#preset-reset").disabled = !state.presets.some(p => p.id === state.editing);
  $("#preset-reset").onclick = () => { const p = state.presets.find(p => p.id === state.editing); if (p) replaceConfiguration(p.config); };
  $("#preset-save").onclick = () => {
    let p = state.presets.find(p => p.id === state.editing);
    if (!p) { rename(null,"NEW MEDITATION"); p = state.presets.find(p => p.id === state.editing); }
    p.config = clone(state.config); save(); renderPresets(); notify("Saved " + p.name);
  };
  $("#new-preset").onclick = () => {
    const p = { id: crypto.randomUUID(), name: "NEW MEDITATION", config: clone(state.config), current: clone(state.config) };
    save(); state.presets.push(p); state.editing = p.id; save(); renderPresets(); render();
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
      deletion={preset:clone(state.presets[index]),index}; state.presets.splice(index,1);
      if(state.editing === id) state.editing=null;
      namingPreset=false; confirmingDelete=null; save(); renderPresets(); render();
    });
  });
  $("#undo")?.addEventListener("click", () => { state.presets.splice(deletion.index,0,deletion.preset); deletion=null; save(); renderPresets(); });
}
function entryName(item) {
  return [
    sounds.find((s) => s[0] === item.sound)?.[1],
    item.vibration
      ? `${item.vibration[0].toUpperCase() + item.vibration.slice(1)} vibration`
      : null,
  ]
    .filter(Boolean)
    .join(" · ");
}
function entryLabel(item) {
  const sound = sounds.find((s) => s[0] === item.sound)?.[1];
  const vibration = item.vibration &&
    item.vibration[0].toUpperCase() + item.vibration.slice(1);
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
  const pickerControlFocus = document.activeElement?.dataset.pickerType;
  $("#sheet-close").innerHTML = icon(picker ? "back" : "close");
  $("#sheet-close").setAttribute("aria-label", picker ? "Back to chimes" : "Close");
  $("#sheet-close").dataset.tip = picker ? "Back to chimes" : "Close";
  $("#sheet").dataset.picker = String(!!picker);
  $("#sheet-label").innerHTML = picker
    ? `<span>${picker.event[0].toUpperCase() + picker.event.slice(1)}</span><div class="picker-switch">${iconButton("bell", "Sounds", 'data-picker-type="sound" aria-pressed="' + (picker.type === "sound") + '"')}${iconButton("vibrate", "Vibrations", 'data-picker-type="vibration" aria-pressed="' + (picker.type === "vibration") + '"')}</div>`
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
            `<section class="queue-section" data-event="${event}"><div class="queue-head"><span>${event[0].toUpperCase() + event.slice(1)}</span>${iconButton("add", `Add ${event} sound or vibration`, "data-add")}</div>${state.config.cues[event].length ? "" : `<div class="empty-queue" aria-label="${event} sound Off">${icon("mute")}</div>`}<ol class="queue">${state.config.cues[
              event
            ]
              .map(
                (item, i) =>
                  `<li class="queue-row" draggable="true" data-index="${i}">${iconButton("grip", `Move ${entryName(item)}`, "data-move")}<span class="entry-name">${entryLabel(item)}</span>${iconButton(preview === `${event}:${i}` ? "stop" : "play", `Preview ${entryName(item)}`, "data-preview " + (!editable() ? "disabled" : ""))}${iconButton("close", `Remove ${entryName(item)}`, "data-remove")}</li>${
                    reorder?.event === event && reorder.index === i
                      ? `<li class="reorder" data-index="${i}">${i > 0 ? iconButton("up", "Move earlier", "data-up") : ""}${i < state.config.cues[event].length - 1 ? iconButton("down", "Move later", "data-down") : ""}${[
                          "start",
                          "interval",
                          "end",
                        ]
                          .filter((t) => t !== event)
                          .map(
                            (t) =>
                              `<button data-transfer="${t}">Move to ${t[0].toUpperCase() + t.slice(1)}</button>`,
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
          renderChimes();
          setTimeout(() => {
            if (preview === `${event}:${i}`) {
              preview = null;
              if (sheetType === "chimes") renderChimes();
            }
          }, time * 1000);
        } catch (e) {
          notify(e.message);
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
          await engine.preview(
            picker.type === "sound"
              ? { sound: b.dataset.pickPreview }
              : { vibration: b.dataset.pickPreview },
          );
        } catch (e) {
          notify(e.message);
        }
      }),
  );
  if (pickerControlFocus)
    $("#sheet").querySelector(`[data-picker-type="${pickerControlFocus}"]`)?.focus({ preventScroll: true });
  if (body.querySelector(".picker-options"))
    body.querySelector(".picker-options").scrollTop = pickerScroll;
  if (focused)
    body
      .querySelector(`[data-pick="${focused}"]`)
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
  return `<div class="picker"><div class="picker-options">${choices.map(([id, label]) => `<div class="pick-option"><button data-pick="${id}" aria-label="Add ${escape(label)}"><span>${escape(label)}</span>${icon("add")}</button>${iconButton("play", `Preview ${label}`, `data-pick-preview="${id}" ${editable() ? "" : "disabled"}`)}</div>`).join("")}</div></div>`;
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
    (active ? "Exit fullscreen" : "Fullscreen");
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
  if (
    !s.days ||
    typeof s.days !== "object" ||
    !s.rotation ||
    ["start", "interval", "end"].some(
      (e) => !Number.isInteger(s.rotation[e]) || s.rotation[e] < -1,
    ) ||
    s.presets.length > 500 ||
    new Set(s.presets.map((p) => p.id)).size !== s.presets.length
  )
    throw Error("Invalid saved meditation data.");
  for (const c of [
    s.config,
    ...(s.timerConfig ? [s.timerConfig] : []),
    ...s.presets.flatMap((p) => [p.config, ...(p.current ? [p.current] : [])]),
  ]) {
    if (
      !Number.isInteger(c.minutes) ||
      c.minutes < 1 ||
      c.minutes > 180 ||
      !Number.isInteger(c.interval) ||
      !intervals(c.minutes).includes(c.interval) ||
      !["guided-meditation", "body-scan", "breath-glen-a", "body-scan-glen-a", "body-scan-current", null].includes(c.guided)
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
    s.presets.some(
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
    if (s1.plan) {
      const c = { ...s.config, mix: false },
        choices = s1.plan.choices;
      const base = plan(c);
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
  }
}, 1000);
function frame() {
  if (state.session?.status === "running") draw();
  requestAnimationFrame(frame);
}
render();
save();
requestAnimationFrame(frame);
