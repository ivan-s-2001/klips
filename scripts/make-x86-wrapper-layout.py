#!/usr/bin/env python3
"""Generate wrapper layout from an already SHA-verified, exact x86_64 staged runtime."""
import hashlib,json,pathlib,stat,sys,zipfile
root,dest=map(pathlib.Path,sys.argv[1:3])
r=json.loads((root/'RUNTIME-REVIEW.json').read_text())
assert r['status']=='x86_64-native-staging-only' and not r['missing'] and r['publicReleaseAllowed'] is False
jni=root/'jni/x86_64'
assert {p.name for p in jni.iterdir()}==set(r['jni'])
out={}
for name,meta in r['jni'].items():
    f=jni/name
    assert hashlib.sha256(f.read_bytes()).hexdigest()==meta['sha256']
    assert f.stat().st_size==meta['size']
    if not name.endswith('.zip.so'):continue
    with zipfile.ZipFile(f) as z:
        assert z.testzip() is None
        names=set(z.namelist())
        aliases={}
        for e in z.infolist():
            if stat.S_ISLNK(e.external_attr>>16):
                alias=z.read(e).decode()
                p=pathlib.PurePosixPath(e.filename)
                assert p.name and str(p).startswith('usr/') and '..' not in p.parts
                assert len(alias)<=255 and '/' not in alias and alias not in ('.','..')
                assert str(p.parent/alias) in names
                aliases[e.filename]=alias
        out[name]={'sha256':meta['sha256'],'aliases':aliases}
out['executables']={name:meta['sha256'] for name,meta in r['jni'].items() if not name.endswith('.zip.so')}
assert set(out['executables'])=={'libpython.so','libqjs.so','libffmpeg.so','libffprobe.so'}
assert len(out)==3
dest.write_text(json.dumps(out,indent=2,sort_keys=True)+'\n')
print('Exact x86 runtime wrapper layout:',sum(len(v['aliases']) for k,v in out.items() if k.endswith('.zip.so')),'validated aliases; six JNI checksums.')
