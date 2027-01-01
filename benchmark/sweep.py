"""Run from repo root in WSL on isolated dual nodes, after sweep_build.py."""
import argparse
import json
import math
import random
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPConnection
from pathlib import Path
from threading import Barrier

def sql(statement):
    return subprocess.check_output(['docker','exec','-i','rallydual-mysql-1','sh','-c',
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql -NB -urally rally'],input=statement,text=True).strip()

def run(test):
    n,limit,lesson,tokens=test
    gate=Barrier(n,timeout=25)
    def request(i):
        conn=HTTPConnection('127.0.0.1',18765+i%2,timeout=40)
        gate.wait()
        start=time.perf_counter()
        try:
            conn.request('POST',f'/api/reserve/{lesson}',headers={'Cookie':'rally='+tokens[i],'X-Rally':'1'})
            response=conn.getresponse()
            body=response.read()
            end=time.perf_counter()
            assert response.status==200,(lesson,response.status,body[:200])
            return start,end
        finally:
            conn.close()
    windows=list(pool.map(request,range(n)))
    ms=[(b-a)*1000 for a,b in windows]
    span=max(b for a,b in windows)-min(a for a,b in windows)
    print(n,limit,'P95',round(percent(ms,95),2),'rps',round(n/span,1),flush=True)
    return dict(n=n,limit=limit,id=lesson,ms=ms,seconds=span)

def percent(values,p):
    return sorted(values)[math.ceil(len(values)*p/100)-1]

def report(rows):
    for n,limit in sorted({(r['n'],r['limit']) for r in rows}):
        group=[r for r in rows if (r['n'],r['limit'])==(n,limit)]
        ms=[m for r in group for m in r['ms']]
        print(n,limit,'p50/p95/p99/rps',*[round(percent(ms,p),2) for p in (50,95,99)],
              round(len(ms)/sum(r['seconds'] for r in group),2))

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('label', choices=['sweep','finalists','verify','tuned'])
    parser.add_argument('--report', action='store_true')
    args=parser.parse_args()
    path=Path(f'benchmark/{args.label}.json')
    if args.report:
        report(json.loads(path.read_text())['samples'])
        raise SystemExit
    if args.label in ('sweep','finalists'):
        for port in [18765,18766]:
            assert b'SWEEP active' in Path(f'target/{port}.log').read_bytes()
        limits=[1,4,8,16,32,64] if args.label=='sweep' else [32,64]
    else:
        limits=[32 if args.label=='verify' else 64]
    rng=random.Random(765)
    default=32 if args.label!='tuned' else 64
    plan=[(64,default),(128,default)]*2
    loads=[64,128] if args.label=='sweep' else [64,128,256]
    for turn in range(6 if args.label=='sweep' else 10):
        pairs=[(n,k) for n in loads for k in limits]
        rng.shuffle(pairs)
        plan.extend(pairs)
        plan.extend([(1,default)]*4)
    base=int(time.time()*1000)*100
    total=sum(n for n,_ in plan)
    # Use independent valid sessions. Account creation and all SQL checks are outside the measured windows.
    for i in range(0,total,500):
        values=','.join(f"({base+j},'sweep',UUID(),{base//100+3600000})" for j in range(i,min(i+500,total)))
        sql('INSERT INTO athlete(id,nickname,token,expires) VALUES '+values)
    users=sql(f'SELECT token FROM athlete WHERE id BETWEEN {base} AND {base+total-1} ORDER BY id').splitlines()
    assert len(users)==total
    tests=[]
    first=0
    for i,(n,k) in enumerate(plan):
        tests.append((n,k,base+i*100+k,users[first:first+n]))
        first+=n
    sql('INSERT INTO lesson(id,venue_id,title,sport,minutes,photo,starts,capacity,remaining) VALUES '+
        ','.join(f"({lesson},1,'sweep','run',60,1,{base//100+86400000},16,16)" for _,_,lesson,_ in tests))
    with ThreadPoolExecutor(max_workers=max(loads)) as pool:
        results=[run(t) for t in tests]
    rows=sql(f"""SELECT l.id,l.remaining,count(*),count(distinct b.athlete_id),
            sum(b.state='HELD'),sum(b.state='WAITING'),
            coalesce(max(if(b.state='HELD',b.id,null))<min(if(b.state='WAITING',b.id,null)),1)
            FROM lesson l JOIN booking b ON l.id=b.lesson_id AND b.active=1
            WHERE l.id BETWEEN {base} AND {base+len(tests)*100-1}
            GROUP BY l.id,l.remaining ORDER BY l.id""").splitlines()
    assert len(rows)==len(tests)
    for t,row in zip(tests,rows):
        n,k,lesson,_=t
        assert list(map(int,row.split()))==[lesson,max(0,16-n),n,n,min(16,n),max(0,n-16),1],row
    path.write_text(json.dumps(dict(warmup=results[:4],samples=results[4:]),indent=1))
    print('PASS: HTTP status, distinct active bookings, seats, inventory, waitlist order')
    report(results[4:])
