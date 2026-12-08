import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import {
  plan,
  guidedDefault,
  pauseForMinutes,
  duration,
  intervals,
  resizeInterval,
  move,
  initial,
  nextCue,
  clone,
  RATE,
  recordPractice,
  meditationType, voice, withType, withVoice, migratePresets,
} from "../model.js";
import { pcm, wavHeader, silence } from "../audio.js";
test("current all-A whole-second plans and protected closing", () => {
  for (const [id, min, gaps] of [
    ["guided-meditation", 178.804, 8],
    ["body-scan", 309.58, 11],
  ]) {
    const c = guidedDefault(id);
    assert.equal(c.pause, id === "body-scan" ? 26 : 53);
    c.pause = 0;
    const p = plan(c);
    assert.ok(Math.abs(p.frames / RATE - min) < 0.001);
    c.pause = 300;
    assert.equal(plan(c).frames - p.frames, 300 * gaps * RATE);
    const ending = p.spans.slice(-5);
    for (let i = 0; i < 4; i++)
      assert.equal(
        ending[i + 1].start - ending[i].start - ending[i].frames,
        [2, 3, 6, 5][i] * RATE,
      );
    assert.equal(p.frames - ending[4].start - ending[4].frames, 4 * RATE);
  }
});
test("mix preserves complete catalogue, boundaries and immutable choices", () => {
  for (let seed = 1; seed < 30; seed++) {
    let x = seed;
    const random = () => ((x = (x * 16807) % 2147483647) - 1) / 2147483646;
    const p = plan(
      { ...guidedDefault("guided-meditation"), mix: true },
      random,
    );
    assert.equal(new Set(p.choices.map((x) => x.id)).size, 9);
    assert.equal(p.choices[0].id, "arrive-choose");
    assert.equal(p.choices[7].id, "fresh-sensation");
    assert.equal(p.choices[8].id, "finish-expanded");
    assert.equal(JSON.stringify(p), JSON.stringify(clone(p)));
    for (let i = 1; i < p.spans.length; i++)
      assert.ok(
        p.spans[i].start >= p.spans[i - 1].start + p.spans[i - 1].frames,
      );
  }
});
test("shortcuts, interval bounds and duration resize retain Off/custom", () => {
  assert.equal(pauseForMinutes("guided-meditation", 10), 53);
  assert.equal(pauseForMinutes("body-scan", 10), 26);
  assert.ok(duration(guidedDefault("guided-meditation")) > 600);
  assert.equal(resizeInterval(0, 10, 5), 0);
  assert.equal(resizeInterval(120, 10, 5), 60);
  for (let m = 1; m <= 180; m++)
    for (const n of intervals(m))
      assert.ok(n === 0 || (n >= m * 60 * 0.01 && n <= m * 60 * 0.99));
});
test("duplicate occurrences rotate independently, move and transfer without loss", () => {
  const s = initial();
  s.config.cues.start = [
    { sound: "chime" },
    { sound: "chime" },
    { vibration: "double" },
  ];
  assert.deepEqual(nextCue(s, "start"), { sound: "chime" });
  assert.equal(s.rotation.start, 0);
  nextCue(s, "start");
  assert.equal(s.rotation.start, 1);
  nextCue(s, "start");
  assert.equal(s.rotation.start, 2);
  const moved = move(s.config.cues, "start", 1, "end", 0);
  assert.equal(moved.start.length, 2);
  assert.equal(moved.end.length, 2);
  assert.equal(s.config.cues.start.length, 3);
});
test("all distributable audio hashes match Android runtime bytes", () => {
  const provenance = JSON.parse(
    readFileSync(new URL("../audio/provenance.json", import.meta.url)),
  );
  assert.equal(provenance.files.length, 197);
  for (const file of provenance.files) {
    const bytes = readFileSync(new URL("../" + file.path, import.meta.url));
    assert.equal(
      createHash("sha256").update(bytes).digest("hex"),
      file.sha256,
      file.path,
    );
    if (file.frames)
      assert.equal(
        pcm(
          bytes.buffer.slice(
            bytes.byteOffset,
            bytes.byteOffset + bytes.byteLength,
          ),
        ).byteLength,
        file.frames * 2,
      );
  }
});
test("timer silence and generated WAV header have exact media duration", async () => {
  const data = await silence(60).arrayBuffer(),
    v = new DataView(data);
  assert.equal(v.getUint32(24, true), 8000);
  assert.equal(v.getUint32(40, true), 480000);
  assert.ok(new Uint8Array(data, 44).every((x) => x === 128));
  assert.equal(new DataView(wavHeader(88200)).getUint32(40, true), 88200);
});

test("daily practice aggregates split across local midnight without a raw timeline", () => {
  const days = {},
    end = new Date(2026, 11, 5, 0, 0, 10).getTime();
  recordPractice(days, 30, end);
  assert.equal(days["2026-12-04"].seconds, 20);
  assert.equal(days["2026-12-05"].seconds, 10);
  assert.equal(Object.keys(days["2026-12-04"]).join(","), "seconds,completed");
});

test("delivered narrators retain complete ordered PCM and nearest attainable duration", () => {
  for (const id of ["breath-glen-a", "body-scan-glen-a", "body-scan-current"]) {
    const c = guidedDefault(id), p = plan(c);
    assert.ok(p.spans.every(s => s.frames > 0));
    assert.equal(p.choices.length, id === "breath-glen-a" ? 9 : 29);
    assert.deepEqual(plan({...c, mix:true}).choices, p.choices);
    assert.equal(p.frames - p.spans.at(-1).start - p.spans.at(-1).frames,
      id === "breath-glen-a" ? 362080 : id === "body-scan-glen-a" ? 584896 : 4 * RATE);
    for (const minutes of [10,14,20,30]) {
      const gap=pauseForMinutes(id, minutes), total=duration({...c,pause:gap});
      assert.ok(Math.abs(total - minutes*60) <= (p.choices.length-1)/2);
    }
  }
});

test("type/voice replacements preserve total, same-choice identity, legacy sessions and saved versions", () => {
  const c={...guidedDefault("guided-meditation"),mix:true};
  assert.equal(withType(c,"breath"),c);
  assert.equal(withVoice(c,"mixed"),c);
  const body=withType(c,"body");
  assert.equal(meditationType(body),"body"); assert.equal(voice(body),"henry");
  assert.ok(Math.abs(duration(body)-duration(c))<=14);
  const timer=withType(body,"chimes");
  assert.equal(meditationType(timer),"chimes"); assert.equal(timer.interval, intervals(timer.minutes).find(x=>x===timer.interval));
  const state=initial(), original=clone(state.presets[0].config);
  state.config.minutes=22; state.session={status:"paused",plan:{recording:"guided-meditation"}};
  migratePresets(state);
  assert.deepEqual(state.presets[0].config,original);
  assert.equal(state.presets[0].current.minutes,22);
  assert.equal(state.session.plan.recording,"guided-meditation");
  state.presets=[]; migratePresets(state); assert.deepEqual(state.presets,[]);
});
