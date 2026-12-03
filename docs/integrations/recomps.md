# Play a Nintendo 64 recomp

A recomp is an Android version of a game that runs using your own compatible ROM. The ROM is the original game file. The Android installer, called an APK, installs the port.

## Install the port

1. Open **Settings › Recomps** and choose the port.
2. Choose **Install** or **Update** when available. Follow any Android prompts.
3. If Android shows its confirmation on one screen, follow Foldcade’s instructions on the other. Press **D-pad Down**, then **D-pad Right**, then **A** to confirm, or **B** to cancel.

Foldcade downloads APKs only from each port’s own GitHub releases. It checks that the APK carries the project’s expected signing certificate before installing. New releases wait two days after publication or changes to the download files. Turn on **Update automatically** on a port’s page to get its updates when ready. Android still asks before installing them.

## Open your game with the port

1. Add your own compatible Nintendo 64 ROM from a [local folder](local-games.md) or from [your RomM server](romm.md).
2. Highlight the game and press **Y**. On **Open with**, press **D-pad Left** or **D-pad Right** to choose the installed port.
3. Go back with **B**, then press **A** on the game. Follow Foldcade’s setup instructions. Most ports ask you to pick your ROM inside the app once.

**Open with** lists ports that recognize that exact copy of the game. If you only see the port in **Android Games**, you can open it there and follow its setup. **Default** uses the system’s installed player when there is one. If no system player is installed, it can use a matching port.

## Which file should I pick?

| Port | First setup |
| --- | --- |
| Zelda64 Recompiled | Pick your US Majora’s Mask 1.0 ROM. |
| Ship of Harkinian | Use a supported Ocarina of Time ROM. Choose the port’s `SOH` folder when Foldcade offers to copy the file, or pick it inside the app. |
| 2 Ship 2 Harkinian | Use a supported Majora’s Mask ROM. Choose the port’s `2S2H` folder when offered, or pick it inside the app. |
| Starship | Pick your US Star Fox 64 ROM. |
| Goemon 64 Recompiled | Pick your US Goemon ROM. |
| Banjo: Recompiled | Pick your US Banjo-Kazooie 1.0 ROM. Foldcade shows the steps before opening this port so it can use the bottom screen. |
| sm64coopdx | Use your US `.z64` ROM. If using the `com.maniscat2.sm64coopdx/user` folder, allow sm64coopdx to manage all files in Android. You can also use its file picker. |
| Perfect Dark | Pick your US Perfect Dark ROM in the port, then tap **Play**. |

If Foldcade offers to copy your ROM, you can choose **Set up in app** to pick it inside the port instead. If a port is missing from **Open with**, check for the right region and revision and try an unzipped ROM. Foldcade checks the contents of the ROM, so renaming it won’t make it compatible.

## Keep your saves

**Not synced** means the port keeps its own saves. Foldcade cannot send them to RomM, restore them on another Thor, or move your emulator’s progress into the port. When you switch players, return to the one you originally played in to find its save.

Open **Settings › Recomps**, choose the port, then open **Saves** for backup instructions. For example, Starship has an export in its saves manager. Some ports keep saves in private Android folders. Clearing app data or uninstalling can erase those saves.

**Different key** means the installed app uses a different signing key, so Android won’t update it in place. Perfect Dark 1.0 and 2.0.0 use different keys. **Replace** means uninstalling your current copy first, which can erase its saves. Foldcade has no backup of them. Check the port’s recovery instructions and make sure you can restore your progress before replacing it. Keep the installed version if you can’t recover that save.

[All game guides](README.md)
