# Istana WA — WhatsApp Web wrapper (prototype)

Standalone WebView wrapper for WhatsApp Web in **desktop mode**, with
10 isolated account slots. Built 2026-12-01 at the user's request
("coba buatin dlu webview khusus untuk wa dlu, klo udh oke baru di add
ke istanavirtual").

## What it is

- **App label:** Istana WA · **package:** `com.istana.waweb` · version 1.3 (4)
- **Repo:** https://github.com/pangeranboss/istana-wa (public, full source)
- **Update feed:** https://raw.githubusercontent.com/pangeranboss/istana-wa/main/updates/latest.json
- **Release v1.3:** https://github.com/pangeranboss/istana-wa/releases/tag/v1.3 (live 2026-12-01 12:47 WIB; feed still points at v1.2 until the user confirms v1.3 installed — see "v1.3 changes")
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
- **Crash logger (v1.3):** a global uncaught-exception handler
  (`IstanaWaApp`, installed in `Application.onCreate`, so it covers
  the main process AND every :waN slot process) appends the stack
  trace + timestamp + Android version + app version + process name
  to the crash log. The log lives in the app's private files
  (`crash-log.txt`) and is mirrored into public
  `Downloads/IstanaWA/crash-log.txt` (MediaStore, best effort). The
  home screen has a "Lihat Log Crash" button that opens
  `CrashLogActivity` (read + share + clear). Nothing leaves the
  phone unless the user taps Bagikan.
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

- `istana-wa-release.apk` — v1.3, versionCode 4, 1.161.280 bytes,
  SHA256 `1fd3fe498652b00a1b7e27b71d76d575736b39c37f7c8cf062340c9477930130`,
  signer SHA-256 `f9356d876b671b99c7888eb416f17135165d927fc9f6fa24811b205d54bc0ac8`
  (NEW key — see "v1.3 changes"; v1.2 file was 1,158,280 bytes,
  SHA256 `99735882949765dbf3de88e91f08abb30b697c3875252e7c6c57d6f6a50fd6c9`,
  signer `18f176c2…`, now lost).
- `app/istana-wa.keystore` — the v1.3+ signing keystore (alias
  istana-wa, git-ignored, NEVER push to the public repo).
- Source: `app/src/main/java/com/istana/waweb/` (`HomeActivity.java`,
  `WaActivity.java`, `UpdateChecker.java`, `IstanaWaApp.java`,
  `CrashLog.java`, `CrashLogActivity.java`), `app/src/main/AndroidManifest.xml`.

## v1.3 changes (2026-12-01) — crash fix

**Symptom (user test 12:25 WIB):** v1.2 home screen works (10 slot
buttons + CEK UPDATE render). Tapping a slot opens the WA Web
loading screen (WhatsApp logo + "Terenkripsi secara end-to-end"),
then the app dies: system dialog "Istana WA terus berhenti".

**Diagnosis (from the code, not from a phone log — no stack trace
was available):** the page had already rendered, so
`WebView.setDataDirectorySuffix` is NOT the cause — its call order
was verified: it runs in `WaActivity.onCreate` before any WebView
is created in the process. The crash chain is:
1. WA Web's heavy desktop JS kills the WebView **renderer process**
   (almost certainly low memory on the user's low-end Transsion
   phone). The app did not override `onRenderProcessGone`, so the
   framework destroyed the WebView.
2. The delayed fit runnables posted by `onPageFinished` (+800 ms,
   +2000 ms) then called `evaluateJavascript()` on the destroyed
   WebView, which throws `IllegalStateException` — uncaught, so the
   whole :waN process died and Android showed "terus berhenti".
3. The same hazard existed in `onPause`/`onResume`/`onBackPressed`,
   which called WebView methods without a destroyed-state check.

**Fix in `WaActivity.java`:**
- `onRenderProcessGone` overridden, returns `true` (handled):
  reloads the page up to 3 times (1.2 s apart) instead of letting
  the WebView be destroyed; after 3 deaths it shows a toast that
  the page is too heavy and suggests closing other apps. The reload
  counter resets on every successful `onPageFinished`.
- `webViewDestroyed` flag guards every WebView call
  (`fitPageToScreen`, `onPause`, `onResume`, `onBackPressed`,
  `onDestroy`); `evaluateJavascript`/`reload`/lifecycle calls are
  wrapped in try/catch for `IllegalStateException` and logged.
- Delayed fit/reload runnables are stored as fields and cancelled
  in `onDestroy` (marked destroyed first, then destroy).
- `setDataDirectorySuffix` wrapped in try/catch: a failure now
  degrades to the shared data directory + a toast + a log entry
  instead of crashing the slot. The static guard is unchanged
  (per-process, so a fresh :waN process always gets its suffix).

**Crash logger (new files `IstanaWaApp.java`, `CrashLog.java`,
`CrashLogActivity.java`):** global handler records every future
crash with stack trace + timestamp + Android/app version + process
name; home screen button "Lihat Log Crash" opens the viewer
(read/share/clear). See the "Crash logger" bullet above.

- versionCode 4, versionName 1.3.
- **In-place update over v1.2: TIDAK BISA — harus install baru.**
  Kunci tanda tangan v1.0–v1.2 (`/root/.android/debug.keystore`)
  HILANG karena server restart (VM replacement menghapus /root).
  v1.3 ditandatangani kunci BARU (`app/istana-wa.keystore`, alias
  `istana-wa`, signer SHA-256
  `f9356d876b671b99c7888eb416f17135165d927fc9f6fa24811b205d54bc0ac8`),
  jadi Android menolak install timpa v1.2. Cara install v1.3:
  uninstall Istana WA dulu, baru install v1.3 — tidak ada login
  yang hilang karena slot v1.2 crash sebelum sempat login.
  Keystore baru disimpan di project (home, persisten) dan
  git-ignored, jadi tidak akan hilang lagi. **Feed
  `updates/latest.json` SENGAJA masih menunjuk v1.2** sampai user
  mengonfirmasi v1.3 ter-install — supaya updater v1.2 tidak
  menawarkan update yang gagal di-install; setelah v1.3 terpasang,
  feed di-update ke v1.3 dan updater jalan lagi normal.
- **BUILD + RILIS SELESAI 2026-12-01 12:47 WIB (oleh Evelyn,
  setelah user bilang "gass aja"):** release build sukses,
  `apksigner verify` v1+v2 OK, APK
  `istana-wa-release.apk` 1.161.280 byte, SHA256
  `1fd3fe498652b00a1b7e27b71d76d575736b39c37f7c8cf062340c9477930130`,
  rilis GitHub https://github.com/pangeranboss/istana-wa/releases/tag/v1.3.
  Hambatan saat build: distribusi Gradle 8.7 + cache AGP ikut
  terhapus VM replacement (diperbaiki dengan unduh ulang zip
  Gradle via curl + buat ulang `/opt/bb/gradle-home/gradle.properties`
  dari template + impor CA egress terbaru r18 ke cacerts JDK —
  lihat AGENTS.md).
- **Phone test still the user's job:** the fix is reasoned from the
  code, not proven on his phone. If v1.3 still crashes, the crash
  log (home screen → Lihat Log Crash, or
  Downloads/IstanaWA/crash-log.txt) will show the real stack trace.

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
