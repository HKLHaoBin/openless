//! [DEBUG-ISSUE-1534] Native target/clipboard ownership probes.
//!
//! Kept separate from `issue1534_debug` so the bounded NDJSON schema module stays
//! dependency-free and can be compiled by the standalone Actions harness. Every
//! observation is bounded and non-identifying: window class kind, window/process
//! equality, a 120 ms responsiveness check, and the clipboard owner's process
//! classification. No window title, path, clipboard text or document content.

use crate::issue1534_debug::{ClipboardOwner, TargetProbe, WindowClass};

pub(crate) fn probe_target(
    foreground_window: usize,
    focused_window: usize,
    focused_process_id: u32,
) -> TargetProbe {
    use windows::Win32::Foundation::{HWND, LPARAM, WPARAM};
    use windows::Win32::UI::WindowsAndMessaging::{
        GetClassNameW, GetForegroundWindow, GetWindowThreadProcessId, IsHungAppWindow,
        SendMessageTimeoutW, SMTO_ABORTIFHUNG, SMTO_BLOCK,
    };

    unsafe {
        let foreground = GetForegroundWindow();
        let focused = HWND(focused_window as *mut core::ffi::c_void);
        let mut focused_pid = 0u32;
        let focused_present = !focused.0.is_null();
        if focused_present {
            GetWindowThreadProcessId(focused, Some(&mut focused_pid));
        }
        // Ask the captured target thread whether it is pumping messages. An empty
        // message changes no state; the wait is bounded and aborts on a hung window.
        let mut result = 0usize;
        let responsive = focused_present
            && SendMessageTimeoutW(
                focused,
                0,
                WPARAM(0),
                LPARAM(0),
                SMTO_ABORTIFHUNG | SMTO_BLOCK,
                120,
                Some(&mut result),
            )
            .0 != 0;
        let hung = focused_present && IsHungAppWindow(focused).as_bool();
        let mut class_name = [0u16; 128];
        let class_len = GetClassNameW(focused, &mut class_name);
        let class = if class_len <= 0 {
            WindowClass::Unknown
        } else {
            let name =
                String::from_utf16_lossy(&class_name[..class_len as usize]).to_ascii_lowercase();
            if name == "edit" {
                WindowClass::Edit
            } else if name.starts_with("richedit") {
                WindowClass::Richedit
            } else if name.starts_with("chrome_widgetwin")
                || name.starts_with("chrome_renderwidgethost")
            {
                WindowClass::Chromium
            } else {
                WindowClass::Other
            }
        };
        TargetProbe {
            foreground_matches: foreground.0 as usize == foreground_window,
            focused_present,
            focused_same: focused_present
                && focused_process_id != 0
                && focused_pid == focused_process_id,
            responsive,
            hung,
            class,
        }
    }
}

/// Classify who currently owns the clipboard. The process ids themselves are never
/// recorded, only the relation to this process and the captured target process.
pub(crate) fn clipboard_owner(target_process_id: Option<u32>) -> (ClipboardOwner, Option<u64>) {
    use windows::Win32::System::DataExchange::{GetClipboardOwner, GetClipboardSequenceNumber};
    use windows::Win32::System::Threading::GetCurrentProcessId;
    use windows::Win32::UI::WindowsAndMessaging::GetWindowThreadProcessId;

    unsafe {
        let sequence = Some(u64::from(GetClipboardSequenceNumber()));
        let owner = match GetClipboardOwner() {
            Ok(owner) => owner,
            Err(_) => return (ClipboardOwner::Unknown, sequence),
        };
        if owner.0.is_null() {
            return (ClipboardOwner::Unknown, sequence);
        }
        let mut pid = 0u32;
        GetWindowThreadProcessId(owner, Some(&mut pid));
        let kind = if pid == GetCurrentProcessId() {
            ClipboardOwner::OwnProcess
        } else if Some(pid) == target_process_id {
            ClipboardOwner::TargetProcess
        } else {
            ClipboardOwner::OtherProcess
        };
        (kind, sequence)
    }
}
