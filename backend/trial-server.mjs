// Launched by phones.mjs. Only the parent process can select the protected key or test time.
import { loadProtectedKey } from './windows-key.mjs';
import { accountService } from './accounts.mjs';
import { sharingServer } from './sharing.mjs';

process.once('message', ({ path, keyId, accounts, tls, port, offset }) => {
  const directory = new Map([['sam', { type: 'individual', verified: true, practice: 'fern' }]]);
  const key = loadProtectedKey(keyId);
  const service = accountService({ path, key, accounts, directory, now: () => Date.now() + offset });
  const server = sharingServer(tls, service.handle);
  server.listen(port, '127.0.0.1', () => process.send(server.address().port));
  process.once('disconnect', () => {
    server.close(() => {
      service.close();
      key.fill(0);
    });
    server.closeAllConnections();
  });
});
