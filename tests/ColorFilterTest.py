"""Run the native filter transform against both local 1.4 shader modules and validate the SPIR-V."""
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
keys={0xd1eb2f38093c0dbf,0x15d21f52ca8826ff}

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


def response(words,channel):
    # Apply each independent RGB impulse to both SPIR-V programs. After
    # their C1 loads are folded the filter body is a linear map.
    d={}
    at=0
    outputs={}
    def pairs(fn,x,y):
        if isinstance(x,list):return [fn(a,b) for a,b in zip(x,y)]
        return fn(x,y)
    def mul(x,y):return pairs(lambda a,b:a*b,x,y)
    def add(x,y):return pairs(lambda a,b:a+b,x,y)
    for op,x in instructions(words):
        if op==43:d[x[2]]=struct.unpack('<f',struct.pack('<I',x[3]))[0] if x[1]==4 else x[3]
        elif op==44 and all(i in d for i in x[3:]):d[x[2]]=[d[i] for i in x[3:]]
        elif op==87:
            d[x[2]]=[float(at+i==channel) for i in range(3)]
            at+=3
        elif op==79:d[x[2]]=d[x[3]]
        elif op==81 and x[3] in d:d[x[2]]=d[x[3]][x[4]]
        elif op==61 and x[3] in d:d[x[2]]=d[x[3]]
        elif op==62 and x[2] in d:d[x[1]]=d[x[2]]
        elif op==65 and x[3]==32:d[x[2]]=d[x[4]]
        elif op==127 and x[3] in d:d[x[2]]=-d[x[3]]
        elif op in (129,133) and x[3] in d and x[4] in d:
            d[x[2]]=(add if op==129 else mul)(d[x[3]],d[x[4]])
        elif op==12 and x[4]==50 and all(i in d for i in x[5:]):
            d[x[2]]=add(mul(d[x[5]],d[x[6]]),d[x[7]])
        elif op==148:d[x[2]]=sum(mul(d[x[3]],d[x[4]]))
        if op==62 and at==66 and x[1] in outputs:d[('out',outputs[x[1]])]=d[x[2]]
        if op==65 and x[3]==32:outputs[x[2]]=d[x[4]]
    assert at==66
    return tuple(d['out',i] for i in range(4))

def check_fir(original,c1,tmp):
    size=len(original)
    out=ctypes.create_string_buffer(4*(size+1600))
    n=fir(struct.pack('<%dI'%size,*original),size,c1,out)
    assert 0<n<size
    result=struct.unpack_from('<%dI'%n,out)
    tmp.write_bytes(out.raw[:4*n])
    subprocess.run([val,'--target-env','vulkan1.1',tmp],check=True)
    assert [x for a,x in instructions(original) if a==87]==[x for a,x in instructions(result) if a==87]
    for i in range(67):
        old=response(original,i)
        new=response(result,i)
        assert all(abs(a-b)<1e-10 for a,b in zip(old,new)),(i,old,new)
    print('All RGB impulses and black matched',size,'->',n)

def test(fn,td,key,w,c1):
    assert len(c1)==256
    source=struct.pack('<%dI'%len(w),*w)
    out=ctypes.create_string_buffer(4*(len(w)+1200))
    n=fn(source,len(w),c1,out)
    assert n==len(w)+341*3-201*7,(len(w),n)
    assert not fn(source,30,c1,out)
    result=struct.unpack_from('<%dI'%n,out)
    assert [a for op,a in instructions(w) if op==87]==[a for op,a in instructions(result) if op==87]
    assert sum(op==71 and a[2]==0 for op,a in instructions(result))==341
    values={a[2]:a[3] for op,a in instructions(w) if op==43}
    folded={a[2]:a[3] for op,a in instructions(result) if op==43}
    sequence=list(instructions(w))
    count=0
    last=max(i for i,(op,a) in enumerate(sequence) if op==87)
    for i,(op,a) in enumerate(sequence):
        if i<=last:continue
        if op==65 and len(a)==7 and a[3]==21:
            idx=16*values[a[5]]+4*values[a[6]]
            load=sequence[i+1][1]
            assert folded[load[2]]==struct.unpack_from('<I',c1,idx)[0]
            count+=1
    assert count==201
    tmp=td/'filter.spv'
    tmp.write_bytes(out.raw[:4*n])
    subprocess.run([val,'--target-env','vulkan1.1',tmp],check=True)
    check_fir(result,c1,tmp)
    print(f'{key:016x} verified {len(w)} -> {n} words, 201 coefficients, all samples retained')

with tempfile.TemporaryDirectory(dir=root/'build') as name:
    td=Path(name)
    obj=td/'filter.obj'
    dll=td/'filter.dll'
    subprocess.run([tools/'clang.exe','--target=x86_64-pc-windows-msvc','-O2','-Wall','-ffreestanding',
        '-fno-stack-protector','-c',root/'native/color_filter.c','-o',obj],check=True)
    obj2=td/'fir.obj'
    subprocess.run([tools/'clang.exe','--target=x86_64-pc-windows-msvc','-O2','-Wall','-ffreestanding',
        '-fno-stack-protector','-c',root/'native/fir.c','-o',obj2],check=True)
    subprocess.run([tools/'ld.lld.exe','-flavor','link','/dll','/noentry','/nodefaultlib',
        obj2,'/export:sg_fir','/export:sg_color_filter','/out:'+str(dll),obj],check=True)
    lib=ctypes.CDLL(str(dll))
    fn=lib.sg_color_filter
    fn.argtypes=[ctypes.c_void_p,ctypes.c_uint,ctypes.c_void_p,ctypes.c_void_p]
    fir=lib.sg_fir
    fir.argtypes=fn.argtypes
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
                for code in (words,stripped(words)):test(fn,td,key,code,c1)
            assert not keys
    finally:
        import _ctypes
        _ctypes.FreeLibrary(lib._handle)
