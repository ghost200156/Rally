"""Summarize JMeter CSV with nearest-rank percentiles, including failed samples."""
import csv, math, sys
from collections import defaultdict

groups = defaultdict(list)
with open(sys.argv[1], encoding='utf-8-sig') as source:
    for row in csv.DictReader(source):
        groups[row['label']].append(row)

print('label,count,failed,p50_ms,p95_ms,p99_ms,max_ms,window_s,requests_per_second')
for label, group in groups.items():
    times = sorted(int(r['elapsed']) for r in group)
    n = len(times)
    start = min(int(r['timeStamp']) for r in group)
    end = max(int(r['timeStamp']) + int(r['elapsed']) for r in group)
    seconds = (end-start)/1000
    failures = sum(r['success'] != 'true' for r in group)
    print(label, n, failures, *(times[math.ceil(n*p)-1] for p in [.50,.95,.99,1]),
          seconds, round(n/seconds,2) if seconds else 'NA', sep=',')
