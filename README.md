# Fridgegram

An independent Instagram client for Android, built as a Rust core with a
Kotlin/Compose shell.

Fridgegram exists because the official app is not a feed — it is an endless
slot machine with Reels, Explore, ads and suggested accounts bolted to every
surface. This client renders the small thing instead: the people you follow,
newest first, in chronological order, with no algorithm in the middle.

Product inspiration comes from [FeurStagram](https://github.com/jean-voila/Feurstagram),
which patches the official APK to remove the same surfaces. Fridgegram is not a
fork and contains no FeurStagram code. See [NOTICE](NOTICE).

## What it does

- **Following-only feed.** The first timeline request asks Instagram for the
  chronological feed (`pagination_source=following`), not the ranked one.
- **No Reels, no Explore.** Those surfaces do not exist in this app.
- **Ads and suggestions stripped.** Sponsored units, netego units and
  suggested-account story reels are dropped in the Rust parser before they ever
  reach the UI.
- **Ghost story views.** Optional; opens stories without reporting the view.
- **Hide like counts.** Optional; removes engagement totals at the surface.
- **Global grayscale.** Optional; desaturates every image.
- **Password, in-app browser, or session-cookie auth.** The browser tab opens
  Instagram's own login page in a sandboxed `WebView` and lifts the session
  cookie automatically once it is set. Two-factor works on every path.
- **Everything client-side.** Session cookies, settings and the image cache
  stay in the app's private storage.

## Architecture

```
android/          Kotlin + Jetpack Compose shell (single activity)
rust/ig-core/     transport, models, filtering, settings, image pipeline
rust/ig-android/  JNI bridge, cdylib `ig_android`
scripts/          build + verification helpers
```

The native layer owns all Instagram communication, cookie handling, content
filtering and image decoding. Kotlin only draws. Calls cross the bridge as JSON
envelopes:

```json
{"ok":true,"data":{...}}
{"ok":false,"error":{"kind":"auth","message":"login required","status":401}}
```

Images cross as a little-endian `u32 width`, `u32 height`, then ARGB_8888
pixels; Kotlin copies the buffer straight into a bitmap.

### Signing seam

Instagram's private API signs a subset of requests and encrypts the password
field with app-version material. Both are exposed as traits in
`rust/ig-core/src/signer.rs` (`RequestSigner`, `PasswordEncryptor`). The default
build uses the documented browser password format and no request signer. If an
account or endpoint requires a newer signature, implement the trait and set it
on `ClientConfig` — no call sites change. This is also the honest boundary:
Instagram rotates this material, and no client can promise login forever
without updating it.

## Build

### Prerequisites

- Rust stable with Android targets:
  `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`
- `cargo install cargo-ndk`
- Android SDK with platform 35 and build-tools 35.0.0
- Android NDK 27.0.12077973
- JDK 17+

### One command

```bash
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
scripts/build-android.sh debug     # or: release
```

Output: `android/app/build/outputs/apk/debug/app-debug.apk`.

The script builds `ig_android` for `arm64-v8a`, `armeabi-v7a` and `x86_64`,
copies the libraries into `android/app/src/main/jniLibs/`, then runs Gradle.

### CI

Every push to `main` and every pull request builds both APKs on GitHub Actions
(`.github/workflows/android.yml`) and uploads them as the `fridgegram-apks`
artifact. Pushing a `v*` tag runs `.github/workflows/release.yml`, which builds
the same APKs and attaches them to that GitHub release. The workflows are the
canonical build; the local script stays for quick iteration.

### Install

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

The APK is signed with the debug keystore so it can be sideloaded. `minSdk`
is 26 (Android 8.0); `targetSdk` is 35. The native libraries are linked with
16 KB page alignment, so the build installs on Android 15+ devices.

### Host checks

```bash
scripts/check.sh    # fmt, clippy (deny warnings), tests
```

## Current status and honest limits

- The Rust core builds on the host and all parser/settings/cookie tests pass.
- The Android shell builds against SDK 35 / NDK 27.
- Password login depends on Instagram accepting the browser password format
  for the account. The engine first tries the mobile endpoint, then falls back
  to the web AJAX login, which is the path that survives the current
  `needs_upgrade` gate. Accounts with device verification should still use the
  `sessionid` cookie path, which is the most reliable route.
- The browser tab performs that cookie path for you: a `WebView` limited to
  `instagram.com` hosts holds the login page, and the `sessionid` it sets is
  imported without leaving the app.
- Instagram's private API is undocumented and changes. Parsing is intentionally
  tolerant (every field optional, unknown fields ignored), but a server-side
  break can still require a parser update.

## License

GPL-3.0-or-later. Not affiliated with Instagram or Meta.
