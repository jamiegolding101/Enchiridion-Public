// Assemble one offline HTML file from the reviewed sources only.
import fs from 'node:fs';
import path from 'node:path';
const read=name=>fs.readFileSync(new URL('web/'+name,import.meta.url),'utf8');
const html=read('index.template.html').replace('/* STYLES */',()=>read('style.css')).replace('/* MODEL */',()=>read('model.js')).replace('/* APP */',()=>read('guided.js')+'\n'+read('app.js'));
// Android receives only the offline page. A website additionally needs the offline worker.
const androidAssets=process.argv[2]==='--android-assets';
const output=androidAssets?process.argv[3]:'dist';
fs.mkdirSync(output,{recursive:true});
fs.writeFileSync(path.join(output,'index.html'),html);
if(androidAssets)process.exit(0);
const {createHash}=await import('node:crypto');
const cache='enchiridion-shell-'+createHash('sha256').update(html).digest('hex').slice(0,16);
fs.writeFileSync('dist/sw.js',`const cache=${JSON.stringify(cache)};
self.addEventListener('install',e=>e.waitUntil(caches.open(cache).then(c=>c.add('./index.html'))));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('enchiridion-shell-')&&k!==cache).map(k=>caches.delete(k))))));
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);if(e.request.mode==='navigate'&&u.origin===location.origin&&['/','/index.html'].includes(u.pathname)) e.respondWith(fetch(e.request).catch(()=>caches.open(cache).then(c=>c.match('./index.html'))));});`);
