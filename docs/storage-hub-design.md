# Storage: design

Storage is one page where a player sees what fills their Thor and gives space back. It lists RomM downloads, local ROMs, saves, Foldcade's own files, and other apps, largest first. Anything Foldcade can safely remove can be checked and removed with one hold.

## Principles

1. **Largest first.** The question is "what is using my space", so every list is sorted by size, descending, and the answer is the first row. Until the player moves in a tab, the focus is on its first row, whichever row sizes sort there. Once they have moved or acted, the focus stays on its item through any re-sort, never on a position.
2. **Say what deleting costs before it happens.** The focused item always carries one plain line saying what happens after it is gone. That line says what a return needs: "RomM keeps it. Downloads again over Wi-Fi." or "No other copy. This removes it for good."
3. **Saves are never lost.** A save can be removed only when Foldcade has proof that RomM has the same save: the held slot's hash matches the ledger's `syncedHash` and the emulator's working copy matches it (`SaveStatus.Protected`). Anything else shows locked, with the reason and the way to fix it. This page never weakens save protection (see [save protection](save-protection-design.md)).
4. **One way to delete.** Check rows with **A**, then **hold X**. With nothing checked, holding X removes the focused row. The hold is the confirmation; there is no dialog. File deletion has no undo, so the hold uses the existing 0.8 s `DeleteHold` with its fill and shake. Checks belong to the tab they were made in, so nothing off-screen is ever deleted.
5. **Use both screens.** The bottom screen is the list. The top screen explains it: the focused item, what is checked, and the device's capacity.

## Where it opens

- **Settings › System › Storage.** The row's value is the free space on internal storage, "857 GB free". Under 10 GB free, the value uses the attention colour. A opens the page, as Set up saves opens from its row (`openSaveSetup` keeps the Settings page; B returns to the Storage row).
- **When a download fails for lack of space,** the failure dialog offers **A Storage** beside OK. Storage opens on Games.
- **Debug:** `--es foldcade.storage <tab>` opens it on a tab (`games`, `saves`, `apps`, `foldcade`). This is documented in `building.md`.
- Opening and closing follows the other full pages. It uses `ScreenLayout.pageScreen`, has an opaque backdrop, and moves off a screen that a game takes.

## Layout

Like Saves, the page is split across both screens: the showcase half goes on `Session.heroPanel` and the controls on `Session.controlsPanel`. With one screen, the controls show alone. The head then carries the free space, and the capacity strip sits under the tabs.

### Bottom screen: the list

```
┌───────────────────────────────────────────────┐
│ (B) Storage                                   │  head pill, as Saves
│ [L2]   Games · Saves · Apps · Foldcade   [R2] │  tabs, as All games
│ ┌───────────────────────────────────────────┐ │
│ │ ◯ [cover] Bayonetta 3            14.2 GB  │ │  focused row in the focus ring
│ │           Switch · Played in March        │ │
│ │ ● [cover] Skate 3                 7.1 GB  │ │  checked: filled check
│ │           PS3 · Never played              │ │
│ │ ◯ [cover] Picross Pack            1.2 GB  │ │
│ │           DS · Only copy                  │ │  exception status, attention colour
│ │ ⓘ [icon]  Genshin Impact         31.0 GB  │ │  Android game: App info, no check
│ │           Android · Played today          │ │
│ └───────────────────────────────────────────┘ │
│  Ⓐ Check   Ⓧ Hold to delete 2 · 21.3 GB   Ⓑ Back │  hints
└───────────────────────────────────────────────┘
```

**Row:**
- On the left, a check circle on deletable rows, a lock on locked rows, or nothing on App info rows.
- Then the art: the game cover, the app's icon, or a theme mark for Foldcade items.
- The name is on line one, and a quiet subline is on line two.
- The size is right-aligned and bold.

The subline gives the deciding facts: the system or kind, then when it was last played ("Played in March", "Never played"), then "SD card" when the item is not on internal storage. A status appears only when it is an exception, and it replaces the last-played fact:
- **Only copy**, in the attention colour;
- **Not on RomM yet**, in the attention colour and locked;
- **Playing**, **Paused** or **Downloading**, muted and locked.

The normal case, safely on RomM, is quiet.

**Tabs:** **Games · Saves · Apps · Foldcade**. The page opens on Games. L2 and R2 step the tabs, as on All games. Left and right on the D-pad step them too, since rows have no horizontal action. There are no per-tab totals; the top screen's strip carries the sizes.

- **Games** holds RomM downloads, local ROMs, and installed Android games, which are the same set All games calls games.
  - A RomM download's size is what deleting it frees: the files RomM put in its `roms/<romId>` folder, with updates and DLC. A file is RomM's when its `.verified` marker is beside it, the download's `rom.json` names it, or it is that file list or a transfer under way, in the folder itself, a version's `f…` folder or `disabled`. Anything else there was made by another app, such as a Peanuts build or Hokkaido's work folders, which RomM can't bring back: deleting the download leaves it, along with battery saves, and the folders that hold it. When such files are there, the cost line adds "Other apps’ files in its folder stay."
  - A local game and its RomM download each show the bytes they hold, even when they share a Home tile.
  - Android games are not checkable. A opens Android's App info, where Android uninstalls or clears data.
- **Saves** has one row per game with saves on the device. Its size is Foldcade's held copies plus the emulator's working file when Foldcade can name that file exactly. Shared containers, such as a PS2 memory card or a GameCube card, are not deletable per game; the row is locked with "Shared memory card".
  - The largest known sizes come first, with ties ordered by name. Unknown sizes follow.
- **Apps** lists the Apps folder's apps, emulators included, by app + data + cache (`StorageStatsManager`). A opens App info; there is no other action and no checks. Without usage access, the card shows "See how much space apps use" with an **Allow** button that opens Android's usage access page. Android games in Games need the same access, and show "—" for their size without it.
- **Foldcade** holds what this app keeps:
  - **Art cache:** "Downloads again over Wi-Fi as you browse."
  - **RetroArch cores:** "Downloads again over Wi-Fi when a game needs one." This covers the zips and the unpacked cores.
  - **BIOS from RomM:** only the files Foldcade placed whose hash still matches what it placed. "Placed again over Wi-Fi before a game needs it." This row is offered only if Foldcade does place it again before launch.
  - **Unfinished downloads:** `.partial` files of games not downloading now. "Downloads start over."
  - **Update files:** staged APKs that are not installing.
  - **Removal leftovers:** hidden files left in a game folder by a local removal that went through but couldn't delete every file. "Left from games you removed. No game uses them." Y skips this row: nothing brings these files back.
  - **A hidden game**, one row per game, named for it: a local removal that hid the game's files and stopped before deleting any. It has no check; **A Restore** puts the files' names back and the game returns to the library. "Removing this game stopped partway. Restore brings back the files still here." Its card doesn't repeat "Hidden files" from the row.

  Each row is deletable unless something is using it right now. A hidden game is never deletable.

  **How Storage tells them apart.** Removing a game with several files first renames every file to `.foldcade-remove-<id>-<name>`. A name on disk never proves anything: once every file is hidden and checked, and before any is deleted, Foldcade writes a record in its own storage (`local_removals`, with `commit()`) naming each file's size, last-modified time, folder and exact holding name. If the record can't be written, every file gets its name back. Each file leaves the record when it is deleted, and the record goes with its last file. A hidden file is a leftover only when a record names its size, time, folder and current name exactly, so a different file later put at the same path, as from a backup, is not one. Every other hidden file is shown as a game whose names can only go back, one row per removal and folder: a failed rollback, an interrupted removal, a build from before the record, or a copy in another folder. A game whose holding name would pass Android's 255-byte limit is never removed this way, since a provider would shorten the name instead of refusing it. Nothing is deleted on scan. Restoring a game takes the files that got their names back out of the record; leftovers of the same removal elsewhere stay.

**Loading:**
- Rows start from sizes Foldcade already knows (RomM's catalog size, its own folders), so the list appears at once.
- Measured sizes replace them in place. A row whose size is still being measured shows a quiet shimmer on its size.
- Newly found games without a size estimate wait for a size check before joining the list. Local folder results appear together once their sizes are checked, independently of save preparation. Games whose size can't be read go after the known sizes.
- The first Saves scan says "Checking which saves are backed up…" until it can show every row together. Later scans keep the previous rows visible as they remeasure.
- The focus stays on the first row until the player moves, then follows its item through any re-sort. Rows arrive in batches, and a later one is often larger than any before it, so a focus held from the first batch would open the list scrolled past the largest games.

**Empty and error states:**
- An empty tab gets a `CardNote`: "No games on this Thor", "No saves on this Thor", "Nothing to clear".
- With nothing checked and a focused row that can't be deleted, the X hint is hidden.

**Focus and A:**
- A toggles the check on a deletable row.
- On a locked row, A shows the reason as an in-card toast, the same line the top screen shows. A locked save also gets a way on: Saves for that game (`openSavePicker`).
- On an App info row, A opens App info.

**Y: Check all.** Y checks every row in the tab that can come back: RomM downloads, protected saves, and Foldcade's caches. Rows that are the only copy, such as local ROMs not on RomM, are always checked one at a time. So are the player's own ROM files even when RomM has the same game: the match is by catalog, not by bytes, so a player's own dump is never swept up by Y. Their row says "Your own file", muted, where a RomM download says when it was played, and their cost line says why: "Your own file, so Check all skips it. RomM has this game too." When everything Y would check is already checked, Y does nothing more and its hint steps aside; B clears the checks.

**B:**
- With checks in the tab, B clears them, the way B in Find clears the typing first.
- With none, B leaves the page.

### Top screen: the explanation

From top to bottom the top screen has the focused item, the basket line, and the capacity strip.

**Focused item.** The item is shown large, like the Saves top. On the left is the art. On the right is a card with:
- the name (heroTitle);
- the size as the large fact;
- facts led by symbols: system, where it is (Internal, or SD card, and the folder for local ROMs), includes (update vN, DLC), last played;
- **the cost line**, led by the cloud-check, the attention symbol or the lock: what deleting means, or why it is locked and the way on.

While the page has no rows yet, the area shows the overview instead: a large "857 GB free" and "of 942 GB on this Thor".

**Basket line.** It shows only while something in the tab is checked. It is one line above the strip: "2 to delete · 21.3 GB", plus "· 1 is the only copy" in the attention colour when that applies. While X is held, the line grows into the full basket over the focused item:
- up to five names with sizes, and "and 3 more";
- the cost lines that apply, deduplicated and counted whenever the basket holds more than one item ("RomM keeps 2 games. They download again over Wi-Fi.", "RomM keeps 1 game. It downloads again over Wi-Fi.", "1 has no other copy and is removed for good.", "Connect to Wi-Fi to bring saves back before you play.");
- the fill growing with `deleteProgress`.

Letting go early folds it back and shakes the hint, as `cancelDelete` does today.

**Capacity strip.** One full-width bar for internal storage, segmented into Games, Saves, Apps, Foldcade, **Android and other** (used minus what was counted), then free space. Each segment has its own palette colour from the theme's categorical colours. Android and other is a flat neutral grey and free space is the bare track; stripes only ever mark what is about to be freed. A legend underneath names each segment with its size. With an SD card mounted there is a second, slimmer bar, "SD card · 120 GB free of 128 GB". Checked items are drawn as a lifted, striped part of their segment, and the free label previews the result: "857 GB free → 878 GB". While X is held, the stripes drain into free space in step with the hold.

The used headline comes from the filesystem. The legend marks partial totals with "≈" and replaces them with the final sizes as tabs finish. Without usage access, Apps reads "—" and its bytes stay in "Android and other".

### After deleting

- Deleted rows fold out of the list, and the focus moves to the next row below, or above at the end.
- The bar animates to its new segments.
- The card shows the toast "Freed 21.3 GB".
- A row that failed stays checked with its reason in the toast: "Couldn't delete 1: Fantasy Life is playing". The successful ones go.
- A deleted RomM game's tile shows its cloud again on Home, through the existing `noteOffDevice`. A deleted local ROM is rescanned out of the library.
- Returning from App info measures that app again.

## Safety rules

Each rule applies to every item and is checked again at delete time, not only when the list was measured:

| Item | Deletable when | Status |
| --- | --- | --- |
| RomM download | its game is not running, paused, launching, downloading, or being removed (`busyOnDevice`) | "On RomM" only when the game was in the server's last catalog sync; otherwise **Only copy** (never checked by Y) |
| Local ROM | Foldcade has write access to every file of the game (picked tree with write grant, or a found folder with all-files access), the plugin can name the game's whole file set (single file, cue + bins, m3u + discs), and the game is not running | **Only copy** unless the same game is on RomM, when its row says "Your own file" and its cost line "Your own file, so Check all skips it. RomM has this game too.", and Y leaves it out. Its cost line: "No other copy. This removes it for good. Its saves stay." |
| Saves of one game | `SaveStatus.Protected` for every slot, no open incident, no pending handover, the game not running, and Foldcade can name the per-game files exactly | otherwise locked: "Not on RomM yet", "Shared memory card", "Playing", or "Paused" |
| Foldcade rows | nothing uses them right now (a core download, an art fetch, a BIOS placement, an install) | locked "In use" |
| Removal leftovers | each file, read again under the folder lock just before it goes, is unchanged since it was measured, still has the exact holding name, size and time in the same folder, and is still named by its removal's record; anything else stays | locked "Read only" |
| Hidden game (restore) | Foldcade can rename every file, each still has its exact holding name, and no file already has a name being put back, checked for all files before any is renamed | locked "Read only" or "Files unavailable" |

After Storage removes a save, Foldcade fetches and verifies the newest save for that emulator from the original RomM server before the game can start. If RomM cannot send it or the save cannot be placed, the game waits on a dialog with Try again and Not now. If RomM confirms it has no save for that emulator, Start without it resumes the ordinary launch. If the game uses a different emulator, the dialog names the one to switch back to. Playing a save chosen in Saves also settles the restore once Foldcade verifies placement. Deleting saves removes the emulator's working file and Foldcade's held copies for that game. RomM's copies stay. Foldcade keeps its safety copies of replaced saves (`save-backups`) and staged handovers.

## Copy

Foldcade's voice is plain and short, and nothing explains itself twice.

- Title: **Storage**. Tabs: **Games, Saves, Apps, Foldcade**.
- Free space: "857 GB free". Overview line: "of 942 GB on this Thor". SD card: "SD card · 120 GB free of 128 GB". Strip: "Android and other".
- Hints:
  - "Check", "Uncheck", "Hold to delete 2 · 21.3 GB" ("Hold to delete" alone with one focused and nothing checked);
  - "Check all";
  - "App info";
  - "Restore", on a hidden game;
  - "Back", or "Clear checks" on B while checks exist.
- Cost lines:
  - "RomM keeps it. Downloads again over Wi-Fi."
  - "Other apps’ files in its folder stay." after a download's line when its folder holds them; in a basket of more than one, "Other apps’ files in game folders stay."
  - "No other copy. This removes it for good. Its saves stay."
  - "Saves stay on RomM. Connect to Wi-Fi to bring them back before you play."
  - "Downloads again over Wi-Fi as you browse."
  - "Android removes it from App info."
- Locks:
  - While waiting to sync: "Not on RomM yet. Play and return Home online to sync, or open Saves."
  - While a protected save’s files are still settling: "Still syncing" on the row and "Foldcade is still syncing this save. Try again in a moment." on the card.
  - Save problems use the headline from Saves: "GBA.emu is saving somewhere else. Open Saves to fix it."
  - When the game's emulator is still open: "Eden open" on the row and "Eden is still open. Close it, then come back." on the card.
  - "On a shared memory card. Remove it in the emulator."
  - "Playing now." / "Paused. Close it from Home first." / "Downloading now." / "In use."
- Toasts: "Freed 21.3 GB", "Couldn't delete 1: …", "Restored Crash Bandicoot · 3 files", "Couldn’t restore: Crash Bandicoot · Another file already has one of its names.", and when only some came back, "Couldn’t restore: Crash Bandicoot · 2 of 3 files restored.".
- A local removal that went through but left files behind takes the game off Games like any removal, and counts the files: "Freed 8.4 MB · Couldn’t delete 1 file", with "What’s left is in Removal leftovers on the Foldcade tab." One that stopped and couldn't put every name back: "Nothing was deleted. Restore it from the Foldcade tab."
- Settings row: **Storage**, with the value "857 GB free".

## Out of scope

- Deleting another app's files directly. Android owns that; App info is the way.
- Files outside Foldcade's knowledge in shared storage, such as Downloads or another emulator's game copies. They are counted in Android and other, and in that app's size.
- Deleting anything on RomM.
