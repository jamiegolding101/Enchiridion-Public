// This is the only place that assembles the outgoing text. The reviewed
// fictional copy is immutable. Discard its display name and never add anything
// from the practice, goal, comparison, previous replies or patient account.
export function evidenceFor(report) {
  const [header, ...sections] = report.split('\n\nUnreadable days')[0].split('\n\n');
  const statement = header.split('\n')[1];
  const sources = ['[1] Statement · ' + statement];
  if (sections.length) sources.push('[2] ' + sections.join('\n\n'));
  return sources;
}

export function chatPrompt(report) {
  const sources = evidenceFor(report);
  return [
    'Prepare a short pre-visit discussion brief about a fictional example. Use Australian English.',
    'Use only the numbered sources below. No diagnosis, treatment, causation, risk judgement or invented detail.',
    'Write two short parts in plain text, under 110 words. Use the headings “Priority” and “Ask together”.',
    'Summarise what matters to this person, then suggest one open question. Cite [1] in the priority.',
    report.includes('Comparison period:')
      ? 'Give earlier and recent averages for sleep, exercise, mood and energy, including their units, scales and logged coverage per period [2]. Explain that averages cannot identify individual tired mornings or why they occurred.'
      : sources.length === 2
      ? 'Mention the reported average and logged coverage with [2]. Point out gaps. Individual days and exceptions cannot be inferred from this average.'
      : 'Only a statement is available. Do not invent measurements, dates or trends. Cite only [1].',
    '', ...sources
  ].join('\n');
}

export function recordUse(visit, choice, time) {
  visit.uses++;
  visit.lastUse = time;
  visit.recent.push({choice, at:time});
  if (visit.recent.length > 5) visit.recent.shift();
}

export function stopChat(visit) {
  visit.chatAllowed = false;
  delete visit.pending;
  delete visit.chatBrief;
  delete visit.chatError;
}

// Only the computer service calls this inside an authenticated vault update.
// No incoming browser request can choose a prompt, complete a job or supply text.
export function chatWork(grant, command, now) {
  const visit = grant.visit;
  if (!visit?.chatAllowed || now >= visit.until) return;
  const {step, job} = command;
  if (step === 'preview' || step === 'start') {
    if (visit.pending || command.revision !== visit.revision) return;
    if (step === 'start') {
      if (!job) return;
      visit.pending = job;
      delete visit.chatError;
      recordUse(visit,'chatgpt',now);
      grant.events.push('visit-chatgpt');
      visit.revision++;
    }
    return {prompt:chatPrompt(grant.report), until:visit.until};
  }
  if (!job || visit.pending !== job) return;
  if (step === 'check') return {active:true};
  if (step === 'finish') {
    const sources = evidenceFor(grant.report);
    const text = command.answer?.trim();
    const citations = text?.match(/\[\d+\]/g) ?? [];
    if (!text || text.length > 2400 || sources.some((_,i) => !citations.includes('[' + (i+1) + ']'))
        || citations.some(citation => !sources.some(item => item.startsWith(citation)))) return;
    visit.chatBrief = {text,sources,model:command.model,reviewed:false,at:now};
    grant.events.push('visit-chatgpt-completed');
  } else if (step === 'fail') {
    // Keep the previous reviewed draft when a subsequent generation fails.
    visit.chatError = command.reason;
    grant.events.push('visit-chatgpt-failed');
  } else return;
  delete visit.pending;
  visit.revision++;
  return {active:false};
}
