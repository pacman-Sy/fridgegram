/// Request signing seam.
///
/// Instagram private API uses signed request headers on a subset of endpoints,
/// and current Android builds encrypt the `enc_password` field with a rotating
/// RSA public key. Both are app-version material, not stable API. Fridgegram
/// wires the whole pipeline and leaves these two facts pluggable:
///
/// * [`RequestSigner`] gets the method, path and encoded form body before the
///   request is sent; return a header to attach.
/// * [`PasswordEncryptor`] turns a plaintext password into the `enc_password`
///   value. [`BrowserPassword`] implements the documented browser-v0 format,
///   which works on endpoints/accounts that still accept it.
///
/// Drop a real signer in `EngineConfig::signer` without touching call sites.
pub struct Signature {
    pub header: String,
    pub value: String,
}

pub trait RequestSigner: Send + Sync {
    fn sign(&self, method: &str, path: &str, body: Option<&str>) -> Option<Signature>;
    fn name(&self) -> &'static str {
        "custom"
    }
}

pub trait PasswordEncryptor: Send + Sync {
    fn encrypt(&self, password: &str, timestamp: i64) -> String;
}

/// `#PWD_INSTAGRAM_BROWSER:<version>:<timestamp>:<payload>`.
#[derive(Default)]
pub struct BrowserPassword {
    pub version: u8,
}

impl PasswordEncryptor for BrowserPassword {
    fn encrypt(&self, password: &str, timestamp: i64) -> String {
        format!(
            "#PWD_INSTAGRAM_BROWSER:{}:{}:{}",
            self.version, timestamp, password
        )
    }
}

pub struct PlainPassword;

impl PasswordEncryptor for PlainPassword {
    fn encrypt(&self, password: &str, _timestamp: i64) -> String {
        password.to_string()
    }
}
