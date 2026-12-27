/*
 * Wiring tests between the model-config selection step and the agent run
 * step. The v1 action's `with: model/variant` inputs are gone; the direct
 * v2 run composes `--model "$MODEL_SPEC"` in bash from the exported
 * SELECTED_MODEL/SELECTED_VARIANT, and these tests pin that the composition
 * happens and that no workflow hard-codes a literal model id on the paths
 * where model-config.js is the single edit surface.
 */

const test = require("node:test");
const assert = require("node:assert");
const fs = require("node:fs");
const path = require("node:path");

const WORKFLOW_DIR = path.join(__dirname, "..", "..", "workflows");
const SELECTION_REQUIRE = "require('./.github/scripts/model-config.js')";
const RUN_STEP_ANCHOR = "id: run_agent";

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

function assertRunWiring(workflowName) {
  const text = readWorkflow(workflowName);
  const selection = stepContaining(text, SELECTION_REQUIRE);
  const run = stepContaining(text, RUN_STEP_ANCHOR);

  assert.ok(
    selection.start < run.start,
    workflowName + ": the model selection step must run before the agent run step"
  );
  assert.match(
    selection.text,
    /require\(['"]\.\/\.github\/scripts\/model-config\.js['"]\)/,
    workflowName + ": the selection step must require model-config.js"
  );

  assert.match(
    run.text,
    /MODEL_SPEC="\$SELECTED_MODEL#\$SELECTED_VARIANT"/,
    workflowName + ": the run step must compose the model spec from SELECTED_MODEL and SELECTED_VARIANT"
  );
  assert.match(
    run.text,
    /MODEL_SPEC="\$SELECTED_MODEL"/,
    workflowName + ": the run step must fall back to SELECTED_MODEL when no variant exists"
  );
  assert.match(
    run.text,
    /--model "\$MODEL_SPEC"/,
    workflowName + ": the run step must pass the composed model spec to opencode run"
  );
  assert.doesNotMatch(
    run.text,
    /--model "opencode\//,
    workflowName + ": the run step must not pin a literal model id (model-config.js is the single edit surface)"
  );

  return { selection, run, text };
}

test("opencode.yml wires the run step to the selected model and variant", () => {
  const { selection } = assertRunWiring("opencode.yml");
  assert.ok(selection.text.includes("resolveModel"), "opencode.yml must resolve the role from the trigger verb");
});

test("opencode.yml selection step exports the selected model, variant and attribution model", () => {
  const { selection } = assertRunWiring("opencode.yml");
  for (const name of ["SELECTED_MODEL", "SELECTED_VARIANT", "OPENCODE_MODEL"]) {
    assert.match(
      selection.text,
      new RegExp("core\\.exportVariable\\(\\s*['\"]" + name + "['\"]"),
      "opencode.yml must export " + name
    );
  }
});

test("triage.yml wires the run step to the selected model and variant", () => {
  const { selection } = assertRunWiring("triage.yml");
  assert.ok(selection.text.includes("modelFor('triage')"), "triage.yml must ask for the triage role by name");
});

test("triage.yml selection step exports the selected model and variant", () => {
  const { selection } = assertRunWiring("triage.yml");
  for (const name of ["SELECTED_MODEL", "SELECTED_VARIANT"]) {
    assert.match(
      selection.text,
      new RegExp("core\\.exportVariable\\(\\s*['\"]" + name + "['\"]"),
      "triage.yml must export " + name
    );
  }
});
