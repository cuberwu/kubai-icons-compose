#!/usr/bin/env node
// Structural & completeness check A5 (R2, R4):
// Independently enumerates upstream MIT-licensed icon catalogs (`icons/` + `badges/` + `compose.js`,
// `icons-duotone/`, `icons-line/`) and verifies exact sorted 1-to-1 parity across:
//   1. Upstream enumerated icon names (including badge and slash variants),
//   2. Converter manifest files (`tools/converter/manifests/{layered,duotone,line}.json`),
//   3. Actual generated Kotlin icon files in `kubai-icons-{layered,duotone,line}`,
//   4. Layered recording report (`tools/converter/reports/layered-recording-report.json`).
// Ensures zero missing icons, zero extra icons, and zero icons lost to conversion/recording failure.

import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { REPO_ROOT, rel, walkFiles } from './common.mjs';

function asciiCompare(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

function diffSortedLists(expected, actual) {
  const expSet = new Set(expected);
  const actSet = new Set(actual);
  const missing = expected.filter((name) => !actSet.has(name));
  const extra = actual.filter((name) => !expSet.has(name));
  return { missing, extra };
}

function findDuplicates(list) {
  const seen = new Set();
  const dups = [];
  for (const item of list) {
    if (seen.has(item)) dups.push(item);
    else seen.add(item);
  }
  return dups;
}

function isStrictlySorted(list) {
  for (let i = 1; i < list.length; i++) {
    if (asciiCompare(list[i - 1], list[i]) >= 0) return false;
  }
  return true;
}

/**
 * Independently enumerates upstream layered icons using ONLY MIT-licensed upstream paths:
 * `icons/`, `badges/`, and `packages/core/src/compose.js` (`withBadge`, `withSlash`).
 */
async function enumerateUpstreamLayered(upstreamRoot) {
  const composeMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'compose.js')).href
  );
  const { withBadge, withSlash } = composeMod;

  const badgesDir = path.join(upstreamRoot, 'badges');
  const badgeFiles = fs
    .readdirSync(badgesDir)
    .filter((f) => f.endsWith('.js') && !f.startsWith('_'))
    .sort(asciiCompare);

  const badgesByName = new Map();
  for (const file of badgeFiles) {
    const mod = await import(pathToFileURL(path.join(badgesDir, file)).href);
    const def = mod.default;
    if (!def?.name) throw new Error(`Invalid upstream badge module: ${file}`);
    badgesByName.set(def.name, def);
  }
  const slash = (await import(pathToFileURL(path.join(badgesDir, '_slash.js')).href)).default;

  const iconsDir = path.join(upstreamRoot, 'icons');
  const iconFiles = fs
    .readdirSync(iconsDir)
    .filter((f) => f.endsWith('.js') && !f.startsWith('_'))
    .sort(asciiCompare);

  const names = [];
  let baseCount = 0;
  let badgedCount = 0;
  let slashedCount = 0;

  for (const file of iconFiles) {
    const mod = await import(pathToFileURL(path.join(iconsDir, file)).href);
    const base = mod.default;
    if (!base?.name) throw new Error(`Invalid upstream layered icon module: ${file}`);
    names.push(base.name);
    baseCount++;

    for (const badgeId of base.variants || []) {
      const badge = badgesByName.get(badgeId);
      if (!badge) throw new Error(`Unknown badge '${badgeId}' referenced by '${base.name}'`);
      const composed = withBadge(base, badge);
      names.push(composed.name);
      badgedCount++;
    }

    if (base.off) {
      const slashed = withSlash(base, slash);
      names.push(slashed.name);
      slashedCount++;
    }
  }

  names.sort(asciiCompare);
  return { names, breakdown: { baseCount, badgedCount, slashedCount } };
}

function enumerateUpstreamJsonDir(upstreamRoot, dirName) {
  const dir = path.join(upstreamRoot, dirName);
  const files = fs
    .readdirSync(dir)
    .filter((f) => f.endsWith('.json'))
    .sort(asciiCompare);

  const names = [];
  const errors = [];
  let badgedCount = 0;
  let slashedCount = 0;

  for (const file of files) {
    const expectedName = file.slice(0, -'.json'.length);
    const raw = JSON.parse(fs.readFileSync(path.join(dir, file), 'utf8'));
    if (raw.name !== expectedName) {
      errors.push(`[A5] Upstream ${dirName}/${file} declares mismatched name '${raw.name}'`);
    }
    names.push(expectedName);
    if (expectedName.endsWith('-off')) slashedCount++;
    if (Array.isArray(raw.layers) && raw.layers.some((l) => l.part === 'badge')) badgedCount++;
    else if (raw.tone) badgedCount++;
  }

  names.sort(asciiCompare);
  return { names, errors, breakdown: { total: names.length, badgedCount, slashedCount } };
}

function extractGeneratedKotlinNames(repoRoot, style) {
  const genDir = path.join(
    repoRoot,
    `kubai-icons-${style}`,
    'src',
    'commonMain',
    'kotlin',
    'io',
    'github',
    'cuberwu',
    'kubai',
    'icons',
    style,
    'generated',
  );
  const errors = [];
  if (!fs.existsSync(genDir)) {
    return { names: [], fileCount: 0, errors: [`[A5] Missing generated directory: ${rel(genDir, repoRoot)}`] };
  }

  const ktFiles = walkFiles(genDir, { excludeDirs: new Set() }).filter((f) => f.endsWith('.kt'));
  const names = [];

  for (const file of ktFiles) {
    const text = fs.readFileSync(file, 'utf8');
    const r = rel(file, repoRoot);
    const baseName = path.basename(file, '.kt');

    const valMatch = /^(?:public\s+)?val\s+([A-Za-z0-9_]+)\s*:\s*KubaiIconData\b/m.exec(text);
    if (!valMatch) {
      errors.push(`[A5] Missing top-level KubaiIconData property in ${r}`);
      continue;
    }
    if (valMatch[1] !== baseName) {
      errors.push(`[A5] File name '${baseName}.kt' does not match property '${valMatch[1]}' in ${r}`);
    }

    const nameMatch = /KubaiIconData\s*\([\s\S]*?\bname\s*=\s*"([^"]+)"/.exec(text);
    if (!nameMatch) {
      errors.push(`[A5] Could not extract KubaiIconData(name = "...") in ${r}`);
      continue;
    }
    names.push(nameMatch[1]);
  }

  const dups = findDuplicates(names);
  if (dups.length > 0) {
    errors.push(`[A5] Duplicate icon names in generated kubai-icons-${style}: ${dups.slice(0, 10).join(', ')}`);
  }

  names.sort(asciiCompare);
  return { names, fileCount: ktFiles.length, errors };
}

function readAndValidateManifest(repoRoot, style) {
  const manifestPath = path.join(repoRoot, 'tools', 'converter', 'manifests', `${style}.json`);
  const errors = [];
  if (!fs.existsSync(manifestPath)) {
    return { names: [], errors: [`[A5] Missing manifest file: ${rel(manifestPath, repoRoot)}`] };
  }
  const parsed = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  if (parsed.style !== style) {
    errors.push(`[A5] Manifest ${style}.json declares wrong style '${parsed.style}'`);
  }
  if (!Array.isArray(parsed.names)) {
    errors.push(`[A5] Manifest ${style}.json missing 'names' array`);
    return { names: [], errors };
  }
  if (parsed.count !== parsed.names.length) {
    errors.push(`[A5] Manifest ${style}.json count (${parsed.count}) != names.length (${parsed.names.length})`);
  }
  if (!isStrictlySorted(parsed.names)) {
    errors.push(`[A5] Manifest ${style}.json names are not strictly sorted without duplicates`);
  }
  return { names: [...parsed.names].sort(asciiCompare), errors };
}

export async function checkA5(repoRoot = REPO_ROOT) {
  const errors = [];
  const upstreamRoot = path.join(repoRoot, 'upstream', 'kubai-icons');

  const layeredUp = await enumerateUpstreamLayered(upstreamRoot);
  const duotoneUp = enumerateUpstreamJsonDir(upstreamRoot, 'icons-duotone');
  const lineUp = enumerateUpstreamJsonDir(upstreamRoot, 'icons-line');
  errors.push(...duotoneUp.errors, ...lineUp.errors);

  const byStyle = {
    layered: layeredUp,
    duotone: duotoneUp,
    line: lineUp,
  };

  const styleStats = {};

  for (const style of ['layered', 'duotone', 'line']) {
    const upstreamNames = byStyle[style].names;
    const upDups = findDuplicates(upstreamNames);
    if (upDups.length > 0) {
      errors.push(`[A5] Duplicate names enumerated from upstream ${style}: ${upDups.slice(0, 10).join(', ')}`);
    }

    const manifest = readAndValidateManifest(repoRoot, style);
    errors.push(...manifest.errors);

    const generated = extractGeneratedKotlinNames(repoRoot, style);
    errors.push(...generated.errors);

    const manifestDiff = diffSortedLists(upstreamNames, manifest.names);
    if (manifestDiff.missing.length > 0 || manifestDiff.extra.length > 0) {
      errors.push(
        `[A5] ${style} manifest mismatch vs upstream: missing=${manifestDiff.missing.length} (${manifestDiff.missing.slice(0, 10).join(', ')}), extra=${manifestDiff.extra.length} (${manifestDiff.extra.slice(0, 10).join(', ')})`,
      );
    }

    const generatedDiff = diffSortedLists(upstreamNames, generated.names);
    if (generatedDiff.missing.length > 0 || generatedDiff.extra.length > 0) {
      errors.push(
        `[A5] kubai-icons-${style} generated Kotlin mismatch vs upstream: missing=${generatedDiff.missing.length} (${generatedDiff.missing.slice(0, 10).join(', ')}), extra=${generatedDiff.extra.length} (${generatedDiff.extra.slice(0, 10).join(', ')})`,
      );
    }

    styleStats[style] = {
      upstreamCount: upstreamNames.length,
      manifestCount: manifest.names.length,
      generatedKtCount: generated.fileCount,
      breakdown: byStyle[style].breakdown,
    };
  }

  // Verify layered recording report covers 100% of layered icons with 0 failures and all within tolerance
  const reportPath = path.join(repoRoot, 'tools', 'converter', 'reports', 'layered-recording-report.json');
  let layeredReportIcons = 0;
  let layeredReportTracks = 0;
  if (!fs.existsSync(reportPath)) {
    errors.push(`[A5] Missing layered recording report: ${rel(reportPath, repoRoot)}`);
  } else {
    const report = JSON.parse(fs.readFileSync(reportPath, 'utf8'));
    const reportNames = (report.icons || []).map((ic) => ic.name).sort(asciiCompare);
    layeredReportIcons = reportNames.length;
    layeredReportTracks = report.summary?.totalTracks ?? 0;

    const reportDiff = diffSortedLists(layeredUp.names, reportNames);
    if (reportDiff.missing.length > 0 || reportDiff.extra.length > 0) {
      errors.push(
        `[A5] layered-recording-report.json icon mismatch vs upstream: missing=${reportDiff.missing.length}, extra=${reportDiff.extra.length}`,
      );
    }
    if (report.summary?.totalIcons !== layeredUp.names.length) {
      errors.push(
        `[A5] layered-recording-report.json summary.totalIcons (${report.summary?.totalIcons}) != upstream layered count (${layeredUp.names.length})`,
      );
    }
    if (report.summary?.allWithinTolerance !== true) {
      errors.push('[A5] layered-recording-report.json summary.allWithinTolerance is not true');
    }
    const shapeTol = report.config?.shapeTolerance ?? 0.08;
    const opacityTol = report.config?.opacityTolerance ?? 0.02;
    for (const ic of report.icons || []) {
      if (!Array.isArray(ic.tracks) || ic.tracks.length === 0) {
        errors.push(`[A5] Layered icon '${ic.name}' has 0 recorded tracks`);
        continue;
      }
      for (const tr of ic.tracks) {
        if (tr.maxShapeError > shapeTol || tr.maxOpacityError > opacityTol) {
          errors.push(
            `[A5] Layered icon '${ic.name}' track (${tr.from}->${tr.to}) exceeds tolerance: shape=${tr.maxShapeError}, opacity=${tr.maxOpacityError}`,
          );
        }
      }
    }
  }

  const totalIcons =
    styleStats.layered.upstreamCount +
    styleStats.duotone.upstreamCount +
    styleStats.line.upstreamCount;

  return {
    id: 'A5',
    passed: errors.length === 0,
    stats: {
      totalIcons,
      layered: styleStats.layered,
      duotone: styleStats.duotone,
      line: styleStats.line,
      layeredReportIcons,
      layeredReportTracks,
    },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a5-icon-manifests.mjs')) {
  const res = await checkA5();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
