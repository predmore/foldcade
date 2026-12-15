package app.foldcade.language

/**
 * The incident owns repair progress. Navigation itself is transient.
 * [game] is the game a held launch or an open Saves page is for, so the finished page can open
 * its Saves when [hasRommDestination] is true. [safe] is that game's RomM copy once the host
 * has read it. [offline] is the network as the host last saw it.
 */
data class SaveFixPage(
    val incidentId: String,
    val screen: HostScreen,
    val steps: String?,
    val index: Int = 0,
    val note: String? = null,
    val playerId: String? = null,
    val resolved: SaveIncident? = null,
    val game: String? = null,
    val safe: SaveFixSafe? = null,
    val offline: Boolean = false,
    val mustQuitInEmulator: Boolean = false,
    val hasRommDestination: Boolean = false,
    val playerManagesFolder: Boolean = false,
    val stagedDestinations: Map<String, SaveFixCopyDestination>? = null,
    /** Opened from Settings or Set up saves, to fix the folder itself, whatever game the incident remembers. */
    val fromSettings: Boolean = false,
    /** The player still has its own setup to finish once the folder is set, as Xendroid+'s first run. */
    val setupPending: Boolean = false,
    /** Android's picker opens in the folder the fix ends on, as at an emulator's own provider root: there is nothing to find. */
    val pickerOpensThere: Boolean = false,
    /** The game whose launch waits on this fix, as A on its tile asked. Its finished page can carry that launch on. */
    val heldGame: String? = null,
    val settingPackage: String? = null,
) {
    /** No game is in hand: the fix is the folder alone, with no save to choose or copy to keep for one. */
    val folderOnly: Boolean get() = fromSettings || game == null
}

/**
 * Play carries the held launch on once the folder is set, through the same launch as A on the tile. Not with the
 * player's own setup still to do, or offline, where the page only closes, as it did before.
 */
fun saveFixOffersPlay(page: SaveFixPage): Boolean = page.heldGame != null && !page.folderOnly && !page.setupPending && !page.offline

/**
 * Copies this fix kept that may hold other progress than RomM's: then which save to play is a real choice, and
 * Choose save comes before Play. After an automatic repair, RomM's save is already back in the folder.
 */
private fun saveFixChoiceMatters(incident: SaveIncident, page: SaveFixPage): Boolean = page.hasRommDestination && !incident.automaticDone &&
    (incident.kept.isNotEmpty() || incident.staged.isNotEmpty() || incident.hasBesideBackup)

/** With no RomM, a save beside the ROM is still there, and the finished card asks to move it into the folder. */
private fun besideSaveToMove(incident: SaveIncident, page: SaveFixPage): Boolean =
    !page.hasRommDestination && incident.besideSource == BesideSaveSource.Progress && incident.bound != null

/** How Play takes part in a finished fix. The button row, the card's sentence and the checklist all read this one decision. */
enum class SaveFixPlay {
    /** No Play: the page keeps its single finish, and its sentence explains what is left. */
    None,
    /** Play first, with Choose save beside it when RomM has saves to choose from. */
    Leads,
    /** Kept copies may be other progress: Choose save first, Play beside it. */
    Beside,
}

fun saveFixPlay(incident: SaveIncident, page: SaveFixPage): SaveFixPlay = when {
    saveFixRepair(incident, page) != RepairState.Done || !saveFixOffersPlay(page) -> SaveFixPlay.None
    // Without RomM nothing can be chosen: Play only when no copy and no save beside the ROM still asks for attention.
    !page.hasRommDestination -> if (incident.staged.isEmpty() && incident.kept.isEmpty() && !besideSaveToMove(incident, page))
        SaveFixPlay.Leads else SaveFixPlay.None
    saveFixChoiceMatters(incident, page) -> SaveFixPlay.Beside
    else -> SaveFixPlay.Leads
}

/** The finished page leads with Play: its copy and checklist point there, not at Y › Saves. */
fun saveFixPlaysFirst(incident: SaveIncident, page: SaveFixPage): Boolean = saveFixPlay(incident, page) == SaveFixPlay.Leads

/** A destination read from the staged file's sidecar. A missing entry stays unchecked. */
enum class SaveFixCopyDestination { Romm, Device }

/** A RomM copy of [game] the host has seen: [atMillis] its receipt, or null when only versions are known. */
data class SaveFixSafe(val game: String, val atMillis: Long?)

/** What each of the Fix page's buttons does, in the order they sit. */
enum class SaveFixAction { SetupSetting, ChooseFolder, OpenEmulator, ConfirmClosed, ChooseSave, ChooseProgress, OpenSaves, Retry, Close, SetUp, Play }

fun saveFixHeading(incident: SaveIncident): String = if (incident.kind == IncidentKind.MaybeNewSave && !incident.hostedCardMismatch) SaveProtectionCopy.twoSaves
    else SaveProtectionCopy.fixTitle(incident.playerName)

/**
 * The folder Foldcade knows the fix must end on: where the emulator saves now, or, when only
 * access was lost, the folder it already watched. Null when only the emulator can say.
 */
fun saveFixTarget(incident: SaveIncident): FolderRef? =
    if (incident.besideGame || incident.playerKey == "retroarch" && incident.gameIds.isNotEmpty() || incident.armsX2OutsideCard || incident.dolphinCustomCard) null
    else incident.live ?: incident.bound.takeIf { incident.kind == IncidentKind.LostAccess }

val SaveIncident.dolphinCustomCard: Boolean get() = playerKey == "dolphin" && kind == IncidentKind.WrongFolder &&
    evidence.kind == EvidenceKind.Config && alternateSavePath != null

/**
 * A known folder needs one button, which opens the picker there: sending the player into the
 * emulator would only have them change its folder again. Unknown, the emulator comes first.
 */
fun saveFixActions(incident: SaveIncident, page: SaveFixPage): List<SaveFixAction> {
    val repair = saveFixRepair(incident, page)
    val finish = when {
        page.hasRommDestination && !page.folderOnly && !page.offline -> SaveFixAction.ChooseSave
        // The folder is set and the player's own setup is next: that is the one thing to do now.
        page.folderOnly && page.setupPending -> SaveFixAction.SetUp
        else -> SaveFixAction.Close
    }
    return when {
        // A held launch: Play first, and Choose save beside it, unless kept copies make the choice matter.
        repair == RepairState.Done -> when (saveFixPlay(incident, page)) {
            // A held launch: Play first, and Choose save beside it when RomM has saves to choose from.
            SaveFixPlay.Leads -> if (finish == SaveFixAction.ChooseSave) listOf(SaveFixAction.Play, SaveFixAction.ChooseSave) else listOf(SaveFixAction.Play)
            SaveFixPlay.Beside -> listOf(SaveFixAction.ChooseSave, SaveFixAction.Play)
            SaveFixPlay.None -> listOf(finish)
        }
        incident.isEdenSessionChange -> listOf(SaveFixAction.OpenEmulator, finish)
        page.hasRommDestination && repair == RepairState.Guided && incident.kind == IncidentKind.MaybeNewSave && incident.subject != null ->
            listOf(SaveFixAction.OpenSaves)
        repair is RepairState.Choosing -> listOf(SaveFixAction.ChooseProgress)
        repair is RepairState.WaitingForRomm -> listOf(SaveFixAction.Retry)
        repair is RepairState.WaitingForClose -> if (page.mustQuitInEmulator) listOf(SaveFixAction.OpenEmulator)
            else listOf(SaveFixAction.ConfirmClosed, SaveFixAction.OpenEmulator)
        repair in setOf(RepairState.Keeping, RepairState.Rebinding) || repair is RepairState.Placing -> emptyList()
        page.settingPackage != null -> listOf(SaveFixAction.SetupSetting,
            if (page.playerManagesFolder) SaveFixAction.OpenEmulator else SaveFixAction.ChooseFolder)
        page.playerManagesFolder -> listOf(SaveFixAction.OpenEmulator)
        saveFixTarget(incident) != null -> listOf(SaveFixAction.ChooseFolder)
        else -> listOf(SaveFixAction.OpenEmulator, SaveFixAction.ChooseFolder)
    }
}

/** An earlier automatic repair can still be recorded after the RomM destination is gone. */
private fun saveFixRepair(incident: SaveIncident, page: SaveFixPage): RepairState =
    if (page.hasRommDestination || incident.repair == RepairState.Done) incident.repair else RepairState.Guided

fun saveFixLabel(action: SaveFixAction, incident: SaveIncident): String = when (action) {
    SaveFixAction.SetupSetting -> Copy.setUp
    SaveFixAction.ChooseFolder -> SaveProtectionCopy.chooseFolder
    SaveFixAction.OpenEmulator -> SaveSetupCopy.open(incident.playerName)
    SaveFixAction.ConfirmClosed -> SaveProtectionCopy.confirmClose
    SaveFixAction.ChooseSave -> SaveProtectionCopy.chooseSave
    SaveFixAction.ChooseProgress -> SaveProtectionCopy.chooseSave
    SaveFixAction.OpenSaves -> SaveProtectionCopy.openSaves
    SaveFixAction.Retry -> SaveProtectionCopy.tryAgain
    SaveFixAction.Close -> SaveSetupCopy.done
    SaveFixAction.SetUp -> Copy.hostedSavesUnset
    SaveFixAction.Play -> SaveProtectionCopy.play
}

/** A folder fixed from Settings: what is left, the player's own setup, or nothing. */
private fun folderSetCopy(incident: SaveIncident, page: SaveFixPage): String =
    if (page.setupPending) SaveProtectionCopy.folderSetSetupNext(incident.playerName) else SaveProtectionCopy.guidedDoneNoGame(incident.playerName)

/** The bottom card's words: the one thing to do now. [SaveFixCard.detail] follows any steps. */
data class SaveFixCard(val body: String, val detail: String?)

private val SaveIncident.hasBesideBackup: Boolean
    get() = besideGame && (besideSource == BesideSaveSource.Progress || capturedAlternateHashes.isNotEmpty())

fun saveFixRestoredCopy(incident: SaveIncident, folder: String): String =
    if (incident.hasBesideBackup) SaveProtectionCopy.besideRepairDone(folder) else SaveProtectionCopy.repairDone(folder)

fun saveFixCard(incident: SaveIncident, page: SaveFixPage): SaveFixCard {
    val repair = saveFixRepair(incident, page)
    val automatic = when (repair) {
        RepairState.Keeping -> SaveProtectionCopy.keepingCopies
        is RepairState.WaitingForRomm -> SaveProtectionCopy.waitForRomm
        is RepairState.WaitingForClose -> if (page.mustQuitInEmulator) SaveProtectionCopy.quitInEmulator(page.game, incident.playerName)
            else SaveProtectionCopy.waitForClose(page.game, incident.playerName)
        RepairState.Rebinding -> SaveProtectionCopy.usingFolder(saveFixTarget(incident)?.label.orEmpty())
        is RepairState.Choosing -> SaveProtectionCopy.bothKept
        is RepairState.Placing -> SaveProtectionCopy.placingSave
        RepairState.Done -> (if (incident.besideGame) incident.bound else saveFixTarget(incident))?.let { saveFixRestoredCopy(incident, it.label) }
            .takeIf { incident.automaticDone && page.hasRommDestination }
        else -> null
    }
    if (automatic != null) return SaveFixCard(automatic, page.note)
    if (page.hasRommDestination && repair == RepairState.Guided && incident.kind == IncidentKind.MaybeNewSave && incident.subject != null)
        return SaveFixCard(SaveProtectionCopy.chooseInSaves, page.note)
    if (repair == RepairState.Done) {
        val destinations = page.stagedDestinations
        // The sentence follows the same Play decision as the buttons, so the two never disagree.
        when (saveFixPlay(incident, page)) {
            SaveFixPlay.Leads -> return SaveFixCard(SaveProtectionCopy.guidedDonePlay(page.heldGame.orEmpty()), page.note)
            SaveFixPlay.Beside -> return SaveFixCard(SaveProtectionCopy.guidedDoneChooseOrPlay, page.note)
            SaveFixPlay.None -> Unit
        }
        return SaveFixCard(when {
            besideSaveToMove(incident, page) -> SaveProtectionCopy.besideDoneLocal(incident.bound!!.label)
            // Nothing staged to read: the folder alone, and what is left after it.
            destinations == null && page.folderOnly && incident.staged.isEmpty() -> folderSetCopy(incident, page)
            destinations == null && !page.hasRommDestination -> "${SaveProtectionCopy.folderSet}."
            destinations == null && page.folderOnly -> folderSetCopy(incident, page)
            (!page.hasRommDestination || page.game == null) &&
                incident.staged.any { destinations?.get(it) == SaveFixCopyDestination.Device } -> SaveProtectionCopy.guidedDoneLocal
            !page.hasRommDestination && incident.staged.any { destinations?.get(it) == SaveFixCopyDestination.Romm } -> SaveProtectionCopy.guidedDoneRommWaiting
            !page.hasRommDestination && incident.staged.isNotEmpty() -> SaveProtectionCopy.guidedDoneCopiesUnchecked
            !page.hasRommDestination && incident.kept.isNotEmpty() -> SaveProtectionCopy.guidedDoneKeptOnRomm
            // Asked from Settings with nothing to keep: the folder is the whole fix.
            page.folderOnly && incident.staged.isEmpty() -> folderSetCopy(incident, page)
            !page.hasRommDestination -> SaveProtectionCopy.guidedDoneWithoutLocalCopy
            incident.hasBesideBackup && incident.kept.isNotEmpty() -> SaveProtectionCopy.besideNoHead
            // Asked from Settings: there is no game's save to choose.
            page.folderOnly -> folderSetCopy(incident, page)
            page.offline -> SaveProtectionCopy.guidedDoneOffline
            else -> SaveProtectionCopy.guidedDone
        }, page.note)
    }
    if (page.settingPackage != null) {
        val fix = SettingFixes.forCause(incident)
        val remaining = when (fix) {
            SettingFix.Melon -> "In Save file directory, choose ${incident.bound?.label ?: "your saves folder"}."
            SettingFix.Retro -> "Check that Directory › Save Files points to the folder Foldcade watches."
            else -> null
        }
        if (fix != null) return SaveFixCard("Foldcade can change this in ${incident.playerName} for you:\n${fix.option}", listOfNotNull(remaining, page.note).joinToString(" ").ifEmpty { null })
    }
    if (incident.isEdenSessionChange) return SaveFixCard(
        if (page.hasRommDestination) "Check the user in ${incident.playerName}’s Profile Manager, then choose a save in Y › Saves."
        else "Check the user in ${incident.playerName}’s Profile Manager.", page.note)
    if (incident.armsX2OutsideCard) return SaveFixCard(SaveProtectionCopy.armsX2OutsideCardSteps, page.note)
    if (incident.dolphinCustomCard) return SaveFixCard(SaveProtectionCopy.dolphinCustomCardSteps, page.note)
    if (page.playerManagesFolder && page.steps != null) return SaveFixCard(page.steps, page.note)
    if (incident.besideGame && incident.bound != null)
        return SaveFixCard(SaveProtectionCopy.besideLocationSteps(incident).orEmpty(),
            listOfNotNull(SaveProtectionCopy.chooseThere(incident.bound.label), page.note).joinToString(" "))
    saveFixTarget(incident)?.let {
        return SaveFixCard(if (page.pickerOpensThere) SaveSetupCopy.useThisFolder else SaveProtectionCopy.chooseThere(it.label), page.note)
    }
    val steps = page.steps ?: return SaveFixCard(SaveProtectionCopy.findFolder(incident.playerName), page.note)
    return SaveFixCard(steps, listOfNotNull(SaveProtectionCopy.thenChoose, page.note).joinToString(" "))
}

/** One line of the top screen's checklist. [value] is what is known of it, as "2 kept". */
data class SaveFixStep(val title: String, val state: SaveFixStepState, val value: String? = null)

enum class SaveFixStepState { Done, Now, Later }

fun saveFixSteps(incident: SaveIncident, page: SaveFixPage): List<SaveFixStep> {
    if (incident.kind == IncidentKind.MaybeNewSave && !incident.isEdenSessionChange && !incident.hostedCardMismatch) return emptyList()
    val folderStep = if (incident.besideGame) "Set the save folder in ${incident.playerName}"
        else SaveProtectionCopy.stepFolder(incident.playerName, saveFixTarget(incident) != null)
    val destinations = page.stagedDestinations
    val deviceCopies = incident.staged.count { destinations?.get(it) == SaveFixCopyDestination.Device }
    val rommCopies = incident.staged.count { destinations?.get(it) == SaveFixCopyDestination.Romm }
    val deviceStep = if (deviceCopies == 0) null else
        SaveFixStep(SaveProtectionCopy.stepKeepLocal, SaveFixStepState.Done, SaveProtectionCopy.stepKept(deviceCopies))
    val uncheckedStep = SaveFixStep(SaveProtectionCopy.stepCopiesUnchecked, SaveFixStepState.Later)
        .takeIf { destinations != null && deviceCopies + rommCopies < incident.staged.size }
    val otherCopies = listOfNotNull(deviceStep, uncheckedStep)
    val rommTitle = if (otherCopies.isEmpty()) SaveProtectionCopy.stepKeep else SaveProtectionCopy.stepKeepRomm

    if (page.hasRommDestination && (incident.automaticDone || incident.repair in setOf(RepairState.Keeping, RepairState.Rebinding) ||
        incident.repair is RepairState.WaitingForRomm || incident.repair is RepairState.WaitingForClose ||
        incident.repair is RepairState.Choosing || incident.repair is RepairState.Placing)) {
        val closing = incident.repair as? RepairState.WaitingForClose
        val step = when (incident.repair) {
            RepairState.Keeping, is RepairState.WaitingForRomm -> 0
            is RepairState.WaitingForClose, RepairState.Rebinding -> 1
            is RepairState.Choosing, is RepairState.Placing -> 2
            else -> 3
        }
        val bindStep = if (incident.besideGame) folderStep else SaveProtectionCopy.stepFolder(incident.playerName, true)
        val steps = listOf(rommTitle, bindStep, SaveProtectionCopy.stepRestore)
            .mapIndexed { i, label -> SaveFixStep(label, when {
                i == 0 && rommCopies > 0 -> SaveFixStepState.Now
                i == 0 && closing?.backupsKept == false -> SaveFixStepState.Later
                i < step -> SaveFixStepState.Done
                i == step -> SaveFixStepState.Now
                else -> SaveFixStepState.Later
            }, when {
                i != 0 -> null
                rommCopies > 0 || incident.repair is RepairState.WaitingForRomm -> SaveProtectionCopy.stepWaiting
                step > 0 && incident.kept.isNotEmpty() -> SaveProtectionCopy.stepKept(incident.kept.size)
                else -> null
            }) }
        return if (destinations == null) steps.drop(1) else steps.take(1) + otherCopies + steps.drop(1)
    }
    val bound = incident.repair == RepairState.Done
    val keep = when {
        destinations == null -> null
        rommCopies > 0 -> SaveFixStep(rommTitle, SaveFixStepState.Now, SaveProtectionCopy.stepWaiting)
        incident.kept.isNotEmpty() -> SaveFixStep(rommTitle, SaveFixStepState.Done, SaveProtectionCopy.stepKept(incident.kept.size))
        otherCopies.isNotEmpty() -> null
        // From Settings, with no game and nothing kept, there is no copy to speak of, on RomM or here.
        page.folderOnly && incident.staged.isEmpty() -> null
        !page.hasRommDestination -> SaveFixStep(SaveProtectionCopy.stepKeepLocal, SaveFixStepState.Later, SaveProtectionCopy.stepNotKeptYet)
        incident.isEdenGrant -> SaveFixStep(rommTitle, SaveFixStepState.Later)
        else -> SaveFixStep(rommTitle, SaveFixStepState.Later, SaveProtectionCopy.stepNotKeptYet)
    }
    val copySteps = listOfNotNull(keep) + otherCopies
    val choose = SaveFixStep(when {
            incident.besideGame && !bound -> SaveProtectionCopy.stepRestore
            // The held game plays next, from RomM's save; choosing another is still beside it.
            bound && saveFixPlaysFirst(incident, page) -> SaveProtectionCopy.stepPlay(page.heldGame.orEmpty())
            else -> SaveProtectionCopy.stepChoose
        }, if (bound) SaveFixStepState.Now else SaveFixStepState.Later)
        .takeIf { page.hasRommDestination }
    if (page.playerManagesFolder) return copySteps + listOfNotNull(choose.takeIf { incident.hostedCardMismatch })
    if (incident.isEdenSessionChange) return copySteps + listOfNotNull(
        SaveFixStep("Check your ${incident.playerName} user", SaveFixStepState.Now),
        choose,
    )
    return copySteps + listOfNotNull(
        SaveFixStep(folderStep, if (bound) SaveFixStepState.Done else SaveFixStepState.Now),
        // The player's own setup is still to do once the folder is set: the fix isn't the end of it.
        SaveFixStep(SaveProtectionCopy.stepFinishSetup(incident.playerName), if (bound) SaveFixStepState.Now else SaveFixStepState.Later)
            .takeIf { page.setupPending },
        // Asked from Settings, with no game in hand, there is no save to choose.
        choose?.takeIf { !page.folderOnly },
    )
}

/** The folder Foldcade watches once the fix is done, as the player's setting now reads it. */
/** The top screen's line once the fix is done: the folder watched now, or, with setup left, what starts its saves. */
fun saveFixDoneLine(model: PickerModel, page: SaveFixPage, incident: SaveIncident): String? =
    if (page.setupPending) SaveProtectionCopy.savesAfterSetup(incident.playerName)
    else saveFixWatching(model, page, incident)?.let(SaveProtectionCopy::nowWatches)

fun saveFixWatching(model: PickerModel, page: SaveFixPage, incident: SaveIncident): String? =
    when (val location = model.playerSaves.firstOrNull { it.playerId == page.playerId }?.location) {
        is LocationFact.Bound -> location.root.label
        is LocationFact.Verified -> location.root.label
        else -> null
    } ?: saveFixTarget(incident)?.label

/** Settings › Emulators' Save folder row during an incident: the folder it watches, so the Check row can say what is wrong. */
fun saveFolderState(incident: SaveIncident): String = incident.bound?.label ?: when (incident.kind) {
    IncidentKind.WrongFolder, IncidentKind.MaybeWrongFolder -> "Wrong folder"
    IncidentKind.FolderEmptied -> "Folder empty"
    IncidentKind.LostAccess -> "No access"
    IncidentKind.MaybeNewSave -> if (incident.isEdenSessionChange) "Check ${incident.playerName}" else "Two saves"
}

/** Settings › Emulators' Check row during an incident: what the evidence says, once. */
fun saveCheckState(incident: SaveIncident): String = when (incident.kind) {
    IncidentKind.WrongFolder -> if (incident.besideGame) SaveProtectionCopy.savedBesideRom
        else if (incident.saveLayoutChanged) "Save layout changed"
        else incident.live?.let { if (incident.isEdenGrant) "Allow ${it.label}" else "Saving in ${it.label}" } ?: "Not saving here"
    IncidentKind.MaybeWrongFolder -> "May save elsewhere"
    IncidentKind.FolderEmptied -> "Folder empty"
    IncidentKind.LostAccess -> "No access"
    IncidentKind.MaybeNewSave -> when {
        incident.isEdenSessionChange -> "Check ${incident.playerName}"
        incident.hostedCardMismatch -> "Different card"
        else -> "Two saves"
    }
}

fun applySaveFix(model: PickerModel, page: SaveFixPage, meaning: Meaning, repeatCount: Int): Pair<PickerModel, Effect?> {
    if (repeatCount > 0 && meaning !in setOf(Meaning.MoveUp, Meaning.MoveDown, Meaning.MoveLeft, Meaning.MoveRight)) return model to null
    val incident = model.saveIncidents.firstOrNull { it.id == page.incidentId } ?: page.resolved ?: return model.copy(saveFix = null) to null
    val actions = saveFixActions(incident, page)
    val last = actions.lastIndex.coerceAtLeast(0)
    return when (meaning) {
        Meaning.Options -> model to Effect.ConfirmSaveLocation(incident.id).takeIf { canConfirmSaveLocation(incident) }
        // A finished fix has nothing to put off: B closes it, as Done does.
        Meaning.Back -> if (incident.repair == RepairState.Done) model to Effect.FinishSaveFix(incident.id, openSaves = false)
            else model.copy(saveFix = null) to Effect.CancelSaveFix
        Meaning.MoveUp, Meaning.MoveLeft -> model.copy(saveFix = page.copy(index = (page.index - 1).coerceAtLeast(0))) to null
        Meaning.MoveDown, Meaning.MoveRight -> model.copy(saveFix = page.copy(index = (page.index + 1).coerceAtMost(last))) to null
        Meaning.Activate -> model to when (actions.getOrNull(page.index.coerceIn(0, last))) {
            SaveFixAction.SetupSetting -> page.settingPackage?.let { Effect.ShowSaveSetting(it) }
            SaveFixAction.ChooseFolder -> Effect.PickFixFolder(incident.id)
            SaveFixAction.OpenEmulator -> Effect.OpenPlayer(page.playerId ?: incident.playerKey)
            SaveFixAction.ConfirmClosed -> return model.copy(dialog = saveFixCloseDialog(page, incident)) to null
            SaveFixAction.ChooseSave -> Effect.FinishSaveFix(incident.id)
            SaveFixAction.ChooseProgress -> Effect.ChooseRepairSave(incident.id)
            SaveFixAction.OpenSaves -> return model.copy(saveFix = null) to incident.subject?.let { Effect.OpenSaves(homeGameId(it.libraryId, it.gameId)) }
            SaveFixAction.Retry -> Effect.RetrySaveRepair(incident.id)
            SaveFixAction.Close -> Effect.FinishSaveFix(incident.id, openSaves = false)
            SaveFixAction.SetUp -> Effect.FinishSaveFix(incident.id, openSaves = false, setUp = true)
            SaveFixAction.Play -> Effect.FinishSaveFix(incident.id, openSaves = false, play = true)
            null -> null
        }
        else -> model to null
    }
}

private fun saveFixCloseDialog(page: SaveFixPage, incident: SaveIncident): DialogState = closeGameDialog(page.screen).copy(
    title = SaveProtectionCopy.alreadyQuit,
    body = SaveProtectionCopy.confirmCloseBody(page.game ?: incident.subject?.label, incident.playerName),
    buttons = listOf(DialogButton.ContinueFix, DialogButton.NotNow),
    subject = incident.id,
)

fun canConfirmSaveLocation(incident: SaveIncident): Boolean =
    incident.kind == IncidentKind.MaybeWrongFolder && incident.repair != RepairState.Done

fun saveProtectionDialog(
    incident: SaveIncident,
    screen: HostScreen,
    receipt: Long? = null,
    hasVersions: Boolean = false,
    now: Long = System.currentTimeMillis(),
    style: DateStyle = DateStyle(),
): DialogState = DialogState(
    kind = DialogKind.SaveProtection,
    title = SaveProtectionCopy.title(incident), body = SaveProtectionCopy.body(incident, receipt, hasVersions, stop = true, now = now, style = style),
    buttons = listOf(when (incident.kind) {
        IncidentKind.FolderEmptied -> DialogButton.PutSaveBack
        IncidentKind.LostAccess -> DialogButton.Allow
        else -> if (incident.firstLink) DialogButton.ChooseSaves else DialogButton.FixSaves
    }, DialogButton.PlayWithoutSyncing), index = 0, safeIndex = BACK_CLOSES,
    screen = screen, subject = incident.id, holdsLaunch = true,
)

fun saveFolderFineDialog(incident: SaveIncident, screen: HostScreen): DialogState = DialogState(
    kind = DialogKind.SaveFolderFine, title = "Keep watching ${incident.bound?.label}?",
    body = "Only if ${incident.playerName} saves there. Foldcade checks again next time.",
    buttons = listOf(DialogButton.KeepWatchingSaveFolder, DialogButton.NotNow), index = 1, safeIndex = 1,
    screen = screen, subject = incident.id,
)

/** The emulator's own provider folder, which this installation no longer lets Foldcade read. */
fun lostProviderFolder(incident: SaveIncident): Boolean =
    incident.kind == IncidentKind.LostAccess && incident.evidence.kind == EvidenceKind.OwnProvider
