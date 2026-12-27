"""Check the packed Vulkan shaders and mapping against the previous two-pass transform."""
import os
import pathlib
import subprocess
import itertools
from math import isclose

root=pathlib.Path(__file__).resolve().parents[1]
tools=pathlib.Path(os.environ['ANDROID_NDK_HOME'])/'shader-tools/windows-x86_64'
gen=next(p for p in (root/'build/miku-evolved/gen',root/'build/miku11/gen') if p.is_dir())
def shader(name,offsets):
    f=gen/(name+'.spv')
    subprocess.run([tools/'spirv-val.exe','--target-env','vulkan1.1',f],check=True)
    ops=subprocess.check_output([tools/'spirv-dis.exe',f],text=True)
    for i,offset in enumerate(offsets):
        assert f' {i} Offset {offset}' in ops
    return ops

def verify():
    shader('overlay.vert',[0,16,32,36])
    shader('overlay.frag',[0,16,32])
    shader('sr.vert',[0,16,32,48,52])
    frag=shader('sr.frag',[])
    assert frag.count('OpImageSample')==1 and 'OpImageSampleExplicitLod' in frag
    print('Vulkan 1.1 validation, push constant layout and single color lookup passed.')
    # The old rotation shader read the landscape image at (v,1-u) for CW
    # and (1-v,u) for CCW. Check the inverse at every pixel center along both
    # axes, including letterbox and touch-only pixels in both orientations.
    samples=0
    for (w,h),turn in itertools.product([(1528,720),(1146,540),(956,450),(764,360),(1280,720),(2293,1080),(1920,1200)],[-1,0,1]):
        pw,ph=(h,w) if turn else (w,h)
        for x,y in itertools.chain(((x,h//3) for x in range(w)),((w//3,y) for y in range(h))):
            a,b=(x+.5)/w,(y+.5)/h
            px,py=2*a-1,2*b-1
            if turn:px,py=-py*turn,px*turn
            u,v=(px+1)/2,(py+1)/2
            assert isclose(u*pw%1,.5,abs_tol=1e-8) and isclose(v*ph%1,.5,abs_tol=1e-8)
            old=(v,1-u) if turn==1 else (1-v,u) if turn==-1 else (u,v)
            assert isclose(a,old[0],abs_tol=1e-10) and isclose(b,old[1],abs_tol=1e-10)
            samples+=1
    print(f'{samples} pixel centers checked for both turns and identity.')
    for flip in (False,True):
        for i in range(720):
            y=(i+.5)/720
            uv=(180+720*(1-y if flip else y))/1080
            assert isclose(uv*1080,180.5+(719-i if flip else i),abs_tol=1e-8)
    print('720-line window crop, normal and bottom-up row order passed.')
    for height in (720,540,450,360):
        width=height*16//9
        # The window image always contains the same 1280 x 720 handheld region.
        # Convert both ends of each scissor interval to avoid seams.
        for logical,physical in ((1280,width),(720,height)):
            edges=[(2*i*height+720)//1440 for i in range(logical+1)]
            assert edges[0]==0 and edges[-1]==physical
            assert all(y-x in (0,1) for x,y in zip(edges,edges[1:]))
            assert sum(y-x for x,y in zip(edges,edges[1:]))==physical
        assert height<=720 and width<=1280
    print('All four render scales preserve aspect and contiguous scissor edges.')

if __name__=='__main__':verify()
