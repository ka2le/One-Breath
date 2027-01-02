"""Verify Android studio WAVs and measure the approved single web reading of Deep Breath."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import wave

parser = argparse.ArgumentParser()
parser.add_argument("android_root", type=Path)
native = parser.parse_args().android_root / "app/src/main"
web = Path(__file__).resolve().parents[1]
assets = native / "assets"
hashes = {name: digest for digest, name in
          (line.split() for line in (assets / "studio-sha256.txt").read_text().splitlines())}
source = (native / "java/dev/kalle/onebreath/StudioCatalog.kt").read_text()
source += (native / "java/dev/kalle/onebreath/OneAtATimeCatalog.kt").read_text().replace(
    "val a =", "val one_at_a_time_a =").replace("val b =", "val one_at_a_time_b =")
routes = {}
files = {}
for key, body in re.findall(r"val (\w+) = listOf\((.*?)\n    \)", source, re.S):
    sections = []
    for label, quiet, protected, parts in re.findall(
            r'StudioSection\("([^"]+)", (\d+)L, (\d+)L, listOf\((.*?)\n        \)\)', body, re.S):
        spans = []
        for clip, start, frames in re.findall(r'MixSpan\("(studio/[\w-]+)", (\d+)L, (\d+)L\)', parts):
            if files.setdefault(clip, int(frames)) != int(frames):
                raise ValueError(clip)
            spans.append(dict(clip=clip, start=int(start), frames=int(frames)))
        last = spans[-1]
        sections.append(dict(label=label, quiet=int(quiet), fixed=last["start"] + last["frames"] + int(protected), spans=spans))
    total = sum(s["quiet"] + s["fixed"] for s in sections)
    if total != 44100 * (840 if key.startswith("body_scan") else 600):
        raise ValueError(key)
    routes[key] = sections
if len(routes) != 12 or len(files) != 287:
    raise ValueError((len(routes), len(files), len(hashes)))

manifest = web / "audio/provenance.json"
meta = json.loads(manifest.read_text())
meta["source"] = "One Breath runtime recordings and the revised Deep Breath web reading"
meta["files"] = [f for f in meta["files"] if not f["path"].startswith(("audio/studio/", "audio/deep-breath/"))]
(web / "audio/studio").mkdir(exist_ok=True)
for clip, frames in sorted(files.items()):
    path = assets / (clip + ".wav")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    with wave.open(str(path)) as wav:
        if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth(), wav.getnframes()) != (44100, 1, 2, frames):
            raise ValueError(clip)
    if digest != hashes[path.name]:
        raise ValueError(clip)
    destination = web / "audio" / (clip + ".wav")
    shutil.copyfile(path, destination)
    meta["files"].append(dict(path=destination.relative_to(web).as_posix(), sha256=digest, frames=frames,
                              source=f"app/src/main/assets/{clip}.wav"))

# Keep the opening and chest comparison inside their sections. Only the
# longer quiet practice intervals should stretch with the pause slider.
rate = 44100
times = [[0, 6], [18, 23, 31, 45], [95, 110], [160, 178], [228, 244],
         [292, 320, 332, 343], [362, 381], [420, 436], [473, 483], [522, 530, 542], [586, 593, 597]]
reused = {0:"b-D01-1", 244:"a-D05-2", 436:"a-D08-2", 483:"b-D09-2",
          522:"b-D10-1", 593:"a-D11-2", 597:"b-D11-3"}
sections = []
for index, cues in enumerate(times):
    start = cues[0] * rate
    boundary = times[index+1][0] * rate if index+1 < len(times) else 600 * rate
    end = start
    spans = []
    for second in cues:
        clip = f"deep-breath/{second:03}"
        path = web / "audio" / (clip + ".wav")
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        source = "Deep Breath web recording"
        if second in reused:
            name = "deep-breath-" + reused[second] + ".wav"
            if digest != hashes[name]:
                raise ValueError(name)
            source = "app/src/main/assets/studio/" + name
        with wave.open(str(path)) as wav:
            frames = wav.getnframes()
            if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) != (rate, 1, 2):
                raise ValueError(clip)
        # Anchor the actual recorded endings to the protected 7 s and 20 s
        # silences and the end chime, with no truncation or speed changes.
        anchor = {6:11, 292:300, 597:600}.get(second)
        position = anchor * rate - frames if anchor else second * rate
        if second == 23:
            position = end  # Exhale immediately after the complete double inhale.
        if second == 292:
            # The comparison begins a section. Absorb the fractional offset
            # in the previous practice gap, never in the 20 seconds of quiet.
            sections[-1]["quiet"] += position - start
            start = end = position
        if position < end or position + frames > boundary or round(position/rate) != second:
            raise ValueError(f"{clip} does not fit its cue")
        end = position + frames
        spans.append(dict(clip=clip, start=position-start, frames=frames))
        meta["files"].append(dict(path=path.relative_to(web).as_posix(), sha256=digest, frames=frames, source=source))
    if index == 0:
        end = boundary
    sections.append(dict(label=f"D{index+1:02}", quiet=boundary-end, fixed=end-start, spans=spans))
routes["deep_breath"] = sections

(web / "studio.js").write_text("// Generated by tools/import-studio.py. All offsets are 44100 Hz PCM frames.\n"
                               "export const routes = " + json.dumps(routes, indent=2) + ";\n")
manifest.write_text(json.dumps(meta, indent=2) + "\n")
print("Verified", len(routes), "takes from", len(files)+sum(map(len,times)), "approved files.")
