package app.foldcade

import app.foldcade.language.*
import app.foldcade.api.plugin.Game
import app.foldcade.romm.writeDurably
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/** Device-owned evidence and incidents. Never transferred with setup or Android backup. */
internal class SaveProtectionStore(private val directory: Path) {
    private val locationsFile = directory.resolve("locations.json")
    private val incidentsFile = directory.resolve("incidents.json")
    private val handoversFile = directory.resolve("handovers.json")
    private var locations = read(locationsFile)
    private var incidentRows = read(incidentsFile)
    private var handovers = read(handoversFile)

    @Synchronized fun location(key: String, root: FolderRef, packageName: String, installFirstMillis: Long?): LocationFact {
        val row = locations.optJSONObject(key) ?: return LocationFact.Bound(root)
        if (row.optString("identity") != root.identity || row.optString("packageName") != packageName ||
            row.nullableLong("installFirstMillis") != installFirstMillis) return LocationFact.Bound(root)
        if (row.optBoolean("bound")) return LocationFact.Bound(root, row.getLong("atMillis"))
        return LocationFact.Verified(root, Evidence(EvidenceKind.valueOf(row.getString("evidenceKind")), row.getString("detail")), row.getLong("atMillis"))
    }

    @Synchronized fun hadMarkers(key: String, root: FolderRef): Boolean =
        locations.optJSONObject(key)?.let { it.optString("identity") == root.identity && it.optBoolean("markersPresent") } == true

    @Synchronized fun verified(key: String, root: FolderRef, evidence: Evidence, at: Long, packageName: String, installFirstMillis: Long?, markers: Boolean?, hostedGame: Game? = null) {
        val next = JSONObject(locations.toString())
        val row = JSONObject().put("identity", root.identity).put("label", root.label)
            .put("evidenceKind", evidence.kind.name).put("detail", evidence.detail).put("atMillis", at)
            .put("packageName", packageName).put("installFirstMillis", installFirstMillis ?: JSONObject.NULL)
            .put("markersPresent", markers == true || hadMarkers(key, root))
        val previous = location(key, root, packageName, installFirstMillis)
        if (hostedGame == null || previous !is LocationFact.Verified || at > previous.atMillis) next.put(key, row)
        if (hostedGame != null) next.put(hostedCardKey(key, hostedGame), row)
        writeDurably(locationsFile, next.toString().toByteArray())
        locations = next
    }

    @Synchronized fun bound(key: String, root: FolderRef, packageName: String, installFirstMillis: Long?, at: Long, clearHostedCards: Boolean = false) {
        val next = JSONObject(locations.toString()).put(key, JSONObject().put("identity", root.identity).put("label", root.label)
            .put("packageName", packageName).put("installFirstMillis", installFirstMillis ?: JSONObject.NULL)
            .put("evidenceKind", EvidenceKind.Config.name).put("detail", "Folder chosen").put("atMillis", at).put("bound", true))
        if (clearHostedCards) next.keys().asSequence().filter { it.startsWith("hosted-card:$key:") }.toList().forEach { next.remove(it) }
        writeDurably(locationsFile, next.toString().toByteArray())
        locations = next
    }

    @Synchronized fun hostedCardChecked(key: String, game: Game): Boolean {
        val folder = locations.optJSONObject(key) ?: return false
        val card = locations.optJSONObject(hostedCardKey(key, game)) ?: return false
        return !folder.optBoolean("bound") && card.optString("identity") == folder.optString("identity") &&
            card.optString("packageName") == folder.optString("packageName") &&
            card.nullableLong("installFirstMillis") == folder.nullableLong("installFirstMillis")
    }

    private fun hostedCardKey(key: String, game: Game): String = "hosted-card:$key:${gameKey(game)}"

    @Synchronized fun incidents(): List<SaveIncident> = incidentRows.keys().asSequence().map { incidentFromJson(incidentRows.getJSONObject(it)) }
        .sortedByDescending { it.openedAtMillis }.toList()

    @Synchronized fun incident(id: String): SaveIncident? = incidentRows.optJSONObject(id)?.let(::incidentFromJson)

    @Synchronized fun noteBesideSaveSource(id: String, source: BesideSaveSource) {
        val current = incident(id) ?: return
        if (current.besideGame && current.besideSource != source) put(current.copy(besideSource = source))
    }

    @Synchronized fun retargetBesideRepairs(key: String, folder: FolderRef) {
        for (incident in incidents().filter { it.playerKey == key && it.besideGame && it.blocksLaunch && it.bound?.identity != folder.identity }) {
            put(incident.copy(bound = folder, repair = RepairState.Guided, automaticDone = false))
        }
    }

    @Synchronized fun reinstalled(key: String, root: FolderRef, packageName: String, install: Long?): Boolean =
        install != null && locations.optJSONObject(key)?.let { row ->
            row.optString("identity") == root.identity && row.optString("packageName") == packageName &&
                row.nullableLong("installFirstMillis")?.let { it != install } == true && !row.optBoolean("bound")
        } == true

    @Synchronized fun put(incident: SaveIncident) {
        val next = JSONObject(incidentRows.toString()).put(incident.id, incident.toJson())
        writeDurably(incidentsFile, next.toString().toByteArray())
        incidentRows = next
    }

    @Synchronized fun close(id: String) {
        val next = JSONObject(incidentRows.toString()).apply { remove(id) }
        writeDurably(incidentsFile, next.toString().toByteArray())
        incidentRows = next
    }

    /** Written before binding, so even games never opened in this process get RomM-first recovery. */
    @Synchronized fun rebound(key: String, atMillis: Long = System.currentTimeMillis()) = editHandover(key) { row ->
        row.rebound(atMillis)
    }

    /** The first Eden reading and later context changes can resolve different bytes under the same mark. */
    @Synchronized fun observeEdenContext(key: String, current: EdenSaveSession, atMillis: Long) {
        val previous = handovers.optJSONObject(key)?.optJSONObject("edenSession")?.let(::edenSessionFromJson)
        // A temporarily missing profile does not replace a previously established account.
        val observed = current.copy(user = current.user ?: previous?.user)
        if (observed == previous) return
        editHandover(key) { row ->
            if (previous == null || previous.saveRoot != observed.saveRoot || previous.nandRoot != observed.nandRoot ||
                previous.user != null && previous.user != observed.user) row.rebound(atMillis)
            row.put("edenSession", observed.toJson())
        }
    }

    private fun JSONObject.rebound(atMillis: Long) {
        put("reboundAtMillis", maxOf(atMillis, getLong("reboundAtMillis") + 1)).put("handled", JSONObject())
    }

    @Synchronized fun requireBackup(key: String, game: Game) = editHandover(key) { row ->
        row.getJSONObject("pending").put(gameKey(game), true)
    }

    @Synchronized fun pendingBackup(key: String, game: Game): Boolean =
        handovers.optJSONObject(key)?.optJSONObject("pending")?.optBoolean(gameKey(game)) == true

    @Synchronized fun hasPendingStorageHandover(game: Game): Boolean =
        handovers.keys().asSequence().any { pendingBackup(it, game) }

    @Synchronized fun needsBackup(key: String, game: Game): Boolean {
        if (pendingBackup(key, game)) return true
        val row = handovers.optJSONObject(key) ?: return false
        val at = row.getLong("reboundAtMillis")
        return at > 0 && row.getJSONObject("handled").optLong(gameKey(game), -1) != at
    }

    @Synchronized fun handled(key: String, game: Game) = editHandover(key) { row ->
        row.getJSONObject("handled").put(gameKey(game), row.getLong("reboundAtMillis"))
        row.getJSONObject("pending").remove(gameKey(game))
    }

    private fun editHandover(key: String, change: (JSONObject) -> Unit) {
        val next = JSONObject(handovers.toString())
        val row = next.optJSONObject(key) ?: JSONObject().put("reboundAtMillis", 0).put("handled", JSONObject()).put("pending", JSONObject())
        change(row)
        next.put(key, row)
        writeDurably(handoversFile, next.toString().toByteArray())
        handovers = next
    }

    private fun gameKey(game: Game) = "${game.backendId}\u0000${game.remoteKey}"

    private fun read(file: Path): JSONObject {
        val text = try { Files.readAllBytes(file).toString(Charsets.UTF_8) } catch (_: NoSuchFileException) { return JSONObject() }
        return try {
            JSONObject(text).also { json ->
                json.keys().forEach { key ->
                    val row = json.getJSONObject(key)
                    if (file == incidentsFile) incidentFromJson(row) else if (file == handoversFile) {
                        row.getLong("reboundAtMillis"); row.getJSONObject("handled"); row.getJSONObject("pending")
                    } else {
                        row.getString("identity"); row.getString("label"); row.getString("packageName")
                        EvidenceKind.valueOf(row.getString("evidenceKind")); row.getString("detail"); row.getLong("atMillis")
                    }
                }
            }
        } catch (_: Exception) {
            Files.move(file, file.resolveSibling("${file.fileName}.unreadable-${System.currentTimeMillis()}"))
            JSONObject()
        }
    }
}

internal fun FolderRef.toJson(): JSONObject = JSONObject().put("identity", identity).put("label", label)
internal fun folderFromJson(json: JSONObject): FolderRef = FolderRef(json.getString("identity"), json.getString("label"))
internal fun Evidence.toJson(): JSONObject = JSONObject().put("kind", kind.name).put("detail", detail)
internal fun evidenceFromJson(json: JSONObject): Evidence = Evidence(EvidenceKind.valueOf(json.getString("kind")), json.getString("detail"))
internal fun JSONObject.nullableLong(key: String): Long? = if (isNull(key)) null else getLong(key)
private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)
private fun SaveIncident.toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind.name).put("playerKey", playerKey)
    .put("playerName", playerName).put("gameIds", JSONArray(gameIds)).put("bound", bound?.toJson() ?: JSONObject.NULL)
    .put("live", live?.toJson() ?: JSONObject.NULL).put("evidence", evidence.toJson()).put("openedAtMillis", openedAtMillis)
    .put("alternateSavePath", alternateSavePath ?: JSONObject.NULL).put("capturedAlternateHashes", JSONArray(capturedAlternateHashes))
    .put("besideGame", besideGame)
    .put("besideSource", besideSource?.name).put("firstLink", firstLink)
    .put("recoveryRequired", recoveryRequired).put("kept", JSONArray(kept)).put("staged", JSONArray(staged))
    .put("subject", subject?.toJson()).put("quarantinedHash", quarantinedHash).put("automaticDone", automaticDone)
    .put("quarantineSourceUri", quarantineSourceUri).put("quarantineBackupId", quarantineBackupId)
    .put("repair", repair.toJson())
private fun incidentFromJson(json: JSONObject): SaveIncident = SaveIncident(
    json.getString("id"), IncidentKind.valueOf(json.getString("kind")), json.getString("playerKey"), json.getString("playerName"),
    json.getJSONArray("gameIds").strings(), json.optJSONObject("bound")?.let(::folderFromJson), json.optJSONObject("live")?.let(::folderFromJson),
    evidenceFromJson(json.getJSONObject("evidence")), json.getLong("openedAtMillis"),
    json.optJSONArray("kept")?.strings().orEmpty(), json.optJSONArray("staged")?.strings().orEmpty(),
    repairFromJson(json.optJSONObject("repair") ?: JSONObject().put("state", json.optString("repair"))),
    json.optBoolean("recoveryRequired"), json.optJSONObject("subject")?.let(::subjectFromJson), json.stringOrNull("quarantinedHash"),
    json.optBoolean("automaticDone"),
    json.stringOrNull("quarantineSourceUri"), json.stringOrNull("quarantineBackupId"),
    json.stringOrNull("alternateSavePath"), json.optJSONArray("capturedAlternateHashes")?.strings().orEmpty(), json.optBoolean("besideGame"),
    json.stringOrNull("besideSource")?.let(BesideSaveSource::valueOf),
    firstLink = json.optBoolean("firstLink"),
)

private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else getString(key)

private fun SaveIncidentGame.toJson(): JSONObject = JSONObject().put("library", libraryId).put("game", gameId).put("platform", platformId)
    .put("label", label).put("player", playerId).put("target", targetUri).put("origin", origin)
    .put("package", packageName).put("install", installFirstMillis).put("edenContext", edenContext).put("romFileName", romFileName)

private fun subjectFromJson(json: JSONObject): SaveIncidentGame = SaveIncidentGame(json.getString("library"), json.getString("game"),
    json.getString("platform"), json.getString("label"), json.getString("player"), json.stringOrNull("target"), json.stringOrNull("origin"),
    json.stringOrNull("package"), json.nullableLong("install"), json.stringOrNull("edenContext"), json.stringOrNull("romFileName"))

private fun RepairState.toJson(): JSONObject = JSONObject().put("state", when (this) {
    RepairState.NotStarted -> "NotStarted"
    RepairState.Keeping -> "Keeping"
    is RepairState.WaitingForRomm -> "WaitingForRomm"
    is RepairState.WaitingForClose -> "WaitingForClose"
    RepairState.Rebinding -> "Rebinding"
    is RepairState.Choosing -> "Choosing"
    is RepairState.Placing -> "Placing"
    RepairState.Guided -> "Guided"
    RepairState.Binding -> "Binding"
    RepairState.Done -> "Done"
}).apply {
    when (this@toJson) {
        is RepairState.WaitingForRomm -> put("resume", resume?.toJson())
        is RepairState.WaitingForClose -> put("resume", resume?.toJson()).put("backupsKept", backupsKept)
        is RepairState.Choosing -> put("head", headId).put("backup", backupId).put("hash", headHash).put("suspect", suspect)
        is RepairState.Placing -> put("save", saveId).put("hash", headHash).put("liveHash", liveHash)
        else -> Unit
    }
}

private fun placingFromJson(json: JSONObject) = RepairState.Placing(json.getString("save"), json.getString("hash"), json.stringOrNull("liveHash"))

private fun repairFromJson(json: JSONObject): RepairState = when (json.optString("state")) {
    "Keeping" -> RepairState.Keeping
    "WaitingForRomm" -> RepairState.WaitingForRomm(json.optJSONObject("resume")?.let(::placingFromJson))
    "WaitingForClose" -> RepairState.WaitingForClose(json.optJSONObject("resume")?.let(::placingFromJson), json.optBoolean("backupsKept"))
    "Rebinding" -> RepairState.Rebinding
    "Choosing" -> RepairState.Choosing(json.getString("head"), json.getString("backup"), json.getString("hash"), json.getBoolean("suspect"))
    "Placing" -> placingFromJson(json)
    "Guided" -> RepairState.Guided
    "Binding" -> RepairState.Binding
    "Done" -> RepairState.Done
    else -> RepairState.NotStarted
}

internal fun ProbeSnapshot.toJson(): JSONObject = JSONObject().put("atMillis", atMillis).put("installFirstMillis", installFirstMillis ?: JSONObject.NULL)
    .put("configUnavailable", configUnavailable)
    .put("configDetail", configDetail ?: JSONObject.NULL)
    .put("configSavePath", configSavePath?.let { path -> JSONObject()
        .put("expected", path.expected ?: JSONObject.NULL).put("effective", path.effective ?: JSONObject.NULL)
        .put("live", path.live?.toJson() ?: JSONObject.NULL).put("proves", path.proves) } ?: JSONObject.NULL)
    .put("packageName", packageName).put("roots", JSONArray(roots.map { root -> JSONObject()
        .put("root", root.root.toJson()).put("bound", root.bound).put("spotHash", root.spotHash ?: JSONObject.NULL)
        .put("spotReadable", root.spotReadable).put("markersPresent", root.markersPresent ?: JSONObject.NULL)
        .put("emulatorHolds", root.emulatorHolds ?: JSONObject.NULL).put("hadMarkers", root.hadMarkers)
        .put("hasKnownSave", root.hasKnownSave).put("reachable", root.reachable).put("spotFile", root.spotFile ?: JSONObject.NULL)
        .put("besideGame", root.besideGame)
        .put("signals", JSONArray(root.signals.map { signal -> JSONObject().put("source", signal.source)
            .put("names", signal.names ?: JSONObject.NULL).put("modifiedAtMillis", signal.modifiedAtMillis ?: JSONObject.NULL)
            .put("proves", signal.proves).put("perStart", signal.perStart) }))
    }))
internal fun snapshotFromJson(json: JSONObject): ProbeSnapshot = ProbeSnapshot(json.getLong("atMillis"), json.nullableLong("installFirstMillis"),
    json.getString("packageName"), json.getJSONArray("roots").let { roots -> (0 until roots.length()).map { index ->
        val root = roots.getJSONObject(index)
        RootReading(folderFromJson(root.getJSONObject("root")), root.getBoolean("bound"), root.getJSONArray("signals").let { signals ->
            (0 until signals.length()).map { i -> signals.getJSONObject(i).let { signal -> SignalReading(signal.getString("source"),
                signal.optString("names").takeUnless { signal.isNull("names") }, signal.nullableLong("modifiedAtMillis"), signal.getBoolean("proves"), signal.getBoolean("perStart")) } }
        }, root.optString("spotHash").takeUnless { root.isNull("spotHash") }, root.getBoolean("spotReadable"),
            if (root.isNull("markersPresent")) null else root.getBoolean("markersPresent"),
            if (root.isNull("emulatorHolds")) null else root.getBoolean("emulatorHolds"),
            root.optBoolean("hadMarkers"), root.optBoolean("hasKnownSave"), root.optBoolean("reachable", true),
            root.optString("spotFile").takeUnless { root.isNull("spotFile") }, root.optBoolean("besideGame"))
    } }, json.optJSONObject("configSavePath")?.let { path -> ConfigSavePath(
        path.optString("expected").takeUnless { path.isNull("expected") },
        path.optString("effective").takeUnless { path.isNull("effective") },
        path.optJSONObject("live")?.let(::folderFromJson), path.getBoolean("proves")) }, json.optBoolean("configUnavailable"),
    json.optString("configDetail").takeUnless { json.isNull("configDetail") })

internal fun EdenSaveSession.toJson(): JSONObject = JSONObject()
    .put("saveRoot", saveRoot).put("nandRoot", nandRoot).put("user", user ?: JSONObject.NULL)

internal fun edenSessionFromJson(json: JSONObject): EdenSaveSession =
    EdenSaveSession(json.getString("saveRoot"), json.getString("nandRoot"), json.optString("user").takeUnless { json.isNull("user") })
