package app.foldcade.language

/** Only known fixes on their exact emulator packages can be requested. */
enum class SettingFix(val id: String, val packages: Set<String>, val option: String, val automatic: Boolean = false) {
    ExLaunch("ex.launchNoState", setOf("GbaEmu", "GbcEmu", "NesEmu", "Snes9xPlus", "MdEmu")
        .mapTo(mutableSetOf()) { "com.explusalpha.$it" }, "Launch Mode · Main Slot (No State)", automatic = true),
}

fun DeviceState?.settingFix(pkg: String?): SettingFix? {
    if (this == null || !has(DeviceCapability.Settings)) return null
    return SettingFix.entries.firstOrNull { it.id in settingFixes && pkg in it.packages }
}

fun PickerModel.automaticLaunchMode(pkg: String?): Boolean =
    device.settingFix(pkg) == SettingFix.ExLaunch &&
        (fixStatuses[pkg]?.let { it.right || it.phase == FixPhase.None && it.state == FixState.Wrong } ?: true)

fun PickerModel.needsLaunchSettingCheck(pkg: String) = fixStatuses[pkg]?.first != false

enum class FixPhase { None, Kept, Applied, Restored, Failed }
enum class FixState { Right, Wrong, Missing, Unknown }

data class FixStatus(val state: FixState, val phase: FixPhase, val canRestore: Boolean, val busy: Boolean = false) {
    val first get() = phase == FixPhase.None || phase == FixPhase.Failed
    val right get() = state == FixState.Right
    val restore get() = right && phase == FixPhase.Applied && canRestore
    fun label(name: String) = when {
        busy || phase == FixPhase.Failed || state == FixState.Unknown || state == FixState.Missing -> "Check in $name"
        right -> if (phase == FixPhase.Applied) "Done" else "Already right"
        phase == FixPhase.Restored -> "Restored"
        else -> Copy.setUp
    }
}

object SettingFixCopy {
    const val title = "RomM saves setup"
    const val prefix = "foldcade:setting-fix:"
    const val automatic = "Foldcade Thor sets Launch Mode for you."
    fun notice(pkg: String, name: String, now: Long) = FoldNotice(
        prefix + pkg, "$name set up for RomM saves",
        "Changed Launch Mode · Open to undo", postedMillis = now,
    )

    fun stale(notice: FoldNotice, previous: DeviceState?, current: DeviceState?): Boolean =
        notice.id.startsWith(prefix) && (previous?.packageName != current?.packageName ||
            current.settingFix(notice.id.removePrefix(prefix)) == null)

    fun dialog(pkg: String, name: String, fix: SettingFix, status: FixStatus?, screen: HostScreen): DialogState {
        val option = fix.option
        val body = when {
            status == null -> "Couldn’t check $name. Try again or check this in $name.\n\n$option"
            status.restore -> "Foldcade set this once for RomM saves. Change it in $name any time. Foldcade won’t change it back.\n\n$option"
            status.right -> "$name already uses this setting for RomM saves.\n\n$option"
            status.state != FixState.Wrong -> "Check this in $name.\n\n$option"
            status.first -> "Set up $name for RomM saves?\n\n$option"
            else -> "Foldcade left your setting alone. Set up $name again for RomM saves?\n\n$option"
        }
        val action = when {
            status?.restore == true -> DialogButton.AskRestoreFix
            status?.state != FixState.Wrong -> return playerNotice(title, body, screen)
            status.first -> DialogButton.ApplyFix
            else -> DialogButton.ReapplyFix
        }
        return DialogState(DialogKind.SettingFix, title, body,
            listOf(action, if (status.restore) DialogButton.Ok else DialogButton.NotNow),
            if (status.first) 0 else 1, 1, screen, subject = pkg)
    }

    fun confirmRestore(pkg: String, name: String, screen: HostScreen) = DialogState(
        DialogKind.SettingFix, ThorSetupCopy.restore, "Put back $name’s original Launch Mode? It may load a save state instead of your RomM save. Foldcade won’t set it again.",
        listOf(DialogButton.RestoreFix, DialogButton.NotNow), 1, 1, screen, subject = pkg)

    fun busy(pkg: String, name: String, restore: Boolean, screen: HostScreen, again: Boolean = false) = DialogState(
        DialogKind.SettingFix, "$name is open", "Save your game before closing $name.",
        listOf(when {
            restore -> DialogButton.CloseRestoreFix
            again -> DialogButton.CloseReapplyFix
            else -> DialogButton.CloseApplyFix
        }, DialogButton.NotNow),
        1, 1, screen, subject = pkg)

    fun failed(name: String, screen: HostScreen) = playerNotice(title, "Couldn’t change the setting. Close $name and try again.", screen)
}
