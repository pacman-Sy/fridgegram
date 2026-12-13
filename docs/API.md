# API surface

Fridgegram speaks the private Instagram mobile API through
`https://i.instagram.com/api/v1`. Nothing here is documented by Meta; the list
below is what the client actually calls and what it does with the response.

## Endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/accounts/login/` | Password login; may return `two_factor_required` |
| POST | `/accounts/two_factor_login/` | Submit the verification code |
| GET | `/accounts/current_user/` | Validate a session and fetch the current user |
| GET | `/feed/timeline/` | Home feed; first page asks for `pagination_source=following` |
| GET | `/feed/reels_tray/` | Story tray |
| POST | `/media/seen/` | Report story views (suppressed in ghost mode) |
| GET | `/media/{id}/info/` | Single media refresh |
| GET | `/media/{id}/comments/` | Comment page |
| POST | `/media/{id}/comment/` | Post a comment |
| POST | `/media/{id}/like/`, `/unlike/` | Like state |
| POST | `/media/{id}/save/`, `/unsave/` | Save state |
| GET | `/users/{username}/usernameinfo/` | Profile by username |
| GET | `/feed/user/{id}/` | A user's posts |
| POST | `/friendships/create/{id}/`, `/destroy/{id}/` | Follow / unfollow |
| GET | `/users/search/` | Account search |

## Headers

Every request carries the app identity headers (`X-IG-App-ID`, capabilities,
bandwidth hints), a pinned `User-Agent`, the cookie jar, and `X-CSRFToken` from
the `csrftoken` cookie. The user agent is account/version material: when
Instagram starts rejecting the client, update `ClientConfig::user_agent` in
`rust/ig-core/src/http.rs`.

## De-addiction paths

1. `Engine::feed_page` adds `pagination_source=following` on the first timeline
   request only. Pagination requests omit it so the server keeps walking the
   feed it already opened.
2. `parse::timeline_from_value` merges `items` and `feed_items`, then drops
   units with `ad_id` / `is_ad` (when `hide_ads`) and de-duplicates by media id.
3. `parse::stories_from_value` drops `suggested_user` reels (when
   `hide_suggestions`).
4. `Engine::mark_story_seen` returns early without a request when
   `ghost_story_views` is on.
5. `Settings::hide_like_counts` and `Settings::grayscale` are surface switches;
   Kotlin implements them, the core still returns real counts.

## Signing

Two seams live in `rust/ig-core/src/signer.rs`:

- `RequestSigner::sign(method, path, body) -> Option<Signature>` is called for
  every request; return a header name/value to attach.
- `PasswordEncryptor::encrypt(password, timestamp)` produces the
  `enc_password` form value. The default `BrowserPassword` emits
  `#PWD_INSTAGRAM_BROWSER:0:<ts>:<password>`.

Instagram rotates both the signing key and the password public key with app
releases. A production deployment should implement these traits against the
current app version and inject them in `ClientConfig`. The rest of the client
does not need to change.

## Error mapping

| Condition | `Error` kind |
|---|---|
| `login_required`, HTTP 401 | `auth` |
| `checkpoint_required` / `challenge` URL | `challenge` |
| other API failures | `api` (with status when available) |
| transport failure | `network` |
| malformed JSON / missing fields | `parse` |

Kotlin receives the same taxonomy through the JSON envelope and shows the
message in the shared notice banner.
