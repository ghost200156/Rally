"""Race two overlapping classes per user in a fresh isolated demo on 18764."""
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from http.cookiejar import CookieJar
from threading import Barrier
from time import perf_counter, sleep
from urllib.error import HTTPError
from urllib.request import build_opener, HTTPCookieProcessor, Request, ProxyHandler
import json
import argparse

parser = argparse.ArgumentParser()
parser.add_argument('--dual', action='store_true', help='race on the isolated 18765/18766 nodes')
dual = parser.parse_args().dual
base = 'http://127.0.0.1:18765/api/' if dual else 'http://127.0.0.1:18764/api/'
users = [build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar())) for _ in range(32)]
gate = Barrier(len(users)*2, timeout=15)


def read(user, path):
    with user.open(base + path, timeout=10) as response:
        return json.load(response)


def race(pair):
    user, lesson = pair
    node = 'http://127.0.0.1:18766/api/' if dual and lesson == 3 else base
    req = Request(node + 'reserve/' + str(lesson), method='POST', headers={'X-Rally':'1'})
    gate.wait()
    start = perf_counter()
    try:
        with user.open(req, timeout=15) as response:
            code = response.status
            if code==202:
                ticket=json.load(response)
                while perf_counter()-start<45:
                    status=read(user,'reserve/result/'+ticket['requestId'])['status']
                    if status!='PENDING':
                        code={'BOOKED':'BOOKED','CONFLICT':'CONFLICT'}[status]
                        break
                    sleep(.1)
    except HTTPError as exc:
        code = exc.code
        exc.close()
    return code, (perf_counter()-start)*1000


with ThreadPoolExecutor(max_workers=64) as pool:
    homes = list(pool.map(lambda u: read(u, 'home'), users))
    assert len({h['user'] for h in homes}) == len(users)
    seats = {l['id']:l['remaining'] for l in homes[0]['lessons'] if l['id'] in (2,3)}
    assert seats == {2:5,3:1}
    try:
        results = list(pool.map(race, [(u,k) for u in users for k in seats]))
        codes = Counter(c for c,t in results)
        times = sorted(t for c,t in results)
        rows = list(pool.map(lambda u:read(u,'bookings'), users))
        assert all(len(r)==1 for r in rows)
        held = Counter(r[0]['lesson_id'] for r in rows if r[0]['state']=='HELD')
        assert all(held[k]<=v for k,v in seats.items())
        assert codes[409]+codes['CONFLICT']==32 and codes[200]+codes['BOOKED']==32
        print('64 requests:',dict(codes),'held:',dict(held),'double bookings: 0')
        print('Observed completion ms: p50 %.1f p95 %.1f max %.1f' % (times[31],times[60],times[-1]))
    finally:
        for u in users:
            for row in read(u,'bookings'):
                req = Request(base + f"bookings/{row['id']}/cancel", method='POST', headers={'X-Rally':'1'})
                u.open(req,timeout=10).close()
