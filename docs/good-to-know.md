# Good to know

A few things are set by Android or by another app, not by Foldcade. Here is what to expect and what to do.

## Save folders under Android/data

On Android 17, the folder picker blocks folders under `Android/data`. If an emulator keeps its data or saves there, Foldcade can’t be given access to them.

**What to do:** in the emulator, move its data or save folder to shared storage, such as a folder in `Internal storage`. Then choose that same folder in Foldcade. Some emulators offer their own entry in the picker instead. [Steps for each emulator](integrations/emulators.md#set-up-saves-on-romm)

## Resume after Android closes Azahar

Android can close Azahar in the background to free memory, and it doesn’t tell Foldcade. Foldcade may still show **Resume** on the game. With [Foldcade Thor](thor.md) 0.3.0 or later, Foldcade checks when you return Home and clears **Resume** if Azahar has closed.

**What to do:** press **A** as usual. Foldcade starts the game again and checks your save first, so your progress is safe. Anything not saved in the game before Android closed it is lost. [Resume and Move](integrations/emulators.md#resume-and-move-on-the-thor)

## PPSSPP picks its own save folder

PPSSPP decides where its saves go. Foldcade can’t change that.

**What to do:** choose PPSSPP’s **Memory Stick Folder** in Foldcade too. Foldcade checks where saves actually land and offers **Fix it** if they turn up somewhere else. [PPSSPP save setup](integrations/emulators.md#ppsspp-psp)

## GameNative’s library

GameNative keeps its game library private, so Foldcade can’t list your GameNative games on its own.

**What to do:** add a Home shortcut from GameNative, or export launch files (`.steam`, `.epic`, `.gog`, `.amazon`, or `.pcgame`) to a shared folder. [GameNative setup](integrations/gamenative.md)

## More

- **ARMSX2 per-game memory cards.** [Memory cards](integrations/emulators.md#memory-cards)
- **Recomps and your ROM.** Some ports take your game from Foldcade; others ask you to pick it once. [How the game reaches the port](integrations/recomps.md#how-the-game-reaches-the-port)

[All guides](README.md)
