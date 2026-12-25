#!/usr/bin/env python3
"""Fail closed unless both actual Android notification test methods passed."""
import json,re,sys,pathlib
raw=pathlib.Path(sys.argv[1]).read_text(errors='replace')
expect={
 ('app.falseheat.clips.NotificationShareTest','quickShareCancelNotificationStopsActiveQueue'),
 ('app.falseheat.clips.NotificationShareTest','quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser')}
records=[];status={}
for line in raw.splitlines():
    if line.startswith('INSTRUMENTATION_STATUS: '):
        key,sep,value=line[len('INSTRUMENTATION_STATUS: '):].partition('=')
        if sep:status[key]=value
    elif line.startswith('INSTRUMENTATION_STATUS_CODE: '):
        code=int(line.rsplit(' ',1)[1])
        if 'class' in status and 'test' in status:
            records.append((status['class'],status['test'],code))
        status={}
passed={(c,t) for c,t,code in records if code==0}
failed=[(c,t,code) for c,t,code in records if code<0]
assert passed==expect and not failed and len([1 for _,_,code in records if code==0])==2,(passed,failed,records)
assert re.search(r'^INSTRUMENTATION_CODE: -1$',raw,re.M)
assert re.search(r'OK \(2 tests\)',raw),raw[-4000:]
result={'expected':2,'passed':2,'failed':0,'actualAndroidInstrumentation':True,'tests':[c+'#'+t for c,t in sorted(passed)]}
pathlib.Path(sys.argv[2]).write_text(json.dumps(result,indent=2)+'\n')
print('NOTIFICATION FLOW 2/2 ACTUAL ANDROID PASS:',result)
