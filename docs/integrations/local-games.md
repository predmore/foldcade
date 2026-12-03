# Add game files from your Thor or SD card

Use your own ROMs (game files). Install a [supported emulator](emulators.md) and check that it can open a game before setting up the library.

## Add a folder

1. Put your files in folders named after their systems, such as `ROMs/gba` or `ROMs/psp`.
2. In Foldcade, choose **Add a folder** from the **Add games** tile. You can also open **Settings › Library › Add**, then **Folder** if asked.
3. In Android’s picker, select the games folder or an individual system folder. Tap **Use this folder**, then **Allow**.
4. Wait for the scan and open the system folder on Home, or choose **L1 › Games** and look in **All games**.

## Let Foldcade find your ROMs

Foldcade can find `ROMs` and `Emulation/roms` on internal storage and SD cards. Put at least one system folder inside, for example `gba` or `Nintendo - Game Boy Advance`. Choose **Allow** if Foldcade finds your library and asks. In Android, turn on **Allow access to manage all files** and go back. You can also start from **Settings › Library › Auto-find games**. Adding one folder yourself gives Foldcade access to just that folder and what is inside it.

## Folder names and formats

- **Files used by more than one system.** A PSP and a PS2 game can both end in `.iso`. Put them in `psp` and `ps2` so Foldcade knows which is which. [Supported systems and file endings](emulators.md#supported-emulators-and-formats)
- **Disc files.** Keep `.bin` tracks beside their `.cue` sheet and open the `.cue`. If your emulator supports playlists, an `.m3u` file can list disc names one per line to show a multi-disc game as one tile.
- **Zip files.** Put archives in the system folder. Unzip the ROM if your emulator needs the game file directly.

## BIOS

Some emulators need a BIOS, a copy of part of the original console’s software. Use your own files. Foldcade can look in a `bios` folder beside or inside your game folders. If Android only gave Foldcade access to a system subfolder, grant its parent so Foldcade can see both. Follow the [emulator’s setup](emulators.md) for any files it needs.

## Saves and missing games

- **I added more files.** Return to Foldcade to rescan.
- **A folder is empty.** Check its system folders and file endings. In **Settings › Library**, choose the folder and use **Pick again** if offered.
- **I want to stop scanning a folder.** Open the folder’s page in **Settings › Library** and choose **Remove**. This keeps the files on your Thor. To delete a game file, see [Storage](../storage.md).
- **I also have the same game on RomM.** If the file name and system match, Foldcade shows one tile and opens the local file. Saves can sync with a supported emulator and save setup. [RomM save sync](romm.md#save-sync)

[All game guides](README.md)
