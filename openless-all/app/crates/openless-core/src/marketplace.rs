//! Shared Marketplace and GitHub device-flow orchestration.

use std::collections::HashSet;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use futures_util::future::BoxFuture;
use futures_util::StreamExt;

use crate::credentials::{CredentialKey, CredentialNamespace, CredentialStore, SecretValue};
use crate::domains::{
    MarketplaceApi, MarketplaceAuthStatus, MarketplaceDetail, MarketplaceLikeResult,
    MarketplaceListItem, MarketplaceMyPackItem, MarketplaceQuery, MarketplaceUploadResult,
    OAuthCurrentDeviceFlow, OAuthDeviceFlow, OAuthPollResult,
};
use crate::errors::{BackendError, BackendErrorCode};
use crate::events::{BackendEventKind, BackendEventPublisher};
use crate::types::StylePackChange;
use crate::{PreferencesStore, StylePack, StylePackStore};

pub const MARKETPLACE_GITHUB_TOKEN_ACCOUNT: &str = "github.oauth_token";
pub const MARKETPLACE_BASE_URL: &str = "https://apic.openless.top";
/// Cloud sync shares the marketplace host but runs on its own listener port;
/// the sync service owner deploys TLS on this port.
pub const CLOUD_SYNC_BASE_URL: &str = "https://apic.openless.top:9443";

#[derive(Debug, Clone)]
pub struct MarketplaceConfig {
    pub(crate) encrypted_sync_config: Option<crate::cloud_sync_e2ee::EncryptedSyncConfig>,
    pub base_url: reqwest::Url,
    pub cloud_sync_base_url: reqwest::Url,
    pub github_client_id: String,
    pub github_device_code_url: reqwest::Url,
    pub github_access_token_url: reqwest::Url,
    pub github_user_url: reqwest::Url,
}

impl MarketplaceConfig {
    /// The cloud sync endpoint defaults to the given base URL so contract tests
    /// can point both services at one local mock; production pairs the
    /// marketplace host with the dedicated [`CLOUD_SYNC_BASE_URL`].
    pub fn new(base_url: impl AsRef<str>) -> Result<Self, BackendError> {
        Self::with_cloud_sync_base_url(base_url, None)
    }

    pub fn with_cloud_sync_base_url(
        base_url: impl AsRef<str>,
        cloud_sync_base_url: Option<&str>,
    ) -> Result<Self, BackendError> {
        let parse = |value: &str, name: &str| {
            reqwest::Url::parse(value).map_err(|_| {
                BackendError::new(
                    BackendErrorCode::InvalidArgument,
                    format!("invalid {name} URL"),
                )
            })
        };
        let github_client_id = std::env::var("GITHUB_OAUTH_CLIENT_ID")
            .ok()
            .filter(|value| !value.trim().is_empty())
            .unwrap_or_else(|| "Ov23liyv3nEucG7oMHNE".into());
        Ok(Self {
            encrypted_sync_config: None,
            base_url: parse(base_url.as_ref(), "marketplace")?,
            cloud_sync_base_url: match cloud_sync_base_url {
                Some(value) => parse(value, "cloud sync")?,
                None => parse(base_url.as_ref(), "marketplace")?,
            },
            github_client_id,
            github_device_code_url: parse(
                "https://github.com/login/device/code",
                "GitHub device code",
            )?,
            github_access_token_url: parse(
                "https://github.com/login/oauth/access_token",
                "GitHub access token",
            )?,
            github_user_url: parse("https://api.github.com/user", "GitHub user")?,
        })
    }

    pub fn production() -> Self {
        Self::with_cloud_sync_base_url(MARKETPLACE_BASE_URL, Some(CLOUD_SYNC_BASE_URL))
            .expect("built-in Marketplace URLs are valid")
    }

    /// Opt in after the host provides the controlled credential and UI bridges.
    pub fn with_encrypted_sync(
        mut self,
        config: crate::cloud_sync_e2ee::EncryptedSyncConfig,
    ) -> Self {
        self.encrypted_sync_config = Some(config);
        self
    }
}

#[derive(Clone)]
struct SecretDeviceCode(String);

impl std::fmt::Debug for SecretDeviceCode {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        formatter.write_str("SecretDeviceCode([REDACTED])")
    }
}

#[derive(Clone)]
struct ActiveDeviceFlow {
    flow_id: String,
    owner: Option<String>,
    attempt_id: Option<u64>,
    user_code: String,
    verification_uri: String,
    generation: u64,
    device_code: SecretDeviceCode,
    expires_at: Instant,
    interval: Duration,
    last_poll_at: Option<Instant>,
    near_expiry_poll_used: bool,
    poll_id: u64,
}

#[derive(Clone)]
struct DevicePollLease {
    flow_id: String,
    generation: u64,
    device_code: SecretDeviceCode,
    expires_at: Instant,
    poll_id: u64,
}

#[derive(Clone)]
struct CompletedDeviceFlow {
    flow_id: String,
    owner: Option<String>,
    attempt_id: Option<u64>,
    user_code: String,
    verification_uri: String,
    access_token: SecretValue,
    login: Option<String>,
    expires_at: Instant,
    interval: Duration,
    persisted: bool,
}

enum PollPermit {
    Ready(DevicePollLease),
    Completed(CompletedDeviceFlow),
    TooSoon,
    Invalid(&'static str),
}

#[derive(Default)]
struct DeviceFlowRegistry {
    generation: u64,
    active: Option<ActiveDeviceFlow>,
    completed: Option<CompletedDeviceFlow>,
    next_poll_id: u64,
    in_flight_polls: HashSet<u64>,
}

const OAUTH_FLOW_CANCELLED: &str = "OAuth 登录已取消，请重新发起登录";
const OAUTH_FLOW_EXPIRED: &str = "OAuth 设备码已过期，请重新发起登录";
const OAUTH_FLOW_IN_PROGRESS: &str = "OAuth 登录已在其他入口进行中，请继续当前登录";
const OAUTH_COMPLETED_REPLAY_GRACE: Duration = Duration::from_secs(300);

impl DeviceFlowRegistry {
    fn begin_start(&mut self, now: Instant) -> Result<u64, BackendError> {
        if self
            .active
            .as_ref()
            .is_some_and(|active| now >= active.expires_at)
        {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.in_flight_polls.clear();
        }
        if self
            .completed
            .as_ref()
            .is_some_and(|completed| now >= completed.expires_at)
        {
            self.completed = None;
            self.in_flight_polls.clear();
        }
        if self.completed.as_ref().is_some_and(|completed| completed.persisted) {
            self.completed = None;
            self.in_flight_polls.clear();
        }
        if self.active.is_some() || self.completed.is_some() {
            return Err(BackendError::new(
                BackendErrorCode::Busy,
                OAUTH_FLOW_IN_PROGRESS,
            ));
        }
        self.generation = self.generation.wrapping_add(1);
        Ok(self.generation)
    }

    fn activate(
        &mut self,
        generation: u64,
        flow_id: String,
        owner: Option<String>,
        attempt_id: Option<u64>,
        user_code: String,
        verification_uri: String,
        device_code: SecretDeviceCode,
        expires_at: Instant,
        interval: Duration,
    ) -> Result<(), BackendError> {
        if generation != self.generation {
            return Err(BackendError::new(
                BackendErrorCode::Cancelled,
                OAUTH_FLOW_CANCELLED,
            ));
        }
        self.active = Some(ActiveDeviceFlow {
            flow_id,
            owner,
            attempt_id,
            user_code,
            verification_uri,
            generation,
            device_code,
            expires_at,
            interval,
            last_poll_at: None,
            near_expiry_poll_used: false,
            poll_id: 0,
        });
        Ok(())
    }

    fn current(
        &mut self,
        now: Instant,
        owner: Option<&str>,
        attempt_id: Option<u64>,
    ) -> Option<OAuthCurrentDeviceFlow> {
        if let Some(active) = self.active.as_ref() {
            if now >= active.expires_at {
                self.generation = self.generation.wrapping_add(1);
                self.active = None;
                self.in_flight_polls.clear();
                return None;
            }
            if owner.is_some() && active.owner.as_deref() != owner {
                return None;
            }
            if attempt_id.is_some() && active.attempt_id != attempt_id {
                return None;
            }
            let expires_in_secs = active
                .expires_at
                .saturating_duration_since(now)
                .as_secs()
                .max(1);
            return Some(OAuthCurrentDeviceFlow {
                flow_id: active.flow_id.clone(),
                attempt_id: active.attempt_id,
                user_code: active.user_code.clone(),
                verification_uri: active.verification_uri.clone(),
                expires_in_secs,
                interval_secs: active.interval.as_secs().max(1).min(expires_in_secs),
                completed: false,
                authorized: false,
            });
        }
        let completed = self.completed.as_ref()?;
        if owner.is_some() && completed.owner.as_deref() != owner {
            return None;
        }
        if attempt_id.is_some() && completed.attempt_id != attempt_id {
            return None;
        }
        if now >= completed.expires_at {
            self.completed = None;
            self.in_flight_polls.clear();
            return None;
        }
        let expires_in_secs = completed
            .expires_at
            .saturating_duration_since(now)
            .as_secs()
            .max(1);
        Some(OAuthCurrentDeviceFlow {
            flow_id: completed.flow_id.clone(),
            attempt_id: completed.attempt_id,
            user_code: completed.user_code.clone(),
            verification_uri: completed.verification_uri.clone(),
            expires_in_secs,
            interval_secs: completed.interval.as_secs().max(1).min(expires_in_secs),
            completed: true,
            authorized: completed.persisted,
        })
    }

    fn invalidate_generation(&mut self, generation: u64) {
        if self.generation == generation {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.completed = None;
            self.in_flight_polls.clear();
        }
    }

    fn cancel(&mut self, flow_id: Option<&str>) -> Result<(), BackendError> {
        let matches_active = match (flow_id, self.active.as_ref()) {
            (Some(expected), Some(active)) => active.flow_id == expected,
            (Some(_), None) => false,
            (None, _) => true,
        };
        let matches_completed = match (flow_id, self.completed.as_ref()) {
            (Some(expected), Some(completed)) => {
                if completed.flow_id == expected && completed.persisted {
                    return Err(BackendError::new(
                        BackendErrorCode::InvalidState,
                        "OAuth authorization has already completed",
                    ));
                }
                completed.flow_id == expected
            }
            (Some(_), None) => false,
            (None, _) => true,
        };
        if flow_id.is_some()
            && self.active.is_some()
            && !matches_active
            && !matches_completed
        {
            return Err(BackendError::new(
                BackendErrorCode::Cancelled,
                "OAuth flow is no longer current",
            ));
        }
        if flow_id.is_some()
            && self.completed.is_some()
            && !matches_active
            && !matches_completed
        {
            return Err(BackendError::new(
                BackendErrorCode::Cancelled,
                "OAuth flow is no longer current",
            ));
        }
        if matches_active || matches_completed {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.completed = None;
            self.in_flight_polls.clear();
        }
        Ok(())
    }

    fn cancel_exact(
        &mut self,
        flow_id: &str,
        owner: &str,
        attempt_id: u64,
    ) -> Result<(), BackendError> {
        let now = Instant::now();
        let expired_active_matches = self.active.as_ref().is_some_and(|flow| {
            now >= flow.expires_at
                && flow.flow_id == flow_id
                && flow.owner.as_deref() == Some(owner)
                && flow.attempt_id == Some(attempt_id)
        });
        let expired_completed_matches = self.completed.as_ref().is_some_and(|flow| {
            now >= flow.expires_at
                && flow.flow_id == flow_id
                && flow.owner.as_deref() == Some(owner)
                && flow.attempt_id == Some(attempt_id)
        });
        if expired_active_matches || expired_completed_matches {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.completed = None;
            self.in_flight_polls.clear();
            return Ok(());
        }
        if self
            .active
            .as_ref()
            .is_some_and(|flow| now >= flow.expires_at)
        {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.in_flight_polls.clear();
        }
        if self
            .completed
            .as_ref()
            .is_some_and(|flow| now >= flow.expires_at)
        {
            self.completed = None;
            self.in_flight_polls.clear();
        }
        let active = self.active.as_ref();
        let completed = self.completed.as_ref();
        let active_matches = active.is_some_and(|flow| {
            flow.flow_id == flow_id
                && flow.owner.as_deref() == Some(owner)
                && flow.attempt_id == Some(attempt_id)
        });
        let completed_matches = completed.is_some_and(|flow| {
            flow.flow_id == flow_id
                && flow.owner.as_deref() == Some(owner)
                && flow.attempt_id == Some(attempt_id)
        });
        if completed_matches
            && completed.is_some_and(|flow| flow.persisted)
        {
            return Err(BackendError::new(
                BackendErrorCode::InvalidState,
                "OAuth authorization has already completed",
            ));
        }
        if !active_matches && !completed_matches {
            return Err(BackendError::new(
                BackendErrorCode::Cancelled,
                "OAuth flow identity is no longer current",
            ));
        }
        self.generation = self.generation.wrapping_add(1);
        self.active = None;
        self.completed = None;
        self.in_flight_polls.clear();
        Ok(())
    }

    fn release_lease(&mut self, lease: &DevicePollLease) -> bool {
        self.in_flight_polls.remove(&lease.poll_id)
    }

    fn cancel_lease_if_last(&mut self, lease: &DevicePollLease) -> bool {
        let removed = self.in_flight_polls.remove(&lease.poll_id);
        let matches = self.active.as_ref().is_some_and(|active| {
            active.flow_id == lease.flow_id
                && active.generation == lease.generation
        });
        if removed && matches && self.in_flight_polls.is_empty() {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.completed = None;
        }
        matches
    }

    fn clear_completed_for_token(&mut self, token: &SecretValue) {
        if self.completed.as_ref().is_some_and(|completed| {
            completed.access_token.expose_secret() == token.expose_secret()
        }) {
            self.completed = None;
        }
    }

    fn discard_completed_flow(&mut self, flow_id: &str, token: &SecretValue) {
        if self.completed.as_ref().is_some_and(|completed| {
            completed.flow_id == flow_id
                && completed.access_token.expose_secret() == token.expose_secret()
        }) {
            self.completed = None;
            self.in_flight_polls.clear();
        }
    }

    fn completed_flow(&mut self, flow_id: &str, now: Instant) -> Option<CompletedDeviceFlow> {
        let completed = self.completed.as_ref()?;
        if completed.flow_id != flow_id {
            return None;
        }
        if now >= completed.expires_at {
            self.completed = None;
            self.in_flight_polls.clear();
            return None;
        }
        Some(completed.clone())
    }

    fn poll_permit(&mut self, flow_id: &str, now: Instant) -> PollPermit {
        if let Some(completed) = self.completed.as_ref() {
            if completed.flow_id == flow_id {
                if now < completed.expires_at {
                    return PollPermit::Completed(completed.clone());
                }
                self.completed = None;
                self.in_flight_polls.clear();
                return PollPermit::Invalid(OAUTH_FLOW_EXPIRED);
            }
        }
        let Some(active) = self.active.as_mut() else {
            return PollPermit::Invalid(OAUTH_FLOW_CANCELLED);
        };
        if active.flow_id != flow_id {
            return PollPermit::Invalid(OAUTH_FLOW_CANCELLED);
        }
        if now >= active.expires_at {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.in_flight_polls.clear();
            return PollPermit::Invalid(OAUTH_FLOW_EXPIRED);
        }
        if let Some(last) = active.last_poll_at {
            let elapsed = now.saturating_duration_since(last);
            if elapsed < active.interval {
                let next_allowed = now
                    .checked_add(active.interval.saturating_sub(elapsed))
                    .unwrap_or(active.expires_at);
                if next_allowed < active.expires_at {
                    return PollPermit::TooSoon;
                }
                if active.near_expiry_poll_used {
                    return PollPermit::TooSoon;
                }
                active.near_expiry_poll_used = true;
            }
        }
        self.next_poll_id = self.next_poll_id.wrapping_add(1);
        let poll_id = self.next_poll_id;
        let lease = {
            active.last_poll_at = Some(now);
            active.poll_id = poll_id;
            DevicePollLease {
                flow_id: active.flow_id.clone(),
                generation: active.generation,
                device_code: active.device_code.clone(),
                expires_at: active.expires_at,
                poll_id,
            }
        };
        self.in_flight_polls.insert(poll_id);
        PollPermit::Ready(lease)
    }

    fn promote_token(
        &mut self,
        lease: &DevicePollLease,
        access_token: SecretValue,
    ) -> Option<CompletedDeviceFlow> {
        self.release_lease(lease);
        let expired = self.active.as_ref().is_some_and(|active| {
            active.flow_id == lease.flow_id
                && active.generation == lease.generation
                && Instant::now() >= active.expires_at
        });
        if expired {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.in_flight_polls.clear();
            return None;
        }
        let matches = self.active.as_ref().is_some_and(|active| {
            active.flow_id == lease.flow_id
                && active.generation == lease.generation
                && Instant::now() < active.expires_at
        });
        if !matches {
            return None;
        }
        let (owner, attempt_id, user_code, verification_uri, interval) = {
            let active = self.active.as_ref().expect("matched active flow");
            (
                active.owner.clone(),
                active.attempt_id,
                active.user_code.clone(),
                active.verification_uri.clone(),
                active.interval,
            )
        };
        self.generation = self.generation.wrapping_add(1);
        self.active = None;
        let completed = CompletedDeviceFlow {
            flow_id: lease.flow_id.clone(),
            owner,
            attempt_id,
            user_code,
            verification_uri,
            access_token,
            login: None,
            expires_at: Instant::now() + OAUTH_COMPLETED_REPLAY_GRACE,
            interval,
            persisted: false,
        };
        self.completed = Some(completed.clone());
        self.in_flight_polls.clear();
        Some(completed)
    }

    fn flow_is_active(&mut self, lease: &DevicePollLease, now: Instant) -> bool {
        let expired = self.active.as_ref().is_some_and(|active| {
            active.flow_id == lease.flow_id
                && active.generation == lease.generation
                && now >= active.expires_at
        });
        if expired {
            self.generation = self.generation.wrapping_add(1);
            self.active = None;
            self.in_flight_polls.clear();
            return false;
        }
        self.active.as_ref().is_some_and(|active| {
            active.flow_id == lease.flow_id
                && active.generation == lease.generation
                && now < active.expires_at
        })
    }

    fn apply_slow_down_for_flow(&mut self, lease: &DevicePollLease, now: Instant) -> bool {
        let Some(active) = self.active.as_ref() else {
            return false;
        };
        if now >= active.expires_at
            || active.flow_id != lease.flow_id
            || active.generation != lease.generation
        {
            return false;
        }
        if let Some(active) = self.active.as_mut() {
            active.interval = active.interval.saturating_add(Duration::from_secs(5));
        }
        true
    }
}

#[derive(Clone)]
pub(crate) struct MarketplaceService {
    config: MarketplaceConfig,
    #[allow(dead_code)]
    credential_store: Arc<dyn CredentialStore>,
    #[allow(dead_code)]
    preferences: Arc<PreferencesStore>,
    #[allow(dead_code)]
    style_packs: Arc<StylePackStore>,
    #[allow(dead_code)]
    events: BackendEventPublisher,
    #[allow(dead_code)]
    style_pack_revision: Arc<AtomicU64>,
    #[allow(dead_code)]
    auth_tombstoned: Arc<AtomicBool>,
    #[allow(dead_code)]
    install_lock: Arc<tokio::sync::Mutex<()>>,
    auth_mutation_lock: Arc<tokio::sync::Mutex<()>>,
    device_flows: Arc<tokio::sync::Mutex<DeviceFlowRegistry>>,
    cloud_sync_oauth_invalidator: Arc<Mutex<Option<Arc<dyn Fn(SecretValue) + Send + Sync>>>>,
}

impl MarketplaceService {
    pub(crate) fn new(
        config: MarketplaceConfig,
        credential_store: Arc<dyn CredentialStore>,
        preferences: Arc<PreferencesStore>,
        style_packs: Arc<StylePackStore>,
        events: BackendEventPublisher,
        style_pack_revision: Arc<AtomicU64>,
    ) -> Result<Self, BackendError> {
        Ok(Self {
            config,
            credential_store,
            preferences,
            style_packs,
            events,
            style_pack_revision,
            auth_tombstoned: Arc::new(AtomicBool::new(false)),
            install_lock: Arc::new(tokio::sync::Mutex::new(())),
            auth_mutation_lock: Arc::new(tokio::sync::Mutex::new(())),
            device_flows: Arc::new(tokio::sync::Mutex::new(DeviceFlowRegistry::default())),
            cloud_sync_oauth_invalidator: Arc::new(Mutex::new(None)),
        })
    }

    pub(crate) fn set_cloud_sync_oauth_invalidator(
        &self,
        callback: Arc<dyn Fn(SecretValue) + Send + Sync>,
    ) {
        if let Ok(mut slot) = self.cloud_sync_oauth_invalidator.lock() {
            *slot = Some(callback);
        }
    }

    fn schedule_cloud_sync_oauth_invalidation(&self, token: SecretValue) {
        let callback = self
            .cloud_sync_oauth_invalidator
            .lock()
            .ok()
            .and_then(|slot| slot.clone());
        if let Some(callback) = callback {
            callback(token);
        }
    }

    pub(crate) fn public_url(&self, path: &str) -> Result<reqwest::Url, BackendError> {
        self.config.base_url.join(path).map_err(|_| {
            BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid Marketplace request URL",
            )
        })
    }

    pub(crate) fn cloud_sync_url(&self, path: &str) -> Result<reqwest::Url, BackendError> {
        self.config.cloud_sync_base_url.join(path).map_err(|_| {
            BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid cloud sync request URL",
            )
        })
    }

    async fn send_with_retry<F>(&self, make: F) -> Result<reqwest::Response, BackendError>
    where
        F: Fn() -> reqwest::RequestBuilder,
    {
        const MAX_ATTEMPTS: u32 = 10;
        let mut attempt = 0;
        loop {
            attempt += 1;
            match make().send().await {
                Ok(response) => return Ok(response),
                Err(error) if error.is_connect() && attempt < MAX_ATTEMPTS => {
                    let backoff = (150u64 * 2u64.pow((attempt - 1).min(3))).min(900);
                    tokio::time::sleep(Duration::from_millis(backoff)).await;
                }
                Err(_) => {
                    return Err(BackendError::new(
                        BackendErrorCode::Provider,
                        "Marketplace request failed",
                    ))
                }
            }
        }
    }

    async fn public_get(
        &self,
        url: reqwest::Url,
        timeout: Duration,
    ) -> Result<reqwest::Response, BackendError> {
        // Resolve the cached client for every request so a saved or live proxy
        // opt-out takes effect. Anonymous requests add no auth to this client;
        // the shared no-redirect policy also protects OAuth/bearer requests.
        let response = self
            .send_with_retry(|| {
                crate::net::credential_http_for_url(url.as_str())
                    .get(url.clone())
                    .timeout(timeout)
            })
            .await?;
        if response.status().is_redirection() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                "marketplace_public_redirect_rejected",
            ));
        }
        if !response.status().is_success() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                format!("Marketplace request HTTP {}", response.status()),
            ));
        }
        Ok(response)
    }

    async fn download_archive_impl(&self, pack_id: &str) -> Result<Vec<u8>, BackendError> {
        if !is_remote_pack_id(pack_id) {
            return Err(BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid Marketplace pack id",
            ));
        }
        let url = self.public_url(&format!("packs/{pack_id}/download"))?;
        let response = self.public_get(url, Duration::from_secs(30)).await?;
        let limit = crate::style_pack_archive::STYLE_PACK_ARCHIVE_MAX_COMPRESSED_BYTES;
        if response
            .content_length()
            .is_some_and(|length| length > limit as u64)
        {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                format!("Marketplace archive exceeds {limit} compressed bytes"),
            ));
        }
        let capacity = response
            .content_length()
            .and_then(|length| usize::try_from(length).ok())
            .unwrap_or(0)
            .min(limit);
        let mut bytes = Vec::with_capacity(capacity);
        let mut stream = response.bytes_stream();
        while let Some(chunk) = stream.next().await {
            let chunk = chunk.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "read Marketplace archive failed",
                )
            })?;
            if bytes.len().saturating_add(chunk.len()) > limit {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    format!("Marketplace archive exceeds {limit} streamed compressed bytes"),
                ));
            }
            bytes.extend_from_slice(&chunk);
        }
        crate::style_pack_archive::validate_style_pack_archive_bytes(&bytes).map_err(|_| {
            BackendError::new(
                BackendErrorCode::Provider,
                "Marketplace returned an invalid style pack archive",
            )
        })?;
        Ok(bytes)
    }

    async fn install_impl(&self, pack_id: String) -> Result<StylePack, BackendError> {
        if !is_remote_pack_id(&pack_id) {
            return Err(BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid Marketplace pack id",
            ));
        }
        let _guard = self.install_lock.try_lock().map_err(|_| {
            BackendError::new(
                BackendErrorCode::Busy,
                "another Marketplace installation is already running",
            )
        })?;
        let detail = MarketplaceApi::detail(self, pack_id.clone()).await?;
        let archive = self.download_archive_impl(&pack_id).await?;
        let pack = self.style_packs.import_from_zip_bytes_with_origin(
            &archive,
            pack_id,
            Some(detail.summary.author_login),
        )?;
        let revision = self.style_pack_revision.fetch_add(1, Ordering::AcqRel) + 1;
        self.events.publish(
            None,
            BackendEventKind::StylePacksChanged(StylePackChange { revision }),
        );
        Ok(pack)
    }

    fn token_key() -> Result<CredentialKey, BackendError> {
        CredentialKey::new(
            CredentialNamespace::Marketplace,
            None,
            MARKETPLACE_GITHUB_TOKEN_ACCOUNT,
        )
    }

    fn authentication_required() -> BackendError {
        BackendError::new(
            BackendErrorCode::PermissionDenied,
            "marketplace_auth_required: GitHub sign-in expired or is missing; sign in again",
        )
    }

    pub(crate) async fn read_access_token(&self) -> Result<SecretValue, BackendError> {
        if self.auth_tombstoned.load(Ordering::Acquire) {
            return Err(Self::authentication_required());
        }
        self.credential_store
            .read(Self::token_key()?)
            .await?
            .ok_or_else(Self::authentication_required)
    }

    pub(crate) fn auth_tombstoned(&self) -> bool {
        self.auth_tombstoned.load(Ordering::Acquire)
    }

    /// Establish the numeric identity used to bind encrypted snapshots. The
    /// stored display login is never an authorization or account-isolation key.
    pub(crate) async fn sync_identity(
        &self,
    ) -> Result<(SecretValue, crate::cloud_sync_e2ee_protocol::types::Account), BackendError> {
        use crate::cloud_sync_e2ee_protocol::types::{Account, GithubId};
        use futures_util::StreamExt;
        let token = self.read_access_token().await?;
        let response = crate::net::credential_http_for_url(self.config.github_user_url.as_str())
            .get(self.config.github_user_url.clone())
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OpenLess-encrypted-sync")
            .timeout(Duration::from_secs(15))
            .bearer_auth(token.expose_secret())
            .send()
            .await
            .map_err(|_| Self::authentication_required())?;
        if response.status() == reqwest::StatusCode::UNAUTHORIZED {
            let _ = self.clear_authentication_if_token_matches(&token).await;
            return Err(Self::authentication_required());
        }
        if !response.status().is_success() {
            return Err(Self::authentication_required());
        }
        let mut bytes = Vec::new();
        let mut stream = response.bytes_stream();
        while let Some(chunk) = stream.next().await {
            let chunk = chunk.map_err(|_| Self::authentication_required())?;
            if bytes.len().saturating_add(chunk.len()) > 16 * 1024 {
                return Err(Self::authentication_required());
            }
            bytes.extend_from_slice(&chunk);
        }
        #[derive(serde::Deserialize)]
        struct User {
            id: u64,
            login: String,
        }
        let user: User =
            serde_json::from_slice(&bytes).map_err(|_| Self::authentication_required())?;
        if user.login.is_empty()
            || user.login.len() > 128
            || self.read_access_token().await? != token
        {
            return Err(Self::authentication_required());
        }
        let github_id =
            GithubId::parse(&user.id.to_string()).map_err(|_| Self::authentication_required())?;
        Ok((
            token,
            Account {
                github_id,
                login: user.login,
            },
        ))
    }

    async fn remove_stored_authentication(&self) -> Result<(), BackendError> {
        let remove_result = self.credential_store.remove(Self::token_key()?).await;
        let preferences_result = self.preferences.update(|preferences| {
            preferences.marketplace_dev_login.clear();
        });
        remove_result.and(preferences_result)
    }

    async fn clear_authentication(&self) -> Result<(), BackendError> {
        let _auth_guard = self.auth_mutation_lock.lock().await;
        self.auth_tombstoned.store(true, Ordering::Release);
        let _ = self.device_flows.lock().await.cancel(None);
        let result = self.remove_stored_authentication().await;
        let _ = self.device_flows.lock().await.cancel(None);
        result
    }

    async fn clear_authentication_if_token_matches(
        &self,
        token: &SecretValue,
    ) -> Result<(), BackendError> {
        let result = {
            let _auth_guard = self.auth_mutation_lock.lock().await;
            let current = self.credential_store.read(Self::token_key()?).await?;
            if current.as_ref() != Some(token) {
                return Ok(());
            }
            self.auth_tombstoned.store(true, Ordering::Release);
            self.device_flows
                .lock()
                .await
                .clear_completed_for_token(token);
            self.remove_stored_authentication().await
        };
        self.schedule_cloud_sync_oauth_invalidation(token.clone());
        result
    }


    async fn authenticated_response(
        &self,
        method: reqwest::Method,
        path: &str,
        timeout: Duration,
    ) -> Result<reqwest::Response, BackendError> {
        let token = self.read_access_token().await?;
        let url = self.public_url(path)?;
        let response = self
            .send_with_retry(|| {
                crate::net::credential_http_for_url(url.as_str())
                    .request(method.clone(), url.clone())
                    .bearer_auth(token.expose_secret())
                    .timeout(timeout)
            })
            .await?;
        self.validate_authenticated_response(response, &token).await
    }

    async fn validate_authenticated_response(
        &self,
        response: reqwest::Response,
        request_token: &SecretValue,
    ) -> Result<reqwest::Response, BackendError> {
        let status = response.status();
        if status.is_redirection() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                "marketplace_authenticated_redirect_rejected",
            ));
        }
        if status == reqwest::StatusCode::UNAUTHORIZED {
            let _ = self
                .clear_authentication_if_token_matches(request_token)
                .await;
            return Err(Self::authentication_required());
        }
        if !status.is_success() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                format!("authenticated Marketplace request HTTP {status}"),
            ));
        }
        Ok(response)
    }

    async fn upload_impl(
        &self,
        pack_id: String,
        requested_origin: Option<String>,
    ) -> Result<MarketplaceUploadResult, BackendError> {
        if !is_local_pack_id(&pack_id) {
            return Err(BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid local style pack id",
            ));
        }
        if requested_origin
            .as_deref()
            .is_some_and(|origin| !is_remote_pack_id(origin))
        {
            return Err(BackendError::new(
                BackendErrorCode::InvalidArgument,
                "invalid Marketplace origin pack id",
            ));
        }
        let local_pack = self.style_packs.get(&pack_id)?;
        let origin_pack_id = requested_origin.or_else(|| local_pack.origin_pack_id.clone());
        let archive = self.style_packs.export_zip_bytes(&pack_id)?;
        let token = self.read_access_token().await?;
        let url = self.public_url("packs")?;
        let upload_pack_id = pack_id.clone();
        let upload_origin = origin_pack_id.clone();
        let response = self
            .send_with_retry(|| {
                let part = reqwest::multipart::Part::bytes(archive.clone())
                    .file_name(format!("{upload_pack_id}.zip"))
                    .mime_str("application/zip")
                    .expect("static ZIP MIME type is valid");
                let mut form = reqwest::multipart::Form::new().part("file", part);
                if let Some(origin) = &upload_origin {
                    form = form.text("origin_pack_id", origin.clone());
                }
                crate::net::credential_http_for_url(url.as_str())
                    .post(url.clone())
                    .bearer_auth(token.expose_secret())
                    .timeout(Duration::from_secs(30))
                    .multipart(form)
            })
            .await?;
        let response = self
            .validate_authenticated_response(response, &token)
            .await?;
        let result: MarketplaceUploadResult = response.json().await.map_err(|_| {
            BackendError::new(
                BackendErrorCode::Provider,
                "parse Marketplace upload result failed",
            )
        })?;
        if !is_remote_pack_id(&result.id) {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                "Marketplace upload returned an invalid pack id",
            ));
        }
        if origin_pack_id.is_none() {
            let author_login = self.preferences.get().marketplace_dev_login;
            if self
                .style_packs
                .set_origin(&pack_id, Some(result.id.clone()), Some(author_login))
                .is_ok()
            {
                let revision = self.style_pack_revision.fetch_add(1, Ordering::AcqRel) + 1;
                self.events.publish(
                    None,
                    BackendEventKind::StylePacksChanged(StylePackChange { revision }),
                );
            }
        }
        Ok(result)
    }

    async fn current_device_flow_impl(
        &self,
        owner: Option<String>,
        attempt_id: Option<u64>,
    ) -> Option<OAuthCurrentDeviceFlow> {
        let _auth_guard = self.auth_mutation_lock.lock().await;
        self.device_flows
            .lock()
            .await
            .current(Instant::now(), owner.as_deref(), attempt_id)
    }

    async fn start_device_flow_impl(
        &self,
        owner: Option<String>,
        attempt_id: Option<u64>,
    ) -> Result<OAuthDeviceFlow, BackendError> {
        let _auth_guard = self.auth_mutation_lock.lock().await;
        let generation = self
            .device_flows
            .lock()
            .await
            .begin_start(Instant::now())?;
        let result = async {
            let response = self
                .send_with_retry(|| {
                    crate::net::credential_http_for_url(self.config.github_device_code_url.as_str())
                        .post(self.config.github_device_code_url.clone())
                        .header("Accept", "application/json")
                        .timeout(Duration::from_secs(15))
                        .form(&[
                            ("client_id", self.config.github_client_id.as_str()),
                            ("scope", "read:user"),
                        ])
                })
                .await?;
            let status = response.status();
            if status.is_redirection() {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow rejected redirect",
                ));
            }
            if !status.is_success() {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    format!("GitHub device flow HTTP {status}"),
                ));
            }
            let body: serde_json::Value = response.json().await.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow returned a malformed response",
                )
            })?;
            let required = |name: &str| {
                body[name]
                    .as_str()
                    .map(str::trim)
                    .filter(|value| !value.is_empty())
                    .map(str::to_string)
                    .ok_or_else(|| {
                        BackendError::new(
                            BackendErrorCode::Provider,
                            format!("GitHub device flow response is missing {name}"),
                        )
                    })
            };
            let device_code = SecretDeviceCode(required("device_code")?);
            let user_code = required("user_code")?;
            let verification_uri = required("verification_uri")?;
            if verification_uri != "https://github.com/login/device" {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow returned an untrusted verification URI",
                ));
            }
            let verification_url = reqwest::Url::parse(&verification_uri).map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow returned an invalid verification URI",
                )
            })?;
            if verification_url.scheme() != "https" {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow requires an HTTPS verification URI",
                ));
            }
            let interval_secs = body["interval"].as_u64().unwrap_or(5);
            let expires_in_secs = body["expires_in"]
                .as_u64()
                .filter(|value| (1..=3600).contains(value))
                .ok_or_else(|| {
                    BackendError::new(
                        BackendErrorCode::Provider,
                        "GitHub device flow returned an invalid expiry",
                    )
                })?;
            if interval_secs == 0 {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow returned an invalid poll interval",
                ));
            }
            if interval_secs > expires_in_secs {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub device flow returned an interval longer than its expiry",
                ));
            }
            let flow_id = uuid::Uuid::new_v4().to_string();
            self.device_flows.lock().await.activate(
                generation,
                flow_id.clone(),
                owner,
                attempt_id,
                user_code.clone(),
                verification_uri.clone(),
                device_code,
                Instant::now() + Duration::from_secs(expires_in_secs),
                Duration::from_secs(interval_secs),
            )?;
            Ok(OAuthDeviceFlow {
                flow_id,
                user_code,
                verification_uri,
                expires_in_secs,
                interval_secs,
            })
        }
        .await;
        if result.is_err() {
            self.device_flows
                .lock()
                .await
                .invalidate_generation(generation);
        }
        result
    }

    async fn cancel_poll_lease(&self, lease: &DevicePollLease) -> Option<OAuthPollResult> {
        let mut flows = self.device_flows.lock().await;
        if let Some(flow) = flows.completed_flow(&lease.flow_id, Instant::now()) {
            drop(flows);
            return Some(self.finalize_completed_device_flow_result(flow).await);
        }
        flows.cancel_lease_if_last(lease);
        if flows.flow_is_active(lease, Instant::now()) {
            return Some(OAuthPollResult::Pending);
        }
        None
    }

    async fn release_poll_lease_preserving_flow(
        &self,
        lease: &DevicePollLease,
    ) -> Option<OAuthPollResult> {
        let mut flows = self.device_flows.lock().await;
        flows.release_lease(lease);
        if let Some(flow) = flows.completed_flow(&lease.flow_id, Instant::now()) {
            drop(flows);
            return Some(self.finalize_completed_device_flow_result(flow).await);
        }
        None
    }

    async fn completed_poll_result(&self, flow_id: &str) -> Option<OAuthPollResult> {
        let completed = self
            .device_flows
            .lock()
            .await
            .completed_flow(flow_id, Instant::now());
        match completed {
            Some(flow) => Some(self.finalize_completed_device_flow_result(flow).await),
            None => None,
        }
    }

    async fn release_poll_lease(&self, lease: &DevicePollLease) {
        self.device_flows.lock().await.release_lease(lease);
    }

    async fn fetch_github_login(&self, access_token: &SecretValue) -> Result<String, BackendError> {
        let response = self
            .send_with_retry(|| {
                crate::net::credential_http_for_url(self.config.github_user_url.as_str())
                    .get(self.config.github_user_url.clone())
                    .header("Accept", "application/vnd.github+json")
                    .timeout(Duration::from_secs(15))
                    .bearer_auth(access_token.expose_secret())
            })
            .await?;
        if response.status().is_redirection() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                "GitHub user verification rejected redirect",
            ));
        }
        if response.status() == reqwest::StatusCode::UNAUTHORIZED {
            let _ = self.clear_authentication_if_token_matches(access_token).await;
            return Err(Self::authentication_required());
        }
        if !response.status().is_success() {
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                format!("GitHub user verification HTTP {}", response.status()),
            ));
        }
        let body: serde_json::Value = response.json().await.map_err(|_| {
            BackendError::new(
                BackendErrorCode::Provider,
                "GitHub user verification returned a malformed response",
            )
        })?;
        body["login"]
            .as_str()
            .map(str::trim)
            .filter(|value| !value.is_empty())
            .map(str::to_string)
            .ok_or_else(|| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub user verification returned no login",
                )
            })
    }

    async fn finalize_completed_device_flow(
        &self,
        flow: CompletedDeviceFlow,
    ) -> Result<OAuthPollResult, BackendError> {
        let login = match flow.login.clone() {
            Some(login) => login,
            None => self.fetch_github_login(&flow.access_token).await?,
        };
        let _auth_guard = self.auth_mutation_lock.lock().await;
        {
            let mut flows = self.device_flows.lock().await;
            let Some(completed) = flows.completed.as_mut() else {
                return Ok(OAuthPollResult::Error {
                    message: OAUTH_FLOW_CANCELLED.into(),
                });
            };
            if completed.flow_id != flow.flow_id {
                return Ok(OAuthPollResult::Error {
                    message: OAUTH_FLOW_CANCELLED.into(),
                });
            }
            if completed.persisted {
                return Ok(OAuthPollResult::Authorized {
                    login: completed.login.clone().unwrap_or(login),
                });
            }
            completed.login = Some(login.clone());
        }
        if self
            .credential_store
            .write(Self::token_key()?, flow.access_token.clone())
            .await
            .is_err()
        {
            return Ok(OAuthPollResult::Error {
                message: "save Marketplace credential failed".into(),
            });
        }
        if self
            .preferences
            .update(|preferences| {
                preferences.marketplace_dev_login = login.clone();
            })
            .is_err()
        {
            return Ok(OAuthPollResult::Error {
                message: "save Marketplace credential failed".into(),
            });
        }
        self.auth_tombstoned.store(false, Ordering::Release);
        let mut flows = self.device_flows.lock().await;
        let Some(completed) = flows.completed.as_mut() else {
            return Ok(OAuthPollResult::Error {
                message: OAUTH_FLOW_CANCELLED.into(),
            });
        };
        if completed.flow_id != flow.flow_id {
            return Ok(OAuthPollResult::Error {
                message: OAUTH_FLOW_CANCELLED.into(),
            });
        }
        completed.persisted = true;
        completed.login = Some(login.clone());
        flows.active = None;
        Ok(OAuthPollResult::Authorized { login })
    }

    async fn finalize_completed_device_flow_result(
        &self,
        flow: CompletedDeviceFlow,
    ) -> OAuthPollResult {
        let flow_id = flow.flow_id.clone();
        let access_token = flow.access_token.clone();
        match self.finalize_completed_device_flow(flow).await {
            Ok(result) => result,
            Err(error) if error.code == BackendErrorCode::PermissionDenied => {
                // A token rejected by GitHub must not remain replayable, but a
                // transient persistence failure must remain retryable.
                self.device_flows
                    .lock()
                    .await
                    .discard_completed_flow(&flow_id, &access_token);
                OAuthPollResult::Error {
                    message: OAUTH_FLOW_EXPIRED.into(),
                }
            }
            Err(_) => OAuthPollResult::Error {
                message: "save Marketplace credential failed".into(),
            },
        }
    }

    async fn poll_device_flow_impl(
        &self,
        flow_id: String,
    ) -> Result<OAuthPollResult, BackendError> {
        let lease = match self
            .device_flows
            .lock()
            .await
            .poll_permit(&flow_id, Instant::now())
        {
            PollPermit::Ready(lease) => lease,
            PollPermit::Completed(flow) => {
                return Ok(self.finalize_completed_device_flow_result(flow).await)
            }
            PollPermit::TooSoon => return Ok(OAuthPollResult::Pending),
            PollPermit::Invalid(message) => {
                return Ok(OAuthPollResult::Error {
                    message: message.into(),
                })
            }
        };
        let token_response = match self
            .send_with_retry(|| {
                crate::net::credential_http_for_url(self.config.github_access_token_url.as_str())
                    .post(self.config.github_access_token_url.clone())
                    .header("Accept", "application/json")
                    .timeout(Duration::from_secs(15))
                    .form(&[
                        ("client_id", self.config.github_client_id.as_str()),
                        ("device_code", lease.device_code.0.as_str()),
                        ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
                    ])
            })
            .await
        {
            Ok(response) => response,
            Err(error) => {
                if let Some(result) = self.release_poll_lease_preserving_flow(&lease).await {
                    return Ok(result);
                }
                return Err(error);
            }
        };
        let token_status = token_response.status();
        if token_status.is_redirection() {
            if let Some(result) = self.release_poll_lease_preserving_flow(&lease).await {
                return Ok(result);
            }
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                "GitHub token exchange rejected redirect",
            ));
        }
        if !token_status.is_success() {
            if let Some(result) = self.release_poll_lease_preserving_flow(&lease).await {
                return Ok(result);
            }
            return Err(BackendError::new(
                BackendErrorCode::Provider,
                format!("GitHub token exchange HTTP {token_status}"),
            ));
        }
        let body: serde_json::Value = match token_response.json().await {
            Ok(body) => body,
            Err(_) => {
                if let Some(result) = self.release_poll_lease_preserving_flow(&lease).await {
                    return Ok(result);
                }
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub token exchange returned a malformed response",
                ));
            }
        };
        let flow_active = self
            .device_flows
            .lock()
            .await
            .flow_is_active(&lease, Instant::now());
        if !flow_active {
            self.release_poll_lease(&lease).await;
            if let Some(result) = self.completed_poll_result(&flow_id).await {
                return Ok(result);
            }
            return Ok(OAuthPollResult::Error {
                message: OAUTH_FLOW_CANCELLED.into(),
            });
        }

        if let Some(token) = body["access_token"]
            .as_str()
            .map(str::trim)
            .filter(|value| !value.is_empty())
        {
            let access_token = SecretValue::new(token);
            let mut flows = self.device_flows.lock().await;
            let Some(completed) = flows.promote_token(&lease, access_token) else {
                drop(flows);
                if let Some(result) = self.completed_poll_result(&flow_id).await {
                    return Ok(result);
                }
                return Ok(OAuthPollResult::Error {
                    message: OAUTH_FLOW_CANCELLED.into(),
                });
            };
            drop(flows);
            return Ok(self.finalize_completed_device_flow_result(completed).await);
        }

        match body["error"].as_str().unwrap_or("") {
            "authorization_pending" => {
                self.release_poll_lease(&lease).await;
                Ok(OAuthPollResult::Pending)
            }
            "slow_down" => {
                self.release_poll_lease(&lease).await;
                if self
                    .device_flows
                    .lock()
                    .await
                    .apply_slow_down_for_flow(&lease, Instant::now())
                {
                    Ok(OAuthPollResult::SlowDown)
                } else if let Some(result) = self.completed_poll_result(&lease.flow_id).await {
                    Ok(result)
                } else {
                    Ok(OAuthPollResult::Error {
                        message: OAUTH_FLOW_CANCELLED.into(),
                    })
                }
            }
            "expired_token" => {
                if let Some(result) = self.cancel_poll_lease(&lease).await {
                    return Ok(result);
                }
                Ok(OAuthPollResult::Error {
                    message: OAUTH_FLOW_EXPIRED.into(),
                })
            }
            "access_denied" => {
                if let Some(result) = self.cancel_poll_lease(&lease).await {
                    return Ok(result);
                }
                Ok(OAuthPollResult::Error {
                    message: "GitHub authorization was denied".into(),
                })
            }
            _ => {
                if let Some(result) = self.release_poll_lease_preserving_flow(&lease).await {
                    return Ok(result);
                }
                Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "GitHub token exchange returned a malformed response",
                ))
            }
        }
    }
}

fn is_remote_pack_id(value: &str) -> bool {
    if value.len() != 36 {
        return false;
    }
    value.bytes().enumerate().all(|(index, byte)| {
        if matches!(index, 8 | 13 | 18 | 23) {
            byte == b'-'
        } else {
            byte.is_ascii_hexdigit()
        }
    })
}

fn is_local_pack_id(value: &str) -> bool {
    !value.is_empty()
        && value.len() <= 128
        && value
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'.' | b'-' | b'_'))
}

impl MarketplaceApi for MarketplaceService {
    fn list(
        &self,
        query: MarketplaceQuery,
    ) -> BoxFuture<'static, Result<Vec<MarketplaceListItem>, BackendError>> {
        let mut url = match self.public_url("packs") {
            Ok(url) => url,
            Err(error) => return Box::pin(async move { Err(error) }),
        };
        {
            let mut pairs = url.query_pairs_mut();
            if let Some(query) = query
                .query
                .as_deref()
                .map(str::trim)
                .filter(|v| !v.is_empty())
            {
                pairs.append_pair("q", query);
            }
            if let Some(sort) = query
                .sort
                .as_deref()
                .map(str::trim)
                .filter(|v| !v.is_empty())
            {
                pairs.append_pair("sort", sort);
            }
            if let Some(limit) = query.limit {
                pairs.append_pair("limit", &limit.to_string());
            }
        }
        Box::pin(async move {
            let response = crate::net::credential_http_for_url(url.as_str())
                .get(url)
                .timeout(Duration::from_secs(10))
                .send()
                .await
                .map_err(|_| {
                    BackendError::new(
                        BackendErrorCode::Provider,
                        "Marketplace list request failed",
                    )
                })?;
            if response.status().is_redirection() {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    "marketplace_public_redirect_rejected",
                ));
            }
            if !response.status().is_success() {
                return Err(BackendError::new(
                    BackendErrorCode::Provider,
                    format!("Marketplace list HTTP {}", response.status()),
                ));
            }
            response.json().await.map_err(|_| {
                BackendError::new(BackendErrorCode::Provider, "parse Marketplace list failed")
            })
        })
    }

    fn detail(
        &self,
        pack_id: String,
    ) -> BoxFuture<'static, Result<MarketplaceDetail, BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            if !is_remote_pack_id(&pack_id) {
                return Err(BackendError::new(
                    BackendErrorCode::InvalidArgument,
                    "invalid Marketplace pack id",
                ));
            }
            let url = this.public_url(&format!("packs/{pack_id}"))?;
            let response = this.public_get(url, Duration::from_secs(15)).await?;
            response.json().await.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "parse Marketplace detail failed",
                )
            })
        })
    }

    fn install(&self, pack_id: String) -> BoxFuture<'static, Result<StylePack, BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.install_impl(pack_id).await })
    }

    fn download_archive(
        &self,
        pack_id: String,
    ) -> BoxFuture<'static, Result<Vec<u8>, BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.download_archive_impl(&pack_id).await })
    }

    fn upload(
        &self,
        pack_id: String,
        origin_pack_id: Option<String>,
    ) -> BoxFuture<'static, Result<MarketplaceUploadResult, BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.upload_impl(pack_id, origin_pack_id).await })
    }

    fn toggle_like(
        &self,
        pack_id: String,
    ) -> BoxFuture<'static, Result<MarketplaceLikeResult, BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            if !is_remote_pack_id(&pack_id) {
                return Err(BackendError::new(
                    BackendErrorCode::InvalidArgument,
                    "invalid Marketplace pack id",
                ));
            }
            let response = this
                .authenticated_response(
                    reqwest::Method::POST,
                    &format!("packs/{pack_id}/like"),
                    Duration::from_secs(10),
                )
                .await?;
            response.json().await.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "parse Marketplace like result failed",
                )
            })
        })
    }

    fn delete(&self, pack_id: String) -> BoxFuture<'static, Result<(), BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            if !is_remote_pack_id(&pack_id) {
                return Err(BackendError::new(
                    BackendErrorCode::InvalidArgument,
                    "invalid Marketplace pack id",
                ));
            }
            this.authenticated_response(
                reqwest::Method::DELETE,
                &format!("packs/{pack_id}"),
                Duration::from_secs(15),
            )
            .await?;
            Ok(())
        })
    }

    fn my_likes(&self) -> BoxFuture<'static, Result<Vec<String>, BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            let response = this
                .authenticated_response(reqwest::Method::GET, "me/likes", Duration::from_secs(10))
                .await?;
            response.json().await.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "parse Marketplace liked packs failed",
                )
            })
        })
    }

    fn my_packs(&self) -> BoxFuture<'static, Result<Vec<MarketplaceMyPackItem>, BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            let response = this
                .authenticated_response(reqwest::Method::GET, "me/packs", Duration::from_secs(10))
                .await?;
            response.json().await.map_err(|_| {
                BackendError::new(
                    BackendErrorCode::Provider,
                    "parse Marketplace published packs failed",
                )
            })
        })
    }

    fn auth_status(&self) -> BoxFuture<'static, Result<MarketplaceAuthStatus, BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            if this.auth_tombstoned.load(Ordering::Acquire) {
                return Ok(MarketplaceAuthStatus { signed_in: false });
            }
            let signed_in = this
                .credential_store
                .read(Self::token_key()?)
                .await?
                .is_some();
            Ok(MarketplaceAuthStatus { signed_in })
        })
    }

    fn current_device_flow(
        &self,
        owner: Option<String>,
        attempt_id: Option<u64>,
    ) -> BoxFuture<'static, Result<Option<OAuthCurrentDeviceFlow>, BackendError>> {
        let this = self.clone();
        Box::pin(async move { Ok(this.current_device_flow_impl(owner, attempt_id).await) })
    }

    fn start_device_flow(
        &self,
        owner: Option<String>,
        attempt_id: Option<u64>,
    ) -> BoxFuture<'static, Result<OAuthDeviceFlow, BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.start_device_flow_impl(owner, attempt_id).await })
    }

    fn poll_device_flow(
        &self,
        flow_id: String,
    ) -> BoxFuture<'static, Result<OAuthPollResult, BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.poll_device_flow_impl(flow_id).await })
    }

    fn cancel_device_flow(
        &self,
        flow_id: Option<String>,
    ) -> BoxFuture<'static, Result<(), BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            let _auth_guard = this.auth_mutation_lock.lock().await;
            this.device_flows.lock().await.cancel(flow_id.as_deref())?;
            Ok(())
        })
    }

    fn cancel_device_flow_exact(
        &self,
        owner: String,
        attempt_id: u64,
        flow_id: String,
    ) -> BoxFuture<'static, Result<(), BackendError>> {
        let this = self.clone();
        Box::pin(async move {
            let _auth_guard = this.auth_mutation_lock.lock().await;
            this.device_flows
                .lock()
                .await
                .cancel_exact(&flow_id, &owner, attempt_id)
        })
    }

    fn logout(&self) -> BoxFuture<'static, Result<(), BackendError>> {
        let this = self.clone();
        Box::pin(async move { this.clear_authentication().await })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn completed_device_flow_can_be_polled_again_after_the_first_result_is_lost() {
        let now = Instant::now();
        let mut registry = DeviceFlowRegistry::default();
        let generation = registry.begin_start(now).unwrap();
        registry
            .activate(
                generation,
                "flow-id".into(),
                Some("marketplace".into()),
                Some(1),
                "ABCD-EFGH".into(),
                "https://github.com/login/device".into(),
                SecretDeviceCode("redacted-device-code".into()),
                now + Duration::from_secs(60),
                Duration::from_secs(1),
            )
            .unwrap();
        let lease = match registry.poll_permit("flow-id", now) {
            PollPermit::Ready(lease) => lease,
            _ => panic!("expected an active device-flow lease"),
        };

        assert!(registry
            .promote_token(&lease, SecretValue::new("oauth-token"))
            .is_some());
        registry.completed.as_mut().unwrap().login = Some("github-login".into());
        let current = registry
            .current(now, None, None)
            .expect("completed flow remains recoverable");
        assert!(registry.current(now, Some("cloud-sync"), None).is_none());
        assert!(registry.current(now, Some("marketplace"), Some(1)).is_some());
        assert_eq!(current.flow_id, "flow-id");
        assert_eq!(current.user_code, "ABCD-EFGH");
        assert_eq!(current.verification_uri, "https://github.com/login/device");
        assert!(current.completed);
        assert!(!current.authorized);
        registry.completed.as_mut().unwrap().persisted = true;
        assert!(registry.current(now, None, None).unwrap().authorized);

        assert!(matches!(
            registry.poll_permit("flow-id", now),
            PollPermit::Completed(flow) if flow.login.as_deref() == Some("github-login")
        ));
    }

    #[test]
    fn superseded_poll_can_promote_a_valid_token_for_the_same_flow() {
        let now = Instant::now();
        let mut registry = DeviceFlowRegistry::default();
        let generation = registry.begin_start(now).unwrap();
        registry
            .activate(
                generation,
                "flow-id".into(),
                None,
                None,
                "ABCD-EFGH".into(),
                "https://github.com/login/device".into(),
                SecretDeviceCode("redacted-device-code".into()),
                now + Duration::from_secs(60),
                Duration::from_secs(1),
            )
            .unwrap();
        let first = match registry.poll_permit("flow-id", now) {
            PollPermit::Ready(lease) => lease,
            _ => panic!("expected the first device-flow lease"),
        };
        let second = match registry.poll_permit("flow-id", now + Duration::from_secs(2)) {
            PollPermit::Ready(lease) => lease,
            _ => panic!("expected the superseding device-flow lease"),
        };
        assert_ne!(first.poll_id, second.poll_id);
        assert!(registry
            .promote_token(&first, SecretValue::new("oauth-token"))
            .is_some());
        assert!(matches!(
            registry.poll_permit("flow-id", now + Duration::from_secs(3)),
            PollPermit::Completed(flow) if flow.access_token.expose_secret() == "oauth-token"
        ));
    }

    #[test]
    fn near_expiry_flow_allows_a_recovery_poll_before_the_interval() {
        let now = Instant::now();
        let mut registry = DeviceFlowRegistry::default();
        let generation = registry.begin_start(now).unwrap();
        registry
            .activate(
                generation,
                "flow-id".into(),
                None,
                None,
                "ABCD-EFGH".into(),
                "https://github.com/login/device".into(),
                SecretDeviceCode("redacted-device-code".into()),
                now + Duration::from_secs(2),
                Duration::from_secs(60),
            )
            .unwrap();
        assert!(matches!(
            registry.poll_permit("flow-id", now),
            PollPermit::Ready(_)
        ));
        assert!(matches!(
            registry.poll_permit("flow-id", now + Duration::from_secs(1)),
            PollPermit::Ready(_)
        ));
        assert!(matches!(
            registry.poll_permit("flow-id", now + Duration::from_secs(1)),
            PollPermit::TooSoon
        ));
    }
}
