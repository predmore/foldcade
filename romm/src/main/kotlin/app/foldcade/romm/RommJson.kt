package app.foldcade.romm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

internal fun md5Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("MD5").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
}

internal fun instantText(instant: Instant): String =
    instant.truncatedTo(ChronoUnit.SECONDS).toString()

/** Android 13's stock Instant parser rejects the numeric UTC offsets RomM emits. */
internal fun parseRommTime(text: String): Instant = OffsetDateTime.parse(text).toInstant()

internal fun parseElement(text: String): JsonElement = try {
    kotlinx.serialization.json.Json.parseToJsonElement(text)
} catch (e: Exception) {
    throw RommResponseException("RomM returned JSON this client could not read")
}

internal fun parseObject(bytes: ByteArray): JsonObject {
    val element = parseElement(bytes.toString(Charsets.UTF_8))
    if (element !is JsonObject) throw RommResponseException("RomM returned a JSON value that is not an object")
    return element
}

internal fun JsonObject.reqString(name: String): String {
    val value = this[name] ?: throw RommResponseException("response missing $name")
    if (value is JsonNull) throw RommResponseException("response $name is null")
    return value.jsonPrimitive.content
}

internal fun JsonObject.optString(name: String): String? {
    val value = this[name] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.contentOrNull
}

internal fun JsonObject.reqLong(name: String): Long {
    val value = this[name] ?: throw RommResponseException("response missing $name")
    return value.jsonPrimitive.long
}

internal fun JsonObject.optLong(name: String): Long? {
    val value = this[name] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.longOrNull
}

internal fun JsonObject.reqInt(name: String): Int = reqLong(name).toInt()

internal fun JsonObject.reqBool(name: String): Boolean {
    val value = this[name] ?: throw RommResponseException("response missing $name")
    return value.jsonPrimitive.boolean
}

internal fun JsonObject.optBool(name: String): Boolean? {
    val value = this[name] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.booleanOrNull
}

internal fun JsonObject.stringList(name: String): List<String> {
    val value = this[name] ?: throw RommResponseException("response missing $name")
    if (value is JsonNull) return emptyList()
    return value.jsonArray.map { it.jsonPrimitive.content }
}

internal fun detailText(bytes: ByteArray): String {
    val text = bytes.toString(Charsets.UTF_8).trim()
    if (text.isEmpty()) return ""
    val element = try {
        parseElement(text)
    } catch (_: RommResponseException) {
        return text
    }
    if (element !is JsonObject) return text
    return when (val detail = element["detail"]) {
        null, is JsonNull -> text
        is JsonPrimitive -> detail.content
        is JsonObject -> detail.optString("message") ?: detail.optString("error") ?: detail.toString()
        else -> detail.toString()
    }
}

internal fun deviceAuthBody(
    clientDeviceIdentifier: String,
    name: String,
    clientVersion: String,
): String = buildJsonObject {
    put("client_device_identifier", clientDeviceIdentifier)
    put("name", name)
    put("client", RommContract.CLIENT_SLUG)
    put("platform", RommContract.PLATFORM)
    put("client_version", clientVersion)
    put(
        "requested_scopes",
        JsonArray(RommContract.DEVICE_AUTH_SCOPES.map { JsonPrimitive(it) }),
    )
}.toString()

internal fun deviceTokenBody(deviceCode: String): String = buildJsonObject {
    put("device_code", deviceCode)
}.toString()

internal fun deviceWriteBody(
    name: String,
    clientVersion: String,
    hostname: String?,
    macAddress: String?,
    allowExisting: Boolean = false,
): String = buildJsonObject {
    put("name", name)
    put("platform", RommContract.PLATFORM)
    put("client", RommContract.CLIENT_SLUG)
    put("client_version", clientVersion)
    put("sync_mode", RommContract.SYNC_MODE)
    if (hostname != null) put("hostname", hostname)
    if (macAddress != null) put("mac_address", macAddress)
    if (allowExisting) put("allow_existing", true)
}.toString()

/** `POST /api/devices` 409 body: `{ "detail": { "error": "device_exists", "device_id": "..." } }`. */
internal fun deviceExistsId(body: ByteArray): String? {
    val obj = try {
        parseObject(body)
    } catch (_: RommResponseException) {
        return null
    }
    val detail = obj["detail"] as? JsonObject ?: obj
    if (detail.optString("error") != "device_exists") return null
    return detail.optString("device_id")?.takeIf { it.isNotBlank() }
}

internal fun negotiateBody(
    deviceId: String,
    saves: List<LocalSave>,
    romIds: List<Long>,
    emulators: List<String>?,
): String {
    val scope = romIds.ifEmpty { saves.map { it.romId }.distinct() }
    return buildJsonObject {
        put("device_id", deviceId)
        put(
            "saves",
            buildJsonArray {
                saves.forEach { save ->
                    val bytes = java.nio.file.Files.readAllBytes(save.file)
                    add(
                        buildJsonObject {
                            put("rom_id", save.romId)
                            put("file_name", save.fileName)
                            if (save.slot == null) put("slot", JsonNull) else put("slot", save.slot)
                            if (save.emulator == null) put("emulator", JsonNull) else put("emulator", save.emulator)
                            put("content_hash", rommSaveHash(bytes) ?: md5Hex(bytes))
                            put("updated_at", instantText(save.updatedAt))
                            put("file_size_bytes", bytes.size.toLong())
                        },
                    )
                }
            },
        )
        put("rom_ids", JsonArray(scope.map { JsonPrimitive(it) }))
        put("restore_unlisted", false)
        if (emulators == null) {
            put("emulators", JsonNull)
        } else {
            put("emulators", JsonArray(emulators.map { JsonPrimitive(it) }))
        }
    }.toString()
}

internal fun completeBody(operationsCompleted: Int, operationsFailed: Int): String = buildJsonObject {
    put("operations_completed", operationsCompleted)
    put("operations_failed", operationsFailed)
}.toString()

/** `{"saves":[id]}`: one id, so RomM never deletes some of a batch and then refuses the rest. */
internal fun deleteSavesBody(saveId: Long): String = buildJsonObject {
    put("saves", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(saveId)) })
}.toString()

/** RomM answers a delete with the ids it was asked to delete. */
internal fun parseDeletedIds(bytes: ByteArray): List<Long> {
    val array = parseElement(bytes.toString(Charsets.UTF_8)) as? JsonArray
        ?: throw RommResponseException("RomM delete response is not a list")
    return array.map { it.jsonPrimitive.longOrNull ?: throw RommResponseException("RomM delete response holds a non-id") }
}

internal fun confirmBody(deviceId: String, contentHash: String): String = buildJsonObject {
    put("device_id", deviceId)
    put("content_hash", contentHash)
}.toString()

internal fun parseHeartbeat(bytes: ByteArray): Heartbeat {
    val system = parseObject(bytes)["SYSTEM"]?.jsonObject
        ?: throw RommResponseException("heartbeat missing SYSTEM")
    return Heartbeat(system.reqString("VERSION"))
}

internal fun parseChallenge(bytes: ByteArray): DeviceAuthChallenge {
    val obj = parseObject(bytes)
    return DeviceAuthChallenge(
        deviceCode = obj.reqString("device_code"),
        userCode = obj.reqString("user_code"),
        verificationPath = obj.reqString("verification_path"),
        verificationPathComplete = obj.reqString("verification_path_complete"),
        expiresInSeconds = obj.reqInt("expires_in"),
        intervalSeconds = obj.reqInt("interval"),
    )
}

internal fun parseApproved(bytes: ByteArray): DeviceTokenPoll.Approved {
    val obj = parseObject(bytes)
    return DeviceTokenPoll.Approved(
        accessToken = obj.reqString("access_token"),
        deviceId = obj.reqString("device_id"),
        scopes = obj.stringList("scopes"),
        expiresAt = obj.optString("expires_at"),
    )
}

internal fun parsePlatform(obj: JsonObject): PlatformSummary {
    val slug = obj.reqString("slug")
    return PlatformSummary(
        id = obj.reqLong("id"),
        name = obj.reqString("name"),
        displayName = obj.optString("display_name") ?: obj.reqString("name"),
        slug = slug,
        fsSlug = obj.reqString("fs_slug"),
        abbreviation = obj.optString("abbreviation") ?: slug,
        alternativeNames = obj.optionalStringList("alternative_names"),
        romCount = obj.reqLong("rom_count"),
    )
}

/** 5.3.1 platform objects omit this. A missing or null value is an empty list. */
internal fun JsonObject.optionalStringList(name: String): List<String> {
    val value = this[name] ?: return emptyList()
    if (value is JsonNull) return emptyList()
    return value.jsonArray.map { it.jsonPrimitive.content }
}

private fun JsonObject.optHash(name: String, length: Int): String? =
    optString(name)?.lowercase()?.takeIf { hash ->
        hash.length == length && hash.all { it in '0'..'9' || it in 'a'..'f' }
    }

internal fun parseRomFile(obj: JsonObject): RomFileSummary = RomFileSummary(
    id = obj.reqLong("id"),
    fileName = obj.reqString("file_name"),
    fileSizeBytes = obj.reqLong("file_size_bytes"),
    md5Hash = obj.optHash("md5_hash", 32),
    sha1Hash = obj.optHash("sha1_hash", 40),
    crcHash = obj.optHash("crc_hash", 8),
    gameId = obj.optString("game_id")?.takeIf { it.matches(Regex("[A-Za-z0-9]{6}")) },
    titleId = obj.optHash("title_id", 16),
    category = obj.optString("category"),
    isTopLevel = obj.optBool("is_top_level"),
)

internal fun parseFirmware(obj: JsonObject): FirmwareSummary = FirmwareSummary(
    id = obj.reqLong("id"),
    platformId = obj.reqLong("platform_id"),
    fileName = obj.reqString("file_name"),
    fileSizeBytes = obj.reqLong("file_size_bytes"),
    md5Hash = obj.optString("md5_hash")?.lowercase()?.takeIf { it.length == 32 },
    missingFromFs = obj.optBool("missing_from_fs") ?: false,
)

internal fun parseRom(obj: JsonObject): RomSummary = RomSummary(
    id = obj.reqLong("id"),
    name = obj.optString("name"),
    fsName = obj.reqString("fs_name"),
    fsExtension = obj.reqString("fs_extension"),
    fsSizeBytes = obj.reqLong("fs_size_bytes"),
    platformId = obj.reqLong("platform_id"),
    platformSlug = obj.reqString("platform_slug"),
    platformFsSlug = obj.reqString("platform_fs_slug"),
    platformDisplayName = obj.reqString("platform_display_name"),
    alternativeNames = obj.stringList("alternative_names"),
    pathCoverSmall = obj.optString("path_cover_small"),
    pathCoverLarge = obj.optString("path_cover_large"),
    urlCover = obj.optString("url_cover"),
    hasSimpleSingleFile = obj.reqBool("has_simple_single_file"),
    hasNestedSingleFile = obj.reqBool("has_nested_single_file"),
    hasMultipleFiles = obj.reqBool("has_multiple_files"),
    files = obj["files"]?.jsonArray?.map { parseRomFile(it.jsonObject) } ?: emptyList(),
    screenshots = obj.optionalStringList("merged_screenshots"),
    raId = obj.optLong("ra_id"),
    achievements = parseAchievements(obj["merged_ra_metadata"]),
    summary = obj.factString("summary")?.take(2000),
    genres = (obj["metadatum"] as? JsonObject)?.factList("genres").orEmpty(),
    firstReleaseDate = ((obj["metadatum"] as? JsonObject)?.get("first_release_date") as? JsonPrimitive)?.longOrNull,
    developers = (obj["metadatum"] as? JsonObject)?.factList("developers").orEmpty(),
    publishers = (obj["metadatum"] as? JsonObject)?.factList("publishers").orEmpty(),
    playerCount = (obj["metadatum"] as? JsonObject)?.factString("player_count"),
)

/** Optional display facts never make an otherwise readable ROM fail. */
private fun JsonObject.factString(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.factList(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { it.isString }?.content }


/**
 * `merged_ra_metadata.achievements`. RomM sends `{}` for a game with no match.
 * One unreadable achievement is skipped; a broken block never costs the ROM.
 */
internal fun parseAchievements(metadata: JsonElement?): List<RaAchievement> {
    val list = (metadata as? JsonObject)?.get("achievements") as? JsonArray ?: return emptyList()
    return list.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        try {
            RaAchievement(
                title = obj.optString("title"),
                description = obj.optString("description"),
                points = obj.optLong("points")?.toInt(),
                badgeId = obj.optString("badge_id"),
                badgePath = obj.optString("badge_path"),
                badgePathLock = obj.optString("badge_path_lock"),
                badgeUrl = obj.optString("badge_url"),
                badgeUrlLock = obj.optString("badge_url_lock"),
                displayOrder = obj.optLong("display_order")?.toInt(),
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }.sortedBy { it.displayOrder ?: Int.MAX_VALUE }
}

internal fun parseUser(bytes: ByteArray): RommUser {
    val obj = parseObject(bytes)
    val results = (obj["ra_progression"] as? JsonObject)?.get("results") as? JsonArray
    val progress = results.orEmpty().mapNotNull { element ->
        val game = element as? JsonObject ?: return@mapNotNull null
        try {
            val earned = (game["earned_achievements"] as? JsonArray).orEmpty().mapNotNull { earned ->
                (earned as? JsonObject)?.optString("id")
            }
            RaGameProgress(
                romRaId = game.optLong("rom_ra_id") ?: return@mapNotNull null,
                maxPossible = game.optLong("max_possible")?.toInt(),
                numAwarded = game.optLong("num_awarded")?.toInt(),
                numAwardedHardcore = game.optLong("num_awarded_hardcore")?.toInt(),
                earnedBadgeIds = earned.toSet(),
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    return RommUser(raUsername = obj.optString("ra_username"), progress = progress)
}

internal fun parseRomPage(bytes: ByteArray): RomPage {
    val obj = parseObject(bytes)
    val items = obj["items"]?.jsonArray ?: throw RommResponseException("response missing items")
    return RomPage(
        items = items.map { parseRom(it.jsonObject) },
        total = obj.optLong("total"),
        limit = obj.reqInt("limit"),
        offset = obj.reqInt("offset"),
    )
}

internal fun parseCoverMatches(bytes: ByteArray): List<RomCoverMatch> {
    val items = parseElement(bytes.toString(Charsets.UTF_8)) as? JsonArray
        ?: throw RommResponseException("cover search response is not an array")
    return items.map { item ->
        val obj = item.jsonObject
        val resources = obj["resources"]?.jsonArray
            ?: throw RommResponseException("cover search response missing resources")
        RomCoverMatch(
            name = obj.reqString("name"),
            resources = resources.map { resource ->
                val cover = resource.jsonObject
                RomCoverResource(
                    url = cover.reqString("url"),
                    type = cover.reqString("type"),
                    width = cover.reqInt("width"),
                    height = cover.reqInt("height"),
                    nsfw = cover.reqBool("nsfw"),
                    humor = cover.reqBool("humor"),
                    epilepsy = cover.reqBool("epilepsy"),
                )
            },
        )
    }
}

internal fun parseOperation(obj: JsonObject): SyncOperation = SyncOperation(
    action = obj.reqString("action"),
    romId = obj.reqLong("rom_id"),
    saveId = obj.optLong("save_id"),
    fileName = obj.reqString("file_name"),
    slot = obj.optString("slot"),
    emulator = obj.optString("emulator"),
    reason = obj.reqString("reason"),
    serverUpdatedAt = obj.optString("server_updated_at"),
    serverContentHash = obj.optString("server_content_hash"),
)

internal fun parseNegotiate(bytes: ByteArray, serverVersion: String): NegotiateResult {
    val obj = parseObject(bytes)
    val operations = obj["operations"]?.jsonArray
        ?: throw RommResponseException("response missing operations")
    return NegotiateResult(
        sessionId = obj.reqLong("session_id"),
        operations = operations.map { parseOperation(it.jsonObject) },
        totalUpload = obj.reqInt("total_upload"),
        totalDownload = obj.reqInt("total_download"),
        totalConflict = obj.reqInt("total_conflict"),
        totalNoOp = obj.reqInt("total_no_op"),
        totalDelete = obj.reqInt("total_delete"),
        serverVersion = serverVersion,
    )
}

internal fun parseSaveId(bytes: ByteArray): Long = parseObject(bytes).reqLong("id")

internal fun parseCompleted(bytes: ByteArray): CompletedSync {
    val session = parseObject(bytes)["session"]?.jsonObject
        ?: throw RommResponseException("response missing session")
    return CompletedSync(session.reqLong("id"), session.optString("status"))
}

internal fun safeFileName(name: String): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
    if (base.isEmpty() || base == "." || base == ".." || base.contains('\u0000')) {
        throw IllegalArgumentException("RomM file name cannot be stored")
    }
    return base
}

/**
 * Name used when a conflict is uploaded with a null slot.
 * RomM stores a slot-less save by file name, so a second archive with the
 * same name replaces the first. The stamp is UTC time plus a short id.
 */
internal fun archiveFileName(fileName: String, stamp: String): String {
    val safe = safeFileName(fileName)
    val dot = safe.lastIndexOf('.')
    val stem = if (dot > 0) safe.substring(0, dot) else safe
    val ext = if (dot > 0) safe.substring(dot) else ""
    return "$stem [$stamp]$ext"
}

/** True for a name [archiveFileName] gave: `Name [yyyy-MM-dd_HH-mm-ss-1a2b3c4d].ext`, the stamp in UTC. */
fun isArchiveFileName(fileName: String): Boolean = ARCHIVE_NAME.matches(fileName)

private val ARCHIVE_NAME = Regex(""".* \[\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}-[0-9a-f]{8}](\.[^.\s]+)?""")

internal fun archiveStamp(at: Instant = Instant.now()): String {
    val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        .withZone(ZoneOffset.UTC)
        .format(at)
    val unique = UUID.randomUUID().toString().substring(0, 8)
    return "$clock-$unique"
}

/** Fields verified against rommapp/romm tag 5.4.1, responses/assets.py. */
internal fun parseSaves(bytes: ByteArray): List<RommSave> {
    val array = parseElement(bytes.toString(Charsets.UTF_8)) as? JsonArray
        ?: throw RommResponseException("RomM saves response is not a list")
    return array.map { element ->
        val obj = element.jsonObject
        RommSave(
            id = obj.reqLong("id"), romId = obj.reqLong("rom_id"), fileName = obj.reqString("file_name"),
            slot = obj.optString("slot"), emulator = obj.optString("emulator"),
            contentHash = obj.optString("content_hash"),
            updatedAt = try { parseRommTime(obj.reqString("updated_at")) }
                catch (_: Exception) { throw RommResponseException("RomM save has an invalid updated_at") },
            sizeBytes = obj.reqLong("file_size_bytes"), originDeviceId = obj.optString("origin_device_id"),
            deviceSyncs = (obj["device_syncs"] as? JsonArray).orEmpty().map { sync ->
                SaveDeviceSync(sync.jsonObject.reqString("device_id"), sync.jsonObject.optString("device_name"))
            },
            screenshotId = (obj["screenshot"] as? JsonObject)?.optLong("id"),
        )
    }
}

/** Fields verified against rommapp/romm tag 5.4.1, responses/device/__init__.py. */
internal fun parseDevices(bytes: ByteArray): List<RommDevice> {
    val array = parseElement(bytes.toString(Charsets.UTF_8)) as? JsonArray
        ?: throw RommResponseException("RomM devices response is not a list")
    return array.map { element ->
        val obj = element.jsonObject
        RommDevice(obj.reqString("id"), obj.optString("name"), obj.optString("client"))
    }
}
