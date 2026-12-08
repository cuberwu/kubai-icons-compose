#!/usr/bin/env node
// Kubai Icons -> Compose Multiplatform converter CLI (R2, R4, R5, A3, A4, A6, A24).

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { assertValidUpstreamRoot } from './upstream.mjs';
import { generateDuotone } from './generators/duotone.mjs';
import { generateLine } from './generators/line.mjs';
import { generateLayered } from './generators/layered.mjs';
import { generateCatalog } from './generators/catalog.mjs';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DEFAULT_REPO_ROOT = path.resolve(__dirname, '..', '..', '..');

function parseArgs(argv) {
  const opts = {
    style: 'all',
    repoRoot: DEFAULT_REPO_ROOT,
    upstreamRoot: null,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--style' && i + 1 < argv.length) {
      opts.style = argv[++i];
    } else if (arg === '--repo' && i + 1 < argv.length) {
      opts.repoRoot = path.resolve(argv[++i]);
    } else if (arg === '--upstream' && i + 1 < argv.length) {
      opts.upstreamRoot = path.resolve(argv[++i]);
    } else if (arg === '--help' || arg === '-h') {
      console.log('Usage: node tools/converter/src/cli.mjs [--style all|duotone|line|layered] [--repo <dir>] [--upstream <dir>]');
      process.exit(0);
    } else {
      throw new Error(`Unknown CLI option: ${arg}`);
    }
  }
  if (!opts.upstreamRoot) {
    opts.upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  }
  return opts;
}

function writeManifest(repoRoot, style, names) {
  const manifestDir = path.join(repoRoot, 'tools', 'converter', 'manifests');
  fs.mkdirSync(manifestDir, { recursive: true });
  const payload = JSON.stringify({ style, count: names.length, names }, null, 2) + '\n';
  fs.writeFileSync(path.join(manifestDir, `${style}.json`), payload, 'utf8');
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  assertValidUpstreamRoot(opts.upstreamRoot);

  const selected = opts.style === 'all'
    ? ['duotone', 'line', 'layered']
    : [opts.style];

  const runners = {
    duotone: generateDuotone,
    line: generateLine,
    layered: generateLayered,
  };

  for (const style of selected) {
    const fn = runners[style];
    if (!fn) {
      throw new Error(`Unsupported style '${style}'. Expected one of: all, duotone, line, layered.`);
    }
    const result = await fn({
      upstreamRoot: opts.upstreamRoot,
      repoRoot: opts.repoRoot,
    });
    const catalog = await generateCatalog({
      style: result.style,
      names: result.names,
      repoRoot: opts.repoRoot,
      upstreamRoot: opts.upstreamRoot,
    });
    writeManifest(opts.repoRoot, result.style, result.names);
    console.log(
      `[converter] ${result.style}: ${result.count} icons -> ${path.relative(opts.repoRoot, result.outDir)} (catalog -> ${path.relative(opts.repoRoot, catalog.outPath)})`,
    );
  }
}

main().catch((err) => {
  console.error(`[converter] FAILED: ${err.stack || err.message}`);
  process.exit(1);
});
