// Reads ONLY MIT-licensed upstream directories:
//   icons/, icons-duotone/, icons-line/, badges/, packages/
// Never imports or executes anything from restricted upstream directories.

import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { asciiCompare } from './naming.mjs';

const ALLOWED_UPSTREAM_DIRS = ['icons', 'icons-duotone', 'icons-line', 'badges', 'packages'];

export function assertValidUpstreamRoot(upstreamRoot) {
  for (const dir of ALLOWED_UPSTREAM_DIRS) {
    const full = path.join(upstreamRoot, dir);
    if (!fs.existsSync(full)) {
      throw new Error(`Expected upstream directory missing: ${full}`);
    }
  }
}

/** Loads all badge modules from `upstream/kubai-icons/badges/` (excluding `_*.js`). */
export async function loadBadges(upstreamRoot) {
  const badgesDir = path.join(upstreamRoot, 'badges');
  const files = fs
    .readdirSync(badgesDir)
    .filter((f) => f.endsWith('.js') && !f.startsWith('_'))
    .sort(asciiCompare);

  const badgesByName = new Map();
  for (const file of files) {
    const mod = await import(pathToFileURL(path.join(badgesDir, file)).href);
    const def = mod.default;
    if (!def || !def.name) {
      throw new Error(`Invalid badge module: ${file}`);
    }
    badgesByName.set(def.name, def);
  }

  const slashMod = await import(pathToFileURL(path.join(badgesDir, '_slash.js')).href);
  return { badgesByName, slash: slashMod.default };
}

/** Loads all duotone JSON definitions sorted deterministically by file name. */
export function loadDuotoneDefinitions(upstreamRoot) {
  const dir = path.join(upstreamRoot, 'icons-duotone');
  const files = fs
    .readdirSync(dir)
    .filter((f) => f.endsWith('.json'))
    .sort(asciiCompare);

  return files.map((file) => {
    const fullPath = path.join(dir, file);
    const raw = JSON.parse(fs.readFileSync(fullPath, 'utf8'));
    const expectedName = file.slice(0, -'.json'.length);
    if (raw.name !== expectedName) {
      throw new Error(`Duotone file '${file}' declares mismatched name '${raw.name}'`);
    }
    return raw;
  });
}

/** Loads sorted line icon names from `icons-line/*.json`. */
export function listLineIconNames(upstreamRoot) {
  const dir = path.join(upstreamRoot, 'icons-line');
  return fs
    .readdirSync(dir)
    .filter((f) => f.endsWith('.json'))
    .map((f) => f.slice(0, -'.json'.length))
    .sort(asciiCompare);
}

/** Loads all line JSON definitions sorted deterministically by file name. */
export function loadLineDefinitions(upstreamRoot) {
  const dir = path.join(upstreamRoot, 'icons-line');
  const files = fs
    .readdirSync(dir)
    .filter((f) => f.endsWith('.json'))
    .sort(asciiCompare);

  return files.map((file) => {
    const fullPath = path.join(dir, file);
    const raw = JSON.parse(fs.readFileSync(fullPath, 'utf8'));
    const expectedName = file.slice(0, -'.json'.length);
    if (raw.name !== expectedName) {
      throw new Error(`Line file '${file}' declares mismatched name '${raw.name}'`);
    }
    return raw;
  });
}

/**
 * Loads layered base icons from `icons/` (excluding `_*.js`) and composes badge & slash
 * variants using upstream `packages/core/src/compose.js` (`withBadge`, `withSlash`) per R2.
 */
export async function loadLayeredCatalog(upstreamRoot) {
  const composeMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'compose.js')).href
  );
  const { withBadge, withSlash } = composeMod;
  const { badgesByName, slash } = await loadBadges(upstreamRoot);

  const iconsDir = path.join(upstreamRoot, 'icons');
  const files = fs
    .readdirSync(iconsDir)
    .filter((f) => f.endsWith('.js') && !f.startsWith('_'))
    .sort(asciiCompare);

  const items = [];
  for (const file of files) {
    const mod = await import(pathToFileURL(path.join(iconsDir, file)).href);
    const base = mod.default;
    if (!base || !base.name) {
      throw new Error(`Invalid layered icon module: ${file}`);
    }
    items.push(base);

    for (const badgeId of base.variants || []) {
      const badge = badgesByName.get(badgeId);
      if (!badge) {
        throw new Error(`Unknown badge '${badgeId}' referenced by layered icon '${base.name}'`);
      }
      items.push(withBadge(base, badge));
    }

    if (base.off) {
      items.push(withSlash(base, slash));
    }
  }

  items.sort((a, b) => asciiCompare(a.name, b.name));
  return items;
}
