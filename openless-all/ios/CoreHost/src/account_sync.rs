//! Main-App account controls. Never opt iOS into Core's full-snapshot E2EE
//! service: it currently includes documents outside the approved mobile scope.
use std::{
    sync::Arc,
    time::{Duration, Instant},
};

use openless_core::{
    credentials::{CredentialKey, CredentialNamespace, SecretValue},
    domains::{MarketplaceApi, OAuthPollResult},
    BackendError, BackendErrorCode, CredentialStore, MARKETPLACE_GITHUB_TOKEN_ACCOUNT,
};
use serde::Deserialize;
use serde_json::{json, Value};
use tokio::sync::Mutex;
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(
    tag = "command",
    rename_all = "camelCase",
    rename_all_fields = "camelCase",
    deny_unknown_fields
)]
enum AccountSyncCommand {
    Status {},
    BeginSignIn {},
    PollSignIn {
        #[serde(rename = "authorizationSessionID")]
        authorization_session_id: String,
        #[serde(rename = "attemptId")]
        attempt_id: Option<u64>,
    },
    CancelSignIn {
        #[serde(rename = "authorizationSessionID")]
        authorization_session_id: Option<String>,
        #[serde(rename = "attemptId")]
        attempt_id: Option<u64>,
    },
    SignOut {},
    Initialize {},
    PrepareEnable {},
    Lock {},
    Unlock {},
    Recover {},
    SyncNow {},
    PreviewRestore {},
    ApplyRestore {},
    ChangePassword {},
    DeleteRemote {},
    SetEnabled {},
}

#[derive(Clone)]
struct ActiveFlow {
    id: String,
    attempt_id: u64,
    expires_at: Instant,
}
struct VerifiedLogin {
    login: String,
    token: SecretValue,
}
#[derive(Default)]
struct State {
    flow: Option<ActiveFlow>,
    verified: Option<VerifiedLogin>,
    starting: bool,
    starting_attempt_id: Option<u64>,
}

enum CancelFlowOutcome {
    Cancelled,
    AlreadyGone,
    Authorized(String),
}

enum AdoptCompletedOutcome {
    Authorized,
    Retryable,
    Persistence,
}

enum PollFailureOutcome {
    Pending(Value),
    Authorized,
    Gone,
}

pub(crate) struct AccountSync {
    marketplace: Arc<dyn MarketplaceApi>,
    credentials: Arc<dyn CredentialStore>,
    // Serialize begin/poll/cancel/logout through credential persistence. A late
    // poll cannot publish or re-save a token after a successful sign-out.
    state: Mutex<State>,
}

fn failure(code: BackendErrorCode, reason: &'static str) -> BackendError {
    BackendError::new(code, reason)
}
fn auth_failed(_: BackendError) -> BackendError {
    failure(BackendErrorCode::InvalidState, "account_auth_failed")
}
fn invalid() -> BackendError {
    failure(
        BackendErrorCode::InvalidArgument,
        "invalid_account_sync_request",
    )
}
fn new_attempt_id() -> u64 {
    loop {
        let attempt_id = (Uuid::new_v4().as_u128() as u64) & ((1u64 << 53) - 1);
        if attempt_id != 0 {
            return attempt_id;
        }
    }
}
fn token_key() -> Result<CredentialKey, BackendError> {
    CredentialKey::new(
        CredentialNamespace::Marketplace,
        None,
        MARKETPLACE_GITHUB_TOKEN_ACCOUNT,
    )
}
fn session_id(value: &str) -> Result<(), BackendError> {
    let parsed = Uuid::parse_str(value).map_err(|_| invalid())?;
    if parsed.get_version_num() != 4 || parsed.to_string() != value {
        return Err(invalid());
    }
    Ok(())
}
fn valid_login(value: &str) -> bool {
    !value.is_empty()
        && value.len() <= 39
        && value
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-')
}

fn valid_device_flow(
    flow_id: &str,
    user_code: &str,
    verification_uri: &str,
    expires_in_secs: u64,
    interval_secs: u64,
) -> bool {
    session_id(flow_id).is_ok()
        && verification_uri == "https://github.com/login/device"
        && !user_code.is_empty()
        && user_code.len() <= 64
        && user_code
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-')
        && expires_in_secs > 0
        && expires_in_secs <= 3600
        && interval_secs > 0
        && interval_secs <= 3600
        && interval_secs <= expires_in_secs
}

fn authorization_response(
    flow_id: String,
    attempt_id: Option<u64>,
    user_code: String,
    verification_uri: String,
    expires_in_secs: u64,
    interval_secs: u64,
    completed: bool,
    authorized: bool,
) -> Value {
    json!({
        "authorizationSessionID": flow_id,
        "attemptId": attempt_id,
        "userCode": user_code,
        "verificationURL": verification_uri,
        "expiresIn": expires_in_secs,
        "interval": interval_secs,
        "completed": completed,
        "authorized": authorized
    })
}

fn cancel_response(authorized: bool) -> Value {
    json!({"cancelled": true, "authorized": authorized})
}

impl AccountSync {
    pub(crate) fn new(
        marketplace: Arc<dyn MarketplaceApi>,
        credentials: Arc<dyn CredentialStore>,
    ) -> Self {
        Self {
            marketplace,
            credentials,
            state: Mutex::new(State::default()),
        }
    }

    async fn status(&self, state: &mut State) -> Result<Value, BackendError> {
        let present = self
            .marketplace
            .auth_status()
            .await
            .map_err(auth_failed)?
            .signed_in;
        let token = if present {
            self.credentials
                .read(token_key()?)
                .await
                .map_err(auth_failed)?
        } else {
            None
        };
        if state
            .verified
            .as_ref()
            .is_some_and(|verified| token.as_ref() != Some(&verified.token))
        {
            state.verified = None;
        }
        let (auth, account, identity) = match &state.verified {
            Some(verified) => (
                "signed_in",
                json!({"githubID":null,"login":verified.login}),
                "verified_login_only",
            ),
            None if token.is_some() => ("unverified", Value::Null, "unresolved"),
            None => ("signed_out", Value::Null, "unresolved"),
        };
        Ok(json!({
            "schemaVersion":1,"authState":auth,"account":account,"identityState":identity,
            "capabilities":null,
            "sync":{"available":false,"reason":"sync_scope_unavailable",
                "allowedDocuments":["confirmedVocabulary","modeStyleReferences"]}
        }))
    }

    async fn adopt_completed_authorization_result(
        &self,
        state: &mut State,
        flow_id: &str,
    ) -> Result<AdoptCompletedOutcome, BackendError> {
        match self
            .marketplace
            .poll_device_flow(flow_id.to_owned())
            .await
            .map_err(auth_failed)?
        {
            OAuthPollResult::Authorized { login } => {
                if !valid_login(&login) {
                    self.marketplace.logout().await.map_err(auth_failed)?;
                    return Err(failure(
                        BackendErrorCode::InvalidState,
                        "invalid_account_auth_response",
                    ));
                }
                let token = self
                    .credentials
                    .read(token_key()?)
                    .await
                    .map_err(auth_failed)?
                    .ok_or_else(|| failure(BackendErrorCode::InvalidState, "account_auth_failed"))?;
                state.verified = Some(VerifiedLogin { login, token });
                Ok(AdoptCompletedOutcome::Authorized)
            }
            OAuthPollResult::Error { message }
                if message == "save Marketplace credential failed" =>
            {
                Ok(AdoptCompletedOutcome::Persistence)
            }
            OAuthPollResult::Pending
            | OAuthPollResult::SlowDown
            | OAuthPollResult::Error { .. } => Ok(AdoptCompletedOutcome::Retryable),
        }
    }

    async fn adopt_completed_authorization(
        &self,
        state: &mut State,
        flow_id: &str,
    ) -> Result<bool, BackendError> {
        match self
            .adopt_completed_authorization_result(state, flow_id)
            .await?
        {
            AdoptCompletedOutcome::Authorized => Ok(true),
            AdoptCompletedOutcome::Retryable => Ok(false),
            AdoptCompletedOutcome::Persistence => Err(failure(
                BackendErrorCode::Persistence,
                "account_credential_persistence_failed",
            )),
        }
    }

    async fn reconcile_poll_failure(
        &self,
        state: &mut State,
        flow: &ActiveFlow,
    ) -> Result<PollFailureOutcome, BackendError> {
        let exact = self
            .marketplace
            .current_device_flow(Some("cloud-sync".into()), Some(flow.attempt_id))
            .await
            .map_err(auth_failed)?;
        let current = if exact.is_some() {
            exact
        } else {
            self.marketplace
                .current_device_flow(Some("cloud-sync".into()), None)
                .await
                .map_err(auth_failed)?
        };
        let Some(current) = current else {
            return Ok(PollFailureOutcome::Gone);
        };
        if current.attempt_id != Some(flow.attempt_id) {
            return Err(failure(
                BackendErrorCode::Cancelled,
                "account_auth_session_stale",
            ));
        }
        if !valid_device_flow(
            &current.flow_id,
            &current.user_code,
            &current.verification_uri,
            current.expires_in_secs,
            current.interval_secs,
        ) {
            return Err(failure(
                BackendErrorCode::InvalidState,
                "invalid_account_auth_response",
            ));
        }
        state.flow = Some(ActiveFlow {
            id: current.flow_id.clone(),
            attempt_id: flow.attempt_id,
            expires_at: Instant::now() + Duration::from_secs(current.expires_in_secs),
        });
        if current.completed && current.authorized {
            return match self
                .adopt_completed_authorization_result(state, &current.flow_id)
                .await?
            {
                AdoptCompletedOutcome::Authorized => Ok(PollFailureOutcome::Authorized),
                AdoptCompletedOutcome::Retryable => Ok(PollFailureOutcome::Pending(
                    authorization_response(
                        current.flow_id,
                        current.attempt_id,
                        current.user_code,
                        current.verification_uri,
                        current.expires_in_secs,
                        current.interval_secs,
                        current.completed,
                        current.authorized,
                    ),
                )),
                AdoptCompletedOutcome::Persistence => Err(failure(
                    BackendErrorCode::Persistence,
                    "account_credential_persistence_failed",
                )),
            };
        }
        Ok(PollFailureOutcome::Pending(authorization_response(
            current.flow_id,
            current.attempt_id,
            current.user_code,
            current.verification_uri,
            current.expires_in_secs,
            current.interval_secs,
            current.completed,
            current.authorized,
        )))
    }

    async fn cancel_flow_identity(
        &self,
        owner: &str,
        attempt_id: u64,
        requested_flow_id: &str,
    ) -> Result<CancelFlowOutcome, BackendError> {
        let mut flow_id = requested_flow_id.to_owned();
        for _ in 0..3 {
            match self
                .marketplace
                .cancel_device_flow_exact(owner.to_owned(), attempt_id, flow_id.clone())
                .await
            {
                Ok(()) => return Ok(CancelFlowOutcome::Cancelled),
                Err(error) => {
                    let exact = self
                        .marketplace
                        .current_device_flow(Some(owner.to_owned()), Some(attempt_id))
                        .await
                        .map_err(auth_failed)?;
                    if let Some(current) = exact {
                        if current.completed && current.authorized {
                            return Ok(CancelFlowOutcome::Authorized(current.flow_id));
                        }
                        if current.flow_id != flow_id {
                            flow_id = current.flow_id;
                            continue;
                        }
                        return Err(auth_failed(error));
                    }

                    let owner_current = self
                        .marketplace
                        .current_device_flow(Some(owner.to_owned()), None)
                        .await
                        .map_err(auth_failed)?;
                    match owner_current {
                        None => return Ok(CancelFlowOutcome::AlreadyGone),
                        Some(current) if current.attempt_id == Some(attempt_id) => {
                            if current.completed && current.authorized {
                                return Ok(CancelFlowOutcome::Authorized(current.flow_id));
                            }
                            if current.flow_id != flow_id {
                                flow_id = current.flow_id;
                                continue;
                            }
                            return Err(auth_failed(error));
                        }
                        Some(_) => {
                            return Err(failure(
                                BackendErrorCode::Cancelled,
                                "account_auth_session_stale",
                            ));
                        }
                    }
                }
            }
        }
        Err(failure(
            BackendErrorCode::Cancelled,
            "account_auth_session_stale",
        ))
    }

    pub(crate) async fn execute(&self, request: Value) -> Result<Value, BackendError> {
        let command: AccountSyncCommand = serde_json::from_value(request).map_err(|_| invalid())?;
        // Reject unsupported sync operations before credentials, network, local
        // capture, recovery, or any write. This is a policy barrier, not a toggle.
        if !matches!(
            command,
            AccountSyncCommand::Status { .. }
                | AccountSyncCommand::BeginSignIn { .. }
                | AccountSyncCommand::PollSignIn { .. }
                | AccountSyncCommand::CancelSignIn { .. }
                | AccountSyncCommand::SignOut { .. }
        ) {
            return Err(failure(
                BackendErrorCode::Unsupported,
                "sync_scope_unavailable",
            ));
        }
        let mut state = self.state.lock().await;
        match command {
            AccountSyncCommand::Status {} => self.status(&mut state).await,
            AccountSyncCommand::BeginSignIn {} => {
                let existing_attempt_id = state.flow.as_ref().map(|flow| flow.attempt_id);
                let mut had_existing_flow = state.flow.is_some();
                if let Some(existing) = state.flow.clone() {
                    let current = self
                        .marketplace
                        .current_device_flow(
                            Some("cloud-sync".into()),
                            Some(existing.attempt_id),
                        )
                        .await
                        .map_err(auth_failed)?;
                    if let Some(current) = current.filter(|current| {
                        current.flow_id == existing.id
                            && current.attempt_id == Some(existing.attempt_id)
                            && valid_device_flow(
                                &current.flow_id,
                                &current.user_code,
                                &current.verification_uri,
                                current.expires_in_secs,
                                current.interval_secs,
                            )
                    }) {
                        state.flow = Some(ActiveFlow {
                            id: current.flow_id.clone(),
                            attempt_id: current.attempt_id.expect("checked above"),
                            expires_at: Instant::now()
                                + Duration::from_secs(current.expires_in_secs),
                        });
                        return Ok(authorization_response(
                            current.flow_id,
                            current.attempt_id,
                            current.user_code,
                            current.verification_uri,
                            current.expires_in_secs,
                            current.interval_secs,
                            current.completed,
                            current.authorized,
                        ));
                    }
                    let cancel_result = self
                        .marketplace
                        .cancel_device_flow_exact(
                            "cloud-sync".into(),
                            existing.attempt_id,
                            existing.id.clone(),
                        )
                        .await;
                    if let Err(error) = cancel_result {
                        let latest = self
                            .marketplace
                            .current_device_flow(
                                Some("cloud-sync".into()),
                                Some(existing.attempt_id),
                            )
                            .await
                            .map_err(auth_failed)?;
                        if let Some(latest) = latest {
                            if latest.attempt_id == Some(existing.attempt_id)
                                && valid_device_flow(
                                    &latest.flow_id,
                                    &latest.user_code,
                                    &latest.verification_uri,
                                    latest.expires_in_secs,
                                    latest.interval_secs,
                                )
                            {
                                state.flow = Some(ActiveFlow {
                                    id: latest.flow_id.clone(),
                                    attempt_id: existing.attempt_id,
                                    expires_at: Instant::now()
                                        + Duration::from_secs(latest.expires_in_secs),
                                });
                                return Ok(authorization_response(
                                    latest.flow_id,
                                    latest.attempt_id,
                                    latest.user_code,
                                    latest.verification_uri,
                                    latest.expires_in_secs,
                                    latest.interval_secs,
                                    latest.completed,
                                    latest.authorized,
                                ));
                            }
                            state.flow = Some(existing);
                            return Err(auth_failed(error));
                        }
                        // The backend already expired or discarded this exact
                        // flow. Do not let a stale local marker block a new sign-in.
                        state.flow = None;
                        had_existing_flow = false;
                    } else {
                        state.flow = None;
                        had_existing_flow = false;
                    }
                }
                if !had_existing_flow && !state.starting {
                    if let Some(current) = self
                        .marketplace
                        .current_device_flow(Some("cloud-sync".into()), None)
                        .await
                        .map_err(auth_failed)?
                    {
                        if existing_attempt_id.is_none()
                            || current.attempt_id != existing_attempt_id
                        {
                            return Err(failure(
                                BackendErrorCode::Busy,
                                "account_auth_in_progress",
                            ));
                        }
                        if !valid_device_flow(
                            &current.flow_id,
                            &current.user_code,
                            &current.verification_uri,
                            current.expires_in_secs,
                            current.interval_secs,
                        ) {
                            return Err(failure(
                                BackendErrorCode::InvalidState,
                                "invalid_account_auth_response",
                            ));
                        }
                        let attempt_id = current.attempt_id.expect("checked above");
                        state.flow = Some(ActiveFlow {
                            id: current.flow_id.clone(),
                            attempt_id,
                            expires_at: Instant::now()
                                + Duration::from_secs(current.expires_in_secs),
                        });
                        return Ok(authorization_response(
                            current.flow_id,
                            current.attempt_id,
                            current.user_code,
                            current.verification_uri,
                            current.expires_in_secs,
                            current.interval_secs,
                            current.completed,
                            current.authorized,
                        ));
                    }
                }
                if state.starting {
                    let starting_attempt_id = state.starting_attempt_id;
                    let exact = self
                        .marketplace
                        .current_device_flow(
                            Some("cloud-sync".into()),
                            starting_attempt_id,
                        )
                        .await
                        .map_err(auth_failed)?;
                    let current = if exact.is_some() {
                        exact
                    } else {
                        self.marketplace
                            .current_device_flow(Some("cloud-sync".into()), None)
                            .await
                            .map_err(auth_failed)?
                    };
                    if let Some(current) = current {
                        let Some(starting_attempt_id) = starting_attempt_id else {
                            state.starting = false;
                            state.starting_attempt_id = None;
                            return Err(failure(
                                BackendErrorCode::Busy,
                                "account_auth_in_progress",
                            ));
                        };
                        if current.attempt_id != Some(starting_attempt_id) {
                            state.starting = false;
                            state.starting_attempt_id = None;
                            return Err(failure(
                                BackendErrorCode::Busy,
                                "account_auth_in_progress",
                            ));
                        }
                        if !valid_device_flow(
                            &current.flow_id,
                            &current.user_code,
                            &current.verification_uri,
                            current.expires_in_secs,
                            current.interval_secs,
                        ) {
                            self.marketplace
                                .cancel_device_flow_exact(
                                    "cloud-sync".into(),
                                    starting_attempt_id,
                                    current.flow_id.clone(),
                                )
                                .await
                                .map_err(auth_failed)?;
                            state.starting = false;
                            state.starting_attempt_id = None;
                            return Err(failure(
                                BackendErrorCode::InvalidState,
                                "invalid_account_auth_response",
                            ));
                        }
                        let Some(attempt_id) = current.attempt_id else {
                            self.marketplace
                                .cancel_device_flow_exact(
                                    "cloud-sync".into(),
                                    starting_attempt_id,
                                    current.flow_id.clone(),
                                )
                                .await
                                .map_err(auth_failed)?;
                            state.starting = false;
                            state.starting_attempt_id = None;
                            return Err(failure(
                                BackendErrorCode::InvalidState,
                                "invalid_account_auth_response",
                            ));
                        };
                        state.starting = false;
                        state.starting_attempt_id = None;
                        state.flow = Some(ActiveFlow {
                            id: current.flow_id.clone(),
                            attempt_id,
                            expires_at: Instant::now()
                                + Duration::from_secs(current.expires_in_secs),
                        });
                        return Ok(authorization_response(
                            current.flow_id,
                            current.attempt_id,
                            current.user_code,
                            current.verification_uri,
                            current.expires_in_secs,
                            current.interval_secs,
                            current.completed,
                            current.authorized,
                        ));
                    }
                    state.starting = false;
                    state.starting_attempt_id = None;
                }
                let attempt_id = new_attempt_id();
                state.starting = true;
                state.starting_attempt_id = Some(attempt_id);
                let flow = match self
                    .marketplace
                    .start_device_flow(Some("cloud-sync".into()), Some(attempt_id))
                    .await
                {
                    Ok(flow) => flow,
                    Err(error) => {
                        state.starting = false;
                        state.starting_attempt_id = None;
                        return Err(auth_failed(error));
                    }
                };
                // Core only guarantees HTTPS. Do not let server-supplied URLs
                // turn the native browser action into an arbitrary navigation.
                if !valid_device_flow(
                    &flow.flow_id,
                    &flow.user_code,
                    &flow.verification_uri,
                    flow.expires_in_secs,
                    flow.interval_secs,
                ) {
                    self.marketplace
                        .cancel_device_flow_exact(
                            "cloud-sync".into(),
                            attempt_id,
                            flow.flow_id.clone(),
                        )
                        .await
                        .map_err(auth_failed)?;
                    state.starting = false;
                    state.starting_attempt_id = None;
                    return Err(failure(
                        BackendErrorCode::InvalidState,
                        "invalid_account_auth_response",
                    ));
                }
                state.starting = false;
                state.starting_attempt_id = None;
                state.flow = Some(ActiveFlow {
                    id: flow.flow_id.clone(),
                    attempt_id,
                    expires_at: Instant::now() + Duration::from_secs(flow.expires_in_secs),
                });
                Ok(authorization_response(
                    flow.flow_id,
                    Some(attempt_id),
                    flow.user_code,
                    flow.verification_uri,
                    flow.expires_in_secs,
                    flow.interval_secs,
                    false,
                    false,
                ))
            }
            AccountSyncCommand::PollSignIn {
                authorization_session_id: id,
                attempt_id,
            } => {
                session_id(&id)?;
                let flow = state
                    .flow
                    .as_ref()
                    .filter(|flow| {
                        flow.id == id
                            && attempt_id.map_or(true, |attempt_id| flow.attempt_id == attempt_id)
                    })
                    .cloned()
                    .ok_or_else(|| {
                        failure(BackendErrorCode::Cancelled, "account_auth_session_stale")
                    })?;
                if Instant::now() >= flow.expires_at {
                    let flow_attempt_id = flow.attempt_id;
                    let flow_id = id.clone();
                    self.marketplace
                        .cancel_device_flow_exact("cloud-sync".into(), flow_attempt_id, flow_id)
                        .await
                        .map_err(auth_failed)?;
                    state.flow = None;
                    return Ok(json!({"status":"expired"}));
                }
                let polled = match self.marketplace.poll_device_flow(id).await {
                    Ok(result) => result,
                    Err(_) => {
                        match self.reconcile_poll_failure(&mut state, &flow).await? {
                            PollFailureOutcome::Pending(authorization) => {
                                return Ok(json!({
                                    "status":"pending",
                                    "slowDown":false,
                                    "authorization":authorization
                                }));
                            }
                            PollFailureOutcome::Authorized => {
                                let status = self.status(&mut state).await?;
                                state.flow = None;
                                return Ok(json!({"status":"signed_in","state":status}));
                            }
                            PollFailureOutcome::Gone => {
                                state.flow = None;
                                return Ok(json!({"status":"failed"}));
                            }
                        }
                    }
                };
                match polled {
                    OAuthPollResult::Pending => Ok(json!({"status":"pending","slowDown":false})),
                    OAuthPollResult::SlowDown => Ok(json!({"status":"pending","slowDown":true})),
                    OAuthPollResult::Authorized { login } => {
                        state.verified = None;
                        if !valid_login(&login) {
                            state.flow = None;
                            self.marketplace.logout().await.map_err(auth_failed)?;
                            return Err(failure(
                                BackendErrorCode::InvalidState,
                                "invalid_account_auth_response",
                            ));
                        }
                        let token = self
                            .credentials
                            .read(token_key()?)
                            .await
                            .map_err(auth_failed)?
                            .ok_or_else(|| {
                                failure(BackendErrorCode::InvalidState, "account_auth_failed")
                            })?;
                        state.verified = Some(VerifiedLogin { login, token });
                        let status = self.status(&mut state).await?;
                        state.flow = None;
                        Ok(json!({"status":"signed_in","state":status}))
                    }
                    // Core's Error message may contain an OAuth server body.
                    // Never expose or classify by free-form upstream text.
                    OAuthPollResult::Error { message }
                        if message == "save Marketplace credential failed" =>
                    {
                        Err(failure(
                            BackendErrorCode::Persistence,
                            "account_credential_persistence_failed",
                        ))
                    }
                    OAuthPollResult::Error { .. } => {
                        match self.reconcile_poll_failure(&mut state, &flow).await? {
                            PollFailureOutcome::Pending(authorization) => Ok(json!({
                                "status":"pending",
                                "slowDown":false,
                                "authorization":authorization
                            })),
                            PollFailureOutcome::Authorized => {
                                let status = self.status(&mut state).await?;
                                state.flow = None;
                                Ok(json!({"status":"signed_in","state":status}))
                            }
                            PollFailureOutcome::Gone => {
                                state.flow = None;
                                Ok(json!({"status":"failed"}))
                            }
                        }
                    }
                }
            }
            AccountSyncCommand::CancelSignIn {
                authorization_session_id: id,
                attempt_id,
            } => {
                if let Some(id) = id {
                    session_id(&id)?;
                    if state
                        .flow
                        .as_ref()
                        .filter(|flow| flow.id == id)
                        .is_some_and(|flow| {
                            attempt_id.is_some_and(|requested| requested != flow.attempt_id)
                        })
                    {
                        return Err(failure(
                            BackendErrorCode::Cancelled,
                            "account_auth_session_stale",
                        ));
                    }
                    let local_flow = state
                        .flow
                        .as_ref()
                        .filter(|flow| flow.id == id)
                        .cloned();
                    let expected_attempt = attempt_id.or(local_flow.as_ref().map(|flow| flow.attempt_id));
                    let Some(expected_attempt) = expected_attempt else {
                        return Err(failure(
                            BackendErrorCode::Cancelled,
                            "account_auth_session_stale",
                        ));
                    };
                    state.starting = false;
                    state.starting_attempt_id = None;

                    if local_flow.is_some() {
                        match self
                            .cancel_flow_identity("cloud-sync", expected_attempt, &id)
                            .await?
                        {
                            CancelFlowOutcome::Cancelled | CancelFlowOutcome::AlreadyGone => {
                                state.flow = None;
                                return Ok(cancel_response(false));
                            }
                            CancelFlowOutcome::Authorized(flow_id) => {
                                if self
                                    .adopt_completed_authorization(&mut state, &flow_id)
                                    .await?
                                {
                                    state.flow = None;
                                    return Ok(cancel_response(true));
                                }
                                return Err(failure(
                                    BackendErrorCode::InvalidState,
                                    "account_auth_failed",
                                ));
                            }
                        }
                    }

                    match self
                        .cancel_flow_identity("cloud-sync", expected_attempt, &id)
                        .await?
                    {
                        CancelFlowOutcome::Cancelled | CancelFlowOutcome::AlreadyGone => {
                            return Ok(cancel_response(false));
                        }
                        CancelFlowOutcome::Authorized(flow_id) => {
                            if self
                                .adopt_completed_authorization(&mut state, &flow_id)
                                .await?
                            {
                                return Ok(cancel_response(true));
                            }
                            return Err(failure(
                                BackendErrorCode::InvalidState,
                                "account_auth_failed",
                            ));
                        }
                    }
                } else {
                    state.starting = false;
                    let starting_attempt_id = state.starting_attempt_id.take();
                    if let Some(flow) = state.flow.clone() {
                        let flow_id = flow.id.clone();
                        let attempt_id = flow.attempt_id;
                        match self
                            .cancel_flow_identity("cloud-sync", attempt_id, &flow_id)
                            .await?
                        {
                            CancelFlowOutcome::Cancelled | CancelFlowOutcome::AlreadyGone => {
                                state.flow = None;
                            }
                            CancelFlowOutcome::Authorized(completed_flow_id) => {
                                if self
                                    .adopt_completed_authorization(&mut state, &completed_flow_id)
                                    .await?
                                {
                                    state.flow = None;
                                    return Ok(cancel_response(true));
                                }
                                return Err(failure(
                                    BackendErrorCode::InvalidState,
                                    "account_auth_failed",
                                ));
                            }
                        }
                    } else if let Some(attempt_id) = starting_attempt_id {
                        let current = self
                            .marketplace
                            .current_device_flow(
                                Some("cloud-sync".into()),
                                Some(attempt_id),
                            )
                            .await
                            .map_err(auth_failed)?;
                        if let Some(current) = current {
                            if current.attempt_id != Some(attempt_id) {
                                return Err(failure(
                                    BackendErrorCode::Cancelled,
                                    "account_auth_session_stale",
                                ));
                            }
                            let flow_id = current.flow_id.clone();
                            if current.completed && current.authorized {
                                if self
                                    .adopt_completed_authorization(&mut state, &flow_id)
                                    .await?
                                {
                                    return Ok(cancel_response(true));
                                }
                                return Err(failure(
                                    BackendErrorCode::InvalidState,
                                    "account_auth_failed",
                                ));
                            }
                            match self
                                .cancel_flow_identity("cloud-sync", attempt_id, &flow_id)
                                .await?
                            {
                                CancelFlowOutcome::Cancelled | CancelFlowOutcome::AlreadyGone => {}
                                CancelFlowOutcome::Authorized(completed_flow_id) => {
                                    if self
                                        .adopt_completed_authorization(&mut state, &completed_flow_id)
                                        .await?
                                    {
                                        return Ok(cancel_response(true));
                                    }
                                    return Err(failure(
                                        BackendErrorCode::InvalidState,
                                        "account_auth_failed",
                                    ));
                                }
                            }
                        }
                    }
                }
                Ok(cancel_response(false))
            }
            AccountSyncCommand::SignOut {} => {
                let active_flow = state.flow.take();
                let starting_attempt_id = state.starting_attempt_id.take();
                state.starting = false;
                state.verified = None;
                let cancelled = async {
                    if let Some(flow) = active_flow {
                        self.cancel_flow_identity("cloud-sync", flow.attempt_id, &flow.id)
                            .await
                            .map(|_| ())?;
                    } else if let Some(attempt_id) = starting_attempt_id {
                        if let Some(current) = self
                            .marketplace
                            .current_device_flow(Some("cloud-sync".into()), Some(attempt_id))
                            .await
                            .map_err(auth_failed)?
                        {
                            self.cancel_flow_identity("cloud-sync", attempt_id, &current.flow_id)
                                .await
                                .map(|_| ())?;
                        }
                    }
                    Ok::<(), BackendError>(())
                }
                .await;
                let logged_out = self.marketplace.logout().await;
                logged_out.map_err(auth_failed)?;
                cancelled.map_err(auth_failed)?;
                self.status(&mut state).await
            }
            _ => unreachable!("sync operations rejected before I/O"),
        }
    }
}
