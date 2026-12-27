"""List every Android call in an APK that is newer than its minSdkVersion.

Usage: ApiLevelTest.py app.apk minimum api-versions.xml dexdump.exe
Calls listed in GUARDED are behind a version check in the source. Anything else fails the test.
"""
import re,subprocess,sys,tempfile,zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

GUARDED={
    # Launcher.immersive, Launcher.surprise and Launcher.exits
    'android/view/Window.getInsetsController','android/view/Window.setDecorFitsSystemWindows',
    'android/view/WindowInsetsController.setSystemBarsBehavior','android/view/WindowInsetsController.hide',
    'android/view/WindowInsets$Type.systemBars','android/app/ActivityManager.getHistoricalProcessExitReasons',
    *('android/app/ApplicationExitInfo.'+x for x in ('getReason','getTimestamp','getProcessName','getStatus','getPss','getRss')),
    # GraphicsOptions
    'android/os/Build.SOC_MODEL',
}
apk,minimum,versions,dexdump=sys.argv[1:]
api={}
for c in ET.parse(versions).getroot().iter('class'):
    since=int(c.get('since','1').split('.')[0])
    api[c.get('name')]=(since,[p.get('name') for p in c if p.tag in ('extends','implements')],
        {m.get('name'):int(m.get('since',c.get('since','1')).split('.')[0]) for m in c if m.tag in ('method','field')})
def level(cls,member):
    """The level at which a member exists on a class or on one of its parents."""
    if cls in supers: return level(supers[cls],member)
    if cls not in api: return None
    since,parents,members=api[cls]
    found=[max(since,members[member])] if member in members else []
    return min(found+[x for x in (level(p,member) for p in parents) if x],default=None)
with tempfile.TemporaryDirectory() as tmp:
    dex=Path(tmp)/'classes.dex'
    dex.write_bytes(zipfile.ZipFile(apk).read('classes.dex'))
    text=subprocess.run([dexdump,'-d',str(dex)],check=True,capture_output=True).stdout.decode('utf-8','replace')
supers=dict(re.findall(r"Class descriptor  : 'L([^;]+);'.*?Superclass        : 'L([^;]+);'",text,re.S))
newer={};count=0
for cls,member,sig in set(re.findall(r'L([\w/$]+);\.([\w$<>]+):(\S+)',text)):
    count+=1
    at=level(cls,member+sig if sig.startswith('(') else member)
    if at and at>int(minimum): newer[f'{cls}.{member}']=at
assert count>500,count
for name,at in sorted(newer.items()): print(f'API {at}  {name}  {"guarded" if name in GUARDED else "NOT GUARDED"}')
bad=[n for n in newer if n not in GUARDED]
print(f'{count} calls checked against API {minimum}, {len(newer)} newer, {len(bad)} without a guard')
sys.exit(bool(bad))
