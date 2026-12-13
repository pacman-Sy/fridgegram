//! JNI surface consumed by `com.ollie.fridgegram.core.NativeCore`.
//!
//! Every call returns the same JSON envelope:
//!
//! ```json
//! {"ok":true,"data": <payload>}
//! {"ok":false,"error":{"kind":"auth","message":"...","status":401}}
//! ```
//!
//! The Kotlin side never links against Rust types; it only sees strings and
//! byte arrays. Panics are caught at the boundary and reported as `internal`
//! errors instead of unwinding into the JVM.

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Arc;

use ig_core::{Engine, Error};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jint, jlong, jstring, JNI_FALSE};
use jni::JNIEnv;
use serde_json::{json, Value};

const MAX_IMAGE_PX: jint = 2048;

/// Opaque `Arc<Engine>` handed to Kotlin as a `jlong`.
fn engine_from(handle: jlong) -> Result<Arc<Engine>, Error> {
    if handle == 0 {
        return Err(Error::Invalid("engine handle is not initialised".into()));
    }
    // SAFETY: the pointer comes from `create_engine` and is only freed in
    // `destroy_engine`. Kotlin owns the lifecycle and serialises calls.
    let engine = unsafe { &*(handle as *const Arc<Engine>) };
    Ok(Arc::clone(engine))
}

fn ok_envelope(data: Value) -> String {
    json!({"ok": true, "data": data}).to_string()
}

fn error_envelope(error: &Error) -> String {
    json!({
        "ok": false,
        "error": {
            "kind": error.kind(),
            "message": error.to_string(),
            "status": error.status(),
        }
    })
    .to_string()
}

fn arg_str(args: &Value, key: &str) -> Result<String, Error> {
    args.get(key)
        .and_then(Value::as_str)
        .map(str::to_string)
        .ok_or_else(|| Error::Invalid(format!("missing argument `{key}`")))
}

fn opt_str(args: &Value, key: &str) -> Option<String> {
    args.get(key)
        .and_then(Value::as_str)
        .map(str::to_string)
        .filter(|value| !value.trim().is_empty())
}

fn arg_bool(args: &Value, key: &str) -> Result<bool, Error> {
    args.get(key)
        .and_then(Value::as_bool)
        .ok_or_else(|| Error::Invalid(format!("missing argument `{key}`")))
}

fn arg_u32(args: &Value, key: &str, fallback: u32) -> u32 {
    args.get(key)
        .and_then(Value::as_u64)
        .map(|value| value.min(u32::MAX as u64) as u32)
        .unwrap_or(fallback)
}

fn string_list(args: &Value, key: &str) -> Vec<String> {
    args.get(key)
        .and_then(Value::as_array)
        .map(|items| {
            items
                .iter()
                .filter_map(Value::as_str)
                .map(str::to_string)
                .collect()
        })
        .unwrap_or_default()
}

fn dispatch(engine: &Engine, method: &str, args: &Value) -> Result<Value, Error> {
    match method {
        "version" => Ok(json!({
            "core": ig_core::CORE_VERSION,
            "api": ig_core::API_FLAVOR,
        })),
        "login" => {
            let username = arg_str(args, "username")?;
            let password = arg_str(args, "password")?;
            let response = engine.login(&username, &password)?;
            serde_json::to_value(response).map_err(Into::into)
        }
        "verifyTwoFactor" => {
            let code = arg_str(args, "code")?;
            let response = engine.verify_two_factor(&code)?;
            serde_json::to_value(response).map_err(Into::into)
        }
        "loginWithSession" => {
            let raw = arg_str(args, "sessionId")?;
            let session = engine.login_with_session(&raw)?;
            serde_json::to_value(session).map_err(Into::into)
        }
        "refreshSession" => serde_json::to_value(engine.refresh_session()?).map_err(Into::into),
        "session" => serde_json::to_value(engine.session()).map_err(Into::into),
        "logout" => {
            engine.logout()?;
            Ok(json!({"signedOut": true}))
        }
        "timeline" => {
            let cursor = opt_str(args, "cursor");
            let limit = arg_u32(args, "limit", 12);
            let page = engine.timeline(cursor.as_deref(), limit)?;
            serde_json::to_value(page).map_err(Into::into)
        }
        "stories" => serde_json::to_value(engine.stories()?).map_err(Into::into),
        "media" => {
            let media_id = arg_str(args, "mediaId")?;
            serde_json::to_value(engine.media(&media_id)?).map_err(Into::into)
        }
        "comments" => {
            let media_id = arg_str(args, "mediaId")?;
            let cursor = opt_str(args, "cursor");
            let page = engine.comments(&media_id, cursor.as_deref())?;
            serde_json::to_value(page).map_err(Into::into)
        }
        "postComment" => {
            let media_id = arg_str(args, "mediaId")?;
            let text = arg_str(args, "text")?;
            serde_json::to_value(engine.post_comment(&media_id, &text)?).map_err(Into::into)
        }
        "like" => {
            let media_id = arg_str(args, "mediaId")?;
            let liked = arg_bool(args, "liked")?;
            serde_json::to_value(engine.set_like(&media_id, liked)?).map_err(Into::into)
        }
        "save" => {
            let media_id = arg_str(args, "mediaId")?;
            let saved = arg_bool(args, "saved")?;
            serde_json::to_value(engine.set_save(&media_id, saved)?).map_err(Into::into)
        }
        "profile" => {
            let username = arg_str(args, "username")?;
            serde_json::to_value(engine.profile(&username)?).map_err(Into::into)
        }
        "userFeed" => {
            let user_id = arg_str(args, "userId")?;
            let cursor = opt_str(args, "cursor");
            let limit = arg_u32(args, "limit", 12);
            let page = engine.user_feed(&user_id, cursor.as_deref(), limit)?;
            serde_json::to_value(page).map_err(Into::into)
        }
        "follow" => {
            let user_id = arg_str(args, "userId")?;
            let following = arg_bool(args, "following")?;
            serde_json::to_value(engine.set_follow(&user_id, following)?).map_err(Into::into)
        }
        "search" => {
            let query = arg_str(args, "query")?;
            serde_json::to_value(engine.search_users(&query)?).map_err(Into::into)
        }
        "storySeen" => {
            let reel_id = arg_str(args, "reelId")?;
            let item_ids = string_list(args, "itemIds");
            serde_json::to_value(engine.mark_story_seen(&reel_id, &item_ids)?).map_err(Into::into)
        }
        "settings" => serde_json::to_value(engine.settings()).map_err(Into::into),
        "updateSettings" => {
            let value = args
                .get("settings")
                .cloned()
                .ok_or_else(|| Error::Invalid("missing argument `settings`".into()))?;
            let settings: ig_core::Settings = serde_json::from_value(value)?;
            serde_json::to_value(engine.update_settings(settings)?).map_err(Into::into)
        }
        other => Err(Error::Invalid(format!("unknown method `{other}`"))),
    }
}

fn run_call(engine: &Engine, method: &str, args: &Value) -> String {
    match catch_unwind(AssertUnwindSafe(|| dispatch(engine, method, args))) {
        Ok(Ok(data)) => ok_envelope(data),
        Ok(Err(error)) => error_envelope(&error),
        Err(payload) => {
            let message = payload
                .downcast_ref::<&str>()
                .map(|s| s.to_string())
                .or_else(|| payload.downcast_ref::<String>().cloned())
                .unwrap_or_else(|| "native panic".into());
            error_envelope(&Error::Internal(message))
        }
    }
}

fn to_jstring(env: &mut JNIEnv<'_>, value: String) -> jstring {
    match env.new_string(value) {
        Ok(text) => text.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Allocate the engine. Returns 0 on failure; the Kotlin client treats a zero
/// handle as a fatal initialisation error and reports it through logs.
#[no_mangle]
pub extern "system" fn Java_com_ollie_fridgegram_core_NativeCore_nativeCreateEngine(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    files_dir: JString<'_>,
    cache_dir: JString<'_>,
) -> jlong {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jlong, Error> {
        let files_dir: String = env
            .get_string(&files_dir)
            .map_err(|error| Error::Internal(error.to_string()))?
            .into();
        let cache_dir: String = env
            .get_string(&cache_dir)
            .map_err(|error| Error::Internal(error.to_string()))?
            .into();
        let engine = Engine::new(files_dir, cache_dir)?;
        let handle = Box::into_raw(Box::new(Arc::new(engine)));
        Ok(handle as jlong)
    }));
    match result {
        Ok(Ok(handle)) => handle,
        _ => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ollie_fridgegram_core_NativeCore_nativeDestroyEngine(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: paired with `Box::into_raw` in `create_engine`; Kotlin calls
        // destroy exactly once when the process-level client is closed.
        unsafe {
            drop(Box::from_raw(handle as *mut Arc<Engine>));
        }
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_ollie_fridgegram_core_NativeCore_nativeCall(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
    method: JString<'_>,
    args_json: JString<'_>,
) -> jstring {
    let outcome = catch_unwind(AssertUnwindSafe(|| -> String {
        let method: String = match env.get_string(&method) {
            Ok(value) => value.into(),
            Err(error) => return error_envelope(&Error::Internal(error.to_string())),
        };
        let raw_args: String = match env.get_string(&args_json) {
            Ok(value) => value.into(),
            Err(error) => return error_envelope(&Error::Internal(error.to_string())),
        };
        let args: Value = if raw_args.trim().is_empty() {
            json!({})
        } else {
            match serde_json::from_str(&raw_args) {
                Ok(value) => value,
                Err(error) => {
                    return error_envelope(&Error::Invalid(format!("arguments: {error}")))
                }
            }
        };
        let engine = match engine_from(handle) {
            Ok(engine) => engine,
            Err(error) => return error_envelope(&error),
        };
        run_call(&engine, &method, &args)
    }));
    let payload =
        outcome.unwrap_or_else(|_| error_envelope(&Error::Internal("native panic".into())));
    to_jstring(&mut env, payload)
}

#[no_mangle]
pub extern "system" fn Java_com_ollie_fridgegram_core_NativeCore_nativeFetchImage(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
    url: JString<'_>,
    max_px: jint,
) -> jbyteArray {
    let outcome = catch_unwind(AssertUnwindSafe(|| -> Result<Vec<u8>, Error> {
        let url: String = env
            .get_string(&url)
            .map_err(|error| Error::Internal(error.to_string()))?
            .into();
        let engine = engine_from(handle)?;
        let px = max_px.clamp(64, MAX_IMAGE_PX) as u32;
        engine.fetch_image(&url, px)
    }));

    let bytes = match outcome {
        Ok(Ok(bytes)) => bytes,
        _ => return std::ptr::null_mut(),
    };
    match env.byte_array_from_slice(&bytes) {
        Ok(array) => array.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Cheap liveness probe for the Kotlin side; returns JNI_TRUE when the bridge
/// is loaded and callable.
#[no_mangle]
pub extern "system" fn Java_com_ollie_fridgegram_core_NativeCore_nativePing(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jboolean {
    if std::mem::size_of::<Engine>() > 0 {
        jni::sys::JNI_TRUE
    } else {
        JNI_FALSE
    }
}

// Keep the unused-import lint quiet on hosts where JByteArray is only needed
// by generated docs.
#[allow(dead_code)]
fn _assert_byte_array_type(_: JByteArray<'_>) {}
