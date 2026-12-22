# TapLock

A free Android app blocker that locks your distracting apps until you physically tap an NFC tag or scan a QR code. It's inspired by the iOS app [Foqos](https://github.com/awaseem/foqos), rebuilt natively for Android.

No account, no ads, no tracking. Everything stays on the phone.

**How it works in one line:** pick the apps and websites that distract you, start a profile, and they stay blocked until you tap your NFC tag or scan your QR code. Keep the tag somewhere inconvenient (by the front door, in another room), so unlocking takes a deliberate walk.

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

iOS has Apple's Screen Time API. Android has nothing equivalent for third-party apps, so TapLock does what other Android blockers do: it uses an **Accessibility service** to see which app is in front. When that app is blocked, a full-screen block page covers it right away, with a short "TapLock blocked …" notification.

For website blocking it reads the address bar of the supported browsers. In strict mode it also checks whether the Settings screen in front mentions TapLock.

## Get started

TapLock needs Android 8.0 or newer. NFC is optional: QR codes work on any phone with a camera.

### 1. Build the APK

There's no ready-made download yet, so build it once on a computer. You need JDK 17 and the Android SDK (platform 36), or just [Android Studio](https://developer.android.com/studio), which includes both.

```bash
git clone https://github.com/cesiumstaar/TapLock.git
cd TapLock
./gradlew :app:assembleDebug       # → app/build/outputs/apk/debug/app-debug.apk
```

In Android Studio: *Open* the folder, wait for Gradle to sync, then *Build → Build APK(s)*. If Gradle can't find the SDK, create `local.properties` with `sdk.dir=/path/to/Android/sdk`.

### 2. Install it on your phone

- **Over USB:** turn on *Developer options → USB debugging*, plug the phone in and run
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- **Without a cable:** copy `app-debug.apk` to the phone, open it and allow "install unknown apps" when asked.

### 3. Turn on the blocker

1. Open TapLock and tap **Open Accessibility settings** on the Home tab.
2. Find TapLock (under *Installed apps* or *Downloaded apps*) and turn it on.
3. **"Restricted setting"?** Android 13+ does this for apps installed from a file. Go to *Settings → Apps → TapLock → ⋮ (top right) → Allow restricted settings*, then turn the service on again.
4. Allow notifications when TapLock asks. They show what's on and the "TapLock blocked …" pop-ups.

### 4. Make a profile

1. On Home, tap **New profile** and give it a name (Work, Study, Bedtime…).
2. Pick the apps to block, and add websites if you like (`youtube.com` covers all of YouTube).
3. Choose how it unlocks: **NFC tag**, **QR code**, either one, a Stop button, or no early unlock at all.
4. Pair your key:
   - **NFC:** tap **Pair NFC tag** and hold any NFC tag or sticker to the back of the phone. Cheap NTAG213/215 stickers work well.
   - **QR:** tap **Create QR code** and print it, or **Scan a code** to use any QR code or barcode you already have (a book, a cereal box).
5. Optional: a timer, a schedule, an unlock window, breaks, a few temporary opens, strict mode.

### 5. Start it

Tap **Start**. Blocked apps and sites now show the block page. To end the session, tap your tag on the back of the phone or scan your code (**Unlock in TapLock**).

### Optional extras

- **Close private tabs:** switch on *Private browsing* in a profile and allow notification access when asked. TapLock then closes incognito/private tabs in Chrome, Brave, Edge, Vivaldi and Firefox while the profile is on.
- **Override keys:** a spare tag or code (per profile, or universal in Settings) that gives you 5 minutes to turn off or edit a running profile. Keep it somewhere really hard to reach, or with a friend.
- **Urge tiers:** change the tier ranges under *Settings → Urge tiers*.

### Keep it running

- Some phones (OnePlus, Xiaomi, Samsung, Oppo, Vivo…) stop background services to save battery. Set TapLock's battery usage to **Unrestricted** (*Settings → Apps → TapLock → Battery*).
- Don't force-stop TapLock. Android switches its Accessibility service off when an app is force-stopped, and you'd have to turn it on again.

The debug build installs as `app.taplock.debug`, so it can sit next to a future release build.

## Development

```bash
./gradlew :app:testDebugUnitTest   # unit tests for the rules (Engine, urges, time windows, strict mode)
./gradlew :app:assembleDebug       # debug APK
```

All the blocking rules live in pure Kotlin in `core/Engine.kt`, so they can be tested without a phone. Add a test there when you change a rule.

## Contributing

Ideas, bug reports and pull requests are welcome. [Open an issue](https://github.com/cesiumstaar/TapLock/issues/new) to suggest something or report a bug, or fork the repo and send a pull request. Please run the unit tests first. The app's *Settings → Help make TapLock better* section links here too.

## Project layout

```
app/src/main/java/app/taplock/
  data/      Models (profiles, sessions, keys, schedules) + JSON Repository
  core/      Engine (all rules, pure Kotlin + unit-tested), TimeWindows, Actions, AppCatalog
  service/   BlockerService (Accessibility), PrivateTabsListener (notification access), Notifications
  nfc/       Reading/writing tags, routing scans
  ui/        MainActivity, BlockActivity, Compose screens
```

## Before publishing to Google Play

- **Accessibility declaration:** Play lets non-accessibility apps use the Accessibility API only with an in-app prominent disclosure (the Home screen card) and the *Accessibility API* declaration in Play Console, including a short video of the feature.
- **Signing:** create an upload keystore and a `release` signing config. `./gradlew bundleRelease` builds the AAB that Play wants.
- **Target SDK:** currently 36 (Android 16).
- Pick a final name and icon, and write a privacy policy. It can simply say "no data collected".
