# Add games from GameNative

With [Foldcade Thor](../thor.md) 0.14.0 or later and root access, return to Home after installing a Steam, GOG or Epic game in GameNative. Open the **GameNative** folder to play it. Foldcade reads the store, game ID and title from a temporary copy of the library. Your games, accounts and saves stay with GameNative.

For other stores, GameNative Gold or a device without the plugin, use a shortcut or an export. These also work if GameNative changes its database format.

## Add one game

1. Set up the game in GameNative and make sure it plays there.
2. Make Foldcade Android’s Home app with **Settings › System › Set as Home**.
3. In the game’s options in GameNative, choose **Add to home screen**.
4. Return to Foldcade and open the **GameNative** folder.

## Add exported games

1. Choose **Export for frontend** in GameNative. If your build has **Frontend Sync**, you can also use it to keep a folder of launch files up to date.
2. Save the files in a shared folder such as `ROMs/GameNative`, keeping their original endings (`.steam`, `.epic`, `.gog`, `.amazon`, or `.pcgame`).
3. In Foldcade, use **Settings › Library › Add** and choose that folder, or enable **Auto-find games** for the usual ROM folders.
4. Return to Foldcade after changing the exports. Look in **All games** or the **GameNative** folder.

Keep GameNative exports in a different folder from DroidDeck exports so Foldcade can open the Steam files in the intended app.

## If a game is missing

- **Shortcut missing.** Make Foldcade Home first, then add the shortcut again from GameNative.
- **Only the app tile appears.** Add shortcuts or exports for the games you want. The app tile in **Emulators** opens GameNative itself.
- **Game won't launch.** Open GameNative and check the game’s installation and account there.

[All game guides](README.md)
