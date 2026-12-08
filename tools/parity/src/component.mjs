// Component parity verification suite (A18 & A26, R14).
// Uses ONLY MIT-licensed upstream directories (`packages/core/src/`, `icons/`, `icons-duotone/`, `icons-line/`, `badges/`).
//
// Coverage:
// - A18: `bookmark` and all badged `bookmark-*` tap icons across ALL 4 `(active, hover)` combinations
//        in both `color` and `soft` variants, PLUS all 12 pairwise animated transitions on `bookmark`
//        at 9 progress moments (`k = 0/8 .. 8/8`) compared pixel-by-pixel against upstream.
// - A26: `badgeColor` (`default`, `semantic`, custom `#7C3AED`, custom `#0EA5E9`) across ALL 3 styles
//        (`layered`, `duotone`, `line`), multiple icon colors (`#5393FF`, `#111827`, `#E11D48`),
//        and multiple style variants (`color`/`soft`, `outline`/`line-duo`/`fill`/`solid-tint`).

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { Resvg } from '@resvg/resvg-js';
import { PARITY_CONFIG } from './config.mjs';
import { comparePngBuffers, writeDiffPng } from './compare.mjs';
import { createUpstreamDuotoneRenderer } from './upstream-svg.mjs';
import { createUpstreamLineRenderer, resolveLineSvgColors } from './line.mjs';
import { LAYERED_MOTION_PARITY_CONFIG, resolveLayeredPathLength } from './layered.mjs';
import { checkUpstreamAlgoHashes } from './upstream-algo-hash.mjs';
import { stripSvgFilters } from '../../converter/src/svg-sanitize.mjs';
import { loadLayeredCatalog } from '../../converter/src/upstream.mjs';

function toPascalCase(name) {
  return name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
}

function rasterizeSvgPng(svg, size) {
  const resvg = new Resvg(svg, {
    fitTo: { mode: 'width', value: size },
    background: 'rgba(0, 0, 0, 0)',
    shapeRendering: 2,
    font: { loadSystemFonts: false },
  });
  return resvg.render().asPng();
}

function invokeComponentParityRenderer(repoRoot, requestPath, actualDir) {
  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const gradleCmd = isWin ? 'cmd.exe' : gradleScript;
  const gradleArgs = [
    ':renderComponentParity',
    `-Pkubai.parity.request=${requestPath}`,
    `-Pkubai.parity.outDir=${actualDir}`,
    '--console=plain',
  ];
  const finalArgs = isWin ? ['/c', gradleScript, ...gradleArgs] : gradleArgs;

  execFileSync(gradleCmd, finalArgs, {
    cwd: repoRoot,
    stdio: 'inherit',
  });
}

function renderUpstreamLayeredTransitionFrames(renderMod, motionMod, colorMod, ic, { fromHover, fromActive, toHover, toActive, steps, size, color, variant, badgeHex }) {
  const base = colorMod.palette(color, variant);
  const paint = badgeHex ? { ...base, b: badgeHex } : base;
  const restInner = stripSvgFilters(renderMod.renderInner(ic, { k: 'k', paint, names: true }));
  const tree = renderMod.parse(restInner);
  const E = {};
  const all = [];
  const masksById = new Map();
  const overMap = new Map();
  const walk = (n) => {
    if (typeof n === 'string') return;
    if (n.tag !== '#root') all.push(n);
    for (const c of n.children) walk(c);
  };
  walk(tree);
  for (const el of all) {
    const dn = el.getAttribute('data-n');
    if (dn) E[dn] = el;
    if (el.tag === 'mask' && el.getAttribute('id')) masksById.set(el.getAttribute('id'), el);
    const ov = el.getAttribute('data-over');
    if (ov !== null) overMap.set(ov, el);
  }
  const clips = [];
  const unders = [];
  for (const el of all) {
    const m = el.getAttribute('mask');
    if (m) {
      const id = (m.match(/url\(#([^)]+)\)/) || [])[1];
      const sh = id && masksById.get(id)?.children.find((c) => typeof c !== 'string' && c.tag === 'path');
      if (sh && sh.getAttribute('d') === el.getAttribute('d')) clips.push([el, sh]);
    }
    const u = el.getAttribute('data-under');
    if (u !== null && overMap.has(u)) unders.push([overMap.get(u), el]);
  }

  const fromObj = ic.target(Boolean(fromHover), fromActive ? { active: true } : {});
  const toObj = ic.target(Boolean(toHover), toActive ? { active: true } : {});
  const isOut = !toHover;
  const pngs = [];

  for (let s = 0; s <= steps; s++) {
    const k = s / steps;
    const e = motionMod.EASE(k);
    const cur = motionMod.interp(fromObj, toObj, e);
    globalThis[motionMod.PHASE] = { out: isOut, e };
    try {
      ic.draw(cur, E, {});
    } finally {
      globalThis[motionMod.PHASE] = undefined;
    }
    for (const [el, sh] of clips) {
      const d = el.getAttribute('d');
      if (d && sh.getAttribute('d') !== d) sh.setAttribute('d', d);
    }
    for (const [fill, under] of unders) {
      for (const a of ['d', 'transform']) {
        const v = fill.getAttribute(a);
        if (v === under.getAttribute(a)) continue;
        if (v === null) under.removeAttribute(a);
        else under.setAttribute(a, v);
      }
    }
    const inner = tree.children.map(renderMod.serialize).join('');
    const svg = resolveLayeredPathLength(
      `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -3 31 31" width="${size}" height="${size}" fill="none">${inner}</svg>`,
    );
    pngs.push(rasterizeSvgPng(svg, size));
  }
  return pngs;
}

export async function runComponentParity(opts) {
  const upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  const algoCheck = checkUpstreamAlgoHashes(upstreamRoot);
  if (!algoCheck.ok) {
    console.warn(`[parity:component] WARNING: Upstream algo file(s) changed: ${algoCheck.changed.join(', ')}`);
  }

  const size = opts.size || PARITY_CONFIG.RENDER_SIZE_PX;
  const refDir = path.join(opts.outDir, 'ref');
  const actualDir = path.join(opts.outDir, 'actual');
  const diffDir = path.join(opts.outDir, 'diff');
  fs.rmSync(opts.outDir, { recursive: true, force: true });
  fs.mkdirSync(refDir, { recursive: true });
  fs.mkdirSync(actualDir, { recursive: true });

  const renderMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'render.js')).href);
  const motionMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'motion.js')).href);
  const colorMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'color.js')).href);
  const lineMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'line.js')).href);
  const iconMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'icon.js')).href);
  const duoRenderer = await createUpstreamDuotoneRenderer(upstreamRoot);

  const layeredCatalog = await loadLayeredCatalog(upstreamRoot);
  const layeredByName = new Map(layeredCatalog.map((ic) => [ic.name, ic]));

  const badgeTones = new Map();
  const badgesDir = path.join(upstreamRoot, 'badges');
  for (const f of fs.readdirSync(badgesDir).filter((x) => x.endsWith('.js') && !x.startsWith('_')).sort()) {
    const mod = await import(pathToFileURL(path.join(badgesDir, f)).href);
    if (mod.default?.name && mod.default?.tone) {
      badgeTones.set(mod.default.name, mod.default.tone);
    }
  }

  const requestLines = [];
  const scenes = [];

  const addStaticScene = ({ group, style, iconName, color, variant, strokeWidth = 2, badgeColor = 'default', hover = false, active = false, background = null, theme = 'light', refPng }) => {
    const pascal = toPascalCase(iconName);
    const ktClass = `io.github.cuberwu.kubai.icons.${style}.${pascal}Kt`;
    const getter = `get${pascal}`;
    const safeBadge = badgeColor.replace('#', 'hex_');
    const safeBg = background ? background.replace('#', 'bg_') : `bg_${theme}`;
    const outFile = `${group}/${style}__${iconName}__${variant || 'default'}__${color.replace('#', '')}__bc-${safeBadge}__${safeBg}__h${hover ? 1 : 0}_a${active ? 1 : 0}.png`;
    const refPath = path.join(refDir, outFile);
    fs.mkdirSync(path.dirname(refPath), { recursive: true });
    fs.writeFileSync(refPath, refPng);

    requestLines.push([
      'static',
      outFile,
      ktClass,
      getter,
      String(size),
      color,
      variant || 'null',
      String(strokeWidth),
      badgeColor,
      String(hover),
      String(active),
      background || 'null',
      theme,
    ].join('\t'));

    scenes.push({
      group,
      icon: `${style}:${iconName}`,
      scene: `${variant || 'default'} color=${color} badge=${badgeColor} bg=${background || theme} hover=${hover} active=${active}`,
      file: outFile,
      config: PARITY_CONFIG,
    });
  };

  const addProgressScene = ({ group, style, iconName, color, variant, strokeWidth = 2, badgeColor = 'default', progress, active = false, background = null, theme = 'light', config = PARITY_CONFIG, refPng }) => {
    const pascal = toPascalCase(iconName);
    const ktClass = `io.github.cuberwu.kubai.icons.${style}.${pascal}Kt`;
    const getter = `get${pascal}`;
    const safeBadge = badgeColor.replace('#', 'hex_');
    const safeProg = String(progress).replace('.', '_');
    const outFile = `${group}/${style}__${iconName}__${variant || 'default'}__p${safeProg}__a${active ? 1 : 0}.png`;
    const refPath = path.join(refDir, outFile);
    fs.mkdirSync(path.dirname(refPath), { recursive: true });
    fs.writeFileSync(refPath, refPng);

    requestLines.push([
      'progress',
      outFile,
      ktClass,
      getter,
      String(size),
      color,
      variant || 'null',
      String(strokeWidth),
      badgeColor,
      String(progress),
      String(active),
      background || 'null',
      theme,
    ].join('\t'));

    scenes.push({
      group,
      icon: `${style}:${iconName}`,
      scene: `${variant || 'default'} color=${color} badge=${badgeColor} progress=${progress} active=${active}`,
      file: outFile,
      config,
    });
  };

  // ---------- 1. A18: bookmark & bookmark-* 4-state static matrix ----------
  const tapIcons = ['bookmark', 'bookmark-plus', 'bookmark-minus', 'bookmark-check', 'bookmark-x'];
  const tapStates = [
    { hover: false, active: false },
    { hover: true, active: false },
    { hover: false, active: true },
    { hover: true, active: true },
  ];

  console.log('[parity:component] Building A18 bookmark 4-state static + 12-transition reference PNGs...');
  for (const iconName of tapIcons) {
    const ic = layeredByName.get(iconName);
    if (!ic) throw new Error(`Missing layered tap icon: ${iconName}`);
    for (const variant of ['color', 'soft']) {
      for (const st of tapStates) {
        const rawSvg = renderMod.renderSVG(ic, {
          accent: '#5393FF',
          variant,
          size,
          pad: 0,
          hover: st.hover,
          state: st.active ? { active: true } : {},
        });
        const cleanSvg = resolveLayeredPathLength(stripSvgFilters(rawSvg));
        addStaticScene({
          group: 'A18-static',
          style: 'layered',
          iconName,
          color: '#5393FF',
          variant,
          badgeColor: 'default',
          hover: st.hover,
          active: st.active,
          refPng: rasterizeSvgPng(cleanSvg, size),
        });
      }
    }
  }

  // ---------- 2. A18: bookmark ALL 12 pairwise animated transitions (k = 0/8 .. 8/8) ----------
  const bookmarkIc = layeredByName.get('bookmark');
  const transitionSteps = 8;
  for (let fromIdx = 0; fromIdx < tapStates.length; fromIdx++) {
    for (let toIdx = 0; toIdx < tapStates.length; toIdx++) {
      if (fromIdx === toIdx) continue;
      const from = tapStates[fromIdx];
      const to = tapStates[toIdx];
      const outPrefix = `A18-transition/bookmark__${from.hover ? 'H' : 'R'}${from.active ? 'A' : 'N'}_to_${to.hover ? 'H' : 'R'}${to.active ? 'A' : 'N'}`;
      const refPngs = renderUpstreamLayeredTransitionFrames(renderMod, motionMod, colorMod, bookmarkIc, {
        fromHover: from.hover,
        fromActive: from.active,
        toHover: to.hover,
        toActive: to.active,
        steps: transitionSteps,
        size,
        color: '#5393FF',
        variant: 'color',
        badgeHex: null,
      });

      requestLines.push([
        'transition',
        outPrefix,
        'io.github.cuberwu.kubai.icons.layered.BookmarkKt',
        'getBookmark',
        String(size),
        '#5393FF',
        'color',
        'default',
        String(from.hover),
        String(from.active),
        String(to.hover),
        String(to.active),
        String(transitionSteps),
      ].join('\t'));

      for (let s = 0; s <= transitionSteps; s++) {
        const outFile = `${outPrefix}__k${s}.png`;
        const refPath = path.join(refDir, outFile);
        fs.mkdirSync(path.dirname(refPath), { recursive: true });
        fs.writeFileSync(refPath, refPngs[s]);
        scenes.push({
          group: 'A18-transition',
          icon: 'layered:bookmark',
          scene: `(${from.active ? 'active' : 'inactive'},${from.hover ? 'hover' : 'rest'})->(${to.active ? 'active' : 'inactive'},${to.hover ? 'hover' : 'rest'}) k=${s}/${transitionSteps}`,
          file: outFile,
          config: s === 0 || s === transitionSteps ? PARITY_CONFIG : LAYERED_MOTION_PARITY_CONFIG,
        });
      }
    }
  }

  // ---------- 3. A26: badgeColor 3 modes across ALL 3 styles ----------
  const badgedIcons = ['folder-plus', 'folder-check', 'folder-lock', 'folder-x', 'file-minus', 'bell-plus', 'bookmark-plus'];
  const badgeModes = ['default', 'semantic', '#7C3AED', '#0EA5E9'];
  const iconColors = ['#5393FF', '#111827', '#E11D48'];

  console.log('[parity:component] Building A26 badgeColor reference PNGs across layered, duotone, and line...');
  for (const iconName of badgedIcons) {
    // 3a. Layered (color & soft variants)
    const layeredIc = layeredByName.get(iconName);
    if (!layeredIc) throw new Error(`Missing layered badged icon: ${iconName}`);
    for (const variant of ['color', 'soft']) {
      for (const color of iconColors) {
        for (const bc of badgeModes) {
          const resolvedBadge = bc === 'semantic'
            ? (layeredIc.tone || undefined)
            : (bc === 'default' ? undefined : bc);
          const rawSvg = renderMod.renderSVG(layeredIc, {
            accent: color,
            variant,
            badge: resolvedBadge,
            size,
            pad: 0,
            hover: false,
            state: {},
          });
          const cleanSvg = resolveLayeredPathLength(stripSvgFilters(rawSvg));
          addStaticScene({
            group: 'A26-layered',
            style: 'layered',
            iconName,
            color,
            variant,
            badgeColor: bc,
            refPng: rasterizeSvgPng(cleanSvg, size),
          });
        }
      }
    }

    // 3b. Duotone
    for (const color of iconColors) {
      for (const bc of badgeModes) {
        const { pngBuffer } = duoRenderer.renderStaticPng(iconName, {
          size,
          color,
          badgeColor: bc === 'default' ? null : bc,
        });
        addStaticScene({
          group: 'A26-duotone',
          style: 'duotone',
          iconName,
          color,
          variant: null,
          badgeColor: bc,
          refPng: pngBuffer,
        });
      }
    }

    // 3c. Line (outline, line-duo, fill, solid-tint)
    const lineJsonPath = path.join(upstreamRoot, 'icons-line', `${iconName}.json`);
    const lineDef = JSON.parse(fs.readFileSync(lineJsonPath, 'utf8'));
    const lineIc = lineMod.line(iconName, lineDef);
    const dashIdx = iconName.lastIndexOf('-');
    const suffix = dashIdx >= 0 ? iconName.slice(dashIdx + 1) : '';
    const lineTone = lineIc.tone || badgeTones.get(suffix) || null;
    for (const variant of ['outline', 'line-duo', 'fill', 'solid-tint']) {
      for (const color of iconColors) {
        for (const bc of badgeModes) {
          const resolvedBadgeHex = bc === 'semantic'
            ? lineTone
            : (bc === 'default' ? null : bc);
          const rawSvg = iconMod.toSvg(lineIc, {
            size,
            color,
            variant,
            strokeWidth: 2,
            badgeColor: bc === 'default' ? undefined : bc,
            id: 'ref',
          });
          const resolvedSvg = resolveLineSvgColors(rawSvg, { color, badgeColor: resolvedBadgeHex });
          addStaticScene({
            group: 'A26-line',
            style: 'line',
            iconName,
            color,
            variant,
            strokeWidth: 2,
            badgeColor: bc,
            refPng: rasterizeSvgPng(resolvedSvg, size),
          });
        }
      }
    }
  }

  // ---------- 4. R18 / A4: Line background parameter (auto light/dark + explicit custom color) ----------
  console.log('[parity:component] Building R18 line background parity reference PNGs...');
  const lineBgIcons = ['folder', 'folder-plus', 'search'];
  const lineBgCases = [
    { background: null, theme: 'light', refBg: '#FFFFFF' },
    { background: null, theme: 'dark', refBg: '#000000' },
    { background: '#1E293B', theme: 'light', refBg: '#1E293B' },
  ];
  for (const iconName of lineBgIcons) {
    const lineJsonPath = path.join(upstreamRoot, 'icons-line', `${iconName}.json`);
    const lineDef = JSON.parse(fs.readFileSync(lineJsonPath, 'utf8'));
    const lineIc = lineMod.line(iconName, lineDef);
    for (const variant of ['line-duo', 'solid-tint']) {
      for (const bgCase of lineBgCases) {
        const rawSvg = iconMod.toSvg(lineIc, {
          size,
          color: '#5393FF',
          variant,
          strokeWidth: 2,
          id: 'ref',
        });
        const resolvedSvg = resolveLineSvgColors(rawSvg, { color: '#5393FF', background: bgCase.refBg });
        addStaticScene({
          group: 'R18-line-bg',
          style: 'line',
          iconName,
          color: '#5393FF',
          variant,
          strokeWidth: 2,
          badgeColor: 'default',
          background: bgCase.background,
          theme: bgCase.theme,
          refPng: rasterizeSvgPng(resolvedSvg, size),
        });
      }
    }
  }

  // ---------- 5. R19 / A5: Static progress overload parity across all 3 styles ----------
  console.log('[parity:component] Building R19 static progress parity reference PNGs across layered, duotone, and line...');
  const upstreamLine = await createUpstreamLineRenderer(upstreamRoot);
  const progressMoments = [0, 0.25, 0.5, 1];

  // 5a. Layered (folder + bookmark active=false/true)
  for (const [iconName, active] of [['folder', false], ['bookmark', false], ['bookmark', true]]) {
    const ic = layeredByName.get(iconName);
    const framePngs = renderUpstreamLayeredTransitionFrames(renderMod, motionMod, colorMod, ic, {
      fromHover: false,
      fromActive: active,
      toHover: true,
      toActive: active,
      steps: 4,
      size,
      color: '#5393FF',
      variant: 'color',
      badgeHex: null,
    });
    for (const [stepIdx, p] of [[0, 0], [1, 0.25], [2, 0.5], [4, 1]]) {
      addProgressScene({
        group: 'R19-progress',
        style: 'layered',
        iconName,
        color: '#5393FF',
        variant: 'color',
        progress: p,
        active,
        config: p === 0 || p === 1 ? PARITY_CONFIG : LAYERED_MOTION_PARITY_CONFIG,
        refPng: framePngs[stepIdx],
      });
    }
  }

  // 5b. Duotone (bell)
  for (const p of progressMoments) {
    const { pngBuffer } = duoRenderer.renderMotionPng('bell', { size, color: '#5393FF', t: p });
    addProgressScene({
      group: 'R19-progress',
      style: 'duotone',
      iconName: 'bell',
      color: '#5393FF',
      variant: null,
      progress: p,
      refPng: pngBuffer,
    });
  }

  // 5c. Line (folder with PR #185 front gy + all bounce, plus looping wifi)
  for (const [iconName, variant] of [['folder', 'outline'], ['folder', 'line-duo'], ['wifi', 'outline']]) {
    const info = upstreamLine.inspectMotion(iconName, { variant, strokeWidth: 2 });
    for (const p of progressMoments) {
      const timeMs = p <= 0 ? null : p * info.length;
      const { pngBuffer } = upstreamLine.renderMotionPng(iconName, {
        size,
        color: '#5393FF',
        variant,
        strokeWidth: 2,
        timeMs,
      });
      addProgressScene({
        group: 'R19-progress',
        style: 'line',
        iconName,
        color: '#5393FF',
        variant,
        strokeWidth: 2,
        progress: p,
        refPng: pngBuffer,
      });
    }
  }

  const requestPath = path.join(opts.outDir, 'component-request.tsv');
  fs.writeFileSync(requestPath, requestLines.join('\n') + '\n', 'utf8');

  console.log(`[parity:component] Rendering ${scenes.length} Compose Desktop PNGs via :renderComponentParity...`);
  invokeComponentParityRenderer(opts.repoRoot, requestPath, actualDir);

  console.log(`[parity:component] Comparing ${scenes.length} PNG pairs pixel-by-pixel...`);
  const failures = [];
  const groupStats = {};

  for (const s of scenes) {
    if (!groupStats[s.group]) {
      groupStats[s.group] = { total: 0, passed: 0, failed: 0, maxMismatchRatio: 0, maxHardMismatchPixels: 0, maxMeanAbsError: 0 };
    }
    const gs = groupStats[s.group];
    gs.total++;

    const refBuf = fs.readFileSync(path.join(refDir, s.file));
    const actBuf = fs.readFileSync(path.join(actualDir, s.file));
    const cmp = comparePngBuffers(refBuf, actBuf, s.config);

    if (cmp.mismatchRatio > gs.maxMismatchRatio) gs.maxMismatchRatio = cmp.mismatchRatio;
    if (cmp.hardMismatchPixels > gs.maxHardMismatchPixels) gs.maxHardMismatchPixels = cmp.hardMismatchPixels;
    if (cmp.meanAbsError > gs.maxMeanAbsError) gs.maxMeanAbsError = cmp.meanAbsError;

    if (cmp.passed) {
      gs.passed++;
    } else {
      gs.failed++;
      let diffPath = null;
      if (cmp.diffPngBuffer) {
        diffPath = path.join(diffDir, s.file);
        writeDiffPng(diffPath, cmp.diffPngBuffer);
      }
      failures.push({
        group: s.group,
        icon: s.icon,
        scene: s.scene,
        reason: cmp.reason,
        mismatchRatio: cmp.mismatchRatio,
        hardMismatchPixels: cmp.hardMismatchPixels,
        meanAbsError: cmp.meanAbsError,
        maxChannelDiff: cmp.maxChannelDiff,
        diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
      });
    }
  }

  const report = {
    style: 'component',
    upstreamAlgoCheck: { ok: algoCheck.ok, changed: algoCheck.changed },
    total: scenes.length,
    passed: scenes.length - failures.length,
    failed: failures.length,
    groups: groupStats,
    failures,
  };

  const reportPath = path.join(opts.outDir, 'report.json');
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', 'utf8');

  console.log(`[parity:component] Summary: ${report.passed}/${report.total} passed, ${report.failed} failed`);
  for (const [grp, st] of Object.entries(groupStats)) {
    console.log(
      `  [${grp}] ${st.passed}/${st.total} passed (maxMismatchRatio=${st.maxMismatchRatio}, maxHard=${st.maxHardMismatchPixels}, maxMAE=${st.maxMeanAbsError})`,
    );
  }
  console.log(`[parity:component] Report: ${reportPath}`);

  if (failures.length > 0) {
    console.error('[parity:component] FAILING SCENES:');
    for (const f of failures.slice(0, 20)) {
      console.error(`  - [${f.group}] ${f.icon} (${f.scene}): ${f.reason} -> diff: ${f.diffImage}`);
    }
    process.exit(1);
  }
}
