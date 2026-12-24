import assert from 'node:assert/strict';
import test from 'node:test';
import { examples, startPractice } from './service.mjs';
import { planView, simulatePlan } from '../backend/fern-plan.mjs';
import { preparationDeadline } from '../backend/fern-visit.mjs';
import { discussionQuestion, prepareBrief } from '../backend/fern-preparation.mjs';

// Use the real encrypted trial service. The two roles see different identifiers
// for the same visit. Neither role gets to choose an identity in its requests.
function scenario(t, full = true) {
  let now = Date.UTC(2026,11,16,3);
  const trial = startPractice(() => now);
  t.after(trial.close);
  const browser = trial.web('pair',null,{code:trial.pairCode}).body.token;
  const web = (action,body = {}) => trial.web(action,browser,body);
  const login = id => trial.phone(null,'login',trial.owners.get(id)).body.token;
  const patient = login('maya');
  const phone = (action,body) => trial.phone(patient,action,body);
  const {practice,membership,purpose} = phone('review',{recipient:'sam'}).body;
  function approve() {
    const report = examples.get('maya').copies[full ? 1 : 0];
    const {link} = phone('create',{recipient:'sam',practice,membership,purpose,report,
      minutes:5,approved:true,alerts:true}).body;
    const [{id}] = web('list').body.rows;
    const status = () => phone('visit',{link,choice:'status'}).body;
    const owner = (choice,revision=status().revision) => phone('visit',{link,choice,revision});
    const practitioner = (choice,revision=status().revision) => web('visit',{id,choice,revision});
    const view = () => web('visit',{id,choice:'status'});
    const open = () => web('open',{id});
    return {owner,practitioner,view,status,open,id,link};
  }
  const plan = (choice,version = web('plan').body.version) => web('plan',{choice,version});
  return {trial,login,phone,web,approve,plan,advance:ms => now += ms};
}

test('the monthly rehearsal ends on the last day of February and honours a cancelled renewal', () => {
  const start = Date.UTC(2028,0,31,4);
  const end = Date.UTC(2028,1,29,4);
  const plan = {state:'free',version:0};
  assert.equal(simulatePlan(plan,{choice:'subscribe',version:0},start),true);
  assert.deepEqual(planView(plan,start),{
    state:'active',version:1,until:end,amount:1500,currency:'aud',interval:'month',dashboard:true
  });
  assert.equal(simulatePlan(plan,{choice:'cancel',version:1},start+1),true);
  assert.equal(planView(plan,end-1).dashboard,true);
  assert.equal(planView(plan,end).dashboard,false);
  assert.equal(planView(plan,end).state,'expired');
});

test('no approval means no row even after payment. Plan changes do not grant or extend access', t => {
  const {web,phone,approve,plan,advance,trial} = scenario(t);
  assert.equal(trial.web('plan',null,{}).status,403);
  assert.equal(phone('plan',{choice:'subscribe',version:0}).status,404);
  assert.equal(web('plan',{choice:'subscribe',version:0,amount:1}).status,409);
  assert.equal(plan('subscribe').body.dashboard,true);
  assert.equal(plan('subscribe',0).status,409);
  assert.deepEqual(web('list').body.rows,[]);
  const {open,view,practitioner,owner} = approve();
  assert.equal(view().status,404);
  assert.equal(open().status,200);
  assert.equal(view().body.ai,false);
  assert.equal(view().body.comparison,undefined);
  assert.equal(practitioner('propose').status,200);
  assert.equal(owner('accept').body.goal.progress,false);
  assert.equal(owner('progress').status,200);
  assert.equal(owner('compare').status,200);
  assert.ok(view().body.comparison && view().body.goal.progress);
  assert.equal(plan('cancel').body.dashboard,true);
  assert.equal(plan('refund').body.dashboard,false);
  assert.equal(open().status,200);
  assert.equal(view().body.goal,undefined);
  assert.equal(view().body.comparison,undefined);
  assert.equal(practitioner('propose').status,409);
  assert.equal(plan('subscribe').body.dashboard,true);
  assert.equal(view().body.goal.progress,false);
  assert.equal(view().body.comparison,undefined);
  assert.equal(plan('fail').body.dashboard,false);
  advance(300000);
  assert.equal(plan('subscribe').body.dashboard,true);
  assert.equal(view().status,404);
  assert.equal(open().status,404);
  advance(-120000);
  assert.equal(view().status,404);
});

test('a counter requires a new agreement, and changing a goal invalidates every previous response', t => {
  const {approve,plan,trial,login,web} = scenario(t);
  const {practitioner,owner,view,open,link,id} = approve();
  open();
  assert.equal(practitioner('propose').status,409);
  plan('subscribe');
  const first = practitioner('propose').body;
  assert.equal(first.goal.version,1);
  assert.equal(first.goal.review,Date.UTC(2026,11,23,3));
  assert.equal(trial.phone(login('noah'),'visit',{link,choice:'accept',revision:first.revision}).status,404);
  assert.equal(web('visit',{id,choice:'agree',revision:first.revision,owner:'maya'}).status,400);
  assert.equal(practitioner('accept').status,409);
  assert.equal(owner('progress').status,409);
  const next = owner('counter').body;
  assert.equal(next.goal.version,2);
  assert.match(next.goal.text,/twice/);
  assert.equal(owner('accept',first.revision).status,409);
  assert.equal(owner('progress').status,409);
  assert.equal(practitioner('agree',first.revision).status,409);
  assert.equal(practitioner('agree').body.goal.progress,false);
  assert.equal(owner('progress').body.goal.progress,true);
  assert.equal(view().body.goal.progress,true);
  assert.equal(practitioner('propose').body.goal.progress,false);
  assert.equal(owner('progress',next.revision).status,409);
  assert.equal(owner('decline').body.goal.status,'declined');
  assert.equal(owner('progress').status,409);
  assert.equal(practitioner('propose').body.goal.version,4);
  owner('counter');
  assert.equal(practitioner('pass').body.goal.status,'declined');
});

test('preparation needs its own approval, history survives withdrawal, and a report cannot borrow another permission', t => {
  const {approve,phone,plan} = scenario(t,false);
  plan('subscribe');
  const {owner,view,practitioner,open,link,status} = approve();
  open();
  assert.equal(owner('compare').status,409);
  assert.equal(practitioner('coverage').status,409);
  assert.equal(practitioner('allowAI').status,409);
  const permission = owner('allowAI').body;
  assert.equal(permission.ai,true);
  assert.equal(permission.brief,undefined);
  const coverage = practitioner('coverage').body;
  assert.match(coverage.brief.text,/Only a statement/);
  assert.doesNotMatch(coverage.brief.text,/6\/7|7 h|2026-|Selected period/);
  assert.equal(practitioner('review').body.brief.reviewed,true);
  const question = practitioner('priorities').body;
  assert.equal(question.brief.reviewed,false);
  assert.match(question.brief.text,/Which mornings/);
  assert.equal(status().uses,2);
  assert.deepEqual(status().recent.map(event => event.choice),['coverage','priorities']);
  assert.equal(view().body.recent,undefined);
  // The phone can stop a new request even if Sam just changed the revision.
  assert.equal(owner('stopAI',permission.revision).status,200);
  assert.equal(view().body.brief,undefined);
  assert.equal(practitioner('priorities').status,409);
  assert.equal(status().uses,2);
  assert.equal(owner('allowAI').status,200);
  assert.equal(view().body.brief,undefined);
  assert.equal(phone('revoke',{link}).status,200);
  assert.equal(view().status,404);
  assert.ok(phone('history',{link}).body.events.includes('visit-priorities'));
  const second = approve();
  second.open();
  assert.equal(second.view().body.ai,false);
  assert.equal(second.view().body.uses,0);
  assert.equal(second.practitioner('coverage').status,409);
});

test('the earlier limit wins and no inference or review can run after expiry', t => {
  const twoDays = 48*3600000;
  assert.equal(preparationDeadline(200,200+twoDays+1),200+twoDays);
  assert.equal(preparationDeadline(200,500),500);
  const {approve,advance} = scenario(t);
  const {practitioner,view,open,owner} = approve();
  open();
  owner('allowAI');
  advance(299999);
  const result = practitioner('coverage').body;
  assert.match(result.brief.text,/7 h · 6\/7 days/);
  advance(1);
  assert.equal(practitioner('review',result.revision).status,404);
  assert.equal(practitioner('coverage',result.revision).status,404);
  assert.equal(view().status,404);
});

test('discussion prompts depend on the selected statement and abstain on unfamiliar wording', () => {
  assert.match(discussionQuestion('I was tired after sleep.'),/mornings/);
  assert.match(discussionQuestion('Time for walks outside'),/walk you enjoy/);
  assert.equal(discussionQuestion('Painting landscapes.'),'What would you like to talk about first?');
  for (const {copies} of examples.values()) {
    assert.equal(prepareBrief(copies[0],'priorities'),prepareBrief(copies[1],'priorities'));
    assert.ok(prepareBrief(copies[0],'priorities').includes(copies[0].split('\n')[1]));
  }
});
