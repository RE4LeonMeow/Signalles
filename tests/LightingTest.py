"""Verify that the optional setting is independent of scale and fits the Graphics tab."""
from pathlib import Path
import re
import zipfile

root=Path(__file__).resolve().parents[1]
app=root/'app'
options=(app/'GraphicsOptions.java').read_text(encoding="utf-8")
settings=(app/'SettingsScreen.java').read_text(encoding="utf-8")
assert 'getBoolean("compactLighting",false)' in options
assert 'Os.setenv("SIGNALLESS_LIGHT_BITS",compactLighting?"8":"16",true)' in options
assert '.putBoolean("compactLighting",value[10]==1)' in settings
assert 'value[10]=value[11]=0;' in settings and 'config.compactLighting?1:0' in settings
assert 'getInt("shadowIndex",0)' in options and 'SHADOWS={100,75,50}' in options
assert 'putInt("shadowIndex",value[11])' in settings
assert '10' not in re.search(r'if\((i==0.*)\)value\[8\]=GraphicsProfile.CUSTOM;',settings)[1]
rows=re.search(r'GROUPS=\{\{[^}]+\},\{([^}]+)',settings)[1].split(',')
assert rows==['8','2','3','7','10','11']
step=float(re.search(r'rowStep\(\)\{return tab==1\?([.\d]+)',settings)[1])
height=float(re.search(r'float hit=tab==1\?([.\d]+)',settings)[1])
top=float(re.search(r'rowY\(int row\)\{return \(tab==1\?([.\d]+)',settings)[1])
assert height<=step and top-height/2>=.198
assert top+(len(rows)-1)*step+height/2<.803-.025
version=re.search(r'versionName="([^"]+)"',(app/'AndroidManifest.xml').read_text())[1]
for suffix in ('','-debug'):
    with zipfile.ZipFile(root/'build'/('Signalles-'+version+suffix+'.apk')) as apk:
        java=apk.read('classes.dex')
        host=apk.read('lib/arm64-v8a/libdmhost.so')
        for field in (b'Lighting Precision',b'compactLighting',b'Lighting precision   ',b'SIGNALLESS_LIGHT_BITS'):
            assert field in java,field
        assert b'SIGNALLESS_LIGHT_BITS' in host and b'lighting target %ux%u RGBA8' in host
        assert b'Shadow Resolution' in java and b'SIGNALLESS_SHADOW_PERCENT' in java
        assert b'SIGNALLESS_SHADOW_PERCENT' in host and b'D16 shadow map' in host
        assert b'Signalles-playtest.txt' in java
print('Lighting defaults, preset independence, touch row spacing and both APKs checked')
