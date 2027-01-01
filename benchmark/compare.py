"""Compare only completed measured bursts, excluding the separately recorded warmups."""
import json
import math
from pathlib import Path


def metrics(label):
    data = json.loads(Path(__file__).with_name(f'reserve-{label}.json').read_text())
    rounds = data['rounds']
    assert len(data['warmup']) == 2 and len(rounds) == 6
    assert all(len(r['reserve']) == 64 and len(r['cancel']) == len(r['sse']) == 16 for r in rounds)
    times = sorted(t for r in rounds for t in r['reserve'])
    values = {f'P{p} ms': times[math.ceil(len(times)*p/100)-1] for p in [50, 95, 99]}
    values['mean ms'] = sum(times)/len(times)
    values['burst req/s'] = len(times)/sum(r['span_s'] for r in rounds)
    print(label, 'round p95 ms', [round(sorted(r['reserve'])[60],1) for r in rounds])
    print(label, 'round req/s', [round(64/r['span_s'],1) for r in rounds])
    return values


before, after = metrics('before'), metrics('after')
for name, old in before.items():
    new = after[name]
    print(f'{name:14} {old:8.2f} -> {new:8.2f}  {new/old-1:+.2%}')
