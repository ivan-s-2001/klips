#!/usr/bin/env python3
"""Remove one unused unversioned build-time alias from a pinned staged runtime.

Android platform libunwindstack needs Android's own liblzma.so (7-Zip ABI).
Bundled XZ retains its real SONAME liblzma.so.5 and all ELF bytes unchanged.
Rewrite ZIP structure only: compressed bytes, metadata and contents of every
remaining member are preserved. No Android system files or native ELF edits.
"""
import argparse,hashlib,io,json,os,pathlib,re,stat,struct,subprocess,zipfile
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('stage',type=pathlib.Path)
p.add_argument('--expected-report-sha',required=True)
a=p.parse_args()
def sha(b):return hashlib.sha256(b).hexdigest()
rp=a.stage/'RUNTIME-REVIEW.json'
original_report=rp.read_bytes()
assert sha(original_report)==a.expected_report_sha
report=json.loads(original_report)
base=a.stage/'jni'
abis=list(base.iterdir());assert len(abis)==1 and abis[0].is_dir()
jni=abis[0];assert jni.name in ('x86_64','arm64-v8a')
for path in jni.iterdir():
    assert sha(path.read_bytes())==report['jni'][path.name]['sha256']
alias='usr/lib/liblzma.so'
target='usr/lib/liblzma.so.5.8.1'
versioned='usr/lib/liblzma.so.5'
consumers=[]
for name,entry in report['elfInventory'].items():
    assert 'liblzma.so' not in entry['needed'],name
    if 'liblzma.so.5' in entry['needed']:consumers.append(name)
assert sorted(consumers)==['lib/libavcodec.so.61.19.101','lib/python3.12/lib-dynload/_lzma.cpython-312.so']
assert report['elfInventory']['lib/liblzma.so.5.8.1']['soname']=='liblzma.so.5'
path=jni/'libpython.zip.so';old=path.read_bytes()
with zipfile.ZipFile(io.BytesIO(old)) as z:
    assert z.testzip() is None and not z.comment
    infos=z.infolist();assert len({i.filename for i in infos})==len(infos)
    removed=z.getinfo(alias)
    assert stat.S_ISLNK(removed.external_attr>>16) and z.read(removed)==b'liblzma.so.5.8.1'
    assert stat.S_ISLNK(z.getinfo(versioned).external_attr>>16) and z.read(versioned)==b'liblzma.so.5.8.1'
    assert sha(z.read(target))==report['elfInventory']['lib/liblzma.so.5.8.1']['sha256']
    for info in infos:
        assert not(info.flag_bits & 8), 'Unexpected data descriptor'
    # Local file record is exactly its header, name, extras, and compressed bytes.
    start=removed.header_offset
    assert old[start:start+4]==b'PK\x03\x04'
    n,e=struct.unpack_from('<HH',old,start+26)
    end=start+30+n+e+removed.compress_size
    assert end==min(i.header_offset for i in infos if i.header_offset>start)
    eocd=struct.unpack('<4s4H2LH',old[-22:])
    sig,disk,central_disk,ndisk,total,cdsize,cdoff,comment=eocd
    assert sig==b'PK\x05\x06' and disk==central_disk==comment==0 and ndisk==total==len(infos)
    assert cdoff==z.start_dir and cdoff+cdsize==len(old)-22
    # Rewrite central directory only, shifting local header offsets after removal.
    pos=cdoff;records=[]
    for info in infos:
        assert old[pos:pos+4]==b'PK\x01\x02'
        namelen,extra,commentlen=struct.unpack_from('<HHH',old,pos+28)
        size=46+namelen+extra+commentlen
        rec=bytearray(old[pos:pos+size]);pos+=size
        assert rec[46:46+namelen]==info.filename.encode('ascii')
        localoff=struct.unpack_from('<L',rec,42)[0]
        assert localoff==info.header_offset
        if info.filename==alias:continue
        if localoff>start:struct.pack_into('<L',rec,42,localoff-(end-start))
        records.append(bytes(rec))
    assert pos==len(old)-22 and len(records)==len(infos)-1
    central=b''.join(records)
    prefix=old[:start]+old[end:cdoff]
    new=prefix+central+struct.pack('<4s4H2LH',sig,0,0,total-1,total-1,len(central),len(prefix),0)
    # Verify exact preserved contents/metadata; all ELFs remain byte-identical.
    with zipfile.ZipFile(io.BytesIO(new)) as w:
        assert w.testzip() is None and w.namelist()==[i.filename for i in infos if i.filename!=alias]
        for i in infos:
            if i.filename==alias:continue
            j=w.getinfo(i.filename)
            for attr in ('CRC','file_size','compress_size','compress_type','date_time','external_attr','internal_attr','flag_bits','extra','comment','create_system','create_version','extract_version'):
                assert getattr(i,attr)==getattr(j,attr),(i.filename,attr)
            assert z.read(i)==w.read(j),i.filename
        assert alias not in w.namelist() and w.read(versioned)==b'liblzma.so.5.8.1'
path.write_bytes(new)
report['jni'][path.name]={'size':len(new),'sha256':sha(new)}
assert report['zipEntryCounts']['python']>1
report['zipEntryCounts']['python']-=1
report['runtimePackagingFix']={'removedAlias':alias,'target':target,'versionedAliasRetained':versioned,'retainedSoname':'liblzma.so.5','consumers':sorted(consumers),'originalReportSHA256':a.expected_report_sha,'originalArchiveSHA256':sha(old),'allRemainingMembersByteIdentical':True,'nativeELFsModified':False}
rp.write_text(json.dumps(report,indent=2,sort_keys=True)+'\n')
print(json.dumps({'abi':jni.name,'oldArchive':sha(old),'newArchive':sha(new),'oldBytes':len(old),'newBytes':len(new),'reportSHA256':sha(rp.read_bytes()),'removed':alias,'ELFsUnchanged':report['elfCount']},sort_keys=True))
