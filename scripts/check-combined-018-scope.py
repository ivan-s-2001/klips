import subprocess,sys
prior,focus,combined=sys.argv[1:]
def git(ref,path):
 return subprocess.check_output(['git','show',ref+':'+path],text=True)
root='app/src/main/java/app/falseheat/clips/'
# Only local route call-site changes; dedupe, cancellation and feed operations retained.
p=root+'ClipWorker.kt'
assert git(prior,p).replace('CobaltPrefs.selected(context)?.value','null')==git(combined,p),p
p=root+'ClipModel.kt'
assert git(prior,p).replace('    STORAGE("Не удалось сохранить в галерее. Проверьте свободное место."),','    STORAGE("Не удалось сохранить в галерее. Проверьте свободное место."),\n    SIZE_LIMIT("Ролик превышает ограничение 500 МБ."),')==git(combined,p),p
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
