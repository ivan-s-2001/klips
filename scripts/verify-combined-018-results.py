import json,pathlib,re,tarfile,sys,xml.etree.ElementTree as ET,hashlib,os,struct
p=pathlib.Path(sys.argv[1])
def case(label,method):
 s=(p/(label+'.txt')).read_text()
 assert re.search(r'^INSTRUMENTATION_STATUS: test='+re.escape(method)+r'$',s,re.M),label
 assert len(re.findall(r'^INSTRUMENTATION_STATUS_CODE: 0$',s,re.M))==1 and not re.search(r'^INSTRUMENTATION_STATUS_CODE: -\d+',s,re.M),label
 assert re.search(r'^INSTRUMENTATION_CODE: -1$',s,re.M) and 'OK (1 test)' in s,label
base={
"GalleryTest":{"uniqueNamesPendingCancelAndGalleryIndex","androidShareTargetLaunchesWithTextOnly","shareBackReturnsToIndependentSourceApp","independentReceiverReadsBothRealMediaTracksUsingGrantedUri","onlyExplicitSourceSilenceAllowsVideoWithoutAudio","queueStateAndLateCancelAreAtomic"},
"LibraryUiTest":{"galleryOpensAddSheetAndSettingsWithoutLeavingApp","galleryShowsActualFixtureWithSearchAndProtectedDelete","deniedNotificationShowsUnsentBackgroundClipUntilUserOpensChooser","galleryVisualFixtureDisplaysRealFramesAtSeveralAspectRatios","settingsShowsOpenSourceLicenseText"}}
expected={(f"app.falseheat.clips.{c}",n) for c,ns in base.items() for n in ns}
seen={}
with tarfile.open(p/'X86-ANDROID-TEST-RESULTS.tar.gz','r:gz') as t:
 for f in t.getmembers():
  if f.isfile() and pathlib.PurePosixPath(f.name).name.startswith('TEST-') and f.name.endswith('.xml'):
   for item in ET.fromstring(t.extractfile(f).read()).iter('testcase'):
    k=(item.get('classname'),item.get('name'))
    seen[k]=seen.get(k,True) and all(item.find(tag) is None for tag in ('failure','error','skipped'))
assert len(expected)==11 and all(seen.get(k)==True for k in expected),seen
prior={
"omb-design-default":"galleryAndFormsInBothThemesAtActualViewport","omb-design-small":"galleryAndFormsInBothThemesAtActualViewport",
"welcome-default":"welcomeUsesActualPlatformsAndConsentOnceWithHelpReplay","welcome-small":"welcomeUsesActualPlatformsAndConsentOnceWithHelpReplay",
"welcome-inbound":"firstExternalSharePreservesUrlAndOnlyRequiresDownloadConsent",
"album-store":"membershipIsDurableIdempotentAndDeletingAlbumNeverDeletesMedia","album-ui-default":"sourceCollectionsCustomAlbumAndProtectedDeletionKeepFiles","album-ui-small":"sourceCollectionsCustomAlbumAndProtectedDeletionKeepFiles",
"dedup-file":"activeAndCompletedDuplicatesReuseRealFileAndKeepAlbums","dedup-alias":"firstPartyResolvedAliasCoalescesBeforeFilePublication","dedup-retry-race":"terminalRetryHasFreshWorkerIdentityAndLateOldCallbacksCannotMutateIt","bulk-receiver":"independentReceiverReadsBothMultipleVideoUris"}
focus={"cobalt-tls":"actualHttpsCobaltTunnelStoresSyntheticVideoAndAudio","cobalt-cancel":"actualSlowHttpsTunnelCanBeCanceledWithoutPartialVideo","gallery-feed":"feedHasPendingTileDateJumpSelectionAndNoQueueTab"}
changed={
"native-progressive":"pinnedRuntimeDownloadsSyntheticOwnVideoWithAudio","native-split":"pinnedRuntimeMergesSeparateSyntheticVideoAndAudio","native-dependencies":"sourceBuiltNativeDependenciesRunInsideAndroid","native-cancel":"cancelsActiveSyntheticDownload",
"local-engine-mux":"ownProgressiveAndActualNativeSeparateMuxContainBothTracks","local-engine-denied":"accessRefusedAndCanceledLocalTransferNeverPublishOrLeavePartialFile","local-engine-tls":"actualOwnTlsBytesRedirectSizeAndCancellation",
"queue-local-route":"configuredLegacyEndpointCannotRouteNewOrRetriedWork","legacy-store":"endpointSnapshotIsExplicitDurableAndDuplicateKeepsActiveRoute",
"auto-foreground":"foregroundAutomaticallySharesExactlyOnceAndReturnsToSource","auto-background":"leavingVisibleFlowNeverOpensChooserFromBackground","auto-recreation":"activityRecreationKeepsSameQueuedClipAndOneChooser","auto-cancel":"visibleCancelDoesNotPublishMediaOrChooser",
"notification-sequence":"quickShareCompletionThenCancelSequence","notification-share":"quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser","notification-cancel":"quickShareCancelNotificationStopsActiveQueue",
"local-settings-default":"localEngineHasNoServerControlAndPlatformShelfRemains","local-settings-small":"localEngineHasNoServerControlAndPlatformShelfRemains",
"reels-default":"physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip","reels-small":"physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip","reels-landscape":"physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip",
"reels-controls-default":"physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder","reels-controls-small":"physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder","reels-controls-landscape":"physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder",
"upgrade-seed":"seedVersion8VideoAlbumAndPreferences","upgrade-verify":"verifyVersion9RetainsMediaAlbumAndDoesNotForceWelcome"}
for label,method in {**prior,**focus,**changed}.items():case(label,method)
assert len(prior)==12 and len(focus)==3 and len(changed)==26
digests=set()
for name in ('old','new','test'):
 d=(p/f'upgrade-{name}-digest.txt').read_text().strip()
 report=(p/f'upgrade-installed-{name}-cert.txt').read_text()
 certs=set(re.findall(r'^(?:V[123](?:\.\d+)? Signer:|Signer #1) certificate SHA-256 digest: ([0-9a-f]{64})$',report,re.M))
 assert certs=={d} and re.search(r'^Number of signers: 1$',report,re.M),name
 digests.add(d)
assert len(digests)==1
f=json.loads((p/'PLAYER-FOCUS-018-RESULTS.json').read_text())
assert f['actualAndroidInstrumentation'] and f['expected']==f['passed']==1 and f['failed']==0
def unique_screens(names):
 raw=[(p/n).read_bytes() for n in names]
 assert all(b[:8]==b'\x89PNG\r\n\x1a\n' and len(b)>10000 for b in raw),names
 assert len({hashlib.sha256(b).hexdigest() for b in raw})==len(names),names
unique_screens(['gallery-inline-progress.png','gallery-date-jump.png','gallery-selection.png'])
for mode,geometry in [('default',(1080,1920)),('small',(720,1280)),('landscape',(1920,1080))]:
 names=[f'reels-controls-{mode}.png',f'reels-controls-{mode}-boost.png',f'reels-controls-{mode}-paused-seek.png']
 unique_screens(names)
 assert all(struct.unpack('>II',(p/n).read_bytes()[16:24])==geometry for n in names),mode
rotated=(p/'reels-controls-rotated.png').read_bytes()
assert rotated[:8]==b'\x89PNG\r\n\x1a\n' and len(rotated)>10000 and struct.unpack('>II',rotated[16:24])==(1920,1080)
assert len(expected)+len(prior)+len(focus)+len(changed)==52
report={"actualAndroidInstrumentation":True,"apiLevel":35,"abi":"x86_64","expected":52,"passed":52,"failed":0,
"priorIndependentRun":51855159288,"priorIndependentCommit":os.environ["PRIOR_X86"],
"focusedUiRun":int(os.environ["FOCUS_RUN"]),"focusedUiCommit":os.environ["FOCUSED_X86"],
"combinedChangedRun":int(os.environ["COMBINED_RUN"]),"combinedChangedCommit":os.environ["COMBINED_X86"],"combinedChangedCases":23,"playerFocusRun":int(os.environ["PLAYER_FOCUS_RUN"]),"playerFocusCommit":os.environ["PLAYER_FOCUS_X86"],"playerFocusCases":3,"playerDefaultRun":int(os.environ["PLAYER_DEFAULT_RUN"]),"playerDefaultCommit":os.environ["PLAYER_DEFAULT_X86"],"playerDefaultCases":1,"playerSmallRun":int(os.environ["PLAYER_SMALL_RUN"]),"playerSmallCommit":os.environ["PLAYER_SMALL_X86"],"playerSmallCases":1,"playerFinalScopedCases":1,"reusedActualCases":26,
"sameEphemeralInstalledSignerUpgrade":True,"upgrade":{"fromVersionCode":8,"toVersionCode":9,"installedCertificateSHA256":next(iter(digests)),"oldConfiguredPendingResumedLocally":True},
"localOnlyProductionRouting":True,"actualSyntheticLocalAacH264MuxTlsCancel":True,
"actualARM64RuntimeVerified":False,"standard":[f"{c}#{n}" for c,n in sorted(expected)],"priorCases":prior,"focusedCases":focus,"combinedCases":changed,"uniqueGalleryScreens":True,"uniquePlayerControlScreens":True,"actualLandscapeGeometry":True,
"rotationProof":"Player rotation actually tested; translucent share panel may inherit source orientation and uses real Activity recreation if physical rotation is blocked."}
pathlib.Path(sys.argv[2]).write_text(json.dumps(report,indent=2)+"\n")
print('COMBINED ANDROID GATE 52/52: 26 unchanged actual + 23 changed actual + 3 scoped PlayerControls actual cases')
