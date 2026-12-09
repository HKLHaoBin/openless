import { setTimeout } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { runCommand } from '../context.mjs';

export const CENTRAL_MIRROR_INIT = fileURLToPath(new URL('./android-central-mirror.init.gradle', import.meta.url));

// The plugin portal redirects artifacts to Maven Central, whose shared runner
// IPs can be rate-limited. Retry downloads, never compilation or test failures.
export function isTransientGradleDownloadFailure(output) {
  return /Could not (?:GET|HEAD) ['"]https?:\/\/[^\r\n]+(?:Received status code (?:429|502|503|504)\b|Connection reset|Read timed out|Connect timed out)/i.test(output);
}

export async function runAndroidGradle(
  command,
  args,
  options = {},
  { run = runCommand, wait = setTimeout, log = (text) => process.stdout.write(text) } = {},
) {
  const backoffMs = [15_000, 30_000, 60_000];
  let useCentralMirror = false;
  for (let attempt = 0; ; attempt += 1) {
    const attemptArgs = useCentralMirror ? [...args, '--init-script', CENTRAL_MIRROR_INIT] : args;
    const result = run(command, attemptArgs, { ...options, capture: true, allowFailure: true });
    // Preserve diagnostics on every attempt, including the final failure.
    log(result.stdout || '');
    log(result.stderr || '');
    if (result.status === 0) return result;
    if (
      result.error ||
      attempt === backoffMs.length ||
      !isTransientGradleDownloadFailure(`${result.stdout}\n${result.stderr}`)
    ) {
      throw new Error(`Android Gradle failed with exit code ${result.status}${result.error ? `: ${result.error.message}` : ''}`);
    }
    // Backoff alone cannot recover a shared runner IP that remains throttled.
    // Switch only Central to its public Google-hosted mirror on the next attempt.
    if (/Could not (?:GET|HEAD) ['"]https?:\/\/(?:repo\.maven\.apache\.org|repo1\.maven\.org)\/[^\r\n]+Received status code 429\b/i.test(`${result.stdout}\n${result.stderr}`)) {
      useCentralMirror = true;
      log('Maven Central rate-limited this runner; retrying with the Google-hosted Central mirror.\n');
    }
    const delay = backoffMs[attempt];
    log(`Transient Gradle dependency download failure; retry ${attempt + 1}/${backoffMs.length} in ${delay / 1000}s.\n`);
    await wait(delay);
  }
}
