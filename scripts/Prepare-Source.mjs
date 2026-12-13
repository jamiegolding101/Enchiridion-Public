// Prepare a source-only checkpoint. Never traverse runtime data or build output.
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {createHash} from 'node:crypto';

const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const roots = ['.github', 'android', 'auth', 'docs', 'ios', 'qa', 'scripts', 'tests', 'web'];
const rootFiles = ['.gitattributes', '.gitignore', 'README.md', 'build.mjs', 'serve.mjs'];
const extensions = new Set(['.yml', '.yaml', '.java', '.swift', '.gradle', '.xml', '.ps1', '.sh', '.mjs', '.cjs', '.js', '.md', '.css', '.html']);
const skipped = new Set(['build', '.git', '.gradle', '.idea', 'node_modules', 'DerivedData']);
const files = [];
function add(relative) {
  const absolute = path.resolve(root, relative);
  const stat = fs.lstatSync(absolute);
  if (stat.isSymbolicLink()) throw Error('Source symlinks need review: ' + relative);
  if (!stat.isFile()) throw Error('Not a source file: ' + relative);
  const content = fs.readFileSync(absolute, 'utf8');
  if (content.includes('\0') || content.includes('\uFFFD')) throw Error('Non-UTF8 source needs review: ' + relative);
  // Report paths only; never print a possible credential.
  const sensitive = [/-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----/,
    /\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b/, /\bsk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{24,}\b/];
  if (sensitive.some(pattern => pattern.test(content))) throw Error('Possible credential needs review: ' + relative);
  files.push({path: relative.replaceAll(path.sep, '/'), mode: relative.endsWith('.sh') ? '100755' : '100644',
    type: 'blob', content});
}
function walk(relative) {
  for (const name of fs.readdirSync(path.join(root, relative)).sort()) {
    if (skipped.has(name) || name === 'local.properties' || name.startsWith('.')) continue;
    const child = path.join(relative, name), stat = fs.lstatSync(path.join(root, child));
    if (stat.isSymbolicLink()) throw Error('Source symlinks need review: ' + child);
    if (stat.isDirectory()) walk(child);
    else if (extensions.has(path.extname(name)) ||
             (relative === 'scripts' && ['Inspect-iOS-Archive.py', 'Export-iOS.py'].includes(name)) ||
             child === path.join('tests', 'ios-export.py')) add(child);
    else throw Error('Unexpected source input needs review: ' + child);
  }
}
rootFiles.forEach(add);
roots.forEach(walk);
files.sort((a, b) => a.path.localeCompare(b.path, 'en'));
const batches = [];
let current = [], bytes = 0;
for (const file of files) {
  const size = Buffer.byteLength(file.content);
  if (current.length && bytes + size > 80_000) { batches.push(current); current = []; bytes = 0; }
  current.push(file); bytes += size;
}
if (current.length) batches.push(current);
const output = path.join(root, 'build', 'source-checkpoint');
fs.mkdirSync(output, {recursive: true});
const manifest = files.map(({path, content, mode}) => ({path, mode, bytes: Buffer.byteLength(content),
  sha256: createHash('sha256').update(content).digest('hex')}));
fs.writeFileSync(path.join(output, 'manifest.json'), JSON.stringify(manifest, null, 2) + '\n');
batches.forEach((batch, index) => fs.writeFileSync(path.join(output, `batch-${index}.json`), JSON.stringify(batch)));
console.log(JSON.stringify({files: files.length, batches: batches.length, bytes: manifest.reduce((n, item) => n + item.bytes, 0),
  manifest: 'build/source-checkpoint/manifest.json', paths: manifest.map(item => item.path)}));
