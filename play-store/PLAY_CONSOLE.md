# Play Console: what to enter for Status Saver

Store listing text lives in `fastlane/metadata/android/en-US/` (copy-paste each file):

| Field | File | Limit |
|---|---|---|
| App name | `title.txt` | 30 |
| Short description | `short_description.txt` | 80 |
| Full description | `full_description.txt` | 4000 |
| Release notes (v1.0, versionCode 1) | `changelogs/1.txt` | 500 |

## App details
- **App or game:** App · **Free or paid:** Free (cannot be changed to paid later)
- **Category:** Tools
- **Contact email:** hello@himanshuvaza.com
- **Website:** https://himanshuvaza.com
- **Privacy policy URL:** https://github.com/vazahj/StatusSaver/blob/main/PRIVACY.md

## App content (Policy › App content)
**Privacy policy:** the URL above.

**Ads:** No, my app does not contain ads.

**App access:** "All or some functionality is restricted" → add instructions:
> No login is needed. To see the app working: install WhatsApp (or WhatsApp Business) on the device, view at least one status, then open Status Saver and tap "Download All Statuses". On Android 11+, tap Continue and then "Use this folder" → "Allow" on the Android/media folder. Saved items appear in the grid; tap one to open the viewer.

**Content rating** (IARC questionnaire): category *Utility, Productivity, Communication or Other*.
- Violence, sexuality, language, controlled substances, gambling: **No** to all.
- Users can interact or exchange content with other users *within the app*: **No** (sharing only hands a file to another app the user picks).
- Shares user location: **No** · Digital purchases: **No** · Unrestricted internet access: **No** (no Internet permission).
- Expected rating: Everyone / PEGI 3.

**Target audience:** 13–15, 16–17, 18 and over (not under 13; the privacy policy says the app isn't intended for children). Not designed to appeal to children.

**Data safety:**
- Does your app collect or share any of the required user data types? **No.**
- Result: "No data collected" and "No data shared with third parties".
- Why this is true: the app has no Internet permission, no SDKs, no analytics. Files leave only via the Android share sheet when the user taps Share (user-initiated transfers to another app are not "sharing" under Play's definition).

**Advertising ID:** No (the app doesn't use it; the release manifest has no `AD_ID` permission).

**Government / financial / health / news app:** No to all.

**Sensitive permissions:** none. The release build declares only `READ_EXTERNAL_STORAGE` (maxSdk 29) and `WRITE_EXTERNAL_STORAGE` (maxSdk 28). No `MANAGE_EXTERNAL_STORAGE`, no `READ_MEDIA_*`, so no Permissions Declaration Form is needed.

## Graphics (ready in `fastlane/metadata/android/en-US/images/`)
| Asset | File | Size |
|---|---|---|
| App icon | `icon.png` | 512 × 512 (Play adds the rounded mask) |
| Feature graphic | `featureGraphic.png` | 1024 × 500 |
| Phone screenshots | `phoneScreenshots/1_en-US.png` … `6_en-US.png` | 1080 × 1920 |

Screenshots are real captures of the release build on an emulator, filled with original demo
images (no people, no real contacts' statuses) and framed with a caption:
1. Save every status in one tap (grid) · 2. View full-screen, swipe and zoom · 3. Play videos right in the app ·
4. Share or delete several at once · 5. Rename, share and see every detail · 6. Private by design (privacy policy)

To regenerate after UI changes (`play-store/tools/`):
1. `python demo_images.py <dir>` makes the demo statuses; push them to
   `/sdcard/Android/media/com.whatsapp/WhatsApp/Media/.Statuses` on the **StatusSaverShots** emulator.
2. Install the release APK there, run the app and capture 1080×2400 screenshots (`emu.py` helps: `tap-id`, `long-id`, `shot`).
3. `python compose_store_graphics.py <raw dir> fastlane/metadata/android/en-US`

Never use the WhatsApp logo, WhatsApp screenshots, or real people's statuses in store graphics.

## Release
1. Build: `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`
2. First upload: accept **Play App Signing** (Google keeps the app signing key; your upload key is `C:\Users\LENOVO\AndroidKeys\StatusSaver\upload-keystore.jks`).
3. Personal developer account created after Nov 2023: run a **Closed testing** track with **at least 12 testers for 14 days in a row** before you can apply for production.
4. Every later release: bump `versionCode` (and `versionName`) in `app/build.gradle.kts` and add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
