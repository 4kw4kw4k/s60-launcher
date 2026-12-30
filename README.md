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

Current version: **1.7.52** · Android 5.0+ (`minSdk 21`, `targetSdk 34`) ·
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
  notifications), digital, analogue or segmented LCD clock (Settings > Clock,
  drawn in the active theme's style; segments drawn in-house), date, Active Standby-style favourites row,
  music panel, and configurable soft key labels.
- **App menu.** Grid (3–5 columns), alphabetical order or custom order,
  folders, favourites, per-app custom icons, and app info. Long-press OK
  (or Menu) for options, including **Uninstall…** with a launcher
  confirmation (Cancel focused by default) followed by the system one.
  System apps and the launcher itself are protected.
- **Eight themes.** Frutiger Aero (frosted glass, Aurora ribbons),
  Retro Desktop, Flat Design, Aqua (brushed metal, blue gel selection),
  a native Android look, Cyberpunk (bright yellow, black, cyan, cut
  corners), NERV (black and alert red dominant, red hexagons, diagonal
  red and mint-green stripes, orange frames and selection) and
  Classic Nokia (blue S60 gradient, dark panels, pale selection).
  All artwork is original, no franchise assets, logos or fonts.
  No Material You, no giant widgets, no rounded cards everywhere.
- **Home calendar.** Settings > Home calendar: Off (default), instead
  of the shortcut buttons, or instead of the resource gauges. Compact
  current month, Monday first, today highlighted, left/right change
  month and OK returns to today when the calendar zone is selected.
  Dates only: no calendar permission, no personal events.
- **Day/night mode.** Settings > Day/night mode: Automatic
  (default, night 22:00–07:00, both hours adjustable), Day or
  Night. In automatic the launcher switches at the set hour
  without a manual restart; at night every theme is darkened
  coherently, the wallpaper is dimmed but kept, text stays
  readable and the window brightness is capped when it follows
  the system.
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
- **Notifications.** A notifications screen plus per-app badges that
  follow the selected theme, day and night, from the same
  notification listener.
- **Weather.** Open-Meteo, no API key, coordinates rounded to about 1 km.
- **Gauges and quick toggles.** RAM/CPU/storage gauges, volume and
  brightness sliders, Wi-Fi/Bluetooth/airplane/data/hotspot/torch and
  friends. The whole gauges + shortcuts + toggles block can sit under the
  favourites or just above the music panel.
- **Optional sprite mascot (cat or dog).** A little grey cat or orange dog
  wanders around the home screen (Settings > Mascot). It never walks
  over the music panel or the clock, and it can be turned off.
- **Text size and phone diagnostic.** Settings > Text size: Small,
  Normal (default), Large, Extra large or Manual (80–160%), applied
  everywhere, for phones where the same layout reads smaller. Settings > Phone
  diagnostic shows model, Android/API, ABI, resolution, system and
  effective density, font scale, RAM and storage, read-only, with
  share and copy for tester reports. The layout itself does not
  depend on the system DPI override: the effective density is
  recalculated from the real screen width.
- **Settings export/import.** Settings > Export settings writes a JSON
  file (preferences, wallpaper image and custom icons) to a location
  you choose; Settings > Import settings restores it after a
  confirmation. It is a plain backup, and the migration path if the
  signing key ever changes.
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

Installing over a previous version signed with the same key keeps all
settings.

### Signing key

The public 1.7.52 APK is signed with the project's usual test key, so
it installs over previous test builds and keeps all settings. That key
is a debug key: it does not prove the APK really comes from the author.
Download it only from this repository's releases and check the SHA-256
published there. A future build signed with a personal release key
would require one uninstall/reinstall, using Settings export/import to
keep your setup.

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
- The public 1.7.52 APK uses the project's usual debug signing key,
  as described under Install. Verify its SHA-256 against the release
  page before installing.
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
