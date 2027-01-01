"""Run in Ubuntu against the two isolated instances, never against the demo DB."""
import argparse
import json
import math
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from http.cookiejar import CookieJar
from threading import Barrier
from urllib.request import build_opener, HTTPCookieProcessor, Request, ProxyHandler

A, B = ('http://127.0.0.1:%d/api/' % port for port in (18765, 18766))
clock = time.perf_counter


def sql(statement):
    return subprocess.check_output([
        'docker', 'exec', 'rallydual-mysql-1', 'sh', '-c',
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -B -urally rally -e "$1"', 'test', statement
    ], text=True).strip()


def get(client, node, path='bookings'):
    with client.open(node+path, timeout=60) as response:
        return json.load(response)


def post(client, node, path):
    start = clock()
    with client.open(Request(node+path, method='POST', headers={'X-Rally':'1'}), timeout=60) as response:
        if response.status == 202:
            ticket=json.load(response)
            accepted=clock()
            while clock()-accepted<45:
                status=get(client,node,'reserve/result/'+ticket['requestId'])['status']
                if status!='PENDING':
                    assert status=='BOOKED',status
                    return (accepted-start)*1000
                time.sleep(.1)
            raise AssertionError('consumer timeout')
        assert response.status == 200
    return (clock()-start)*1000


def summary(values):
    return [round(sorted(values)[math.ceil(len(values)*q)-1], 1) for q in (.5, .95, 1)]


def run(pool):
    lesson = int(time.time()*1000)
    sql(f"""INSERT INTO lesson(id,venue_id,title,sport,minutes,photo,starts,capacity,remaining)
        VALUES ({lesson},1,'dual','run',60,1,{lesson+86400000},16,16)""")
    users = [build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar())) for _ in range(64)]
    assert all(not rows for rows in pool.map(lambda u:get(u,A),users))
    gate = Barrier(len(users), timeout=30)

    # Include client scheduling after the barrier, exclude user creation and reads.
    def timed_post(user,node):
        start=clock()
        ms=post(user,node,f'reserve/{lesson}')
        return start,start+ms/1000,clock()

    def reserve(pair):
        i, user = pair
        gate.wait()
        return timed_post(user,(A,B)[i%2])

    windows = list(pool.map(reserve, enumerate(users)))
    times=[(end-start)*1000 for start,end,_ in windows]
    span=max(end for _,end,_ in windows)-min(start for start,_,_ in windows)
    completion=[(done-start)*1000 for start,_,done in windows]
    print('observed completion p50/p95/max ms',summary(completion))
    rows = list(pool.map(lambda u:get(u,B),users))
    assert all(len(r)==1 and r[0]['lesson_id']==lesson for r in rows)
    seats = sorted((r[0]['id'],u,r[0]['state']) for u,r in zip(users,rows))
    assert [s for _,_,s in seats] == ['HELD']*16+['WAITING']*48
    print('lesson',lesson,'burst req/s',round(64/span,1),'reserve p50/p95/max ms',summary(times),flush=True)

    def subscribe(u):
        stream = u.open(B+'updates', timeout=60)
        assert stream.readline().strip()==b':ready'
        return stream

    def receive(stream):
        with stream:
            while line := stream.readline():
                if line.strip()==b'event:promoted':
                    assert stream.readline().strip()==b'data:refresh'
                    return clock()
        raise AssertionError('SSE ended before promotion')

    streams = list(pool.map(subscribe,[u for _,u,_ in seats[16:32]]))
    alerts = [pool.submit(receive,s) for s in streams]
    gate = Barrier(16,timeout=20)
    def cancel(seat):
        key,user,_ = seat
        gate.wait()
        return post(user,A,f'bookings/{key}/cancel')
    start = clock()
    cancels = list(pool.map(cancel,seats[:16]))
    observed = [(f.result()-start)*1000 for f in alerts]
    print('cancel p50/p95/max ms',summary(cancels),'batch to SSE ms',summary(observed),flush=True)
    rows = list(pool.map(lambda seat:get(seat[1],B),seats))
    assert all(not r for r in rows[:16])
    assert [r[0]['state'] for r in rows[16:]] == ['HELD']*16+['WAITING']*32
    assert sql(f'SELECT remaining FROM lesson WHERE id={lesson}')=='0'
    return dict(lesson=lesson,span_s=span,completion=completion,reserve=times,cancel=cancels,sse=observed)


def drift():
    base=int(time.time()*1000)
    sql(f"""INSERT INTO lesson(id,venue_id,title,sport,minutes,photo,starts,capacity,remaining)
        VALUES ({base},1,'low','run',60,1,{base+86400000},8,8),
               ({base+1},1,'high','run',60,1,{base+86400000},8,8)""")
    user=build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar()))
    get(user,A)
    post(user,A,f'reserve/{base+1}')
    start=clock()
    sql(f'UPDATE lesson SET remaining=IF(id={base},2,8) WHERE id IN ({base},{base+1})')
    while clock()-start<30:
        rows=get(user,B,'home')['lessons']
        if [l['remaining'] for l in sorted(rows,key=lambda l:l['id']) if l['id'] in (base,base+1)]==[8,7]:
            return round((clock()-start)*1000,1)
        time.sleep(.1)
    raise AssertionError('inventory did not converge')


parser=argparse.ArgumentParser()
parser.add_argument('--label',choices=['before','after','refactor','async'])
args=parser.parse_args()
path=f'benchmark/reserve-{args.label}.json' if args.label else 'benchmark/dual-results.json'
with ThreadPoolExecutor(max_workers=64) as pool:
    warmup=[run(pool) for _ in range(2)] if args.label else []
    rounds=[]
    for _ in range(6 if args.label else 3):
        rounds.append(run(pool))
    recovery=drift()
    print('both drift cases repaired in ms',recovery)
    for k in ('reserve','cancel','sse'):
        print(k,summary([t for r in rounds for t in r[k]]))
    print('burst req/s',round(64*len(rounds)/sum(r['span_s'] for r in rounds),1))
    with open(path,'w') as f:
        json.dump(dict(warmup=warmup,rounds=rounds,recovery_ms=recovery),f,indent=2)
