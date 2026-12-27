"""Summarize nx2android frame timing from a Signalles log or saved report on stdin."""
from collections import defaultdict
import re
import statistics
import sys

WINDOW = re.compile(r'\[dm\]\s+([\d.]+)s \[nvn\] on-screen up to frame (\d+): (\d+) frames, dropped (\d+).*?p99 ([\d.]+) ms')
PASS = re.compile(r'#\d+ ([\d.]+) ms \(([^)]+)\)')
GPU = re.compile(r'replay per frame .*?replay ([\d.]+) ms .*?queue submit ([\d.]+) ms.*?GPU busy ([\d.]+) ms')
COMPARISON = re.compile(r'\[Signalless?\] frame (\d+) (FIR|lighting|passes) comparison (baseline|vector|deferred|set[0-9a-f])')
DRAW = re.compile(r'replay per frame \(last 600\): (\d+) draws')


def report(lines):
    previous = None
    counts = defaultdict(list)
    spikes = 0
    windows = []
    busy = []
    hot = defaultdict(list)
    modes = {}
    pending = first = None
    for line in lines:
        if any(s in line for s in ('graphics suspended', 'NX2A host on Android', 'in the background:', '[menu] opened', '[menu] closed')):
            previous = None
            modes.clear()
            pending = first = None
        mode = COMPARISON.search(line)
        if mode:
            modes[int(mode[1])] = (mode[2],mode[3])
        if '[Signalles]' in line or '[Signalless]' in line or 'Renderer selection  /' in line:
            print(line.strip())
        timing=GPU.search(line)
        if timing:
            replay, submit, gpu = map(float,timing.groups())
            draw = DRAW.search(line)
            pending = (int(draw[1]),gpu) if draw else None
            print(f'600-frame average    GPU {gpu:.2f} ms    replay {replay:.2f} ms    queue submit {submit:.2f} ms')
            if gpu>0: busy.append(gpu)
        if 'passes by GPU time' in line:
            for cost, label in PASS.findall(line):
                hot[label].append(float(cost))
        if 'GPU spike: frame' in line:
            spikes += 1
            totals = defaultdict(float)
            for cost, label in PASS.findall(line):
                totals[label] += float(cost)
            for label, cost in totals.items():
                counts[label].append(cost)
        m = WINDOW.search(line)
        if not m:
            continue
        now, frame, samples, missed, p99 = m.groups()
        now, frame = float(now), int(frame)
        if previous:
            then, start = previous
            if now > then and frame - start == 300 and int(samples) >= 285:
                print(f'{start+1:5}-{frame:5}   {300/(now-then):5.1f} FPS   {p99} ms p99   {missed} late')
                windows.append(now-then)
                if frame%600==300:
                    first = (then,int(missed),float(p99))
                elif frame%600==0 and first and pending and frame-600 in modes:
                    t, late, tail = first
                    draws, ms = pending
                    path, variant = modes[frame-600]
                    print(f'{path} {variant:8} {frame-599:5}-{frame:5}   {draws} draws   '
                          f'{600/(now-t):.2f} FPS   GPU {ms:.2f} ms   {late+int(missed)} late   '
                          f'worst interval p99 {max(tail,float(p99)):.2f} ms')
            else:
                first = None
        if frame%600==0:
            pending = first = None
        previous = now, frame
    if windows:
        print(f'{len(windows)} intervals    {300*len(windows)/sum(windows):.1f} FPS overall    {statistics.median(windows)*1000/300:.2f} ms median interval average per frame')
    if busy:
        print(f'Median GPU busy time {statistics.median(busy):.2f} ms   /   budgets 33.33 ms at 30 FPS, 16.67 ms at 60 FPS')
    if hot:
        print('Slowest individual passes by median reported GPU time')
        for label in sorted(hot,key=lambda key:statistics.median(hot[key]),reverse=True)[:6]:
            print(f'{statistics.median(hot[label]):6.2f} ms  {label}')
    if spikes:
        print(f'{spikes} GPU spike records. Median contribution by pass type when listed in the top six')
        for label in sorted(counts, key=lambda k: sum(counts[k]), reverse=True)[:8]:
            costs = counts[label]
            print(f'{statistics.median(costs):6.2f} ms  {len(costs):5} samples  {label}')


if __name__ == '__main__':
    report(sys.stdin)
