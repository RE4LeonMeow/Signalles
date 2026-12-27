"""Use only consecutive 300-frame samples to compare a complete test period."""
import contextlib
from io import StringIO
from pathlib import Path
import sys

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'tools'))
from frame_report import report

def window(t,n,samples=300):
    return f'[dm] {t}s [nvn] on-screen up to frame {n}: {samples} frames, dropped 3 (discarded 0), p99 50.20 ms'

def summary(lines):
    out=StringIO()
    with contextlib.redirect_stdout(out):
        report(lines)
    return [s for s in out.getvalue().splitlines() if s.startswith(('FIR ','lighting '))]

timing='replay per frame (last 600): 304 draws, replay 7.00 ms (sets), queue submit 6.00 ms; GPU busy 40.14 ms'
for test,mode in [('FIR','vector'),('lighting','deferred')]:
    start=f'[Signalles] frame 600 {test} comparison {mode}'
    data=[window(10,600),start,window(22,900),timing,window(35,1200)]
    row,=summary(data)
    assert all(x in row for x in [test,mode,'24.00 FPS','GPU 40.14 ms','304 draws','6 late'])
    assert not summary(data[:2]+data[3:])
    assert not summary(data[:2]+['graphics suspended']+data[2:])
    assert not summary(data[:2]+[window(22,900,113)]+data[3:])
    assert not summary([data[0],start.replace('600','840')]+data[2:])
    assert not summary(data[:3]+data[4:])
print('Complete comparison periods, gaps, pauses, partial windows and missing GPU records checked')
