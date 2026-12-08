#!/usr/bin/env node
// Unit test for R4 / A5 fail-fast behavior:
// Verifies that when any icon fails to convert or record in duotone, line, or layered,
// `tools/converter/src/cli.mjs` exits non-zero and explicitly lists the failing icon name
// rather than silently skipping it.

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');
const UPSTREAM_ROOT = path.join(REPO_ROOT, 'upstream', 'kubai-icons');
const CONVERTER_CLI = path.join(__dirname, 'cli.mjs');

function copyDir(src, dst) {
  fs.mkdirSync(dst, { recursive: true });
  for (const entry of fs.readdirSync(src, { withFileTypes: true })) {
    const s = path.join(src, entry.name);
    const d = path.join(dst, entry.name);
    if (entry.isDirectory()) copyDir(s, d);
    else if (entry.isFile()) fs.copyFileSync(s, d);
  }
}

function main() {
  const tmpBase = fs.mkdtempSync(path.join(os.tmpdir(), 'kubai-converter-failtest-'));
  try {
    const fakeUpstream = path.join(tmpBase, 'upstream');
    const fakeRepo = path.join(tmpBase, 'repo');

    fs.mkdirSync(path.join(fakeUpstream, 'icons'), { recursive: true });
    fs.mkdirSync(path.join(fakeUpstream, 'icons-duotone'), { recursive: true });
    fs.mkdirSync(path.join(fakeUpstream, 'icons-line'), { recursive: true });
    fs.mkdirSync(fakeRepo, { recursive: true });

    // Copy MIT-licensed packages/ and badges/ needed by the converter
    copyDir(path.join(UPSTREAM_ROOT, 'packages'), path.join(fakeUpstream, 'packages'));
    copyDir(path.join(UPSTREAM_ROOT, 'badges'), path.join(fakeUpstream, 'badges'));
    fs.writeFileSync(path.join(fakeUpstream, 'package.json'), '{"type":"module"}\n', 'utf8');

    // Copy shared layered helpers (`_*.js`) and one valid layered icon (`folder.js`)
    const upstreamIconsDir = path.join(UPSTREAM_ROOT, 'icons');
    for (const file of fs.readdirSync(upstreamIconsDir)) {
      if (file.startsWith('_') && file.endsWith('.js')) {
        fs.copyFileSync(path.join(upstreamIconsDir, file), path.join(fakeUpstream, 'icons', file));
      }
    }
    fs.copyFileSync(path.join(upstreamIconsDir, 'folder.js'), path.join(fakeUpstream, 'icons', 'folder.js'));
    // Add one broken layered icon that throws during recording
    fs.writeFileSync(
      path.join(fakeUpstream, 'icons', 'broken-layered.js'),
      `export default { name: 'broken-layered', svg() { throw new Error('simulated recording crash'); } };\n`,
      'utf8',
    );

    // Copy one valid duotone icon + add one broken duotone icon
    fs.copyFileSync(
      path.join(UPSTREAM_ROOT, 'icons-duotone', 'bell.json'),
      path.join(fakeUpstream, 'icons-duotone', 'bell.json'),
    );
    fs.writeFileSync(
      path.join(fakeUpstream, 'icons-duotone', 'broken-duo.json'),
      JSON.stringify({
        name: 'broken-duo',
        key: 'square',
        layers: [{ n: '0', d: 'M0 0L16 16', sw: 'not-a-float' }],
      }),
      'utf8',
    );

    // Copy one valid line icon + add one broken line icon (missing w['2.5'])
    fs.copyFileSync(
      path.join(UPSTREAM_ROOT, 'icons-line', 'search.json'),
      path.join(fakeUpstream, 'icons-line', 'search.json'),
    );
    fs.writeFileSync(
      path.join(fakeUpstream, 'icons-line', 'broken-line.json'),
      JSON.stringify({
        name: 'broken-line',
        w: { '1.5': { o: [], f: [] }, '2': { o: [], f: [] } },
      }),
      'utf8',
    );

    const cases = [
      { style: 'duotone', expectedIcon: 'broken-duo' },
      { style: 'line', expectedIcon: 'broken-line' },
      { style: 'layered', expectedIcon: 'broken-layered' },
    ];

    const results = [];
    for (const c of cases) {
      const run = spawnSync(
        process.execPath,
        [CONVERTER_CLI, '--style', c.style, '--repo', fakeRepo, '--upstream', fakeUpstream],
        { cwd: REPO_ROOT, encoding: 'utf8' },
      );
      assert.notEqual(run.status, 0, `Expected converter --style ${c.style} to fail on ${c.expectedIcon}, got exit 0`);
      const combined = `${run.stdout}\n${run.stderr}`;
      assert.ok(
        combined.includes(c.expectedIcon),
        `Expected error output for --style ${c.style} to name '${c.expectedIcon}', got:\n${combined}`,
      );
      results.push({ style: c.style, exitCode: run.status, namedFailingIcon: c.expectedIcon });
    }

    console.log(JSON.stringify({ test: 'converter-fail-fast', passed: true, results }, null, 2));
  } finally {
    fs.rmSync(tmpBase, { recursive: true, force: true });
  }
}

main();
