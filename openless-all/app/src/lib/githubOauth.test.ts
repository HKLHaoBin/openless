import {
  copyGithubDeviceCodeBeforeBrowser,
  githubFlowExpiresAt,
  githubPollIntervalMs,
  githubSlowDownIntervalMs,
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

async function main() {
  const order: string[] = [];
  let copiedBeforeOpen = false;
  await copyGithubDeviceCodeBeforeBrowser(
    async (code: string) => {
      order.push(`copy:${code}`);
      copiedBeforeOpen = true;
    },
    async (uri: string) => {
      if (!copiedBeforeOpen) throw new Error('browser opened before copy completed');
      order.push(`open:${uri}`);
    },
    'ABCD-EFGH',
    'https://github.com/login/device',
  );
  if (order.join('|') !== 'copy:ABCD-EFGH|open:https://github.com/login/device') {
    throw new Error(`copy must precede browser open: ${order.join('|')}`);
  }

  const failedCopyOrder: string[] = [];
  let copyFailed = false;
  try {
    await copyGithubDeviceCodeBeforeBrowser(
      async () => {
        failedCopyOrder.push('copy');
        throw new Error('clipboard unavailable');
      },
      async (uri: string) => {
        failedCopyOrder.push(`open:${uri}`);
      },
      'ABCD-EFGH',
      'https://github.com/login/device',
    );
  } catch {
    copyFailed = true;
  }
  if (!copyFailed || failedCopyOrder.join('|') !== 'copy') {
    throw new Error(`browser must not open after copy failure: ${failedCopyOrder.join('|')}`);
  }

  console.log('githubOauth.test.ts passed');
}

await main();
