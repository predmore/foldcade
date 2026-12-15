# Play a recomp

A recomp is an Android version of a game that runs using your own compatible ROM. The ROM is the original game file. The Android installer, called an APK, installs the port.

## Install the port

1. Open **Settings › Recomps** and choose the port.
2. Choose **Install** or **Update** when available. Follow any Android prompts. On a rooted Thor with [Foldcade Thor](../thor.md) 0.6.0 or later, there are none.
3. If Android shows its confirmation on one screen, follow Foldcade’s instructions on the other. Press **D-pad Down**, then **D-pad Right**, then **A** to confirm, or **B** to cancel.

Foldcade downloads APKs only from each port’s own GitHub releases. It checks that the APK carries the project’s expected signing certificate before installing. New releases wait two days after publication or changes to the download files. Turn on **Update automatically** on a port’s page to get its updates when ready. Android asks before installing them unless Foldcade Thor installs them for you.

## Open your game with the port

1. Add your own compatible game file from a [local folder](local-games.md) or from [your RomM server](romm.md).
2. Highlight the game and press **Y**. On **Open with**, press **D-pad Left** or **D-pad Right** to choose the installed port.
3. Go back with **B**, then press **A** on the game. Follow Foldcade’s setup instructions. Most ports ask you to pick your ROM inside the app once.

**Open with** lists installed ports that match your game. Some ports require a specific region or revision. If you only see the port in **Android Games**, you can open it there and follow its setup. **Default** uses the system’s installed player when there is one. If no system player is installed, it can use a matching port.

## Build a Switch game in Peanuts Native

1. Install **Peanuts Native** from **Settings › Recomps**. On a [supported Switch game](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/README.md#supported-games), choose **Y › Open with › Peanuts Native**. Press **B**, then **A**. Foldcade downloads the game if needed and shows the supported versions. Choose **Play** to open Peanuts Home.
2. Allow **All files access** in Peanuts. If it asks for keys or firmware, open the file picker’s sidebar and choose **Switch keys & firmware (RomM)** for `prod.keys` and the ZIP, or pick your own files. [How Foldcade gets the files](romm.md#switch-keys-and-firmware)
3. For the games folder, choose **Switch games (RomM)** in the sidebar or select your local Switch folder. You can add folders later under **Settings › Library › Add folder › Games** in Peanuts. Keep the RomM download and add any matching update from a separate folder.
4. To [sync saves with RomM](#share-saves-with-eden-through-romm), open **Settings › Library** in Peanuts. Set **Saves folder** to **Peanuts Saves** or the folder you linked in Foldcade. Choose **Add folder › Saves** if there isn’t one. The first play stays local while Foldcade waits for Peanuts to use the folder.
5. Find the game under **Build needed** in Peanuts. Check the game version against the guide, then choose **Build** and **Play**. Building can take a while. Once Foldcade sees the game’s Peanuts shortcut or working save folder, **A** starts it directly.

Already using Peanuts? Its **Frontend** folder contains `.nutshell` shortcuts that open builds directly. A prepared `.nup` file also opens directly, without automatic save sync.

Peanuts Native runs many games, so Foldcade files it with the emulators. Open its tile in **Emulators** to go straight to Peanuts Home. It stays there even when your library has games it plays.

### Share saves with Eden through RomM

Use the original RomM tile and the same game version in both players. Close the game and back up existing progress before changing folders or players.

1. With **All files access**, Foldcade links **Internal storage › Peanuts Saves** automatically. It keeps any folder you already linked. To choose another shared folder, use **Settings › Emulators › Peanuts Native › Shared saves**.
2. In Peanuts, open **Settings › Library › Saves folder**. If there isn’t one, choose **Add folder › Saves**. Select **Peanuts Saves** in the sidebar or the same folder you linked in Foldcade, then start a game.
3. Check **Y › Saves** in Foldcade. While Foldcade says Peanuts isn’t using the folder yet, play stays local. Foldcade won’t restore or upload anything from that folder. Start the game in Peanuts, then close it and return to Foldcade. **Launch the RomM tile again before switching players or devices.** Foldcade compares the saves on this launch and asks which to keep if needed. Let sync finish when you return.

After reinstalling Peanuts, sync turns back on once a game writes a new save.

Only the first Peanuts user’s account save syncs with [Eden’s selected profile](emulators.md#eden-nintendo-switch). Additional users, device saves and per-game folder overrides stay separate. Foldcade can’t read Peanuts’ current folder setting. If progress is missing, check both apps’ folders and the game’s override before playing further.

Some Switch games, including **SONIC X SHADOW GENERATIONS**, run several programs. Eden keeps their saves in separate folders. Peanuts uses one folder for the whole game. If two programs use the same file path for different data, Foldcade names the conflicting paths and stops before copying anything into Peanuts. You can play without syncing for that launch.

When syncing progress from Peanuts, Foldcade checks known game rules first. For example, it puts `gene_NX` in the Sonic Generations folder even if an older save used the main folder. You may see a one-time upload or a prompt to choose between saves.

For other files, Foldcade uses the program folders from the last save it synced or placed. For new paths, it can check the selected Eden profile if it has a previous save layout and knows the game has multiple programs. If it can’t identify a single owner, it uses the account folder. When syncing from Eden, Foldcade keeps each program’s copy, even if only one changed.

## How the game reaches the port

Foldcade hands your game to the port when the port can take it. The **ROM handoff** column in the tables below says which way each port works:

- **Sends the file:** Foldcade sends your game file. Sonic 3 A.I.R. reads it straight away. Peanuts Native opens prepared `.nup` files and `.nutshell` entries by their shared storage path.
- **Opens your game:** Peanuts Native starts a built game by its title ID. Gen1Recomp opens on your game, such as Crystal. Import the ROM there the first time. After that, Foldcade starts that game directly.
- **Game folder:** Foldcade copies your ROM into the folder the port reads, after you choose that folder once.
- **Your folder:** Put your ROM in the folder the port reads yourself.
- **In-app picker:** The port opens at its own start screen. Pick your ROM there once. Most ports keep their copy, so you don’t need to pick it again.

Ports marked **In-app picker**, **Game folder** or **Your folder** can’t take a game from another app. They only accept a ROM from their own picker or folder.

## Which file should I pick?

### Game Boy / Color / Advance

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Gen1Recomp (Pokémon Red/Blue/Yellow, Gold/Silver/Crystal, GBA Gen 3) | Opens your game | Pick your own Pokémon dump in Gen1Recomp’s file picker the first time. | Keep a backup |
| Gen2Recomped (Gold/Silver/Crystal and more) | In-app picker | Pick your own Pokémon dump in Gen2Recomped’s file picker. | Keep a backup |
| Pokémon Emerald Dual Screen (pokeemerald port) | In-app picker | Pick your own Pokémon Emerald (US) ROM in the app. This port requires a device that can run 32-bit apps. | User-accessible folder |
| Golden Sun Recompiled **Experimental** | Your folder | Put your Golden Sun ROMs in the app’s ROMs folder (Golden Sun Recompiled on shared storage). Allow all-files access. | User-accessible folder |

### Nintendo DS

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Phantom Hourglass Recomp | In-app picker | Pick your Phantom Hourglass ROM in the launcher; the app builds the game on your device. | Private app storage |
| Spirit Tracks Recomp | In-app picker | Pick your USA 1.0 Spirit Tracks ROM in the launcher. | Private app storage |

### Nintendo 64

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Zelda64 Recompiled | In-app picker | Pick your US Majora’s Mask 1.0 ROM in Zelda64 Recompiled. | Private app storage |
| Ship of Harkinian | Game folder | Put your supported Ocarina of Time ROM in SOH, or pick it inside the app. | User-accessible folder |
| 2 Ship 2 Harkinian | Game folder | Put your supported Majora’s Mask ROM in 2S2H, or pick it inside the app. | User-accessible folder |
| Starship | In-app picker | Pick your US Star Fox 64 ROM in Starship. | Keep a backup |
| Goemon 64 Recompiled | In-app picker | Pick your US Goemon ROM in Goemon 64 Recompiled. | Private app storage |
| Banjo: Recompiled | In-app picker | Pick your US Banjo-Kazooie 1.0 ROM in Banjo: Recompiled. | User-accessible folder |
| sm64coopdx | Game folder | Choose sm64coopdx’s user folder once, and Foldcade copies your US .z64 there. Allow sm64coopdx all-files access. | User-accessible folder |
| Perfect Dark | In-app picker | Pick your US Perfect Dark ROM in the launcher, then tap Play. | Private app storage |
| Snap64Recomp (Pokémon Snap) | Your folder | Point Snap64Recomp at the folder holding your Pokémon Snap (US) ROM. | User-accessible folder |
| Donkey Kong 64 Recompiled (Android) | In-app picker | Pick your NTSC-U 1.0 Donkey Kong 64 ROM in the app. | Private app storage |
| Conker’s Bad Fur Day Recompiled (Android) | In-app picker | Pick your US Conker’s Bad Fur Day ROM in the app. | Private app storage |

### SNES / Genesis

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Moon Pearl (A Link to the Past) | In-app picker | Pick your US A Link to the Past ROM once; the app extracts what it needs. | Keep a backup |
| Sonic 3 A.I.R. | Sends the file | Use Open with to send your Sonic 3 & Knuckles ROM to Sonic 3 A.I.R. | Private app storage |

### GameCube / Wii

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Dusklight (Twilight Princess) | In-app picker | Pick your own Twilight Princess disc image in Dusklight. | User-accessible folder |
| Mareshine (Super Mario Sunshine) | In-app picker | Pick your US Super Mario Sunshine ISO inside Mareshine. | User-accessible folder |

### Switch / Wii U

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Link’s Awakening Recomp (Switch) | In-app picker | Copy your own extracted game folder (exefs and romfs) to the device and pick it in the app. | User-accessible folder |
| Wind Waker HD Recomp (Wii U) | In-app picker | Pick your own Wind Waker HD disc image (or .wua) in the app. | Keep a backup |
| Breath of the Wild Recomp (Switch) **Experimental** | In-app picker | Pick your own extracted Breath of the Wild folder (exefs and romfs). | Keep a backup |
| TotK Native (Switch) **Experimental** | In-app picker | Follow TotK Native’s setup and pick your own game files. Use extracted ExeFS and RomFS folders, or an XCI/NSP, the 1.4.3 update and your prod.keys. Allow all-files access. | User-accessible folder |
| Peanuts Native (Switch, multi-title) **Experimental** | Opens your game | [Build once in Peanuts](#build-a-switch-game-in-peanuts-native) using your NSP, XCI, NSZ or XCZ, matching update, keys and firmware. | [Share with Eden through RomM](#share-saves-with-eden-through-romm) |

With [Fractal](emulators.md#fractal-wii-u) installed too, Wind Waker HD Recomp stays the default for Wind Waker HD. Choose Fractal on **Open with** to play it there instead. Other Wii U games open in Fractal.

### Xbox 360

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Skate 3 Mobile | In-app picker | Pick your Skate 3 ISO on the app’s first-run screen. The app then downloads Title Update 3 from a third-party site, or you can pick that file yourself. | Private app storage |

With [Xendroid+](emulators.md#xendroid-xbox-360) installed too, a port made for the game stays its default. Choose Xendroid+ on **Open with** to play the game there instead. Other Xbox 360 games open in Xendroid+.

### PS2

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Precursor (Jak and Daxter trilogy, PS2/PS3 era) **Experimental** | In-app picker | Pick your Jak disc ISO in Precursor’s guided start. | Private app storage |

If Foldcade offers to copy your ROM, you can choose **Set up in app** to pick it inside the port instead. If a port is missing from **Open with**, check for the right region and revision and try an unzipped ROM. Foldcade checks the contents of the ROM, so renaming it won’t make it compatible.

Experimental ports can be unstable. Keep a separate save backup. Peanuts Native compatibility follows the [0.2.1 catalog](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/peanuts/release-titles.txt).

## Recomp apps you installed yourself

Foldcade lists ports that ship recompiled or decompiled code. It doesn’t list a port that bundles the original game’s art, audio or other files, or copies its original code as is. If you install one of those apps yourself, Foldcade may still recognise it. It doesn’t download or update it, and it only recognises a copy signed with the key it expects.

1. Add the game to Foldcade under its system, for example in an `Xbox 360` folder, with the game’s usual name.
2. Highlight the game. Its **Opens with** line shows the app under its own name. If another player is the default, press **Y** and choose the app on **Open with**.
3. Press **A**. The app opens at its own start screen. Pick your game files there the first time. The bottom screen shows where the file is.

The ROM handoff is **In-app picker**: Foldcade can’t give these apps your game. Saves stay inside the app, so Foldcade can’t see, sync or back them up, and clearing the app’s data or uninstalling it erases them. When a matching game is in your library, the app’s own tile leaves **Android Games**. Without one, the app stays there.

## Keep your saves

**Not synced** means the port keeps its own saves. Foldcade cannot send them to RomM, restore them on another Thor, or move your emulator’s progress into the port. When you switch players, return to the one you originally played in to find its save.

Open **Settings › Recomps**, choose the port, then open **Saves** for backup instructions. For example, Starship has an export in its saves manager. Some ports keep saves in private Android folders. Clearing app data or uninstalling can erase those saves.

**Different key** means the installed app uses a different signing key, so Android won’t update it in place. Perfect Dark 1.0 and 2.0.0 use different keys. **Replace** means uninstalling your current copy first, which can erase its saves. Foldcade has no backup of them. Check the port’s recovery instructions and make sure you can restore your progress before replacing it. Keep the installed version if you can’t recover that save.

[All game guides](README.md)
