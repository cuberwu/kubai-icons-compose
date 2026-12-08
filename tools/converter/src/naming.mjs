// Deterministic naming helpers for mapping upstream kebab-case icon names to Kotlin top-level properties.

const KOTLIN_HARD_KEYWORDS = new Set([
  'as', 'break', 'class', 'continue', 'do', 'else', 'false', 'for', 'fun',
  'if', 'in', 'interface', 'is', 'null', 'object', 'package', 'return',
  'super', 'this', 'throw', 'true', 'try', 'typealias', 'typeof', 'val',
  'var', 'when', 'while',
]);

/** Deterministic ASCII code-point comparator (locale-independent). */
export function asciiCompare(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

/**
 * Converts an upstream kebab-case icon name (e.g. `bell-plus`, `printer-3d`)
 * to its PascalCase Kotlin top-level property name (`BellPlus`, `Printer3d`).
 * Matches upstream JS/React exported symbol casing.
 */
export function toPascalCase(name) {
  if (typeof name !== 'string' || !name.length) {
    throw new Error(`Invalid icon name: ${JSON.stringify(name)}`);
  }
  const pascal = name
    .split('-')
    .map((part) => (part ? part[0].toUpperCase() + part.slice(1) : ''))
    .join('');
  if (!/^[A-Z][A-Za-z0-9]*$/.test(pascal)) {
    throw new Error(`Icon name '${name}' produced invalid Kotlin identifier '${pascal}'`);
  }
  if (KOTLIN_HARD_KEYWORDS.has(pascal)) {
    throw new Error(`Icon name '${name}' collided with Kotlin keyword '${pascal}'`);
  }
  return pascal;
}

/** Backing-field identifier for lazy-initialized top-level property. */
export function toBackingFieldName(pascalName) {
  return '_' + pascalName[0].toLowerCase() + pascalName.slice(1);
}

/** Canonical Kotlin Float literal with `-0` normalized to `0f`. */
export function formatKotlinFloat(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) {
    throw new Error(`Non-finite float value: ${value}`);
  }
  const normalized = Object.is(num, -0) || num === 0 ? 0 : num;
  let str = String(normalized);
  if (!str.includes('.') && !str.includes('e') && !str.includes('E')) {
    return `${str}f`;
  }
  return `${str}f`;
}

/** Escapes a string for a Kotlin double-quoted string literal. */
export function kotlinString(value) {
  return '"' + String(value)
    .replace(/\\/g, '\\\\')
    .replace(/"/g, '\\"')
    .replace(/\$/g, '\\$')
    .replace(/\n/g, '\\n')
    .replace(/\r/g, '\\r')
    .replace(/\t/g, '\\t') + '"';
}

/** Converts `#RRGGBB` hex string to a Kotlin ARGB Long literal (`0xFFRRGGBBL`). */
export function hexToKotlinArgbLong(hex) {
  const m = /^#([0-9a-fA-F]{6})$/.exec(String(hex).trim());
  if (!m) {
    throw new Error(`Expected #RRGGBB hex color, got: ${JSON.stringify(hex)}`);
  }
  return `0xFF${m[1].toUpperCase()}L`;
}
