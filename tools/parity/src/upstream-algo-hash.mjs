#!/usr/bin/env node
// Tracks SHA-256 hashes of the four ported upstream algorithm source files (R14, R15):
//   packages/core/src/duotone.js
//   packages/core/src/line.js
//   packages/core/src/line-motion.js
//   packages/core/src/color.js

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DEFAULT_REPO_ROOT = path.resolve(__dirname, '..', '..', '..');
const DEFAULT_LOCK_FILE = path.resolve(__dirname, '..', 'upstream-algo-hashes.json');

export const PORTED_ALGO_FILES = [
  'packages/core/src/color.js',
  'packages/core/src/duotone.js',
  'packages/core/src/line.js',
  'packages/core/src/line-motion.js',
];

export function computeUpstreamAlgoHashes(upstreamRoot) {
  const hashes = {};
  for (const relPath of PORTED_ALGO_FILES) {
    const full = path.join(upstreamRoot, ...relPath.split('/'));
    if (!fs.existsSync(full)) {
      throw new Error(`Missing upstream algorithm file: ${full}`);
    }
    // Git may check out these UTF-8 sources with CRLF on Windows.
    const content = fs.readFileSync(full, 'utf8').replaceAll('\r\n', '\n');
    hashes[relPath] = crypto.createHash('sha256').update(content).digest('hex');
  }
  return hashes;
}

export function checkUpstreamAlgoHashes(upstreamRoot, lockFile = DEFAULT_LOCK_FILE) {
  const actual = computeUpstreamAlgoHashes(upstreamRoot);
  if (!fs.existsSync(lockFile)) {
    return { ok: false, changed: PORTED_ALGO_FILES, expected: null, actual, reason: `Missing lock file ${lockFile}` };
  }
  const expected = JSON.parse(fs.readFileSync(lockFile, 'utf8')).files || {};
  const changed = [];
  for (const relPath of PORTED_ALGO_FILES) {
    if (expected[relPath] !== actual[relPath]) {
      changed.push(relPath);
    }
  }
  return { ok: changed.length === 0, changed, expected, actual };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('upstream-algo-hash.mjs')) {
  const args = process.argv.slice(2);
  const upstreamRoot = path.join(DEFAULT_REPO_ROOT, 'upstream', 'kubai-icons');
  if (args.includes('--update')) {
    const files = computeUpstreamAlgoHashes(upstreamRoot);
    fs.writeFileSync(DEFAULT_LOCK_FILE, JSON.stringify({ files }, null, 2) + '\n', 'utf8');
    console.log(`Updated ${DEFAULT_LOCK_FILE}`);
    process.exit(0);
  }
  const res = checkUpstreamAlgoHashes(upstreamRoot);
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.ok ? 0 : 1);
}
