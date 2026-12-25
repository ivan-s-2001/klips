import subprocess,sys
prior,focus,combined,baseline=sys.argv[1:]
def git(ref,path):
 return subprocess.check_output(['git','show',ref+':'+path],text=True)
root='app/src/main/java/app/falseheat/clips/'
# Only local route call-site changes; dedupe, cancellation and feed operations retained.
p=root+'ClipWorker.kt'
assert git(prior,p).replace('CobaltPrefs.selected(context)?.value','null')==git(combined,p),p
p=root+'ClipModel.kt'
assert git(combined,p).replace('    SIZE_LIMIT("Ролик превышает ограничение 500 МБ."),\n','')==git(prior,p),p
p=root+'LibraryUi.kt'
assert git(prior,p).replace('                Text("Папка Movies/Клипс",','                Text("Локальный движок · сервер не требуется", style=Omb.text.rowSub, color=Omb.colors.textSecondary)\n                Text("Папка Movies/Клипс",').replace('        CobaltSettingsGroup()\n','')==git(combined,p),p
p=root+'ClipStore.kt'
original=git(prior,p)
expected=original.replace('"clips.db", null, 7)','"clips.db", null, 8)').replace('    private val resolver = context.contentResolver','    private val appContext = context.applicationContext\n    private val resolver = context.contentResolver')
expected=expected.replace('            db.execSQL("CREATE INDEX clips_identity ON clips(media_key,state,activity_at)")\n        }\n    }',"""            db.execSQL("CREATE INDEX clips_identity ON clips(media_key,state,activity_at)")
        }
        if(oldVersion<8) {
            // Old pending server requests are now local-only. Preserve saved rows,
            // file URIs, memberships and private endpoint configuration/history.
            db.execSQL("UPDATE clips SET cobalt_endpoint='' WHERE state IN ('QUEUED','ACTIVE','PUBLISHING')")
            CobaltPrefs.disable(appContext)
        }
    }""")
assert expected==git(combined,p),p
assert git(focus,root+'CobaltEngine.kt')==git(combined,root+'CobaltEngine.kt')
for name in ['AlbumModel.kt','AlbumsUi.kt','GalleryFeed.kt','GalleryTimeline.kt','ClipGallery.kt','MediaIdentity.kt','WelcomeUi.kt']:
 assert git(prior,root+name)==git(combined,root+name),name
assert 'CobaltEngine.download(' not in git(combined,root+'ClipEngine.kt')
assert 'CobaltPrefs.selected(' not in git(combined,root+'ClipWorker.kt')
assert 'CobaltSettingsGroup()' not in git(combined,root+'LibraryUi.kt')
print('SCOPED SOURCE EQUIVALENCE: unchanged gallery/album/dedup/receiver/welcome; only route migrations/settings; legacy endpoint no production routing')

# Final PlayerActivity differs from 23 prior passes only by slider accessibility semantics.
p=root+'PlayerActivity.kt'
actual=git(combined,p)
for line in ["import androidx.compose.ui.semantics.clearAndSetSemantics\n","import androidx.compose.ui.semantics.ProgressBarRangeInfo\n","import androidx.compose.ui.semantics.progressBarRangeInfo\n","import androidx.compose.ui.semantics.setProgress\n","import androidx.compose.ui.semantics.stateDescription\n","import androidx.compose.ui.semantics.disabled\n"]:
 assert actual.count(line)==1,line
 actual=actual.replace(line,'')
block="                            .clearAndSetSemantics {\n                                // One actionable accessibility node: don't put the label\n                                // on a separate wrapper from Slider's inner progress node.\n                                contentDescription=\"Перемотка видео\"\n                                stateDescription=\"${timeLabel(displayTime)} из ${timeLabel(durationMs)}\"\n                                progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f,0)\n                                if(settled && durationMs>0 && !playbackError) setProgress { requested ->\n                                    if(!requested.isFinite()) false\n                                    else {\n                                        val target=seekToFraction(requested.coerceIn(0f,1f))\n                                        if(target==null)false else {\n                                            scrubFraction=null\n                                            positionMs=target\n                                            true\n                                        }\n                                    }\n                                } else disabled()\n                            },\n"
assert actual.count(block)==1
assert actual.replace(block,"                            .semantics { contentDescription=\"Перемотка видео\" },\n")==git(baseline,p)
main_diff=subprocess.check_output(['git','diff','--name-only',baseline,combined,'--','app/src/main'],text=True).splitlines()
assert main_diff==[p],main_diff
print('FINAL SCOPED DIFF: only explicit slider accessibility semantics, actual PlayerControls rechecked')
