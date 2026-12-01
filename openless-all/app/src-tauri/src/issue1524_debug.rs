//! Temporary Issue #1524 diagnosis probes.
//!
//! [DIAG-1524] Keep this writer non-blocking for the insertion path. It owns exactly one
//! session log and emits only bounded, non-sensitive NDJSON facts.

use serde_json::Value;

const SESSION_ID: &str = "diag-1524-7c1d";
const ATTEMPT_ID: &str = "A2-installed-baseline-same-text";
const CHANGE_ID: &str = "C2-same-text-republish";
const LOG_FILE: &str = "issue-1524-20261201.ndjson";

#[cfg(all(target_os = "windows", not(test)))]
use std::io::Write;
#[cfg(all(target_os = "windows", not(test)))]
use std::sync::atomic::{AtomicU64, Ordering};
#[cfg(all(target_os = "windows", not(test)))]
use std::sync::mpsc::{sync_channel, SyncSender, TrySendError};
#[cfg(all(target_os = "windows", not(test)))]
use std::sync::OnceLock;

pub(crate) fn bounded_char_count(text: &str, max: usize) -> usize {
    text.chars().take(max.saturating_add(1)).count().min(max)
}

pub(crate) fn emit(
    probe_id: &'static str,
    hypothesis_ids: &'static [&'static str],
    event: &'static str,
    outcome: &'static str,
    safe: Value,
) {
    #[cfg(all(target_os = "windows", not(test)))]
    {
        static WRITER: OnceLock<Option<SyncSender<Value>>> = OnceLock::new();
        static RUN: OnceLock<String> = OnceLock::new();
        static SEQUENCE: AtomicU64 = AtomicU64::new(0);
        static DROPPED: AtomicU64 = AtomicU64::new(0);

        let run_id = RUN.get_or_init(|| {
            format!(
                "r{:x}",
                std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_nanos()
            )
        });
        let writer = WRITER.get_or_init(|| {
            let root = std::env::var_os("LOCALAPPDATA")
                .map(std::path::PathBuf::from)
                .unwrap_or_else(std::env::temp_dir);
            let path = root.join("OpenLess").join("diagnostics").join(LOG_FILE);
            let parent = path.parent().map(std::path::Path::to_path_buf);
            let (tx, rx) = sync_channel::<Value>(1024);
            std::thread::Builder::new()
                .name("issue-1524-diagnostics".into())
                .spawn(move || {
                    let Some(parent) = parent else { return; };
                    if std::fs::create_dir_all(parent).is_err() { return; }
                    let Ok(mut file) = std::fs::OpenOptions::new()
                        .create(true)
                        .append(true)
                        .open(path)
                    else { return; };
                    for record in rx {
                        let Ok(mut line) = serde_json::to_vec(&record) else { continue; };
                        line.push(b'\n');
                        if file.write_all(&line).is_err() { break; }
                        let _ = file.flush();
                    }
                })
                .ok()
                .map(|_| tx)
        });
        let Some(writer) = writer else { return; };
        let record = serde_json::json!({
            "schema": "diagnosing-bugs.v1",
            "session_id": SESSION_ID,
            "attempt_id": ATTEMPT_ID,
            "change_id": CHANGE_ID,
            "run_id": run_id,
            "probe_id": probe_id,
            "hypothesis_ids": hypothesis_ids,
            "event": event,
            "outcome": outcome,
            "safe": safe,
            "operation_id": "paste",
            "event_seq": SEQUENCE.fetch_add(1, Ordering::Relaxed),
            "dropped": DROPPED.load(Ordering::Relaxed),
            "ts": std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_millis()
                .to_string(),
        });
        match writer.try_send(record) {
            Ok(()) => {}
            Err(TrySendError::Full(_)) | Err(TrySendError::Disconnected(_)) => {
                DROPPED.fetch_add(1, Ordering::Relaxed);
            }
        }
    }

    #[cfg(any(not(target_os = "windows"), test))]
    let _ = (probe_id, hypothesis_ids, event, outcome, safe);
}
