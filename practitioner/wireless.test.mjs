import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { connectedPage } from './build.mjs';
import { startPractice, examples } from './service.mjs';
import { wifiAddress, destination, phoneSession } from './wireless.mjs';

test('the Wi-Fi launcher is independent of USB and only its local inbox contains a pairing field', () => {
  for (const path of ['wifi.mjs','wireless.mjs','../Start-Fern-WiFi.cmd']) {
    const source = readFileSync(new URL(path, import.meta.url),'utf8');
    assert.doesNotMatch(source,/adb\.exe|backend\/usb|findPhone|install -r|trial\.json|\.apk/);
  }
  const html = connectedPage(true);
  assert.match(html,/data-wireless="true"/);
  assert.match(html,/id="another" hidden/);
  assert.doesNotMatch(html,/USB|<!-- CODE FORMAT -->|Maya Chen|Noah Bell|https?:\/\/(?!www.w3.org)/);
  assert.doesNotMatch(connectedPage(false),/data-wireless|id="another"/);
});

test('a code only selects one other address on the same private Wi-Fi network', () => {
  const home = '192.168.0.12';
  const config = {family:'IPv4',address:home,netmask:'255.255.255.0'};
  assert.equal(wifiAddress({'Wi-Fi':[config]}), home);
  assert.throws(() => wifiAddress({Ethernet:[config]}));
  assert.throws(() => wifiAddress({'Wi-Fi':[{...config,address:'198.51.100.12'}]}));
  assert.throws(() => wifiAddress({'Wi-Fi':[{...config,netmask:'255.255.0.0'}]}));
  assert.equal(destination(home,'00700001234'),'192.168.0.7');
  for (const code of [null,[],123,'','192.168.0.4','12345678','00000001234','01200001234','25500001234','99900001234'])
    assert.equal(destination(home,code),undefined);
});

for (const minutes of [60,15,5]) {
  test('Riley Wi-Fi access ends exactly at '+minutes+' minutes', t => {
    let now = Date.now();
    const practice = startPractice(() => now,null,true);
    t.after(practice.close);
    const phone = phoneSession(practice,'riley');
    const token = practice.web('pair',null,{code:practice.pairCode}).body.token;
    const share = {action:'share',approved:true,report:examples.get('riley').copies[1]};
    for (const invalid of [0,1,30,61,'60',null]) assert.throws(()=>phone.update({...share,minutes:invalid}));
    now += 10*60000;
    phone.update({...share,minutes});
    const [row] = practice.web('list',token,{}).body.rows;
    assert.equal(row.expires,now+minutes*60000);
    const open = () => practice.web('open',token,{id:row.id});
    now = row.expires-1;
    assert.equal(open().body.report,share.report);
    assert.equal(phone.update({action:'status'}).opened,true);
    now++;
    assert.equal(open().status,404);
    assert.deepEqual(phone.update({action:'status'}),{ended:true});
    assert.deepEqual(practice.web('list',token,{}).body.rows,[]);
  });
}

test('legacy Wi-Fi shares keep five minutes and withdrawal still ends an hour early', t => {
  const now = Date.now();
  const practice = startPractice(()=>now,null,true);
  t.after(practice.close);
  const token = practice.web('pair',null,{code:practice.pairCode}).body.token;
  const list = () => practice.web('list',token,{}).body.rows;
  const share = {action:'share',approved:true,report:examples.get('riley').copies[0]};
  const older = phoneSession(practice,'riley');
  older.update(share);
  assert.equal(list()[0].expires,now+300000);
  older.release();
  const current = phoneSession(practice,'riley');
  current.update({...share,minutes:60});
  const [{id}] = list();
  current.update({action:'withdraw'});
  assert.equal(practice.web('open',token,{id}).status,404);
});

test('staggered five-minute approvals close independently at the exact deadline', t => {
  // Replay the delay observed on the two physical phones with a controlled service clock.
  let now = Date.now();
  const practice = startPractice(() => now);
  t.after(practice.close);
  const token = practice.web('pair',null,{code:practice.pairCode}).body.token;
  const list = () => practice.web('list',token,{}).body.rows;
  const open = row => practice.web('open',token,{id:row.id});
  function approve(id) {
    const phone = phoneSession(practice,id);
    phone.update({action:'share',approved:true,report:examples.get(id).copies[1]});
    return phone;
  }
  const maya = approve('maya');
  const [first] = list();
  now += 7394;
  const riley = approve('riley');
  const second = list().find(row => row.id !== first.id);
  assert.equal(second.expires-first.expires,7394);
  now = first.expires-1;
  assert.equal(list().length,2);
  assert.equal(open(first).status,200);
  now++;
  assert.equal(open(first).status,404);
  assert.deepEqual(maya.update({action:'status'}),{ended:true});
  assert.equal(open(second).body.report,examples.get('riley').copies[1]);
  assert.equal(riley.update({action:'status'}).ended,false);
  now = second.expires;
  assert.deepEqual(list(),[]);
  assert.equal(open(second).status,404);
  assert.deepEqual(riley.update({action:'status'}),{ended:true});
});

test('each wireless session requires an exact approval and disconnect revokes only that phone', t => {
  const practice = startPractice();
  t.after(practice.close);
  const browser = practice.web('pair',null,{code:practice.pairCode}).body.token;
  const list = () => practice.web('list',browser,{}).body.rows;
  assert.throws(() => phoneSession(practice,'sam'));
  const maya = phoneSession(practice,'maya');
  const noah = phoneSession(practice,'noah');
  assert.deepEqual(list(),[]);
  const approval = {action:'share', approved:true, report:examples.get('maya').copies[0]};
  for (const invalid of [{approved:false},{report:'a real draft'},{recipient:'different'},
    {report:examples.get('noah').copies[0]},{action:'open'}]) {
    assert.throws(() => maya.update({...approval,...invalid}));
  }
  assert.deepEqual(list(),[]);
  assert.equal(maya.update(approval).opened,false);
  assert.throws(() => maya.update(approval));
  noah.update({...approval,report:examples.get('noah').copies[1]});
  const [first,second] = list();
  const open = row => practice.web('open',browser,{id:row.id});
  assert.equal(open(first).body.report,approval.report);
  assert.equal(maya.update({action:'status'}).opened,true);
  maya.release();
  assert.equal(open(first).status,404);
  assert.equal(open(second).status,200);
  assert.deepEqual(noah.update({action:'withdraw'}),{ended:true,withdrawn:true});
  assert.equal(open(second).status,404);
  noah.release();
  assert.deepEqual(list(),[]);
});
