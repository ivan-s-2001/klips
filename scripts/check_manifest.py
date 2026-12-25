from pathlib import Path
import xml.etree.ElementTree as ET
root = ET.parse(Path(__file__).resolve().parents[1] / "app/src/main/AndroidManifest.xml").getroot()
a = "{http://schemas.android.com/apk/res/android}"
app = root.find("application")
activities={x.get(a+"name"):x for x in app.findall("activity")}
dispatch=activities[".ShareDispatchActivity"]
assert dispatch.get(a+"exported")=="true"
assert dispatch.get(a+"theme")=="@android:style/Theme.NoDisplay"
assert [x.get(a+"mimeType") for x in dispatch.findall("intent-filter/data")]==["text/plain"]
assert [x.get(a+"name") for x in dispatch.findall("intent-filter/action")]==["android.intent.action.SEND"]
for name in (".ShareActivity",".ShareResultActivity"):
    assert activities[name].get(a+"exported")=="false"
assert activities[".ShareActivity"].get(a+"theme")=="@style/Theme.Klips.QuickTransfer"
styles=ET.parse(Path(__file__).resolve().parents[1] / "app/src/main/res/values/styles.xml").getroot()
quick={i.get("name"):i.text for i in styles.find("style[@name='Theme.Klips.QuickTransfer']")}
assert quick["android:windowIsTranslucent"]=="true" and quick["android:windowIsFloating"]=="false"
assert quick["android:windowBackground"]=="@android:color/transparent"
assert activities[".ShareResultActivity"].get(a+"theme")=="@android:style/Theme.NoDisplay"
assert sum(1 for x in activities.values() if any(y.get(a+"name")=="android.intent.action.SEND" for y in x.findall("intent-filter/action")))==1
assert app.get(a+"usesCleartextTraffic")=="false"
assert all(x.get(a+"name") not in {"android.permission.READ_EXTERNAL_STORAGE","android.permission.WRITE_EXTERNAL_STORAGE","android.permission.MANAGE_EXTERNAL_STORAGE","android.permission.SYSTEM_ALERT_WINDOW"} for x in root.findall("uses-permission"))
print("One exported text/plain no-display share dispatcher; private ordinary translucent fallback and direct result Activity; no storage or overlay permission.")
