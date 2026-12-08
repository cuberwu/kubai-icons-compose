#!/usr/bin/env node
// Controlled negative verification for A22:
// Intentionally corrupts one generated icon's geometry data, runs the real parity tool,
// verifies that parity FAILS, names the corrupted icon in the report, and writes a valid diff PNG,
// then unconditionally restores the generated file byte-for-byte.

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');

const TARGET_ICON = 'bell-plus';
const TARGET_KT = path.join(
  REPO_ROOT,
  'kubai-icons-duotone',
  'src',
  'commonMain',
  'kotlin',
  'io',
  'github',
  'cuberwu',
  'kubai',
  'icons',
  'duotone',
  'generated',
  'BellPlus.kt',
);
const OUT_DIR = path.join(REPO_ROOT, 'tools', 'parity', 'out', 'a22-fault-injection');

const original = fs.readFileSync(TARGET_KT, 'utf8');
let restored = false;

function restore() {
  if (!restored) {
    fs.writeFileSync(TARGET_KT, original, 'utf8');
    restored = true;
  }
}

try {
  // Corrupt the bell body path visibly (replace first M3 10.5 with M8 10.5)
  assert.ok(original.includes('M3 10.5'), 'Expected target path substring in BellPlus.kt');
  const corrupted = original.replace('M3 10.5', 'M8 10.5');
  fs.writeFileSync(TARGET_KT, corrupted, 'utf8');

  const run = spawnSync(
    process.execPath,
    [
      path.join(__dirname, 'cli.mjs'),
      '--style', 'duotone',
      '--icons', TARGET_ICON,
      '--out', OUT_DIR,
    ],
    { cwd: REPO_ROOT, encoding: 'utf8' },
  );

  // Restore immediately before assertions so any failure still leaves worktree clean
  restore();

  assert.notEqual(run.status, 0, 'Expected parity check to FAIL on corrupted icon, but it exited with 0');

  const reportPath = path.join(OUT_DIR, 'report.json');
  assert.ok(fs.existsSync(reportPath), `Expected report.json at ${reportPath}`);
  const report = JSON.parse(fs.readFileSync(reportPath, 'utf8'));

  assert.equal(report.failed, 1, `Expected 1 failure in report, got ${report.failed}`);
  assert.equal(report.failures[0].icon, TARGET_ICON, `Expected report to name '${TARGET_ICON}'`);
  assert.ok(report.failures[0].diffImage, 'Expected diffImage path in report');

  const diffAbsPath = path.join(REPO_ROOT, report.failures[0].diffImage);
  assert.ok(fs.existsSync(diffAbsPath), `Expected diff PNG to exist at ${diffAbsPath}`);
  const diffBytes = fs.readFileSync(diffAbsPath);
  assert.ok(diffBytes.length > 200, `Expected non-empty diff PNG, got ${diffBytes.length} bytes`);
  assert.equal(diffBytes[0], 0x89);
  assert.equal(diffBytes[1], 0x50);
  assert.equal(diffBytes[2], 0x4e);
  assert.equal(diffBytes[3], 0x47);

  console.log(JSON.stringify({
    id: 'A22',
    passed: true,
    corruptedIcon: TARGET_ICON,
    parityExitCode: run.status,
    reportedFailure: report.failures[0],
    diffPngBytes: diffBytes.length,
    restoredCleanly: fs.readFileSync(TARGET_KT, 'utf8') === original,
  }, null, 2));
} finally {
  restore();
}
