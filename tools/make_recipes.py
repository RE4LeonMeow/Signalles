"""Makes the recipes the launcher needs to install SIGNALIS from the player's own NSP files.

  shaders.rcp   where every shader is inside the game files, the translator's options, its binding list, a check sum of the result
  modules.rcp   what nx2android changes in main / subsdk0 / sdk, with a SHA-256 of the result
  files.txt     size and SHA-256 of every file of the one supported version (base v0 + update 1.4)
  mods/*.tsv    nx2android's address tables

No complete game file goes in: without the player's NSP files the recipes are of no use.
Idea and module format from latsoP Redux (4wu4).

  make_recipes.py --data <finished game data: RomFS, mods, profiles, shaders.dmsv> --exefs <ExeFS of 1.4> --out <folder> [modules|info|shaders]
"""
from pathlib import Path
from concurrent.futures import ProcessPoolExecutor
import argparse,gzip,hashlib,json,mmap,os,struct,sys

PROJECT=Path(__file__).resolve().parents[1]
TITLE='0100307018934000'
MODULES=('main','subsdk0','sdk')
TABLES=('fixups.tsv','gates.tsv','cuts.tsv')
STAGE={'vs':0,'ps':1,'gs':2,'hs':3,'ds':4,'cs':5}
CTL=bytes.fromhex('34127698')
COMMON=None

def tools(data,dm):
    os.environ.update(DM_GAME=TITLE,DM_TARGET='android',DM_ROOT=str(data),DM_GAMES_DIR=str(data/'profiles'),WORK=str(data))
    for p in (PROJECT/'tools/compat',dm/'games',dm/'gfx/tools',dm/'android/tools'):
        if str(p) not in sys.path: sys.path.append(str(p))

def sha_file(path):
    h=hashlib.sha256()
    with open(path,'rb') as f:
        while b:=f.read(1<<22): h.update(b)
    return h.hexdigest()

def image(path):
    """An NSO's segments at their addresses."""
    import lz4.block
    f=path.read_bytes(); flags=struct.unpack_from('<I',f,12)[0]; parts=[]
    for i in range(3):
        at,mem,size=struct.unpack_from('<III',f,0x10+16*i); stored=struct.unpack_from('<I',f,0x60+4*i)[0]
        parts.append((mem,lz4.block.decompress(f[at:at+stored],uncompressed_size=size) if flags>>i&1 else f[at:at+size]))
    out=bytearray(parts[-1][0]+len(parts[-1][1]))
    for mem,d in parts: out[mem:mem+len(d)]=d
    return bytes(out)

def module(args):
    data,exefs,name=args
    a,b=image(exefs/name),(data/f'mods/{name}.patched.bin').read_bytes()
    a=a[:len(b)]+bytes(max(0,len(b)-len(a))); runs=[]
    for p in range(0,len(b),256):
        if a[p:p+256]==b[p:p+256]: continue
        q,e=p,min(p+256,len(b))
        while q<e:
            if a[q]==b[q]: q+=1; continue
            s=last=q
            while q<e and q-last<9:
                if a[q]!=b[q]: last=q
                q+=1
            if runs and s-runs[-1][1]<9: runs[-1][1]=last+1
            else: runs.append([s,last+1])
    head=name.encode().ljust(16,b'\0')+hashlib.sha256(b).digest()+struct.pack('<II',len(b),len(runs))
    return name,len(runs),head+b''.join(struct.pack('<II',s,e-s)+b[s:e] for s,e in runs)

def modules(a):
    with ProcessPoolExecutor(3) as pool: parts=list(pool.map(module,[(a.data,a.exefs,m) for m in MODULES]))
    raw=b'LRM1'+struct.pack('<I',len(parts))+b''.join(p[2] for p in parts)
    (a.out/'modules.rcp').write_bytes(gzip.compress(raw,9,mtime=0))
    for name,runs,d in parts: print(f'{name}: {runs} changed places, {len(d)/1e6:.2f} MB',flush=True)

def info(a):
    rom=sorted((f for f in (a.data/'RomFS').rglob('*') if f.is_file()),key=lambda f:f.relative_to(a.data).as_posix())
    rows=[f'exefs {(a.exefs/m).stat().st_size} {sha_file(a.exefs/m)} {m}' for m in MODULES]
    rows+=[f'romfs {f.stat().st_size} {sha_file(f)} {f.relative_to(a.data/"RomFS").as_posix()}' for f in rom]
    if len(rom)!=126: raise SystemExit(f'expected 126 game files, found {len(rom)}')
    (a.out/'files.txt').write_text('\n'.join(rows)+'\n',encoding='utf-8',newline='\n')
    (a.out/'mods').mkdir(exist_ok=True)
    for m in MODULES:
        for t in TABLES: (a.out/f'mods/{m}.{t}').write_bytes((a.data/f'mods/{m}.{t}').read_bytes())
    print(f'files.txt: {len(rows)} files',flush=True)

def init(data,dm,common):
    global COMMON
    tools(data,dm); COMMON=common

def scan(args):
    """One Unity file -> [(key, stage, source, position of the control section, its length, position of the code, its length, extra)]; source = (offset, stored, raw, kind)."""
    path,want=args
    import unityfs,shader_split,lz4.block
    f=open(path,'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ)
    trees={k:unityfs.known_tree(*k) for k in unityfs.KNOWN_TREES}; out={}; cursor=0
    def place(blob):
        nonlocal cursor
        head=bytes(blob[:4096]); at=cursor
        for start in (cursor,0):
            at=d.find(head,start)
            while at>=0 and d[at:at+len(blob)]!=blob: at=d.find(head,at+1)
            if at>=0: break
        if at<0: raise ValueError('object data not found in its file')
        cursor=at; return at
    def program(code,base,src):
        h=struct.unpack_from('<24i',code,0)
        for i,st in enumerate(shader_split.NV_STAGES):
            off,nctl,ncode=h[6+i],h[12+i],h[18+i]
            if off==-1: continue
            c=0x60+off; ctl,cd=code[c:c+nctl],code[c+nctl:c+nctl+ncode]; key=shader_split.skey(ctl,cd)
            if key in want and key not in out: out[key]=(st,src,base+c,nctl,base+c+nctl,ncode,extra(st,ctl))
    for cid,_,o in unityfs.serialized_objects(d,COMMON,{unityfs.CLASS_SHADER,unityfs.CLASS_COMPUTE_SHADER},trees):
        if cid==unityfs.CLASS_SHADER:
            blob=o['compressedBlob']
            if not blob: continue
            start=place(blob)
            for offs,clen,dlen in zip(o['offsets'],o['compressedLengths'],o['decompressedLengths']):
                if not offs: continue
                segs=[lz4.block.decompress(blob[x:x+c],uncompressed_size=u) for x,c,u in zip(offs,clen,dlen)]
                for k in range(struct.unpack_from('<I',segs[0],0)[0]):
                    off,ln,seg=struct.unpack_from('<III',segs[0],4+12*k); sub=segs[seg][off:off+ln]
                    code,end=unityfs.subprogram(sub)[4:6]
                    program(code,off+end-(len(code)+3&~3),(start+offs[seg],clen[seg],dlen[seg],2))
        else:
            for v in o['variants']:
                for kernel in v['kernels']:
                    for u in kernel['uniqueVariants'] if 'uniqueVariants' in kernel else [p['second'] for p in kernel['variantMap']] if 'variantMap' in kernel else [kernel]:
                        if u['code']: code=bytes(u['code']); program(code,0,(place(code),len(code),len(code),0))
    return path,out

def extra(st,ctl):
    """What the translator's options take from the control section (shader_vk.py job_for)."""
    if st=='cs':
        x,y,z,shared=struct.unpack_from('<4I',ctl,0x748); return dict(local=[x,y,z],shared=(shared+15)//16*16)
    if st=='ps' and len(ctl)>=0x71c and struct.unpack_from('<I',ctl,0x718)[0]&1: return dict(early_z=True)
    return {}

def shaders(a):
    tools(a.data,a.dm)
    import unityfs,shader_split
    exe=image(a.exefs/'main'); wanted={}; labels=set()
    for line in (a.data/f'profiles/{TITLE}/shader_map.tsv').read_text(encoding='utf-8').splitlines():
        c=line.split('\t')
        if len(c)>4 and c[0].endswith('.bin'): wanted[c[3]]=c[0][:2]; labels.add(c[4].split('#')[0])
    facts={}
    for line in (a.data/f'profiles/{TITLE}/shader_facts.tsv').read_text(encoding='utf-8').splitlines():
        if line and line[0]!='#': k,v=line.split('\t'); facts[k]=json.loads(v)
    files=sorted((x for x in labels if x!='main'),key=lambda x:-(a.data/'RomFS'/x.lstrip('/')).stat().st_size)
    print(f'{len(wanted)} shaders in {len(files)} Unity files and main',flush=True)
    spot={}; names=['mods/main.patched.bin']
    patched=(a.data/'mods/main.patched.bin').read_bytes()
    for _,st,ctl,code in shader_split.glslc_shaders(exe,'main',need=False):   # the player's own 11, read back from the finished module
        key=shader_split.skey(ctl,code); at=patched.find(ctl+code)
        if key in wanted and key not in spot:
            if at<0: raise SystemExit(f'{key}: changed inside main')
            n=len(ctl)+len(code); spot[key]=(st,(0,at,n,n,0),0,len(ctl),len(ctl),len(code),extra(st,ctl))
    with ProcessPoolExecutor(a.jobs,initializer=init,initargs=(a.data,a.dm,unityfs.common_strings(exe))) as pool:
        for path,found in pool.map(scan,[(str(a.data/'RomFS'/x.lstrip('/')),frozenset(wanted)) for x in files]):
            names.append(Path(path).relative_to(a.data).as_posix()); n=0
            for key,(st,src,*rest) in found.items():
                if key not in spot: spot[key]=(st,(len(names)-1,*src),*rest); n+=1
            print(f'  {names[-1]}: {n}',flush=True)
    if set(spot)!=set(wanted): raise SystemExit(f'{len(set(wanted)-set(spot))} shaders were not found in the game files')
    base=dict(tex={},img={},attr={},fout={},reduced=True,sb_align=256,subgroup=128,gather_bias=8,gs_passthrough=False,draw_parameters=True,viewport_mask=False,render_scale=False)
    variant={0:'_t0',1:'_t1',2:'_t2',4:'_t4'}; G=0x9E3779B97F4A7C15; jobs={}
    mask=json.loads((a.data/'recipe-mask.json').read_text()) if (a.data/'recipe-mask.json').is_file() else a.mask
    for k,(st,*_,more) in spot.items():
        j=dict(base,stage=st,**more)
        if st=='vs': j['constant_buffer_address']=True
        if k in facts: j.update(facts[k])
        jobs[int(k,16)]=(k,j if st!='gs' else dict(j,gs_passthrough_mask=mask))
        if st=='gs':
            for t in variant: jobs[int(k,16)^((t+1)*G&(1<<64)-1)]=(k,dict(j,gs_input=t,gs_passthrough_mask=mask))
    opts,heads,srcs,items={},{},{},[]
    with open(a.data/'shaders.dmsv','rb') as f:
        d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); _,version,n=struct.unpack_from('<4sII',d)
        if version!=1 or n!=len(jobs): raise SystemExit(f'bundle version {version} with {n} shaders, expected {len(jobs)}')
        for i in range(n):
            key,stage,so,sl,ro,rl,_=struct.unpack_from('<QIIIIII',d,12+32*i); k,j=jobs.pop(key); st,src,cp,cn,kp,kn,_=spot[k]
            if STAGE[st]!=stage: raise SystemExit(f'{k}: stage')
            head=20+20*struct.unpack_from('<I',d,ro)[0]; js=json.dumps(j,separators=(',',':'),sort_keys=True).encode()
            items.append(struct.pack('<QBIIIIIHIII16s',key,stage,srcs.setdefault(src,len(srcs)),cp,cn,kp,kn,opts.setdefault(js,len(opts)),heads.setdefault(d[ro:ro+head],len(heads)),sl,rl-head,hashlib.sha256(d[so:so+sl]).digest()[:16]))
    blob=lambda x:struct.pack('<I',len(x))+x
    raw=b'SGR1'+struct.pack('<5I',len(names),len(srcs),len(opts),len(heads),len(items))
    raw+=b''.join(blob(x.encode()) for x in names)+b''.join(struct.pack('<IQIII',*s) for s in srcs)+b''.join(map(blob,opts))+b''.join(map(blob,heads))+b''.join(items)
    (a.out/'shaders.rcp').write_bytes(gzip.compress(raw,9,mtime=0))
    print(f'{len(items)} shaders, {len(srcs)} sources (largest {max(s[3] for s in srcs)/1e6:.1f} MB), {len(opts)} option sets, {len(heads)} binding lists; shaders.rcp {(a.out/"shaders.rcp").stat().st_size/1e6:.2f} MB',flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(); p.add_argument('what',nargs='?',default='all',choices=['all','modules','info','shaders'])
    p.add_argument('--data',type=Path,default=PROJECT/'local/signalis'); p.add_argument('--exefs',type=Path); p.add_argument('--out',type=Path,default=PROJECT/'local/installer')
    p.add_argument('--dm',type=Path,default=PROJECT/'local/nx2android/nxnative/dm'); p.add_argument('--jobs',type=int,default=2)
    p.add_argument('--mask',type=lambda x:int(x,0),default=0xfff,help='the fragment input mask in vk.log')
    a=p.parse_args(); a.data=a.data.resolve(); a.dm=a.dm.resolve(); a.exefs=(a.exefs or a.data/'ExeFS').resolve(); a.out.mkdir(parents=True,exist_ok=True)
    tools(a.data,a.dm)
    for name,run in (('modules',modules),('info',info),('shaders',shaders)):
        if a.what in ('all',name): run(a)
