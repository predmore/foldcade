# Foldcade

**Turn your AYN Thor into a two-screen game console.**

Browse your games on the bottom screen while the top screen fills with the highlighted game's art. Your ROMs, your RomM server, Switch 2 games, PC streams and Android games share one library. Everything works from the controller, and your saves follow you.

<p align="center"><img src="docs/images/readme/home.webp" width="420" alt="Foldcade on a Thor. The top screen shows the highlighted game's artwork, play time and save status. The bottom screen shows the game grid."></p>

**[Download Foldcade](https://github.com/predmore/foldcade/releases/latest)** · [What you get](#what-you-get) · [Install](#install-foldcade) · [Recommended setup](docs/recommended-setup.md) · [All guides](docs/README.md)

## What you get

### Two screens working together

The top screen shows your game with large artwork and logos, and the bottom screen is where you choose. By default, press **A** to play on the top screen or **X** to play on the bottom one. During a single-screen game, the free screen becomes a command center: jump back to your library, or check the game's achievements from RomM. Games that use both screens, such as 3DS and DS games, take both.

### All your games in one library

Add folders from your Thor or SD card, connect a [RomM](https://romm.app) server, or bring in Android games, Steam, GOG and Epic games from GameNative, DroidDeck games and PC streams. Foldcade sorts them by system and finds the artwork. Press **Select** to search everything by name. [Ways to add games](docs/integrations/README.md)

### Your RomM library, downloaded when you play

RomM games show up on the grid before they're on your Thor. Press **A**, and Foldcade downloads the game and opens it. Downloaded games then play offline. When a game has several versions, you choose which one to download and which DLC to include. [RomM guide](docs/integrations/romm.md)

### Saves that follow you

Foldcade brings your latest save down from RomM before a game starts and uploads your progress when you're done. **Y › Saves** shows each save RomM keeps for the game, with its device, emulator and time. If two saves disagree, you choose which one to keep. Foldcade keeps a backup before it replaces a save, and it only deletes a save on RomM when you ask it to. [How save sync works](docs/integrations/romm.md#save-sync)

<p align="center"><img src="docs/images/readme/game-menu.webp" width="360" alt="A game's Y menu with Saves, Open with, Version, DLC and Fan."> <img src="docs/images/readme/saves.webp" width="360" alt="The Saves page: the save in use is marked Playing, with earlier saves marked Backup and Older."></p>
<p align="center"><sub>Press <b>Y</b> on a game for its menu. <b>Saves</b> lists every save RomM keeps, newest first.</sub></p>

### Switch and Switch 2

Play Switch 2 games with Hokkaido. On a rooted Thor, Foldcade gives Hokkaido the graphics driver it needs, brings your own keys and firmware down from RomM, and syncs your saves. For Switch, use Eden, or Peanuts Native, which builds supported games to run natively on the Thor. [Emulators](docs/integrations/emulators.md#hokkaido-nintendo-switch-2)

### Emulators set up from Settings

**Settings › Emulators** gets you emulators for 24 systems, from Game Boy to Switch 2, plus everything [RetroArch](docs/integrations/retroarch.md) covers. For most, Foldcade downloads the publisher's own release, verifies it and keeps it updated. New releases wait two days, so a broken one doesn't reach you. The rest link to their download page or Google Play. [Emulators and formats](docs/integrations/emulators.md)

### Foldcade Thor sets up the rest

On a rooted Thor, turn on the free **Foldcade Thor** add-on, and Foldcade does the setup you'd otherwise do by hand:

- links each emulator's save folder for RomM, including emulators that keep saves private to themselves
- turns on the emulator options that save sync needs, and asks first if a change could hide progress
- installs and updates emulators and recomps without Android's prompts
- gives itself and your emulators the access they need, so there are no permission pages
- signs RetroArch, PPSSPP, Dolphin, Flycast and ARMSX2 in to RetroAchievements with one sign-in
- adds fan, stick light and per-screen brightness controls to Foldcade's menus

[What Foldcade Thor does](docs/thor.md)

### Recomps

A recomp is an Android version of a game built from your own ROM. **Settings › Recomps** has 28 of them, including Ship of Harkinian, Zelda64 Recompiled, Sonic 3 A.I.R. and Starship. Pick one under **Y › Open with**, and it opens like any other game. [Recomp guide](docs/integrations/recomps.md)

### Your PC, streamed to your Thor

Play your PC games on the Thor. Foldcade streams them with Moonlight from a PC running Sunshine or Apollo, which are free streaming apps. With the free **Foldcade Moonlight** add-on, the game fills the top screen and the bottom one becomes a companion: a trackpad, PC keys, a keyboard, stream stats and a **Disconnect** button. [Moonlight guide](docs/integrations/moonlight.md)

### And more

- **RetroAchievements.** Sign in once under **Settings › Library › RetroAchievements**. [RetroAchievements](docs/thor.md#retroachievements)
- **Everything from the controller.** **L1** opens Foldcade's menu, and **R1** opens the Thor menu with brightness, Wi-Fi, battery and notifications.
- **Play activity.** Foldcade tracks your play time, so you can see your most played games and a calendar of your play.
- **Themes and music.** Foldcade has its own home music and button sounds. Add theme packs under **Settings › Look**. [Themes](docs/themes.md)
- **Storage.** **Settings › System › Storage** shows what's using space and frees it safely. [Storage guide](docs/storage.md)
- **Backups.** **Settings › System › Backup** saves your Home, collections, settings and play time to one file.
- **Updates.** Foldcade keeps itself and its add-ons up to date at quiet moments.

## Install Foldcade

1. On your Thor, open [the latest Foldcade release](https://github.com/predmore/foldcade/releases/latest).
2. Under **Assets**, tap **foldcade.apk**.
3. Open the file, then tap **Install** (or **Update**, which keeps your library and settings).
4. Open **Foldcade**. To make it your home screen, choose **Settings › System › Set as Home**.

If Android asks to allow installs from your browser or file manager, allow it and go back to the installer.

### Add your games

You supply your own ROMs (game files).

1. Open **Settings › Emulators** and install an emulator for each system you play. Open each one once to finish its setup.
2. Add your games:
   - **From your Thor or SD card.** On Home, choose **Add games › Add a folder**, select your games folder, then tap **Use this folder** and **Allow**. [Local game folders](docs/integrations/local-games.md)
   - **From RomM.** Choose **Sign in to RomM** during setup, or open **Settings › Library › Add › RomM server**, and approve Foldcade from your phone. [RomM setup](docs/integrations/romm.md)

## Go further: the recommended setup

Foldcade runs on a stock Thor. On this setup, it also sets up your emulators and save folders for you, syncs Switch 2 saves, and adds fan, stick light and per-screen brightness controls.

| Layer | What it adds |
| --- | --- |
| [LineageOS 24](https://wiki.lineageos.org/devices/odin2thor/) | Android 17 on the Thor |
| [Magisk](https://github.com/topjohnwu/Magisk) | Root access |
| [thor-features](https://github.com/Wingdom/thor-features) | Fan, stick lights and per-screen brightness on LineageOS |
| **Foldcade + Foldcade Thor** | Your library, plus the automatic setup above |
| [RomM](https://romm.app) 5.4 or later | Your game library and save sync on your own server |
| **Foldcade Moonlight** + Sunshine or Apollo | PC streaming with a companion screen |

Setting it up takes an afternoon. It means unlocking the bootloader, which erases the Thor, so read the guide before you start. **[Recommended setup guide](docs/recommended-setup.md)**

## Controls

| Press | What it does |
| --- | --- |
| **D-pad** | Move between tiles. |
| **A** | Play the highlighted game, or open a folder. |
| **X** | Play on the other screen. |
| **Y** | Open the tile's menu: **Saves**, **Open with**, **Version**, **Art** and more. |
| **L1** | Foldcade's menu: Home, Games, Apps, Edit home and Settings. |
| **R1** | The Thor menu: brightness, Wi-Fi, Bluetooth, battery and notifications. |
| **Select** | Find a game or app by name. |
| **B** | Go back. |

These are the default buttons. If you changed your button layout, follow the hints on screen.

## FAQ

- **Do I need root?** No. Without root, Foldcade still plays, downloads and syncs saves for many emulators once you pick their save folder, and Android asks before each install. Root lets Foldcade Thor pick save folders and install emulators for you. A few emulators, such as Hokkaido for Switch 2, sync saves only with root.
- **Do I need RomM?** No. Folders on your Thor or SD card work without a server. You'll need RomM for downloads and save sync.
- **Does Foldcade work on stock Android?** Yes. The recommended setup uses LineageOS because thor-features, which adds the fan, light and screen controls, is built for it.
- **My save is missing.** Open **Y › Open with** and switch back to the emulator you saved in. If you use RomM, check **Y › Saves**.
- **A game is missing.** Look in **All games**. If the game is there, choose **Y › Add to › Home**. If it isn't, check folder access and the [file formats](docs/integrations/emulators.md#supported-emulators-and-formats).
- **Something works differently than expected.** Some limits come from Android or from another app. [Good to know](docs/good-to-know.md)

## License and credits

Foldcade’s original code, artwork, and music use the [MIT License](LICENSE). Nunito Regular uses the [SIL Open Font License](themes/afterglow/OFL-Nunito.txt). The home music uses the MuseScore General SoundFont under its [MIT license and acknowledgements](licenses/MuseScore_General_License.md). Other credits are in [Credits](licenses/CREDITS.md).

Foldcade isn't affiliated with AYN. Game artwork in the screenshots belongs to its owners.

## For developers

[Developer guide](docs/developers.md) · [Contributing](CONTRIBUTING.md)
