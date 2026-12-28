# S60 Launcher

A native Android launcher inspired by the Symbian S60 era (Nokia N95/N70),
built for keitai and flip phones with a physical keyboard. No touchscreen
required for anything: D-pad, OK, Back, soft keys and number shortcuts
drive the whole interface.

## Screenshots

Screenshots by [u/tesla94__](https://www.reddit.com/user/tesla94__/) on
[r/flipphones](https://www.reddit.com/r/flipphones/), running version 1.7.42
on a KYOCERA KYY31 (Android 10). Thanks!

<p>
  <img src="docs/screenshots/home.jpg" alt="Home screen" width="240">
  <img src="docs/screenshots/notifications.jpg" alt="Notifications" width="240">
  <img src="docs/screenshots/apps.jpg" alt="App menu" width="240">
  <img src="docs/screenshots/settings.jpg" alt="S60 Settings" width="240">
  <img src="docs/screenshots/about.jpg" alt="About" width="240">
</p>

Current version: **1.7.49** · Android 5.0+ (`minSdk 21`, `targetSdk 34`) ·
no native code, one universal APK · package `fr.brice.s60launcher`

## Features

- **100% keyboard-driven.** Arrows, OK, Back, Menu, configurable left/right
  soft keys (with a "learn soft keys" screen, since key codes vary between
  models), and number-key shortcuts (1–9). Every setting is reachable the
  same way. Navigation key variants from other firmwares
  (`KEYCODE_NAVIGATE_*`, Tab, page keys) are normalised, the selection
  follows an emulated mouse pointer when the firmware provides one, and
  pressing **0** on the home screen opens a key diagnostic showing
  exactly what your phone sends.
- **S60-style home screen.** Status bar (carrier, network type, battery,
  notifications), digital or analogue clock (Settings > Clock, drawn in
  the active theme's style), date, Active Standby-style favourites row,
  music panel, and configurable soft key labels.
- **App menu.** Grid (3–5 columns), alphabetical order or custom order,
  folders, favourites, per-app custom icons, and app info. Long-press OK
  (or Menu) for options, including **Uninstall…** with a launcher
  confirmation (Cancel focused by default) followed by the system one.
  System apps and the launcher itself are protected.
- **Six themes.** Frutiger Aero, Retro Desktop, Flat Design, Aqua, a
  native Android look and Cyberpunk (dark neon, angled panels, original
  artwork, no game assets). No Material You, no giant widgets, no rounded cards
  everywhere.
- **Wallpapers.** Theme-generated retro background, solid colour, gallery
  image (JPG/PNG/WebP, EXIF rotation respected) or the system wallpaper,
  with fill/fit/centre framing. Text over the wallpaper adapts
  automatically: black or white from the actual luminance, with a plaque
  on busy backgrounds, and the D-pad selection stays readable in every
  theme (WCAG contrast checked, 4.5:1 minimum).
- **Icon packs.** ADW/Nova/GO/Apex-style packs (`appfilter.xml`) with
  package-level matching, background/mask applied to unmapped icons, and a
  coverage report when you pick a pack. You can also pick any icon from
  the pack for a specific app by hand, and revert to the original icon.
- **French, English and Japanese.** Settings > Language: System,
  Français, English or 日本語, applied immediately, dates and sorting
  included.
- **Music panel.** Title, artist, album, artwork, progress, play/pause and
  track skipping via MediaSession. Needs notification access permission,
  requested from the home screen or settings.
- **Notifications.** A notifications screen plus per-app badges, from the
  same notification listener.
- **Weather.** Open-Meteo, no API key, coordinates rounded to about 1 km.
- **Gauges and quick toggles.** RAM/CPU/storage gauges, volume and
  brightness sliders, Wi-Fi/Bluetooth/airplane/data/hotspot/torch and
  friends. The whole gauges + shortcuts + toggles block can sit under the
  favourites or just above the music panel.
- **Optional sprite mascot (cat or dog).** A little grey cat or orange dog
  wanders around the home screen (Settings > Mascot). It never walks
  over the music panel or the clock, and it can be turned off.
- **Light on resources.** Designed for 1 GB of RAM: no WebView, no
  AndroidX, no third-party libraries, no permanent service, no wake locks.

## Install

1. Copy the APK to the phone and install it (allow installs from that
   source if Android asks).
2. Press Home and choose **S60 Launcher**, or use Android Settings >
   Apps > Default apps > Home. The "Default launcher" entry in S60
   Settings does the same thing.
3. For music and badges, open the music panel on the home screen and
   press OK to grant notification access.

Installing over a previous version keeps all settings.

## Build

With Gradle (Android Studio or command line):

```bash
gradle assembleDebug
```

Without Gradle, with JDK 17 + Android SDK 34 + kotlinc:

```bash
./build-apk.sh
```

## Honest limitations

- Developed and tested on a Sharp A207SH (Android 10, 1 GB RAM), and
  confirmed working on a Sharp running Android 5.1. Other keitai models
  are untested, soft key codes especially — feedback with your exact
  model and a photo of the key diagnostic (key **0** on the home
  screen) is very welcome.
- Kyocera: the D-pad was first reported inoperative on a KYF42 and is
  now confirmed working; the exact cause is unknown (key normalization
  and/or the firmware pointer mode, long-press **F3** toggles it). If it
  ever stops, press **0** for the key diagnostic: `MOTION` events only
  mean pointer mode, where no key events reach any app.
- No T9 search in the app menu yet.
- The network indicator shows the connection type (4G, 3G…), not signal
  strength. It needs the `READ_PHONE_STATE` permission; Settings >
  Network type asks for it, and Settings > About shows the full network
  diagnostic.
- Test builds are signed with a debug key. A future properly signed
  release will require a reinstall, so settings may not carry over that
  one time.
- Without root, Android reserves hotspot switching to system apps: the
  hotspot button opens the right settings screen instead of toggling
  directly.

## Credits and licence

- Weather data: [Open-Meteo](https://open-meteo.com), under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- Cat and dog sprites provided by the author for this project. The pixel font is
  an original creation. Icon packs you install remain their authors'
  property, under their own licences.
- Kotlin and the Android SDK are Apache 2.0; see `NOTICE.md`.
- S60 Launcher is an independent project, not affiliated with Nokia,
  Microsoft, Apple or Google.

The code is released under the **MIT licence** (Copyright © 2026 Brice);
see `LICENSE`.
