// Start a fresh, computer-only inbox. No Android SDK, USB or ADB is used.
import { once } from 'node:events';
import { inboxServer, port } from './service.mjs';
import { wirelessPractice } from './wireless.mjs';

const trial = wirelessPractice();
let stop;
const ended = new Promise(resolve => { stop = resolve; });
const inbox = inboxServer(trial, stop);
const timer = setTimeout(stop, trial.deadline - Date.now());
process.once('SIGINT',stop);
process.once('SIGTERM',stop);
try {
  inbox.listen(port,'127.0.0.1');
  await once(inbox,'listening');
  console.log('Open http://127.0.0.1:' + port + '/ on this computer.');
  console.log('In Enchiridion on your phone, open Menu > Fern Practice and choose an example.');
  console.log('Keep this window open. Trial ends at', new Date(trial.deadline).toLocaleTimeString('en-AU'));
  await ended;
} catch (error) {
  if (error.code !== 'EADDRINUSE') throw error;
  console.error('The Fern inbox is already running. End that trial or wait for it to expire.');
  process.exitCode = 1;
} finally {
  clearTimeout(timer);
  inbox.close();
  inbox.closeAllConnections();
  trial.close();
  console.log('Closed this trial and removed its temporary database.');
}
