import { spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { mkdtempSync, readFileSync, unlinkSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

export const adb = join(process.env.ANDROID_HOME || join(process.env.LOCALAPPDATA, 'Android', 'Sdk'),
  'platform-tools', 'adb.exe');
export const packageName = 'au.equinoxsolstice.enchiridion.backend.journalqa';
export const apk = 'build/android-backendqa/enchiridion-backendqa.apk';
const secret = () => randomBytes(32).toString('hex');

function run(program, args, options = {}) {
  const result = spawnSync(program, args, { windowsHide: true, timeout: 60000, ...options });
  if (result.status !== 0) throw new Error('Tool failed during ' + args[0] + ' / ' + (args[2] || 'setup'));
  return result.stdout;
}

// Create one temporary certificate. Neither phone installs it as a system certificate.
export function trialCertificate() {
  const keytool = join(process.env.TRIAL_JDK || 'C:/Program Files/Android/Android Studio/jbr', 'bin', 'keytool.exe');
  const folder = mkdtempSync(join(tmpdir(), 'enchiridion-'));
  const file = join(folder, 'trial.p12');
  const passphrase = secret();
  const options = { env: { ...process.env, TRIAL_PASSWORD: passphrase } };
  const common = ['-alias', 'local', '-storetype', 'PKCS12', '-keystore', file, '-storepass:env', 'TRIAL_PASSWORD'];
  try {
    run(keytool, ['-genkeypair', ...common, '-keyalg', 'RSA', '-keysize', '2048', '-validity', '2',
      '-startdate', '-1H', '-dname', 'CN=localhost', '-ext', 'SAN=ip:127.0.0.1'], options);
    const certificate = run(keytool, ['-exportcert', ...common], options).toString('base64');
    return { certificate, tls: { pfx: readFileSync(file), passphrase } };
  } finally {
    try { unlinkSync(file); } catch (error) { if (error.code !== 'ENOENT') throw error; }
    rmdirSync(folder);
  }
}

export function findPhone(model) {
  const rows = run(adb, ['devices', '-l']).toString().split(/\r?\n/);
  const matches = rows.filter(line => /^\S+\s+device\s/.test(line) && line.includes('model:' + model + ' '));
  if (matches.length !== 1) throw new Error('Connect one ' + model);
  const serial = matches[0].split(/\s/)[0];
  return { model, command: (args, options) => run(adb, ['-s', serial, ...args], options), serial };
}
