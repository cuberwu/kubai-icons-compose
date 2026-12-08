import { readFileSync, writeFileSync } from 'node:fs';

const upstream = JSON.parse(readFileSync('upstream/kubai-icons/packages/core/package.json', 'utf8'));
const properties = readFileSync('gradle.properties', 'utf8');
const current = /^kubaiIconsVersion=(\S+)$/m.exec(properties)?.[1];
if (!current || !/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/.test(upstream.version)) {
  throw new Error('Expected release versions in gradle.properties and upstream packages/core/package.json');
}

if (upstream.version !== current) {
  writeFileSync('gradle.properties', properties.replace(`kubaiIconsVersion=${current}`, `kubaiIconsVersion=${upstream.version}`));
  for (const file of ['README.md', 'README.zh-CN.md']) {
    const readme = readFileSync(file, 'utf8');
    const updated = readme
      .replaceAll(`\`${current}\``, `\`${upstream.version}\``)
      .replaceAll(`:${current}\``, `:${upstream.version}\``)
      .replaceAll(`:${current}"`, `:${upstream.version}"`)
      .replaceAll(`kubai-icons = "${current}"`, `kubai-icons = "${upstream.version}"`);
    writeFileSync(file, updated);
  }
  console.log(`Updated Compose release version from ${current} to ${upstream.version}`);
}
