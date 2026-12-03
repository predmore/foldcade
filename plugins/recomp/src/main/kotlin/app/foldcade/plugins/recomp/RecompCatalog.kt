// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.RomFileHashes
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val CATALOG_RESOURCE = "/recomp-catalog.json"
private const val ROM_LOCATION = "{location}"
private const val ROM_FILE = "{file}"

object RecompCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    val entries: List<RecompCatalogEntry> by lazy {
        val source = checkNotNull(javaClass.getResourceAsStream(CATALOG_RESOURCE)) {
            "Missing $CATALOG_RESOURCE"
        }.bufferedReader().use { it.readText() }
        val catalog = json.decodeFromString<CatalogFile>(source)
        require(catalog.schemaVersion == 1) { "Unsupported recomp catalog schema ${catalog.schemaVersion}" }
        catalog.entries.map { RecompCatalogEntry(it, catalog.pickerLocation, catalog.pickerWithoutLocation) }
    }

    /** Hide only installed players whose package is represented in the visible game catalog. */
    fun hiddenPackageIds(
        installedPackages: Set<String>,
        games: Sequence<Game>,
        playersClaiming: (Game, (Player) -> Boolean) -> List<Player>,
    ): Set<String> {
        val pending = entries.map { it.packageId }.filterTo(mutableSetOf(), installedPackages::contains)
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

enum class RecompRomRating { AUTO, FOLDER, PICKER }

class RecompCatalogEntry internal constructor(
    entry: CatalogEntry,
    private val pickerLocation: String?,
    private val pickerWithoutLocation: String?,
) {
    val id = entry.id
    val title = entry.title
    val platformId = entry.platform
    val packageId = entry.android.packageId
    val mainActivity = entry.android.mainActivity.substringAfter('/')
    val usesSecondaryDisplay = entry.android.usesSecondaryDisplay
    val romRating = entry.rom.rating
    val romFolder = entry.rom.placementFolder
    val romFileName = entry.rom.placementFileName
    val sha1 = entry.rom.hashes.sha1
    val md5 = entry.rom.hashes.md5
    private val copy = entry.guidance

    init {
        require(entry.android.mainActivity == "$packageId/$mainActivity") { "Invalid component for $id" }
    }

    fun matches(hashes: RomFileHashes): Boolean =
        hashes.sha1?.lowercase() in sha1 || hashes.md5?.lowercase() in md5

    fun guidance(romLocation: String? = null): RecompGuidance {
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
            portName = title,
            rom = rom,
            saves = copy.saves,
            saveWarning = copy.saveWarning,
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
    val android: CatalogAndroid,
    val rom: CatalogRom,
    val guidance: CatalogGuidance,
)

@Serializable
internal data class CatalogAndroid(
    val packageId: String,
    val mainActivity: String,
    val usesSecondaryDisplay: Boolean = false,
)

@Serializable
internal data class CatalogRom(
    val rating: RecompRomRating,
    val hashes: CatalogHashes,
    val placementFolder: String? = null,
    val placementFileName: String? = null,
)

@Serializable
internal data class CatalogHashes(
    val sha1: Set<String> = emptySet(),
    val md5: Set<String> = emptySet(),
)

@Serializable
internal data class CatalogGuidance(
    val rom: String,
    val saves: String,
    val saveWarning: String?,
    val romPlaced: String? = null,
    val folderAccess: String? = null,
    val placementFailure: String? = null,
    val signerWarning: String? = null,
)
