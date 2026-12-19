package app.foldcade

import android.content.SharedPreferences
import android.util.Log
import app.foldcade.language.FALLBACK_THEME_ID
import app.foldcade.language.BackgroundMotion
import app.foldcade.language.MotionSpeed
import app.foldcade.language.decodeSameGames
import app.foldcade.language.homeGameId
import app.foldcade.language.encodeSameGames
import app.foldcade.language.savedBeforeCollections
import app.foldcade.language.HomeMusicSetting
import app.foldcade.language.PromptKey
import app.foldcade.language.ScreenLayout
import app.foldcade.plugins.droiddeck.DroidDeckGame
import app.foldcade.plugins.droiddeck.droidDeckGame
import app.foldcade.plugins.moonlight.MoonlightApp
import app.foldcade.plugins.moonlight.moonlightApp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Files were added to [packageName] while the device boot count was [bootCount]. */
data class EdenRestartPending(val packageName: String, val bootCount: Int)

class SessionStore(private val prefs: SharedPreferences) : SaveMarks {
    var session by mutableStateOf(load())
        private set

    init {
        // The Moonlight import sheet and its source switch are gone. Every pin is on Home.
        if (RETIRED_MOONLIGHT_KEYS.any(prefs::contains)) {
            prefs.edit().apply { RETIRED_MOONLIGHT_KEYS.forEach { remove(it) } }.apply()
        }
        // Declining save sync is a choice for one launch, never a saved preference.
        val retiredSaveOffers = prefs.all.keys.filter {
            it.startsWith("player_save_folder_skipped:") || it.startsWith("player_hosted_saves_skipped:")
        }
        if (retiredSaveOffers.isNotEmpty()) {
            prefs.edit().apply { retiredSaveOffers.forEach { remove(it) } }.apply()
        }
        forgetRetiredRecomps()
        // Night Route became the default track. Lanternlight was the only track before, and
        // changing the volume saved it, so a stored Lanternlight was never a choice. Move it once.
        // setMusic marks every later save, so picking Lanternlight from now on stays.
        if (!prefs.getBoolean(KEY_MUSIC_DEFAULT_MOVED, false) &&
            prefs.getString(KEY_MUSIC_TRACK, null) == FORMER_DEFAULT_TRACK
        ) {
            prefs.edit().remove(KEY_MUSIC_TRACK).putBoolean(KEY_MUSIC_DEFAULT_MOVED, true).apply()
        }
    }

    /** Fired after [session] changes. Home music watches games entering and leaving either screen. */
    var afterSessionChanged: (() -> Unit)? = null

    fun update(block: (Session) -> Session) {
        val next = block(session)
        if (next == session) return
        session = next
        save(next)
        afterSessionChanged?.invoke()
    }

    private fun load(): Session {
        // Main screen ‹Bottom› gave the default display's panel the grid, and A opened games
        // beside it. Layout and Play on say that now, and the default display is the top again.
        if (!prefs.contains(KEY_SCREEN_LAYOUT) && !prefs.getBoolean(KEY_PRIMARY_TOP, true)) {
            prefs.edit()
                .putString(KEY_SCREEN_LAYOUT, ScreenLayout.ShowcaseBottom.id)
                .putString(KEY_PLAY_ON, PLAY_ON_BOTTOM)
                .putBoolean(KEY_PRIMARY_TOP, true)
                .apply()
        }
        return Session(
            defaultDisplayIsTop = prefs.getBoolean(KEY_PRIMARY_TOP, true),
            layout = ScreenLayout.fromId(prefs.getString(KEY_SCREEN_LAYOUT, null)),
            playOn = if (prefs.getString(KEY_PLAY_ON, null) == PLAY_ON_BOTTOM) Panel.Bottom else Panel.Top,
        )
    }

    private fun save(session: Session) {
        prefs.edit()
            .putBoolean(KEY_PRIMARY_TOP, session.defaultDisplayIsTop)
            .putString(KEY_SCREEN_LAYOUT, session.layout.id)
            .putString(KEY_PLAY_ON, if (session.playOn == Panel.Bottom) PLAY_ON_BOTTOM else PLAY_ON_TOP)
            // The launch button picks the screen now; per-game and per-platform choices are gone.
            .remove(KEY_GAME_SCREENS)
            .remove(KEY_PLATFORM_SCREENS)
            .apply()
    }

    fun automaticUpdates(): Boolean = prefs.getBoolean("automatic_updates", true)
    fun recompAutoUpdate(packageName: String): Boolean = prefs.getBoolean(RECOMP_AUTO_UPDATE_PREFIX + packageName, false)
    fun setRecompAutoUpdate(packageName: String, on: Boolean) {
        prefs.edit().putBoolean(RECOMP_AUTO_UPDATE_PREFIX + packageName, on).apply()
    }

    fun includePrereleases(): Boolean = prefs.getBoolean("include_prereleases", false)
    fun setAutomaticUpdates(on: Boolean) { prefs.edit().putBoolean("automatic_updates", on).apply() }
    fun setIncludePrereleases(on: Boolean) { prefs.edit().putBoolean("include_prereleases", on).apply() }

    /** A self update kills this process, so finish every earlier apply before committing its session. */
    fun flush() { check(prefs.edit().commit()) { "Settings could not be flushed" } }

    fun homePromptSettled(): Boolean = prefs.getBoolean(KEY_HOME_PROMPTED, false)

    fun setHomePromptSettled() {
        prefs.edit().putBoolean(KEY_HOME_PROMPTED, true).apply()
    }

    /**
     * Every folder the library reads, in the order they were added. One URI per
     * line, so a single folder saved before this list reads back as itself.
     */
    fun folderTrees(): List<String> =
        prefs.getString(KEY_FOLDER, null).orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun addFolderTree(uri: String) {
        saveFolderTrees((folderTrees() + uri).distinct())
    }

    fun removeFolderTree(uri: String) {
        saveFolderTrees(folderTrees() - uri)
        reportRestoreFolders(setOf(uri))
        updateRestoreHolds { it.reported(setOf("folder:$uri")) }
    }

    private fun saveFolderTrees(trees: List<String>) {
        prefs.edit().putString(KEY_FOLDER, trees.joinToString("\n")).apply()
    }

    /**
     * The ROM folders Foldcade found by itself, as document ids such as `primary:ROMs`.
     * Separate from [folderTrees]: the player picked those, and they are never replaced.
     */
    fun foundRoots(): List<String> = idLines(prefs, KEY_FOUND_ROOTS)

    fun setFoundRoots(ids: List<String>) {
        prefs.edit().putString(KEY_FOUND_ROOTS, ids.distinct().joinToString("\n")).apply()
    }

    /** Found folders the player removed. They never come back by themselves. */
    fun removedRoots(): Set<String> = idLines(prefs, KEY_REMOVED_ROOTS).toSet()

    /** Stops reading a found folder for good, or a picked folder's place for finding. */
    fun removeRoot(id: String) {
        prefs.edit()
            .putString(KEY_REMOVED_ROOTS, (idLines(prefs, KEY_REMOVED_ROOTS) + id).distinct().joinToString("\n"))
            .putString(KEY_FOUND_ROOTS, (foundRoots() - id).joinToString("\n"))
            .apply()
    }

    /** Found folders whose games R1 already announced. */
    fun announcedRoots(): Set<String> = idLines(prefs, KEY_ANNOUNCED_ROOTS).toSet()

    fun setAnnouncedRoots(ids: Set<String>) {
        prefs.edit().putString(KEY_ANNOUNCED_ROOTS, ids.sorted().joinToString("\n")).apply()
    }

    /** The one-time offer to let Foldcade read the ROM folders it saw was answered. */
    fun findGamesOffered(): Boolean = prefs.getBoolean(KEY_FIND_GAMES_OFFERED, false)

    /** The first run asked where the games are, or found the player already had a source. */
    fun addGamesAsked(): Boolean = prefs.getBoolean(KEY_ADD_GAMES_ASKED, false)

    fun setAddGamesAsked() {
        if (!addGamesAsked()) prefs.edit().putBoolean(KEY_ADD_GAMES_ASKED, true).apply()
    }

    fun setFindGamesOffered() {
        prefs.edit().putBoolean(KEY_FIND_GAMES_OFFERED, true).apply()
    }


    fun folderGrantPending(): Boolean = !prefs.getBoolean(KEY_FOLDER_EXPLAINED, false)

    fun setFolderGrantExplained() {
        prefs.edit().putBoolean(KEY_FOLDER_EXPLAINED, true).apply()
    }

    fun rommOrigin(): String? = prefs.getString(KEY_ROMM_ORIGIN, null)?.takeIf { it.isNotBlank() }

    fun setRommOrigin(origin: String) {
        prefs.edit().putString(KEY_ROMM_ORIGIN, origin).apply()
    }

    fun clearRommOrigin() {
        synchronized(prefs) {
            prefs.edit().remove(KEY_ROMM_ORIGIN).putString("restore_holds", restoreHolds().reported(setOf("romm")).encode()).apply()
        }
    }

    fun restoreRommNeedsSignIn(): Boolean = prefs.getBoolean("restore_romm_sign_in", false)

    fun clearRestoreRommSignIn() {
        check(prefs.edit().remove("restore_romm_sign_in").commit())
    }

    fun restoreHolds(): app.foldcade.language.RestoreHolds =
        app.foldcade.language.RestoreHolds.decode(prefs.getString("restore_holds", null))

    fun saveRestoreHolds(holds: app.foldcade.language.RestoreHolds) {
        updateRestoreHolds { holds }
    }

    fun updateRestoreHolds(change: (app.foldcade.language.RestoreHolds) -> app.foldcade.language.RestoreHolds): app.foldcade.language.RestoreHolds = synchronized(prefs) {
        val before = restoreHolds()
        val next = change(before)
        if (next != before) prefs.edit().putString("restore_holds", next.encode()).apply()
        next
    }

    internal fun restoreFolders(): List<app.foldcade.host.backup.BackupFolder> =
        decodeBackupFolders(prefs.getString("restore_folders", null))

    internal fun reportRestoreFolders(trees: Set<String>) {
        val before = restoreFolders()
        val left = before.filter { it.uri !in trees }
        if (left == before) return
        prefs.edit().putString("restore_folders", encodeBackupFolders(left)).apply()
    }

    fun musicEnabled(): Boolean = prefs.getBoolean(KEY_MUSIC_ENABLED, true)

    fun musicVolume(): Float =
        safeMusicVolume(prefs.getFloat(KEY_MUSIC_VOLUME, HomeMusicSetting.DEFAULT_VOLUME))

    fun musicTrackId(): String =
        prefs.getString(KEY_MUSIC_TRACK, HomeMusicSetting.DEFAULT_TRACK_ID)
            ?.trim()
            ?.ifEmpty { HomeMusicSetting.DEFAULT_TRACK_ID }
            ?: HomeMusicSetting.DEFAULT_TRACK_ID

    fun usagePromptOffered(): Boolean = prefs.getBoolean(KEY_USAGE_PROMPTED, false)

    fun setUsagePromptOffered() {
        prefs.edit().putBoolean(KEY_USAGE_PROMPTED, true).apply()
    }

    fun playerSaveFolder(playerId: String): String? =
        prefs.getString(saveFolderKey(playerId), null)?.takeIf { it.isNotBlank() }

    fun playerFirmwareFolder(playerId: String): String? =
        prefs.getString(PLAYER_FIRMWARE_FOLDER_PREFIX + playerId, null)?.takeIf { it.isNotBlank() }

    fun setPlayerFirmwareFolder(playerId: String, uri: String?) {
        prefs.edit().putString(PLAYER_FIRMWARE_FOLDER_PREFIX + playerId, uri).apply()
    }

    /**
     * A port can leave the recomp catalog. Its Open with choices would name a player that is gone,
     * so they go back to Default, which picks whatever plays the game now, and its update switch goes.
     */
    private fun forgetRetiredRecomps() {
        val entries = app.foldcade.plugins.recomp.RecompCatalog.allEntries
        val players = entries.mapTo(HashSet()) { app.foldcade.plugins.recomp.RecompPlayer(it).id }
        // Every recomp player id has this prefix, so a missing one names a retired port.
        val recompPrefix = players.first().substringBefore('.') + '.'
        val retired = prefs.all.keys.filter { key ->
            when {
                key.startsWith("game_player:") || key.startsWith("system_player:") -> {
                    val prefix = key.substringBefore(':') + ":"
                    val id = runCatching { String(java.util.Base64.getUrlDecoder().decode(key.removePrefix(prefix)), Charsets.UTF_8) }.getOrNull()
                    val playerId = id?.let { readPlayerChoice(prefix, it) }?.playerId
                    playerId != null && playerId.startsWith(recompPrefix) && playerId !in players
                }
                // Installed emulators share this switch with ports. Keep it across restarts.
                key.startsWith(RECOMP_AUTO_UPDATE_PREFIX) -> key.removePrefix(RECOMP_AUTO_UPDATE_PREFIX) !in VerifiedAppCatalog.packageIds
                else -> false
            }
        }
        if (retired.isNotEmpty()) prefs.edit().apply { retired.forEach { remove(it) } }.apply()
    }

    fun systemPlayerChoice(platformId: String): PlayerChoice? = readPlayerChoice("system_player:", platformId)
    fun gamePlayerChoice(gameId: String): PlayerChoice? = readPlayerChoice("game_player:", gameId)
    fun setSystemPlayerChoice(platformId: String, choice: PlayerChoice?) = writePlayerChoice("system_player:", platformId, choice)
    fun setGamePlayerChoice(gameId: String, choice: PlayerChoice?) = writePlayerChoice("game_player:", gameId, choice)

    /** A game's own fan tier (`game_fan:`, by tile id, as its Open with is), or null for Default. */
    fun gameFan(gameId: String): app.foldcade.language.FanTier? =
        app.foldcade.language.FanTier.fromId(prefs.getString(GAME_FAN_PREFIX + choiceField(gameId), null))
            ?.takeIf { it in app.foldcade.language.FanTier.chosen }

    fun setGameFan(gameId: String, tier: app.foldcade.language.FanTier?) {
        val key = GAME_FAN_PREFIX + choiceField(gameId)
        prefs.edit().apply { if (tier == null) remove(key) else putString(key, tier.id) }.apply()
    }

    private fun readPlayerChoice(prefix: String, id: String): PlayerChoice? = runCatching {
        val fields = prefs.getString(prefix + choiceField(id), null)?.split('|') ?: return null
        if (fields.size != 4 || fields[0] != "1") return null
        val decoded = fields.drop(1).map { String(java.util.Base64.getUrlDecoder().decode(it), Charsets.UTF_8) }
        if (decoded[0].isBlank() || decoded[2].isBlank()) return null
        PlayerChoice(decoded[0], decoded[1].ifEmpty { null }, decoded[2])
    }.getOrNull()

    private fun writePlayerChoice(prefix: String, id: String, choice: PlayerChoice?) {
        val key = prefix + choiceField(id)
        prefs.edit().apply {
            if (choice == null) remove(key)
            else putString(key, "1|" + listOf(choice.playerId, choice.core.orEmpty(), choice.label).joinToString("|", transform = ::choiceField))
        }.apply()
    }

    private fun choiceField(value: String): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    fun playerSaveFolderFound(playerId: String): Boolean = prefs.getBoolean("player_save_found:$playerId", false)

    fun setPlayerSaveFolder(playerId: String, uri: String?, found: Boolean = false, durable: Boolean = false) {
        val edit = prefs.edit().putString(saveFolderKey(playerId), uri)
            .putBoolean("player_save_found:$playerId", uri != null && found)
        if (durable) check(edit.commit()) else edit.apply()
    }

    /** A tree grant can be shared by a library source, several players, RetroArch's cores, and Eden's folder. */
    fun folderTreeInUse(uri: String): Boolean {
        val tree = folderGrantUri(uri)
        return folderTrees().any { folderGrantUri(it) == tree } || prefs.all.any { (key, value) ->
            (key.startsWith(PLAYER_SAVE_FOLDER_PREFIX) || key.startsWith(PLAYER_FIRMWARE_FOLDER_PREFIX) || key.startsWith(CORES_FOLDER_PREFIX) || key.startsWith(EDEN_FOLDER_PREFIX)) &&
                value is String && value.isNotBlank() && folderGrantUri(value) == tree
        }
    }

    override fun mark(key: String): String? = prefs.getString(saveMarkKey(key), null)

    /** Written before the game starts, so it is committed rather than applied. */
    override fun setMark(key: String, hash: String) {
        prefs.edit().putString(saveMarkKey(key), hash).commit()
    }

    override fun clearMark(key: String) {
        prefs.edit().remove(saveMarkKey(key)).commit()
    }

    private fun storageSaveRestores(): Sequence<Pair<String, StorageRestoreDue>> =
        prefs.all.asSequence().filter { it.key.startsWith(STORAGE_SAVE_RESTORE_PREFIX) }
            .mapNotNull { (key, value) ->
                runCatching { key to StorageRestoreDue.decode(value as String) }
                    .onFailure { Log.w("Foldcade", "Skipping a malformed Storage save restore record") }.getOrNull()
            }

    internal fun storageSaveRestore(route: GameRoute): StorageRestoreDue? =
        currentStorageSaveRestores().firstOrNull { it.matches(route) }

    /** Home reads this for every tile. Decode the settings once, and publish changes after they are saved. */
    private var knownStorageRestores by mutableStateOf(readStorageRestores())

    private fun readStorageRestores(): List<StorageRestoreDue> = storageSaveRestores().map { it.second }.toList()

    internal fun storageSaveSyncPaused(route: GameRoute): Boolean {
        val known = knownStorageRestores
        if (known.isEmpty()) return false
        val origin = rommOrigin()
        return known.any { it.withoutSync && (origin == null || it.origin == origin) && it.matches(route) }
    }

    /** A save Storage removed here is on RomM and comes back on the next launch. Cheap enough for every tile. */
    internal fun storageSaveRestoreDue(route: GameRoute): Boolean {
        val known = knownStorageRestores
        if (known.isEmpty()) return false
        val origin = rommOrigin() ?: return false
        return known.any { !it.withoutSync && it.origin == origin && it.matches(route) }
    }

    /** With no server, keep fragments fenced. A different server can reuse the same ROM id. */
    internal fun storageSaveRestorePending(game: app.foldcade.api.plugin.Game): Boolean {
        val id = homeGameId(game.backendId, game.remoteKey)
        val origin = rommOrigin()
        return storageSaveRestores().any { (_, due) -> (origin == null || due.origin == origin) && id in due.games }
    }

    private fun currentStorageSaveRestores(): Sequence<StorageRestoreDue> {
        val origin = rommOrigin() ?: return emptySequence()
        return storageSaveRestores().map { it.second }.filter { it.origin == origin }
    }

    internal fun markStorageSaveRestore(due: StorageRestoreDue) {
        val key = "$STORAGE_SAVE_RESTORE_PREFIX${choiceField(due.origin)}:${due.ownerId}"
        val edit = prefs.edit()
        // Replace an older record for this server only. ROM ids can repeat on another server.
        storageSaveRestores().filter { (_, old) -> old.origin == due.origin && old.ownerId == due.ownerId }
            .forEach { (oldKey, _) -> edit.remove(oldKey) }
        check(edit.putString(key, due.encode()).commit())
        knownStorageRestores = readStorageRestores()
    }

    internal fun clearStorageSaveRestore(due: StorageRestoreDue): Boolean {
        val keys = storageSaveRestores().filter { it.second == due }.map { it.first }.toList()
        if (keys.isEmpty()) return false
        val edit = prefs.edit()
        keys.forEach(edit::remove)
        check(edit.commit())
        knownStorageRestores = readStorageRestores()
        return true
    }

    /** Stop the launch prompt while keeping read-back suppressed until a save is placed. */
    internal fun skipStorageSaveRestore(due: StorageRestoreDue): Boolean {
        if (rommOrigin() != due.origin || due.withoutSync) return false
        val keys = storageSaveRestores().filter { it.second == due }.map { it.first }.toList()
        if (keys.isEmpty()) return false
        val skipped = due.copy(withoutSync = true).encode()
        val edit = prefs.edit()
        keys.forEach { edit.putString(it, skipped) }
        check(edit.commit())
        knownStorageRestores = readStorageRestores()
        return true
    }

    /** A game's save cleanup rule: keep this many of its newest Backups and Kept copies. Null, as every game starts, is off. */
    fun saveCleanupKeep(gameKey: String): Int? = prefs.getInt(SAVE_CLEANUP_PREFIX + gameKey, 0).takeIf { it > 0 }

    fun setSaveCleanupKeep(gameKey: String, keep: Int?) {
        prefs.edit().apply { if (keep == null) remove(SAVE_CLEANUP_PREFIX + gameKey) else putInt(SAVE_CLEANUP_PREFIX + gameKey, keep) }.commit()
    }

    /** What the game's cleanup removed, newest first, [SAVE_CLEANUP_LOG_KEPT] entries at most. One line per run. */
    fun saveCleanupLog(gameKey: String): List<String> =
        prefs.getString(SAVE_CLEANUP_LOG_PREFIX + gameKey, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun logSaveCleanup(gameKey: String, line: String) {
        val lines = (listOf(line.replace('\n', ' ')) + saveCleanupLog(gameKey)).take(SAVE_CLEANUP_LOG_KEPT)
        prefs.edit().putString(SAVE_CLEANUP_LOG_PREFIX + gameKey, lines.joinToString("\n")).commit()
    }

    /** Unfinished read-backs, including independent Play anyway sessions. Survives the process. */
    fun pendingSaveReturns(): List<String> =
        prefs.all.filterKeys { it.startsWith(PENDING_SAVE_RETURN_PREFIX) }.values.filterIsInstance<String>()

    internal fun pendingBypassReturns(gameKey: String): List<String> {
        val prefix = PENDING_SAVE_RETURN_PREFIX + bypassReturnPrefix(gameKey)
        return prefs.all.filterKeys { it.startsWith(prefix) }.values.filterIsInstance<String>()
    }

    fun pendingSaveReturn(gameKey: String): String? = prefs.getString(PENDING_SAVE_RETURN_PREFIX + gameKey, null)

    /** Clears [gameKey]'s record only while [ours] says it is still the one being read back. A newer launch's record stays. */
    fun clearPendingSaveReturn(gameKey: String, ours: (String) -> Boolean) {
        val key = PENDING_SAVE_RETURN_PREFIX + gameKey
        val stored = prefs.getString(key, null) ?: return
        if (ours(stored)) prefs.edit().remove(key).commit()
    }

    /** Durable like every other return: a process death during play must still find it. */
    internal fun rememberFlycastReturn(gameKey: String, value: String) {
        prefs.edit().putString(PENDING_SAVE_RETURN_PREFIX + gameKey, value).commit()
    }

    fun setPendingSaveReturn(gameKey: String, value: String?) {
        val key = PENDING_SAVE_RETURN_PREFIX + gameKey
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }

    /**
     * A key for the last intent started for [packageName], for a player that
     * cannot switch games in place. Kept across restarts of Foldcade, since the
     * player can outlive it.
     */
    fun lastPlayerStart(packageName: String): String? = prefs.getString(LAST_START_PREFIX + packageName, null)

    fun setLastPlayerStart(packageName: String, key: String) {
        prefs.edit().putString(LAST_START_PREFIX + packageName, key).commit()
    }

    /**
     * Players Foldcade started a game in that may still hold it. Kept across
     * restarts of Foldcade, since the player can outlive it, so the next start
     * there replaces that game instead of opening a second copy of the player.
     */
    fun playersHoldingGames(): Set<String> = stringSet(KEY_PLAYERS_HOLDING_GAMES)

    fun closedGamePlayers(): Set<String> = stringSet(KEY_CLOSED_GAME_PLAYERS)

    /** An Android task can outlive Foldcade, but it cannot outlive a reboot. */
    fun restoreGameHolds(bootAtMillis: Long, nowMillis: Long): Pair<Set<String>, Set<String>> {
        val recorded = prefs.getLong(KEY_PLAYERS_HOLDING_AT, 0)
        if (recorded > 0 && recorded < bootAtMillis) {
            setPlayersHoldingGames(emptySet(), emptySet(), nowMillis)
            return emptySet<String>() to emptySet()
        }
        val packages = playersHoldingGames()
        val closed = closedGamePlayers()
        // A legacy record has no date. Keep it until there is evidence of a reboot or close.
        if (recorded == 0L && packages.isNotEmpty()) setPlayersHoldingGames(packages, closed, nowMillis)
        return packages to closed
    }

    fun repairPlayerOpenedAt(packageName: String): Long? =
        prefs.getLong(REPAIR_PLAYER_OPENED_PREFIX + packageName, 0).takeIf { it > 0 }

    fun repairPlayerClosedAt(packageName: String): Long? =
        prefs.getLong(REPAIR_PLAYER_CLOSED_PREFIX + packageName, 0).takeIf { it > 0 }

    fun noteRepairPlayerOpened(packageName: String, atMillis: Long) {
        prefs.edit().putLong(REPAIR_PLAYER_OPENED_PREFIX + packageName, atMillis)
            .remove(REPAIR_PLAYER_CLOSED_PREFIX + packageName).commit()
    }

    fun noteRepairPlayerClosed(packageName: String, atMillis: Long = System.currentTimeMillis()) {
        prefs.edit().remove(REPAIR_PLAYER_OPENED_PREFIX + packageName)
            .putLong(REPAIR_PLAYER_CLOSED_PREFIX + packageName, atMillis).commit()
    }

    fun setPlayersHoldingGames(packages: Set<String>, closed: Set<String>, atMillis: Long = System.currentTimeMillis()) {
        if (packages == playersHoldingGames() && closed == closedGamePlayers() && prefs.contains(KEY_PLAYERS_HOLDING_AT)) return
        prefs.edit().putStringSet(KEY_PLAYERS_HOLDING_GAMES, packages).putStringSet(KEY_CLOSED_GAME_PLAYERS, closed)
            .putLong(KEY_PLAYERS_HOLDING_AT, atMillis).commit()
    }

    /**
     * True while a save was written for players keyed [saveFolderKey] and none
     * of them has started since. A player still holding that game must start fresh.
     */
    fun saveAwaitsLoad(saveFolderKey: String): Boolean = prefs.getBoolean(SAVE_AWAITS_LOAD_PREFIX + saveFolderKey, false)

    fun setSaveAwaitsLoad(saveFolderKey: String, waiting: Boolean) {
        prefs.edit().apply {
            if (waiting) putBoolean(SAVE_AWAITS_LOAD_PREFIX + saveFolderKey, true) else remove(SAVE_AWAITS_LOAD_PREFIX + saveFolderKey)
        }.commit()
    }

    /** The tree the user chose so Foldcade can list [packageName]'s cores. */
    fun retroArchCoresFolder(packageName: String): String? = prefs.getString(CORES_FOLDER_PREFIX + packageName, null)

    fun setRetroArchCoresFolder(packageName: String, uri: String) {
        prefs.edit().putString(CORES_FOLDER_PREFIX + packageName, uri).apply()
    }

    /** True once Foldcade asked to see RetroArch's cores at a launch. Settings still offers it. */
    fun retroArchCoresOffered(): Boolean = prefs.getBoolean(KEY_RETROARCH_CORES_OFFERED, false)

    internal fun hasPeanutsBuilds() = !prefs.getStringSet("peanuts_builds", emptySet()).isNullOrEmpty()

    /** Recent shortcuts rotate out. Only uninstalling Peanuts invalidates earlier observations. */
    @Synchronized internal fun rememberPeanutsBuilds(installed: Long, seen: Set<String>): Set<String> {
        val sameInstall = prefs.getLong("peanuts_install", -1L) == installed
        val previous = if (sameInstall) stringSet("peanuts_builds") else emptySet()
        if (sameInstall && previous.containsAll(seen)) return previous
        val builds = previous + seen
        prefs.edit().putLong("peanuts_install", installed).putStringSet("peanuts_builds", builds).apply()
        return builds
    }

    /**
     * Tiles whose Switch 2 game Banana Native still builds shaders for as it plays (`banana_shaders:`, by tile id),
     * each with its title ID, so Y's Shaders row shows without asking the device plugin first.
     */
    fun bananaShaderTiles(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith(BANANA_SHADERS_PREFIX) || value !is String) return@mapNotNull null
        val tile = runCatching {
            String(java.util.Base64.getUrlDecoder().decode(key.removePrefix(BANANA_SHADERS_PREFIX)), Charsets.UTF_8)
        }.getOrNull() ?: return@mapNotNull null
        tile to value
    }.toMap()

    fun bananaShaderTitle(tileId: String): String? = prefs.getString(BANANA_SHADERS_PREFIX + choiceField(tileId), null)

    /** [title] while the game builds its shaders as it plays; null once they are all built, or it isn't Banana Native's. */
    fun setBananaShaders(tileId: String, title: String?) {
        val key = BANANA_SHADERS_PREFIX + choiceField(tileId)
        prefs.edit().apply { if (title == null) remove(key) else putString(key, title) }.apply()
    }

    /** The build was offered after play for this title, once, whatever the answer. */
    fun bananaShadersOffered(title: String): Boolean = prefs.getBoolean(BANANA_SHADERS_OFFERED_PREFIX + title, false)

    fun setBananaShadersOffered(title: String) {
        prefs.edit().putBoolean(BANANA_SHADERS_OFFERED_PREFIX + title, true).apply()
    }

    /** The player's note before its first game was answered with Play or Open, see [app.foldcade.api.plugin.Player.firstPlayNote]. */
    fun firstPlayNoteSeen(playerId: String): Boolean = prefs.getBoolean(FIRST_PLAY_NOTE_PREFIX + playerId, false)

    fun setFirstPlayNoteSeen(playerId: String) {
        prefs.edit().putBoolean(FIRST_PLAY_NOTE_PREFIX + playerId, true).apply()
    }

    /** The player declined the All files access offer, see [app.foldcade.language.gameFolderAccessDialog]. */
    fun allFilesNoteDeclined(playerId: String): Boolean = prefs.getBoolean(ALL_FILES_NOTE_DECLINED_PREFIX + playerId, false)

    fun setAllFilesNoteDeclined(playerId: String) {
        prefs.edit().putBoolean(ALL_FILES_NOTE_DECLINED_PREFIX + playerId, true).apply()
    }

    fun setRetroArchCoresOffered() {
        prefs.edit().putBoolean(KEY_RETROARCH_CORES_OFFERED, true).apply()
    }

    /** The tree the user chose so Foldcade can add [packageName]'s keys and firmware. */
    fun edenFolder(packageName: String): String? = prefs.getString(EDEN_FOLDER_PREFIX + packageName, null)

    fun setEdenFolder(packageName: String, uri: String) {
        prefs.edit().putString(EDEN_FOLDER_PREFIX + packageName, uri).apply()
    }

    /**
     * Eden has not started since Foldcade added files to [EdenRestartPending.packageName].
     * Written with [apply] from the install worker as each file lands.
     */
    fun edenRestartPending(pkg: String): EdenRestartPending? {
        val key = EDEN_RESTART_PREFIX + pkg
        if (prefs.contains(key)) return EdenRestartPending(pkg, prefs.getInt(key, -1))
        // Releases before Eden Duo stored one pending package.
        val packageName = prefs.getString(KEY_EDEN_RESTART_PACKAGE, null)?.takeIf { it == pkg } ?: return null
        return EdenRestartPending(packageName, prefs.getInt(KEY_EDEN_RESTART_BOOT, -1))
    }

    fun setEdenRestartPending(packageName: String, bootCount: Int) {
        if (packageName.isEmpty()) return
        prefs.edit().putInt(EDEN_RESTART_PREFIX + packageName, bootCount).apply()
    }

    fun clearEdenRestartPending(pkg: String) {
        val edit = prefs.edit().remove(EDEN_RESTART_PREFIX + pkg)
        if (prefs.getString(KEY_EDEN_RESTART_PACKAGE, null) == pkg) edit.remove(KEY_EDEN_RESTART_PACKAGE).remove(KEY_EDEN_RESTART_BOOT)
        edit.apply()
    }

    /**
     * Firmware zips Eden refused, keyed by server, firmware id, and md5 or size.
     * At most 20. Adding one past that drops the oldest.
     */
    fun refusedEdenFirmware(): Set<String> = refusedFirmwareRows(KEY_REFUSED_EDEN_FIRMWARE).map { it.second }.toSet()

    fun refusedHokkaidoFirmware(): Set<String> = refusedFirmwareRows(KEY_REFUSED_HOKKAIDO_FIRMWARE).map { it.second }.toSet()

    fun rememberRefusedHokkaidoFirmware(key: String) = rememberRefusedFirmware(KEY_REFUSED_HOKKAIDO_FIRMWARE, key)

    fun rememberRefusedEdenFirmware(key: String) = rememberRefusedFirmware(KEY_REFUSED_EDEN_FIRMWARE, key)

    private fun rememberRefusedFirmware(preference: String, key: String) {
        if (key.isEmpty()) return
        val existing = refusedFirmwareRows(preference)
        if (existing.any { it.second == key }) return
        val order = (existing.maxOfOrNull { it.first } ?: 0L) + 1L
        val kept = (existing + (order to key)).takeLast(REFUSED_FIRMWARE_CAP)
        // The order sits in front of the key so a full set can drop the oldest. Committed so a launch that dies still skips this zip.
        val stored = kept.map { (index, value) -> "$index\t$value" }.toSet()
        prefs.edit().putStringSet(preference, stored).commit()
    }

    private fun refusedFirmwareRows(preference: String): List<Pair<Long, String>> =
        stringSet(preference).mapNotNull { entry ->
            val index = entry.substringBefore('\t').toLongOrNull() ?: return@mapNotNull null
            val key = entry.substringAfter('\t')
            if (key.isEmpty()) null else index to key
        }.sortedBy { it.first }

    /**
     * The apps a release with Android shelves hid there, once: the shelves' saved state is
     * forgotten as it is read. Installed apps are filed on Home now, which hides them itself.
     */
    fun takeShelfHiddenApps(): Set<String> {
        val hidden = stringSet(KEY_SHELF_HIDDEN)
        val keys = listOf(KEY_SHELF_GAMES, KEY_SHELF_APPS, KEY_SHELF_HIDDEN, KEY_SHELF_FAVORITES, KEY_SHELF_SHOWN)
        if (keys.any(prefs::contains)) prefs.edit().apply { keys.forEach(::remove) }.apply()
        return hidden
    }

    fun homeBoardRaw(): String? = prefs.getString(KEY_HOME_BOARD, null)?.takeIf { it.isNotBlank() }

    /**
     * Keeps the saved board, exactly as a release before collections wrote it, the first time
     * this release loads it. It is written once and never replaced, so a later release could
     * put the old Home back. Nothing reads it yet.
     */
    fun keepHomeBoardBeforeCollections() {
        val raw = homeBoardRaw() ?: return
        if (!savedBeforeCollections(raw) || prefs.contains(KEY_HOME_BOARD_BEFORE_COLLECTIONS)) return
        prefs.edit().putString(KEY_HOME_BOARD_BEFORE_COLLECTIONS, raw).apply()
    }

    /** The board [keepHomeBoardBeforeCollections] kept, or null when there was none to keep. */
    fun homeBoardBeforeCollections(): String? = prefs.getString(KEY_HOME_BOARD_BEFORE_COLLECTIONS, null)

    fun saveHomeBoard(raw: String) {
        // Focus, open panels, and unfinished edits can publish the same saved layout.
        if (raw == homeBoardRaw()) return
        prefs.edit().putString(KEY_HOME_BOARD, raw).apply()
    }

    /** Each copy's id to the tile it folds into, so a tile keeps its id while a copy is away. */
    fun sameGames(): Map<String, String> = decodeSameGames(prefs.getString(KEY_SAME_GAMES, null))

    fun saveSameGames(aliases: Map<String, String>) {
        // Written before the board that uses it. A board saved without it heals at the next merge.
        prefs.edit().putString(KEY_SAME_GAMES, encodeSameGames(aliases)).commit()
    }

    private fun stringSet(key: String): Set<String> = prefs.getStringSet(key, emptySet()).orEmpty().toSet()

    fun setMusic(enabled: Boolean, volume: Float, trackId: String) {
        val id = trackId.trim().ifEmpty { HomeMusicSetting.DEFAULT_TRACK_ID }
        prefs.edit()
            .putBoolean(KEY_MUSIC_ENABLED, enabled)
            .putFloat(KEY_MUSIC_VOLUME, safeMusicVolume(volume))
            .putString(KEY_MUSIC_TRACK, id)
            .putBoolean(KEY_MUSIC_DEFAULT_MOVED, true)
            .apply()
    }

    fun iconTheme(): String? = prefs.getString("icon_theme_id", null)

    fun setIconTheme(id: String?) { prefs.edit().putString("icon_theme_id", id).apply() }

    fun backgroundMotionPinned(): Boolean = prefs.contains(KEY_BACKGROUND)

    fun backgroundMotion(): BackgroundMotion =
        BackgroundMotion.fromWire(prefs.getString(KEY_BACKGROUND, null)) ?: BackgroundMotion.Off

    fun setBackgroundMotion(motion: BackgroundMotion) {
        prefs.edit().putString(KEY_BACKGROUND, motion.wire).apply()
    }

    fun motionSpeed(): MotionSpeed =
        MotionSpeed.fromWire(prefs.getString(KEY_MOTION_SPEED, null)) ?: MotionSpeed.Slow

    fun setMotionSpeed(speed: MotionSpeed) {
        prefs.edit().putString(KEY_MOTION_SPEED, speed.wire).apply()
    }

    fun artworkEnabled(): Boolean = prefs.getBoolean(KEY_ARTWORK, true)

    /** Restore stable pack IDs, with the old display-name preferences as a migration fallback. */
    fun themeIndex(names: List<String>, legacyNames: List<String> = names): Int {
        val saved = prefs.getString(KEY_THEME, null)
        return names.indexOf(saved).takeIf { it >= 0 }
            ?: legacyNames.indexOf(saved).takeIf { it >= 0 }
            ?: fallbackThemeIndex(names)
    }

    fun setTheme(name: String) {
        prefs.edit().putString(KEY_THEME, name).apply()
    }

    fun setArtworkEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ARTWORK, enabled).apply()
    }

    /**
     * The Moonlight games Foldcade last read from Android. They fill the shelf at
     * start, so Moonlight tiles keep their names before Android answers again.
     */
    fun moonlightPins(): List<MoonlightApp> {
        val raw = prefs.getString(KEY_MOONLIGHT_PINS, null)
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(PIN_RECORD).mapNotNull { record ->
            val bits = record.split(PIN_FIELD)
            if (bits.size != 3) null else moonlightApp(hostUuid = bits[0], appId = bits[1], label = bits[2])
        }
    }

    fun setMoonlightPins(apps: List<MoonlightApp>) {
        val raw = apps.joinToString(PIN_RECORD) { app ->
            listOf(app.hostUuid, app.appId, app.label).joinToString(PIN_FIELD) { field ->
                field.replace(PIN_FIELD, " ").replace(PIN_RECORD, " ")
            }
        }
        prefs.edit().putString(KEY_MOONLIGHT_PINS, raw).apply()
    }

    /** Moonlight's computer names by host UUID, as its shortcuts last gave them. */
    fun moonlightHostNames(): Map<String, String> {
        val raw = prefs.getString(KEY_MOONLIGHT_HOSTS, null)
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(PIN_RECORD).mapNotNull { record ->
            val bits = record.split(PIN_FIELD)
            if (bits.size != 2 || bits[0].isBlank() || bits[1].isBlank()) null else bits[0] to bits[1]
        }.toMap()
    }

    fun setMoonlightHostNames(names: Map<String, String>) {
        val raw = names.entries.joinToString(PIN_RECORD) { (uuid, name) ->
            listOf(uuid, name).joinToString(PIN_FIELD) { it.replace(PIN_FIELD, " ").replace(PIN_RECORD, " ") }
        }
        prefs.edit().putString(KEY_MOONLIGHT_HOSTS, raw).apply()
    }

    /**
     * The computers Foldcade paired with, and the fingerprint of the key it paired
     * as. Android moves these settings to a new device but never the key, so a
     * list made with another key is dropped as it is read.
     */
    internal fun pairedStreamHosts(identity: String?): List<PairedStreamHost> {
        val raw = prefs.getString(KEY_PAIRED_HOSTS, null)
        if (raw.isNullOrBlank()) return emptyList()
        val records = raw.split(PIN_RECORD)
        if (identity == null || records.firstOrNull() != identity) return emptyList()
        return records.drop(1).mapNotNull { record ->
            val bits = record.split(PIN_FIELD)
            if (bits.size != 4) return@mapNotNull null
            val der = try {
                java.util.Base64.getDecoder().decode(bits[3])
            } catch (_: IllegalArgumentException) {
                return@mapNotNull null
            }
            val certificate = app.foldcade.gamestream.certificate(der) ?: return@mapNotNull null
            val port = bits[2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return@mapNotNull null
            PairedStreamHost(uuid = bits[0], name = bits[1], httpsPort = port, certificate = certificate)
        }
    }

    internal fun setPairedStreamHosts(identity: String, hosts: List<PairedStreamHost>) {
        val raw = (listOf(identity) + hosts.map { host ->
            listOf(host.uuid, host.name, host.httpsPort.toString(), java.util.Base64.getEncoder().encodeToString(host.certificate.encoded))
                .joinToString(PIN_FIELD) { it.replace(PIN_FIELD, " ").replace(PIN_RECORD, " ") }
        }).joinToString(PIN_RECORD)
        prefs.edit().putString(KEY_PAIRED_HOSTS, raw).apply()
        // Pairing removal also prunes its durable location before another broker call.
        setStreamAddresses(streamAddresses())
    }

    /** Last reached addresses, device-owned like the paired computers themselves. */
    internal fun streamAddresses(): Map<String, LocatedHost> = try {
        val paired = pairedStreamKeys()
        val entries = org.json.JSONArray(prefs.getString("moonlight_addresses", "[]"))
        (0 until entries.length()).mapNotNull { index ->
            val item = entries.optJSONObject(index) ?: return@mapNotNull null
            val uuid = item.optString("uuid")
            if (uuid.lowercase(java.util.Locale.ROOT) !in paired) return@mapNotNull null
            val address = item.optString("address").takeIf { app.foldcade.net.isLanHost(it) } ?: return@mapNotNull null
            val port = item.optInt("httpsPort").takeIf { it in 1..65535 } ?: return@mapNotNull null
            uuid.lowercase(java.util.Locale.ROOT) to LocatedHost(uuid, address, port, item.optString("mac").ifEmpty { null })
        }.toMap()
    } catch (_: org.json.JSONException) { emptyMap() }

    internal fun setStreamAddresses(addresses: Map<String, LocatedHost>) {
        val entries = org.json.JSONArray()
        val paired = pairedStreamKeys()
        addresses.filterKeys { it in paired }.toSortedMap().values.forEach { at ->
            entries.put(org.json.JSONObject().put("uuid", at.uuid).put("address", at.address).put("httpsPort", at.httpsPort).put("mac", at.mac))
        }
        val raw = entries.toString()
        if (raw != prefs.getString("moonlight_addresses", null)) prefs.edit().putString("moonlight_addresses", raw).apply()
    }

    private fun pairedStreamKeys(): Set<String> = prefs.getString(KEY_PAIRED_HOSTS, null).orEmpty().split(PIN_RECORD)
        .drop(1).map { it.substringBefore(PIN_FIELD).lowercase(java.util.Locale.ROOT) }.toSet()

    /** The apps each paired computer last listed. They fill the shelf at start, before it answers again. */
    fun listedStreamApps(): List<MoonlightApp> {
        val raw = prefs.getString(KEY_LISTED_APPS, null)
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(PIN_RECORD).mapNotNull { record ->
            val bits = record.split(PIN_FIELD)
            if (bits.size != 3) null else moonlightApp(hostUuid = bits[0], appId = bits[1], label = bits[2])
        }
    }

    fun setListedStreamApps(apps: List<MoonlightApp>) {
        val raw = apps.joinToString(PIN_RECORD) { app ->
            listOf(app.hostUuid, app.appId, app.label).joinToString(PIN_FIELD) { it.replace(PIN_FIELD, " ").replace(PIN_RECORD, " ") }
        }
        prefs.edit().putString(KEY_LISTED_APPS, raw).apply()
    }

    /**
     * This device's GameStream client id: 16 hex digits, made once. Hosts see it
     * when Foldcade asks them about themselves. It is not Moonlight's.
     */
    fun gameStreamClientId(): String {
        prefs.getString(KEY_GAMESTREAM_CLIENT, null)?.takeIf { GAMESTREAM_CLIENT.matches(it) }?.let { return it }
        val random = java.security.SecureRandom()
        val made = buildString { repeat(16) { append("0123456789abcdef"[random.nextInt(16)]) } }
        prefs.edit().putString(KEY_GAMESTREAM_CLIENT, made).apply()
        return made
    }

    /**
     * The DroidDeck games Foldcade last read from Android's pinned shortcuts.
     * They fill the shelf at start, so DroidDeck tiles keep their names before Android answers again.
     */
    fun droidDeckPins(): List<DroidDeckGame> {
        val raw = prefs.getString(KEY_DROIDDECK_PINS, null)
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(PIN_RECORD).mapNotNull { record ->
            val bits = record.split(PIN_FIELD)
            if (bits.size != 2) null else droidDeckGame(gameId = bits[0], title = bits[1])
        }
    }

    fun setDroidDeckPins(games: List<DroidDeckGame>) {
        val raw = games.joinToString(PIN_RECORD) { game ->
            listOf(game.gameId, game.title).joinToString(PIN_FIELD) { field ->
                field.replace(PIN_FIELD, " ").replace(PIN_RECORD, " ")
            }
        }
        prefs.edit().putString(KEY_DROIDDECK_PINS, raw).apply()
    }

    fun buttonPromptSeenLaunch(): Boolean = prefs.getBoolean(KEY_BUTTON_PROMPT_SEEN, false)

    fun setButtonPromptSeenLaunch() {
        prefs.edit().putBoolean(KEY_BUTTON_PROMPT_SEEN, true).apply()
    }

    fun buttonPromptConfirm(deviceKey: String): PromptKey? {
        val name = prefs.getString(buttonPromptConfirmKey(deviceKey), null) ?: return null
        return runCatching { PromptKey.valueOf(name) }.getOrNull()
    }

    fun buttonPromptDismissed(deviceKey: String): Boolean =
        prefs.getBoolean(buttonPromptDismissedKey(deviceKey), false)

    fun saveButtonPrompt(deviceKey: String, confirm: PromptKey?, dismissed: Boolean) {
        val editor = prefs.edit().putBoolean(buttonPromptDismissedKey(deviceKey), dismissed)
        if (confirm == null) editor.remove(buttonPromptConfirmKey(deviceKey))
        else editor.putString(buttonPromptConfirmKey(deviceKey), confirm.name)
        editor.apply()
    }

    fun place(panel: Panel, app: ExternalApp) = update { it.place(panel, app) }

    /** The tile to come back to after a game, including when its player outlives Home. */
    fun pendingHomeGame(): String? = prefs.getString(KEY_HOME_RETURN_GAME, null)

    fun setPendingHomeGame(id: String?) {
        // Written as the game starts, so it must not hold up the frame its art grows in.
        prefs.edit().putString(KEY_HOME_RETURN_GAME, id).apply()
    }

    companion object {
        /**
         * The found folders as stored, for [LibraryFilesProvider]: Android starts a provider before
         * the application, so a player resuming into a cold Foldcade reads them without a [SessionStore].
         */
        fun foundRoots(prefs: SharedPreferences): List<String> = idLines(prefs, KEY_FOUND_ROOTS)

        private fun idLines(prefs: SharedPreferences, key: String): List<String> =
            prefs.getString(key, null).orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        /** The preferences file [SessionStore] reads. */
        const val PREFS_NAME = "foldcade"

        private fun safeMusicVolume(volume: Float): Float =
            if (volume.isFinite()) volume.coerceIn(0f, 1f) else HomeMusicSetting.DEFAULT_VOLUME

        private const val KEY_PRIMARY_TOP = "primary_top"
        private const val KEY_SCREEN_LAYOUT = "screen_layout"
        private const val KEY_PLAY_ON = "play_on"
        private const val PLAY_ON_TOP = "top"
        private const val PLAY_ON_BOTTOM = "bottom"
        private const val KEY_HOME_RETURN_GAME = "home_return_game"
        private const val KEY_GAME_SCREENS = "game_screens"
        private const val KEY_PLATFORM_SCREENS = "platform_screens"
        private const val KEY_HOME_PROMPTED = "home_prompted"
        private const val KEY_FOLDER = "folder_tree"
        private const val KEY_FOLDER_EXPLAINED = "folder_explained"
        private const val KEY_FOUND_ROOTS = "found_roots"
        private const val KEY_REMOVED_ROOTS = "removed_roots"
        private const val KEY_ANNOUNCED_ROOTS = "announced_roots"
        private const val KEY_FIND_GAMES_OFFERED = "find_games_offered"
        private const val KEY_ADD_GAMES_ASKED = "add_games_asked"
        private const val KEY_ROMM_ORIGIN = "romm_origin"
        private const val KEY_MUSIC_ENABLED = "music_enabled"
        private const val KEY_MUSIC_VOLUME = "music_volume"
        private const val KEY_MUSIC_TRACK = "music_track"
        private const val KEY_MUSIC_DEFAULT_MOVED = "music_default_night_route"
        private const val FORMER_DEFAULT_TRACK = "lanternlight"
        private const val KEY_BACKGROUND = "background_motion"
        private const val KEY_MOTION_SPEED = "motion_speed"
        private const val KEY_ARTWORK = "artwork"
        private const val KEY_THEME = "theme"
        private const val KEY_HOME_BOARD = "home_board"
        private const val KEY_SAME_GAMES = "same_games"
        private const val KEY_HOME_BOARD_BEFORE_COLLECTIONS = "home_board_before_collections"
        private const val KEY_SHELF_GAMES = "android_shelf_games"
        private const val KEY_SHELF_APPS = "android_shelf_apps"
        private const val KEY_SHELF_HIDDEN = "android_shelf_hidden"
        private const val KEY_SHELF_FAVORITES = "android_shelf_favorites"
        private const val KEY_SHELF_SHOWN = "android_shelf_shown"
        private const val KEY_BUTTON_PROMPT_SEEN = "button_prompt_seen"
        private const val KEY_USAGE_PROMPTED = "usage_prompted"
        private const val KEY_RETROARCH_CORES_OFFERED = "retroarch_cores_offered"
        private const val FIRST_PLAY_NOTE_PREFIX = "first_play_note_seen:"
        /**
         * Play anyway on the All files access note. Not the old `game_folder_note_seen:`, which earlier
         * releases also set when the first-play note was answered: reusing it would hide the note from
         * everyone who already played a Hokkaido game.
         */
        private const val ALL_FILES_NOTE_DECLINED_PREFIX = "all_files_note_declined:"
        private const val KEY_EDEN_RESTART_PACKAGE = "eden_restart_package"
        private const val EDEN_RESTART_PREFIX = "eden_restart_boot:"
        private const val KEY_EDEN_RESTART_BOOT = "eden_restart_boot"
        private const val KEY_REFUSED_EDEN_FIRMWARE = "refused_eden_firmware"
        private const val KEY_REFUSED_HOKKAIDO_FIRMWARE = "refused_hokkaido_firmware"
        private const val REFUSED_FIRMWARE_CAP = 20
        private const val LAST_START_PREFIX = "last_player_start:"
        private const val KEY_PLAYERS_HOLDING_GAMES = "players_holding_games"
        private const val KEY_PLAYERS_HOLDING_AT = "players_holding_at"
        private const val KEY_CLOSED_GAME_PLAYERS = "closed_game_players"
        private const val REPAIR_PLAYER_OPENED_PREFIX = "repair_player_opened:"
        private const val REPAIR_PLAYER_CLOSED_PREFIX = "repair_player_closed:"
        private const val SAVE_AWAITS_LOAD_PREFIX = "save_awaits_load:"
        private const val CORES_FOLDER_PREFIX = "retroarch_cores_folder:"
        private const val EDEN_FOLDER_PREFIX = "eden_folder:"
        private const val KEY_MOONLIGHT_PINS = "moonlight_pins"
        private const val KEY_MOONLIGHT_HOSTS = "moonlight_hosts"
        private const val KEY_GAMESTREAM_CLIENT = "gamestream_client_id"
        private const val KEY_PAIRED_HOSTS = "moonlight_paired_hosts"
        private const val KEY_LISTED_APPS = "moonlight_listed_apps"
        private val GAMESTREAM_CLIENT = Regex("[0-9a-f]{16}")
        private const val KEY_DROIDDECK_PINS = "droiddeck_pins"
        private const val PIN_FIELD = "\u001f"
        private const val PIN_RECORD = "\u001e"

        /** The import sheet's list, answer, and placements, and the source switch. */
        private const val RECOMP_AUTO_UPDATE_PREFIX = "recomp_auto_update:"
        internal val RETIRED_MOONLIGHT_KEYS: List<String> = listOf(
            "moonlight_source",
            "moonlight_import",
            "moonlight_import_confirmed",
            "moonlight_import_settled",
            "moonlight_placements",
        )

        private fun buttonPromptConfirmKey(deviceKey: String) = "button_prompt_confirm:$deviceKey"

        private fun buttonPromptDismissedKey(deviceKey: String) = "button_prompt_dismissed:$deviceKey"

        private const val PLAYER_SAVE_FOLDER_PREFIX = "player_save_folder:"
        private const val PLAYER_FIRMWARE_FOLDER_PREFIX = "player_firmware_folder:"
        private const val GAME_FAN_PREFIX = "game_fan:"
        private const val BANANA_SHADERS_PREFIX = "banana_shaders:"
        private const val BANANA_SHADERS_OFFERED_PREFIX = "banana_shaders_offered:"

        private fun saveFolderKey(playerId: String) = PLAYER_SAVE_FOLDER_PREFIX + playerId


        private const val STORAGE_SAVE_RESTORE_PREFIX = "storage_save_restore:"

        private fun saveMarkKey(key: String) = "player_save_mark:$key"

        private const val PENDING_SAVE_RETURN_PREFIX = "pending_save_return:"
        private const val SAVE_CLEANUP_PREFIX = "save_cleanup_keep:"
        private const val SAVE_CLEANUP_LOG_PREFIX = "save_cleanup_log:"
        internal const val SAVE_CLEANUP_LOG_KEPT = 20
    }
}

/**
 * Where a missing saved theme lands. Afterglow's slot when that pack loaded,
 * otherwise slot 0. Slot 0 is the last resort when Afterglow itself failed to load.
 */
internal fun fallbackThemeIndex(ids: List<String>): Int {
    val afterglow = ids.indexOfFirst {
        it.equals(FALLBACK_THEME_ID, ignoreCase = true) || it.equals("Afterglow", ignoreCase = true)
    }
    return if (afterglow >= 0) afterglow else 0
}
