//! Fridgegram core.
//!
//! Owns the Instagram transport, session persistence, de-addicted content
//! filtering, settings and the image decode cache. No Android types live here;
//! `ig-android` is the only crate that knows about JNI.

pub mod api;
pub mod cookies;
pub mod error;
pub mod http;
pub mod image;
pub mod models;
pub mod parse;
pub mod raw;
pub mod settings;
pub mod signer;
pub mod util;

pub use api::Engine;
pub use error::{Error, Result};
pub use models::*;
pub use settings::Settings;

/// Semantic version of the core embedded in the APK.
pub const CORE_VERSION: &str = env!("CARGO_PKG_VERSION");

/// Endpoint family this build speaks. Bump when Instagram breaks the surface.
pub const API_FLAVOR: &str = "i.instagram.com/api/v1";
