import test from 'node:test';
import assert from 'node:assert/strict';
import {analyse,server} from '../serve.mjs';
test('analysis sends the selected synthetic rows, disables response storage and drops ungrounded dates',async()=>{
  const input={records:[{date:'2026-12-01'},{date:'2026-12-02'}]};
  const send=async(url,options)=>{
    assert.equal(url,'https://api.openai.com/v1/responses');const body=JSON.parse(options.body);
    assert.deepEqual(JSON.parse(body.input),input);assert.equal(body.store,false);
    return {ok:true,json:async()=>({status:'completed',output:[{content:[{type:'output_text',text:JSON.stringify({patterns:[
      {observation:'Synthetic example',dates:['2026-12-01','2026-12-02']},{observation:'Outside range',dates:['2026-12-01','2026-12-03']}]})}]}]})};
  };
  assert.equal((await analyse(input,send,{OPENAI_API_KEY:'synthetic-test-only'})).patterns.length,1);
});
test('companion rejects cross-origin submission and serves only allowlisted assets',async()=>{
  let called=false;const app=server(async()=>{called=true;return {patterns:[]};});
  await new Promise(resolve=>app.listen(0,'127.0.0.1',resolve));
  try{
    const addr='http://127.0.0.1:'+app.address().port;
    const http=await import('node:http');
    const request=(path,method,origin)=>new Promise((resolve,reject)=>{
      const r=http.request(addr+path,{method,headers:{host:'127.0.0.1:4873',origin,'Content-Type':'application/json','X-Enchiridion-Action':'reviewed-selection'}},s=>{s.resume();resolve(s.statusCode)});r.on('error',reject);r.end('{}');
    });
    assert.equal(await request('/analysis','POST','https://example.invalid'),403);assert.equal(called,false);
    assert.equal(await request('/analysis','POST','http://127.0.0.1:4873'),200);assert.equal(called,true);
    assert.equal(await request('/.git/config','GET',''),404);
  }finally{app.close();}
});
