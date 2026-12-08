#!/usr/bin/env node
// Acceptance check A7:
// Builds `:r8-check:assembleRelease` via `-Pkubai.includeR8Check=true` (an R8-minified Android release APK
// from `tools/checks/fixtures/r8-minimal` depending on ALL FOUR Kubai modules while referencing ONLY 3 icons:
// layered Folder, duotone Bell, line Search) and verifies:
// 1. R8 `mapping.txt` references ONLY those 3 icon classes (0 of the other 5,342 icons).
// 2. Direct binary inspection of ALL `classes*.dex` inside the release APK confirms:
//    - The 3 referenced icons' names & geometry payloads ARE genuinely compiled into the APK's DEX.
//    - ZERO of the other 5,342 unreferenced icons' classes, unique encoded layered payloads,
//      unique duotone/line SVG path strings, or compound kebab-case icon names appear in ANY DEX!

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { REPO_ROOT, walkFiles } from './common.mjs';

const REFERENCED_ICONS = {
  layered: { name: 'folder', pascal: 'Folder', ktClass: 'io.github.cuberwu.kubai.icons.layered.FolderKt' },
  duotone: { name: 'bell', pascal: 'Bell', ktClass: 'io.github.cuberwu.kubai.icons.duotone.BellKt' },
  line: { name: 'search', pascal: 'Search', ktClass: 'io.github.cuberwu.kubai.icons.line.SearchKt' },
};

// ---------- Pure-Node ZIP reader (extracts all classes*.dex from APK) ----------

function extractZipEntries(zipBuf, filterFn) {
  // Locate End of Central Directory (EOCD) signature 0x06054b50
  let eocdOffset = -1;
  const minOffset = Math.max(0, zipBuf.length - 65557);
  for (let i = zipBuf.length - 22; i >= minOffset; i--) {
    if (zipBuf.readUInt32LE(i) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset < 0) throw new Error('Invalid APK/ZIP: EOCD signature not found');

  const totalEntries = zipBuf.readUInt16LE(eocdOffset + 10);
  const cdOffset = zipBuf.readUInt32LE(eocdOffset + 16);

  const entries = [];
  let pos = cdOffset;
  for (let idx = 0; idx < totalEntries; idx++) {
    if (zipBuf.readUInt32LE(pos) !== 0x02014b50) {
      throw new Error(`Invalid ZIP central directory entry at offset ${pos}`);
    }
    const method = zipBuf.readUInt16LE(pos + 10);
    const compSize = zipBuf.readUInt32LE(pos + 20);
    const nameLen = zipBuf.readUInt16LE(pos + 28);
    const extraLen = zipBuf.readUInt16LE(pos + 30);
    const commentLen = zipBuf.readUInt16LE(pos + 32);
    const localHeaderOffset = zipBuf.readUInt32LE(pos + 42);
    const name = zipBuf.toString('utf8', pos + 46, pos + 46 + nameLen);
    pos += 46 + nameLen + extraLen + commentLen;

    if (!filterFn(name)) continue;

    if (zipBuf.readUInt32LE(localHeaderOffset) !== 0x04034b50) {
      throw new Error(`Invalid ZIP local header for ${name}`);
    }
    const localNameLen = zipBuf.readUInt16LE(localHeaderOffset + 26);
    const localExtraLen = zipBuf.readUInt16LE(localHeaderOffset + 28);
    const dataStart = localHeaderOffset + 30 + localNameLen + localExtraLen;
    const raw = zipBuf.subarray(dataStart, dataStart + compSize);
    let data;
    if (method === 0) {
      data = Buffer.from(raw);
    } else if (method === 8) {
      data = zlib.inflateRawSync(raw);
    } else {
      throw new Error(`Unsupported ZIP compression method ${method} for ${name}`);
    }
    entries.push({ name, data });
  }
  return entries;
}

// ---------- Pure-Node DEX binary parser (extracts ALL strings & class descriptors) ----------

function readUleb128(buf, offset) {
  let result = 0;
  let shift = 0;
  let pos = offset;
  while (true) {
    const b = buf[pos++];
    result |= (b & 0x7f) << shift;
    if ((b & 0x80) === 0) break;
    shift += 7;
  }
  return { value: result, nextOffset: pos };
}

function parseDex(dexBuf) {
  const magic = dexBuf.toString('ascii', 0, 8);
  if (!magic.startsWith('dex\n')) {
    throw new Error(`Invalid DEX magic: ${JSON.stringify(magic)}`);
  }
  const stringIdsSize = dexBuf.readUInt32LE(56);
  const stringIdsOff = dexBuf.readUInt32LE(60);
  const typeIdsSize = dexBuf.readUInt32LE(64);
  const typeIdsOff = dexBuf.readUInt32LE(68);
  const classDefsSize = dexBuf.readUInt32LE(96);
  const classDefsOff = dexBuf.readUInt32LE(100);

  const strings = new Array(stringIdsSize);
  for (let i = 0; i < stringIdsSize; i++) {
    const dataOff = dexBuf.readUInt32LE(stringIdsOff + i * 4);
    const { nextOffset } = readUleb128(dexBuf, dataOff);
    let end = nextOffset;
    while (end < dexBuf.length && dexBuf[end] !== 0) end++;
    strings[i] = dexBuf.toString('utf8', nextOffset, end);
  }

  const typeDescriptors = new Array(typeIdsSize);
  for (let i = 0; i < typeIdsSize; i++) {
    const strIdx = dexBuf.readUInt32LE(typeIdsOff + i * 4);
    typeDescriptors[i] = strings[strIdx];
  }

  const classDescriptors = new Array(classDefsSize);
  for (let i = 0; i < classDefsSize; i++) {
    const typeIdx = dexBuf.readUInt32LE(classDefsOff + i * 32);
    classDescriptors[i] = typeDescriptors[typeIdx];
  }

  return { strings, typeDescriptors, classDescriptors };
}

// ---------- Icon fingerprint extraction from generated Kotlin modules ----------

function extractLayeredPayload(ktText) {
  // First string argument of decodeLayeredBody("...", "...") is the unique structural & track header string.
  const m = /decodeLayeredBody\(\s*"([^"]+)"/.exec(ktText);
  return m ? m[1] : null;
}

function extractSvgPaths(ktText) {
  const paths = [];
  const re = /\bd\s*=\s*"([^"]+)"/g;
  let m;
  while ((m = re.exec(ktText))) {
    paths.push(m[1]);
  }
  return paths;
}

function buildMinimalReleaseApk(repoRoot) {
  const isWin = process.platform === 'win32';
  const gradleScript = path.join(repoRoot, isWin ? 'gradlew.bat' : 'gradlew');
  const cmd = isWin ? 'cmd.exe' : gradleScript;
  const args = ['-Pkubai.includeR8Check=true', ':r8-check:assembleRelease', '--console=plain'];
  const finalArgs = isWin ? ['/c', gradleScript, ...args] : args;
  execFileSync(cmd, finalArgs, { cwd: repoRoot, stdio: 'inherit' });
}

export function checkA7(repoRoot = REPO_ROOT, { skipBuild = false } = {}) {
  const errors = [];
  if (!skipBuild) {
    console.log('[A7] Building :r8-check:assembleRelease (R8 minified 3-icon APK)...');
    buildMinimalReleaseApk(repoRoot);
  }

  const fixtureRoot = path.join(repoRoot, 'tools', 'checks', 'fixtures', 'r8-minimal');
  const apkDir = path.join(fixtureRoot, 'build', 'outputs', 'apk', 'release');
  if (!fs.existsSync(apkDir)) {
    throw new Error(`Minimal release APK directory not found: ${apkDir}`);
  }
  const apkFiles = fs.readdirSync(apkDir).filter((f) => f.endsWith('.apk'));
  if (apkFiles.length === 0) {
    throw new Error(`No APK found in ${apkDir}`);
  }
  const apkPath = path.join(apkDir, apkFiles[0]);
  const apkBuf = fs.readFileSync(apkPath);

  const mappingPath = path.join(fixtureRoot, 'build', 'outputs', 'mapping', 'release', 'mapping.txt');
  if (!fs.existsSync(mappingPath)) {
    errors.push(`[A7] R8 mapping file missing (isMinifyEnabled may be off): ${mappingPath}`);
  }

  // 1. Verify R8 mapping.txt contains ONLY the 3 referenced icon classes from layered/duotone/line
  const keptIconClassesInMapping = new Set();
  if (fs.existsSync(mappingPath)) {
    const mappingText = fs.readFileSync(mappingPath, 'utf8');
    const re = /\bio\.github\.cuberwu\.kubai\.icons\.(layered|duotone|line)\.([A-Za-z0-9_]+)\b/g;
    let m;
    while ((m = re.exec(mappingText))) {
      keptIconClassesInMapping.add(`io.github.cuberwu.kubai.icons.${m[1]}.${m[2]}`);
    }
  }

  const expectedIconClasses = new Set(Object.values(REFERENCED_ICONS).map((x) => x.ktClass));
  for (const expected of expectedIconClasses) {
    if (!keptIconClassesInMapping.has(expected)) {
      errors.push(`[A7] Expected referenced icon class missing from R8 mapping: ${expected}`);
    }
  }
  const leakedMappingClasses = [...keptIconClassesInMapping].filter((c) => !expectedIconClasses.has(c));
  if (leakedMappingClasses.length > 0) {
    errors.push(`[A7] Unreferenced icon classes kept in R8 mapping (${leakedMappingClasses.length}): ${leakedMappingClasses.slice(0, 10).join(', ')}`);
  }

  // 2. Parse ALL classes*.dex inside the release APK
  const dexEntries = extractZipEntries(apkBuf, (name) => /^classes\d*\.dex$/.test(name));
  if (dexEntries.length === 0) {
    throw new Error(`No classes*.dex found inside ${apkPath}`);
  }

  const allDexStrings = new Set();
  const allDexClasses = new Set();
  let totalDexBytes = 0;

  for (const entry of dexEntries) {
    totalDexBytes += entry.data.length;
    const parsed = parseDex(entry.data);
    for (const s of parsed.strings) allDexStrings.add(s);
    for (const c of parsed.classDescriptors) allDexClasses.add(c);
  }

  // Verify no unreferenced icon or catalog class descriptor exists directly in DEX
  const leakedDexClassDescs = [...allDexClasses].filter((desc) =>
    /^Lio\/github\/cuberwu\/kubai\/icons\/(layered|duotone|line)\//.test(desc) &&
    !desc.endsWith('/FolderKt;') &&
    !desc.endsWith('/BellKt;') &&
    !desc.endsWith('/SearchKt;'),
  );
  if (leakedDexClassDescs.length > 0) {
    errors.push(`[A7] Unreferenced icon or catalog class descriptors in DEX: ${leakedDexClassDescs.slice(0, 10).join(', ')}`);
  }
  const leakedCatalogNames = ['KubaiLayeredCatalog', 'KubaiDuotoneCatalog', 'KubaiLineCatalog']
    .filter((name) => [...allDexClasses].some((desc) => desc.includes(name)) || [...keptIconClassesInMapping].some((c) => c.includes(name)));
  if (leakedCatalogNames.length > 0) {
    errors.push(`[A7] Unreferenced full catalog classes were NOT stripped by R8: ${leakedCatalogNames.join(', ')}`);
  }

  // 3. Collect fingerprints from all 3 referenced icons AND all 5,342 unreferenced icons
  const refLayeredKt = fs.readFileSync(
    path.join(repoRoot, 'kubai-icons-layered', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'layered', 'generated', `${REFERENCED_ICONS.layered.pascal}.kt`),
    'utf8',
  );
  const refDuotoneKt = fs.readFileSync(
    path.join(repoRoot, 'kubai-icons-duotone', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'duotone', 'generated', `${REFERENCED_ICONS.duotone.pascal}.kt`),
    'utf8',
  );
  const refLineKt = fs.readFileSync(
    path.join(repoRoot, 'kubai-icons-line', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'line', 'generated', `${REFERENCED_ICONS.line.pascal}.kt`),
    'utf8',
  );

  const refLayeredPayload = extractLayeredPayload(refLayeredKt);
  const refDuotonePaths = new Set(extractSvgPaths(refDuotoneKt));
  const refLinePaths = new Set(extractSvgPaths(refLineKt));

  // Positive assertions: the 3 referenced icons MUST genuinely be present in the APK's DEX!
  if (!allDexStrings.has('folder') || !refLayeredPayload || !allDexStrings.has(refLayeredPayload)) {
    errors.push('[A7] Referenced layered icon `Folder` payload/name NOT found in release APK DEX');
  }
  if (!allDexStrings.has('bell') || ![...refDuotonePaths].some((p) => allDexStrings.has(p))) {
    errors.push('[A7] Referenced duotone icon `Bell` path/name NOT found in release APK DEX');
  }
  if (!allDexStrings.has('search') || ![...refLinePaths].some((p) => allDexStrings.has(p))) {
    errors.push('[A7] Referenced line icon `Search` path/name NOT found in release APK DEX');
  }

  // Negative assertions across ALL 5,342 unreferenced icons in the 3 data modules!
  let unreferencedChecked = { layered: 0, duotone: 0, line: 0 };
  const leakedByPayload = [];

  // 3a. Layered (3,104 unreferenced icons)
  const layeredDir = path.join(repoRoot, 'kubai-icons-layered', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'layered', 'generated');
  for (const file of walkFiles(layeredDir).filter((f) => f.endsWith('.kt'))) {
    const base = path.basename(file, '.kt');
    if (base === REFERENCED_ICONS.layered.pascal) continue;
    unreferencedChecked.layered++;
    const payload = extractLayeredPayload(fs.readFileSync(file, 'utf8'));
    if (payload && payload !== refLayeredPayload && allDexStrings.has(payload)) {
      leakedByPayload.push(`layered:${base}`);
    }
  }

  // 3b. Duotone (801 unreferenced icons)
  const duotoneDir = path.join(repoRoot, 'kubai-icons-duotone', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'duotone', 'generated');
  for (const file of walkFiles(duotoneDir).filter((f) => f.endsWith('.kt'))) {
    const base = path.basename(file, '.kt');
    if (base === REFERENCED_ICONS.duotone.pascal) continue;
    unreferencedChecked.duotone++;
    const paths = extractSvgPaths(fs.readFileSync(file, 'utf8'));
    const uniqueHit = paths.find((p) => p.length >= 16 && !refDuotonePaths.has(p) && !refLinePaths.has(p) && allDexStrings.has(p));
    if (uniqueHit) {
      leakedByPayload.push(`duotone:${base}`);
    }
  }

  // 3c. Line (1,437 unreferenced icons)
  const lineDir = path.join(repoRoot, 'kubai-icons-line', 'src', 'commonMain', 'kotlin', 'io', 'github', 'cuberwu', 'kubai', 'icons', 'line', 'generated');
  for (const file of walkFiles(lineDir).filter((f) => f.endsWith('.kt'))) {
    const base = path.basename(file, '.kt');
    if (base === REFERENCED_ICONS.line.pascal) continue;
    unreferencedChecked.line++;
    const paths = extractSvgPaths(fs.readFileSync(file, 'utf8'));
    const uniqueHit = paths.find((p) => p.length >= 16 && !refLinePaths.has(p) && !refDuotonePaths.has(p) && allDexStrings.has(p));
    if (uniqueHit) {
      leakedByPayload.push(`line:${base}`);
    }
  }

  if (leakedByPayload.length > 0) {
    errors.push(`[A7] Unreferenced icon geometry payloads leaked into release DEX (${leakedByPayload.length}): ${leakedByPayload.slice(0, 15).join(', ')}`);
  }

  // 3d. Also check compound kebab-case icon names across all 3 manifests
  const compoundNamesChecked = new Set();
  const leakedCompoundNames = [];
  for (const style of ['layered', 'duotone', 'line']) {
    const manifest = JSON.parse(fs.readFileSync(path.join(repoRoot, 'tools', 'converter', 'manifests', `${style}.json`), 'utf8'));
    for (const name of manifest.names) {
      if (!name.includes('-')) continue;
      if (compoundNamesChecked.has(name)) continue;
      compoundNamesChecked.add(name);
      if (allDexStrings.has(name)) {
        leakedCompoundNames.push(name);
      }
    }
  }
  if (leakedCompoundNames.length > 0) {
    errors.push(`[A7] Unreferenced compound icon name strings found in DEX: ${leakedCompoundNames.slice(0, 15).join(', ')}`);
  }

  const totalUnreferencedChecked = unreferencedChecked.layered + unreferencedChecked.duotone + unreferencedChecked.line;
  return {
    id: 'A7',
    passed: errors.length === 0,
    stats: {
      apkFile: path.relative(repoRoot, apkPath).replace(/\\/g, '/'),
      apkBytes: apkBuf.length,
      dexFileCount: dexEntries.length,
      totalDexBytes,
      totalDexClasses: allDexClasses.size,
      totalDexStrings: allDexStrings.size,
      keptIconClassesInMapping: [...keptIconClassesInMapping].sort(),
      referencedIconsVerifiedInDex: ['layered:Folder', 'duotone:Bell', 'line:Search'],
      unreferencedIconsChecked: totalUnreferencedChecked,
      unreferencedBreakdown: unreferencedChecked,
      compoundNamesChecked: compoundNamesChecked.size,
      leakedIconCount: leakedByPayload.length + leakedMappingClasses.length + leakedDexClassDescs.length,
    },
    errors,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('check-a7-tree-shaking.mjs')) {
  const skipBuild = process.argv.includes('--skip-build');
  const res = checkA7(REPO_ROOT, { skipBuild });
  console.log(JSON.stringify(res, null, 2));
  process.exit(res.passed ? 0 : 1);
}
