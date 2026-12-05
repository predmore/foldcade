# Play a recomp

A recomp is an Android version of a game that runs using your own compatible ROM. The ROM is the original game file. The Android installer, called an APK, installs the port.

## Install the port

1. Open **Settings › Recomps** and choose the port.
2. Choose **Install** or **Update** when available. Follow any Android prompts.
3. If Android shows its confirmation on one screen, follow Foldcade’s instructions on the other. Press **D-pad Down**, then **D-pad Right**, then **A** to confirm, or **B** to cancel.

Foldcade downloads APKs only from each port’s own GitHub releases. It checks that the APK carries the project’s expected signing certificate before installing. New releases wait two days after publication or changes to the download files. Turn on **Update automatically** on a port’s page to get its updates when ready. Android still asks before installing them.

## Open your game with the port

1. Add your own compatible game file from a [local folder](local-games.md) or from [your RomM server](romm.md).
2. Highlight the game and press **Y**. On **Open with**, press **D-pad Left** or **D-pad Right** to choose the installed port.
3. Go back with **B**, then press **A** on the game. Follow Foldcade’s setup instructions. Most ports ask you to pick your ROM inside the app once.

**Open with** lists installed ports that match your game. Some ports require a specific region or revision. If you only see the port in **Android Games**, you can open it there and follow its setup. **Default** uses the system’s installed player when there is one. If no system player is installed, it can use a matching port.

## How the game reaches the port

Foldcade hands your game to the port when the port can take it:

- **Sends the file:** Foldcade gives the port the game file itself. Sonic 3 A.I.R. reads your ROM straight away. Peanuts Native opens the file by its path, so it works with games in a folder on your device storage (not in Foldcade’s own downloads) and needs **All files access** for Peanuts Native.
- **Opens your game:** Gen1Recomp opens on your game, such as Crystal. Import the ROM there the first time. After that, the game is ready when you start it from Foldcade.
- **Game folder:** Foldcade copies your ROM into the folder the port reads, after you choose that folder once.
- **In-app picker:** The port only opens at its own start screen. Pick your ROM there once. Most ports keep their copy, so you don’t need to pick it again.

Other ports can’t take a game from another app yet. Their apps only accept a ROM from their own picker or folder, so Foldcade can’t send yours:

- Zelda64 Recompiled, Starship, Goemon 64 Recompiled, Banjo: Recompiled, Perfect Dark, Donkey Kong 64 Recompiled, Conker’s Bad Fur Day Recompiled, Moon Pearl, Gen2Recomped, Pokémon Emerald Dual Screen, Phantom Hourglass Recomp and Spirit Tracks Recomp: pick your ROM in the app once.
- Ship of Harkinian, 2 Ship 2 Harkinian and sm64coopdx: Foldcade copies the ROM into their folder instead.
- Snap64Recomp and Golden Sun Recompiled: put your ROM in the folder the app reads.
- Dusklight, Mareshine, Link’s Awakening Recomp, Breath of the Wild Recomp, TotK Native, Wind Waker HD Recomp, Unleashed Recompiled and Precursor: pick your disc image or game folder in the app once. After that, Foldcade opens the app at its start screen.

## Which file should I pick?

### Game Boy / Color / Advance

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Gen1Recomp (Pokémon Red/Blue/Yellow, Gold/Silver/Crystal, GBA Gen 3) | Opens your game | Pick your own Pokémon dump in Gen1Recomp’s file picker the first time. | Keep a backup |
| Gen2Recomped (Gold/Silver/Crystal and more) | In-app picker | Pick your own Pokémon dump in Gen2Recomped’s file picker. | Keep a backup |
| Pokémon Emerald Dual Screen (pokeemerald port) | In-app picker | Pick your own Pokémon Emerald (US) ROM in the app. This port requires a device that can run 32-bit apps. | User-accessible folder |
| Golden Sun Recompiled **Experimental** | Game folder | Put your Golden Sun ROMs in the app’s ROMs folder (Golden Sun Recompiled on shared storage). Allow all-files access. | User-accessible folder |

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
| sm64coopdx | Automatic | Grant sm64coopdx file access and put your US .z64 in its user folder, or use its picker. | User-accessible folder |
| Perfect Dark | In-app picker | Pick your US Perfect Dark ROM in the launcher, then tap Play. | Private app storage |
| Snap64Recomp (Pokémon Snap) | Game folder | Point Snap64Recomp at the folder holding your Pokémon Snap (US) ROM. | User-accessible folder |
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
| Mareshine (Super Mario Sunshine) | Game folder | Pick your US Super Mario Sunshine ISO inside Mareshine. | User-accessible folder |

### Switch / Wii U

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Link’s Awakening Recomp (Switch) | In-app picker | Copy your own extracted game folder (exefs and romfs) to the device and pick it in the app. | User-accessible folder |
| Wind Waker HD Recomp (Wii U) | In-app picker | Pick your own Wind Waker HD disc image (or .wua) in the app. | Keep a backup |
| Breath of the Wild Recomp (Switch) **Experimental** | In-app picker | Pick your own extracted Breath of the Wild folder (exefs and romfs). | Keep a backup |
| TotK Native (Switch) **Experimental** | In-app picker | Follow TotK Native’s setup and pick your own game files. Use extracted ExeFS and RomFS folders, or an XCI/NSP, the 1.4.3 update and your prod.keys. Allow all-files access. | User-accessible folder |
| Peanuts Native (Switch, multi-title) **Experimental** | Sends the file | Add your keys, firmware and game folder in Peanuts Native’s first-run setup. Bring your prod.keys, a firmware dump and a folder of NSP/XCI games. | Keep a backup |

### Xbox 360 / PS2

| Port | ROM handoff | Game setup | Saves |
| --- | --- | --- | --- |
| Unleashed Recompiled (Android) | In-app picker | Use Install game in the launcher and pick your dump (zip or folder). | Private app storage |
| Precursor (Jak and Daxter trilogy, PS2/PS3 era) **Experimental** | In-app picker | Pick your Jak disc ISO in Precursor’s guided start. | Private app storage |

If Foldcade offers to copy your ROM, you can choose **Set up in app** to pick it inside the port instead. If a port is missing from **Open with**, check for the right region and revision and try an unzipped ROM. Foldcade checks the contents of the ROM, so renaming it won’t make it compatible.

Experimental ports can be unstable. Keep a separate save backup. Peanuts Native matches the title IDs in the [published list for the catalog release](https://github.com/igawa6/peanuts-native/blob/v0.1.10-1/peanuts/release-titles.txt).

## Keep your saves

**Not synced** means the port keeps its own saves. Foldcade cannot send them to RomM, restore them on another Thor, or move your emulator’s progress into the port. When you switch players, return to the one you originally played in to find its save.

Open **Settings › Recomps**, choose the port, then open **Saves** for backup instructions. For example, Starship has an export in its saves manager. Some ports keep saves in private Android folders. Clearing app data or uninstalling can erase those saves.

**Different key** means the installed app uses a different signing key, so Android won’t update it in place. Perfect Dark 1.0 and 2.0.0 use different keys. **Replace** means uninstalling your current copy first, which can erase its saves. Foldcade has no backup of them. Check the port’s recovery instructions and make sure you can restore your progress before replacing it. Keep the installed version if you can’t recover that save.

[All game guides](README.md)
