#!/usr/bin/env python3
"""Assemble source-only evidence for exact self-built ARM64 APK. Never certifies release."""
import hashlib,io,json,pathlib,re,shutil,subprocess,sys,tarfile,tempfile,urllib.parse,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
inp,out=map(pathlib.Path,sys.argv[1:3])
out.mkdir()
m=json.loads((ROOT/'licenses/arm64-runtime-inputs.json').read_text())
candidate='0e6fb1241acec98081d28cda24a8079ebbc642ef'
apk_sha='3efdf5488f0cb87e0587b550a0f601e6cc6304000376a88538e929b2697296a6'
def sha(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def save(path,data,expected=None):
    if expected:assert hashlib.sha256(data).hexdigest()==expected,(path,expected)
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(data)
    return sha(path)
def find(t,suffix):
    matches=[x for x in t.getmembers() if x.isfile() and x.name.lstrip('./')==suffix]
    if not matches:return None
    assert len(matches)==1,suffix
    return t.extractfile(matches[0]).read()
def run(cmd,**kwargs):return subprocess.check_output(cmd,text=True,timeout=240,**kwargs).strip()
def fetch_tree(repo,commit,name):
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(['git','init','-q',d],check=True)
        subprocess.run(['git','-C',d,'fetch','--depth=1',repo,commit],check=True,timeout=180)
        assert run(['git','-C',d,'rev-parse','FETCH_HEAD'])==commit
        tree=run(['git','-C',d,'rev-parse','FETCH_HEAD^{tree}'])
        dest=out/'trees'/f'{name}-{commit}.tar.gz'
        subprocess.run(['git','-C',d,'archive','--format=tar.gz','--prefix='+name+'/','--output='+str(dest),commit],check=True,timeout=240)
        return dest,tree
def download(url,dest,digest):
    assert urllib.parse.urlsplit(url).scheme=='https'
    subprocess.run(['curl','-fsSL','--proto','=https','--proto-redir','=https','--connect-timeout','20','--max-time','120','-o',str(dest),url],check=True,timeout=150)
    assert sha(dest)==digest,(url,sha(dest),digest)
for x in ('archives','trees','patches','evidence'): (out/x).mkdir()
primary=tarfile.open(inp/'original.tar')
correction=tarfile.open(inp/'correction.tar')
supp=tarfile.open(inp/'supplement.tar')
ar=json.loads(find(primary,'archive-results.json'))
tr=json.loads(find(primary,'tree-results.json'))
source_rows={x['expectedSha256']:x for x in ar if x['status']=='verified'}
archive_rows={}
gaps=[]
for component,v in m['sourceComponents'].items():
    for item in v.get('upstreamArchives',[])+v.get('buildOnlyArchives',[]):
        h=item['sha256']
        if h in archive_rows:
            archive_rows[h]['components'].append(component)
            continue
        row=dict(item,components=[component])
        name=pathlib.PurePosixPath(urllib.parse.urlsplit(item['url']).path).name
        dest=out/'archives'/f'{h}-{name}'
        try:
            if h in source_rows:
                old=source_rows[h]
                data=find(primary,'archives/'+old['file'])
                assert data is not None,old
                save(dest,data,h);row['origin']='previous-verified-source-draft'
            elif item.get('preserved'):
                save(dest,(ROOT/item['preserved']).read_bytes(),h);row['origin']='tracked-source-input'
            else:
                # Earlier supplement formats varied. Read exact bytes by hash, never trust filename alone.
                data=None
                for archive in (correction,supp):
                    for entry in archive.getmembers():
                        if entry.isfile() and (name in entry.name or h in entry.name or ('v3.23.0x' in name and 'pycryptodomex' in entry.name)):
                            if entry.size>150*1024*1024:continue
                            b=archive.extractfile(entry).read()
                            if hashlib.sha256(b).hexdigest()==h:
                                data=b;break
                    if data is not None:break
                if data is not None:
                    save(dest,data,h);row['origin']='verified-source-supplement'
                else:
                    download(item['url'],dest,h);row['origin']='pinned-primary-source'
            row.update(status='verified',file=str(dest.relative_to(out)),size=dest.stat().st_size)
        except Exception as e:
            dest.unlink(missing_ok=True)
            row.update(status='unresolved',error=str(e));gaps.append(f'archive {h}: {e}')
        archive_rows[h]=row
wanted={
    m['termuxCommit']:'termux',
    'e38a475b4e00e248e04c50901d75b526464550d3':'mutagen',
    '86991dfea6bcfd83eb25c29579026f60460aed13':'yt-dlp-release-tag',
    '5af8de3bb853104ef77f0718d3f08cd75e7735f6':'yt-dlp-ejs',
    '96dfb2b347fc7e4f359b26579198097b9f0b1256':'astring',
    '1029b9b038b6459e217ec5d25e62b07296230cee':'meriyah',
}
trees={}
for commit,name in wanted.items():
    try:
        row=next(x for x in tr if x['commit']==commit and x['status']=='verified')
        data=find(primary,'trees/'+row['file']);assert data is not None
        dest=out/'trees'/row['file'];save(dest,data,row['sha256'])
        trees[commit]=dict(row,file=str(dest.relative_to(out)))
    except Exception as e:
        gaps.append(f'source tree {commit}: {e}')
# Release's generated version identifies a different upstream git HEAD than tag; retain exact both.
release_head='0a046790f7f0bbf3b8e8e5d518ed3e1d4f7beb2e'
try:
    dest,tree=fetch_tree('https://github.com/yt-dlp/yt-dlp.git',release_head,'yt-dlp-release-git-head')
    trees[release_head]=dict(commit=release_head,tree=tree,status='verified',file=str(dest.relative_to(out)),sha256=sha(dest),size=dest.stat().st_size)
except Exception as e:
    gaps.append(f'yt-dlp release git HEAD {release_head}: {e}')
# Project snapshot (not current branch implementation): exact source used by candidate.
assert run(['git','rev-parse',candidate])==candidate
app=out/'trees'/f'klips-{candidate}.tar.gz'
subprocess.run(['git','archive','--format=tar.gz','--prefix=klips/','--output='+str(app),candidate],check=True,timeout=240)
app_tree=dict(commit=candidate,tree=run(['git','rev-parse',candidate+'^{tree}']),file=str(app.relative_to(out)),sha256=sha(app),size=app.stat().st_size)
# Compare prior exact source wrapper/native notice files from candidate source.
for notice in m['sourceNoticeFiles']:
    path=ROOT/notice['path']
    assert sha(path)==notice['sha256'],notice
# Extract only exact source patches and source build identity; do not copy .deb or APK.
patches={}
for name,metadata in m['bundles'].items():
    with tarfile.open(inp/(name+'.tar.gz')) as t:
        assert sha(inp/(name+'.tar.gz'))==metadata['sha256']
        p=find(t,'termux-recipe.patch');assert p is not None
        dest=out/'patches'/f'{name}.patch';save(dest,p,metadata['recipePatchSha256'])
        patches[name]={'file':str(dest.relative_to(out)),'sha256':sha(dest)}
        for filename in ('ndk-source.properties','termux-commit.txt','builder-image-digest.txt','build-mode','host-python-version.txt','internal-package-inventory.txt'):
            data=find(t,filename)
            if data is not None:save(out/'evidence'/f'{name}-{filename}',data)
        if name=='glob':
            data=find(t,'libandroid-glob-source.tar');assert data is not None
            expected=m['sourceComponents']['libandroid-glob']['sourceTarSha256']
            save(out/'archives'/'libandroid-glob-source.tar',data,expected)
termux=trees.get(m['termuxCommit'])
if termux:
    # Each source build started independently from the pinned tree. Check every patch separately.
    with tempfile.TemporaryDirectory() as tmp:
        with tarfile.open(out/termux['file']) as t:
            t.extractall(tmp,filter='data')
        roots=list(pathlib.Path(tmp).iterdir());assert len(roots)==1
        for name,row in patches.items():
            p=out/row['file']
            if p.stat().st_size:
                subprocess.run(['git','-C',str(roots[0]),'apply','--check',str(p.resolve())],check=True)
            row['appliesToPinnedTree']=True
else:gaps.append('cannot prove patch application without pinned Termux tree')
# Compare shipped zipapp Python sources against both source trees, without executing the zipapp.
assert sha(inp/'candidate.apk')==apk_sha
with zipfile.ZipFile(inp/'candidate.apk') as apk:
    assert apk.testzip() is None
    zipdata=apk.read('assets/yt-dlp')
    assert hashlib.sha256(zipdata).hexdigest()=='64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf'
    with zipfile.ZipFile(io.BytesIO(zipdata)) as z:
        assert z.testzip() is None
        engine_inventory=[dict(file=n,sha256=hashlib.sha256(z.read(n)).hexdigest(),size=len(z.read(n))) for n in sorted(z.namelist()) if not n.endswith('/')]
        comparisons={}
        source_files={n:z.read(n) for n in z.namelist() if n.startswith('yt_dlp/') and n.endswith('.py')}
        for commit in ('86991dfea6bcfd83eb25c29579026f60460aed13',release_head):
            if commit not in trees:continue
            with tarfile.open(out/trees[commit]['file']) as t:
                entries={x.name.split('/',1)[1]:x for x in t.getmembers() if x.isfile() and '/' in x.name}
                exact=[];different=[];missing=[]
                for name,data in source_files.items():
                    if name not in entries:missing.append(name)
                    elif t.extractfile(entries[name]).read()==data:exact.append(name)
                    else:different.append(name)
                comparisons[commit]={'exact':len(exact),'different':different,'missing':missing}
        # Preserve text sources as shipped, including generated version/JS. No zipapp executable/archive.
        for n in sorted(z.namelist()):
            if n.endswith(('.py','.js','.json','.txt','.md')) and not n.endswith('/'):
                pp=pathlib.PurePosixPath(n)
                assert not pp.is_absolute() and '..' not in pp.parts
                save(out/'zipapp-shipped-text'/n,z.read(n))
        # Generated lazy extractor/version are expected to require release recipe comparison.
        if not any(set(x['different']+x['missing'])<= {'yt_dlp/version.py','yt_dlp/extractor/lazy_extractors.py'} for x in comparisons.values()):
            gaps.append('zipapp release tree comparison needs generated/source difference review')
        gaps.append('EJS minified JS build reproducibility/constituent notices need review (pinned source trees retained)')
        axhash=hashlib.sha256(apk.read('lib/arm64-v8a/libandroidx.graphics.path.so')).hexdigest()
        assert axhash=='17ee8d0a8f3c2a7b7b2f0b4e1a93c09e4fbdd1c9bfb335fee238c2767c2c03c1'
# Candidate graph may be collected separately; no old Maven AAR runtime should be referenced.
java=inp/'java'
if java.is_dir():
    shutil.copytree(java,out/'java-runtime-metadata')
    graph=json.loads((java/'JAVA-RUNTIME-GRAPH.json').read_text())
    assert not any('youtubedl-android:' in x['coordinate'] for x in graph['components'])
    if graph['unresolved'] or graph['artifactErrors']:gaps.append('candidate Java graph resolution errors')
    gaps.append('candidate Java POM/embedded notices review and AndroidX graphics native exact source still pending')
else:gaps.append('candidate Java graph not collected')
report={'status':'source-only-evidence-not-release-attestation','publicReleaseAllowed':False,'candidate':app_tree,'apkSha256':apk_sha,'nativeArchives':list(archive_rows.values()),'nativeSourceTrees':trees,'nativePatches':patches,'nativeNoticeCount':len(m['sourceNoticeFiles']),'zipappTexts':engine_inventory,'zipappSourceComparisons':comparisons,'androidxGraphicsNativeSha256':axhash,'gaps':gaps}
(out/'SOURCE-MANIFEST.json').write_text(json.dumps(report,indent=2,sort_keys=True)+'\n')
for rel in ('scripts/assemble-selfbuilt-source-evidence.py','scripts/resolve-selfbuilt-licenses.gradle','.github/workflows/selfbuilt-source-evidence.yml'):
    save(out/'evidence'/rel,(ROOT/rel).read_bytes())
files=sorted(p for p in out.rglob('*') if p.is_file())
(out/'SHA256SUMS').write_text(''.join(f'{sha(p)}  {p.relative_to(out)}\n' for p in files))
print('SOURCE_EVIDENCE_SUMMARY',json.dumps({'archiveVerified':sum(x['status']=='verified' for x in archive_rows.values()),'archiveTotal':len(archive_rows),'trees':len(trees),'patches':patches,'notices':report['nativeNoticeCount'],'zipappComparisons':comparisons,'gaps':gaps,'publicReleaseAllowed':False},ensure_ascii=False),flush=True)
