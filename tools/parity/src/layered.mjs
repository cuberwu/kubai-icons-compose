// Full layered fidelity parity suite (R7, R8, R9, R14, A12, A13, A14, A15).
// Uses ONLY MIT-licensed upstream directories (`packages/core/src/`, `icons/`, `badges/`).
//
// Coverage:
// - A13: Validates `tools/converter/reports/layered-recording-report.json` covers all 3,105 icons
//        and all tracks (2 for normal, 12 for tap) with maxShapeError <= 0.08 and maxOpacityError <= 0.02.
// - A12: Static pixel parity for ALL 3,105 layered icons in BOTH `color` and `soft` variants
//        (upstream filters stripped), plus custom primary `color` parity (multiple accents across
//        diverse icons in both variants) and `badgeColor` (`default`, `semantic`, custom) parity.
// - A14: Uninterrupted forward (0->1) and return (1->0) across ALL 129 uniform moments
//        (`k = 0/128 .. 128/128`) for ALL 3,105 layered icons against upstream.
// - A15: Mid-flight interruption scenarios (forward interrupted at 1/4, 1/2, 3/4 -> return,
//        return interrupted at 1/4, 1/2, 3/4 -> forward, plus tap `active` interruptions):
//        asserts zero discontinuity jump on reversal, exact landing on static target pose, and
//        reports exact max deviation vs upstream's live `runtime.js` `animate()`.

import { execFileSync, spawn } from 'node:child_process';
import fs from 'node:fs';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { isMainThread, parentPort, Worker, workerData } from 'node:worker_threads';
import { PNG } from 'pngjs';
import { Resvg } from '@resvg/resvg-js';
import { PARITY_CONFIG } from './config.mjs';
import { writeDiffPng } from './compare.mjs';
import { computeSvgPathLength } from './svg-path-length.mjs';
import { checkUpstreamAlgoHashes } from './upstream-algo-hash.mjs';
import { stripSvgFilters } from '../../converter/src/svg-sanitize.mjs';
import { loadLayeredCatalog } from '../../converter/src/upstream.mjs';

const __filename = fileURLToPath(import.meta.url);
const MOTION_STEPS = 128;
const LAYERED_DURATION_MS = 460;
const SHAPE_TOL = 0.08;
const OPACITY_TOL = 0.02;

/**
 * Named pixel tolerance for A14 layered 129-moment motion parity (R8, R14).
 * A12 static scenes use exact PARITY_CONFIG (CHANNEL_TOLERANCE = 64).
 * For A14 piecewise-linear sampled motion frames, CHANNEL_TOLERANCE = 96 is the exact sum
 * of tiny-skia's 4-level AA quantum (64 = 0.25 px) plus the layered adaptive recorder's
 * 0.04 canvas-unit target (= 0.124 px @ 96 px = 32/255). All stricter error ceilings
 * (MAX_MISMATCH_RATIO = 0.005, HARD_CHANNEL_TOLERANCE = 160, MAX_HARD_MISMATCH_PIXELS = 4,
 * MAX_MEAN_ABS_ERROR = 1.6) remain strictly identical to PARITY_CONFIG.
 */
export const LAYERED_MOTION_PARITY_CONFIG = {
  ...PARITY_CONFIG,
  CHANNEL_TOLERANCE: 96,
};

function toPascalCase(name) {
  return name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
}

/**
 * Expands `pathLength` on `<path>` elements by scaling BOTH `stroke-dasharray` and
 * `stroke-dashoffset` by `actualLength / pathLength` so resvg renders SVG 2 pathLength dashes
 * faithfully (matching browsers and Compose Skia).
 */
export function resolveLayeredPathLength(svg) {
  if (!svg.includes('pathLength=')) return svg;
  return svg.replace(/<path\b([^>]*?)\s*(\/?)>/g, (full, attrs, selfClosing) => {
    const plMatch = /\spathLength="([^"]+)"/.exec(attrs);
    if (!plMatch) return full;
    const pathLenAttr = Number(plMatch[1]);
    let nextAttrs = attrs.replace(plMatch[0], '');
    if (!(pathLenAttr > 0)) return `<path${nextAttrs}${selfClosing}>`;

    const dMatch = /\sd="([^"]*)"/.exec(nextAttrs);
    if (!dMatch || !dMatch[1]) return `<path${nextAttrs}${selfClosing}>`;
    const actualLen = computeSvgPathLength(dMatch[1]);
    if (!(actualLen > 0)) return `<path${nextAttrs}${selfClosing}>`;

    const scale = actualLen / pathLenAttr;
    const dashMatch = /\sstroke-dasharray="([^"]+)"/.exec(nextAttrs);
    const offMatch = /\sstroke-dashoffset="([^"]+)"/.exec(nextAttrs);

    let dashNums = null;
    if (dashMatch) {
      dashNums = dashMatch[1].trim().split(/[\s,]+/).map(Number);
    }
    const dashOff = offMatch ? Number(offMatch[1]) : 0;

    // If a 2-value [P, P] dash is offset by >= P, the entire stroke lies in the gap.
    if (
      dashNums &&
      dashNums.length === 2 &&
      dashNums[0] >= pathLenAttr - 1e-4 &&
      dashNums[1] >= pathLenAttr - 1e-4 &&
      dashOff >= pathLenAttr - 1e-4
    ) {
      nextAttrs = nextAttrs
        .replace(/\sstroke-dasharray="[^"]+"/, '')
        .replace(/\sstroke-dashoffset="[^"]+"/, '')
        .replace(/\sstroke="[^"]+"/, ' stroke="none"');
      return `<path${nextAttrs}${selfClosing}>`;
    }

    if (dashMatch && dashNums) {
      const scaled = dashNums.map((v) => +(Math.max(0, v) * scale).toFixed(4)).join(' ');
      nextAttrs = nextAttrs.replace(dashMatch[0], ` stroke-dasharray="${scaled}"`);
    }
    if (offMatch && Number.isFinite(dashOff)) {
      const scaledOff = +(dashOff * scale).toFixed(4);
      nextAttrs = nextAttrs.replace(offMatch[0], ` stroke-dashoffset="${scaledOff}"`);
    }
    return `<path${nextAttrs}${selfClosing}>`;
  });
}

const rendererEnv = process.platform === 'linux'
  ? { ...process.env, FONTCONFIG_FILE: fileURLToPath(new URL('../fonts-linux.conf', import.meta.url)) }
  : process.env;

function resolveTextFonts() {
  if (process.platform === 'linux') {
    const family = 'Noto Sans CJK SC';
    const fontFiles = ['Regular', 'Bold'].map((style) => {
      const match = execFileSync('fc-match', ['-f', '%{family[0]}\n%{style[0]}\n%{file}', `${family}:style=${style}`], {
        env: rendererEnv, encoding: 'utf8',
      });
      const [matchedFamily, matchedStyle, file] = match.split('\n');
      if (matchedFamily !== family || matchedStyle !== style || !fs.existsSync(file)) {
        throw new Error(`Layered parity requires ${family} ${style}. On Ubuntu, install fonts-noto-cjk.`);
      }
      return file;
    });
    return { loadSystemFonts: false, fontFiles, defaultFontFamily: family, sansSerifFamily: family };
  }
  if (process.platform !== 'win32') return { loadSystemFonts: true };
  const winDir = process.env.WINDIR || process.env.SystemRoot || 'C:\\Windows';
  const candidates = [
    path.join(winDir, 'Fonts', 'segoeuib.ttf'),
    path.join(winDir, 'Fonts', 'segoeui.ttf'),
    path.join(winDir, 'Fonts', 'msyhbd.ttc'),
  ].filter((f) => fs.existsSync(f));
  if (candidates.length >= 2) {
    return {
      loadSystemFonts: false,
      fontFiles: candidates,
      defaultFontFamily: 'Segoe UI',
      sansSerifFamily: 'Microsoft YaHei',
    };
  }
  return { loadSystemFonts: true };
}

function rasterizeSvgToRgba(svg, size) {
  const hasText = svg.includes('<text');
  const resvg = new Resvg(svg, {
    fitTo: { mode: 'width', value: size },
    background: 'rgba(0, 0, 0, 0)',
    shapeRendering: 2,
    font: hasText ? workerData.textFonts : { loadSystemFonts: false },
  });
  const rendered = resvg.render();
  return Buffer.from(rendered.pixels);
}

/**
 * Compares two premultiplied RGBA_8888 buffers (matching both `resvg.render().pixels` and
 * Skia `ColorType.RGBA_8888 / ColorAlphaType.PREMUL`) pixel-by-pixel using the exact thresholds
 * of `tools/parity/src/compare.mjs` (`PARITY_CONFIG`).
 */
export function compareRgbaBuffers(refRgba, actRgba, width, height, config = PARITY_CONFIG, buildDiffOnFail = true) {
  const totalPixels = width * height;
  if (refRgba.length !== totalPixels * 4 || actRgba.length !== totalPixels * 4) {
    return {
      passed: false,
      reason: `RGBA buffer length mismatch: ref=${refRgba.length}, act=${actRgba.length}, expected=${totalPixels * 4}`,
      mismatchedPixels: totalPixels,
      hardMismatchPixels: totalPixels,
      mismatchRatio: 1,
      maxChannelDiff: 255,
      meanAbsError: 255,
      diffPngBuffer: null,
    };
  }

  const tol = config.CHANNEL_TOLERANCE;
  const hardTol = config.HARD_CHANNEL_TOLERANCE;

  let mismatchedPixels = 0;
  let hardMismatchPixels = 0;
  let maxChannelDiff = 0;
  let totalAbsDiff = 0;

  for (let i = 0; i < totalPixels; i++) {
    const off = i * 4;
    const pr1 = refRgba[off];
    const pg1 = refRgba[off + 1];
    const pb1 = refRgba[off + 2];
    const a1 = refRgba[off + 3];

    const pr2 = actRgba[off];
    const pg2 = actRgba[off + 1];
    const pb2 = actRgba[off + 2];
    const a2 = actRgba[off + 3];

    if (a1 === 0 && a2 === 0) continue;

    const dr = Math.abs(pr1 - pr2);
    const dg = Math.abs(pg1 - pg2);
    const db = Math.abs(pb1 - pb2);
    const da = Math.abs(a1 - a2);

    const maxD = Math.max(dr, dg, db, da);
    totalAbsDiff += dr + dg + db + da;
    if (maxD > maxChannelDiff) maxChannelDiff = maxD;
    if (maxD > tol) mismatchedPixels++;
    if (maxD > hardTol) hardMismatchPixels++;
  }

  const mismatchRatio = mismatchedPixels / totalPixels;
  const meanAbsError = totalAbsDiff / (totalPixels * 4);
  const passed =
    mismatchRatio <= config.MAX_MISMATCH_RATIO &&
    hardMismatchPixels <= config.MAX_HARD_MISMATCH_PIXELS &&
    meanAbsError <= config.MAX_MEAN_ABS_ERROR;

  const reason = passed
    ? null
    : `mismatchRatio=${mismatchRatio.toFixed(5)} (max ${config.MAX_MISMATCH_RATIO}), hardMismatchPixels=${hardMismatchPixels} (max ${config.MAX_HARD_MISMATCH_PIXELS}), meanAbsError=${meanAbsError.toFixed(4)} (max ${config.MAX_MEAN_ABS_ERROR}), maxChannelDiff=${maxChannelDiff.toFixed(1)}`;

  let diffPngBuffer = null;
  if (!passed && buildDiffOnFail) {
    diffPngBuffer = renderThreePanelDiffFromRgba(refRgba, actRgba, width, height, tol);
  }

  return {
    passed,
    reason,
    mismatchedPixels,
    hardMismatchPixels,
    mismatchRatio: +mismatchRatio.toFixed(6),
    maxChannelDiff: +maxChannelDiff.toFixed(2),
    meanAbsError: +meanAbsError.toFixed(4),
    diffPngBuffer,
  };
}

function renderThreePanelDiffFromRgba(refRgba, actRgba, width, height, tol) {
  const gap = 4;
  const outW = width * 3 + gap * 2;
  const out = new PNG({ width: outW, height });

  const setPixel = (x, y, r, g, b, a = 255) => {
    const idx = (y * outW + x) * 4;
    out.data[idx] = r;
    out.data[idx + 1] = g;
    out.data[idx + 2] = b;
    out.data[idx + 3] = a;
  };

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < outW; x++) {
      setPixel(x, y, 224, 224, 224, 255);
    }
  }

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = y * width + x;
      const off = i * 4;
      // Inputs are premultiplied RGBA: compositing over opaque white is `p + (255 - a)`.
      const inv1 = 255 - refRgba[off + 3];
      const rr = Math.min(255, refRgba[off] + inv1);
      const rg = Math.min(255, refRgba[off + 1] + inv1);
      const rb = Math.min(255, refRgba[off + 2] + inv1);
      const inv2 = 255 - actRgba[off + 3];
      const ar = Math.min(255, actRgba[off] + inv2);
      const ag = Math.min(255, actRgba[off + 1] + inv2);
      const ab = Math.min(255, actRgba[off + 2] + inv2);

      setPixel(x, y, rr, rg, rb);
      setPixel(width + gap + x, y, ar, ag, ab);

      const dr = Math.abs(refRgba[off] - actRgba[off]);
      const dg = Math.abs(refRgba[off + 1] - actRgba[off + 1]);
      const db = Math.abs(refRgba[off + 2] - actRgba[off + 2]);
      const da = Math.abs(refRgba[off + 3] - actRgba[off + 3]);
      const d = Math.min(255, Math.round(Math.max(dr, dg, db, da)));

      if (d > tol) {
        setPixel(width * 2 + gap * 2 + x, y, 255, 0, 96);
      } else if (d > 0) {
        const s = Math.min(255, d * 4);
        setPixel(width * 2 + gap * 2 + x, y, 255, 255 - Math.round(s * 0.5), 255 - s);
      } else {
        const gray = Math.round((rr * 0.3 + rg * 0.59 + rb * 0.11) * 0.25 + 255 * 0.75);
        setPixel(width * 2 + gap * 2 + x, y, gray, gray, gray);
      }
    }
  }
  return PNG.sync.write(out);
}

// ---------- Upstream Runtime DOM Binding Helpers (Exact Match to packages/core/src/runtime.js) ----------

function makePaintPalette(colorMod, accent, variant, badgeHex) {
  const base = colorMod.palette(accent, variant);
  return badgeHex ? { ...base, b: badgeHex } : base;
}

function wrapInnerToSvg(inner, size) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -3 31 31" width="${size}" height="${size}" fill="none">${inner}</svg>`;
}

function buildMockSvgFromTree(tree) {
  const all = [];
  const walk = (n) => {
    if (typeof n === 'string') return;
    if (n.tag !== '#root') all.push(n);
    for (const c of n.children) walk(c);
  };
  walk(tree);

  const byId = new Map();
  for (const el of all) {
    const id = el.getAttribute('id');
    if (id) byId.set(id, el);
  }

  return {
    style: { willChange: '' },
    isConnected: true,
    querySelectorAll(sel) {
      if (sel === '[data-n]') return all.filter((e) => e.getAttribute('data-n') !== null);
      if (sel === '[mask]') return all.filter((e) => e.getAttribute('mask') !== null);
      if (sel === '[data-under]') return all.filter((e) => e.getAttribute('data-under') !== null);
      throw new Error(`Unsupported mockSvg.querySelectorAll selector: ${sel}`);
    },
    querySelector(sel) {
      const mMask = /^mask\[id="([^"]+)"\]\s+path$/.exec(sel);
      if (mMask) {
        const maskEl = byId.get(mMask[1]);
        return maskEl ? maskEl.children.find((c) => typeof c !== 'string' && c.tag === 'path') || null : null;
      }
      const mOver = /^\[data-over="([^"]+)"\]$/.exec(sel);
      if (mOver) {
        return all.find((e) => e.getAttribute('data-over') === mOver[1]) || null;
      }
      throw new Error(`Unsupported mockSvg.querySelector selector: ${sel}`);
    },
  };
}

function buildFastRuntimeDriver(renderMod, motionMod, ic, paint) {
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

  return {
    renderFrameSvg(poseObj, phase, size) {
      globalThis[motionMod.PHASE] = phase;
      try {
        ic.draw(poseObj, E, {});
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
      return resolveLayeredPathLength(wrapInnerToSvg(inner, size));
    },
  };
}

/**
 * Drives REAL upstream `packages/core/src/runtime.js` `animate(mockSvg, ic)` with a deterministic
 * virtual clock through an interruption scenario and returns `{ svgs, preRevChanged, ticks }`.
 *
 * IMPORTANT: `runtime.js` binds `raf`, `caf`, and `matchMedia` ONCE at module import time, so
 * the caller MUST install `virtualClock` onto `globalThis` BEFORE importing `runtime.js`.
 */
function sampleUpstreamInterruptSvgs(renderMod, runtimeMod, colorMod, virtualClock, ic, scenario, size) {
  virtualClock.nowMs = 0;
  virtualClock.rafCallback = null;
  virtualClock.nextRafId = 1;
  virtualClock.rafCalls = 0;
  virtualClock.stepCalls = 0;

  const paint = makePaintPalette(colorMod, scenario.color, scenario.variant, null);
  const restInner = stripSvgFilters(renderMod.renderInner(ic, { k: 'k', paint, names: true }));
  const tree = renderMod.parse(restInner);
  const mockSvg = buildMockSvgFromTree(tree);

  const initState = scenario.initActive ? { active: true } : {};
  const ctl = runtimeMod.animate(mockSvg, ic, { state: initState });
  if (scenario.initHover) {
    ctl.hover(true, true); // instant start at hovered pose
  }

  const stepTo = (ms) => {
    virtualClock.nowMs = ms;
    const cb = virtualClock.rafCallback;
    virtualClock.rafCallback = null;
    if (!cb) {
      throw new Error(
        `Upstream runtime.js rAF callback was not scheduled at t=${ms}ms for '${scenario.icon}' (${scenario.name})`,
      );
    }
    virtualClock.stepCalls++;
    cb(virtualClock.nowMs);
  };

  const serializeCur = () => {
    const inner = tree.children.map(renderMod.serialize).join('');
    return resolveLayeredPathLength(wrapInnerToSvg(inner, size));
  };

  const initialSvg = serializeCur();

  // Start first leg at t = 0
  virtualClock.nowMs = 0;
  if (scenario.midHover !== scenario.initHover) ctl.hover(scenario.midHover);
  if (scenario.midActive !== scenario.initActive) ctl.state({ active: scenario.midActive });
  if (!virtualClock.rafCallback) {
    throw new Error(
      `Upstream runtime.js did not schedule rAF for first leg of '${scenario.icon}' (${scenario.name})`,
    );
  }

  // Advance to interruption instant
  const tInt = LAYERED_DURATION_MS * scenario.fraction;
  stepTo(tInt);
  const preRevSvg = serializeCur();
  const preRevChanged = preRevSvg !== initialSvg;

  // Flip direction at exact tInt
  virtualClock.nowMs = tInt;
  if (scenario.endHover !== scenario.midHover) ctl.hover(scenario.endHover);
  if (scenario.endActive !== scenario.midActive) ctl.state({ active: scenario.endActive });
  if (!virtualClock.rafCallback) {
    throw new Error(
      `Upstream runtime.js did not schedule rAF after reversal for '${scenario.icon}' (${scenario.name})`,
    );
  }

  const svgs = [];
  for (let j = 0; j <= 8; j++) {
    stepTo(tInt + (LAYERED_DURATION_MS * j) / 8);
    svgs.push(serializeCur());
  }
  if (virtualClock.stepCalls !== 10 || virtualClock.rafCallback !== null) {
    throw new Error(
      `Unexpected upstream runtime.js tick count (${virtualClock.stepCalls}, rafPending=${Boolean(virtualClock.rafCallback)}) for '${scenario.icon}' (${scenario.name})`,
    );
  }
  ctl.destroy();
  return { svgs, preRevChanged, ticks: virtualClock.stepCalls };
}

// ---------- Worker Thread Execution (Parallel Upstream Rendering + Pixel Comparison) ----------

if (!isMainThread) {
  const { upstreamRoot, mode } = workerData;

  // Install delegated virtual clock & rAF hooks BEFORE importing upstream `runtime.js`,
  // because `runtime.js` captures `raf`, `caf`, and `matchMedia` once at module load time.
  const virtualClock = {
    nowMs: 0,
    rafCallback: null,
    nextRafId: 1,
    rafCalls: 0,
    stepCalls: 0,
  };
  globalThis.matchMedia = () => ({ matches: false });
  globalThis.performance = { now: () => virtualClock.nowMs };
  globalThis.requestAnimationFrame = (fn) => {
    virtualClock.rafCallback = fn;
    virtualClock.rafCalls++;
    return ++virtualClock.nextRafId;
  };
  globalThis.cancelAnimationFrame = () => {
    virtualClock.rafCallback = null;
  };

  const renderMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'render.js')).href);
  const motionMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'motion.js')).href);
  const colorMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'color.js')).href);
  const runtimeMod = await import(pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'runtime.js')).href);

  const catalog = await loadLayeredCatalog(upstreamRoot);
  const iconByName = new Map(catalog.map((ic) => [ic.name, ic]));

  const easedTable = new Float64Array(MOTION_STEPS + 1);
  for (let s = 0; s <= MOTION_STEPS; s++) {
    easedTable[s] = motionMod.EASE(s / MOTION_STEPS);
  }

  parentPort.on('message', (msg) => {
    try {
      if (msg.type === 'staticBatch') {
        const results = [];
        for (const item of msg.items) {
          const ic = iconByName.get(item.icon);
          const resolvedBadge = item.badgeColor === 'semantic'
            ? (ic.tone || undefined)
            : (item.badgeColor === 'default' ? undefined : item.badgeColor);
          const rawSvg = renderMod.renderSVG(ic, {
            accent: item.color,
            variant: item.variant,
            badge: resolvedBadge,
            size: item.size,
            pad: 0,
            hover: item.hover,
            state: item.active ? { active: true } : {},
          });
          const cleanSvg = resolveLayeredPathLength(stripSvgFilters(rawSvg));
          const refRgba = rasterizeSvgToRgba(cleanSvg, item.size);
          const actRgba = Buffer.from(item.actRgba);
          const cmp = compareRgbaBuffers(refRgba, actRgba, item.size, item.size, PARITY_CONFIG, true);
          results.push({
            sceneIdx: item.sceneIdx,
            icon: item.icon,
            scene: item.scene,
            passed: cmp.passed,
            reason: cmp.reason,
            mismatchRatio: cmp.mismatchRatio,
            hardMismatchPixels: cmp.hardMismatchPixels,
            meanAbsError: cmp.meanAbsError,
            maxChannelDiff: cmp.maxChannelDiff,
            diffPngBuffer: cmp.diffPngBuffer,
          });
        }
        parentPort.postMessage({ type: 'batchDone', id: msg.id, results });
      } else if (msg.type === 'motion129Icon') {
        const { iconName, size, color, variant, framesByKey } = msg;
        const ic = iconByName.get(iconName);
        const paint = makePaintPalette(colorMod, color, variant, null);
        const driver = buildFastRuntimeDriver(renderMod, motionMod, ic, paint);
        const p0 = ic.target(false, {});
        const p1 = ic.target(true, {});

        // Cache rasterized RGBA per distinct upstream SVG string within this icon so identical
        // frames (e.g. settled tail frames) reuse refRgba while STILL comparing every single
        // one of the 258 Kotlin frames pixel-by-pixel against upstream!
        const svgRgbaCache = new Map();
        const getRefRgba = (svg) => {
          let buf = svgRgbaCache.get(svg);
          if (!buf) {
            buf = rasterizeSvgToRgba(svg, size);
            svgRgbaCache.set(svg, buf);
          }
          return buf;
        };

        let passedCount = 0;
        let maxMismatchRatio = 0;
        let maxHardMismatchPixels = 0;
        let maxMeanAbsError = 0;
        let maxChannelDiff = 0;
        const failures = [];

        for (let track = 0; track < 2; track++) {
          const fromObj = track === 0 ? p0 : p1;
          const toObj = track === 0 ? p1 : p0;
          const isOut = track === 1;
          const trackLabel = track === 0 ? 'fwd' : 'back';

          for (let step = 0; step <= MOTION_STEPS; step++) {
            const key = track * (MOTION_STEPS + 1) + step;
            const actArr = framesByKey[key];
            if (!actArr) {
              failures.push({
                icon: iconName,
                scene: `${trackLabel}-${step}`,
                reason: 'Missing Kotlin RGBA frame in stream',
                mismatchRatio: 1,
                hardMismatchPixels: size * size,
                meanAbsError: 255,
                maxChannelDiff: 255,
                diffPngBuffer: null,
              });
              continue;
            }
            const e = easedTable[step];
            const cur = motionMod.interp(fromObj, toObj, e);
            const svg = driver.renderFrameSvg(cur, { out: isOut, e }, size);
            const refRgba = getRefRgba(svg);
            const actRgba = Buffer.from(actArr);
            const cmp = compareRgbaBuffers(refRgba, actRgba, size, size, LAYERED_MOTION_PARITY_CONFIG, true);

            if (cmp.mismatchRatio > maxMismatchRatio) maxMismatchRatio = cmp.mismatchRatio;
            if (cmp.hardMismatchPixels > maxHardMismatchPixels) maxHardMismatchPixels = cmp.hardMismatchPixels;
            if (cmp.meanAbsError > maxMeanAbsError) maxMeanAbsError = cmp.meanAbsError;
            if (cmp.maxChannelDiff > maxChannelDiff) maxChannelDiff = cmp.maxChannelDiff;

            if (cmp.passed) {
              passedCount++;
            } else {
              failures.push({
                icon: iconName,
                scene: `${trackLabel}-${step}`,
                reason: cmp.reason,
                mismatchRatio: cmp.mismatchRatio,
                hardMismatchPixels: cmp.hardMismatchPixels,
                meanAbsError: cmp.meanAbsError,
                maxChannelDiff: cmp.maxChannelDiff,
                diffPngBuffer: cmp.diffPngBuffer,
              });
            }
          }
        }

        parentPort.postMessage({
          type: 'motion129Done',
          id: msg.id,
          iconName,
          total: (MOTION_STEPS + 1) * 2,
          passed: passedCount,
          maxMismatchRatio,
          maxHardMismatchPixels,
          maxMeanAbsError,
          maxChannelDiff,
          distinctUpstreamSvgs: svgRgbaCache.size,
          failures,
        });
      } else if (msg.type === 'interruptScenario') {
        const { scenario, size, frames } = msg;
        const ic = iconByName.get(scenario.icon);
        const preRev = Buffer.from(frames[0]);
        const rev0 = Buffer.from(frames[1]);
        const revEnd = Buffer.from(frames[9]);
        const staticTarget = Buffer.from(frames[10]);

        // 1. Check reversal continuity (pre-reversal vs reversal k_new=0)
        const jumpCmp = compareRgbaBuffers(preRev, rev0, size, size, PARITY_CONFIG, true);

        // 2. Check exact landing (k_new=1 vs static target pose)
        const landCmp = compareRgbaBuffers(staticTarget, revEnd, size, size, PARITY_CONFIG, true);

        // 3. Check final landing vs upstream static target pose
        const rawEndSvg = renderMod.renderSVG(ic, {
          accent: scenario.color,
          variant: scenario.variant,
          size,
          pad: 0,
          hover: scenario.endHover,
          state: scenario.endActive ? { active: true } : {},
        });
        const upEndRgba = rasterizeSvgToRgba(resolveLayeredPathLength(stripSvgFilters(rawEndSvg)), size);
        const upLandCmp = compareRgbaBuffers(upEndRgba, revEnd, size, size, PARITY_CONFIG, true);

        // 4. Measure max deviation vs real upstream runtime.js animate() across k_new = 0..8/8
        const { svgs: upSvgs, preRevChanged, ticks: upstreamTicks } = sampleUpstreamInterruptSvgs(
          renderMod,
          runtimeMod,
          colorMod,
          virtualClock,
          ic,
          scenario,
          size,
        );
        let maxDevMismatchRatio = 0;
        let maxDevHardMismatchPixels = 0;
        let maxDevMeanAbsError = 0;
        let maxDevChannelDiff = 0;
        let maxDevStep = 0;

        for (let j = 0; j <= 8; j++) {
          const refRgba = rasterizeSvgToRgba(upSvgs[j], size);
          const actRgba = Buffer.from(frames[1 + j]);
          const dev = compareRgbaBuffers(refRgba, actRgba, size, size, PARITY_CONFIG, false);
          if (
            dev.meanAbsError > maxDevMeanAbsError ||
            (dev.meanAbsError === maxDevMeanAbsError && dev.mismatchRatio > maxDevMismatchRatio)
          ) {
            maxDevStep = j;
          }
          if (dev.mismatchRatio > maxDevMismatchRatio) maxDevMismatchRatio = dev.mismatchRatio;
          if (dev.hardMismatchPixels > maxDevHardMismatchPixels) maxDevHardMismatchPixels = dev.hardMismatchPixels;
          if (dev.meanAbsError > maxDevMeanAbsError) maxDevMeanAbsError = dev.meanAbsError;
          if (dev.maxChannelDiff > maxDevChannelDiff) maxDevChannelDiff = dev.maxChannelDiff;
        }

        parentPort.postMessage({
          type: 'interruptDone',
          id: msg.id,
          scenario: {
            icon: scenario.icon,
            name: scenario.name,
            expectZeroJump: scenario.expectZeroJump,
          },
          reversalJump: {
            mismatchedPixels: jumpCmp.mismatchedPixels,
            hardMismatchPixels: jumpCmp.hardMismatchPixels,
            maxChannelDiff: jumpCmp.maxChannelDiff,
            meanAbsError: jumpCmp.meanAbsError,
            zeroJump: jumpCmp.maxChannelDiff === 0 && jumpCmp.mismatchedPixels === 0,
            diffPngBuffer: jumpCmp.maxChannelDiff > 0 && scenario.expectZeroJump ? renderThreePanelDiffFromRgba(preRev, rev0, size, size, 0) : null,
          },
          landingVsKotlinStatic: {
            mismatchedPixels: landCmp.mismatchedPixels,
            maxChannelDiff: landCmp.maxChannelDiff,
            exactMatch: landCmp.maxChannelDiff === 0 && landCmp.mismatchedPixels === 0,
            diffPngBuffer: landCmp.maxChannelDiff > 0 ? renderThreePanelDiffFromRgba(staticTarget, revEnd, size, size, 0) : null,
          },
          landingVsUpstreamStatic: {
            passed: upLandCmp.passed,
            reason: upLandCmp.reason,
            mismatchRatio: upLandCmp.mismatchRatio,
            hardMismatchPixels: upLandCmp.hardMismatchPixels,
            meanAbsError: upLandCmp.meanAbsError,
            maxChannelDiff: upLandCmp.maxChannelDiff,
            diffPngBuffer: upLandCmp.diffPngBuffer,
          },
          deviationVsUpstreamRuntime: {
            maxMismatchRatio: +maxDevMismatchRatio.toFixed(6),
            maxHardMismatchPixels: maxDevHardMismatchPixels,
            maxMeanAbsError: +maxDevMeanAbsError.toFixed(4),
            maxChannelDiff: +maxDevChannelDiff.toFixed(2),
            worstStepFraction: `${maxDevStep}/8`,
            upstreamTicks,
            upstreamPreRevChanged: preRevChanged,
          },
        });
      }
    } catch (err) {
      parentPort.postMessage({ type: 'error', id: msg.id, error: err.stack || err.message });
    }
  });
}

// ---------- Main Thread Orchestrator ----------

class WorkerPool {
  constructor(workerCount, workerDataPayload) {
    this.workers = [];
    this.idle = [];
    this.queue = [];
    this.nextId = 1;
    this.pending = new Map();

    for (let i = 0; i < workerCount; i++) {
      const w = new Worker(__filename, { workerData: workerDataPayload });
      w.on('message', (msg) => {
        const entry = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        this.idle.push(w);
        this._pump();
        if (!entry) return;
        if (msg.type === 'error') entry.reject(new Error(msg.error));
        else entry.resolve(msg);
      });
      w.on('error', (err) => {
        for (const [, p] of this.pending) p.reject(err);
        this.pending.clear();
      });
      this.workers.push(w);
      this.idle.push(w);
    }
  }

  run(payload, transferList = []) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      this.queue.push({ id, payload: { ...payload, id }, transferList, resolve, reject });
      this._pump();
    });
  }

  _pump() {
    while (this.idle.length > 0 && this.queue.length > 0) {
      const w = this.idle.pop();
      const job = this.queue.shift();
      this.pending.set(job.id, { resolve: job.resolve, reject: job.reject });
      w.postMessage(job.payload, job.transferList);
    }
  }

  async close() {
    await Promise.all(this.workers.map((w) => w.terminate()));
  }
}

/**
 * Spawns Gradle `:renderLayeredParity` connected to a local loopback TCP server,
 * invoking `onFrame(sceneIdx, rgbaBuffer)` as each frame streams in from Compose Desktop.
 */
async function streamFromDesktopRenderer(repoRoot, mode, requestPath, onFrame) {
  let receivedSentinel = false;

  const server = net.createServer();
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();

  let streamError = null;
  const socketDone = new Promise((resolve, reject) => {
    server.once('connection', (socket) => {
      const chunks = [];
      let totalBuffered = 0;
      const ctl = {
        paused: false,
        pause() {
          if (!this.paused) {
            this.paused = true;
            socket.pause();
          }
        },
        resume() {
          if (this.paused) {
            this.paused = false;
            socket.resume();
          }
        },
      };

      const drain = () => {
        while (totalBuffered >= 4) {
          const buf = chunks.length === 1 ? chunks[0] : Buffer.concat(chunks, totalBuffered);
          chunks.length = 0;
          chunks.push(buf);

          let offset = 0;
          while (buf.length - offset >= 4) {
            const sceneIdx = buf.readInt32BE(offset);
            if (sceneIdx === -1) {
              receivedSentinel = true;
              offset += 4;
              break;
            }
            if (buf.length - offset < 8) break;
            const len = buf.readInt32BE(offset + 4);
            if (buf.length - offset < 8 + len) break;

            const frameArr = new Uint8Array(len);
            buf.copy(frameArr, 0, offset + 8, offset + 8 + len);
            offset += 8 + len;
            try {
              onFrame(sceneIdx, frameArr, ctl);
            } catch (err) {
              streamError = err;
            }
          }

          if (offset === buf.length) {
            chunks.length = 0;
            totalBuffered = 0;
          } else {
            const rem = buf.subarray(offset);
            chunks[0] = rem;
            totalBuffered = rem.length;
            break;
          }
          if (receivedSentinel) break;
        }
      };

      socket.on('data', (chunk) => {
        chunks.push(chunk);
        totalBuffered += chunk.length;
        drain();
      });
      socket.on('error', (err) => reject(err));
      socket.on('end', () => {
        drain();
        if (streamError) reject(streamError);
        else resolve();
      });
    });
  });

  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const cmd = isWin ? 'cmd.exe' : gradleScript;
  const gradleArgs = [
    ':renderLayeredParity',
    `-Pkubai.parity.mode=${mode}`,
    `-Pkubai.parity.request=${requestPath}`,
    `-Pkubai.parity.port=${port}`,
    '--console=plain',
  ];
  const args = isWin ? ['/c', gradleScript, ...gradleArgs] : gradleArgs;

  const child = spawn(cmd, args, { cwd: repoRoot, stdio: 'inherit', env: rendererEnv });
  const exitCode = await new Promise((resolve, reject) => {
    child.on('error', reject);
    child.on('close', resolve);
  });

  if (exitCode !== 0) {
    server.close();
    throw new Error(`:renderLayeredParity (mode=${mode}) exited with code ${exitCode}`);
  }

  await socketDone;
  server.close();

  if (!receivedSentinel) {
    throw new Error(`:renderLayeredParity (mode=${mode}) closed socket without sentinel`);
  }
}

// ---------- A13 Report Validation ----------

function verifyRecordingReportA13(repoRoot, manifestNames) {
  const reportPath = path.join(repoRoot, 'tools', 'converter', 'reports', 'layered-recording-report.json');
  if (!fs.existsSync(reportPath)) {
    throw new Error(`Missing recording report: ${reportPath}`);
  }
  const report = JSON.parse(fs.readFileSync(reportPath, 'utf8'));
  const errors = [];

  const reportNames = (report.icons || []).map((i) => i.name).sort();
  const expectedNames = [...manifestNames].sort();
  if (reportNames.length !== expectedNames.length) {
    errors.push(`Icon count mismatch: report=${reportNames.length}, manifest=${expectedNames.length}`);
  } else {
    for (let i = 0; i < expectedNames.length; i++) {
      if (reportNames[i] !== expectedNames[i]) {
        errors.push(`Icon mismatch at ${i}: report=${reportNames[i]} vs manifest=${expectedNames[i]}`);
        break;
      }
    }
  }

  let totalTracks = 0;
  let maxShapeError = 0;
  let maxOpacityError = 0;
  let totalBreakpoints = 0;
  let maxSampleCount = 0;
  let sumSampleCount = 0;

  for (const ic of report.icons || []) {
    const expectedTracks = ic.tap ? 12 : 2;
    if (!Array.isArray(ic.tracks) || ic.tracks.length !== expectedTracks) {
      errors.push(`Icon '${ic.name}' expected ${expectedTracks} tracks, got ${ic.tracks?.length}`);
      continue;
    }
    for (const tr of ic.tracks) {
      totalTracks++;
      if (typeof tr.sampleCount !== 'number' || tr.sampleCount < 2) {
        errors.push(`Icon '${ic.name}' track ${tr.fromPose}->${tr.toPose} invalid sampleCount=${tr.sampleCount}`);
      }
      if (typeof tr.breakpointCount !== 'number' || tr.breakpointCount < 0) {
        errors.push(`Icon '${ic.name}' track ${tr.fromPose}->${tr.toPose} invalid breakpointCount=${tr.breakpointCount}`);
      }
      if (typeof tr.maxShapeError !== 'number' || tr.maxShapeError > SHAPE_TOL) {
        errors.push(`Icon '${ic.name}' track ${tr.fromPose}->${tr.toPose} shape error ${tr.maxShapeError} > ${SHAPE_TOL}`);
      }
      if (typeof tr.maxOpacityError !== 'number' || tr.maxOpacityError > OPACITY_TOL) {
        errors.push(`Icon '${ic.name}' track ${tr.fromPose}->${tr.toPose} opacity error ${tr.maxOpacityError} > ${OPACITY_TOL}`);
      }
      totalBreakpoints += tr.breakpointCount;
      sumSampleCount += tr.sampleCount;
      if (tr.sampleCount > maxSampleCount) maxSampleCount = tr.sampleCount;
      if (tr.maxShapeError > maxShapeError) maxShapeError = tr.maxShapeError;
      if (tr.maxOpacityError > maxOpacityError) maxOpacityError = tr.maxOpacityError;
    }
  }

  return {
    passed: errors.length === 0,
    reportPath: path.relative(repoRoot, reportPath).replace(/\\/g, '/'),
    totalIcons: reportNames.length,
    totalTracks,
    totalBreakpoints,
    maxSampleCount,
    avgSampleCount: +(sumSampleCount / Math.max(1, totalTracks)).toFixed(2),
    maxShapeError: +maxShapeError.toFixed(4),
    maxOpacityError: +maxOpacityError.toFixed(4),
    shapeTolerance: SHAPE_TOL,
    opacityTolerance: OPACITY_TOL,
    errors: errors.slice(0, 50),
  };
}

// ---------- Diverse Icon Selections for Custom Color (A12) and Interruption (A15) ----------

const CUSTOM_COLOR_SAMPLE = [
  'folder', 'folder-plus', 'bell', 'bell-off', 'bookmark', 'bookmark-plus',
  'calendar', 'languages', 'parking', 'spell-check', 'circle-help', 'list-ordered', 'quiz',
  'ufo', 'yarn-ball', 'coffee', 'circle-check', 'atom', 'burger', 'pipette',
  'cooler', 'first-aid', 'bird', 'baby-bottle', 'heart', 'star', 'mail', 'clock',
  'basketball', 'waves',
];

const CUSTOM_ACCENTS = ['#E11D48', '#10B981', '#F59E0B'];

const BADGE_COLOR_SAMPLE = [
  'folder-plus', 'folder-check', 'folder-x', 'folder-alert', 'folder-heart',
  'bell-plus', 'bell-clock', 'bookmark-plus', 'calendar-check', 'coffee-heart',
];

const INTERRUPT_SAMPLE = [
  { icon: 'folder', expectZeroJump: true },
  { icon: 'folder-plus', expectZeroJump: true },
  { icon: 'bell', expectZeroJump: true },
  { icon: 'bell-plus', expectZeroJump: true },
  { icon: 'bell-off', expectZeroJump: true },
  { icon: 'bookmark', expectZeroJump: true, tap: true },
  { icon: 'bookmark-plus', expectZeroJump: true, tap: true },
  { icon: 'mail', expectZeroJump: true },
  { icon: 'heart', expectZeroJump: true },
  { icon: 'star', expectZeroJump: true },
  { icon: 'clock', expectZeroJump: true },
  { icon: 'alarm-clock', expectZeroJump: true },
  { icon: 'bird', expectZeroJump: true },
  { icon: 'ufo', expectZeroJump: true },
  { icon: 'coffee', expectZeroJump: true },
  { icon: 'circle-check', expectZeroJump: true },
  { icon: 'calendar', expectZeroJump: true },
  { icon: 'parking', expectZeroJump: true },
  { icon: 'atom', expectZeroJump: true },
  { icon: 'yarn-ball', expectZeroJump: true },
  { icon: 'thumbs-up', expectZeroJump: true },
  { icon: 'compass', expectZeroJump: true },
  { icon: 'cooler', expectZeroJump: false }, // lid flips skeleton between lt/lu mid-swing (R9 #5)
  { icon: 'first-aid', expectZeroJump: false }, // lid flips skeleton between lt/lu mid-swing (R9 #5)
];

// ---------- Main Exported Runner ----------

export async function runLayeredParity(opts) {
  const tSuiteStart = Date.now();
  const upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  const algoCheck = checkUpstreamAlgoHashes(upstreamRoot);
  if (!algoCheck.ok) {
    console.warn(`[parity:layered] WARNING: Upstream algorithm file(s) changed: ${algoCheck.changed.join(', ')}`);
  }

  const manifestPath = path.join(opts.repoRoot, 'tools', 'converter', 'manifests', 'layered.json');
  const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  const iconNames = opts.icons || manifest.names;
  const iconSet = new Set(iconNames);

  const diffDir = path.join(opts.outDir, 'diff');
  fs.rmSync(opts.outDir, { recursive: true, force: true });
  fs.mkdirSync(opts.outDir, { recursive: true });

  const workerCount = Math.max(2, Math.min(os.cpus().length, 8));
  console.log(`[parity:layered] Icons=${iconNames.length}, size=${opts.size}px, workers=${workerCount}`);

  // =========================================================================
  // 1. A13: Recording report verification
  // =========================================================================
  console.log('[parity:layered] [A13] Verifying layered-recording-report.json...');
  const a13 = verifyRecordingReportA13(opts.repoRoot, manifest.names);
  console.log(
    `[parity:layered] [A13] ${a13.passed ? 'PASS' : 'FAIL'}: ${a13.totalIcons} icons, ${a13.totalTracks} tracks, `
    + `maxShapeError=${a13.maxShapeError} (<= ${SHAPE_TOL}), maxOpacityError=${a13.maxOpacityError} (<= ${OPACITY_TOL})`,
  );

  const pool = new WorkerPool(workerCount, { upstreamRoot, mode: 'layered', textFonts: resolveTextFonts() });

  try {
    // =======================================================================
    // 2. A12: Static parity (ALL icons in color + soft, plus custom colors & badgeColors)
    // =======================================================================
    const staticScenes = [];
    const addStatic = (icon, variant, color, badgeColor, sceneLabel, hover = false, active = false) => {
      const pascal = toPascalCase(icon);
      staticScenes.push({
        sceneIdx: staticScenes.length,
        icon,
        ktClass: `io.github.cuberwu.kubai.icons.layered.${pascal}Kt`,
        getter: `get${pascal}`,
        size: opts.size,
        color,
        variant,
        badgeColor,
        hover,
        active,
        scene: sceneLabel,
      });
    };

    for (const icon of iconNames) {
      addStatic(icon, 'color', opts.color, 'default', 'static-color');
      addStatic(icon, 'soft', opts.color, 'default', 'static-soft');
    }

    // Custom primary color parameter checks across diverse icons in both color and soft variants
    const customIcons = CUSTOM_COLOR_SAMPLE.filter((n) => iconSet.has(n));
    for (const icon of customIcons) {
      for (const accent of CUSTOM_ACCENTS) {
        addStatic(icon, 'color', accent, 'default', `color-${accent.slice(1)}`);
        addStatic(icon, 'soft', accent, 'default', `soft-${accent.slice(1)}`);
      }
    }

    // Badge color checks (`default`, `semantic`, custom `#7C3AED`)
    const badgeIcons = BADGE_COLOR_SAMPLE.filter((n) => iconSet.has(n));
    for (const icon of badgeIcons) {
      addStatic(icon, 'color', opts.color, 'semantic', 'badge-semantic');
      addStatic(icon, 'color', opts.color, '#7C3AED', 'badge-custom-7C3AED');
    }

    // Tap icon 4 static poses (`bookmark` + badge variants when present)
    for (const tapName of ['bookmark', 'bookmark-plus', 'bookmark-minus', 'bookmark-check', 'bookmark-x']) {
      if (!iconSet.has(tapName)) continue;
      addStatic(tapName, 'color', opts.color, 'default', 'tap-hover-false-active-true', false, true);
      addStatic(tapName, 'color', opts.color, 'default', 'tap-hover-true-active-false', true, false);
      addStatic(tapName, 'color', opts.color, 'default', 'tap-hover-true-active-true', true, true);
    }

    const staticReqPath = path.join(opts.outDir, 'static-request.tsv');
    fs.writeFileSync(
      staticReqPath,
      staticScenes
        .map((s) => [s.sceneIdx, s.ktClass, s.getter, s.size, s.color, s.variant, s.badgeColor, s.hover, s.active].join('\t'))
        .join('\n') + '\n',
      'utf8',
    );

    console.log(`[parity:layered] [A12] Streaming ${staticScenes.length} static scenes (color + soft + custom colors + badges)...`);
    const tA12 = Date.now();
    const staticPromises = [];
    let staticBatch = [];
    const STATIC_BATCH_SIZE = 32;

    const flushStaticBatch = () => {
      if (staticBatch.length === 0) return;
      const items = staticBatch;
      staticBatch = [];
      const transfers = items.map((it) => it.actRgba.buffer);
      staticPromises.push(pool.run({ type: 'staticBatch', items }, transfers));
    };

    await streamFromDesktopRenderer(opts.repoRoot, 'static', staticReqPath, (sceneIdx, rgbaBuf) => {
      const s = staticScenes[sceneIdx];
      const copy = new Uint8Array(rgbaBuf.length);
      copy.set(rgbaBuf);
      staticBatch.push({
        sceneIdx: s.sceneIdx,
        icon: s.icon,
        scene: s.scene,
        size: s.size,
        color: s.color,
        variant: s.variant,
        badgeColor: s.badgeColor,
        hover: s.hover,
        active: s.active,
        actRgba: copy,
      });
      if (staticBatch.length >= STATIC_BATCH_SIZE) flushStaticBatch();
    });
    flushStaticBatch();

    const staticBatchResults = await Promise.all(staticPromises);
    const a12Failures = [];
    let a12MaxMismatchRatio = 0;
    let a12MaxHard = 0;
    let a12MaxMae = 0;
    let a12MaxChDiff = 0;
    const a12Worst = [];

    for (const batchRes of staticBatchResults) {
      for (const r of batchRes.results) {
        if (r.mismatchRatio > a12MaxMismatchRatio) a12MaxMismatchRatio = r.mismatchRatio;
        if (r.hardMismatchPixels > a12MaxHard) a12MaxHard = r.hardMismatchPixels;
        if (r.meanAbsError > a12MaxMae) a12MaxMae = r.meanAbsError;
        if (r.maxChannelDiff > a12MaxChDiff) a12MaxChDiff = r.maxChannelDiff;

        if (!r.passed) {
          let diffPath = null;
          if (r.diffPngBuffer) {
            diffPath = path.join(diffDir, 'a12', `${r.icon}__${r.scene}.png`);
            writeDiffPng(diffPath, Buffer.from(r.diffPngBuffer));
          }
          a12Failures.push({
            icon: r.icon,
            scene: r.scene,
            reason: r.reason,
            mismatchRatio: r.mismatchRatio,
            hardMismatchPixels: r.hardMismatchPixels,
            meanAbsError: r.meanAbsError,
            maxChannelDiff: r.maxChannelDiff,
            diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
          });
        }
        if (a12Worst.length < 15 || r.hardMismatchPixels > 0 || r.mismatchRatio > a12Worst[a12Worst.length - 1].mismatchRatio) {
          a12Worst.push({
            icon: r.icon,
            scene: r.scene,
            mismatchRatio: r.mismatchRatio,
            hardMismatchPixels: r.hardMismatchPixels,
            meanAbsError: r.meanAbsError,
            maxChannelDiff: r.maxChannelDiff,
            passed: r.passed,
          });
          a12Worst.sort((a, b) => b.hardMismatchPixels - a.hardMismatchPixels || b.mismatchRatio - a.mismatchRatio || b.meanAbsError - a.meanAbsError);
          if (a12Worst.length > 15) a12Worst.length = 15;
        }
      }
    }

    const a12 = {
      passed: a12Failures.length === 0,
      total: staticScenes.length,
      passedCount: staticScenes.length - a12Failures.length,
      failedCount: a12Failures.length,
      elapsedSec: +((Date.now() - tA12) / 1000).toFixed(2),
      metrics: {
        maxMismatchRatio: +a12MaxMismatchRatio.toFixed(6),
        maxHardMismatchPixels: a12MaxHard,
        maxMeanAbsError: +a12MaxMae.toFixed(4),
        maxChannelDiff: +a12MaxChDiff.toFixed(2),
      },
      worst15: a12Worst,
      failures: a12Failures,
    };
    console.log(
      `[parity:layered] [A12] ${a12.passed ? 'PASS' : 'FAIL'}: ${a12.passedCount}/${a12.total} passed `
      + `(${a12.elapsedSec}s, maxMismatchRatio=${a12.metrics.maxMismatchRatio}, maxHard=${a12.metrics.maxHardMismatchPixels}, maxMAE=${a12.metrics.maxMeanAbsError})`,
    );

    // =======================================================================
    // 3. A14: Uninterrupted forward & return across ALL 129 uniform moments for ALL icons
    // =======================================================================
    const framesPerIcon = (MOTION_STEPS + 1) * 2; // 258
    const motionReqLines = iconNames.map((icon, i) => {
      const pascal = toPascalCase(icon);
      return [
        i * framesPerIcon,
        `io.github.cuberwu.kubai.icons.layered.${pascal}Kt`,
        `get${pascal}`,
        opts.size,
        opts.color,
        'color',
        'default',
        'ALL',
        'ALL',
      ].join('\t');
    });
    const motionReqPath = path.join(opts.outDir, 'motion129-request.tsv');
    fs.writeFileSync(motionReqPath, motionReqLines.join('\n') + '\n', 'utf8');

    console.log(
      `[parity:layered] [A14] Streaming ${iconNames.length} icons x 2 tracks x 129 moments `
      + `(${iconNames.length * framesPerIcon} total frames)...`,
    );
    const tA14 = Date.now();

    let curIconIdx = -1;
    let curFrames = null;
    let curReceived = 0;
    let motionCtl = null;
    const inFlightMotion = new Set();
    const maxInFlightIcons = Math.max(8, workerCount * 4);
    const resumeInFlightIcons = Math.max(4, workerCount * 2);
    const a14Failures = [];
    let a14TotalFrames = 0;
    let a14PassedFrames = 0;
    let a14DistinctUpstreamSvgs = 0;
    let a14MaxMismatchRatio = 0;
    let a14MaxHard = 0;
    let a14MaxMae = 0;
    let a14MaxChDiff = 0;
    let a14CompletedIcons = 0;
    const a14Worst = [];
    const a14WorstByRatio = [];
    const a14FailingIcons = [];

    const dispatchCompletedIcon = (iconIdx, framesArr) => {
      const iconName = iconNames[iconIdx];
      const transfers = [];
      for (let k = 0; k < framesArr.length; k++) {
        if (framesArr[k]) transfers.push(framesArr[k].buffer);
      }
      const p = pool
        .run(
          {
            type: 'motion129Icon',
            iconName,
            size: opts.size,
            color: opts.color,
            variant: 'color',
            framesByKey: framesArr,
          },
          transfers,
        )
        .then((res) => {
          a14CompletedIcons++;
          a14TotalFrames += res.total;
          a14PassedFrames += res.passed;
          a14DistinctUpstreamSvgs += res.distinctUpstreamSvgs;
          if (res.maxMismatchRatio > a14MaxMismatchRatio) a14MaxMismatchRatio = res.maxMismatchRatio;
          if (res.maxHardMismatchPixels > a14MaxHard) a14MaxHard = res.maxHardMismatchPixels;
          if (res.maxMeanAbsError > a14MaxMae) a14MaxMae = res.maxMeanAbsError;
          if (res.maxChannelDiff > a14MaxChDiff) a14MaxChDiff = res.maxChannelDiff;

          for (const f of res.failures) {
            let diffPath = null;
            if (f.diffPngBuffer && a14Failures.length < 100) {
              diffPath = path.join(diffDir, 'a14', `${f.icon}__${f.scene}.png`);
              writeDiffPng(diffPath, Buffer.from(f.diffPngBuffer));
            }
            a14Failures.push({
              icon: f.icon,
              scene: f.scene,
              reason: f.reason,
              mismatchRatio: f.mismatchRatio,
              hardMismatchPixels: f.hardMismatchPixels,
              meanAbsError: f.meanAbsError,
              maxChannelDiff: f.maxChannelDiff,
              diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
            });
          }

          if (res.failures.length > 0) {
            a14FailingIcons.push({
              icon: res.iconName,
              failedFrames: res.failures.length,
              maxMismatchRatio: +res.maxMismatchRatio.toFixed(6),
              maxHardMismatchPixels: res.maxHardMismatchPixels,
              maxMeanAbsError: +res.maxMeanAbsError.toFixed(4),
              maxChannelDiff: +res.maxChannelDiff.toFixed(2),
              firstScene: res.failures[0].scene,
            });
          }

          if (a14Worst.length < 15 || res.maxHardMismatchPixels > 0 || res.maxMismatchRatio > a14Worst[a14Worst.length - 1].maxMismatchRatio) {
            a14Worst.push({
              icon: res.iconName,
              maxMismatchRatio: +res.maxMismatchRatio.toFixed(6),
              maxHardMismatchPixels: res.maxHardMismatchPixels,
              maxMeanAbsError: +res.maxMeanAbsError.toFixed(4),
              maxChannelDiff: +res.maxChannelDiff.toFixed(2),
              failedFrames: res.failures.length,
            });
            a14Worst.sort((a, b) => b.maxHardMismatchPixels - a.maxHardMismatchPixels || b.maxMismatchRatio - a.maxMismatchRatio || b.maxMeanAbsError - a.maxMeanAbsError);
            if (a14Worst.length > 15) a14Worst.length = 15;
          }

          if (a14WorstByRatio.length < 15 || res.maxMismatchRatio > a14WorstByRatio[a14WorstByRatio.length - 1].maxMismatchRatio) {
            a14WorstByRatio.push({
              icon: res.iconName,
              maxMismatchRatio: +res.maxMismatchRatio.toFixed(6),
              maxHardMismatchPixels: res.maxHardMismatchPixels,
              maxMeanAbsError: +res.maxMeanAbsError.toFixed(4),
              maxChannelDiff: +res.maxChannelDiff.toFixed(2),
              failedFrames: res.failures.length,
            });
            a14WorstByRatio.sort((a, b) => b.maxMismatchRatio - a.maxMismatchRatio || b.maxMeanAbsError - a.maxMeanAbsError);
            if (a14WorstByRatio.length > 15) a14WorstByRatio.length = 15;
          }

          if (a14CompletedIcons % 250 === 0 || a14CompletedIcons === iconNames.length) {
            console.log(
              `[parity:layered] [A14] Progress: ${a14CompletedIcons}/${iconNames.length} icons `
              + `(${a14PassedFrames}/${a14TotalFrames} frames passed, ${a14Failures.length} failed, ${((Date.now() - tA14) / 1000).toFixed(1)}s)`,
            );
          }
        });
      inFlightMotion.add(p);
      if (inFlightMotion.size >= maxInFlightIcons) {
        motionCtl?.pause();
      }
      p.finally(() => {
        inFlightMotion.delete(p);
        if (inFlightMotion.size <= resumeInFlightIcons) {
          motionCtl?.resume();
        }
      });
    };

    await streamFromDesktopRenderer(opts.repoRoot, 'motion129', motionReqPath, (sceneIdx, rgbaArr, ctl) => {
      motionCtl = ctl;
      const iconIdx = Math.floor(sceneIdx / framesPerIcon);
      const localKey = sceneIdx - iconIdx * framesPerIcon;

      if (iconIdx !== curIconIdx) {
        if (curIconIdx >= 0 && curFrames) {
          dispatchCompletedIcon(curIconIdx, curFrames);
        }
        curIconIdx = iconIdx;
        curFrames = new Array(framesPerIcon);
        curReceived = 0;
      }

      curFrames[localKey] = rgbaArr;
      curReceived++;

      if (curReceived === framesPerIcon) {
        dispatchCompletedIcon(curIconIdx, curFrames);
        curIconIdx = -1;
        curFrames = null;
        curReceived = 0;
      }
    });
    if (curIconIdx >= 0 && curFrames) {
      dispatchCompletedIcon(curIconIdx, curFrames);
    }

    await Promise.all([...inFlightMotion]);

    const a14 = {
      passed: a14Failures.length === 0 && a14TotalFrames === iconNames.length * framesPerIcon,
      iconsVerified: a14CompletedIcons,
      momentsPerTrack: MOTION_STEPS + 1,
      tracksPerIcon: 2,
      totalFrames: a14TotalFrames,
      passedFrames: a14PassedFrames,
      failedFrames: a14Failures.length,
      distinctUpstreamSvgsRendered: a14DistinctUpstreamSvgs,
      elapsedSec: +((Date.now() - tA14) / 1000).toFixed(2),
      metrics: {
        maxMismatchRatio: +a14MaxMismatchRatio.toFixed(6),
        maxHardMismatchPixels: a14MaxHard,
        maxMeanAbsError: +a14MaxMae.toFixed(4),
        maxChannelDiff: +a14MaxChDiff.toFixed(2),
      },
      worst15: a14Worst,
      worst15ByRatio: a14WorstByRatio,
      failingIconsCount: a14FailingIcons.length,
      failingIcons: a14FailingIcons.sort((a, b) => b.maxMismatchRatio - a.maxMismatchRatio || b.failedFrames - a.failedFrames),
      failures: a14Failures.slice(0, 100),
    };
    console.log(
      `[parity:layered] [A14] ${a14.passed ? 'PASS' : 'FAIL'}: ${a14.passedFrames}/${a14.totalFrames} frames passed `
      + `(${a14.iconsVerified} icons, ${a14.elapsedSec}s, maxMismatchRatio=${a14.metrics.maxMismatchRatio}, maxHard=${a14.metrics.maxHardMismatchPixels})`,
    );

    // =======================================================================
    // 4. A15: Interruption scenarios (1/4, 1/2, 3/4 forward->return & return->forward + tap)
    // =======================================================================
    const interruptScenarios = [];
    const addInterrupt = (spec) => {
      const pascal = toPascalCase(spec.icon);
      interruptScenarios.push({
        baseSceneIdx: interruptScenarios.length * 11,
        ktClass: `io.github.cuberwu.kubai.icons.layered.${pascal}Kt`,
        getter: `get${pascal}`,
        size: opts.size,
        color: opts.color,
        variant: 'color',
        badgeColor: 'default',
        ...spec,
      });
    };

    const selectedInterruptIcons = INTERRUPT_SAMPLE.filter((entry) => iconSet.has(entry.icon));
    const fractions = [
      { label: '25', val: 0.25 },
      { label: '50', val: 0.50 },
      { label: '75', val: 0.75 },
    ];

    for (const entry of selectedInterruptIcons) {
      for (const fr of fractions) {
        // Forward interrupted at 1/4, 1/2, 3/4 -> return
        addInterrupt({
          icon: entry.icon,
          name: `fwd-${fr.label}-to-ret`,
          initHover: false,
          initActive: false,
          midHover: true,
          midActive: false,
          fraction: fr.val,
          endHover: false,
          endActive: false,
          expectZeroJump: entry.expectZeroJump,
        });
        // Return interrupted at 1/4, 1/2, 3/4 -> forward
        addInterrupt({
          icon: entry.icon,
          name: `ret-${fr.label}-to-fwd`,
          initHover: true,
          initActive: false,
          midHover: false,
          midActive: false,
          fraction: fr.val,
          endHover: true,
          endActive: false,
          expectZeroJump: entry.expectZeroJump,
        });
      }
      if (entry.tap) {
        // Also test active toggle interruption on tap icons
        addInterrupt({
          icon: entry.icon,
          name: 'active-on-50-to-off',
          initHover: false,
          initActive: false,
          midHover: false,
          midActive: true,
          fraction: 0.5,
          endHover: false,
          endActive: false,
          expectZeroJump: true,
        });
        addInterrupt({
          icon: entry.icon,
          name: 'hover-50-to-active-on',
          initHover: false,
          initActive: false,
          midHover: true,
          midActive: false,
          fraction: 0.5,
          endHover: true,
          endActive: true,
          expectZeroJump: true,
        });
      }
    }

    const intReqPath = path.join(opts.outDir, 'interrupt-request.tsv');
    fs.writeFileSync(
      intReqPath,
      interruptScenarios
        .map((s) => [
          s.baseSceneIdx, s.ktClass, s.getter, s.size, s.color, s.variant, s.badgeColor,
          s.initHover, s.initActive, s.midHover, s.midActive, s.fraction, s.endHover, s.endActive,
        ].join('\t'))
        .join('\n') + '\n',
      'utf8',
    );

    console.log(`[parity:layered] [A15] Streaming ${interruptScenarios.length} interruption scenarios (${selectedInterruptIcons.length} diverse icons)...`);
    const tA15 = Date.now();
    const intFramesByScenario = interruptScenarios.map(() => new Array(11));
    await streamFromDesktopRenderer(opts.repoRoot, 'interrupt', intReqPath, (sceneIdx, rgbaBuf) => {
      const sIdx = Math.floor(sceneIdx / 11);
      const local = sceneIdx - sIdx * 11;
      const copy = new Uint8Array(rgbaBuf.length);
      copy.set(rgbaBuf);
      intFramesByScenario[sIdx][local] = copy;
    });

    const intResults = await Promise.all(
      interruptScenarios.map((scenario, idx) => {
        const frames = intFramesByScenario[idx];
        const transfers = frames.map((f) => f.buffer);
        return pool.run({ type: 'interruptScenario', scenario, size: opts.size, frames }, transfers);
      }),
    );

    const a15Failures = [];
    let a15MaxDevMismatchRatio = 0;
    let a15MaxDevHard = 0;
    let a15MaxDevMae = 0;
    let a15MaxDevChDiff = 0;
    let a15ZeroJumpChecked = 0;
    let a15ZeroJumpPassed = 0;
    let a15ExactLandPassed = 0;
    const a15ScenarioSummaries = [];
    const upstreamAnimatedIcons = new Set();

    for (const r of intResults) {
      if (r.deviationVsUpstreamRuntime.upstreamTicks !== 10) {
        a15Failures.push({
          icon: r.scenario.icon,
          scene: `${r.scenario.name} (upstream-runtime-ticks)`,
          reason: `Upstream runtime.js executed ${r.deviationVsUpstreamRuntime.upstreamTicks} ticks (expected 10)`,
          diffImage: null,
        });
      }
      if (r.deviationVsUpstreamRuntime.upstreamPreRevChanged) {
        upstreamAnimatedIcons.add(r.scenario.icon);
      }
      if (r.scenario.expectZeroJump) {
        a15ZeroJumpChecked++;
        if (r.reversalJump.zeroJump) a15ZeroJumpPassed++;
        else {
          let diffPath = null;
          if (r.reversalJump.diffPngBuffer) {
            diffPath = path.join(diffDir, 'a15', `${r.scenario.icon}__${r.scenario.name}__jump.png`);
            writeDiffPng(diffPath, Buffer.from(r.reversalJump.diffPngBuffer));
          }
          a15Failures.push({
            icon: r.scenario.icon,
            scene: `${r.scenario.name} (reversal-jump)`,
            reason: `Discontinuity on reversal frame: maxChannelDiff=${r.reversalJump.maxChannelDiff}, mismatchedPixels=${r.reversalJump.mismatchedPixels}`,
            diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
          });
        }
      }

      if (r.landingVsKotlinStatic.exactMatch) a15ExactLandPassed++;
      else {
        let diffPath = null;
        if (r.landingVsKotlinStatic.diffPngBuffer) {
          diffPath = path.join(diffDir, 'a15', `${r.scenario.icon}__${r.scenario.name}__landing.png`);
          writeDiffPng(diffPath, Buffer.from(r.landingVsKotlinStatic.diffPngBuffer));
        }
        a15Failures.push({
          icon: r.scenario.icon,
          scene: `${r.scenario.name} (landing-vs-static)`,
          reason: `End frame did not match target static pose: maxChannelDiff=${r.landingVsKotlinStatic.maxChannelDiff}`,
          diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
        });
      }

      if (!r.landingVsUpstreamStatic.passed) {
        let diffPath = null;
        if (r.landingVsUpstreamStatic.diffPngBuffer) {
          diffPath = path.join(diffDir, 'a15', `${r.scenario.icon}__${r.scenario.name}__upstream-landing.png`);
          writeDiffPng(diffPath, Buffer.from(r.landingVsUpstreamStatic.diffPngBuffer));
        }
        a15Failures.push({
          icon: r.scenario.icon,
          scene: `${r.scenario.name} (landing-vs-upstream)`,
          reason: r.landingVsUpstreamStatic.reason,
          diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
        });
      }

      const dev = r.deviationVsUpstreamRuntime;
      if (dev.maxMismatchRatio > a15MaxDevMismatchRatio) a15MaxDevMismatchRatio = dev.maxMismatchRatio;
      if (dev.maxHardMismatchPixels > a15MaxDevHard) a15MaxDevHard = dev.maxHardMismatchPixels;
      if (dev.maxMeanAbsError > a15MaxDevMae) a15MaxDevMae = dev.maxMeanAbsError;
      if (dev.maxChannelDiff > a15MaxDevChDiff) a15MaxDevChDiff = dev.maxChannelDiff;

      a15ScenarioSummaries.push({
        icon: r.scenario.icon,
        scenario: r.scenario.name,
        expectZeroJump: r.scenario.expectZeroJump,
        reversalJumpMaxChannelDiff: r.reversalJump.maxChannelDiff,
        reversalZeroJump: r.reversalJump.zeroJump,
        landingExactStaticMatch: r.landingVsKotlinStatic.exactMatch,
        landingUpstreamPassed: r.landingVsUpstreamStatic.passed,
        maxDeviationVsUpstreamRuntime: dev,
      });
    }

    // Verify upstream runtime.js genuinely mutated the SVG pre-reversal for every tested icon.
    for (const entry of selectedInterruptIcons) {
      if (!upstreamAnimatedIcons.has(entry.icon)) {
        a15Failures.push({
          icon: entry.icon,
          scene: 'upstream-runtime-active',
          reason: `Upstream runtime.js never mutated SVG before reversal across all scenarios for '${entry.icon}'`,
          diffImage: null,
        });
      }
    }

    const a15 = {
      passed: a15Failures.length === 0,
      totalScenarios: interruptScenarios.length,
      iconsTested: selectedInterruptIcons.length,
      zeroJumpScenariosChecked: a15ZeroJumpChecked,
      zeroJumpScenariosPassed: a15ZeroJumpPassed,
      exactLandingPassed: a15ExactLandPassed,
      elapsedSec: +((Date.now() - tA15) / 1000).toFixed(2),
      maxDeviationVsUpstreamRuntime: {
        maxMismatchRatio: +a15MaxDevMismatchRatio.toFixed(6),
        maxHardMismatchPixels: a15MaxDevHard,
        maxMeanAbsError: +a15MaxDevMae.toFixed(4),
        maxChannelDiff: +a15MaxDevChDiff.toFixed(2),
      },
      scenarios: a15ScenarioSummaries,
      failures: a15Failures,
    };
    console.log(
      `[parity:layered] [A15] ${a15.passed ? 'PASS' : 'FAIL'}: ${a15.totalScenarios} scenarios `
      + `(zeroJump=${a15.zeroJumpScenariosPassed}/${a15.zeroJumpScenariosChecked}, exactLanding=${a15.exactLandingPassed}/${a15.totalScenarios}, `
      + `maxDevVsUpstream: mismatchRatio=${a15.maxDeviationVsUpstreamRuntime.maxMismatchRatio}, mae=${a15.maxDeviationVsUpstreamRuntime.maxMeanAbsError})`,
    );

    // =======================================================================
    // 5. Emit Combined Report
    // =======================================================================
    const allPassed = a12.passed && a13.passed && a14.passed && a15.passed;
    const report = {
      style: 'layered',
      passed: allPassed,
      elapsedSec: +((Date.now() - tSuiteStart) / 1000).toFixed(2),
      config: PARITY_CONFIG,
      motionConfig: LAYERED_MOTION_PARITY_CONFIG,
      upstreamAlgoCheck: { ok: algoCheck.ok, changed: algoCheck.changed },
      A12_staticAndColor: a12,
      A13_recordingReport: a13,
      A14_motion129: a14,
      A15_interruption: a15,
    };

    const reportPath = path.join(opts.outDir, 'report.json');
    fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', 'utf8');
    console.log(`[parity:layered] Overall: ${allPassed ? 'PASS' : 'FAIL'} (${report.elapsedSec}s) -> ${reportPath}`);

    if (!allPassed) {
      if (!a13.passed) console.error('[parity:layered] A13 FAILURES:', a13.errors.slice(0, 10));
      if (!a12.passed) {
        console.error('[parity:layered] A12 FAILING SCENES (first 20):');
        for (const f of a12.failures.slice(0, 20)) console.error(`  - ${f.icon} (${f.scene}): ${f.reason} -> ${f.diffImage}`);
      }
      if (!a14.passed) {
        console.error('[parity:layered] A14 FAILING FRAMES (first 20):');
        for (const f of a14.failures.slice(0, 20)) console.error(`  - ${f.icon} (${f.scene}): ${f.reason} -> ${f.diffImage}`);
      }
      if (!a15.passed) {
        console.error('[parity:layered] A15 FAILING SCENARIOS (first 20):');
        for (const f of a15.failures.slice(0, 20)) console.error(`  - ${f.icon} (${f.scene}): ${f.reason} -> ${f.diffImage}`);
      }
      process.exit(1);
    }
  } finally {
    await pool.close();
  }
}
