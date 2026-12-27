"""Offline Windows ARM64 build. Requires JDK 17, SDK platform 35, build tools 34 or newer, NDK r27c.

Engine choice:
  (nothing)    nx2android 0.5.0 + MikuXandroidevolved + the port's patches
  --old-kit    nx2android 0.5.0 + MikuXAndroid-Port-Kit + the port's patches
  --stock      nx2android 0.5.0 without any changes, for comparison
Other flags: --device-test, --native-only, --java-only
"""
from pathlib import Path
from native.present import patch as presentation_patch
from native.mali import patch as mali_patch
from native.scale import patch as scale_patch
from native.controls import patch as input_patch
import re
import xml.etree.ElementTree as ET
import os, stat, sys, shutil, secrets, zipfile, subprocess, hashlib, tempfile, json

root=Path(__file__).resolve().parent
os.chdir(root)
version=ET.parse('app/AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName','')
if not re.fullmatch(r'(?:test|[0-9]+)\.[0-9]+',version):
    raise ValueError('Expected test.N or a numbered release such as 0.1 or 1.0')
channel='test build' if version.startswith('test.') else 'early access' if version.startswith('0.') else 'release'
build=root/'build'
local=root/'local'
for f in (build,local): f.mkdir(exist_ok=True)
os.environ.update(TEMP=str(build),TMP=str(build),PYTHONDONTWRITEBYTECODE='1',PYTHONUTF8='1')
jdk=Path(os.environ['JAVA_HOME'])/'bin'
# SIGNALLES_BUILD_TOOLS and SIGNALLES_ANDROID_JAR name them directly when they are not in one SDK folder.
sdk=Path(os.environ.get('ANDROID_HOME','.'))
tool_dirs=[d for d in (sdk/'build-tools').glob('*') if d.name.split('.')[0].isdigit() and int(d.name.split('.')[0])>=34]
bt=Path(os.environ.get('SIGNALLES_BUILD_TOOLS') or max(tool_dirs,key=lambda d:[int(x) for x in re.findall(r'\d+',d.name)],default=sdk/'build-tools/34.0.0'))
jar=Path(os.environ.get('SIGNALLES_ANDROID_JAR') or sdk/'platforms/android-35/android.jar')
for f in (bt/'aapt2.exe',bt/'lib/d8.jar',jar):
    if not f.is_file(): raise FileNotFoundError(f'Android build tool not found: {f}')
engine='stock' if '--stock' in sys.argv else 'old-kit' if '--old-kit' in sys.argv else 'evolved'
if '--stock' in sys.argv and '--old-kit' in sys.argv: raise ValueError('Choose one engine')
ndk=Path(os.environ['ANDROID_NDK_HOME'])
host=local/'nx2android/nxnative'
dm=host/'dm'
def run(*cmd):
    subprocess.run([str(x) for x in cmd],check=True)
archive=root.parent/'nx2android-v0.5.0-windows-x64.zip'
with zipfile.ZipFile(archive) as z:
    for member in z.infolist():
        if member.is_dir() or not (member.filename.startswith('nx2android/nxnative/') or member.filename=='nx2android/VERSION'):
            continue
        dest=local/member.filename
        if not dest.exists(): z.extract(member,local)
        if dest.read_bytes()!=z.read(member):
            raise ValueError('Stock source differs from distribution: '+member.filename)
if (host.parent/'VERSION').read_text().strip()!='v0.5.0': raise ValueError('Expected nx2android 0.5.0')
print('Stock source verified against nx2android v0.5.0 archive')
concept=build/'concept'
art=root/'art' if (root/'art').is_dir() else root.parent/'Signalis concept'
icon=art/'icon.png' if (art/'icon.png').is_file() else root.parent/'resources/icon.png'
run(jdk/'java.exe','-Djava.awt.headless=true','tools/Concept.java',dm/'android/overlay_default.tsv')
def change(data,old,new):
    a,b=old.encode(),new.encode()
    if data.count(a)!=1: raise ValueError('Unexpected host code: '+old)
    return data.replace(a,b)
overlay=engine!='stock'
stock=host
# The port has its own launcher, menus and touch layout. The new kit restyles the same files, so those keep the Signalles look.
# Everything else of the new kit is used. The present file of both kits differs only in the menu's look.
KEEP_UI={'dm/android/gfx_vk_present.c':'old kit','dm/android/front_android.c':'stock',
         'dm/android/overlay_layout.h':'stock','dm/android/overlay_theme.c':'stock',
         'dm/android/overlay_skin.h':None,'dm/android/playtest_report.c':None}
EVOLVED_SHA='a7bd84700d51003464cf01ed5d45c700e5d2d3f02e0f660a64b53269b8039e01'
def evolved_tree():
    """Clean stock copy with MikuXandroidevolved applied by its own integrate.py."""
    base=root.parent/'MikuXandroidevolved.zip'
    sha=hashlib.sha256(base.read_bytes()).hexdigest()
    if sha!=EVOLVED_SHA: raise ValueError('Unexpected MikuXandroidevolved.zip')
    work=local/'evolved-kit'
    tree=work/'nxnative'
    done=work/'done.txt'
    if done.is_file() and done.read_text()==sha: return tree
    if work.is_dir(): shutil.rmtree(work)
    with zipfile.ZipFile(base) as z:
        for member in z.infolist():
            dest=(work/'kit'/member.filename).resolve()
            if not dest.is_relative_to((work/'kit').resolve()): raise ValueError('Invalid path in the kit')
        z.extractall(work/'kit')
    script,=(work/'kit').rglob('integrate.py')
    shutil.copytree(stock,tree)
    for f in tree.rglob('*'):
        if f.is_file(): f.chmod(f.stat().st_mode|stat.S_IWRITE)
    counts=[]
    for flags in ([],['--apply'],[]):
        text=subprocess.check_output([sys.executable,'-I',str(script),'nxnative',str(tree),*flags],text=True)
        counts.append(int(text.split()[0]))
    if counts!=[19,19,0]: raise ValueError(f'MikuXandroidevolved: expected 19, 19, 0 files, got {counts}')
    done.write_text(sha)
    return tree
def apply_port(name,data):
    """Signalles' own changes. Every one of them stops the build when the code it expects is missing."""
    data=mali_patch(name,scale_patch(name,data,change),change)
    data=input_patch(name,presentation_patch(name,data,change),change)
    if name=='dm/android/overlay_default.tsv':
        data=(concept/'layout.tsv').read_bytes()
    if name=='dm/android/overlay_layout.h':
        data=change(data,'OVM_DISPLAY, OVM_RESUME, OVM_TAB','OVM_DISPLAY, OVM_LAUNCHER, OVM_RESUME, OVM_TAB')
        data=change(data,'{OVM_FPS, OVM_SR, OVM_SHARP, OVM_DISPLAY, OVM_MODE, OVM_EXPORT, OVM_IMPORT, OVM_EXTERNAL_SIZE, -1}',
            '{OVM_LAUNCHER, OVM_FPS, OVM_DISPLAY, OVM_MODE, OVM_EXPORT, OVM_IMPORT, OVM_EXTERNAL_SIZE, -1, -1}')
        data=change(data,'#define OV_MIN_MM 10.0f','#define OV_MIN_MM 7.0f')
    if name=='dm/android/front_android.c':
        data=change(data,'static jmethodID g_audio_menu_method;', 'static jmethodID g_audio_menu_method, g_return_method;')
        data=change(data,'if (activity_class) g_audio_menu_method =',
            'if (activity_class) g_return_method = (*env)->GetMethodID(env, activity_class, "returnToLauncher", "()V");\n    if (activity_class) g_audio_menu_method =')
        data=change(data,'else if (item == OVM_AUDIO) { menu_java(',
            'else if (item == OVM_LAUNCHER) { menu_java(g_return_method, "return to launcher"); return; }\n    else if (item == OVM_AUDIO) { menu_java(')
        data=change(data,'static _Atomic int g_set_opacity = 60;', 'static _Atomic int g_set_opacity = 20;')
        data=change(data,'LOG("[overlay] window %dx%d, density',
            'if (h > 0 && ww > 0 && !ext) s = fminf(1.f, (float)ww / h / (OV_CTLS == OV_LAYOUTS[1] ? 2.06f : 1.56f));\n        LOG("[overlay] window %dx%d, density')
    if name=='dm/android/gfx_vk_present.c':
        data=change(data,'case OVM_RESUME: return TR("Resume"', 'case OVM_LAUNCHER: return "Return to launcher";\n    case OVM_RESUME: return TR("Resume"')
        data=change(data,'case OVM_AUDIO: return TR("Select"', 'case OVM_LAUNCHER: return "Exit";\n    case OVM_AUDIO: return TR("Select"')
    if name=='dm/android/perf_android.c':
        # Android 10 has no such call and would refuse to load the engine.
        data=change(data,'int r = ANativeWindow_setFrameRate(w, (float)fps, ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);',
            '''static int (*set)(ANativeWindow *, float, int8_t);
    if (!set) set = (int (*)(ANativeWindow *, float, int8_t))dlsym(RTLD_DEFAULT, "ANativeWindow_setFrameRate");
    if (!set) return;
    int r = set(w, (float)fps, 1 /* fixed source */);''')
    if name=='dm/android/gfx_vk_core.c':
        limit=b'#define ZCF_BYTES (384ull << 20)'
        if data.count(limit)!=1: raise ValueError('Unexpected buffer pool limit')
        data=data.replace(limit,b'''static uint64_t signalless_cache_bytes(void) {
    const char *value=getenv("SIGNALLESS_BUFFER_MB");
    int mb=value ? atoi(value) : 384;
    return (uint64_t)(mb>=64 && mb<=640 ? mb : 384) << 20;
}
#define ZCF_BYTES signalless_cache_bytes()''')
    if name=='dm/android/gfx_vk_exec_pipelines.inc':
        # The stock burst save can occur at pipeline 64, then the next
        # timer is 1800 frames away. Flush once on the final worker.
        line=b'if (__atomic_sub_fetch(&g_pw_left, 1, __ATOMIC_ACQ_REL) == 0)'
        end=b'g_pw_done, g_pw_had, g_pw_skip);'
        if data.count(line)!=1 or data.count(end)!=1: raise ValueError('Unexpected prewarm worker')
        data=data.replace(line,line+b' {').replace(end,end+
            b'\n            extern void vk_pipeline_cache_save(void);\n'
            b'            vk_pipeline_cache_save();\n        }')
    return data
if overlay:
    # Keep the stock build and the supplied distribution intact for comparison.
    kit=root.parent/'MikuXAndroid-Port-Kit.zip'
    patched=local/('evolved' if engine=='evolved' else 'miku')/'nxnative'
    source=evolved_tree() if engine=='evolved' else host
    prefix='MikuXAndroid-Port-Kit/'
    names=['dm/android/'+x for x in ('gfx_vk_core.c','gfx_vk_exec_passes.inc',
           'gfx_vk_exec_pipelines.inc','gfx_vk_present.c')]+['dm/gfx/nvn/hle_nvn.c']
    with zipfile.ZipFile(kit) as z:
        for name in names:
            if z.read(prefix+'reference/nxnative/'+name)!=(host/name).read_bytes():
                raise ValueError('MikuXAndroid base mismatch: '+name)
        wanted=set()
        for src in source.rglob('*'):
            if not src.is_file(): continue
            name=src.relative_to(source).as_posix()
            keep=KEEP_UI.get(name,'') if engine=='evolved' else ''
            if keep is None: continue
            wanted.add(name)
            dest=patched/name
            if keep=='stock': data=(host/name).read_bytes()
            elif keep=='old kit' or (engine=='old-kit' and name in names): data=z.read(prefix+'MikuXAndroid/nxnative/'+name)
            else: data=src.read_bytes()
            # Both kits store text with LF. Patches below are written for that.
            data=apply_port(name,data)
            if not dest.is_file() or dest.read_bytes()!=data:
                dest.parent.mkdir(parents=True,exist_ok=True)
                dest.write_bytes(data)
    # A file dropped from the source must not stay behind: the engine compiles every file in the folder.
    for old in [f for f in patched.rglob('*') if f.is_file() and '__pycache__' not in f.parts]:
        if old.relative_to(patched).as_posix() not in wanted: old.unlink()
    shutil.copyfile(host.parent/'VERSION',patched.parent/'VERSION')
    host=patched
    dm=host/'dm'
    if engine=='evolved':
        print('Engine: nx2android 0.5.0 + MikuXandroidevolved (19, 19, 0) + Signalles patches')
        for name,keep in KEEP_UI.items(): print('  kept for the Signalles look:',name,'->',keep or 'left out')
    else: print('Engine: nx2android 0.5.0 + five MikuXAndroid-Port-Kit files + Signalles patches')
os.environ['DM_GAMES_DIR']=str(root/'native/profiles')
outdir=build/{'evolved':'miku-evolved','old-kit':'miku11','stock':'stock'}[engine]
if '--java-only' not in sys.argv:
    run(sys.executable,dm/'android/build.py','--game','0100307018934000','--ndk',ndk,
        '--lib','--release','--api','29' if overlay else '31','--jobs','6','--out',outdir,'--adrenotools')
    run(sys.executable,'native/diagnostic.py',outdir,dm)
if '--native-only' in sys.argv: sys.exit(0)
so=outdir/'libdmhost.so'
test=outdir/'libdmtest.so'
java=jdk/'java.exe'
apksigner=[java,'-jar',bt/'lib/apksigner.jar']
identity=Path(os.environ.get('SIGNALLESS_SIGNING_DIR',local))
store=identity/'test-signing.p12'
pw=identity/'test-signing.password'
driver_dir=Path(os.environ.get('SIGNALLESS_DRIVERS',Path.home()/'Documents/MegaMixAndroid/drivers'))
drivers=[
    ('Turnip T31v2','turnip_mrpurple_T31v2-toasted.adpkg.zip','f49f0b19e69220e7bd799094cc44c60cdea7451330c9c0ed43fb802095bfd610'),
    ('Turnip 25.3 R4','Turnip_v25.3.0_R4_Gmem.zip','e9ae4135fa99101c9cc5ae04e5398282c1f1e6201b3d7d4c3a8ba78fadae7ef9'),
    ('Turnip 26.0 R8','Turnip_v26.0.0_R8_Gmem.zip','b60bffe2844a271cd293011de307fe06d28549bd5b93d03749b7c9f39af4114b'),
    ('MaliSX2 0.7.3',root.parent/'malisx2-0.7.3-f9d671ef62.zip','27ad8a34f0775dad70915b18e546a6a92c82167d1e2bf05060c1ca965675aea2')]
support=['libadrenotools.so','libhook_impl.so','libmain_hook.so','libfile_redirect_hook.so','libgsl_alloc_hook.so']
extra=set()
installer=local/'installer'
shader_tool=local/'shaderinstall/android/libshaderinstall.so'
if not shader_tool.is_file(): raise FileNotFoundError(f'{shader_tool} (see README, Building from source)')
if identity!=local and not store.is_file(): raise FileNotFoundError(store)
if not store.exists():
    pw.write_text(secrets.token_hex(24),encoding='ascii')
    run(jdk/'keytool.exe','-genkeypair','-keystore',store,'-storetype','PKCS12','-alias','signalless',
        '-keyalg','RSA','-keysize','3072','-validity','3650','-storepass:file',pw,'-dname','CN=Signalles Local Test')

with tempfile.TemporaryDirectory(dir=build) as temp:
    tmp=Path(temp)
    res=tmp/'res/drawable-nodpi'
    res.mkdir(parents=True)
    shutil.copyfile(icon,res/'icon.png')
    shutil.copyfile(art/'Bez nazwy.webp',res/'backgrounds.webp')
    for name in ['wordmark.png','bar.png']: shutil.copyfile(concept/name,res/name)
    apk=tmp/'base.apk'
    run(bt/'aapt2.exe','compile','--dir',tmp/'res','-o',tmp/'resources.zip')
    testing='--device-test' in sys.argv
    run(bt/'aapt2.exe','link',*(['--debug-mode'] if testing else []),'-I',jar,'--manifest','app/AndroidManifest.xml','--java',tmp,'-o',apk,tmp/'resources.zip')
    classes=tmp/'classes'
    classes.mkdir()
    info=tmp/'AppVersion.java'
    info.write_text('package xyz.signalis.meow; final class AppVersion {'
                    f'static final String NAME="{version}", CHANNEL="{channel}";'+'}',encoding='utf-8')
    run(jdk/'javac.exe','-encoding','UTF-8','--release','8','-classpath',jar,'-d',classes,
        *Path('app').glob('*.java'),tmp/'xyz/signalis/meow/R.java',info,
        *(dm/'android/java/org/nx2a'/f for f in ('GameActivity.java','GameKeyboard.java')))
    run(java,'-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--lib',jar,'--min-api','29',
        '--release','--output',tmp,*classes.rglob('*.class'))
    with zipfile.ZipFile(apk,'a',compression=zipfile.ZIP_DEFLATED) as z:
        z.write(tmp/'classes.dex','classes.dex')
        z.write(so,'lib/arm64-v8a/libdmhost.so',compress_type=zipfile.ZIP_STORED)
        z.write(test,'lib/arm64-v8a/libdmtest.so',compress_type=zipfile.ZIP_STORED)
        for name in ('theme.tsv','phone.png','tablet.png','layout.tsv'):
            z.write(concept/name,'assets/overlay/'+name)
        z.write(art/'Silver.ttf','assets/font/Silver.ttf')
        extra.update(('assets/font/Silver.ttf','res/drawable-nodpi-v4/wordmark.png','res/drawable-nodpi-v4/bar.png'))
        for name in ('asdasdasd.jpg','erap.mp3'):
            z.write(art/name,'assets/extra/'+name,compress_type=zipfile.ZIP_STORED)
            extra.add('assets/extra/'+name)
        # Portable render state only. The driver compiles the shaders on the phone.
        seed=root/'native/profiles/0100307018934000/vk_pipelines.seed.bin'
        run(sys.executable,'tools/pipeline_seed.py')
        z.write(seed,'assets/graphics/vk_pipelines.seed.bin')
        extra.add('assets/graphics/vk_pipelines.seed.bin')
        for name in support:
            path='lib/arm64-v8a/'+name
            z.write(outdir/name,path,compress_type=zipfile.ZIP_STORED)
            extra.add(path)
        index=[]
        for i,(label,name,sha) in enumerate(drivers):
            source=driver_dir/name
            if hashlib.sha256(source.read_bytes()).hexdigest()!=sha: raise ValueError('Driver mismatch: '+name)
            with zipfile.ZipFile(source) as driver:
                meta=json.loads(driver.read('meta.json'))
                assert driver.testzip() is None and meta['libraryName'] in driver.namelist()
            path=f'assets/drivers/{i}.zip'
            z.write(source,path,compress_type=zipfile.ZIP_STORED)
            extra.add(path)
            index.append(dict(name=label,sha=sha,api=meta['minApi'],mali=meta['libraryName']=='libvulkan_malisx2.so'))
        z.writestr('assets/drivers/index.json',json.dumps(index))
        extra.add('assets/drivers/index.json')
        z.write('app/drivers/online.tsv','assets/drivers/online.tsv')
        extra.add('assets/drivers/online.tsv')
        # Instructions for building the game data from the user's own NSPs on the phone. They hold no game code.
        recipes=['files.txt','modules.rcp','shaders.rcp']+[f'mods/{m}.{e}.tsv' for m in ('main','subsdk0','sdk') for e in ('fixups','gates','cuts')]
        for name in recipes:
            z.write(installer/name,'assets/installer/'+name)
            extra.add('assets/installer/'+name)
        tool=shader_tool.read_bytes()
        if tool[:5]!=bytes([127,69,76,70,2]) or int.from_bytes(tool[18:20],'little')!=183: raise ValueError('Shader tool is not ARM64')
        z.writestr('lib/arm64-v8a/libshaderinstall.so',tool)
        extra.add('lib/arm64-v8a/libshaderinstall.so')
        third=dm/'third_party'
        font=third/'fusion-pixel-font'
        z.write(next(font.glob('*.nxpf')),'assets/font/ui.bin')
        for path in [host/'LICENSE',dm/'android/shaders/sgsr1.LICENSE',third/'README.md',
                     third/'libadrenotools/LICENSE',third/'libadrenotools/lib/linkernsbypass/LICENSE',
                     *(third/part/'LICENSE' for part in ('libvpx','stb_vorbis','bcdec','zstd')),
                     third/'libvpx/PATENTS',third/'vulkan-headers/LICENSE.md',font/'OFL.txt',
                     *(font/'LICENSES').rglob('*.txt')]:
            z.write(path,'assets/notices/'+path.relative_to(host).as_posix())
    aligned=tmp/'aligned.apk'
    run(bt/'zipalign.exe','-p','-f','4',apk,aligned)
    suffix={'evolved':'','old-kit':'-old-kit','stock':'-stock'}[engine]+('-debug' if testing else '')
    out=build/f'Signalles-{version}{suffix}.apk'
    run(*apksigner,'sign','--ks',store,'--ks-pass','file:'+str(pw),'--v1-signing-enabled','false','--v4-signing-enabled','false','--out',out,aligned)
    run(*apksigner,'verify','--verbose',out)
    run(bt/'zipalign.exe','-c','-p','4',out)
    with zipfile.ZipFile(out) as z:
        assert z.testzip() is None
        lib=z.read('lib/arm64-v8a/libdmhost.so')
        diag=z.read('lib/arm64-v8a/libdmtest.so')
        assert lib==so.read_bytes() and diag==test.read_bytes()
        assert b'first Vulkan present accepted' not in lib and b'first Vulkan present accepted' in diag
        for data in (lib,diag):
            assert data[:5]==bytes([127,69,76,70,2]) and int.from_bytes(data[18:20],'little')==183
            assert b'ANativeActivity_onCreate' in data
            print('ARM64 verified',hashlib.sha256(data).hexdigest())
        assert (b'MIKUX_PRESENT_720' in lib)==overlay
        assert (b'SIGNALLESS_DIRECT' in lib)==overlay

        assert all(name in ['AndroidManifest.xml','classes.dex','resources.arsc','lib/arm64-v8a/libdmhost.so',
            'lib/arm64-v8a/libdmtest.so','assets/font/ui.bin','res/drawable-nodpi-v4/backgrounds.webp','res/drawable-nodpi-v4/icon.png']
            or name in ('META-INF/SIGNALLE.SF','META-INF/SIGNALLE.RSA','META-INF/MANIFEST.MF')
            or name in ('assets/overlay/theme.tsv','assets/overlay/phone.png',
                        'assets/overlay/tablet.png','assets/overlay/layout.tsv')
            or name in extra or name.startswith('assets/notices/') for name in z.namelist()),z.namelist()
    if engine=='evolved' and not testing:
        (build/'current-apk.txt').write_text(out.name+'\n',encoding='ascii')
    print(out,hashlib.sha256(out.read_bytes()).hexdigest())
