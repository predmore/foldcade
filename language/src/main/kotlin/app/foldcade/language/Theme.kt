package app.foldcade.language

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Built-in OLED theme. A missing theme zip keeps these values. */
data class Theme(
    val background: Color,
    val surface: Color,
    val onBackground: Color,
    val muted: Color,
    val focus: Color,
    val iconRadius: Float,
    val artScale: Float,
    val font: FontFamily,
    val style: ThemeStyle = ThemeStyle(),
    val motion: MotionStyle = MotionStyle(style),
    /** The hero's title, dialog titles, the clock and the save-conflict game. [font] unless the pack has a display face. */
    val displayFont: FontFamily = font,
)

/**
 * A face that failed to load wears the inherited one. Afterglow's own failure,
 * and a pack with nothing to inherit, uses [FontFamily.SansSerif].
 */
fun fontOrInherited(loaded: FontFamily?, inherited: FontFamily?): FontFamily =
    loaded ?: inherited ?: FontFamily.SansSerif

fun builtInTheme(): Theme = Theme(
    background = Color(0xFF000000),
    surface = Color(0xFF1C1C20),
    onBackground = Color(0xFFF2F2F2),
    muted = Color(0xFF8A8A8A),
    focus = Color(0xFFFFFFFF),
    iconRadius = 0.12f,
    artScale = 0.92f,
    font = FontFamily.SansSerif,
)

fun cursorBrush(theme: Theme): Brush = SolidColor(theme.focus)

/** Host-owned type ramp, in sp, the same on both panels. */
object TypeRamp {
    val heroTitle: TextUnit = 28.sp
    val conflictGame: TextUnit = 40.sp
    val heroMeta: TextUnit = 18.sp
    val availability: TextUnit = 16.sp
    val gridLabel: TextUnit = 16.sp
    val dialogTitle: TextUnit = 20.sp
    val dialogBody: TextUnit = 16.sp
    val menuRow: TextUnit = 18.sp
    val sideRow: TextUnit = 18.sp
    val hint: TextUnit = 14.sp

    /** The command center's clock, the one large thing on that screen. */
    val clock: TextUnit = 64.sp
}

/** Host-owned layout. Motion lives on [Motion]. */
object Metrics {
    /** The grid shows four columns of three. More columns scroll in from the side, see [GridStrip]. */
    const val columns = 4
    const val rows = 3
    const val insetFraction = 0.04f
    const val gapFraction = 0.04f
    const val focusStrokePx = 3f
    const val heroInsetPx = 48f
    const val dialogInsetPx = 48f
    const val dialogBorderPx = 2f

    /** Corner of a filled card: an open island, a dialog, a settings group. */
    const val cardCornerDp = 28f
    const val heroArtFraction = 0.62f

    /** Space between the hint line and the top of a focus stroke, in px. */
    const val chromeClearancePx = 28f
}

object Copy {
    const val dolphinFiles = "Dolphin files"
    const val dolphinFolderCard = "Slot A needs a GCI Folder to sync. In Dolphin, open Settings › Config › GameCube and set GameCube Slot A Device to GCI Folder. Your old card keeps its saves, but games won’t see them in GCI Folder mode."
    const val downloadStopped = "Download stopped"
    const val usesBothScreens = "Both screens"
    /** The command center's button: the grid on that screen, to open a second app there. */
    const val openAnApp = "Open an app"
    const val progressInGameNative = "Progress lives in GameNative."
    const val addShortcutInGameNative = "Add a game’s shortcut in GameNative."
    const val progressInDroidDeck = "Progress lives in DroidDeck."
    const val steamInDroidDeck = "Steam on this device"
    const val addToHomeInDroidDeck = "Choose Add to home screen on a game in DroidDeck."
    const val theme = "Theme"
    const val icons = "Icons"
    const val matchTheme = "Match theme"
    const val background = "Background"
    const val motion = "Motion"
    const val ribbons = "Ribbons"
    const val embers = "Embers"
    const val motionStatic = "Static"
    const val motionOff = "Off"
    const val speedSlow = "Slow"
    const val speedSlower = "Slower"
    const val home = "Home"
    const val editHome = "Edit home"
    const val setAsHome = "Set as Home"
    const val androidSettings = "Android settings"
    const val defaultHomeApp = "Home app"
    const val bluetooth = "Bluetooth"
    const val battery = "Battery"
    const val builtIn = "Built-in"
    const val top = "Top"
    const val bottom = "Bottom"
    const val addFolder = "Add a folder"
    const val syncGames = "Sync games"
    const val syncing = "Syncing"
    /** Sync games' value once a sync has finished, and in the attention colour once RomM couldn't be reached. */
    const val synced = "Synced"
    const val rommUnreachable = "Can’t reach RomM"
    /** Settings › Library › Add's rows: the page is already called Add. */
    const val addFolderRow = "Folder"
    const val addRommRow = "RomM server"
    const val editRommConnection = "Edit connection"
    const val addRommServer = "Add a RomM server"
    const val signOut = "Sign out"
    const val signIn = "Sign in"
    /** RomM's connection, and its tile's line, while it waits for a sign-in. */
    const val signedOut = "Signed out"
    const val signOutRommTitle = "Sign out of RomM?"
    const val signOutRommBody = "Saves stop syncing, and RomM’s games leave Home."
    const val removeRommTitle = "Remove RomM?"
    const val removeRommBody = "Its games leave Home, and saves won’t sync until you add a server again."
    const val rommSignInNoticeTitle = "RomM: sign in to sync saves"
    const val rommSignInNoticeBody = "Saves wait on this device until you sign in."
    /** A restored place that waits for RomM, under its name on the top screen. */
    const val signInToBringBack = "Sign in to bring it back"
    const val remove = "Remove"
    /** The connect form's fields and its one button, named for what it does now. */
    const val server = "Server"
    const val tokenOptional = "Token (optional)"
    const val connect = "Connect"
    const val connecting = "Connecting…"
    const val pairWithPhone = "Pair with phone"
    const val waitingForPhone = "Waiting for phone…"
    const val signInRomm = "Sign in to RomM"
    const val steamGridDb = "SteamGridDB"
    const val addKey = "Add key"
    const val forgetKey = "Forget key"
    /** SteamGridDB's row reads what it holds; A adds a key or asks to forget it. */
    const val keySaved = "Saved"
    const val noKey = "Not set"
    /** Settings › Library: the switch for one computer's Moonlight games, on its page. */
    const val hostGames = "Games"
    /** An unpaired computer's page: its one row pairs it, and the line under its name says it isn't yet. */
    const val pairHost = "Pair"
    const val hostNotPaired = "Not paired"
    const val hostPaired = "Paired"

    /** Settings › Library's last tile, and the page it opens. */
    const val add = "Add"
    const val pairHostBody = "In Sunshine or Apollo on that computer, open the PIN page and type this code. Its games then appear here."
    /** The pairing card: its title names the computer, the code stands alone under it. */
    fun pairHostTitle(name: String) = "Pair with $name"
    const val pairHostWaiting = "Waiting for the computer…"
    const val forgetHost = "Forget"
    const val forgetHostBody = "Its games leave Home, except ones you pinned in Moonlight. Remove Foldcade from the computer’s client list too."
    const val pairWrongPinTitle = "That code didn’t match"
    const val pairWrongPinBody = "Choose Pair again for a new code."
    const val pairUnreachableBody = "Check that it’s on and on this network, then try again."
    const val pairRefusedBody = "It may be pairing another device. Try again in a few minutes."
    const val keepKey = "Keep key"
    const val forgetArtKeyTitle = "Forget the SteamGridDB key?"
    const val forgetArtKeyBody = "Foldcade stops finding art on SteamGridDB until you add a key again."
    const val apiKey = "API key"
    const val saveKey = "Save key"
    const val checkingKey = "Checking key…"
    const val artKeyHelp = "A free key finds art for PC, Moonlight and DroidDeck games, and anything the other sources miss. It stays on this device."
    const val artKeyRefused = "SteamGridDB didn’t accept this key."
    const val artKeyUnreachable = "Couldn’t reach SteamGridDB. Try again in a moment."
    const val rommTokenHelp = "Foldcade keeps a token, never your password."
    /** Beside the pairing code: scan it, or type the address on any phone. */
    const val rommPairScan = "Scan with your phone, or open"
    const val rommPairNeedsServer = "Type your server’s address to get a code."
    const val rommGettingCode = "Getting a code…"
    /** The address can't be used, as http:// off the home network: no code is on its way. */
    const val rommFixAddress = "Fix the address to get a code."
    /** The address has no http(s):// yet, so nothing is asked for. */
    const val rommAddressScheme = "Start it with https:// to get a code."
    /** A name or password typed into the address: Foldcade never sends one there. */
    const val rommAddressCredentials = "Take the name and password out of the address to get a code."
    const val rommPairAgain = "Pair with phone for a new code, or paste a token."
    const val rommCheckAddress = "Check the address and try again, or paste a token."
    const val rommCodeExpired = "That code expired."
    const val rommCodeDenied = "RomM declined that code."
    const val rommCodeUnavailable = "Couldn’t get a code from RomM."
    const val signInAgainTitle = "Sign in again"
    const val signInAgainBody = "Foldcade couldn’t read your RomM sign-in."
    const val useAsHome = "Use as Home"
    const val notNow = "Not now"
    const val allowUsage = "Allow"
    const val usageAccessTitle = "Count time outside Foldcade?"
    const val usageAccessBody = "Usage access lets Foldcade see when a game is open, including from Recents or another launcher. Without it, play time only follows launches from here, so it stays approximate."
    const val approximatePlay = "Approximate"
    const val playTime = "Play time"
    const val playTimeEverywhere = "All games"
    const val playTimeHere = "Foldcade only"
    const val sort = "Sort"

    const val sortRecent = "Recent"
    const val sortListed = "A–Z"
    const val sortCustom = "Custom"
    const val sortMostPlayed = "Most played"
    const val continueGrant = "Continue"
    const val ok = "OK"
    const val folderGrantTitle = "Choose a folder"
    const val folderGrantBody = "Pick your games folder, like roms, then tap Use this folder."
    fun emptyFolderTitle(name: String) = "No games in $name"
    const val emptyFolderBody = "Games go in folders named for their system, like snes or psx, and show up by themselves. Or add the folder that already holds them."
    const val folderGrantFailed = "That folder couldn’t be kept. Choose it again."
    const val wifi = "Wi-Fi"
    const val cellular = "Cellular"
    const val offline = "Offline"
    const val homePromptTitle = "Use Foldcade as Home?"
    const val homePromptBody = "Then the Home button always brings you back here."
    const val noLibrary = "No library yet"
    const val libraryUnreachable = "Couldn’t reach the library"
    const val downloadFailed = "Couldn’t download"
    const val downloadFailedBody = "Check that your RomM server is reachable, then try again."
    const val deleteFailed = "Couldn’t delete"
    const val deleteFailedBody = "The download is still on this device. Try again."
    const val saveNotPlaced = "Couldn’t load the save for"
    const val saveNotPlacedBody = "The game didn’t start, so it won’t play from an old save. Check the player’s save folder, then try again."
    fun edenSaveNeedsUser(name: String) = "Open $name once so it sets up its user, then come back and start the game again. Your RomM save hasn’t been loaded."
    const val saveUnresolved = "Foldcade couldn’t find where this game’s save goes on this device, or couldn’t check RomM. The game didn’t start. Your RomM save is safe."
    const val tryAgain = "Try again"
    const val noPlatforms = "This library has no platforms"
    const val noGames = "No games"
    const val loading = "Loading"
    const val buttonLabels = "Button labels"
    const val pressConfirm = "Press Confirm"
    const val setUp = "Set up"
    const val buttonCalibrationHelp = "Press the face button you want for Confirm. Start cancels."
    const val confirm = "Confirm"
    const val back = "Back"
    fun missingPlayerTitle(player: String) = "$player isn’t installed"
    const val missingPlayerBody = "Foldcade can’t start this game without it."
    /** With its download page known: Get opens it. */
    const val missingPlayerGetBody = "Get it, then start the game again."
    /** Under the missing player's dialog: another player is installed that plays this game when chosen, never by default. */
    fun installedChoice(player: String, openWith: String) = "$player is installed. Choose it for this game in $openWith."
    /** "Get Azahar": the missing player's own download page. */
    const val getPlayer = "Get"
    /** Before a launch, start it without what the dialog offered. */
    const val playAnyway = "Play anyway"
    /** Starts a held launch when starting it is the dialog's point, as a note whose steps happen in a game. */
    const val play = "Play"
    /** What Back does on a dialog that only closes. */
    const val close = "Close"
    fun closeRunningTitle(game: String) = "Close $game?"
    const val closePlayerTitle = "Close the other game?"
    const val closePlayerBody = "The game you picked uses both screens, so this one has to close first."
    const val closeIt = "Close it"
    const val saveFolderTitle = "Save folder"
    const val saveFolderBody = "Choose where your emulator keeps its saves."
    /** The same ask before a game whose saves sync with its server. */
    const val saveFolderSyncBody = "Choose your emulator’s save folder so its saves reach RomM."
    const val playWithoutSyncing = "Play anyway"
    const val savesNotSyncing = "Saves not syncing"
    const val savesWaiting = "Saves waiting to upload"
    const val savesDeviceOnly = "Saves only on this device"
    const val notSyncing = "Not syncing"
    /** A one-time setup still to do, beside the saves row that says Not syncing for it. */
    const val notDone = "Not done"
    fun savesNotSyncingTitle(player: String) = "$player saves aren’t syncing"
    const val savesFoundTitle = "Saves found"

    /**
     * Each emulator Foldcade just found a folder for, with where: `Azahar · saves/Azahar`. A folder
     * that is the emulator's own files reads by the emulator's name alone, never `Dolphin · Dolphin`.
     */
    fun savesFoundBody(found: List<Pair<String, String>>) =
        found.joinToString(", ") { (name, path) -> if (path == name) name else "$name · $path" }
    fun savesNotSyncingEmulatorsBody(count: Int) = "$count apps need setup."
    const val savesNotSyncingBody = "Set up to keep them on RomM."
    fun syncSavesTitle(player: String) = "Sync $player saves?"
    /** One sentence for why, then the picker's own words for what to tap ([saveFolderOpensThere]). */
    fun syncSavesBody(player: String) = "Choose $player’s save folder so this game’s saves reach RomM."
    /** The same ask for a player that cannot start a game without its folder. Not now only closes. */
    const val saveFolderNeededBody = "This emulator needs its folder to start games and sync saves."
    /** The ask for a named player's folder, when the picker opens at it. */
    const val saveFolderOpensThere = SaveSetupCopy.useThisFolder
    /** Settings › an emulator's save folder row, and its values. Its page already names the emulator. */
    const val saveFolder = "Save folder"
    const val playerSavesSet = "Set"
    const val choose = "Choose"
    const val biosFolder = "BIOS folder"
    const val playerSavesUnset = "Choose folder"
    const val missingFileBody = "This game has no file Foldcade can hand to the player."
    const val noSharedPathTitle = "can’t open this file"
    const val noSharedPathBody = "It opens games from this device’s storage. Add the game from a folder there, or download it again."
    const val retroArchCoresTitle = "Show RetroArch’s cores"
    const val retroArchCoresBody = "Foldcade gets missing cores for you. Next, tap Use this folder, then Allow."
    fun gettingCore(name: String) = "Getting $name…"
    fun coreDownloadFailed(name: String) = "Couldn’t get $name"
    const val coreDownloadFailedBody = "Try again, or get it in RetroArch › Online Updater."
    const val retroArchStorageTitle = "RetroArch can’t read games yet"
    const val retroArchStorageBody = "Allow RetroArch to read files in Android’s app settings. Come back here and your game carries on."
    const val allowFiles = "Allow file access"
    const val retroArchStoreBuildBody = "RetroArch from Google Play can’t open games from other apps. Install it from retroarch.com or F-Droid."
    const val openRetroArch = "Open RetroArch"
    /** Opens the player named on a dialog, such as Open DuckStation. */
    const val openPlayer = "Open"
    const val hostedSavesSet = "Syncing"
    const val hostedSavesUnset = "Set up"
    /** The row under a player's folder, on its page. */
    const val memoryCard = "Memory card"
    const val saveSyncReady = "Ready"
    /** A saves row waiting on the player's own setup, which its Setup row asks for. */
    const val afterSetup = "After setup"
    /** The row under a player's folder for one-time setup, on its page. */
    const val setup = "Setup"
    /** The dialog for that setup: "Set up aPS3e". */
    const val playerSetupTitle = "Set up"
    /** Over a player's note before its first game from Foldcade. */
    fun firstPlayTitle(playerName: String) = "Before your first $playerName game"
    /** Over the note when the player lacks All files access, see [gameFolderAccessDialog]. */
    fun gameFolderAccessTitle(playerName: String) = "$playerName needs All files access"
    fun gameFolderAccessBody(playerName: String) =
        "With it, $playerName opens games straight from Foldcade, so game folders and games set to Banana Native can start. Without it, those may not start."
    /** A player's memory cards or other saves, synced through a folder Foldcade hosts. */
    const val hostedSavesTitle = "Sync"
    const val retroArchWrongFolder = "That folder has no cores. Choose RetroArch’s top folder, the one that holds cores, then Use this folder."
    /** On RetroArch's page. */
    const val retroArchCores = "Cores"
    fun edenWrongFolderTitle(name: String) = "That isn’t $name’s folder"
    const val edenWrongFolderBody = "Tap Use this folder as soon as the picker opens."
    fun edenRestartTitle(name: String) = "Restart $name once"
    /** A line, then one numbered step a line, which a dialog shows as a list. */
    fun edenRestartBody(name: String) = listOf(
        "$name reads new Switch files only when it starts.",
        "1. Tap Force stop, then OK.",
        "2. Press B to come back.",
        "3. Start the game again.",
    ).joinToString("\n")
    /** On Eden's page. */
    const val edenKeys = "Saves, keys & firmware"
    /** The tiles of RetroArch and Eden when no player with a save folder names them. */
    const val retroArch = "RetroArch"
    const val eden = "Eden"
    const val edenUserSteps = "Make a user profile, then come back."
    const val edenFromRomm = "From RomM"
    const val cores = "cores"
    const val oneCore = "1 core"
    const val savesKeptTitle = "Both saves were kept"
    const val savesKeptBody = "This game used the copy from the server. The other copy was archived."
    const val saveConflictTitle = "Two saves"
    const val saveConflictBody = "Both copies are kept. Choose which one this game plays."
    /** Over the choice's showcase half: the screen its cards are on, [controls], as the layout puts them. */
    fun saveConflictTop(controls: HostScreen) =
        if (controls == HostScreen.Top) "Choose a save on the top screen." else "Choose a save on the bottom screen."
    /** Under each copy: the game plays it from now on. The other copy is still kept. */
    const val keepThisOne = "Play this one"
    /** Neither copy moves, and Foldcade asks again only once a save changes. */
    const val keepBoth = "Leave as is"
    /** On the copy saved later. */
    const val newerSave = "Newer"
    const val decideLater = "Decide later"
    const val savesKeptMore = "More than one game did this."
    const val offlineSaveTitle = "Played the save on this device"
    const val offlineSaveBody = "It will upload when the server is reachable."
    const val themeWentBackTitle = "A theme update was undone"
    const val themeWentBackBody = "Foldcade stopped twice while it was in use, so the version before it is back."
    const val themeTakenOutTitle = "A theme was taken out"
    const val themeTakenOutBody = "Foldcade stopped twice while it was in use, so it was removed."
    const val downloading = "Downloading"
    const val findingGame = "Finding your game…"
    const val yourGame = "Your game"
    const val cancelLaunch = "Cancel"
    const val preparingOnServer = "Warming up on RomM…"
    const val retryingConnection = "Catching the connection…"
    const val findingChip = "Finding"
    const val preparingChip = "Preparing"
    const val retryingChip = "Retrying"
    const val gameUnavailable = "Can’t reach this game"
    const val gameUnavailableBody = "RomM couldn’t load this game. Check the server connection and that the game is still in its library."
    const val noInternet = "No internet"
    const val noInternetGameBody = "Join Wi-Fi to play this game."
    const val gettingFirmware = "Getting firmware"
    const val checkingDownload = "Checking"
    const val syncingSaves = "Syncing saves"
    const val restoringSave = "Bringing your save back…"
    const val savesSynced = "Saves synced"
    const val savesKeptBoth = "Kept both saves"
    const val savesSyncLater = "Saves will sync later"
    const val savesNotSynced = "Saves didn’t sync"
    /** The game is still open in its player, behind Home. A brings it back. */
    const val paused = "Paused"
    const val notOnDevice = "Not on this device"
    const val onDevice = "On this device"
    const val inFolder = "In this folder"
    const val androidGames = "Android Games"
    const val apps = "Apps"
    const val hiddenApps = "Hidden"
    /** The Edit home row that opens the Hidden grid. */
    const val hiddenAppsRow = "Hidden"
    const val noHiddenApps = "Nothing hidden"
    /** Edit home's row, and the view it opens: every folder Foldcade makes, on Home or off it. */
    const val folders = "Folders"
    const val noFolders = "No folders yet"
    /** A Foldcade folder's switch, in its Y menu: its tile is on Home. */
    const val onHome = "On Home"
    /** What Undo says once a folder came off Home. It keeps its games, and Folders brings it back. */
    const val offHome = "Off Home"
    const val pin = "Pin"
    const val unpin = "Unpin"
    const val moveToGames = "Move to Android Games"
    /** The folder's own name, as its tile says it, beside Move to Android Games (review-C 86). */
    const val moveToApps = "Move to Apps"
    const val hideApp = "Hide"
    const val showApp = "Show"
    const val addNewGames = "New games on Home"
    /** A switch's value, for readers and labels: New games on Home, Game art. */
    const val on = "On"
    const val off = "Off"
    const val artwork = "Game art"
    const val move = "Move"
    /** Closes the gaps on the board on screen. */
    const val tidy = "Tidy"
    const val tidied = "Tidied"
    const val rename = "Rename"
    const val icon = "Icon"
    const val newCollection = "New collection"
    /** A new collection's name, before a number: Collection 1. */
    const val collection = "Collection"
    const val recentlyPlayed = "Recently played"
    /** An open collection with nothing in it, and the way to fill it. */
    const val noGamesYet = "No games yet"
    const val addGamesHowBefore = "Press"
    const val addGamesHowAfter = "on any game, then Add to."
    const val addGames = "Add games"
    const val undo = "Undo"
    const val hidden = "Hidden"
    const val unpinned = "Unpinned"
    const val removed = "Removed"
    const val hold = "Hold"
    const val deleteShortcut = "Delete shortcut"
    const val deleteDownload = "Delete download"
    const val restart = "Restart"
    const val closeGame = "Close"
    const val closeGameTitle = "Close the game?"
    const val closeGameBody = "Anything not saved is lost."

    /** The confirmation names the first two apps, then counts the rest. */
    fun companionCloseLine(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> "${names[0]} closes too."
        2 -> "${names[0]} and ${names[1]} close too."
        else -> "${names[0]}, ${names[1]} and ${names.size - 2} more close too."
    }

    const val playOnBottom = "Play on bottom"
    const val playOnTop = "Play on top"
    const val hintClose = "Close"
    const val restartTitle = "Restart the game?"
    const val restartBody = "It closes where you left it. Anything not saved is lost."
    fun resumeGameTitle(player: String?) = if (player == null) "Resume the game?" else "Resume in $player?"
    fun resumeGameBody(player: String?) = "Foldcade can’t tell if your game is still open. If ${player ?: "the player"} shows its menu, come back and use Y › Restart."
    fun resumeGameWarning(player: String?) = "If ${player ?: "the player"} shows its menu, return to Foldcade and use Y › Restart."
    const val resumeGameClosed = "The game closed. Return to Foldcade and press A to play."
    const val addTo = "Add to"
    const val letterJump = "Letter"
    const val screenJump = "Screen"
    const val hintDrop = "Drop"
    /** A held game over a group that does not have it yet. */
    const val hintAdd = "Add"
    /** A held pin over a group the game is already in. */
    const val hintPutBack = "Put back"
    /** A held game over the Home target above a group's grid. */
    const val hintTakeOut = "Take out"
    const val hintCancel = "Cancel"
    const val hintChoose = "Choose"
    const val hintTurnOn = "Turn on"
    const val hintTurnOff = "Turn off"
    const val hintColor = "Color"
    const val hintOptions = "Options"
    /** R3's word under the grid: it opens the focused game's summary on the hero. */
    const val hintInfo = "Info"
    /** Under Y's menu while Open with is focused on a game still open: the choice waits for its next start. */
    const val nextLaunch = "Next launch"
    const val collectionIcon = "Collection icon"
    const val hintTop = "Top"
    const val hintPlay = "Play"
    const val hintOpen = "Open"
    const val hintResume = "Resume"
    const val hintBottom = "Bottom"
    const val onHomeMark = "On home"
    const val stillInAll = "Still in All"
}

/** Which face actions the hint row should show. Glyphs come from [FaceMap], not from these flags. */
data class HintActions(val confirm: Boolean, val back: Boolean)

fun hintLine(activateDoesSomething: Boolean, backDoesSomething: Boolean): HintActions? {
    if (!activateDoesSomething && !backDoesSomething) return null
    return HintActions(confirm = activateDoesSomething, back = backDoesSomething)
}

enum class HintPlace {
    RootGrid,
    InsidePlatform,
    Menu,
    Dialog,
    Connect,
}

fun monogram(title: String): String {
    val char = title.firstOrNull { it.isLetterOrDigit() } ?: return ""
    return char.uppercaseChar().toString()
}

/**
 * Moving and choosing on a grid need no prompt, so the root grid has none and
 * a grid inside a folder shows Back only.
 */
fun hintFor(place: HintPlace): HintActions? = when (place) {
    HintPlace.RootGrid -> null
    HintPlace.InsidePlatform -> hintLine(activateDoesSomething = false, backDoesSomething = true)
    // A on a connect field raises the keyboard, and on Save it saves.
    HintPlace.Menu,
    HintPlace.Dialog,
    HintPlace.Connect,
    -> hintLine(activateDoesSomething = true, backDoesSomething = true)
}

/**
 * What A does to the focused tile when it is not a choice of screens: a game
 * that takes both screens plays, one still open in its player resumes, and a
 * folder, a collection, or a place such as All games opens.
 */
enum class PlayKey {
    None,
    Play,
    Top,
    Resume,
    Open,
}

/** One glyph and one word in the hint row. */
data class HintKey(val key: PromptKey, val label: String)

/**
 * The keys a grid lists under it. Editing home and the All library use keys
 * that are not obvious, so those modes name them. Anything else follows [actions].
 */
fun gridHints(
    actions: HintActions?,
    homeKeys: HomeKeys,
    faceMap: FaceMap,
    screens: Boolean = false,
    options: Boolean = false,
    drop: HoldDrop = HoldDrop.Place,
    play: PlayKey = PlayKey.None,
    close: Boolean = play == PlayKey.Resume,
    /** The screen A opens a game on. X names the other one. */
    playOn: HostScreen = HostScreen.Top,
    islandFocused: Boolean = false,
): List<HintKey> {
    val confirm = promptKeyOf(faceMap.confirmKey) ?: PromptKey.FaceA
    val back = promptKeyOf(faceMap.backKey) ?: PromptKey.FaceB
    val roles = actionFaces(faceMap)
    // A one-screen game opens on the Play on screen with confirm and on the other with the free face button, X unless calibration took it.
    // A game that takes both screens says Play, so confirm is named on every game; one still open says Resume.
    val launch = when {
        islandFocused -> listOf(HintKey(confirm, Copy.hintOpen))
        play == PlayKey.Resume -> listOfNotNull(HintKey(confirm, Copy.hintResume), HintKey(roles.bottomGlyph, Copy.hintClose).takeIf { close })
        screens -> screenHints(confirm, roles.bottomGlyph, playOn)
        play == PlayKey.Top -> listOf(HintKey(confirm, Copy.hintTop))
        play == PlayKey.Play -> listOf(HintKey(confirm, Copy.hintPlay))
        play == PlayKey.Open -> listOf(HintKey(confirm, Copy.hintOpen))
        else -> emptyList()
    }
    // The options button names its menu only when the focused tile has one.
    val menu = if (options && !islandFocused) listOf(HintKey(roles.optionsGlyph, Copy.hintOptions)) else emptyList()
    return when (homeKeys) {
        // The options button drops too, unnamed: the thumb that lifted the tile is already on it.
        HomeKeys.Selecting -> listOf(HintKey(confirm, SelectionCopy.check), HintKey(roles.optionsGlyph, SelectionCopy.actions), HintKey(back, SelectionCopy.done))
        HomeKeys.Moving -> listOf(
            HintKey(confirm, dropLabel(drop)),
            HintKey(back, Copy.hintCancel),
        )
        // B puts the old look back, so it reads as Cancel.
        HomeKeys.PickingIcon -> listOf(
            HintKey(confirm, Copy.hintChoose),
            HintKey(PromptKey.L1, ""),
            HintKey(PromptKey.R1, Copy.hintColor),
            HintKey(back, Copy.hintCancel),
        )
        // A types the key under the ring, which needs no word. Erase, Space, Shift and Done
        // wear their buttons on their keys, so only the caret and Cancel are named here.
        HomeKeys.Typing -> listOf(
            HintKey(PromptKey.L1, ""),
            HintKey(PromptKey.R1, KeyboardCopy.caret),
            HintKey(back, Copy.hintCancel),
        )
        // The shell names Find's own keys, which depend on what has been typed.
        HomeKeys.Finding -> findKeyboardHints(faceMap, typed = false)
        HomeKeys.FindResults -> findResultHints(faceMap, screens, options, playOn = playOn)
        HomeKeys.ChoosingArt -> artPickerHints(faceMap)
        HomeKeys.AllLibrary -> launch + menu + HintKey(back, Copy.back)
        HomeKeys.Idle -> buildList {
            if (launch.isNotEmpty()) {
                addAll(launch)
            } else if (actions?.confirm == true) {
                add(HintKey(confirm, Copy.confirm))
            }
            addAll(menu)
            if (actions?.back == true) add(HintKey(back, Copy.back))
        }
    }
}

/** What A says while a tile is held. */
fun dropLabel(drop: HoldDrop): String = when (drop) {
    HoldDrop.Place -> Copy.hintDrop
    HoldDrop.Add -> Copy.hintAdd
    HoldDrop.PutBack -> Copy.hintPutBack
    HoldDrop.TakeOut -> Copy.hintTakeOut
}

/**
 * R3 joins the grid's keys, last and only while the row has room, when the focused game has a
 * summary for the hero to open. With none it says nothing, so the row stays as it was.
 */
fun withInfoHint(keys: List<HintKey>, summary: Boolean): List<HintKey> =
    if (summary && keys.size <= INFO_HINT_ROOM) keys + HintKey(PromptKey.R3, Copy.hintInfo) else keys

/** How many hints may already be in the row for R3's Info to join it: the root grid's A, X, Y and Find. */
private const val INFO_HINT_ROOM = 4

/**
 * A word in front of the hint row for the focused menu row, or null. Open with on a game still
 * open in its player changes the emulator for its next start, not the run that is paused.
 */
fun panelNote(model: PickerModel): String? {
    val panel = model.panel ?: return null
    if (model.dialog != null) return null
    val row = panelRows(panel, model).getOrNull(panel.index)
    val forNextStart = row == Row.OpenWith || row == Row.ChooseVersion || row == Row.Dlc || row is Row.VersionFile || row is Row.DlcFile
    return if (forNextStart && model.tileActions?.restart == true) Copy.nextLaunch else null
}

fun triggerHints(letters: Boolean): List<HintKey> = listOf(
    HintKey(PromptKey.L2, ""),
    HintKey(PromptKey.R2, if (letters) Copy.letterJump else Copy.screenJump),
)
