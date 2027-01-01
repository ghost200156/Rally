"""Integration check against a disposable default H2 instance on port 18764."""
from http.cookiejar import CookieJar
from urllib.request import Request, build_opener, HTTPCookieProcessor
from urllib.error import HTTPError
import json

base = 'http://127.0.0.1:18764/api/'
a, b = [build_opener(HTTPCookieProcessor(CookieJar())) for _ in range(2)]


def call(user, path, post=False):
    req = Request(base + path, headers={'X-Rally': '1'}, method='POST' if post else 'GET')
    with user.open(req, timeout=8) as response:
        if not post:
            return json.load(response)


assert call(a, 'home')['user'] != call(b, 'home')['user']
try:
    for client, state in [(a, 'HELD'), (b, 'WAITING')]:
        call(client, 'reserve/3', True)
        assert call(client, 'bookings')[0]['state'] == state
    try:
        call(b, 'reserve/2', True)
        raise AssertionError('overlap accepted')
    except HTTPError as exc:
        assert exc.code == 409
    with b.open(base + 'updates', timeout=8) as stream:
        assert stream.readline().strip() == b':ready'
        seat = call(a, 'bookings')[0]['id']
        call(a, f'bookings/{seat}/cancel', True)
        assert stream.readline().strip() == b''
        assert stream.readline().strip() == b'event:promoted'
        assert stream.readline().strip() == b'data:refresh'
        assert call(b, 'bookings')[0]['state'] == 'HELD'
finally:
    for client in [a, b]:
        for seat in call(client, 'bookings'):
            call(client, f"bookings/{seat['id']}/cancel", True)
print('PASS: waiting conflict, SSE promotion and committed hold')
