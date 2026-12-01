//! Host adapter for the core Voice Edit Session state machine (Issue #900).
//! Core owns drafts and phases; Host binds every asynchronous operation to its
//! originating session and keeps native writes behind the commit reservation.

use super::Inner;
use crate::types::InsertStatus;
use openless_core::{
    DictationOutputTarget, DictationSession, DictationStartOptions, HistoryInsertStatus,
    HistorySource, PolishMode, SessionId, TextSelection, VoiceEditPhase, VoiceEditSession,
    VoiceEditSnapshot,
};
use std::sync::Arc;

#[derive(Clone)]
struct PendingCommitReconciliation {
    session_id: SessionId,
    revision: u64,
    raw: String,
    text: String,
    duration: u64,
    insert_status: HistoryInsertStatus,
}

#[derive(Default)]
pub(crate) struct VoiceEditHostState {
    pub(crate) session: Option<VoiceEditSession>,
    pub(crate) pending_start_id: Option<SessionId>,
    pub(crate) dictation_session_id: Option<SessionId>,
    pub(crate) finishing_initial_dictation: bool,
    /// Initial recorder start currently in flight for this voice-edit session.
    initial_recording_start_id: Option<SessionId>,
    /// Existing overlay recorder fenced while the voice-edit backend starts.
    initial_recording_id: Option<SessionId>,
    /// Whole-session cancellation won while the initial recorder was starting.
    cancelled_initial_recording_start: Option<SessionId>,
    /// A late initial recorder whose cancellation failed, retained for retry.
    pending_cancelled_initial_recording: Option<(SessionId, SessionId)>,
    pub(crate) target: Option<VoiceEditNativeTarget>,
    pub(crate) original_text: String,
    pub(crate) duration_ms: u64,
    instruction_id: Option<SessionId>,
    /// Cancellation requested while an instruction recorder was still starting.
    cancelled_instruction_id: Option<SessionId>,
    /// A late recorder that cancellation could not yet release, fenced by the
    /// instruction that owns the cancellation intent so it remains retryable.
    pending_cancelled_recording: Option<(SessionId, SessionId)>,
    /// Native replacement succeeded, but terminal history persistence still
    /// needs reconciliation. Never retry the native replacement blindly.
    pending_commit_reconciliation: Option<PendingCommitReconciliation>,
}

#[derive(Clone)]
pub(crate) enum VoiceEditNativeTarget {
    #[cfg(target_os = "android")]
    Android { generation: i64 },
    #[cfg(not(target_os = "android"))]
    Desktop {
        target: crate::host_document::NativeVoiceEditTarget,
    },
}

fn current_session(
    host: &mut VoiceEditHostState,
    id: SessionId,
) -> Result<&mut VoiceEditSession, String> {
    let session = host
        .session
        .as_mut()
        .ok_or_else(|| "voiceEditSessionUnavailable".to_string())?;
    if session.session_id() != id {
        return Err("voiceEditSessionChanged".into());
    }
    Ok(session)
}

pub(super) async fn start(inner: &Arc<Inner>) -> Result<VoiceEditSnapshot, String> {
    start_with_recording(inner, None).await
}

pub(super) async fn from_overlay(inner: &Arc<Inner>) -> Result<VoiceEditSnapshot, String> {
    let recording = inner.backend.snapshot().dictation;
    if !matches!(
        recording.phase,
        openless_core::DictationPhase::Starting | openless_core::DictationPhase::Recording
    ) || inner.backend.dictation_output_target() != Some(DictationOutputTarget::Undecided)
    {
        return Err("voiceEditInitialDictationUnavailable".into());
    }
    let recording_id = recording
        .session_id
        .ok_or_else(|| "voiceEditDictationUnavailable".to_string())?;
    let snapshot = start_with_recording(inner, Some(recording_id)).await?;
    finish_dictation(inner, snapshot.session_id).await
}

async fn start_with_recording(
    inner: &Arc<Inner>,
    existing_recording: Option<SessionId>,
) -> Result<VoiceEditSnapshot, String> {
    if !inner.backend.get_preferences().voice_edit_enabled {
        return Err("voiceEditDisabled".into());
    }
    let start_id = SessionId::new();
    {
        let mut host = inner.voice_edit_host.lock();
        if host.pending_start_id.is_some()
            || host.dictation_session_id.is_some()
            || host.initial_recording_start_id.is_some()
            || host.initial_recording_id.is_some()
            || host.cancelled_initial_recording_start.is_some()
            || host.pending_cancelled_initial_recording.is_some()
            || host.cancelled_instruction_id.is_some()
            || host.pending_cancelled_recording.is_some()
            || host.pending_commit_reconciliation.is_some()
            || host.session.as_ref().is_some_and(|s| {
                !matches!(
                    s.snapshot().phase,
                    VoiceEditPhase::Completed | VoiceEditPhase::Cancelled
                )
            })
        {
            return Err("voiceEditSessionBusy".into());
        }
        host.pending_start_id = Some(start_id);
    }
    let capture = tokio::time::timeout(
        std::time::Duration::from_millis(1500),
        tokio::task::spawn_blocking(capture_target),
    )
    .await
    .map_err(|_| "voiceEditTargetUnavailable".to_string())
    .and_then(|result| result.map_err(|error| format!("voiceEditTargetCaptureFailed:{error}")))
    .and_then(|result| result);
    let session_id = {
        let mut host = inner.voice_edit_host.lock();
        if host.pending_start_id != Some(start_id) {
            return Err("voiceEditSessionChanged".into());
        }
        host.pending_start_id = None;
        let (text, selection, target) = capture?;
        let session = VoiceEditSession::start(text, selection).map_err(|e| e.to_string())?;
        let id = session.session_id();
        let original = original_body(&session.snapshot());
        host.session = Some(session);
        host.target = Some(target);
        host.dictation_session_id = None;
        host.finishing_initial_dictation = false;
        host.initial_recording_start_id = None;
        host.initial_recording_id = None;
        host.cancelled_initial_recording_start = None;
        host.pending_cancelled_initial_recording = None;
        host.original_text = original;
        host.duration_ms = 0;
        host.instruction_id = None;
        host.cancelled_instruction_id = None;
        host.pending_cancelled_recording = None;
        host.pending_commit_reconciliation = None;
        id
    };
    if existing_recording.is_some() {
        let mut host = inner.voice_edit_host.lock();
        if !current_session(&mut host, session_id)
            .is_ok_and(|session| session.snapshot().phase == VoiceEditPhase::Dictating)
        {
            return Err("voiceEditSessionChanged".into());
        }
        // The overlay recorder already exists. Fence its ownership before the
        // backend handoff so whole-session cancellation can cancel this exact
        // recorder while start() is still awaiting.
        host.initial_recording_start_id = Some(session_id);
        host.initial_recording_id = existing_recording;
    }
    if let Err(_error) = inner.backend.start().await {
        let cancelled = cancel(inner, Some(session_id)).await;
        if cancelled.is_ok() {
            let mut host = inner.voice_edit_host.lock();
            if host.initial_recording_start_id == Some(session_id) {
                host.initial_recording_start_id = None;
                host.initial_recording_id = None;
                host.cancelled_initial_recording_start = None;
            }
        }
        return Err("voiceEditSessionStartFailed".into());
    }
    if existing_recording.is_none() {
        let mut host = inner.voice_edit_host.lock();
        if !current_session(&mut host, session_id)
            .is_ok_and(|session| session.snapshot().phase == VoiceEditPhase::Dictating)
        {
            return Err("voiceEditSessionChanged".into());
        }
        host.initial_recording_start_id = Some(session_id);
    }
    let persisted = {
        let host = inner.voice_edit_host.lock();
        persist_history(&inner.backend, session_id, &host.original_text, "", 0, HistoryInsertStatus::NotRequested)
    };
    if let Err(error) = persisted {
        let _ = cancel(inner, Some(session_id)).await;
        // History persistence failed before the recorder-start future was
        // created, so no late recorder can consume this cancellation marker.
        // Retire it here without changing the late-start fencing below.
        let mut host = inner.voice_edit_host.lock();
        if host.cancelled_initial_recording_start == Some(session_id) {
            host.cancelled_initial_recording_start = None;
        }
        return Err(error);
    }
    {
        let mut host = inner.voice_edit_host.lock();
        if !current_session(&mut host, session_id)
            .is_ok_and(|session| session.snapshot().phase == VoiceEditPhase::Dictating)
        {
            // Cancellation can win after the marker is published but before
            // the recorder-start future exists. There is no late result to
            // consume this tombstone on this path, so retire it here; the
            // actual await path still keeps it until its recorder ID arrives.
            if host.cancelled_initial_recording_start == Some(session_id) {
                host.cancelled_initial_recording_start = None;
            }
            return Err("voiceEditSessionChanged".into());
        }
        host.initial_recording_start_id = Some(session_id);
    }
    let recording = match existing_recording {
        Some(id) => Ok(id),
        None => inner
            .backend
            .start_dictation_with_options(DictationStartOptions {
                insert_text: false,
                output_target: DictationOutputTarget::VoiceEdit,
                ..DictationStartOptions::default()
            })
            .await,
    };
    if recording.is_err() {
        let mut host = inner.voice_edit_host.lock();
        if host.initial_recording_start_id == Some(session_id) {
            host.initial_recording_start_id = None;
            host.initial_recording_id = None;
        }
        if host.cancelled_initial_recording_start == Some(session_id) {
            host.cancelled_initial_recording_start = None;
        }
    }
    let recording_id = match recording {
        Ok(id) => id,
        Err(_error) => {
            let _ = cancel(inner, Some(session_id)).await;
            return Err("voiceEditInitialDictationFailed".into());
        }
    };
    let snapshot = {
        let mut host = inner.voice_edit_host.lock();
        if host.cancelled_initial_recording_start == Some(session_id) {
            // Whole-session cancellation won before the recorder ID arrived.
            // Fence this exact late recorder and retain it if teardown fails.
            host.cancelled_initial_recording_start = None;
            host.initial_recording_start_id = None;
            host.initial_recording_id = None;
            host.pending_cancelled_initial_recording = Some((session_id, recording_id));
            None
        } else if host.initial_recording_start_id == Some(session_id)
            && current_session(&mut host, session_id)
                .is_ok_and(|session| session.snapshot().phase == VoiceEditPhase::Dictating)
        {
            let snapshot = host
                .session
                .as_ref()
                .expect("current session was just checked")
                .snapshot();
            host.initial_recording_start_id = None;
            host.initial_recording_id = None;
            host.dictation_session_id = Some(recording_id);
            inner.host.set_voice_edit_interactive(true);
            Some(snapshot)
        } else {
            host.initial_recording_start_id = None;
            if host.initial_recording_id != Some(recording_id) {
                host.initial_recording_id = None;
            }
            None
        }
    };
    let Some(snapshot) = snapshot else {
        let _ = inner.backend.cancel_dictation(Some(recording_id)).await;
        let still_owned = inner.backend.snapshot().dictation.session_id == Some(recording_id);
        if !still_owned {
            let mut host = inner.voice_edit_host.lock();
            if host.pending_cancelled_initial_recording == Some((session_id, recording_id)) {
                host.pending_cancelled_initial_recording = None;
            }
            if host.initial_recording_id == Some(recording_id) {
                host.initial_recording_id = None;
            }
        }
        if still_owned {
            return Err("voiceEditInstructionUnavailable".into());
        }
        return Err("voiceEditSessionChanged".into());
    };
    Ok(snapshot)
}

pub(super) async fn finish_dictation(
    inner: &Arc<Inner>,
    id: SessionId,
) -> Result<VoiceEditSnapshot, String> {
    let recording_id = {
        let mut host = inner.voice_edit_host.lock();
        if current_session(&mut host, id)?.snapshot().phase != VoiceEditPhase::Dictating {
            return Err("voiceEditInitialDictationUnavailable".into());
        }
        if host.finishing_initial_dictation {
            return Err("voiceEditSessionBusy".into());
        }
        let recording_id = host
            .dictation_session_id
            .ok_or_else(|| "voiceEditDictationUnavailable".to_string())?;
        host.finishing_initial_dictation = true;
        recording_id
    };
    let result = inner
        .backend
        .stop_dictation_session_with_options(
            Some(recording_id),
            openless_core::DictationStopOptions::default(),
            Some(DictationOutputTarget::VoiceEdit),
        )
        .await;
    release_recording(inner, id, recording_id);
    let result = match result {
        Ok(result) => result,
        Err(_error) => {
            let _ = cancel(inner, Some(id)).await;
            return Err("voiceEditInitialDictationFailed".into());
        }
    };
    let draft = {
        let mut host = inner.voice_edit_host.lock();
        let mut candidate = current_session(&mut host, id)?.clone();
        match candidate.finish_dictation(non_empty_or_fallback(
            &result.polished_text,
            &result.raw_text,
        )) {
            Ok(()) => {
                let snapshot = candidate.snapshot();
                let original_text = original_body(&snapshot);
                let persisted = persist_history(
                    &inner.backend,
                    id,
                    &original_text,
                    snapshot.context.as_ref().map(|c| c.preview.as_str()).unwrap_or_default(),
                    result.duration_ms,
                    HistoryInsertStatus::NotRequested,
                );
                // Install the ready candidate even when history persistence fails: the
                // preview remains available for retry and later persistence attempts.
                host.original_text = original_text;
                host.duration_ms = result.duration_ms;
                host.session = Some(candidate);
                persisted.map(|()| snapshot)
            }
            Err(_error) => Err("voiceEditDraftRejected".into()),
        }
    };
    if draft.is_err() {
        let should_cancel = {
            let mut host = inner.voice_edit_host.lock();
            host.session.as_ref().is_some_and(|session| {
                session.session_id() == id && session.snapshot().phase == VoiceEditPhase::Dictating
            })
        };
        if should_cancel {
            let _ = cancel(inner, Some(id)).await;
        }
    }
    draft
}

pub(super) async fn start_instruction(
    inner: &Arc<Inner>,
    id: SessionId,
) -> Result<VoiceEditSnapshot, String> {
    start_instruction_with_options(inner, id, None, None).await
}

pub(super) async fn start_instruction_with_options(
    inner: &Arc<Inner>,
    id: SessionId,
    instruction_id: Option<SessionId>,
    expected_revision: Option<u64>,
) -> Result<VoiceEditSnapshot, String> {
    let instruction_id = instruction_id.unwrap_or_else(SessionId::new);
    {
        let mut host = inner.voice_edit_host.lock();
        begin_instruction(&mut host, id, instruction_id, expected_revision, false)?;
    }
    let recording_id = match inner.backend.start_dictation_with_options(DictationStartOptions {
        insert_text: false,
        output_target: DictationOutputTarget::VoiceEdit,
        ..DictationStartOptions::default()
    }).await {
        Ok(recording_id) => recording_id,
        Err(_) => {
            return Err(recover_after_instruction_error(inner, id, instruction_id,
                "voiceEditInstructionUnavailable"));
        }
    };
    let cancellation_requested = {
        let mut host = inner.voice_edit_host.lock();
        if host.cancelled_instruction_id == Some(instruction_id) {
            // The cancel arrived before the backend returned its recorder ID.
            // Retain that identity separately from any successor instruction.
            host.cancelled_instruction_id = None;
            host.pending_cancelled_recording = Some((instruction_id, recording_id));
            true
        } else if current_instruction(&mut host, id, instruction_id).is_ok() {
            host.dictation_session_id = Some(recording_id);
            return host_snapshot(&host)
                .ok_or_else(|| "voiceEditSessionUnavailable".to_string());
        } else {
            false
        }
    };
    if cancellation_requested {
        let _cancelled = inner.backend.cancel_dictation(Some(recording_id)).await;
        let still_owned = inner.backend.snapshot().dictation.session_id == Some(recording_id);
        if !still_owned {
            let mut host = inner.voice_edit_host.lock();
            if host.pending_cancelled_recording == Some((instruction_id, recording_id)) {
                host.pending_cancelled_recording = None;
            }
        }
        if still_owned {
            return Err("voiceEditInstructionUnavailable".into());
        }
        return Err("voiceEditInstructionChanged".into());
    }
    let _ = inner.backend.cancel_dictation(Some(recording_id)).await;
    Err("voiceEditInstructionChanged".into())
}

pub(super) async fn finish_instruction(
    inner: &Arc<Inner>,
    id: SessionId,
) -> Result<VoiceEditSnapshot, String> {
    finish_instruction_with_id(inner, id, None).await
}

pub(super) async fn finish_instruction_with_id(
    inner: &Arc<Inner>,
    id: SessionId,
    expected_instruction_id: Option<SessionId>,
) -> Result<VoiceEditSnapshot, String> {
    // Capture identity, revision and complete model input atomically, before ASR.
    let (recording_id, instruction_id, context) = {
        let mut host = inner.voice_edit_host.lock();
        let instruction_id = host.instruction_id
            .ok_or_else(|| "voiceEditInstructionUnavailable".to_string())?;
        if expected_instruction_id.is_some_and(|expected| expected != instruction_id) {
            return Err("voiceEditInstructionChanged".into());
        }
        let recording_id = host.dictation_session_id
            .ok_or_else(|| "voiceEditInstructionUnavailable".to_string())?;
        let session = current_instruction(&mut host, id, instruction_id)?;
        let context = session.snapshot().context
            .ok_or_else(|| "voiceEditDraftUnavailable".to_string())?;
        session.begin_applying().map_err(|_| "voiceEditSessionBusy".to_string())?;
        (recording_id, instruction_id, context)
    };
    let result = inner.backend.stop_dictation_session(recording_id).await;
    release_recording(inner, id, recording_id);
    let result = match result {
        Ok(result) => result,
        Err(_) => return Err(recover_after_instruction_error(inner, id, instruction_id,
            "voiceEditInstructionUnavailable")),
    };
    {
        let mut host = inner.voice_edit_host.lock();
        current_instruction(&mut host, id, instruction_id)?;
    }
    let raw = non_empty_or_fallback(&result.raw_text, &result.polished_text);
    let polished = non_empty_or_fallback(&result.polished_text, &result.raw_text);
    let generated = inner.backend.services().selection_voice
        .voice_edit_plan(openless_core::domains::VoiceEditPlanRequest {
            session_id: id,
            field_context: context.field_text,
            draft: context.preview,
            instruction_raw: raw.clone(),
            instruction_polished: polished,
        }).await;
    complete_instruction(inner, id, instruction_id, context.preview_revision, raw, generated)
}

fn current_instruction(
    host: &mut VoiceEditHostState,
    id: SessionId,
    instruction_id: SessionId,
) -> Result<&mut VoiceEditSession, String> {
    if host.instruction_id != Some(instruction_id) {
        return Err("voiceEditInstructionChanged".into());
    }
    current_session(host, id)
}

fn begin_instruction(
    host: &mut VoiceEditHostState,
    id: SessionId,
    instruction_id: SessionId,
    expected_revision: Option<u64>,
    applying: bool,
) -> Result<openless_core::VoiceEditContext, String> {
    // A recorder whose cancellation failed remains host-owned until retried.
    if host.pending_cancelled_recording.is_some() {
        return Err("voiceEditSessionBusy".into());
    }
    // A cancelled start may still return a recorder; its identity is fenced by
    // cancelled_instruction_id and must not block a successor typed operation.
    if host.instruction_id.is_some() || host.dictation_session_id.is_some() {
        return Err("voiceEditSessionBusy".into());
    }
    let session = current_session(host, id)?;
    let context = session.snapshot().context
        .ok_or_else(|| "voiceEditDraftUnavailable".to_string())?;
    if expected_revision.is_some_and(|revision| revision != context.preview_revision) {
        return Err("voiceEditPreviewChanged".into());
    }
    session.enter_editing().map_err(|_| "voiceEditSessionBusy".to_string())?;
    if applying {
        session.begin_applying().map_err(|_| "voiceEditSessionBusy".to_string())?;
    }
    host.instruction_id = Some(instruction_id);
    Ok(context)
}

fn recover_after_instruction_error(
    inner: &Arc<Inner>,
    id: SessionId,
    instruction_id: SessionId,
    error: &str,
) -> String {
    let mut host = inner.voice_edit_host.lock();
    if host.cancelled_instruction_id == Some(instruction_id) {
        host.cancelled_instruction_id = None;
        return error.to_string();
    }
    match current_instruction(&mut host, id, instruction_id) {
        Ok(session) => {
            let _ = session.recover_instruction();
            host.instruction_id = None;
            error.to_string()
        }
        Err(error) => error,
    }
}

fn complete_instruction(
    inner: &Arc<Inner>,
    id: SessionId,
    instruction_id: SessionId,
    revision: u64,
    raw: String,
    generated: Result<openless_core::domains::VoiceEditPlanResult, openless_core::BackendError>,
) -> Result<VoiceEditSnapshot, String> {
    let mut host = inner.voice_edit_host.lock();
    if host.cancelled_instruction_id == Some(instruction_id) {
        // This exact cancelled provider request owns the marker. Clear only
        // that marker; a successor instruction remains fully fenced and intact.
        host.cancelled_instruction_id = None;
        return Err("voiceEditInstructionChanged".into());
    }
    let session = current_instruction(&mut host, id, instruction_id)?;
    // Build a private candidate, persist it, then install it while holding the
    // same ownership lock. A failed plan/store never mutates live preview history.
    let mut candidate = session.clone();
    let applied = generated.map_err(|_| "voiceEditPlanFailed".to_string()).and_then(|generated| {
        candidate.apply_instruction_at_revision(revision, raw,
            generated.instruction_polished, generated.plan).map_err(|error| match error {
                openless_core::VoiceEditError::PreviewChanged => "voiceEditPreviewChanged".to_string(),
                _ => "voiceEditPlanRejected".to_string(),
            })
    });
    if let Err(error) = applied {
        let _ = session.recover_instruction();
        host.instruction_id = None;
        return Err(error);
    }
    let snapshot = candidate.snapshot();
    // Identical output is not a new revision and must retain the redo branch.
    if candidate.preview_revision().ok() != Some(revision) {
        if let Err(error) = persist_history(&inner.backend, id, &host.original_text,
            snapshot.context.as_ref().map(|c| c.preview.as_str()).unwrap_or_default(),
            host.duration_ms, HistoryInsertStatus::NotRequested) {
            let _ = current_instruction(&mut host, id, instruction_id)?.recover_instruction();
            host.instruction_id = None;
            return Err(error);
        }
    }
    host.session = Some(candidate);
    host.instruction_id = None;
    Ok(snapshot)
}

fn release_recording(inner: &Arc<Inner>, id: SessionId, recording_id: SessionId) {
    let mut host = inner.voice_edit_host.lock();
    if host.session.as_ref().map(VoiceEditSession::session_id) == Some(id)
        && host.dictation_session_id == Some(recording_id)
    {
        host.dictation_session_id = None;
        host.finishing_initial_dictation = false;
    }
}

pub(super) async fn apply_text_instruction(
    inner: &Arc<Inner>,
    id: SessionId,
    instruction: String,
    instruction_id: Option<SessionId>,
    expected_revision: Option<u64>,
) -> Result<VoiceEditSnapshot, String> {
    let instruction = instruction.trim().to_string();
    if instruction.is_empty() {
        return Err("voiceEditInstructionEmpty".into());
    }
    let instruction_id = instruction_id.unwrap_or_else(SessionId::new);
    let context = {
        let mut host = inner.voice_edit_host.lock();
        begin_instruction(&mut host, id, instruction_id, expected_revision, true)?
    };
    let generated = inner.backend.services().selection_voice
        .voice_edit_plan(openless_core::domains::VoiceEditPlanRequest {
            session_id: id,
            field_context: context.field_text,
            draft: context.preview,
            instruction_raw: instruction.clone(),
            instruction_polished: instruction.clone(),
        }).await;
    complete_instruction(inner, id, instruction_id, context.preview_revision, instruction, generated)
}

/// Cancel just this instruction. The provider may keep running; its result and
/// cleanup are fenced by instruction_id and cannot overwrite a successor.
pub(super) async fn cancel_instruction(
    inner: &Arc<Inner>,
    id: SessionId,
    instruction_id: SessionId,
) -> Result<VoiceEditSnapshot, String> {
    let recording_id = {
        let mut host = inner.voice_edit_host.lock();
        let pending_recording = host.pending_cancelled_recording;
        if pending_recording.is_some_and(|(owner, _)| owner == instruction_id) {
            pending_recording.map(|(_, recording_id)| recording_id)
        } else {
            // A pending recorder owned by another, already-cancelled instruction
            // is independent cleanup state. Do not let it reject cancellation
            // of the current instruction or let its cleanup target this one.
            let recording_id = host.dictation_session_id;
            let phase = current_instruction(&mut host, id, instruction_id)?.snapshot().phase;
            if let Some(recording_id) = recording_id {
                if phase != VoiceEditPhase::DraftReady {
                    current_instruction(&mut host, id, instruction_id)?
                        .recover_instruction().map_err(|_| "voiceEditInstructionUnavailable".to_string())?;
                }
                // Invalidate result admission before awaiting recorder cleanup.
                // Retain the exact owner/recorder pair so a failed cleanup can
                // be retried only by this cancellation request.
                host.pending_cancelled_recording = Some((instruction_id, recording_id));
                host.instruction_id = None;
            } else {
                current_instruction(&mut host, id, instruction_id)?
                    .recover_instruction().map_err(|_| "voiceEditInstructionUnavailable".to_string())?;
                if phase == VoiceEditPhase::Editing {
                    // Keep the instruction identity as a cancellation intent
                    // until the recorder's late start result is fenced and
                    // handled. Applying requests have no recorder start to
                    // fence, so they must not leave a close barrier behind.
                    host.cancelled_instruction_id = Some(instruction_id);
                }
                host.instruction_id = None;
            }
            recording_id
        }
    };
    if let Some(recording_id) = recording_id {
        let _cancelled = inner.backend.cancel_dictation(Some(recording_id)).await;
        let still_owned = inner.backend.snapshot().dictation.session_id == Some(recording_id);
        if still_owned {
            return Err("voiceEditInstructionUnavailable".to_string());
        }
        let mut host = inner.voice_edit_host.lock();
        if host.pending_cancelled_recording == Some((instruction_id, recording_id)) {
            host.pending_cancelled_recording = None;
            if host.session.as_ref().map(VoiceEditSession::session_id) == Some(id)
                && host.dictation_session_id == Some(recording_id)
            {
                host.dictation_session_id = None;
                host.finishing_initial_dictation = false;
            }
        } else if host.session.as_ref().map(VoiceEditSession::session_id) == Some(id)
            && host.dictation_session_id == Some(recording_id)
        {
            host.dictation_session_id = None;
            host.finishing_initial_dictation = false;
        }
        if host.instruction_id == Some(instruction_id) {
            host.instruction_id = None;
        }
        drop(host);
        // The authoritative snapshot is the cleanup result. An adapter can
        // report an error after it has already released this exact recorder.
    }
    // Re-read only this session after recorder cleanup, not a replacement session.
    let mut host = inner.voice_edit_host.lock();
    current_session(&mut host, id)?;
    host_snapshot(&host).ok_or_else(|| "voiceEditSessionUnavailable".to_string())
}

pub(super) async fn undo_preview(inner: &Arc<Inner>, id: SessionId) -> Result<VoiceEditSnapshot, String> {
    let mut host = inner.voice_edit_host.lock();
    let session = current_session(&mut host, id)?;
    session.undo_preview().map_err(|_| "voiceEditHistoryUnavailable".to_string())?;
    Ok(session.snapshot())
}

pub(super) async fn redo_preview(inner: &Arc<Inner>, id: SessionId) -> Result<VoiceEditSnapshot, String> {
    let mut host = inner.voice_edit_host.lock();
    let session = current_session(&mut host, id)?;
    session.redo_preview().map_err(|_| "voiceEditHistoryUnavailable".to_string())?;
    Ok(session.snapshot())
}

pub(super) async fn commit(inner: &Arc<Inner>, id: SessionId) -> Result<VoiceEditSnapshot, String> {
    commit_at_revision(inner, id, None).await
}

pub(super) async fn commit_at_revision(
    inner: &Arc<Inner>,
    id: SessionId,
    expected_revision: Option<u64>,
) -> Result<VoiceEditSnapshot, String> {
    // A successful native write followed by a history failure leaves the
    // session in Committing with this ticket. Reconcile only the history row;
    // never repeat the external replacement on a retry.
    {
        let mut host = inner.voice_edit_host.lock();
        if let Some(pending) = host.pending_commit_reconciliation.clone() {
            if pending.session_id != id {
                return Err("voiceEditSessionChanged".into());
            }
            if expected_revision.is_some_and(|revision| revision != pending.revision) {
                return Err("voiceEditPreviewChanged".into());
            }
            persist_history(
                &inner.backend,
                pending.session_id,
                &pending.raw,
                &pending.text,
                pending.duration,
                pending.insert_status,
            )?;
            let session = current_session(&mut host, id)?;
            session.complete_commit().map_err(|e| e.to_string())?;
            let snapshot = session.snapshot();
            host.pending_commit_reconciliation = None;
            inner.host.set_voice_edit_interactive(false);
            return Ok(snapshot);
        }
    }

    let (ticket, target, raw, duration, revision) = {
        let mut host = inner.voice_edit_host.lock();
        let target = host
            .target
            .clone()
            .ok_or_else(|| "voiceEditTargetUnavailable".to_string())?;
        let raw = host.original_text.clone();
        let duration = host.duration_ms;
        let (ticket, revision) = {
            let session = current_session(&mut host, id)?;
            let ticket = match expected_revision {
                Some(revision) => session.begin_commit_at_revision(revision),
                None => session.begin_commit(), // Legacy IPC callers predate preview revisions.
            }.map_err(|error| match error {
                openless_core::VoiceEditError::PreviewChanged => "voiceEditPreviewChanged".to_string(),
                _ => "voiceEditSessionBusy".to_string(),
            })?;
            let revision = session
                .preview_revision()
                .map_err(|_| "voiceEditSessionUnavailable".to_string())?;
            (ticket, revision)
        };
        (ticket, target, raw, duration, revision)
    };
    if let Err(error) = persist_history(&inner.backend, id, &raw, &ticket.text, duration, HistoryInsertStatus::NotRequested) {
        let mut host = inner.voice_edit_host.lock();
        let _ = current_session(&mut host, id)?.recover_commit();
        return Err(error);
    }
    let writer = Arc::clone(inner);
    let text = ticket.text.clone();
    let outcome = tokio::task::spawn_blocking(move || apply_native_target(&writer, &target, &text))
        .await
        .map_err(|error| format!("voiceEditReplaceFailed:{error}"))
        .and_then(|result| result);
    let mut host = inner.voice_edit_host.lock();
    let insert_status = match outcome {
        Ok(status) => status,
        Err(error) => {
            let session = current_session(&mut host, id)?;
            let _ = session.recover_commit();
            #[cfg(target_os = "android")]
            let _ = inner.host.show_voice_edit();
            return Err(error);
        }
    };
    if let Err(error) = persist_history(&inner.backend, ticket.session_id, &raw, &ticket.text, duration, insert_status) {
        // The external write has already happened. Preserve that provenance and
        // leave the commit reserved until the terminal history row is repaired;
        // recovering here would make a retry repeat native replacement blindly.
        host.pending_commit_reconciliation = Some(PendingCommitReconciliation {
            session_id: ticket.session_id,
            revision,
            raw,
            text: ticket.text,
            duration,
            insert_status,
        });
        return Err(error);
    }
    let session = current_session(&mut host, id)?;
    session.complete_commit().map_err(|e| e.to_string())?;
    let snapshot = session.snapshot();
    inner.host.set_voice_edit_interactive(false);
    drop(host);
    Ok(snapshot)
}

pub(super) async fn cancel(
    inner: &Arc<Inner>,
    id: Option<SessionId>,
) -> Result<Option<VoiceEditSnapshot>, String> {
    let (recording_id, snapshot) = {
        let mut host = inner.voice_edit_host.lock();
        if let Some(id) = id {
            let _ = current_session(&mut host, id)?;
        }
        let pending_initial_recorder_start = host.initial_recording_start_id.is_some();
        let existing_overlay_recorder = host.initial_recording_id.is_some();
        let pending_recorder_start = host.dictation_session_id.is_none()
            && host.instruction_id.is_some()
            && host.session.as_ref().is_some_and(|session| {
                session.snapshot().phase == VoiceEditPhase::Editing
            });
        if let Some(session) = host.session.as_mut() {
            if !matches!(
                session.snapshot().phase,
                VoiceEditPhase::Completed | VoiceEditPhase::Cancelled
            ) {
                session.cancel().map_err(|e| e.to_string())?;
            }
        }
        host.pending_start_id = None;
        let instruction_id = host.instruction_id;
        if pending_initial_recorder_start {
            if !existing_overlay_recorder {
                // Preserve the exact session so a recorder returned after this
                // cancel is fenced and routed through initial-recorder cleanup.
                // Clear the in-flight marker now: the start future may be dropped,
                // and a dropped future cannot perform the late-result cleanup that
                // would otherwise make can_close stay busy forever.
                host.cancelled_initial_recording_start = host.initial_recording_start_id;
            }
            // An overlay recorder has an authoritative ID already. Keep that
            // ownership handle for cleanup, but do not create a late-result
            // tombstone for a future that does not exist.
            host.initial_recording_start_id = None;
        } else if pending_recorder_start {
            // Preserve the exact in-flight instruction so a recorder returned
            // after this cancel is routed through the same cleanup state
            // machine as cancel_instruction. Applying requests have no
            // recorder to fence and must not block close or a new session.
            host.cancelled_instruction_id = instruction_id;
        } else {
            host.cancelled_instruction_id = None;
        }
        host.instruction_id = None;
        let snapshot = host.session.as_ref().map(VoiceEditSession::snapshot);
        host.target = None;
        inner.host.set_voice_edit_interactive(false);
        (
            host.dictation_session_id
                .or_else(|| host.pending_cancelled_recording.map(|(_, recording_id)| recording_id))
                .or_else(|| host.initial_recording_id)
                .or_else(|| {
                    host.pending_cancelled_initial_recording
                        .map(|(_, recording_id)| recording_id)
                }),
            snapshot,
        )
    };
    if let Some(recording_id) = recording_id {
        let _result = inner.backend.cancel_dictation(Some(recording_id)).await;
        // Core can release ownership before adapter cleanup reports an error.
        // Keep a retry handle only while this exact backend session is still live.
        let still_owned = inner.backend.snapshot().dictation.session_id == Some(recording_id);
        if still_owned {
            return Err("voiceEditInstructionUnavailable".into());
        }
        let mut host = inner.voice_edit_host.lock();
        if host.dictation_session_id == Some(recording_id) {
            host.dictation_session_id = None;
            host.finishing_initial_dictation = false;
        }
        if host.pending_cancelled_recording
            .is_some_and(|(_, pending_id)| pending_id == recording_id)
        {
            host.pending_cancelled_recording = None;
        }
        if host.pending_cancelled_initial_recording
            .is_some_and(|(_, pending_id)| pending_id == recording_id)
        {
            host.pending_cancelled_initial_recording = None;
        }
        if host.initial_recording_id == Some(recording_id) {
            host.initial_recording_id = None;
        }
    }
    Ok(snapshot)
}

pub(super) fn can_close(inner: &Arc<Inner>, id: Option<SessionId>) -> Result<(), String> {
    let mut host = inner.voice_edit_host.lock();
    if let Some(id) = id {
        let _ = current_session(&mut host, id)?;
    }
    if host.pending_start_id.is_some()
        || host.dictation_session_id.is_some()
        || host.initial_recording_start_id.is_some()
        || host.initial_recording_id.is_some()
        || host.cancelled_initial_recording_start.is_some()
        || host.pending_cancelled_initial_recording.is_some()
        || host.cancelled_instruction_id.is_some()
        || host.pending_cancelled_recording.is_some()
        || host.pending_commit_reconciliation.is_some()
        || host.session.as_ref().is_some_and(|s| {
            !matches!(
                s.snapshot().phase,
                VoiceEditPhase::Completed | VoiceEditPhase::Cancelled
            )
        })
    {
        return Err("voiceEditSessionBusy".into());
    }
    Ok(())
}

pub(super) fn snapshot(inner: &Arc<Inner>) -> Option<VoiceEditSnapshot> {
    host_snapshot(&inner.voice_edit_host.lock())
}

fn host_snapshot(host: &VoiceEditHostState) -> Option<VoiceEditSnapshot> {
    host.session.as_ref().map(|session| {
        let mut snapshot = session.snapshot();
        snapshot.instruction_id = host.instruction_id;
        snapshot
    })
}

fn capture_target() -> Result<(String, Option<TextSelection>, VoiceEditNativeTarget), String> {
    #[cfg(target_os = "android")]
    {
        let raw = crate::android::capture_voice_edit_target()
            .map_err(|e| format!("voiceEditTargetCaptureFailed:{e}"))?
            .ok_or_else(|| "voiceEditTargetUnavailable".to_string())?;
        let (generation, text, start, end) = parse_android_target(&raw)?;
        return Ok((
            text,
            (start != end).then_some(TextSelection { start, end }),
            VoiceEditNativeTarget::Android { generation },
        ));
    }
    #[cfg(not(target_os = "android"))]
    {
        let (text, selection, target) = crate::host_document::capture_voice_edit_target()?;
        Ok((text, selection, VoiceEditNativeTarget::Desktop { target }))
    }
}

#[cfg(target_os = "android")]
fn parse_android_target(raw: &str) -> Result<(i64, String, u32, u32), String> {
    let mut parts = raw.splitn(6, '|');
    let generation = parts
        .next()
        .and_then(|value| value.parse::<i64>().ok())
        .filter(|value| *value > 0)
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let _package = parts
        .next()
        .filter(|value| !value.is_empty())
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let _window = parts
        .next()
        .and_then(|value| value.parse::<i64>().ok())
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let start = parts
        .next()
        .and_then(|value| value.parse::<usize>().ok())
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let end = parts
        .next()
        .and_then(|value| value.parse::<usize>().ok())
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let text = parts
        .next()
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?
        .to_string();
    let start = android_utf16_offset_to_char_offset(&text, start)
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    let end = android_utf16_offset_to_char_offset(&text, end)
        .ok_or_else(|| "voiceEditTargetProtocolError".to_string())?;
    Ok((generation, text, start, end))
}

/// Android accessibility reports selection offsets in UTF-16 code units while
/// the core session contract uses Unicode scalar-value offsets. Convert only at
/// code-point boundaries and fail closed for malformed/surrogate-split input;
/// never index a UTF-8 `str` with an Android `usize` offset.
fn android_utf16_offset_to_char_offset(text: &str, utf16_offset: usize) -> Option<u32> {
    let mut units = 0usize;
    for (char_offset, character) in text.chars().enumerate() {
        if units == utf16_offset {
            return u32::try_from(char_offset).ok();
        }
        units = units.checked_add(character.len_utf16())?;
        if units > utf16_offset {
            return None;
        }
    }
    (units == utf16_offset)
        .then(|| u32::try_from(text.chars().count()).ok())
        .flatten()
}

fn apply_native_target(
    inner: &Arc<Inner>,
    target: &VoiceEditNativeTarget,
    text: &str,
) -> Result<HistoryInsertStatus, String> {
    match target {
        #[cfg(target_os = "android")]
        VoiceEditNativeTarget::Android { generation } => {
            let backgrounded = crate::android::jni::android::with_android_env(|env, context| {
                crate::android::jni::android::background_voice_edit_host(env, context)
            })
            .map_err(|error| format!("voiceEditReplaceFailed:{error}"))?;
            if !backgrounded {
                return Err("voiceEditTargetUnavailable".into());
            }
            // Each accessibility request already has a 500 ms IPC timeout.
            let retry_deadline = std::time::Instant::now() + std::time::Duration::from_millis(1000);
            loop {
                let result = crate::android::replace_voice_edit_target(*generation, text)
                    .map_err(|error| format!("voiceEditReplaceFailed:{error}"))?;
                if result == crate::android::accessibility::PASTE_RESULT_SUCCESS {
                    return Ok(HistoryInsertStatus::Inserted);
                }
                // Only temporary panel focus is retryable; rejected writes are never repeated.
                if result != "NO_FOCUSED_EDITOR" || std::time::Instant::now() >= retry_deadline {
                    return Err(format!("voiceEditReplaceFailed:{result}"));
                }
                std::thread::sleep(std::time::Duration::from_millis(50));
            }
        }
        #[cfg(not(target_os = "android"))]
        VoiceEditNativeTarget::Desktop { target } => {
            let mut status = HistoryInsertStatus::Inserted;
            crate::host_document::apply_voice_edit_target(target, text, |text, still_current| {
                let preferences = inner.backend.get_preferences();
                match inner.inserter.insert_guarded(
                    text,
                    preferences.restore_clipboard_after_paste,
                    preferences.paste_shortcut,
                    None,
                    still_current,
                ) {
                    InsertStatus::Inserted => Ok(()),
                    InsertStatus::PasteSent => {
                        status = HistoryInsertStatus::PasteSent;
                        Ok(())
                    }
                    InsertStatus::CopiedFallback => Err("voiceEditInsertFallback".into()),
                    InsertStatus::Failed | InsertStatus::NotRequested => {
                        Err("voiceEditInsertFailed".into())
                    }
                }
            })?;
            Ok(status)
        }
    }
}

// Use the frozen capture/draft, never the spoken edit instructions.
fn original_body(snapshot: &VoiceEditSnapshot) -> String {
    let Some(context) = snapshot.context.as_ref() else {
        return String::new();
    };
    if let Some(selection) = context.selection {
        let (start, end) = selection.normalized();
        context.field_text.chars().skip(start).take(end - start).collect()
    } else if context.draft.is_empty() {
        context.field_text.clone()
    } else {
        context.draft.clone()
    }
}

fn persist_history(
    backend: &openless_core::OpenLessBackend,
    id: SessionId,
    original: &str,
    result: &str,
    duration_ms: u64,
    insert_status: HistoryInsertStatus,
) -> Result<(), String> {
    let preferences = backend.get_preferences();
    let session = DictationSession {
        id: id.to_string(),
        created_at: chrono::Utc::now().to_rfc3339(),
        source: HistorySource::VoiceEdit,
        raw_transcript: original.to_string(),
        asr_transcript: None,
        final_text: result.to_string(),
        mode: PolishMode::Light,
        style_pack_id: None,
        translation_active: false,
        polish_source: Some("voice_edit_session".to_string()),
        app_bundle_id: None,
        app_name: None,
        insert_status,
        error_code: if insert_status == HistoryInsertStatus::NotRequested { Some("selectionProcessing".into()) } else { None },
        duration_ms: Some(duration_ms),
        dictionary_entry_count: None,
        has_audio_recording: None,
        asr_provider: None,
        asr_model: None,
        llm_provider: None,
        llm_model: None,
        pipeline_mode: None,
        asr_ms: None,
        polish_ms: None,
    };
    backend.upsert_history(
        session,
        preferences.history_retention_days,
        preferences.history_max_entries,
    ).map_err(|_| "voiceEditHistoryUnavailable".to_string())
}

fn non_empty_or_fallback(primary: &str, fallback: &str) -> String {
    if primary.trim().is_empty() {
        fallback.trim().to_string()
    } else {
        primary.trim().to_string()
    }
}

#[cfg(test)]
mod tests {
    use super::{android_utf16_offset_to_char_offset, non_empty_or_fallback};

    #[test]
    fn dictation_text_falls_back_to_raw_when_polish_is_empty() {
        assert_eq!(non_empty_or_fallback("  ", " raw "), "raw");
        assert_eq!(non_empty_or_fallback(" polished ", "raw"), "polished");
    }

    #[test]
    fn android_utf16_offsets_convert_without_utf8_indexing() {
        assert_eq!(android_utf16_offset_to_char_offset("a😀中", 0), Some(0));
        assert_eq!(android_utf16_offset_to_char_offset("a😀中", 1), Some(1));
        assert_eq!(android_utf16_offset_to_char_offset("a😀中", 3), Some(2));
        assert_eq!(android_utf16_offset_to_char_offset("a😀中", 4), Some(3));
        assert_eq!(android_utf16_offset_to_char_offset("a😀中", 2), None);
    }
}
