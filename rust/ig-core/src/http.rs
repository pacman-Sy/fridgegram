use std::io::Read;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::Value;

use crate::cookies::CookieJar;
use crate::error::{Error, Result};
use crate::signer::{BrowserPassword, PasswordEncryptor, RequestSigner};
use crate::util::{encode_form, encode_query};

const MAX_JSON_BYTES: u64 = 24 * 1024 * 1024;
const MAX_IMAGE_BYTES: u64 = 32 * 1024 * 1024;

/// Transport configuration. The values in `default` are account/version
/// material: when Instagram starts rejecting the client, bump the user agent
/// here and refill the signer seam, no call sites change.
pub struct ClientConfig {
    pub base_url: String,
    pub host: String,
    pub user_agent: String,
    pub app_id: String,
    pub locale: String,
    pub signer: Option<Arc<dyn RequestSigner>>,
    pub encryptor: Arc<dyn PasswordEncryptor>,
}

impl Default for ClientConfig {
    fn default() -> Self {
        Self {
            base_url: "https://i.instagram.com/api/v1".into(),
            host: "i.instagram.com".into(),
            // Current Android profile. Instagram rejects clients below its
            // minimum version with `needs_upgrade`; bump this pair together.
            user_agent: "Instagram 449.0.0.52.84 Android (34/14; 480dpi; 1344x2992; Google/google; Pixel 8 Pro; husky; husky; en_US; 1079242191)".into(),
            app_id: "567067343352427".into(),
            locale: "en_US".into(),
            signer: None,
            encryptor: Arc::new(BrowserPassword::default()),
        }
    }
}

/// Browser identity for the web login fallback. The private mobile login
/// endpoint is gated behind Instagram's CAA/bloks flow; the web AJAX endpoint
/// still accepts the documented `enc_password` form and sets `sessionid`.
const WEB_USER_AGENT: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

pub(crate) struct HttpClient {
    agent: ureq::Agent,
    config: Arc<ClientConfig>,
    cookies: Arc<Mutex<CookieJar>>,
}

impl HttpClient {
    pub(crate) fn new(config: Arc<ClientConfig>, cookies: Arc<Mutex<CookieJar>>) -> Self {
        let agent = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(30))
            .build();
        Self {
            agent,
            config,
            cookies,
        }
    }

    pub(crate) fn cookies(&self) -> &Arc<Mutex<CookieJar>> {
        &self.cookies
    }

    pub(crate) fn encrypt_password(&self, password: &str, timestamp: i64) -> String {
        self.config.encryptor.encrypt(password, timestamp)
    }

    pub(crate) fn request(
        &self,
        method: &str,
        path: &str,
        query: &[(String, String)],
        form: &[(String, String)],
        extra_headers: &[(String, String)],
    ) -> Result<Value> {
        let method = method.to_ascii_uppercase();
        let base = self.config.base_url.trim_end_matches('/');
        let mut url = format!("{base}{path}");
        if !query.is_empty() {
            url.push('?');
            url.push_str(&encode_query(query));
        }
        let body = if form.is_empty() {
            None
        } else {
            Some(encode_form(form))
        };
        self.execute(
            &method,
            &url,
            body.as_deref(),
            "application/x-www-form-urlencoded",
            extra_headers,
        )
    }

    /// POST a raw body to a mobile endpoint. The timeline feed takes a JSON
    /// document sent with the form content type, matching the app.
    pub(crate) fn post_raw(
        &self,
        path: &str,
        body: &str,
        extra_headers: &[(String, String)],
    ) -> Result<Value> {
        let url = format!("{}{}", self.config.base_url.trim_end_matches('/'), path);
        self.execute(
            "POST",
            &url,
            Some(body),
            "application/x-www-form-urlencoded; charset=UTF-8",
            extra_headers,
        )
    }

    fn execute(
        &self,
        method: &str,
        url: &str,
        body: Option<&str>,
        content_type: &str,
        extra_headers: &[(String, String)],
    ) -> Result<Value> {
        let csrf = self.jar().get("csrftoken").map(str::to_string);
        let cookie_header = self.jar().header_for(&self.config.host);

        let mut request = self.agent.request(method, url);
        request = request
            .set("User-Agent", &self.config.user_agent)
            .set("X-IG-App-ID", &self.config.app_id)
            .set("X-IG-Capabilities", "3brTvw==")
            .set("X-IG-Connection-Type", "WIFI")
            .set("X-IG-Bandwidth-TotalBytes-B", "5000000")
            .set("X-IG-Bandwidth-TotalTime-MS", "2000")
            .set("X-IG-Bandwidth-Speed-KBPS", "2500")
            .set("X-ASBD-ID", "198387")
            .set("X-IG-WWW-Claim", "0")
            .set("Accept", "application/json")
            .set("Accept-Language", &self.config.locale);
        if let Some(csrf) = csrf.as_deref() {
            request = request.set("X-CSRFToken", csrf);
        }
        if let Some(cookie) = cookie_header.as_deref() {
            request = request.set("Cookie", cookie);
        }
        for (name, value) in extra_headers {
            request = request.set(name, value);
        }
        if let Some(signer) = self.config.signer.as_deref() {
            if let Some(signature) = signer.sign(method, url, body) {
                request = request.set(&signature.header, &signature.value);
            }
        }

        let result = match body {
            Some(body) => request.set("Content-Type", content_type).send_string(body),
            None => request.call(),
        };
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(transport)) => {
                return Err(Error::Network(transport.to_string()))
            }
        };
        self.finish(response)
    }

    /// Browser-context request against `www.instagram.com`. Used only for the
    /// web login fallback: it shares the cookie jar, sends the AJAX headers the
    /// login endpoint expects, and never attaches the mobile app headers.
    pub(crate) fn web_request(
        &self,
        method: &str,
        url: &str,
        form: &[(String, String)],
        referer: &str,
    ) -> Result<Value> {
        if !url.starts_with("https://www.instagram.com/") {
            return Err(Error::Invalid("web request host rejected".into()));
        }
        let host = host_of(url);
        let (csrf, cookie_header) = {
            let jar = self.jar();
            (
                jar.get_for_host("csrftoken", host).map(str::to_string),
                jar.header_for(host),
            )
        };

        let mut request = self.agent.request(method, url);
        request = request
            .set("User-Agent", WEB_USER_AGENT)
            .set("X-IG-App-ID", &self.config.app_id)
            .set("X-Instagram-AJAX", "1")
            .set("X-Requested-With", "XMLHttpRequest")
            .set("Origin", "https://www.instagram.com")
            .set("Referer", referer)
            .set("Accept", "*/*")
            .set("Accept-Language", &self.config.locale);
        if let Some(csrf) = csrf.as_deref() {
            request = request.set("X-CSRFToken", csrf);
        }
        if let Some(cookie) = cookie_header.as_deref() {
            request = request.set("Cookie", cookie);
        }

        let result = if form.is_empty() {
            request.call()
        } else {
            request
                .set("Content-Type", "application/x-www-form-urlencoded")
                .send_string(&encode_form(form))
        };
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(transport)) => {
                return Err(Error::Network(transport.to_string()))
            }
        };
        self.finish_for(response, host)
    }

    /// GET an HTML page in the browser context and discard the body. The login
    /// page is the only consumer; it exists to seed the CSRF cookie.
    pub(crate) fn web_page(&self, url: &str) -> Result<()> {
        if !url.starts_with("https://www.instagram.com/") {
            return Err(Error::Invalid("web request host rejected".into()));
        }
        let host = host_of(url);
        let cookie_header = self.jar().header_for(host);
        let mut request = self.agent.get(url);
        request = request
            .set("User-Agent", WEB_USER_AGENT)
            .set("Accept", "text/html,application/xhtml+xml")
            .set("Accept-Language", &self.config.locale);
        if let Some(cookie) = cookie_header.as_deref() {
            request = request.set("Cookie", cookie);
        }
        let result = request.call();
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(transport)) => {
                return Err(Error::Network(transport.to_string()))
            }
        };
        let status = response.status();
        let set_cookies: Vec<String> = response
            .all("set-cookie")
            .into_iter()
            .map(str::to_string)
            .collect();
        self.jar().ingest(host, &set_cookies);
        if status >= 400 {
            return Err(Error::Http {
                status,
                message: "login page failed".into(),
            });
        }
        Ok(())
    }

    pub(crate) fn get_bytes(&self, url: &str) -> Result<Vec<u8>> {
        let safe = (url.starts_with("https://") || url.starts_with("http://"))
            && url.len() <= 4096
            && !url.bytes().any(|b| b == b'\n' || b == b'\r' || b == 0);
        if !safe {
            return Err(Error::Invalid("image url rejected".into()));
        }
        let result = self
            .agent
            .get(url)
            .set("User-Agent", &self.config.user_agent)
            .set("Accept", "image/jpeg,image/png,image/webp,*/*;q=0.5")
            .call();
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(transport)) => {
                return Err(Error::Network(transport.to_string()))
            }
        };
        let status = response.status();
        let mut bytes = Vec::new();
        response
            .into_reader()
            .take(MAX_IMAGE_BYTES + 1)
            .read_to_end(&mut bytes)?;
        if bytes.len() as u64 > MAX_IMAGE_BYTES {
            return Err(Error::Image("image exceeds size ceiling".into()));
        }
        if status >= 400 {
            return Err(Error::Http {
                status,
                message: "image fetch failed".into(),
            });
        }
        if bytes.is_empty() {
            return Err(Error::Image("empty image response".into()));
        }
        Ok(bytes)
    }

    fn jar(&self) -> std::sync::MutexGuard<'_, CookieJar> {
        self.cookies
            .lock()
            .unwrap_or_else(|poison| poison.into_inner())
    }

    fn finish(&self, response: ureq::Response) -> Result<Value> {
        self.finish_for(response, &self.config.host)
    }

    fn finish_for(&self, response: ureq::Response, host: &str) -> Result<Value> {
        let status = response.status();
        let set_cookies: Vec<String> = response
            .all("set-cookie")
            .into_iter()
            .map(str::to_string)
            .collect();
        self.jar().ingest(host, &set_cookies);
        // Instagram rotates the mid cookie through this header; keeping the
        // jar in step keeps X-Mid valid on later requests.
        if let Some(mid) = response
            .header("ig-set-x-mid")
            .map(str::trim)
            .filter(|mid| !mid.is_empty())
        {
            let mid = mid.to_string();
            self.jar().set("mid", &mid, host, "/");
        }

        let text = read_limited(response.into_reader(), MAX_JSON_BYTES)?;
        let trimmed = text.trim();
        let value = if trimmed.is_empty() {
            Value::Object(serde_json::Map::new())
        } else {
            serde_json::from_str(trimmed)
                .map_err(|error| Error::Parse(format!("http {status}: invalid JSON: {error}")))?
        };

        if status >= 400 {
            return Err(map_http_error(status, &value, trimmed));
        }
        check_api_status(value)
    }
}

fn read_limited<R: Read>(reader: R, limit: u64) -> Result<String> {
    let mut bytes = Vec::new();
    reader.take(limit + 1).read_to_end(&mut bytes)?;
    if bytes.len() as u64 > limit {
        return Err(Error::Parse("response body exceeds ceiling".into()));
    }
    String::from_utf8(bytes).map_err(|_| Error::Parse("response body is not UTF-8".into()))
}

fn host_of(url: &str) -> &str {
    let rest = url.split_once("://").map(|(_, rest)| rest).unwrap_or(url);
    rest.split(['/', '?', '#'])
        .next()
        .filter(|host| !host.is_empty())
        .unwrap_or("www.instagram.com")
}

fn extract_message(value: &Value) -> Option<String> {
    let field = |key: &str| {
        value
            .get(key)
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|text| !text.is_empty())
            .map(str::to_string)
    };
    let message = field("message");
    let error_type = field("error_type");
    match (message, error_type) {
        (Some(message), Some(kind)) if !message.eq_ignore_ascii_case(&kind) => {
            Some(format!("{message} ({kind})"))
        }
        (Some(message), _) => Some(message),
        (None, Some(kind)) => Some(kind),
        (None, None) => field("error").or_else(|| field("detail")),
    }
}

/// Short body excerpt for errors Instagram sends with no message at all.
fn value_excerpt(value: &Value) -> String {
    let text = value.to_string();
    text.chars().take(280).collect()
}

fn checkpoint_url(value: &Value) -> Option<String> {
    value
        .get("checkpoint_url")
        .and_then(Value::as_str)
        .map(str::to_string)
        .filter(|url| !url.trim().is_empty())
}

fn check_api_status(value: Value) -> Result<Value> {
    if value
        .get("require_login")
        .and_then(Value::as_bool)
        .unwrap_or(false)
    {
        return Err(Error::AuthRequired);
    }
    let status = value
        .get("status")
        .and_then(Value::as_str)
        .unwrap_or_default();
    let failed = status.eq_ignore_ascii_case("fail") || status.eq_ignore_ascii_case("error");
    let message = extract_message(&value);
    let needs_challenge = checkpoint_url(&value).is_some()
        || message
            .as_deref()
            .map(|text| text.contains("challenge_required") || text.contains("checkpoint"))
            .unwrap_or(false);

    if failed || needs_challenge {
        if let Some(url) = checkpoint_url(&value) {
            return Err(Error::Challenge {
                message: message.unwrap_or_else(|| "Instagram requires a security check".into()),
                url: Some(url),
            });
        }
        let message =
            message.unwrap_or_else(|| format!("request failed: {}", value_excerpt(&value)));
        if message == "login_required" || message == "user_required" {
            return Err(Error::AuthRequired);
        }
        if message.contains("challenge_required") || message.contains("checkpoint") {
            return Err(Error::Challenge { message, url: None });
        }
        return Err(Error::Api {
            message,
            status: None,
        });
    }
    Ok(value)
}

fn map_http_error(status: u16, value: &Value, raw: &str) -> Error {
    let message = extract_message(value).unwrap_or_else(|| {
        let text = raw.trim();
        if text.is_empty() {
            format!("request failed: {}", value_excerpt(value))
        } else {
            text.chars().take(300).collect()
        }
    });
    if let Some(url) = checkpoint_url(value) {
        return Error::Challenge {
            message,
            url: Some(url),
        };
    }
    if status == 401 || message == "login_required" || message == "user_required" {
        return Error::AuthRequired;
    }
    if message.contains("challenge_required") || message.contains("checkpoint") {
        return Error::Challenge { message, url: None };
    }
    Error::Api {
        message,
        status: Some(status),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_login_required_as_auth() {
        let value = serde_json::json!({"message": "login_required", "status": "fail"});
        assert!(matches!(check_api_status(value), Err(Error::AuthRequired)));
    }

    #[test]
    fn extracts_host_from_web_urls() {
        assert_eq!(
            host_of("https://www.instagram.com/api/v1/web/accounts/login/ajax/"),
            "www.instagram.com"
        );
        assert_eq!(
            host_of("https://i.instagram.com/api/v1/"),
            "i.instagram.com"
        );
    }

    #[test]
    fn reads_checkpoint_as_challenge() {
        let value = serde_json::json!({
            "message": "checkpoint_required",
            "checkpoint_url": "https://i.instagram.com/challenge/",
            "status": "fail"
        });
        assert!(matches!(
            check_api_status(value),
            Err(Error::Challenge { url: Some(_), .. })
        ));
    }

    #[test]
    fn passes_ok_through() {
        let value = serde_json::json!({"status": "ok", "items": []});
        assert!(check_api_status(value).is_ok());
    }
}
