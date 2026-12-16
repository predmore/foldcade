# Recommended setup

This is the setup Foldcade is built and tested on. It gets you everything Foldcade can do:

- Save sync that links emulator save folders for you, including Switch 2
- Emulators that install, update and set themselves up for save sync, with no prompts
- Fan, stick light and per-screen brightness controls
- PC streaming across both screens

It's an advanced install. You'll unlock the bootloader, install LineageOS and root the Thor with Magisk. Plan for an afternoon. If you'd rather not, Foldcade works on a stock Thor: [install it](../README.md#install-foldcade) and skip this guide.

| Step | What you install | What it does |
| --- | --- | --- |
| [1](#1-back-up) | Nothing yet | Keeps your saves and setup safe before the Thor is erased |
| [2](#2-install-lineageos) | LineageOS 24 | Android 17 on the Thor |
| [3](#3-root-with-magisk) | Magisk | Root access |
| [4](#4-add-thor-features) | thor-features modules | Fan, stick lights and per-screen brightness on LineageOS |
| [5](#5-install-foldcade-and-foldcade-thor) | Foldcade and Foldcade Thor | Your library, and the setup it does for you |
| [6](#6-connect-romm) | A RomM server | Your games and saves on your own server |
| [7](#7-install-your-emulators) | Emulators | From **Settings › Emulators**, set up for you |
| [8](#8-sign-in-to-retroachievements) | Nothing new | One RetroAchievements sign-in for your emulators |
| [9](#9-stream-from-your-pc) | Foldcade Moonlight, plus Sunshine or Apollo on your PC | PC games on the top screen with controls on the bottom one |

**What you need:** your Thor, a USB-C cable, and a computer with [Android platform tools](https://developer.android.com/tools/releases/platform-tools) (`adb` and `fastboot`). For RomM, you also need a computer or NAS that stays on and can run Docker. For streaming, you need a gaming PC.

Turn on USB debugging first, so `adb` can reach the Thor: in Android's **Settings › About**, tap **Build number** seven times, then turn on **USB debugging** in **Settings › System › Developer options**.

> [!WARNING]
> Unlocking the bootloader erases everything on the Thor's internal storage, including emulator saves that aren't synced anywhere. Flashing the wrong file can leave the Thor unable to start until you restore it. Read each guide in full before you run its commands. These guides come from LineageOS, Magisk and the thor-features project. If something goes wrong in those steps, ask those projects. Foldcade can't help with them.

## 1. Back up

1. **Sync your saves.** If you already use Foldcade with RomM, save in each game you care about, quit through the emulator's own menu, and return to Foldcade while online. Check **Y › Saves** for a finished upload.
2. **Copy everything else to a computer.** That includes your ROM folders, BIOS files, and each emulator's data or save folder. Some emulators keep saves in `Android/data/<app>`, which most file managers can't open. Copy those from your computer with `adb pull /sdcard/Android/data/<app>`, then open the copy and check that your save files are there and not empty. An empty folder isn't a backup: if the pull fails or comes back empty, use the emulator's own export or backup option instead, and don't continue until you have the files. Some keep saves private to the app where no file manager can reach them. For those, use the emulator's own export or backup option and copy the export off the Thor.
3. **Back up Foldcade.** Open **Settings › System › Backup** and choose **Back up**. This saves your Home, collections, hidden games, settings, themes and play time to one file. It doesn't include saves or sign-ins. Copy the file off the Thor.
4. **Take out the SD card** until the install is done.

## 2. Install LineageOS

Download the files for the current build from the [LineageOS downloads page](https://download.lineageos.org/devices/odin2thor/builds). Keep that build's `init_boot.img`, because you'll need it in the next step.

Then follow the official [LineageOS install guide for the Thor](https://wiki.lineageos.org/devices/odin2thor/install/), codename `odin2thor`. In short:

- Check your firmware first. The guide asks for the stock Android 13 firmware, and its firmware check tells you how to confirm it.
- Unlock the bootloader, which erases the Thor. To get into fastboot mode, power the Thor off, then hold **Volume Down** + **Power**.
- Flash the boot images and Lineage Recovery. In recovery, choose **Factory Reset › Format data / factory reset**, then sideload the LineageOS zip.
- If you want the Play Store, install a [Google Apps package](https://wiki.lineageos.org/gapps/) before the first boot. Some emulators, such as My Boy! and Pizza Boy, are sold on Google Play. Most of the others come from their publishers' own downloads, so Play is optional.

## 3. Root with Magisk

[Magisk](https://topjohnwu.github.io/Magisk/install.html) gives root access to the apps you choose. Foldcade itself never runs as root. Only the Foldcade Thor add-on asks for it.

1. Install the latest [Magisk APK](https://github.com/topjohnwu/Magisk/releases/latest) on the Thor.
2. Turn on USB debugging again on LineageOS, then copy `init_boot.img` to the Thor: `adb push init_boot.img /sdcard/Download/`
3. In Magisk, choose **Install › Patch firmware / image › Select from storage**, pick `init_boot.img`, and start the install. Magisk saves a `magisk_patched-….img` file in **Download**.
4. Find the patched file's name with `adb shell 'ls /sdcard/Download/magisk_patched*'`, then copy it back with `adb pull /sdcard/Download/<that name>`. Run `adb reboot bootloader` to enter fastboot mode, then `fastboot flash init_boot <that name>` and `fastboot reboot`.
5. Open Magisk. If it asks to fix its environment, accept and let it restart the Thor. When the install worked, Magisk shows a version number next to **Installed**.

If the Thor doesn't start after this, flash the unpatched `init_boot.img` the same way and try again.

**Grant root by hand.** Magisk 31 doesn't show a prompt when an app asks for root. To give an app root access, open **Magisk › Superuser**, tap **+**, and choose the app. You'll do this for Foldcade Thor, and for any thor-features apps you install.

## 4. Add thor-features

LineageOS doesn't include the Thor's stock fan, stick light and screen controls. [thor-features](https://github.com/Wingdom/thor-features) brings them back as Magisk modules, and Foldcade Thor drives those modules from Foldcade's menus.

1. Download the modules you want from the [thor-features releases](https://github.com/Wingdom/thor-features/releases). Each release lists `SHA256SUMS` to check your downloads against.
2. In Magisk, open **Modules › Install from storage** and install each zip.
3. Restart the Thor.

| Module | What Foldcade gets |
| --- | --- |
| `thor-fanctl` | Fan modes in **R1** and **Settings › Thor**, and a fan setting per game |
| `thor-stickfx` | Stick light modes |
| `thor-screenbright` | Separate brightness for each screen, linked or split in **R1** |
| `thor-screenblank` | **Top only** and **Bottom only** layouts that turn the other screen off |
| `thor-screenmove` | Optional. Helps Foldcade tell the screens apart |
| `thor-appwatch` | Optional. Per-app fan profiles, which Foldcade pauses during a game with its own fan setting |

The fixes `thor-wifi-kiwi-fw` (6 GHz Wi-Fi) and `thor-sdcard-fsck` (large exFAT SD cards) are worth installing too. For a short noise wash that helps the OLED screens when the Thor sits idle, install the `thor-oledwatch` module and the **Thor OLED Wash** app together, then set the app to run by itself. It doesn't disturb a game. The other thor-features apps are optional with Foldcade, because Foldcade has its own controls for these modules.

## 5. Install Foldcade and Foldcade Thor

1. [Install Foldcade](../README.md#install-foldcade), then choose **Settings › System › Set as Home**. If you made a backup in step 1, put the file back on the Thor and choose **Restore** under **Settings › System › Backup**.
2. Put your SD card back in. To play games from it or from internal storage, add their folders with **Settings › Library › Add**. [Local game folders](integrations/local-games.md)
3. Let Foldcade update itself. In Android's **Settings › Apps › Special app access › Install unknown apps**, turn on **Foldcade**. With this on, Foldcade and its add-ons update at quiet moments. In Foldcade, make sure **Settings › About › Update automatically** is on.
4. Foldcade lists its add-ons under **Settings › Plugins**. Open **Settings › Plugins › Thor** and choose **Install**. The add-on is called **Foldcade Thor**.
5. In Magisk, open **Superuser**, tap **+**, and add **Foldcade Thor**.
6. Back in Foldcade, open the add-on's page and turn on **Control this device**. If it still says **Needs root**, check the previous step and try again.

**Settings › Thor** now shows the controls your modules support. From now on, Foldcade installs emulators without Android's prompts and gives them the access they need. [What Foldcade Thor does](thor.md)

## 6. Connect RomM

[RomM](https://romm.app) runs on your own computer or NAS and keeps your game library, artwork and saves. Foldcade needs RomM 5.x, and save sync needs 5.4 or later.

1. Install RomM with Docker by following the [RomM quick start](https://docs.romm.app/latest/getting-started/quick-start/).
2. Arrange your games by system, using the [RomM folder structure](https://docs.romm.app/latest/getting-started/folder-structure/). With the default layout, games go in `roms/<system>/` and BIOS and firmware in `bios/<system>/`. Then scan your library in RomM.
3. For Switch and Switch 2, add your own `prod.keys` and a firmware zip with its version in the name, such as `Firmware 23.0.1.zip`, holding only `.nca` files. Foldcade fills in what's missing for Hokkaido, and hands the files to Eden and Peanuts Native when you set them up. [Switch keys and firmware](integrations/romm.md#switch-keys-and-firmware)
4. Connect your phone to the same Wi-Fi as the Thor. In Foldcade, open **Settings › Library › Add › RomM server**. Scan the QR code with your phone, enter your server's address, and approve Foldcade on RomM.

Wait for the library to load, and your RomM games appear in Foldcade. Once you've installed emulators in the next step, press **A** on a game to download and play it. [RomM guide](integrations/romm.md)

## 7. Install your emulators

1. Open **Settings › Emulators** and choose an emulator for each system you play. Choose **Install** where Foldcade offers it, and turn on **Update automatically** to keep it current. For the rest, **Get it** opens the publisher's download page or Google Play.
2. Open each emulator once so it can finish its first-run setup.
3. Open **Settings › Emulators › Set up saves**. Foldcade Thor links most save folders for you. Finish any steps left there for the emulators you use, such as a memory card setting or a folder to choose inside the emulator.

Before the first game that needs it, Foldcade changes the emulator settings save sync depends on, like separate memory cards per game. If a change could hide progress already on the Thor, it asks first. **Restore original** on an emulator's page undoes it. Hokkaido, for Switch 2, also gets the Turnip graphics driver it needs on the Thor. [Emulators and formats](integrations/emulators.md)

For more systems, set up [RetroArch](integrations/retroarch.md). For recomps, open **Settings › Recomps**. [Recomp guide](integrations/recomps.md)

## 8. Sign in to RetroAchievements

Open **Settings › Library › RetroAchievements** and sign in. If RomM knows your RetroAchievements username, it's already filled in. Foldcade signs in RetroArch, PPSSPP, Dolphin, Flycast and ARMSX2 for you, and it never replaces an account you signed in to yourself. DuckStation needs its own sign-in. [RetroAchievements](thor.md#retroachievements)

## 9. Stream from your PC

1. Install [Sunshine](https://github.com/LizardByte/Sunshine) or [Apollo](https://github.com/ClassicOldSong/Apollo) on your gaming PC. Put the PC and the Thor on the same network.
2. In Foldcade, open **Settings › Library**, select your PC, and choose **Pair**. On the PC, open Sunshine's or Apollo's web page (`https://localhost:47990` by default) and enter Foldcade's code on its **PIN** tab.
3. Open **Settings › Plugins › Moonlight** and choose **Install**. On the plugin's page, turn on **Share paired computers** and **Use for Moonlight games**.

Your PC's games appear in the **Moonlight** folder. When you start one, the game streams to the top screen, and the bottom screen shows a trackpad, PC keys, typing and stream stats. [Moonlight guide](integrations/moonlight.md)

## Check that it all works

- **R1** shows the fan and linked brightness.
- **Settings › Emulators › Set up saves** shows the emulators you use as ready.
- Play a RomM game, save in the game, and return to Foldcade. **Y › Saves** shows your save marked **Playing**.
- **Settings › Plugins › Thor** shows **Control this device** turned on.

## Keep it up to date

> [!IMPORTANT]
> A LineageOS update removes root. Until you restore it, Foldcade Thor stops working, and Hokkaido and Swap2-Native saves stay on the Thor instead of syncing. After the update installs and before you restart, open Magisk and choose **Install › Install to Inactive Slot (After OTA)**.

| What | How |
| --- | --- |
| Foldcade, Foldcade Thor, Foldcade Moonlight | Automatic. Change it under **Settings › About**. |
| Emulators and recomps | Automatic when **Update automatically** is on for them. |
| LineageOS | **Settings › System › Updater**, then restore root as above. If you restarted first, patch and flash the new build's `init_boot.img`, as in [step 3](#3-root-with-magisk). |
| thor-features modules | By hand. Install the new zip in Magisk and restart. |
| RomM | Pull the new Docker image, following [RomM's docs](https://docs.romm.app/latest/). |

## Undo it

- **Remove root:** flash the unpatched `init_boot.img` from your LineageOS build with `fastboot flash init_boot init_boot.img`. Foldcade keeps working without Foldcade Thor. Many emulators still sync once you pick their save folder by hand, but some, including Hokkaido and Swap2-Native, then keep their saves on the device only. Android also asks before each install.
- **Go back to stock:** restore AYN's firmware, following the instructions for your Thor. Back up first, as in [step 1](#1-back-up).

[All Foldcade guides](README.md)
