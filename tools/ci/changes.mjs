#!/usr/bin/env node
// Decides how much verification a change needs, from the files it touches.
//
//   --base <rev>   compare <rev> with HEAD (committed changes)
//   --worktree     compare HEAD with the working tree, untracked files included
//   --full         skip detection and request everything
//   --out <dir>    where the per-style changed icon lists are written
//
// With no usable base the answer is always "everything". Flags are appended to
// $GITHUB_OUTPUT when it is set:
//   skip         only documentation changed; nothing to verify
//   deep         hand-written code, tooling or build files changed
//   parity_full  every icon must be compared, not only the changed ones
//   regen        converter output must be regenerated and compared
//   native       the Kotlin/Native tests must run

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const STYLES = ['layered', 'duotone', 'line'];
const SUBMODULE = 'upstream/kubai-icons';
// Above this many changed layered icons the sharded full run is the faster one.
const LAYERED_INCREMENTAL_LIMIT = 300;

const DOCS = /(^|\/)[^/]+\.(md|txt)$|^docs\/|^LICENSE|^\.gitignore$|^\.gitattributes$/;
const ICON = /^kubai-icons-(layered|duotone|line)\/src\/commonMain\/kotlin\/io\/github\/cuberwu\/kubai\/icons\/\1\/generated\/([^/]+)\.kt$/;
const DATA = /^kubai-icons-(layered|duotone|line)\/src\/commonMain\/kotlin\/io\/github\/cuberwu\/kubai\/icons\/\1\/Kubai[A-Za-z]+Catalog\.kt$|^tools\/converter\/(manifests|reports)\//;
const CONVERTER = /^tools\/converter\//;
// Anything here can change what every icon renders to.
const ENGINE = /^kubai-icons-(core|layered|duotone|line)\/|^tools\/(converter|parity|ci)\/|^gradle\/|^gradlew|^(build|settings)\.gradle\.kts$|^gradle\.properties$|^\.github\//;
const NATIVE = /^kubai-icons-core\/|^gradle\/|^(build|settings)\.gradle\.kts$|^gradle\.properties$|^\.github\//;

function git(args, cwd = REPO_ROOT) {
  return execFileSync('git', args, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
}

function tryGit(args, cwd) {
  try {
    return git(args, cwd);
  } catch {
    return null;
  }
}

function parseArgs(argv) {
  const opts = { base: null, worktree: false, full: false, out: path.join(REPO_ROOT, '.tmp', 'changes') };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--base' && i + 1 < argv.length) opts.base = argv[++i] || null;
    else if (arg === '--worktree') opts.worktree = true;
    else if (arg === '--full') opts.full = true;
    else if (arg === '--out' && i + 1 < argv.length) opts.out = path.resolve(argv[++i]);
    else throw new Error(`Unknown argument: ${arg}`);
  }
  return opts;
}

/** Returns [{ status, file }] or null when the comparison cannot be made. */
function changedFiles(opts) {
  if (opts.worktree) {
    return git(['status', '--porcelain', '--untracked-files=all', '--no-renames']).split('\n').filter(Boolean)
      .map((line) => ({ status: line.slice(0, 2).includes('D') ? 'D' : 'M', file: line.slice(3) }));
  }
  if (!opts.base || tryGit(['cat-file', '-e', `${opts.base}^{commit}`]) === null) return null;
  if (tryGit(['merge-base', '--is-ancestor', opts.base, 'HEAD']) === null) return null;
  return git(['diff', '--name-status', '--no-renames', opts.base, 'HEAD']).split('\n').filter(Boolean)
    .map((line) => {
      const [status, file] = line.split('\t');
      return { status, file };
    });
}

/** True when the only edit to gradle.properties is the library version. */
function onlyVersionChanged(opts) {
  const range = opts.worktree ? ['HEAD'] : [opts.base, 'HEAD'];
  const diff = tryGit(['diff', '--unified=0', ...range, '--', 'gradle.properties']);
  if (diff === null) return false;
  const edits = diff.split('\n').filter((l) => /^[+-]/.test(l) && !/^(\+\+\+|---)/.test(l));
  return edits.length > 0 && edits.every((l) => /^[+-]kubaiIconsVersion=/.test(l));
}

/**
 * True when the upstream update touches the code that draws the reference images.
 * Icons whose generated data did not change could then stop matching, so the
 * changed-icon shortcut is no longer safe.
 */
function upstreamEngineChanged(opts) {
  const before = tryGit(['ls-tree', opts.worktree ? 'HEAD' : opts.base, SUBMODULE])?.split(/\s+/)[2];
  const cwd = path.join(REPO_ROOT, SUBMODULE);
  const after = tryGit(['rev-parse', 'HEAD'], cwd)?.trim();
  if (!before || !after) return true;
  if (before === after) return false;
  if (tryGit(['cat-file', '-e', `${before}^{commit}`], cwd) === null) {
    tryGit(['fetch', '--quiet', '--depth=1', 'origin', before], cwd);
  }
  const diff = tryGit(['diff', '--name-only', before, after, '--', 'packages/core/src'], cwd);
  return diff === null || diff.trim().length > 0;
}

function iconNamesByFile(style) {
  const manifest = JSON.parse(fs.readFileSync(path.join(REPO_ROOT, 'tools', 'converter', 'manifests', `${style}.json`), 'utf8'));
  const pascal = (name) => name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
  return new Map(manifest.names.map((name) => [pascal(name), name]));
}

function decide(opts) {
  const everything = (reason) => ({
    skip: false, deep: true, parity_full: true, regen: true, native: true, reason,
    icons: Object.fromEntries(STYLES.map((s) => [s, []])),
  });
  if (opts.full) return everything('full run requested');
  const files = changedFiles(opts);
  if (files === null) return everything('no usable base revision');

  const icons = Object.fromEntries(STYLES.map((s) => [s, new Set()]));
  const names = Object.fromEntries(STYLES.map((s) => [s, iconNamesByFile(s)]));
  const reasons = [];
  let deep = false;
  let parityFull = false;
  let regen = false;
  let native = false;
  let relevant = 0;

  for (const { status, file } of files) {
    if (DOCS.test(file)) continue;
    relevant++;
    const icon = ICON.exec(file);
    if (icon) {
      regen = true;
      const name = names[icon[1]].get(icon[2]);
      if (name) icons[icon[1]].add(name);
      else if (status !== 'D') {
        parityFull = true;
        reasons.push(`${file} is not in the ${icon[1]} manifest`);
      }
      continue;
    }
    if (DATA.test(file)) {
      regen = true;
      continue;
    }
    if (file === SUBMODULE) {
      regen = true;
      if (upstreamEngineChanged(opts)) {
        parityFull = true;
        reasons.push('upstream packages/core/src changed');
      }
      continue;
    }
    if (file === 'gradle.properties' && onlyVersionChanged(opts)) continue;

    deep = true;
    if (CONVERTER.test(file) || file.startsWith('.github/')) regen = true;
    if (NATIVE.test(file)) native = true;
    if (ENGINE.test(file) && !parityFull) {
      parityFull = true;
      reasons.push(`${file} can affect every icon`);
    }
  }

  if (icons.layered.size > LAYERED_INCREMENTAL_LIMIT) {
    parityFull = true;
    reasons.push(`${icons.layered.size} layered icons changed`);
  }

  return {
    skip: relevant === 0,
    deep,
    parity_full: parityFull,
    regen,
    native,
    reason: reasons.join('; ') || (relevant === 0 ? 'documentation only' : 'generated icon data only'),
    icons: Object.fromEntries(STYLES.map((s) => [s, [...icons[s]].sort()])),
  };
}

const opts = parseArgs(process.argv.slice(2));
const decision = decide(opts);

fs.rmSync(opts.out, { recursive: true, force: true });
fs.mkdirSync(opts.out, { recursive: true });
for (const style of STYLES) {
  fs.writeFileSync(path.join(opts.out, `${style}.txt`), decision.icons[style].map((n) => `${n}\n`).join(''), 'utf8');
}

const flags = ['skip', 'deep', 'parity_full', 'regen', 'native'];
console.log(`[changes] ${flags.map((f) => `${f}=${decision[f]}`).join(' ')}`);
console.log(`[changes] changed icons: ${STYLES.map((s) => `${s}=${decision.icons[s].length}`).join(' ')}`);
console.log(`[changes] ${decision.reason}`);
if (process.env.GITHUB_OUTPUT) {
  fs.appendFileSync(process.env.GITHUB_OUTPUT, flags.map((f) => `${f}=${decision[f]}\n`).join(''));
}
