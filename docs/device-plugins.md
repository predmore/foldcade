# Device plugins

Device protocol 1. Foldcade owns this MIT contract. A **device plugin** is a separate installed app that gives Foldcade typed controls over hardware Android doesn't expose to apps: a fan, controller lights, per-screen backlight and panel power. The first is Foldcade Thor (`app.foldcade.thor`, Apache-2.0, [predmore/foldcade-thor](https://github.com/predmore/foldcade-thor)), which drives the root CLIs of [thor-features](https://github.com/Wingdom/thor-features) on the AYN Thor.

Play plugins ([APK plugins](apk-plugins.md)) call **into** Foldcade's broker. A device plugin is the reverse: **Foldcade calls the plugin**. The plugin may hold root, so it authenticates Foldcade, and it accepts only the typed actions below, never a command string. Foldcade itself never holds root and never runs `su`.

With no device plugin installed, without consent, or with a plugin that reports no capability, Foldcade looks and behaves exactly as it does without this protocol.

## 1. Declaring a device plugin (plugin manifest)

The plugin exports a device `ContentProvider` with this intent filter and metadata:

```xml
<provider android:name=".FoldcadeDeviceProvider"
    android:authorities="app.foldcade.thor.device"
    android:exported="true">
    <intent-filter>
        <action android:name="app.foldcade.plugin.action.DEVICE" />
    </intent-filter>
    <meta-data android:name="app.foldcade.plugin.PROTOCOL" android:value="1" />
    <meta-data android:name="app.foldcade.plugin.DEVICE" android:value="ayn-thor" />
</provider>
```

| Key | Value |
| --- | --- |
| `PROTOCOL` | Integer. The highest device protocol the plugin speaks. The host ignores a missing, unparsable or sub-1 value. A plugin above the host's version is used at the host's version. |
| `DEVICE` | The device the plugin controls. Protocol 1 knows `ayn-thor`. The host lists a plugin with an unknown device as unsupported and never calls it beyond `state`. |

The authority is the plugin's package name plus `.device`. The host finds device plugins with `PackageManager.queryIntentContentProviders(Intent(ACTION_DEVICE), GET_META_DATA)`, and declares the action in its manifest `<queries>`. It looks again whenever a package is added, replaced or removed.

## 2. Identity and consent (host)

Identity, the plugin card, the Verified mark, and grants work exactly as in [APK plugins §2](apk-plugins.md#2-identity-and-consent-host): package plus current signer set. A device plugin asks for one scope, `device`. Its switch reads "Control this device", with the caption "It can set the fan, lights and screens, and look after your emulators: link their saves for RomM, set them up, install and update them, give them access and close them when you ask. It sees when games with their own fan setting start and stop."

The Foldcade Thor card reads "Fan, lights and screens, plus emulators that sync with RomM and set themselves up."

The host calls only a device plugin that holds the `device` grant. At most one device plugin is used: the one granted most recently.

## 3. Caller check (plugin)

Every `call()` first checks its caller. The plugin:

1. Reads `getCallingPackage()` (the `ContentProvider` method, which Android ties to the binder uid) and requires it to be `app.foldcade` or `app.foldcade.debug`.
2. Requires `Binder.getCallingUid()` to equal that package's uid.
3. Reads that package's current signers (`GET_SIGNING_CERTIFICATES`, `signingInfo.apkContentsSigners`, SHA-256 of each) and requires the set to equal the set pinned for that package name, exactly.

Anything else gets `{ok: false, error: "not_allowed"}` and no root work. `query`, `insert`, `update`, `delete` and `openFile` are refused for every caller.

Foldcade Thor pins `app.foldcade` to Foldcade's release certificate (`36f68830…e6581ff`) and `app.foldcade.debug` to the maintainer's debug certificate (`b8069324…74f36bd2`). A fork that wants its own debug Foldcade to drive the plugin adds its digest to the plugin and builds it.

## 4. Methods

`ContentResolver.call(Uri.parse("content://<authority>"), method, arg, extras)`, off the main thread. Every reply is a `Bundle` with boolean `ok`; when false it holds `error` (below) and `message` (English, for logs). The provider doesn't throw for expected failures. Calls are serialised in the plugin: one root command runs at a time.

| Method | Arguments | Reply when `ok` |
| --- | --- | --- |
| `state` | extras `refresh` (boolean, optional) | The state bundle below. Capabilities are probed on the first call and when `refresh` is true; values are read fresh every call. |
| `app.grant` | `arg` = `usage` or `settings` for Foldcade, or `files` for Foldcade or an installed third-party app declaring `MANAGE_EXTERNAL_STORAGE`; extras string `package` | `granted` (boolean) |
| `app.status` | `arg` = installed third-party package other than Foldcade or the plugin | `running` (boolean, any process of the package) |
| `app.install` | Null `arg`. Extras `package` (String), `sha256` (64 lowercase hex digits for the verified APK) and `apk` (read-only ParcelFileDescriptor for a regular file at offset zero). | `versionCode` (long) after checking the installed version, signers and Foldcade as installer of record. |
| `app.stop` | As for `app.status`, excluding the Home app and Magisk | Force-stops the app. `running` (false) |
| `firmware.status` | `KEYS` or `FIRMWARE` | With `firmware.hokkaido`, returns `needed` for a missing Hokkaido prod.keys or a missing or empty registered folder. Returns `needed=false` until Hokkaido creates its files directory. |
| `firmware.install` | Same argument and `file` (read-only ParcelFileDescriptor) | Rechecks the destination and format while Hokkaido is stopped. Creates only missing files. Returns `bad_request` for a refused file format so the host can skip that download on later launches. |
| `library.gamenative` | None | Installed games from GameNative, as described below. |
| `shaders.status` | `arg` = Switch 2 title ID, 16 uppercase hex digits, no extras | `state`: `none` (no Banana Native pack), `partial` (shaders are built during play) or `full` (the whole set is built). |
| `shaders.open` | No `arg`, one int extra `display` | Opens Banana Native's launcher on that display. `ok` once Android started it. |
| `settings.status` | `arg` = fix ID, string extra `package` | Emulator setting and setup status below. |
| `settings.apply` | Same, optional boolean extras `closeIdle`, `again`, `hostChecked` | Setup status after applying or keeping the current value. |
| `settings.restore` | Same as status, optional boolean extra `closeIdle` | Setup status after undoing the latest change. |
| `cheevos.status` | `arg` = a package in `cheevosPackages`, no extras | The emulator's RetroAchievements sign-in, below. |
| `cheevos.apply` | Same, with exactly two string extras: `user` (2–20 letters and digits) and `token` (16–31 letters and digits) | Sign-in after writing, or keeping it. Never replaces another account, or a token Foldcade didn't write. |
| `fan.set` | `arg` = `quiet`, `balanced` or `performance` | The state bundle. |
| `lights.set` | `arg` = `off`, `charge`, `breathe` or `usb` | The state bundle. |
| `brightness.set` | `arg` = `top` or `bottom`; extras float `level`, 0–1 | `level` (float, as applied after clamping to 0.01–1). Kept small so a held D-pad can call it repeatedly. |
| `screens.set` | `arg` = `dual`, `top` or `bottom` | The state bundle. |
| `game.begin` | extras `fan` = `quiet`, `balanced` or `performance` | The state bundle. |
| `game.end` | none | `restored` (boolean: an override was active and has ended), plus the state bundle. |

### The state bundle

| Key | Type | Meaning |
| --- | --- | --- |
| `protocol` | int | The plugin's device protocol. |
| `device` | String | As the manifest's `DEVICE`. |
| `root` | String | `granted`, `denied` (the root manager refused this app), or `absent` (no `su`). |
| `capabilities` | String[] | Which of `fan`, `lights`, `brightness`, `screens`, `gameFan`, `saves`, `apps`, `settings`, `install`, `firmware.hokkaido`, `library.gamenative`, `cheevos`, `shaders` work now. Empty unless `root` is `granted`. |
| `settingFixes` | String[] | Fix IDs with at least one eligible installed emulator. Requires `settings`. |
| `cheevosPackages` | String[] | Installed emulators RetroAchievements sign-in supports (0.16.0). Requires `cheevos`. |
| `saveRoots` | String[] | Roots available with `saves`. Foldcade Thor 0.2.0 offers `hokkaido`. Version 0.4.0 adds `android-data` and 0.8.0 adds `appdata`. |
| `savePackages` | String[] | Installed packages served by any available tree (0.4.0). A package can have only private settings. Android/data discovery requires the tree and a reachable directory. |
| `fan` | String | Present with `fan`. The tier in force: `quiet`, `balanced`, `performance`, or `default` (stock trip points). |
| `fanBaseline` | String | Present with `fan`. The tier the user chose: equal to `fan`, except during a game override, when it is the tier `game.end` restores. |
| `fanGame` | String | Present only while a game override is active: its tier. |
| `lights` | String | Present with `lights`: `off`, `charge`, `breathe` or `usb`. |
| `brightnessTop`, `brightnessBottom` | float | Present with `brightness`: each panel's level, 0–1. |
| `screens` | String | Present with `screens`: `dual`, `top` (bottom panel off) or `bottom` (top panel off). |

Error codes: `not_allowed` (caller check), `no_root`, `unsupported` (the capability isn't there), `bad_request` (unknown method or value), `needs_color` (`lights.set` only: the mode needs a stick color and every stick LED color is black), `failed` (the CLI failed, or read back a different value), `internal`.

### GameNative library

With root and `app.gamenative` enabled for user 0, `library.gamenative` returns parallel arrays of up to 1,000 games. Each row has a store in `sources` (String[], STEAM, GOG or EPIC), a positive local launch ID in `ids` (int[]) and a title in `titles` (String[], at most 160 UTF-16 units each). Empty arrays mean no installed games. An unreadable or incompatible database returns `ok=false` and `error=unknown`. Foldcade restores the last successful list from `gamenative/installed.txt` before settling Home. Failed reads leave it intact. A confirmed empty list, a rooted plugin reporting no capability, or removal of the standard GameNative package clears it. Home normally checks at most every 30 seconds, with immediate checks on return from GameNative or when device support changes. Shortcuts and exports remain available independently.

### RetroAchievements sign-in

Foldcade Thor 0.16.0 offers `cheevos` to Android user 0 with root and a supported emulator. Foldcade sends the token only with `cheevos.apply`, before a launch and once after sign-in. The plugin never returns or logs it. A reply has these fields:
- `ok`.
- `state`:
  - `signedIn`: a username and a token.
  - `signedOut`: no token, even when a username is kept.
  - `missing`: before the emulator's first start.
  - `unknown`: settings it doesn't edit, or a token with no username that Foldcade didn't write.
- `user`: the emulator's username, whenever it has one.
- `changed`: whether this call wrote anything.

There's no sign-out call. Signing out of Foldcade only forgets its token, and never calls the plugin: the emulators stay signed in, and each has its own sign-out. A running emulator makes `apply` return `busy` when it would write. The plugin's README lists each emulator's files and keys.

### Emulator settings

Foldcade Thor 0.5.0 offers `settings` to Android user 0 with root and a supported emulator. Foldcade requires both the capability and a known fix ID. The first fix, `ex.launchNoState`, sets Launch Mode to Main Slot (No State) in `com.explusalpha.{GbaEmu,GbcEmu,NesEmu,Snes9xPlus,MdEmu}` from versionCode 16010585. Every call names exactly one package. The plugin owns all paths, keys and values.

Successful replies carry `state` (right, wrong, missing, shadowed or unknown), `phase` (none, kept, applied, restored or failed), booleans `running`, `canRestore`, `stranded` (false for EX and Fractal), and `version` (long versionCode). The plugin keeps the original and the journal per fix, package and install. A missing config resets the journal. Restore reverses only the option changed by the latest setup.

Settings reads status only. Before play Foldcade applies a new fix once, even if the current value only needs recording as kept. An actual change posts one R1 notice. **Settings › Emulators › RomM saves setup** offers **Restore original**. A later change or restore stands until the player chooses **Set up again** (`again=true`).

Foldcade Thor 0.7.0 adds five fixes that switch save locations. A per-game override returns `shadowed` and blocks setup. An inconclusive scan can return `unknown` with a string `detail`. Both keep manual instructions available.

| Fix ID | What Foldcade checks before automatic setup |
| --- | --- |
| `melonds.saveNotBesideRom` | Ask before switching away from saves beside DS games |
| `duckstation.cardPerGame` | Cards in the resolved memory card folder |
| `dolphin.slotAFolder` | The plugin checks raw Slot A cards |
| `retroarch.saveSorting` | Ask before changing save sorting |
| `armsx2.perGameCardOff` | Serial cards in the configured memory card folder |

Foldcade Thor 0.10.0 adds two fixes. Neither sends `hostChecked`.

- `fractal.gamepadScreen` (`dev.dfd.fractal`, versionCode 10 or later) turns on the GamePad on the second screen. This can run on local launches too. A `right` result skips the first-play reminder and bottom-screen hint. The setup and restore row is **GamePad screen**.
- `flycast.vmuPerGame` (`com.flycast.emulator`, versionCode 3302 or later) enables Per Game VMU A1 and disables physical VMU storage and Auto Load State. Automatic setup requires a linked save bridge, a RomM destination and a readable GDI card ID. The plugin reports a nonempty shared `data/vmu_save_A1.bin` as `stranded`, a custom home or VMU path as `unknown`, and per-game overrides as `shadowed`.

For the four host checks, only a clear result permits `hostChecked=true` on automatic apply. Dolphin and EX omit that flag. The host scan has its own time limit. A timeout counts as uncertain. Foldcade never sends `hostChecked=true` for melonDS or RetroArch. Both can open games outside the indexed folders and RomM downloads. If the plugin reports `stranded=true` or the host cannot rule out existing saves, Foldcade asks before switching for a RomM game. Without a RomM destination, the choice stays in Settings. **Not now** skips automatic setup for that install. Only an explicit **Set up** can pass `again=true` to switch anyway. No saves move.

All flags default to false. Writes require the emulator to have exited. With `closeIdle=true` the plugin can stop a cached process only if there is no activity, including a paused game. Foldcade omits permission to close idle processes for a tracked session. A `busy` or failed call leaves play and manual guidance available. Only an explicit close confirmation can use `app.stop` to finish setup or restore.

### Save bridge

Foldcade Thor 0.2.0 adds a separate, authenticated Android `DocumentsProvider` at `<plugin package>.saves`. The supported packages are `app.foldcade.thor` and `app.foldcade.thor.debug`. Device protocol 1 stays unchanged. The catalog follows the newest full release of the pinned repository and verifies the APK signer. The host checks the capability and root list at runtime.

With 0.4.0, Home asks for missing trees when no game is open. It starts `app.foldcade.thor.LinkSavesActivity` for a result with a `roots` string array containing the missing roots from `android-data`, `appdata` (0.8.0) and `hokkaido`. The first URI is in data and all are in ClipData, in order. Foldcade verifies the caller’s current authorization, exact trees, flags and provider package, then persists each read/write prefix grant. Turning off **Control this device** releases them.

The Android/data tree is `content://<plugin package>.saves/tree/primary%3AAndroid%2Fdata`. Document IDs mirror Android storage, for example `primary:Android/data/aenu.aps3e/files/aps3e`. Only advertised packages and allowed paths appear. A working manual choice stays put. An expired grant can heal only to the same location. If several places fit, Foldcade still asks. The plugin never appears in the picker.

From 0.8.0, `content://<plugin package>.saves/tree/appdata%3A` exposes settings for Android user 0. Settings stay read-only even with a write grant. Document IDs are `appdata:<package>/<relative path>`. Azahar and melonDS expose `shared_prefs/<package>_preferences.xml`, ARMSX2 exposes `shared_prefs/ARMSX2.xml`, PPSSPP exposes `files/memstick_dir.txt` and the EX family exposes binary `files/config`. The plugin removes credential entries from preferences and passes through the path and binary files. RetroArch exposes `files/retroarch.cfg` under its package in `android-data`, with credential, streaming key and achievement settings removed. Reads are limited to 1 MiB.

From 0.11.0, M64Plus FZ, Pro, Amazon and AE expose only `gameDataStorageType`, `gameDataStoragePath` and `useFlatGameDataPath` in `shared_prefs/<package>_preferences.xml`. For internal storage the same tree allows `files/GameData/<game>/SramData` or flat `files/GameData` saves ending in `.eep`, `.sra`, `.fla` or `.mpk`. Check `saves.status` for the game, core process and open saves. For external storage use only the configured shared folder after `app.status` reports `running=false` and `saves.status` confirms the core has exited. Check for the matching private file before restoring or capturing a shared save. If it still exists, wait for the player to exit through the emulator menu so the export can finish. Skip sync if the settings or destination cannot be verified.

Foldcade checks the installed player’s setting before choosing among copies and rechecks automatically found folders. It still needs an existing, reachable save directory with the expected markers. The settings tree never supplies a save destination.

Foldcade calls `saves.status` with the package name and a `document` ID inside the save unit where one is known. Omitting it checks all the package’s units. Switch titles also take `title`. A game activity or lock (`game`), open save file (`open`), journal or busy title blocks placement. A menu alone (`activity`) does not. The provider repeats the checks on writes. Foldcade compares listings and status around capture and reads writes back after close.

When the authorized bridge advertises `com.flycast.emulator`, Foldcade reads the filtered `files/emu.cfg` and syncs only `files/data/<id>_vmu_save_A1.bin`. Flycast holds its VMU open until unload. An open card blocks capture as well as placement, even in the menu.

For the original Hokkaido link, when the user opens Hokkaido’s save settings or starts a game, Foldcade starts the authorized plugin’s `app.foldcade.thor.LinkSavesActivity` for a result with string extra `root=hokkaido`. No picker is involved. The activity checks the caller, root and package. Foldcade accepts only `RESULT_OK` with the exact `content://<plugin package>.saves/tree/hokkaido` URI and read, write, persistable and prefix flags. It takes the persisted read/write grant. A canceled link, lost consent or unavailable root cannot authorize operations. Document IDs are `hokkaido:<relative path>`.

The bridge exposes Hokkaido’s `config/config.ini`, `keys/prod.keys`, NAND profile database and `nand/user/save` under the external files of `dev.lichii.android`. Foldcade can create missing directories below NAND on the way to the active profile. Only committed title folders under that profile accept files. Config, keys and profile data never enter a save ZIP. The `savedata` ZIP holds program IDs and their contents, so a restore uses the destination device’s active profile.

Foldcade calls `saves.status` on the saves authority with argument `hokkaido` and string extra `title`. A successful reply has `ok`, `root`, `installed`, `running`, optional `runningTitle`, `titleBusy` and `journal`. A running game or busy title blocks placement. A pending journal blocks capture too. Foldcade leaves `.work`, `.lock`, `_device` and journal siblings alone. It compares game status, names, sizes and modification times before and after a capture. If the tree keeps changing, or the bridge is unreachable, the return stays pending for a later retry. The provider enforces the write guard independently. Foldcade verifies the bytes it places and uses the same conflict, Backup and receipt checks as other account saves.

## 5. What each capability means on the Thor

Each hardware capability is a probe of a thor-features CLI, so an older or missing module hides only its own control. Every action is one fixed command line built from an allowlisted value:

| Capability | Probe | Actions |
| --- | --- | --- |
| `fan` | `fanctl get` exits 0 with a known tier | `fanctl quiet\|balanced\|performance`, verified by `fanctl get` |
| `lights` | `stickfx get` exits 0 with a known mode | `stickfx off\|charge\|breathe\|usb`. stickfx refuses `charge` and `breathe` while every stick LED color is `0 0 0`; the reply is then `needs_color`. `off` and `usb` need no color. |
| `brightness` | the `thor-screenbright` module is active (without it the bottom panel follows the top and ignores its own level), and `cmd display get-brightness --id <id>` reads on both panels | `cmd display set-brightness <level> --id <id>` |
| `screens` | `screenblank status` parses | `screenblank on\|off top\|bottom`, ordered so a panel is lit before the other goes dark |
| `gameFan` | `fan` | see §6 |
| `apps` | root granted, Foldcade Thor 0.3.0 or later | `app.grant`, `app.status`, `app.stop`. None returns a state bundle. |
| `firmware.hokkaido` | root granted, Hokkaido installed, Foldcade Thor 0.15.0 or later | [Add missing keys and firmware from RomM](integrations/romm.md#switch-keys-and-firmware) before launch. |
| `library.gamenative` | root granted, user 0, GameNative enabled, Foldcade Thor 0.14.0 or later | Read installed Steam, GOG and Epic games on Home resume. |
| `cheevos` | root granted, user 0, a supported emulator, Foldcade Thor 0.16.0 or later | `cheevos.status`, `cheevos.apply`. |
| `shaders` | root granted, Hokkaido installed with Banana Native's launcher, Foldcade Thor 0.23.0 or later | `shaders.status` after a Hokkaido game and when Home resumes, `shaders.open` from the build dialog. See [Build Banana Native's shaders](integrations/emulators.md#build-banana-natives-shaders). |
| `install` | root granted, Foldcade Thor 0.6.0 or later | `app.install` for verified catalog installs and updates, including automatic updates. |

Foldcade checks the source, release hold, checksum and signing key as applicable before sending the APK. The device worker closes the descriptor after the call. The plugin hashes its own copy and checks the package, signer continuity and version. It excludes the caller, itself, Magisk, system apps, splits and bundles. Foldcade and the active device plugin keep their usual installer.

Foldcade waits up to four minutes. After a refusal or error, it checks whether Android finished the install. A definite refusal (`bad_request`, `digest_mismatch`, `no_space`, `downgrade`, `signer_changed`, `no_root`, `not_allowed` or `unsupported`) allows a PackageInstaller fallback. A timeout, missing or invalid reply, `failed` or `internal` leaves the outcome unknown. Foldcade skips the fallback and keeps the APK for the next check. A different installed signing key keeps the **Installed from another source** warning and **Replace** flow.

Display ids come from `screenmove status` (or Android's display list) at runtime. They are never assumed.

`screens.set` only powers panels. It moves no app: Foldcade only darkens a screen it isn't using (§7). A panel lights again on its own whenever the device wakes from sleep, so the host re-applies its wanted mode when a display turns on.

## 6. Per-game fan, and thor-features' appwatch

Foldcade knows which **game** is running, even inside RetroArch; appwatch knows only which **app** is in front. A game can carry its own fan tier in Foldcade. While such a game is running, Foldcade's choice wins. Otherwise appwatch's per-app profiles and the user's tier apply as they do without Foldcade.

`game.begin(fan)`:

1. If no override is active, it reads `appwatch status`. If appwatch's daemon is running, it runs `appwatch stop`, which restores appwatch's own recorded baseline, and remembers to start it again. It does not change appwatch's enabled switch.
2. It records `fanctl get` as the baseline, unless an override is already active, in which case the first baseline is kept.
3. It runs `fanctl <tier>` and verifies it with `fanctl get`.
4. It persists `{tier, baseline, appwatchWasRunning}` in its own storage before replying, so a process death can't lose the way back.

`game.end`, idempotent and cheap when nothing is active:

1. If `fanctl get` still reads the game's tier, it runs `fanctl <baseline>` (including `default`, if that is what the user had). If it reads anything else, someone changed the fan during the game, and that newer choice stays.
2. If appwatch was running, `appwatch start`. Its start-up pass applies the profile of whatever app is in front.
3. It clears the persisted override.

`fan.set` during a game override ends the override first, without restoring: the user took the fan in hand, and that tier stays after the game. appwatch is started again if it was running.

The host calls `game.begin` after a game whose fan tier is set starts, and `game.end` when that play session ends. It also calls `game.end` whenever Home resumes with no play session open, which heals an override left by a crash or force-stop of either app. A reboot during a game also heals at the first Home.

## 7. Where Foldcade shows the controls (host)

Controls appear only for capabilities the granted plugin reports. The host keeps the last state bundle any reply carried and shows it; every change goes through the plugin, and its reply replaces what the host showed. A refused change reads `state` again, so a control never keeps claiming a value the device doesn't have.

Panel and fan changes wait on the same worker while an install runs. Foldcade holds launches of the player being updated until the call returns.

The host is level-triggered. It holds what it wants of the device: the panels (from the layout, the session's screens, and any start waiting for a panel), the games' fan tier, and the newest fan tier, lights mode and bottom level the player chose. One worker thread of its own compares that with the state the plugin last confirmed and sends whatever differs, one call at a time, until nothing does. A change, Home resuming or a display turning on wakes it. Nothing is dropped: a call that never returns only keeps the worker busy, and when it returns the worker reads what is wanted then, so it never sends a stale value. A call that fails waits for the next wake rather than retrying in a loop. A held D-pad sends only the newest choice, and until the plugin answers it every state the host shows carries it, so a quick second step starts from the first. Without a granted plugin nothing waits and nothing is sent.

- **App access** (`apps`). When the plugin arrives or Home resumes, Foldcade requests missing Usage access and Modify system settings for itself. It asks for All files access when you choose Find saves or Find games, and for players that need it before play. If a grant fails, the usual Android steps remain.
- **Running games** (`apps`). Home checks each tracked player once per return, off the main thread. A confirmed exit clears Resume so the next start checks saves. An unknown result changes nothing. **Y › Close** and **Restart** ask before stopping the emulator and use the usual save read-back. Eden can restart for setup without a prompt when no game is open in Foldcade. Otherwise Foldcade asks first. **Both screens** offers **Close Azahar** to continue setup.
- **Settings › Plugins › Foldcade Thor**: the release row, then the consent switch ("Control this device", with the caption in §2), as for a play plugin. Granting `device` to one plugin turns it off for every other, so the one granted most recently is the one in use; the one it replaces is cleaned up first, as when its consent is turned off. While `root` isn't `granted`, a **Root access** row follows it: Not allowed (`denied`) or Not found (`absent`), in the attention color, with the caption "Magisk won’t ask. In Magisk › Superuser, tap + and add Foldcade Thor." (or "It needs a rooted Thor, as with Magisk." when there is no `su`). Where Magisk's launcher entry resolves (`com.topjohnwu.magisk`), A on it is **Open Magisk**, through Foldcade's Android hand-off; otherwise it is **Check again** (`state` with `refresh`) and the caption ends ", then check again." Whenever Home resumes while `root` isn't `granted`, the host asks `state` with `refresh`, so coming back from Magisk updates the row by itself. The plugin's card reads **Needs root** meanwhile. A plugin whose `DEVICE` this host doesn't know says "Foldcade does not support this plugin’s device yet." and is never called.
- **Settings › Thor** (named for the device; a category between System and Plugins, shown only with `fan` or `lights`, wearing the clamshell): **Fan** ‹Quiet · Balanced · Performance›, showing `fanBaseline`, which reads **Stock** while it is `default`; **Stick lights** ‹Off · Charging · Breathe · Plugged in› (the wire's `usb`: lit while a cable is plugged in). Left and Right step them, and A steps forward, as every choice row does. Choosing a tier sends `fan.set`, which also ends a game's override: the games on the screens when the player chose then keep the player's tier, whether or not their override had begun, until another game starts. After a `needs_color` reply, Stick lights snaps back to the mode in force, offers only Off and Plugged in, and says under it "Charging and Breathe need a stick color. Set one in AYN › RGB lighting."; where AYN's settings can be opened, A goes there through Foldcade's Android hand-off: AynParts' RGB lighting screen (`org.lineageos.settings.ayn/.lights.RGBLightingSettingsActivity`) where it is exported (it isn't in today's AynParts), otherwise AYN's own settings (`.AynSettingsActivity`), one tap from it. Every mode is offered again when the colors may have changed: when Home resumes (as on the way back from AYN's screen), on Check again, or when a `lights.set` goes through.
- **R1**: with `brightness`, and while the default display is the top panel (always, on the Thor), the one **Brightness** slider drives both screens: the top through Android's brightness setting (writing the default display's level alone) and the bottom through `brightness.set bottom`, at the same position, so they match. Different levels are a passing state, so A on it splits it into **Top** and **Bottom**, each named beside the sun, with the focus on Top; Left and Right still adjust, and the hint row names A **Split**. A on either links them again at the level of the slider A was pressed on, and its hint reads **Link**. R1 shows Top and Bottom while it stays open after a split, and whenever the screens are more than a point apart, whoever set them, so it never shows one slider for two levels; R1 reads the device afresh as it opens, so a level another app set shows too. Once split, adjusting Top or Bottom keeps them split for that visit even as the levels meet: only Link, or the next R1, joins them. A held A splits or links once. A split made and left alone is one slider again at the next R1. R1 opens on the brightness row either way, Top when split. Without a successful `settings` grant, Top keeps Android's Allow prompt. Until Foldcade may write the setting, A on the one slider, on Top, or (to link) on Bottom asks for it, and Bottom alone still moves, since it needs no Android permission. Without the plugin, or without `brightness`, R1 is the single slider it always was. With `fan`, a **Fan** row under the brightness shows the tier in force (a game's during its override) and steps it with `fan.set`.
- **Y › Fan** on a game ‹Default · Quiet · Balanced · Performance›, with `gameFan`, under Open with, on every tile Foldcade launches as a game: a ROM, a Moonlight stream, an Android game, a GameNative or DroidDeck game. Not an app, an emulator, a folder or a gap. Default sends nothing at launch. The choice is saved per game tile (`game_fan:`), as Open with is. An open menu drops the row if the plugin goes.
- **Settings › System › Layout**: with `screens`, Top only powers the bottom panel off as well as darkening it, and a fourth layout, **Bottom only**, puts the grid, the islands, their menus and every full page on the bottom screen and powers the top off. Bottom only is offered only with `screens`; once chosen it stays until the player steps away from it, even if the plugin goes. In a one-screen layout with `screens`, or with a granted device plugin that hasn't answered yet (and in Bottom only always), A opens a one-screen game on the lit screen whatever Play on says, and X opens it on the dark one; Play on leaves Settings › System there, since it has nothing to choose.

The host keeps the panels at what its session wants: in a two-screen layout `dual`; in a one-screen layout Foldcade's own panel, plus any panel an app or game holds. A start that takes a dark panel (X, a both-screen game, a player that always starts on the top display, Move, a resume, a notice's app) adds that panel to what is wanted and waits for the plugin to confirm it lit, up to 2.5 s, then starts anyway. Before the plugin's first reply, as on a cold start, a panel the layout leaves dark counts as off and waits the same way; once the plugin is known not to power panels, nothing waits. The wait belongs to the launch, so B, a cancel or a newer launch drops it, and the panel stops being wanted. Whenever the session changes hands the panels follow, so a panel is darkened again once the game leaves it. A player whose process died with Home still behind gives its screen up too, unless another game took it since. It also reads `state` and applies it again whenever a display turns on (at once and 1.5 s later, since the device lights its panels as it wakes) and whenever Home resumes. The layout becoming a two-screen one sends `dual`.

Authorization is a generation. Turning the consent off, or granting another device plugin, first wants both panels on and no game override, and waits, up to 8 s, for the worker to finish the call it is in and for the plugin to confirm both, trying `screens.set dual` and `game.end` each on its own every pass, and retrying a refused or failed one every 250 ms; then the generation moves on and the plugin is let go. A state shown on the main thread is checked against the generation there, so one read before the plugin was let go can't bring its controls back. The worker checks the generation before every call, so nothing reaches a plugin let go, and only a new grant lets that package be used again.

Every game Foldcade starts on a screen, one-screen, both-screen APK plugin or stand-in, holds that screen in Foldcade's session until it leaves it. While any game with a tier is on a screen, the highest of their tiers holds (quiet, then balanced, then performance, as appwatch picks): the host sends `game.begin` as such a game takes its screen, again when the tier wanted changes, and `game.end` once no game on the screens has one. Since the host compares with the `fanGame` the plugin reports, an override a crash or force-stop left behind is ended at the next read too: Home resuming, a display waking, or the plugin arriving.

Per-game fan tiers are part of Foldcade's setup backup, like a game's emulator choice. Consent is not.
