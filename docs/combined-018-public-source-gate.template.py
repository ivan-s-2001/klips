#!/usr/bin/env python3
"""Verify the exact self-built 0.1.8 evidence. No publication or fake owner approval.
Legacy Maven AAR manifest remains applicable only to legacy builds; this
separate gate checks actual source-built runtime and packaging provenance.
The technical record is not a legal certification. The owner must explicitly
authorize public distribution. A scoped standing authorization covering checked
Klips releases may be recorded without pretending the owner inspected bytes.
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
assert m['appCommit']=='__EXACT_ARM_COMMIT__'
assert m['ownerReview'] is None and m['technicalReview']['publicReleaseAllowed'] is False
assert m['technicalReview']['sourceArchiveChecks']==21 and m['technicalReview']['recipePatches']==3
assert m['technicalReview']['nativeNoticeFiles']==34 and m['technicalReview']['embeddedReleaseDistinctNoticeEntries']==56
assert m['technicalReview']['x86AndroidPassed']==m['technicalReview']['x86AndroidExpectedTests']==52
assert m['technicalReview']['actualARM64RuntimeVerified'] is False
parts={}
for item in m['sourceParts']+m['supplementalParts']:
    n=item['name']
    assert pathlib.PurePath(n).name==n and n not in parts
    path=a.parts/n
    file_check(path,item['size'],item['sha256'])
    parts[n]=path
assert set(parts)=={'source-native-arm64.tar.gz','source-app-0.1.8.tar.gz','source-graphics-java.tar.gz','source-release-licenses.tar.gz','SOURCE-MANIFEST.json','NATIVE-PACKAGING-REVIEW.json','GRAPHICS-JAVA-SOURCE-REVIEW.json','RELEASE-JAVA-RUNTIME-GRAPH.json','COMBINED-X86-RESULTS.json','UNIT-TESTS.json'}
unit=json.loads(parts['UNIT-TESTS.json'].read_bytes())
assert unit['tests']==m['technicalReview']['armJVMTestsPassed']==__EXACT_ARM_JVM_TEST_COUNT__ and unit['failures']==unit['errors']==unit['skipped']==0
assert unit['variant']=='debug' and unit['releaseLintAndAssembly']=='separate-required-tasks'
combined=json.loads(parts['COMBINED-X86-RESULTS.json'].read_bytes())
assert combined['actualAndroidInstrumentation'] is True and combined['expected']==combined['passed']==37 and combined['failed']==0
assert combined['apiLevel']==35 and combined['abi']=='x86_64'
assert combined['priorIndependentRun']==51855159288 and combined['priorIndependentCommit']=='96e6f92ebb2fdb40d1764578737be9d6e5359c1a'
assert combined['focusedUiRun']==51857056404 and combined['focusedUiCommit']=='bcda90fa37bedfbfceeb451ed307c37440520045'
assert combined['combinedChangedRun']==51858329294 and combined['combinedChangedCommit']=='66c2b42861936ed253beef08e80a476b01d29e07'
assert combined['playerFocusRun']==__EXACT_PLAYER_FOCUS_RUN__ and combined['playerFocusCommit']=='__EXACT_PLAYER_FOCUS_COMMIT__'
assert combined['playerDefaultRun']==51863932978 and combined['playerDefaultCommit']=='bbe9f1bbf2e66a8d99d2ee6cc12972f4cc50ac56'
assert combined['playerDefaultCases']==1 and combined['playerFinalScopedCases']==1
assert combined['playerSmallRun']==51865126607 and combined['playerSmallCommit']=='14fbd8f679ae9bf998956bbab751877fdb712ec2' and combined['playerSmallCases']==1
assert combined['combinedChangedCases']==23 and combined['playerFocusCases']==3 and combined['reusedActualCases']==26
assert combined['sameEphemeralInstalledSignerUpgrade'] is True and combined['localOnlyProductionRouting'] is True and combined['actualSyntheticLocalAacH264MuxTlsCancel'] is True
assert combined['upgrade']['fromVersionCode']==8 and combined['upgrade']['toVersionCode']==9 and combined['upgrade']['oldConfiguredPendingResumedLocally'] is True
assert re.fullmatch(r'[0-9a-f]{64}',combined['upgrade']['installedCertificateSHA256'])
assert combined['actualARM64RuntimeVerified'] is False
assert combined['uniqueGalleryScreens'] and combined['uniquePlayerControlScreens'] and combined['actualLandscapeGeometry']
assert len(combined['standard'])==11 and len(set(combined['standard']))==11
assert set(combined['priorCases'])=={'omb-design-default','omb-design-small','welcome-default','welcome-small','welcome-inbound','album-store','album-ui-default','album-ui-small','dedup-file','dedup-alias','dedup-retry-race','bulk-receiver'}
assert combined['focusedCases']=={'cobalt-tls':'actualHttpsCobaltTunnelStoresSyntheticVideoAndAudio','cobalt-cancel':'actualSlowHttpsTunnelCanBeCanceledWithoutPartialVideo','gallery-feed':'feedHasPendingTileDateJumpSelectionAndNoQueueTab'}
assert set(combined['combinedCases'])=={'native-progressive','native-split','native-dependencies','native-cancel','local-engine-mux','local-engine-denied','local-engine-tls','queue-local-route','legacy-store','auto-foreground','auto-background','auto-recreation','auto-cancel','notification-sequence','notification-share','notification-cancel','local-settings-default','local-settings-small','reels-default','reels-small','reels-landscape','reels-controls-default','reels-controls-small','reels-controls-landscape','upgrade-seed','upgrade-verify'}
assert all(combined['combinedCases']['reels-controls-'+mode]=='physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder' for mode in ('default','small','landscape'))
# Verify actual immutable app commit files, one documented Windows EOL conversion.
actual={}
with tarfile.open(parts['source-app-0.1.8.tar.gz']) as t:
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
assert actual==m['appGitBlobs'] and len(actual)==__EXACT_APP_GIT_BLOB_COUNT__
assert 'scripts/strip-lzma-build-alias.py' in actual
wrapper='app/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt'
assert actual[wrapper]=='8b81137e718b4992ad7c3d31a764dbde197145f8'
with tarfile.open(parts['source-app-0.1.8.tar.gz']) as source:
    assert sha(source.extractfile('klips/'+wrapper).read())=='f577c742bbbaf97ec1a9ce907f992a8d8e0c9233ed4a69aa2ce065760152c44f'
    worker=source.extractfile('klips/app/src/main/java/app/falseheat/clips/ClipWorker.kt').read()
    assert b'CobaltEngine.download' not in worker and b'CobaltPrefs.selected' not in worker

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
assert m['packageName']=='app.falseheat.clips' and m['versionName']=='0.1.8' and m['versionCode']==9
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
assert m['signedApk']['certificateSha256']=='11461cf6ba252df4d8004a5d4bae272ca44751aca59297af1e85498e388d6cf2'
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
    # New OMB-derived design, fonts and platform artwork must travel with
    # their exact source and licenses/attribution, not just a runtime graph.
    with tarfile.open(parts['source-app-0.1.8.tar.gz']) as source:
        for name in ('OpenMemeBand-LICENSE.txt','Fonts-OFL-LICENSE.txt','SimpleIcons-LICENSE.md','SimpleIcons-TRADEMARK-NOTICE.md'):
            b=source.extractfile('klips/licenses/'+name).read()
            assert z.read('assets/licenses/'+name)==b,name
        fonts={sha(source.extractfile('klips/app/src/main/res/font/'+name).read()) for name in ('nunito.ttf','bricolage_grotesque.ttf')}
        apkfonts={sha(z.read(name)) for name in z.namelist() if name.startswith('res/') and name.endswith('.ttf')}
        assert fonts<=apkfonts,(fonts,apkfonts)
        for platform in ('youtube','instagram','tiktok','facebook'):
            original=source.extractfile('klips/art/source-icons/'+platform+'.svg').read()
            assert b'<svg' in original and b'<path' in original
        assert source.extractfile('klips/art/source-icons/README.md').read()
    # The preserved release-variant notice evidence part matches this signed APK.
    with tarfile.open(parts['source-release-licenses.tar.gz']) as t:
        assert t.extractfile('klips-release-license/JAVA-RUNTIME-GRAPH.json').read()==parts['RELEASE-JAVA-RUNTIME-GRAPH.json'].read_bytes()
        archived=t.extractfile('release/licenses/runtime/RUNTIME-NOTICE-INDEX.json').read()
        assert archived==indexraw
        for row in index['artifacts']:
            for n in row['notices']:
                assert t.extractfile('release/'+n['asset']).read()==z.read('assets/'+n['asset'])
print('TECHNICAL EVIDENCE VERIFIED: actual self-built source parts, exact app Git blobs, signed APK, 56 release runtime notices, exact OMB MIT/OFL and platform artwork notices.')
if not a.approval:
    raise SystemExit('PUBLIC RELEASE BLOCKED: owner review/explicit authorization absent; technical verification is not owner approval.')
review=json.loads(a.approval.read_bytes())
assert review['reviewedBy']=='ivan-s-2001'
assert review['approvedAction']=='publish exact Klips 0.1.8 and accompanying source'
assert review['explicitOwnerAuthorization'] is True
assert review['appCommit']==m['appCommit']
assert review['signedApkSHA256']==m['signedApk']['sha256']
assert review['technicalEvidenceSHA256']==sha(raw)
assert review['includesBuildScriptsAndPatches'] is True
assert review['complete'] is True and review['unresolved']==[]
print('Owner authorization record and exact source evidence verified. Publish only through separately authorized release action; verify public hosted bytes afterwards.')
