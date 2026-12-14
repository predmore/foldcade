package app.foldcade.language

fun PickerModel.hokkaidoSetupMessage(): String {
    val plugins = apkPlugins.filter { it.device == DEVICE_THOR }
    return HokkaidoCopy.setup(device, plugins.any { DEVICE_SCOPE in it.granted }, plugins.isNotEmpty())
}

object HokkaidoCopy {
    const val link = "On a rooted Thor, allow Foldcade Thor to control this device to sync Hokkaido saves."
    const val local = "Hokkaido saves stay on this device. Sync needs Foldcade Thor on a rooted Thor."
    const val update = "Update Foldcade Thor to sync Hokkaido saves."
    const val root = "Give Foldcade Thor root access to sync Hokkaido saves."
    const val unavailable = "Couldn’t reach Foldcade Thor. Try again."
    const val firstRun = "Start Hokkaido once, then try again."
    const val settings = "Foldcade couldn’t read Hokkaido’s settings. Keep its default save location, then try again."
    const val location = "Set Hokkaido’s save location back to the default in its settings to sync."
    const val check = "Check your user and save location in Hokkaido."

    fun setup(device: DeviceState?, authorized: Boolean, installed: Boolean = true): String = when {
        !installed -> local
        !authorized -> link
        device == null || device.device != DEVICE_THOR -> unavailable
        device.root != DeviceRoot.Granted -> root
        !device.has(DeviceCapability.Saves) -> update
        else -> unavailable
    }

    const val profile = "Open Hokkaido and check your user, then try again."
    const val title = "Foldcade couldn’t read this Switch 2 game’s title ID. Its save won’t sync."
    const val unreadable = "Foldcade couldn’t read this save. Close the game in Hokkaido and try again."
    const val busy = "Close the game in Hokkaido, then try again."
    const val journal = "Open the game in Hokkaido and close it so Hokkaido can finish saving. Then try again."
    const val verified = "Hokkaido’s settings and user match the linked folder."
}
