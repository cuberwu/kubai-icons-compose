#!/usr/bin/env node
// Structural check A3:
// - Upstream is a git submodule pinned to a readable commit SHA.
// - Neither converter nor parity tool imports or references restricted upstream directories
//   (tools/, tests/, site/, docs/, src/, scripts/, styles/).
// - Repository contains no copy of upstream source code.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { REPO_ROOT, rel, walkFiles } from './common.mjs';

const RESTRICTED_UPSTREAM_DIRS = ['tools', 'tests', 'site', 'docs', 'src', 'scripts', 'styles'];

function runGit(repoRoot, args) {
  return execFileSync('git', args, { cwd: repoRoot, encoding: 'utf8' }).trim();
}

export function checkA3(repoRoot = REPO_ROOT) {
  const errors = [];
  let pinnedCommit = null;
  let scannedToolFiles = 0;

  // 1. Verify .gitmodules declares upstream/kubai-icons
  const gitmodulesPath = path.join(repoRoot, '.gitmodules');
  if (!fs.existsSync(gitmodulesPath)) {
    errors.push('Missing .gitmodules file at repo root');
  } else {
    const gm = fs.readFileSync(gitmodulesPath, 'utf8');
    if (!/path\s*=\s*upstream\/kubai-icons\b/.test(gm)) {
      errors.push('.gitmodules does not declare path = upstream/kubai-icons');
    }
    if (!/url\s*=\s*https:\/\/github\.com\/kubai087\/kubai-icons\.git\b/.test(gm)) {
      errors.push('.gitmodules url does not match https://github.com/kubai087/kubai-icons.git');
    }
  }

  // 2. Verify git index / tree has gitlink (mode 160000) with readable 40-char SHA
  try {
    const stageOut = runGit(repoRoot, ['ls-files', '--stage', 'upstream/kubai-icons']);
    const m = /^160000\s+([0-9a-f]{40})\s+\d+\s+upstream\/kubai-icons$/m.exec(stageOut);
    if (!m) {
      errors.push(`upstream/kubai-icons is not tracked as a 160000 gitlink submodule (got: ${JSON.stringify(stageOut)})`);
    } else {
      pinnedCommit = m[1];
    }

    const upstreamTracked = runGit(repoRoot, ['ls-files', 'upstream/kubai-icons/']);
    if (upstreamTracked && upstreamTracked !== 'upstream/kubai-icons') {
      errors.push(`Found regular tracked files copied inside upstream/kubai-icons/: ${upstreamTracked.split('\n').slice(0, 5).join(', ')}`);
    }

    const subGitDir = runGit(path.join(repoRoot, 'upstream', 'kubai-icons'), ['rev-parse', '--git-dir']);
    const resolvedSubGitDir = path.isAbsolute(subGitDir)
      ? subGitDir
      : path.resolve(path.join(repoRoot, 'upstream', 'kubai-icons'), subGitDir);
    if (fs.existsSync(path.join(resolvedSubGitDir, 'objects', 'info', 'alternates'))) {
      errors.push(`Submodule gitdir contains local alternates file: ${resolvedSubGitDir}/objects/info/alternates`);
    }
  } catch (err) {
    errors.push(`Git submodule verification failed: ${err.message}`);
  }

  // 3. Verify no copy of upstream source files tracked elsewhere in the repo
  try {
    const allTracked = runGit(repoRoot, ['ls-files']).split(/\r?\n/).filter(Boolean);
    for (const file of allTracked) {
      if (file === 'upstream/kubai-icons') continue;
      if (/(^|\/)(icons-duotone|icons-line)\/[^/]+\.json$/.test(file)) {
        errors.push(`Tracked copy of upstream icon JSON detected: ${file}`);
      }
      if (/(^|\/)packages\/core\/src\/(duotone|line|line-motion|color|compose|render|runtime)\.js$/.test(file)) {
        errors.push(`Tracked copy of upstream JS source detected: ${file}`);
      }
    }
  } catch (err) {
    errors.push(`Failed to list tracked git files: ${err.message}`);
  }

  // 4. Verify tools/converter, tools/parity, and tools/sync NEVER import or reference restricted upstream directories
  const toolRoots = [
    path.join(repoRoot, 'tools', 'converter'),
    path.join(repoRoot, 'tools', 'parity'),
    path.join(repoRoot, 'tools', 'sync'),
  ];
  const restrictedJoined = RESTRICTED_UPSTREAM_DIRS.join('|');
  // Matches direct path references like `upstream/kubai-icons/tools/...` or `upstream/kubai-icons/src/...`
  const directPathRe = new RegExp(`upstream[\\\\/]kubai-icons[\\\\/](${restrictedJoined})(?:[\\\\/"'\`]|$)`, 'i');
  // Matches first path segment directly joined under upstreamRoot, e.g. path.join(upstreamRoot, 'tools', ...)
  // Does NOT flag allowed `packages/core/src/...` because the first segment after upstreamRoot is 'packages'.
  const joinExprRe = new RegExp(`(?:upstreamRoot|upstreamDir|UPSTREAM_ROOT)\\s*,\\s*['"\`](${restrictedJoined})(?:[\\\\/"'\`])`, 'i');
  // Matches template literals like `${upstreamRoot}/src/...`
  const templateExprRe = new RegExp(`\\$\\{(?:upstreamRoot|upstreamDir|UPSTREAM_ROOT)\\}[\\\\/](${restrictedJoined})(?:[\\\\/"'\`]|$)`, 'i');

  for (const toolRoot of toolRoots) {
    if (!fs.existsSync(toolRoot)) continue;
    for (const file of walkFiles(toolRoot)) {
      if (!/\.(m?js|cjs|ts|kt|kts)$/i.test(file)) continue;
      scannedToolFiles++;
      const text = fs.readFileSync(file, 'utf8');
      const lines = text.split(/\r?\n/);
      lines.forEach((line, idx) => {
        if (directPathRe.test(line)) {
          errors.push(`[license] Restricted upstream path in ${rel(file, repoRoot)}:${idx + 1}: ${line.trim()}`);
        }
        if (joinExprRe.test(line) || templateExprRe.test(line)) {
          errors.push(`[license] Restricted upstream join in ${rel(file, repoRoot)}:${idx + 1}: ${line.trim()}`);
        }
      });
    }
  }

  return {
    id: 'A3',
    passed: errors.length === 0,
    stats: { pinnedCommit, scannedToolFiles },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a3-upstream-license.mjs')) {
  const res = checkA3();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
