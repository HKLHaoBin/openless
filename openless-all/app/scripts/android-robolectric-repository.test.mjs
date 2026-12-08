import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const settings = readFileSync(new URL('../../android/settings.gradle.kts', import.meta.url), 'utf8');
const build = readFileSync(new URL('../../android/app/build.gradle.kts', import.meta.url), 'utf8');
const mirror = 'https://maven-central.storage-download.googleapis.com/maven2';

test('native JVM runtime uses the official Central mirror instead of the CI-rate-limited origin', () => {
  assert.ok(settings.includes(`maven("${mirror}")`));
  assert.match(settings, /content\s*\{\s*includeGroup\("org\.robolectric"\)\s*\}/);
  assert.ok(settings.indexOf(`maven("${mirror}")`) < settings.lastIndexOf('mavenCentral()'));
  assert.ok(build.includes(`systemProperty("robolectric.dependency.repo.url", "${mirror}")`));
  assert.ok(build.includes('org.robolectric:robolectric:4.18.1'), 'do not downgrade tests to avoid downloading their runtime');
});
