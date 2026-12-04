#!/usr/bin/env node
// Structural check A16 & A17 & A20 & R12:
// - A17: ZERO `clickable` or `pointerInput` (or gesture/hover touch handlers) anywhere in kubai-icons-core/src/.
// - A16: Public `KubaiIcon` parameters correspond 1-to-1 with D4/R6, with no extra appearance parameters,
//        default size = 24.dp, default color = LocalContentColor.current, and mutually exclusive `hover` vs `playHandle`.
// - A20: No repeated-click policy parameter on `KubaiIcon` or `KubaiPlayHandle`.
// - R12: No hardcoded `700` duration constant in kubai-icons-core/src/commonMain/ motion/component files.

import fs from 'node:fs';
import path from 'node:path';
import { REPO_ROOT, rel, walkFiles } from './common.mjs';

function stripKotlinComments(src) {
  let out = '';
  let i = 0;
  let inString = false;
  let inRawString = false;
  while (i < src.length) {
    if (inRawString) {
      if (src.startsWith('"""', i)) {
        inRawString = false;
        out += '"""';
        i += 3;
      } else {
        out += src[i++];
      }
      continue;
    }
    if (inString) {
      if (src[i] === '\\' && i + 1 < src.length) {
        out += src[i] + src[i + 1];
        i += 2;
      } else if (src[i] === '"') {
        inString = false;
        out += '"';
        i++;
      } else {
        out += src[i++];
      }
      continue;
    }
    if (src.startsWith('"""', i)) {
      inRawString = true;
      out += '"""';
      i += 3;
    } else if (src[i] === '"') {
      inString = true;
      out += '"';
      i++;
    } else if (src.startsWith('//', i)) {
      while (i < src.length && src[i] !== '\n') i++;
    } else if (src.startsWith('/*', i)) {
      let depth = 1;
      i += 2;
      while (i < src.length && depth > 0) {
        if (src.startsWith('/*', i)) { depth++; i += 2; }
        else if (src.startsWith('*/', i)) { depth--; i += 2; }
        else i++;
      }
    } else {
      out += src[i++];
    }
  }
  return out;
}

function extractPublicKubaiIconOverloads(cleanCode) {
  const overloads = [];
  const re = /(?:^|\n)((?:@[^\r\n]+\r?\n)*)(?:public\s+)?fun\s+KubaiIcon\s*\(/g;
  let m;
  while ((m = re.exec(cleanCode))) {
    // Kotlin hides binary compatibility bridges from overload resolution.
    if (/@Deprecated\([^\n]*\blevel\s*=\s*DeprecationLevel\.HIDDEN\b/.test(m[1])) continue;

    let idx = m.index + m[0].length;
    let depth = 1;
    while (idx < cleanCode.length && depth > 0) {
      const ch = cleanCode[idx];
      if (ch === '(') depth++;
      else if (ch === ')') depth--;
      idx++;
    }
    const paramBlock = cleanCode.slice(m.index + m[0].length, idx - 1);
    const params = [];
    let cur = '';
    let pDepth = 0;
    for (const ch of paramBlock) {
      if (ch === '(' || ch === '<') pDepth++;
      else if (ch === ')' || ch === '>') pDepth--;
      if (ch === ',' && pDepth === 0) {
        if (cur.trim()) params.push(cur.trim());
        cur = '';
      } else {
        cur += ch;
      }
    }
    if (cur.trim()) params.push(cur.trim());

    const parsed = params.map((p) => {
      const pm = /^([A-Za-z_][A-Za-z0-9_]*)\s*:\s*([^=]+?)(?:\s*=\s*(.+))?$/.exec(p.replace(/\s+/g, ' '));
      if (!pm) return { raw: p, name: null, type: null, defaultVal: null };
      return {
        raw: p,
        name: pm[1],
        type: pm[2].trim(),
        defaultVal: pm[3]?.trim() ?? null,
      };
    });
    overloads.push(parsed);
  }
  return overloads;
}

export function checkA16A17(repoRoot = REPO_ROOT) {
  const errors = [];
  let coreMainFilesScanned = 0;

  // 1. A17: ZERO clickable / pointerInput in kubai-icons-core main source sets
  const coreSrcSets = ['commonMain', 'androidMain', 'desktopMain'];
  const forbiddenTouch = [
    { name: 'clickable', re: /\bclickable\b/ },
    { name: 'combinedClickable', re: /\bcombinedClickable\b/ },
    { name: 'pointerInput', re: /\bpointerInput\b/ },
    { name: 'detectTapGestures', re: /\bdetectTapGestures\b/ },
    { name: 'onPointerEvent', re: /\bonPointerEvent\b/ },
    { name: 'hoverable', re: /\bhoverable\b/ },
  ];

  for (const ss of coreSrcSets) {
    const dir = path.join(repoRoot, 'kubai-icons-core', 'src', ss);
    for (const file of walkFiles(dir).filter((f) => f.endsWith('.kt'))) {
      coreMainFilesScanned++;
      const raw = fs.readFileSync(file, 'utf8');
      const clean = stripKotlinComments(raw);
      for (const rule of forbiddenTouch) {
        if (rule.re.test(clean)) {
          errors.push(`[A17] Forbidden touch/pointer symbol '${rule.name}' in ${rel(file, repoRoot)}`);
        }
      }
    }
  }

  // 2. A16 & A20: Audit public KubaiIcon overloads against D4/R6
  const kubaiIconPath = path.join(
    repoRoot,
    'kubai-icons-core',
    'src',
    'commonMain',
    'kotlin',
    'io',
    'github',
    'cuberwu',
    'kubai',
    'icons',
    'KubaiIcon.kt',
  );
  const kubaiIconClean = stripKotlinComments(fs.readFileSync(kubaiIconPath, 'utf8'));
  const overloads = extractPublicKubaiIconOverloads(kubaiIconClean);

  const expectedHoverParams = [
    'icon', 'modifier', 'size', 'color', 'variant', 'strokeWidth', 'badgeColor', 'contentDescription', 'hover', 'active', 'background', 'light',
  ];
  const expectedPlayParams = [
    'icon', 'playHandle', 'modifier', 'size', 'color', 'variant', 'strokeWidth', 'badgeColor', 'contentDescription', 'active', 'background', 'light',
  ];
  const expectedProgressParams = [
    'icon', 'progress', 'modifier', 'size', 'color', 'variant', 'strokeWidth', 'badgeColor', 'contentDescription', 'active', 'background', 'light',
  ];

  if (overloads.length !== 3) {
    errors.push(`[A16] Expected exactly 3 public KubaiIcon overloads (hover, playHandle, progress), found ${overloads.length}`);
  } else {
    const hoverOv = overloads.find((o) => o.some((p) => p.name === 'hover'));
    const playOv = overloads.find((o) => o.some((p) => p.name === 'playHandle'));
    const progressOv = overloads.find((o) => o.some((p) => p.name === 'progress'));

    if (!hoverOv) {
      errors.push('[A16] Missing public KubaiIcon overload with controlled `hover` parameter');
    } else {
      const names = hoverOv.map((p) => p.name);
      if (JSON.stringify(names) !== JSON.stringify(expectedHoverParams)) {
        errors.push(`[A16] Hover overload params mismatch: expected ${JSON.stringify(expectedHoverParams)}, got ${JSON.stringify(names)}`);
      }
      if (hoverOv.some((p) => p.name === 'playHandle' || p.name === 'progress')) {
        errors.push('[A16] Hover overload must not also accept `playHandle` or `progress` (R6/R19 mutual exclusion)');
      }
      const hoverParam = hoverOv.find((p) => p.name === 'hover');
      if (hoverParam?.type !== 'Boolean' || hoverParam?.defaultVal !== 'false') {
        errors.push(`[A16] Expected hover: Boolean = false, got '${hoverParam?.type} = ${hoverParam?.defaultVal}'`);
      }
    }

    if (!playOv) {
      errors.push('[A16] Missing public KubaiIcon overload with `playHandle` parameter');
    } else {
      const names = playOv.map((p) => p.name);
      if (JSON.stringify(names) !== JSON.stringify(expectedPlayParams)) {
        errors.push(`[A16] PlayHandle overload params mismatch: expected ${JSON.stringify(expectedPlayParams)}, got ${JSON.stringify(names)}`);
      }
      if (playOv.some((p) => p.name === 'hover' || p.name === 'progress')) {
        errors.push('[A16] PlayHandle overload must not also accept `hover` or `progress` (R6/R19 mutual exclusion)');
      }
      const playParam = playOv.find((p) => p.name === 'playHandle');
      if (playParam?.type !== 'KubaiPlayHandle' || playParam?.defaultVal !== null) {
        errors.push(`[A16] Expected required playHandle: KubaiPlayHandle, got '${playParam?.type} = ${playParam?.defaultVal}'`);
      }
    }

    if (!progressOv) {
      errors.push('[A16] Missing public KubaiIcon overload with static `progress` parameter');
    } else {
      const names = progressOv.map((p) => p.name);
      if (JSON.stringify(names) !== JSON.stringify(expectedProgressParams)) {
        errors.push(`[A16] Progress overload params mismatch: expected ${JSON.stringify(expectedProgressParams)}, got ${JSON.stringify(names)}`);
      }
      if (progressOv.some((p) => p.name === 'hover' || p.name === 'playHandle')) {
        errors.push('[A16] Progress overload must not also accept `hover` or `playHandle` (R6/R19 mutual exclusion)');
      }
      const progressParam = progressOv.find((p) => p.name === 'progress');
      if (progressParam?.type !== 'Float' || progressParam?.defaultVal !== null) {
        errors.push(`[A16] Expected required progress: Float, got '${progressParam?.type} = ${progressParam?.defaultVal}'`);
      }
    }

    // Check shared defaults across all 3 overloads
    for (const ov of overloads) {
      const byName = Object.fromEntries(ov.map((p) => [p.name, p]));
      if (byName.size?.defaultVal !== '24.dp') {
        errors.push(`[A16] Expected size default '24.dp', got '${byName.size?.defaultVal}'`);
      }
      if (byName.color?.defaultVal !== 'LocalContentColor.current') {
        errors.push(`[A16] Expected color default 'LocalContentColor.current', got '${byName.color?.defaultVal}'`);
      }
      if (byName.strokeWidth?.defaultVal !== '2f') {
        errors.push(`[A16] Expected strokeWidth default '2f', got '${byName.strokeWidth?.defaultVal}'`);
      }
      if (byName.background?.type !== 'Color?' || byName.background?.defaultVal !== 'null') {
        errors.push(`[A16] Expected background: Color? = null, got '${byName.background?.type} = ${byName.background?.defaultVal}'`);
      }
      if (byName.light?.type !== 'Color?' || byName.light?.defaultVal !== 'null') {
        errors.push('[A16] Expected light: Color? = null');
      }
      if (byName.badgeColor?.defaultVal !== 'KubaiBadgeColor.Default') {
        errors.push(`[A16] Expected badgeColor default 'KubaiBadgeColor.Default', got '${byName.badgeColor?.defaultVal}'`);
      }
      if (byName.contentDescription?.defaultVal !== 'null') {
        errors.push(`[A16] Expected contentDescription default 'null', got '${byName.contentDescription?.defaultVal}'`);
      }
      if (byName.active?.type !== 'Boolean' || byName.active?.defaultVal !== 'false') {
        errors.push(`[A16] Expected active: Boolean = false, got '${byName.active?.type} = ${byName.active?.defaultVal}'`);
      }
    }
  }

  // 3. A20: KubaiPlayHandle has no constructor params and play() takes no params
  const optionsPath = path.join(
    repoRoot,
    'kubai-icons-core',
    'src',
    'commonMain',
    'kotlin',
    'io',
    'github',
    'cuberwu',
    'kubai',
    'icons',
    'KubaiOptions.kt',
  );
  const optionsClean = stripKotlinComments(fs.readFileSync(optionsPath, 'utf8'));
  if (!/class\s+KubaiPlayHandle\s*\{/.test(optionsClean)) {
    errors.push('[A20] KubaiPlayHandle must have no constructor parameters');
  }
  if (!/\bfun\s+play\s*\(\s*\)/.test(optionsClean)) {
    errors.push('[A20] KubaiPlayHandle.play() must take zero parameters');
  }

  // 4. R12: No hardcoded 700 duration constant in PlayMotion / KubaiIcon / KubaiOptions / LayeredMotion / DuotoneMotion
  const noHardcoded700Files = [
    'kubai-icons-core/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/KubaiIcon.kt',
    'kubai-icons-core/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/KubaiOptions.kt',
    'kubai-icons-core/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/motion/PlayMotion.kt',
    'kubai-icons-core/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/motion/LayeredMotion.kt',
    'kubai-icons-core/src/commonMain/kotlin/io/github/cuberwu/kubai/icons/motion/DuotoneMotion.kt',
  ];
  for (const relPath of noHardcoded700Files) {
    const abs = path.join(repoRoot, relPath);
    const clean = stripKotlinComments(fs.readFileSync(abs, 'utf8'));
    if (/(?<![A-Za-z0-9_])700(?:\.0)?[LfFdD]?(?![A-Za-z0-9_])/.test(clean)) {
      errors.push(`[R12] Hardcoded 700 literal found in ${relPath}; hold end must be computed from forwardDurationMs + 240`);
    }
  }

  return {
    id: 'A16/A17/A20',
    passed: errors.length === 0,
    stats: {
      coreMainFilesScanned,
      kubaiIconOverloads: overloads.length,
    },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a16-a17-component-api.mjs')) {
  const res = checkA16A17();
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
