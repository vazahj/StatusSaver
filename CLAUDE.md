# Status Saver (app label; project folder is WhatsAppStatusSaver)
Stack: Kotlin, XML Views + Material Components 3 (no Compose), AndroidX only. minSdk 24, targetSdk 36, compileSdk 37. Package/applicationId: com.himanshuvaza.statussaver (final; never change once on Play). AGP 9 built-in Kotlin.
Architecture: MainActivity.kt: MainActivity (UI, item actions) → StatusViewModel → StatusSources (find) + DownloadStore (save).
PickerActivity.kt: "Choose Statuses to Save" opens a grid of WhatsApp's statuses (nothing ticked by default); it returns the ticked URIs and MainActivity saves them. Tap previews in ViewerActivity (picker mode: tick + Save-this-one buttons, no share/delete).
SavedStatuses.kt: SavedStatusRepository (list/rename/delete/details of Download/StatusSaver), ThumbnailLoader (LruCache), SavedStatusAdapter (grid).
ViewerActivity.kt: full-screen pager (image zoom, video). StatusActions.kt: share/rename/info/delete shared by grid + viewer.
AboutActivity.kt: About + DocumentActivity; texts in res/values/docs.xml, mirrored in PRIVACY.md / GUIDELINES.md (keep in sync).
Renames are remembered in SharedPreferences "renamed_statuses" (current → original name) so they still show as Saved in the picker.
Reading: Android 11+ = SAF persisted tree grant on Android/media; Android 10 and below = File API + READ_EXTERNAL_STORAGE (requestLegacyExternalStorage).
Saving: Android 10+ = MediaStore.Downloads, RELATIVE_PATH Download/StatusSaver; Android 9 and below = File + MediaScanner.
Build (debug): ./gradlew assembleDebug   (JAVA_HOME = Android Studio's jbr)
Lint: ./gradlew lintDebug
Store screenshots: ./gradlew assembleDemo = "demo" build type (….statussaver.demo, reads only its own demo folder, BuildConfig.DEMO_STATUS_DIR); steps in play-store/PLAY_CONSOLE.md. Never upload it.
Release: ./gradlew bundleRelease (Play upload .aab) / assembleRelease (APK to test). Signing from keystore.properties (gitignored); always test the release APK on a phone (R8).
Edge-to-edge: every Activity calls enableEdgeToEdge() + View.padForSystemBars() (Insets.kt); ViewerActivity handles its own insets.
Conventions:
- Strings in res/values/strings.xml; no hardcoded UI text.
- No new dependencies unless strictly necessary.
Never: add INTERNET, MANAGE_EXTERNAL_STORAGE or READ_MEDIA_* permissions; add analytics/ads SDKs; change package name.
Current milestone: v1.0: choose-and-save works end to end (test on phone).
Known issues: audio/voice statuses are skipped on purpose (images + videos only).
