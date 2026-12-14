// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val CATALOG_RESOURCE = "/recomp-catalog.json"
private const val ROM_LOCATION = "{location}"
private const val ROM_FILE = "{file}"
private const val LAUNCH_GAME = "{game}"

private val EMULATOR_IDS = setOf("peanuts-native")

object RecompCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    private val catalog: CatalogFile by lazy {
        val source = checkNotNull(javaClass.getResourceAsStream(CATALOG_RESOURCE)) {
            "Missing $CATALOG_RESOURCE"
        }.bufferedReader().use { it.readText() }
        json.decodeFromString<CatalogFile>(source).also {
            require(it.schemaVersion == 3) { "Unsupported recomp catalog schema ${it.schemaVersion}" }
        }
    }

    val entries: List<RecompCatalogEntry> by lazy {
        requireListable(catalog.entries).map { RecompCatalogEntry(it, catalog.pickerLocation, catalog.pickerWithoutLocation) }
            .sortedWith(compareBy({ it.experimental }, { it.rank }))
    }

    /**
     * Recomp apps a player installs themselves. They have no release here and no Settings page:
     * Foldcade only offers one for its game once it is installed with the expected signer.
     */
    val ownApps: List<RecompCatalogEntry> by lazy {
        ownRecompApps.map { RecompCatalogEntry(it.catalogEntry(), catalog.pickerLocation, catalog.pickerWithoutLocation, own = it) }
    }

    /** Every app the recomp players launch: [entries], then [ownApps]. */
    val allEntries: List<RecompCatalogEntry> by lazy { entries + ownApps }

    /** Packages of [allEntries]. Home files these apps under Android Games, except [emulatorPackageIds]. */
    val packageIds: Set<String> by lazy { allEntries.mapTo(mutableSetOf()) { it.packageId } }

    /**
     * Recomps that build and run a whole library of games, as Peanuts Native does for Switch games.
     * Home files these with the emulators and always shows their tile, so the app opens directly.
     */
    val emulatorPackageIds: Set<String> by lazy {
        allEntries.filter { it.id in EMULATOR_IDS }.mapTo(mutableSetOf()) { it.packageId }
    }

    /**
     * Hide only installed players whose package is represented in the visible game catalog.
     * [emulatorPackageIds] are never hidden: their games are too many to stand in for the app.
     */
    fun hiddenPackageIds(
        installedPackages: Set<String>,
        games: Sequence<Game>,
        playersClaiming: (Game, (Player) -> Boolean) -> List<Player>,
    ): Set<String> {
        val pending = allEntries.map { it.packageId }
            .filterTo(mutableSetOf()) { it in installedPackages && it !in emulatorPackageIds }
        if (pending.isEmpty()) return emptySet()
        return buildSet {
            for (game in games) {
                val matches = playersClaiming(game) { it is RecompPlayer && it.entry.packageId in pending }
                for (player in matches.filterIsInstance<RecompPlayer>()) {
                    if (pending.remove(player.entry.packageId)) add(player.entry.packageId)
                }
                if (pending.isEmpty()) break
            }
        }
    }
}

/**
 * A port that bundles original game assets, or original code verbatim, is never listed: it gets
 * bring-your-own-app support only. Recompiled code is fine. See docs/recomp-catalog.md.
 */
internal fun requireListable(entries: List<CatalogEntry>): List<CatalogEntry> = entries.onEach {
    require(!it.shipsOriginalAssetsOrCode) { "${it.id} bundles original game assets or code" }
}

enum class RecompRomRating { AUTO, FOLDER, PICKER }

/**
 * How a port takes the game when Foldcade opens it, from the port's own intent handling.
 * [FILE_URI]: the ROM as a read-granted content URI. [GAME_URI]: a link naming one of the
 * port's games, chosen by the ROM's SHA-1. [FILE_PATH]: the file's shared-storage path in an
 * extra, for a port that opens games by path. A port without one is opened at its main screen.
 */
enum class RecompHandoff { FILE_URI, GAME_URI, FILE_PATH }

class RecompCatalogEntry internal constructor(
    entry: CatalogEntry,
    private val pickerLocation: String?,
    private val pickerWithoutLocation: String?,
    own: OwnRecompApp? = null,
) {
    /** One a player installed themselves, outside the catalog. See [RecompCatalog.ownApps]. */
    val ownApp = own != null
    val id = entry.id
    val title = entry.title
    val platformId = entry.platform
    val platforms = entry.platforms.toSet()
    val system = entry.system
    val rank = entry.rank
    val experimental = entry.tier == "experimental"
    val repository = entry.repository
    val abis = entry.android.abis
    val needs32Bit = abis == listOf("armeabi-v7a")
    val allowPrereleases = entry.release.prerelease && !entry.release.releasesLatestEndpointWorks
    val sameCodeRelease = "versionCode-always-1" in entry.flags
    val releaseTag = entry.release.tag
    val releaseAsset = entry.release.asset
    val releaseSha256 = entry.release.sha256
    val assetGlob = entry.release.assetGlob
    val signerSha256 = entry.release.signerSha256
    private val checksum = entry.release.publisherChecksum?.contentOrNull
    val publisherChecksum = checksum != null && checksum != "false"

    fun publisherChecksumNames(asset: String): Set<String> = when (checksum) {
        null, "false" -> emptySet()
        "true" -> setOf("$asset.sha256", "checksums.txt")
        "<asset>.sha256" -> setOf("$asset.sha256")
        else -> setOf(checksum)
    }

    fun acceptsRelease(tag: String, prerelease: Boolean): Boolean =
        (!prerelease || allowPrereleases) && when (id) {
            "sonic3air" -> tag.endsWith("-stable")
            "mareshine" -> listOf("-rc", "prerelease", "pre-release", "beta", "alpha").none { tag.contains(it, ignoreCase = true) }
            "las-recomp" -> !tag.contains("nightly", ignoreCase = true)
            else -> true
        }
    val versionCode = entry.android.versionCode
    val versionName = entry.android.versionName
    val packageId = entry.android.packageId
    val mainActivity = entry.android.mainActivity.substringAfter('/')
    val usesSecondaryDisplay = entry.android.usesSecondaryDisplay
    private val launch = entry.android.launch
    val handoff = launch?.handoff
    /** The activity that takes the game, when it isn't [mainActivity]. */
    val handoffActivity = launch?.activity ?: mainActivity
    val handoffMimeType = launch?.mimeType
    val handoffExtra = launch?.extra
    private val gameBySha1 = launch?.games.orEmpty()
        .flatMap { (game, hashes) -> hashes.map { it.lowercase() to game } }.toMap()

    /** The link that opens the game whose ROM has [sha1], or null when this port has no link for it. */
    fun gameUri(sha1: String?): String? {
        val game = sha1?.lowercase()?.let(gameBySha1::get) ?: return null
        return launch?.uri?.replace(LAUNCH_GAME, game)
    }
    val romRating = entry.rom.rating
    private val hasNewSaveRating = !ownApp && entry.saves?.rating == "SYNC" && entry.match != null
    val romFolder = entry.rom.placementFolder
    val romFileName = entry.rom.placementFileName
    private val hashIndex = entry.rom.hashes.mapValues { it.value.hashValues() }
    val sha1 = hashIndex["sha1"].orEmpty()
    val md5 = hashIndex["md5"].orEmpty()
    private val match = entry.match
    val localProbePlatforms: Set<String> = when (match?.mode) {
        null, "HASH", "GAME_ID" -> platforms
        else -> emptySet()
    }
    private val titleTerms = own?.titles?.map(::listOf) ?: when (id) {
        "sonic3air" -> listOf(listOf("sonic 3", "knuckles"), listOf("sonic the hedgehog 3", "knuckles"),
            listOf("sonic", "knuckles", "wsonic3"))
        "dusklight" -> listOf(listOf("twilight princess"))
        "mareshine" -> listOf(listOf("super mario sunshine"))
        "las-recomp" -> listOf(listOf("link s awakening"), listOf("links awakening"))
        "wwhd-recomp-android" -> listOf(listOf("wind waker hd"))
        "skate3-mobile" -> listOf(listOf("skate 3"))
        "precursor" -> listOf(listOf("jak and daxter", "precursor legacy"), listOf("jak ii"), listOf("jak 3"))
        else -> emptyList()
    }

    val setupNotes: List<String> = listOfNotNull(
        when (id) {
            "wwhd-recomp-android" -> "Use a Wii U disc image (.wux or .wud) with its disc key, or a Cemu archive (.wua)."
            "totk-native" -> "Use your extracted ExeFS and RomFS folders, or your XCI/NSP, 1.4.3 update and prod.keys."
            else -> null
        },
        "All-files access is required by this port to read its game folders."
            .takeIf { "needs-all-files-access" in entry.flags || id == "totk-native" },
        "32-bit build, may not install on 64-bit-only devices.".takeIf { needs32Bit },
        "Experimental build. Expect bugs and keep a separate copy of your saves.".takeIf { experimental },
    )
    val saveRecovery = entry.guidance.saveRecovery
    val saveRecoveryUnavailable = entry.guidance.saveRecoveryUnavailable
    val openAppForSaves = entry.guidance.openAppForSaves
    private val copy = entry.guidance

    init {
        require(entry.android.mainActivity == "$packageId/$mainActivity") { "Invalid component for $id" }
        when (handoff) {
            RecompHandoff.FILE_URI -> require(handoffMimeType != null) { "$id needs a MIME type for its ROM" }
            RecompHandoff.GAME_URI -> require(launch?.uri?.contains(LAUNCH_GAME) == true && gameBySha1.isNotEmpty()) {
                "$id needs a game link and its games"
            }
            RecompHandoff.FILE_PATH -> require(handoffExtra != null) { "$id needs the extra for the game path" }
            null -> Unit
        }
    }

    fun matches(hashes: RomFileHashes): Boolean =
        hashes.sha1?.lowercase() in sha1 || hashes.md5?.lowercase() in md5

    fun matches(game: Game, files: List<RomFileHashes>, identities: List<RomFileIdentity> = emptyList()): Boolean {
        val platform = platformAliases[game.platformId.lowercase()] ?: game.platformId.lowercase()
        if (platform !in platforms) return false
        if (id == "peanuts-native") return PeanutsCatalog.resolve(game, files, identities) != null
        val names = files.map { it.fileName } + identities.map { it.fileName } + game.label
        if (platform == "switch" && names.any(PeanutsCatalog::isNativeFile)) return false
        fun titleMatch(): Boolean {
            val title = " " + game.label.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
            return titleTerms.any { terms -> terms.all { " $it " in title } }
        }
        fun idsMatch(pattern: Regex, allowed: Set<String>, metadata: List<String>): Boolean? {
            val ids = metadata.ifEmpty {
                names.flatMap { name -> pattern.findAll(name).map { it.value }.toList() }
            }.map(String::lowercase)
            return ids.takeIf { it.isNotEmpty() }?.any { it in allowed }
        }
        return when (match?.mode) {
            "HASH" -> {
                // Gen2Recomped's later games are still in testing. Offer its stable games only.
                if (id == "gen2recomped" && platform !in setOf("gb", "gbc")) return false
                val platformHashes = hashIndex[platform].orEmpty().let {
                    if (id == "gen2recomped" && platform == "gbc") it - gen2UnstableHashes else it
                }
                files.any { file ->
                    match.hashKinds.any { kind ->
                        val hash = when (kind) {
                            "sha1" -> file.sha1
                            "crc32" -> file.crc
                            else -> null
                        }?.lowercase()
                        hash != null && (hash in platformHashes || hash in hashIndex[kind].orEmpty())
                    }
                }
            }
            "GAME_ID" -> idsMatch(discId, hashIndex["gameId"].orEmpty(), identities.mapNotNull { it.gameId }) ?: titleMatch()
            "TITLE_ID" -> idsMatch(switchId, hashIndex["titleId"].orEmpty(), identities.mapNotNull { it.titleId }) ?: titleMatch()
            "PLATFORM_TITLE" -> hashIndex.isEmpty() && titleMatch()
            else -> files.any(::matches)
        }
    }

    /** [portName] is what the player sees the app called, which for [ownApp] is its own label. */
    fun guidance(romLocation: String? = null, portName: String = title): RecompGuidance {
        val location = romLocation?.takeIf(String::isNotBlank)
        val rom = when {
            romRating == RecompRomRating.PICKER -> {
                val hint = if (location == null) pickerWithoutLocation else pickerLocation
                    ?.replace(ROM_LOCATION, location.substringBeforeLast('/'))
                    ?.replace(ROM_FILE, location.substringAfterLast('/'))
                listOfNotNull(copy.rom, hint).joinToString("\n")
            }
            location == null -> copy.rom
            else -> copy.romPlaced?.replace(ROM_LOCATION, location) ?: copy.rom
        }
        return RecompGuidance(
            portName = portName,
            rom = rom,
            saves = when (id) {
                "gsrecomp" -> "Saves are in the Saves folder next to ROMs."
                "snap64recomp" -> "Saves are in a regular folder you can back up."
                "totk-native" -> "Choose a shared-storage save folder so you can back up your progress."
                else -> copy.saves
            },
            saveWarning = copy.saveWarning ?: "Foldcade doesn’t sync saves for this port yet.".takeIf { hasNewSaveRating },
            signerWarning = copy.signerWarning,
            folderAccess = copy.folderAccess,
            placementFailure = copy.placementFailure,
        )
    }
}

data class RecompGuidance(
    val portName: String,
    val rom: String,
    val saves: String,
    val saveWarning: String?,
    val signerWarning: String?,
    val folderAccess: String?,
    val placementFailure: String?,
)

@Serializable
private data class CatalogFile(
    val schemaVersion: Int,
    val pickerLocation: String? = null,
    val pickerWithoutLocation: String? = null,
    val entries: List<CatalogEntry>,
)

@Serializable
internal data class CatalogEntry(
    val id: String,
    val title: String,
    val platform: String,
    val repository: String,
    val release: CatalogRelease,
    val android: CatalogAndroid,
    val rom: CatalogRom,
    val guidance: CatalogGuidance,
    val saves: CatalogSaves? = null,
    val system: String = "Nintendo 64",
    val platforms: List<String> = listOf(platform),
    val rank: Int = 0,
    val tier: String = "keeper",
    val flags: List<String> = emptyList(),
    val match: CatalogMatch? = null,
    /** The APK carries game code recompiled from the original binary. Allowed. */
    val shipsRecompiledCode: Boolean = false,
    /** The APK bundles original game assets, or original code or executables verbatim. Never allowed in the catalog. */
    val shipsOriginalAssetsOrCode: Boolean = false,
)

@Serializable
internal data class CatalogRelease(
    val tag: String,
    val asset: String,
    val sha256: String,
    val assetGlob: String,
    val signerSha256: String,
    val publisherChecksum: JsonPrimitive? = null,
    val prerelease: Boolean = false,
    val releasesLatestEndpointWorks: Boolean = true,
    val publishedAt: String? = null,
)

@Serializable
internal data class CatalogAndroid(
    val packageId: String,
    val versionCode: Long,
    val versionName: String,
    val mainActivity: String,
    val usesSecondaryDisplay: Boolean = false,
    val abis: List<String> = emptyList(),
    val launch: CatalogLaunch? = null,
)

@Serializable
internal data class CatalogLaunch(
    val handoff: RecompHandoff,
    val activity: String? = null,
    val mimeType: String? = null,
    val uri: String? = null,
    val games: Map<String, List<String>> = emptyMap(),
    val extra: String? = null,
)

@Serializable
internal data class CatalogRom(
    val rating: RecompRomRating,
    val hashes: Map<String, JsonElement>,
    val placementFolder: String? = null,
    val placementFileName: String? = null,
)

@Serializable
internal data class CatalogMatch(val mode: String, val hashKinds: List<String> = emptyList())

private val platformAliases = mapOf(
    "game-boy" to "gb", "game-boy-color" to "gbc", "game-boy-advance" to "gba",
    "nintendo-ds" to "nds", "nintendo-64" to "n64", "genesis" to "genesis-slash-megadrive",
    "gamecube" to "ngc", "nintendo-switch" to "switch", "playstation-2" to "ps2",
)
private val discId = Regex("(?i)(?<![A-Za-z0-9])[GRS][A-Z0-9]{3}[0-9]{2}(?![A-Za-z0-9])")
private val switchId = Regex("(?i)(?<![a-f0-9])0100[a-f0-9]{12}(?![a-f0-9])")
private val gen2UnstableHashes = setOf(
    "6930b48af5844d373e3c9130f26d6dd1084cf4ed",
    "752076692ae3387cf426ce5f51a98c6b60e8df6a",
)

private fun JsonElement.hashValues(): Set<String> = when (this) {
    is JsonArray -> flatMapTo(mutableSetOf()) { it.hashValues() }
    is JsonObject -> values.flatMapTo(mutableSetOf()) { it.hashValues() }
    is JsonPrimitive -> setOf(content.lowercase())
}

@Serializable
internal data class CatalogSaves(val rating: String)

@Serializable
internal data class CatalogGuidance(
    val rom: String,
    val saves: String,
    val saveWarning: String? = null,
    val romPlaced: String? = null,
    val folderAccess: String? = null,
    val placementFailure: String? = null,
    val signerWarning: String? = null,
    val saveRecovery: String? = null,
    val saveRecoveryUnavailable: Boolean = false,
    val openAppForSaves: Boolean = false,
)

/** Shared-storage paths and Android document IDs as shown in the folder picker. */
fun String.recompStorageLabel(): String = when {
    this == "/storage/emulated/0" -> "Internal storage"
    startsWith("/storage/emulated/0/") -> "Internal storage/" + removePrefix("/storage/emulated/0/")
    startsWith("/storage/") -> ("SD card/" + removePrefix("/storage/").substringAfter('/', "")).trimEnd('/')
    startsWith("primary:") -> removePrefix("primary:")
    startsWith("home:") -> "Documents/" + removePrefix("home:")
    matches(Regex("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}:.*")) -> "SD card/" + substringAfter(':')
    else -> this
}
