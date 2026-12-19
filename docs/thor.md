# Foldcade Thor

**Foldcade Thor** is an optional add-on for a Thor that already has root access. Root is permission to change protected device settings. You can use Foldcade as a launcher on a stock Thor; the add-on takes the setup chores off your hands.

## What it does for you

Turn on one switch and Foldcade handles these for you:

- **Saves sync with RomM.** Foldcade links your emulators' save folders itself, with no folder picker, and follows the folder each emulator is set to use. That includes emulators whose saves are private to the app: Hokkaido, [Swap2-Native](integrations/emulators.md#swap2-native-nintendo-switch-2) (default save folder, from 0.17.0), Eden, aPS3e, Xendroid+, Fractal, Dolphin, ARMSX2, DuckStation memory cards, Flycast (Dreamcast) and Mupen64Plus (N64). [Set up saves on RomM](integrations/emulators.md#set-up-saves-on-romm)
- **Emulators are set up for RomM saves.** Before the first game that needs it, Foldcade changes the emulator option that save sync depends on, such as EX launch mode, melonDS saving beside the ROM, DuckStation and Flycast memory cards, Dolphin's Slot A, RetroArch save sorting and Fractal's GamePad screen. If a change would hide progress already on this Thor, Foldcade asks first. **Restore original** in **Settings › Emulators** puts any change back.
- **Fewer prompts at launch.** From 0.12.0, Foldcade Thor answers No to Dolphin's usage statistics question if you haven't answered it. It also turns off Hokkaido's and PPSSPP's own update checks while **Update automatically** is on for them. Open the emulator's page under **Settings › Emulators** to undo either change.
- **Hokkaido can use your keys and firmware from RomM.** From 0.15.0, if Foldcade installed Hokkaido, Foldcade can add a missing `prod.keys` and fill an empty or missing firmware folder from RomM before a game starts. This begins after Hokkaido’s first start. Existing files stay in place. [Set up Switch keys and firmware](integrations/romm.md#switch-keys-and-firmware)
- **Hokkaido gets a graphics driver that works on the Thor.** From 0.13.0, if Hokkaido came from Foldcade and you haven't picked or added a graphics driver in it, Foldcade gives Hokkaido Turnip, a driver Switch 2 games need on the Thor, before your first game. A driver you choose in Hokkaido always wins. **Restore original** on Hokkaido's page under **Settings › Emulators** puts the system driver back. [Hokkaido](integrations/emulators.md#hokkaido-nintendo-switch-2)
- **Switch 2 scenes stop going black.** From 0.23.0, after you play a Switch 2 game that Banana Native still builds shaders for as you play, Foldcade offers to build them all, once, and keeps a **Shaders** row in the game's **Y** menu until it's done. [Build Banana Native's shaders](integrations/emulators.md#build-banana-natives-shaders)
- **Installs and updates need no confirmation.** Verified emulators install and update without Android's prompt. [Install and update emulators](integrations/emulators.md#install-and-update-emulators)
- **No permission pages.** Foldcade gives itself and your emulators the access they need, such as usage access, brightness and All files access.
- **Close and Restart give saves time to finish.** Save in the game first. **Y › Close** and **Restart** can take a few seconds while the emulator finishes writing. See [Flycast](integrations/emulators.md#flycast-dreamcast) for Dreamcast. Quit RetroArch, and N64 games on external storage, from the emulator’s own menu.
- **One RetroAchievements sign-in.** From 0.16.0, sign in once in Foldcade and RetroArch, PPSSPP, Dolphin, Flycast and ARMSX2 are signed in too. [RetroAchievements](#retroachievements)
- **GameNative games appear on Home.** Return to the **GameNative** folder after installing a Steam, GOG or Epic game. [Add games from GameNative](integrations/gamenative.md)
- **Fan, lights and screens.** See [Use the controls](#use-the-controls).

Keep Foldcade Thor up to date from **Settings › Plugins › Thor**. Older versions do less, and Foldcade only uses what the installed version offers.

## Set up the plugin

1. Check that your rooted Thor has the device modules for the controls you want. The Foldcade Thor project lists which modules you need. [Foldcade Thor setup](https://github.com/predmore/foldcade-thor#requirements-and-setup)
2. In Foldcade, open **Settings › Plugins › Thor** and choose **Install**. The installed add-on is called **Foldcade Thor**.
3. In the plugin’s settings page, turn on **Control this device**. If it says **Needs root**, follow the **Root access** instructions. On Magisk 31, open **Superuser**, tap **+**, and add **Foldcade Thor**. Return to Foldcade and check again.

Foldcade shows controls as the plugin makes them available. If one is missing, check the plugin’s setup page for its module and any restart it needs.

## Use the controls

- **Fan.** Choose a mode under **Settings › Thor › Fan** or in **R1**. Choose **Y › Fan** on a game to give it its own fan setting.
- **Stick lights.** Choose a mode under **Settings › Thor › Stick lights**. **Charging** and **Breathe** need a stick color set in **AYN › RGB lighting**.
- **Brightness.** Open **R1**. When the plugin offers linked brightness, use **D-pad Left** or **D-pad Right** to change both screens. Press **A** on **Brightness** to **Split** the sliders. Press **A** on **Top** or **Bottom** to **Link** at that slider’s level.
- **Screens.** Choose **Settings › System › Layout**. With screen power controls available, **Top only** can turn off the bottom panel, and **Bottom only** can turn off the top panel.

## RetroAchievements

1. Open **Settings › Library › RetroAchievements**.
2. Type your username and password on the Thor. If RomM knows your RetroAchievements username, it's already filled in. There's no phone page: your password goes only to RetroAchievements, over HTTPS.
3. Foldcade signs in each closed emulator now, and the rest before you next play them.

Each emulator's page under **Settings › Emulators** shows its sign-in. Foldcade never replaces another account: an emulator signed in as someone else shows **Signed in as …, not …** and stays that way. If you sign in again inside an emulator, even with the same username, that sign-in is yours, and Foldcade leaves it alone. Foldcade keeps a sign-in token from RetroAchievements, never your password. PPSSPP and ARMSX2 (when its data folder is in shared storage) keep their token in shared storage, as they do when you sign in there yourself.

Hardcore mode, on by default in RetroArch, PPSSPP and Dolphin, turns off save states. Foldcade leaves it as each emulator has it, so it's off in Flycast and ARMSX2 unless you turn it on.

To sign out, press **A** on **RetroAchievements** again, then choose **Sign out**. Foldcade forgets your sign-in, but your emulators stay signed in. Each emulator's page still shows **Signed in as …**. To sign one out too, sign out inside that emulator.

DuckStation encrypts its sign-in, so sign in there yourself.

[All Foldcade guides](README.md)
