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

## Build a Switch game in Peanuts Native

Once Peanuts is installed, open **Settings › Emulators › Peanuts Native**. **Game setup** shows where your downloads live. **Shared saves** connects progress to RomM. Each folder works across games.

1. Highlight a supported Switch game in Foldcade and press **Y**. If you see **Get Peanuts Native**, choose it to open the verified installer. Return to the game after installing.
2. Choose **Build in Peanuts**. For a game still on RomM, choose **Download for Peanuts** to fetch it first. Check the game version and folder in the guide. Add your own matching update. Keep the RomM download. If Peanuts already found its update, you can use it. Add any other updates from a separate folder. Removing the download can break the build and erase anything you put in the download folder.
3. If your own `prod.keys` and firmware ZIP are in RomM, choose **Keys from RomM**. Foldcade downloads and verifies them. Choose **Open Peanuts** and allow **All files access** when asked. In each file picker, open the sidebar and scroll to **RomM setup**. Pick `prod.keys` first, then choose **Firmware › Zip file** and pick the ZIP. If you already finished onboarding, use **Settings › Console**. [How RomM setup works](romm.md#switch-keys-and-firmware)
4. If you already have the files on your device, go straight to **Open Peanuts**. In Peanuts, choose the **Game folder** shown by Foldcade, or use **Settings › Library › Add folder › Games**. For RomM, select the `roms` folder under your server in `Android/media/app.foldcade/romm/servers`. [Peanuts scans two levels below it](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/android/app/src/main/java/dev/peanuts/ui/LibraryWalk.java), so this covers other downloads from that server too. For local games, choose your Switch folder.
5. Select the game in Peanuts and choose **Build**. Leave room for the game and a few extra GB. [Peanuts estimates 5–40 minutes on Thor](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/README.md#getting-started). When it finishes, return to Foldcade and choose **Y › Build or play in Peanuts › Play built game**. Next time, just press **A** on the game.

If you already built the game, choose **Play built game** right away. Only this choice switches the game to Peanuts. **Open Peanuts** and **Not now** keep your current player. You can switch back under **Y › Open with**. Finish saving and close the game before changing players.

If Peanuts shows **Choose firmware** instead of **Build**, open **Settings › Console › Firmware** in Peanuts for the exact reason. **Keys loaded** means Peanuts recognized the file. It may still lack a key needed to read the firmware’s fonts. In that case, add matching keys and firmware from your own console, then reopen the game. See [Peanuts’ keys and firmware guide](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/peanuts-docs/players/faq/keys-and-firmware.md).

If Peanuts says the game isn’t on Home, choose **Y › Build or play in Peanuts › Open Peanuts** to finish setup. Foldcade remembers opening setup but can’t see whether the build finished. If Foldcade can’t show a game folder, move your dump to shared storage or an SD card and add that folder. For different game versions or a missing game, check the [supported games and updates](https://github.com/igawa6/peanuts-native/blob/v0.2.1-1/README.md#supported-games). Foldcade uses the title ID when available, then an unambiguous game name. Use the original filename with the title ID in brackets for regional variants.

**Already using Peanuts?** In Peanuts, choose **Settings › Library › Add folder › Frontend** and add that folder to Foldcade. The small `.nutshell` entries open your builds directly. Adding both the original dumps and the Frontend folder gives you two tiles for each game. You can also put prepared `.nup` files in a `switch` folder.

### Share saves with Eden through RomM

Use the original Switch game’s RomM tile in Foldcade for both players. Use the same game version in Eden and Peanuts. A newer save may need a newer game update.

1. Close any running game. In Foldcade, open **Settings › Emulators › Peanuts Native › Shared saves**. You can also start from **Settings › Recomps › Peanuts Native › Saves** or the first **Play built game**.
2. Choose **Open Peanuts**. In Peanuts, open **Settings › Library**. If **Saves folder** is listed, keep using the folder shown there. Otherwise, choose **Add folder › Saves** and select **Internal storage › Peanuts Saves**. Foldcade prepares this folder with All files access. Otherwise, create it there. Peanuts copies existing default saves and asks which to keep if they differ.
3. Return to Foldcade. If you selected that folder in Peanuts, confirm **Use Peanuts Saves**. If you already use another shared folder or the button isn’t available, select **Choose folder** and allow the same folder you use in Peanuts. Pick the folder that holds all the games. Leave the individual game folders inside it alone.
4. Save in the game, close it and return to Foldcade. Let sync finish before switching players or devices. Foldcade checks the save before play and sends changed progress to RomM on return. If the two copies differ and Foldcade can’t tell which one you want, choose the progress to keep playing. Use **Y › Saves** to review versions.

**Picked a separate save folder for a game?** Peanuts keeps using that folder even after you set up shared saves. Back up the progress you want in Peanuts first. Under that game’s **Folders › Save folder**, **Default** clears the override without copying its files. If you already set the shared folder, go to **Settings › Library › Saves folder › Pick another** and pick the same shared folder again to copy default saves. If the separate folder held newer progress, restore its backup in Peanuts and verify the save before launching from Foldcade. Keep your original copies until you’ve checked **Y › Saves**.

Foldcade shares the first Peanuts user’s account save with [Eden’s selected profile](emulators.md#eden-nintendo-switch). Device saves, additional Peanuts users and per-game folder overrides stay outside this sync. If Peanuts has the save open or a save was interrupted, finish saving and close the game in Peanuts before trying again. Foldcade can’t read Peanuts’ own folder setting. If progress is missing, check the folder in both apps before playing further. **Play without syncing** skips sync for this launch.

A local shortcut and a RomM game can have separate tiles. Launch the RomM tile for shared progress. Foldcade can identify a Peanuts `.nutshell` shortcut by its bracketed title ID. A standalone `.nup` can be renamed independently of its contents, so it opens without automatic save sync.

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
