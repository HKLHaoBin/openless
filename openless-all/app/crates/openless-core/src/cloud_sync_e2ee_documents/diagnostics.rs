//! Value-free, schema-bounded restore diagnostics. Never log arbitrary document IDs/keys.
use serde_json::Value;
use crate::cloud_sync_e2ee_protocol::types::DocumentKind;

pub(crate) fn mismatch_path(raw: &Value, canonical: &Value, additions: bool) -> Option<String> {
    fn key(key: &str) -> &str {
        const KEYS: &[&str] = &["pack", "id", "namespace", "providerType", "name", "enabled", "order", "active", "configuration", "channelId", "accounts", "device", "preferences", "channels", "providerCredentials", "windowPositions", "examples", "title", "input", "output", "references", "sortIndex", "kind", "author", "note", "notes", "hits", "hitCount", "createdAt", "updatedAt", "origin", "phrases", "source", "date", "count", "chars", "durationMs", "sourceDeviceId", "icon", "mime", "base64", "translationActive", "hasAudioRecording", "voiceEditPrompt", "description", "version", "baseMode", "selectionPrompt", "prompt", "tags", "recommendedModel", "compatibleAppVersion", "originPackId", "originAuthorLogin", "rawTranscript", "finalText", "asrTranscript"];
        if KEYS.contains(&key) { key } else { "<field>" }
    }
    match (raw, canonical) {
        (Value::Object(a), Value::Object(b)) => {
            for (k, v) in a {
                let Some(next) = b.get(k) else { return Some(format!("{}.missing", key(k))); };
                if let Some(path) = mismatch_path(v, next, additions) { return Some(format!("{}.{path}", key(k))); }
            }
            if !additions { for k in b.keys() { if !a.contains_key(k) { return Some(format!("{}.added", key(k))); } } }
            None
        }
        (Value::Array(a), Value::Array(b)) => {
            if a.len()!=b.len() { return Some("length".into()); }
            for (a,b) in a.iter().zip(b) { if let Some(p)=mismatch_path(a,b,additions) {return Some(format!("item.{p}"));} }
            None
        }
        _ if raw==canonical => None,
        _ => Some("value".into()),
    }
}
pub(crate) fn failed(stage: &str, domain: DocumentKind, raw: &Value, canonical: &Value, additions: bool) {
    let path = mismatch_path(raw, canonical, additions).unwrap_or_else(|| "record".into());
    log::warn!(target: "openless_sync_restore", "stage={stage} domain={domain:?} field=record path={path}");
    #[cfg(test)]
    eprintln!("stage={stage} domain={domain:?} field=record path={path}");
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn paths_identify_order_and_never_include_arbitrary_keys_or_values() {
        assert_eq!(mismatch_path(&json!({"order":81}), &json!({"order":0}), false).as_deref(),Some("order.value"));
        assert_eq!(mismatch_path(&json!({"canary-private-id":"secret"}), &json!({}), false).as_deref(),Some("<field>.missing"));
        assert_eq!(mismatch_path(&json!({"accounts":{"api-key-secret":"payload"}}), &json!({"accounts":{}}), false).as_deref(),Some("accounts.<field>.missing"));
        assert!(mismatch_path(&json!({}), &json!({"configuration":{}}), true).is_none());
        assert!(mismatch_path(&json!({}), &json!({"configuration":{}}), false).is_some());
    }
}
