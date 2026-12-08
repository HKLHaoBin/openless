import {
  githubFlowExpiresAt,
  githubPendingDeviceFlowFromStart,
  githubPollIntervalMs,
  githubSlowDownIntervalMs,
  parseGithubPendingDeviceFlow,
  readGithubPendingDeviceFlowAny,
  writeGithubPendingDeviceFlow,
  writeGithubPendingDeviceFlowIfCurrent,
} from './ipc/github-oauth';

function assertEqual(actual: number, expected: number, name: string) {
  if (actual !== expected) {
    throw new Error(`${name}: expected ${expected}, got ${actual}`);
  }
}

assertEqual(githubPollIntervalMs(7), 7_000, 'server interval');
assertEqual(githubPollIntervalMs(0), 5_000, 'invalid zero interval fallback');
assertEqual(githubPollIntervalMs(Number.NaN), 5_000, 'invalid NaN interval fallback');

let interval = githubPollIntervalMs(7);
interval = githubSlowDownIntervalMs(interval);
assertEqual(interval, 12_000, 'first slow_down');
interval = githubSlowDownIntervalMs(interval);
assertEqual(interval, 17_000, 'repeated slow_down');

assertEqual(githubFlowExpiresAt(1_000, 15), 16_000, 'expiry deadline');
assertEqual(githubFlowExpiresAt(1_000, -1), 1_000, 'negative expiry clamp');

const pending = githubPendingDeviceFlowFromStart(
  {
    flowId: 'flow-1',
    userCode: 'ABCD-EFGH',
    verificationUri: 'https://github.com/login/device',
    interval: 7,
    expiresIn: 600,
  },
  1_000,
  'marketplace',
  1,
);
const restored = parseGithubPendingDeviceFlow(JSON.stringify(pending), 2_000);
if (
  !restored ||
  restored.owner !== 'marketplace' ||
  restored.flowId !== 'flow-1' ||
  restored.intervalMs !== 7_000
) {
  throw new Error('valid pending device flow should survive WebView recreation');
}
if (parseGithubPendingDeviceFlow(JSON.stringify(pending), pending.expiresAt) !== null) {
  throw new Error('expired pending device flow must be discarded');
}
if (
  parseGithubPendingDeviceFlow(
    JSON.stringify({ ...pending, verificationUri: 'http://github.com/login/device' }),
    2_000,
  ) !== null
) {
  throw new Error('non-HTTPS pending device flow must be discarded');
}
if (
  parseGithubPendingDeviceFlow(
    JSON.stringify({ ...pending, verificationUri: 'https://attacker.invalid/login/device' }),
    2_000,
  ) !== null
) {
  throw new Error('non-GitHub pending device flow must be discarded');
}

const storageValues = new Map<string, string>();
Object.defineProperty(globalThis, 'localStorage', {
  configurable: true,
  value: {
    getItem: (key: string) => storageValues.get(key) ?? null,
    setItem: (key: string, value: string) => storageValues.set(key, value),
    removeItem: (key: string) => storageValues.delete(key),
    key: (index: number) => Array.from(storageValues.keys())[index] ?? null,
    get length() {
      return storageValues.size;
    },
  } as unknown as Storage,
});
writeGithubPendingDeviceFlow(pending);
const slowed = { ...pending, intervalMs: 12_000 };
if (!writeGithubPendingDeviceFlowIfCurrent(slowed)) {
  throw new Error('same-flow slowdown should persist');
}
const successor = { ...pending, flowId: 'flow-2', attemptId: 2 };
writeGithubPendingDeviceFlow(successor);
if (writeGithubPendingDeviceFlowIfCurrent(slowed)) {
  throw new Error('stale slowdown must not overwrite a successor flow');
}
if (readGithubPendingDeviceFlowAny(2_000)?.flowId !== 'flow-2') {
  throw new Error('successor flow must remain the active storage record');
}

console.log('githubOauth.test.ts passed');
