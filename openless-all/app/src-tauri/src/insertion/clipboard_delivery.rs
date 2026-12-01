//! The host clipboard transaction, with native I/O supplied by the caller.

use crate::types::InsertStatus;

#[cfg(not(test))]
macro_rules! issue1524_probe {
    ($($args:tt)*) => {{
        #[cfg(target_os = "windows")]
        {
            crate::issue1524_debug::emit($($args)*);
        }
    }};
}

#[cfg(test)]
macro_rules! issue1524_probe {
    ($($args:tt)*) => {};
}

// Lock order: delivery gate, then any clipboard/target metadata. Native target validation
// must not acquire this gate again; it reads AX/UIA without simulated copy.
static CLIPBOARD_DELIVERY: parking_lot::Mutex<()> = parking_lot::Mutex::new(());

pub(crate) fn lock() -> parking_lot::MutexGuard<'static, ()> {
    CLIPBOARD_DELIVERY.lock()
}

// Hotkey-edge selection capture cannot wait behind another app's paste consumption window.
pub(crate) fn try_lock() -> Option<parking_lot::MutexGuard<'static, ()>> {
    CLIPBOARD_DELIVERY.try_lock()
}

pub(crate) trait ClipboardDelivery {
    fn text(&mut self) -> Result<Option<String>, String>;
    fn set_text(&mut self, text: &str) -> Result<(), String>;
    fn set_text_if_revision(&mut self, text: &str, expected: Option<u64>) -> Result<bool, String> {
        if expected.is_some() && !revision_matches(expected, self.sequence()) { return Ok(false); }
        self.set_text(text)?; Ok(true)
    }
    fn sequence(&self) -> Option<u64>;
    /// The native write returns this receipt under its own write authority.
    /// Controlled fixtures issue a receipt as part of their simulated write.
    fn owned_sequence(&self) -> Option<u64> { self.sequence() }
    fn owns_write(&mut self, receipt: Option<u64>) -> bool { revision_matches(receipt, self.sequence()) }
    fn paste(&mut self) -> Result<(), DispatchError>;
    fn wait_for_consumption(&mut self);
}

pub(crate) enum DispatchError {
    NotSent,
    OutcomeUnknown,
}

struct ClipboardRestorePlan {
    inserted_text: String,
    previous_text: Option<String>,
    sequence: Option<u64>,
}

pub(crate) fn revision_matches(expected: Option<u64>, current: Option<u64>) -> bool {
    expected.is_some() && expected == current
}

pub(crate) fn copy_with(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    still_current: impl FnOnce() -> bool,
) -> Result<Option<u64>, String> {
    let _delivery = lock();
    if !still_current() {
        return Err("selection session cancelled".into());
    }
    clipboard.set_text(text)?;
    if clipboard.text()?.as_deref() != Some(text) {
        return Err("clipboard write was not retained".into());
    }
    let receipt = clipboard.owned_sequence();
    if !clipboard.owns_write(receipt) { return Err("clipboard ownership changed".into()); }
    Ok(receipt)
}

pub(crate) fn copy_if_current_with(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    expected: Option<u64>,
    still_current: impl FnOnce() -> bool,
) -> Result<bool, String> {
    let _delivery = lock();
    if !still_current() || !revision_matches(expected, clipboard.sequence()) {
        return Ok(false);
    }
    if !clipboard.set_text_if_revision(text, expected)? { return Ok(false); }
    if clipboard.text()?.as_deref() != Some(text) {
        return Err("clipboard write was not retained".into());
    }
    let receipt = clipboard.owned_sequence();
    Ok(clipboard.owns_write(receipt))
}

fn owns(clipboard: &mut impl ClipboardDelivery, plan: &ClipboardRestorePlan) -> bool {
    let same_text = clipboard.text().ok().flatten().as_deref() == Some(&plan.inserted_text);
    same_text && clipboard.owns_write(plan.sequence)
        && plan
            .sequence
            .is_none_or(|sequence| clipboard.sequence() == Some(sequence))
}

fn restore(clipboard: &mut impl ClipboardDelivery, plan: &ClipboardRestorePlan) {
    if owns(clipboard, plan) {
        if let Some(previous) = &plan.previous_text {
            if let Err(error) = clipboard.set_text_if_revision(previous, plan.sequence) {
                log::warn!("[insertion] clipboard restore failed: {error}");
            }
        }
    }
}

pub(crate) fn insert_with(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    restore_after_paste: bool,
    expected: Option<u64>,
    mut still_current: impl FnMut() -> bool,
) -> InsertStatus {
    insert_with_policy(
        clipboard,
        text,
        restore_after_paste,
        expected,
        &mut still_current,
        false,
        None::<fn() -> bool>,
    )
}

/// Ordinary Windows paste may continue when an external clipboard owner has
/// republished the exact inserted text but removed OpenLess's receipt marker.
/// Selection/target-bound delivery keeps the strict ownership policy above.
pub(crate) fn insert_with_same_text_tolerance(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    restore_after_paste: bool,
    expected: Option<u64>,
    mut still_current: impl FnMut() -> bool,
) -> InsertStatus {
    insert_with_policy(
        clipboard,
        text,
        restore_after_paste,
        expected,
        &mut still_current,
        true,
        None::<fn() -> bool>,
    )
}

pub(crate) fn insert_with_confirmation(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    restore_after_paste: bool,
    expected: Option<u64>,
    mut still_current: impl FnMut() -> bool,
    confirm: Option<impl FnOnce() -> bool>,
) -> InsertStatus {
    insert_with_policy(
        clipboard,
        text,
        restore_after_paste,
        expected,
        &mut still_current,
        false,
        confirm,
    )
}

fn insert_with_policy(
    clipboard: &mut impl ClipboardDelivery,
    text: &str,
    restore_after_paste: bool,
    expected: Option<u64>,
    mut still_current: impl FnMut() -> bool,
    allow_unowned_same_text: bool,
    confirm: Option<impl FnOnce() -> bool>,
) -> InsertStatus {
    if text.is_empty() {
        return InsertStatus::CopiedFallback;
    }
    let _delivery = lock();
    issue1524_probe!(
        "P1",
        &["H1", "H2", "H3", "H4"],
        "paste_preflight",
        "started",
        serde_json::json!({
            "allow_unowned_same_text": allow_unowned_same_text,
            "expected_present": expected.is_some(),
            "restore_after_paste": restore_after_paste,
            "text_chars": crate::issue1524_debug::bounded_char_count(text, 4096),
        }),
    );
    // A workflow cancelled or moved while waiting must not even borrow the clipboard.
    if !still_current() {
        issue1524_probe!(
            "P2", &["H2", "H3"], "paste_preflight", "rejected_not_current",
            serde_json::json!({"receipt_owned": false, "same_text": null}),
        );
        return InsertStatus::NotRequested;
    }
    if expected.is_some() && !revision_matches(expected, clipboard.sequence()) {
        issue1524_probe!(
            "P2", &["H2", "H3"], "paste_preflight", "rejected_revision",
            serde_json::json!({"receipt_owned": false, "same_text": null}),
        );
        return InsertStatus::NotRequested;
    }
    let previous_text = match clipboard.text() {
        Ok(previous) => previous,
        Err(error) => {
            log::warn!("[insertion] clipboard backup failed: {error}");
            issue1524_probe!(
                "P2", &["H1", "H2"], "paste_preflight", "backup_failed",
                serde_json::json!({"receipt_owned": false, "same_text": null}),
            );
            return InsertStatus::Failed;
        }
    };
    // Reading the backup may take time. Do not borrow a newer external copy.
    if expected.is_some() && !revision_matches(expected, clipboard.sequence()) {
        issue1524_probe!(
            "P2", &["H1", "H2"], "paste_preflight", "rejected_revision",
            serde_json::json!({"receipt_owned": false, "same_text": null}),
        );
        return InsertStatus::NotRequested;
    }
    match clipboard.set_text_if_revision(text, expected) {
        Ok(true) => {}
        Ok(false) => {
            issue1524_probe!(
                "P2", &["H1", "H2"], "paste_preflight", "write_rejected",
                serde_json::json!({"receipt_owned": false, "same_text": null}),
            );
            return InsertStatus::NotRequested;
        }
        Err(error) => {
            log::warn!("[insertion] clipboard write failed: {error}");
            issue1524_probe!(
                "P2", &["H1", "H2"], "paste_preflight", "write_failed",
                serde_json::json!({"receipt_owned": false, "same_text": null}),
            );
            return InsertStatus::Failed;
        }
    }
    let plan = ClipboardRestorePlan {
        inserted_text: text.to_string(),
        previous_text,
        sequence: clipboard.owned_sequence(),
    };
    if !still_current() {
        if owns(clipboard, &plan) {
            issue1524_probe!(
                "P2", &["H2", "H3"], "paste_preflight", "rejected_not_current_with_receipt",
                serde_json::json!({"receipt_owned": true, "same_text": true}),
            );
            return InsertStatus::CopiedFallback;
        }
        issue1524_probe!(
            "P2", &["H2", "H3"], "paste_preflight", "rejected_not_current",
            serde_json::json!({"receipt_owned": false, "same_text": null}),
        );
        return InsertStatus::NotRequested;
    }
    // AX/UIA validation can cross a newer external copy. Strict selection/target-bound
    // delivery never dispatches unowned content. Ordinary Windows paste may continue
    // when the external owner left the exact final text in place.
    let receipt_owned = owns(clipboard, &plan);
    let same_text = clipboard.text().ok().flatten().as_deref() == Some(text);
    issue1524_probe!(
        "P2",
        &["H1", "H2", "H3", "H4"],
        "paste_ownership",
        if receipt_owned || (allow_unowned_same_text && same_text) {
            "accepted"
        } else {
            "rejected"
        },
        serde_json::json!({
            "receipt_owned": receipt_owned,
            "same_text": same_text,
            "allow_unowned_same_text": allow_unowned_same_text,
            "receipt_sequence_present": plan.sequence.is_some(),
        }),
    );
    if !receipt_owned && (!allow_unowned_same_text || !same_text) {
        return InsertStatus::NotRequested;
    }
    if !receipt_owned {
        log::warn!(
            "[insertion] clipboard receipt changed but exact text remains; dispatching without restore"
        );
    }
    let status = match clipboard.paste() {
        Ok(()) => {
            issue1524_probe!(
                "P3", &["H1", "H4"], "paste_dispatch", "sent",
                serde_json::json!({"receipt_owned": receipt_owned, "same_text": same_text}),
            );
            InsertStatus::PasteSent
        }
        Err(DispatchError::OutcomeUnknown) => {
            issue1524_probe!(
                "P3", &["H4"], "paste_dispatch", "unknown",
                serde_json::json!({"receipt_owned": receipt_owned, "same_text": same_text}),
            );
            InsertStatus::PasteSent
        }
        Err(DispatchError::NotSent) => {
            issue1524_probe!(
                "P3", &["H4"], "paste_dispatch", "not_sent",
                serde_json::json!({"receipt_owned": receipt_owned, "same_text": same_text}),
            );
            let receipt_owned = owns(clipboard, &plan);
            let same_text = allow_unowned_same_text
                && clipboard.text().ok().flatten().as_deref() == Some(text);
            return if receipt_owned || same_text {
                InsertStatus::CopiedFallback
            } else {
                InsertStatus::NotRequested
            };
        }
    };
    clipboard.wait_for_consumption();
    // An unconfirmed ordinary paste must retain the result for manual pasting.
    // Run the native receipt before restore, under the same delivery lease.
    let confirmed = confirm.map(|confirm| confirm());
    if restore_after_paste && confirmed != Some(false) {
        restore(clipboard, &plan);
    }
    if confirmed == Some(true) {
        InsertStatus::Inserted
    } else {
        status
    }
}
