"""Merge portable PPE4 render-state descriptions for the matching 1.4 profile."""
import argparse
from pathlib import Path
import struct
import subprocess

HEADER = struct.Struct('<4sI')
SIZE = 1008
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'native/profiles/0100307018934000/vk_pipelines.seed.bin'


def decode(data):
    if len(data)<8 or HEADER.unpack_from(data)!=(b'PPE4', SIZE) or (len(data)-8)%SIZE:
        raise ValueError('Expected complete nx2android PPE4 pipeline records')
    if not 8<len(data)<=16*1024*1024:
        raise ValueError('Empty or oversized pipeline list')
    for pos in range(8,len(data),SIZE):
        record=data[pos:pos+SIZE]
        # See pkey and pipe_load in gfx_vk_exec_pipelines.inc.
        nattr,nbind,ncol,samples=[struct.unpack_from('<I',record,at)[0] for at in (108,368,644,684)]
        if not any(record[:8]) or nattr>16 or nbind>17 or ncol>8 or samples not in (0,1,2,4,8,16):
            raise ValueError('Invalid pipeline at byte '+str(pos))
        yield record


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--adb',type=Path,help='Read just the pipeline list from a local device-test build')
    opt=parser.parse_args()
    keys=dict.fromkeys(decode(OUT.read_bytes())) if OUT.exists() else {}
    if opt.adb:
        def usb(*args):
            return subprocess.check_output([str(opt.adb),'-d',*args],timeout=30)
        state=subprocess.run([str(opt.adb),'-d','shell','pidof','-s','xyz.signalis.meow:host'],
                             stdout=subprocess.PIPE,timeout=10)
        if state.returncode!=1 or state.stdout.strip():
            raise ValueError('Close the running game first')
        data=usb('exec-out','run-as','xyz.signalis.meow','cat','files/nx2a/game/vk_pipelines.bin')
        keys.update(dict.fromkeys(decode(data)))
        temp=OUT.with_suffix('.partial')
        temp.write_bytes(HEADER.pack(b'PPE4',SIZE)+b''.join(keys))
        temp.replace(OUT)
    if not keys:
        raise ValueError('No pipeline seed available')
    print(len(keys),'distinct PPE4 pipeline descriptions')


if __name__=='__main__':
    main()
