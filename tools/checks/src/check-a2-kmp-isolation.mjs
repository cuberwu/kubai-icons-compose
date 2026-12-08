#!/usr/bin/env node
// Structural check A2:
// - Four library modules' commonMain contain NO `import android.`, `import androidx.compose.ui.res.`, or `R.drawable`.
// - androidMain and iosMain contain no icon data or drawing logic.
// - Repository contains no `res/drawable` icons.

import fs from 'node:fs';
import path from 'node:path';
import { LIB_MODULES, REPO_ROOT, rel, walkDirs, walkFiles } from './common.mjs';

export function checkA2(repoRoot = REPO_ROOT) {
  const errors = [];
  let commonMainScanned = 0;
  const platformFilesScanned = { androidMain: 0, iosMain: 0 };

  const forbiddenCommonMain = [
    { name: 'import android.', re: /\bimport\s+android\./ },
    { name: 'import platform.', re: /\bimport\s+platform\./ },
    { name: 'import androidx.compose.ui.res.', re: /\bimport\s+androidx\.compose\.ui\.res\./ },
    { name: 'R.drawable', re: /\bR\.drawable\b/ },
  ];

  const forbiddenPlatformMain = [
    { name: 'KubaiIconData', re: /\bKubaiIconData\b/ },
    { name: 'DuotoneBody', re: /\bDuotoneBody\b/ },
    { name: 'LineBody', re: /\bLineBody\b/ },
    { name: 'LayeredBody', re: /\bLayeredBody\b/ },
    { name: 'DrawScope', re: /\bDrawScope\b/ },
    { name: 'Canvas(', re: /\bCanvas\s*\(/ },
    { name: 'drawPath', re: /\bdrawPath\b/ },
    { name: 'drawRect', re: /\bdrawRect\b/ },
    { name: 'drawCircle', re: /\bdrawCircle\b/ },
    { name: 'SvgPathParser', re: /\bSvgPathParser\b/ },
    { name: 'DuotoneRenderer', re: /\bDuotoneRenderer\b/ },
    { name: 'SvgElementRenderer', re: /\bSvgElementRenderer\b/ },
  ];

  for (const mod of LIB_MODULES) {
    const modRoot = path.join(repoRoot, mod);
    if (!fs.existsSync(modRoot)) {
      errors.push(`Missing library module directory: ${mod}`);
      continue;
    }

    const commonMainDir = path.join(modRoot, 'src', 'commonMain');
    for (const file of walkFiles(commonMainDir).filter((f) => f.endsWith('.kt'))) {
      commonMainScanned++;
      const text = fs.readFileSync(file, 'utf8');
      for (const rule of forbiddenCommonMain) {
        if (rule.re.test(text)) {
          errors.push(`[commonMain] Forbidden '${rule.name}' in ${rel(file, repoRoot)}`);
        }
      }
    }

    for (const sourceSet of Object.keys(platformFilesScanned)) {
      const platformDir = path.join(modRoot, 'src', sourceSet);
      for (const file of walkFiles(platformDir).filter((f) => f.endsWith('.kt'))) {
        platformFilesScanned[sourceSet]++;
        const text = fs.readFileSync(file, 'utf8');
        for (const rule of forbiddenPlatformMain) {
          if (rule.re.test(text)) {
            errors.push(`[${sourceSet}] Forbidden icon/drawing symbol '${rule.name}' in ${rel(file, repoRoot)}`);
          }
        }
      }
    }
  }

  for (const dir of walkDirs(repoRoot)) {
    const r = rel(dir, repoRoot);
    if (/(^|\/)res\/drawable([^/]*|$)/i.test(r)) {
      errors.push(`[repo] Forbidden res/drawable directory: ${r}`);
    }
  }

  for (const file of walkFiles(repoRoot)) {
    const r = rel(file, repoRoot);
    if (/(^|\/)res\/drawable[^/]*\/.+/i.test(r)) {
      errors.push(`[repo] Forbidden res/drawable resource file: ${r}`);
    }
  }

  return {
    id: 'A2',
    passed: errors.length === 0,
    stats: {
      commonMainScanned,
      androidMainScanned: platformFilesScanned.androidMain,
      iosMainScanned: platformFilesScanned.iosMain,
    },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a2-kmp-isolation.mjs')) {
  const res = checkA2();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
