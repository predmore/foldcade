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
    EdenDuoUpdates("eden-duo.updateChecksOff", setOf("dev.igawa6.edenduo"), "Update checks", launch = true),
    EdenUpdates("eden.updateChecksOff", setOf("dev.eden.eden_emulator"), "Update checks", launch = true),
    HokkaidoUpdates("hokkaido.updateChecksOff", setOf("dev.lichii.android"), "Update checks", launch = true),
    PspUpdates("ppsspp.updateCheckOff", setOf("org.ppsspp.ppsspp"), "Update checks", launch = true),
    /** Foldcade's pinned Turnip, set only while the player has never picked or added a driver. */
    HokkaidoDriver("hokkaido.gpuDriver", setOf("dev.lichii.android"), "Graphics driver", launch = true);

    val container get() = oldSlot != null
    /** Turns off the emulator's own update checks while Foldcade updates it. */
    val updates get() = launch && this != Analytics && this != HokkaidoDriver
    fun declinedFor(install: Long, declined: Long) = container && install == declined
    fun warning(name: String) = "Games in $name will stop seeing any progress $oldSlot. It stays there, and Restore original in Settings brings it back. Set up for RomM saves?"
}

fun DeviceState?.settingFix(pkg: String?): SettingFix? = fixes(pkg, launch = false).firstOrNull()

/** An emulator can have several, each checked before its games start and listed on its page. */
fun DeviceState?.launchFixes(pkg: String?): List<SettingFix> = fixes(pkg, launch = true)

private fun DeviceState?.fixes(pkg: String?, launch: Boolean): List<SettingFix> {
    if (this == null || !has(DeviceCapability.Settings)) return emptyList()
    return SettingFix.entries.filter { it.launch == launch && it.id in settingFixes && pkg in it.packages }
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
/** [Removed]: the setting still names a driver Foldcade placed, but the player deleted the file. */
enum class FixState { Right, Wrong, Missing, Shadowed, Unknown, Removed }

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

    /** A dialog's subject: which of the emulator's launch settings it is about. */
    fun subject(fix: SettingFix, pkg: String) = "$prefix${fix.id}/$pkg"

    fun parse(subject: String): Pair<SettingFix, String>? {
        val (id, pkg) = subject.removePrefix(prefix).split('/').takeIf { it.size == 2 } ?: return null
        val fix = SettingFix.entries.firstOrNull { it.launch && it.id == id && pkg in it.packages } ?: return null
        return fix to pkg
    }

    /** Names the emulator, so it can't be mistaken for Foldcade's own update rows above it. */
    fun title(fix: SettingFix, name: String) = when {
        fix == SettingFix.HokkaidoDriver -> "$name’s graphics driver"
        fix.updates -> "$name’s update checks"
        else -> "$name’s usage statistics"
    }

    /** Foldcade turns the checks off, but the emulator was running, so they are still on. */
    fun waiting(fix: SettingFix, status: FixStatus?) =
        fix.updates && status?.busy == true && status.state == FixState.Wrong && status.phase != FixPhase.Restored

    /**
     * Update checks Foldcade still owes: on, never put back by the player, and either still waiting for the
     * emulator to close ([stored]) or never set while Foldcade updates it. Anything else is only read.
     */
    fun owed(fix: SettingFix, fresh: FixStatus?, stored: FixStatus?, autoUpdate: Boolean) =
        fix.updates && fresh?.state == FixState.Wrong && fresh.phase != FixPhase.Restored &&
            (stored?.busy == true || fresh.first && autoUpdate)

    /** A state, like every other setup row: what the emulator does now. */
    fun value(fix: SettingFix, status: FixStatus?): String = when {
        status == null -> ""
        waiting(fix, status) -> Copy.on
        status.restore -> when {
            fix == SettingFix.HokkaidoDriver -> "Turnip"
            fix.updates -> "Off"
            else -> "Declined"
        }
        status.phase == FixPhase.Restored -> "Restored"
        else -> ""
    }

    fun dialog(pkg: String, name: String, fix: SettingFix, status: FixStatus?, screen: HostScreen): DialogState {
        if (status?.restore != true) return playerNotice(title(fix, name), when {
            waiting(fix, status) -> "$name is still running, so its update checks are still on. Foldcade turns them off the next time it finds $name closed."
            status == null || status.state !in setOf(FixState.Right, FixState.Wrong) -> "Check this in $name."
            status.phase == FixPhase.Restored -> "Foldcade put back $name’s original setting and won’t change it again."
            else -> "You changed this in $name, so Foldcade left it alone."
        }, screen)
        val body = when {
            fix == SettingFix.HokkaidoDriver ->
                "Foldcade set $name to Turnip, a graphics driver Switch 2 games need on the Thor."
            fix.updates -> "$name won’t check for its own updates while Foldcade updates it automatically."
            else -> "Foldcade answered $name’s usage statistics question with No."
        }
        return DialogState(DialogKind.SettingFix, title(fix, name), body,
            listOf(DialogButton.AskRestoreFix, DialogButton.Ok), 1, 1, screen, subject = subject(fix, pkg))
    }

    fun confirm(pkg: String, name: String, fix: SettingFix, screen: HostScreen) = DialogState(
        DialogKind.SettingFix, ThorSetupCopy.restore, when {
            fix == SettingFix.HokkaidoDriver ->
                "Put $name back on the Thor’s own driver? Switch 2 games may crash. Foldcade won’t change it again."
            fix.updates -> "Turn $name’s update checks back on? Foldcade won’t turn them off again."
            else -> "Let $name ask about usage statistics again? Foldcade won’t answer it for you."
        },
        listOf(DialogButton.RestoreFix, DialogButton.NotNow), 1, 1, screen, subject = subject(fix, pkg))
}
