// Launched by phones.mjs. Only the parent process can supply keys or test time.
import { accountService } from './accounts.mjs';
import { sharingServer } from './sharing.mjs';

process.once('message', ({ path, key, accounts, tls, port, offset }) => {
  const directory = new Map([['sam', { type: 'individual', verified: true, practice: 'fern' }]]);
  const service = accountService({ path, key, accounts, directory, now: () => Date.now() + offset });
  const server = sharingServer(tls, service.handle);
  server.listen(port, '127.0.0.1', () => process.send(server.address().port));
  process.once('disconnect', () => {
    server.close(() => service.close());
    server.closeAllConnections();
  });
});
