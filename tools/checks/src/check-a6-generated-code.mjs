#!/usr/bin/env node
// Structural check A6:
// - Every generated icon is an independent top-level property (one per file) under `generated/`.
// - Each data module may expose ONLY one opt-in, tree-shakeable catalog object (`Kubai*Catalog.kt`)
//   annotated with `@KubaiFullCatalogApi` outside `generated/`.
// - No other aggregating class/object/collection or unguarded string-lookup API exists.
// - Every generated file header contains the "自动生成" marker.
// - No hardcoded primary color hex values in generated icon data.

import fs from 'node:fs';
import path from 'node:path';
import { DATA_MODULES, REPO_ROOT, rel, walkFiles } from './common.mjs';

// Upstream reference primary blue and derived reference tint hexes that MUST NEVER be hardcoded in icon data.
const FORBIDDEN_PRIMARY_HEXES = [
  '5393FF', '93BBFF', '7FAEFF', 'CCDFFF', 'ADCBFF', '81B0FF',
  '4389FF', '97BEFF', 'B2CEFF', '89B5FF', 'D3E2FC', '2F6FE0', '8AB6FF',
];
const PRIMARY_HEX_RE = new RegExp(`(?:#|0x(?:FF)?)(?:${FORBIDDEN_PRIMARY_HEXES.join('|')})\\b`, 'i');

const EXPECTED_CATALOG_BY_MODULE = {
  'kubai-icons-layered': {
    relPath: 'kubai-icons-layered/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/layered/KubaiLayeredCatalog.kt',
    objectName: 'KubaiLayeredCatalog',
  },
  'kubai-icons-duotone': {
    relPath: 'kubai-icons-duotone/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/duotone/KubaiDuotoneCatalog.kt',
    objectName: 'KubaiDuotoneCatalog',
  },
  'kubai-icons-line': {
    relPath: 'kubai-icons-line/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/line/KubaiLineCatalog.kt',
    objectName: 'KubaiLineCatalog',
  },
};

export function checkA6(repoRoot = REPO_ROOT) {
  const errors = [];
  let generatedKtCount = 0;
  let catalogCount = 0;

  for (const mod of DATA_MODULES) {
    const commonMainDir = path.join(repoRoot, mod, 'src', 'commonMain');
    const ktFiles = walkFiles(commonMainDir).filter((f) => f.endsWith('.kt'));
    const expectedCatalog = EXPECTED_CATALOG_BY_MODULE[mod];
    let sawCatalog = false;

    for (const file of ktFiles) {
      const r = rel(file, repoRoot);
      const text = fs.readFileSync(file, 'utf8');
      const lines = text.split(/\r?\n/);

      if (expectedCatalog && r === expectedCatalog.relPath) {
        sawCatalog = true;
        catalogCount++;
        if (!lines[0] || !lines[0].includes('自动生成')) {
          errors.push(`[A6] Missing '自动生成' header on line 1 of ${r}`);
        }
        if (!/@KubaiFullCatalogApi\b/.test(text)) {
          errors.push(`[A6] Catalog ${r} must be annotated with @KubaiFullCatalogApi`);
        }
        const objRe = new RegExp(`^object\\s+${expectedCatalog.objectName}\\s*:\\s*KubaiIconCatalog\\b`, 'm');
        if (!objRe.test(text)) {
          errors.push(`[A6] Catalog ${r} must declare 'object ${expectedCatalog.objectName} : KubaiIconCatalog'`);
        }
        const hexMatch = PRIMARY_HEX_RE.exec(text);
        if (hexMatch) {
          errors.push(`[A6] Hardcoded primary color hex '${hexMatch[0]}' in ${r}`);
        }
        if (/\bColor\s*\(/.test(text)) {
          errors.push(`[A6] Hardcoded Compose Color(...) literal in catalog file: ${r}`);
        }
        continue;
      }

      generatedKtCount++;

      // 1. Must be under generated/ and have "自动生成" header on line 1
      if (!r.includes('/generated/')) {
        errors.push(`[A6] Data module Kotlin file outside generated/: ${r}`);
      }
      if (!lines[0] || !lines[0].includes('自动生成')) {
        errors.push(`[A6] Missing '自动生成' header on line 1 of ${r}`);
      }

      // 2. Exactly ONE public top-level `val <Name>: KubaiIconData`
      const topLevelVals = [...text.matchAll(/^(?:public\s+)?val\s+([A-Za-z0-9_]+)\s*:\s*KubaiIconData\b/gm)];
      if (topLevelVals.length !== 1) {
        errors.push(`[A6] Expected exactly 1 top-level KubaiIconData val in ${r}, found ${topLevelVals.length}`);
      }

      // 3. No class/object/interface/enum or aggregating collection of KubaiIconData
      if (/^(?:public\s+|internal\s+)?(?:data\s+|sealed\s+|enum\s+)?(?:class|object|interface)\s+/m.test(text)) {
        errors.push(`[A6] Forbidden class/object/interface declaration in generated data file: ${r}`);
      }
      if (/(?:List|Set|Map|Array|Collection)<\s*(?:[^>,]+,\s*)?KubaiIconData\s*>/.test(text)) {
        errors.push(`[A6] Forbidden collection of KubaiIconData in ${r}`);
      }

      // 4. No public function in data packages (prevents unguarded string-lookup APIs)
      if (/^(?:public\s+)?fun\s+/m.test(text)) {
        errors.push(`[A6] Forbidden public function in generated data file: ${r}`);
      }

      // 5. No hardcoded primary color hex values or Color(...) literals
      const hexMatch = PRIMARY_HEX_RE.exec(text);
      if (hexMatch) {
        errors.push(`[A6] Hardcoded primary color hex '${hexMatch[0]}' in ${r}`);
      }
      if (/\bColor\s*\(/.test(text)) {
        errors.push(`[A6] Hardcoded Compose Color(...) literal in generated data file: ${r}`);
      }
    }

    if (expectedCatalog && !sawCatalog) {
      errors.push(`[A6] Missing tree-shakeable catalog file: ${expectedCatalog.relPath}`);
    }
  }

  // Also ensure kubai-icons-core commonMain exposes NO public string-lookup function returning KubaiIconData
  const coreCommonMain = path.join(repoRoot, 'kubai-icons-core', 'src', 'commonMain');
  for (const file of walkFiles(coreCommonMain).filter((f) => f.endsWith('.kt'))) {
    const text = fs.readFileSync(file, 'utf8');
    if (/^(?:public\s+)?fun\s+\w+\s*\([^)]*String[^)]*\)\s*:\s*KubaiIconData\??/m.test(text)) {
      errors.push(`[A6] Forbidden public string-lookup function returning KubaiIconData in ${rel(file, repoRoot)}`);
    }
  }

  if (generatedKtCount === 0) {
    errors.push('[A6] Expected generated Kotlin icon files (at least duotone), but found 0');
  }

  return {
    id: 'A6',
    passed: errors.length === 0,
    stats: { generatedKtCount, catalogCount },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a6-generated-code.mjs')) {
  const res = checkA6();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
