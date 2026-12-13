//! Wire shapes of the private API. Every field is optional/defaulted: Instagram
//! adds and removes keys per account and per app version, and a missing field
//! must never take the app down.

use serde::{Deserialize, Deserializer};
use serde_json::Value;

pub fn opt_string_from_any<'de, D>(deserializer: D) -> Result<Option<String>, D::Error>
where
    D: Deserializer<'de>,
{
    let value = Option::<Value>::deserialize(deserializer)?;
    Ok(match value {
        Some(Value::String(s)) => Some(s),
        Some(Value::Number(n)) => Some(n.to_string()),
        _ => None,
    })
}

pub fn string_from_any<'de, D>(deserializer: D) -> Result<String, D::Error>
where
    D: Deserializer<'de>,
{
    Ok(opt_string_from_any(deserializer)?.unwrap_or_default())
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawUser {
    #[serde(default, deserialize_with = "string_from_any")]
    pub pk: String,
    #[serde(default)]
    pub username: Option<String>,
    #[serde(default)]
    pub full_name: Option<String>,
    #[serde(default)]
    pub profile_pic_url: Option<String>,
    #[serde(default)]
    pub profile_pic_url_hd: Option<String>,
    #[serde(default)]
    pub is_verified: Option<bool>,
    #[serde(default)]
    pub biography: Option<String>,
    #[serde(default)]
    pub media_count: Option<i64>,
    #[serde(default)]
    pub follower_count: Option<i64>,
    #[serde(default)]
    pub following_count: Option<i64>,
    #[serde(default)]
    pub is_private: Option<bool>,
    #[serde(default)]
    pub is_follow: Option<bool>,
    #[serde(default)]
    pub friendship_status: Option<RawFriendshipStatus>,
    #[serde(default)]
    pub external_url: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawFriendshipStatus {
    #[serde(default)]
    pub following: Option<bool>,
    #[serde(default)]
    pub outgoing_request: Option<bool>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawCaption {
    #[serde(default)]
    pub text: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawLocation {
    #[serde(default)]
    pub name: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawImageVersions {
    #[serde(default)]
    pub candidates: Vec<RawImageCandidate>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawImageCandidate {
    #[serde(default)]
    pub url: Option<String>,
    #[serde(default)]
    pub width: Option<i32>,
    #[serde(default)]
    pub height: Option<i32>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawVideoVersion {
    #[serde(default)]
    pub url: Option<String>,
    #[serde(default)]
    pub width: Option<i32>,
    #[serde(default)]
    pub height: Option<i32>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawMedia {
    #[serde(default, deserialize_with = "string_from_any")]
    pub pk: String,
    #[serde(default)]
    pub id: Option<String>,
    #[serde(default)]
    pub code: Option<String>,
    #[serde(default)]
    pub media_type: Option<i32>,
    #[serde(default)]
    pub image_versions2: Option<RawImageVersions>,
    #[serde(default)]
    pub video_versions: Option<Vec<RawVideoVersion>>,
    #[serde(default)]
    pub original_width: Option<i32>,
    #[serde(default)]
    pub original_height: Option<i32>,
    #[serde(default)]
    pub width: Option<i32>,
    #[serde(default)]
    pub height: Option<i32>,
    #[serde(default)]
    pub like_count: Option<i64>,
    #[serde(default)]
    pub comment_count: Option<i64>,
    #[serde(default)]
    pub taken_at: Option<i64>,
    #[serde(default)]
    pub user: Option<RawUser>,
    #[serde(default)]
    pub caption: Option<RawCaption>,
    #[serde(default)]
    pub carousel_media: Option<Vec<RawMedia>>,
    #[serde(default)]
    pub location: Option<RawLocation>,
    #[serde(default)]
    pub has_liked: Option<bool>,
    #[serde(default, alias = "has_saved")]
    pub has_viewer_saved: Option<bool>,
    #[serde(default, deserialize_with = "opt_string_from_any")]
    pub ad_id: Option<String>,
    #[serde(default)]
    pub is_ad: Option<bool>,
    #[serde(default)]
    pub video_duration: Option<f64>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawFeedItem {
    #[serde(default)]
    pub media_or_ad: Option<RawMedia>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawTimeline {
    #[serde(default)]
    pub items: Vec<RawMedia>,
    #[serde(default)]
    pub feed_items: Vec<RawFeedItem>,
    #[serde(default, deserialize_with = "opt_string_from_any")]
    pub next_max_id: Option<String>,
    #[serde(default)]
    pub more_available: bool,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawReel {
    #[serde(default, deserialize_with = "string_from_any")]
    pub id: String,
    #[serde(default)]
    pub user: Option<RawUser>,
    #[serde(default)]
    pub seen: bool,
    #[serde(default)]
    pub reel_type: Option<String>,
    #[serde(default)]
    pub items: Vec<RawStoryItem>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawStoryItem {
    #[serde(default, deserialize_with = "string_from_any")]
    pub pk: String,
    #[serde(default)]
    pub id: Option<String>,
    #[serde(default)]
    pub media_type: Option<i32>,
    #[serde(default)]
    pub image_versions2: Option<RawImageVersions>,
    #[serde(default)]
    pub video_versions: Option<Vec<RawVideoVersion>>,
    #[serde(default)]
    pub video_duration: Option<f64>,
    #[serde(default)]
    pub taken_at: Option<i64>,
    #[serde(default)]
    pub expiring_at: Option<i64>,
    #[serde(default, deserialize_with = "opt_string_from_any")]
    pub ad_id: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawStories {
    #[serde(default)]
    pub tray: Vec<RawReel>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawComment {
    #[serde(default, deserialize_with = "string_from_any")]
    pub pk: String,
    #[serde(default)]
    pub text: Option<String>,
    #[serde(default)]
    pub created_at: Option<i64>,
    #[serde(default)]
    pub user: Option<RawUser>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawComments {
    #[serde(default)]
    pub comments: Vec<RawComment>,
    #[serde(default, deserialize_with = "opt_string_from_any")]
    pub next_max_id: Option<String>,
    #[serde(default)]
    pub has_more_comments: bool,
    #[serde(default)]
    pub has_more_headload_comments: bool,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawUserEnvelope {
    #[serde(default)]
    pub user: Option<RawUser>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawMediaInfo {
    #[serde(default)]
    pub items: Vec<RawMedia>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawSearch {
    #[serde(default)]
    pub users: Vec<RawUser>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawTwoFactorInfo {
    #[serde(default, deserialize_with = "string_from_any")]
    pub two_factor_identifier: String,
    #[serde(default)]
    pub username: Option<String>,
    #[serde(default)]
    pub message: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawLogin {
    #[serde(default)]
    pub two_factor_required: Option<bool>,
    #[serde(default)]
    pub two_factor_info: Option<RawTwoFactorInfo>,
    #[serde(default)]
    pub logged_in_user: Option<RawUser>,
    #[serde(default)]
    pub username: Option<String>,
    #[serde(default)]
    pub message: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawCommentEnvelope {
    #[serde(default)]
    pub comment: Option<RawComment>,
}
