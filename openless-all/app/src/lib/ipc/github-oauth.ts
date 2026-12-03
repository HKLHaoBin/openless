import { invokeOrMock } from './shared';
import { isHarmonyHost } from '../harmonyBridge';
import { isTauriHost } from '../../runtime/environment';
import { isAndroid } from '../../runtime/platform';

export interface GithubDeviceStartResponse {
  flowId: string;
  userCode: string;
  verificationUri: string;
  interval: number;
  expiresIn: number;
}

export interface GithubCurrentDeviceFlowResponse extends GithubDeviceStartResponse {
  attemptId?: number;
  completed: boolean;
  authorized: boolean;
}

export type GithubPendingDeviceFlowOwner =
  | 'marketplace'
  | 'cloud-sync'
  | 'settings-marketplace';

export interface GithubPendingDeviceFlow {
  owner: GithubPendingDeviceFlowOwner;
  attemptId: number;
  flowId: string;
  userCode: string;
  verificationUri: string;
  intervalMs: number;
  expiresAt: number;
}

const GITHUB_PENDING_FLOW_STORAGE_KEY = 'openless.github.device-flow.v1';
const GITHUB_FLOW_RECORD_STORAGE_PREFIX = 'openless.github.device-flow-record.v1.';
const GITHUB_CLEARED_FLOW_STORAGE_PREFIX = 'openless.github.device-flow-cleared.v1.';
const MAX_PENDING_FLOW_STRING_LENGTH = 2048;
let latestStartedFlowId: string | null = null;
let latestStartAttempt = 0;
let memoryPendingDeviceFlow: GithubPendingDeviceFlow | null = null;

function clearedFlowStorageKey(flowId: string): string {
  return `${GITHUB_CLEARED_FLOW_STORAGE_PREFIX}${encodeURIComponent(flowId)}`;
}

function flowRecordStorageKey(flowId: string): string {
  return `${GITHUB_FLOW_RECORD_STORAGE_PREFIX}${encodeURIComponent(flowId)}`;
}

function newGithubAttemptId(): number | null {
  try {
    const values = new Uint32Array(2);
    globalThis.crypto?.getRandomValues(values);
    const value = values[0] * 2 ** 21 + (values[1] & 0x1f_ffff);
    if (Number.isSafeInteger(value) && value > 0) return value;
  } catch {
    return null;
  }
  return null;
}

export type GithubDevicePollResult =
  | { kind: 'authorized'; login: string }
  | { kind: 'pending' }
  | { kind: 'slowDown' }
  | { kind: 'error'; message: string };

export interface MarketplaceAuthStatus {
  signedIn: boolean;
}

export function githubDeviceFlowStart(
  owner?: GithubPendingDeviceFlowOwner,
  attemptId?: number,
): Promise<GithubDeviceStartResponse> {
  return invokeOrMock<GithubDeviceStartResponse>(
    'github_device_flow_start',
    { owner: owner ?? null, attemptId: attemptId ?? null },
    () => ({
      flowId: 'mock-opaque-flow-id',
      userCode: 'MOCK-CODE',
      verificationUri: 'https://github.com/login/device',
      interval: 5,
      expiresIn: 900,
    }),
  );
}

export function githubDeviceFlowCurrent(
  owner?: GithubPendingDeviceFlowOwner,
  attemptId?: number,
): Promise<GithubCurrentDeviceFlowResponse | null> {
  return invokeOrMock<GithubCurrentDeviceFlowResponse | null>(
    'github_device_flow_current',
    { owner: owner ?? null, attemptId: attemptId ?? null },
    () => null,
  );
}

export function githubDeviceFlowPoll(flowId: string): Promise<GithubDevicePollResult> {
  return invokeOrMock<GithubDevicePollResult>('github_device_flow_poll', { flowId }, () => ({
    kind: 'authorized' as const,
    login: 'mock-user',
  }));
}

export function githubDeviceFlowCancel(flowId?: string): Promise<void> {
  return invokeOrMock<void>(
    'github_device_flow_cancel',
    { flowId: flowId ?? null },
    () => undefined,
  );
}

export function githubPollIntervalMs(intervalSeconds: number): number {
  if (!Number.isFinite(intervalSeconds) || intervalSeconds <= 0) return 5_000;
  return Math.ceil(intervalSeconds * 1_000);
}

export function githubSlowDownIntervalMs(currentIntervalMs: number): number {
  return Math.max(0, currentIntervalMs) + 5_000;
}

export function githubFlowExpiresAt(nowMs: number, expiresInSeconds: number): number {
  return nowMs + Math.max(0, expiresInSeconds) * 1_000;
}

export function githubPendingDeviceFlowFromStart(
  start: GithubDeviceStartResponse,
  nowMs: number,
  owner: GithubPendingDeviceFlowOwner,
  attemptId: number,
): GithubPendingDeviceFlow {
  const intervalMs = githubPollIntervalMs(start.interval);
  const remainingMs = Math.max(1, start.expiresIn * 1_000);
  return {
    owner,
    attemptId,
    flowId: start.flowId,
    userCode: start.userCode,
    verificationUri: start.verificationUri,
    intervalMs: Math.min(intervalMs, Math.max(1, Math.floor(remainingMs / 2))),
    expiresAt: githubFlowExpiresAt(nowMs, start.expiresIn),
  };
}

export function beginGithubDeviceFlowStart(): number | null {
  const attemptId = newGithubAttemptId();
  if (attemptId == null) return null;
  latestStartAttempt = attemptId;
  return latestStartAttempt;
}

export function markGithubDeviceFlowStarted(flowId: string, attempt: number): void {
  if (attempt === latestStartAttempt) latestStartedFlowId = flowId;
}

export function isLatestGithubDeviceFlow(flowId: string): boolean {
  return latestStartedFlowId === flowId;
}

export function isLatestGithubDeviceFlowStart(attempt: number): boolean {
  return latestStartAttempt === attempt;
}

function boundedString(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  return trimmed && trimmed.length <= MAX_PENDING_FLOW_STRING_LENGTH ? trimmed : null;
}

function pendingFlowOwner(value: unknown): GithubPendingDeviceFlowOwner | null {
  switch (value) {
    case 'marketplace':
    case 'cloud-sync':
    case 'settings-marketplace':
      return value;
    default:
      return null;
  }
}

export function parseGithubPendingDeviceFlow(
  raw: string | null,
  nowMs: number,
): GithubPendingDeviceFlow | null {
  if (!raw) return null;
  try {
    const value = JSON.parse(raw) as Record<string, unknown>;
    const owner = pendingFlowOwner(value.owner);
    const flowId = boundedString(value.flowId);
    const userCode = boundedString(value.userCode);
    const verificationUri = boundedString(value.verificationUri);
    const attemptId = value.attemptId;
    const intervalMs = value.intervalMs;
    const expiresAt = value.expiresAt;
    if (
      !owner ||
      typeof attemptId !== 'number' ||
      !Number.isSafeInteger(attemptId) ||
      attemptId <= 0 ||
      !flowId ||
      !userCode ||
      !verificationUri ||
      typeof intervalMs !== 'number' ||
      !Number.isSafeInteger(intervalMs) ||
      intervalMs <= 0 ||
      typeof expiresAt !== 'number' ||
      !Number.isSafeInteger(expiresAt) ||
      expiresAt <= nowMs
    ) {
      return null;
    }
    const parsedUri = new URL(verificationUri);
    if (parsedUri.protocol !== 'https:') return null;
    return { owner, attemptId, flowId, userCode, verificationUri, intervalMs, expiresAt };
  } catch {
    return null;
  }
}

export function readGithubPendingDeviceFlow(
  owner: GithubPendingDeviceFlowOwner,
  nowMs = Date.now(),
): GithubPendingDeviceFlow | null {
  const flow = readGithubPendingDeviceFlowAny(nowMs);
  return flow?.owner === owner ? flow : null;
}

export function readGithubPendingDeviceFlowForRecovery(
  owner: GithubPendingDeviceFlowOwner,
): GithubPendingDeviceFlow | null {
  const flow = readGithubPendingDeviceFlowAnyForRecovery();
  return flow?.owner === owner ? flow : null;
}

export function readGithubPendingDeviceFlowAny(
  nowMs = Date.now(),
): GithubPendingDeviceFlow | null {
  try {
    const storage = globalThis.localStorage;
    const raw = storage?.getItem(GITHUB_PENDING_FLOW_STORAGE_KEY) ?? null;
    const flow = parseGithubPendingDeviceFlow(raw, nowMs);
    if (flow && storage?.getItem(clearedFlowStorageKey(flow.flowId)) !== '1') {
      const record = parseGithubPendingDeviceFlow(
        storage?.getItem(flowRecordStorageKey(flow.flowId)) ?? null,
        nowMs,
      );
      memoryPendingDeviceFlow = record ?? flow;
      return memoryPendingDeviceFlow;
    }
    if (storage) {
      for (let index = 0; index < storage.length; index += 1) {
        const key = storage.key(index);
        if (!key?.startsWith(GITHUB_FLOW_RECORD_STORAGE_PREFIX)) continue;
        const candidate = parseGithubPendingDeviceFlow(storage.getItem(key), nowMs);
        if (
          candidate &&
          storage.getItem(clearedFlowStorageKey(candidate.flowId)) !== '1'
        ) {
          memoryPendingDeviceFlow = candidate;
          return candidate;
        }
      }
    }
    return memoryPendingDeviceFlow && memoryPendingDeviceFlow.expiresAt > nowMs
      ? memoryPendingDeviceFlow
      : null;
  } catch {
    return memoryPendingDeviceFlow && memoryPendingDeviceFlow.expiresAt > nowMs
      ? memoryPendingDeviceFlow
      : null;
  }
}

export function readGithubPendingDeviceFlowAnyForRecovery(): GithubPendingDeviceFlow | null {
  return readGithubPendingDeviceFlowAny(Number.NEGATIVE_INFINITY);
}

export function readGithubPendingDeviceFlowId(): string | null {
  return readGithubPendingDeviceFlowAny()?.flowId ?? null;
}

export function writeGithubPendingDeviceFlow(flow: GithubPendingDeviceFlow): void {
  memoryPendingDeviceFlow = flow;
  try {
    const storage = globalThis.localStorage;
    storage?.setItem(GITHUB_PENDING_FLOW_STORAGE_KEY, JSON.stringify(flow));
    storage?.setItem(flowRecordStorageKey(flow.flowId), JSON.stringify(flow));
    storage?.removeItem(clearedFlowStorageKey(flow.flowId));
  } catch {
    // Storage may be unavailable in a restricted WebView; the in-memory flow still works.
  }
}

export function writeGithubPendingDeviceFlowIfEmpty(flow: GithubPendingDeviceFlow): boolean {
  const nowMs = Date.now();
  if (memoryPendingDeviceFlow && memoryPendingDeviceFlow.expiresAt > nowMs) return false;
  memoryPendingDeviceFlow = null;
  try {
    const storage = globalThis.localStorage;
    if (!storage) {
      memoryPendingDeviceFlow = flow;
      return true;
    }
    if (readGithubPendingDeviceFlowAny(nowMs)) return false;
    storage.setItem(GITHUB_PENDING_FLOW_STORAGE_KEY, JSON.stringify(flow));
    storage.setItem(flowRecordStorageKey(flow.flowId), JSON.stringify(flow));
    storage.removeItem(clearedFlowStorageKey(flow.flowId));
    memoryPendingDeviceFlow = flow;
    return true;
  } catch {
    if (memoryPendingDeviceFlow) return false;
    memoryPendingDeviceFlow = flow;
    return true;
  }
}

export async function restoreGithubPendingDeviceFlow(
  owner: GithubPendingDeviceFlowOwner,
): Promise<boolean> {
  if (!isAndroid() && !isHarmonyHost && !isTauriHost()) return false;
  let existing = readGithubPendingDeviceFlowAnyForRecovery();
  const expectedAttemptId = existing?.owner === owner ? existing.attemptId : undefined;
  let recoveredAfterAttemptMismatch = false;
  let current: GithubCurrentDeviceFlowResponse | null;
  try {
    current = await githubDeviceFlowCurrent(owner, expectedAttemptId);
  } catch {
    return false;
  }
  if (!current) {
    if (expectedAttemptId != null) {
      const ownerCurrent = await githubDeviceFlowCurrent(owner).catch(() => null);
      if (ownerCurrent) {
        current = ownerCurrent;
        recoveredAfterAttemptMismatch = true;
      } else {
        const stale = readGithubPendingDeviceFlowAnyForRecovery();
        if (
          stale?.owner === owner &&
          stale.attemptId === expectedAttemptId
        ) {
          clearGithubPendingDeviceFlow(stale.flowId, stale.owner);
        }
        return false;
      }
    }
    if (!current) {
      const ownerCurrent = await githubDeviceFlowCurrent(owner).catch(() => null);
      if (ownerCurrent && !ownerCurrent.authorized) {
        current = ownerCurrent;
      } else {
        const anyCurrent = await githubDeviceFlowCurrent().catch(() => null);
        if (anyCurrent) return false;
        const stale = readGithubPendingDeviceFlowAnyForRecovery();
        if (stale) clearGithubPendingDeviceFlow(stale.flowId, stale.owner);
        return false;
      }
    }
  }
  if (existing && existing.owner !== owner) {
    // Native current(owner) is the proof that this marker is stale; do not let
    // an unrelated WebView's leftover marker block the current owner.
    clearGithubPendingDeviceFlow(existing.flowId, existing.owner);
    existing = null;
  }
  if (current.authorized) {
    if (
      !recoveredAfterAttemptMismatch &&
      (!existing || existing.flowId !== current.flowId || current.attemptId !== existing.attemptId)
    ) {
      return false;
    }
    const attemptId = current.attemptId;
    if (attemptId == null) return false;
    if (existing && (existing.flowId !== current.flowId || existing.attemptId !== attemptId)) {
      clearGithubPendingDeviceFlow(existing.flowId, existing.owner);
    }
    writeGithubPendingDeviceFlow(
      githubPendingDeviceFlowFromStart(current, Date.now(), owner, attemptId),
    );
    return true;
  }
  const attemptId = current.attemptId;
  if (attemptId == null) return false;
  if (existing && existing.flowId !== current.flowId) {
    clearGithubPendingDeviceFlow(existing.flowId, existing.owner);
  }
  const pending = githubPendingDeviceFlowFromStart(current, Date.now(), owner, attemptId);
  writeGithubPendingDeviceFlow(pending);
  return true;
}

export function writeGithubPendingDeviceFlowIfCurrent(flow: GithubPendingDeviceFlow): boolean {
  const current = readGithubPendingDeviceFlowAnyForRecovery();
  if (
    !current ||
    current.flowId !== flow.flowId ||
    current.owner !== flow.owner ||
    current.attemptId !== flow.attemptId
  )
    return false;
  try {
    const storage = globalThis.localStorage;
    if (storage?.getItem(clearedFlowStorageKey(flow.flowId)) === '1') return false;
    storage?.setItem(flowRecordStorageKey(flow.flowId), JSON.stringify(flow));
    memoryPendingDeviceFlow = flow;
    return true;
  } catch {
    memoryPendingDeviceFlow = flow;
    return true;
  }
}

export function writeGithubPendingDeviceFlowForRecovery(flow: GithubPendingDeviceFlow): boolean {
  const current = readGithubPendingDeviceFlowAnyForRecovery();
  if (
    current &&
    (current.flowId !== flow.flowId ||
      current.owner !== flow.owner ||
      current.attemptId !== flow.attemptId)
  )
    return false;
  try {
    const storage = globalThis.localStorage;
    if (storage?.getItem(clearedFlowStorageKey(flow.flowId)) === '1') return false;
    storage?.setItem(flowRecordStorageKey(flow.flowId), JSON.stringify(flow));
    if (!current || current.flowId === flow.flowId) memoryPendingDeviceFlow = flow;
    return true;
  } catch {
    if (!current || current.flowId === flow.flowId) memoryPendingDeviceFlow = flow;
    return true;
  }
}

export function clearGithubPendingDeviceFlow(
  flowId?: string,
  owner?: GithubPendingDeviceFlowOwner,
): void {
  const memory = memoryPendingDeviceFlow;
  if (
    memory &&
    (!flowId || memory.flowId === flowId) &&
    (!owner || memory.owner === owner)
  ) {
    memoryPendingDeviceFlow = null;
  }
  try {
    const storage = globalThis.localStorage;
    if (!storage) return;
    if (!flowId) {
      return;
    }
    storage.setItem(clearedFlowStorageKey(flowId), '1');
    storage.removeItem(flowRecordStorageKey(flowId));
  } catch {
    // Best effort; the native flow remains the source of truth.
  }
}

export function marketplaceAuthStatus(): Promise<MarketplaceAuthStatus> {
  return invokeOrMock<MarketplaceAuthStatus>('marketplace_auth_status', undefined, () => ({
    signedIn: false,
  }));
}

export function marketplaceLogout(): Promise<void> {
  const flowId = readGithubPendingDeviceFlow('marketplace')?.flowId ?? null;
  return invokeOrMock<void>('marketplace_logout', undefined, () => undefined).then(() => {
    if (flowId) clearGithubPendingDeviceFlow(flowId);
  });
}
