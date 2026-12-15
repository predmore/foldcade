# Play with RetroArch

RetroArch runs games through **cores**, which are pieces of software for different systems. Use your own game files.

## Set up RetroArch

1. Get the 64-bit Android version from [RetroArch’s official downloads](https://www.retroarch.com/?page=platforms). The Google Play build can’t open games from Foldcade.
2. Open RetroArch and allow file access. If Foldcade shows **RetroArch can’t read games yet**, choose **Allow file access**, allow it in Android’s app settings, then return.
3. Add your games from [folders](local-games.md) or [RomM](romm.md).

## Let Foldcade see your cores

1. In Foldcade, open **Settings › Emulators › RetroArch › Cores**, or follow the prompt before you play.
2. Choose RetroArch’s top folder, the one that contains `cores`. Tap **Use this folder**, then **Allow**.
3. Press **A** on a game. If the core is missing, Foldcade can download it for compatible RetroArch builds. Press **B** to cancel the download. To install a core yourself, use RetroArch’s **Online Updater › Core Downloader**.

Once Foldcade can see the cores, use **Y › Open with** to pick a different installed one for a game.

## Systems and cores

Foldcade uses the first installed core in the row unless you choose another.

| System | Example folder | Cores, in order |
| --- | --- | --- |
| Game Boy, Game Boy Color | `gb`, `gbc` | Gambatte, SameBoy, mGBA |
| Game Boy Advance | `gba` | mGBA, VBA-M, gpSP |
| Nintendo DS | `ds` | melonDS DS, melonDS, DeSmuME |
| Virtual Boy | `virtualboy` | Beetle VB |
| NES / Famicom | `nes` | Mesen, FCEUmm, Nestopia |
| Super Nintendo | `snes` | Snes9x, Snes9x 2010, bsnes |
| Nintendo 64 | `n64` | Mupen64Plus-Next, ParaLLEl N64 |
| Genesis / Mega Drive | `genesis` | Genesis Plus GX, PicoDrive |
| Master System | `sms` | Genesis Plus GX, PicoDrive, Gearsystem |
| Game Gear | `gg` | Genesis Plus GX, Gearsystem |
| Sega CD / Mega-CD | `segacd` | Genesis Plus GX, PicoDrive |
| Sega 32X | `sega32x` | PicoDrive |
| Saturn | `saturn` | YabaSanshiro, Beetle Saturn, Yabause |
| Dreamcast | `dreamcast` | Flycast |
| PlayStation | `ps1` | PCSX-ReARMed, SwanStation, Beetle PSX HW, Beetle PSX |
| PSP | `psp` | PPSSPP |
| PC Engine / TurboGrafx-16 | `pcengine`, `tg16` | Beetle PCE Fast, Beetle PCE, Beetle SuperGrafx |
| PC Engine CD | `pcenginecd` | Beetle PCE Fast, Beetle PCE |
| Atari 2600 | `atari2600` | Stella, Stella 2014 |
| Atari 7800 | `atari7800` | ProSystem |
| Atari Lynx | `atarilynx` | Handy, Beetle Lynx |
| Neo Geo Pocket, Neo Geo Pocket Color | `ngp`, `ngpc` | Beetle NeoPop, RACE |
| WonderSwan, WonderSwan Color | `wonderswan`, `wonderswancolor` | Beetle WonderSwan |
| ColecoVision | `colecovision` | Gearcoleco, blueMSX |

## BIOS

Some cores need a BIOS from your own console. Foldcade can place yours from [a local BIOS folder](local-games.md#bios) or [your RomM server](romm.md#firmware) into RetroArch’s `system` folder. If Foldcade names a missing file, put your own copy in the folder it shows. If RetroArch uses a different BIOS folder, choose it when asked.

## Saves

With Foldcade Thor 0.7.0 or later on a rooted Thor, Foldcade sets RetroArch to sort saves by core only, outside the game folder. If a change could hide local saves, Foldcade asks first.

On a rooted AYN Thor with [Foldcade Thor](../thor.md) 0.8.0 or later and **Control this device** on, choose **Settings › Directory › Save Files** in RetroArch and skip to step 3. Foldcade follows that folder unless you already chose one manually. For other setups, start at step 1.

1. In Foldcade, open **Settings › Emulators › RetroArch** and allow the save folder. If the picker opens at `RetroArch`, tap **Use this folder** so Foldcade can use its `saves` folder.
2. In **RetroArch Settings › Directory › Save Files**, choose the same saves folder.
3. In **RetroArch Settings › Saving**, turn on **Sort Saves into Folders by Core Name**. Turn off **Sort Saves into Folders by Content Directory** and **Write Saves to Content Directory**.
4. Save your settings and quit through RetroArch’s menu.

Sync covers supported `.srm` in-game saves. Save states, many disc memory cards, and special files such as Dreamcast VMUs stay in RetroArch. Keep the same core when you want to continue an existing save.

## If something goes wrong

- **Black screen or RetroArch’s menu.** Check that the game is on the Thor or SD card, that the core is installed, and that it has any BIOS it needs. For a failed core download, choose **Try again** or **Open RetroArch** to install it there.
- **My save is missing.** Check the core under **Y › Open with**. Open **Y › Saves** and choose **Fix it** if Foldcade asks. A RetroArch override for one game or core can change where it saves.
- **I want to close a game.** Quit through RetroArch’s menu. Give it time to write an in-game save before switching games.

[All game guides](README.md)
