"""Read the cluster-mode pages, assets and API, reusing one guest identity."""
import json
from http.cookiejar import CookieJar
from urllib.request import build_opener, HTTPCookieProcessor

client = build_opener(HTTPCookieProcessor(CookieJar()))


def read(path):
    with client.open('http://127.0.0.1:18763/' + path, timeout=30) as response:
        assert response.status == 200, path
        body = response.read()
        assert body, path
        return body


index = read('').decode()
for asset in ['style.css', 'app.js', 'mark.svg']:
    assert '/' + asset in index
    read(asset)
for n in range(14):
    read(f'img/{n}.jpg')
home = json.loads(read('api/home'))
assert home['lessons'] and home['venues']
assert not any(l['title'] == 'RALLY_BENCH' for l in home['lessons'])
assert any('km' in v for v in home['venues']), 'Missing Redis GEO results'
assert home['user'] == json.loads(read('api/home'))['user']
notes = json.loads(read('api/notes'))
assert isinstance(notes, list)
print('PASS: assets, session, GEO,', len(home['venues']), 'venues,',
      len(home['lessons']), 'classes,', len(notes), 'notes')
