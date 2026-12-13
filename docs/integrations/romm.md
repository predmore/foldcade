# Connect your RomM library

RomM is a server for your own game collection. Foldcade can list and download your games from a RomM 5.x server. To sync supported saves, use RomM 5.4.0 or later.

## Connect with a code

1. Choose **Sign in to RomM** during setup, or open **Settings › Library › Add › RomM server**.
2. Scan the QR code with a phone on the same Wi-Fi. Enter your server address, including `https://` (or `http://` on your home network). If Foldcade finds your server, choose **Use this server** and scan its approval code.
3. On your phone, tap **Continue to RomM**, then **Approve Foldcade on RomM** when shown. Sign in on RomM and approve the request.
4. Wait for the library to load. Choose a game from its system folder or **L1 › Games**.

If the phone can’t reach the form, use **Or type it** on the Thor to enter the address and get a code. If a code expires, choose **Pair with phone** again. Foldcade stores a sign-in token from RomM so it can reconnect.

#### Sign in with a token

If you need to sign in by hand, create a client token in RomM with these permissions. RomM calls them scopes.

- Games and systems: `roms.read`, `platforms.read`
- Saves: `assets.read`, `assets.write`
- Thor registration: `devices.read`, `devices.write`
- Firmware: `firmware.read`

Add `me.read` if you want Foldcade to look up the RetroAchievements account linked to your RomM profile. Paste the token in **Token (optional)**, then choose **Connect**. [RomM’s token guide](https://docs.romm.app/latest/developers/client-api-tokens/)

Foldcade keeps one RomM server. To change or remove it, open its tile in **Settings › Library**, then choose **Edit connection** or **Sign out**. Changing to a different address while signed in requires a token for that server.

## Downloads and offline play

1. Press **A** on a game to download your copy from RomM and open it in your emulator. Watch the progress on its tile. **B** cancels while it waits or downloads.
2. Open the downloaded game again to play without downloading it a second time. It can play offline if Foldcade already has its library details and the emulator has what it needs.
3. To free space, open **Y** on the game and hold **A** on **Delete download**. This keeps your saves. You can also use [Storage](../storage.md) to clear several downloads.

If your local copy has the same system and file name as your RomM copy, Foldcade shows one tile and opens the file already on your Thor. For disc games, keep the disc files together on RomM, and include a playlist if you want to open several discs as one game. For Eden, Switch updates and add-ons RomM lists as **update** or **DLC** are downloaded with your game.

## Save sync

Use a supported player, meet its [save setup requirements](emulators.md), and check **Settings › Emulators › Set up saves** if offered. Foldcade brings supported in-game saves down before you start and uploads progress when you return to Foldcade. An open game you resume keeps its running session. Save states (snapshots made by an emulator) stay outside RomM sync.

For Switch games, Eden and Peanuts Native share one save history for the same RomM game. [Set up the Peanuts Saves folder once](recomps.md#share-saves-with-eden-through-romm). You can keep Eden’s usual data folder.

For Unleashed Recomp, allow **Unleashed Recomp game files** through **Settings › Emulators › UnleashedRecomp › Save folder**. To use shared storage, choose an **Android/media folder** in the app. Mods can redirect all three save files (SYS-DATA, ACH-DATA, and EXT-DATA). Foldcade pauses sync when it detects save redirection.

The grant follows the app’s **Game storage** choice. Finish syncing in Foldcade before switching storage. After any switch, check the saves in the newly selected folder before launching from Foldcade. The next sync can upload progress from that folder, even if you switched with the game closed.

1. Save inside the game, then return to Foldcade while online.
2. Check **Y › Saves** on the game for the save it’s using and any setup or upload notice.
3. If Foldcade finds two different saves, choose the progress you want to play. Read the device and time on each copy. Foldcade keeps both.

### Saves only on this device

If the game is only in a folder on your Thor, **Y › Saves** can show the file name and system to use when you add your own copy to RomM. Use the same file name so Foldcade can match it. If the current emulator cannot sync the save, the page may offer a compatible one. Progress stays with the original emulator when you switch. Moonlight, GameNative, and DroidDeck manage their saves outside Foldcade’s RomM sync.

## Your saves on RomM

**Y › Saves** lists every save RomM has for the game, with the count beside the title. Under **In use** come the one you're playing, then the save each other device or app plays, and any save another app put on RomM. Under **Older saves and copies**, the rest follow, newest first, a little dimmer. Each row has a tag that says what it is:

- **Playing**: the save Foldcade loads when you play here.
- No tag: the newest save another device or app plays, or a save another app put on RomM.
- **Older**: an earlier version of a device's save. RomM keeps these when a newer save comes in.
- **Backup**: a copy Foldcade kept before it replaced a save, for example when you chose a different save.
- **Kept copy**: a device's save that Foldcade set aside so a sync couldn't overwrite it.

The top screen shows the highlighted save in full: when it was made, what it is and why it's there (such as **This Thor's save from before another one replaced it** or **The save Argosy plays next**), which device and emulator made it, and its size. Times are in your local time. A Backup that holds the same save as an Older one is listed once.

RomM may limit how many Older saves it keeps.

### Delete an older save or copy

To clear out saves you no longer need, highlight an **Older** save, a **Backup** or a **Kept copy** and press **X**, then confirm **Delete**. The confirmation names the save by its time and the device it came from. For about 8 seconds the row reads **Deleting**, and **X** or **B** undoes it. After that, RomM removes the save for good. If a Backup holds the same save as the one you delete, it goes too (Saves shows them as one row).

- Foldcade syncs your progress first. If it can't reach RomM, nothing is deleted.
- Saves under **In use** can't be deleted: the save you're playing, the newest save of each other device or app, and saves other apps put on RomM.
- If Foldcade is waiting for you to choose between two saves of the game, choose first.

### Clean up old copies automatically

Backups and kept copies can pile up on RomM. To keep only the newest few for a game, open **Y › Saves** and press **Start**.

1. Press left or right to choose how many to keep: 3, 5 or 10 of the newest backups and kept copies.
2. Check the list. It shows exactly which backups and kept copies would go, with their times and sizes. The top screen shows how much room that frees.
3. Press **A**, then confirm **Remove and turn on**. With nothing to remove yet, confirm **Turn on**: the rule starts without removing anything. To change the number later, choose another and confirm.

From then on, each time you open **Y › Saves** for that game, Foldcade removes the backups and kept copies past that number and says how many it removed. It runs only there, while you can see it, never in the background. The top screen of **Clean up** shows the rule and its last run.

- The rule is off for every game until you turn it on. To turn it off, open **Clean up** and press **X**.
- It never removes a save under **In use**, an **Older** save, another app's save, or progress that isn't on RomM yet. RomM keeps its own number of Older saves.
- It runs with the same checks as **Delete**: Foldcade syncs first and doesn't remove anything while a delete can still be undone, while two saves are waiting for you to choose, or while **Saves** asks you to pick which save to play. While a game is open it waits, and goes ahead when you close the game. A rule belongs to the game on the RomM server you set it on.

Foldcade never deletes saves on RomM unless you delete one or turn the cleanup rule on.

## Choose a save

Open **Y › Saves**, highlight the save, and press **A**, then confirm **Play**. This starts the game with that save. Foldcade syncs your current progress first and keeps the save you were playing as a backup on RomM if it needs to replace it. Playing the save that's already **Playing**, or any copy of it, just starts the game: RomM gets no new version. **Playing** marks the save Foldcade is using for the emulator. If the save came from a different emulator, it might be incompatible.

To make a save the one another device or app plays, highlight it and press **Y**, choose whose save it replaces, then confirm **Replace** (or **Copy** for an empty slot). The save that was there stays on RomM. Any save in the list can be played or copied, including an Older save, a Backup or a kept copy.

Some games must be downloaded first so Foldcade can find where to put the save. Connect to RomM before choosing. If you cleared a local save using **Storage**, reconnect before playing so Foldcade can bring it back.

## Firmware

If a supported emulator needs a BIOS or firmware (software from the original system), it can use your own files from your RomM server or a [local BIOS folder](local-games.md#bios). Check [your emulator’s setup](emulators.md) and follow the folder prompts. Foldcade leaves an existing BIOS in place.

### Switch keys and firmware

**Peanuts Native** · Put your own `prod.keys` and a matching firmware ZIP in the Switch firmware section of RomM. With RomM connected and the verified Peanuts app installed, open a [supported game’s build guide](recomps.md#build-a-switch-game-in-peanuts-native) and choose **Keys from RomM**. Foldcade picks the newest numbered ZIP and checks the files against RomM’s sizes and available checksums. Peanuts checks whether the keys work with the firmware.

If you see **Check your Switch keys**, Foldcade found a likely mismatch before downloading the ZIP. For firmware 23.0.1 it checks for the key names Peanuts needs to read the system fonts. It does not log key values. Replace the keys or ZIP in RomM with a matching pair, then choose **Keys from RomM** again. **Try anyway** continues the import if the version in the filename is inaccurate. Other firmware versions go directly to Peanuts for validation.

For up to 20 minutes, **RomM setup** appears in the Android file picker’s sidebar. Only Peanuts Native can open those two files, read-only. Foldcade keeps them in its private cache and leaves Downloads alone. If the folder disappears, choose **Keys from RomM** again. After importing them in Peanuts you can build other games without downloading the keys or firmware again.

**Eden** · Give Foldcade access to Eden’s data folder by following [Eden’s folder setup](emulators.md#eden-nintendo-switch). Foldcade can add your own missing keys and firmware from RomM. If asked to restart Eden, save any game that’s open first. Choose **Continue**, tap **Force stop** in Android and confirm, then press **B** and try the game again. If you use a custom system storage folder in Eden, manage its firmware in Eden.

## If something goes wrong

- **Cannot connect.** Check that the address works from the Thor. Make sure the phone and Thor share a network if you use the QR code. Try a fresh approval code.
- **Library is missing games.** Check your RomM account can see them, then choose **Settings › Library › Sync games**.
- **A download is waiting.** RomM may be preparing the file. Leave it to finish or press **B** to cancel. If you ran out of room, choose **Storage** when offered.
- **Progress is missing.** Check **Y › Saves** and the **R1** notices. If you played offline, reconnect and allow the upload before continuing on another Thor. Use the same emulator or core when checking for your old progress.

[All game guides](README.md)
