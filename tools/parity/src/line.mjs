// Line-style fidelity parity suite (R11, R14, A10, A11, A22).
// Uses ONLY MIT-licensed upstream directories:
//   icons-line/, packages/core/src/line.js, packages/core/src/line-motion.js
// Runs upstream line.js + line-motion.js directly against Compose Desktop offscreen PNGs
// using the exact unmodified tolerance configuration in config.mjs.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { Resvg } from '@resvg/resvg-js';
import { PARITY_CONFIG } from './config.mjs';
import { comparePngBuffers, writeDiffPng } from './compare.mjs';
import { checkUpstreamAlgoHashes } from './upstream-algo-hash.mjs';

function toPascalCase(name) {
  return name.split('-').map((p) => (p ? p[0].toUpperCase() + p.slice(1) : '')).join('');
}

function hexToRgb(hex) {
  const m = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(String(hex).trim());
  if (!m) throw new Error(`Invalid hex color: ${hex}`);
  const h = m[1].length === 3 ? [...m[1]].map((c) => c + c).join('') : m[1];
  return [0, 2, 4].map((i) => parseInt(h.slice(i, i + 2), 16));
}

function rgbToHex(rgb) {
  return '#' + rgb.map((v) => Math.max(0, Math.min(255, Math.round(v))).toString(16).padStart(2, '0')).join('').toUpperCase();
}

function mixSrgbHex(colorHex, sharePct, targetHex) {
  const c = hexToRgb(colorHex);
  const t = hexToRgb(targetHex);
  const s = sharePct / 100;
  const inv = 1 - s;
  return rgbToHex([c[0] * s + t[0] * inv, c[1] * s + t[1] * inv, c[2] * s + t[2] * inv]);
}

/**
 * Resolves all line-style CSS custom properties and sRGB `color-mix()` expressions
 * (including nested `var(--kl-light, color-mix(..., var(--kl-bg, #FFFFFF)))` and `var(--ki-b, ...)`).
 */
export function resolveLineSvgColors(svg, { color = '#5393FF', badgeColor = null, background = null } = {}) {
  let out = svg;
  out = out.replace(/var\(\s*--kl-bg\s*,\s*([^)]+)\)/g, (_m, fb) => (background ? background : fb.trim()));
  out = out.replace(/\bcurrentColor\b/g, color);
  out = out.replace(
    /color-mix\(\s*in\s+srgb\s*,\s*(#[0-9a-fA-F]{3,6})\s+([0-9.]+)%\s*,\s*(#[0-9a-fA-F]{3,6})\s*\)/gi,
    (_m, c1, pct, c2) => mixSrgbHex(c1, Number(pct), c2),
  );
  out = out.replace(/var\(\s*--kl-(?:light|fill)\s*,\s*([^)]+)\)/g, (_m, fb) => fb.trim());
  out = out.replace(/var\(\s*--ki-b\s*,\s*([^)]+)\)/g, (_m, fb) => (badgeColor ? badgeColor : fb.trim()));
  out = out.replace(/<svg\b([^>]*)>/, (tag) => tag.replace(/\sstyle="[^"]*"/, ''));

  if (/var\(|color-mix\(|\bcurrentColor\b/.test(out)) {
    throw new Error(`Unresolved CSS color expression in line SVG:\n${out.slice(0, 400)}`);
  }
  return out;
}

// ---------- Lightweight SVG DOM shim for running upstream line-motion.js unmodified ----------

class MiniElement {
  constructor(tagName, attrs = {}, ownerDocument = null) {
    this.tagName = tagName;
    this.attrs = new Map(Object.entries(attrs));
    this.children = [];
    this.parentNode = null;
    this.ownerDocument = ownerDocument;
  }

  get firstChild() {
    return this.children.length > 0 ? this.children[0] : null;
  }

  getAttribute(name) {
    return this.attrs.has(name) ? this.attrs.get(name) : null;
  }

  setAttribute(name, value) {
    this.attrs.set(name, String(value));
  }

  removeAttribute(name) {
    this.attrs.delete(name);
  }

  appendChild(child) {
    if (child.parentNode) {
      const idx = child.parentNode.children.indexOf(child);
      if (idx >= 0) child.parentNode.children.splice(idx, 1);
    }
    child.parentNode = this;
    this.children.push(child);
    return child;
  }

  insertBefore(child, ref) {
    if (!ref) return this.appendChild(child);
    if (child.parentNode) {
      const oldIdx = child.parentNode.children.indexOf(child);
      if (oldIdx >= 0) child.parentNode.children.splice(oldIdx, 1);
    }
    const idx = this.children.indexOf(ref);
    if (idx < 0) return this.appendChild(child);
    child.parentNode = this;
    this.children.splice(idx, 0, child);
    return child;
  }

  closest(tag) {
    let cur = this;
    while (cur) {
      if (cur.tagName === tag) return cur;
      cur = cur.parentNode;
    }
    return null;
  }

  querySelector(selector) {
    const all = this.querySelectorAll(selector);
    return all.length > 0 ? all[0] : null;
  }

  querySelectorAll(selector) {
    const out = [];
    const attrMatch = /^\[([^=\]]+)="([^"]*)"\]$/.exec(selector);
    const visit = (node) => {
      for (const child of node.children) {
        if (attrMatch) {
          if (child.getAttribute(attrMatch[1]) === attrMatch[2]) out.push(child);
        } else if (child.tagName === selector) {
          out.push(child);
        }
        visit(child);
      }
    };
    visit(this);
    return out;
  }
}

function createSvgDomFromMarkup(innerMarkup, { size, variant }) {
  const doc = {
    createElementNS(_ns, tag) {
      return new MiniElement(tag, {}, doc);
    },
  };
  const svg = new MiniElement('svg', {
    xmlns: 'http://www.w3.org/2000/svg',
    viewBox: '0 0 24 24',
    width: String(size),
    height: String(size),
    fill: 'none',
    'data-variant': variant,
  }, doc);

  const tagRe = /<\/([a-zA-Z0-9_-]+)>|<([a-zA-Z0-9_-]+)([^>]*?)(\/?)>/g;
  const attrRe = /([a-zA-Z0-9_:-]+)="([^"]*)"/g;
  const stack = [svg];
  let m;
  while ((m = tagRe.exec(innerMarkup)) !== null) {
    if (m[1]) {
      if (stack.length > 1) stack.pop();
    } else {
      const tagName = m[2];
      const attrStr = m[3] || '';
      const selfClosing = m[4] === '/';
      const attrs = {};
      let am;
      attrRe.lastIndex = 0;
      while ((am = attrRe.exec(attrStr)) !== null) {
        attrs[am[1]] = am[2];
      }
      const el = new MiniElement(tagName, attrs, doc);
      stack[stack.length - 1].appendChild(el);
      if (!selfClosing) stack.push(el);
    }
  }
  return svg;
}

// ---------- Exact SVG path length computation (for expanding pathLength="1" for resvg) ----------

// 16-point Gauss-Legendre nodes & weights on [0, 1]
const GL_T = [
  0.005299532504175, 0.027712488463384, 0.067184398806084, 0.122297795822498,
  0.191061877798678, 0.270991611171386, 0.359198224610371, 0.452493745081181,
  0.547506254918819, 0.640801775389629, 0.729008388828614, 0.808938122201322,
  0.877702204177502, 0.932815601193916, 0.972287511536616, 0.994700467495825,
];
const GL_W = [
  0.013576229705877, 0.031126761969324, 0.047579255841246, 0.062314485627767,
  0.074797994408288, 0.084578259697501, 0.091301707522462, 0.094725305227534,
  0.094725305227534, 0.091301707522462, 0.084578259697501, 0.074797994408288,
  0.062314485627767, 0.047579255841246, 0.031126761969324, 0.013576229705877,
];

function cubicLength(x0, y0, x1, y1, x2, y2, x3, y3) {
  let sum = 0;
  for (let i = 0; i < 16; i++) {
    const t = GL_T[i];
    const mt = 1 - t;
    const dx = 3 * mt * mt * (x1 - x0) + 6 * mt * t * (x2 - x1) + 3 * t * t * (x3 - x2);
    const dy = 3 * mt * mt * (y1 - y0) + 6 * mt * t * (y2 - y1) + 3 * t * t * (y3 - y2);
    sum += GL_W[i] * Math.hypot(dx, dy);
  }
  return sum;
}

function quadLength(x0, y0, x1, y1, x2, y2) {
  let sum = 0;
  for (let i = 0; i < 16; i++) {
    const t = GL_T[i];
    const mt = 1 - t;
    const dx = 2 * mt * (x1 - x0) + 2 * t * (x2 - x1);
    const dy = 2 * mt * (y1 - y0) + 2 * t * (y2 - y1);
    sum += GL_W[i] * Math.hypot(dx, dy);
  }
  return sum;
}

function arcLength(x1, y1, rxIn, ryIn, phiDeg, largeArc, sweep, x2, y2) {
  if (x1 === x2 && y1 === y2) return 0;
  let rx = Math.abs(rxIn);
  let ry = Math.abs(ryIn);
  if (rx === 0 || ry === 0) return Math.hypot(x2 - x1, y2 - y1);
  const phi = (phiDeg * Math.PI) / 180;
  const cosPhi = Math.cos(phi);
  const sinPhi = Math.sin(phi);
  const dx2 = (x1 - x2) / 2;
  const dy2 = (y1 - y2) / 2;
  const x1p = cosPhi * dx2 + sinPhi * dy2;
  const y1p = -sinPhi * dx2 + cosPhi * dy2;
  const lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
  if (lambda > 1) {
    const s = Math.sqrt(lambda);
    rx *= s;
    ry *= s;
  }
  const rx2 = rx * rx;
  const ry2 = ry * ry;
  const x1p2 = x1p * x1p;
  const y1p2 = y1p * y1p;
  const num = Math.max(0, rx2 * ry2 - rx2 * y1p2 - ry2 * x1p2);
  const den = rx2 * y1p2 + ry2 * x1p2;
  const sq = den === 0 ? 0 : Math.sqrt(num / den);
  const sign = largeArc === sweep ? -1 : 1;
  const cxp = sign * sq * ((rx * y1p) / ry);
  const cyp = sign * sq * ((-ry * x1p) / rx);
  const cx = cosPhi * cxp - sinPhi * cyp + (x1 + x2) / 2;
  const cy = sinPhi * cxp + cosPhi * cyp + (y1 + y2) / 2;
  const ux = (x1p - cxp) / rx;
  const uy = (y1p - cyp) / ry;
  const vx = (-x1p - cxp) / rx;
  const vy = (-y1p - cyp) / ry;
  const theta1 = Math.atan2(uy, ux);
  let dTheta = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
  if (!sweep && dTheta > 0) dTheta -= 2 * Math.PI;
  else if (sweep && dTheta < 0) dTheta += 2 * Math.PI;

  const segments = Math.max(1, Math.ceil(Math.abs(dTheta) / (Math.PI / 2)));
  const delta = dTheta / segments;
  const alpha = (4 / 3) * Math.tan(delta / 4);
  let len = 0;
  let px = x1;
  let py = y1;
  for (let i = 0; i < segments; i++) {
    const t1 = theta1 + i * delta;
    const t2 = t1 + delta;
    const c1 = Math.cos(t1), s1 = Math.sin(t1);
    const c2 = Math.cos(t2), s2 = Math.sin(t2);
    const cp1x = cx + cosPhi * (rx * (c1 - alpha * s1)) - sinPhi * (ry * (s1 + alpha * c1));
    const cp1y = cy + sinPhi * (rx * (c1 - alpha * s1)) + cosPhi * (ry * (s1 + alpha * c1));
    const cp2x = cx + cosPhi * (rx * (c2 + alpha * s2)) - sinPhi * (ry * (s2 - alpha * c2));
    const cp2y = cy + sinPhi * (rx * (c2 + alpha * s2)) + cosPhi * (ry * (s2 - alpha * c2));
    const ex = i === segments - 1 ? x2 : cx + cosPhi * (rx * c2) - sinPhi * (ry * s2);
    const ey = i === segments - 1 ? y2 : cy + sinPhi * (rx * c2) + cosPhi * (ry * s2);
    len += cubicLength(px, py, cp1x, cp1y, cp2x, cp2y, ex, ey);
    px = ex;
    py = ey;
  }
  return len;
}

const pathLengthCache = new Map();

function computeSvgPathLength(d) {
  if (pathLengthCache.has(d)) return pathLengthCache.get(d);
  const tok = d.match(/[a-zA-Z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?/g) || [];
  const ARGS = { m: 2, l: 2, h: 1, v: 1, c: 6, s: 4, q: 4, t: 2, a: 7, z: 0 };
  let total = 0;
  let cmd = '', prevCmd = '';
  let i = 0;
  let curX = 0, curY = 0, startX = 0, startY = 0, lastCx = 0, lastCy = 0;
  while (i < tok.length) {
    if (/^[a-zA-Z]$/.test(tok[i])) {
      cmd = tok[i++];
      if (cmd === 'Z' || cmd === 'z') {
        total += Math.hypot(startX - curX, startY - curY);
        curX = startX;
        curY = startY;
        lastCx = curX;
        lastCy = curY;
        prevCmd = cmd;
        continue;
      }
    }
    const c = cmd.toLowerCase();
    const rel = cmd !== cmd.toUpperCase();
    const n = ARGS[c];
    if (!n || i + n > tok.length) break;
    const a = tok.slice(i, i + n).map(Number);
    i += n;
    if (c === 'm') {
      const nx = rel ? curX + a[0] : a[0];
      const ny = rel ? curY + a[1] : a[1];
      curX = nx; curY = ny; startX = nx; startY = ny; lastCx = nx; lastCy = ny;
      prevCmd = cmd;
      cmd = rel ? 'l' : 'L';
    } else if (c === 'l') {
      const nx = rel ? curX + a[0] : a[0];
      const ny = rel ? curY + a[1] : a[1];
      total += Math.hypot(nx - curX, ny - curY);
      curX = nx; curY = ny; lastCx = nx; lastCy = ny; prevCmd = cmd;
    } else if (c === 'h') {
      const nx = rel ? curX + a[0] : a[0];
      total += Math.abs(nx - curX);
      curX = nx; lastCx = curX; lastCy = curY; prevCmd = cmd;
    } else if (c === 'v') {
      const ny = rel ? curY + a[0] : a[0];
      total += Math.abs(ny - curY);
      curY = ny; lastCx = curX; lastCy = curY; prevCmd = cmd;
    } else if (c === 'c') {
      const x1 = rel ? curX + a[0] : a[0], y1 = rel ? curY + a[1] : a[1];
      const x2 = rel ? curX + a[2] : a[2], y2 = rel ? curY + a[3] : a[3];
      const x3 = rel ? curX + a[4] : a[4], y3 = rel ? curY + a[5] : a[5];
      total += cubicLength(curX, curY, x1, y1, x2, y2, x3, y3);
      lastCx = x2; lastCy = y2; curX = x3; curY = y3; prevCmd = cmd;
    } else if (c === 's') {
      const refl = prevCmd === 'C' || prevCmd === 'c' || prevCmd === 'S' || prevCmd === 's';
      const x1 = refl ? 2 * curX - lastCx : curX;
      const y1 = refl ? 2 * curY - lastCy : curY;
      const x2 = rel ? curX + a[0] : a[0], y2 = rel ? curY + a[1] : a[1];
      const x3 = rel ? curX + a[2] : a[2], y3 = rel ? curY + a[3] : a[3];
      total += cubicLength(curX, curY, x1, y1, x2, y2, x3, y3);
      lastCx = x2; lastCy = y2; curX = x3; curY = y3; prevCmd = cmd;
    } else if (c === 'q') {
      const x1 = rel ? curX + a[0] : a[0], y1 = rel ? curY + a[1] : a[1];
      const x2 = rel ? curX + a[2] : a[2], y2 = rel ? curY + a[3] : a[3];
      total += quadLength(curX, curY, x1, y1, x2, y2);
      lastCx = x1; lastCy = y1; curX = x2; curY = y2; prevCmd = cmd;
    } else if (c === 't') {
      const refl = prevCmd === 'Q' || prevCmd === 'q' || prevCmd === 'T' || prevCmd === 't';
      const x1 = refl ? 2 * curX - lastCx : curX;
      const y1 = refl ? 2 * curY - lastCy : curY;
      const x2 = rel ? curX + a[0] : a[0], y2 = rel ? curY + a[1] : a[1];
      total += quadLength(curX, curY, x1, y1, x2, y2);
      lastCx = x1; lastCy = y1; curX = x2; curY = y2; prevCmd = cmd;
    } else if (c === 'a') {
      const nx = rel ? curX + a[5] : a[5];
      const ny = rel ? curY + a[6] : a[6];
      total += arcLength(curX, curY, a[0], a[1], a[2], a[3] !== 0, a[4] !== 0, nx, ny);
      curX = nx; curY = ny; lastCx = nx; lastCy = ny; prevCmd = cmd;
    }
  }
  pathLengthCache.set(d, total);
  return total;
}

/**
 * Serializes a MiniElement DOM tree to SVG string while expanding SVG `pathLength="1"`
 * + inherited `stroke-dasharray` into concrete user-unit `stroke-dasharray` for resvg.
 */
function serializeSvgDomForResvg(node, inheritedDash = null) {
  const ownDash = node.getAttribute('stroke-dasharray');
  const effectiveDash = ownDash != null ? ownDash : inheritedDash;
  const isPath = node.tagName === 'path';
  const hasPathLength = isPath && node.getAttribute('pathLength') === '1';

  let attrsStr = '';
  for (const [k, v] of node.attrs.entries()) {
    if (k === 'pathLength') continue;
    if (k === 'stroke-dasharray' && !isPath) continue;
    if (k === 'stroke-dasharray' && isPath && hasPathLength) continue;
    attrsStr += ` ${k}="${v}"`;
  }

  if (isPath && effectiveDash != null) {
    if (hasPathLength) {
      const d = node.getAttribute('d') || '';
      const totalLen = computeSvgPathLength(d);
      const scaled = effectiveDash
        .trim()
        .split(/[\s,]+/)
        .map((num) => +(Number(num) * totalLen).toFixed(4))
        .join(' ');
      attrsStr += ` stroke-dasharray="${scaled}"`;
    } else if (ownDash == null) {
      attrsStr += ` stroke-dasharray="${effectiveDash}"`;
    }
  }

  if (node.children.length === 0) {
    return `<${node.tagName}${attrsStr}/>`;
  }
  const inner = node.children.map((c) => serializeSvgDomForResvg(c, effectiveDash)).join('');
  return `<${node.tagName}${attrsStr}>${inner}</${node.tagName}>`;
}

// ---------- Upstream renderer & binary pack comparison ----------

export async function createUpstreamLineRenderer(upstreamRoot) {
  const lineMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'line.js')).href
  );
  const motionMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'line-motion.js')).href
  );

  const defCache = new Map();
  function loadDef(iconName) {
    if (!defCache.has(iconName)) {
      const p = path.join(upstreamRoot, 'icons-line', `${iconName}.json`);
      defCache.set(iconName, JSON.parse(fs.readFileSync(p, 'utf8')));
    }
    return defCache.get(iconName);
  }

  function renderSvgToPng(svgString, size) {
    const resvg = new Resvg(svgString, {
      fitTo: { mode: 'width', value: size },
      background: 'rgba(0, 0, 0, 0)',
      shapeRendering: 2,
      font: { loadSystemFonts: false },
    });
    return resvg.render().asPng();
  }

  function resolveBadgeHex(def, badgeColor) {
    if (!badgeColor || badgeColor === 'default') return null;
    if (badgeColor === 'semantic') return def.tone || null;
    return badgeColor;
  }

  return {
    loadDef,

    inspectMotion(iconName, { variant = 'outline', strokeWidth = 2 } = {}) {
      const def = loadDef(iconName);
      const markup = lineMod.lineMarkup(def, { s: strokeWidth, variant }).replace(/__K__/g, 'ref');
      const dom = createSvgDomFromMarkup(markup, { size: 96, variant: lineMod.lineVariant(variant) });
      const ctl = motionMod.attach(dom, def.fx);
      return { length: ctl.length, loops: ctl.loops, def };
    },

    renderStaticPng(iconName, { size = 96, color = '#5393FF', variant = 'outline', strokeWidth = 2, badgeColor = 'default' } = {}) {
      const def = loadDef(iconName);
      const markup = lineMod.lineMarkup(def, { s: strokeWidth, variant }).replace(/__K__/g, 'ref');
      const rawSvg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="${size}" height="${size}" fill="none">${markup}</svg>`;
      const resolvedSvg = resolveLineSvgColors(rawSvg, { color, badgeColor: resolveBadgeHex(def, badgeColor) });
      return { pngBuffer: renderSvgToPng(resolvedSvg, size), svg: resolvedSvg };
    },

    renderMotionPng(iconName, { size = 96, color = '#5393FF', variant = 'outline', strokeWidth = 2, badgeColor = 'default', timeMs = null } = {}) {
      const def = loadDef(iconName);
      const normVariant = lineMod.lineVariant(variant);
      const markup = lineMod.lineMarkup(def, { s: strokeWidth, variant: normVariant }).replace(/__K__/g, 'ref');
      const dom = createSvgDomFromMarkup(markup, { size, variant: normVariant });
      const ctl = motionMod.attach(dom, def.fx);
      if (timeMs == null) {
        ctl.rest();
      } else {
        ctl.at(timeMs);
      }
      const rawSvg = serializeSvgDomForResvg(dom);
      const resolvedSvg = resolveLineSvgColors(rawSvg, { color, badgeColor: resolveBadgeHex(def, badgeColor) });
      return { pngBuffer: renderSvgToPng(resolvedSvg, size), svg: resolvedSvg, length: ctl.length, loops: ctl.loops };
    },
  };
}

function invokeLineDesktopBatchRenderer(repoRoot, requestPath, packPath) {
  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const gradleCmd = isWin ? 'cmd.exe' : gradleScript;
  const gradleArgs = [
    ':renderLineParityBatch',
    `-Pkubai.parity.request=${requestPath}`,
    `-Pkubai.parity.outPack=${packPath}`,
    '--console=plain',
  ];
  const finalArgs = isWin ? ['/c', gradleScript, ...gradleArgs] : gradleArgs;
  execFileSync(gradleCmd, finalArgs, {
    cwd: repoRoot,
    stdio: 'inherit',
  });
}

function readBinaryPngPack(packPath) {
  const buf = fs.readFileSync(packPath);
  const map = new Map();
  let offset = 0;
  while (offset < buf.length) {
    const id = buf.readInt32BE(offset);
    offset += 4;
    const len = buf.readInt32BE(offset);
    offset += 4;
    const png = buf.subarray(offset, offset + len);
    offset += len;
    map.set(id, png);
  }
  return map;
}

export async function runLineParity(opts) {
  const upstreamRoot = path.join(opts.repoRoot, 'upstream', 'kubai-icons');
  const algoCheck = checkUpstreamAlgoHashes(upstreamRoot);
  if (!algoCheck.ok) {
    console.warn(`[parity] WARNING: Upstream algorithm file(s) changed: ${algoCheck.changed.join(', ')}`);
  }

  const manifestPath = path.join(opts.repoRoot, 'tools', 'converter', 'manifests', 'line.json');
  const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  const iconNames = opts.icons || manifest.names;

  fs.rmSync(opts.outDir, { recursive: true, force: true });
  fs.mkdirSync(opts.outDir, { recursive: true });
  const diffDir = path.join(opts.outDir, 'diff');
  const refFailDir = path.join(opts.outDir, 'ref-failures');
  const actFailDir = path.join(opts.outDir, 'actual-failures');

  const upstream = await createUpstreamLineRenderer(upstreamRoot);

  const STATIC_VARIANTS = ['outline', 'line-duo', 'fill', 'solid-tint'];
  const STATIC_STROKES = [1.5, 2, 2.5, 1.25];
  const FILL_OVERRIDE_ICONS = new Set(['door', 'home', 'school', 'mail', 'globe', 'globe-code', 'globe-stand', 'planet']);

  const scenes = [];
  let nextId = 1;

  function addScene(entry) {
    const id = nextId++;
    scenes.push({ id, ...entry });
  }

  console.log(`[parity:line] Building A10 + A11 parity scene plan for ${iconNames.length} line icons...`);

  const categoryCounts = {
    a10_static_matrix: 0,
    a10_extra_strokes_and_badges: 0,
    a11_motion_samples: 0,
    a11_non_loop_completion: 0,
    a11_loop_multicycle_and_stop: 0,
    a11_fill_draw_and_overrides: 0,
  };

  let loopIconCount = 0;
  let drawIconCount = 0;

  for (const iconName of iconNames) {
    const def = upstream.loadDef(iconName);
    const fxArr = def.fx == null ? [] : (Array.isArray(def.fx) ? def.fx : [def.fx]);
    const hasDraw = fxArr.some((x) => x.t === 'draw');
    if (hasDraw) drawIconCount++;

    // ----- A10: Static matrix (ALL icons x 4 variants x 3 built-in strokes + 1 custom stroke 1.25) -----
    for (const variant of STATIC_VARIANTS) {
      for (const sw of STATIC_STROKES) {
        addScene({
          category: 'a10_static_matrix',
          mode: 'static',
          icon: iconName,
          scene: `static-${variant}-sw${sw}`,
          variant,
          strokeWidth: sw,
          color: opts.color,
          badgeColor: 'default',
          timeMs: null,
          hoverOffMs: -1,
          refKind: 'static',
        });
        categoryCounts.a10_static_matrix++;
      }
    }

    // Extra custom stroke widths (midpoint tie-breaker 1.75 & thick 3.0) + badgeColor checks on badged icons
    if (def.tone || (def.w?.['2']?.o || []).some((l) => l.key === 'badge')) {
      for (const sw of [1.75, 3]) {
        addScene({
          category: 'a10_extra_strokes_and_badges',
          mode: 'static',
          icon: iconName,
          scene: `static-outline-sw${sw}`,
          variant: 'outline',
          strokeWidth: sw,
          color: opts.color,
          badgeColor: 'default',
          timeMs: null,
          hoverOffMs: -1,
          refKind: 'static',
        });
        categoryCounts.a10_extra_strokes_and_badges++;
      }
      for (const bc of ['semantic', '#E11D48']) {
        addScene({
          category: 'a10_extra_strokes_and_badges',
          mode: 'static',
          icon: iconName,
          scene: `static-fill-badge-${bc.replace('#', '')}`,
          variant: 'fill',
          strokeWidth: 2,
          color: opts.color,
          badgeColor: bc,
          timeMs: null,
          hoverOffMs: -1,
          refKind: 'static',
        });
        categoryCounts.a10_extra_strokes_and_badges++;
      }
    }

    // ----- A11: Motion verification for EVERY line icon -----
    const info = upstream.inspectMotion(iconName, { variant: 'outline', strokeWidth: 2 });
    const span = info.length;

    if (info.loops) {
      loopIconCount++;
      // Looping icon: verify continuous looping while hover=true across cycles 1, 2, 3,
      // then hover=false inside cycle 2 -> finishes cycle 2 -> stops at rest!
      const tC1 = Math.round(span * 0.35);
      const tC2 = Math.round(span * 1.35);
      const tC3 = Math.round(span * 2.55);
      const tOff = Math.round(span * 1.35);
      const tAfterOffMid = Math.round(span * 1.75);
      const tAfterOffDone = Math.round(span * 2.0) + 10;

      for (const [label, t] of [['loop-c1', tC1], ['loop-c2', tC2], ['loop-c3', tC3]]) {
        addScene({
          category: 'a11_loop_multicycle_and_stop',
          mode: 'ctl',
          icon: iconName,
          scene: `${label}-t${t}`,
          variant: 'outline',
          strokeWidth: 2,
          color: opts.color,
          badgeColor: 'default',
          timeMs: t,
          hoverOffMs: -1, // hover stays true
          refKind: 'motion',
          refTimeMs: t,
        });
        categoryCounts.a11_loop_multicycle_and_stop++;
      }
      // Mid-remainder of cycle 2 after hover turned false: still animating!
      addScene({
        category: 'a11_loop_multicycle_and_stop',
        mode: 'ctl',
        icon: iconName,
        scene: `loop-hoveroff-mid-t${tAfterOffMid}`,
        variant: 'outline',
        strokeWidth: 2,
        color: opts.color,
        badgeColor: 'default',
        timeMs: tAfterOffMid,
        hoverOffMs: tOff,
        refKind: 'motion',
        refTimeMs: tAfterOffMid,
      });
      categoryCounts.a11_loop_multicycle_and_stop++;

      // After end of cycle 2: stopped at rest!
      addScene({
        category: 'a11_loop_multicycle_and_stop',
        mode: 'ctl',
        icon: iconName,
        scene: `loop-hoveroff-rest-t${tAfterOffDone}`,
        variant: 'outline',
        strokeWidth: 2,
        color: opts.color,
        badgeColor: 'default',
        timeMs: tAfterOffDone,
        hoverOffMs: tOff,
        refKind: 'rest',
        refTimeMs: null,
      });
      categoryCounts.a11_loop_multicycle_and_stop++;
    } else {
      // Non-looping icon: sample 3 moments across animation + post-completion rest
      const t1 = Math.max(1, Math.round(span * 0.15));
      const t2 = Math.max(1, Math.round(span * 0.42));
      const t3 = Math.max(1, Math.round(span * 0.72));
      for (const [label, t] of [['m1', t1], ['m2', t2], ['m3', t3]]) {
        addScene({
          category: 'a11_motion_samples',
          mode: 'motion',
          icon: iconName,
          scene: `motion-${label}-t${t}`,
          variant: 'outline',
          strokeWidth: 2,
          color: opts.color,
          badgeColor: 'default',
          timeMs: t,
          hoverOffMs: -1,
          refKind: 'motion',
          refTimeMs: t,
        });
        categoryCounts.a11_motion_samples++;
      }
      // Controller check: hover turns false mid-play -> finishes cleanly -> returns to rest after span
      const tDone = Math.ceil(span) + 20;
      const tHoverOff = Math.round(span * 0.25);
      addScene({
        category: 'a11_non_loop_completion',
        mode: 'ctl',
        icon: iconName,
        scene: `motion-complete-rest-t${tDone}`,
        variant: 'outline',
        strokeWidth: 2,
        color: opts.color,
        badgeColor: 'default',
        timeMs: tDone,
        hoverOffMs: tHoverOff,
        refKind: 'rest',
        refTimeMs: null,
      });
      categoryCounts.a11_non_loop_completion++;
    }

    // Fill-variant motion checks for ALL draw icons (fade + scale rule) AND all fx.fill override icons
    if (hasDraw || FILL_OVERRIDE_ICONS.has(iconName)) {
      const fillInfo = upstream.inspectMotion(iconName, { variant: 'fill', strokeWidth: 2 });
      const tMid = Math.max(1, Math.round(fillInfo.length * 0.35));
      addScene({
        category: 'a11_fill_draw_and_overrides',
        mode: 'motion',
        icon: iconName,
        scene: `motion-fill-t${tMid}`,
        variant: 'fill',
        strokeWidth: 2,
        color: opts.color,
        badgeColor: 'default',
        timeMs: tMid,
        hoverOffMs: -1,
        refKind: 'motion',
        refTimeMs: tMid,
      });
      categoryCounts.a11_fill_draw_and_overrides++;
    }
  }

  console.log(`[parity:line] Total planned scenes: ${scenes.length} (loopIcons=${loopIconCount}, drawIcons=${drawIconCount})`);
  console.log(`[parity:line] Category breakdown: ${JSON.stringify(categoryCounts)}`);

  // Write batch request TSV for Kotlin LineParityRenderer
  const requestLines = scenes.map((s) => {
    const pascal = toPascalCase(s.icon);
    const ktClass = `io.github.cuberwu.kubai.icons.line.${pascal}Kt`;
    const getter = `get${pascal}`;
    return [
      String(s.id),
      s.mode,
      ktClass,
      getter,
      String(opts.size),
      s.color,
      s.variant,
      String(s.strokeWidth),
      s.badgeColor,
      s.timeMs == null ? '-1' : String(s.timeMs),
      String(s.hoverOffMs),
    ].join('\t');
  });

  const requestPath = path.join(opts.outDir, 'batch-request.tsv');
  const packPath = path.join(opts.outDir, 'actual-pack.bin');
  fs.writeFileSync(requestPath, requestLines.join('\n') + '\n', 'utf8');

  const t0 = Date.now();
  console.log(`[parity:line] Rendering ${scenes.length} Compose Desktop PNGs via :renderLineParityBatch...`);
  invokeLineDesktopBatchRenderer(opts.repoRoot, requestPath, packPath);
  const tKotlin = ((Date.now() - t0) / 1000).toFixed(1);
  console.log(`[parity:line] Compose Desktop batch finished in ${tKotlin}s. Reading binary pack...`);

  const actualById = readBinaryPngPack(packPath);
  if (actualById.size !== scenes.length) {
    throw new Error(`Expected ${scenes.length} actual PNGs in pack, got ${actualById.size}`);
  }

  console.log(`[parity:line] Rendering upstream reference PNGs and comparing ${scenes.length} pairs...`);
  const t1 = Date.now();
  const failures = [];
  let maxMismatchRatio = 0;
  let maxHardMismatchPixels = 0;
  let maxMeanAbsError = 0;
  let maxChannelDiff = 0;
  const worstHeap = [];

  for (let idx = 0; idx < scenes.length; idx++) {
    const s = scenes[idx];
    const actBuf = actualById.get(s.id);
    if (!actBuf) throw new Error(`Missing actual PNG for scene id ${s.id} (${s.icon} / ${s.scene})`);

    let refBuf;
    if (s.refKind === 'static') {
      refBuf = upstream.renderStaticPng(s.icon, {
        size: opts.size,
        color: s.color,
        variant: s.variant,
        strokeWidth: s.strokeWidth,
        badgeColor: s.badgeColor,
      }).pngBuffer;
    } else if (s.refKind === 'rest') {
      refBuf = upstream.renderMotionPng(s.icon, {
        size: opts.size,
        color: s.color,
        variant: s.variant,
        strokeWidth: s.strokeWidth,
        badgeColor: s.badgeColor,
        timeMs: null,
      }).pngBuffer;
    } else {
      refBuf = upstream.renderMotionPng(s.icon, {
        size: opts.size,
        color: s.color,
        variant: s.variant,
        strokeWidth: s.strokeWidth,
        badgeColor: s.badgeColor,
        timeMs: s.refTimeMs,
      }).pngBuffer;
    }

    const cmp = comparePngBuffers(refBuf, actBuf, PARITY_CONFIG);
    if (cmp.mismatchRatio > maxMismatchRatio) maxMismatchRatio = cmp.mismatchRatio;
    if (cmp.hardMismatchPixels > maxHardMismatchPixels) maxHardMismatchPixels = cmp.hardMismatchPixels;
    if (cmp.meanAbsError > maxMeanAbsError) maxMeanAbsError = cmp.meanAbsError;
    if (cmp.maxChannelDiff > maxChannelDiff) maxChannelDiff = cmp.maxChannelDiff;

    if (worstHeap.length < 20 || cmp.hardMismatchPixels > 0 || cmp.mismatchRatio > worstHeap[worstHeap.length - 1].mismatchRatio) {
      worstHeap.push({
        icon: s.icon,
        scene: s.scene,
        category: s.category,
        mismatchRatio: cmp.mismatchRatio,
        hardMismatchPixels: cmp.hardMismatchPixels,
        meanAbsError: cmp.meanAbsError,
        maxChannelDiff: cmp.maxChannelDiff,
        passed: cmp.passed,
      });
      worstHeap.sort((a, b) => b.hardMismatchPixels - a.hardMismatchPixels || b.mismatchRatio - a.mismatchRatio || b.meanAbsError - a.meanAbsError);
      if (worstHeap.length > 20) worstHeap.length = 20;
    }

    if (!cmp.passed) {
      const safeFile = `${s.icon}__${s.scene}.png`;
      let diffPath = null;
      if (cmp.diffPngBuffer) {
        diffPath = path.join(diffDir, safeFile);
        writeDiffPng(diffPath, cmp.diffPngBuffer);
      }
      fs.mkdirSync(refFailDir, { recursive: true });
      fs.mkdirSync(actFailDir, { recursive: true });
      fs.writeFileSync(path.join(refFailDir, safeFile), refBuf);
      fs.writeFileSync(path.join(actFailDir, safeFile), actBuf);

      failures.push({
        icon: s.icon,
        scene: s.scene,
        category: s.category,
        reason: cmp.reason,
        mismatchRatio: cmp.mismatchRatio,
        hardMismatchPixels: cmp.hardMismatchPixels,
        meanAbsError: cmp.meanAbsError,
        maxChannelDiff: cmp.maxChannelDiff,
        diffImage: diffPath ? path.relative(opts.repoRoot, diffPath).replace(/\\/g, '/') : null,
      });
    }

    if ((idx + 1) % 5000 === 0) {
      console.log(`[parity:line] Progress: ${idx + 1}/${scenes.length} compared (failures so far: ${failures.length})...`);
    }
  }

  const tCompare = ((Date.now() - t1) / 1000).toFixed(1);
  // Clean up large temporary binary pack after comparison to keep outDir tidy.
  fs.rmSync(packPath, { force: true });

  const report = {
    style: 'line',
    config: PARITY_CONFIG,
    upstreamAlgoCheck: { ok: algoCheck.ok, changed: algoCheck.changed },
    iconCount: iconNames.length,
    loopIconCount,
    drawIconCount,
    categories: categoryCounts,
    total: scenes.length,
    passed: scenes.length - failures.length,
    failed: failures.length,
    timingSeconds: { composeDesktopRender: Number(tKotlin), resvgAndCompare: Number(tCompare) },
    metrics: {
      maxMismatchRatio: +maxMismatchRatio.toFixed(6),
      maxHardMismatchPixels,
      maxMeanAbsError: +maxMeanAbsError.toFixed(4),
      maxChannelDiff: +maxChannelDiff.toFixed(2),
    },
    worst10: worstHeap.slice(0, 10),
    failures,
  };

  const reportPath = path.join(opts.outDir, 'report.json');
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', 'utf8');

  console.log(`[parity:line] Summary: ${report.passed}/${report.total} passed, ${report.failed} failed (compose=${tKotlin}s, compare=${tCompare}s)`);
  console.log(`[parity:line] Metrics: maxMismatchRatio=${report.metrics.maxMismatchRatio}, maxHardMismatchPixels=${report.metrics.maxHardMismatchPixels}, maxMeanAbsError=${report.metrics.maxMeanAbsError}, maxChannelDiff=${report.metrics.maxChannelDiff}`);
  console.log(`[parity:line] Report: ${reportPath}`);

  if (failures.length > 0) {
    console.error('[parity:line] FAILING SCENES (first 30):');
    for (const f of failures.slice(0, 30)) {
      console.error(`  - [${f.category}] ${f.icon} (${f.scene}): ${f.reason} -> diff: ${f.diffImage}`);
    }
    process.exit(1);
  }
}
