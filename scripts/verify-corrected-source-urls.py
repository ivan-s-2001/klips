#!/usr/bin/env python3
"""Verify four corrected official archive URLs against the original immutable recipe hashes."""
import hashlib,json,pathlib,re,subprocess,sys,tarfile
root=pathlib.Path(__file__).resolve().parents[1]
out=pathlib.Path(sys.argv[1]).resolve();out.mkdir(parents=True,exist_ok=True)
manifest=json.loads((root/"licenses/native-sources.json").read_text())
corrected={
"libgnutls":"https://www.gnupg.org/ftp/gcrypt/gnutls/v3.8/gnutls-3.8.10.tar.xz",
"libxml2":"https://download.gnome.org/sources/libxml2/2.14/libxml2-2.14.6.tar.xz",
"glib":"https://download.gnome.org/sources/glib/2.86/glib-2.86.0.tar.xz",
"libexpat":"https://github.com/libexpat/libexpat/releases/download/R_2_7_3/expat-2.7.3.tar.bz2"
}
rows=[]
for package,url in corrected.items():
    expected={a["sha256"] for a in manifest["archives"] if a["package"]==package}
    assert len(expected)==1
    digest=expected.pop()
    result={"package":package,"correctedURL":url,"expectedSha256":digest}
    filename=url.rsplit("/",1)[1]
    temp=out/(filename+".partial")
    final=out/(digest+"-"+filename)
    run=subprocess.run(["curl","-fsSL","--proto","=https","--proto-redir","=https","--connect-timeout","15","--max-time","60","--output",str(temp),url],capture_output=True,text=True)
    if run.returncode:
        result.update(status="unavailable",error=run.stderr.strip())
    else:
        with temp.open("rb") as f:actual=hashlib.file_digest(f,"sha256").hexdigest()
        if actual!=digest:
            result.update(status="checksum-mismatch",actualSha256=actual)
        else:
            temp.rename(final)
            result.update(status="verified",archive=final.name,size=final.stat().st_size,notices=[])
            dest=out/"notices"/package;dest.mkdir(parents=True,exist_ok=True)
            with tarfile.open(final,"r:*") as t:
                for member in t:
                    if not member.isfile() or member.size>2*1024*1024:continue
                    name=pathlib.PurePosixPath(member.name).name
                    if not re.fullmatch(r"(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE|PATENTS|AUTHORS)([._ -].*)?",name,re.I):continue
                    with t.extractfile(member) as f:data=f.read()
                    path=dest/(hashlib.sha256(member.name.encode()).hexdigest()[:20]+"-"+re.sub(r"[^a-zA-Z0-9._+-]","_",name))
                    path.write_bytes(data)
                    result["notices"].append({"original":member.name,"file":str(path.relative_to(out)),"sha256":hashlib.sha256(data).hexdigest(),"size":len(data)})
    temp.unlink(missing_ok=True)
    rows.append(result)
    print("CORRECTED",package,result["status"],result.get("size",result.get("error","")),flush=True)
(out/"CORRECTED-URL-REPORT.json").write_text(json.dumps({"status":"supplement-not-complete","verified":sum(r["status"]=="verified" for r in rows),"total":len(rows),"results":rows,"publicReleaseAllowed":False},indent=2))
print("CORRECTED REPORT",json.dumps(rows),flush=True)
