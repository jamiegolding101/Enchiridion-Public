import test from 'node:test';
import assert from 'node:assert/strict';
import { block, connectedPage } from './build.mjs';

test('the USB inbox starts empty and contains no demonstration patients or remote assets', () => {
  const html = connectedPage();
  assert.match(html, /Pair with Android/);
  assert.match(html, /<div id="desk" hidden>/);
  assert.match(html, /<p id="report"><\/p>/);
  assert.doesNotMatch(html, /Maya Chen|Noah Bell|Alex Rivera|fern-maya|localhost|127\.0\.0\.1|(?:href|src)="https?:/);
});

test('the hub precedes a closed demo and keeps credentials and PDFs off Squarespace', () => {
  const intro = block.split('<details id="es-demo">')[0];
  assert.match(intro, /Practitioner hub/);
  assert.match(intro, /owner approval/);
  assert.match(intro, /cannot be recalled/);
  assert.doesNotMatch(intro, /<input|<form|<script|127\.0\.0\.1|href=/i);
  assert.ok(intro.length < block.length);
});

test('the demo contains only local assets and preset choices', () => {
  assert.doesNotMatch(block, /<(?:script|iframe|form|textarea|object|embed)\b|\son\w+\s*=|@import|\bsrc\s*=/i);
  const jump = 'href="http://127.0.0.1:49770/" target="_blank" rel="noopener noreferrer"';
  assert.ok(block.includes(jump));
  const rest = block.replace(jump, '');
  assert.doesNotMatch(rest, /(?:href="|url\()(?!#)/i);
  assert.doesNotMatch(rest, /share\.equinoxandsolstice|localhost|127\.0\.0\.1|\/v1\//i);
  for (const [input] of block.matchAll(/<input\b[^>]*>/g)) {
    assert.match(input, /type="(radio|checkbox)"/);
  }
  assert.match(block, /Sample QR code containing only ENCHIRIDION DEMO/);
});

test('the report opens first and patient approvals start off', () => {
  const ids = [...block.matchAll(/\bid="([^"]+)"/g)].map(match => match[1]);
  assert.equal(new Set(ids).size, ids.length);
  for (const [, id] of block.matchAll(/#(fern-[a-z-]+):checked/g)) {
    assert.ok(ids.includes(id), 'Missing control ' + id);
  }
  const selected = [...block.matchAll(/<input\b[^>]*id="([^"]+)"[^>]* checked\b/g)];
  assert.deepEqual(selected.map(match => match[1]), [
    'fern-free', 'fern-maya', 'fern-report', 'fern-open', 'fern-sam'
  ]);
});

test('plan scenarios are separate from comparison and progress permission', () => {
  for (const id of ['free','paid','ending','fail','refund'])
    assert.ok(block.includes('name="fern-plan" id="fern-' + id + '"'));
  assert.ok(block.includes('AUD $15/month'));
  assert.match(block, /:not\(:has\(#fern-compare:checked\)\) \.comparison/);
  for (const id of ['compare','progress','new-progress','ai','reviewed'])
    assert.ok(block.includes('type="checkbox" id="fern-' + id + '">'));
});

test('the walkthrough separates permission, request and review and shows the two fictional periods', () => {
  for (const id of ['ai','send','reviewed']) assert.ok(block.includes('type="checkbox" id="fern-' + id + '">'));
  for (const phrase of ['Private preview 0.85','Riley Hart','6¼ h','7¼ h','35 min','3.5 / 5','6.5 / 10',
    '24 of 28 nights','28 of 28 days','Nothing is sent from this page']) assert.ok(block.includes(phrase));
});

test('the sleep comparison counts only logged nights and preserves the exception', () => {
  const hours = [...block.matchAll(/<div>(\d+) h<i/g)].map(match => Number(match[1]));
  assert.equal(hours.length, 6);
  assert.equal(hours.reduce((sum, n) => sum + n, 0) / hours.length, 7);
  assert.match(block, /7 h average/);
  assert.match(block, /Saturday, no log/);
  assert.match(block, /6 h 30 min/);
  assert.match(block, /rose by 30 minutes/);
  assert.match(block, /tired on the 11th and rested on the 14th/);
});
