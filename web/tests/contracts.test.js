import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import {
  plan, legacyPlan, guidance, makePreview, savedPreview, presetHash, readPresetHash,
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
import { pcm, wavHeader, silence, exportAudio, presetAudio, allowBackgroundAudio } from "../audio.js";
test("legacy all-A whole-second plans and protected closing", () => {
  for (const [id, min, gaps] of [
    ["guided-meditation", 178.804, 8],
    ["body-scan", 309.58, 11],
  ]) {
    const c = guidedDefault(id);
    assert.equal(c.pause, id === "body-scan" ? 26 : 53);
    c.pause = 0;
    const p = legacyPlan(c, () => 0);
    assert.ok(Math.abs(p.frames / RATE - min) < 0.001);
    c.pause = 300;
    assert.equal(legacyPlan(c, () => 0).frames - p.frames, 300 * gaps * RATE);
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
    assert.equal(new Set(p.choices.route.map((x) => x.id)).size, 9);
    assert.equal(p.choices.route[0].id, "arrive-choose");
    assert.equal(p.choices.route[7].id, "fresh-sensation");
    assert.equal(p.choices.route[8].id, "finish-expanded");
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
  assert.ok(Math.abs(duration(guidedDefault("guided-meditation"))-600)<4);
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
test("all distributable audio hashes and PCM lengths match the runtime manifest", () => {
  const provenance = JSON.parse(
    readFileSync(new URL("../audio/provenance.json", import.meta.url)),
  );
  assert.equal(provenance.files.length, 512);
  assert.equal(new Set(provenance.files.map(f => f.path)).size, provenance.files.length);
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
  assert.equal(state.presets.at(-1).config.minutes,22);
  assert.equal(state.presets.at(-1).id,state.editing);
  assert.equal(state.presets.at(-1).name,"Default (edited)");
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
    ["together","together",43,[[3,8]]], ["one-at-a-time","one_at_a_time",46,[[5,7]]],
  ]) {
    const config = guidedDefault(id);
    assert.equal(config.pause,nominal);
    assert.equal(duration(config),id==="body-scan-glen-a"?840:600);
    for (const variant of ["a","b"]) {
      const session = plan(config, Math.random, variant.repeat(guidance(config).full));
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
        assert.equal(new Set(session.choices.route.slice(a-1,b)).size,1);
        const invalid = [...session.choices.route];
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
  assert.equal(files.size,287);
});
test("migration adds only new starters once, keeps edited names, deleted starters and old plans",()=>{
  const s=initial();
  delete s.studioPresets;
  delete s.oneAtATime;
  delete s.deepBreath;
  s.presets=s.presets.slice(1,3);
  s.presets[0].name="Custom";
  s.editing="breath";
  s.config=clone(s.presets[0].config);
  s.session={plan:legacyPlan(s.config),status:"paused"};
  const old=clone(s.session);
  migratePresets(s);
  assert.deepEqual(s.presets.map(p=>p.name),["Custom","Body Scan","Vision","Sound","Split attention","One at a Time","Deep Breath"]);
  setLanguage("sv");
  assert.deepEqual(s.presets.map(displayName),["Custom","Kroppsskanning","Syn","Ljud","Delad uppmärksamhet","En sak i taget","Djupandning"]);
  setLanguage("en");
  s.presets.pop();
  migratePresets(s);
  assert.equal(s.presets.length,6);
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

import {removeRegistration} from "../journal.js";
test("Remove 1 and Undo leave in-app minutes and completions in place",()=>{
  const s=initial(),date="2026-12-19";
  s.days[date]={seconds:120,completed:1};
  register(s,date,date);
  removeRegistration(s,date);
  assert.equal(s.days[date].registered,0);
  prepareJournal(s);
  undo(s);
  assert.deepEqual(s.days[date],{seconds:120,completed:1,registered:1});
  removeRegistration(s,date);removeRegistration(s,date);
  assert.equal(s.days[date].completed,1);
});
test("all section counts preserve mandatory positions, compatible choices and precise closing",()=>{
  const preview=makePreview(871763);
  for (const id of ["breath-glen-a","body-scan-glen-a","guided-meditation","body-scan-current",
      "vision","sound","together","one-at-a-time","deep-breath"]) {
    const c=guidedDefault(id), {min,full,positions}=guidance(c);
    const original=preview(c);
    for(let n=min;n<=full;n++) {
      const config={...c,sections:n};
      const current=preview(config), zero=preview({...config,pause:0});
      assert.equal(current.choices.omitted.length,full-n);
      assert.ok(current.choices.omitted.every(i=>positions.includes(i)));
      assert.deepEqual(current.choices.route,original.choices.route);
      assert.deepEqual(current.choices,zero.choices);
      assert.deepEqual(plan(config,()=>assert.fail(),current.choices),current);
      for(const draw of [current,zero]) {
        assert.equal(draw.frames,draw.spans.at(-1).start+draw.spans.at(-1).frames);
        for (let i=1;i<draw.spans.length;i++)
          assert.ok(draw.spans[i].start>=draw.spans[i-1].start+draw.spans[i-1].frames);
        if(n<full) assert.equal(draw.spans.at(-1).start-draw.spans.at(-2).start-draw.spans.at(-2).frames,RATE);
      }
      if(n<full) assert.equal(current.frames-zero.frames,(n-1)*RATE*c.pause);
      if(id==="guided-meditation" || id==="body-scan-current")
        assert.match(current.spans.at(-1).clip,/finish-expanded--over$/);
    }
    assert.throws(()=>plan(c, Math.random,{...original.choices,omitted:[1]}));
  }
});
test("upgrade preserves renamed starters, edited drafts, deleted starters and the active mix",()=>{
  const config=guidedDefault("together");
  const baseline=clone(config);
  const old={language:"en",presets:[{id:"together",name:"Mine",config:baseline}],
    config:{...config,pause:1},editing:"together",studioPresets:true,
    session:{plan:plan(config,Math.random,"a".repeat(10))}};
  const oldPlan=clone(old.session.plan);
  migratePresets(old); migratePresets(old);
  assert.deepEqual(old.presets.map(p=>p.name),["Mine","One at a Time","Deep Breath","Mine (edited)"]);
  assert.deepEqual(old.presets[0].config,baseline);
  assert.deepEqual(old.presets[3].config,old.config);
  assert.deepEqual(old.session.plan,oldPlan);
  old.presets=[];migratePresets(old);assert.deepEqual(old.presets,[]);
});

test("upgrading a six-practice library adds Deep Breath once and keeps the selected copy", () => {
  const state = initial();
  state.snapshots = true;
  state.presets.pop();
  delete state.deepBreath;
  state.config = guidedDefault("one-at-a-time");
  state.editing = state.config.guided;
  state.session = {status:"paused", plan:plan(state.config)};
  const before = clone(state);
  migratePresets(state);
  const starter = state.presets.at(-1);
  assert.equal(starter.name, "Deep Breath");
  assert.equal(starter.config.guided, "deep-breath");
  assert.equal(voice(starter.config), "glen");
  assert.equal(withVoice(starter.config,"henry"), starter.config);
  assert.deepEqual(withType(initial().config,"deep-breath"),starter.config);
  starter.name = "Morning";
  migratePresets(state);
  assert.equal(state.presets.pop().name,"Morning");
  migratePresets(state);
  assert.deepEqual(state, {...before,deepBreath:true});
});

test("Deep Breath preserves the approved cues and comparison across personalized sessions", () => {
  const config = guidedDefault("deep-breath");
  const base = plan(config);
  const starts = [0,6,18,23,31,45,95,110,160,178,228,244,292,320,332,343,362,381,420,436,473,483,522,530,542,586,593,597];
  assert.equal(base.frames,600*RATE);
  assert.equal(duration(config),600);
  assert.deepEqual(base.spans.map(s=>Math.round(s.start/RATE)),starts);
  assert.deepEqual(guidance(config),{min:7,full:11,count:11,positions:[4,7,8,9]});
  assert.throws(()=>plan(config,Math.random,"b".repeat(11)));
  assert.deepEqual(config.cues,{start:[{sound:"double"}],interval:[],end:[{sound:"double"}]});
  for (const pause of [0,1,config.pause,300]) {
    for (let mask=0; mask<16; mask++) {
      const omitted = [4,7,8,9].filter((_,i)=>mask & (1<<i));
      const session = plan({...config,pause,sections:11-omitted.length},Math.random,{...base.choices,omitted});
      const byTime = second => session.spans.find(s=>s.clip.endsWith("/"+String(second).padStart(3,"0")));
      assert.equal(byTime(18).start-byTime(6).start-byTime(6).frames,7*RATE);
      assert.equal(byTime(18).start,18*RATE);
      assert.equal(byTime(23).start,byTime(18).start+byTime(18).frames);
      assert.equal(Math.floor(byTime(23).start/RATE),23);
      assert.equal(byTime(320).start-byTime(292).start-byTime(292).frames,20*RATE);
      assert.equal(byTime(343).start-byTime(320).start,23*RATE);
      assert.deepEqual(session.spans.slice(-3).map(s=>s.clip),base.spans.slice(-3).map(s=>s.clip));
      assert.equal(session.frames,byTime(597).start+byTime(597).frames);
    }
  }
});

test("guided preset links keep exact readings across seeds without personal data", () => {
  const sender = makePreview(23), receiver = makePreview(738401);
  for (const id of ["deep-breath","breath-glen-a","body-scan-glen-a","guided-meditation",
      "body-scan-current","vision","sound","together","one-at-a-time"]) {
    const c = guidedDefault(id), {min,full} = guidance(c);
    for (const pause of [0,33,300]) for (let sections=min; sections<=full; sections++) {
      const source = {...c, pause, sections, name:"Private name", days:{private:true}};
      const original = sender(source);
      const hash = presetHash(source,original.choices);
      assert(!hash.includes("private"));
      const linked = readPresetHash(hash);
      assert.deepEqual(receiver(linked),original,hash);
      assert.equal(presetHash(linked,receiver(linked).choices),hash);
    }
  }
  for (const cuts of ["4-7","8-9"]) {
    const hash = "#preset=1.deep-breath.22.9-"+cuts;
    const c = readPresetHash(hash);
    assert.equal(presetHash(c,receiver(c).choices),hash);
  }
});

test("the selected reading survives storage and only a fresh Play consumes it", t => {
  const state = initial();
  state.config = {...guidedDefault("vision"), sections:7};
  t.mock.method(Math,"random",()=>0.125);
  const first = savedPreview(state)(state.config);
  const restored = clone(state);
  t.mock.method(Math,"random",()=>0.875);
  assert.deepEqual(savedPreview(restored)(restored.config),first);
  const next = savedPreview(restored,true)(restored.config);
  assert.notDeepEqual(next.choices,first.choices);
  assert.deepEqual(savedPreview(clone(restored))(restored.config),next);
});

test("offline selections cover timer previews, randomized plays, short endings and old checkpoints", () => {
  const manifest = JSON.parse(readFileSync(new URL("../audio/provenance.json", import.meta.url)));
  const available = new Set(manifest.files.map(f=>f.path));
  const timer = presetAudio(initial().config);
  assert.equal(new Set(timer).size,24);
  for (const file of timer) assert.ok(available.has(file),file);
  const link = readPresetHash("#preset=1.deep-breath.34.9-7-8");
  const files = presetAudio(link);
  assert.equal(files.length,25);
  assert.deepEqual(files,["audio/completion.wav", ...makePreview(1)(link).spans.map(s=>"audio/"+s.clip+".wav")].sort());
  for (const id of ["deep-breath","breath-glen-a","body-scan-glen-a","guided-meditation",
      "body-scan","body-scan-current","vision","sound","together","one-at-a-time"]) {
    const config = guidedDefault(id);
    const cache = new Set(presetAudio(config));
    for (const file of cache) assert.ok(available.has(file),file);
    assert.ok(cache.has("audio/completion.wav"));
    const {min,full} = guidance(config);
    for (let sections=min;sections<=full;sections++) {
      for (let seed=0;seed<8;seed++) {
        const next = makePreview(seed*74737)({...config,sections});
        for (const {clip} of next.spans) assert.ok(cache.has("audio/"+clip+".wav"),clip);
      }
    }
  }
  const breath = guidedDefault("breath-glen-a");
  const old = legacyPlan(breath,()=>0);
  const cache = new Set(presetAudio(breath,old));
  for (const {clip} of old.spans) assert.ok(cache.has("audio/"+clip+".wav"),clip);
});

test("the background library respects metering, slow links and unknown mobile connections", () => {
  for (const connection of [{type:"cellular"}, {type:"wifi",saveData:true}, {metered:true},
      {type:"bluetooth"}, {type:"none"}, {effectiveType:"3g"}, {effectiveType:"slow-2g"}]) {
    assert.equal(allowBackgroundAudio(connection,false),false);
    assert.equal(allowBackgroundAudio(connection,true),false);
  }
  assert.equal(allowBackgroundAudio(undefined,true),false);
  assert.equal(allowBackgroundAudio({effectiveType:"4g"},true),false);
  assert.equal(allowBackgroundAudio({type:"wifi"},true),true);
  assert.equal(allowBackgroundAudio({type:"ethernet"},false),true);
  assert.equal(allowBackgroundAudio(undefined,false),true);
});

test("invalid presets cannot select unsupported recordings, pauses, cuts or takes", () => {
  for (const value of ["2.deep-breath.33.11","1.fake.30.11","1.constructor.1.1",
      "1.deep-breath.301.11","1.deep-breath.-1.11","1.deep-breath.1.9-4",
      "1.deep-breath.1.9-4-4","1.deep-breath.1.10-1","1.deep-breath.1.10-4.bb",
      "1.deep-breath.1.11&name=ignored","1.sound.5.10.ababababab","1.guided-meditation.1.9.000000000",
      "1.breath-glen-a.1.9","1.vision.1.10."+"a".repeat(130)]) {
    assert.equal(readPresetHash("#preset="+value),null,value);
  }
});

test("Deep Breath exports the chosen WAV with both bells, complete phrases and quiet comparisons", async t => {
  const load = path => Uint8Array.from(readFileSync(path)).buffer;
  t.mock.method(globalThis,"fetch",async path=>new Response(load(path)));
  const source = clip => new Uint8Array(pcm(load(new URL("../audio/"+clip+".wav",import.meta.url))));
  const bell = source("completion");
  const boundary = 2*bell.byteLength;
  const config = guidedDefault("deep-breath");
  for (const c of [config,{...config,sections:7,pause:1},{...config,sections:9,pause:22}]) {
    const timeline = plan(c);
    const wav = await (await exportAudio(c,{},timeline)).arrayBuffer();
    const linked = readPresetHash(presetHash(c,timeline.choices));
    const copy = await (await exportAudio(linked,{},makePreview(0)(linked))).arrayBuffer();
    assert.ok(Buffer.from(wav).equals(Buffer.from(copy)), "shared WAV is byte-for-byte identical");
    assert.equal(new DataView(wav).getUint32(24,true),RATE);
    const audio = new Uint8Array(pcm(wav));
    assert.equal(audio.length,2*boundary+2*timeline.frames);
    assert.deepEqual(audio.subarray(0,boundary),audio.subarray(-boundary));
    assert.ok(audio.subarray(0,boundary).some(Boolean));
    const body = audio.subarray(boundary,-boundary);
    let end = 0;
    for (const {start,clip,frames} of timeline.spans) {
      assert.ok(body.subarray(end,2*start).every(x=>x===0),clip);
      end = 2*(start+frames);
      assert.deepEqual(body.subarray(2*start,end),source(clip),clip);
    }
    assert.equal(end,body.length);
  }
});
