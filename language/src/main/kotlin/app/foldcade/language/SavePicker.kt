package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The menu's immutable subject. Effects never look up the currently focused game. */
data class SavePickerTarget(val gameId: String, val libraryId: String, val remoteKey: String, val playerId: String?, val sessionId: Long = 0)

data class SavePickerSave(
    val id: String, val slot: String?, val emulator: String?, val source: String?,
    val updatedAtMillis: Long, val sizeBytes: Long, val playing: Boolean, val screenshotUri: String?,
    val backup: Boolean = false,
    val origin: SavePickerOrigin? = null,
    /** The emulator's own name, "melonDS" for RomM's "melonds". Only shown; [emulator] is what RomM keeps. */
    val emulatorLabel: String? = null,
    val folderLabel: String? = null,
)

data class SavePickerOrigin(val client: String?, val deviceName: String?, val thisDevice: Boolean)

data class SaveDestination(val slot: String, val emulator: String?, val source: String)

sealed interface SavePickerChoice {
    data class Play(val save: SavePickerSave) : SavePickerChoice
    data class Copy(val save: SavePickerSave, val destination: SaveDestination) : SavePickerChoice
    data object Setup : SavePickerChoice
    data object ResumeStorageSync : SavePickerChoice
    /** Play the game with an emulator Foldcade syncs. [from] is the one it leaves, when there is one. */
    data class UsePlayer(val choice: PlayerChoice, val from: String?, val playedHere: Boolean) : SavePickerChoice
}

data class SavePickerState(
    val target: SavePickerTarget,
    val gameLabel: String,
    val playerName: String,
    val health: SaveStatus,
    val ownSlots: List<String> = emptyList(),
    val saves: List<SavePickerSave> = emptyList(),
    /** This device's model as players call it, "Thor", for the Play confirmation. */
    val deviceName: String? = null,
    /** The status chip is 0; save rows start at 1. See [firstIndex]. */
    val index: Int = 0,
    val loading: Boolean = true,
    val error: Boolean = false,
    /** With [error]: the device has no working network, so A opens Android's Wi-Fi panel rather than trying again. */
    val offline: Boolean = false,
    val busy: Boolean = false,
    val copying: SavePickerSave? = null,
    val destinationIndex: Int = 0,
    val confirmation: SavePickerChoice? = null,
    val confirmIndex: Int = 1,
    val message: String? = null,
    val canPlay: Boolean = true,
    val restartsOpenGame: Boolean = false,
    /** How the saves can leave this device, when they can't reach RomM from here (§7.1). */
    val route: SaveRoute? = null,
    /** The game has a RomM copy. Without one there is no list to load: the card holds the route. */
    val onRomm: Boolean = true,
    val storagePickFailed: Boolean = false,
) {
    val focused: SavePickerSave? get() = copying ?: saves.getOrNull(index - 1)
    val needsRommSaveChoice: Boolean get() = (health as? SaveStatus.NotSyncing)?.needsRommSaveChoice == true
    val canResumeStorageSync: Boolean get() = needsRommSaveChoice && canPlay && ownSlots.isNotEmpty() && !loading && !error &&
        (health as? SaveStatus.NotSyncing)?.destination != NoDestinationWhy.SignedOut &&
        (!onRomm || saves.isEmpty() || storagePickFailed)
    val resumeStorageSyncInCard: Boolean get() = canResumeStorageSync && (saves.isEmpty() || !onRomm)

    /**
     * Sync paused after a Storage restore, with RomM saves to choose from: focus starts on the newest of them and
     * the chip only reads, so the way back is said on the focused save's card, whichever row has focus.
     */
    val showsResumeOnCard: Boolean get() = needsRommSaveChoice && onRomm && saves.isNotEmpty() && !loading && !error

    /**
     * The status chip takes focus only while A does something there: setting up, or
     * syncing held progress. Otherwise the newest save is where the page starts, and
     * the chip is only read.
     */
    val statusActs: Boolean get() = when {
        canResumeStorageSync -> true
        routeInCard -> route?.action != null
        needsRommSaveChoice -> false
        // Device-only is said, not set up: the chip acts only when there is a way off the device.
        health is SaveStatus.DeviceOnly -> route?.action != null
        else -> health.needsAttention
    }

    /** A game RomM doesn't have: the card's centre is its route, and A presses that route's one button. */
    val routeInCard: Boolean get() = route != null && !onRomm && health !is SaveStatus.Problem

    /**
     * Nothing on RomM yet and the emulator needs setting up: the card's centre is the one way
     * on, Set up saves with A on its cap, so the head's chip only says how things are.
     */
    val setupInCard: Boolean get() = (health is SaveStatus.NotSyncing || health is SaveStatus.Problem) && saves.isEmpty() && !loading && !error && !busy && copying == null &&
        !routeInCard && !needsRommSaveChoice
    val firstIndex: Int get() = if (statusActs || saves.isEmpty()) 0 else 1

    /** [index] moved onto a row that can hold it, after the saves or the health change. */
    fun settled(): SavePickerState = copy(index = index.coerceIn(firstIndex, saves.size.coerceAtLeast(firstIndex)))
    fun destinations(): List<SaveDestination> {
        val source = copying ?: return emptyList()
        val latest = saves.sortedByDescending { it.updatedAtMillis }.filter { !it.slot.isNullOrBlank() }
            .distinctBy { it.slot }.filter { it.slot != source.slot }
            .map { SaveDestination(it.slot!!, it.emulator, SavePickerCopy.source(it)) }
        return latest + ownSlots.filter { slot -> slot != source.slot && latest.none { it.slot == slot } }
            .map { SaveDestination(it, target.playerId, playerName) }
    }
}

fun applySavePicker(state: SavePickerState, meaning: Meaning): Pair<SavePickerState?, Effect?> {
    if (state.busy) return state to null
    val confirm = state.confirmation
    if (confirm != null) {
        return when (meaning) {
            Meaning.Back -> state.copy(confirmation = null) to null
            Meaning.MoveUp, Meaning.MoveLeft, Meaning.MoveDown, Meaning.MoveRight -> state.copy(confirmIndex = 1 - state.confirmIndex) to null
            Meaning.Activate -> if (state.confirmIndex == 1) state.copy(confirmation = null) to null else when (confirm) {
                SavePickerChoice.Setup -> state.copy(confirmation = null) to Effect.FixSavePicker(state.target)
                SavePickerChoice.ResumeStorageSync -> if (state.canResumeStorageSync)
                    state.copy(confirmation = null, busy = true, message = null) to Effect.ResumeStorageSaveSync(state.target)
                else state.copy(confirmation = null) to null
                is SavePickerChoice.Play -> if (!state.canPlay) state.copy(confirmation = null, message = SavePickerCopy.installFirst) to null
                    else state.copy(confirmation = null, busy = true, message = null) to Effect.PlayPickedSave(state.target, confirm.save.id)
                is SavePickerChoice.Copy -> state.copy(confirmation = null, busy = true, message = null) to Effect.CopyPickedSave(state.target, confirm.save.id, confirm.destination)
                is SavePickerChoice.UsePlayer -> state.copy(confirmation = null, busy = true, message = null) to Effect.UseSavePlayer(state.target, confirm.choice)
            }
            else -> state to null
        }
    }
    val copying = state.copying
    if (copying != null) {
        val targets = state.destinations()
        return when (meaning) {
            Meaning.Back -> state.copy(copying = null) to null
            Meaning.MoveUp -> state.copy(destinationIndex = (state.destinationIndex - 1).coerceAtLeast(0)) to null
            Meaning.MoveDown -> state.copy(destinationIndex = (state.destinationIndex + 1).coerceAtMost((targets.size - 1).coerceAtLeast(0))) to null
            Meaning.Activate -> state.copy(confirmation = targets.getOrNull(state.destinationIndex)?.let { SavePickerChoice.Copy(copying, it) }, confirmIndex = 1) to null
            else -> state to null
        }
    }
    if (meaning == Meaning.Back) return null to null
    if (state.loading) return state to null
    if (state.error) return when {
        meaning != Meaning.Activate -> state to null
        // Offline, trying again finds nothing: A goes where the network is fixed, and the page reloads when it is back.
        state.offline -> state to Effect.OpenAndroidSetting(AndroidSetting.Wifi)
        else -> state.copy(loading = true, error = false, offline = false, message = null) to Effect.LoadSavePicker(state.target)
    }
    return when (meaning) {
        Meaning.MoveUp -> state.copy(index = (state.index - 1).coerceAtLeast(state.firstIndex), message = null) to null
        Meaning.MoveDown -> state.copy(index = (state.index + 1).coerceAtMost(state.saves.size), message = null) to null
        Meaning.Activate -> if (state.index == 0) when {
            state.canResumeStorageSync -> state.copy(confirmation = SavePickerChoice.ResumeStorageSync, confirmIndex = 1) to null
            state.routeInCard || state.health is SaveStatus.DeviceOnly -> routeActivate(state)
            state.health is SaveStatus.Problem || state.health is SaveStatus.NotSyncing && !state.needsRommSaveChoice ->
                state to Effect.FixSavePicker(state.target)
            state.health is SaveStatus.Waiting -> state.copy(busy = true, message = null) to Effect.SyncSavePicker(state.target)
            else -> state to null
        } else if (!state.canPlay) state.copy(message = SavePickerCopy.installFirst) to null
        // A first link or a paused Storage restore waits for the player to choose the save.
        else if (state.needsRommSaveChoice || (state.health as? SaveStatus.Problem)?.incident?.firstLink == true)
            state.copy(confirmation = state.focused?.let(SavePickerChoice::Play), confirmIndex = 1) to null
        else when (state.health) {
            // Set up loses nothing and is the only way on, so it is the one focused.
            is SaveStatus.Problem, is SaveStatus.NotSyncing -> state.copy(confirmation = SavePickerChoice.Setup, confirmIndex = 0) to null
            is SaveStatus.DeviceOnly -> state.copy(message = if (state.health.why == NoDestinationWhy.PlayerCantSync)
                SaveRouteCopy.cantLoad(state.playerName, (state.route?.action as? SaveRouteAction.UsePlayer)?.choice?.label) else SavePickerCopy.unsupported) to null
            else -> state.copy(confirmation = state.focused?.let(SavePickerChoice::Play), confirmIndex = 1) to null
        }
        Meaning.Options -> (if (state.needsRommSaveChoice) state else state.copy(copying = state.focused, destinationIndex = 0)) to null
        else -> state to null
    }
}

/** A on the route's button: switching emulators is asked first; setup opens as the chip's Set up does. */
private fun routeActivate(state: SavePickerState): Pair<SavePickerState, Effect?> = when (val action = state.route?.action) {
    is SaveRouteAction.UsePlayer -> {
        val played = (state.health as? SaveStatus.DeviceOnly)?.playedHere == true
        // Progress made in the old emulator won't follow, so a played game opens on Cancel.
        state.copy(confirmation = SavePickerChoice.UsePlayer(action.choice, state.playerName.takeIf { state.target.playerId != null }, played),
            confirmIndex = if (played) 1 else 0) to null
    }
    SaveRouteAction.SetUp -> state to Effect.FixSavePicker(state.target)
    null -> state to null
}

/** All screen, confirmation and failure copy stays with the shared UI language. */
object SavePickerCopy {
    const val resumeStorageSync = "Pick a save from RomM to sync again."
    const val resumeDeviceSave = "Sync this device’s save"
    const val resumeDeviceDetail = "You can sync the save on this device."
    const val resumeNextPlay = "Save syncing resumes next time you play."
    const val resumeAfterLink = "Add this game to RomM to sync its save."
    const val title = "Saves"
    const val cancel = "Cancel"
    const val playing = "Playing"
    const val empty = "No saves on RomM yet"
    const val error = "Can’t reach RomM"
    /** The card's line with no network at all. A opens Wi-Fi. */
    const val offline = "No internet. Join Wi-Fi to see saves."
    const val wifi = "Wi-Fi"
    const val retry = "Try again"
    const val loading = "Loading saves…"
    const val working = "Keeping your saves…"
    /** A's word on a save and on the confirmation's button. */
    const val play = "Play"
    /** A on a RomM save while sync is paused after a Storage restore: playing it is what resumes sync. */
    const val playAndSync = "Play and sync"
    /** Y's word on a save, and the page's title while a slot is chosen. */
    const val copy = "Copy"
    const val copyTo = "Copy to"
    const val syncNow = "Sync now"
    const val copied = "Save copied"
    const val synced = "Saves synced"
    const val noDestinations = "No other slots yet"
    const val unknown = "Unknown"
    const val thisDevice = "This device"
    const val backup = "Backup"
    const val downloadFirst = "Download the game first."
    const val restartOpen = "The open game restarts. Anything not saved is lost."
    const val unavailable = "Connect to RomM first. Your save on this device stays as it is."
    const val failed = "The choice could not finish. Both saves are kept. Try again."
    const val unreadable = "Your save on this device couldn’t be read. Check the save folder and try again."
    const val returnHome = "Return to Home before choosing a save."
    const val installFirst = "Install an emulator to play this save."
    const val unsupported = "This emulator can’t load saves through Foldcade."
    const val incompatible = "This save doesn’t match this game. Check the file name or choose another save."
    private fun fallbackSource(save: SavePickerSave): String =
        named(save.source, save) ?: named(save.emulator, save) ?: unknown

    /** [raw] as players read it: an emulator id wears the emulator's name. */
    private fun named(raw: String?, save: SavePickerSave): String? {
        val text = raw?.takeIf { it.isNotBlank() } ?: return null
        // Only the emulator's own id is renamed. A source that merely starts the same, as a
        // device "retroarch.desktop" beside "retroarch.snes", is a name of its own.
        val id = save.emulator ?: save.source
        return save.emulatorLabel?.takeIf { text.equals(id, ignoreCase = true) } ?: text
    }

    /** RomM can hold a device as "AYN AYN Thor", maker and model both naming the maker. */
    fun deviceName(name: String?): String? {
        val words = name?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() } ?: return null
        return words.filterIndexed { i, word -> i == 0 || !word.equals(words[i - 1], ignoreCase = true) }
            .joinToString(" ").takeIf { it.isNotEmpty() }
    }
    fun source(save: SavePickerSave): String {
        // A Backup's row names the folder it was kept from beside a folder mark.
        save.folderLabel?.let { return it }
        val origin = save.origin ?: return fallbackSource(save)
        return when {
            origin.thisDevice -> thisDevice
            origin.client?.equals("foldcade", ignoreCase = true) == true -> deviceName(origin.deviceName) ?: fallbackSource(save)
            else -> clientName(origin.client) ?: fallbackSource(save)
        }
    }
    /** The detail page and confirmation keep the client, device and emulator together. */
    fun sourceDetail(save: SavePickerSave): String {
        save.folderLabel?.let { return fromFolder(it) }
        val client = clientName(save.origin?.client)
        val device = deviceName(save.origin?.deviceName)
        // Every Foldcade names its RomM device Foldcade, so the device is named once, not "Foldcade on Foldcade".
        val from = when {
            client != null && device != null && !device.equals(client, ignoreCase = true) -> "$client on $device"
            else -> client ?: device ?: fallbackSource(save)
        }
        return listOfNotNull(from, named(save.emulator, save)?.takeIf { !it.equals(from, ignoreCase = true) }).joinToString(" · ")
    }
    private fun clientName(client: String?): String? = when (val name = client?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }) {
        null -> null
        "argosy", "argosy-launcher" -> "Argosy"
        "grout" -> "Grout"
        "web" -> "RomM web"
        "foldcade" -> "Foldcade"
        "retroarch" -> "RetroArch"
        else -> name.split(Regex("[\\s_-]+")).joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
    }
    fun fromFolder(folder: String) = "From the folder $folder"
    /** This device as a player names it: "Thor" for an AYN Thor, the maker left off. */
    fun thisDeviceName(manufacturer: String, model: String): String? =
        (if (model.startsWith(manufacturer, ignoreCase = true)) model.drop(manufacturer.length) else model).trim().takeIf { it.isNotEmpty() }
    /** A slot by name. One without a name is called by its time instead ([saveNames]), never "No slot". */
    fun slot(save: SavePickerSave): String = if (save.backup) backup else save.slot?.takeIf { it.isNotBlank() } ?: unknown
    const val today = "Today"
    const val yesterday = "Yesterday"
    const val emptySlot = "Empty slot"
    /** The save a named slot holds now, in "Its current save is kept on RomM." */
    const val currentSave = "current"
    fun row(save: SavePickerSave): String = if (save.folderLabel != null) "$backup · ${sourceDetail(save)}" else "${source(save)} · ${slot(save)}"
    fun destination(destination: SaveDestination): String = "${destination.source} · ${destination.slot}"
    /** Under the game's name on the top screen, once the saves are known. */
    fun count(saves: Int): String = when (saves) {
        0 -> empty
        1 -> "1 save on RomM"
        else -> "$saves saves on RomM"
    }
    fun header(health: SaveStatus): String = saveStatusLine(health)
    fun explanation(health: SaveStatus, azahar: Boolean = false): String = when (health) {
        is SaveStatus.Problem -> SaveProtectionCopy.body(health.incident)
        is SaveStatus.NotSyncing -> health.detail ?: health.spot?.let { SaveProtectionCopy.spot(it, azahar) }
            ?: "Set up the emulator to keep this game’s saves on RomM."
        is SaveStatus.Waiting -> "Progress on this device is waiting to reach RomM."
        is SaveStatus.DeviceOnly -> if (health.why == NoDestinationWhy.PlayerCantSync) SaveRouteCopy.cantSync(health.emulator ?: "this emulator")
            else SaveRouteCopy.notOnRomm
        else -> saveStatusLine(health)
    }
    /**
     * The confirmation's title. A copy names where it lands: a slot someone named by its name, and
     * one named by its day by whose it is, "Copy to Argosy’s save?", as a date read like a change of date.
     * [destination] is the slot's name on the page, [generic] whether that name is only its day.
     */
    fun confirmationTitle(
        choice: SavePickerChoice,
        player: String,
        destination: String = (choice as? SavePickerChoice.Copy)?.destination?.slot.orEmpty(),
        generic: Boolean = false,
    ): String = when (choice) {
        is SavePickerChoice.Play -> "Play this save?"
        is SavePickerChoice.Copy -> owner(choice.destination)?.takeIf { generic }?.let { "Copy to ${possessive(it)} save?" } ?: "Copy to $destination?"
        SavePickerChoice.Setup -> "Set up $player first"
        SavePickerChoice.ResumeStorageSync -> "$resumeDeviceSave?"
        is SavePickerChoice.UsePlayer -> SaveRouteCopy.switchTitle(choice.choice.label)
    }

    /** Whose slot [destination] is, as a player says it, or null when no one is known. */
    private fun owner(destination: SaveDestination): String? = destination.source.substringBefore(" · ").trim()
        .takeIf { it.isNotEmpty() && it != unknown }

    private fun possessive(owner: String): String = if (owner == thisDevice) "this device’s" else "$owner’s"

    /** Who plays the copy next, at the start of a sentence. */
    private fun subject(owner: String): String = if (owner == thisDevice) "This device" else owner
    /**
     * What a copy does, named by owner: "Argosy plays this one next. Its Oct 8 save is kept on RomM."
     * [current] is the save in that slot now, by its day, or [currentSave] for a slot someone named, or null for an empty slot.
     */
    fun copyBody(destination: SaveDestination, current: String?): String {
        val owner = owner(destination)
        val next = owner?.let { "${subject(it)} plays this one next." } ?: "This becomes the save in that slot."
        val kept = when {
            current == null -> null
            owner != null -> "Its $current save is kept on RomM."
            else -> "The $current save is kept on RomM."
        }
        return listOfNotNull(next, kept).joinToString(" ")
    }

    /** Where a save to play came from: a Backup's folder, this device by its emulator, or another device by name. */
    fun playFrom(save: SavePickerSave, device: String?): String {
        save.folderLabel?.let { return fromFolder(it) }
        val emulator = named(save.emulator, save)
        if (save.origin?.thisDevice == true && emulator != null) return "From $emulator on ${device?.let { "this $it" } ?: "this device"}"
        return "From ${sourceDetail(save)}"
    }

    fun confirmationBody(
        choice: SavePickerChoice,
        playerId: String?,
        player: String,
        style: DateStyle,
        restartsOpenGame: Boolean = false,
        ownSlots: List<String> = emptyList(),
        current: String? = null,
        /** This device's model, "Thor", so a save from here reads "From Azahar on this Thor". */
        device: String? = null,
        now: Long = System.currentTimeMillis(),
        restoresSync: Boolean = false,
    ): String = when (choice) {
        is SavePickerChoice.Play -> "${playFrom(choice.save, device)}, ${saveWhen(choice.save.updatedAtMillis, now, style, inSentence = true)}." +
            " Older saves stay in Saves." + (if (restoresSync) " Progress on this device will be backed up." else "") +
            (if (emulatorMismatch(choice.save.emulator, playerId)) " Made by ${named(choice.save.emulator, choice.save)}. It may not load in $player." else "") +
            (if (restartsOpenGame) " $restartOpen" else "")
        is SavePickerChoice.Copy -> copyBody(choice.destination, current) +
            (if (restartsOpenGame && choice.destination.slot in ownSlots) " $restartOpen" else "")
        SavePickerChoice.Setup -> "Set up save syncing before playing a save from RomM."
        SavePickerChoice.ResumeStorageSync -> "Foldcade backs up your save here. Your progress may become the save other devices load. Older saves stay in Saves."
        is SavePickerChoice.UsePlayer -> SaveRouteCopy.switchBody(choice.choice.label, choice.from, choice.playedHere)
    }
}

/**
 * Slot names that are a file's or Foldcade's own, not a name anyone chose: Azahar's "title",
 * melonDS's "sav", RetroArch's "srm". Those saves go by when they were made instead.
 */
private val MACHINE_SLOTS = setOf("title", "sav", "srm", "savedata", "card1", "gci", "battery", "archive", "default", "save",
    // Argosy's standard slot for every game (rommapp/argosy-launcher SaveSyncApiClient.AUTOSAVE_SLOT_NAME).
    "autosave")

/** True when [slot] says nothing to a player, so its saves are named by date. */
fun genericSlot(slot: String?, ownSlots: List<String>): Boolean =
    slot.isNullOrBlank() || slot.lowercase(Locale.ROOT) in MACHINE_SLOTS || slot in ownSlots

/**
 * What each save is called on the page, by [SavePickerSave.id]. A slot someone named keeps its
 * name, and a Backup says so. A generic slot is named by its day, "Today", "Yesterday",
 * "Oct 25", with the time once two of them share a day: "Oct 25, 8:47 PM".
 */
fun saveNames(saves: List<SavePickerSave>, ownSlots: List<String>, style: DateStyle, now: Long, zone: ZoneId = ZoneId.systemDefault()): Map<String, String> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun day(save: SavePickerSave): String {
        val at = Instant.ofEpochMilli(save.updatedAtMillis).atZone(zone)
        val date = at.toLocalDate()
        return when {
            !date.isBefore(today) -> SavePickerCopy.today
            date == today.minusDays(1) -> SavePickerCopy.yesterday
            date.year == today.year -> style.monthDay(at)
            else -> style.monthDayYear(at)
        }
    }
    // A Backup is named by its time like any other dated save; its chip says it is a Backup.
    val dated = saves.filter { it.backup || genericSlot(it.slot, ownSlots) }
    val days = dated.groupBy(::day)
    return saves.associate { save ->
        save.id to when {
            save !in dated -> SavePickerCopy.slot(save)
            else -> {
                val name = day(save)
                if ((days[name]?.size ?: 0) > 1) "$name, ${style.time(Instant.ofEpochMilli(save.updatedAtMillis).atZone(zone))}" else name
            }
        }
    }
}

/** True when a save's [name] already ends with its time, so the page does not say the date twice. */
fun saveNameSaysTime(name: String, millis: Long, style: DateStyle, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    name.endsWith(", " + style.time(Instant.ofEpochMilli(millis).atZone(zone)))

/** A slot to copy into, by name: its own, the newest save in it when it is generic, or an empty slot. */
fun destinationName(destination: SaveDestination, saves: List<SavePickerSave>, names: Map<String, String>, ownSlots: List<String>): String {
    if (!genericSlot(destination.slot, ownSlots)) return destination.slot
    val newest = saves.filter { !it.backup && it.slot == destination.slot }.maxByOrNull { it.updatedAtMillis }
    return newest?.let { names[it.id] } ?: SavePickerCopy.emptySlot
}

/**
 * The save a copy into [destination] keeps, as its confirmation names it: [name] (the slot's
 * name on the page, its day for a generic slot), [SavePickerCopy.currentSave] for a slot someone
 * named, or null when the slot is empty. A slot is one slot string across devices and emulators:
 * [destinations] lists it once, and RomM's copy writes the new head over the newest save in that
 * slot string, whichever device made it, so that newest save is the one kept.
 */
fun keptSave(destination: SaveDestination, saves: List<SavePickerSave>, name: String, ownSlots: List<String>): String? {
    if (saves.none { !it.backup && it.slot == destination.slot }) return null
    return if (genericSlot(destination.slot, ownSlots)) name else SavePickerCopy.currentSave
}

fun emulatorMismatch(emulator: String?, player: String?): Boolean = !emulator.isNullOrBlank() && !player.isNullOrBlank() &&
    emulator.substringBefore('.').lowercase() != player.substringBefore('.').lowercase()

/**
 * When a save was made, the one way save surfaces say it: "Today, 13:37", "Yesterday, 13:37",
 * "Nov 24, 13:37", with the year only once it is not this one. [inSentence] lowers Today and
 * Yesterday for the middle of a sentence: "Azahar saved here today, 13:37."
 */
fun saveWhen(millis: Long, now: Long, style: DateStyle = DateStyle(), zone: ZoneId = ZoneId.systemDefault(), inSentence: Boolean = false): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    val date = when {
        day == today -> SavePickerCopy.today
        day == today.minusDays(1) -> SavePickerCopy.yesterday
        day.year == today.year -> style.monthDay(at)
        else -> style.monthDayYear(at)
    }
    val said = if (inSentence && (day == today || day == today.minusDays(1))) date.lowercase(Locale.ROOT) else date
    return "$said, ${style.time(at)}"
}

/**
 * A save row's time, short enough to sit beside its slot: "Just now", "5m ago" and
 * "2h ago" today, then "Yesterday", then the date, with the year once it is not this
 * one. The top screen shows the focused save's full date and time.
 */
fun relativeSaveWhen(millis: Long, now: Long, style: DateStyle, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    if (day == today || day.isAfter(today)) {
        val seconds = ((now - millis).coerceAtLeast(0) / 1000)
        return when {
            seconds < 60 -> "Just now"
            seconds < 3600 -> "${seconds / 60}m ago"
            else -> "${seconds / 3600}h ago"
        }
    }
    return when {
        day == today.minusDays(1) -> "Yesterday"
        day.year == today.year -> style.monthDay(at)
        else -> style.monthDayYear(at)
    }
}

/**
 * The keys under the Saves page, for what has focus now. B is the header's own glyph,
 * as on Settings and Play activity, so it is not named again here. Nothing while the
 * page loads or works, and nothing under a confirmation, which shows its own buttons.
 */
fun savePickerHints(state: SavePickerState, faces: FaceMap): List<HintKey> {
    if (state.loading || state.busy || state.confirmation != null) return emptyList()
    val confirm = promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA
    // The card's own button carries A: Wi-Fi or Try again, or Set up saves.
    if (state.error || state.setupInCard || state.routeInCard || state.resumeStorageSyncInCard) return emptyList()
    if (state.copying != null) return if (state.destinations().isEmpty()) emptyList() else listOf(HintKey(confirm, SavePickerCopy.copy))
    // Picking a RomM save is what syncs the game again, so A says so rather than only Play.
    if (state.focused != null) return listOfNotNull(HintKey(confirm, if (state.showsResumeOnCard && state.copying == null) SavePickerCopy.playAndSync else SavePickerCopy.play),
        HintKey(actionFaces(faces).optionsGlyph, SavePickerCopy.copy).takeUnless { state.needsRommSaveChoice })
    if (state.needsRommSaveChoice) return if (state.canResumeStorageSync) listOf(HintKey(confirm, SavePickerCopy.resumeDeviceSave)) else emptyList()
    return when (state.health) {
        is SaveStatus.Problem, is SaveStatus.NotSyncing -> listOf(HintKey(confirm, Copy.setUp))
        is SaveStatus.Waiting -> listOf(HintKey(confirm, SavePickerCopy.syncNow))
        is SaveStatus.DeviceOnly -> (state.route?.action as? SaveRouteAction.UsePlayer)?.let { listOf(HintKey(confirm, SaveRouteCopy.use(it.choice.label))) }.orEmpty()
        else -> emptyList()
    }
}
