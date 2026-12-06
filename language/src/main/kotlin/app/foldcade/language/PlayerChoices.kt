package app.foldcade.language

/** A saved emulator, including a libretro core when one was chosen. Labels survive uninstall. */
data class PlayerChoice(val playerId: String, val core: String? = null, val label: String)

fun PlayerChoice.samePlayer(other: PlayerChoice): Boolean = playerId == other.playerId && core == other.core

/** The shell supplies installed options and the result of following the parent setting. */
data class PlayerChoiceRow(
    val options: List<PlayerChoice>,
    val selected: PlayerChoice? = null,
    val inherited: PlayerChoice? = null,
    val system: Boolean = false,
    val selectedUsable: Boolean = selected == null || options.any { it.samePlayer(selected) },
    val selectedIncompatible: Boolean = false,
    /** A hash-specific player can be pinned even when it is the only installed option. */
    val showSingleChoice: Boolean = false,
    val selectedUnverified: Boolean = false,
    /** Options whose emulator the catalog marks experimental, so a port made for the game reads apart. */
    val experimental: Set<String> = emptySet(),
) {
    val visible: Boolean get() = selected != null || options.size >= 2 ||
        (showSingleChoice && options.size == 1) || (!system && options.singleOrNull()?.let { it.playerId != inherited?.playerId ||
            (it.core != null && it.core != inherited.core) } == true)
    val missing: Boolean get() = selected != null && !selectedUsable
    val values: List<PlayerChoice?> get() = listOf(null) + options + listOfNotNull(selected?.takeIf { choice -> options.none { it.samePlayer(choice) } })

    fun value(): String = selected?.let { choice ->
        options.firstOrNull { it.samePlayer(choice) }?.label ?: when {
            missing && selectedIncompatible -> choice.label + PlayerChoiceCopy.unavailableEnd
            missing -> PlayerChoiceCopy.notInstalled(choice.label)
            selectedUnverified -> "${choice.label} · ${PlayerChoiceCopy.unverified}"
            else -> choice.label
        }
    } ?: PlayerChoiceCopy.inherited(system, inherited?.label)

    /** Keep Default distinct from an explicit choice when the whole value does not fit. */
    fun shortValue(): String? = when {
        selected != null || inherited == null -> null
        system -> inherited.label
        else -> PlayerChoiceCopy.default
    }

    fun step(direction: Int): PlayerChoice? {
        val values = values
        val index = values.indexOfFirst { value ->
            if (selected == null) value == null else value?.samePlayer(selected) == true
        }.coerceAtLeast(0)
        return values[Math.floorMod(index + direction, values.size)]
    }
}

/** The id a system's fallback notice carries, before the system's platform id. */
const val PLAYER_CHOICE_SYSTEM_NOTICE = "foldcade:player-choice:system:"

data class SystemPlayerChoice(val platformId: String, val label: String, val choice: PlayerChoiceRow)

object PlayerChoiceCopy {
    const val systems = "Systems"
    const val openWith = "Open with"
    const val playsThisGame = "Plays this game"
    const val otherEmulators = "Other emulators"
    const val otherApps = "Other apps"
    const val unverified = "Unverified"
    const val otherEmulatorsCaption = "Opens the emulator only. Games started there don’t use Foldcade save sync."
    const val sectionHint = "Jump sections"
    fun syncWarning(app: String?) = if (app == null) "Saves for this game won’t sync with the default setting."
        else "Saves for this game won’t sync while it opens in $app."
    const val noCompatiblePlayer = "No compatible player"
    const val noCompatiblePlayerBody = "Install a player that supports this game, then try again."
    const val automatic = "Automatic"
    const val default = "Default"
    fun inherited(system: Boolean, label: String?): String = when {
        label == null -> if (system) automatic else default
        system -> "Auto · $label"
        else -> "Default · $label"
    }
    /** What a choice that is gone ends with. A row too narrow for both shortens the name, never this. */
    const val notInstalledEnd = " · not installed"
    const val unavailableEnd = " · unavailable"
    fun notInstalled(label: String): String = "$label$notInstalledEnd"
    fun core(label: String): String = "$label (RetroArch)"
    fun opensWith(label: String) = "Opens with $label"
    fun opened(label: String): String = "Opened with $label"
    fun unavailable(choice: PlayerChoice, incompatible: Boolean = false): String = when {
        incompatible -> "${choice.label} can’t open this copy. Change the player under Open with in the game’s menu."
        choice.core == null -> "${choice.label} isn’t installed."
        else -> "RetroArch’s ${choice.label.removeSuffix(" (RetroArch)")} core isn’t installed."
    }
}
