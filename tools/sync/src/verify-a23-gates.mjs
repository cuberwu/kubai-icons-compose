#!/usr/bin/env node
// Local five-gate verification simulator for A23 & R15.
//
// Runs real, isolated simulations against temporary sandboxes (leaving the repo 100% clean)
// using the real converter (`generateDuotone`), real public API extractor (`extractPublicApiSnapshot`),
// real upstream algorithm hash checker (`checkUpstreamAlgoHashes`), and real 5-gate evaluator:
//
//   Scenario 1: Upstream unchanged                                -> ALL 5 gates PASS, autoMerge: true
//   Scenario 2: Add a new icon                                    -> ALL 5 gates PASS, autoMerge: true
//   Scenario 3: Modify an existing icon's drawing (same name)     -> ALL 5 gates PASS, autoMerge: true
//   Scenario 4: Rename an icon                                    -> FAILS Gate 1 + Gate 4, autoMerge: false
//   Scenario 5: Delete an icon                                    -> FAILS Gate 1 + Gate 4, autoMerge: false
//   Scenario 6a-d: Modify EACH of duotone.js, line.js,
//                  line-motion.js, color.js individually          -> FAILS Gate 5 naming file, autoMerge: false
//   Scenario 7: Breaking public API change on KubaiIcon           -> FAILS Gate 4 naming param, autoMerge: false
//   Scenario 8: Parity check failure                              -> FAILS Gate 2, autoMerge: false
//   Scenario 9: Build / test failure                              -> FAILS Gate 3, autoMerge: false

import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { generateDuotone } from '../../converter/src/generators/duotone.mjs';
import { PORTED_ALGO_FILES } from '../../parity/src/upstream-algo-hash.mjs';
import { extractPublicApiSnapshot } from './public-api.mjs';
import { evaluateSyncGates, loadManifestsFromDir } from './evaluate-gates.mjs';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');
const UPSTREAM_ROOT = path.join(REPO_ROOT, 'upstream', 'kubai-icons');
const MANIFESTS_DIR = path.join(REPO_ROOT, 'tools', 'converter', 'manifests');
const ALGO_LOCK_FILE = path.join(REPO_ROOT, 'tools', 'parity', 'upstream-algo-hashes.json');

function copyDir(src, dst) {
  fs.mkdirSync(dst, { recursive: true });
  for (const entry of fs.readdirSync(src, { withFileTypes: true })) {
    const s = path.join(src, entry.name);
    const d = path.join(dst, entry.name);
    if (entry.isDirectory()) copyDir(s, d);
    else if (entry.isFile()) fs.copyFileSync(s, d);
  }
}

function sha256File(filePath) {
  return crypto.createHash('sha256').update(fs.readFileSync(filePath)).digest('hex');
}

function createSandbox(tmpBase, name) {
  const root = path.join(tmpBase, name);
  const upstream = path.join(root, 'upstream');
  const repo = path.join(root, 'repo');

  // Copy ONLY MIT-licensed directories needed for simulation (`packages`, `badges`, `icons-duotone`)
  copyDir(path.join(UPSTREAM_ROOT, 'packages'), path.join(upstream, 'packages'));
  copyDir(path.join(UPSTREAM_ROOT, 'badges'), path.join(upstream, 'badges'));
  copyDir(path.join(UPSTREAM_ROOT, 'icons-duotone'), path.join(upstream, 'icons-duotone'));
  fs.writeFileSync(path.join(upstream, 'package.json'), '{"type":"module"}\n', 'utf8');

  // Copy core commonMain Kotlin sources into sandbox repo
  copyDir(
    path.join(REPO_ROOT, 'kubai-icons-core', 'src', 'commonMain'),
    path.join(repo, 'kubai-icons-core', 'src', 'commonMain'),
  );
  fs.mkdirSync(path.join(repo, 'tools', 'converter', 'manifests'), { recursive: true });
  return { root, upstream, repo };
}

function extractSandboxApi(sandboxRepo) {
  return extractPublicApiSnapshot(REPO_ROOT, {
    core: path.join(sandboxRepo, 'kubai-icons-core'),
    duotone: path.join(sandboxRepo, 'kubai-icons-duotone'),
    layered: path.join(REPO_ROOT, 'kubai-icons-layered'),
    line: path.join(REPO_ROOT, 'kubai-icons-line'),
  });
}

async function main() {
  const baselineManifests = loadManifestsFromDir(MANIFESTS_DIR);
  const baselineApi = extractPublicApiSnapshot(REPO_ROOT);

  const tmpBase = fs.mkdtempSync(path.join(os.tmpdir(), 'kubai-sync-a23-'));
  const scenarioReports = [];

  try {
    // -------------------------------------------------------------------------
    // Scenario 1: Upstream unchanged -> ALL 5 gates PASS, autoMerge = true
    // -------------------------------------------------------------------------
    {
      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests: baselineManifests,
        parity: { passed: true, details: 'Full parity passed across all styles' },
        buildAndTests: { passed: true, details: 'Android & Desktop builds and tests passed' },
        baselineApi,
        candidateApi: baselineApi,
        upstreamRoot: UPSTREAM_ROOT,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, true, 'Scenario 1 should allow auto-merge');
      assert.equal(decision.decision, 'auto-merge');
      assert.equal(decision.failedGates.length, 0);
      scenarioReports.push({
        scenario: '1. Upstream unchanged',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Add a new icon -> ALL 5 gates PASS, autoMerge = true
    // -------------------------------------------------------------------------
    {
      const sb = createSandbox(tmpBase, 's2-add-icon');
      const newIconName = 'kubai-sync-demo-added';
      fs.writeFileSync(
        path.join(sb.upstream, 'icons-duotone', `${newIconName}.json`),
        JSON.stringify({
          name: newIconName,
          key: 'square',
          layers: [
            { n: '0', d: 'M3 3H13V13H3Z', tone: 'b', part: '#0' },
            { n: '1', d: 'M6 8L8 10L11 6', sw: 1.5, part: '#1' },
          ],
          moves: { all: { y: [-1, 0] } },
        }),
        'utf8',
      );
      const gen = await generateDuotone({ upstreamRoot: sb.upstream, repoRoot: sb.repo });
      const candidateManifests = { ...baselineManifests, duotone: gen.names };
      const candidateApi = extractSandboxApi(sb.repo);

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests,
        parity: { passed: true, details: 'Parity passed including newly added icon' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi,
        upstreamRoot: sb.upstream,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, true, `Scenario 2 should allow auto-merge, got: ${decision.reasons.join('; ')}`);
      assert.equal(decision.gates[0].details.perStyle.duotone.added.includes(newIconName), true);
      assert.equal(decision.gates[3].details.addedCount, 1);
      scenarioReports.push({
        scenario: '2. Add a new icon (kubai-sync-demo-added)',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        addedManifestIcons: decision.gates[0].details.perStyle.duotone.added,
        addedPublicApiCount: decision.gates[3].details.addedCount,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 3: Modify an existing icon's drawing (same name) -> ALL 5 PASS, autoMerge = true
    // -------------------------------------------------------------------------
    {
      const sb = createSandbox(tmpBase, 's3-modify-drawing');
      const bellJsonPath = path.join(sb.upstream, 'icons-duotone', 'bell.json');
      const bell = JSON.parse(fs.readFileSync(bellJsonPath, 'utf8'));
      bell.layers[0].d = 'M3.25 10.5V8a4.75 4.75 0 0 1 9.5 0V10.5Z';
      fs.writeFileSync(bellJsonPath, JSON.stringify(bell), 'utf8');

      const gen = await generateDuotone({ upstreamRoot: sb.upstream, repoRoot: sb.repo });
      const origBellKt = path.join(
        REPO_ROOT, 'kubai-icons-duotone', 'src', 'commonMain', 'kotlin',
        'io', 'github', 'cuberwu', 'kubai', 'icons', 'duotone', 'generated', 'Bell.kt',
      );
      const newBellKt = path.join(gen.outDir, 'Bell.kt');
      assert.notEqual(sha256File(origBellKt), sha256File(newBellKt), 'Expected modified drawing to change Bell.kt bytes');

      const candidateManifests = { ...baselineManifests, duotone: gen.names };
      const candidateApi = extractSandboxApi(sb.repo);

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests,
        parity: { passed: true, details: 'Parity passed for updated bell drawing' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi,
        upstreamRoot: sb.upstream,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, true, `Scenario 3 should allow auto-merge, got: ${decision.reasons.join('; ')}`);
      scenarioReports.push({
        scenario: '3. Modify an existing icon drawing (bell)',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        generatedKtChanged: true,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 4: Rename an icon -> FAILS Gate 1 & Gate 4, autoMerge = false
    // -------------------------------------------------------------------------
    {
      const sb = createSandbox(tmpBase, 's4-rename-icon');
      const oldPath = path.join(sb.upstream, 'icons-duotone', 'bell.json');
      const bell = JSON.parse(fs.readFileSync(oldPath, 'utf8'));
      bell.name = 'bell-renamed';
      fs.unlinkSync(oldPath);
      fs.writeFileSync(path.join(sb.upstream, 'icons-duotone', 'bell-renamed.json'), JSON.stringify(bell), 'utf8');

      const gen = await generateDuotone({ upstreamRoot: sb.upstream, repoRoot: sb.repo });
      const candidateManifests = { ...baselineManifests, duotone: gen.names };
      const candidateApi = extractSandboxApi(sb.repo);

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests,
        parity: { passed: true, details: 'Parity passed' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi,
        upstreamRoot: sb.upstream,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, 'Scenario 4 (rename) MUST block auto-merge');
      assert.equal(decision.decision, 'manual-review');
      assert.ok(decision.failedGates.includes('manifest'), 'Scenario 4 MUST fail Gate 1 (manifest)');
      assert.ok(decision.failedGates.includes('public-api'), 'Scenario 4 MUST fail Gate 4 (public-api)');
      assert.ok(decision.reasons.some((r) => r.includes('bell')), 'Scenario 4 reason must identify renamed icon bell');
      scenarioReports.push({
        scenario: '4. Rename an icon (bell -> bell-renamed)',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 5: Delete an icon -> FAILS Gate 1 & Gate 4, autoMerge = false
    // -------------------------------------------------------------------------
    {
      const sb = createSandbox(tmpBase, 's5-delete-icon');
      fs.unlinkSync(path.join(sb.upstream, 'icons-duotone', 'abacus.json'));

      const gen = await generateDuotone({ upstreamRoot: sb.upstream, repoRoot: sb.repo });
      const candidateManifests = { ...baselineManifests, duotone: gen.names };
      const candidateApi = extractSandboxApi(sb.repo);

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests,
        parity: { passed: true, details: 'Parity passed' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi,
        upstreamRoot: sb.upstream,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, 'Scenario 5 (delete) MUST block auto-merge');
      assert.equal(decision.decision, 'manual-review');
      assert.ok(decision.failedGates.includes('manifest'), 'Scenario 5 MUST fail Gate 1 (manifest)');
      assert.ok(decision.failedGates.includes('public-api'), 'Scenario 5 MUST fail Gate 4 (public-api)');
      assert.ok(decision.reasons.some((r) => r.includes('abacus')), 'Scenario 5 reason must identify deleted icon abacus');
      scenarioReports.push({
        scenario: '5. Delete an icon (abacus)',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 6a–6d: Modify EACH of the 4 ported upstream algorithm files individually
    // (`color.js`, `duotone.js`, `line.js`, `line-motion.js`) -> FAILS Gate 5, autoMerge = false
    // -------------------------------------------------------------------------
    for (const relAlgoPath of PORTED_ALGO_FILES) {
      const baseName = path.posix.basename(relAlgoPath);
      const sb = createSandbox(tmpBase, `s6-algo-${baseName.replace(/[^a-z0-9]/gi, '-')}`);
      const targetFile = path.join(sb.upstream, ...relAlgoPath.split('/'));
      fs.appendFileSync(targetFile, '\n// simulated upstream algorithm modification\n', 'utf8');

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests: baselineManifests,
        parity: { passed: true, details: 'Parity passed' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi: baselineApi,
        upstreamRoot: sb.upstream,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, `Scenario 6 (${baseName}) MUST block auto-merge`);
      assert.equal(decision.decision, 'manual-review');
      assert.deepEqual(decision.failedGates, ['upstream-algorithms'], `Scenario 6 (${baseName}) should fail ONLY Gate 5`);
      assert.ok(
        decision.reasons.some((r) => r.includes(baseName)),
        `Scenario 6 (${baseName}) reason must name ${baseName}, got: ${decision.reasons.join('; ')}`,
      );
      scenarioReports.push({
        scenario: `6. Modify upstream algorithm file (${baseName})`,
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 7: Breaking public API change on KubaiIcon -> FAILS Gate 4, autoMerge = false
    // -------------------------------------------------------------------------
    {
      const sb = createSandbox(tmpBase, 's7-breaking-api');
      const kubaiIconPath = path.join(
        sb.repo, 'kubai-icons-core', 'src', 'commonMain', 'kotlin',
        'io', 'github', 'cuberwu', 'kubai', 'icons', 'KubaiIcon.kt',
      );
      const orig = fs.readFileSync(kubaiIconPath, 'utf8');
      const mutated = orig.replace('strokeWidth: Float = 2f,', 'strokeWidth: Double = 2.0,');
      assert.notEqual(orig, mutated, 'Expected strokeWidth parameter in KubaiIcon.kt');
      fs.writeFileSync(kubaiIconPath, mutated, 'utf8');

      const candidateApi = extractPublicApiSnapshot(REPO_ROOT, {
        core: path.join(sb.repo, 'kubai-icons-core'),
        duotone: path.join(REPO_ROOT, 'kubai-icons-duotone'),
        layered: path.join(REPO_ROOT, 'kubai-icons-layered'),
        line: path.join(REPO_ROOT, 'kubai-icons-line'),
      });

      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests: baselineManifests,
        parity: { passed: true, details: 'Parity passed' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi,
        upstreamRoot: UPSTREAM_ROOT,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, 'Scenario 7 (breaking API) MUST block auto-merge');
      assert.deepEqual(decision.failedGates, ['public-api'], 'Scenario 7 should fail ONLY Gate 4');
      assert.ok(
        decision.reasons.some((r) => r.includes('KubaiIcon') && r.includes('strokeWidth')),
        `Scenario 7 reason must name KubaiIcon and strokeWidth, got: ${decision.reasons.join('; ')}`,
      );
      scenarioReports.push({
        scenario: '7. Breaking public API change (KubaiIcon.strokeWidth Float -> Double)',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 8: Fidelity parity failure -> FAILS Gate 2, autoMerge = false
    // -------------------------------------------------------------------------
    {
      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests: baselineManifests,
        parity: { passed: false, details: 'Parity failed on layered:folder (hardMismatchPixels=12)' },
        buildAndTests: { passed: true, details: 'Build & tests passed' },
        baselineApi,
        candidateApi: baselineApi,
        upstreamRoot: UPSTREAM_ROOT,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, 'Scenario 8 (parity fail) MUST block auto-merge');
      assert.deepEqual(decision.failedGates, ['parity']);
      scenarioReports.push({
        scenario: '8. Fidelity parity failure',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    // -------------------------------------------------------------------------
    // Scenario 9: Build or test failure -> FAILS Gate 3, autoMerge = false
    // -------------------------------------------------------------------------
    {
      const decision = evaluateSyncGates({
        baselineManifests,
        candidateManifests: baselineManifests,
        parity: { passed: true, details: 'Parity passed' },
        buildAndTests: { passed: false, details: ':kubai-icons-core:testDebugUnitTest failed' },
        baselineApi,
        candidateApi: baselineApi,
        upstreamRoot: UPSTREAM_ROOT,
        algoLockFile: ALGO_LOCK_FILE,
      });
      assert.equal(decision.autoMerge, false, 'Scenario 9 (build fail) MUST block auto-merge');
      assert.deepEqual(decision.failedGates, ['build-and-tests']);
      scenarioReports.push({
        scenario: '9. Build / test failure',
        decision: decision.decision,
        autoMerge: decision.autoMerge,
        failedGates: decision.failedGates,
        reasons: decision.reasons,
      });
    }

    console.log(
      JSON.stringify(
        {
          id: 'A23',
          passed: true,
          scenariosVerified: scenarioReports.length,
          baselineSurface: {
            corePublicSymbols: baselineApi.coreCount,
            icons: baselineApi.iconCounts,
          },
          scenarios: scenarioReports,
        },
        null,
        2,
      ),
    );
  } finally {
    fs.rmSync(tmpBase, { recursive: true, force: true });
  }
}

main().catch((err) => {
  console.error(`[A23] FAILED: ${err.stack || err.message}`);
  process.exit(1);
});
