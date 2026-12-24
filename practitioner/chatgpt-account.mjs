import { randomUUID, createHash } from 'node:crypto';
import { createServer } from 'node:http';
import { once } from 'node:events';
import { join } from 'node:path';
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { createAuthorization, completeSignIn, listPlanModels, generateInsight } from '../auth/chatgpt-plan.mjs';

// Save the local registration, never a bearer token, email or report. A new
// trial signs in again. The registration is bound to one verified identity.
function registration() {
  const directory = join(process.env.LOCALAPPDATA,'Enchiridion','FernPractice');
  mkdirSync(directory,{recursive:true});
  const path = join(directory,'chatgpt-registration.json');
  if (!existsSync(path)) {
    writeFileSync(path,JSON.stringify({hostId:'urn:uuid:' + randomUUID()}),{flag:'wx',mode:0o600});
  }
  const {hostId,clientId,subjectHash} = JSON.parse(readFileSync(path,'utf8'));
  if (Boolean(clientId) !== Boolean(subjectHash)) throw new Error('Invalid registration');
  function remember(account) {
    const digest = createHash('sha256').update(hostId + account.identity.subject).digest('hex');
    if (subjectHash && (subjectHash !== digest || clientId !== account.clientId)) throw new Error('Wrong account');
    if (clientId) return;
    const temp = path + '.' + randomUUID();
    writeFileSync(temp,JSON.stringify({hostId,clientId:account.clientId,subjectHash:digest}),{flag:'wx',mode:0o600});
    renameSync(temp,path);
  }
  return {hostId,clientId,remember};
}

const messages = {
  usage_unavailable:'Check ChatGPT usage or credits before trying again. No API fallback was used.',
  sign_in_required:'Sign in with ChatGPT again.',
  authorization_declined:'ChatGPT permission was declined.',
  plan_permission_required:'This sign-in did not grant ChatGPT plan usage.',
  plan_restricted:'ChatGPT plan usage is restricted for this account or app.',
  cancelled:'Request cancelled. Any earlier completed brief is unchanged.',
  invalid_response:'No complete, cited brief was received. Check the original report.',
  interrupted_stream:'The reply was interrupted. No partial text was kept.',
  network_error:'ChatGPT could not be reached. Check your connection.'
};
export function friendlyError(error) {
  return Object.hasOwn(messages,error?.code) ? messages[error.code] :
    'ChatGPT was unavailable. Check sign-in and plan permissions before trying again.';
}

export function practitionerAccount({register = registration, exchange = completeSignIn,
    catalogue = listPlanModels, generate = generateInsight} = {}) {
  let pending, current, error = '';

  function disconnect() {
    pending?.close();
    pending = null;
    current = null;
    error = '';
  }

  function status() {
    if (current && current.expiresAt <= Date.now()) {
      disconnect();
      error = messages.sign_in_required;
    }
    return {connected:!!current, connecting:!!pending, error, models:current?.models ?? [],
      label:current?.label, session:current?.session};
  }

  // OAuth has its own short-lived loopback port. The callback URL, credentials
  // and state are never passed through Squarespace or sent to a paired phone.
  async function connect({test = false, showRiley = false} = {}) {
    if (pending || status().connected) throw new Error('Already started');
    const profile = register();
    const server = createServer({requestTimeout:5000,headersTimeout:5000});
    const login = {close() {clearTimeout(login.timer); server.close();}};
    pending = login;
    error = '';
    function finish(message) {
      if (pending !== login) return;
      pending = null;
      error = message;
      login.close();
    }
    try {
      server.listen(0,'127.0.0.1');
      await once(server,'listening');
      if (pending !== login) throw new Error('Cancelled');
      const host = '127.0.0.1:' + server.address().port;
      const base = 'http://' + host;
      const start = '/connect/' + randomUUID();
      const redirectUri = base + '/auth/callback';
      let attempt;
      login.timer = setTimeout(() => finish('Sign-in expired. Try again.'), 15*60000);
      server.on('request', async (req,res) => {
        function page(code,message,action = '') {
          res.writeHead(code,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store',
            // Preserve the Origin of the same-computer form POST. A cross-site
            // redirect to the provider must not receive the local sign-in URL.
            'Referrer-Policy':'same-origin','X-Content-Type-Options':'nosniff','Connection':'close',
            'Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'self' https://auth.openai.com"});
          res.end('<!doctype html><html lang="en-AU"><meta name="viewport" content="width=device-width,initial-scale=1">'
            + '<title>Fern Practice · Enchiridion</title><style>body{max-width:34em;margin:10vh auto;padding:1.5em;background:#f7f6f0;color:#153d33;font:18px/1.6 system-ui}h1{font:38px Georgia}button{background:#216451;color:white;font:inherit;padding:.65em 1em;border:none;border-radius:10px;cursor:pointer}</style>'
            + '<main>Enchiridion · Private trial<h1>Fern Practice</h1><p>' + message + '</p>' + action + '</main></html>');
        }
        if (pending !== login || req.headers.host !== host) return page(403,'Unavailable.');
        if (req.url === start && req.method === 'GET') {
          const purpose = test
            ? 'After sign-in the two-phone test sends two fictional examples using the first available model. One covers sleep. The other compares eight weeks of sleep, exercise, mood and energy. No real journal data is used.'
            : 'Sign-in loads the models available to your practitioner account. Each fictional report needs separate phone permission, preview and send.';
          const copy = test && showRiley ? ' A separate copy of the fictional Riley reply and its sources will be saved in the project’s build folder for you to review. Ending the trial does not remove that copy.' : '';
          return page(200,purpose + copy + ' Eligible requests use your ChatGPT plan or credits. Check your usage settings first. No API key or separate billing fallback is used. This computer remembers the registration. Tokens stay in memory for this trial.',
            '<form method="post"><button>Sign in with ChatGPT' + (test ? ' and run the two tests' : '') + '</button></form>');
        }
        if (req.url === start && req.method === 'POST' && req.headers.origin === base && !attempt) {
          const auth = createAuthorization({hostId:profile.hostId,clientId:profile.clientId,redirectUri});
          attempt = auth.attempt;
          res.writeHead(303,{Location:auth.authorizationUrl,'Cache-Control':'no-store','Referrer-Policy':'no-referrer'});
          return res.end();
        }
        if (!attempt || req.method !== 'GET' || !req.url.startsWith('/auth/callback?') || attempt.consumed)
          return page(404,'Unavailable.');
        try {
          const account = await exchange(attempt,base + req.url);
          if (pending !== login) return page(410,'Trial ended.');
          profile.remember(account);
          const models = (await catalogue(account.accessToken,{signal:AbortSignal.timeout(20000)}))
            .filter(item => /^[a-zA-Z0-9_.:-]{1,128}$/.test(item.id) && item.name.trim());
          if (!models.length) throw new Error('No models');
          if (pending !== login) return page(410,'Trial ended.');
          current = {models,session:randomUUID(),accessToken:account.accessToken,expiresAt:account.expiresAt,
            label:account.identity.email ?? 'Signed in to ChatGPT'};
          page(200,test ? 'Connected. The fictional two-phone check can now run. You can close this tab.'
            : 'Connected. Return to the paired inbox and reopen the report. You can close this tab.');
          finish('');
        } catch (problem) {
          if (!attempt.consumed) return page(400,'Invalid callback.');
          page(400,friendlyError(problem));
          finish(friendlyError(problem));
        }
      });
      return base + start;
    } catch (problem) {
      finish(friendlyError(problem));
      throw problem;
    }
  }

  function send({session,model,prompt,signal}) {
    if (!status().connected || current.session !== session || !current.models.some(item => item.id === model))
      throw new Error('Connection changed');
    return generate({accessToken:current.accessToken,model,prompt,signal});
  }
  return {connect,status,send,disconnect};
}
