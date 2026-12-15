package app.foldcade.language

/** Only known fixes on their exact emulator packages can be requested. */
enum class SettingFix(val id: String, val packages: Set<String>, val option: String, val oldSlot: String? = null, val hostProbe: Boolean = false, val launch: Boolean = false) {
    ExLaunch("ex.launchNoState", setOf("GbaEmu", "GbcEmu", "NesEmu", "Snes9xPlus", "MdEmu")
        .mapTo(mutableSetOf()) { "com.explusalpha.$it" }, "Launch Mode · Main Slot (No State)"),
    Fractal("fractal.gamepadScreen", setOf("dev.dfd.fractal"),
        "Show GamePad screen · On\nGamePad on the second screen · On"),
    Flycast("flycast.vmuPerGame", setOf("com.flycast.emulator"),
        "Per Game VMU A1 · On\nUse Physical VMU Storage · Off\nAuto Load State · Off", "on your shared A1 VMU"),
    Melon("melonds.saveNotBesideRom", setOf("me.magnum.melonds", "me.magnum.melonds.nightly"),
        "Save next to ROM file · Off", "beside your game files", true),
    Duck("duckstation.cardPerGame", setOf("com.github.stenzek.duckstation"),
        "Memory Card 1 · Separate card per game", "on your old memory card", true),
    Dolphin("dolphin.slotAFolder", setOf("org.dolphinemu.dolphinemu"),
        "GameCube Slot A Device · GCI Folder", "on your old memory card"),
    Retro("retroarch.saveSorting", setOf("com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32"),
        "Save files · Sort by core only, outside the game folder", "in the old save folders", true),
    Arms("armsx2.perGameCardOff", setOf("com.armsx2", "com.armsx2.nightly"),
        "Per-Game Memory Cards · Off", "on each game’s own card", true),
    Analytics("dolphin.analyticsAsked", setOf("org.dolphinemu.dolphinemu"), "Usage statistics", launch = true),
    EdenUpdates("eden.updateChecksOff", setOf("dev.eden.eden_emulator"), "Update checks", launch = true),
    HokkaidoUpdates("hokkaido.updateChecksOff", setOf("dev.lichii.android"), "Update checks", launch = true),
    PspUpdates("ppsspp.updateCheckOff", setOf("org.ppsspp.ppsspp"), "Update checks", launch = true);

    val container get() = oldSlot != null
    fun declinedFor(install: Long, declined: Long) = container && install == declined
    fun warning(name: String) = "Games in $name will stop seeing any progress $oldSlot. It stays there, and Restore original in Settings brings it back. Set up for RomM saves?"
}

fun DeviceState?.settingFix(pkg: String?, launch: Boolean = false): SettingFix? {
    if (this == null || !has(DeviceCapability.Settings)) return null
    return SettingFix.entries.firstOrNull { it.launch == launch && it.id in settingFixes && pkg in it.packages }
}

fun PickerModel.automaticLaunchMode(pkg: String?): Boolean =
    device.settingFix(pkg) == SettingFix.ExLaunch &&
        (fixStatuses[pkg]?.let { it.right || it.phase == FixPhase.None && it.state == FixState.Wrong } ?: true)

fun PickerModel.needsLaunchSettingCheck(pkg: String) = fixStatuses[pkg]?.first != false

fun PickerModel.openSettingPlayer(pkg: String, rowId: (String) -> String = { it }): PlayerSaveSetting? {
    val id = when {
        saveFix != null -> saveFix.playerId
        saveSetup != null -> saveSetup.focus
        savePicker != null -> savePicker.target.playerId
        else -> (settings?.inner as? SettingsInner.Emulator)?.key
    } ?: return null
    val row = rowId(id)
    return playerSaves.firstOrNull { it.playerId == row && pkg in it.packages }
}

enum class FixPhase { None, Kept, Applied, Restored, Failed }
enum class FixState { Right, Wrong, Missing, Shadowed, Unknown }

data class FixStatus(val state: FixState, val phase: FixPhase, val canRestore: Boolean, val busy: Boolean = false,
    val stranded: Boolean = false, val detail: String? = null,
) {
    val first get() = phase == FixPhase.None || phase == FixPhase.Failed
    val right get() = state == FixState.Right
    val restore get() = right && phase == FixPhase.Applied && canRestore
    fun label(name: String) = when {
        state == FixState.Shadowed -> "A game has its own setting"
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
    private fun forPackage(pkg: String) = SettingFix.entries.first { pkg in it.packages }
    fun title(pkg: String) = if (pkg in SettingFix.Fractal.packages) "GamePad screen" else title
    fun notice(pkg: String, name: String, now: Long) = FoldNotice(
        prefix + pkg, if (pkg in SettingFix.Fractal.packages) "$name set up for the bottom screen" else "$name set up for RomM saves",
        "Changed ${forPackage(pkg).option.substringBefore(" ·")} · Open to undo", postedMillis = now,
    )

    fun stale(notice: FoldNotice, previous: DeviceState?, current: DeviceState?): Boolean =
        notice.id.startsWith(prefix) && (previous?.packageName != current?.packageName ||
            current.settingFix(notice.id.removePrefix(prefix)) == null)

    fun dialog(pkg: String, name: String, fix: SettingFix, status: FixStatus?, screen: HostScreen): DialogState {
        val title = title(pkg)
        val purpose = if (fix == SettingFix.Fractal) "the bottom screen" else "RomM saves"
        val option = fix.option
        val body = when {
            status == null -> "Couldn’t check $name. Try again or check this in $name.\n\n$option"
            status.state == FixState.Shadowed -> "A game has its own setting. Check it in $name.\n\n$option"
            status.restore -> "Foldcade set this once for $purpose. Change it in $name any time. Foldcade won’t change it back.\n\n$option"
            status.right -> "$name already uses this setting for $purpose.\n\n$option"
            status.state != FixState.Wrong -> "Check this in $name.\n\n$option"
            fix.container -> "${fix.warning(name)}\n\n$option"
            status.first -> "Set up $name for $purpose?\n\n$option"
            else -> "Foldcade left your setting alone. Set up $name again for $purpose?\n\n$option"
        }
        val action = when {
            status?.restore == true -> DialogButton.AskRestoreFix
            status?.state != FixState.Wrong -> return playerNotice(title, body, screen)
            status.first -> DialogButton.ApplyFix
            else -> DialogButton.ReapplyFix
        }
        return DialogState(DialogKind.SettingFix, title, body,
            listOf(action, if (status.restore) DialogButton.Ok else DialogButton.NotNow),
            if (status.first && !fix.container) 0 else 1, 1, screen, subject = pkg)
    }

    fun launchWarning(name: String, fix: SettingFix, screen: HostScreen, requestId: String) =
        recompSetupDialog(title, fix.warning(name), listOf(DialogButton.ApplyFix), screen, requestId)
            .let { it.copy(index = it.safeIndex, safeIndex = BACK_CLOSES) }

    fun launchOffer(name: String, fix: SettingFix, screen: HostScreen) =
        saveSyncDialog(name, "${fix.warning(name)}\n\n${fix.option}", screen, beforeLaunch = true)
            .copy(index = 1)

    fun confirmRestore(pkg: String, name: String, screen: HostScreen) = DialogState(
        DialogKind.SettingFix, ThorSetupCopy.restore,
        if (pkg in SettingFix.Fractal.packages) "Put back $name’s original GamePad settings? Foldcade won’t set them again."
        else if (forPackage(pkg).container) "Put back $name’s original setting? Games may use a different save slot. Foldcade won’t set it again."
        else "Put back $name’s original Launch Mode? It may load a save state instead of your RomM save. Foldcade won’t set it again.",
        listOf(DialogButton.RestoreFix, DialogButton.NotNow), 1, 1, screen, subject = pkg)

    fun busy(pkg: String, name: String, restore: Boolean, screen: HostScreen, again: Boolean = false) = DialogState(
        DialogKind.SettingFix, "$name is open", "Save your game before closing $name.",
        listOf(when {
            restore -> DialogButton.CloseRestoreFix
            again -> DialogButton.CloseReapplyFix
            else -> DialogButton.CloseApplyFix
        }, DialogButton.NotNow),
        1, 1, screen, subject = pkg)

    fun failed(name: String, screen: HostScreen, pkg: String? = null) = playerNotice(pkg?.let(::title) ?: title, "Couldn’t change the setting. Close $name and try again.", screen)
}

/** Only replace the step that the advertised setting actually covers. Folder grants are separate. */
object SettingFixes {
    fun forCause(incident: SaveIncident): SettingFix? = when {
        incident.hostedCardMismatch -> SettingFix.Duck
        incident.kind != IncidentKind.WrongFolder -> null
        incident.playerKey == "melonds" && incident.besideGame -> SettingFix.Melon
        incident.playerKey == "retroarch" -> SettingFix.Retro
        incident.playerKey == "dolphin" && !incident.dolphinCustomCard -> SettingFix.Dolphin
        else -> null
    }

    private val flycastSteps = setOf("Turn on Per Game VMU A1", "Turn off Use Physical VMU Storage", "Turn off Auto Load State")

    fun forCause(steps: String?): SettingFix? = when {
        steps?.endsWith(".") == true && steps.dropLast(1).split(". ").all { it in flycastSteps } -> SettingFix.Flycast
        steps == Copy.dolphinFolderCard -> SettingFix.Dolphin
        steps?.startsWith("ARMSX2 may save this game to ") == true -> SettingFix.Arms
        else -> null
    }
}

fun PickerModel.setupPackage(pkg: String?, fix: SettingFix?): String? =
    pkg?.takeIf { fix != null && device.settingFix(it) == fix &&
        fixStatuses[it]?.let { status -> status.state == FixState.Wrong && !status.busy } == true }

fun PickerModel.settingGuidance(status: SaveStatus, pkg: String?, steps: String?): SaveStatus {
    if (status !is SaveStatus.NotSyncing || status.needsRommSaveChoice ||
        status.spot != SpotIssue.CardNotFolder && status.spot != SpotIssue.PlayerSetup && status.issue != SaveIssue.NeedsSetup) return status
    val cause = SettingFixes.forCause(status.detail ?: steps) ?: return status
    if (device.settingFix(pkg) != cause) return status
    if (fixStatuses[pkg]?.state == FixState.Shadowed)
        return status.copy(detail = "A game has its own setting.\n${status.detail ?: steps}")
    val setup = setupPackage(pkg, cause) ?: return status
    return status.copy(detail = cause.option, settingPackage = setup)
}

/** Separate from the save setting, even when the emulator has both. */
object LaunchFixCopy {
    const val prefix = "launch:"
    fun dialog(pkg: String, name: String, fix: SettingFix, status: FixStatus?, screen: HostScreen): DialogState {
        if (status?.restore != true) return playerNotice(fix.option, when {
            status == null || status.state !in setOf(FixState.Right, FixState.Wrong) -> "Check this in $name."
            status.phase == FixPhase.Restored -> "Restored"
            else -> "Foldcade left your setting alone."
        }, screen)
        val body = if (fix == SettingFix.Analytics) "Foldcade declined usage statistics in $name."
            else "Foldcade turned off update checks in $name because Foldcade handles updates."
        return DialogState(DialogKind.SettingFix, fix.option, body,
            listOf(DialogButton.AskRestoreFix, DialogButton.Ok), 1, 1, screen, subject = prefix + pkg)
    }

    fun confirm(pkg: String, name: String, screen: HostScreen) = DialogState(
        DialogKind.SettingFix, ThorSetupCopy.restore,
        "Put back $name’s original setting? Foldcade won’t set it again.",
        listOf(DialogButton.RestoreFix, DialogButton.NotNow), 1, 1, screen, subject = prefix + pkg)
}
