// Renders upstream reference SVGs (using ONLY MIT-licensed upstream directories)
// and resolves CSS custom properties & sRGB color-mix() into concrete colors for resvg rasterization.

import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { Resvg } from '@resvg/resvg-js';
import { resolvePathLengthDash } from './svg-path-length.mjs';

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
 * Resolves upstream CSS variables (`currentColor`, `var(--kd-b, ...)`, `var(--ki-b, ...)`)
 * and `color-mix(in srgb, ...)` in an upstream SVG string so resvg renders the exact same
 * colors a browser renders.
 */
export function resolveSvgCssColors(svg, { color = '#5393FF', badgeColor = null } = {}) {
  const resolvedBadge = badgeColor || color;

  let out = svg;
  // Resolve var(--ki-b, ...) first (badge color)
  out = out.replace(/var\(\s*--ki-b\s*,\s*([^)]+)\)/g, (_m, fallback) => {
    if (badgeColor) return resolvedBadge;
    return fallback.trim();
  });

  // Resolve var(--kd-b, <fallback>) (duotone light tone)
  out = out.replace(/var\(\s*--kd-b\s*,\s*(color-mix\([^)]+\))\s*\)/g, '$1');

  // Replace currentColor with concrete hex
  out = out.replace(/\bcurrentColor\b/g, color);

  // Resolve color-mix(in srgb, <hex> <pct>%, <hex2>)
  out = out.replace(
    /color-mix\(\s*in\s+srgb\s*,\s*(#[0-9a-fA-F]{3,6})\s+([0-9.]+)%\s*,\s*(#[0-9a-fA-F]{3,6})\s*\)/gi,
    (_m, c1, pct, c2) => mixSrgbHex(c1, Number(pct), c2),
  );

  // Strip root style="--ki-b:..." custom props resvg doesn't need
  out = out.replace(/<svg\b([^>]*)>/, (tag) =>
    tag.replace(/\sstyle="[^"]*"/, ''),
  );

  return out;
}

export async function createUpstreamDuotoneRenderer(upstreamRoot) {
  const duoMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'duotone.js')).href
  );
  const iconMod = await import(
    pathToFileURL(path.join(upstreamRoot, 'packages', 'core', 'src', 'icon.js')).href
  );
  const badgesDir = path.join(upstreamRoot, 'badges');
  const badgeTones = new Map();
  for (const f of fs.readdirSync(badgesDir).filter((x) => x.endsWith('.js') && !x.startsWith('_')).sort()) {
    const mod = await import(pathToFileURL(path.join(badgesDir, f)).href);
    if (mod.default?.name && mod.default?.tone) {
      badgeTones.set(mod.default.name, mod.default.tone);
    }
  }

  return {
    renderStaticPng(iconName, { size = 96, color = '#5393FF', badgeColor = null } = {}) {
      const jsonPath = path.join(upstreamRoot, 'icons-duotone', `${iconName}.json`);
      const def = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
      const hasBadgePart = (def.layers || []).some((l) => l.part === 'badge');
      const dashIdx = iconName.lastIndexOf('-');
      const suffix = dashIdx >= 0 ? iconName.slice(dashIdx + 1) : '';
      const tone = hasBadgePart ? (badgeTones.get(suffix) ?? undefined) : undefined;

      const markup = duoMod.duoMarkup(def);
      const ic = duoMod.duo(def.name, markup, def.moves, def.ms, tone);
      const rawSvg = iconMod.toSvg(ic, {
        size,
        color,
        badgeColor: badgeColor || undefined,
        id: 'ref',
      });

      const resolvedBadgeHex = badgeColor === 'semantic'
        ? (tone || color)
        : (badgeColor || null);
      const resolvedSvg = resolveSvgCssColors(rawSvg, { color, badgeColor: resolvedBadgeHex });

      const resvg = new Resvg(resolvedSvg, {
        fitTo: { mode: 'width', value: size },
        background: 'rgba(0, 0, 0, 0)',
        shapeRendering: 2, // geometricPrecision
        font: { loadSystemFonts: false },
      });
      const rendered = resvg.render();
      return { pngBuffer: rendered.asPng(), svg: resolvedSvg };
    },

    renderMotionPng(iconName, { size = 96, color = '#5393FF', badgeColor = null, t = 0 } = {}) {
      const jsonPath = path.join(upstreamRoot, 'icons-duotone', `${iconName}.json`);
      const def = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
      const hasBadgePart = (def.layers || []).some((l) => l.part === 'badge');
      const dashIdx = iconName.lastIndexOf('-');
      const suffix = dashIdx >= 0 ? iconName.slice(dashIdx + 1) : '';
      const tone = hasBadgePart ? (badgeTones.get(suffix) ?? undefined) : undefined;

      const baseMarkup = duoMod.duoMarkup(def).replace(/__K__/g, 'ref');
      const ic = duoMod.duo(def.name, baseMarkup, def.moves, def.ms, tone);
      const attrsByKey = duoMod.duoPose(ic, t);
      const animAttrStripRe = /\s+(?:transform|opacity|stroke-dasharray|stroke-opacity)="[^"]*"/g;
      const patchedMarkup = baseMarkup.replace(/<g\s+data-l="([^"]+)"([^>]*)>/g, (full, key, restAttrs) => {
        const updated = attrsByKey[key];
        if (!updated) return full;
        const cleaned = restAttrs.replace(animAttrStripRe, '');
        let injected = '';
        for (const [attr, val] of Object.entries(updated)) {
          injected += ` ${attr}="${val}"`;
        }
        return `<g data-l="${key}"${cleaned}${injected}>`;
      });

      const rawSvg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${duoMod.DUO_VIEWBOX}" width="${size}" height="${size}" fill="none">${patchedMarkup}</svg>`;
      const resolvedBadgeHex = badgeColor === 'semantic'
        ? (tone || color)
        : (badgeColor || null);
      const resolvedSvg = resolvePathLengthDash(resolveSvgCssColors(rawSvg, { color, badgeColor: resolvedBadgeHex }));
      const resvg = new Resvg(resolvedSvg, {
        fitTo: { mode: 'width', value: size },
        background: 'rgba(0, 0, 0, 0)',
        shapeRendering: 2,
        font: { loadSystemFonts: false },
      });
      return { pngBuffer: resvg.render().asPng(), svg: resolvedSvg };
    },
  };
}
