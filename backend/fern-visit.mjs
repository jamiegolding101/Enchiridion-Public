// Only the fixed Fern examples can use this module. The caller must verify the
// current practitioner, practice, owner, appointment and invitation on every call.
import {prepareBrief} from './fern-preparation.mjs';
import {recordUse, stopChat} from './fern-chatgpt.mjs';

const day = 86400000;
export function preparationDeadline(visitAt, expires) {
  return Math.min(visitAt + 2 * day, expires);
}

function goalFor(owner, shorter, time, version) {
  const sleep = owner === 'maya';
  const task = sleep ? 'Note how you feel on waking' : 'Walk by the river for 10 minutes';
  const text = task + (shorter ? ' twice this week.' : ' three times this week.');
  return {text, version, review:time + 7 * day, status:shorter ? 'counter' : 'proposed', progress:false};
}

function comparisonFor(owner) {
  return owner === 'maya'
    ? '2–8 Dec · Sleep averaged 6 h 30 min on 5 of 7 nights. 9–15 Dec · 7 h on 6 of 7 nights. Up 30 min across logged nights.'
    : '2–8 Dec · Walking averaged 15 min on 4 of 7 days. 9–15 Dec · 20 min on 5 of 7 days. Up 5 min across logged days.';
}

function ownerChange(grant, visit, choice, dashboard, now) {
  const goal = visit.goal;
  // Withdrawal remains available even if the practice loses its plan.
  switch (choice) {
    case 'allowChat':
      if (visit.chatAllowed || now >= visit.until) return false;
      visit.chatAllowed = true;
      break;
    case 'stopChat':
      if (!visit.chatAllowed) return false;
      stopChat(visit);
      break;
    case 'stopAI':
      if (!visit.ai) return false;
      visit.ai = false;
      delete visit.brief;
      break;
    case 'stopComparison':
      if (!visit.compare) return false;
      visit.compare = false;
      break;
    case 'stopProgress':
      if (!goal?.progress) return false;
      goal.progress = false;
      break;
    case 'allowAI':
      if (visit.ai || now >= visit.until) return false;
      visit.ai = true;
      break;
    case 'compare':
      if (!dashboard || grant.owner === 'riley' || visit.compare || !grant.report.includes('\nSelected: ')) return false;
      visit.compare = true;
      break;
    case 'accept':
    case 'decline':
    case 'counter':
      if (!dashboard || goal?.status !== 'proposed' || now >= goal.review) return false;
      if (choice === 'counter') visit.goal = goalFor(grant.owner, true, now, goal.version + 1);
      else goal.status = choice === 'accept' ? 'agreed' : 'declined';
      break;
    case 'progress':
      if (!dashboard || goal?.status !== 'agreed' || goal.progress || now >= goal.review) return false;
      goal.progress = true;
      break;
    default: return false;
  }
  return true;
}

function practitionerChange(grant, visit, choice, dashboard, now) {
  if (choice === 'reviewChat') {
    if (!visit.chatAllowed || !visit.chatBrief || visit.pending || now >= visit.until) return false;
    visit.chatBrief.reviewed = true;
  } else if (choice === 'propose') {
    if (!dashboard || ['proposed','counter'].includes(visit.goal?.status)) return false;
    // Even another proposal with the same text needs fresh agreement and progress permission.
    visit.goal = goalFor(grant.owner, false, now, (visit.goal?.version ?? 0) + 1);
  } else if (choice === 'agree' || choice === 'pass') {
    if (!dashboard || visit.goal?.status !== 'counter' || now >= visit.goal.review) return false;
    visit.goal.status = choice === 'agree' ? 'agreed' : 'declined';
  } else {
    if (!visit.ai || now >= visit.until) return false;
    if (choice === 'review' && visit.brief) visit.brief.reviewed = true;
    else if (choice === 'priorities' || choice === 'coverage') {
      visit.brief = {text:prepareBrief(grant.report, choice), reviewed:false};
      recordUse(visit,choice,now);
    } else return false;
  }
  return true;
}

export function visitAction(grant, isOwner, command, dashboard, now) {
  const visit = grant.visit ??= {
    revision:0, ai:false, compare:false, uses:0, recent:[],
    until:preparationDeadline(grant.approvedAt,grant.expires)
  };
  const {choice, revision} = command;
  if (choice !== 'status') {
    // A concurrent request can never veto the patient's decision to stop.
    // All decisions that could increase access require the current version.
    const withdrawal = isOwner && ['stopAI','stopChat','stopComparison','stopProgress'].includes(choice);
    if (!Number.isSafeInteger(revision) || revision < 0 || revision > visit.revision) return;
    if (!withdrawal && revision !== visit.revision) return;
    const change = isOwner ? ownerChange : practitionerChange;
    if (!change(grant, visit, choice, dashboard, now)) return;
    grant.events.push('visit-' + choice);
    visit.revision++;
  }
  const ai = visit.ai && now < visit.until;
  const chatAllowed = visit.chatAllowed === true && now < visit.until;
  const result = {revision:visit.revision, dashboard, ai, uses:visit.uses, lastUse:visit.lastUse,
    summary:grant.report.includes('\nSelected: '), until:visit.until};
  result.chatAllowed = chatAllowed;
  if (grant.owner === 'riley' && result.summary) result.includesComparison = true;
  if (chatAllowed) {
    result.chatPending = Boolean(visit.pending);
    result.chatReviewed = visit.chatBrief?.reviewed ?? false;
    if (!isOwner) {
      result.chatBrief = visit.chatBrief;
      result.chatError = visit.chatError;
    }
  }
  if (isOwner) result.recent = visit.recent;
  if (isOwner || dashboard) {
    result.compare = visit.compare;
    if (visit.goal) result.goal = {...visit.goal, progress:visit.goal.progress && now < visit.goal.review};
  }
  if (!isOwner) {
    if (dashboard && visit.compare) result.comparison = comparisonFor(grant.owner);
    if (ai && visit.brief) result.brief = visit.brief;
    if (dashboard) result.proposal = goalFor(grant.owner, false, now, 1).text;
  }
  return result;
}
