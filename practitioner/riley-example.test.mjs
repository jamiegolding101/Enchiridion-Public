import test from 'node:test';
import assert from 'node:assert/strict';
import { evidenceFor } from '../backend/fern-chatgpt.mjs';
import { examples } from './service.mjs';
import { formatRiley } from './riley-example.mjs';

function sampleFor(name) {
  const report = examples.get(name).copies[1];
  return ['Riley Hart · Fictional appointment preparation','ChatGPT · sample · 2026-12-23T22:00:00.000Z',
    'Draft for practitioner review','','Example [1] <script>discard()</script> [2]',
    '','Approved fictional sources',...evidenceFor(report),''].join('\n');
}

test('Riley’s offline copy escapes the model text and shows the earlier figures first', () => {
  const html = formatRiley(sampleFor('riley'));
  assert.ok(html.includes('&lt;script&gt;discard()&lt;/script&gt;'));
  assert.doesNotMatch(html,/<script|https?:|veranda|garden/i);
  assert.match(html,/6\.25 hours.*7\.25 hours.*\+1 hour.*24\/28 days/);
  assert.match(html,/15 min.*35 min.*\+20 min/);
  assert.match(html,/2\.5 \/ 5.*3\.5 \/ 5.*4\.5 \/ 10.*6\.5 \/ 10.*28\/28 days/);
});

test('a different patient, unsupported source, or missing citation cannot be rendered as Riley', () => {
  const text = sampleFor('riley');
  for (const invalid of [sampleFor('maya'),text.replace('35 min','55 min'),text.replace('[2]',''),text+'Extra writing'])
    assert.throws(() => formatRiley(invalid));
});
