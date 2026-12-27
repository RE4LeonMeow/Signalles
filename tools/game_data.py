"""Build the separate, private data ZIP from the user's own Unity 1.4 NSPs or extracted files."""
from pathlib import Path
import os,sys,struct,zipfile,subprocess,hashlib,shutil,json,argparse
from concurrent.futures import ThreadPoolExecutor

PROJECT=Path(__file__).resolve().parents[1]
TITLE="0100307018934000"
BUILD={"main":"c32a27e10515b7b8c25465b4eacf1b45","subsdk0":"c781dd63daf0ddcdb9975da50a198f93","sdk":"2aef2cffb104ee7c9e212fd2f4c731e9"}
WORK=PROJECT/"local/signalis"
DM=PROJECT/"local/nx2android/nxnative/dm"
PROFILE=PROJECT/"native/profiles"/TITLE
TEMP_PROFILE=WORK/"profiles"/TITLE
MODS=WORK/"mods"
ROM=WORK/"RomFS"
EXE=WORK/"ExeFS"
OUT=PROJECT/"build/Signalles-1.4.zip"
PY=sys.executable

def check(ok,why):
    if not ok: raise RuntimeError(why)

def run(*args,log=None):
    if not log:
        subprocess.run(args,check=True)
        return
    with (WORK/log).open('wb') as stream:
        subprocess.run(args,stdout=stream,stderr=subprocess.STDOUT,check=True)

def setup():
    os.environ.update(DM_GAME=TITLE,DM_TARGET="android",DM_ROOT=str(WORK),
        DM_GAMES_DIR=str(TEMP_PROFILE.parent),WORK=str(WORK),PYTHONUTF8='1',PYTHONDONTWRITEBYTECODE='1',
        PYTHONUNBUFFERED="1",J="3",DOTNET_CLI_HOME=str(WORK/'dotnet'),
        DOTNET_CLI_TELEMETRY_OPTOUT='1',DOTNET_NOLOGO='1')
    for folder in (MODS,ROM,EXE,TEMP_PROFILE,OUT.parent,WORK/'shaderpkg'): folder.mkdir(exist_ok=True,parents=True)
    env=[str(WORK/'deps'),os.environ.get('PYTHONPATH',''),str(PROJECT/'tools/compat')]
    os.environ['PYTHONPATH']=os.pathsep.join(s for s in env if s)
    sys.path.extend([str(DM/'games'),*env])

def prepare_capstone():
    if (WORK/'deps/capstone/lib/capstone.dll').is_file(): return
    prefix='nx2android/_internal/capstone/'
    with zipfile.ZipFile(PROJECT.parent/'nx2android-v0.5.0-windows-x64.zip') as archive:
        for item in archive.infolist():
            if not item.filename.startswith(prefix) or item.is_dir(): continue
            dest=WORK/'deps/capstone'/item.filename[len(prefix):]
            check(dest.resolve().is_relative_to((WORK/'deps/capstone').resolve()),'Invalid dependency path')
            dest.parent.mkdir(parents=True,exist_ok=True)
            dest.write_bytes(archive.read(item))

def extract(base,update,keys):
    # LibHac checks the hashes. The key file is only passed on by name, never read or printed here.
    for file in (base,update,keys): check(file.is_file(),f'Not found: {file}')
    dll=PROJECT/'local/nx_extract/nx_extract.dll'
    check(dll.is_file(),'Build nx_extract first (see README)')
    out=WORK/'nsp'
    run(os.environ.get('DOTNET','dotnet'),dll,keys.resolve(),base.resolve(),update.resolve(),out)
    # One folder with the modules and Data side by side, as stage() expects. Links save 2.3 GB.
    joined=WORK/'nsp-input'
    shutil.rmtree(joined,ignore_errors=True)
    for part in (out/'ExeFS',out/'RomFS'):
        for file in part.rglob('*'):
            if not file.is_file(): continue
            dest=joined/file.relative_to(part)
            dest.parent.mkdir(parents=True,exist_ok=True)
            os.link(file,dest)
    return joined

def stage(src):
    src=src.resolve()
    data=src/'Data'
    for name,bid in BUILD.items():
        with (src/name).open('rb') as f: hdr=f.read(96)
        check(hdr[:4]==b'NSO0' and hdr[64:80].hex()==bid,'Unexpected SIGNALIS module '+name)
    npdm=(src/'main.npdm').read_bytes()
    check(struct.unpack_from('<Q',npdm,npdm.index(b'ACI0')+16)[0]==int(TITLE,16),'Wrong program ID')
    check(b'SIGNALIS' in (data/'globalgamemanagers').read_bytes(),'Wrong Unity player')
    for name in (*BUILD,'rtld','main.npdm'): shutil.copyfile(src/name,EXE/name)
    source={f.relative_to(data):f for f in data.rglob('*') if f.is_file()}
    check(len(source)==126 and sum(f.stat().st_size for f in source.values())==2274649545,
          'Unexpected Data inventory for the supplied 1.4 build')
    for rel,file in source.items():
        check(file.resolve().is_relative_to(data),'Unexpected external data')
        dest=ROM/'Data'/rel
        dest.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(file,dest)
    check(set(source)=={p.relative_to(ROM/'Data') for p in (ROM/'Data').rglob('*') if p.is_file()},'Stale files in staging')
    for name in ('game.tsv','android.tsv'): shutil.copyfile(PROFILE/name,TEMP_PROFILE/name)
    run(PY,DM/'games/profile_guess.py',EXE,ROM,log='survey.log')

def modules():
    prepare_capstone()
    def rewrite(name):
        run(PY,DM/'tools/patch_nso.py',EXE/name,MODS,name,log=name+'.log')
    with ThreadPoolExecutor(2) as pool: list(pool.map(rewrite,BUILD))

def split():
    run(PY,DM/'gfx/tools/shader_split.py',ROM,EXE/'main',WORK/'shaderpkg',
        *(TEMP_PROFILE/f'shader_{s}.tsv' for s in ('map','facts','pairs')),log='split.log')

def translate():
    dotnet=os.environ.get('DOTNET','dotnet')
    dll=WORK/'translator/dmsh_xlate.dll'
    src=DM/'gfx/tools/dmsh_xlate'
    if not dll.is_file():
        for folder in ('gfx/tools/dmsh_xlate','third_party/ryujinx'):
            shutil.copytree(DM/folder,WORK/'xsrc'/folder,dirs_exist_ok=True)
        flags=['--configfile',WORK/'offline.config'] if (WORK/'offline.config').exists() else []
        run(dotnet,'build',WORK/'xsrc/gfx/tools/dmsh_xlate/dmsh_xlate.csproj',
            '-c','Release','-o',dll.parent,*flags,'-p:NuGetAudit=false')
    sha=hashlib.sha256((src/'Program.cs').read_bytes()+(src/'dmsh_xlate.csproj').read_bytes()).hexdigest()[:16]
    check(subprocess.check_output([dotnet,dll,'--source-sha'],text=True).strip()==sha,'Translator mismatch')
    run(PY,DM/'android/tools/shader_vk.py',WORK/'shaderpkg',WORK/'shaders.dmsv','--xlate',dll,'--dotnet',dotnet,
        '--jobs','3','--zstd','0','--report',WORK/'shaders.json',log='vk.log')

def validate_modules():
    import profile_guess
    import nso_syms
    available=nso_syms.host_hooks(str(DM/'host'))
    required=set()
    for name,bid in BUILD.items():
        hdr=(MODS/f'{name}.fixups.tsv').read_text()
        check('# TARGET\tandroid' in hdr and '# BUILD_ID\t'+bid in hdr,'Wrong target or build for '+name)
        check((MODS/f'{name}.patched.bin').stat().st_size>4096,'Module is truncated')
        syms=nso_syms.dynsyms((MODS/f'{name}.patched.bin').read_bytes())
        exports={s for s,defined,bind in syms if defined and bind in (1,2)}
        if name=='main': check('nnMain' in exports,'Missing game entry point')
        available.update(exports)
        required.update(s for s,defined,bind in syms if not defined and bind!=2)
    check(not required-available,'Missing required symbols: '+str(sorted(required-available)[:12]))
    used=profile_guess.mem_used(MODS,list(BUILD)) or 0x4000000
    print('Required mem_used',hex(used))
    table=dict(line.split('\t',1) for line in (PROFILE/'game.tsv').read_text().splitlines() if '\t' in line)
    check(table['modules'].split()==list(BUILD) and int(table.get('mem_used','0x4000000'),0)>=used,'Rebuild profile with required module memory')

def shader_count():
    path=WORK/'shaders.dmsv'
    report=json.loads((WORK/'shaders.json').read_text())
    size=path.stat().st_size
    with path.open('rb') as f:
        magic,version,n=struct.unpack('<4sII',f.read(12))
        check(magic==b'DMSV' and version in (1,2) and n>0,'Invalid DMSV header')
        end=12+32*n
        prev=-1
        for key,stage,off,len1,ref,len2,unpacked in struct.iter_unpack('<QIIIIII',f.read(n*32)):
            check(key>prev and stage<=5 and off>=end and len1>0 and off+len1<=size and ref>=end and len2>0 and ref+len2<=size,
                  'Invalid DMSV range or key')
            prev=key
    print('DMSV entries',n,'expected',len(report['expected']),'omissions',len(report['failed']))
    check(n+len(report['failed'])==len(report['expected']),'Incomplete shader bundle')
    return n

def pack():
    validate_modules()
    count=shader_count()
    files=[(f,'RomFS/'+f.relative_to(ROM).as_posix()) for f in sorted(ROM.rglob('*')) if f.is_file()]
    check(len(files)==126 and sum(p.stat().st_size for p,_ in files)==2274649545,'Unexpected RomFS inventory')
    for mod in BUILD:
        for ext in ('patched.bin','fixups.tsv','gates.tsv','cuts.tsv'):
            f=MODS/f'{mod}.{ext}'
            files.append((f,'mods/'+f.name))
    files.append((WORK/'shaders.dmsv','shaders.dmsv'))
    manifest=dict(title_id=TITLE,name='SIGNALIS',package='xyz.signalis.meow',version='v262144',display='1.4',
        modules=BUILD,shaders=count,installed_bytes=sum(f.stat().st_size for f,_ in files))
    temp=OUT.with_suffix('.partial')
    with zipfile.ZipFile(temp,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=1,allowZip64=True) as z:
        z.writestr('nx2a-data.json',json.dumps(manifest))
        for file,name in files: z.write(file,name)
    with zipfile.ZipFile(temp) as z:
        check(len(z.namelist())==1+len(files) and z.testzip() is None,'ZIP validation failed')
    temp.replace(OUT)
    print(OUT,OUT.stat().st_size,'bytes',manifest['installed_bytes'],'bytes to install')

if __name__=='__main__':
    ap=argparse.ArgumentParser()
    ap.add_argument('stage',choices=['all','stage','modules','split','translate','check','pack'])
    ap.add_argument('--input',type=Path,default=PROJECT.parent/'extracted Singalis')
    for name in ('base','update','keys'): ap.add_argument('--'+name,type=Path,help='your own '+dict(base='base game NSP',update='1.4 update NSP',keys='prod.keys')[name])
    args=ap.parse_args()
    nsp=(args.base,args.update,args.keys)
    check(all(nsp) or not any(nsp),'--base, --update and --keys belong together')
    setup()
    if args.stage in ('all','stage'): stage(extract(*nsp) if all(nsp) else args.input)
    if args.stage in ('all','modules'): modules()
    if args.stage in ('all','split'): split()
    if args.stage in ('all','translate'): translate()
    if args.stage=='check': validate_modules()
    if args.stage in ('all','pack'): pack()
