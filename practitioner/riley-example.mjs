// Print a single explicitly exported fictional QA reply beside its exact sources.
// This script has no phone access, network requests, account session or inbox.
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { examples } from './service.mjs';
import { evidenceFor } from '../backend/fern-chatgpt.mjs';

const sources = evidenceFor(examples.get('riley').copies[1]);
const escape = value => value.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
export function formatRiley(text) {
  const [title,provider,subtitle,blank,...lines] = text.split('\n');
  const sourceText = '\n\nApproved fictional sources\n' + sources.join('\n') + '\n';
  if (title !== 'Riley Hart · Fictional appointment preparation'
      || !/^ChatGPT · [\w.:-]+ · \d{4}-\d{2}-\d{2}T[\d:.]+Z$/.test(provider)
      || subtitle !== 'Draft for practitioner review' || blank !== '' || !text.endsWith(sourceText))
    throw new Error('Expected the fixed Riley test export.');
  const reply = lines.join('\n').slice(0,-sourceText.length);
  if (!reply.includes('[1]') || !reply.includes('[2]') || reply.length > 2400)
    throw new Error('Expected a complete two-source brief.');
  const [, ...metrics] = sources[1].split('\n\n');
  const rows = metrics.map(group => {
    const [name,recent,earlier,change] = group.split('\n');
    const [before,coverage] = earlier.slice('Earlier: '.length).split(' · ');
    const after = recent.slice('Selected: '.length).split(' · ')[0];
    const delta = change.slice('Observed difference: '.length).replace('1 hours','1 hour');
    return '<tr><th scope="row">' + escape(name) + '</th>'
      + [before,after,delta,coverage].map(cell=>'<td>'+escape(cell)+'</td>').join('') + '</tr>';
  }).join('');
  return `<!doctype html>
<html lang="en-AU"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'">
<title>Riley Hart · ChatGPT appointment brief</title>
<style>
*{box-sizing:border-box}body{background:#f6f5ef;color:#173f35;font:16px/1.52 system-ui,sans-serif;margin:0}
main{width:min(880px,96%);margin:22px auto;background:#fffefa;padding:clamp(16px,4vw,44px);border:1px solid #d8e1d8;border-radius:18px}
header,footer{display:flex;flex-wrap:wrap;justify-content:space-between;gap:8px;border-bottom:1px solid #d8e1d8;padding:0 0 16px}
small,footer{font-size:13px;color:#476459;overflow-wrap:anywhere}h1,h2{font:normal clamp(30px,4vw,44px)/1.14 Georgia;margin:20px 0 5px}h2{font-size:23px}
section{padding:20px 22px;background:#ecf4eb;border-radius:12px;margin-top:20px}section p{white-space:pre-wrap;overflow-wrap:anywhere;font-size:17px;margin-bottom:0}
blockquote{font:21px/1.45 Georgia;margin:12px 0}table{width:100%;border-collapse:collapse;font-size:clamp(11px,1.8vw,15px);font-variant-numeric:tabular-nums}
th,td{text-align:right;padding:12px 4px;border-bottom:1px solid #d8e1d8}th:first-child{text-align:left}td:nth-child(3){font-weight:bold;background:#ecf4eb}
footer{border-bottom:0;border-top:1px solid #d8e1d8;padding-top:14px;margin-top:18px}
@media print{main{margin:0;padding:8px;width:100%;border:none}body{background:white}section{border:1px solid #b8ccbf}}
</style>
<main>
<header><strong>Enchiridion · Fern Practice</strong><small>Fictional patient · Android 0.85</small></header>
<h1>Riley Hart</h1><small>Appointment preparation · 29 October to 23 December 2026</small>
<section><strong>ChatGPT draft · For practitioner review</strong><p>${escape(reply)}</p></section>
<h2>[1] Riley’s question</h2><blockquote>“${escape(sources[0].slice('[1] Statement · '.length))}”</blockquote>
<h2>[2] What the report shows</h2>
<p>Daily averages over two four-week periods. The final column shows the number of logged days in each period.</p>
<table><thead><tr><th>Tracker</th><th>29 Oct<br>– 25 Nov</th><th>26 Nov<br>– 23 Dec</th><th>Change</th><th>Logged<br>per period</th></tr></thead><tbody>${rows}</tbody></table>
<p><strong>Reading the figures</strong> · 6.25 hours is 6 h 15 min. A recorded rest day counts as zero exercise. Missing entries are left out.</p>
<p>Only the question and aggregate figures were supplied as evidence. The averages cannot tell us which mornings felt tiring or why. Daily notes stayed out of the request.</p>
<footer><span>${escape(provider)}</span><span>Fictional QA copy · Check before use</span></footer></main></html>`;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const filename = process.argv[2];
  if (!/^riley-live-[0-9T-]+Z\.txt$/.test(filename)) throw new Error('Use the filename printed by the live test.');
  const input = new URL('../build/practitioner/' + filename,import.meta.url);
  const output = new URL(filename.replace('.txt','.html'),input);
  writeFileSync(output,formatRiley(readFileSync(input,'utf8')),{flag:'wx'});
  console.log(fileURLToPath(output));
}
