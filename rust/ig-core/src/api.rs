use std::path::PathBuf;
use std::sync::{Arc, Mutex, RwLock};

use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::cookies::CookieJar;
use crate::error::{Error, Result};
use crate::http::{ClientConfig, HttpClient};
use crate::image::ImageCache;
use crate::models::*;
use crate::parse;
use crate::settings::Settings;
use crate::util::{
    base64_encode, now_secs, random_hex, random_token, read_bounded, sanitize_media_id,
    sanitize_reel_id, sanitize_user_id, sanitize_username, write_atomic,
};

const SESSION_FILE: &str = "session.json";
const BLOKS_VERSION: &str = "799db3e387d7a21a19c72918b8698b6cd28a1516ade363792c100ed45a0f9f0b";
const SESSION_FILE_CEILING: u64 = 512 * 1024;
const MAX_PAGE: u32 = 30;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
struct DeviceProfile {
    uuid: String,
    device_id: String,
    phone_id: String,
    guid: String,
    adid: String,
    /// Stable identifier for the X-Pigeon-Session-Id header. Instagram uses it
    /// to group a client's requests; changing it mid-session looks like a new
    /// device and gets auth calls refused.
    pigeon_session: String,
}

impl DeviceProfile {
    fn generate() -> Self {
        Self {
            uuid: Uuid::new_v4().to_string(),
            device_id: format!("android-{}", random_hex(8)),
            phone_id: Uuid::new_v4().to_string(),
            guid: Uuid::new_v4().to_string(),
            adid: Uuid::new_v4().to_string(),
            pigeon_session: Uuid::new_v4().to_string(),
        }
    }

    fn is_empty(&self) -> bool {
        self.uuid.trim().is_empty()
            && self.device_id.trim().is_empty()
            && self.phone_id.trim().is_empty()
            && self.guid.trim().is_empty()
            && self.adid.trim().is_empty()
            && self.pigeon_session.trim().is_empty()
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
struct PersistedState {
    cookies: CookieJar,
    user: Option<UserSummary>,
    device: DeviceProfile,
}

#[derive(Debug, Clone)]
struct PendingTwoFactor {
    username: String,
    identifier: String,
    /// `true` when the challenge was issued by the web login endpoint and must
    /// be answered on the same surface.
    web: bool,
}

struct State {
    user: Option<UserSummary>,
}

pub struct Engine {
    http: HttpClient,
    data_dir: PathBuf,
    images: ImageCache,
    device: DeviceProfile,
    state: Mutex<State>,
    settings: RwLock<Settings>,
    pending_2fa: Mutex<Option<PendingTwoFactor>>,
}

impl Engine {
    pub fn new(data_dir: impl Into<PathBuf>, cache_dir: impl Into<PathBuf>) -> Result<Self> {
        let data_dir = data_dir.into();
        let cache_dir = cache_dir.into();
        std::fs::create_dir_all(&data_dir)?;
        std::fs::create_dir_all(&cache_dir)?;

        let persisted: PersistedState =
            read_bounded(&data_dir.join(SESSION_FILE), SESSION_FILE_CEILING)
                .and_then(|bytes| serde_json::from_slice(&bytes).ok())
                .unwrap_or_default();
        let PersistedState {
            cookies: stored_cookies,
            user: stored_user,
            device: stored_device,
        } = persisted;

        let mut device = if stored_device.is_empty() {
            DeviceProfile::generate()
        } else {
            stored_device
        };
        // Sessions persisted before this field existed get an identity now;
        // a hot-swapped pigeon id on every request is worse than a fresh one
        // once.
        if device.pigeon_session.trim().is_empty() {
            device.pigeon_session = Uuid::new_v4().to_string();
        }
        let settings = Settings::load(&data_dir);
        let cookies = Arc::new(Mutex::new(stored_cookies));
        {
            let mut jar = lock(&cookies);
            jar.purge_expired();
            if jar.get("csrftoken").is_none() {
                jar.set("csrftoken", &random_hex(16), "i.instagram.com", "/");
            }
            if jar.get("mid").is_none() {
                jar.set("mid", &random_token(24), "i.instagram.com", "/");
            }
        }
        let user = if lock(&cookies).has("sessionid") {
            stored_user
        } else {
            None
        };

        let engine = Self {
            http: HttpClient::new(Arc::new(ClientConfig::default()), cookies),
            data_dir,
            images: ImageCache::new(cache_dir.join("images"))?,
            device,
            state: Mutex::new(State { user }),
            settings: RwLock::new(settings),
            pending_2fa: Mutex::new(None),
        };
        let _ = engine.persist();
        Ok(engine)
    }

    pub fn session(&self) -> SessionInfo {
        let user = if self.cookie_jar().has("sessionid") {
            self.state().user.clone()
        } else {
            None
        };
        SessionInfo { user }
    }

    pub fn settings(&self) -> Settings {
        self.settings_snapshot()
    }

    pub fn update_settings(&self, next: Settings) -> Result<Settings> {
        // Persist first: a failed write leaves the old policy in force, which
        // is the safe direction for every switch in this struct.
        Settings::save(&next, &self.data_dir)?;
        *self
            .settings
            .write()
            .unwrap_or_else(|poison| poison.into_inner()) = next.clone();
        Ok(next)
    }

    pub fn login(&self, username: &str, password: &str) -> Result<LoginResponse> {
        let username = username.trim();
        let valid_username = !username.is_empty()
            && username.chars().count() <= 128
            && !username.chars().any(char::is_control);
        if !valid_username {
            return Err(Error::Invalid("enter your username or email".into()));
        }
        if password.is_empty() || password.chars().count() > 512 {
            return Err(Error::Invalid("enter your password".into()));
        }

        // Instagram gated the legacy mobile login behind its CAA/bloks flow in
        // late 2026: old profiles get `needs_upgrade` before the password is
        // even checked. The web AJAX endpoint still accepts the documented
        // browser `enc_password` form, so it is the fallback that actually
        // completes a password login.
        match self.login_mobile(username, password) {
            Ok(response) => Ok(response),
            Err(mobile_error) => match self.login_browser(username, password) {
                Ok(response) => Ok(response),
                // The fallback could not even start; the mobile error is the
                // useful one then (wrong password, challenge, version gate).
                Err(Error::Network(_)) | Err(Error::Http { status: 429, .. }) => Err(mobile_error),
                Err(browser_error) => Err(browser_error),
            },
        }
    }

    fn login_mobile(&self, username: &str, password: &str) -> Result<LoginResponse> {
        let timestamp = now_secs();
        let encrypted = self.http.encrypt_password(password, timestamp);
        let form = vec![
            ("username".to_string(), username.to_string()),
            ("enc_password".to_string(), encrypted),
            ("_csrftoken".to_string(), self.csrf()),
            ("_uuid".to_string(), self.device.uuid.clone()),
            ("guid".to_string(), self.device.guid.clone()),
            ("phone_id".to_string(), self.device.phone_id.clone()),
            ("device_id".to_string(), self.device.device_id.clone()),
            ("adid".to_string(), self.device.adid.clone()),
            ("login_attempt_count".to_string(), "0".to_string()),
            (
                "country_codes".to_string(),
                r#"[{"country_code":"1","source":["default"]}]"#.to_string(),
            ),
            ("waterfall_id".to_string(), Uuid::new_v4().to_string()),
        ];
        let headers = self.device_headers();
        let value = self
            .http
            .request("POST", "/accounts/login/", &[], &form, &headers)?;
        let response = parse::login_from_value(value)?;

        if response.two_factor_required {
            let identifier = response
                .identifier
                .clone()
                .ok_or_else(|| Error::Parse("two-factor identifier missing".into()))?;
            *self.pending() = Some(PendingTwoFactor {
                username: response
                    .username
                    .clone()
                    .unwrap_or_else(|| username.to_string()),
                identifier,
                web: false,
            });
            let _ = self.persist();
            return Ok(response);
        }

        let user = response
            .user
            .clone()
            .ok_or_else(|| Error::Parse("login user missing".into()))?;
        self.complete_login(user);
        Ok(response)
    }

    /// Password login on `www.instagram.com/api/v1/web/accounts/login/ajax/`.
    /// On success Instagram sets `sessionid` on `.instagram.com`; the mobile
    /// API then validates the imported session like any cookie login.
    fn login_browser(&self, username: &str, password: &str) -> Result<LoginResponse> {
        let login_page = "https://www.instagram.com/accounts/login/";
        self.http.web_page(login_page)?;

        let csrf = match self
            .cookie_jar()
            .get_for_host("csrftoken", "www.instagram.com")
            .map(str::to_string)
        {
            Some(token) => token,
            None => {
                // Instagram validates CSRF as a double submit: the header must
                // match the cookie, not any server-side state. If the login
                // page set no cookie (redirect chains can drop Set-Cookie),
                // mint one and send the same value back.
                let token = random_hex(16);
                self.cookie_jar()
                    .set("csrftoken", &token, "instagram.com", "/");
                token
            }
        };

        let timestamp = now_secs();
        let encrypted = self.http.encrypt_password(password, timestamp);
        let form = vec![
            ("username".to_string(), username.to_string()),
            ("enc_password".to_string(), encrypted),
            ("queryParams".to_string(), "{}".to_string()),
            ("optIntoOneTap".to_string(), "false".to_string()),
            ("stopDeletionNonce".to_string(), String::new()),
            ("trustedDeviceRecords".to_string(), "{}".to_string()),
            ("_csrftoken".to_string(), csrf),
        ];
        let value = self.http.web_request(
            "POST",
            "https://www.instagram.com/api/v1/web/accounts/login/ajax/",
            &form,
            login_page,
        )?;
        self.finish_web_login(value, username)
    }

    fn finish_web_login(&self, value: serde_json::Value, username: &str) -> Result<LoginResponse> {
        if let Some(url) = value
            .get("checkpoint_url")
            .and_then(serde_json::Value::as_str)
        {
            return Err(Error::Challenge {
                message: value
                    .get("message")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or("Instagram requires a security check")
                    .to_string(),
                url: Some(url.to_string()),
            });
        }

        if value
            .get("two_factor_required")
            .and_then(serde_json::Value::as_bool)
            .unwrap_or(false)
        {
            let info = value.get("two_factor_info");
            let identifier = info
                .and_then(|node| node.get("two_factor_identifier"))
                .and_then(serde_json::Value::as_str)
                .or_else(|| {
                    value
                        .get("two_factor_identifier")
                        .and_then(serde_json::Value::as_str)
                })
                .ok_or_else(|| Error::Parse("two-factor identifier missing".into()))?
                .to_string();
            let challenge_user = info
                .and_then(|node| node.get("username"))
                .and_then(serde_json::Value::as_str)
                .unwrap_or(username)
                .to_string();
            *self.pending() = Some(PendingTwoFactor {
                username: challenge_user.clone(),
                identifier: identifier.clone(),
                web: true,
            });
            return Ok(LoginResponse {
                two_factor_required: true,
                user: None,
                identifier: Some(identifier),
                username: Some(challenge_user),
                message: value
                    .get("message")
                    .and_then(serde_json::Value::as_str)
                    .map(str::to_string),
            });
        }

        let authenticated = value
            .get("authenticated")
            .and_then(serde_json::Value::as_bool)
            .unwrap_or(false);
        if !authenticated {
            let message = value
                .get("message")
                .and_then(serde_json::Value::as_str)
                .filter(|text| !text.trim().is_empty())
                .unwrap_or("Instagram rejected the login")
                .to_string();
            return Err(Error::Api {
                message,
                status: None,
            });
        }

        let user = self.fetch_current_user()?;
        self.complete_login(user.clone());
        Ok(LoginResponse {
            two_factor_required: false,
            user: Some(user),
            identifier: None,
            username: Some(username.to_string()),
            message: None,
        })
    }

    pub fn verify_two_factor(&self, code: &str) -> Result<LoginResponse> {
        let pending = self.pending().clone().ok_or(Error::NoPendingTwoFactor)?;
        let code = code.trim();
        let valid = (4..=12).contains(&code.chars().count())
            && code.chars().all(|c| c.is_ascii_alphanumeric());
        if !valid {
            return Err(Error::Invalid("enter the verification code".into()));
        }

        if pending.web {
            return self.verify_browser_two_factor(&pending, code);
        }

        let form = vec![
            ("username".to_string(), pending.username),
            ("verification_code".to_string(), code.to_string()),
            ("two_factor_identifier".to_string(), pending.identifier),
            ("device_id".to_string(), self.device.device_id.clone()),
            ("trust_this_device".to_string(), "0".to_string()),
            ("waterfall_id".to_string(), Uuid::new_v4().to_string()),
        ];
        let value = self.post("/accounts/two_factor_login/", form)?;
        let response = parse::login_from_value(value)?;
        if response.two_factor_required {
            return Err(Error::Api {
                message: "two-factor verification did not complete".into(),
                status: None,
            });
        }
        let user = response
            .user
            .clone()
            .ok_or_else(|| Error::Parse("two-factor user missing".into()))?;
        self.complete_login(user);
        Ok(response)
    }

    fn verify_browser_two_factor(
        &self,
        pending: &PendingTwoFactor,
        code: &str,
    ) -> Result<LoginResponse> {
        let login_page = "https://www.instagram.com/accounts/login/";
        let csrf = self
            .cookie_jar()
            .get_for_host("csrftoken", "www.instagram.com")
            .map(str::to_string)
            .unwrap_or_else(|| random_hex(16));
        let form = vec![
            ("username".to_string(), pending.username.clone()),
            ("identifier".to_string(), pending.identifier.clone()),
            ("verificationCode".to_string(), code.to_string()),
            ("queryParams".to_string(), "{}".to_string()),
            ("_csrftoken".to_string(), csrf),
        ];
        let value = self.http.web_request(
            "POST",
            "https://www.instagram.com/api/v1/web/accounts/login/ajax/two_factor/",
            &form,
            login_page,
        )?;

        if value
            .get("authenticated")
            .and_then(serde_json::Value::as_bool)
            .unwrap_or(false)
        {
            let user = self.fetch_current_user()?;
            self.complete_login(user.clone());
            return Ok(LoginResponse {
                two_factor_required: false,
                user: Some(user),
                identifier: None,
                username: Some(pending.username.clone()),
                message: None,
            });
        }

        let message = value
            .get("message")
            .and_then(serde_json::Value::as_str)
            .filter(|text| !text.trim().is_empty())
            .unwrap_or("the verification code was rejected")
            .to_string();
        Err(Error::Api {
            message,
            status: None,
        })
    }

    fn fetch_current_user(&self) -> Result<UserSummary> {
        let value = self.get(
            "/accounts/current_user/",
            vec![("edit".to_string(), "true".to_string())],
        )?;
        parse::current_user_from_value(value)
    }

    /// Import an existing browser/app session. This is the reliable path on
    /// accounts with device verification: paste the `sessionid` cookie, the
    /// engine validates it against `current_user` and stores it.
    pub fn login_with_session(&self, raw_cookie: &str) -> Result<SessionInfo> {
        let session_id = normalize_session_id(raw_cookie)?;
        let imported = cookie_pairs(raw_cookie);
        let previous = self.cookie_jar().clone();
        {
            let mut jar = self.cookie_jar();
            jar.clear();
            jar.set("sessionid", &session_id, "instagram.com", "/");
            for name in ["csrftoken", "ds_user_id", "mid", "ig_did", "rur"] {
                if let Some((_, value)) = imported.iter().find(|(key, _)| key.as_str() == name) {
                    if !value.is_empty() {
                        jar.set(name, value, "instagram.com", "/");
                    }
                }
            }
            // sessionid is `<user id>%3A<secret>`; the user id is the piece the
            // IGT authorization header is built from when ds_user_id is absent.
            if jar.get("ds_user_id").is_none() {
                if let Some(user_id) = session_user_id(&session_id) {
                    jar.set("ds_user_id", &user_id, "instagram.com", "/");
                }
            }
            if jar.get("csrftoken").is_none() {
                jar.set("csrftoken", &random_hex(16), "instagram.com", "/");
            }
            if jar.get("mid").is_none() {
                jar.set("mid", &random_token(24), "instagram.com", "/");
            }
        }

        let outcome = (|| -> Result<UserSummary> {
            let value = self.get(
                "/accounts/current_user/",
                vec![("edit".to_string(), "true".to_string())],
            )?;
            parse::current_user_from_value(value)
        })();

        match outcome {
            Ok(user) => {
                *self.state() = State {
                    user: Some(user.clone()),
                };
                *self.pending() = None;
                let _ = self.persist();
                Ok(SessionInfo { user: Some(user) })
            }
            Err(error) => {
                *self.cookie_jar() = previous;
                let _ = self.persist();
                Err(error)
            }
        }
    }

    pub fn refresh_session(&self) -> Result<SessionInfo> {
        if !self.cookie_jar().has("sessionid") {
            return Ok(SessionInfo { user: None });
        }
        match self.get(
            "/accounts/current_user/",
            vec![("edit".to_string(), "true".to_string())],
        ) {
            Ok(value) => {
                let user = parse::current_user_from_value(value)?;
                *self.state() = State {
                    user: Some(user.clone()),
                };
                let _ = self.persist();
                Ok(SessionInfo { user: Some(user) })
            }
            Err(error) if error.kind() == "auth" || error.status() == Some(401) => {
                self.cookie_jar().clear();
                *self.state() = State { user: None };
                let _ = self.persist();
                Ok(SessionInfo { user: None })
            }
            Err(error) => Err(error),
        }
    }

    pub fn logout(&self) -> Result<()> {
        self.cookie_jar().clear();
        *self.state() = State { user: None };
        *self.pending() = None;
        let _ = self.persist();
        Ok(())
    }

    pub fn timeline(&self, cursor: Option<&str>, limit: u32) -> Result<FeedPage> {
        self.feed_page("/feed/timeline/", cursor, limit, true)
    }

    pub fn user_feed(&self, user_id: &str, cursor: Option<&str>, limit: u32) -> Result<FeedPage> {
        let user_id = sanitize_user_id(user_id)?;
        let path = format!("/feed/user/{user_id}/");
        self.feed_page(&path, cursor, limit, false)
    }

    fn feed_page(
        &self,
        path: &str,
        cursor: Option<&str>,
        limit: u32,
        following_header: bool,
    ) -> Result<FeedPage> {
        self.ensure_auth()?;
        let settings = self.settings_snapshot();
        let mut query = vec![
            ("timezone_offset".to_string(), "0".to_string()),
            ("count".to_string(), limit.clamp(1, MAX_PAGE).to_string()),
            ("is_prefetch".to_string(), "false".to_string()),
        ];
        let mut extra = Vec::new();
        match cursor.filter(|value| !value.trim().is_empty()) {
            Some(cursor) => {
                query.push(("max_id".to_string(), cursor.to_string()));
                query.push(("reason".to_string(), "pagination".to_string()));
            }
            None => {
                query.push(("reason".to_string(), "cold_start_fetch".to_string()));
                if following_header && settings.following_only {
                    // FeurStagram's rewrite: the first timeline fetch asks for
                    // the chronological following feed. Pagination requests
                    // omit it so the server keeps walking the opened feed.
                    extra.push(("pagination_source".to_string(), "following".to_string()));
                }
            }
        }
        let mut headers = self.device_headers();
        headers.append(&mut extra);
        if path == "/feed/timeline/" {
            // The mobile timeline is a POST carrying a JSON document; a GET is
            // answered with "Method not allowed".
            headers.push(("X-Ads-Opt-Out".to_string(), "0".to_string()));
            headers.push(("X-DEVICE-ID".to_string(), self.device.uuid.clone()));
            headers.push(("X-CM-Bandwidth-KBPS".to_string(), "-1.000".to_string()));
            headers.push(("X-CM-Latency".to_string(), "3".to_string()));
            let body = self.timeline_body(cursor, following_header && settings.following_only);
            let value = self.http.post_raw(path, &body, &headers)?;
            return parse::timeline_from_value(value, &settings);
        }
        let value = self.http.request("GET", path, &query, &[], &headers)?;
        parse::timeline_from_value(value, &settings)
    }

    fn timeline_body(&self, cursor: Option<&str>, following: bool) -> String {
        let now_ms = now_secs() * 1000;
        let stamp = now_ms.to_string();
        let mut data = serde_json::json!({
            "app_start_time": stamp,
            "has_camera_permission": "1",
            "feed_view_info": "[]",
            "client_recorded_request_time_ms": stamp,
            "client_seen_store_media_list": "",
            "client_view_state_media_list": "[]",
            "device_timezone_name": "UTC",
            "feed_reshare_info": "",
            "phone_id": self.device.phone_id.clone(),
            "battery_level": 100,
            "timezone_offset": "0",
            "device_id": self.device.uuid.clone(),
            "include_attribution_ui_data": "true",
            "push_disabled": "false",
            "request_id": Uuid::new_v4().to_string(),
            "request_build_time": stamp,
            "_uuid": self.device.uuid.clone(),
            "is_charging": 0,
            "is_dark_mode": 1,
            "will_sound_on": 0,
            "session_id": self.device.guid.clone(),
            "session_level_signals": "{}",
            "bloks_versioning_id": BLOKS_VERSION,
            "is_pull_to_refresh": "0",
        });
        match cursor.filter(|value| !value.trim().is_empty()) {
            Some(cursor) => {
                data["max_id"] = serde_json::Value::String(cursor.to_string());
                data["reason"] = serde_json::Value::String("pagination".into());
                data["organic_realtime_information"] = serde_json::Value::String("[]".into());
            }
            None => {
                data["reason"] = serde_json::Value::String("cold_start_fetch".into());
                if following {
                    // Same de-addiction hook as before: ask the server for the
                    // chronological following feed on the first fetch.
                    data["pagination_source"] = serde_json::Value::String("following".into());
                }
            }
        }
        data.to_string()
    }

    pub fn stories(&self) -> Result<Vec<StoryReel>> {
        self.ensure_auth()?;
        let settings = self.settings_snapshot();
        let value = self.get(
            "/feed/reels_tray/",
            vec![("timezone_offset".to_string(), "0".to_string())],
        )?;
        parse::stories_from_value(value, &settings)
    }

    pub fn media(&self, media_id: &str) -> Result<Media> {
        self.ensure_auth()?;
        let media_id = sanitize_media_id(media_id)?;
        let path = format!("/media/{media_id}/info/");
        let value = self.get(&path, Vec::new())?;
        parse::media_from_value(value)
    }

    pub fn comments(&self, media_id: &str, cursor: Option<&str>) -> Result<CommentsPage> {
        self.ensure_auth()?;
        let media_id = sanitize_media_id(media_id)?;
        let mut query = vec![
            ("can_support_threading".to_string(), "true".to_string()),
            ("permalink_enabled".to_string(), "false".to_string()),
        ];
        if let Some(cursor) = cursor.filter(|value| !value.trim().is_empty()) {
            query.push(("max_id".to_string(), cursor.to_string()));
        }
        let path = format!("/media/{media_id}/comments/");
        let value = self.get(&path, query)?;
        parse::comments_from_value(value)
    }

    pub fn post_comment(&self, media_id: &str, text: &str) -> Result<Comment> {
        self.ensure_auth()?;
        let media_id = sanitize_media_id(media_id)?;
        let text = text.trim();
        let count = text.chars().count();
        if count == 0 {
            return Err(Error::Invalid("comment is empty".into()));
        }
        if count > 2200 {
            return Err(Error::Invalid("comment is too long".into()));
        }
        let path = format!("/media/{media_id}/comment/");
        let value = self.post(&path, vec![("comment_text".to_string(), text.to_string())])?;
        parse::posted_comment_from_value(value)
    }

    pub fn set_like(&self, media_id: &str, liked: bool) -> Result<LikeResult> {
        self.ensure_auth()?;
        let media_id = sanitize_media_id(media_id)?;
        let action = if liked { "like" } else { "unlike" };
        let path = format!("/media/{media_id}/{action}/");
        self.post(&path, Vec::new())?;
        Ok(LikeResult { liked })
    }

    pub fn set_save(&self, media_id: &str, saved: bool) -> Result<SaveResult> {
        self.ensure_auth()?;
        let media_id = sanitize_media_id(media_id)?;
        let action = if saved { "save" } else { "unsave" };
        let path = format!("/media/{media_id}/{action}/");
        self.post(&path, Vec::new())?;
        Ok(SaveResult { saved })
    }

    pub fn profile(&self, username: &str) -> Result<Profile> {
        self.ensure_auth()?;
        let username = sanitize_username(username)?;
        let path = format!("/users/{username}/usernameinfo/");
        let value = self.get(&path, Vec::new())?;
        parse::profile_from_value(value)
    }

    pub fn set_follow(&self, user_id: &str, following: bool) -> Result<FollowResult> {
        self.ensure_auth()?;
        let user_id = sanitize_user_id(user_id)?;
        let action = if following { "create" } else { "destroy" };
        let path = format!("/friendships/{action}/{user_id}/");
        self.post(&path, Vec::new())?;
        Ok(FollowResult { following })
    }

    pub fn search_users(&self, query: &str) -> Result<Vec<UserSummary>> {
        self.ensure_auth()?;
        let query = query.trim();
        if query.is_empty() {
            return Ok(Vec::new());
        }
        if query.chars().count() > 64 || query.chars().any(char::is_control) {
            return Err(Error::Invalid("invalid search query".into()));
        }
        let value = self.get(
            "/users/search/",
            vec![
                ("q".to_string(), query.to_string()),
                ("count".to_string(), "30".to_string()),
                ("timezone_offset".to_string(), "0".to_string()),
            ],
        )?;
        parse::users_from_search(value)
    }

    pub fn mark_story_seen(&self, reel_id: &str, item_ids: &[String]) -> Result<StorySeenResult> {
        self.ensure_auth()?;
        let reel_id = sanitize_reel_id(reel_id)?;
        if self.settings_snapshot().ghost_story_views {
            return Ok(StorySeenResult { suppressed: true });
        }
        let mut ids = Vec::new();
        for id in item_ids {
            if let Ok(id) = sanitize_media_id(id) {
                ids.push(id.to_string());
            }
        }
        let mut query = vec![("reel".to_string(), reel_id.to_string())];
        if !ids.is_empty() {
            query.push(("reel_media_skipped".to_string(), ids.join(",")));
        }
        let form = self.with_common(Vec::new());
        self.http
            .request("POST", "/media/seen/", &query, &form, &[])?;
        Ok(StorySeenResult { suppressed: false })
    }

    pub fn fetch_image(&self, url: &str, max_px: u32) -> Result<Vec<u8>> {
        self.images.fetch(&self.http, url, max_px)
    }

    fn complete_login(&self, user: UserSummary) {
        if !user.id.is_empty() {
            self.cookie_jar()
                .set("ds_user_id", &user.id, "instagram.com", "/");
        }
        *self.state() = State { user: Some(user) };
        *self.pending() = None;
        // A write failure does not invalidate the live session; the user simply
        // has to sign in again after a process death. Do not report a false auth
        // failure back to the shell.
        let _ = self.persist();
    }

    fn ensure_auth(&self) -> Result<()> {
        let authed = self.state().user.is_some() && self.cookie_jar().has("sessionid");
        if authed {
            Ok(())
        } else {
            Err(Error::AuthRequired)
        }
    }

    fn csrf(&self) -> String {
        self.cookie_jar()
            .get("csrftoken")
            .map(str::to_string)
            .unwrap_or_default()
    }

    fn with_common(&self, mut form: Vec<(String, String)>) -> Vec<(String, String)> {
        form.push(("_csrftoken".to_string(), self.csrf()));
        form.push(("_uuid".to_string(), self.device.uuid.clone()));
        if let Some(user_id) = self.state().user.as_ref().map(|user| user.id.clone()) {
            if !user_id.is_empty() {
                form.push(("_uid".to_string(), user_id));
            }
        }
        form
    }

    fn get(&self, path: &str, query: Vec<(String, String)>) -> Result<serde_json::Value> {
        let headers = self.device_headers();
        self.http.request("GET", path, &query, &[], &headers)
    }

    fn post(&self, path: &str, form: Vec<(String, String)>) -> Result<serde_json::Value> {
        let form = self.with_common(form);
        let headers = self.device_headers();
        self.http.request("POST", path, &[], &form, &headers)
    }

    /// Headers the mobile API expects from a real app install. The session
    /// cookie alone is not enough: `accounts/current_user` and the feed answer
    /// `status: fail` with an empty message when the device identity headers
    /// are missing, which surfaces as a bare "api error".
    fn device_headers(&self) -> Vec<(String, String)> {
        let mid = self
            .cookie_jar()
            .get("mid")
            .map(str::to_string)
            .unwrap_or_default();
        let user_id = self
            .state()
            .user
            .as_ref()
            .map(|user| user.id.clone())
            .unwrap_or_default();
        let intended = if user_id.is_empty() {
            "0".to_string()
        } else {
            user_id.clone()
        };
        vec![
            ("X-IG-App-Locale".into(), "en_US".into()),
            ("X-IG-Device-Locale".into(), "en_US".into()),
            ("X-IG-Mapped-Locale".into(), "en_US".into()),
            (
                "X-Pigeon-Session-Id".into(),
                self.device.pigeon_session.clone(),
            ),
            (
                "X-Pigeon-Rawclienttime".into(),
                format!("{}.000", now_secs()),
            ),
            ("X-IG-Device-ID".into(), self.device.uuid.clone()),
            ("X-IG-Family-Device-ID".into(), self.device.phone_id.clone()),
            ("X-IG-Android-ID".into(), self.device.device_id.clone()),
            ("X-Mid".into(), mid),
            ("X-IG-Timezone-Offset".into(), "0".into()),
            ("X-IG-App-Startup-Country".into(), "US".into()),
            ("X-Bloks-Version-Id".into(), BLOKS_VERSION.into()),
            ("X-Bloks-Is-Layout-RTL".into(), "false".into()),
            ("X-Bloks-Is-Panorama-Enabled".into(), "true".into()),
            ("Priority".into(), "u=3".into()),
            ("IG-INTENDED-USER-ID".into(), intended),
            ("X-IG-Capabilities".into(), "3brTv10=".into()),
        ]
        .into_iter()
        .chain(
            self.authorization_header()
                .map(|auth| {
                    // Modern mobile sessions authenticate with this header; cookies
                    // alone are treated as unauthenticated on several endpoints.
                    vec![("Authorization".to_string(), auth)]
                })
                .unwrap_or_default(),
        )
        .chain(if user_id.is_empty() {
            Vec::new()
        } else {
            vec![("IG-U-DS-USER-ID".to_string(), user_id.clone())]
        })
        .collect()
    }

    /// `Bearer IGT:2:<base64 of the session claim>`. Instagram's app builds
    /// this from the sessionid and user id it stores at login; replaying an
    /// imported session needs the same header or authenticated calls fail with
    /// a bare `status: fail`.
    fn authorization_header(&self) -> Option<String> {
        #[derive(Serialize)]
        struct Claim<'a> {
            ds_user_id: &'a str,
            sessionid: &'a str,
            should_use_header_over_cookies: bool,
        }
        let jar = self.cookie_jar();
        let sessionid = jar.get("sessionid")?;
        let owned;
        let ds_user_id = match jar.get("ds_user_id") {
            Some(value) => value,
            None => {
                owned = session_user_id(sessionid)?;
                owned.as_str()
            }
        };
        if ds_user_id.is_empty() {
            return None;
        }
        let claim = serde_json::to_vec(&Claim {
            ds_user_id,
            sessionid,
            should_use_header_over_cookies: true,
        })
        .ok()?;
        Some(format!("Bearer IGT:2:{}", base64_encode(&claim)))
    }

    fn persist(&self) -> Result<()> {
        let snapshot = PersistedState {
            cookies: self.cookie_jar().clone(),
            user: self.state().user.clone(),
            device: self.device.clone(),
        };
        let bytes = serde_json::to_vec(&snapshot)?;
        write_atomic(&self.data_dir.join(SESSION_FILE), &bytes)
    }

    fn settings_snapshot(&self) -> Settings {
        self.settings
            .read()
            .unwrap_or_else(|poison| poison.into_inner())
            .clone()
    }

    fn state(&self) -> std::sync::MutexGuard<'_, State> {
        self.state
            .lock()
            .unwrap_or_else(|poison| poison.into_inner())
    }

    fn pending(&self) -> std::sync::MutexGuard<'_, Option<PendingTwoFactor>> {
        self.pending_2fa
            .lock()
            .unwrap_or_else(|poison| poison.into_inner())
    }

    fn cookie_jar(&self) -> std::sync::MutexGuard<'_, CookieJar> {
        self.http
            .cookies()
            .lock()
            .unwrap_or_else(|poison| poison.into_inner())
    }
}

fn lock<T>(mutex: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poison| poison.into_inner())
}

fn normalize_session_id(raw: &str) -> Result<String> {
    let mut value = raw.trim();
    if let Some(position) = value.find("sessionid=") {
        value = &value[position + "sessionid=".len()..];
        if let Some(end) = value.find(';') {
            value = &value[..end];
        }
    }
    let value = value.trim().trim_matches('"').trim();
    let valid = (16..=1024).contains(&value.len())
        && value
            .bytes()
            .all(|b| b.is_ascii_graphic() && b != b';' && b != b' ');
    if !valid {
        return Err(Error::Invalid(
            "that does not look like a sessionid cookie".into(),
        ));
    }
    Ok(value.to_string())
}

/// Leading user id of a sessionid cookie (`<id>%3A<secret>` or `<id>:<secret>`).
fn session_user_id(sessionid: &str) -> Option<String> {
    let value = sessionid.trim();
    let end = value.find(['%', ':']).unwrap_or(value.len());
    let prefix = &value[..end];
    (!prefix.is_empty() && prefix.bytes().all(|b| b.is_ascii_digit())).then(|| prefix.to_string())
}

/// Split a pasted cookie header into `(name, value)` pairs. Accepts both a
/// bare `sessionid` value and a full `sessionid=...; csrftoken=...` string.
fn cookie_pairs(raw: &str) -> Vec<(String, String)> {
    raw.split(';')
        .filter_map(|part| {
            let (name, value) = part.trim().split_once('=')?;
            let name = name.trim().to_ascii_lowercase();
            let value = value.trim().trim_matches('"').to_string();
            (!name.is_empty() && !value.is_empty()).then_some((name, value))
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bootstraps_directories_and_persists_settings() {
        let root = tempfile::tempdir().unwrap();
        let data = root.path().join("data");
        let cache = root.path().join("cache");
        let engine = Engine::new(data.clone(), cache.clone()).unwrap();
        assert!(data.join(SESSION_FILE).exists());
        assert!(cache.join("images").is_dir());
        assert!(engine.session().user.is_none());

        let mut settings = engine.settings();
        settings.grayscale = true;
        settings.ghost_story_views = true;
        engine.update_settings(settings.clone()).unwrap();

        let reloaded = Engine::new(data, cache).unwrap();
        assert_eq!(reloaded.settings(), settings);
    }

    #[test]
    fn timeline_body_requests_following_feed() {
        let root = tempfile::tempdir().unwrap();
        let engine = Engine::new(root.path().join("data"), root.path().join("cache")).unwrap();
        let first: serde_json::Value =
            serde_json::from_str(&engine.timeline_body(None, true)).unwrap();
        assert_eq!(first["pagination_source"], "following");
        assert_eq!(first["reason"], "cold_start_fetch");
        let next: serde_json::Value =
            serde_json::from_str(&engine.timeline_body(Some("abc"), true)).unwrap();
        assert_eq!(next["reason"], "pagination");
        assert_eq!(next["max_id"], "abc");
        assert!(next.get("pagination_source").is_none());
    }

    #[test]
    fn builds_igt_authorization_from_session() {
        let root = tempfile::tempdir().unwrap();
        let engine = Engine::new(root.path().join("data"), root.path().join("cache")).unwrap();
        let id = format!("42424242%3A{}", "s".repeat(40));
        engine
            .cookie_jar()
            .set("sessionid", &id, "instagram.com", "/");
        let auth = engine.authorization_header().unwrap();
        assert!(auth.starts_with("Bearer IGT:2:"));
        let headers = engine.device_headers();
        assert!(headers.iter().any(|(k, _)| k == "Authorization"));
    }

    #[test]
    fn device_headers_carry_identity() {
        let root = tempfile::tempdir().unwrap();
        let engine = Engine::new(root.path().join("data"), root.path().join("cache")).unwrap();
        let headers = engine.device_headers();
        let get = |name: &str| {
            headers
                .iter()
                .find(|(key, _)| key == name)
                .map(|(_, value)| value.clone())
        };
        assert!(!get("X-IG-Device-ID").unwrap_or_default().is_empty());
        assert!(!get("X-Mid").unwrap_or_default().is_empty());
        assert!(!get("X-Pigeon-Session-Id").unwrap_or_default().is_empty());
        assert_eq!(get("IG-INTENDED-USER-ID").as_deref(), Some("0"));
    }

    #[test]
    fn normalizes_cookie_header_input() {
        let id = "a".repeat(40);
        assert_eq!(
            normalize_session_id(&format!("sessionid={id}; csrftoken=x")).unwrap(),
            id
        );
        assert_eq!(normalize_session_id(&id).unwrap(), id);
        assert!(normalize_session_id("short").is_err());
        assert!(normalize_session_id("has spaces in it and is long enough").is_err());
    }

    #[test]
    fn splits_cookie_header_into_pairs() {
        let pairs = cookie_pairs("sessionid=abc; csrftoken=def; ds_user_id=42");
        assert_eq!(pairs.len(), 3);
        assert_eq!(pairs[0], ("sessionid".to_string(), "abc".to_string()));
        assert_eq!(pairs[1], ("csrftoken".to_string(), "def".to_string()));
        assert_eq!(pairs[2], ("ds_user_id".to_string(), "42".to_string()));
        assert!(cookie_pairs("just-a-token").is_empty());
    }

    #[test]
    fn web_login_two_factor_hands_back_a_web_challenge() {
        let root = tempfile::tempdir().unwrap();
        let engine = Engine::new(root.path().join("data"), root.path().join("cache")).unwrap();
        let value = serde_json::json!({
            "two_factor_required": true,
            "two_factor_info": {
                "two_factor_identifier": "tid-9",
                "username": "olivia"
            }
        });
        let response = engine.finish_web_login(value, "olivia").unwrap();
        assert!(response.two_factor_required);
        assert_eq!(response.identifier.as_deref(), Some("tid-9"));
        let pending = engine.pending().clone().unwrap();
        assert!(pending.web);
        assert_eq!(pending.identifier, "tid-9");
    }

    #[test]
    fn web_login_surfaces_checkpoint_as_challenge() {
        let root = tempfile::tempdir().unwrap();
        let engine = Engine::new(root.path().join("data"), root.path().join("cache")).unwrap();
        let value = serde_json::json!({
            "message": "checkpoint_required",
            "checkpoint_url": "https://www.instagram.com/challenge/"
        });
        assert!(matches!(
            engine.finish_web_login(value, "olivia"),
            Err(Error::Challenge { url: Some(_), .. })
        ));
    }
}
