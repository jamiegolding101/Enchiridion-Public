// Direct plan protocol for the local practitioner inbox. The Android journal
// uses a separate client and credentials. Tokens stay in caller-owned memory.
import {randomBytes, createHash, timingSafeEqual, createPublicKey, verify} from 'node:crypto';

const issuer = 'https://auth.openai.com';
const resource = 'https://api.openai.com/v1';
const directScope = 'chatgpt.tokens.use.direct';
const random = () => randomBytes(32).toString('base64url');
const fail = code => { throw new PlanError(code); };

export class PlanError extends Error {
  constructor(code) { super(code); this.name = 'PlanError'; this.code = code; }
}

function equal(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  const left = Buffer.from(a), right = Buffer.from(b);
  return left.length === right.length && timingSafeEqual(left, right);
}

function validClient(value) {
  return typeof value === 'string' && value !== 'dynamic_agent_client'
    && /^[A-Za-z0-9_-]{1,256}$/.test(value);
}

export function createAuthorization({hostId, redirectUri, clientId, idTokenHint, now = Date.now()}) {
  if (!/^urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(hostId)) fail('invalid_host');
  let callback;
  try { callback = new URL(redirectUri); } catch { fail('invalid_callback'); }
  // Dynamic OSS registration currently documents only this loopback form.
  if (callback.protocol !== 'http:' || callback.hostname !== '127.0.0.1' || !callback.port
      || callback.pathname !== '/auth/callback' || callback.search || callback.hash
      || callback.username || callback.password) fail('invalid_callback');
  if (clientId !== undefined && !validClient(clientId)) fail('invalid_client');
  if (idTokenHint && !clientId) fail('invalid_client');
  const attempt = {state: random(), nonce: random(), verifier: random(), redirectUri: callback.href,
    clientId, hostId, expiresAt: now + 300_000, consumed: false};
  const url = new URL(issuer + '/api/accounts/authorize');
  const params = {
    client_id: clientId ?? 'dynamic_agent_client', ext_agent_host_id: hostId,
    response_type: 'code', redirect_uri: attempt.redirectUri,
    scope: 'openid profile email offline_access resource.invoke ' + directScope,
    resource, state: attempt.state, nonce: attempt.nonce, code_challenge_method: 'S256',
    code_challenge: createHash('sha256').update(attempt.verifier).digest('base64url')
  };
  if (!clientId) params.agent_name_hint = 'Enchiridion';
  if (idTokenHint) params.id_token_hint = idTokenHint;
  url.search = new URLSearchParams(params).toString();
  return {attempt, authorizationUrl: url.href};
}

export function validateCallback(attempt, returnedUri, now = Date.now()) {
  if (attempt.consumed || now >= attempt.expiresAt) fail('expired_attempt');
  let returned;
  try { returned = new URL(returnedUri); } catch { fail('invalid_callback'); }
  const expected = new URL(attempt.redirectUri);
  if (returned.origin !== expected.origin || returned.pathname !== expected.pathname
      || returned.username || returned.password || returned.hash) fail('invalid_callback');
  for (const key of ['state', 'code', 'client_id', 'error']) {
    if (returned.searchParams.getAll(key).length > 1) fail('invalid_callback');
  }
  if (!equal(returned.searchParams.get('state'), attempt.state)) fail('invalid_state');
  attempt.consumed = true;
  if (returned.searchParams.has('error')) fail('authorization_declined');
  const code = returned.searchParams.get('code');
  const returnedClient = returned.searchParams.get('client_id');
  const clientId = returnedClient ?? attempt.clientId;
  if (!validClient(clientId) || (attempt.clientId && clientId !== attempt.clientId)) fail('invalid_client');
  if (!code || code.length > 4096) fail('invalid_code');
  return {code, clientId};
}

export function validateIdToken(token, jwks, {clientId, nonce, subject, now = Date.now()}) {
  try {
    if (typeof token !== 'string' || token.length > 32_768) fail('invalid_identity');
    const parts = token.split('.');
    if (parts.length !== 3 || parts.some(p => !/^[A-Za-z0-9_-]+$/.test(p))) fail('invalid_identity');
    const header = JSON.parse(Buffer.from(parts[0], 'base64url').toString('utf8'));
    if (header.alg !== 'RS256' || typeof header.kid !== 'string' || header.crit) fail('invalid_identity');
    const candidates = jwks.keys.filter(k => k.kid === header.kid && k.kty === 'RSA'
      && (!k.use || k.use === 'sig') && (!k.alg || k.alg === 'RS256')
      && (!k.key_ops || k.key_ops.includes('verify')));
    if (candidates.length !== 1) fail('invalid_identity');
    const key = createPublicKey({key: candidates[0], format: 'jwk'});
    if ((key.asymmetricKeyDetails?.modulusLength ?? 0) < 2048) fail('invalid_identity');
    if (!verify('RSA-SHA256', Buffer.from(parts[0] + '.' + parts[1]), key,
      Buffer.from(parts[2], 'base64url'))) fail('invalid_identity');
    const claims = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
    const audiences = typeof claims.aud === 'string' ? [claims.aud] : claims.aud;
    const seconds = now / 1000;
    if (claims.iss !== issuer || !Array.isArray(audiences) || !audiences.includes(clientId)
        || (audiences.length > 1 && claims.azp !== clientId)
        || (claims.azp !== undefined && claims.azp !== clientId)
        || !Number.isFinite(claims.exp) || claims.exp <= seconds
        || !Number.isFinite(claims.iat) || claims.iat > seconds + 60
        || (claims.nbf !== undefined && (!Number.isFinite(claims.nbf) || claims.nbf > seconds + 60))
        || !equal(claims.nonce, nonce) || typeof claims.sub !== 'string' || !claims.sub
        || (subject !== undefined && claims.sub !== subject)) fail('invalid_identity');
    return {subject: claims.sub, issuer, email: typeof claims.email === 'string' ? claims.email : undefined};
  } catch { fail('invalid_identity'); }
}

async function request(url, init, fetchImpl) {
  try {
    return await fetchImpl(url, {...init, redirect: 'error',
      signal: init.signal ?? AbortSignal.timeout(120_000)});
  } catch { fail(init.signal?.aborted ? 'cancelled' : 'network_error'); }
}

async function json(response) {
  if (!response.ok) fail(response.status === 401 ? 'sign_in_required'
    : response.status === 403 ? 'plan_restricted' : 'provider_error');
  try { return await response.json(); } catch { fail('invalid_response'); }
}

export async function completeSignIn(attempt, returnedUri,
  {fetchImpl = fetch, now = Date.now(), subject} = {}) {
  const {code, clientId} = validateCallback(attempt, returnedUri, now);
  const response = await request(issuer + '/api/accounts/oauth/token', {
    method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'},
    body: new URLSearchParams({grant_type: 'authorization_code', client_id: clientId,
      code, code_verifier: attempt.verifier, redirect_uri: attempt.redirectUri, resource})
  }, fetchImpl);
  const tokens = await json(response);
  const scopes = typeof tokens.scope === 'string' ? tokens.scope.split(/\s+/) : [];
  if (!scopes.includes(directScope) || !scopes.includes('resource.invoke')) fail('plan_permission_required');
  if (tokens.token_type?.toLowerCase() !== 'bearer' || typeof tokens.access_token !== 'string'
      || !tokens.access_token || !Number.isFinite(tokens.expires_in) || tokens.expires_in <= 0) fail('invalid_response');
  const discovery = await json(await request(issuer + '/.well-known/openid-configuration', {}, fetchImpl));
  let jwksUri;
  try { jwksUri = new URL(discovery.jwks_uri); } catch { fail('invalid_identity'); }
  if (discovery.issuer !== issuer || jwksUri.origin !== issuer || jwksUri.username || jwksUri.password || jwksUri.hash) fail('invalid_identity');
  const jwks = await json(await request(jwksUri.href, {}, fetchImpl));
  const identity = validateIdToken(tokens.id_token, jwks, {clientId, nonce: attempt.nonce, now, subject});
  return {identity, clientId, hostId: attempt.hostId, scopes, accessToken: tokens.access_token,
    refreshToken: tokens.refresh_token, idToken: tokens.id_token, expiresAt: now + tokens.expires_in * 1000};
}

export async function listPlanModels(accessToken, {fetchImpl = fetch, signal} = {}) {
  const body = await json(await request(resource + '/models', {
    headers: {Authorization: 'Bearer ' + accessToken}, signal
  }, fetchImpl));
  if (!Array.isArray(body.models)) fail('invalid_response');
  return body.models.filter(m => m.visibility === 'list' && typeof m.slug === 'string'
    && typeof m.display_name === 'string').map(m => ({id: m.slug, name: m.display_name}));
}

export async function generateInsight({accessToken, model, prompt, signal, fetchImpl = fetch}) {
  if (typeof prompt !== 'string' || !prompt.trim() || prompt.length > 48_000
      || typeof model !== 'string' || !model) fail('invalid_selection');
  if (signal?.aborted) fail('cancelled');
  const response = await request(resource + '/responses', {
    method: 'POST', headers: {Authorization: 'Bearer ' + accessToken, 'Content-Type': 'application/json', Accept:'text/event-stream'},
    body: JSON.stringify({model, input: [{role: 'user', content: prompt}], store: false, stream: true}), signal
  }, fetchImpl);
  if (!response.ok) fail(response.status === 401 ? 'sign_in_required' : response.status === 403 ? 'plan_restricted'
    : response.status === 429 ? 'usage_unavailable' : 'provider_error');
  const format = response.headers.get('content-type')?.split(';')[0].trim().toLowerCase();
  if (!response.body || ![undefined,'text/event-stream','text/plain','application/json'].includes(format)) fail('invalid_response');
  const reader = response.body.getReader(), decoder = new TextDecoder('utf-8', {fatal: true});
  let buffer = '', completed, received = 0;
  const parts = new Map();
  let characters = 0;
  function complete(response) {
    if (completed || response?.status !== 'completed' || response.error) fail('invalid_response');
    const output = Array.isArray(response.output) ? response.output : [];
    const fullText = output.filter(item => item.type === 'message')
      .flatMap(item => Array.isArray(item.content) ? item.content : [])
      .filter(item => item.type === 'output_text' && typeof item.text === 'string').map(item => item.text).join('\n');
    // A completed event can contain just the final status. Never use the
    // accumulated pieces without a matching terminal completion event.
    const text = fullText || [...parts.keys()].sort((a,b) => a-b).map(i => parts.get(i)).join('\n');
    if (!text.trim() || text.length > 24_000) fail('invalid_response');
    completed = text;
  }
  function event(block) {
    const data = block.split('\n').filter(line => line.startsWith('data:')).map(line => line.slice(5).replace(/^ /, '')).join('\n');
    if (!data || data === '[DONE]') return;
    let value;
    try { value = JSON.parse(data); } catch { fail('invalid_response'); }
    if (['response.failed', 'response.incomplete', 'error'].includes(value.type)) {
      const code = value.response?.error?.code ?? value.error?.code ?? value.code;
      fail(['subscription_sharing_usage_limit_exceeded', 'subscription_sharing_usage_unavailable'].includes(code)
        ? 'usage_unavailable' : 'inference_failed');
    }
    if (value.type === 'response.completed') complete(value.response);
    if (value.type === 'response.output_text.delta' || value.type === 'response.output_text.done') {
      const {output_index:output = 0,content_index:index = 0} = value;
      if (completed || ![output,index].every(n => Number.isInteger(n) && n >= 0 && n < 256)) fail('invalid_response');
      const key = 256*output + index;
      const previous = parts.get(key) ?? '';
      const done = value.type.endsWith('.done');
      const part = done ? value.text : value.delta;
      if (typeof part !== 'string') fail('invalid_response');
      characters += part.length - (done ? previous.length : 0);
      if (characters > 24_000) fail('invalid_response');
      parts.set(key,done ? part : previous + part);
    }
  }
  try {
    while (true) {
      if (signal?.aborted) fail('cancelled');
      const {done, value} = await reader.read();
      if (done) break;
      received += value.byteLength;
      if (received > 2_000_000) fail('invalid_response');
      buffer += decoder.decode(value, {stream: true});
      if (format === 'application/json') continue;
      // Normalize CRLF without losing a CR split across transport chunks.
      let boundary;
      while ((boundary = buffer.search(/\r?\n\r?\n/)) >= 0) {
        const separator = buffer.slice(boundary).match(/^\r?\n\r?\n/)[0];
        event(buffer.slice(0, boundary).replace(/\r\n/g, '\n'));
        buffer = buffer.slice(boundary + separator.length);
      }
      if (buffer.length > 250_000) fail('invalid_response');
    }
    buffer += decoder.decode();
    if (format === 'application/json') {
      let response;
      try { response = JSON.parse(buffer); } catch { fail('invalid_response'); }
      complete(response);
      buffer = '';
    }
    if (buffer.trim()) fail('interrupted_stream');
    if (signal?.aborted) fail('cancelled');
    if (!completed) fail('interrupted_stream');
    return completed;
  } catch (error) {
    if (signal?.aborted) fail('cancelled');
    if (error instanceof PlanError) throw error;
    fail('interrupted_stream');
  } finally {
    await reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}
