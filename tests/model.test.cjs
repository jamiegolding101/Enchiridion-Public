const test=require('node:test'), assert=require('node:assert/strict');
const J=require('../web/model.js');
test('stable periods at ISO new year and leap day',()=>{
  assert.equal(J.ids('2021-01-01').weekly,'2020-W53');
  assert.equal(J.ids('2024-12-30').weekly,'2025-W01');
  assert.equal(J.ids('2026-12-02').quarterly,'2026-Q4');
  assert.equal(J.shift('2024-02-28',1),'2024-02-29');
});
test('calendar navigation across calendar and daylight-saving boundaries',()=>{
  for(const day of ['2026-10-04','2026-04-05','2026-01-01'])assert.equal(J.shift(J.shift(day,-1),1),day);
});
test('Markdown starts with YAML and exposes navigable stable identifiers',()=>{
  const d='2021-01-01',md=J.markdown(d,'daily',J.blank(),d);
  assert.ok(md.startsWith('---\ntype: daily\n'));assert.ok(md.includes('tags:\n  - journal/daily\n'));
  assert.ok(md.includes('[[2020-W53|Week 53]]'));assert.ok(md.includes('[[2021-01-02|Next Day →]]'));
});
test('selection excludes empty days, unrelated categories and other periods',()=>{
  const data={'2026-12-01':{...J.blank(),body:'Synthetic only'},'2026-12-02':{...J.blank(),water:[{time:'09:00',value:100}]}};
  assert.deepEqual(J.select([...Object.keys(data),'2026-W49'],k=>data[k],'2026-12-01','2026-12-03',['water']),[{date:'2026-12-02',water:data['2026-12-02'].water}]);
});

test('Sunday boundary, long gaps and month-end achievement use the same goal',()=>{
  assert.equal(J.ids('2026-12-05').weekly,'2026-W49');
  assert.equal(J.ids('2026-12-06').weekly,'2026-W50');
  const g={id:'test',text:'Example'},history=[['2026-W48',{nextGoals:[g]}],['2026-12',{monthReview:{test:'Yes'}}]];
  assert.deepEqual(J.weekGoals(history,'2026-W49'),[g]);
  assert.deepEqual(J.weekGoals(history,'2026-W53'),[g]);
  assert.deepEqual(J.weekGoals(history,'2027-W01'),[]);
  assert.equal(J.ids('2027-01-03').weekly,'2027-W01');
});
test('wellness summaries preserve missing data, explicit zero and mixed volume entries',()=>{
  assert.equal(J.metricValue([null,J.blank()],'water'),null);
  assert.equal(J.metricValue([{exercise:[{value:0}]}],'exercise'),0);
  assert.equal(J.metricValue([{water:[{value:250},{value:750}]}],'water'),1);
  assert.equal(J.metricValue([{mood:[{value:2},{value:4}]}],'mood'),3);
  assert.ok(J.present({...J.blank(),dailyGoals:'Example'}));
});
