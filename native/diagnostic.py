"""Link a dedicated screen test using the selected host's object files."""
from pathlib import Path
import os,subprocess,sys
root=Path(__file__).resolve().parents[1]
work,dm=map(Path,sys.argv[1:])
ndk=Path(os.environ['ANDROID_NDK_HOME'])
tools=ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin'
clang=tools/'clang.exe'
def run(*args):
    subprocess.run(args,cwd=root,check=True)
inc=[dm/p for p in ('android','android/compat/include','host','gfx/nvn','gfx/tex','gfx/nvn/include','third_party/vulkan-headers/include')]
inc.append(work/'gen/0100307018934000')
obj=work/'diagnostic.o'
run(clang,'--target=aarch64-linux-android29','-O2','-fPIC','-fvisibility=hidden','-ffixed-x18',
    '-DDM_ANDROID=1','-DDM_RELEASE=1','-D_GNU_SOURCE','-include','darwin_compat.h','-include','dm_settings.h',
    *['-I'+str(p) for p in inc],'-c',root/'native/display_test.c','-o',obj)
test=work/'libdmtest.so'
args=(work/'libdmhost.rsp').read_text(encoding='utf8')
if args.count('libdmhost.so')!=2: raise ValueError('Unexpected stock link command')
rsp=work/'diagnostic.rsp'
rsp.write_text(args.replace('libdmhost.so','libdmtest.so'),encoding='utf8')
run(clang,'--rsp-quoting=windows','@'+str(rsp),obj,'-Wl,--wrap=main','-Wl,--no-undefined')
run(tools/'llvm-strip.exe','--strip-unneeded',test)
