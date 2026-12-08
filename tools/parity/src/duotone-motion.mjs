// Full duotone motion fidelity parity suite (R10, R14, A9).
// Uses ONLY MIT-licensed upstream directories (`packages/core/src/`, `icons-duotone/`, `badges/`).
//
// Check 1: Verifies Kotlin `duotoneDurationMs(body)` equals upstream `duoDuration(def)` for ALL icons.
// Check 2: Drives REAL upstream `animateDuotone(mockSvg, ic)` across:
//   - Forward progress points: `fwd-25`, `fwd-50`, `fwd-75`
//   - Held triggered pose: `hold-100`
//   - Return progress points: `ret-25`, `ret-50`, `ret-75`, `ret-100`
//   - Mid-flight reversal (forward interrupted at 50% -> return): `rev-0`, `rev-30`, `rev-60`, `rev-100`
// Renders upstream reference PNGs via resvg and compares pixel-by-pixel against Compose Desktop
// PNGs rendered through real `KubaiIcon` + `ImageComposeScene` using strict `PARITY_CONFIG`.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { Resvg } from '@resvg/resvg-js';
import { PARITY_CONFIG } from './config.mjs';
import { comparePngBuffers, writeDiffPng } from './compare.mjs';
import { resolveSvgCssColors } from './upstream-svg.mjs';
import { resolvePathLengthDash } from './svg-path-length.mjs';
import { checkUpstreamAlgoHashes } from './upstream-algo-hash.mjs';

function toPascalCase(name) {
  return name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
}

const ANIM_ATTR_STRIP_RE = /\s+(?:transform|opacity|stroke-dasharray|stroke-opacity)="[^"]*"/g;

/**
 * Patches `<g data-l="KEY" ...>` opening tags in upstream `duoMarkup(def)` with the exact
 * attributes set by upstream `animateDuotone`.
 */
function applyLayerAttrsToMarkup(baseMarkup, attrsByKey) {
  return baseMarkup.replace(/<g\s+data-l="([^"]+)"([^>]*)>/g, (full, key, restAttrs) => {
    const updated = attrsByKey[key];
    if (!updated) return full;
    const cleaned = restAttrs.replace(ANIM_ATTR_STRIP_RE, '');
    let injected = '';
    for (const [attr, val] of Object.entries(updated)) {
      injected += ` ${attr}="${val}"`;
    }
    return `<g data-l="${key}"${cleaned}${injected}>`;
  });
}

function cloneAttrsMap(attrsByKey) {
  const out = {};
  for (const [k, v] of Object.entries(attrsByKey)) {
    out[k] = { ...v };
  }
  return out;
}

/**
 * Runs upstream's real `animateDuotone` with a deterministic virtual clock and returns
 * exact layer-attribute snapshots for all 12 motion scenes of one icon.
 */
function sampleUpstreamMotionScenes(duoMod, ic, upstreamDuration) {
  const savedPerf = globalThis.performance;
  const savedRaf = globalThis.requestAnimationFrame;
  const savedCaf = globalThis.cancelAnimationFrame;
  const savedMatchMedia = globalThis.matchMedia;

  let fakeNow = 0;
  let rafCallback = null;
  let nextRafId = 1;

  globalThis.performance = { now: () => fakeNow };
  globalThis.requestAnimationFrame = (fn) => {
    rafCallback = fn;
    return ++nextRafId;
  };
  globalThis.cancelAnimationFrame = () => {
    rafCallback = null;
  };
  globalThis.matchMedia = () => ({ matches: false });

  const createController = () => {
    const attrsByKey = {};
    const mockSvg = {
      querySelectorAll(selector) {
        const m = /^\[data-l="([^"]+)"\]$/.exec(selector);
        if (!m) return [];
        const key = m[1];
        return [{
          setAttribute(name, val) {
            (attrsByKey[key] ||= {})[name] = String(val);
          },
        }];
      },
    };
    const ctl = duoMod.animateDuotone(mockSvg, ic);
    return { ctl, attrsByKey };
  };

  const stepTo = (timeMs) => {
    fakeNow = timeMs;
    const cb = rafCallback;
    rafCallback = null;
    if (cb) cb(fakeNow);
  };

  try {
    const back = duoMod.DUO_BACK;
    const scenes = {};

    // --- Timeline 1: Forward -> Hold -> Return ---
    {
      const { ctl, attrsByKey } = createController();
      fakeNow = 0;
      ctl.hover(true);

      stepTo(upstreamDuration * 0.25);
      scenes['fwd-25'] = cloneAttrsMap(attrsByKey);

      stepTo(upstreamDuration * 0.50);
      scenes['fwd-50'] = cloneAttrsMap(attrsByKey);

      stepTo(upstreamDuration * 0.75);
      scenes['fwd-75'] = cloneAttrsMap(attrsByKey);

      stepTo(upstreamDuration * 1.00);
      scenes['hold-100'] = cloneAttrsMap(attrsByKey);

      const tRet0 = upstreamDuration + 1000;
      fakeNow = tRet0;
      ctl.hover(false);

      stepTo(tRet0 + back * 0.25);
      scenes['ret-25'] = cloneAttrsMap(attrsByKey);

      stepTo(tRet0 + back * 0.50);
      scenes['ret-50'] = cloneAttrsMap(attrsByKey);

      stepTo(tRet0 + back * 0.75);
      scenes['ret-75'] = cloneAttrsMap(attrsByKey);

      stepTo(tRet0 + back * 1.00);
      scenes['ret-100'] = cloneAttrsMap(attrsByKey);

      ctl.destroy();
    }

    // --- Timeline 2: Mid-flight reversal (Forward interrupted at 50% -> Return) ---
    {
      const { ctl, attrsByKey } = createController();
      fakeNow = 0;
      ctl.hover(true);

      const tInterrupt = upstreamDuration * 0.50;
      stepTo(tInterrupt);

      // Flip hover back to false mid-forward at exact tInterrupt
      fakeNow = tInterrupt;
      ctl.hover(false);

      stepTo(tInterrupt);
      scenes['rev-0'] = cloneAttrsMap(attrsByKey);

      stepTo(tInterrupt + back * 0.30);
      scenes['rev-30'] = cloneAttrsMap(attrsByKey);

      stepTo(tInterrupt + back * 0.60);
      scenes['rev-60'] = cloneAttrsMap(attrsByKey);

      stepTo(tInterrupt + back * 1.00);
      scenes['rev-100'] = cloneAttrsMap(attrsByKey);

      ctl.destroy();
    }

    return scenes;
  } finally {
    globalThis.performance = savedPerf;
    globalThis.requestAnimationFrame = savedRaf;
    globalThis.cancelAnimationFrame = savedCaf;
    globalThis.matchMedia = savedMatchMedia;
  }
}

function invokeDesktopDuotoneMotionRenderer(repoRoot, requestPath, actualDir, durationsOutPath) {
  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const gradleCmd = isWin ? 'cmd.exe' : gradleScript;
  const gradleArgs = [
    ':renderDuotoneMotionParity',
    `-Pkubai.parity.request=${requestPath}`,
    `-Pkubai.parity.outDir=${actualDir}`,
    `-Pkubai.parity.durationsOut=${durationsOutPath}`,
    '--console=plain',
  ];
  const finalArgs = isWin ? ['/c', gradleScript, ...gradleArgs] : gradleArgs;

  execFileSync(gradleCmd, finalArgs, {
    cwd: repoRoot,
    stdio: 'inherit',
  });
}

const SCENE_ORDER = [
  'fwd-25', 'fwd-50', 'fwd-75', 'hold-100',
  'ret-25', 'ret-50', 'ret-75', 'ret-100',
  'rev-0', 'rev-30', 'rev-60', 'rev-100',
];

export async function runDuotoneMotionParity(opts) {
  const upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  const algoCheck = checkUpstreamAlgoHashes(upstreamRoot);
  if (!algoCheck.ok) {
    console.warn(`[parity] WARNING: Upstream algorithm file(s) changed: ${algoCheck.changed.join(', ')}`);
  }

  const duoMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'duotone.js')).href
  );
  const iconMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'icon.js')).href
  );

  const badgesDir = path.join(upstreamRoot, 'badges');
  const badgeTones = new Map();
  for (const f of fs.readdirSync(badgesDir).filter((x) => x.endsWith('.js') && !x.startsWith('_')).sort()) {
    const mod = await import(pathToFileURL(path.join(badgesDir, f)).href);
    if (mod.default?.name && mod.default?.tone) {
      badgeTones.set(mod.default.name, mod.default.tone);
    }
  }

  const manifestPath = path.join(opts.repoRoot, 'tools', 'converter', 'manifests', 'duotone.json');
  const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  const iconNames = opts.icons || manifest.names;

  const actualDir = path.join(opts.outDir, 'actual');
  const diffDir = path.join(opts.outDir, 'diff');
  fs.rmSync(opts.outDir, { recursive: true, force: true });
  fs.mkdirSync(actualDir, { recursive: true });

  const requestLines = [];
  const upstreamDurations = new Map();
  const iconMeta = new Map();

  for (const iconName of iconNames) {
    const jsonPath = path.join(upstreamRoot, 'icons-duotone', `${iconName}.json`);
    const def = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
    const hasBadgePart = (def.layers || []).some((l) => l.part === 'badge');
    const dashIdx = iconName.lastIndexOf('-');
    const suffix = dashIdx >= 0 ? iconName.slice(dashIdx + 1) : '';
    const tone = hasBadgePart ? (badgeTones.get(suffix) ?? undefined) : undefined;

    const baseMarkup = duoMod.duoMarkup(def);
    const ic = duoMod.duo(def.name, baseMarkup, def.moves, def.ms, tone);
    const upDur = duoMod.duoDuration(def);

    upstreamDurations.set(iconName, upDur);
    iconMeta.set(iconName, { def, baseMarkup, ic, tone, upDur });

    const pascal = toPascalCase(iconName);
    const ktClass = `io.github.cuberwu.kubai.icons.duotone.${pascal}Kt`;
    const getter = `get${pascal}`;
    requestLines.push([
      iconName,
      ktClass,
      getter,
      String(opts.size),
      opts.color,
      'default',
    ].join('\t'));
  }

  const requestPath = path.join(opts.outDir, 'motion-batch-request.tsv');
  const durationsPath = path.join(opts.outDir, 'kotlin-durations.tsv');
  fs.writeFileSync(requestPath, requestLines.join('\n') + '\n', 'utf8');

  console.log(`[parity:duotone-motion] Rendering ${iconNames.length} icons x ${SCENE_ORDER.length} scenes (${iconNames.length * SCENE_ORDER.length} PNGs) via Compose Desktop :renderDuotoneMotionParity...`);
  invokeDesktopDuotoneMotionRenderer(opts.repoRoot, requestPath, actualDir, durationsPath);

  // --- Check 1: Verify duoDuration matches upstream for EVERY icon ---
  console.log(`[parity:duotone-motion] Verifying duoDuration for ${iconNames.length} icons...`);
  const durationMismatches = [];
  const ktDurations = new Map();
  for (const line of fs.readFileSync(durationsPath, 'utf8').split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const [name, durStr] = trimmed.split('\t');
    ktDurations.set(name, Number(durStr));
  }
  for (const iconName of iconNames) {
    const expected = upstreamDurations.get(iconName);
    const actual = ktDurations.get(iconName);
    if (actual !== expected) {
      durationMismatches.push({ icon: iconName, expected, actual });
    }
  }
  console.log(`[parity:duotone-motion] Duration check: ${iconNames.length - durationMismatches.length}/${iconNames.length} matched, ${durationMismatches.length} mismatched`);

  // --- Check 2: Render upstream animated SVGs via real animateDuotone + resvg and compare pixel-by-pixel ---
  console.log(`[parity:duotone-motion] Comparing ${iconNames.length * SCENE_ORDER.length} animated PNG pairs against upstream animateDuotone...`);
  const failures = [];
  let maxMismatchRatio = 0;
  let maxHardMismatchPixels = 0;
  let maxMeanAbsError = 0;
  let maxChannelDiff = 0;
  const perSceneStats = {};
  for (const s of SCENE_ORDER) {
    perSceneStats[s] = { total: 0, passed: 0, failed: 0, maxMismatchRatio: 0, maxHardMismatchPixels: 0, maxMeanAbsError: 0 };
  }
  const topWorst = [];

  for (const iconName of iconNames) {
    const { baseMarkup, ic, upDur } = iconMeta.get(iconName);
    const sceneAttrs = sampleUpstreamMotionScenes(duoMod, ic, upDur);

    for (const sceneName of SCENE_ORDER) {
      const animatedMarkup = applyLayerAttrsToMarkup(baseMarkup, sceneAttrs[sceneName]);
      const rawSvg = iconMod.toSvg(
        { ...ic, markup: animatedMarkup },
        { size: opts.size, color: opts.color, id: 'ref' },
      );
      const colorResolved = resolveSvgCssColors(rawSvg, { color: opts.color, badgeColor: null });
      const resolvedSvg = resolvePathLengthDash(colorResolved);

      const resvg = new Resvg(resolvedSvg, {
        fitTo: { mode: 'width', value: opts.size },
        background: 'rgba(0, 0, 0, 0)',
        shapeRendering: 2,
        font: { loadSystemFonts: false },
      });
      const refBuf = resvg.render().asPng();

      const actualPath = path.join(actualDir, `${iconName}__${sceneName}.png`);
      const actBuf = fs.readFileSync(actualPath);
      const cmp = comparePngBuffers(refBuf, actBuf, PARITY_CONFIG);

      if (cmp.mismatchRatio > maxMismatchRatio) maxMismatchRatio = cmp.mismatchRatio;
      if (cmp.hardMismatchPixels > maxHardMismatchPixels) maxHardMismatchPixels = cmp.hardMismatchPixels;
      if (cmp.meanAbsError > maxMeanAbsError) maxMeanAbsError = cmp.meanAbsError;
      if (cmp.maxChannelDiff > maxChannelDiff) maxChannelDiff = cmp.maxChannelDiff;

      const st = perSceneStats[sceneName];
      st.total++;
      if (cmp.mismatchRatio > st.maxMismatchRatio) st.maxMismatchRatio = +cmp.mismatchRatio.toFixed(6);
      if (cmp.hardMismatchPixels > st.maxHardMismatchPixels) st.maxHardMismatchPixels = cmp.hardMismatchPixels;
      if (cmp.meanAbsError > st.maxMeanAbsError) st.maxMeanAbsError = +cmp.meanAbsError.toFixed(4);

      if (cmp.passed) {
        st.passed++;
      } else {
        st.failed++;
        let diffPath = null;
        if (cmp.diffPngBuffer) {
          diffPath = path.join(diffDir, `${iconName}__${sceneName}.png`);
          writeDiffPng(diffPath, cmp.diffPngBuffer);
        }
        failures.push({
          icon: iconName,
          scene: sceneName,
          reason: cmp.reason,
          mismatchRatio: cmp.mismatchRatio,
          hardMismatchPixels: cmp.hardMismatchPixels,
          meanAbsError: cmp.meanAbsError,
          maxChannelDiff: cmp.maxChannelDiff,
          diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
        });
      }

      // Track top 20 worst scenes globally without holding all 9,624 objects sorted
      if (topWorst.length < 20 || cmp.hardMismatchPixels > 0 || cmp.mismatchRatio > topWorst[topWorst.length - 1].mismatchRatio) {
        topWorst.push({
          icon: iconName,
          scene: sceneName,
          mismatchRatio: cmp.mismatchRatio,
          hardMismatchPixels: cmp.hardMismatchPixels,
          meanAbsError: cmp.meanAbsError,
          maxChannelDiff: cmp.maxChannelDiff,
          passed: cmp.passed,
        });
        topWorst.sort((a, b) =>
          b.hardMismatchPixels - a.hardMismatchPixels
          || b.mismatchRatio - a.mismatchRatio
          || b.meanAbsError - a.meanAbsError,
        );
        if (topWorst.length > 20) topWorst.length = 20;
      }
    }
  }

  const totalScenes = iconNames.length * SCENE_ORDER.length;
  const report = {
    style: 'duotone-motion',
    config: PARITY_CONFIG,
    upstreamAlgoCheck: { ok: algoCheck.ok, changed: algoCheck.changed },
    icons: iconNames.length,
    scenesPerIcon: SCENE_ORDER.length,
    scenes: SCENE_ORDER,
    durationCheck: {
      total: iconNames.length,
      matched: iconNames.length - durationMismatches.length,
      mismatched: durationMismatches.length,
      mismatches: durationMismatches,
    },
    total: totalScenes,
    passed: totalScenes - failures.length,
    failed: failures.length,
    metrics: {
      maxMismatchRatio: +maxMismatchRatio.toFixed(6),
      maxHardMismatchPixels,
      maxMeanAbsError: +maxMeanAbsError.toFixed(4),
      maxChannelDiff: +maxChannelDiff.toFixed(2),
    },
    perSceneStats,
    worst20: topWorst,
    failures,
  };

  const reportPath = path.join(opts.outDir, 'report.json');
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', 'utf8');

  console.log(`[parity:duotone-motion] Summary: durations ${report.durationCheck.matched}/${report.durationCheck.total}, scenes ${report.passed}/${report.total} passed, ${report.failed} failed`);
  console.log(`[parity:duotone-motion] Metrics: maxMismatchRatio=${report.metrics.maxMismatchRatio}, maxHardMismatchPixels=${report.metrics.maxHardMismatchPixels}, maxMeanAbsError=${report.metrics.maxMeanAbsError}, maxChannelDiff=${report.metrics.maxChannelDiff}`);
  console.log(`[parity:duotone-motion] Report: ${reportPath}`);

  if (durationMismatches.length > 0 || failures.length > 0) {
    if (durationMismatches.length > 0) {
      console.error('[parity:duotone-motion] DURATION MISMATCHES:');
      for (const m of durationMismatches.slice(0, 20)) {
        console.error(`  - ${m.icon}: expected ${m.expected}ms, got ${m.actual}ms`);
      }
    }
    if (failures.length > 0) {
      console.error('[parity:duotone-motion] FAILING SCENES:');
      for (const f of failures.slice(0, 30)) {
        console.error(`  - ${f.icon} (${f.scene}): ${f.reason} -> diff: ${f.diffImage}`);
      }
    }
    process.exit(1);
  }
}
