#!/usr/bin/env node
// Five-gate conditional auto-merge evaluator for upstream synchronization (R15, A23).
//
// Evaluates all five R15 gates:
//   Gate 1 (manifest):            No renames and no deletions across layered/duotone/line manifests
//                                 (additions and drawing/content modifications are allowed).
//   Gate 2 (parity):              Fidelity parity verification passed.
//   Gate 3 (build-and-tests):     All enabled KMP targets built and unit/render tests passed.
//   Gate 4 (public-api):          Only additive public API changes (no removed or modified
//                                 icon names, public symbols, parameters, or types).
//   Gate 5 (upstream-algorithms): None of the four ported upstream algorithm files
//                                 (`duotone.js`, `line.js`, `line-motion.js`, `color.js`) changed.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { checkUpstreamAlgoHashes } from '../../parity/src/upstream-algo-hash.mjs';
import { diffPublicApi, extractPublicApiSnapshot } from './public-api.mjs';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');
const DEFAULT_ALGO_LOCK = path.join(REPO_ROOT, 'tools', 'parity', 'upstream-algo-hashes.json');

const STYLES = ['layered', 'duotone', 'line'];

function asciiCompare(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

export function loadManifestsFromDir(manifestsDir) {
  const out = {};
  for (const style of STYLES) {
    const file = path.join(manifestsDir, `${style}.json`);
    if (!fs.existsSync(file)) {
      throw new Error(`Missing manifest file: ${file}`);
    }
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
    out[style] = [...(parsed.names || [])].sort(asciiCompare);
  }
  return out;
}

export function evaluateManifestGate(baselineManifests, candidateManifests) {
  const perStyle = {};
  const failures = [];
  let totalAdded = 0;
  let totalRemoved = 0;

  for (const style of STYLES) {
    const baseNames = [...(baselineManifests[style] || [])].sort(asciiCompare);
    const candNames = [...(candidateManifests[style] || [])].sort(asciiCompare);
    const baseSet = new Set(baseNames);
    const candSet = new Set(candNames);

    const added = candNames.filter((n) => !baseSet.has(n));
    const removed = baseNames.filter((n) => !candSet.has(n));
    totalAdded += added.length;
    totalRemoved += removed.length;

    perStyle[style] = {
      baselineCount: baseNames.length,
      candidateCount: candNames.length,
      added,
      removed,
    };

    if (removed.length > 0) {
      if (added.length > 0) {
        failures.push(
          `[${style}] Detected icon deletion/rename: removed [${removed.slice(0, 10).join(', ')}] while adding [${added.slice(0, 10).join(', ')}] (renames and deletions are breaking updates requiring manual review)`,
        );
      } else {
        failures.push(
          `[${style}] Detected deleted icon(s): [${removed.slice(0, 10).join(', ')}] (deletions are breaking updates requiring manual review)`,
        );
      }
    }
  }

  const passed = failures.length === 0;
  const summary = passed
    ? `Manifests OK: 0 deletions/renames (+${totalAdded} added; existing icon content modifications allowed)`
    : failures.join('; ');

  return {
    id: 1,
    name: 'manifest',
    passed,
    summary,
    details: { totalAdded, totalRemoved, perStyle, failures },
  };
}

export function evaluateParityGate(parity) {
  const passed = Boolean(parity?.passed);
  const summary = passed
    ? parity.details || 'All fidelity parity checks passed'
    : parity?.details || 'Fidelity parity check failed';
  return {
    id: 2,
    name: 'parity',
    passed,
    summary,
    details: parity || { passed: false },
  };
}

export function evaluateBuildGate(buildAndTests) {
  const passed = Boolean(buildAndTests?.passed);
  const summary = passed
    ? buildAndTests.details || 'All enabled targets compiled and tests passed'
    : buildAndTests?.details || 'Build or test suite failed';
  return {
    id: 3,
    name: 'build-and-tests',
    passed,
    summary,
    details: buildAndTests || { passed: false },
  };
}

export function evaluatePublicApiGate(baselineApi, candidateApi) {
  const diff = diffPublicApi(baselineApi, candidateApi);
  const passed = diff.ok;
  const summary = passed
    ? `Public API OK: 0 breaking changes (+${diff.addedCount} additive symbol(s))`
    : `Breaking public API change(s) (${diff.breakingCount}): ${diff.breaking.slice(0, 10).join('; ')}`;
  return {
    id: 4,
    name: 'public-api',
    passed,
    summary,
    details: diff,
  };
}

export function evaluateUpstreamAlgorithmsGate(upstreamRoot, algoLockFile = DEFAULT_ALGO_LOCK) {
  const check = checkUpstreamAlgoHashes(upstreamRoot, algoLockFile);
  const passed = Boolean(check.ok);
  const changedNames = (check.changed || []).map((p) => path.posix.basename(p));
  const summary = passed
    ? 'All 4 ported upstream algorithm files (color.js, duotone.js, line.js, line-motion.js) are unchanged'
    : check.reason ||
      `Ported upstream algorithm source file(s) changed: ${(check.changed || []).join(', ')} (${changedNames.join(', ')}) — manual algorithm audit required`;
  return {
    id: 5,
    name: 'upstream-algorithms',
    passed,
    summary,
    details: check,
  };
}

/**
 * Evaluates all five R15 conditional auto-merge gates and returns a complete decision record.
 */
export function evaluateSyncGates({
  baselineManifests,
  candidateManifests,
  parity,
  buildAndTests,
  baselineApi,
  candidateApi,
  upstreamRoot,
  algoLockFile = DEFAULT_ALGO_LOCK,
}) {
  const gates = [
    evaluateManifestGate(baselineManifests, candidateManifests),
    evaluateParityGate(parity),
    evaluateBuildGate(buildAndTests),
    evaluatePublicApiGate(baselineApi, candidateApi),
    evaluateUpstreamAlgorithmsGate(upstreamRoot, algoLockFile),
  ];

  const failedGates = gates.filter((g) => !g.passed);
  const autoMerge = failedGates.length === 0;
  const reasons = failedGates.map((g) => `Gate ${g.id} (${g.name}): ${g.summary}`);

  return {
    autoMerge,
    decision: autoMerge ? 'auto-merge' : 'manual-review',
    gates,
    failedGates: failedGates.map((g) => g.name),
    reasons,
  };
}

function parseBool(v) {
  return v === 'true' || v === '1' || v === true;
}

function parseCliArgs(argv) {
  const opts = {
    repoRoot: REPO_ROOT,
    upstreamRoot: null,
    baselineManifestsDir: null,
    candidateManifestsDir: null,
    baselineApiFile: null,
    candidateApiFile: null,
    algoLockFile: DEFAULT_ALGO_LOCK,
    parityPassed: false,
    parityDetails: null,
    buildPassed: false,
    buildDetails: null,
    jsonOut: null,
    reportOnly: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--repo' && i + 1 < argv.length) opts.repoRoot = path.resolve(argv[++i]);
    else if (arg === '--upstream' && i + 1 < argv.length) opts.upstreamRoot = path.resolve(argv[++i]);
    else if (arg === '--baseline-manifests' && i + 1 < argv.length) opts.baselineManifestsDir = path.resolve(argv[++i]);
    else if (arg === '--candidate-manifests' && i + 1 < argv.length) opts.candidateManifestsDir = path.resolve(argv[++i]);
    else if (arg === '--baseline-api' && i + 1 < argv.length) opts.baselineApiFile = path.resolve(argv[++i]);
    else if (arg === '--candidate-api' && i + 1 < argv.length) opts.candidateApiFile = path.resolve(argv[++i]);
    else if (arg === '--algo-lock' && i + 1 < argv.length) opts.algoLockFile = path.resolve(argv[++i]);
    else if (arg === '--parity-passed' && i + 1 < argv.length) opts.parityPassed = parseBool(argv[++i]);
    else if (arg === '--parity-details' && i + 1 < argv.length) opts.parityDetails = argv[++i];
    else if (arg === '--build-passed' && i + 1 < argv.length) opts.buildPassed = parseBool(argv[++i]);
    else if (arg === '--build-details' && i + 1 < argv.length) opts.buildDetails = argv[++i];
    else if (arg === '--json-out' && i + 1 < argv.length) opts.jsonOut = path.resolve(argv[++i]);
    else if (arg === '--report-only') opts.reportOnly = true;
    else throw new Error(`Unknown argument: ${arg}`);
  }
  if (!opts.upstreamRoot) opts.upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  if (!opts.candidateManifestsDir) opts.candidateManifestsDir = path.join(opts.repoRoot, 'tools', 'converter', 'manifests');
  if (!opts.baselineManifestsDir) opts.baselineManifestsDir = opts.candidateManifestsDir;
  return opts;
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('evaluate-gates.mjs')) {
  const opts = parseCliArgs(process.argv.slice(2));
  const baselineManifests = loadManifestsFromDir(opts.baselineManifestsDir);
  const candidateManifests = loadManifestsFromDir(opts.candidateManifestsDir);
  const candidateApi = opts.candidateApiFile
    ? JSON.parse(fs.readFileSync(opts.candidateApiFile, 'utf8'))
    : extractPublicApiSnapshot(opts.repoRoot);
  const baselineApi = opts.baselineApiFile
    ? JSON.parse(fs.readFileSync(opts.baselineApiFile, 'utf8'))
    : candidateApi;

  const result = evaluateSyncGates({
    baselineManifests,
    candidateManifests,
    parity: { passed: opts.parityPassed, details: opts.parityDetails },
    buildAndTests: { passed: opts.buildPassed, details: opts.buildDetails },
    baselineApi,
    candidateApi,
    upstreamRoot: opts.upstreamRoot,
    algoLockFile: opts.algoLockFile,
  });

  const compact = {
    autoMerge: result.autoMerge,
    decision: result.decision,
    failedGates: result.failedGates,
    reasons: result.reasons,
    gates: result.gates.map((g) => ({
      id: g.id,
      name: g.name,
      passed: g.passed,
      summary: g.summary,
    })),
  };

  if (opts.jsonOut) {
    fs.mkdirSync(path.dirname(opts.jsonOut), { recursive: true });
    fs.writeFileSync(opts.jsonOut, JSON.stringify(result, null, 2) + '\n', 'utf8');
  }
  console.log(JSON.stringify(compact, null, 2));

  if (!opts.reportOnly && !result.autoMerge) {
    process.exit(1);
  }
}
