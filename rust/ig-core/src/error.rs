use std::fmt;

pub type Result<T> = std::result::Result<T, Error>;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("network error: {0}")]
    Network(String),
    #[error("api error: {message}")]
    Api {
        message: String,
        status: Option<u16>,
    },
    #[error("http {status}: {message}")]
    Http { status: u16, message: String },
    #[error("login required")]
    AuthRequired,
    #[error("challenge required: {message}")]
    Challenge {
        message: String,
        url: Option<String>,
    },
    #[error("invalid response: {0}")]
    Parse(String),
    #[error("io error: {0}")]
    Io(String),
    #[error("image error: {0}")]
    Image(String),
    #[error("invalid input: {0}")]
    Invalid(String),
    #[error("not found: {0}")]
    NotFound(String),
    #[error("two-factor verification is not pending")]
    NoPendingTwoFactor,
    #[error("internal error: {0}")]
    Internal(String),
}

impl Error {
    /// Stable discriminator consumed by the Android envelope. Keep these
    /// strings in sync with `InstagramException` in the Kotlin client.
    pub fn kind(&self) -> &'static str {
        match self {
            Error::Network(_) => "network",
            Error::Api { .. } => "api",
            Error::Http { .. } => "http",
            Error::AuthRequired => "auth",
            Error::Challenge { .. } => "challenge",
            Error::Parse(_) => "parse",
            Error::Io(_) => "io",
            Error::Image(_) => "image",
            Error::Invalid(_) => "invalid",
            Error::NotFound(_) => "notFound",
            Error::NoPendingTwoFactor => "twoFactor",
            Error::Internal(_) => "internal",
        }
    }

    pub fn status(&self) -> Option<u16> {
        match self {
            Error::Api { status, .. } => *status,
            Error::Http { status, .. } => Some(*status),
            _ => None,
        }
    }
}

impl From<std::io::Error> for Error {
    fn from(value: std::io::Error) -> Self {
        Error::Io(value.to_string())
    }
}

impl From<serde_json::Error> for Error {
    fn from(value: serde_json::Error) -> Self {
        Error::Parse(value.to_string())
    }
}

impl From<image::ImageError> for Error {
    fn from(value: image::ImageError) -> Self {
        Error::Image(value.to_string())
    }
}

#[derive(Debug)]
pub struct UserFacing {
    pub kind: &'static str,
    pub message: String,
    pub status: Option<u16>,
}

impl UserFacing {
    pub fn from_error(error: &Error) -> Self {
        Self {
            kind: error.kind(),
            message: error.to_string(),
            status: error.status(),
        }
    }
}

impl fmt::Display for UserFacing {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}: {}", self.kind, self.message)
    }
}
