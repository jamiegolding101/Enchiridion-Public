// Store only fictional accounts. Session cookies and usable approval codes stay in memory.
import {DatabaseSync} from 'node:sqlite';
import {mkdirSync} from 'node:fs';
import {join} from 'node:path';

export function localStore(folder) {
  mkdirSync(folder,{recursive:true});
  const db=new DatabaseSync(join(folder,'rehearsal.sqlite'));
  db.exec(`PRAGMA secure_delete=ON;
    CREATE TABLE IF NOT EXISTS accounts (id TEXT PRIMARY KEY, data TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS history (at INTEGER, action TEXT, reference TEXT);`);
  const rows=db.prepare('SELECT data FROM accounts').all().map(({data})=>{
    const row=JSON.parse(data);
    if (row.hash) row.hash=Buffer.from(row.hash,'hex');
    return [row.id,row];
  });
  // Keep each account change and its audit record together, even if the computer stops.
  function save(row,action,at,remove=false) {
    db.exec('BEGIN IMMEDIATE');
    try {
      if (remove) db.prepare('DELETE FROM accounts WHERE id=?').run(row.id);
      else {
        const data=JSON.stringify({...row,hash:row.hash?.toString('hex')});
        db.prepare('INSERT OR REPLACE INTO accounts VALUES (?,?)').run(row.id,data);
      }
      db.prepare('INSERT INTO history VALUES (?,?,?)').run(at,action,row.id.slice(0,12));
      db.exec('DELETE FROM history WHERE rowid <= (SELECT MAX(rowid) FROM history)-500');
      db.exec('COMMIT');
    } catch(error) {
      db.exec('ROLLBACK');
      throw error;
    }
  }
  const recent=()=>db.prepare('SELECT * FROM history ORDER BY rowid DESC LIMIT 20').all();
  // History is capped. Absence of a removal here still requires a manual check.
  const removed = id => Boolean(db.prepare(
    "SELECT 1 FROM history WHERE action='Removed' AND reference=? LIMIT 1"
  ).get(id.slice(0,12)));
  return {rows,save,recent,removed,close:()=>db.close()};
}
