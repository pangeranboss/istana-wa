# Istana WA — WhatsApp Web wrapper (prototype)

Standalone WebView wrapper for WhatsApp Web in **desktop mode**, with
10 isolated account slots. Built 2026-12-01 at the user's request
("coba buatin dlu webview khusus untuk wa dlu, klo udh oke baru di add
ke istanavirtual").

## What it is

- **App label:** Istana WA · **package:** `com.istana.waweb` · version 1.2 (3)
- **Repo:** https://github.com/pangeranboss/istana-wa (public, full source)
- **Update feed:** https://raw.githubusercontent.com/pangeranboss/istana-wa/main/updates/latest.json
- **Release v1.2:** https://github.com/pangeranboss/istana-wa/releases/tag/v1.2
- **Home screen:** 10 slots (WA 1 … WA 10). Tapping a slot opens that
  account's WebView.
- **Isolation:** one `WaActivity` class, launched through 10
  `<activity-alias>` entries, each bound to its own process
  (`:wa1` … `:wa10`). Before creating the WebView, the activity calls
  `WebView.setDataDirectorySuffix("waN")`, so each process gets its own
  cookies / DOM storage / login. Each slot can be logged into a
  different WhatsApp Web account. (Requires Android 9+ for the suffix
  API; on older Android the call is skipped and isolation does not hold.)
- **Desktop mode:** desktop Chrome user agent, so web.whatsapp.com
  serves the QR-code / "Login dengan nomor telepon" page instead of
  refusing (mobile UA gets "open from a computer browser").
- **Phone-friendly display (v1.1):** the v1.0 wide-viewport +
  overview-mode settings did NOT fit — the desktop login page was
  clipped on the right with a horizontal scrollbar (user test 12:08
  WIB). Root cause: the page ships its own viewport meta
  (width=device-width, initial-scale=1), which defeats overview mode,
  while its desktop CSS has a min-width wider than the phone. Fix in
  `WaActivity.fitPageToScreen()`: after page load (and again at +800 ms
  and +2000 ms, because WA Web renders its login DOM late), JS measures
  the real content width (`scrollWidth`) and replaces the viewport meta
  with `width=<contentWidth>, initial-scale=<screenWidth/contentWidth>`
  (clamped 0.15–1), plus an explicit `setInitialScale` (screen/1200 px
  estimate) as a first-paint hint. The injected CSS also hides the
  horizontal scrollbar, caps images at 100% width, and hides the
  "Unduh WhatsApp / Dapatkan aplikasi" banner (with a guard so the QR
  login card is never hidden). Pinch zoom still works. The fit script
  was syntax-checked with node and logic-tested against a mock DOM
  (980 px content on a 360 CSS px screen → scale 0.367, correct meta).
  Whether the page actually fits on the user's phone is UNVERIFIED —
  it can only be confirmed by installing v1.1 on the phone.
- **Persistence:** JavaScript, DOM storage, cookies incl. third-party —
  login survives app restarts, per slot.
- **Downloads** from chats go through the system DownloadManager.
- **Permissions:** INTERNET + REQUEST_INSTALL_PACKAGES (v1.2, for the
  updater). No ads, no tracking, one library: androidx.core (FileProvider).
- **Built-in updater (v1.2):** on launch the home screen silently
  fetches `updates/latest.json` from the GitHub repo (see "Update feed"
  above); a "Cek Update" button does the same check manually. If the
  feed's versionCode is higher, a dialog shows only "Versi X tersedia."
  with Nanti / Unduh — no changelog details, same rule as Istana
  Virtual. Unduh downloads the APK via DownloadManager into the public
  Downloads folder and hands it to the system installer through a
  FileProvider. Android asks once to allow "install unknown apps" from
  Istana WA — that is expected; if it is not allowed yet, the updater
  opens that setting and installs automatically when the user returns
  (pending file + onResume). Implementation: `UpdateChecker.java`,
  `res/xml/file_paths.xml`, provider in `AndroidManifest.xml`. Feed
  format: `{"versionCode": 3, "versionName": "1.2", "apkUrl":
  "https://github.com/pangeranboss/istana-wa/releases/download/v1.2/istana-wa-release.apk",
  "note": "..."}` — the `note` is never shown in the app.

## Files

- `istana-wa-release.apk` — v1.2, 1,158,280 bytes,
  SHA256 `99735882949765dbf3de88e91f08abb30b697c3875252e7c6c57d6f6a50fd6c9`
  (signed with the standard debug keystore, apksigner verify v1+v2 OK;
  signer SHA-256 identical to v1.0/v1.1, see below).
- Source: `app/src/main/java/com/istana/waweb/` (`HomeActivity.java`,
  `WaActivity.java`, `UpdateChecker.java`), `app/src/main/AndroidManifest.xml`.

## v1.2 changes (2026-12-01)

- Built-in in-app updater (see above) + "Cek Update" button.
- versionCode 3, versionName 1.2.
- **In-place update over v1.1:** same package `com.istana.waweb`,
  same signing key (`/root/.android/debug.keystore`). Signer SHA-256
  verified identical to v1.0/v1.1:
  `18f176c2e15b1f2657fdc780fdb7f1cfb39cedd2fe93701fac34de0098527c6b`.
  Installing v1.2 over v1.1 keeps all 10 slot logins — no uninstall
  needed. New permission REQUEST_INSTALL_PACKAGES (needed to install
  the downloaded update). Release published at
  https://github.com/pangeranboss/istana-wa/releases/tag/v1.2; the
  feed `updates/latest.json` in the repo points at the release APK.

## v1.1 changes (2026-12-01)

- Display fit fix (see "Phone-friendly display" above).
- versionCode 2, versionName 1.1.
- **In-place update over v1.0:** same package `com.istana.waweb`,
  same signing key (`/root/.android/debug.keystore` — the build runs as
  root so `user.home` resolves there, the keystore that signed v1.0).
  Signer SHA-256 verified identical to v1.0:
  `18f176c2e15b1f2657fdc780fdb7f1cfb39cedd2fe93701fac34de0098527c6b`.
  Installing v1.1 over v1.0 keeps all 10 slot logins — no uninstall
  needed. (No auto-updater inside the app; the user installs the new
  APK over the old one.)

## Rebuild

```sh
export JAVA_HOME=/home/hatch/jdk-17
export GRADLE_USER_HOME=/opt/bb/gradle-home
export JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true"
./gradlew :app:assembleRelease -I /home/hatch/workspace/blackbox-build/repos-override.gradle
# output: /opt/wa-build/app/outputs/apk/release/app-release.apk
# (build dir is /opt scratch — home disk quota is nearly full)
```

Needs the BlackBox-build toolchain (JDK ~/jdk-17, SDK ~/Android/Sdk,
Gradle 8.7 + AGP 8.5.2 cached in /opt/bb/gradle-home). See
`~/workspace/blackbox-build/BUILD_NOTES.md` for the proxy/IPv6/CA fixes.

## Not verified (phone testing is the user's job)

- The v1.2 updater end-to-end: install v1.2, then confirm a later
  feed version triggers the dialog, downloads, and installs in place.
  The feed URL and the release asset URL are verified fetchable from
  here (see report), but the on-phone dialog → download → install
  flow can only be proven on the phone.
- That each slot really keeps its own login after restart, and that
  logging into WA 2 does not log out WA 1.
- That the v1.1 fit fix actually makes the whole login page fit the
  phone width (QR + "Login dengan nomor telepon" were confirmed
  appearing in v1.0 on 2026-12-01 12:08 WIB; only the clipping was
  wrong), and that the chat UI is usable on a phone screen after login.
- RAM: 10 Chromium processes are heavy — only opened slots consume RAM,
  but opening many at once on a low-end phone will lag.

## Notes for the Istana Virtual integration

- This prototype is signed with the **debug keystore**
  (`~/.android/debug.keystore`). If it is ever shipped to users it must
  be re-signed with the Istana release keystore instead.
- WA Web only links an existing WhatsApp account (QR scan or phone
  number code) — it cannot register a new number.
