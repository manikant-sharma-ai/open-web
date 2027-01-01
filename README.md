# Open Web

A minimalist, privacy-first Android browser built from scratch in Kotlin. Pure monochrome Black & White design with Liquid Glass, zero telemetry, and security locked on.

## v0.2 highlights

- **Black & White + Liquid Glass** — Pure AMOLED (default), Dark, Light and Follow System appearance. Android 12+ blurred glass (`RenderEffect.createBlurEffect`, 0–24dp, default 20dp), layered translucent glass surfaces, configurable glass opacity, specular hairline borders, and a **Pure Solid OLED / Reduce Transparency** switch. Solid fallback on Android 8–11.
- **Homepage Studio** — Globe wordmark (default / custom image / hidden) with width, height and corner radius controls; wallpaper picker with dim + blur sliders; favorites grid with add, edit, reorder, delete and column count; inline favorites search.
- **7-module Settings & Virtual Access hub**
  - **A · Appearance** — theme (Keep Sun/Moon switch), blur, glass opacity, specular borders, reduce transparency, Homepage Studio, toolbar position, auto-hide, immersive fullscreen, 28-item menu customization, long-press context items, fonts, text size/zoom and force zoom.
  - **B · Tabs, Gestures & Reading** — grid/list/card tabs, live blocked-tracker pill, pinned tabs, tab groups, auto-freeze inactive tabs, session restore (Restore/Ask/Never), incognito-safe undo-close toast, address-bar swipe tab switching, edge-swipe back/forward, pull-to-refresh, volume-key scroll, predictive-back opt-out, Reader mode line height and images, external video player, background audio, Read Aloud TTS, Print/PDF and offline Saved Pages cards.
  - **C · Search** — DuckDuckGo (default), Brave, Startpage and Google plus custom engines (`%s` template, shortcut up to 16 chars, add/edit/delete/reorder). Search suggestions are off by default; tracking parameters (`utm_*`, `fbclid`, `gclid`, `si`, `igshid`, `ref_src`) are stripped automatically.
  - **D · Security & Privacy** — locked-on HTTPS-first navigation, SSL-error blocking, third-party cookie blocking, local EasyList-compatible ad/tracker blocker with live counter and custom filters, Local-Network/SSRF shield with explicit Local Dev Whitelist, deny-by-default per-site permissions (camera, mic, location, clipboard, pop-ups/redirects, JavaScript, autoplay, notifications, desktop UA, cookies/storage isolation) plus one-tap revoke, anti-fingerprint controls (WebRTC IP protection, Canvas/WebGL/Audio resistance, strict referrer, DoH selector), Keystore AES-256-GCM + BiometricPrompt vault, incognito `FLAG_SECURE`, and Clear Data on Exit checklist.
  - **E · Downloads** — app-private sandbox with strict filename sanitization and dangerous-extension blocking, user-triggered Share/SAF/MediaStore export, download manager with Download→Open morphing pill, pause/resume/cancel, SHA-256 viewer and confirmation before opening executables.
  - **F · AI & Dev Tools** — optional bring-your-own OpenAI-compatible endpoint/model/encrypted key with an on-page Ask AI sheet (summarize, extract code/links, translate) and untrusted-content prompt-injection boundaries; UA presets and custom UA; per-domain user scripts; resource sniffer with auto-show; network request log; monochrome view-source; WebView debugging (off by default); QR scanner; disable custom tabs.
  - **G · Backup & System** — bookmarks HTML/JSON import & export, full profile JSON backup/restore (settings, engines, menu order, site permissions, scripts, custom filters — never raw passwords), orientation, language, set-as-default-browser helper, storage/cache breakdown with one-tap clean and Reset All Settings.
- **8 Uiverse.io components**, natively reimplemented in Kotlin/Canvas with their MIT credits preserved at the top of each file (see Credits).

## Security model (always on)

- Third-party cookies are always blocked.
- HTTPS-first navigation; cleartext HTTP is upgraded or refused. Only explicit local-development hosts (e.g. `localhost:8080`) can be whitelisted by the user.
- TLS errors are always cancelled with no user override.
- Local-network / SSRF targets (`127.0.0.1`, `192.168.*`, `10.*`, `169.254.169.254`, private IPv6, etc.) are blocked unless the target is an explicit localhost dev whitelist entry.
- Built-in EasyList-compatible blocker runs on-device against `app/src/main/assets/blocklist.txt` plus user rules; tracker counts stay on-device.
- Downloads are limited to HTTPS, filenames are sanitized (no traversal or double-extension spoofing), executables such as APK/EXE are refused at download time, size is capped and files live in the app-private sandbox until the user exports them.
- Camera, microphone, location, clipboard and other sensitive web permissions are deny-by-default per site; no page permission is silently granted.
- Secrets (passwords, incognito/settings-vault access, optional AI API key) are encrypted with an Android Keystore AES-256-GCM key and unlocked with BiometricPrompt; no plaintext secret is persisted. `FLAG_SECURE` is set on incognito tabs.
- No analytics, no telemetry, no accounts, no cloud sync. Everything stays on-device.

## Build

```bash
./gradlew assembleDebug
```

The debug APK is produced at `app/build/outputs/apk/debug/app-debug.apk` and is published by GitHub Actions as `OpenWeb-v0.2.apk` on the rolling `latest` release.

- Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.9
- compileSdk / targetSdk 35 · minSdk 26
- Plus Jakarta Sans + Inter typography, monospace for URLs, logs and hashes.
- Android 15 edge-to-edge with `ViewCompat.setOnApplyWindowInsetsListener` and `WindowInsetsCompat.Type.systemBars()`.

## Credits

The eight micro-interaction widgets in `ui/widgets/` are native Kotlin/Canvas re-implementations adapted from Uiverse.io components, each under the MIT License with its credit header preserved in the source file:

| Widget | Uiverse.io component | Author |
| --- | --- | --- |
| `StrokeCheckboxView` | ancient-turtle-91 | andrew-manzyk |
| `DarkModeSwitchView` | honest-stingray-90 | andrew-demchenk0 |
| `SavedPageCardView` | grumpy-pug-86 | arthur_6104 |
| `SearchBarView` | plastic-bobcat-37 | satyamchaudharydev |
| `PageLoaderView` | ugly-shrimp-50 | JkHuger |
| `AddNewTabView` | angry-dragonfly-77 | OnCloud125252 |
| `DownloadButtonView` | evil-dragon-24 | nazar-gavrylyk |
| `ToggleSwitchView` | silent-otter-72 | alexruix |

## License

MIT — see [LICENSE](LICENSE).
