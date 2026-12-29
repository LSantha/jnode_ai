module.exports = async ({ github, context, core }) => {
  const createHelpers = require('./orchestrator-helpers.js');
  const h = createHelpers({ github, context, core });
  const { triggerTask, findPRForIssue, getReviewPrompt, getAgentReviewVerdict,
          isBotUser, mergePR, COMPLETION_LABELS, SHORT_CIRCUIT_LABELS,
          DEFAULT_MAX_TURNS } = h;

  // --- Multi-Step Orchestrator Helpers (orchestrator-specific, not shared) ---
  function isMultiStepTask(task) {
    return typeof task === 'object' && task !== null;
  }

  function getTaskIssueNumber(task) {
    if (!task) return null;
    return isMultiStepTask(task) ? task.issue : task;
  }

  function initTaskObject(issueNumber) {
    return {
      issue: issueNumber,
      pr: null,
      phase: 'DEV',
      turn: 0,
      max_turns: DEFAULT_MAX_TURNS,
      retries: 0,
      review_in_progress: false
    };
  }

  // PR lookup for DEV completion: shared pulls lookup first, then a
  // "Created PR #N" issue-comment fallback for when the API has not indexed
  // the PR yet. Same shape as ticket-runner.js findPRForIssueWithComment.
  async function findPRForIssueWithComment(issueNumber) {
    const prNumber = await findPRForIssue(issueNumber);
    if (prNumber) return prNumber;

    try {
      const comments = await github.rest.issues.listComments({
        owner: context.repo.owner, repo: context.repo.repo, issue_number: issueNumber, per_page: 100
      });
      const list = (comments && comments.data) ? comments.data : comments;
      for (let i = list.length - 1; i >= 0; i--) {
        const body = (list[i] && list[i].body) || '';
        const match = body.match(/\b(?:Created|Opened) PR #(\d+)\b/i);
        if (match) return parseInt(match[1], 10);
      }
    } catch (err) {
      core.warning(`findPRForIssueWithComment failed: ${err.message}`);
    }
    return null;
  }


  // Helper to render a 20-char ASCII progress bar
  function renderBar(percent) {
    const barLength = 20;
    const filledLength = Math.round((percent / 100) * barLength);
    const emptyLength = barLength - filledLength;
    return `\`[${'='.repeat(filledLength)}${'>'.repeat(filledLength > 0 && emptyLength > 0 ? 1 : 0)}${'.'.repeat(Math.max(0, emptyLength - (filledLength > 0 && emptyLength > 0 ? 1 : 0)))}]\` ${percent}%`;
  }

  // Helper to update the master issue description and JSON state
  async function updateMasterIssue(issueNumber, state) {
    const totalTasks = state.queue.length + state.completed.length + state.failed.length + (state.current_task ? 1 : 0);
    const completedCount = state.completed.length;
    const failedCount = state.failed.length;
    const handledCount = completedCount + failedCount;

    const progressPercent = totalTasks > 0 ? Math.round((handledCount / totalTasks) * 100) : 0;
    const successPercent = totalTasks > 0 ? Math.round((completedCount / totalTasks) * 100) : 0;
    const successRate = handledCount > 0 ? Math.round((completedCount / handledCount) * 100) : 0;

    const progressBar = renderBar(progressPercent);
    const successBar = renderBar(successPercent);

    let currentTaskInfo = '-';
    if (state.current_task) {
      const tNum = getTaskIssueNumber(state.current_task);
      if (isMultiStepTask(state.current_task)) {
        const prInfo = state.current_task.pr ? ` → PR #${state.current_task.pr}` : '';
        const reviewInfo = state.current_task.review_in_progress ? ', Review in progress' : '';
        currentTaskInfo = `#${tNum}${prInfo} (Phase: ${state.current_task.phase}, Turn ${state.current_task.turn}/${state.current_task.max_turns}, Attempt ${state.current_task.retries + 1}/3${reviewInfo})`;
      } else {
        currentTaskInfo = `#${tNum} (Attempt ${state.retries + 1}/3)`;
      }
    }

    const statusEmoji = state.status === 'COMPLETED' ? '✅' : (state.status === 'IN_PROGRESS' ? '⏳' : '💤');

    // Human-readable status table
    let markdown = `## ${statusEmoji} Task Orchestrator Status

| Metric | Details |
| --- | --- |
| **Status** | ${state.status} |
| **Progress** | ${progressBar} (${handledCount}/${totalTasks} handled) |
| **Success** | ${successBar} (${completedCount}/${totalTasks} succeeded) |
| **Success Rate** | ${successRate}% (${completedCount}/${handledCount} handled) |
| **Current Task** | ${currentTaskInfo} |

### 📋 Queue List
`;

    // Build status map (taskNum -> {box, emoji, label})
    const statusMap = new Map();
    for (const t of state.completed) {
      statusMap.set(t, { box: 'x', emoji: '✅', label: 'Succeeded' });
    }
    if (state.current_task) {
      const tNum = getTaskIssueNumber(state.current_task);
      const label = isMultiStepTask(state.current_task) 
        ? `In Progress (Phase: ${state.current_task.phase})` 
        : `In Progress, Attempt ${state.retries + 1}/3`;
      statusMap.set(tNum, { box: ' ', emoji: '⏳', label });
    }
    for (const t of state.failed) {
      statusMap.set(t, { box: 'FAIL', emoji: '❌', label: 'Failed all attempts' });
    }
    for (const t of state.queue) {
      statusMap.set(t, { box: ' ', emoji: '📋', label: 'Queued' });
    }

    // Render in original order (state.order), not status-grouped order
    for (const taskNum of state.order) {
      const info = statusMap.get(taskNum);
      if (!info) continue;
      markdown += `- [${info.box}] #${taskNum} ${info.emoji} *(${info.label})*\n`;
    }

    // Append state JSON as hidden comment. History is capped for the same
    // reason as the ticket runner: the body is the runner's own store, the
    // suppressed-retry park pushes an entry per CI-heal completion, and a
    // persistently red PR would otherwise grow it until the body is unwritable.
    const persisted = Object.assign({}, state);
    if (Array.isArray(state.history)) {
      persisted.history = state.history.slice(-createHelpers.MAX_HISTORY_ENTRIES);
    }
    markdown += `\n<!-- ORCHESTRATOR_STATE:\n${JSON.stringify(persisted, null, 2)}\n-->`;

    core.info("Updating master issue body...");
    await github.rest.issues.update({
      owner: context.repo.owner,
      repo: context.repo.repo,
      issue_number: issueNumber,
      body: markdown
    });
  }

  // Helper to close the master issue when status becomes COMPLETED
  async function closeMasterIfDone(issueNumber, state) {
    if (state.status !== 'COMPLETED') return;
    try {
      const issue = await github.rest.issues.get({
        owner: context.repo.owner,
        repo: context.repo.repo,
        issue_number: issueNumber
      });
      if (issue.data.state === 'closed') {
        core.info(`Master issue #${issueNumber} already closed.`);
        return;
      }
      try {
        await github.rest.issues.addLabels({
          owner: context.repo.owner,
          repo: context.repo.repo,
          issue_number: issueNumber,
          labels: ['agent/done']
        });
      } catch (err) {
        core.warning(`Failed to add agent/done label to #${issueNumber}: ${err.message}`);
      }
      await github.rest.issues.update({
        owner: context.repo.owner,
        repo: context.repo.repo,
        issue_number: issueNumber,
        state: 'closed',
        state_reason: 'completed'
      });
      core.info(`Master issue #${issueNumber} closed (status: COMPLETED).`);
    } catch (err) {
      core.warning(`Failed to close master issue #${issueNumber}: ${err.message}`);
    }
  }

  // Java CI completions for the active PR: green re-runs review for deferred
  // merges, red posts one /oc fix per SHA. Returns true when it posted.
  async function handleJavaCICompletion(state) {
    const run = context.payload.workflow_run;
    if (!run || run.conclusion === 'skipped') return false;
    if (!isMultiStepTask(state.current_task) || !state.current_task.pr) return false;
    const task = state.current_task;
    const sha = run.head_sha || '';
    let prs = [];
    try {
      prs = await h.findPRsForSHA(sha);
    } catch (err) {
      core.warning("Java CI handler: findPRsForSHA failed: " + err.message);
      return false;
    }
    if (prs.indexOf(task.pr) < 0) return false;

    const prData = await github.rest.issues.get({
      owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr
    });
    const prLabels = h.extractLabels(prData.data);
    if (prLabels.includes('no-auto') || prLabels.includes('agent/in-progress')) return false;

    const runUrl = `https://github.com/${context.repo.owner}/${context.repo.repo}/actions/runs/${run.id}`;
    if (run.conclusion === 'success') {
      if (task.phase !== 'REVIEW' || task.review_in_progress) return false;
      state.history.push({ event: 'ci_green_rereview', task: task.issue, timestamp: new Date().toISOString() });
      // Trigger first, then set the flag. If the post throws, review_in_progress
      // stays false and the next green CI retries instead of stranding the task.
      try {
        await triggerTask(task.pr, getReviewPrompt());
        task.review_in_progress = true;
        task.review_pending_ci = false;
      } catch (err) {
        core.warning(`ci_green_rereview trigger failed for PR #${task.pr}: ${err.message}`);
      }
      return true;
    }
    if (task.phase !== 'REVIEW' && task.phase !== 'FEEDBACK') return false;
    const marker = `<!-- CI-HEAL:${sha.slice(0, 7)} -->`;
    const comments = await github.rest.issues.listComments({
      owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr, per_page: 100
    });
    const list = (comments && comments.data) ? comments.data : comments;
    for (const c of list) {
      if (((c && c.body) || '').indexOf(marker) >= 0) return false;
    }
    await triggerTask(task.pr, `/oc fix CI failed for ${sha.slice(0, 7)}: ${runUrl}\n${marker}\n\nRead the failing check output, fix the code on this branch, and push. Do not open a new PR.`);
    return true;
  }

  // 1. Find the Master Orchestrator Issue
  const issues = await github.rest.issues.listForRepo({
    owner: context.repo.owner,
    repo: context.repo.repo,
    labels: 'kind/orchestrator',
    state: 'open',
    per_page: 1
  });

  if (issues.data.length === 0) {
    core.info("No open issues with label 'kind/orchestrator' found. Skipping.");
    return;
  }

  const masterIssue = issues.data[0];
  const masterIssueNumber = masterIssue.number;
  core.info(`Found Master Orchestrator Issue: #${masterIssueNumber}`);

  // 2. Mutex Lock Check
  const labels = masterIssue.labels.map(l => l.name);
  if (labels.includes('orchestrator/locked')) {
    core.info("Orchestrator is locked by another running action. Exiting.");
    return;
  }

  // Apply Lock
  core.info("Acquiring lock by adding 'orchestrator/locked' label...");
  await github.rest.issues.addLabels({
    owner: context.repo.owner,
    repo: context.repo.repo,
    issue_number: masterIssueNumber,
    labels: ['orchestrator/locked']
  });

  try {
    const body = masterIssue.body || '';
    const jsonMatch = body.match(/<!-- ORCHESTRATOR_STATE:\s*([\s\S]*?)\s*-->/);
    let state = null;

    if (jsonMatch) {
      try {
        state = JSON.parse(jsonMatch[1]);
        core.info("Successfully loaded existing state from JSON.");

        state.status = (typeof state.status === 'string') ? state.status : 'IDLE';
        // current_task can now be an object. Only cast if it's a primitive number/string.
        if (state.current_task != null && typeof state.current_task !== 'object') {
          state.current_task = Number(state.current_task);
        } else if (state.current != null && typeof state.current !== 'object') {
          state.current_task = Number(state.current);
        }
        state.queue = Array.isArray(state.queue) ? state.queue.map(Number) : [];
        state.completed = Array.isArray(state.completed) ? state.completed.map(Number)
          : (Array.isArray(state.done) ? state.done.map(Number) : []);
        state.failed = Array.isArray(state.failed) ? state.failed.map(Number) : [];
        state.retries = (typeof state.retries === 'number') ? state.retries : 0;
        state.history = Array.isArray(state.history) ? state.history : [];
        state.order = Array.isArray(state.order) ? state.order.map(Number) : [];

        // Migration: if state.order is empty (older state), build from status-grouped
        // arrays. Order will be in status-grouped order, not original — but stable.
        if (state.order.length === 0) {
          const order = [];
          for (const t of state.completed) order.push(t);
          if (state.current_task) order.push(getTaskIssueNumber(state.current_task));
          for (const t of state.failed) order.push(t);
          for (const t of state.queue) order.push(t);
          state.order = order;
        }
      } catch (e) {
        core.warning("Failed to parse hidden JSON block. Re-initializing from Markdown. Error: " + e.message);
        state = null;
      }
    }

    // Initialize from Markdown if no valid JSON state exists
    if (!state) {
      core.info("Initializing fresh state from Markdown checklist...");
      const lines = body.split('\n');
      const queue = [];
      const completed = [];
      const failed = [];
      const order = [];

      let currentTask = null;
      const currentMatch = body.match(/Current:\s*(?:#)?(\d+|-)/i);
      if (currentMatch && currentMatch[1] !== '-') {
        currentTask = parseInt(currentMatch[1], 10);
      }

      for (const line of lines) {
        // Match "- [ ] #123", "- [x] #123", "- [FAIL] #123"
        const match = line.match(/^-\s*\[\s*([ xX]|FAIL)\s*\]\s*(?:.*?)#(\d+)/);
        if (match) {
          const statusChar = match[1].trim().toLowerCase();
          const taskNum = parseInt(match[2], 10);
          order.push(taskNum);
          if (statusChar === 'x') {
            completed.push(taskNum);
          } else if (statusChar === 'fail') {
            failed.push(taskNum);
          } else {
            // Only add to queue if it's not the currently active task
            if (taskNum !== currentTask) {
              queue.push(taskNum);
            }
          }
        }
      }

      state = {
        status: 'IDLE',
        current_task: currentTask,
        queue,
        completed,
        failed,
        retries: 0,
        history: [],
        order
      };
      core.info(`Initialized State: ${JSON.stringify(state)}`);
    }

    // 2.5. Self-Healing Guard: If current task is already done, mark it as success and advance
    // For multi-step tasks, this guard is skipped since "done" requires checking phases and PRs.
    if (state.current_task && !isMultiStepTask(state.current_task)) {
      try {
        const tNum = getTaskIssueNumber(state.current_task);
        const currentIssue = await github.rest.issues.get({
          owner: context.repo.owner,
          repo: context.repo.repo,
          issue_number: tNum
        });
        const sgLabels = (currentIssue.data.labels || []).map(l => (typeof l === 'string') ? l : l.name);
        const sgCompletionLabels = ['agent/done', 'agent/investigated', 'agent/skip', 'agent/blocked', 'agent/needs-info'];
        const sgHasLabel = sgCompletionLabels.some(l => sgLabels.includes(l));
        const sgIsDone = currentIssue.data.state === 'closed' || sgHasLabel;
        if (sgIsDone) {
          const reason = currentIssue.data.state === 'closed'
            ? 'ALREADY closed on GitHub'
            : `has completion label (${sgCompletionLabels.find(l => sgLabels.includes(l))})`;
          core.info(`Self-Healing Guard: Task #${tNum} ${reason}! Advancing queue.`);
          state.completed.push(tNum);
          state.history.push({ event: 'task_success', task: tNum, timestamp: new Date().toISOString() });
          
          // Advance to the next task immediately
          if (state.queue.length > 0) {
            state.current_task = initTaskObject(state.queue.shift());
            state.history.push({ event: 'start_task', task: state.current_task, timestamp: new Date().toISOString() });
            await triggerTask(getTaskIssueNumber(state.current_task));
          } else {
            state.current_task = null;
            state.retries = 0;
            state.status = 'COMPLETED';
            await github.rest.issues.createComment({
              owner: context.repo.owner,
              repo: context.repo.repo,
              issue_number: masterIssueNumber,
              body: "✅ All tasks in the queue have been processed."
            });
          }
          await updateMasterIssue(masterIssueNumber, state);
          await closeMasterIfDone(masterIssueNumber, state);
          return; // Exit fully since we transitioned state successfully!
        }
      } catch (err) {
        core.warning(`Failed to fetch status for active task #${getTaskIssueNumber(state.current_task)}: ${err.message}`);
      }
    }

    // 3. Process Event
    if (context.eventName === 'issue_comment') {
      core.info("Manual trigger via comment detected.");
      
      if (state.status !== 'IN_PROGRESS') {
        state.status = 'IN_PROGRESS';
      }

      // If no current task or manually restarting the current task, start the first queue task
      if (!state.current_task) {
        if (state.queue.length > 0) {
          state.current_task = initTaskObject(state.queue.shift());
          state.history.push({ event: 'start_task', task: state.current_task, timestamp: new Date().toISOString() });
          await triggerTask(getTaskIssueNumber(state.current_task));
        } else {
          state.status = 'COMPLETED';
          core.info("Queue is empty. Marking as COMPLETED.");
        }
      } else {
        core.info(`Orchestrator already in progress. Retriggering current task #${getTaskIssueNumber(state.current_task)}`);
        const target = isMultiStepTask(state.current_task) && state.current_task.pr ? state.current_task.pr : getTaskIssueNumber(state.current_task);
        const isReviewPhase = isMultiStepTask(state.current_task) && state.current_task.phase === 'REVIEW';

        // Never post /oc review on red CI: the reviewer could approve a PR
        // whose checks have not passed, and a human approval only re-checks CI.
        // Park instead; the
        // Java CI success wakeup re-runs review on green.
        if (isReviewPhase && state.current_task.pr && !(await h.isCIGreen(state.current_task.pr))) {
          h.parkForCI(state.current_task, state.current_task.pr, {
            event: 'retrigger_deferred',
            reason: 'ci_not_green',
            history: state.history,
            extra: { task: state.current_task.issue }
          });
          core.info(`Orchestrator: PR #${state.current_task.pr} CI not green; not prompting for review yet.`);
        } else {
          const msg = isMultiStepTask(state.current_task) && state.current_task.phase === 'FEEDBACK' ? "/oc fix Address review feedback."
                    : isReviewPhase ? getReviewPrompt()
                    : "/oc Please proceed with this task.";
          // Set the flag only after the trigger succeeds so a failed post cannot
          // strand it true forever.
          if (isReviewPhase) {
            state.current_task.review_pending_ci = false;
            await triggerTask(target, msg);
            state.current_task.review_in_progress = true;
            state.current_task.review_pending_ci = false;
          } else {
            await triggerTask(target, msg);
          }
        }
      }

      await updateMasterIssue(masterIssueNumber, state);
      await closeMasterIfDone(masterIssueNumber, state);

    } else if (context.eventName === 'workflow_run') {
      core.info("Workflow run completion trigger detected.");

      const wfName = (context.payload.workflow_run && context.payload.workflow_run.name) || 'opencode';
      if (wfName === 'Java CI') {
        const changed = await handleJavaCICompletion(state);
        if (changed) {
          await updateMasterIssue(masterIssueNumber, state);
        }
        return;
      }
      
      if (!state.current_task) {
        core.info("No active task in progress. Skipping.");
        return;
      }

      const conclusion = context.payload.workflow_run.conclusion;
      if (conclusion === 'skipped') return;

      const runTitle = context.payload.workflow_run.display_title || '';
      const match = runTitle.match(/Issue #(\d+)/);
      if (!match) return;
      
      const runIssueNumber = parseInt(match[1], 10);
      const tNum = getTaskIssueNumber(state.current_task);
      const prNum = isMultiStepTask(state.current_task) ? state.current_task.pr : null;

      if (runIssueNumber !== tNum && runIssueNumber !== prNum) {
        core.info(`Mismatch: run #${runIssueNumber} vs task issue #${tNum} / PR #${prNum}. Skipping.`);
        return;
      }

      let isDone = false; // Indicates if the entire task is finished and we should pop the next one

      if (!isMultiStepTask(state.current_task)) {
        // ONE-SHOT LOGIC
        const currentIssue = await github.rest.issues.get({
          owner: context.repo.owner, repo: context.repo.repo, issue_number: tNum
        });
        const issueLabels = (currentIssue.data.labels || []).map(l => (typeof l === 'string') ? l : l.name);
        const isComplete = currentIssue.data.state === 'closed' || COMPLETION_LABELS.some(l => issueLabels.includes(l));

        if (conclusion === 'success' && isComplete) {
          core.info(`Task #${tNum} succeeded (one-shot)!`);
          state.completed.push(tNum);
          isDone = true;
        } else {
          state.retries += 1;
          if (state.retries >= 3) {
            core.error(`Task #${tNum} reached max retries. FAILED.`);
            state.failed.push(tNum);
            isDone = true;
          } else {
            await triggerTask(tNum);
            await updateMasterIssue(masterIssueNumber, state);
            return;
          }
        }
      } else {
        // MULTI-STEP LOGIC
        const task = state.current_task;
        let phaseFailed = conclusion !== 'success';
        
        switch (task.phase) {
          case 'DEV': {
            const currentIssue = await github.rest.issues.get({
              owner: context.repo.owner, repo: context.repo.repo, issue_number: task.issue
            });
            const labels = (currentIssue.data.labels || []).map(l => l.name);
            if (!phaseFailed) {
              // A PR is the authoritative completion signal. Check it BEFORE the
              // short-circuit labels: a stale agent/needs-info must not hide a PR
              // the agent already opened. Same ordering as ticket-runner DEV.
              const foundPr = await findPRForIssueWithComment(task.issue);
              if (foundPr) {
                task.pr = foundPr;
                task.phase = 'REVIEW';
                task.retries = 0;
                // Never prompt for review on red CI. Park instead; the Java CI
                // success wakeup re-runs review once checks are green.
                if (await h.isCIGreen(foundPr)) {
                  try {
                    await triggerTask(task.pr, getReviewPrompt());
                    task.review_in_progress = true;
                    task.review_pending_ci = false;
                  } catch (err) {
                    core.warning(`review trigger failed for PR #${task.pr}: ${err.message}`);
                  }
                } else {
                  h.parkForCI(task, foundPr, {
                    event: 'review_deferred_ci',
                    history: state.history,
                    extra: { task: task.issue }
                  });
                  core.info(`Task #${task.issue}: PR #${foundPr} CI not green; deferring review prompt.`);
                }
              } else if (SHORT_CIRCUIT_LABELS.some(l => labels.includes(l))) {
                // Short-circuit completion
                state.completed.push(task.issue);
                isDone = true;
              } else if (labels.includes('agent/done')) {
                if (labels.includes('kind/feature') || labels.includes('kind/bug')) {
                  core.error(`#${task.issue}: agent/done but no PR. Retrying.`);
                  phaseFailed = true;
                } else {
                  state.completed.push(task.issue);
                  isDone = true;
                }
              } else {
                phaseFailed = true; // no completion labels found
              }
            }
            break;
          }
          case 'REVIEW': {
            task.review_in_progress = false;
            const currentPR = await github.rest.issues.get({
              owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr
            });
            const labels = (currentPR.data.labels || []).map(l => (typeof l === 'string') ? l : l.name);
            if (!phaseFailed) {
              if (SHORT_CIRCUIT_LABELS.some(l => labels.includes(l))) {
                state.completed.push(task.issue);
                isDone = true;
              } else {
                const verdict = await getAgentReviewVerdict(task.pr);
                if (verdict === 'approve') {
                  // The batch orchestrator does not run the live-validation
                  // stage (that lives in the ticket-runner): a ticket carrying
                  // the live-validation label is routed to HUMAN_REVIEW rather
                  // than auto-merged unvalidated.
                  let liveLabels = [];
                  let liveUnreadable = false;
                  try {
                    const liveInfo = await github.rest.issues.get({
                      owner: context.repo.owner, repo: context.repo.repo, issue_number: task.issue
                    });
                    liveLabels = (liveInfo.data.labels || []).map(l => (typeof l === 'string') ? l : l.name);
                  } catch (e) {
                    // Fail CLOSED: an unreadable label set must not let a
                    // live-validation ticket through unvalidated.
                    liveUnreadable = true;
                  }
                  const eligible = !liveUnreadable && !liveLabels.includes('live-validation') &&
                    await h.isAutoMergeEligible(task.issue, task.pr);
                  if (!eligible) {
                    task.phase = 'HUMAN_REVIEW';
                    task.retries = 0;
                    await github.rest.issues.createComment({
                      owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
                      body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI."
                    });
                  } else {
                    // CI first, then diff. A red-CI PR must never reach
                    // HUMAN_REVIEW: the only way out is a human approval, and a
                    // deferred merge on red CI has a wakeup while a queue parked
                    // in HUMAN_REVIEW does not.
                    const diffSafe = await h.isDiffSafe(task.pr);
                    const ciGreen = await h.isCIGreen(task.pr);
                    const forbidden = diffSafe ? false : await h.touchesForbiddenPath(task.pr);
                    // Only once CI is green: the base check costs API calls and
                    // a red-CI PR must be parked before anything else.
                    const baseInfo = ciGreen ? await h.checkBaseCurrency(task.pr)
                      : { current: true, base: "", lag: [] };
                    if (!ciGreen) {
                      h.parkForCI(task, task.pr, {
                        event: 'merge_deferred',
                        reason: 'ci_not_green',
                        history: state.history,
                        extra: { task: task.issue }
                      });
                      await github.rest.issues.createComment({
                        owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
                        body: "Agent review passed but auto-merge deferred: Java CI is not green yet. Will re-check when CI completes."
                      });
                    } else if (!baseInfo.current) {
                      // A stale branch must never reach the squash: it would
                      // revert the commits master gained since the branch was
                      // cut, with no CI signal (ticket #872).
                      task.phase = 'HUMAN_REVIEW';
                      task.retries = 0;
                      state.history.push({ event: 'merge_refused_base_stale', task: task.issue,
                        pr: task.pr, commits: baseInfo.total, timestamp: new Date().toISOString() });
                      await github.rest.issues.createComment({
                        owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
                        body: h.baseCurrencyComment(task.pr, baseInfo, "auto")
                      });
                      core.error(`Task #${task.issue} PR #${task.pr} is behind its base; routing to HUMAN_REVIEW.`);
                    } else if (forbidden) {
                      task.phase = 'HUMAN_REVIEW';
                      task.retries = 0;
                      await github.rest.issues.createComment({
                        owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
                        body: "Agent review passed but the diff touches a forbidden path (core/src/native/x86, jnode.properties, all/build.xml, or all/conf). This runner will not auto-merge it. Routing to HUMAN_REVIEW - if this must land, merge it yourself via the GitHub PR Review UI."
                      });
                    } else if (!diffSafe) {
                      task.phase = 'HUMAN_REVIEW';
                      task.retries = 0;
                      await github.rest.issues.createComment({
                        owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
                        body: "Agent review passed but the diff exceeds the auto-merge safety budget (isDiffSafe). Routing to HUMAN_REVIEW - approve via the GitHub PR Review UI to merge."
                      });
                    } else {
                      task.phase = 'MERGE';
                      await mergePR(task.pr);
                      state.completed.push(task.issue);
                      isDone = true;
                    }
                  }
                } else if (verdict === 'request-changes') {
                  task.turn += 1;
                  if (task.turn > task.max_turns) {
                    core.error(`Task #${task.issue} reached max turns. FAILED.`);
                    state.failed.push(task.issue);
                    isDone = true;
                  } else {
                    task.phase = 'FEEDBACK';
                    task.retries = 0;
                    await triggerTask(task.pr, "/oc fix Address review feedback.");
                  }
                } else {
                  phaseFailed = true; // Verdict not found
                }
              }
            }
            break;
          }
          case 'FEEDBACK': {
            const currentPR = await github.rest.issues.get({
              owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr
            });
            const labels = (currentPR.data.labels || []).map(l => (typeof l === 'string') ? l : l.name);
            if (!phaseFailed) {
              if (SHORT_CIRCUIT_LABELS.some(l => labels.includes(l))) {
                state.completed.push(task.issue);
                isDone = true;
              } else {
                task.phase = 'REVIEW';
                task.retries = 0;
                if (await h.isCIGreen(task.pr)) {
                  try {
                    await triggerTask(task.pr, getReviewPrompt());
                    task.review_in_progress = true;
                    task.review_pending_ci = false;
                  } catch (err) {
                    core.warning(`review trigger failed for PR #${task.pr}: ${err.message}`);
                  }
                } else {
                  h.parkForCI(task, task.pr, {
                    event: 'review_deferred_ci',
                    history: state.history,
                    extra: { task: task.issue }
                  });
                  core.info(`Task #${task.issue}: PR #${task.pr} CI not green after feedback; deferring review prompt.`);
                }
              }
            }
            break;
          }
          default:
            break;
        }

        if (phaseFailed) {
          // A retry that posts nothing must not cost a retry, whichever caller
          // arrives, and must be evaluated before the max-retries check. This is
          // the same hoist the ticket runner got: without it, three failed
          // completions against a task parked from DEV on red CI reach
          // retries >= 3 and fail the task -- advancing the queue with no review
          // ever requested and no label or comment left behind.
          if (task.phase === 'REVIEW' && task.pr && !(await h.isCIGreen(task.pr))) {
            h.parkForCI(task, task.pr, {
              reason: 'retry suppressed: CI not green',
              history: state.history,
              extra: { task: task.issue }
            });
            core.info(`Task #${task.issue} retry suppressed: PR #${task.pr} CI not green.`);
            await updateMasterIssue(masterIssueNumber, state);
            return;
          }
          task.retries += 1;
          if (task.retries >= 3) {
            core.error(`Task #${task.issue} phase ${task.phase} reached max retries. FAILED.`);
            state.failed.push(task.issue);
            isDone = true;
          } else {
            const target = task.pr ? task.pr : task.issue;
            const msg = task.phase === 'FEEDBACK' ? "/oc fix Address review feedback." : task.phase === 'REVIEW' ? getReviewPrompt() : "/oc Please proceed with this task.";
            // Set the flags only after the trigger succeeds so a failed post
            // cannot strand them forever.
            if (task.phase === 'REVIEW') {
              await triggerTask(target, msg);
              task.review_in_progress = true;
              task.review_pending_ci = false;
            } else {
              await triggerTask(target, msg);
            }
            await updateMasterIssue(masterIssueNumber, state);
            return;
          }
        }
      }

      // Trigger next task if isDone
      if (isDone) {
        if (state.queue.length > 0) {
          state.current_task = initTaskObject(state.queue.shift());
          state.history.push({ event: 'start_task', task: state.current_task, timestamp: new Date().toISOString() });
          await triggerTask(getTaskIssueNumber(state.current_task));
        } else {
          state.current_task = null;
          state.status = 'COMPLETED';
          await github.rest.issues.createComment({
            owner: context.repo.owner, repo: context.repo.repo, issue_number: masterIssueNumber,
            body: "✅ All tasks in the queue have been processed."
          });
        }
      }

      await updateMasterIssue(masterIssueNumber, state);
      await closeMasterIfDone(masterIssueNumber, state);

    } else if (context.eventName === 'pull_request_review') {
      core.info("Pull request review trigger detected.");
      
      if (!state.current_task || !isMultiStepTask(state.current_task)) return;
      const task = state.current_task;
      
      if (task.phase !== 'HUMAN_REVIEW') return;
      if (task.pr !== context.payload.pull_request.number) return;
      
      const reviewer = context.payload.review.user || {};
      if (isBotUser(reviewer)) {
        core.info("Ignoring review from bot identity.");
        return;
      }

      const assoc = context.payload.review.author_association;
      if (assoc && !['COLLABORATOR', 'MEMBER', 'OWNER'].includes(assoc)) {
        core.info(`Ignoring review from non-collaborator: ${assoc}`);
        return;
      }
      
      const reviewState = context.payload.review.state;
      if (reviewState === 'approved') {
        // A human approval is an instruction to merge, not an override of CI.
        // Re-check before merging: CI may have gone red since the merge gate
        // last ran, so this one re-checks before merging. The Java CI success
        // wakeup re-enters REVIEW on green.
        if (!(await h.isCIGreen(task.pr))) {
          task.phase = 'REVIEW';
          h.parkForCI(task, task.pr, {
            event: 'human_approved_ci_red',
            history: state.history,
            extra: { task: task.issue }
          });
          task.retries = 0;
          await updateMasterIssue(masterIssueNumber, state);
          await github.rest.issues.createComment({
            owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
            body: "Human approval recorded, but Java CI is not green yet. Not merging. Will re-check and merge when CI completes."
          });
          core.info(`Human approved PR #${task.pr} but CI is red; deferring merge.`);
          return;
        }
        // The human-approval path must refuse a stale branch too: a squash
        // applies the branch's whole tree, reverting the commits master gained
        // since the branch was cut, with no CI signal (ticket #872).
        const baseInfo = await h.checkBaseCurrency(task.pr);
        if (!baseInfo.current) {
          task.phase = 'REVIEW';
          task.retries = 0;
          state.history.push({ event: 'merge_refused_base_stale', task: task.issue,
            pr: task.pr, commits: baseInfo.total, timestamp: new Date().toISOString() });
          await updateMasterIssue(masterIssueNumber, state);
          await github.rest.issues.createComment({
            owner: context.repo.owner, repo: context.repo.repo, issue_number: task.pr,
            body: h.baseCurrencyComment(task.pr, baseInfo, "human")
          });
          core.error(`Human approved PR #${task.pr} but its branch is behind its base; refusing to merge.`);
          return;
        }
        task.phase = 'MERGE';
        await mergePR(task.pr);
        state.completed.push(task.issue);
        
        if (state.queue.length > 0) {
          state.current_task = initTaskObject(state.queue.shift());
          state.history.push({ event: 'start_task', task: state.current_task, timestamp: new Date().toISOString() });
          await triggerTask(getTaskIssueNumber(state.current_task));
        } else {
          state.current_task = null;
          state.status = 'COMPLETED';
          await github.rest.issues.createComment({
            owner: context.repo.owner, repo: context.repo.repo, issue_number: masterIssueNumber,
            body: "✅ All tasks in the queue have been processed."
          });
        }
      } else if (reviewState === 'changes_requested') {
        task.turn += 1;
        if (task.turn > task.max_turns) {
          state.failed.push(task.issue);
          if (state.queue.length > 0) {
            state.current_task = initTaskObject(state.queue.shift());
            await triggerTask(getTaskIssueNumber(state.current_task));
          } else {
            state.current_task = null;
            state.status = 'COMPLETED';
          }
        } else {
          task.phase = 'FEEDBACK';
          task.retries = 0;
          await triggerTask(task.pr, "/oc fix Address human review feedback.");
        }
      }
      
      await updateMasterIssue(masterIssueNumber, state);
      await closeMasterIfDone(masterIssueNumber, state);
    }

  } finally {
    // 4. Release Lock
    core.info("Releasing lock by removing 'orchestrator/locked' label...");
    await github.rest.issues.removeLabel({
      owner: context.repo.owner,
      repo: context.repo.repo,
      issue_number: masterIssueNumber,
      name: 'orchestrator/locked'
    }).catch(err => core.error("Failed to remove 'orchestrator/locked' label: " + err.message));
  }
};
