#!/usr/bin/env node
// Fidelity parity runner (R14, A8, A22).
// Renders upstream reference PNGs via resvg, invokes Compose Desktop ImageComposeScene
// batch renderer via Gradle `:renderParityBatch`, compares every scene pixel-by-pixel,
// emits structured report JSON, and writes 3-panel diff PNGs for any failing scene.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { PARITY_CONFIG } from './config.mjs';
import { comparePngBuffers, writeDiffPng } from './compare.mjs';
import { createUpstreamDuotoneRenderer } from './upstream-svg.mjs';
import { checkUpstreamAlgoHashes } from './upstream-algo-hash.mjs';
import { runDuotoneMotionParity } from './duotone-motion.mjs';
import { runLineParity } from './line.mjs';
import { runLayeredParity } from './layered.mjs';
import { runComponentParity } from './component.mjs';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DEFAULT_REPO_ROOT = path.resolve(__dirname, '..', '..', '..');

function toPascalCase(name) {
  return name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
}

function parseArgs(argv) {
  const opts = {
    style: 'duotone',
    icons: null,
    size: PARITY_CONFIG.RENDER_SIZE_PX,
    color: PARITY_CONFIG.DEFAULT_COLOR,
    repoRoot: DEFAULT_REPO_ROOT,
    outDir: null,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--style' && i + 1 < argv.length) opts.style = argv[++i];
    else if (arg === '--icons' && i + 1 < argv.length) opts.icons = argv[++i].split(',').map((s) => s.trim()).filter(Boolean);
    else if (arg === '--icons-file' && i + 1 < argv.length) opts.icons = fs.readFileSync(argv[++i], 'utf8').split(/\s+/).filter(Boolean);
    else if (arg === '--shard' && i + 1 < argv.length) opts.shard = argv[++i];
    else if (arg === '--size' && i + 1 < argv.length) opts.size = Number(argv[++i]);
    else if (arg === '--color' && i + 1 < argv.length) opts.color = argv[++i];
    else if (arg === '--out' && i + 1 < argv.length) opts.outDir = path.resolve(argv[++i]);
    else if (arg === '--repo' && i + 1 < argv.length) opts.repoRoot = path.resolve(argv[++i]);
    else throw new Error(`Unknown CLI argument: ${arg}`);
  }
  if (!opts.outDir) {
    opts.outDir = path.join(opts.repoRoot, 'tools', 'parity', 'out', opts.style);
  }
  if (opts.shard) opts.icons = selectShard(opts);
  return opts;
}

// `--shard k/n` keeps every n-th icon starting at k, so n jobs cover the manifest once.
function selectShard(opts) {
  const match = /^(\d+)\/(\d+)$/.exec(opts.shard);
  const index = Number(match?.[1]);
  const count = Number(match?.[2]);
  if (!match || count < 1 || index >= count) throw new Error(`Invalid --shard ${opts.shard}; expected k/n with 0 <= k < n`);
  if (opts.icons) throw new Error('--shard cannot be combined with --icons');
  const manifestStyle = { 'duotone-motion': 'duotone' }[opts.style] ?? opts.style;
  const manifestPath = path.join(opts.repoRoot, 'tools', 'converter', 'manifests', `${manifestStyle}.json`);
  if (!fs.existsSync(manifestPath)) throw new Error(`--shard is not supported for style '${opts.style}'`);
  return JSON.parse(fs.readFileSync(manifestPath, 'utf8')).names.filter((_, i) => i % count === index);
}

function invokeDesktopBatchRenderer(repoRoot, style, requestPath, actualDir) {
  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const gradleCmd = isWin ? 'cmd.exe' : gradleScript;
  const gradleArgs = [
    ':renderParityBatch',
    `-Pkubai.parity.style=${style}`,
    `-Pkubai.parity.request=${requestPath}`,
    `-Pkubai.parity.outDir=${actualDir}`,
    '--console=plain',
  ];
  const finalArgs = isWin ? ['/c', gradleScript, ...gradleArgs] : gradleArgs;

  execFileSync(gradleCmd, finalArgs, {
    cwd: repoRoot,
    stdio: 'inherit',
  });
}

async function runDuotoneParity(opts) {
  const upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  const algoCheck = checkUpstreamAlgoHashes(upstreamRoot);
  if (!algoCheck.ok) {
    console.warn(`[parity] WARNING: Upstream algorithm file(s) changed: ${algoCheck.changed.join(', ')}`);
  }

  const manifestPath = path.join(opts.repoRoot, 'tools', 'converter', 'manifests', 'duotone.json');
  const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  const iconNames = opts.icons || manifest.names;

  const refDir = path.join(opts.outDir, 'ref');
  const actualDir = path.join(opts.outDir, 'actual');
  const diffDir = path.join(opts.outDir, 'diff');
  fs.rmSync(opts.outDir, { recursive: true, force: true });
  fs.mkdirSync(refDir, { recursive: true });
  fs.mkdirSync(actualDir, { recursive: true });

  console.log(`[parity] Rendering ${iconNames.length} upstream duotone reference PNGs (${opts.size}x${opts.size})...`);
  const upstreamRenderer = await createUpstreamDuotoneRenderer(upstreamRoot);

  const requestLines = [];
  const scenes = [];

  for (const iconName of iconNames) {
    const pascal = toPascalCase(iconName);
    const outFile = `${iconName}.png`;
    const { pngBuffer } = upstreamRenderer.renderStaticPng(iconName, {
      size: opts.size,
      color: opts.color,
    });
    fs.writeFileSync(path.join(refDir, outFile), pngBuffer);

    const ktClass = `io.github.cuberwu.kubai.icons.duotone.${pascal}Kt`;
    const getter = `get${pascal}`;
    requestLines.push([
      outFile,
      ktClass,
      getter,
      String(opts.size),
      opts.color,
      'null',
      '2',
      'default',
      'false',
      'false',
    ].join('\t'));

    scenes.push({
      icon: iconName,
      scene: 'static-rest',
      file: outFile,
    });
  }

  const requestPath = path.join(opts.outDir, 'batch-request.tsv');
  fs.writeFileSync(requestPath, requestLines.join('\n') + '\n', 'utf8');

  console.log(`[parity] Rendering ${iconNames.length} Compose Desktop PNGs via :renderParityBatch...`);
  invokeDesktopBatchRenderer(opts.repoRoot, 'duotone', requestPath, actualDir);

  console.log(`[parity] Comparing ${scenes.length} PNG pairs...`);
  const failures = [];
  let maxMismatchRatio = 0;
  let maxHardMismatchPixels = 0;
  let maxMeanAbsError = 0;
  let maxChannelDiff = 0;
  const topWorst = [];

  for (const s of scenes) {
    const refBuf = fs.readFileSync(path.join(refDir, s.file));
    const actBuf = fs.readFileSync(path.join(actualDir, s.file));
    const cmp = comparePngBuffers(refBuf, actBuf, PARITY_CONFIG);

    if (cmp.mismatchRatio > maxMismatchRatio) maxMismatchRatio = cmp.mismatchRatio;
    if (cmp.hardMismatchPixels > maxHardMismatchPixels) maxHardMismatchPixels = cmp.hardMismatchPixels;
    if (cmp.meanAbsError > maxMeanAbsError) maxMeanAbsError = cmp.meanAbsError;
    if (cmp.maxChannelDiff > maxChannelDiff) maxChannelDiff = cmp.maxChannelDiff;

    topWorst.push({
      icon: s.icon,
      scene: s.scene,
      mismatchRatio: cmp.mismatchRatio,
      hardMismatchPixels: cmp.hardMismatchPixels,
      meanAbsError: cmp.meanAbsError,
      maxChannelDiff: cmp.maxChannelDiff,
      passed: cmp.passed,
    });

    if (!cmp.passed) {
      let diffPath = null;
      if (cmp.diffPngBuffer) {
        diffPath = path.join(diffDir, s.file);
        writeDiffPng(diffPath, cmp.diffPngBuffer);
      }
      failures.push({
        icon: s.icon,
        scene: s.scene,
        reason: cmp.reason,
        mismatchRatio: cmp.mismatchRatio,
        hardMismatchPixels: cmp.hardMismatchPixels,
        meanAbsError: cmp.meanAbsError,
        maxChannelDiff: cmp.maxChannelDiff,
        diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
      });
    }
  }

  topWorst.sort((a, b) => b.hardMismatchPixels - a.hardMismatchPixels || b.mismatchRatio - a.mismatchRatio || b.meanAbsError - a.meanAbsError);

  const report = {
    style: 'duotone',
    config: PARITY_CONFIG,
    upstreamAlgoCheck: { ok: algoCheck.ok, changed: algoCheck.changed },
    total: scenes.length,
    passed: scenes.length - failures.length,
    failed: failures.length,
    metrics: {
      maxMismatchRatio: +maxMismatchRatio.toFixed(6),
      maxHardMismatchPixels,
      maxMeanAbsError: +maxMeanAbsError.toFixed(4),
      maxChannelDiff: +maxChannelDiff.toFixed(2),
    },
    worst10: topWorst.slice(0, 10),
    failures,
  };

  const reportPath = path.join(opts.outDir, 'report.json');
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', 'utf8');

  console.log(`[parity] Summary: ${report.passed}/${report.total} passed, ${report.failed} failed`);
  console.log(`[parity] Metrics: maxMismatchRatio=${report.metrics.maxMismatchRatio}, maxHardMismatchPixels=${report.metrics.maxHardMismatchPixels}, maxMeanAbsError=${report.metrics.maxMeanAbsError}, maxChannelDiff=${report.metrics.maxChannelDiff}`);
  console.log(`[parity] Report: ${reportPath}`);

  if (failures.length > 0) {
    console.error('[parity] FAILING SCENES:');
    for (const f of failures.slice(0, 20)) {
      console.error(`  - ${f.icon} (${f.scene}): ${f.reason} -> diff: ${f.diffImage}`);
    }
    process.exit(1);
  }
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.style === 'duotone') {
    await runDuotoneParity(opts);
  } else if (opts.style === 'duotone-motion') {
    await runDuotoneMotionParity(opts);
  } else if (opts.style === 'line') {
    await runLineParity(opts);
  } else if (opts.style === 'layered') {
    await runLayeredParity(opts);
  } else if (opts.style === 'component') {
    await runComponentParity(opts);
  } else {
    throw new Error(`Parity style '${opts.style}' is not yet enabled`);
  }
}

main().catch((err) => {
  console.error(`[parity] ERROR: ${err.stack || err.message}`);
  process.exit(1);
});
