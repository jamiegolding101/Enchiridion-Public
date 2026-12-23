import test from 'node:test';
import assert from 'node:assert/strict';
import { createSharing } from './sharing.mjs';

const approval = {
  approved: true, practice: 'fern', recipient: 'sam', hours: 1,
  membership: 'fern-1', purpose: 'Appointment preparation', alerts: true,
  report: 'Fictional Sam walked by the river.'
};
const person = { verified: true, registration: 'fictional', membership: 'fern-1', name: 'Sam Reed', type: 'individual', practice: 'fern' };

function fixture() {
  const directory = new Map([['sam', person]]);
  const sessions = new Map([
    ['author', { id: 'alex', role: 'owner' }],
    ['other', { id: 'jo', role: 'owner' }],
    ['reader', { id: 'sam', role: 'practitioner' }],
    ['colleague', { id: 'pat', role: 'practitioner' }]
  ]);
  let time = 0;
  const request = createSharing({ directory, sessions, now: () => time });
  const approved = request('author', 'create', approval);
  assert.equal(approved.status, 200);
  const invitation = { link: approved.body.link };
  return { request, invitation, directory, sessions, setTime(value) { time = value; } };
}

test('only the approved sample, person, practice and supported duration are accepted', () => {
  const { request, directory } = fixture();
  for (const change of [
    { report: 'A different copy' }, { hours: 0 }, { approved: false }, { approved: 'true' },
    { practice: 'other' }, { recipient: 'other' }, { verified: true }, { owner: 'alex' }
  ]) {
    assert.ok(request('author', 'create', { ...approval, ...change }).status >= 400);
  }
  directory.set('sam', { ...person, type: 'mailbox' });
  assert.equal(request('author', 'create', approval).status, 404);
  assert.equal(request('reader', 'create', approval).status, 404);
});

test('possession of the address never grants identity or management rights', () => {
  const { request, invitation, sessions } = fixture();
  for (const token of ['author', 'other', 'colleague']) {
    assert.deepEqual(request(token, 'open', invitation), request(token, 'open', { link: 'missing' }));
  }
  for (const action of ['history', 'replace', 'revoke']) {
    for (const token of ['reader', 'other']) assert.equal(request(token, action, invitation).status, 404);
  }
  assert.equal(request('reader', 'open', { ...invitation, verified: true }).status, 400);
  assert.equal(request('reader', 'open', { link: invitation.link + '?extra' }).status, 404);
  assert.equal(request('reader', 'open', invitation).body.report, approval.report);
  sessions.delete('reader');
  assert.equal(request('reader', 'open', invitation).status, 401);
});

test('replacement preserves the exact deadline and expired access stays closed', () => {
  const { request, invitation, setTime } = fixture();
  setTime(3599999);
  const replacement = request('author', 'replace', invitation);
  assert.equal(replacement.body.expires, 3600000);
  const current = { link: replacement.body.link };
  assert.equal(request('reader', 'open', invitation).status, 404);
  assert.equal(request('reader', 'open', current).status, 200);
  setTime(3600000);
  assert.equal(request('reader', 'open', current).status, 404);
  setTime(1);
  assert.equal(request('author', 'replace', current).status, 404);
  assert.deepEqual(request('author', 'history', current).body.events, ['approved', 'replaced', 'opened', 'expired']);
});

test('outages pause reads and allow owners to revoke', () => {
  const { directory, request, invitation } = fixture();
  directory.delete('sam');
  assert.equal(request('reader', 'open', invitation).status, 404);
  directory.set('sam', person);
  assert.equal(request('reader', 'open', invitation).status, 200);
  directory.delete('sam');
  assert.equal(request('author', 'revoke', invitation).status, 200);
  directory.set('sam', person);
  assert.equal(request('reader', 'open', invitation).status, 404);
  assert.equal(request('author', 'replace', invitation).status, 404);
});

test('observed loss of verification or membership permanently ends this approval', () => {
  for (const change of [{ verified: false }, { practice: 'elm' }, { type: 'mailbox' }]) {
    const { directory, request, invitation } = fixture();
    directory.set('sam', { ...person, ...change });
    assert.equal(request('reader', 'open', invitation).status, 404);
    directory.set('sam', person);
    assert.equal(request('reader', 'open', invitation).status, 404);
    assert.deepEqual(request('author', 'history', invitation).body.events, ['approved', 'membership-ended']);
  }
});
