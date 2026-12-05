# Play Console: what to enter for Status Saver

Store listing text lives in `fastlane/metadata/android/en-US/` (copy-paste each file):

| Field | File | Limit |
|---|---|---|
| App name | `title.txt` ("Status Saver: No Ads" since versionCode 2; was "Status Saver: Save & Share") | 30 |
| Short description | `short_description.txt` | 80 |
| Full description | `full_description.txt` | 4000 |
| Release notes (v1.0, versionCode 2) | `changelogs/2.txt` | 500 |

> **Title risk (accepted on purpose):** Play's Metadata policy bans "price or promotional information" in the title,
> and "No Ads" may count. If review rejects the listing for it, fall back to "Status Saver: Save & Share" and keep
> "No ads" in the short description.

## App details
- **App or game:** App · **Free or paid:** Free (cannot be changed to paid later)
- **Category:** Tools
- **Contact email:** hello@himanshuvaza.com
- **Website:** https://himanshuvaza.com
- **Privacy policy URL:** https://github.com/vazahj/StatusSaver/blob/main/PRIVACY.md

## App content (Policy › App content)
**Privacy policy:** the URL above.

**Ads:** No, my app does not contain ads.

**Sign-in details** (formerly "App access"): "Is any part of your app restricted?" → **No** (no login, payments, codes or second device).
If a reviewer ever asks how to test, use:
> No login is needed. To see the app working: install WhatsApp (or WhatsApp Business) on the device, view at least one status, then open Status Saver and tap "Choose Statuses to Save". On Android 11+, tap Continue and then "Use this folder" → "Allow" on the Android/media folder. Tick one or more statuses and tap Save; they appear in the grid on the main screen. Tap one there to open the viewer.

**Content rating** (IARC questionnaire; completing it accepts IARC's Terms of Use): contact email hello@himanshuvaza.com, category *All other app types*.
- Ratings-relevant content in the app package: **No**.
- User content sharing (users interact or exchange content *within the app*): **No** (sharing only hands a file to another app the user picks).
- Online content: **No** (no Internet permission; it only shows files already on the phone).
- Promotion or sale of age-restricted products: **No**.
- Shares precise location · digital purchases · cash rewards/crypto/NFTs · web browser or search engine · news or educational product: **No** to all.
- Result: Everyone / PEGI 3 / USK 0 / 3+ (IARC status: Completed).

**Target audience:** 13–15, 16–17, 18 and over (not under 13; the privacy policy says the app isn't intended for children). Not designed to appeal to children.

**Data safety:**
- Does your app collect or share any of the required user data types? **No.**
- Result: "No data collected" and "No data shared with third parties".
- Why this is true: the app has no Internet permission, no SDKs, no analytics. Files leave only via the Android share sheet when the user taps Share (user-initiated transfers to another app are not "sharing" under Play's definition).

**Advertising ID:** No (the app doesn't use it; the release manifest has no `AD_ID` permission).

**Government apps:** No · **Financial features:** "My app doesn't provide any financial features" · **Health apps:** "My app does not have any health features".

**App-level trader status (EU DSA):** the developer account is registered as a trader, but for this app: **"No, my trader status does not apply to this app"** (free hobby app, no income). Play tells EEA/UK users that consumer protection laws don't apply to this app. Terms of Service URL: left blank (optional).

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

**Out of date since versionCode 2** (choose-and-save picker): screenshot 1's caption and the feature graphic
("Save statuses in one tap", old "Download All Statuses" button) need new captures that show the picker.

To regenerate after UI changes (`play-store/tools/`):
1. `python demo_images.py <dir>` makes the demo statuses; push them to
   `/sdcard/Android/media/com.whatsapp/WhatsApp/Media/.Statuses` on the **StatusSaverShots** emulator.
2. Install the release APK there, run the app and capture 1080×2400 screenshots (`emu.py` helps: `tap-id`, `long-id`, `shot`).
3. `python compose_store_graphics.py <raw dir> fastlane/metadata/android/en-US`

Never use the WhatsApp logo, WhatsApp screenshots, or real people's statuses in store graphics.

**AI asset declaration** (store listing → Review step): "Label assets as created or edited using AI", with the
feature graphic and all 6 phone screenshots labelled (the demo pictures, captions and composition were generated by
scripts written with an AI assistant). The icon is not labelled. Re-label any replacement graphics the same way.

## Release
1. Build: `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`
2. First upload: accept **Play App Signing** (Google keeps the app signing key; your upload key is `C:\Users\LENOVO\AndroidKeys\StatusSaver\upload-keystore.jks`).
3. Personal developer account created after Nov 2023: run a **Closed testing** track with **at least 12 testers for 14 days in a row** before you can apply for production.
4. Every later release: bump `versionCode` (and `versionName`) in `app/build.gradle.kts` and add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.

## Console status (5 Dec 2026, 09:40)
App "Status Saver: No Ads", package `com.himanshuvaza.statussaver`, default language en-US, App, Free. Managed publishing is ON
(approved changes only go live when you press **Publish** in Publishing overview).
- **Closed testing - Alpha:** release `2 (1.0)` (versionCode 2, status picker) published to testers on 5 Dec 2026
  09:40, full rollout, all 178 countries. Replaced `1 (1.0)` (published 4 Dec). Notes from `changelogs/2.txt`.
- **Store listing** published the same day: title "Status Saver: No Ads", new short and full description. Review
  approved them, although the listing editor still shows "app name: Should not use keywords that indicate price or
  promotion" and a "may not be promoted" notice on the short description ("ad-free").
- **Testers:** 11 opted in (email list "Status Saver Testers"); 12 needed before the 14-day clock counts.
- **Out of date:** screenshot 1 and the feature graphic still show the old "Download All Statuses" flow.

**Next:**
1. Get one more tester opted in (12+), then keep 12+ opted in for 14 days in a row.
2. Replace screenshot 1 and the feature graphic with captures of the picker (needs a device or emulator).
3. Dashboard → **Apply for production**.
