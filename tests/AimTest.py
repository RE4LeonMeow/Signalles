"""The camera fix against the player's own 1.4 code: only the 16 expected instructions change."""
from pathlib import Path
import re,struct,sys
root=Path(__file__).resolve().parents[1]
src=(root/'native/aim.c').read_text()
rows=re.findall(r'\{(0x[0-9a-f]+),(\d+),\s*\{([^}]*)\},\s*\{([^}]*)\}\}',src)
assert len(rows)==2
code=Path(sys.argv[1]).read_bytes()
def branch(word,at):
    if word>>26==5: imm,bits=word&0x3ffffff,26
    else:
        assert word>>24==0x54;imm,bits=word>>5&0x7ffff,19
    return at+4*(imm-(1<<bits) if imm>>(bits-1) else imm)
targets=[]
for at,n,old,new in rows:
    at,n=int(at,16),int(n);old=[int(x,16) for x in old.split(',')];new=[int(x,16) for x in new.split(',')]
    assert len(old)==len(new)==n
    assert list(struct.unpack_from(f'<{n}I',code,at))==old,hex(at)
    targets+=[branch(w,at+4*i) for i,w in enumerate(new) if w>>26==5 or w>>24==0x54]
# Both ways out set the edge speed to zero (str wzr,[x19,#0xb8]). The other branch is the game's own edge code.
quiet=struct.pack('<I',0xb900ba7f)
f=0x2099cc0
assert targets==[f+0x2068,f+0x11f8,f+0x2058],[hex(t) for t in targets]
assert code[f+0x2068:][:4]==quiet and code[f+0x2058:][:4]==quiet
print('Camera fix matches the game code, 16 instructions, 3 branch targets checked')
