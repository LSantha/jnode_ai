const test = require("node:test");
const assert = require("node:assert");

const createHelpers = require("../orchestrator-helpers.js");

function createCore() {
  return { info: () => {}, warning: () => {}, error: () => {} };
}

function createGithub({ reviews = [], comments = [], commits = [], prBody = null } = {}) {
  const calls = { merge: [], listComments: [], listReviews: [], listCommits: [], deleteRef: [] };
  let getCount = 0;
  const github = {
    rest: {
      pulls: {
        get: async () => {
          getCount += 1;
          return {
            data: {
              number: 99,
              title: "#42 - Subject",
              head: { ref: "opencode/issue42-fix" },
              body: prBody,
              merged: getCount > 1
            }
          };
        },
        listReviews: async (args) => {
          calls.listReviews.push(args);
          if (reviews instanceof Error) throw reviews;
          return { data: reviews };
        },
        listCommits: async (args) => {
          calls.listCommits.push(args);
          if (commits instanceof Error) throw commits;
          return { data: commits };
        },
        merge: async (args) => {
          calls.merge.push(args);
          return { data: { sha: "deadbeef" } };
        }
      },
      issues: {
        listComments: async (args) => {
          calls.listComments.push(args);
          if (comments instanceof Error) throw comments;
          return { data: comments };
        }
      },
      git: {
        deleteRef: async (args) => {
          calls.deleteRef.push(args);
          return { data: {} };
        }
      }
    }
  };
  return { github, calls };
}

function helpersFor(opts) {
  const { github, calls } = createGithub(opts);
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  return { h: createHelpers({ github, context, core: createCore() }), calls };
}

// Same wiring with the log lines captured, because #1014 is about what the
// merge path says: a missing Reviewed-by line must show up in the run log.
function helpersForRecording(opts) {
  const { github, calls } = createGithub(opts);
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  const infos = [];
  const warnings = [];
  const core = {
    info: (m) => infos.push(String(m)),
    warning: (m) => warnings.push(String(m)),
    error: () => {}
  };
  return { h: createHelpers({ github, context, core }), calls, github, infos, warnings };
}

function commit(message) {
  return { commit: { message } };
}

test("getAgentValidationVerdict reads the newest live validation verdict", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "## Live Validation\n\nRan the QEMU boot.\n\nValidation: pass\nAssisted-by: x" }
    ]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99), "pass");

  const { h: h2 } = helpersFor({
    comments: [
      { body: "## Live Validation\n\nBoot failed.\n\nValidation: fail" }
    ]
  });
  assert.strictEqual(await h2.getAgentValidationVerdict(99), "fail");

  const { h: h3 } = helpersFor({
    comments: [
      { body: "## Live Validation\n\nNo KVM, boot timed out.\n\nValidation: inconclusive" }
    ]
  });
  assert.strictEqual(await h3.getAgentValidationVerdict(99), "inconclusive");
});

test("getAgentValidationVerdict ignores the trigger prompt quoting the verdict lines", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "/oc validate\n\nfinish with exactly one of these lines:\nValidation: pass\nValidation: fail\nValidation: inconclusive" }
    ]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99), null);
});

test("getAgentValidationVerdict latest comment wins", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "Validation: fail" },
      { body: "Validation: pass" }
    ]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99), "pass");
});

test("getAgentValidationVerdict ignores a verdict older than the request cutoff", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "Validation: fail", created_at: "2026-12-29T10:00:00Z" },
      { body: "Validation: pass", created_at: "2026-12-29T12:00:00Z" }
    ]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99, "2026-12-29T11:00:00Z"), "pass");
  assert.strictEqual(await h.getAgentValidationVerdict(99, "2026-12-29T13:00:00Z"), null);
});

test("getAgentValidationVerdict ignores prose and takes the last verdict line", async () => {
  const { h } = helpersFor({
    comments: [{ body: "The validation pass looks fine to me." }]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99), null);

  const { h: h2 } = helpersFor({
    comments: [{ body: "First attempt.\n\nValidation: fail\n\nRetried.\n\nValidation: pass" }]
  });
  assert.strictEqual(await h2.getAgentValidationVerdict(99), "pass");
});

test("getAgentValidationVerdict ignores an untrusted commenter's verdict", async () => {
  const { h } = helpersFor({
    comments: [{ body: "Validation: pass", user: { login: "random", type: "User" } }]
  });
  assert.strictEqual(await h.getAgentValidationVerdict(99), null);

  const { h: h2 } = helpersFor({
    comments: [{ body: "Validation: pass", user: { login: "LSantha", type: "User" } }]
  });
  assert.strictEqual(await h2.getAgentValidationVerdict(99), "pass");
});

test("getLiveValidationPrompt requires a machine-readable verdict line", () => {
  const h = createHelpers({ github: createGithub().github, context: { repo: { owner: "LSantha", repo: "jnode_ai" } }, core: createCore() });
  const prompt = h.getLiveValidationPrompt(77);
  assert.ok(prompt.startsWith("/oc validate"));
  assert.ok(prompt.includes("Validation: pass"));
  assert.ok(prompt.includes("Validation: fail"));
  assert.ok(prompt.includes("Validation: inconclusive"));
  assert.ok(prompt.includes("#77"));
});

test("collectReviewerModels gathers distinct models from review and comment bodies", async () => {
  const { h } = helpersFor({
    reviews: [{ body: "Looks good.\n\nAssisted-by: reviewer-a" }],
    comments: [
      { body: "Verdict: approve\nAssisted-by: reviewer-a" },
      { body: "Verdict: request-changes\nAssisted-by: reviewer-b" },
      { body: "No trailer here." }
    ]
  });
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["reviewer-a", "reviewer-b"]);
});

test("collectReviewerModels reads the verdict comment even though it is not a review object", async () => {
  // The agent posts its summary with `gh pr comment`, and `/oc approve` is a
  // plain comment too, so neither ever appears in pulls.listReviews.
  const { h } = helpersFor({
    reviews: [],
    comments: [{ body: "Verdict: approve\nAssisted-by: only-in-a-comment" }]
  });
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["only-in-a-comment"]);
});

test("collectReviewerModels skips trigger comments that quote the trailer in prose", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "/oc review\n\nEnd the summary with `Assisted-by: <model>`" },
      { body: "/run\n\nAssisted-by: not-a-real-model" },
      { body: "Verdict: approve\nAssisted-by: real-model" }
    ]
  });
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["real-model"]);
});

test("collectReviewerModels tolerates a bullet-prefixed or emphasised trailer", async () => {
  const { h } = helpersFor({
    comments: [
      { body: "- **Assisted-by:** bullet-model" },
      { body: "**Assisted-by:** **bold-model**" },
      { body: "  Assisted-by: indented-model" }
    ]
  });
  assert.deepStrictEqual(
    await h.collectReviewerModels(99),
    ["bullet-model", "bold-model", "indented-model"]
  );
});

test("collectReviewerModels survives a failing read and keeps the other source", async () => {
  const { h } = helpersFor({
    reviews: new Error("boom"),
    comments: [{ body: "Assisted-by: from-comments" }]
  });
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["from-comments"]);
});

test("collectReviewerModels only accepts a model id, not trailing prose", async () => {
  // The value reaches a commit message verbatim, so the capture is restricted to
  // the model-id charset; a sentence after the id is dropped, not truncated into
  // something that looks like a model.
  const { h } = helpersFor({
    comments: [{ body: "Assisted-by: real-model, and here is a long explanation." }]
  });
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["real-model"]);
});

test("collectReviewerModels returns an empty list when nothing advertises a model", async () => {
  const { h } = helpersFor({ reviews: [], comments: [{ body: "LGTM" }] });
  assert.deepStrictEqual(await h.collectReviewerModels(99), []);
});

test("buildMergeMessage returns null when there is no model to attribute", async () => {
  const { h } = helpersFor();
  assert.strictEqual(h.buildMergeMessage([commit("subject")], []), null);
});

test("buildMergeMessage reproduces the single-commit squash body and appends the trailer", () => {
  const { h } = helpersFor();
  const msg = h.buildMergeMessage(
    ["#42 - Subject\n\nWhy it changed.\n\nAssisted-by: resolver-a"],
    ["reviewer-b"]
  );
  assert.strictEqual(
    msg,
    "Why it changed.\n\nAssisted-by: resolver-a\n\nReviewed-by: reviewer-b"
  );
});

test("buildMergeMessage never repeats the first commit subject", () => {
  // commit_message replaces the message body only. The subject stays under the
  // repo's squash_merge_commit_title setting, so emitting it here would leave
  // the merged commit with the subject twice.
  const { h } = helpersFor();
  assert.strictEqual(
    h.buildMergeMessage(["#42 - Subject\n\nBody."], ["reviewer-a"]).includes("#42 - Subject"),
    false
  );
});

test("buildMergeMessage falls back to the PR description when the commits carry only trailers", () => {
  // The agent's commits are subject-plus-Assisted-by by construction; without
  // the fallback the merged message says nothing about the change (#840).
  const { h } = helpersFor();
  const msg = h.buildMergeMessage(
    ["Fixed FatChain beyond-EOF writes\n\nAssisted-by: resolver-a",
     "Added LGPL header, tests 177/0\n\nAssisted-by: resolver-a"],
    ["reviewer-b"],
    "Fixed FatChain: deterministic getCluster, gap-zeroing.\n\nCloses #840\n\n[github run](https://github.com/o/r/actions/runs/1)"
  );
  assert.ok(
    msg.includes("Fixed FatChain: deterministic getCluster, gap-zeroing."),
    "the PR description carries the substance"
  );
  assert.ok(msg.includes("Closes #840"), "useful PR-body lines are kept");
  assert.ok(!msg.includes("github run"), "the run link is stripped");
  assert.ok(msg.includes("Reviewed-by: reviewer-b"), "attribution still appended");
});

test("buildMergeMessage prefers the commit body over the PR description when it has substance", () => {
  const { h } = helpersFor();
  const msg = h.buildMergeMessage(
    ["#42 - Subject\n\nReal explanation here."],
    ["reviewer-a"],
    "PR description that should be ignored."
  );
  assert.ok(msg.includes("Real explanation here."));
  assert.ok(!msg.includes("should be ignored"));
});

test("mergePR falls back to the PR description when the commits carry only trailers", async () => {
  // The production shape: pulls.get returns { data: { body } }, and the first
  // commit is subject-plus-Assisted-by. mergePR must read pr.data.body, not
  // pr.body - the latter is undefined and silently disables the fallback,
  // which is exactly what #842's merge message did before this test.
  const { h, calls } = helpersFor({
    reviews: [{ body: "LGTM\n\nAssisted-by: reviewer-a" }],
    commits: [
      { commit: { message: "Fixed the thing\n\nAssisted-by: resolver-a" } },
      { commit: { message: "#42 - Add tests\n\nReal test description.\n\nAssisted-by: resolver-a" } }
    ],
    prBody: "## Summary\n\nFixed the thing properly.\n\nCloses #42\n\n[github run](https://github.com/o/r/actions/runs/1)"
  });
  await h.mergePR(99);
  const message = calls.merge[0].commit_message;
  assert.ok(message, "an attributed merge carries an explicit message");
  assert.ok(
    message.includes("Fixed the thing properly."),
    "the PR description is the fallback prose source"
  );
  assert.ok(
    message.includes("Assisted-by: resolver-a"),
    "the writer's trailer survives the description fallback (#845's merge lost it)"
  );
  assert.ok(!message.includes("github run"), "run links are stripped");
  assert.ok(message.includes("Reviewed-by: reviewer-a"), "attribution survives");
  assert.ok(message.includes("Real test description."), "real commit bodies still land");
});

test("mergePR sets a subject carrying the issue number (single-commit squash rule)", async () => {
  // GitHub uses the single commit's SUBJECT for a one-commit squash, and the
  // agent's commit subjects lack the "#<issue> - " prefix, so the merged commit
  // loses the issue link (8bb54c6a4b has no #844). mergePR must pass an
  // explicit commit_title.
  const { h, calls } = helpersFor({
    reviews: [{ body: "LGTM\n\nAssisted-by: reviewer-a" }],
    commits: [
      { commit: { message: "Fixed the thing\n\nAssisted-by: resolver-a" } }
    ],
    prBody: "## Summary\n\nFixed the thing properly.\n\nCloses #42"
  });
  await h.mergePR(99);
  assert.strictEqual(
    calls.merge[0].commit_title,
    "#42 - Subject (#99)"
  );
});

test("buildMergeMessage reproduces a multi-commit squash body", () => {
  const { h } = helpersFor();
  const msg = h.buildMergeMessage(
    ["#42 - Subject\n\nFirst body.", "#42 - Second\n\nSecond body."],
    ["reviewer-a", "reviewer-b"]
  );
  assert.strictEqual(
    msg,
    "First body.\n\n#42 - Second\n\nSecond body.\n\nReviewed-by: reviewer-a, reviewer-b"
  );
});

test("buildMergeMessage is just the trailer when no commit has a body", () => {
  const { h } = helpersFor();
  assert.strictEqual(h.buildMergeMessage([], ["reviewer-a"]), "Reviewed-by: reviewer-a");
});

test("mergePR passes the composed commit_message when a reviewer model was advertised", async () => {
  const { h, calls } = helpersFor({
    commits: [commit("#42 - Subject\n\nBody.")],
    comments: [{ body: "Verdict: approve\nAssisted-by: reviewer-a" }]
  });
  await h.mergePR(99);
  assert.strictEqual(calls.merge.length, 1);
  assert.strictEqual(calls.merge[0].commit_title, "#42 - Subject (#99)");
  assert.strictEqual(calls.merge[0].commit_message, "Body.\n\nReviewed-by: reviewer-a");
});

test("mergePR omits commit_message when no reviewer model is recorded", async () => {
  // Overriding commit_message would replace the repository's COMMIT_MESSAGES
  // template for no benefit, so an unattributed PR must merge untouched.
  const { h, calls } = helpersFor({ commits: [commit("#42 - Subject")] });
  await h.mergePR(99);
  assert.strictEqual("commit_message" in calls.merge[0], false);
});

test("mergePR still merges when the commit list cannot be read", async () => {
  const { h, calls } = helpersFor({
    commits: new Error("rate limited"),
    comments: [{ body: "Assisted-by: reviewer-a" }]
  });
  await h.mergePR(99);
  assert.strictEqual(calls.merge.length, 1);
  assert.strictEqual("commit_message" in calls.merge[0], false);
  assert.strictEqual(calls.deleteRef.length, 1);
});

test("parkForCI owns the flag pair and the history entry", () => {
  const { h } = helpersFor();
  const task = { review_in_progress: true, review_pending_ci: false, history: [] };
  h.parkForCI(task, 99, {
    event: "merge_deferred",
    reason: "ci_not_green",
    extra: { task: 42 }
  });
  assert.strictEqual(task.review_in_progress, false);
  assert.strictEqual(task.review_pending_ci, true);
  assert.strictEqual(task.history.length, 1);
  assert.strictEqual(task.history[0].event, "merge_deferred");
  assert.strictEqual(task.history[0].reason, "ci_not_green");
  assert.strictEqual(task.history[0].pr, 99);
  assert.strictEqual(task.history[0].task, 42);
});

test("parkForCI appends to a separate history array for the orchestrator shape", () => {
  const { h } = helpersFor();
  const task = { review_in_progress: true, review_pending_ci: false };
  const history = [];
  h.parkForCI(task, 99, { history });
  assert.strictEqual(task.review_in_progress, false);
  assert.strictEqual(task.review_pending_ci, true);
  assert.strictEqual(task.history, undefined, "the flags object is not given a history field");
  assert.strictEqual(history.length, 1);
  assert.strictEqual(history[0].event, "review_pending_ci");
  assert.strictEqual(history[0].pr, 99);
});

// ---------------------------------------------------------------------------
// #872: a PR branch cut before a later master merge must not be squash-merged,
// because applying the branch's whole tree reverts what master gained.
// ---------------------------------------------------------------------------

function githubWithBase({ tip, mergeBase, lagCommits = [], failOn = null, head = "headsha", total } = {}) {
  const { github, calls } = createGithub({});
  github.rest.pulls.get = async () => ({
    data: { number: 99, head: { ref: "opencode/issue99-x", sha: head }, base: { ref: "master" } }
  });
  github.rest.repos = {
    getBranch: async (args) => {
      calls.getBranch = args;
      if (failOn === "getBranch") throw new Error("getBranch unavailable");
      return { data: { commit: { sha: tip || "tipsha" } } };
    },
    compare: async (args) => {
      calls.compare = args;
      if (failOn === "compare") throw new Error("compare unavailable");
      return {
        data: {
          merge_base_commit: { sha: mergeBase || "tipsha" },
          total_commits: typeof total === "number" ? total : lagCommits.length,
          commits: lagCommits.map((c, i) => ({ sha: c.sha, commit: { message: c.subject } }))
        }
      };
    }
  };
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  return { h: createHelpers({ github, context, core: createCore() }), calls };
}

test("checkBaseCurrency: a branch containing the base tip is current", async () => {
  const { h, calls } = githubWithBase({ tip: "tipsha", mergeBase: "tipsha", lagCommits: [] });
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, true, "the branch contains the base tip");
  assert.strictEqual(info.base, "master");
  assert.strictEqual(info.lag.length, 0, "nothing would be reverted");
  assert.ok(calls.compare, "the merge-base is read from the compare API");
});

test("checkBaseCurrency: a lagging branch is not current and names what it reverts", async () => {
  const { h } = githubWithBase({
    tip: "tipsha",
    mergeBase: "oldsha",
    lagCommits: [
      { sha: "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", subject: "Add JNodeOceanTheme" },
      { sha: "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", subject: "Fix FAT32 floor" }
    ]
  });
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, false, "the branch is behind master");
  assert.strictEqual(info.lag.length, 2, "both commits would be reverted");
  assert.strictEqual(info.total, 2, "total is the exact commit count");
  assert.strictEqual(info.lag[0].sha, "aaaaaaaa", "the sha is shortened for the comment");
  assert.strictEqual(info.lag[0].subject, "Add JNodeOceanTheme", "the subject is the first line");
  const comment = h.baseCurrencyComment(99, info, "review");
  assert.ok(comment.includes("Add JNodeOceanTheme"),
    "the refusal names the commits that would be reverted");
  assert.ok(comment.includes("Merge master into the branch") && comment.includes("re-request the review"),
    "the review-entry remedy says to update and re-review");
  const human = h.baseCurrencyComment(99, info, "human");
  assert.ok(human.includes("approve again") && !human.includes("re-request the review"),
    "the human-entry remedy says to approve again, not re-review");
});

test("checkBaseCurrency: fail-closed on an unreadable base", async () => {
  const { h } = githubWithBase({ failOn: "getBranch" });
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, false, "an unreadable base must block the merge");
  assert.ok(h.baseCurrencyComment(99, info, "review").includes("could not be read"),
    "the refusal says why rather than naming nothing");
});

// ---------------------------------------------------------------------------
// #884 follow-up: the Octokit generation on the runner image spells the compare
// endpoint either repos.compare or repos.compareCommits, and the original gate
// only knew the first name - so a perfectly current branch was refused to merge
// in the runner ("github.rest.repos.compare is not a function") while every
// unit test passed, because the mock here defined the name the code assumed.
// These tests pin the resolution against the runtime shapes.
// ---------------------------------------------------------------------------

function githubWithCompareSpelling(spelling) {
  // A github mount carrying ONLY one spelling of the compare endpoint.
  const { github, calls } = createGithub({});
  github.rest.pulls.get = async () => ({
    data: { number: 99, head: { ref: "opencode/issue99-x", sha: "headsha" },
            base: { ref: "master" } }
  });
  github.rest.repos = {
    getBranch: async () => ({ data: { commit: { sha: "tipsha" } } })
  };
  if (spelling === "compare") {
    github.rest.repos.compare = async () => ({
      data: { merge_base_commit: { sha: "tipsha" }, total_commits: 0, commits: [] }
    });
  } else if (spelling === "compareCommits") {
    github.rest.repos.compareCommits = async () => ({
      data: { merge_base_commit: { sha: "tipsha" }, total_commits: 0, commits: [] }
    });
  }
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  return { h: createHelpers({ github, context, core: createCore() }), calls };
}

test("checkBaseCurrency: works when the runtime only spells the endpoint repos.compareCommits", async () => {
  const { h } = githubWithCompareSpelling("compareCommits");
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, true,
    "a current branch must read as current on the compareCommits spelling too");
});

test("checkBaseCurrency: works when the runtime only spells the endpoint repos.compare", async () => {
  const { h } = githubWithCompareSpelling("compare");
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, true,
    "the legacy spelling still works, so a downgrade of the runner image cannot break the gate");
});

test("checkBaseCurrency: falls back to a plain request when neither spelling exists", async () => {
  const { github } = createGithub({});
  github.rest.pulls.get = async () => ({
    data: { number: 99, head: { sha: "headsha" }, base: { ref: "master" } }
  });
  github.rest.repos = { getBranch: async () => ({ data: { commit: { sha: "tipsha" } } }) };
  let requested = null;
  github.request = async (req) => {
    requested = req;
    return { data: { merge_base_commit: { sha: "tipsha" }, total_commits: 0, commits: [] } };
  };
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  const h = createHelpers({ github, context, core: createCore() });

  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, true, "the URL fallback reads the merge-base");
  assert.ok(requested && String(requested.url).indexOf("/repos/LSantha/jnode_ai/compare/headsha...master") !== -1,
    "the fallback builds the documented compare URL, not an SDK-specific call");
});

test("checkBaseCurrency: fail-closed when the fallback request also fails", async () => {
  const { github } = createGithub({});
  github.rest.pulls.get = async () => ({
    data: { number: 99, head: { sha: "headsha" }, base: { ref: "master" } }
  });
  github.rest.repos = { getBranch: async () => ({ data: { commit: { sha: "tipsha" } } }) };
  github.request = async () => { throw new Error("no request either"); };
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  const h = createHelpers({ github, context, core: createCore() });

  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, false, "an unreadable compare still refuses, not passes");
});


test("checkBaseCurrency: fail-closed on an unreadable PR", async () => {
  const { github } = createGithub({});
  github.rest.pulls.get = async () => { throw new Error("no PR"); };
  const context = { repo: { owner: "LSantha", repo: "jnode_ai" } };
  const h = createHelpers({ github, context, core: createCore() });
  const info = await h.checkBaseCurrency(99);
  assert.strictEqual(info.current, false);
  assert.strictEqual(info.lag.length, 0);
});

test("mergeSubject normalizes the observed title shapes to '#N - <clean title>'", () => {
  // Regression table for the squash-subject artifacts that reached master:
  // "#963 - #963 FAT dirty-set flush; tests green (37 chars)" (bb73b3655a),
  // "#961 - #961: ..." (d5b0d65845) and "#954 - ... (38 chars)" (b9159e4a58).
  // Every row pins the full output, including the appended " (#PR)" suffix.
  const { h } = helpersFor();
  const subject = (title, overrides) => h.mergeSubject({
    data: Object.assign({
      number: 99,
      title: title,
      head: { ref: "opencode/issue42-fix" },
      body: "Closes #42"
    }, overrides || {})
  });
  const shapes = [
    // [title, expected]
    ["#42 - Fix FAT root", "#42 - Fix FAT root (#99)"],
    ["#42: Fix FAT root", "#42 - Fix FAT root (#99)"],
    ["#42\u2013 Fix FAT root", "#42 - Fix FAT root (#99)"],
    ["#42 Fix FAT root", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root (#42)", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root (#99)", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root (37 chars)", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root (1 char)", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root (37 CHARS)", "#42 - Fix FAT root (#99)"],
    ["Fix FAT root", "#42 - Fix FAT root (#99)"],
    ["#42: FAT dirty-set flush; tests green (37 chars)",
      "#42 - FAT dirty-set flush; tests green (#99)"],
    ["#42 - Fix FAT root (37 chars) (#42)", "#42 - Fix FAT root (#99)"],
    // an unrelated trailing reference is not stripped
    ["Fix FAT root (#999)", "#42 - Fix FAT root (#999) (#99)"]
  ];
  for (const [title, expected] of shapes) {
    assert.strictEqual(subject(title), expected, JSON.stringify(title));
  }
});

test("mergeSubject reproduces the #965 acceptance example verbatim", () => {
  const { h } = helpersFor();
  const out = h.mergeSubject({
    data: {
      number: 964,
      title: "#963: FAT dirty-set flush; tests green (37 chars)",
      head: { ref: "opencode/issue963-20261115" },
      body: "Closes #963"
    }
  });
  assert.strictEqual(out, "#963 - FAT dirty-set flush; tests green (#964)");
});

test("mergeSubject keeps the closingIssueNumber > issueFromHeadRef > issueFromTitle precedence", () => {
  const { h } = helpersFor();
  // body ref wins over a disagreeing title prefix and head ref
  const out = h.mergeSubject({
    data: {
      number: 99,
      title: "#43 - Fix FAT root",
      head: { ref: "opencode/issue43-fix" },
      body: "Closes #42"
    }
  });
  assert.strictEqual(out, "#42 - Fix FAT root (#99)");
});

test("mergeSubject resolves the issue from a colon-prefixed title when nothing else matches", () => {
  const { h } = helpersFor();
  const out = h.mergeSubject({
    data: { number: 99, title: "#42: FAT root fix", head: { ref: "misc" }, body: "" }
  });
  assert.strictEqual(out, "#42 - FAT root fix (#99)");
});

test("issueFromTitle accepts colon, en-dash, whitespace and hyphen separators", () => {
  const { h } = helpersFor();
  assert.strictEqual(h.issueFromTitle("#42 - x"), 42);
  assert.strictEqual(h.issueFromTitle("#42: x"), 42);
  assert.strictEqual(h.issueFromTitle("#42\u2013 x"), 42);
  assert.strictEqual(h.issueFromTitle("#42 x"), 42);
  assert.strictEqual(h.issueFromTitle("plain title"), 0);
});

// ---------------------------------------------------------------------------
// #1014: the merge path must say what it attributed. The #1008 squash
// (e778248f2b) lost `Reviewed-by: opencode/deepseek-v4.1-flash-free` while the
// run log carried three lines and no warning, so the comment shapes below are
// that PR's own stream, fetched from the API, and the tests pin both the
// collection and the new log output.
// ---------------------------------------------------------------------------

const PR1008_BODIES = [
  "/oc review\n\nYou are reviewing a pull request for the automated pipeline. Your final line must be exactly one of:\nVerdict: approve\nVerdict: request-changes\n\nPost this verdict as an ordinary COMMENT on the pull request (a native GitHub review is not usable here: the PR is authored by the maintainer, so GitHub blocks self-approval).\n\nImmediately after the Verdict line, add one more line naming the model that produced this review, copied verbatim from the model your runtime reports (never invented):\nAssisted-by: <model id>\n\nA reviewer makes no commit, so this comment is the only place its model can be recorded; mergePR folds it into the merge commit as Reviewed-by. Use \"Verdict: request-changes\" if the PR needs code changes. Use \"Verdict: approve\" only if the PR is correct and ready for the next phase.",
  "## \ud83e\udd16 Code Review\n\nReviewed commit `0ea9a04` against `master` (`21e4101`).\n\n**Findings:** No blocking or non-blocking issues.\n- `.github/scripts/ticket-runner.js:862` - `approveAndMerge` catch returns `state.phase` to `HUMAN_REVIEW` before persisting, preserving the recorded approval and making `/oc approve` retry through the existing CI and base-currency gates; the failure comment names that retry path.\n- `.github/scripts/ticket-runner.js:1230` - the review-approved auto-merge catch returns to `HUMAN_REVIEW` likewise, so a native approval or `/oc approve` re-enters `approveAndMerge`; `/run` now reports waiting for human approval instead of posting an agent prompt, and the watchdog already skips `HUMAN_REVIEW`.\n- `.github/scripts/tests/ticket-runner.test.js:2509` - five tests cover both failure sites, repeated `/oc approve`, native approval retry, and `/run` on the stranded ticket; assertions match the corrected contract.\n- Verified locally: `node --test .github/scripts/tests/*.test.js` -> 342 pass, 0 fail; change is confined to two files (17 production additions), with no Java/ISO impact.\n\nVerdict: approve\nAssisted-by: opencode/deepseek-v4.1-flash-free",
  "Reviewed PR #1008 and posted the verdict comment: https://github.com/LSantha/jnode_ai/pull/1008#issuecomment-8119857202\n\nBoth merge-failure catch sites now return to `HUMAN_REVIEW`, restoring a valid retry path through `/oc approve` or native approval, and the failure comments name it. The five new tests cover both failure sites and retry paths. Local verification: `node --test .github/scripts/tests/*.test.js` -> 342 pass, 0 fail.\n\nVerdict: approve\nAssisted-by: opencode/deepseek-v4.1-flash-free\n\n[github run](LSantha/jnode_ai/actions/runs/52104680332)\n<!-- opencode.ai/s/ses_d48a3e998ffeAfFvSh1i443MEB -->",
  "Agent review passed. Awaiting human approval via native GitHub PR Review UI, or `/oc approve` on the PR.",
  "/oc approve"
];
const PR1008_COMMENTS = PR1008_BODIES.map((body) => ({ body }));

test("collectReviewerModels recovers #1008's model from its real comment stream", async () => {
  const { h } = helpersFor({ comments: PR1008_COMMENTS });
  // The verdict quotes `/oc approve` inside backticks. Discrimination that read
  // that as a trigger would skip the comment and drop the only real trailer,
  // which is the behaviour this fixture exists to rule out.
  assert.deepStrictEqual(await h.collectReviewerModels(99), [
    "opencode/deepseek-v4.1-flash-free"
  ]);
});

test("mergePR builds the Reviewed-by line that #1008's merge is missing", async () => {
  const { h, calls } = helpersFor({
    comments: PR1008_COMMENTS,
    commits: [commit("#1007 - Return a failed merge to HUMAN_REVIEW\n\nAssisted-by: opencode/mimo-v2.6-flash-free")],
    prBody: "## Summary\n\nBoth failure sites return the ticket to HUMAN_REVIEW.\n\nCloses #1007"
  });
  await h.mergePR(99);
  const message = calls.merge[0].commit_message;
  assert.ok(message, "an attributed merge carries an explicit message");
  assert.ok(
    message.includes("Reviewed-by: opencode/deepseek-v4.1-flash-free"),
    "the reviewer's model reaches the squash body: " + message
  );
});

test("mergePR logs the models it is about to attribute on every merge", async () => {
  const attributed = helpersForRecording({
    comments: PR1008_COMMENTS,
    commits: [commit("#1007 - Return a failed merge to HUMAN_REVIEW\n\nAssisted-by: opencode/mimo-v2.6-flash-free")]
  });
  await attributed.h.mergePR(99);
  assert.ok(
    attributed.infos.some((line) => line.includes("PR #99") &&
      line.includes("opencode/deepseek-v4.1-flash-free")),
    "the attributed merge names its models: " + attributed.infos.join(" | ")
  );

  const bare = helpersForRecording({ commits: [commit("#42 - Subject")] });
  await bare.h.mergePR(99);
  assert.ok(
    bare.infos.some((line) => line.includes("PR #99") && line.includes("none")),
    "an unattributed merge still says so instead of logging nothing: " +
      bare.infos.join(" | ")
  );
  assert.strictEqual(bare.warnings.length, 0, "no trailer means no loss to report");
});

test("collectReviewerModels warns and names the source on a non-array response", async () => {
  const rec = helpersForRecording({ reviews: [{ body: "Assisted-by: from-reviews" }] });
  rec.github.rest.issues.listComments = async () => ({ data: { message: "Not Found" } });
  assert.deepStrictEqual(await rec.h.collectReviewerModels(99), ["from-reviews"],
    "the healthy source still contributes");
  const named = rec.warnings.filter((line) => line.includes("issues.listComments"));
  assert.ok(named.length > 0, "the skipped source is named: " + rec.warnings.join(" | "));
  assert.ok(
    named.some((line) => line.includes("non-array")),
    "the non-array shape itself is reported: " + rec.warnings.join(" | ")
  );
});

test("mergePR warns when the stream carries a trailer but no model was collected", async () => {
  const rec = helpersForRecording({
    comments: [{ body: "Verdict: approve\nAssisted-by: <model id>" }],
    commits: [commit("#42 - Subject")]
  });
  await rec.h.mergePR(99);
  assert.strictEqual("commit_message" in rec.calls.merge[0], false);
  const warn = rec.warnings.find((line) => line.includes("PR #99") &&
    line.includes("Assisted-by: trailer"));
  assert.ok(warn, "the lost attribution is visible in the log: " + rec.warnings.join(" | "));
  assert.ok(warn.includes("no model"), "the warning says what was not collected: " + warn);
});

test("collectReviewerModels retries a failed source read exactly once", async () => {
  const rec = helpersForRecording({ comments: [{ body: "Assisted-by: from-comments" }] });
  let attempts = 0;
  const listReviews = rec.github.rest.pulls.listReviews;
  rec.github.rest.pulls.listReviews = (args) => {
    attempts += 1;
    if (attempts === 1) return Promise.reject(new Error("transient 502"));
    return listReviews(args);
  };
  assert.deepStrictEqual(await rec.h.collectReviewerModels(99), ["from-comments"]);
  assert.strictEqual(attempts, 2, "the failed read is retried once, not twice");
  assert.ok(
    rec.warnings.some((line) => line.includes("retrying once")),
    "the retry is logged: " + rec.warnings.join(" | ")
  );
});

test("collectReviewerModels gives up after the retry and names the dead source", async () => {
  const rec = helpersForRecording({
    reviews: new Error("boom"),
    comments: [{ body: "Assisted-by: from-comments" }]
  });
  assert.deepStrictEqual(await rec.h.collectReviewerModels(99), ["from-comments"]);
  assert.ok(
    rec.warnings.some((line) => line.includes("pulls.listReviews") &&
      line.includes("read failed") && line.includes("after one retry")),
    "a permanently failing source is reported by name: " + rec.warnings.join(" | ")
  );
});

test("getReviewPrompt tracks deferred findings and keeps the verdict contract", () => {
  const { h } = helpersFor({ comments: [] });
  const prompt = h.getReviewPrompt();
  assert.ok(prompt.includes("Follow-ups:"), "prompt demands a Follow-ups block");
  assert.ok(prompt.includes("gh issue create"), "prompt names the follow-up issue path");
  assert.ok(prompt.includes("Follow-up: #N"), "prompt names the link syntax");
  assert.ok(prompt.includes("Deferred:"), "prompt names the trivial-nit escape hatch");
  assert.ok(prompt.includes("Follow-ups: none"), "prompt allows an empty block");
  assert.ok(prompt.includes("Verdict: approve"), "verdict options still spelled out");
  assert.ok(prompt.includes("Verdict: request-changes"), "verdict options still spelled out");
  assert.ok(prompt.includes("Assisted-by: <model id>"), "model trailer still required");
});

test("verdict and model parsing tolerate a trailing Follow-ups block", async () => {
  const body = "Findings: minor.\n\nVerdict: approve\nAssisted-by: reviewer-x\nFollow-ups: Follow-up: #1070 - closeQuietly swallows close errors";
  const { h } = helpersFor({ comments: [{ body }] });
  assert.strictEqual(await h.getAgentReviewVerdict(99), "approve");
  assert.deepStrictEqual(await h.collectReviewerModels(99), ["reviewer-x"]);
});

test("verdict parsing still prefers request-changes over approve prose in Follow-ups", async () => {
  const body = "Verdict: request-changes\nAssisted-by: reviewer-y\nFollow-ups: Deferred: nit in the approve path";
  const { h } = helpersFor({ comments: [{ body }] });
  assert.strictEqual(await h.getAgentReviewVerdict(99), "request-changes");
});
