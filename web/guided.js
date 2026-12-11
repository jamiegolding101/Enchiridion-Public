// Period pages read linked entries on demand. Browsing a new week never writes a blank note.
function element(tag,text){
  const item=document.createElement(tag);
  if(text!==undefined)item.textContent=text;
  return item;
}
function storedNote(key){return key===id?note:JSON.parse(kv.get('note/'+key)||'null');}
function weeklyHistory(){
  const keys=new Set(noteKeys().filter(k=>/^\d{4}-(?:W)?\d\d$/.test(k)));
  if(kind==='weekly')keys.add(id);
  return [...keys].map(k=>[k,storedNote(k)||{}]);
}
function periodFields(){
  const area=$('guided');area.replaceChildren();
  document.querySelector('label[for=body]').textContent=({daily:'Free writing',weekly:'Reflection on the past week',monthly:'Monthly reflection',quarterly:'Quarterly reflection'})[kind]||'Reflection';
  if(!readable||kind==='yearly')return;
  function field(key,options){
    const label=element('label',Journal.prompts[key]);
    const input=element(options?'select':'textarea');
    input.id='field-'+key;
    if(options)for(const x of ['',...options])input.add(new Option(x||'Choose an answer',x));
    input.value=note[key]||'';
    input[options?'onchange':'oninput']=()=>{note[key]=input.value;setDirty();};
    label.className='prompt';label.append(input);area.append(label);
  }
  function periodLink(d,p,caption){area.append(button(caption,()=>reopen(d,p)));}
  const week=Journal.ids(anchor).weekly, first=Journal.sunday(anchor);
  if(kind==='quarterly'){
    area.append(element('h2','Review these three months'));
    const month=Journal.date(anchor).getMonth();
    for(let i=0;i<3;i++){
      const d=Journal.day(new Date(Journal.date(anchor).getFullYear(),month-month%3+i,1,12));
      periodLink(d,'monthly',label('monthly',d));
    }
    field('quarterReview');return;
  }
  const history=weeklyHistory();
  function goalList(goals,answers,save){
    if(!goals.length){area.append(element('p','No weekly goals set for this period.'));return;}
    for(const g of goals){
      const line=element('label',g.text);line.className='goal';
      if(save){
        const select=element('select');select.setAttribute('aria-label',g.text+' achieved?');
        for(const x of ['','Yes','No'])select.add(new Option(x||'Not reviewed',x));
        select.value=answers[g.id]||'';
        select.onchange=()=>{save(g,select.value);};line.append(select);
      }else if(answers[g.id]==='Yes')line.append(element('small','Achieved'));
      line.dataset.goal=g.text;area.append(line);
    }
  }
  function outcome(key,g,answer){
    note[key]||={};note.goalNames||={};
    if(answer){note[key][g.id]=answer;note.goalNames[g.id]=g.text;}
    else {delete note[key][g.id];delete note.goalNames[g.id];}
    setDirty();
  }
  if(kind==='daily'){
    field('dailyGoals');area.append(element('h2','This week’s goals'));
    goalList(Journal.weekGoals(history,week),storedNote(week)?.finished||{});
    field('step');return;
  }
  if(kind==='weekly'){
    const prior=Journal.shift(first,-7), previous=storedNote(Journal.ids(prior).weekly);
    periodLink(prior,'weekly','← Previous week');periodLink(Journal.shift(first,7),'weekly','Next week →');
    area.append(element('h2','This week’s goals'),element('small','Achieved this week?'));
    goalList(Journal.weekGoals(history,week),note.finished||{},(g,a)=>outcome('finished',g,a));
    if(previous?.plan||previous?.better||['improved','how','amount','further'].some(k=>note[k])){
      area.append(element('h2','Last week’s improvement plan'),element('p',previous?.plan||previous?.better||'No plan recorded in the previous week.'));
      field('improved',['Yes','Partly','No','Unsure']);field('how');field('amount');field('further');
    }
    field('better');field('plan');
    area.append(element('h2','Goals for next week'));
    for(const goal of note.nextGoals||[]){
      const row=element('div');row.className='goal';
      const input=element('input');input.value=goal.text;input.setAttribute('aria-label','Goal for next week');
      input.onchange=()=>{if(input.value.trim()){goal.text=input.value.trim();setDirty();}else input.value=goal.text;};
      row.append(input,button('Remove',()=>{if(confirm('Remove this planned goal?')){note.nextGoals=note.nextGoals.filter(g=>g.id!==goal.id);setDirty();periodFields();}}));area.append(row);
    }
    const form=element('form'),input=element('input'),add=element('button','Add goal');
    input.required=true;input.setAttribute('aria-label','New goal for next week');form.append(input,add);
    form.onsubmit=e=>{e.preventDefault();if(!input.value.trim())return;(note.nextGoals||=[]).push({id:uid(),text:input.value.trim()});setDirty();periodFields();};area.append(form);
    const days=Array.from({length:7},(_,i)=>Journal.shift(first,i));
    showCharts(area,'Daily records this week',days.map(d=>({caption:Journal.date(d).toLocaleDateString(undefined,{weekday:'short',day:'numeric'}),notes:[storedNote(d)]})));
    return;
  }
  field('monthGoals');
  const monthStart=anchor.slice(0,7)+'-01', groups=[],goals=new Map(),achieved={};
  for(let d=monthStart;d.slice(0,7)===monthStart.slice(0,7);d=Journal.shift(d,1)){
    const key=Journal.ids(d).weekly;
    if(groups.at(-1)?.key!==key){
      groups.push({key,caption:'Week '+Number(key.slice(-2)),notes:[]});
      for(const g of Journal.weekGoals(history,key))goals.set(g.id,g);
      for(const [g,a] of Object.entries(storedNote(key)?.finished||{}))if(a==='Yes')achieved[g]='Yes';
    }
    groups.at(-1).notes.push(storedNote(d));
  }
  area.append(element('h2','Weekly goals this month'),element('small','Achieved by the end of this month?'));
  goalList([...goals.values()],{...achieved,...note.monthReview},(g,a)=>outcome('monthReview',g,a));
  showCharts(area,'Compare the weeks',groups);field('differences');field('mitigate');
}
function showCharts(area,title,groups){
  area.append(element('h2',title),element('p','Blank bars mean nothing was recorded. Only dates in this period are included.'));
  for(const [key,metric] of Object.entries(Journal.metrics)){
    const chart=element('details');chart.className='chart';chart.open=true;
    chart.append(element('summary',metric.name+' · '+metric.unit));
    const values=groups.map(g=>Journal.metricValue(g.notes,key)),max=key==='mood'?5:Math.max(1,...values);
    groups.forEach((g,i)=>{
      const row=element('div');row.className='barrow';
      const value=values[i], bar=element('meter');bar.min=0;bar.max=max;bar.value=value||0;
      bar.setAttribute('aria-label',g.caption+' '+metric.name);if(value===null)bar.style.visibility='hidden';
      const days=g.notes.filter(n=>n?.[key]?.length).length;
      const text=value===null?'Unrecorded':value.toLocaleString(undefined,{maximumFractionDigits:3})+(g.notes.length>1?' · '+days+'/'+g.notes.length+' days':'');
      row.append(element('small',g.caption),bar,element('small',text));chart.append(row);
    });area.append(chart);
  }
}

// Export the same linked context and chart values the owner can see on this page.
function linkedMarkdown(){
  const lines=[];
  const goals=$('guided').querySelectorAll('[data-goal]');
  if(goals.length){
    lines.push('','## '+(kind==='monthly'?'Weekly goals this month':'This week’s goals'));
    for(const row of goals){
      const result=row.querySelector('select')?.value||row.querySelector('small')?.textContent;
      lines.push('- '+row.dataset.goal+(result?' — '+result:''));
    }
  }
  for(const chart of $('guided').querySelectorAll('.chart')){
    lines.push('','## '+chart.querySelector('summary').textContent);
    for(const row of chart.querySelectorAll('.barrow')){
      const [day,value]=row.querySelectorAll('small');lines.push('- '+day.textContent+': '+value.textContent);
    }
  }
  if(kind==='weekly'){
    const prior=storedNote(Journal.ids(Journal.shift(Journal.sunday(anchor),-7)).weekly);
    if(prior?.plan)lines.push('','## Last week’s improvement plan',prior.plan);
  }
  if(kind==='quarterly'){
    lines.push('','## Months to review');
    const date=Journal.date(anchor),m=date.getMonth();
    for(let i=0;i<3;i++)lines.push('- [['+Journal.day(new Date(date.getFullYear(),m-m%3+i,1,12)).slice(0,7)+']]');
  }
  return lines.join('\n');
}
