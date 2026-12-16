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

Add `me.read` if you want Foldcade to look up the RetroAchievements account linked to your RomM profile. On a rooted Thor, that username also fills in [RetroAchievements sign-in](../thor.md#retroachievements). Signing out of RetroAchievements in Foldcade leaves your emulators signed in. Paste the token in **Token (optional)**, then choose **Connect**. [RomM’s token guide](https://docs.romm.app/latest/developers/client-api-tokens/)

Foldcade keeps one RomM server. To change or remove it, open its tile in **Settings › Library**, then choose **Edit connection** or **Sign out**. Changing to a different address while signed in requires a token for that server.

## Downloads and offline play

1. Press **A** on a game to download your copy from RomM and open it in your emulator. Watch the progress on its tile. **B** cancels while it waits or downloads.
2. Open the downloaded game again to play without downloading it a second time. It can play offline if Foldcade already has its library details and the emulator has what it needs.
3. To free space, open **Y** on the game and hold **A** on **Delete download**. This keeps your saves. You can also use [Storage](../storage.md) to clear several downloads.

If your local copy has the same system and file name as your RomM copy, Foldcade shows one tile and opens the file already on your Thor. For disc games, keep the disc files together on RomM, and include a playlist if you want to open several discs as one game.

### Choose a game version and DLC

Keep each complete version in the same game folder on RomM. For example, a Switch 2 game can have two `.nup` files at the top of its folder, an `updates/` folder and a `dlc/` folder. RomM should list each complete file as **game** and the extras as **update** or **dlc**. Foldcade keeps a single tile for that RomM entry. Disc sets and playlists still open together.

- Press **Y › Version** to choose which file opens next. Foldcade keeps a previous single-version download selected when it recognizes it. Otherwise, pressing **A** asks you to choose before the first download. From that list, press **Y** to choose DLC before downloading. Press **B** to return to the same version and see the new total. **B** from the version list backs out.
- Each version has its own game file. Foldcade reuses verified updates and DLC across versions, moving them next to the game when you play. The download estimate includes any missing updates and enabled DLC. The other screen shows details for the focused file, including its original filename when needed to tell files apart. When a file has only a build number, Foldcade shows that number and keeps RomM’s order.
- **Last opened** marks the version Foldcade most recently sent to the emulator on this device. Selecting a version or downloading it leaves that marker where it was. When the available version numbers are comparable, **Newest** and **Older** show their order even after you play. Foldcade asks before you switch to a version it can identify as older than the one you last opened. Only the game knows which version wrote a save.
- Press **Y › DLC** to turn individual extras on or off. All start on. With several packs, **X** turns them all off or back on. If you started with a mix, press **Y** in the same list to restore it after either bulk change. Foldcade downloads the selected game, updates and enabled DLC separately when you play. Turning off a downloaded pack keeps a local copy for later and takes it out of the game's folder at the next launch. Your emulator decides which extras it can use.
- During a download, use the D-pad to browse. Press **B** to return to the downloading game, then **B** on that game to cancel. For larger downloads, the game card estimates the time left after a few seconds. If RomM supplied a way to check the partial game file, the version list estimates how much is left. Press Play again to resume. If the server has changed the file or can’t resume it, the download starts over.
- If a pack fails to download, Foldcade keeps the files that finished. When only DLC is missing, choose **Try again** or **Play without it**. Playing without missing packs turns just those packs off. The game card reminds you how many packs you skipped. Turn them back on in **Y › DLC** to retry the next time you play.
- Close a running game before starting another version. Resuming continues the version already running. Foldcade remembers your choices on this device and keeps earlier downloads available. To free that space, hold **A** on **Delete downloads** in the game's menu. This removes all downloaded versions and their add-ons for that game.

Use the same emulator if you want to continue a save. Check the game's save compatibility before switching back to an older version. On a rooted Thor, [Hokkaido can sync Switch 2 account saves](emulators.md#sync-hokkaido-saves-with-romm) with Foldcade Thor 0.2.0 or later.

## Save sync

Use a supported player, meet its [save setup requirements](emulators.md), and check **Settings › Emulators › Set up saves** if offered. Foldcade brings supported in-game saves down before you start and uploads progress when you return to Foldcade. An open game you resume keeps its running session. Save states (snapshots made by an emulator) stay outside RomM sync.

Eden, Eden Duo and Peanuts Native share one save history for the same RomM game. For Peanuts, [set up the Peanuts Saves folder once](recomps.md#share-saves-with-eden-through-romm). Each Eden keeps its own data folder. All three use Eden’s slot on RomM. **Y › Saves** shows **Eden** (or **Eden or Peanuts Native** with Peanuts selected) for Foldcade saves tagged as Eden, because the tag can’t tell which of them wrote that version.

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

**Hokkaido** · Put your own `prod.keys` and a firmware ZIP with its version in the name, such as `Firmware 23.0.1.zip`, in RomM’s Switch 2 or Switch firmware section. The ZIP must contain only `.nca` files at the top level, with no folders. For each missing item, Foldcade looks under Switch 2 first, then Switch. It picks the newest numbered ZIP and checks file sizes and available checksums.

If Foldcade installed [Hokkaido](emulators.md#hokkaido-nintendo-switch-2), sign in to RomM and enable **Control this device** with rooted [Foldcade Thor](../thor.md) **0.15.0** or later. Start a game with Hokkaido closed. Hokkaido makes its folders on its first start, so this begins with the next game. That game can take a few minutes longer to start while the firmware downloads. Foldcade adds only a missing `prod.keys` and fills only a missing or empty firmware folder. It leaves existing files alone, including `title.keys` and `console.keys`. To update firmware, use Hokkaido. If RomM is offline or has no files, the game opens as usual. This setup is for Hokkaido’s own engine. Banana Native doesn’t use it.

**Peanuts Native** · Put your own `prod.keys` and matching firmware ZIP in RomM’s Switch firmware section. While you’re signed in and Foldcade hasn’t detected any builds yet, [starting a supported game in Peanuts](recomps.md#build-a-switch-game-in-peanuts-native) fetches the keys and newest numbered ZIP automatically. Foldcade checks sizes and available checksums. In Peanuts’ file pickers, open **Switch keys & firmware (RomM)** in the sidebar and choose each file.

If the download fails, Peanuts still opens and you can pick local files. For firmware 23.0.1, Foldcade warns if the keys appear to lack the names needed for system fonts. Peanuts checks compatibility. Use a matching pair from your console.

Only the verified Peanuts app can read these private copies. Foldcade clears them when it detects a build, you change servers, Foldcade restarts or 24 hours pass, whichever comes first.

**Eden** · Give Foldcade access to Eden’s data folder by following [Eden’s folder setup](emulators.md#eden-nintendo-switch). Foldcade can add your own missing keys and firmware from RomM. If asked to restart Eden, save any game that’s open first. Choose **Continue**, tap **Force stop** in Android and confirm, then press **B** and try the game again. If you use a custom system storage folder in Eden, manage its firmware in Eden.

## If something goes wrong

- **Cannot connect.** Check that the address works from the Thor. Make sure the phone and Thor share a network if you use the QR code. Try a fresh approval code.
- **Library is missing games.** Check your RomM account can see them, then choose **Settings › Library › Sync games**.
- **A download is waiting.** RomM may be preparing the file. Leave it to finish or press **B** to cancel. If you ran out of room, choose **Storage** when offered.
- **Progress is missing.** Check **Y › Saves** and the **R1** notices. If you played offline, reconnect and allow the upload before continuing on another Thor. Use the same emulator or core when checking for your old progress.

[All game guides](README.md)
