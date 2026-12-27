/*
 * Tests for .github/scripts/opencode-post-response.js.
 *
 * parseResponse and buildCommentBody are pure; the posted-comment path is a
 * thin wrapper over the API call. The fixtures mirror the real
 * `opencode run --standalone --auto --archived --format json` transcript
 * shape (verified against a live v2.6.7 run):
 *
 *   {"type":"step_start",...,"sessionID":"ses_...","part":{...}}
 *   {"type":"text",...,"sessionID":"ses_...","part":{"type":"text","text":"OK",...}}
 *   {"type":"step_finish",...,"sessionID":"ses_...","part":{...}}
 *   {"type":"error",...,"sessionID":"ses_...","error":{...}}
 */

'use strict';

const test = require('node:test');
const assert = require('node:assert');

const {
  parseResponse,
  buildCommentBody,
} = require('../opencode-post-response.js');

test('parseResponse extracts the text parts in stream order', () => {
  const ndjson = [
    JSON.stringify({ type: 'step_start', sessionID: 'ses_a', part: { type: 'step-start' } }),
    JSON.stringify({ type: 'text', sessionID: 'ses_a', part: { type: 'text', text: 'part one' } }),
    JSON.stringify({ type: 'text', sessionID: 'ses_a', part: { type: 'text', text: 'part two' } }),
    JSON.stringify({ type: 'step_finish', sessionID: 'ses_a', part: { type: 'step-finish' } }),
  ].join('\n');
  const parsed = parseResponse(ndjson);
  assert.strictEqual(parsed.text, 'part one\npart two');
  assert.strictEqual(parsed.sessionId, 'ses_a');
});

test('parseResponse takes the session id from the first line that has one', () => {
  const ndjson = [
    JSON.stringify({ type: 'step_start', part: { type: 'step-start' } }),
    JSON.stringify({ type: 'text', sessionID: 'ses_b', part: { type: 'text', text: 'hi' } }),
  ].join('\n');
  const parsed = parseResponse(ndjson);
  assert.strictEqual(parsed.sessionId, 'ses_b');
});

test('parseResponse ignores error lines and non-text parts', () => {
  const ndjson = [
    JSON.stringify({
      type: 'error', sessionID: 'ses_c',
      error: { type: 'provider.no-route', message: 'Model unavailable' },
    }),
    JSON.stringify({ type: 'step_start', sessionID: 'ses_c', part: { type: 'step-start' } }),
    JSON.stringify({
      type: 'text', sessionID: 'ses_c',
      part: { type: 'text', text: 'recoverable answer' },
    }),
  ].join('\n');
  const parsed = parseResponse(ndjson);
  assert.strictEqual(parsed.text, 'recoverable answer');
  assert.strictEqual(parsed.sessionId, 'ses_c');
});

test('parseResponse survives blank lines and malformed JSON', () => {
  const ndjson = [
    '',
    'not json at all',
    JSON.stringify({ type: 'text', sessionID: 'ses_d', part: { type: 'text', text: 'ok' } }),
    '',
  ].join('\n');
  const parsed = parseResponse(ndjson);
  assert.strictEqual(parsed.text, 'ok');
  assert.strictEqual(parsed.sessionId, 'ses_d');
});

test('parseResponse returns empty text for a transcript without text parts', () => {
  const ndjson = JSON.stringify({ type: 'step_start', sessionID: 'ses_e', part: {} });
  const parsed = parseResponse(ndjson);
  assert.strictEqual(parsed.text, '');
  assert.strictEqual(parsed.sessionId, 'ses_e');
});

test('parseResponse handles null and empty input', () => {
  assert.deepStrictEqual(parseResponse(null), { text: '', sessionId: '' });
  assert.deepStrictEqual(parseResponse(''), { text: '', sessionId: '' });
});

test('buildCommentBody appends the run link and the session-link marker', () => {
  const body = buildCommentBody('the report', 'ses_f', 'LSantha/jnode_ai', '48619593658');
  assert.ok(body.startsWith('the report'));
  assert.ok(body.includes('[github run](LSantha/jnode_ai/actions/runs/48619593658)'));
  assert.ok(body.includes('<!-- opencode.ai/s/ses_f -->'));
});

test('buildCommentBody omits the run link when the run id is missing', () => {
  const body = buildCommentBody('the report', 'ses_g', 'LSantha/jnode_ai', '');
  assert.ok(!body.includes('[github run]'));
  assert.ok(body.includes('<!-- opencode.ai/s/ses_g -->'));
});

test('buildCommentBody omits the marker when the session id is missing', () => {
  const body = buildCommentBody('the report', '', 'LSantha/jnode_ai', '123');
  assert.ok(body.includes('[github run]'));
  assert.ok(!body.includes('opencode.ai/s/'));
});
