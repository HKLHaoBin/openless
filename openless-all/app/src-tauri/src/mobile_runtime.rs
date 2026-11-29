//! Minimal Tauri mobile runtime — single main window, no tray/hotkey/updater.

#[cfg(target_os = "android")]
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

use tauri::{AppHandle, Manager, RunEvent};

use crate::coordinator::Coordinator;

#[cfg(target_os = "android")]
static DEBUG_ISSUE_1511_EVENT_SEQ: AtomicU64 = AtomicU64::new(1);

// [DEBUG-ISSUE-1511] Session-safe NDJSON probe for Android startup diagnosis.
#[cfg(target_os = "android")]
fn debug_issue_1511(probe_id: &str, hypotheses: &[&str], event: &str, outcome: &str, stage: &str) {
    let event_seq = DEBUG_ISSUE_1511_EVENT_SEQ.fetch_add(1, Ordering::Relaxed);
    log::info!(
        target: "debug_issue_1511",
        "{}",
        serde_json::json!({
            "schema": "diagnosing-bugs.v1",
            "session_id": "s1511-20261129-a7f3",
            "run_id": format!("startup-{}", std::process::id()),
            "probe_id": probe_id,
            "hypothesis_ids": hypotheses,
            "event": event,
            "outcome": outcome,
            "safe": {
                "stage": stage,
                "event_seq": event_seq,
                "operation_id": format!("startup-{}", std::process::id())
            },
            "ts_ms": std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|duration| duration.as_millis())
                .unwrap_or_default()
        })
    );
}

pub fn run() {
    let builder = tauri::Builder::default()
        .plugin(tauri_plugin_shell::init())
        .plugin(tauri_plugin_dialog::init());
    #[cfg(any(target_os = "android", target_os = "ios"))]
    let builder = builder.plugin(tauri_plugin_fs::init());

    // Coordinator is created inside setup (after Android storage roots are ready).
    // Managing state in setup is supported by Tauri 2 and avoids constructing
    // PreferencesStore against /data/local/tmp before JNI Context exists.
    builder
        .setup(|app| {
            #[cfg(target_os = "android")]
            {
                if let Err(error) = crate::persistence::init_android_storage_roots() {
                    eprintln!("[android-storage] ERROR init failed: {error:#}");
                }
            }

            crate::init_file_logger();
            #[cfg(target_os = "android")]
            debug_issue_1511("P1", &["H1", "H2"], "setup_start", "observed", "setup");
            log::info!("=== OpenLess mobile 启动 ===");
            initialize_android_ndk_context_for_audio();

            if let Some(main) = app.get_webview_window("main") {
                let _ = main.show();
            }
            if let Some(qa) = app.get_webview_window("qa") {
                let _ = qa.hide();
            }

            let coordinator = Arc::new(Coordinator::new());
            app.manage(coordinator.clone());
            let core_backend = coordinator.backend();
            app.manage(Arc::clone(&core_backend));
            coordinator.tauri_host().bind(app.handle().clone());
            // Mirrors run_desktop(): without this, cloud-sync restore's runtime_effects()
            // stays unbound forever and every restore fails with `sync_documents_unsupported`
            // before it ever inspects a document (NativeLease::preflight()).
            coordinator.bind_restore_runtime_effects()?;
            #[cfg(target_os = "android")]
            debug_issue_1511("P1", &["H1", "H2"], "core_start_enter", "waiting", "setup");
            let startup_result = tauri::async_runtime::block_on(core_backend.start());
            #[cfg(target_os = "android")]
            debug_issue_1511(
                "P1",
                &["H1", "H2"],
                "core_start_return",
                if startup_result.is_ok() {
                    "success"
                } else {
                    "failure"
                },
                "setup",
            );
            let startup = startup_result?;
            if !startup.backend.running {
                return Err("OpenLess Core did not reach the running state".into());
            }
            crate::tauri_events::start(app.handle().clone(), Arc::clone(&core_backend));
            #[cfg(target_os = "android")]
            {
                let backend_registered = crate::android::register_android_backend(core_backend);
                debug_issue_1511(
                    "P5",
                    &["H2"],
                    "android_registration",
                    if backend_registered { "success" } else { "failure" },
                    "backend",
                );
                let coordinator_registered =
                    crate::android::register_android_coordinator(coordinator.clone());
                debug_issue_1511(
                    "P5",
                    &["H2"],
                    "android_registration",
                    if coordinator_registered { "success" } else { "failure" },
                    "coordinator",
                );
                let app_handle_registered =
                    crate::android::register_android_app_handle(app.handle().clone());
                debug_issue_1511(
                    "P5",
                    &["H2"],
                    "android_registration",
                    if app_handle_registered { "success" } else { "failure" },
                    "app_handle",
                );
                coordinator.apply_android_overlay_on_startup();
            }
            #[cfg(target_os = "android")]
            debug_issue_1511("P1", &["H1", "H2"], "setup_complete", "success", "setup");
            Ok(())
        })
        .invoke_handler(crate::app_invoke_handler_mobile!())
        .build(tauri::generate_context!())
        .expect("error while building tauri mobile application")
        .run(|app, event| match event {
            // Tao's Android backend treats "window destroyed" as "the whole
            // app should exit" and calls std::process::exit() once this
            // event isn't prevented (tauri-runtime-wry's on Destroyed
            // handler, then tao::platform_impl::android exiting on
            // ControlFlow::Exit). That exit() runs process-wide C++ static
            // destructors (libhwui/libminikin included) while the
            // Kotlin-side OpenLessImeService is still live in this same
            // process, which produced repeated "destroyed mutex" native
            // aborts unrelated to any Activity visibility. The backend must
            // outlive this window, so always prevent the exit here.
            RunEvent::ExitRequested { api, .. } => {
                api.prevent_exit();
            }
            RunEvent::Exit => {
                // With ExitRequested now always prevented above, reaching
                // this point at all means something forced the exit despite
                // that (or a future code path calls AppHandle::exit()/
                // restart() directly) — worth recording as its own distinct
                // restart-cause bucket, separate from an OS-level process
                // kill, since it means Tauri itself decided to tear down.
                #[cfg(target_os = "android")]
                {
                    let _ = crate::android::jni::android::with_android_env(|env, context| {
                        crate::android::jni::android::start_service_action(
                            env,
                            context,
                            "com.openless.app.OpenLessRuntimeService",
                            "com.openless.app.action.RUNTIME_EXITED",
                        )
                    });
                }
                if let Some(coordinator) = app.try_state::<Arc<Coordinator>>() {
                    coordinator.stop_hotkey_listener();
                    let backend = coordinator.backend();
                    tauri::async_runtime::spawn(async move {
                        let _ = backend.shutdown().await;
                    });
                }
            }
            _ => {}
        });
}

#[allow(dead_code)]
pub(crate) fn show_main_window(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.show();
        let _ = w.set_focus();
    }
}

#[cfg(target_os = "android")]
fn initialize_android_ndk_context_for_audio() {
    static INIT: std::sync::Once = std::sync::Once::new();

    INIT.call_once(|| {
        let Some(context) = tao::platform::android::prelude::main_android_context() else {
            log::warn!("[android] tao Android context unavailable; audio backend may fail");
            return;
        };

        let result = std::panic::catch_unwind(|| unsafe {
            ndk_context::initialize_android_context(context.java_vm, context.context_jobject);
        });

        if result.is_ok() {
            log::info!("[android] initialized ndk-context for audio backend");
        } else {
            log::warn!("[android] ndk-context was already initialized or rejected initialization");
        }
    });
}

#[cfg(not(target_os = "android"))]
fn initialize_android_ndk_context_for_audio() {}
