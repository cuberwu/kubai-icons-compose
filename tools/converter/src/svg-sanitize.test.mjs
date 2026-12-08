import assert from 'node:assert/strict';
import { stripSvgFilters, stripFilterFields, containsSvgFilter } from './svg-sanitize.mjs';

const withFilters = `<defs><linearGradient id="g1"><stop offset="0" stop-color="#fff"/></linearGradient>`
  + `<filter id="sh-k" x="-40%" y="-40%" width="180%" height="190%"><feGaussianBlur stdDeviation="2"/></filter>`
  + `<filter id="hi-k"/></defs>`
  + `<g filter="url(#sh-k)"><g filter="url(#hi-k)"><path d="M0 0L10 10" fill="url(#g1)" style="filter:drop-shadow(0 2px 2px #000);opacity:0.5"/></g></g>`;

const cleaned = stripSvgFilters(withFilters);
assert.equal(containsSvgFilter(cleaned), false, `Filter remained in sanitized SVG: ${cleaned}`);
assert.ok(cleaned.includes('linearGradient'), 'Linear gradient must be preserved');
assert.ok(cleaned.includes('opacity:0.5'), 'Non-filter styles must be preserved');

const obj = stripFilterFields({
  name: 'test',
  filter: 'url(#sh-k)',
  layers: [{ n: 0, d: 'M0 0H10', filter: 'blur(2px)' }],
});
assert.equal('filter' in obj, false);
assert.equal('filter' in obj.layers[0], false);
console.log('svg-sanitize tests passed');
