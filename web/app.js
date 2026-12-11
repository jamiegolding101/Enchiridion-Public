// Storage boundary. Native shells own their private files. On the web this origin owns its storage.
const $=id=>document.getElementById(id);
const periodSidebar=$('periodSidebar'),sidebarScrim=$('sidebarScrim'),periodMenu=$('periodMenu');
const periodLinks=[...document.querySelectorAll('.period-link')];
const nativeAndroid=typeof EnchiridionDevice!=='undefined';
const nativeApple=typeof window.webkit?.messageHandlers?.enchiridion!=='undefined';
const native=nativeAndroid||nativeApple;
function device(action,key='',value=''){
  const request=JSON.stringify({action,key,value});
  const raw=nativeAndroid?EnchiridionDevice.run(request):prompt('enchiridion',request);
  const response=JSON.parse(raw);
  if(!response.ok) throw Error('Storage unavailable');
  return response.value;
}
const prefix='enchiridion.dev.v1.';
const kv={
  get:k=>native?device('get',k):localStorage.getItem(prefix+k),
  set:(k,v)=>native?device('set',k,v):localStorage.setItem(prefix+k,v),
  remove:k=>native?device('remove',k):localStorage.removeItem(prefix+k),
  keys:()=>native?device('keys'):Object.keys(localStorage).filter(k=>k.startsWith(prefix)).map(k=>k.slice(prefix.length))
};
const uid=()=>Array.from(crypto.getRandomValues(new Uint8Array(16)),byte=>byte.toString(16).padStart(2,'0')).join('');
const session=uid();
let anchor=Journal.day(new Date()), kind='daily', id='', note, base, generation=0, dirty=false, readable=true;
const draftKey=()=> 'draft/'+id+'/'+session;
const noteKeys=()=>kv.keys().filter(k=>k.startsWith('note/')).map(k=>k.slice(5));
function button(label,fn){
  const b=document.createElement('button'); b.textContent=label;b.onclick=fn;return b;
}
function setPeriodNavigation(){
  for(const link of periodLinks)link.setAttribute('aria-current',String(link.dataset.period===kind));
}
function showPeriodSidebar(show){
  periodSidebar.classList.toggle('is-open',show);
  sidebarScrim.hidden=!show;periodMenu.setAttribute('aria-expanded',String(show));
  if(show)periodLinks.find(link=>link.dataset.period===kind)?.focus();
  else if(periodSidebar.contains(document.activeElement))periodMenu.focus();
}
periodMenu.onclick=()=>showPeriodSidebar(!periodSidebar.classList.contains('is-open'));
sidebarScrim.onclick=()=>showPeriodSidebar(false);
window.addEventListener('keydown',event=>{if(event.key==='Escape')showPeriodSidebar(false);});
for(const link of periodLinks)link.onclick=()=>{
  if(reopen(anchor,link.dataset.period))showPeriodSidebar(false);
};
function status(message){ $('status').textContent=message; }
function setDirty(){
  dirty=true;generation++; const turn=generation;
  try{kv.set(draftKey(),JSON.stringify({base,note}));status('Draft saved · saving entry…');}
  catch{status('Draft in memory only · keep open');}
  $('retry').hidden=false;
  void commit(turn);
}
async function commit(turn){
  const key=id;
  function write(){
    if(turn!==generation||key!==id||!dirty)return;
    if(kv.get('note/'+key)!==base){status('Another version exists · draft retained');return;}
    const next=Journal.present(note)?JSON.stringify(note):null;
    if(next===null)kv.remove('note/'+key);else kv.set('note/'+key,next);
    base=next;kv.remove(draftKey());dirty=false;$('retry').hidden=true;status(next?'Saved on this device':'Empty entry');
    if(!$('calendar').hidden)calendar();
  }
  try{
    if(native)write();
    else if(navigator.locks)await navigator.locks.request(prefix+key,write);
    else {status('Draft retained · open in a browser with Web Locks');}
  }catch{status('Save failed · keep open and retry');}
}
$('retry').onclick=()=>setDirty();
window.addEventListener('beforeunload',e=>{if(dirty){e.preventDefault();e.returnValue='';}});
function label(period,d){
  const p=Journal.ids(d), fmt=opts=>Journal.date(d).toLocaleDateString(undefined,opts);
  if(period==='daily')return fmt({weekday:'long',day:'numeric',month:'long',year:'numeric'});
  if(period==='weekly')return 'Week '+Number(p.weekly.slice(-2));
  if(period==='monthly')return fmt({month:'long'});
  if(period==='quarterly')return 'Quarter '+p.quarterly.slice(-1)+' · '+p.yearly;
  return p.yearly;
}
function reopen(d,period='daily'){
  if(dirty){status('Save or export the current draft before navigating');setPeriodNavigation();return false;}
  anchor=d;kind=period;id=Journal.ids(d)[kind];generation++;readable=true;
  $('recover').replaceChildren();
  try{base=kv.get('note/'+id);note=base===null?Journal.blank():JSON.parse(base);
    if(typeof note.body!=='string'||!Array.isArray(note.food)||!Array.isArray(note.water))throw Error();
    status(base?'Saved on this device':'Empty entry');
  }catch{note=Journal.blank();readable=false;status('Storage unreadable · editing paused');}
  setPeriodNavigation();$('title').textContent=label(kind,d);$('body').value=note.body;$('body').disabled=!readable;
  $('numericDate').textContent=kind==='daily'?Journal.date(d).toLocaleDateString(undefined,{year:'numeric',month:'2-digit',day:'2-digit'}):kind==='weekly'?Journal.date(Journal.sunday(d)).toLocaleDateString()+' – '+Journal.date(Journal.shift(Journal.sunday(d),6)).toLocaleDateString():kind==='monthly'?d.slice(0,4):'';
  $('journal').hidden=false;$('insights').hidden=true;$('retry').hidden=true;
  $('links').replaceChildren();
  if(kind==='daily')for(const [name,target,p] of [['← Previous day',Journal.shift(d,-1),'daily'],['Week '+Number(Journal.ids(d).weekly.slice(-2)),d,'weekly'],[Journal.date(d).toLocaleDateString(undefined,{month:'long'}),d,'monthly'],['Next day →',Journal.shift(d,1),'daily']]){
    $('links').append(button(name,()=>reopen(target,p)));
  }
  periodFields();tracking();if(readable)recover();if(!$('calendar').hidden)calendar();return true;
}
function recover(){
  for(const key of kv.keys().filter(k=>k.startsWith('draft/'+id+'/'))){
    const raw=kv.get(key);if(!raw)continue;
    const box=document.createElement('details'),title=document.createElement('summary'),pre=document.createElement('pre');
    title.textContent='Review a retained draft';pre.textContent=raw;box.append(title,pre);
    box.append(button('Export retained draft',()=>download(id+'-draft.json',raw)));
    const draft=JSON.parse(raw);
    if(draft.base===base)box.append(button('Restore this draft',async()=>{
      if(dirty||kv.get('note/'+id)!==draft.base)return;
      note=draft.note;$('body').value=note.body;periodFields();tracking();setDirty();await commit(generation);
      if(!dirty){kv.remove(key);box.remove();}
    }));
    $('recover').append(box);
  }
}
$('body').oninput=()=>{note.body=$('body').value;setDirty();};
$('today').onclick=()=>{reopen(Journal.day(new Date()));$('calendar').hidden=true;};
function tracking(){
  const area=$('tracking');area.replaceChildren();if(kind!=='daily'||!readable)return;
  for(const [category,metric] of Object.entries(Journal.metrics)){
    const water=category==='water', heading=document.createElement('h2');
    heading.textContent=metric.name;area.append(heading);
    const form=document.createElement('form');form.className='logform';
    const field=(name,type)=>{
      const l=document.createElement('label'),input=document.createElement('input');
      l.textContent=name;input.type=type;input.required=true;l.append(input);form.append(l);return input;
    };
    const time=field('Time','time');
    const text=category==='food', mood=category==='mood';
    const value=field(text?'Food or meal':water?'Amount':mood?'Mood (1 = very low, 5 = very good)':'Minutes',text?'text':'number');
    time.value=new Date().toTimeString().slice(0,5);
    if(!text){value.min=mood?'1':'0';value.step=water?'any':'1';if(mood)value.max='5';}
    let units;
    if(water){
      const l=document.createElement('label');l.textContent='Unit';units=document.createElement('select');
      units.add(new Option('Litres','L'));units.add(new Option('US fluid ounces','US fl oz'));
      units.add(new Option('Imperial fluid ounces','Imp fl oz'));l.append(units);form.append(l);
    }
    const factors={'L':1000,'US fl oz':29.5735295625,'Imp fl oz':28.4130625};
    let editing=null;const submit=document.createElement('button');submit.textContent='Add '+metric.name.toLowerCase();form.append(submit);area.append(form);
    for(const item of note[category]||[]){
      const row=document.createElement('div'),desc=document.createElement('span');row.className='record';
      desc.textContent=item.time+' · '+(water&&item.unit?item.entered+' '+item.unit:item.value+' '+metric.suffix);row.append(desc,button('Edit',()=>{
        editing=item.id;time.value=item.time;if(water){units.value=item.unit||'L';value.value=item.entered??(item.value/1000);}else value.value=item.value;submit.textContent='Save record';value.focus();
      }),button('Remove',()=>{
        if(!confirm('Remove this record from this day?'))return;
        note[category]=note[category].filter(x=>x.id!==item.id);setDirty();tracking();
      }));area.append(row);
    }
    form.onsubmit=e=>{
      e.preventDefault();const v=value.value.trim();if(!v)return;
      const item={id:editing||uid(),time:time.value,value:text?v:Number(v)};
      if(water){item.entered=Number(v);item.unit=units.value;item.value=item.entered*factors[item.unit];if(!Number.isFinite(item.value))return;}
      note[category]||=[];
      if(editing)note[category]=note[category].map(x=>x.id===editing?item:x);else note[category].push(item);
      setDirty();tracking();
    };
  }
}
let month=anchor.slice(0,7);
function calendar(){
  const first=Journal.date(month+'-01'),grid=$('grid');grid.replaceChildren();
  $('calTitle').textContent=label('monthly',month+'-01')+' '+month.slice(0,4);
  const saved=new Set(noteKeys());
  for(let i=0;i<7;i++){const span=document.createElement('small');span.textContent=new Date(2024,0,1+i).toLocaleDateString(undefined,{weekday:'narrow'});grid.append(span);}
  for(let i=0;i<(first.getDay()+6)%7;i++)grid.append(document.createElement('span'));
  for(let n=1;n<=new Date(first.getFullYear(),first.getMonth()+1,0).getDate();n++){
    const d=month+'-'+String(n).padStart(2,'0'), has=saved.has(d);
    const b=button(n+(has?' ●':''),()=>{reopen(d);if(!dirty)$('calendar').hidden=true;});
    b.setAttribute('aria-label',label('daily',d)+(has?', has entry':', empty'));b.setAttribute('aria-current',String(d===anchor));grid.append(b);
  }
}
$('calToggle').onclick=()=>{month=anchor.slice(0,7);$('calendar').hidden=!$('calendar').hidden;if(!$('calendar').hidden)calendar();};
for(const [key,direction] of [['back',-1],['forward',1]])$(key).onclick=()=>{const d=Journal.date(month+'-01');d.setMonth(d.getMonth()+direction);month=Journal.day(d).slice(0,7);calendar();};
function download(name,content){
  if(native){device('export',name,content);return;}
  const a=document.createElement('a'),url=URL.createObjectURL(new Blob([content],{type:'text/plain;charset=utf-8'}));
  a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),30000);
}
$('md').onclick=()=>download(id+'.md',Journal.markdown(id,kind,note,anchor)+linkedMarkdown());
const companion=location.origin==='http://127.0.0.1:4873';
let preview=null,reviewVersion=0;
function invalidate(){preview=null;reviewVersion++;$('review').hidden=true;$('insStatus').textContent='';}
$('insToggle').onclick=()=>{invalidate();$('journal').hidden=true;$('calendar').hidden=true;$('insights').hidden=false;};
$('start').value=Journal.shift(anchor,-6);$('end').value=anchor;
$('insights').addEventListener('change',invalidate);
$('preview').onclick=()=>{
  invalidate();const start=$('start').value,end=$('end').value;
  const categories=[...document.querySelectorAll('#insights fieldset input:checked')].map(i=>i.value);
  if(!start||!end||end<start||!categories.length){$('insStatus').textContent='Choose a valid range and at least one category.';return;}
  const rows=Journal.select(noteKeys(),k=>JSON.parse(kv.get('note/'+k)),start,end,categories)
    .map(row=>Object.fromEntries(Object.entries(row).map(([k,v])=>[k,Array.isArray(v)?v.map(({time,value})=>({time,value})):v])));
  const days=1+(Date.parse(end)-Date.parse(start))/86400000;
  preview={start,end,categories,days,records:rows};
  $('payload').textContent=JSON.stringify(preview,null,2);
  const facts=[start+' – '+end,rows.length+' of '+days+' days have selected records.'];
  for(const row of rows){
    facts.push('\n'+row.date);
    if(row.body)facts.push('Reflection: '+row.body);
    if(row.food)facts.push('Food recorded: '+row.food.map(x=>x.time+' '+x.value).join(', '));
    for(const key of ['mood','exercise','meditation','socialising'])if(row[key])facts.push(Journal.metrics[key].name+': '+row[key].map(i=>i.time+' '+i.value+' '+Journal.metrics[key].suffix).join(', '));
    if(row.water)facts.push('Water recorded: '+Number(row.water.reduce((n,x)=>n+x.value,0).toFixed(2))+' mL');
  }
  if(categories.includes('water'))facts.push('\nWater intake is unknown on days without a water record.');
  $('summary').textContent=facts.join('\n');$('review').hidden=false;$('analyse').hidden=!companion||!rows.length;$('analyse').disabled=false;
  $('aiInfo').textContent=companion?'Optional analysis sends the displayed selection to OpenAI. Provider retention may apply. Review any possible patterns before exporting.':'Optional OpenAI analysis is available in the private desktop companion. This summary was created on this device.';
};
$('analyse').onclick=async()=>{
  if(!preview||!confirm('Send exactly the previewed wellness records to OpenAI now?'))return;
  const version=reviewVersion;$('analyse').disabled=true;
  try{
    const response=await fetch('/analysis',{method:'POST',headers:{'Content-Type':'application/json','X-Enchiridion-Action':'reviewed-selection'},body:JSON.stringify(preview)});
    if(!response.ok)throw Error();
    const result=await response.json();if(version!==reviewVersion)return;
    $('summary').textContent+='\n\nPossible patterns for your review\n'+result.patterns.map(x=>x.observation+' ('+x.dates.join(', ')+')').join('\n');
    $('insStatus').textContent=result.patterns.length?'Review the possible patterns against the dated records.':'No supported pattern returned.';
  }catch{if(version===reviewVersion){$('insStatus').textContent='Analysis unavailable. The local summary is ready.';$('analyse').disabled=false;}}
};
$('exportSummary').onclick=()=>download('Enchiridion-summary.txt',$('summary').textContent);
$('boundary').textContent=native?'Stored in this development app’s private device storage. Removing the app removes its journal.':'Stored in this browser profile for this address. Clearing site data, private browsing, or browser eviction can remove entries. Keep a private export of important writing.';
for(const key of ['mood','exercise','meditation','socialising']){
  const label=element('label'),input=element('input');input.type='checkbox';input.value=key;
  label.append(input,' '+Journal.metrics[key].name+' ');document.querySelector('#insights fieldset').append(label);
}
if(nativeAndroid){
  $('lockChoice').hidden=false;
  $('lockChoice').onclick=()=>device('lockSettings');
}
reopen(anchor);
if(!native&&/^https?:$/.test(location.protocol)&&'serviceWorker' in navigator)navigator.serviceWorker.register('./sw.js').catch(()=>{});
