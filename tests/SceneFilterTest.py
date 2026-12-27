"""Run the native filter transform against local scene modules and validate the SPIR-V."""
from pathlib import Path
import ctypes
import os
import struct
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
ndk=Path(os.environ['ANDROID_NDK_HOME'])
tools=ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin'
val=ndk/'shader-tools/windows-x86_64/spirv-val.exe'


def instructions(words):
    i=5
    while i<len(words):
        n=words[i]>>16
        assert n and i+n<=len(words)
        yield words[i]&65535,words[i:i+n]
        i+=n

def stripped(w):
    result=list(w[:5])
    for op,x in instructions(w):
        if op==17 and x[1] in (5378,5363,5372):continue
        if op==10 and struct.pack('<%dI'%(len(x)-1),*x[1:]).startswith(b'SPV_EXT_fragment_shader_interlock'):continue
        result.extend(x)
    return tuple(result)


import re
keys={int(k,16) for k in re.findall(r'case 0x([a-f0-9]+)ull:',(root/'native/scene_filter.c').read_text())}
expected=len(keys)
counts=[0,0,0,0]
def test(fn,td,key,w,c1,binding):
    source=struct.pack('<%dI'%len(w),*w)
    out=ctypes.create_string_buffer(16*len(w))
    assert not fn(0,source,len(w),c1,binding,out)
    assert not fn(key,source,30,c1,binding,out)
    assert not fn(key,source,len(w),None,binding,out)
    assert not fn(key,source,len(w),c1,65535,out)
    n=fn(key,source,len(w),c1,binding,out)
    if key==0x726f3c04f5f55be5:  # no eligible colour arithmetic or C1 pairs
        assert not n
        return
    assert n,key
    assert n<3*len(w)
    result=struct.unpack_from('<%dI'%n,out)
    before=list(instructions(w))
    after=list(instructions(result))
    def samples(module):
        return [v for op,v in module if 87<=op<=100]
    assert samples(before)==samples(after)
    values={a[2]:a[3] for op,a in before if op==43}
    folded={a[2]:a[3] for op,a in after if op==43}
    buf,=[x[1] for op,x in before if op==71 and x[2:]==(33,binding)]
    count=0
    for i,(op,a) in enumerate(before):
        if op==65 and len(a)==7 and a[3]==buf:
            load=before[i+1][1]
            if load[0]!=(4<<16|61) or load[1]!=4 or load[3]!=a[2]:continue
            idx=16*values[a[5]]+4*values[a[6]]
            assert folded[load[2]]==struct.unpack_from('<I',c1,idx)[0]
            count+=1
    assert len(folded)==len(values)+count
    calls={0xa2807daac5eccc1e:13,0x67b46ef571ebaa77:10}.get(key,0)
    assert sum(op==12 and a[4]==58 for op,a in after)==calls
    assert sum(op==57 for op,a in before)-sum(op==57 for op,a in after)==calls
    relaxed={a[1] for op,a in after if op==71 and a[2]==0}
    assert not any(set(x[3:]) & relaxed for x in samples(after))
    assert not any(op in (124,136,156,180,184,186,190) and set(x[3:])&relaxed for op,x in after)
    tmp=td/'scene.spv'
    tmp.write_bytes(out.raw[:4*n])
    subprocess.run([val,'--target-env','vulkan1.1',tmp],check=True)
    for i,x in enumerate((1,count,calls,len(relaxed))):counts[i]+=x

with tempfile.TemporaryDirectory(dir=root/'build') as name:
    td=Path(name)
    obj=td/'filter.obj'
    dll=td/'filter.dll'
    subprocess.run([tools/'clang.exe','--target=x86_64-pc-windows-msvc','-O2','-Wall','-ffreestanding',
        '-fno-stack-protector','-c',root/'native/scene_filter.c','-o',obj],check=True)
    subprocess.run([tools/'ld.lld.exe','-flavor','link','/dll','/noentry','/nodefaultlib',
        '/export:sg_scene_filter','/out:'+str(dll),obj],check=True)
    lib=ctypes.CDLL(str(dll))
    fn=lib.sg_scene_filter
    fn.argtypes=[ctypes.c_uint64,ctypes.c_void_p,ctypes.c_uint,ctypes.c_void_p,ctypes.c_uint,ctypes.c_void_p]
    try:
        with (root/'local/signalis/shaders.dmsv').open('rb') as f:
            magic,version,n=struct.unpack('<4sII',f.read(12))
            assert magic==b'DMSV' and version==1
            table=f.read(32*n)
            for key,stage,off,size,r,rl,z in struct.iter_unpack('<Q6I',table):
                if key not in keys or stage!=1:continue
                keys.remove(key)
                f.seek(r)
                data=f.read(rl)
                nb,cl=struct.unpack_from('<II',data)
                c1=data[20+nb*20:20+nb*20+cl]
                f.seek(off)
                words=struct.unpack('<%dI'%(size//4),f.read(size))
                binding,=[struct.unpack_from('<H',data,24+20*i)[0] for i in range(nb) if data[20+20*i]==2]
                for code in (words,stripped(words)):test(fn,td,key,code,c1,binding)
            assert not keys
    finally:
        import _ctypes
        _ctypes.FreeLibrary(lib._handle)

print("Validated variants, constants, half packs and relaxed results",counts)
assert counts[0]==(expected-1)*2 and counts[2]==46
