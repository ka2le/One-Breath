"""Copy only the approved Android runtime assets, unchanged. No authoring archives."""
from pathlib import Path
import re, json, shutil, hashlib, wave
root = Path(__file__).resolve().parents[2]
out = root / 'web'
src = root / 'app/src/main'
catalog = {}
for ident, filename, folder in [('guided-meditation','GuidedMixCatalog.kt','breath'),('body-scan','BodyScanCatalog.kt','body-scan')]:
    text = (src / 'java/dev/kalle/onebreath' / filename).read_text()
    sections = []
    for row in text.splitlines():
        if 'MixSection(' not in row: continue
        match = re.search(r'MixSection\("([^"]+)", listOf\((.*?)\), listOf\((.*?)\), listOf\((.*?)\), (\d+)L, (\d+)L\)',row)
        section, openings, shared, pauses, slot, tail = match.groups()
        sections.append(dict(id=section,openings=re.findall(r'"([^"]+)"',openings), shared=re.findall(r'"([^"]+)"',shared),pauses=[int(x) for x in re.findall(r'(\d+)L',pauses)],tail=int(tail)))
    frames = {k:int(v) for k,v in re.findall(r'"([^"]+)" to (\d+)L',text)}
    catalog[ident] = dict(folder=folder,sections=sections,frames=frames)
manifest = []
for folder in ['breath','body-scan']:
    for file in sorted((src/'assets'/folder).glob('*.wav')):
        dest=out/'audio'/folder/file.name; dest.parent.mkdir(parents=True,exist_ok=True); shutil.copyfile(file,dest)
        with wave.open(str(dest),'rb') as wav: frames=wav.getnframes(); assert wav.getframerate()==44100 and wav.getsampwidth()==2 and wav.getnchannels()==1
        manifest.append(dict(path=dest.relative_to(out).as_posix(),sha256=hashlib.sha256(dest.read_bytes()).hexdigest(),frames=frames,source='app/src/main/assets/'+folder+'/'+file.name))
for file in sorted((src/'res/raw').iterdir()):
    if file.suffix not in ['.wav','.flac','.mp3']: continue
    dest=out/'audio'/file.name; shutil.copyfile(file,dest)
    manifest.append(dict(path=dest.relative_to(out).as_posix(),sha256=hashlib.sha256(dest.read_bytes()).hexdigest(),source='app/src/main/res/raw/'+file.name))
(out/'catalog.js').write_text('export const catalog = '+json.dumps(catalog,indent=2)+';\n')
(out/'audio/provenance.json').write_text(json.dumps(dict(source='Approved One Breath Android runtime assets, December 2026',processing='Unchanged copies. Existing approved pace and gain. Added timeline gaps are digital silence.',files=manifest),indent=2))
print(f'Copied and measured {len(manifest)} runtime assets')
