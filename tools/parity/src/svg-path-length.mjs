// Accurate SVG path length measurement & `pathLength="1"` stroke-dasharray expansion for resvg.
// resvg/usvg does not implement SVG `pathLength` scaling, whereas browsers (SVG 2 §13.5.6) and
// Compose Skia scale `stroke-dasharray` by `actualTotalPathLength / pathLength` before applying
// the dash pattern to each subpath.

/**
 * Exact SVG 1.1 F.6.5–F.6.6 endpoint-to-center elliptical arc conversion into cubic Bezier segments
 * (<= 90 deg per segment), matching `SvgPathParser.kt`.
 */
function arcToCubics(x1, y1, rxIn, ryIn, phiDeg, largeArc, sweep, x2, y2) {
  if (x1 === x2 && y1 === y2) return [];
  let rx = Math.abs(rxIn);
  let ry = Math.abs(ryIn);
  if (rx === 0 || ry === 0) return [[x1, y1, x2, y2, x2, y2]];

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

  const segments = Math.max(1, Math.ceil(Math.abs(dTheta) / (Math.PI / 2)));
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

// 5-point Gauss-Legendre quadrature on [0, 1]
const GL5_T = [
  0.04691007703066802,
  0.23076534494715845,
  0.5,
  0.7692346550528415,
  0.9530899229693319,
];
const GL5_W = [
  0.11846344252809454,
  0.23931433524968324,
  0.28444444444444444,
  0.23931433524968324,
  0.11846344252809454,
];

function cubicLength(x0, y0, x1, y1, x2, y2, x3, y3) {
  // Split into 4 sub-intervals with 5-point Gauss-Legendre each (20 quadrature points, < 1e-7 error)
  const sub = 4;
  let total = 0;
  for (let s = 0; s < sub; s++) {
    const t0 = s / sub;
    const dt = 1 / sub;
    for (let i = 0; i < 5; i++) {
      const t = t0 + dt * GL5_T[i];
      const mt = 1 - t;
      const dx = 3 * mt * mt * (x1 - x0) + 6 * mt * t * (x2 - x1) + 3 * t * t * (x3 - x2);
      const dy = 3 * mt * mt * (y1 - y0) + 6 * mt * t * (y2 - y1) + 3 * t * t * (y3 - y2);
      total += GL5_W[i] * dt * Math.hypot(dx, dy);
    }
  }
  return total;
}

function quadLength(x0, y0, x1, y1, x2, y2) {
  const c1x = x0 + (2 / 3) * (x1 - x0);
  const c1y = y0 + (2 / 3) * (y1 - y0);
  const c2x = x2 + (2 / 3) * (x1 - x2);
  const c2y = y2 + (2 / 3) * (y1 - y2);
  return cubicLength(x0, y0, c1x, c1y, c2x, c2y, x2, y2);
}

/**
 * Computes total arc length summed across all subpaths of an SVG path `d` string.
 */
export function computeSvgPathLength(d) {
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
    if (idx === start) throw new Error(`Expected number at ${idx} in SVG path '${d}'`);
    return Number(d.slice(start, idx));
  };
  const readFlag = () => {
    skipSep();
    const c = d[idx++];
    if (c === '0') return false;
    if (c === '1') return true;
    throw new Error(`Invalid arc flag '${c}' in SVG path '${d}'`);
  };

  let curX = 0;
  let curY = 0;
  let startX = 0;
  let startY = 0;
  let lastCtrlX = 0;
  let lastCtrlY = 0;
  let prevCmd = '';
  let cmd = '';
  let total = 0;

  while (true) {
    skipSep();
    if (idx >= len) break;
    if (isCmd(d[idx])) {
      cmd = d[idx++];
    } else if (!cmd) {
      throw new Error(`Expected command at ${idx} in SVG path '${d}'`);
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
            startX = nx;
            startY = ny;
            first = false;
            prevCmd = cmd;
            cmd = rel ? 'l' : 'L';
          } else {
            total += Math.hypot(nx - curX, ny - curY);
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
          total += Math.hypot(nx - curX, ny - curY);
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
          total += Math.abs(nx - curX);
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
          total += Math.abs(ny - curY);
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
          const x1 = readNum(), y1 = readNum();
          const x2 = readNum(), y2 = readNum();
          const x = readNum(), y = readNum();
          const ax1 = rel ? curX + x1 : x1, ay1 = rel ? curY + y1 : y1;
          const ax2 = rel ? curX + x2 : x2, ay2 = rel ? curY + y2 : y2;
          const ax = rel ? curX + x : x, ay = rel ? curY + y : y;
          total += cubicLength(curX, curY, ax1, ay1, ax2, ay2, ax, ay);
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
          const x2 = readNum(), y2 = readNum();
          const x = readNum(), y = readNum();
          const reflect = prevCmd === 'C' || prevCmd === 'c' || prevCmd === 'S' || prevCmd === 's';
          const ax1 = reflect ? 2 * curX - lastCtrlX : curX;
          const ay1 = reflect ? 2 * curY - lastCtrlY : curY;
          const ax2 = rel ? curX + x2 : x2, ay2 = rel ? curY + y2 : y2;
          const ax = rel ? curX + x : x, ay = rel ? curY + y : y;
          total += cubicLength(curX, curY, ax1, ay1, ax2, ay2, ax, ay);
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
          const x1 = readNum(), y1 = readNum();
          const x = readNum(), y = readNum();
          const ax1 = rel ? curX + x1 : x1, ay1 = rel ? curY + y1 : y1;
          const ax = rel ? curX + x : x, ay = rel ? curY + y : y;
          total += quadLength(curX, curY, ax1, ay1, ax, ay);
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
          const x = readNum(), y = readNum();
          const reflect = prevCmd === 'Q' || prevCmd === 'q' || prevCmd === 'T' || prevCmd === 't';
          const ax1 = reflect ? 2 * curX - lastCtrlX : curX;
          const ay1 = reflect ? 2 * curY - lastCtrlY : curY;
          const ax = rel ? curX + x : x, ay = rel ? curY + y : y;
          total += quadLength(curX, curY, ax1, ay1, ax, ay);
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
          const rx = readNum(), ry = readNum(), rot = readNum();
          const largeArc = readFlag(), sweep = readFlag();
          const x = readNum(), y = readNum();
          const ax = rel ? curX + x : x, ay = rel ? curY + y : y;
          const cubics = arcToCubics(curX, curY, rx, ry, rot, largeArc, sweep, ax, ay);
          let sx = curX;
          let sy = curY;
          for (const [c1x, c1y, c2x, c2y, ex, ey] of cubics) {
            total += cubicLength(sx, sy, c1x, c1y, c2x, c2y, ex, ey);
            sx = ex;
            sy = ey;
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
        total += Math.hypot(startX - curX, startY - curY);
        curX = startX;
        curY = startY;
        lastCtrlX = curX;
        lastCtrlY = curY;
        prevCmd = cmd;
        break;
      }
    }
  }
  return total;
}

/**
 * Expands `pathLength="1"` + inherited `stroke-dasharray="<w> 2"` into concrete user-unit
 * `stroke-dasharray="<w * totalLen> <2 * totalLen>"` on each `<path>` so resvg rasterizes
 * SVG `pathLength="1"` stroke-draw animations faithfully.
 */
export function resolvePathLengthDash(svg) {
  const dashStack = [];
  const tagRe = /<\/?([a-zA-Z0-9:_-]+)([^>]*?)(\/?)>/g;

  return svg.replace(tagRe, (full, tagName, attrs, selfClosing) => {
    const isClose = full.startsWith('</');
    if (isClose) {
      if (dashStack.length > 0) dashStack.pop();
      return full;
    }

    const parentDash = dashStack.length > 0 ? dashStack[dashStack.length - 1] : null;
    let currentDash = parentDash;
    let nextAttrs = attrs;

    const dashMatch = /\sstroke-dasharray="([^"]+)"/.exec(nextAttrs);
    if (dashMatch) {
      const nums = dashMatch[1].trim().split(/[\s,]+/).map(Number);
      if (nums.length >= 2 && Number.isFinite(nums[0]) && Number.isFinite(nums[1])) {
        currentDash = nums;
        if (tagName !== 'path') {
          // Remove from <g> so we apply scaled dash directly onto descendant pathLength="1" paths.
          nextAttrs = nextAttrs.replace(dashMatch[0], '');
        }
      }
    }

    if (tagName === 'path' && /\spathLength="([^"]+)"/.test(nextAttrs)) {
      const plMatch = /\spathLength="([^"]+)"/.exec(nextAttrs);
      const pathLenAttr = Number(plMatch[1]);
      nextAttrs = nextAttrs.replace(plMatch[0], '');
      if (currentDash && pathLenAttr > 0) {
        const dMatch = /\sd="([^"]+)"/.exec(nextAttrs);
        if (dMatch) {
          const actualLen = computeSvgPathLength(dMatch[1]);
          const scale = actualLen / pathLenAttr;
          const drawn = currentDash[0] * scale;
          const gap = currentDash[1] * scale;
          // Remove any unscaled stroke-dasharray on the path itself first
          nextAttrs = nextAttrs.replace(/\sstroke-dasharray="[^"]+"/, '');
          if (actualLen > 0 && currentDash[0] < pathLenAttr) {
            nextAttrs += ` stroke-dasharray="${+drawn.toFixed(4)} ${+gap.toFixed(4)}"`;
          }
        }
      }
    }

    if (!selfClosing) {
      dashStack.push(currentDash);
    }
    return `<${tagName}${nextAttrs}${selfClosing}>`;
  });
}
