# Storage: design

Storage is one page where a player sees what fills their Thor and gives space back. It lists RomM downloads, local ROMs, saves, Foldcade's own files, and other apps, largest first. Anything Foldcade can safely remove can be checked and removed with one hold.

## Principles

1. **Largest first, always.** The question is "what is using my space". Every list is sorted by size, descending, so the answer is the first row.
2. **Say what deleting costs before it happens.** Every deletable item carries one plain line saying what happens after it is gone: "RomM keeps it. A downloads it again." or "No other copy. This removes it for good."
3. **Saves are never lost.** A save can be removed only when Foldcade has proof that RomM has the same save: the held slot's hash matches the ledger's `syncedHash` and the emulator's working copy matches it (`SaveStatus.Protected`). Anything else shows locked, with the reason and the way to fix it. This page never weakens save protection (see [save protection](save-protection-design.md)).
4. **One way to delete.** Check rows with **A**, then **hold X**. With nothing checked, holding X removes the focused row. The hold is the confirmation; there is no dialog. While X is held, the top screen shows exactly what goes and how much space returns. File deletion has no undo, so the hold uses the existing 0.8 s `DeleteHold` with its fill and shake.
5. **Use both screens.** The bottom screen is the list. The top screen explains it: the device's capacity, then the focused item, then the basket of checked items while there is one.

## Where it opens

- **Settings › System › Storage.** The row's value is the free space on internal storage, "857 GB free". Under 10% free or 5 GB, the value uses the attention colour. A opens the page, as Set up saves opens from its row (`openSaveSetup` keeps the Settings page; B returns to the Storage row).
- **Debug:** `--es foldcade.storage <tab>` opens it on a tab (`all`, `games`, `saves`, `apps`, `foldcade`). This is documented in `building.md`.
- Opening and closing follows the other full pages. It uses `ScreenLayout.pageScreen`, has an opaque backdrop, and moves off a screen that a game takes.

## Layout

Like Saves, the page is split across both screens: the showcase half goes on `Session.heroPanel` and the controls on `Session.controlsPanel`. With one screen, the controls show alone, and the capacity strip moves into the header.

### Bottom screen: the list

```
┌───────────────────────────────────────────────┐
│ (B) Storage                     857 GB free   │  head pill, as Saves
│ [L2]  All · Games · Saves · Apps · Foldcade [R2]│  tabs, as All games
│ ┌───────────────────────────────────────────┐ │
│ │ ◯ [cover] Bayonetta 3            14.2 GB  │ │  focused row in the focus ring
│ │           Switch · Update · On RomM       │ │
│ │ ● [cover] Skate 3                 7.1 GB  │ │  checked: filled check
│ │           PS3 · On RomM                   │ │
│ │ ◯ [art]   Art cache               412 MB  │ │
│ │           Downloads again as you browse   │ │
│ │ 🔒[cover] Sonic Boom   (save)      2.1 MB │ │  locked: lock in place of the check
│ │           3DS · Not on RomM yet           │ │
│ └───────────────────────────────────────────┘ │
│  Ⓐ Check   Ⓧ Hold to delete 2 · 21.3 GB   Ⓑ Back │  hints
└───────────────────────────────────────────────┘
```

**Row:** a check circle (or a lock), the art (game cover, the app's icon, or a theme mark for Foldcade items), the name on line one, and a quiet subline on line two. The subline is system or kind, then any extra (an update or DLC, "SD card" when the item is not on internal storage), then the status. The size is right-aligned, bold, in the row's own colour. The status words are:

- **On RomM** in the healthy colour.
- **Only copy** in the attention colour.
- **Not on RomM yet** in the attention colour, locked.
- **Playing** or **Downloading** in muted, locked.

The check circle is always visible on deletable rows, so checking needs no mode. A locked row has a lock glyph where the circle would be.

**Tabs:** L2 and R2 step them, as on All games. Left and right on the D-pad step them too, since rows have no horizontal action. Each tab shows its total under its name in the hint size ("Games 48.2 GB"); All shows no total. Switching tabs keeps the checks. The X hint always counts every check, across all tabs.

- **All** is everything Foldcade can remove (games, saves, Foldcade's files), merged by size. Other apps are left out because Foldcade cannot delete them.
- **Games** holds RomM downloads and local ROMs. A RomM download's size is its whole `roms/<romId>` folder: the files on disk, with updates and DLC. When a local file and a RomM entry are one game, the row is the local file's, marked "On RomM".
- **Saves** has one row per game with saves on the device. Its size is Foldcade's held copies plus the emulator's working file when Foldcade can name that file exactly. Shared containers, such as a PS2 memory card or a GameCube card, are not deletable per game; the row is locked with "Shared memory card".
- **Apps** lists every launchable app except Foldcade by app + data + cache (`StorageStatsManager`). A opens Android's App info for it, where Android clears data or cache. X opens Android's uninstall confirmation (`ACTION_DELETE`; Android confirms, so it is a press, not a hold). There are no checks. Without usage access, the card shows the existing usage-access ask: "See how much space apps use" with an **Allow** button.
- **Foldcade** holds what this app keeps:
  - **Art cache:** downloads again as you browse.
  - **RetroArch cores:** downloaded again when a game needs one.
  - **BIOS from RomM:** placed again before a game needs it.
  - **Unfinished downloads:** `.partial` files of games not downloading now.
  - **Old save copies:** `save-backups`. They can be removed only when every save on the device is on RomM.
  - **Update files:** staged APKs that are not installing.

  Each row is deletable unless something is using it right now.

**Empty and loading:**
- While a tab is being measured, its card shows the pulsing cloud note "Measuring…". Rows arrive as they are measured, sorted.
- An empty tab gets a `CardNote` ("No games downloaded", "No saves on this Thor").
- If nothing is checked or deletable, the X hint is hidden.

**Focus and A:**
- A toggles the check on a deletable row.
- On a locked row, A shows the reason as an in-card toast, the same line the top screen shows. A locked save also gets a way on: Saves for that game (`openSavePicker`).
- **Y** checks every deletable row in the tab, or clears them all when every one is already checked. Its hint reads "Check all" or "Clear checks".

### Top screen: the explanation

The top screen always ends with a **capacity strip**. Above the strip is the **subject**, whose content depends on what is in focus.

**Capacity strip.** One full-width bar for internal storage, segmented into Games, Saves, Apps, Foldcade and Other (Android and other files: used minus what was counted), then free space. Each segment has its own palette colour from the theme's categorical colours, and Other and free stay neutral. A legend underneath names each segment with its size. With an SD card mounted there is a second, slimmer bar, "SD card · 120 GB free of 128 GB", segmented the same way. Checked items are drawn as a lifted, striped part of their segment, and the free label previews the result: "857 GB free → 878 GB".

**Subject:**
- **Nothing focused yet**, or a tab is loading: the overview. A large "857 GB free" and a line, "of 942 GB on this Thor", over the bar, which is drawn larger.
- **A row in focus:** the item large, like the Saves top. On the left is the art. On the right is a card with:
  - the name (heroTitle);
  - the size as the large fact;
  - facts led by symbols: system, where it is (Internal, or SD card, and the folder for local ROMs), includes (update vN, DLC), last played;
  - **the cost line**, led by the cloud-check, the attention symbol or the lock: what deleting means, or why it is locked and the way on.
- **Something checked (the basket)** replaces the focused item's card. The title is "2 to delete · 21.3 GB". Then up to five names with sizes and "and 3 more". Then the cost lines that apply, deduplicated: "RomM keeps 2 games; they download again.", "1 has no other copy and is removed for good." in the attention colour, "Saves stay on RomM." Focusing a different row while things are checked keeps the basket and highlights that row in it, if it is checked.

**While X is held,** the basket's title fill grows with `deleteProgress`, and the checked stripes drain into free space in step. Letting go early drains them back and shakes the hint, as `cancelDelete` does today.

### After deleting

- Deleted rows fold out of the list, and the focus moves to the next row below, or above at the end.
- The bar animates to its new segments.
- The card shows the toast "Freed 21.3 GB", and the free value in the head counts up.
- A row that failed stays checked with its reason in the toast: "Couldn't delete 1: Fantasy Life is playing". The successful ones go.
- A deleted RomM game's tile shows its cloud again on Home, through the existing `noteOffDevice`. A deleted local ROM is rescanned out of the library.

## Safety rules

Each rule applies to every item and is checked again at delete time, not only when the list was measured:

| Item | Deletable when | Refused when |
| --- | --- | --- |
| RomM download | its game is not running, paused, launching, downloading, or being removed (`busyOnDevice`) | any of those |
| Local ROM | Foldcade has write access to every file of the game (picked tree with write grant, or a found folder with all-files access), and the plugin can name the game's whole file set (single file, cue + bins, m3u + discs) | read-only access, the file set is unknown, or the game is running |
| Saves of one game | `SaveStatus.Protected` for every slot, no open incident, no pending handover, game not running, and Foldcade can name the per-game files exactly | otherwise: locked, with "Not on RomM yet", "Shared memory card", or "Playing" |
| Foldcade cache rows | nothing uses them right now (a core download, an art fetch, a BIOS placement, an install) | in use |
| Old save copies | no save on the device is Waiting, DeviceOnly or Problem | any is |

Saves that are deleted are fetched again from RomM before the next start, as they are today for a new device. Deleting saves removes the emulator's working file and Foldcade's held copies for that game. It never removes RomM's copies; this page never talks to RomM to delete anything.

## Copy

Foldcade's voice is plain and short, and nothing explains itself twice.

- Title: **Storage**. Tabs: **All, Games, Saves, Apps, Foldcade**.
- Free space: "857 GB free". Overview line: "of 942 GB on this Thor". SD card: "SD card · 120 GB free of 128 GB".
- Hints:
  - "Check", "Uncheck", "Hold to delete 2 · 21.3 GB" ("Hold to delete" alone with one focused and nothing checked);
  - "Check all", "Clear checks";
  - "App info", "Uninstall";
  - "Back".
- Cost lines:
  - "RomM keeps it. A downloads it again." / "RomM keeps 2 games; they download again."
  - "No other copy. This removes it for good."
  - "Saves stay on RomM. They come back when you play."
  - "Downloads again as you browse." / "Downloads again when a game needs it."
- Locks:
  - "Not on RomM yet. Play and return Home to sync, or open Saves."
  - "On a shared memory card. Remove it in the emulator."
  - "Playing now." / "Downloading now."
- Toasts: "Freed 21.3 GB", "Couldn't delete 1: …".
- Settings row: **Storage**, with the value "857 GB free".

## Out of scope

- Deleting another app's files directly. Android owns that; App info is the way.
- Files outside Foldcade's knowledge in shared storage, such as Downloads or another emulator's game copies. They are counted in Other and in that app's size.
- Deleting anything on RomM.
