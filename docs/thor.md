# Fan, lights, and screens on the Thor

**Foldcade Thor** is an optional add-on for a Thor that already has root access. Root is permission to change protected device settings. You can use Foldcade as a launcher on a stock Thor.

## Set up the plugin

1. Check that your rooted Thor has the device modules for the controls you want. The Foldcade Thor project lists which modules you need. [Foldcade Thor setup](https://github.com/predmore/foldcade-thor#requirements-and-setup)
2. In Foldcade, open **Settings › Plugins › Thor** and choose **Install**. The installed add-on is called **Foldcade Thor**.
3. In the plugin’s settings page, turn on **Control this device**. If it says **Needs root**, follow the **Root access** instructions. On Magisk 31, open **Superuser**, tap **+**, and add **Foldcade Thor**. Return to Foldcade and check again.

Foldcade shows controls as the plugin makes them available. If one is missing, check the plugin’s setup page for its module and any restart it needs.

With Foldcade Thor 0.2.0 or later, the same permission lets Foldcade [sync Hokkaido account saves with RomM](integrations/emulators.md#sync-hokkaido-saves-with-romm). Version 0.4.0 also links the default save folders for aPS3e, Xendroid+, Fractal, Dolphin, Eden and ARMSX2 without a picker. It can also link DuckStation’s data folder for BIOS files. To sync [DuckStation memory cards](integrations/emulators.md#duckstation-playstation), set up the Foldcade folder in DuckStation.

With **0.3.0** or later, Foldcade handles usage and brightness access, grants file access when needed, and checks which emulators are still running when you return Home. Save in the game before choosing **Y › Close** or **Restart**.

With **0.6.0** or later, Foldcade can [install and update verified emulators](integrations/emulators.md#install-and-update-emulators) without asking for confirmation.

## Use the controls

- **Fan.** Choose a mode under **Settings › Thor › Fan** or in **R1**. Choose **Y › Fan** on a game to give it its own fan setting.
- **Stick lights.** Choose a mode under **Settings › Thor › Stick lights**. **Charging** and **Breathe** need a stick color set in **AYN › RGB lighting**.
- **Brightness.** Open **R1**. When the plugin offers linked brightness, use **D-pad Left** or **D-pad Right** to change both screens. Press **A** on **Brightness** to **Split** the sliders. Press **A** on **Top** or **Bottom** to **Link** at that slider’s level. Allow the Android brightness permission if asked.
- **Screens.** Choose **Settings › System › Layout**. With screen power controls available, **Top only** can turn off the bottom panel, and **Bottom only** can turn off the top panel.

[All Foldcade guides](README.md)
