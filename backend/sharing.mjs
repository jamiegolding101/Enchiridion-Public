import { randomUUID } from 'node:crypto';
import { createServer } from 'node:https';
import { planView, simulatePlan } from './fern-plan.mjs';
import { visitAction } from './fern-visit.mjs';
import { chatWork } from './fern-chatgpt.mjs';

const invitationPrefix = 'https://share.equinoxandsolstice.com.au/r/';
const unavailable = status => ({ status, body: { error: 'Unavailable' } });
const success = body => ({ status: 200, body });

// The original phone-to-phone checks accept only this one reviewed fictional copy.
const sample = 'Fictional Sam walked by the river.';
function exactFields(body, fields) {
  return body && typeof body === 'object' && !Array.isArray(body)
    && Object.keys(body).length === fields.length && fields.every(key => Object.hasOwn(body, key));
}

// Identity and practice records come from the host, never from claims in the request.
export function createSharing({ sessions, directory, now = Date.now, grants = new Map(), clock = { latest: 0 }, fern }) {

  function newLink(grant) {
    const link = invitationPrefix + randomUUID();
    // The browser never receives an invitation URL. A new invitation also retires the old inbox row.
    if (fern) grant.row = randomUUID();
    grants.set(link, grant);
    return success({ link, expires: grant.expires });
  }

  function review(body) {
    if (!exactFields(body, ['recipient'])) return unavailable(400);
    const person = directory.get(body.recipient);
    if (!person?.verified || person.type !== 'individual') return unavailable(404);
    return success({ name: person.name, membership: person.membership, practice: person.practice,
      ...(fern ? {} : { report: sample }), purpose: 'Appointment preparation' });
  }

  function approve(owner, body, time) {
    const duration = fern ? 'minutes' : 'hours';
    if (!exactFields(body, ['recipient', 'practice', 'approved', duration, 'report', 'membership', 'purpose', 'alerts'])
        || typeof body.alerts !== 'boolean' || body.purpose !== 'Appointment preparation' || body.approved !== true)
      return unavailable(400);
    if (fern) {
      // Only the two exact Android-generated examples for this patient can leave the test app.
      const allowedMinutes = fern.wifi ? [5, 15, 60] : [5];
      if (!allowedMinutes.includes(body.minutes) || body.recipient !== 'sam' || body.practice !== 'fern'
          || !fern.patients.get(owner)?.copies.includes(body.report) || !(time < fern.deadline))
        return unavailable(400);
    } else if (body.report !== sample || ![1, 24, 168].includes(body.hours)) return unavailable(400);
    const person = directory.get(body.recipient);
    if (!person?.verified || person.type !== 'individual' || person.practice !== body.practice
        || !person.membership || person.membership !== body.membership)
      return unavailable(404);
    return newLink({
      version: 1, approvedAt: time, purpose: body.purpose, alerts: body.alerts,
      membership: person.membership, name: person.name, registration: person.registration,
      owner, recipient: body.recipient, practice: body.practice, report: body.report,
      expires: fern ? Math.min(time + body.minutes * 60000, fern.deadline) : time + body.hours * 3600000,
      events: ['approved'], ended: false
    });
  }

  // Keep at most one pending notice per approval. A newer event receives a
  // new ID so acknowledging an earlier notice cannot hide it.
  function notify(grant, kind) {
    if (grant.alerts) grant.notice = { id: randomUUID(), kind, at: clock.latest };
  }

  function endAccess(grant, reason) {
    notify(grant, reason);
    grant.events.push(reason);
    grant.ended = true;
    delete grant.visit;
    delete grant.report;
  }

  function currentMember(grant) {
    const person = directory.get(grant.recipient);
    if (!person) return false;
    if (!person.verified || person.type !== 'individual' || person.practice !== grant.practice
        || !grant.membership || person.membership !== grant.membership
        || person.name !== grant.name || person.registration !== grant.registration) {
      endAccess(grant, 'membership-ended');
      return false;
    }
    return true;
  }

  // Private adapter for the paired computer only. Listing never reads a report
  // or records an opening. Opening follows the normal access checks below.
  function available(actor, time) {
    const rows = [];
    for (const grant of grants.values()) {
      if (grant.ended || grant.recipient !== actor.id || grant.practice !== 'fern') continue;
      if (time >= grant.expires) {
        endAccess(grant, 'expired');
        continue;
      }
      const patient = fern.patients.get(grant.owner);
      if (patient && grant.row && currentMember(grant))
        rows.push({ id: grant.row, name: patient.name, expires: grant.expires });
    }
    return success({ rows });
  }

  // Only the isolated trial can simulate a payment. This never creates a grant.
  function practicePlan(actor, body, time) {
    const person = directory.get(actor.id);
    if (actor.role !== 'practitioner' || actor.id !== 'sam' || !person?.verified || person.practice !== 'fern')
      return unavailable(404);
    const plan = clock.fernPlan ??= {state:'free', version:0};
    if (!exactFields(body, [])) {
      if (!exactFields(body, ['choice','version']) || !simulatePlan(plan, body, time)) return unavailable(409);
      if (!planView(plan,time).dashboard) {
        for (const grant of grants.values()) {
          if (!grant.visit) continue;
          grant.visit.compare = false;
          if (grant.visit.goal) grant.visit.goal.progress = false;
          grant.visit.revision++;
        }
      }
    }
    return success(planView(plan, time));
  }

  function appointment(actor, body, time, internal = false) {
    const owner = actor.role === 'owner';
    const key = owner ? 'link' : 'id';
    const fields = body?.choice === 'status' ? [key,'choice'] : [key,'choice','revision'];
    if ((internal ? owner : !exactFields(body,fields)) || typeof body[key] !== 'string') return unavailable(400);
    const grant = owner ? grants.get(body.link) : [...grants.values()].find(item => item.row === body.id);
    if (!grant || grant.ended || grant.practice !== 'fern' || grant.recipient !== 'sam') return unavailable(404);
    const matched = owner ? actor.id === grant.owner :
      actor.role === 'practitioner' && actor.id === grant.recipient;
    if (!matched)
      return unavailable(404);
    if (time >= grant.expires) {
      endAccess(grant,'expired');
      return unavailable(404);
    }
    if (!currentMember(grant)) return unavailable(404);
    if (!owner && !grant.events.includes('opened')) return unavailable(404);
    if (internal) {
      const result = chatWork(grant,body,time);
      return result ? success(result) : unavailable(409);
    }
    const dashboard = planView(clock.fernPlan ?? {state:'free'}, time).dashboard;
    const result = visitAction(grant,owner,body,dashboard,time);
    return result ? success(result) : unavailable(409);
  }

  // No asynchronous work between a permission check and the associated state change.
  return function handle(token, action, body) {
    const actor = sessions.get(token);
    if (!actor) return unavailable(401);
    const latestTime = clock.latest = Math.max(clock.latest, now());
    if (fern && (action === 'plan' || action === 'visit' || action === 'chatWork')) {
      if (latestTime >= fern.deadline) return unavailable(404);
      return action === 'plan' ? practicePlan(actor,body,latestTime)
        : appointment(actor,body,latestTime,action === 'chatWork');
    }
    if (fern && (action === 'available' || action === 'readRow')) {
      if (actor.role !== 'practitioner' || actor.id !== 'sam' || latestTime >= fern.deadline) return unavailable(404);
      if (action === 'available') return exactFields(body, []) ? available(actor, latestTime) : unavailable(400);
      if (!exactFields(body, ['id']) || typeof body.id !== 'string') return unavailable(400);
      const item = [...grants.entries()].find(([, grant]) => grant.row === body.id);
      if (!item) return unavailable(404);
      action = 'open';
      body = { link: item[0] };
    }
    if (action === 'inbox' || action === 'ack') {
      if (actor.role !== 'owner') return unavailable(404);
      if (!exactFields(body, action === 'ack' ? ['id'] : [])) return unavailable(400);
      const notices = [];
      for (const entry of grants.values()) {
        if (entry.owner !== actor.id) continue;
        if (!entry.ended && latestTime >= entry.expires) endAccess(entry, 'expired');
        if (action === 'ack' && entry.notice && entry.notice.id === body.id) {
          delete entry.notice;
          return success({ read: true });
        }
        if (entry.notice) notices.push(entry.notice);
      }
      if (action === 'ack') return unavailable(404);
      return success({ notices: notices.sort((a, b) => b.at - a.at).slice(0, 20) });
    }
    if (action === 'review') return actor.role === 'owner' ? review(body) : unavailable(404);
    if (action === 'create') {
      if (actor.role !== 'owner') return unavailable(404);
      return approve(actor.id, body, latestTime);
    }
    if (!exactFields(body, action === 'alerts' ? ['link', 'enabled'] : ['link'])) return unavailable(400);
    const grant = grants.get(body.link);
    if (!grant) return unavailable(404);
    const owner = actor.role === 'owner' && actor.id === grant.owner;
    const recipient = actor.role === 'practitioner' && actor.id === grant.recipient;
    if (action === 'open' ? !recipient : !owner) return unavailable(404);

    if (!grant.ended && latestTime >= grant.expires) endAccess(grant, 'expired');
    if (action === 'consent') return success({
      name: grant.name, practice: grant.practice, purpose: grant.purpose, approvedAt: grant.approvedAt,
      expires: grant.expires, alerts: grant.alerts, ended: grant.ended, version: grant.version
    });
    if (action === 'history') return success({ events: [...grant.events] });
    if (grant.ended) return unavailable(404);
    if (action === 'alerts') {
      if (typeof body.enabled !== 'boolean') return unavailable(400);
      grant.alerts = body.enabled;
      if (!grant.alerts) delete grant.notice;
      return success({ alerts: grant.alerts });
    }
    // Owners can still revoke while the practice directory is unavailable.
    if (action === 'revoke') {
      endAccess(grant, 'revoked');
      return success({ ended: true });
    }

    if (!currentMember(grant)) return unavailable(404);
    if (action === 'replace') {
      grants.delete(body.link);
      delete grant.visit;
      grant.events.push('replaced');
      return newLink(grant);
    }
    if (action !== 'open') return unavailable(404);
    grant.events.push('opened');
    notify(grant, 'opened');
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
    const route = /^\/v1\/(verify|consent|alerts|inbox|ack|review|recover|login|logout|create|open|replace|history|revoke)$/.exec(request.url);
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
