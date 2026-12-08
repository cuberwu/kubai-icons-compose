import { execFileSync } from 'node:child_process';
import { appendFileSync, readFileSync } from 'node:fs';

const properties = readFileSync('gradle.properties', 'utf8');
const version = /^kubaiIconsVersion=(\S+)$/m.exec(properties)?.[1];
const group = /^kubaiIconsGroup=(\S+)$/m.exec(properties)?.[1];
if (!group || !version || version !== process.env.RELEASE_VERSION || !/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/.test(version)) {
  throw new Error('Invalid release coordinates or CI version mismatch');
}
const tag = `v${version}`;
if (process.env.GITHUB_REF_TYPE === 'tag' && process.env.GITHUB_REF_NAME !== tag) {
  throw new Error(`Expected tag ${tag} for this commit`);
}
const git = (...args) => execFileSync('git', args, { encoding: 'utf8' }).trim();
const head = git('rev-parse', 'HEAD');
const tagged = git('tag', '--list', tag) ? git('rev-parse', `refs/tags/${tag}^{commit}`) : null;
const prefix = `kubai-icons-compose-${tag}@`;
const token = Buffer.from(`${process.env.MAVEN_CENTRAL_USERNAME}:${process.env.MAVEN_CENTRAL_PASSWORD}`).toString('base64');

async function portal(endpoint, params) {
  const url = new URL(endpoint, 'https://central.sonatype.com/api/v1/publisher/');
  url.search = new URLSearchParams(params);
  const response = await fetch(url, { headers: { Authorization: `Bearer ${token}` }, signal: AbortSignal.timeout(30000) });
  if (!response.ok) throw new Error(`Central ${endpoint} returned HTTP ${response.status}`);
  return response.json();
}

async function plan() {
  // The name records the original commit even if an upload succeeded just before a runner stopped.
  const { deployments } = await portal('deployments', { deploymentName: prefix, sortDirection: 'desc' });
  const previous = deployments.find(d => d.deploymentName.startsWith(prefix) && d.deploymentState !== 'FAILED');
  if (previous) {
    const revision = previous.deploymentName.slice(prefix.length);
    if (!/^[0-9a-f]{40}$/.test(revision) || (tagged && tagged !== revision)) {
      throw new Error(`Central deployment ${previous.deploymentId} conflicts with ${tag}`);
    }
    if (tagged && previous.deploymentState === 'PUBLISHED') return { mode: 'skip' };
    return { mode: 'resume', revision, deployment_id: previous.deploymentId };
  }

  // Also recognize versions published before deployments carried a commit in their name.
  const states = await Promise.all(['core', 'layered', 'duotone', 'line'].map(async module => {
    const result = await portal('published', { namespace: group, name: `kubai-icons-${module}`, version });
    if (typeof result.published !== 'boolean') throw new Error('Unexpected Central publication status');
    return result.published;
  }));
  if (states.every(Boolean)) return { mode: 'skip' };
  if (states.some(Boolean)) throw new Error(`Only some modules are published at ${version}. Check the original deployment.`);
  if (tagged && tagged !== head) throw new Error(`${tag} identifies a different commit`);
  return { mode: 'build', revision: head, deployment_name: prefix + head };
}

const decision = await plan();
console.log(`${tag}: ${decision.mode}`);
for (const [key, value] of Object.entries(decision)) {
  appendFileSync(process.env.GITHUB_OUTPUT, `${key}=${value}\n`);
}
