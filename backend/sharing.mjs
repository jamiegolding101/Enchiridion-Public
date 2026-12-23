import { randomUUID } from 'node:crypto';
import { createServer } from 'node:https';

const invitationPrefix = 'https://share.equinoxandsolstice.com.au/r/';
const unavailable = status => ({ status, body: { error: 'Unavailable' } });
const success = body => ({ status: 200, body });

// This prototype deliberately accepts only one reviewed fictional copy.
const sample = 'Fictional Sam walked by the river.';
function exactFields(body, fields) {
  return body && typeof body === 'object' && !Array.isArray(body)
    && Object.keys(body).length === fields.length && fields.every(key => Object.hasOwn(body, key));
}

// Identity and practice records come from the host, never from claims in the request.
export function createSharing({ sessions, directory, now = Date.now, grants = new Map(), clock = { latest: 0 } }) {

  function newLink(grant) {
    const link = invitationPrefix + randomUUID();
    grants.set(link, grant);
    return success({ link, expires: grant.expires });
  }

  function approve(owner, body, time) {
    if (!exactFields(body, ['recipient', 'practice', 'approved', 'hours', 'report'])
        || body.approved !== true || body.report !== sample || ![1, 24, 168].includes(body.hours))
      return unavailable(400);
    const person = directory.get(body.recipient);
    if (!person?.verified || person.type !== 'individual' || person.practice !== body.practice)
      return unavailable(404);
    return newLink({
      owner, recipient: body.recipient, practice: body.practice, report: body.report,
      expires: time + body.hours * 3600000, events: ['approved'], ended: false
    });
  }

  function endAccess(grant, reason) {
    grant.events.push(reason);
    grant.ended = true;
    delete grant.report;
  }

  // No asynchronous work between a permission check and the associated state change.
  return function handle(token, action, body) {
    const actor = sessions.get(token);
    if (!actor) return unavailable(401);
    const latestTime = clock.latest = Math.max(clock.latest, now());
    if (action === 'create') {
      if (actor.role !== 'owner') return unavailable(404);
      return approve(actor.id, body, latestTime);
    }
    if (!exactFields(body, ['link'])) return unavailable(400);
    const grant = grants.get(body.link);
    if (!grant) return unavailable(404);
    const owner = actor.role === 'owner' && actor.id === grant.owner;
    const recipient = actor.role === 'practitioner' && actor.id === grant.recipient;
    if (action === 'open' ? !recipient : !owner) return unavailable(404);

    if (!grant.ended && latestTime >= grant.expires) endAccess(grant, 'expired');
    if (action === 'history') return success({ events: [...grant.events] });
    if (grant.ended) return unavailable(404);
    // Owners can still revoke while the practice directory is unavailable.
    if (action === 'revoke') {
      endAccess(grant, 'revoked');
      return success({ ended: true });
    }

    const person = directory.get(grant.recipient);
    if (!person) return unavailable(404);
    if (!person.verified || person.type !== 'individual' || person.practice !== grant.practice) {
      endAccess(grant, 'membership-ended');
      return unavailable(404);
    }
    if (action === 'replace') {
      grants.delete(body.link);
      grant.events.push('replaced');
      return newLink(grant);
    }
    if (action !== 'open') return unavailable(404);
    grant.events.push('opened');
    return success({ report: grant.report });
  };
}

// Bind to loopback in the test runner. Never record request bodies or credentials.
export function sharingServer(tls, handle) {
  return createServer({ ...tls, minVersion: 'TLSv1.2', requestTimeout: 10000 }, async (request, response) => {
    function send({ status, body }) {
      response.writeHead(status, {
        'Content-Type': 'application/json', 'Cache-Control': 'no-store', Connection: 'close'
      });
      response.end(JSON.stringify(body));
    }
    const route = /^\/v1\/(recover|login|logout|create|open|replace|history|revoke)$/.exec(request.url);
    if (!route || request.method !== 'POST') return send(unavailable(404));
    if (request.headers['content-type'] !== 'application/json') return send(unavailable(415));
    const credentials = /^Bearer ([a-f0-9]{64})$/.exec(request.headers.authorization ?? '');
    if (!credentials && !['login', 'recover'].includes(route[1])) return send(unavailable(401));
    let body;
    try {
      const chunks = [];
      let size = 0;
      for await (const chunk of request) {
        size += chunk.length;
        if (size > 4096) return send(unavailable(413));
        chunks.push(chunk);
      }
      body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    } catch {
      return send(unavailable(400));
    }
    try {
      send(handle(credentials?.[1], route[1], body));
    } catch {
      // Never acknowledge a change if its storage transaction failed.
      send(unavailable(503));
    }
  });
}
