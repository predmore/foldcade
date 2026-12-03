# Add games from DroidDeck

Set up DroidDeck and check that the game plays there. DroidDeck handles the game and its saves.

## Add a shortcut

1. Make Foldcade Android’s Home app with **Settings › System › Set as Home**.
2. Open the game’s menu in DroidDeck and choose **Add to home screen**.
3. Return to Foldcade and open the **DroidDeck** folder.

## Add a folder of launch files

1. In DroidDeck, choose **Sync all game files to folder**.
2. Select a shared folder such as `ROMs/DroidDeck` and wait for the export to finish.
3. In Foldcade, use **Settings › Library › Add** and select that folder.
4. Look in **All games** or the **DroidDeck** folder. Press **A** to play. DroidDeck takes both screens.

Keep the `.steam` files and the hidden `.droiddeck-sync.json` file together. The hidden file tells Foldcade which app should open those games. Keep GameNative exports in a different folder.

## If a game is missing

- **Shortcut missing.** Make Foldcade Home first and add the shortcut again.
- **Folder missing games.** Let DroidDeck finish syncing, then return to Foldcade. If your build only exports `.droiddeck` files, use shortcuts.
- **Game opens in GameNative.** Check that the hidden file is still with the DroidDeck exports. If it’s missing, try syncing to a new empty folder and add that folder to Foldcade.
- **Game unavailable.** Check the game in DroidDeck itself.

[All game guides](README.md)
