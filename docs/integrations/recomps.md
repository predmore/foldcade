# Android recomps and decomp ports

## Install and update

Open **Settings → Recomps** to see the installed version, the latest stable release with a matching Android APK, and whether the installed app's signing key matches. Foldcade checks each project's own GitHub releases. It verifies the package and signing certificate before handing an APK to Android. When the project publishes a separate checksum, Foldcade checks that too.

Foldcade waits 48 hours after a release is published or its download files change before offering it. Choose **Install** for a first installation. For an installed app, Foldcade shows an update notice in R1 once an update is ready. You can turn on **Update automatically** for individual ports on this device. Foldcade then opens Android's confirmation when you’re back at Home and the app is free to update. The switch in About controls Foldcade and its plugins. Android may ask you to allow Foldcade to install apps first.

If a signing key differs from the catalog, Foldcade blocks installation. Perfect Dark 1.0 and 2.0.0 use different keys. Review the developer’s save recovery instructions and check that you have a usable backup before uninstalling. Android can erase private saves on uninstall, and Foldcade does not sync recomp saves. If you can’t recover your saves, keep the installed version.

## Play a game

A recomp is a player bound to a ROM hash. Keep the base game in its original library platform, such as N64. With a supported Android port installed, select the game and use **Y → Open with** to choose the port. **Default** prefers the system’s installed player and can use a matching port if no system player is installed. Foldcade matches the file digests supplied by RomM or calculated for loose N64 files in local folders. When a game represents the installed port, Foldcade hides its duplicate Android tile. Otherwise the port is available in **Android Games**.

Foldcade opens the port's own Android activity on the top screen. The bottom screen keeps ROM setup and save instructions visible during play. When the bottom display is unavailable, Foldcade shows the instructions before opening the port. Banjo: Recompiled always shows its instructions before launch so its own secondary-display presentation can use the bottom screen.

For PICKER ports, choose the matching file in the port’s own picker. Foldcade displays the file’s shared-storage path when available. For Ship of Harkinian and 2 Ship 2 Harkinian, select the port’s `SOH` or `2S2H` folder in Android’s folder picker. For sm64coopdx, select `com.maniscat2.sm64coopdx/user` on internal storage and grant all-files access **to sm64coopdx** in Android settings. Foldcade keeps its own folder grant and copies the verified loose ROM locally, preserving existing files. The port handles any extraction it needs. Foldcade never uploads ROMs or extracted assets. Use **Set up in app** to set up the ROM manually if the port’s folder is unavailable or you prefer its picker. Copies placed in the port’s folders remain there after the original download is removed.

The save rating describes what the port exposes to Android. Recomp saves are managed manually, including those with a SYNC rating. The included guidance describes where to keep or back them up, and warns when a port’s saves are private or accessible only through backups. Perfect Dark also displays the signing-key change between releases 1.0 and 2.0.0.

The ROM-loading and save ratings come from source inspection. We inspected current and previous APK manifests with `aapt2` and verified both APK signatures with `apksigner verify --print-certs`. APK file hashes matched the GitHub release asset digests. Starship and Banjo additionally publish their own checksum files. Foldcade’s handoff and folder workflow were tested in a dual-display Android emulator with synthetic files and mock apps. The shipping ports still need validation on Thor.

## Ratings

| Rating | Meaning |
| --- | --- |
| AUTO | The port scans a public path Foldcade can populate. The port may require its own storage permission. |
| FOLDER | Foldcade can populate a public or SAF-reachable port data folder after one tree grant. The port may ask for extraction confirmation. |
| PICKER | Use the port’s own ROM picker. App-specific files and unreliable shared-storage probes are rated here. |
| SYNC | A public or SAF-granted folder exposes the save or synchronized save copy. |
| BACKUP-ONLY | The app offers export and import through its own UI. |
| UNREACHABLE | The live save is private or under Android/data, outside the Android 17 document picker’s selectable folders. |

No shipping APK in this snapshot exposes a verified content-URI ROM handoff.

Confidence is high when the shipped manifest and relevant source trace agree, medium when storage conditions or the source-to-release mapping need confirmation, and low when the behavior can only be inferred. Signer continuity here covers one comparison per title.

## Release snapshot

| Title | Release | Package | versionName / versionCode | SDK min / target | ROM | Saves | Signer vs previous | Confidence |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Zelda64 Recompiled | 1.0 | `io.github.zelda64recomp` | 1.0 / 100 | 24 / 36 | PICKER | UNREACHABLE | Same | high |
| Ship of Harkinian | v9.3.1-ports.2 | `com.linkzenic.soh` | 9.3.1-android.4 / 21 | 24 / 33 | FOLDER | SYNC | Same | high |
| 2 Ship 2 Harkinian | v5.0.1.ports.5 | `com.twoshipfork.mm` | 5.0.1.ports.5 / 5001050 | 24 / 33 | FOLDER | SYNC | Same | high |
| Starship | v2.0.0 | `com.starship.android` | 2.0.0 / 8 | 24 / 36 | PICKER | BACKUP-ONLY | Same | high |
| Goemon 64 Recompiled | v1.0.8 | `com.goemon64.recomp` | 1.0.8 / 10008 | 28 / 34 | PICKER | UNREACHABLE | Same | high |
| Banjo: Recompiled | android-v0.1.8 | `com.aure.banjorecomp` | 0.1.8 / 108 | 24 / 36 | PICKER | SYNC | Same | medium |
| sm64coopdx | Av1.5.1 | `com.maniscat2.sm64coopdx` | 1.5.1 / 42 | 24 / 33 | AUTO | SYNC | Same | medium |
| Perfect Dark | 2.0.0 | `com.perfectdark.port` | 2.0.0 / 2 | 21 / 36 | PICKER | UNREACHABLE | Changed | medium |

## Catalog schema

[`recomp-catalog.json`](../../plugins/recomp/src/main/resources/recomp-catalog.json) is UTF-8 JSON. The root contains integer `schemaVersion`, ISO date `verifiedOn`, a `pickerLocation` template, a `pickerWithoutLocation` fallback and an `entries` array. Each entry contains the following fields.

| Field | Meaning |
| --- | --- |
| `id`, `title`, `platform`, `repository` | Stable unique player ID, display title, original platform slug and upstream GitHub owner/repo. |
| `release` | Current tag, exact asset filename, asset-selection glob, lowercase APK and signer SHA-256, and whether the maintainer publishes an additional checksum. `previous` has the tag, exact asset name, APK SHA-256 and signer SHA-256 of the comparison release. `sameSignerAsPrevious` compares the two signer digests. |
| `android` | APK package ID, version name and code, min and target SDK, fully qualified MAIN activity component, requested orientation and boolean `romIntent` for a usable content-URI entry point. `usesSecondaryDisplay` marks ports that draw on the lower display. |
| `rom`, `saves` | Rating and source-derived details. `rom.hashes` contains lowercase `sha1` and/or `md5` arrays where verified. `rom.placementFolder` gives the destination for public-folder setup. `rom.placementFileName` records a fixed name when the port expects one. An empty hash object prevents the player from claiming games. Digests identify ROM bytes, not archives or renamed byte orders. |
| `launchNotes`, `upstreamAsk`, `maintainerActivity` | Controller, display and extra notes, the smallest proposed one-tap change and dated public activity. |
| `confidence`, `thorTested` | Static evidence confidence and device validation status. |
| `guidance` | Short `rom` and `saves` strings. Optional `romPlaced` uses the placed file location, `folderAccess` and `placementFailure` describe folder setup and recovery, `signerWarning` records signing-key changes, and `saveRecovery` gives extra backup steps and `saveRecoveryUnavailable` flags ports without a verified export path. `openAppForSaves` indicates an in-app export path. `saveWarning` is set for BACKUP-ONLY and UNREACHABLE. |

Public path ratings assume Foldcade has a tree grant for the named folder and the port can read that same folder. The catalog records release filenames without download links. The release pages below identify provenance.

## Per-title evidence

### Zelda64 Recompiled

**ROM.** Choose your US Majora’s Mask 1.0 ROM in Zelda64 Recompiled. The picker stages a private copy for the native validator.

**Saves.** Private files/data/saves/mm.n64.us.1.0.bin. The save editor and legacy-data migration operate inside the app. Config is stored under files/data and mods under files/data/mods.

**Launch.** SDL physical and touch controls. No secondary display path identified. No ROM extras.

**One-tap upstream change.** Accept a read-granted ACTION_VIEW content URI in CleanBootActivity and pass it to the ROM picker’s copy and validation path. Recent release and push in November 2026.

**Evidence.** High confidence from APK manifest, certificate and source inspection. The runtime validates its 64-bit hash. The catalog SHA-1 identifies the same canonical NTSC-U 1.0 revision from the [2 Ship compatibility hashes](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/docs/supportedHashes.json#L2-L5). [Current release](https://github.com/linkzenic/Zelda64Recomp-Android/releases/tag/1.0), [previous release](https://github.com/linkzenic/Zelda64Recomp-Android/releases/tag/0.6.10), [CleanBootActivity.java 189–221](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/android/game/src/main/java/io/github/zelda64recomp/cleanboot/CleanBootActivity.java#L189-L221), [CleanBootActivity.java 904–920](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/android/game/src/main/java/io/github/zelda64recomp/cleanboot/CleanBootActivity.java#L904-L920), [CleanBootActivity.java 1135–1145](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/android/game/src/main/java/io/github/zelda64recomp/cleanboot/CleanBootActivity.java#L1135-L1145), [CleanBootActivity.java 2188–2215](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/android/game/src/main/java/io/github/zelda64recomp/cleanboot/CleanBootActivity.java#L2188-L2215), [main.cpp 374–388](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/src/main/main.cpp#L374-L388), [ui_save_editor_config.cpp 447–452](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/src/ui/ui_save_editor_config.cpp#L447-L452), [README.md 5–9](https://github.com/linkzenic/Zelda64Recomp-Android/blob/1053ff29e2fd4fdf5f568f0307c2135d798a1509/android/README.md#L5-L9).

### Ship of Harkinian

**ROM.** Use the app-selected SOH data root (default /storage/emulated/0/SOH, removable /storage/<volume>/SOH). It finds compatible .z64, .n64 or .v64 files at the root and asks to extract them. Existing compatible oot.o2r and oot-mq.o2r also work.

**Saves.** SOH/Save/file1.sav through file3.sav and global.sav. The root contains shipofharkinian.json and mods/.

**Launch.** SDL controllers and USB attachment filter. No secondary display path or ROM extras identified.

**One-tap upstream change.** Expose ACTION_VIEW and route its read-granted content URI through the document-picker copy callback. Latest repository push and release in October 2026.

**Evidence.** High confidence from APK manifest, certificate and source inspection. The source manifest declares VIEW */*. The shipping APK declares MAIN and USB attachment. SDL’s source takes getData().getPath() and forwards it as a drop, while the ROM import reads the picker URI through ContentResolver. [Current release](https://github.com/linkzenic/Shipwright-Ports/releases/tag/v9.3.1-ports.2), [previous release](https://github.com/linkzenic/Shipwright-Ports/releases/tag/v9.3.1-ports.1), [MainActivity.java 215–228](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/Android/app/src/main/java/com/dishii/soh/MainActivity.java#L215-L228), [MainActivity.java 255–277](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/Android/app/src/main/java/com/dishii/soh/MainActivity.java#L255-L277), [MainActivity.java 753–790](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/Android/app/src/main/java/com/dishii/soh/MainActivity.java#L753-L790), [OTRGlobals.cpp 718–752](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/soh/soh/OTRGlobals.cpp#L718-L752), [OTRGlobals.cpp 948–958](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/soh/soh/OTRGlobals.cpp#L948-L958), [Extract.cpp 289–312](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/soh/soh/Extractor/Extract.cpp#L289-L312), [SaveManager.cpp 131–137](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/soh/soh/SaveManager.cpp#L131-L137), [SaveManager.cpp 565–571](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/soh/soh/SaveManager.cpp#L565-L571), [supportedHashes.json 1–62](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/docs/supportedHashes.json#L1-L62), [AndroidManifest.xml 89–115](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/Android/app/src/main/AndroidManifest.xml#L89-L115), [SDLActivity.java 420–427](https://github.com/linkzenic/Shipwright-Ports/blob/b4225279893905000cee28fdc84eebfc3ed598c8/Android/app/src/main/java/org/libsdl/app/SDLActivity.java#L420-L427).

### 2 Ship 2 Harkinian

**ROM.** Use the app-selected 2S2H data root (default /storage/emulated/0/2S2H, removable /storage/<volume>/2S2H). It finds compatible .z64, .n64 or .v64 files at the root and asks to extract. A compatible mm.o2r also works.

**Saves.** 2S2H/saves/file1.json through file3.json, file1backup.json through file3backup.json and global.json. The root contains 2ship2harkinian.json and mods/.

**Launch.** SDL controllers and USB attachment filter. No secondary display path identified. Crash-test extras are debug-only.

**One-tap upstream change.** Expose ACTION_VIEW and route its read-granted content URI through the document-picker copy callback. Latest repository push and release in November 2026.

**Evidence.** High confidence from APK manifest, certificate and source inspection. The source manifest declares VIEW */*. The shipping APK declares MAIN and USB attachment. SDL forwards only the URI path as a drop, while the picker callback streams the document. [Current release](https://github.com/linkzenic/2ship2harkinian-Ports/releases/tag/v5.0.1.ports.5), [previous release](https://github.com/linkzenic/2ship2harkinian-Ports/releases/tag/v5.0.1-android.4), [MainActivity.java 84–111](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/java/com/twoshipfork/mm/MainActivity.java#L84-L111), [MainActivity.java 293–307](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/java/com/twoshipfork/mm/MainActivity.java#L293-L307), [MainActivity.java 337–366](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/java/com/twoshipfork/mm/MainActivity.java#L337-L366), [MainActivity.java 851–889](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/java/com/twoshipfork/mm/MainActivity.java#L851-L889), [BenPort.cpp 664–697](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/mm/2s2h/BenPort.cpp#L664-L697), [Extract.cpp 241–269](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/mm/2s2h/Extractor/Extract.cpp#L241-L269), [SaveManager.cpp 41–44](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/mm/2s2h/SaveManager/SaveManager.cpp#L41-L44), [SaveManager.cpp 243–273](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/mm/2s2h/SaveManager/SaveManager.cpp#L243-L273), [supportedHashes.json 1–10](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/docs/supportedHashes.json#L1-L10), [AndroidManifest.xml 83–109](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/AndroidManifest.xml#L83-L109), [SDLActivity.java 420–427](https://github.com/linkzenic/2ship2harkinian-Ports/blob/f4c9201910b7ea2504cf4fbfc0d69a35dc6874c7/Android/app/src/main/java/org/libsdl/app/SDLActivity.java#L420-L427).

### Starship

**ROM.** Pick a supported US 1.0 or 1.1 .z64. The launcher validates SHA-1 and generates sf64.o2r in Android/data/com.starship.android/files (private files fallback).

**Saves.** Use the in-app saves manager for default.sav, other .sav files, or a ZIP backup. Mods live in mods/ alongside extraction assets and config.yml.

**Launch.** SDL with bundled controller database. No secondary display path or ROM extras identified.

**One-tap upstream change.** Accept a read-granted ACTION_VIEW content URI in LauncherActivity and reuse its picker import coroutine. Published 2.0.0 and pushed code in August 2026.

**Evidence.** High confidence from APK manifest, certificate and source inspection. The release notes identify the build commit explicitly. The Git tag points to different source. [Current release](https://github.com/izzy2lost/Starship/releases/tag/v2.0.0), [previous release](https://github.com/izzy2lost/Starship/releases/tag/v1.0.0), [LauncherActivity.kt 31–67](https://github.com/izzy2lost/Starship/blob/e38d373de00afcdf163c825f1482f5a0cad51a8f/android/app/src/main/java/com/starship/android/LauncherActivity.kt#L31-L67), [LauncherActivity.kt 105–159](https://github.com/izzy2lost/Starship/blob/e38d373de00afcdf163c825f1482f5a0cad51a8f/android/app/src/main/java/com/starship/android/LauncherActivity.kt#L105-L159), [GameAssets.kt 14–70](https://github.com/izzy2lost/Starship/blob/e38d373de00afcdf163c825f1482f5a0cad51a8f/android/app/src/main/java/com/starship/android/GameAssets.kt#L14-L70), [SaveStore.kt 16–85](https://github.com/izzy2lost/Starship/blob/e38d373de00afcdf163c825f1482f5a0cad51a8f/android/app/src/main/java/com/starship/android/SaveStore.kt#L16-L85), [AndroidManifest.xml 74–118](https://github.com/izzy2lost/Starship/blob/e38d373de00afcdf163c825f1482f5a0cad51a8f/android/app/src/main/AndroidManifest.xml#L74-L118).

### Goemon 64 Recompiled

**ROM.** Pick the NTSC-U ROM. Launcher validates SHA-1 and copies it to data/mnsg.z64 in the app-specific external files directory on chosen internal shared storage or SD card.

**Saves.** Saves live under data/saves/ in the app-specific Android/data directory, alongside configs and mods. The save UI offers import, with a local pre-import backup.

**Launch.** SDL controller path. No secondary display path identified. AUTOSTART is an internal game-activity extra.

**One-tap upstream change.** Accept ACTION_VIEW in LauncherActivity and pass its read-granted content URI to the existing prepare pipeline after choosing storage. Latest release in October 2026, with a later repository push that month.

**Evidence.** High confidence from APK manifest, certificate and source inspection.  [Current release](https://github.com/ogdanimal/Goemon64Recomp-Android/releases/tag/v1.0.8), [previous release](https://github.com/ogdanimal/Goemon64Recomp-Android/releases/tag/v1.0.7), [LauncherActivity.java 32–48](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/LauncherActivity.java#L32-L48), [LauncherActivity.java 204–237](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/LauncherActivity.java#L204-L237), [LauncherActivity.java 282–326](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/LauncherActivity.java#L282-L326), [DataPaths.java 12–36](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/DataPaths.java#L12-L36), [DataPaths.java 110–132](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/DataPaths.java#L110-L132), [main.cpp 375–388](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/src/main/main.cpp#L375-L388), [ui_saves.cpp 247–320](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/src/ui/ui_saves.cpp#L247-L320), [MainActivity.java 126–148](https://github.com/ogdanimal/Goemon64Recomp-Android/blob/367b1017907d08867d70a4b2e9730b21d75577ff/android/app/src/main/java/com/goemon64/recomp/MainActivity.java#L126-L148).

### Banjo: Recompiled

**ROM.** On Android 17 use the picker. Startup also probes /storage/<removable-volume>/ROMs/n64 and /storage/emulated/0/Download for Banjo-Kazooie (USA).z64 or banjo.z64, and its own external files for those names, baserom.us.z64 or other .z64 files. Candidates must be at least 16 MiB with NBKE revision 0 header, then the native runtime checks its 64-bit hash. The shipping manifest requests no shared-storage permission for loose ROMs.

**Saves.** Grant the same SAF folder to Banjo and Foldcade. Banjo mirrors banjo-kazooie.bin there and keeps the runtime file files/data/saves/bk.n64.us.1.0.bin. It also has manual import and export. Private config and mods use files/data.

**Launch.** SDL controller path and a real secondary-display Presentation. Preview extras are debug-gated. No release ROM extras.

**One-tap upstream change.** Accept ACTION_VIEW in BanjoSDLActivity at creation and on relaunch, and reuse the picker’s read-granted URI import. Latest release and push in November 2026.

**Evidence.** Medium confidence from APK manifest, certificate and source inspection. The source has a startup scan, but Android scoped storage and the shipping manifest make a Foldcade-written loose ROM unreliable. The runtime validates its 64-bit hash. Android build docs name baserom.us.v10.z64, whose SHA-1 is published by the [pinned decomp dependency](https://gitlab.com/banjo.decomp/banjo-kazooie/-/blob/351ca1580c10e550160ac11c77824fa9a498015e/README.md#L5-10). [Current release](https://github.com/dmillerzx/BanjoRecomp-Android/releases/tag/android-v0.1.8), [previous release](https://github.com/dmillerzx/BanjoRecomp-Android/releases/tag/android-v0.1.7), [BanjoSDLActivity.java 100–153](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L100-L153), [BanjoSDLActivity.java 205–216](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L205-L216), [BanjoSDLActivity.java 343–361](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L343-L361), [BanjoSDLActivity.java 465–500](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L465-L500), [BanjoSDLActivity.java 536–579](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L536-L579), [BanjoSDLActivity.java 637–735](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L637-L735), [BanjoSDLActivity.java 849–928](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/BanjoSDLActivity.java#L849-L928), [README.md 90–95](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/README.md#L90-L95), [main.cpp 768–778](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/src/main/main.cpp#L768-L778), [AndroidManifest.xml 1–23](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/AndroidManifest.xml#L1-L23), [DualScreenStatsManager.java 243–272](https://github.com/dmillerzx/BanjoRecomp-Android/blob/cfaf88cf502a390cc3ee0bbd512432d578b6424b/android/app/src/main/java/io/github/banjorecomp/DualScreenStatsManager.java#L243-L272).

### sm64coopdx

**ROM.** With the port’s all-files access grant, startup scans /storage/emulated/0/com.maniscat2.sm64coopdx/user for any .z64 matching the vanilla US MD5 and uses baserom.us.z64. Foldcade can write this folder through a tree grant. Without the port grant it uses Android/data/com.maniscat2.sm64coopdx/files/user and its picker.

**Saves.** With all-files access, com.maniscat2.sm64coopdx/user/sm64_save_file.bin and sm64config.txt are public. Without it they are under Android/data. Mods and DynOS data are maintained by the port.

**Launch.** SDL controller and Leanback launch support. No secondary display path identified. SDL forwards URI paths as drop events, which only open filesystem paths.

**One-tap upstream change.** Add ACTION_VIEW handling that streams content URIs to a temporary file and calls the existing native picker callback. Last Android release in June 2026, with a repository push in September.

**Evidence.** Medium confidence from APK manifest, certificate and source inspection. Source declares VIEW */*. The shipping APK has MAIN, Leanback and USB attachment. Even in source, the SDL drop handler opens a filesystem path. Only the picker result resolves content URIs. Public storage depends on the port’s all-files grant. [Current release](https://github.com/ManIsCat2/sm64coopdx/releases/tag/Av1.5.1), [previous release](https://github.com/ManIsCat2/sm64coopdx/releases/tag/Av1.5), [platform.c 304–323](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/platform.c#L304-L323), [platform.c 354–365](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/platform.c#L354-L365), [rom_checker.cpp 29–102](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/rom_checker.cpp#L29-L102), [gfx_sdl.c 244–259](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/gfx/gfx_sdl.c#L244-L259), [SDLActivity.java 431–439](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/platform/app/src/main/java/org/libsdl/app/SDLActivity.java#L431-L439), [SDLActivity.java 1834–1866](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/platform/app/src/main/java/org/libsdl/app/SDLActivity.java#L1834-L1866), [fs.h 8–14](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/fs/fs.h#L8-L14), [configfile.h 6–12](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/src/pc/configfile.h#L6-L12), [AndroidManifest.xml 83–112](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/platform/app/src/main/AndroidManifest.xml#L83-L112), [sm64.us.sha1 1–1](https://github.com/ManIsCat2/sm64coopdx/blob/99c8d21abe4d24649b508d0f216c4359ed5d2a7a/sm64.us.sha1#L1-L1).

### Perfect Dark

**ROM.** Pick a US .z64, preferably Rev 1. The launcher copies it to Android/data/com.perfectdark.port/files/data/pd.ntsc-final.z64 and validates MD5 on Play. Rev 0 is offered with a warning.

**Saves.** The 2.0.0 release notes locate eeprom.bin in Android/data/com.perfectdark.port/files. The engine uses pd.ini and the launcher stores imported mods in Android/data/com.perfectdark.port/files/mods/. The maintainer documents manual recovery before changing APK signers.

**Launch.** SDL physical controllers plus touch controls in 2.0.0. No secondary display path or ROM extras identified.

**One-tap upstream change.** Accept a read-granted ACTION_VIEW content URI in LauncherActivity and feed it to onRomPicked, then reuse normal hash validation. Last Android release and relevant source push in August 2026.

**Evidence.** Medium confidence from APK manifest, certificate and source inspection. The release tag points to the older port branch. The android-features branch matches the 2.0.0 manifest version and release features. The maintainer reports losing the old signing key. Treat this as a signer change, with save recovery before an uninstall. [Current release](https://github.com/izzy2lost/perfect_dark/releases/tag/2.0.0), [previous release](https://github.com/izzy2lost/perfect_dark/releases/tag/1.0), [LauncherActivity.java 39–60](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/src/main/java/com/perfectdark/port/LauncherActivity.java#L39-L60), [LauncherActivity.java 120–197](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/src/main/java/com/perfectdark/port/LauncherActivity.java#L120-L197), [LauncherActivity.java 215–243](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/src/main/java/com/perfectdark/port/LauncherActivity.java#L215-L243), [MainActivity.java 112–134](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/src/main/java/com/perfectdark/port/MainActivity.java#L112-L134), [build.gradle 24–29](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/build.gradle#L24-L29), [config.h 4–6](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/port/include/config.h#L4-L6), [ModManager.java 53–59](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/android/app/src/main/java/com/perfectdark/port/ModManager.java#L53-L59), [libultra.c 15–20](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/port/src/libultra.c#L15-L20), [fs.c 154–182](https://github.com/izzy2lost/perfect_dark/blob/289b8356280d8f5ae9889ec0df4b8353b14bc95b/port/src/fs.c#L154-L182).
