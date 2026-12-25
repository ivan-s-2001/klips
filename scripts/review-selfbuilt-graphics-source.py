#!/usr/bin/env python3
"""Read exact candidate graph, verify official Java/native artifact and preserve SOURCE only."""
import hashlib,json,pathlib,re,subprocess,sys,tarfile,zipfile,xml.etree.ElementTree as ET
graph_path,out=map(pathlib.Path,sys.argv[1:3])
out.mkdir()
def sha(p,alg='sha256'):
    with p.open('rb') as f:return hashlib.file_digest(f,alg).hexdigest()
assert sha(graph_path)=='c907177984f578d75107249ca21a824f57ee8b47aaa3d8f5e952270319025f6b'
graph=json.loads(graph_path.read_text())
assert len(graph['components'])==116 and not graph['unresolved'] and not graph['artifactErrors']
def find(group,module):
    rows=[r for r in graph['components'] if r['group']==group and r['module']==module]
    assert len(rows)==1,(group,module,rows)
    return rows[0]
graphics=[r for r in graph['components'] if any(e.get('path')=='jni/arm64-v8a/libandroidx.graphics.path.so' for e in r.get('nativeEntries',[]))]
if not graphics:graphics=[r for r in graph['components'] if r['group']=='androidx.graphics' and r['module'] in ('graphics-path','graphics-path-android') and any(a['name'].endswith('.aar') for a in r['artifacts'])]
assert len(graphics)==1,[r['coordinate'] for r in graphics]
g=graphics[0]
guava=find('com.google.guava','listenablefuture')
assert guava['version']=='1.0'
apk_hash='17ee8d0a8f3c2a7b7b2f0b4e1a93c09e4fbdd1c9bfb335fee238c2767c2c03c1'
report=dict(status='candidate-source-review-not-release-attestation',publicReleaseAllowed=False,graphics=g,guava=guava,apkNativeSha256=apk_hash,findings={},gaps=[])
def curl(url,dest):
    assert url.startswith(('https://dl.google.com/dl/android/maven2/','https://repo.maven.apache.org/maven2/','https://android.googlesource.com/platform/frameworks/support/'))
    subprocess.run(['curl','-fsSL','--proto','=https','--proto-redir','=https','--connect-timeout','15','--max-time','60','-o',str(dest),url],check=True,timeout=75)
def official_artifact(row,base,filename,dest,expected=None):
    url=base+'/'+row['group'].replace('.','/')+'/'+row['module']+'/'+row['version']+'/'+filename
    try:
        curl(url,dest)
        result=dict(url=url,size=dest.stat().st_size,sha256=sha(dest))
        if expected:assert result['sha256']==expected,(url,result,expected)
        else:
            # Android Maven and Maven Central both may expose only SHA-1.
            checksum=dest.with_name(dest.name+'.sha1')
            try:
                curl(url+'.sha1',checksum)
                match=re.match(r'^\s*([0-9a-fA-F]{40})',checksum.read_text())
                assert match and sha(dest,'sha1')==match.group(1).lower()
                result['officialSha1']=match.group(1).lower()
            except Exception:
                # Missing checksum service is not mismatch. Preserve exact fetched URL+hash,
                # but do not claim independent expected digest attestation.
                if checksum.exists():raise
                result['officialChecksumStatus']='not available'
            finally:checksum.unlink(missing_ok=True)
        return result
    except Exception as e:
        dest.unlink(missing_ok=True)
        raise
google='https://dl.google.com/dl/android/maven2'
central='https://repo.maven.apache.org/maven2'
try:
    aa=next(a for a in g['artifacts'] if a['name'].endswith('.aar'))
    aarp=out.parent/'graphics-candidate-temporary.aar'
    a=official_artifact(g,google,aa['name'],aarp,aa['sha256'])
    with zipfile.ZipFile(aarp) as z:
        assert z.testzip() is None
        native=z.read('jni/arm64-v8a/libandroidx.graphics.path.so')
        a['nativeSha256']=hashlib.sha256(native).hexdigest()
        a['matchesCandidateApkBytes']=a['nativeSha256']==apk_hash
        for n in z.namelist():
            if not n.endswith('/') and re.match(r'^(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE)([._ -].*)?$',pathlib.PurePosixPath(n).name,re.I):
                dest=out/('graphics-'+hashlib.sha256(n.encode()).hexdigest()[:10]+'-'+pathlib.PurePosixPath(n).name)
                dest.write_bytes(z.read(n))
    if not a['matchesCandidateApkBytes']:report['gaps'].append('AAR native differs from APK; analyze packaging/strip')
    report['findings']['graphicsAar']=a
except Exception as e:report['gaps'].append('graphics AAR: '+str(e))
finally:
    if 'aarp' in locals():aarp.unlink(missing_ok=True)
for row,base,label in [(g,google,'graphics'),(guava,central,'guava-listenablefuture')]:
    stem=row['module']+'-'+row['version']
    try:
        p=out/(label+'.pom')
        expected=next(x['sha256'] for x in row['poms'])
        entry=official_artifact(row,base,stem+'.pom',p,expected)
        tree=ET.parse(p)
        root=tree.getroot()
        ns={'m':'http://maven.apache.org/POM/4.0.0'}
        entry['scm']={e.tag.split('}')[-1]:e.text for e in root.findall('m:scm/*',ns)}
        entry['parent']={e.tag.split('}')[-1]:e.text for e in root.findall('m:parent/*',ns)}
        report['findings'][label+'Pom']=entry
    except Exception as e:report['gaps'].append(label+' POM: '+str(e))
    try:
        p=out/(label+'-sources.jar')
        entry=official_artifact(row,base,stem+'-sources.jar',p)
        with zipfile.ZipFile(p) as z:
            assert z.testzip() is None
            names=[n for n in z.namelist() if not n.endswith('/')]
            entry['entries']=len(names);entry['nativeSources']=[n for n in names if n.endswith(('.cpp','.c','.h','.hpp','CMakeLists.txt'))]
            entry['noticeNames']=[n for n in names if re.match(r'^(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE)([._ -].*)?$',pathlib.PurePosixPath(n).name,re.I)]
            if label=='guava-listenablefuture':
                java=[n for n in names if n.endswith('ListenableFuture.java')]
                assert len(java)==1
                source=z.read(java[0]);assert b'Apache License, Version 2.0' in source and b'The Guava Authors' in source
                entry['exactSourceSha256']=hashlib.sha256(source).hexdigest()
                (out/'guava-listenablefuture-1.0-exact.java').write_bytes(source)
        report['findings'][label+'Sources']=entry
    except Exception as e:
        p.unlink(missing_ok=True)
        report['gaps'].append(label+' sources: '+str(e))
revs={'1.1.0':'1c44f0be720ff16cd30357ad2375239bf97a1da8','1.0.1':'8a05a22af450d589ef911d772a001a49dcb05b71'}
if g['version'] not in revs:
    report['gaps'].append('graphics release commit not in verified official release notes mapping: '+g['version'])
else:
    rev=revs[g['version']]
    report['findings']['graphicsReleaseSource']={'officialReleaseNotes':'https://developer.android.com/jetpack/androidx/releases/graphics','commit':rev,'sourceTree':f'https://android.googlesource.com/platform/frameworks/support/+/{rev}/graphics/graphics-path/'}
    try:
        p=out/'graphics-path-release-module-source.tar.gz'
        curl(f'https://android.googlesource.com/platform/frameworks/support/+archive/{rev}/graphics/graphics-path.tar.gz',p)
        with tarfile.open(p) as t:
            names=[n.name for n in t.getmembers() if n.isfile()]
            assert all(not pathlib.PurePosixPath(n).is_absolute() and '..' not in pathlib.PurePosixPath(n).parts for n in names)
            assert any(n.endswith('pathway.cpp') for n in names) and any(n.endswith('build.gradle') for n in names)
            entry=report['findings']['graphicsReleaseSource'];entry.update(size=p.stat().st_size,sha256=sha(p),nativeSources=[n for n in names if n.endswith(('.cpp','.c','.h','.hpp','CMakeLists.txt','.map'))])
    except Exception as e:
        p.unlink(missing_ok=True)
        report['gaps'].append('graphics exact release source archive unavailable: '+str(e))
report['gaps'].append('no independent AndroidX native recompilation; source release link/archives and license evidence only')
(out/'GRAPHICS-JAVA-SOURCE-REVIEW.json').write_text(json.dumps(report,indent=2,sort_keys=True)+'\n')
print('GRAPHICS JAVA SOURCE REVIEW',json.dumps({'graphicsCoordinate':g['coordinate'],'graphicsNativeEntries':g.get('nativeEntries',[]),'findings':report['findings'],'gaps':report['gaps']},ensure_ascii=False),flush=True)
