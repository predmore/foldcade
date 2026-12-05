# Foldcade

Foldcade is a game launcher for the **AYN Thor** dual-screen handheld. The top screen showcases the game you highlight. Use the **D-pad** to browse your games on the bottom screen.

![Foldcade on a real Thor. Browsing Nintendo 3DS games on the bottom screen changes the artwork on the top screen.](docs/images/hero-browse.webp)

[Install Foldcade](#install-foldcade) · [Add your games](#add-your-games) · [Player guides](docs/README.md)

## Install Foldcade

1. On your Thor, open [Foldcade v0.1.20 on GitHub Releases](https://github.com/predmore/foldcade/releases/tag/v0.1.20), the latest stable release.
2. Under **Assets**, tap **foldcade.apk**. This is the signed Android installer.
3. Open the file. Tap **Install** or, if you already use Foldcade, tap **Update** when Android offers it. Updating in place keeps your library and settings.
4. Open **Foldcade** from your apps.

If Android asks to allow installs from your browser or file manager, allow it and return to the installer.

For future updates, open **Settings › About**. **Update automatically** can install updates while Foldcade is idle. If Android asks you to approve an update, open its notice in **R1**. When Foldcade shows install instructions on the other screen, press **D-pad Down**, then **D-pad Right**, then **A** to confirm, or **B** to cancel.

**New in v0.1.20.** Install Nintendo 64 ports in **Settings › Recomps** and choose one for a game with **Y › Open with**. [Release notes](https://github.com/predmore/foldcade/releases/tag/v0.1.20)

## Add your games

You supply your own ROMs (game files).

1. Open **Settings › Emulators** to install an emulator for the system you want to play. Open the emulator once to finish its setup. [Install and update emulators](docs/integrations/emulators.md#install-and-update-emulators)
2. Add your games from either place:

   - **Your Thor or SD card.** On Home, choose **Add games › Add a folder**, or open **Settings › Library › Add**. Choose **Folder** if asked. Select your games folder, then tap **Use this folder** and **Allow**. [Local game folders](docs/integrations/local-games.md)
   - **Your RomM server.** Choose **Sign in to RomM** during setup, or open **Settings › Library › Add › RomM server**. Follow the sign-in steps to add your library. [RomM setup](docs/integrations/romm.md)

## Play and organize

These are the default controller buttons. If you changed your button layout, follow the hints on screen.

| Press | What it does |
| --- | --- |
| **D-pad** | Move between tiles. |
| **A** | Open a folder or play the highlighted game. With the default layout, single-screen games open on top. |
| **X** | Play a game on the other screen when supported. Games that use both screens keep both. |
| **L1** | Open Foldcade’s menu for Home, Games, Apps, Edit home, and Settings. |
| **R1** | Open the Thor menu for brightness, Wi-Fi, Bluetooth, battery, and notifications. |
| **Y** | Open the highlighted tile’s menu. |
| **Select** | Find a game or app by name. |
| **B** | Go back. |

- **All games.** Choose **L1 › Games**, or open **All games** on Home. Use **L2** and **R2** to switch tabs, or **Select** to search.
- **Edit home.** Open **L1 › Edit home**. Choose **Tidy** to close gaps or **Hidden** to find something you removed from view. To put a game on the main grid, choose **Y › Add to › Home** on its tile.
- **Open with.** Highlight a game, press **Y**, and find **Open with**. Use **D-pad Left** or **D-pad Right** to choose a player for that game. **Default** follows the system’s player when one is installed. The row appears when Foldcade has a choice to offer or a saved choice to clear.

## More you can do

- **Play a recomp.** A recomp is an Android version of a game that uses your own compatible ROM. Install or update it in **Settings › Recomps**, then choose it under **Y › Open with**. Foldcade installs only verified releases from each port’s own GitHub project. The port may ask you to pick your ROM the first time. Foldcade cannot send that port’s progress to RomM or bring it across from an emulator. [Recomp setup and saves](docs/integrations/recomps.md)
- **Free up space.** Open **Settings › System › Storage** to see games, saves, apps, and files kept by Foldcade. Check the list before deleting. A RomM download can be downloaded again from your server. **Only copy** means deleting the file is permanent. [Storage guide](docs/storage.md)
- **Control the Thor.** The optional **Thor** plugin adds fan settings, stick lights, and screen controls on a Thor with root access and the matching device modules. Use **R1** to link or split the brightness sliders when available. [Thor plugin setup](docs/thor.md)
- **Stream from your computer.** Play games over your network with **Moonlight** and a computer running Sunshine or Apollo. The optional **Foldcade Moonlight** plugin adds controls on the bottom screen. [Moonlight setup](docs/integrations/moonlight.md)
- **Download your RomM games as you play.** Press **A** on a cloud-marked game. Foldcade downloads your file from your server before opening it. Downloaded games can play offline once ready. Supported in-game saves can sync with RomM 5.4 or later. [RomM downloads and saves](docs/integrations/romm.md)

## FAQ and troubleshooting

- **Do I need RomM?** No. Add folders from your Thor or SD card to play without a server.
- **Can Foldcade be my Android home screen?** Yes. Choose **Settings › System › Set as Home**. You can switch back under **Home app**.
- **A recomp asks for a ROM.** Open the port’s file picker and choose your own ROM. Check the [recomp guide](docs/integrations/recomps.md) for the region and version it expects.
- **My save is missing.** Check **Y › Open with** and switch back to the emulator or port you saved in. If you use RomM, open **Y › Saves** to check whether that game and emulator can sync, and whether setup is needed.
- **Something works differently than expected.** Some limits come from Android or another app. [Good to know](docs/good-to-know.md)
- **A game is missing.** Check **All games** first. If it’s there, use **Y › Add to › Home**. If it’s missing there too, check folder access and the [file formats](docs/integrations/emulators.md#supported-emulators-and-formats).

## Known issues

These are the known issues for v0.1.20. [Published release notes](https://github.com/predmore/foldcade/releases/tag/v0.1.20)

- The Thor hardware checklist is still open. Some features have only been tested on a computer so far. [Thor checklist](https://github.com/predmore/foldcade/issues/43)
- Foldcade reads GameNative’s Home shortcuts and exported `.steam`, `.epic`, `.gog`, `.amazon`, and `.pcgame` files. The private GameNative library is inaccessible to Foldcade. [GameNative library issue](https://github.com/predmore/foldcade/issues/100)
- Android games launched from Foldcade do not record play history or appear in **Recent** or **Most played**.
- On Android 17, the folder picker blocks folders under `Android/data`. To sync saves from there, first move the emulator’s data or save folder to shared storage. [Save folder setup](docs/integrations/emulators.md#set-up-saves-on-romm)
- If Android closes Azahar in the background to free memory, Foldcade can still show **Resume**. Android gives Foldcade no notice. The next press of **A** restarts the game through the save check.
- Foldcade cannot see the ARMSX2 option for a separate memory card per game. Games using it stay at **Save folder not checked yet**.
- PPSSPP chooses its own save folder. Foldcade checks where the saves land. [PPSSPP save setup](docs/integrations/emulators.md#ppsspp-psp)
- Recomp apps cannot receive the ROM directly from Foldcade yet. Most ask you to pick it in the port once.

## License and credits

Foldcade’s original code, artwork, and music use the [MIT License](LICENSE). Nunito Regular uses the [SIL Open Font License](themes/afterglow/OFL-Nunito.txt). The home music uses the MuseScore General SoundFont under its [MIT license and acknowledgements](licenses/MuseScore_General_License.md). Other credits are in [Credits](licenses/CREDITS.md).

Game artwork in the screenshot belongs to its owners.

## For developers

[Developer guide](docs/developers.md) · [Contributing](CONTRIBUTING.md)
