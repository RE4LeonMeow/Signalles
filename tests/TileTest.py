"""Audit eligible stage pairs against the actual 1.4 seed and imported SPIR-V."""
from pathlib import Path
import re
import struct

root=Path(__file__).resolve().parents[1]
src=(root/'native/tiles.c').read_text()
seed=(root/'native/profiles/0100307018934000/vk_pipelines.seed.bin').read_bytes()
magic,size=struct.unpack_from('<4sI',seed)
assert magic==b'PPE4' and size==1008 and (len(seed)-8)%size==0
pairs={(int(v,16),int(f,16)) for f,v in re.findall(
    r'case 0x([a-f0-9]+)ull:return vs==0x([0-9a-f]+)',src)}
assert len(pairs)==15
assert 'S.poly.mode!=2' in src and 'S.poly.cull' in src
seen=set()
for offset in range(8,len(seed),size):
    vs,fs,gs=struct.unpack_from('<3Q',seed,offset)
    if (vs,fs) not in pairs or gs:continue
    a=struct.unpack_from('<246I',seed,offset+24)
    # Triangle list, solid fill, no discard/culling, stencil, alpha test
    # or blending. The depth test, if present, always passes.
    if a[0]!=3 or a[2] or a[3] or a[5]!=2 or a[12] or a[-2]:continue
    if a[9] and a[11]!=8:continue
    if a[155]!=1 or a[165:168]!=(1,0,0) or a[170]!=15:continue
    seen.add((vs,fs))
assert seen==pairs,pairs-seen
wanted={fs for vs,fs in pairs}
with (root/'local/signalis/shaders.dmsv').open('rb') as f:
    magic,version,n=struct.unpack('<4sII',f.read(12))
    assert magic==b'DMSV' and version==1
    for key,stage,off,length,*_ in struct.iter_unpack('<Q6I',f.read(n*32)):
        if key not in wanted or stage!=1:continue
        f.seek(off)
        words=struct.unpack('<%dI'%(length//4),f.read(length))
        i=5
        while i<len(words):
            op=words[i]&65535
            count=words[i]>>16
            assert count and i+count<=len(words)
            assert op not in (252,4416,5380),key # Kill, TerminateInvocation, Demote
            assert not (op==71 and words[i+2]==11),key # no built-in depth or sample mask outputs
            i+=count
        wanted.remove(key)
assert not wanted,wanted
print(len(seen),'opaque post-process pipeline pairs checked against the seed and shader bundle')
