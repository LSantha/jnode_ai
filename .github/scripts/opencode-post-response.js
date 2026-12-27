/*
 * OpenCode v2 post-response step: posts the agent's final response from an
 * `opencode run --format json` transcript as a comment on the triggering
 * issue or PR.
 *
 * The v1 `opencode github run` integration posted the final response itself;
 * the v2 CLI has no `github` subcommand (the direct-run CI pattern replaces
 * it - see the workflows), so this step posts it instead.
 *
 * The posted comment carries two footers:
 *  - a [github run] link, like the v1.19.6-era integration did;
 *  - an invisible `opencode.ai/s/<sessionID>` marker. Fourteen places across
 *    the workflows and scripts treat that exact string as the agent-comment
 *    discriminator (self-trigger rejection in opencode.yml, triage.yml,
 *    ticket-runner.yml, auto-triage.yml, and the /oc approve agent filter),
 *    so a comment posted for an agent run must keep carrying it. The string
 *    is the contract, not a live URL: session sharing was discontinued
 *    upstream, which is also why v1.19.6-era comments stopped carrying it.
 *
 * Triggered by: .github/workflows/opencode.yml, triage.yml, wiki-update.yml.
 * Reads: OPENCODE_RESPONSE_FILE env (newline-delimited JSON transcript of
 *        the `opencode run` step; missing or textless transcripts post
 *        nothing and the step still succeeds).
 * Writes: one comment on context.payload.issue, when the event has one
 *         (schedule-triggered wiki runs have no payload.issue and post
 *         nothing).
 *
 * Idempotent in the safe direction: it only ever adds the one comment for
 * the run that just executed; the post-step's label logic (report-signals)
 * scans the comment stream the same way it did when the v1 CLI posted.
 */

'use strict';

/**
 * Extract the agent's response text and session id from a newline-delimited
 * JSON transcript of `opencode run --format json`.
 *
 * Text parts of every assistant message are concatenated in stream order:
 * one `opencode run` is one prompt and one response, so the accumulated
 * text is the final response, exactly what the v1 integration posted.
 * Non-text events (step_start, step_finish, tool calls, error lines) are
 * ignored; the session id is taken from the first line that carries one.
 */
function parseResponse(ndjson) {
  const texts = [];
  let sessionId = '';
  const lines = String(ndjson || '').split('\n');
  for (let i = 0; i < lines.length; i++) {
    const trimmed = lines[i].trim();
    if (!trimmed) continue;
    let evt;
    try {
      evt = JSON.parse(trimmed);
    } catch (err) {
      continue;
    }
    if (!sessionId && evt.sessionID) sessionId = evt.sessionID;
    if (evt.type === 'text' && evt.part && typeof evt.part.text === 'string') {
      texts.push(evt.part.text);
    }
  }
  return { text: texts.join('\n').trim(), sessionId };
}

/**
 * Compose the comment body: the response text, the [github run] footer and
 * the invisible session-link marker (see the header comment for why the
 * marker string is load-bearing).
 */
function buildCommentBody(text, sessionId, repoSlug, runId) {
  let body = text;
  if (repoSlug && runId) {
    body += '\n\n[github run](' + repoSlug + '/actions/runs/' + runId + ')';
  }
  if (sessionId) {
    body += '\n<!-- opencode.ai/s/' + sessionId + ' -->';
  }
  return body;
}

const _runPostResponse = async ({ github, context, core }) => {
  const issue = context.payload.issue;
  if (!issue || !issue.number) {
    core.info('No triggering issue in this event; nothing to post.');
    return;
  }
  const file = process.env.OPENCODE_RESPONSE_FILE || '';
  if (!file) {
    core.info('OPENCODE_RESPONSE_FILE not set; nothing to post.');
    return;
  }
  const fs = require('fs');
  let ndjson = '';
  try {
    ndjson = fs.readFileSync(file, 'utf8');
  } catch (err) {
    core.info('No response transcript to post (' + err.message + ').');
    return;
  }
  const { text, sessionId } = parseResponse(ndjson);
  if (!text) {
    core.info('Response transcript contains no text; nothing to post.');
    return;
  }
  const { owner, repo } = context.repo;
  const body = buildCommentBody(
    text,
    sessionId,
    owner + '/' + repo,
    process.env.GITHUB_RUN_ID || ''
  );
  await github.rest.issues.createComment({
    owner,
    repo,
    issue_number: issue.number,
    body,
  });
  core.info('Posted agent response on #' + issue.number +
    ' (session ' + (sessionId || 'unknown') + ')');
};

module.exports = _runPostResponse;
module.exports.parseResponse = parseResponse;
module.exports.buildCommentBody = buildCommentBody;
