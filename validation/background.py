from xml.etree import ElementTree as ET
from pathlib import Path
src = Path(__file__).resolve().parents[1] / 'sixapp/src/main'
root = ET.parse(src / 'AndroidManifest.xml')
a = '{http://schemas.android.com/apk/res/android}'
service = root.find('application/service[@'+a+'name=".SplitService"]')
assert service is not None, 'Missing separation foreground service'
assert service.get(a+'exported') == 'false'
assert service.get(a+'foregroundServiceType') == 'dataSync'
permissions = {p.get(a+'name') for p in root.findall('uses-permission')}
for perm in ('FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_DATA_SYNC','WAKE_LOCK','POST_NOTIFICATIONS'):
    assert 'android.permission.'+perm in permissions
assert 'android.permission.INTERNET' in permissions
assert any(x.get(a+'usesCleartextTraffic') == 'false' for x in root.findall('application'))
app = root.find('application')
assert app is not None and app.get(a+'name') == '.SixApp'
print('HTTPS and local foreground-service manifest OK')
