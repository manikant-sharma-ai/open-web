# Open Web

A minimalist, privacy-first Android browser built from scratch in Kotlin. Pure monochrome black & white design, zero telemetry, and security locked on.

## Features

- **Pure Black & White theme** — Light, Dark and Pure AMOLED Black modes. Plus Jakarta Sans typography throughout.
- **Home screen** — centered pill search bar with focus underline and automatic clear button, customizable logo (toggle / width / height / radius), shortcuts grid with add, rename, reorder and delete, and an internal wallpaper picker with dim and blur sliders.
- **Tabs** — grid/list switcher, incognito tabs, session restore and undo-close toast. Saved Pages use offline reader cards with rounded tab header, back/forward, pill URL and star.
- **Customizable bottom-sheet menu** — 4-column icon grid with a `Customize menu` editor to reorder and toggle every item.
- **Search engines** — DuckDuckGo (default), Brave, Startpage and Google built in, plus custom engines (%s template, shortcut) stored in SharedPreferences.
- **Downloads** — built-in sandboxed download manager writing to `/sdcard/Download/OpenWeb`, with optional export to public Downloads (Android 10+).
- **Settings** — appearance, general, advanced and privacy controls; force zoom, gestures, bookmark import/export (JSON/HTML), default browser helper, auto sniffer, predictive back and custom tabs toggles.

## Security model (always on)

- Third-party cookies are always blocked.
- Built-in tracker and ad blocker backed by an on-device blocklist (`app/src/main/assets/blocklist.txt`).
- HTTPS-first navigation; cleartext HTTP is upgraded or blocked.
- TLS errors are always cancelled for the user, with no override switch.
- Downloads are restricted to HTTPS, dangerous file extensions are blocked, size is capped (512 MB) and files are sandboxed.
- Camera, microphone, geolocation and protected media requests from web pages are denied.
- No analytics, no telemetry, no accounts, no cloud sync.

## Build

```bash
./gradlew assembleDebug
```

The debug APK is produced at `app/build/outputs/apk/debug/app-debug.apk` and is published by GitHub Actions as `OpenWeb-v0.1.apk` on the latest release.

- Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.9
- compileSdk / targetSdk 35 · minSdk 26
- Android 15 edge-to-edge with `ViewCompat.setOnApplyWindowInsetsListener` and `WindowInsetsCompat.Type.systemBars()`.

## Credits

The eight custom micro-interaction widgets in `ui/widgets/` are native Kotlin/Canvas re-implementations adapted from Uiverse.io concepts, each under the MIT License:

| Widget | Uiverse.io concept | Author |
| --- | --- | --- |
| `AddNewTabView` | angry-dragonfly-77 | OnCloud125252 |
| `StrokeCheckboxView` | ancient-turtle-91 | andrew-manzyk |
| `DarkModeSwitchView` | honest-stingray-90 | andrew-demchenk0 |
| `ToggleSwitchView` | silent-otter-72 | alexruix |
| `PageLoaderView` | ugly-shrimp-50 | JkHuger |
| `DownloadButtonView` | evil-dragon-24 | nazar-gavrylyk |
| `SearchBarView` | plastic-bobcat-37 | satyamchaudharydev |
| `SavedPageCardView` | grumpy-pug-86 | arthur_6104 |

## License

MIT — see [LICENSE](LICENSE).
