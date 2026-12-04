// Layered icon motion recorder & greedy adaptive sampler (R8, A13, A24).
// Reads ONLY MIT-licensed upstream modules (`packages/core/src/render.js`, `packages/core/src/motion.js`).
// Never re-implements upstream icon geometry or motion JS; executes upstream `renderInner`, `target`,
// `draw`, `EASE`, `interp`, and `PHASE` directly and strips all SVG filter definitions & attributes.

import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { asciiCompare } from './naming.mjs';
import { containsSvgFilter, stripSvgFilters } from './svg-sanitize.mjs';

/**
 * Maximum allowed shape & length error in icon canvas coordinates (viewBox width = 31).
 * 0.08 canvas units corresponds to <= 0.25 px on a 96 px wide icon
 * (24 dp @ 4x density or 32 dp @ 3x density: 0.08 * 96 / 31 = 0.2477 px).
 */
export const LAYERED_SHAPE_TOLERANCE = 0.08;

/**
 * Target sampling error in icon canvas units (<= LAYERED_SHAPE_TOLERANCE).
 * 0.04 canvas units = 0.124 px at 96 px, leaving a 0.125 px margin for reference rasterizer
 * 4-level anti-aliasing quantization so all 129 motion frames stay within strict 0.25 px pixel parity.
 */
export const LAYERED_RECORDING_SHAPE_TARGET = 0.04;

/** Maximum allowed opacity error (0..1 alpha scale). */
export const LAYERED_OPACITY_TOLERANCE = 0.02;

/**
 * Target opacity sampling error (<= LAYERED_OPACITY_TOLERANCE).
 * 0.01 (= 2.5/255) mirrors the 2x margin of LAYERED_RECORDING_SHAPE_TARGET so large
 * fading layers stay comfortably within strict overall image MAE <= 1.6.
 */
export const LAYERED_RECORDING_OPACITY_TARGET = 0.01;

/** Number of uniform time intervals across [0, 1] -> 129 uniform moments k = 0/128 .. 128/128. */
export const LAYERED_SAMPLE_STEPS = 128;

// Exact mapping from upstream template color tokens to named core LayeredColorRole enum names.
// No primary reference hex values are emitted into generated Kotlin data files (R5, A6).
const TEMPLATE_TOKEN_TO_ROLE = new Map([
  ['{t#5393FFe}', 'EDGE_PRIMARY'],
  ['{t#2F6FE0e}', 'DEEP'],
  ['{t#4389FFe}', 'DARK_EDGE'],
  ['{t#4389FFc}', 'DARK_FILL'],
  ['{t#6BA2FFc}', 'MID_FILL'],
  ['{t#7FAEFFc}', 'LO_BOT'],
  ['{t#81B0FFc}', 'LO_MID'],
  ['{t#89B5FFc}', 'UP_BAND'],
  ['{t#93BBFFc}', 'LO_TOP'],
  ['{t#97BEFFc}', 'BAND_END'],
  ['{t#ADCBFFc}', 'UP_BOT'],
  ['{t#B2CEFFc}', 'UP_MID'],
  ['{t#CCDFFFc}', 'UP_TOP'],
  ['{t#D3E2FCc}', 'LINE'],
  ['{p{t#2F6FE0e}}', 'PURE_DEEP'],
  ['{p{t#4389FFe}}', 'PURE_DARK'],
  ['{p{t#5393FFe}}', 'PURE_PRIMARY'],
  ['{p{t#6BA2FFc}}', 'PURE_MID'],
  ['{t#5393FFb#33363D}', 'BADGE'],
  ['{w}', 'WHITE_MARK'],
]);

const REF_R = 83;
const REF_G = 147;

// Classified varying SVG attributes (R8 Step 2). Any varying attribute outside this set throws.
const ATTR_CLASS = new Map([
  ['d', 'path'],
  ['transform', 'transform'],
  ['opacity', 'opacity'],
  ['fill-opacity', 'opacity'],
  ['stroke-opacity', 'opacity'],
  ['cx', 'position'],
  ['cy', 'position'],
  ['x', 'position'],
  ['y', 'position'],
  ['r', 'length'],
  ['rx', 'length'],
  ['ry', 'length'],
  ['width', 'length'],
  ['height', 'length'],
  ['stroke-width', 'length'],
  ['stroke-dashoffset', 'length'],
  ['stroke-dasharray', 'dasharray'],
]);

const RUNTIME_META_ATTRS = new Set(['data-n', 'data-over', 'data-under']);

function round4(n) {
  const r = Math.round(n * 10000) / 10000;
  return Object.is(r, -0) ? 0 : r;
}

// ---------- SVG 1.1 F.6.5-F.6.6 Arc -> Cubic Bezier Conversion ----------

function arcToCubics(x1, y1, rxIn, ryIn, phiDeg, largeArc, sweep, x2, y2) {
  // Emit a degenerate zero-length cubic for zero-sweep arcs (e.g. clock sector at sweep=0)
  // so the path skeleton stays consistent across sweep=0 and sweep>0 frames.
  if (x1 === x2 && y1 === y2) return [[x1, y1, x1, y1, x2, y2]];
  let rx = Math.abs(rxIn);
  let ry = Math.abs(ryIn);
  if (rx === 0 || ry === 0) {
    return [[x1, y1, x2, y2, x2, y2]];
  }

  const phi = (phiDeg * Math.PI) / 180;
  const cosPhi = Math.cos(phi);
  const sinPhi = Math.sin(phi);

  const dx2 = (x1 - x2) / 2;
  const dy2 = (y1 - y2) / 2;
  const x1p = cosPhi * dx2 + sinPhi * dy2;
  const y1p = -sinPhi * dx2 + cosPhi * dy2;

  const lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
  if (lambda > 1) {
    const scale = Math.sqrt(lambda);
    rx *= scale;
    ry *= scale;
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
  const cyp = sign * sq * (-(ry * x1p) / rx);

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

  // Allow slight headroom above 90 deg (~98.6 deg per cubic, radial error < 0.0005*r)
  // so 3-decimal rounded half-circle arcs (circ/ellipse) stay consistently at 2 cubics
  // instead of jittering between 2 and 3 cubics across animation frames.
  const segments = Math.max(1, Math.ceil(Math.abs(dTheta) / (Math.PI / 2 + 0.15)));
  const delta = dTheta / segments;
  const alpha = (4 / 3) * Math.tan(delta / 4);

  const cubics = [];
  for (let i = 0; i < segments; i++) {
    const t1 = theta1 + i * delta;
    const t2 = t1 + delta;
    const cos1 = Math.cos(t1);
    const sin1 = Math.sin(t1);
    const cos2 = Math.cos(t2);
    const sin2 = Math.sin(t2);

    const cp1u = cos1 - alpha * sin1;
    const cp1v = sin1 + alpha * cos1;
    const cp2u = cos2 + alpha * sin2;
    const cp2v = sin2 - alpha * cos2;

    const cp1x = cx + cosPhi * (rx * cp1u) - sinPhi * (ry * cp1v);
    const cp1y = cy + sinPhi * (rx * cp1u) + cosPhi * (ry * cp1v);
    const cp2x = cx + cosPhi * (rx * cp2u) - sinPhi * (ry * cp2v);
    const cp2y = cy + sinPhi * (rx * cp2u) + cosPhi * (ry * cp2v);
    const ex = i === segments - 1 ? x2 : cx + cosPhi * (rx * cos2) - sinPhi * (ry * sin2);
    const ey = i === segments - 1 ? y2 : cy + sinPhi * (rx * cos2) + cosPhi * (ry * sin2);
    cubics.push([cp1x, cp1y, cp2x, cp2y, ex, ey]);
  }
  return cubics;
}

/**
 * Normalizes any SVG path `d` string into absolute `{M, L, Q, C, Z}` commands
 * with all arcs converted into cubic Beziers (`C`) per R8 Step 2.
 * Returns `{ skeleton: string, numbers: number[] }`.
 */
export function normalizeSvgPath(d) {
  if (!d || !d.trim()) {
    return { skeleton: '', numbers: [] };
  }

  const len = d.length;
  let idx = 0;

  const skipSep = () => {
    while (idx < len) {
      const c = d[idx];
      if (c === ' ' || c === '\t' || c === '\n' || c === '\r' || c === ',') idx++;
      else break;
    }
  };
  const isCmd = (c) => 'MmLlHhVvCcSsQqTtAaZz'.includes(c);
  const hasNum = () => {
    skipSep();
    if (idx >= len) return false;
    const c = d[idx];
    return (c >= '0' && c <= '9') || c === '+' || c === '-' || c === '.';
  };
  const readNum = () => {
    skipSep();
    const start = idx;
    if (idx < len && (d[idx] === '+' || d[idx] === '-')) idx++;
    while (idx < len && d[idx] >= '0' && d[idx] <= '9') idx++;
    if (idx < len && d[idx] === '.') {
      idx++;
      while (idx < len && d[idx] >= '0' && d[idx] <= '9') idx++;
    }
    if (idx < len && (d[idx] === 'e' || d[idx] === 'E')) {
      const ep = idx;
      idx++;
      if (idx < len && (d[idx] === '+' || d[idx] === '-')) idx++;
      const ds = idx;
      while (idx < len && d[idx] >= '0' && d[idx] <= '9') idx++;
      if (idx === ds) idx = ep;
    }
    if (idx === start) {
      throw new Error(`Expected number at index ${idx} in SVG path '${d}'`);
    }
    const v = Number(d.slice(start, idx));
    if (!Number.isFinite(v)) {
      throw new Error(`Non-finite number in SVG path '${d}'`);
    }
    return v;
  };
  const readFlag = () => {
    skipSep();
    const c = d[idx++];
    if (c === '0') return false;
    if (c === '1') return true;
    throw new Error(`Invalid arc flag '${c}' at index ${idx - 1} in SVG path '${d}'`);
  };

  let curX = 0;
  let curY = 0;
  let startX = 0;
  let startY = 0;
  let lastCtrlX = 0;
  let lastCtrlY = 0;
  let prevCmd = '';
  let cmd = '';

  const cmds = [];
  const nums = [];

  while (true) {
    skipSep();
    if (idx >= len) break;
    if (isCmd(d[idx])) {
      cmd = d[idx++];
    } else if (!cmd) {
      throw new Error(`Expected SVG path command at index ${idx} in '${d}'`);
    }

    switch (cmd) {
      case 'M':
      case 'm': {
        const rel = cmd === 'm';
        let first = true;
        while (first || hasNum()) {
          const x = readNum();
          const y = readNum();
          const nx = rel ? curX + x : x;
          const ny = rel ? curY + y : y;
          if (first) {
            cmds.push('M');
            nums.push(round4(nx), round4(ny));
            startX = nx;
            startY = ny;
            first = false;
            prevCmd = cmd;
            cmd = rel ? 'l' : 'L';
          } else {
            cmds.push('L');
            nums.push(round4(nx), round4(ny));
            prevCmd = rel ? 'l' : 'L';
          }
          curX = nx;
          curY = ny;
          lastCtrlX = curX;
          lastCtrlY = curY;
        }
        break;
      }
      case 'L':
      case 'l': {
        const rel = cmd === 'l';
        do {
          const x = readNum();
          const y = readNum();
          const nx = rel ? curX + x : x;
          const ny = rel ? curY + y : y;
          cmds.push('L');
          nums.push(round4(nx), round4(ny));
          curX = nx;
          curY = ny;
          lastCtrlX = curX;
          lastCtrlY = curY;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'H':
      case 'h': {
        const rel = cmd === 'h';
        do {
          const x = readNum();
          const nx = rel ? curX + x : x;
          cmds.push('L');
          nums.push(round4(nx), round4(curY));
          curX = nx;
          lastCtrlX = curX;
          lastCtrlY = curY;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'V':
      case 'v': {
        const rel = cmd === 'v';
        do {
          const y = readNum();
          const ny = rel ? curY + y : y;
          cmds.push('L');
          nums.push(round4(curX), round4(ny));
          curY = ny;
          lastCtrlX = curX;
          lastCtrlY = curY;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'C':
      case 'c': {
        const rel = cmd === 'c';
        do {
          const x1 = readNum();
          const y1 = readNum();
          const x2 = readNum();
          const y2 = readNum();
          const x = readNum();
          const y = readNum();
          const ax1 = rel ? curX + x1 : x1;
          const ay1 = rel ? curY + y1 : y1;
          const ax2 = rel ? curX + x2 : x2;
          const ay2 = rel ? curY + y2 : y2;
          const ax = rel ? curX + x : x;
          const ay = rel ? curY + y : y;
          cmds.push('C');
          nums.push(round4(ax1), round4(ay1), round4(ax2), round4(ay2), round4(ax), round4(ay));
          lastCtrlX = ax2;
          lastCtrlY = ay2;
          curX = ax;
          curY = ay;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'S':
      case 's': {
        const rel = cmd === 's';
        do {
          const x2 = readNum();
          const y2 = readNum();
          const x = readNum();
          const y = readNum();
          const reflect = prevCmd === 'C' || prevCmd === 'c' || prevCmd === 'S' || prevCmd === 's';
          const ax1 = reflect ? 2 * curX - lastCtrlX : curX;
          const ay1 = reflect ? 2 * curY - lastCtrlY : curY;
          const ax2 = rel ? curX + x2 : x2;
          const ay2 = rel ? curY + y2 : y2;
          const ax = rel ? curX + x : x;
          const ay = rel ? curY + y : y;
          cmds.push('C');
          nums.push(round4(ax1), round4(ay1), round4(ax2), round4(ay2), round4(ax), round4(ay));
          lastCtrlX = ax2;
          lastCtrlY = ay2;
          curX = ax;
          curY = ay;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'Q':
      case 'q': {
        const rel = cmd === 'q';
        do {
          const x1 = readNum();
          const y1 = readNum();
          const x = readNum();
          const y = readNum();
          const ax1 = rel ? curX + x1 : x1;
          const ay1 = rel ? curY + y1 : y1;
          const ax = rel ? curX + x : x;
          const ay = rel ? curY + y : y;
          cmds.push('Q');
          nums.push(round4(ax1), round4(ay1), round4(ax), round4(ay));
          lastCtrlX = ax1;
          lastCtrlY = ay1;
          curX = ax;
          curY = ay;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'T':
      case 't': {
        const rel = cmd === 't';
        do {
          const x = readNum();
          const y = readNum();
          const reflect = prevCmd === 'Q' || prevCmd === 'q' || prevCmd === 'T' || prevCmd === 't';
          const ax1 = reflect ? 2 * curX - lastCtrlX : curX;
          const ay1 = reflect ? 2 * curY - lastCtrlY : curY;
          const ax = rel ? curX + x : x;
          const ay = rel ? curY + y : y;
          cmds.push('Q');
          nums.push(round4(ax1), round4(ay1), round4(ax), round4(ay));
          lastCtrlX = ax1;
          lastCtrlY = ay1;
          curX = ax;
          curY = ay;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'A':
      case 'a': {
        const rel = cmd === 'a';
        do {
          const rx = readNum();
          const ry = readNum();
          const rot = readNum();
          const largeArc = readFlag();
          const sweep = readFlag();
          const x = readNum();
          const y = readNum();
          const ax = rel ? curX + x : x;
          const ay = rel ? curY + y : y;
          const cubics = arcToCubics(curX, curY, rx, ry, rot, largeArc, sweep, ax, ay);
          for (const [c1x, c1y, c2x, c2y, ex, ey] of cubics) {
            cmds.push('C');
            nums.push(round4(c1x), round4(c1y), round4(c2x), round4(c2y), round4(ex), round4(ey));
          }
          curX = ax;
          curY = ay;
          lastCtrlX = curX;
          lastCtrlY = curY;
          prevCmd = cmd;
        } while (hasNum());
        break;
      }
      case 'Z':
      case 'z': {
        cmds.push('Z');
        curX = startX;
        curY = startY;
        lastCtrlX = curX;
        lastCtrlY = curY;
        prevCmd = cmd;
        break;
      }
    }
  }

  return { skeleton: cmds.join(''), numbers: nums };
}

/** Computes approximate arc length of a normalized `{M, L, Q, C, Z}` path for `pathLength` dash scaling. */
function normalizedPathLength(skeleton, nums) {
  let ni = 0;
  let cx = 0;
  let cy = 0;
  let sx = 0;
  let sy = 0;
  let total = 0;
  for (let i = 0; i < skeleton.length; i++) {
    const ch = skeleton[i];
    if (ch === 'M') {
      cx = nums[ni++];
      cy = nums[ni++];
      sx = cx;
      sy = cy;
    } else if (ch === 'L') {
      const nx = nums[ni++];
      const ny = nums[ni++];
      total += Math.hypot(nx - cx, ny - cy);
      cx = nx;
      cy = ny;
    } else if (ch === 'Q') {
      const x1 = nums[ni++];
      const y1 = nums[ni++];
      const x2 = nums[ni++];
      const y2 = nums[ni++];
      let px = cx;
      let py = cy;
      for (let s = 1; s <= 8; s++) {
        const t = s / 8;
        const mt = 1 - t;
        const x = mt * mt * cx + 2 * mt * t * x1 + t * t * x2;
        const y = mt * mt * cy + 2 * mt * t * y1 + t * t * y2;
        total += Math.hypot(x - px, y - py);
        px = x;
        py = y;
      }
      cx = x2;
      cy = y2;
    } else if (ch === 'C') {
      const x1 = nums[ni++];
      const y1 = nums[ni++];
      const x2 = nums[ni++];
      const y2 = nums[ni++];
      const x3 = nums[ni++];
      const y3 = nums[ni++];
      let px = cx;
      let py = cy;
      for (let s = 1; s <= 8; s++) {
        const t = s / 8;
        const mt = 1 - t;
        const x = mt * mt * mt * cx + 3 * mt * mt * t * x1 + 3 * mt * t * t * x2 + t * t * t * x3;
        const y = mt * mt * mt * cy + 3 * mt * mt * t * y1 + 3 * mt * t * t * y2 + t * t * t * y3;
        total += Math.hypot(x - px, y - py);
        px = x;
        py = y;
      }
      cx = x3;
      cy = y3;
    } else if (ch === 'Z') {
      total += Math.hypot(sx - cx, sy - cy);
      cx = sx;
      cy = sy;
    }
  }
  return total;
}

// ---------- SVG Transform Normalization & 2D Affine Math ----------

const TRANSFORM_OP_RE = /(\w+)\s*\(([^)]*)\)/g;
const NUM_RE = /[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?/g;

/**
 * Normalizes an SVG `transform` attribute into `{ skeleton: string, numbers: number[] }`.
 * Op codes:
 *   T: translate(tx, ty)         -> 2 nums
 *   S: scale(sx, sy)             -> 2 nums
 *   R: rotate(deg, cx, cy)       -> 3 nums
 *   X: skewX(deg)                -> 1 num
 *   Y: skewY(deg)                -> 1 num
 *   M: matrix(a, b, c, d, e, f)  -> 6 nums
 */
export function normalizeTransform(str) {
  if (!str || !str.trim()) {
    return { skeleton: '', numbers: [] };
  }
  const ops = [];
  const nums = [];
  let matchedAny = false;
  for (const m of str.matchAll(TRANSFORM_OP_RE)) {
    matchedAny = true;
    const name = m[1];
    const args = (m[2].match(NUM_RE) || []).map(Number);
    for (const a of args) {
      if (!Number.isFinite(a)) throw new Error(`Non-finite transform arg in '${str}'`);
    }
    if (name === 'translate') {
      ops.push('T');
      nums.push(round4(args[0] ?? 0), round4(args[1] ?? 0));
    } else if (name === 'scale') {
      ops.push('S');
      const sx = args[0] ?? 1;
      const sy = args.length >= 2 ? args[1] : sx;
      nums.push(round4(sx), round4(sy));
    } else if (name === 'rotate') {
      ops.push('R');
      nums.push(round4(args[0] ?? 0), round4(args[1] ?? 0), round4(args[2] ?? 0));
    } else if (name === 'skewX') {
      ops.push('X');
      nums.push(round4(args[0] ?? 0));
    } else if (name === 'skewY') {
      ops.push('Y');
      nums.push(round4(args[0] ?? 0));
    } else if (name === 'matrix') {
      if (args.length < 6) throw new Error(`Expected 6 args for matrix() in '${str}'`);
      ops.push('M');
      nums.push(round4(args[0]), round4(args[1]), round4(args[2]), round4(args[3]), round4(args[4]), round4(args[5]));
    } else {
      throw new Error(`Unsupported SVG transform function '${name}' in '${str}'`);
    }
  }
  if (!matchedAny) {
    throw new Error(`Malformed SVG transform attribute: '${str}'`);
  }
  return { skeleton: ops.join(''), numbers: nums };
}

const IDENTITY_MATRIX = [1, 0, 0, 1, 0, 0];

function mulMatrix(m, n) {
  return [
    m[0] * n[0] + m[2] * n[1],
    m[1] * n[0] + m[3] * n[1],
    m[0] * n[2] + m[2] * n[3],
    m[1] * n[2] + m[3] * n[3],
    m[0] * n[4] + m[2] * n[5] + m[4],
    m[1] * n[4] + m[3] * n[5] + m[5],
  ];
}

function evalTransformMatrix(skeleton, nums) {
  if (!skeleton) return IDENTITY_MATRIX;
  let m = IDENTITY_MATRIX;
  let ni = 0;
  for (let i = 0; i < skeleton.length; i++) {
    const op = skeleton[i];
    if (op === 'T') {
      const tx = nums[ni++];
      const ty = nums[ni++];
      m = mulMatrix(m, [1, 0, 0, 1, tx, ty]);
    } else if (op === 'S') {
      const sx = nums[ni++];
      const sy = nums[ni++];
      m = mulMatrix(m, [sx, 0, 0, sy, 0, 0]);
    } else if (op === 'R') {
      const deg = nums[ni++];
      const cx = nums[ni++];
      const cy = nums[ni++];
      const rad = (deg * Math.PI) / 180;
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      m = mulMatrix(m, [c, s, -s, c, cx - c * cx + s * cy, cy - s * cx - c * cy]);
    } else if (op === 'X') {
      const deg = nums[ni++];
      m = mulMatrix(m, [1, 0, Math.tan((deg * Math.PI) / 180), 1, 0, 0]);
    } else if (op === 'Y') {
      const deg = nums[ni++];
      m = mulMatrix(m, [1, Math.tan((deg * Math.PI) / 180), 0, 1, 0, 0]);
    } else if (op === 'M') {
      m = mulMatrix(m, [nums[ni++], nums[ni++], nums[ni++], nums[ni++], nums[ni++], nums[ni++]]);
    } else {
      throw new Error(`Unknown normalized transform op '${op}'`);
    }
  }
  return m;
}

function matrixMaxScale(m) {
  const sx = Math.hypot(m[0], m[1]);
  const sy = Math.hypot(m[2], m[3]);
  return Math.max(sx, sy);
}

// ---------- Attribute Decomposition (R8 Step 2) ----------

function decomposeAttribute(attrName, rawValue) {
  const cls = ATTR_CLASS.get(attrName);
  if (!cls) {
    throw new Error(`Unclassified varying SVG attribute '${attrName}' (value=${JSON.stringify(rawValue)})`);
  }
  if (cls === 'path') {
    return normalizeSvgPath(rawValue ?? '');
  }
  if (cls === 'transform') {
    return normalizeTransform(rawValue ?? '');
  }
  if (cls === 'dasharray') {
    const trimmed = (rawValue ?? '').trim();
    if (!trimmed || trimmed === 'none') {
      return { skeleton: '', numbers: [] };
    }
    const parts = trimmed.split(/[\s,]+/).map(Number);
    for (const v of parts) {
      if (!Number.isFinite(v)) {
        throw new Error(`Invalid stroke-dasharray value '${rawValue}'`);
      }
    }
    return { skeleton: String(parts.length), numbers: parts.map(round4) };
  }
  // Scalar numeric attribute
  let num;
  if (rawValue === undefined || rawValue === null || rawValue === '') {
    num = cls === 'opacity' ? 1 : 0;
  } else {
    num = Number(rawValue);
    if (!Number.isFinite(num)) {
      throw new Error(`Non-numeric value for '${attrName}': ${JSON.stringify(rawValue)}`);
    }
  }
  return { skeleton: '', numbers: [round4(num)] };
}

// ---------- Color Role Parsing ----------

function parseColorToken(raw, gradientIndexById) {
  if (raw === undefined || raw === null || raw === '' || raw === 'none') {
    return { kind: 'none' };
  }
  const v = raw.trim();
  if (v === '#000' || v === '#000000') return { kind: 'black' };
  if (v === '#fff' || v === '#FFF' || v === '#ffffff' || v === '#FFFFFF') return { kind: 'pureWhite' };
  const role = TEMPLATE_TOKEN_TO_ROLE.get(v);
  if (role) return { kind: 'role', role };

  const urlMatch = /^url\(#([^)]+)\)$/.exec(v);
  if (urlMatch) {
    const id = urlMatch[1];
    const idx = gradientIndexById.get(id);
    if (idx === undefined) {
      throw new Error(`Reference to unknown linearGradient id '${id}'`);
    }
    return { kind: 'gradient', index: idx };
  }

  // General fallback for any future upstream template tint token (no raw primary hex stored; pure lightness ratios).
  const pureMatch = /^\{p\{t#([0-9A-Fa-f]{6})(?:b#[0-9A-Fa-f]{6}|([ce]))\}\}$/.exec(v);
  if (pureMatch) {
    const hexStr = pureMatch[1];
    const r = parseInt(hexStr.slice(0, 2), 16);
    const g = parseInt(hexStr.slice(2, 4), 16);
    const isBadge = !pureMatch[2];
    const edge = pureMatch[2] === 'e';
    return {
      kind: 'customTint',
      amtR: round4((r - REF_R) / (255 - REF_R)),
      amtG: round4((g - REF_G) / (255 - REF_G)),
      edge,
      pureTop: true,
      badge: isBadge,
    };
  }
  const tintMatch = /^\{t#([0-9A-Fa-f]{6})(?:b#[0-9A-Fa-f]{6}|([ce]))\}$/.exec(v);
  if (tintMatch) {
    const hexStr = tintMatch[1];
    const r = parseInt(hexStr.slice(0, 2), 16);
    const g = parseInt(hexStr.slice(2, 4), 16);
    const isBadge = !tintMatch[2];
    const edge = tintMatch[2] === 'e';
    return {
      kind: 'customTint',
      amtR: round4((r - REF_R) / (255 - REF_R)),
      amtG: round4((g - REF_G) / (255 - REF_G)),
      edge,
      pureTop: false,
      badge: isBadge,
    };
  }

  throw new Error(`Unrecognized layered SVG color value: ${JSON.stringify(raw)}`);
}

// ---------- Runtime Tree Construction & Frame Sampling (R8 Step 1) ----------

function buildRuntimeBinding(renderMod, ic) {
  // Always invoke renderInner with clean PHASE so innerOutlines() & closeSeams() match upstream runtime.js.
  const rawInner = renderMod.renderInner(ic, { k: 'k', paint: 'template', names: true });
  const sanitized = stripSvgFilters(rawInner);
  if (containsSvgFilter(sanitized)) {
    throw new Error(`Filter markup survived stripSvgFilters for icon '${ic.name}'`);
  }
  const tree = renderMod.parse(sanitized);

  const flatNodes = [];
  const E = {};
  const masksById = new Map();
  const overMap = new Map();

  function walk(node, parentIdx, inDefs) {
    if (typeof node === 'string') return;
    let myIdx = parentIdx;
    if (node.tag !== '#root') {
      myIdx = flatNodes.length;
      flatNodes.push({ node, parentIdx, inDefs });
      const dn = node.getAttribute('data-n');
      if (dn) E[dn] = node;
      if (node.tag === 'mask' && node.getAttribute('id')) {
        masksById.set(node.getAttribute('id'), node);
      }
      const ov = node.getAttribute('data-over');
      if (ov !== null) overMap.set(ov, node);
    }
    const nextInDefs = inDefs || node.tag === 'defs';
    for (const c of node.children) {
      walk(c, myIdx, nextInDefs);
    }
  }
  walk(tree, -1, false);

  // Exact upstream packages/core/src/runtime.js clips & unders synchronization bindings.
  const clips = [];
  const unders = [];
  for (const { node } of flatNodes) {
    const maskAttr = node.getAttribute('mask');
    if (maskAttr) {
      const m = /url\(#([^)]+)\)/.exec(maskAttr);
      const maskNode = m && masksById.get(m[1]);
      const shape = maskNode && maskNode.children.find((c) => typeof c !== 'string' && c.tag === 'path');
      if (shape && shape.getAttribute('d') === node.getAttribute('d')) {
        clips.push([node, shape]);
      }
    }
    const un = node.getAttribute('data-under');
    if (un !== null && overMap.has(un)) {
      unders.push([overMap.get(un), node]);
    }
  }

  const topologySignature = flatNodes.map((f) => `${f.parentIdx}:${f.node.tag}`).join('|');
  return { tree, flatNodes, E, clips, unders, topologySignature };
}

function applyRuntimePaint(rt, ic, motionMod, poseObj, phase) {
  globalThis[motionMod.PHASE] = phase;
  try {
    ic.draw(poseObj, rt.E, {});
  } finally {
    globalThis[motionMod.PHASE] = undefined;
  }
  for (const [el, shape] of rt.clips) {
    const d = el.getAttribute('d');
    if (d && shape.getAttribute('d') !== d) {
      shape.setAttribute('d', d);
    }
  }
  for (const [fill, under] of rt.unders) {
    for (const attr of ['d', 'transform']) {
      const v = fill.getAttribute(attr);
      if (v === under.getAttribute(attr)) continue;
      if (v === null) under.removeAttribute(attr);
      else under.setAttribute(attr, v);
    }
  }
}

function verifyTopology(rt, iconName, trackLabel, step) {
  let count = 0;
  function check(node, parentIdx) {
    if (typeof node === 'string') return;
    let myIdx = parentIdx;
    if (node.tag !== '#root') {
      if (count >= rt.flatNodes.length) {
        throw new Error(`Topology growth in '${iconName}' track ${trackLabel} step ${step}`);
      }
      const expected = rt.flatNodes[count];
      if (expected.node !== node || expected.parentIdx !== parentIdx || expected.node.tag !== node.tag) {
        throw new Error(`Topology mismatch at node ${count} in '${iconName}' track ${trackLabel} step ${step}`);
      }
      myIdx = count;
      count++;
    }
    for (const c of node.children) check(c, myIdx);
  }
  check(rt.tree, -1);
  if (count !== rt.flatNodes.length) {
    throw new Error(`Topology shrink in '${iconName}' track ${trackLabel} step ${step}`);
  }
}

// ---------- Canvas-Space Error Evaluation (R8 Step 3) ----------

function createErrorEvaluator(flatNodes, baseAttrs, channels) {
  const n = flatNodes.length;
  // Map (nodeIdx -> Map<attrName, channelIdx>)
  const chanByNode = Array.from({ length: n }, () => new Map());
  for (let c = 0; c < channels.length; c++) {
    chanByNode[channels[c].nodeIdx].set(channels[c].attrName, c);
  }

  // Pre-parse static geometry & static transforms for every node so error evaluation is fast and exact.
  const staticNodeInfo = flatNodes.map(({ node }, idx) => {
    const attrs = baseAttrs[idx];
    const tag = node.tag;
    const isTransformAnimated = chanByNode[idx].has('transform');
    const staticTransform = isTransformAnimated ? null : evalTransformMatrix(...Object.values(normalizeTransform(attrs.get('transform') ?? '')));

    let staticPath = null;
    let pathLengthAttr = null;
    if (tag === 'path') {
      if (!chanByNode[idx].has('d')) {
        staticPath = normalizeSvgPath(attrs.get('d') ?? '');
      }
      if (attrs.has('pathLength')) {
        const pl = Number(attrs.get('pathLength'));
        if (Number.isFinite(pl) && pl > 0) pathLengthAttr = pl;
      }
    }

    const staticScalar = (name, defVal = 0) => {
      if (chanByNode[idx].has(name)) return null;
      const v = attrs.get(name);
      return v !== undefined ? Number(v) : defVal;
    };

    return {
      tag,
      parentIdx: flatNodes[idx].parentIdx,
      isTransformAnimated,
      staticTransform,
      staticPath,
      pathLengthAttr,
      staticCx: tag === 'circle' || tag === 'ellipse' ? staticScalar('cx', 0) : null,
      staticCy: tag === 'circle' || tag === 'ellipse' ? staticScalar('cy', 0) : null,
      staticR: tag === 'circle' ? staticScalar('r', 0) : null,
      staticRx: tag === 'ellipse' || tag === 'rect' ? staticScalar('rx', 0) : null,
      staticRy: tag === 'ellipse' || tag === 'rect' ? staticScalar('ry', 0) : null,
      staticX: tag === 'rect' || tag === 'text' ? staticScalar('x', 0) : null,
      staticY: tag === 'rect' || tag === 'text' ? staticScalar('y', 0) : null,
      staticW: tag === 'rect' ? staticScalar('width', 0) : null,
      staticH: tag === 'rect' ? staticScalar('height', 0) : null,
      staticFontSize: tag === 'text' ? staticScalar('font-size', 8.4) : null,
      staticStrokeWidth: tag === 'path' ? staticScalar('stroke-width', 1) : null,
      hasStroke: tag === 'path' && attrs.has('stroke') && attrs.get('stroke') !== 'none',
      isMiterJoin: tag === 'path' && (!attrs.has('stroke-linejoin') || attrs.get('stroke-linejoin') === 'miter'),
      staticDashArray: tag === 'path' && !chanByNode[idx].has('stroke-dasharray') && attrs.has('stroke-dasharray')
        ? decomposeAttribute('stroke-dasharray', attrs.get('stroke-dasharray')).numbers
        : null,
      staticDashOffset: tag === 'path' ? staticScalar('stroke-dashoffset', 0) : null,
      staticPathLen: staticPath ? normalizedPathLength(staticPath.skeleton, staticPath.numbers) : null,
    };
  });

  // Determine which nodes need transform propagation (any node that is animated or has an animated ancestor).
  const hasAnimMatrix = new Uint8Array(n);
  for (let i = 0; i < n; i++) {
    const p = staticNodeInfo[i].parentIdx;
    if (chanByNode[i].has('transform') || (p >= 0 && hasAnimMatrix[p])) {
      hasAnimMatrix[i] = 1;
    }
  }

  // Reusable per-node matrices for true & interpolated frames.
  const matTrue = new Array(n);
  const matInterp = new Array(n);

  function comparePoint(mT, tx, ty, mI, ix, iy) {
    const x1 = mT[0] * tx + mT[2] * ty + mT[4];
    const y1 = mT[1] * tx + mT[3] * ty + mT[5];
    const x2 = mI[0] * ix + mI[2] * iy + mI[4];
    const y2 = mI[1] * ix + mI[3] * iy + mI[5];
    return Math.hypot(x1 - x2, y1 - y2);
  }

  /**
   * Detects SVG stroke step-discontinuities on animated `<path>` geometry:
   * 1. A segment flipping tangent direction by >90 deg (flips round/square cap orientation).
   * 2. A miter-join corner crossing SVG's default `stroke-miterlimit = 4.0` cliff (bevel <-> spike).
   */
  function hasStrokeDiscontinuity(skeleton, nt, ni, isMiterJoin) {
    const extractSubpaths = (nums) => {
      const subpaths = [];
      let segs = null;
      let closed = false;
      let cx = 0, cy = 0, sx = 0, sy = 0;
      let k = 0;
      const pushSeg = (stx, sty, etx, ety) => {
        if (segs) segs.push([stx, sty, etx, ety]);
      };
      for (let i = 0; i < skeleton.length; i++) {
        const cmd = skeleton[i];
        if (cmd === 'M') {
          if (segs && segs.length > 0) subpaths.push({ segs, closed });
          cx = sx = nums[k++];
          cy = sy = nums[k++];
          segs = [];
          closed = false;
        } else if (cmd === 'L') {
          const x = nums[k++], y = nums[k++];
          pushSeg(x - cx, y - cy, x - cx, y - cy);
          cx = x; cy = y;
        } else if (cmd === 'Q') {
          const x1 = nums[k++], y1 = nums[k++], x = nums[k++], y = nums[k++];
          const stx = (Math.abs(x1 - cx) > 1e-6 || Math.abs(y1 - cy) > 1e-6) ? (x1 - cx) : (x - cx);
          const sty = (Math.abs(x1 - cx) > 1e-6 || Math.abs(y1 - cy) > 1e-6) ? (y1 - cy) : (y - cy);
          const etx = (Math.abs(x - x1) > 1e-6 || Math.abs(y - y1) > 1e-6) ? (x - x1) : (x - cx);
          const ety = (Math.abs(x - x1) > 1e-6 || Math.abs(y - y1) > 1e-6) ? (y - y1) : (y - cy);
          pushSeg(stx, sty, etx, ety);
          cx = x; cy = y;
        } else if (cmd === 'C') {
          const x1 = nums[k++], y1 = nums[k++], x2 = nums[k++], y2 = nums[k++], x = nums[k++], y = nums[k++];
          let stx = x1 - cx, sty = y1 - cy;
          if (Math.hypot(stx, sty) <= 1e-6) { stx = x2 - cx; sty = y2 - cy; }
          if (Math.hypot(stx, sty) <= 1e-6) { stx = x - cx; sty = y - cy; }
          let etx = x - x2, ety = y - y2;
          if (Math.hypot(etx, ety) <= 1e-6) { etx = x - x1; ety = y - y1; }
          if (Math.hypot(etx, ety) <= 1e-6) { etx = x - cx; ety = y - cy; }
          pushSeg(stx, sty, etx, ety);
          cx = x; cy = y;
        } else if (cmd === 'Z') {
          if (Math.hypot(sx - cx, sy - cy) > 1e-6) {
            pushSeg(sx - cx, sy - cy, sx - cx, sy - cy);
          }
          closed = true;
          cx = sx; cy = sy;
        }
      }
      if (segs && segs.length > 0) subpaths.push({ segs, closed });
      return subpaths;
    };

    const spT = extractSubpaths(nt);
    const spI = extractSubpaths(ni);
    if (spT.length !== spI.length) return true;

    const miterExceeds4 = (etx, ety, stx, sty) => {
      const l1 = Math.hypot(etx, ety);
      const l2 = Math.hypot(stx, sty);
      if (l1 <= 1e-6 || l2 <= 1e-6) return false;
      const cosA = ((-etx) * stx + (-ety) * sty) / (l1 * l2);
      const sinHalf = Math.sqrt(Math.max(0, (1 - Math.max(-1, Math.min(1, cosA))) * 0.5));
      return sinHalf < 0.25; // 1 / sin(halfAngle) > 4.0
    };

    for (let s = 0; s < spT.length; s++) {
      const a = spT[s].segs;
      const b = spI[s].segs;
      if (a.length !== b.length) return true;
      for (let i = 0; i < a.length; i++) {
        // Segment tangent reversal (flips stroke cap side)
        const lt = Math.hypot(a[i][2], a[i][3]);
        const li = Math.hypot(b[i][2], b[i][3]);
        if (lt > 1e-6 && li > 1e-6 && (a[i][2] * b[i][2] + a[i][3] * b[i][3]) < 0) {
          return true;
        }
        // Miter-limit = 4.0 cliff
        if (isMiterJoin) {
          const next = i + 1 < a.length ? i + 1 : (spT[s].closed ? 0 : -1);
          if (next >= 0) {
            const mt = miterExceeds4(a[i][2], a[i][3], a[next][0], a[next][1]);
            const mi = miterExceeds4(b[i][2], b[i][3], b[next][0], b[next][1]);
            if (mt !== mi) return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Evaluates `{ shapeError, opacityError }` between two frame representations:
   * `trueFrame` and `interpFrame`, each an array of `{ skeleton, numbers }` indexed by channelIndex.
   */
  return function evaluateFrameError(trueFrame, interpFrame) {
    let maxShapeErr = 0;
    let maxOpacityErr = 0;

    for (let i = 0; i < n; i++) {
      const info = staticNodeInfo[i];
      const pIdx = info.parentIdx;
      const parentT = pIdx >= 0 ? matTrue[pIdx] : IDENTITY_MATRIX;
      const parentI = pIdx >= 0 ? matInterp[pIdx] : IDENTITY_MATRIX;

      // Reset coordinate system inside <mask> and <clipPath> (userSpaceOnUse in viewBox coordinates).
      const baseParentT = info.tag === 'mask' || info.tag === 'clipPath' ? IDENTITY_MATRIX : parentT;
      const baseParentI = info.tag === 'mask' || info.tag === 'clipPath' ? IDENTITY_MATRIX : parentI;

      let mT;
      let mI;
      if (info.isTransformAnimated) {
        const cIdx = chanByNode[i].get('transform');
        const ft = trueFrame[cIdx];
        const fi = interpFrame[cIdx];
        mT = mulMatrix(baseParentT, evalTransformMatrix(ft.skeleton, ft.numbers));
        mI = mulMatrix(baseParentI, evalTransformMatrix(fi.skeleton, fi.numbers));
      } else {
        mT = info.staticTransform === IDENTITY_MATRIX ? baseParentT : mulMatrix(baseParentT, info.staticTransform);
        mI = info.staticTransform === IDENTITY_MATRIX ? baseParentI : mulMatrix(baseParentI, info.staticTransform);
      }
      matTrue[i] = mT;
      matInterp[i] = mI;

      const nodeChans = chanByNode[i];
      const matrixDiffers = hasAnimMatrix[i] === 1 && (
        mT[0] !== mI[0] || mT[1] !== mI[1] || mT[2] !== mI[2] ||
        mT[3] !== mI[3] || mT[4] !== mI[4] || mT[5] !== mI[5]
      );

      if (!matrixDiffers && nodeChans.size === 0) continue;

      const tag = info.tag;

      // 1. Shape geometry in 31-unit canvas space
      if (tag === 'path') {
        const dChan = nodeChans.get('d');
        const pT = dChan !== undefined ? trueFrame[dChan] : info.staticPath;
        const pI = dChan !== undefined ? interpFrame[dChan] : info.staticPath;
        if (pT && pI) {
          if (pT.skeleton !== pI.skeleton) {
            return { shapeError: Infinity, opacityError: Infinity };
          }
          const nt = pT.numbers;
          const ni = pI.numbers;
          for (let j = 0; j < nt.length; j += 2) {
            const dist = comparePoint(mT, nt[j], nt[j + 1], mI, ni[j], ni[j + 1]);
            if (dist > maxShapeErr) maxShapeErr = dist;
          }
          if (dChan !== undefined && info.hasStroke && hasStrokeDiscontinuity(pT.skeleton, nt, ni, info.isMiterJoin)) {
            const swChan = nodeChans.get('stroke-width');
            const sw = (swChan !== undefined ? trueFrame[swChan].numbers[0] : (info.staticStrokeWidth ?? 1))
              * Math.max(matrixMaxScale(mT), matrixMaxScale(mI));
            const pen = Math.max(sw, LAYERED_SHAPE_TOLERANCE * 2);
            if (pen > maxShapeErr) maxShapeErr = pen;
          }
        }
      } else if (tag === 'circle') {
        const cxC = nodeChans.get('cx');
        const cyC = nodeChans.get('cy');
        const rC = nodeChans.get('r');
        const cxT = cxC !== undefined ? trueFrame[cxC].numbers[0] : info.staticCx;
        const cxI = cxC !== undefined ? interpFrame[cxC].numbers[0] : info.staticCx;
        const cyT = cyC !== undefined ? trueFrame[cyC].numbers[0] : info.staticCy;
        const cyI = cyC !== undefined ? interpFrame[cyC].numbers[0] : info.staticCy;
        const rT = rC !== undefined ? trueFrame[rC].numbers[0] : info.staticR;
        const rI = rC !== undefined ? interpFrame[rC].numbers[0] : info.staticR;

        const pts = [
          [cxT, cyT, cxI, cyI],
          [cxT + rT, cyT, cxI + rI, cyI],
          [cxT - rT, cyT, cxI - rI, cyI],
          [cxT, cyT + rT, cxI, cyI + rI],
          [cxT, cyT - rT, cxI, cyI - rI],
        ];
        for (const [x1, y1, x2, y2] of pts) {
          const d = comparePoint(mT, x1, y1, mI, x2, y2);
          if (d > maxShapeErr) maxShapeErr = d;
        }
        const rDiff = Math.abs(rT * matrixMaxScale(mT) - rI * matrixMaxScale(mI));
        if (rDiff > maxShapeErr) maxShapeErr = rDiff;
      } else if (tag === 'ellipse') {
        const cxC = nodeChans.get('cx');
        const cyC = nodeChans.get('cy');
        const rxC = nodeChans.get('rx');
        const ryC = nodeChans.get('ry');
        const cxT = cxC !== undefined ? trueFrame[cxC].numbers[0] : info.staticCx;
        const cxI = cxC !== undefined ? interpFrame[cxC].numbers[0] : info.staticCx;
        const cyT = cyC !== undefined ? trueFrame[cyC].numbers[0] : info.staticCy;
        const cyI = cyC !== undefined ? interpFrame[cyC].numbers[0] : info.staticCy;
        const rxT = rxC !== undefined ? trueFrame[rxC].numbers[0] : info.staticRx;
        const rxI = rxC !== undefined ? interpFrame[rxC].numbers[0] : info.staticRx;
        const ryT = ryC !== undefined ? trueFrame[ryC].numbers[0] : info.staticRy;
        const ryI = ryC !== undefined ? interpFrame[ryC].numbers[0] : info.staticRy;

        const pts = [
          [cxT, cyT, cxI, cyI],
          [cxT + rxT, cyT, cxI + rxI, cyI],
          [cxT - rxT, cyT, cxI - rxI, cyI],
          [cxT, cyT + ryT, cxI, cyI + ryI],
          [cxT, cyT - ryT, cxI, cyI - ryI],
        ];
        for (const [x1, y1, x2, y2] of pts) {
          const d = comparePoint(mT, x1, y1, mI, x2, y2);
          if (d > maxShapeErr) maxShapeErr = d;
        }
      } else if (tag === 'rect') {
        const xC = nodeChans.get('x');
        const yC = nodeChans.get('y');
        const wC = nodeChans.get('width');
        const hC = nodeChans.get('height');
        const xT = xC !== undefined ? trueFrame[xC].numbers[0] : info.staticX;
        const xI = xC !== undefined ? interpFrame[xC].numbers[0] : info.staticX;
        const yT = yC !== undefined ? trueFrame[yC].numbers[0] : info.staticY;
        const yI = yC !== undefined ? interpFrame[yC].numbers[0] : info.staticY;
        const wT = wC !== undefined ? trueFrame[wC].numbers[0] : info.staticW;
        const wI = wC !== undefined ? interpFrame[wC].numbers[0] : info.staticW;
        const hT = hC !== undefined ? trueFrame[hC].numbers[0] : info.staticH;
        const hI = hC !== undefined ? interpFrame[hC].numbers[0] : info.staticH;

        const pts = [
          [xT, yT, xI, yI],
          [xT + wT, yT, xI + wI, yI],
          [xT + wT, yT + hT, xI + wI, yI + hI],
          [xT, yT + hT, xI, yI + hI],
        ];
        for (const [x1, y1, x2, y2] of pts) {
          const d = comparePoint(mT, x1, y1, mI, x2, y2);
          if (d > maxShapeErr) maxShapeErr = d;
        }
      } else if (tag === 'text') {
        const xC = nodeChans.get('x');
        const yC = nodeChans.get('y');
        const xT = xC !== undefined ? trueFrame[xC].numbers[0] : info.staticX;
        const xI = xC !== undefined ? interpFrame[xC].numbers[0] : info.staticX;
        const yT = yC !== undefined ? trueFrame[yC].numbers[0] : info.staticY;
        const yI = yC !== undefined ? interpFrame[yC].numbers[0] : info.staticY;
        const fs = info.staticFontSize || 8.4;
        const pts = [
          [xT, yT, xI, yI],
          [xT - fs * 0.5, yT - fs, xI - fs * 0.5, yI - fs],
          [xT + fs * 0.5, yT - fs, xI + fs * 0.5, yI - fs],
        ];
        for (const [x1, y1, x2, y2] of pts) {
          const d = comparePoint(mT, x1, y1, mI, x2, y2);
          if (d > maxShapeErr) maxShapeErr = d;
        }
      }

      // 2. Length-class & Opacity-class animated attributes on this node
      if (nodeChans.size > 0) {
        const mScale = Math.max(matrixMaxScale(mT), matrixMaxScale(mI));
        for (const [attrName, cIdx] of nodeChans) {
          const cls = ATTR_CLASS.get(attrName);
          if (cls === 'opacity') {
            const diff = Math.abs(trueFrame[cIdx].numbers[0] - interpFrame[cIdx].numbers[0]);
            if (diff > maxOpacityErr) maxOpacityErr = diff;
          } else if (cls === 'length' && (attrName === 'stroke-width' || attrName === 'stroke-dashoffset')) {
            let unitScale = mScale;
            if (attrName === 'stroke-dashoffset' && info.pathLengthAttr) {
              const dChan = nodeChans.get('d');
              const pLen = dChan !== undefined
                ? normalizedPathLength(trueFrame[dChan].skeleton, trueFrame[dChan].numbers)
                : info.staticPathLen;
              if (pLen && pLen > 0) {
                unitScale *= pLen / info.pathLengthAttr;
              }
            }
            const diff = Math.abs(trueFrame[cIdx].numbers[0] - interpFrame[cIdx].numbers[0]) * unitScale;
            if (diff > maxShapeErr) maxShapeErr = diff;
          } else if (cls === 'dasharray') {
            const ft = trueFrame[cIdx];
            const fi = interpFrame[cIdx];
            if (ft.skeleton !== fi.skeleton) {
              return { shapeError: Infinity, opacityError: Infinity };
            }
            let unitScale = mScale;
            if (info.pathLengthAttr) {
              const dChan = nodeChans.get('d');
              const pLen = dChan !== undefined
                ? normalizedPathLength(trueFrame[dChan].skeleton, trueFrame[dChan].numbers)
                : info.staticPathLen;
              if (pLen && pLen > 0) {
                unitScale *= pLen / info.pathLengthAttr;
              }
            }
            for (let j = 0; j < ft.numbers.length; j++) {
              const diff = Math.abs(ft.numbers[j] - fi.numbers[j]) * unitScale;
              if (diff > maxShapeErr) maxShapeErr = diff;
            }
          }
        }

        // Guard discontinuous dash visibility transitions (fully hidden in gap <-> visible cap dot)
        if (tag === 'path' && (nodeChans.has('stroke-dashoffset') || nodeChans.has('stroke-dasharray'))) {
          const dChan = nodeChans.get('d');
          const daChan = nodeChans.get('stroke-dasharray');
          const doChan = nodeChans.get('stroke-dashoffset');
          const swChan = nodeChans.get('stroke-width');
          const dashT = daChan !== undefined ? trueFrame[daChan].numbers : info.staticDashArray;
          const dashI = daChan !== undefined ? interpFrame[daChan].numbers : info.staticDashArray;
          const offT = doChan !== undefined ? trueFrame[doChan].numbers[0] : (info.staticDashOffset ?? 0);
          const offI = doChan !== undefined ? interpFrame[doChan].numbers[0] : (info.staticDashOffset ?? 0);
          const lenT = dChan !== undefined
            ? normalizedPathLength(trueFrame[dChan].skeleton, trueFrame[dChan].numbers)
            : (info.staticPathLen ?? 0);
          const lenI = dChan !== undefined
            ? normalizedPathLength(interpFrame[dChan].skeleton, interpFrame[dChan].numbers)
            : (info.staticPathLen ?? 0);
          const isDashHidden = (dashNums, off, actualLen) => {
            if (!dashNums || dashNums.length === 0 || actualLen <= 0) return false;
            const scale = info.pathLengthAttr ? actualLen / info.pathLengthAttr : 1;
            const d0 = Math.max(0, dashNums[0] * scale);
            const g0 = dashNums.length === 1 ? d0 : (dashNums.length === 2 ? Math.max(0, dashNums[1] * scale) : -1);
            if (g0 < 0) return false;
            const period = d0 + g0;
            if (period <= 0) return false;
            const phase = (((off * scale) % period) + period) % period;
            return phase >= d0 - 1e-3 && (period - phase) >= actualLen - 1e-3;
          };
          if (isDashHidden(dashT, offT, lenT) !== isDashHidden(dashI, offI, lenI)) {
            const sw = (swChan !== undefined ? trueFrame[swChan].numbers[0] : (info.staticStrokeWidth ?? 1)) * mScale;
            if (sw > maxShapeErr) maxShapeErr = sw;
          }
        }
      }
    }

    return { shapeError: maxShapeErr, opacityError: maxOpacityErr };
  };
}

// ---------- Frame Interpolation & Greedy Adaptive Sampling (R8 Step 4) ----------

function interpolateFrames(frameA, frameB, alpha) {
  const out = new Array(frameA.length);
  for (let c = 0; c < frameA.length; c++) {
    const a = frameA[c];
    const b = frameB[c];
    if (a.skeleton !== b.skeleton || a.numbers.length !== b.numbers.length) {
      out[c] = alpha < 0.5 ? a : b;
      continue;
    }
    const na = a.numbers;
    const nb = b.numbers;
    const res = new Array(na.length);
    for (let j = 0; j < na.length; j++) {
      res[j] = na[j] + (nb[j] - na[j]) * alpha;
    }
    out[c] = { skeleton: a.skeleton, numbers: res };
  }
  return out;
}

/**
 * Evaluates a sampled track at normalized time `k` in [0, 1] using the exact same
 * linear-interpolation + breakpoint-switch rule as the Kotlin runtime.
 */
function evaluateSampledTrack(samples, breakpointsSet, allFrames, k) {
  const t = Math.max(0, Math.min(1, k));
  const scaled = t * LAYERED_SAMPLE_STEPS;
  if (samples.length === 1 || scaled <= samples[0]) {
    return allFrames[samples[0]];
  }
  const lastIdx = samples.length - 1;
  if (scaled >= samples[lastIdx]) {
    return allFrames[samples[lastIdx]];
  }
  // Binary search for surrounding sample interval [lo, lo + 1]
  let lo = 0;
  let hi = lastIdx;
  while (hi - lo > 1) {
    const mid = (lo + hi) >> 1;
    if (samples[mid] <= scaled) lo = mid;
    else hi = mid;
  }
  const stepA = samples[lo];
  const stepB = samples[lo + 1];
  if (scaled === stepA) return allFrames[stepA];
  if (scaled === stepB) return allFrames[stepB];

  if (breakpointsSet.has(lo)) {
    return scaled < (stepA + stepB) * 0.5 ? allFrames[stepA] : allFrames[stepB];
  }
  const alpha = (scaled - stepA) / (stepB - stepA);
  return interpolateFrames(allFrames[stepA], allFrames[stepB], alpha);
}

function runGreedyAdaptiveSampling(frames, evaluateFrameError) {
  const sampleSet = new Set([0, LAYERED_SAMPLE_STEPS]);
  const breakpointPairs = [];

  // R8 Step 2 #3: detect skeleton transitions between adjacent moments i and i+1
  for (let i = 0; i < LAYERED_SAMPLE_STEPS; i++) {
    const fa = frames[i];
    const fb = frames[i + 1];
    let skelChanged = false;
    for (let c = 0; c < fa.length; c++) {
      if (fa[c].skeleton !== fb[c].skeleton || fa[c].numbers.length !== fb[c].numbers.length) {
        skelChanged = true;
        break;
      }
    }
    if (skelChanged) {
      sampleSet.add(i);
      sampleSet.add(i + 1);
      breakpointPairs.push(i); // interval starting at step i -> i+1
    }
  }

  let samples = [];
  let maxShapeError = 0;
  let maxOpacityError = 0;

  while (true) {
    samples = [...sampleSet].sort((a, b) => a - b);
    maxShapeError = 0;
    maxOpacityError = 0;
    let worstStep = -1;
    let worstRatio = 0;

    for (let s = 0; s < samples.length - 1; s++) {
      const a = samples[s];
      const b = samples[s + 1];
      if (b === a + 1) continue;
      for (let m = a + 1; m < b; m++) {
        const alpha = (m - a) / (b - a);
        const interp = interpolateFrames(frames[a], frames[b], alpha);
        const { shapeError, opacityError } = evaluateFrameError(frames[m], interp);
        if (shapeError > maxShapeError) maxShapeError = shapeError;
        if (opacityError > maxOpacityError) maxOpacityError = opacityError;

        if (shapeError > LAYERED_RECORDING_SHAPE_TARGET || opacityError > LAYERED_RECORDING_OPACITY_TARGET) {
          const ratio = Math.max(
            shapeError / LAYERED_RECORDING_SHAPE_TARGET,
            opacityError / LAYERED_RECORDING_OPACITY_TARGET,
          );
          // Strictly greater preserves the earliest moment index on ties (R8 Step 4 #4).
          if (ratio > worstRatio) {
            worstRatio = ratio;
            worstStep = m;
          }
        }
      }
    }

    if (worstStep === -1) break;
    sampleSet.add(worstStep);
  }

  // Convert breakpoint step starts into sample-array interval indices
  const breakpointIndices = [];
  const stepToSampleIdx = new Map();
  samples.forEach((step, idx) => stepToSampleIdx.set(step, idx));
  for (const stepStart of breakpointPairs) {
    breakpointIndices.push(stepToSampleIdx.get(stepStart));
  }

  return {
    samples,
    breakpointIndices,
    maxShapeError,
    maxOpacityError,
  };
}

// ---------- Tree Normalization & Presentation Inheritance ----------

const INHERITED_ATTRS = [
  'fill',
  'fill-opacity',
  'fill-rule',
  'stroke',
  'stroke-width',
  'stroke-opacity',
  'stroke-linecap',
  'stroke-linejoin',
];

function extractTreeForCodegen(rt, baseAttrs, channels) {
  // Map original nodeIdx -> list of channel indices targeting that node
  const nodeHasAnimation = new Set();
  for (const ch of channels) {
    nodeHasAnimation.add(ch.nodeIdx);
  }

  const nodeToIdx = new Map();
  rt.flatNodes.forEach(({ node }, idx) => nodeToIdx.set(node, idx));

  // Collect all gradient, clipPath, and mask definitions anywhere in the tree.
  const rawGradients = new Map(); // id -> { node, idx }
  const rawClipPaths = new Map(); // id -> { node, idx }
  const rawMasks = new Map();     // id -> { node, idx }

  for (let i = 0; i < rt.flatNodes.length; i++) {
    const { node } = rt.flatNodes[i];
    if (node.tag === 'linearGradient') {
      const id = node.getAttribute('id');
      if (id) rawGradients.set(id, { node, idx: i });
    } else if (node.tag === 'clipPath') {
      const id = node.getAttribute('id');
      if (id) rawClipPaths.set(id, { node, idx: i });
    } else if (node.tag === 'mask') {
      const id = node.getAttribute('id');
      if (id) rawMasks.set(id, { node, idx: i });
    }
  }

  // First pass: find which gradients, clipPaths, and masks are actually referenced.
  const usedGradIds = new Set();
  const usedClipIds = new Set();
  const usedMaskIds = new Set();

  function scanRef(val, targetSet) {
    if (!val) return;
    const m = /^url\(#([^)]+)\)$/.exec(val.trim());
    if (m) targetSet.add(m[1]);
  }

  for (let i = 0; i < rt.flatNodes.length; i++) {
    const { node } = rt.flatNodes[i];
    if (node.tag === 'defs' || node.tag === 'linearGradient' || node.tag === 'stop') continue;
    const attrs = baseAttrs[i];
    scanRef(attrs.get('fill'), usedGradIds);
    scanRef(attrs.get('stroke'), usedGradIds);
    scanRef(attrs.get('clip-path'), usedClipIds);
    scanRef(attrs.get('mask'), usedMaskIds);
  }

  const gradIdsOrdered = [...rawGradients.keys()].filter((id) => usedGradIds.has(id));
  const gradientIndexById = new Map();
  gradIdsOrdered.forEach((id, idx) => gradientIndexById.set(id, idx));

  const clipIdsOrdered = [...rawClipPaths.keys()].filter((id) => usedClipIds.has(id));
  const clipIndexById = new Map();
  clipIdsOrdered.forEach((id, idx) => clipIndexById.set(id, idx));

  const maskIdsOrdered = [...rawMasks.keys()].filter((id) => usedMaskIds.has(id));
  const maskIndexById = new Map();
  maskIdsOrdered.forEach((id, idx) => maskIndexById.set(id, idx));

  const gradients = gradIdsOrdered.map((id) => {
    const { node, idx } = rawGradients.get(id);
    const attrs = baseAttrs[idx];
    const stops = [];
    for (const c of node.children) {
      if (typeof c === 'string' || c.tag !== 'stop') continue;
      const cIdx = nodeToIdx.get(c);
      const ca = baseAttrs[cIdx];
      const offsetRaw = ca.get('offset') ?? '0';
      const offset = offsetRaw.endsWith('%') ? Number(offsetRaw.slice(0, -1)) / 100 : Number(offsetRaw);
      stops.push({
        offset: round4(offset),
        color: parseColorToken(ca.get('stop-color'), gradientIndexById),
      });
    }
    return {
      x1: round4(Number(attrs.get('x1') ?? 0)),
      y1: round4(Number(attrs.get('y1') ?? 0)),
      x2: round4(Number(attrs.get('x2') ?? 0)),
      y2: round4(Number(attrs.get('y2') ?? 1)),
      userSpaceOnUse: attrs.get('gradientUnits') === 'userSpaceOnUse',
      stops,
    };
  });

  // Assign compact animIds only to animated nodes.
  const animIdByNodeIdx = new Map();
  let nextAnimId = 0;
  function getAnimId(nodeIdx) {
    if (!nodeHasAnimation.has(nodeIdx)) return -1;
    let id = animIdByNodeIdx.get(nodeIdx);
    if (id === undefined) {
      id = nextAnimId++;
      animIdByNodeIdx.set(nodeIdx, id);
    }
    return id;
  }

  function resolveRefIndex(attrVal, map, kind) {
    if (!attrVal) return -1;
    const m = /^url\(#([^)]+)\)$/.exec(attrVal.trim());
    if (!m) throw new Error(`Invalid ${kind} reference: ${attrVal}`);
    const idx = map.get(m[1]);
    if (idx === undefined) throw new Error(`Unknown ${kind} id '${m[1]}'`);
    return idx;
  }

  function parseCap(v) {
    if (!v || v === 'butt') return 'BUTT';
    if (v === 'round') return 'ROUND';
    if (v === 'square') return 'SQUARE';
    throw new Error(`Unsupported stroke-linecap: ${v}`);
  }

  function parseJoin(v) {
    if (!v || v === 'miter') return 'MITER';
    if (v === 'round') return 'ROUND';
    if (v === 'bevel') return 'BEVEL';
    throw new Error(`Unsupported stroke-linejoin: ${v}`);
  }

  function parseAnchor(v) {
    if (!v || v === 'start') return 'START';
    if (v === 'middle') return 'MIDDLE';
    if (v === 'end') return 'END';
    throw new Error(`Unsupported text-anchor: ${v}`);
  }

  function parseDashArray(raw) {
    if (!raw || raw.trim() === '' || raw.trim() === 'none') return null;
    return raw.trim().split(/[\s,]+/).map((s) => round4(Number(s)));
  }

  function convertNodeList(children, inherited) {
    const out = [];
    for (const child of children) {
      if (typeof child === 'string') continue;
      if (
        child.tag === 'defs' ||
        child.tag === 'linearGradient' ||
        child.tag === 'clipPath' ||
        child.tag === 'mask'
      ) {
        continue;
      }
      const idx = nodeToIdx.get(child);
      const attrs = baseAttrs[idx];
      const animId = getAnimId(idx);

      const nextInherited = { ...inherited };
      for (const k of INHERITED_ATTRS) {
        if (attrs.has(k)) nextInherited[k] = attrs.get(k);
      }

      const transform = normalizeTransform(attrs.get('transform') ?? '');
      const opacity = attrs.has('opacity') ? round4(Number(attrs.get('opacity'))) : 1;
      const clipPathIndex = resolveRefIndex(attrs.get('clip-path'), clipIndexById, 'clipPath');
      const maskIndex = resolveRefIndex(attrs.get('mask'), maskIndexById, 'mask');

      if (child.tag === 'g') {
        const convertedChildren = convertNodeList(child.children, nextInherited);
        if (convertedChildren.length === 0) continue;
        // Unwrap static, attribute-less remnant filter <g> wrappers without losing any semantics.
        if (
          animId === -1 &&
          transform.skeleton === '' &&
          opacity === 1 &&
          clipPathIndex === -1 &&
          maskIndex === -1
        ) {
          out.push(...convertedChildren);
        } else {
          out.push({
            kind: 'group',
            animId,
            transform,
            opacity,
            clipPathIndex,
            maskIndex,
            children: convertedChildren,
          });
        }
        continue;
      }

      const fill = parseColorToken(nextInherited['fill'], gradientIndexById);
      const fillOpacity = nextInherited['fill-opacity'] !== undefined
        ? round4(Number(nextInherited['fill-opacity']))
        : 1;
      const stroke = parseColorToken(nextInherited['stroke'], gradientIndexById);
      const strokeWidth = nextInherited['stroke-width'] !== undefined
        ? round4(Number(nextInherited['stroke-width']))
        : 1;
      const strokeOpacity = nextInherited['stroke-opacity'] !== undefined
        ? round4(Number(nextInherited['stroke-opacity']))
        : 1;
      const strokeCap = parseCap(nextInherited['stroke-linecap']);
      const strokeJoin = parseJoin(nextInherited['stroke-linejoin']);
      const dashArray = parseDashArray(attrs.get('stroke-dasharray'));
      const dashOffset = attrs.has('stroke-dashoffset') ? round4(Number(attrs.get('stroke-dashoffset'))) : 0;

      if (child.tag === 'path') {
        const fillRuleEvenOdd =
          nextInherited['fill-rule'] === 'evenodd' || attrs.get('clip-rule') === 'evenodd';
        const pathLength = attrs.has('pathLength') ? round4(Number(attrs.get('pathLength'))) : null;
        // Keep exact path d (normalized for animated paths, or raw string for static paths?
        // Using normalized path for ALL paths is fast and exact, or keep compact raw d for static paths!)
        const normPath = normalizeSvgPath(attrs.get('d') ?? '');
        out.push({
          kind: 'path',
          animId,
          pathSkeleton: normPath.skeleton,
          pathNumbers: normPath.numbers,
          rawD: attrs.get('d') ?? '',
          fill,
          fillOpacity,
          fillRuleEvenOdd,
          stroke,
          strokeWidth,
          strokeOpacity,
          strokeCap,
          strokeJoin,
          dashArray,
          dashOffset,
          pathLength,
          transform,
          opacity,
          clipPathIndex,
          maskIndex,
        });
      } else if (child.tag === 'circle') {
        out.push({
          kind: 'circle',
          animId,
          cx: round4(Number(attrs.get('cx') ?? 0)),
          cy: round4(Number(attrs.get('cy') ?? 0)),
          r: round4(Number(attrs.get('r') ?? 0)),
          fill,
          fillOpacity,
          stroke,
          strokeWidth,
          strokeOpacity,
          strokeCap,
          dashArray,
          dashOffset,
          transform,
          opacity,
          clipPathIndex,
          maskIndex,
        });
      } else if (child.tag === 'ellipse') {
        out.push({
          kind: 'ellipse',
          animId,
          cx: round4(Number(attrs.get('cx') ?? 0)),
          cy: round4(Number(attrs.get('cy') ?? 0)),
          rx: round4(Number(attrs.get('rx') ?? 0)),
          ry: round4(Number(attrs.get('ry') ?? 0)),
          fill,
          fillOpacity,
          stroke,
          strokeWidth,
          strokeOpacity,
          transform,
          opacity,
          clipPathIndex,
          maskIndex,
        });
      } else if (child.tag === 'rect') {
        out.push({
          kind: 'rect',
          animId,
          x: round4(Number(attrs.get('x') ?? 0)),
          y: round4(Number(attrs.get('y') ?? 0)),
          width: round4(Number(attrs.get('width') ?? 0)),
          height: round4(Number(attrs.get('height') ?? 0)),
          rx: round4(Number(attrs.get('rx') ?? 0)),
          ry: round4(Number(attrs.get('ry') ?? 0)),
          fill,
          fillOpacity,
          stroke,
          strokeWidth,
          strokeOpacity,
          transform,
          opacity,
          clipPathIndex,
          maskIndex,
        });
      } else if (child.tag === 'text') {
        const textContent = child.children.filter((c) => typeof c === 'string').join('');
        out.push({
          kind: 'text',
          animId,
          text: textContent,
          x: round4(Number(attrs.get('x') ?? 0)),
          y: round4(Number(attrs.get('y') ?? 0)),
          fontSize: round4(Number(attrs.get('font-size') ?? 8.4)),
          fontWeight: Math.round(Number(attrs.get('font-weight') ?? 700)),
          textAnchor: parseAnchor(attrs.get('text-anchor')),
          fill,
          fillOpacity,
          transform,
          opacity,
          clipPathIndex,
          maskIndex,
        });
      } else {
        throw new Error(`Unsupported SVG element tag '<${child.tag}>' in layered icon`);
      }
    }
    return out;
  }

  // Root <svg fill="none"> provides default fill="none".
  const rootInherited = { fill: 'none' };
  const bodyNodes = convertNodeList(rt.tree.children, rootInherited);

  const clipPaths = clipIdsOrdered.map((id) => {
    const { node } = rawClipPaths.get(id);
    return {
      nodes: convertNodeList(node.children, rootInherited),
    };
  });

  const masks = maskIdsOrdered.map((id) => {
    const { node, idx } = rawMasks.get(id);
    const attrs = baseAttrs[idx];
    return {
      x: round4(Number(attrs.get('x') ?? -40)),
      y: round4(Number(attrs.get('y') ?? -40)),
      width: round4(Number(attrs.get('width') ?? 111)),
      height: round4(Number(attrs.get('height') ?? 109)),
      nodes: convertNodeList(node.children, rootInherited),
    };
  });

  // Remap channel nodeIdx -> compact animId (fail loudly if an animated node was pruned).
  const mappedChannels = channels.map((ch) => {
    const animId = animIdByNodeIdx.get(ch.nodeIdx);
    if (animId === undefined) {
      throw new Error(`Animated node idx=${ch.nodeIdx} (${ch.tag}:${ch.attrName}) was unexpectedly dropped`);
    }
    return {
      animId,
      attrName: ch.attrName,
    };
  });

  return {
    gradients,
    clipPaths,
    masks,
    nodes: bodyNodes,
    channels: mappedChannels,
  };
}

// ---------- Main Recorder Entrypoint ----------

export async function createLayeredRecorder(upstreamRoot) {
  const renderMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'render.js')).href
  );
  const motionMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'motion.js')).href
  );

  // Precompute EASE(step / 128) for all 129 uniform moments
  const easedTable = new Float64Array(LAYERED_SAMPLE_STEPS + 1);
  for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
    easedTable[step] = motionMod.EASE(step / LAYERED_SAMPLE_STEPS);
  }

  /**
   * Records a single layered icon (base, badged, or slashed) following R8 Steps 1-5 strictly.
   */
  function recordIcon(ic) {
    const rt = buildRuntimeBinding(renderMod, ic);
    const tap = Boolean(ic.tap);
    const poses = tap
      ? [
          { hover: false, active: false },
          { hover: true, active: false },
          { hover: false, active: true },
          { hover: true, active: true },
        ]
      : [
          { hover: false, active: false },
          { hover: true, active: false },
        ];

    const poseObjs = poses.map((p) => ic.target(p.hover, p.active ? { active: true } : {}));

    // Snapshot static rest attributes (pose 0 with PHASE = undefined)
    applyRuntimePaint(rt, ic, motionMod, poseObjs[0], undefined);
    const baseAttrs = rt.flatNodes.map(({ node }) => new Map(node.attrs));

    // All directed track pairs (fromPose -> toPose)
    const trackSpecs = [];
    for (let from = 0; from < poses.length; from++) {
      for (let to = 0; to < poses.length; to++) {
        if (from === to) continue;
        trackSpecs.push({
          fromPose: from,
          toPose: to,
          isOut: !poses[to].hover, // Exact match to upstream runtime.js line 81: paint({ out: !on, e })
        });
      }
    }

    // Pass 1: Sample all 129 moments for every track, verify identical topology,
    // and discover every varying attribute across the icon.
    const rawTracks = [];
    const varyingKeySet = new Set(); // `${nodeIdx}\0${attrName}`

    for (const spec of trackSpecs) {
      const fromObj = poseObjs[spec.fromPose];
      const toObj = poseObjs[spec.toPose];
      const trackLabel = `${spec.fromPose}->${spec.toPose}`;
      const trackRawSnapshots = new Array(LAYERED_SAMPLE_STEPS + 1);

      for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
        const e = easedTable[step];
        const cur = motionMod.interp(fromObj, toObj, e);
        applyRuntimePaint(rt, ic, motionMod, cur, { out: spec.isOut, e });
        verifyTopology(rt, ic.name, trackLabel, step);

        // Capture only diffs from baseAttrs to keep memory tiny & scanning fast
        const diffs = new Map();
        for (let idx = 0; idx < rt.flatNodes.length; idx++) {
          const { node } = rt.flatNodes[idx];
          const base = baseAttrs[idx];
          for (const [k, v] of node.attrs) {
            if (RUNTIME_META_ATTRS.has(k)) continue;
            if (node.tag === 'g' && k === 'd') continue; // Inert SVG attribute (e.g. pipette.js rig helper)
            if (base.get(k) !== v) {
              const ck = `${idx}\0${k}`;
              varyingKeySet.add(ck);
              diffs.set(ck, v);
            }
          }
          for (const k of base.keys()) {
            if (RUNTIME_META_ATTRS.has(k)) continue;
            if (node.tag === 'g' && k === 'd') continue;
            if (!node.attrs.has(k)) {
              const ck = `${idx}\0${k}`;
              varyingKeySet.add(ck);
              diffs.set(ck, undefined);
            }
          }
        }
        trackRawSnapshots[step] = diffs;
      }

      rawTracks.push({ spec, snapshots: trackRawSnapshots });
    }

    // Deterministic channel ordering: sorted by (nodeIdx, attrName)
    const channels = [...varyingKeySet]
      .map((ck) => {
        const [idxStr, attrName] = ck.split('\0');
        const nodeIdx = Number(idxStr);
        const tag = rt.flatNodes[nodeIdx].node.tag;
        if (!ATTR_CLASS.has(attrName)) {
          throw new Error(`Unclassified varying attribute '${tag}:${attrName}' in icon '${ic.name}'`);
        }
        return { key: ck, nodeIdx, tag, attrName };
      })
      .sort((a, b) => a.nodeIdx - b.nodeIdx || asciiCompare(a.attrName, b.attrName));

    // Decompose base attribute values for each varying channel
    const baseDecomposed = channels.map((ch) =>
      decomposeAttribute(ch.attrName, baseAttrs[ch.nodeIdx].get(ch.attrName)),
    );

    // Pass 2: Build decomposed frame arrays for every track & unify optional identity transforms
    const decomposedByTrack = rawTracks.map((rawTrack) => {
      const frames = new Array(LAYERED_SAMPLE_STEPS + 1);
      for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
        const diffs = rawTrack.snapshots[step];
        const frame = new Array(channels.length);
        for (let c = 0; c < channels.length; c++) {
          const ch = channels[c];
          if (diffs.has(ch.key)) {
            frame[c] = decomposeAttribute(ch.attrName, diffs.get(ch.key));
          } else {
            frame[c] = baseDecomposed[c];
          }
        }
        frames[step] = frame;
      }
      return frames;
    });

    // Unify mathematically identical optional identity transforms on transform channels:
    // (a) `""` + single non-empty skeleton `S` -> pad `""` to identity instance of `S` (preserving rotate pivots).
    // (b) `S` + `"T" + S` (optional prefix translate, e.g. bird.js lift) -> pad `S` with `[0, 0]` prefix.
    for (let c = 0; c < channels.length; c++) {
      if (channels[c].attrName !== 'transform') continue;
      const skelCounts = new Map();
      const firstExample = new Map();
      for (const frames of decomposedByTrack) {
        for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
          const val = frames[step][c];
          skelCounts.set(val.skeleton, (skelCounts.get(val.skeleton) || 0) + 1);
          if (!firstExample.has(val.skeleton)) firstExample.set(val.skeleton, val.numbers);
        }
      }
      const nonEmpty = [...skelCounts.keys()].filter((s) => s.length > 0);
      if (skelCounts.has('') && nonEmpty.length === 1) {
        const targetSkel = nonEmpty[0];
        const refNums = firstExample.get(targetSkel);
        const idNums = [];
        let ni = 0;
        for (let i = 0; i < targetSkel.length; i++) {
          const op = targetSkel[i];
          if (op === 'T') { idNums.push(0, 0); ni += 2; }
          else if (op === 'S') { idNums.push(1, 1); ni += 2; }
          else if (op === 'R') { idNums.push(0, refNums[ni + 1], refNums[ni + 2]); ni += 3; }
          else if (op === 'X' || op === 'Y') { idNums.push(0); ni += 1; }
          else if (op === 'M') { idNums.push(1, 0, 0, 1, 0, 0); ni += 6; }
        }
        const identityFrame = { skeleton: targetSkel, numbers: idNums };
        for (const frames of decomposedByTrack) {
          for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
            if (frames[step][c].skeleton === '') {
              frames[step][c] = identityFrame;
            }
          }
        }
      } else if (nonEmpty.length === 2 && !skelCounts.has('')) {
        const [a, b] = nonEmpty[0].length < nonEmpty[1].length ? [nonEmpty[0], nonEmpty[1]] : [nonEmpty[1], nonEmpty[0]];
        if (b === 'T' + a) {
          for (const frames of decomposedByTrack) {
            for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
              if (frames[step][c].skeleton === a) {
                frames[step][c] = { skeleton: b, numbers: [0, 0, ...frames[step][c].numbers] };
              }
            }
          }
        }
      }
    }

    // Run greedy adaptive sampling (R8 Steps 3-4)
    const evaluateFrameError = createErrorEvaluator(rt.flatNodes, baseAttrs, channels);
    const sampledTrackByKey = new Map();

    for (let ti = 0; ti < rawTracks.length; ti++) {
      const rawTrack = rawTracks[ti];
      const frames = decomposedByTrack[ti];

      const sampled = runGreedyAdaptiveSampling(frames, evaluateFrameError);
      if (sampled.maxShapeError > LAYERED_SHAPE_TOLERANCE || sampled.maxOpacityError > LAYERED_OPACITY_TOLERANCE) {
        throw new Error(
          `Icon '${ic.name}' track ${rawTrack.spec.fromPose}->${rawTrack.spec.toPose} exceeded tolerance: `
          + `shape=${sampled.maxShapeError}, opacity=${sampled.maxOpacityError}`,
        );
      }

      const key = `${rawTrack.spec.fromPose}->${rawTrack.spec.toPose}`;
      sampledTrackByKey.set(key, {
        fromPose: rawTrack.spec.fromPose,
        toPose: rawTrack.spec.toPose,
        frames,
        ...sampled,
        reversible: false,
        storedSeparately: true,
      });
    }

    // Pass 3: Reversibility compression check (R8 Step 5 #2)
    // Check if reversing sampled track (a -> b) satisfies tolerance across ALL 129 moments of (b -> a).
    for (let a = 0; a < poses.length; a++) {
      for (let b = a + 1; b < poses.length; b++) {
        const fwd = sampledTrackByKey.get(`${a}->${b}`);
        const rev = sampledTrackByKey.get(`${b}->${a}`);
        const bpSet = new Set(fwd.breakpointIndices);

        let revOk = true;
        let revMaxShape = 0;
        let revMaxOpacity = 0;
        for (let step = 0; step <= LAYERED_SAMPLE_STEPS; step++) {
          const kFwd = 1 - step / LAYERED_SAMPLE_STEPS;
          const reversedFrame = evaluateSampledTrack(fwd.samples, bpSet, fwd.frames, kFwd);
          const { shapeError, opacityError } = evaluateFrameError(rev.frames[step], reversedFrame);
          if (shapeError > revMaxShape) revMaxShape = shapeError;
          if (opacityError > revMaxOpacity) revMaxOpacity = opacityError;
          if (shapeError > LAYERED_RECORDING_SHAPE_TARGET || opacityError > LAYERED_RECORDING_OPACITY_TARGET) {
            revOk = false;
            break;
          }
        }

        if (revOk) {
          fwd.reversible = true;
          rev.reversible = true;
          rev.storedSeparately = false;
          rev.sampleCountOverride = fwd.samples.length;
          rev.breakpointCountOverride = fwd.breakpointIndices.length;
          rev.maxShapeError = revMaxShape;
          rev.maxOpacityError = revMaxOpacity;
        }
      }
    }

    // Build normalized static tree & mapped channel list for Kotlin codegen
    const treeData = extractTreeForCodegen(rt, baseAttrs, channels);

    // Deduplicate identical channels (e.g. fill + seam underlap + outline + mask path sharing identical `d`
    // or grouped pieces sharing identical `transform` across all tracks and all 129 moments).
    // Two channels merge only when attrName and every single frame across every track match identically.
    const mergedChannels = []; // { attrName, animIds: number[], repChannelIdx: number }
    const sigToMergedIdx = new Map();
    for (let c = 0; c < channels.length; c++) {
      const ch = treeData.channels[c];
      let sig = ch.attrName;
      for (const spec of trackSpecs) {
        const tr = sampledTrackByKey.get(`${spec.fromPose}->${spec.toPose}`);
        if (!tr.storedSeparately) continue;
        sig += '|';
        for (let si = 0; si < tr.samples.length; si++) {
          const v = tr.frames[tr.samples[si]][c];
          sig += v.skeleton + ':' + v.numbers.join(',') + ';';
        }
      }
      const existingIdx = sigToMergedIdx.get(sig);
      if (existingIdx !== undefined) {
        mergedChannels[existingIdx].animIds.push(ch.animId);
      } else {
        const newIdx = mergedChannels.length;
        sigToMergedIdx.set(sig, newIdx);
        mergedChannels.push({
          attrName: ch.attrName,
          animIds: [ch.animId],
          repChannelIdx: c,
        });
      }
    }

    // Build shared skeleton string table across all stored tracks
    const skeletonToId = new Map();
    const skeletons = [];
    const internSkeleton = (s) => {
      let id = skeletonToId.get(s);
      if (id === undefined) {
        id = skeletons.length;
        skeletonToId.set(s, id);
        skeletons.push(s);
      }
      return id;
    };

    const storedTracks = [];
    const reportTracks = [];

    for (const spec of trackSpecs) {
      const tr = sampledTrackByKey.get(`${spec.fromPose}->${spec.toPose}`);
      reportTracks.push({
        fromPose: tr.fromPose,
        toPose: tr.toPose,
        reversible: tr.reversible,
        storedSeparately: tr.storedSeparately,
        sampleCount: tr.storedSeparately ? tr.samples.length : tr.sampleCountOverride,
        breakpointCount: tr.storedSeparately ? tr.breakpointIndices.length : tr.breakpointCountOverride,
        maxShapeError: round4(tr.maxShapeError),
        maxOpacityError: round4(tr.maxOpacityError),
      });

      if (!tr.storedSeparately) continue;

      const sampleTimes = tr.samples.map((s) => s / LAYERED_SAMPLE_STEPS);
      const channelTracks = [];

      for (let mc = 0; mc < mergedChannels.length; mc++) {
        const c = mergedChannels[mc].repChannelIdx;
        // Check if this channel is constant across all samples on this track
        const first = tr.frames[tr.samples[0]][c];
        let allSame = true;
        let sameSkeleton = true;
        for (let si = 1; si < tr.samples.length; si++) {
          const cur = tr.frames[tr.samples[si]][c];
          if (cur.skeleton !== first.skeleton) {
            sameSkeleton = false;
            allSame = false;
            break;
          }
          if (allSame) {
            if (cur.numbers.length !== first.numbers.length) {
              allSame = false;
            } else {
              for (let j = 0; j < cur.numbers.length; j++) {
                if (cur.numbers[j] !== first.numbers[j]) {
                  allSame = false;
                  break;
                }
              }
            }
          }
        }

        if (allSame) {
          channelTracks.push({
            channelIndex: mc,
            constant: true,
            skeletonId: internSkeleton(first.skeleton),
            skeletonIds: null,
            offsets: null,
            values: first.numbers.slice(),
          });
        } else if (sameSkeleton) {
          const packed = [];
          for (let si = 0; si < tr.samples.length; si++) {
            const cur = tr.frames[tr.samples[si]][c];
            for (let j = 0; j < cur.numbers.length; j++) packed.push(cur.numbers[j]);
          }
          channelTracks.push({
            channelIndex: mc,
            constant: false,
            skeletonId: internSkeleton(first.skeleton),
            skeletonIds: null,
            offsets: null,
            values: packed,
          });
        } else {
          const skelIds = [];
          const offsets = [0];
          const packed = [];
          for (let si = 0; si < tr.samples.length; si++) {
            const cur = tr.frames[tr.samples[si]][c];
            skelIds.push(internSkeleton(cur.skeleton));
            for (let j = 0; j < cur.numbers.length; j++) packed.push(cur.numbers[j]);
            offsets.push(packed.length);
          }
          channelTracks.push({
            channelIndex: mc,
            constant: false,
            skeletonId: -1,
            skeletonIds: skelIds,
            offsets,
            values: packed,
          });
        }
      }

      storedTracks.push({
        fromPose: tr.fromPose,
        toPose: tr.toPose,
        reversible: tr.reversible,
        sampleSteps: tr.samples,
        times: sampleTimes,
        breakpoints: tr.breakpointIndices,
        channelTracks,
      });
    }

    return {
      name: ic.name,
      tap,
      tone: ic.tone ?? null,
      gradients: treeData.gradients,
      clipPaths: treeData.clipPaths,
      masks: treeData.masks,
      nodes: treeData.nodes,
      skeletons,
      channels: mergedChannels.map((m) => ({ animIds: m.animIds, attrName: m.attrName })),
      tracks: storedTracks,
      report: {
        name: ic.name,
        tap,
        channelCount: mergedChannels.length,
        tracks: reportTracks,
      },
    };
  }

  return { recordIcon };
}
