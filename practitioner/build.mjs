// Keep the practice demo separate from the offline journal and the Android assets.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const read = file => readFileSync(new URL(file, import.meta.url), 'utf8').trim();
const content = read('portal.html')
  .replace('<!-- VALLEY -->', read('valley.svg'))
  .replace('<!-- QR -->', read('sample-qr.svg'));

// Keep the trial behind an explicit disclosure. A loopback link only works on the host PC.
export const block = read('hub-intro.html') +
  '<details id="es-demo"><summary>Explore the fictional Fern Practice demo</summary>' +
  '<style>\n' + read('portal.css') + '\n</style>\n' + content + '</details>';

// Use the same artwork and masthead on the computer. The USB inbox must never
// start with a pre-filled report, a simulated approval, or a fixed appointment.
const masthead = content.split('<div class="workspace">')[0]
  .replace('Fictional demo', 'Fictional USB trial')
  .replace('Demonstration practice', 'Android report inbox')
  .replace('Wednesday, 16 December 2026', 'Sam Reed · Appointment preparation');
export function connectedPage(wireless = false) {
  const page = read('inbox.html').replace('<!-- MASTHEAD -->', masthead);
  if (!wireless) return page
    .replace('<!-- PAIRING INSTRUCTIONS -->', 'Enter the eight digits on the Enchiridion trial screen. Either connected test phone shows the same code. Reports only appear after the patient approves a copy.')
    .replace('<!-- CODE FORMAT -->', 'maxlength="8" placeholder="8 digits"');
  return page.replaceAll('USB', 'Wi-Fi')
    .replace('the trial lasts up to 12 minutes', 'the trial lasts up to 75 minutes. The phone sets report access for up to 60 minutes')
    .replace('This computer and Wi-Fi phones', 'Keep the phone screen open')
    .replace('Pair with Android', 'Pair over Wi-Fi')
    .replace('<!-- PAIRING INSTRUCTIONS -->',
      'On the same Wi-Fi, open Enchiridion → Menu → Fern Practice. Choose Maya, Noah or Riley and enter the 11 digits on the phone. You’ll review the copy on the phone before sharing.')
    .replace('<!-- CODE FORMAT -->', 'data-wireless="true" maxlength="13" placeholder="000 0000 0000"')
    .replace('<!-- ADD PHONE -->', '<button class="secondary" type="button" id="another" hidden>Pair another phone</button>');
}
const preview = `<!doctype html>
<html lang="en-AU">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>Practitioner portal · Enchiridion</title>
  <style>body {background:#f7f6f0;margin:0 4%;}</style>
</head>
<body>
${block}
</body>
</html>`;

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const out = new URL('../build/practitioner/', import.meta.url);
  mkdirSync(out, {recursive: true});
  // Only the fragment belongs in the Squarespace HTML block.
  writeFileSync(new URL('squarespace.txt', out), block);
  writeFileSync(new URL('index.html', out), preview);
  console.log('Built the standalone demo and Squarespace block in ' + fileURLToPath(out));
}
