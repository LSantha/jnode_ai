/*
 * Per-ticket runner: multi-turn orchestration for individual issues.
 *
 * Drives a single issue through the DEV -> REVIEW -> FEEDBACK -> VALIDATION -> HUMAN_REVIEW -> MERGE
 * state machine, with retries and turn limits -- the same phases as the batch
 * orchestrator, but without the queue/master-issue machinery.
 *
 * State is stored as a hidden HTML comment in the issue body:
 *   <!-- TICKET_RUNNER_STATE: { ... JSON ... } -->
 *
 * Triggered by:
 *   - issue_comment:  /run (starts a new run or re-triggers a stalled one)
 *   - workflow_run:   opencode completes (advances phase)
 *   - pull_request_review: human approves/requests-changes (HUMAN_REVIEW phase)
 *
 * Module shape matches orchestrator.js: exports a single async function
 * taking { github, context, core }.
 */

'use strict';

const createHelpers = require("./orchestrator-helpers.js");
const MAX_HISTORY_ENTRIES = createHelpers.MAX_HISTORY_ENTRIES;
const { isRefusalComment, isNeedsInfoComment, isTriageComment, isTriggerComment } = require("./report-signals.js");

const STATE_RE = /<!-- TICKET_RUNNER_STATE:\s*([\s\S]*?)\s*-->/;
const ORCHESTRATOR_STATE_RE = /<!-- ORCHESTRATOR_STATE:/;

function isTerminalPhase(phase) {
  return phase === "DONE" || phase === "FAILED" || phase === "CANCELLED";
}

function parseState(body) {
  if (!body) return null;
  var m = body.match(STATE_RE);
  if (!m) return null;
  try { return JSON.parse(m[1]); } catch (_) { return null; }
}

function initState(maxTurns) {
  return {
    phase: "DEV",
    pr: null,
    turn: 0,
    max_turns: typeof maxTurns === "number" && maxTurns > 0 ? maxTurns : createHelpers.DEFAULT_MAX_TURNS,
    retries: 0,
    review_in_progress: false,
    review_pending_ci: false,
    validation_in_progress: false,
    validation_passed: false,
    started: new Date().toISOString(),
    history: []
  };
}

function serializeState(state) {
  var capped = Object.assign({}, state);
  // Only rewrite an existing history array: a state without one round-trips
  // unchanged, and adding an empty array would break deep-equality checks.
  if (Array.isArray(state.history)) {
    capped.history = state.history.slice(-MAX_HISTORY_ENTRIES);
  }
  return "<!-- TICKET_RUNNER_STATE:\n" + JSON.stringify(capped, null, 2) + "\n-->";
}

function replaceOrAppendState(body, state) {
  var block = serializeState(state);
  if (STATE_RE.test(body)) {
    return body.replace(STATE_RE, block);
  }
  return (body || "") + "\n\n" + block;
}

function renderStatusSection(state, issueNumber) {
  var phaseEmoji = {
    DEV: "🔨", REVIEW: "🔍", FEEDBACK: "🔧",
    VALIDATION: "🧪", HUMAN_REVIEW: "👤", MERGE: "🚀",
    DONE: "✅", FAILED: "❌", CANCELLED: "🚫"
  };
  var emoji = phaseEmoji[state.phase] || "⏳";
  var lines = [
    "",
    "---",
    "### " + emoji + " Ticket Runner Status",
    "",
    "| Field | Value |",
    "| --- | --- |",
    "| **Phase** | " + state.phase + " |",
    "| **Turn** | " + state.turn + "/" + state.max_turns + " |",
    "| **Retries** | " + state.retries + "/3 |",
    "| **PR** | " + (state.pr ? "#" + state.pr : "-") + " |",
    "| **Review in progress** | " + (state.review_in_progress ? "yes" : "no") + " |",
    "| **Started** | " + state.started + " |",
    ""
  ];
  return lines.join("\n");
}

var STATUS_SECTION_RE = /\r?\n---\r?\n### [^\r\n]* Ticket Runner Status\r?\n[\s\S]*?(?=\r?\n<!-- TICKET_RUNNER_STATE:|\r?\n---\r?\n|$)/;

function replaceOrAppendStatus(body, state, issueNumber) {
  var section = renderStatusSection(state, issueNumber);
  var stateBlock = serializeState(state);
  var newBody = body || "";

  if (STATUS_SECTION_RE.test(newBody)) {
    newBody = newBody.replace(STATUS_SECTION_RE, section);
  } else if (STATE_RE.test(newBody)) {
    newBody = newBody.replace(STATE_RE, section + "\n" + stateBlock);
    return newBody;
  } else {
    return newBody + section + "\n" + stateBlock;
  }

  if (STATE_RE.test(newBody)) {
    newBody = newBody.replace(STATE_RE, stateBlock);
  } else {
    newBody = newBody + "\n" + stateBlock;
  }

  return newBody;
}

module.exports = async ({ github, context, core }) => {
  const h = createHelpers({ github, context, core });
  const owner = context.repo.owner;
  const repo  = context.repo.repo;

  // Auto-start policy (shared by issues:labeled and workflow_run paths).
  const ACTIONABLE_KINDS = ["kind/bug", "kind/feature", "kind/chore", "kind/wiki", "kind/test"];
  const AUTO_BLOCKING_LABELS = ["agent/done", "agent/investigated", "agent/skip", "agent/blocked",
    "agent/needs-info", "agent/duplicate", "agent/failed", "agent/in-progress"];
  // Repo-wide cap on auto-started ticket executions (DEV runs). Start at 1
  // until serial execution is validated; triage runs are not gated by this
  // (they stay short and parallel). A ticket that cleared triage and the
  // auto-start guards while the cap is full carries QUEUED_LABEL instead of
  // starting, and drainQueue starts the oldest one when an execution
  // completes. See the queue gate in autoInitRun.
  const MAX_CONCURRENT_TICKET_EXECUTIONS = 1;
  const QUEUED_LABEL = "agent/queued";
  // A comment carrying a slash-command is a TRIGGER, never a REPORT.
  // Triggers routinely quote report strings (e.g. "## Triage", "Verdict: ..."),
  // so every report scan must skip them or it matches its own trigger.
  const TRIAGE_REQUEST_RE = /(^|\s)\/oc\s+triage(?:\s|$)/i;

  // ---- Determine issue number depending on event type ----

  if (context.eventName === "issue_comment") {
    await handleIssueComment();
  } else if (context.eventName === "issues") {
    await handleIssuesLabeled();
  } else if (context.eventName === "workflow_run") {
    await handleWorkflowRun();
  } else if (context.eventName === "pull_request_review") {
    await handlePullRequestReview();
  } else {
    core.info("Ticket runner: unhandled event " + context.eventName);
  }

  // ================================================================
  // EVENT HANDLERS
  // ================================================================

  async function handleIssueComment() {
    var comment = context.payload.comment || {};
    var body = (comment.body || "").trim();
    // Single literal space after `/oc`, matching the workflow trigger's
    // startsWith('/oc approve'), so the handler and the dispatcher agree: a
    // double space is handled by neither rather than by one of them.
    var approveCmd = body.match(/^\/oc approve(?: (--force))?\s*$/);
    var isRun = body === "/run" || body.startsWith("/run ") || body.startsWith("/run\n") || body.startsWith("/run\r");
    if (!isRun && !approveCmd) return;

    // Only collaborators/members/owners
    var assoc = comment.author_association || "";
    if (!["COLLABORATOR", "MEMBER", "OWNER"].includes(assoc)) {
      core.info("Ignoring issue command from non-collaborator: " + assoc);
      return;
    }

    // The collaborator gate above is not an agent guard: the agent posts with
    // GH_PAT, so its comments arrive as the PAT owner (OWNER) and clear that
    // check. Every agent comment embeds a session link, and opencode.yml already
    // ignores those for the same reason. Without this, an agent that parks its
    // own ticket in HUMAN_REVIEW could quote the `/oc approve` this repo
    // documents and merge its own PR - the phase gate does not help, because
    // HUMAN_REVIEW is exactly the phase the command acts on.
    if (/opencode\.ai\/s\//.test(body)) {
      core.info("Ticket runner: ignoring agent-authored issue command");
      return;
    }

    var issue = context.payload.issue;
    if (!issue) return;
    var issueNumber = issue.number;

    // `/oc approve` is the maintainer's stand-in for a native GitHub approval on
    // a PR they authored. GitHub refuses self-approval, which is the norm on a
    // single-maintainer repo, so this command is the honest equivalent: it is
    // PR-only and merges through the same approve-and-merge path as a native
    // review, so it inherits the CI re-check (and the `--force` override).
    if (approveCmd) {
      await handleApproveCommand(issue, approveCmd[1] === "--force");
      return;
    }

    // Refuse if this is a PR context
    if (issue.pull_request) {
      core.info("Ticket runner: /run on a PR is not supported. Use /oc directly.");
      await github.rest.issues.createComment({
        owner, repo, issue_number: issueNumber,
        body: "⚠️ \`/run\` is designed for issues only. To trigger tasks on this pull request, use \`/oc\` directly (e.g. \`/oc review\` or \`/oc fix <feedback>\`)."
      });
      return;
    }

    core.info("Ticket runner: /run on issue #" + issueNumber);

    // Fetch latest issue body
    var issueData = await github.rest.issues.get({
      owner, repo, issue_number: issueNumber
    });
    var issueBody = issueData.data.body || "";

    // Guard: refuse if orchestrator is driving this issue (master issue or queue member)
    var orchCheck = await checkOrchestratorManaged(issueNumber, issueBody);
    if (orchCheck.managed) {
      core.info("Issue #" + issueNumber + " is managed by orchestrator. Refusing /run.");
      var msg = orchCheck.isSelf
        ? "⚠️ This is an orchestrator master issue. Use \`/orchestrate\` on this issue instead."
        : "⚠️ This issue is currently managed by the batch orchestrator (master issue #" + orchCheck.masterNumber + "). Use \`/orchestrate\` on the master issue instead.";
      await github.rest.issues.createComment({
        owner, repo, issue_number: issueNumber,
        body: msg
      });
      return;
    }

    var turnsMatch = body.match(/--(?:max-)?turns\s+(\d+)/);
    var customMaxTurns = turnsMatch ? parseInt(turnsMatch[1], 10) : h.DEFAULT_MAX_TURNS;

    var state = parseState(issueBody);

    if (body.includes("--reset") || body.includes("--fresh")) {
      core.info("Ticket runner: reset requested via command flag.");
      state = null;
    } else if (state && isTerminalPhase(state.phase)) {
      core.info("Previous run reached terminal phase " + state.phase + ". Starting fresh.");
      state = null;
    }

    if (!state) {
      // Triage-first: manual /run must not skip triage. Without a clear
      // ## Triage report, start triage and let DEV begin once it lands (the
      // Triage workflow_run wakeup). The /run comment is itself the maintainer
      // kickoff that lets an untrusted-author ticket through autoStartGuards.
      var triage = await triageStatus(issueNumber);
      if (!triage.present || !triage.clear || triage.count > 3) {
        if (!triage.requested) {
          if (await hasActiveRunFor(issueNumber)) {
            core.info("Ticket runner: #" + issueNumber + " triage request deferred: a run is already in flight.");
          } else {
            await h.triggerTask(issueNumber, "/oc triage issue #" + issueNumber + "\n\nTriage run ONLY. Load the jnode-triage-issue skill and obey it. Output is exactly one ## Triage comment plus kind/area label edits. FORBIDDEN in this run: git checkout -b, git push, gh pr create, any branch, any PR.");
          }
        }
        core.info("Ticket runner: #" + issueNumber + " /run deferred: waiting for a clear ## Triage report.");
        return;
      }
      // Clear triage: initialize and start DEV. A live agent run means the
      // stall this /run is nudging is already being worked, so starting a
      // second one is the #824 duplicate; defer to the in-flight run's
      // completion instead (a genuinely stalled run is not in flight, so the
      // escape hatch still works when it is needed).
      if (await hasActiveRunFor(issueNumber)) {
        core.info("Ticket runner: #" + issueNumber + " /run deferred: an agent run is already in flight.");
        return;
      }
      state = initState(customMaxTurns);
      state.history.push({ event: "start", timestamp: new Date().toISOString() });

      var newBody = replaceOrAppendStatus(issueBody, state, issueNumber);
      await github.rest.issues.update({
        owner, repo, issue_number: issueNumber, body: newBody
      });

      // Trigger the DEV phase
      await h.triggerTask(issueNumber);
      // A manual /run bypasses the queue cap, so clear a leftover queue label.
      await dequeueTicket(issueNumber);
      core.info("Ticket runner: DEV phase triggered for #" + issueNumber);
    } else {
      // Re-trigger current phase
      if (state.phase === "HUMAN_REVIEW") {
        core.info("Ticket runner: #" + issueNumber + " is waiting for human review.");
        await github.rest.issues.createComment({
          owner, repo, issue_number: issueNumber,
          body: "Ticket runner is currently waiting for human approval on PR #" + state.pr + ". Approve or request changes via the PR Review UI, or post `/oc approve` on the PR (the working path when you authored the PR and GitHub disables self-approval)."
        });
        return;
      }
      // /run is an escape hatch for a stall, not an override of the CI gate.
      // Re-requesting review on a red-CI PR would post the one prompt that the
      // human-approval re-check later refuses to act on, and leaving
      // review_in_progress false here would double-prompt on the next green CI
      // wakeup. Park instead; the wakeup posts the prompt on green.
      if (state.phase === "REVIEW" && state.pr && !(await h.isCIGreen(state.pr))) {
        h.parkForCI(state, state.pr, {
          event: "review_deferred_ci", reason: "manual run while CI not green"
        });
        await updateIssueState(issueNumber, state);
        await github.rest.issues.createComment({
          owner, repo, issue_number: issueNumber,
          body: "Review is waiting for Java CI to go green on PR #" + state.pr + ". Not re-requesting review yet; the runner posts it as soon as CI completes."
        });
        core.info("Ticket runner: #" + issueNumber + " /run deferred: PR #" + state.pr + " CI not green.");
        return;
      }
      core.info("Ticket runner: re-triggering phase " + state.phase + " for #" + issueNumber);
      if (state.phase === "REVIEW") {
        // The red-CI gate above has already returned, so CI is green here.
        await updateIssueState(issueNumber, state);
        await requestReview(state, state.pr);
        await updateIssueState(issueNumber, state);
      } else if (state.phase === "VALIDATION") {
        await requestValidation(state, state.pr || issueNumber);
        await updateIssueState(issueNumber, state);
      } else {
        var msg = phaseMessage(state);
        await h.triggerTask(state.pr || issueNumber, msg);
      }
    }
  }

  async function checkOrchestratorManaged(issueNumber, issueBody) {
    if (ORCHESTRATOR_STATE_RE.test(issueBody)) {
      return { managed: true, isSelf: true, masterNumber: issueNumber };
    }

    try {
      var masters = await github.rest.issues.listForRepo({
        owner, repo, labels: "kind/orchestrator", state: "open", per_page: 10
      });
      for (var i = 0; i < masters.data.length; i++) {
        var m = masters.data[i];
        if (m.number === issueNumber) {
          return { managed: true, isSelf: true, masterNumber: issueNumber };
        }
        var mBody = m.body || "";
        var match = mBody.match(/<!-- ORCHESTRATOR_STATE:\s*([\s\S]*?)\s*-->/);
        if (match) {
          try {
            var mState = JSON.parse(match[1]);
            if (mState && mState.status === "IN_PROGRESS") {
              var curr = mState.current_task;
              var currNum = (typeof curr === "object" && curr !== null) ? curr.issue : curr;
              var inCurrent = currNum === issueNumber;
              var inQueue = Array.isArray(mState.queue) && mState.queue.includes(issueNumber);
              if (inCurrent || inQueue) {
                return { managed: true, isSelf: false, masterNumber: m.number };
              }
            }
          } catch (_) {}
        }
      }
    } catch (err) {
      core.warning("checkOrchestratorManaged error: " + err.message);
    }

    return { managed: false };
  }

  // ---- Auto-start (no manual /run needed) ----
  // Triage-first ordering: triage owns kind/area labels, auto-run only
  // proceeds once a CLEAR ## Triage comment exists. All auto paths share
  // these guards; manual /run is unaffected.

  // An issue from an untrusted author may still be processed once a maintainer
  // explicitly kicks it off. The kickoff is a human trigger comment (`/oc
  // triage` or `/run`); agent comments carry an `opencode.ai/s/` session link
  // and are excluded. Auto-triage is disabled for untrusted authors (see
  // auto-triage.yml), so a trigger comment on an untrusted issue can only come
  // from the maintainer.
  async function hasMaintainerKickoff(issueNumber) {
    var res = await github.rest.issues.listComments({ owner, repo, issue_number: issueNumber, per_page: 100 });
    var list = (res && res.data) ? res.data : res;
    for (var i = 0; i < list.length; i++) {
      var b = (list[i] && list[i].body) || "";
      if (isTriggerComment(b) && !/opencode\.ai\/s\//.test(b)) return true;
    }
    return false;
  }

  // Shared guards for every auto-start path. Returns { ok, reason?, labels? }.
  async function autoStartGuards(issueNumber) {
    var d;
    try {
      var res = await github.rest.issues.get({ owner, repo, issue_number: issueNumber });
      d = res.data;
    } catch (err) {
      return { ok: false, reason: "fetch failed: " + err.message };
    }
    if (d.pull_request) return { ok: false, reason: "is a PR" };
    if (d.state && d.state !== "open") return { ok: false, reason: "issue is " + d.state };
    if (!h.isTrustedAuthor(d.user) && !(await hasMaintainerKickoff(issueNumber))) {
      return { ok: false, reason: "author not trusted" };
    }
    var labels = h.extractLabels(d);
    if (labels.includes("no-auto")) return { ok: false, reason: "no-auto" };
    if (labels.includes("kind/orchestrator")) return { ok: false, reason: "orchestrator master" };
    if (ORCHESTRATOR_STATE_RE.test(d.body || "")) return { ok: false, reason: "holds orchestrator state" };
    if (parseState(d.body)) return { ok: false, reason: "already has runner state" };
    for (var i = 0; i < AUTO_BLOCKING_LABELS.length; i++) {
      if (labels.includes(AUTO_BLOCKING_LABELS[i])) return { ok: false, reason: "has " + AUTO_BLOCKING_LABELS[i] };
    }
    if (!ACTIONABLE_KINDS.some(function (k) { return labels.includes(k); })) {
      return { ok: false, reason: "no actionable kind" };
    }
    var orch = await checkOrchestratorManaged(issueNumber, d.body || "");
    if (orch.managed) return { ok: false, reason: "orchestrator-managed" };
    return { ok: true, labels: labels };
  }

  // Latest ## Triage clarity: present = triaged at least once,
  // clear = latest triage has no vague literals and is not a refusal.
  async function triageStatus(issueNumber) {
    var res = await github.rest.issues.listComments({ owner, repo, issue_number: issueNumber, per_page: 100 });
    var list = (res && res.data) ? res.data : res;
    var count = 0;
    var clear = false;
    var requested = false;
    for (var i = 0; i < list.length; i++) {
      var b = (list[i] && list[i].body) || "";
      if (TRIAGE_REQUEST_RE.test(b)) requested = true;
      if (isTriggerComment(b)) continue;
      if (isTriageComment(b)) {
        count++;
        clear = !isNeedsInfoComment(b) && !isRefusalComment(b);
      }
    }
    return { present: count > 0, clear: clear, count: count, requested: requested };
  }

  // Create fresh runner state and trigger DEV. Caller ran autoStartGuards first.
  async function autoInitRun(issueNumber, reason) {
    var res = await github.rest.issues.get({ owner, repo, issue_number: issueNumber });
    var body = (res.data && res.data.body) || "";
    if (parseState(body)) {
      core.info("Ticket runner: auto-start skipped for #" + issueNumber + ", state appeared meanwhile.");
      return false;
    }
    if (await hasActiveRunFor(issueNumber)) {
      // Nothing durable is written before this point, so deferring costs
      // nothing: the in-flight run's completion wakes this path again.
      core.info("Ticket runner: auto-start deferred for #" + issueNumber + ", an agent run is already in flight.");
      return false;
    }
    // Serialize against a sibling wakeup. A labeled event and a Triage
    // completion can wake this runner within the same second - that is how
    // #824 got two agents and #834 got two identical "/oc Please proceed"
    // comments 2s apart: both wakeups passed their guards before either had
    // written state or posted, and the in-flight check above cannot see a
    // run that has not registered yet. A jittered settle before the post makes
    // the sibling's trigger comment (visible ~1-2s after it posts) and its run
    // (a few seconds later) detectable by whichever runner wakes later. The
    // jitter is per-run (run id mod 7) so two concurrent wakeups do not wake
    // from the settle at the same moment. Skipped in unit tests, which have
    // no concurrent publisher and no run id.
    if (process.env.GITHUB_RUN_ID) {
      // AUTO_START_SETTLE_MS lets a test drive the re-check without sleeping;
      // unset in production, the jitter above applies.
      var settle = Number(process.env.AUTO_START_SETTLE_MS);
      var jitter = isNaN(settle)
        ? 8000 + (Number(process.env.GITHUB_RUN_ID) % 7) * 3000
        : settle;
      await new Promise(function (r) { setTimeout(r, jitter); });
      var again = await github.rest.issues.get({ owner, repo, issue_number: issueNumber });
      if (parseState((again.data && again.data.body) || "")) {
        core.info("Ticket runner: auto-start skipped for #" + issueNumber + ", state appeared during the settle.");
        return false;
      }
      var cmts = await github.rest.issues.listComments({ owner, repo, issue_number: issueNumber, per_page: 100 });
      var list = (cmts && cmts.data) ? cmts.data : [];
      for (var ci = 0; ci < list.length; ci++) {
        if ((list[ci].body || "").indexOf("/oc Please proceed with this task.") >= 0) {
          core.info("Ticket runner: auto-start deferred for #" + issueNumber + ", a sibling wakeup already posted the DEV trigger.");
          return false;
        }
      }
      if (await hasActiveRunFor(issueNumber)) {
        core.info("Ticket runner: auto-start deferred for #" + issueNumber + ", an agent run appeared during the settle.");
        return false;
      }
    }
    // Repo-wide concurrency gate: serial ticket execution (limit 1 until
    // serial execution is validated). Triaging is not gated - this point is
    // only reached after a clear ## Triage and every auto-start guard. A
    // ticket that cannot start now is parked with QUEUED_LABEL; drainQueue
    // starts it when an in-flight execution completes.
    var activeExec = await countActiveTicketExecutions();
    if (activeExec < 0 || activeExec >= MAX_CONCURRENT_TICKET_EXECUTIONS) {
      await queueTicket(issueNumber);
      return false;
    }
    // Narrow the read-then-act window: a sibling ticket-runner wakeup on a
    // different issue has its own concurrency group and can have started a
    // run between the settle and the count above. Re-count once before the
    // state write; a run that appeared in that window queues this ticket.
    // (A true repo-wide mutex is not available to the job - the residual is
    // the same class as the #824 sibling-wakeup race documented above.)
    if (process.env.GITHUB_RUN_ID) {
      var recheck = Number(process.env.AUTO_START_SETTLE_MS);
      await new Promise(function (r) { setTimeout(r, isNaN(recheck) ? 1500 : recheck); });
      activeExec = await countActiveTicketExecutions();
      if (activeExec < 0 || activeExec >= MAX_CONCURRENT_TICKET_EXECUTIONS) {
        await queueTicket(issueNumber);
        return false;
      }
    }
    var st = initState();
    st.history.push({ event: "auto_start", reason: reason, timestamp: new Date().toISOString() });
    var newBody = replaceOrAppendStatus(body, st, issueNumber);
    await github.rest.issues.update({ owner, repo, issue_number: issueNumber, body: newBody });
    await h.triggerTask(issueNumber);
    await dequeueTicket(issueNumber);
    core.info("Ticket runner: auto-started DEV for #" + issueNumber + " (" + reason + ").");
    return true;
  }

  async function handleIssuesLabeled() {
    var label = ((context.payload && context.payload.label) || {}).name || "";
    // A ticket going into the queue is itself a wakeup: drainQueue is also
    // called after opencode completions, but a ticket queued just after the
    // last completion (or while the active-count read was failing closed)
    // would otherwise wait for a completion that never comes.
    if (label === QUEUED_LABEL) {
      await drainQueue();
      return;
    }
    if (ACTIONABLE_KINDS.indexOf(label) < 0) return;
    var issue = context.payload.issue;
    if (!issue) return;
    var issueNumber = issue.number;

    var g = await autoStartGuards(issueNumber);
    if (!g.ok) {
      core.info("Ticket runner: auto-run skipped for #" + issueNumber + ": " + g.reason + ".");
      return;
    }
    var t = await triageStatus(issueNumber);
    if (!t.present) {
      if (t.requested) {
        core.info("Ticket runner: #" + issueNumber + " already has a triage request; waiting for its report.");
        return;
      }
      if (await hasActiveRunFor(issueNumber)) {
        core.info("Ticket runner: #" + issueNumber + " triage request deferred: a run is already in flight.");
        return;
      }
      core.info("Ticket runner: #" + issueNumber + " labeled " + label + " but untriaged; requesting triage first.");
      await h.triggerTask(issueNumber, "/oc triage issue #" + issueNumber + "\n\nTriage run ONLY. Load the jnode-triage-issue skill and obey it. Output is exactly one ## Triage comment plus kind/area label edits. FORBIDDEN in this run: git checkout -b, git push, gh pr create, any branch, any PR.");
      return;
    }
    if (!t.clear || t.count > 3) {
      core.info("Ticket runner: #" + issueNumber + " triage not clear yet, waiting for re-triage.");
      return;
    }
    await autoInitRun(issueNumber, "kind label " + label + " + clear triage");
  }

  async function maybeAutoStartAfterTriage(issueNumber) {
    var g = await autoStartGuards(issueNumber);
    if (!g.ok) {
      core.info("Ticket runner: no state for #" + issueNumber + ", auto-start skipped: " + g.reason + ".");
      return false;
    }
    var t = await triageStatus(issueNumber);
    if (!t.present || !t.clear || t.count > 3) {
      core.info("Ticket runner: no state for #" + issueNumber + ", waiting for clear triage.");
      return false;
    }
    await autoInitRun(issueNumber, "triage-clear after opencode run");
    return true;
  }

  // Hidden marker so CI-failure comments post exactly once per SHA.
  function ciHealMarker(sha) {
    return "<!-- CI-HEAL:" + sha + " -->";
  }

  // Is an agent (opencode or Triage) run for this issue queued or in flight?
  // Seen on #824: the opencode completion and the Triage completion landed one
  // second apart, and both auto-start wakeups passed their guards before either
  // had posted, so two agents ran the same ticket and each then opened a PR.
  // The runs API is the only authoritative in-flight signal (agent/in-progress
  // is never applied), so every trigger this runner posts is second-guessed
  // against it. The check runs immediately before the post: that catches every
  // staggered publisher and narrows the simultaneous case to the sibling's run
  // registration lag, which is the documented residual. Fails closed - an API
  // error reads as "busy" so a runs outage cannot start a second agent.
  async function hasActiveRunFor(issueNumber) {
    try {
      var workflows = ["opencode.yml", "triage.yml"];
      for (var i = 0; i < workflows.length; i++) {
        var res = await github.rest.actions.listWorkflowRuns({
          owner: owner, repo: repo, workflow_id: workflows[i], per_page: 100
        });
        var runs = (res && res.data && res.data.workflow_runs) || [];
        for (var j = 0; j < runs.length; j++) {
          if (runs[j].status !== "queued" && runs[j].status !== "in_progress") continue;
          if (refsNumber(runs[j].display_title || "", issueNumber)) return true;
        }
      }
    } catch (err) {
      core.warning("Ticket runner: could not read workflow runs for #" + issueNumber + ": " + err.message);
      return true;
    }
    return false;
  }

  // Run titles look like "Issue #42 - ...". Match the number as a standalone
  // token so #420 does not match #42.
  function refsNumber(text, number) {
    if (!text) return false;
    return new RegExp("(^|[^0-9A-Za-z_])#" + number + "(?![0-9])").test(text);
  }

  // How many agent executions (opencode.yml runs) are queued or in flight in
  // the whole repository. Triage runs are deliberately not counted: triage
  // stays parallel and short, and the cap is about ticket EXECUTION only.
  // Returns -1 on a read error - callers must treat that as busy (fail
  // closed, like hasActiveRunFor).
  async function countActiveTicketExecutions() {
    try {
      var res = await github.rest.actions.listWorkflowRuns({
        owner: owner, repo: repo, workflow_id: "opencode.yml", per_page: 100
      });
      var runs = (res && res.data && res.data.workflow_runs) || [];
      var n = 0;
      for (var i = 0; i < runs.length; i++) {
        if (runs[i].status === "queued" || runs[i].status === "in_progress") n++;
      }
      return n;
    } catch (err) {
      core.warning("Ticket runner: could not count active agent runs: " + err.message);
      return -1;
    }
  }

  // Park a triaged, ready ticket until a slot opens. Only autoInitRun (reached
  // only after a clear ## Triage and the auto-start guards) calls this, so an
  // untriaged, needs-info, refusal or blocked ticket is never queued.
  async function queueTicket(issueNumber) {
    try {
      await github.rest.issues.addLabels({
        owner: owner, repo: repo, issue_number: issueNumber, labels: [QUEUED_LABEL]
      });
      core.info("Ticket runner: #" + issueNumber + " queued (" + QUEUED_LABEL +
        "): another agent execution is in flight (limit " + MAX_CONCURRENT_TICKET_EXECUTIONS + ").");
    } catch (err) {
      core.warning("Ticket runner: could not apply " + QUEUED_LABEL + " to #" + issueNumber + ": " + err.message);
    }
  }

  // Best-effort label removal; a ticket that never had the label is a no-op.
  async function dequeueTicket(issueNumber) {
    try {
      await github.rest.issues.removeLabel({
        owner: owner, repo: repo, issue_number: issueNumber, name: QUEUED_LABEL
      });
      core.info("Ticket runner: dequeued #" + issueNumber + ".");
    } catch (err) {
      // 404 when the label is not on the issue: fine.
    }
  }

  // Start the oldest queued ticket while a slot is free. Called after every
  // opencode workflow_run completion - the completion is what frees a slot.
  // FIFO by issue creation. The queue label is not a trust bypass: every
  // guard re-runs at start time (autoStartGuards + clear-triage check), and
  // an issue that is no longer eligible is dequeued.
  async function drainQueue() {
    var active = await countActiveTicketExecutions();
    if (active < 0) {
      core.info("Ticket runner: queue drain skipped: could not count active agent executions.");
      return;
    }
    if (active >= MAX_CONCURRENT_TICKET_EXECUTIONS) return;

    var res;
    try {
      res = await github.rest.issues.listForRepo({
        owner: owner, repo: repo, labels: QUEUED_LABEL, state: "open", per_page: 100
      });
    } catch (err) {
      core.warning("Ticket runner: queue drain could not list " + QUEUED_LABEL + " issues: " + err.message);
      return;
    }
    var queued = (res && res.data) ? res.data.slice() : [];
    if (!queued.length) return;
    queued.sort(function (a, b) {
      var ca = a.created_at || "";
      var cb = b.created_at || "";
      if (ca !== cb) return ca < cb ? -1 : 1;
      return (a.number || 0) - (b.number || 0);
    });

    for (var i = 0; i < queued.length; i++) {
      if (active >= MAX_CONCURRENT_TICKET_EXECUTIONS) break;
      var n = queued[i].number;
      var g;
      try {
        g = await autoStartGuards(n);
      } catch (err) {
        core.warning("Ticket runner: queue: guards could not be read for #" + n + ": " + err.message + "; keeping it queued.");
        continue;
      }
      if (!g.ok) {
        if (/^fetch failed/.test(g.reason)) {
          // A transient read error is not ineligibility: keep the label so a
          // later drain retries instead of dropping the ticket.
          core.warning("Ticket runner: queue: #" + n + " guards could not be read (" + g.reason + "); keeping it queued.");
          continue;
        }
        core.info("Ticket runner: queue: #" + n + " is no longer eligible (" + g.reason + "); dequeuing.");
        await dequeueTicket(n);
        continue;
      }
      var t;
      try {
        t = await triageStatus(n);
      } catch (err) {
        core.warning("Ticket runner: queue: could not read the triage for #" + n + ": " + err.message + "; keeping it queued.");
        continue;
      }
      if (!t.present || !t.clear || t.count > 3) {
        core.info("Ticket runner: queue: #" + n + " no longer has a clear triage; dequeuing.");
        await dequeueTicket(n);
        continue;
      }
      var started = false;
      try {
        started = await autoInitRun(n, "queue drain");
      } catch (err) {
        // A transient API failure while starting must not lose the queued
        // ticket: keep the label so the next drain retries it.
        core.warning("Ticket runner: queue: starting #" + n + " failed: " + err.message + "; keeping it queued.");
        continue;
      }
      if (started) {
        active += 1;
        continue;
      }
      // autoInitRun declined (the cap filled during its settle): re-count
      // rather than looping over every queued ticket with a full settle each.
      active = await countActiveTicketExecutions();
      if (active < 0 || active >= MAX_CONCURRENT_TICKET_EXECUTIONS) break;
    }
  }

  // Post /oc fix for a CI failure unless already posted (marker), the PR is
  // busy (agent/in-progress), or automation is opted out (no-auto).
  async function postCiFixOnce(prNumber, sha, runUrl) {
    var d = (await github.rest.issues.get({ owner, repo, issue_number: prNumber })).data;
    var labels = h.extractLabels(d);
    if (labels.includes("no-auto") || labels.includes("agent/in-progress")) {
      core.info("Ticket runner: CI-heal skipped for PR #" + prNumber + " (opt-out or busy).");
      return false;
    }
    var marker = ciHealMarker(sha);
    var comments = await github.rest.issues.listComments({ owner, repo, issue_number: prNumber, per_page: 100 });
    var list = (comments && comments.data) ? comments.data : comments;
    for (var i = 0; i < list.length; i++) {
      if (((list[i] && list[i].body) || "").indexOf(marker) >= 0) {
        core.info("Ticket runner: CI-heal already posted for PR #" + prNumber + " @ " + sha + ".");
        return false;
      }
    }
    await h.triggerTask(prNumber, "/oc fix CI failed for " + sha + ": " + runUrl + "\n" + marker +
      "\n\nRead the failing check output, fix the code on this branch, and push. Do not open a new PR.");
    return true;
  }

  // Java CI completions: green re-runs review for deferred merges,
  // red posts one /oc fix per SHA on active PRs.
  async function handleJavaCICompletion() {
    var run = context.payload.workflow_run;
    var conclusion = run.conclusion;
    if (conclusion === "skipped") return;
    // Only a real failure warrants a heal. A cancelled run is normally a
    // transient stall (or a maintainer cancelling a hung QEMU boot); waking an
    // agent for it posts /oc fix on a branch that has nothing to fix and
    // restarts the whole pipeline. ant.yml's heal job applies the same rule.
    var failed = conclusion === "failure" || conclusion === "timed_out";
    if (conclusion !== "success" && !failed) {
      core.info("Ticket runner: Java CI " + conclusion + " (no heal)");
      return;
    }
    var sha = run.head_sha || "";
    var runUrl = "https://github.com/" + owner + "/" + repo + "/actions/runs/" + run.id;
    core.info("Ticket runner: Java CI " + conclusion + " for " + sha);

    var prs;
    try {
      prs = await h.findPRsForSHA(sha);
    } catch (err) {
      core.warning("Ticket runner: findPRsForSHA failed: " + err.message);
      return;
    }
    for (var i = 0; i < prs.length; i++) {
      var prNumber = prs[i];
      var found = await findIssueByPR(prNumber);
      if (!found) continue;
      var st = found.state;
      if (!st || isTerminalPhase(st.phase)) continue;
      if (conclusion === "success") {
        if (st.phase !== "REVIEW" || st.review_in_progress) continue;
        // Set both flags only after the trigger succeeds. On the DEV path this
        // wakeup is the ONLY one -- no /oc review was ever posted, so no
        // workflow_run completion will arrive to clear the flags. Persisting
        // them before triggerTask and having the post throw would skip every
        // subsequent green CI, stranding the ticket in REVIEW with no prompt.
        try {
          st.history.push({ event: "ci_green_rereview", timestamp: new Date().toISOString() });
          await requestReview(st, prNumber);
          await updateIssueState(found.issueNumber, st);
          core.info("Ticket runner: CI green, re-reviewing PR #" + prNumber + " for #" + found.issueNumber);
        } catch (err) {
          core.warning("Ticket runner: re-review trigger failed for PR #" + prNumber + ": " + err.message +
            ". review_in_progress left false so the next green CI retries.");
        }
      } else {
        if (st.phase !== "REVIEW" && st.phase !== "FEEDBACK") continue;
        await postCiFixOnce(prNumber, sha.slice(0, 7), runUrl);
      }
    }
  }

  async function handleWorkflowRun() {
    var conclusion = context.payload.workflow_run.conclusion;
    if (conclusion === "skipped") return;

    var wfName = context.payload.workflow_run.name || "opencode";
    if (wfName === "Triage" || wfName.indexOf("Triage #") === 0) {
      var triageTitle = context.payload.workflow_run.display_title || "";
      var triageMatch = triageTitle.match(/Triage #(\d+)/);
      if (!triageMatch) return;
      await maybeAutoStartAfterTriage(parseInt(triageMatch[1], 10));
      return;
    }
    if (wfName === "Java CI") {
      await handleJavaCICompletion();
      return;
    }

    try {
      var runTitle = context.payload.workflow_run.display_title ||
                     (context.payload.workflow_run.head_commit && context.payload.workflow_run.head_commit.message) || "";
      var match = runTitle.match(/Issue #(\d+)/);
      if (!match) return;
      var runIssueNumber = parseInt(match[1], 10);

      core.info("Ticket runner: workflow_run for issue #" + runIssueNumber + " (conclusion: " + conclusion + ")");

      var issueBody = "";
      var state = null;

      try {
        var issueData = await github.rest.issues.get({
          owner, repo, issue_number: runIssueNumber
        });
        issueBody = issueData.data.body || "";
        state = parseState(issueBody);
      } catch (_) {}

      // If no state found directly on runIssueNumber, check if it was a PR run linked to an issue
      if (!state) {
        var found = await findIssueByPR(runIssueNumber);
        if (found) {
          var origPrNumber = runIssueNumber;
          runIssueNumber = found.issueNumber;
          issueBody = found.body;
          state = found.state;
          core.info("Ticket runner: mapped PR #" + origPrNumber + " to issue #" + runIssueNumber);
        }
      }

      if (!state) {
        // A run title matching "Issue #N" names an ISSUE, not a PR, so
        // findIssueByPR(runIssueNumber) above is only meaningful when the trigger
        // was a PR run. When it maps an issue back to itself with a null state we
        // still have a candidate ticket: recover its lost block before falling
        // through to auto-start, whose autoStartGuards refuse on agent/done and
        // would strand a ticket that already has a merge-ready PR.
        var recovered = await recoverLostState(runIssueNumber, conclusion);
        if (recovered) return;
        await maybeAutoStartAfterTriage(runIssueNumber);
        return;
      }

      if (isTerminalPhase(state.phase)) {
        core.info("Ticket runner: issue #" + runIssueNumber + " already in terminal state " + state.phase);
        return;
      }

      var phaseFailed = conclusion !== "success";
      // A cancelled run is not a failed turn: it produced no work to judge, and
      // counting it as one made cancelling a duplicate agent spawn its
      // replacement (#824). Thread the distinction into the phase handlers.
      var cancelled = conclusion === "cancelled";

      await advancePhase(runIssueNumber, state, phaseFailed, cancelled);
    } finally {
      // An opencode completion frees a ticket-execution slot.
      await drainQueue();
    }
  }

  async function handlePullRequestReview() {
    var prNumber = context.payload.pull_request.number;
    var reviewer = context.payload.review.user || {};

    if (h.isBotUser(reviewer)) {
      core.info("Ticket runner: ignoring bot review on PR #" + prNumber);
      return;
    }

    var assoc = context.payload.review.author_association;
    if (assoc && !["COLLABORATOR", "MEMBER", "OWNER"].includes(assoc)) {
      core.info("Ticket runner: ignoring PR review from non-collaborator: " + assoc);
      return;
    }

    // Find the issue whose ticket-runner state references this PR. When the
    // state block was wiped by an issue-body edit, rebuild it from the PR
    // linkage instead of dropping the human approval on the floor (#856).
    var found = await findIssueByPR(prNumber);
    if (!found) {
      found = await recoverLostStateForPR(prNumber);
    }
    if (!found) {
      core.info("Ticket runner: no issue with TICKET_RUNNER_STATE.pr === " + prNumber);
      return;
    }

    var state = found.state;
    if (state.phase !== "HUMAN_REVIEW") {
      core.info("Ticket runner: issue #" + found.issueNumber + " not in HUMAN_REVIEW phase. Skipping.");
      if (found.recovered) {
        await github.rest.issues.createComment({
          owner, repo, issue_number: prNumber,
          body: recoveredStateLostReply(found, prNumber)
        });
      }
      return;
    }

    var reviewState = context.payload.review.state;
    core.info("Ticket runner: human review on PR #" + prNumber + " for issue #" + found.issueNumber + ": " + reviewState);

    if (reviewState === "approved") {
      await approveAndMerge(found.issueNumber, state, prNumber, false);
    } else if (reviewState === "changes_requested") {
      state.turn += 1;
      state.history.push({ event: "human_changes_requested", timestamp: new Date().toISOString() });
      if (state.turn > state.max_turns) {
        core.error("Ticket runner: issue #" + found.issueNumber + " exceeded max turns. FAILED.");
        state.phase = "FAILED";
        state.history.push({ event: "max_turns_exceeded", timestamp: new Date().toISOString() });
        await updateIssueState(found.issueNumber, state);
        await applyLabel(found.issueNumber, "agent/failed");
        await github.rest.issues.createComment({
          owner, repo, issue_number: found.issueNumber,
          body: "❌ Ticket runner: exceeded max turns (" + state.max_turns + "). Marking as failed."
        });
      } else {
        state.phase = "FEEDBACK";
        state.retries = 0;
        await updateIssueState(found.issueNumber, state);
        await h.triggerTask(prNumber, "/oc fix Address human review feedback.");
      }
    }
  }

  /**
   * Merge an approved PR through the safety gate, shared by the native PR review
   * path and the `/oc approve` command so the two cannot drift. A human approval
   * (or its `/oc approve` equivalent) is an instruction to merge, not an override
   * of CI: re-check isCIGreen before merging because CI may have gone red since
   * the merge gate last ran. Deferring is cheap and the Java CI wakeup re-enters
   * REVIEW on green. `force` is the deliberate emergency override.
   */
  async function approveAndMerge(issueNumber, state, prNumber, force) {
    if (!force && !(await h.isCIGreen(prNumber))) {
      state.phase = "REVIEW";
      h.parkForCI(state, prNumber, { event: "human_approved_ci_red" });
      state.retries = 0;
      await updateIssueState(issueNumber, state);
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: "Approval recorded, but Java CI is not green yet. Not merging. Will re-check and merge when CI completes."
      });
      core.info("Ticket runner: approval on PR #" + prNumber + " but CI is red; deferring merge.");
      return;
    }
    // A stale branch must not reach the squash, even under --force: the squash
    // applies the branch's whole tree, so it would revert the commits master
    // gained since the branch was cut - a master-side data loss, unlike the
    // red-CI case --force exists for, where the risk is local to the PR. The
    // ticket's acceptance criteria are "cannot be merged by either runner", so
    // the escape hatch is GitHub's UI merge button (which bypasses every gate
    // and is a human's explicit act), not this command.
    var baseInfo = await h.checkBaseCurrency(prNumber);
    if (!baseInfo.current) {
      state.phase = "REVIEW";
      state.retries = 0;
      state.history.push({
        event: "merge_refused_base_stale",
        pr: prNumber,
        commits: baseInfo.total,
        timestamp: new Date().toISOString()
      });
      await updateIssueState(issueNumber, state);
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: h.baseCurrencyComment(prNumber, baseInfo, "human")
      });
      core.info("Ticket runner: PR #" + prNumber + " is behind its base (" +
        baseInfo.lag.length + " commits); refusing to merge.");
      return;
    }
    state.phase = "MERGE";
    state.history.push({
      event: force ? "human_approved_forced" : "human_approved",
      timestamp: new Date().toISOString()
    });
    try {
      await h.mergePR(prNumber);
      state.phase = "DONE";
      state.history.push({ event: "merged", pr: prNumber, timestamp: new Date().toISOString() });
      await updateIssueState(issueNumber, state);
      await closeIssueWithLabel(issueNumber);
    } catch (err) {
      core.error("Failed to merge PR #" + prNumber + ": " + err.message);
      // A failed merge must not leave the ticket parked in MERGE: that phase has
      // no exit - /oc approve is gated on HUMAN_REVIEW, /run falls through to the
      // generic agent prompt and the watchdog skips it - so the only recovery is
      // a hand edit of the state block. The approval that got us here is already
      // recorded, so returning to HUMAN_REVIEW keeps it valid and makes a repeated
      // /oc approve retry the merge through the same CI and base re-check.
      state.phase = "HUMAN_REVIEW";
      state.history.push({ event: "merge_failed", error: err.message, timestamp: new Date().toISOString() });
      await updateIssueState(issueNumber, state);
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: "⚠️ Ticket runner: failed to auto-merge PR #" + prNumber + ": " + err.message +
          "\n\nBack in HUMAN_REVIEW: the approval still stands, so post `/oc approve` on this PR to retry the merge."
      });
    }
  }

  /**
   * Handle `/oc approve` posted as a comment on a PR. Unlike the native review
   * path this arrives through `handleIssueComment`, so it re-derives the ticket
   * from the PR number and only acts on a HUMAN_REVIEW ticket - the phase that
   * exists to wait for a human. That keeps the gate meaningful: an approval
   * cannot short-circuit an in-flight agent review or a DEV run.
   */
  async function handleApproveCommand(issue, force) {
    var prNumber = issue.number;
    if (!issue.pull_request) {
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: "⚠️ `/oc approve` is for pull requests. Post it on the PR you want to approve."
      });
      return;
    }
    core.info("Ticket runner: /oc approve on PR #" + prNumber + (force ? " (force)" : ""));
    var found = await findIssueByPR(prNumber);
    if (!found) {
      found = await recoverLostStateForPR(prNumber);
    }
    if (!found) {
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: "⚠️ No ticket-runner ticket references PR #" + prNumber + "; there is nothing to advance. `/oc approve` merges only ticket-runner PRs - link the PR to its issue (Closes #N on an issue tracked with `/run`)."
      });
      return;
    }
    if (found.recovered) {
      core.warning("Ticket runner: the TICKET_RUNNER_STATE block was missing for #" + found.issueNumber
        + " (issue body rewritten without it); rebuilt it at " + found.state.phase + " for PR #" + prNumber + ".");
    }
    if (found.state.phase !== "HUMAN_REVIEW") {
      await github.rest.issues.createComment({
        owner, repo, issue_number: prNumber,
        body: found.recovered
          ? recoveredStateLostReply(found, prNumber)
          : "⚠️ `/oc approve` only applies while a ticket is in HUMAN_REVIEW; #" + found.issueNumber + " is in " + found.state.phase + "."
      });
      return;
    }
    await approveAndMerge(found.issueNumber, found.state, prNumber, force);
  }

  // ================================================================
  // PHASE ADVANCEMENT (called from workflow_run handler)
  // ================================================================

  async function advancePhase(issueNumber, state, phaseFailed, cancelled) {
    core.info("Ticket runner: advancing #" + issueNumber + " phase=" + state.phase + " failed=" + phaseFailed);

    var issueOpen = true;
    var issueLabels = [];
    try {
      var issueRes = await github.rest.issues.get({ owner, repo, issue_number: issueNumber });
      issueLabels = h.extractLabels(issueRes.data);
      issueOpen = !issueRes.data.pull_request && issueRes.data.state === "open";
    } catch (err) {
      core.warning("Ticket runner: could not fetch #" + issueNumber + " state: " + err.message);
    }
    if (!issueOpen) {
      // "Closed" is not the same question as "abandoned". The post-step closes
      // some tickets itself, and its own completion close must not be read as a
      // human cancellation. Mirror shouldClose in opencode-post-step.js: it
      // closes behind agent/duplicate, or agent/investigated on any kind. The
      // kind-independent half matters because /oc investigate and /oc explain
      // route to the investigation task type by verb, independent of kind, so a
      // kind/bug ticket driven through them is closed by its own report. No kind
      // clause is needed or wanted: decideAgentLabel reaches agent/investigated
      // only through isInvestigationReport, so the label itself means a report
      // was delivered, and a human-closed bug never carries it. COMPLETION_LABELS
      // is still too wide - agent/done is the post-step's default branch for
      // every non-investigation run, so a closed kind/bug carrying it is an
      // abandonment and must cancel.
      // The exception also requires no PR. Neither close opens a PR - the post-step
      // closes investigations and duplicates from a report or a duplicate link -
      // and the DONE path the exception protects is handleDevCompletion's
      // short-circuit, which only runs when there is no PR. Wording matters here:
      // a self-closed ticket does not need to lack a PR from earlier phases, it
      // just cannot have been closed by one, so a self-closed FEEDBACK ticket
      // that already had a PR does read as an abandonment. That is the deliberate
      // trade against the stale-label case below: nothing merges and no retry is
      // burned, the PR simply stays open unmerged on a closed issue.
      //
      // Without this clause a stale agent/investigated - decideAgentLabel's
      // existing branch preserves the label across runs - lets a reopened ticket
      // that reached REVIEW with a PR fall through and merge on an issue a human
      // had closed.
      const selfClosed =
        (issueLabels.indexOf("agent/duplicate") >= 0 ||
         issueLabels.indexOf("agent/investigated") >= 0) && !state.pr;
      if (selfClosed) {
        core.info("Ticket runner: #" + issueNumber + " is closed but was closed by the post-step; letting the phase short-circuit handle it.");
      } else {
        state.phase = "CANCELLED";
        state.history.push({ event: "cancelled_issue_closed", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        await applyLabel(issueNumber, "agent/skip");
        core.info("Ticket runner: #" + issueNumber + " is closed; cancelling run.");
        return;
      }
    }

    switch (state.phase) {
      case "DEV":
        await handleDevCompletion(issueNumber, state, phaseFailed, cancelled);
        break;
      case "REVIEW":
        await handleReviewCompletion(issueNumber, state, phaseFailed);
        break;
      case "FEEDBACK":
        await handleFeedbackCompletion(issueNumber, state, phaseFailed);
        break;
      case "VALIDATION":
        await handleValidationCompletion(issueNumber, state, phaseFailed, cancelled);
        break;
      default:
        core.info("Ticket runner: nothing to advance for phase " + state.phase);
        break;
    }
  }

  async function findPRForIssueWithComment(issueNumber) {
    var prNumber = await h.findPRForIssue(issueNumber);
    if (prNumber) return prNumber;

    try {
      var comments = await github.rest.issues.listComments({
        owner, repo, issue_number: issueNumber, per_page: 100
      });
      var list = (comments && comments.data) ? comments.data : comments;
      for (var i = list.length - 1; i >= 0; i--) {
        var body = (list[i] && list[i].body) || "";
        var match = body.match(/\b(?:Created|Opened) PR #(\d+)\b/i);
        if (match) {
          var candidate = parseInt(match[1], 10);
          // A "Created PR #N" comment may reference a PR from a previous,
          // already-closed attempt. Resurrecting it as this ticket's active PR
          // corrupts state (pr=stale closed PR). Only consider open PRs;
          // if we cannot determine the state, accept the candidate (fail-open).
          try {
            var prData = await github.rest.pulls.get({ owner, repo, pull_number: candidate });
            // Skip PRs closed without merging (abandoned attempts from previous
            // runs). Open PRs and closed+merged PRs are acceptable candidates.
            if (prData.data.state === "closed" && !prData.data.merged) continue;
          } catch (_) {}
          return candidate;
        }
      }
    } catch (err) {
      core.warning("findPRForIssueWithComment failed: " + err.message);
    }
    return null;
  }

  /**
   * Post the review prompt and mark the ticket as under review.
   *
   * The two flags exist to tell three states apart, so they must move together:
   * a review was requested (review_in_progress true), a review is waiting on CI
   * and no prompt exists (review_pending_ci true), and neither. Every prompt
   * site goes through here - four near-copies of the same two lines is what let
   * them drift apart in review rounds 3 and 5. The flags are set only after the
   * post succeeds, so a failed prompt leaves them both false and the Java CI
   * wakeup can retry instead of skipping forever.
   */
  async function requestReview(state, prNumber) {
    await h.triggerTask(prNumber, h.getReviewPrompt());
    state.review_in_progress = true;
    state.review_pending_ci = false;
    state.history.push({ event: "review_requested", pr: prNumber, timestamp: new Date().toISOString() });
  }

  /**
   * Post the live validation prompt and mark the ticket as under validation.
   * The validation agent is a separate opencode run (its own model role) that
   * checks out the PR head, builds the 32-bit image and boots it under QEMU.
   */
  async function requestValidation(state, prNumber) {
    var requestedSha = await prHeadSha(prNumber);
    var posted = await h.triggerTask(prNumber, h.getLiveValidationPrompt(prNumber));
    state.validation_in_progress = true;
    state.validation_requested_at = new Date().toISOString();
    state.validation_requested_sha = requestedSha || null;
    state.validation_comment_id = (posted && posted.data && posted.data.id) || null;
    state.history.push({ event: "validation_requested", pr: prNumber, sha: requestedSha || null, timestamp: new Date().toISOString() });
  }

  // The PR's current head commit sha, or "" when unreadable. Validation is
  // bound to the head: a pass on an old commit is not a pass on a new one.
  async function prHeadSha(prNumber) {
    try {
      var pr = await github.rest.pulls.get({ owner: owner, repo: repo, pull_number: prNumber });
      return (pr && pr.data && pr.data.head && pr.data.head.sha) || "";
    } catch (err) {
      core.warning("Ticket runner: could not read PR #" + prNumber + " head sha: " + err.message);
      return "";
    }
  }

  /**
   * Completion of the validation agent run (state.phase === "VALIDATION").
   * pass  -> validation_passed = true and back into the review-approved merge
   *          decision (the gates then run; validation_passed bypasses kind
   *          eligibility but NOT the CI / diff-size / forbidden-path walls).
   * fail  -> FEEDBACK (/oc fix), charged against the same turn budget.
   * inconclusive / no verdict -> HUMAN_REVIEW (never auto-merge on unknown).
   */
  async function handleValidationCompletion(issueNumber, state, phaseFailed, cancelled) {
    state.validation_in_progress = false;

    // Only a completion of the validation run itself may advance VALIDATION.
    // The workflow_run display title embeds the triggering comment id; a
    // different run (a CI-heal /oc fix, a manual /oc) finishing meanwhile is
    // ignored instead of being mistaken for the validation result.
    var wr = context && context.payload && context.payload.workflow_run;
    var title = (wr && wr.display_title) || "";
    var commentMatch = title.match(/\(comment (\d+)\)/);
    if (commentMatch && state.validation_comment_id &&
        String(commentMatch[1]) !== String(state.validation_comment_id)) {
      core.info("Ticket runner: ignoring an unrelated completion for #" + issueNumber + " during VALIDATION");
      return;
    }

    if (phaseFailed) {
      if (cancelled) {
        // A cancelled run is not a failed validation: leave the phase parked
        // (the watchdog nudge or a manual /run re-requests validation).
        core.info("Ticket runner: #" + issueNumber + " validation run cancelled; leaving VALIDATION parked.");
        return;
      }
      await retryOrFail(issueNumber, state);
      return;
    }

    var verdict = await h.getAgentValidationVerdict(state.pr, state.validation_requested_at);
    if (verdict === "pass") {
      var validatedSha = await prHeadSha(state.pr);
      // The pass belongs to the commit the validation was REQUESTED for. If
      // the head moved while the validator was building/booting, the pass is
      // for an old commit: re-request validation for the new head.
      if (!state.validation_requested_sha || !validatedSha ||
          state.validation_requested_sha !== validatedSha) {
        state.history.push({ event: "validation_head_moved", requested: state.validation_requested_sha || null,
          current: validatedSha || null, timestamp: new Date().toISOString() });
        core.info("Ticket runner: #" + issueNumber + " PR head moved during validation; re-requesting");
        await requestValidation(state, state.pr);
        await updateIssueState(issueNumber, state);
        return;
      }
      state.validation_passed = true;
      state.validation_passed_sha = validatedSha;
      // Back to REVIEW before the shared post-approval decision: it assumes
      // the REVIEW phase for its CI parking and retry fallbacks.
      state.phase = "REVIEW";
      state.history.push({ event: "validation_passed", pr: state.pr, sha: validatedSha, timestamp: new Date().toISOString() });
      core.info("Ticket runner: #" + issueNumber + " live validation passed; re-entering the merge decision");
      await handleReviewCompletion(issueNumber, state, false);
      return;
    }

    if (verdict === "fail") {
      state.turn += 1;
      state.history.push({ event: "validation_failed", turn: state.turn, timestamp: new Date().toISOString() });
      if (state.turn > state.max_turns) {
        core.error("Ticket runner: #" + issueNumber + " exceeded max turns. FAILED.");
        state.phase = "FAILED";
        state.history.push({ event: "max_turns_exceeded", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        await applyLabel(issueNumber, "agent/failed");
        await github.rest.issues.createComment({
          owner, repo, issue_number: issueNumber,
          body: "❌ Ticket runner: exceeded max turns (" + state.max_turns + "). Marking as failed."
        });
      } else {
        state.phase = "FEEDBACK";
        state.retries = 0;
        state.validation_passed = false;
        state.validation_passed_sha = null;
        await updateIssueState(issueNumber, state);
        await h.triggerTask(state.pr, "/oc fix Address the live validation failure reported on the PR.");
        core.info("Ticket runner: #" + issueNumber + " -> FEEDBACK (live validation failed)");
      }
      return;
    }

    // No validation verdict in the stream: this completion is not the
    // validation result (an unrelated run, or the report is still to come).
    // Ignore it; the validation run's own completion (or a /run nudge) will
    // bring the verdict.
    if (!verdict) {
      core.info("Ticket runner: #" + issueNumber + " VALIDATION completion has no validation verdict yet; ignoring");
      return;
    }

    // Inconclusive: never auto-merge on an unknown result.
    state.phase = "HUMAN_REVIEW";
    state.retries = 0;
    state.history.push({ event: "validation_inconclusive", verdict: verdict, timestamp: new Date().toISOString() });
    await updateIssueState(issueNumber, state);
    await github.rest.issues.createComment({
      owner, repo, issue_number: state.pr,
      body: "Live validation was " + (verdict || "not reported") +
        " - a human needs to decide. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR."
    });
    core.info("Ticket runner: #" + issueNumber + " -> HUMAN_REVIEW (live validation " + (verdict || "no verdict") + ")");
  }

  async function handleDevCompletion(issueNumber, state, phaseFailed, cancelled) {
    var prNumber = await findPRForIssueWithComment(issueNumber);
    if (prNumber) {
      state.pr = prNumber;
      state.phase = "REVIEW";
      state.retries = 0;
      state.history.push({ event: "dev_done", pr: prNumber, timestamp: new Date().toISOString() });
      // Ensure the PR title carries the issue number so the squash-merge
      // commit subject (COMMIT_OR_PR_TITLE) stays traceable back to the ticket.
      // Only touches the title when the prefix is missing; wrapped in try/catch
      // so a titles API hiccup can never break the DEV flow.
      try {
        var prData = await github.rest.pulls.get({ owner, repo, pull_number: prNumber });
        var prefix = "#" + issueNumber + " - ";
        var title = prData.data.title || "";
        if (!title.startsWith(prefix) && !title.startsWith("#" + issueNumber + ":")) {
          await github.rest.pulls.update({
            owner, repo, pull_number: prNumber,
            title: prefix + title
          });
          core.info("Ticket runner: prefixed PR #" + prNumber + " title with issue #" + issueNumber);
        }
      } catch (err) {
        core.warning("Ticket runner: could not prefix PR #" + prNumber + " title: " + err.message);
      }
      var ciGreen = await h.isCIGreen(prNumber);
      if (ciGreen) {
        await updateIssueState(issueNumber, state);
        await requestReview(state, prNumber);
        await updateIssueState(issueNumber, state);
        core.info("Ticket runner: #" + issueNumber + " -> REVIEW on PR #" + prNumber);
      } else {
        h.parkForCI(state, prNumber, { reason: "CI not green after DEV" });
        await updateIssueState(issueNumber, state);
        core.info("Ticket runner: #" + issueNumber + " -> REVIEW on PR #" + prNumber
          + ", review waits for CI (Java CI wakeup will request it)");
      }
      return;
    }

    if (phaseFailed) {
      if (cancelled) {
        // Cancelling a run (a human, or the watchdog's hung-run cancel) is not
        // evidence the DEV turn failed. Retrying here is how cancelling one of
        // two duplicate agents on #824 produced a third: every cancel posted a
        // replacement trigger. Leave the phase parked instead - the surviving
        // run's completion, a watchdog nudge, or a manual /run advances it.
        core.info("Ticket runner: #" + issueNumber + " run cancelled, not a failed turn; DEV parked without a retry.");
        return;
      }
      await retryOrFail(issueNumber, state);
      return;
    }

    var issueData = await github.rest.issues.get({
      owner, repo, issue_number: issueNumber
    });
    var labels = h.extractLabels(issueData.data);

    if (h.SHORT_CIRCUIT_LABELS.some(function(l) { return labels.includes(l); })) {
      state.phase = "DONE";
      state.history.push({ event: "short_circuit", labels: labels.filter(function(l) { return h.SHORT_CIRCUIT_LABELS.includes(l); }), timestamp: new Date().toISOString() });
      await updateIssueState(issueNumber, state);
      core.info("Ticket runner: #" + issueNumber + " short-circuited.");
      return;
    }

    if (labels.includes("agent/done")) {
      if (labels.includes("kind/feature") || labels.includes("kind/bug")) {
        // agent/done but no PR -- for bug/feature this is unexpected, retry
        core.error("Ticket runner: #" + issueNumber + " agent/done but no PR found. Retrying.");
        await retryOrFail(issueNumber, state);
      } else {
        // agent/done without PR for other kinds (investigation, documentation, direct task)
        state.phase = "DONE";
        state.history.push({ event: "done_no_pr", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        await closeIssueWithLabel(issueNumber);
        core.info("Ticket runner: #" + issueNumber + " completed without PR.");
      }
    } else {
      // No completion label found
      await retryOrFail(issueNumber, state);
    }
  }

  async function handleReviewCompletion(issueNumber, state, phaseFailed) {
    state.review_in_progress = false;
    if (phaseFailed) {
      await retryOrFail(issueNumber, state);
      return;
    }

    // Check PR labels for short-circuit
    if (state.pr) {
      var prData = await github.rest.issues.get({
        owner, repo, issue_number: state.pr
      });
      var prLabels = h.extractLabels(prData.data);
      if (h.SHORT_CIRCUIT_LABELS.some(function(l) { return prLabels.includes(l); })) {
        state.phase = "DONE";
        state.history.push({ event: "review_short_circuit", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        return;
      }
    }

    var verdict = await h.getAgentReviewVerdict(state.pr);
    if (verdict === "approve") {
      // Live-validation mode: triage marks tickets whose runtime behaviour
      // needs a real QEMU boot proof with the bare `live-validation` label.
      // The review must pass first; then a separate validation agent runs
      // before the auto-merge gates. A passed validation also makes the
      // ticket auto-merge eligible regardless of its kind.
      //
      // The pass is bound to the PR head sha: a pass on an old commit is not a
      // pass on a new one (a later FEEDBACK fix re-enters validation).
      var reviewHeadSha = await prHeadSha(state.pr);
      var validated = !!(state.validation_passed && state.validation_passed_sha &&
        reviewHeadSha && state.validation_passed_sha === reviewHeadSha);
      if (!validated) {
        var liveIssueData = await github.rest.issues.get({ owner: owner, repo: repo, issue_number: issueNumber });
        if (h.extractLabels(liveIssueData.data).includes("live-validation")) {
          state.phase = "VALIDATION";
          state.retries = 0;
          state.validation_passed = false;
          state.validation_passed_sha = null;
          state.history.push({ event: "review_approved", next: "VALIDATION", timestamp: new Date().toISOString() });
          await requestValidation(state, state.pr);
          await updateIssueState(issueNumber, state);
          core.info("Ticket runner: #" + issueNumber + " -> VALIDATION (live-validation label)");
          return;
        }
      }
      var eligible = await h.isAutoMergeEligible(issueNumber, state.pr);
      if (!eligible && !validated) {
        state.phase = "HUMAN_REVIEW";
        state.retries = 0;
        state.history.push({ event: "review_approved", next: "HUMAN_REVIEW", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        await github.rest.issues.createComment({
          owner, repo, issue_number: state.pr,
          body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR."
        });
        core.info("Ticket runner: #" + issueNumber + " -> HUMAN_REVIEW");
      } else {
        // Ordering matters: CI first, then the diff. A red-CI PR with a big
        // diff must not reach a human, because human approval only re-checks CI
        // (handlePullRequestReview) and a deferred merge on red CI has a wakeup
        // while a queue in HUMAN_REVIEW does not. Deferring on red CI is
        // strictly safer and the wakeup provably fires.
        var diffSafe = await h.isDiffSafe(state.pr);
        var ciGreen = await h.isCIGreen(state.pr);
        var forbidden = diffSafe ? false : await h.touchesForbiddenPath(state.pr);

        if (!ciGreen) {
          // Do NOT prompt. The reviewer could approve a PR whose checks have
          // not passed, and a human approval only re-checks CI. Park with
          // review_pending_ci set; the
          // Java CI success wakeup clears it and posts the prompt on green.
          h.parkForCI(state, state.pr, { event: "merge_deferred", reason: "ci_not_green" });
          await updateIssueState(issueNumber, state);
          await github.rest.issues.createComment({
            owner, repo, issue_number: state.pr,
            body: "Agent review passed but auto-merge deferred: Java CI is not green yet. Will re-check when CI completes."
          });
          core.info("Ticket runner: #" + issueNumber + " merge deferred (CI not green), staying in REVIEW");
        } else if (forbidden) {
          // Hard wall, not a wait. The diff touches a path auto-merge may never
          // touch (ASM, build config, plugin lists), so no amount of waiting or
          // human approval makes it mergeable by this runner. Route to a human
          // rather than looping, and say which wall was hit.
          state.phase = "HUMAN_REVIEW";
          state.retries = 0;
          state.history.push({ event: "merge_blocked_forbidden_path", timestamp: new Date().toISOString() });
          await updateIssueState(issueNumber, state);
          await github.rest.issues.createComment({
            owner, repo, issue_number: state.pr,
            body: "Agent review passed but the diff touches a forbidden path (core/src/native/x86, jnode.properties, all/build.xml, or all/conf). This runner will not auto-merge it. Routing to HUMAN_REVIEW - if this must land, merge it yourself via the GitHub PR Review UI or `/oc approve` on the PR."
          });
          core.info("Ticket runner: #" + issueNumber + " -> HUMAN_REVIEW (forbidden path touched)");
        } else if (!diffSafe) {
          // Over the size budget. This is also a wait-free condition -- the
          // budget only shrinks if someone pushes, so there is no wakeup to
          // wait for. Say so instead of promising a CI re-check that will never
          // help.
          state.phase = "HUMAN_REVIEW";
          state.retries = 0;
          state.history.push({ event: "merge_blocked_diff_unsafe", timestamp: new Date().toISOString() });
          await updateIssueState(issueNumber, state);
          await github.rest.issues.createComment({
            owner, repo, issue_number: state.pr,
            body: "Agent review passed but the diff exceeds the auto-merge safety budget (isDiffSafe). Routing to HUMAN_REVIEW - approve via the GitHub PR Review UI or `/oc approve` on the PR to merge."
          });
          core.info("Ticket runner: #" + issueNumber + " -> HUMAN_REVIEW (diff over auto-merge budget)");
        } else {
          state.phase = "MERGE";
          state.history.push({ event: "review_approved", next: "MERGE", timestamp: new Date().toISOString() });
          try {
            await h.mergePR(state.pr);
            state.phase = "DONE";
            state.history.push({ event: "merged", pr: state.pr, timestamp: new Date().toISOString() });
            await updateIssueState(issueNumber, state);
            await closeIssueWithLabel(issueNumber);
            core.info("Ticket runner: #" + issueNumber + " merged and closed.");
          } catch (err) {
            core.error("Failed to merge PR #" + state.pr + ": " + err.message);
            // Same stranding rule as approveAndMerge's catch: MERGE has no exit,
            // so a failed merge goes back to a phase with a retry path. Here the
            // approval was the agent review, not a human one, so HUMAN_REVIEW is
            // where the retry must come from - a human /oc approve or a native
            // approval re-enters approveAndMerge and re-checks CI and base.
            state.phase = "HUMAN_REVIEW";
            state.history.push({ event: "merge_failed", error: err.message, timestamp: new Date().toISOString() });
            await updateIssueState(issueNumber, state);
            await github.rest.issues.createComment({
              owner, repo, issue_number: state.pr,
              body: "⚠️ Ticket runner: failed to auto-merge PR #" + state.pr + ": " + err.message +
                "\n\nThe agent review already approved this PR, but the merge did not land. Post `/oc approve` on it to retry the merge."
            });
          }
        }
      }
    } else if (verdict === "request-changes") {
      state.turn += 1;
      state.validation_passed = false;
      state.validation_passed_sha = null;
      state.history.push({ event: "review_request_changes", turn: state.turn, timestamp: new Date().toISOString() });
      if (state.turn > state.max_turns) {
        core.error("Ticket runner: #" + issueNumber + " exceeded max turns. FAILED.");
        state.phase = "FAILED";
        state.history.push({ event: "max_turns_exceeded", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        await applyLabel(issueNumber, "agent/failed");
        await github.rest.issues.createComment({
          owner, repo, issue_number: issueNumber,
          body: "❌ Ticket runner: exceeded max turns (" + state.max_turns + "). Marking as failed."
        });
      } else {
        state.phase = "FEEDBACK";
        state.retries = 0;
        await updateIssueState(issueNumber, state);
        await h.triggerTask(state.pr, "/oc fix Address review feedback.");
        core.info("Ticket runner: #" + issueNumber + " -> FEEDBACK (turn " + state.turn + ")");
      }
    } else {
      // No verdict found. Two different states lead here, and only one of them
      // should re-prompt.
      //
      // A prompt WAS posted (review_pending_ci false): the reviewer has not
      // answered yet, so re-prompting after a stray completion is correct.
      //
      // No prompt was posted (review_pending_ci true) and CI is still red: we
      // parked waiting for CI and never asked anyone, so re-prompting would post
      // /oc review on a red-CI PR -- the exact race the CI gate exists to
      // prevent. Do nothing; the Java CI success wakeup clears the parked flag
      // and posts the prompt on green. If CI has gone green meanwhile, fall
      // through to retryOrFail, which posts it through requestReview and clears
      // the flag.
      if (state.review_pending_ci && !(await h.isCIGreen(state.pr))) {
        core.info("Ticket runner: #" + issueNumber + " review parked pending CI. Not re-prompting on red CI.");
        await updateIssueState(issueNumber, state);
      } else {
        core.warning("Ticket runner: no verdict found for PR #" + state.pr + ". Retrying review.");
        await retryOrFail(issueNumber, state);
      }
    }
  }

  async function handleFeedbackCompletion(issueNumber, state, phaseFailed) {
    if (phaseFailed) {
      await retryOrFail(issueNumber, state);
      return;
    }

    // Check PR labels for short-circuit
    if (state.pr) {
      var prData = await github.rest.issues.get({
        owner, repo, issue_number: state.pr
      });
      var prLabels = h.extractLabels(prData.data);
      if (h.SHORT_CIRCUIT_LABELS.some(function(l) { return prLabels.includes(l); })) {
        state.phase = "DONE";
        state.history.push({ event: "feedback_short_circuit", timestamp: new Date().toISOString() });
        await updateIssueState(issueNumber, state);
        return;
      }
    }

    // After feedback, go back to REVIEW
    state.phase = "REVIEW";
    state.retries = 0;
    state.history.push({ event: "feedback_done", timestamp: new Date().toISOString() });
    var ciGreen = await h.isCIGreen(state.pr);
    if (!ciGreen) {
      h.parkForCI(state, state.pr, { reason: "CI not green after feedback" });
      await updateIssueState(issueNumber, state);
      return;
    }
    await updateIssueState(issueNumber, state);
    await requestReview(state, state.pr);
    await updateIssueState(issueNumber, state);
    core.info("Ticket runner: #" + issueNumber + " -> REVIEW (after feedback)");
  }

  // ================================================================
  // SHARED UTILITIES
  // ================================================================

  async function retryOrFail(issueNumber, state) {
    // A retry that posts nothing must not cost a retry, whichever caller arrives.
    // handleReviewCompletion can get here via phaseFailed before it reaches its
    // own parked-skip, and the increment below is what pushed a healthy parked
    // ticket to agent/failed on the third stray. Hoisted above the increment so
    // a defer is free regardless of caller.
    if (state.phase === "REVIEW" && state.pr && !(await h.isCIGreen(state.pr))) {
      h.parkForCI(state, state.pr, { reason: "retry suppressed: CI not green" });
      await updateIssueState(issueNumber, state);
      return;
    }
    state.retries += 1;
    state.history.push({ event: "retry", retries: state.retries, phase: state.phase, timestamp: new Date().toISOString() });
    if (state.retries >= 3) {
      var failedPhase = state.phase;
      core.error("Ticket runner: #" + issueNumber + " phase " + failedPhase + " reached max retries. FAILED.");
      state.phase = "FAILED";
      state.history.push({ event: "max_retries", phase: failedPhase, timestamp: new Date().toISOString() });
      await updateIssueState(issueNumber, state);
      await applyLabel(issueNumber, "agent/failed");
      await github.rest.issues.createComment({
        owner, repo, issue_number: issueNumber,
        body: "❌ Ticket runner: phase " + failedPhase + " failed after 3 retries."
      });
    } else {
      var target = state.pr || issueNumber;
      if (state.phase === "REVIEW") {
        await updateIssueState(issueNumber, state);
        await requestReview(state, target);
        await updateIssueState(issueNumber, state);
      } else if (state.phase === "VALIDATION") {
        // Go through requestValidation so the cutoff timestamp and the
        // request-time head sha move with the new prompt.
        await requestValidation(state, target);
        await updateIssueState(issueNumber, state);
        core.info("Ticket runner: #" + issueNumber + " retrying (attempt " + (state.retries + 1) + "/3)");
      } else {
        var msg = phaseMessage(state);
        await updateIssueState(issueNumber, state);
        await h.triggerTask(target, msg);
        core.info("Ticket runner: #" + issueNumber + " retrying (attempt " + (state.retries + 1) + "/3)");
      }
      core.info("Ticket runner: #" + issueNumber + " retrying (attempt " + (state.retries + 1) + "/3)");
    }
  }

  function phaseMessage(state) {
    // REVIEW deliberately has no branch. Both callers - the /run escape hatch
    // and retryOrFail - gate on isCIGreen first and post through requestReview,
    // so an ungated review prompt cannot be produced from here. Adding one
    // would silently re-open the race this branch used to keep alive.
    if (state.phase === "FEEDBACK") return "/oc fix Address review feedback.";
    if (state.phase === "VALIDATION") return h.getLiveValidationPrompt(state.pr || null);
    return "/oc Please proceed with this task.";
  }

  async function updateIssueState(issueNumber, state) {
    // Re-fetch in case body changed
    var issueData = await github.rest.issues.get({
      owner, repo, issue_number: issueNumber
    });
    var body = issueData.data.body || "";
    var newBody = replaceOrAppendStatus(body, state, issueNumber);
    await github.rest.issues.update({
      owner, repo, issue_number: issueNumber, body: newBody
    });
  }

  async function closeIssueWithLabel(issueNumber) {
    try {
      await github.rest.issues.addLabels({
        owner, repo, issue_number: issueNumber, labels: ["agent/done"]
      });
    } catch (err) {
      core.warning("Failed to add agent/done to #" + issueNumber + ": " + err.message);
    }
    try {
      await github.rest.issues.update({
        owner, repo, issue_number: issueNumber, state: "closed", state_reason: "completed"
      });
    } catch (err) {
      core.warning("Failed to close #" + issueNumber + ": " + err.message);
    }
  }

  async function applyLabel(issueNumber, label) {
    try {
      await github.rest.issues.addLabels({
        owner, repo, issue_number: issueNumber, labels: [label]
      });
    } catch (err) {
      core.warning("Failed to add " + label + " to #" + issueNumber + ": " + err.message);
    }
  }

  /**
   * Rebuild a TICKET_RUNNER_STATE block that was lost to an external issue-body
   * edit. Returns true when a block was written (or already present).
   *
   * Only acts when a PR on an opencode/issueN- branch exists for the issue, so
   * it cannot resurrect a ticket that never reached DEV. The block is written
   * with phase REVIEW and review_in_progress false, which sends the ticket
   * straight back to the review step rather than re-running DEV and risking a
   * duplicate PR.
   */
  async function recoverLostState(issueNumber, conclusion) {
    var issueData;
    try {
      issueData = await github.rest.issues.get({ owner, repo, issue_number: issueNumber });
    } catch (err) {
      core.warning("recoverLostState: cannot read #" + issueNumber + ": " + err.message);
      return false;
    }
    if (issueData.data.pull_request) return false;
    var body = issueData.data.body || "";
    if (parseState(body)) return false;

    // h.findPRForIssue matches on the opencode/issueN- branch prefix, so a
    // same-numbered PR from an unrelated issue cannot be picked up here.
    var found;
    try {
      found = await h.findPRForIssue(issueNumber);
    } catch (err) {
      core.warning("recoverLostState: findPRForIssue failed for #" + issueNumber + ": " + err.message);
      return false;
    }
    if (!found) return false;

    core.info("Ticket runner: #" + issueNumber + " lost its runner state but PR #" + found
      + " exists; rebuilding block at REVIEW.");
    var st = initState();
    st.phase = "REVIEW";
    st.pr = found;
    st.review_in_progress = false;
    st.started = new Date().toISOString();
    st.history.push({
      event: "state_recovered",
      reason: "runner state block missing; rebuilt from existing PR #" + found,
      pr: found,
      timestamp: new Date().toISOString()
    });
    var newBody = replaceOrAppendStatus(body, st, issueNumber);
    try {
      await github.rest.issues.update({ owner, repo, issue_number: issueNumber, body: newBody });
    } catch (err) {
      core.warning("recoverLostState: body update failed for #" + issueNumber + ": " + err.message);
      return false;
    }

    // A failed workflow_run is a DEV failure; let the normal retry path own it
    // rather than starting a review on a broken branch.
    if (conclusion !== "success") {
      await retryOrFail(issueNumber, st);
      return true;
    }
    var ciGreen = await h.isCIGreen(found);
    if (!ciGreen) {
      h.parkForCI(st, found);
      try {
        await github.rest.issues.update({ owner, repo, issue_number: issueNumber, body: replaceOrAppendStatus(body, st, issueNumber) });
      } catch (_) { /* state already rebuilt above; wakeup will re-read */ }
      core.info("Ticket runner: #" + issueNumber + " recovered -> REVIEW on PR #" + found
        + ", review waits for CI (Java CI wakeup will request it)");
      return true;
    }
    await requestReview(st, found);
    try {
      await github.rest.issues.update({ owner, repo, issue_number: issueNumber, body: replaceOrAppendStatus(body, st, issueNumber) });
    } catch (_) { /* non-fatal: the wakeup re-reads the state from the body */ }
    core.info("Ticket runner: #" + issueNumber + " recovered -> REVIEW (requesting review of PR #"
      + found + ")");
    return true;
  }

  /** Issue number a PR links to via its opencode/issueN- head ref or Closes/Fixes/Resolves #N. */
  async function linkedIssueNumberForPR(prNumber) {
    try {
      var prData = await github.rest.pulls.get({
        owner, repo, pull_number: prNumber
      });
      var headRef = (prData.data.head && prData.data.head.ref) || "";
      var prBody = prData.data.body || "";
      var issueMatch = headRef.match(/^opencode\/issue(\d+)-/) ||
                       prBody.match(/(?:Closes|Fixes|Resolves)\s+#(\d+)/i);
      if (issueMatch) return parseInt(issueMatch[1], 10);
    } catch (_) { /* no linkage readable */ }
    return null;
  }

  /** Reply for an approval that arrived after the state block was rebuilt at REVIEW. */
  function recoveredStateLostReply(found, prNumber) {
    var stage = found.state.review_pending_ci
      ? "the agent review is parked waiting for Java CI to go green; the Java CI wakeup will re-request it once CI completes"
      : "the agent review is being re-requested";
    return "⚠️ Ticket runner state was lost (the issue body was rewritten without its `TICKET_RUNNER_STATE` block) and has been rebuilt at "
      + found.state.phase + " for #" + found.issueNumber + "; " + stage
      + ". This approval did not merge PR #" + prNumber + " - approve again once the ticket is back in HUMAN_REVIEW.";
  }

  /** Persist a rebuilt state block at the given phase; returns { state, body } or null. */
  async function persistRecoveredState(issueNumber, baseBody, prNumber, phase) {
    var st = initState();
    st.phase = phase;
    st.pr = prNumber;
    st.review_in_progress = false;
    st.started = new Date().toISOString();
    st.history.push({
      event: "state_recovered",
      reason: "runner state block missing; rebuilt from existing PR #" + prNumber + " at " + phase,
      pr: prNumber,
      timestamp: new Date().toISOString()
    });
    var newBody = replaceOrAppendStatus(baseBody, st, issueNumber);
    try {
      await github.rest.issues.update({
        owner, repo, issue_number: issueNumber,
        body: newBody
      });
    } catch (err) {
      core.warning("recoverLostStateForPR: body update failed for #" + issueNumber + ": " + err.message);
      return null;
    }
    return { state: st, body: newBody };
  }

  /**
   * True when a PR comment shows the runner already routed this PR to HUMAN_REVIEW.
   * The approval-routing evidence ("Awaiting human approval" / "Routing to
   * HUMAN_REVIEW") must be the newest relevant comment: a later "/oc fix
   * Address ... feedback" request means the ticket left HUMAN_REVIEW for
   * FEEDBACK, so an older approval marker is stale and must not rebuild at
   * HUMAN_REVIEW (it would merge work whose changes_requested was never
   * addressed). All comment pages are read so very long threads cannot
   * silently compare against a truncated window.
   */
  async function prWasAwaitingHumanApproval(prNumber) {
    try {
      var list = [];
      var page = 1;
      while (true) {
        var comments = await github.rest.issues.listComments({
          owner, repo, issue_number: prNumber, per_page: 100, page: page
        });
        var batch = (comments && comments.data) ? comments.data : comments;
        if (!Array.isArray(batch) || batch.length === 0) break;
        list = list.concat(batch);
        if (batch.length < 100) break;
        page += 1;
      }
      var lastApproval = -1;
      var lastFeedback = -1;
      for (var i = 0; i < list.length; i++) {
        var b = (list[i] && list[i].body) || "";
        if (b.indexOf("Awaiting human approval") >= 0 || b.indexOf("Routing to HUMAN_REVIEW") >= 0) lastApproval = i;
        if (b.indexOf("/oc fix Address") >= 0) lastFeedback = i;
      }
      return lastApproval >= 0 && lastApproval > lastFeedback;
    } catch (err) {
      core.warning("recoverLostStateForPR: PR comment read failed for #" + prNumber + ": " + err.message);
    }
    return false;
  }

  /**
   * Rebuild a lost TICKET_RUNNER_STATE block for a PR-linked issue whose body
   * was rewritten without the marker (#856), for the approve/review readers.
   * Returns { issueNumber, body, state, recovered: true } or null.
   *
   * When the newest PR-comment evidence shows the ticket had already
   * reached HUMAN_REVIEW (the runner posts "Awaiting human approval" /
   * "Routing to HUMAN_REVIEW" on that transition, and PR comments survive
   * an issue-body edit), the block is rebuilt at HUMAN_REVIEW so the
   * pending approval merges. Stale evidence (a newer "/oc fix Address
   * ... feedback" request) does not qualify. Without that evidence the
   * existing workflow_run recovery owns it: the block is rebuilt at REVIEW
   * and the agent review is re-requested, so an approval can never
   * short-circuit a review that never ran.
   */
  async function recoverLostStateForPR(prNumber) {
    var linkedIssue = await linkedIssueNumberForPR(prNumber);
    if (!linkedIssue) return null;

    var issueData;
    try {
      issueData = await github.rest.issues.get({ owner, repo, issue_number: linkedIssue });
    } catch (err) {
      core.warning("recoverLostStateForPR: cannot read #" + linkedIssue + ": " + err.message);
      return null;
    }
    if (issueData.data.pull_request) return null;
    var body = issueData.data.body || "";
    if (parseState(body)) return null;

    var foundPR;
    try {
      foundPR = await h.findPRForIssue(linkedIssue);
    } catch (err) {
      core.warning("recoverLostStateForPR: findPRForIssue failed for #" + linkedIssue + ": " + err.message);
      return null;
    }
    if (foundPR !== prNumber) return null;

    if (await prWasAwaitingHumanApproval(prNumber)) {
      var persisted = await persistRecoveredState(linkedIssue, body, prNumber, "HUMAN_REVIEW");
      if (!persisted) return null;
      core.info("Ticket runner: #" + linkedIssue + " lost its runner state but PR #" + prNumber
        + " was already awaiting human approval; rebuilding block at HUMAN_REVIEW.");
      return { issueNumber: linkedIssue, body: persisted.body, state: persisted.state, recovered: true };
    }

    var recovered = await recoverLostState(linkedIssue, "success");
    if (!recovered) return null;
    var after;
    try {
      after = await github.rest.issues.get({ owner, repo, issue_number: linkedIssue });
    } catch (err) {
      core.warning("recoverLostStateForPR: cannot re-read #" + linkedIssue + ": " + err.message);
      return null;
    }
    var afterBody = after.data.body || "";
    var afterState = parseState(afterBody);
    if (!afterState) return null;
    return { issueNumber: linkedIssue, body: afterBody, state: afterState, recovered: true };
  }

  /** Search open issues for one whose TICKET_RUNNER_STATE.pr matches the given PR number. */
  async function findIssueByPR(prNumber) {
    // First, try to fetch PR to extract head branch ref or Closes/Fixes/Resolves #N
    try {
      var linkedIssue = await linkedIssueNumberForPR(prNumber);
      if (linkedIssue) {
        var issueData = await github.rest.issues.get({
          owner, repo, issue_number: linkedIssue
        });
        var state = parseState(issueData.data.body);
        if (state && (state.pr === prNumber || !state.pr)) {
          return { issueNumber: linkedIssue, body: issueData.data.body, state: state };
        }
      }
    } catch (_) { /* fall through to search */ }

    // Fallback: search recent open issues
    try {
      var issues = await github.rest.issues.listForRepo({
        owner, repo, state: "open", per_page: 50, sort: "updated", direction: "desc"
      });
      for (var i = 0; i < issues.data.length; i++) {
        var issue = issues.data[i];
        if (issue.pull_request) continue;
        var st = parseState(issue.body);
        if (st && st.pr === prNumber) {
          return { issueNumber: issue.number, body: issue.body, state: st };
        }
      }
    } catch (err) {
      core.warning("findIssueByPR search failed: " + err.message);
    }
    return null;
  }
};

// Export internals for testing
module.exports._parseState = parseState;
module.exports._initState = initState;
module.exports._serializeState = serializeState;
module.exports._replaceOrAppendState = replaceOrAppendState;
module.exports._replaceOrAppendStatus = replaceOrAppendStatus;
module.exports._renderStatusSection = renderStatusSection;
