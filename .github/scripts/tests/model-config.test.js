const test = require("node:test");
const assert = require("node:assert");

const { MODEL_VARIANTS, DEFAULT_VARIANT, ROLE_MODELS, variantFor, modelFor, resolveModel } = require("../model-config.js");

test("review verb resolves to the review role", () => {
  const r = resolveModel("/oc review\n\nYou are reviewing a pull request...");
  assert.strictEqual(r.role, "review");
  assert.strictEqual(r.model, ROLE_MODELS.review);
  assert.strictEqual(r.variant, variantFor(ROLE_MODELS.review));
});

test("coding verbs resolve to the coding role", () => {
  for (const body of [
    "/oc fix Address the review feedback.",
    "/oc investigate why the build fails",
    "/oc Please proceed with this task.",
    "/oc"
  ]) {
    assert.strictEqual(resolveModel(body).role, "coding", body.slice(0, 30));
  }
});

test("a body that merely mentions /oc review still codes", () => {
  // The exact misroute this module guards against: a fix prompt quoting a
  // review request must not flip the model.
  const body = "/oc fix The review asked for \\\"Verdict: request-changes\\\" on /oc review output; address it.";
  assert.strictEqual(resolveModel(body).role, "coding");
});

test("leading whitespace still matches the review verb", () => {
  assert.strictEqual(resolveModel("  /oc review\n\n...").role, "review");
});

test("an empty or missing body defaults to coding", () => {
  assert.strictEqual(resolveModel("").role, "coding");
  assert.strictEqual(resolveModel(undefined).role, "coding");
});

test("every role in the map resolves to a model and a variant", () => {
  for (const role of Object.keys(ROLE_MODELS)) {
    const r = modelFor(role);
    assert.ok(r.model, role + " has no model");
    // A variant is allowed to be the empty string: that means the endpoint
    // exposes no variant for the model and the run must be sent without one.
    assert.notStrictEqual(r.variant, undefined, role + " has no variant");
  }
});

test("the coding role runs inkling-2-small at its highest effort", () => {
  assert.strictEqual(modelFor("coding").model, "nvidia/thinkingmachines/inkling-2-small");
  assert.strictEqual(modelFor("coding").variant, "max");
  assert.strictEqual(variantFor("nvidia/thinkingmachines/inkling-2-small"), "max");
});

test("review and triage run particle-1 free at its highest effort", () => {
  for (const role of ["review", "triage"]) {
    assert.strictEqual(modelFor(role).model, "openrouter/particle-ai/particle-1:free", role);
    assert.strictEqual(modelFor(role).variant, "max", role);
  }
  assert.strictEqual(variantFor("openrouter/particle-ai/particle-1:free"), "max");
});

test("validation runs nemotron-3-ultra on the NVIDIA endpoint at max", () => {
  assert.strictEqual(modelFor("validation").model, "nvidia/nvidia/nemotron-3-ultra-550b-a55b");
  assert.strictEqual(modelFor("validation").variant, "max");
  assert.strictEqual(variantFor("nvidia/nvidia/nemotron-3-ultra-550b-a55b"), "max");
});

test("review and validation are different families, and coding differs from both", () => {
  const coding = modelFor("coding").model;
  const review = modelFor("review").model;
  const validation = modelFor("validation").model;
  assert.notStrictEqual(review, validation, "review and validation must not share a model");
  assert.notStrictEqual(coding, review, "coding must differ from the reviewer");
  assert.notStrictEqual(coding, validation, "coding must differ from the validator");
  for (const [a, b] of [[review, validation], [coding, review], [coding, validation]]) {
    for (const marker of ["particle-1", "nemotron", "inkling"]) {
      assert.ok(!(a.includes(marker) && b.includes(marker)), a + " and " + b + " share marker " + marker);
    }
  }
});

test("a model with no variants resolves to an empty variant, not the default", () => {
  // Verified against the live endpoint: every effort value is rejected as
  // "Variant unavailable" for mimo-v2.6-flash-free.
  assert.strictEqual(variantFor("opencode/mimo-v2.6-flash-free"), "");
});

test("models with an effort ladder keep a non-empty variant", () => {
  assert.strictEqual(variantFor("opencode/beam-free"), "max");
  assert.strictEqual(variantFor("opencode/deepseek-v4.1-flash-free"), "max");
  assert.strictEqual(variantFor("opencode/never-listed"), DEFAULT_VARIANT);
});

test("an unknown role throws rather than defaulting silently", () => {
  assert.throws(() => modelFor("does-not-exist"), /Unknown agent role/);
});

test("an unlisted model falls back to the default variant", () => {
  assert.strictEqual(variantFor("opencode/some-other-model"), DEFAULT_VARIANT);
  assert.strictEqual(variantFor(undefined), DEFAULT_VARIANT);
});

test("a listed model gets its own declared effort", () => {
  const known = Object.keys(MODEL_VARIANTS)[0];
  assert.strictEqual(variantFor(known), MODEL_VARIANTS[known]);
});

test("a MODEL override marker selects that model (second-opinion reviews)", () => {
  const r = resolveModel("/oc review\n\n<!-- MODEL: opencode/deepseek-v4.1-flash-free --> second opinion");
  assert.strictEqual(r.role, "override");
  assert.strictEqual(r.model, "opencode/deepseek-v4.1-flash-free");
  assert.strictEqual(r.variant, "max", "deepseek runs at its strongest effort");
});

test("a MODEL override for a coding trigger still overrides", () => {
  const r = resolveModel("/oc fix\n\n<!-- MODEL: opencode/beam-free --> try this one");
  assert.strictEqual(r.model, "opencode/beam-free");
  assert.strictEqual(r.variant, "max");
});

test("an unknown MODEL id is ignored, not honoured", () => {
  const r = resolveModel("/oc review\n\n<!-- MODEL: opencode/something-expensive -->");
  assert.strictEqual(r.role, "review", "falls back to the role default");
  assert.strictEqual(r.model, ROLE_MODELS.review);
});

test("no marker means the role default", () => {
  const r = resolveModel("/oc review\n\nordinary review");
  assert.strictEqual(r.model, ROLE_MODELS.review);
  assert.strictEqual(r.role, "review");
});

test("the validate verb resolves to the validation role", () => {
  const r = resolveModel("/oc validate\n\nYou are the live validation agent");
  assert.strictEqual(r.role, "validation");
  assert.strictEqual(r.model, ROLE_MODELS.validation);
  assert.strictEqual(r.variant, variantFor(ROLE_MODELS.validation));
});

test("a coding prompt that mentions validation still codes", () => {
  assert.strictEqual(resolveModel("/oc fix Address the live validation failure reported on the PR.").role, "coding");
});
