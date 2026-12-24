import test from 'node:test';
import assert from 'node:assert/strict';
import {generateKeyPairSync, sign, createHash} from 'node:crypto';
import {createAuthorization, validateCallback, validateIdToken, completeSignIn,
  listPlanModels, generateInsight} from '../auth/chatgpt-plan.mjs';

// Synthetic identities and local streams only. No sign-in or paid requests.
const now = Date.UTC(2026, 11, 11), hostId = 'urn:uuid:63cc388d-045a-4bed-a12a-3c0e559531a3';
const {publicKey, privateKey} = generateKeyPairSync('rsa', {modulusLength: 2048});
const jwk = {...publicKey.export({format: 'jwk'}), kid: 'synthetic', alg: 'RS256', use: 'sig'};
const jwks = {keys: [jwk]};
function begin(options = {}) {
  return createAuthorization({hostId, redirectUri: 'http://127.0.0.1:54321/auth/callback', now, ...options});
}
function callback(attempt, values = {}) {
  const url = new URL(attempt.redirectUri);
  url.search = new URLSearchParams({state: attempt.state, code: 'synthetic-code', client_id: 'oaiapp_synthetic', ...values});
  return url.href;
}
function jwt(nonce, claims = {}, header = {}) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString('base64url');
  const body = encode({alg: 'RS256', kid: 'synthetic', ...header}) + '.' + encode({
    iss: 'https://auth.openai.com', aud: 'oaiapp_synthetic', sub: 'synthetic-subject',
    nonce, iat: now / 1000 - 1, exp: now / 1000 + 3600, ...claims});
  return body + '.' + sign('RSA-SHA256', Buffer.from(body), privateKey).toString('base64url');
}
const rejected = (fn, code) => assert.throws(fn, error => error.code === code);
const rejectedAsync = (fn, code) => assert.rejects(fn, error => error.code === code);

test('first sign-in binds PKCE, nonce and host; later sign-ins retain the issued client', () => {
  const {attempt, authorizationUrl} = begin(), url = new URL(authorizationUrl);
  assert.equal(url.origin, 'https://auth.openai.com');
  assert.equal(url.searchParams.get('client_id'), 'dynamic_agent_client');
  assert.equal(url.searchParams.get('agent_name_hint'), 'Enchiridion');
  assert.equal(url.searchParams.get('ext_agent_host_id'), hostId);
  assert.equal(url.searchParams.get('nonce'), attempt.nonce);
  assert.equal(url.searchParams.get('code_challenge'), createHash('sha256').update(attempt.verifier).digest('base64url'));
  assert.notEqual(begin().attempt.state, attempt.state);
  const returning = new URL(begin({clientId: 'oaiapp_synthetic', idTokenHint: 'synthetic-hint'}).authorizationUrl);
  assert.equal(returning.searchParams.get('client_id'), 'oaiapp_synthetic');
  assert.equal(returning.searchParams.has('agent_name_hint'), false);
  assert.equal(returning.searchParams.get('id_token_hint'), 'synthetic-hint');
});

test('OSS callbacks require the documented loopback host and path', () => {
  for (const redirectUri of ['http://localhost:54321/auth/callback', 'https://127.0.0.1:54321/auth/callback',
    'http://127.0.0.1:54321/callback', 'https://example.invalid/auth/callback',
    'http://user@127.0.0.1:54321/auth/callback', 'http://127.0.0.1:54321/auth/callback?x=y']) {
    rejected(() => begin({redirectUri}), 'invalid_callback');
  }
  rejected(() => begin({hostId: 'synthetic@example.invalid'}), 'invalid_host');
  rejected(() => begin({clientId: 'dynamic_agent_client'}), 'invalid_client');
});

test('callbacks reject CSRF, duplicate parameters, altered origins, replay and expiration', () => {
  const {attempt} = begin();
  rejected(() => validateCallback(attempt, callback(attempt, {state: 'wrong'}), now), 'invalid_state');
  rejected(() => validateCallback(attempt, callback(attempt).replace(':54321', ':54322'), now), 'invalid_callback');
  rejected(() => validateCallback(attempt, callback(attempt) + '&code=another', now), 'invalid_callback');
  assert.deepEqual(validateCallback(attempt, callback(attempt), now), {code: 'synthetic-code', clientId: 'oaiapp_synthetic'});
  rejected(() => validateCallback(attempt, callback(attempt), now), 'expired_attempt');
  const expired = begin().attempt;
  rejected(() => validateCallback(expired, callback(expired), now + 300_000), 'expired_attempt');
});

test('declined consent is terminal and returning sign-in cannot switch registrations', () => {
  const {attempt} = begin();
  rejected(() => validateCallback(attempt, callback(attempt, {error: 'access_denied'}), now), 'authorization_declined');
  assert.equal(attempt.consumed, true);
  const returning = begin({clientId: 'oaiapp_selected'}).attempt;
  rejected(() => validateCallback(returning, callback(returning), now), 'invalid_client');
  const retained = begin({clientId: 'oaiapp_selected'}).attempt;
  const url = new URL(callback(retained)); url.searchParams.delete('client_id');
  assert.equal(validateCallback(retained, url.href, now).clientId, 'oaiapp_selected');
});

test('ID tokens require a valid pinned-algorithm signature, identity, nonce, audience and lifetime', () => {
  const options = {clientId: 'oaiapp_synthetic', nonce: 'nonce', now};
  assert.equal(validateIdToken(jwt('nonce'), jwks, options).subject, 'synthetic-subject');
  for (const claims of [{iss: 'https://example.invalid'}, {aud: 'other-client'}, {exp: now / 1000},
    {iat: now / 1000 + 120}, {nbf: now / 1000 + 120}, {nonce: 'other'}, {sub: ''},
    {aud: ['oaiapp_synthetic', 'another']}, {azp: 'another'}]) {
    rejected(() => validateIdToken(jwt('nonce', claims), jwks, options), 'invalid_identity');
  }
  rejected(() => validateIdToken(jwt('nonce', {}, {alg: 'none'}), jwks, options), 'invalid_identity');
  rejected(() => validateIdToken(jwt('nonce', {}, {crit: ['unknown']}), jwks, options), 'invalid_identity');
  rejected(() => validateIdToken(jwt('nonce'), {keys: [jwk, jwk]}, options), 'invalid_identity');
  rejected(() => validateIdToken(jwt('nonce'), jwks, {...options, subject: 'different-account'}), 'invalid_identity');
  const token = jwt('nonce');
  rejected(() => validateIdToken(token.slice(0, -10) + 'tamperedXX', jwks, options), 'invalid_identity');
});

test('code exchange uses the issued client and exact callback before validating discovery and identity', async () => {
  const {attempt} = begin();
  const calls = [];
  const fetchImpl = async (url, options) => {
    calls.push(url);
    assert.equal(options.redirect, 'error');
    if (url.endsWith('/oauth/token')) {
      const form = options.body;
      assert.equal(form.get('client_id'), 'oaiapp_synthetic');
      assert.equal(form.get('redirect_uri'), attempt.redirectUri);
      assert.equal(form.get('code_verifier'), attempt.verifier);
      assert.equal(form.get('resource'), 'https://api.openai.com/v1');
      assert.equal(form.has('client_secret'), false);
      return Response.json({access_token: 'synthetic-access', token_type: 'Bearer', expires_in: 3600,
        scope: 'openid resource.invoke chatgpt.tokens.use.direct', id_token: jwt(attempt.nonce)});
    }
    if (url.endsWith('/openid-configuration')) return Response.json({issuer: 'https://auth.openai.com', jwks_uri: 'https://auth.openai.com/jwks'});
    assert.equal(url, 'https://auth.openai.com/jwks'); return Response.json(jwks);
  };
  const result = await completeSignIn(attempt, callback(attempt), {fetchImpl, now});
  assert.equal(result.clientId, 'oaiapp_synthetic');
  assert.equal(result.identity.subject, 'synthetic-subject');
  assert.equal(result.expiresAt, now + 3_600_000);
  assert.equal(calls.length, 3);
});

test('identity sign-in without plan scope never enables inference', async () => {
  const {attempt} = begin();
  let calls = 0;
  await rejectedAsync(() => completeSignIn(attempt, callback(attempt), {now, fetchImpl: async () => {
    calls++; return Response.json({scope: 'openid profile email', access_token: 'synthetic-access'});
  }}), 'plan_permission_required');
  assert.equal(calls, 1);
});

test('account model catalog keeps provider order and excludes hidden entries', async () => {
  const models = await listPlanModels('synthetic-access', {fetchImpl: async (url, init) => {
    assert.equal(url, 'https://api.openai.com/v1/models');
    assert.equal(init.headers.Authorization, 'Bearer synthetic-access');
    return Response.json({models: [{slug: 'z', display_name: 'First', visibility: 'list'},
      {slug: 'hidden', display_name: 'Hidden', visibility: 'hide'},
      {slug: 'a', display_name: 'Second', visibility: 'list'}]});
  }});
  assert.deepEqual(models.map(m => m.id), ['z', 'a']);
});

const completed = text => ({type: 'response.completed', response: {status: 'completed', output: [
  {type: 'message', content: [{type: 'output_text', text}]}]}});
function stream(events, {split = false, tail = ''} = {}) {
  const encoded = new TextEncoder().encode(events.map(event => 'data: ' + JSON.stringify(event) + '\r\n\r\n').join('') + tail);
  return new Response(new ReadableStream({start(controller) {
    if (split) for (const byte of encoded) controller.enqueue(Uint8Array.of(byte));
    else controller.enqueue(encoded);
    controller.close();
  }}), {headers: {'content-type': 'text/event-stream'}});
}
const insight = (fetchImpl, extra = {}) => generateInsight({accessToken: 'synthetic-access',
  model: 'synthetic-model', prompt: 'Synthetic records only', fetchImpl, ...extra});

test('inference sends only supported parameters and handles byte-split Unicode SSE', async () => {
  const result = await insight(async (url, init) => {
    assert.equal(url, 'https://api.openai.com/v1/responses');
    assert.deepEqual(JSON.parse(init.body), {model: 'synthetic-model', input: [
      {role: 'user', content: 'Synthetic records only'}], store: false, stream: true});
    return stream([{type: 'response.output_text.delta', delta: 'partial'}, completed('Observed a pattern 🌿')], {split: true});
  });
  assert.equal(result, 'Observed a pattern 🌿');
});

test('terminal status with ordered text parts and completed JSON responses work', async () => {
  assert.equal(await insight(async () => stream([
    {type:'response.output_text.delta',content_index:1,delta:'second'},
    {type:'response.output_text.delta',content_index:0,delta:'fir'},
    {type:'response.output_text.done',content_index:0,text:'first'},
    {type:'response.completed',response:{status:'completed'}}
  ],{split:true})), 'first\nsecond');
  assert.equal(await insight(async () => Response.json(completed('Full reply').response)), 'Full reply');
  await rejectedAsync(() => insight(async () => new Response('private body',{status:403})), 'plan_restricted');
});

test('partial output, failed requests and missing terminal events never become saved insights', async () => {
  await rejectedAsync(() => insight(async () => stream([{type: 'response.output_text.delta', delta: 'partial'}])), 'interrupted_stream');
  await rejectedAsync(() => insight(async () => stream([{type: 'response.incomplete'}])), 'inference_failed');
  await rejectedAsync(() => insight(async () => stream([completed('complete')], {tail: 'data: unfinished'})), 'interrupted_stream');
  await rejectedAsync(() => insight(async () => stream([completed('')])), 'invalid_response');
  await rejectedAsync(() => insight(async () => Response.json({text: 'not an SSE response'})), 'invalid_response');
});

test('usage errors after streaming begins stop without any billable API fallback', async () => {
  let calls = 0;
  await rejectedAsync(() => insight(async () => { calls++; return stream([
    {type: 'response.output_text.delta', delta: 'partial'},
    {type: 'response.failed', response: {error: {code: 'subscription_sharing_usage_limit_exceeded'}}}
  ]); }), 'usage_unavailable');
  assert.equal(calls, 1);
});

test('cancellation discards a completed response that arrives after consent withdrawal', async () => {
  const controller = new AbortController();
  await rejectedAsync(() => insight(async () => {
    controller.abort(); return stream([completed('late reply')]);
  }, {signal: controller.signal}), 'cancelled');
  let called = false;
  await rejectedAsync(() => insight(async () => { called = true; }, {signal: controller.signal}), 'cancelled');
  assert.equal(called, false);
});

test('network and provider failures expose stable codes without leaking tokens or response bodies', async () => {
  await rejectedAsync(() => insight(async () => { throw Error('synthetic-secret-must-not-escape'); }), 'network_error');
  await rejectedAsync(() => insight(async () => new Response('sensitive body', {status: 401})), 'sign_in_required');
  await rejectedAsync(() => insight(async () => new Response('sensitive body', {status: 429})), 'usage_unavailable');
  await rejectedAsync(() => insight(async () => new Response('sensitive body', {status: 500})), 'provider_error');
});
