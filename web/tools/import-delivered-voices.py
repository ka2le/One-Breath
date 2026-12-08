from pathlib import Path
import json, re, shutil, wave, hashlib

p=Path(__file__).resolve().parents[1]
import argparse
parser=argparse.ArgumentParser(description='Import delivered runtime voices without altering legacy browser catalogues')
parser.add_argument('android_root',type=Path)
native=parser.parse_args().android_root/'app/src/main'
# Keep the previous Henry catalogues immutable so existing resolved sessions remain readable.
catalog=json.loads((p/'catalog.js').read_text().split(' = ',1)[1].rstrip(';\n'))
manifest=json.loads((p/'audio/provenance.json').read_text())
for ident,filename,folder in [('breath-glen-a','GlenBreathCatalog.kt','breath-glen-a'),('body-scan-glen-a','GlenBodyScanCatalog.kt','body-scan-glen-a'),('body-scan-current','BodyScanCatalog.kt','body-scan')]:
    text=(native/'java/dev/kalle/onebreath'/filename).read_text()
    sections=[]
    for row in text.splitlines():
        if 'MixSection(' not in row: continue
        m=re.search(r'MixSection\("([^"]+)", listOf\((.*?)\), listOf\((.*?)\), listOf\((.*?)\), (\d+)L, (\d+)L\)',row)
        section,openings,shared,pauses,slot,tail=m.groups()
        sections.append(dict(id=section,openings=re.findall(r'"([^"]+)"',openings),shared=re.findall(r'"([^"]+)"',shared),pauses=[int(x) for x in re.findall(r'(\d+)L',pauses)],tail=int(tail)))
    frames={k:int(v) for k,v in re.findall(r'"([^"]+)" to (\d+)L',text)}
    # Updated Henry body phrases have separate paths from its legacy browser recording.
    outfolder=folder if ident!='body-scan-current' else 'body-scan-current'
    catalog[ident]=dict(folder=outfolder,sections=sections,frames=frames)
    for file in sorted((native/'assets'/folder).glob('*.wav')):
        if file.stem not in frames: continue
        dest=p/'audio'/outfolder/file.name; dest.parent.mkdir(parents=True,exist_ok=True); shutil.copyfile(file,dest)
        with wave.open(str(dest),'rb') as wav:
            count=wav.getnframes(); assert wav.getframerate()==44100 and wav.getsampwidth()==2 and wav.getnchannels()==1
        assert count==frames[file.stem]
        entry=dict(path=dest.relative_to(p).as_posix(),sha256=hashlib.sha256(dest.read_bytes()).hexdigest(),frames=count,source=f'app/src/main/assets/{folder}/{file.name}')
        manifest['files']=[x for x in manifest['files'] if x['path']!=entry['path']]+[entry]
(p/'catalog.js').write_text('export const catalog = '+json.dumps(catalog,indent=2)+';\n')
(p/'audio/provenance.json').write_text(json.dumps(manifest,indent=2)+'\n')

