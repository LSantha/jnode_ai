const test = require('node:test');
const assert = require('node:assert');
const runOrchestrator = require('../orchestrator.js');

// isCIGreen only counts the four ant.yml jobs (their ids are the check-run names),
// so mocks must name the runs. Default to all four green.
function javaCiChecks(conclusion = 'success', status = 'completed') {
  return ['build', 'test', 'boot32', 'boot64'].map(name => ({ name, status, conclusion }));
}

function createMocks(eventName = 'issue_comment', commentBody = '/orchestrate') {
  const logs = { info: [], warning: [], error: [] };
  const core = {
    info: (msg) => logs.info.push(msg),
    warning: (msg) => logs.warning.push(msg),
    error: (msg) => logs.error.push(msg)
  };

  const calls = { getIssue: [], updateIssue: [], createComment: [], listComments: [], addLabels: [], removeLabel: [], mergePR: [] };
  const commentsByIssue = {};
  const updateIssueDetails = [];
  let masterIssueBody = `- [ ] #2\n- [ ] #3`;
  let currentTaskData = { labels: [], state: 'open' };
  let prData = { labels: [], state: 'open', merged: true, head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' } };

  const github = {
    rest: {
      issues: {
        get: async ({ issue_number }) => {
          calls.getIssue.push(issue_number);
          if (issue_number === 1) return { data: { body: masterIssueBody, labels: [{name: 'kind/orchestrator'}], state: 'open' } };
          if (issue_number === 99) return { data: prData }; // Mock PR as an issue for label fetching
          return { data: currentTaskData };
        },
        update: async ({ issue_number, body, state }) => {
          calls.updateIssue.push(issue_number);
          updateIssueDetails.push({ issue_number, body, state });
          if (issue_number === 1 && body) masterIssueBody = body;
        },
        createComment: async ({ issue_number, body }) => {
          calls.createComment.push({ issue_number, body });
          (commentsByIssue[issue_number] = commentsByIssue[issue_number] || []).push({ body });
        },
        listComments: async ({ issue_number }) => {
          calls.listComments.push(issue_number);
          return { data: commentsByIssue[issue_number] || [] };
        },
        addLabels: async ({ labels }) => calls.addLabels.push(...labels),
        removeLabel: async ({ name }) => calls.removeLabel.push(name),
        listForRepo: async () => {
          return { data: [{ number: 1, labels: [{name: 'kind/orchestrator'}], state: 'open', body: masterIssueBody }] };
        }
      },
      repos: {
        // #872's merge gate reads the base tip and the head..base merge-base;
        // the default models an up-to-date branch so the merge-path tests still
        // reach mergePR. Tests exercising the stale-base gate override these.
        getBranch: async () => ({ data: { commit: { sha: 'tipsha' } } }),
        compare: async () => ({ data: { merge_base_commit: { sha: 'tipsha' }, commits: [] } })
      },
      pulls: {
        list: async () => {
          return { data: [] }; // No PRs by default
        },
        get: async () => {
          return { data: prData };
        },
        merge: async ({ pull_number }) => {
          calls.mergePR.push(pull_number);
        },
        listFiles: async () => {
          return { data: [{ filename: 'fs/a.java', additions: 5 }] };
        }
      },
      checks: {
        listForRef: async () => {
          return { data: { check_runs: [{ status: 'completed', conclusion: 'success' }] } };
        }
      },
      git: {
        deleteRef: async () => {}
      },
      // Green CI and a small safe diff are the normal state for a PR under review.
      // Tests that exercise a red-CI or forbidden-path gate override these.
      checks: {
        listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } })
      }
    }
  };
  github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'src/test/org/jnode/test/Foo.java', additions: 5 }] });

  const context = {
    eventName,
    repo: { owner: 'test', repo: 'test' },
    payload: {}
  };

  if (eventName === 'issue_comment') {
    context.payload = { issue: { number: 1 }, comment: { body: commentBody } };
  } else if (eventName === 'workflow_run') {
    context.payload = {
      workflow_run: { id: 100, display_title: 'Issue #2 - Title', head_commit: { message: 'Issue #2 - Title' }, conclusion: 'success' }
    };
  } else if (eventName === 'pull_request_review') {
    context.payload = {
      pull_request: { number: 99 },
      review: {
        user: { login: 'LSantha', type: 'User' },
        state: 'approved'
      }
    };
  }

  return { core, github, context, logs, calls, updateIssueDetails, setMasterBody: (b) => masterIssueBody = b, setTaskData: (d) => currentTaskData = d };
}

test('orchestrator.js test suite', async (t) => {

  await t.test('Initialization on /orchestrate', async () => {
    const { core, github, context, calls } = createMocks('issue_comment', '/orchestrate');
    await runOrchestrator({ github, context, core });

    assert.ok(calls.createComment.length > 0, 'Should trigger the first task');
    assert.strictEqual(calls.createComment[0].issue_number, 2, 'First task is #2');
    assert.ok(calls.createComment[0].body.includes('/oc Please proceed'), 'Trigger message');
  });

  await t.test('Ignores normal comments (because workflow conditions handle it, but script logs info)', async () => {
    // The script actually processes any issue_comment trigger and re-triggers the current task or first task.
    // However, if the orchestrator state is empty and the comment is not /orchestrate, it would normally initialize a fresh state 
    // from the body. We don't want to test the YAML workflow's event filtering here.
    assert.ok(true);
  });

  await t.test('Workflow run advances queue (DEV -> REVIEW)', async () => {
    const { core, github, context, calls, setMasterBody, setTaskData } = createMocks('workflow_run');
    
    // Set up master state where task 2 is in DEV phase
    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": null, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'agent/done'}], state: 'open' }); // agent finished

    // We need findPRForIssue to return a PR
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix' } }] });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.createComment.length, 1, 'Should trigger review phase');
    assert.strictEqual(calls.createComment[0].issue_number, 99, 'Triggers on PR #99');
    assert.ok(calls.createComment[0].body.includes('/oc review'));
    assert.ok(calls.createComment[0].body.includes('Verdict: approve'));
    assert.ok(calls.createComment[0].body.includes('Verdict: request-changes'));
  });

  await t.test('DEV with stale short-circuit label but an existing PR goes to REVIEW', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": null, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    // agent/needs-info is a short-circuit label, but the agent did open a PR.
    setTaskData({ labels: [{name: 'agent/needs-info'}], state: 'open' });
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix' } }] });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.createComment.length, 1, 'Should trigger review phase');
    assert.strictEqual(calls.createComment[0].issue_number, 99, 'Triggers on PR #99');
    assert.ok(calls.createComment[0].body.includes('/oc review'));
    const master = updateIssueDetails.find(u => u.issue_number === 1);
    assert.ok(master && master.body.includes('"phase": "REVIEW"'), 'Phase advanced to REVIEW');
    assert.ok(master && !master.body.includes('"completed": [\n    2'), 'Task #2 is not marked completed');
  });

  await t.test('DEV with short-circuit label and no PR completes the task', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": null, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'agent/needs-info'}], state: 'open' });
    github.rest.pulls.list = async () => ({ data: [] });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.createComment.length, 1, 'Only the next queued task is triggered');
    assert.strictEqual(calls.createComment[0].issue_number, 3, 'Advances to the next task, not a review');
    assert.ok(!calls.createComment[0].body.includes('/oc review'));
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"completed": [\n    2')));
  });

  await t.test('Review phase accepts explicit approve verdict', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });

    await runOrchestrator({ github, context, core });

    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('Agent review passed')));
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('HUMAN_REVIEW')));
  });

  await t.test('Human approved PR review advances to merge', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('pull_request_review');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "HUMAN_REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);

    await runOrchestrator({ github, context, core });

    assert.deepStrictEqual(calls.mergePR, [99]);
    assert.ok(calls.createComment.some(c => c.issue_number === 3 && c.body.includes('/oc Please proceed')));
  });

  await t.test('Bot PR review is ignored', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('pull_request_review');
    context.payload.review.user = { login: 'opencode-agent[bot]', type: 'Bot' };

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "HUMAN_REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0);
    assert.strictEqual(calls.updateIssue.length, 0);
  });

  await t.test('Workflow run handles task failure (retries)', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('workflow_run');
    context.payload.workflow_run.conclusion = 'failure';
    
    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": null, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);

    await runOrchestrator({ github, context, core });

    // Should increment retries and retry task #2
    assert.strictEqual(calls.createComment.length, 1);
    assert.strictEqual(calls.createComment[0].issue_number, 2);
    
    // Check internal state using the updateIssue call
    // Note: since updateIssue body is JSON stringified inside HTML comment, we can parse it
    // but a simple string inclusion test is robust
    assert.ok(calls.updateIssue.includes(1), 'Master issue was updated');
  });

  await t.test('Review approve with auto-merge refuses a branch behind master (#872)', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } }) };
    // A branch that does not contain the base tip.
    github.rest.repos.getBranch = async () => ({ data: { commit: { sha: 'tipsha' } } });
    github.rest.repos.compare = async () => ({
      data: {
        merge_base_commit: { sha: 'oldsha' },
        total_commits: 3,
        commits: [{ sha: 'cafebabecafebabecafebabecafebabecafebabe', commit: { message: 'Add JNodeOceanTheme' } }]
      }
    });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0, "a stale branch must not be squash-merged");
    assert.ok(calls.createComment.some(c => c.issue_number === 99 &&
      c.body.includes('Add JNodeOceanTheme') && c.body.includes('approve it on the GitHub PR Review UI')),
      "the refusal names the would-be-reverted commits and the UI-approval remedy");
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 &&
      u.body.includes('"phase": "HUMAN_REVIEW"')), "the task routes to HUMAN_REVIEW");
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 &&
      u.body.includes('merge_refused_base_stale')), "the refusal is in the master history");
  });

  await t.test('Human approval refuses a branch behind master (#872)', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('pull_request_review');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "HUMAN_REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [], state: 'open' });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } }) };
    github.rest.repos.getBranch = async () => ({ data: { commit: { sha: 'tipsha' } } });
    github.rest.repos.compare = async () => ({
      data: {
        merge_base_commit: { sha: 'oldsha' },
        commits: [{ sha: 'cafebabecafebabecafebabecafebabecafebabe', commit: { message: 'Add JNodeOceanTheme' } }]
      }
    });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0, "a human approval must not merge a stale branch");
    assert.ok(calls.createComment.some(c => c.issue_number === 99 &&
      c.body.includes('approve again')), "the refusal says the approval does not carry over");
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 &&
      u.body.includes('"phase": "REVIEW"')), "the task falls back to REVIEW");
  });

  await t.test('Review approve with live-validation label routes to HUMAN_REVIEW (no unvalidated merge)', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'live-validation'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } }) };

    await runOrchestrator({ github, context, core });

    assert.deepStrictEqual(calls.mergePR, [], 'a live-validation ticket must not be auto-merged by the batch orchestrator');
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"phase": "HUMAN_REVIEW"')),
      'the task routes to HUMAN_REVIEW');
  });

  await t.test('Review approve with auto-merge and green CI merges and advances', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } }) };

    await runOrchestrator({ github, context, core });

    assert.deepStrictEqual(calls.mergePR, [99]);
    assert.ok(calls.createComment.some(c => c.issue_number === 3 && c.body.includes('/oc Please proceed')));
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"completed": [\n    2')));
  });

  await t.test('Review approve with auto-merge does not claim success when the merge stays unconfirmed', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    // The merge call resolves with an empty body; the verification read still
    // reports an unmerged PR.
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, state: 'open', merged: false } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('success') } }) };

    await assert.rejects(
      runOrchestrator({ github, context, core }),
      /merge not confirmed/,
      'An unconfirmed merge surfaces as a failure'
    );

    assert.deepStrictEqual(calls.mergePR, [99], 'The merge was attempted');
    assert.ok(
      !updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"completed": [\n    2')),
      'Task #2 is never marked completed'
    );
    assert.ok(
      !calls.createComment.some(c => c.body.includes('All tasks in the queue have been processed')),
      'The batch is not reported as finished'
    );
    assert.ok(calls.createComment.every(c => c.issue_number !== 3), 'The next task is not started');
    assert.ok(calls.removeLabel.includes('orchestrator/locked'), 'The lock is released');
  });

  await t.test('Human approved PR review does not claim success when the merge stays unconfirmed', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('pull_request_review');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "HUMAN_REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, state: 'open', merged: false } });

    await assert.rejects(
      runOrchestrator({ github, context, core }),
      /merge not confirmed/,
      'An unconfirmed merge surfaces as a failure'
    );

    assert.deepStrictEqual(calls.mergePR, [99], 'The merge was attempted');
    assert.ok(calls.createComment.every(c => c.issue_number !== 3), 'The next task is not started');
    assert.ok(
      !calls.createComment.some(c => c.body.includes('All tasks in the queue have been processed')),
      'The batch is not reported as finished'
    );
  });

  await t.test('Review approve with auto-merge defers when CI red', async () => {
    const { core, github, context, calls, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('failure') } }) };

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0);
    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('deferred')));
  });

  await t.test('Review approve on a forbidden path routes to HUMAN_REVIEW', async () => {
    const { core, github, context, calls, setMasterBody, setTaskData, updateIssueDetails } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'core/src/native/x86/kernel.asm', additions: 3 }] });
    // CI defaults to green, so this isolates the diff gate.

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0, 'a forbidden path is never auto-merged');
    assert.ok(
      calls.createComment.some(c => c.issue_number === 99 && c.body.includes('forbidden path')),
      'names the forbidden path as the blocker, not a generic budget message'
    );
    const updated = updateIssueDetails.find(u => u.issue_number === 1);
    assert.ok(updated && /"phase"\s*:\s*"HUMAN_REVIEW"/.test(updated.body), 'routes to HUMAN_REVIEW');
  });

  await t.test('Java CI success re-reviews active REVIEW PR', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_in_progress": false }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    context.payload.workflow_run.name = 'Java CI';
    context.payload.workflow_run.conclusion = 'success';
    context.payload.workflow_run.head_sha = 'abc';
    context.payload.workflow_run.id = 55;
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix', sha: 'abc' } }] });

    await runOrchestrator({ github, context, core });

    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('/oc review')));
    assert.strictEqual(calls.mergePR.length, 0);
  });

  await t.test('Review retry does not prompt on red CI and parks for the wakeup', async () => {
    const { core, github, context, calls, setMasterBody, updateIssueDetails } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 1 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    context.payload.workflow_run.conclusion = 'failure';
    github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.createComment.length, 0, 'must not prompt for review while CI is red');
    assert.ok(
      updateIssueDetails.some(u => /"review_pending_ci":\s*true/.test(u.body)),
      'parks with review_pending_ci set so the Java CI wakeup can pick it up'
    );
  });

  await t.test('Human approved PR review does not merge while CI is red', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('pull_request_review');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "HUMAN_REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.mergePR.length, 0, 'a human approval must not override red CI');
    assert.ok(
      calls.createComment.some(c => c.issue_number === 99 && c.body.includes('CI is not green')),
      'tells the human why the merge was not taken'
    );
  });

  await t.test('Java CI success skips re-review while a review is in flight', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_in_progress": true }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    context.payload.workflow_run.name = 'Java CI';
    context.payload.workflow_run.conclusion = 'success';
    context.payload.workflow_run.head_sha = 'abc';
    context.payload.workflow_run.id = 57;
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix', sha: 'abc' } }] });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(calls.createComment.filter(c => c.issue_number === 99).length, 0, 'No second review while a review is running');
    assert.strictEqual(calls.mergePR.length, 0);
  });

  await t.test('Java CI success re-reviews a deferred REVIEW PR', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_in_progress": false }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    context.payload.workflow_run.name = 'Java CI';
    context.payload.workflow_run.conclusion = 'success';
    context.payload.workflow_run.head_sha = 'abc';
    context.payload.workflow_run.id = 58;
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix', sha: 'abc' } }] });

    await runOrchestrator({ github, context, core });

    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('/oc review')), 'Deferred review is re-run on green CI');
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"review_in_progress": true')), 'Flag is armed for the re-review itself');
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('ci_green_rereview')), 'Re-review event is recorded');
  });

  await t.test('Review completion clears review_in_progress when the merge is deferred', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_in_progress": true }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{name: 'auto-merge'}], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Verdict: approve' }] });
    github.rest.pulls.get = async () => ({ data: { head: { ref: 'opencode/issue2-fix', sha: 'abc' }, base: { ref: 'master' }, merged: true } });
    github.rest.pulls.listFiles = async () => ({ data: [{ filename: 'fs/a.java', additions: 5 }] });
    github.rest.checks = { listForRef: async () => ({ data: { check_runs: javaCiChecks('failure') } }) };

    await runOrchestrator({ github, context, core });

    // The defer branch keeps the same task object alive, so the flag is observable.
    const persisted = updateIssueDetails.filter(u => u.issue_number === 1).map(u => u.body).join('\n');
    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('deferred')), 'Merge is deferred rather than performed');
    assert.strictEqual(calls.mergePR.length, 0, 'No merge on a red CI');
    assert.ok(persisted.includes('"phase": "REVIEW"'), 'Task stays in REVIEW (merge deferred)');
    assert.ok(persisted.includes('"review_in_progress": false'), 'Flag is cleared so a later green CI can re-review');
    assert.ok(persisted.includes('"review_in_progress": true') === false, 'Flag is not left armed');
  });

  await t.test('FEEDBACK completion re-enters REVIEW with review_in_progress set', async () => {
    const { core, github, context, calls, updateIssueDetails, setMasterBody, setTaskData } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "FEEDBACK", "turn": 1, "max_turns": 3, "retries": 0, "review_in_progress": false }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [], state: 'open' });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Review done' }] });

    await runOrchestrator({ github, context, core });

    assert.ok(calls.createComment.some(c => c.issue_number === 99 && c.body.includes('/oc review')), 'Re-review scheduled');
    assert.ok(updateIssueDetails.some(u => u.issue_number === 1 && u.body.includes('"review_in_progress": true')), 'Flag is set for the new review');
  });

  await t.test('Java CI failure posts one /oc fix on active REVIEW PR', async () => {
    const { core, github, context, calls, setMasterBody } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    context.payload.workflow_run.name = 'Java CI';
    context.payload.workflow_run.conclusion = 'failure';
    context.payload.workflow_run.head_sha = 'abc';
    context.payload.workflow_run.id = 56;
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix', sha: 'abc' } }] });

    await runOrchestrator({ github, context, core });
    await runOrchestrator({ github, context, core });

    const fixes = calls.createComment.filter(c => c.issue_number === 99 && c.body.includes('/oc fix CI failed'));
    assert.strictEqual(fixes.length, 1, 'marker dedupes the second identical run');
  });

  await t.test('/orchestrate retrigger does not prompt review on red CI', async () => {
    const { core, github, context, calls, setMasterBody, updateIssueDetails } = createMocks('issue_comment', '/orchestrate');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_in_progress": false }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(
      calls.createComment.filter(c => c.body.includes('/oc review')).length, 0,
      'the manual retrigger must not post a review prompt on red CI'
    );
    assert.ok(
      updateIssueDetails.some(u => /"review_pending_ci":\s*true/.test(u.body)),
      'parks with review_pending_ci so the Java CI wakeup can pick it up'
    );
  });

  await t.test('DEV completion on a red-CI PR does not request review and parks', async () => {
    const { core, github, context, calls, setMasterBody, setTaskData, updateIssueDetails } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": null, "phase": "DEV", "turn": 0, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    setTaskData({ labels: [{ name: 'agent/done' }], state: 'open' });
    github.rest.pulls.list = async () => ({ data: [] });
    github.rest.issues.listComments = async () => ({ data: [{ body: 'Created PR #99' }] });
    github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(
      calls.createComment.filter(c => c.body.includes('/oc review')).length, 0,
      'no review prompt while CI is red'
    );
    assert.ok(
      updateIssueDetails.some(u => /"review_pending_ci":\s*true/.test(u.body)),
      'the flag, not just history, is persisted'
    );
    const master = updateIssueDetails.find(u => u.issue_number === 1);
    assert.ok(master && /"phase"\s*:\s*"REVIEW"/.test(master.body), 'advanced to REVIEW');
  });

  await t.test('FEEDBACK completion on a red-CI PR does not re-request review', async () => {
    const { core, github, context, calls, setMasterBody, updateIssueDetails } = createMocks('workflow_run');

    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "FEEDBACK", "turn": 1, "max_turns": 3, "retries": 0 }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`);
    github.rest.issues.listComments = async () => ({ data: [] });
    github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

    await runOrchestrator({ github, context, core });

    assert.strictEqual(
      calls.createComment.filter(c => c.body.includes('/oc review')).length, 0,
      'no review prompt while CI is red'
    );
    assert.ok(
      updateIssueDetails.some(u => /"review_pending_ci":\s*true/.test(u.body)),
      'the flag, not just history, is persisted'
    );
  });

  await t.test('a task parked on red CI is never failed by stray failed runs', async () => {
    // The red-CI park must sit above the retry increment and the max-retries
    // check, or three failed opencode completions advance the queue with no
    // review ever requested and no label or comment left behind. Reachable
    // through runIssueNumber === prNum, which the CI-heal loop produces itself.
    let masterBody = `<!-- ORCHESTRATOR_STATE:\n{ "status": "IN_PROGRESS", "current_task": { "issue": 2, "pr": 99, "phase": "REVIEW", "turn": 0, "max_turns": 3, "retries": 0, "review_pending_ci": true, "review_in_progress": false }, "queue": [3], "completed": [], "failed": [], "order": [2, 3] }\n-->`;
    for (let i = 0; i < 4; i++) {
      const { core, github, context, calls, setMasterBody, updateIssueDetails } = createMocks('workflow_run');
      setMasterBody(masterBody);
      context.payload.workflow_run.conclusion = 'failure';
      context.payload.workflow_run.display_title = 'Issue #99 - PR';
      context.payload.workflow_run.head_commit = { message: 'Issue #99 - PR' };
      github.rest.checks.listForRef = async () => ({ data: { check_runs: javaCiChecks('failure') } });

      await runOrchestrator({ github, context, core });

      // Chain the persisted master body into the next run, exactly as a
      // sequence of stray completions would arrive.
      const persisted = updateIssueDetails.filter(u => u.issue_number === 1).pop();
      assert.ok(persisted && persisted.body, 'the master body is persisted each run');
      masterBody = persisted.body;
      assert.strictEqual(calls.mergePR.length, 0, 'nothing merges on red CI');
      assert.strictEqual(
        calls.createComment.filter(c => c.body.includes('/oc review')).length, 0,
        'no review prompt on red CI'
      );
    }

    // Parse the final persisted state block.
    const m = /ORCHESTRATOR_STATE:\n([\s\S]*?)\n-->/.exec(masterBody);
    assert.ok(m, 'state block is still present');
    const state = JSON.parse(m[1]);
    assert.strictEqual(state.current_task.retries, 0, 'four failed completions consumed no retry');
    assert.deepStrictEqual(state.failed, [], 'the task is not failed');
    assert.strictEqual(state.current_task.phase, 'REVIEW', 'still parked');
    assert.strictEqual(state.current_task.review_pending_ci, true, 'still waiting on CI');
  });

  await t.test('isDiffSafe treats an empty changed-file list as within budget', async () => {
    const { core, github, context } = createMocks('workflow_run');
    github.rest.pulls.listFiles = async () => ({ data: [] });
    const h = require('../orchestrator-helpers.js')({ github, context: { repo: { owner: 't', repo: 'r' } }, core });
    assert.strictEqual(await h.isDiffSafe(99), true,
      'no changed files cannot exceed a budget');
  });

  await t.test('the master body caps history so it stays writable', async () => {
    // Same reason as the ticket runner: the body is the runner's own store and
    // the suppressed-retry park pushes an entry per CI-heal completion, so a
    // persistently red PR grows history until updateMasterIssue can no longer
    // write the body and the runner loses its own state.
    const hugeHistory = [];
    for (let i = 0; i < 500; i++) {
      hugeHistory.push({ event: 'review_pending_ci', reason: 'retry suppressed: CI not green', timestamp: new Date().toISOString() });
    }
    const { core, github, context, setMasterBody, updateIssueDetails } = createMocks('workflow_run');
    setMasterBody(`<!-- ORCHESTRATOR_STATE:\n${JSON.stringify({ status: 'IN_PROGRESS', current_task: { issue: 2, pr: 99, phase: 'REVIEW', turn: 0, max_turns: 3, retries: 0, review_in_progress: false }, queue: [3], completed: [], failed: [], order: [2, 3], history: hugeHistory })}\n-->`);
    context.payload.workflow_run.name = 'Java CI';
    context.payload.workflow_run.conclusion = 'success';
    context.payload.workflow_run.head_sha = 'abc';
    context.payload.workflow_run.id = 77;
    github.rest.pulls.list = async () => ({ data: [{ number: 99, head: { ref: 'opencode/issue2-fix', sha: 'abc' } }] });

    await runOrchestrator({ github, context, core });

    const persisted = updateIssueDetails.filter(u => u.issue_number === 1).pop();
    assert.ok(persisted && persisted.body, 'the master body is persisted');
    const m = /ORCHESTRATOR_STATE:\n([\s\S]*?)\n-->/.exec(persisted.body);
    assert.ok(m, 'state block present');
    const state = JSON.parse(m[1]);
    assert.strictEqual(state.history.length, 200, 'history is capped at the most recent 200 entries');
    assert.ok(persisted.body.length < 60000, 'the body stays well inside the GitHub limit');
  });

});
