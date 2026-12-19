# Choose an emulator

An emulator is an app that plays games from older systems. Install it and open it once to finish setup. If you have a game on the Thor already, try opening it there. Add your games to Foldcade through [local folders](local-games.md) or [RomM](romm.md).

## Install and update emulators

Open **Settings › Emulators** and choose an emulator. **Install** gets the app from its publisher. **Update** installs a newer verified build. New releases wait two days, and Foldcade shows when a held build will be ready. Press **R1** for update notices, or turn on **Update automatically** for an emulator. On a rooted Thor with [Foldcade Thor](../thor.md) 0.6.0 or later enabled, verified installs and updates need no confirmation. Otherwise Android asks first.

With Foldcade Thor 0.12.0 or later, if Foldcade installed Hokkaido or PPSSPP and **Update automatically** is on, Foldcade turns off the emulator’s own update checks before you play. Turn **Update automatically** off to get them back. After that, Foldcade leaves them on. Foldcade also answers No to Dolphin’s usage statistics question if you haven’t answered it. Open the emulator’s page under **Settings › Emulators** to see or undo either change. Changes you make in the emulator always win.

**Get it** opens Google Play or the project’s page. Some apps are sold through a store, and some publishers ask people to use their own downloads page.

**Installed from another source** means your copy uses a different signing key. Android requires you to uninstall it before you can install Foldcade’s copy. Uninstalling may erase saves and settings. Back them up before choosing **Replace**.

## Choose which app opens a game

1. Highlight the game and press **Y**.
2. On **Open with**, use **D-pad Left** or **D-pad Right** to choose an installed player. **Default** follows the system’s player when available. The menu appears when there’s a choice to make or clear.
3. Go back and press **A** to play. If the game is already running, close it before using the new choice. Saves stay with the emulator you played in.

To change the player for a whole system, use **Settings › Emulators › Systems** when offered. **Automatic** chooses an installed player. With a matching core installed, [RetroArch](retroarch.md) usually takes priority. Nintendo DS and PlayStation prefer their standalone player when installed.

## Supported emulators and formats

A file ending helps Foldcade identify the game. Some endings, like `.iso`, need the right system folder. If a game can’t open because an emulator is missing, choose **Get** on the message when offered. The emulator also has to support the file. Unzip a game if your emulator needs the ROM itself.

| System | Example folder | Recognized game formats | Standalone emulators |
| --- | --- | --- | --- |
| Game Boy | `gb` | `.gb` | My OldBoy!, Pizza Boy GBC, GBC.emu, GBA DS, [PokeDaisy](https://pokedaisy.com) |
| Game Boy Color | `gbc` | `.gbc` | My OldBoy!, Pizza Boy GBC, GBC.emu, GBA DS, [PokeDaisy](https://pokedaisy.com) |
| Game Boy Advance | `gba` | `.gba` | [GBA DS](https://github.com/kyannon/gba-ds/releases/latest), My Boy!, Pizza Boy GBA, GBA.emu, [PokeDaisy](https://pokedaisy.com) |
| NES / Famicom | `nes` | `.nes`, `.fds` | NES.emu |
| Super Nintendo | `snes` | `.sfc`, `.smc` | Snes9x EX+, [RetroDS](https://github.com/iosue-iulianus/retro-ds/releases/latest) |
| Nintendo 64 | `n64` | `.n64`, `.z64`, `.v64` | [M64Plus FZ, Mupen64Plus AE](#nintendo-64) |
| GameCube | `gamecube` | `.gcm`, `.iso`, `.rvz` | [Dolphin](https://dolphin-emu.org/download/) |
| Wii | `wii` | `.wbfs`, `.iso`, `.rvz` | [Dolphin](https://dolphin-emu.org/download/) |
| Wii U | `wiiu` | `.wua`, `.wux`, `.wud`, `.iso`, `.rpx`, `.wuhb`, a game folder with `code`, `content` and `meta` | [Fractal](https://github.com/dfdx047/Fractal/releases) (experimental, beta) |
| Nintendo Switch | `switch` | `.nsp`, `.xci`, `.nutshell`, plus `.nsz`, `.xcz` and `.nup` in a Switch folder | Eden, [Eden Duo](https://github.com/igawa6/eden-duo/releases), [Peanuts Native](recomps.md#build-a-switch-game-in-peanuts-native) (experimental, required for `.nutshell` and `.nup`) |
| Nintendo Switch 2 | `switch2` | `.nsp`, `.xci`, `.nsz`, `.xcz`, `.nup`, a game folder with `base/exefs` and `base/romfs`, only in a Switch 2 folder | [Hokkaido](https://github.com/pavelgajdo/Hokkaido/releases/latest) (experimental), [Swap2-Native](https://github.com/mamcjr/Swap2-Native/releases) (experimental, beta, `.nup` and game folders only) |
| Nintendo DS / DSi | `ds` | `.nds`, `.dsi` | [melonDS](https://github.com/rafaelvcaetano/melonDS-android/releases/latest), [PokeDaisy](https://pokedaisy.com) |
| Nintendo 3DS | `3ds` | `.cci`, `.zcci`, `.3ds` | [Azahar](https://github.com/azahar-emu/azahar/releases/latest) |
| PlayStation | `ps1` | `.cue`, `.chd`, `.pbp`, `.img`, `.iso`, `.m3u` | [DuckStation](https://downloads.duckstation.org/android-testing/), [RetroDS](https://github.com/iosue-iulianus/retro-ds/releases/latest) (`.cue` only) |
| PlayStation 2 | `ps2` | `.iso`, `.chd`, `.m3u` | [ARMSX2](https://github.com/ARMSX2/ARMSX2/releases/latest), EmuCoreX |
| PlayStation 3 | `ps3` | `.iso` (decrypted) | [aPS3e](https://github.com/aenu1/aps3e/releases/latest) |
| Xbox 360 | `xbox360` | `.iso`, `.zar`, an extracted game folder with `default.xex`, Games on Demand and arcade packages | [Xendroid+](https://github.com/phforner0/Xendroid-Plus/releases/latest) (experimental) |
| PSP | `psp` | `.cso`, `.iso`, `.pbp` | [PPSSPP](https://www.ppsspp.org/download/), [PPSSPP Duo](https://github.com/mkaflowski/PPSSPP-Duo/releases/latest) |
| Sega CD | `segacd` | `.cue`, `.chd`, `.iso`, `.m3u` | MD.emu |
| Genesis / Mega Drive | `genesis` | `.gen`, `.smd`, `.md` | MD.emu, Pizza Boy SC |
| Master System | `sms` | `.sms` | MD.emu, Pizza Boy SC |
| Game Gear | `gg` | `.gg` | Pizza Boy SC |
| Saturn | `saturn` | `.cue`, `.chd`, `.iso`, `.ccd`, `.mds`, `.m3u` | Yaba Sanshiro 2, Saturn.emu |
| Dreamcast | `dreamcast` | `.gdi`, `.cdi`, `.chd`, `.cue`, `.iso`, `.m3u` | Flycast, Redream |

See [RetroArch systems and cores](retroarch.md#systems-and-cores) for more systems.

## Resume and Move on the Thor

Press **A** on a game still running to return to it. **Y › Restart** starts a fresh session. If you change emulators, use **Y › Close** where offered or quit from the emulator itself. Moving a running game to the other screen is available only where Foldcade supports it. Quit RetroArch through its own menu.

With [Foldcade Thor](../thor.md) 0.3.0 or later on a rooted Thor, Foldcade checks for closed players when you return Home. Save in the game before **Y › Close** or **Restart**. Unsaved progress is lost. The plugin also handles All files access for the players below.

Close and Restart give the emulator time to finish saving. This can take a few seconds in Dolphin and melonDS. Restart checks your save before it starts the game again.

If Foldcade says **Dolphin is still saving**, wait a few seconds, then choose **Y › Close** before you play again. If the game already left its tile, press **A**. Foldcade syncs your save when Dolphin is done.

For Dreamcast, see [Flycast](#flycast-dreamcast). For N64 games on external storage, quit from the emulator’s menu.

If Android closes an emulator such as Azahar in the background to free memory, Foldcade can still show **Resume**. Android doesn’t tell Foldcade. Press **A** anyway: Foldcade starts the game again through the save check, so your saved progress is safe.

If an emulator closes within a minute of the start, on its own or after you dismiss its message, as when it refuses a game or is missing your keys, Foldcade doesn’t offer **Resume**: **A** starts the game again. If you force-stop an emulator yourself, Foldcade can still show **Resume**, since Android doesn’t tell it. Whenever **A** opens the emulator’s own menu instead of your game, use **Y › Restart**.

## Set up saves on RomM

Open **Settings › Emulators › Set up saves** when available. Each emulator may need its own folder. Open **Y › Saves** on a game to see whether its setup needs attention. [How RomM save sync works](romm.md#save-sync)

On a rooted AYN Thor, give [Foldcade Thor](../thor.md) **0.8.0** or later root access and turn on **Control this device**. Foldcade follows the folder set in Azahar, melonDS, PPSSPP, the .emu apps, ARMSX2 and RetroArch. A folder you chose yourself in Foldcade stays selected. For shared folders, allow Foldcade access to all files.

If you need to choose a folder manually, some emulators have their own entry in the picker. Android 17 blocks ordinary picks under `Android/data`. If the picker blocks your folder, move it to shared storage in the emulator first, then choose the same folder in Foldcade.

[GBA DS](#gba-ds-game-boy-advance) · [RetroDS](#retrods-super-nintendo-and-playstation) · [PokeDaisy](#pokedaisy-game-boy-through-nintendo-ds) · [Azahar](#azahar-nintendo-3ds) · [melonDS](#melonds-nintendo-ds-and-dsi) · [DuckStation](#duckstation-playstation) · [ARMSX2](#armsx2-playstation-2) · [aPS3e](#aps3e-playstation-3) · [Xendroid+](#xendroid-xbox-360) · [Fractal](#fractal-wii-u) · [Eden](#eden-nintendo-switch) · [Eden Duo](#eden-duo-nintendo-switch) · [Hokkaido](#hokkaido-nintendo-switch-2) · [Swap2-Native](#swap2-native-nintendo-switch-2) · [PPSSPP](#ppsspp-psp) · [PPSSPP Duo](#ppsspp-duo-psp) · [Dolphin](#dolphin-gamecube) · [M64Plus](#nintendo-64)

When a change could hide local progress, Foldcade asks first. **Not now** keeps your setting. To change it later, open **Settings › Emulators**, choose the emulator, then **RomM saves setup**. Your existing saves stay where they are.

### GBA DS: Game Boy Advance

GBA DS shows a map or game details on the bottom screen in supported Game Boy Advance games. Installing it doesn’t change which emulator plays your Game Boy games. Choose GBA DS under **Y › Open with** or **Settings › Emulators › Systems**.

Open GBA DS once. Give it and Foldcade **All files access**. In GBA DS, turn off **Settings › Games › Auto-load** so a resume point won’t hide a newer save. GBA DS also has its own updater. Turn off **Automatic checks** under **Settings › System › Updates** so updates come through Foldcade, which checks each one.

On a rooted Thor with [Foldcade Thor](../thor.md) **0.18.0** or later, give the plugin root access and turn on **Control this device**. When you’re done playing, save in the game, press **Select + Start** and choose **Close GBA DS**. Foldcade then syncs the save with RomM. With an older Foldcade Thor or without it, saves stay on this device.

If Foldcade can’t find the save or verify its folder, it says why. Choose **Play anyway** to play without syncing or **Not now** to cancel.

Foldcade reads the save folder and file type set in GBA DS each time. By default the save file sits beside the game file, including games downloaded from RomM. GBA DS keeps its own save in RomM, separate from other emulators. If another emulator already has a save, Foldcade tells you before you start a separate one. Save states stay on the device.

### RetroDS: Super Nintendo and PlayStation

RetroDS shows a map or game details on the bottom screen in supported games, including *A Link to the Past*, *Super Metroid* and *Symphony of the Night* (USA). Installing it keeps your usual emulator first. Choose RetroDS under **Y › Open with** or **Settings › Emulators › Systems**.

For PlayStation, keep the `.cue` file and its `.bin` tracks together. Foldcade checks your BIOS folder and RomM’s PlayStation firmware for a US BIOS. It prefers SCPH-5501 and also recognizes SCPH-1001, SCPH-7001 and SCPH-101. It copies the BIOS to `RetroDS/bios/scph5501.bin`, the name RetroDS expects, and tells you which model it copied. Without Foldcade Thor, Foldcade uses the default RetroDS folder. If you moved it, put your BIOS in the new folder under `bios/scph5501.bin`.

Open RetroDS once and give it and Foldcade **All files access**. Turn off **Settings › In-Game › Auto-load** so a resume point can’t replace a newer save. To get updates through Foldcade, turn off **Automatic checks** under **Settings › System › Updates** in RetroDS.

To sync with RomM on a rooted Thor, give [Foldcade Thor](../thor.md) **0.20.0** or later root access and turn on **Control this device**. Save in the game, press **L3** and choose **Close RetroDS**. Foldcade waits for RetroDS to close before syncing. Without the plugin, saves stay on this device. If Foldcade can’t verify the save, choose **Play anyway** to skip sync this time or **Not now** to cancel.

RetroDS keeps its own save in RomM. By default, the `.srm` file sits beside the game. If another emulator already saves to that file, choose a different save folder in RetroDS before playing. Each PlayStation `.cue` has its own memory card, so saves don’t carry over between discs. Foldcade checks the folder and file type each time. Save states stay on the device.

### PokeDaisy: Game Boy through Nintendo DS

In supported Pokémon games and ROM hacks, PokeDaisy shows your party, map, bag and battle details on the bottom screen. Other games can still play on top. Choose PokeDaisy under **Y › Open with** or **Settings › Emulators › Systems**. Installing it doesn’t change which emulator plays your games.

Open PokeDaisy once, give it and Foldcade **All files access** and finish setup. For RomM sync, use a rooted Thor with [Foldcade Thor](../thor.md) **0.22.0** or later. Give the plugin root access and turn on **Control this device**. With an older Foldcade Thor or without it, saves stay on this device. If you’re signed in to PokeDaisy Cloud, turn off **Settings › Cloud sync › Sync saves** in PokeDaisy so it and RomM don’t both change your save.

When you’re done playing, save in the game, tap the gear on the bottom screen and choose **App › Close game**. Foldcade then syncs the save with RomM.

PokeDaisy has its own save in RomM. If another emulator already has a save, Foldcade tells you before you start a separate one. Game Boy, Game Boy Color and Game Boy Advance saves usually live in PokeDaisy’s **Game saves** folder. For Nintendo DS, PokeDaisy looks beside the game first. Foldcade reads PokeDaisy’s folder settings each time, including per-game folders and **Also look in**. To check them, open **Settings › Library › Folders** in PokeDaisy. Save states and backups stay on the device. If Foldcade can’t verify the file, **Play anyway** skips sync for that session.

Foldcade checks the publisher’s signing key and a pinned checksum and waits two days after release. New builds need a checksum in Foldcade before they’re offered. PokeDaisy offers its own updates when its library opens. Dismiss them so updates come through Foldcade, which checks each one.

### Azahar: Nintendo 3DS

Choose a user folder in Azahar. It contains `sdmc`, `nand`, and `config`. Without automatic linking, select it in **Settings › Emulators › Azahar › Save folder** and update it there if you move it. Use decrypted `.cci` for save sync. For a `.3ds` file, check **Y › Saves** to see if Foldcade can match it to a save. Compressed `.zcci` games keep their saves on the device.

#### Thor setup

Azahar uses both Thor screens. For Azahar 2126.2, **Settings › Emulators › Azahar › Both screens** offers a first-time setup for unchanged options. If it says **Close Azahar**, save your game, then choose **Close Azahar** with Foldcade Thor. Otherwise use **Force stop** on Azahar’s Android **App info** page before trying again. **Restore original** puts back the settings from before Foldcade’s setup. For other Azahar versions, adjust the screen layout in Azahar.

### melonDS: Nintendo DS and DSi

With Foldcade Thor 0.7.0 or later on a rooted Thor, Foldcade asks before turning off **Save next to ROM file**.

Set up the two screens and choose a save folder in melonDS. For manual setup, turn off **Save next to ROM file**. Without automatic linking, choose that folder in Foldcade under **Settings › Emulators › melonDS**. Use the same game filename on each Thor.

### DuckStation: PlayStation

With Foldcade Thor 0.7.0 or later on a rooted Thor, Foldcade sets Memory Card 1 to use a separate card per game for you.

Use DuckStation’s current Android build from its own [Android testing releases](https://downloads.duckstation.org/android-testing/). Older builds from before the Android rewrite can’t start games from Foldcade.

#### BIOS and memory cards

Use your own PlayStation BIOS. Import it in DuckStation or let Foldcade look in your [BIOS folder](local-games.md#bios) or RomM firmware once DuckStation’s data folder is linked. Foldcade Thor 0.4.0 or later can link it automatically. On other devices, grant access to the folder.

With **Foldcade Thor 0.4.0 or later** linked and DuckStation’s default memory card folder, skip to **step 4**. Thor syncs only slot 1 cards named by game title or file title. Shared cards and cards named by game serial don’t sync. Your cards stay in DuckStation. Uninstalling Foldcade won’t erase them.

If you already use Foldcade’s memory card folder, keep it and check step 4. The backup warning in step 3 still applies. For other setups, start at step 1.

1. In DuckStation, open **App Settings** and turn on **Show Advanced Settings** in the three-dot menu.
2. Open **Folders › Memory Cards › Choose New Location**.
3. In the picker’s side menu, choose **Foldcade**, marked **DuckStation memory cards**. Tap **Use this folder**, then **Allow**. Choose **Copy Files** to bring your existing cards.

   New progress goes to the cards in Foldcade’s storage and reaches RomM only after a successful sync. Uninstalling Foldcade or clearing its app data erases those local cards. Back them up or confirm your latest save is on RomM first.

4. In DuckStation’s **Memory Cards** settings, use a separate card per game in slot 1. Choose **Separate Card Per Game (File Title)** if your filenames differ from DuckStation’s game titles. Foldcade syncs the slot 1 card that matches the game’s filename.

Progress on a shared card or a card with a different name stays there. To load an old shared save, reselect the card in DuckStation’s **Memory Cards** settings. Progress made on the shared card stays outside Foldcade’s RomM sync.

### ARMSX2: PlayStation 2

With Foldcade Thor 0.7.0 or later on a rooted Thor, Foldcade turns off the old **Per-Game Memory Cards** switch for you.

Finish ARMSX2’s own setup once and use your own PlayStation 2 BIOS. Foldcade Thor 0.8.0 or later follows the **App Data Folder** you set in ARMSX2. Versions 0.4.0 through 0.7.x link only the default folder. For manual setup, choose your build’s data folder in **Settings › Emulators › ARMSX2**.

If Android blocks a manual pick, open ARMSX2’s **☰ › Setup / Change Folders › App Data Folder** and choose the shared folder that will hold its data. Keep a copy of your existing cards before switching. Once ARMSX2 uses the shared folder, select that same folder in Foldcade.

#### Memory cards

RomM sync uses slot 1 with a folder memory card inside the chosen data folder. Before changing cards, use a file manager to copy the old card somewhere safe. The default card folder is `memcards` inside ARMSX2’s data folder. If you set a different card folder, copy from there.

1. In ARMSX2, open **Memory Cards** and tap **+**.
2. Set **Type** to **Folder**, tap **Create**, then assign **Slot 1** to the new card.
3. If your old save still lives on the old card, you can put it in **Slot 2**. If the game can read slot 2, load your old save there and save to slot 1.

Some games in the `.chd` format can play with saves kept on the Thor.

#### A card for one game

To give one game its own card, start it from Foldcade, open ARMSX2’s menu, then choose **⚙ › Memory Cards**. Choose **+** at the top, set **Type** to **Folder**, choose **Create**, then choose **Slot 1** on the new card. Close the game and start it again from Foldcade. From then on, Foldcade syncs that game’s saves from the new card.

ARMSX2 before version 2.6 had a **Per-Game Memory Cards** switch. Newer versions no longer show it but still follow it, so it can stay on without you seeing it. When it is on and Slot 1 uses ARMSX2’s first card, `mcd001.ps2`, a game boots with a card named after its game ID instead, such as `SLUS-21065.ps2`. **Memory Cards** may still show Slot 1 on `mcd001.ps2`. If Foldcade finds a card like that, it can’t tell which card the game uses, so the game shows **Saves not syncing** with these steps. Saves already on the game ID card stay there. They don’t sync and won’t show on the new card.

### aPS3e: PlayStation 3

Use a decrypted `.iso` and finish aPS3e’s setup. With Foldcade Thor 0.4.0 or later, the save folder links automatically. Otherwise, in **Settings › Emulators › aPS3e › Save folder**, open the aPS3e entry in Android’s picker if it hasn’t opened there already. Tap **Use this folder**, then **Allow** on the first screen of that entry, before opening any folder inside it. After reinstalling aPS3e, allow the folder again.

With that access, Foldcade can place your RomM copy of `PS3UPDAT.PUP` for you to install in aPS3e. Keep the default storage path and account for save sync.

### Xendroid+: Xbox 360

Xendroid+ is experimental. Many Xbox 360 games don’t run yet, and some that start have glitches. Foldcade installs its release APK from GitHub, checks its signing key, and holds each new release for two days. Xendroid+ also has its own updater. Updates taken there don’t come through Foldcade.

Open Xendroid+ once before your first game. Without Foldcade Thor, give it **All files access** when it asks. It reads your games from storage. On first open it also makes a profile called **XenDroid**. The Thor’s stock graphics driver is enough to start games. If a game draws badly, a Turnip driver from **Xendroid+ › Drivers** may help.

Use your own dumps of games you own. In your `xbox360` folder, Foldcade lists each of these as one game:

- a disc image, `.iso`
- a compressed `.zar`
- an extracted game: a folder holding `default.xex`
- a Games on Demand package, in its `<title ID>/00007000` folder with its `.data` folder beside it
- an arcade package, usually one file in its `<title ID>/000D0000` folder

**Storage** doesn’t offer to remove an extracted game or a package. Delete it in a file manager.

With Foldcade Thor 0.4.0 or later, the save folder links automatically. Otherwise, choose **Settings › Emulators › Xendroid+ › Save folder**. Open Xendroid+’s entry in Android’s picker if it hasn’t opened there already, then tap **Use this folder** and **Allow** before opening any folder inside it. After reinstalling Xendroid+, allow the folder again.

Foldcade syncs the saves of the profile signed in as player 1, for disc images (`.iso`) whose title ID it can read. On another Thor, the save goes to the profile signed in there. These stay with Xendroid+:

- saves of `.zar` games, extracted games and packages
- saves of other profiles, and the profiles themselves
- title updates and downloadable content
- everything, if you move Xendroid+’s content folder in its settings

### Fractal: Wii U

Fractal is experimental, and every release so far is a beta. Many Wii U games don’t run yet, and some that start have glitches. Foldcade installs its beta APK from GitHub, checks its signing key, and holds each new release for two days. Fractal also has its own updater, which can install newer betas. Updates taken there don’t come through Foldcade.

On a rooted Thor with Foldcade Thor 0.10.0 or later, Foldcade sets up the GamePad on the bottom screen for you before you play. You can undo the change in **Settings › Emulators › Fractal › GamePad screen**.

If Foldcade can’t confirm the GamePad is on, it shows these steps once before your first Wii U game:

1. In a game, press Back to open Fractal’s **Game menu**.
2. Turn on **Show GamePad screen** to see it on the bottom screen.

In that case, the same steps appear on the bottom screen until the GamePad covers them.

Fractal keeps the setting. If the GamePad’s screen shows beside the game on the top screen instead, check that **GamePad on the second screen** is on in the same menu.

Use your own dumps of games you own. In your `wiiu` folder, Foldcade lists each of these as one game:

- a Cemu archive, `.wua`
- a disc image, `.wux`, `.wud` or `.iso`
- a game folder, holding `code` (with the game’s `.rpx`), `content` and `meta`
- a homebrew `.rpx` or `.wuhb`

An update or downloadable content dumped as its own folder isn’t listed as a game. A `.wua` can hold the game with its update and downloadable content.

A `.wua` and a game folder are decrypted and need no keys. A `.wux`, `.wud` or `.iso` needs its disc key in `keys.txt` in Fractal’s folder. Fractal reads that file; Foldcade doesn’t place keys for you.

**Storage** doesn’t offer to remove a game folder. Delete it in a file manager.

For RomM saves, open Fractal once. With Foldcade Thor 0.4.0 or later, the default save folder links automatically. Otherwise, choose **Settings › Emulators › Fractal › Save folder**. Open Fractal’s entry in Android’s picker if it hasn’t opened there already, then tap **Use this folder** and **Allow** before opening any folder inside it. After reinstalling Fractal, allow the folder again.

Foldcade syncs the saves of `.wua` games, for every account in Fractal. For now, these stay with Fractal:

- saves of game folders, `.wux`, `.wud`, `.iso` and homebrew
- everything, if Fractal keeps its Wii U storage (`mlc01`) in a folder other than its own default one

### Eden (Nintendo Switch)

With Foldcade Thor, Foldcade can close Eden to finish setup. If a game is open, save it first.

With Foldcade Thor 0.4.0 or later, Eden’s default save folder links automatically. For keys and firmware, or to link saves without the plugin, open **Settings › Emulators › Eden › Saves, keys & firmware**. When the picker opens at Eden’s own entry, tap **Use this folder**, then **Allow** before opening any folder inside it. Foldcade syncs supported saves for Eden’s current profile. To [share progress with Peanuts Native through RomM](recomps.md#share-saves-with-eden-through-romm), keep Eden’s data folder and select **Peanuts Saves** in Peanuts. Check **Y › Saves** before switching players. If you use a custom save folder and see **Fix it**, follow the prompt to allow the folder Eden uses. [Switch keys and firmware](romm.md#switch-keys-and-firmware)

### Eden Duo (Nintendo Switch)

[Eden Duo](https://github.com/igawa6/eden-duo) is a version of Eden that shows a touch companion on the bottom screen. Install it from **Settings › Emulators**. Automatic keeps using Eden when both are installed. Choose **Eden Duo** under **Y › Open with** for one game, or select **Nintendo Switch** in **Settings › Emulators › Systems** for every Switch game.

Open Eden Duo once so it sets up its user. With Foldcade Thor 0.19.0 or later, Eden Duo’s save folder links automatically. Then choose **Settings › Emulators › Eden Duo › Keys & firmware** so Foldcade can add missing keys and firmware from RomM. Without Foldcade Thor, choose **Saves, keys & firmware** instead. When the picker opens at Eden Duo’s own entry, tap **Use this folder**, then **Allow**, before opening any folder inside it.

Eden and Eden Duo each keep their own user, game updates and DLC. Your progress moves between them through RomM. Foldcade loads your newest save before a game starts and uploads it when you come back. Use the same game update in both, because a save from a newer update may not open in an older one. Check **Y › Saves** before you move a game from one Eden to the other. A few games also keep data outside your user. That part stays in the app that made it.

For a map or inventory on the bottom screen, download your game’s companion from [Eden Duo Companions](https://github.com/igawa6/eden-duo-companions). In Eden Duo, long-press the game, open **Add-ons**, tap **Install**, choose **Dual screen mods**, tap **Install** again, then pick the file. Each companion works only with the game update named on its page. With any other update, Eden Duo shows a notice and the companion doesn’t load. Without a companion, the bottom screen shows the game icon by default.

Some games crash at startup on the Thor’s system driver. If one does, try Turnip in Eden Duo’s **Settings › GPU driver manager**. Tap **Fetch**, then choose a Turnip driver. Fantasy Life i crashed on the system driver and ran with Turnip T23.

### Hokkaido: Nintendo Switch 2

Hokkaido is experimental. Many Switch 2 games don’t run yet, and its authors haven’t tested it on the AYN Thor. It needs Android 13 or newer and Vulkan 1.3. A game’s first start can take a while.

Foldcade installs Hokkaido’s release APK from GitHub, checks it against the checksum GitHub publishes, and holds each new release for two days. Hokkaido is signed with a public debug key, so the signing-key check only keeps updates coming from the same builds. It doesn’t prove who made a download. Hokkaido also has its own updater. Updates taken there skip Foldcade’s checks and its hold. Hokkaido is GPL-3.0. Foldcade only installs it and opens games in it.

Hokkaido needs your own keys, firmware and games, dumped from your own console. Foldcade doesn’t provide them. With [Foldcade Thor](../thor.md) **0.15.0** or later, root access and **Control this device** on, Foldcade can [add missing keys and firmware from RomM](romm.md#switch-keys-and-firmware) before starting a game. This works for Hokkaido’s own engine when Foldcade installed Hokkaido. Banana Native doesn’t use these files.

Before your first Switch 2 game, Foldcade reminds you once:

1. Add keys and firmware dumped from your own console. With Foldcade Thor, put them in RomM, and Foldcade adds any that are missing when you start a game with Hokkaido closed. If this is Hokkaido’s first start, close Hokkaido once it opens, then start the game again. Without Foldcade Thor, add them in Hokkaido.
2. Without Foldcade Thor, give Hokkaido All files access in Android’s settings. Game folders and games set to Banana Native need it.
3. If games look wrong, try another graphics driver in Hokkaido’s settings.

#### Graphics driver on the AYN Thor

On the Thor’s own Qualcomm driver, Switch 2 games crash in Hokkaido within seconds. They run on Turnip, Mesa’s open-source driver. With [Foldcade Thor](../thor.md) **0.13.0** or later, root access and **Control this device** on, Foldcade sets Hokkaido up with Turnip before your first Switch 2 game:

- It only does this when Hokkaido is the build Foldcade installs, Hokkaido’s graphics driver is still the system one, and Hokkaido’s `gpu_drivers` folder has no other driver. A driver you add or pick in Hokkaido, globally or for one game, always wins, and Foldcade never removes one. Once Foldcade has seen a driver of yours, it leaves Hokkaido’s driver alone until Hokkaido is reinstalled, even if you go back to the system driver.
- Foldcade downloads one Turnip build tested on the Thor, [Banners-Turnip v27.0.0-20261212](https://github.com/The412Banner/Banners-Turnip/releases/tag/v27.0.0-20261212) (Mesa `8314cf0`, GPL-3.0), and checks its exact size and SHA-256 before using it. Foldcade never opens or loads it. A driver is code that runs inside Hokkaido, so this build is pinned in Foldcade and in Foldcade Thor, not taken from the newest release.
- The plugin adds it to Hokkaido’s folder as `foldcade-turnip-v27.0.0-20261212.zip` and selects it in Hokkaido’s settings while Hokkaido is closed.
- Hokkaido’s page under **Settings › Emulators** then shows **Hokkaido’s graphics driver · Turnip**. Press **A** and choose **Restore original** to go back to the system driver. Foldcade won’t change it again. The driver file stays in Hokkaido’s list, so you can still pick it there.
- If you delete Foldcade’s driver file in Hokkaido, Foldcade takes that as your choice. The row is hidden until your next game. Before that game starts, Foldcade puts the system driver back, the row reads **Restored**, and Foldcade doesn’t add the driver again, even after Clear storage.
- If you add a driver and remove it again before your next game, Foldcade can’t tell and still sets Turnip.

Put Switch 2 games in a Switch 2 folder, such as `switch2` or `Switch 2`. A Switch 2 `.nsp` or `.xci` file looks like a Switch one, and Foldcade can’t tell them apart without your console’s keys, so the folder decides. Anywhere else, these files are Switch games and open in Eden or Eden Duo. Hokkaido is offered only for Switch 2 games.

In your Switch 2 folder, Foldcade lists each of these as one game:

- a game file, `.nsp`, `.xci`, `.nsz`, `.xcz` or `.nup`
- a game folder, holding `base/exefs` (with `main` and `main.npdm`) and `base/romfs`, and any updates in `updates/<version>`

A game folder is named for its folder. Put each game folder in its own folder inside `switch2`. Hokkaido can open a game folder only with **All files access**. Without Foldcade Thor, turn it on in **Settings › Apps › Special app access › All files access › Hokkaido**. A game folder opens only from your device’s own storage or SD card. A game folder outside a Switch 2 folder isn’t listed, and nothing in its `base` or `updates` is.

Without All files access, Hokkaido can’t read the folder and refuses the game, sometimes with a message about keys or encryption. If a game folder won’t start, check this first.

Hokkaido can choose Banana Native automatically. You can also choose the engine in Hokkaido’s settings for each game. With All files access, Foldcade can pass a game’s path straight to Hokkaido. If the file has no shared path or the path contains `%`, `#`, `?` or `:`, Foldcade sends a content link instead. Banana Native may be unable to open that link.

#### Build Banana Native’s shaders

Banana Native builds a game’s shaders the first time the game needs each one, so a new scene or cutscene can stay black for a moment, and sometimes much longer. It can build the whole set ahead of time instead. With [Foldcade Thor](../thor.md) **0.23.0** or later, root access and **Control this device** on, Foldcade checks after you play a Switch 2 game in Hokkaido whether Banana Native still builds its shaders as you play:

- The first time it finds one, after the game is closed, Foldcade offers to build them all. **Open Banana Native** opens Banana Native’s own launcher on the same screen. There, choose the game, then **Storage › Prepare again › Build shaders**. The **Shaders** row at the top of Banana Native’s game page only explains shaders. The game’s tile may show only its first letter. If two tiles show the game, choose the one not marked **Game file gone**. Banana Native ignores requests from other apps, so Foldcade can’t open the game’s page or start the build for you.
- Until the set is built, the game’s **Y** menu has a **Shaders · Built as you play** row. Press **A** for the same choice. The offer after play mentions **Y › Shaders**, since it comes only once. The row goes away once Banana Native has built every shader.
- A build can take half an hour or more on the Thor, and Banana Native keeps shaders it already built. Keep the Thor charging. Once it starts, press **Home**, not **Play**, so Foldcade syncs your save. It keeps building while you play, even after you leave Banana Native.

Foldcade asks only once for each game, whatever you choose. It only reads Banana Native’s pack and never changes it. After an update to Banana Native that changes its shaders, a game plays on its older set and builds the new one as you play, so the row comes back until you build them again. A pack moved to another folder in Banana Native isn’t checked.

#### Sync Hokkaido saves with RomM

On a rooted AYN Thor, install or update [Foldcade Thor](../thor.md) to **0.2.0** or later. Give the plugin root access and turn on **Control this device**. Open **Settings › Emulators › Hokkaido** or start a game from Foldcade. The save folder links automatically. Without the plugin and its permissions, saves stay in Hokkaido on this device.

Start Hokkaido once to create your user. Keep its default save location. Foldcade checks the selected user and the game’s title ID before syncing. It can read a bracketed Switch 2 title ID in the file name, a NUP package, a game folder’s `main.npdm`, or supported NSP and XCI headers. Some files need your keys in Hokkaido. A title name alone never identifies a save. Check **Y › Saves** for the game’s status.

Close the game in Hokkaido before restoring a save. Foldcade checks for progress on this device before placing RomM’s copy and reads back the files after writing. If you see two saves, choose which to play. After play, it syncs the committed account save for that game, from either Hokkaido or Banana Native. Changing users during play keeps the original user’s progress as a Backup. Device saves, working folders, locks and save states stay on this device. If a save was interrupted, open the game in Hokkaido and close it normally before trying again.

### Swap2-Native: Nintendo Switch 2

Swap2-Native is experimental, and every release so far is a beta. It runs only some Switch 2 games, and says so when it can’t run one. It needs Android 13 or newer.

Hokkaido stays the player for Switch 2 games. Foldcade offers Swap2-Native under **Y › Open with** only for these games in your Switch 2 folder, and opens a game in it only when you choose it there:

- a `.nup` file
- a game folder, holding `base/exefs` (with `main` and `main.npdm`) and `base/romfs`

It can’t play `.nsp`, `.xci`, `.nsz` or `.xcz` files. If Hokkaido isn’t installed, pressing A on one of these games says so, and that Swap2-Native can be chosen under **Y › Open with**.

Foldcade installs Swap2-Native’s beta APK from GitHub, checks its signing key and the checksum GitHub publishes, and holds each new release for two days. Swap2-Native also has its own updater. Updates taken there skip Foldcade’s checks and its hold. Swap2-Native is MIT.

Before your first game in Swap2-Native, Foldcade reminds you once:

1. Without Foldcade Thor, open Swap2-Native and tap **Allow** to give it **All files access**. Without it, no game starts.
2. The first time you play a game, Swap2-Native opens with the game added. Tap **Play** there once to prepare it. After that, the game starts straight from Foldcade.

Foldcade opens a game in Swap2-Native by its path: the `.nup` file, or the game folder itself. So a game opens only from your device’s own storage or SD card. To play another game, quit the running one in Swap2-Native first.

On a rooted AYN Thor with [Foldcade Thor](../thor.md) **0.17.0** or later, give the plugin root access and turn on **Control this device**. Keep Swap2-Native’s default save folder. Foldcade syncs the game’s save with RomM in the same slot as Hokkaido. Close the game in Swap2-Native before syncing. With an older Foldcade Thor or without it, saves stay on this device.

If you picked a different save folder, the game has a separate device save, or Foldcade can’t find the game’s title ID, Foldcade explains why it can’t sync. For a missing title ID, add it in brackets to the file name, such as `Game [04007EF01F8AE000].nup`. Choose **Play anyway** to play without syncing or **Not now** to cancel. You also get that choice if you linked the save folder and Foldcade Thor can’t reach it.

### PPSSPP: PSP

PPSSPP chooses its own save folder, and Foldcade can’t change it. Set up the **Memory Stick folder** in PPSSPP first. Without automatic linking, open **Settings › Emulators › PPSSPP** in Foldcade and choose the same PSP folder. It contains `SAVEDATA` and `SYSTEM`. ISO, CSO v1, and PBP games can sync supported in-game saves. Use **Fix it** if Foldcade finds the save in a different readable folder.

### PPSSPP Duo: PSP

The game plays on the top screen. The bottom screen shows PPSSPP Duo’s dashboard, with save states, fast forward and rewind, a touch gamepad, or a companion screen for supported games.

Foldcade doesn’t install PPSSPP Duo for you. Its releases are signed with a public test key, so Foldcade can’t confirm that a download came from its developer. [Get PPSSPP Duo on GitHub](https://github.com/mkaflowski/PPSSPP-Duo/releases/latest), and update it from there.

PPSSPP stays the default for PSP. To play one game in PPSSPP Duo, choose it under **Y › Open with**. To use it for every PSP game, choose it in **Settings › Emulators › Systems**.

Give PPSSPP Duo its own **Memory Stick folder**. Both apps keep their settings in that folder, so sharing one lets each overwrite the other’s, and Foldcade won’t link the same folder to both. With Foldcade Thor 0.21.0 or later, choose **Skip for now** on PPSSPP Duo’s Welcome screen and Foldcade links it for you. Otherwise choose **Create or Choose a PSP folder**, make a new folder such as `Duo/PSP`, then pick that same **PSP** folder in **Settings › Emulators › PPSSPP Duo**.

PPSSPP and PPSSPP Duo share in-game saves through RomM. Close the game in one before playing it in the other. Save states stay on the device.

### Dolphin: GameCube

With Foldcade Thor 0.7.0 or later on a rooted Thor, Foldcade sets **GameCube Slot A Device** to **GCI Folder** for you.

For official Dolphin and ISO or GCM games, use the default **GameCube Slot A Device: GCI Folder**. With Foldcade Thor 0.4.0 or later, the save folder links automatically. Otherwise, choose **Settings › Emulators › Dolphin › Save folder**. Open Dolphin’s entry in Android’s picker if needed, then tap **Use this folder** and **Allow** before opening any folder inside it. If you reinstall Dolphin, allow its folder again.

Sync covers the in-game saves in that Slot A folder. Wii, RVZ, and shared memory card files stay with Dolphin. When Foldcade can’t check a GameCube folder card or you’re playing a Wii game, it gives Dolphin five seconds to finish saving before stopping it.

### Nintendo 64

With Foldcade Thor 0.11.0 or later and **Control this device** on, open M64Plus FZ or Mupen64Plus AE once. Foldcade follows the emulator’s save folder automatically. Check **Settings › Emulators** to see which folder it found. This also works with the Pro and Amazon editions of FZ.

Foldcade syncs in-game saves and Controller Pak data for uncompressed N64 games. Close the game normally before returning to Foldcade. With external storage, use the emulator’s menu to exit so it can finish copying saves to the shared folder. Foldcade hides **Close** for these games. After a crash, open the game again and close it normally before switching devices.

If Foldcade can’t read the settings or reach the folder, you can still play. Saves stay on this device until Foldcade can verify the folder. Save states stay in the emulator.

### Flycast: Dreamcast

On a rooted Thor with Foldcade Thor 0.9.0 or later, Foldcade can sync the A1 memory card for each GDI game with RomM. Keep the track files beside the GDI file.

With Foldcade Thor 0.10.0 or later, Foldcade sets up the VMU for you before you play a GDI game from RomM. If your shared A1 card holds saves, Foldcade asks first. The saves stay on the shared card. To switch back, choose **Settings › Emulators › Flycast › RomM saves setup › Restore original**.

To set it up yourself in Flycast, turn on **Per Game VMU A1**, turn off **Use Physical VMU Storage** and **Auto Load State**, and keep the default VMU folder.

If Foldcade says **Close the game in Flycast**, choose **Resume**, press Back to open Flycast’s menu and choose **Close Game**. Opening the menu alone keeps the memory card in use. Then press Home and choose **Y › Close** or **Restart** again. Check **Y › Saves** for the game’s status.

If Foldcade says **Couldn’t check Flycast’s memory card**, close the game the same way. Your save is then safe. If Foldcade asks again, choose **Not now** and start the game from Flycast’s list.

Other disc formats, shared cards and other VMU slots stay on the device. Without the save bridge, Flycast keeps its own saves.

### Other emulators

GBA.emu, GBC.emu, NES.emu, Snes9x EX+, and MD.emu can sync supported in-game saves. In the emulator, use **Options › File Paths › Saves › Select Folder**. Without automatic linking, choose the same shared folder in Foldcade. Foldcade Thor sets Launch Mode for you on first play. Without it, set **Options › System › Launch Mode** to **Main Slot (No State)**.

To undo the change, go to **Settings › Emulators**, choose the emulator, then **RomM saves setup › Restore original**. If you change Launch Mode yourself, Foldcade leaves it alone.

RetroArch has its own [save setup](retroarch.md#saves). Pizza Boy keeps its saves in its own app. Save states stay with the emulator.

## If Foldcade does not find an installed emulator

Check you’ve opened the emulator once and that the game plays there. If Foldcade still shows no compatible player, check the game’s file format and use a supported build of the emulator.

[All game guides](README.md)
