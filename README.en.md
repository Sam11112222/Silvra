# Silvra (银映)

[简体中文](README.md) | **English**

Phone app for Android 9.0+ (minSdk 28). Package `xyz.sam1112220.silvra`. No account, no login, no feature
toggles: everything works after installing. Latest APK: [Releases](https://github.com/Sam11112222/Silvra/releases/latest).

`silvra-core/` is the shared Kotlin library (SMB / AList access, scanning, config file, players, remote protocol,
updater). The same module lives in the Silvra-TV repository too; keep the two copies in sync when changing it.

## Features

- **First launch**: welcome → add SMB / AList libraries (connection test) → optional APIs → first scan, episode
  recognition, poster backfill and upload of `silvra-library.json` to each library root. Upload problems are
  non-blocking notices; a local copy is kept and re-sent at the next sync.
- **Library** (VidHub-like layout, Material 3): home rows, detail page with season tabs and episode list.
- **Episode recognition**: one folder = one programme. Optional OpenAI-compatible AI (base URL, key, optional model,
  built-in JSON-only prompt) with the built-in local rules as fallback; unrecognised files keep their raw file name.
  Results are written to `silvra-library.json` (merged with the server copy, atomic replace, damaged files kept as
  `silvra-library.json.corrupt`).
- **Posters**: missing artwork found with TMDB and uploaded into the movie folder (`poster.jpg` or
  `<video>-poster.jpg`, sanitised names), so both TV apps show it read-only.
- **Files**: browse SMB and AList; new folder, upload, replace, rename, delete. AList uses its own API
  (`/api/fs/put` with `As-Task: false`, `/api/fs/mkdir`, `/api/fs/rename`, `/api/fs/remove`); cloud drives mounted in
  AList (123Pan…) work through it. Rate limits, read-only drives and permission errors show a friendly message.
- **Search**: every library (titles, original titles, folders, file names, pinyin on Android 10+) plus AList's
  server-side search when its index is on.
- **Player**: Media3 + Jellyfin FFmpeg audio (DTS, DTS-HD MA, TrueHD, AC3, E-AC3, MLP, FLAC, Opus), LibVLC for software
  video (MPEG-2…), stereo downmix with loudness levelling and dialogue boost, live audio/subtitle switching.
- **Multi-threaded download acceleration** (Settings → Multi-threaded playback acceleration, off by default): like a
  download manager, online HTTP/HTTPS videos (including AList `/d/` links and cloud-drive direct links) are fetched over
  2–64 connections at once. A local 127.0.0.1 proxy probes with `Range: bytes=0-0` and plays directly when the server
  cannot serve ranges or the file is small; each thread uses its own HTTP/1.1 connection, 1–2 MB chunks are handed to
  the player in order, read-ahead is capped at 32–64 MB (by heap), seeks cancel the old requests, and 429 / 503 /
  timeouts back off exponentially. SMB and local files never go through it. Very high thread counts can load the
  server or trigger rate limiting.
- **App design style** (Settings → App design style): Google Pixel (Material 3, default) or iOS 27 Liquid Glass
  (live-blurred floating tab bar and top bars, optical rim light, ambient glow, glass remote keys with spring
  physics, glass dialogs). Real blur on Android 12+ (Haze / RenderEffect), translucent glass before that, an AGSL
  lens sheen on Android 13+. Switches instantly.
- **Subtitles**: sidecar files next to the video first; then OpenSubtitles (file hash, title, season/episode) and
  Assrt/射手; filters for 简体 / 繁體 / 双语 / English; ranking by hash match, episode match, language, release name,
  format and popularity; automatic best match; one-tap download to cache and optional save next to the video;
  timing offset. SubDL from the spec is not included yet.
- **TV Remote** (Kore-style): every app session starts at device selection. "Paired devices" (已配对设备) are sorted
  by last use and connect with one tap ("Connecting…"); a TV that is off or has a new IP gives a clear message with
  retry, edit address or pair again; long-press or ⋮ renames, edits the address, re-pairs or unpairs. "Pair a new
  device" (配对新设备) is always available (LAN discovery, IP address, 6-digit code); re-pairing updates the existing
  entry instead of adding a duplicate. "Switch device" (切换设备) in the remote's top bar goes back to the list. Play /
  pause, seek bar, ±10/30 s, previous / next episode, volume and mute, audio and subtitle tracks, D-pad, OK, Back,
  Home, Menu, Info; live title and progress over WebSocket. "Play on TV" sends AList `/d/` links, or SMB as `smb://`
  (TV's own share), with the login once, or through this phone's LAN proxy; sidecar subtitles travel along (inline
  text for SMB).
- **Cloudflare Preferred IP** (Settings → Cloudflare Preferred IP): AList / OpenList servers marked "Behind Cloudflare
  Proxy (Orange Cloud)" connect through a chosen Cloudflare anycast IP. A custom OkHttp `Dns` answers with that IP for
  those hostnames only (URL, TLS SNI, certificate check and `Host` stay on the domain; 302 targets and every other host
  use system DNS). Auto-find benchmarks a sample of Cloudflare's published ranges plus your own IPs / CIDRs (or a list
  imported from a URL): TCP loss and latency, a TLS handshake with your server's name on the ports it uses (443 / 8443 /
  …), an optional download speed check, then an end-to-end check that your server answers through Cloudflare on the
  winner. ExoPlayer streams over the same client; LibVLC goes through the local proxy. Clearing it restores system DNS.
- **About** (Material 3 card at the bottom of Settings): name and version, Developer: Sam (Sam1112220), blog and
  Bilibili links that open (browser or Bilibili app) or copy.

## Build

Requirements: JDK 17, Android SDK platform 34 (`local.properties` with `sdk.dir=…`, or `ANDROID_HOME`).

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-17"
.\gradlew.bat :core:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
```

Output: `app/build/outputs/apk/release/Silvra-Mobile-v<version>-release.apk`.

## Signing

Updates install only over an app signed with the same key. Release builds read `keystore.properties`
(gitignored; copy [`keystore.properties.example`](keystore.properties.example)) and use the keystore it points to.
Keep the `.jks` file and its password outside the repository and backed up: losing them means users must uninstall
before they can install a new build. Without `keystore.properties`, release builds fall back to the local debug key so a
fresh clone still builds (such APKs cannot update a released app).

## In-app updates (GitHub Releases)

Settings → **检查更新** (Check for updates) shows the installed version (`当前版本: vX.Y.Z`) and checks this
repository's latest release; the app also checks silently once per session at start-up. When `tag_name` is newer than
the installed `versionName`, it offers **立即更新** / **稍后再说** (Update now / Later), downloads the `.apk` asset with
live progress (`正在下载更新... XX%`), checks that it is a complete APK of this app with a higher `versionCode`, and
opens the system installer (FileProvider `content://` URI; on Android 8+ it first asks to allow installing unknown apps).

The source is set in [`app/src/main/java/xyz/sam1112220/silvra/UpdateConfig.kt`](app/src/main/java/xyz/sam1112220/silvra/UpdateConfig.kt):
`GITHUB_OWNER`, `GITHUB_REPO`, and optional `API_MIRROR` / `DOWNLOAD_MIRROR` prefixes for networks that cannot reach
GitHub directly. The repository must stay **public** so the API works without a token.

### Publishing a release

1. Bump `appVersionName` **and** `appVersionCode` at the top of `app/build.gradle.kts` (Android only installs a
   higher `versionCode`; the updater compares the tag with `versionName`).
2. Build with the release key (see *Signing*): `.\gradlew.bat assembleRelease`.
3. Create the release with the APK as an asset; the tag must be `v` + `versionName`:

```powershell
gh release create v1.0.1 "app/build/outputs/apk/release/Silvra-Mobile-v1.0.1-release.apk" --repo Sam11112222/Silvra --title "v1.0.1" --notes "What changed"
```

The release notes become the **更新日志** (release notes) shown in the app. Drafts and pre-releases are ignored by the
updater.

## Related repositories

- [Silvra](https://github.com/Sam11112222/Silvra) — phone app (Android 9+): library manager, poster backfill, TV remote.
- [Silvra-TV](https://github.com/Sam11112222/Silvra-TV) — Android TV app (Android 9+).
- [Silvra-TV-Legacy](https://github.com/Sam11112222/Silvra-TV-Legacy) — Android TV app for Android 4.4+.

Suite contracts: [`docs/PROJECT_SPEC.md`](docs/PROJECT_SPEC.md) and [`docs/PROTOCOL.md`](docs/PROTOCOL.md).
