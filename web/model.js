// Shared date rules. Display in the device locale, store fixed identifiers.
const Journal = (() => {
  const pad = n => String(n).padStart(2, '0');
  const day = d => [d.getFullYear(), pad(d.getMonth()+1), pad(d.getDate())].join('-');
  const date = id => new Date(id+'T12:00:00');
  function shift(id, count) {
    const d = date(id);
    d.setDate(d.getDate()+count);
    return day(d);
  }
  function ids(id) {
    const d = date(id);
    const thursday = shift(id, 4 - d.getDay());
    const year = thursday.slice(0,4);
    const days = (Date.parse(thursday)-Date.parse(year+'-01-01'))/86400000;
    return {daily:id, weekly:year+'-W'+pad(1+Math.floor(days/7)), monthly:id.slice(0,7),
      quarterly:id.slice(0,4)+'-Q'+(1+Math.floor(d.getMonth()/3)), yearly:id.slice(0,4)};
  }
  const blank = () => ({body:'',food:[],water:[]});
  const present = note => Object.values(note).some(v=>Array.isArray(v)?v.length:typeof v==="object"&&v!==null?Object.values(v).some(Boolean):Boolean(v));
  function markdown(id, kind, note, anchor) {
    const p = ids(anchor);
    const lines = ['---','type: '+kind,'id: "'+id+'"','tags:','  - journal/'+kind];
    if(kind==='daily') lines.push('date: '+id,'week: "[['+p.weekly+']]"','month: "[['+p.monthly+']]"');
    lines.push('---','','# '+id,'');
    if(kind==='daily') lines.push('[['+shift(id,-1)+'|← Previous Day]] | [['+p.weekly+'|Week '+p.weekly.slice(-2)+']] | [['+p.monthly+'|Month]] | [['+shift(id,1)+'|Next Day →]]','');
    lines.push(note.body);
    for(const category of Object.keys(metrics)) if(note[category]?.length) {
      lines.push('','## '+(category==='food'?'Food':'Water'));
      for(const item of note[category]) lines.push('- '+item.time+' · '+item.value+(metrics[category].suffix?' '+metrics[category].suffix:''));
    }
    for(const [key,title] of Object.entries(prompts)) if(note[key])lines.push('', '## '+title, note[key]);
    if(note.nextGoals?.length)lines.push('', '## Goals for next week', ...note.nextGoals.map(g=>'- '+g.text));
    for(const [key,title] of [['finished','Weekly goal results'],['monthReview','Monthly goal review']]){
      for(const [goal,answer] of Object.entries(note[key]||{}))lines.push('- '+title+': '+(note.goalNames?.[goal]||goal)+' — '+answer);
    }
    return lines.join('\n')+'\n';
  }
  // Empty dates and days with no recorded water remain unknown.
  function select(keys, read, start, end, categories) {
    return keys.filter(k=>/^\d{4}-\d\d-\d\d$/.test(k)&&k>=start&&k<=end).sort().flatMap(id=>{
      const note=read(id), row={date:id};
      for(const key of categories) if(note[key]?.length) row[key]=note[key];
      return Object.keys(row).length>1?[row]:[];
    });
  }
  const metrics={
    food:{name:'Food',unit:'food records',suffix:''},water:{name:'Water',unit:'L',suffix:'mL'},
    mood:{name:'Mood',unit:'average / 5',suffix:'/ 5'},exercise:{name:'Exercise',unit:'min',suffix:'min'},
    meditation:{name:'Meditation',unit:'min',suffix:'min'},socialising:{name:'Socialising',unit:'min',suffix:'min'}
  };
  const prompts={dailyGoals:'Goals for today',step:'My small step towards this week’s goals',better:'How could I have done better this week?',plan:'What will I put into practice next week?',improved:'Did I improve?',how:'How did I improve?',amount:'How much improvement did I notice?',further:'How could I improve further?',monthGoals:'Goals for the month',differences:'What might explain the differences between weeks?',mitigate:'What could I change to help?',quarterReview:'What stands out across these three months?'};
  const sunday=d=>shift(d,-date(d).getDay());
  function metricValue(records,key){
    const items=records.flatMap(n=>n?.[key]||[]);
    if(!items.length)return null;
    if(key==='food')return items.length;
    const total=items.reduce((n,x)=>n+Number(x.value),0);
    return key==='water'?total/1000:key==='mood'?total/items.length:total;
  }
  // Each goal belongs to its original plan. Replay dated outcomes without copying notes.
  function weekGoals(weekly,id){
    const active=new Map();
    for(const [key,n] of weekly.filter(([key])=>key.includes('-W')&&key<id).sort(([a],[b])=>a.localeCompare(b))){
      for(const [goal,result] of Object.entries(n.finished||{}))if(result==='Yes')active.delete(goal);
      for(const g of n.nextGoals||[])active.set(g.id,g);
    }
    // A monthly 'Yes' closes the goal for weeks starting after that month.
    const jan4=id.slice(0,4)+'-01-04';
    const firstSunday=shift(jan4,-1-(date(jan4).getDay()+6)%7);
    const targetMonth=shift(firstSunday,(Number(id.slice(-2))-1)*7).slice(0,7);
    for(const [key,n] of weekly){
      if(/^\d{4}-\d\d$/.test(key)&&key<targetMonth){
        for(const [goal,result] of Object.entries(n.monthReview||{}))if(result==='Yes')active.delete(goal);
      }
    }
    return [...active.values()];
  }
  return {day,date,shift,ids,blank,present,markdown,select,metrics,prompts,sunday,metricValue,weekGoals};
})();
if(typeof module!=='undefined') module.exports=Journal;
