import { randomUUID } from 'node:crypto';
import { friendlyError } from './chatgpt-account.mjs';

const success = body => ({status:200, body});
const denied = {status:409,body:{error:'Unavailable'}};

// Only the paired computer can preview a prompt and spend a single-use ticket.
// The account's credentials and the provider's raw responses stay on this computer.
export function createPreparation(account, work, now) {
  const jobs = new Map();
  let preview, closed = false;

  function cancel(id, code = 'cancelled') {
    const task = jobs.get(id);
    if (!task) return;
    jobs.delete(id);
    clearInterval(task.watch);
    task.controller.abort();
    if (!closed) work({step:'fail',id,job:task.job,reason:friendlyError({code})});
  }

  function disconnect() {
    preview = undefined;
    for (const id of jobs.keys()) cancel(id);
    account.disconnect();
  }

  async function generate({id,model,session}, job, prompt) {
    const controller = new AbortController();
    const task = {job,controller};
    const deadline = now() + 90000;
    jobs.set(id,task);
    function active() {
      if (closed || jobs.get(id) !== task) return false;
      if (now() >= deadline || account.status().session !== session
          || work({id,job,step:'check'}).status !== 200) {
        cancel(id);
        return false;
      }
      return true;
    }
    // Check again when a response arrives, even if a provider ignores abort.
    task.watch = setInterval(active,350);
    try {
      const answer = await account.send({session,model,prompt,signal:controller.signal});
      if (!active()) return;
      if (typeof answer !== 'string' || work({id,job,step:'finish',model,answer}).status !== 200)
        cancel(id,'invalid_response');
    } catch (error) {
      if (active()) cancel(id,error.code || 'unavailable');
    } finally {
      clearInterval(task.watch);
      if (jobs.get(id) === task) jobs.delete(id);
    }
  }

  async function act(body) {
    if (closed) return denied;
    const keys = Object.keys(body).sort().join(',');
    const {choice,id,model,revision,ticket} = body;
    if (keys === 'choice') {
      if (choice === 'disconnect') disconnect();
      else if (choice === 'connect') {
        try { return success({url:await account.connect()}); } catch { return denied; }
      } else if (choice !== 'account') return denied;
      const {session, ...visible} = account.status();
      return success(visible);
    }
    if (typeof id !== 'string') return denied;
    if (choice === 'cancel' && keys === 'choice,id' && jobs.has(id)) {
      cancel(id);
      return success({cancelled:true});
    }
    const state = account.status();
    if (!state.connected || jobs.has(id)) return denied;
    if (choice === 'preview' && keys === 'choice,id,model,revision' && state.models.some(m => m.id === model)) {
      const result = work({step:'preview',id,revision});
      if (result.status !== 200) return denied;
      const expires = Math.min(result.body.until, now() + 60000);
      preview = {ticket:randomUUID(),id,session:state.session,revision,model,expires};
      return success({ticket:preview.ticket,prompt:result.body.prompt,expires});
    }
    if (choice === 'send' && keys === 'choice,id,ticket' && preview && preview.id === id && preview.ticket === ticket) {
      const selected = preview;
      preview = undefined;
      if (now() >= selected.expires || state.session !== selected.session) return denied;
      const job = randomUUID();
      const result = work({step:'start',id,revision:selected.revision,job});
      if (result.status !== 200) return denied;
      void generate(selected, job, result.body.prompt);
      return success({pending:true});
    }
    return denied;
  }

  return {act, close() {closed = true; disconnect();}};
}
