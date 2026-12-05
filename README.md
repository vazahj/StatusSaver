# Status Saver

A small Android app that saves the WhatsApp and WhatsApp Business statuses you've viewed
(images and videos) to `Downloads/StatusSaver`: you pick which ones, and browse them in-app.

## Features
- **Choose Statuses to Save**: a picker grid of the statuses on the phone; tick the ones to keep (tap to preview
  full-screen) and tap Save. Ones already saved (even if renamed) are marked and can't be picked again.
- **Saved grid**: thumbnails, newest first, with a badge on videos.
- **Full-screen viewer**: swipe between statuses; pinch/double-tap zoom for images, play/pause/seek for videos.
- **Actions**: share, rename, info, delete, open in another app.
- **Multi-select**: long-press to select several, then share or delete them together.
- **About** (ⓘ on the main screen): developer details, user guidelines, privacy policy and open-source licences.

## Policies
- [Privacy policy](PRIVACY.md): the app collects no data and has no Internet permission.
- [User guidelines](GUIDELINES.md): how to use the app, responsible use, troubleshooting.

The same texts are shown in the app (`app/src/main/res/values/docs.xml`); keep both in sync.

## How it reads statuses
| Android | Reading WhatsApp's `.Statuses` folder | Saving |
|---|---|---|
| 11+ | Storage Access Framework, one-time grant on `Android/media` (persisted) | MediaStore → `Download/StatusSaver` |
| 10 | Direct file access (`requestLegacyExternalStorage`) | MediaStore |
| 7–9 | Direct file access | File + MediaScanner |

No `MANAGE_EXTERNAL_STORAGE`, no `READ_MEDIA_*`, no `INTERNET` permission.

## Build
- Android Studio (AGP 9.5, Kotlin built in), JDK 17+ (Android Studio's bundled JBR works).
- `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`
- minSdk 24, targetSdk 36, compileSdk 37. Package: `com.himanshuvaza.statussaver`.
- Release (Play): `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`.
  Signing reads `keystore.properties` at the project root (not committed):
  ```
  storeFile=C:/path/to/upload-keystore.jks
  storePassword=...
  keyAlias=upload
  keyPassword=...
  ```

Dependencies: AndroidX (core, appcompat, lifecycle, recyclerview, viewpager2) and Material Components, all Apache-2.0.
Icons are from Google's Material Icons (Apache-2.0).

## Known limitations
- Only statuses you've opened in WhatsApp exist on the phone, and WhatsApp removes them after ~24 h.
- WhatsApp has moved its storage folder before; paths live in `StatusSources.STATUS_DIRS`.
- After reinstalling, Android 11+ hides files saved by the previous install from the in-app grid.
- Google Play is strict about status-saver apps: no WhatsApp name/logo in the title or icon; keep the "not affiliated" disclaimer.

## Developer
**Himanshu Vaza**
Website: [himanshuvaza.com](https://himanshuvaza.com)
Email: [hello@himanshuvaza.com](mailto:hello@himanshuvaza.com)

*Not affiliated with WhatsApp or Meta.*
