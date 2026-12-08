#!/usr/bin/env node
// Deterministic Public API snapshot extractor & Gate 4 breaking-change detector (R15, A23).
//
// Extracts:
//   1. All public Kotlin declarations (classes, interfaces, objects, enums, constructors,
//      properties, functions, parameters, types, return types, @Composable markers)
//      from `kubai-icons-core/src/commonMain/kotlin`.
//   2. All public top-level icon properties (`val <Pascal>: KubaiIconData` + upstream icon name)
//      across `kubai-icons-layered`, `kubai-icons-duotone`, and `kubai-icons-line`.
//
// Gate 4 rule (R15):
//   - Only additive public API changes are allowed (new icon properties, new public symbols).
//   - Any removal or modification of an existing icon name, public symbol, parameter name/type,
//     return type, property type, or enum entry FAILS Gate 4 with a clear human-readable reason.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');

const DATA_STYLES = ['layered', 'duotone', 'line'];

function asciiCompare(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

function walkKtFiles(dir) {
  const out = [];
  if (!fs.existsSync(dir)) return out;
  const entries = fs.readdirSync(dir, { withFileTypes: true }).sort((a, b) => asciiCompare(a.name, b.name));
  for (const e of entries) {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) out.push(...walkKtFiles(full));
    else if (e.isFile() && e.name.endsWith('.kt')) out.push(full);
  }
  return out;
}

function stripKotlinComments(src) {
  let out = '';
  let i = 0;
  let inString = false;
  let inRawString = false;
  let inChar = false;
  while (i < src.length) {
    if (inRawString) {
      if (src.startsWith('"""', i)) {
        inRawString = false;
        out += '"""';
        i += 3;
      } else {
        out += src[i++];
      }
      continue;
    }
    if (inString) {
      if (src[i] === '\\' && i + 1 < src.length) {
        out += src[i] + src[i + 1];
        i += 2;
      } else if (src[i] === '"') {
        inString = false;
        out += '"';
        i++;
      } else {
        out += src[i++];
      }
      continue;
    }
    if (inChar) {
      if (src[i] === '\\' && i + 1 < src.length) {
        out += src[i] + src[i + 1];
        i += 2;
      } else if (src[i] === "'") {
        inChar = false;
        out += "'";
        i++;
      } else {
        out += src[i++];
      }
      continue;
    }
    if (src.startsWith('"""', i)) {
      inRawString = true;
      out += '"""';
      i += 3;
    } else if (src[i] === '"') {
      inString = true;
      out += '"';
      i++;
    } else if (src[i] === "'") {
      inChar = true;
      out += "'";
      i++;
    } else if (src.startsWith('//', i)) {
      while (i < src.length && src[i] !== '\n') i++;
    } else if (src.startsWith('/*', i)) {
      let depth = 1;
      i += 2;
      while (i < src.length && depth > 0) {
        if (src.startsWith('/*', i)) { depth++; i += 2; }
        else if (src.startsWith('*/', i)) { depth--; i += 2; }
        else {
          if (src[i] === '\n') out += '\n';
          i++;
        }
      }
    } else {
      out += src[i++];
    }
  }
  return out;
}

function normalizeWs(s) {
  return s.replace(/\s+/g, ' ').trim();
}

function skipWhitespace(src, pos) {
  while (pos < src.length && /\s/.test(src[pos])) pos++;
  return pos;
}

function findMatchingDelim(src, openPos, openCh, closeCh) {
  let depth = 0;
  let i = openPos;
  let inStr = false;
  let inRaw = false;
  let inChar = false;
  while (i < src.length) {
    if (inRaw) {
      if (src.startsWith('"""', i)) { inRaw = false; i += 3; }
      else i++;
      continue;
    }
    if (inStr) {
      if (src[i] === '\\') i += 2;
      else if (src[i] === '"') { inStr = false; i++; }
      else i++;
      continue;
    }
    if (inChar) {
      if (src[i] === '\\') i += 2;
      else if (src[i] === "'") { inChar = false; i++; }
      else i++;
      continue;
    }
    if (src.startsWith('"""', i)) { inRaw = true; i += 3; continue; }
    if (src[i] === '"') { inStr = true; i++; continue; }
    if (src[i] === "'") { inChar = true; i++; continue; }

    if (src[i] === openCh) depth++;
    else if (src[i] === closeCh) {
      depth--;
      if (depth === 0) return i;
    }
    i++;
  }
  return src.length - 1;
}

function splitTopLevel(str, delimiter = ',') {
  const parts = [];
  let cur = '';
  let paren = 0;
  let angle = 0;
  let brace = 0;
  let bracket = 0;
  let inStr = false;
  for (let i = 0; i < str.length; i++) {
    const ch = str[i];
    if (inStr) {
      cur += ch;
      if (ch === '\\' && i + 1 < str.length) { cur += str[++i]; }
      else if (ch === '"') inStr = false;
      continue;
    }
    if (ch === '"') { inStr = true; cur += ch; continue; }
    if (ch === '(') paren++;
    else if (ch === ')') paren--;
    else if (ch === '<') angle++;
    else if (ch === '>') { if (angle > 0) angle--; }
    else if (ch === '{') brace++;
    else if (ch === '}') brace--;
    else if (ch === '[') bracket++;
    else if (ch === ']') bracket--;

    if (ch === delimiter && paren === 0 && angle === 0 && brace === 0 && bracket === 0) {
      if (cur.trim()) parts.push(cur.trim());
      cur = '';
    } else {
      cur += ch;
    }
  }
  if (cur.trim()) parts.push(cur.trim());
  return parts;
}

function findTopLevelChar(str, targetChars, start = 0) {
  let paren = 0;
  let angle = 0;
  let brace = 0;
  let bracket = 0;
  let inStr = false;
  for (let i = start; i < str.length; i++) {
    const ch = str[i];
    if (inStr) {
      if (ch === '\\') i++;
      else if (ch === '"') inStr = false;
      continue;
    }
    if (ch === '"') { inStr = true; continue; }
    if (ch === '(') paren++;
    else if (ch === ')') paren--;
    else if (ch === '<') angle++;
    else if (ch === '>') { if (angle > 0) angle--; }
    else if (ch === '{') brace++;
    else if (ch === '}') brace--;
    else if (ch === '[') bracket++;
    else if (ch === ']') bracket--;
    if (paren === 0 && angle === 0 && brace === 0 && bracket === 0 && targetChars.includes(ch)) {
      return i;
    }
  }
  return -1;
}

function parseParamList(rawBlock, { allowValVar = false } = {}) {
  const items = splitTopLevel(rawBlock, ',');
  return items.map((raw) => {
    let s = normalizeWs(raw);
    // Strip leading annotations like @Composable
    s = s.replace(/^(?:@[A-Za-z_][A-Za-z0-9_]*(?:\([^)]*\))?\s+)+/, '');
    let valOrVar = null;
    let visibility = 'public';
    let isOverride = false;
    let isVararg = false;

    const tokens = [];
    let rest = s;
    while (true) {
      const m = /^(public|internal|private|protected|override|vararg|crossinline|noinline|val|var)\b\s*/.exec(rest);
      if (!m) break;
      const kw = m[1];
      if (kw === 'public' || kw === 'internal' || kw === 'private' || kw === 'protected') visibility = kw;
      else if (kw === 'override') isOverride = true;
      else if (kw === 'vararg') isVararg = true;
      else if (kw === 'val' || kw === 'var') valOrVar = kw;
      else tokens.push(kw);
      rest = rest.slice(m[0].length);
    }

    const eqIdx = findTopLevelChar(rest, ['=']);
    const hasDefault = eqIdx >= 0;
    const beforeEq = (hasDefault ? rest.slice(0, eqIdx) : rest).trim();
    const colonIdx = findTopLevelChar(beforeEq, [':']);
    const name = colonIdx >= 0 ? beforeEq.slice(0, colonIdx).trim() : beforeEq;
    const type = colonIdx >= 0 ? normalizeWs(beforeEq.slice(colonIdx + 1)) : '<unknown>';

    const out = { name, type, hasDefault };
    if (isVararg) out.vararg = true;
    if (allowValVar) {
      out.visibility = visibility;
      if (valOrVar) out.valOrVar = valOrVar;
      if (isOverride) out.override = true;
    }
    return out;
  });
}

function consumeEndOfExpression(src, start) {
  // Advances past a single-expression body (`= expr`) or property initializer up to the next declaration boundary.
  let i = start;
  let paren = 0;
  let brace = 0;
  let bracket = 0;
  let inStr = false;
  let inRaw = false;
  let inChar = false;

  while (i < src.length) {
    if (inRaw) {
      if (src.startsWith('"""', i)) { inRaw = false; i += 3; }
      else i++;
      continue;
    }
    if (inStr) {
      if (src[i] === '\\') i += 2;
      else if (src[i] === '"') { inStr = false; i++; }
      else i++;
      continue;
    }
    if (inChar) {
      if (src[i] === '\\') i += 2;
      else if (src[i] === "'") { inChar = false; i++; }
      else i++;
      continue;
    }
    if (src.startsWith('"""', i)) { inRaw = true; i += 3; continue; }
    if (src[i] === '"') { inStr = true; i++; continue; }
    if (src[i] === "'") { inChar = true; i++; continue; }

    const ch = src[i];
    if (ch === '(') paren++;
    else if (ch === ')') paren--;
    else if (ch === '{') brace++;
    else if (ch === '}') {
      if (brace === 0 && paren === 0 && bracket === 0) return i;
      brace--;
    } else if (ch === '[') bracket++;
    else if (ch === ']') bracket--;
    else if (ch === ';' && paren === 0 && brace === 0 && bracket === 0) {
      return i + 1;
    } else if (ch === '\n' && paren === 0 && brace === 0 && bracket === 0) {
      // Check if next non-blank line starts a new declaration or annotation or accessor (`get()`/`set(`)
      let next = i + 1;
      while (next < src.length && (src[next] === ' ' || src[next] === '\t' || src[next] === '\r' || src[next] === '\n')) {
        next++;
      }
      if (next >= src.length || src[next] === '}') return next;
      const ahead = src.slice(next);
      if (/^(?:@[A-Za-z_]|(?:public|internal|private|protected|const|sealed|data|enum|value|expect|actual|abstract|open|override|suspend|inline|operator|infix|companion|fun|class|interface|object|val|var|typealias|init|constructor)\b)/.test(ahead)) {
        // Keep consuming property getter/setter right after property line
        if (/^(?:(?:private|internal|protected|public)\s+)?(?:get|set)\b/.test(ahead)) {
          i++;
          continue;
        }
        return next;
      }
    }
    i++;
  }
  return i;
}

function parseBlockDeclarations(src, ownerFqName, symbols, { isEnumBody = false } = {}) {
  let i = 0;

  // If this is an enum class body, collect enum entry names up to the first `;` (or end of body)
  if (isEnumBody) {
    const semiIdx = findTopLevelChar(src, [';']);
    const entriesRegion = semiIdx >= 0 ? src.slice(0, semiIdx) : src;
    const rawEntries = splitTopLevel(entriesRegion, ',');
    const enumEntries = [];
    for (const raw of rawEntries) {
      const cleaned = normalizeWs(raw.replace(/^(?:@[A-Za-z_][A-Za-z0-9_]*(?:\([^)]*\))?\s+)+/, ''));
      const em = /^([A-Za-z_][A-Za-z0-9_]*)/.exec(cleaned);
      if (em) enumEntries.push(em[1]);
    }
    if (semiIdx >= 0) {
      i = semiIdx + 1;
    } else {
      return { enumEntries };
    }
    parseBlockDeclarationsInner(src, i, ownerFqName, symbols);
    return { enumEntries };
  }

  parseBlockDeclarationsInner(src, 0, ownerFqName, symbols);
  return { enumEntries: null };
}

function parseBlockDeclarationsInner(src, startIdx, ownerFqName, symbols) {
  let i = startIdx;
  const MOD_WORDS = new Set([
    'public', 'internal', 'private', 'protected',
    'const', 'sealed', 'data', 'enum', 'value', 'expect', 'actual',
    'abstract', 'open', 'override', 'suspend', 'inline', 'operator', 'infix',
    'companion', 'lateinit', 'external', 'tailrec',
  ]);

  while (i < src.length) {
    i = skipWhitespace(src, i);
    if (i >= src.length) break;

    // Skip `package` and `import` statements
    if (src.startsWith('package ', i) || src.startsWith('import ', i)) {
      const nl = src.indexOf('\n', i);
      i = nl < 0 ? src.length : nl + 1;
      continue;
    }

    // Collect annotations
    const annotations = [];
    while (i < src.length && src[i] === '@') {
      const am = /^@([A-Za-z_][A-Za-z0-9_.:]*)/.exec(src.slice(i));
      if (!am) { i++; break; }
      annotations.push(am[1]);
      i += am[0].length;
      if (src[i] === '(') {
        const endP = findMatchingDelim(src, i, '(', ')');
        i = endP + 1;
      }
      i = skipWhitespace(src, i);
    }

    // Collect modifiers
    const modifiers = [];
    let visibility = 'public';
    while (i < src.length) {
      const wm = /^([A-Za-z_][A-Za-z0-9_]*)\b/.exec(src.slice(i));
      if (!wm) break;
      const w = wm[1];
      if (MOD_WORDS.has(w)) {
        if (w === 'public' || w === 'internal' || w === 'private' || w === 'protected') {
          visibility = w;
        } else {
          modifiers.push(w);
        }
        i += w.length;
        i = skipWhitespace(src, i);
      } else {
        break;
      }
    }

    const kwMatch = /^(fun\s+interface|class|interface|object|fun|val|var|typealias|init|constructor)\b/.exec(src.slice(i));
    if (!kwMatch) {
      // Unrecognized token (e.g. stray semicolon or accessor) -> advance past line/token
      const nl = src.indexOf('\n', i);
      i = nl < 0 ? src.length : nl + 1;
      continue;
    }

    const kw = normalizeWs(kwMatch[1]);
    i += kwMatch[0].length;
    i = skipWhitespace(src, i);

    if (kw === 'init') {
      if (src[i] === '{') i = findMatchingDelim(src, i, '{', '}') + 1;
      continue;
    }

    if (kw === 'constructor') {
      let params = [];
      if (src[i] === '(') {
        const endP = findMatchingDelim(src, i, '(', ')');
        params = parseParamList(src.slice(i + 1, endP));
        i = endP + 1;
      }
      // Skip optional `: this(...)` / `: super(...)` and optional body `{ ... }`
      i = skipWhitespace(src, i);
      if (src[i] === ':') {
        const braceIdx = src.indexOf('{', i);
        const nlIdx = src.indexOf('\n', i);
        if (braceIdx >= 0 && (nlIdx < 0 || braceIdx < nlIdx)) {
          i = findMatchingDelim(src, braceIdx, '{', '}') + 1;
        } else {
          i = nlIdx < 0 ? src.length : nlIdx + 1;
        }
      } else if (src[i] === '{') {
        i = findMatchingDelim(src, i, '{', '}') + 1;
      }
      if (visibility === 'public') {
        symbols.push({
          kind: 'constructor',
          owner: ownerFqName,
          name: 'constructor',
          params,
        });
      }
      continue;
    }

    if (kw === 'typealias') {
      const nameM = /^([A-Za-z_][A-Za-z0-9_]*)/.exec(src.slice(i));
      const name = nameM ? nameM[1] : '<unknown>';
      const nl = src.indexOf('\n', i);
      const line = src.slice(i, nl < 0 ? src.length : nl);
      const eq = line.indexOf('=');
      const target = eq >= 0 ? normalizeWs(line.slice(eq + 1)) : '';
      i = nl < 0 ? src.length : nl + 1;
      if (visibility === 'public') {
        symbols.push({ kind: 'typealias', owner: ownerFqName, name, target });
      }
      continue;
    }

    if (kw === 'class' || kw === 'interface' || kw === 'fun interface' || kw === 'object') {
      const isCompanion = modifiers.includes('companion') && kw === 'object';
      let name = isCompanion ? 'Companion' : null;
      const nameM = /^([A-Za-z_][A-Za-z0-9_]*)/.exec(src.slice(i));
      if (nameM && src[i] !== '{' && src[i] !== ':' && src[i] !== '(') {
        name = nameM[1];
        i += name.length;
        i = skipWhitespace(src, i);
      }

      // Optional type parameters <...>
      let typeParams = '';
      if (src[i] === '<') {
        const endA = findMatchingDelim(src, i, '<', '>');
        typeParams = normalizeWs(src.slice(i, endA + 1));
        i = skipWhitespace(src, endA + 1);
      }

      // Optional constructor visibility + `constructor` keyword
      let ctorVisibility = 'public';
      const ctorModM = /^(?:(public|internal|private|protected)\s+)?constructor\b/.exec(src.slice(i));
      if (ctorModM) {
        if (ctorModM[1]) ctorVisibility = ctorModM[1];
        i = skipWhitespace(src, i + ctorModM[0].length);
      }

      // Optional primary constructor (...)
      let primaryCtor = null;
      if (src[i] === '(') {
        const endP = findMatchingDelim(src, i, '(', ')');
        const parsedParams = parseParamList(src.slice(i + 1, endP), { allowValVar: true });
        if (ctorVisibility === 'public') {
          primaryCtor = parsedParams;
        }
        i = skipWhitespace(src, endP + 1);
      }

      // Optional supertypes `: Foo, Bar()`
      let supertypes = [];
      if (src[i] === ':') {
        i++;
        let superStart = i;
        let paren = 0;
        let angle = 0;
        while (i < src.length) {
          const ch = src[i];
          if (ch === '(') paren++;
          else if (ch === ')') paren--;
          else if (ch === '<') angle++;
          else if (ch === '>') { if (angle > 0) angle--; }
          else if (paren === 0 && angle === 0 && (ch === '{' || ch === '\n')) {
            // Check if supertype continues on next line or if it's a bodyless class/interface
            if (ch === '{') break;
            const restLine = src.slice(superStart, i).trim();
            if (restLine.endsWith(',')) { i++; continue; }
            break;
          }
          i++;
        }
        const rawSupers = src.slice(superStart, i).trim();
        supertypes = splitTopLevel(rawSupers, ',').map((s) => normalizeWs(s.replace(/\([^)]*\)$/, '')));
        i = skipWhitespace(src, i);
      }

      const fqName = `${ownerFqName}.${name}`;
      const isEnum = modifiers.includes('enum');
      let bodyText = null;
      if (src[i] === '{') {
        const endB = findMatchingDelim(src, i, '{', '}');
        bodyText = src.slice(i + 1, endB);
        i = endB + 1;
      }

      if (visibility === 'public') {
        const typeKind = [...modifiers.filter((m) => ['sealed', 'data', 'enum', 'value', 'abstract', 'open', 'companion'].includes(m)), kw].join(' ');
        let enumEntries = null;
        if (bodyText !== null) {
          const nested = parseBlockDeclarations(bodyText, fqName, symbols, { isEnumBody: isEnum });
          enumEntries = nested.enumEntries;
        }

        // Also record public val/var constructor properties clearly on the type record
        const entry = {
          kind: 'type',
          typeKind,
          owner: ownerFqName,
          name,
          fqName,
          typeParams: typeParams || undefined,
          supertypes,
          primaryCtor: primaryCtor
            ? primaryCtor.map((p) => ({
                name: p.name,
                type: p.type,
                hasDefault: p.hasDefault,
                ...(p.valOrVar ? { valOrVar: p.valOrVar } : {}),
                ...(p.visibility && p.visibility !== 'public' ? { visibility: p.visibility } : {}),
              }))
            : null,
          ...(enumEntries ? { enumEntries } : {}),
        };
        symbols.push(entry);
      }
      continue;
    }

    if (kw === 'fun') {
      // Optional type params <...>
      let typeParams = '';
      if (src[i] === '<') {
        const endA = findMatchingDelim(src, i, '<', '>');
        typeParams = normalizeWs(src.slice(i, endA + 1));
        i = skipWhitespace(src, endA + 1);
      }

      // Parse receiver.name or name up to '('
      const parenIdx = src.indexOf('(', i);
      if (parenIdx < 0) break;
      const head = normalizeWs(src.slice(i, parenIdx));
      let receiver = null;
      let name = head;
      const lastDot = head.lastIndexOf('.');
      if (lastDot >= 0) {
        receiver = head.slice(0, lastDot).trim();
        name = head.slice(lastDot + 1).trim();
      }

      const endP = findMatchingDelim(src, parenIdx, '(', ')');
      const params = parseParamList(src.slice(parenIdx + 1, endP));
      i = skipWhitespace(src, endP + 1);

      // Optional explicit return type `: Type`
      let returnType = 'Unit';
      if (src[i] === ':') {
        i = skipWhitespace(src, i + 1);
        const rtStart = i;
        let paren = 0;
        let angle = 0;
        while (i < src.length) {
          const ch = src[i];
          if (ch === '(') paren++;
          else if (ch === ')') paren--;
          else if (ch === '<') angle++;
          else if (ch === '>') { if (angle > 0) angle--; }
          else if (paren === 0 && angle === 0 && (ch === '{' || ch === '=' || ch === '\n')) {
            break;
          }
          i++;
        }
        returnType = normalizeWs(src.slice(rtStart, i));
        i = skipWhitespace(src, i);
      }

      // Skip body `{ ... }` or `= expr` (expect funs have no body)
      if (src[i] === '{') {
        i = findMatchingDelim(src, i, '{', '}') + 1;
      } else if (src[i] === '=') {
        i = consumeEndOfExpression(src, i + 1);
      }

      if (visibility === 'public') {
        symbols.push({
          kind: 'fun',
          owner: ownerFqName,
          name,
          composable: annotations.includes('Composable'),
          modifiers: modifiers.filter((m) => ['expect', 'suspend', 'inline', 'operator', 'infix', 'override'].includes(m)),
          ...(typeParams ? { typeParams } : {}),
          ...(receiver ? { receiver } : {}),
          params,
          returnType,
        });
      }
      continue;
    }

    if (kw === 'val' || kw === 'var') {
      // Parse receiver.name or name
      const startsDelegate = (pos) =>
        src.startsWith('by', pos) && /\s/.test(src[pos - 1]) && /\s/.test(src[pos + 2]);
      const headStart = i;
      while (i < src.length && ![':', '=', '\n', '{', ';'].includes(src[i]) && !startsDelegate(i)) i++;
      const head = normalizeWs(src.slice(headStart, i));
      let receiver = null;
      let name = head;
      const lastDot = head.lastIndexOf('.');
      if (lastDot >= 0) {
        receiver = head.slice(0, lastDot).trim();
        name = head.slice(lastDot + 1).trim();
      }

      let type = null;
      i = skipWhitespace(src, i);
      if (src[i] === ':') {
        i = skipWhitespace(src, i + 1);
        const tStart = i;
        let paren = 0;
        let angle = 0;
        while (i < src.length) {
          const ch = src[i];
          if (ch === '(') paren++;
          else if (ch === ')') paren--;
          else if (ch === '<') angle++;
          else if (ch === '>') { if (angle > 0) angle--; }
          else if (paren === 0 && angle === 0 && (ch === '=' || ch === '\n' || ch === ';' || startsDelegate(i))) {
            break;
          }
          i++;
        }
        type = normalizeWs(src.slice(tStart, i));
        i = skipWhitespace(src, i);
      }

      // Consume initializer or custom getter/setter
      let inferredType = type;
      if (src[i] === '=' || startsDelegate(i)) {
        const initStart = i + (src[i] === '=' ? 1 : 2);
        const endExpr = consumeEndOfExpression(src, initStart);
        if (!inferredType) {
          const expr = normalizeWs(src.slice(initStart, endExpr));
          // Capture generic factory call like `compositionLocalOf<Boolean?>` deterministically
          const gm = /^([A-Za-z_][A-Za-z0-9_]*<[^>]+>)/.exec(expr);
          inferredType = gm ? `inferred:${gm[1]}` : `inferred`;
        }
        i = endExpr;
      }

      // Check for trailing getter / private set lines
      let setterPrivate = false;
      while (true) {
        const nextPos = skipWhitespace(src, i);
        const accM = /^(?:(private|internal|protected|public)\s+)?(get|set)\b/.exec(src.slice(nextPos));
        if (!accM) break;
        if (accM[2] === 'set' && (accM[1] === 'private' || accM[1] === 'internal')) {
          setterPrivate = true;
        }
        i = nextPos + accM[0].length;
        i = skipWhitespace(src, i);
        if (src[i] === '(') {
          i = findMatchingDelim(src, i, '(', ')') + 1;
          i = skipWhitespace(src, i);
        }
        if (src[i] === '{') {
          i = findMatchingDelim(src, i, '{', '}') + 1;
        } else if (src[i] === '=') {
          i = consumeEndOfExpression(src, i + 1);
        }
      }

      if (visibility === 'public' && name) {
        symbols.push({
          kind: 'prop',
          mutability: modifiers.includes('const') ? 'const val' : kw,
          setterPrivate: kw === 'var' ? setterPrivate : undefined,
          owner: ownerFqName,
          name,
          ...(receiver ? { receiver } : {}),
          type: inferredType || '<inferred>',
        });
      }
      continue;
    }
  }
}

export function extractCorePublicApi(coreCommonMainDir) {
  const files = walkKtFiles(coreCommonMainDir);
  const symbols = [];
  for (const file of files) {
    const raw = fs.readFileSync(file, 'utf8');
    const clean = stripKotlinComments(raw);
    const pkgM = /^package\s+([A-Za-z0-9_.]+)/m.exec(clean);
    const pkg = pkgM ? pkgM[1] : '';
    parseBlockDeclarations(clean, pkg, symbols);
  }

  // Sort deterministically
  symbols.sort((a, b) => asciiCompare(symbolSortKey(a), symbolSortKey(b)));
  return symbols;
}

function symbolSortKey(s) {
  const paramsSig = (s.params || []).map((p) => `${p.name}:${p.type}:${p.hasDefault ? '1' : '0'}`).join(',');
  return `${s.owner}|${s.kind}|${s.name}|${s.receiver || ''}|${paramsSig}|${s.returnType || s.type || ''}`;
}

export function extractDataPackagePublicIcons(dataCommonMainDir) {
  const files = walkKtFiles(dataCommonMainDir);
  const icons = {};
  for (const file of files) {
    const text = fs.readFileSync(file, 'utf8');
    const pkgM = /^package\s+([A-Za-z0-9_.]+)/m.exec(text);
    const pkg = pkgM ? pkgM[1] : '';
    const valRe = /^(?:public\s+)?val\s+([A-Za-z0-9_]+)\s*:\s*([A-Za-z0-9_.?<>]+)/gm;
    let m;
    while ((m = valRe.exec(text))) {
      const symbol = m[1];
      const type = m[2];
      const nameM = /KubaiIconData\s*\([\s\S]*?\bname\s*=\s*"([^"]+)"/.exec(text);
      const iconName = nameM ? nameM[1] : null;
      icons[symbol] = { package: pkg, symbol, type, iconName };
    }
  }
  const sorted = {};
  for (const k of Object.keys(icons).sort(asciiCompare)) {
    sorted[k] = icons[k];
  }
  return sorted;
}

/**
 * Extracts a full deterministic public API snapshot across `kubai-icons-core` and all 3 data packages.
 * Optional `moduleRoots` overrides individual module directories (used by isolated local simulations).
 */
export function extractPublicApiSnapshot(repoRoot = REPO_ROOT, moduleRoots = {}) {
  const coreDir = path.join(moduleRoots.core || path.join(repoRoot, 'kubai-icons-core'), 'src', 'commonMain', 'kotlin');
  const core = extractCorePublicApi(coreDir);

  const icons = {};
  for (const style of DATA_STYLES) {
    const modDir = moduleRoots[style] || path.join(repoRoot, `kubai-icons-${style}`);
    icons[style] = extractDataPackagePublicIcons(path.join(modDir, 'src', 'commonMain', 'kotlin'));
  }

  return {
    version: 1,
    coreCount: core.length,
    iconCounts: {
      layered: Object.keys(icons.layered).length,
      duotone: Object.keys(icons.duotone).length,
      line: Object.keys(icons.line).length,
    },
    core,
    icons,
  };
}

function formatFunSig(f) {
  const comp = f.composable ? '@Composable ' : '';
  const recv = f.receiver ? `${f.receiver}.` : '';
  const params = (f.params || [])
    .map((p) => `${p.vararg ? 'vararg ' : ''}${p.name}: ${p.type}${p.hasDefault ? ' = ...' : ''}`)
    .join(', ');
  return `${comp}fun ${f.owner}.${recv}${f.name}(${params}): ${f.returnType}`;
}

function paramsEqual(a, b) {
  if ((a?.length || 0) !== (b?.length || 0)) return false;
  for (let i = 0; i < a.length; i++) {
    if (
      a[i].name !== b[i].name ||
      a[i].type !== b[i].type ||
      Boolean(a[i].vararg) !== Boolean(b[i].vararg) ||
      Boolean(a[i].hasDefault) !== Boolean(b[i].hasDefault) ||
      (a[i].valOrVar || null) !== (b[i].valOrVar || null) ||
      (a[i].visibility || 'public') !== (b[i].visibility || 'public')
    ) {
      return false;
    }
  }
  return true;
}

function explainFunMismatch(b, candidates) {
  if (!candidates || candidates.length === 0) {
    return `Removed public function: ${formatFunSig(b)}`;
  }
  // Pick closest overload by parameter count
  const closest = [...candidates].sort(
    (x, y) => Math.abs((x.params?.length || 0) - (b.params?.length || 0)) - Math.abs((y.params?.length || 0) - (b.params?.length || 0)),
  )[0];
  const diffs = [];
  if (Boolean(b.composable) !== Boolean(closest.composable)) {
    diffs.push(`@Composable changed (${b.composable} -> ${closest.composable})`);
  }
  if ((b.receiver || null) !== (closest.receiver || null)) {
    diffs.push(`receiver changed (${b.receiver} -> ${closest.receiver})`);
  }
  if (b.returnType !== closest.returnType) {
    diffs.push(`return type changed (${b.returnType} -> ${closest.returnType})`);
  }
  const maxLen = Math.max(b.params.length, closest.params.length);
  for (let i = 0; i < maxLen; i++) {
    const bp = b.params[i];
    const cp = closest.params[i];
    if (!bp) {
      diffs.push(`added parameter '${cp.name}: ${cp.type}' at position ${i}`);
    } else if (!cp) {
      diffs.push(`removed parameter '${bp.name}: ${bp.type}' at position ${i}`);
    } else if (bp.name !== cp.name || bp.type !== cp.type || Boolean(bp.hasDefault) !== Boolean(cp.hasDefault)) {
      diffs.push(
        `parameter #${i} changed from '${bp.name}: ${bp.type}${bp.hasDefault ? ' = ...' : ''}' to '${cp.name}: ${cp.type}${cp.hasDefault ? ' = ...' : ''}'`,
      );
    }
  }
  return `Modified public function ${b.owner}.${b.name}: ${diffs.join('; ') || `${formatFunSig(b)} -> ${formatFunSig(closest)}`}`;
}

/**
 * Compares baseline vs candidate public API snapshots under Gate 4 (R15):
 * Additive changes are allowed; any removed or modified icon name, public symbol,
 * parameter, or type is reported as a breaking change.
 */
export function diffPublicApi(baseline, candidate) {
  const added = [];
  const breaking = [];

  // 1. Compare data packages (`kubai-icons-layered`, `kubai-icons-duotone`, `kubai-icons-line`)
  for (const style of DATA_STYLES) {
    const baseIcons = baseline.icons?.[style] || {};
    const candIcons = candidate.icons?.[style] || {};

    for (const sym of Object.keys(baseIcons).sort(asciiCompare)) {
      const b = baseIcons[sym];
      const c = candIcons[sym];
      if (!c) {
        breaking.push(`[${style}] Removed public icon ${b.package}.${sym} (icon name="${b.iconName}")`);
        continue;
      }
      if (c.type !== b.type) {
        breaking.push(`[${style}] Modified public icon type ${b.package}.${sym}: '${b.type}' -> '${c.type}'`);
      }
      if (c.iconName !== b.iconName) {
        breaking.push(`[${style}] Modified public icon name on ${b.package}.${sym}: '${b.iconName}' -> '${c.iconName}'`);
      }
      if (c.package !== b.package) {
        breaking.push(`[${style}] Moved public icon package ${sym}: '${b.package}' -> '${c.package}'`);
      }
    }

    for (const sym of Object.keys(candIcons).sort(asciiCompare)) {
      if (!baseIcons[sym]) {
        const c = candIcons[sym];
        added.push(`[${style}] Added public icon ${c.package}.${sym} (name="${c.iconName}")`);
      }
    }
  }

  // 2. Compare kubai-icons-core public symbols
  const baseTypes = new Map();
  const candTypes = new Map();
  const baseProps = new Map();
  const candProps = new Map();
  const baseFuns = new Map();
  const candFuns = new Map();
  const baseOther = new Map();
  const candOther = new Map();

  for (const s of baseline.core || []) {
    if (s.kind === 'type') baseTypes.set(s.fqName, s);
    else if (s.kind === 'prop') baseProps.set(`${s.owner}.${s.receiver ? s.receiver + '.' : ''}${s.name}`, s);
    else if (s.kind === 'fun') {
      const k = `${s.owner}.${s.name}`;
      if (!baseFuns.has(k)) baseFuns.set(k, []);
      baseFuns.get(k).push(s);
    } else {
      baseOther.set(symbolSortKey(s), s);
    }
  }

  for (const s of candidate.core || []) {
    if (s.kind === 'type') candTypes.set(s.fqName, s);
    else if (s.kind === 'prop') candProps.set(`${s.owner}.${s.receiver ? s.receiver + '.' : ''}${s.name}`, s);
    else if (s.kind === 'fun') {
      const k = `${s.owner}.${s.name}`;
      if (!candFuns.has(k)) candFuns.set(k, []);
      candFuns.get(k).push(s);
    } else {
      candOther.set(symbolSortKey(s), s);
    }
  }

  // 2a. Types
  for (const [fq, b] of baseTypes) {
    const c = candTypes.get(fq);
    if (!c) {
      breaking.push(`[core] Removed public type ${b.typeKind} ${fq}`);
      continue;
    }
    if (c.typeKind !== b.typeKind) {
      breaking.push(`[core] Modified type kind on ${fq}: '${b.typeKind}' -> '${c.typeKind}'`);
    }
    for (const st of b.supertypes || []) {
      if (!(c.supertypes || []).includes(st)) {
        breaking.push(`[core] Removed supertype '${st}' from ${fq}`);
      }
    }
    if (b.primaryCtor !== null) {
      if (c.primaryCtor === null) {
        breaking.push(`[core] Removed or hid primary constructor on ${fq}`);
      } else if (!paramsEqual(b.primaryCtor, c.primaryCtor)) {
        breaking.push(`[core] Modified primary constructor parameters on ${fq}`);
      }
    }
    if (Array.isArray(b.enumEntries)) {
      const candSet = new Set(c.enumEntries || []);
      for (const entry of b.enumEntries) {
        if (!candSet.has(entry)) {
          breaking.push(`[core] Removed enum entry '${entry}' from ${fq}`);
        }
      }
      for (const entry of c.enumEntries || []) {
        if (!b.enumEntries.includes(entry)) {
          added.push(`[core] Added enum entry '${entry}' to ${fq}`);
        }
      }
    }
  }
  for (const [fq, c] of candTypes) {
    if (!baseTypes.has(fq)) {
      added.push(`[core] Added public type ${c.typeKind} ${fq}`);
    }
  }

  // 2b. Properties
  for (const [k, b] of baseProps) {
    const c = candProps.get(k);
    if (!c) {
      breaking.push(`[core] Removed public property ${b.mutability} ${k}: ${b.type}`);
      continue;
    }
    if (c.type !== b.type) {
      breaking.push(`[core] Modified public property type on ${k}: '${b.type}' -> '${c.type}'`);
    }
    if (b.mutability === 'var' && c.mutability !== 'var') {
      breaking.push(`[core] Changed mutable property ${k} from 'var' to '${c.mutability}'`);
    }
    if (b.mutability === 'const val' && c.mutability !== 'const val') {
      breaking.push(`[core] Removed 'const' modifier from ${k}`);
    }
    if (b.mutability === 'var' && !b.setterPrivate && c.setterPrivate) {
      breaking.push(`[core] Restricted public setter on property ${k}`);
    }
  }
  for (const [k, c] of candProps) {
    if (!baseProps.has(k)) {
      added.push(`[core] Added public property ${c.mutability} ${k}: ${c.type}`);
    }
  }

  // 2c. Functions (overload-aware)
  for (const [k, bList] of baseFuns) {
    const cList = candFuns.get(k) || [];
    for (const b of bList) {
      const exactMatch = cList.some(
        (c) =>
          Boolean(c.composable) === Boolean(b.composable) &&
          (c.receiver || null) === (b.receiver || null) &&
          (c.typeParams || '') === (b.typeParams || '') &&
          c.returnType === b.returnType &&
          JSON.stringify(c.modifiers || []) === JSON.stringify(b.modifiers || []) &&
          paramsEqual(b.params, c.params),
      );
      if (!exactMatch) {
        breaking.push(`[core] ${explainFunMismatch(b, cList)}`);
      }
    }
    for (const c of cList) {
      const existed = bList.some(
        (b) =>
          Boolean(c.composable) === Boolean(b.composable) &&
          (c.receiver || null) === (b.receiver || null) &&
          (c.typeParams || '') === (b.typeParams || '') &&
          c.returnType === b.returnType &&
          JSON.stringify(c.modifiers || []) === JSON.stringify(b.modifiers || []) &&
          paramsEqual(b.params, c.params),
      );
      if (!existed) {
        added.push(`[core] Added public function ${formatFunSig(c)}`);
      }
    }
  }
  for (const [k, cList] of candFuns) {
    if (!baseFuns.has(k)) {
      for (const c of cList) {
        added.push(`[core] Added public function ${formatFunSig(c)}`);
      }
    }
  }

  // 2d. Secondary constructors / typealiases
  for (const [k, b] of baseOther) {
    if (!candOther.has(k)) {
      breaking.push(`[core] Removed or modified public ${b.kind} ${b.owner}.${b.name}`);
    }
  }
  for (const [k, c] of candOther) {
    if (!baseOther.has(k)) {
      added.push(`[core] Added public ${c.kind} ${c.owner}.${c.name}`);
    }
  }

  return {
    ok: breaking.length === 0,
    addedCount: added.length,
    breakingCount: breaking.length,
    added,
    breaking,
  };
}

if (import.meta.url === `file:///${process.argv[1].replace(/\\/g, '/')}` || process.argv[1]?.endsWith('public-api.mjs')) {
  const args = process.argv.slice(2);
  let repoRoot = REPO_ROOT;
  let outFile = null;
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--repo' && i + 1 < args.length) repoRoot = path.resolve(args[++i]);
    else if (args[i] === '--out' && i + 1 < args.length) outFile = path.resolve(args[++i]);
  }
  const snap = extractPublicApiSnapshot(repoRoot);
  if (outFile) {
    fs.mkdirSync(path.dirname(outFile), { recursive: true });
    fs.writeFileSync(outFile, JSON.stringify(snap, null, 2) + '\n', 'utf8');
    console.log(`[public-api] Wrote snapshot (${snap.coreCount} core symbols, ${snap.iconCounts.layered + snap.iconCounts.duotone + snap.iconCounts.line} icons) -> ${outFile}`);
  } else {
    console.log(JSON.stringify({
      version: snap.version,
      coreCount: snap.coreCount,
      iconCounts: snap.iconCounts,
      sampleCoreSymbols: snap.core.slice(0, 10),
    }, null, 2));
  }
}
