#!/usr/bin/env python3
"""Compare exact graph source notices with generated Android assets, or actual APK."""
import hashlib,json,pathlib,sys,zipfile
graph=json.loads(pathlib.Path(sys.argv[1]).read_text())
target=pathlib.Path(sys.argv[2])
def sha(b):return hashlib.sha256(b).hexdigest()
archive=zipfile.ZipFile(target) if target.is_file() else None
def read(name):return archive.read('assets/'+name) if archive else (target/name).read_bytes()
index=json.loads(read('licenses/runtime/RUNTIME-NOTICE-INDEX.json'))
assert index['configuration']==graph['configuration']
actual={}
for row in index['artifacts']:
    for n in row['notices']:
        data=read(n['asset'])
        assert len(data)==n['size'] and sha(data)==n['sha256']
        actual[(row['coordinate'],n['sourcePath'],n['sha256'])]=n
expected={(row['coordinate'],n['sourcePath'],n['sha256']) for row in graph['components'] for n in row['notices']}
assert expected and expected.issubset(actual),sorted(expected-set(actual))
assert not graph['unresolved'] and not graph['artifactErrors']
if archive:assert archive.testzip() is None
print('EXACT RUNTIME NOTICES VERIFIED',index['configuration'],len(expected),'graph entries present;',len(actual),'actual indexed entries,', 'APK' if archive else 'generated assets')
