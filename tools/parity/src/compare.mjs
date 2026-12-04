// Pixel-by-pixel RGBA comparison and 3-panel visual diff PNG writer (R14, A8, A22).

import fs from 'node:fs';
import path from 'node:path';
import { PNG } from 'pngjs';
import { PARITY_CONFIG } from './config.mjs';

/**
 * Compares two PNG buffers pixel-by-pixel in premultiplied RGBA space.
 * Returns detailed error metrics and a 3-panel visual diff PNG buffer on failure.
 */
export function comparePngBuffers(refBuf, actBuf, config = PARITY_CONFIG) {
  const ref = PNG.sync.read(refBuf);
  const act = PNG.sync.read(actBuf);

  if (ref.width !== act.width || ref.height !== act.height) {
    return {
      passed: false,
      reason: `Dimension mismatch: ref=${ref.width}x${ref.height}, actual=${act.width}x${act.height}`,
      width: ref.width,
      height: ref.height,
      totalPixels: ref.width * ref.height,
      mismatchedPixels: ref.width * ref.height,
      hardMismatchPixels: ref.width * ref.height,
      mismatchRatio: 1,
      maxChannelDiff: 255,
      meanAbsError: 255,
      diffPngBuffer: null,
    };
  }

  const { width, height } = ref;
  const totalPixels = width * height;
  const tol = config.CHANNEL_TOLERANCE;
  const hardTol = config.HARD_CHANNEL_TOLERANCE;

  let mismatchedPixels = 0;
  let hardMismatchPixels = 0;
  let maxChannelDiff = 0;
  let totalAbsDiff = 0;
  const pixelDiffs = new Uint8Array(totalPixels);

  for (let i = 0; i < totalPixels; i++) {
    const off = i * 4;
    const r1 = ref.data[off];
    const g1 = ref.data[off + 1];
    const b1 = ref.data[off + 2];
    const a1 = ref.data[off + 3];

    const r2 = act.data[off];
    const g2 = act.data[off + 1];
    const b2 = act.data[off + 2];
    const a2 = act.data[off + 3];

    if (a1 === 0 && a2 === 0) continue;

    // Premultiplied RGBA comparison prevents invisible RGB channel noise on transparent/edge pixels.
    const pr1 = (r1 * a1) / 255;
    const pg1 = (g1 * a1) / 255;
    const pb1 = (b1 * a1) / 255;
    const pr2 = (r2 * a2) / 255;
    const pg2 = (g2 * a2) / 255;
    const pb2 = (b2 * a2) / 255;

    const dr = Math.abs(pr1 - pr2);
    const dg = Math.abs(pg1 - pg2);
    const db = Math.abs(pb1 - pb2);
    const da = Math.abs(a1 - a2);

    const maxD = Math.max(dr, dg, db, da);
    totalAbsDiff += dr + dg + db + da;
    if (maxD > maxChannelDiff) maxChannelDiff = maxD;
    pixelDiffs[i] = Math.min(255, Math.round(maxD));

    if (maxD > tol) {
      mismatchedPixels++;
    }
    if (maxD > hardTol) {
      hardMismatchPixels++;
    }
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
  if (!passed) {
    diffPngBuffer = renderThreePanelDiff(ref, act, pixelDiffs, tol);
  }

  return {
    passed,
    reason,
    width,
    height,
    totalPixels,
    mismatchedPixels,
    hardMismatchPixels,
    mismatchRatio: +mismatchRatio.toFixed(6),
    maxChannelDiff: +maxChannelDiff.toFixed(2),
    meanAbsError: +meanAbsError.toFixed(4),
    diffPngBuffer,
  };
}

/**
 * Generates a side-by-side 3-panel visual diff image (composited on white):
 *   Panel 1 (left): Upstream Reference
 *   Panel 2 (center): Compose Desktop Actual
 *   Panel 3 (right): Highlighted Diff (magenta for mismatched pixels)
 */
function renderThreePanelDiff(ref, act, pixelDiffs, tol) {
  const { width, height } = ref;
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

  const compositeOnWhite = (src, i) => {
    const off = i * 4;
    const a = src.data[off + 3] / 255;
    return [
      Math.round(src.data[off] * a + 255 * (1 - a)),
      Math.round(src.data[off + 1] * a + 255 * (1 - a)),
      Math.round(src.data[off + 2] * a + 255 * (1 - a)),
    ];
  };

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < outW; x++) {
      setPixel(x, y, 224, 224, 224, 255);
    }
  }

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = y * width + x;
      const [rr, rg, rb] = compositeOnWhite(ref, i);
      const [ar, ag, ab] = compositeOnWhite(act, i);
      setPixel(x, y, rr, rg, rb);
      setPixel(width + gap + x, y, ar, ag, ab);

      const d = pixelDiffs[i];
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

export function writeDiffPng(diffPath, buffer) {
  fs.mkdirSync(path.dirname(diffPath), { recursive: true });
  fs.writeFileSync(diffPath, buffer);
}
