from pathlib import Path
import xml.etree.ElementTree as ET
root = ET.parse(Path(__file__).resolve().parents[1] / "app/src/main/AndroidManifest.xml").getroot()
a = "{http://schemas.android.com/apk/res/android}"
app = root.find("application")
share = next(x for x in app.findall("activity") if x.get(a+"name") == ".ShareActivity")
assert share.get(a+"exported") == "true"
types = [x.get(a+"mimeType") for x in share.findall("intent-filter/data")]
assert types == ["text/plain"], types
assert any(x.get(a+"name") == "android.intent.action.SEND" for x in share.findall("intent-filter/action"))
trampoline = next(x for x in app.findall("activity") if x.get(a+"name") == ".ShareResultActivity")
assert trampoline.get(a+"exported") == "false"
assert app.get(a+"usesCleartextTraffic") == "false"
assert all(x.get(a+"name") not in {"android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.MANAGE_EXTERNAL_STORAGE"} for x in root.findall("uses-permission"))
print("Share receiver accepts only text/plain; private trampoline; no broad storage permission.")
