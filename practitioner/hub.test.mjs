import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {createHub} from './hub.mjs';

async function trial(t) {
  let now=1000;
  const hub=createHub(()=>now);
  hub.server.listen(0,'127.0.0.1');
  await once(hub.server,'listening');
  t.after(()=>hub.server.close());
  const origin='http://127.0.0.1:'+hub.server.address().port;
  const get=(path,cookie='')=>fetch(origin+path,{headers:{cookie},redirect:'manual'});
  const post=(path,data,cookie='',source=origin)=>fetch(origin+path,{method:'POST',redirect:'manual',
    headers:{origin:source,cookie,'content-type':'application/x-www-form-urlencoded'},body:new URLSearchParams(data)});
  return {...hub,get,post,advance:minutes=>now+=minutes*60000};
}

const password='Only synthetic sign ins';
const applicant=(name,practice='Fern')=>({name,practice,email:name.toLowerCase()+'@example.org'});
async function enrol(hub,person) {
  assert.equal((await hub.post('/request',person)).status,202);
  const id=hub.list().find(row=>row.email===person.email).id;
  const code=hub.approve(id);
  assert.equal((await hub.post('/activate',{code,password})).status,303);
  assert.equal((await hub.post('/activate',{code,password})).status,403);
  const login=await hub.post('/login',{email:person.email,password});
  assert.equal(login.status,303);
  const path=login.headers.get('location');
  assert.equal(path,hub.list().find(row=>row.id===id).dashboard);
  assert.notEqual(path,'/practitioner/'+id);
  const cookie=login.headers.get('set-cookie');
  assert.match(cookie,/HttpOnly; SameSite=Strict/);
  return {id,path,cookie:cookie.split(';')[0]};
}

test('practitioners need owner approval and a fresh one-use activation code',async t=>{
  const hub=await trial(t), person=applicant('Alex');
  // Chrome needs a same-origin referrer policy to send Origin on form POST.
  assert.equal((await hub.get('/request')).headers.get('referrer-policy'),'same-origin');
  await hub.post('/request',person);
  await hub.post('/request',person);
  assert.equal(hub.list().length,1);
  const {id}=hub.list()[0];
  assert.equal((await hub.post('/login',{email:person.email,password})).status,401);
  assert.equal((await hub.post('/approve',{id})).status,404);
  assert.equal(hub.list()[0].dashboard,null);
  const first=hub.approve(id);
  const dashboard=hub.list()[0].dashboard;
  assert.match(dashboard,/^\/practitioner\/[0-9a-f]{32}$/);
  assert.equal((await hub.get(dashboard)).status,404);
  const second=hub.approve(id);
  assert.equal(hub.list()[0].dashboard,dashboard);
  assert.equal((await hub.post('/activate',{code:first,password})).status,403);
  hub.advance(15);
  assert.equal((await hub.post('/activate',{code:second,password})).status,403);
  assert.equal((await hub.get('/practitioner/'+id)).status,404);
});

test('same-practice and different-practice pages are isolated, with revocation and session expiry',async t=>{
  const hub=await trial(t);
  const a=await enrol(hub,applicant('Sam')), b=await enrol(hub,applicant('Lee')), c=await enrol(hub,applicant('Kim','Valley'));
  assert.equal(new Set([a.path,b.path,c.path]).size,3);
  assert.equal(hub.approve(a.id),undefined);
  assert.equal((await hub.get(a.path)).status,404);
  for (const owner of [a,b,c]) {
    for (const viewer of [a,b,c]) {
      const page=await hub.get(owner.path,viewer.cookie);
      assert.equal(page.status,owner===viewer?200:404);
      assert.equal(page.headers.get('cache-control'),'no-store');
      assert.doesNotMatch(await page.text(),/type="file"|<iframe|<script|mailto:/);
    }
  }
  assert.equal((await hub.post('/logout',{},a.cookie)).status,303);
  assert.equal((await hub.get(a.path,a.cookie)).status,404);
  assert.ok(hub.revoke(b.id));
  assert.equal((await hub.get(b.path,b.cookie)).status,404);
  assert.equal((await hub.get(c.path,c.cookie)).status,200);
  hub.advance(15);
  assert.equal((await hub.get(c.path,c.cookie)).status,404);
});

test('no report endpoint, no applicant role assignment, no outside form submissions',async t=>{
  const hub=await trial(t), person=applicant('Alex');
  assert.equal((await hub.post('/request',{...person,report:'fictional'})).status,400);
  assert.equal((await hub.post('/request',{...person,role:'owner'})).status,400);
  assert.equal((await hub.post('/request',person,'','https://example.org')).status,403);
  assert.equal((await hub.post('/request',{...person,email:'alex@example.net'})).status,400);
  assert.equal((await hub.post('/upload',{})).status,404);
  assert.equal((await hub.get('/?patient=fictional')).status,403);
  assert.deepEqual(hub.list(),[]);
});

test('owner key is short-lived, single-use and separate from practitioner access',async t=>{
  const hub=await trial(t);
  const member=await enrol(hub,applicant('Casey'));
  const data={id:member.id};
  assert.equal((await hub.post('/owner/remove',data,member.cookie)).status,403);
  const old=hub.ownerKey();
  hub.advance(5);
  assert.equal((await hub.post('/owner/login',{key:old})).status,403);
  const key=hub.ownerKey();
  const login=await hub.post('/owner/login',{key});
  const cookie=login.headers.get('set-cookie').split(';')[0];
  assert.equal((await hub.post('/owner/login',{key})).status,403);
  assert.match(await (await hub.get('/owner',cookie)).text(),/Casey/);
  assert.equal((await hub.get(member.path,cookie)).status,404);
  assert.equal((await hub.post('/owner/remove',data,cookie,'https://example.org')).status,403);
  hub.advance(15);
  assert.equal((await hub.post('/owner/remove',data,cookie)).status,403);
  assert.equal(hub.list().length,1);
});

test('owner creates a static, anonymous Squarespace guide only after verification',async t=>{
  const hub=await trial(t);
  await hub.post('/request',applicant('Joanne','Wattle'));
  const {id}=hub.list()[0];
  const login=await hub.post('/owner/login',{key:hub.ownerKey()});
  const cookie=login.headers.get('set-cookie').split(';')[0];
  const path='/owner/download/'+id;
  assert.equal((await hub.get(path,cookie)).status,404);
  assert.equal((await hub.post('/owner/approve',{id},cookie)).status,400);
  const result=await hub.post('/owner/approve',{id,verified:'yes'},cookie);
  assert.equal(result.status,200);
  const code=(await result.text()).match(/<code>([a-f0-9]{48})<\/code>/)[1];
  assert.equal((await hub.get(path)).status,403);
  const download=await hub.get(path,cookie);
  assert.match(download.headers.get('content-disposition'),/attachment/);
  const html=await download.text();
  assert.ok(html.includes(id.slice(0,12)));
  assert.doesNotMatch(html,/Joanne|Wattle|example.org|<script|<form|<input|https?:|127\.0\.0\.1|{{/i);
  for (const secret of [id,code,hub.list()[0].dashboard]) assert.ok(!html.includes(secret));
  assert.match(await (await hub.get('/owner/page/'+id,cookie)).text(),/Copy HTML/);
  assert.equal((await hub.post('/owner/check',{id},cookie)).status,303);
  assert.match(await (await hub.get('/owner',cookie)).text(),/draft checked/);
  assert.equal((await hub.post('/owner/remove',{id},cookie)).status,303);
  assert.equal((await hub.get(path,cookie)).status,404);
  assert.equal((await hub.post('/activate',{code,password})).status,403);
  assert.equal((await hub.post('/owner/logout',{id:''},cookie)).status,303);
  assert.equal((await hub.get(path,cookie)).status,403);
});

test('appointment checklist offers the same choices as Android without collecting patient information',async t=>{
  const hub=await trial(t);
  const member=await enrol(hub,applicant('Casey'));
  const html=await (await hub.get(member.path,member.cookie)).text();
  const visit=html.match(/<section class="visit">([\s\S]*?)<\/section>/)[1];
  for (const label of ['Show on this phone','End review','Share PDF','Choose recipient','Clear checklist']) {
    assert.ok(visit.includes(label),label);
  }
  assert.equal(visit.match(/<input type="checkbox">/g).length,4);
  assert.doesNotMatch(visit,/name=|action=|type="submit"|<textarea|<script|<input(?! type="checkbox">)/i);
});

test('suspension closes sessions and a verified reset keeps the personal dashboard',async t=>{
  const hub=await trial(t);
  const person=applicant('Casey');
  const {id,cookie,path}=await enrol(hub,person);
  const other=await enrol(hub,applicant('Jo'));
  const signIn=pass=>hub.post('/login',{email:person.email,password:pass});
  const owner=await hub.post('/owner/login',{key:hub.ownerKey()});
  const desk=owner.headers.get('set-cookie').split(';')[0];
  const verified={id,verified:'yes'};
  assert.equal((await hub.post('/owner/reset',verified,cookie)).status,403);
  assert.equal((await hub.post('/owner/suspend',{id},desk)).status,303);
  assert.equal((await hub.get(path,cookie)).status,404);
  assert.equal((await signIn(password)).status,401);
  assert.equal((await hub.post('/owner/reset',verified,desk)).status,409);
  assert.equal((await hub.post('/owner/resume',{id},desk)).status,400);
  assert.equal((await hub.post('/owner/resume',verified,desk)).status,303);
  assert.equal((await hub.get(path,cookie)).status,404);
  const fresh=(await signIn(password)).headers.get('set-cookie').split(';')[0];
  assert.equal((await hub.post('/owner/reset',{id},desk)).status,400);
  const reset=await hub.post('/owner/reset',verified,desk);
  const code=(await reset.text()).match(/<code>([a-f0-9]{48})<\/code>/)[1];
  assert.equal((await hub.get(path,fresh)).status,404);
  assert.equal((await signIn(password)).status,401);
  const replacement='New fictional password';
  assert.equal((await hub.post('/activate',{code,password:replacement})).status,303);
  assert.equal((await hub.post('/activate',{code,password})).status,403);
  assert.equal((await signIn(password)).status,401);
  assert.equal((await signIn(replacement)).headers.get('location'),path);
  assert.equal((await hub.get(other.path,other.cookie)).status,200);
});

test('a suspended practitioner can return without ever re-enabling the old password',async t=>{
  const hub=await trial(t);
  const person=applicant('Jordan');
  const {id,path,cookie}=await enrol(hub,person);
  const desk=(await hub.post('/owner/login',{key:hub.ownerKey()})).headers.get('set-cookie').split(';')[0];
  const verified={id,verified:'yes'};
  const login=pass=>hub.post('/login',{email:person.email,password:pass});
  assert.equal((await hub.get(path,cookie)).headers.get('refresh'),'900; url=/login');
  hub.advance(4);
  assert.equal((await hub.get(path,cookie)).headers.get('refresh'),'660; url=/login');
  assert.equal((await hub.post('/owner/replace',verified,desk)).status,409);
  await hub.post('/owner/suspend',{id},desk);
  assert.equal((await hub.post('/owner/replace',verified,cookie)).status,403);
  assert.equal((await hub.post('/owner/replace',{id},desk)).status,400);
  const response=await hub.post('/owner/replace',verified,desk);
  assert.equal(response.status,200);
  const code=(await response.text()).match(/<code>([a-f0-9]{48})<\/code>/)[1];
  assert.equal((await login(password)).status,401);
  assert.equal((await hub.post('/owner/resume',verified,desk)).status,409);
  const next='Replacement for fictional trial';
  assert.equal((await hub.post('/activate',{code,password:next})).status,303);
  assert.equal((await hub.get(path,cookie)).status,404);
  assert.equal((await login(password)).status,401);
  assert.equal((await login(next)).headers.get('location'),path);
});

test('backup review expires, can be dismissed and cannot replace a newer applicant',async t=>{
  const hub=await trial(t);
  const login=await hub.post('/owner/login',{key:hub.ownerKey()});
  const desk=login.headers.get('set-cookie').split(';')[0];
  const person=applicant('Jules');
  async function review() {
    assert.equal(hub.reviewBackup(()=>[{...person,id:'a'.repeat(24)}]),1);
    const html=await (await hub.get('/owner',desk)).text();
    return {choice:html.match(/name="choice" value="([a-f0-9]+)"/)[1],verified:'yes'};
  }
  const expired=await review();
  hub.advance(5);
  assert.equal((await hub.post('/owner/recover',expired,desk)).status,409);
  const dismissed=await review();
  await hub.post('/owner/dismiss',{},desk);
  assert.equal((await hub.post('/owner/recover',dismissed,desk)).status,409);
  const stale=await review();
  await hub.post('/request',{...person,practice:'New Practice'});
  assert.equal((await hub.post('/owner/recover',stale,desk)).status,409);
  assert.equal(hub.list().length,1);
  assert.equal(hub.list()[0].practice,'New Practice');
});
