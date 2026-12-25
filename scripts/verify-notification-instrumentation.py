#!/usr/bin/env python3
"""Fail closed unless each isolated case and same-process sequence pass on Android."""
import json,re,sys,pathlib
raw=pathlib.Path(sys.argv[1]).read_text(errors='replace')
methods=['quickShareCompletionThenCancelSequence',
         'quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser',
         'quickShareCancelNotificationStopsActiveQueue']
cls='app.falseheat.clips.NotificationShareTest'
chunks=re.split(r'^=== CASE (\w+) ===\s*$',raw,flags=re.M)
assert len(chunks)==7 and [chunks[i] for i in (1,3,5)]==methods,chunks[::2]
results=[]
for index,method in enumerate(methods):
    part=chunks[2*index+2]
    records=[];status={}
    for line in part.splitlines():
        if line.startswith('INSTRUMENTATION_STATUS: '):
            key,sep,value=line[len('INSTRUMENTATION_STATUS: '):].partition('=')
            if sep:status[key]=value
        elif line.startswith('INSTRUMENTATION_STATUS_CODE: '):
            code=int(line.rsplit(' ',1)[1])
            if 'class' in status and 'test' in status: records.append((status['class'],status['test'],code))
            status={}
    ok=(records.count((cls,method,0))==1 and not any(code<0 or c!=cls or t!=method for c,t,code in records)
        and bool(re.search(r'^INSTRUMENTATION_CODE: -1$',part,re.M))
        and bool(re.search(r'OK \(1 test\)',part)))
    results.append({'method':method,'pass':ok,'records':records})
result={'expected':3,'passed':sum(x['pass'] for x in results),'failed':sum(not x['pass'] for x in results),'actualAndroidInstrumentation':True,'tests':results}
pathlib.Path(sys.argv[2]).write_text(json.dumps(result,indent=2)+'\n')
print('NOTIFICATION FLOW ACTUAL ANDROID:',result)
assert result['passed']==3,result
