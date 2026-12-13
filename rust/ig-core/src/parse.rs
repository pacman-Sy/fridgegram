//! Pure API payload -> surface model conversion. This is where the
//! FeurStagram-style de-addiction happens: sponsored units and suggested feed
//! items never survive into the app; suggested story reels are dropped; the
//! rest is normalized into shapes the Android shell can render directly.

use serde::de::DeserializeOwned;
use serde_json::Value;
use std::collections::HashSet;

use crate::error::{Error, Result};
use crate::models::*;
use crate::raw::*;
use crate::settings::Settings;

fn parse<T: DeserializeOwned>(value: Value, what: &str) -> Result<T> {
    serde_json::from_value(value).map_err(|e| Error::Parse(format!("{what}: {e}")))
}

fn clean(value: Option<String>) -> Option<String> {
    value
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

fn first_image(raw: &RawMedia) -> Option<String> {
    raw.image_versions2.as_ref().and_then(|versions| {
        versions
            .candidates
            .iter()
            .find_map(|c| clean(c.url.clone()))
    })
}

fn image_dims(raw: &RawMedia) -> (Option<i32>, Option<i32>) {
    raw.image_versions2
        .as_ref()
        .and_then(|v| v.candidates.first())
        .map(|c| (c.width, c.height))
        .unwrap_or((None, None))
}

fn first_video(raw: &RawMedia) -> Option<String> {
    raw.video_versions
        .as_ref()
        .and_then(|versions| versions.iter().find_map(|v| clean(v.url.clone())))
}

fn is_ad(raw: &RawMedia) -> bool {
    raw.is_ad.unwrap_or(false)
        || raw
            .ad_id
            .as_deref()
            .map(|s| !s.trim().is_empty())
            .unwrap_or(false)
}

pub fn user_summary(raw: &RawUser) -> UserSummary {
    UserSummary {
        id: raw.pk.trim().to_string(),
        username: raw.username.clone().unwrap_or_default(),
        full_name: raw.full_name.clone().unwrap_or_default(),
        profile_pic_url: raw
            .profile_pic_url
            .clone()
            .or_else(|| raw.profile_pic_url_hd.clone())
            .unwrap_or_default(),
        is_verified: raw.is_verified.unwrap_or(false),
    }
}

pub fn media_from_raw(raw: RawMedia) -> Option<Media> {
    let mut id = raw.pk.trim().to_string();
    if id.is_empty() {
        id = raw
            .id
            .as_deref()
            .and_then(|value| value.split('_').next())
            .unwrap_or_default()
            .to_string();
    }
    if id.is_empty() {
        return None;
    }

    let (dims_w, dims_h) = image_dims(&raw);
    let image_url = first_image(&raw);
    let video_url = first_video(&raw);
    let carousel: Vec<Media> = raw
        .carousel_media
        .clone()
        .unwrap_or_default()
        .into_iter()
        .filter_map(media_from_raw)
        .collect();

    let image_url = image_url.or_else(|| carousel.first().and_then(|m| m.image_url.clone()));
    let video_url = video_url.or_else(|| carousel.first().and_then(|m| m.video_url.clone()));
    if image_url.is_none() && video_url.is_none() && carousel.is_empty() {
        return None;
    }

    let width = raw
        .original_width
        .or(raw.width)
        .or(dims_w)
        .unwrap_or(0)
        .max(0);
    let height = raw
        .original_height
        .or(raw.height)
        .or(dims_h)
        .unwrap_or(0)
        .max(0);
    let media_type = match raw.media_type.unwrap_or(1) {
        2 => 2,
        8 => 8,
        _ => 1,
    };
    let caption = raw
        .caption
        .and_then(|c| c.text)
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    Some(Media {
        id,
        code: raw.code.unwrap_or_default(),
        media_type,
        image_url,
        video_url,
        video_duration_ms: raw
            .video_duration
            .filter(|d| d.is_finite())
            .map(|seconds| (seconds.max(0.0) * 1000.0).round() as i64),
        width,
        height,
        caption,
        like_count: raw.like_count.unwrap_or(0).max(0),
        comment_count: raw.comment_count.unwrap_or(0).max(0),
        taken_at: raw.taken_at.unwrap_or(0).max(0),
        user: raw.user.map(|u| user_summary(&u)).unwrap_or_default(),
        carousel,
        location: raw.location.and_then(|l| clean(l.name)),
        liked: raw.has_liked.unwrap_or(false),
        saved: raw.has_viewer_saved.unwrap_or(false),
    })
}

pub fn timeline_from_value(value: Value, settings: &Settings) -> Result<FeedPage> {
    let raw: RawTimeline = parse(value, "timeline")?;
    let mut raws = raw.items;
    for entry in raw.feed_items {
        if let Some(media) = entry.media_or_ad {
            raws.push(media);
        }
    }

    let mut seen = HashSet::new();
    let mut items = Vec::new();
    for media in raws {
        if settings.hide_ads && is_ad(&media) {
            continue;
        }
        if let Some(media) = media_from_raw(media) {
            if seen.insert(media.id.clone()) {
                items.push(media);
            }
        }
    }

    let next_cursor = raw.next_max_id.filter(|c| !c.trim().is_empty());
    let more = raw.more_available && next_cursor.is_some();
    Ok(FeedPage {
        items,
        next_cursor,
        more,
    })
}

fn story_item_from_raw(raw: RawStoryItem, settings: &Settings) -> Option<StoryItem> {
    if settings.hide_ads
        && raw
            .ad_id
            .as_deref()
            .map(|s| !s.trim().is_empty())
            .unwrap_or(false)
    {
        return None;
    }
    let image_url = raw
        .image_versions2
        .as_ref()
        .and_then(|v| v.candidates.iter().find_map(|c| clean(c.url.clone())));
    let video_url = raw
        .video_versions
        .as_ref()
        .and_then(|v| v.iter().find_map(|x| clean(x.url.clone())));
    if image_url.is_none() && video_url.is_none() {
        return None;
    }
    let mut id = raw.pk.trim().to_string();
    if id.is_empty() {
        id = raw.id.unwrap_or_default();
    }
    if id.is_empty() {
        return None;
    }
    Some(StoryItem {
        id,
        image_url,
        video_url,
        duration_ms: raw
            .video_duration
            .filter(|d| d.is_finite())
            .map(|s| (s.max(0.0) * 1000.0).round() as i64)
            .unwrap_or(0),
        taken_at: raw.taken_at.unwrap_or(0).max(0),
        expiring_at: raw.expiring_at.unwrap_or(0).max(0),
    })
}

pub fn stories_from_value(value: Value, settings: &Settings) -> Result<Vec<StoryReel>> {
    let raw: RawStories = parse(value, "stories")?;
    let mut out = Vec::new();
    for reel in raw.tray {
        if settings.hide_suggestions
            && reel
                .reel_type
                .as_deref()
                .map(|t| t.eq_ignore_ascii_case("suggested_user"))
                .unwrap_or(false)
        {
            continue;
        }
        let Some(user) = reel.user.as_ref().map(user_summary) else {
            continue;
        };
        let items: Vec<StoryItem> = reel
            .items
            .into_iter()
            .filter_map(|item| story_item_from_raw(item, settings))
            .collect();
        if items.is_empty() {
            continue;
        }
        let id = if reel.id.trim().is_empty() {
            user.id.clone()
        } else {
            reel.id.trim().to_string()
        };
        out.push(StoryReel {
            id,
            user,
            seen: reel.seen,
            items,
        });
    }
    Ok(out)
}

pub fn profile_from_raw(raw: RawUser) -> Profile {
    let is_following = raw
        .friendship_status
        .as_ref()
        .and_then(|status| status.following)
        .or(raw.is_follow)
        .unwrap_or(false);
    let user = user_summary(&raw);
    Profile {
        user,
        biography: raw.biography.unwrap_or_default(),
        media_count: raw.media_count.unwrap_or(0).max(0),
        follower_count: raw.follower_count.unwrap_or(0).max(0),
        following_count: raw.following_count.unwrap_or(0).max(0),
        is_private: raw.is_private.unwrap_or(false),
        is_following,
        external_url: clean(raw.external_url),
    }
}

pub fn profile_from_value(value: Value) -> Result<Profile> {
    let raw: RawUserEnvelope = parse(value, "profile")?;
    let user = raw.user.ok_or_else(|| Error::NotFound("user".into()))?;
    Ok(profile_from_raw(user))
}

pub fn current_user_from_value(value: Value) -> Result<UserSummary> {
    let raw: RawUserEnvelope = parse(value, "current user")?;
    let user = raw
        .user
        .ok_or_else(|| Error::NotFound("current user".into()))?;
    Ok(user_summary(&user))
}

pub fn users_from_search(value: Value) -> Result<Vec<UserSummary>> {
    let raw: RawSearch = parse(value, "user search")?;
    let mut seen = HashSet::new();
    let mut users = Vec::new();
    for user in raw.users {
        if user.pk.trim().is_empty() {
            continue;
        }
        let summary = user_summary(&user);
        if summary.id.is_empty() || !seen.insert(summary.id.clone()) {
            continue;
        }
        users.push(summary);
    }
    Ok(UsersResponse { users }.users)
}

pub fn comments_from_value(value: Value) -> Result<CommentsPage> {
    let raw: RawComments = parse(value, "comments")?;
    let comments = raw
        .comments
        .into_iter()
        .filter_map(|comment| {
            let id = comment.pk.trim().to_string();
            if id.is_empty() {
                return None;
            }
            Some(Comment {
                id,
                text: comment.text.unwrap_or_default(),
                created_at: comment.created_at.unwrap_or(0).max(0),
                user: comment.user.map(|u| user_summary(&u)).unwrap_or_default(),
            })
        })
        .collect();
    let next_cursor = raw.next_max_id.filter(|c| !c.trim().is_empty());
    let more = (raw.has_more_comments || raw.has_more_headload_comments) && next_cursor.is_some();
    Ok(CommentsPage {
        comments,
        next_cursor,
        more,
    })
}

pub fn posted_comment_from_value(value: Value) -> Result<Comment> {
    let raw: RawCommentEnvelope = parse(value, "posted comment")?;
    let comment = raw
        .comment
        .ok_or_else(|| Error::Parse("posted comment missing comment object".into()))?;
    let id = comment.pk.trim().to_string();
    if id.is_empty() {
        return Err(Error::Parse("posted comment missing id".into()));
    }
    Ok(Comment {
        id,
        text: comment.text.unwrap_or_default(),
        created_at: comment.created_at.unwrap_or_else(crate::util::now_secs),
        user: comment.user.map(|u| user_summary(&u)).unwrap_or_default(),
    })
}

pub fn media_from_value(value: Value) -> Result<Media> {
    let raw: RawMediaInfo = parse(value, "media info")?;
    raw.items
        .into_iter()
        .next()
        .and_then(media_from_raw)
        .ok_or_else(|| Error::NotFound("media".into()))
}

pub fn login_from_value(value: Value) -> Result<LoginResponse> {
    let raw: RawLogin = parse(value, "login")?;
    if raw.two_factor_required.unwrap_or(false) {
        let info = raw
            .two_factor_info
            .ok_or_else(|| Error::Parse("two-factor required without info".into()))?;
        return Ok(LoginResponse {
            two_factor_required: true,
            user: None,
            identifier: Some(info.two_factor_identifier),
            username: info.username.or(raw.username),
            message: info.message.or(raw.message),
        });
    }
    let user = raw
        .logged_in_user
        .ok_or_else(|| Error::Parse("login response missing logged_in_user".into()))?;
    Ok(LoginResponse {
        two_factor_required: false,
        user: Some(user_summary(&user)),
        identifier: None,
        username: raw.username,
        message: raw.message,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn timeline_fixture() -> Value {
        serde_json::json!({
            "items": [
                {
                    "pk": "111",
                    "code": "aaa",
                    "media_type": 1,
                    "image_versions2": {"candidates": [{"url": "https://cdn/1.jpg", "width": 1080, "height": 1080}]},
                    "like_count": 12,
                    "comment_count": 3,
                    "taken_at": 1700000000,
                    "user": {"pk": "42", "username": "olivia", "full_name": "Olivia", "is_verified": true}
                },
                {
                    "pk": "222",
                    "ad_id": "sponsored-1",
                    "image_versions2": {"candidates": [{"url": "https://cdn/ad.jpg"}]},
                    "user": {"pk": "9", "username": "adaccount"}
                }
            ],
            "feed_items": [
                {"media_or_ad": {
                    "pk": "333",
                    "media_type": 2,
                    "image_versions2": {"candidates": [{"url": "https://cdn/3.jpg"}]},
                    "video_versions": [{"url": "https://cdn/3.mp4"}],
                    "video_duration": 4.5,
                    "user": {"pk": "7", "username": "chef"}
                }},
                {"suggested_users": {"suggestions": []}}
            ],
            "next_max_id": "cursor-2",
            "more_available": true
        })
    }

    #[test]
    fn timeline_filters_ads_and_normalizes_media() {
        let page = timeline_from_value(timeline_fixture(), &Settings::default()).unwrap();
        assert_eq!(page.items.len(), 2);
        assert_eq!(page.items[0].id, "111");
        assert_eq!(page.items[0].user.username, "olivia");
        assert!(page.items[0].user.is_verified);
        assert_eq!(page.items[1].id, "333");
        assert_eq!(
            page.items[1].video_url.as_deref(),
            Some("https://cdn/3.mp4")
        );
        assert_eq!(page.items[1].video_duration_ms, Some(4500));
        assert_eq!(page.next_cursor.as_deref(), Some("cursor-2"));
        assert!(page.more);
    }

    #[test]
    fn timeline_can_keep_ads_when_toggle_is_off() {
        let settings = Settings {
            hide_ads: false,
            ..Settings::default()
        };
        let page = timeline_from_value(timeline_fixture(), &settings).unwrap();
        assert_eq!(page.items.len(), 3);
        assert!(page.items.iter().any(|m| m.id == "222"));
    }

    #[test]
    fn stories_drop_suggested_reels() {
        let fixture = serde_json::json!({
            "tray": [
                {
                    "id": 42,
                    "reel_type": "user",
                    "user": {"pk": "42", "username": "olivia"},
                    "items": [{"pk": 900, "image_versions2": {"candidates": [{"url": "https://cdn/story.jpg"}]}}]
                },
                {
                    "id": 43,
                    "reel_type": "suggested_user",
                    "user": {"pk": "43", "username": "suggestion"},
                    "items": [{"pk": 901, "image_versions2": {"candidates": [{"url": "https://cdn/s.jpg"}]}}]
                }
            ]
        });
        let reels = stories_from_value(fixture, &Settings::default()).unwrap();
        assert_eq!(reels.len(), 1);
        assert_eq!(reels[0].user.username, "olivia");
        assert_eq!(reels[0].items.len(), 1);
    }

    #[test]
    fn parses_two_factor_login() {
        let value = serde_json::json!({
            "two_factor_required": true,
            "two_factor_info": {"two_factor_identifier": "tid-1", "username": "olivia"},
            "logged_in_user": null
        });
        let response = login_from_value(value).unwrap();
        assert!(response.two_factor_required);
        assert_eq!(response.identifier.as_deref(), Some("tid-1"));
        assert_eq!(response.username.as_deref(), Some("olivia"));
        assert!(response.user.is_none());
    }

    #[test]
    fn profile_reads_friendship_following() {
        let value = serde_json::json!({"user": {
            "pk": "42", "username": "olivia", "media_count": 9,
            "follower_count": 100, "following_count": 2, "is_private": true,
            "friendship_status": {"following": true}
        }});
        let profile = profile_from_value(value).unwrap();
        assert!(profile.is_following);
        assert!(profile.is_private);
        assert_eq!(profile.follower_count, 100);
    }
}
