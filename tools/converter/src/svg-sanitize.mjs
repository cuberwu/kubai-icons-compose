// SVG filter sanitizer enforcing R7 / A24:
// Upstream layered markup uses <filter> definitions and filter="..." attributes for
// drop shadow and inner highlight. Per D6/R7/A24, the converter ignores all filter
// attributes and filter definitions so generated icon data never carries filters.

/**
 * Strips all `<filter>...</filter>` elements, self-closing `<filter .../>` elements,
 * `filter="..."` attributes, and CSS `filter:...` declarations from SVG markup.
 */
export function stripSvgFilters(svgMarkup) {
  if (typeof svgMarkup !== 'string') return '';
  let out = svgMarkup;
  // Remove paired <filter ...>...</filter> blocks (case-insensitive, multiline).
  out = out.replace(/<filter\b[^>]*>[\s\S]*?<\/filter>/gi, '');
  // Remove self-closing <filter .../> tags.
  out = out.replace(/<filter\b[^>]*\/>/gi, '');
  // Remove filter="..." or filter='...' attributes.
  out = out.replace(/\s+filter\s*=\s*(?:"[^"]*"|'[^']*')/gi, '');
  // Remove CSS filter:... declarations inside style="..." attributes.
  out = out.replace(/style\s*=\s*"([^"]*)"/gi, (_m, body) => {
    const cleaned = body
      .split(';')
      .map((decl) => decl.trim())
      .filter((decl) => decl && !/^filter\s*:/i.test(decl))
      .join(';');
    return cleaned ? `style="${cleaned}"` : '';
  });
  return out;
}

/**
 * Recursively strips any `filter` property from parsed JSON/object icon structures.
 */
export function stripFilterFields(value) {
  if (Array.isArray(value)) return value.map(stripFilterFields);
  if (value && typeof value === 'object') {
    const out = {};
    for (const key of Object.keys(value)) {
      if (key.toLowerCase() === 'filter' || key.toLowerCase() === 'filters') continue;
      out[key] = stripFilterFields(value[key]);
    }
    return out;
  }
  return value;
}

/**
 * Returns true if the given SVG or serialized data string contains any filter tags or attributes.
 */
export function containsSvgFilter(text) {
  if (typeof text !== 'string') return false;
  return /<filter\b/i.test(text) || /\bfilter\s*=\s*["']/i.test(text) || /feGaussianBlur|feDropShadow/i.test(text);
}
