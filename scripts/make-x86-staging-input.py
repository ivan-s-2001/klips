#!/usr/bin/env python3
"""Build a SHA manifest from actual completed x86_64 source packages, exact source versions."""
import hashlib,json,pathlib,subprocess,sys
root=pathlib.Path(__file__).resolve().parents[1]
src,bundle,out=map(pathlib.Path,sys.argv[1:4])
m=json.loads((root/'licenses/arm64-runtime-inputs.json').read_text())
def sha(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
expected=m['packages'];found={}
for p in sorted((src/'debs').glob('*.deb')):
    def field(name):return subprocess.check_output(['dpkg-deb','-f',str(p),name],text=True,stderr=subprocess.PIPE).strip()
    name=field('Package');arch=field('Architecture');version=field('Version')
    assert arch in ('x86_64','all'),(name,arch)
    if name not in expected:continue
    assert name not in found and version==expected[name]['version'],(name,version)
    assert arch==('all' if expected[name]['arch']=='all' else 'x86_64'),(name,arch)
    found[name]=dict(bundle='python',version=version,arch=arch,sha256=sha(p),filename=p.name,depends=field('Depends'))
assert set(found)==set(expected),(set(expected)-set(found),set(found)-set(expected))
assert sha(src/'termux-recipe.patch')=='aed290a23b878ce6281e621968acd4407891edad5772a336026243dbf8f0eb9b'
m.update(abi='x86_64',packages=found,bundles={'python':dict(sha256=sha(bundle),size=bundle.stat().st_size,recipePatchSha256=sha(src/'termux-recipe.patch'))},publicReleaseAllowed=False,knownMissing=[],status='staging-inputs-complete')
out.write_text(json.dumps(m,indent=2,sort_keys=True)+'\n')
print('X86 SOURCE PACKAGES',len(found),'exact versions/ABI; source package hashes from actual completed build.')
