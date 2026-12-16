# Deeper integration candidates for rooted Thors (15 December 2026)

Goal: a player browses their RomM library, presses **A** and plays, saves sync, and nothing in between asks them to configure anything. This audit lists what Foldcade Thor could still take off their hands, ranked by how directly it serves that flow and how safely it can be done. It builds on the shipped plugin (0.11.0: save bridge, setting fixes, silent installs, app access, process stop) and doesn't repeat it.

Evidence comes from the user's Thor (LineageOS 24, read-only root inspection of installed emulators on 15 December) and from upstream source pinned to commits. **UNVERIFIED** marks claims that weren't confirmed in source or on device. Each item still needs its own source audit and device QA before it ships, as with [the save-sync candidates](save-sync-candidates.md).

## Summary

| Rank | Area | What the player gets | Risk | Status of evidence |
| --- | --- | --- | --- | --- |
| 1 | [Safe Close](#1-safe-close) | **Y › Close** never loses a save the game already made | Fixes a save-loss risk | Implemented. Thor checks below. No confirmed save-loss repro. |
| 2 | [No first-run dialogs](#2-no-first-run-dialogs) | First game in a fresh emulator starts without wizards or prompts | Low with one-time journaled edits | Dolphin usage-statistics answer done (Foldcade Thor 0.12.0); other wizards dropped or not needed |
| 3 | [Emulator self-updaters off](#3-emulator-self-updaters-off) | No update prompts at launch; updates stay verified and held | Low | Done for Hokkaido and PPSSPP (Foldcade Thor 0.12.0); Eden is link-out, others have no switch |
| 4 | [Firmware, keys and BIOS for the rest](#4-firmware-keys-and-bios-for-the-rest) | Switch 2, Wii U disc and Saturn games start without manual file placement | Medium (create-once writes) | Hokkaido done in Thor 0.15.0, melonDS dropped |
| 5 | [GPU drivers](#5-gpu-drivers) | Switch 2 and other heavy games run on a driver that works on the Thor | Medium (supply chain) | Hokkaido done (Foldcade Thor 0.13.0); others paths verified |
| 6 | [Full GameNative library](#6-full-gamenative-and-droiddeck-libraries) | Installed Steam, GOG and Epic games appear without exports | Low (read-only) | Implemented for GameNative |
| 7 | [RetroAchievements sign-in once](#7-retroachievements-sign-in-once) | One sign-in covers RetroArch, PPSSPP, Dolphin, Flycast and ARMSX2 | Medium (credential handling) | Implemented (Foldcade Thor 0.16.0). Stores verified on device |
| 8 | [Saves root can now reach](#8-saves-root-can-now-reach) | Sync for Swap2-Native, Pizza Boy, My Boy!, Redream, Yaba Sanshiro and private-storage recomps | Medium per emulator | Swap2-Native done (Foldcade Thor 0.17.0); the others aren't installed on the Thor to probe |
| 9 | [Dual-screen layouts](#9-dual-screen-layouts) | melonDS puts the touch screen on the bottom panel automatically | — | Dropped: melonDS already maps both Thor screens |

[Not recommended](#not-recommended) lists ideas that were checked and rejected.

## 1. Safe Close

**Implementation update.** On a rooted Thor, Close and Restart first clear Dolphin’s task. A resolved GameCube folder card must stay quiet for three seconds before Foldcade stops a live Dolphin process. If the card is still changing at read-back, Foldcade keeps the return pending and skips capture and upload until a quiet retry. For Wii, raw cards and unresolved GameCube cards, Foldcade gives Dolphin five seconds after the clear to close its files, then stops a confirmed live process so it releases the disc. This delay cannot verify a flush. The table below describes the original risk.

**Original risk.** With Foldcade Thor, **Y › Close** and **Restart** used to force-stop the emulator (`app.stop`, `am force-stop`). A game can finish saving while bytes are still in the emulator’s memory. Close runs while the emulator sits paused behind Foldcade, and several emulators stop their flush timer while paused. A force-stop then drops the save, or leaves a half-written card that the next sync uploads to RomM.

**Close policy.** Close and Restart share the same decision for a tracked emulator. Foldcade clears the task behind Home so Android can call the game activity’s shutdown code. It keeps new launches behind save read-back. With device control, read-back after a task clear waits for three quiet seconds within the settling limit. A live process alone cannot tell us whether a game is still running. DuckStation’s menu can stay alive after the game activity is destroyed.

| Emulator | When an in-game save reaches disk | Force-stop risk after the game says "saved" | Hook another app can use |
| --- | --- | --- | --- |
| Flycast | `fwrite` per VMU block, no `fflush` until the game unloads ([maple_devs.cpp](https://github.com/flyinghead/flycast/blob/3ca60892cc2d852cec41a49f9398ec0cf22ed15b/core/hw/maple/maple_devs.cpp#L692-L710)) | **High.** The last block stays in stdio until unload. A partial VMU is plausible | None |
| DuckStation | 5 emulated seconds after the first dirty sector ([memory_card.cpp](https://github.com/stenzek/duckstation/blob/4e65f1d5d0a66c3708d8f732c720891be109061a/src/core/memory_card.cpp#L509-L517)); the timer stops while paused | **High if the Android build pauses in the background.** On the Thor, CPU time stopped advancing behind Home. Android shutdown and flush behavior remain unverified | None |
| ARMSX2 | 2 emulated frames after the last write; pausing the VM freezes the countdown ([MemoryCardFolder.cpp](https://github.com/ARMSX2/ARMSX2/blob/cac1c8fa6393fd60d6086fde5d243c8cafc7fac2/pcsx2/SIO/Memcard/MemoryCardFolder.cpp#L1123-L1135)); Android `onPause` pauses the VM | Low (about 33 ms window) but real | In-process `FlushNow` only |
| Azahar | `fflush` only when the guest asks or closes the file ([disk_archive.cpp](https://github.com/azahar-emu/azahar/blob/6d60f10b92ba2988eb34b0053fca799b21f7f748/src/core/file_sys/disk_archive.cpp#L30-L40)) | Medium: the stdio tail until close | None |
| Eden | `fwrite`; the guest `Flush` is a no-op ([fs_i_file.h](https://github.com/eden-emulator/mirror/blob/66dd75087d4d148507c84179130379a35e0884e7/src/core/file_sys/fsa/fs_i_file.h#L143-L146)) | Medium: until the file closes. Commit-based games likely close first (UNVERIFIED) | None |
| Dolphin (GC folder) | Flush thread 1 s after the last block write ([GCMemcardDirectory.cpp](https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Core/HW/GCMemcard/GCMemcardDirectory.cpp#L261-L287)) | Low: safe after about 1 s with the process alive | None |
| Dolphin (Wii NAND) | [File writes](https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Core/IOS/FS/HostBackend/File.cpp#L110-L164) use [`fwrite`](https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Common/IOFile.h#L70-L95) until the game closes the file | Medium (not synced today) | None |
| melonDS | Saver thread 2 s after the frame that dirties SRAM, also while paused ([SaveManager.cpp](https://github.com/rafaelvcaetano/melonDS-android/blob/909647ba95ce903797e0112fedae570732bfd9cc/app/src/main/cpp/SaveManager.cpp#L145-L161)) | Low: safe after about 2 s | None |
| PPSSPP | `write()` during the guest write | None | None |
| EX family | 127 frames, or at once from the background hook ([EmuApp.cc](https://github.com/Rakashazi/emu-ex-plus-alpha/blob/1c12fac5ce49badaadff2e2f210dcc30b89f4943/EmuFramework/src/EmuApp.cc#L318-L323)) | Low. NES.emu wrote the test battery file on background on the Thor | None |
| RetroArch | 10 s Android autosave, plus a full SRAM write before `onPause` returns ([android_input.c](https://github.com/libretro/RetroArch/blob/08c8fd9e6b8f78c0514263d181cdddd1e6b1e8a9/input/drivers/android_input.c#L815-L837)) | None after backgrounding | UDP `SAVE_FILES`, `QUIT` on port 55355 when `network_cmd_enable` is on (default off) |

**Exceptions and timing**

- **Flycast** needs an unloaded VMU. If the save bridge cannot confirm the bound card is closed and the process may still be running, both actions leave the game alone and point to **Close Game** in Flycast. Without a bound card, Foldcade clears the task normally.
- **Dolphin and melonDS** get three seconds before task clearing so their background writers can run. Only Dolphin GameCube with a resolved folder card gets a fallback stop. Foldcade samples the game’s save bytes for three quiet seconds after task clearing, within the eight-second settling limit. Any change or unreadable sample resets the quiet period. The same run must still be paused, Home visible and the plugin must confirm the process is alive. The task clear closes the game and triggers read-back even if the fallback cannot run. If Dolphin is still running, read-back gives the same folder card another chance to settle under the same conditions. Until the process exits or the stop succeeds, Foldcade withholds Restart and keeps Close available. Wii and raw or custom cards get five seconds, then the same guarded stop.
- **PPSSPP** keeps the direct stop. For **Close and Restart**, **DuckStation, ARMSX2, Azahar, Eden, EX, Wii and other players** use task clearing without a forced stop. Separate setup confirmations can still stop Azahar, Eden or Flycast. The existing RetroArch and external-storage N64 exclusions still apply.

**Thor checks, 15 December 2026.** Castlevania in DuckStation stopped accumulating CPU time behind Home. Android called `EmulationActivity.onDestroy` on task clear. Restart created a new activity in the same process. A folder mismatch prevented a synced card test. An original NES.emu test program wrote a signature and boot counter to SRAM. Restart preserved the first save and the second boot incremented the counter. Close preserved the second file byte for byte. A test GDI in Flycast kept its VMU descriptor open through both refused actions. Resume returned to the same activity. Android Back opened the menu. **Close Game** released the card and Foldcade could then close the task. A separate fixture with no bound card closed from Flycast’s game list while the process stayed alive. A test GameCube image left Dolphin holding the disc after a task clear. The quiet-card fallback let Restart open a fresh process. With a matching GCI changing through the first wait and then settling during read-back, both Close followed by A and Restart opened fresh Dolphin processes. With writes continuing through both waits, Restart kept Dolphin alive and left **Y › Close** available. After the writer stopped, Close released the disc and all three test files retained their final hashes. No Wii title was available for a device check.

These tests establish lifecycle behavior and local file preservation. They did not reproduce lost progress from a completed commercial game save or verify a new RomM upload. The remaining players rely on the source evidence above.

## 2. No first-run dialogs

**Implemented in Thor 0.12.0.** Foldcade declines an unanswered Dolphin analytics prompt in an existing INI before launch. A missing file still needs initialization. The journal is separate from Slot A. Azahar, Eden and Hokkaido game intents target EmulationActivity directly, so Foldcade leaves main-screen setup and folder or keys requirements alone. [Fractal’s welcome flow](https://github.com/dfdx047/Fractal/blob/fe6cb383/src/android/app/src/main/java/dev/dfd/fractal/welcome/WelcomeScreen.kt#L400-L437) takes its own persistent game-folder grant. Foldcade does not mark that work complete. No launch-blocking runtime permission request was established, so no grants were added.

Fresh installs show wizards and prompts that stand between **A** and the game. Foldcade already does the real work several of them exist for (All files access, BIOS, save folders), so the remaining dialogs are only flags. Each edit would be a one-time, journaled `settingFixes` entry like the existing ones, applied only when the wizard's work is already done.

| Emulator | Interruption on a direct game launch | Flag that records it as done | Notes |
| --- | --- | --- | --- |
| Dolphin | Usage-statistics prompt. Foldcade launches through `TvMainActivity`, which runs `StartupHandler` | `Config/Dolphin.ini` `[Analytics]` `PermissionAsked=True`, `Enabled=False` ([Analytics.kt](https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Android/app/src/main/java/org/dolphinemu/dolphinemu/utils/Analytics.kt#L20-L34)) | Choose "no" for the player; never opt them in |
| Azahar | Setup fragment (user folder, games folder) | Default prefs `FirstApplicationLaunch=false` ([MainActivity.kt](https://github.com/azahar-emu/azahar/blob/6d60f10b92ba2988eb34b0053fca799b21f7f748/src/android/app/src/main/java/org/citra/citra_emu/ui/main/MainActivity.kt#L322-L328)) | The user folder is a SAF grant the wizard creates. Skip only once a user folder exists. Otherwise the folder prompt follows anyway |
| ARMSX2 | Onboarding (BIOS, ROM folder, renderer) | `ARMSX2.xml` `setupComplete=true`, `bios=<path>`. It is adopted automatically when a real BIOS is present ([MainActivityRuntime.kt](https://github.com/ARMSX2/ARMSX2/blob/cac1c8fa6393fd60d6086fde5d243c8cafc7fac2/platforms/android/app/src/main/java/com/armsx2/runtime/MainActivityRuntime.kt#L2054-L2094)) | Placing the RomM BIOS before the first launch is enough. No pref edit needed |
| Eden, Hokkaido | Setup fragment, then a missing-keys dialog | `FirstApplicationLaunch=false`; keys from item 4 | Whether a game intent bypasses setup is UNVERIFIED |
| Fractal | Welcome route blocks the game list | `files/datastore/appSettings.json` `guiSettings.onboardingCompleted=true` | Reuses the JSON writer from `fractal.gamepadScreen` |
| Swap2-Native | First-run guide | `tutorial` prefs `introduced_v1=true` | Skipped anyway once its library has a game |
| RetroArch | Welcome and asset download | `rgui_show_start_screen = "false"` | Not shown on content launches; skip |

Runtime permissions are a second source of prompts. On the Thor, Eden, Hokkaido, melonDS, Azahar, Fractal, Xendroid+ and RetroArch all lack `POST_NOTIFICATIONS`, and Eden, Hokkaido and Xendroid+ lack `BLUETOOTH_CONNECT`. The research found these requested on demand, not at game start, so `pm grant` is worth doing only for prompts a device run actually shows during a launch. Never grant camera, microphone or location blindly.

## 3. Emulator self-updaters off

Foldcade installs verified builds with a two-day hold. Emulators' own updaters skip both checks, and their prompts interrupt launches.

| Emulator | On the Thor today | Off switch |
| --- | --- | --- |
| Eden | `enable_update_checks=true` | `config/config.ini` `enable_update_checks=false` ([android_settings.h](https://github.com/eden-emulator/mirror/blob/66dd75087d4d148507c84179130379a35e0884e7/src/android/app/src/main/jni/android_settings.h#L64-L65)) |
| Hokkaido | `enable_update_checks=true` | Same key and file |
| PPSSPP | `CheckForNewVersion = True` | `ppsspp.ini` `[General]` `CheckForNewVersion=False` |
| Xendroid+ | Update sheet at cold start, skipped when a game launch is being handed off | No switch. Ask upstream |
| Fractal | Notification, at most every 6 h, doesn't block | No switch. Ask upstream |
| Swap2-Native | Dialog on every cold start; "Later" doesn't persist | No switch. Ask upstream for a persistent "Later" |

**Implemented in Thor 0.12.0.** Each updater has a separate journal. Foldcade checks the Android installer, catalog, signing key and automatic update switch before applying. It restores the original when management ends and offers **Restore original** on the emulator page. Eden is currently a link-out, so its fix stays dormant. Hokkaido and Eden need both the Android flag and its `\default` marker set to false. Free PPSSPP requires its private Memory Stick selection to point to the standard primary PSP folder. Gold and custom roots are excluded.

## 4. Firmware, keys and BIOS for the rest

Foldcade already places firmware for DuckStation, ARMSX2, aPS3e (`PS3UPDAT.PUP`), Eden and RetroArch. The gaps:

- **Hokkaido implemented in Foldcade Thor 0.15.0.** Before launch, Foldcade checks the installer and catalog signer, then fetches missing files from RomM’s Switch 2 firmware, falling back to Switch per file. The plugin checks the format and publishes `keys/prod.keys` only if absent and a staged directory of NCAs only over an empty or missing `nand/system/Contents/registered`. Hokkaido must be stopped. Pokopia reached its title screen on Turnip with the Switch files from RomM and firmware 23.0.1. Banana Native doesn’t read these files.
- **melonDS dropped.** DS games already run with the built-in BIOS. DSi requires [a configured BIOS directory](https://github.com/rafaelvcaetano/melonDS-android/blob/909647ba95ce903797e0112fedae570732bfd9cc/app/src/main/java/me/magnum/melonds/domain/services/EmulatorLaunchPreconditionChecker.kt#L73-L76) that [melonDS itself gets permission to use](https://github.com/rafaelvcaetano/melonDS-android/blob/909647ba95ce903797e0112fedae570732bfd9cc/app/src/main/java/me/magnum/melonds/ui/settings/preferences/BiosDirectoryPickerPreference.kt#L31). Placing files alone can’t grant access.
- **Fractal:** disc keys in `keys.txt` for `.wux`, `.wud` and `.iso`. Only if RomM stores them as firmware. Append missing lines, never rewrite.
- **Flycast** (`dc_boot.bin`, `dc_flash.bin`) and **Yaba Sanshiro / Saturn.emu** (Saturn BIOS): optional for most games, so lower priority.
- **aPS3e:** the PUP is placed, but installing it still runs in aPS3e. Don't fake `dev_flash/.installed`: that only hides the toast, and games still won't boot.

## 5. GPU drivers

In December 2026 QA, Hokkaido crashed Switch 2 games on the Thor's stock Qualcomm driver (512.676.53) within seconds and ran them only on Mesa Turnip. The Thor already holds a hand-installed Turnip for Hokkaido and a per-game Turnip in ARMSX2. All of these emulators accept AdrenoTools packages (`meta.json` plus a `.so`, [ADPKG.md](https://github.com/bylaws/libadrenotools/blob/8fae8ce254dfc1344527e05301e43f37dea2df80/tools/ADPKG.md#L10-L21)), but each stores and selects them differently:

| Emulator | Installed driver | Selection |
| --- | --- | --- |
| Hokkaido | Zip in `Android/data/…/files/gpu_drivers/`, unpacked privately (`files/gpu_driver/` for its own engine, `files/gpu_drivers/<name>/` for Banana Native) | `config/config.ini` `[GpuDriver] driver_path` (global, or per game in `config/custom/<titleId>.ini`). Banana Native's `launcher.xml` `gpu_driver@<titleId>` is rewritten from it at every start ([HokkaidoBridge.prepareStart](https://github.com/pavelgajdo/Hokkaido/blob/6802ad46d5dd549d6d730fdb79ae61c027685791/src/android/banana/src/main/java/dev/nxnative/android/HokkaidoBridge.java#L321-L346)) |
| Eden | Zip in user dir `gpu_drivers/`, active one extracted to private `files/gpu_driver/` | `driver_path` (global or per-game config) |
| ARMSX2 | Private `files/drivers/<id>/` | `customDriverId` in `config.global` or per-game JSON |
| aPS3e | `<dataDir>/aps3e/aps3e/driver/<name>/` | `config.yml` `Use Custom Driver`, `Custom Driver Library Path` |
| Xendroid+ | Directory with `meta.json` | `Vulkan|vulkan_lib_path`, global and per game |
| Fractal | `customDrivers/<uuid>/` | `settings.xml` `custom_driver_path`; per-title key UNVERIFIED |
| Azahar | Private `files/gpu_driver/` only, no selection key | Installing replaces the directory |

Proposal: a Foldcade driver catalog with one Thor-tested Turnip per emulator, pinned by SHA-256 in Foldcade's own catalog because the usual source ([K11MCH1/AdrenoToolsDrivers](https://github.com/K11MCH1/AdrenoToolsDrivers)) publishes unsigned repacks. A driver is executable code loaded into the emulator, so this needs the same supply-chain care as APK installs. Never replace a driver the player chose.

**Done for Hokkaido (Foldcade Thor 0.13.0).** Foldcade pins one asset, [Banners-Turnip v27.0.0-20261212](https://github.com/The412Banner/Banners-Turnip/releases/tag/v27.0.0-20261212) (`Turnip-v27.0.0-20261212.zip`, 2,597,027 bytes, SHA-256 `675cf8e3…b32b30e0`), by URL, size and hash. It is Mesa `main` at `8314cf0` built for KGSL by that project's GitHub Actions; GitHub's asset digest matches, but there is no build attestation or signature, so the pin rests on the hash and on the Thor QA. The plugin pins the same size and hash, places the file create-once as `foldcade-turnip-v27.0.0-20261212.zip` in Hokkaido's drop folder, and sets `driver_path` as a journaled launch fix (`hokkaido.gpuDriver`) with **Restore original**. It is global, not per game: every Switch 2 game tried on the Thor crashed on the stock driver. It applies only when Hokkaido has the catalog's signer, `driver_path` is the untouched default (`driver_path\default=true`, empty) and the drop folder holds no other driver. Qt writes the same pair when a player picks System in Hokkaido, so an empty folder is what shows the player never had a driver to pick. The plugin remembers a driver of the player's once it has seen one, for that install, so a later System pick with the folder emptied still isn't Foldcade's to change. If the player deletes Foldcade's file while it is selected, Foldcade restores the original setting before the next launch and never places the file again. Per-game overrides are left alone and win. A newer Turnip is a reviewed catalog change, so the two-day release hold doesn't apply.

## 6. Full GameNative and DroidDeck libraries

Foldcade Thor 0.14.0 adds `library.gamenative`. It queries a private copy of GameNative’s Room database and sidecars on schema versions 30 and 31. The host merges installed Steam, GOG and Epic games with shortcuts and exports and uses the explicit [shortcut launch intent](https://github.com/utkarshdalal/GameNative/blob/69ae9509994f04cac69a52db950adf03813077ce/app/src/main/java/app/gamenative/utils/ShortcutUtils.kt#L88-L154). Other stores and unknown schemas keep the [manual paths](integrations/gamenative.md).

DroidDeck has no database. Installed games are Steam `appmanifest_<appid>.acf` files, launched with `steam://rungameid/<id>` ([Library.kt](https://github.com/Droid-Deck/DroidDeck/blob/1121c0c801596c9f0cd1d5e24188a224ce0fa643/app/src/main/java/com/droiddeck/launcher/frontend/Library.kt#L151-L162)). Root is needed only if those manifests are in private storage.

## 7. RetroAchievements sign-in once

Implemented with Foldcade Thor 0.16.0 (`cheevos.*`). The player signs in once from **Settings › Library › RetroAchievements**, typed on the Thor. Foldcade calls RA `login2` over HTTPS and keeps only the token. A phone page was dropped: it would send the password over the Wi-Fi in the clear, and unlike an API key, a password can't be revoked. The plugin writes fixed keys before each launch and once after sign-in. An emulator signed in to another account is left alone. Signing out of Foldcade leaves the emulators signed in: an earlier **Sign out everywhere** that undid the writes kept finding edge cases, such as shared PPSSPP files surviving a reinstall, and each emulator already has its own sign-out. [How it works for players](thor.md#retroachievements)

| Emulator | Store on the Thor | Hardcore default |
| --- | --- | --- |
| RetroArch | `retroarch.cfg` `cheevos_username`, `cheevos_token`, `cheevos_enable` | On |
| PPSSPP | `PSP/SYSTEM/ppsspp.ini` `[Achievements]` `AchievementsUserName`, `AchievementsEnable`. The token is read only from `ppsspp_retroachievements.dat` beside it (`NativeLoadSecret`), never from the INI | On |
| Dolphin | `Config/RetroAchievements.ini` `[Achievements]` `Username`, `ApiToken`, `Enabled` | On |
| Flycast | `emu.cfg` `[achievements]` `UserName`, `Token`, `Enabled` | Off |
| ARMSX2 | `achievements.ini` (its secrets layer) `Username`, `Token` in the data folder its `systemDir` preference names (`/sdcard/ARMSX2` on this Thor). ARMSX2 copies `Username` into `PCSX2-Android.ini` at start. Achievements start on for Android | Off |
| DuckStation | Token encrypted with a username-derived key | Not supported |

Device QA on 15 December wrote a fake account to all five, after a refused write while RetroArch was running.
- **Starts:** each emulator still started. PPSSPP tried to sign in with the written token, which RA refused as expected.
- **Sign-in form:** sent a fake password to `login2` once and showed **Wrong username or password.**

## 8. Saves root can now reach

The [save-sync audit](save-sync-candidates.md) parked several emulators because their saves couldn't be reached or their format couldn't be verified. Root changes the first part and makes the second checkable on device:

- **Swap2-Native:** Foldcade Thor 0.17.0 exposes the committed `files/saves/<title ID>` folder. Fire Emblem Fortune’s Weave wrote `000/Auto` and `000/Global` on the Thor and read a Hokkaido save in the same format. Both players share Hokkaido’s RomM slot. Custom folders and separate device saves stay out of sync.
- **Pizza Boy GBA/GBC/SC, My Boy!, My OldBoy!, Redream, Yaba Sanshiro 2:** no public source. A read-only root probe after a known in-game save can establish the active folder, file names and RTC companions. That is the evidence the audit required before declaring a format.
- **Recomps with private saves** (Phantom Hourglass, Spirit Tracks): same approach, one port at a time.
- Non-root gaps still open: Dolphin Wii NAND and RVZ, Flycast CHD/CDI/CUE, DuckStation serial-named cards.

## 9. Dual-screen layouts

Dropped. melonDS Android already lays out both Thor screens itself: it treats the Thor's two built-in displays as one device ([AynThorLayoutDisplayMapper.kt](https://github.com/rafaelvcaetano/melonDS-android/blob/909647ba95ce903797e0112fedae570732bfd9cc/app/src/main/java/me/magnum/melonds/impl/layout/devicemapper/AynThorLayoutDisplayMapper.kt#L15-L34)), and its layouts live in `files/layouts.json` with only the selected id in prefs. There's no setting for Foldcade to fix. Azahar and Fractal keep their Thor setup.

## Not recommended

- **Battery-optimization exemptions and standby buckets.** Several emulators sit in the *restricted* bucket on the Thor, but buckets limit jobs and alarms, not foreground play, and don't stop the low-memory killer that ends paused emulators. No benefit for the flow.
- **Syncing save states.** They are tied to emulator versions and override restored in-game saves, the same failure EX Launch Mode and Flycast Auto Load State already had to be fixed for.
- **Controller remapping.** The Thor's pad reports as an Xbox Wireless Controller, and Dolphin already bound it on its own. DuckStation's README says an external controller needs mapping. Check that on device before doing anything.
- **Faking updater "skip" prefs** in Xendroid+ or Swap2-Native. Brittle. Ask upstream for a switch instead.
- **Faking aPS3e's firmware marker.** See item 4.

## Small fixes found along the way

- [recomps.md](integrations/recomps.md) still says Android asks before installing port updates. Recomps go through the same catalog as emulators, which installs through Foldcade Thor without a prompt. Check on device and update the guide.
