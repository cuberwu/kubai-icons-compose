#!/usr/bin/env node
// Runs the complete structural check suite (A2, A3, A5, A6, A16, A17, A20, A24).

import { checkA2 } from './check-a2-kmp-isolation.mjs';
import { checkA3 } from './check-a3-upstream-license.mjs';
import { checkA5 } from './check-a5-icon-manifests.mjs';
import { checkA6 } from './check-a6-generated-code.mjs';
import { checkA24 } from './check-a24-no-filters-shadows.mjs';
import { checkA16A17 } from './check-a16-a17-component-api.mjs';

async function main() {
  const results = [
    checkA2(),
    checkA3(),
    await checkA5(),
    checkA6(),
    await checkA24(),
    checkA16A17(),
  ];

  let allPassed = true;
  for (const res of results) {
    const tag = res.passed ? 'PASS' : 'FAIL';
    console.log(`[${tag}] ${res.id} ${JSON.stringify(res.stats)}`);
    if (!res.passed) {
      allPassed = false;
      for (const err of res.errors) {
        console.error(`  - ${err}`);
      }
    }
  }

  process.exit(allPassed ? 0 : 1);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
