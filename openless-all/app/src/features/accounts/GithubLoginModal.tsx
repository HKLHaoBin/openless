// GitHub login modal — the style marketplace and extension marketplace share one
// login UI. GitHub OAuth Device Flow: start on open → show the user code and wait
// for browser authorization → poll until authorized. All phases share one minHeight
// container so the window size stays constant — no more small-then-larger jump.

import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { HeadingText } from '../../ui/layout/HeadingText';
import { useTranslation } from 'react-i18next';
import { CircleCheckIcon, XIcon } from 'lucide-react';
import { Icon } from '../../components/Icon';
import { EmptyState } from '../../ui/feedback/EmptyState';
import { toUserFacingError } from '../../lib/userFacingError';
import {
  clearGithubPendingDeviceFlow,
  beginGithubDeviceFlowStart,
  githubDeviceFlowCancel,
  githubDeviceFlowCurrent,
  githubDeviceFlowPoll,
  githubDeviceFlowStart,
  githubPendingDeviceFlowFromStart,
  githubSlowDownIntervalMs,
  markGithubDeviceFlowStarted,
  readGithubPendingDeviceFlowForRecovery,
  readGithubPendingDeviceFlowAny,
  type GithubCurrentDeviceFlowResponse,
  type GithubPendingDeviceFlow,
  type GithubPendingDeviceFlowOwner,
  writeGithubPendingDeviceFlow,
  writeGithubPendingDeviceFlowForRecovery,
  writeGithubPendingDeviceFlowIfCurrent,
} from '../../api/marketplace';
import { copyTextToClipboard, openExternal } from '../../api/files';
import { isHarmonyHost, invokeHarmony } from '../../lib/harmonyBridge';
import { isAndroid, isMobile } from '../../runtime/platform';
import { isTauriHost } from '../../runtime/environment';
import { Button as Btn } from '../../ui/controls/Button';
import { Modal } from '../../ui/overlays/Modal';
import './github-login-modal.css';

type Phase =
  | { kind: 'starting' }
  | ({ kind: 'pending' } & GithubPendingDeviceFlow)
  | { kind: 'success'; login: string }
  | { kind: 'error'; message: string };

interface GithubLoginModalProps {
  onClose: () => void;
  /** Called on successful authorization (receives the GitHub login). */
  onSuccess: (login: string) => void;
  /** Exit animation driven by the caller's useExitMount. */
  closing?: boolean;
  overlayClassName?: string;
  restoreOwner: GithubPendingDeviceFlowOwner;
}

export function GithubLoginModal({
  onClose,
  onSuccess,
  closing = false,
  overlayClassName,
  restoreOwner,
}: GithubLoginModalProps) {
  const { t } = useTranslation();
  const titleId = useId();
  const recoverableHost = isAndroid() || isHarmonyHost || isTauriHost();
  const [phase, setPhase] = useState<Phase>({ kind: 'starting' });
  const [copied, setCopied] = useState(false);
  const cancelledRef = useRef(false);
  const explicitCloseRef = useRef(false);

  const beginGenerationRef = useRef(0);
  const startAttemptRef = useRef<number | undefined>(undefined);
  const activeFlowIdRef = useRef<string | undefined>(undefined);
  const pendingFlowRef = useRef<GithubPendingDeviceFlow | null>(null);
  const completedAuthorizationHandledRef = useRef(false);
  const clipboardCopyQueueRef = useRef<Promise<void>>(Promise.resolve());
  // Hold callbacks in refs so the poll effect depends only on phase and doesn't
  // restart on parent re-renders.
  const onSuccessRef = useRef(onSuccess);
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onSuccessRef.current = onSuccess;
    onCloseRef.current = onClose;
  });

  const cancelActiveFlow = useCallback(async (flowId = activeFlowIdRef.current): Promise<boolean> => {
    if (!flowId) return true;
    completedAuthorizationHandledRef.current = false;
    const pending = pendingFlowRef.current;
    const flowOwner = pending?.flowId === flowId ? pending.owner : restoreOwner;
    const attemptId = pending?.flowId === flowId ? pending.attemptId : undefined;
    if (attemptId == null || !flowOwner) return false;
    const completedAuthorization = async () => {
      if (!recoverableHost) return false;
      const current = await githubDeviceFlowCurrent(flowOwner, attemptId).catch(() => null);
      if (
        !current ||
        current.flowId !== flowId ||
        (attemptId != null && current.attemptId !== attemptId) ||
        !current.completed ||
        !current.authorized
      )
        return false;
      const result = await githubDeviceFlowPoll(flowId).catch(() => null);
      if (result?.kind !== 'authorized') return false;
      completedAuthorizationHandledRef.current = true;
      clearGithubPendingDeviceFlow(flowId, flowOwner);
      onSuccessRef.current(result.login);
      return true;
    };
    const retainSameAttemptSuccessor = async () => {
      if (!recoverableHost || attemptId == null) return false;
      const successor = await githubDeviceFlowCurrent(flowOwner).catch(() => undefined);
      if (
        successor === undefined ||
        !successor ||
        successor.flowId === flowId ||
        successor.attemptId !== attemptId
      )
        return false;
      const pendingSuccessor = githubPendingDeviceFlowFromStart(
        successor,
        Date.now(),
        flowOwner,
        attemptId,
      );
      activeFlowIdRef.current = successor.flowId;
      pendingFlowRef.current = pendingSuccessor;
      clearGithubPendingDeviceFlow(flowId, flowOwner);
      writeGithubPendingDeviceFlow(pendingSuccessor);
      return true;
    };
    if (await completedAuthorization()) {
      if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
      return true;
    }
    try {
      await githubDeviceFlowCancel(flowId, flowOwner, attemptId);
      if (recoverableHost) {
        const current = await githubDeviceFlowCurrent(flowOwner, attemptId).catch(() => undefined);
        if (current === undefined) return false;
        if (current?.flowId === flowId) {
          if (current.completed && current.authorized) {
            if (await completedAuthorization()) {
              if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
              return true;
            }
            return false;
          }
          return false;
        }
        if (await retainSameAttemptSuccessor()) return false;
        if (!current) {
          const ownerCurrent = await githubDeviceFlowCurrent(flowOwner).catch(() => undefined);
          if (ownerCurrent !== null && ownerCurrent !== undefined) return false;
          if (ownerCurrent === undefined) return false;
          if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
          pendingFlowRef.current = null;
          clearGithubPendingDeviceFlow(flowId, flowOwner);
          return true;
        }
        return false;
      }
      if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
      return true;
    } catch {
      if (await completedAuthorization()) {
        if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
        return true;
      }
      if (await retainSameAttemptSuccessor()) return false;
      if (recoverableHost) {
        const ownerCurrent = await githubDeviceFlowCurrent(flowOwner).catch(() => undefined);
        if (ownerCurrent === null) {
          if (activeFlowIdRef.current === flowId) activeFlowIdRef.current = undefined;
          pendingFlowRef.current = null;
          clearGithubPendingDeviceFlow(flowId, flowOwner);
          return true;
        }
      }
      return false;
    }
  }, [recoverableHost, restoreOwner]);


  const markCopied = useCallback(() => {
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  }, []);

  const copyCodeValue = useCallback(async (value: string) => {
    if (isHarmonyHost) await invokeHarmony<void>('copy_text_to_clipboard', { text: value });
    else if (isAndroid()) await copyTextToClipboard(value);
    else if (isMobile()) await navigator.clipboard.writeText(value);
    else await copyTextToClipboard(value);
  }, []);

  const copyPendingCode = useCallback(
    async (flow: GithubPendingDeviceFlow, showFeedback: boolean, generation: number) => {
      const queued: Promise<void> = clipboardCopyQueueRef.current
        .catch(() => {})
        .then(async () => {
          if (
            cancelledRef.current ||
            beginGenerationRef.current !== generation ||
            activeFlowIdRef.current !== flow.flowId
          )
            return;
          try {
            await copyCodeValue(flow.userCode);
            if (
              showFeedback &&
              !cancelledRef.current &&
              beginGenerationRef.current === generation &&
              activeFlowIdRef.current === flow.flowId
            ) {
              markCopied();
            }
          } catch {
            // The visible copy button remains available when automatic copy is unavailable.
          }
        });
      clipboardCopyQueueRef.current = queued;
      await queued;
    },
    [copyCodeValue, markCopied],
  );

  const recoverCurrentFlow = useCallback(
    async (
      replayAuthorized = false,
      expectedAttemptId?: number,
    ): Promise<'recovered' | 'none' | 'missing' | 'authorized' | 'unavailable'> => {
    if (!recoverableHost) return 'none';
    try {
      const ownedPending = readGithubPendingDeviceFlowForRecovery(restoreOwner);
      const expectedAttempt = expectedAttemptId ?? ownedPending?.attemptId;
      let current = await githubDeviceFlowCurrent(restoreOwner, expectedAttempt);
      if (!current && expectedAttempt != null) {
        const ownerCurrent = await githubDeviceFlowCurrent(restoreOwner);
        if (ownerCurrent?.attemptId === expectedAttempt) current = ownerCurrent;
        else if (ownerCurrent) return 'unavailable';
      }
      if (!current) return 'missing';
      if (current.attemptId == null) return 'unavailable';
      const exactAttemptMatch = expectedAttempt != null && current.attemptId === expectedAttempt;
      const markerMatch =
        ownedPending?.flowId === current.flowId && ownedPending.attemptId === current.attemptId;
      const canOwnCurrent = exactAttemptMatch || markerMatch;
      if (!canOwnCurrent) {
        if (explicitCloseRef.current) {
          setPhase({
            kind: 'error',
            message: 'GitHub authorization belongs to a different flow. Try again from the active window.',
          });
          return 'unavailable';
        }
        return current.authorized ? 'authorized' : 'none';
      }
      if (explicitCloseRef.current) {
        const attemptId = current.attemptId;
        if (attemptId == null) return 'unavailable';
        const pending = githubPendingDeviceFlowFromStart(
          current,
          Date.now(),
          restoreOwner,
          attemptId,
        );
        activeFlowIdRef.current = current.flowId;
        pendingFlowRef.current = pending;
        writeGithubPendingDeviceFlow(pending);
        const cancelled = await cancelActiveFlow(current.flowId);
        if (cancelled) {
          clearGithubPendingDeviceFlow(current.flowId, restoreOwner);
          onCloseRef.current();
        } else {
          setPhase({
            kind: 'error',
            message: 'GitHub authorization is still active. Try closing again shortly.',
          });
        }
        return 'unavailable';
      }
      if (cancelledRef.current) return 'unavailable';
      if (current.authorized) {
        if (!replayAuthorized || !canOwnCurrent) return 'authorized';
        const recoveryGeneration = beginGenerationRef.current;
        activeFlowIdRef.current = current.flowId;
        const result = await githubDeviceFlowPoll(current.flowId);
        if (
          cancelledRef.current ||
          beginGenerationRef.current !== recoveryGeneration ||
          activeFlowIdRef.current !== current.flowId
        )
          return 'unavailable';
        if (result.kind !== 'authorized') return 'unavailable';
        activeFlowIdRef.current = undefined;
        pendingFlowRef.current = null;
        clearGithubPendingDeviceFlow(current.flowId);

        setPhase({ kind: 'success', login: result.login });
        onSuccessRef.current(result.login);
        window.setTimeout(() => {
          if (!cancelledRef.current) onCloseRef.current();
        }, 1200);
        return 'recovered';
      }
      if (current.completed) {
        if (!canOwnCurrent) return 'none';
        const recoveryGeneration = beginGenerationRef.current;
        activeFlowIdRef.current = current.flowId;
        const result = await githubDeviceFlowPoll(current.flowId);
        if (
          cancelledRef.current ||
          beginGenerationRef.current !== recoveryGeneration ||
          activeFlowIdRef.current !== current.flowId
        )
          return 'unavailable';
        if (result.kind === 'authorized') {
          activeFlowIdRef.current = undefined;
          pendingFlowRef.current = null;
          clearGithubPendingDeviceFlow(current.flowId);

          setPhase({ kind: 'success', login: result.login });
          onSuccessRef.current(result.login);
          window.setTimeout(() => {
            if (!cancelledRef.current) onCloseRef.current();
          }, 1200);
          return 'recovered';
        }
      }
      if (!canOwnCurrent) return 'none';
      const attemptId = current.attemptId;
      if (attemptId == null) return 'none';
      const pending = githubPendingDeviceFlowFromStart(
        current,
        Date.now(),
        restoreOwner,
        attemptId,
      );
      // Native owner/attempt matching is the ownership proof. The storage marker
      // is only a recovery hint and may be overwritten after that proof succeeds.
      if (ownedPending && ownedPending.flowId !== pending.flowId) {
        clearGithubPendingDeviceFlow(ownedPending.flowId, ownedPending.owner);
      }
      writeGithubPendingDeviceFlow(pending);
      activeFlowIdRef.current = pending.flowId;
      pendingFlowRef.current = pending;
      cancelledRef.current = false;
      setPhase({ kind: 'pending', ...pending });
      void copyPendingCode(pending, true, beginGenerationRef.current);
      return 'recovered';
    } catch {
      return 'unavailable';
    }
    },
    [copyPendingCode, recoverableHost, restoreOwner],
  );

  const begin = useCallback(async () => {
    if (explicitCloseRef.current || cancelledRef.current) return;
    const generation = ++beginGenerationRef.current;
    cancelledRef.current = false;
    explicitCloseRef.current = false;
    startAttemptRef.current = undefined;
    pendingFlowRef.current = null;
    setPhase({ kind: 'starting' });
    const existingPending = recoverableHost ? readGithubPendingDeviceFlowAny() : null;
    if (existingPending && existingPending.owner !== restoreOwner) {
      let ownerCurrent: GithubCurrentDeviceFlowResponse | null;
      try {
        ownerCurrent = await githubDeviceFlowCurrent(restoreOwner);
      } catch {
        setPhase({ kind: 'error', message: 'GitHub authorization recovery is unavailable.' });
        return;
      }
      if (ownerCurrent) {
        setPhase({
          kind: 'error',
          message: 'GitHub authorization is already in progress elsewhere.',
        });
        return;
      }
      let current: GithubCurrentDeviceFlowResponse | null;
      try {
        current = await githubDeviceFlowCurrent();
      } catch {
        setPhase({ kind: 'error', message: 'GitHub authorization recovery is unavailable.' });
        return;
      }
      if (current) {
        setPhase({
          kind: 'error',
          message: 'GitHub authorization is already in progress elsewhere.',
        });
        return;
      }
      clearGithubPendingDeviceFlow(existingPending.flowId, existingPending.owner);
    }
    const recoveryPending = recoverableHost
      ? readGithubPendingDeviceFlowForRecovery(restoreOwner)
      : null;
    if (recoveryPending) {
      const recovered = await recoverCurrentFlow(true, recoveryPending.attemptId);
      if (recovered === 'recovered') return;
      if (recovered === 'unavailable') {
        setPhase({ kind: 'error', message: 'GitHub authorization recovery is unavailable.' });
        return;
      }
      clearGithubPendingDeviceFlow(recoveryPending.flowId, restoreOwner);
    }

    const previousFlowId = activeFlowIdRef.current;
    let startAttempt: number | undefined;
    try {
      const previousCancelled = await cancelActiveFlow(previousFlowId);
      if (completedAuthorizationHandledRef.current) return;
      if (previousCancelled && previousFlowId) {
        clearGithubPendingDeviceFlow(previousFlowId);
      }
      if (previousFlowId && !previousCancelled) {
        setPhase({
          kind: 'error',
          message: 'GitHub authorization is still closing. Try again.',
        });
        return;
      }
      if (cancelledRef.current || generation !== beginGenerationRef.current) return;
      const generatedAttempt = beginGithubDeviceFlowStart();
      if (generatedAttempt == null) {
        setPhase({
          kind: 'error',
          message: 'GitHub authorization cannot start safely in this WebView.',
        });
        return;
      }
      startAttempt = generatedAttempt;
      startAttemptRef.current = generatedAttempt;
      const start = await githubDeviceFlowStart(restoreOwner, generatedAttempt);
      let currentAfterStart: GithubCurrentDeviceFlowResponse | null | undefined;
      if (recoverableHost) {
        try {
          currentAfterStart = await githubDeviceFlowCurrent(restoreOwner, generatedAttempt);
        } catch {
          // The start response is still usable when the reconciliation query is temporarily unavailable.
          currentAfterStart = undefined;
        }
      }
      if (recoverableHost && currentAfterStart === null) {
        let ownerFallback: GithubCurrentDeviceFlowResponse | null | undefined;
        try {
          ownerFallback = await githubDeviceFlowCurrent(restoreOwner);
        } catch {
          // The start response is still usable when the fallback query is unavailable.
          ownerFallback = undefined;
        }
        if (
          ownerFallback === null ||
          (ownerFallback != null && ownerFallback.attemptId !== generatedAttempt)
        ) {
          setPhase({ kind: 'error', message: 'GitHub authorization was replaced before it could be displayed.' });
          return;
        }
        currentAfterStart = ownerFallback;
      }
      if (
        currentAfterStart &&
        (currentAfterStart.flowId !== start.flowId ||
          currentAfterStart.attemptId !== generatedAttempt ||
          currentAfterStart.userCode !== start.userCode ||
          currentAfterStart.verificationUri !== start.verificationUri)
      ) {
        const recovered =
          currentAfterStart.attemptId === generatedAttempt
            ? await recoverCurrentFlow(true, generatedAttempt)
            : 'none';
        if (recovered === 'recovered') return;
        setPhase({ kind: 'error', message: 'GitHub authorization was replaced before it could be displayed.' });
        return;
      }
      const pending = githubPendingDeviceFlowFromStart(
        currentAfterStart
          ? {
              flowId: currentAfterStart.flowId,
              userCode: currentAfterStart.userCode,
              verificationUri: currentAfterStart.verificationUri,
              interval: currentAfterStart.interval,
              expiresIn: currentAfterStart.expiresIn,
            }
          : start,
        Date.now(),
        restoreOwner,
        generatedAttempt,
      );
      if (cancelledRef.current || generation !== beginGenerationRef.current) {
        if (!recoverableHost || explicitCloseRef.current) {
          activeFlowIdRef.current = pending.flowId;
          pendingFlowRef.current = pending;
          if (recoverableHost) writeGithubPendingDeviceFlow(pending);
          const cancelled = await cancelActiveFlow(pending.flowId);
          if (cancelled) {
            activeFlowIdRef.current = undefined;
            clearGithubPendingDeviceFlow(pending.flowId, restoreOwner);
            if (explicitCloseRef.current) onCloseRef.current();
          } else if (explicitCloseRef.current) {
            setPhase({
              kind: 'error',
              message: 'GitHub authorization is still closing. Try again shortly.',
            });
          }
        } else {
          const current = await githubDeviceFlowCurrent(
            restoreOwner,
            generatedAttempt,
          ).catch(() => null);
          const existing = readGithubPendingDeviceFlowAny();
          if (
            current?.flowId === pending.flowId &&
            (!existing ||
              (existing.owner === restoreOwner &&
                existing.attemptId === generatedAttempt &&
                existing.flowId === pending.flowId))
          ) {
            writeGithubPendingDeviceFlowForRecovery(pending);
          }
        }
        return;
      }
      markGithubDeviceFlowStarted(pending.flowId, generatedAttempt);

      activeFlowIdRef.current = pending.flowId;
      pendingFlowRef.current = pending;
      if (recoverableHost) writeGithubPendingDeviceFlowForRecovery(pending);
      setPhase({ kind: 'pending', ...pending });
      if (recoverableHost) {
        await copyPendingCode(pending, true, generation);
        if (cancelledRef.current || generation !== beginGenerationRef.current) return;
        // Give the WebView a frame to commit the visible code before Android backgrounds it.
        await new Promise<void>((resolve) => window.setTimeout(resolve, 120));
      }
      if (cancelledRef.current || generation !== beginGenerationRef.current) return;
      // Open the browser automatically; failure is non-fatal, the user can copy manually.
      try {
        await openExternal(pending.verificationUri);
      } catch {
        /* manual fallback */
      }
    } catch (err) {
      if (explicitCloseRef.current) {
        if (startAttempt != null) {
          let current: GithubCurrentDeviceFlowResponse | null;
          try {
            current = await githubDeviceFlowCurrent(restoreOwner, startAttempt);
          } catch {
            setPhase({
              kind: 'error',
              message: 'GitHub authorization is still starting. Try closing again shortly.',
            });
            return;
          }
          if (!current) {
            onCloseRef.current();
            return;
          }
          const pending = githubPendingDeviceFlowFromStart(
            current,
            Date.now(),
            restoreOwner,
            startAttempt,
          );
          activeFlowIdRef.current = current.flowId;
          pendingFlowRef.current = pending;
          if (recoverableHost) writeGithubPendingDeviceFlow(pending);
          const cancelled = await cancelActiveFlow(current.flowId);
          if (cancelled) {
            activeFlowIdRef.current = undefined;
            clearGithubPendingDeviceFlow(current.flowId, restoreOwner);
            onCloseRef.current();
          } else {
            setPhase({
              kind: 'error',
              message: 'GitHub authorization is still closing. Try again shortly.',
            });
          }
        }
        return;
      }
      if (cancelledRef.current) return;
      const message = err instanceof Error ? err.message : String(err);
      const lower = message.toLowerCase();
      if (lower.includes('busy') || lower.includes('in progress') || message.includes('进行中')) {
        if ((await recoverCurrentFlow(true, startAttempt)) === 'recovered') return;
        setPhase({ kind: 'error', message });
        return;
      }
      if ((await recoverCurrentFlow(true, startAttempt)) === 'recovered') return;
      setPhase({ kind: 'error', message });
    }
  }, [
    cancelActiveFlow,
    copyPendingCode,

    explicitCloseRef,
    recoverCurrentFlow,
    recoverableHost,
    restoreOwner,
  ]);

  // Start the login immediately on open, or restore the pending code after Android
  // recreates the WebView while the browser is in the foreground.
  useEffect(() => {
    let disposed = false;
    const showPending = (pending: GithubPendingDeviceFlow) => {
      if (disposed) return;
      cancelledRef.current = false;
      activeFlowIdRef.current = pending.flowId;
      pendingFlowRef.current = pending;
      setPhase({ kind: 'pending', ...pending });
      if (recoverableHost) void copyPendingCode(pending, true, beginGenerationRef.current);
    };
    const restore = async () => {
      const canRecover = recoverableHost;
      const restored = canRecover ? readGithubPendingDeviceFlowForRecovery(restoreOwner) : null;
      const otherPending = canRecover ? readGithubPendingDeviceFlowAny() : null;
      if (restored) {
        const recovery = canRecover ? await recoverCurrentFlow(true) : 'none';
        if (disposed || recovery === 'recovered') return;
        if (explicitCloseRef.current) {
          if (recovery === 'missing' || recovery === 'none') onCloseRef.current();
          return;
        }
        if (cancelledRef.current) return;
        if (recovery === 'authorized') {
          clearGithubPendingDeviceFlow(restored.flowId, restoreOwner);
          if (!disposed && !cancelledRef.current && !explicitCloseRef.current) void begin();
          return;
        }
        if (recovery === 'none' || recovery === 'missing') {
          clearGithubPendingDeviceFlow(restored.flowId, restoreOwner);
          if (!disposed && !cancelledRef.current && !explicitCloseRef.current) void begin();
          return;
        }
        showPending(restored);
        return;
      }
      const recovery = canRecover ? await recoverCurrentFlow() : 'none';
      if (disposed || recovery === 'recovered') return;
      if (explicitCloseRef.current) {
        if (recovery === 'missing' || recovery === 'none') onCloseRef.current();
        return;
      }
      if (cancelledRef.current) return;
      if (recovery === 'authorized') {
        void begin();
        return;
      }
      if (otherPending) {
        let anyCurrent: GithubCurrentDeviceFlowResponse | null;
        try {
          anyCurrent = await githubDeviceFlowCurrent();
        } catch {
          setPhase({ kind: 'error', message: 'GitHub authorization recovery is unavailable.' });
          return;
        }
        if (!anyCurrent) {
          clearGithubPendingDeviceFlow(otherPending.flowId, otherPending.owner);
          if (!disposed && !cancelledRef.current && !explicitCloseRef.current) void begin();
          return;
        }
        setPhase({
          kind: 'error',
          message: 'GitHub authorization is already in progress elsewhere.',
        });
        return;
      }
      if (!disposed && !cancelledRef.current && !explicitCloseRef.current) void begin();
    };
    void restore();
    return () => {
      disposed = true;
      cancelledRef.current = true;
      beginGenerationRef.current += 1;
      // Android may destroy the WebView merely because the external browser is
      // foregrounded. Keep the pending flow in storage so the next WebView can
      // show the same code and continue polling. Explicit close() still cancels it.
      if (!recoverableHost || explicitCloseRef.current) {
        const flowId = activeFlowIdRef.current;
        void cancelActiveFlow(flowId).then((cancelled) => {
          if (cancelled && flowId) clearGithubPendingDeviceFlow(flowId);
        });
      }
    };
  }, [
    begin,
    cancelActiveFlow,
    copyPendingCode,

    explicitCloseRef,
    recoverCurrentFlow,
    recoverableHost,
    restoreOwner,
  ]);

  // Poll the backend during the pending phase.
  useEffect(() => {
    if (phase.kind !== 'pending') return;
    let cancelled = false;
    let timer: number | null = null;
    let interval = phase.intervalMs;
    const { flowId, expiresAt } = phase;
    const generation = beginGenerationRef.current;
    const useNativeExpiry = recoverableHost;
    let pollAttempt = 0;
    const isCurrentFlow = () =>
      !cancelled &&
      beginGenerationRef.current === generation &&
      activeFlowIdRef.current === flowId;
    const isCurrentFlowIdentity = () =>
      beginGenerationRef.current === generation && activeFlowIdRef.current === flowId;
    const nextPollDelay = () => {
      const remainingMs = expiresAt - Date.now();
      if (remainingMs <= 0) return useNativeExpiry ? 250 : 0;
      const safetyMs = useNativeExpiry ? 250 : 0;
      return Math.min(interval, Math.max(1, remainingMs - safetyMs));
    };
    const handleTerminalPollFailure = async (message: string) => {
      if (!useNativeExpiry) {
        if (isCurrentFlowIdentity()) {
          clearGithubPendingDeviceFlow(flowId, pendingFlowRef.current?.owner ?? restoreOwner);
          activeFlowIdRef.current = undefined;
          pendingFlowRef.current = null;
          setPhase({ kind: 'error', message });
        }
        return;
      }
      const pending = pendingFlowRef.current;
      const attemptId = pending?.flowId === flowId ? pending.attemptId : phase.attemptId;
      if (attemptId == null) {
        setPhase({ kind: 'error', message });
        return;
      }
      const recovered = await recoverCurrentFlow(true, attemptId);
      if (!isCurrentFlowIdentity()) return;
      if (recovered === 'recovered') return;
      if (recovered === 'unavailable' || recovered === 'authorized' || recovered === 'none') {
        // Keep the owner/attempt marker so retry or explicit close can reconcile
        // the native flow after a temporary lookup failure or foreign successor.
        setPhase({ kind: 'error', message });
        return;
      }
      // Only a confirmed owner-scoped absence permits destructive local cleanup.
      clearGithubPendingDeviceFlow(flowId, pending?.owner ?? restoreOwner);
      activeFlowIdRef.current = undefined;
      pendingFlowRef.current = null;
      setPhase({ kind: 'error', message });
    };
    const tick = async () => {
      const attempt = ++pollAttempt;
      const isCurrent = () => isCurrentFlow() && attempt === pollAttempt;
      if (!isCurrent()) return;
      if (!useNativeExpiry && Date.now() >= expiresAt) {
        let cancelledNative = false;
        try {
          const pending = pendingFlowRef.current;
          const cancelOwner = pending?.flowId === flowId ? pending.owner : undefined;
          const cancelAttemptId = pending?.flowId === flowId ? pending.attemptId : undefined;
          if (cancelOwner && cancelAttemptId != null) {
            await githubDeviceFlowCancel(flowId, cancelOwner, cancelAttemptId);
            cancelledNative = true;
          }
        } catch {
          // Keep the ID so explicit close/retry can attempt cancellation again.
        }
        if (!isCurrent()) return;
        if (cancelledNative) {
          activeFlowIdRef.current = undefined;
          clearGithubPendingDeviceFlow(flowId);
        }
        setPhase({
          kind: 'error',
          message: t('marketplace.oauth.expiredError', {
            defaultValue: 'GitHub authorization expired. Start again.',
          }),
        });
        return;
      }
      try {
        const res = await githubDeviceFlowPoll(flowId);
        if (!isCurrent()) {
          if (res.kind === 'slowDown' && isCurrentFlowIdentity()) {
            interval = githubSlowDownIntervalMs(interval);
            const updatedPending = { ...phase, intervalMs: interval };
            pendingFlowRef.current = updatedPending;
            if (recoverableHost) writeGithubPendingDeviceFlowIfCurrent(updatedPending);
          }
          return;
        }
        if (res.kind === 'authorized') {
          activeFlowIdRef.current = undefined;
          setPhase({ kind: 'success', login: res.login });
          onSuccessRef.current(res.login);
          clearGithubPendingDeviceFlow(flowId);
          window.setTimeout(() => {
            if (!cancelled) onCloseRef.current();
          }, 1200);
        } else if (res.kind === 'slowDown') {
          interval = githubSlowDownIntervalMs(interval);
          const updatedPending = { ...phase, intervalMs: interval };
          pendingFlowRef.current = updatedPending;
          if (recoverableHost) {
            writeGithubPendingDeviceFlowIfCurrent(updatedPending);
          }
          timer = window.setTimeout(
            tick,
            nextPollDelay(),
          );
        } else if (res.kind === 'pending') {
          timer = window.setTimeout(
            tick,
            nextPollDelay(),
          );
        } else {
          if (res.message !== 'save Marketplace credential failed') {
            await handleTerminalPollFailure(res.message);
            if (!isCurrentFlowIdentity()) return;
          } else {
            setPhase({ kind: 'error', message: res.message });
          }
        }
      } catch (err) {
        if (!isCurrent()) return;
        await handleTerminalPollFailure(err instanceof Error ? err.message : String(err));
      }
    };
    timer = window.setTimeout(tick, nextPollDelay());
    const onVisible = () => {
      if (document.visibilityState !== 'visible' || !isCurrentFlow()) return;
      if (timer != null) window.clearTimeout(timer);
      timer = window.setTimeout(tick, 0);
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      cancelled = true;
      pollAttempt += 1;
      if (timer != null) window.clearTimeout(timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [phase, recoverCurrentFlow, recoverableHost, restoreOwner, t]);

  const close = () => {
    explicitCloseRef.current = true;
    cancelledRef.current = true;
    beginGenerationRef.current += 1;

    const flowId = activeFlowIdRef.current;
    if (!flowId && phase.kind === 'starting') {
      const attemptId = startAttemptRef.current;
      if (recoverableHost && attemptId != null) {
        void githubDeviceFlowCurrent(restoreOwner, attemptId)
          .then(async (current) => {
            const resolved = current ?? (await githubDeviceFlowCurrent(restoreOwner));
            if (!resolved) {
              onCloseRef.current();
              return;
            }
            if (resolved.attemptId !== attemptId) {
              setPhase({
                kind: 'error',
                message: 'GitHub authorization belongs to a different flow. Try closing from the active window.',
              });
              return;
            }
            activeFlowIdRef.current = resolved.flowId;
            pendingFlowRef.current = githubPendingDeviceFlowFromStart(
              resolved,
              Date.now(),
              restoreOwner,
              attemptId,
            );
            const pending = pendingFlowRef.current;
            if (pending) writeGithubPendingDeviceFlow(pending);
            const cancelled = await cancelActiveFlow(resolved.flowId);
            if (cancelled) {
              clearGithubPendingDeviceFlow(resolved.flowId, restoreOwner);
              onClose();
            } else {
              setPhase({
                kind: 'error',
                message: 'GitHub authorization is still active. Try closing again shortly.',
              });
            }
          })
          .catch(() => {
            setPhase({
              kind: 'error',
              message: 'GitHub authorization is still starting. Try closing again shortly.',
            });
          });
      } else {
        const pending = recoverableHost
          ? readGithubPendingDeviceFlowForRecovery(restoreOwner)
          : null;
        if (pending) {
          activeFlowIdRef.current = pending.flowId;
          pendingFlowRef.current = pending;
          void cancelActiveFlow(pending.flowId).then((cancelled: boolean) => {
            if (cancelled) {
              clearGithubPendingDeviceFlow(pending.flowId, restoreOwner);
              onClose();
            } else {
              setPhase({
                kind: 'error',
                message: 'GitHub authorization is still active. Try closing again shortly.',
              });
            }
          });
        } else if (!recoverableHost) {
          onCloseRef.current();
        } else {
          onCloseRef.current();
        }
      }
      return;
    }
    void cancelActiveFlow(flowId).then((cancelled: boolean) => {
      if (cancelled) {
        if (flowId) clearGithubPendingDeviceFlow(flowId);
        onClose();
        return;
      }
      setPhase({
        kind: 'error',
        message: 'GitHub authorization is still active. Try closing again shortly.',
      });
    });
  };

  const retry = () => {
    explicitCloseRef.current = false;
    cancelledRef.current = false;
    const pending = pendingFlowRef.current;
    if (
      phase.kind === 'error' &&
      pending &&
      activeFlowIdRef.current === pending.flowId
    ) {
      cancelledRef.current = false;
      setPhase({ kind: 'pending', ...pending });
      return;
    }
    void begin();
  };

  const copyCode = async () => {
    if (phase.kind !== 'pending') return;
    try {
      await copyPendingCode(phase, true, beginGenerationRef.current);
    } catch {
      /* clipboard unavailable */
    }
  };

  const openBrowser = useCallback(async () => {
    if (phase.kind !== 'pending') return;
    const flow = phase;
    const generation = beginGenerationRef.current;
    await copyPendingCode(flow, false, generation);
    if (
      cancelledRef.current ||
      beginGenerationRef.current !== generation ||
      activeFlowIdRef.current !== flow.flowId
    )
      return;
    try {
      await openExternal(flow.verificationUri);
    } catch {
      /* manual fallback remains available */
    }
  }, [copyPendingCode, phase]);

  return (
    <Modal
      onClose={close}
      zIndex={60}
      width="min(440px, 100%)"
      closing={closing}
      overlayClassName={overlayClassName}
      cardClassName="ol-structured-dialog ol-github-login-dialog"
      labelledBy={titleId}
    >
      <div className="ol-github-login-header">
        <div className="ol-github-login-brand">
          <span className="ol-github-login-mark" aria-hidden="true">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" focusable="false">
              <path d="M12 2C6.477 2 2 6.484 2 12.017c0 4.425 2.865 8.18 6.839 9.504.5.092.682-.217.682-.483 0-.237-.008-.868-.013-1.703-2.782.605-3.369-1.343-3.369-1.343-.454-1.158-1.11-1.466-1.11-1.466-.908-.62.069-.608.069-.608 1.003.07 1.53 1.032 1.53 1.032.892 1.53 2.341 1.088 2.91.832.092-.647.35-1.088.636-1.338-2.22-.253-4.555-1.113-4.555-4.951 0-1.093.39-1.988 1.029-2.688-.103-.253-.446-1.272.098-2.65 0 0 .84-.27 2.75 1.026A9.564 9.564 0 0 1 12 6.844a9.59 9.59 0 0 1 2.504.337c1.909-1.296 2.747-1.027 2.747-1.027.546 1.379.202 2.398.1 2.651.64.7 1.028 1.595 1.028 2.688 0 3.848-2.339 4.695-4.566 4.943.359.309.678.92.678 1.855 0 1.338-.012 2.419-.012 2.747 0 .268.18.58.688.482A10.02 10.02 0 0 0 22 12.017C22 6.484 17.522 2 12 2Z" />
            </svg>
          </span>
          <h2 id={titleId} className="ol-github-login-title">
            <HeadingText>{t('marketplace.oauth.title')}</HeadingText>
          </h2>
        </div>
        <Btn
          variant="secondary"
          size="sm"
          iconOnly
          className="ol-github-login-close"
          aria-label={t('common.close')}
          title={t('common.close')}
          onClick={close}
        >
          <XIcon size={15} strokeWidth={2} aria-hidden />
        </Btn>
      </div>

      {/* Fixed min height — shared by all phases, keeping the window size constant. */}
      <div className="ol-github-login-body">
        {phase.kind === 'starting' && (
          <div className="ol-github-login-starting" role="status">
            <span className="ol-github-login-dot" aria-hidden="true" />
            <span>{t('marketplace.oauth.generating')}</span>
          </div>
        )}

        {phase.kind === 'pending' && (
          <div className="ol-github-login-pending">
            <p className="ol-github-login-hint">
              {t('marketplace.oauth.browserHint', { uri: phase.verificationUri })}
            </p>
            <div className="ol-github-login-code-card">
              <span className="ol-github-login-code">{phase.userCode}</span>
              <Btn
                variant="secondary"
                size="sm"
                className="ol-github-login-copy-btn"
                data-copied={copied || undefined}
                onClick={() => void copyCode()}
              >
                <Icon name={copied ? 'check' : 'copy'} size={14} />
                <span>{copied ? t('marketplace.oauth.copied') : t('marketplace.oauth.copyBtn')}</span>
              </Btn>
            </div>
            <div className="ol-github-login-status-row" role="status" aria-live="polite">
              <span className="ol-github-login-status-pill">
                <span className="ol-github-login-dot" aria-hidden="true" />
                <span>{t('marketplace.oauth.waiting')}</span>
              </span>
            </div>
            <div className="ol-github-login-footer">
              <Btn variant="ghost" size="sm" onClick={close}>
                {t('marketplace.oauth.cancelBtn')}
              </Btn>
              <Btn
                variant="primary"
                size="sm"
                onClick={() => void openBrowser()}
              >
                <Icon name="external" size={14} />
                <span>{t('marketplace.oauth.openBrowserBtn')}</span>
              </Btn>
            </div>
          </div>
        )}

        {phase.kind === 'success' && (
          <div className="ol-github-login-success" role="status" aria-live="polite">
            <span className="ol-github-login-success-badge" aria-hidden="true">
              <CircleCheckIcon size={26} strokeWidth={2} />
            </span>
            <p className="ol-github-login-success-title">
              <HeadingText>{t('marketplace.oauth.successAs', { login: phase.login })}</HeadingText>
            </p>
            <span className="ol-github-login-account-handle ol-text-ellipsis">@{phase.login}</span>
          </div>
        )}

        {phase.kind === 'error' && (() => {
          const friendly = toUserFacingError(phase.message, 'marketplace');
          return (
            <div className="ol-github-login-error">
              <EmptyState
                size="card"
                kind="failed"
                icon={friendly.isOffline ? 'wifi-off' : 'circle-alert'}
                title={friendly.title}
                details={friendly.details}
              />
              <div className="ol-github-login-footer">
                <Btn variant="ghost" size="sm" onClick={close}>
                  {t('marketplace.oauth.closeBtn')}
                </Btn>
                <Btn variant="primary" size="sm" onClick={retry}>
                  {t('marketplace.oauth.retryBtn')}
                </Btn>
              </div>
            </div>
          );
        })()}
      </div>
    </Modal>
  );
}
