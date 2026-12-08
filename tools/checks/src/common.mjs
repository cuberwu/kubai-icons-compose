import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');

export const LIB_MODULES = [
  'kubai-icons-core',
  'kubai-icons-layered',
  'kubai-icons-duotone',
  'kubai-icons-line',
];

export const DATA_MODULES = [
  'kubai-icons-layered',
  'kubai-icons-duotone',
  'kubai-icons-line',
];

export function walkFiles(dir, { excludeDirs = new Set(['.git', 'node_modules', 'build', '.gradle', 'upstream']) } = {}) {
  const results = [];
  if (!fs.existsSync(dir)) return results;
  const entries = fs.readdirSync(dir, { withFileTypes: true }).sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      if (excludeDirs.has(entry.name)) continue;
      results.push(...walkFiles(full, { excludeDirs }));
    } else if (entry.isFile()) {
      results.push(full);
    }
  }
  return results;
}

export function walkDirs(dir, { excludeDirs = new Set(['.git', 'node_modules', 'build', '.gradle', 'upstream']) } = {}) {
  const results = [];
  if (!fs.existsSync(dir)) return results;
  const entries = fs.readdirSync(dir, { withFileTypes: true }).sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      if (excludeDirs.has(entry.name)) continue;
      results.push(full);
      results.push(...walkDirs(full, { excludeDirs }));
    }
  }
  return results;
}

export function rel(p, root = REPO_ROOT) {
  return path.relative(root, p).replace(/\\/g, '/');
}
