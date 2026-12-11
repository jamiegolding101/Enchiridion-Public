// Launch a disposable Chromium profile. Only synthetic data is entered. No screenshots or content logs.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {mkdtemp,readFile,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {pathToFileURL} from 'node:url';
import {server} from '../serve.mjs';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const profile=await mkdtemp(join(tmpdir(),'enchiridion-test-'));
const app=server();await new Promise((r,j)=>app.once('error',j).listen(4873,'127.0.0.1',r));
const child=spawn(process.env.CHROME||'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',['--headless','--disable-gpu','--disable-background-networking','--no-first-run','--no-default-browser-check','--remote-debugging-port=0','--user-data-dir='+profile,'about:blank'],{stdio:'ignore'});
let ws;
try{
  let port;
  for(let n=0;n<100&&!port;n++){try{port=(await readFile(join(profile,'DevToolsActivePort'),'utf8')).split('\n')[0]}catch{await sleep(100);}}
  assert.ok(port,'Chromium debugging endpoint');const pages=await(await fetch('http://127.0.0.1:'+port+'/json/list')).json();
  ws=new WebSocket(pages.find(x=>x.type==='page').webSocketDebuggerUrl);await new Promise(r=>ws.onopen=r);
  let sequence=0;const pending=new Map();
  ws.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id);}};
  const cmd=(method,params={})=>new Promise((resolve,reject)=>{const id=++sequence;pending.set(id,m=>m.error?reject(Error(m.error.message)):resolve(m.result));ws.send(JSON.stringify({id,method,params}));});
  const run=async expression=>{const r=await cmd('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.exception?.description||'Browser script failed');return r.result.value;};
  const until=async expr=>{for(let i=0;i<80;i++){if(await run(expr))return;await sleep(75);}throw Error('Timed out: '+expr);};
  await cmd('Page.navigate',{url:'http://127.0.0.1:4873/'});await until('!!document.getElementById("title")?.textContent');
  assert.equal(await run("noteKeys().length"),0);
  await run("$('links').firstChild.click();$('today').click();$('calToggle').click()");
  assert.equal(await run("noteKeys().length"),0);
  await run("$('calToggle').click();$('body').value='Synthetic reflection';$('body').dispatchEvent(new Event('input'))");
  await until("document.querySelector('#status').textContent==='Saved on this device'");
  await run("const f=document.querySelectorAll('.logform')[1]; f.querySelector('[type=number]').value=0.25;f.requestSubmit()");
  await until("!dirty");assert.equal(await run("note.water[0].value"),250);
  await run("document.querySelector('.record button').click();const water=document.querySelectorAll('.logform')[1];water.querySelector('[type=number]').value=0.3;water.requestSubmit()");
  await until("!dirty");assert.equal(await run("note.water[0].value"),300);
  await run("navigator.serviceWorker.ready.then(()=>true)");await cmd('Page.reload');await until("document.querySelector('#body')?.value==='Synthetic reflection'");
  await until('!!navigator.serviceWorker.controller');
  await cmd('Network.enable');await cmd('Network.emulateNetworkConditions',{offline:true,latency:0,downloadThroughput:0,uploadThroughput:0});await cmd('Page.reload');
  await sleep(400);await until("document.querySelector('#body')?.value==='Synthetic reflection'");
  assert.equal(await run("note.water[0].value"),300);
  await run("$('insToggle').click();document.querySelector('[value=water]').checked=true;$('preview').click()");
  assert.ok(await run("$('summary').textContent.includes('300 mL')"));
  await run("$('today').click();const original=kv.set;kv.set=(k,v)=>{if(k.startsWith('note/'))throw Error();original(k,v)};$('body').value='Synthetic retained draft';$('body').dispatchEvent(new Event('input'))");
  await until("document.querySelector('#status').textContent.includes('failed')");
  assert.ok(await run("kv.keys().some(k=>k.startsWith('draft/'))"));
  await run("kv.set=original;$('retry').click()");await until('!dirty');
  assert.equal(await run("JSON.parse(kv.get('note/'+id)).body"),'Synthetic retained draft');
  await run("kv.set=(k,v)=>{if(k.startsWith('note/'))throw Error();original(k,v)};$('body').value='Synthetic recovered on return';$('body').dispatchEvent(new Event('input'))");
  await until("document.querySelector('#status').textContent.includes('failed')");
  const newPage=await cmd('Target.createTarget',{url:'http://127.0.0.1:4873/'});
  const pagesAgain=await(await fetch('http://127.0.0.1:'+port+'/json/list')).json();
  const oldPage=pages.find(x=>x.type==='page').id;
  ws.close();ws=new WebSocket(pagesAgain.find(x=>x.id===newPage.targetId).webSocketDebuggerUrl);await new Promise(r=>ws.onopen=r);
  ws.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id);}};
  await cmd('Target.closeTarget',{targetId:oldPage});
  await until("document.querySelectorAll('#recover button').length===2");
  await run("document.querySelector('#recover button:last-child').click()");
  await until("document.querySelector('#body')?.value==='Synthetic recovered on return'&&!dirty");
  await run("const food=document.querySelector('.logform');food.querySelector('[type=text]').value='Synthetic meal';food.requestSubmit()");
  await until('!dirty');assert.equal(await run("note.food.length"),1);
  await run("window.confirm=()=>true;document.querySelector('.record button:last-child').click()");await until('!dirty');assert.equal(await run("note.food.length"),0);
  await run("$('calToggle').click()");assert.ok(await run("!!document.querySelector('#grid [aria-current=true]')?.textContent.includes('●')"));
  await cmd('Page.navigate',{url:new URL('../dist/index.html',import.meta.url).href});await until("location.protocol==='file:'&&!!document.querySelector('#title')?.textContent");
  await run("$('body').value='Synthetic standalone';$('body').dispatchEvent(new Event('input'))");await until("document.querySelector('#status').textContent==='Saved on this device'");
  await cmd('Page.reload');await sleep(200);await until("document.querySelector('#body')?.value==='Synthetic standalone'");
  console.log('PASS: blank browsing, calendar marker, daily autosave, food/water edits, offline reload, summary, failed save, retry, new-page recovery and standalone file reopening');
  if(process.argv[2]){
    // Exercise the actual packaged page with a substitute for the Android storage bridge.
    await cmd('Page.enable');
    await cmd('Page.addScriptToEvaluateOnNewDocument',{source:`
      window.EnchiridionDevice={run(raw){
        const {action,key,value}=JSON.parse(raw);
        const store=JSON.parse(sessionStorage.getItem('simulated-device')||'{}');
        let result=null;
        if(action==='set')store[key]=value;
        if(action==='remove')delete store[key];
        if(action==='keys')result=Object.keys(store);
        if(action==='get')result=store[key]??null;
        sessionStorage.setItem('simulated-device',JSON.stringify(store));
        return JSON.stringify({ok:true,value:result});
      }};`});
    await cmd('Emulation.setDeviceMetricsOverride',{width:360,height:380,deviceScaleFactor:2,mobile:true});
    await cmd('Page.navigate',{url:pathToFileURL(process.argv[2]).href});
    await until("typeof nativeAndroid!=='undefined'&&nativeAndroid&&!!document.querySelector('#title')?.textContent");
    assert.equal(await run("noteKeys().length"),0);
    assert.ok(await run("document.documentElement.scrollWidth<=innerWidth"));
    await run("$('body').focus();$('body').value='Synthetic phone draft';$('body').dispatchEvent(new Event('input'))");
    await until("document.querySelector('#status').textContent==='Saved on this device'");
    await cmd('Page.reload');await sleep(250);
    await until("document.querySelector('#body')?.value==='Synthetic phone draft'");
    assert.ok(await run("noteKeys().length===1"));
    // Saturday planning, Sunday opening, logged values and the following month's review.
    await run("reopen('2026-12-05','weekly');const goalForm=$('guided').querySelector('form');goalForm.querySelector('input').value='Synthetic walking goal';goalForm.requestSubmit();const plan=$('field-plan');plan.value='Synthetic plan';plan.dispatchEvent(new Event('input'))");
    await run("reopen('2026-12-06')");
    assert.equal(await run("Journal.ids(anchor).weekly"),'2026-W50');
    assert.ok(await run("$('guided').textContent.includes('Synthetic walking goal')"));
    await run("const step=$('field-step');step.value='Synthetic small step';step.dispatchEvent(new Event('input'))");
    await run("for(const [key,n] of Object.entries({food:'Synthetic meal',water:'8',mood:'4',exercise:'20',meditation:'5',socialising:'15'})){const i=Object.keys(Journal.metrics).indexOf(key),form=document.querySelectorAll('.logform')[i];if(key==='water')form.querySelector('select').value='US fl oz';form.querySelector('input:not([type=time])').value=n;form.requestSubmit()}");
    assert.equal(await run("note.water[0].value"),8*29.5735295625);
    await run("reopen('2026-12-06','weekly')");
    assert.equal(await run("$('title').textContent"),'Week 50');
    assert.equal(await run("document.querySelectorAll('.chart').length"),6);
    assert.equal(await run("document.querySelectorAll('.chart meter').length"),42);
    assert.ok(await run("$('guided').textContent.includes('Synthetic plan')"));
    await run("const done=$('guided').querySelector('.goal select');done.value='Yes';done.dispatchEvent(new Event('change'));reopen('2026-12-13')");
    assert.ok(await run("!$('guided').textContent.includes('Synthetic walking goal')"));
    await run("reopen('2026-12-06','monthly')");
    assert.equal(await run("$('guided').querySelector('.goal select').value"),'Yes');
    assert.equal(await run("document.querySelectorAll('.chart').length"),6);
    await run("reopen('2026-12-06','quarterly')");
    assert.equal(await run("$('guided').querySelectorAll('button').length"),3);
    await run("$('guided').querySelectorAll('button')[2].click()");
    assert.equal(await run("id"),'2026-12');
    console.log('PASS: Sunday goal handoff, all six trackers, US ounces, weekly charts, completion, month and quarter links');
    console.log('PASS: Android packaged page, narrow screen, simulated native save and reopen');
  }
}finally{
  ws?.close();child.kill();app.close();await sleep(450);
  await rm(profile,{recursive:true,force:true,maxRetries:5,retryDelay:150}).catch(()=>{});
}
