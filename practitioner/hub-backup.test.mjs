import test from 'node:test';
import assert from 'node:assert/strict';
import {join,basename,dirname} from 'node:path';
import {tmpdir} from 'node:os';
import {mkdtempSync,rmSync,copyFileSync,readFileSync,writeFileSync,mkdirSync} from 'node:fs';
import {once} from 'node:events';
import {localStore} from './hub-store.mjs';
import {createHub} from './hub.mjs';
import {createBackup,rehearseRestore,recoveryProfiles} from './hub-backup.mjs';

function temporaryFolder(t) {
  const folder = mkdtempSync(join(tmpdir(),'enchiridion-hub-test-'));
  t.after(()=>rmSync(folder,{recursive:true,force:true}));
  return folder;
}

test('missing and damaged trial databases are rejected without replacing a good backup', async t=>{
  const folder = temporaryFolder(t);
  await assert.rejects(createBackup(folder));
  const store = localStore(folder);
  store.close();
  const good = await createBackup(folder);
  const before = readFileSync(good.snapshot);
  const damaged = join(folder,'damaged.sqlite');
  writeFileSync(damaged,'incomplete trial');
  assert.throws(()=>rehearseRestore(damaged,folder));
  assert.deepEqual(readFileSync(good.snapshot),before);
  assert.equal(rehearseRestore(good.snapshot,folder).accounts,0);
});

// Each run opens a fresh server and a new database connection. Only the disk file survives.
async function runHub(folder,check) {
  const store = localStore(folder);
  const hub = createHub(Date.now,store);
  hub.server.listen(0,'127.0.0.1');
  try {
    await once(hub.server,'listening');
    const origin = 'http://127.0.0.1:'+hub.server.address().port;
    const post = (path,fields,cookie="")=>fetch(origin+path,{
      method:'POST',headers:{origin,cookie,'content-type':'application/x-www-form-urlencoded'},body:new URLSearchParams(fields),redirect:'manual'
    });
    const visit = (path,cookie)=>fetch(origin+path,{headers:{cookie},redirect:'manual'});
    await check({...hub,post,visit});
  } finally {
    await new Promise(resolve=>hub.server.close(resolve));
    store.close();
  }
}

const person = {name:'Casey Example',practice:'Trial Practice',email:'casey@example.org'};
const credentials = {email:person.email,password:'Fictional local trial only'};
async function signIn(hub,path) {
  const response = await hub.post('/login',credentials);
  assert.equal(response.status,303);
  assert.equal(response.headers.get('location'),path);
  const cookie = response.headers.get('set-cookie').split(';')[0];
  assert.equal((await hub.visit(path,cookie)).status,200);
  return cookie;
}

test('restart preserves approved dashboards, drops sessions and honours revocation',async t=>{
  const folder = temporaryFolder(t);
  let path, cookie, id, ownerCookie, activeBackup;
  await runHub(folder,async hub=>{
    assert.equal((await hub.post('/request',person)).status,202);
    id = hub.list()[0].id;
  });
  await runHub(folder,async hub=>{
    assert.equal(hub.list()[0].id,id);
    assert.equal(hub.list()[0].dashboard,null);
    const owner = await hub.post('/owner/login',{key:hub.ownerKey()});
    assert.equal(owner.status,303);
    ownerCookie = owner.headers.get('set-cookie').split(';')[0];
    const approval = await hub.post('/owner/approve',{id,verified:'yes'},ownerCookie);
    assert.equal(approval.status,200);
    const code = (await approval.text()).match(/<code>([^<]+)<\/code>/)[1];
    assert.equal((await hub.post('/owner/check',{id},ownerCookie)).status,303);
    path = hub.list()[0].dashboard;
    assert.ok(path);
    assert.equal((await hub.post('/activate',{code,password:credentials.password})).status,303);
    cookie = await signIn(hub,path);
    activeBackup = await createBackup(folder);
    assert.equal(activeBackup.accounts,1);
    assert.ok(activeBackup.events>0);
    const bytes = readFileSync(activeBackup.snapshot);
    for (const secret of [credentials.password,code,cookie.split('=')[1]]) {
      assert.equal(bytes.includes(secret),false,'Usable secrets must stay out of backups');
    }
  });
  // This is a fictional snapshot in a separate test profile, never a live rollback.
  const recovered = join(folder,'isolated');
  mkdirSync(recovered);
  copyFileSync(activeBackup.snapshot,join(recovered,'rehearsal.sqlite'));
  await runHub(recovered,async hub=>{
    assert.equal((await hub.visit(path,cookie)).status,404);
    assert.equal((await hub.visit('/owner/page/'+id,ownerCookie)).status,403);
    const freshOwner = await hub.post('/owner/login',{key:hub.ownerKey()});
    const freshCookie = freshOwner.headers.get('set-cookie').split(';')[0];
    const dashboard = await hub.visit('/owner',freshCookie);
    assert.match(await dashboard.text(),/draft checked/i);
    await signIn(hub,path);
  });
  await runHub(folder,async hub=>{
    assert.equal((await hub.visit(path,cookie)).status,404);
    cookie = await signIn(hub,path);
    assert.ok(hub.revoke(id));
    assert.equal((await hub.visit(path,cookie)).status,404);
    const after = await createBackup(folder);
    assert.notEqual(after.snapshot,activeBackup.snapshot);
    assert.equal(after.accounts,0);
    assert.ok(after.events>activeBackup.events);
  });
  await runHub(folder,async hub=>{
    assert.equal((await hub.post('/login',credentials)).status,401);
    assert.equal((await hub.visit(path,cookie)).status,404);
  });
});

test('suspension and password replacement survive restarts without changing the page',async t=>{
  const folder=temporaryFolder(t);
  let id,path,code;
  async function owner(hub) {
    const login=await hub.post('/owner/login',{key:hub.ownerKey()});
    return login.headers.get('set-cookie').split(';')[0];
  }
  await runHub(folder,async hub=>{
    await hub.post('/request',person);
    id=hub.list()[0].id;
    const initial=hub.approve(id);
    path=hub.list()[0].dashboard;
    await hub.post('/activate',{code:initial,password:credentials.password});
    await signIn(hub,path);
    assert.equal((await hub.post('/owner/suspend',{id},await owner(hub))).status,303);
  });
  await runHub(folder,async hub=>{
    assert.equal(hub.list()[0].state,'suspended');
    assert.equal((await hub.post('/login',credentials)).status,401);
    const desk=await owner(hub);
    const checked={id,verified:'yes'};
    assert.equal((await hub.post('/owner/resume',checked,desk)).status,303);
    const reset=await hub.post('/owner/reset',checked,desk);
    code=(await reset.text()).match(/<code>([a-f0-9]{48})<\/code>/)[1];
  });
  await runHub(folder,async hub=>{
    assert.equal((await hub.post('/login',credentials)).status,401);
    const password='A replacement fictional password';
    assert.equal((await hub.post('/activate',{code,password})).status,303);
    const login=await hub.post('/login',{email:credentials.email,password});
    assert.equal(login.headers.get('location'),path);
    const history=await (await hub.visit('/owner',await owner(hub))).text();
    assert.match(history,/Password reset issued/);
    assert.ok(!history.includes(password) && !history.includes(code));
  });
});

test('recovery blocks known removals and transfers only a fresh pending request to a clean hub', async t=>{
  const folder=temporaryFolder(t);
  let readProfiles, oldPath, oldCookie, oldId;
  async function owner(hub) {
    const response=await hub.post('/owner/login',{key:hub.ownerKey()});
    return response.headers.get('set-cookie').split(';')[0];
  }
  await runHub(folder,async hub=>{
    await hub.post('/request',person);
    oldId=hub.list()[0].id;
    const code=hub.approve(oldId);
    await hub.post('/activate',{code,password:credentials.password});
    oldPath=hub.list()[0].dashboard;
    oldCookie=await signIn(hub,oldPath);
    await hub.post('/request',{...person,email:'pending@example.org'});
    const {snapshot}=await createBackup(folder);
    readProfiles=()=>recoveryProfiles(folder,basename(dirname(snapshot)));
    assert.deepEqual(readProfiles(),[{...person,id:oldId}]);
    assert.throws(()=>recoveryProfiles(folder,'../other'));
    assert.throws(()=>hub.reviewBackup(readProfiles));
    await owner(hub);
    assert.equal(hub.reviewBackup(readProfiles),0);
    hub.revoke(oldId);
    assert.equal(hub.reviewBackup(readProfiles),0,'Local removal blocks older snapshot');
  });
  const clean=temporaryFolder(t);
  await runHub(clean,async hub=>{
    const desk=await owner(hub);
    assert.equal(hub.reviewBackup(readProfiles),1);
    const preview=await (await hub.visit('/owner',desk)).text();
    assert.ok(!preview.includes(oldPath));
    const choice=preview.match(/name="choice" value="([a-f0-9]+)"/)[1];
    const confirm={choice,verified:'yes'};
    assert.equal((await hub.post('/owner/recover',confirm,oldCookie)).status,403);
    assert.equal((await hub.post('/owner/recover',{choice},desk)).status,400);
    assert.equal(hub.list().length,0);
    assert.equal((await hub.post('/owner/recover',confirm,desk)).status,303);
    assert.equal((await hub.post('/owner/recover',confirm,desk)).status,409);
    const [request]=hub.list();
    assert.notEqual(request.id,oldId);
    assert.equal(request.state,'pending');
    assert.equal(request.dashboard,null);
    assert.match(await (await hub.visit('/owner',desk)).text(),/Recovered as pending/);
  });
  await runHub(clean,async hub=>{
    assert.equal((await hub.post('/login',credentials)).status,401);
    assert.equal((await hub.visit(oldPath,oldCookie)).status,404);
    const code=hub.approve(hub.list()[0].id);
    assert.notEqual(hub.list()[0].dashboard,oldPath);
    assert.equal((await hub.post('/activate',{code,password:'New fictional password'})).status,303);
  });
});
