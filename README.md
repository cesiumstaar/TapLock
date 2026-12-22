# TapLock

A free Android app blocker that locks your distracting apps until you physically tap an NFC tag or scan a QR code. It's inspired by the iOS app [Foqos](https://github.com/awaseem/foqos), rebuilt natively for Android.

No account, no ads, no tracking. Everything stays on the phone.

## Features

| | |
|---|---|
| **Profiles** | Sets of apps (and websites) to block, e.g. Work, Study, Bedtime |
| **Allow mode** | Block *everything* except a few apps (phone, keyboard, launcher and Settings always work) |
| **Website blocking** | Chrome, Firefox, Edge, Brave, Samsung Internet, Opera, DuckDuckGo, Vivaldi. Subdomains included. The blocked tab is sent to the new tab page (a blank page in Firefox, Samsung Internet, Opera and DuckDuckGo), so the browser stays usable |
| **Private browsing** | Optionally close incognito/private tabs in Chrome, Brave, Edge, Vivaldi and Firefox while a profile is on (uses notification access to press the browser's own "close private tabs" notification) |
| **Unlock methods** | NFC tag · QR code/barcode · either one · Stop button · no early unlock |
| **Override keys** | Per-profile or universal tags/codes. Scanning one gives 5 minutes to turn off or edit profiles, ignoring the unlock method, window and timer. They can't be added while the profile (or, for universal keys, any profile) is on |
| **NFC tags** | Pair any tag (NTAG213/215/216 etc.). TapLock can write its link to the tag so tapping it works even when the app is closed |
| **QR codes** | Generate a code in the app and print it, or pair any existing QR code/barcode. Codes also work from the phone's own camera app |
| **Timers** | Sessions can end by themselves after a set time |
| **Schedules** | A profile turns itself on automatically (days + hours, overnight supported) |
| **Unlock window** | Optional: your tag/code only works during set hours. Outside them the block holds |
| **Breaks** | A break allowance per session, used all at once or split up |
| **Temporary opens** | e.g. open a blocked app 3 × 5 minutes per session |
| **Block notice** | The block screen fades in over the app right away, with a short silent "TapLock blocked Instagram" pop-up, so a block never looks like a crash |
| **Strict mode** | While a session runs, the Settings screens that could turn TapLock off or uninstall it are blocked |
| **Emergency unblock** | 3 per period (1–8 weeks) for when you lose the tag |
| **Urge tracker** | Counts every blocked attempt to open an app or site, per app, profile and day. Daily tiers by total urges (👑 Unbothered 0, 🔒 Locked In 1–5, 👀 Lowkey Tempted 6–10, 🫠 Slipping 11–20, 😩 Down Bad 21–50, 💀 Cooked 51+; the ranges can be changed in Settings), streaks, a 7-day chart, a 6-week trend and this week vs last |
| **Focus history** | Focus time today and over 7 days, plus your streak and past sessions |
| **Look** | Calm palette, System/Light/Dark theme, swipeable Home · Stats · Settings tabs |

While a profile is running you can only add to it (more apps or websites, private browsing on); removing anything waits until it's off or you scan an override key.

## How blocking works on Android

iOS has Apple's Screen Time API. Android has nothing equivalent for third-party apps, so TapLock does what other Android blockers do: it uses an **Accessibility service** to see which app is in front. When that app is blocked, it sends you to the home screen and shows a full-screen block page.

For website blocking it reads the address bar of the supported browsers. In strict mode it also checks whether the Settings screen in front mentions TapLock.

## Build

Requirements: JDK 17 and the Android SDK (platform 36). `local.properties` points to the SDK.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17   # Homebrew JDK on this Mac
./gradlew :app:assembleDebug       # → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest   # core-logic unit tests
```

Or open the folder in Android Studio.

## Install the APK on your phone

1. Copy `app-debug.apk` to the phone and open it, allowing "install unknown apps" when asked.
   Or, over USB with debugging on: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Open TapLock and tap **Open Accessibility settings**. Under *Installed apps* or *Downloaded apps*, pick TapLock and turn it on.
   - **Android 13+ sideloaded apps:** Android may show "Restricted setting". To allow it, go to *Settings → Apps → TapLock → ⋮ (top right) → Allow restricted settings*, then turn the service on again.
3. Allow notifications, so you can see what's on.
4. Create a profile, pick apps, choose **NFC tag**, tap **Pair NFC tag**, and hold a tag to the back of the phone.

The debug build installs as `app.taplock.debug`. That lets it sit next to a future release build.

## Project layout

```
app/src/main/java/app/taplock/
  data/      Models (profiles, sessions, keys, schedules) + JSON Repository
  core/      Engine (all rules, pure Kotlin + unit-tested), TimeWindows, Actions, AppCatalog
  service/   BlockerService (Accessibility), Notifications
  nfc/       Reading/writing tags, routing scans
  ui/        MainActivity, BlockActivity, Compose screens
```

## Before publishing to Google Play

- **Accessibility declaration:** Play lets non-accessibility apps use the Accessibility API only with an in-app prominent disclosure (the Home screen card) and the *Accessibility API* declaration in Play Console, including a short video of the feature.
- **Signing:** create an upload keystore and a `release` signing config. `./gradlew bundleRelease` builds the AAB that Play wants.
- **Target SDK:** currently 36 (Android 16).
- Pick a final name and icon, and write a privacy policy. It can simply say "no data collected".
