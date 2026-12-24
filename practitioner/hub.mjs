// Local, fictional rehearsal only. This server has no report, upload, email or payment endpoint.
// An operator at the console reviews applicants. Browsers cannot grant their own access.
import {recoveryProfiles} from './hub-backup.mjs';
import {ownerDesk} from './hub-owner.mjs';
import {localStore} from './hub-store.mjs';
import {join} from 'node:path';
import {createServer} from 'node:http';
import {randomBytes, scryptSync, timingSafeEqual, createHash} from 'node:crypto';
import {fileURLToPath} from 'node:url';
import {createInterface} from 'node:readline';
import {readFileSync} from 'node:fs';

const secret = () => randomBytes(24).toString('hex');
const digest = value => createHash('sha256').update(value).digest('hex');
const derive = (password, salt) => scryptSync(password, salt, 32, {N:32768, r:8, p:3, maxmem:64*1024*1024});
const minute = 60000;
const css = readFileSync(new URL('hub.css', import.meta.url));
const escape = text => text.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');

function page(title, body) {
  return `<!doctype html><html lang="en-AU"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
  <title>${escape(title)} · Enchiridion</title><link rel="stylesheet" href="/hub.css">
  <header><a href="/">✦ &nbsp; Enchiridion</a><span>Private rehearsal</span></header>
  <main><small>PRACTITIONER HUB</small><h1>${escape(title)}</h1>${body}</main>
  <footer>Equinox &amp; Solstice Health &amp; Wellness · Australia<br>Fictional details only. Local accounts may persist on this computer. Sign out when finished.</footer></html>`;
}
const home = () => page('Meet with a patient', `<p>Each practitioner has their own sign-in. Patients choose what to share with you in person.</p>
  <div class="grid"><section><h2>Practitioner sign-in</h2><p>Open your own appointment guide. No shared practice account is needed.</p>
  <a class="action" href="/login">Sign in</a></section>
  <section><h2>New practitioner?</h2><p>Request an individual page. The owner must check and approve your request.</p>
  <a class="action secondary" href="/request">Request access</a></section></div>
  <aside><b>Patient-controlled handoff</b><p>The patient can send a protected PDF directly to your device. This hub never asks for the file, the PDF password or journal access.</p></aside>
  <details><summary>Already approved?</summary><p>Use your separate one-time code to set your own sign-in password.</p><a href="/activate">Activate your page</a></details>`);

const fields = {
  request:[['name','Practitioner name'],['practice','Practice name'],['email','Work email','email']],
  activate:[['code','One-time approval code','password'],['password','New sign-in password (16–128 characters)','password']],
  login:[['email','Work email','email'],['password','Sign-in password','password']]
};
const titles = {request:'Request access', activate:'Activate your page', login:'Sign in'};
function form(kind, notice='') {
  const controls = fields[kind].map(([name,label,type='text']) =>
    `<label>${label}<input required name="${name}" type="${type}" maxlength="128" autocomplete="${name==='password'?(kind==='login'?'current-password':'new-password'):'off'}"></label>`).join('');
  return page(titles[kind], `${notice ? '<aside role="alert">'+notice+'</aside>':''}
    <p>${kind==='request'?'Use an invented name and an @example.org address. No patient details.':'Use only your fictional practitioner credentials. Never enter a report password.'}</p>
    <form action="/${kind}" method="post">${controls}<button>${titles[kind]}</button></form>
    ${kind==='login'?'<details><summary>Forgot your password?</summary><p>Ask the owner to verify your identity and issue a single-use code. Choose Activate a page to set a new password. Never give the owner your password.</p></details>':''}
    <a href="/">Return to hub</a> · <a href="/activate">Activate a page</a>`);
}
function workspace(member,until) {
  const expiry=new Date(until).toLocaleTimeString('en-AU',{hour:'numeric',minute:'2-digit',second:'2-digit'});
  return page(member.name,`<p>${escape(member.practice)} · Private practitioner dashboard</p>
  <p>Local session ends at ${expiry}. Close downloaded reports separately.</p>
  <form action="/logout" method="post"><button class="secondary">Sign out</button></form>
  <section class="visit"><small>APPOINTMENT CHECKLIST</small>
  <h2>What would you like to discuss today?</h2>
  <p>Start with the patient’s priorities. They can talk without opening a report. These ticks stay in this page and are never submitted.</p>
  <form autocomplete="off">
    <label><input type="checkbox"> Introduce yourself and confirm the practice shown above.</label>
    <label><input type="checkbox"> Agree on what to review. The patient can change their mind at any time.</label>
    <details><summary>Read together on the phone</summary>
      <p>Ask the patient to keep hold of their phone. In Enchiridion, choose <b>Menu → Prepare for appointment → Review report</b> or open a saved report draft. Let them edit privately.</p>
      <p>Choose <b>Show on this phone</b>. Only the edited text appears. <b>End review</b> returns to the editor. No file is sent.</p>
    </details>
    <details><summary>Receive a protected PDF</summary>
      <p>Explain who can access a saved copy and how long the practice keeps it. Show your receiving device name. A received file cannot be recalled.</p>
      <ol><li>After editing, the patient chooses <b>Share PDF</b>, confirms consent and sets a fresh password.</li>
      <li>With <b>Choose recipient</b>, they select an agreed transfer method and verify your device. Cancel if the name differs.</li>
      <li>Check the sender. Open the file in an approved local PDF reader. Ask for the password separately in person. If the transfer fails, offer to read together on the phone.</li></ol>
    </details>
    <h2>Before you finish</h2>
    <p>What feels accurate? What’s missing? What would be useful to revisit next time?</p>
    <label><input type="checkbox"> Agree on next steps and confirm what the practice will keep.</label>
    <label><input type="checkbox"> Close any open report and return control to the patient.</label>
    <button type="reset" class="secondary">Clear checklist</button>
  </form></section>
  <aside>There is no shared inbox. This page cannot request, store or forward a patient report. Sign-out ends the portal session only. Close the PDF reader separately.</aside>`);
}

// One browser session is tied to exactly one approved practitioner, even within the same practice.
export function createHub(now=Date.now,store) {
  const members = new Map(store?.rows), sessions = new Map();
  let latest = now();
  const time = () => latest = Math.max(latest, now());
  const byEmail = email => [...members.values()].find(row=>row.email===email);
  function removeSessions(id) {
    for (const [key,session] of sessions) if (session.id===id) sessions.delete(key);
  }
  // Write before updating the browser-facing state. A failed save must not confer access.
  function change(row,action) {
    store?.save(row,action,time());
    members.set(row.id,row);
  }
  // Keep the dashboard address but invalidate every open session on access changes.
  function manageAccess(id,action) {
    const row=members.get(id);
    if (!row) return;
    if (action==='suspend' && row.state==='active') {
      change({...row,state:'suspended'},'Suspended');
    } else if (action==='resume' && row.state==='suspended') {
      change({...row,state:'active'},'Resumed');
    } else if ((action==='reset' && row.state==='active') ||
               (action==='replace' && row.state==='suspended')) {
      // Remove the old password before issuing a single-use activation code.
      const code=secret();
      const {salt,hash,...profile}=row;
      // Reinstate a suspended person without briefly enabling their previous password.
      const event=action==='replace'?'Suspended password replaced':'Password reset issued';
      change({...profile,state:'invited',proof:digest(code),until:time()+15*minute,failures:[]},event);
      removeSessions(id);
      return code;
    } else return;
    removeSessions(id);
    return true;
  }
  const owner=ownerDesk({time,page,escape,members,approve,revoke,change,store,manageAccess});
  function approve(id) {
    const row = members.get(id);
    if (!row || !['pending','invited'].includes(row.state)) return;
    // Allocate the private page on approval, never on request. Reissuing an
    // invitation keeps the same page and invalidates the previous code.
    const dashboard=row.dashboard ?? '/practitioner/' + randomBytes(16).toString('hex');
    const code = secret();
    change({...row,dashboard,state:'invited',proof:digest(code),until:time()+15*minute},row.dashboard?'Code replaced':'Approved');
    return code;
  }
  function revoke(id) {
    if (!members.has(id)) return false;
    store?.save(members.get(id),'Removed',time(),true);
    removeSessions(id);
    return members.delete(id);
  }
  const list = () => [...members.values()].map(({id,name,practice,email,state,dashboard})=>({id,name,practice,email,state,dashboard:dashboard??null}));

  const server = createServer({requestTimeout:8000,headersTimeout:5000},async(req,res)=>{
    const host = '127.0.0.1:'+server.address().port;
    const origin = 'http://'+host;
    const headers = {'Cache-Control':'no-store','Referrer-Policy':'same-origin','X-Content-Type-Options':'nosniff',
      'Content-Security-Policy':"default-src 'none'; style-src 'self'; frame-ancestors 'none'; form-action 'self'; base-uri 'none'",
      'Cross-Origin-Resource-Policy':'same-origin','Content-Type':'text/html;charset=utf-8'};
    const send = (status,body='',extra={}) => {res.writeHead(status,{...headers,...extra});res.end(body);};
    const redirect = location => send(303,'',{Location:location});
    const denied = () => send(404,page('Page unavailable','<p>Sign in with your own approved account.</p><a href="/login">Sign in</a>'));
    try {
      if (req.headers.host!==host || !req.url || req.url.includes('?')) return send(403);
      const path=req.url;
      for (const [key,item] of sessions) if (item.until<=time()) sessions.delete(key);
      const cookie = /(?:^|; *)enhub=([a-f0-9]{48})(?:;|$)/.exec(req.headers.cookie||'')?.[1];
      const session = sessions.get(cookie);
      const member = members.get(session?.id);
      if (req.method==='GET') {
        if (path==='/owner' || path.startsWith('/owner/')) return owner.handle({path,req,send,redirect});
        if (path==='/hub.css') return send(200,css,{'Content-Type':'text/css;charset=utf-8'});
        if (path==='/') return send(200,home());
        if (['/login','/request','/activate'].includes(path)) return send(200,form(path.slice(1)));
        if (member?.state==='active' && path===member.dashboard) return send(200,workspace(member,session.until),{
          // Return to sign-in at expiry without refreshing the checklist mid-appointment.
          Refresh: Math.max(1,Math.ceil((session.until-time())/1000))+'; url=/login'
        });
        return denied();
      }
      if (req.method!=='POST' || req.headers.origin!==origin ||
          req.headers['content-type']!=='application/x-www-form-urlencoded') return send(403);
      const kind=path.slice(1);
      if (!path.startsWith('/owner/') && !['request','activate','login','logout'].includes(kind)) return denied();
      let raw='';
      req.setEncoding('utf8');
      for await (const chunk of req) {
        raw+=chunk;
        if (raw.length>2048) return send(413);
      }
      if (path.startsWith('/owner/')) return owner.handle({path,req,send,redirect,values:new URLSearchParams(raw)});
      if (kind==='logout') {
        sessions.delete(cookie);
        headers['Set-Cookie']='enhub=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0';
        return redirect('/');
      }
      const values=new URLSearchParams(raw);
      if (values.size!==fields[kind].length || fields[kind].some(([key])=>!values.get(key)||values.get(key).length>128)) return send(400);
      const email=values.get('email')?.trim().toLowerCase();
      const password=values.get('password');
      if (kind==='request') {
        const name=values.get('name').trim(), practice=values.get('practice').trim();
        const safe = value => /^[\p{L}\p{M}\d .&'’-]{2,70}$/u.test(value);
        if (!safe(name)||!safe(practice)||!/^[a-z0-9._+-]+@example\.org$/.test(email))
          return send(400,form(kind,'Use fictional details and an @example.org address.'));
        if (members.size>=100) return send(429);
        if (!byEmail(email)) {
          const id=randomBytes(12).toString('hex');
          change({id,email,name,practice,state:'pending',failures:[]},'Requested');
        }
        return send(202,page('Request received','<p>A new request requires owner verification before access. Existing accounts are unchanged. This rehearsal sends no email.</p><a href="/activate">I have an approval code</a>'));
      }
      if (kind==='activate') {
        const proof=digest(values.get('code'));
        const row=[...members.values()].find(item=>item.proof===proof && item.state==='invited' && item.until>time());
        if (!row || password.trim().length<16 || password===values.get('code'))
          return send(403,form(kind,'Check the code and choose a separate password of at least 16 characters.'));
        const salt=secret();
        const {proof:usedCode,until,...profile}=row;
        change({...profile,salt,hash:derive(password,salt),state:'active',failures:[]},'Activated');
        return redirect('/login');
      }
      const row=byEmail(email);
      const reject=()=>send(401,form('login','Check your details and approval. After several attempts wait a minute.'));
      if (row) {
        row.failures=row.failures.filter(at=>at>time()-minute);
        if (row.failures.length>=5) return reject();
      }
      const candidate=derive(password,row?.salt||'unavailable');
      if (row?.state!=='active' || !timingSafeEqual(candidate,row.hash)) {
        if (row) change({...row,failures:[...row.failures,time()]},'Sign-in failed');
        return reject();
      }
      change({...row,failures:[]},'Signed in');
      sessions.delete(cookie);
      removeSessions(row.id);
      const key=secret();
      sessions.set(key,{id:row.id,until:time()+15*minute});
      headers['Set-Cookie']='enhub='+key+'; Path=/; HttpOnly; SameSite=Strict; Max-Age=900';
      return redirect(row.dashboard);
    } catch { if (!res.headersSent) send(500); else res.destroy(); }
  });
  return {server,list,approve,revoke,ownerKey:owner.issueKey,reviewBackup:owner.reviewBackup};
}

if (process.argv[1]===fileURLToPath(import.meta.url)) {
  const folder=join(process.env.LOCALAPPDATA,'Enchiridion','PractitionerHub');
  const store=localStore(folder);
  const hub=createHub(Date.now,store);
  hub.server.once('close',()=>store.close());
  hub.server.listen(49772,'127.0.0.1',()=>{
    console.log('Private fictional hub at http://127.0.0.1:49772/ — no email or uploads.');
    console.log('Owner desk http://127.0.0.1:49772/owner   Type owner for a temporary key.');
    console.log('Fictional accounts persist in',folder);
    console.log('Owner commands: owner | review BACKUP_FOLDER_NAME | list | approve ID | revoke ID | exit. Verify identity and practice before approving.');
    const shell=createInterface({input:process.stdin,output:process.stdout});
    shell.on('line',line=>{
      const [command,id]=line.trim().split(/ +/);
      if (command==='owner') console.log('One-time owner key (5 minutes):',hub.ownerKey());
      else if (command==='review') {
        try {
          const count=hub.reviewBackup(()=>recoveryProfiles(folder,id));
          console.log(count,'missing active profiles available. Refresh the owner desk within five minutes.');
        } catch {
          console.log('Sign in to the owner desk first and check the backup folder name. No profiles imported.');
        }
      }
      else if (command==='list') console.table(hub.list());
      else if (command==='approve') {
        const code=hub.approve(id);
        if (!code) console.log('No pending request. An active account cannot be reissued.');
        else {
          const person=hub.list().find(row=>row.id===id);
          console.log('Private page ready for',person.name,'at',person.practice,person.dashboard);
          console.log('Single-use rehearsal code for the verified applicant only (15 minutes):',code);
        }
      }
      else if (command==='revoke') console.log(hub.revoke(id)?'Removed and signed out.':'No such account.');
      else if (command==='exit') shell.close();
    });
    shell.on('close',()=>hub.server.close());
  });
}
