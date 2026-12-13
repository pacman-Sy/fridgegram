use serde::{Deserialize, Serialize};

use crate::util::now_secs;

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
pub struct CookieJar {
    cookies: Vec<Cookie>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
struct Cookie {
    name: String,
    value: String,
    domain: String,
    path: String,
    secure: bool,
    http_only: bool,
    expires_at: Option<i64>,
}

impl CookieJar {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn clear(&mut self) {
        self.cookies.clear();
    }

    pub fn is_empty(&self) -> bool {
        self.cookies.is_empty()
    }

    pub fn get(&self, name: &str) -> Option<&str> {
        let now = now_secs();
        self.cookies
            .iter()
            .find(|c| c.name == name && c.expires_at.map(|e| e > now).unwrap_or(true))
            .map(|c| c.value.as_str())
    }

    /// Value of `name` that would actually be sent to `host`, respecting the
    /// cookie domain scope. Needed when a jar holds several `csrftoken`s for
    /// different Instagram hosts.
    pub fn get_for_host(&self, name: &str, host: &str) -> Option<&str> {
        let host = normalize_domain(host);
        let now = now_secs();
        self.cookies
            .iter()
            .find(|c| {
                c.name == name
                    && domain_matches(&host, &c.domain)
                    && c.expires_at.map(|e| e > now).unwrap_or(true)
            })
            .map(|c| c.value.as_str())
    }

    pub fn has(&self, name: &str) -> bool {
        self.get(name).is_some()
    }

    pub fn set(&mut self, name: &str, value: &str, domain: &str, path: &str) {
        self.set_with(name, value, domain, path, None)
    }

    pub fn set_with(
        &mut self,
        name: &str,
        value: &str,
        domain: &str,
        path: &str,
        expires_at: Option<i64>,
    ) {
        let domain = normalize_domain(domain);
        self.purge_expired();
        self.cookies.retain(|c| {
            !(c.name == name && c.domain.eq_ignore_ascii_case(&domain) && c.path == path)
        });
        self.cookies.push(Cookie {
            name: name.to_string(),
            value: value.to_string(),
            domain,
            path: if path.is_empty() {
                "/".into()
            } else {
                path.to_string()
            },
            secure: true,
            http_only: false,
            expires_at,
        });
    }

    /// Parse `Set-Cookie` values for a request host. Attribute parsing is
    /// deliberately small: domain, path, max-age, secure, http-only. Expires
    /// without Max-Age is treated as a session cookie, which is correct for
    /// Instagram's auth cookies.
    pub fn ingest(&mut self, request_host: &str, set_cookie_headers: &[String]) {
        for header in set_cookie_headers {
            let mut parts = header.split(';');
            let Some(pair) = parts.next() else { continue };
            let Some((name, value)) = pair.split_once('=') else {
                continue;
            };
            let name = name.trim();
            if name.is_empty() {
                continue;
            }
            let mut domain = normalize_domain(request_host);
            let mut path = "/".to_string();
            let mut expires_at = None;
            let mut secure = false;
            let mut http_only = false;
            for attr in parts {
                let attr = attr.trim();
                if let Some((key, val)) = attr.split_once('=') {
                    match key.trim().to_ascii_lowercase().as_str() {
                        "domain" => {
                            let val = val.trim();
                            if !val.is_empty() {
                                domain = normalize_domain(val);
                            }
                        }
                        "path" => {
                            let val = val.trim();
                            if val.starts_with('/') {
                                path = val.to_string();
                            }
                        }
                        "max-age" => {
                            if let Ok(seconds) = val.trim().parse::<i64>() {
                                expires_at = Some(now_secs() + seconds.max(0));
                            }
                        }
                        _ => {}
                    }
                } else {
                    match attr.to_ascii_lowercase().as_str() {
                        "secure" => secure = true,
                        "httponly" => http_only = true,
                        _ => {}
                    }
                }
            }
            let _ = (secure, http_only);
            self.set_with(name, value.trim(), &domain, &path, expires_at);
        }
    }

    pub fn header_for(&self, host: &str) -> Option<String> {
        let host = normalize_domain(host);
        let now = now_secs();
        let mut pairs = Vec::new();
        for cookie in &self.cookies {
            if cookie.expires_at.map(|e| e <= now).unwrap_or(false) {
                continue;
            }
            if !domain_matches(&host, &cookie.domain) {
                continue;
            }
            pairs.push(format!("{}={}", cookie.name, cookie.value));
        }
        if pairs.is_empty() {
            None
        } else {
            Some(pairs.join("; "))
        }
    }

    pub fn remove(&mut self, name: &str) {
        self.cookies.retain(|c| c.name != name);
    }

    pub fn purge_expired(&mut self) {
        let now = now_secs();
        self.cookies
            .retain(|c| c.expires_at.map(|e| e > now).unwrap_or(true));
    }

    pub fn names(&self) -> Vec<String> {
        self.cookies.iter().map(|c| c.name.clone()).collect()
    }
}

fn normalize_domain(domain: &str) -> String {
    domain.trim().trim_start_matches('.').to_ascii_lowercase()
}

fn domain_matches(host: &str, domain: &str) -> bool {
    host == domain || host.ends_with(&format!(".{domain}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ingests_and_sends_cookies() {
        let mut jar = CookieJar::new();
        jar.ingest(
            "i.instagram.com",
            &[
                "sessionid=abc123; Path=/; Domain=.instagram.com; HttpOnly".to_string(),
                "csrftoken=tok; Path=/; Max-Age=3600".to_string(),
            ],
        );
        assert_eq!(jar.get("sessionid"), Some("abc123"));
        let header = jar.header_for("i.instagram.com").unwrap();
        assert!(header.contains("sessionid=abc123"));
        assert!(header.contains("csrftoken=tok"));
        assert!(jar.header_for("example.com").is_none());
    }

    #[test]
    fn replaces_same_name_domain_path() {
        let mut jar = CookieJar::new();
        jar.set("sessionid", "old", "i.instagram.com", "/");
        jar.set("sessionid", "new", "i.instagram.com", "/");
        assert_eq!(jar.get("sessionid"), Some("new"));
        assert_eq!(jar.names().len(), 1);
    }

    #[test]
    fn ignores_expired() {
        let mut jar = CookieJar::new();
        jar.set_with("sessionid", "gone", "i.instagram.com", "/", Some(1));
        assert!(jar.get("sessionid").is_none());
    }
}
