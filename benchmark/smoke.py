"""Use only against the disposable RALLY benchmark instance."""
import json, secrets
from http.cookiejar import CookieJar
from urllib.request import build_opener, HTTPCookieProcessor, Request

def client():
    session=build_opener(HTTPCookieProcessor(CookieJar()))
    def request(path='home',payload=None):
        body=None if payload is None else json.dumps(payload).encode()
        req=Request('http://127.0.0.1:18762/api/'+path,body,{'X-Rally':'1','Content-Type':'application/json'})
        with session.open(req,timeout=50) as response:
            raw=response.read()
            if raw: return json.loads(raw)
    return request

a,b=client(),client()
me=a()
assert any(item['id']==9001 for item in me['lessons'])
uid=me['user']
assert b()['user']!=uid
account={'phone':'139'+str(secrets.randbelow(100000000)).zfill(8),'password':secrets.token_urlsafe(15),'name':'RallyTest'}
a('auth/register',account)
assert a()['registered']
a('auth/logout',{})
assert a()['user']!=uid
a('auth/login',account)
assert a()['user']==uid
a('punch/0',{})
assert a()['today'] in a()['days']
a('notes',dict(body='first',photo=2))
b('follow/'+str(uid),{})
assert b('notes?only=true')[0]['body']=='first'
a('notes',dict(body='second',photo=3))
a('reserve/3',{})
b('reserve/3',{})
assert b()['bookings'][0]['state']=='WAITING'
def change(user,action):
    user('bookings/'+str(user()['bookings'][0]['id'])+'/'+action,{})
change(a,'confirm')
change(a,'cancel')
assert b()['bookings'][0]['state']=='HELD'
change(b,'cancel')
print('PASS account, check-in, feed, hold, confirm, standby, promotion, cancel')
