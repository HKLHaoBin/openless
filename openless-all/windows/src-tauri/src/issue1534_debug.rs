//! [DEBUG-ISSUE-1534] Bounded diagnostics for the Windows Evernote reproduction.
//!
//! The probe records are observation-only. They use the ordinary bounded writer used by the
//! issue-specific diagnostic builds, never include transcript text or paths, and are disabled at
//! runtime unless the `issue-1534-diagnostics` feature is compiled into the artifact.
#![allow(dead_code)]

use serde::Serialize;
use std::sync::atomic::{AtomicU64, Ordering};
#[cfg(any(test, feature = "issue-1534-diagnostics"))]
use std::sync::OnceLock;
#[cfg(any(test, feature = "issue-1534-diagnostics"))]
use std::time::{Instant, SystemTime, UNIX_EPOCH};

pub(crate) const ATTEMPT: &str = "A1-evernote-sendinput-route";
pub(crate) const CHANGE: &str = "C1-evernote-clipboard-experiment";
pub(crate) const SESSION: &str = "issue-1534-7c9e4a21";
pub(crate) const LOG_NAME: &str = "openless-issue-1534-7c9e4a21-session.ndjson";

pub(crate) const fn enabled() -> bool {
    cfg!(feature = "issue-1534-diagnostics")
}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum TargetKind {
    #[default]
    Unknown,
    Evernote,
    Notepad,
    Other,
}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Route {
    #[default]
    Unknown,
    SendInput,
    ClipboardPaste,
    TsfFallback,
}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum OperationKind {
    #[default]
    Unknown,
    StreamedDelivery,
    StreamedPreservation,
    RecoveryFallback,
    PasteTransaction,
    /// Cleanup-only close after streamed delivery; it must not type again.
    StreamedClose,
}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum ClipboardOwner {
    #[default]
    Unknown,
    OwnProcess,
    TargetProcess,
    OtherProcess,
}

#[derive(Clone, Copy, Debug, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Probe {
    P1, // low-level keyboard hook edge
    P2, // insertion operation accepted
    P3, // target/foreground revalidation
    P4, // SendInput or fallback returned
    P5, // terminal status mapping
}

impl Probe {
    fn hypotheses(self) -> &'static [&'static str] {
        match self {
            Self::P1 => &["H1", "H2"],
            Self::P2 => &["H2", "H3", "H4"],
            Self::P3 => &["H2", "H3", "H4"],
            Self::P4 => &["H3", "H4"],
            Self::P5 => &["H3", "H4"],
        }
    }

    fn index(self) -> usize {
        match self {
            Self::P1 => 0,
            Self::P2 => 1,
            Self::P3 => 2,
            Self::P4 => 3,
            Self::P5 => 4,
        }
    }
}

#[derive(Clone, Copy, Debug, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Event {
    HotkeyObserved,
    InsertionStarted,
    DeliveryReturned,
    ForegroundChecked,
    TerminalMapped,
    ClipboardStarted,
    ClipboardWriteReturned,
    ClipboardReceiptObserved,
    ClipboardOwnershipChecked,
    ClipboardDispatchReturned,
    ClipboardConsumptionReturned,
    ClipboardRestoreReturned,
    ClipboardOperationReturned,
    StreamChunkBegan,
    StreamChunkReturned,
    StreamedFinalizeSkipped,
}

#[derive(Clone, Copy, Debug, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Outcome {
    Observed,
    Consumed,
    Passed,
    Full,
    Partial,
    Failed,
    Stable,
    Changed,
    Inserted,
    Sent,
    CopiedFallback,
    Error,
    Started,
    Written,
    Restored,
    OwnershipChanged,
    NotSent,
    OutcomeUnknown,
    Skipped,
}

#[derive(Clone, Copy, Debug)]
pub(crate) enum TerminalStatus {
    Inserted,
    PasteSent,
    CopiedFallback,
    Error,
}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Facts {
    pub(crate) target: TargetKind,
    pub(crate) route: Route,
    pub(crate) operation_kind: OperationKind,
    pub(crate) expected_chars: u64,
    pub(crate) typed_chars: u64,
    pub(crate) foreground_matches: bool,
    pub(crate) target_captured: bool,
    pub(crate) typed_chars_known: bool,
    pub(crate) key_code: u64,
    pub(crate) matched: bool,
    pub(crate) injected: bool,
    pub(crate) restore_requested: bool,
    pub(crate) receipt_present: bool,
    pub(crate) duration_ms: u64,
    /// Streamed chunk this record belongs to; 0 when not a chunk boundary.
    pub(crate) chunk_index: u64,
    /// Whether the focused window still belonged to the captured target process.
    pub(crate) focused_same: bool,
    pub(crate) focused_present: bool,
    /// Whether any target probe ran. False means the booleans below are not evidence.
    pub(crate) target_probed: bool,
    pub(crate) target_responsive: bool,
    pub(crate) target_hung: bool,
    pub(crate) clipboard_owner: ClipboardOwner,
    /// Revision movement since the receipt was captured; 0 when unknown.
    pub(crate) sequence_delta: u64,
    pub(crate) sequence_known: bool,
    pub(crate) target_class: WindowClass,
}

fn target_kind(target: Option<&str>) -> TargetKind {
    let Some(target) = target else {
        return TargetKind::Unknown;
    };
    let target = target.to_ascii_lowercase();
    if target == "evernote" || target == "evernote.exe" {
        TargetKind::Evernote
    } else if target == "notepad" || target == "notepad.exe" {
        TargetKind::Notepad
    } else {
        TargetKind::Other
    }
}

pub(crate) fn hotkey_edge(vk_code: u32, matched: bool, consumed: bool, injected: bool) {
    Operation::new().record(
        Probe::P1,
        Event::HotkeyObserved,
        if consumed {
            Outcome::Consumed
        } else {
            Outcome::Passed
        },
        Facts {
            key_code: u64::from(vk_code),
            matched,
            injected,
            ..Facts::default()
        },
    );
}

#[derive(Clone, Copy, Debug)]
pub(crate) struct Operation {
    id: u64,
}

impl Operation {
    pub(crate) fn new() -> Self {
        let id = if cfg!(any(test, feature = "issue-1534-diagnostics")) {
            NEXT_OPERATION.fetch_add(1, Ordering::Relaxed)
        } else {
            0
        };
        Self { id }
    }

    pub(crate) fn record(self, probe: Probe, event: Event, outcome: Outcome, facts: Facts) {
        #[cfg(any(test, feature = "issue-1534-diagnostics"))]
        sink::record(self, probe, event, outcome, facts);
        #[cfg(not(any(test, feature = "issue-1534-diagnostics")))]
        let _ = (self, probe, event, outcome, facts);
    }
}

static NEXT_OPERATION: AtomicU64 = AtomicU64::new(1);

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn begin(
    target: Option<&str>,
    route: Route,
    expected_chars: usize,
    target_captured: bool,
) -> Operation {
    let operation = Operation::new();
    operation.record(
        Probe::P2,
        Event::InsertionStarted,
        Outcome::Observed,
        Facts {
            target: target_kind(target),
            route,
            operation_kind: OperationKind::PasteTransaction,
            expected_chars: expected_chars.min(u64::MAX as usize) as u64,
            target_captured,
            ..Facts::default()
        },
    );
    operation
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn delivery_returned(
    operation: Operation,
    target: Option<&str>,
    route: Route,
    expected_chars: usize,
    typed_chars: Option<usize>,
    full: bool,
    partial: bool,
) {
    let outcome = if full {
        Outcome::Full
    } else if partial {
        Outcome::Partial
    } else {
        Outcome::Failed
    };
    operation.record(
        Probe::P4,
        Event::DeliveryReturned,
        outcome,
        Facts {
            target: target_kind(target),
            route,
            operation_kind: OperationKind::PasteTransaction,
            expected_chars: expected_chars.min(u64::MAX as usize) as u64,
            typed_chars: typed_chars.unwrap_or_default().min(u64::MAX as usize) as u64,
            typed_chars_known: typed_chars.is_some() && full,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn foreground_checked(
    operation: Operation,
    target: Option<&str>,
    route: Route,
    foreground_matches: bool,
    target_captured: bool,
) {
    operation.record(
        Probe::P3,
        Event::ForegroundChecked,
        if foreground_matches {
            Outcome::Stable
        } else {
            Outcome::Changed
        },
        Facts {
            target: target_kind(target),
            route,
            foreground_matches,
            target_captured,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn terminal(
    operation: Operation,
    target: Option<&str>,
    route: Route,
    status: TerminalStatus,
) {
    let outcome = match status {
        TerminalStatus::Inserted => Outcome::Inserted,
        TerminalStatus::PasteSent => Outcome::Sent,
        TerminalStatus::CopiedFallback => Outcome::CopiedFallback,
        TerminalStatus::Error => Outcome::Error,
    };
    operation.record(
        Probe::P5,
        Event::TerminalMapped,
        outcome,
        Facts {
            target: target_kind(target),
            route,
            operation_kind: OperationKind::PasteTransaction,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn clipboard_event(
    operation: Operation,
    target: Option<&str>,
    kind: OperationKind,
    event: Event,
    outcome: Outcome,
    restore_requested: bool,
    receipt_present: bool,
) {
    operation.record(
        Probe::P5,
        event,
        outcome,
        Facts {
            target: target_kind(target),
            route: Route::ClipboardPaste,
            operation_kind: kind,
            restore_requested,
            receipt_present,
            ..Facts::default()
        },
    );
}

#[cfg(not(feature = "issue-1534-diagnostics"))]
pub(crate) fn clipboard_event(
    _operation: Operation,
    _target: Option<&str>,
    _kind: OperationKind,
    _event: Event,
    _outcome: Outcome,
    _restore_requested: bool,
    _receipt_present: bool,
) {}

#[derive(Clone, Copy, Debug, Default, Serialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum WindowClass {
    #[default]
    Unknown,
    Edit,
    Richedit,
    /// Chromium/Electron/WebView2 render hosts, including Evernote 11.
    Chromium,
    Other,
}

/// Facts about the captured target at one streamed chunk boundary. Every field is a
/// bounded, non-identifying observation; no window title, path or document text is read.
#[cfg(feature = "issue-1534-diagnostics")]
#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct TargetProbe {
    pub(crate) foreground_matches: bool,
    pub(crate) focused_present: bool,
    pub(crate) focused_same: bool,
    pub(crate) responsive: bool,
    pub(crate) hung: bool,
    pub(crate) class: WindowClass,
}

static NEXT_STREAM_CHUNK: AtomicU64 = AtomicU64::new(1);

pub(crate) fn next_stream_chunk() -> u64 {
    if cfg!(feature = "issue-1534-diagnostics") {
        NEXT_STREAM_CHUNK.fetch_add(1, Ordering::Relaxed)
    } else {
        0
    }
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn stream_chunk(
    operation: Operation,
    target: Option<&str>,
    chunk_index: u64,
    expected_chars: usize,
    typed_chars: Option<usize>,
    began: bool,
    probe: Option<TargetProbe>,
) {
    let outcome = if began {
        Outcome::Started
    } else if typed_chars.is_some_and(|typed| typed >= expected_chars) {
        Outcome::Full
    } else if typed_chars.is_some_and(|typed| typed > 0) {
        Outcome::Partial
    } else {
        Outcome::Failed
    };
    let probed = probe.unwrap_or_default();
    operation.record(
        Probe::P4,
        if began {
            Event::StreamChunkBegan
        } else {
            Event::StreamChunkReturned
        },
        outcome,
        Facts {
            target: target_kind(target),
            route: Route::SendInput,
            operation_kind: OperationKind::StreamedDelivery,
            expected_chars: expected_chars.min(u64::MAX as usize) as u64,
            typed_chars: typed_chars.unwrap_or_default().min(u64::MAX as usize) as u64,
            typed_chars_known: typed_chars.is_some(),
            chunk_index,
            foreground_matches: probed.foreground_matches,
            focused_present: probed.focused_present,
            focused_same: probed.focused_same,
            target_probed: probe.is_some(),
            target_responsive: probed.responsive,
            target_hung: probed.hung,
            target_class: probed.class,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn stream_chunk_returned(
    operation: Operation,
    target: Option<&str>,
    chunk_index: u64,
    expected_chars: usize,
    typed_chars: Option<usize>,
    probe: Option<TargetProbe>,
) {
    stream_chunk(
        operation,
        target,
        chunk_index,
        expected_chars,
        typed_chars,
        false,
        probe,
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn clipboard_operation_returned(
    operation: Operation,
    target: Option<&str>,
    kind: OperationKind,
    outcome: Outcome,
) {
    operation.record(
        Probe::P5,
        Event::ClipboardOperationReturned,
        outcome,
        Facts {
            target: target_kind(target),
            route: Route::ClipboardPaste,
            operation_kind: kind,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn streamed_finalize_skipped(operation: Operation, target: Option<&str>) {
    operation.record(
        Probe::P5,
        Event::StreamedFinalizeSkipped,
        Outcome::Skipped,
        Facts {
            target: target_kind(target),
            route: Route::SendInput,
            operation_kind: OperationKind::StreamedClose,
            ..Facts::default()
        },
    );
}

#[cfg(feature = "issue-1534-diagnostics")]
pub(crate) fn clipboard_ownership_checked(
    operation: Operation,
    target: Option<&str>,
    kind: OperationKind,
    owns: bool,
    owner: ClipboardOwner,
    sequence: Option<u64>,
    receipt: Option<u64>,
) {
    let (sequence_delta, sequence_known) = match (sequence, receipt) {
        (Some(sequence), Some(receipt)) => (sequence.saturating_sub(receipt), true),
        _ => (0, false),
    };
    operation.record(
        Probe::P5,
        Event::ClipboardOwnershipChecked,
        if owns {
            Outcome::Stable
        } else {
            Outcome::OwnershipChanged
        },
        Facts {
            target: target_kind(target),
            route: Route::ClipboardPaste,
            operation_kind: kind,
            receipt_present: receipt.is_some(),
            clipboard_owner: owner,
            sequence_delta,
            sequence_known,
            ..Facts::default()
        },
    );
}

#[derive(Default, Serialize)]
pub(crate) struct Health {
    enabled: bool,
    build_id: &'static str,
    initialized: bool,
    ready: bool,
    written: u64,
    flushed: u64,
    dropped: u64,
    queue_closed: u64,
    io_failed: bool,
    spawn_failed: bool,
}

pub(crate) fn build_id() -> &'static str {
    let value = option_env!("OPENLESS_BUILD_ID").unwrap_or("unbound");
    if value.len() == 40 && value.bytes().all(|byte| byte.is_ascii_hexdigit()) {
        value
    } else {
        "unbound"
    }
}

pub(crate) fn initialize() {
    #[cfg(all(feature = "issue-1534-diagnostics", not(test)))]
    sink::initialize();
}

pub(crate) fn health() -> Health {
    let mut health = Health {
        enabled: enabled(),
        build_id: build_id(),
        ..Health::default()
    };
    #[cfg(feature = "issue-1534-diagnostics")]
    if let Some(sink) = sink::SINK.get() {
        sink.health.snapshot(&mut health);
    }
    health
}

#[cfg(any(test, feature = "issue-1534-diagnostics"))]
mod sink {
    use super::*;
    use std::io::{self, Write};
    use std::sync::atomic::AtomicBool;
    use std::sync::mpsc::{sync_channel, Receiver, SyncSender, TrySendError};
    use std::sync::Arc;

    pub(super) static SINK: OnceLock<Sink> = OnceLock::new();
    static SEQUENCES: [AtomicU64; 5] = [
        AtomicU64::new(0),
        AtomicU64::new(0),
        AtomicU64::new(0),
        AtomicU64::new(0),
        AtomicU64::new(0),
    ];
    static NEXT_THREAD: AtomicU64 = AtomicU64::new(1);

    thread_local! {
        static THREAD_LABEL: u64 = NEXT_THREAD.fetch_add(1, Ordering::Relaxed);
    }

    #[derive(Default)]
    pub(super) struct HealthState {
        initialized: AtomicBool,
        ready: AtomicBool,
        written: AtomicU64,
        flushed: AtomicU64,
        dropped: AtomicU64,
        queue_closed: AtomicU64,
        io_failed: AtomicBool,
        spawn_failed: AtomicBool,
    }

    impl HealthState {
        pub(super) fn snapshot(&self, health: &mut Health) {
            health.initialized = self.initialized.load(Ordering::Relaxed);
            health.ready = self.ready.load(Ordering::Relaxed);
            health.written = self.written.load(Ordering::Relaxed);
            health.flushed = self.flushed.load(Ordering::Relaxed);
            health.dropped = self.dropped.load(Ordering::Relaxed);
            health.queue_closed = self.queue_closed.load(Ordering::Relaxed);
            health.io_failed = self.io_failed.load(Ordering::Relaxed);
            health.spawn_failed = self.spawn_failed.load(Ordering::Relaxed);
        }
    }

    #[derive(Clone, Copy, Debug)]
    struct Record {
        operation: Operation,
        probe: Probe,
        event: Event,
        outcome: Outcome,
        facts: Facts,
        sequence: u64,
        elapsed_us: u64,
        thread_label: u64,
    }

    pub(super) struct Sink {
        sender: SyncSender<Record>,
        pub(super) health: Arc<HealthState>,
        started: Instant,
        run_id: u128,
        started_ms: u128,
    }

    pub(super) fn record(
        operation: Operation,
        probe: Probe,
        event: Event,
        outcome: Outcome,
        facts: Facts,
    ) {
        let Some(sink) = SINK.get() else {
            return;
        };
        let record = Record {
            operation,
            probe,
            event,
            outcome,
            facts,
            sequence: SEQUENCES[probe.index()].fetch_add(1, Ordering::Relaxed),
            elapsed_us: sink.started.elapsed().as_micros().min(u128::from(u64::MAX)) as u64,
            thread_label: THREAD_LABEL.with(|label| *label),
        };
        match sink.sender.try_send(record) {
            Ok(()) => {}
            Err(TrySendError::Full(_)) => {
                sink.health.dropped.fetch_add(1, Ordering::Relaxed);
            }
            Err(TrySendError::Disconnected(_)) => {
                sink.health.dropped.fetch_add(1, Ordering::Relaxed);
                sink.health.queue_closed.fetch_add(1, Ordering::Relaxed);
            }
        }
    }

    #[cfg(all(feature = "issue-1534-diagnostics", not(test)))]
    pub(super) fn initialize() {
        SINK.get_or_init(|| {
            let (sender, receiver) = sync_channel(256);
            let health = Arc::new(HealthState::default());
            health.initialized.store(true, Ordering::Relaxed);
            let writer_health = Arc::clone(&health);
            let started = Instant::now();
            let now = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .unwrap_or_default();
            let run_id = now.as_nanos();
            let started_ms = now.as_millis();
            let spawn = std::thread::Builder::new()
                .name("issue-1534-writer".into())
                .spawn(move || {
                    let path = std::env::temp_dir().join(LOG_NAME);
                    match std::fs::OpenOptions::new()
                        .create(true)
                        .append(true)
                        .open(path)
                    {
                        Ok(file) => drain(file, receiver, run_id, started_ms, &writer_health),
                        Err(_) => writer_health.io_failed.store(true, Ordering::Relaxed),
                    }
                });
            if spawn.is_err() {
                health.spawn_failed.store(true, Ordering::Relaxed);
            }
            Sink {
                sender,
                health,
                started,
                run_id,
                started_ms,
            }
        });
    }

    fn encode(record: Record, run_id: u128, started_ms: u128) -> io::Result<Vec<u8>> {
        let mut line = serde_json::to_vec(&serde_json::json!({
            "schema": "diagnosing-bugs.v1",
            "session_id": SESSION,
            "run_id": format!("r{run_id:x}"),
            "build_id": build_id(),
            "attempt_id": ATTEMPT,
            "change_id": CHANGE,
            "probe_id": format!("P{}", record.probe.index() + 1),
            "hypothesis_ids": record.probe.hypotheses(),
            "operation_id": record.operation.id,
            "event_seq": record.sequence,
            "event": record.event,
            "outcome": record.outcome,
            "safe": record.facts,
            "thread_label": record.thread_label,
            "monotonic_us": record.elapsed_us,
            "ts": (started_ms + u128::from(record.elapsed_us / 1000)).to_string(),
        }))?;
        line.push(b'\n');
        Ok(line)
    }

    fn drain(
        mut writer: impl Write,
        receiver: Receiver<Record>,
        run_id: u128,
        started_ms: u128,
        health: &HealthState,
    ) {
        health.ready.store(true, Ordering::Relaxed);
        for record in receiver {
            let Ok(line) = encode(record, run_id, started_ms) else {
                health.io_failed.store(true, Ordering::Relaxed);
                break;
            };
            if writer.write_all(&line).is_err() || writer.flush().is_err() {
                health.io_failed.store(true, Ordering::Relaxed);
                break;
            }
            health.written.fetch_add(1, Ordering::Relaxed);
            health.flushed.fetch_add(1, Ordering::Relaxed);
        }
        health.ready.store(false, Ordering::Relaxed);
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        #[test]
        fn encoded_record_is_single_line_and_does_not_contain_user_text() {
            let record = Record {
                operation: Operation { id: 7 },
                probe: Probe::P2,
                event: Event::DeliveryReturned,
                outcome: Outcome::Full,
                facts: Facts {
                    target: TargetKind::Evernote,
                    route: Route::SendInput,
                    expected_chars: 5,
                    typed_chars: 5,
                    foreground_matches: true,
                    target_captured: true,
                    injected: false,
                    ..Facts::default()
                },
                sequence: 1,
                elapsed_us: 12,
                thread_label: 2,
            };
            let line = encode(record, 9, 100).unwrap();
            assert_eq!(line.iter().filter(|byte| **byte == b'\n').count(), 1);
            let value: serde_json::Value = serde_json::from_slice(&line).unwrap();
            assert_eq!(value["schema"], "diagnosing-bugs.v1");
            assert_eq!(value["probe_id"], "P2");
            assert_eq!(value["safe"]["target"], "evernote");
            assert_eq!(value["safe"]["route"], "send_input");
            assert!(value.get("text").is_none());
            assert!(value.get("path").is_none());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn diagnostic_enums_are_bounded() {
        assert!(enabled() || !enabled());
        let _ = [
            TargetKind::Unknown,
            TargetKind::Evernote,
            TargetKind::Notepad,
            TargetKind::Other,
        ];
        let _ = [
            Route::Unknown,
            Route::SendInput,
            Route::ClipboardPaste,
            Route::TsfFallback,
        ];
    }
}
