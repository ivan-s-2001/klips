#!/usr/bin/env python3
"""Verify the exact self-built 0.1.3 evidence. No publication or fake owner approval.
Legacy Maven AAR manifest remains applicable only to legacy builds; this
separate gate checks actual source-built runtime and packaging provenance.
The technical record is not a legal certification. The owner must explicitly
review the technical summary and authorize public distribution.
"""
import argparse,hashlib,io,json,pathlib,re,stat,subprocess,tarfile,zipfile
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--evidence',type=pathlib.Path,required=True)
p.add_argument('--parts',type=pathlib.Path,required=True)
p.add_argument('--apk',type=pathlib.Path,required=True)
p.add_argument('--unsigned',type=pathlib.Path,required=True,help='Exact CI unsigned application; compare entry hashes after offline signing')
p.add_argument('--apksigner',type=pathlib.Path,required=True,help='Exact official Android SDK 37.0.0 apksigner.jar')
p.add_argument('--approval',type=pathlib.Path,help='Exact owner authorization record; absent means public gate remains blocked')
a=p.parse_args()
raw=a.evidence.read_bytes();m=json.loads(raw)
sha=lambda b:hashlib.sha256(b).hexdigest()
def file_check(path,size,digest):
    assert path.is_file() and not path.is_symlink() and path.stat().st_size==size,path
    with path.open('rb') as f:assert hashlib.file_digest(f,'sha256').hexdigest()==digest,path
assert m['schemaVersion']==2 and m['architecture']=='selfbuilt-arm64-no-upstream-native-aar'
assert m['appCommit']=='04061e6cec65fc187cc881d0e86ab337e66cb1c2'
assert m['ownerReview'] is None and m['technicalReview']['publicReleaseAllowed'] is False
assert m['technicalReview']['sourceArchiveChecks']==21 and m['technicalReview']['recipePatches']==3
assert m['technicalReview']['nativeNoticeFiles']==34 and m['technicalReview']['embeddedReleaseDistinctNoticeEntries']==56
assert m['technicalReview']['x86AndroidPassed']==m['technicalReview']['x86AndroidExpectedTests']==18
assert m['technicalReview']['actualARM64RuntimeVerified'] is False
parts={}
for item in m['sourceParts']+m['supplementalParts']:
    n=item['name']
    assert pathlib.PurePath(n).name==n and n not in parts
    path=a.parts/n
    file_check(path,item['size'],item['sha256'])
    parts[n]=path
assert set(parts)=={'source-native-arm64.tar.gz','source-app-0.1.3.tar.gz','source-graphics-java.tar.gz','source-release-licenses.tar.gz','SOURCE-MANIFEST.json','NATIVE-PACKAGING-REVIEW.json','GRAPHICS-JAVA-SOURCE-REVIEW.json','RELEASE-JAVA-RUNTIME-GRAPH.json','NOTIFICATION-X86-RESULTS.json'}
notification=json.loads(parts['NOTIFICATION-X86-RESULTS.json'].read_bytes())
assert notification['actualAndroidInstrumentation'] is True and notification['expected']==notification['passed']==3 and notification['failed']==0
assert all(x['pass'] is True for x in notification['tests'])
assert {x['method'] for x in notification['tests']}=={'quickShareCompletionThenCancelSequence','quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser','quickShareCancelNotificationStopsActiveQueue'}
# Verify actual immutable app commit files, one documented Windows EOL conversion.
actual={}
with tarfile.open(parts['source-app-0.1.3.tar.gz']) as t:
    for member in t:
        if member.isdir():continue
        name=pathlib.PurePosixPath(member.name)
        assert not name.is_absolute() and '..' not in name.parts and name.parts[0]=='klips'
        rel='/'.join(name.parts[1:]);assert rel not in actual
        if member.issym():b=member.linkname.encode()
        elif member.isfile():b=t.extractfile(member).read()
        else:raise RuntimeError('Unexpected source tar entry '+member.name)
        if rel=='gradlew.bat':b=b.replace(b'\r\n',b'\n')
        actual[rel]=hashlib.sha1(b'blob '+str(len(b)).encode()+b'\0'+b).hexdigest()
assert actual==m['appGitBlobs'] and len(actual)==223
assert 'scripts/strip-lzma-build-alias.py' in actual
# Native package unchanged except alias; all exact source and recipe fields are retained.
runtime=json.loads(parts['NATIVE-PACKAGING-REVIEW.json'].read_bytes())
fix=runtime['runtimePackagingFix']
assert runtime['elfCount']==146 and runtime['missing']=={} and runtime['publicReleaseAllowed'] is False
assert fix['removedAlias']=='usr/lib/liblzma.so' and fix['retainedSoname']=='liblzma.so.5'
assert fix['nativeELFsModified'] is False and fix['allRemainingMembersByteIdentical'] is True
assert runtime['jni']['libpython.zip.so']['sha256']==m['sourceProof']['pythonArchiveSHA256']
assert runtime['sourceComponents'] and len(runtime['sourceNoticeFiles'])==34
graph=json.loads(parts['RELEASE-JAVA-RUNTIME-GRAPH.json'].read_bytes())
assert graph['configuration']=='releaseRuntimeClasspath' and len(graph['components'])==115
assert not graph['unresolved'] and not graph['artifactErrors']
assert not any('youtubedl-android:' in e['coordinate'] for e in graph['components'])
required={(r['coordinate'],n['sourcePath'],n['sha256']) for r in graph['components'] for n in r['notices']}
assert len(required)==56
# Check unsigned candidate bytes from CI, actual signed payload and permanent signer.
assert m['packageName']=='app.falseheat.clips' and m['versionName']=='0.1.3' and m['versionCode']==4
file_check(a.unsigned,m['unsignedApk']['size'],m['unsignedApk']['sha256'])
with zipfile.ZipFile(a.unsigned) as u, zipfile.ZipFile(a.apk) as signed:
    assert u.testzip() is None and signed.testzip() is None
    original={x.filename:sha(u.read(x)) for x in u.infolist() if not x.is_dir()}
    received={x.filename:sha(signed.read(x)) for x in signed.infolist() if not x.is_dir() and x.filename in original}
    assert original==received
    assert all(n in original or re.fullmatch(r'META-INF/[^/]+\.(?:SF|RSA|DSA)|META-INF/MANIFEST\.MF',n,re.I) for n in signed.namelist() if not n.endswith('/'))
# Check signed APK byte identity and the precise release graph notice assets.
file_check(a.apk,m['signedApk']['size'],m['signedApk']['sha256'])
file_check(a.apksigner,1181416,'2defad215d7ff52968a409cde528cdaef7918b115e276b8e3378ca7a178e4180')
verification=subprocess.check_output(['java','-jar',str(a.apksigner),'verify','--min-sdk-version','24','--verbose','--print-certs',str(a.apk)],text=True)
assert 'Verified using v2 scheme (APK Signature Scheme v2): true' in verification and 'Verified using v3 scheme (APK Signature Scheme v3): true' in verification
certs=set(re.findall(r'certificate SHA-256 digest: ([0-9a-f]{64})',verification))
assert certs=={m['signedApk']['certificateSha256']}
with zipfile.ZipFile(a.apk) as z:
    assert z.testzip() is None
    assert sha(z.read('AndroidManifest.xml'))==m['signedApk']['manifestSHA256']
    assert sha(z.read('lib/arm64-v8a/libpython.zip.so'))==m['sourceProof']['pythonArchiveSHA256']
    with zipfile.ZipFile(io.BytesIO(z.read('lib/arm64-v8a/libpython.zip.so'))) as nz:
        assert nz.testzip() is None and 'usr/lib/liblzma.so' not in nz.namelist()
        assert nz.read('usr/lib/liblzma.so.5')==b'liblzma.so.5.8.1'
    indexraw=z.read('assets/licenses/runtime/RUNTIME-NOTICE-INDEX.json')
    assert sha(indexraw)==m['sourceProof']['releaseNoticeIndexSHA256']
    index=json.loads(indexraw);assert index['configuration']==graph['configuration']
    found=set()
    for row in index['artifacts']:
        for n in row['notices']:
            b=z.read('assets/'+n['asset']);assert len(b)==n['size'] and sha(b)==n['sha256']
            found.add((row['coordinate'],n['sourcePath'],n['sha256']))
    assert required==found
    # The preserved release-variant notice evidence part matches this signed APK.
    with tarfile.open(parts['source-release-licenses.tar.gz']) as t:
        assert t.extractfile('klips-release-license/JAVA-RUNTIME-GRAPH.json').read()==parts['RELEASE-JAVA-RUNTIME-GRAPH.json'].read_bytes()
        archived=t.extractfile('release/licenses/runtime/RUNTIME-NOTICE-INDEX.json').read()
        assert archived==indexraw
        for row in index['artifacts']:
            for n in row['notices']:
                assert t.extractfile('release/'+n['asset']).read()==z.read('assets/'+n['asset'])
print('TECHNICAL EVIDENCE VERIFIED: actual self-built source parts, exact app Git blobs, signed APK, 56 release notices.')
if not a.approval:
    raise SystemExit('PUBLIC RELEASE BLOCKED: owner review/explicit authorization absent; technical verification is not owner approval.')
review=json.loads(a.approval.read_bytes())
assert review['reviewedBy']=='ivan-s-2001'
assert review['approvedAction']=='publish exact Klips 0.1.3 and accompanying source'
assert review['explicitOwnerAuthorization'] is True
assert review['appCommit']==m['appCommit']
assert review['signedApkSHA256']==m['signedApk']['sha256']
assert review['technicalEvidenceSHA256']==sha(raw)
assert review['includesBuildScriptsAndPatches'] is True
assert review['complete'] is True and review['unresolved']==[]
print('Owner authorization record and exact source evidence verified. Publish only through separately authorized release action; verify public hosted bytes afterwards.')
