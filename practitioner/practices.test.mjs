// These checks exercise the existing local trial service separately. No service code
// or invitation ever goes into the Squarespace page.
import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { mkdtempSync, rmdirSync, unlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { accountService } from '../backend/accounts.mjs';
import { proofDigest } from '../backend/practitioners.mjs';

const randomCode = () => randomBytes(32).toString('hex');

function createPractice(practice, recipient) {
  const code = randomCode();
  const membership = practice + '-1';
  return {
    owner: { id: practice + '-owner', password: randomCode() },
    practitioner: { id: recipient, password: randomCode() },
    code,
    record: {
      type: 'individual', name: recipient, registration: 'fictional-' + recipient,
      registered: true, membership, practice, until: 86400000, codeUntil: 600000,
      digest: proofDigest(code)
    }
  };
}

function signIn(service, credentials) {
  const login = service.handle(null, 'login', credentials);
  assert.equal(login.status, 200);
  return (action, body) => service.handle(login.body.token, action, body);
}

function approveSample(service, example) {
  const owner = signIn(service, example.owner);
  const practitioner = signIn(service, example.practitioner);
  const recipient = example.practitioner.id;
  // The individual must be verified before appearing in a patient's review.
  assert.equal(owner('review', { recipient }).status, 404);
  assert.equal(practitioner('verify', { code: example.code }).status, 200);
  const review = owner('review', { recipient });
  assert.equal(review.body.practice, example.record.practice);
  const { report, practice, membership, purpose } = review.body;
  const result = owner('create', {
    recipient, practice, membership, report, purpose, hours: 1, approved: true, alerts: true
  });
  assert.equal(result.status, 200);
  return { owner, practitioner, invitation: { link: result.body.link } };
}

test('two independently verified practices can only open their own approved copies', t => {
  const examples = [createPractice('fern', 'sam'), createPractice('elm', 'lee')];
  const folder = mkdtempSync(join(tmpdir(), 'fictional-practices-'));
  const path = join(folder, 'test.sqlite');
  const service = accountService({
    path, key: randomBytes(32), now: () => 10,
    directory: new Map(examples.map(item => [item.practitioner.id, item.record])),
    accounts: examples.flatMap(item => [
      { ...item.owner, role: 'owner' }, { ...item.practitioner, role: 'practitioner' }
    ])
  });
  t.after(() => {
    service.close();
    unlinkSync(path);
    rmdirSync(folder);
  });

  const fern = approveSample(service, examples[0]);
  const elm = approveSample(service, examples[1]);
  for (const [own, other] of [[fern, elm], [elm, fern]]) {
    assert.equal(own.practitioner('open', own.invitation).status, 200);
    const denied = other.practitioner('open', own.invitation);
    assert.deepEqual(denied, { status: 404, body: { error: 'Unavailable' } });
    for (const action of ['consent', 'history', 'replace', 'revoke']) {
      assert.equal(other.owner(action, own.invitation).status, 404);
    }
    assert.deepEqual(own.owner('history', own.invitation).body.events, ['approved', 'opened']);
  }
  assert.equal(fern.owner('revoke', fern.invitation).status, 200);
  assert.equal(fern.practitioner('open', fern.invitation).status, 404);
  assert.equal(elm.practitioner('open', elm.invitation).status, 200);
});
