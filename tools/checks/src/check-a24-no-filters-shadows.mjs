#!/usr/bin/env node
// Structural check A24:
// - Drawing/core code contains NO blur or shadow API calls.
// - Converter ignores/strips SVG filter attributes & definitions when encountered.
// - Generated icon data contains NO filter definitions or filter attributes.

import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { DATA_MODULES, REPO_ROOT, rel, walkFiles } from './common.mjs';

const FORBIDDEN_DRAW_APIS = [
  { name: 'BlurEffect', re: /\bBlurEffect\b/ },
  { name: 'BlurMaskFilter', re: /\bBlurMaskFilter\b/ },
  { name: 'setMaskFilter', re: /\bsetMaskFilter\b/ },
  { name: 'setShadowLayer', re: /\bsetShadowLayer\b/ },
  { name: 'Shadow(', re: /\bShadow\s*\(/ },
  { name: 'drawShadow', re: /\bdrawShadow\b/ },
  { name: 'dropShadow', re: /\bdropShadow\b/ },
  { name: 'innerShadow', re: /\binnerShadow\b/ },
  { name: '.blur(', re: /\.blur\s*\(/ },
  { name: '.shadow(', re: /\.shadow\s*\(/ },
  { name: 'RenderEffect', re: /\bRenderEffect\b/ },
  { name: 'feGaussianBlur', re: /\bfeGaussianBlur\b/i },
  { name: 'feDropShadow', re: /\bfeDropShadow\b/i },
  { name: 'portableShadow', re: /\bportableShadow\b/ },
];

export async function checkA24(repoRoot = REPO_ROOT) {
  const errors = [];
  let coreFilesScanned = 0;
  let generatedFilesScanned = 0;

  // 1. Check all non-test core Kotlin files for blur/shadow APIs
  const coreSrcSets = ['commonMain', 'androidMain', 'desktopMain'];
  for (const ss of coreSrcSets) {
    const dir = path.join(repoRoot, 'kubai-icons-core', 'src', ss);
    for (const file of walkFiles(dir).filter((f) => f.endsWith('.kt'))) {
      coreFilesScanned++;
      const text = fs.readFileSync(file, 'utf8');
      // Strip comments so doc comments explaining "no shadow" don't false-positive,
      // while all executable code is strictly checked.
      const codeOnly = text
        .replace(/\/\*[\s\S]*?\*\//g, '')
        .replace(/\/\/.*$/gm, '');
      for (const rule of FORBIDDEN_DRAW_APIS) {
        if (rule.re.test(codeOnly)) {
          errors.push(`[A24] Forbidden blur/shadow call '${rule.name}' in ${rel(file, repoRoot)}`);
        }
      }
    }
  }

  // 2. Verify converter's filter sanitizer actively ignores/strips filter attributes & tags
  const sanitizePath = path.join(repoRoot, 'tools', 'converter', 'src', 'svg-sanitize.mjs');
  if (!fs.existsSync(sanitizePath)) {
    errors.push('[A24] Missing converter sanitizer tools/converter/src/svg-sanitize.mjs');
  } else {
    const { stripSvgFilters, stripFilterFields, containsSvgFilter } = await import(pathToFileURL(sanitizePath).href);
    const sampleSvg = '<defs><filter id="sh-k"><feGaussianBlur stdDeviation="2"/></filter></defs>'
      + '<g filter="url(#sh-k)"><path d="M0 0H10" style="filter:drop-shadow(0 2px 2px #000);fill:#fff"/></g>';
    const sanitizedSvg = stripSvgFilters(sampleSvg);
    if (containsSvgFilter(sanitizedSvg)) {
      errors.push(`[A24] Converter stripSvgFilters failed to remove filter markup: ${sanitizedSvg}`);
    }
    const sanitizedObj = stripFilterFields({ name: 'x', filter: 'url(#sh-k)', layers: [{ d: 'M0 0', filter: 'blur(2px)' }] });
    if ('filter' in sanitizedObj || 'filter' in sanitizedObj.layers[0]) {
      errors.push('[A24] Converter stripFilterFields failed to remove filter property');
    }
  }

  // 3. Verify generated icon data contains NO filter definitions or attributes
  // Note: use word boundary `\bfilter\s*=` so `_filter = it` (backing field of icon named "filter") is not falsely matched.
  for (const mod of DATA_MODULES) {
    const genDir = path.join(repoRoot, mod, 'src', 'commonMain');
    for (const file of walkFiles(genDir).filter((f) => f.endsWith('.kt'))) {
      generatedFilesScanned++;
      const text = fs.readFileSync(file, 'utf8');
      if (/<filter\b|\bfilter\s*=|\bfilters\s*=|feGaussianBlur|feDropShadow|url\(#(?:sh|hi)-/i.test(text)) {
        errors.push(`[A24] Filter attribute or definition found in generated data: ${rel(file, repoRoot)}`);
      }
    }
  }

  return {
    id: 'A24',
    passed: errors.length === 0,
    stats: { coreFilesScanned, generatedFilesScanned },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a24-no-filters-shadows.mjs')) {
  const res = await checkA24();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
