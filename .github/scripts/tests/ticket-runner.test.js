const test = require("node:test");
const assert = require("node:assert");

const runTicketRunner = require("../ticket-runner.js");
const createHelpers = require("../orchestrator-helpers.js");

// isCIGreen only counts the four ant.yml jobs (their ids are the check-run names),
// so mocks must name the runs. Default to all four green.
function javaCiChecks(conclusion = "success", status = "completed") {
  return ["build", "test", "boot32", "boot64"].map(name => ({ name, status, conclusion }));
}
const {
  _parseState,
  _initState,
  _serializeState,
  _replaceOrAppendState,
  _replaceOrAppendStatus,
  _renderStatusSection
} = runTicketRunner;

function createMocks(eventName, {
  commentBody = "/run",
  authorAssociation = "COLLABORATOR",
  isPR = false,
  commentOnPR = false,
  issueNumber = 42,
  issueBody = "Original issue body description",
  issueUser = { login: "LSantha", type: "User" },
  issueLabels = [{ name: "kind/bug" }],
  runDisplayTitle = "Issue #42 - Fix bug",
  runConclusion = "success",
  runName = "opencode",
  runHeadSha = "abc123",
  labelName = "kind/bug",
  prNumber = 99,
  prBody = "Closes #42",
  prLabels = [],
  prHeadRef = "opencode/issue42-fix",
  mergeError = null,
  getIssueError = null,
  getIssueErrorAt = 1, // throw on this call to issues.get for the target issue, not from this call on
  reviewUser = { login: "LSantha", type: "User" },
  reviewAssociation = "OWNER",
  reviewState = "approved",
  orchestratorMasters = [],
  activeRuns = {},
  queuedIssues = []
} = {}) {
  const logs = { info: [], error: [], warn: [] };
  const calls = {
    getIssue: [],
    updateIssue: [],
    createComment: [],
    addLabels: [],
    removeLabel: [],
    mergePR: [],
    listComments: [],
    listWorkflowRuns: []
  };
  const updateIssueDetails = [];

  let currentIssueBody = issueBody;
  let currentIssueLabels = [...issueLabels];
  let currentIssueState = "open";

  let currentPRBody = prBody;
  let currentPRLabels = [...prLabels];
  let currentPRHead = { ref: prHeadRef, sha: "abc123" };
  let currentPRMerged = true;

  let commentsOnPR = [];
  let commentsOnIssue = [];
  let prListOverride = null;
  let prFiles = [{ filename: "fs/src/fs/org/jnode/fs/jfat/FatChain.java", additions: 10 }];
  let checkRuns = javaCiChecks();
  let masterIssues = [...orchestratorMasters];
  let getIssueCalls = 0;

  const core = {
    info: (msg) => logs.info.push(msg),
    error: (msg) => logs.error.push(msg),
    warning: (msg) => logs.warn.push(msg)
  };

  const github = {
    rest: {
      issues: {
        get: async ({ issue_number }) => {
          calls.getIssue.push(issue_number);
          getIssueCalls += 1;
          if (getIssueError !== null && issue_number === issueNumber) {
            if (getIssueCalls === getIssueErrorAt) {
              var e = getIssueError;
              getIssueError = null; // one transient failure, not a permanent one
              throw new Error(e);
            }
          }
          if (issue_number === issueNumber) {
            return {
              data: {
                number: issueNumber,
                body: currentIssueBody,
                labels: currentIssueLabels,
                state: currentIssueState,
                user: issueUser
              }
            };
          }
          if (issue_number === prNumber) {
            return {
              data: {
                number: prNumber,
                body: currentPRBody,
                labels: currentPRLabels,
                state: "open",
                pull_request: {}
              }
            };
          }
          return { data: { number: issue_number, body: "", labels: [], state: "open" } };
        },
        update: async ({ issue_number, body, state }) => {
          calls.updateIssue.push(issue_number);
          updateIssueDetails.push({ issue_number, body, state });
          if (issue_number === issueNumber) {
            if (body !== undefined) currentIssueBody = body;
            if (state !== undefined) currentIssueState = state;
          }
        },
        createComment: async ({ issue_number, body }) => {
          calls.createComment.push({ issue_number, body });
          if (issue_number === prNumber) {
            commentsOnPR.push({ body });
          }
        },
        listComments: async ({ issue_number }) => {
          calls.listComments.push(issue_number);
          if (issue_number === prNumber) {
            return { data: commentsOnPR };
          }
          return { data: commentsOnIssue };
        },
        addLabels: async ({ issue_number, labels }) => {
          calls.addLabels.push({ issue_number, labels });
          if (issue_number === issueNumber) {
            for (const l of labels) currentIssueLabels.push({ name: l });
          }
        },
        removeLabel: async ({ issue_number, name }) => {
          calls.removeLabel.push({ issue_number, name });
          if (issue_number === issueNumber) {
            currentIssueLabels = currentIssueLabels.filter(l => (l.name || l) !== name);
          }
        },
        listForRepo: async (params) => {
          if (params && params.labels === "kind/orchestrator") {
            return { data: masterIssues };
          }
          if (params && params.labels === "agent/queued") {
            return { data: queuedIssues };
          }
          return {
            data: [
              {
                number: issueNumber,
                body: currentIssueBody,
                labels: currentIssueLabels,
                state: currentIssueState
              }
            ]
          };
        }
      },
      repos: {
        // #872's merge gate reads the base branch tip and the head..base
        // merge-base; the default here models an up-to-date branch so existing
        // merge-path tests still reach mergePR.
        getBranch: async () => ({ data: { commit: { sha: 'tipsha' } } }),
        compare: async () => ({
          data: { merge_base_commit: { sha: 'tipsha' }, commits: [] }
        })
      },
      pulls: {
        listReviews: async () => ({ data: [] }),
        list: async () => {
          if (prListOverride) return { data: prListOverride };
          return {
            data: [
              {
                number: prNumber,
                head: currentPRHead,
                body: currentPRBody,
                state: "open"
              }
            ]
          };
        },
        get: async ({ pull_number }) => {
          return {
            data: {
              number: pull_number,
              head: currentPRHead,
              base: { ref: "master" },
              body: currentPRBody,
              state: currentPRMerged ? "closed" : "open",
              merged: currentPRMerged
            }
          };
        },
        merge: async ({ pull_number }) => {
          calls.mergePR.push(pull_number);
          if (mergeError) throw new Error(mergeError);
        },
        listFiles: async () => {
          return { data: prFiles };
        }
      },
      checks: {
        listForRef: async () => {
          return { data: { check_runs: checkRuns } };
        }
      },
      actions: {
        listWorkflowRuns: async ({ workflow_id }) => {
          calls.listWorkflowRuns.push(workflow_id);
          return { data: { total_count: (activeRuns[workflow_id] || []).length, workflow_runs: activeRuns[workflow_id] || [] } };
        }
      },
      git: {
        deleteRef: async () => {}
      }
    }
  };

  const context = {
    eventName,
    repo: { owner: "test", repo: "test" },
    payload: {}
  };

  if (eventName === "issue_comment") {
    // commentOnPR models a comment left on the pull request itself (the
    // `/oc approve` shape): the event's issue.number is the PR number while the
    // ticket state still lives on the linked issue.
    context.payload = {
      issue: {
        number: commentOnPR ? prNumber : issueNumber,
        pull_request: (isPR || commentOnPR) ? {} : undefined
      },
      comment: {
        body: commentBody,
        author_association: authorAssociation
      }
    };
  } else if (eventName === "workflow_run") {
    context.payload = {
      workflow_run: {
        id: 1001,
        name: runName,
        head_sha: runHeadSha,
        display_title: runDisplayTitle,
        conclusion: runConclusion
      }
    };
  } else if (eventName === "issues") {
    context.payload = {
      issue: {
        number: issueNumber
      },
      label: {
        name: labelName
      }
    };
  } else if (eventName === "pull_request_review") {
    context.payload = {
      pull_request: {
        number: prNumber
      },
      review: {
        user: reviewUser,
        author_association: reviewAssociation,
        state: reviewState
      }
    };
  }

  return {
    core,
    github,
    context,
    logs,
    calls,
    updateIssueDetails,
    setIssueBody: (b) => { currentIssueBody = b; },
    setIssueLabels: (l) => { currentIssueLabels = l; },
    setCommentsOnPR: (c) => { commentsOnPR = c; },
    setIssueComments: (c) => { commentsOnIssue = c; },
    setPRFiles: (f) => { prFiles = f; },
    setPRList: (l) => { prListOverride = l; },
    setCheckRuns: (r) => { checkRuns = r; },
    setPRMerged: (m) => { currentPRMerged = m; },
    setIssueState: (s) => { currentIssueState = s; },
    setQueuedIssues: (q) => { queuedIssues = q; },
    getIssueBody: () => currentIssueBody
  };
}

test("ticket-runner.js internal utilities", async (t) => {
  await t.test("_initState defaults and custom max_turns", () => {
    const s1 = _initState();
    assert.strictEqual(s1.phase, "DEV");
    assert.strictEqual(s1.turn, 0);
    assert.strictEqual(s1.max_turns, createHelpers.DEFAULT_MAX_TURNS);
    assert.strictEqual(s1.retries, 0);
    assert.strictEqual(s1.review_in_progress, false);
    assert.strictEqual(s1.pr, null);
    assert.deepStrictEqual(s1.history, []);

    const s2 = _initState(5);
    assert.strictEqual(s2.max_turns, 5);
  });

  await t.test("_parseState and _serializeState", () => {
    const state = { phase: "REVIEW", pr: 12, turn: 1, max_turns: 3, retries: 0 };
    const serialized = _serializeState(state);
    assert.ok(serialized.startsWith("<!-- TICKET_RUNNER_STATE:\n"));
    assert.ok(serialized.endsWith("\n-->"));

    const parsed = _parseState(serialized);
    assert.deepStrictEqual(parsed, state);

    assert.strictEqual(_parseState("No state here"), null);
    assert.strictEqual(_parseState(null), null);
    assert.strictEqual(_parseState("<!-- TICKET_RUNNER_STATE:\ninvalid json\n-->"), null);
  });

  await t.test("_replaceOrAppendState appends and updates state", () => {
    const s1 = { phase: "DEV" };
    const b1 = _replaceOrAppendState("Description", s1);
    assert.ok(b1.includes("Description"));
    assert.deepStrictEqual(_parseState(b1), s1);

    const s2 = { phase: "REVIEW" };
    const b2 = _replaceOrAppendState(b1, s2);
    assert.deepStrictEqual(_parseState(b2), s2);
  });

  await t.test("_serializeState caps history so the state block stays writable", () => {
    // GitHub caps issue bodies at 65536 chars and the body is the runner's own
    // store. The suppressed-retry park pushes an entry per CI-heal completion,
    // so a persistently red PR grows history without bound until the body is
    // unwritable and the runner can no longer persist its own state.
    const big = { phase: "REVIEW", pr: 12, history: [] };
    for (var i = 0; i < 500; i++) {
      big.history.push({ event: "review_pending_ci", reason: "retry suppressed: CI not green", timestamp: new Date().toISOString() });
    }

    const parsed = _parseState(_serializeState(big));
    assert.strictEqual(parsed.history.length, 200, "history is capped at the most recent 200 entries");
    assert.ok(
      JSON.stringify(parsed).length < 60000,
      "the persisted block stays well inside the body size limit"
    );

    // A state with no history round-trips unchanged.
    const noHistory = { phase: "REVIEW", pr: 12, turn: 1 };
    assert.deepStrictEqual(_parseState(_serializeState(noHistory)), noHistory,
      "a state without history gains nothing");
  });

  await t.test("_replaceOrAppendStatus updates both status section and state block (LF and CRLF)", () => {
    const origBody = "My issue description";
    const s1 = _initState();
    const body1 = _replaceOrAppendStatus(origBody, s1, 42);

    assert.ok(body1.includes("My issue description"));
    assert.ok(body1.includes("### 🔨 Ticket Runner Status"));
    assert.ok(body1.includes("**Phase** | DEV"));
    assert.strictEqual(_parseState(body1).phase, "DEV");

    // Transition state
    s1.phase = "REVIEW";
    s1.pr = 99;
    s1.turn = 1;
    const body2 = _replaceOrAppendStatus(body1, s1, 42);

    assert.ok(body2.includes("My issue description"));
    assert.ok(body2.includes("### 🔍 Ticket Runner Status"));
    assert.ok(body2.includes("**Phase** | REVIEW"));
    assert.ok(body2.includes("**PR** | #99"));
    assert.strictEqual(_parseState(body2).phase, "REVIEW");
    assert.strictEqual(_parseState(body2).pr, 99);

    // Make sure we did not duplicate sections
    const matches = body2.match(/### [^\n]* Ticket Runner Status/g);
    assert.strictEqual(matches.length, 1);

    // CRLF verification
    const crlfBody = body2.replace(/\n/g, "\r\n");
    s1.phase = "FEEDBACK";
    const body3 = _replaceOrAppendStatus(crlfBody, s1, 42);
    assert.strictEqual(_parseState(body3).phase, "FEEDBACK");
    assert.ok(body3.includes("FEEDBACK"));
    assert.ok(!body3.includes("REVIEW"));
  });

  await t.test("_renderStatusSection shows the review_in_progress row", () => {
    const state = _initState();
    state.started = "2026-09-26T08:31:53.910Z";

    const idle = _renderStatusSection(state, 42);
    assert.ok(idle.includes("| **Review in progress** | no |"));

    state.review_in_progress = true;
    const busy = _renderStatusSection(state, 42);
    assert.ok(busy.includes("| **Review in progress** | yes |"));
    assert.ok(!busy.includes("| **Review in progress** | no |"));

    // Existing rows and row order are unchanged.
    const rows = busy.split("\n").filter((l) => l.startsWith("| **"));
    assert.deepStrictEqual(rows, [
      "| **Phase** | DEV |",
      "| **Turn** | 0/" + createHelpers.DEFAULT_MAX_TURNS + " |",
      "| **Retries** | 0/3 |",
      "| **PR** | - |",
      "| **Review in progress** | yes |",
      "| **Started** | 2026-09-26T08:31:53.910Z |"
    ]);

    // A missing field renders as "no" rather than "undefined".
    assert.ok(_renderStatusSection({ phase: "DEV" }, 42)
      .includes("| **Review in progress** | no |"));
  });

  await t.test("_replaceOrAppendStatus carries review_in_progress into the rendered row", () => {
    const state = _initState();
    const body = _replaceOrAppendStatus("Task", state, 42);
    assert.ok(body.includes("| **Review in progress** | no |"));

    state.phase = "REVIEW";
    state.pr = 99;
    state.review_in_progress = true;
    const body2 = _replaceOrAppendStatus(body, state, 42);
    assert.ok(body2.includes("| **Review in progress** | yes |"));
    assert.strictEqual((body2.match(/Review in progress/g) || []).length, 1);
    assert.strictEqual(_parseState(body2).review_in_progress, true);
  });
});

test("orchestrator-helpers utilities", async (t) => {
  const h = createHelpers({
    github: {
      rest: {
        issues: {
          listComments: async () => ({
            data: [
              { body: "First comment" },
              { body: "**Verdict:** approve" }
            ]
          }),
          get: async ({ issue_number }) => ({
            data: { labels: issue_number === 99 ? [{ name: "auto-merge" }] : [] }
          })
        }
      }
    },
    context: { repo: { owner: "test", repo: "test" } },
    core: { info: () => {} }
  });

  await t.test("getAgentReviewVerdict handles markdown bold and capitalization", async () => {
    const verdict = await h.getAgentReviewVerdict(99);
    assert.strictEqual(verdict, "approve");
  });

  await t.test("isBotUser behavior", () => {
    assert.strictEqual(h.isBotUser(null), false, "null user is not a bot");
    assert.strictEqual(h.isBotUser({ login: "user1", type: "User" }), false);
    assert.strictEqual(h.isBotUser({ login: "app[bot]", type: "Bot" }), true);
    assert.strictEqual(h.isBotUser({ login: "opencode-agent[bot]" }), true);
  });

  await t.test("isTrustedAuthor allowlists only the maintainer", () => {
    assert.strictEqual(h.isTrustedAuthor({ login: "LSantha", type: "User" }), true);
    assert.strictEqual(h.isTrustedAuthor({ login: "random", type: "User" }), false);
    assert.strictEqual(h.isTrustedAuthor({ login: "LSantha[bot]", type: "Bot" }), false, "a bot cannot claim trust");
    assert.strictEqual(h.isTrustedAuthor(null), false, "missing user is untrusted (fail-closed)");
    assert.strictEqual(h.isTrustedAuthor({}), false);
  });
});

test("merge safety gate helpers", async (t) => {
  function makeHelpers({ issueLabels = [], prLabels = [], files = [], runs = [], sha = "abc", prs = [], raw = undefined } = {}) {
    const gh = {
      rest: {
        issues: {
          get: async ({ issue_number }) => ({
            data: { labels: issue_number === 99 ? prLabels : issueLabels }
          }),
          listComments: async () => ({ data: [] })
        },
      pulls: {
        get: async () => ({ data: { head: { sha } } }),
        list: async () => ({ data: prs }),
        listFiles: async () => (raw === undefined ? { data: files } : raw)
      },
        checks: {
          listForRef: async () => ({ data: { check_runs: runs } })
        }
      }
    };
    return createHelpers({ github: gh, context: { repo: { owner: "t", repo: "t" } }, core: { info: () => {}, warning: () => {} } });
  }
  const ok = javaCiChecks();

  await t.test("isAutoMergeEligible: explicit, implicit, negative", async () => {
    assert.strictEqual(await makeHelpers({ issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }] }).isAutoMergeEligible(42, 99), true);
    assert.strictEqual(await makeHelpers({ issueLabels: [{ name: "kind/chore" }] }).isAutoMergeEligible(42, 99), true);
    assert.strictEqual(await makeHelpers({ issueLabels: [{ name: "kind/test" }] }).isAutoMergeEligible(42, 99), true);
    assert.strictEqual(await makeHelpers({ issueLabels: [{ name: "kind/bug" }] }).isAutoMergeEligible(42, 99), false);
  });

  await t.test("isDiffSafe: small ok, big/asm/config rejected", async () => {
    const hSmall = makeHelpers({ files: [{ filename: "fs/a.java", additions: 10 }] });
    assert.strictEqual(await hSmall.isDiffSafe(99), true);
    const hBig = makeHelpers({ files: [{ filename: "fs/a.java", additions: 101 }] });
    assert.strictEqual(await hBig.isDiffSafe(99), false);
    const hMany = makeHelpers({ files: [1, 2, 3, 4, 5, 6].map(i => ({ filename: "f" + i + ".java", additions: 1 })) });
    assert.strictEqual(await hMany.isDiffSafe(99), false);
    const hAsm = makeHelpers({ files: [{ filename: "core/src/native/x86/kernel.asm", additions: 1 }] });
    assert.strictEqual(await hAsm.isDiffSafe(99), false);
    const hCfg = makeHelpers({ files: [{ filename: "jnode.properties", additions: 1 }] });
    assert.strictEqual(await hCfg.isDiffSafe(99), false);
    const hEmpty = makeHelpers({ files: [] });
    assert.strictEqual(await hEmpty.isDiffSafe(99), true,
      "no changed files cannot exceed a budget; reporting it as over-budget routed an empty diff to HUMAN_REVIEW on a false cause");
    // An unknown response shape is not an empty diff. `files.data || []` would
    // read a partial/aborted response as "no changed files" and fall through to
    // mergePR, so the gate must fail closed like the >= 100 page-limit guard.
    const hNoData = makeHelpers({ files: null, raw: {} });
    assert.strictEqual(await hNoData.isDiffSafe(99), false, "missing data is unknown, not safe");
    const hNullData = makeHelpers({ files: null, raw: { data: null } });
    assert.strictEqual(await hNullData.isDiffSafe(99), false, "data: null is unknown, not safe");
    const hObjData = makeHelpers({ files: null, raw: { data: {} } });
    assert.strictEqual(await hObjData.isDiffSafe(99), false, "data: {} is unknown, not safe");
    // Live-validated tickets use the larger budget: 500 production lines is over
    // the plain auto-merge cap but fits once a QEMU validation pass is bound to
    // the head.
    const hValidated = makeHelpers({ files: [{ filename: "fs/a.java", additions: 500 }] });
    assert.strictEqual(await hValidated.isDiffSafe(99, false), false);
    assert.strictEqual(await hValidated.isDiffSafe(99, true), true);
    const hValidatedBig = makeHelpers({ files: [{ filename: "fs/a.java", additions: 1001 }] });
    assert.strictEqual(await hValidatedBig.isDiffSafe(99, true), false);
  });

  await t.test("isDiffSafe: allows large test-only diffs but not production diffs", async () => {
    const hTestBig = makeHelpers({ files: [{ filename: "core/src/test/NumberUtilsTest.java", additions: 2001 }] });
    assert.strictEqual(await hTestBig.isDiffSafe(99), false, "test additions over budget rejected");
    const hTestOk = makeHelpers({ files: [{ filename: "core/src/test/NumberUtilsTest.java", additions: 2000 }] });
    assert.strictEqual(await hTestOk.isDiffSafe(99), true, "test additions within budget accepted");
    const hProdBig = makeHelpers({ files: [{ filename: "core/src/core/NumberUtils.java", additions: 101 }] });
    assert.strictEqual(await hProdBig.isDiffSafe(99), false, "production additions over budget rejected");
  });

  await t.test("isDiffSafe: budgets test and production additions independently", async () => {
    // Regression: a 7-line production fix bundled with its own ~140-line
    // regression test was rejected because the test counted against the
    // 100-line production budget. See PRs #717/#721/#722, all blocked on this.
    const hSmallFixWithTest = makeHelpers({ files: [
      { filename: "shell/src/shell/org/jnode/shell/syntax/URLArgument.java", additions: 7 },
      { filename: "shell/src/test/org/jnode/test/shell/syntax/HostArgumentTypesTest.java", additions: 138 },
      { filename: "shell/src/test/org/jnode/test/shell/syntax/AllTests.java", additions: 1 }
    ] });
    assert.strictEqual(await hSmallFixWithTest.isDiffSafe(99), true,
      "small production fix + its own regression test must be allowed");

    // ...but the production side is still capped independently.
    const hBigFixWithTest = makeHelpers({ files: [
      { filename: "shell/src/shell/org/jnode/shell/syntax/URLArgument.java", additions: 101 },
      { filename: "shell/src/test/org/jnode/test/shell/syntax/HostArgumentTypesTest.java", additions: 138 }
    ] });
    assert.strictEqual(await hBigFixWithTest.isDiffSafe(99), false,
      "production additions over 100 still rejected regardless of test volume");
  });

  await t.test("isDiffSafe: file-count budget applies per category", async () => {
    // 7 test files previously tripped the flat 5-file cap before the diff
    // could be classified as test-only (see PR #720).
    const hSevenTests = makeHelpers({ files: [1, 2, 3, 4, 5, 6, 7].map(i => ({
      filename: "shell/src/test/org/jnode/test/shell/syntax/S" + i + "Test.java", additions: 100
    })) });
    assert.strictEqual(await hSevenTests.isDiffSafe(99), true, "7 test files within the test budget");

    const hSixProd = makeHelpers({ files: [1, 2, 3, 4, 5, 6].map(i => ({
      filename: "shell/src/shell/org/jnode/shell/syntax/S" + i + ".java", additions: 1
    })) });
    assert.strictEqual(await hSixProd.isDiffSafe(99), false, "6 production files still rejected");
  });

  await t.test("isCIGreen: success, failure, none", async () => {
    assert.strictEqual(await makeHelpers({ runs: ok }).isCIGreen(99), true);
    assert.strictEqual(await makeHelpers({ runs: ok.concat([{ name: "boot64", status: "completed", conclusion: "failure" }]) }).isCIGreen(99), false);
    assert.strictEqual(await makeHelpers({ runs: [] }).isCIGreen(99), false);
    assert.strictEqual(await makeHelpers({ runs: [{ name: "build", status: "in_progress", conclusion: null }] }).isCIGreen(99), false);
    // A green run from an unrelated workflow on the same SHA must not satisfy the gate.
    assert.strictEqual(await makeHelpers({ runs: [{ name: "some-other-workflow", status: "completed", conclusion: "success" }] }).isCIGreen(99), false, "non-Java-CI success is ignored");
    // A partial pipeline (only `build` finished) is not green: the QEMU boot jobs
    // have not reported yet.
    assert.strictEqual(await makeHelpers({ runs: [{ name: "build", status: "completed", conclusion: "success" }] }).isCIGreen(99), false, "partial pipeline is not green");
  });

  await t.test("touchesForbiddenPath detects a real wall and not much else", async () => {
    // Note on the unknown-response case: touchesForbiddenPath returns false for
    // a malformed response either way - an unreadable file list contains no
    // matching path - so the Array.isArray guard on the response shape makes no
    // observable difference here. It is there so the twin guards in
    // isDiffSafe and touchesForbiddenPath read the same way, not because a test
    // can distinguish it.
    assert.strictEqual(
      await makeHelpers({ raw: { data: [{ filename: "core/src/native/x86/kernel.asm" }] } }).touchesForbiddenPath(99),
      true,
      "a real forbidden path is detected"
    );
    assert.strictEqual(await makeHelpers({ raw: { data: [] } }).touchesForbiddenPath(99), false);
    assert.strictEqual(await makeHelpers({ raw: { data: [{ filename: "fs/a.java" }] } }).touchesForbiddenPath(99), false);
  });

  await t.test("findPRsForSHA matches head SHA", async () => {
    const h = makeHelpers({ prs: [{ number: 7, head: { sha: "abc" } }, { number: 8, head: { sha: "zzz" } }] });
    assert.deepStrictEqual(await h.findPRsForSHA("abc"), [7]);
    assert.deepStrictEqual(await h.findPRsForSHA("none"), []);
  });

  await t.test("getAgentReviewVerdict ignores trigger quoting verdicts", async () => {
    const gh = {
      rest: {
        issues: {
          listComments: async () => ({ data: [{ body: "/oc review\n\nFinal line must be exactly one of:\nVerdict: approve\nVerdict: request-changes" }] })
        }
      }
    };
    const h = createHelpers({ github: gh, context: { repo: { owner: "t", repo: "t" } }, core: { info: () => {}, warning: () => {} } });
    assert.strictEqual(await h.getAgentReviewVerdict(99), null);
  });

  await t.test("getAgentReviewVerdict finds a verdict posted only as a native PR review", async () => {
    // The agent tried a native approval, GitHub blocked it (maintainer-authored
    // PR), and the agent fell back to a COMMENT review. The verdict then lives
    // only in the review stream - issue #807 stalled exactly this way.
    const gh = {
      rest: {
        issues: { listComments: async () => ({ data: [] }) },
        pulls: {
          listReviews: async () => ({
            data: [
              { state: "COMMENTED", body: "Inline note only" },
              { state: "COMMENTED", body: "## Review\n\nAll good.\n\nVerdict: approve\nAssisted-by: opencode/deepseek-v4.1-flash-free" }
            ]
          })
        }
      }
    };
    const h = createHelpers({ github: gh, context: { repo: { owner: "t", repo: "t" } }, core: { info: () => {}, warning: () => {} } });
    assert.strictEqual(await h.getAgentReviewVerdict(99), "approve");
  });

  await t.test("getAgentReviewVerdict honors a request-changes verdict from a review", async () => {
    const gh = {
      rest: {
        issues: { listComments: async () => ({ data: [] }) },
        pulls: {
          listReviews: async () => ({ data: [{ state: "CHANGES_REQUESTED", body: "Needs work.\n\nVerdict: request-changes" }] })
        }
      }
    };
    const h = createHelpers({ github: gh, context: { repo: { owner: "t", repo: "t" } }, core: { info: () => {}, warning: () => {} } });
    assert.strictEqual(await h.getAgentReviewVerdict(99), "request-changes");
  });

  await t.test("getAgentReviewVerdict prefers the issue comment over an older review verdict", async () => {
    const gh = {
      rest: {
        issues: { listComments: async () => ({ data: [{ body: "Verdict: request-changes" }] }) },
        pulls: { listReviews: async () => ({ data: [{ body: "Verdict: approve" }] }) }
      }
    };
    const h = createHelpers({ github: gh, context: { repo: { owner: "t", repo: "t" } }, core: { info: () => {}, warning: () => {} } });
    assert.strictEqual(await h.getAgentReviewVerdict(99), "request-changes");
  });
});

test("ticket-runner.js event handling suite", async (t) => {
  await t.test("Initialization on /run creates state and triggers /oc", async () => {
    const mocks = createMocks("issue_comment", { commentBody: "/run" });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 1);
    assert.strictEqual(mocks.calls.updateIssue[0], 42);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.strictEqual(mocks.calls.createComment[0].issue_number, 42);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc Please proceed"));

    const updatedBody = mocks.getIssueBody();
    const state = _parseState(updatedBody);
    assert.strictEqual(state.phase, "DEV");
    assert.strictEqual(state.max_turns, createHelpers.DEFAULT_MAX_TURNS);
  });

  await t.test("Respects custom max-turns with /run --turns 5", async () => {
    const mocks = createMocks("issue_comment", { commentBody: "/run --turns 5" });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.max_turns, 5);
  });

  await t.test("/run defers when an agent run is already in flight", async () => {
    // The double-start race: two wakeups in the same second both started DEV
    // on #824, each posting /oc Please proceed 1s apart.
    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      activeRuns: {
        "opencode.yml": [{ status: "in_progress", display_title: "Issue #42 - Fix bug" }]
      }
    });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no DEV state written while a run is live");
    assert.strictEqual(mocks.calls.createComment.length, 0, "no second agent started");
    assert.ok(mocks.calls.listWorkflowRuns.includes("opencode.yml"), "the runs API is consulted");
  });

  await t.test("/run still starts DEV when the only runs for the issue are completed", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      activeRuns: {
        "opencode.yml": [{ status: "completed", display_title: "Issue #42 - Fix bug" }]
      }
    });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc Please proceed"));
  });

  await t.test("Auto-start on a kind label defers when a Triage run is in flight", async () => {
    // The other half of #824: ticket-runner's labeled-but-untriaged request and
    // auto-triage's opened-event request raced, both checking the comment
    // stream before either post existed.
    const mocks = createMocks("issues", {
      labelName: "kind/bug",
      activeRuns: {
        "triage.yml": [{ status: "queued", display_title: "Triage #42 - fs: unguarded fidLength" }]
      }
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.createComment.length, 0, "no duplicate /oc triage request");
  });

  await t.test("A runs API failure fails closed and defers", async () => {
    const mocks = createMocks("issue_comment", { commentBody: "/run" });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    mocks.github.rest.actions.listWorkflowRuns = async () => { throw new Error("runs API down"); };
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "an outage must not start a second agent");
    assert.strictEqual(mocks.calls.createComment.length, 0);
    assert.ok(mocks.logs.warn.some(w => /could not read workflow runs/.test(w)));
  });

  await t.test("/run on an untriaged ticket requests triage instead of starting DEV", async () => {
    const mocks = createMocks("issue_comment", { commentBody: "/run" });
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no DEV state until triage is clear");
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc triage"), "requests triage first");
  });

  await t.test("Ignores comments that start with /running or /runaway", async () => {
    const mocks = createMocks("issue_comment", { commentBody: "/running tests now" });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("Ignores /run from non-collaborator", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      authorAssociation: "NONE"
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("Rejects /run on PR with explanatory comment", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      isPR: true
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("/run` is designed for issues only"));
  });

  await t.test("Refuses /run if issue is the orchestrator master issue", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: "<!-- ORCHESTRATOR_STATE:\n{}\n-->"
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("orchestrator master issue"));
  });

  await t.test("Refuses /run if issue is a child in an active orchestrator queue", async () => {
    const masterIssue = {
      number: 100,
      labels: [{ name: "kind/orchestrator" }],
      body: "<!-- ORCHESTRATOR_STATE:\n{\"status\":\"IN_PROGRESS\",\"current_task\":42,\"queue\":[43]}\n-->"
    };

    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueNumber: 42,
      orchestratorMasters: [masterIssue]
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("managed by the batch orchestrator (master issue #100)"));
  });

  await t.test("Re-triggering when in HUMAN_REVIEW informs user instead of /oc", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: initialBody
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("waiting for human approval on PR #99"));
    assert.ok(
      mocks.calls.createComment[0].body.includes("/oc approve"),
      "the human is told about the command that works on their own PR, not only the disabled UI button"
    );
  });

  await t.test("/run on a REVIEW ticket with red CI does not re-request review", async () => {
    // /run is the manual escape hatch, but it is not an override of the CI
    // gate: prompting here posts the one review the human-approval re-check
    // later refuses to act on, and a stale timing then double-prompts on the
    // next green Java CI wakeup.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 1,
      review_in_progress: false,
      review_pending_ci: true,
      started: new Date().toISOString(),
      history: [{ event: "review_pending_ci" }]
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCheckRuns(javaCiChecks("failure"));

    await runTicketRunner(mocks);

    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc review")).length, 0,
      "must not post /oc review while CI is red"
    );
    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.review_pending_ci, true, "still parked for the wakeup");
    assert.strictEqual(state.review_in_progress, false, "no phantom review in flight");
    assert.ok(
      mocks.calls.createComment.some(c => c.body.includes("waiting for Java CI")),
      "tells the runner why the review was not re-requested"
    );
    assert.ok(state.history.some(h => h.event === "review_deferred_ci"));
  });

  await t.test("/run on a REVIEW ticket arms a review once CI is green", async () => {
    // The same escape hatch must still work when CI is green: it re-triggers
    // review and arms review_in_progress so the wakeup cannot double-prompt.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      review_in_progress: false,
      review_pending_ci: true,
      started: new Date().toISOString(),
      history: [{ event: "review_pending_ci" }]
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCheckRuns(javaCiChecks("success"));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "the review prompt is posted on green CI"
    );
    assert.strictEqual(state.review_in_progress, true, "armed so the wakeup will not double-prompt");
    assert.strictEqual(state.review_pending_ci, false, "no longer parked");
  });

  await t.test("/run --reset restarts even if in progress", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "FEEDBACK",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 1,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/run --reset",
      issueBody: initialBody
    });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.strictEqual(state.turn, 0);
    assert.strictEqual(state.pr, null);
  });

  await t.test("Workflow run advances DEV -> REVIEW when agent/done and PR exists", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      issueLabels: [{ name: "agent/done" }, { name: "kind/bug" }]
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.strictEqual(state.review_in_progress, true);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.strictEqual(mocks.calls.createComment[0].issue_number, 99);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc review"));
  });

  await t.test("Workflow run advances DEV -> REVIEW from a PR comment when the pulls API is delayed", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      issueLabels: [{ name: "kind/chore" }],
      prHeadRef: "unrelated-branch",
      prBody: "unrelated"
    });
    mocks.setIssueComments([{ body: "Created PR #99" }]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.strictEqual(mocks.calls.createComment[0].issue_number, 99);
  });

  await t.test("Workflow run does not short-circuit a DEV run with an existing PR and needs-info", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }, { name: "agent/needs-info" }]
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
  });

  await t.test("Workflow run retries on DEV failure", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runConclusion: "failure",
      prHeadRef: "unrelated-branch",
      prBody: "unrelated"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.strictEqual(state.retries, 1);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.strictEqual(mocks.calls.createComment[0].issue_number, 42);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc Please proceed"));
  });

  await t.test("Auto-start defers when a sibling wakeup already posted the DEV trigger", async () => {
    // The #834 shape: a labeled event and a Triage completion woke the runner
    // within 2s and both posted "/oc Please proceed", starting two agents. The
    // jittered settle makes the sibling's comment visible to the later runner.
    const prevRun = process.env.GITHUB_RUN_ID;
    const prevSettle = process.env.AUTO_START_SETTLE_MS;
    process.env.GITHUB_RUN_ID = "4242";
    process.env.AUTO_START_SETTLE_MS = "0";
    try {
      const mocks = createMocks("issues", { labelName: "kind/bug" });
      mocks.setIssueComments([
        { body: "## Triage\nBlast radius: low; actionable." },
        { body: "/oc Please proceed with this task." }
      ]);
      await runTicketRunner(mocks);

      assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no state written when deferring");
      assert.strictEqual(mocks.calls.createComment.length, 0, "no second DEV trigger posted");
      assert.ok(mocks.logs.info.some(m => /sibling wakeup already posted/.test(m)));
    } finally {
      if (prevRun === undefined) delete process.env.GITHUB_RUN_ID; else process.env.GITHUB_RUN_ID = prevRun;
      if (prevSettle === undefined) delete process.env.AUTO_START_SETTLE_MS; else process.env.AUTO_START_SETTLE_MS = prevSettle;
    }
  });

  await t.test("Auto-start proceeds after the settle when no sibling posted", async () => {
    const prevRun = process.env.GITHUB_RUN_ID;
    const prevSettle = process.env.AUTO_START_SETTLE_MS;
    process.env.GITHUB_RUN_ID = "4242";
    process.env.AUTO_START_SETTLE_MS = "0";
    try {
      const mocks = createMocks("issues", { labelName: "kind/bug" });
      mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);
      await runTicketRunner(mocks);

      assert.strictEqual(mocks.calls.createComment.length, 1);
      assert.ok(mocks.calls.createComment[0].body.includes("/oc Please proceed"));
      const state = _parseState(mocks.getIssueBody());
      assert.strictEqual(state.phase, "DEV");
    } finally {
      if (prevRun === undefined) delete process.env.GITHUB_RUN_ID; else process.env.GITHUB_RUN_ID = prevRun;
      if (prevSettle === undefined) delete process.env.AUTO_START_SETTLE_MS; else process.env.AUTO_START_SETTLE_MS = prevSettle;
    }
  });

  await t.test("Workflow run parks DEV without a retry when the run was cancelled", async () => {
    // Cancelling a duplicate agent is not a failed turn: on #824 the cancel
    // made the runner post a replacement trigger and start a third agent.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runConclusion: "cancelled",
      prHeadRef: "unrelated-branch",
      prBody: "unrelated"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV", "stays parked in DEV");
    assert.strictEqual(state.retries, 0, "a cancel costs no retry");
    assert.strictEqual(mocks.calls.createComment.length, 0, "no replacement agent started");
  });

  await t.test("A cancelled DEV run still advances to REVIEW when a PR exists", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runConclusion: "cancelled",
      prBody: "Closes #42"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW", "delivered work is judged, not discarded");
    assert.strictEqual(state.pr, 99);
  });

  await t.test("DEV fails permanently after 3 retries", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 2,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runConclusion: "failure",
      prHeadRef: "unrelated-branch",
      prBody: "unrelated"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FAILED");
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/failed")));
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("failed after 3 retries")));
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("phase DEV failed")));
  });

  await t.test("Short-circuit label completes the ticket", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      issueLabels: [{ name: "agent/skip" }],
      prHeadRef: "unrelated-branch",
      prBody: "unrelated"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
  });

  await t.test("REVIEW phase approve -> HUMAN_REVIEW when no auto-merge", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCommentsOnPR([{ body: "LGTM! Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Awaiting human approval")));
  });

  await t.test("REVIEW phase approve -> MERGE when auto-merge label present", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/done")));
  });

  await t.test("REVIEW approve with live-validation label -> VALIDATION and validation prompt", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(state.validation_in_progress, true);
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.indexOf("/oc validate") === 0),
      "the validation prompt is posted on the PR");
    assert.strictEqual(mocks.calls.mergePR.length, 0, "nothing is merged before validation");
  });

  await t.test("VALIDATION pass -> auto-merge even for a non-auto-merge kind", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([
      { body: "Verdict: approve" },
      { body: "## Live Validation\n\nQEMU boot ok, command works.\n\nValidation: pass" }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.strictEqual(state.validation_passed, true);
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
  });

  await t.test("VALIDATION fail -> FEEDBACK with a fix prompt", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([
      { body: "Verdict: approve" },
      { body: "## Live Validation\n\nThe command still hangs.\n\nValidation: fail" }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FEEDBACK");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 &&
      c.body.includes("/oc fix Address the live validation failure")),
      "the coder gets a fix prompt");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("VALIDATION inconclusive -> HUMAN_REVIEW", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([
      { body: "Verdict: approve" },
      { body: "## Live Validation\n\nNo KVM; QEMU did not finish.\n\nValidation: inconclusive" }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 &&
      c.body.includes("Live validation was inconclusive")));
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("a validation pass is bound to the PR head: a different head re-enters VALIDATION", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_passed: true,
      validation_passed_sha: "deadbeefdeadbeef",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(state.validation_passed, false);
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.indexOf("/oc validate") === 0));
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("review request-changes clears a passed validation", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_passed: true,
      validation_passed_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([
      { body: "Verdict: approve" },
      { body: "Verdict: request-changes" }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FEEDBACK");
    assert.strictEqual(state.validation_passed, false);
    assert.strictEqual(state.validation_passed_sha, null);
  });

  await t.test("VALIDATION pass with red CI parks in REVIEW, not stranded in VALIDATION", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([
      { body: "Verdict: approve" },
      { body: "Validation: pass" }
    ]);
    mocks.setCheckRuns(javaCiChecks("failure"));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.review_pending_ci, true);
    assert.strictEqual(state.validation_passed, true);
    assert.deepStrictEqual(mocks.calls.mergePR, []);
  });

  await t.test("VALIDATION pass for a stale head re-requests validation", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "oldsha",
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }, { body: "Validation: pass" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(state.validation_passed, false);
    assert.strictEqual(state.validation_requested_sha, "abc123");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.indexOf("/oc validate") === 0),
      "a fresh validation prompt is posted for the new head");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("an unrelated completion during VALIDATION is ignored", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_comment_id: 111,
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "(comment 222) Issue #99 — PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("a failed validation run re-requests validation and counts a retry", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      runConclusion: "failure",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(state.retries, 1);
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.indexOf("/oc validate") === 0));
  });

  await t.test("a correlated validation completion with no verdict goes to HUMAN_REVIEW", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      validation_comment_id: 111,
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "(comment 111) Issue #99 — PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.strictEqual(state.validation_in_progress, false);
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("a correlated validation completion with a pass merges", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      validation_comment_id: 111,
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "(comment 111) Issue #99 — PR",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }, { body: "Validation: pass" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
  });

  await t.test("a cancelled validation run is not charged a retry", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "VALIDATION",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      validation_in_progress: true,
      validation_passed: false,
      validation_requested_sha: "abc123",
      started: new Date().toISOString(),
      history: []
    }, 42);
    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      runConclusion: "cancelled",
      issueLabels: [{ name: "kind/bug" }, { name: "live-validation" }]
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "VALIDATION");
    assert.strictEqual(state.retries, 0);
    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.indexOf("/oc validate") === 0),
      "no retry prompt is posted for a cancelled run");
  });

  await t.test("REVIEW phase request-changes -> FEEDBACK", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR"
    });
    mocks.setCommentsOnPR([{ body: "Needs fixes.\nVerdict: request-changes" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FEEDBACK");
    assert.strictEqual(state.turn, 1);
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc fix Address review feedback.")));
  });

  await t.test("REVIEW phase request-changes exceeding max_turns -> FAILED", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 3,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR"
    });
    mocks.setCommentsOnPR([{ body: "Still buggy.\nVerdict: request-changes" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FAILED");
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/failed")));
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("exceeded max turns")));
  });

  await t.test("FEEDBACK completion advances back to REVIEW", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "FEEDBACK",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR"
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")));
  });

  await t.test("a review parked pending CI is not re-prompted by a verdict-less completion", async () => {
    // review_pending_ci means no prompt was ever posted, so "no verdict found"
    // must not retry into a /oc review on a red-CI PR. Mutating the skip to
    // always-retry leaves this green unless the state is asserted.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 1,
      review_in_progress: true,
      review_pending_ci: true,
      started: new Date().toISOString(),
      history: [{ event: "review_pending_ci" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "opencode review",
      runConclusion: "success",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCommentsOnPR([]); // the reviewer was never asked, so there is no verdict
    mocks.setCheckRuns(javaCiChecks("failure"));

    await runTicketRunner(mocks);

    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc review")).length, 0,
      "must not post /oc review while parked pending CI"
    );
    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.retries, 1, "no retry was consumed");
    assert.strictEqual(state.phase, "REVIEW", "still parked");
    assert.strictEqual(state.review_pending_ci, true, "still waiting for CI");
  });

  await t.test("Human PR review approval merges PR and closes issue", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      reviewState: "approved"
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/done")));
  });

  await t.test("Human PR review approval defers the merge while CI is red", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      reviewState: "approved"
    });
    // CI went red after the merge gate last ran. A human approval is an
    // instruction to merge, not an override of the safety gate.
    mocks.setCheckRuns(["build", "test", "boot32", "boot64"].map(name => ({
      name: name, status: "completed", conclusion: name === "boot64" ? "failure" : "success"
    })));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [], "No merge while CI is red");
    assert.strictEqual(state.phase, "REVIEW", "Back to REVIEW so the Java CI wakeup can finish it");
    assert.strictEqual(state.review_pending_ci, true, "Parked pending CI");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Java CI is not green")),
      "The comment names CI as the reason"
    );
  });

  await t.test("Human PR review changes_requested moves to FEEDBACK", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      reviewState: "changes_requested"
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "FEEDBACK");
    assert.strictEqual(state.turn, 2);
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc fix Address human review feedback.")));
  });

  await t.test("/oc approve is refused when the PR branch is behind master (#872)", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: initialBody
    });
    // A branch that does not contain master's tip: the squash would revert it.
    mocks.github.rest.repos.getBranch = async () => ({ data: { commit: { sha: "tipsha" } } });
    mocks.github.rest.repos.compare = async () => ({
      data: {
        merge_base_commit: { sha: "oldsha" },
        commits: [{ sha: "cafebabecafebabecafebabecafebabecafebabe", commit: { message: "Add JNodeOceanTheme" } }]
      }
    });

    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.mergePR.length, 0, "a stale branch must not be merged");
    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 &&
      (c.body || "").includes("Add JNodeOceanTheme") && (c.body || "").includes("Merge master into the branch")),
      "the refusal names the commits that would be reverted and the remedy");
    assert.ok(mocks.getIssueBody().includes('"phase": "REVIEW"'),
      "the ticket falls back to REVIEW so a later approval can retry");
    assert.ok(mocks.getIssueBody().includes("merge_refused_base_stale"),
      "the refusal is recorded in the ticket history");
  });

  await t.test("/oc approve --force still refuses a stale base (#872)", async () => {
    // --force exists for a red-CI PR, where the risk is local to the PR. A
    // stale base is a master-side data loss, so the ticket's acceptance
    // criteria ("cannot be merged by either runner") win: the escape hatch is
    // the GitHub UI merge button, a human's explicit act.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve --force",
      commentOnPR: true,
      issueBody: initialBody
    });
    mocks.github.rest.repos.getBranch = async () => ({ data: { commit: { sha: "tipsha" } } });
    mocks.github.rest.repos.compare = async () => ({
      data: { merge_base_commit: { sha: "oldsha" }, commits: [] }
    });

    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.mergePR.length, 0,
      "--force must not merge a branch that would revert master commits");
    assert.ok(mocks.getIssueBody().includes('"phase": "REVIEW"'),
      "the ticket falls back to REVIEW");
  });

  await t.test("/oc approve on a HUMAN_REVIEW PR merges and closes the issue", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: initialBody
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE", "the ticket is finished");
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "the PR is merged");
    assert.ok(mocks.calls.addLabels.some(l => l.issue_number === 42 && l.labels.includes("agent/done")));
  });

  await t.test("/oc approve defers the merge while CI is red", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: initialBody
    });
    mocks.setCheckRuns(["build", "test", "boot32", "boot64"].map(name => ({
      name: name, status: "completed", conclusion: name === "boot64" ? "failure" : "success"
    })));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [], "no merge on red CI");
    assert.strictEqual(state.phase, "REVIEW", "parked back in REVIEW for the CI wakeup");
    assert.strictEqual(state.review_pending_ci, true);
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Java CI is not green")),
      "the comment names CI as the reason"
    );
  });

  await t.test("/oc approve --force merges even when CI is red", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve --force",
      commentOnPR: true,
      issueBody: initialBody
    });
    mocks.setCheckRuns([{ name: "build", status: "completed", conclusion: "failure" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "force bypasses the CI re-check");
    assert.ok(
      state.history.some(h => h.event === "human_approved_forced"),
      "the forced approval is recorded distinctly for audit"
    );
  });

  await t.test("/oc approve from a non-collaborator is ignored", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      authorAssociation: "NONE",
      issueBody: initialBody
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [], "no merge from a non-collaborator");
    assert.strictEqual(state.phase, "HUMAN_REVIEW", "state untouched");
  });

  await t.test("/oc approve on a ticket that is not in HUMAN_REVIEW does not merge", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: initialBody
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [], "an approval cannot short-circuit an in-flight review");
    assert.strictEqual(state.phase, "REVIEW");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("only applies while a ticket is in HUMAN_REVIEW")),
      "the refusal names the phase requirement"
    );
  });

  await t.test("/oc approve on an issue (not a PR) is refused", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      issueNumber: 42
    });

    await runTicketRunner(mocks);

    assert.deepStrictEqual(mocks.calls.mergePR, [], "nothing to merge from an issue");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 42 && c.body.includes("is for pull requests")),
      "the refusal points the human at the PR"
    );
  });

  await t.test("/oc approve carrying an agent session link is ignored", async () => {
    // The agent posts with GH_PAT, so its comments clear the collaborator gate
    // (OWNER). The session link is the term that tells them apart; opencode.yml
    // uses the same one. Without this an agent could quote the command this repo
    // documents and merge its own HUMAN_REVIEW ticket.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve\n\n[opencode session](https://opencode.ai/s/abc123)",
      commentOnPR: true,
      issueBody: initialBody
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [], "no merge from an agent-authored comment");
    assert.strictEqual(state.phase, "HUMAN_REVIEW", "state untouched");
  });

  await t.test("an agent-authored /run carrying a session link starts nothing", async () => {
    const mocks = createMocks("issue_comment", {
      commentBody: "/run\n\n[opencode session](https://opencode.ai/s/abc123)"
    });

    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0, "no run started from an agent comment");
  });

  await t.test("/oc  approve with a double space is not dispatched, so it does nothing", async () => {
    // The workflow trigger is startsWith('/oc approve'); the handler must agree,
    // so a body neither one matches is handled by neither. It is an early
    // return, not a refusal: no merge and no comment at all.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc  approve",
      commentOnPR: true,
      issueBody: initialBody
    });

    await runTicketRunner(mocks);

    assert.deepStrictEqual(mocks.calls.mergePR, [], "no merge");
    assert.strictEqual(mocks.calls.createComment.length, 0, "no comment: the handler never recognised the command");
  });

  await t.test("/oc approve with no ticket referencing the PR is refused with the reason", async () => {
    // The PR must not link to the issue at all (no opencode/issueN- head ref,
    // no Closes #N): a linked PR whose state block was wiped is recovered
    // instead of refused, per the tests below.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "A body with no runner state at all",
      prHeadRef: "some-unrelated-branch",
      prBody: "unrelated work"
    });
    mocks.setPRList([]);

    await runTicketRunner(mocks);

    assert.deepStrictEqual(mocks.calls.mergePR, [], "nothing merges when no ticket references the PR");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("No ticket-runner ticket references PR #99")),
      "the refusal states the real reason"
    );
  });

  await t.test("/oc approve recovers a wiped state block at HUMAN_REVIEW and merges (#856)", async () => {
    // The #850/#852 shape: the issue body was rewritten without the
    // TICKET_RUNNER_STATE block while the PR was in HUMAN_REVIEW. The PR
    // comments still carry the "Awaiting human approval" the runner posted
    // on that transition, so the block is rebuilt at HUMAN_REVIEW and the
    // approval merges instead of being refused.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCommentsOnPR([{ body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR." }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "DONE", "the ticket is finished");
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "the PR is merged");
    assert.ok(
      state.history.some(h => h.event === "state_recovered"),
      "history records the recovery"
    );
    assert.ok(
      mocks.logs.warn.some(w => /TICKET_RUNNER_STATE block was missing/.test(w)),
      "the lost marker is named in the log"
    );
  });

  await t.test("/oc approve on a wiped block without HUMAN_REVIEW evidence rebuilds at REVIEW and does not merge (#856)", async () => {
    // Same wipe, but nothing shows the ticket reached HUMAN_REVIEW, so the
    // approval must not short-circuit a review that may never have run: the
    // block is rebuilt at REVIEW, the review is re-requested, and the reply
    // names the lost state as the cause.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.deepStrictEqual(mocks.calls.mergePR, [], "an approval cannot merge before the re-review");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "the review is re-requested on the existing PR"
    );
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Ticket runner state was lost")),
      "the refusal names the lost state as the cause"
    );
  });

  await t.test("human PR review approval recovers a wiped state block at HUMAN_REVIEW and merges (#856)", async () => {
    const mocks = createMocks("pull_request_review", {
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }],
      reviewState: "approved"
    });
    mocks.setCommentsOnPR([{ body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR." }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
    assert.ok(state.history.some(h => h.event === "state_recovered"));
  });

  await t.test("/oc approve with stale HUMAN_REVIEW evidence rebuilds at REVIEW and does not merge", async () => {
    // A stale "Awaiting human approval" must not resurrect HUMAN_REVIEW when
    // a newer "/oc fix Address human review feedback." request shows the
    // ticket left HUMAN_REVIEW for FEEDBACK after a changes_requested.
    // Rebuilding at HUMAN_REVIEW here would merge unreviewed work.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCommentsOnPR([
      { body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR." },
      { body: "/oc fix Address human review feedback." }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "REVIEW", "stale approval evidence rebuilds at REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.deepStrictEqual(mocks.calls.mergePR, [], "stale evidence must not merge");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "the review is re-requested on the existing PR"
    );
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Ticket runner state was lost")),
      "the refusal names the lost state as the cause"
    );
  });

  await t.test("/oc approve with fresh HUMAN_REVIEW evidence after older feedback still merges", async () => {
    // The mirror of the stale case: an older feedback request does not block
    // a newer routing comment. A ticket that went FEEDBACK, re-reviewed, and
    // reached HUMAN_REVIEW again has approval evidence newer than the last
    // feedback request, so the stranded approval must merge.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCommentsOnPR([
      { body: "/oc fix Address review feedback." },
      { body: "Agent review passed but the diff exceeds the auto-merge safety budget (isDiffSafe). Routing to HUMAN_REVIEW - approve via the GitHub PR Review UI or `/oc approve` on the PR to merge." }
    ]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
    assert.ok(state.history.some(h => h.event === "state_recovered"));
  });

  await t.test("/oc approve recovering at REVIEW on red CI parks instead of claiming re-request", async () => {
    // When the REVIEW rebuild parks for CI, nothing is re-requested yet: the
    // Java CI wakeup posts the review prompt on green. The lost-state reply
    // must say so instead of telling the maintainer an agent is running.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCheckRuns(javaCiChecks("failure"));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.review_pending_ci, true, "parked for the CI wakeup");
    assert.deepStrictEqual(mocks.calls.mergePR, [], "no merge on red CI");
    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc review")).length, 0,
      "no review prompt while CI is red"
    );
    const lost = mocks.calls.createComment.filter(c => c.body.includes("Ticket runner state was lost"));
    assert.strictEqual(lost.length, 1, "the lost-state reply was posted");
    assert.ok(lost[0].body.includes("parked waiting for Java CI"), "the reply names the parked case");
    assert.ok(!lost[0].body.includes("is being re-requested"), "the reply does not claim a review is running");
  });

  await t.test("/oc approve with a failing state persist does not throw and does not merge", async () => {
    // A transient issues.update failure during recovery must degrade to the
    // refusal reply instead of throwing out of the handler with no reply.
    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: "Corrected issue body (state block wiped by the rewrite)",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCommentsOnPR([{ body: "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR." }]);
    mocks.github.rest.issues.update = async () => { throw new Error("API down"); };

    await runTicketRunner(mocks);

    assert.deepStrictEqual(mocks.calls.mergePR, [], "nothing merges when the persist fails");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("No ticket-runner ticket references PR #99")),
      "the refusal reply is posted instead of throwing"
    );
  });

  await t.test("REVIEW retry does not prompt on red CI", async () => {
    // A review workflow completed with no verdict, which routes to retryOrFail.
    // With CI red the retry must not re-post /oc review -- that is the race the
    // CI gate exists to prevent. It parks for the Java CI wakeup instead.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 1,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "opencode review",
      runConclusion: "success"
    });
    // No verdict comment on the PR, and CI is red.
    mocks.setCommentsOnPR([]);
    mocks.setCheckRuns([{ name: "test", status: "completed", conclusion: "failure" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc review")).length, 0,
      "must not re-prompt for review while CI is red"
    );
    assert.strictEqual(state.review_pending_ci, true, "parks for the Java CI wakeup");
  });

  await t.test("REVIEW retry on green CI posts the prompt and clears the parked flag", async () => {
    // The retry path is the mirror of the red-CI case: once CI is green the
    // prompt goes out AND the parked flag clears. Leaving review_pending_ci true
    // after a prompt makes handleReviewCompletion treat a live review request as
    // a parked ticket and skip it, inverting the invariant.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 1,
      review_in_progress: false,
      review_pending_ci: true,
      started: new Date().toISOString(),
      history: [{ event: "review_pending_ci" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "opencode review",
      runConclusion: "success"
    });
    mocks.setCommentsOnPR([]);
    mocks.setCheckRuns(javaCiChecks("success"));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "the review prompt goes out once CI is green"
    );
    assert.strictEqual(state.review_in_progress, true, "armed so the wakeup will not double-prompt");
    assert.strictEqual(state.review_pending_ci, false, "no longer parked: a prompt exists");
  });

  await t.test("a parked ticket on red CI never consumes a retry, even on failed runs", async () => {
    // The red-CI defer sits above the retry increment now. Before the hoist, a
    // failed completion reached retryOrFail via phaseFailed, incremented, and
    // three strays reached agent/failed on a perfectly healthy parked ticket.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      review_in_progress: false,
      review_pending_ci: true,
      started: new Date().toISOString(),
      history: [{ event: "review_pending_ci" }]
    }, 42);

    var body = initialBody;
    var state;
    for (var i = 0; i < 4; i++) {
      const mocks = createMocks("workflow_run", {
        issueBody: body,
        runName: "opencode review",
        runConclusion: "failure"
      });
      mocks.setCommentsOnPR([]);
      mocks.setCheckRuns(javaCiChecks("failure"));

      await runTicketRunner(mocks);

      // Chain the resulting body into the next run, exactly as a sequence of
      // stray completions would arrive.
      body = mocks.getIssueBody();
      state = _parseState(body);
      assert.strictEqual(mocks.calls.mergePR.length, 0, "nothing merges on red CI");
    }

    assert.strictEqual(state.retries, 0, "four failed completions consumed no retry");
    assert.strictEqual(state.phase, "REVIEW", "still parked, not FAILED");
    assert.ok(!state.history.some(h => h.event === "max_retries"), "never reached max retries");
  });

  await t.test("Bot PR review is ignored", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      reviewUser: { login: "opencode-agent[bot]", type: "Bot" },
      reviewState: "approved"
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("Non-collaborator PR review is ignored", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      reviewUser: { login: "random-user", type: "User" },
      reviewAssociation: "NONE",
      reviewState: "approved"
    });

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
  });

  await t.test("issues:labeled actionable kind + clear triage auto-starts DEV", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }]
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Repro:** 1. boot 2. mkdir\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc Please proceed"));
  });

  await t.test("issues:labeled untrusted author does not auto-start DEV", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }],
      issueUser: { login: "attacker", type: "User" }
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Repro:** 1. boot 2. mkdir\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no run state for an untrusted author");
    assert.strictEqual(mocks.calls.createComment.length, 0, "nothing is triggered for an untrusted author");
  });

  await t.test("issues:labeled untrusted author auto-starts after a maintainer kickoff", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }],
      issueUser: { login: "reporter", type: "User" }
    });
    mocks.setIssueComments([
      { body: "/oc triage issue #42\n\nTriage run ONLY. Load the jnode-triage-issue skill and obey it." },
      { body: "## Triage\n\n- [x] **Repro:** 1. boot\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  await t.test("issues:labeled without triage requests triage first", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null);
    assert.strictEqual(mocks.calls.createComment.length, 1);
    assert.ok(mocks.calls.createComment[0].body.includes("/oc triage"));
  });

  await t.test("issues:labeled skips vague triage waiter", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/needs-info" }]
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [ ] **Repro:** needs more info from reporter" }
    ]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null);
    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("issues:labeled does not duplicate a triage request", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setIssueComments([
      { body: "/oc triage issue #42\n\nTriage run ONLY. Output is exactly one ## Triage comment plus kind/area label edits." }
    ]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null);
    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("clear triage with incidental 'out of scope' prose still auto-starts DEV", async () => {
    const mocks = createMocks("workflow_run", {
      runName: "Triage #42 - Stale test classes",
      runDisplayTitle: "Triage #42 - Stale test classes",
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Repro:** build-tests.xml\n- [x] **Suggested next:** fix\n\nKnown-failing testExecuteJavaRunsPackagePrivateMain stays out of scope and is not a regression signal" }
    ]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "refusal heuristics must not treat 'out of scope' prose as a refusal");
    assert.strictEqual(state.phase, "DEV");
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  await t.test("triage with a Refusal heading does not auto-start DEV", async () => {
    const mocks = createMocks("workflow_run", {
      runName: "Triage #42 - Stale test classes",
      runDisplayTitle: "Triage #42 - Stale test classes",
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Suggested next:** fix\n\n## Refusal\n\nASM touch required; see resolver pre-flight." }
    ]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null);
    assert.ok(!mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  await t.test("issues:labeled ignores non-actionable kind", async () => {
    const mocks = createMocks("issues", { labelName: "kind/question" });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.updateIssue.length, 0);
    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("workflow_run with no state + clear triage auto-starts DEV", async () => {
    const mocks = createMocks("workflow_run", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setPRList([]);
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Repro:** 1. boot\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  await t.test("Triage workflow completion auto-starts DEV after the report lands", async () => {
    const mocks = createMocks("workflow_run", {
      runName: "Triage #42 - Bug description",
      runDisplayTitle: "Triage #42 - Bug description",
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV");
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  // #1016 (ticket queue): serial ticket execution for the direct ticket-runner
  // path, cap 1. Triaging stays parallel; only auto-started DEV runs are
  // gated. A ticket that cleared triage while another execution is in flight
  // waits with agent/queued and starts when an opencode completion drains it.
  function queuedIssue(number, createdAt) {
    return {
      number: number,
      body: "Queued ticket body",
      labels: [{ name: "kind/bug" }],
      state: "open",
      created_at: createdAt || "2026-12-28T10:00:00Z",
      user: { login: "LSantha", type: "User" }
    };
  }

  function wireQueuedIssues(mocks, list) {
    const byNumber = {};
    list.forEach((q) => { byNumber[q.number] = q; });
    const orig = {
      get: mocks.github.rest.issues.get,
      listForRepo: mocks.github.rest.issues.listForRepo,
      listComments: mocks.github.rest.issues.listComments
    };
    mocks.github.rest.issues.get = async (args) => {
      if (byNumber[args.issue_number]) return { data: byNumber[args.issue_number] };
      return orig.get(args);
    };
    mocks.github.rest.issues.listForRepo = async (params) => {
      if (params && params.labels === "agent/queued") return { data: list };
      return orig.listForRepo(params);
    };
    mocks.github.rest.issues.listComments = async (args) => {
      if (byNumber[args.issue_number]) {
        return { data: [{ body: "## Triage\n\n- [x] **Suggested next:** fix" }] };
      }
      return orig.listComments(args);
    };
  }

  function wireQueuedIssue(mocks, queued) {
    wireQueuedIssues(mocks, [queued]);
  }

  await t.test("auto-start queues a triage-clear ticket when another execution is in flight (cap 1)", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }],
      activeRuns: {
        "opencode.yml": [{ status: "in_progress", display_title: "Issue #99 - Another ticket" }]
      }
    });
    mocks.setIssueComments([
      { body: "## Triage\n\n- [x] **Repro:** 1. boot\n- [x] **Suggested next:** fix" }
    ]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no runner state while queued");
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/queued")), "the ticket is queued");
    assert.ok(!mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")), "no DEV trigger yet");
  });

  await t.test("a ticket whose triage needs more info is never queued", async () => {
    const mocks = createMocks("issues", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }],
      activeRuns: {
        "opencode.yml": [{ status: "in_progress", display_title: "Issue #99 - Another ticket" }]
      }
    });
    mocks.setIssueComments([
      { body: "## Triage\n\nneeds more info from reporter" }
    ]);
    await runTicketRunner(mocks);

    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/queued")), "needs-info ticket is not queued");
    assert.ok(!mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")), "no DEV trigger");
  });

  await t.test("an opencode completion drains the oldest queued ticket", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [queued]
    });
    wireQueuedIssue(mocks, queued);
    await runTicketRunner(mocks);

    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 43 && c.body.includes("/oc Please proceed")),
      "the queued ticket started");
    assert.ok(mocks.calls.removeLabel.some(r => r.issue_number === 43 && r.name === "agent/queued"),
      "the queue label is removed on start");
  });

  await t.test("queue drain is skipped while the cap is full", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [queued],
      activeRuns: {
        "opencode.yml": [{ status: "in_progress", display_title: "Issue #77 - Still running" }]
      }
    });
    wireQueuedIssue(mocks, queued);
    await runTicketRunner(mocks);

    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 43), "no start while at cap");
    assert.ok(!mocks.calls.removeLabel.some(r => r.issue_number === 43), "still queued");
  });

  await t.test("a queued ticket whose triage is no longer clear is dequeued, not started", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [queued]
    });
    wireQueuedIssue(mocks, queued);
    mocks.github.rest.issues.listComments = async (args) => {
      if (args.issue_number === 43) {
        return { data: [{ body: "## Triage\n\nneeds more info from reporter" }] };
      }
      return { data: [] };
    };
    await runTicketRunner(mocks);

    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 43), "not started");
    assert.ok(mocks.calls.removeLabel.some(r => r.issue_number === 43 && r.name === "agent/queued"),
      "dequeued");
  });

  await t.test("an agent/queued label event drains the queue (completion-independent trigger)", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("issues", {
      issueNumber: 43,
      labelName: "agent/queued",
      issueBody: "Queued ticket body",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/queued" }],
      queuedIssues: [queued]
    });
    wireQueuedIssue(mocks, queued);
    await runTicketRunner(mocks);

    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 43 && c.body.includes("/oc Please proceed")),
      "the queued ticket started on the label event");
    assert.ok(mocks.calls.removeLabel.some(r => r.issue_number === 43 && r.name === "agent/queued"),
      "the queue label is removed on start");
  });

  await t.test("the queue drains FIFO by issue creation", async () => {
    const older = queuedIssue(44, "2026-12-28T09:00:00Z");
    const newer = queuedIssue(43, "2026-12-28T10:00:00Z");
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [newer, older]
    });
    wireQueuedIssues(mocks, [newer, older]); // listForRepo returns them newest-first
    await runTicketRunner(mocks);

    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 44 && c.body.includes("/oc Please proceed")),
      "the older queued ticket started first");
    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 43),
      "the newer queued ticket waits for the next slot");
  });

  await t.test("a transient guard read failure keeps the queued ticket", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [queued]
    });
    wireQueuedIssues(mocks, [queued]);
    const origGet = mocks.github.rest.issues.get;
    mocks.github.rest.issues.get = async (args) => {
      if (args.issue_number === 43) throw new Error("backend 500");
      return origGet(args);
    };
    await runTicketRunner(mocks);

    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 43), "not started");
    assert.ok(!mocks.calls.removeLabel.some(r => r.issue_number === 43), "still queued, not dequeued");
  });

  await t.test("a transient triage read failure keeps the queued ticket", async () => {
    const queued = queuedIssue(43);
    const mocks = createMocks("workflow_run", {
      issueBody: _replaceOrAppendStatus("Bug description", { phase: "DONE", pr: 99 }, 42),
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }],
      runDisplayTitle: "Issue #42 - Bug description",
      queuedIssues: [queued]
    });
    wireQueuedIssues(mocks, [queued]);
    mocks.github.rest.issues.listComments = async (args) => {
      if (args.issue_number === 43) throw new Error("API hiccup");
      return { data: [] };
    };
    await runTicketRunner(mocks);

    assert.ok(!mocks.calls.createComment.some(c => c.issue_number === 43), "not started");
    assert.ok(!mocks.calls.removeLabel.some(r => r.issue_number === 43), "still queued, not dequeued");
  });

  await t.test("the post-settle re-count queues when a sibling run appears in the window", async () => {
    process.env.GITHUB_RUN_ID = "12345";
    process.env.AUTO_START_SETTLE_MS = "0";
    try {
      const mocks = createMocks("issues", {
        issueBody: "Bug description",
        issueLabels: [{ name: "kind/bug" }, { name: "area/fs" }]
      });
      mocks.setIssueComments([{ body: "## Triage\n\n- [x] **Suggested next:** fix" }]);
      let opencodeCalls = 0;
      const origLW = mocks.github.rest.actions.listWorkflowRuns;
      mocks.github.rest.actions.listWorkflowRuns = async ({ workflow_id }) => {
        if (workflow_id === "opencode.yml") {
          opencodeCalls += 1;
          // 1 + 2 = hasActiveRunFor (twice), 3 = the gate count (empty),
          // 4 = the post-settle re-count (a sibling run appeared).
          if (opencodeCalls >= 4) {
            return { data: { total_count: 1, workflow_runs: [{ status: "in_progress", display_title: "Issue #99 - sibling" }] } };
          }
        }
        return origLW({ workflow_id });
      };
      await runTicketRunner(mocks);

      assert.strictEqual(_parseState(mocks.getIssueBody()), null, "no state started");
      assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/queued")), "queued by the re-count");
      assert.ok(!mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")), "no trigger");
    } finally {
      delete process.env.GITHUB_RUN_ID;
      delete process.env.AUTO_START_SETTLE_MS;
    }
  });

  await t.test("workflow_run with a lost state block and an existing PR self-heals to REVIEW", async () => {
    // The state block was destroyed by an external issue-body edit while the PR
    // stayed open, and the post-step had set agent/done. autoStartGuards refuses
    // on agent/done, so before this change the ticket stalled at "no state"
    // forever with a mergeable PR and no review.
    const mocks = createMocks("workflow_run", {
      issueBody: "Bug description (body was rewritten, state block gone)",
      issueLabels: [{ name: "agent/done" }, { name: "kind/bug" }],
      runDisplayTitle: "Issue #42 - Fix bug",
      prHeadRef: "opencode/issue42-fix",
      prBody: "Closes #42"
    });
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    // The recovery posted a review prompt, so the in-flight flag must be armed.
    // Asserting false here (as this test originally did) locks in the defect the
    // round-5 review found: the guard at the Java CI wakeup then passes and a
    // second /oc review goes out for the same PR.
    assert.strictEqual(state.review_in_progress, true, "the posted review is armed");
    assert.strictEqual(state.review_pending_ci, false, "not parked: a prompt exists");
    assert.ok(
      state.history.some(h => h.event === "state_recovered"),
      "history records the recovery"
    );
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "review was requested on the existing PR, not a new DEV run"
    );
    assert.ok(
      !mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")),
      "DEV was not re-triggered"
    );
  });

  await t.test("recovered state on a red-CI PR parks instead of prompting review", async () => {
    // The existing recovery test only ever runs green CI, so the red branch of
    // recoverLossState's gate was never executed. Re-introducing a review
    // prompt on red CI is what the wakeup exists to prevent.
    const mocks = createMocks("workflow_run", {
      issueBody: "Bug description (body was rewritten, state block gone)",
      issueLabels: [{ name: "agent/done" }, { name: "kind/bug" }],
      runDisplayTitle: "Issue #42 - Fix bug",
      prHeadRef: "opencode/issue42-fix",
      prBody: "Closes #42"
    });
    mocks.setCheckRuns(javaCiChecks("failure"));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(state, "a state block was rebuilt");
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc review")).length, 0,
      "must not request review while CI is red"
    );
    assert.strictEqual(state.review_pending_ci, true, "parked flag set so the wakeup owns it");
    assert.strictEqual(state.review_in_progress, false, "no review in flight");
    // The default mock PR opens a review comment body of "Verdict: approve" only
    // when asked; recoverLossState must not have consumed it.
    assert.strictEqual(state.retries, 0, "no retry consumed by recovery");
  });

  await t.test("lost state with no PR still waits instead of faking REVIEW", async () => {
    // Guards against the recovery being too eager: no PR means DEV has not
    // produced anything, so this must fall through to the normal auto-start path.
    const mocks = createMocks("workflow_run", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }],
      runDisplayTitle: "Issue #42 - Fix bug",
      prBody: "",
      prHeadRef: "some-other-branch"
    });
    mocks.setPRList([]);
    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.ok(!state || state.phase !== "REVIEW",
      "no REVIEW phase was fabricated without a PR");
  });

  await t.test("workflow_run with no state and no triage waits", async () => {
    const mocks = createMocks("workflow_run", {
      issueBody: "Bug description",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setPRList([]);
    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null);
  });

  await t.test("REVIEW approve + auto-merge defers when CI red and clears review_in_progress", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      review_in_progress: true,
      started: new Date().toISOString(),
      history: [{ event: "review_scheduled" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    mocks.setCheckRuns([{ name: "test", status: "completed", conclusion: "failure" }]);

    await runTicketRunner(mocks);

    // The defer branch keeps the same state object, so the cleared flag is observable.
    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("deferred")));
    assert.strictEqual(state.review_in_progress, false, "Flag cleared so a later green CI can re-review");
    assert.ok(mocks.getIssueBody().includes("| **Review in progress** | no |"), "Status row reports the flag cleared");
  });

  await t.test("REVIEW approve + implicit safe kind merges when green", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
  });

  await t.test("REVIEW approve tolerates an empty merge API response", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/chore" }],
      mergeError: "Unexpected end of JSON input"
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE");
    assert.deepStrictEqual(mocks.calls.mergePR, [99]);
    assert.ok(!mocks.calls.createComment.some(c => c.body.includes("failed to auto-merge")));
  });

  await t.test("REVIEW approve does not claim success when the merge stays unconfirmed", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/chore" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    // The merge call itself succeeds; the follow-up read still reports an open PR.
    mocks.setPRMerged(false);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "The merge was attempted");
    assert.notStrictEqual(state.phase, "DONE", "An unconfirmed merge is not success");
    assert.ok(!state.history.some(e => e.event === "merged"), "No merged event is recorded");
    const failure = state.history.find(e => e.event === "merge_failed");
    assert.ok(failure, "merge_failed is recorded in the history");
    assert.ok(/merge not confirmed/.test(failure.error), "The unconfirmed merge reason is reported");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("failed to auto-merge")),
      "A failure comment is posted on the PR"
    );
    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/done")), "Issue is not labelled done");
    assert.ok(
      !mocks.updateIssueDetails.some(u => u.issue_number === 42 && u.state === "closed"),
      "Issue is not closed"
    );
  });

  await t.test("Human approval does not claim success when the merge stays unconfirmed", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("pull_request_review", {
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setPRMerged(false);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "The merge was attempted");
    assert.notStrictEqual(state.phase, "DONE", "An unconfirmed merge is not success");
    const failure = state.history.find(e => e.event === "merge_failed");
    assert.ok(failure, "merge_failed is recorded in the history");
    assert.ok(/merge not confirmed/.test(failure.error), "The unconfirmed merge reason is reported");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("failed to auto-merge")),
      "A failure comment is posted on the PR"
    );
    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/done")), "Issue is not labelled done");
    assert.ok(
      !mocks.updateIssueDetails.some(u => u.issue_number === 42 && u.state === "closed"),
      "Issue is not closed"
    );
  });

  // #1007: a mergePR failure must land in a phase that still has a retry path.
  // MERGE has none - /oc approve is gated on HUMAN_REVIEW, /run falls through to
  // the generic agent prompt and the watchdog skips it - so both failure sites
  // return the ticket to HUMAN_REVIEW instead of stranding it.
  async function failMergeViaApprove() {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "HUMAN_REVIEW",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }],
      mergeError: "Base branch was modified. Review and try the merge again."
    });
    await runTicketRunner(mocks);
    return mocks;
  }

  await t.test("/oc approve on a failed merge returns the ticket to HUMAN_REVIEW (#1007)", async () => {
    const mocks = await failMergeViaApprove();

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "the merge was attempted");
    assert.strictEqual(state.phase, "HUMAN_REVIEW", "the ticket is not stranded in MERGE");
    assert.ok(state.history.some(e => e.event === "merge_failed"), "merge_failed is recorded in the history");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("`/oc approve` on this PR to retry")),
      "the failure comment names the retry path"
    );
  });

  await t.test("a repeated /oc approve retries the merge after a failure (#1007)", async () => {
    const failed = await failMergeViaApprove();

    const retry = createMocks("issue_comment", {
      commentBody: "/oc approve",
      commentOnPR: true,
      issueBody: failed.getIssueBody(),
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(retry);

    const state = _parseState(retry.getIssueBody());
    assert.deepStrictEqual(retry.calls.mergePR, [99], "the approval re-enters approveAndMerge");
    assert.strictEqual(state.phase, "DONE", "the retry merges and closes the ticket");
  });

  await t.test("/run on a ticket whose merge failed posts no agent prompt (#1007)", async () => {
    const failed = await failMergeViaApprove();

    const run = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: failed.getIssueBody(),
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(run);

    assert.deepStrictEqual(run.calls.mergePR, [], "/run does not merge");
    assert.ok(
      !run.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc Please proceed with this task.")),
      "no agent prompt is posted on the approved PR"
    );
    assert.ok(
      run.calls.createComment.some(c => c.issue_number === 42 && c.body.includes("waiting for human approval")),
      "the /run reply points at the approval path"
    );
  });

  await t.test("auto-merge failure returns the ticket to HUMAN_REVIEW (#1007)", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }],
      mergeError: "Base branch was modified. Review and try the merge again."
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.deepStrictEqual(mocks.calls.mergePR, [99], "the merge was attempted");
    assert.strictEqual(state.phase, "HUMAN_REVIEW", "the ticket is not stranded in MERGE");
    assert.ok(state.history.some(e => e.event === "merge_failed"), "merge_failed is recorded in the history");
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Post `/oc approve` on it to retry")),
      "the failure comment names the retry path"
    );
    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/done")), "Issue is not labelled done");
    assert.ok(
      !mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed with this task.")),
      "no agent prompt is produced from the failed merge"
    );
  });

  await t.test("a native approval after an auto-merge failure retries the merge (#1007)", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const failed = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }],
      mergeError: "Base branch was modified. Review and try the merge again."
    });
    failed.setCommentsOnPR([{ body: "Verdict: approve" }]);
    await runTicketRunner(failed);

    const retry = createMocks("pull_request_review", {
      issueBody: failed.getIssueBody(),
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }],
      reviewState: "approved"
    });
    await runTicketRunner(retry);

    const state = _parseState(retry.getIssueBody());
    assert.deepStrictEqual(retry.calls.mergePR, [99], "the approval re-enters approveAndMerge");
    assert.strictEqual(state.phase, "DONE", "the retry merges and closes the ticket");
  });

  await t.test("REVIEW approve defers with an honest CI message when CI is red", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    mocks.setPRFiles([{ filename: "fs/a.java", additions: 5 }]);
    mocks.setCheckRuns([{ name: "test", status: "completed", conclusion: "failure" }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
    assert.ok(
      mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("Java CI is not green yet")),
      "The comment blames CI, and CI is genuinely red"
    );
  });

  await t.test("DEV completion waits for green CI before requesting review", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      issueLabels: [{ name: "agent/done" }, { name: "kind/bug" }]
    });
    mocks.setCheckRuns([{ name: "test", status: "in_progress", conclusion: null }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.pr, 99);
    assert.strictEqual(state.review_in_progress, false, "Review is not armed while CI runs");
    // The flag, not just the history entry, is what tells a later stray
    // completion that no prompt was ever posted. Without it each stray burns a
    // retry and three strays on a healthy ticket reach agent/failed.
    assert.strictEqual(state.review_pending_ci, true, "Parked flag is set, not just logged");
    assert.ok(
      !mocks.calls.createComment.some(c => c.body.includes("/oc review")),
      "No review prompt before CI is green"
    );
    assert.ok(state.history.some(h => h.event === "review_pending_ci"));

    // CI turns green: the Java CI wakeup must request the review.
    const ciMocks = createMocks("workflow_run", {
      issueBody: mocks.getIssueBody(),
      issueLabels: [{ name: "kind/bug" }],
      runName: "Java CI",
      runConclusion: "success"
    });
    await runTicketRunner(ciMocks);

    const state2 = _parseState(ciMocks.getIssueBody());
    assert.strictEqual(state2.review_in_progress, true, "Wakeup arms the review");
    assert.ok(
      ciMocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")),
      "Wakeup posts the review prompt"
    );
  });

  await t.test("FEEDBACK completion waits for green CI before re-review", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "FEEDBACK",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - Fix feedback",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setCheckRuns([{ name: "test", status: "in_progress", conclusion: null }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "REVIEW");
    assert.strictEqual(state.review_in_progress, false);
    assert.strictEqual(state.review_pending_ci, true, "Parked flag, not just history");
    assert.ok(!mocks.calls.createComment.some(c => c.body.includes("/oc review")));
  });

  await t.test("REVIEW approve on a forbidden path routes to HUMAN_REVIEW", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    // CI is green and the diff is small, but it touches core/src/native/x86.
    mocks.setPRFiles([{ filename: "core/src/native/x86/kernel.asm", additions: 3 }]);
    // isCIGreen only counts the ant.yml job ids, and requires all four green.
    mocks.setCheckRuns(["build", "test", "boot32", "boot64"].map(name => ({
      name: name, status: "completed", conclusion: "success"
    })));

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    // A forbidden path is a hard wall, not a wait: no CI run makes core/src/native/x86
    // auto-mergeable, so staying in REVIEW would stall forever promising a retry that
    // can never help. Route to a human and say the real reason.
    assert.strictEqual(state.phase, "HUMAN_REVIEW");
    assert.strictEqual(mocks.calls.mergePR.length, 0);
    const mergeBlockers = mocks.calls.createComment.filter(c => /forbidden path/.test(c.body || ""));
    assert.strictEqual(mergeBlockers.length, 1, "names the forbidden path as the blocker");
  });

  await t.test("Java CI success re-reviews deferred REVIEW", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "merge_deferred" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "Java CI",
      runConclusion: "success",
      issueLabels: [{ name: "kind/bug" }, { name: "auto-merge" }]
    });
    await runTicketRunner(mocks);

    assert.ok(mocks.calls.createComment.some(c => c.issue_number === 99 && c.body.includes("/oc review")));
    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.review_in_progress, true, "Re-review arms the in-flight flag");
  });

  await t.test("Java CI success does not re-review while a review is in progress", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      review_in_progress: true,
      started: new Date().toISOString(),
      history: [{ event: "dev_done", pr: 99 }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "Java CI",
      runConclusion: "success",
      issueLabels: [{ name: "kind/chore" }]
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("Java CI failure posts one /oc fix per SHA", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "Java CI",
      runConclusion: "failure",
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(mocks);
    await runTicketRunner(mocks);

    const fixes = mocks.calls.createComment.filter(c => c.issue_number === 99 && c.body.includes("/oc fix CI failed"));
    assert.strictEqual(fixes.length, 1, "marker dedupes the second identical run");
    assert.ok(fixes[0].body.includes("CI-HEAL:abc123"));
  });

  await t.test("Java CI cancelled does not post a heal", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "Java CI",
      runConclusion: "cancelled",
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(mocks);

    const fixes = mocks.calls.createComment.filter(c => c.body.includes("/oc fix CI failed"));
    assert.strictEqual(fixes.length, 0, "a cancelled run is not a failure to heal");
  });

  await t.test("Java CI success ignores FEEDBACK phase", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "FEEDBACK",
      pr: 99,
      turn: 1,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runName: "Java CI",
      runConclusion: "success",
      issueLabels: [{ name: "kind/bug" }]
    });
    await runTicketRunner(mocks);

    assert.strictEqual(mocks.calls.createComment.length, 0);
  });

  await t.test("auto-start refuses a closed issue", async () => {
    const mocks = createMocks("workflow_run", {
      runName: "Triage #42 - Fix bug",
      runDisplayTitle: "Triage #42 - Fix bug",
      issueBody: "Original issue body description",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setIssueComments([{ body: "## Triage\n\n- [x] Repro: yes\n- [x] Suggested next: fix" }]);
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()), null, "No state block is created");
    assert.strictEqual(
      mocks.calls.createComment.filter(c => /\/oc Please proceed/.test(c.body)).length, 0,
      "DEV is never triggered on a closed issue"
    );
  });

  await t.test("opencode completion on a closed issue cancels instead of advancing", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "auto_start", reason: "triage-clear after opencode run" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Fix bug",
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "CANCELLED", "Run is cancelled, not advanced");
    assert.ok(state.history.some(h => h.event === "cancelled_issue_closed"));
    assert.ok(
      mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")),
      "Cancellation is visible on the closed issue via agent/skip"
    );
    assert.strictEqual(
      mocks.calls.createComment.filter(c => /\/oc review/.test(c.body)).length, 0,
      "No review is requested for a closed issue"
    );
    assert.strictEqual(mocks.calls.mergePR.length, 0, "Nothing is merged for a closed issue");
  });

  await t.test("a closed investigation ticket completes instead of being cancelled", async () => {
    // Regression guard: opencode-post-step closes kind/investigate and
    // kind/question tickets as their NORMAL success path once agent/investigated
    // lands. Without the COMPLETION_LABELS check, advancePhase's closed-issue
    // guard reported those as CANCELLED and stamped agent/skip on top of the
    // real agent/investigated -- "cancelled by a human" for a ticket that
    // actually succeeded.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "auto_start" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Investigate",
      issueLabels: [{ name: "kind/investigate" }, { name: "agent/investigated" }]
    });
    mocks.setPRList([]); // investigations produce a comment, not a PR
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE", "a completed investigation is DONE, not CANCELLED");
    assert.ok(!state.history.some(h => h.event === "cancelled_issue_closed"), "not recorded as a human cancellation");
    assert.ok(
      !mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")),
      "agent/skip must not overwrite the real agent/investigated outcome"
    );
  });

  await t.test("a closed issue with no completion label still cancels the run", async () => {
    // The other half of the same guard: closed AND no completion label is a
    // human abandonment, so the run is cancelled and visible as such.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Fix bug",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/in-progress" }]
    });
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "CANCELLED");
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")));
  });

  await t.test("a closed REVIEW ticket with a stale investigated label does not merge", async () => {
    // decideAgentLabel's existing branch preserves agent/investigated across runs,
    // so a reopened ticket that reached REVIEW with a PR can still carry it. The
    // self-closed exception requires no PR: the DONE path it protects is
    // handleDevCompletion's short-circuit, which only runs without one. Without
    // that, this shape falls through to the merge path on a closed issue.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "state_recovered" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/investigated" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "CANCELLED", "a closed ticket with an open PR is cancelled, not merged");
    assert.deepStrictEqual(mocks.calls.mergePR, [], "nothing merges on a closed issue");
  });

  await t.test("a closed bug ticket that delivered a report completes, not cancels", async () => {
    // shouldClose's third branch, kind-independent: the post-step closes behind
    // agent/investigated on ANY kind when the comment is an investigation report,
    // and /oc investigate and /oc explain route to that task type by verb rather
    // than by kind. So a kind/bug ticket driven through them is closed by its own
    // report, and cancelling here would stamp agent/skip on delivered work.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "auto_start" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Investigate",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/investigated" }]
    });
    mocks.setPRList([]);
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DONE", "a delivered investigation report is DONE on any kind");
    assert.ok(!state.history.some(h => h.event === "cancelled_issue_closed"));
    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")));
  });

  await t.test("a closed bug ticket carrying agent/done is cancelled, not merged", async () => {
    // agent/done is opencode-post-step's DEFAULT branch for every non-investigation
    // run, so COMPLETION_LABELS is too wide an exception: a closed kind/bug ticket
    // carrying it is a human abandonment, and falling through let the run reach the
    // merge path on a ticket the human had closed. Only the post-step's own close
    // shapes (agent/duplicate, or agent/investigated, which decideAgentLabel sets
    // only through isInvestigationReport) are treated as self-closed.
    //
    // This variant is in REVIEW with a PR, so the no-PR clause also rejects the
    // fall-through. The no-PR variant below is the one that decides between this
    // rule and COMPLETION_LABELS on its own.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "REVIEW",
      pr: 99,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #99 - PR",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }]
    });
    mocks.setCommentsOnPR([{ body: "Verdict: approve" }]);
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "CANCELLED", "a human-closed ticket is cancelled, not completed");
    assert.deepStrictEqual(mocks.calls.mergePR, [], "nothing is merged for a closed issue");
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")));
  });

  await t.test("a closed no-PR bug ticket carrying agent/done starts no new run", async () => {
    // The variant that discriminates the label rule on its own: no PR, so the
    // no-PR clause does not apply and only the label rule can reject the
    // fall-through. Widening selfClosed to COMPLETION_LABELS here re-triggers a
    // DEV run on a closed issue - retries=1, history=[retry] - which is the
    // #748/#749 failure mode this PR exists to stop.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Fix bug",
      issueLabels: [{ name: "kind/bug" }, { name: "agent/done" }]
    });
    mocks.setPRList([]);
    mocks.setIssueState("closed");

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "CANCELLED", "cancelled on the label rule alone");
    assert.strictEqual(state.retries, 0, "no retry was consumed, so no run re-started");
    assert.strictEqual(
      mocks.calls.createComment.filter(c => c.body.includes("/oc Please proceed")).length, 0,
      "DEV is never re-triggered on a closed issue"
    );
    assert.ok(mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")));
  });

  await t.test("an unreadable issue state does not cancel the run", async () => {
    // Deliberate fail-open: if the issue cannot be fetched the run advances as
    // before. It is the one branch of the guard with no test otherwise.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "DEV",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: []
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Fix bug",
      issueLabels: [{ name: "kind/bug" }],
      getIssueError: "API unavailable",
      getIssueErrorAt: 2 // the workflow_run handler fetches the issue first; the guard's fetch is the one that must fail
    });
    mocks.setPRList([{ number: 99 }]);
    mocks.setIssueComments([{ body: "Created PR #99" }]);

    await runTicketRunner(mocks);

    // Proof the guard's fetch is the one that failed: without this, shifting the
    // call index one place to the right makes the test pass without ever
    // reaching the catch.
    assert.ok(
      mocks.logs.warn.some(w => /could not fetch #42 state/.test(w)),
      "the guard's own fetch failed and was caught"
    );
    const state = _parseState(mocks.getIssueBody());
    assert.notStrictEqual(state.phase, "CANCELLED", "an unreadable state must not cancel a healthy run");
    assert.strictEqual(state.phase, "REVIEW", "the phase advanced as normal");
    assert.ok(!mocks.calls.addLabels.some(l => l.labels.includes("agent/skip")));
  });

  await t.test("/run on a cancelled ticket starts a fresh DEV run", async () => {
    // isTerminalPhase is what lets the escape hatch restart a CANCELLED run; the
    // other closed-issue tests all refuse before it is consulted, so without
    // this the helper reverts to DONE|FAILED silently.
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "CANCELLED",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "cancelled_issue_closed" }]
    }, 42);

    const mocks = createMocks("issue_comment", {
      commentBody: "/run",
      issueBody: initialBody,
      issueLabels: [{ name: "kind/bug" }]
    });
    mocks.setIssueComments([{ body: "## Triage\nBlast radius: low; actionable." }]);

    await runTicketRunner(mocks);

    const state = _parseState(mocks.getIssueBody());
    assert.strictEqual(state.phase, "DEV", "CANCELLED is terminal, so /run restarts from DEV");
    assert.ok(mocks.calls.createComment.some(c => c.body.includes("/oc Please proceed")));
  });

  await t.test("a cancelled phase is terminal and never re-triggered", async () => {
    const initialBody = _replaceOrAppendStatus("Task", {
      phase: "CANCELLED",
      pr: null,
      turn: 0,
      max_turns: 3,
      retries: 0,
      started: new Date().toISOString(),
      history: [{ event: "cancelled_issue_closed" }]
    }, 42);

    const mocks = createMocks("workflow_run", {
      issueBody: initialBody,
      runDisplayTitle: "Issue #42 - Fix bug",
      issueLabels: [{ name: "kind/bug" }]
    });

    await runTicketRunner(mocks);

    assert.strictEqual(_parseState(mocks.getIssueBody()).phase, "CANCELLED");
    assert.strictEqual(mocks.calls.createComment.length, 0, "No further work is triggered");
  });
});
