/*
 * Wiring tests for the OpenCode v2 direct-run agent steps.
 *
 * The v1 action (anomalyco/opencode/github@<ref>) was replaced by vendored
 * steps that install the v2 CLI pinned to a stable release and invoke
 * `opencode run --standalone --auto --archived --format json` (the official
 * v2 CI pattern, https://opencode.ai/docs/cli/commands#run). These tests pin
 * that wiring: same pinned CLI version and matching cache key in all three
 * agent workflows, the NDJSON transcript path the post-response step reads,
 * and step-level run timeouts that stay under the job cap while covering a
 * legitimate agent run.
 */

const test = require("node:test");
const assert = require("node:assert");
const fs = require("node:fs");
const path = require("node:path");

const WORKFLOW_DIR = path.join(__dirname, "..", "..", "workflows");
const WORKFLOWS = ["opencode.yml", "triage.yml", "wiki-update.yml"];
const RUN_STEP_ANCHOR = "id: run_agent";
const RUN_PATTERN = /opencode run --standalone --auto --archived --format json/;
const TRANSCRIPT_PATH = "$RUNNER_TEMP/opencode-agent.ndjson";

function readWorkflow(name) {
  return fs.readFileSync(path.join(WORKFLOW_DIR, name), "utf8");
}

function isStepStart(line) {
  return /^\s*-\s+\S/.test(line);
}

function stepContaining(text, needle) {
  const lines = text.split(/\r?\n/);
  const at = lines.findIndex((line) => line.includes(needle));
  assert.notStrictEqual(at, -1, "no workflow step contains " + needle);
  let start = at;
  while (start > 0 && !isStepStart(lines[start])) start -= 1;
  let end = at + 1;
  while (end < lines.length && !isStepStart(lines[end])) end += 1;
  return { start, end, text: lines.slice(start, end).join("\n") };
}

function runStepOf(name) {
  return stepContaining(readWorkflow(name), RUN_STEP_ANCHOR);
}

function installVersionOf(text) {
  const m = text.match(/bash -s -- --version (\S+)/);
  assert.ok(m, "workflow must pin the opencode CLI with `--version <x.y.z>`");
  return m[1];
}

test("no workflow uses @latest anywhere", () => {
  for (const f of fs.readdirSync(WORKFLOW_DIR).filter((x) => x.endsWith(".yml"))) {
    const text = readWorkflow(f);
    assert.doesNotMatch(text, /@latest/, f + " must not reference @latest");
  }
});

test("all three workflows install the same pinned opencode CLI version", () => {
  const versions = WORKFLOWS.map((name) => ({ name, version: installVersionOf(readWorkflow(name)) }));
  const first = versions[0].version;
  assert.notStrictEqual(first, "latest", "the CLI version must not be 'latest'");
  for (const { name, version } of versions) {
    assert.strictEqual(version, first, name + " CLI pin (" + version + ") must match " + versions[0].name + " (" + first + ")");
  }
});

test("the pinned CLI version is an explicit release number", () => {
  const version = installVersionOf(readWorkflow("opencode.yml"));
  assert.ok(/^\d+\.\d+\.\d+$/.test(version), "CLI pin must be an x.y.z release, got: " + version);
});

test("the opencode cache key matches the pinned CLI version", () => {
  for (const name of WORKFLOWS) {
    const text = readWorkflow(name);
    const version = installVersionOf(text);
    const cacheStep = stepContaining(text, "Cache opencode (pinned");
    assert.match(
      cacheStep.text,
      new RegExp("key: opencode-\\$\\{\\{ runner\\.os \\}\\}-\\$\\{\\{ runner\\.arch \\}\\}-" + version.replace(/\./g, "\\.") + "\\s*$"),
      name + ": cache key must end with the pinned CLI version"
    );
  }
});

test("run_agent step invokes the v2 direct-run pattern", () => {
  for (const name of WORKFLOWS) {
    const step = runStepOf(name);
    assert.match(step.text, RUN_PATTERN, name + ": run step must invoke `opencode run --standalone --auto --archived --format json`");
    assert.ok(step.text.includes(TRANSCRIPT_PATH), name + ": run step must tee the transcript to " + TRANSCRIPT_PATH);
    assert.match(step.text, /--model "\$MODEL_SPEC"/, name + ": run step must pass the composed model spec");
  }
});

test("run_agent step has a step-level timeout-minutes", () => {
  for (const name of WORKFLOWS) {
    const step = runStepOf(name);
    assert.match(step.text, /^\s*timeout-minutes:\s*\d+\s*$/m, name + ": run_agent step must set timeout-minutes");
  }
});

test("run_agent step timeout is below its job timeout and above a legitimate run", () => {
  // A step cap must leave room for a real agent run (issue #870: 68m26s
  // spent inside the Run opencode step) while staying under the job cap.
  const jobTimeoutOf = (text) => {
    const m = text.match(/^\s*timeout-minutes:\s*(\d+)\s*$/m);
    assert.ok(m, "workflow must declare a job-level timeout-minutes");
    return Number(m[1]);
  };
  for (const name of WORKFLOWS) {
    const text = readWorkflow(name);
    const m = runStepOf(name).text.match(/^\s*timeout-minutes:\s*(\d+)\s*$/m);
    const stepTimeout = Number(m[1]);
    const jobTimeout = jobTimeoutOf(text);
    assert.ok(stepTimeout < jobTimeout, name + ": step timeout must be below job timeout");
    assert.ok(stepTimeout > 0, name + ": step timeout must be positive");
  }
  // opencode.yml's cap must cover the observed 68m26s successful run.
  const opencodeTimeout = Number(runStepOf("opencode.yml").text.match(/^\s*timeout-minutes:\s*(\d+)\s*$/m)[1]);
  assert.ok(opencodeTimeout >= 69, "opencode step timeout must exceed the 68m26s legitimate run");
});

test("post-response step is wired to the run transcript", () => {
  for (const name of WORKFLOWS) {
    const text = readWorkflow(name);
    const post = stepContaining(text, "opencode-post-response.js");
    assert.match(post.text, /steps\.run_agent\.outcome == 'success'/, name + ": post-response must run only after a successful agent run");
    assert.match(post.text, /OPENCODE_RESPONSE_FILE:\s*\$\{\{\s*runner\.temp\s*\}\}\/opencode-agent\.ndjson/, name + ": post-response must read the transcript the run step wrote");
    const run = runStepOf(name);
    const postIdx = text.split(/\r?\n/).findIndex((line) => line.includes("opencode-post-response.js"));
    assert.ok(run.start < postIdx, name + ": the run step must precede the post-response step");
  }
});
