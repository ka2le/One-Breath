import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import {
  plan, legacyPlan,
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
    const p = plan(c, () => 0);
    assert.ok(Math.abs(p.frames / RATE - min) < 0.001);
    c.pause = 300;
    assert.equal(plan(c, () => 0).frames - p.frames, 300 * gaps * RATE);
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
  assert.equal(provenance.files.length, 444);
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

test("legacy checkpoints retain their original ordered PCM and protected tails", () => {
  for (const id of ["breath-glen-a", "body-scan-glen-a", "body-scan-current"]) {
    const c = guidedDefault(id), p = legacyPlan(c);
    assert.ok(p.spans.every(s => s.frames > 0));
    assert.equal(p.choices.length, id === "breath-glen-a" ? 9 : 29);
    assert.deepEqual(plan(c, Math.random, p.choices), p);
    assert.equal(p.frames - p.spans.at(-1).start - p.spans.at(-1).frames,
      id === "breath-glen-a" ? 362080 : id === "body-scan-glen-a" ? 584896 : 4 * RATE);
    if (id === "body-scan-current") for (const minutes of [10,14,20,30]) {
      const gap=pauseForMinutes(id, minutes), total=duration({...c,pause:gap});
      assert.ok(Math.abs(total - minutes*60) <= (p.choices.length-1)/2);
    }
  }
});

test("type/voice replacements preserve total, same-choice identity, legacy sessions and saved versions", () => {
  const c={...guidedDefault("guided-meditation"),mix:true};
  assert.equal(withType(c,"breath"),c);
  assert.equal(withVoice(c,"henry"),c);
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

import {routes} from "../studio.js";
import {prepareJournal, register, undo, stats, period, newReminder, due, offset} from "../journal.js";
import {setLanguage, displayName} from "../language.js";
test("studio routes preserve every authored span and linked choice, including mixed playback",()=>{
  const files = new Set();
  for (const [id,key,nominal,links] of [
    ["breath-glen-a","breath",52,[]], ["body-scan-glen-a","body_scan",18,[]],
    ["vision","vision",47,[[1,2],[7,8]]], ["sound","sound",39,[[2,3],[4,6],[7,9]]],
    ["together","together",43,[[3,8]]],
  ]) {
    const config = guidedDefault(id);
    assert.equal(config.pause,nominal);
    assert.equal(duration(config),id==="body-scan-glen-a"?840:600);
    for (const variant of ["a","b"]) {
      const session = plan(config, ()=>variant==="a"?0:.9);
      let cursor = 0;
      const spans = [];
      for (const s of routes[key+"_"+variant]) {
        for (const span of s.spans) {
          files.add(span.clip);
          spans.push({...span,start:span.start+cursor});
        }
        cursor+=s.fixed+s.quiet;
      }
      assert.deepEqual(spans,session.spans);
      assert.equal(session.frames,cursor);
      assert.equal(cursor,duration(config)*RATE);
    }
    for (let i=0;i<30;i++) {
      const session = plan(config);
      assert.equal(session.frames,duration(config)*RATE);
      assert.deepEqual(plan(config,()=>assert.fail(),session.choices),session);
      for(const [a,b] of links) {
        assert.equal(new Set(session.choices.slice(a-1,b)).size,1);
        const invalid = [...session.choices];
        invalid[b-1] = invalid[a-1]==="a"?"b":"a";
        assert.throws(()=>plan(config,Math.random,invalid.join("")));
      }
      for(const pause of [0,1,nominal-1,300]) {
        const adjusted = plan({...config,pause}, Math.random,session.choices);
        assert.equal(adjusted.spans.length,session.spans.length);
        for(const [n,s] of adjusted.spans.entries()) {
          assert.equal(s.clip,session.spans[n].clip);
          assert.equal(s.frames,session.spans[n].frames);
          assert.ok(s.start+s.frames<=(adjusted.spans[n+1]?.start??adjusted.frames));
        }
        assert.equal(pauseForMinutes(id,duration({...config,pause})/60),pause);
      }
    }
  }
  assert.equal(files.size,247);
});
test("migration adds only new starters once, keeps edited names, deleted starters and old plans",()=>{
  const s=initial();
  delete s.studioPresets;
  s.presets=s.presets.slice(1,3);
  s.presets[0].name="Custom";
  s.editing="breath";
  s.config=clone(s.presets[0].config);
  s.session={plan:legacyPlan(s.config),status:"paused"};
  const old=clone(s.session);
  migratePresets(s);
  assert.deepEqual(s.presets.map(p=>p.name),["Custom","Body Scan","Vision","Sound","Together"]);
  setLanguage("sv");
  assert.deepEqual(s.presets.map(displayName),["Custom","Kroppsskanning","Syn","Ljud","Helhet"]);
  setLanguage("en");
  s.presets.pop();
  migratePresets(s);
  assert.equal(s.presets.length,4);
  assert.deepEqual(s.session,old);
  assert.equal(withType(guidedDefault("guided-meditation"),"vision").guided,"vision");
  assert.equal(voice(withType(initial().config,"body")),"glen");
});
test("manual registration, gaps, no invented minutes, daily totals and durable latest Undo",()=>{
  const s=initial();
  prepareJournal(s);
  s.historySince="2026-03-26";
  s.days["2026-03-26"]={seconds:60,completed:1};
  register(s,"2026-03-26","2026-03-29");
  register(s,"2026-03-29","2026-03-29");
  assert.deepEqual(stats(s,"2026-03-29"),{current:2,longest:2,total:3,seconds:60});
  assert.equal(stats(s,"2026-04-02").current,0);
  assert.equal(period(s,"2026-03-29",7,"2026-03-29").total,60);
  assert.equal(period(s,"2026-03-29",7,"2026-03-29").delta,null);
  s.gap=2;
  assert.equal(stats(s,"2026-03-29").longest,1);
  assert.throws(()=>register(s,"2026-03-30","2026-03-29"));
  assert.equal(offset("2026-03-29",1),"2026-03-30");
  const restored=clone(s);
  prepareJournal(restored);undo(restored);undo(restored);
  assert.equal(stats(restored,"2026-03-29").total,2);
});
test("independent local reminder eligibility across DST, selected weekdays, registration and Undo",()=>{
  const s=initial();
  prepareJournal(s); s.trackingSince="2026-03-27";
  s.reminders=[newReminder(), {...newReminder(),days:3,weekdays:[1]}];
  const mon=new Date(2026,2,30,20,0);
  assert.equal(due(s,new Date(2026,2,29,20,0)).length,1);
  assert.equal(due(s,mon).length,2);
  assert.equal(due(s,new Date(2026,2,30,20,1)).length,0);
  s.reminders[0].enabled=false;
  register(s,"2026-03-30","2026-03-30");
  assert.equal(due(s,mon).length,0);
  undo(s);
  assert.equal(due(s,mon).length,1);
  s.reminders[1].considered="2026-03-30";
  assert.equal(due(s,mon).length,0);
});
