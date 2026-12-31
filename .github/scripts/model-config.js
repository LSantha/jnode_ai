/*
 * Model selection for the agent runs, in one place.
 *
 * Two axes are recorded per run: the model, and its reasoning-effort variant
 * ("effort"). Both live here rather than in workflow literals because they
 * drift: the runner writes the model into every Assisted-by/Reviewed-by
 * trailer, and an effort that is wrong for a model silently under-runs it
 * (OpenCode's variant is per-model: "max"/"xhigh" exist on some providers and
 * are ignored or rejected on others). The session archaeology store records
 * model+variant per session, so whatever is chosen here is what the history
 * shows later.
 *
 * This module is the whole edit surface: swapping the review model, or
 * correcting an effort, is a map entry - not a workflow edit.
 *
 * Editing rules:
 *   - ROLE_MODELS: which model runs which role. Adding a role means the caller
 *     asks for it (opencode.yml resolves by verb; triage.yml asks for its own).
 *   - MODEL_VARIANTS: the effort each model wants. Only list a model when its
 *     preference differs from DEFAULT_VARIANT, so there is no dead entry to
 *     maintain. An unlisted model keeps the default rather than failing the
 *     job on a typo here. An entry whose value is the EMPTY STRING means the
 *     endpoint exposes no variant for that model at all: the run must be sent
 *     without one, because every value the endpoint accepts for other models is
 *     rejected as "Variant unavailable" for it. Verified against the live
 *     endpoint 2026-12-02: opencode/mimo-v2.6-flash-free rejects none, low,
 *     medium, minimal, xhigh, max and thinking.
 */
'use strict';

// Effort per model, at the strongest variant the endpoint reports for each one
// (owner decision 2026-11-07: max wherever the model offers it, deepseek
// included). OpenCode's accepted set is provider-dependent, so the record is
// per model rather than one global value.
const MODEL_VARIANTS = {
  "opencode/mimo-v2.6-flash-free": "",
  "opencode/beam-free": "max",
  "opencode/deepseek-v4.1-flash-free": "max",
  "opencode/muse-ember-1.1-free": "max",
  "opencode/crux-alpha-free": "max",
  "opencode/iceman-free": "",
  "nvidia/thinkingmachines/inkling-2-small": "max",
  "nvidia/nvidia/nemotron-3-ultra-550b-a55b": "high",
  "openrouter/particle-ai/particle-1:free": "max"
};

const DEFAULT_VARIANT = "high";

// Role = what the run is for. The verb in the trigger comment picks the role
// (see resolveModel); triage.yml asks for its own by name.
//
// coding is the workhorse: every ticket's DEV turn and every /oc fix, and the
// review role is deliberately a different model, so the work is checked by
// something other than what wrote it. History of this slot, newest first:
//   - inkling-2-small at max (2026-12-31, again): deepseek hit its free limit,
//     so coding was retried on the NVIDIA endpoint (commit 9b30d33). The
//     successful CI runs on this model are what keep it runner-reachable.
//   - deepseek-v4.1-flash-free at max (from 2026-12-31, again): the primary
//     implementer choice from the opencode menu - newest free model with a
//     full effort ladder, the known-good runner-reachable fallback, and a
//     different family from the particle-1 checker. It carried #1056 to
//     merge. The checker roles run particle-1 (free) via OpenRouter, so
//     writer and checker remain different families.
//   - inkling-2-small at max (2026-12-31, intermittent): the NVIDIA endpoint
//     model (NVIDIA_API_KEY is exported to the agent workflows). Probed
//     locally fast and correct and carried #1057 to merge, but subsequent
//     CI DEV runs failed with NVIDIA HTTP 404 "Function '<uuid>': Not found
//     for account ..." so coding fell back to deepseek; kept in the
//     override set for when the NVIDIA endpoint recovers.
//   - iceman-free (2026-12-31, stopgap): the stealth opencode model, no
//     variant on the endpoint (listed with an empty variant so the run is
//     sent without one). Ran #1055 to PR #1061 while the free quota was dry;
//     kept as an allowed override and as the quota-independent fallback.
//   - crux-alpha-free at max (2026-12-31, not deployable from CI): geo-blocked
//     on the GitHub runner with 403 "not available in your country".
//   - deepseek-v4.1-flash-free at max (2026-12-31, free-limit): fell over
//     immediately with provider.free-limit, hence the temporary iceman stopgap.
//   - crux-alpha-free at max (2026-12-31, not deployable from CI): geo-blocked
//     on the GitHub runner with 403 "not available in your country".
//   - muse-ember-1.1-free at max (from 2026-12-28): the free Muse Ember 1.1 on
//     the opencode provider, at the highest effort level its endpoint offers
//     (probed live: minimal/low/medium/high/xhigh/max are accepted, bogus and
//     thinking are rejected as "Variant unavailable"; max is the ladder top,
//     matching the owner's "max wherever the model offers it" rule).
//   - mimo-v2.6-flash-free (2026-12-02 to 2026-12-28): the maintainer's pick,
//     replacing beam. It exposes NO variant on the endpoint (verified: none/low/medium/
//     minimal/xhigh/max/thinking are all rejected as "Variant unavailable"), so
//     it is listed with an empty variant value and runs without one - do not
//     give it an effort entry. Free, 200k context, 32k output, multimodal
//     coding positioning; still no effort control, which is the main loss
//     against beam's low..max ladder.
//   - beam-free at max (2026-11-20 to 2026-12-02): a coding-focused 501B sparse MoE
//     (23B active) with a 1M context and an effort ladder to max. Promoted
//     when inkling-2-small-free was marked deprecated and the endpoint began
//     answering "Model unavailable" - the role would have failed every DEV
//     turn. Chosen over the other active free models on status, coding and
//     agentic positioning, structured output, and the fastest pass of a
//     multi-file tool-use probe.
//   - inkling-2-small-free at max (2026-11-09 to 2026-11-20, the second JFAT
//     round): promoted out of the review slot at the maintainer's request. It
//     earned coding on the review slot's own terms - five rounds on the #851
//     robustness ticket, and it caught what the coder missed (#847's boundary
//     regression at clidx == chainSize, #849's read-only HFS+ break, and a
//     half-done formatter fix on #873 whose serial was still arbitrary). The
//     same reads the disk and checks the claim, which is what a JFAT fix needs.
//     Retired only because the provider deprecated it, not on merit.
//   - crouton-alpha-free at max (from 2026-11-06 21:45): free, six-level effort
//     ladder (minimal..max). Carried every DEV turn of the first JFAT batch
//     (#841, #845, #847, #849, #853, #861, #865, #869, #873) and lost the slot
//     by comparison, not by failure.
//   - pulse-alpha-free at max (19:28-21:40 same day): one strong outing - the
//     #834 MBR test, plus the #837 JFAT deep review that survived an
//     independent validity round - then the provider returned "Upstream request
//     failed: Model is unavailable" and burned three DEV retries on #838.
//   - deepseek-v4.1-flash-free: carried the role all session before that, and
//     is the known-good fallback.
//
// review, triage and validation run nvidia/nvidia/nemotron-3-ultra-550b-a55b
// at high (from 2026-12-31, cd28e0aa/9e3ca310/3cd88fc1), after
// openrouter/particle-ai/particle-1:free exhausted the OpenRouter free-tier
// daily quota (HTTP 429) and blocked the review phase. Reached through the
// NVIDIA endpoint, so they share the NVIDIA quota but no longer share the
// opencode/openrouter free limits; coding stays on inkling-2-small. #1068
// called for an independent family for validation - the reviewer and the
// validator are currently the same model, so the second-checker independence
// #1068 wants is NOT provided; tracked there. Live-probed on the NVIDIA
// endpoint 2026-12-31: the model is listed for this account and answers at
// both high and max effort; high is what shipped (cd28e0aa), although the
// standing "max wherever the model offers it" rule would put it at max (PR
// #1074 live probe confirmed max is accepted too).
//
// review ran deepseek-v4.1-flash-free at max (2026-11-09 to 2026-12-31), back in the
// slot it held before inkling, at the maintainer's request for the second JFAT
// round. The independence the slot exists for is preserved: mimo writes,
// deepseek checks. Two consequences worth knowing, both benign:
//   - review and triage are now the same model, so the reviewer is no longer a
//     third family independent of the triager - only of the writer.
//   - deepseek's quota was the single point of failure for every review round
//     before inkling. If it 402s again, the per-run <!-- MODEL: --> override
//     below posts a review on another known model without editing this file,
//     so a quota wall now costs a session, not the pipeline.
const ROLE_MODELS = {
  coding: "nvidia/thinkingmachines/inkling-2-small",
  review: "nvidia/nvidia/nemotron-3-ultra-550b-a55b",
  triage: "nvidia/nvidia/nemotron-3-ultra-550b-a55b",
  // Live validation runs after review approval on tickets that need a real
  // boot/QEMU proof. Same model as review (both Nemotron at high): an
  // independent checker, not the writer. #1068 called for a second family
  // here; the particle-1 quota wall forced review, triage and validation
  // onto one family - the independence #1068 wants is tracked there.
  validation: "nvidia/nvidia/nemotron-3-ultra-550b-a55b"
};

// variantFor must distinguish "not listed" (take the default) from "listed with
// an empty value" (the model has no variant; send none). A plain || would turn
// the empty entry into the default and fail the run, which is exactly the bug
// this map shape exists to prevent.
function variantFor(model) {
  if (Object.prototype.hasOwnProperty.call(MODEL_VARIANTS, model)) {
    return MODEL_VARIANTS[model];
  }
  return DEFAULT_VARIANT;
}

function modelFor(role) {
  var model = ROLE_MODELS[role];
  if (!model) {
    throw new Error("Unknown agent role: " + role);
  }
  return { role: role, model: model, variant: variantFor(model) };
}

// Review and validate are the verbs that change the model (coding is the
// fallback). Match them the way the
// workflow's own trigger gate matches a verb: anchored at the start of the
// body. A "/oc fix" prompt that quotes "/oc review" must still run the coding
// model - a contains() match would flip the model on any body that merely
// mentions a review (the multi-line /run body already showed how a loose verb
// match silently misroutes a trigger).
var REVIEW_RE = /^\s*\/oc\s+review\b/;
var VALIDATE_RE = /^\s*\/oc\s+validate\b/;

// Per-run model override, for second-opinion reviews. A comment carrying
// <!-- MODEL: opencode/deepseek-v4.1-flash-free --> runs that model instead of
// the role's default - so the same PR can be reviewed by two different models
// (the batch compares their verdicts) without touching the pipeline: the
// normal round still runs on the role's model, and the override comment is an
// ordinary /oc review trigger the job already accepts.
//
// The allowed set is every model this map knows (the roles' models and the
// variant entries). An unknown id is ignored rather than honoured, so a stray
// or injected marker cannot point an agent run at an arbitrary or expensive
// model - it just falls back to the role default.
var MODEL_OVERRIDE_RE = /<!--\s*MODEL:\s*([A-Za-z0-9._:\/-]+)\s*-->/;

function allowedModels() {
  var set = {};
  var roles = ROLE_MODELS;
  for (var r in roles) {
    if (Object.prototype.hasOwnProperty.call(roles, r)) set[roles[r]] = true;
  }
  for (var m in MODEL_VARIANTS) {
    if (Object.prototype.hasOwnProperty.call(MODEL_VARIANTS, m)) set[m] = true;
  }
  return set;
}

function resolveModel(commentBody) {
  var body = commentBody || "";
  var m = body.match(MODEL_OVERRIDE_RE);
  if (m && allowedModels()[m[1]]) {
    return { role: "override", model: m[1], variant: variantFor(m[1]) };
  }
  if (VALIDATE_RE.test(body)) {
    return modelFor("validation");
  }
  return modelFor(REVIEW_RE.test(body) ? "review" : "coding");
}

module.exports = {
  MODEL_VARIANTS: MODEL_VARIANTS,
  DEFAULT_VARIANT: DEFAULT_VARIANT,
  ROLE_MODELS: ROLE_MODELS,
  variantFor: variantFor,
  modelFor: modelFor,
  resolveModel: resolveModel
};
