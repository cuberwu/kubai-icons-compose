#!/usr/bin/env node
// Determinism verification script for A4:
// 1. Deletes all three generated data directories (`duotone`, `line`, `layered`).
// 2. Re-runs `tools/converter/src/cli.mjs` -> captures SHA-256 of every generated file (Run 1).
// 3. Re-runs `tools/converter/src/cli.mjs` a second time -> captures SHA-256 of every generated file (Run 2).
// 4. Verifies Run 1 and Run 2 are byte-for-byte identical across all generated files and manifests.
// 5. Optionally verifies `git diff` over generated directories is empty when `--check-git-diff` is passed.
//
// With `--against-existing` the files already on disk stand in for Run 1: they are hashed,
// deleted, and regenerated once. A match proves the converter reproduces them byte for byte
// in half the time. In CI the existing files are the committed ones; in the upstream sync
// they are the output of the generation step that just ran.

import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { REPO_ROOT, rel, walkFiles } from './common.mjs';

const GENERATED_DIRS = [
  path.join(REPO_ROOT, 'kubai-icons-duotone', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'duotone', 'generated'),
  path.join(REPO_ROOT, 'kubai-icons-line', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'line', 'generated'),
  path.join(REPO_ROOT, 'kubai-icons-layered', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'layered', 'generated'),
];
const GENERATED_CATALOG_FILES = [
  path.join(REPO_ROOT, 'kubai-icons-duotone', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'duotone', 'KubaiDuotoneCatalog.kt'),
  path.join(REPO_ROOT, 'kubai-icons-line', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'line', 'KubaiLineCatalog.kt'),
  path.join(REPO_ROOT, 'kubai-icons-layered', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'layered', 'KubaiLayeredCatalog.kt'),
];
const MANIFEST_DIR = path.join(REPO_ROOT, 'tools', 'converter', 'manifests');
const REPORTS_DIR = path.join(REPO_ROOT, 'tools', 'converter', 'reports');
const CONVERTER_CLI = path.join(REPO_ROOT, 'tools', 'converter', 'src', 'cli.mjs');

function hashSnapshot(dirs, extraFiles = []) {
  const map = new Map();
  for (const dir of dirs) {
    for (const file of walkFiles(dir, { excludeDirs: new Set() })) {
      const data = fs.readFileSync(file);
      const sha = crypto.createHash('sha256').update(data).digest('hex');
      map.set(rel(file, REPO_ROOT), { sha, bytes: data.length });
    }
  }
  for (const file of extraFiles) {
    if (!fs.existsSync(file)) continue;
    const data = fs.readFileSync(file);
    const sha = crypto.createHash('sha256').update(data).digest('hex');
    map.set(rel(file, REPO_ROOT), { sha, bytes: data.length });
  }
  return map;
}

function runConverter() {
  execFileSync(process.execPath, [CONVERTER_CLI], { cwd: REPO_ROOT, stdio: 'inherit' });
}

function main() {
  const checkGitDiff = process.argv.includes('--check-git-diff');
  const againstExisting = process.argv.includes('--against-existing');
  const snapshot = () => hashSnapshot([...GENERATED_DIRS, MANIFEST_DIR, REPORTS_DIR], GENERATED_CATALOG_FILES);
  const existing = againstExisting ? snapshot() : null;

  // Step 1: Delete all three generated directories, catalog files, manifests, and recording reports
  for (const dir of [...GENERATED_DIRS, MANIFEST_DIR, REPORTS_DIR]) {
    fs.rmSync(dir, { recursive: true, force: true });
  }
  for (const file of GENERATED_CATALOG_FILES) {
    fs.rmSync(file, { force: true });
  }

  // Step 2: Run 1 (or the files that were already there)
  if (!existing) runConverter();
  const snap1 = existing ?? snapshot();

  // Step 3: Run 2
  runConverter();
  const snap2 = snapshot();

  // Step 4: Compare Run 1 vs Run 2 byte-for-byte
  const diffs = [];
  if (snap1.size === 0) {
    diffs.push('No generated files to compare against');
  }
  for (const file of snap2.keys()) {
    if (!snap1.has(file)) diffs.push(`Missing in Run 1: ${file}`);
  }
  if (snap1.size !== snap2.size) {
    diffs.push(`File count mismatch between Run 1 (${snap1.size}) and Run 2 (${snap2.size})`);
  }
  for (const [file, info1] of snap1) {
    const info2 = snap2.get(file);
    if (!info2) {
      diffs.push(`Missing in Run 2: ${file}`);
    } else if (info1.sha !== info2.sha || info1.bytes !== info2.bytes) {
      diffs.push(`Hash mismatch in ${file}: run1=${info1.sha} vs run2=${info2.sha}`);
    }
  }

  let gitDiffOutput = '';
  if (checkGitDiff) {
    gitDiffOutput = execFileSync(
      'git',
      [
        'diff',
        '--',
        'kubai-icons-duotone',
        'kubai-icons-line',
        'kubai-icons-layered',
        'tools/converter/manifests',
        'tools/converter/reports',
      ],
      { cwd: REPO_ROOT, encoding: 'utf8' },
    ).trim();
    if (gitDiffOutput.length > 0) {
      diffs.push(`Non-empty git diff after regenerating:\n${gitDiffOutput.slice(0, 1000)}`);
    }
  }

  const combinedHash = crypto.createHash('sha256');
  for (const [file, info] of [...snap2.entries()].sort((a, b) => (a[0] < b[0] ? -1 : 1))) {
    combinedHash.update(`${file}:${info.sha}\n`);
  }

  const report = {
    id: 'A4',
    passed: diffs.length === 0,
    filesVerified: snap2.size,
    combinedSha256: combinedHash.digest('hex'),
    comparedAgainstExisting: againstExisting,
    gitDiffChecked: checkGitDiff,
    gitDiffEmpty: gitDiffOutput.length === 0,
    diffCount: diffs.length,
    diffs: diffs.slice(0, 50),
  };

  console.log(JSON.stringify(report, null, 2));
  process.exit(report.passed ? 0 : 1);
}

main();
