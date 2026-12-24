import test from 'node:test';
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { startPractice, inboxServer, examples } from './service.mjs';

function fixture(t) {
  let time = 10000;
  const trial = startPractice(() => time);
  t.after(trial.close);
  const owner = trial.phone(null, 'login', trial.owners.get('maya')).body.token;
  const phone = (action, body) => trial.phone(owner, action, body);
  const verified = phone('review', {recipient:'sam'}).body;
  assert.ok(!('report' in verified));
  const {purpose, practice, membership} = verified;
  const share = (overrides = {}) => phone('create', {
    recipient:'sam', purpose, practice, membership, report:examples.get('maya').copies[0],
    minutes:5, alerts:true, approved:true, ...overrides
  });
  const pair = () => trial.web('pair', null, {code:trial.pairCode}).body.token;
  return {trial, phone, share, pair, advance: ms => time += ms};
}

test('a question-only approval never exposes metrics, and listing does not count as opening', t => {
  const {trial, phone, share, pair} = fixture(t);
  const token = pair();
  assert.ok(token);
  assert.equal(pair(), undefined);
  const rows = () => trial.web('list', token, {}).body.rows;
  assert.deepEqual(rows(), []);
  for (const invalid of [
    {approved:false}, {report:'Private writing'}, {report:examples.get('noah').copies[0]},
    {practice:'elm'}, {recipient:'colleague'}, {minutes:60}, {notes:'extra'}
  ]) assert.notEqual(share(invalid).status, 200);
  const {link} = share().body;
  const [row] = rows();
  assert.deepEqual(Object.keys(row).sort(), ['expires','id','name']);
  assert.deepEqual(phone('history',{link}).body.events, ['approved']);
  const read = () => trial.web('open',token,{id:row.id});
  assert.deepEqual(read().body, { report:examples.get('maya').copies[0] });
  assert.deepEqual(phone('history',{link}).body.events, ['approved','opened']);
  assert.equal(phone('revoke',{link}).status, 200);
  assert.equal(read().status, 404);
  assert.deepEqual(rows(), []);
});

test('replacement, exact expiry, and closing the computer session invalidate previous access', t => {
  const {trial, phone, share, pair, advance} = fixture(t);
  const token = pair();
  const rows = () => trial.web('list', token, {}).body.rows;
  const read = id => trial.web('open',token,{id});
  const {link} = share().body;
  const [first] = rows();
  advance(1000);
  assert.equal(phone('replace',{link}).status, 200);
  const [next] = rows();
  assert.notEqual(next.id, first.id);
  assert.equal(read(first.id).status, 404);
  assert.equal(read(next.id).status, 200);
  advance(299000);
  assert.equal(read(next.id).status, 404);
  assert.deepEqual(rows(), []);
  advance(200000);
  assert.equal(share().body.expires,trial.deadline);
  const [last] = rows();
  assert.equal(trial.web('end',token,{}).status, 200);
  assert.equal(read(last.id).status, 403);
});

test('pairing is limited, and invalid codes disclose no patients', t => {
  const {trial,pair} = fixture(t);
  for (let n = 0; n < 5; n++)
    assert.deepEqual(trial.web('pair',null,{code:'00000000'}),{status:403,body:{error:'Unavailable'}});
  assert.equal(pair(),undefined);
  assert.equal(trial.web('list',null,{}).status,403);
});

test('the browser adapter refuses cross-site requests and never serves a report in its markup', async t => {
  const {trial,share} = fixture(t);
  share();
  const server = inboxServer(trial, () => {});
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => server.close());
  const url = 'http://127.0.0.1:' + server.address().port;
  const page = await fetch(url);
  assert.equal(page.headers.get('cache-control'),'no-store');
  assert.match(page.headers.get('content-security-policy'),/frame-ancestors 'none'/);
  assert.doesNotMatch(await page.text(), /Maya Chen|Noah Bell|\/r\//);
  const headers = {'Content-Type':'application/json',Origin:'https://example.invalid'};
  const body = JSON.stringify({code:trial.pairCode});
  const post = async () => fetch(url+'/pair',{method:'POST', headers, body});
  assert.equal((await post()).status,403);
  headers.Origin = url;
  assert.equal((await post()).status,200);
  assert.equal((await fetch(url+'/list')).status,403);
  assert.equal((await fetch(url+'/pair?code=invalid')).status,403);
});
